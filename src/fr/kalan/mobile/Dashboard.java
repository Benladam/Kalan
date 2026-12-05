package fr.kalan.mobile;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.net.VpnService;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import org.json.*;
import java.util.Locale;

public final class Dashboard extends Activity {
    private WebView web;
    private android.widget.FrameLayout frame;

    private boolean systemIsDark() {
        return (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
    private void applyTheme(String mode) {
        boolean dark = "dark".equals(mode) || ("system".equals(mode) && systemIsDark());
        int paper = dark ? 0xff211a30 : 0xfffffcff;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        web.setBackgroundColor(paper);
        frame.setBackgroundColor(paper);
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    private ObservedPosition observed;
    private String pendingGuest;
    private boolean ready, visible, awaitingOverlay;
    private String tab = "atlas";
    private int selectedExit = -1;
    private boolean autoPending;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) setupStep = state.getInt("setupStep");
        AtlasPoint.load(this);
        if (state != null) pendingGuest = state.getString("pendingGuest");
        observed = new ObservedPosition(this, this::render);
        autoPending = state == null && VpnOptions.prefs(this).getBoolean("auto", false);
        if (state != null) { tab = state.getString("tab", "atlas"); selectedExit = state.getInt("exit", -1); }
        if ("fr.kalan.mobile.OPEN_VPN".equals(getIntent().getAction())) tab="vpn";
        web = new WebView(this);
        frame = new android.widget.FrameLayout(this);
        applyTheme(VpnOptions.prefs(this).getString("theme", "system"));
        if (Build.VERSION.SDK_INT >= 35) frame.setOnApplyWindowInsetsListener((v,i) -> {
            android.graphics.Insets b = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return i;
        });
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new AtlasClient(this));
        web.addJavascriptInterface(new Controls(), "Kalan");
        frame.addView(web);
        setContentView(frame);
        web.loadUrl(AtlasClient.ORIGIN + "/ui/index.html");
    }

    private void render() {
        if (!ready || web == null) return;
        JSONObject s = new JSONObject();
        try {
            s.put("observed", observed.reading()).put("locationAllowed", observed.permitted());
            s.put("lat", AtlasPoint.lat).put("lon", AtlasPoint.lon).put("speed", AtlasPoint.speed)
                .put("style", AtlasPoint.style).put("zoom", AtlasPoint.zoom).put("tab", tab)
                .put("gps", Session.gps).put("position", Session.position).put("vpn", Session.vpn)
                .put("network", Session.network).put("route", Integer.signum(TorTunnel.mapRoute))
                .put("floating", MockPosition.floatingEnabled()).put("exit", TorTunnel.exitInfo);
            SharedPreferences cfg=VpnOptions.prefs(this);
            s.put("altitude", AtlasPoint.altitude).put("accuracy", AtlasPoint.accuracy);
            s.put("launcher", currentLauncher());
            s.put("bridge",cfg.getString("bridge","direct")).put("custom",cfg.getString("custom",""))
                .put("auto",cfg.getBoolean("auto",false)).put("selectedOnly",cfg.getBoolean("selectedOnly",false)).put("appCount",VpnOptions.count(this));
            s.put("verbose",cfg.getBoolean("verbose",false)).put("providers",cfg.getString("providers","both")).put("following",MockPosition.following())
                .put("paused",MockPosition.paused()).put("targetStep",MockPosition.targetStep()).put("totalSteps",MockPosition.totalSteps());
        } catch (JSONException ignored) { return; }
        web.evaluateJavascript("window.updateKalan(" + s + ")", null);
    }

