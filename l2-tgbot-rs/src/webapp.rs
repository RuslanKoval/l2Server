use serde_json::Value;
use std::{path::PathBuf, sync::Arc};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::{TcpListener, TcpStream},
};

use crate::state::Ctx;

static WEBAPP_HTML: &str = include_str!("../assets/webapp.html");

/// Pure-Rust SHA-256 (FIPS 180-4) so no extra crypto crate is required.
pub fn sha256(data: &[u8]) -> [u8; 32] {
    const K: [u32; 64] = [
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    ];
    let mut h: [u32; 8] = [
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    ];
    let mut msg = data.to_vec();
    let bit_len = (data.len() as u64) * 8;
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_be_bytes());

    for chunk in msg.chunks_exact(64) {
        let mut w = [0u32; 64];
        for i in 0..16 {
            w[i] = u32::from_be_bytes([chunk[i * 4], chunk[i * 4 + 1], chunk[i * 4 + 2], chunk[i * 4 + 3]]);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }
        let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut hh] = h;
        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ ((!e) & g);
            let temp1 = hh.wrapping_add(s1).wrapping_add(ch).wrapping_add(K[i]).wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let temp2 = s0.wrapping_add(maj);
            hh = g;
            g = f;
            f = e;
            e = d.wrapping_add(temp1);
            d = c;
            c = b;
            b = a;
            a = temp1.wrapping_add(temp2);
        }
        for (idx, val) in [a, b, c, d, e, f, g, hh].iter().enumerate() {
            h[idx] = h[idx].wrapping_add(*val);
        }
    }
    let mut out = [0u8; 32];
    for (i, word) in h.iter().enumerate() {
        out[i * 4..i * 4 + 4].copy_from_slice(&word.to_be_bytes());
    }
    out
}

pub fn hmac_sha256(key: &[u8], data: &[u8]) -> [u8; 32] {
    let mut k = [0u8; 64];
    if key.len() > 64 {
        let hk = sha256(key);
        k[..32].copy_from_slice(&hk);
    } else {
        k[..key.len()].copy_from_slice(key);
    }
    let mut ipad = [0x36u8; 64];
    let mut opad = [0x5cu8; 64];
    for i in 0..64 {
        ipad[i] ^= k[i];
        opad[i] ^= k[i];
    }
    let mut inner = Vec::with_capacity(64 + data.len());
    inner.extend_from_slice(&ipad);
    inner.extend_from_slice(data);
    let inner_hash = sha256(&inner);
    let mut outer = Vec::with_capacity(96);
    outer.extend_from_slice(&opad);
    outer.extend_from_slice(&inner_hash);
    sha256(&outer)
}

fn hex_lower(bytes: &[u8]) -> String {
    let mut s = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        s.push_str(&format!("{:02x}", b));
    }
    s
}

