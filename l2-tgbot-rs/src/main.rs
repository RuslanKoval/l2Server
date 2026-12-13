mod alerts;
mod bridge;
mod render;
mod routes;
mod state;
mod tg;
mod webapp;

use serde_json::json;
use std::{
    collections::{HashMap, HashSet},
    env,
    sync::{
        atomic::{AtomicBool, AtomicI64},
        Arc, Mutex,
    },
    time::Duration,
};

use state::Ctx;

fn required(name: &str) -> String {
    match env::var(name) {
        Ok(v) if !v.trim().is_empty() => v.trim().to_string(),
        _ => {
            eprintln!("missing required env var {}", name);
            std::process::exit(2);
        }
    }
}

fn parse_id_list(raw: &str) -> HashSet<i64> {
    raw.split(',').filter_map(|s| s.trim().parse().ok()).collect()
}

#[tokio::main]
async fn main() {
    let mut admins = env::var("TG_ADMIN_IDS").map(|v| parse_id_list(&v)).unwrap_or_default();
    if let Ok(legacy) = env::var("TG_ALLOWED_IDS") {
        admins.extend(parse_id_list(&legacy));
    }
    let public_mode = env::var("TG_PUBLIC_MODE").map(|v| v.trim() != "0").unwrap_or(true);
    if !public_mode && admins.is_empty() {
        eprintln!("TG_PUBLIC_MODE=0 requires TG_ADMIN_IDS or TG_ALLOWED_IDS");
        std::process::exit(2);
    }

    let icon_dir = env::var("ICON_DIR").unwrap_or_else(|_| "/app/icons".into());
    let webapp_url = env::var("WEBAPP_URL").ok().map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
    let webapp_port: u16 = env::var("WEBAPP_PORT").ok().and_then(|s| s.trim().parse().ok()).unwrap_or(8088);
    let digest_hour: i32 = env::var("DIGEST_HOUR").ok().and_then(|s| s.trim().parse().ok()).unwrap_or(9);

    let ctx = Arc::new(Ctx {
        icons: render::Icons::new(&icon_dir),
        icon_dir,
        tg: reqwest::Client::builder().timeout(Duration::from_secs(45)).build().expect("http client"),
        br: reqwest::Client::builder().timeout(Duration::from_secs(8)).build().expect("http client"),
        token: required("TG_BOT_TOKEN"),
        bridge: env::var("BRIDGE_URL").unwrap_or_else(|_| "http://game:8085".into()).trim_end_matches('/').to_string(),
        bridge_token: required("BRIDGE_TOKEN"),
        admins,
        public_mode,
        webapp_url,
        digest_hour,
        chats: Mutex::new(HashMap::new()),
        user_chats: Mutex::new(HashMap::new()),
        live: Mutex::new(HashMap::new()),
        last_event_id: AtomicI64::new(0),
        bridge_online: AtomicBool::new(true),
        bridge_fail_streak: AtomicI64::new(0),
        last_digest_day: Mutex::new(-1),
    });

    println!(
        "l2-tgbot-rs v0.3 started; public_mode={}; {} admin(s); bridge {}",
        ctx.public_mode,
        ctx.admins.len(),
        ctx.bridge
    );

    tg::set_commands(&ctx).await;
    tokio::spawn(alerts::run_poller(ctx.clone()));
    tokio::spawn(alerts::run_digest(ctx.clone()));
    if webapp_port > 0 {
        tokio::spawn(webapp::serve(ctx.clone(), webapp_port));
    }

    let mut offset: i64 = 0;
    loop {
        let v = ctx
            .tg("getUpdates", json!({"offset": offset, "timeout": 30, "allowed_updates": ["message", "callback_query"]}))
            .await;
        let Some(updates) = v["result"].as_array() else {
            if let Some(d) = v["description"].as_str() {
                eprintln!("telegram error: {}", d);
            }
            tokio::time::sleep(Duration::from_secs(3)).await;
            continue;
        };
        for u in updates {
            offset = u["update_id"].as_i64().unwrap_or(offset) + 1;
            let c = ctx.clone();
            let upd = u.clone();
            tokio::spawn(async move {
                routes::handle_update(c, upd).await;
            });
        }
    }
}
