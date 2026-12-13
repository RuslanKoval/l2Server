use std::collections::{HashMap, HashSet};
use std::net::Ipv4Addr;
use std::sync::Arc;

use sqlx::MySqlPool;
use tokio::sync::RwLock;

use crate::crypt::ScrambledRsaPair;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SessionKey {
    pub login_ok1: i32,
    pub login_ok2: i32,
    pub play_ok1: i32,
    pub play_ok2: i32,
}

#[derive(Clone, Debug)]
pub struct GameServerInfo {
    pub id: u8,
    pub ip: Ipv4Addr,
    pub port: u16,
    pub max_players: u16,
    pub status: u8,
    pub pvp: bool,
    pub brackets: bool,
    pub server_type: i32,
    pub online_accounts: HashSet<String>,
}

pub struct AppState {
    pub db: MySqlPool,
    pub rsa_pairs: Vec<ScrambledRsaPair>,
    pub sessions: RwLock<HashMap<String, SessionKey>>,
    pub gameservers: RwLock<HashMap<u8, GameServerInfo>>,
    pub external_ip: Ipv4Addr,
}

impl AppState {
    pub fn new(db: MySqlPool, external_ip: Ipv4Addr) -> Arc<Self> {
        let mut rsa_pairs = Vec::with_capacity(10);
        for _ in 0..10 {
            rsa_pairs.push(ScrambledRsaPair::generate());
        }
        Arc::new(Self {
            db,
            rsa_pairs,
            sessions: RwLock::new(HashMap::new()),
            gameservers: RwLock::new(HashMap::new()),
            external_ip,
        })
    }

    pub fn server_name(id: u8) -> &'static str {
        match id {
            1 => "Bartz",
            2 => "Sieghardt",
            3 => "Kain",
            4 => "Lionna",
            5 => "Erica",
            6 => "Gustin",
            7 => "Devianne",
            8 => "Hindemith",
            _ => "L2Server",
        }
    }
}
