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

pub struct Browser {
    pub view: WebView,
    pub window: Window,
    _context: WebContext,
}
pub fn apply_position(view: &WebView, p: Option<Point>) -> Result<(), Box<dyn Error>> {
    let core = unsafe { view.controller().CoreWebView2()? };
    let data = match p {
        Some(loc) => json!({"latitude":loc.lat,"longitude":loc.lon,"accuracy":5}),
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
impl Browser {
    pub fn new<T>(
        el: &EventLoopWindowTarget<T>,
        profile: &Path,
        port: u16,
        point: Option<Point>,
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
        apply_position(&view, point)?;
        view.load_url(address)?;
        Ok(Self {
            view,
            window,
            _context: context,
        })
    }
}
