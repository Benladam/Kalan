use kalan_core::Point;
use serde_json::json;
use std::{error::Error, path::Path};
use tao::{
    event_loop::EventLoopWindowTarget,
    window::{Window, WindowBuilder},
};
use webview2_com::CallDevToolsProtocolMethodCompletedHandler;
use windows::core::HSTRING;
use wry::{
    NewWindowResponse, WebContext, WebView, WebViewBuilder, WebViewBuilderExtWindows,
    WebViewExtWindows,
};

#[derive(Clone, Copy)]
pub struct Measurement {
    pub accuracy: f64,
    pub altitude: Option<f64>,
}

pub struct Browser {
    pub view: WebView,
    pub window: Window,
    _context: WebContext,
}
pub fn apply_position(
    view: &WebView,
    p: Option<Point>,
    measurement: Measurement,
) -> Result<(), Box<dyn Error>> {
    let core = unsafe { view.controller().CoreWebView2()? };
    let data = match p {
        Some(loc) => {
            let mut fix =
                json!({"latitude":loc.lat,"longitude":loc.lon,"accuracy":measurement.accuracy});
            if let Some(height) = measurement.altitude {
                fix["altitude"] = json!(height);
            }
            fix
        }
        None => json!({}),
    };
    CallDevToolsProtocolMethodCompletedHandler::wait_for_async_operation(
        Box::new(move |handler| unsafe {
            core.CallDevToolsProtocolMethod(
                &HSTRING::from("Emulation.setGeolocationOverride"),
                &HSTRING::from(data.to_string()),
                &handler,
            )
            .map_err(webview2_com::Error::WindowsError)
        }),
        Box::new(|result, _| result),
    )?;
    Ok(())
}
// Read through an isolated JavaScript world. A page cannot supply the result by
// replacing navigator.geolocation, and reading never grants a site permission.
fn cdp(
    view: &WebView,
    method: &str,
    args: serde_json::Value,
) -> Result<serde_json::Value, Box<dyn Error>> {
    let core = unsafe { view.controller().CoreWebView2()? };
    let (send, receive) = std::sync::mpsc::channel();
    let method = HSTRING::from(method);
    let args = HSTRING::from(args.to_string());
    CallDevToolsProtocolMethodCompletedHandler::wait_for_async_operation(
        Box::new(move |handler| unsafe {
            core.CallDevToolsProtocolMethod(&method, &args, &handler)
                .map_err(webview2_com::Error::WindowsError)
        }),
        Box::new(move |result, value| {
            result?;
            let _ = send.send(value);
            Ok(())
        }),
    )?;
    Ok(serde_json::from_str(&receive.try_recv()?)?)
}
pub fn observed(view: &WebView) -> Option<serde_json::Value> {
    let tree = cdp(view, "Page.getFrameTree", json!({})).ok()?;
    let id = tree.pointer("/frameTree/frame/id")?.as_str()?;
    let world = cdp(
        view,
        "Page.createIsolatedWorld",
        json!({"frameId":id,"worldName":"KalanObservation"}),
    )
    .ok()?;
    let expression = r#"(async () => {
        const permission = await navigator.permissions.query({name:'geolocation'});
        if (permission.state !== 'granted') { delete globalThis.fix; return null; }
        if (!globalThis.pending) {
            globalThis.pending = true;
            navigator.geolocation.getCurrentPosition(p => {
                globalThis.fix = {lat:p.coords.latitude,lon:p.coords.longitude,accuracy:p.coords.accuracy,altitude:p.coords.altitude,time:p.timestamp};
                globalThis.pending = false;
            }, () => { delete globalThis.fix; globalThis.pending=false; }, {maximumAge:0,timeout:2500});
        }
        return globalThis.fix && Date.now()-globalThis.fix.time<5000 ? globalThis.fix : null;
    })()"#;
    let result=cdp(view,"Runtime.evaluate",json!({"contextId":world["executionContextId"],"expression":expression,"awaitPromise":true,"returnByValue":true})).ok()?;
    let fix = result.pointer("/result/value")?;
    Point::new(fix["lat"].as_f64()?, fix["lon"].as_f64()?)?;
    Some(fix.clone())
}
impl Browser {
    pub fn new<T>(
        el: &EventLoopWindowTarget<T>,
        profile: &Path,
        port: u16,
        point: Option<Point>,
        measurement: Measurement,
        address: &str,
    ) -> Result<Self, Box<dyn Error>> {
        if !address.starts_with("https://") {
            return Err("Utilise une adresse HTTPS.".into());
        }
        let window = WindowBuilder::new()
            .with_title("Navigation Kalan · Tor")
            .with_inner_size(tao::dpi::LogicalSize::new(1050., 720.))
            .build(el)?;
        let mut context = WebContext::new(Some(profile.join(format!("browser-{port}"))));
        let flags=format!("--proxy-server=http://127.0.0.1:{port} --proxy-bypass-list=<-loopback> --force-webrtc-ip-handling-policy=disable_non_proxied_udp --disable-quic --disable-background-networking");
        let view = WebViewBuilder::new_with_web_context(&mut context)
            .with_additional_browser_args(flags)
            .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
            .with_navigation_handler(|url| {
                url == "about:blank" || url.starts_with("https://") || url.starts_with("http://")
            })
            .build(&window)?;
        apply_position(&view, point, measurement)?;
        view.load_url(address)?;
        Ok(Self {
            view,
            window,
            _context: context,
        })
    }
}

#[cfg(feature = "ui-smoke")]
pub fn smoke_observation(view: &WebView) -> Result<Option<serde_json::Value>, Box<dyn Error>> {
    let origin = "https://check.torproject.org";
    let check = cdp(view, "Runtime.evaluate", json!({
        "expression": r#"location.origin === 'https://check.torproject.org' && /"IsTor"\s*:\s*true/.test(document.body?.innerText || '')"#,
        "returnByValue": true
    }))?;
    if check.pointer("/result/value").and_then(|value| value.as_bool()) != Some(true) {
        return Ok(None);
    }
    cdp(view, "Browser.grantPermissions", json!({"origin":origin,"permissions":["geolocation"]}))?;
    let result = cdp(view, "Runtime.evaluate", json!({
        "expression": "new Promise((ok,fail)=>navigator.geolocation.getCurrentPosition(p=>ok([p.coords.latitude,p.coords.longitude]),e=>fail(Error(e.message)),{timeout:7000}))",
        "awaitPromise": true,
        "returnByValue": true
    }))?;
    Ok(result.pointer("/result/value").filter(|p| p.is_array())
        .map(|p| json!({"tor":true,"coordinates":p})))
}
