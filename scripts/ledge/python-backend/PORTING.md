# Porting a template's server to Python

Ledge is the first full-stack template whose server also exists in Python.
This is the recipe for the others. Ledge's port (`scripts/ledge/python-backend`)
is the worked example: open the Java file and its Python twin side by side.

## Layout

```
python-backend/
  pyproject.toml          [tool.codenameone] kind="server", package, main="main"
  src/main.py             builds the app, app.run(port)
  src/<template>/         one Python package per Java package
    app.py                create_app(): blueprints, chores, demo data
    config.py db.py web.py security.py clock.py ids.py text.py domain.py
    <feature>/<service>.py  <feature>/<feature>_endpoint.py
  tests/conftest.py api.py test_*.py
```

Keep the Java package tree and file names (snake_case), so a reviewer can
diff them file by file.

## What stays Java

The `shared` module (REST contract, DTOs, game or business rules) is **not**
ported. Python imports it as `from java.<package> import Class`:

- natively, `scripts/python-backend/build.sh` links the jar in; pass it as
  `CN1_PY_EXTRA_JARS=<shared jar>[:<more>]`;
- under CPython, `scripts/python-backend/javabridge.py` (JPype) starts a JVM
  with the same jars, so the tests run the real rules.

Put every call into the template's Java behind one facade module (Ledge's
`levels.py`) that turns Java results into plain Python values.

The Codename One backend's own Java is imported the same way wherever the
Java server leans on it, so the behaviour is the same code rather than a
copy: JWT signing and keys (`jose.py`), push delivery (`push/broadcasts.py`,
the app kit's senders, so add the `cn1-app-kit-backend` jar to
`CN1_PY_EXTRA_JARS` and to the test class path) and the stores' HTTP calls
(`shop/receipts.py`, `Web`). A Java member named after a Python keyword is
reached with a trailing underscore: `JwsHeader.with_(...)`.

## Mapping

| Java backend | Python |
|---|---|
| `@Entity` / repository | SQLAlchemy 2 declarative class in `domain.py`; queries with `select()` in the service |
| `boolean` column | `SmallInteger` 0/1 (the native SQLite driver has no BOOLEAN) |
| `Instant` column | epoch milliseconds (`BigInteger`) |
| `@Service` bean | module of functions taking the `Session` first |
| `@RestController` + `@GetMapping` | Flask `Blueprint` + `@bp.route`, wrapped in `web.endpoint` |
| `@PreAuthorize`/roles | `@endpoint(auth="player"|"admin"|None)` |
| `@RateLimit` | `@endpoint(limit=(n, seconds, "ip"|"principal"))` |
| `@Transactional` | `endpoint` opens a session per request, commits or rolls back |
| `ResponseStatusException(code, msg)` | `raise Status(code, msg)` -> text/plain body, like Spring |
| record DTO | `dict` built in the Java field order; `web.json_response` writes it with `json.dumps` (`jsonify` sorts keys) |
| `@Scheduled(fixedDelay)` | `web.every(millis, chore)`, run lazily before a request when due |
| `application.properties` / profiles | `config.get(key)`: env var (`a.b-c` -> `A_B_C`), then profile defaults (`CN1_PROFILE`) |
| Spring Authorization Server | `security.py`: `/login`, `/oauth2/authorize` (PKCE S256), `/oauth2/token` (rotating refresh tokens, `id_token` for `openid`), `/oauth2/revoke`, `/oauth2/jwks`, `/userinfo`, `/.well-known/openid-configuration`. Tokens are signed by the backend's own `DefaultJwtEncoder` under the keys `cn1.security.authorizationserver.jwk.keys` names (`jose.py`), so they are the Java server's RS256 JWTs |
| `PasswordEncoder` | PBKDF2-SHA256 (`hashlib.pbkdf2_hmac`) |
| `PushSender` beans (`Services.pushSender`) | the same app-kit senders (`CloudPushSender` over `CloudPush`, console, recording), imported under `java.` and chosen by the same `<t>.push.*` settings |
| `ReceiptValidator` (`StoreReceipts`) | `receipts.py`: the same Apple and Play calls through the backend's `Web` client, and the same `<t>.iap.*` selection |
| `String.hashCode` in seeds | `ids.java_hash` (must match, demo data depends on it) |

Status codes and plain-text error bodies matter: the app's client reads them.
Probe the running Java server (`server.sh run`) with curl when the Java
source leaves a shape unclear.

## Tests

Port every `*Test.java` to `tests/test_*.py`, one function per `@Test`, the
same names in snake_case and the same asserts. `Api.java` becomes `api.py`:

- `player(name)` registers through the service; `admin(name)` adds the role;
- `headers(user)` mints a real access token (`security.access_token`)
  instead of Spring's test `jwt()`;
- `pinned_ticket` / `submit` / `stored` write rows directly, and
  `clock.shift_for_tests` replaces the Java tests' clock tricks.

