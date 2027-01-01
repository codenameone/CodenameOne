/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.backend;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/// Where a server's settings come from, in one resolution order.
///
/// The shape is the one a Spring Boot developer already knows, because the
/// problem is the same one: the SAME code has to run against a SQLite file on a
/// laptop and a managed PostgreSQL in production, and the difference between those
/// two cannot live in the source. It lives here.
///
/// ```
/// # application.properties, committed
/// cn1.datasource.url=${DATABASE_URL}
/// cn1.server.port=8080
///
/// # application-dev.properties, also committed
/// cn1.datasource.url=:memory:
/// ```
///
/// ```
/// CN1_PROFILE=dev ./server                       # SQLite, nothing installed
/// DATABASE_URL=postgres://user:pw@db/app ./server # production
/// ```
///
/// A key is looked for in this order, and the first layer that has it wins:
///
/// 1. a system property of exactly that name (`-Dcn1.server.port=9000`),
///   which only the local JVM loop can set;
///
/// 2. an environment variable of the name in upper case with dots as
///   underscores (`CN1_SERVER_PORT`), which is how a container sets
///   one;
///
/// 3. the environment variable a platform already sets for it, where one
///   exists: `PORT` and `DATABASE_URL` are set for you by every
///   PaaS worth the name, and a server that ignored them would need a
///   wrapper script to start at all;
///
/// 4. `application-<profile>.properties`;
///
/// 5. `application.properties`;
///
/// 6. the module's `application.properties` as the build compiled it into the
///   server, so a binary with no file beside it still has the committed
///   settings, and a file or the environment can still change any of them;
///
/// 7. the default the caller passed in.
///
/// A test started by `@BackendTest` adds one layer above all of these: the
/// settings the test itself names. A test that asks for a free port or an
/// in-memory database gets one even in a shell that exports `PORT` or
/// `DATABASE_URL`.
///
/// A value may reference an environment variable as `${NAME}` or
/// `${NAME:fallback}`. That resolution happens when the value is READ
/// rather than when the file is loaded, which is what lets a committed
/// application.properties name a variable that only production sets: the dev
/// profile overrides the key, so the unset variable is never looked at. A
/// reference that IS read and cannot be resolved is an error rather than a value
/// with a dollar sign in it -- the alternative is a server that tries to open a
/// SQLite file named "${DATABASE_URL}".
///
/// Nothing here is required. A binary with no properties file beside it reads
/// its whole configuration from the environment, which is the normal shape for a
/// container built FROM SCRATCH: there is no file next to the binary because there
/// is nothing next to the binary.
public final class Config {
    /// Which profile is active. Defaults to "default".
    public static final String PROFILE = "cn1.profile";
    /// The directory the properties files are read from. Defaults to ".".
    public static final String LOCATION = "cn1.config.location";

    /// The port to listen on. Also read from PORT.
    public static final String SERVER_PORT = "cn1.server.port";
    /// The address to listen on: `127.0.0.1` for this machine only. Unset, the
    /// server listens on every interface.
    public static final String SERVER_ADDRESS = "cn1.server.address";
    /// The listen backlog.
    public static final String SERVER_BACKLOG = "cn1.server.backlog";
    /// The size of the request thread pool.
    public static final String SERVER_WORKERS = "cn1.server.workers";
    /// How long a stop waits for requests in flight, in milliseconds.
    public static final String SERVER_SHUTDOWN_MILLIS = "cn1.server.shutdownTimeoutMillis";
    /// A PEM certificate chain to terminate TLS with.
    public static final String TLS_CERTIFICATE = "cn1.server.tls.certificate";
    /// The private key for [#TLS_CERTIFICATE].
    public static final String TLS_KEY = "cn1.server.tls.key";
    /// How many streams of one HTTP/2 connection are served at the same time;
    /// further streams wait for one of them to be answered. 32 unless set, and
    /// in pool mode never more than half of [#SERVER_WORKERS].
    public static final String HTTP2_STREAM_PARALLELISM = "cn1.http2.stream.parallelism";
    /// How many HTTP/2 streamed response bodies (event streams, chunked
    /// downloads) may be written at the same time across the whole process
    /// with a thread pool, each on a thread of its own. 256 unless set; a
    /// stream past it is reset and the client may retry it.
    public static final String HTTP2_BODY_WRITERS = "cn1.http2.body.writers";
    /// Whether to offer HTTP/2 through ALPN when TLS is terminated here.
    public static final String TLS_HTTP2 = "cn1.server.tls.http2";
    /// Whether TLS clients are asked for a certificate: `none` (the default),
    /// `want`, or `need`, which also refuses a client that sends none. The
    /// handshake accepts any certificate; [HttpServer.Request#isPeerCertificateVerified]
    /// says whether it chained to [#TLS_CLIENT_CA].
    public static final String TLS_CLIENT_AUTH = "cn1.server.tls.clientAuth";
    /// A PEM bundle of the certificate authorities client certificates are
    /// verified against.
    public static final String TLS_CLIENT_CA = "cn1.server.tls.clientCa";
    /// The header a TLS-terminating proxy puts the client's certificate in, as
    /// URL-encoded PEM (nginx's `$ssl_client_escaped_cert`). Read only from a
    /// trusted proxy (`cn1.server.forwardHeaders` and
    /// `cn1.server.trustedProxies`); unset, no header is read.
    public static final String CLIENT_CERTIFICATE_HEADER = "cn1.server.clientCertificateHeader";
    /// The header in which that proxy says whether it verified the
    /// certificate: a forwarded certificate counts as verified only when this
    /// header says `SUCCESS` (nginx's `$ssl_client_verify`).
    public static final String CLIENT_CERTIFICATE_VERIFY_HEADER = "cn1.server.clientCertificateVerifyHeader";

