use crate::EventMsg;
use kalan_core::catalog;
use std::{
    fs,
    io::{BufRead, BufReader},
    net::TcpListener,
    os::windows::process::CommandExt,
    path::Path,
    process::{Child, Command, Stdio},
    thread,
    time::Duration,
};
use tao::event_loop::EventLoopProxy;

pub struct Tunnel {
    pub port: u16,
    child: Child,
}
impl Drop for Tunnel {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}
impl Tunnel {
    pub fn start(
        base: &Path,
        state: &Path,
        id: i64,
        bridges: Vec<String>,
        run: u64,
        events: EventLoopProxy<EventMsg>,
    ) -> Result<Self, String> {
        let tor = base.join("tor/tor.exe");
        if !tor.is_file() {
            return Err("tor/tor.exe manque dans le dossier portable.".into());
        }
        let port = TcpListener::bind(("127.0.0.1", 0))
            .and_then(|s| s.local_addr())
            .map_err(|e| e.to_string())?
            .port();
        let data = state.join("tor");
        fs::create_dir_all(&data).map_err(|e| e.to_string())?;
        let mut cmd = Command::new(tor);
        cmd.current_dir(base)
            .args(["--ignore-missing-torrc", "-f"])
            .arg(data.join("kalan.torrc"))
            .arg("--DataDirectory")
            .arg(&data)
            .args([
                "--SocksPort",
                "0",
                "--HTTPTunnelPort",
                &format!("127.0.0.1:{port}"),
                "--ClientOnly",
                "1",
                "--Log",
                "notice stdout",
                "--__OwningControllerProcess",
                &std::process::id().to_string(),
            ]);
        if !bridges.is_empty() {
            let transport = base.join("tor/lyrebird.exe");
            if !transport.is_file() {
                return Err("Transport lyrebird.exe introuvable".into());
            }
            cmd.args(["--UseBridges", "1", "--ClientTransportPlugin"])
                .arg(r"obfs4,snowflake,webtunnel exec .\tor\lyrebird.exe");
            for line in bridges {
                cmd.arg("--Bridge").arg(line);
            }
        }
        if id != -1 {
            cmd.arg("--ExitNodes")
                .arg(catalog()?.exits(id as usize).ok_or("Ville sans relais")?);
        }
        let mut child = cmd
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .creation_flags(0x08000000)
            .spawn()
            .map_err(|e| e.to_string())?;
        let pipe = child.stdout.take().ok_or("Flux Tor indisponible")?;
        thread::spawn(move || {
            for line in BufReader::new(pipe).lines().map_while(Result::ok) {
                if let Some(p) = line
                    .split("Bootstrapped ")
                    .nth(1)
                    .and_then(|s| s.split('%').next())
                    .and_then(|n| n.parse::<u8>().ok())
                {
                    let _ = events.send_event(EventMsg::Progress(run, p));
                }
            }
            let _ = events.send_event(EventMsg::Ended(run));
        });
        Ok(Self { port, child })
    }
}
pub fn check(port: u16) -> Result<String, String> {
    let mut result = Err("Test indisponible".into());
    for _ in 0..3 {
        result = check_once(port);
        if result.is_ok() {
            break;
        }
        thread::sleep(Duration::from_millis(1200));
    }
    result
}
fn check_once(port: u16) -> Result<String, String> {
    let proxy = ureq::Proxy::new(format!("http://127.0.0.1:{port}")).map_err(|e| e.to_string())?;
    let start = std::time::Instant::now();
    let result: serde_json::Value = ureq::AgentBuilder::new()
        .proxy(proxy)
        .timeout(Duration::from_secs(30))
        .build()
        .get("https://check.torproject.org/api/ip")
        .call()
        .map_err(|e| e.to_string())?
        .into_json()
        .map_err(|e| e.to_string())?;
    if result["IsTor"] != true {
        return Err("Sortie Tor non confirmée".into());
    }
    let ms = start.elapsed().as_millis();
    let place = catalog()?
        .observed(result["IP"].as_str().unwrap_or(""))
        .unwrap_or_else(|| "Ville inconnue".into());
    Ok(format!("{place} · HTTPS {ms} ms"))
}
