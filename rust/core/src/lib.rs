//! Shared position, city matching and Tor identity selection.
pub mod bridges;
pub mod hardware;
pub mod route;
use flate2::read::GzDecoder;
use serde::{Deserialize, Serialize};
use std::sync::OnceLock;

#[derive(Clone, Copy, Debug, Serialize)]
pub struct Point {
    pub lat: f64,
    pub lon: f64,
}
impl Point {
    pub fn new(lat: f64, lon: f64) -> Option<Self> {
        (lat.is_finite() && lon.is_finite() && lat.abs() <= 90. && lon.abs() <= 180.)
            .then_some(Self { lat, lon })
    }
    pub fn walk(self, east: f64, north: f64, seconds: f64, speed: f64) -> Self {
        if ![east, north, seconds, speed].iter().all(|n| n.is_finite()) {
            return self;
        }
        let length = speed.clamp(0., 80.) * seconds.clamp(0., 0.3) / east.hypot(north).max(1.);
        let lat = (self.lat + north * length / 111320.).clamp(-85.0511, 85.0511);
        let lon = self.lon + east * length / (111320. * lat.to_radians().cos());
        Self {
            lat,
            lon: (lon + 180.).rem_euclid(360.) - 180.,
        }
    }
    fn km(self, lat: f64, lon: f64) -> f64 {
        let hav = ((lat - self.lat).to_radians() / 2.).sin().powi(2)
            + self.lat.to_radians().cos()
                * lat.to_radians().cos()
                * ((lon - self.lon).to_radians() / 2.).sin().powi(2);
        12742. * hav.clamp(0., 1.).sqrt().asin()
    }
}
#[derive(Deserialize)]
struct Place(String, String, String, f64, f64);
#[derive(Deserialize)]
struct Node(String, Vec<String>);
#[derive(Deserialize)]
struct Group(String, String, f64, f64, Vec<Node>);
#[derive(Deserialize)]
struct Raw {
    published: String,
    places: Vec<Place>,
    groups: Vec<Group>,
}
pub struct Catalog(Raw);
#[derive(Serialize)]
pub struct Choice {
    pub country: String,
    pub city: String,
    pub id: usize,
    pub label: String,
    pub km: u32,
    pub count: usize,
}
#[derive(Serialize)]
pub struct Plan {
    pub target: String,
    pub matched: Option<usize>,
    pub choices: Vec<Choice>,
    pub countries: std::collections::BTreeMap<String, usize>,
    pub published: String,
}
pub fn catalog() -> Result<&'static Catalog, &'static str> {
    static DB: OnceLock<Result<Catalog, &'static str>> = OnceLock::new();
    DB.get_or_init(|| {
        let mut raw: Raw = serde_json::from_reader(GzDecoder::new(
            &include_bytes!("../data/catalog.json.gz")[..],
        ))
        .map_err(|_| "Catalogue illisible")?;
        let mut unique: Vec<Group> = Vec::new();
        for group in raw.groups {
            let at = Point {
                lat: group.2,
                lon: group.3,
            };
            if let Some(other) = unique
                .iter_mut()
                .find(|g| g.0 == group.0 && g.1 == group.1 && at.km(g.2, g.3) < 30.)
            {
                other.4.extend(group.4)
            } else {
                unique.push(group)
            }
        }
        raw.groups = unique;
        Ok(Catalog(raw))
    })
    .as_ref()
    .map_err(|e| *e)
}
impl Catalog {
    pub fn search(&self, query: &str) -> Vec<serde_json::Value> {
        let q = query.trim().to_lowercase();
        if q.chars().count() < 2 {
            return vec![];
        }
        let mut rows: Vec<_> = self
            .0
            .places
            .iter()
            .filter_map(|p| {
                let a = p.1.to_lowercase();
                let b = p.2.to_lowercase();
                (a.starts_with(&q) || b.starts_with(&q)).then(|| (a != q && b != q, p))
            })
            .collect();
        rows.sort_by_key(|(partial, p)| (*partial, p.1.len(), &p.1, &p.0));
        rows.dedup_by(|a, b| {
            a.1 .0 == b.1 .0
                && a.1 .1 == b.1 .1
                && (a.1 .3 - b.1 .3).abs() < 0.3
                && (a.1 .4 - b.1 .4).abs() < 0.3
        });
        rows.iter()
            .take(24)
            .map(
                |(_, p)| serde_json::json!({"name":format!("{} Â· {}",p.1,p.0),"lat":p.3,"lon":p.4}),
            )
            .collect()
    }
    pub fn plan(&self, p: Point) -> Plan {
        let mut nearest = None;
        let mut best = f64::INFINITY;
        for place in &self.0.places {
            if (p.lat - place.3).abs() * 111. > best {
                continue;
            }
            let km = p.km(place.3, place.4);
            if km < best {
                best = km;
                nearest = Some(place);
            }
        }
        let mut matched = None;
        let mut choices = Vec::new();
        let mut countries = std::collections::BTreeMap::new();
        for (id, g) in self.0.groups.iter().enumerate() {
            let km = p.km(g.2, g.3);
            if best < 25.
                && km < 35.
                && nearest.is_some_and(|city| {
                    city.0 == g.0
                        && (city.1.to_lowercase() == g.1.to_lowercase()
                            || city.2.eq_ignore_ascii_case(&g.1))
                })
            {
                matched = Some(id)
            }
            if let Some(id) = Self::country_id(&g.0) {
                countries.insert(g.0.clone(), id);
            }
            choices.push(Choice {
                country: g.0.clone(),
                city: g.1.clone(),
                id,
                label: format!("{} Â· {}", g.1, g.0),
                km: km.round() as u32,
                count: g.4.len(),
            });
        }
        choices.sort_by_key(|c| (c.km, c.id));
        let target = nearest
            .filter(|_| best < 25.)
            .map(|c| format!("{} Â· {}", c.1, c.0))
            .unwrap_or_else(|| "Hors localitÃ© rÃ©pertoriÃ©e".into());
        Plan {
            target,
            matched,
            choices,
            countries,
            published: self.0.published.clone(),
        }
    }
    // Country identifiers use a separate range and stay stable across catalog updates.
    fn country_id(code: &str) -> Option<usize> {
        let b = code.as_bytes();
        if b.len() != 2 || !b.iter().all(u8::is_ascii_uppercase) {
            return None;
        }
        Some(100_000 + usize::from(b[0] - b'A') * 26 + usize::from(b[1] - b'A'))
    }
    pub fn exits(&self, id: usize) -> Option<String> {
        if id >= 100_000 {
            let relays: std::collections::BTreeSet<_> = self
                .0
                .groups
                .iter()
                .filter(|g| Self::country_id(&g.0) == Some(id))
                .flat_map(|g| &g.4)
                .filter(|n| n.0.len() == 40 && n.0.bytes().all(|b| b.is_ascii_hexdigit()))
                .map(|n| format!("${}", n.0))
                .collect();
            return (!relays.is_empty())
                .then(|| relays.into_iter().take(128).collect::<Vec<_>>().join(","));
        }
        let g = self.0.groups.get(id)?;
        let ids: Vec<_> =
            g.4.iter()
                .filter(|n| n.0.len() == 40 && n.0.bytes().all(|b| b.is_ascii_hexdigit()))
                .map(|n| format!("${}", n.0))
                .collect();
        (!ids.is_empty()).then(|| ids.join(","))
    }
    pub fn label(&self, id: usize) -> Option<String> {
        if id >= 100_000 {
            return self
                .0
                .groups
                .iter()
                .find(|g| Self::country_id(&g.0) == Some(id))
                .map(|g| format!("Pays {}", g.0));
        }
        self.0.groups.get(id).map(|g| format!("{} Â· {}", g.1, g.0))
    }
    pub fn observed(&self, ip: &str) -> Option<String> {
        self.0
            .groups
            .iter()
            .position(|g| g.4.iter().any(|n| n.1.iter().any(|addr| addr == ip)))
            .and_then(|id| self.label(id))
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn country_exit_uses_catalogued_relays() {
        let db = catalog().unwrap();
        let id = Catalog::country_id("FR").unwrap();
        assert_eq!(db.label(id).as_deref(), Some("Pays FR"));
        let exits = db.exits(id).unwrap();
        assert!(exits.starts_with('$') && exits.len() < 6000);
        assert!(db.exits(usize::MAX).is_none());
    }
    #[test]
    fn movement() {
        let p = Point::new(0., 179.99999).unwrap();
        let q = p.walk(1., 0., 0.3, 20.);
        assert!(q.lon < -179.);
        assert!((p.km(q.lat, q.lon) * 1000. - 6.).abs() < 0.05);
        assert_eq!(p.walk(f64::NAN, 0., 1., 20.).lon, p.lon);
    }
    #[test]
    fn boundaries() {
        assert!(Point::new(f64::NAN, 0.).is_none());
        assert!(Point::new(0., 181.).is_none());
    }
    #[test]
    fn town_match_and_manual_fallback() {
        let c = Catalog(Raw {
            published: "test".into(),
            places: vec![
                Place("FR".into(), "Paris".into(), "Paris".into(), 48.85, 2.35),
                Place("FR".into(), "AlÃ¨s".into(), "Ales".into(), 44.12, 4.08),
            ],
            groups: vec![Group(
                "FR".into(),
                "Paris".into(),
                48.86,
                2.36,
                vec![Node("A".repeat(40), vec!["192.0.2.1".into()])],
            )],
        });
        assert_eq!(c.plan(Point::new(48.853, 2.352).unwrap()).matched, Some(0));
        assert_eq!(c.plan(Point::new(44.12, 4.08).unwrap()).matched, None);
        assert_eq!(c.plan(Point::new(0., 0.).unwrap()).matched, None);
        assert_eq!(c.exits(0).unwrap(), format!("${}", "A".repeat(40)));
        assert!(c.exits(3).is_none());
        assert!(c.observed("192.0.2.2").is_none());
        assert_eq!(c.observed("192.0.2.1"), c.label(0));
    }
}
