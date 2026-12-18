use serde_json::Value;
use std::sync::Arc;

use crate::{
    alerts,
    bridge::url_encode,
    render,
    state::{back_kb, btn, err_screen, esc, kb, n, web_btn, Ctx, PendingInput, Screen, Tx},
    tg,
};

/// "Фарм-інста Lv.30 · Hard ×8 · ⏳ 12хв" when the character is in an instance, otherwise the town name.
pub fn location_label(v: &Value) -> String {
    let i = &v["instance"];
    if !i.is_object() {
        return v["town"].as_str().unwrap_or("").to_string();
    }
    let mut label = match (i["kind"].as_str(), i["level"].as_i64()) {
        (Some("farm"), Some(lv)) => {
            let d = match i["diff"].as_str() {
                Some("MEGA_HARD") => format!("Mega Hard ×{}", i["mult"].as_i64().unwrap_or(1)),
                Some("HARD") => "Hard ×8".to_string(),
                Some("EASY") => "Izi ×2".to_string(),
                _ => "Normal ×4".to_string(),
            };
            format!("🏰 Фарм-інста Lv.{} · {}", lv, d)
        }
        (Some("raid"), _) => "🐉 Рейд-інста".to_string(),
        _ => format!("🏰 Інстанс #{}", n(i, "id")),
    };
    if let Some(left) = i["leftSec"].as_i64() {
        label.push_str(&format!(" · ⏳ {}хв", left / 60));
    }
    label
}

fn parse_id(arg: &str) -> Option<i64> {
    arg.trim().parse::<i64>().ok().filter(|v| *v > 0)
}

pub fn menu_kb(ctx: &Ctx, uid: i64, paused: bool, class_ready: bool) -> Value {
    let cc_btn = if class_ready {
        btn("🎓 ПРОФА ГОТОВА!", "cc")
    } else {
        btn("🎓 Профа", "cc")
    };
    let mut rows = vec![
        vec![btn("📊 Статус", "status"), btn("📡 Радар", "radar"), btn("📍 Локація", "loc")],
        vec![btn("🎒 Сумка", "inv:0"), btn("🧍 Кукла", "doll"), cc_btn],
        vec![btn("🛒 Магазин", "shop:0"), btn("⚒️ Апгрейд", "upgrade"), btn("🏛 Аукціон", "mkt:0")],
        vec![btn("⛺ Лавки", "stores:0"), btn("⚔️ Фарм", "farm"), btn("👥 Паті", "party")],
        vec![btn("🔮 Бафи", "buffs"), btn("📈 Аналітика", "ana:1h"), btn("🏦 Склад", "wh:0")],
        vec![btn("🔥 Точка", "enc"), btn("👥 Мої герої", "roster"), btn("🔔 Алерти", "alerts")],
        vec![btn("🏆 Топ-100", "top:0"), btn("🧬 Сабклас", "sub")],
        vec![btn("🗺 Телепорти", "ftele"), if paused { btn("▶️ Старт", "resume") } else { btn("⏸ Пауза", "pause") }],
    ];
    if ctx.is_admin(uid) {
        rows.push(vec![btn("🐉 РБ інсти", "raid_inst"), btn("🖥 Сервер", "admin")]);
    }
    if let Some(ref url) = ctx.webapp_url {
        rows.insert(0, vec![web_btn("⚔️ Відкрити гру", url)]);
    }
    kb(rows)
}

pub async fn roster_screen(ctx: &Ctx, chat: i64) -> Screen {
    let uid = ctx.chat_user(chat);
    let v = match ctx.bridge_account(uid, "/account/roster", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let chars = v["chars"].as_array().cloned().unwrap_or_default();
    let max_slots = n(&v, "maxSlots").max(3) as usize;

    let mut rows = vec![];
    if !chars.is_empty() {
        let pick_btns: Vec<Value> = chars
            .iter()
            .map(|c| {
                let nm = c["name"].as_str().unwrap_or("?");
                let lv = n(c, "level");
                let dead = c["dead"].as_bool() == Some(true);
                let paused = c["paused"].as_bool() == Some(true);
                let ico = if dead { "💀" } else if paused { "⏸" } else { "⚔️" };
                btn(&format!("{} {} (Lv.{})", ico, nm, lv), &format!("pick:{}", nm))
            })
            .collect();
        for ch in pick_btns.chunks(2) {
            rows.push(ch.to_vec());
        }
    }
    if chars.len() < max_slots {
        let label = if chars.is_empty() { "✨ Створити першого персонажа" } else { "➕ Створити персонажа" };
        rows.push(vec![btn(label, "newchar")]);
    }
    rows.push(vec![btn("🏛 Аукціон", "mkt:0"), btn("⛺ Лавки", "stores:0"), btn("🔄 Оновити", "roster")]);
    if ctx.is_admin(uid) {
        rows.push(vec![btn("🐉 РБ інсти", "raid_inst"), btn("🖥 Сервер", "admin")]);
    }
    if let Some(ref url) = ctx.webapp_url {
        rows.insert(0, vec![web_btn("⚔️ Відкрити гру", url)]);
    }

    let caption = if chars.is_empty() {
        "⚔️ <b>Ласкаво просимо до Lineage 2 Interlude!</b>\nТи можеш створити до <b>3 персонажів</b>, обрати їм локацію та качати їх 24/7 прямо з Telegram, одягати, брати профу і торгувати з іншими гравцями.".to_string()
    } else {
        format!("👥 <b>Твої герої ({}/{} слотів)</b> — обери персонажа для керування:", chars.len(), max_slots)
    };
    Screen::Photo(render::roster_card(&ctx.icons, &v), caption, kb(rows))
}

fn create_class_screen_with_caption(ctx: &Ctx, caption: &str) -> Screen {
    let classes = [
        (0, "Human Fighter"),
        (10, "Human Mystic"),
        (18, "Elven Fighter"),
        (25, "Elven Mystic"),
        (31, "Dark Fighter"),
        (38, "Dark Mystic"),
        (44, "Orc Fighter"),
        (49, "Orc Mystic"),
        (53, "Dwarf Fighter"),
    ];
    let mut rows = vec![];
    for chunk in classes.chunks(3) {
        rows.push(chunk.iter().map(|(id, nm)| btn(nm, &format!("nc:{}", id))).collect());
    }
    rows.push(vec![btn("◀ Назад до героїв", "roster")]);
    Screen::Photo(
        render::create_class_card(&ctx.icons),
        caption.to_string(),
        kb(rows),
    )
}

fn create_class_screen(ctx: &Ctx) -> Screen {
    create_class_screen_with_caption(ctx, "✨ <b>Крок 1/3: Обери расу та стартовий клас</b>:")
}

/// `/start` when the Mini App is enabled: the whole game lives in the app, the chat only carries alerts.
fn welcome_app_screen(url: &str) -> Screen {
    Screen::Text(
        "⚔️ <b>Lineage 2 Interlude · Telegram</b>\n\n\
         Уся гра тепер у додатку: герої, фарм, сумка, магазин, аукціон, паті, бафи, заточка й графіки.\n\n\
         Натисни <b>⚔️ Грати</b> нижче (або кнопку біля поля вводу). Сюди в чат приходитимуть лише сповіщення: \
         левел-ап, смерть, рідкісний дроп, респ босів.\n\n\
         <i>Класичне меню в чаті: /menu</i>"
            .to_string(),
        kb(vec![
            vec![web_btn("⚔️ Грати", url)],
            vec![btn("🔔 Сповіщення", "alerts"), btn("📋 Меню в чаті", "menu")],
        ]),
    )
}

pub async fn start_or_register(ctx: &Ctx, chat: i64) -> Screen {
    let uid = ctx.chat_user(chat);
    match ctx.bridge_account(uid, "/account/roster", false).await {
        Ok(v) if v["chars"].as_array().map(|a| a.is_empty()).unwrap_or(true) => create_class_screen_with_caption(
            ctx,
            "⚔️ <b>Ласкаво просимо до Lineage 2 Interlude!</b>\n✨ <b>Реєстрація · Крок 1/3: Обери расу та стартовий клас</b>:",
        ),
        _ => roster_screen(ctx, chat).await,
    }
}

async fn location_picker_screen(ctx: &Ctx, chat: i64) -> Screen {
    let st = match ctx.bridge_for(chat, "/status", false).await {
        Ok(s) => s,
        Err(e) => return err_screen(&e),
    };
    let lvl = n(&st, "level").max(1);
    let cname = st["name"].as_str().unwrap_or("Герой");

    let all_rooms: [i64; 16] = [5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60, 65, 70, 75, 80];
    let mut rooms: Vec<i64> = all_rooms.iter().copied().filter(|&r| (r - lvl).abs() <= 10).collect();
    if rooms.is_empty() {
        let mut sorted = all_rooms.to_vec();
        sorted.sort_by_key(|&r| (r - lvl).abs());
        rooms = sorted.into_iter().take(3).collect();
        rooms.sort();
    }
    rooms.truncate(5);

    let mut rows = vec![];
    for &r in &rooms {
        rows.push([("Izi", "easy"), ("Norm", "normal"), ("Hard", "hard"), ("🔥Mega", "mega_hard")].iter().map(|&(label, diff)| btn(&format!("{} {}", r, label), &format!("gof:inst:{}:{}", r, diff))).collect());
    }
    rows.push(vec![btn("🐉 РБ інсти", "raid_inst"), btn("🏠 Меню героя", "menu")]);
    Screen::Photo(
        render::location_picker_card(&ctx.icons, lvl, cname),
        format!(
            "🏰 <b>Інсти під твій рівень {} (Lv.{})</b> — обери, щоб зайти й почати кач:\n{}",
            esc(cname),
            lvl,
            rooms.iter().map(|&r| format!("🏰 Lv.{} — {}", r, instance_hall(r))).collect::<Vec<_>>().join("\n")
        ),
        kb(rows),
    )
}

/// The Dimensional Rift hall each farm-instance level opens in (FarmInstance.HALLS, levels 5..80).
pub fn instance_hall(level: i64) -> &'static str {
    const HALLS: [&str; 16] = [
        "Зал рекрутів №8", "Зал рекрутів №6", "Зал солдатів №8", "Зал солдатів №6",
        "Зал капітанів №8", "Зал капітанів №6", "Зал командирів №8", "Зал командирів №6",
        "Зал офіцерів №8", "Зал офіцерів №6", "Зал героїв №8", "Зал героїв №6",
        "Зал рекрутів №5", "Зал солдатів №5", "Зал капітанів №5", "Зал командирів №5",
    ];
    HALLS[((level / 5) - 1).clamp(0, 15) as usize]
}

pub async fn menu(ctx: &Ctx, chat: i64) -> Screen {
    let uid = ctx.chat_user(chat);
    match ctx.bridge_for(chat, "/status", false).await {
        Ok(v) => {
            let name = v["name"].as_str().unwrap_or("");
            if !name.is_empty() {
                ctx.with_chat(chat, |c| {
                    if c.selected_char.is_none() {
                        c.selected_char = Some(name.to_string());
                    }
                });
            }
            let paused = v["paused"].as_bool().unwrap_or(false);
            let class_ready = v["classReady"].as_bool().unwrap_or(false);
            let caption = format!("<b>{}</b> · Lv.{} · <i>{}</i>", esc(name), n(&v, "level"), esc(&location_label(&v)));
            Screen::Photo(render::menu_card(&ctx.icons, &v), caption, menu_kb(ctx, uid, paused, class_ready))
        }
        Err(_) => start_or_register(ctx, chat).await,
    }
}

