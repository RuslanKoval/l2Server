//! Draws Lineage 2 Interlude HUD PNG cards from extracted game icons and embedded Verdana TTF fonts.
use ab_glyph::{Font, FontRef, PxScale, ScaleFont};
use image::{imageops, imageops::FilterType, Rgba, RgbaImage};
use serde_json::Value;
use std::{
    collections::HashMap,
    io::Cursor,
    path::PathBuf,
    sync::{Mutex, OnceLock},
};

pub const COLS: u32 = 8;
const CELL: u32 = 64;
const GAP: u32 = 4;

// L2 Dark Slate & Gold HUD Palette
const BG: Rgba<u8> = Rgba([14, 17, 23, 255]);
const PANEL: Rgba<u8> = Rgba([22, 27, 36, 255]);
const CARD: Rgba<u8> = Rgba([29, 35, 48, 255]);
const TRACK: Rgba<u8> = Rgba([16, 19, 27, 255]);
const BORDER: Rgba<u8> = Rgba([46, 55, 72, 255]);
const GOLD: Rgba<u8> = Rgba([226, 194, 133, 255]);
const GOLD_DIM: Rgba<u8> = Rgba([154, 127, 82, 255]);
const TEXT: Rgba<u8> = Rgba([232, 236, 244, 255]);
const MUTED: Rgba<u8> = Rgba([142, 153, 173, 255]);
const GREEN: Rgba<u8> = Rgba([92, 225, 154, 255]);
const CYAN: Rgba<u8> = Rgba([110, 193, 255, 255]);
const AMBER: Rgba<u8> = Rgba([242, 184, 87, 255]);
const RED: Rgba<u8> = Rgba([232, 99, 111, 255]);
const HP_RED: Rgba<u8> = Rgba([196, 54, 66, 255]);
const MP_BLUE: Rgba<u8> = Rgba([48, 118, 214, 255]);
const CP_ORANGE: Rgba<u8> = Rgba([214, 146, 46, 255]);
const EXP_VIOLET: Rgba<u8> = Rgba([112, 108, 224, 255]);

static FONT_REG: OnceLock<FontRef<'static>> = OnceLock::new();
static FONT_BOLD: OnceLock<FontRef<'static>> = OnceLock::new();

fn font_reg() -> &'static FontRef<'static> {
    FONT_REG.get_or_init(|| FontRef::try_from_slice(include_bytes!("../assets/regular.ttf")).expect("regular font"))
}

fn font_bold() -> &'static FontRef<'static> {
    FONT_BOLD.get_or_init(|| FontRef::try_from_slice(include_bytes!("../assets/bold.ttf")).expect("bold font"))
}

pub struct Icons {
    dir: PathBuf,
    cache: Mutex<HashMap<String, Option<RgbaImage>>>,
}

impl Icons {
    pub fn new(dir: &str) -> Self {
        Icons { dir: PathBuf::from(dir), cache: Mutex::new(HashMap::new()) }
    }

    fn get(&self, name: &str) -> Option<RgbaImage> {
        if name.is_empty() || !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
            return None;
        }
        let mut cache = self.cache.lock().unwrap();
        cache
            .entry(name.to_string())
            .or_insert_with(|| image::open(self.dir.join(format!("{}.png", name))).ok().map(|i| i.to_rgba8()))
            .clone()
    }
}

#[inline]
fn blend_px(img: &mut RgbaImage, x: i64, y: i64, src: Rgba<u8>, alpha: f32) {
    if x < 0 || y < 0 || (x as u32) >= img.width() || (y as u32) >= img.height() || alpha <= 0.0 {
        return;
    }
    let a = (alpha * (src[3] as f32 / 255.0)).clamp(0.0, 1.0);
    let dst = img.get_pixel_mut(x as u32, y as u32);
    let inv = 1.0 - a;
    dst[0] = (src[0] as f32 * a + dst[0] as f32 * inv).round() as u8;
    dst[1] = (src[1] as f32 * a + dst[1] as f32 * inv).round() as u8;
    dst[2] = (src[2] as f32 * a + dst[2] as f32 * inv).round() as u8;
    dst[3] = 255;
}

fn fill_rect(img: &mut RgbaImage, x: i64, y: i64, w: u32, h: u32, col: Rgba<u8>) {
    let x0 = x.max(0) as u32;
    let y0 = y.max(0) as u32;
    let x1 = ((x + w as i64).max(0) as u32).min(img.width());
    let y1 = ((y + h as i64).max(0) as u32).min(img.height());
    for py in y0..y1 {
        for px in x0..x1 {
            if col[3] == 255 {
                img.put_pixel(px, py, col);
            } else {
                blend_px(img, px as i64, py as i64, col, 1.0);
            }
        }
    }
}

fn stroke_rect(img: &mut RgbaImage, x: i64, y: i64, w: u32, h: u32, thickness: u32, col: Rgba<u8>) {
    if w == 0 || h == 0 {
        return;
    }
    fill_rect(img, x, y, w, thickness, col);
    fill_rect(img, x, y + h as i64 - thickness as i64, w, thickness, col);
    fill_rect(img, x, y, thickness, h, col);
    fill_rect(img, x + w as i64 - thickness as i64, y, thickness, h, col);
}

fn draw_panel(img: &mut RgbaImage, x: i64, y: i64, w: u32, h: u32, fill: Rgba<u8>, border: Rgba<u8>) {
    fill_rect(img, x, y, w, h, fill);
    stroke_rect(img, x, y, w, h, 1, border);
}

fn draw_circle_outline(img: &mut RgbaImage, cx: i64, cy: i64, r: i64, col: Rgba<u8>) {
    let steps = (r * 7).max(64);
    for i in 0..steps {
        let a = (i as f32 / steps as f32) * std::f32::consts::TAU;
        let px = (cx as f32 + a.cos() * r as f32).round() as i64;
        let py = (cy as f32 + a.sin() * r as f32).round() as i64;
        blend_px(img, px, py, col, 1.0);
    }
}

fn draw_circle_filled(img: &mut RgbaImage, cx: i64, cy: i64, r: i64, col: Rgba<u8>) {
    for dy in -r..=r {
        for dx in -r..=r {
            if dx * dx + dy * dy <= r * r {
                blend_px(img, cx + dx, cy + dy, col, 1.0);
            }
        }
    }
}

fn draw_diamond(img: &mut RgbaImage, cx: i64, cy: i64, r: i64, col: Rgba<u8>) {
    for dy in -r..=r {
        for dx in -r..=r {
            if dx.abs() + dy.abs() <= r {
                blend_px(img, cx + dx, cy + dy, col, 1.0);
            }
        }
    }
}

fn draw_line(img: &mut RgbaImage, x0: f32, y0: f32, x1: f32, y1: f32, col: Rgba<u8>, thickness: f32) {
    let dx = x1 - x0;
    let dy = y1 - y0;
    let steps = dx.abs().max(dy.abs()).ceil().max(1.0) as i32;
    let r = (thickness * 0.5).ceil() as i32;
    for s in 0..=steps {
        let t = s as f32 / steps as f32;
        let px = x0 + dx * t;
        let py = y0 + dy * t;
        for oy in -r..=r {
            for ox in -r..=r {
                let d = ((ox as f32).hypot(oy as f32)).max(0.0);
                if d <= thickness * 0.75 {
                    let cov = (1.0 - (d / (thickness * 0.75 + 0.5))).clamp(0.25, 1.0);
                    blend_px(img, px.round() as i64 + ox as i64, py.round() as i64 + oy as i64, col, cov);
                }
            }
        }
    }
}

fn measure_ttf(font: &FontRef<'static>, size: f32, text: &str) -> f32 {
    let scaled = font.as_scaled(PxScale::from(size));
    let mut w = 0.0;
    let mut prev = None;
    for ch in text.chars() {
        let gid = scaled.glyph_id(ch);
        if let Some(p) = prev {
            w += scaled.kern(p, gid);
        }
        w += scaled.h_advance(gid);
        prev = Some(gid);
    }
    w
}

fn truncate_ttf(font: &FontRef<'static>, size: f32, text: &str, max_w: f32) -> String {
    if measure_ttf(font, size, text) <= max_w {
        return text.to_string();
    }
    let ell = "...";
    let mut out = String::new();
    for ch in text.chars() {
        out.push(ch);
        if measure_ttf(font, size, &(out.clone() + ell)) > max_w {
            out.pop();
            break;
        }
    }
    out + ell
}

fn draw_ttf_raw(img: &mut RgbaImage, font: &FontRef<'static>, size: f32, x: f32, y: f32, text: &str, color: Rgba<u8>) {
    let scaled = font.as_scaled(PxScale::from(size));
    let baseline = y + scaled.ascent();
    let mut caret = x;
    let mut prev = None;
    for ch in text.chars() {
        let gid = scaled.glyph_id(ch);
        if let Some(p) = prev {
            caret += scaled.kern(p, gid);
        }
        let glyph = gid.with_scale_and_position(PxScale::from(size), ab_glyph::point(caret, baseline));
        if let Some(outlined) = font.outline_glyph(glyph) {
            let bounds = outlined.px_bounds();
            outlined.draw(|gx, gy, cov| {
                if cov > 0.02 {
                    blend_px(img, bounds.min.x as i64 + gx as i64, bounds.min.y as i64 + gy as i64, color, cov);
                }
            });
        }
        caret += scaled.h_advance(gid);
        prev = Some(gid);
    }
}

fn draw_ttf(img: &mut RgbaImage, bold: bool, size: f32, x: i64, y: i64, text: &str, color: Rgba<u8>) {
    let font = if bold { font_bold() } else { font_reg() };
    draw_ttf_raw(img, font, size, x as f32 + 1.0, y as f32 + 1.0, text, Rgba([0, 0, 0, 200]));
    draw_ttf_raw(img, font, size, x as f32, y as f32, text, color);
}

fn draw_ttf_right(img: &mut RgbaImage, bold: bool, size: f32, right_x: i64, y: i64, text: &str, color: Rgba<u8>) {
    let font = if bold { font_bold() } else { font_reg() };
    let w = measure_ttf(font, size, text).ceil() as i64;
    draw_ttf(img, bold, size, right_x - w, y, text, color);
}

fn draw_pill(img: &mut RgbaImage, x: i64, y: i64, text: &str, fg: Rgba<u8>, bg: Rgba<u8>, border: Rgba<u8>) -> u32 {
    let tw = measure_ttf(font_bold(), 12.0, text).ceil() as u32;
    let pw = tw + 16;
    draw_panel(img, x, y, pw, 22, bg, border);
    draw_ttf(img, true, 12.0, x + 8, y + 4, text, fg);
    pw
}

fn draw_bar(img: &mut RgbaImage, x: i64, y: i64, w: u32, h: u32, pct: f64, fill_col: Rgba<u8>, left: &str, right: &str) {
    draw_panel(img, x, y, w, h, TRACK, BORDER);
    let inner_w = w.saturating_sub(2);
    let fw = ((inner_w as f64) * (pct.clamp(0.0, 100.0) / 100.0)).round() as u32;
    if fw > 0 {
        fill_rect(img, x + 1, y + 1, fw, h.saturating_sub(2), fill_col);
        let hi = Rgba([
            fill_col[0].saturating_add(36),
            fill_col[1].saturating_add(36),
            fill_col[2].saturating_add(36),
            255,
        ]);
        fill_rect(img, x + 1, y + 1, fw, 2, hi);
    }
    let ty = y + (h as i64 - 14) / 2;
    draw_ttf(img, true, 13.0, x + 8, ty, left, TEXT);
    draw_ttf_right(img, true, 13.0, x + w as i64 - 8, ty, right, TEXT);
}

fn fmt_num(n: i64) -> String {
    let neg = n < 0;
    let s = n.unsigned_abs().to_string();
    let mut out = String::new();
    for (i, ch) in s.chars().rev().enumerate() {
        if i > 0 && i % 3 == 0 {
            out.push(' ');
        }
        out.push(ch);
    }
    if neg {
        out.push('-');
    }
    out.chars().rev().collect()
}

fn short_count(n: i64) -> String {
    if n >= 1_000_000_000 {
        format!("{:.1}B", n as f64 / 1_000_000_000.0)
    } else if n >= 10_000_000 {
        format!("{}M", n / 1_000_000)
    } else if n >= 1_000_000 {
        format!("{:.1}M", n as f64 / 1_000_000.0)
    } else if n >= 10_000 {
        format!("{}k", n / 1_000)
    } else {
        n.to_string()
    }
}

fn fmt_duration(sec: i64) -> String {
    if sec < 0 {
        return "—".into();
    }
    let h = sec / 3600;
    let m = (sec % 3600) / 60;
    let s = sec % 60;
    if h > 0 {
        format!("{}г {:02}хв", h, m)
    } else if m > 0 {
        format!("{}хв {:02}с", m, s)
    } else {
        format!("{}с", s)
    }
}

fn pretty_class(raw: &str) -> String {
    raw.split('_')
        .filter(|s| !s.is_empty())
        .map(|w| {
            let mut ch = w.chars();
            match ch.next() {
                Some(first) => first.to_uppercase().collect::<String>() + &ch.as_str().to_lowercase(),
                None => String::new(),
            }
        })
        .collect::<Vec<_>>()
        .join(" ")
}

fn pretty_slot(raw: &str) -> &'static str {
    match raw {
        "R_HAND" | "LR_HAND" => "Зброя",
        "L_HAND" => "Щит / Сигіл",
        "CHEST" => "Нагрудник",
        "FULL_ARMOR" => "Повна броня",
        "LEGS" => "Поножі",
        "HEAD" => "Шолом",
        "GLOVES" => "Рукавиці",
        "FEET" => "Чоботи",
        "UNDERWEAR" => "Сорочка",
        "NECK" => "Намисто",
        "R_EAR" | "L_EAR" | "LR_EAR" => "Сережка",
        "R_FINGER" | "L_FINGER" | "LR_FINGER" => "Кільце",
        "HAIR" | "HAIR2" | "HAIRALL" => "Аксесуар",
        _ => "Спорядження",
    }
}

fn grade_color(g: &str) -> Rgba<u8> {
    match g {
        "D" => CYAN,
        "C" => GREEN,
        "B" => RED,
        "A" => Rgba([186, 128, 255, 255]),
        "S" => AMBER,
        _ => BORDER,
    }
}

fn status_badge(v: &Value) -> (&'static str, Rgba<u8>, Rgba<u8>, Rgba<u8>) {
    if v["dead"].as_bool() == Some(true) {
        ("МЕРТВИЙ", RED, Rgba([58, 22, 28, 255]), RED)
    } else if v["paused"].as_bool() == Some(true) {
        ("ПАУЗА", AMBER, Rgba([58, 44, 20, 255]), AMBER)
    } else if v["instanceId"].as_i64().unwrap_or(0) > 0 {
        ("ФАРМ ІНСТА", GREEN, Rgba([18, 48, 36, 255]), GREEN)
    } else {
        ("ФАРМ", CYAN, Rgba([20, 42, 62, 255]), CYAN)
    }
}

