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
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        AtlasPoint.load(this);
        if (state != null) tab = state.getString("tab", "atlas");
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
                .put("floating", MockPosition.floatingEnabled());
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
        if (consent == null) startForegroundService(new Intent(this, TorTunnel.class));
        else startActivityForResult(consent, 10);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 10 && result == RESULT_OK) startForegroundService(new Intent(this, TorTunnel.class));
    }

    private final class Controls {
        @JavascriptInterface public void ready() { runOnUiThread(() -> { ready = true; render(); }); }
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
            }
        }); }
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
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("tab", tab); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.kalanBack()", value -> { if (!"true".equals(value)) super.onBackPressed(); });
    }
    @Override protected void onStop() { unregisterReceiver(changes); super.onStop(); }
    @Override protected void onDestroy() { ready = false; web.removeJavascriptInterface("Kalan"); web.destroy(); web = null; super.onDestroy(); }
}
