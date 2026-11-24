package fr.kalan.validation;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.ResultReceiver;
import org.json.JSONObject;
import java.net.URL;
import java.util.Scanner;
import javax.net.ssl.HttpsURLConnection;

/** Runs as its own app UID to exercise the Android VPN like any protected app. */
public final class NetworkProbe extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ResultReceiver receiver = getIntent().getParcelableExtra("reply");
        new Thread(() -> {
            Bundle result = new Bundle();
            HttpsURLConnection conn = null;
            try {
                ConnectivityManager manager = getSystemService(ConnectivityManager.class);
                NetworkCapabilities caps = manager.getNetworkCapabilities(manager.getActiveNetwork());
                result.putBoolean("vpn", caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
                conn = (HttpsURLConnection)new URL("https://check.torproject.org/api/ip").openConnection();
                conn.setConnectTimeout(25000);
                conn.setReadTimeout(25000);
                conn.setUseCaches(false);
                try (Scanner reader = new Scanner(conn.getInputStream(), "UTF-8").useDelimiter("\\A")) {
                    result.putBoolean("tor", new JSONObject(reader.next()).getBoolean("IsTor"));
                }
            } catch (Exception e) {
                result.putString("error", e.toString());
            } finally {
                if (conn != null) conn.disconnect();
                receiver.send(0, result);
                runOnUiThread(this::finish);
            }
        }, "test-https").start();
    }
}