fn percent_decode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(val) = u8::from_str_radix(&s[i + 1..i + 3], 16) {
                out.push(val);
                i += 3;
                continue;
            }
        } else if bytes[i] == b'+' {
            out.push(b' ');
            i += 1;
            continue;
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

/// How long a Mini App `initData` signature stays valid (Telegram re-signs it every time the app is opened).
const INIT_DATA_MAX_AGE_SECS: i64 = 24 * 3600;

fn now_unix() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

#[cfg(test)]
pub fn verify_tg_init_data(init_data: &str, bot_token: &str) -> Option<i64> {
    verify_tg_init_data_at(init_data, bot_token, None)
}

/// Validates Telegram WebApp `initData` (HMAC-SHA256 with the bot token) and returns the Telegram user id.
/// When `now` is given, also rejects signatures older than [`INIT_DATA_MAX_AGE_SECS`].
pub fn verify_tg_init_data_at(init_data: &str, bot_token: &str, now: Option<i64>) -> Option<i64> {
    if init_data.is_empty() {
        return None;
    }
    let mut pairs: Vec<(String, String)> = Vec::new();
    let mut hash_hex = String::new();
    let mut user_json = String::new();
    let mut auth_date: i64 = 0;
    for part in init_data.split('&') {
        let Some((k, v)) = part.split_once('=') else { continue };
        let dk = percent_decode(k);
        let dv = percent_decode(v);
        if dk == "hash" {
            hash_hex = dv;
        } else {
            if dk == "user" {
                user_json = dv.clone();
            } else if dk == "auth_date" {
                auth_date = dv.parse().unwrap_or(0);
            }
            pairs.push((dk, dv));
        }
    }
    if hash_hex.is_empty() || user_json.is_empty() {
        return None;
    }
    if let Some(now) = now {
        if auth_date <= 0 || now - auth_date > INIT_DATA_MAX_AGE_SECS {
            return None;
        }
    }
    let Ok(uval) = serde_json::from_str::<Value>(&user_json) else { return None };
    let uid = uval["id"].as_i64().filter(|id| *id > 0)?;
    pairs.sort_by(|a, b| a.0.cmp(&b.0));
    let check_str = pairs.iter().map(|(k, v)| format!("{}={}", k, v)).collect::<Vec<_>>().join("\n");
    let secret = hmac_sha256(b"WebAppData", bot_token.as_bytes());
    let computed = hex_lower(&hmac_sha256(&secret, check_str.as_bytes()));
    if computed.eq_ignore_ascii_case(&hash_hex) {
        Some(uid)
    } else {
        None
    }
}

/// Bridge endpoints the Mini App may call. Anything else (e.g. the global `/events` feed) is refused.
const API_ALLOW: &[&str] = &[
    "/account/roster", "/account/create", "/account/delete",
    "/raidbosses", "/market", "/stores", "/admin", "/admin/announce",
    "/status", "/inventory", "/equipment", "/item", "/itemtpl", "/party", "/party/bots", "/skills", "/radar", "/move",
    "/analytics", "/farm", "/drops", "/drops/clear", "/buffs", "/warehouse", "/shop", "/upgrade", "/classchange", "/enchant",
    "/pause", "/resume", "/townport", "/revive", "/equip", "/unequip", "/use",
    "/farm/config", "/farm/start_at", "/instance", "/raid", "/teleport", "/autoplay", "/restock", "/party/manage", "/party/botskills", "/party/botskills/set", "/pbuff",
    "/warehouse/deposit", "/warehouse/withdraw", "/warehouse/deposit_mats", "/item/sell", "/item/sell_many",
    "/inventory/sell_trash", "/bank", "/shop/buy", "/shop/buy_set", "/fashop", "/fashop/buy", "/fa/exchange", "/fa/sell", "/sa", "/sa/insert", "/tattoo", "/tattoo/add", "/tattoo/remove", "/market/list", "/market/buy", "/market/cancel",
    "/trade/send", "/stores/buy", "/chat/send", "/chat/history",
    "/top", "/subclass", "/subclass/add", "/subclass/switch",
];

/// Drops identity parameters a client could try to smuggle in; the server appends the verified ones itself.
pub fn sanitize_query(query: &str) -> String {
    query
        .split('&')
        .filter(|p| !p.is_empty())
        .filter(|p| {
            let key = percent_decode(p.split_once('=').map(|(k, _)| k).unwrap_or(p)).to_ascii_lowercase();
            key != "tgid" && key != "admin"
        })
        .collect::<Vec<_>>()
        .join("&")
}

fn query_param(query: &str, name: &str) -> Option<String> {
    query.split('&').find_map(|p| {
        let (k, v) = p.split_once('=')?;
        (percent_decode(k) == name).then(|| percent_decode(v))
    })
}

async fn write_resp(stream: &mut TcpStream, status: &str, ctype: &str, extra_hdr: &str, body: &[u8]) {
    let hdr = format!(
        "HTTP/1.1 {}\r\nContent-Type: {}\r\nContent-Length: {}\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\n{}\r\n",
        status,
        ctype,
        body.len(),
        extra_hdr
    );
    let _ = stream.write_all(hdr.as_bytes()).await;
    let _ = stream.write_all(body).await;
}

async fn write_json(stream: &mut TcpStream, status: &str, v: &Value) {
    write_resp(stream, status, "application/json; charset=utf-8", "Cache-Control: no-store\r\n", v.to_string().as_bytes()).await;
}

fn alerts_json(p: &crate::state::AlertPrefs) -> Value {
    serde_json::json!({
        "ok": true,
        "alerts": [
            {"key": "lvl", "label": "Level Up", "on": p.level_up},
            {"key": "dth", "label": "Смерть / паті", "on": p.death},
            {"key": "drp", "label": "Топ дроп", "on": p.rare_drop},
            {"key": "chm", "label": "Чемпіони", "on": p.champion},
            {"key": "res", "label": "Соски / сумка", "on": p.low_res},
            {"key": "rbs", "label": "Респ РБ", "on": p.rb_spawn},
            {"key": "cht", "label": "Чат (PM / клан)", "on": p.chat},
            {"key": "dig", "label": "Ранковий дайджест", "on": p.digest},
        ]
    })
}

/// Reads the request head (request line + headers). Bodies are not needed: every API call carries its
/// parameters in the query string, exactly like the bridge expects them.
async fn read_head(stream: &mut TcpStream) -> Option<String> {
    let mut buf = Vec::with_capacity(4096);
    let mut chunk = [0u8; 4096];
    loop {
        let n = tokio::time::timeout(std::time::Duration::from_secs(10), stream.read(&mut chunk)).await.ok()?.ok()?;
        if n == 0 {
            break;
        }
        buf.extend_from_slice(&chunk[..n]);
        if buf.windows(4).any(|w| w == b"\r\n\r\n") || buf.len() > 32 * 1024 {
            break;
        }
    }
    if buf.is_empty() {
        None
    } else {
        Some(String::from_utf8_lossy(&buf).to_string())
    }
}

async fn handle_conn(ctx: Arc<Ctx>, mut stream: TcpStream) {
    let Some(raw) = read_head(&mut stream).await else { return };
    let mut lines = raw.lines();
    let Some(req_line) = lines.next() else { return };
    let mut parts = req_line.split_whitespace();
    let method = parts.next().unwrap_or("GET").to_string();
    let target = parts.next().unwrap_or("/").to_string();

    let mut init_hdr = String::new();
    for line in lines {
        if line.is_empty() {
            break;
        }
        if let Some((k, v)) = line.split_once(':') {
            if k.eq_ignore_ascii_case("X-Tg-Init-Data") {
                init_hdr = v.trim().to_string();
            }
        }
    }

    let (path, query) = target.split_once('?').unwrap_or((target.as_str(), ""));

    if path == "/" || path == "/index.html" {
        write_resp(&mut stream, "200 OK", "text/html; charset=utf-8", "Cache-Control: no-cache\r\n", WEBAPP_HTML.as_bytes()).await;
        return;
    }
    if path == "/healthz" {
        write_resp(&mut stream, "200 OK", "text/plain", "", b"ok").await;
        return;
    }

    if let Some(rest) = path.strip_prefix("/icons/") {
        let fname = rest.strip_suffix(".png").unwrap_or("");
        if !fname.is_empty() && fname.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
            let p = PathBuf::from(&ctx.icon_dir).join(format!("{}.png", fname.to_ascii_lowercase()));
            if let Ok(bytes) = std::fs::read(&p) {
                write_resp(&mut stream, "200 OK", "image/png", "Cache-Control: public, max-age=604800, immutable\r\n", &bytes).await;
                return;
            }
        }
        write_resp(&mut stream, "404 Not Found", "text/plain", "Cache-Control: public, max-age=3600\r\n", b"not found").await;
        return;
    }

    // 3D character viewer assets (models, textures, three.js modules), from MODEL_DIR (default /app/l2m).
    if let Some(rest) = path.strip_prefix("/l2m/") {
        // Normalize redundant slashes and dot segments before checking the
        // page, since file reads also accept those spellings.
        let mut segments = rest.split('/').filter(|part| !part.is_empty() && *part != ".");
        let battle = segments.next().is_some_and(|part| part.eq_ignore_ascii_case("battle.html"))
            && segments.next().is_none();
        if battle && !verify_tg_init_data_at(&init_hdr, &ctx.token, Some(now_unix()))
            .is_some_and(|uid| ctx.is_allowed(uid))
        {
            write_resp(&mut stream, "401 Unauthorized", "text/plain; charset=utf-8",
                "Cache-Control: private, no-store\r\nVary: X-Tg-Init-Data\r\n",
                "Відкрий 3D-бій через Telegram-бота.".as_bytes()).await;
            return;
        }
        let ok_path = !rest.is_empty()
            && !rest.contains("..")
            && !rest.starts_with('/')
            && rest.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '_' | '-' | '.' | '/'));
        if ok_path {
            let dir = std::env::var("MODEL_DIR").unwrap_or_else(|_| "/app/l2m".into());
            let p = PathBuf::from(dir).join(rest);
            if let Ok(bytes) = std::fs::read(&p) {
                let ext = rest.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
                let (ctype, cache) = match ext.as_str() {
                    "glb" => ("model/gltf-binary", "Cache-Control: public, max-age=604800\r\n"),
                    "webp" => ("image/webp", "Cache-Control: public, max-age=604800\r\n"),
                    "png" => ("image/png", "Cache-Control: public, max-age=604800\r\n"),
                    "js" => ("text/javascript; charset=utf-8", "Cache-Control: public, max-age=86400\r\n"),
                    "json" => ("application/json; charset=utf-8", "Cache-Control: public, max-age=3600\r\n"),
                    "html" if battle => ("text/html; charset=utf-8", "Cache-Control: private, no-store\r\nVary: X-Tg-Init-Data\r\n"),
                    "html" => ("text/html; charset=utf-8", "Cache-Control: no-cache\r\n"),
                    _ => ("application/octet-stream", "Cache-Control: public, max-age=3600\r\n"),
                };
                write_resp(&mut stream, "200 OK", ctype, cache, &bytes).await;
                return;
            }
        }
        write_resp(&mut stream, "404 Not Found", "text/plain", "Cache-Control: no-cache\r\n", b"not found").await;
        return;
    }

    let Some(api_path) = path.strip_prefix("/api") else {
        write_resp(&mut stream, "404 Not Found", "text/plain", "", b"not found").await;
        return;
    };

    let Some(uid) = verify_tg_init_data_at(&init_hdr, &ctx.token, Some(now_unix())).filter(|uid| *uid > 0 && ctx.is_allowed(*uid)) else {
        write_json(&mut stream, "401 Unauthorized", &serde_json::json!({"ok": false, "error": "Відкрий гру через кнопку в Telegram-боті"})).await;
        return;
    };
    // In a private chat the chat id equals the user id: this keeps alert delivery working for app-only players.
    ctx.register_user(uid, uid);
    let is_post = method.eq_ignore_ascii_case("POST");
    let is_adm = ctx.is_admin(uid);

    match api_path {
        "/me" => {
            let v = serde_json::json!({"ok": true, "uid": uid, "admin": is_adm, "publicMode": ctx.public_mode});
            write_json(&mut stream, "200 OK", &v).await;
            return;
        }
        "/alerts" => {
            let action = query_param(query, "toggle").unwrap_or_default();
            let prefs = ctx.with_chat(uid, |c| {
                if is_post {
                    match action.as_str() {
                        "off" => c.alerts.set_all(false),
                        "basic" => c.alerts.set_basic(),
                        k => {
                            c.alerts.toggle(k);
                        }
                    }
                }
                c.alerts.clone()
            });
            write_json(&mut stream, "200 OK", &alerts_json(&prefs)).await;
            return;
        }
        _ => {}
    }

    if !API_ALLOW.contains(&api_path) {
        write_json(&mut stream, "404 Not Found", &serde_json::json!({"ok": false, "error": "unknown endpoint"})).await;
        return;
    }

    let clean = sanitize_query(query);
    let sep = if clean.is_empty() { "" } else { "&" };
    let url = format!("{}{}?{}{}tgId={}&admin={}", ctx.bridge, api_path, clean, sep, uid, if is_adm { 1 } else { 0 });
    let req = if is_post { ctx.br.post(&url) } else { ctx.br.get(&url) };
    match req.header("X-Token", &ctx.bridge_token).send().await {
        Ok(resp) => {
            let bytes = resp.bytes().await.unwrap_or_default();
            write_resp(&mut stream, "200 OK", "application/json; charset=utf-8", "Cache-Control: no-store\r\n", &bytes).await;
        }
        Err(_) => {
            write_json(&mut stream, "502 Bad Gateway", &serde_json::json!({"ok": false, "error": "Сервер гри недоступний (можливо перезапускається)"})).await;
        }
    }
}

