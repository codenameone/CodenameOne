# Dash's Python server: what is ported and what is left

Dash's Java server (`../backend`, 109 files) is ported in four slices.
Follow `scripts/ledge/python-backend/PORTING.md`. Each Java file has a
snake_case twin in the same package. Each `*Test.java` has a
`tests/test_*.py` with the same test names in snake_case.

Run the tests under CPython as PORTING.md says. Set
`CN1_TEST_DATABASE_URL` to run them on PostgreSQL or MySQL, as
`tests/conftest.py` explains.

## Shared ground (slice a)

- `domain.py` already has every table of `db/migration` V1 to V7, so a
  later slice adds services, not tables. The migrations' secondary
  indexes are left out on purpose: Codename One's SQLAlchemy runtime
  creates no indexes (`index=True` and `Index` are never emitted by
  `create_all`). Adding them belongs in `maven/python-transpiler`'s
  site packages, with a conformance test, before they are declared here.
- `web.endpoint(auth="player"|"admin"|None, limit=(n, seconds, "ip"|"principal"))`.
  This is the security config's rules, as in Ledge.
- `app.BLUEPRINTS` lists the endpoint modules. A slice appends its own
  modules, adds its `@Scheduled` jobs in `create_app` with `web.every`,
  and adds its start-up configuration checks there too.
- `account/demo_accounts.py` seeds the four demo accounts with their
  `Progression.seedDemo` history. Its docstring says what the later
  slices add to it.
- `ids.java_hash` is Java's `String.hashCode`. `progress/goals.py` picks
  the daily quests with it, and `test_progress.py` holds them to picks
  computed with the JDK.

## Slice (a): done

Shell: `Services` (the receipt choice; `shop/receipts.py`),
`SecurityConfig`, `SignInCodePage` (`security.py`, `jose.py`), `Roles`,
`Ids` (`ids.py`), `Clock` (`clock.py`) and the profiles
(`config.py`, `application*.properties`).

Ported:

- `account/`: `Accounts`, `AccountEndpoint` (register, me, profile),
  `DemoAccounts` (its accounts only) and `Lists`.
- `progress/`: `Goals`, `Progression` and `ProgressEndpoint`.
- `shop/`: `Catalog`, `Shop`, `ShopEndpoint`, `ReceiptValidator`,
  `SimulatedReceipts`, `MisconfiguredReceipts` and `StoreReceipts`.
- `game/GameEndpoint`: only `runner` and `saveRunner`, because
  `AccountTest` covers them.
- The repositories these use (`ProfileRepository.hold`,
  `StorePurchaseRepository`, `ProgressRepository`) are queries in the
  services.
- `domain/`: every entity.

Tests: `AccountTest` (4), `ShopTest` (3) and `ProgressTest` (2 of 3).
`test_web_sign_in.py` (12) is Lingo's sign-in test, kept because
`security.py` is our own Python. `test_progress.py` also checks that
quest picks match the JDK's.

Stubs a later slice replaces:

- None left: `Shop.purchasesOf` is slice (c)'s, done.

## Slice (b): done

Ported (every Java file has its snake_case twin):

- `forge/`: `Forge`, `ForgeEndpoint`, `Levels`, `Scores`.
- `social/`: `SocialEndpoint`, `Referrals` (the stub is gone: `played`
  pays the inviter), `Crews`, `Promotion`, `Pipelines`, `Insights`,
  `Audience`.
- `push/`: `PushDevices`, `GamePushes`, and `sender.py` for
  `Services.pushSender`, which `create_app` calls so a misconfigured
  provider is named at start-up.
- `AccountEndpoint.registerPush` and `unregisterPush`.
- `GameEndpoint`: leaderboard, scores, ghost, daily, the crews routes
  and the replay route (a leaderboard run or a race), which `ScoresTest`
  uses.
- `DemoAccounts`: the FIELD runners' verified bot runs, the spotlight and
  the two pipelines. `account/demo_history.py` is the whole of
  `DemoHistory`: its races and its store purchases. `HistorySeeding` is
  not left for slice (d).
- `Pipelines.run_all` is the hourly `@Scheduled` job, registered in
  `create_app` with `web.every`.
- The repositories behind these are queries in the services.

The game rules stay Java. `rules.py` is the one module that imports the
`shared` module under `java.`; the rest of the server sees plain Python
values. Java's public fields are read and written only there. Seeds are
Java `long`s, so arithmetic on them goes through `rules.wrap`.

Tests: `ForgeTest` (6), `ScoresTest` (4), `SocialTest` (5) and
`CityTest` (1), with `runs.py` for `Runs.java`. Admin routes are slice
(c), so the steps the Java tests take through them (`/api/admin/forge/*`,
`/api/admin/promote/*`, `/api/admin/reports`, `/api/admin/query`,
`/api/admin/pipelines`) call the services those routes call, through
`api.service`. Slice (c) adds the routes and may put the HTTP steps back.
The 403 checks on those routes belong to (c) too.

