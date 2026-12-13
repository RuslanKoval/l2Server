# Lineage 2 Interlude — Euro-PvP x0.05 Edition (`L2J_Mobius_CT_0_Interlude`)

Окремий сервер **Lineage 2 Interlude (Protocol 746)** з рейтами **x0.05** та спавном кожної раси у рідній локації з **1 lvl**, плюс Alt+B, бафер, GM-шоп, боти (Fake Players) та автофарм.

## Основні характеристики та рейти

- **Рейти:** `Exp / SP x0.05`, `Adena x0.1`, `Drop / Spoil / Raid Chance x0.05`, `Quest XP/SP x0.05`, `Quest Adena x0.1`, `Pet XP x0.05`.
- **Festival Adena (`6673`):** звичайні моби — `1%`, 1–3 шт.; чемпіони — `2%`, 2–5 шт.; рейд-боси — 10–25 шт. (100%). Обмін в обидва боки: `100 000 Adena ↔ 1 FA` (Alt+B → Merchant або Mini App).
- **Фарм-інстанси (`.instance`):** Izi — 10 мобів ×2, респ 20 с, чампи 30%; Normal — 20 мобів ×4, 17 с, 20%; Hard — 30 мобів ×8, 15 с, 10%.
- **Spoil:** лише у гномської гілки спойлера.
- **Старт персонажа:** `1 lvl` у **рідній стартовій локації кожної раси**, `0 Adena`, `0 SP`, стандартне No-Grade стартове екіпірування (`Mana Potion` відновлює **500 MP**).
- **Прокачка та сабклас:** 1/2/3 професії **безкоштовні** (через popup або ClassMaster), автовивчення скілів без книг, заточку скілів без книг, сабклас без квесту, **Noblesse Master** (`Kadmos` у Гірані, 76+ lvl, безкоштовно).
- **Зручність:** інвентар **250 слотів**, перегруз вимкнено (`AltWeightLimit = 1000`), автолут (мобы/трави/рейди), **40 слотів бафу + 16 дансів/сонгів на 2 години**, повернення бафів через 10 сек після Cancel (`CancelReturn = True`).
- **PvP та Фарм:**
  - Чемпіони (`10%` шанс, `20–80 lvl`) з підвищеним дропом **Festival Adena (`6673`)**.
  - PvP-нагорода: `+1 Festival Adena` за вбивство в PvP, кольорові ніки/ранги та анонси PvP/PK і епік/рейд-босів.
  - Заточка: безпечно `+2` (`+3` full armor), `75%` до `+11`, `60%` до `+15`, максимум `+16`.

## Пасивні бафи (з 1 lvl)

- Усі базові бафи, резисти, усі 12 танців та усі 14 пісень видаються автоматично як **пасивні скіли** вже з **1 lvl** (у 1 екземплярі без дублікатів по `AbnormalType`, без перекривання активними бафами).
- Взаємовиключні групи бафів (по 1 на вибір гравця, при виборі нового старий автоматично замінюється):
  - **Prophecy / CoV:** `Chant of Victory`, `Prophecy of Water`, `Prophecy of Fire`, `Prophecy of Wind`, `Magnus' Chant`, `Victories of Pa'agrio`
  - **Greater:** `Greater Might` / `Greater Shield`
  - **Cat:** `Blessing of Queen` / `Gift of Queen`
  - **Unicorn:** `Blessing of Seraphim` / `Gift of Seraphim`
  - **Dispel Resist:** `Arcane Protection` / `Chant of Spirit`
  - **Опційно:** перемикач `Berserker Spirit` (`ON`/`OFF`) + пресети `Fighter Preset` / `Mage Preset`.
- Відкрити меню вибору пасивних бафів: команда `.pbuff` у чаті або кнопка **Passive Buffs** в **Alt+B**.

## Alt+B (Community Board) та NPC у Гірані

