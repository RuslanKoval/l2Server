use std::collections::HashSet;
use std::net::{Ipv4Addr, SocketAddr};
use std::sync::Arc;

use byteorder::{ByteOrder, LittleEndian};
use rand::Rng;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

use crate::crypt::{
    append_checksum, verify_checksum, L2Blowfish, GS_INITIAL_BLOWFISH_KEY,
};
use crate::state::{AppState, GameServerInfo, SessionKey};

#[derive(PartialEq, Eq)]
enum GsState {
    Connected,
    BlowfishConnected,
    Authed,
}

pub async fn run_gs_listener(state: Arc<AppState>, port: u16) {
    let listener = TcpListener::bind(("0.0.0.0", port))
        .await
        .expect("Failed to bind GameServer login port");
    println!("[l2-login-rs] Listening for GameServers on 0.0.0.0:{port}");

    loop {
        match listener.accept().await {
            Ok((socket, addr)) => {
                let st = state.clone();
                tokio::spawn(async move {
                    if let Err(e) = handle_gameserver(socket, addr, st).await {
                        eprintln!("[gs {addr}] disconnected: {e}");
                    }
                });
            }
            Err(e) => eprintln!("[gs accept] error: {e}"),
        }
    }
}

async fn handle_gameserver(
    mut socket: TcpStream,
    addr: SocketAddr,
    state: Arc<AppState>,
) -> std::io::Result<()> {
    let _ = socket.set_nodelay(true);
    let rsa_idx = rand::thread_rng().gen_range(0..state.rsa_pairs.len());
    let rsa_pair = &state.rsa_pairs[rsa_idx];
    let mut bf = L2Blowfish::new(GS_INITIAL_BLOWFISH_KEY);

    // Send InitLS (0x00) - Java BigInteger(byte[]) expects signed two's-complement big-endian
    {
        let mut signed_mod = Vec::with_capacity(129);
        if (rsa_pair.raw_modulus[0] & 0x80) != 0 {
            signed_mod.push(0x00);
        }
        signed_mod.extend_from_slice(&rsa_pair.raw_modulus);

        let mut pkt = Vec::with_capacity(140);
        pkt.push(0x00); // InitLS
        pkt.extend_from_slice(&0x0106i32.to_le_bytes()); // PROTOCOL_REV
        pkt.extend_from_slice(&(signed_mod.len() as i32).to_le_bytes());
        pkt.extend_from_slice(&signed_mod);
        send_gs_packet(&mut socket, &bf, pkt).await?;
    }

    let mut gs_state = GsState::Connected;
    let mut authed_server_id: Option<u8> = None;

    loop {
        let mut len_buf = [0u8; 2];
        if socket.read_exact(&mut len_buf).await.is_err() {
            break;
        }
        let total_len = LittleEndian::read_u16(&len_buf) as usize;
        if total_len < 6 || total_len > 16384 {
            break;
        }
        let mut data = vec![0u8; total_len - 2];
        socket.read_exact(&mut data).await?;
        if (data.len() % 8) != 0 {
            break;
        }
        bf.decrypt_in_place(&mut data);
        if !verify_checksum(&data) {
            eprintln!("[gs {addr}] invalid checksum");
            break;
        }

        let opcode = data[0];
        match (&gs_state, opcode) {
            (GsState::Connected, 0x00) => {
                // BlowFishKey
                if data.len() < 5 {
                    break;
                }
                let size = LittleEndian::read_i32(&data[1..5]) as usize;
                if data.len() < 5 + size || size > 128 {
                    break;
                }
                let dec = rsa_pair.decrypt_nopadding(&data[5..5 + size]);
                let start = dec.iter().position(|&b| b != 0).unwrap_or(dec.len());
                let key = &dec[start..];
                bf = L2Blowfish::new(key);
                gs_state = GsState::BlowfishConnected;
            }
            (GsState::BlowfishConnected, 0x01) => {
                // GameServerAuth
                let mut pos = 1;
                let desired_id = data[pos];
                pos += 1;
                let _accept_alt = data[pos] != 0;
                pos += 1;
                let _host_reserved = data[pos] != 0;
                pos += 1;
                let gs_port = LittleEndian::read_u16(&data[pos..pos + 2]);
                pos += 2;
                let max_players = LittleEndian::read_i32(&data[pos..pos + 4]) as u16;
                pos += 4;
                let hex_size = LittleEndian::read_i32(&data[pos..pos + 4]) as usize;
                pos += 4 + hex_size;
                let host_pairs = LittleEndian::read_i32(&data[pos..pos + 4]) as usize;
                pos += 4;
                let mut hosts = Vec::with_capacity(host_pairs * 2);
                for _ in 0..(host_pairs * 2) {
                    let (s, next_pos) = read_utf16le_str(&data, pos);
                    hosts.push(s);
                    pos = next_pos;
                }

                // Resolve external IP from GameServer hosts or fallback to state.external_ip
                let resolved_ip = hosts
                    .get(1)
                    .and_then(|h| h.parse::<Ipv4Addr>().ok())
                    .filter(|ip| !ip.is_unspecified() && !ip.is_loopback())
                    .unwrap_or(state.external_ip);

                let server_id = desired_id;
                let info = GameServerInfo {
                    id: server_id,
                    ip: resolved_ip,
                    port: gs_port,
                    max_players,
                    status: 0, // STATUS_AUTO
                    pvp: true,
                    brackets: false,
                    server_type: 1,
                    online_accounts: HashSet::new(),
                };
                state.gameservers.write().await.insert(server_id, info);
                authed_server_id = Some(server_id);
                gs_state = GsState::Authed;

                let name = AppState::server_name(server_id);
                println!("[l2-login-rs] GameServer [{server_id}] {name} registered ({resolved_ip}:{gs_port})");

                let mut pkt = Vec::with_capacity(32);
                pkt.push(0x02); // AuthResponse
                pkt.push(server_id);
                write_utf16le_str(&mut pkt, name);
                send_gs_packet(&mut socket, &bf, pkt).await?;
            }
            (GsState::Authed, 0x05) => {
                // PlayerAuthRequest
                let (account, mut pos) = read_utf16le_str(&data, 1);
                if data.len() < pos + 16 {
                    break;
                }
                let play_ok1 = LittleEndian::read_i32(&data[pos..pos + 4]);
                pos += 4;
                let play_ok2 = LittleEndian::read_i32(&data[pos..pos + 4]);
                pos += 4;
                let login_ok1 = LittleEndian::read_i32(&data[pos..pos + 4]);
                pos += 4;
                let login_ok2 = LittleEndian::read_i32(&data[pos..pos + 4]);

                let req_key = SessionKey {
                    login_ok1,
                    login_ok2,
                    play_ok1,
                    play_ok2,
                };
                let ok = {
                    let mut sessions = state.sessions.write().await;
                    if let Some(stored) = sessions.get(&account.to_lowercase()) {
                        if *stored == req_key {
                            sessions.remove(&account.to_lowercase());
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                };

                let mut pkt = Vec::with_capacity(64);
                pkt.push(0x03); // PlayerAuthResponse
                write_utf16le_str(&mut pkt, &account);
                pkt.push(if ok { 1 } else { 0 });
                send_gs_packet(&mut socket, &bf, pkt).await?;
            }
            (GsState::Authed, 0x02) => {
                // PlayerInGame
                let count = LittleEndian::read_u16(&data[1..3]) as usize;
                let mut pos = 3;
                if let Some(sid) = authed_server_id {
                    let mut gss = state.gameservers.write().await;
                    if let Some(gs) = gss.get_mut(&sid) {
                        for _ in 0..count {
                            let (acc, next_pos) = read_utf16le_str(&data, pos);
                            pos = next_pos;
                            if !acc.is_empty() {
                                gs.online_accounts.insert(acc);
                            }
                        }
                    }
                }
            }
            (GsState::Authed, 0x03) => {
                // PlayerLogout
                let (acc, _) = read_utf16le_str(&data, 1);
                if let Some(sid) = authed_server_id {
                    let mut gss = state.gameservers.write().await;
                    if let Some(gs) = gss.get_mut(&sid) {
                        gs.online_accounts.remove(&acc);
                    }
                }
            }
            (GsState::Authed, 0x06) => {
                // ServerStatus
                let count = LittleEndian::read_i32(&data[1..5]) as usize;
                let mut pos = 5;
                if let Some(sid) = authed_server_id {
                    let mut gss = state.gameservers.write().await;
                    if let Some(gs) = gss.get_mut(&sid) {
                        for _ in 0..count {
                            if data.len() < pos + 8 {
                                break;
                            }
                            let attr = LittleEndian::read_i32(&data[pos..pos + 4]);
                            let val = LittleEndian::read_i32(&data[pos + 4..pos + 8]);
                            pos += 8;
                            match attr {
                                0x01 => gs.status = val as u8,
                                0x02 => gs.pvp = val != 0,
                                0x03 => gs.brackets = val != 0,
                                0x04 => gs.max_players = val as u16,
                                0x05 => gs.server_type = val,
                                _ => {}
                            }
                        }
                    }
                }
            }
            _ => {}
        }
    }

    if let Some(sid) = authed_server_id {
        state.gameservers.write().await.remove(&sid);
        println!("[l2-login-rs] GameServer [{sid}] disconnected.");
    }
    Ok(())
}

async fn send_gs_packet(
    socket: &mut TcpStream,
    bf: &L2Blowfish,
    mut pkt: Vec<u8>,
) -> std::io::Result<()> {
    pkt.resize(pkt.len() + 4, 0);
    let rem = pkt.len() % 8;
    if rem != 0 {
        pkt.resize(pkt.len() + (8 - rem), 0);
    }
    append_checksum(&mut pkt);
    bf.encrypt_in_place(&mut pkt);
    let total_len = (pkt.len() + 2) as u16;
    socket.write_all(&total_len.to_le_bytes()).await?;
    socket.write_all(&pkt).await
}

fn read_utf16le_str(data: &[u8], mut pos: usize) -> (String, usize) {
    let mut chars = Vec::new();
    while pos + 1 < data.len() {
        let ch = LittleEndian::read_u16(&data[pos..pos + 2]);
        pos += 2;
        if ch == 0 {
            break;
        }
        chars.push(ch);
    }
    (String::from_utf16_lossy(&chars), pos)
}

fn write_utf16le_str(buf: &mut Vec<u8>, s: &str) {
    for ch in s.encode_utf16() {
        buf.extend_from_slice(&ch.to_le_bytes());
    }
    buf.extend_from_slice(&0u16.to_le_bytes());
}
