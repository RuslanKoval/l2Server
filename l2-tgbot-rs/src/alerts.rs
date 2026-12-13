use serde_json::{json, Value};
use std::{
    collections::{BTreeMap, HashMap},
    sync::{atomic::Ordering, Arc},
    time::{Duration, SystemTime, UNIX_EPOCH},
};

use crate::{
    render, routes,
    state::{btn, esc, kb, n, web_btn, Ctx, Screen},
};

#[derive(Clone, Debug)]
struct FeedEntry {
    line: String,
    urgent: bool,
    btn: Option<(String, String)>,
    whisper_sender: Option<String>,
}

pub fn should_notify_level(new_level: i64, class_ready: bool) -> bool {
    class_ready || new_level >= 40 || (new_level > 0 && new_level % 5 == 0)
}

fn current_hhmm() -> String {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    // UTC+2 local display offset
    let local = (secs + 7200).rem_euclid(86400);
    format!("{:02}:{:02}", local / 3600, (local % 3600) / 60)
}

pub fn start_live(ctx: Arc<Ctx>, chat: i64, msg_id: i64, mode: String) {
    let c = ctx.clone();
    let handle = tokio::spawn(async move {
        for tick in 0..15 {
            tokio::time::sleep(Duration::from_secs(6)).await;
            let active = tick < 14;
            let screen = match mode.as_str() {
                "radar" => routes::radar_screen(&c, chat, active).await,
                "party" => routes::party_screen(&c, chat, active).await,
                _ => routes::status_screen(&c, chat, active).await,
            };
            match screen {
                Screen::Photo(png, cap, markup) => {
                    let r = c.tg_edit_photo(chat, msg_id, png, &cap, &markup).await;
                    if r["ok"].as_bool() != Some(true)
                        && !r["description"].as_str().unwrap_or("").contains("not modified")
                    {
                        break;
                    }
                }
                Screen::Text(_, _) => break,
            }
        }
        c.live.lock().unwrap().remove(&chat);
    });
    ctx.set_live(chat, handle.abort_handle());
}

pub async fn run_poller(ctx: Arc<Ctx>) {
    if let Ok(v) = ctx.bridge_raw("/events?since=0", false).await {
        ctx.last_event_id.store(n(&v, "lastId"), Ordering::Relaxed);
        ctx.bridge_online.store(true, Ordering::Relaxed);
    }

    loop {
        tokio::time::sleep(Duration::from_secs(8)).await;
        let since = ctx.last_event_id.load(Ordering::Relaxed);
        match ctx.bridge_raw(&format!("/events?since={}", since), false).await {
            Ok(v) => {
                let prev_online = ctx.bridge_online.swap(true, Ordering::Relaxed);
                let streak = ctx.bridge_fail_streak.swap(0, Ordering::Relaxed);
                if !prev_online && streak >= 3 {
                    broadcast_admins(&ctx, "🟢 <b>Сервер гри знову онлайн!</b> Міст підключено.", false).await;
                }
                let last_id = n(&v, "lastId");
                if last_id > since {
                    ctx.last_event_id.store(last_id, Ordering::Relaxed);
                }
                if let Some(events) = v["events"].as_array() {
                    if !events.is_empty() {
                        dispatch_batch(&ctx, events).await;
                    }
                }
            }
            Err(_) => {
                let streak = ctx.bridge_fail_streak.fetch_add(1, Ordering::Relaxed) + 1;
                if streak == 3 && ctx.bridge_online.swap(false, Ordering::Relaxed) {
                    broadcast_admins(&ctx, "🔴 <b>Втрачено зв'язок із сервером гри</b> (можливо рестарт).", true).await;
                }
            }
        }
    }
}

async fn broadcast_admins(ctx: &Ctx, html: &str, urgent: bool) {
    let ids: Vec<i64> = ctx.admins.iter().copied().collect();
    for chat in ids {
        upsert_alert_feed(
            ctx,
            chat,
            vec![FeedEntry {
                line: html.to_string(),
                urgent,
                btn: None,
                whisper_sender: None,
            }],
        )
        .await;
    }
}

