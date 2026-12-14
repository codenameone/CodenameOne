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

- `Shop.purchasesOf` is not ported. Slice (c) needs it for the admin
  view. It prints `Instant.toString()`, an ISO-8601 time, not epoch
  milliseconds.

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

## Slice (c): admin and the admin channel

Java:

- `admin/`: `AdminEndpoint`, `Moderation`, `Flags`, `AdminChannel`.
- `Shop.purchasesOf` (see above).
- `GameEndpoint.report`.
- `DemoAccounts`: the flag on TROUBLE.

`AdminChannel` is a socket. Serve it the way PORTING.md's WebSockets
section says: FastAPI with the Flask app mounted under it. Slice (d)
needs the same server, so whichever of (c) and (d) lands first writes
`server.py` and switches `main.py` to uvicorn.

Tests: `ModerationTest` (4), `ScaleTest` (1, with `Scale.java`).

## Slice (d): the game socket, races, tickets, e2e, CI

Java:

- `game/`: `GameSocket`, `GameTickets`, `Rooms`, `RaceRoom`, `Seat`,
  `Results` (which calls `progression.after_race`), `Challenges`,
  `Messages`.
- `AccountEndpoint.gameTicket`.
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

## Transpiler gaps

None found in slice (b).

## Until slice (d)

`scripts/python-template.py` copies this directory into Dash's Python
edition whenever it exists. Until slice (d), that edition ships an
incomplete server. Its client still runs against the Java server.