fn icon_or_placeholder(icons: &Icons, name: &str, size: u32) -> RgbaImage {
    match icons.get(name) {
        Some(i) => imageops::resize(&i, size, size, FilterType::Nearest),
        None => {
            let mut p = RgbaImage::from_pixel(size, size, CARD);
            let fsize = (size as f32 * 0.45).max(12.0);
            let qx = ((size as f32 - measure_ttf(font_bold(), fsize, "?")) / 2.0).round() as i64;
            let qy = ((size as f32 - fsize) / 2.0).round() as i64;
            draw_ttf(&mut p, true, fsize, qx, qy, "?", MUTED);
            p
        }
    }
}

fn draw_icon_framed(img: &mut RgbaImage, icons: &Icons, name: &str, x: i64, y: i64, size: u32, border: Rgba<u8>) {
    draw_icon_framed_dim(img, icons, name, x, y, size, border, false);
}

fn draw_icon_framed_dim(img: &mut RgbaImage, icons: &Icons, name: &str, x: i64, y: i64, size: u32, border: Rgba<u8>, dim: bool) {
    let mut icon = icon_or_placeholder(icons, name, size);
    if dim {
        for px in icon.pixels_mut() {
            let luma = ((0.299 * px[0] as f32 + 0.587 * px[1] as f32 + 0.114 * px[2] as f32) * 0.45)
                .clamp(0.0, 255.0) as u8;
            px[0] = luma;
            px[1] = luma;
            px[2] = luma;
        }
    }
    imageops::overlay(img, &icon, x, y);
    stroke_rect(img, x, y, size, size, 1, if dim { BORDER } else { border });
}

fn png(img: &RgbaImage) -> Vec<u8> {
    let mut buf = Vec::new();
    img.write_to(&mut Cursor::new(&mut buf), image::ImageFormat::Png).expect("png encode");
    buf
}

fn ni(v: &Value, k: &str) -> i64 {
    v[k].as_i64().unwrap_or(0)
}

/// 1. Compact L2 HUD Menu Card (620x274) with live telemetry strip.
pub fn menu_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let w = 620u32;
    let h = 274u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 80, PANEL, GOLD_DIM);
    let wpn_icon = match v["weaponIcon"].as_str().unwrap_or("") {
        "" => "weapon_small_sword_i00",
        s => s,
    };
    draw_icon_framed(&mut img, icons, wpn_icon, 24, 24, 56, GOLD);

    let name = v["name"].as_str().unwrap_or("harley");
    let lvl = ni(v, "level");
    let cls = pretty_class(v["class"].as_str().unwrap_or(""));
    draw_ttf(&mut img, true, 22.0, 94, 24, name, GOLD);
    draw_ttf(&mut img, false, 15.0, 94, 52, &truncate_ttf(font_reg(), 15.0, &format!("Lv.{} · {}", lvl, cls), 330.0), TEXT);

    let (st_txt, st_fg, st_bg, st_bd) = status_badge(v);
    let tw = measure_ttf(font_bold(), 12.0, st_txt).ceil() as i64 + 16;
    draw_pill(&mut img, w as i64 - 24 - tw, 24, st_txt, st_fg, st_bg, st_bd);

    if v["classReady"].as_bool() == Some(true) {
        let ptxt = "ПРОФА ГОТОВА";
        let pw = measure_ttf(font_bold(), 12.0, ptxt).ceil() as i64 + 16;
        draw_pill(&mut img, w as i64 - 24 - pw, 54, ptxt, GREEN, Rgba([18, 48, 36, 255]), GREEN);
    } else {
        let wpn_mana = ni(v, "weaponMana");
        if wpn_mana >= 0 {
            draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 56, &format!("Shadow: {}m", wpn_mana), AMBER);
        }
    }

    let hp = ni(v, "hp");
    let max_hp = ni(v, "maxHp").max(1);
    let mp = ni(v, "mp");
    let max_mp = ni(v, "maxMp").max(1);
    let exp_pct = v["expPct"].as_f64().unwrap_or(0.0);

    draw_panel(&mut img, 12, 102, w - 24, 92, PANEL, BORDER);
    draw_bar(&mut img, 22, 110, w - 44, 22, (hp as f64 * 100.0) / max_hp as f64, HP_RED, "HP", &format!("{} / {}", fmt_num(hp), fmt_num(max_hp)));
    draw_bar(&mut img, 22, 137, w - 44, 22, (mp as f64 * 100.0) / max_mp as f64, MP_BLUE, "MP", &format!("{} / {}", fmt_num(mp), fmt_num(max_mp)));
    draw_bar(&mut img, 22, 164, w - 44, 22, exp_pct, EXP_VIOLET, "EXP", &format!("{:.2}% · ETA {}", exp_pct, fmt_duration(ni(v, "etaSec"))));

    // Telemetry + Economy Footer
    draw_panel(&mut img, 12, 202, w - 24, 60, PANEL, BORDER);
    let adena_icon = icon_or_placeholder(icons, "etc_adena_i00", 20);
    imageops::overlay(&mut img, &adena_icon, 22, 211);
    let gbs = ni(v, "goldBars");
    let ad_str = if gbs > 0 { format!("{} (+{} GB)", fmt_num(ni(v, "adena")), gbs) } else { fmt_num(ni(v, "adena")) };
    draw_ttf(&mut img, true, 14.0, 48, 212, &ad_str, GOLD);

    let inst_id = ni(v, "instanceId");
    let town = v["town"].as_str().unwrap_or("?");
    let loc_txt = if inst_id > 0 { format!("Інста #{} · {}", inst_id, town) } else { town.to_string() };
    draw_ttf_right(&mut img, false, 13.0, w as i64 - 22, 213, &format!("Паті: {}/9 · {}", ni(v, "partySize"), truncate_ttf(font_reg(), 13.0, &loc_txt, 250.0)), MUTED);

    let exp_hr = short_count(ni(v, "expPerHr"));
    let ad_hr = short_count(ni(v, "adenaPerHr"));
    draw_ttf(&mut img, false, 12.0, 22, 238, &format!("Швидкість: {} EXP/г  ·  {} Adena/г", exp_hr, ad_hr), CYAN);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 22, 238, &format!("Моби: {} · Смерті: {}", ni(v, "kills"), ni(v, "deaths")), MUTED);

    png(&img)
}

/// 2. Full Character Status Card (640x590).
pub fn status_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let w = 640u32;
    let h = 590u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 86, PANEL, GOLD_DIM);
    let wpn_icon = match v["weaponIcon"].as_str().unwrap_or("") {
        "" => "weapon_small_sword_i00",
        s => s,
    };
    draw_icon_framed(&mut img, icons, wpn_icon, 24, 24, 62, GOLD);

    let name = v["name"].as_str().unwrap_or("harley");
    let lvl = ni(v, "level");
    let cls = pretty_class(v["class"].as_str().unwrap_or(""));
    draw_ttf(&mut img, true, 22.0, 98, 22, name, GOLD);
    draw_ttf(&mut img, false, 15.0, 98, 49, &format!("Lv.{} · {}", lvl, cls), TEXT);

    let wpn_name = v["weaponName"].as_str().unwrap_or("");
    let wpn_mana = ni(v, "weaponMana");
    let wpn_sub = if wpn_mana >= 0 { format!("{} (Shadow: {}m)", wpn_name, wpn_mana) } else { wpn_name.to_string() };
    if !wpn_sub.is_empty() {
        let sub_col = if wpn_mana >= 0 { AMBER } else { MUTED };
        draw_ttf(&mut img, false, 12.0, 98, 70, &truncate_ttf(font_reg(), 12.0, &wpn_sub, 340.0), sub_col);
    }

    let (st_txt, st_fg, st_bg, st_bd) = status_badge(v);
    let tw = measure_ttf(font_bold(), 12.0, st_txt).ceil() as i64 + 16;
    draw_pill(&mut img, w as i64 - 24 - tw, 24, st_txt, st_fg, st_bg, st_bd);
    let br = ni(v, "combatRating");
    if br > 0 {
        let rank = ni(v, "ratingRank");
        let br_txt = if rank > 0 { format!("БР {} · #{}", fmt_num(br), rank) } else { format!("БР {}", fmt_num(br)) };
        draw_ttf_right(&mut img, true, 15.0, w as i64 - 24, 56, &br_txt, GOLD);
    }

    let cp = ni(v, "cp");
    let max_cp = ni(v, "maxCp").max(1);
    let hp = ni(v, "hp");
    let max_hp = ni(v, "maxHp").max(1);
    let mp = ni(v, "mp");
    let max_mp = ni(v, "maxMp").max(1);
    let exp_pct = v["expPct"].as_f64().unwrap_or(0.0);

    draw_panel(&mut img, 12, 108, w - 24, 130, PANEL, BORDER);
    draw_bar(&mut img, 24, 118, w - 48, 24, (cp as f64 * 100.0) / max_cp as f64, CP_ORANGE, "CP", &format!("{} / {}", fmt_num(cp), fmt_num(max_cp)));
    draw_bar(&mut img, 24, 147, w - 48, 24, (hp as f64 * 100.0) / max_hp as f64, HP_RED, "HP", &format!("{} / {}", fmt_num(hp), fmt_num(max_hp)));
    draw_bar(&mut img, 24, 176, w - 48, 24, (mp as f64 * 100.0) / max_mp as f64, MP_BLUE, "MP", &format!("{} / {}", fmt_num(mp), fmt_num(max_mp)));
    draw_bar(&mut img, 24, 205, w - 48, 24, exp_pct, EXP_VIOLET, "EXP", &format!("{:.2}% · ETA {}", exp_pct, fmt_duration(ni(v, "etaSec"))));

    let col_w = (w - 36) / 2;
    draw_panel(&mut img, 12, 248, col_w, 174, PANEL, BORDER);
    draw_panel(&mut img, 24 + col_w as i64, 248, col_w, 174, PANEL, BORDER);

    draw_ttf(&mut img, true, 13.0, 24, 258, "ФІЗИЧНІ ХАРАКТЕРИСТИКИ", GOLD);
    let phys = [
        ("Фіз. Атака (P.Atk)", fmt_num(ni(v, "pAtk"))),
        ("Фіз. Захист (P.Def)", fmt_num(ni(v, "pDef"))),
        ("Швидкість атаки", fmt_num(ni(v, "pAtkSpd"))),
        ("Точність", fmt_num(ni(v, "accuracy"))),
        ("Крит. удар", fmt_num(ni(v, "crit"))),
    ];
    for (i, (lbl, val)) in phys.iter().enumerate() {
        let ry = 285 + i as i64 * 26;
        draw_ttf(&mut img, false, 13.0, 24, ry, lbl, MUTED);
        draw_ttf_right(&mut img, true, 14.0, 12 + col_w as i64 - 14, ry, val, TEXT);
    }

    let rx = 24 + col_w as i64;
    draw_ttf(&mut img, true, 13.0, rx + 12, 258, "МАГІЯ І РУХ", CYAN);
    let mag = [
        ("Маг. Атака (M.Atk)", fmt_num(ni(v, "mAtk"))),
        ("Маг. Захист (M.Def)", fmt_num(ni(v, "mDef"))),
        ("Швидкість касту", fmt_num(ni(v, "mAtkSpd"))),
        ("Ухилення", fmt_num(ni(v, "evasion"))),
        ("Швидкість бігу", fmt_num(ni(v, "speed"))),
    ];
    for (i, (lbl, val)) in mag.iter().enumerate() {
        let ry = 285 + i as i64 * 26;
        draw_ttf(&mut img, false, 13.0, rx + 12, ry, lbl, MUTED);
        draw_ttf_right(&mut img, true, 14.0, rx + col_w as i64 - 14, ry, val, TEXT);
    }

    // Target + Telemetry strip
    draw_panel(&mut img, 12, 432, w - 24, 52, PANEL, BORDER);
    let tname = v["targetName"].as_str().unwrap_or("");
    if tname.is_empty() {
        draw_ttf(&mut img, false, 13.0, 24, 449, "Ціль: немає активного таргета", MUTED);
    } else {
        let tchamp = v["targetChampion"].as_bool() == Some(true);
        let tlbl = if tchamp { format!("[CHAMP] {} (Lv.{})", tname, ni(v, "targetLevel")) } else { format!("{} (Lv.{})", tname, ni(v, "targetLevel")) };
        draw_bar(&mut img, 24, 444, 340, 26, ni(v, "targetHpPct") as f64, if tchamp { AMBER } else { HP_RED }, &truncate_ttf(font_bold(), 12.0, &tlbl, 250.0), &format!("{}%", ni(v, "targetHpPct")));
    }
    draw_ttf_right(&mut img, true, 12.0, w as i64 - 24, 439, &format!("{} EXP/г · {} Ad/г", short_count(ni(v, "expPerHr")), short_count(ni(v, "adenaPerHr"))), CYAN);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 460, &format!("Кіл: {} · См: {} · Сесія: {}", ni(v, "kills"), ni(v, "deaths"), fmt_duration(ni(v, "sessionSec"))), MUTED);

    // Footer resources & location
    draw_panel(&mut img, 12, 494, w - 24, 84, PANEL, BORDER);
    let adena_icon = icon_or_placeholder(icons, "etc_adena_i00", 24);
    imageops::overlay(&mut img, &adena_icon, 24, 504);
    let gbs = ni(v, "goldBars");
    let ad_line = if gbs > 0 { format!("{} Adena ({} GB)", fmt_num(ni(v, "adena")), gbs) } else { format!("{} Adena", fmt_num(ni(v, "adena"))) };
    draw_ttf(&mut img, true, 16.0, 56, 506, &ad_line, GOLD);

    let load = ni(v, "load");
    let max_load = ni(v, "maxLoad").max(1);
    let load_pct = (load * 100) / max_load;
    draw_ttf_right(&mut img, true, 13.0, w as i64 - 24, 507, &format!("SP: {} · Слоти: {}/{} · Вага: {}%", fmt_num(ni(v, "sp")), ni(v, "invSlots"), ni(v, "invLimit").max(80), load_pct), TEXT);

    let inst_id = ni(v, "instanceId");
    let town = v["town"].as_str().unwrap_or("?");
    let loc_txt = if inst_id > 0 {
        format!("Локація: {} · Інстанс #{} ({}, {}, {})", town, inst_id, ni(v, "x"), ni(v, "y"), ni(v, "z"))
    } else {
        format!("Локація: {} ({}, {}, {})", town, ni(v, "x"), ni(v, "y"), ni(v, "z"))
    };
    draw_ttf(&mut img, false, 13.0, 24, 542, &truncate_ttf(font_reg(), 13.0, &loc_txt, 460.0), MUTED);
    draw_ttf_right(&mut img, true, 13.0, w as i64 - 24, 542, &format!("Паті: {}/9", ni(v, "partySize")), CYAN);

    png(&img)
}