    /// A directory to serve static files from.
    public static final String STATIC_ROOT = "cn1.static.root";
    /// The path prefix those files are served under. Defaults to /static.
    public static final String STATIC_PREFIX = "cn1.static.prefix";
    /// The file a directory request is answered with. Defaults to index.html.
    public static final String STATIC_INDEX = "cn1.static.index";
    /// The Cache-Control header those files carry.
    public static final String STATIC_CACHE_CONTROL = "cn1.static.cacheControl";

    /// The directory holding the app's web build, which the server answers with
    /// at [#WEBAPP_PATH] after every route and every static file. Defaults to
    /// `webapp` in the working directory, and is served only when it holds an
    /// `index.html`; a directory named here that does not is a start-up error.
    public static final String WEBAPP_ROOT = "cn1.webapp.root";
    /// The application route a request nothing served is dispatched to, with the
    /// [com.codename1.backend.web.RequestDispatcher] attributes set, as Spring
    /// Boot forwards to its error controller. Defaults to /error; empty turns
    /// the dispatch off. Ignored when no route answers that path.
    public static final String ERROR_PATH = "cn1.server.error.path";
    /// The path the web build is served under. Defaults to /.
    public static final String WEBAPP_PATH = "cn1.webapp.path";
    /// The Cache-Control header the web build's files carry. Defaults to
    /// no-cache: the files keep their names from one build to the next, so a
    /// browser has to ask whether its copy is still the current one.
    public static final String WEBAPP_CACHE_CONTROL = "cn1.webapp.cacheControl";
    /// Set to false to keep the server from looking for a web build at all.
    public static final String WEBAPP_ENABLED = "cn1.webapp.enabled";

    /// The database, as a SQLite path or a PostgreSQL or MySQL URL. Also read from
    /// DATABASE_URL.
    public static final String DATASOURCE_URL = "cn1.datasource.url";
    /// The database of each tenant, a URL with `${tenant}` in it, for
    /// [com.codename1.backend.tenancy.TenantDataSources#fromConfig]. Unset, every
    /// tenant uses [#DATASOURCE_URL], which suits a schema per tenant.
    public static final String TENANCY_DATASOURCE_URL = "cn1.tenancy.datasource.url";
    /// A statement each tenant's connections run as they open, with `${tenant}`
    /// in it, such as `SET search_path TO ${tenant}`.
    public static final String TENANCY_CONNECTION_INIT = "cn1.tenancy.datasource.init";
    /// How many connections each tenant's pool holds.
    public static final String TENANCY_POOL_SIZE = "cn1.tenancy.datasource.pool.size";
    /// How many tenant pools stay open at once.
    public static final String TENANCY_MAX_POOLS = "cn1.tenancy.datasource.maxPools";
    /// How many connections the pool holds.
    public static final String DATASOURCE_POOL_SIZE = "cn1.datasource.pool.size";
    /// How long a borrow waits for a free connection, in milliseconds.
    public static final String DATASOURCE_BORROW_MILLIS = "cn1.datasource.pool.borrowTimeoutMillis";
    /// How long SQLite waits on a locked database, in milliseconds.
    public static final String DATASOURCE_BUSY_MILLIS = "cn1.datasource.busyTimeoutMillis";
    /// A statement every connection runs as it opens and again each time it is
    /// taken from the pool, such as `PRAGMA synchronous=FULL` or
    /// `SET statement_timeout = 5000`. None unless set.
    public static final String DATASOURCE_CONNECTION_INIT = "cn1.datasource.init";
    /// Whether the generated daos create their tables at start-up. Defaults to
    /// true on a development profile and false everywhere else: a laptop wants a
    /// schema without being asked, and production wants its migrations run by
    /// whatever runs migrations.
    public static final String ORM_CREATE_TABLES = "cn1.orm.createTables";
    /// Whether start-up checks the entity mappings against the existing schema,
    /// after migrations and table creation, and refuses to serve when a table or
    /// column is missing or a mapping is unsupported. On unless set; see
    /// [com.codename1.orm.session.SchemaReport].
    public static final String ORM_VALIDATE_SCHEMA = "cn1.orm.validateSchema";

