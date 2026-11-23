package fr.kalan.mobile;

final class Core {
    static { System.loadLibrary("kalan_android"); }
    static native String directions(String path);
    static native String plan(double lat, double lon);
    static native String exits(int group);
    static native String label(int group);
    static native String observed(String ip);
    static native String bridges(String mode, String custom);
    static native String search(String term);
    static native String createGuest();
    static native String validateGuest(String text);
    static native double[] advance(double lat,double lon,double endLat,double endLon,double dt,double speed);
    static native double[] walk(double lat, double lon, double east, double north, double dt, double speed);
    private Core() {}
}