- **Alt+B** відкриває кастомну панель:
  - **Buffer:** миттєві кнопки `Fighter Full Buff`, `Mage Full Buff`, `Noblesse`, `Queen / Seraphim Pet Buff`, `Full Heal` та індивідуальні бафи (2 год, безкоштовно).
  - **Merchant (GM Shop):** `Jewels C-S`, `Weapons A-B`, `Armors A`, `Weapons S`, `Armors S`, `Consumables` (соски, стріли, MP/HP/CP банки, BSoE/BSoR, руда), `Scrolls`, `PvP Shop` (Tateossian, Blessed Enchants, Top/High LS 76, Secret Book of Giants), `Quest/Clan`, `Sell`.
  - **Gatekeeper:** міста + фарм/PvP-локації (`Varka`, `Ketra`, `Primeval Isle`, `Forge of Gods`, `Imperial Tomb`, `Monastery of Silence`, `Hot Springs`, `Tower of Insolence`, `Antharas Lair`).
  - **Drop Search / Delevel / Premium.**
- **NPC на площі Гірана:**
  - `Thiago` (`50008`) — Scheme Buffer зі збереженням профілів.
  - `Kadmos` (`1003000`) — Noblesse Master (76+ lvl).
  - ClassMaster — безкоштовні 1/2/3 професії.

## Автономні AI-боти (справжні гравці з 1 lvl) та автофарм

Налаштування в `server/L2J_Mobius_CT_0_Interlude/dist/game/config/Custom/AiBots.ini`:

- **Старт і прокачка (`AiBotCount = 25`):** боти є реальними персонажами в БД (акаунт `aibots`), які створюються на **1 lvl** у рідному стартовому селі кожної раси, фармлять за тими ж рейтами **x0.05**, автоматично вивчають скіли, беруть профу на 20/40/76 lvl, оновлюють екіп і переходять по спотах відповідно до рівня.
- **Торгівля (`AiBotTraderCount = 5`):** частина ботів відкриває реальні лавки купівлі/продажу (`PrivateStore` — банки, соски, SoE, ресурси) у стартових селах і в Гірані, а також приймає прямий `/trade` від гравців.
- **Спілкування (`AiBotChatEnabled = True`):** боти відповідають у ПМ (Whisper), загальний чат, паті-чат, Shout та Trade, а також періодично пишуть у чат про пошук паті й торгівлю.
- **Паті (`AiBotAutoAcceptParty = True`):** будь-якого бота можна запросити в паті (`/invite <Ім'яБота>`). Бот прийме запрошення, перейде за лідером, битиме по асисту (`AssistLeader = True`), а хілери лікуватимуть членів паті.
- **Скіли ботів у паті (`.botskills`):** коли бот у твоєму паті, команда `.botskills` у чаті відкриває список ботів паті. Для кожного можна ввімкнути/вимкнути будь-який активний скіл (`ATK` — б'є ціль, `BUFF` — тримає на собі, `HEAL` — лікує паті), увімкнути всі/жодного, повернути стандарт і вибрати, з якого % HP бот хілить (50–90%, за замовчуванням 70%). Налаштування зберігаються на бота (змінні `AIBOT_PARTY_SKILLS` / `AIBOT_PARTY_HEAL_PCT`) і діють лише поки він у паті з живим гравцем; соло бот фармить стандартними атакуючими скілами.
- **Команди гравця в чаті:**
  - `.play` — вбудований автофарм (автоскіли, підбір, радіус, асист паті-лідеру).
  - `.offlineplay` — офлайн-автофарм після виходу з гри.
  - `.apon` / `.apoff` — автобанки CP / HP / MP (поріг 70%).
  - `.deposit` / `.withdraw` — обмін Adena ↔ Gold Bar (`BankingAutoConvert` на 1.5 млрд).
  - `.premium` — інформація про преміум-акаунт.

## Запуск сервера

1. Запустіть **Docker Desktop**.
2. Виконайте в цій папці:
   ```bash
   cd /Users/ruslankoval/work/l2Server/interlude
   docker compose up -d --build
   ```
3. Логи та керування:
   ```bash
   docker compose logs -f login game
   docker compose down
   ```

> Порти: `2106` (Login), `7777` (Game), `3307` (MariaDB). Автостворення акаунтів увімкнено (`AutoCreateAccounts = True`).

## Підключення клієнта (Protocol 746)

1. Чистий Interlude клієнт / `system`:
   - Повний клієнт: https://www.lineage2.org.uk/download/lineage-interlude-client
   - Чистий `system`: https://lineage2.org.uk/lineage-ii-the-chaotic-throne-interlude-system (для Windows 10/11 краще використати чистий `system` Protocol 746 без GameGuard із Win10/11-фіксом).
2. Налаштуйте `system/l2.ini` на `127.0.0.1` через `../tools/l2ini.py`.