    private static final String[] LAUNCHERS = {"Launcher", "AtlasLauncher", "NuitLauncher", "ReliefLauncher"};
    private ComponentName launcher(String alias) {
        return new ComponentName(this, getPackageName() + "." + alias);
    }
    private String currentLauncher() {
        for (String alias : LAUNCHERS)
            if (getPackageManager().getComponentEnabledSetting(launcher(alias)) ==
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return alias;
        return LAUNCHERS[0];
    }

    private void open(String url, String preferred) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        try {
            if (preferred != null) {
                try { startActivity(i.setPackage(preferred)); return; }
                catch (ActivityNotFoundException ignored) { i.setPackage(null); }
            }
            startActivity(i);
        } catch (ActivityNotFoundException e) { message("Aucune application pour ouvrir ce lien."); }
    }
    private void message(String msg) { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); }

    private void toggleVpn() {
        if (Session.vpn) { startService(new Intent(this, TorTunnel.class).setAction(Session.STOP)); return; }
        Intent consent = VpnService.prepare(this);
        if (consent == null) startTunnel();
        else startActivityForResult(consent, 10);
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if ("fr.kalan.mobile.OPEN_VPN".equals(intent.getAction())) {tab="vpn";render();}
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 34) {
            String text = pendingGuest;
            pendingGuest = null;
            if (result == RESULT_OK && text != null && data != null && data.getData() != null) {
                try (java.io.OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    if (out == null) throw new java.io.IOException();
                    out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (java.io.IOException | SecurityException e) {
                    message("Écriture du profil impossible."); return;
                }
                message("Profil de machine virtuelle exporté.");
            }
            return;
        }
        if(request==19 && result==RESULT_OK && data!=null){
            java.util.ArrayList<String> words=data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if(words!=null && !words.isEmpty() && web!=null)web.evaluateJavascript("window.dictatedPlace("+JSONObject.quote(words.get(0))+")",null);
        }
        if (request == 72) {
            boolean next = setupStep == 1 && developerEnabled();
            endGuide();
            if (gpsReady()) message(getString(R.string.gps_ready));
            else if (next) guideGps();
        }
        if (request == 10 && result == RESULT_OK) startTunnel();
    }
    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        if (request == 73 && !isFinishing()) showGpsStep();
        if (request == 17 && visible) {
            observed.start();
            render();
            if (!observed.permitted()) message("Pour afficher le point bleu, autorise la localisation dans les réglages de Kalan.");
        }
    }
    private int setupStep;
    private static final int GUIDE_ID = 718;
    private boolean developerEnabled() {
        return Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0;
    }
    private boolean gpsReady() {
        return developerEnabled() && getSystemService(android.app.AppOpsManager.class).unsafeCheckOpNoThrow(
            android.app.AppOpsManager.OPSTR_MOCK_LOCATION, android.os.Process.myUid(), getPackageName())
            == android.app.AppOpsManager.MODE_ALLOWED;
    }
    private void guideGps() {
        if (!gpsReady() && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !VpnOptions.prefs(this).getBoolean("guideAskedNotifications", false)) {
            VpnOptions.prefs(this).edit().putBoolean("guideAskedNotifications", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 73);
            return;
        }
        showGpsStep();
    }
    private void showGpsStep() {
        if (gpsReady()) { message(getString(R.string.gps_ready)); return; }
        setupStep = developerEnabled() ? 2 : 1;
        String tip = getString(setupStep == 1 ? R.string.enable_dev : R.string.choose_mock);
        Intent settings = new Intent(setupStep == 1 ? Settings.ACTION_DEVICE_INFO_SETTINGS :
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
        android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
        manager.createNotificationChannel(new android.app.NotificationChannel("gps_setup", getString(R.string.gps_setup),
            android.app.NotificationManager.IMPORTANCE_DEFAULT));
        android.app.PendingIntent open = android.app.PendingIntent.getActivity(this, setupStep, settings,
            android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        if (manager.areNotificationsEnabled()) manager.notify(GUIDE_ID, new android.app.Notification.Builder(this,"gps_setup")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle(getString(R.string.gps_setup))
            .setContentText(tip).setStyle(new android.app.Notification.BigTextStyle().bigText(tip))
            .setContentIntent(open).setAutoCancel(true).build());
        new android.app.AlertDialog.Builder(this).setTitle(R.string.gps_setup).setMessage(tip)
            .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                try { startActivityForResult(settings, 72); }
                catch (ActivityNotFoundException ex) { startActivityForResult(new Intent(Settings.ACTION_SETTINGS), 72); }
            }).setNegativeButton(android.R.string.cancel, (dialog, which) -> endGuide())
            .setOnCancelListener(dialog -> endGuide()).show();
    }
    private void endGuide() {
        setupStep = 0;
        getSystemService(android.app.NotificationManager.class).cancel(GUIDE_ID);
    }
    private void startTunnel() { startForegroundService(new Intent(this, TorTunnel.class).putExtra("exit", selectedExit)); }

    private final class Controls {
        @JavascriptInterface public String traffic() {
            if (TorTunnel.mapRoute <= 0) return "";
            long[] stats = org.amnezia.awg.hevtunnel.TProxyService.TProxyGetStats();
            return "[" + stats[1] + "," + stats[3] + "]";
        }
        @JavascriptInterface public void search(String term){
            String results=Core.search(term);
            runOnUiThread(()->{if(visible && web!=null)web.evaluateJavascript("window.cityResults("+JSONObject.quote(term)+","+results+")",null);});
        }
        @JavascriptInterface public void pauseRoute(boolean pause){
            runOnUiThread(() -> { if (visible) MockPosition.pauseRoute(pause); });
        }
        @JavascriptInterface public void route(String json){runOnUiThread(()->{
            if(!visible)return;
            if("[]".equals(json)){MockPosition.cancelRoute();render();return;}
            if (!gpsReady()) { guideGps(); return; }
            startForegroundService(new Intent(Dashboard.this,MockPosition.class).putExtra("route",json));
        });}
        @JavascriptInterface public void providers(String mode){runOnUiThread(()->{
            if(!Session.gps && ("gps".equals(mode)||"network".equals(mode)||"both".equals(mode)))
                VpnOptions.prefs(Dashboard.this).edit().putString("providers",mode).apply();
            render();
        });}
        @JavascriptInterface public boolean privateDns(){
            android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
            for(android.net.Network network:cm.getAllNetworks()){
                android.net.LinkProperties lp=cm.getLinkProperties(network);
                if(lp!=null && lp.getPrivateDnsServerName()!=null)return true;
            }
            return false;
        }
        @JavascriptInterface public String logs(){return TorTunnel.logs();}
        @JavascriptInterface public void copyLogs(){runOnUiThread(()->getSystemService(android.content.ClipboardManager.class)
            .setPrimaryClip(ClipData.newPlainText("Kalan · Tor",TorTunnel.logs())));}
        @JavascriptInterface public void verbose(boolean value){runOnUiThread(()->{
            VpnOptions.prefs(Dashboard.this).edit().putBoolean("verbose",value).apply();render();
        });}
        @JavascriptInterface public void bridge(String mode,String custom) {runOnUiThread(()->{
            if(!visible || Session.vpn)return;
            try {
                JSONObject b=new JSONObject(Core.bridges(mode,custom));
                if(b.has("error")){message(b.getString("error"));return;}
                VpnOptions.prefs(Dashboard.this).edit().putString("bridge",mode).putString("custom",custom).apply();
                render();web.evaluateJavascript("document.getElementById('sheet').close()",null);
            } catch(JSONException e){message("Configuration de pont invalide.");}
        });}
        @JavascriptInterface public String apps() {
            try{return VpnOptions.apps(Dashboard.this).toString();}catch(Exception e){return "[]";}
        }
        @JavascriptInterface public void routing(boolean only,String json) {runOnUiThread(()->{
            if(!visible || Session.vpn)return;
            try{
                JSONArray ids=new JSONArray(json);java.util.Set<String> packages=new java.util.HashSet<>();
                for(int i=0;i<ids.length();i++)packages.add(ids.getString(i));
                if(only && packages.isEmpty()){message("Choisis au moins une application.");return;}
                VpnOptions.prefs(Dashboard.this).edit().putBoolean("selectedOnly",only).putStringSet("packages",packages).apply();
                render();web.evaluateJavascript("document.getElementById('sheet').close()",null);
            } catch(JSONException e){message("Sélection invalide.");}
        });}
        @JavascriptInterface public void autoConnect(boolean enabled){runOnUiThread(()->{
            VpnOptions.prefs(Dashboard.this).edit().putBoolean("auto",enabled).apply();render();
        });}
        @JavascriptInterface public String circuitApps() {
            try{return FlowOwners.apps(Dashboard.this).toString();}catch(JSONException e){return "[]";}
        }
        @JavascriptInterface public void appCircuit(int uid,boolean renew){
            String token=FlowOwners.current(uid);
            if(token==null || TorTunnel.mapRoute<=0)return;
            String result;
            try {
                result=renew?(FlowOwners.renew(uid)?"Nouveau circuit demandé pour les prochaines connexions.":"Application inactive."):
                    VpnOptions.control(Dashboard.this,false,token);
            }catch(Exception e){result="Contrôleur de circuits indisponible.";}
            long[] bytes = FlowOwners.traffic(uid);
            if (bytes != null) result += "\n\nTrafic TCP de cette session\nEnvoyé : " +
                android.text.format.Formatter.formatFileSize(Dashboard.this, bytes[0]) + " · Reçu : " +
                android.text.format.Formatter.formatFileSize(Dashboard.this, bytes[1]);
            String text=JSONObject.quote(result);
            runOnUiThread(()->{if(visible && web!=null)web.evaluateJavascript("window.appCircuitResult("+uid+","+text+")",null);});
        }
        @JavascriptInterface public void circuits(boolean renew){
            if(TorTunnel.mapRoute<=0)return;
            String result;
            try{result=VpnOptions.control(Dashboard.this,renew,null);}catch(Exception e){result="Contrôleur de circuits indisponible.";}
            String js="window.showCircuits("+JSONObject.quote(result)+")";
            runOnUiThread(()->{if(visible && web!=null)web.evaluateJavascript(js,null);});
        }
        @JavascriptInterface public void plan(double lat, double lon, boolean choose) {
            String result = Core.plan(lat, lon);
            runOnUiThread(() -> { if (visible && web != null) web.evaluateJavascript("window.offerExits(" + result + "," + choose + ")", null); });
        }
        @JavascriptInterface public void connect(int id) { runOnUiThread(() -> {
            if (!visible || Session.vpn || (id != -1 && Core.exits(id).isEmpty())) return;
            selectedExit = id; toggleVpn();
        }); }
        @JavascriptInterface public void ready() { runOnUiThread(() -> {
            ready = true;
            render();
            autoConnectIfReady();
        }); }
        @JavascriptInterface public void page(String name) { runOnUiThread(() -> { tab = ("vpn".equals(name) || "device".equals(name)) ? name : "atlas"; }); }
        @JavascriptInterface public void point(double lat, double lon) { runOnUiThread(() -> {
            if (visible) { AtlasPoint.select(Dashboard.this, lat, lon); AtlasPoint.save(); }
        }); }
        @JavascriptInterface public void move(double east, double north, double seconds) {
            runOnUiThread(() -> { if (visible) AtlasPoint.step(Dashboard.this, east, north, seconds); });
        }
        @JavascriptInterface public void save() { runOnUiThread(AtlasPoint::save); }
        @JavascriptInterface public void setLauncher(String chosen) { runOnUiThread(() -> {
            if (!java.util.Arrays.asList(LAUNCHERS).contains(chosen)) return;
            android.content.pm.PackageManager pm = getPackageManager();
            int flags = android.content.pm.PackageManager.DONT_KILL_APP;
            pm.setComponentEnabledSetting(launcher(chosen), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags);
            for (String alias : LAUNCHERS) if (!chosen.equals(alias))
                pm.setComponentEnabledSetting(launcher(alias), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags);
            render();
        }); }
        @JavascriptInterface public void createGuest() {
            String text = Core.createGuest();
            runOnUiThread(() -> {
                if (text == null) message("Génération du profil impossible.");
                else if (web != null) web.evaluateJavascript("window.guestCreated(" + text + ")", null);
            });
        }
        @JavascriptInterface public void exportGuest(String input) {
            String text = Core.validateGuest(input);
            runOnUiThread(() -> {
                if (text == null) { message("Profil de machine virtuelle invalide."); return; }
                if (pendingGuest != null) return;
                pendingGuest = text;
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE, "kalan-materiel.json");
                try { startActivityForResult(save, 34); }
                catch (ActivityNotFoundException e) { pendingGuest = null; message("Sélecteur de fichiers indisponible."); }
            });
        }
        @JavascriptInterface public boolean systemDark() { return systemIsDark(); }
        @JavascriptInterface public void theme(String mode) { runOnUiThread(() -> {
            if (!"dark".equals(mode) && !"light".equals(mode) && !"system".equals(mode)) return;
            VpnOptions.prefs(Dashboard.this).edit().putString("theme", mode).apply();
            applyTheme(mode);
        }); }
        @JavascriptInterface public void measure(boolean hasAltitude, double altitude, double accuracy) { runOnUiThread(() -> {
            if (!Double.isFinite(accuracy) || accuracy < 1 || accuracy > 10000 ||
                (hasAltitude && (!Double.isFinite(altitude) || altitude < -12000 || altitude > 100000))) return;
            AtlasPoint.accuracy = (float)accuracy;
            AtlasPoint.altitude = hasAltitude ? altitude : null;
            AtlasPoint.save();
            MockPosition.publishNow();
            render();
            web.evaluateJavascript("window.measureSaved()", null);
        }); }
        @JavascriptInterface public void speed(int speed) { runOnUiThread(() -> {
            if (speed >= 1 && speed <= 80) { AtlasPoint.speed = speed; AtlasPoint.save(); render(); }
        }); }
        @JavascriptInterface public void style(String style) { runOnUiThread(() -> {
            if ("plan".equals(style) || "night".equals(style) || "aerial".equals(style)) {
                AtlasPoint.style = style; AtlasPoint.save(); render();
            }
        }); }
        @JavascriptInterface public void zoom(int z) { runOnUiThread(() -> {
            AtlasPoint.zoom = Math.max(2, Math.min(19,z)); AtlasPoint.save();
        }); }
        @JavascriptInterface public void action(String value) { runOnUiThread(() -> {
            if (!visible) return;
            switch (value) {
                case "vpn": toggleVpn(); break;
                case "gps":
                    if (Session.gps) stopService(new Intent(Dashboard.this, MockPosition.class));
                    else if (gpsReady()) startForegroundService(new Intent(Dashboard.this, MockPosition.class));
                    else guideGps();
                    break;
                case "bridgeDirectory": open("https://bridges.torproject.org/", null); break;
                case "voice":
                    Intent speech=new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    speech.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    speech.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"fr-FR");
                    try{startActivityForResult(speech,19);}catch(ActivityNotFoundException e){message("La dictée vocale est indisponible sur cet appareil.");}
                    break;
                case "notifications":
                    if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},18);
                    else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
                    break;
                case "battery":
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));break;
                case "licenses": open("https://github.com/Benladam/Kalan/tree/main/assets/licenses",null); break;
                case "report": open("https://github.com/Benladam/Kalan/issues", null); break;
                case "observe":
                    if (observed.permitted()) { observed.start(); render(); }
                    else requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION}, 17);
                    break;
                case "developer":
                    guideGps();
                    break;
                case "wifiSettings":
                    try { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }
                    catch (ActivityNotFoundException e) { message("Réglages Wi-Fi indisponibles."); }
                    break;
                case "vpnSettings":
                    try { startActivity(new Intent(Settings.ACTION_VPN_SETTINGS)); }
                    catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                    break;
                case "floating":
                    if (!Session.gps) { message("Démarre la simulation pour utiliser le joystick flottant."); break; }
                    if (Settings.canDrawOverlays(Dashboard.this)) MockPosition.toggleFloating();
                    else {
                        awaitingOverlay = true;
                        try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
                        catch (ActivityNotFoundException e) { awaitingOverlay = false; message("Autorisation indisponible."); }
                    }
                    break;
                case "google":
                    String coords = String.format(Locale.US, "%.7f,%.7f", AtlasPoint.lat, AtlasPoint.lon);
                    open("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(coords), "com.google.android.apps.maps");
                    break;
                case "osm": open("https://www.openstreetmap.org/copyright", null); break;
                case "ign": open("https://geoservices.ign.fr/bdortho", null); break;
                case "torHelp": open("https://support.torproject.org/tor-vpn/", null); break;
            }
        }); }
    }

    private void autoConnectIfReady() {
        if (!autoPending || !ready || !visible || web == null) return;
        autoPending = false;
        if (Session.vpn) return;
        tab = "vpn";
        render();
        new Thread(() -> {
            String plan = Core.plan(AtlasPoint.lat, AtlasPoint.lon);
            runOnUiThread(() -> { if (visible && web != null) web.evaluateJavascript("window.offerExits(" + plan + ",false)", null); });
        }, "Kalan-Ville").start();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        web.onResume();
        observed.start();
        if (awaitingOverlay) {
            awaitingOverlay = false;
            if (Settings.canDrawOverlays(this) && Session.gps && !MockPosition.floatingEnabled()) MockPosition.toggleFloating();
        }
        render();
        autoConnectIfReady();
    }
    @Override protected void onPause() {
        visible = false;
        observed.stop();
        if (ready) web.evaluateJavascript("window.releaseStick()", null);
        AtlasPoint.save();
        web.onPause();
        super.onPause();
    }
    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(Session.CHANGE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes, f);
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("setupStep", setupStep); out.putString("pendingGuest", pendingGuest); out.putString("tab", tab); out.putInt("exit", selectedExit); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.kalanBack()", value -> { if (!"true".equals(value)) super.onBackPressed(); });
    }
    @Override protected void onStop() { unregisterReceiver(changes); super.onStop(); }
    @Override protected void onDestroy() { ready = false; web.removeJavascriptInterface("Kalan"); web.destroy(); web = null; super.onDestroy(); }
}