fn target_chats_for_event(ctx: &Ctx, target_tg_id: i64, etype: &str) -> Vec<i64> {
    if target_tg_id > 0 {
        let mapped = ctx.user_chats.lock().unwrap().get(&target_tg_id).copied();
        return vec![mapped.unwrap_or(target_tg_id)];
    }
    if etype == "rb_spawn" {
        let mut all: Vec<i64> = ctx.user_chats.lock().unwrap().values().copied().collect();
        for a in &ctx.admins {
            if !all.contains(a) {
                all.push(*a);
            }
        }
        return all;
    }
    ctx.admins.iter().copied().collect()
}

async fn dispatch_batch(ctx: &Ctx, events: &[Value]) {
    let mut by_chat: BTreeMap<i64, Vec<&Value>> = BTreeMap::new();
    for ev in events {
        let etype = ev["type"].as_str().unwrap_or("");
        let target_tg_id = n(ev, "tgId");
        for chat in target_chats_for_event(ctx, target_tg_id, etype) {
            by_chat.entry(chat).or_default().push(ev);
        }
    }

    for (chat, list) in by_chat {
        let entries = build_chat_entries(ctx, chat, &list);
        if !entries.is_empty() {
            upsert_alert_feed(ctx, chat, entries).await;
        }
    }
}

