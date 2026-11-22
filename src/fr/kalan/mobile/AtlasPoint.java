package fr.kalan.mobile;

import android.content.Context;
import android.content.SharedPreferences;

final class AtlasPoint {
    private static SharedPreferences prefs;
    static double lat, lon;
    static int speed;
    static String style;
    static int zoom;

    static void load(Context context) {
        if (prefs != null) return;
        prefs = context.getSharedPreferences("Dashboard", Context.MODE_PRIVATE);
        lat = read("lat", 48.8566);
        lon = read("lon", 2.3522);
        if (!MockPosition.valid(lat, lon)) { lat = 48.8566; lon = 2.3522; }
        zoom = prefs.getInt("zoom", 14);
        style = prefs.getString("style", "plan");
        speed = prefs.getInt("speed", 2);
    }

    private static double read(String key, double fallback) {
        try { return Double.parseDouble(prefs.getString(key, "").replace(',', '.')); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    static void save() {
        prefs.edit().putString("lat", Double.toString(lat)).putString("lon", Double.toString(lon))
            .putInt("speed", speed).putInt("zoom", zoom).putString("style", style).apply();
    }

    static void select(Context c, double latitude, double longitude) {
        if (!MockPosition.valid(latitude, longitude)) return;
        lat = latitude;
        lon = longitude;
        MockPosition.publishNow();
        Session.refresh(c);
    }

    // North and east are normalized joystick displacement, dt is elapsed seconds.
    static void step(Context c, double east, double north, double dt) {
        if (!Double.isFinite(east) || !Double.isFinite(north) || !Double.isFinite(dt)) return;
        double scale = speed * Math.min(0.3, Math.max(0, dt)) / Math.max(1, Math.hypot(east, north));
        double newLat = Math.max(-85.0511, Math.min(85.0511, lat + north * scale / 111320));
        double newLon = lon + east * scale / (111320 * Math.cos(Math.toRadians(newLat)));
        select(c, newLat, ((newLon + 540) % 360) - 180);
    }
}
