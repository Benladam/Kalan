package fr.kalan.mobile;

import android.app.Service;
import android.content.Intent;
import android.location.*;
import android.os.*;
import java.util.ArrayList;

public final class MockPosition extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> owned = new ArrayList<>();
    private LocationManager manager;
    private static MockPosition active;
    static long lastRemovalNanos;
    private FloatingStick floating;
    private org.json.JSONArray route;
    private int waypoint;
    private boolean paused;
    static int totalSteps(){ return following() ? active.route.length() : 0; }
    static int targetStep(){ return following() ? active.waypoint + 1 : 0; }
    static boolean paused(){ return following() && active.paused; }
    static void pauseRoute(boolean pause){
        if (!following() || active.paused == pause) return;
        active.paused = pause;
        active.lastTick = SystemClock.elapsedRealtime();
        AtlasPoint.motionSpeed = 0;
        publishNow();
        Session.refresh(active);
    }
    private long lastTick;
    static boolean following(){return active != null && active.route != null;}
    static void cancelRoute(){
        if(active != null && active.route != null){
            active.route=null;
            AtlasPoint.motionSpeed=0;
            AtlasPoint.save();
        }
    }
    private String finalStatus = "Position réelle";

    static boolean valid(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }

    private final Runnable emit = new Runnable() {
        public void run() {
            try {
                if(route!=null && !paused) advanceRoute();
                sendFix();
                handler.postDelayed(this, route==null?1000:250);
            } catch (Exception ex) { fail(); }
        }
    };

    private void advanceRoute() throws org.json.JSONException {
        long now=SystemClock.elapsedRealtime();
        org.json.JSONArray target=route.getJSONArray(waypoint);
        double[] next=Core.advance(AtlasPoint.lat,AtlasPoint.lon,target.getDouble(0),target.getDouble(1),(now-lastTick)/1000.0,AtlasPoint.speed);
        lastTick=now;
        if(next==null)throw new IllegalArgumentException("Étape invalide");
        if (next[0] != AtlasPoint.lat || next[1] != AtlasPoint.lon) {
            float[] leg = new float[2];
            Location.distanceBetween(AtlasPoint.lat, AtlasPoint.lon, next[0], next[1], leg);
            AtlasPoint.bearing = (leg[1] + 360f) % 360f;
        }
        AtlasPoint.lat=next[0];AtlasPoint.lon=next[1];AtlasPoint.motionSpeed=AtlasPoint.speed;AtlasPoint.motionTime=now;
        if(next[2]==1 && ++waypoint==route.length()){route=null;AtlasPoint.motionSpeed=0;AtlasPoint.save();}
        Session.refresh(this);
    }

    private void sendFix() {
        for (String provider : owned) {
            Location fix = new Location(provider);
            fix.setLatitude(AtlasPoint.lat);
            fix.setLongitude(AtlasPoint.lon);
            fix.setAccuracy(AtlasPoint.accuracy);
            if (AtlasPoint.altitude != null) fix.setAltitude(AtlasPoint.altitude);
            float speed = SystemClock.elapsedRealtime() - AtlasPoint.motionTime < 400 ? AtlasPoint.motionSpeed : 0;
            fix.setSpeed(speed);
            if (speed > 0) fix.setBearing(AtlasPoint.bearing);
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
                String mode=VpnOptions.prefs(this).getString("providers","both");
                for (String name : new String[]{"gps", "network", "fused"}) {
                    if(!"both".equals(mode) && !name.equals(mode))continue;
                    if (!name.equals("gps") && !manager.getAllProviders().contains(name)) continue;
                    manager.addTestProvider(name, false, false, false, false, true, true, true, 1, 1);
                    owned.add(name);
                    manager.setTestProviderEnabled(name, true);
                }
                if(owned.isEmpty())throw new IllegalStateException("Fournisseur indisponible");
            }
            if(i.hasExtra("route")){
                route=new org.json.JSONArray(i.getStringExtra("route"));
                if(route.length()<2 || route.length()>500)throw new IllegalArgumentException("Tracé invalide");
                for(int n=0;n<route.length();n++){
                    org.json.JSONArray point=route.getJSONArray(n);
                    if(!valid(point.getDouble(0),point.getDouble(1)))throw new IllegalArgumentException("Point invalide");
                }
                AtlasPoint.lat=route.getJSONArray(0).getDouble(0);AtlasPoint.lon=route.getJSONArray(0).getDouble(1);
                paused=false;waypoint=1;lastTick=SystemClock.elapsedRealtime();
            }
            handler.removeCallbacks(emit);
            sendFix();
            handler.postDelayed(emit, 1000);
            active = this;
            Session.gps = true;
            Session.position = "Simulation active";
            Session.refresh(this);
        } catch (Exception ex) { fail(); }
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
        if (!owned.isEmpty()) lastRemovalNanos=SystemClock.elapsedRealtimeNanos();
        Session.gps = false;
        Session.position = finalStatus;
        Session.refresh(this);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
