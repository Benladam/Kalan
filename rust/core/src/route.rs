use crate::Point;
/// Travel along a great-circle arc and stop exactly at the next waypoint.
pub fn advance(from: Point, to: Point, dt: f64, speed: f64) -> (Point, bool) {
    let distance = from.km(to.lat, to.lon) * 1000.;
    let meters = dt.clamp(0., 2.) * speed.clamp(0., 80.);
    if distance <= meters.max(0.01) {
        return (to, true);
    }
    let a = from.lat.to_radians();
    let b = to.lat.to_radians();
    let lon = (to.lon - from.lon).to_radians();
    let bearing = (lon.sin() * b.cos()).atan2(a.cos() * b.sin() - a.sin() * b.cos() * lon.cos());
    let arc = meters / 6371000.;
    let lat = (a.sin() * arc.cos() + a.cos() * arc.sin() * bearing.cos())
        .clamp(-1., 1.)
        .asin();
    let delta = (bearing.sin() * arc.sin() * a.cos()).atan2(arc.cos() - a.sin() * lat.sin());
    (
        Point {
            lat: lat.to_degrees(),
            lon: (from.lon + delta.to_degrees() + 180.).rem_euclid(360.) - 180.,
        },
        false,
    )
}
/// Resolve only bounded, user-selected waypoints on the fixed routing host.
pub fn directions_url(path: &str) -> Option<String> {
    let (mode, coordinates) = path.strip_prefix("/routing/")?.split_once('/')?;
    if !matches!(mode, "foot" | "car") || coordinates.len() > 1024 {
        return None;
    }
    let mut count = 0;
    for pair in coordinates.split(';') {
        if !pair
            .bytes()
            .all(|c| c.is_ascii_digit() || matches!(c, b',' | b'.' | b'-'))
        {
            return None;
        }
        let (lon, lat) = pair.split_once(',')?;
        Point::new(lat.parse().ok()?, lon.parse().ok()?)?;
        count += 1;
    }
    if !(2..=25).contains(&count) {
        return None;
    }
    Some(format!("https://routing.openstreetmap.de/routed-{mode}/route/v1/driving/{coordinates}?overview=simplified&geometries=geojson&steps=false"))
}
pub fn place_url(query: &str) -> Option<String> {
    let term = query.strip_prefix("q=")?;
    if term.is_empty()
        || term.len() > 1024
        || !term
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"%-._~+*".contains(&b))
    {
        return None;
    }
    Some(format!(
        "https://photon.komoot.io/api/?q={term}&lang=fr&limit=7"
    ))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn routes_validate_coordinates_and_mode() {
        assert!(directions_url("/routing/foot/2,48;3,49")
            .unwrap()
            .contains("/routed-foot/"));
        for path in [
            "/routing/auto/2,48;3,49",
            "/routing/car/2,48",
            "/routing/car/2,91;3,49",
            "/routing/car/2,48;3,49?x=1",
        ] {
            assert!(directions_url(path).is_none());
        }
    }
    #[test]
    fn crosses_dateline_and_stops() {
        let a = Point::new(0., 179.9999).unwrap();
        let b = Point::new(0., -179.9999).unwrap();
        let (p, done) = advance(a, b, 1., 20.);
        assert!(!done && p.lon < 0.);
        assert!(advance(p, b, 1., 20.).1);
    }
}