    /// Whether pending migrations run at start-up. Defaults to true when the build found
    /// migrations or a library registered some, which is the only time there is anything to
    /// run. See [Migrations].
    public static final String FLYWAY_ENABLED = "cn1.flyway.enabled";
    /// The application's schema history table. `flyway_schema_history` unless set.
    public static final String FLYWAY_TABLE = "cn1.flyway.table";
    /// Whether a database that has tables and no history is adopted at the baseline version
    /// instead of refused. Off unless set.
    public static final String FLYWAY_BASELINE_ON_MIGRATE = "cn1.flyway.baselineOnMigrate";
    /// The version an adopted database is taken to be at. `1` unless set.
    public static final String FLYWAY_BASELINE_VERSION = "cn1.flyway.baselineVersion";
    /// The description written on the baseline row.
    public static final String FLYWAY_BASELINE_DESCRIPTION = "cn1.flyway.baselineDescription";
    /// Whether applied migrations are checked against the scripts before migrating. On
    /// unless set.
    public static final String FLYWAY_VALIDATE_ON_MIGRATE = "cn1.flyway.validateOnMigrate";
    /// Whether a migration older than the newest applied one is applied instead of refused.
    public static final String FLYWAY_OUT_OF_ORDER = "cn1.flyway.outOfOrder";
    /// Whether dropping the whole schema through [com.codename1.migration.Migrator#clean()]
    /// is refused. On unless set.
    public static final String FLYWAY_CLEAN_DISABLED = "cn1.flyway.cleanDisabled";
    /// The highest version to migrate to; `latest`, the default, means all of them.
    public static final String FLYWAY_TARGET = "cn1.flyway.target";
    /// Whether a schema migrated by a newer build is tolerated. On unless set, because a
    /// rolling deployment runs the old build against the new schema.
    public static final String FLYWAY_IGNORE_FUTURE_MIGRATIONS = "cn1.flyway.ignoreFutureMigrations";
    /// The name recorded as having applied each migration. The database user unless set.
    public static final String FLYWAY_INSTALLED_BY = "cn1.flyway.installedBy";
    /// How many one-second attempts to wait for another process that is migrating. 50 unless
    /// set.
    public static final String FLYWAY_LOCK_RETRY_COUNT = "cn1.flyway.lockRetryCount";
    /// Whether `${name}` placeholders are replaced in migration scripts; true unless set.
    public static final String FLYWAY_PLACEHOLDER_REPLACEMENT = "cn1.flyway.placeholderReplacement";
    /// What opens a placeholder; `${` unless set.
    public static final String FLYWAY_PLACEHOLDER_PREFIX = "cn1.flyway.placeholderPrefix";
    /// What closes a placeholder; `}` unless set.
    public static final String FLYWAY_PLACEHOLDER_SUFFIX = "cn1.flyway.placeholderSuffix";
    /// The prefix of placeholder values: `cn1.flyway.placeholders.role=reader` replaces `${role}`.
    public static final String FLYWAY_PLACEHOLDERS = "cn1.flyway.placeholders.";

    /// The profiles that mean "this is somebody's laptop or a test".
    private static final String[] DEVELOPMENT_PROFILES = {"dev", "development", "test", "local"};

    /// The environment variables a platform sets whether or not it has heard of
    /// Codename One. Pairs of key then variable.
    private static final String[] WELL_KNOWN_ENVIRONMENT = {
        SERVER_PORT, "PORT",
        DATASOURCE_URL, "DATABASE_URL",
        // The OpenTelemetry SDK's own variables, which every collector's
        // documentation, every operator and every deployment template already
        // uses. The keys are com.codename1.backend.otel.OtlpTracer's; they are
        // spelled out here because this table is where the environment is mapped.
        "cn1.otel.disabled", "OTEL_SDK_DISABLED",
        "cn1.otel.endpoint", "OTEL_EXPORTER_OTLP_ENDPOINT",
        "cn1.otel.traces.endpoint", "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT",
        "cn1.otel.headers", "OTEL_EXPORTER_OTLP_HEADERS",
        "cn1.otel.traces.headers", "OTEL_EXPORTER_OTLP_TRACES_HEADERS",
        "cn1.otel.protocol", "OTEL_EXPORTER_OTLP_PROTOCOL",
        "cn1.otel.traces.protocol", "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL",
        "cn1.otel.service.name", "OTEL_SERVICE_NAME",
        "cn1.otel.resource.attributes", "OTEL_RESOURCE_ATTRIBUTES",
        "cn1.otel.sampler", "OTEL_TRACES_SAMPLER",
        "cn1.otel.sampler.arg", "OTEL_TRACES_SAMPLER_ARG",
        "cn1.otel.queue.size", "OTEL_BSP_MAX_QUEUE_SIZE",
        "cn1.otel.batch.size", "OTEL_BSP_MAX_EXPORT_BATCH_SIZE",
        "cn1.otel.export.delayMillis", "OTEL_BSP_SCHEDULE_DELAY",
        "cn1.otel.metrics.endpoint", "OTEL_EXPORTER_OTLP_METRICS_ENDPOINT",
        "cn1.otel.metrics.headers", "OTEL_EXPORTER_OTLP_METRICS_HEADERS",
        "cn1.otel.metrics.protocol", "OTEL_EXPORTER_OTLP_METRICS_PROTOCOL",
        "cn1.otel.metrics.intervalMillis", "OTEL_METRIC_EXPORT_INTERVAL",
    };

    private final Properties profileFile;
    private final Properties baseFile;
    private final Properties compiled;
    private final Properties overrides;
    private final String profile;
    private final List loadedFrom;
    /// Where load() read the files, or null for a configuration with none.
    private String directory;
    /// Whether the process or the base file named the profile; when neither did,
    /// a compiled-in `cn1.profile` is the one that applies.
    private boolean profileChosen = true;

    private Config(Properties baseFile, Properties profileFile, String profile, List loadedFrom) {
        this(baseFile, profileFile, new Properties(), profile, loadedFrom);
    }

    private Config(Properties baseFile, Properties profileFile, Properties compiled,
                   String profile, List loadedFrom) {
        this(baseFile, profileFile, compiled, new Properties(), profile, loadedFrom);
    }

    private Config(Properties baseFile, Properties profileFile, Properties compiled,
                   Properties overrides, String profile, List loadedFrom) {
        this.overrides = overrides;
        this.baseFile = baseFile;
        this.profileFile = profileFile;
        this.compiled = compiled;
        this.profile = profile;
        this.loadedFrom = loadedFrom;
    }

