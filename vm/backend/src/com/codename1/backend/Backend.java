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

import com.codename1.backend.metrics.MetricReader;
import com.codename1.backend.orm.EntityDefinition;
import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.backend.BackendApplication;
import com.codename1.impl.backend.JsonCodec;
import com.codename1.impl.backend.Management;
import com.codename1.impl.backend.RequestSecurity;
import com.codename1.impl.backend.WiringEnvironment;
import com.codename1.impl.backend.mcp.McpServer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// A configured, running server: the twenty lines every main used to open with,
/// written once.
///
/// ```java
/// Backend.builder()
///        .handler(new ApiRouter(new Api()))
///        .run();
/// ```
///
/// That reads the configuration, opens the database the deployment named,
/// registers the generated daos, binds the port, installs a shutdown handler that
/// drains what is in flight, and waits. Each of those was previously the
/// developer's to write and to get wrong -- a main that returns ends the process
/// without a word, because the host threads are detached, and a server with no
/// signal handler loses every connection it was serving when the orchestrator
/// stops it.
///
/// ### What comes from where
///
/// Anything the builder is TOLD is used as given. Anything it is not told, it
/// reads from [Config]: the port, the worker count, TLS, static files and
/// the database, in that layered order of system property, environment variable,
/// profile file, base file. The rule is worth stating once because the opposite
/// rule is also defensible: a value in the source wins over a value in the
/// environment, so a port written here is the port, and a port that should follow
/// the deployment is one nobody writes here.
///
/// The database is opened when there is one to open: a URL is configured, a
/// pool was handed in, or the build generated at least one entity and the ORM
/// therefore needs one. A server with no database opens none, which is what makes
/// this the same entry point for both kinds.
///
/// ```
/// # a laptop
/// CN1_PROFILE=dev ./server
/// # production
/// DATABASE_URL=postgres://app:secret@db.internal/app PORT=8080 ./server
/// ```
public final class Backend {
    /// Whether installRuntime ran; it is reached from the static block and
    /// from prepareRuntime, and may run only once.
    private static final java.util.concurrent.atomic.AtomicBoolean RUNTIME_INSTALLED =
            new java.util.concurrent.atomic.AtomicBoolean();

    static {
        installRuntime();
    }

