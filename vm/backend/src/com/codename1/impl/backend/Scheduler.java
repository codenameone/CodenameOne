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
package com.codename1.impl.backend;

import com.codename1.backend.Crypto;

import com.codename1.backend.Backend;
import com.codename1.backend.DataSource;
import com.codename1.backend.Span;
import com.codename1.backend.TaskExecutor;
import com.codename1.backend.Tracer;
import com.codename1.backend.Tracing;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.codename1.db.sql.Dialect;

/// Runs the `@Scheduled` methods of a server.
///
/// The build registers each job from the entry point it generates -- the cron
/// masks already computed, the executor and thread kind already chosen -- and
/// starts this once the server is accepting. One platform thread keeps the
/// timetable; the jobs themselves run on their executors, so a slow job delays
/// nothing but its own next run.
///
/// A run never overlaps the previous run of the same job. A fire that finds
/// the previous run still going is skipped, and the job is next due at its
/// following time, which is what keeps a job that has fallen behind from
/// stacking up copies of itself.
///
/// With a `lock`, a run first claims a row in `cn1_scheduler_lock`
/// and is skipped when another instance holds it, so a job runs on one replica
/// at a time. The claim expires after `lockAtMostFor` milliseconds, so a
/// replica that dies mid-run does not keep it.
///
/// A server with no database takes the lock in its key/value store instead,
/// when `cn1.kv.url` names a shared one: one `SET NX PX` whose expiry is the
/// same `lockAtMostFor`, released by a compare-and-delete of this run's lease.
/// A server with both keeps the database, so replicas of one deployment never
/// disagree about where its locks are.
public final class Scheduler {
    public static final int CRON = 0;
    public static final int FIXED_RATE = 1;
    public static final int FIXED_DELAY = 2;

    private static final String LOCK_TABLE = "cn1_scheduler_lock";
    private static final long DEFAULT_LOCK_MILLIS = 10 * 60 * 1000L;
    /// The key prefix of a lock claimed in the key/value store.
    private static final String LOCK_PREFIX = "cn1:lock:";

    /// One registered job and what has happened to it.
    public static final class Job {
        final String name;
        final int kind;
        final CronSchedule cron;
        final long period;
        final long initialDelay;
        final String executorName;
        final int threadKind;
        final String lock;
        final long lockAtMostFor;
        final Runnable body;
        TaskExecutor executor;
        long next = Long.MAX_VALUE;
        boolean running;
        long runs;
        long failures;
        long skipped;
        long lastStart;
        long lastDurationMillis = -1;
        String lastError;

        Job(String name, int kind, CronSchedule cron, long period, long initialDelay,
                String executorName, int threadKind, String lock, long lockAtMostFor,
                Runnable body) {
            this.name = name;
            this.kind = kind;
            this.cron = cron;
            this.period = period;
            this.initialDelay = initialDelay;
            // Named by kind when unnamed, for the reason Tasks.executor gives.
            this.executorName = executorName == null || executorName.length() == 0
                    ? (threadKind == BackendAccess.VIRTUAL ? BackendAccess.SCHEDULING_EXECUTOR + "-virtual"
                            : BackendAccess.SCHEDULING_EXECUTOR) : executorName;
            this.threadKind = threadKind;
            this.lock = lock == null || lock.length() == 0 ? null : lock;
            this.lockAtMostFor = lockAtMostFor > 0 ? lockAtMostFor : DEFAULT_LOCK_MILLIS;
            this.body = body;
        }

        public String getName() {
            return name;
        }

        /// What the schedule is, for a listing.
        public String describeSchedule() {
            if (kind == CRON) {
                return "cron " + cron;
            }
            return (kind == FIXED_RATE ? "every " : "delay ") + period + "ms";
        }
    }