    /// This configuration over a bottom layer of compiled-in values: pairs of
    /// key and value, in that order, which every other layer overrides. The
    /// generated entry point passes what the settings annotations say.
    Config withCompiledDefaults(String[] keysAndValues) throws IOException {
        if (keysAndValues == null || keysAndValues.length == 0) {
            return this;
        }
        if (keysAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("Compiled settings come in key and value pairs");
        }
        Properties merged = new Properties();
        merged.putAll(compiled);
        for (int iter = 0 ; iter < keysAndValues.length ; iter += 2) {
            merged.setProperty(keysAndValues[iter], keysAndValues[iter + 1]);
        }
        String active = profile;
        Properties activeFile = profileFile;
        String compiledProfile = merged.getProperty(PROFILE);
        if (!profileChosen && compiledProfile != null) {
            // The packaged server's committed application.properties names the
            // profile, and nothing above it does: no CN1_PROFILE, no file beside
            // the binary. load() had already settled on "default" by then, so the
            // binary ran -- @Profile beans, datasource defaults, management -- as a
            // profile its own settings never asked for. Expanded against the
            // compiled layer, as a file's value is against its file.
            String named = new Config(baseFile, new Properties(), merged, overrides, "default",
                    new ArrayList()).expand(compiledProfile, PROFILE, 0);
            if (named.length() > 0 && !named.equals(profile)) {
                active = named;
                activeFile = directory == null ? new Properties()
                        : read(directory, "application-" + named + ".properties", loadedFrom);
            }
        }
        Config out = new Config(baseFile, activeFile, merged, overrides, active, loadedFrom);
        out.directory = directory;
        out.profileChosen = profileChosen;
        return out;
    }

    /// Reads the configuration for this process: the active profile, then the two
    /// properties files, from [#LOCATION] or the working directory.
    public static Config load() throws IOException {
        String location = fromProcess(LOCATION);
        return load(location == null ? "." : location);
    }

    /// Reads the configuration from properties files in `directory`.
    public static Config load(String directory) throws IOException {
        List loadedFrom = new ArrayList();
        Properties base = read(directory, "application.properties", loadedFrom);
        // The profile is settled BEFORE the profile file is read, and the base
        // file gets a vote: a project whose default is development says so once,
        // in the file, rather than in every developer's shell.
        String profile = fromProcess(PROFILE);
        boolean chosen = profile != null || base.getProperty(PROFILE) != null;
        if (profile == null) {
            profile = base.getProperty(PROFILE);
            if (profile != null) {
                // EXPANDED, like every other value read from a file. Without
                // this, "cn1.profile=${CN1_DEFAULT_PROFILE:dev}" made the
                // literal text the profile name: the server looked for
                // application-${CN1_DEFAULT_PROFILE:dev}.properties, found
                // nothing, and ran on a profile that is not a development one --
                // so the in-memory datasource and table creation were off and
                // the reason was a filename nobody reads.
                //
                // Against the BASE FILE ALONE, because that is everything which
                // exists at this point: the profile file has not been chosen
                // yet, and a profile referring to a key inside the file it
                // selects would be circular.
                profile = new Config(base, new Properties(), "default", new ArrayList())
                        .expand(profile, PROFILE, 0);
            }
        }
        if (profile == null || profile.length() == 0) {
            profile = "default";
        }
        Properties profileFile = read(directory, "application-" + profile + ".properties",
                loadedFrom);
        Config out = new Config(base, profileFile, profile, loadedFrom);
        out.directory = directory;
        out.profileChosen = chosen;
        return out;
    }

    /// A configuration with no files behind it, holding exactly what it is given.
    /// The process environment still wins over it, for the same reason it wins
    /// over a file: the deployment has the last word.
    public static Config of(Properties values, String profile) {
        Properties empty = new Properties();
        return new Config(values == null ? empty : values, empty,
                profile == null || profile.length() == 0 ? "default" : profile,
                new ArrayList());
    }

    /// A configuration whose `values` win over every other layer, the process
    /// environment included: what a test names for itself. Reached through
    /// `BackendAccess` by the test support, and by nothing a server runs.
    static Config overriding(Properties values, String profile) {
        Properties top = new Properties();
        if (values != null) {
            top.putAll(values);
        }
        return new Config(new Properties(), new Properties(), new Properties(), top,
                profile == null || profile.length() == 0 ? "default" : profile,
                new ArrayList());
    }

    /// The active profile: "default" unless something named another.
    public String getProfile() {
        return profile;
    }

    /// Whether the active profile is a development one -- dev, development, test
    /// or local.
    ///
    /// This decides two defaults and nothing else: an unconfigured database
    /// becomes an in-memory SQLite one rather than a refusal, and the ORM creates
    /// its tables. Both are wrong in production and right on a laptop, and both
    /// are overridable by naming the key.
    public boolean isDevelopmentProfile() {
        for (String development : DEVELOPMENT_PROFILES) {
            if (development.equalsIgnoreCase(profile)) {
                return true;
            }
        }
        return false;
    }

    /// The value for `key`, or null when no layer has one.
    public String get(String key) throws IOException {
        return get(key, null);
    }

    /// A path a handler of the server's own answers, in the canonical form every
    /// request target is compared in: escaped unreserved characters decoded,
    /// other escapes upper-cased. Compared as configured, `/%6dcp` was announced
    /// and never matched a request, which reaches handlers as `/mcp`.
    public String getRoutePath(String key, String fallback) throws IOException {
        String value = get(key, fallback);
        return value == null ? null : HttpServer.canonicalDeclaredPath(value.trim());
    }

    /// A secret that clients present in a request header -- a bearer token -- or
    /// null when no layer has one.
    ///
    /// Refused when no request could carry it exactly: the request parser rejects
    /// a control character in a header value and trims surrounding spaces and
    /// tabs, so a token read with a secret file's trailing newline would answer
    /// every request 401 while the server looked healthy. The value stays out of
    /// the message; it is a secret.
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the value holds a control character, or leading or
    /// trailing whitespace
    public String getHeaderSecret(String key) throws IOException {
        String value = get(key);
        if (value == null || value.length() == 0 || sendableFieldValue(value)) {
            return value;
        }
        throw new IOException(key + " holds a control character or leading or trailing "
                + "whitespace, so no request can carry it in a header; remove it (a secret "
                + "file's trailing newline is the usual cause)");
    }

