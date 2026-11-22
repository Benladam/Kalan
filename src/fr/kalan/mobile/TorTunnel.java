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
            vpn.addDisallowedApplication(getPackageName());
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
            File binary = new File(getApplicationInfo().nativeLibraryDir, "libtor.so");
            tor = new ProcessBuilder(binary.toString(), "--ignore-missing-torrc", "-f", new File(data, "torrc").toString(),
                "--DataDirectory", data.toString(), "--SocksPort", "127.0.0.1:" + port,
                "--HTTPTunnelPort", "127.0.0.1:" + httpPort,
                "--ClientOnly", "1", "--Log", "notice stdout", "--__OwningControllerProcess",
                String.valueOf(android.os.Process.myPid())).redirectErrorStream(true).start();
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
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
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
            TProxyService.TProxyStartService(config.toString(), tun.getFd());
            bridge = true;
            mapRoute = httpPort;
            status("Tor connecté");
        } catch (LinkageError error) { status("Tunnel indisponible · trafic bloqué"); }
    }

    private void stopBridge() {
        mapRoute = 0;
        if (bridge) {
            TProxyService.TProxyStopService();
            bridge = false;
        }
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
        mapRoute = -1;
        Session.network = finalStatus;
        Session.refresh(this);
    }

    @Override public void onDestroy() {
        shutdown();
        super.onDestroy();
    }
}
