use serde_json::Value;
use crate::state::Ctx;

pub fn url_encode(s: &str) -> String {
    let mut out = String::with_capacity(s.len() * 3);
    for b in s.as_bytes() {
        match *b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(*b as char),
            b' ' => out.push_str("%20"),
            other => out.push_str(&format!("%{:02X}", other)),
        }
    }
    out
}

impl Ctx {
    pub async fn bridge_raw(&self, path_with_query: &str, post: bool) -> Result<Value, String> {
        let url = format!("{}{}", self.bridge, path_with_query);
        let req = if post { self.br.post(&url) } else { self.br.get(&url) };
        let resp = req
            .header("X-Token", &self.bridge_token)
            .send()
            .await
            .map_err(|_| "Сервер гри недоступний (можливо перезапускається)".to_string())?;
        let code = resp.status().as_u16();
        let v: Value = resp.json().await.map_err(|_| "Некоректна відповідь мосту".to_string())?;
        if code == 401 {
            return Err("Помилка авторизації мосту".into());
        }
        if v["ok"].as_bool() != Some(true) {
            return Err(v["error"].as_str().unwrap_or("невідома помилка").to_string());
        }
        Ok(v)
    }

    pub async fn bridge_for(&self, chat_id: i64, path: &str, post: bool) -> Result<Value, String> {
        let uid = self.chat_user(chat_id);
        let is_adm = if self.is_admin(uid) { 1 } else { 0 };
        let ch = self.chat_char(chat_id);
        let sep = if path.contains('?') { '&' } else { '?' };
        let mut full = format!("{}{}tgId={}&admin={}", path, sep, uid, is_adm);
        if let Some(ref name) = ch {
            if !name.is_empty() {
                full.push_str("&char=");
                full.push_str(&url_encode(name));
            }
        }
        self.bridge_raw(&full, post).await
    }

    pub async fn bridge_account(&self, uid: i64, path: &str, post: bool) -> Result<Value, String> {
        let is_adm = if self.is_admin(uid) { 1 } else { 0 };
        let sep = if path.contains('?') { '&' } else { '?' };
        let full = format!("{}{}tgId={}&admin={}", path, sep, uid, is_adm);
        self.bridge_raw(&full, post).await
    }
}

#[cfg(test)]
mod tests {
    use super::url_encode;

    #[test]
    fn encodes_cyrillic_and_spaces() {
        assert_eq!(url_encode("hello world!"), "hello%20world%21");
        assert_eq!(url_encode("Привіт"), "%D0%9F%D1%80%D0%B8%D0%B2%D1%96%D1%82");
    }
}
