package fr.kalan.mobile;

import android.app.Service;
import android.content.Intent;
import android.location.*;
import android.os.*;
import java.util.ArrayList;
import java.util.Locale;

public final class MockPosition extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> owned = new ArrayList<>();
    private LocationManager manager;
    private static MockPosition active;
    private FloatingStick floating;
    private String finalStatus = "Position réelle";

    static boolean valid(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }

    private final Runnable emit = new Runnable() {
        public void run() {
            try {
                sendFix();
                handler.postDelayed(this, 1000);
            } catch (RuntimeException ex) { fail(); }
        }
    };

    private void sendFix() {
        for (String provider : owned) {
            Location fix = new Location(provider);
            fix.setLatitude(AtlasPoint.lat);
            fix.setLongitude(AtlasPoint.lon);
            fix.setAccuracy(5f);
            fix.setTime(System.currentTimeMillis());
            fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            manager.setTestProviderLocation(provider, fix);
        }
    }

    static void publishNow() {
        if (active != null) try { active.sendFix(); } catch (RuntimeException ex) { active.fail(); }
    }

    static boolean floatingEnabled() { return active != null && active.floating != null; }

    static void toggleFloating() {
        if (active == null) return;
        if (active.floating != null) active.closeFloating();
        else {
            try { active.floating = new FloatingStick(active); }
            catch (RuntimeException e) { android.widget.Toast.makeText(active, "Affichage superposé indisponible", 0).show(); }
        }
        Session.refresh(active);
    }

    private void closeFloating() {
        if (floating != null) { floating.close(); floating = null; }
    }

    private void fail() {
        finalStatus = "Simulation arrêtée. Vérifie le choix de Kalan dans les options de développement.";
        stopSelf();
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || Session.STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        Session.foreground(this, 2, "Position simulée", "Simulation des coordonnées en cours");
        AtlasPoint.load(this);
        manager = getSystemService(LocationManager.class);
        try {
            if (owned.isEmpty()) {
                for (String name : new String[]{"gps", "network", "fused"}) {
                    if (!name.equals("gps") && !manager.getAllProviders().contains(name)) continue;
                    manager.addTestProvider(name, false, false, false, false, true, true, true, 1, 1);
                    owned.add(name);
                    manager.setTestProviderEnabled(name, true);
                }
            }
            handler.removeCallbacks(emit);
            sendFix();
            handler.postDelayed(emit, 1000);
            active = this;
            Session.gps = true;
            Session.position = "Simulation active";
            Session.refresh(this);
        } catch (RuntimeException ex) { fail(); }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        closeFloating();
        active = null;
        AtlasPoint.save();
        handler.removeCallbacks(emit);
        for (String name : owned) {
            try { manager.removeTestProvider(name); } catch (RuntimeException ignored) { }
        }
        Session.gps = false;
        Session.position = finalStatus;
        Session.refresh(this);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
