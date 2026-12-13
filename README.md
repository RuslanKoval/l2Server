# l2Server

The repository contains the Interlude game server and datapack, Rust login server and Telegram bot, the 3D battle frontend, and asset pipeline tools.

- See [Interlude setup](interlude/README.md) for the game server.
- For local Docker Compose, set `MARIADB_ROOT_PASSWORD` and `MARIADB_PASSWORD`. Set the same application database password in the login and game `Database.ini` files.
- Set `DATABASE_URL` and `EXTERNAL_IP` before running the Rust login service.
- Configure the bot from [the example environment](l2-tgbot-rs/.env.example). Set the corresponding shared token in the game server’s `TelegramBridge.ini`.
- The 3D view requires separately provisioned scene, model, texture, and geodata assets. Asset pipeline sources are in [tools/char-viewer-pilot](tools/char-viewer-pilot). Client patches can be built from the scripts in [interlude/client-patch](interlude/client-patch).
