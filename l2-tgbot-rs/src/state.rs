use serde_json::{json, Value};
use std::{
    collections::{HashMap, HashSet, VecDeque},
    sync::{
        atomic::{AtomicBool, AtomicI64},
        Mutex,
    },
    time::{Duration, Instant},
};
use tokio::task::AbortHandle;

use crate::render;

#[derive(Clone, Debug)]
pub struct AlertPrefs {
    pub level_up: bool,
    pub death: bool,
    pub rare_drop: bool,
    pub champion: bool,
    pub low_res: bool,
    pub rb_spawn: bool,
    pub chat: bool,
    pub digest: bool,
}

impl Default for AlertPrefs {
    fn default() -> Self {
        Self {
            level_up: true,
            death: true,
            rare_drop: false,
            champion: false,
            low_res: true,
            rb_spawn: false,
            chat: true,
            digest: false,
        }
    }
}

impl AlertPrefs {
    pub fn set_all(&mut self, on: bool) {
        self.level_up = on;
        self.death = on;
        self.rare_drop = on;
        self.champion = on;
        self.low_res = on;
        self.rb_spawn = on;
        self.chat = on;
        self.digest = on;
    }

    pub fn set_basic(&mut self) {
        *self = Self::default();
    }

    pub fn any_enabled(&self) -> bool {
        self.level_up
            || self.death
            || self.rare_drop
            || self.champion
            || self.low_res
            || self.rb_spawn
            || self.chat
            || self.digest
    }

    pub fn toggle(&mut self, key: &str) -> bool {
        match key {
            "lvl" => { self.level_up = !self.level_up; self.level_up }
            "dth" => { self.death = !self.death; self.death }
            "drp" => { self.rare_drop = !self.rare_drop; self.rare_drop }
            "chm" => { self.champion = !self.champion; self.champion }
            "res" => { self.low_res = !self.low_res; self.low_res }
            "rbs" => { self.rb_spawn = !self.rb_spawn; self.rb_spawn }
            "cht" => { self.chat = !self.chat; self.chat }
            "dig" => { self.digest = !self.digest; self.digest }
            _ => false,
        }
    }
}

#[derive(Clone, Debug)]
pub enum PendingInput {
    SearchInv,
    Announce,
    Chat { kind: String, target: String },
    CreateCharName { class_id: i64, female: bool },
    MarketPrice { obj_id: i64 },
    SendItemTarget { obj_id: i64 },
}

pub struct LiveSession {
    pub abort: AbortHandle,
}

#[derive(Clone)]
pub struct ChatState {
    pub user_id: i64,
    pub selected_char: Option<String>,
    pub inv_cat: String,
    pub inv_sort: String,
    pub inv_query: String,
    pub shop_cat: String,
    pub shop_grade: String,
    pub enc_item_obj_id: Option<i64>,
    pub alerts: AlertPrefs,
    pub awaiting: Option<PendingInput>,
    pub pm_replies: HashMap<i64, String>,
    pub hud_msg: Option<(i64, bool)>,
    pub alert_msg: Option<i64>,
    pub alert_log: VecDeque<String>,
    pub alert_cooldowns: HashMap<String, Instant>,
}

impl ChatState {
    pub fn can_alert(&mut self, key: &str, cooldown_secs: u64) -> bool {
        let now = Instant::now();
        if let Some(prev) = self.alert_cooldowns.get(key) {
            if now.duration_since(*prev) < Duration::from_secs(cooldown_secs) {
                return false;
            }
        }
        if self.alert_cooldowns.len() > 256 {
            self.alert_cooldowns
                .retain(|_, ts| now.duration_since(*ts) < Duration::from_secs(3600));
        }
        self.alert_cooldowns.insert(key.to_string(), now);
        true
    }
}

