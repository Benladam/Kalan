package fr.kalan.mobile;

import android.content.Intent;
import android.net.VpnService;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.*;
import org.amnezia.awg.hevtunnel.TProxyService;

public final class TorTunnel extends VpnService {
    private static final Pattern PROGRESS = Pattern.compile("Bootstrapped (\\d+)%");
    private final Handler main = new Handler(Looper.getMainLooper());
    private ParcelFileDescriptor tun;
    private Process tor;
    private boolean bridge;
    static String exitInfo = "";
    private static final java.util.ArrayDeque<String> history=new java.util.ArrayDeque<>();
    private static synchronized void record(String line){
        while(history.size()>=160)history.removeFirst();
        history.addLast(line.length()>650?line.substring(0,650):line);
    }
    static synchronized String logs(){return history.isEmpty()?"Aucun journal pour cette session.":String.join("\n",history);}
    // -1 = direct, 0 = VPN starting or interrupted, positive = Tor CONNECT proxy.
    static volatile int mapRoute = -1;
    private int httpPort;
    private int generation;
    private String finalStatus = "Déconnecté";

    private void status(String value) {
        Session.network = value;
        Session.foreground(this, 1, "VPN Tor", value);
        Session.refresh(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || Session.STOP.equals(intent.getAction())) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (Session.vpn) return START_NOT_STICKY;
        mapRoute = 0;
        status("Ouverture du tunnel…");
        try {
            Builder vpn = new Builder().setSession("Kalan · Tor").setMtu(1500)
                .addAddress("198.18.0.1", 30).addAddress("fd42:4b41::1", 126)
                .addRoute("0.0.0.0", 0).addRoute("::", 0).addDnsServer("198.18.0.2");
            // The Tor daemon shares our UID and needs the underlying network.
            VpnOptions.route(this, vpn);
            tun = vpn.establish();
            if (tun == null) throw new IOException("Autorisation VPN absente");
            Session.vpn = true;
            status("Connexion à Tor · trafic en attente");

            int port;
            try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                port = probe.getLocalPort();
                try (ServerSocket http = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                    httpPort = http.getLocalPort();
                }
            }
            File config = new File(getFilesDir(), "tunnel.yml");
            String yaml = "tunnel:\n  mtu: 1500\nsocks5:\n  address: 127.0.0.1\n  port: " + port
                + "\nmapdns:\n  address: 198.18.0.2\n  port: 53\n  network: 100.64.0.0\n  netmask: 255.192.0.0\n  cache-size: 8192\n";
            Files.write(config.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
            File data = getDir("tor", MODE_PRIVATE);
            // Tor requires an owner-only directory for its control socket and cookie.
            android.system.Os.chmod(data.getAbsolutePath(), 0700);
            File binary = new File(getApplicationInfo().nativeLibraryDir, "libtor.so");
            int id = intent.getIntExtra("exit", VpnOptions.prefs(this).getInt("lastExit", -1));
            if (id >= 0 && !intent.hasExtra("exit") && !Core.label(id).equals(VpnOptions.prefs(this).getString("lastCity","")))
                throw new IOException("Catalogue modifié. Choisis à nouveau la ville.");
            java.util.List<String> command = new java.util.ArrayList<>(java.util.Arrays.asList(binary.toString(), "--ignore-missing-torrc", "-f", new File(data, "torrc").toString(),
                "--DataDirectory", data.toString(), "--SocksPort", "127.0.0.1:" + port + " IsolateSOCKSAuth",
                "--HTTPTunnelPort", "127.0.0.1:" + httpPort,
                "--ClientOnly", "1", "--SafeLogging","1","--Log", VpnOptions.prefs(this).getBoolean("verbose",false)?"info stdout":"notice stdout", "--__OwningControllerProcess",
                String.valueOf(android.os.Process.myPid())));
            exitInfo = id == -1 ? "Sortie automatique" : "Ville demandée · " + Core.label(id);
            VpnOptions.prefs(this).edit().putInt("lastExit",id).putString("lastCity",id==-1?"":Core.label(id)).apply();
            java.util.Collections.addAll(command,"--ControlSocket",new File(data,"control").toString(),"--CookieAuthentication","1");
            VpnOptions.transport(this, command);
            if (id != -1) {
                String exits = Core.exits(id);
                if (exits.isEmpty()) throw new IOException("Ville sans sortie");
                command.add("--ExitNodes"); command.add(exits);
            }
            File transports = new File(data,"pt_state");
            if (!transports.isDirectory() && !transports.mkdir()) throw new IOException("Dossier des ponts indisponible");
            ProcessBuilder process = new ProcessBuilder(command).redirectErrorStream(true).directory(data);
            process.environment().put("HOME", data.toString());
            process.environment().put("TMPDIR", getCacheDir().toString());
            tor = process.start();
            int run = ++generation;
            Process child = tor;
            new Thread(() -> observe(child, run, config), "Kalan-Tor").start();
        } catch (Exception | LinkageError error) {
            if (tun != null) status("Tor indisponible · trafic bloqué. Arrête le VPN pour réessayer.");
            else { finalStatus = "Ouverture impossible. Vérifie l’autorisation VPN."; stopSelf(); }
        }
        return START_NOT_STICKY;
    }