/// 3. 8-column Inventory Grid with category/sort/search bar and grade borders.
pub fn grid(icons: &Icons, items: &[Value], first_index: usize, page: i64, pages: i64, total: i64, adena: i64, filter_label: &str) -> Vec<u8> {
    let rows = ((items.len() as u32) + COLS - 1).max(COLS) / COLS;
    let grid_w = COLS * (CELL + GAP) + GAP;
    let top_h = 48u32;
    let w = grid_w + 16;
    let h = top_h + rows * (CELL + GAP) + GAP + 8;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 8, 8, grid_w, 36, PANEL, GOLD_DIM);
    let title = if filter_label.is_empty() {
        format!("СУМКА · {}/{} · {} шт.", page + 1, pages, total)
    } else {
        format!("СУМКА [{}] · {}/{} · {} шт.", filter_label, page + 1, pages, total)
    };
    draw_ttf(&mut img, true, 13.0, 16, 19, &truncate_ttf(font_bold(), 13.0, &title, 360.0), GOLD);
    if adena > 0 {
        let ad_txt = short_count(adena);
        let tw = measure_ttf(font_bold(), 13.0, &ad_txt).ceil() as i64;
        let ad_icon = icon_or_placeholder(icons, "etc_adena_i00", 20);
        imageops::overlay(&mut img, &ad_icon, w as i64 - 22 - tw - 24, 16);
        draw_ttf_right(&mut img, true, 13.0, w as i64 - 16, 19, &ad_txt, GOLD);
    }

    for slot in 0..(rows * COLS) {
        let x = 8 + (GAP + (slot % COLS) * (CELL + GAP)) as i64;
        let y = top_h as i64 + (GAP + (slot / COLS) * (CELL + GAP)) as i64;
        draw_panel(&mut img, x, y, CELL, CELL, CARD, BORDER);

        let Some(it) = items.get(slot as usize) else { continue };
        let icon = icon_or_placeholder(icons, it["icon"].as_str().unwrap_or(""), CELL);
        imageops::overlay(&mut img, &icon, x, y);

        let equipped = it["equipped"].as_bool() == Some(true);
        let grade = it["grade"].as_str().unwrap_or("NONE");
        let bcol = if equipped { GOLD } else { grade_color(grade) };
        stroke_rect(&mut img, x, y, CELL, CELL, if equipped { 2 } else { 1 }, bcol);

        let idx_str = (first_index + slot as usize).to_string();
        draw_ttf(&mut img, true, 12.0, x + 4, y + 3, &idx_str, Rgba([235, 225, 145, 255]));

        let enchant = ni(it, "enchant");
        if enchant > 0 {
            draw_ttf_right(&mut img, true, 13.0, x + CELL as i64 - 4, y + 3, &format!("+{}", enchant), GREEN);
        }
        let count = ni(it, "count");
        if count > 1 {
            draw_ttf_right(&mut img, true, 13.0, x + CELL as i64 - 4, y + CELL as i64 - 16, &short_count(count), TEXT);
        }
    }
    png(&img)
}

/// 4. Equipped Items Card (2 columns).
pub fn equipment_card(icons: &Icons, items: &[Value]) -> Vec<u8> {
    let w = 640u32;
    let rows = ((items.len() + 1) / 2).max(1);
    let card_h = 66u32;
    let card_gap = 8u32;
    let header_h = 56u32;
    let h = header_h + (rows as u32) * (card_h + card_gap) + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 36, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 21, &format!("ЕКІПІРУВАННЯ · {} ПРЕДМЕТІВ", items.len()), GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 23, "Натисни номер щоб змінити", MUTED);

    if items.is_empty() {
        draw_panel(&mut img, 12, 56, w - 24, card_h, PANEL, BORDER);
        draw_ttf(&mut img, false, 15.0, 24, 79, "На персонажі зараз нічого не вдягнено", MUTED);
        return png(&img);
    }

    let card_w = (w - 32) / 2;
    for (idx, it) in items.iter().enumerate() {
        let col = (idx % 2) as i64;
        let row = (idx / 2) as i64;
        let cx = 12 + col * (card_w as i64 + 8);
        let cy = header_h as i64 + row * (card_h as i64 + card_gap as i64);

        draw_panel(&mut img, cx, cy, card_w, card_h, CARD, BORDER);
        draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), cx + 9, cy + 9, 48, GOLD);
        fill_rect(&mut img, cx + 9, cy + 9, 20, 16, Rgba([14, 17, 23, 220]));
        draw_ttf(&mut img, true, 11.0, cx + 12, cy + 10, &(idx + 1).to_string(), GOLD);

        let tx = cx + 66;
        let max_tw = (card_w as f32) - 80.0;
        let name = it["name"].as_str().unwrap_or("?");
        let enchant = ni(it, "enchant");
        let full_name = if enchant > 0 { format!("{} +{}", name, enchant) } else { name.to_string() };
        draw_ttf(&mut img, true, 13.0, tx, cy + 12, &truncate_ttf(font_bold(), 13.0, &full_name, max_tw), if enchant > 0 { GREEN } else { TEXT });

        let slot = pretty_slot(it["slot"].as_str().unwrap_or(""));
        let mana = ni(it, "shadowMana");
        draw_ttf(&mut img, false, 12.0, tx, cy + 36, slot, MUTED);
        if mana >= 0 {
            draw_ttf_right(&mut img, true, 12.0, cx + card_w as i64 - 10, cy + 36, &format!("Shadow {}m", mana), AMBER);
        }
    }

    png(&img)
}

/// 4b. Visual L2 Paperdoll Card (620x470).
pub fn paperdoll_card(icons: &Icons, eq: &Value, st: &Value) -> Vec<u8> {
    let w = 620u32;
    let h = 470u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    let cname = st["name"].as_str().unwrap_or("Character");
    draw_ttf(&mut img, true, 16.0, 24, 22, &format!("КУКЛА · {}", cname), GOLD);
    draw_ttf_right(&mut img, false, 13.0, w as i64 - 24, 24, &format!("Lv.{} · P.Atk {} · P.Def {}", ni(st, "level"), ni(st, "pAtk"), ni(st, "pDef")), TEXT);

    // Center silhouette backdrop
    draw_panel(&mut img, 140, 64, 340, 392, PANEL, BORDER);
    // Subtle character armor-stand outline
    draw_circle_outline(&mut img, 310, 128, 28, Rgba([58, 70, 96, 255]));
    draw_panel(&mut img, 270, 162, 80, 118, Rgba([20, 24, 34, 255]), Rgba([58, 70, 96, 255]));
    draw_panel(&mut img, 276, 286, 30, 110, Rgba([20, 24, 34, 255]), Rgba([58, 70, 96, 255]));
    draw_panel(&mut img, 314, 286, 30, 110, Rgba([20, 24, 34, 255]), Rgba([58, 70, 96, 255]));

    let items = eq["items"].as_array().cloned().unwrap_or_default();

    // Slot coordinates (x, y, label, slot keys)
    let slots: Vec<(i64, i64, &str, Vec<&str>)> = vec![
        (280, 74, "Шолом", vec!["HEAD"]),
        (164, 74, "Акс.", vec!["HAIR", "HAIR2", "HAIRALL"]),
        (396, 74, "Сорочка", vec!["UNDERWEAR"]),
        (164, 152, "Зброя", vec!["R_HAND", "LR_HAND"]),
        (396, 152, "Щит", vec!["L_HAND"]),
        (280, 152, "Броня", vec!["CHEST", "FULL_ARMOR"]),
        (280, 230, "Поножі", vec!["LEGS"]),
        (164, 230, "Рукав.", vec!["GLOVES"]),
        (396, 230, "Чоботи", vec!["FEET"]),
        (280, 314, "Намисто", vec!["NECK"]),
        (164, 314, "Сережка", vec!["L_EAR", "R_EAR", "LR_EAR"]),
        (396, 314, "Сережка", vec!["R_EAR", "L_EAR", "LR_EAR"]),
        (164, 384, "Кільце", vec!["L_FINGER", "R_FINGER", "LR_FINGER"]),
        (396, 384, "Кільце", vec!["R_FINGER", "L_FINGER", "LR_FINGER"]),
    ];

    let mut used_indices = std::collections::HashSet::new();
    for (sx, sy, lbl, keys) in slots {
        draw_panel(&mut img, sx, sy, 60, 60, TRACK, BORDER);
        // Find first matching item not yet assigned (so 2 rings / 2 earrings fill distinct boxes)
        let picked = items.iter().enumerate().find(|(idx, it)| {
            !used_indices.contains(idx) && keys.contains(&it["slot"].as_str().unwrap_or(""))
        });
        if let Some((idx, it)) = picked {
            used_indices.insert(idx);
            let grade = it["grade"].as_str().unwrap_or("NONE");
            draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), sx + 2, sy + 2, 56, grade_color(grade));
            fill_rect(&mut img, sx + 2, sy + 2, 18, 15, Rgba([14, 17, 23, 220]));
            draw_ttf(&mut img, true, 11.0, sx + 5, sy + 3, &(idx + 1).to_string(), GOLD);
            let ench = ni(it, "enchant");
            if ench > 0 {
                draw_ttf_right(&mut img, true, 12.0, sx + 57, sy + 4, &format!("+{}", ench), GREEN);
            }
        } else {
            draw_ttf(&mut img, false, 10.0, sx + 6, sy + 24, lbl, MUTED);
        }
    }

    // Left / right summary strips
    draw_panel(&mut img, 12, 64, 118, 392, PANEL, BORDER);
    draw_ttf(&mut img, true, 12.0, 22, 74, "АТАКА", GOLD);
    let left_stats = [
        ("P.Atk", fmt_num(ni(st, "pAtk"))),
        ("M.Atk", fmt_num(ni(st, "mAtk"))),
        ("AtkSpd", fmt_num(ni(st, "pAtkSpd"))),
        ("CastSpd", fmt_num(ni(st, "mAtkSpd"))),
        ("Crit", fmt_num(ni(st, "crit"))),
        ("Acc", fmt_num(ni(st, "accuracy"))),
    ];
    for (i, (k, val)) in left_stats.iter().enumerate() {
        let y = 104 + i as i64 * 48;
        draw_ttf(&mut img, false, 11.0, 22, y, k, MUTED);
        draw_ttf(&mut img, true, 14.0, 22, y + 15, val, TEXT);
    }

    draw_panel(&mut img, 490, 64, 118, 392, PANEL, BORDER);
    draw_ttf(&mut img, true, 12.0, 500, 74, "ЗАХИСТ", CYAN);
    let right_stats = [
        ("P.Def", fmt_num(ni(st, "pDef"))),
        ("M.Def", fmt_num(ni(st, "mDef"))),
        ("Evas", fmt_num(ni(st, "evasion"))),
        ("Speed", fmt_num(ni(st, "speed"))),
        ("MaxHP", fmt_num(ni(st, "maxHp"))),
        ("MaxMP", fmt_num(ni(st, "maxMp"))),
    ];
    for (i, (k, val)) in right_stats.iter().enumerate() {
        let y = 104 + i as i64 * 48;
        draw_ttf(&mut img, false, 11.0, 500, y, k, MUTED);
        draw_ttf(&mut img, true, 14.0, 500, y + 15, val, TEXT);
    }

    png(&img)
}

/// 5. Party Members Card.
pub fn party_card(icons: &Icons, members: &[Value], target_size: i64) -> Vec<u8> {
    let w = 640u32;
    let rows = members.len().max(1);
    let row_h = 62u32;
    let row_gap = 8u32;
    let header_h = 56u32;
    let h = header_h + (rows as u32) * (row_h + row_gap) + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 36, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 21, &format!("СКЛАД ПАТІ · {} / 9 (ціль: {})", members.len(), target_size), GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 23, "Живий статус групи", MUTED);

    if members.is_empty() {
        draw_panel(&mut img, 12, 56, w - 24, row_h, PANEL, BORDER);
        draw_ttf(&mut img, false, 15.0, 24, 78, "Персонаж зараз не перебуває в паті", MUTED);
        return png(&img);
    }

    let _ = icons;
    for (idx, m) in members.iter().enumerate() {
        let ry = header_h as i64 + (idx as i64) * (row_h as i64 + row_gap as i64);
        let leader = m["leader"].as_bool() == Some(true);
        let dead = m["dead"].as_bool() == Some(true);
        let is_bot = m["isBot"].as_bool() == Some(true);
        let healer = m["healer"].as_bool() == Some(true);

        draw_panel(&mut img, 12, ry, w - 24, row_h, CARD, if leader { GOLD_DIM } else { BORDER });

        let tag_x = 24;
        let next_x = if leader {
            let pw = draw_pill(&mut img, tag_x, ry + 11, "ЛІДЕР", GOLD, Rgba([54, 44, 22, 255]), GOLD_DIM);
            tag_x + pw as i64 + 8
        } else if healer {
            let pw = draw_pill(&mut img, tag_x, ry + 11, "ХІЛ", GREEN, Rgba([18, 48, 36, 255]), GREEN);
            tag_x + pw as i64 + 8
        } else if is_bot {
            let pw = draw_pill(&mut img, tag_x, ry + 11, "BOT", CYAN, Rgba([20, 42, 62, 255]), CYAN);
            tag_x + pw as i64 + 8
        } else {
            let pw = draw_pill(&mut img, tag_x, ry + 11, "ГРАВЕЦЬ", GREEN, Rgba([18, 48, 36, 255]), GREEN);
            tag_x + pw as i64 + 8
        };

        let name = m["name"].as_str().unwrap_or("?");
        let cls = pretty_class(m["class"].as_str().unwrap_or(""));
        let lvl = ni(m, "level");
        draw_ttf(&mut img, true, 15.0, next_x, ry + 11, &truncate_ttf(font_bold(), 15.0, name, 200.0), if leader { GOLD } else { TEXT });
        let sub = if dead { format!("Lv.{} · {} · МЕРТВИЙ", lvl, cls) } else { format!("Lv.{} · {}", lvl, cls) };
        draw_ttf(&mut img, false, 12.0, 24, ry + 38, &truncate_ttf(font_reg(), 12.0, &sub, 290.0), if dead { RED } else { MUTED });

        let hp_pct = ni(m, "hpPct").clamp(0, 100);
        let mp_pct = ni(m, "mpPct").clamp(0, 100);
        let hp_col = if dead || hp_pct < 30 {
            HP_RED
        } else if hp_pct < 65 {
            AMBER
        } else {
            Rgba([46, 168, 108, 255])
        };
        let bx = 344i64;
        let bw = w - 368;
        draw_bar(&mut img, bx, ry + 10, bw, 19, hp_pct as f64, hp_col, "HP", &format!("{}%", hp_pct));
        draw_bar(&mut img, bx, ry + 34, bw, 19, mp_pct as f64, MP_BLUE, "MP", &format!("{}%", mp_pct));
    }

    png(&img)
}

