# The demo applications: where to learn idiomatic Codename One

Codename One ships six complete, production-shaped applications. Each is an app
**and** its server, written by the Codename One team, tested end to end, and kept
building against the current framework. When you are unsure how something is
"meant" to be done -- a screen, a navigation pattern, a live channel, a REST
contract, a test, a theme -- **read how a demo does it before inventing a
pattern.** Copy the shape, not the domain.

## Where the source is

- **If this project was generated from one of these templates in the Initializr**,
  the demo *is* this project: its packages were renamed to yours, but the
  structure below is what you have on disk, and the demo's main class is named
  after your app. Read it locally.
- Otherwise read it on GitHub (no clone needed; fetch the raw file you want):
  `https://github.com/codenameone/CodenameOne/tree/master/scripts/<demo>`, raw
  files at `https://raw.githubusercontent.com/codenameone/CodenameOne/master/scripts/<demo>/<path>`.
- **Eleven of the demos also have a Python edition** (Bastion, Dash, Fieldline, Ledge,
  Lingo, Papercut, Parley, Plaza, Skirmish, Slate, Tells): the same project with the app
  written in Python (`scripts/<demo>/python`, run by `common/src/main/python`) and the
  server in Python too (`scripts/<demo>/python-backend`, Flask, under FastAPI where it has live sockets).
  `shared` and the Java `backend` are the Java template's own. The Initializr shows them
  once Python is the chosen language, and both it and `cn1 new --template <demo>`
  create them. `scripts/python-template.py <demo> <dir>` assembles the same project from the source.
  Where the release offers it, what they create is a pip project instead: `pyproject.toml`
  and `src/` for the app, `server/` (a `pyproject.toml` of its own) for the Python server,
  and the shared Java in `shared/`, which `cn1` compiles into both. `cn1 run` in `server/`
  starts the server and `cn1 run` at the top the app; there is no `pom.xml` or `run.sh`.
- Each demo has an implementor's guide in the developer guide
  (`docs/developer-guide/<Demo>-Implementors-Guide.asciidoc` in the same repository).
  It explains *why* the code is laid out the way it is -- read it before making a
  structural change modeled on a demo.

All seven share this layout, which is itself the first best practice (the games keep their deterministic simulation in `shared`, which the app, server and tests
all compile; it is never a module of its own):

| Module | Holds |
| --- | --- |
| `shared` | The contract: DTOs and `@RestClient` interfaces. The app's build generates the client, the server's build generates the interfaces it implements, so a change one side missed is a compile error. |
| `common` | The application. One codebase for simulator, desktop, Android, iOS and web -- no platform modules. |
| `backend` | The Codename One Backend server (`@RestController`, entities in `domain`, migration scripts in `src/main/resources/db/migration`, runs on SQLite/PostgreSQL/MySQL/MariaDB). |

Run any of them with `CN1_PROFILE=dev backend/server.sh run` and, in another
terminal, `mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase`. The
README of each lists the demo accounts.

## Which demo to read for what