fn build_chat_entries(ctx: &Ctx, chat: i64, list: &[&Value]) -> Vec<FeedEntry> {
    let prefs = ctx.with_chat(chat, |c| c.alerts.clone());

    let mut entries: Vec<FeedEntry> = Vec::new();
    let mut lvl_coalesced: HashMap<String, (i64, bool)> = HashMap::new();
    let mut champ_coalesced: HashMap<String, (usize, String)> = HashMap::new();
    let mut drops_coalesced: HashMap<String, Vec<(String, i64)>> = HashMap::new();
    let mut rb_coalesced: Vec<(String, i64)> = Vec::new();

    for ev in list {
        let etype = ev["type"].as_str().unwrap_or("");
        let cname = ev["char"].as_str().unwrap_or("harley");
        match etype {
            "level_up" if prefs.level_up => {
                let nl = n(ev, "newLevel");
                let cr = ev["classReady"].as_bool() == Some(true);
                let cur = lvl_coalesced.entry(cname.to_string()).or_insert((nl, cr));
                if nl > cur.0 {
                    cur.0 = nl;
                }
                cur.1 |= cr;
            }
            "death" if prefs.death => {
                let key = format!("death:{}", cname);
                if ctx.with_chat(chat, |c| c.can_alert(&key, 120)) {
                    let atk = ev["attacker"].as_str().unwrap_or("?");
                    entries.push(FeedEntry {
                        line: format!("💀 <b>{}</b> загинув (від {})", esc(cname), esc(atk)),
                        urgent: true,
                        btn: Some(("💚 Оживити".into(), "revive".into())),
                        whisper_sender: None,
                    });
                }
            }
            "party_death" if prefs.death => {
                if ctx.with_chat(chat, |c| c.can_alert("pdeath", 180)) {
                    let member = ev["member"].as_str().unwrap_or("?");
                    entries.push(FeedEntry {
                        line: format!("⚰️ Паті: <b>{}</b> загинув", esc(member)),
                        urgent: false,
                        btn: None,
                        whisper_sender: None,
                    });
                }
            }
            "super_champion_spawn" => {
                let mob = ev["mob"].as_str().unwrap_or("?");
                entries.push(FeedEntry {
                    line: format!("🔥 <b>З’явився суперчемпіон ×200</b> — {} (рівень {}). Поруч із {}.", esc(mob), n(ev, "level"), esc(cname)),
                    urgent: true,
                    btn: None,
                    whisper_sender: None,
                });
            }
            "champion_kill" if prefs.champion => {
                let mob = ev["mob"].as_str().unwrap_or("?").to_string();
                let ent = champ_coalesced.entry(cname.to_string()).or_insert((0, mob));
                ent.0 += 1;
            }
            "rare_drop" if prefs.rare_drop => {
                let nm = ev["name"].as_str().unwrap_or("?").to_string();
                let cnt = n(ev, "count").max(1);
                drops_coalesced.entry(cname.to_string()).or_default().push((nm, cnt));
            }
            "market_sold" => {
                entries.push(FeedEntry {
                    line: format!(
                        "💰 Продано <b>{}</b> x{} (+{} Adena)",
                        esc(ev["name"].as_str().unwrap_or("?")),
                        n(ev, "count"),
                        n(ev, "price")
                    ),
                    urgent: true,
                    btn: Some(("🏛 Аукціон".into(), "mkt:0".into())),
                    whisper_sender: None,
                });
            }
            "trade_received" => {
                entries.push(FeedEntry {
                    line: format!(
                        "🎁 Передача від <b>{}</b>: {} ({})",
                        esc(ev["from"].as_str().unwrap_or("?")),
                        esc(ev["what"].as_str().unwrap_or("?")),
                        esc(cname)
                    ),
                    urgent: true,
                    btn: None,
                    whisper_sender: None,
                });
            }
            "low_shots" if prefs.low_res => {
                let key = format!("shots:{}", cname);
                if ctx.with_chat(chat, |c| c.can_alert(&key, 1800)) {
                    entries.push(FeedEntry {
                        line: format!("⚠️ Мало сосок ({} шт.) · {}", n(ev, "count"), esc(cname)),
                        urgent: false,
                        btn: Some(("🛒 Магазин".into(), "shop:0".into())),
                        whisper_sender: None,
                    });
                }
            }
            "restock_fail" if prefs.low_res => {
                let key = format!("restock:{}", cname);
                if ctx.with_chat(chat, |c| c.can_alert(&key, 1800)) {
                    entries.push(FeedEntry {
                        line: format!(
                            "🛒 Автодокуп: не вистачає Adena ({}) · {}",
                            esc(ev.get("items").and_then(|v| v.as_str()).unwrap_or("")),
                            esc(cname)
                        ),
                        urgent: false,
                        btn: None,
                        whisper_sender: None,
                    });
                }
            }
            "low_shadow" if prefs.low_res => {
                let key = format!("shadow:{}", cname);
                if ctx.with_chat(chat, |c| c.can_alert(&key, 1800)) {
                    entries.push(FeedEntry {
                        line: format!("⏳ Shadow-зброя сідає ({} хв) · {}", n(ev, "mana"), esc(cname)),
                        urgent: false,
                        btn: Some(("🛒 Магазин".into(), "shop:0".into())),
                        whisper_sender: None,
                    });
                }
            }
            "bag_full" if prefs.low_res => {
                let key = format!("bag:{}", cname);
                if ctx.with_chat(chat, |c| c.can_alert(&key, 1800)) {
                    entries.push(FeedEntry {
                        line: format!("🎒 Сумка повна ({}/{}) · {}", n(ev, "slots"), n(ev, "limit"), esc(cname)),
                        urgent: false,
                        btn: Some(("💰 Продати треш".into(), "sell_trash".into())),
                        whisper_sender: None,
                    });
                }
            }
            "rb_spawn" if prefs.rb_spawn => {
                rb_coalesced.push((ev["name"].as_str().unwrap_or("?").to_string(), n(ev, "level")));
            }
            "chat" if prefs.chat => {
                let ct = ev["chatType"].as_str().unwrap_or("WHISPER");
                let from = ev["from"].as_str().unwrap_or("?");
                let text = ev["text"].as_str().unwrap_or("");
                if ct == "WHISPER" {
                    let key = format!("pm:{}", from);
                    if ctx.with_chat(chat, |c| c.can_alert(&key, 5)) {
                        entries.push(FeedEntry {
                            line: format!("💬 <b>[PM] {}</b>: {}", esc(from), esc(text)),
                            urgent: true,
                            btn: None,
                            whisper_sender: Some(from.to_string()),
                        });
                    }
                } else if ct == "CLAN" {
                    let key = format!("clan:{}", from);
                    if ctx.with_chat(chat, |c| c.can_alert(&key, 30)) {
                        entries.push(FeedEntry {
                            line: format!("💬 <b>[Clan] {}</b>: {}", esc(from), esc(text)),
                            urgent: false,
                            btn: None,
                            whisper_sender: None,
                        });
                    }
                }
            }
            _ => {}
        }
    }

    for (cname, (new_level, class_ready)) in lvl_coalesced {
        if !should_notify_level(new_level, class_ready) {
            continue;
        }
        let key = format!("lvl:{}", cname);
        let allowed = class_ready || ctx.with_chat(chat, |c| c.can_alert(&key, 30));
        if allowed {
            let suffix = if class_ready { " 🎓 Профа готова!" } else { "" };
            entries.push(FeedEntry {
                line: format!("🎉 <b>{}</b> → Lv.{}{}", esc(&cname), new_level, suffix),
                urgent: class_ready,
                btn: if class_ready {
                    Some(("🎓 Профа".into(), "cc".into()))
                } else {
                    None
                },
                whisper_sender: None,
            });
        }
    }

    for (cname, (cnt, mob)) in champ_coalesced {
        let key = format!("champ:{}", cname);
        if ctx.with_chat(chat, |c| c.can_alert(&key, 180)) {
            let line = if cnt > 1 {
                format!("★ <b>{}</b>: чемпіони x{}", esc(&cname), cnt)
            } else {
                format!("★ <b>{}</b>: чемпіон {}", esc(&cname), esc(&mob))
            };
            entries.push(FeedEntry {
                line,
                urgent: false,
                btn: None,
                whisper_sender: None,
            });
        }
    }

    for (cname, items) in drops_coalesced {
        let key = format!("drop:{}", cname);
        if ctx.with_chat(chat, |c| c.can_alert(&key, 60)) {
            let first = &items[0];
            let extra = if items.len() > 1 {
                format!(" (+ ще {})", items.len() - 1)
            } else {
                String::new()
            };
            entries.push(FeedEntry {
                line: format!("💎 <b>{}</b> x{}{} ({})", esc(&first.0), first.1, extra, esc(&cname)),
                urgent: false,
                btn: Some(("🎒 Сумка".into(), "inv:0".into())),
                whisper_sender: None,
            });
        }
    }

    if !rb_coalesced.is_empty() && ctx.with_chat(chat, |c| c.can_alert("rb", 300)) {
        let first = &rb_coalesced[0];
        let extra = if rb_coalesced.len() > 1 {
            format!(" (+ ще {})", rb_coalesced.len() - 1)
        } else {
            String::new()
        };
        entries.push(FeedEntry {
            line: format!("🐉 Респ РБ: <b>{}</b> (Lv.{}){}", esc(&first.0), first.1, extra),
            urgent: false,
            btn: Some(("🐉 Боси".into(), "rb:0:l".into())),
            whisper_sender: None,
        });
    }

    entries
}