impl Default for ChatState {
    fn default() -> Self {
        Self {
            user_id: 0,
            selected_char: None,
            inv_cat: "all".into(),
            inv_sort: "name".into(),
            inv_query: String::new(),
            shop_cat: "consume".into(),
            shop_grade: "NG".into(),
            enc_item_obj_id: None,
            alerts: AlertPrefs::default(),
            awaiting: None,
            pm_replies: HashMap::new(),
            hud_msg: None,
            alert_msg: None,
            alert_log: VecDeque::new(),
            alert_cooldowns: HashMap::new(),
        }
    }
}

pub struct Ctx {
    pub icons: render::Icons,
    pub icon_dir: String,
    pub tg: reqwest::Client,
    pub br: reqwest::Client,
    pub token: String,
    pub bridge: String,
    pub bridge_token: String,
    pub admins: HashSet<i64>,
    pub public_mode: bool,
    pub webapp_url: Option<String>,
    pub digest_hour: i32,
    pub chats: Mutex<HashMap<i64, ChatState>>,
    pub user_chats: Mutex<HashMap<i64, i64>>,
    pub live: Mutex<HashMap<i64, LiveSession>>,
    pub last_event_id: AtomicI64,
    pub bridge_online: AtomicBool,
    pub bridge_fail_streak: AtomicI64,
    pub last_digest_day: Mutex<i64>,
}

impl Ctx {
    pub fn is_allowed(&self, uid: i64) -> bool {
        self.public_mode || self.admins.contains(&uid)
    }

    pub fn is_admin(&self, uid: i64) -> bool {
        self.admins.contains(&uid)
    }

    pub fn register_user(&self, uid: i64, chat_id: i64) {
        if uid > 0 {
            self.user_chats.lock().unwrap().insert(uid, chat_id);
            self.with_chat(chat_id, |c| {
                if c.user_id == 0 {
                    c.user_id = uid;
                }
            });
        }
    }

    pub fn with_chat<R>(&self, chat_id: i64, f: impl FnOnce(&mut ChatState) -> R) -> R {
        let mut guard = self.chats.lock().unwrap();
        let st = guard.entry(chat_id).or_default();
        f(st)
    }

    pub fn chat_char(&self, chat_id: i64) -> Option<String> {
        self.chats.lock().unwrap().get(&chat_id).and_then(|c| c.selected_char.clone())
    }

    pub fn chat_user(&self, chat_id: i64) -> i64 {
        self.chats.lock().unwrap().get(&chat_id).map(|c| c.user_id).unwrap_or(chat_id)
    }

    pub fn stop_live(&self, chat_id: i64) {
        if let Some(ls) = self.live.lock().unwrap().remove(&chat_id) {
            ls.abort.abort();
        }
    }

    pub fn set_live(&self, chat_id: i64, abort: AbortHandle) {
        let mut guard = self.live.lock().unwrap();
        if let Some(old) = guard.insert(chat_id, LiveSession { abort }) {
            old.abort.abort();
        }
    }
}

pub type Tx = (String, Value);

pub enum Screen {
    Text(String, Value),
    Photo(Vec<u8>, String, Value),
}

impl From<Tx> for Screen {
    fn from(t: Tx) -> Self {
        Screen::Text(t.0, t.1)
    }
}

pub fn n(v: &Value, k: &str) -> i64 {
    v[k].as_i64().unwrap_or(0)
}

pub fn esc(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}

pub fn btn(text: &str, data: &str) -> Value {
    json!({"text": text, "callback_data": data})
}

pub fn web_btn(text: &str, url: &str) -> Value {
    json!({"text": text, "web_app": {"url": url}})
}

pub fn kb(rows: Vec<Vec<Value>>) -> Value {
    json!({"inline_keyboard": rows})
}

pub fn back_kb() -> Value {
    kb(vec![vec![btn("🏠 Меню", "menu")]])
}

pub fn err_screen(e: &str) -> Screen {
    Screen::Text(format!("❌ Помилка: {}", esc(e)), back_kb())
}
