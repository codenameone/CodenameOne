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

import com.codename1.impl.backend.AsyncTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Where background work runs: the named [TaskExecutor]s, and two
/// shorthands for running something once.
///
/// ```java
///   Tasks.platform(new Runnable() { public void run() { rebuildIndex(); } });
///   Tasks.virtual(new Runnable() { public void run() { pingWebhooks(); } });
/// ```
///
/// ## Whose executors
///
/// Every server has its own executors, sized from its own configuration and
/// stopped with it: two servers in one process -- or one stopped and started
/// again -- must not share a pool, or stopping one would shut down the executor
/// the other's scheduler and `@Async` methods still submit to. The calls
/// here are static because generated code makes them, so they find the server by
/// the calling thread: a request thread, a task thread and a scheduled job all
/// carry the server they work for, and so does the thread that builds and starts
/// the beans. A thread that carries none -- one the program started itself --
/// gets the most recently started server that is still running.
///
/// ## Which thread
///
/// A virtual thread is the cheaper one, and the right one for work that waits
/// on sockets -- a PostgreSQL or MySQL query or an HTTP call parks it. It is the
/// wrong one for SQLite or file work: those block the HOST thread under the
/// virtual thread, and every other virtual thread on that host with it. See
/// `com.codename1.backend.annotations.ThreadKind`.
public final class Tasks {
    static final int AUTO = com.codename1.impl.backend.BackendAccess.AUTO;
    static final int VIRTUAL = com.codename1.impl.backend.BackendAccess.VIRTUAL;
    static final int PLATFORM = com.codename1.impl.backend.BackendAccess.PLATFORM;

    /// The executor `@Async` methods use when they name none.
    static final String DEFAULT = com.codename1.impl.backend.BackendAccess.DEFAULT_EXECUTOR;
    /// The executor scheduled jobs use when they name none.
    static final String SCHEDULING = com.codename1.impl.backend.BackendAccess.SCHEDULING_EXECUTOR;

    /// The registry of the server the calling thread works for, when it carries one.
    private static final ThreadLocal CURRENT = new ThreadLocal();
    /// Every registry not yet shut down, oldest first.
    private static final List LIVE = new ArrayList();

    private Tasks() {
    }

    /// One server's executors.
    static final class Registry {
        private final Map executors = new LinkedHashMap();
        /// The thread kind each executor was first asked for, when configuration
        /// does not decide it: a later request for the other kind is refused, as
        /// the build refuses it between annotations, rather than silently getting
        /// whichever kind happened to be asked for first.
        private final Map requestedKinds = new HashMap();
        private final Config config;
        private boolean reportedAuto;
        private boolean shutdown;
        /// The server whose hosts this registry's virtual tasks run on, once it is
        /// listening; null before that. Only meaningful when [#ownedByServer].
        HttpServer server;
        /// Whether a server opened this registry, as opposed to a bare process.
        final boolean ownedByServer;
        /// The beans the wiring registered by name for the woven code to call --
        /// a bean an authorization expression names -- or null. Kept here because
        /// this is what a thread carries of the server it works for.
        private Map namedBeans;
        /// Resources opened on first use by [Tasks#resource], closed at shutdown.
        private final Map resources = new LinkedHashMap();

        synchronized void namedBeans(Map beans) {
            this.namedBeans = beans;
        }

        synchronized Object namedBean(String name) {
            return namedBeans == null ? null : namedBeans.get(name);
        }

        Registry(Config config, boolean ownedByServer) {
            this.config = config;
            this.ownedByServer = ownedByServer;
        }

        /// The server a virtual task of this registry may go to: its own, never
        /// another backend's -- whose stop would then wait on, or abandon, a task
        /// this one still wants. Null means "run it on a platform thread".
        synchronized HttpServer virtualHost() {
            return ownedByServer ? server : HttpServer.activeServer();
        }
    }

