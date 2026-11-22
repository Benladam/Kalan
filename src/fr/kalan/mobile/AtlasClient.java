package fr.kalan.mobile;

import android.content.Context;
import android.net.Uri;
import android.net.http.HttpResponseCache;
import android.webkit.*;
import java.io.*;
import java.net.*;
import java.util.Collections;
import java.util.regex.*;

final class AtlasClient extends WebViewClient {
    static final String ORIGIN = "https://appassets.androidplatform.net";
    private final Context context;
    private static final Pattern TILE = Pattern.compile("/tiles/(plan|aerial)/([0-9]{1,2})/([0-9]{1,6})/([0-9]{1,6})");
    private static final Pattern ASSET = Pattern.compile("/ui/(index\\.html|atlas\\.(js|css)|features\\.js|leaflet\\.(js|css))");

    AtlasClient(Context context) {
        this.context = context;
        try {
            if (HttpResponseCache.getInstalled() == null)
                HttpResponseCache.install(new File(context.getCacheDir(), "atlas-http"), 48L * 1024 * 1024);
        } catch (IOException ignored) { }
    }

    @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }

    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        String path = uri.getPath();
        if (!ORIGIN.equals(uri.getScheme() + "://" + uri.getAuthority()) || path == null) return missing();
        try {
            if (ASSET.matcher(path).matches()) {
                String mime = path.endsWith(".js") ? "application/javascript" : path.endsWith(".css") ? "text/css" : "text/html";
                return new WebResourceResponse(mime, "UTF-8", context.getAssets().open(path.substring(1)));
            }
            Matcher tile = TILE.matcher(path);
            if (!tile.matches()) return missing();
            int z = Integer.parseInt(tile.group(2)), x = Integer.parseInt(tile.group(3)), y = Integer.parseInt(tile.group(4));
            if (z > 19 || x >= (1 << z) || y >= (1 << z)) return missing();
            boolean aerial = "aerial".equals(tile.group(1));
            URL url = new URL(aerial
                ? "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX=" + z + "&TILECOL=" + x + "&TILEROW=" + y
                : "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png");
            int route = TorTunnel.mapRoute;
            if (route == 0) return missing();
            Proxy proxy = route > 0 ? new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", route)) : Proxy.NO_PROXY;
            HttpURLConnection connection = (HttpURLConnection)url.openConnection(proxy);
            connection.setRequestProperty("User-Agent", "Kalan/2.0 (Android; fr.kalan.mobile)");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(18000);
            try {
                if (connection.getResponseCode() != 200 || !connection.getContentType().startsWith("image/")) return missing();
                try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                    byte[] chunk = new byte[8192];
                    int count;
                    while ((count = input.read(chunk)) != -1) {
                        bytes.write(chunk, 0, count);
                        if (bytes.size() > 2000000) return missing();
                    }
                    return new WebResourceResponse(aerial ? "image/jpeg" : "image/png", null, new ByteArrayInputStream(bytes.toByteArray()));
                }
            } finally { connection.disconnect(); }
        } catch (IOException | RuntimeException ignored) { return missing(); }
    }

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable",
            Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(new byte[0]));
    }
}