Also assert the JSON key order once per DTO (`list(body) == [...]`), since
the app's Java DTOs parse by name but order drift hides missing fields.

```
mvn -f scripts/<t>/pom.xml -Dcodename1.platform=backend -pl shared install -DskipTests
pip install flask sqlalchemy pytest JPype1
JAVA_HOME=<jdk17> M2_REPO=<repo> python -m pytest -q scripts/<t>/python-backend/tests
```

## Build and end to end

```
CN1_PY_EXTRA_JARS=scripts/<t>/shared/target/<t>-shared-1.0-SNAPSHOT.jar \
  JAVA17_HOME=<jdk17> JAVA_HOME=<jdk8>    # a JDK home, ending in Contents/Home on macOS \
  scripts/python-backend/build.sh scripts/<t>/python-backend out/server <repo>
CN1_PROFILE=test out/server 18093
scripts/<t>/run-python-e2e.sh --python-server     # Ledge's; copy it
```

`scripts/python-template.py` copies `python-backend/` into the edition when
the template has one. In `.github/workflows/samples.yml` add the two steps
Ledge has: "Run the Python server tests under CPython" and "Run the Python
edition against the Python server", and for a template whose Java tests run
on the databases, "Run the Python server tests on ${{ matrix.database }}"
(Lingo's and Fieldline's: `CN1_TEST_DATABASE_URL` and the two drivers).
A template whose server calls its `shared` module installs it first
(`mvn -pl shared install`), in CI and in `run-python-e2e.sh`.