Run them with the `dash-shared` jar on `DASH_CLASSPATH` next to the core,
backend and app-kit jars (`tests/conftest.py`). A test starts from a new
database and seeds the field, which costs a few seconds; the suite takes
minutes on a real database.

## Slice (c): done

Ported (every Java file has its snake_case twin):

- `admin/`: `AdminEndpoint` (all 22 routes of `/api/admin/**`, which
  `@endpoint(auth="admin")` guards: 403 for a player, 401 for no token),
  `Moderation` (with the `liftExpired` job, `web.every(60000, ...)`), `Flags`
  and `AdminChannel`.
- `Shop.purchases_of`, printing `Instant.toString()` (`clock.instant`).
- `GameEndpoint.report` (`POST /api/reports`) and `GameEndpoint.summaries`.
- `DemoAccounts`: the flag on TROUBLE.
- `server.py` and `main.py`: FastAPI with the Flask application mounted
  under it, served by uvicorn. `/ws/game` is the one socket.

Slice (d) needs only to add to what is here:

- `game/game_socket.py` answers `ready`, `ping` and the error for text that
  is not JSON, closes 4401 for a bad ticket and 1003 for a binary frame, and
  registers an admin with `AdminChannel` (so the console gets
  `{"type":"flag",...}` live). Its remaining messages are slice (d)'s.
- `game/game_tickets.py` (`GameTickets`, with its sweep job) and
  `POST /api/game/ticket` are in, because the socket cannot open without
  them.
- `game/rooms.py` is the stub the console reads (`online`, `live`, `kick`:
  an empty server). Slice (d) replaces it with `Rooms`, which calls
  `admin_channel.add` and `.remove` for an admin's socket in place of
  `game_socket`'s direct calls, and `Flags.auto` from `Results`.
- `sockets.py` is the `Connection` (a queue on the socket's event loop, so a
  ticker thread or an HTTP route can send) every live feature shares.

Tests: `ModerationTest` (4) and `ScaleTest` (1, counting statements and
rows as Tells' does; `Scale.java`'s probe is the engine's event hooks).
`test_admin_socket.py` adds what the Java tests reach by other means: the
socket (ticket once, ping, binary frame, a flag reaching the connected
admin and nobody else), the 403 on every console route, the report route
(404, 400, 409) and `purchasesOf`'s text.

The steps `test_forge.py` and `test_social.py` take through the services
(slice b's note) still do; the routes are there now and `test_admin_socket.py`
covers them.

## Slice (d): the game socket, races, tickets, e2e, CI

Java:

- `game/`: the rest of `GameSocket` (see slice c), `Rooms` (replacing the
  stub), `RaceRoom`, `Seat`,
  `Results` (which calls `progression.after_race`), `Challenges`,
  `Messages`.
- `GameEndpoint`'s history and challenge routes (the replay route is
  already in, from slice (b)).

Tests:

- `OnlineRaceTest` (6) and `GameSocketTest` (2), with `Runs.java`.
- `ProgressTest.aRaceCountsTowardsQuestsAndExperience`, which needs
  `Rooms`.

Then the end-to-end run and CI:

- `run-python-e2e.sh --python-server`, copied from Ledge.
- The `samples.yml` steps:
  - "Run the Python server tests under CPython".
  - "Run the Python edition against the Python server".
  - "Run the Python server tests on ${{ matrix.database }}". Dash's Java
    tests run on postgresql and mysql there. Use Lingo's step.

## Native build and smoke run, slice (b)

`build.sh` builds the server natively. Push uses the app-kit senders, so
`CN1_PY_EXTRA_JARS` must name the `cn1-app-kit-backend` jar as well as
`dash-shared`, joined with a colon. Without it the build stops with "no
Java class ...CloudPushSender".

A smoke run of the native binary under `CN1_PROFILE=test` answered 200 on
`/api/daily`, `/api/leaderboard`, `/api/scores`, `/api/ghost`,
`/api/forge/packs`, `/api/crews` (GET and POST), `/api/social/friends`,
`/api/social/spotlight`, `/api/social/invite` and `/api/account/push`.

## Native build and smoke run, slice (c)

The same `build.sh` line builds the server with the socket (FastAPI with
Flask mounted, served by uvicorn: the transpiler bridges it as it does
Tells'). A smoke run of the binary under `CN1_PROFILE=test` answered 200 on
all eleven console GETs and `POST /api/admin/query`, 403 for a player and
401 for no token on `/api/admin/stats`, 200 on a WARN action and 400 on an
admin acting on themselves. `POST /api/game/ticket` then opened
`/ws/game`: `ready`, then `pong` for a `ping`, and a bad ticket closed
with 4401. The live `flag` message is held by `test_admin_socket.py` under
CPython only: raising a flag natively needs a race, which is slice (d).

## Transpiler gaps

None found in slices (b) and (c).

## Until slice (d)

`scripts/python-template.py` copies this directory into Dash's Python
edition whenever it exists. Until slice (d), that edition ships an
incomplete server. Its client still runs against the Java server.