pub async fn status_screen(ctx: &Ctx, chat: i64, live: bool) -> Screen {
    let v = match ctx.bridge_for(chat, "/status", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let paused = v["paused"].as_bool().unwrap_or(false);
    let dead = v["dead"].as_bool().unwrap_or(false);
    let class_ready = v["classReady"].as_bool().unwrap_or(false);
    let caption = format!(
        "{}<b>{}</b> · Lv.{} · <i>EXP {:.2}%</i>\n📍 {}\n{}",
        if live { "🔴 <b>LIVE</b> · " } else { "" },
        esc(v["name"].as_str().unwrap_or("?")),
        n(&v, "level"),
        v["expPct"].as_f64().unwrap_or(0.0),
        esc(&location_label(&v)),
        rating_line(&v)
    );
    let mut rows = vec![
        vec![
            btn("🔄 Оновити", "status"),
            if live { btn("⏹ Стоп Live", "live:stop") } else { btn("🔴 Live 90с", "live:status") },
            btn("📍 Локація", "loc"),
        ],
        vec![
            if paused { btn("▶️ Старт", "resume") } else { btn("⏸ Пауза", "pause") },
            if dead { btn("💚 Оживити", "revive") } else { btn("🏘 У місто", "town") },
            btn("🏠 Меню", "menu"),
        ],
    ];
    if class_ready {
        rows.insert(1, vec![btn("🎓 Змінити професію!", "cc")]);
    }
    Screen::Photo(render::status_card(&ctx.icons, &v), caption, kb(rows))
}

pub async fn radar_screen(ctx: &Ctx, chat: i64, live: bool) -> Screen {
    let v = match ctx.bridge_for(chat, "/radar?range=2500", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let cnt = &v["counts"];
    let caption = format!(
        "{}📡 <b>Радар</b> · Мобів: {} (★{}) · Паті: {} · Дроп: {}",
        if live { "🔴 <b>LIVE</b> · " } else { "" },
        n(cnt, "mobs"),
        n(cnt, "champs"),
        n(cnt, "party"),
        n(cnt, "drops")
    );
    let markup = kb(vec![
        vec![
            btn("🔄 Оновити", "radar"),
            if live { btn("⏹ Стоп Live", "live:stop") } else { btn("🔴 Live 90с", "live:radar") },
        ],
        vec![btn("🏰 Змінити інсту", "loc"), btn("🏠 Меню", "menu")],
    ]);
    Screen::Photo(render::radar_card(&v), caption, markup)
}

async fn analytics_screen(ctx: &Ctx, chat: i64, win: &str) -> Screen {
    let w = match win {
        "6h" | "24h" => win,
        _ => "1h",
    };
    let ana_path = format!("/analytics?window={}", w);
    let (v, st) = match tokio::join!(ctx.bridge_for(chat, &ana_path, false), ctx.bridge_for(chat, "/status", false)) {
        (Ok(a), Ok(s)) => (a, s),
        (Err(e), _) | (_, Err(e)) => return err_screen(&e),
    };
    let caption = format!("📈 <b>Аналітика [{}]</b> · Мобів: {} · Смертей: {}", w, n(&v, "kills"), n(&v, "deaths"));
    let markup = kb(vec![
        vec![
            btn(if w == "1h" { "[1г]" } else { "1г" }, "ana:1h"),
            btn(if w == "6h" { "[6г]" } else { "6г" }, "ana:6h"),
            btn(if w == "24h" { "[24г]" } else { "24г" }, "ana:24h"),
        ],
        vec![btn("🔄 Скинути сесію", "ana_rst"), btn("🏠 Меню", "menu")],
    ]);
    Screen::Photo(render::analytics_card(&ctx.icons, &v, &st), caption, markup)
}

fn grid_buttons(items: &[Value], first_index: usize, cols: usize, back: &str) -> Vec<Vec<Value>> {
    let mut rows: Vec<Vec<Value>> = vec![];
    for (chunk_no, chunk) in items.chunks(cols).enumerate() {
        rows.push(
            chunk
                .iter()
                .enumerate()
                .map(|(i, it)| btn(&(first_index + chunk_no * cols + i).to_string(), &format!("it:{}:{}", n(it, "objId"), back)))
                .collect(),
        );
    }
    rows
}

fn cat_label(c: &str) -> &'static str {
    match c {
        "equip" => "Екіп",
        "consume" => "Витратні",
        "mats" => "Реси",
        "recipe" => "Рецепти",
        _ => "Все",
    }
}

async fn inventory(ctx: &Ctx, chat: i64, page: i64) -> Screen {
    let (cat, sort, query) = ctx.with_chat(chat, |c| (c.inv_cat.clone(), c.inv_sort.clone(), c.inv_query.clone()));
    let path = format!("/inventory?page={}&cat={}&sort={}&q={}", page, cat, sort, url_encode(&query));
    let v = match ctx.bridge_for(chat, &path, false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let pg = n(&v, "page");
    let pages = n(&v, "pages");
    let total = n(&v, "total");
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let first = (pg as usize) * 40 + 1;
    let adena = n(&v, "adena");
    let mut flabel = cat_label(&cat).to_string();
    if !query.is_empty() {
        flabel = format!("{} «{}»", flabel, query);
    }
    let caption = format!("🎒 <b>Сумка [{}]</b> · стор. {}/{} ({} предм.) · сорт: <i>{}</i>", esc(&flabel), pg + 1, pages, total, sort);

    let mut rows = grid_buttons(&items, first, render::COLS as usize, &format!("i{}", pg));
    rows.push(vec![
        btn(if cat == "all" { "[Все]" } else { "Все" }, "icat:all"),
        btn(if cat == "equip" { "[Екіп]" } else { "Екіп" }, "icat:equip"),
        btn(if cat == "consume" { "[Витр]" } else { "Витр" }, "icat:consume"),
        btn(if cat == "mats" { "[Реси]" } else { "Реси" }, "icat:mats"),
        btn(if cat == "recipe" { "[Рец]" } else { "Рец" }, "icat:recipe"),
    ]);
    rows.push(vec![
        btn(if query.is_empty() { "🔍 Пошук" } else { "✖ Скинути" }, if query.is_empty() { "isearch" } else { "iclear" }),
        btn(&format!("⇅ {}", sort), "isort"),
        btn("💰 Продати треш", "sell_trash"),
        btn("🏦 Реси в ВХ", "wh_mats"),
    ]);
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("inv:{}", pg - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("inv:{}", pg + 1)));
    }
    rows.push(nav);
    Screen::Photo(render::grid(&ctx.icons, &items, first, pg, pages, total, adena, &flabel), caption, kb(rows))
}

async fn paperdoll(ctx: &Ctx, chat: i64) -> Screen {
    let (eq, st) = match tokio::join!(ctx.bridge_for(chat, "/equipment", false), ctx.bridge_for(chat, "/status", false)) {
        (Ok(e), Ok(s)) => (e, s),
        (Err(e), _) | (_, Err(e)) => return err_screen(&e),
    };
    let items = eq["items"].as_array().cloned().unwrap_or_default();
    let mut rows = grid_buttons(&items, 1, 7, "d");
    rows.push(vec![btn("🛡 Списком", "equip"), btn("🛒 Магазин екіпу", "shcat:weapon"), btn("🏠 Меню", "menu")]);
    Screen::Photo(
        render::paperdoll_card(&ctx.icons, &eq, &st),
        format!("🧍 <b>Кукла {}</b> · {} одягнених слотів:", esc(st["name"].as_str().unwrap_or("")), items.len()),
        kb(rows),
    )
}

