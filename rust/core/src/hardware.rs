//! Hardware values supplied to the guest by Kalan's QEMU launchers.
use serde::{Deserialize, Serialize};

#[derive(Debug, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct GuestProfile {
    pub mac: String,
    pub uuid: String,
}

impl GuestProfile {
    pub fn new() -> Result<Self, String> {
        let mut bytes = [0u8; 22];
        getrandom::getrandom(&mut bytes).map_err(|e| e.to_string())?;
        bytes[0] = (bytes[0] & 0xfc) | 0x02;
        bytes[12] = (bytes[12] & 0x0f) | 0x40;
        bytes[14] = (bytes[14] & 0x3f) | 0x80;
        let mac = bytes[..6]
            .iter()
            .map(|b| format!("{b:02x}"))
            .collect::<Vec<_>>()
            .join(":");
        let hex: String = bytes[6..].iter().map(|b| format!("{b:02x}")).collect();
        let uuid = format!(
            "{}-{}-{}-{}-{}",
            &hex[..8],
            &hex[8..12],
            &hex[12..16],
            &hex[16..20],
            &hex[20..]
        );
        Ok(Self { mac, uuid })
    }

    /// Boot the selected live image without attaching any host disks.
    pub fn live_command(&self, iso: &std::path::Path) -> Result<std::process::Command, String> {
        if !iso
            .extension()
            .is_some_and(|ext| ext.eq_ignore_ascii_case("iso"))
            || !iso.is_file()
        {
            return Err("Choisis un fichier ISO existant.".into());
        }
        let image = iso.canonicalize().map_err(|e| e.to_string())?;
        let mut cmd = std::process::Command::new("qemu-system-x86_64");
        cmd.args(self.qemu_args()?)
            .args(["-m", "1024", "-boot", "d", "-cdrom"])
            .arg(image);
        Ok(cmd)
    }

    pub fn parse(text: &str) -> Result<Self, String> {
        let profile: Self = serde_json::from_str(text).map_err(|_| "Profil JSON invalide.")?;
        profile.qemu_args()?;
        Ok(profile)
    }

    pub fn qemu_args(&self) -> Result<Vec<String>, &'static str> {
        fn hex_fields(value: &str, sep: char, sizes: &[usize]) -> bool {
            let fields: Vec<_> = value.split(sep).collect();
            fields.len() == sizes.len()
                && fields
                    .iter()
                    .zip(sizes)
                    .all(|(s, len)| s.len() == *len && s.bytes().all(|b| b.is_ascii_hexdigit()))
        }
        if !hex_fields(&self.mac, ':', &[2; 6])
            || u8::from_str_radix(&self.mac[..2], 16).unwrap() & 3 != 2
        {
            return Err("Adresse MAC locale unicast invalide.");
        }
        if !hex_fields(&self.uuid, '-', &[8, 4, 4, 4, 12])
            || self.uuid.as_bytes()[14] != b'4'
            || !matches!(
                self.uuid.as_bytes()[19].to_ascii_lowercase(),
                b'8' | b'9' | b'a' | b'b'
            )
        {
            return Err("UUID SMBIOS v4 invalide.");
        }
        Ok(vec![
            "-machine".into(),
            "pc".into(),
            "-uuid".into(),
            self.uuid.clone(),
            "-netdev".into(),
            "hubport,id=guest,hubid=0".into(),
            "-device".into(),
            format!("virtio-net-pci,netdev=guest,mac={}", self.mac),
        ])
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn random_profiles_and_malformed_inputs() {
        let p = GuestProfile::new().unwrap();
        let mut q = GuestProfile::new().unwrap();
        assert_ne!(p.mac, q.mac);
        assert_ne!(p.uuid, q.uuid);
        assert!(p.qemu_args().is_ok());
        q.mac = "03:00:00:00:00:00".into();
        assert!(q.qemu_args().is_err());
        q.mac = p.mac;
        q.uuid = "not-a-uuid".into();
        assert!(q.qemu_args().is_err());
    }
}