    /// A new registry for a server that is starting, which threads without one then use.
    static Registry open(Config config) {
        if (config != null) {
            // Every executor kind the files set is checked NOW, at start-up: an
            // executor is created on first use, and a typo found then is a start
            // that looked fine and a job running on the thread it was meant to
            // leave. One set only in the environment is checked on creation.
            for (Object name : config.keys()) {
                String key = (String) name;
                if (key.startsWith("cn1.task.executor.") && key.endsWith(".kind")) {
                    try {
                        checkedKind(key, config.get(key));
                    } catch (java.io.IOException err) {
                        throw new IllegalStateException(key + " cannot be read: "
                                + err.getMessage(), err);
                    }
                }
            }
        }
        Registry r = new Registry(config, true);
        synchronized (Tasks.class) {
            LIVE.add(r);
        }
        return r;
    }

    /// Makes `registry` the calling thread's until [#leave]; answers
    /// what to restore.
    static Object enter(Registry registry) {
        Object previous = CURRENT.get();
        CURRENT.set(registry);
        return previous;
    }

    /// `work`, run under the calling thread's registry whatever thread runs it.
    static Runnable inServer(final Runnable work) {
        final Registry registry = current();
        return new Runnable() {
            @Override
            public void run() {
                Object previous = enter(registry);
                try {
                    work.run();
                } finally {
                    leave(previous);
                }
            }
        };
    }

    /// The calling thread's registry as it is, for restoring later; may be null.
    static Object peek() {
        return CURRENT.get();
    }

    static void leave(Object previous) {
        CURRENT.set(previous);
    }

    /// The calling thread's registry, the newest live one, or a new one of defaults.
    private static Registry current() {
        Registry r = (Registry) CURRENT.get();
        if (r != null) {
            return r;
        }
        synchronized (Tasks.class) {
            if (LIVE.isEmpty()) {
                // No server is running -- a test calling an @Async method
                // directly: executors take their defaults.
                LIVE.add(new Registry(null, false));
            }
            return (Registry) LIVE.get(LIVE.size() - 1);
        }
    }

    /// The bean the wiring of the calling thread's server registered under
    /// `name`, or null.
    /// The calling thread's server's configuration, or null.
    static Config currentConfig() {
        return current().config;
    }

    /// The calling thread's server's resource under `key`, opened on first use.
    /// Opened outside the registry's lock, since opening one may take a network
    /// round trip; two callers racing to open it keep the first and close the
    /// other.
    static Object resource(String key, com.codename1.impl.backend.BackendAccess.ResourceFactory
            factory) throws java.io.IOException {
        Registry r = current();
        synchronized (r) {
            if (r.shutdown) {
                throw new java.io.IOException("The server is stopping");
            }
            Object existing = r.resources.get(key);
            if (existing != null) {
                return existing;
            }
        }
        Object opened = factory.open(r.config == null
                ? Config.of(new java.util.Properties(), null) : r.config);
        synchronized (r) {
            Object existing = r.resources.get(key);
            if (existing == null && !r.shutdown) {
                r.resources.put(key, opened);
                return opened;
            }
        }
        closeQuietly(opened);
        Object existing;
        synchronized (r) {
            existing = r.resources.get(key);
        }
        if (existing == null) {
            throw new java.io.IOException("The server is stopping");
        }
        return existing;
    }

    private static void closeQuietly(Object resource) {
        if (resource instanceof java.io.Closeable) {
            try {
                ((java.io.Closeable) resource).close();
            } catch (java.io.IOException | RuntimeException err) {
                System.err.println("Closing " + resource + " failed: " + err);
            }
        }
    }

    static Object namedBean(String name) {
        return current().namedBean(name);
    }

    /// The executor called `name` of the calling thread's server, created
    /// on first use.
    ///
    /// #### Parameters
    ///
    /// - `kind`: @param kind [#AUTO], [#VIRTUAL] or [#PLATFORM]: what the
    /// code asked for, which `cn1.task.executor.<name>.kind`
    /// overrides
    static TaskExecutor executor(String name, int kind) {
        return executor(current(), name, kind);
    }

    /// The executor called `name` of the calling thread's server, created on
    /// first use as `@Async("name")` would create it -- the way to give it a
    /// [TaskDecorator] from a `@PostConstruct`, before any task is submitted.
    /// @param name the executor's name, as `@Async` and the settings spell it
    /// @return the executor
    public static TaskExecutor executor(String name) {
        return executor(current(), name, AUTO);
    }

