package org.amnezia.awg.hevtunnel;

/** JNI contract exported by the Hev Android build. */
public final class TProxyService {
    static { System.loadLibrary("hev-socks5-tunnel"); }
    private TProxyService() {}
    public static native void TProxyStartService(String configuration, int tunFd);
    public static native void TProxyStopService();
    public static native long[] TProxyGetStats();
}
