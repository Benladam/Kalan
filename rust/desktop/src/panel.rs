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
    let parts: Vec<_> = path.strip_prefix("/tiles/")?.split('/').collect();
    if parts.len() != 4 {
        return None;
    }
    let z: u32 = parts[1].parse().ok()?;
    let x: u32 = parts[2].parse().ok()?;
    let y: u32 = parts[3].parse().ok()?;
    if z > 19 || x >= 1 << z || y >= 1 << z {
        return None;
    }
    let (url,mime)=match parts[0]{
        "plan"=>(format!("https://tile.openstreetmap.org/{z}/{x}/{y}.png"),"image/png"),
        "aerial"=>(format!("https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX={z}&TILECOL={x}&TILEROW={y}"),"image/jpeg"),
        _=>return None};
    let local = cache.join(format!("{}-{z}-{x}-{y}", parts[0]));
    if std::fs::metadata(&local)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|m| m.elapsed().ok())
        .is_some_and(|age| age < Duration::from_secs(7 * 86400))
    {
        if let Ok(bytes) = std::fs::read(&local) {
            return Some(response(mime, bytes));
        }
    }
    if route == 0 {
        return None;
    }
    let mut builder = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(18))
        .user_agent("Kalan/3.0 (Windows desktop; fr.kalan.mobile)");
    if route > 0 {
        builder = builder.proxy(ureq::Proxy::new(format!("http://127.0.0.1:{route}")).ok()?);
    }
    let resp = builder.build().get(&url).call().ok()?;
    if resp.content_type() != mime {
        return None;
    }
    let mut bytes = Vec::new();
    resp.into_reader()
        .take(2_000_001)
        .read_to_end(&mut bytes)
        .ok()?;
    if bytes.len() > 2_000_000 {
        return None;
    }
    let _ = std::fs::write(local, &bytes);
    Some(response(mime, bytes))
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
            let path = req.uri().path().to_owned();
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
