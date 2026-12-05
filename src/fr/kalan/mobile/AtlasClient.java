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
    private static final Pattern TILE = Pattern.compile("/tiles/(plan-fr|aerial)/([0-9]{1,2})/([0-9]{1,6})/([0-9]{1,6})");
    private static final Pattern VECTOR = Pattern.compile("/tiles/vector/([a-zA-Z0-9_-]{1,64})/([0-9]{1,2})/([0-9]{1,6})/([0-9]{1,6})");
    private static final Pattern ASSET = Pattern.compile("/ui/(country-flags\\.png|index\\.html|atlas\\.(js|css)|(features|basemap|leaflet-maplibre)\\.js|(leaflet|maplibre)\\.(js|css)|liberty\\.json|symbols(@2x)?\\.(png|json))");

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
                String mime = path.endsWith(".js") ? "application/javascript" : path.endsWith(".css") ? "text/css" : path.endsWith(".json") ? "application/json" : path.endsWith(".png") ? "image/png" : "text/html";
                return new WebResourceResponse(mime, mime.startsWith("image/") ? null : "UTF-8", context.getAssets().open(path.substring(1)));
            }
            String remote, mime;
            if (path.startsWith("/routing/") || path.equals("/places")) {
                remote=Core.directions(path.equals("/places")?path+"?"+uri.getEncodedQuery():path);
                if(remote.isEmpty())return missing();
                mime="application/json";
            } else if ("/tiles/planet".equals(path)) {
                remote = "https://tiles.openfreemap.org/planet";
                mime = "application/json";
            } else {
                Matcher tile = TILE.matcher(path);
                Matcher vector = VECTOR.matcher(path);
                boolean isVector = vector.matches();
                if (!isVector && !tile.matches()) return missing();
                Matcher match = isVector ? vector : tile;
                int z = Integer.parseInt(match.group(2)), x = Integer.parseInt(match.group(3)), y = Integer.parseInt(match.group(4));
                if (z > 19 || x >= (1 << z) || y >= (1 << z)) return missing();
                if (isVector) {
                    remote = "https://tiles.openfreemap.org/planet/" + match.group(1) + "/" + z + "/" + x + "/" + y + ".pbf";
                    mime = "application/vnd.mapbox-vector-tile";
                } else if ("aerial".equals(match.group(1))) {
                    remote = "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX=" + z + "&TILECOL=" + x + "&TILEROW=" + y;
                    mime = "image/jpeg";
                } else {
                    remote = "https://a.tile.openstreetmap.fr/osmfr/" + z + "/" + x + "/" + y + ".png";
                    mime = "image/png";
                }
            }
            URL url = new URL(remote);
            int route = TorTunnel.mapRoute;
            if (route == 0) return missing();
            Proxy proxy = route > 0 ? new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", route)) : Proxy.NO_PROXY;
            HttpURLConnection connection = (HttpURLConnection)url.openConnection(proxy);
            connection.setRequestProperty("User-Agent", "Kalan/3.1 (Android; https://github.com/Benladam/Kalan)");
            connection.setInstanceFollowRedirects(false);
            if(path.startsWith("/routing/")||path.equals("/places"))connection.setUseCaches(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(18000);
            try {
                if (connection.getResponseCode() != 200 || !connection.getContentType().startsWith(mime)) return missing();
                try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                    byte[] chunk = new byte[8192];
                    int count;
                    while ((count = input.read(chunk)) != -1) {
                        bytes.write(chunk, 0, count);
                        if (bytes.size() > 12000000) return missing();
                    }
                    return new WebResourceResponse(mime, null, new ByteArrayInputStream(bytes.toByteArray()));
                }
            } finally { connection.disconnect(); }
        } catch (IOException | RuntimeException ignored) { return missing(); }
    }

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable",
            Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(new byte[0]));
    }
}