/// 6. Skills Card with AUTO badge for skills in AutoUse rotation.
pub fn skills_card(icons: &Icons, skills: &[Value], tab: &str, page: usize, pages: usize, total: usize) -> Vec<u8> {
    let w = 640u32;
    let rows = ((skills.len() + 1) / 2).max(1);
    let card_h = 54u32;
    let card_gap = 6u32;
    let header_h = 56u32;
    let h = header_h + (rows as u32) * (card_h + card_gap) + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let title = match tab {
        "pas" => "ПАСИВНІ СКІЛИ",
        "buf" => "ПАСИВНІ БАФИ",
        _ => "АКТИВНІ СКІЛИ",
    };
    draw_panel(&mut img, 12, 12, w - 24, 36, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 21, &format!("{} · {} шт.", title, total), GOLD);
    draw_ttf_right(&mut img, false, 13.0, w as i64 - 24, 22, &format!("Стор. {}/{}", page + 1, pages), TEXT);

    if skills.is_empty() {
        draw_panel(&mut img, 12, 56, w - 24, card_h, PANEL, BORDER);
        draw_ttf(&mut img, false, 15.0, 24, 74, "У цій категорії поки немає скілів", MUTED);
        return png(&img);
    }

    let card_w = (w - 32) / 2;
    for (idx, sk) in skills.iter().enumerate() {
        let col = (idx % 2) as i64;
        let row = (idx / 2) as i64;
        let cx = 12 + col * (card_w as i64 + 8);
        let cy = header_h as i64 + row * (card_h as i64 + card_gap as i64);
        let auto_use = sk["autoUse"].as_bool() == Some(true);

        draw_panel(&mut img, cx, cy, card_w, card_h, CARD, if auto_use { CYAN } else { BORDER });
        let mut icon_name = sk["icon"].as_str().unwrap_or("").to_string();
        if icon_name.is_empty() {
            icon_name = format!("skill{:04}", ni(sk, "id"));
        }
        draw_icon_framed(&mut img, icons, &icon_name, cx + 8, cy + 8, 38, if auto_use { CYAN } else { BORDER });

        let lv_txt = format!("Lv.{}", ni(sk, "level"));
        let lv_w = measure_ttf(font_bold(), 12.0, &lv_txt).ceil() as f32 + 16.0;
        let name = sk["name"].as_str().unwrap_or("?");
        let max_nw = (card_w as f32) - 62.0 - lv_w;
        draw_ttf(&mut img, true, 13.0, cx + 54, cy + 10, &truncate_ttf(font_bold(), 13.0, name, max_nw), TEXT);

        let sub = if auto_use {
            format!("AUTO · MP {}", ni(sk, "mpConsume"))
        } else if ni(sk, "mpConsume") > 0 {
            format!("MP {}", ni(sk, "mpConsume"))
        } else {
            String::new()
        };
        if !sub.is_empty() {
            draw_ttf(&mut img, false, 11.0, cx + 54, cy + 31, &sub, if auto_use { CYAN } else { MUTED });
        }

        draw_pill(&mut img, cx + card_w as i64 - 8 - lv_w as i64, cy + 16, &lv_txt, GOLD, Rgba([44, 38, 24, 255]), GOLD_DIM);
    }

    png(&img)
}

/// 7. Single Item Tooltip Card (540x172).
pub fn single(icons: &Icons, it: &Value) -> Vec<u8> {
    let w = 540u32;
    let h = 172u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let grade = it["grade"].as_str().unwrap_or("NONE");
    draw_panel(&mut img, 10, 10, w - 20, h - 20, PANEL, GOLD_DIM);
    let equipped = it["equipped"].as_bool() == Some(true);
    draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), 24, 34, 100, if equipped { GOLD } else { grade_color(grade) });

    let tx = 140i64;
    let max_tw = (w as f32) - 160.0;
    let name = it["name"].as_str().unwrap_or("?");
    let enchant = ni(it, "enchant");
    let full = if enchant > 0 { format!("{} +{}", name, enchant) } else { name.to_string() };
    draw_ttf(&mut img, true, 18.0, tx, 26, &truncate_ttf(font_bold(), 18.0, &full, max_tw), GOLD);

    let kind = match it["type"].as_str().unwrap_or("etc") {
        "weapon" | "armor" => pretty_slot(it["slot"].as_str().unwrap_or("")),
        _ => "Предмет / Витратний",
    };
    draw_ttf(&mut img, false, 13.0, tx, 56, &format!("Тип: {} · Грейд: {} · ID: {}", kind, grade, ni(it, "itemId")), MUTED);
    draw_ttf(&mut img, false, 14.0, tx, 80, &format!("Кількість: {}  ·  Продаж: {} Adena", fmt_num(ni(it, "count")), fmt_num(ni(it, "sellPrice"))), TEXT);

    let mut bx = tx;
    if equipped {
        let pw = draw_pill(&mut img, bx, 114, "ВДЯГНЕНО", GREEN, Rgba([18, 48, 36, 255]), GREEN);
        bx += pw as i64 + 8;
    }
    let mana = ni(it, "shadowMana");
    if mana >= 0 {
        draw_pill(&mut img, bx, 114, &format!("Shadow мана: {}m", mana), AMBER, Rgba([58, 44, 20, 255]), AMBER);
    }

    png(&img)
}

/// 8. Tactical 2500u Mini-Radar Card (660x440).
pub fn radar_card(v: &Value) -> Vec<u8> {
    let w = 660u32;
    let h = 440u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let self_obj = &v["self"];
    let range = ni(v, "range").max(500) as f32;
    let town = self_obj["town"].as_str().unwrap_or("?");
    let inst_id = ni(self_obj, "instanceId");

    draw_panel(&mut img, 12, 12, w - 24, 38, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, &format!("ТАКТИЧНИЙ РАДАР · {}", self_obj["name"].as_str().unwrap_or("?")), GOLD);
    let loc_str = if inst_id > 0 { format!("Інста #{} · {} ({}, {})", inst_id, town, ni(self_obj, "x"), ni(self_obj, "y")) } else { format!("{} ({}, {})", town, ni(self_obj, "x"), ni(self_obj, "y")) };
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 24, &truncate_ttf(font_reg(), 12.0, &loc_str, 340.0), MUTED);

    // Radar scope left
    let r_box = 368u32;
    draw_panel(&mut img, 12, 60, r_box, r_box, TRACK, BORDER);
    let cx = 12 + (r_box as i64) / 2;
    let cy = 60 + (r_box as i64) / 2;
    let rad = 166.0f32;

    // Crosshairs & rings
    for i in 1..=3 {
        draw_circle_outline(&mut img, cx, cy, (rad * (i as f32 / 3.0)).round() as i64, Rgba([34, 43, 58, 255]));
    }
    draw_line(&mut img, cx as f32 - rad, cy as f32, cx as f32 + rad, cy as f32, Rgba([34, 43, 58, 255]), 1.0);
    draw_line(&mut img, cx as f32, cy as f32 - rad, cx as f32, cy as f32 + rad, Rgba([34, 43, 58, 255]), 1.0);
    draw_ttf(&mut img, true, 11.0, cx - 4, cy - rad as i64 - 14, "N", MUTED);
    draw_ttf(&mut img, true, 11.0, cx - 4, cy + rad as i64 + 3, "S", MUTED);
    draw_ttf(&mut img, true, 11.0, cx - rad as i64 - 12, cy - 6, "W", MUTED);
    draw_ttf(&mut img, true, 11.0, cx + rad as i64 + 4, cy - 6, "E", MUTED);

    let plot = |dx: i64, dy: i64| -> (i64, i64) {
        let sx = (cx as f32 + (dx as f32 / range) * rad).clamp(20.0, 12.0 + r_box as f32 - 8.0);
        let sy = (cy as f32 + (dy as f32 / range) * rad).clamp(68.0, 60.0 + r_box as f32 - 8.0);
        (sx.round() as i64, sy.round() as i64)
    };

    if let Some(drops) = v["drops"].as_array() {
        for d in drops {
            let (px, py) = plot(ni(d, "dx"), ni(d, "dy"));
            draw_circle_filled(&mut img, px, py, 2, CYAN);
        }
    }
    if let Some(mobs) = v["mobs"].as_array() {
        for m in mobs {
            let (px, py) = plot(ni(m, "dx"), ni(m, "dy"));
            if m["champ"].as_bool() == Some(true) {
                draw_diamond(&mut img, px, py, 5, AMBER);
            } else {
                draw_circle_filled(&mut img, px, py, 3, RED);
            }
        }
    }
    if let Some(players) = v["players"].as_array() {
        for pl in players {
            let (px, py) = plot(ni(pl, "dx"), ni(pl, "dy"));
            draw_circle_filled(&mut img, px, py, 4, GREEN);
        }
    }
    if let Some(party) = v["party"].as_array() {
        for pm in party {
            let (px, py) = plot(ni(pm, "dx"), ni(pm, "dy"));
            draw_circle_filled(&mut img, px, py, 4, MP_BLUE);
            stroke_rect(&mut img, px - 4, py - 4, 9, 9, 1, CYAN);
        }
    }

    // Target line
    if let Some(tgt) = v["target"].as_object() {
        let dx = tgt.get("dx").and_then(|x| x.as_i64()).unwrap_or(0);
        let dy = tgt.get("dy").and_then(|x| x.as_i64()).unwrap_or(0);
        let (tx, ty) = plot(dx, dy);
        draw_line(&mut img, cx as f32, cy as f32, tx as f32, ty as f32, GOLD, 1.5);
        draw_circle_outline(&mut img, tx, ty, 7, GOLD);
    }

    // Self marker
    draw_circle_filled(&mut img, cx, cy, 5, GOLD);
    draw_circle_outline(&mut img, cx, cy, 8, TEXT);

    // Right info panel
    let rx = 390i64;
    let rw = w - 402;
    draw_panel(&mut img, rx, 60, rw, 130, PANEL, BORDER);
    draw_ttf(&mut img, true, 13.0, rx + 12, 72, "ПОТОЧНА ЦІЛЬ", GOLD);
    if v["target"].is_object() {
        let t = &v["target"];
        let tname = t["name"].as_str().unwrap_or("?");
        let champ = t["champ"].as_bool() == Some(true);
        draw_ttf(&mut img, true, 14.0, rx + 12, 98, &truncate_ttf(font_bold(), 14.0, tname, rw as f32 - 24.0), if champ { AMBER } else { TEXT });
        draw_ttf(&mut img, false, 12.0, rx + 12, 120, &format!("Lv.{}{}", ni(t, "level"), if champ { " · CHAMPION" } else { "" }), MUTED);
        draw_bar(&mut img, rx + 12, 146, rw - 24, 24, ni(t, "hpPct") as f64, if champ { AMBER } else { HP_RED }, "HP", &format!("{}%", ni(t, "hpPct")));
    } else {
        draw_ttf(&mut img, false, 13.0, rx + 12, 110, "Немає активного таргета", MUTED);
    }

    // Legend & Counts
    draw_panel(&mut img, rx, 200, rw, 228, PANEL, BORDER);
    draw_ttf(&mut img, true, 13.0, rx + 12, 212, "ОБ'ЄКТИ В РАДІУСІ", CYAN);
    let cnt = &v["counts"];
    let legend = [
        (RED, "Моби", ni(cnt, "mobs")),
        (AMBER, "Чемпіони", ni(cnt, "champs")),
        (MP_BLUE, "Паті", ni(cnt, "party")),
        (GREEN, "Гравці", ni(cnt, "players")),
        (CYAN, "Дроп на землі", ni(cnt, "drops")),
    ];
    for (i, (col, lbl, num)) in legend.iter().enumerate() {
        let ly = 246 + i as i64 * 34;
        draw_circle_filled(&mut img, rx + 20, ly + 8, 5, *col);
        draw_ttf(&mut img, false, 13.0, rx + 34, ly, lbl, TEXT);
        draw_ttf_right(&mut img, true, 14.0, rx + rw as i64 - 14, ly, &num.to_string(), GOLD);
    }

    png(&img)
}