    /// Whether a request header could carry this value exactly: no control
    /// character but tab, and no space or tab at either end, which the request
    /// parser trims as surrounding whitespace.
    static boolean sendableFieldValue(String value) {
        int last = value.length() - 1;
        for (int iter = 0 ; iter <= last ; iter++) {
            char c = value.charAt(iter);
            if ((c < 0x20 && c != '\t') || c == 0x7f) {
                return false;
            }
            if ((iter == 0 || iter == last) && (c == ' ' || c == '\t')) {
                return false;
            }
        }
        return true;
    }

    /// The value for `key`, or `fallback` when no layer has one.
    public String get(String key, String fallback) throws IOException {
        String raw = raw(key);
        if (raw == null) {
            return fallback;
        }
        return expand(raw, key, 0);
    }

    /// The value for `key` as a number, or `fallback`.
    public int getInt(String key, int fallback) throws IOException {
        String value = get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException err) {
            throw new IOException(key + " must be a number and is '" + value + "'", err);
        }
    }

    /// The value for `key` as a flag, or `fallback`.
    ///
    /// "true", "yes", "on" and "1" are true; "false", "no", "off" and "0" are
    /// false; anything else is an error rather than false. A setting the operator
    /// spelled "ture" is a setting they believe is on.
    public boolean getBoolean(String key, boolean fallback) throws IOException {
        String value = get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        String trimmed = value.trim();
        if ("true".equalsIgnoreCase(trimmed) || "yes".equalsIgnoreCase(trimmed)
                || "on".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
            return true;
        }
        if ("false".equalsIgnoreCase(trimmed) || "no".equalsIgnoreCase(trimmed)
                || "off".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
            return false;
        }
        throw new IOException(key + " must be true or false and is '" + value + "'");
    }

    /// What was read, for a start-up line. NEVER any value: the datasource URL
    /// holds a password, and a configuration dump is how it reaches a log.
    public String describe() {
        StringBuilder out = new StringBuilder("profile=");
        out.append(profile);
        if (loadedFrom.isEmpty()) {
            out.append(", no properties file, configured from the environment");
            return out.toString();
        }
        for (int iter = 0 ; iter < loadedFrom.size() ; iter++) {
            out.append(iter == 0 ? ", read " : ", ").append(loadedFrom.get(iter));
        }
        return out.toString();
    }

    /// Every key the properties files and the compiled-in settings set, sorted,
    /// for a development listing. The environment is not enumerated: it holds
    /// far more than this server's settings, and secrets that are none of its
    /// business.
    public List keys() {
        java.util.TreeSet names = new java.util.TreeSet();
        java.util.Enumeration e = compiled.propertyNames();
        while (e.hasMoreElements()) {
            names.add(e.nextElement());
        }
        e = overrides.propertyNames();
        while (e.hasMoreElements()) {
            names.add(e.nextElement());
        }
        e = baseFile.propertyNames();
        while (e.hasMoreElements()) {
            names.add(e.nextElement());
        }
        e = profileFile.propertyNames();
        while (e.hasMoreElements()) {
            names.add(e.nextElement());
        }
        return new ArrayList(names);
    }

    /// Whether `key` has a value: false when no layer sets it, or when what is set
    /// refers to a variable this process does not have and gives no fallback.
    ///
    /// For a setting the server consults only to learn whether it was asked for --
    /// the database, when no handler and no entity needs one. The committed
    /// application.properties names production's database as `${DATABASE_URL}`,
    /// and the build compiles that file into the binary; a server that needs no
    /// database must still start where that variable is unset. Code that DOES
    /// read the value gets the loud failure from [#get(String)], as before.
    boolean resolves(String key) throws IOException {
        if (raw(key) == null) {
            return false;
        }
        try {
            return get(key) != null;
        } catch (UnsetReference unset) {
            return false;
        }
    }

    /// A `${NAME}` with no fallback whose variable is not set.
    private static final class UnsetReference extends IOException {
        UnsetReference(String message) {
            super(message);
        }
    }

    /// The value as written, before any ${} in it is resolved.
    private String raw(String key) {
        String value = overrides.getProperty(key);
        if (value != null) {
            return value;
        }
        value = fromProcess(key);
        if (value != null) {
            return value;
        }
        for (int iter = 0 ; iter < WELL_KNOWN_ENVIRONMENT.length ; iter += 2) {
            if (WELL_KNOWN_ENVIRONMENT[iter].equals(key)) {
                value = environment(WELL_KNOWN_ENVIRONMENT[iter + 1]);
                if (value != null) {
                    return value;
                }
            }
        }
        value = profileFile.getProperty(key);
        if (value != null) {
            return value;
        }
        value = baseFile.getProperty(key);
        if (value != null) {
            return value;
        }
        return compiled.getProperty(key);
    }

    /// A system property of that name, then the environment variable it maps to.
    /// The mapping is the conventional one -- upper case, dots and dashes to
    /// underscores -- so cn1.datasource.url is CN1_DATASOURCE_URL.
    ///
    /// A property or variable that is SET but empty answers "", as Spring
    /// reads it: exporting `CN1_FOO=` is how a deployment blanks a value the
    /// properties file gives. A setting for which empty means nothing (the TLS
    /// files, the data source URL) treats it as unset where it is read.
    private static String fromProcess(String key) {
        String value = System.getProperty(key);
        if (value != null) {
            return value;
        }
        return System.getenv(environmentName(key));
    }

    /// A variable by its own name, empty counting as unset: what the
    /// platform-conventional names (DATABASE_URL, PORT) and a `${}` reference
    /// read, where an empty value has never meant anything.
    private static String environment(String name) {
        String value = System.getenv(name);
        return value == null || value.length() == 0 ? null : value;
    }

    /// The environment variable name for a key.
    ///
    /// Hand-folded rather than String.toUpperCase, which is locale sensitive:
    /// on a Turkish device the i of "cn1" folds to a dotted capital I and the
    /// variable the deployment set is never found. The runtime has no Locale to
    /// ask for the root one, so the fold is written out.
    static String environmentName(String key) {
        StringBuilder out = new StringBuilder(key.length());
        for (int iter = 0 ; iter < key.length() ; iter++) {
            char c = key.charAt(iter);
            if (c == '.' || c == '-') {
                out.append('_');
            } else if (c >= 'a' && c <= 'z') {
                out.append((char) (c - 'a' + 'A'));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /// `value` with every ${NAME} and ${NAME:fallback} resolved against the
    /// process environment, then against system properties, then against this
    /// configuration's own keys.
    ///
    /// Depth is bounded because a value may reference a key that references it
    /// back, and the failure of an unbounded expansion is a stack overflow at
    /// start-up rather than a message naming the two keys.
    private String expand(String value, String key, int depth) throws IOException {
        return expand(value, key, key, depth);
    }

    /// `label` is what messages call `key`: a key whose name was put together from
    /// values is not named in them.
    private String expand(String value, String key, String label, int depth) throws IOException {
        int at = value.indexOf("${");
        if (at < 0) {
            return value;
        }
        if (depth > 8) {
            throw new IOException(label + " expands through more than eight references, "
                    + "so two of them refer to each other");
        }
        StringBuilder out = new StringBuilder(value.length() + 16);
        int from = 0;
        while (at >= 0) {
            int end = closingBrace(value, at + 2);
            if (end < 0) {
                // THE KEY AND THE POSITION, NEVER THE VALUE. This one is reached
                // with cn1.datasource.url in hand more often than with anything
                // else, and that value carries a password: an uncaught start-up
                // failure prints its message straight into a deployment log,
                // which undoes the care describe() takes for the same reason.
                //
                // The two messages below name a key and a reference and no value
                // at all, so they are left as they are; getInt and getBoolean do
                // quote what they were given, and that is deliberate -- the value
                // of a key declared to be a number or a flag is what the operator
                // needs to see, and is not a credential.
                throw new IOException(label + " holds a '${' at index " + at
                        + " that is never closed");
            }
            out.append(value, from, at);
            String reference = value.substring(at + 2, end);
            if ("tenant".equals(reference)
                    && (TENANCY_DATASOURCE_URL.equals(key) || TENANCY_CONNECTION_INIT.equals(key))) {
                // Not a setting: TenantDataSources puts each tenant's name there.
                out.append("${tenant}");
                from = end + 1;
                at = value.indexOf("${", from);
                continue;
            }
            String fallback = null;
            int colon = fallbackColon(reference);
            if (colon >= 0) {
                fallback = reference.substring(colon + 1);
                reference = reference.substring(0, colon);
            }
            // ${prefix.${name}}: the inner reference names part of the key. Messages
            // give it as written: what was put in may be a credential.
            String written = reference;
            boolean computed = written.indexOf("${") >= 0;
            reference = expand(reference, key, label, depth);
            String resolved = environment(reference);
            if (resolved == null) {
                resolved = System.getProperty(reference);
            }
            if (resolved == null || resolved.length() == 0) {
                String nested = raw(reference);
                resolved = nested == null ? null : expand(nested, reference,
                        computed ? "The key ${" + written + "} names in " + label : reference, depth + 1);
            }
            if (resolved == null) {
                if (fallback == null) {
                    // LOUDLY. Left alone, the caller opens a database named
                    // "${DATABASE_URL}" -- or, worse, a SQLite file by that name,
                    // which succeeds and is empty.
                    throw new UnsetReference(label + " refers to ${" + written + "}, which is "
                            + "not set in the environment or the configuration. Set it, or "
                            + "give it a fallback as ${" + written + ":value}.");
                }
                // Only now: a reference inside a fallback that is not used may
                // be unset. The depth does not grow, since the text gets shorter;
                // a cycle has to pass through a key, which is counted above. How
                // deep a value nests is up to whoever writes the configuration.
                resolved = expand(fallback, key, label, depth);
            }
            out.append(resolved);
            from = end + 1;
            at = value.indexOf("${", from);
        }
        out.append(value, from, value.length());
        return out.toString();
    }

    /// The index of the brace that closes a reference whose text starts at
    /// `from`, or -1. References nest, so `${a:${b}/x}` ends at the last brace.
    /// Plain braces pair up in a fallback that starts as JSON does, `${a:{"b":1}}`,
    /// and nowhere else: a lone `{` in a password would otherwise reach for a
    /// brace further on and take the references between with it.
    private static int closingBrace(String value, int from) {
        int end = closingBrace(value, from, true);
        return end >= 0 ? end : closingBrace(value, from, false);
    }

    private static int closingBrace(String value, int from, boolean json) {
        int open = 0;
        boolean fallback = false;
        boolean pairs = false;
        // cn1-rule: BracketsByHand - a quote means nothing in a placeholder, where JSON with its braces is a case
        // of its own
        for (int iter = from ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            char next = iter + 1 < value.length() ? value.charAt(iter + 1) : 0;
            if (c == '$' && next == '{') {
                iter = json ? closingBrace(value, iter + 2) : closingBrace(value, iter + 2, false);
                if (iter < 0) {
                    return -1;
                }
            } else if (c == ':' && !fallback) {
                fallback = true;
                pairs = json && (next == '[' || value.startsWith("{\"", iter + 1)
                        || value.startsWith("{}", iter + 1));
            } else if (c == '{' && pairs) {
                open++;
            } else if (c == '}') {
                if (open == 0) {
                    return iter;
                }
                open--;
            }
        }
        return -1;
    }

    /// The colon between a reference's name and its fallback, or -1: the first
    /// one outside a nested reference.
    private static int fallbackColon(String reference) {
        int open = 0;
        // cn1-rule: BracketsByHand - a quote means nothing in a placeholder, where JSON with its braces is a case
        // of its own
        for (int iter = 0 ; iter < reference.length() ; iter++) {
            char c = reference.charAt(iter);
            if (c == ':' && open == 0) {
                return iter;
            }
            if (c == '{') {
                open++;
            } else if (c == '}') {
                open--;
            }
        }
        return -1;
    }

    /// One properties file, or an empty set when it is not there. Read through
    /// [FileIo] rather than java.io, because that is the file reader this
    /// runtime implements on both arms.
    private static Properties read(String directory, String name, List loadedFrom)
            throws IOException {
        Properties out = new Properties();
        String path = directory == null || directory.length() == 0 || ".".equals(directory)
                ? name : directory + "/" + name;
        byte[] content = readFile(path);
        if (content == null) {
            return out;
        }
        // Through a Reader with the encoding named, on both arms. The two
        // java.util.Properties implementations disagree about load(InputStream):
        // the JDK's reads ISO-8859-1 and this runtime's reads UTF-8, so a
        // password with an accent in it would be a different password in the
        // development loop than in the binary that ships.
        out.load(new InputStreamReader(new ByteArrayInputStream(content), "UTF-8"));
        loadedFrom.add(path);
        return out;
    }

    /// A whole file as bytes, or null when it cannot be opened.
    private static byte[] readFile(String path) throws IOException {
        int fd = FileIo.openRead(path);
        if (fd == FileIo.OPEN_FAILED) {
            // NOT THE SAME AS ABSENT. Every setting this file carries would fall
            // back to an environment variable or a default, and the ones that
            // have no default are the ones that matter: a deployment naming its
            // TLS certificate and key here came up in PLAINTEXT when the file's
            // permissions were wrong, reporting nothing. An optional file that
            // is not there is a choice; one that is there and cannot be read is
            // a broken deployment, and it says so before serving anything.
            throw new IOException(path + " exists and could not be opened. A configuration "
                    + "file that is present must be readable: every setting in it would "
                    + "otherwise fall back to a default, silently.");
        }
        if (fd < 0) {
            return null;
        }
        try {
            // FOUR, not three: the fourth is the file's identity, which the
            // post-read check compares so an atomic replace is caught as well as
            // an in-place rewrite. A three-long array here would leave the
            // before-identity at 0 against a real after-identity and refuse every
            // configuration file there is.
            long[] info = new long[4];
            if (info.length >= 3 && FileIo.stat(fd, info) >= 0 && info[2] == 1) {
                // A DIRECTORY IS NOT AN ABSENT FILE. openRead gives a descriptor
                // for one -- StaticFiles needs that, to stat it and retry at the
                // index -- so a bad ConfigMap or volume mount that put a
                // directory where application.properties belongs read as "no
                // such file" and every file-based setting silently became an
                // environment default, plaintext included when both TLS paths
                // lived in that file.
                throw new IOException(path + " is a directory, not a properties file. "
                        + "A configuration file that is present must be a regular file: "
                        + "every setting in it would otherwise fall back to a default, "
                        + "silently.");
            }
            if (FileIo.stat(fd, info) < 0) {
                // NOT ABSENT EITHER. The descriptor is already OPEN, so the file
                // exists and this is the filesystem failing to describe it -- an
                // I/O error, or a stale handle on a network or container mount
                // that went away underneath us. Reading that as "no configuration"
                // is the same silent fallback the open failure above refuses:
                // every setting in the file becomes an environment default, and a
                // deployment naming its TLS certificate and key there comes up in
                // plaintext because the mount blinked.
                throw new IOException(path + " is open but its size could not be read. "
                        + "A configuration file that is present must be readable: every "
                        + "setting in it would otherwise fall back to a default, "
                        + "silently.");
            }
            long size = info[0];
            // Kept for the check after the read: a rewrite that replaces the file
            // with one of the SAME LENGTH passes both guards below -- the buffer
            // fills exactly and nothing is beyond it -- while what is in the
            // buffer can be part of the old file and part of the new. See the
            // re-stat below.
            long modifiedBefore = info[1];
            // AND WHICH FILE IT WAS. mtime alone misses an atomic replace: a new
            // application.properties moved over the path can carry any timestamp,
            // the old one included, and then the comparison below sees no change
            // in a file that is not even the same file. info is four long, so the
            // identity is already there.
            long identityBefore = info[3];
            // A configuration file is kilobytes. The ceiling is here because the
            // size comes from the filesystem and this allocates it: a device node
            // or a truncated-then-growing file should fail with a message rather
            // than an OutOfMemoryError.
            if (size > 1024L * 1024L) {
                throw new IOException(path + " is " + size + " bytes, which is far larger "
                        + "than a properties file; refusing to read it");
            }
            byte[] out = new byte[(int) size];
            int filled = 0;
            while (filled < out.length) {
                int read = FileIo.read(fd, out, filled, out.length - filled);
                if (read <= 0) {
                    break;
                }
                filled += read;
            }
            if (filled == out.length) {
                // AND NOTHING BEYOND IT. The size came from the stat, and a file
                // rewritten in place while this runs is longer by the time the
                // read reaches the end -- so filling the buffer proves only that
                // the FIRST `size` bytes arrived, not that they are the whole
                // file. A rewrite that truncates and repopulates would hand back
                // a valid-looking prefix, or an empty one, with everything past
                // the old length missing: the same silent loss the short read
                // below produces, arrived at from the other side.
                //
                // One byte is enough to tell. At end of file the read answers
                // zero or less, which is the ordinary case and costs a syscall.
                //
                // The growth itself has no test and cannot have one from here:
                // FileIo captures the size when the descriptor opens, so a test
                // would have to append between that open and this read. What
                // IS covered is that an ordinary file still loads -- every
                // ConfigTest case goes through this line -- so the guard cannot
                // be refusing everything.
                byte[] beyond = new byte[1];
                if (FileIo.read(fd, beyond, 0, 1) > 0) {
                    throw new IOException(path + " grew while it was being read, so what "
                            + "was loaded is the first " + out.length + " bytes of a file "
                            + "that is now longer. It is being rewritten underneath this "
                            + "process; start again once it has settled.");
                }
                // AND THE FILE IS STILL THE ONE THAT WAS MEASURED. The two guards
                // above both key off LENGTH, so the rewrite they cannot see is the
                // one that keeps it: a deployment tool writing a new
                // application.properties over the old one in place, where the
                // buffer ends up part old and part new. It parses -- every
                // complete line in it is a setting -- so the result is a
                // configuration that never existed, and the pairing that matters
                // is an old TLS certificate path with a new key.
                //
                // The modification time is what tells, and it is checked on the
                // SAME DESCRIPTOR, so this asks about the file that was read
                // rather than about whatever the path names now.
                //
                // NOT AIRTIGHT, and worth saying so: a filesystem that stamps
                // mtime to the second cannot distinguish a rewrite that lands
                // inside the same second as the open. It closes the window that
                // is actually open -- a tool writing a file after this process
                // started reading it -- rather than every window.
                // A FAILED stat HERE IS A FAILED CHECK, not a passed one. The
                // pre-read stat two branches up is already fatal for the same
                // reason -- the descriptor is open, so the file exists and the
                // filesystem is failing to describe it -- and letting the
                // post-read one fall through to success would leave the stability
                // check unperformed on exactly the mounts that need it, which is
                // where a rewrite underneath a reader actually happens.
                // statFresh, NOT stat. On the Java SE runtime stat() answers
                // from the snapshot taken when the descriptor opened -- asset
                // serving needs that, so a response describes the bytes it will
                // stream -- which means a pre-read and a post-read stat return
                // the IDENTICAL captured values and this comparison could never
                // be unequal. The check read as passed on a runtime where it had
                // never run, while the native runtime's live fstat did perform
                // it. statFresh re-reads on both.
                //
                // Measured on Java SE with the descriptor held open across an
                // in-place rewrite of the same length: stat() answered the same
                // mtime before and after (changed=false), statFresh() answered
                // the new one (changed=true), and after a replace-by-rename the
                // identity moved too.
                long[] after = new long[4];
                if (FileIo.statFresh(fd, after) < 0) {
                    throw new IOException(path + " was read but could not be checked for "
                            + "a rewrite: its size and modification time are no longer "
                            + "readable through the open descriptor. What was loaded "
                            + "cannot be shown to be one version of the file, and every "
                            + "setting in it would otherwise fall back to a default, "
                            + "silently.");
                }
                // WHAT THIS CATCHES DEPENDS ON THE RUNTIME, and saying so beats
                // implying it is universal. statFresh re-reads the PATH on Java
                // SE, so a replace-by-rename shows up as a different identity
                // there. On the native runtime it is an fstat of the open
                // DESCRIPTOR, which pins the inode, so the value cannot change
                // and this comparison is inert. That is the tolerable half: a
                // replaced file leaves the descriptor holding a whole, consistent
                // version of the old one, which is stale rather than corrupt. The
                // mtime check below is the one that catches the corrupting case
                // -- an in-place rewrite of the same length -- and it works on
                // both.
                if (after[3] != identityBefore) {
                    throw new IOException(path + " was REPLACED while it was being "
                            + "read: the name now refers to a different file than the "
                            + "one these bytes came from. What was loaded is a whole "
                            + "version of the old file, but it is not the configuration "
                            + "this process was told to use; start again once the "
                            + "deployment has settled.");
                }
                if (after[1] != modifiedBefore) {
                    throw new IOException(path + " was rewritten while it was being "
                            + "read, so what was loaded may be part of the old file and "
                            + "part of the new. It is the same length either way, which "
                            + "is why nothing else here noticed; start again once it has "
                            + "settled.");
                }
                return out;
            }
            // A PREFIX IS NOT A SHORTER FILE. It parses perfectly well -- every
            // complete line in it is a setting -- so the ones past the cut point
            // simply vanish, and a deployment whose TLS certificate and key sit
            // near the end of application.properties came up in PLAINTEXT with
            // nothing to read about it. The file can genuinely shrink between
            // the stat and the read, which is a file being rewritten underneath
            // the server; refusing is the right answer to that too.
            throw new IOException(path + " is " + out.length + " bytes and only " + filled
                    + " could be read. A configuration file read in part is not a shorter "
                    + "configuration file: the settings past the cut would silently fall "
                    + "back to their defaults.");
        } finally {
            FileIo.close(fd);
        }
    }
}
