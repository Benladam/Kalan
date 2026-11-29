package fr.kalan.validation;

import android.app.*;
import android.content.*;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.WebView;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

public final class Smoke extends Instrumentation {
    private WebView web;
    private Activity activity;

    private WebView webView(View node) {
        if (node instanceof WebView) return (WebView) node;
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView child = webView(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    private String js(String code) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> value = new AtomicReference<>();
        runOnMainSync(() -> web.evaluateJavascript(code, result -> {value.set(result); latch.countDown();}));
        if (!latch.await(10, TimeUnit.SECONDS)) throw new Exception("WebView timeout");
        return value.get();
    }

    private void until(String condition, int seconds) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 1000L * seconds;
        while (SystemClock.elapsedRealtime() < deadline) {
            if ("true".equals(js(condition))) return;
            Thread.sleep(300);
        }
        throw new Exception("Condition expirée : " + condition);
    }

    private boolean testVpn;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        testVpn = "tor".equals(args.getString("mode"));
        start();
    }

    private void verifyVpn(Bundle result) throws Exception {
        js("document.querySelector('nav [data-page=vpn]').click(); $('chooseExit').click()");
        until("$('sheet').open && !$('exitPanel').hidden", 15);
        js("$('exitList').value='-1'; $('exitPanel').requestSubmit()");
        if (android.net.VpnService.prepare(activity) != null)
            throw new Exception("Consentement VPN du téléphone virtuel manquant");
        try {
            until("state.route > 0", 150);
        } catch (Exception timeout) {
            throw new Exception("État VPN : " + js("state.network") + " ; journal : "
                + js("Kalan.logs().split('\\n').slice(-12).join(' | ')"), timeout);
        }
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Bundle> observation = new AtomicReference<>();
        ResultReceiver reply = new ResultReceiver(null) {
            @Override protected void onReceiveResult(int code, Bundle data) {
                observation.set(data);
                finished.countDown();
            }
        };
        Intent probe = new Intent().setClassName("fr.kalan.validation","fr.kalan.validation.NetworkProbe");
        probe.putExtra("reply",reply);
        activity.startActivity(probe);
        if (!finished.await(65, TimeUnit.SECONDS)) throw new Exception("Sonde HTTPS expirée");
        Bundle actual = observation.get();
        if (!actual.getBoolean("vpn") || !actual.getBoolean("tor"))
            throw new Exception("VPN=" + actual.getBoolean("vpn") + ", IsTor=" + actual.getBoolean("tor")
                + ", HTTPS=" + actual.getString("error"));
        result.putString("network","Android TRANSPORT_VPN=true, check.torproject.org IsTor=true");
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent open = new Intent().setClassName("fr.kalan.mobile","fr.kalan.mobile.Dashboard")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = startActivitySync(open);
            runOnMainSync(() -> web = webView(activity.getWindow().getDecorView()));
            until("typeof state !== 'undefined' && !!state", 60);
            if (testVpn) {
                verifyVpn(result);
                result.putString("outcome","PASS");
                finish(Activity.RESULT_OK,result);
                return;
            }
            js("document.querySelector('nav [data-page=device]').click(); $('newGuest').click()");
            until("!$('exportGuest').hidden", 10);
            JSONObject shown = new JSONObject(js("({mac:$('guestMac').textContent,uuid:$('guestUuid').textContent})"));

            js("$('guestLibraryButton').click(); $('guestName').value='Invité Android'; " +
                "$('saveGuestProfile').requestSubmit(); $('close').click(); $('newGuest').click()");
            String uuid = JSONObject.quote(shown.getString("uuid"));
            until("$('guestUuid').textContent!=="+uuid,10);
            js("$('guestLibraryButton').click(); $('guestLibraryRows').querySelector('button').click()");
            until("$('guestUuid').textContent==="+uuid,10);
            // Return a deterministic writable file from the Android document picker in this test.
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, "kalan-materiel.json");
            values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
            Uri output = activity.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (output == null) throw new Exception("Destination introuvable");
            IntentFilter create = new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
            create.addCategory(Intent.CATEGORY_OPENABLE);
            create.addDataType("*/*");
            ActivityMonitor picker = addMonitor(create, new ActivityResult(Activity.RESULT_OK, new Intent().setData(output)), true);
            js("$('exportGuest').click()");
            String contents = "";
            for (int i = 0; i < 40 && contents.isEmpty(); i++) {
                Thread.sleep(250);
                try (java.io.InputStream in = activity.getContentResolver().openInputStream(output);
                     java.util.Scanner scanner = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    contents = scanner.hasNext() ? scanner.next() : "";
                } catch (java.io.FileNotFoundException pending) { /* Android is opening the document. */ }
            }
            if (picker.getHits() != 1) throw new Exception("Sélecteur de document non appelé");
            removeMonitor(picker);
            JSONObject saved = new JSONObject(contents);
            for (String field : new String[]{"mac","uuid"})
                if (!shown.getString(field).equals(saved.getString(field))) throw new Exception(field);
            result.putString("profile", saved.toString());
            js("document.querySelector('nav [data-page=atlas]').click(); $('manual').click(); " +
                "$('lat').value='35.6762'; $('lon').value='139.6503'; $('manualPanel').requestSubmit()");
            until("Math.abs(state.lon-139.6503)<0.00001", 15);
            js("$('gps').click()");
            LocationManager manager = activity.getSystemService(LocationManager.class);
            boolean observed = false;
            for (int i = 0; i < 100 && !observed; i++) {
                Thread.sleep(250);
                Location fix = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                observed = fix != null && fix.isMock() && Math.abs(fix.getLatitude()-35.6762)<0.00001
                    && Math.abs(fix.getLongitude()-139.6503)<0.00001;
            }
            if (!observed) throw new Exception("Tokyo absent du fournisseur GPS Android");
            result.putString("gps","35.6762,139.6503 mock");
            js("$('routesButton').click(); routePoints=[[35.6762,139.6503],[35.6762,139.6603]]; drawRoute(); " +
                "$('routeDirection').value='back'; $('routePlay').click()");
            until("state.following && state.targetStep===2 && state.lon>139.659",15);
            js("$('routePause').click()");
            until("state.paused",10);
            Thread.sleep(400);
            Location held = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Thread.sleep(1200);
            Location latest = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (held == null || latest == null || !latest.isMock() || latest.getSpeed()!=0 ||
                held.distanceTo(latest)>0.01 || latest.getElapsedRealtimeNanos()<=held.getElapsedRealtimeNanos())
                throw new Exception("La pause doit maintenir une position GPS stationnaire et récente");
            js("$('routePause').click()");
            until("!state.paused && state.lon < "+held.getLongitude()+"-0.000002",12);
            js("$('routeStop').click()");
            until("!state.following && state.gps",10);
            result.putString("playback","sens inverse, pause GPS stationnaire et reprise confirmés");
            js("$('gps').click()");
            result.putString("outcome","PASS");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable e) {
            result.putString("error",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