    static TaskExecutor executor(Registry registry, String name, int kind) {
        // An unnamed executor is named by the kind of thread asked for, so an
        // @Async(thread = VIRTUAL) method never lands on the platform pool an
        // unmarked method created first -- they would otherwise share "default".
        String key = name == null || name.length() == 0
                ? (kind == VIRTUAL ? DEFAULT + "-virtual" : DEFAULT) : name;
        synchronized (registry) {
            TaskExecutor existing = (TaskExecutor) registry.executors.get(key);
            if (existing != null) {
                Integer first = (Integer) registry.requestedKinds.get(key);
                if (first != null && kind != AUTO && first.intValue() != AUTO
                        && first.intValue() != kind) {
                    throw new IllegalStateException("Executor " + key + " was created for "
                            + kindName(first.intValue()) + " threads and is now asked for "
                            + kindName(kind) + " ones; give the two another executor name, "
                            + "or set cn1.task.executor." + key + ".kind");
                }
                if (first != null && first.intValue() == AUTO && kind != AUTO) {
                    // The explicit kind wins whichever call came first: the
                    // executor stops choosing per task and runs this kind.
                    registry.requestedKinds.put(key, Integer.valueOf(kind));
                    existing.pin(kind == VIRTUAL);
                }
                return existing;
            }
            if (registry.shutdown) {
                throw new IllegalStateException("The server these tasks belong to has "
                        + "stopped; executor " + key + " cannot be created");
            }
            String prefix = "cn1.task.executor." + key + ".";
            int threads = SCHEDULING.equals(key) ? 2 : 8;
            String configured = null;
            int capacity = 0;
            String namePrefix = null;
            if (registry.config != null) {
                try {
                    threads = registry.config.getInt(prefix + "threads", threads);
                    configured = registry.config.get(prefix + "kind");
                    capacity = registry.config.getInt(prefix + "queue-capacity", 0);
                    namePrefix = registry.config.get(prefix + "thread-name-prefix", null);
                } catch (java.io.IOException err) {
                    throw new IllegalStateException("Executor " + key
                            + " cannot be configured: " + err.getMessage(), err);
                }
            }
            configured = checkedKind(prefix + "kind", configured);
            boolean virtual;
            if ("virtual".equalsIgnoreCase(configured)) {
                virtual = true;
            } else if ("platform".equalsIgnoreCase(configured)) {
                virtual = false;
            } else if (kind == AUTO) {
                // Decided per task by the executor, not here: this may run during
                // start-up, before the server's hosts exist.
                TaskExecutor created = new TaskExecutor(key, false, true, threads, registry);
                created.configure(capacity, namePrefix);
                if (configured == null) {
                    registry.requestedKinds.put(key, Integer.valueOf(kind));
                }
                registry.executors.put(key, created);
                if (!registry.reportedAuto) {
                    registry.reportedAuto = true;
                    System.out.println("cn1: background tasks marked AUTO run on virtual "
                            + "threads where the server has them, platform threads otherwise");
                }
                return created;
            } else {
                virtual = kind == VIRTUAL;
            }
            if (configured == null) {
                registry.requestedKinds.put(key, Integer.valueOf(kind));
            }
            TaskExecutor created = new TaskExecutor(key, virtual, threads, registry);
            created.configure(capacity, namePrefix);
            registry.executors.put(key, created);
            return created;
        }
    }

    private static String kindName(int kind) {
        return kind == VIRTUAL ? "VIRTUAL" : kind == AUTO ? "AUTO" : "PLATFORM";
    }

    /// A configured executor kind, trimmed; null when unset or empty. Refused,
    /// not ignored, when it is neither platform nor virtual: the setting exists to
    /// OVERRIDE the code -- typically to move database work off virtual hosts --
    /// and a typo falling back to the annotation's kind would leave it there.
    static String checkedKind(String key, String value) {
        String kind = value == null ? null : value.trim();
        if (kind == null || kind.length() == 0) {
            return null;
        }
        if (!"virtual".equalsIgnoreCase(kind) && !"platform".equalsIgnoreCase(kind)) {
            throw new IllegalStateException(key + " is \"" + kind + "\"; it must be "
                    + "platform or virtual");
        }
        return kind;
    }

