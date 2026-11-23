use kalan_core::hardware::GuestProfile;
use std::{env, error::Error, fs, path::Path};

fn run() -> Result<(), Box<dyn Error>> {
    let args: Vec<_> = env::args_os().skip(1).collect();
    let usage = "kalan-vm nouveau | arguments profil.json | demarrer profil.json systeme.iso | tester profil.json test.iso";
    match (args.first().and_then(|a| a.to_str()), args.len()) {
        (Some("nouveau"), 1) => {
            println!("{}", serde_json::to_string_pretty(&GuestProfile::new()?)?)
        }
        (Some(op @ ("arguments" | "demarrer" | "tester")), n)
            if n == (if op == "arguments" { 2 } else { 3 }) =>
        {
            let bytes = fs::read(&args[1])?;
            let profile: GuestProfile =
                serde_json::from_slice(bytes.strip_prefix(&[0xef, 0xbb, 0xbf]).unwrap_or(&bytes))?;
            let hardware = profile.qemu_args()?;
            if op == "arguments" {
                println!("{}", serde_json::to_string(&hardware)?);
            } else {
                let mut cmd = profile.live_command(Path::new(&args[2]))?;
                if op == "tester" {
                    cmd.args([
                        "-accel",
                        "tcg",
                        "-display",
                        "none",
                        "-monitor",
                        "none",
                        "-serial",
                        "stdio",
                        "-no-reboot",
                    ]);
                }
                let status = cmd.status()?;
                if !status.success() {
                    return Err(format!("QEMU a quitté avec {status}").into());
                }
            }
        }
        _ => return Err(usage.into()),
    }
    Ok(())
}

fn main() {
    if let Err(e) = run() {
        eprintln!("{e}");
        std::process::exit(1)
    }
}