/// 9. Farm Telemetry & Analytics PNG Charts Card (660x570).
pub fn analytics_card(icons: &Icons, v: &Value, st: &Value) -> Vec<u8> {
    let w = 660u32;
    let h = 570u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let win = v["window"].as_str().unwrap_or("1h");
    let cname = st["name"].as_str().unwrap_or("harley");
    draw_panel(&mut img, 12, 12, w - 24, 38, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, &format!("АНАЛІТИКА ФАРМУ · {} [{}]", cname, win.to_uppercase()), GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 24, &format!("Сесія: {}", fmt_duration(ni(v, "durationSec"))), MUTED);

    // 4 KPI Cards
    let kw = (w - 48) / 4;
    let kpis = [
        ("EXP / ГОД", short_count(ni(v, "expPerHr")), EXP_VIOLET),
        ("ADENA / ГОД", short_count(ni(v, "adenaPerHr")), GOLD),
        ("МОБІВ / ГОД", format!("{} ({} вб.)", ni(v, "killsPerHr"), ni(v, "kills")), GREEN),
        ("ETA ДО LVL", fmt_duration(ni(v, "etaSec")), CYAN),
    ];
    for (i, (lbl, val, col)) in kpis.iter().enumerate() {
        let kx = 12 + (i as i64) * (kw as i64 + 8);
        draw_panel(&mut img, kx, 60, kw, 62, PANEL, BORDER);
        draw_ttf(&mut img, true, 11.0, kx + 10, 70, lbl, MUTED);
        draw_ttf(&mut img, true, 16.0, kx + 10, 92, &truncate_ttf(font_bold(), 16.0, val, kw as f32 - 18.0), *col);
    }

    // Dual Charts
    let series = v["series"].as_array().cloned().unwrap_or_default();
    let draw_chart = |img: &mut RgbaImage, y0: i64, title: &str, key: &str, col: Rgba<u8>| {
        draw_panel(img, 12, y0, w - 24, 150, PANEL, BORDER);
        draw_ttf(img, true, 13.0, 24, y0 + 10, title, col);
        let gx = 24i64;
        let gy = y0 + 34;
        let gw = (w - 48) as f32;
        let gh = 102.0f32;
        draw_panel(img, gx, gy, w - 48, 104, TRACK, BORDER);
        for r in 1..=3 {
            let ly = gy as f32 + gh * (r as f32 / 4.0);
            draw_line(img, gx as f32, ly, gx as f32 + gw, ly, Rgba([28, 34, 46, 255]), 1.0);
        }
        if series.is_empty() {
            draw_ttf(img, false, 12.0, gx + 12, gy + 42, "Збір даних телеметрії (оновлюється щохвилини)...", MUTED);
            return;
        }
        let vals: Vec<f64> = series.iter().map(|s| s[key].as_i64().unwrap_or(0).max(0) as f64).collect();
        let max_v = vals.iter().cloned().fold(1.0_f64, f64::max);
        draw_ttf_right(img, true, 11.0, w as i64 - 24, y0 + 12, &format!("Пік: {}/г", short_count(max_v as i64)), MUTED);
        if vals.len() == 1 {
            let py = gy as f32 + gh * 0.5;
            draw_line(img, gx as f32 + 4.0, py, gx as f32 + gw - 4.0, py, col, 2.0);
            return;
        }
        let n_pts = vals.len();
        for i in 0..(n_pts - 1) {
            let x0 = gx as f32 + 6.0 + (i as f32 / (n_pts - 1) as f32) * (gw - 12.0);
            let x1 = gx as f32 + 6.0 + ((i + 1) as f32 / (n_pts - 1) as f32) * (gw - 12.0);
            let y_0 = gy as f32 + gh - 6.0 - ((vals[i] / max_v) as f32) * (gh - 14.0);
            let y_1 = gy as f32 + gh - 6.0 - ((vals[i + 1] / max_v) as f32) * (gh - 14.0);
            draw_line(img, x0, y_0, x1, y_1, col, 2.2);
        }
    };

    draw_chart(&mut img, 132, "ШВИДКІСТЬ ДОСВІДУ (EXP / ГОД)", "expPerHr", EXP_VIOLET);
    draw_chart(&mut img, 292, "ДОХІД АДЕНИ (ADENA / ГОД)", "adenaPerHr", GOLD);

    // Top Loot Strip
    draw_panel(&mut img, 12, 452, w - 24, 106, PANEL, BORDER);
    draw_ttf(&mut img, true, 13.0, 24, 462, &format!("ТОП ДРОП СЕСІЇ (+{} EXP · {} Adena)", short_count(ni(v, "expGained")), short_count(ni(v, "adenaGained"))), GOLD);
    let loot = v["topLoot"].as_array().cloned().unwrap_or_default();
    if loot.is_empty() {
        draw_ttf(&mut img, false, 13.0, 24, 502, "Поки не зафіксовано дропу за цю сесію", MUTED);
    } else {
        for (i, l) in loot.iter().take(9).enumerate() {
            let lx = 24 + (i as i64) * 68;
            let ly = 488i64;
            draw_icon_framed(&mut img, icons, l["icon"].as_str().unwrap_or(""), lx, ly, 54, BORDER);
            draw_ttf_right(&mut img, true, 12.0, lx + 51, ly + 37, &short_count(ni(l, "count")), TEXT);
        }
    }

    png(&img)
}

/// 10. Farm & AutoPlay Control Card (640x430).
pub fn farm_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let w = 640u32;
    let h = 430u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let paused = v["paused"].as_bool() == Some(true);
    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, "КЕРУВАННЯ ФАРМОМ І AUTOPLAY", GOLD);
    let (bt, fg, bg, bd) = if paused { ("ПАУЗА", AMBER, Rgba([58, 44, 20, 255]), AMBER) } else { ("АКТИВНО", GREEN, Rgba([18, 48, 36, 255]), GREEN) };
    let pw = measure_ttf(font_bold(), 12.0, bt).ceil() as i64 + 16;
    draw_pill(&mut img, w as i64 - 24 - pw, 21, bt, fg, bg, bd);

    // Keeper Config Panel
    draw_panel(&mut img, 12, 62, (w - 32) / 2, 176, PANEL, BORDER);
    let lw = (w - 32) / 2;
    draw_ttf(&mut img, true, 13.0, 24, 72, "AUTOOFFLINE KEEPER", GOLD);
    let mode = v["mode"].as_str().unwrap_or("auto");
    let room = ni(v, "prefRoom");
    let diff = v["prefDiff"].as_str().unwrap_or("auto");
    let tier = ni(v, "prefTier");
    let keeper_rows = [
        ("Режим", mode.to_uppercase()),
        ("Кімната інсти", if room == 0 { "Авто".into() } else { format!("Lv.{}", room) }),
        ("Складність", if diff == "mega_hard" { "MEGA HARD".into() } else { diff.to_uppercase() }),
        ("Відкр. спот", if tier < 0 { "Авто".into() } else { format!("Tier {}", tier) }),
        ("Розмір паті", format!("{}/9", ni(v, "targetPartySize"))),
    ];
    for (i, (k, val)) in keeper_rows.iter().enumerate() {
        let ry = 102 + i as i64 * 26;
        draw_ttf(&mut img, false, 12.0, 24, ry, k, MUTED);
        draw_ttf_right(&mut img, true, 13.0, 12 + lw as i64 - 14, ry, val, TEXT);
    }

    // AutoPlay Settings Panel
    let rx = 20 + lw as i64;
    draw_panel(&mut img, rx, 62, lw, 176, PANEL, BORDER);
    draw_ttf(&mut img, true, 13.0, rx + 12, 72, "AUTOPLAY & AUTOUSE", CYAN);
    let on_off = |b: bool| if b { "ON".to_string() } else { "OFF".to_string() };
    let nt = match ni(v, "nextTargetMode") {
        0 => "Будь-яка ціль",
        1 => "Монстри",
        2 => "Гравці",
        _ => "НПС",
    };
    let ap_rows = [
        ("AutoPlay", on_off(v["autoPlaying"].as_bool() == Some(true))),
        ("Підбір луту", on_off(v["pickup"].as_bool() == Some(true))),
        ("Дистанція", if v["shortRange"].as_bool() == Some(true) { "Близька".into() } else { "Далека".into() }),
        ("Не рухатись", on_off(v["noMove"].as_bool() == Some(true))),
        ("Повага до споту", on_off(v["respectful"].as_bool() == Some(true))),
        ("AutoPotion HP", format!("{}% ({})", ni(v, "autoPotionPercent"), nt)),
    ];
    for (i, (k, val)) in ap_rows.iter().enumerate() {
        let ry = 100 + i as i64 * 22;
        draw_ttf(&mut img, false, 12.0, rx + 12, ry, k, MUTED);
        draw_ttf_right(&mut img, true, 13.0, rx + lw as i64 - 14, ry, val, TEXT);
    }

    // AutoUse Skills Panel
    draw_panel(&mut img, 12, 248, w - 24, 170, PANEL, BORDER);
    draw_ttf(&mut img, true, 13.0, 24, 258, "СКІЛИ В АВТО-РОТАЦІЇ (включай/вимикай у вкладці Скіли)", GOLD);
    let askills = v["autoSkills"].as_array().cloned().unwrap_or_default();
    if askills.is_empty() {
        draw_ttf(&mut img, false, 13.0, 24, 300, "Жодного активного скіла не додано до авто-ротації (тільки автоатака)", MUTED);
    } else {
        for (i, s) in askills.iter().take(10).enumerate() {
            let sx = 24 + (i as i64 % 5) * 120;
            let sy = 290 + (i as i64 / 5) * 58;
            draw_icon_framed(&mut img, icons, s["icon"].as_str().unwrap_or(""), sx, sy, 42, CYAN);
            draw_ttf(&mut img, false, 11.0, sx + 48, sy + 14, &truncate_ttf(font_reg(), 11.0, s["name"].as_str().unwrap_or("?"), 68.0), TEXT);
        }
    }
    let inst_id = ni(v, "instanceId");
    let town = v["town"].as_str().unwrap_or("?");
    draw_ttf(&mut img, false, 12.0, 24, 392, &format!("Зараз: {} {}", town, if inst_id > 0 { format!("(Інста #{})", inst_id) } else { "(Відкритий світ)".into() }), MUTED);

    png(&img)
}

/// 11. Buffs Card (Active Buffs + PassiveBuffManager Groups).
pub fn buffs_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let active = v["active"].as_array().cloned().unwrap_or_default();
    let groups = v["groups"].as_array().cloned().unwrap_or_default();
    let act_rows = ((active.len() + 7) / 8).max(1) as u32;
    let w = 640u32;
    let act_h = 42 + act_rows * 60;
    let grp_h = (groups.len() as u32) * 52 + 46;
    let h = 62 + act_h + grp_h + 16;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 38, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, &format!("АКТИВНІ ТА ПАСИВНІ БАФИ ({} актив.)", active.len()), GOLD);
    let berserk = v["berserk"].as_bool() == Some(true);
    let btxt = if berserk { "BERSERK ON" } else { "BERSERK OFF" };
    let bcol = if berserk { GREEN } else { MUTED };
    let bw = measure_ttf(font_bold(), 12.0, btxt).ceil() as i64 + 16;
    draw_pill(&mut img, w as i64 - 24 - bw, 20, btxt, bcol, CARD, bcol);

    // Active buffs grid
    draw_panel(&mut img, 12, 60, w - 24, act_h, PANEL, BORDER);
    draw_ttf(&mut img, true, 12.0, 24, 70, "АКТИВНІ БАФИ НА ПЕРСОНАЖІ", CYAN);
    if active.is_empty() {
        draw_ttf(&mut img, false, 13.0, 24, 98, "Немає тимчасових бафів (усі базові бафи активні пасивно!)", MUTED);
    } else {
        for (i, b) in active.iter().take(24).enumerate() {
            let bx = 24 + (i as i64 % 8) * 74;
            let by = 94 + (i as i64 / 8) * 58;
            draw_icon_framed(&mut img, icons, b["icon"].as_str().unwrap_or(""), bx, by, 44, BORDER);
            let sec = ni(b, "timeSec");
            let ttxt = if sec >= 60 { format!("{}m", sec / 60) } else { format!("{}s", sec) };
            draw_ttf_right(&mut img, true, 11.0, bx + 42, by + 30, &ttxt, GOLD);
        }
    }

    // Passive Exclusive Groups
    let gy0 = 60 + act_h as i64 + 10;
    draw_panel(&mut img, 12, gy0, w - 24, grp_h, PANEL, BORDER);
    draw_ttf(&mut img, true, 12.0, 24, gy0 + 10, "ЕКСКЛЮЗИВНІ ПАСИВНІ ГРУПИ (1 на групу)", GOLD);
    for (i, g) in groups.iter().enumerate() {
        let ry = gy0 + 36 + (i as i64) * 50;
        draw_panel(&mut img, 22, ry, w - 44, 44, CARD, BORDER);
        draw_ttf(&mut img, false, 12.0, 32, ry + 14, &truncate_ttf(font_reg(), 12.0, g["title"].as_str().unwrap_or(""), 250.0), MUTED);
        if let Some(opts) = g["options"].as_array() {
            if let Some(act) = opts.iter().find(|o| o["active"].as_bool() == Some(true)) {
                draw_icon_framed(&mut img, icons, act["icon"].as_str().unwrap_or(""), 310, ry + 6, 32, GREEN);
                draw_ttf(&mut img, true, 13.0, 350, ry + 14, act["label"].as_str().unwrap_or("?"), GREEN);
            } else {
                draw_ttf(&mut img, false, 12.0, 310, ry + 14, "Не обрано", AMBER);
            }
        }
    }

    png(&img)
}

/// 12. Gear & Consumables Shop Card (640xauto).
pub fn shop_card(icons: &Icons, v: &Value, page: usize) -> Vec<u8> {
    let all = v["items"].as_array().cloned().unwrap_or_default();
    let cat = v["cat"].as_str().unwrap_or("consume");
    let grade = v["grade"].as_str().unwrap_or("ALL");
    let slice = if cat == "consume" {
        let per_page = 10usize;
        &all[(page * per_page).min(all.len())..((page + 1) * per_page).min(all.len())]
    } else {
        &all[..all.len().min(10)]
    };
    let rows = ((slice.len() + 1) / 2).max(1) as u32;
    let w = 640u32;
    let h = 68 + rows * 68 + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let cat_title = match cat {
        "weapon" => "ЗБРОЯ",
        "armor" => "БРОНЯ (1 ШТ)",
        "sets" => "СЕТИ БРОНІ",
        "jewel" => "БІЖУТЕРІЯ",
        _ => "ВИТРАТНІ",
    };
    let hdr_title = if cat == "consume" {
        format!("МАГАЗИН · {}", cat_title)
    } else {
        format!("МАГАЗИН · {} [{}]", cat_title, grade)
    };
    let adena = ni(v, "adena");
    draw_panel(&mut img, 12, 12, w - 24, 42, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 24, &hdr_title, GOLD);
    draw_ttf_right(&mut img, true, 14.0, w as i64 - 24, 24, &format!("Adena: {} · GB: {}", short_count(adena), ni(v, "goldBars")), TEXT);

    if slice.is_empty() {
        draw_panel(&mut img, 12, 64, w - 24, 58, PANEL, BORDER);
        draw_ttf(&mut img, false, 13.0, 24, 84, "У цій категорії / грейді товарів немає", MUTED);
        return png(&img);
    }

    let cw = (w - 32) / 2;
    for (idx, it) in slice.iter().enumerate() {
        let col = (idx % 2) as i64;
        let row = (idx / 2) as i64;
        let cx = 12 + col * (cw as i64 + 8);
        let cy = 64 + row * 68;
        let gr = it["grade"].as_str().unwrap_or("NONE");
        let pack_price = ni(it, "packPrice");
        let afford = it["canAfford"].as_bool().unwrap_or(adena >= pack_price);
        draw_panel(&mut img, cx, cy, cw, 62, if afford { CARD } else { PANEL }, BORDER);
        draw_icon_framed_dim(&mut img, icons, it["icon"].as_str().unwrap_or(""), cx + 8, cy + 7, 48, grade_color(gr), !afford);
        draw_ttf(
            &mut img,
            true,
            12.0,
            cx + 64,
            cy + 9,
            &truncate_ttf(font_bold(), 12.0, it["name"].as_str().unwrap_or("?"), cw as f32 - 74.0),
            if afford { TEXT } else { MUTED },
        );
        let p_str = if cat == "sets" {
            format!("{} ({}шт)", short_count(pack_price), ni(it, "packCount"))
        } else if ni(it, "packCount") > 1 {
            format!("x{}: {} Ad", ni(it, "packCount"), fmt_num(pack_price))
        } else {
            format!("{} Adena", fmt_num(pack_price))
        };
        draw_ttf(&mut img, false, 12.0, cx + 64, cy + 31, &p_str, if afford { GOLD } else { RED });
        let right_lbl = if cat == "sets" {
            format!("{}/{}", ni(it, "owned"), ni(it, "packCount"))
        } else {
            format!("Є: {}", short_count(ni(it, "owned")))
        };
        draw_ttf_right(&mut img, false, 11.0, cx + cw as i64 - 10, cy + 44, &right_lbl, MUTED);
    }

    png(&img)
}