    private static void installRuntime() {
        if (!RUNTIME_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        // First, so code in another package reaching for the internals while
        // anything below initializes still finds them.
        com.codename1.impl.backend.BackendAccess.install(new Access());
        // The class library's host: MessageDigest and SecureRandom ask it for
        // digests and random bytes on a ParparVM server (a no-op on the JDK).
        ClassLibraryHost.install();
        Crypto.installCryptoEngine();
        // Every method of a generated repository bound to the injected session
        // runs REQUIRED, as in Spring Data: it joins the caller's transaction or
        // runs in one of its own, read-only for a finder.
        com.codename1.impl.orm.RepositoryTransactions.install(new RepositoryScope());
    }

    private static final class RepositoryScope implements com.codename1.impl.orm.RepositoryTransactions.Scope {
        @Override
        public Object begin(com.codename1.orm.session.Session session, int propagation, boolean readOnly,
                            int timeoutSeconds, String isolation) {
            if (!(session instanceof com.codename1.impl.backend.TransactionSession)) {
                return null;
            }
            return Transactions.begin(propagation, readOnly, timeoutSeconds,
                    com.codename1.backend.annotations.Isolation.valueOf(isolation));
        }

        @Override
        public void end(Object token, boolean succeeded) {
            Transactions.Transaction tx = (Transactions.Transaction) token;
            if (succeeded) {
                Transactions.commit(tx);
            } else {
                Transactions.afterThrow(tx, true);
            }
        }
    }

    private final HttpServer server;
    /// What the listener hands every request to; [Access#dispatch] calls it
    /// directly, for a test that answers requests without a socket.
    private Serving serving;
    private final DataSource dataSource;
    private final EntityManager entities;
    private final Config config;
    private final int shutdownMillis;
    /// The tracer this server installed, or null. The INSTANCE, not a flag: the
    /// global slot may hold another tracer by the time this server stops -- a
    /// second server in the same process, or one the application installed -- and
    /// stopping this one must not shut that down.
    private final Tracer ownTracer;
    /// The generated wiring of this server's beans, or null.
    private final BackendApplication application;
    /// The metrics exporter this server started, or null.
    private final MetricReader metricReader;
    /// This server's managed beans; see [#getManagedBeans].
    private final List managedBeans;
    /// This server's session settings and store.
    private final Sessions sessions;
    /// This server's executors.
    private final Tasks.Registry tasks;
    /// This server's managed-attribute gauges, removed from the process's when it stops.
    private final List gauges;
    /// Whether this server records metrics, which its scheduler reads when the
    /// application builds it. Set once, before the Backend is handed to anyone.
    private boolean measured;

    /// Whether this server records request and job metrics.
    boolean isMeasured() {
        return measured;
    }

    /// The tracer this server installed, or null: its scheduled jobs are traced by it.
    public Tracer getTracer() {
        return ownTracer;
    }

    /// The recent requests of this server, kept once the development tools ask.
    private final RequestLog requestLog;
    /// Whether start-up has finished -- the application's started() hook
    /// included. The listener accepts before that hook runs, so health must not
    /// report the server ready to a load balancer until it has returned.
    private boolean ready;
    /// Set once by the builder, before the started() hook reads it.
    private ApplicationArguments arguments = new ApplicationArguments();

    private Backend(HttpServer server, DataSource dataSource, EntityManager entities,
                    Config config, int shutdownMillis, Tracer ownTracer,
                    BackendApplication application,
                    MetricReader metricReader,
                    List managedBeans, Sessions sessions, Tasks.Registry tasks,
                    RequestLog requestLog, List gauges) {
        this.gauges = gauges;
        int added = 0;
        try {
            for ( ; added < gauges.size() ; added++) {
                Object[] g = (Object[]) gauges.get(added);
                com.codename1.impl.backend.MetricsAccess.get().addSource((String) g[0], (String) g[1],
                        (String) g[2], (com.codename1.backend.metrics.Gauge.Source) g[3]);
            }
        } catch (RuntimeException err) {
            // A start that fails here must not leave the gauges it did add.
            for (int iter = 0 ; iter < added ; iter++) {
                Object[] g = (Object[]) gauges.get(iter);
                com.codename1.impl.backend.MetricsAccess.get().removeSource((String) g[0],
                        (com.codename1.backend.metrics.Gauge.Source) g[3]);
            }
            throw err;
        }
        this.tasks = tasks;
        this.requestLog = requestLog;
        this.metricReader = metricReader;
        this.managedBeans = managedBeans;
        this.sessions = sessions;
        this.server = server;
        this.dataSource = dataSource;
        this.entities = entities;
        this.config = config;
        this.shutdownMillis = shutdownMillis;
        this.ownTracer = ownTracer;
        this.application = application;
    }

    /// Prepares the runtime a program that never builds a server still needs:
    /// in a native executable, `getResourceAsStream`, `MessageDigest` and
    /// `SecureRandom` answer through a host this class installs as it
    /// initializes. A command-line tool calls this before anything else; the
    /// generated entry points do. Idempotent, and a no-op on the JVM.
    public static void prepareRuntime() {
        // The work itself, not an empty body that relies on the call to
        // initialize this class: ParparVM emits no class initialization for a
        // static method that does nothing, so an empty one installed nothing
        // and a packaged tool still could not read its own resources.
        installRuntime();
    }

    /// A builder whose defaults come from the configuration this process sees.
    public static Builder builder() {
        return new Builder(null);
    }

    /// A builder over a configuration the caller already loaded or built.
    public static Builder builder(Config config) {
        return new Builder(config);
    }

    private String listenAddress = "127.0.0.1"; //NOPMD AvoidUsingHardCodedIP - loopback default, never dialled

    /// The address a client on this machine reaches the listener at: the one
    /// it is bound to (bracketed when IPv6), or 127.0.0.1 when it listens on
    /// every interface. A listener bound to one address answers on no other.
    public String getListenAddress() {
        return listenAddress;
    }

    /// The running server, for its metrics or to stop it.
    public HttpServer getServer() {
        return server;
    }

    /// The connection pool, or null when this server has no database.
    public DataSource getDataSource() {
        return dataSource;
    }

    /// The entity manager, or null when this build generated no entities.
    public EntityManager getEntityManager() {
        return entities;
    }

    /// The arguments the program was started with, as the builder was given
    /// them; empty when it was given none.
    public ApplicationArguments getArguments() {
        return arguments;
    }

    /// The configuration this server resolved its settings from.
    public Config getConfig() {
        return config;
    }

    /// The build-generated wiring of this server's beans, or null when it has none.
    BackendApplication getApplication() {
        return application;
    }

    /// The managed beans THIS server registered, as a copy. Per server rather than
    /// per process: a second server in the same process -- or this one started
    /// again -- must not list or invoke the beans of one that has stopped.
    List getManagedBeans() {
        return new ArrayList(managedBeans);
    }

    /// Whether the server has finished starting and serves its application.
    public synchronized boolean isReady() {
        return ready;
    }

    synchronized void markReady() {
        ready = true;
    }

    /// The log of this server's recent requests, off until something enables it.
    RequestLog getRequestLog() {
        return requestLog;
    }

    /// This server's sessions: their settings and the store they are kept in.
    Sessions getSessions() {
        return sessions;
    }

    /// The backend this process is running, or null when none has started or
    /// the last one stopped. One process runs one backend.
    ///
    /// @return the running backend, or null
    public static synchronized Backend running() {
        return processLive != null && !processLive.isStopped() ? processLive : null;
    }

    /// Answers `request` in process as `authentication`, a principal the caller
    /// has already established -- an MCP tool running an API endpoint as the
    /// MCP client's user, say (issue 6310).
    ///
    /// The security chain that claims the request runs its **authorization**
    /// rules for that principal, and the routers answer it with that principal
    /// in the [com.codename1.backend.security.SecurityContextHolder], so
    /// method security sees it too. Nothing authenticates: the request's own
    /// `Authorization` header and cookies are not read, no session is loaded,
    /// created or saved, and CSRF is not checked. A refusal is a plain 401 (an
    /// anonymous or unauthenticated principal) or 403, never a login redirect.
    /// The server's own routes -- MCP, management -- are not reachable this way.
    ///
    /// It may be called from inside a request: the calling thread's security
    /// context, current request and tracing are what they were afterwards.
    ///
    /// ```java
    /// HttpServer.Response r = Backend.running().dispatch(
    ///         HttpServer.Request.of("GET", "/api/v2/apps/7", headers, null), auth);
    /// String route = r.getMatchedRoute(); // "/api/v2/apps/{id}"
    /// ```
    ///
    /// @param request the request to answer
    /// @param authentication who it is answered as
    /// @return the response; [HttpServer.Response#getMatchedRoute] names the
    ///         route template that answered, or is null when none matched
    /// @throws Exception what a handler threw and nothing handled -- with an
    ///         error route declared, the application's error page answers
    ///         such a failure instead, as it does over the wire
    public HttpServer.Response dispatch(HttpServer.Request request,
            com.codename1.backend.security.Authentication authentication) throws Exception {
        if (request == null || authentication == null) {
            throw new IllegalArgumentException("request/authentication is null");
        }
        Serving chain = serving;
        if (chain == null) {
            throw new IllegalStateException("This server is not serving");
        }
        return chain.dispatchAs(request, authentication);
    }

    /// The template of the controller route `request` would be dispatched to --
    /// `/api/v2/apps/{id}` -- or null when no controller route takes it, found
    /// as dispatch finds it and without running anything: no filter, no
    /// interceptor, no handler. What a gateway judges a call by before making
    /// it, as Spring's `HandlerMapping.getHandler` lets one; after the call,
    /// [HttpServer.Response#getMatchedRoute] names the same template.
    ///
    /// ```java
    /// String route = Backend.running().matchRoute(
    ///         HttpServer.Request.of("DELETE", "/api/v2/apps/7", headers, null));
    /// ```
    ///
    /// Static resources, management endpoints and websocket routes are not
    /// controller routes and answer null.
    /// @param request the request that would be made
    /// @return the route template, or null
    public String matchRoute(HttpServer.Request request) {
        if (request == null) {
            throw new IllegalArgumentException("request is null");
        }
        Serving chain = serving;
        if (chain == null) {
            throw new IllegalStateException("This server is not serving");
        }
        return chain.matchRoute(request);
    }

    /// Answers `request` as the listener would -- sessions, scoped beans, tracing
    /// and metrics included -- on the calling thread, without a socket. A request
    /// no handler answers is a 404, as on the wire.
    HttpServer.Response dispatch(HttpServer.Request request) throws Exception {
        Serving chain = serving;
        if (chain == null) {
            throw new IllegalStateException("This server is not serving");
        }
        HttpServer.Response response;
        try {
            response = chain.handle(request);
        } catch (ResponseStatusException chosen) {
            // The listener turns this into the answer the handler chose, so a
            // test that dispatches here has to see that answer and not the throw.
            response = HttpServer.Response.text(chosen.getStatus(), chosen.getReason());
            chain.decorateFallback(request, response);
            return response;
        }
        if (response == null) {
            response = HttpServer.Response.text(404, "Not Found");
            // Decorated as the listener decorates its own answers, CORS and
            // security headers included: a test that dispatches must see the
            // headers a client would.
            chain.decorateFallback(request, response);
        }
        return response;
    }

    /// Blocks until the server stops.
    public void awaitTermination() {
        server.awaitTermination();
        // And the teardown: a stop() from a handler, callback or task finishes
        // it on another thread after the listener has ended, and a process
        // returning from run() here would exit with @PreDestroy, the sessions
        // and the pool still being closed.
        synchronized (this) {
            while (stopping && !stopped) {
                try {
                    wait();
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /// Stops accepting, lets what is in flight finish, and closes the database.
    ///
    /// The order matters and is the reason this exists rather than two calls:
    /// closing the pool first would fail the requests that were still being
    /// served with it.
    public void stop() {
        // Once: a program that calls stop() and a signal hook that calls it
        // again would otherwise run every @PreDestroy and destroyMethod twice,
        // closing resources twice or repeating a shutdown write. A second caller
        // waits for the first to finish rather than returning while the server
        // is still draining.
        synchronized (this) {
            if (stopping && (HttpServer.servingOnThisThread()
                    || TaskExecutor.runningOnThisThread())) {
                // A caller that is itself in-flight work -- a handler, a callback,
                // a task -- and lost the race: waiting would hold the very request
                // or task the winner's drain is waiting for, so the winner would
                // sit out the whole timeout and then tear the server down under
                // this caller. It returns instead; the stop is under way.
                return;
            }
            while (stopping) {
                try {
                    wait();
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (stopped) {
                return;
            }
            stopping = true;
        }
        // A caller that is itself in-flight work -- a handler, a callback, a task
        // -- is discounted by the drains below, so they return while it still
        // runs. The teardown after them (beans destroyed, pool closed) must then
        // wait for it to leave: it goes on using those, and its request still
        // stores its session and destroys its request beans on the way out.
        boolean callerInFlight = HttpServer.servingOnThisThread()
                || TaskExecutor.runningOnThisThread();
        // The callbacks below work for this server, whichever thread stops it.
        Object callerTasks = Tasks.enter(tasks);
        boolean deferred = false;
        try {
            drain();
            if (callerInFlight) {
                deferred = true;
                // The tracer is arranged HERE, on the caller's thread, where its
                // request's span can be found: it ends after the response is
                // written, later than the teardown below may run, and the tracer
                // must outlive it or the request that stopped the server loses its
                // own trace.
                final boolean tracerArranged = ownTracer != null
                        && Tracing.shutdownWhenServingEnds(ownTracer, shutdownMillis);
                Thread finisher = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        finishAfterCaller(!tracerArranged);
                    }
                }, "cn1-backend-stop");
                finisher.start();
            } else {
                tearDown(true);
            }
        } finally {
            Tasks.leave(callerTasks);
            if (!deferred) {
                markStopped();
            }
        }
    }

    /// The teardown of a stop() called from in-flight work, once that work --
    /// and any other the drain discounted -- has left, or the timeout has passed.
    private void finishAfterCaller(boolean stopTracer) {
        long deadline = System.currentTimeMillis() + Math.max(0, shutdownMillis);
        InFlight work = inFlight;
        if (work != null) {
            work.awaitIdle(deadline);
        }
        Tasks.awaitIdle(tasks, deadline);
        Object previous = Tasks.enter(tasks);
        try {
            tearDown(stopTracer);
        } finally {
            Tasks.leave(previous);
            markStopped();
        }
    }

    private void markStopped() {
        synchronized (this) {
            stopping = false;
            stopped = true;
            notifyAll();
        }
        // Outside this object's lock: claimProcessSlot holds the class lock and
        // then asks this object, so taking them the other way round deadlocks.
        releaseProcessSlot(this);
    }

    /// Frees the process slot `stopped` holds, so a stopped Backend -- its
    /// destroyed beans, its sessions -- is not kept reachable until the next start.
    private static synchronized void releaseProcessSlot(Backend stopped) {
        if (processLive == stopped) { //NOPMD CompareObjectsWithEquals - the backend itself, by identity
            processLive = null;
        }
    }

    /// The one Backend this process runs, until it stops.
    private static Backend processLive;
    /// Whether a start is under way, which holds the slot until it settles.
    private static boolean processStarting;

    /// ONE Backend per process. Scaling out is more processes -- sessions in the
    /// database session store, scheduler locks in the database -- never more servers in one
    /// JVM, and the runtime keeps process-wide state that assumes it: the
    /// installed tracer, the metrics registry and its exporter, the default task
    /// executors, the virtual-thread hosts. A second server beside the first
    /// would share or fight over each of them, so it is refused outright rather
    /// than half supported. Starting again after stop() has finished is fine.
    static void claimProcess() {
        // One stopping -- a stop() from a handler finishes its teardown after the
        // handler returns -- is waited for: stop-then-start works either way.
        Backend previous;
        synchronized (Backend.class) {
            previous = processLive;
        }
        if (previous != null) {
            previous.awaitStopIfStopping();
        }
        claimProcessSlot();
    }

    private static synchronized void claimProcessSlot() {
        if (processStarting) {
            throw new IllegalStateException("A backend is already starting in this process; "
                    + "one process runs one backend");
        }
        if (processLive != null && !processLive.isStopped()) {
            throw new IllegalStateException("A backend is already running in this process; "
                    + "stop it before starting another -- one process runs one backend");
        }
        processStarting = true;
    }

    /// Ends a start: `started` holds the slot until it stops, or null when the
    /// start failed and the slot is free again.
    static synchronized void settleProcess(Backend started) {
        processStarting = false;
        processLive = started;
    }

    /// Waits, up to its shutdown timeout and a little over, for a stop already
    /// under way to finish; returns at once when none is.
    synchronized void awaitStopIfStopping() {
        long deadline = System.currentTimeMillis() + Math.max(0, shutdownMillis) + 5000;
        while (stopping && !stopped) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) {
                return;
            }
            try {
                wait(left);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /// Whether [#stop] has finished: the beans are destroyed and the pool closed.
    public synchronized boolean isStopped() {
        return stopped;
    }

    /// The requests and websocket callbacks this server is running, counted so a
    /// stop() called from one of them can wait for it to leave before the
    /// teardown. Null for a Backend built without a listener of its own.
    InFlight inFlight;

    /// A count of work in flight that can be waited out.
    static final class InFlight {
        private int count;

        synchronized void enter() {
            count++;
        }

        private int waiters;

        synchronized void leave() {
            count--;
            // Only stop() waits here; waking nobody on every request is a cost
            // each request paid for a shutdown that has not started.
            if (count == 0 && waiters > 0) {
                notifyAll();
            }
        }

        synchronized void awaitIdle(long deadline) {
            waiters++;
            try {
                awaitIdleLocked(deadline);
            } finally {
                waiters--;
            }
        }

        private void awaitIdleLocked(long deadline) {
            while (count > 0) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    return;
                }
                try {
                    wait(left);
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private boolean stopping;
    private boolean stopped;

    /// Stops taking work and lets what is in flight finish, up to the timeout.
    private void drain() {
        // Scheduled jobs first, so none starts while the server drains; the
        // jobs already running are waited for with the requests.
        if (application != null) {
            try {
                application.stopping();
            } catch (Throwable err) {
                System.err.println("Stopping the application failed: " + err);
            }
        }
        server.stop(shutdownMillis);
        // Background work next: @Async calls and scheduled runs still going get
        // the same grace the requests did, while the beans they use are alive.
        Tasks.shutdown(tasks, shutdownMillis);
        // Out of the process's server gauges, which would otherwise keep reading
        // a stopped server and pool -- AFTER the drain: a scheduled run that ends
        // in it records its duration and outcome, and with the last measured
        // server's metrics already off that record was silently dropped.
        com.codename1.impl.backend.MetricsAccess.get().disableServer(server, dataSource);
        for (Object element : gauges) {
            Object[] g = (Object[]) element;
            com.codename1.impl.backend.MetricsAccess.get().removeSource((String) g[0],
                    (com.codename1.backend.metrics.Gauge.Source) g[3]);
        }
        // This server's exporter too, BEFORE the beans: an export in progress
        // reads gauges whose sources are those beans, and its final export must
        // not call one during its @PreDestroy, or against a closed pool.
        if (metricReader != null) {
            // An application's own reader failing must not keep the sessions,
            // the beans and the pool from being torn down after it.
            try {
                metricReader.shutdown(shutdownMillis);
            } catch (Throwable err) {
                System.err.println("Stopping the metric reader failed: " + err);
            }
        }
    }

    /// Destroys the beans and closes the pool, once nothing uses them.
    ///
    /// @param stopTracer false when the tracer's shutdown is already arranged
    /// on the end of the request that called stop()
    private void tearDown(boolean stopTracer) {
        // @PreDestroy after the drain, so no request is still using a bean it
        // tears down, and before the pool closes, so a bean can still flush to
        // the database on its way out. Session beans first: they may use the
        // singletons, never the other way round.
        sessions.close();
        if (application != null) {
            try {
                application.stopped();
            } catch (Throwable err) {
                System.err.println("Destroying the application's beans failed: " + err);
            }
        }
        if (dataSource != null) {
            dataSource.close();
        }
        // LAST, so the spans of the requests the drain let finish are exported
        // rather than lost with the process -- and, when a request handler is the
        // caller, after THAT request's span has ended, which is after this returns.
        if (ownTracer != null && stopTracer) {
            Tracing.shutdownAfterServing(ownTracer, shutdownMillis);
        }
    }

    /// The pool, or a refusal naming the handler that asked for one.
    ///
    /// Called from generated wiring: a controller declaring a
    /// [DataSource] constructor is declaring a DEPENDENCY, and handing it
    /// null because nothing configured a database turns that into a server that
    /// starts, reports healthy and fails on the first request that touches the
    /// database. The deployment is missing a setting, and start-up is where that
    /// is cheap to see.
    public static DataSource requireDataSource(DataSource dataSource, String handler)
            throws IOException {
        if (dataSource == null) {
            throw new IOException(handler + " takes a DataSource, so it needs a database, and "
                    + "none is configured. Set " + Config.DATASOURCE_URL + " (or DATABASE_URL), "
                    + "or run on a development profile, which substitutes an in-memory one.");
        }
        return dataSource;
    }

    /// The entity manager, or a refusal naming the handler that asked for one.
    public static EntityManager requireEntities(EntityManager entities, String handler)
            throws IOException {
        if (entities == null) {
            throw new IOException(handler + " takes an EntityManager, so it needs the generated "
                    + "daos and a database to reach them through. Either no class in this build "
                    + "carries @Entity, or no database is configured: set "
                    + Config.DATASOURCE_URL + " (or DATABASE_URL), or run on a development "
                    + "profile.");
        }
        return entities;
    }

    /// Where the handlers are built, once the things they need exist.
    ///
    /// A handler that talks to a database cannot be constructed before the pool
    /// is open, and the pool is opened from configuration this builder resolves --
    /// so a builder that took ready-made handlers could not inject anything into
    /// them. This is the hook the generated entry point uses to construct a
    /// controller with the dao it asked for.
    public interface Handlers {
        HttpServer.Handler[] create(DataSource dataSource, EntityManager entities)
                throws Exception;
    }

    /// The request the calling thread is serving, for generated scoped proxies.
    private static final ThreadLocal CURRENT_REQUEST = new ThreadLocal();

    /// The request the calling thread is serving, or null outside one. Maintained
    /// only for applications whose build asked for it: one with a request- or
    /// session-scoped bean reached from a singleton.
    public static HttpServer.Request currentRequest() {
        return (HttpServer.Request) CURRENT_REQUEST.get();
    }

    /// `registry`, with every endpoint it is handed wrapped so its callbacks
    /// run carrying `tasks`. A websocket callback runs inside HttpServer,
    /// outside the request wrapper that sets the executors, so with two servers in
    /// one process an @Async call from onText would otherwise go to whichever
    /// server started last -- and be stopped with it.
    static HttpServer.WebSocketRegistry withTasks(final HttpServer.WebSocketRegistry registry,
                                                  final Tasks.Registry tasks) {
        return withTasks(registry, tasks, null);
    }

    /// [#withTasks(HttpServer.WebSocketRegistry,Tasks.Registry)], with the
    /// server's own tracer bound for every callback as well.
    static HttpServer.WebSocketRegistry withTasks(final HttpServer.WebSocketRegistry registry,
                                                  final Tasks.Registry tasks,
                                                  final Tracer tracer) {
        return withTasks(registry, tasks, tracer, null);
    }

    /// And counted in `inFlight` while each callback runs, for a stop() one of
    /// them makes.
    static HttpServer.WebSocketRegistry withTasks(final HttpServer.WebSocketRegistry registry,
                                                  final Tasks.Registry tasks,
                                                  final Tracer tracer,
                                                  final InFlight inFlight) {
        return withTasks(registry, tasks, tracer, inFlight, null);
    }

    /// And with the server's sessions on the handshake a fallback router sees:
    /// the upgrade does not pass through Serving, and a router that
    /// authenticates the handshake with getSession(false) found none attached.
    static HttpServer.WebSocketRegistry withTasks(final HttpServer.WebSocketRegistry registry,
                                                  final Tasks.Registry tasks,
                                                  final Tracer tracer,
                                                  final InFlight inFlight,
                                                  final Sessions sessions) {
        return new HttpServer.WebSocketRegistry() {
            @Override
            public void route(String path, WebSocket endpoint) {
                registry.route(path, endpoint == null ? null
                        : new TaskBound(endpoint, tasks, tracer, inFlight));
            }

            @Override
            public void route(String path, WebSocket endpoint, long maxMessageBytes) {
                registry.route(path, endpoint == null ? null
                        : new TaskBound(endpoint, tasks, tracer, inFlight), maxMessageBytes);
            }

            @Override
            public void fallback(final HttpServer.WebSocketHandler router) {
                registry.fallback(router == null ? null : new HttpServer.WebSocketHandler() {
                    @Override
                    public WebSocket open(HttpServer.Request request) throws Exception {
                        Object previous = Tasks.enter(tasks);
                        // Counted like every callback: a router that stops the
                        // server must see its teardown wait for it to return.
                        if (inFlight != null) {
                            inFlight.enter();
                        }
                        Object previousServing = null;
                        if (sessions != null) {
                            request.sessions = sessions;
                            previousServing = HttpSession.enterRequest(request);
                        }
                        try {
                            WebSocket endpoint = router.open(request);
                            // A refusal is not an endpoint: it is never opened,
                            // and wrapped it would no longer read as one.
                            return endpoint == null
                                    || endpoint instanceof HttpServer.UpgradeRefusal
                                    ? endpoint
                                    : new TaskBound(endpoint, tasks, tracer, inFlight);
                        } finally {
                            if (sessions != null) {
                                finishHandshakeSessions(sessions, request);
                                HttpSession.leaveRequest(previousServing);
                            }
                            if (inFlight != null) {
                                inFlight.leave();
                            }
                            Tasks.leave(previous);
                        }
                    }
                });
            }
        };
    }

    /// Stores and releases what a websocket handshake did to sessions, as a
    /// request's end does. A fallback router has no response to carry a cookie,
    /// so it may update an existing session but cannot announce a new session.
    static void finishHandshakeSessions(Sessions sessions, HttpServer.Request request) {
        finishHandshakeSessions(sessions, request, null);
    }

    /// Also carries session cookies on an upgrade response when security creates
    /// or rotates a session during authentication.
    static HttpServer.Response finishHandshakeSessions(Sessions sessions,
            HttpServer.Request request, HttpServer.Response response) {
        List ended = request.endedSessions();
        for (int e = 0 ; ended != null && e < ended.size() ; e++) {
            try {
                response = sessions.finish(request, (HttpSession) ended.get(e), response);
            } catch (Exception err) {
                System.err.println("Could not end a session a websocket handshake ended: "
                        + err);
            }
        }
        HttpSession session = request.resolvedSession();
        if (session != null) {
            try {
                response = sessions.finish(request, session, response);
            } catch (Exception err) {
                System.err.println("Could not store the session of a websocket handshake: "
                        + err);
            }
        }
        return response;
    }

    /// An endpoint whose every callback runs carrying its server's executors and
    /// its tracer: the upgrade's span has ended by the time a message arrives, so
    /// without one a span the callback starts -- or a call it makes -- would report
    /// to whichever server installed its tracer last.
    static final class TaskBound implements WebSocket {
        private final WebSocket endpoint;
        private final Tasks.Registry tasks;
        private final Tracer tracer;
        private final InFlight inFlight;

        TaskBound(WebSocket endpoint, Tasks.Registry tasks) {
            this(endpoint, tasks, null, null);
        }

        TaskBound(WebSocket endpoint, Tasks.Registry tasks, Tracer tracer) {
            this(endpoint, tasks, tracer, null);
        }

        TaskBound(WebSocket endpoint, Tasks.Registry tasks, Tracer tracer, InFlight inFlight) {
            this.endpoint = endpoint;
            this.tasks = tasks;
            this.tracer = tracer;
            this.inFlight = inFlight;
        }

        private Object[] bind() {
            if (inFlight != null) {
                inFlight.enter();
            }
            return new Object[] {Tasks.enter(tasks), Tracing.own(tracer)};
        }

        private void unbind(Object[] previous) {
            Tracing.disown(previous[1]);
            Tasks.leave(previous[0]);
            if (inFlight != null) {
                inFlight.leave();
            }
        }

        @Override
        public void onOpen(WebSocketSession session) throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onOpen(session);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onText(WebSocketSession session, String message) throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onText(session, message);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onBinary(WebSocketSession session, byte[] message, int offset, int length)
                throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onBinary(session, message, offset, length);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onPing(WebSocketSession session, byte[] payload, int offset, int length)
                throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onPing(session, payload, offset, length);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onPong(WebSocketSession session, byte[] payload, int offset, int length)
                throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onPong(session, payload, offset, length);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onClose(WebSocketSession session, int code, String reason)
                throws Exception {
            Object[] previous = bind();
            try {
                endpoint.onClose(session, code, reason);
            } finally {
                unbind(previous);
            }
        }

        @Override
        public void onError(WebSocketSession session, Exception error) {
            Object[] previous = bind();
            try {
                endpoint.onError(session, error);
            } finally {
                unbind(previous);
            }
        }

        /// Forwarded like every callback: left to the interface default, the
        /// wrapper answered null, the handshake sent no Sec-WebSocket-Protocol,
        /// and a client asking for the endpoint's protocol could not get it.
        @Override
        public String[] getSubprotocols() {
            Object[] previous = bind();
            try {
                return endpoint.getSubprotocols();
            } finally {
                unbind(previous);
            }
        }

        /// Forwarded for the same reason as [#getSubprotocols].
        @Override
        public java.util.Map getHandshakeHeaders() {
            Object[] previous = bind();
            try {
                return endpoint.getHandshakeHeaders();
            } finally {
                unbind(previous);
            }
        }
    }

    /// The handler a Backend puts in front of the server's handlers: it sets up
    /// what a request carries -- this server's sessions, executors and current
    /// request -- runs the chain, finishes the session and records metrics and
    /// the log. Named and static rather than an anonymous class holding the
    /// builder.
    private static final class Serving implements HttpServer.Handler,
            HttpServer.FallbackDecorator, HttpServer.UpgradeGuard, HttpServer.Forwarding,
            HttpServer.Dispatching, HttpServer.BodyLimits,
            HttpServer.GrpcHosting, RequestSecurity.Next {
        /// The routes the server answers on its own behalf -- MCP, the OTLP relay,
        /// management -- which keep their own token guards and are tried first.
        private final HttpServer.Handler[] own;
        /// The application's routers, and static files last.
        private final HttpServer.Handler[] chain;

        /// The global exception resolvers, asked with a NoHandlerFoundException
        /// for a path nothing served; null when the application has none, which
        /// costs the chain nothing.
        com.codename1.backend.web.ControllerHooks notFound;
        /// The security layer between the two, or null when the build linked none.
        private final RequestSecurity security;
        private final Sessions sessions;
        private final Tasks.Registry tasks;
        private final RequestLog requestLog;
        private final java.util.concurrent.atomic.AtomicBoolean instrumented;
        private final BackendApplication app;
        private final boolean track;
        /// This server's tracer, or the untraced marker; bound for the request
        /// so work it hands to another thread -- an @Async call -- keeps it.
        private final Tracer tracer;
        /// Every request counted in and out, for a stop() one of them makes.
        private final InFlight inFlight;
        /// `cn1.cors.*`, or null when CORS is off.
        private final Cors cors;
        /// `cn1.server.compression.*`, or null when compression is off.
        private final Compression compression;
        /// `cn1.server.forwardHeaders`: whose word is taken for where a request
        /// came from, or null for nobody's. Set once, before the server starts.
        ForwardedHeaders forwarded;
        /// The application's gRPC server, or null.
        com.codename1.backend.grpc.GrpcServer grpc;

        @Override
        public com.codename1.backend.grpc.GrpcServer grpcServer() {
            return grpc;
        }


        @Override
        public ForwardedHeaders forwardedHeaders() {
            return forwarded;
        }

        /// The server's own 404 and 500 get the CORS headers a handler's answer
        /// gets, as Spring's filter puts them on every response.
        @Override
        public void decorateFallback(HttpServer.Request request, HttpServer.Response response) {
            Cors cors = corsFor(request);
            if (cors != null) {
                cors.decorate(request, response);
            }
            if (security != null) {
                // After the request's thread state is gone, so the layer works
                // out again which chain the request belonged to.
                security.decorate(request, response);
            }
        }

        /// The template of the first route of the chain's routers to take
        /// `request`, in dispatch order; see [Backend#matchRoute].
        String matchRoute(HttpServer.Request request) {
            for (Object route : chain) {
                if (route instanceof com.codename1.backend.web.RouteMatcher) {
                    String template = ((com.codename1.backend.web.RouteMatcher) route)
                            .matchRoute(request);
                    if (template != null) {
                        return template;
                    }
                }
            }
            return null;
        }

        /// The first of the application's routers to take `request`, or null.
        /// What the security layer calls once it lets a request through.
        /// The CORS policy that governs `request`: the `@CrossOrigin` of the route
        /// it is for (the route a preflight asks about), which replaces the global
        /// one for that route, as a handler-level policy is the more specific; or
        /// the global `cn1.cors.*` policy, or null when neither applies. Consulted
        /// for the reject, the preflight and the response headers alike, so the
        /// three never disagree about which policy a request is under.
        Cors corsFor(HttpServer.Request request) {
            for (Object route : chain) {
                if (route instanceof com.codename1.backend.web.CorsRoutes) {
                    Cors own = ((com.codename1.backend.web.CorsRoutes) route).corsPolicy(request);
                    if (own != null) {
                        return own;
                    }
                }
            }
            return cors;
        }

        /// `cn1.server.error.path`: where a request nothing served is dispatched,
        /// or null when that is off. Set once, before the server starts.
        String errorPath;

        /// The `@RequestBodyLimit` of the controller route `head` is for, from
        /// the first router that takes it, as dispatch picks; -1 for none.
        @Override
        public long bodyLimit(HttpServer.Request head) {
            for (Object route : chain) {
                if (route instanceof com.codename1.backend.web.RouteMatcher) {
                    long limit = ((com.codename1.backend.web.RouteMatcher) route).bodyLimit(head);
                    if (limit != -2) {
                        return limit;
                    }
                }
            }
            return -1;
        }

        /// [HttpServer.Request#forward]: every handler of the chain, the static
        /// directories included, on the request already pointed at `path`.
        @Override
        public HttpServer.Response forward(HttpServer.Request request, String path) throws Exception {
            for (HttpServer.Handler handler : chain) {
                HttpServer.Response response = handler.handle(request);
                if (response != null) {
                    return response;
                }
            }
            return null;
        }

        @Override
        public HttpServer.Response route(HttpServer.Request request) throws Exception {
            request.dispatching = this;
            if (errorPath == null) {
                return routeChain(request);
            }
            HttpServer.Response response;
            try {
                response = routeChain(request);
            } catch (Exception err) {
                if (securityFailure(err)) {
                    // The security layer answers these (401, 403, the login
                    // page), as Spring Security's ExceptionTranslationFilter does
                    // before any error dispatch.
                    throw err;
                }
                if (request.getAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_STATUS_CODE) != null) {
                    // The error page itself failed (serving a 404): its failure
                    // is not a second error to dispatch.
                    throw err;
                }
                // An exception escaping a handler goes to the error route with
                // its status, as Spring Boot forwards it to its error controller
                // (issue 6310). Here rather than in the listener, so the page
                // runs inside the security chain, the request scope and the
                // session bracket, and reaches dispatch() callers too.
                int status = 500;
                String message = "Internal Server Error";
                if (err instanceof ResponseStatusException) { // NOPMD AvoidInstanceofChecksInCatchClause - one catch must take every exception to the error route; the status comes from this one kind
                    status = ((ResponseStatusException) err).getStatus();
                    String reason = ((ResponseStatusException) err).getReason();
                    message = reason == null ? message : reason;
                }
                request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_EXCEPTION, err);
                HttpServer.Response page;
                try {
                    page = errorPage(request, status, message, true);
                } catch (Exception pageErr) {
                    // The original failure is rethrown below; the page's own is
                    // logged here or nobody could find out the page is broken.
                    HttpServer.handlerFailed(pageErr);
                    page = null;
                }
                if (page == null) {
                    // No page, or a failing one, never hides the original
                    // failure; the listener logs and records it, so the
                    // attribute must not make the request log record it too.
                    request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_EXCEPTION, null);
                    throw err;
                }
                if (status >= 500) {
                    // What the listener would have logged had it seen the throw;
                    // handle() records it in the request log from the attribute.
                    HttpServer.handlerFailed(err);
                }
                return page;
            }
            if (response != null && response.frameworkError) {
                // Read before the dispatch: the answer is the connection's pooled
                // Response, which the error route's own respond() re-points.
                int status = response.getStatus();
                String message = new String(response.body, "UTF-8");
                HttpServer.Response page = errorPage(request, status, message, true);
                if (page != null) {
                    return page;
                }
                // No error route took it: the router's own answer, rebuilt in
                // case a route that declined still re-pointed the pooled one.
                return request.frameworkError(status, message);
            }
            return response;
        }

        private HttpServer.Response routeChain(HttpServer.Request request) throws Exception {
            HttpServer.Response response = null;
            // Whether what the chain produced is only "nothing here": no answer,
            // or a static directory's 404 for a file that is not there.
            boolean unserved = false;
            // A directory's 404 for a file it does not have, kept while the rest of the
            // chain is tried: a later directory may hold it. A website at / and the
            // app's web build at /app are two, and the site's 404 for /app/ hid the app.
            HttpServer.Response missed = null;
            for (int i = 0 ; response == null && i < chain.length ; i++) {
                response = chain[i].handle(request);
                if (response != null && response.getStatus() == 404
                        && chain[i] instanceof StaticFiles) {
                    missed = response;
                    response = null;
                }
            }
            if (response == null && missed != null) {
                response = missed;
                unserved = true;
                if (notFound != null) {
                    // A file that is not there is a path nothing serves, and the
                    // application's NoHandlerFoundException handler answers it --
                    // not the directory's plain-text 404 (issue 6240).
                    HttpServer.Response own = notFound.notFound(request);
                    if (own != null) {
                        response = own;
                        unserved = false;
                    }
                }
            }
            if (response == null) {
                unserved = true;
                if (notFound != null) {
                    response = notFound.notFound(request);
                    unserved = response == null;
                }
            }
            if (unserved && errorPath != null) {
                HttpServer.Response page = null;
                try {
                    page = errorPage(request, 404, "Not Found", false);
                } catch (Exception pageErr) {
                    // A broken error page is logged, and the path is still
                    // answered as the 404 it is rather than as the page's 500.
                    HttpServer.handlerFailed(pageErr);
                }
                if (page != null) {
                    response = page;
                }
            }
            return response;
        }

        /// The application's error route's answer for `request`, which would
        /// otherwise be answered `status`; null when no route serves the error
        /// path. The request itself is pointed at that path for the dispatch --
        /// not a copy, so the page sees the request's session and scoped beans --
        /// and carries the [com.codename1.backend.web.RequestDispatcher]
        /// attributes, as Spring Boot forwards to its error controller (issue
        /// 6310). Only the routers are asked: a static file named like the
        /// error path is not an error page.
        /// Whether `err`, or anything it wraps, is the security layer's to answer.
        private static boolean securityFailure(Throwable err) {
            for (int depth = 0 ; err != null && depth < 16 ; depth++) {
                if (err instanceof com.codename1.backend.security.AccessDeniedException
                        || err instanceof com.codename1.backend.security.AuthenticationException) {
                    return true;
                }
                err = err.getCause();
            }
            return false;
        }

        /// @param controllersOnly ask only the generated routers -- an error
        ///     route a controller declares -- never a hand-written handler. A
        ///     router's own refusal or a thrown exception is an answer the
        ///     application already had; only a declared error route takes it
        ///     over, never a catch-all handler that happens to match the path.
        private HttpServer.Response errorPage(HttpServer.Request request, int status,
                                              String message, boolean controllersOnly) throws Exception {
            String target = request.getTarget();
            int query = target == null ? -1 : target.indexOf('?');
            String path = query < 0 ? target : target.substring(0, query);
            if (errorPath.equals(path)) {
                // The error route itself is missing a method or failed to match:
                // dispatching again would loop.
                return null;
            }
            request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_STATUS_CODE,
                    Integer.valueOf(status));
            request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_REQUEST_URI, path);
            request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_MESSAGE, message);
            request.setAttribute(com.codename1.backend.web.RequestDispatcher.ERROR_METHOD,
                    request.getMethod());
            Object[] saved = request.retarget(errorPath);
            // The error route is not the request's route: a dispatch-as-user
            // capture must report no match, not the error page's template.
            Object previousCapture = Tracing.beginRouteCapture(new String[1]);
            HttpServer.Response page = null;
            String method = request.getMethod();
            try {
                page = errorRoute(request, controllersOnly);
                if (page == null && !"GET".equals(method)) {
                    // The error route keeps the failed request's method, as a
                    // servlet forward does -- but the usual declaration is
                    // @GetMapping("/error"), which a POST that failed would then
                    // miss and leave the bare error standing. So it is asked
                    // once more as a GET.
                    request.remethod("GET");
                    page = errorRoute(request, controllersOnly);
                }
            } finally {
                request.remethod(method);
                Tracing.endRouteCapture(previousCapture);
                request.restoreTarget(saved);
            }
            if (page != null && page.getStatus() == 200) {
                // A page that set no status of its own keeps the one the request
                // earned, as a servlet error dispatch keeps the sendError status.
                // A copy: a handler may answer every request with one object.
                page = page.withHeaders(page.extraHeaders);
                page.status = status;
            }
            return page;
        }

        /// Whether the route `router` would pick for the error path names that
        /// path literally. One with a variable or a wildcard only happens to match
        /// it: an application's `/{name}` answered every refused request with its
        /// own 404 for a page called "error" (issue 6524). Spring maps its error
        /// controller to the exact path, which wins over any pattern there. Asked
        /// before the route runs, not from what it answered, so the wrong
        /// controller method is never called.
        private static boolean declaresErrorRoute(HttpServer.Handler router, HttpServer.Request request) {
            if (!(router instanceof com.codename1.backend.web.RouteMatcher)) {
                return true;
            }
            String template = ((com.codename1.backend.web.RouteMatcher) router).matchRoute(request);
            return template != null && template.indexOf('{') < 0 && template.indexOf('*') < 0;
        }

        private HttpServer.Response errorRoute(HttpServer.Request request, boolean controllersOnly)
                throws Exception {
            for (HttpServer.Handler handler : chain) {
                boolean router = handler instanceof com.codename1.backend.web.ControllerHooks.Invocation;
                if (router && !declaresErrorRoute(handler, request)) {
                    continue;
                }
                if (!(handler instanceof StaticFiles) && (!controllersOnly || router)) {
                    HttpServer.Response page = handler.handle(request);
                    if (page != null) {
                        return page;
                    }
                }
            }
            return null;
        }

        /// See [Backend#dispatch(HttpServer.Request,
        /// com.codename1.backend.security.Authentication)]. Not [#handle]: that
        /// tries the server's own routes first and stores sessions afterwards.
        HttpServer.Response dispatchAs(HttpServer.Request request, Object authentication)
                throws Exception {
            if (security == null) {
                throw new IllegalStateException("This server has no SecurityFilterChain, so "
                        + "there is no principal to dispatch as");
            }
            request.sessions = sessions;
            // The headers may be a client's, Cookie included: nothing of a
            // session it names is read or written here (see dispatch()).
            request.ignoreSessionCookie();
            String[] route = new String[1];
            Object previousCapture = Tracing.beginRouteCapture(route);
            Object previousTasks = Tasks.enter(tasks);
            // The same session bracket as any request: a session the handler
            // touches is this request's while it runs, and is released after.
            Object previousServing = HttpSession.enterRequest(request);
            Object previousSecurity = security.enter();
            Object previous = null;
            if (track) {
                previous = CURRENT_REQUEST.get();
                CURRENT_REQUEST.set(request);
            }
            HttpServer.Response response = null;
            try {
                try {
                    response = security.serveAs(request, authentication, this);
                } catch (ResponseStatusException chosen) {
                    response = HttpServer.Response.text(chosen.getStatus(), chosen.getReason());
                }
                if (response == null) {
                    response = HttpServer.Response.text(404, "Not Found");
                }
                // A copy: a handler may answer every request with one object, and
                // the route is written into it.
                response = response.withHeaders(response.extraHeaders);
                response.matchedRoute = route[0];
                return response;
            } finally {
                try {
                    endRequestBeans(request, response);
                } finally {
                    try {
                        sessions.leave(request);
                    } finally {
                        // A session the handler touched is never stored: nothing
                        // was signed in, and the caller's own request owns its
                        // session.
                        request.forgetSession();
                        if (track) {
                            CURRENT_REQUEST.set(previous);
                        }
                        security.leave(previousSecurity);
                        HttpSession.leaveRequest(previousServing);
                    }
                    Tasks.leave(previousTasks);
                    Tracing.endRouteCapture(previousCapture);
                }
            }
        }

        /// A WebSocket handshake, put to the chain that guards its path. It
        /// carries what an HTTP request carries -- this server's sessions and
        /// executors -- because the chain authenticates it the same way, and a
        /// session it touched is stored and released before a fallback router
        /// looks at the request again.
        @Override
        public HttpServer.Response checkUpgrade(HttpServer.Request request) {
            if (security == null) {
                return null;
            }
            request.sessions = sessions;
            inFlight.enter();
            Object previousTasks = Tasks.enter(tasks);
            Object previousOwner = Tracing.own(tracer);
            Object previousServing = HttpSession.enterRequest(request);
            Object previousSecurity = security.enter();
            try {
                HttpServer.Response response = security.upgrade(request);
                if (response == null) {
                    response = HttpServer.Response.empty(101, null, null);
                }
                // A copy, as for any response: an entry point may answer every
                // request with one object, and the headers below are written
                // into what is sent. Then what the chain writes on every
                // answer -- the security headers, a cookie a filter recorded --
                // so every handshake is answered as the same request over
                // plain HTTP would have been.
                response = response.withHeaders(response.extraHeaders);
                security.decorate(request, response);
                return finishHandshakeSessions(sessions, request, response);
            } catch (Exception err) {
                System.err.println("websocket security check failed: " + err);
                finishHandshakeSessions(sessions, request);
                return HttpServer.Response.text(500, "internal error");
            } finally {
                try {
                    sessions.leave(request);
                    request.forgetSession();
                } finally {
                    security.leave(previousSecurity);
                    HttpSession.leaveRequest(previousServing);
                    Tracing.disown(previousOwner);
                    Tasks.leave(previousTasks);
                    inFlight.leave();
                }
            }
        }

        Serving(HttpServer.Handler[] own, HttpServer.Handler[] chain,
                RequestSecurity security, Sessions sessions, Tasks.Registry tasks,
                RequestLog requestLog, java.util.concurrent.atomic.AtomicBoolean instrumented,
                BackendApplication app, boolean track, Tracer tracer, InFlight inFlight,
                Cors cors, Compression compression) {
            this.own = own;
            this.security = security;
            this.cors = cors;
            this.compression = compression;
            this.tracer = tracer;
            this.inFlight = inFlight;
            this.chain = chain;
            this.sessions = sessions;
            this.tasks = tasks;
            this.requestLog = requestLog;
            this.instrumented = instrumented;
            this.app = app;
            this.track = track;
        }

        /// What a request that threw still owes: its request beans
        /// destroyed, and the sessions it ended or changed stored.
        ///
        /// Per session: `attempted` holds the ones the normal path already
        /// tried, the one whose store call threw among them, and each of the
        /// others is still finished here -- one failing save must not leave the
        /// rest undeleted, or their beans undestroyed.
        ///
        /// `answered` is the status the client is sent and `err` what went
        /// wrong, null when the handler chose that status as its answer.
        private void failed(HttpServer.Request request, List attempted,
                            long startedMillis, Throwable err, int answered) {
            endRequestBeans(request);
            List ended = request.endedSessions();
            for (int e = 0 ; ended != null && e < ended.size() ; e++) {
                HttpSession ending = (HttpSession) ended.get(e);
                if (attempted.contains(ending)) {
                    continue;
                }
                try {
                    sessions.finish(request, ending, null);
                } catch (Exception storeErr) {
                    System.err.println("Could not end the "
                            + "session of a failed request: "
                            + storeErr);
                }
            }
            HttpSession session = request.resolvedSession();
            if (session != null && !attempted.contains(session)) {
                // The handler threw, but what it did to
                // the session stands, as in a servlet
                // container -- and a session-scoped bean
                // it built must be kept or destroyed, not
                // dropped with the request unreleased.
                try {
                    sessions.finish(request, session, null);
                } catch (Exception storeErr) {
                    System.err.println("Could not store the "
                            + "session of a failed request: "
                            + storeErr);
                }
            }
            requestLog.record(request, answered, startedMillis, err);
        }

        /// Destroy passes over request beans that destroying others created.
        private static final int MAX_DESTROY_PASSES = 32;

        /// Destroys the request's scoped beans, once.
        private void endRequestBeans(HttpServer.Request request) {
            endRequestBeans(request, null);
        }

        /// Ends the request's scoped beans, serialising `response`'s deferred
        /// JSON body first when there are any. respondJson() leaves the returned
        /// object to be serialised by the writer, after this -- so a map, list or
        /// DTO a request bean owned was written after its @PreDestroy had
        /// cleared or closed it. Spring MVC writes the body before it destroys
        /// request-scoped beans, and so does this. Only when there are beans to
        /// end: without any, the zero-copy write stays as it is.
        private void endRequestBeans(HttpServer.Request request,
                                     HttpServer.Response response) {
            if (app != null) {
                Object[] beans = request.takeScopedBeans();
                try {
                    if (beans != null && response != null) {
                        response.serializeDeferredJson();
                    }
                } finally {
                    // Even when serialising throws -- a Writable that fails, a
                    // cyclic collection: the array is already taken, and the
                    // later passes would find nothing to destroy.
                    // Until none are left: a @PreDestroy may use a request bean
                    // nobody had built yet, which builds it now -- and ITS destroy
                    // may build another. One extra pass left the last one's
                    // resources open. Bounded, so beans that keep building each
                    // other cannot hold the request for ever.
                    for (int pass = 0 ; beans != null ; pass++) {
                        if (pass == MAX_DESTROY_PASSES) {
                            System.err.println("cn1: request-scoped beans were still "
                                    + "being created by each other's @PreDestroy after "
                                    + MAX_DESTROY_PASSES + " passes; the rest are not "
                                    + "destroyed");
                            break;
                        }
                        app.requestEnded(beans);
                        beans = request.takeScopedBeans();
                    }
                }
            }
        }

        @Override
        public HttpServer.Response handle(HttpServer.Request request)
                throws Exception {
            long started = instrumented.get()
                    ? com.codename1.impl.backend.MetricsAccess.get().requestStarted()
                    : 0L;
            Object previous = null;
            // This server's sessions, not a process-wide set:
            // cookies are not scoped by port, so a client of
            // two servers on one host would otherwise present
            // one's session to the other and be let in.
            request.sessions = sessions;
            inFlight.enter();
            Object previousTasks = Tasks.enter(tasks);
            Object previousOwner = Tracing.own(tracer);
            // Who rotates a session: see HttpSession.rotatedFor.
            Object previousServing = HttpSession.enterRequest(request);
            // What the thread holds about who it is serving, to go back to.
            Object previousSecurity = security == null ? null : security.enter();
            if (track) {
                previous = CURRENT_REQUEST.get();
                CURRENT_REQUEST.set(request);
            }
            long startedMillis = requestLog.enabled
                    ? System.currentTimeMillis() : 0L;
            // What the metrics record; stays 500 when a
            // handler or the session store throws.
            int status = 500;
            // Whether the request went through the security layer.
            boolean secured = false;
            try {
                HttpServer.Response response = null;
                List attempted = new ArrayList(2);
                Cors cors = corsFor(request);
                try {
                    // A cross-origin request the CORS policy does not admit never
                    // reaches a handler.
                    response = cors == null ? null : cors.reject(request);
                    for (int i = 0 ; response == null && i < own.length ; i++) {
                        response = own[i].handle(request);
                    }
                    if (response == null) {
                        if (security == null) {
                            response = route(request);
                        } else if (cors != null && Cors.isPreflight(request)) {
                            // A preflight carries no credentials -- a browser sends
                            // none -- so with a CORS policy it goes round the chain.
                            // It goes round the application too, straight to the
                            // policy's own answer: routed, it would be a request
                            // that reached a handler without meeting the chain,
                            // for anyone who adds two headers to an OPTIONS.
                            // Without a policy it is an ordinary OPTIONS request
                            // and is guarded like any other.
                            response = cors.preflight(request);
                        } else {
                            secured = true;
                            response = security.serve(request, this);
                        }
                    }
                    if (response == null && cors != null) {
                        // A preflight no handler took: the policy answers it.
                        response = cors.preflight(request);
                    }
                    // Request beans end BEFORE the session is
                    // stored: a @PreDestroy that changes the
                    // session, or starts one, would otherwise
                    // change it after its only save.
                    endRequestBeans(request, response);
                    // Inside the logged region: a session
                    // store that fails to save is a 500 the
                    // client receives, and the request log
                    // must say so rather than record the
                    // handler's own status.
                    List ended = request.endedSessions();
                    HttpSession session = request.resolvedSession();
                    // First, so their clearing cookies come
                    // before the new session's. Each is noted
                    // BEFORE its store call, so a failure
                    // finishes the others and not it again.
                    for (int e = 0 ; ended != null && e < ended.size() ; e++) {
                        HttpSession ending = (HttpSession) ended.get(e);
                        attempted.add(ending);
                        response = sessions.finish(request, ending, response);
                    }
                    if (session != null) {
                        attempted.add(session);
                        boolean stored = false;
                        try {
                            response = sessions.finish(request, session, response);
                            stored = true;
                        } finally {
                            if (!stored) {
                                // A new session whose first save failed: its cookie
                                // was never sent, so nothing can find it again --
                                // its beans and any half-written row go now.
                                sessions.discardUnsaved(session);
                            }
                        }
                    }
                } catch (ResponseStatusException chosen) {
                    if (response != null) {
                        response.discard();
                    }
                    // The listener answers with the status the handler chose,
                    // so that is what the request log and the metrics record.
                    // Left to the clause below, a 409 the client received was
                    // logged and counted as a 500 with an error attached. Only
                    // a status of 500 and above is a failure of the handler.
                    status = chosen.getStatus();
                    failed(request, attempted, startedMillis,
                            status >= 500 ? chosen : null, status);
                    // Thrown on past the policies below, and still answered
                    // with them: the listener builds the status-only answer
                    // and hands it to decorateFallback above, which puts the
                    // CORS and security headers on it. Compression is the one
                    // policy it does without, on a body of a few words.
                    throw chosen;
                } catch (Exception err) {
                    // The handler's response is replaced by a 500; a
                    // file it carried is closed here or never.
                    if (response != null) {
                        response.discard();
                    }
                    failed(request, attempted, startedMillis, err, 500);
                    throw err;
                } catch (Error err) {
                    if (response != null) {
                        response.discard();
                    }
                    // The same clean-up: an invalidated session
                    // must still be deleted, or the client's old
                    // cookie keeps its signed-in state.
                    failed(request, attempted, startedMillis, err, 500);
                    throw err;
                }
                if (response != null && (cors != null || compression != null || secured)) {
                    // A copy first. The handler may return one Response for every
                    // request -- a static final constant -- and both policies write
                    // into the object they are handed: compression replaced its body
                    // with gzip for good, so the next client that never offered gzip
                    // got it anyway, and CORS pinned the first allowed origin onto
                    // it. withHeaders shares the map, and every write replaces it.
                    response = response.withHeaders(response.extraHeaders);
                }
                if (cors != null) {
                    cors.decorate(request, response);
                }
                if (secured && response != null) {
                    // Into the copy made above, never the handler's own object.
                    security.decorate(request, response);
                }
                if (compression != null) {
                    compression.apply(request, response);
                }
                // Null is a 404 from here, which is what a
                // router answers for a path it does not route.
                // An exception the error route answered is still the
                // handler's failure, and the log says so.
                Object handled = request.getAttribute(
                        com.codename1.backend.web.RequestDispatcher.ERROR_EXCEPTION);
                requestLog.record(request, response == null ? 404
                        : response.getStatus(), startedMillis,
                        handled instanceof Throwable ? (Throwable) handled : null);
                status = response == null ? 404 : response.getStatus();
                return response;
            } finally {
                // In the finally so a failed request is in
                // the duration histogram too, and so the
                // route label it set is cleared -- left
                // behind, the worker's next unrouted
                // request would be recorded under it.
                com.codename1.impl.backend.MetricsAccess.get().requestEnded(started,
                        request.getMethod(), status);
                // Destroyed while this is still the current
                // request: a @PreDestroy that calls another
                // request-scoped bean goes through that bean's
                // stand-in, which looks the request up.
                try {
                    // Normally done already, and then a
                    // no-op: the beans are taken once.
                    endRequestBeans(request);
                } finally {
                    try {
                        // FIRST, while this server's executors and tracer are
                        // still the thread's: leaving may run the @PreDestroy of
                        // a retired session's beans, and a destroy callback that
                        // submits a task or starts a span belongs to this server
                        // -- restored first, it went to the newest other server's
                        // executors or tracer, or to the defaults.
                        sessions.leave(request);
                    } finally {
                        if (security != null) {
                            // After the request beans and the session beans, whose
                            // destroy callbacks may still ask who the caller is, and
                            // always: this thread serves the connection's next
                            // request, which must not inherit this one's identity.
                            security.leave(previousSecurity);
                        }
                        if (track) {
                            CURRENT_REQUEST.set(previous);
                        }
                        Tasks.leave(previousTasks);
                        Tracing.disown(previousOwner);
                        HttpSession.leaveRequest(previousServing);
                        // Last: a stop() this request made tears down only now.
                        inFlight.leave();
                    }
                }
            }
        }
    }

    /// The address a client should use for a listener bound to `host`: the
    /// address itself -- a listener bound to one address answers on no other --
    /// in brackets when it is IPv6, and 127.0.0.1 for every-interface binds.
    static String advertised(String host) {
        String h = host == null ? "" : host.trim();
        if (h.length() == 0 || "0.0.0.0".equals(h) //NOPMD AvoidUsingHardCodedIP - recognises the wildcard bind
                || "::".equals(h) || "[::]".equals(h)) {
            return "127.0.0.1"; //NOPMD AvoidUsingHardCodedIP - loopback, what a local client reaches a wildcard bind at
        }
        return h.indexOf(':') >= 0 && !h.startsWith("[") ? "[" + h + "]" : h;
    }

    /// The directory the app's web build is looked for in when
    /// [Config#WEBAPP_ROOT] names none.
    static final String DEFAULT_WEBAPP_ROOT = "webapp";

    /// The handler serving the app's web build, or null when there is none to
    /// serve.
    ///
    /// The build puts the browser version of the app in a directory, and the
    /// server that finds one answers with it: a person opens the server's
    /// address and is using the app, with nothing installed. Like Spring Boot's
    /// `static/` it needs no setting when the directory is where it is expected
    /// -- `webapp` beside the configuration, in the working directory -- and
    /// like it an `index.html` is what makes a directory a site.
    ///
    /// A directory that is NAMED and is not one is a mistake, and a start-up
    /// error: a server told where its app is and serving a 404 there instead
    /// is a deployment that looks finished. The default directory being absent
    /// is the ordinary state of a server with no web build, and says nothing.
    ///
    /// Every file is revalidated unless [Config#WEBAPP_CACHE_CONTROL] says
    /// otherwise, because the files of a build keep their names: a cached
    /// script from the last deployment running against this one's server is
    /// the failure, and a 304 for each of a couple of dozen files is the cost.
    static StaticFiles webApp(Config config) throws IOException {
        if (!config.getBoolean(Config.WEBAPP_ENABLED, true)) {
            return null;
        }
        String named = config.get(Config.WEBAPP_ROOT);
        boolean chosen = named != null && named.length() > 0;
        String root = chosen ? named : DEFAULT_WEBAPP_ROOT;
        if (FileIo.realPath(root + "/index.html") == null) {
            if (chosen) {
                throw new IOException(Config.WEBAPP_ROOT + " is " + root + ", which holds no "
                        + "index.html; build the app for the web into it, or remove the setting");
            }
            return null;
        }
        return new StaticFiles(root, config.get(Config.WEBAPP_PATH, "/"), "index.html",
                config.get(Config.WEBAPP_CACHE_CONTROL, "no-cache"), true);
    }

    /// Whether `host` names this machine's loopback interface.
    ///
    /// Only what is loopback by definition: `localhost`, the IPv6 `::1`, and a
    /// NUMERIC IPv4 literal in 127/8. A name that merely starts "127." --
    /// 127.backend.example -- resolves wherever its DNS says, and a prefix test
    /// took it for loopback and let a tokenless MCP endpoint listen publicly.
    static boolean isLoopback(String host) {
        String h = host.trim();
        if ("localhost".equalsIgnoreCase(h) || "::1".equals(h) //NOPMD AvoidUsingHardCodedIP - recognises loopback
                || "[::1]".equals(h)
                || "0:0:0:0:0:0:0:1".equals(h)) { //NOPMD AvoidUsingHardCodedIP - recognises loopback
            return true;
        }
        // By hand: vm/JavaAPI has no String.split.
        int octets = 0;
        int start = 0;
        for (int end = 0 ; end <= h.length() ; end++) {
            if (end < h.length() && h.charAt(end) != '.') {
                char c = h.charAt(end);
                if (c < '0' || c > '9' || end - start >= 3) {
                    return false;
                }
                continue;
            }
            if (end == start || Integer.parseInt(h.substring(start, end)) > 255
                    || (octets == 0 && !"127".equals(h.substring(start, end)))) {
                return false;
            }
            octets++;
            start = end + 1;
        }
        return octets == 4;
    }

    /// Where a server's websocket endpoints come from.
    ///
    /// Deliberately the same shape as [Handlers]: the server calls this once
    /// while it is starting, with whatever it opened, and the callback registers
    /// what it wants. A controller is found by the build, a Handler is called, a
    /// DataSource is handed over -- nothing in this runtime is configured by an
    /// application reaching into a started server, and websockets are not the
    /// exception.
    public interface WebSocketEndpoints {
        void register(HttpServer.WebSocketRegistry registry, DataSource dataSource,
                      EntityManager entities) throws Exception;
    }

    /// Collects what a server needs and starts one.
    /// A route the server serves on its own behalf -- the management endpoints,
    /// the MCP endpoint -- seen through a type that names neither. Only the
    /// builder methods that install one create it, so a server whose entry point
    /// never calls them links none of their code.
    abstract static class OwnRoute {
        /// The handler this configuration asks for, or null when it is off.
        abstract HttpServer.Handler open(Config config, String serviceName, List tools)
                throws IOException;

        /// Called once the server is running, with what [#open] returned.
        abstract void attach(HttpServer.Handler opened, Backend running);

        /// The setting that would guard `opened` when it answers anyone who
        /// reaches the port, or null when it's guarded.
        String unguardedBy(HttpServer.Handler opened) {
            return null;
        }

        /// The start-up line naming where `opened` is served, under `base`.
        String announce(HttpServer.Handler opened, String base) {
            return null;
        }
    }

    /// The security layer, seen through a type that names none of it. Only
    /// [Builder#securityRoute] installs one, so a server whose entry point never
    /// links the layer has none of its code.
    abstract static class SecurityRoute {
        /// The layer for `chains` -- the application's `SecurityFilterChain` beans,
        /// in the order they are asked -- on a server that does or does not
        /// terminate TLS itself.
        abstract RequestSecurity open(Config config, List chains, boolean tls) throws Exception;
    }

    public static final class Builder {
        private Config config;
        private final List handlers = new ArrayList();
        private Handlers factory;
        private DataSource dataSource;
        private String dataSourceUrl;
        private int port = -1;
        private int backlog = -1;
        private int workers = -1;
        private int shutdownMillis = -1;
        private String host;
        /// Whether host() was called: null is then the wildcard the caller chose,
        /// which configuration must not replace.
        private boolean hostSet;
        private Tls tls;
        private String tlsCertificate;
        private String tlsKey;
        private StaticFiles staticFiles;
        private WebSocketEndpoints webSocketEndpoints;
        private boolean createTables;
        private final List mcpTools = new ArrayList();
        /// The application a start in progress has begun building, until a Backend owns it.
        private BackendApplication createdApplication;
        /// The executors a start in progress opened, until a Backend owns them.
        private Tasks.Registry startingTasks;
        private boolean createTablesGiven;
        private boolean migrations;
        private boolean migrationsGiven;
        private boolean handlersNeedADatabase;
        private boolean quiet;
        private Tracer tracer;
        private BackendApplication application;
        private MetricReader metricReader;
        private OwnRoute managementRoute;
        /// Whether the build linked the JavaScript client's CORS proxy; see [#corsProxy].
        private boolean corsProxy;
        private OwnRoute mcpRoute;
        /// The build's OpenAPI document, when it linked the docs; see [#openApi].
        private String openApiDocument;
        private boolean testApplication;
        private SecurityRoute securityRoute;
        private String[] compiledSettings;
        private String serviceName;

        Builder(Config config) {
            this.config = config;
        }

        /// Adds a handler. They are tried in the order they were added and the
        /// first that answers wins, so the generated routers go in before any
        /// catch-all.
        public Builder handler(HttpServer.Handler handler) {
            if (handler != null) {
                handlers.add(handler);
            }
            return this;
        }

        /// The build-generated wiring of this server's beans. See
        /// [BackendApplication]; the generated entry point calls this.
        Builder application(BackendApplication application) {
            this.application = application;
            return this;
        }

        /// Adds handlers built once the database exists. See [Handlers].
        public Builder handlers(Handlers factory) {
            this.factory = factory;
            return this;
        }

        /// Registers this server's websocket endpoints when it starts.
        ///
        /// Called once, before the listener accepts anything, so there is no window
        /// in which a route exists in the application's mind and not in the
        /// server's -- which is what a `websocket(path, endpoint)` setter on a
        /// started server left open.
        public Builder webSockets(WebSocketEndpoints endpoints) {
            this.webSocketEndpoints = endpoints;
            return this;
        }

        /// The port. Otherwise cn1.server.port, PORT, or 8080.
        public Builder port(int port) {
            this.port = port;
            return this;
        }

        /// The address to bind, or null (or "") for every interface. Otherwise
        /// cn1.server.address; called, it wins over that, the wildcard included.
        public Builder host(String host) {
            this.host = host;
            this.hostSet = true;
            return this;
        }

        /// The listen backlog. Otherwise cn1.server.backlog, or 512.
        public Builder backlog(int backlog) {
            this.backlog = backlog;
            return this;
        }

        /// The size of the request thread pool. Otherwise cn1.server.workers, or 16.
        public Builder workers(int workers) {
            this.workers = workers;
            return this;
        }

        /// How long a stop waits for requests in flight.
        public Builder shutdownTimeoutMillis(int millis) {
            this.shutdownMillis = millis;
            return this;
        }

        /// Terminates TLS with this certificate and key.
        ///
        /// Drops a context given to the other overload earlier, because
        /// resolveTls answers from the context FIRST: without this, a builder
        /// configured conditionally kept serving the old certificate and this call
        /// did nothing at all -- silently, which is the part that matters, since
        /// an obsolete certificate looks like a working server until it expires.
        /// The last TLS choice wins, as it does for every other setter here.
        ///
        /// Only when something is actually supplied. tls(null, null) is not a
        /// way to turn a context off; it would make an argument nobody meant as a
        /// choice erase one that was.
        public Builder tls(String certificatePath, String keyPath) {
            this.tlsCertificate = certificatePath;
            this.tlsKey = keyPath;
            if (certificatePath != null || keyPath != null) {
                this.tls = null;
            }
            return this;
        }

        /// Terminates TLS with a context the caller built.
        ///
        /// Drops paths given to the other overload earlier, for the reason
        /// stated there, and on the same terms: a null context is not a choice and
        /// erases nothing.
        public Builder tls(Tls tls) {
            this.tls = tls;
            if (tls != null) {
                this.tlsCertificate = null;
                this.tlsKey = null;
            }
            return this;
        }

        /// Serves a directory, after every handler, so a file cannot shadow a route.
        public Builder staticFiles(String root, String prefix, String indexFile,
                                   String cacheControl) throws IOException {
            this.staticFiles = new StaticFiles(root, prefix, indexFile, cacheControl);
            return this;
        }

        /// The database, as a SQLite path or a postgres:// or mysql:// URL.
        ///
        /// Drops a pool given to the other overload earlier: openDataSource
        /// answers from the pool FIRST, so without this a builder configured
        /// conditionally kept the earlier pool and this call was ignored -- which
        /// is a server reading and WRITING to the wrong database while its
        /// configuration says otherwise. The last choice wins.
        ///
        /// Ownership follows the same rule and stays correct either way: the
        /// builder opens this URL itself and therefore closes it, while a pool
        /// handed in belongs to the caller.
        public Builder dataSource(String url) {
            this.dataSourceUrl = url;
            if (url != null) {
                this.dataSource = null;
            }
            return this;
        }

        /// A pool the caller opened. It is closed when this server stops.
        ///
        /// Drops a URL given to the other overload earlier, for the reason
        /// stated there. A null pool is not a choice and erases nothing.
        public Builder dataSource(DataSource dataSource) {
            this.dataSource = dataSource;
            if (dataSource != null) {
                this.dataSourceUrl = null;
            }
            return this;
        }

        /// Whether to create the table of every generated entity at start-up.
        /// Otherwise cn1.orm.createTables, which defaults to true on a development
        /// profile and false everywhere else.
        public Builder createTables(boolean create) {
            this.createTables = create;
            this.createTablesGiven = true;
            return this;
        }

        /// Whether to apply pending migrations at start-up. Otherwise
        /// cn1.flyway.enabled, which defaults to true. See [Migrations].
        public Builder migrations(boolean migrate) {
            this.migrations = migrate;
            this.migrationsGiven = true;
            return this;
        }

        /// Says that the handlers this server builds need a database, so one is
        /// opened even when nothing else asks for it.
        ///
        /// The generated entry point calls this when any controller declares a
        /// constructor taking a [DataSource] or an
        /// [EntityManager]. Without it, a controller that declares a
        /// database dependency, has no entities behind it, and runs on a
        /// development profile with no URL configured was refused at start-up by
        /// [#requireDataSource] -- whose message suggests running on a
        /// development profile, which is what was already happening.
        ///
        /// The alternative was to open the development default whenever the
        /// profile allows it. That is the wrong fix: it would give a database to
        /// every server that has no use for one, which contradicts "a server with
        /// no database opens none" and costs a file handle to prove it. What was
        /// actually missing is that a DECLARED dependency did not drive the
        /// decision, and the build knows exactly which controllers declare one.
        public Builder requiresDataSource() {
            this.handlersNeedADatabase = true;
            return this;
        }

        /// Traces every request with this tracer, once [Tracer#open] has read
        /// the configuration and agreed to. The build calls this from the entry
        /// point it generates for a project that enables OpenTelemetry, which is
        /// why nothing else refers to a tracer implementation.
        public Builder tracing(Tracer tracer) {
            this.tracer = tracer;
            return this;
        }

        /// Exports metrics with this reader, once `open` has read the
        /// configuration and agreed to. The build calls this from the entry point
        /// of a project that enables OpenTelemetry.
        public Builder metrics(MetricReader reader) {
            this.metricReader = reader;
            return this;
        }

        /// Serves the MCP endpoint, with the application's `@McpTool`
        /// methods and, when `devTools` is given and the profile is a
        /// development one, the development tools. The build calls this; see
        /// [McpServer].
        ///
        /// This method is the only code that names the endpoint's classes. The
        /// generated entry point calls it only for a build that asked for MCP, and
        /// the translator drops a method nothing calls -- so a server that did not
        /// ask has none of the endpoint in its binary.
        Builder mcp(final McpServer.Extension devTools) {
            this.mcpRoute = new OwnRoute() {
                @Override
                HttpServer.Handler open(Config config, String name, List tools)
                        throws IOException {
                    return McpServer.fromConfig(config, devTools,
                            name, tools);
                }

                // Each cast is of the object open() above returned, never
                // anything else.
                @Override
                void attach(HttpServer.Handler opened, Backend running) {
                    ((McpServer) opened).attach(running);
                }

                @Override
                String unguardedBy(HttpServer.Handler opened) {
                    return ((McpServer) opened).hasToken() ? null
                            : McpServer.TOKEN;
                }

                @Override
                String announce(HttpServer.Handler opened, String base) {
                    McpServer server =
                            (McpServer) opened;
                    return "cn1: MCP endpoint at " + base + server.getPath()
                            + (server.hasDevTools() ? " (with development tools)" : "");
                }
            };
            return this;
        }

        /// Says this is the application of a `@BackendTest`, which is built without the
        /// management endpoints, the MCP endpoint and the exporters whatever the module's
        /// settings ask for; see
        /// [com.codename1.impl.backend.BackendAccess#testApplication(Backend.Builder)].
        Builder testApplication() {
            this.testApplication = true;
            return this;
        }

        /// Serves the management endpoints -- health, metrics, jobs and managed
        /// beans -- when the configuration turns them on; see [Management]. Like
        /// [#mcp], this is the only code that names them, and the generated entry
        /// point calls it only for a build that asked for them.
        Builder management() {
            this.managementRoute = new OwnRoute() {
                @Override
                HttpServer.Handler open(Config config, String name, List tools)
                        throws IOException {
                    return Management.fromConfig(config);
                }

                @Override
                void attach(HttpServer.Handler opened, Backend running) {
                    ((Management) opened).attach(running);
                }
            };
            return this;
        }

        /// Serves the same-origin proxy the JavaScript client reaches hosts without
        /// CORS headers through, when the configuration turns it on; see
        /// [CorsProxyRoute]. Like [#management], the generated entry point calls
        /// this only for a build that asked, so a server without it links none of
        /// the route.
        Builder corsProxy() {
            this.corsProxy = true;
            return this;
        }

        /// Serves `document`, the OpenAPI document the build wrote from the route
        /// table, and a Swagger UI page for it, unless the configuration turns them
        /// off; see [com.codename1.impl.backend.OpenApiDocs]. Like [#management],
        /// the generated entry point calls this only for a build that asked.
        Builder openApi(String document) {
            this.openApiDocument = document;
            return this;
        }

        /// Puts the security layer in front of the application's routes; see
        /// [com.codename1.backend.security.SecurityFilterChain]. Like [#mcp] and
        /// [#management], this is the only code that names the layer, and the
        /// generated entry point calls it only for a build that found a chain
        /// bean -- so a server without one has none of the layer in its binary.
        Builder security() {
            return securityRoute(new SecurityRoute() {
                @Override
                RequestSecurity open(Config config, List chains, boolean tls) {
                    return com.codename1.impl.backend.security.SecurityAccess.get()
                            .runtime(config, chains, tls);
                }
            });
        }

        /// Puts `route`'s security layer between the server's own routes and the
        /// application's, once the application's beans are built and when any of
        /// them is a `SecurityFilterChain`.
        Builder securityRoute(SecurityRoute route) {
            this.securityRoute = route;
            return this;
        }

        /// Settings compiled in from the settings annotations, as key and value
        /// pairs: the bottom layer of the configuration, below the properties
        /// files and the environment. The build calls this.
        private boolean compiledTrue(String key) {
            if (compiledSettings == null) {
                return false;
            }
            for (int i = 0; i + 1 < compiledSettings.length; i += 2) {
                if (key.equals(compiledSettings[i])) {
                    return "true".equalsIgnoreCase(compiledSettings[i + 1].trim());
                }
            }
            return false;
        }

        Builder compiledSettings(String[] keysAndValues) {
            this.compiledSettings = keysAndValues;
            return this;
        }

        /// Adds a tool of the program's own to the MCP endpoint, beside the
        /// `@McpTool` methods the build found. Needs [#mcp].
        Builder mcpTool(com.codename1.impl.backend.mcp.McpTool tool) {
            if (tool == null) {
                throw new IllegalArgumentException("No tool");
            }
            mcpTools.add(tool);
            return this;
        }

        /// The name this server reports itself as, to MCP clients.
        Builder serviceName(String name) {
            this.serviceName = name;
            return this;
        }

        private String[] programArguments = new String[0];

        /// The program's command-line arguments, which the
        /// [CommandLineRunner] and [ApplicationRunner] beans are given. The
        /// generated main passes its own.
        public Builder arguments(String... args) {
            this.programArguments = args == null ? new String[0] : args.clone();
            return this;
        }

        /// Suppresses the line this prints when the server comes up.
        public Builder quiet() {
            this.quiet = true;
            return this;
        }

        private SessionStore sessionStore;

        /// Keeps sessions in `store` instead of the configured one. Installed
        /// before the server listens, so no request can have used another store
        /// first -- which is why this is the way to set one, rather than
        /// replacing the store of a server already running.
        public Builder sessionStore(SessionStore store) {
            this.sessionStore = store;
            return this;
        }

        /// Starts the server and returns, without installing a signal handler or
        /// waiting. Tests want this; a process wants [#run].
        public Backend start() throws Exception {
            claimProcess();
            // Before the application's started() callback, which may open a pin.
            BoardHardware.install();
            BoardRealtime.install();
            Backend running = null;
            try {
                running = startOnce();
                return running;
            } finally {
                settleProcess(running);
            }
        }

        private Backend startOnce() throws Exception {
            if (config == null) {
                config = Config.load();
            }
            config = config.withCompiledDefaults(compiledSettings);
            // Before anything logs: the logging.level.* settings decide what the
            // rest of the start-up writes.
            com.codename1.backend.log.Logging.configure(config);
            // Before anything is opened: a setting only the build could have
            // acted on is refused here rather than silently doing nothing.
            BuildTimeSettings.require(config, managementRoute != null || testApplication,
                    mcpRoute != null || testApplication,
                    openApiDocument != null || testApplication,
                    tracer != null || metricReader != null || testApplication,
                    corsProxy || testApplication);
            // The codecs were written for one null policy; Map values follow the
            // same one at run time, and a configuration that asks for the other
            // would give one response two policies.
            boolean omitNulls = config.getBoolean(Json.OMIT_NULLS, false);
            if (compiledSettings != null && omitNulls != compiledTrue(Json.OMIT_NULLS)) {
                throw new IllegalStateException(Json.OMIT_NULLS + " is " + omitNulls
                        + " at run time but the JSON codecs were built with it "
                        + !omitNulls + ". It is a build-time setting: set it in the "
                        + "module's application.properties and build again.");
            }
            Json.omitNullMapValues = omitNulls;
            // And the other way: a server built to export that is told not to.
            boolean telemetryOff = BuildTimeSettings.leftOut(config,
                    BuildTimeSettings.TELEMETRY);
            // BEFORE the database, so the statements start-up runs -- the ORM's
            // CREATE TABLE -- are traced like any other, and before anything that
            // could fail, so a refused configuration is refused up front.
            boolean tracing = tracer != null && !telemetryOff && tracer.open(config);
            // Installed without stopping whatever tracer was there before -- another
            // server's, or one the program installed -- which is retired only once
            // this start-up commits, and put back if it does not.
            Tracing.Swap claim = tracing ? Tracing.swap(tracer) : null;
            Backend started;
            // A flag and a finally, not a catch of Exception: an Error -- a bean's
            // static initializer failing, a class missing -- must undo the start
            // as surely as an exception does, and none of these clean-ups rethrow
            // anything but what they caught.
            boolean ok = false;
            try {
                // The tracer itself rather than a flag, so the start-up below
                // cannot ask a flag and then dereference a field on its word.
                started = startTraced(tracing ? tracer : null);
                ok = true;
            } finally {
                if (!ok && tracing) {
                    Tracing.rollBack(claim);
                }
            }
            if (tracing) {
                // Owned: this server's tracer runs until this server stops it,
                // whatever server starts after it in the same process.
                Tracing.commit(claim, true);
            }
            return started;
        }

        private Backend startTraced(Tracer active) throws Exception {
            Object callerTasks = Tasks.peek();
            try {
                return startTracedOnce(active);
            } finally {
                Tasks.leave(callerTasks);
            }
        }

        private Backend startTracedOnce(Tracer active) throws Exception {
            DataSource pool = openDataSource();
            boolean ok = false;
            try {
                Backend started = startWith(pool, active);
                ok = true;
                return started;
            } finally {
                if (!ok) {
                    abandonStart(pool);
                }
            }
        }

        /// Undoes a start that failed after the pool opened, however it failed.
        private void abandonStart(DataSource pool) {
            // EVERY failure after the pool is open, not just the bind. A
            // controller constructor that rejects its configuration, a
            // static root that is not a directory, a CREATE TABLE the
            // server refuses: each of those used to leave the connections
            // open, and a supervisor that retries turns that into a pool of
            // dead sessions the database still counts.
            //
            // Only a pool this builder OPENED. One handed in belongs to the
            // caller and is theirs to close.
            // Ownership is whether THIS BUILDER opened it, which is not the
            // same as whether anything was configured: .dataSource(url)
            // makes the builder open one, and reading "was one configured" here
            // left exactly that case leaking on a failed start.
            BackendApplication built = createdApplication;
            createdApplication = null;
            Tasks.Registry tasks = startingTasks;
            startingTasks = null;
            if (tasks != null) {
                // Whatever @PostConstruct submitted stops before the beans it
                // uses are destroyed, as in stop() -- and with stop()'s grace. A
                // zero wait only interrupted a running task, which it may ignore,
                // and went straight on to its beans' @PreDestroy and the pool's
                // close while it was still using both.
                Tasks.shutdown(tasks, startupDrainMillis());
            }
            if (built != null) {
                // Before the pool closes, as Backend.stop() orders it, so a
                // bean can still flush to the database on its way out.
                try {
                    built.stopped();
                } catch (Throwable destroyErr) {
                    System.err.println("Destroying the application's beans failed: "
                            + destroyErr);
                }
            }
            if (pool != null && dataSource == null) {
                pool.close();
            }
        }

        /// The shutdown timeout for tearing down a failed start: the configured
        /// one, or none when it is itself what failed -- a negative value, or one
        /// that does not parse.
        private int startupDrainMillis() {
            if (shutdownMillis >= 0) {
                return shutdownMillis;
            }
            try {
                int configured = config == null ? 10000
                        : config.getInt(Config.SERVER_SHUTDOWN_MILLIS, 10000);
                return Math.max(0, configured);
            } catch (IOException err) {
                // The unreadable value is what failed the start; nothing to wait by.
                return 0;
            } catch (RuntimeException err) {
                return 0;
            }
        }

        /// [#start] once the database, if any, is open.
        private Backend startWith(DataSource pool, Tracer active) throws Exception {
            // BEFORE the entity manager: createTables fills in what is missing and
            // validateSchema reads what is there, so both have to see the schema the
            // migrations leave. Before the session store too, which creates its own
            // table on first use.
            runMigrations(pool);
            EntityManager manager = openEntityManager(pool);
            List routers = new ArrayList();
            com.codename1.backend.web.ControllerHooks notFoundHooks = null;
            HttpServer.Handler relay = active != null ? active.relay() : null;
            if (relay != null) {
                // FIRST: it answers one exact path, and a catch-all handler
                // added before it would otherwise take the app's exports.
                routers.add(relay);
            }
            // The OpenAPI document and Swagger UI ahead of the application's own
            // routers, so a catch-all route cannot answer them; but among the
            // application's routers, so the security layer stands in front of them.
            com.codename1.impl.backend.OpenApiDocs openApiDocs = openApiDocument == null
                    || BuildTimeSettings.leftOut(config, BuildTimeSettings.OPENAPI) ? null
                    : com.codename1.impl.backend.OpenApiDocs.fromConfig(config, openApiDocument);
            if (openApiDocs != null) {
                routers.add(openApiDocs);
            }
            routers.addAll(handlers);
            // FIRST among the routers, after the relay: its paths are its own, and
            // a catch-all controller route must not answer a health check.
            HttpServer.Handler management = managementRoute == null ? null
                    : managementRoute.open(config, serviceName, null);
            if (management != null) {
                // At the front, not appended: the handlers above are already in
                // the list, and a catch-all one would otherwise answer
                // /manage/health or a managed operation's path first.
                routers.add(relay != null ? 1 : 0, management);
            }
            // Ahead of the application's routers too, for the same reason: the
            // web build's catch-all would otherwise answer cn1-cors-proxy with
            // index.html.
            CorsProxyRoute proxyRoute = !corsProxy
                    || BuildTimeSettings.leftOut(config, BuildTimeSettings.CORS_PROXY) ? null
                    : CorsProxyRoute.fromConfig(config);
            if (proxyRoute != null) {
                routers.add(relay != null ? 1 : 0, proxyRoute);
                if (proxyRoute.isOpen() && !quiet) {
                    System.out.println("cn1: the CORS proxy at " + proxyRoute.path()
                            + " forwards to any public host; set "
                            + CorsProxyRoute.ALLOWED_TARGETS + " before serving it to the "
                            + "Internet");
                }
            }
            // This server's executors, which the threads building and serving
            // it carry; Tasks explains why they are not the process's.
            final Tasks.Registry tasks = Tasks.open(config);
            startingTasks = tasks;
            final InFlight inFlight = new InFlight();
            // Restored by startTraced when this returns or throws.
            Tasks.enter(tasks);
            // From here until a Backend owns it, a failed start must still run
            // the destroy callbacks of the beans create() built -- including a
            // create() that fails partway -- or a caller that retries leaks
            // whatever their constructors and @PostConstruct opened.
            createdApplication = application;
            // Fresh for every start, so a builder started twice does not carry
            // the first server's beans into the second.
            List tools = new ArrayList(mcpTools);
            List managedBeans = new ArrayList();
            WiringEnvironment environment = null;
            if (application != null) {
                environment = new WiringEnvironment(config, pool, manager, tools, managedBeans);
                // Before the beans are built, so one that is called while they
                // are -- from a @PostConstruct -- finds what is registered so
                // far; and again after, which is what publishes the finished map
                // to the threads that serve.
                tasks.namedBeans(environment.namedBeans());
                HttpServer.Handler[] built = application.create(environment);
                tasks.namedBeans(environment.namedBeans());
                if (built != null) {
                    for (HttpServer.Handler element : built) {
                        if (element != null) {
                            routers.add(element);
                        }
                    }
                }
            }
            // After the application: its @McpTool methods are registered while its
            // beans are built, and whether the endpoint has anything to serve
            // depends on them.
            HttpServer.Handler mcpServer = mcpRoute == null ? null
                    : mcpRoute.open(config, serviceName, tools);
            if (mcpServer != null) {
                routers.add(0, mcpServer);
            }
            // A tokenless MCP endpoint -- the development default -- answers
            // anyone who can reach the port, and its tools write SQL and call every
            // handler. With no address chosen the listener would bind every
            // interface, so it binds loopback instead; an address chosen
            // explicitly that is not loopback needs the token.
            // An explicit host() -- null or "" meaning every interface -- beats the
            // configured address, as every other builder setter beats its key.
            boolean everyInterfaceChosen = hostSet && (host == null || host.length() == 0);
            String bindHost = everyInterfaceChosen ? null
                    : hostSet ? host : config.get(Config.SERVER_ADDRESS, null);
            String unguardedBy = mcpServer == null ? null : mcpRoute.unguardedBy(mcpServer);
            if (unguardedBy != null) {
                if (everyInterfaceChosen) {
                    throw new IOException("The MCP endpoint has no token and the server was "
                            + "asked to listen on every interface, so any machine that reaches it "
                            + "could run its tools; set " + unguardedBy
                            + ", or bind to a loopback address");
                }
                if (bindHost == null || bindHost.length() == 0) {
                    bindHost = "127.0.0.1"; //NOPMD AvoidUsingHardCodedIP - a tokenless MCP endpoint binds loopback only
                    if (!quiet) {
                        System.out.println("cn1: the MCP endpoint has no token, so the server "
                                + "listens on 127.0.0.1 only; set " + unguardedBy
                                + " to serve other machines");
                    }
                } else if (!isLoopback(bindHost)) {
                    throw new IOException("The MCP endpoint has no token and the server is "
                            + "bound to " + bindHost + ", so any machine that reaches it "
                            + "could run its tools; set " + unguardedBy
                            + ", or bind to a loopback address");
                }
            }
            if (factory != null) {
                HttpServer.Handler[] built = factory.create(pool, manager);
                if (built != null) {
                    for (HttpServer.Handler handler : built) {
                        if (handler instanceof com.codename1.backend.web.ControllerHooks) {
                            // Not a router: the wiring hands its global exception
                            // resolvers over for the paths nothing serves, which
                            // are asked only after every router and file.
                            notFoundHooks = (com.codename1.backend.web.ControllerHooks) handler;
                        } else if (handler != null) {
                            routers.add(handler);
                        }
                    }
                }
            }
            if (staticFiles == null) {
                String root = config.get(Config.STATIC_ROOT);
                if (root != null && root.length() > 0) {
                    staticFiles = new StaticFiles(root,
                            config.get(Config.STATIC_PREFIX, "/static"),
                            config.get(Config.STATIC_INDEX, "index.html"),
                            config.get(Config.STATIC_CACHE_CONTROL, "public, max-age=3600"));
                }
            }
            if (staticFiles != null) {
                // LAST, always. A file that answered before the routers could
                // shadow a route by being named like one, and which of them won
                // would depend on what happened to be in a directory.
                routers.add(staticFiles);
            }
            // The app's web build, after even those: it is mounted on / by
            // default, where it would otherwise answer for every path nothing
            // else claimed -- including a file under the static prefix that is
            // simply not there.
            StaticFiles webApp = webApp(config);
            if (webApp != null) {
                routers.add(webApp);
            }
            boolean servesWebSockets = webSocketEndpoints != null || application != null;
            // The management and MCP endpoints are the server's own, not the
            // application's: a server whose only routes are those still answers
            // every request of its users with a 404.
            int ownRoutes = (management != null ? 1 : 0) + (mcpServer != null ? 1 : 0);
            if (routers.size() == ownRoutes && !servesWebSockets) {
                throw new IOException("This server has no handlers, so every request would "
                        + "be a 404. Add a @RestController or @WebSocketMapping class "
                        + "for the build to generate one from.");
            }
            if (routers.isEmpty()) {
                // A WEBSOCKET-ONLY SERVER IS A REAL SERVER, and it is what the
                // build generates for a module whose only endpoints are
                // @WebSocketMapping. Without this that generated application
                // compiled, started, and threw before it ever bound a port.
                // Ordinary HTTP requests get the 404 they would have got anyway;
                // the upgrade path is consulted before this chain runs.
                routers.add(new NotFound());
            }
            // The server's own routes apart from the application's: the security
            // layer stands between the two. They were put at the front above, so
            // taking them out changes nobody's place in the order.
            List ownRouters = new ArrayList();
            List appRouters = new ArrayList();
            for (Object element : routers) {
                if (element == mcpServer || element == relay || element == management) { //NOPMD CompareObjectsWithEquals - the handlers themselves
                    ownRouters.add(element);
                } else {
                    appRouters.add(element);
                }
            }
            final HttpServer.Handler[] own = (HttpServer.Handler[]) ownRouters.toArray(
                    new HttpServer.Handler[ownRouters.size()]);
            final HttpServer.Handler[] chain = (HttpServer.Handler[]) appRouters.toArray(
                    new HttpServer.Handler[appRouters.size()]);
            final List securityChains = environment == null ? new ArrayList()
                    : environment.securityFilterChains();
            if (!securityChains.isEmpty() && securityRoute == null) {
                // Refused rather than served open: the application declared what
                // guards its routes, and a server that started without the layer
                // would answer every one of them to anybody.
                throw new IllegalStateException("This application has "
                        + securityChains.size() + " SecurityFilterChain bean(s), and the "
                        + "security layer was not linked into this server. The generated "
                        + "entry point links it; a server assembled by hand must too.");
            }
            int listenPort = port >= 0 ? port : config.getInt(Config.SERVER_PORT, 8080);
            int listenBacklog = backlog >= 0 ? backlog : config.getInt(Config.SERVER_BACKLOG, 512);
            int workerCount = workers >= 0 ? workers : config.getInt(Config.SERVER_WORKERS, 16);
            int drain = shutdownMillis >= 0 ? shutdownMillis
                    : config.getInt(Config.SERVER_SHUTDOWN_MILLIS, 10000);
            if (drain < 0) {
                // HttpServer.stop takes this as a duration and computes its
                // deadline as now + drain, so a negative one is a deadline
                // already past: the drain is skipped and every request in flight
                // has its socket closed mid-response. A typo in a properties
                // file would turn graceful shutdown into truncated answers and
                // say nothing. Zero is kept as the documented "do not wait",
                // like the pool's timeouts.
                //
                // Only the CONFIGURED value can be negative here: a negative
                // passed to the builder means "not set" to the ternary above,
                // the sentinel port, backlog and workers all use.
                throw new IllegalStateException(Config.SERVER_SHUTDOWN_MILLIS + " is "
                        + drain + ", and a shutdown timeout cannot be negative -- it would "
                        + "close the sockets of every request in flight instead of waiting "
                        + "for them. Use 0 to stop immediately on purpose.");
            }
            if (listenBacklog <= 0) {
                // THE TWO RUNTIMES DO NOT AGREE ABOUT A NON-POSITIVE ONE, and
                // both start anyway. Java SE hands it to ServerSocketChannel.bind,
                // where anything not positive selects an implementation default;
                // the packaged runtime hands it straight to listen(), whose
                // behaviour for 0 or less is platform-defined and which reports
                // success either way. So a mistyped properties file gives a
                // development server and a production server materially different
                // accept queues and says nothing -- which is the failure a backlog
                // exists to make visible, arrived at by configuration.
                //
                // Only the CONFIGURED value can land here: a negative passed to
                // the builder means "not set" to the ternary above, which is the
                // sentinel port, backlog and workers all use.
                throw new IllegalStateException(Config.SERVER_BACKLOG + " is "
                        + listenBacklog + ", and an accept queue cannot be empty or "
                        + "negative. It is the number of connections the kernel holds "
                        + "while the server is busy; the two runtimes read a "
                        + "non-positive one differently and both start regardless.");
            }
            Tls context = resolveTls();
            // OURS ONLY WHEN WE MADE IT, the same rule the pool follows above: a
            // context handed to .tls(Tls) belongs to the caller. On the packaged
            // runtime Tls.create allocates a native SSL_CTX, and every path out
            // of HttpServer.start below can fail -- an occupied port, a refused
            // worker count, a reactor that will not set up -- so a supervisor
            // that catches the error and retries leaked one context per attempt.
            // Ownership passes to the server once start returns; until then it
            // is this method's to release.
            //
            // Not covered by a JVM test, and cannot be: the Java SE arm's
            // Tls.create always throws and its constructor is private, so no
            // context exists to leak there. This is a packaged-runtime path.
            boolean ownsContext = context != null && tls == null;
            HttpServer server;
            Serving serving;
            // For EVERY server, handler-only ones too: their handlers can call
            // getSession(), and skipping the settings would, among other things,
            // send a TLS server's session cookie without Secure.
            final Sessions sessions = Sessions.configure(config, context != null, pool,
                    application);
            if (sessionStore != null) {
                sessions.setStore(sessionStore);
            }
            // This server's own, which the development tools switch on.
            final RequestLog requestLog = new RequestLog();
            // Whether THIS server records request metrics, known only once the
            // exporter has opened below; until then, and on a server that turned
            // metrics off, its requests stay out of the process's histograms.
            // Atomic: the workers are running before it is known, and a plain
            // write would not have to become visible to them at all.
            final java.util.concurrent.atomic.AtomicBoolean instrumented =
                    new java.util.concurrent.atomic.AtomicBoolean();
            boolean bound = false;
            final BackendApplication app = application;
            final boolean track = application != null && application.tracksCurrentRequest();
            try {
                HttpServer.WebSocketRoutes routes = null;
                if (webSocketEndpoints != null || application != null) {
                    routes = new HttpServer.WebSocketRoutes() {
                        @Override
                        public void register(HttpServer.WebSocketRegistry direct)
                                throws Exception {
                            // Every endpoint's callbacks carry this server's
                            // executors, as its HTTP requests do.
                            HttpServer.WebSocketRegistry registry = withTasks(direct, tasks,
                                    active != null ? active : Tracing.NONE, inFlight, sessions);
                            // The same two arguments a Handlers factory gets,
                            // and for the same reason: an endpoint that needs
                            // the database declares it rather than reaching
                            // for a static.
                            if (webSocketEndpoints != null) {
                                webSocketEndpoints.register(registry, pool, manager);
                            }
                            if (application != null) {
                                application.registerWebSockets(registry);
                            }
                        }
                    };
                }
                JsonCodec.setMaxDepth(config.getInt(
                        JsonCodec.MAX_DEPTH_SETTING,
                        JsonCodec.MAX_DEPTH));
                Cors cors = Cors.fromConfig(config);
                Cors.routesServedOverTls(context != null);
                if (cors != null) {
                    // Whether a request arrives over TLS, for telling a same-origin
                    // request from a cross-origin one: the scheme is part of an origin.
                    cors.servedOverTls(context != null);
                }
                RequestSecurity security = securityChains.isEmpty() ? null
                        : securityRoute.open(config, securityChains, context != null);
                serving = new Serving(own, chain, security, sessions, tasks, requestLog,
                        instrumented, app,
                        track, active != null ? active : Tracing.NONE, inFlight,
                        cors, Compression.fromConfig(config));
                serving.forwarded = ForwardedHeaders.fromConfig(config);
                // The application's gRPC services, if it has any: the HTTP/2
                // streams that carry gRPC calls are routed to them directly.
                for (Object element : routers) {
                    if (element instanceof com.codename1.backend.grpc.GrpcServer) {
                        serving.grpc = (com.codename1.backend.grpc.GrpcServer) element;
                    }
                }
                serving.notFound = notFoundHooks;
                String errorPath = config.get(Config.ERROR_PATH, "/error");
                serving.errorPath = errorPath == null || errorPath.length() == 0 ? null : errorPath;
                HttpServer.configureHttp2StreamParallelism(
                        config.getInt(Config.HTTP2_STREAM_PARALLELISM, -1));
                HttpServer.configureHttp2BodyWriters(
                        config.getInt(Config.HTTP2_BODY_WRITERS, -1));
                try {
                    server = HttpServer.start(bindHost, listenPort, listenBacklog, workerCount,
                            serving, context, routes, active != null ? active : Tracing.NONE);
                } finally {
                    // The server captured it as it was made; back to the default so
                    // a bare HttpServer started later -- or after a failed bind --
                    // does not inherit this Backend's setting.
                    HttpServer.configureHttp2StreamParallelism(-1);
                }
                bound = true;
            } finally {
                if (!bound && ownsContext) {
                    context.close();
                }
            }
            // From now on this server's virtual tasks run on its own hosts, and
            // its requests are traced by its own tracer.
            synchronized (tasks) {
                tasks.server = server;
            }
            // Given to start() above, before the listener accepted anything:
            // always set, with tracing off the untraced marker, so another traced
            // server in the process cannot claim this one's requests.
            // The websocket routes went in through start() above, before the
            // listener began accepting -- registering them here instead left a
            // window in which a valid upgrade was answered as ordinary HTTP.
            boolean measuring = management != null;
            Backend backend;
            // Every failure between the bind and a Backend that owns the server
            // stops the listener: otherwise the beans are destroyed and the pool
            // closed by the outer cleanup while the orphaned listener keeps the
            // port and answers with a torn-down application. The exporter
            // refusing its configuration, an application metric that collides
            // with a built-in one, a managed gauge whose Prometheus name clashes.
            boolean owned = false;
            // Whether the reader has anything to stop: only when open() answered
            // true. False -- the contract's "nothing was started" -- is neither
            // kept nor shut down: measuring can be true for the management
            // endpoints alone, and keeping the reader on that had stop() shut
            // down a reader that never opened. Nor one whose open() THREW, which
            // starts nothing either: the likeliest reason is that the same
            // reader is already exporting for another server, and shutting it
            // down here stopped that server's exporter.
            boolean readerOpen = false;
            try {
                // Not for a server told at run time to leave the exporters out.
                if (metricReader != null
                        && !BuildTimeSettings.leftOut(config, BuildTimeSettings.TELEMETRY)) {
                    readerOpen = metricReader.open(config);
                    measuring |= readerOpen;
                }
                if (measuring) {
                    com.codename1.impl.backend.MetricsAccess.get().enableServer(server, pool);
                    instrumented.set(true);
                }
                backend = new Backend(server, pool, manager, config, drain,
                        active, application,
                        readerOpen ? metricReader : null,
                        managedBeans, sessions, tasks, requestLog,
                        environment == null ? new ArrayList() : environment.gauges());
                backend.arguments = new ApplicationArguments(programArguments);
                backend.serving = serving;
                owned = true;
            } finally {
                if (!owned) {
                    server.stop(0);
                    // The listener was accepting, so a request may already have
                    // built session-scoped beans; nothing later destroys them --
                    // the outer clean-up ends only the singletons, and after them.
                    sessions.close();
                    com.codename1.impl.backend.MetricsAccess.get().disableServer(server, pool);
                    if (readerOpen) {
                        metricReader.shutdown(0);
                    }
                }
            }
            backend.measured = measuring;
            backend.listenAddress = advertised(bindHost);
            backend.inFlight = inFlight;
            // Backend.stop() tears the beans down from here on.
            createdApplication = null;
            startingTasks = null;
            // From here the Backend owns everything, so ANY failure until it is
            // announced -- an MCP extension refusing its configuration as much
            // as a job that cannot start -- stops it: the outer clean-up no
            // longer knows the listener, the executors or the beans.
            boolean running = false;
            try {
                if (management != null) {
                    managementRoute.attach(management, backend);
                }
                if (mcpServer != null) {
                    mcpRoute.attach(mcpServer, backend);
                    if (!quiet) {
                        // The line an agent's setup instructions point at.
                        System.out.println(mcpRoute.announce(mcpServer, "http"
                                + (context != null ? "s" : "") + "://" + advertised(bindHost)
                                + ":" + server.getPort()));
                    }
                }
                if (application != null) {
                    application.started(backend);
                }
                running = true;
            } finally {
                if (!running) {
                    backend.stop();
                }
            }
            backend.markReady();
            if (!quiet) {
                announce(backend, listenPort, context != null);
            }
            return backend;
        }

        /// Starts the server, drains it on SIGTERM or SIGINT, and blocks until it
        /// stops. This is what a main does.
        public void run() throws Exception {
            run(Signals.installShutdownHandler());
        }

        /// [#run] with the answer the signal install gave.
        ///
        /// Package visible so a test can pass false. The Java SE arm's
        /// installShutdownHandler cannot fail -- the JVM registers the hook -- so
        /// the refusal below is otherwise reachable only on a translated binary
        /// under descriptor exhaustion, which is to say never, in a test.
        void run(boolean shutdownHandlerInstalled) throws Exception {
            // CHECKED, because the failure is otherwise a server that exits
            // saying it succeeded: installShutdownHandler answers false when the
            // self-pipe or the sigaction cannot be set up, and the watcher below
            // then reads its shutdown immediately, stops the server it just
            // started and exits 0. A container that never served a request,
            // reporting success.
            //
            // And BEFORE start(), so a refusal has not already bound the port.
            if (!shutdownHandlerInstalled) {
                throw new IOException("Could not install the shutdown handler, so a stop "
                        + "signal could not be waited for; refusing to start rather than "
                        + "exiting silently once it is registered");
            }
            final Backend backend = start();
            Signals.onShutdown(new StopOnSignal(backend));
            // Required: the host threads are detached, so a main that returned
            // would end the process without a word.
            backend.awaitTermination();
        }

        /// Answers nothing, so every request is a 404: the handler chain of a
        /// websocket-only server.
        private static final class NotFound implements HttpServer.Handler {
            @Override
            public HttpServer.Response handle(HttpServer.Request request) {
                return null;          // null is a 404 from the chain below
            }
        }

        /// Stops a server when the process is asked to shut down.
        private static final class StopOnSignal implements Runnable {
            private final Backend backend;

            StopOnSignal(Backend backend) {
                this.backend = backend;
            }

            @Override
            public void run() {
                // Stop accepting and let what is in flight finish. Signals
                // ends the process; exiting from here would deadlock the
                // shutdown hook this runs from.
                backend.stop();
            }
        }

        private static String blankToNull(String value) {
            return value == null || value.trim().length() == 0 ? null : value;
        }

        private Tls resolveTls() throws IOException {
            if (tls != null) {
                return tls;
            }
            String certificate = tlsCertificate != null ? tlsCertificate
                    : config.get(Config.TLS_CERTIFICATE);
            String key = tlsKey != null ? tlsKey : config.get(Config.TLS_KEY);
            // An empty setting is no setting: `cn1.server.tls.certificate=` in a
            // properties file, or the variable exported empty, serves plaintext.
            certificate = blankToNull(certificate);
            key = blankToNull(key);
            if (certificate == null || key == null) {
                if (certificate != null || key != null) {
                    // One without the other is a deployment that believes it is
                    // serving TLS. Plaintext on the port a browser will reach
                    // over https is a failure to connect at best.
                    throw new IOException("TLS needs both a certificate and a key; "
                            + (certificate == null ? Config.TLS_CERTIFICATE : Config.TLS_KEY)
                            + " is not set");
                }
                return null;
            }
            Tls created = Tls.create(certificate, key, config.getBoolean(Config.TLS_HTTP2, true));
            String clientAuth = blankToNull(config.get(Config.TLS_CLIENT_AUTH));
            if (clientAuth != null && !"none".equals(clientAuth)) {
                int mode = "want".equals(clientAuth) ? 1 : "need".equals(clientAuth) ? 2 : 0;
                if (mode == 0) {
                    created.close();
                    throw new IOException(Config.TLS_CLIENT_AUTH + " is none, want or need, not " + clientAuth);
                }
                try {
                    created.requestClientCertificates(mode, blankToNull(config.get(Config.TLS_CLIENT_CA)));
                } catch (IOException err) {
                    created.close();
                    throw err;
                }
            }
            return created;
        }

        /// The pool, or null when this server has no database.
        ///
        /// One is opened when the deployment named a database, when the caller
        /// handed one in, when a handler said it needs one (see
        /// [#requiresDataSource]), or when the build generated an entity --
        /// because an entity with nowhere to live is a server that would fail on
        /// its first query instead of at start-up.
        private DataSource openDataSource() throws IOException {
            if (dataSource != null) {
                return dataSource;
            }
            if (dataSourceUrl != null) {
                // Empty is an explicit choice too: let DataSource reject it
                // instead of silently opening a different configured database.
                // The URL is the builder's, the POOL SETTINGS are still the
                // deployment's. cn1.datasource.pool.size, the busy timeout and
                // the borrow timeout have no builder methods, so opening with
                // the defaults here left an operator no way to tune a pool whose
                // URL the code happens to name -- against this builder's own
                // rule that what it is not told comes from the configuration.
                return DataSource.open(dataSourceUrl,
                        config.getInt(Config.DATASOURCE_POOL_SIZE, 0),
                        config.getInt(Config.DATASOURCE_BUSY_MILLIS, 5000),
                        config.getInt(Config.DATASOURCE_BORROW_MILLIS, 10000),
                        config.get(Config.DATASOURCE_CONNECTION_INIT, null));
            }
            // Resolves rather than get: a compiled-in ${DATABASE_URL} that this
            // process does not set is not a database it was asked for, and a
            // server that needs none starts. One that needs one fails below, in
            // fromConfig, with the message naming the variable.
            boolean configured = config.resolves(Config.DATASOURCE_URL);
            if (!configured && !handlersNeedADatabase && EntityManager.registered().length == 0
                    && !Migrations.isRegistered()) {
                return null;
            }
            return DataSource.fromConfig(config);
        }

        /// Applies pending migrations, when there are any registered and they have not
        /// been switched off.
        ///
        /// A failure here fails the start. A server that came up on a schema it could
        /// not migrate would answer requests against tables that are not the ones its
        /// code was written for.
        private void runMigrations(DataSource pool) throws IOException {
            if (pool == null || !Migrations.isRegistered()) {
                return;
            }
            boolean run = migrationsGiven ? migrations : config.getBoolean(Config.FLYWAY_ENABLED, true);
            if (run) {
                Migrations.migrate(pool, config);
            }
        }

        private EntityManager openEntityManager(DataSource pool) throws IOException {
            EntityDefinition[] known = EntityManager.registered();
            if (known.length == 0 || pool == null) {
                return null;
            }
            EntityManager manager = EntityManager.open(pool);
            boolean create = createTablesGiven ? createTables
                    : config.getBoolean(Config.ORM_CREATE_TABLES, config.isDevelopmentProfile());
            if (create) {
                manager.createTables();
            }
            if (config.getBoolean(Config.ORM_VALIDATE_SCHEMA, true)) {
                validateSchema(manager);
            }
            return manager;
        }

        /// Refuses to start on a schema the mappings cannot use. Before the
        /// first request rather than at it: a missing column or a native
        /// TIMESTAMP behind a plain Date field otherwise fails one request at a
        /// time, and only the requests that touch it. A column stricter than its
        /// mapping (an unexpected NOT NULL) is logged and tolerated -- a
        /// legitimate design; a missing NOT NULL is not.
        private void validateSchema(EntityManager manager) throws IOException {
            if (com.codename1.impl.orm.Models.snapshot().isEmpty()) {
                // Hand-written definitions only: there is no mapping to compare.
                return;
            }
            com.codename1.orm.session.SchemaReport report = manager.schemaReport();
            if (report.isCompatible()) {
                return;
            }
            if (report.getIssues(com.codename1.orm.session.SchemaReport.Kind.UNSUPPORTED).isEmpty()
                    && report.getIssues(com.codename1.orm.session.SchemaReport.Kind.MIGRATION_REQUIRED).isEmpty()
                    && !missingNotNull(report)) {
                System.err.println("cn1: " + report);
                return;
            }
            throw new IOException("The database schema does not match the entity mappings. "
                    + "Set " + Config.ORM_VALIDATE_SCHEMA + "=false to start anyway.\n" + report);
        }

        /// A NOT NULL the mapping needs and the column lacks: a NULL already in
        /// the table fails when its row loads, so it stops startup like a type
        /// mismatch. An unmapped required column fails every insert, so it does
        /// too. Only a column stricter than its mapping is tolerated.
        private static boolean missingNotNull(com.codename1.orm.session.SchemaReport report) {
            for (com.codename1.orm.session.SchemaReport.Issue issue
                    : report.getIssues(com.codename1.orm.session.SchemaReport.Kind.CONSTRAINT_MISMATCH)) {
                String message = issue.getMessage();
                if (!message.startsWith("Unexpected NOT NULL") && !message.endsWith(": unexpected NOT NULL")) {
                    return true;
                }
            }
            return false;
        }

        /// One line saying what came up and where its data is.
        ///
        /// Through the pool's own description rather than the URL, which holds
        /// the password. A start-up line is the easiest way for a credential to
        /// reach a log aggregator.
        private void announce(Backend backend, int listenPort, boolean secure) {
            StringBuilder line = new StringBuilder("listening on ");
            line.append(secure ? "https" : "http").append(" port ").append(listenPort);
            line.append(", ").append(config.describe());
            if (backend.getDataSource() != null) {
                line.append(", database ").append(backend.getDataSource());
            }
            if (backend.getEntityManager() != null) {
                line.append(", ").append(EntityManager.registered().length).append(" entities");
            }
            System.out.println(line.toString());
        }
    }
}