pub async fn serve_on_listener(ctx: Arc<Ctx>, listener: TcpListener) {
    loop {
        let Ok((stream, _)) = listener.accept().await else { continue };
        let c = ctx.clone();
        tokio::spawn(async move {
            handle_conn(c, stream).await;
        });
    }
}

pub async fn serve(ctx: Arc<Ctx>, port: u16) {
    let addr = format!("0.0.0.0:{}", port);
    match TcpListener::bind(&addr).await {
        Ok(listener) => {
            println!("l2-tgbot-rs WebApp listening on http://{}", addr);
            serve_on_listener(ctx, listener).await;
        }
        Err(e) => {
            eprintln!("WebApp bind {} failed: {}", addr, e);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn sha256_and_hmac_vectors() {
        assert_eq!(
            hex_lower(&sha256(b"abc")),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
        assert_eq!(
            hex_lower(&hmac_sha256(b"Jefe", b"what do ya want for nothing?")),
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"
        );
    }

    #[test]
    fn tg_init_data_verification() {
        let token = "123456:ABC-DEF";
        let user = r#"{"id":42,"first_name":"Tester"}"#;
        let check_str = format!("auth_date=1700000000\nuser={}", user);
        let secret = hmac_sha256(b"WebAppData", token.as_bytes());
        let hash = hex_lower(&hmac_sha256(&secret, check_str.as_bytes()));
        let qs = format!("user=%7B%22id%22%3A42%2C%22first_name%22%3A%22Tester%22%7D&auth_date=1700000000&hash={}", hash);
        assert_eq!(verify_tg_init_data(&qs, token), Some(42));
        assert_eq!(verify_tg_init_data(&format!("{}bad", qs), token), None);
        // Freshness: valid right after signing, rejected a day later.
        assert_eq!(verify_tg_init_data_at(&qs, token, Some(1_700_000_100)), Some(42));
        assert_eq!(verify_tg_init_data_at(&qs, token, Some(1_700_000_000 + INIT_DATA_MAX_AGE_SECS + 1)), None);
    }

    #[test]
    fn query_sanitizer_strips_identity_params() {
        assert_eq!(sanitize_query("page=1&tgId=1&admin=1&q=x"), "page=1&q=x");
        assert_eq!(sanitize_query("TGID=5&%61dmin=1"), "");
        assert_eq!(sanitize_query(""), "");
        assert_eq!(query_param("a=1&toggle=lvl", "toggle").as_deref(), Some("lvl"));
    }

    #[tokio::test]
    async fn webapp_http_server_routes_and_auth() {
        use std::sync::atomic::{AtomicBool, AtomicI64};
        use std::sync::Mutex;
        let mut admins = HashSet::new();
        admins.insert(42);
        let ctx = Arc::new(Ctx {
            icons: crate::render::Icons::new("icons"),
            icon_dir: "icons".into(),
            tg: reqwest::Client::new(),
            br: reqwest::Client::new(),
            token: "123:tok".into(),
            bridge: "http://127.0.0.1:9".into(),
            bridge_token: "secret123".into(),
            admins,
            public_mode: true,
            webapp_url: None,
            digest_hour: -1,
            chats: Mutex::new(std::collections::HashMap::new()),
            user_chats: Mutex::new(std::collections::HashMap::new()),
            live: Mutex::new(std::collections::HashMap::new()),
            last_event_id: AtomicI64::new(0),
            bridge_online: AtomicBool::new(true),
            bridge_fail_streak: AtomicI64::new(0),
            last_digest_day: Mutex::new(-1),
        });
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let previous_model_dir = std::env::var_os("MODEL_DIR");
        std::env::set_var("MODEL_DIR", concat!(env!("CARGO_MANIFEST_DIR"), "/../tools/char-viewer-pilot"));
        let srv = tokio::spawn(serve_on_listener(ctx, listener));

        let client = reqwest::Client::new();
        let r_html = client.get(format!("http://{}/", addr)).send().await.unwrap();
        assert_eq!(r_html.status(), 200);
        assert!(r_html.text().await.unwrap().contains("L2 Interlude"));

        let r_icon = client.get(format!("http://{}/icons/etc_adena_i00.png", addr)).send().await.unwrap();
        assert_eq!(r_icon.status(), 200);
        assert!(!r_icon.bytes().await.unwrap().is_empty());

        let r_unauth = client.get(format!("http://{}/api/status", addr)).send().await.unwrap();
        assert_eq!(r_unauth.status(), 401);

        // The bridge token must no longer grant access to the API.
        let r_tok = client.get(format!("http://{}/api/status", addr)).header("X-Token", "secret123").send().await.unwrap();
        assert_eq!(r_tok.status(), 401);

        // A correctly signed, fresh initData passes auth; /me is answered locally.
        let user = r#"{"id":42,"first_name":"Tester"}"#;
        let auth = now_unix();
        let check_str = format!("auth_date={}\nuser={}", auth, user);
        let secret = hmac_sha256(b"WebAppData", b"123:tok");
        let hash = hex_lower(&hmac_sha256(&secret, check_str.as_bytes()));
        let init = format!("user=%7B%22id%22%3A42%2C%22first_name%22%3A%22Tester%22%7D&auth_date={}&hash={}", auth, hash);
        let battle = format!("http://{}/l2m/battle.html", addr);
        let direct = client.get(&battle).send().await.unwrap();
        assert_eq!(direct.status(), 401);
        assert!(direct.headers()["cache-control"].to_str().unwrap().contains("no-store"));
        let bad_auth = client.get(&battle).header("X-Tg-Init-Data", format!("{init}bad")).send().await.unwrap();
        assert_eq!(bad_auth.status(), 401);
        let alias = client.get(format!("http://{}/l2m//battle.html", addr)).send().await.unwrap();
        assert_eq!(alias.status(), 401);
        let authenticated = client.get(&battle).header("X-Tg-Init-Data", &init).send().await.unwrap();
        assert_eq!(authenticated.status(), 200);
        assert!(authenticated.headers()["cache-control"].to_str().unwrap().contains("no-store"));
        assert!(authenticated.text().await.unwrap().contains("battle.bundle.js"));
        let other_view = client.get(format!("http://{}/l2m/viewer.html", addr)).send().await.unwrap();
        assert_eq!(other_view.status(), 200);

        let me: Value = client.get(format!("http://{}/api/me", addr)).header("X-Tg-Init-Data", &init).send().await.unwrap().json().await.unwrap();
        assert_eq!(me["uid"], 42);
        assert_eq!(me["admin"], true);

        let blocked = client.get(format!("http://{}/api/events?since=0", addr)).header("X-Tg-Init-Data", &init).send().await.unwrap();
        assert_eq!(blocked.status(), 404);

        let al: Value = client.post(format!("http://{}/api/alerts?toggle=drp", addr)).header("X-Tg-Init-Data", &init).send().await.unwrap().json().await.unwrap();
        assert_eq!(al["alerts"][2]["on"], true);

        srv.abort();
        if let Some(value) = previous_model_dir {
            std::env::set_var("MODEL_DIR", value);
        } else {
            std::env::remove_var("MODEL_DIR");
        }
    }
}