/// Weapon Upgrade Forge Card (NG -> D -> C) for Telegram chat.
pub fn upgrade_card(icons: &Icons, v: &Value, selected_obj_id: Option<i64>) -> Vec<u8> {
    let weapons = v["weapons"].as_array().cloned().unwrap_or_default();
    let sel = selected_obj_id
        .and_then(|id| weapons.iter().find(|w| ni(w, "objId") == id))
        .or_else(|| weapons.first());
    let w = 640u32;
    let list_rows = weapons.len().clamp(1, 6) as u32;
    let h = 216 + list_rows * 44 + 16;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let adena = ni(v, "adena");
    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, "КУЗНЯ ПОКРАЩЕННЯ ЗБРОЇ (NG -> D -> C)", GOLD);
    draw_ttf_right(&mut img, true, 13.0, w as i64 - 24, 24, &format!("Adena: {}", short_count(adena)), TEXT);

    draw_panel(&mut img, 12, 62, w - 24, 140, PANEL, BORDER);
    if let Some(cur) = sel {
        let cur_gr = cur["grade"].as_str().unwrap_or("NG");
        let cur_name = cur["name"].as_str().unwrap_or("?");
        draw_icon_framed(&mut img, icons, cur["icon"].as_str().unwrap_or(""), 28, 76, 64, grade_color(cur_gr));
        draw_ttf(&mut img, true, 13.0, 28, 148, &truncate_ttf(font_bold(), 13.0, cur_name, 220.0), TEXT);
        draw_ttf(
            &mut img,
            false,
            11.0,
            28,
            168,
            &format!("[{}] P.Atk {} · M.Atk {}", cur_gr, ni(cur, "pAtk"), ni(cur, "mAtk")),
            MUTED,
        );

        let nx = &cur["next"];
        if nx.is_object() {
            let afford = cur["canAfford"].as_bool().unwrap_or(false);
            let cost = ni(cur, "cost");
            let nx_gr = nx["grade"].as_str().unwrap_or("NG");
            let nx_name = nx["name"].as_str().unwrap_or("?");
            let arrow_col = if afford { GREEN } else { MUTED };
            draw_ttf(&mut img, true, 22.0, 276, 94, "===>", arrow_col);
            draw_ttf(&mut img, true, 12.0, 258, 126, &format!("{} Adena", short_count(cost)), if afford { GOLD } else { RED });

            draw_icon_framed_dim(&mut img, icons, nx["icon"].as_str().unwrap_or(""), 390, 76, 64, grade_color(nx_gr), !afford);
            draw_ttf(&mut img, true, 13.0, 390, 148, &truncate_ttf(font_bold(), 13.0, nx_name, 220.0), if afford { TEXT } else { MUTED });
            let dp = ni(nx, "pAtk") - ni(cur, "pAtk");
            let dm = ni(nx, "mAtk") - ni(cur, "mAtk");
            draw_ttf(
                &mut img,
                false,
                11.0,
                390,
                168,
                &format!("[{}] P.Atk {} ({:+}) · M.Atk {} ({:+})", nx_gr, ni(nx, "pAtk"), dp, ni(nx, "mAtk"), dm),
                if afford { GREEN } else { MUTED },
            );
        } else {
            let reason = cur["reason"].as_str().unwrap_or("Максимальний рівень");
            draw_ttf(&mut img, false, 13.0, 270, 100, &truncate_ttf(font_reg(), 13.0, reason, 340.0), AMBER);
        }
    } else {
        draw_ttf(&mut img, false, 14.0, 24, 122, "У сумці немає зброї", MUTED);
    }

    let y0 = 212i64;
    if weapons.is_empty() {
        draw_panel(&mut img, 12, y0, w - 24, 40, PANEL, BORDER);
        draw_ttf(&mut img, false, 13.0, 24, y0 + 12, "Зброя відсутня", MUTED);
    } else {
        for (i, it) in weapons.iter().take(6).enumerate() {
            let ry = y0 + (i as i64) * 44;
            let active = sel.map(|s| ni(s, "objId") == ni(it, "objId")).unwrap_or(false);
            draw_panel(&mut img, 12, ry, w - 24, 40, CARD, if active { GOLD } else { BORDER });
            draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), 20, ry + 4, 32, grade_color(it["grade"].as_str().unwrap_or("")));
            draw_ttf(&mut img, true, 13.0, 62, ry + 11, &truncate_ttf(font_bold(), 13.0, it["name"].as_str().unwrap_or("?"), 340.0), TEXT);
            let st_txt = if it["next"].is_object() {
                format!("-> {} ({})", it["next"]["grade"].as_str().unwrap_or("?"), short_count(ni(it, "cost")))
            } else {
                format!("[{}] MAX/B+", it["grade"].as_str().unwrap_or("?"))
            };
            let st_col = if it["next"].is_object() {
                if it["canAfford"].as_bool() == Some(true) { GREEN } else { RED }
            } else { MUTED };
            draw_ttf_right(&mut img, true, 12.0, w as i64 - 24, ry + 12, &st_txt, st_col);
        }
    }

    png(&img)
}

/// 13. Enchant Workbench & Outcome Cards.
pub fn enchant_card(icons: &Icons, v: &Value, selected_item: Option<&Value>) -> Vec<u8> {
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let scrolls = v["scrolls"].as_array().cloned().unwrap_or_default();
    let w = 640u32;
    let list_rows = items.len().clamp(1, 8) as u32;
    let h = 156 + list_rows * 44 + 16;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, "МАЙСТЕРНЯ ЗАТОЧКИ", GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 24, &format!("Предм: {} · Скроли: {}", items.len(), scrolls.len()), MUTED);

    draw_panel(&mut img, 12, 62, w - 24, 78, PANEL, BORDER);
    if let Some(sel) = selected_item {
        draw_icon_framed(&mut img, icons, sel["icon"].as_str().unwrap_or(""), 24, 71, 60, GOLD);
        let name = sel["name"].as_str().unwrap_or("?");
        let ench = ni(sel, "enchant");
        draw_ttf(&mut img, true, 16.0, 96, 75, &format!("{} +{}", name, ench), GREEN);
        draw_ttf(&mut img, false, 13.0, 96, 102, &format!("Грейд: {} · Обери скрол нижче", sel["grade"].as_str().unwrap_or("?")), MUTED);
    } else {
        draw_ttf(&mut img, false, 14.0, 24, 90, "Обери предмет зі списку нижче для заточки", TEXT);
    }

    let y0 = 150i64;
    if items.is_empty() {
        draw_panel(&mut img, 12, y0, w - 24, 40, PANEL, BORDER);
        draw_ttf(&mut img, false, 13.0, 24, y0 + 12, "Немає предметів для заточки в сумці", MUTED);
    } else {
        for (i, it) in items.iter().take(8).enumerate() {
            let ry = y0 + (i as i64) * 44;
            draw_panel(&mut img, 12, ry, w - 24, 40, CARD, BORDER);
            draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), 20, ry + 4, 32, grade_color(it["grade"].as_str().unwrap_or("")));
            draw_ttf(&mut img, true, 13.0, 62, ry + 11, &format!("{}. {}", i + 1, truncate_ttf(font_bold(), 13.0, it["name"].as_str().unwrap_or("?"), 360.0)), TEXT);
            draw_ttf_right(&mut img, true, 13.0, w as i64 - 24, ry + 11, &format!("+{} [{}]", ni(it, "enchant"), it["grade"].as_str().unwrap_or("?")), GREEN);
        }
    }

    png(&img)
}

pub fn enchant_result_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let w = 560u32;
    let h = 180u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let res = v["result"].as_str().unwrap_or("ERROR");
    let (title, accent) = match res {
        "SUCCESS" => ("УСПІШНА ЗАТОЧКА!", GREEN),
        "SAFE_FAIL" => ("НЕВДАЧА (БЕЗПЕЧНА)", AMBER),
        "BLESSED_FAIL" => ("НЕВДАЧА (BLESSED -> +0)", CYAN),
        "CRYSTALLIZED" => ("КРИСТАЛІЗАЦІЯ!", RED),
        _ => ("ПОМИЛКА", RED),
    };
    draw_panel(&mut img, 12, 12, w - 24, h - 24, PANEL, accent);
    draw_icon_framed(&mut img, icons, v["itemIcon"].as_str().unwrap_or(""), 28, 40, 100, accent);

    draw_ttf(&mut img, true, 20.0, 148, 34, title, accent);
    draw_ttf(&mut img, true, 15.0, 148, 68, &truncate_ttf(font_bold(), 15.0, v["itemName"].as_str().unwrap_or("?"), 380.0), TEXT);
    let sub = if res == "CRYSTALLIZED" {
        format!("Отримано кристалів: {} · Залишилось скролів: {}", ni(v, "crystals"), ni(v, "scrollsLeft"))
    } else {
        format!("Було +{}  ->  Стало +{} · Скролів: {}", ni(v, "oldEnchant"), ni(v, "newEnchant"), ni(v, "scrollsLeft"))
    };
    draw_ttf(&mut img, false, 14.0, 148, 102, &sub, GOLD);

    png(&img)
}

/// 14. Raid Boss Tracker Card.
pub fn raidboss_card(v: &Value, filter: &str) -> Vec<u8> {
    let bosses = v["bosses"].as_array().cloned().unwrap_or_default();
    let rows = bosses.len().clamp(1, 16) as u32;
    let w = 640u32;
    let h = 68 + rows * 34 + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, &format!("РЕЙД БОСИ [{}] · {} шт.", filter.to_uppercase(), ni(v, "total")), GOLD);
    draw_ttf_right(&mut img, false, 13.0, w as i64 - 24, 24, &format!("Стор. {}/{}", ni(v, "page") + 1, ni(v, "pages")), TEXT);

    if bosses.is_empty() {
        draw_panel(&mut img, 12, 62, w - 24, 34, PANEL, BORDER);
        draw_ttf(&mut img, false, 13.0, 24, 71, "Босів за цим фільтром не знайдено", MUTED);
        return png(&img);
    }

    for (i, b) in bosses.iter().take(16).enumerate() {
        let ry = 62 + (i as i64) * 34;
        let alive = b["status"].as_str() == Some("ALIVE");
        draw_panel(&mut img, 12, ry, w - 24, 30, if i % 2 == 0 { CARD } else { PANEL }, BORDER);
        draw_ttf(&mut img, true, 12.0, 22, ry + 7, &format!("Lv.{}", ni(b, "level")), GOLD);
        draw_ttf(&mut img, true, 13.0, 74, ry + 7, &truncate_ttf(font_bold(), 13.0, b["name"].as_str().unwrap_or("?"), 280.0), TEXT);
        draw_ttf(&mut img, false, 11.0, 366, ry + 8, &truncate_ttf(font_reg(), 11.0, b["town"].as_str().unwrap_or(""), 120.0), MUTED);
        let st_txt = if alive {
            format!("ЖИВИЙ ({}%)", ni(b, "hpPct"))
        } else {
            format!("РЕСП {}", fmt_duration(ni(b, "respawnMs") / 1000))
        };
        draw_ttf_right(&mut img, true, 12.0, w as i64 - 22, ry + 7, &st_txt, if alive { GREEN } else { RED });
    }

    png(&img)
}

/// 15. Server Admin Dashboard Card.
pub fn admin_card(v: &Value) -> Vec<u8> {
    let players = v["players"].as_array().cloned().unwrap_or_default();
    let rows = players.len().clamp(1, 10) as u32;
    let w = 640u32;
    let h = 210 + rows * 30 + 16;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 40, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 22, "СЕРВЕРНИЙ ДАШБОРД · INTERLUDE", GOLD);
    draw_ttf_right(&mut img, true, 13.0, w as i64 - 24, 24, &format!("Аптайм: {}", fmt_duration(ni(v, "uptimeSec"))), CYAN);

    let kw = (w - 48) / 4;
    let kpis = [
        ("ГРАВЦІ", ni(v, "onlineReal").to_string(), GREEN),
        ("ОФФЛАЙН ФАРМ", ni(v, "offlinePlay").to_string(), CYAN),
        ("AI БОТИ", ni(v, "aiBots").to_string(), AMBER),
        ("ВСЬОГО", ni(v, "totalOnline").to_string(), GOLD),
    ];
    for (i, (lbl, val, col)) in kpis.iter().enumerate() {
        let kx = 12 + (i as i64) * (kw as i64 + 8);
        draw_panel(&mut img, kx, 62, kw, 58, PANEL, BORDER);
        draw_ttf(&mut img, true, 11.0, kx + 10, 72, lbl, MUTED);
        draw_ttf(&mut img, true, 18.0, kx + 10, 92, val, *col);
    }

    // JVM Heap Bar
    let used = ni(v, "heapUsedMb");
    let max_m = ni(v, "heapMaxMb").max(1);
    draw_panel(&mut img, 12, 130, w - 24, 62, PANEL, BORDER);
    draw_bar(&mut img, 24, 140, w - 48, 22, (used as f64 * 100.0) / max_m as f64, MP_BLUE, "JVM RAM", &format!("{} / {} MB", used, max_m));
    draw_ttf(&mut img, false, 12.0, 24, 170, &format!("CPU ядер: {}  ·  Load Avg: {:.2}", ni(v, "cpus"), v["loadAvg"].as_f64().unwrap_or(0.0)), MUTED);

    // Online Players List
    let y0 = 202i64;
    draw_ttf(&mut img, true, 12.0, 16, y0 - 2, "АКТИВНІ ПЕРСОНАЖІ ОНЛАЙН", GOLD);
    if players.is_empty() {
        draw_panel(&mut img, 12, y0 + 18, w - 24, 30, PANEL, BORDER);
        draw_ttf(&mut img, false, 12.0, 24, y0 + 26, "Наразі живих / offline-play гравців немає (лише AI-боти)", MUTED);
    } else {
        for (i, pl) in players.iter().take(10).enumerate() {
            let ry = y0 + 18 + (i as i64) * 30;
            draw_panel(&mut img, 12, ry, w - 24, 26, if i % 2 == 0 { CARD } else { PANEL }, BORDER);
            draw_ttf(&mut img, true, 12.0, 22, ry + 6, pl["name"].as_str().unwrap_or("?"), TEXT);
            draw_ttf(&mut img, false, 12.0, 170, ry + 6, &format!("Lv.{} {}", ni(pl, "level"), pretty_class(pl["class"].as_str().unwrap_or(""))), MUTED);
            let mode = if pl["dead"].as_bool() == Some(true) { "DEAD" } else if pl["offlinePlay"].as_bool() == Some(true) { "OFFPLAY" } else { "ONLINE" };
            draw_ttf_right(&mut img, true, 11.0, w as i64 - 22, ry + 6, &format!("{} · {}", pl["town"].as_str().unwrap_or(""), mode), CYAN);
        }
    }

    png(&img)
}

