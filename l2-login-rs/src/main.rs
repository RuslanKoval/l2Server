mod client_listener;
mod crypt;
mod gs_listener;
mod state;

use std::env;
use std::net::Ipv4Addr;

use sqlx::mysql::MySqlPoolOptions;

use crate::client_listener::run_client_listener;
use crate::gs_listener::run_gs_listener;
use crate::state::AppState;

#[tokio::main]
async fn main() {
    let db_url = env::var("DATABASE_URL").expect("Set DATABASE_URL");
    let external_ip: Ipv4Addr = env::var("EXTERNAL_IP").expect("Set EXTERNAL_IP")
        .parse()
        .expect("Invalid EXTERNAL_IP");

    println!("[l2-login-rs] Connecting to MariaDB...");
    let pool = MySqlPoolOptions::new()
        .max_connections(5)
        .connect(&db_url)
        .await
        .expect("Failed to connect to MariaDB");

    let state = AppState::new(pool, external_ip);
    println!("[l2-login-rs] Initialized 10 RSA keypairs. External IP: {external_ip}");

    tokio::join!(
        run_client_listener(state.clone(), 2106),
        run_gs_listener(state, 9014),
    );
}
