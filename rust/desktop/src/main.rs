#![windows_subsystem = "windows"]
mod browser;
mod network;
mod panel;
use kalan_core::{catalog, Point};
use serde_json::{json, Value};
use std::{
    error::Error,
    fs,
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicI32, Ordering},
        Arc,
    },
};
use tao::{
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy, EventLoopWindowTarget},
    window::WindowBuilder,
};
use windows::{
    core::HSTRING,
    Win32::UI::WindowsAndMessaging::{MessageBoxW, MB_ICONERROR, MB_OK},
};
use wry::{WebContext, WebView};
type Result<T> = std::result::Result<T, Box<dyn Error>>;
pub enum EventMsg {
    Command(Value),
    GuestEnded(bool),
    Progress(u64, u8),
    Ended(u64),
    Verified(u64, String),
}
struct App {
    point: Point,
    measurement: browser::Measurement,
    guest_running: bool,
    speed: i32,
    bridge: String,
    custom: String,
    path: std::collections::VecDeque<Point>,
    path_paused: bool,
    path_total: usize,
    last_tick: std::time::Instant,
    zoom: i32,
    style: String,
    tab: String,
    gps: bool,
    network: String,
    exit: String,
    run: u64,
    tunnel: Option<network::Tunnel>,
    browser: Option<browser::Browser>,
    route: Arc<AtomicI32>,
    state: PathBuf,
    base: PathBuf,
}
impl App {
    fn load(state: PathBuf, base: PathBuf) -> Self {
        let val = fs::read(state.join("position.json"))
            .ok()
            .and_then(|s| serde_json::from_slice::<Value>(&s).ok())
            .unwrap_or_default();
        let point = val["lat"]
            .as_f64()
            .zip(val["lon"].as_f64())
            .and_then(|(a, b)| Point::new(a, b))
            .unwrap_or(Point {
                lat: 48.8566,
                lon: 2.3522,
            });
        Self {
            point,
            guest_running: false,
            measurement: browser::Measurement {
                accuracy: val["accuracy"]
                    .as_f64()
                    .filter(|v| (1.0..=10000.0).contains(v))
                    .unwrap_or(5.0),
                altitude: val["altitude"]
                    .as_f64()
                    .filter(|v| (-12000.0..=100000.0).contains(v)),
            },
            bridge: val["bridge"].as_str().unwrap_or("direct").to_owned(),
            custom: val["custom"].as_str().unwrap_or("").to_owned(),
            path: Default::default(),
            path_paused: false,
            path_total: 0,
            last_tick: std::time::Instant::now(),
            style: val["style"]
                .as_str()
                .filter(|s| matches!(*s, "night" | "aerial"))
                .unwrap_or("plan")
                .into(),
            speed: val["speed"]
                .as_i64()
                .filter(|s| (1..=80).contains(s))
                .unwrap_or(2) as i32,
            zoom: val["zoom"].as_i64().unwrap_or(14).clamp(2, 19) as i32,
            tab: "atlas".into(),
            gps: false,
            network: "Déconnecté".into(),
            exit: String::new(),
            run: 0,
            tunnel: None,
            browser: None,
            route: Arc::new(AtomicI32::new(-1)),
            state,
            base,
        }
    }
    fn save(&self) {
        let _=fs::write(self.state.join("position.json"),json!({"lat":self.point.lat,"lon":self.point.lon,"accuracy":self.measurement.accuracy,"altitude":self.measurement.altitude,"style":self.style,"speed":self.speed,"zoom":self.zoom,"bridge":self.bridge,"custom":self.custom}).to_string());
    }
    fn render(&self, ui: &WebView) {
        let state = json!({"lat":self.point.lat,"lon":self.point.lon,"accuracy":self.measurement.accuracy,"altitude":self.measurement.altitude,"style":self.style,"speed":self.speed,"zoom":self.zoom,"tab":self.tab,"gps":self.gps,"position":"Position réelle","vpn":self.tunnel.is_some(),"floating":false,"browserOpen":self.browser.is_some(),"route":self.route.load(Ordering::Acquire).signum(),"network":self.network,"exit":self.exit,"bridge":self.bridge,"custom":self.custom,"following":!self.path.is_empty(),"paused":!self.path.is_empty() && self.path_paused,"totalSteps":if self.path.is_empty(){0}else{self.path_total},"targetStep":if self.path.is_empty(){0}else{self.path_total-self.path.len()+1}});
        let _ = ui.evaluate_script(&format!("window.updateKalan?.({state})"));
    }
    fn stop(&mut self) {
        self.run += 1;
        self.browser = None;
        self.tunnel = None;
        self.route.store(-1, Ordering::Release);
        self.exit.clear();
        self.network = "Déconnecté".into();
    }
    fn locate(&mut self) -> Result<()> {
        if let Some(browser) = &self.browser {
            if let Err(e) = browser::apply_position(
                &browser.view,
                self.gps.then_some(self.point),
                self.measurement,
            ) {
                self.browser = None;
                return Err(e);
            }
        }
        Ok(())
    }
    fn browse(&mut self, el: &EventLoopWindowTarget<EventMsg>, url: &str) -> Result<()> {
        if self.route.load(Ordering::Acquire) <= 0 {
            return Err("Connecte d’abord Tor.".into());
        }
        if !url.starts_with("https://") {
            return Err("L’adresse doit commencer par https://".into());
        }
        if let Some(b) = &self.browser {
            b.view.load_url(url)?;
            b.window.set_focus();
            return Ok(());
        }
        let port = self.tunnel.as_ref().ok_or("Tor déconnecté")?.port;
        self.browser = Some(browser::Browser::new(
            el,
            &self.state,
            port,
            self.gps.then_some(self.point),
            self.measurement,
            url,
        )?);
        Ok(())
    }
    fn command(
        &mut self,
        args: Value,
        ui: &WebView,
        el: &EventLoopWindowTarget<EventMsg>,
        events: &EventLoopProxy<EventMsg>,
    ) -> Result<()> {
        let number = |i: usize| args[i].as_f64().ok_or("Nombre manquant");
        match args[0].as_str().unwrap_or("") {
            "createGuest" => {
                let profile = kalan_core::hardware::GuestProfile::new()?;
                ui.evaluate_script(&format!("window.guestCreated({})", json!(profile)))?;
            }
            "bootGuest" => {
                let start = (|| -> Result<std::process::Child> {
                    if self.guest_running {
                        return Err("Une machine Kalan est déjà ouverte.".into());
                    }
                    let profile =
                        kalan_core::hardware::GuestProfile::parse(args[1].as_str().unwrap_or(""))?;
                    let mut cmd =
                        profile.live_command(Path::new(args[2].as_str().unwrap_or("")))?;
                    use std::os::windows::process::CommandExt;
                    cmd.creation_flags(0x08000000);
                    Ok(cmd.spawn().map_err(|e| if e.kind()==std::io::ErrorKind::NotFound {
                        std::io::Error::new(e.kind(),"QEMU est introuvable. Installe QEMU et ajoute son dossier au PATH.")
                    } else {e})?)
                })();
                let msg = match start {
                    Ok(mut child) => {
                        self.guest_running = true;
                        let events = events.clone();
                        std::thread::spawn(move || {
                            let _ = events.send_event(EventMsg::GuestEnded(
                                child.wait().is_ok_and(|s| s.success()),
                            ));
                        });
                        "QEMU lancé avec le profil sélectionné.".to_owned()
                    }
                    Err(e) => format!("Démarrage impossible. {e}"),
                };
                ui.evaluate_script(&format!("window.guestMessage({})", json!(msg)))?;
            }
            "exportGuest" => {
                let result = (|| -> Result<PathBuf> {
                    let profile =
                        kalan_core::hardware::GuestProfile::parse(args[1].as_str().unwrap_or(""))?;
                    let folder = self.state.join("profils");
                    fs::create_dir_all(&folder)?;
                    let file = folder.join(format!("{}.json", profile.uuid));
                    let contents = serde_json::to_vec_pretty(&profile)?;
                    use std::io::Write;
                    match fs::OpenOptions::new()
                        .write(true)
                        .create_new(true)
                        .open(&file)
                    {
                        Ok(mut out) => {
                            if let Err(e) = out.write_all(&contents).and_then(|_| out.sync_all()) {
                                drop(out);
                                let _ = fs::remove_file(&file);
                                return Err(e.into());
                            }
                        }
                        Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => {
                            if fs::read(&file)? != contents {
                                return Err("Un fichier différent porte déjà ce nom.".into());
                            }
                        }
                        Err(e) => return Err(e.into()),
                    }
                    Ok(file)
                })();
                let msg = match result {
                    Ok(file) => format!("Profil exporté dans {}", file.display()),
                    Err(e) => format!("Export impossible. {e}"),
                };
                ui.evaluate_script(&format!("window.guestMessage({})", json!(msg)))?;
            }
            "readBrowser" => {
                let fix = self
                    .browser
                    .as_ref()
                    .filter(|_| self.gps)
                    .and_then(|b| browser::observed(&b.view));
                ui.evaluate_script(&format!("window.browserReading({})", json!(fix)))?;
            }
            "ready" => {
                #[cfg(feature = "ui-smoke")]
                ui.evaluate_script(include_str!("../../../tools/windows-smoke.js"))?;
            }
            #[cfg(feature = "ui-smoke")]
            "smokeEvent" => {
                let file = match args[1].as_str() {
                    Some("profile") => "display.json",
                    Some("error") => "failure.json",
                    _ => return Err("Résultat de test inconnu".into()),
                };
                fs::write(self.state.join(file), serde_json::to_vec(&args[2])?)?;
            }
            #[cfg(feature = "ui-smoke")]
            "smokeRead" => {
                if let Some(b) = &self.browser {
                    if let Some(value) = browser::smoke_observation(&b.view)? {
                        fs::write(self.state.join("observed.json"), serde_json::to_vec(&value)?)?;
                    }
                }
            }
            "page" => {
                self.tab = match args[1].as_str() {
                    Some("device") => "device",
                    Some("vpn") => "vpn",
                    _ => "atlas",
                }
                .into()
            }
            "save" => self.save(),
            "measure" => {
                let accuracy = number(3)?;
                if !(1.0..=10000.0).contains(&accuracy) {
                    return Err("Précision invalide.".into());
                }
                let altitude = if args[1].as_bool().ok_or("Altitude invalide")? {
                    let height = number(2)?;
                    if !(-12000.0..=100000.0).contains(&height) {
                        return Err("Altitude invalide.".into());
                    }
                    Some(height)
                } else {
                    None
                };
                self.measurement = browser::Measurement { accuracy, altitude };
                self.locate()?;
                self.save();
                ui.evaluate_script("window.measureSaved()")?;
            }
            "speed" => {
                if let Some(n) = args[1].as_i64().filter(|n| (1..=80).contains(n)) {
                    self.speed = n as i32;
                    self.save()
                }
            }
            "zoom" => {
                if let Some(n) = args[1].as_i64() {
                    self.zoom = n.clamp(2, 19) as i32;
                    self.save()
                }
            }
            "style" => {
                if let Some(s) = args[1]
                    .as_str()
                    .filter(|s| matches!(*s, "plan" | "night" | "aerial"))
                {
                    self.style = s.into();
                    self.save()
                }
            }
            "point" => {
                self.path.clear();
                self.point = Point::new(number(1)?, number(2)?).ok_or("Position invalide")?;
                self.locate()?;
                self.save();
            }
            "search" => {
                let term = args[1].as_str().unwrap_or("");
                ui.evaluate_script(&format!(
                    "window.cityResults({},{})",
                    json!(term),
                    json!(catalog()?.search(term))
                ))?;
            }
            "bridge" if self.tunnel.is_none() => {
                let mode = args[1].as_str().unwrap_or("direct");
                let custom = args[2].as_str().unwrap_or("");
                kalan_core::bridges::lines(mode, custom)?;
                self.bridge = mode.to_owned();
                self.custom = custom.to_owned();
                self.save();
                ui.evaluate_script("document.getElementById('sheet').close()")?;
            }
            "pauseRoute" => {
                let paused = args[1].as_bool().ok_or("État de lecture invalide")?;
                if !self.path.is_empty() && self.path_paused != paused {
                    self.path_paused = paused;
                    self.last_tick = std::time::Instant::now();
                }
            }
            "route" => {
                let input: Vec<[f64; 2]> = serde_json::from_str(args[1].as_str().unwrap_or(""))?;
                if input.len() > 500 || input.len() == 1 {
                    return Err("Tracé invalide".into());
                }
                let mut path: std::collections::VecDeque<Point> = input
                    .into_iter()
                    .map(|[a, b]| Point::new(a, b).ok_or("Point invalide"))
                    .collect::<std::result::Result<_, _>>()?;
                let total = path.len();
                if let Some(first) = path.pop_front() {
                    self.point = first;
                    self.gps = true;
                    self.locate()?;
                }
                self.path_paused = false;
                self.path_total = total;
                self.path = path;
                self.last_tick = std::time::Instant::now();
            }
            "plan" => {
                let plan = catalog()?.plan(self.point);
                ui.evaluate_script(&format!(
                    "window.offerExits({},{})",
                    serde_json::to_string(&plan)?,
                    args[3] == true
                ))?;
            }
            "connect" if self.tunnel.is_none() => {
                let id = args[1].as_i64().ok_or("Ville invalide")?;
                self.run += 1;
                let tunnel = network::Tunnel::start(
                    &self.base,
                    &self.state,
                    id,
                    kalan_core::bridges::lines(&self.bridge, &self.custom)?,
                    self.run,
                    events.clone(),
                )?;
                self.tunnel = Some(tunnel);
                self.route.store(0, Ordering::Release);
                self.network = "Connexion à Tor…".into();
                self.exit = if id == -1 {
                    "Sortie automatique".into()
                } else {
                    format!(
                        "Ville demandée · {}",
                        catalog()?.label(id as usize).ok_or("Ville inconnue")?
                    )
                };
            }
            "browse" => self.browse(el, args[1].as_str().ok_or("Adresse manquante")?)?,
            "action" => match args[1].as_str().unwrap_or("") {
                "gps" => {
                    self.gps = !self.gps;
                    if !self.gps {
                        self.path.clear();
                    }
                    self.locate()?;
                }
                "vpn" => self.stop(),
                "wifiSettings" => open_link("ms-settings:network-wifi")?,
                "google" | "osm" | "ign" | "torHelp" | "bridgeDirectory" | "report"
                | "licenses" => {
                    let address = match args[1].as_str() {
                        Some("google") => format!(
                            "https://www.google.com/maps/search/?api=1&query={:.7}%2C{:.7}",
                            self.point.lat, self.point.lon
                        ),
                        Some("bridgeDirectory") => "https://bridges.torproject.org/".into(),
                        Some("licenses") => {
                            "https://github.com/Benladam/Kalan/tree/main/assets/licenses".into()
                        }
                        Some("report") => "https://github.com/Benladam/Kalan/issues".into(),
                        Some("osm") => "https://www.openstreetmap.org/copyright".into(),
                        _ => {
                            if args[1] == "torHelp" {
                                "https://support.torproject.org/tor-vpn/".into()
                            } else {
                                "https://geoservices.ign.fr/bdortho".into()
                            }
                        }
                    };
                    if self.route.load(Ordering::Acquire) > 0 {
                        self.browse(el, &address)?;
                    } else {
                        open_link(&address)?;
                    }
                }
                _ => {}
            },
            _ => {}
        }
        Ok(())
    }
}
fn open_link(url: &str) -> Result<()> {
    use std::process::Command;
    Command::new("explorer.exe").arg(url).spawn()?;
    Ok(())
}
fn run() -> Result<()> {
    let base = std::env::current_exe()?
        .parent()
        .ok_or("Dossier manquant")?
        .to_owned();
    let state = Path::new(&std::env::var_os("LOCALAPPDATA").ok_or("LOCALAPPDATA indisponible")?)
        .join("Kalan");
    fs::create_dir_all(&state)?;
    let mut app = App::load(state.clone(), base);
    let el = EventLoopBuilder::<EventMsg>::with_user_event().build();
    let events = el.create_proxy();
    let window = WindowBuilder::new()
        .with_title("Kalan · Carte et réseau Tor")
        .with_inner_size(tao::dpi::LogicalSize::new(960., 740.))
        .build(&el)?;
    let mut context = WebContext::new(Some(state.join("atlas-profile")));
    let ui = panel::build(
        &window,
        &mut context,
        state.join("tiles"),
        app.route.clone(),
        events.clone(),
    )?;
    el.run(move |e, target, flow| {
        if let Some(to) = app.path.front().copied().filter(|_| !app.path_paused) {
            let now = std::time::Instant::now();
            if now.duration_since(app.last_tick) >= std::time::Duration::from_millis(200) {
                let (next, done) = kalan_core::route::advance(
                    app.point,
                    to,
                    now.duration_since(app.last_tick).as_secs_f64(),
                    app.speed.into(),
                );
                app.last_tick = now;
                app.point = next;
                if done {
                    app.path.pop_front();
                }
                if let Err(e) = app.locate() {
                    app.path.clear();
                    let _ = ui.evaluate_script(&format!(
                        "window.showKalanError({})",
                        json!(e.to_string())
                    ));
                }
                app.render(&ui);
            }
        }
        *flow = if app.path.is_empty() || app.path_paused {
            ControlFlow::Wait
        } else {
            ControlFlow::WaitUntil(app.last_tick + std::time::Duration::from_millis(200))
        };
        match e {
            Event::WindowEvent {
                window_id,
                event: WindowEvent::CloseRequested,
                ..
            } => {
                if window_id == window.id() {
                    app.save();
                    app.stop();
                    *flow = ControlFlow::Exit;
                } else if app
                    .browser
                    .as_ref()
                    .is_some_and(|b| b.window.id() == window_id)
                {
                    app.browser = None;
                    app.render(&ui);
                }
            }
            Event::UserEvent(msg) => {
                match msg {
                    EventMsg::GuestEnded(ok) => {
                        app.guest_running=false;
                        let message=if ok {"Machine virtuelle arrêtée."} else {"QEMU a quitté en erreur. Vérifie le fichier ISO et la configuration QEMU."};
                        let _=ui.evaluate_script(&format!("window.guestMessage({})",json!(message)));
                    }
                    EventMsg::Command(args) => {
                        if let Err(e) = app.command(args, &ui, target, &events) {
                            let _ = ui.evaluate_script(&format!(
                                "window.showKalanError({})",
                                json!(e.to_string())
                            ));
                        }
                    }
                    EventMsg::Progress(r, p) if app.run == r => {
                        if let Some(t) = app.tunnel.as_ref() {
                            app.network = if p == 100 {
                                "Tor connecté".into()
                            } else {
                                format!("Connexion à Tor · {p} %")
                            };
                            if p == 100 {
                                let port = t.port;
                                app.route.store(port.into(), Ordering::Release);
                                let ev = events.clone();
                                std::thread::spawn(move || {
                                    let result = network::check(port)
                                        .map(|s| format!("Sortie HTTPS observée · {s}"))
                                        .unwrap_or_else(|_| {
                                            "Vérification HTTPS indisponible".into()
                                        });
                                    let _ = ev.send_event(EventMsg::Verified(r, result));
                                });
                            }
                        }
                    }
                    EventMsg::Verified(r, s) if app.run == r => {
                        app.exit.push_str(" / ");
                        app.exit.push_str(&s);
                    }
                    EventMsg::Ended(r) if app.run == r => {
                        app.stop();
                        app.network = "Tor interrompu · navigateur fermé".into();
                    }
                    _ => {}
                }
                app.render(&ui);
            }
            _ => {}
        }
    });
}
fn main() {
    if let Err(e) = run() {
        unsafe {
            let _ = MessageBoxW(
                None,
                &HSTRING::from(e.to_string()),
                &HSTRING::from("Kalan"),
                MB_ICONERROR | MB_OK,
            );
        }
    }
}
