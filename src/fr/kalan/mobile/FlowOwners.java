package fr.kalan.mobile;

import android.content.Context;
import android.net.ConnectivityManager;
import android.system.OsConstants;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.TreeMap;
import java.util.UUID;

/** Session-local SOCKS credentials isolate new TCP streams by their Android owner. */
public final class FlowOwners {
    private static volatile ConnectivityManager network;
    private static final TreeMap<Integer,String> tokens = new TreeMap<>();
    private static final TreeMap<Integer,Integer> slots = new TreeMap<>();
    static synchronized long[] traffic(int uid) {
        Integer slot = slots.get(uid);
        return slot == null ? null : org.amnezia.awg.hevtunnel.TProxyService.ownerBytes(slot);
    }
    static synchronized void start(Context c) {
        tokens.clear(); slots.clear();
        network=c.getSystemService(ConnectivityManager.class);
    }
    static synchronized void stop() { network=null; tokens.clear(); slots.clear(); }
    public static String token(String src,int sport,String dst,int dport) {
        ConnectivityManager cm=network;
        if(cm!=null) try {
            int uid=cm.getConnectionOwnerUid(OsConstants.IPPROTO_TCP,
                new InetSocketAddress(InetAddress.getByName(src),sport),
                new InetSocketAddress(InetAddress.getByName(dst),dport));
            synchronized(FlowOwners.class) {
                if(uid>=0 && network==cm) {
                    int slot = slots.computeIfAbsent(uid, key -> slots.size() + 1);
                    String credential = tokens.computeIfAbsent(uid, key -> UUID.randomUUID().toString());
                    return slot + ":" + credential;
                }
            }
        } catch (java.io.IOException | RuntimeException ignored) {}
        return "0:" + UUID.randomUUID();
    }
    static synchronized boolean renew(int uid) {
        if(network==null || !tokens.containsKey(uid))return false;
        tokens.put(uid,UUID.randomUUID().toString());return true;
    }
    static synchronized String current(int uid) { return tokens.get(uid); }
    static synchronized JSONArray apps(Context context) throws JSONException {
        JSONArray rows=new JSONArray();
        for(int uid:tokens.keySet()) {
            String[] packages=context.getPackageManager().getPackagesForUid(uid);
            String label=packages==null?"UID "+uid:String.join(", ",packages);
            rows.put(new JSONObject().put("uid",uid).put("label",label));
        }
        return rows;
    }
    private FlowOwners() {}
}
