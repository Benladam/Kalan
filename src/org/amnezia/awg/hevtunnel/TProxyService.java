package org.amnezia.awg.hevtunnel;

/** JNI contract exported by the Hev Android build. */
public final class TProxyService {
    static { System.loadLibrary("hev-socks5-tunnel"); }
    private TProxyService() {}
    public static String isolationToken(String src,int sport,String dst,int dport) {
        return fr.kalan.mobile.FlowOwners.token(src,sport,dst,dport);
    }
    public static native long[] ownerBytes(int slot);
    public static native boolean TProxyIsRunning();
    public static native boolean TProxyStartService(String configuration, int tunFd);
    public static native boolean TProxyStopService();
    public static native long[] TProxyGetStats();
}