/// 16. Celebratory Level Up Card (560x180).
#[allow(dead_code)]
pub fn levelup_card(icons: &Icons, ev: &Value) -> Vec<u8> {
    let w = 560u32;
    let h = 180u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, h - 24, PANEL, GOLD);
    draw_icon_framed(&mut img, icons, "etc_ancient_crown_i00", 28, 40, 100, GOLD);

    let cname = ev["char"].as_str().unwrap_or("harley");
    let old_l = ni(ev, "oldLevel");
    let new_l = ni(ev, "newLevel");
    draw_ttf(&mut img, true, 22.0, 148, 32, "LEVEL UP!", GOLD);
    draw_ttf(&mut img, true, 18.0, 148, 68, &format!("{} досяг Lv.{} (було {})", cname, new_l, old_l), GREEN);
    let sub = if ev["classReady"].as_bool() == Some(true) {
        "Доступна зміна професії прямо в боті!"
    } else {
        "Усі доступні скіли вивчено автоматично"
    };
    draw_ttf(&mut img, false, 14.0, 148, 106, sub, if ev["classReady"].as_bool() == Some(true) { CYAN } else { TEXT });

    png(&img)
}

/// 17. Multi-Character Roster Card (up to 3 simultaneous hero slots, 640x360).
pub fn roster_card(icons: &Icons, v: &Value) -> Vec<u8> {
    let w = 640u32;
    let h = 360u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    let chars = v["chars"].as_array().cloned().unwrap_or_default();
    let max_slots = ni(v, "maxSlots").max(3);

    draw_panel(&mut img, 12, 12, w - 24, 42, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 16.0, 24, 23, &format!("МОЇ ГЕРОЇ · {} / {} СЛОТИ", chars.len(), max_slots), GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 25, "Усі персонажі качаються незалежно 24/7", MUTED);

    let cw = (w - 40) / 3;
    for slot in 0..3 {
        let sx = 12 + (slot as i64) * (cw as i64 + 8);
        let sy = 64i64;
        let ch = chars.get(slot);
        if let Some(c) = ch {
            let dead = c["dead"].as_bool() == Some(true);
            let paused = c["paused"].as_bool() == Some(true);
            let inst_id = ni(c, "instanceId");
            let bd = if dead { RED } else if paused { AMBER } else { GOLD_DIM };
            draw_panel(&mut img, sx, sy, cw, 282, PANEL, bd);

            let wpn = c["weaponIcon"].as_str().unwrap_or("weapon_small_sword_i00");
            draw_icon_framed(&mut img, icons, wpn, sx + 12, sy + 12, 48, GOLD);
            draw_ttf(&mut img, true, 15.0, sx + 68, sy + 14, &truncate_ttf(font_bold(), 15.0, c["name"].as_str().unwrap_or("?"), cw as f32 - 78.0), GOLD);
            draw_ttf(&mut img, false, 12.0, sx + 68, sy + 36, &format!("Lv.{}", ni(c, "level")), TEXT);

            let cls = pretty_class(c["class"].as_str().unwrap_or(""));
            draw_ttf(&mut img, false, 11.0, sx + 12, sy + 68, &truncate_ttf(font_reg(), 11.0, &cls, cw as f32 - 24.0), MUTED);

            let (st_t, st_fg, st_bg, st_bd) = if c["online"].as_bool() != Some(true) {
                ("ОФЛАЙН", MUTED, CARD, BORDER)
            } else if dead {
                ("МЕРТВИЙ", RED, Rgba([58, 22, 28, 255]), RED)
            } else if paused {
                ("ПАУЗА", AMBER, Rgba([58, 44, 20, 255]), AMBER)
            } else if inst_id > 0 {
                ("ІНСТА", GREEN, Rgba([18, 48, 36, 255]), GREEN)
            } else {
                ("КАЧ", CYAN, Rgba([20, 42, 62, 255]), CYAN)
            };
            draw_pill(&mut img, sx + 12, sy + 88, st_t, st_fg, st_bg, st_bd);
            if c["classReady"].as_bool() == Some(true) {
                draw_pill(&mut img, sx + 96, sy + 88, "ПРОФА!", GREEN, Rgba([18, 48, 36, 255]), GREEN);
            }

            let hp = ni(c, "hp");
            let mhp = ni(c, "maxHp").max(1);
            let mp = ni(c, "mp");
            let mmp = ni(c, "maxMp").max(1);
            let exp_pct = c["expPct"].as_f64().unwrap_or(0.0);
            draw_bar(&mut img, sx + 12, sy + 122, cw - 24, 19, (hp as f64 * 100.0) / mhp as f64, HP_RED, "HP", &format!("{}%", (hp * 100) / mhp));
            draw_bar(&mut img, sx + 12, sy + 146, cw - 24, 19, (mp as f64 * 100.0) / mmp as f64, MP_BLUE, "MP", &format!("{}%", (mp * 100) / mmp));
            draw_bar(&mut img, sx + 12, sy + 170, cw - 24, 19, exp_pct, EXP_VIOLET, "EXP", &format!("{:.1}%", exp_pct));

            draw_ttf(&mut img, true, 13.0, sx + 12, sy + 204, &format!("{} Adena", short_count(ni(c, "adena"))), GOLD);
            draw_ttf(&mut img, false, 11.0, sx + 12, sy + 228, &truncate_ttf(font_reg(), 11.0, c["town"].as_str().unwrap_or("?"), cw as f32 - 24.0), CYAN);
            draw_ttf(&mut img, false, 11.0, sx + 12, sy + 250, &format!("Вбито: {} · {}", ni(c, "kills"), c["farmMode"].as_str().unwrap_or("auto").to_uppercase()), MUTED);
        } else {
            draw_panel(&mut img, sx, sy, cw, 282, TRACK, BORDER);
            draw_circle_outline(&mut img, sx + cw as i64 / 2, sy + 110, 26, BORDER);
            draw_ttf(&mut img, true, 24.0, sx + cw as i64 / 2 - 9, sy + 96, "+", GOLD_DIM);
            draw_ttf(&mut img, true, 13.0, sx + 38, sy + 154, "ВІЛЬНИЙ СЛОТ", MUTED);
            draw_ttf(&mut img, false, 11.0, sx + 26, sy + 178, "Створи нового героя", BORDER);
        }
    }

    png(&img)
}

/// 18. Visual Starter Class Selection Card (640x430) covering all 9 L2 Interlude starter classes.
pub fn create_class_card(icons: &Icons) -> Vec<u8> {
    let w = 640u32;
    let h = 430u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 42, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 16.0, 24, 23, "СТВОРЕННЯ ПЕРСОНАЖА · КРОК 1: ОБЕРИ КЛАС", GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 25, "Бонус: 25k Adena + соски + банки", GREEN);

    let classes = [
        (0, "Human Fighter", "Лицар / Лучник / Дагер", "weapon_long_sword_i00", CYAN),
        (10, "Human Mystic", "Маг (Сорк / Некр) / Хіл", "weapon_apprentices_staff_i00", MP_BLUE),
        (18, "Elven Fighter", "Св. Лицар / Сільвер Рейндж", "weapon_elven_sword_i00", GREEN),
        (25, "Elven Mystic", "Спілсінгер / Оракл (Хіл)", "weapon_staff_of_mana_i00", CYAN),
        (31, "Dark Fighter", "Блейддансер / ФР / АВ", "weapon_crimson_sword_i00", RED),
        (38, "Dark Mystic", "СХ (Спелхаулер) / СЕ", "weapon_conjure_staff_i00", EXP_VIOLET),
        (44, "Orc Fighter", "Дестроєр / Тірант", "weapon_two_handed_sword_i00", AMBER),
        (49, "Orc Mystic", "Оверлорд / Варкраєр", "weapon_mace_of_prayer_i00", AMBER),
        (53, "Dwarf Fighter", "Спойлер / Крафтер", "weapon_war_axe_i00", GOLD),
    ];

    let cw = (w - 40) / 3;
    let ch = 110u32;
    for (idx, (_, name, role, icon, col)) in classes.iter().enumerate() {
        let cx = 12 + (idx as i64 % 3) * (cw as i64 + 8);
        let cy = 64 + (idx as i64 / 3) * (ch as i64 + 8);
        draw_panel(&mut img, cx, cy, cw, ch, CARD, BORDER);
        draw_icon_framed(&mut img, icons, icon, cx + 10, cy + 12, 46, *col);
        draw_ttf(&mut img, true, 12.0, cx + 64, cy + 14, &format!("{}. {}", idx + 1, name), GOLD);
        draw_ttf(&mut img, false, 11.0, cx + 10, cy + 68, &truncate_ttf(font_reg(), 11.0, role, cw as f32 - 20.0), TEXT);
        draw_ttf(&mut img, false, 10.0, cx + 64, cy + 36, "Lv.1 · Стартовий сет", MUTED);
    }

    png(&img)
}

/// 19. Visual Location Picker Card (640x430): Farm Instances vs Open World Spots.
pub fn location_picker_card(icons: &Icons, level: i64, char_name: &str) -> Vec<u8> {
    let w = 640u32;
    let h = 430u32;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 42, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 23, &format!("ОБЕРИ ЛОКАЦІЮ ДЛЯ КАЧУ · {} (Lv.{})", char_name, level), GOLD);
    draw_ttf_right(&mut img, false, 12.0, w as i64 - 24, 25, "Підсвічено рекомендовані споти", GREEN);

    let cw = (w - 32) / 2;
    // Left: Farm Instances
    draw_panel(&mut img, 12, 64, cw, 354, PANEL, BORDER);
    draw_icon_framed(&mut img, icons, "etc_nobless_teleport_coupon_i00", 22, 74, 28, GOLD_DIM);
    draw_ttf(&mut img, true, 13.0, 58, 80, "FARM INSTANCES (30 хв, дроп сосок)", GOLD);

    let all_rooms = [
        (5, "Lv.5 · Wilds (1-7)", 1..=7),
        (10, "Lv.10 · Outskirts (8-12)", 8..=12),
        (15, "Lv.15 · Borderlands (13-17)", 13..=17),
        (20, "Lv.20 · Gludio (18-22)", 18..=22),
        (25, "Lv.25 · Dion (23-27)", 23..=27),
        (30, "Lv.30 · Cruma (28-32)", 28..=32),
        (35, "Lv.35 · Execution (33-37)", 33..=37),
        (40, "Lv.40 · Hardin (38-42)", 38..=42),
        (45, "Lv.45 · Alligator (43-47)", 43..=47),
        (50, "Lv.50 · Enchanted (48-52)", 48..=52),
        (55, "Lv.55 · Forsaken (53-57)", 53..=57),
        (60, "Lv.60 · Valley (58-62)", 58..=62),
        (65, "Lv.65 · Saints (63-67)", 63..=67),
        (70, "Lv.70 · Hot Springs (68-72)", 68..=72),
        (75, "Lv.75 · Ketra/Varka (73-77)", 73..=77),
        (80, "Lv.80 · Endgame (78-82)", 78..=85),
    ];
    let rooms: Vec<_> = all_rooms
        .iter()
        .filter(|(r, _, _)| (*r - level).abs() <= 15)
        .take(7)
        .collect();
    for (i, (r, lbl, rng)) in rooms.iter().enumerate() {
        let ry = 114 + (i as i64) * 41;
        let rec = rng.contains(&level);
        draw_panel(&mut img, 22, ry, cw - 20, 35, CARD, if rec { GREEN } else { BORDER });
        draw_ttf(&mut img, true, 12.0, 32, ry + 9, lbl, if rec { GREEN } else { TEXT });
        if rec {
            draw_ttf_right(&mut img, true, 10.0, 12 + cw as i64 - 18, ry + 11, &format!("РЕК. Lv.{}", r), GREEN);
        }
    }

    // Right: Open World Hunting Zones
    let rx = 20 + cw as i64;
    draw_panel(&mut img, rx, 64, cw, 354, PANEL, BORDER);
    draw_icon_framed(&mut img, icons, "etc_scroll_of_return_i00", rx + 10, 74, 28, CYAN);
    draw_ttf(&mut img, true, 13.0, rx + 46, 80, "ВІДКРИТИЙ СВІТ (ПІД РІВЕНЬ)", CYAN);

    let all_zones = [
        ("Elven Forest (1-14)", 1i64, 14i64),
        ("Neutral Zone (15-19)", 15, 19),
        ("Dion Plains (20-27)", 20, 27),
        ("Execution Ground (28-34)", 28, 34),
        ("Hardin's Academy (35-42)", 35, 42),
        ("Alligator Island (43-52)", 43, 52),
        ("Enchanted Valley (53-61)", 53, 61),
        ("Valley of Saints (62-70)", 62, 70),
        ("Ketra Orc Outpost (71-80)", 71, 85),
    ];
    let zones: Vec<_> = all_zones
        .iter()
        .filter(|(_, min_l, max_l)| *max_l >= level - 10 && *min_l <= level + 12)
        .collect();
    let zones_shown: Vec<_> = if zones.is_empty() { all_zones.iter().collect() } else { zones };
    for (i, (zname, min_l, max_l)) in zones_shown.iter().enumerate() {
        let ry = 114 + (i as i64) * 34;
        let rec = level >= *min_l && level <= *max_l;
        draw_panel(&mut img, rx + 10, ry, cw - 20, 29, CARD, if rec { CYAN } else { BORDER });
        draw_ttf(&mut img, rec, 12.0, rx + 20, ry + 7, zname, if rec { CYAN } else { TEXT });
    }

    png(&img)
}

