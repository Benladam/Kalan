package fr.kalan.mobile;

import android.content.Context;
import android.content.SharedPreferences;

final class AtlasPoint {
    private static SharedPreferences prefs;
    static double lat, lon;
    static int speed;
    static Double altitude;
    static float accuracy;
    static String style;
    static int zoom;
    static float motionSpeed, bearing;
    static long motionTime;

    static void load(Context context) {
        if (prefs != null) return;
        prefs = context.getSharedPreferences("Dashboard", Context.MODE_PRIVATE);
        lat = read("lat", 48.8566);
        lon = read("lon", 2.3522);
        if (!MockPosition.valid(lat, lon)) { lat = 48.8566; lon = 2.3522; }
        zoom = prefs.getInt("zoom", 14);
        style = prefs.getString("style", "plan");
        speed = prefs.getInt("speed", 2);
        double height = read("altitude", Double.NaN);
        altitude = Double.isFinite(height) && height >= -12000 && height <= 100000 ? height : null;
        accuracy = prefs.getFloat("accuracy", 5f);
        if (!Float.isFinite(accuracy) || accuracy < 1 || accuracy > 10000) accuracy = 5f;
    }

    private static double read(String key, double fallback) {
        try { return Double.parseDouble(prefs.getString(key, "").replace(',', '.')); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    static void save() {
        if (prefs == null) return;
        prefs.edit().putString("lat", Double.toString(lat)).putString("lon", Double.toString(lon))
            .putString("altitude", altitude == null ? null : altitude.toString()).putFloat("accuracy", accuracy)
            .putInt("speed", speed).putInt("zoom", zoom).putString("style", style).apply();
    }

    static void select(Context c, double latitude, double longitude) {
        if (!MockPosition.valid(latitude, longitude)) return;
        MockPosition.cancelRoute();
        motionSpeed = 0;
        update(c, latitude, longitude);
    }

    private static void update(Context c, double latitude, double longitude) {
        lat = latitude;
        lon = longitude;
        MockPosition.publishNow();
        Session.refresh(c);
    }

    // North and east are normalized joystick displacement, dt is elapsed seconds.
    static void step(Context c, double east, double north, double dt) {
        if (!Double.isFinite(east) || !Double.isFinite(north) || !Double.isFinite(dt)) return;
        double[] next = Core.walk(lat, lon, east, north, dt, speed);
        if (next != null) {
            MockPosition.cancelRoute();
            motionSpeed = (float)(speed * Math.min(1, Math.hypot(east, north)));
            if (motionSpeed > 0) bearing = (float)((Math.toDegrees(Math.atan2(east, north)) + 360) % 360);
            motionTime = android.os.SystemClock.elapsedRealtime();
            update(c, next[0], next[1]);
        }
    }
}
