use serde_json::{json, Value};
use crate::state::{Ctx, Screen};

impl Ctx {
    pub async fn tg(&self, method: &str, body: Value) -> Value {
        let url = format!("https://api.telegram.org/bot{}/{}", self.token, method);
        match self.tg.post(&url).json(&body).send().await {
            Ok(r) => r.json::<Value>().await.unwrap_or(Value::Null),
            Err(e) => {
                eprintln!("telegram {} error: {}", method, e.without_url());
                Value::Null
            }
        }
    }

    pub async fn tg_photo_opts(&self, chat: i64, png: Vec<u8>, caption: &str, markup: &Value, silent: bool) -> Value {
        let url = format!("https://api.telegram.org/bot{}/sendPhoto", self.token);
        let part = match reqwest::multipart::Part::bytes(png).file_name("hud.png").mime_str("image/png") {
            Ok(p) => p,
            Err(_) => return Value::Null,
        };
        let mut form = reqwest::multipart::Form::new()
            .text("chat_id", chat.to_string())
            .text("caption", caption.to_string())
            .text("parse_mode", "HTML")
            .text("reply_markup", markup.to_string())
            .part("photo", part);
        if silent {
            form = form.text("disable_notification", "true");
        }
        match self.tg.post(&url).multipart(form).send().await {
            Ok(r) => r.json::<Value>().await.unwrap_or(Value::Null),
            Err(e) => {
                eprintln!("telegram sendPhoto error: {}", e.without_url());
                Value::Null
            }
        }
    }

    pub async fn tg_edit_photo(&self, chat: i64, msg_id: i64, png: Vec<u8>, caption: &str, markup: &Value) -> Value {
        let url = format!("https://api.telegram.org/bot{}/editMessageMedia", self.token);
        let part = match reqwest::multipart::Part::bytes(png).file_name("hud.png").mime_str("image/png") {
            Ok(p) => p,
            Err(_) => return Value::Null,
        };
        let media = json!({
            "type": "photo",
            "media": "attach://hud",
            "caption": caption,
            "parse_mode": "HTML"
        });
        let form = reqwest::multipart::Form::new()
            .text("chat_id", chat.to_string())
            .text("message_id", msg_id.to_string())
            .text("media", media.to_string())
            .text("reply_markup", markup.to_string())
            .part("hud", part);
        match self.tg.post(&url).multipart(form).send().await {
            Ok(r) => r.json::<Value>().await.unwrap_or(Value::Null),
            Err(e) => {
                eprintln!("telegram editMessageMedia error: {}", e.without_url());
                Value::Null
            }
        }
    }
}

pub async fn set_commands(ctx: &Ctx) {
    let mut cmds = vec![json!({"command": "start", "description": "Відкрити гру"})];
    if ctx.webapp_url.is_none() {
        cmds.clear();
        cmds.push(json!({"command": "start", "description": "Мої герої (до 3) і старт гри"}));
    }
    for (c, d) in [
        ("menu", "Класичне меню в чаті"),
        ("status", "Статус персонажа"),
        ("inv", "Сумка"),
        ("farm", "Керування фармом"),
        ("drops", "Живий дроп і спойл"),
        ("top", "Рейтинг гравців · топ-100"),
        ("sub", "Сабкласи"),
        ("alerts", "Налаштування сповіщень"),
    ] {
        cmds.push(json!({"command": c, "description": d}));
    }
    let _ = ctx.tg("setMyCommands", json!({"commands": cmds})).await;
    set_menu_button(ctx).await;
}

/// Puts a persistent "⚔️ Грати" button next to the message field that opens the Mini App.
pub async fn set_menu_button(ctx: &Ctx) {
    let button = match ctx.webapp_url {
        Some(ref url) => json!({"type": "web_app", "text": "⚔️ Грати", "web_app": {"url": url}}),
        None => json!({"type": "commands"}),
    };
    let r = ctx.tg("setChatMenuButton", json!({"menu_button": button})).await;
    if r["ok"].as_bool() != Some(true) {
        eprintln!("setChatMenuButton failed: {}", r["description"].as_str().unwrap_or("unknown"));
    }
}

pub async fn delete_msg(ctx: &Ctx, chat: i64, msg_id: i64) {
    let _ = ctx.tg("deleteMessage", json!({"chat_id": chat, "message_id": msg_id})).await;
}

/// Renders or updates a message seamlessly (`editMessageMedia` for photo->photo, `editMessageText` for text->text),
/// ensuring only a single active HUD message exists per chat.
/// Returns the Telegram `message_id` of the resulting message.
pub async fn respond(ctx: &Ctx, chat: i64, old: Option<(i64, bool)>, screen: Screen) -> Option<i64> {
    let tracked = ctx.with_chat(chat, |c| c.hud_msg);
    if let (Some((old_mid, _)), Some((tracked_mid, _))) = (old, tracked) {
        if old_mid != tracked_mid {
            delete_msg(ctx, chat, tracked_mid).await;
        }
    }
    let target = old.or(tracked);

    match screen {
        Screen::Text(text, markup) => {
            if let Some((mid, false)) = target {
                let r = ctx
                    .tg("editMessageText", json!({"chat_id": chat, "message_id": mid, "text": text, "parse_mode": "HTML", "reply_markup": markup}))
                    .await;
                if r["ok"].as_bool() == Some(true) || r["description"].as_str().unwrap_or("").contains("not modified") {
                    ctx.with_chat(chat, |c| c.hud_msg = Some((mid, false)));
                    return Some(mid);
                }
            }
            if let Some((mid, _)) = target {
                delete_msg(ctx, chat, mid).await;
            }
            let r = ctx
                .tg("sendMessage", json!({"chat_id": chat, "text": text, "parse_mode": "HTML", "reply_markup": markup, "disable_notification": true}))
                .await;
            let new_id = r["result"]["message_id"].as_i64();
            if let Some(id) = new_id {
                ctx.with_chat(chat, |c| c.hud_msg = Some((id, false)));
            }
            new_id
        }
        Screen::Photo(png, caption, markup) => {
            if let Some((mid, true)) = target {
                let r = ctx.tg_edit_photo(chat, mid, png.clone(), &caption, &markup).await;
                if r["ok"].as_bool() == Some(true) || r["description"].as_str().unwrap_or("").contains("not modified") {
                    ctx.with_chat(chat, |c| c.hud_msg = Some((mid, true)));
                    return Some(mid);
                }
            }
            if let Some((mid, _)) = target {
                delete_msg(ctx, chat, mid).await;
            }
            let r = ctx.tg_photo_opts(chat, png, &caption, &markup, true).await;
            if r["ok"].as_bool() != Some(true) {
                eprintln!("sendPhoto failed: {}", r["description"].as_str().unwrap_or("unknown"));
                None
            } else {
                let new_id = r["result"]["message_id"].as_i64();
                if let Some(id) = new_id {
                    ctx.with_chat(chat, |c| c.hud_msg = Some((id, true)));
                }
                new_id
            }
        }
    }
}
