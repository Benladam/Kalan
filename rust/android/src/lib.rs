use jni::{
    objects::{JClass, JString},
    sys::{jdouble, jdoubleArray, jint, jstring},
    JNIEnv,
};
use kalan_core::{catalog, Point};
use std::ptr;

fn string(env: &JNIEnv, s: String) -> jstring {
    env.new_string(s)
        .map(|s| s.into_raw())
        .unwrap_or(ptr::null_mut())
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_plan(
    env: JNIEnv,
    _class: JClass,
    lat: jdouble,
    lon: jdouble,
) -> jstring {
    let out = Point::new(lat, lon).and_then(|p| {
        catalog()
            .ok()
            .and_then(|c| serde_json::to_string(&c.plan(p)).ok())
    });
    string(&env, out.unwrap_or_else(|| "null".into()))
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_exits(
    env: JNIEnv,
    _class: JClass,
    id: jint,
) -> jstring {
    string(
        &env,
        catalog()
            .ok()
            .and_then(|c| c.exits(id as usize))
            .unwrap_or_default(),
    )
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_label(
    env: JNIEnv,
    _class: JClass,
    id: jint,
) -> jstring {
    string(
        &env,
        catalog()
            .ok()
            .and_then(|c| c.label(id as usize))
            .unwrap_or_default(),
    )
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_observed(
    mut env: JNIEnv,
    _class: JClass,
    ip: JString,
) -> jstring {
    let ip: String = env.get_string(&ip).map(Into::into).unwrap_or_default();
    string(
        &env,
        catalog()
            .ok()
            .and_then(|c| c.observed(&ip))
            .unwrap_or_default(),
    )
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_walk(
    env: JNIEnv,
    _class: JClass,
    lat: f64,
    lon: f64,
    e: f64,
    n: f64,
    t: f64,
    s: f64,
) -> jdoubleArray {
    let Some(p) = Point::new(lat, lon) else {
        return ptr::null_mut();
    };
    let next = p.walk(e, n, t, s);
    let Ok(a) = env.new_double_array(2) else {
        return ptr::null_mut();
    };
    if env
        .set_double_array_region(&a, 0, &[next.lat, next.lon])
        .is_err()
    {
        return ptr::null_mut();
    }
    a.into_raw()
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_bridges(
    mut env: JNIEnv,
    _class: JClass,
    mode: JString,
    custom: JString,
) -> jstring {
    let mode: String = env.get_string(&mode).map(Into::into).unwrap_or_default();
    let custom: String = env.get_string(&custom).map(Into::into).unwrap_or_default();
    let result = match kalan_core::bridges::lines(&mode, &custom) {
        Ok(lines) => serde_json::json!({"lines":lines}),
        Err(err) => serde_json::json!({"error":err}),
    };
    string(&env, result.to_string())
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_search(
    mut env: JNIEnv,
    _: JClass,
    q: JString,
) -> jstring {
    let q: String = env.get_string(&q).map(Into::into).unwrap_or_default();
    string(
        &env,
        catalog()
            .ok()
            .and_then(|c| serde_json::to_string(&c.search(&q)).ok())
            .unwrap_or_else(|| "[]".into()),
    )
}
#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_advance(
    env: JNIEnv,
    _: JClass,
    lat: f64,
    lon: f64,
    x: f64,
    y: f64,
    dt: f64,
    s: f64,
) -> jdoubleArray {
    let (Some(p), Some(q)) = (Point::new(lat, lon), Point::new(x, y)) else {
        return ptr::null_mut();
    };
    let (next, done) = kalan_core::route::advance(p, q, dt, s);
    let Ok(a) = env.new_double_array(3) else {
        return ptr::null_mut();
    };
    if env
        .set_double_array_region(&a, 0, &[next.lat, next.lon, if done { 1. } else { 0. }])
        .is_err()
    {
        return ptr::null_mut();
    }
    a.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_directions(
    mut env: JNIEnv,
    _: JClass,
    path: JString,
) -> jstring {
    let path: String = env.get_string(&path).map(Into::into).unwrap_or_default();
    let url = match path.strip_prefix("/places?") {
        Some(query) => kalan_core::route::place_url(query),
        None => kalan_core::route::directions_url(&path),
    };
    string(&env, url.unwrap_or_default())
}

#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_createGuest(env: JNIEnv, _: JClass) -> jstring {
    let result = kalan_core::hardware::GuestProfile::new()
        .ok()
        .and_then(|p| serde_json::to_string(&p).ok());
    result.map_or(ptr::null_mut(), |s| string(&env, s))
}

#[no_mangle]
pub extern "system" fn Java_fr_kalan_mobile_Core_validateGuest(
    mut env: JNIEnv,
    _: JClass,
    input: JString,
) -> jstring {
    let result = env
        .get_string(&input)
        .ok()
        .and_then(|text| kalan_core::hardware::GuestProfile::parse(&String::from(text)).ok())
        .and_then(|p| serde_json::to_string_pretty(&p).ok());
    result.map_or(ptr::null_mut(), |s| string(&env, s))
}
