use crate::EventMsg;
use std::{
    borrow::Cow,
    io::Read,
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicI32, Ordering},
        Arc,
    },
    time::Duration,
};
use tao::{event_loop::EventLoopProxy, window::Window};
use wry::{http::Response, NewWindowResponse, WebContext, WebView, WebViewBuilder};

type Page = Response<Cow<'static, [u8]>>;
fn response(content: &str, body: impl Into<Cow<'static, [u8]>>) -> Page {
    Response::builder()
        .header("Content-Type", content)
        .body(body.into())
        .expect("constant response")
}
fn missing() -> Page {
    Response::builder()
        .status(503)
        .header("Cache-Control", "no-store")
        .body(Cow::Borrowed(&[][..]))
        .expect("constant response")
}
const BRIDGE: &str = r#"window.desktopKalan=true;
window.Kalan=new Proxy({}, {get:(_,key)=>(...args)=>window.ipc.postMessage(JSON.stringify([key,...args]))});
"#;
fn file(path: &str) -> Option<Page> {
    macro_rules! asset {
        ($mime:expr,$name:expr) => {
            response(
                $mime,
                &include_bytes!(concat!("../../../assets/ui/", $name))[..],
            )
        };
    }
    Some(match path {
        "/ui/basemap.js" => asset!("application/javascript", "basemap.js"),
        "/ui/maplibre.js" => asset!("application/javascript", "maplibre.js"),
        "/ui/maplibre.css" => asset!("text/css", "maplibre.css"),
        "/ui/leaflet-maplibre.js" => asset!("application/javascript", "leaflet-maplibre.js"),
        "/ui/liberty.json" => asset!("application/json", "liberty.json"),
        "/ui/symbols.json" => asset!("application/json", "symbols.json"),
        "/ui/symbols@2x.json" => asset!("application/json", "symbols@2x.json"),
        "/ui/country-flags.png" => asset!("image/png", "country-flags.png"),
        "/ui/symbols.png" => asset!("image/png", "symbols.png"),
        "/ui/symbols@2x.png" => asset!("image/png", "symbols@2x.png"),
        "/ui/index.html" => asset!("text/html; charset=utf-8", "index.html"),
        "/ui/features.js" => asset!("application/javascript", "features.js"),
        "/ui/atlas.js" => asset!("application/javascript", "atlas.js"),
        "/ui/atlas.css" => asset!("text/css", "atlas.css"),
        "/ui/leaflet.js" => asset!("application/javascript", "leaflet.js"),
        "/ui/leaflet.css" => asset!("text/css", "leaflet.css"),
        _ => return None,
    })
}
fn tile(path: &str, cache: &Path, route: i32) -> Option<Page> {
    if let Some(query) = path.strip_prefix("/places?") {
        let url = kalan_core::route::place_url(query)?;
        return Some(response(
            "application/json",
            fetch(&url, "application/json", route)?,
        ));
    }
    if path.starts_with("/routing/") {
        let url = kalan_core::route::directions_url(path)?;
        return Some(response(
            "application/json",
            fetch(&url, "application/json", route)?,
        ));
    }
    let parts: Vec<_> = path.strip_prefix("/tiles/")?.split('/').collect();
    let (url, mime) = match parts.as_slice() {
        ["planet"] => (
            "https://tiles.openfreemap.org/planet".to_owned(),
            "application/json",
        ),
        [_, z, x, y] | ["vector", _, z, x, y] => {
            let (z, x, y) = (
                z.parse::<u32>().ok()?,
                x.parse::<u32>().ok()?,
                y.parse::<u32>().ok()?,
            );
            if z > 19 || x >= 1 << z || y >= 1 << z {
                return None;
            }
            match parts.as_slice() {
                ["vector", edition, ..] if parts.len()==5 && !edition.is_empty() && edition.len()<=64 && edition.bytes().all(|c| c.is_ascii_alphanumeric() || c==b'_' || c==b'-') =>
                    (format!("https://tiles.openfreemap.org/planet/{edition}/{z}/{x}/{y}.pbf"), "application/vnd.mapbox-vector-tile"),
                ["plan-fr", ..] => (format!("https://a.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png"), "image/png"),
                ["aerial", ..] => (format!("https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX={z}&TILECOL={x}&TILEROW={y}"), "image/jpeg"),
                _ => return None,
            }
        }
        _ => return None,
    };
    let local = cache.join(parts.join("-"));
    if std::fs::metadata(&local)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|m| m.elapsed().ok())
        .is_some_and(|age| {
            age < Duration::from_secs(if parts[0] == "planet" {
                3600
            } else {
                7 * 86400
            })
        })
    {
        if let Ok(bytes) = std::fs::read(&local) {
            return Some(response(mime, bytes));
        }
    }
    let bytes = fetch(&url, mime, route)?;
    let _ = std::fs::write(local, &bytes);
    Some(response(mime, bytes))
}
fn fetch(url: &str, mime: &str, route: i32) -> Option<Vec<u8>> {
    if route == 0 {
        return None;
    }
    let mut builder = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(18))
        .user_agent("Kalan/3.1 (Windows; https://github.com/Benladam/Kalan)");
    if route > 0 {
        builder = builder.proxy(ureq::Proxy::new(format!("http://127.0.0.1:{route}")).ok()?);
    }
    let resp = builder.build().get(url).call().ok()?;
    if resp.content_type() != mime {
        return None;
    }
    let mut bytes = Vec::new();
    resp.into_reader()
        .take(12_000_001)
        .read_to_end(&mut bytes)
        .ok()?;
    if bytes.len() > 12_000_000 {
        return None;
    }
    Some(bytes)
}
pub fn build(
    window: &Window,
    context: &mut WebContext,
    cache: PathBuf,
    route: Arc<AtomicI32>,
    events: EventLoopProxy<EventMsg>,
) -> wry::Result<WebView> {
    let _ = std::fs::create_dir_all(&cache);
    WebViewBuilder::new_with_web_context(context)
        .with_initialization_script(BRIDGE)
        .with_asynchronous_custom_protocol("kalan".into(), move |_, req, reply| {
            let path = if req.uri().path() == "/places" {
                req.uri().path_and_query().map(|v| v.as_str()).unwrap_or("")
            } else {
                req.uri().path()
            }
            .to_owned();
            if let Some(page) = file(&path) {
                reply.respond(page);
                return;
            }
            let cache = cache.clone();
            let route = route.load(Ordering::Acquire);
            std::thread::spawn(move || {
                reply.respond(tile(&path, &cache, route).unwrap_or_else(missing))
            });
        })
        .with_ipc_handler(move |r| {
            if let Ok(msg) = serde_json::from_str(r.body()) {
                let _ = events.send_event(EventMsg::Command(msg));
            }
        })
        .with_navigation_handler(|u| {
            u == "kalan://localhost/ui/index.html"
                || u == "http://kalan.localhost/ui/index.html"
                || u == "about:blank"
        })
        .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
        .with_url("kalan://localhost/ui/index.html")
        .build(window)
}
