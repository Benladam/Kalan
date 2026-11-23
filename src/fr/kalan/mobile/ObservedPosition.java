package fr.kalan.mobile;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONException;
import org.json.JSONObject;

/** Foreground observer. A pin selection or a successful write never produces a reading here. */
final class ObservedPosition implements LocationListener {
    private final Activity host;
    private final LocationManager manager;
    private final Runnable redraw;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> clear();
    private static final long MAX_AGE_MS = 30000;
    private Location last;
    private boolean listening;

    ObservedPosition(Activity host, Runnable redraw) {
        this.host = host;
        this.manager = host.getSystemService(LocationManager.class);
        this.redraw = redraw;
    }
    boolean permitted() {
        return host.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || host.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    void start() {
        if (listening || !permitted()) return;
        for (String provider : manager.getAllProviders()) {
            if (!provider.equals("gps") && !provider.equals("network") && !provider.equals("fused")) continue;
            try {
                manager.requestLocationUpdates(provider, 400, 0f, this, Looper.getMainLooper());
                listening = true;
                Location cached = manager.getLastKnownLocation(provider);
                if (cached != null) onLocationChanged(cached);
            } catch (IllegalArgumentException | SecurityException ignored) { }
        }
    }
    void stop() {
        if (listening) manager.removeUpdates(this);
        listening = false;
        handler.removeCallbacks(expire);
        last = null;
    }
    private void clear() { last = null; redraw.run(); }
    @Override public void onLocationChanged(Location fix) {
        long age = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000;
        if (!listening || age < 0 || age >= MAX_AGE_MS || !MockPosition.valid(fix.getLatitude(), fix.getLongitude())) return;
        if (last != null && fix.getElapsedRealtimeNanos() < last.getElapsedRealtimeNanos()) return;
        last = new Location(fix);
        handler.removeCallbacks(expire);
        handler.postDelayed(expire, MAX_AGE_MS-age);
        redraw.run();
    }
    @Override public void onProviderDisabled(String provider) {
        if (last != null && provider.equals(last.getProvider())) clear();
    }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    JSONObject reading() throws JSONException {
        if (last == null || !manager.isLocationEnabled()
            || (last.isFromMockProvider() && last.getElapsedRealtimeNanos() <= MockPosition.lastRemovalNanos)) return null;
        return new JSONObject().put("lat",last.getLatitude()).put("lon",last.getLongitude())
            .put("altitude",last.hasAltitude() ? last.getAltitude() : null)
            .put("accuracy",last.hasAccuracy() ? last.getAccuracy() : 0)
            .put("mock",last.isFromMockProvider());
    }
}