    private final List jobs = new ArrayList();
    private final DataSource locks;
    private final String instance;
    /// Numbers each claim this scheduler makes, so the row records WHICH run holds
    /// it and not just which instance: two jobs sharing a lock name run in one
    /// process, and a run that outlived its lease must not release the claim
    /// the next run took after it expired.
    private long claims;
    private boolean started;
    /// cn1.scheduler.enabled=false: no job ever comes due, however it ran.
    private boolean held;
    private boolean stopped;
    /// Whether this scheduler's server records metrics. Per scheduler: the job
    /// histogram is the process's, and a second server that turned metrics off
    /// must not add its jobs to the first one's.
    private boolean measured;

    /// The tracer this scheduler's runs report to: its server's, so with two
    /// traced servers in one process a job is exported under its own server's
    /// name rather than the one installed last. Null for the installed one.
    private Tracer tracer;

    /// Set by the server once it knows whether it records metrics.
    public void setMeasured(boolean measured) {
        this.measured = measured;
    }

    /// Takes the measuring and tracing of the server that runs this scheduler.
    /// Called by the generated application before it starts the scheduler.
    public synchronized void bind(Backend backend) {
        this.measured = BackendAccess.get().isMeasured(backend);
        // Tracing off is the untraced marker, not null: null would hand the runs
        // to whichever tracer another server in the process installed.
        Tracer own = backend.getTracer();
        this.tracer = own != null ? own : BackendAccess.get().untraced();
        this.config = backend.getConfig();
    }

    /// The server's configuration, for the key/value store locks fall back to.
    private com.codename1.backend.Config config;

    /// The configuration alone, for a scheduler started without a server.
    synchronized void configure(com.codename1.backend.Config config) {
        this.config = config;
    }

    /// Whether `cn1.scheduler.enabled` lets the timetable run; true when unset.
    private boolean enabled() {
        if (config == null) {
            return true;
        }
        try {
            return config.getBoolean("cn1.scheduler.enabled", true);
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }
    /// The store locks are claimed in when there is no database; opened on the
    /// first claim and closed when the scheduler stops.
    private com.codename1.backend.kv.KeyValueStore kvLocks;

    /// Whether locks can be claimed in a shared key/value store.
    private boolean hasSharedStore() {
        try {
            return config != null && com.codename1.backend.kv.KeyValueStores.isConfigured(config);
        } catch (IOException err) {
            return false;
        }
    }

    private synchronized com.codename1.backend.kv.KeyValueStore kvLocks() throws IOException {
        if (kvLocks == null) {
            kvLocks = com.codename1.backend.kv.KeyValueStores.open(config);
        }
        return kvLocks;
    }
    private boolean lockTableReady;

    /// #### Parameters
    ///
    /// - `locks`: @param locks the pool locked jobs claim their row in, or null when this
    /// server has no database; locks are then claimed in the shared key/value store
    ///   `cn1.kv.url` names, and the build refuses a lock with neither
    public Scheduler(DataSource locks) {
        this.locks = locks;
        String id;
        try {
            id = hex(Crypto.randomBytes(6));
        } catch (IOException err) {
            id = Long.toString(System.currentTimeMillis(), 16);
        }
        this.instance = id;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte element : bytes) {
            sb.append("0123456789abcdef".charAt((element >> 4) & 15));
            sb.append("0123456789abcdef".charAt(element & 15));
        }
        return sb.toString();
    }

    /// Registers a cron job. Generated code calls this before [#start].
    public synchronized void cron(String name, CronSchedule schedule, String executor,
                                  int threadKind, String lock, long lockAtMostFor,
                                  Runnable body) {
        add(new Job(name, CRON, schedule, 0, 0, executor, threadKind, lock, lockAtMostFor,
                body));
    }

    /// Registers a job that starts every `period` milliseconds.
    public synchronized void fixedRate(String name, long initialDelay, long period,
                                       String executor, int threadKind, String lock,
                                       long lockAtMostFor, Runnable body) {
        checkPeriod(name, period);
        add(new Job(name, FIXED_RATE, null, period, initialDelay, executor, threadKind, lock,
                lockAtMostFor, body));
    }