async fn upsert_alert_feed(ctx: &Ctx, chat: i64, entries: Vec<FeedEntry>) {
    if entries.is_empty() {
        return;
    }
    let ts = current_hhmm();
    let any_urgent = entries.iter().any(|e| e.urgent);
    let last_whisper = entries.iter().rev().find_map(|e| e.whisper_sender.clone());

    let mut ctx_btns: Vec<(String, String)> = Vec::new();
    for e in entries.iter().rev() {
        if let Some((lbl, cb)) = &e.btn {
            if !ctx_btns.iter().any(|(_, existing_cb)| existing_cb == cb) {
                ctx_btns.push((lbl.clone(), cb.clone()));
                if ctx_btns.len() >= 2 {
                    break;
                }
            }
        }
    }

    let (body, existing_mid) = ctx.with_chat(chat, |c| {
        for e in &entries {
            c.alert_log.push_back(format!("• <code>{}</code> {}", ts, e.line));
            while c.alert_log.len() > 8 {
                c.alert_log.pop_front();
            }
        }
        let mut msg = String::from("🔔 <b>Стрічка подій</b>\n");
        let lines: Vec<&str> = c.alert_log.iter().map(|s| s.as_str()).collect();
        msg.push_str(&lines.join("\n"));
        if let Some(ref sender) = last_whisper {
            msg.push_str(&format!("\n<i>(Reply на це повідомлення відповість в ПМ для {})</i>", esc(sender)));
        }
        (msg, c.alert_msg)
    });

    let mut rows: Vec<Vec<Value>> = Vec::new();
    if !ctx_btns.is_empty() {
        rows.push(ctx_btns.into_iter().map(|(l, d)| btn(&l, &d)).collect());
    }
    rows.push(vec![btn("🏠 Меню", "menu"), btn("🗑 Очистити", "al_clr"), btn("🔕 Тихо", "al_mute")]);
    if let Some(ref url) = ctx.webapp_url {
        rows.insert(0, vec![web_btn("⚔️ Відкрити гру", url)]);
    }
    let markup = kb(rows);

    let mut final_mid = None;
    if let Some(aid) = existing_mid {
        let r = ctx
            .tg(
                "editMessageText",
                json!({"chat_id": chat, "message_id": aid, "text": body, "parse_mode": "HTML", "reply_markup": markup}),
            )
            .await;
        if r["ok"].as_bool() == Some(true) || r["description"].as_str().unwrap_or("").contains("not modified") {
            final_mid = Some(aid);
        }
    }

    if final_mid.is_none() {
        let r = ctx
            .tg(
                "sendMessage",
                json!({
                    "chat_id": chat,
                    "text": body,
                    "parse_mode": "HTML",
                    "reply_markup": markup,
                    "disable_notification": !any_urgent
                }),
            )
            .await;
        if let Some(new_id) = r["result"]["message_id"].as_i64() {
            final_mid = Some(new_id);
            ctx.with_chat(chat, |c| c.alert_msg = Some(new_id));
        }
    }

    if let (Some(mid), Some(sender)) = (final_mid, last_whisper) {
        ctx.with_chat(chat, |c| {
            if c.pm_replies.len() > 200 {
                c.pm_replies.clear();
            }
            c.pm_replies.insert(mid, sender);
        });
    }
}