A template whose server runs races or any server-clocked work on a thread
(Dash's rooms) keeps that state in module variables under a
`threading.RLock`, opens a `db.session()` per call that touches the
database, and starts its ticker thread from `main.py`, never from
`create_server`: the tests then tick by hand and stay single threaded.
`run-python-e2e.sh --python-server` for a template with a `shared` module and
push senders bakes both jars into `CN1_PY_EXTRA_JARS` (the app kit's
`cn1-app-kit-backend` jar, then the shared jar, colon separated). Send JSON as
`application/json; charset=utf-8`, as the Java server does.

## WebSockets

Flask has no sockets. A server with a `@ServerEndpoint` (Tells' `/ws/table`)
serves a FastAPI application with the Flask one mounted under it, so every
HTTP route stays the Flask code the tests drive and only the socket is new
(`scripts/tells/python-backend/src/tells/server.py`):

```python
server = FastAPI()
server.websocket("/ws/table")(table_socket)
server.mount("/", WSGIMiddleware(create_app()))   # from a2wsgi
uvicorn.run(server, host="0.0.0.0", port=port)
```

- The handler is `async` and owns the receive loop. Game code that sends
  from other threads (a ticker, an HTTP route) must not await: give each
  connection an `asyncio.Queue`, feed it with `loop.call_soon_threadsafe`,
  and drain it in a writer task. Closing is a queued `(code, reason)`.
- Close codes and reasons are part of the protocol (4401 for a bad ticket,
  1003 for a binary frame): keep the Java server's.
- A ticker the Java server runs as `@Scheduled` is a daemon thread started
  by `create_server()`, never by `create_app()`, so the HTTP tests stay
  single threaded.
- Test the socket with FastAPI's `TestClient(create_server())`
  (`websocket_connect`); pip install `fastapi uvicorn a2wsgi httpx` beside
  the rest.

## Runtime fixes this port needed

Fix a missing module or a runtime bug where it lives, never in the
template, and hold it with a test:

- `sqlalchemy.pool` was missing from the runtime's site packages
  (`maven/python-transpiler`, conformance test `sqlalchemy_pool`).
- `build.sh --jvm` left sqlite-jdbc off the launcher's class path, so every
  `sqlite3.connect` -- `create_engine("sqlite://")` included -- failed with
  `unable to open database file`. Held by the Flask sample's `/tally`
  route in `scripts/python-backend/e2e-test.sh`.
- pytest's faulthandler aborts on the SIGSEGV the JVM raises and handles
  itself; `pyproject.toml` turns it off (`-p no:faulthandler`).
- Papercut: `sqlalchemy.distinct` (and `Column.distinct()`) was missing, so
  `func.count(distinct(col))` passed under CPython and the native server
  died on import (conformance test `sqlalchemy_distinct`). CPython green
  says nothing about the site packages: run the native e2e.
- `FastAPI.mount` and `a2wsgi.WSGIMiddleware` (also
  `starlette.middleware.wsgi`) were missing, so a Flask server could not
  gain a socket (conformance test `fastapi_mount_flask`).
- Lingo: a Java interface implemented in Python (`class
  CertificateKeys(PdfSignatureProvider)`, the PDF signer). The native
  runtime has it (conformance test `java_subclass`); the transpiler needs
  `codenameone-python-runtime` on the class path it reads, which
  `build.sh` now passes. Under CPython, `javabridge` turns such a class
  into a JPype proxy (`JImplements`) as it is defined. The proxy is a class
  derived from the one written, so its body cannot call `super()` or name
  `__class__`; the bridge says so rather than failing inside Python.
- Lingo: a string literal over 65535 bytes of modified UTF-8 (the seed's
  embedded videos) made javac fail with `constant string too long`. The
  transpiler now builds such a literal at run time from parts that fit
  (conformance test `long_string_literal`).
- Lingo: `LargeBinary(length)` and `TypeEngine.compile(dialect)` were
  missing; MySQL's plain `BLOB` holds 64 KB, so a sized column is
  `BLOB(n)` there (conformance test `sqlalchemy_blob_sizes`).
- Fieldline: the scheduler is the shared module's Java, and the planner
  sets its public fields (`job.windowStart = ...`). Assigning a public Java
  field worked under JPype and failed natively; the bridge now writes
  fields (conformance test `java_interop_fields`). Keep the calls in one
  facade (`field/scheduler.py`) that reads plain Python values back out.
- Fieldline: SQLAlchemy's `Double`, MySQL's `LONGTEXT` and
  `TypeEngine.with_variant` were missing (conformance test
  `sqlalchemy_double_longtext`).
- Fieldline: Java's `Random` seeds the demo week, so `field/java_random.py`
  is a port of `java.util.Random` checked against the JDK bit for bit;
  Python's `random` would seed a different demo week than the Java
  server's.
- Bastion: the native server died on import with `No module named
  'bastion'`: CPython imports a directory without `__init__.py` as a
  namespace package, the native build does not. Give every package,
  the top one included, an `__init__.py`.
- Bastion: `sqlalchemy.Index` was missing and a model's `__table_args__`
  was dropped, so no index (and no unique one) was created. Indexes now
  go with their table -- inline on MySQL, which has no `CREATE INDEX IF
  NOT EXISTS` (conformance test `sqlalchemy_index`). `flask.has_request_context`
  was missing too (`flask_request_context`).
- Bastion: `Session.begin_nested()` (a savepoint: the demo seed and the
  market maker keep going past one refused post) was missing (conformance
  test `sqlalchemy_savepoint`).
- Bastion: SQLite in the tests is one shared connection, so two requests
  on two threads interleaved inside one transaction: both passed the
  account cap, and two audit appends took the same sequence number. The
  Java tests never saw this, because each request had its own connection
  and SQLite's file lock. `db.begin_exclusive()` makes requests (and the
  tests' `api.tx`) take turns on SQLite only; PostgreSQL and MySQL lock rows.
- Bastion: MySQL must run at READ COMMITTED, as the Java server's
  `IsolationCheck` demands; the CI service sets it, a local container needs
  `--transaction-isolation=READ-COMMITTED`.
- Bastion: CPython passes Python `bytes` straight to a Java `byte[]`
  (`Crypto.aesGcmEncrypt`); keep authenticator secrets sealed as the Java
  repository seals them, not in plain text, or a database dump differs
  from the Java server's in what it gives away.
- Bastion: a Java method split into separate `@Transactional` calls
  (SignInGuard's `create` then `countOne`) must stay separate transactions.
  Folded into one, two refused duplicate inserts each kept a shared row
  lock on MySQL and deadlocked on the UPDATE that followed.
- Bastion: `from flask import request` inside a function used to stay the
  bare proxy natively (no attributes, a 500 on every request through it);
  the build now lowers each function scope. A native 500 logs
  `Exception on <path> [<method>]` as Flask does -- read the server log
  before guessing.
- Bastion: a native start that is far slower than CPython is the runtime's
  ORM, not the app. The demo seed (a thousand posts in one session) went
  quadratic until a flush looked only at objects touched since
  `expire_all`; `sample` the process and read the main thread.
- Bastion: `except SomeJavaException as e` used to bind a RuntimeError
  holding only the message; it now binds the Java throwable, so a port can
  read `getReason()` (WebAuthn) as the Java catch does.
- Bastion: an idempotency key raced by two requests is a unique-key
  failure at flush on PostgreSQL and MySQL. Retry inside the money or
  exchange call, as the Java does, never the whole view: the view checks a
  request signature whose nonce the first attempt already spent.
- Bastion: chain mode (`bastion.chain.rpc-url`) drives the same Codename
  One `EvmRpc`, `EvmTransaction` and `SeedSigner` the Java server calls.
  The integration test needs a fresh geth dev node AND a fresh seed per
  database run (the hot wallet and the outside address otherwise carry
  balances over). It found that `SYS_CHAIN_TRANSIT` and
  `CRYPTO_OUT_FAILED` are 17 characters in a 16-character `kind` column;
  the Python schema widens both, and the Java migration has the same bug.