| Demo | What it is | Read it for |
| --- | --- | --- |
| `scripts/wayline` | Ride hailing: rider, driver, admin | Role-based start screens, maps and live markers (`map/`), bottom sheets, wallet and card entry (`pay/`), admin dashboards and charts (`admin/`, `ui/Chart.java`), the reference implementation of the shared-contract full-stack pattern |
| `scripts/savor` | Food delivery: customer, merchant, courier, admin | Catalog/menu browsing, cart and checkout (`customer/`), merchant order queues and menu editing (`merchant/`), two state machines (order + delivery) mirrored between `shared` enums and the server |
| `scripts/bazaar` | Commerce platform: shopper, merchant staff (owner, cashier), platform admin | Storefront, cart and checkout, a merchant back office with products, multi-location inventory, orders, fulfilment, returns, discounts and gift cards, a point of sale with registers and shifts, analytics, a server-rendered SEO storefront, and branded transactional email with PDF attachments (server `notify/`) |
| `scripts/bazaar` | Commerce platform: shopper, merchant staff, cashier, admin | An inventory ledger with conditional reserves that never oversell (server `inventory/`), authorize-then-capture payments (`pay/`), an offline point of sale with an idempotent outbox sync (`pos/Outbox.java`, server `pos/PosSales.java`), a `KanbanBoard` fulfilment board (`merchant/FulfilmentPane.java`), NodeGraph automations (`merchant/AutomationEditor.java`, server `automation/`), charts (`merchant/AnalyticsPane.java`), PDF documents on the server (`docs/`) and the device (`merchant/PickListPdf.java`), HMAC-signed webhooks (`webhook/`), and a server-rendered storefront for search engines (server `web/`) |
| `scripts/parley` | End-to-end encrypted messenger with calls | Chat UI and media (`chat/`, `ui/ChatForm.java`), crypto with core APIs (`crypto/`), WebRTC calls (`com.codename1.webrtc`, `ui/CallScreen.java`), local store (`store/`), push and WebSocket delivery |
| `scripts/reel` | Video streaming: viewer, creator studio, moderation, admin | Video playback and its controls, audio and subtitle tracks (`player/`), protected (DRM) playback and offline downloads, uploads and transcoding jobs (`studio/`), plans, coupons and ads (`pay/`, `admin/`), households, profiles and parental ratings (`viewer/`) |
| `scripts/bastion` | Security-hardened bank and crypto exchange: customer, staff console | Security end to end: sealed key storage, biometric/PIN app lock, certificate pinning, secure windows (`security/`), device-key request signing, passkeys, TOTP and step-up (`security/RequestSigner.java`, server `money/RequestSigning.java`, `account/`), a Security Center that reports each protection's live state (`ui/SecurityCenterForm.java`); a double-entry ledger with idempotency and conditional updates (server `ledger/`), a hash-chained audit log (`audit/`), accounting reports and PDF printing (`books/`, `ui/Printout.java`), an order-matching exchange (`exchange/`), and real Ether custody on an Ethereum node (server `chain/`). Its implementor's guide ends with a security checklist |
| `scripts/pulse` | Gym and studio: member, trainer, front desk, owner | Health and workouts (`com.codename1.health`), a watch companion (`wearable`), rotating QR and NFC door passes (`codescan`, `nfc`), class booking with waitlists and device calendar, households and kids' bookings, an owner dashboard with charts and a desktop master-detail layout, server-side billing with dunning and engagement nudges over push |
| `scripts/slate` | Generic appointment booking for salons, tutors, trainers and consultants: client, provider, front desk, owner | Multi-party availability, slot rules (buffers, gaps, travel time), day, week and agenda views, device and Google, Microsoft and ICS calendar sync, simulated deposits |
| `scripts/fieldline` | Field service and inspections: technician, dispatcher | A scheduling engine in `shared` (`scheduler`) (regret insertion, adaptive large neighbourhood search, repair on time off), the resource timeline and Gantt views of `com.codename1.ui.scheduler` (`dispatch/BoardForm.java`), a route of numbered map markers and background location (`field/TodayForm.java`, `field/Tracker.java`), checklists, camera photos and an AI diagnosis behind the server's key (`field/JobForm.java`, server `ai/`), a `SignatureComponent` sign-off sealed with a hash (`field/SignOffForm.java`), write-only device calendar sync (`field/CalendarSync.java`), and a technician's day that works without a network on `@Synced` entities (`field/FieldWork.java`, `field/SyncForm.java`, server `field/FieldSync.java`) |
| `scripts/lingo` | Language learning: learner, creator, admin | On-device pronunciation scoring word by word (speech recognition and text to speech) and conversation with an AI tutor that falls back from the device to a downloadable model, an opt-in cloud tutor and a scripted partner (`learn/TutorForm.java`, `ai/`), community courses with video, phrase and conversation lessons, live classes over WebRTC (`live/`), simulated payments with a 70% creator share, signed PDF certificates the server signs with the core PDF signing API and `/verify/{id}` checks, XP, streaks, badges and a leaderboard |
| `scripts/plaza` | Social network: member, moderator, admin | One schema-driven app that runs as a microblog, friends feed, pin board or forum: post types, visibility, reactions, comments, feed layout and ordering and moderation are settings the admin edits in the network designer with a live preview (`admin/`, `feed/`), and a server built for a large audience behind a CDN with cache policy, purge by key, batched counters and indexed search, plus a moderation queue |
| `scripts/skirmish` | Real-time 3D card battler | Games: `GameView`/3D rendering (`battle/`), a deterministic simulation in `shared` run by app, server and tests, replays, in-app purchases and rewarded ads (`engage/`), matchmaking over sockets, in-app editors (`forge/`) |
| `scripts/splat` | Team paintball first-person shooter: player, admin console | Games: 3D first-person rendering with `GameView` (`play/`), a deterministic simulation in `shared` that the server runs as the authority while the app predicts and reconciles (`play/OnlineDriver`), lag-compensated hits, bots inside the rules, parties with voice, crews and replays over sockets (`net/`, `game/`), in-app purchases and rewarded ads (`engage/`) |
| `scripts/papercut` | Twin-stick arena shooter on a sheet of paper: player, admin console | Games: 2D `GameView` with twin sticks, keys and gamepad (`play/`), the whole simulation in one class with no UI (`play/Arena`), score plausibility checked on the server with no rules module (`ScoreBounds`), daily seeded sheet, boards, in-app purchases and rewarded ads (`engage/`) |
| `scripts/ledge` | 2D/2.5D platformer: player, level editor, admin console | Games: `com.codename1.gaming.platformer` (deterministic sim shared with the server, `PlatformView`, 2.5D), runs verified by server replay, ghosts and races, solver-proven levels, on-device editor, AI level generation with fallback, death heat map, boards, shop, push |
| `scripts/tells` | Texas Hold'em battle royale: player, poker face trainer, admin console | Games: 3D table with `GameView`, `Model`, `ParticleEmitter` and `com.codename1.gpu` meshes and materials, a poker engine shared with the server, which deals and judges every hand, camera-based poker face trainer, royale and private tables over WebSocket, coin wallet, shop, boards |
| `scripts/dash` | Endless runner with a 2D-to-3D camera swing: player, track editor, admin console | Games: a deterministic simulation in `shared` run by app, server and tests, with the server re-simulating every submitted run to verify leaderboard scores (`game/`, `progress/`), live races with voice over sockets (`net/`), crews, friends and level packs (`social/`), a track editor (`forge/`), in-app purchases and rewarded ads (`engage/`, `shop/`) |

