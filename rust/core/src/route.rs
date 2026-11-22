use crate::Point;
/// Travel along a great-circle arc and stop exactly at the next waypoint.
pub fn advance(from: Point, to: Point, dt: f64, speed: f64) -> (Point, bool) {
    let distance = from.km(to.lat, to.lon) * 1000.;
    let meters = dt.clamp(0., 2.) * speed.clamp(0., 20.);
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
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn crosses_dateline_and_stops() {
        let a = Point::new(0., 179.9999).unwrap();
        let b = Point::new(0., -179.9999).unwrap();
        let (p, done) = advance(a, b, 1., 20.);
        assert!(!done && p.lon < 0.);
        assert!(advance(p, b, 1., 20.).1);
    }
}