pub async fn run_digest(ctx: Arc<Ctx>) {
    if ctx.digest_hour < 0 || ctx.digest_hour > 23 {
        return;
    }
    loop {
        tokio::time::sleep(Duration::from_secs(60)).await;
        let secs = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0);
        let day = secs / 86400;
        let hour = ((secs % 86400) / 3600) as i32;
        if hour != ctx.digest_hour {
            continue;
        }
        {
            let mut last_day = ctx.last_digest_day.lock().unwrap();
            if *last_day == day {
                continue;
            }
            *last_day = day;
        }
        let mut chats: Vec<i64> = ctx.user_chats.lock().unwrap().values().copied().collect();
        for a in &ctx.admins {
            if !chats.contains(a) {
                chats.push(*a);
            }
        }
        for chat in chats {
            let want = ctx.with_chat(chat, |c| c.alerts.digest);
            if !want {
                continue;
            }
            if let (Ok(ana), Ok(st)) = (
                ctx.bridge_for(chat, "/analytics?window=24h", false).await,
                ctx.bridge_for(chat, "/status", false).await,
            ) {
                let png = render::analytics_card(&ctx.icons, &ana, &st);
                let cap = format!(
                    "🌅 <b>Ранковий дайджест ({})</b>\nLv.{} ({:.2}%) · Вбито: {} · +{} Adena",
                    esc(st["name"].as_str().unwrap_or("?")),
                    n(&st, "level"),
                    st["expPct"].as_f64().unwrap_or(0.0),
                    n(&ana, "kills"),
                    n(&ana, "adenaGained")
                );
                let _ = ctx
                    .tg_photo_opts(chat, png, &cap, &kb(vec![vec![btn("🏠 Меню", "menu")]]), true)
                    .await;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::{AlertPrefs, ChatState};

    #[test]
    fn default_alert_prefs_quiet() {
        let mut p = AlertPrefs::default();
        assert!(p.level_up);
        assert!(p.death);
        assert!(!p.rare_drop);
        assert!(!p.champion);
        assert!(!p.rb_spawn);
        assert!(!p.digest);
        assert!(p.any_enabled());

        p.set_all(false);
        assert!(!p.any_enabled());

        p.set_basic();
        assert!(p.any_enabled());
        assert!(!p.rare_drop);
    }

    #[test]
    fn level_up_milestone_filter() {
        assert!(!should_notify_level(2, false));
        assert!(!should_notify_level(4, false));
        assert!(!should_notify_level(19, false));
        assert!(should_notify_level(5, false));
        assert!(should_notify_level(10, false));
        assert!(should_notify_level(20, false));
        assert!(should_notify_level(21, true));
        assert!(should_notify_level(41, false));
    }

    #[test]
    fn chat_state_rate_limits_alerts() {
        let mut st = ChatState::default();
        assert!(st.can_alert("death:Hero", 120));
        assert!(!st.can_alert("death:Hero", 120));
        assert!(st.can_alert("death:Other", 120));
    }
}