## Patterns the app demos share (copy these)

Wayline, Savor, Parley and Reel follow all of these, except that Reel has no live
channel: playback reports progress over REST heartbeats instead. Skirmish and Dash are games and differ:
their socket is `net/GameLink.java` rather than `live/LiveChannel.java`, and they have
no `Prefs`, `Telemetry` or l10n bundles. Bastion has no live channel or
`Telemetry` (a bank sends no analytics and pulls its data on demand), and its
`net/Guard.java` adds the pinning and host allow-list every request goes through.

- **Thin entry class.** `<pkg>/<App>.java` extends `Lifecycle`; configuration in
  `AppConfig`, preferences in `Prefs`, opt-in analytics in `Telemetry`.
- **One networking layer.** `net/Net.java` + `net/Api.java` wrap the generated
  `@RestClient`s, `net/Session.java` holds the signed-in state; screens never
  build URLs or parse JSON themselves.
- **Live updates through one channel.** `live/LiveChannel.java` owns the
  WebSocket and fans events out on the EDT; screens subscribe rather than poll.
- **UI helpers instead of repeated code.** `ui/Ui.java`, `ui/Layouts.java`,
  `ui/Nav.java`, `ui/Look.java`, `ui/BottomSheet.java`; loading
  placeholders are the core `com.codename1.components.Skeleton`. Look for an existing helper before adding a component.
- **Theme driven by variables.** `common/src/main/css/theme.css` opens with a
  block of variables (colors, corner radius) everything else is drawn from; dark
  mode and color schemes swap those, not individual rules.
- **Localized from day one.** All text in `common/src/main/l10n` bundles,
  including an RTL language (Hebrew), so layouts are checked mirrored.
- **Tested end to end.** `run-e2e.sh` starts the server on the `test` profile
  and drives the app in the simulator; screenshots land in `target/e2e-shots`.
  Backend tests run with `-Dcodename1.platform=backend test`.

When you borrow from a demo, keep its conventions consistent with the code
already in this project; do not paste a demo's domain classes wholesale.
