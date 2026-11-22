use std::net::SocketAddr;
/// Return only bridge line arguments, never Tor configuration directives.
pub fn lines(mode: &str, custom: &str) -> Result<Vec<String>, &'static str> {
    let builtins: serde_json::Value = serde_json::from_str(include_str!("../data/bridges.json"))
        .map_err(|_| "Ponts intégrés indisponibles")?;
    let raw: Vec<&str> = match mode {
        "direct" => return Ok(vec![]),
        "obfs4" | "snowflake" => builtins[mode]
            .as_array()
            .ok_or("Type indisponible")?
            .iter()
            .filter_map(|v| v.as_str())
            .collect(),
        "custom" => custom
            .lines()
            .map(str::trim)
            .filter(|v| !v.is_empty())
            .collect(),
        _ => return Err("Type de connexion inconnu"),
    };
    if raw.is_empty() || raw.len() > 24 {
        return Err("Entre entre 1 et 24 lignes de pont.");
    }
    raw.into_iter()
        .map(|s| {
            let s = s.strip_prefix("Bridge ").unwrap_or(s);
            let mut fields = s.split_whitespace();
            let transport = fields.next().unwrap_or("");
            let addr = fields
                .next()
                .unwrap_or("")
                .parse::<SocketAddr>()
                .map_err(|_| "Adresse de pont invalide")?;
            if !matches!(transport, "obfs4" | "snowflake" | "webtunnel")
                || addr.port() == 0
                || s.len() > 3000
                || s.chars().any(char::is_control)
            {
                return Err("Ligne obfs4, Snowflake ou WebTunnel invalide");
            }
            Ok(s.to_string())
        })
        .collect()
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn validates_transports() {
        for s in ["obfs4", "snowflake"] {
            assert!(!lines(s, "").unwrap().is_empty())
        }
        assert!(lines("custom", "SocksPort 0").is_err());
        assert!(lines("custom", "obfs4 192.0.2.1:443\nControlPort 9999").is_err());
        assert!(lines("direct", "").unwrap().is_empty());
    }
}
