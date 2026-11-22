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
    private boolean ready, visible, awaitingOverlay;
    private String tab = "atlas";
    private int selectedExit = -1;
    private boolean autoPending;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        AtlasPoint.load(this);
        autoPending = state == null && VpnOptions.prefs(this).getBoolean("auto", false);
        if (state != null) { tab = state.getString("tab", "atlas"); selectedExit = state.getInt("exit", -1); }
        web = new WebView(this);
        int paper = 0xfffaf9f5;
        web.setBackgroundColor(paper);
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.setBackgroundColor(paper);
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
            s.put("lat", AtlasPoint.lat).put("lon", AtlasPoint.lon).put("speed", AtlasPoint.speed)
                .put("style", AtlasPoint.style).put("zoom", AtlasPoint.zoom).put("tab", tab)
                .put("gps", Session.gps).put("position", Session.position).put("vpn", Session.vpn)
                .put("network", Session.network).put("route", Integer.signum(TorTunnel.mapRoute))
                .put("floating", MockPosition.floatingEnabled()).put("exit", TorTunnel.exitInfo);
            SharedPreferences cfg=VpnOptions.prefs(this);
            s.put("bridge",cfg.getString("bridge","direct")).put("custom",cfg.getString("custom",""))
                .put("auto",cfg.getBoolean("auto",false)).put("selectedOnly",cfg.getBoolean("selectedOnly",false)).put("appCount",VpnOptions.count(this));
            s.put("verbose",cfg.getBoolean("verbose",false)).put("providers",cfg.getString("providers","both")).put("following",MockPosition.following());
        } catch (JSONException ignored) { return; }
        web.evaluateJavascript("window.updateKalan(" + s + ")", null);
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
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 10 && result == RESULT_OK) startTunnel();
    }
    private void startTunnel() { startForegroundService(new Intent(this, TorTunnel.class).putExtra("exit", selectedExit)); }

    private final class Controls {
        @JavascriptInterface public void search(String term){
            String results=Core.search(term);
            runOnUiThread(()->{if(visible && web!=null)web.evaluateJavascript("window.cityResults("+JSONObject.quote(term)+","+results+")",null);});
        }
        @JavascriptInterface public void route(String json){runOnUiThread(()->{
            if(!visible)return;
            if("[]".equals(json)){MockPosition.cancelRoute();render();return;}
            startForegroundService(new Intent(Dashboard.this,MockPosition.class).putExtra("route",json));
        });}
        @JavascriptInterface public void providers(String mode){runOnUiThread(()->{
            if(!Session.gps && ("gps".equals(mode)||"network".equals(mode)||"both".equals(mode)))
                VpnOptions.prefs(Dashboard.this).edit().putString("providers",mode).apply();
            render();
        });}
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
        @JavascriptInterface public void circuits(boolean renew){
            if(TorTunnel.mapRoute<=0)return;
            String result;
            try{result=VpnOptions.control(Dashboard.this,renew);}catch(Exception e){result="Contrôleur de circuits indisponible.";}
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
        @JavascriptInterface public void page(String name) { runOnUiThread(() -> { tab = "vpn".equals(name) ? "vpn" : "atlas"; }); }
        @JavascriptInterface public void point(double lat, double lon) { runOnUiThread(() -> {
            if (visible) { AtlasPoint.select(Dashboard.this, lat, lon); AtlasPoint.save(); }
        }); }
        @JavascriptInterface public void move(double east, double north, double seconds) {
            runOnUiThread(() -> { if (visible) AtlasPoint.step(Dashboard.this, east, north, seconds); });
        }
        @JavascriptInterface public void save() { runOnUiThread(AtlasPoint::save); }
        @JavascriptInterface public void speed(int speed) { runOnUiThread(() -> {
            if (speed == 2 || speed == 6 || speed == 20) { AtlasPoint.speed = speed; AtlasPoint.save(); render(); }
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
                    else startForegroundService(new Intent(Dashboard.this, MockPosition.class));
                    break;
                case "developer":
                    try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
                    catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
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
        if (awaitingOverlay) {
            awaitingOverlay = false;
            if (Settings.canDrawOverlays(this) && Session.gps && !MockPosition.floatingEnabled()) MockPosition.toggleFloating();
        }
        render();
        autoConnectIfReady();
    }
    @Override protected void onPause() {
        visible = false;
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
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("tab", tab); out.putInt("exit", selectedExit); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.kalanBack()", value -> { if (!"true".equals(value)) super.onBackPressed(); });
    }
    @Override protected void onStop() { unregisterReceiver(changes); super.onStop(); }
    @Override protected void onDestroy() { ready = false; web.removeJavascriptInterface("Kalan"); web.destroy(); web = null; super.onDestroy(); }
}