    /// A task that wants to know when it will never run: the server stopped
    /// before it started and the stop dropped it ("did not start within the
    /// shutdown window"). [#abandoned] is called once, instead of run(), on the
    /// stopping thread; it must not block. An executor that counts what it
    /// submitted uses it to count the drop, or its awaitTermination waits for a
    /// task that is gone.
    public interface Abandonable extends Runnable {
        void abandoned();
    }

    /// Runs `task` once on a virtual thread, or a platform one where there are none.
    public static void virtual(Runnable task) {
        executor(null, VIRTUAL).execute(task);
    }

    /// Runs `task` once on the default pool of platform threads.
    public static void platform(Runnable task) {
        executor(null, PLATFORM).execute(task);
    }

    /// The body of a background task's virtual thread: the native entry point
    /// calls this with the token the task was queued under. Nothing in Java calls
    /// it, which is why the native source names it -- that keeps it alive through
    /// dead-code elimination.
    static void runVirtual(long token) {
        try {
            HttpServer.runVirtualTask(token);
        } catch (Throwable err) {
            // The top of a virtual thread: nothing above this can catch it.
            System.err.println("A virtual-thread task failed: " + err);
        }
    }

    /// The executors of every running server, for a listing.
    public static List executors() {
        List registries;
        synchronized (Tasks.class) {
            registries = new ArrayList(LIVE);
        }
        List out = new ArrayList();
        for (Object element : registries) {
            Registry r = (Registry) element;
            synchronized (r) {
                out.addAll(r.executors.values());
            }
        }
        return out;
    }

    /// The executors of the servers in `servers` only -- what a metric of
    /// the measured servers reads. [#executors()] also answers for a server that
    /// turned metrics off, whose queues would then appear in another server's
    /// telemetry, the one built-in metric counting work from a server that opted
    /// out.
    static List executorsOf(java.util.Collection servers) {
        List registries;
        synchronized (Tasks.class) {
            registries = new ArrayList(LIVE);
        }
        List out = new ArrayList();
        for (Object element : registries) {
            Registry r = (Registry) element;
            synchronized (r) {
                if (r.server != null && servers.contains(r.server)) {
                    out.addAll(r.executors.values());
                }
            }
        }
        return out;
    }

    /// Stops the executors of the calling thread's server, waiting up to
    /// `waitMillis` in total for what is running.
    static void shutdown(long waitMillis) {
        shutdown(current(), waitMillis);
    }

    /// Waits until no task of `registry` runs any more, or `deadline` passes --
    /// after [#shutdown], which does not wait for the task that called it.
    static void awaitIdle(Registry registry, long deadline) {
        List all;
        synchronized (registry) {
            all = new ArrayList(registry.executors.values());
        }
        for (Object element : all) {
            ((TaskExecutor) element).awaitIdle(deadline);
        }
    }

    /// Stops `registry`'s executors, waiting up to `waitMillis` in
    /// total, and retires it: nothing new is accepted, and threads that fell
    /// back to it move on to another running server's.
    static void shutdown(Registry registry, long waitMillis) {
        List all;
        synchronized (Tasks.class) {
            LIVE.remove(registry);
        }
        synchronized (registry) {
            registry.shutdown = true;
            all = new ArrayList(registry.executors.values());
        }
        long deadline = AsyncTask.deadline(System.currentTimeMillis(), Math.max(0, waitMillis));
        for (Object element : all) {
            long left = deadline - System.currentTimeMillis();
            ((TaskExecutor) element).shutdown(left > 0 ? left : 0);
        }
        // After the executors: work still finishing used these. Newest first,
        // so a resource built over another (a listener container over its
        // connection) goes before what it uses.
        List resources;
        synchronized (registry) {
            resources = new ArrayList(registry.resources.values());
            registry.resources.clear();
        }
        for (int i = resources.size() - 1; i >= 0; i--) {
            closeQuietly(resources.get(i));
        }
    }
}
