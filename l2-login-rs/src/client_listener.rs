use std::net::SocketAddr;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine;
use byteorder::{ByteOrder, LittleEndian};
use rand::Rng;
use sha1::{Digest, Sha1};
use sqlx::Row;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

use crate::crypt::{
    append_checksum, enc_xor_pass, verify_checksum, L2Blowfish, STATIC_BLOWFISH_KEY,
};
use crate::state::{AppState, SessionKey};

#[derive(PartialEq, Eq)]
enum ClientState {
    Connected,
    AuthedGG,
    AuthedLogin,
}

pub async fn run_client_listener(state: Arc<AppState>, port: u16) {
    let listener = TcpListener::bind(("0.0.0.0", port))
        .await
        .expect("Failed to bind client login port");
    println!("[l2-login-rs] Listening for clients on 0.0.0.0:{port}");

    loop {
        match listener.accept().await {
            Ok((socket, addr)) => {
                let st = state.clone();
                tokio::spawn(async move {
                    if let Err(e) = handle_client(socket, addr, st).await {
                        eprintln!("[client {addr}] disconnected: {e}");
                    }
                });
            }
            Err(e) => eprintln!("[client accept] error: {e}"),
        }
    }
}

async fn handle_client(
    mut socket: TcpStream,
    addr: SocketAddr,
    state: Arc<AppState>,
) -> std::io::Result<()> {
    let _ = socket.set_nodelay(true);

    let (session_id, rsa_idx, blowfish_key, xor_key) = {
        let mut rng = rand::thread_rng();
        let sid: i32 = rng.gen();
        let idx = rng.gen_range(0..state.rsa_pairs.len());
        let mut bf = [0u8; 16];
        rng.fill(&mut bf);
        let xk: u32 = rng.gen();
        (sid, idx, bf, xk)
    };

    let rsa_pair = &state.rsa_pairs[rsa_idx];
    let static_bf = L2Blowfish::new(&STATIC_BLOWFISH_KEY);
    let session_bf = L2Blowfish::new(&blowfish_key);

    // Send Init (0x00)
    {
        let mut buf = Vec::with_capacity(192);
        buf.push(0x00); // INIT
        buf.extend_from_slice(&session_id.to_le_bytes());
        buf.extend_from_slice(&0x0000c621u32.to_le_bytes());
        buf.extend_from_slice(&rsa_pair.scrambled_modulus);
        buf.extend_from_slice(&0x29DD954Eu32.to_le_bytes());
        buf.extend_from_slice(&0x77C39CFCu32.to_le_bytes());
        buf.extend_from_slice(&0x97ADB620u32.to_le_bytes());
        buf.extend_from_slice(&0x07BDE0F7u32.to_le_bytes());
        buf.extend_from_slice(&blowfish_key);
        buf.push(0x00);

        buf.resize(buf.len() + 16, 0);
        let pad = 8 - (buf.len() % 8);
        buf.resize(buf.len() + pad, 0);

        enc_xor_pass(&mut buf, xor_key);
        static_bf.encrypt_in_place(&mut buf);

        let total_len = (buf.len() + 2) as u16;
        socket.write_all(&total_len.to_le_bytes()).await?;
        socket.write_all(&buf).await?;
    }

    let mut conn_state = ClientState::Connected;
    let mut authed_account: Option<String> = None;
    let mut session_key: Option<SessionKey> = None;
    let mut last_server: u8 = 1;

    loop {
        let mut len_buf = [0u8; 2];
        if socket.read_exact(&mut len_buf).await.is_err() {
            break;
        }
        let total_len = LittleEndian::read_u16(&len_buf) as usize;
        if total_len < 10 || total_len > 8192 {
            break;
        }
        let mut data = vec![0u8; total_len - 2];
        socket.read_exact(&mut data).await?;
        if (data.len() % 8) != 0 {
            break;
        }
        session_bf.decrypt_in_place(&mut data);
        if !verify_checksum(&data) {
            eprintln!("[client {addr}] invalid checksum");
            break;
        }

        let opcode = data[0];
        match (&conn_state, opcode) {
            (ClientState::Connected, 0x07) => {
                // AuthGameGuard
                if data.len() < 5 {
                    break;
                }
                let sid = LittleEndian::read_i32(&data[1..5]);
                if sid != session_id {
                    send_login_fail(&mut socket, &session_bf, 0x01).await?;
                    break;
                }
                conn_state = ClientState::AuthedGG;
                let mut pkt = Vec::with_capacity(21);
                pkt.push(0x0b); // GG_AUTH
                pkt.extend_from_slice(&session_id.to_le_bytes());
                pkt.extend_from_slice(&[0u8; 16]);
                send_encrypted(&mut socket, &session_bf, pkt).await?;
            }
            (ClientState::AuthedGG, 0x00) => {
                // RequestAuthLogin
                let (user, pass) = if data.len() >= 257 {
                    let d1 = rsa_pair.decrypt_nopadding(&data[1..129]);
                    let d2 = rsa_pair.decrypt_nopadding(&data[129..257]);
                    let mut dec = [0u8; 256];
                    dec[..128].copy_from_slice(&d1);
                    dec[128..].copy_from_slice(&d2);
                    let u1 = extract_ascii(&dec[0x4E..0x4E + 50]);
                    let u2 = extract_ascii(&dec[0xCE..0xCE + 14]);
                    let p = extract_ascii(&dec[0xDC..0xDC + 16]);
                    (format!("{u1}{u2}").to_lowercase(), p)
                } else if data.len() >= 129 {
                    let dec = rsa_pair.decrypt_nopadding(&data[1..129]);
                    let u = extract_ascii(&dec[0x5E..0x5E + 14]).to_lowercase();
                    let p = extract_ascii(&dec[0x6C..0x6C + 16]);
                    (u, p)
                } else {
                    break;
                };

                if user.is_empty() || pass.is_empty() {
                    send_login_fail(&mut socket, &session_bf, 0x03).await?;
                    break;
                }

                let mut hasher = Sha1::new();
                hasher.update(pass.as_bytes());
                let pass_hash = base64::engine::general_purpose::STANDARD.encode(hasher.finalize());
                let ip_str = addr.ip().to_string();
                let now_ms = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_millis() as u64;

                let row = sqlx::query(
                    "SELECT password, accessLevel, lastServer FROM accounts WHERE login = ?",
                )
                .bind(&user)
                .fetch_optional(&state.db)
                .await;

                match row {
                    Ok(Some(r)) => {
                        let db_pass: String = r.try_get("password").unwrap_or_default();
                        let access: i8 = r.try_get("accessLevel").unwrap_or(0);
                        let ls: i8 = r.try_get("lastServer").unwrap_or(1);
                        if db_pass != pass_hash {
                            send_login_fail(&mut socket, &session_bf, 0x03).await?;
                            break;
                        }
                        if access < 0 {
                            send_login_fail(&mut socket, &session_bf, 0x09).await?;
                            break;
                        }
                        last_server = ls.max(1) as u8;
                        let _ = sqlx::query(
                            "UPDATE accounts SET lastactive = ?, lastIP = ? WHERE login = ?",
                        )
                        .bind(now_ms)
                        .bind(&ip_str)
                        .bind(&user)
                        .execute(&state.db)
                        .await;
                    }
                    Ok(None) => {
                        // AutoCreateAccounts = True
                        let res = sqlx::query(
                            "INSERT INTO accounts (login, password, lastactive, accessLevel, lastIP) VALUES (?, ?, ?, 0, ?)",
                        )
                        .bind(&user)
                        .bind(&pass_hash)
                        .bind(now_ms)
                        .bind(&ip_str)
                        .execute(&state.db)
                        .await;
                        if res.is_err() {
                            send_login_fail(&mut socket, &session_bf, 0x01).await?;
                            break;
                        }
                        last_server = 1;
                    }
                    Err(e) => {
                        eprintln!("[db] auth query error: {e}");
                        send_login_fail(&mut socket, &session_bf, 0x01).await?;
                        break;
                    }
                }

                let sk = {
                    let mut rng = rand::thread_rng();
                    SessionKey {
                        login_ok1: rng.gen(),
                        login_ok2: rng.gen(),
                        play_ok1: rng.gen(),
                        play_ok2: rng.gen(),
                    }
                };
                state.sessions.write().await.insert(user.clone(), sk.clone());
                authed_account = Some(user);
                session_key = Some(sk.clone());
                conn_state = ClientState::AuthedLogin;

                let mut pkt = Vec::with_capacity(49);
                pkt.push(0x03); // LOGIN_OK
                pkt.extend_from_slice(&sk.login_ok1.to_le_bytes());
                pkt.extend_from_slice(&sk.login_ok2.to_le_bytes());
                pkt.extend_from_slice(&0i32.to_le_bytes());
                pkt.extend_from_slice(&0i32.to_le_bytes());
                pkt.extend_from_slice(&0x000003eai32.to_le_bytes());
                pkt.extend_from_slice(&0i32.to_le_bytes());
                pkt.extend_from_slice(&0i32.to_le_bytes());
                pkt.extend_from_slice(&0i32.to_le_bytes());
                pkt.extend_from_slice(&[0u8; 16]);
                send_encrypted(&mut socket, &session_bf, pkt).await?;
            }
            (ClientState::AuthedLogin, 0x05) => {
                // RequestServerList
                let servers = state.gameservers.read().await;
                let mut pkt = Vec::with_capacity(64);
                pkt.push(0x04); // SERVER_LIST
                pkt.push(servers.len() as u8);
                pkt.push(last_server);
                for gs in servers.values() {
                    let octets = gs.ip.octets();
                    pkt.push(gs.id);
                    pkt.extend_from_slice(&octets);
                    pkt.extend_from_slice(&(gs.port as i32).to_le_bytes());
                    pkt.push(0x00); // ageLimit
                    pkt.push(if gs.pvp { 0x01 } else { 0x00 });
                    pkt.extend_from_slice(&(gs.online_accounts.len() as u16).to_le_bytes());
                    pkt.extend_from_slice(&gs.max_players.to_le_bytes());
                    pkt.push(if gs.status == 4 { 0x00 } else { 0x01 });
                    pkt.extend_from_slice(&gs.server_type.to_le_bytes());
                    pkt.push(if gs.brackets { 0x01 } else { 0x00 });
                }
                pkt.extend_from_slice(&0u16.to_le_bytes()); // unknown
                pkt.push(0x00); // charsOnServers count
                send_encrypted(&mut socket, &session_bf, pkt).await?;
            }
            (ClientState::AuthedLogin, 0x02) => {
                // RequestServerLogin
                if data.len() < 10 {
                    break;
                }
                let sk1 = LittleEndian::read_i32(&data[1..5]);
                let sk2 = LittleEndian::read_i32(&data[5..9]);
                let server_id = data[9];
                let Some(sk) = &session_key else { break };
                if sk.login_ok1 != sk1 || sk.login_ok2 != sk2 {
                    send_login_fail(&mut socket, &session_bf, 0x01).await?;
                    break;
                }
                if let Some(acc) = &authed_account {
                    let _ = sqlx::query("UPDATE accounts SET lastServer = ? WHERE login = ?")
                        .bind(server_id as i8)
                        .bind(acc)
                        .execute(&state.db)
                        .await;
                }
                let mut pkt = Vec::with_capacity(9);
                pkt.push(0x07); // PLAY_OK
                pkt.extend_from_slice(&sk.play_ok1.to_le_bytes());
                pkt.extend_from_slice(&sk.play_ok2.to_le_bytes());
                send_encrypted(&mut socket, &session_bf, pkt).await?;
            }
            _ => {
                break;
            }
        }
    }

    Ok(())
}

async fn send_login_fail(
    socket: &mut TcpStream,
    bf: &L2Blowfish,
    reason: u8,
) -> std::io::Result<()> {
    send_encrypted(socket, bf, vec![0x01, reason]).await
}

async fn send_encrypted(
    socket: &mut TcpStream,
    bf: &L2Blowfish,
    mut pkt: Vec<u8>,
) -> std::io::Result<()> {
    pkt.resize(pkt.len() + 12, 0);
    let pad = 8 - (pkt.len() % 8);
    pkt.resize(pkt.len() + pad, 0);
    append_checksum(&mut pkt);
    bf.encrypt_in_place(&mut pkt);
    let total_len = (pkt.len() + 2) as u16;
    socket.write_all(&total_len.to_le_bytes()).await?;
    socket.write_all(&pkt).await
}

fn extract_ascii(slice: &[u8]) -> String {
    let end = slice.iter().position(|&b| b == 0).unwrap_or(slice.len());
    String::from_utf8_lossy(&slice[..end]).trim().to_string()
}