    /// Registers a job that starts `period` milliseconds after the last run ended.
    public synchronized void fixedDelay(String name, long initialDelay, long period,
                                        String executor, int threadKind, String lock,
                                        long lockAtMostFor, Runnable body) {
        checkPeriod(name, period);
        add(new Job(name, FIXED_DELAY, null, period, initialDelay, executor, threadKind, lock,
                lockAtMostFor, body));
    }

    private static void checkPeriod(String name, long period) {
        if (period <= 0) {
            // Only a value read from configuration can be wrong here: the build
            // checks the literal ones.
            throw new IllegalArgumentException("Scheduled job " + name + " has period "
                    + period + "ms; it must be positive");
        }
    }

    private void add(Job job) {
        if (started) {
            throw new IllegalStateException("Jobs are registered before the scheduler starts");
        }
        if (job.lock != null && locks == null && !hasSharedStore()) {
            throw new IllegalStateException("Scheduled job " + job.name + " takes lock \""
                    + job.lock + "\", which needs a database or a shared key/value store "
                    + "(cn1.kv.url), and this server has neither");
        }
        for (Object element : jobs) {
            if (((Job) element).name.equals(job.name)) {
                // A job is triggered, listed and measured by name: a second one
                // with it could not be triggered, and the two could overlap while
                // reported as one.
                throw new IllegalArgumentException("A scheduled job named \"" + job.name
                        + "\" is already registered");
            }
        }
        jobs.add(job);
    }