    private void observe(Process child, int run, File config) {
        int transportFailures = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                record(line);
                if (line.contains("Managed proxy at") && line.contains("terminated") && ++transportFailures == 4) {
                    main.post(() -> {
                        if (generation == run && !bridge) status("Pont indisponible · consulte les journaux Tor");
                    });
                }
                Matcher match = PROGRESS.matcher(line);
                if (match.find()) {
                    int p = Integer.parseInt(match.group(1));
                    main.post(() -> progress(run, config, p));
                }
            }
        } catch (IOException ignored) { }
        main.post(() -> {
            if (generation == run) {
                stopBridge();
                status("Tor interrompu · trafic bloqué. Arrête le VPN pour réessayer.");
            }
        });
    }

    private void progress(int run, File config, int progress) {
        if (run != generation || bridge || tun == null) return;
        if (progress < 100) { status("Connexion à Tor · " + progress + " %"); return; }
        try {
            FlowOwners.start(this);
            if (!TProxyService.TProxyStartService(config.toString(), tun.getFd())) {
                FlowOwners.stop(); status("Tunnel indisponible · trafic bloqué"); return;
            }
            bridge = true;
            mapRoute = httpPort;
            status("Tor connecté");
            final int port = httpPort;
            new Thread(() -> verifyExit(run, port), "Kalan-Sortie").start();
        } catch (LinkageError error) { status("Tunnel indisponible · trafic bloqué"); }
    }

    private void stopBridge() {
        mapRoute = 0;
        if (bridge) {
            TProxyService.TProxyStopService();
            bridge = false;
            FlowOwners.stop();
        }
    }

    private void verifyExit(int run, int port) {
        String result = "Vérification HTTPS indisponible";
        for (int attempt = 0; attempt < 3 && mapRoute == port; attempt++) {
            try { result = checkExit(port); break; }
            catch (Exception ignored) {
                try { Thread.sleep(1200); } catch (InterruptedException interrupted) { return; }
            }
        }
        final String detail = result;
        main.post(() -> { if (generation == run && bridge) { exitInfo += " / " + detail; Session.refresh(this); } });
    }

    private String checkExit(int port) throws Exception {
        HttpURLConnection c = null;
        try {
            long start = android.os.SystemClock.elapsedRealtime();
            c = (HttpURLConnection)new URL("https://check.torproject.org/api/ip").openConnection(
                new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port)));
            c.setUseCaches(false); c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(18000); c.setReadTimeout(20000);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                org.json.JSONObject json = new org.json.JSONObject(r.readLine());
                long ms = android.os.SystemClock.elapsedRealtime() - start;
                String city = Core.observed(json.getString("IP"));
                if (!json.getBoolean("IsTor")) throw new IOException("Sortie Tor non confirmée");
                return (city.isEmpty() ? "Sortie Tor observée · ville inconnue" : "Sortie HTTPS observée · " + city) + " · HTTPS " + ms + " ms";
            }
        } finally { if (c != null) c.disconnect(); }
    }

    @Override public void onRevoke() {
        main.post(() -> {
            finalStatus = "Autorisation VPN retirée";
            shutdown();
            stopSelf();
        });
    }

    private void shutdown() {
        generation++;
        stopBridge();
        if (tor != null) tor.destroyForcibly();
        tor = null;
        if (tun != null) try { tun.close(); } catch (IOException ignored) { }
        tun = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        Session.vpn = false;
        exitInfo = "";
        mapRoute = -1;
        Session.network = finalStatus;
        Session.refresh(this);
    }

    @Override public void onDestroy() {
        shutdown();
        super.onDestroy();
    }
}