/// 20. Player Auction House & Live Private Stores Card (640xauto).
pub fn market_card(icons: &Icons, v: &Value, title: &str, mine: bool) -> Vec<u8> {
    let items = v["items"].as_array().cloned().unwrap_or_default();
    let rows = ((items.len() + 1) / 2).max(1) as u32;
    let w = 640u32;
    let h = 68 + rows * 70 + 12;
    let mut img = RgbaImage::from_pixel(w, h, BG);

    draw_panel(&mut img, 12, 12, w - 24, 42, PANEL, GOLD_DIM);
    draw_ttf(&mut img, true, 15.0, 24, 24, &format!("{} · {} лотів", title, ni(v, "total")), GOLD);
    draw_ttf_right(&mut img, false, 13.0, w as i64 - 24, 24, &format!("Стор. {}/{}", ni(v, "page") + 1, ni(v, "pages").max(1)), TEXT);

    if items.is_empty() {
        draw_panel(&mut img, 12, 64, w - 24, 62, PANEL, BORDER);
        draw_ttf(&mut img, false, 13.0, 24, 86, if mine { "У тебе ще немає виставлених лотів (обери предмет у сумці)" } else { "На ринку зараз порожньо — вистав перший лот!" }, MUTED);
        return png(&img);
    }

    let cw = (w - 32) / 2;
    for (idx, it) in items.iter().take(10).enumerate() {
        let col = (idx % 2) as i64;
        let row = (idx / 2) as i64;
        let cx = 12 + col * (cw as i64 + 8);
        let cy = 64 + row * 70;
        let gr = it["grade"].as_str().unwrap_or("NONE");
        let ench = ni(it, "enchant");
        draw_panel(&mut img, cx, cy, cw, 64, CARD, BORDER);
        draw_icon_framed(&mut img, icons, it["icon"].as_str().unwrap_or(""), cx + 8, cy + 8, 48, grade_color(gr));

        let name = it["name"].as_str().unwrap_or("?");
        let nm = if ench > 0 { format!("{} +{}", name, ench) } else { name.to_string() };
        draw_ttf(&mut img, true, 12.0, cx + 64, cy + 9, &truncate_ttf(font_bold(), 12.0, &nm, cw as f32 - 74.0), if ench > 0 { GREEN } else { TEXT });
        draw_ttf(&mut img, true, 12.0, cx + 64, cy + 28, &format!("{} Adena (x{})", fmt_num(ni(it, "price")), ni(it, "count")), GOLD);
        let seller = it["seller"].as_str().unwrap_or("?");
        let town = it["town"].as_str().unwrap_or("");
        let sub = if town.is_empty() { format!("Продавець: {}", seller) } else { format!("{} ({})", seller, town) };
        draw_ttf(&mut img, false, 11.0, cx + 64, cy + 45, &truncate_ttf(font_reg(), 11.0, &sub, cw as f32 - 74.0), MUTED);
    }

    png(&img)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn preview_all() {
        let icons = Icons::new("icons");
        let out = "/Users/ruslankoval/.gemini/antigravity/brain/3464ceb6-aef3-4fe6-8f4d-04098744111a/scratch";
        let _ = std::fs::create_dir_all(out);

        let st: Value = serde_json::from_str(r#"{
            "name": "harley", "level": 20, "class": "ELVEN_FIGHTER", "expPct": 64.25, "sp": 14480,
            "hp": 1795, "maxHp": 1795, "mp": 980, "maxMp": 1253, "cp": 114, "maxCp": 114,
            "pAtk": 241, "pDef": 428, "mAtk": 98, "mDef": 212, "pAtkSpd": 686, "mAtkSpd": 506,
            "accuracy": 75, "evasion": 61, "crit": 373, "speed": 178,
            "adena": 1893779, "goldBars": 3, "load": 549749, "maxLoad": 88320000, "invSlots": 42, "invLimit": 80,
            "x": -111909, "y": -181534, "z": -6752, "town": "Dimensional Rift",
            "instanceId": 300000, "offlinePlay": true, "dead": false, "paused": false, "partySize": 7,
            "weaponIcon": "weapon_spear_i00", "weaponName": "Shadow Item: Great Spear", "weaponMana": 489,
            "classReady": true, "targetName": "Rift Guardian", "targetLevel": 21, "targetHpPct": 62, "targetChampion": true,
            "kills": 342, "deaths": 1, "expPerHr": 452000, "adenaPerHr": 284000, "etaSec": 1950, "sessionSec": 4820
        }"#).unwrap();
        std::fs::write(format!("{}/preview_menu.png", out), menu_card(&icons, &st)).unwrap();
        std::fs::write(format!("{}/preview_status.png", out), status_card(&icons, &st)).unwrap();

        let eq_items = vec![
            json!({"objId": 1, "itemId": 8972, "name": "Shadow Item: Great Spear", "enchant": 0, "equipped": true, "slot": "LR_HAND", "shadowMana": 489, "icon": "weapon_spear_i00", "type": "weapon", "count": 1, "grade": "D"}),
            json!({"objId": 2, "itemId": 1148, "name": "Devotion Tunic", "enchant": 4, "equipped": true, "slot": "CHEST", "shadowMana": -1, "icon": "armor_t10_u_i00", "type": "armor", "count": 1, "grade": "D"}),
            json!({"objId": 3, "itemId": 906, "name": "Apprentice's Ring", "enchant": 0, "equipped": true, "slot": "LR_FINGER", "shadowMana": -1, "icon": "accessary_ring_of_devotion_i00", "type": "armor", "count": 1, "grade": "NONE"}),
            json!({"objId": 4, "itemId": 112, "name": "Apprentice's Earring", "enchant": 0, "equipped": true, "slot": "LR_EAR", "shadowMana": -1, "icon": "accessary_earing_of_devotion_i00", "type": "armor", "count": 1, "grade": "NONE"}),
        ];
        let eq = json!({"items": eq_items});
        std::fs::write(format!("{}/preview_equip.png", out), equipment_card(&icons, &eq_items)).unwrap();
        std::fs::write(format!("{}/preview_doll.png", out), paperdoll_card(&icons, &eq, &st)).unwrap();
        std::fs::write(format!("{}/preview_item.png", out), single(&icons, &eq_items[0])).unwrap();

        let pt = vec![
            json!({"name": "harley", "level": 20, "class": "ELVEN_FIGHTER", "hpPct": 100, "mpPct": 78, "dead": false, "leader": true, "healer": false, "isBot": false}),
            json!({"name": "Solomiya", "level": 20, "class": "ELVEN_ORACLE", "hpPct": 92, "mpPct": 64, "dead": false, "leader": false, "healer": true, "isBot": true}),
            json!({"name": "Nazar", "level": 19, "class": "HUMAN_FIGHTER", "hpPct": 58, "mpPct": 85, "dead": false, "leader": false, "healer": false, "isBot": true}),
            json!({"name": "Olena", "level": 18, "class": "DARK_MYSTIC", "hpPct": 0, "mpPct": 0, "dead": true, "leader": false, "healer": false, "isBot": true}),
        ];
        std::fs::write(format!("{}/preview_party.png", out), party_card(&icons, &pt, 7)).unwrap();

        let sk = vec![
            json!({"id": 56, "name": "Power Shot", "level": 6, "passive": false, "buff": false, "autoUse": true, "mpConsume": 25, "icon": "skill0056"}),
            json!({"id": 77, "name": "Attack Aura", "level": 1, "passive": false, "buff": false, "autoUse": false, "mpConsume": 12, "icon": "skill0077"}),
            json!({"id": 3, "name": "Power Strike", "level": 9, "passive": false, "buff": false, "autoUse": true, "mpConsume": 18, "icon": "skill0003"}),
            json!({"id": 16, "name": "Mortal Blow", "level": 9, "passive": false, "buff": false, "autoUse": false, "mpConsume": 16, "icon": "skill0016"}),
        ];
        std::fs::write(format!("{}/preview_skills.png", out), skills_card(&icons, &sk, "act", 0, 1, 4)).unwrap();

        let inv = vec![
            json!({"icon": "etc_adena_i00", "equipped": false, "enchant": 0, "count": 893779, "grade": "NONE"}),
            json!({"icon": "weapon_spear_i00", "equipped": true, "enchant": 4, "count": 1, "grade": "D"}),
            json!({"icon": "etc_piece_bone_white_i00", "equipped": false, "enchant": 0, "count": 58, "grade": "NONE"}),
            json!({"icon": "weapon_small_sword_i00", "equipped": false, "enchant": 0, "count": 1, "grade": "NONE"}),
        ];
        std::fs::write(format!("{}/preview_inv.png", out), grid(&icons, &inv, 1, 0, 3, 101, 893779, "Все")).unwrap();

        let rad = json!({
            "range": 2500,
            "self": {"name": "harley", "x": -111909, "y": -181534, "town": "Dimensional Rift", "instanceId": 300000},
            "target": {"name": "Rift Guardian", "level": 21, "hpPct": 62, "dx": 450, "dy": -320, "champ": true},
            "counts": {"mobs": 18, "champs": 2, "party": 6, "players": 1, "drops": 5},
            "mobs": [{"dx": 450, "dy": -320, "champ": true}, {"dx": -600, "dy": 420, "champ": false}, {"dx": 900, "dy": 700, "champ": false}],
            "party": [{"dx": -180, "dy": -140}, {"dx": 210, "dy": 180}],
            "players": [{"dx": -1200, "dy": -800}],
            "drops": [{"dx": 120, "dy": 260}]
        });
        std::fs::write(format!("{}/preview_radar.png", out), radar_card(&rad)).unwrap();

        let ana = json!({
            "window": "1h", "durationSec": 4820, "kills": 342, "killsPerHr": 255, "deaths": 1,
            "expGained": 605000, "expPerHr": 452000, "adenaGained": 380000, "adenaPerHr": 284000, "etaSec": 1950,
            "series": [
                {"ts": 1, "expPerHr": 220000, "adenaPerHr": 150000},
                {"ts": 2, "expPerHr": 340000, "adenaPerHr": 210000},
                {"ts": 3, "expPerHr": 490000, "adenaPerHr": 310000},
                {"ts": 4, "expPerHr": 452000, "adenaPerHr": 284000},
            ],
            "topLoot": [
                {"icon": "etc_spirit_bullet_blue_i00", "count": 1250},
                {"icon": "etc_scroll_of_enchant_weapon_i01", "count": 2},
                {"icon": "etc_piece_bone_white_i00", "count": 148}
            ]
        });
        std::fs::write(format!("{}/preview_analytics.png", out), analytics_card(&icons, &ana, &st)).unwrap();

        let frm = json!({
            "paused": false, "mode": "auto", "prefRoom": 20, "prefDiff": "hard", "prefTier": -1,
            "targetPartySize": 7, "instanceId": 300000, "town": "Dimensional Rift",
            "autoPlaying": true, "pickup": true, "shortRange": false, "respectful": true,
            "nextTargetMode": 1, "autoPotionPercent": 50,
            "autoSkills": [{"id": 56, "name": "Power Shot", "icon": "skill0056"}]
        });
        std::fs::write(format!("{}/preview_farm.png", out), farm_card(&icons, &frm)).unwrap();

        let bff = json!({
            "berserk": true,
            "active": [{"id": 1068, "name": "Might", "timeSec": 1120, "icon": "skill1068"}],
            "groups": [{"key": "PROPHECY", "title": "Prophecy / CoV", "options": [{"id": 50060, "label": "Chant of Victory", "active": true, "icon": "skill1363"}]}]
        });
        std::fs::write(format!("{}/preview_buffs.png", out), buffs_card(&icons, &bff)).unwrap();

        let shp = json!({
            "adena": 1893779, "goldBars": 3,
            "items": [
                {"itemId": 1463, "name": "Soulshot: D-grade", "icon": "etc_spirit_bullet_blue_i00", "packCount": 500, "packPrice": 5000, "owned": 4200},
                {"itemId": 1539, "name": "Greater Healing Potion", "icon": "etc_reagent_red_i00", "packCount": 50, "packPrice": 15000, "owned": 180}
            ]
        });
        std::fs::write(format!("{}/preview_shop.png", out), shop_card(&icons, &shp, 0)).unwrap();

        let enc = json!({
            "items": [{"objId": 2, "name": "Devotion Tunic", "enchant": 4, "grade": "D", "icon": "armor_t10_u_i00"}],
            "scrolls": [{"objId": 10, "name": "Scroll: Enchant Armor (D)", "count": 5}]
        });
        std::fs::write(format!("{}/preview_enchant.png", out), enchant_card(&icons, &enc, Some(&enc["items"][0]))).unwrap();

        let enc_res = json!({"result": "SUCCESS", "itemIcon": "armor_t10_u_i00", "itemName": "Devotion Tunic", "oldEnchant": 4, "newEnchant": 5, "scrollsLeft": 4});
        std::fs::write(format!("{}/preview_enchant_res.png", out), enchant_result_card(&icons, &enc_res)).unwrap();

        let rbs = json!({
            "page": 0, "pages": 13, "total": 196,
            "bosses": [
                {"level": 20, "name": "Discarded Guardian", "status": "ALIVE", "hpPct": 100, "respawnMs": 0, "town": "Gludio"},
                {"level": 25, "name": "Ikuntai", "status": "DEAD", "hpPct": 0, "respawnMs": 7200000, "town": "Respawning"}
            ]
        });
        std::fs::write(format!("{}/preview_rb.png", out), raidboss_card(&rbs, "all")).unwrap();

        let adm = json!({
            "uptimeSec": 18400, "onlineReal": 2, "offlinePlay": 1, "aiBots": 55, "totalOnline": 58,
            "heapUsedMb": 954, "heapMaxMb": 2048, "cpus": 8, "loadAvg": 0.42,
            "players": [{"name": "harley", "level": 20, "class": "ELVEN_FIGHTER", "town": "Giran", "offlinePlay": true, "dead": false}]
        });
        std::fs::write(format!("{}/preview_admin.png", out), admin_card(&adm)).unwrap();

        let lvlup = json!({"char": "harley", "oldLevel": 19, "newLevel": 20, "classReady": true});
        std::fs::write(format!("{}/preview_levelup.png", out), levelup_card(&icons, &lvlup)).unwrap();

        let roster = json!({
            "maxSlots": 3,
            "chars": [
                {"name": "harley", "level": 20, "class": "ELVEN_FIGHTER", "online": true, "hp": 1795, "maxHp": 1795, "mp": 980, "maxMp": 1253, "expPct": 64.2, "adena": 1893779, "town": "Dimensional Rift", "instanceId": 300000, "paused": false, "dead": false, "classReady": true, "kills": 342, "farmMode": "instance", "weaponIcon": "weapon_spear_i00"},
                {"name": "Ariana", "level": 14, "class": "HUMAN_MYSTIC", "online": true, "hp": 740, "maxHp": 740, "mp": 610, "maxMp": 820, "expPct": 31.8, "adena": 95400, "town": "Elven Forest", "instanceId": 0, "paused": false, "dead": false, "classReady": false, "kills": 88, "farmMode": "open", "weaponIcon": "weapon_apprentices_staff_i00"}
            ]
        });
        std::fs::write(format!("{}/preview_roster.png", out), roster_card(&icons, &roster)).unwrap();
        std::fs::write(format!("{}/preview_create_class.png", out), create_class_card(&icons)).unwrap();
        std::fs::write(format!("{}/preview_locations.png", out), location_picker_card(&icons, 14, "Ariana")).unwrap();

        let mkt = json!({
            "page": 0, "pages": 1, "total": 2,
            "items": [
                {"id": 1, "name": "Composite Armor", "icon": "armor_t62_ul_i00", "grade": "C", "enchant": 3, "count": 1, "price": 850000, "seller": "harley"},
                {"id": 2, "name": "Soulshot: D-grade", "icon": "etc_spirit_bullet_blue_i00", "grade": "D", "enchant": 0, "count": 2000, "price": 22000, "seller": "Nazar", "town": "Giran"}
            ]
        });
        std::fs::write(format!("{}/preview_market.png", out), market_card(&icons, &mkt, "АУКЦІОН ГРАВЦІВ", false)).unwrap();
    }
}