async fn equipment(ctx: &Ctx, chat: i64) -> Screen {
    let v = match ctx.bridge_for(chat, "/equipment", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let mut rows = grid_buttons(&items, 1, 6, "e");
    rows.push(vec![btn("🧍 Кукла", "doll"), btn("🔄 Оновити", "equip"), btn("🏠 Меню", "menu")]);
    let caption = format!("🛡 <b>Екіпірування</b> · {} предм. — натисни номер:", items.len());
    Screen::Photo(render::equipment_card(&ctx.icons, &items), caption, kb(rows))
}

async fn item_card(ctx: &Ctx, chat: i64, obj_id: i64, back: &str) -> Screen {
    let v = match ctx.bridge_for(chat, &format!("/item?objId={}", obj_id), false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let it = &v["item"];
    let equipped = it["equipped"].as_bool() == Some(true);
    let kind = it["type"].as_str().unwrap_or("etc");
    let enchant = n(it, "enchant");
    let item_id = n(it, "itemId");
    let caption = format!(
        "<b>{}{}</b> · шт: {} · ID: {}",
        esc(it["name"].as_str().unwrap_or("?")),
        if enchant > 0 { format!(" +{}", enchant) } else { String::new() },
        n(it, "count"),
        item_id,
    );
    let mut rows: Vec<Vec<Value>> = vec![];
    let mut r1 = vec![];
    if it["equipable"].as_bool() == Some(true) {
        r1.push(if equipped { btn("❌ Зняти", &format!("unwear:{}", obj_id)) } else { btn("✅ Одягнути", &format!("wear:{}", obj_id)) });
        if it["enchantable"].as_bool() == Some(true) {
            r1.push(btn("🔥 Точити", &format!("enc_i:{}", obj_id)));
        }
    } else if kind == "etc" && item_id != 57 {
        r1.push(btn("🧪 Використати", &format!("use:{}", obj_id)));
    }
    if !r1.is_empty() {
        rows.push(r1);
    }
    if !equipped && item_id != 57 && item_id != 3470 {
        rows.push(vec![
            btn("🏷 На аукціон", &format!("mkt_l:{}", obj_id)),
            btn("🎁 Передати", &format!("tr_p:{}", obj_id)),
        ]);
        rows.push(vec![
            btn("🏦 На склад", &format!("wh_dep:{}", obj_id)),
            btn("💰 Продати", &format!("sell_it:{}", obj_id)),
        ]);
    }
    let back_btn = match back {
        "d" => btn("◀ До кукли", "doll"),
        "e" => btn("◀ До екіпу", "equip"),
        _ => match back.strip_prefix('i') {
            Some(page) => btn("◀ До сумки", &format!("inv:{}", page)),
            None => btn("◀ До сумки", "inv:0"),
        },
    };
    rows.push(vec![back_btn, btn("🏠 Меню", "menu")]);
    Screen::Photo(render::single(&ctx.icons, it), caption, kb(rows))
}

fn loot_label(id: i64) -> &'static str {
    match id {
        0 => "Хто підняв",
        1 => "Випадково",
        2 => "Випадково + Спойл",
        3 => "По черзі",
        4 => "По черзі + Спойл",
        _ => "Випадково",
    }
}

pub async fn party_screen(ctx: &Ctx, chat: i64, live: bool) -> Screen {
    let v = match ctx.bridge_for(chat, "/party", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let members = v["members"].as_array().cloned().unwrap_or_default();
    let tsize = n(&v, "targetSize");
    let auto_party = v["autoParty"].as_bool() != Some(false);
    let own_first = v["ownCharsFirst"].as_bool() == Some(true);
    let loot_id = v["loot"].as_i64().unwrap_or(1);
    let loot_name = loot_label(loot_id);
    let caption = if members.is_empty() {
        format!("👥 <b>Паті</b> · без групи · 🎲 <i>{}</i>", loot_name)
    } else {
        format!("{}👥 <b>Паті</b> · {} / 9 (ціль: {}) · 🎲 <i>{}</i>", if live { "🔴 <b>LIVE</b> · " } else { "" }, members.len(), tsize, loot_name)
    };
    let rows = vec![
        vec![btn("➕ Хілер", "padd:h"), btn("➕ ДД", "padd:d"), btn("🧲 Pull", "ppull")],
        vec![btn("🔄 Перезібрати", "preb"), btn("➖ Кік...", "pkick"), btn("🤖 Всі боти", "pbots")],
        vec![
            btn("Ціль -1", &format!("psize:{}", (tsize - 1).max(1))),
            btn("Ціль +1", &format!("psize:{}", (tsize + 1).min(9))),
            if live { btn("⏹ Стоп", "live:stop") } else { btn("🔴 Live", "live:party") },
        ],
        vec![
            btn(if auto_party { "🤖 Автопаті: ON" } else { "✋ Автопаті: OFF" }, if auto_party { "pauto:0" } else { "pauto:1" }),
            btn(if own_first { "👥 Свої перші: ON" } else { "👥 Свої перші: OFF" }, if own_first { "pown:0" } else { "pown:1" }),
        ],
        vec![
            btn("🎲 Лут паті", "ploot"),
            btn("🔄 Оновити", "party"),
            btn("🏠 Меню", "menu"),
        ],
    ];
    Screen::Photo(render::party_card(&ctx.icons, &members, tsize), caption, kb(rows))
}

async fn party_loot_menu(ctx: &Ctx, chat: i64) -> Tx {
    let v = match ctx.bridge_for(chat, "/party", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let cur = v["loot"].as_i64().unwrap_or(1);
    let mut rows = vec![];
    for id in 0..=4 {
        let lbl = format!("{}{}", if cur == id { "✅ " } else { "" }, loot_label(id));
        rows.push(vec![btn(&lbl, &format!("ploot_s:{}", id))]);
    }
    rows.push(vec![btn("◀ До паті", "party"), btn("🏠 Меню", "menu")]);
    (format!("🎲 <b>Розподіл дропу в паті</b> (зараз: <i>{}</i>):", loot_label(cur)), kb(rows))
}

async fn party_bots_menu(ctx: &Ctx, chat: i64) -> Tx {
    let v = match ctx.bridge_for(chat, "/party/bots", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let bots = v["bots"].as_array().cloned().unwrap_or_default();
    let mut rows = vec![];
    for chunk in bots.chunks(2) {
        rows.push(
            chunk
                .iter()
                .map(|b| {
                    let name = b["name"].as_str().unwrap_or("?");
                    let tag = if b["inMyParty"].as_bool() == Some(true) { "✅ " } else if b["healer"].as_bool() == Some(true) { "💚 " } else { "⚔️ " };
                    btn(&format!("{}{} ({})", tag, name, n(b, "level")), &format!("pbot:{}", name))
                })
                .collect(),
        );
    }
    rows.push(vec![btn("◀ До паті", "party"), btn("🏠 Меню", "menu")]);
    ("🤖 <b>Доступні AI-боти (±9 Lv)</b> — натисни щоб запросити:".to_string(), kb(rows))
}

async fn party_kick_menu(ctx: &Ctx, chat: i64) -> Tx {
    let v = match ctx.bridge_for(chat, "/party", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let members = v["members"].as_array().cloned().unwrap_or_default();
    let mut rows = vec![];
    for m in members {
        if m["leader"].as_bool() == Some(true) {
            continue;
        }
        let name = m["name"].as_str().unwrap_or("?");
        rows.push(vec![btn(&format!("❌ Кікнути {} (Lv.{})", name, n(&m, "level")), &format!("pk:{}", name))]);
    }
    rows.push(vec![btn("◀ До паті", "party"), btn("🏠 Меню", "menu")]);
    ("➖ <b>Кого виключити з паті?</b>".to_string(), kb(rows))
}

async fn skills(ctx: &Ctx, chat: i64, arg: &str) -> Screen {
    let (tab, page_str) = match arg.split_once(':') {
        Some((t, p)) => (t, p),
        None => ("act", arg),
    };
    let tab = match tab {
        "pas" | "buf" => tab,
        _ => "act",
    };
    let v = match ctx.bridge_for(chat, "/skills", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let mut filtered: Vec<Value> = v["skills"]
        .as_array()
        .cloned()
        .unwrap_or_default()
        .into_iter()
        .filter(|s| {
            let passive = s["passive"].as_bool() == Some(true);
            let buff = s["buff"].as_bool() == Some(true);
            match tab {
                "pas" => passive && !buff,
                "buf" => buff,
                _ => !passive,
            }
        })
        .collect();
    filtered.sort_by(|a, b| a["name"].as_str().unwrap_or("").cmp(b["name"].as_str().unwrap_or("")));

    let per_page = 16usize;
    let total = filtered.len();
    let pages = ((total + per_page - 1) / per_page).max(1);
    let page = page_str.trim().parse::<usize>().unwrap_or(0).min(pages - 1);
    let slice = &filtered[(page * per_page)..((page + 1) * per_page).min(total)];

    let mut rows = vec![vec![
        btn(if tab == "act" { "[⚔️ Активні]" } else { "⚔️ Активні" }, "skills:act:0"),
        btn(if tab == "pas" { "[🛡 Пасивні]" } else { "🛡 Пасивні" }, "skills:pas:0"),
        btn(if tab == "buf" { "[✨ Бафи]" } else { "✨ Бафи" }, "skills:buf:0"),
    ]];
    if tab == "act" && !slice.is_empty() {
        for chunk in slice.chunks(4) {
            rows.push(
                chunk
                    .iter()
                    .map(|s| {
                        let sid = n(s, "id");
                        let on = s["autoUse"].as_bool() == Some(true);
                        let nm = s["name"].as_str().unwrap_or("?");
                        let short: String = nm.chars().take(10).collect();
                        btn(&format!("{}{}", if on { "✅ " } else { "" }, short), &format!("sktog:{}:{}:{}", sid, tab, page))
                    })
                    .collect(),
            );
        }
    }
    let mut nav = vec![];
    if page > 0 {
        nav.push(btn("◀ Назад", &format!("skills:{}:{}", tab, page - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if page + 1 < pages {
        nav.push(btn("Далі ▶", &format!("skills:{}:{}", tab, page + 1)));
    }
    rows.push(nav);

    let caption = if tab == "act" {
        format!("✨ <b>Скіли</b> · стор. {}/{} ({} шт.) — натисни скіл для AutoUse:", page + 1, pages, total)
    } else {
        format!("✨ <b>Скіли</b> · стор. {}/{} ({} шт.)", page + 1, pages, total)
    };
    Screen::Photo(render::skills_card(&ctx.icons, slice, tab, page, pages, total), caption, kb(rows))
}

async fn farm_screen(ctx: &Ctx, chat: i64) -> Screen {
    let v = match ctx.bridge_for(chat, "/farm", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let mode = v["mode"].as_str().unwrap_or("auto");
    let ap_on = v["autoPlaying"].as_bool() == Some(true);
    let pk = v["pickup"].as_bool() == Some(true);
    let sr = v["shortRange"].as_bool() == Some(true);
    let nm = v["noMove"].as_bool() == Some(true);
    let pct = n(&v, "autoPotionPercent");
    let rows = vec![
        vec![
            btn(if mode == "auto" { "[Авто]" } else { "Авто" }, "fmode:auto"),
            btn(if mode == "instance" { "[Інста]" } else { "Інста" }, "fmode:instance"),
        ],
        vec![btn("🏰 Інсти", "loc"), btn("🐉 РБ інсти", "raid_inst"), btn("💎 Дроп", "drops:all")],
        vec![
            btn(if ap_on { "🟢 AutoPlay ON" } else { "🔴 AutoPlay OFF" }, "ap:active"),
            btn(if pk { "🧲 Лут ON" } else { "🧲 Лут OFF" }, "ap:pickup"),
        ],
        vec![
            btn(if sr { "🗡 Ближня" } else { "🏹 Дальня" }, "ap:shortRange"),
            btn(if nm { "🧍 Не рухатись ON" } else { "🧍 Не рухатись OFF" }, "ap:noMove"),
        ],
        vec![
            btn("🧪 Поти -10%", &format!("apot:{}", (pct - 10).max(0))),
            btn(&format!("HP {}%", pct), "ap:respectful"),
            btn("🧪 Поти +10%", &format!("apot:{}", (pct + 10).min(95))),
        ],
        vec![btn("🗺 В місто", "ftele"), btn("✨ Скіли", "skills:act:0"), btn("🏠 Меню", "menu")],
    ];
    Screen::Photo(render::farm_card(&ctx.icons, &v), "⚔️ <b>Фарм-центр</b> · керуй інстансами та AutoPlay:".into(), kb(rows))
}

/// Every town and village the server can teleport to (TelegramBridge TOWNS), in the order players know them.
pub const TOWNS: [(&str, &str); 17] = [
    ("giran", "Giran"), ("aden", "Aden"), ("goddard", "Goddard"),
    ("dion", "Dion"), ("gludio", "Gludio"), ("oren", "Oren"),
    ("heine", "Heine"), ("rune", "Rune"), ("schuttgart", "Schuttgart"),
    ("talking_island", "Talking Island Village"), ("gludin", "Gludin Village"), ("floran", "Floran Village"),
    ("hunter", "Hunters Village"), ("elf", "Elven Village"), ("darkelf", "Dark Elven Village"),
    ("orc", "Orc Village"), ("dwarf", "Dwarven Village"),
];

fn teleport_menu() -> Tx {
    let mut rows: Vec<Vec<Value>> = TOWNS[..9].chunks(3).map(|c| c.iter().map(|(k, n)| btn(n, &format!("tele:{}", k))).collect()).collect();
    rows.extend(TOWNS[9..].chunks(2).map(|c| c.iter().map(|(k, n)| btn(n, &format!("tele:{}", k))).collect()));
    rows.push(vec![btn("◀ До фарму", "farm"), btn("🏠 Меню", "menu")]);
    ("🗺 <b>Телепорти:</b> міста й села".to_string(), kb(rows))
}

async fn buffs_screen(ctx: &Ctx, chat: i64) -> Screen {
    let v = match ctx.bridge_for(chat, "/buffs", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let mut rows = vec![
        vec![btn("⚔️ Фіз пресет", "pb:preset_fighter"), btn("🔮 Маг пресет", "pb:preset_mage"), btn("💢 Берс", "pb:berserk")],
    ];
    if let Some(groups) = v["groups"].as_array() {
        let gbtns: Vec<Value> = groups
            .iter()
            .filter_map(|g| {
                let k = g["key"].as_str()?;
                Some(btn(k, &format!("pbgrp:{}", k)))
            })
            .collect();
        for ch in gbtns.chunks(3) {
            rows.push(ch.to_vec());
        }
    }
    rows.push(vec![btn("🔄 Синхронізувати", "pb:refresh"), btn("🏠 Меню", "menu")]);
    Screen::Photo(render::buffs_card(&ctx.icons, &v), "🔮 <b>Бафи та пасивні пресети</b>:".into(), kb(rows))
}

async fn pbuff_group_menu(ctx: &Ctx, chat: i64, group_key: &str) -> Tx {
    let v = match ctx.bridge_for(chat, "/buffs", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let mut rows = vec![];
    if let Some(groups) = v["groups"].as_array() {
        if let Some(grp) = groups.iter().find(|g| g["key"].as_str() == Some(group_key)) {
            if let Some(opts) = grp["options"].as_array() {
                for o in opts {
                    let act = o["active"].as_bool() == Some(true);
                    let lbl = o["label"].as_str().unwrap_or("?");
                    let id = n(o, "id");
                    rows.push(vec![btn(&format!("{}{}", if act { "✅ " } else { "" }, lbl), &format!("pbset:{}:{}", group_key, id))]);
                }
            }
        }
    }
    rows.push(vec![btn("◀ До бафів", "buffs"), btn("🏠 Меню", "menu")]);
    (format!("🔮 <b>Обери баф для групи {}:</b>", esc(group_key)), kb(rows))
}

async fn shop_screen(ctx: &Ctx, chat: i64, page: usize) -> Screen {
    let (cat, grade) = ctx.with_chat(chat, |c| (c.shop_cat.clone(), c.shop_grade.clone()));
    let v = match ctx.bridge_for(chat, &format!("/shop?cat={}&grade={}&page={}", cat, grade, page), false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let all = v["items"].as_array().cloned().unwrap_or_default();
    let pages = n(&v, "pages").max(1) as usize;
    let pg = if cat == "consume" {
        page.min(pages - 1)
    } else {
        n(&v, "page") as usize
    };
    let slice = if cat == "consume" {
        let per_page = 10usize;
        &all[(pg * per_page).min(all.len())..((pg + 1) * per_page).min(all.len())]
    } else {
        &all[..all.len().min(10)]
    };

    let mut rows = vec![vec![
        btn(if cat == "consume" { "[Витратні]" } else { "Витратні" }, "shcat:consume"),
        btn(if cat == "weapon" { "[Зброя]" } else { "Зброя" }, "shcat:weapon"),
        btn(if cat == "sets" { "[🛡 Сети]" } else { "🛡 Сети" }, "shcat:sets"),
        btn(if cat == "armor" { "[Броня]" } else { "Броня" }, "shcat:armor"),
        btn(if cat == "jewel" { "[Біжа]" } else { "Біжа" }, "shcat:jewel"),
    ]];
    if cat != "consume" {
        rows.push(
            ["NG", "D", "C", "B", "A", "S"]
                .iter()
                .map(|g| {
                    let lbl = if grade == *g { format!("[{}]", g) } else { (*g).to_string() };
                    btn(&lbl, &format!("shgrd:{}", g))
                })
                .collect(),
        );
    }
    for ch in slice.chunks(2) {
        rows.push(
            ch.iter()
                .map(|it| {
                    let nm = it["name"].as_str().unwrap_or("?");
                    let short: String = nm.chars().take(14).collect();
                    let eq = if it["equipable"].as_bool() == Some(true) { 1 } else { 0 };
                    if cat == "sets" {
                        let lbl = format!("🛡 {}", short);
                        btn(&lbl, &format!("buyset:{}:1", n(it, "itemId")))
                    } else {
                        let lbl = if eq == 1 { format!("⚔️ {}", short) } else { format!("🛒 {} x{}", short, n(it, "packCount")) };
                        btn(&lbl, &format!("buy:{}:{}:{}", n(it, "itemId"), n(it, "packCount"), eq))
                    }
                })
                .collect(),
        );
    }
    rows.push(vec![btn("⚒️ Покращити зброю", "upgrade"), btn("🪙 Adena → GB", "bank:deposit"), btn("💰 GB → Adena", "bank:withdraw")]);
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("shop:{}", pg - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("shop:{}", pg + 1)));
    }
    rows.push(nav);
    let cap = if cat == "consume" {
        format!("🛒 <b>Магазин витратних</b> · стор. {}/{}", pg + 1, pages)
    } else {
        format!("🛒 <b>Магазин ({}) [{}]</b> · стор. {}/{} — натисни щоб купити і одягнути:", cat, grade, pg + 1, pages)
    };
    Screen::Photo(render::shop_card(&ctx.icons, &v, pg), cap, kb(rows))
}

async fn market_screen(ctx: &Ctx, chat: i64, page: i64, mine: bool) -> Screen {
    let uid = ctx.chat_user(chat);
    let path = format!("/market?page={}&mine={}", page, if mine { 1 } else { 0 });
    let v = match ctx.bridge_account(uid, &path, false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let pg = n(&v, "page");
    let pages = n(&v, "pages").max(1);
    let items = v["items"].as_array().cloned().unwrap_or_default();

    let mut rows = vec![vec![
        btn(if !mine { "[🏛 Всі лоти]" } else { "🏛 Всі лоти" }, "mkt:0"),
        btn(if mine { "[📦 Мої лоти]" } else { "📦 Мої лоти" }, "mkt_m:0"),
        btn("⛺ Лавки в місті", "stores:0"),
    ]];
    for ch in items.chunks(2) {
        rows.push(
            ch.iter()
                .map(|it| {
                    let short: String = it["name"].as_str().unwrap_or("?").chars().take(14).collect();
                    let lid = n(it, "id");
                    if mine {
                        btn(&format!("❌ Зняти {}", short), &format!("mkt_del:{}", lid))
                    } else {
                        btn(&format!("💰 {} ({})", short, n(it, "price")), &format!("mkt_buy:{}", lid))
                    }
                })
                .collect(),
        );
    }
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("{}:{}", if mine { "mkt_m" } else { "mkt" }, pg - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("{}:{}", if mine { "mkt_m" } else { "mkt" }, pg + 1)));
    }
    rows.push(nav);

    let title = if mine { "МОЇ ЛОТИ НА АУКЦІОНІ" } else { "АУКЦІОН ГРАВЦІВ" };
    let cap = if mine {
        "📦 <b>Твої виставлені лоти</b> (виставляти речі можна з 🎒 Сумки):"
    } else {
        "🏛 <b>Аукціон гравців</b> — натисни лот щоб купити (або вистав свій з 🎒 Сумки):"
    };
    Screen::Photo(render::market_card(&ctx.icons, &v, title, mine), cap.into(), kb(rows))
}

async fn stores_screen(ctx: &Ctx, page: i64) -> Screen {
    let v = match ctx.bridge_raw(&format!("/stores?page={}", page), false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let pg = n(&v, "page");
    let pages = n(&v, "pages").max(1);
    let items = v["items"].as_array().cloned().unwrap_or_default();

    let mut rows = vec![vec![btn("🏛 Аукціон", "mkt:0"), btn("🔄 Оновити", &format!("stores:{}", pg))]];
    for ch in items.chunks(2) {
        rows.push(
            ch.iter()
                .map(|it| {
                    let short: String = it["name"].as_str().unwrap_or("?").chars().take(12).collect();
                    let seller = it["seller"].as_str().unwrap_or("?");
                    btn(&format!("🛒 {} ({})", short, n(it, "price")), &format!("st_b:{}:{}", seller, n(it, "id")))
                })
                .collect(),
        );
    }
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("stores:{}", pg - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("stores:{}", pg + 1)));
    }
    rows.push(nav);
    Screen::Photo(
        render::market_card(&ctx.icons, &v, "ЖИВІ ЛАВКИ В МІСТІ", false),
        "⛺ <b>Приватні лавки на ринку</b> — натисни товар щоб купити:".into(),
        kb(rows),
    )
}

async fn trade_pick_menu(ctx: &Ctx, chat: i64, obj_id: i64) -> Tx {
    let uid = ctx.chat_user(chat);
    let cur = ctx.chat_char(chat).unwrap_or_default();
    let mut rows = vec![];
    if let Ok(v) = ctx.bridge_account(uid, "/account/roster", false).await {
        if let Some(chars) = v["chars"].as_array() {
            for c in chars {
                let nm = c["name"].as_str().unwrap_or("");
                if !nm.is_empty() && !nm.eq_ignore_ascii_case(&cur) {
                    rows.push(vec![btn(&format!("👤 Своєму герою: {}", nm), &format!("tr_do:{}:{}", obj_id, nm))]);
                }
            }
        }
    }
    rows.push(vec![btn("✍️ Ввести нік іншого гравця", &format!("tr_ask:{}", obj_id))]);
    rows.push(vec![btn("◀ Назад", &format!("it:{}:i0", obj_id)), btn("🏠 Меню", "menu")]);
    ("🎁 <b>Кому передати предмет?</b>".to_string(), kb(rows))
}

async fn warehouse_screen(ctx: &Ctx, chat: i64, page: i64) -> Screen {
    let v = match ctx.bridge_for(chat, &format!("/warehouse?page={}", page), false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let pg = n(&v, "page");
    let pages = n(&v, "pages");
    let total = n(&v, "total");
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let first = (pg as usize) * 40 + 1;

    let mut rows: Vec<Vec<Value>> = vec![];
    for (chunk_no, chunk) in items.chunks(render::COLS as usize).enumerate() {
        rows.push(
            chunk
                .iter()
                .enumerate()
                .map(|(i, it)| btn(&(first + chunk_no * render::COLS as usize + i).to_string(), &format!("wh_wd:{}:{}", n(it, "objId"), pg)))
                .collect(),
        );
    }
    rows.push(vec![btn("📥 Скласти всі реси в ВХ", "wh_mats")]);
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("wh:{}", pg - 1)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("wh:{}", pg + 1)));
    }
    rows.push(nav);
    let caption = format!("🏦 <b>Склад (Warehouse)</b> · {}/{} ({} предм.) — натисни номер щоб забрати:", pg + 1, pages, total);
    Screen::Photo(render::grid(&ctx.icons, &items, first, pg, pages, total, n(&v, "adena"), "СКЛАД"), caption, kb(rows))
}

async fn enchant_screen(ctx: &Ctx, chat: i64, item_obj_id: Option<i64>) -> Screen {
    let v = match ctx.bridge_for(chat, "/enchant", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let scrolls = v["scrolls"].as_array().cloned().unwrap_or_default();
    let sel_id = item_obj_id.or_else(|| ctx.with_chat(chat, |c| c.enc_item_obj_id));
    let selected = sel_id.and_then(|id| items.iter().find(|it| n(it, "objId") == id));

    let mut rows = vec![];
    if let Some(sel) = selected {
        let sel_grade = sel["grade"].as_str().unwrap_or("NONE");
        let iid = n(sel, "objId");
        for sc in scrolls.iter().filter(|s| s["grade"].as_str() == Some(sel_grade)) {
            rows.push(vec![btn(
                &format!("📜 {} ({} шт.)", sc["name"].as_str().unwrap_or("Scroll"), n(sc, "count")),
                &format!("do_enc:{}:{}", iid, n(sc, "objId")),
            )]);
        }
        if rows.is_empty() {
            rows.push(vec![btn("❌ Немає скролів цього грейду", "enc")]);
        }
        rows.push(vec![btn("◀ Інший предмет", "enc_clr"), btn("🏠 Меню", "menu")]);
    } else {
        for ch in items.iter().take(8).collect::<Vec<_>>().chunks(2) {
            rows.push(
                ch.iter()
                    .map(|it| {
                        let nm: String = it["name"].as_str().unwrap_or("?").chars().take(16).collect();
                        btn(&format!("{} +{}", nm, n(it, "enchant")), &format!("enc_i:{}", n(it, "objId")))
                    })
                    .collect(),
            );
        }
        rows.push(vec![btn("🏠 Меню", "menu")]);
    }
    Screen::Photo(render::enchant_card(&ctx.icons, &v, selected), "🔥 <b>Майстерня заточки</b>:".into(), kb(rows))
}

async fn upgrade_screen(ctx: &Ctx, chat: i64, obj_id: Option<i64>) -> Screen {
    let v = match ctx.bridge_for(chat, "/upgrade", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let weapons = v["weapons"].as_array().cloned().unwrap_or_default();
    let sel = obj_id
        .and_then(|id| weapons.iter().find(|w| n(w, "objId") == id))
        .or_else(|| weapons.first());
    let mut rows = vec![];
    if let Some(cur) = sel {
        let oid = n(cur, "objId");
        if cur["next"].is_object() {
            let cost = n(cur, "cost");
            let nx_name = cur["next"]["name"].as_str().unwrap_or("?");
            rows.push(vec![btn(&format!("⚒️ Покращити -> {} ({} Ad)", nx_name, cost), &format!("upgdo:{}", oid))]);
        }
    }
    for ch in weapons.iter().take(6).collect::<Vec<_>>().chunks(2) {
        rows.push(
            ch.iter()
                .map(|w| {
                    let nm: String = w["name"].as_str().unwrap_or("?").chars().take(14).collect();
                    btn(&format!("⚔️ {} [{}]", nm, w["grade"].as_str().unwrap_or("?")), &format!("upgsel:{}", n(w, "objId")))
                })
                .collect(),
        );
    }
    rows.push(vec![btn("🛒 Магазин", "shop:0"), btn("🔥 Точка", "enc"), btn("🏠 Меню", "menu")]);
    Screen::Photo(
        render::upgrade_card(&ctx.icons, &v, sel.map(|s| n(s, "objId"))),
        "⚒️ <b>Кузня покращення зброї</b> (NG → D → C):".into(),
        kb(rows),
    )
}

async fn class_change_menu(ctx: &Ctx, chat: i64) -> Tx {
    let v = match ctx.bridge_for(chat, "/classchange", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let opts = v["options"].as_array().cloned().unwrap_or_default();
    if opts.is_empty() {
        return (
            format!(
                "🎓 Поточний клас: <b>{}</b> (Lv.{}).\nЗміна професії відкривається на <b>20</b>, <b>40</b> та <b>76</b> рівні!",
                esc(v["currentClass"].as_str().unwrap_or("?")),
                n(&v, "level")
            ),
            back_kb(),
        );
    }
    let mut rows: Vec<Vec<Value>> = opts
        .iter()
        .map(|o| vec![btn(&format!("🎓 Обрати: {}", o["name"].as_str().unwrap_or("?")), &format!("do_cc:{}", n(o, "id")))])
        .collect();
    rows.push(vec![btn("🏠 Меню", "menu")]);
    (format!("🎓 <b>Обери нову професію</b> (Lv.{}):", n(&v, "level")), kb(rows))
}

/// Thousands separated by thin spaces: 12345 -> "12 345".
fn grp(v: i64) -> String {
    let s = v.abs().to_string();
    let mut out = String::new();
    for (i, c) in s.chars().enumerate() {
        if i > 0 && (s.len() - i) % 3 == 0 {
            out.push(' ');
        }
        out.push(c);
    }
    if v < 0 { format!("-{}", out) } else { out }
}

/// "⚔️ Бойовий рейтинг: <b>12 345</b> · 🏆 #3" for the status caption.
pub fn rating_line(v: &Value) -> String {
    let br = n(v, "combatRating");
    if br <= 0 {
        return String::new();
    }
    let rank = n(v, "ratingRank");
    let parts = &v["ratingParts"];
    let mut s = format!("⚔️ Бойовий рейтинг: <b>{}</b>", grp(br));
    if rank > 0 {
        s.push_str(&format!(" · 🏆 #{}", rank));
    }
    if parts.is_object() {
        s.push_str(&format!(
            "\n<i>рівень {} · спорядження {} · стати {}{}</i>",
            grp(n(parts, "level")),
            grp(n(parts, "gear")),
            grp(n(parts, "stats")),
            if n(parts, "subs") > 0 { format!(" · сабкласи {}", grp(n(parts, "subs"))) } else { String::new() }
        ));
    }
    s
}

const TOP_PAGE: usize = 20;

async fn top_screen(ctx: &Ctx, chat: i64, page: usize) -> Tx {
    let uid = ctx.chat_user(chat);
    let v = match ctx.bridge_account(uid, "/top?limit=100", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let top = v["top"].as_array().cloned().unwrap_or_default();
    let pages = top.len().div_ceil(TOP_PAGE).max(1);
    let page = page.min(pages - 1);
    let mut text = format!("🏆 <b>Рейтинг гравців · Топ-100</b> (сторінка {}/{})\n<i>за бойовим рейтингом (БР)</i>\n\n", page + 1, pages);
    if top.is_empty() {
        text.push_str("Поки що порожньо.");
    }
    for r in top.iter().skip(page * TOP_PAGE).take(TOP_PAGE) {
        let rank = n(r, "rank");
        let medal = match rank {
            1 => "🥇".to_string(),
            2 => "🥈".to_string(),
            3 => "🥉".to_string(),
            _ => format!("{}.", rank),
        };
        let mine = r["mine"].as_bool() == Some(true);
        let name = esc(r["name"].as_str().unwrap_or("?"));
        let line = format!(
            "{} {} · Lv.{} {} — <b>{}</b>{}{}",
            medal,
            if mine { format!("<u>{}</u>", name) } else { name },
            n(r, "level"),
            esc(r["class"].as_str().unwrap_or("")),
            grp(n(r, "rating")),
            if r["online"].as_bool() == Some(true) { " 🟢" } else { "" },
            if r["estimated"].as_bool() == Some(true) { " <i>≈</i>" } else { "" }
        );
        text.push_str(&line);
        text.push('\n');
    }
    let mine = v["mine"].as_array().cloned().unwrap_or_default();
    if !mine.is_empty() {
        text.push_str("\n👤 <b>Твої герої:</b>\n");
        for r in mine.iter().take(6) {
            text.push_str(&format!("#{} {} — <b>{}</b>\n", n(r, "rank"), esc(r["name"].as_str().unwrap_or("?")), grp(n(r, "rating"))));
        }
    }
    text.push_str("\n<i>🟢 онлайн · ≈ оцінка за рівнем і спорядженням (персонаж ще не заходив)</i>");
    let mut nav = vec![];
    if page > 0 {
        nav.push(btn("◀", &format!("top:{}", page - 1)));
    }
    nav.push(btn("🔄", &format!("top:{}", page)));
    if page + 1 < pages {
        nav.push(btn("▶", &format!("top:{}", page + 1)));
    }
    (text, kb(vec![nav, vec![btn("📊 Статус", "status"), btn("🏠 Меню", "menu")]]))
}

async fn subclass_screen(ctx: &Ctx, chat: i64, picking: bool) -> Tx {
    let v = match ctx.bridge_for(chat, "/subclass", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let subs = v["subs"].as_array().cloned().unwrap_or_default();
    let avail = v["available"].as_array().cloned().unwrap_or_default();
    let active_idx = n(&v, "activeIndex");
    let can_add = v["canAdd"].as_bool() == Some(true);
    let mut text = format!(
        "🧬 <b>Сабкласи · {}</b>\nБез квестів · з {} рівня · максимум {}\n\n{} Основний: <b>{}</b> · Lv.{}\n",
        esc(v["name"].as_str().unwrap_or("?")),
        n(&v, "minLevel"),
        n(&v, "max"),
        if active_idx == 0 { "▶️" } else { "▫️" },
        esc(v["baseClass"].as_str().unwrap_or("?")),
        n(&v, "baseLevel")
    );
    for s in &subs {
        text.push_str(&format!(
            "{} Сабклас {}: <b>{}</b> · Lv.{}\n",
            if s["active"].as_bool() == Some(true) { "▶️" } else { "▫️" },
            n(s, "index"),
            esc(s["name"].as_str().unwrap_or("?")),
            n(s, "level")
        ));
    }
    let mut rows: Vec<Vec<Value>> = vec![];
    if picking {
        if !can_add || avail.is_empty() {
            text.push_str(&format!("\n⚠️ {}", esc(v["reason"].as_str().filter(|r| !r.is_empty()).unwrap_or("Немає доступних класів"))));
        } else {
            text.push_str("\n➕ <b>Обери клас для нового сабкласу</b> (почнеш з 40 рівня, персонаж повернеться в місто):");
            for pair in avail.chunks(2) {
                rows.push(pair.iter().map(|o| btn(o["name"].as_str().unwrap_or("?"), &format!("suba:{}", n(o, "id")))).collect());
            }
        }
        rows.push(vec![btn("◀ Назад", "sub"), btn("🏠 Меню", "menu")]);
        return (text, kb(rows));
    }
    if active_idx != 0 {
        rows.push(vec![btn(&format!("🔁 На основний: {}", v["baseClass"].as_str().unwrap_or("?")), "subs:0")]);
    }
    for s in &subs {
        if s["active"].as_bool() != Some(true) {
            rows.push(vec![btn(&format!("🔁 На {}", s["name"].as_str().unwrap_or("?")), &format!("subs:{}", n(s, "index")))]);
        }
    }
    if can_add {
        rows.push(vec![btn("➕ Додати сабклас", "sub:add")]);
    } else if let Some(r) = v["reason"].as_str().filter(|r| !r.is_empty()) {
        text.push_str(&format!("\nℹ️ {}", esc(r)));
    }
    text.push_str("\n<i>Зміна класу зупиняє фарм і повертає героя в місто — далі фарм підбере інсту під рівень класу.</i>");
    rows.push(vec![btn("📊 Статус", "status"), btn("🏠 Меню", "menu")]);
    (text, kb(rows))
}

async fn subclass_action(ctx: &Ctx, chat: i64, path: &str) -> Tx {
    match ctx.bridge_for(chat, path, true).await {
        Ok(v) => {
            let (mut text, markup) = subclass_screen(ctx, chat, false).await;
            text = format!("✅ {}\n\n{}", esc(v["message"].as_str().unwrap_or("готово")), text);
            (text, markup)
        }
        Err(e) => (format!("❌ Не вдалося: {}", esc(&e)), kb(vec![vec![btn("🧬 Сабклас", "sub"), btn("🏠 Меню", "menu")]])),
    }
}

async fn drops_screen(ctx: &Ctx, chat: i64, filter: &str) -> Tx {
    let flt = match filter {
        "spoil" | "rare" | "drop" => filter,
        _ => "all",
    };
    let v = match ctx.bridge_for(chat, &format!("/drops?filter={}&scope=party&limit=15", flt), false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let st = &v["stats"];
    let mut txt = format!(
        "💎 <b>Живий дроп і спойл</b> (паті + боти)\nВсього: <b>{}</b> · ✨ Спойл: <b>{}</b> · 📦 Дроп: <b>{}</b> · 🪙 {} Adena\n",
        n(st, "total"),
        n(st, "spoil"),
        n(st, "drop"),
        n(st, "adena")
    );
    let items = v["items"].as_array().cloned().unwrap_or_default();
    if items.is_empty() {
        txt.push_str("\n<i>Поки що дропу немає — персонаж ще фармить.</i>");
    } else {
        txt.push('\n');
        for it in items {
            let kind = it["kind"].as_str().unwrap_or("drop");
            let tag = match kind {
                "spoil" => "✨",
                "adena" => "🪙",
                "shots" => "⚡",
                _ => "📦",
            };
            let who = it["who"].as_str().unwrap_or("?");
            let who_ico = if it["self"].as_bool() == Some(true) {
                "⭐"
            } else if it["bot"].as_bool() == Some(true) {
                "🤖"
            } else {
                "👤"
            };
            let mob = it["mob"].as_str().unwrap_or("");
            let mob_str = if mob.is_empty() { String::new() } else { format!(" · з {}", esc(mob)) };
            txt.push_str(&format!(
                "{} <b>{}</b> x{} → {} {}{} <i>({}с)</i>\n",
                tag,
                esc(it["name"].as_str().unwrap_or("?")),
                n(&it, "count"),
                who_ico,
                esc(who),
                mob_str,
                n(&it, "agoSec")
            ));
        }
    }
    let rows = vec![
        vec![
            btn(if flt == "all" { "[Все]" } else { "Все" }, "drops:all"),
            btn(if flt == "spoil" { "[✨ Спойл]" } else { "✨ Спойл" }, "drops:spoil"),
            btn(if flt == "rare" { "[⭐ Цінне]" } else { "⭐ Цінне" }, "drops:rare"),
        ],
        vec![
            btn("🔄 Оновити", &format!("drops:{}", flt)),
            btn("🗑 Очистити", "drops_clr"),
            btn("◀ До фарму", "farm"),
            btn("🏠 Меню", "menu"),
        ],
    ];
    (txt, kb(rows))
}

async fn raid_inst_menu(ctx: &Ctx, chat: i64) -> Tx {
    let v = match ctx.bridge_for(chat, "/raid", false).await {
        Ok(v) => v,
        Err(e) => return (format!("❌ {}", esc(&e)), back_kb()),
    };
    let lvl = n(&v, "level").max(1);
    let mut rows = vec![];
    let mut header = format!("🐉 <b>РБ інсти для Lv.{}</b> (5 хв кулдаун):\n", lvl);

    if let Some(a) = v.get("active").filter(|x| x.is_object()) {
        let name = a["name"].as_str().unwrap_or("Boss");
        let hp = n(a, "hp");
        let left = n(a, "leftSec");
        let killed = a["killed"].as_bool() == Some(true);
        header.push_str(&format!(
            "\n⚔️ Активний рейд: <b>{}</b> (Lv.{}) · {} · ⏳ {}с\n",
            esc(name),
            n(a, "level"),
            if killed { "🏆 Перемога" } else { "❤️ HP " }
                .to_string()
                + &if killed { String::new() } else { format!("{}%", hp) },
            left
        ));
        let mut r = vec![];
        if a["here"].as_bool() != Some(true) {
            r.push(btn("↩️ Повернутися", "r_act:rejoin"));
        }
        r.push(btn("🚪 Закрити рейд", "r_act:close"));
        rows.push(r);
    }

    let bosses = v["bosses"].as_array().cloned().unwrap_or_default();
    let near: Vec<&Value> = bosses
        .iter()
        .filter(|b| {
            let bl = n(b, "level");
            bl >= lvl - 10 && bl <= lvl + 6
        })
        .take(10)
        .collect();
    let shown: Vec<&Value> = if near.is_empty() { bosses.iter().take(8).collect() } else { near };

    for ch in shown.chunks(2) {
        rows.push(
            ch.iter()
                .map(|b| {
                    let id = n(b, "id");
                    let bl = n(b, "level");
                    let cd = n(b, "cdSec");
                    let short: String = b["name"].as_str().unwrap_or("Boss").chars().take(13).collect();
                    if cd > 0 {
                        btn(&format!("⏳ {} ({}с)", short, cd), "raid_inst")
                    } else {
                        btn(&format!("🐉 Lv.{} {}", bl, short), &format!("r_go:{}", id))
                    }
                })
                .collect(),
        );
    }
    rows.push(vec![btn("◀ До фарму", "farm"), btn("🏠 Меню", "menu")]);
    (header, kb(rows))
}

async fn raidboss_screen(ctx: &Ctx, page: i64, filter_code: &str) -> Screen {
    let filter = match filter_code {
        "l" => "alive",
        "d" => "dead",
        _ => "all",
    };
    let v = match ctx.bridge_raw(&format!("/raidbosses?page={}&filter={}", page, filter), false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let pg = n(&v, "page");
    let pages = n(&v, "pages");
    let mut rows = vec![vec![
        btn(if filter == "all" { "[Всі]" } else { "Всі" }, "rb:0:a"),
        btn(if filter == "alive" { "[Живі]" } else { "Живі" }, "rb:0:l"),
        btn(if filter == "dead" { "[Мертві]" } else { "Мертві" }, "rb:0:d"),
    ]];
    let mut nav = vec![];
    if pg > 0 {
        nav.push(btn("◀ Назад", &format!("rb:{}:{}", pg - 1, filter_code)));
    }
    nav.push(btn("🏠 Меню", "menu"));
    if pg + 1 < pages {
        nav.push(btn("Далі ▶", &format!("rb:{}:{}", pg + 1, filter_code)));
    }
    rows.push(nav);
    Screen::Photo(render::raidboss_card(&v, filter), format!("🐉 <b>Рейд Боси</b> · стор. {}/{}", pg + 1, pages), kb(rows))
}

async fn admin_screen(ctx: &Ctx, chat: i64) -> Screen {
    let uid = ctx.chat_user(chat);
    if !ctx.is_admin(uid) {
        return err_screen("Доступ лише для адміністраторів");
    }
    let v = match ctx.bridge_account(uid, "/admin", false).await {
        Ok(v) => v,
        Err(e) => return err_screen(&e),
    };
    let markup = kb(vec![
        vec![btn("📢 Анонс у гру", "ann"), btn("💬 Написати в чат", "chat_prompt")],
        vec![btn("🔄 Оновити", "admin"), btn("🏠 Меню", "menu")],
    ]);
    Screen::Photo(render::admin_card(&v), "🖥 <b>Адмін-дашборд сервера</b>".into(), markup)
}

fn alerts_menu(ctx: &Ctx, chat: i64) -> Tx {
    let p = ctx.with_chat(chat, |c| c.alerts.clone());
    let mk = |on: bool, name: &str, key: &str| btn(&format!("{} {}", if on { "✅" } else { "❌" }, name), &format!("al:{}", key));
    let master = if p.any_enabled() {
        btn("🔕 Вимкнути ВСІ алерти", "al:off")
    } else {
        btn("🔔 Увімкнути базові", "al:basic")
    };
    let markup = kb(vec![
        vec![master],
        vec![mk(p.level_up, "Level Up", "lvl"), mk(p.death, "Смерть / Паті", "dth")],
        vec![mk(p.rare_drop, "Топ дроп", "drp"), mk(p.champion, "Чемпіони", "chm")],
        vec![mk(p.low_res, "Соски / Сумка", "res"), mk(p.rb_spawn, "Респ РБ", "rbs")],
        vec![mk(p.chat, "Чат (PM/Clan)", "cht"), mk(p.digest, "Дайджест", "dig")],
        vec![btn("🏠 Меню", "menu")],
    ]);
    (
        "🔔 <b>Налаштування сповіщень</b>\n<i>Усі події збираються в ОДНЕ компактне повідомлення без спаму (Lv.UP лише на ювілейних рівнях/профі).</i>".to_string(),
        markup,
    )
}

async fn action(ctx: &Ctx, chat: i64, path: &str) -> Tx {
    match ctx.bridge_for(chat, path, true).await {
        Ok(v) => (
            format!("✅ Готово: {}", esc(v["message"].as_str().unwrap_or("виконано"))),
            kb(vec![vec![btn("🎒 Сумка", "inv:0"), btn("📊 Статус", "status")], vec![btn("🏠 Меню", "menu")]]),
        ),
        Err(e) => (format!("❌ Не вдалося: {}", esc(&e)), back_kb()),
    }
}

pub async fn route(ctx: &Arc<Ctx>, chat: i64, cmd: &str, arg: &str, msg_ctx: Option<(i64, bool)>) -> Option<Screen> {
    let uid = ctx.chat_user(chat);
    match cmd {
        "start" => Some(match ctx.webapp_url {
            Some(ref url) => welcome_app_screen(url),
            None => start_or_register(ctx, chat).await,
        }),
        "roster" | "chars" => Some(roster_screen(ctx, chat).await),
        "pick" | "char" => {
            ctx.with_chat(chat, |c| {
                c.selected_char = Some(arg.to_string());
                c.enc_item_obj_id = None;
            });
            Some(menu(ctx, chat).await)
        }
        "newchar" => Some(create_class_screen(ctx)),
        "nc" => {
            let cid = arg.trim().parse::<i64>().unwrap_or(0);
            Some(Screen::Photo(
                render::create_class_card(&ctx.icons),
                "✨ <b>Крок 2/3: Обери стать персонажа</b>:".into(),
                kb(vec![
                    vec![btn("♂ Чоловік", &format!("ncg:{}:0", cid)), btn("♀ Жінка", &format!("ncg:{}:1", cid))],
                    vec![btn("◀ Назад", "newchar")],
                ]),
            ))
        }
        "ncg" => {
            let (cid_s, fem_s) = arg.split_once(':').unwrap_or(("0", "0"));
            let class_id = cid_s.parse::<i64>().unwrap_or(0);
            let female = fem_s == "1";
            ctx.with_chat(chat, |c| c.awaiting = Some(PendingInput::CreateCharName { class_id, female }));
            Some(Screen::Text(
                "✍️ <b>Крок 3/3: Введи ім'я персонажа</b> (3–16 латинських літер або цифр, напр. <code>BladeHero</code>):".into(),
                kb(vec![vec![btn("Скасувати", "roster")]]),
            ))
        }
        "delchar" => {
            let cur = ctx.chat_char(chat).unwrap_or_default();
            Some(Screen::Text(
                format!("🗑 Видалити персонажа <b>{}</b> назавжди?", esc(&cur)),
                kb(vec![vec![btn("🗑 Так, видалити", "do_delchar"), btn("Скасувати", "roster")]]),
            ))
        }
        "do_delchar" => {
            let sc: Screen = action(ctx, chat, "/account/delete").await.into();
            ctx.with_chat(chat, |c| c.selected_char = None);
            Some(sc)
        }
        "loc" | "location" => Some(location_picker_screen(ctx, chat).await),
        "gof" => {
            let parts: Vec<&str> = arg.split(':').collect();
            let q = if parts.first() == Some(&"inst") {
                format!("/farm/start_at?kind=instance&room={}&diff={}", parts.get(1).unwrap_or(&"5"), parts.get(2).unwrap_or(&"normal"))
            } else {
                format!("/farm/start_at?kind=spot&tier={}", parts.get(1).unwrap_or(&"0"))
            };
            match ctx.bridge_for(chat, &q, true).await {
                Ok(v) => {
                    let msg = v["message"].as_str().unwrap_or("Персонаж пішов качатися!");
                    Some(Screen::Text(
                        format!("🚀 <b>{}</b>", esc(msg)),
                        kb(vec![vec![btn("📊 Статус", "status"), btn("📡 Радар", "radar")], vec![btn("🏠 Меню героя", "menu")]]),
                    ))
                }
                Err(e) => Some(err_screen(&e)),
            }
        }
        "menu" => Some(menu(ctx, chat).await),
        "status" => Some(status_screen(ctx, chat, false).await),
        "radar" => Some(radar_screen(ctx, chat, false).await),
        "ana" | "analytics" => Some(analytics_screen(ctx, chat, arg).await),
        "ana_rst" => {
            let _ = ctx.bridge_for(chat, "/farm/config?resetStats=1", true).await;
            Some(analytics_screen(ctx, chat, "1h").await)
        }
        "inv" | "inventory" => Some(inventory(ctx, chat, arg.trim().parse().unwrap_or(0)).await),
        "icat" => {
            ctx.with_chat(chat, |c| c.inv_cat = arg.to_string());
            Some(inventory(ctx, chat, 0).await)
        }
        "isort" => {
            ctx.with_chat(chat, |c| {
                c.inv_sort = match c.inv_sort.as_str() {
                    "name" => "count".into(),
                    "count" => "grade".into(),
                    _ => "name".into(),
                };
            });
            Some(inventory(ctx, chat, 0).await)
        }
        "iclear" => {
            ctx.with_chat(chat, |c| c.inv_query.clear());
            Some(inventory(ctx, chat, 0).await)
        }
        "isearch" => {
            ctx.with_chat(chat, |c| c.awaiting = Some(PendingInput::SearchInv));
            Some(Screen::Text("🔍 Надішли назву предмета одним повідомленням:".into(), back_kb()))
        }
        "doll" => Some(paperdoll(ctx, chat).await),
        "equip" | "equipment" => Some(equipment(ctx, chat).await),
        "it" => {
            let (id, back) = arg.split_once(':').unwrap_or((arg, "i0"));
            match parse_id(id) {
                Some(id) => Some(item_card(ctx, chat, id, back).await),
                None => Some(err_screen("невірний ID предмета")),
            }
        }
        "party" => Some(party_screen(ctx, chat, false).await),
        "pbots" => Some(party_bots_menu(ctx, chat).await.into()),
        "pkick" => Some(party_kick_menu(ctx, chat).await.into()),
        "padd" => {
            let act = if arg == "h" { "recruit_healer" } else { "recruit_dps" };
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action={}", act), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "pbot" => {
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=recruit_dps&target={}", url_encode(arg)), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "pk" => {
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=kick&target={}", url_encode(arg)), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "pauto" => {
            let on = if arg == "1" { 1 } else { 0 };
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=auto&on={}", on), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "pown" => {
            let on = if arg == "1" { 1 } else { 0 };
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=own_first&on={}", on), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "preb" => {
            let _ = ctx.bridge_for(chat, "/party/manage?action=rebuild", true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "ppull" => {
            let _ = ctx.bridge_for(chat, "/party/manage?action=pull", true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "psize" => {
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=size&size={}", arg.trim()), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "ploot" => Some(party_loot_menu(ctx, chat).await.into()),
        "ploot_s" => {
            let _ = ctx.bridge_for(chat, &format!("/party/manage?action=loot&loot={}", arg.trim()), true).await;
            Some(party_screen(ctx, chat, false).await)
        }
        "skills" => Some(skills(ctx, chat, arg).await),
        "sktog" => {
            let parts: Vec<&str> = arg.split(':').collect();
            if parts.len() == 3 {
                let _ = ctx.bridge_for(chat, &format!("/autoplay?skillId={}", parts[0]), true).await;
                Some(skills(ctx, chat, &format!("{}:{}", parts[1], parts[2])).await)
            } else {
                Some(skills(ctx, chat, "act:0").await)
            }
        }
        "farm" => Some(farm_screen(ctx, chat).await),
        "fmode" => {
            let _ = ctx.bridge_for(chat, &format!("/farm/config?mode={}", arg), true).await;
            Some(farm_screen(ctx, chat).await)
        }
        "ftele" => Some(teleport_menu().into()),
        "tele" => {
            // the open world has no monsters: pause the farm, or the keeper takes the hero straight back to an instance
            let _ = ctx.bridge_for(chat, "/pause", true).await;
            Some(action(ctx, chat, &format!("/teleport?dest={}", url_encode(arg))).await.into())
        }
        "ap" => {
            let _ = ctx.bridge_for(chat, &format!("/autoplay?toggle={}", arg), true).await;
            Some(farm_screen(ctx, chat).await)
        }
        "apot" => {
            let _ = ctx.bridge_for(chat, &format!("/autoplay?potionPct={}", arg), true).await;
            Some(farm_screen(ctx, chat).await)
        }
        "buffs" => Some(buffs_screen(ctx, chat).await),
        "pb" => {
            let _ = ctx.bridge_for(chat, &format!("/pbuff?action={}", arg), true).await;
            Some(buffs_screen(ctx, chat).await)
        }
        "pbgrp" => Some(pbuff_group_menu(ctx, chat, arg).await.into()),
        "pbset" => {
            let (g, sid) = arg.split_once(':').unwrap_or(("", "0"));
            let _ = ctx.bridge_for(chat, &format!("/pbuff?action=set&group={}&skillId={}", g, sid), true).await;
            Some(buffs_screen(ctx, chat).await)
        }
        "shop" => Some(shop_screen(ctx, chat, arg.trim().parse().unwrap_or(0)).await),
        "shcat" => {
            ctx.with_chat(chat, |c| c.shop_cat = arg.to_string());
            Some(shop_screen(ctx, chat, 0).await)
        }
        "shgrd" => {
            ctx.with_chat(chat, |c| c.shop_grade = arg.to_string());
            Some(shop_screen(ctx, chat, 0).await)
        }
        "buy" => {
            let parts: Vec<&str> = arg.split(':').collect();
            let iid = parts.first().unwrap_or(&"0");
            let cnt = parts.get(1).unwrap_or(&"1");
            let eq = parts.get(2).unwrap_or(&"0");
            Some(action(ctx, chat, &format!("/shop/buy?itemId={}&count={}&equip={}", iid, cnt, eq)).await.into())
        }
        "buyset" => {
            let parts: Vec<&str> = arg.split(':').collect();
            let cid = parts.first().unwrap_or(&"0");
            let eq = parts.get(1).unwrap_or(&"1");
            Some(action(ctx, chat, &format!("/shop/buy_set?chestId={}&equip={}", cid, eq)).await.into())
        }
        "upgrade" => Some(upgrade_screen(ctx, chat, None).await),
        "upgsel" => Some(upgrade_screen(ctx, chat, parse_id(arg)).await),
        "upgdo" => Some(action(ctx, chat, &format!("/upgrade?objId={}", arg)).await.into()),
        "bank" => Some(action(ctx, chat, &format!("/bank?action={}", arg)).await.into()),
        "mkt" | "market" => Some(market_screen(ctx, chat, arg.trim().parse().unwrap_or(0), false).await),
        "mkt_m" => Some(market_screen(ctx, chat, arg.trim().parse().unwrap_or(0), true).await),
        "mkt_l" => {
            let oid = parse_id(arg).unwrap_or(0);
            ctx.with_chat(chat, |c| {
                c.awaiting = Some(PendingInput::MarketPrice { obj_id: oid });
            });
            Some(Screen::Text("🏷 Введи ціну продажу в Adena одним числом (напр. <code>50000</code>):".into(), back_kb()))
        }
        "mkt_buy" => Some(action(ctx, chat, &format!("/market/buy?listingId={}", arg)).await.into()),
        "mkt_del" => Some(action(ctx, chat, &format!("/market/cancel?listingId={}", arg)).await.into()),
        "stores" => Some(stores_screen(ctx, arg.trim().parse().unwrap_or(0)).await),
        "st_b" => {
            let (seller, oid) = arg.split_once(':').unwrap_or(("", "0"));
            Some(action(ctx, chat, &format!("/stores/buy?seller={}&objId={}&count=1", url_encode(seller), oid)).await.into())
        }
        "tr_p" => Some(trade_pick_menu(ctx, chat, parse_id(arg).unwrap_or(0)).await.into()),
        "tr_do" => {
            let (oid, to) = arg.split_once(':').unwrap_or(("0", ""));
            Some(action(ctx, chat, &format!("/trade/send?objId={}&to={}", oid, url_encode(to))).await.into())
        }
        "tr_ask" => {
            let oid = parse_id(arg).unwrap_or(0);
            ctx.with_chat(chat, |c| {
                c.awaiting = Some(PendingInput::SendItemTarget { obj_id: oid });
            });
            Some(Screen::Text("✍️ Введи точне ім'я персонажа-отримувача:".into(), back_kb()))
        }
        "wh" => Some(warehouse_screen(ctx, chat, arg.trim().parse().unwrap_or(0)).await),
        "wh_dep" => Some(action(ctx, chat, &format!("/warehouse/deposit?objId={}", arg)).await.into()),
        "wh_wd" => {
            let (oid, pg) = arg.split_once(':').unwrap_or((arg, "0"));
            let _ = ctx.bridge_for(chat, &format!("/warehouse/withdraw?objId={}", oid), true).await;
            Some(warehouse_screen(ctx, chat, pg.parse().unwrap_or(0)).await)
        }
        "wh_mats" => Some(action(ctx, chat, "/warehouse/deposit_mats").await.into()),
        "sell_trash" => Some(action(ctx, chat, "/inventory/sell_trash").await.into()),
        "sell_it" => match parse_id(arg) {
            Some(id) => Some(Screen::Text(
                format!("💰 Продати предмет #{} за половину держ. ціни?", id),
                kb(vec![vec![btn("✅ Так, продати", &format!("do_sell:{}", id)), btn("Скасувати", "inv:0")]]),
            )),
            None => Some(err_screen("невірний ID")),
        },
        "do_sell" => Some(action(ctx, chat, &format!("/item/sell?objId={}", arg)).await.into()),
        "enc" | "enchant" => {
            let item_id = ctx.with_chat(chat, |c| c.enc_item_obj_id);
            Some(enchant_screen(ctx, chat, item_id).await)
        }
        "enc_clr" => {
            ctx.with_chat(chat, |c| c.enc_item_obj_id = None);
            Some(enchant_screen(ctx, chat, None).await)
        }
        "enc_i" => {
            let oid = parse_id(arg);
            ctx.with_chat(chat, |c| c.enc_item_obj_id = oid);
            Some(enchant_screen(ctx, chat, oid).await)
        }
        "do_enc" => {
            let (iid, sid) = arg.split_once(':').unwrap_or(("0", "0"));
            match ctx.bridge_for(chat, &format!("/enchant?itemObjId={}&scrollObjId={}", iid, sid), true).await {
                Ok(v) => {
                    let mut rows = vec![];
                    if v["result"].as_str() != Some("CRYSTALLIZED") && n(&v, "scrollsLeft") > 0 {
                        rows.push(vec![btn("🔥 Заточити ще раз!", &format!("do_enc:{}:{}", iid, sid))]);
                    }
                    rows.push(vec![btn("🔨 Майстерня", "enc"), btn("🏠 Меню", "menu")]);
                    Some(Screen::Photo(render::enchant_result_card(&ctx.icons, &v), "🔥 <b>Результат заточки</b>".into(), kb(rows)))
                }
                Err(e) => Some(err_screen(&e)),
            }
        }
        "cc" => Some(class_change_menu(ctx, chat).await.into()),
        "do_cc" => Some(action(ctx, chat, &format!("/classchange?classId={}", arg)).await.into()),
        "top" => Some(top_screen(ctx, chat, arg.trim().parse::<usize>().unwrap_or(0)).await.into()),
        "sub" => Some(subclass_screen(ctx, chat, arg == "add").await.into()),
        "suba" => Some(subclass_action(ctx, chat, &format!("/subclass/add?classId={}", arg.trim().parse::<i64>().unwrap_or(-1))).await.into()),
        "subs" => Some(subclass_action(ctx, chat, &format!("/subclass/switch?index={}", arg.trim().parse::<i64>().unwrap_or(-1))).await.into()),
        "rb" => {
            let (pg, flt) = arg.split_once(':').unwrap_or(("0", "a"));
            Some(raidboss_screen(ctx, pg.parse().unwrap_or(0), flt).await)
        }
        "raid_inst" => Some(raid_inst_menu(ctx, chat).await.into()),
        "r_go" => Some(action(ctx, chat, &format!("/raid?action=enter&bossId={}", arg.trim())).await.into()),
        "r_act" => Some(action(ctx, chat, &format!("/raid?action={}", url_encode(arg.trim()))).await.into()),
        "drops" => Some(drops_screen(ctx, chat, arg).await.into()),
        "drops_clr" => {
            let _ = ctx.bridge_for(chat, "/drops/clear", true).await;
            Some(drops_screen(ctx, chat, "all").await.into())
        }
        "admin" => Some(admin_screen(ctx, chat).await),
        "ann" => {
            if !ctx.is_admin(uid) {
                return Some(err_screen("Доступ лише для адміністраторів"));
            }
            ctx.with_chat(chat, |c| c.awaiting = Some(PendingInput::Announce));
            Some(Screen::Text("📢 Надішли текст системного анонсу:".into(), back_kb()))
        }
        "chat_prompt" => {
            ctx.with_chat(chat, |c| c.awaiting = Some(PendingInput::Chat { kind: "all".into(), target: String::new() }));
            Some(Screen::Text("💬 Надішли текст для локального чату (або пиши /pm Нік текст):".into(), back_kb()))
        }
        "alerts" => Some(alerts_menu(ctx, chat).into()),
        "al" => {
            let old_alert = ctx.with_chat(chat, |c| {
                if arg == "off" {
                    c.alerts.set_all(false);
                    c.alert_log.clear();
                    c.alert_msg.take()
                } else if arg == "basic" {
                    c.alerts.set_basic();
                    None
                } else {
                    c.alerts.toggle(arg);
                    None
                }
            });
            if let Some(aid) = old_alert {
                tg::delete_msg(ctx, chat, aid).await;
            }
            Some(alerts_menu(ctx, chat).into())
        }
        "live" => {
            if arg == "stop" {
                ctx.stop_live(chat);
                return Some(status_screen(ctx, chat, false).await);
            }
            if let Some((mid, true)) = msg_ctx {
                alerts::start_live(ctx.clone(), chat, mid, arg.to_string());
                return None;
            }
            let screen = match arg {
                "radar" => radar_screen(ctx, chat, true).await,
                "party" => party_screen(ctx, chat, true).await,
                _ => status_screen(ctx, chat, true).await,
            };
            if let Some(mid) = tg::respond(ctx, chat, msg_ctx, screen).await {
                alerts::start_live(ctx.clone(), chat, mid, arg.to_string());
            }
            None
        }
        "pause" => Some(action(ctx, chat, "/pause").await.into()),
        "resume" => Some(action(ctx, chat, "/resume").await.into()),
        "revive" => Some(action(ctx, chat, "/revive").await.into()),
        "town" => Some((
            "🏘 Відправити персонажа у місто та поставити фарм на паузу?".to_string(),
            kb(vec![vec![btn("✅ Так, у місто", "do_town"), btn("Скасувати", "menu")]]),
        ).into()),
        "do_town" => Some(action(ctx, chat, "/townport").await.into()),
        "wear" => match parse_id(arg) {
            Some(id) => Some(action(ctx, chat, &format!("/equip?objId={}", id)).await.into()),
            None => Some(("Використання: /wear &lt;objId&gt;".to_string(), back_kb()).into()),
        },
        "unwear" => match parse_id(arg) {
            Some(id) => Some(action(ctx, chat, &format!("/unequip?objId={}", id)).await.into()),
            None => Some(("Використання: /unwear &lt;objId&gt;".to_string(), back_kb()).into()),
        },
        "use" => match parse_id(arg) {
            Some(id) => Some((
                format!("🧪 Використати предмет #{}?", id),
                kb(vec![vec![btn("✅ Так, використати", &format!("do_use:{}", id)), btn("Скасувати", "menu")]]),
            ).into()),
            None => Some(("Використання: /use &lt;objId&gt;".to_string(), back_kb()).into()),
        },
        "do_use" => match parse_id(arg) {
            Some(id) => Some(action(ctx, chat, &format!("/use?objId={}", id)).await.into()),
            None => Some(("Невірний ID предмета".to_string(), back_kb()).into()),
        },
        "find" => {
            ctx.with_chat(chat, |c| c.inv_query = arg.trim().to_string());
            Some(inventory(ctx, chat, 0).await)
        }
        "pm" => {
            if let Some((target, text)) = arg.trim().split_once(char::is_whitespace) {
                Some(action(ctx, chat, &format!("/chat/send?type=pm&target={}&text={}", url_encode(target), url_encode(text))).await.into())
            } else {
                Some(("Використання: /pm &lt;нік&gt; &lt;повідомлення&gt;".to_string(), back_kb()).into())
            }
        }
        "say" => Some(action(ctx, chat, &format!("/chat/send?type=all&text={}", url_encode(arg))).await.into()),
        "announce" => {
            if !ctx.is_admin(uid) {
                return Some(err_screen("Доступ лише для адміністраторів"));
            }
            match ctx.bridge_account(uid, &format!("/admin/announce?text={}", url_encode(arg)), true).await {
                Ok(v) => Some((format!("📢 {}", esc(v["message"].as_str().unwrap_or("надіслано"))), back_kb()).into()),
                Err(e) => Some(err_screen(&e)),
            }
        }
        _ => Some(("Невідома команда. Натисни /start або /menu.".to_string(), back_kb()).into()),
    }
}

pub async fn handle_update(ctx: Arc<Ctx>, u: Value) {
    if let Some(cb) = u.get("callback_query") {
        let uid = cb["from"]["id"].as_i64().unwrap_or(0);
        if !ctx.is_allowed(uid) {
            eprintln!("ignored callback from unauthorized user {}", uid);
            return;
        }
        let data = cb["data"].as_str().unwrap_or("menu");
        let chat = cb["message"]["chat"]["id"].as_i64().unwrap_or(uid);
        ctx.register_user(uid, chat);
        let clicked_mid = cb["message"]["message_id"].as_i64();
        let is_photo = cb["message"]["photo"].is_array();

        if data == "al_clr" || data == "al_mute" {
            let taken = ctx.with_chat(chat, |c| {
                if data == "al_mute" {
                    c.alerts.set_all(false);
                }
                c.alert_log.clear();
                c.alert_msg.take()
            });
            if let Some(cmid) = clicked_mid {
                tg::delete_msg(&ctx, chat, cmid).await;
            }
            if let Some(amid) = taken {
                if Some(amid) != clicked_mid {
                    tg::delete_msg(&ctx, chat, amid).await;
                }
            }
            let toast = if data == "al_mute" { "🔕 Усі алерти вимкнено" } else { "🗑 Стрічку подій очищено" };
            ctx.tg("answerCallbackQuery", serde_json::json!({"callback_query_id": cb["id"], "text": toast})).await;
            return;
        }

        ctx.tg("answerCallbackQuery", serde_json::json!({"callback_query_id": cb["id"]})).await;

        let from_alert_feed = ctx.with_chat(chat, |c| {
            if c.alert_msg.is_some() && c.alert_msg == clicked_mid {
                c.alert_msg = None;
                c.alert_log.clear();
                true
            } else {
                false
            }
        });
        let mid = if from_alert_feed {
            if let Some(cmid) = clicked_mid {
                tg::delete_msg(&ctx, chat, cmid).await;
            }
            None
        } else {
            clicked_mid.map(|m| (m, is_photo))
        };

        let (cmd, arg) = data.split_once(':').unwrap_or((data, ""));
        if cmd != "live" {
            ctx.stop_live(chat);
        }
        if let Some(screen) = route(&ctx, chat, cmd, arg, mid).await {
            tg::respond(&ctx, chat, mid, screen).await;
        }
        return;
    }

    if let Some(m) = u.get("message") {
        let uid = m["from"]["id"].as_i64().unwrap_or(0);
        if !ctx.is_allowed(uid) {
            eprintln!("ignored message from unauthorized user {}", uid);
            return;
        }
        let chat = m["chat"]["id"].as_i64().unwrap_or(uid);
        ctx.register_user(uid, chat);
        let text = m["text"].as_str().unwrap_or("").trim();
        if text.is_empty() {
            return;
        }
        let user_mid = m["message_id"].as_i64();
        ctx.stop_live(chat);

        if let Some(reply_mid) = m["reply_to_message"]["message_id"].as_i64() {
            let pm_target = ctx.with_chat(chat, |c| c.pm_replies.get(&reply_mid).cloned());
            if let Some(target) = pm_target {
                let screen: Screen = action(&ctx, chat, &format!("/chat/send?type=pm&target={}&text={}", url_encode(&target), url_encode(text)))
                    .await
                    .into();
                if let Some(umid) = user_mid {
                    tg::delete_msg(&ctx, chat, umid).await;
                }
                tg::respond(&ctx, chat, None, screen).await;
                return;
            }
        }

        if let Some(rest) = text.strip_prefix('/') {
            ctx.with_chat(chat, |c| c.awaiting = None);
            let (c, a) = rest.split_once(char::is_whitespace).unwrap_or((rest, ""));
            let cmd = c.split('@').next().unwrap_or(c).to_lowercase();
            let mapped = match cmd.as_str() {
                "analytics" => "ana",
                "enchant" => "enc",
                _ => cmd.as_str(),
            };
            if let Some(umid) = user_mid {
                tg::delete_msg(&ctx, chat, umid).await;
            }
            if let Some(screen) = route(&ctx, chat, mapped, a, None).await {
                tg::respond(&ctx, chat, None, screen).await;
            }
            return;
        }

        if let Some(umid) = user_mid {
            tg::delete_msg(&ctx, chat, umid).await;
        }

        let pending = ctx.with_chat(chat, |c| c.awaiting.take());
        match pending {
            Some(PendingInput::CreateCharName { class_id, female }) => {
                let path = format!("/account/create?classId={}&female={}&name={}", class_id, if female { 1 } else { 0 }, url_encode(text));
                match ctx.bridge_account(uid, &path, true).await {
                    Ok(v) => {
                        let cname = v["name"].as_str().unwrap_or(text).to_string();
                        ctx.with_chat(chat, |c| c.selected_char = Some(cname.clone()));
                        let sc = location_picker_screen(&ctx, chat).await;
                        tg::respond(&ctx, chat, None, sc).await;
                    }
                    Err(e) => {
                        ctx.with_chat(chat, |c| c.awaiting = Some(PendingInput::CreateCharName { class_id, female }));
                        let sc = Screen::Text(format!("❌ {}\nСпробуй інше ім'я:", esc(&e)), kb(vec![vec![btn("Скасувати", "roster")]]));
                        tg::respond(&ctx, chat, None, sc).await;
                    }
                }
            }
            Some(PendingInput::MarketPrice { obj_id }) => {
                let price = text.trim().parse::<i64>().unwrap_or(0);
                let sc: Screen = action(&ctx, chat, &format!("/market/list?objId={}&price={}", obj_id, price)).await.into();
                tg::respond(&ctx, chat, None, sc).await;
            }
            Some(PendingInput::SendItemTarget { obj_id }) => {
                let sc: Screen = action(&ctx, chat, &format!("/trade/send?objId={}&to={}", obj_id, url_encode(text))).await.into();
                tg::respond(&ctx, chat, None, sc).await;
            }
            Some(PendingInput::SearchInv) => {
                ctx.with_chat(chat, |c| c.inv_query = text.to_string());
                let sc = inventory(&ctx, chat, 0).await;
                tg::respond(&ctx, chat, None, sc).await;
            }
            Some(PendingInput::Announce) => {
                let sc = match ctx.bridge_account(uid, &format!("/admin/announce?text={}", url_encode(text)), true).await {
                    Ok(v) => (format!("📢 {}", esc(v["message"].as_str().unwrap_or("надіслано"))), back_kb()).into(),
                    Err(e) => err_screen(&e),
                };
                tg::respond(&ctx, chat, None, sc).await;
            }
            Some(PendingInput::Chat { kind, target }) => {
                let sc: Screen = action(&ctx, chat, &format!("/chat/send?type={}&target={}&text={}", url_encode(&kind), url_encode(&target), url_encode(text)))
                    .await
                    .into();
                tg::respond(&ctx, chat, None, sc).await;
            }
            None => {
                if ctx.chat_char(chat).is_none() {
                    let sc = start_or_register(&ctx, chat).await;
                    tg::respond(&ctx, chat, None, sc).await;
                } else {
                    ctx.with_chat(chat, |c| c.inv_query = text.to_string());
                    let sc = inventory(&ctx, chat, 0).await;
                    tg::respond(&ctx, chat, None, sc).await;
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn location_label_describes_farm_instance() {
        let v = serde_json::json!({"town": "Giran", "instance": {"id": 300000, "kind": "farm", "level": 30, "diff": "HARD", "leftSec": 754}});
        assert_eq!(super::location_label(&v), "🏰 Фарм-інста Lv.30 · Hard ×8 · ⏳ 12хв");
        let mega = serde_json::json!({"town": "Giran", "instance": {"id": 300001, "kind": "farm", "level": 40, "diff": "MEGA_HARD", "mult": 3, "leftSec": 754}});
        assert_eq!(super::location_label(&mega), "🏰 Фарм-інста Lv.40 · Mega Hard ×3 · ⏳ 12хв");
        assert_eq!(super::location_label(&serde_json::json!({"town": "Giran", "instance": null})), "Giran");
    }

    #[test]
    fn callback_data_within_64_bytes() {
        let samples = [
            "skills:act:100",
            "sktog:123456:act:12",
            "do_enc:268469999:268469998",
            "pbset:DISPEL_RESIST:50073",
            "pick:VeryLongName16",
            "gof:inst:35:normal",
            "st_b:VeryLongSeller16:268469999",
            "tr_do:268469999:VeryLongName16",
        ];
        for s in samples {
            assert!(s.len() <= 64, "callback_data too long: {}", s);
        }
    }
}