    /// Starts the timetable.
    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        boolean enabled = enabled();
        held = !enabled;
        long now = System.currentTimeMillis();
        for (Object element : jobs) {
            Job job = (Job) element;
            job.executor = BackendAccess.get().executor(job.executorName, job.threadKind);
            if (!enabled) {
                job.next = Long.MAX_VALUE;
            } else if (job.kind == CRON) {
                job.next = job.cron.next(now);
                if (job.next < 0) {
                    job.next = Long.MAX_VALUE;
                    System.err.println("Scheduled job " + job.name + " never fires: "
                            + job.cron);
                }
            } else {
                job.next = AsyncTask.deadline(now, Math.max(0, job.initialDelay));
            }
        }
        if (!enabled) {
            // cn1.scheduler.enabled=false: a server pointed at a copy of
            // production data for a read-only preview must not run its crons
            // against it (issue 6353). Spring's equivalent is a conditional on
            // every scheduled bean; one switch is what that was used for. The
            // jobs stay registered with their executors and never come due, so
            // the management endpoints still list them and a deliberate manual
            // trigger still runs one.
            if (!jobs.isEmpty()) {
                System.err.println("cn1.scheduler.enabled=false: " + jobs.size()
                        + " scheduled job(s) will not run");
            }
            return;
        }
        if (jobs.isEmpty()) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "cn1-scheduler");
        thread.setDaemon(true);
        thread.start();
    }

    /// Stops starting runs and waits up to `waitMillis` for the ones in
    /// progress.
    public void stop(long waitMillis) {
        synchronized (this) {
            stopped = true;
            notifyAll();
        }
        long deadline = AsyncTask.deadline(System.currentTimeMillis(), Math.max(0, waitMillis));
        com.codename1.backend.kv.KeyValueStore store; // NOPMD CloseResource - closed below, outside the lock
        synchronized (this) {
            while (anyRunning()) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    break;
                }
                try {
                    wait(left);
                } catch (InterruptedException err) {
                    break;
                }
            }
            store = kvLocks;
            kvLocks = null;
        }
        if (store != null) {
            try {
                store.close();
            } catch (IOException err) {
                System.err.println("Could not close the scheduler's lock store: " + err);
            }
        }
    }

    private boolean anyRunning() {
        for (Object element : jobs) {
            if (((Job) element).running) {
                return true;
            }
        }
        return false;
    }

    private void loop() {
        synchronized (this) {
            while (!stopped) {
                long now = System.currentTimeMillis();
                Job due = null;
                long soonest = Long.MAX_VALUE;
                for (Object element : jobs) {
                    Job job = (Job) element;
                    if (job.next < soonest) {
                        soonest = job.next;
                        due = job;
                    }
                }
                if (due == null || soonest > now) {
                    try {
                        if (due == null) {
                            wait();
                        } else {
                            wait(Math.min(soonest - now, 60000L));
                        }
                    } catch (InterruptedException err) {
                        return;
                    }
                    continue;
                }
                fire(due, now);
            }
        }
    }

    /// Called holding the monitor.
    private void fire(final Job job, long now) {
        if (job.running) {
            job.skipped++;
            job.next = following(job, now);
            return;
        }
        TaskExecutor executor = job.executor;
        if (executor == null) {
            // Not started: start() gives every job its executor before any fires.
            return;
        }
        job.running = true;
        job.next = job.kind == FIXED_DELAY ? Long.MAX_VALUE : following(job, now);
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    runJob(job);
                }
            });
        } catch (RuntimeException err) {
            job.running = false;
            job.failures++;
            job.lastError = String.valueOf(err);
            if (job.kind == FIXED_DELAY) {
                job.next = AsyncTask.deadline(now, job.period);
            }
        }
    }

    private long following(Job job, long now) {
        if (held) {
            // A manual run of a held-back job must not put it back on its timetable.
            return Long.MAX_VALUE;
        }
        if (job.kind == CRON) {
            long next = job.cron.next(now);
            return next < 0 ? Long.MAX_VALUE : next;
        }
        if (job.kind == FIXED_RATE) {
            long next = job.next;
            if (next == Long.MAX_VALUE) {
                next = now;
            }
            // Catch up without a burst: the next START after now on the rate's
            // own grid -- in one step, never one period at a time, which after a
            // suspended VM or a clock jumped forward is millions of iterations
            // under the monitor every other job and management call waits on.
            if (next <= now) {
                long missed = (now - next) / job.period + 1;
                // One period due: it may be longer than the clock has room for.
                // More than one: each is shorter than the gap, so no overflow.
                next = missed == 1 ? AsyncTask.deadline(next, job.period)
                        : next + missed * job.period;
            }
            return next;
        }
        // Saturated: every time here is the epoch clock plus a period the
        // application chose, and fixedDelay = Long.MAX_VALUE -- "once, then
        // never" -- wrapped to a moment in the past and ran the job back to back.
        return AsyncTask.deadline(now, job.period);
    }

    /// A job's body as a traced unit of work.
    private static final class RunBody implements Tracing.Work {
        private final Runnable body;

        RunBody(Runnable body) {
            this.body = body;
        }

        @Override
        public Object run(Span span) throws Exception {
            body.run();
            return null;
        }
    }

    private void runJob(final Job job) {
        long start = System.currentTimeMillis();
        String error = null;
        boolean ran = false;
        String lease = null;
        Tracer runTracer;
        synchronized (this) {
            runTracer = tracer;
        }
        try {
            if (job.lock != null) {
                lease = claim(job);
            }
            if (job.lock == null || lease != null) {
                ran = true;
                BackendAccess.get().inBackground("scheduled " + job.name, null, runTracer,
                        new RunBody(job.body));
            }
        } catch (Throwable err) {
            error = String.valueOf(err);
            System.err.println("Scheduled job " + job.name + " failed: " + err);
        } finally {
            if (lease != null) {
                release(job, lease);
            }
            long end = System.currentTimeMillis();
            if (ran && measured) {
                com.codename1.impl.backend.MetricsAccess.get().jobRan(job.name, end - start,
                        error != null);
            }
            synchronized (this) {
                job.running = false;
                if (ran) {
                    job.runs++;
                    job.lastStart = start;
                    job.lastDurationMillis = end - start;
                } else if (error == null) {
                    job.skipped++;
                }
                if (error != null) {
                    job.failures++;
                    job.lastError = error;
                }
                if (job.kind == FIXED_DELAY && !stopped) {
                    job.next = AsyncTask.deadline(end, job.period);
                }
                notifyAll();
            }
        }
    }

    /// Claims the job's lock row; the lease that now holds it, or null when another
    /// run does.
    String claim(Job job) throws IOException {
        String lease;
        synchronized (this) {
            claims++;
            lease = instance + "#" + claims;
        }
        if (locks == null) {
            // The store's own clock expires the key, so no replica's clock is
            // trusted for the lease, as the database's clock is below.
            return kvLocks().setIfAbsent(LOCK_PREFIX + job.lock, WireBuffer.utf8(lease),
                    job.lockAtMostFor) ? lease : null;
        }
        prepareLockTable();
        // The DATABASE's clock, which every replica shares: with each replica's
        // own, one running ahead by more than the remaining lease would take a
        // lock another still legitimately holds, and run the job beside it.
        long now = databaseNow();
        long until = AsyncTask.deadline(now, job.lockAtMostFor);
        int updated = locks.execute("UPDATE " + LOCK_TABLE + " SET lock_until = ?, locked_at = ?, "
                + "locked_by = ? WHERE name = ? AND lock_until <= ?",
                new Object[] {Long.valueOf(until), Long.valueOf(now), lease, job.lock, Long.valueOf(now)});
        if (updated > 0) {
            return liveOrNull(job, lease, until);
        }
        try {
            locks.execute("INSERT INTO " + LOCK_TABLE + " (name, lock_until, locked_at, "
                    + "locked_by) VALUES (?, ?, ?, ?)",
                    new Object[] {job.lock, Long.valueOf(until), Long.valueOf(now), lease});
            return liveOrNull(job, lease, until);
        } catch (IOException failed) {
            // Only a row that exists means another instance holds the claim.
            // Anything else -- a dropped connection, a missing permission -- is
            // rethrown so runJob records it as a failure; read as "held", it
            // would be counted as a skip and the job would silently never run.
            Map row;
            try {
                row = locks.queryOne("SELECT locked_by FROM " + LOCK_TABLE + " WHERE name = ?",
                        new Object[] {job.lock});
            } catch (IOException err) {
                throw failed;
            }
            if (row != null) {
                return null;
            }
            throw failed;
        }
    }

    /// The lease, if it is still live by the database's clock now that the claim
    /// is written; null when it is not.
    ///
    /// `until` was computed from a clock read BEFORE the write, and the write can
    /// wait -- for a pool connection, for a row lock -- for as long as the lease
    /// itself. A claim that lands already expired is one another replica may take
    /// the moment it lands, so running on it would run the job twice. Read after
    /// the write, a live lease cannot have been taken meanwhile: its row said
    /// "held" for that whole interval.
    private String liveOrNull(Job job, String lease, long until) throws IOException {
        if (databaseNow() < until) {
            return lease;
        }
        System.err.println("Scheduled job " + job.name + " skipped: its lock " + job.lock
                + " was claimed after its lease had already run out");
        return null;
    }

    /// Gives up `lease`'s claim -- and only that one: after an expiry the row
    /// may belong to a later run, of this job or another sharing its lock name.
    void release(Job job, String lease) {
        if (locks == null) {
            try {
                kvLocks().compareAndSet(LOCK_PREFIX + job.lock, WireBuffer.utf8(lease), null, 0);
            } catch (IOException err) {
                System.err.println("Could not release scheduler lock " + job.lock + ": " + err);
            }
            return;
        }
        try {
            locks.execute("UPDATE " + LOCK_TABLE + " SET lock_until = ? WHERE name = ? AND "
                    + "locked_by = ?", new Object[] {Long.valueOf(databaseNow()),
                        job.lock, lease});
        } catch (IOException err) {
            // The claim expires by itself; the only cost is that the next run on
            // another instance waits for it.
            System.err.println("Could not release scheduler lock " + job.lock + ": " + err);
        }
    }

    /// Milliseconds since the epoch by the database server's clock.
    long databaseNow() throws IOException {
        String name = locks.dialect().getName();
        String sql;
        if ("postgresql".equals(name)) {
            sql = "SELECT CAST(EXTRACT(EPOCH FROM clock_timestamp()) * 1000 AS BIGINT) AS db_now";
        } else if ("mysql".equals(name)) {
            sql = "SELECT CAST(ROUND(UNIX_TIMESTAMP(NOW(3)) * 1000) AS SIGNED) AS db_now";
        } else if ("sqlserver".equals(name)) {
            sql = "SELECT DATEDIFF_BIG(MILLISECOND, '1970-01-01', SYSUTCDATETIME()) AS db_now";
        } else if ("oracle".equals(name)) {
            // Subtracting two timestamps gives an INTERVAL DAY(9) TO SECOND.
            sql = "SELECT CAST(ROUND((EXTRACT(DAY FROM d) * 86400 + EXTRACT(HOUR FROM d) * 3600"
                    + " + EXTRACT(MINUTE FROM d) * 60 + EXTRACT(SECOND FROM d)) * 1000) AS NUMBER(19)) AS db_now"
                    + " FROM (SELECT SYS_EXTRACT_UTC(SYSTIMESTAMP) - TIMESTAMP '1970-01-01 00:00:00' AS d FROM DUAL)";
        } else {
            // SQLite runs in this process: its clock is this host's anyway.
            return System.currentTimeMillis();
        }
        Map row = locks.queryOne(sql, null);
        Object value = row == null ? null : row.get("db_now");
        if (!(value instanceof Number)) {
            throw new IOException("The database did not report its time: " + value);
        }
        return ((Number) value).longValue();
    }

    private synchronized void prepareLockTable() throws IOException {
        if (lockTableReady) {
            return;
        }
        Dialect d = locks.dialect();
        locks.execute("CREATE TABLE IF NOT EXISTS " + LOCK_TABLE + " (name "
                + d.assignedKeyColumn(Dialect.TEXT) + ", lock_until "
                + d.columnType(Dialect.BIGINT) + " NOT NULL, locked_at "
                + d.columnType(Dialect.BIGINT) + " NOT NULL, locked_by "
                + d.columnType(Dialect.TEXT) + ")", null);
        lockTableReady = true;
    }

    /// Runs a job now, on its executor, whatever its schedule says. Answers
    /// false when no job has that name or its previous run is still going.
    public synchronized boolean trigger(String name) {
        for (Object element : jobs) {
            final Job job = (Job) element;
            if (job.name.equals(name)) {
                // Refused once stopped: stop() promises no run starts after it,
                // and a management or MCP request still in flight during the
                // drain must not start one.
                if (stopped || job.running || job.executor == null) {
                    return false;
                }
                job.running = true;
                try {
                    job.executor.execute(new Runnable() {
                        @Override
                        public void run() {
                            runJob(job);
                        }
                    });
                } catch (RuntimeException err) {
                    // The executor is shutting down. Left set, running would
                    // report the job busy forever and refuse every later trigger.
                    job.running = false;
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    /// Every job and what has happened to it, for the management endpoint and MCP.
    public synchronized List describe() {
        List out = new ArrayList();
        for (Object element : jobs) {
            Job job = (Job) element;
            Map m = new LinkedHashMap();
            m.put("name", job.name);
            m.put("schedule", job.describeSchedule());
            m.put("executor", job.executorName);
            if (job.lock != null) {
                m.put("lock", job.lock);
            }
            m.put("running", Boolean.valueOf(job.running));
            m.put("runs", Long.valueOf(job.runs));
            m.put("failures", Long.valueOf(job.failures));
            m.put("skipped", Long.valueOf(job.skipped));
            if (job.next != Long.MAX_VALUE) {
                m.put("nextRunEpochMillis", Long.valueOf(job.next));
            }
            if (job.lastStart != 0) {
                m.put("lastRunEpochMillis", Long.valueOf(job.lastStart));
                m.put("lastDurationMillis", Long.valueOf(job.lastDurationMillis));
            }
            if (job.lastError != null) {
                m.put("lastError", job.lastError);
            }
            out.add(m);
        }
        return out;
    }

    /// The registered jobs.
    public synchronized List getJobs() {
        return new ArrayList(jobs);
    }
}
