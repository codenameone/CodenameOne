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

import java.util.LinkedList;

/// A named place background work runs: a pool of platform threads, or virtual
/// threads on the server's hosts.
///
/// Configured as `cn1.task.executor.<name>.threads`,
/// `cn1.task.executor.<name>.kind` (`platform` or `virtual`),
/// `cn1.task.executor.<name>.queue-capacity` (how many tasks may wait for a
/// pool thread before [TaskRejectedException]; unbounded by default) and
/// `cn1.task.executor.<name>.thread-name-prefix`,
/// and listed by [Tasks#executors]. The threads of a pool start on the
/// first task, so an executor the configuration names and nothing uses costs a
/// map entry.
///
/// A virtual executor hands each task to a virtual thread of its own; on a
/// runtime or a server that has none -- the Java SE arm, a TLS server, Windows --
/// it runs the task on its pool instead, which is why it has a size too.
public final class TaskExecutor {
    /// The executor whose task this thread is running, so shutdown() can tell
    /// that its caller IS one of the tasks it waits for: an @Async method that
    /// stops the server would otherwise wait out the whole timeout on itself.
    private static final ThreadLocal RUNNING = new ThreadLocal();

    /// Whether the calling thread is running a task of any executor.
    static boolean runningOnThisThread() {
        return RUNNING.get() != null;
    }

    private final String name;
    /// Not final: an AUTO executor is pinned to the kind a later caller names
    /// explicitly -- see [#pin]. Read and written under this executor's lock.
    private boolean virtual;
    private final int size;
    private final LinkedList queue = new LinkedList();
    private Thread[] workers;
    private int active;
    private long completed;
    private long failed;
    private boolean shutdown;
    /// Tasks dropped unstarted because the shutdown deadline passed.
    private long dropped;
    /// Whether shutdown ran out of time; nothing may start after that.
    private boolean timedOut;
    /// The server these executors belong to, which the task threads carry.
    private final Tasks.Registry registry;

    TaskExecutor(String name, boolean virtual, int size, Tasks.Registry registry) {
        this(name, virtual, false, size, registry);
    }

    /// With `auto`, each submission tries a virtual thread and falls back
    /// to the pool: decided when the task is submitted, not when the executor is
    /// made, because an executor first asked for during start-up -- an @Async
    /// call from a @PostConstruct -- exists before the server's hosts do, and
    /// deciding then would keep it on platform threads for good.
    TaskExecutor(String name, boolean virtual, boolean auto, int size,
                 Tasks.Registry registry) {
        this.name = name;
        this.virtual = virtual;
        this.auto = auto;
        this.size = size < 1 ? 1 : size;
        this.registry = registry;
    }

    private boolean auto;
    /// Pool tasks that may wait for a thread; set once, before any task.
    private int queueCapacity = Integer.MAX_VALUE;
    private String threadNamePrefix;
    private TaskDecorator decorator;

    /// The settings Tasks reads for this executor, applied before it is shared.
    synchronized void configure(int capacity, String prefix) {
        queueCapacity = capacity < 1 ? Integer.MAX_VALUE : capacity;
        threadNamePrefix = prefix;
    }

    /// Wraps every task submitted from now on; null removes the decorator.
    /// Tasks already submitted run as they were.
    /// @param decorator the decorator, or null
    public synchronized void setTaskDecorator(TaskDecorator decorator) {
        this.decorator = decorator;
    }

    /// Fixes an AUTO executor to one kind of thread, when another caller of the
    /// same name asks for that kind explicitly. Otherwise which kind a
    /// PLATFORM method got depended on call order: an AUTO call made first
    /// created the executor, and the PLATFORM method then ran on virtual threads
    /// -- blocking a host on the SQLite or file I/O it asked a platform thread for.
    /// Tasks already handed to a virtual thread finish there.
    synchronized void pin(boolean toVirtual) {
        if (auto) {
            auto = false;
            virtual = toVirtual;
        }
    }

    public String getName() {
        return name;
    }

    /// Whether this executor's tasks go to virtual threads: always for a virtual
    /// one, and for an AUTO one while its server has hosts to run them on.
    public synchronized boolean isVirtual() {
        return virtual || (auto && HttpServer.acceptsVirtualTasks());
    }

    public int getSize() {
        return size;
    }

    /// Tasks waiting for a thread.
    public synchronized int getQueueDepth() {
        return queue.size();
    }

    /// Waits until no task of this executor is running, or `deadline` passes.
    synchronized void awaitIdle(long deadline) {
        while (active > 0) {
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

    /// Tasks running now.
    public synchronized int getActiveCount() {
        return active;
    }

    public synchronized long getCompletedCount() {
        return completed;
    }

    /// Tasks that ended with an exception nobody received.
    public synchronized long getFailedCount() {
        return failed;
    }

    /// Runs `task` on this executor.
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: once the server has stopped it
    public void execute(Runnable task) {
        if (task == null) {
            return;
        }
        TaskDecorator wrap;
        synchronized (this) {
            wrap = decorator;
        }
        if (wrap != null) {
            // On the submitting thread, outside the lock: decorating is what
            // reads the submitter's context, and it is the application's code.
            Runnable decorated = wrap.decorate(task);
            if (decorated != null && decorated != task) { //NOPMD CompareObjectsWithEquals - same task back means undecorated
                // The original is kept beside it: shutdown fails an unfinished
                // @Async task's Future by finding the AsyncTask, which a
                // decorator's wrapper hides.
                task = new Decorated(decorated, task);
            }
        }
        boolean tryVirtual;
        synchronized (this) {
            tryVirtual = virtual || auto;
            // Refused and counted BEFORE the hand-off, exactly like a pool task:
            // a submission after shutdown must fail rather than run on a server
            // that is stopping, and a task already handed to a host must hold
            // shutdown()'s drain open from the moment it is accepted -- counting
            // it only once it starts let shutdown() return while it still sat in
            // a host's inbox.
            if (tryVirtual) {
                if (shutdown) {
                    throw new IllegalStateException("Executor " + name + " has been shut down");
                }
                active++;
            }
        }
        if (tryVirtual) {
            HttpServer host = registry == null ? HttpServer.activeServer()
                    : registry.virtualHost();
            if (HttpServer.submitVirtualTask(new Counted(this, task), host)) {
                return;
            }
            synchronized (this) {
                active--;
                // A shutdown() may be waiting on exactly this count; nothing else
                // would wake it, and it would sleep out its whole timeout.
                notifyAll();
            }
        }
        synchronized (this) {
            if (shutdown) {
                throw new IllegalStateException("Executor " + name + " has been shut down");
            }
            if (queue.size() >= queueCapacity) {
                throw new TaskRejectedException("Executor " + name + " has "
                        + queue.size() + " tasks waiting, its queue-capacity");
            }
            queue.addLast(task);
            if (workers == null) {
                startWorkers();
            }
            notifyAll();
        }
    }

    private void startWorkers() {
        workers = new Thread[size];
        for (int iter = 0 ; iter < size ; iter++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    work();
                }
            }, (threadNamePrefix != null ? threadNamePrefix : "cn1-task-" + name + "-") + iter);
            t.setDaemon(true);
            workers[iter] = t;
            t.start();
        }
    }

    private void work() {
        while (true) {
            Runnable task;
            synchronized (this) {
                while (queue.isEmpty() && !shutdown) {
                    try {
                        wait();
                    } catch (InterruptedException err) {
                        return;
                    }
                }
                if (queue.isEmpty()) {
                    notifyAll();
                    return;
                }
                task = (Runnable) queue.removeFirst();
                active++;
            }
            runCounted(task);
        }
    }

    void runCounted(Runnable task) {
        boolean ok = false;
        // The task works for this executor's server: an @Async call it makes, or
        // an executor it asks for, is that server's too.
        Object previous = Tasks.enter(registry);
        Object outer = RUNNING.get();
        RUNNING.set(this);
        try {
            task.run();
            ok = true;
        } catch (Throwable err) {
            System.err.println("Task " + task + " on executor " + name + " failed: " + err);
        } finally {
            RUNNING.set(outer);
            Tasks.leave(previous);
            synchronized (this) {
                active--;
                completed++;
                if (!ok) {
                    failed++;
                }
                if (shutdown && queue.isEmpty()) {
                    // Not only at zero: a shutdown called from one of this
                    // executor's own tasks waits for the others to reach one.
                    notifyAll();
                }
            }
        }
    }

    synchronized void recordFailure() {
        failed++;
    }

    /// Whether [#shutdown(long)] has been called; it then refuses tasks.
    public synchronized boolean isShutdown() {
        return shutdown;
    }

    /// Stops taking tasks and waits up to `waitMillis` for the queued and
    /// running ones to finish.
    ///
    /// Called from one of this executor's own tasks -- one that stops the
    /// server -- that task is not waited for: it cannot finish until this
    /// returns. The HTTP drain leaves out the request that stopped it the same way.
    public void shutdown(long waitMillis) {
        // abandoned() runs here, off this executor's monitor: under it, one that
        // takes a lock a task holds while calling execute() would deadlock.
        java.util.ArrayList told = new java.util.ArrayList();
        shutdownLocked(waitMillis, told);
        for (int i = 0; i < told.size(); i++) {
            Tasks.Abandonable a = (Tasks.Abandonable) told.get(i);
            try {
                a.abandoned();
            } catch (Throwable err) {
                System.err.println("Task " + a + " failed while being abandoned: " + err);
            }
        }
    }

    private synchronized void shutdownLocked(long waitMillis, java.util.List told) {
        shutdown = true;
        notifyAll();
        boolean fromOwnTask = RUNNING.get() == this; //NOPMD CompareObjectsWithEquals - the executor itself, by identity
        int self = fromOwnTask ? 1 : 0;
        long deadline = AsyncTask.deadline(System.currentTimeMillis(), Math.max(0, waitMillis));
        while ((active > self || !queue.isEmpty()) && waitMillis > 0) {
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
        if (queue.isEmpty() && active <= self) {
            return;
        }
        // Out of time. The server destroys its beans and closes its database
        // next, so a task still WAITING must never start: it would run against
        // both. Those are dropped and counted. A task already running cannot be
        // stopped from outside -- Java has no safe way to -- so its thread is
        // interrupted, which ends any wait, sleep or interruptible I/O it is in,
        // and it is reported by name so the overrun is visible.
        timedOut = true;
        int waiting = queue.size();
        dropped += waiting;
        // A dropped @Async call still has a Future someone may be waiting on;
        // it fails rather than never finishing.
        for (Object queued : queue) {
            AsyncTask async = asyncOf(queued);
            if (async != null) {
                async.abandon("dropped when the server stopped before it "
                        + "could start");
            }
            Object inner = queued instanceof Counted ? ((Counted) queued).task : queued;
            if (inner instanceof Tasks.Abandonable) {
                told.add(inner);
            }
        }
        queue.clear();
        if (workers != null) {
            Thread caller = Thread.currentThread();
            for (Thread element : workers) {
                if (element != caller) { //NOPMD CompareObjectsWithEquals - threads by identity
                    element.interrupt();
                }
            }
        }
        System.err.println("Executor " + name + " did not finish within the shutdown "
                + "timeout: " + waiting + " queued task(s) dropped, " + (active - self)
                + " still running");
    }

    /// Tasks the shutdown deadline dropped before they could start.
    public synchronized long getDroppedCount() {
        return dropped;
    }

    /// Runs a task a host accepted for a virtual thread and then could not give
    /// one -- no stack, or the server stopping -- on this executor's own platform
    /// workers instead. It was accepted before any shutdown and is already counted
    /// active, so it is queued even now, and shutdown() waits for it.
    static void fallBack(Runnable task) {
        if (task instanceof Counted) {
            Counted c = (Counted) task;
            c.owner.requeue(c.task);
            return;
        }
        Tasks.platform(task);
    }

    /// A task whose virtual thread was freed at shutdown before it finished. Its
    /// own finally never runs, so what it would have done happens here: the
    /// executor stops counting it active -- or shutdown() waits for it until the
    /// deadline -- and its Future, if it has one, fails instead of never ending.
    static void abandoned(Runnable task) {
        Runnable inner = task;
        if (task instanceof Counted) {
            Counted c = (Counted) task;
            inner = c.task;
            synchronized (c.owner) {
                c.owner.active--;
                c.owner.completed++;
                c.owner.failed++;
                c.owner.notifyAll();
            }
        }
        AsyncTask async = asyncOf(inner);
        if (async != null) {
            async.abandon("abandoned when the server stopped before it finished");
        }
        if (inner instanceof Tasks.Abandonable) {
            try {
                ((Tasks.Abandonable) inner).abandoned();
            } catch (Throwable err) {
                System.err.println("Task " + inner + " failed while being abandoned: " + err);
            }
        }
    }

    /// The `@Async` call behind a queued task, seen through a decorator's
    /// wrapper; null for any other task.
    private static AsyncTask asyncOf(Object task) {
        Object inner = task instanceof Decorated ? ((Decorated) task).original : task;
        return inner instanceof AsyncTask ? (AsyncTask) inner : null;
    }

    /// A task as the decorator returned it, with the task it was given.
    private static final class Decorated implements Runnable {
        private final Runnable decorated;
        final Runnable original;

        Decorated(Runnable decorated, Runnable original) {
            this.decorated = decorated;
            this.original = original;
        }

        @Override
        public void run() {
            decorated.run();
        }
    }

    private synchronized void requeue(Runnable task) {
        active--;
        if (timedOut) {
            dropped++;
            AsyncTask async = asyncOf(task);
            if (async != null) {
                async.abandon("dropped when the server stopped before it could "
                        + "start");
            }
            notifyAll();
            return;
        }
        queue.addLast(task);
        if (workers == null) {
            startWorkers();
        } else if (shutdown) {
            // The pool's threads may already have drained and ended; one more
            // runs this and ends in turn, and shutdown() is still waiting on it.
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    work();
                }
            }, "cn1-task-" + name + "-late");
            t.setDaemon(true);
            t.start();
        }
        notifyAll();
    }

    @Override
    public synchronized String toString() {
        return name + (virtual ? " (virtual)" : " (" + size + " threads)");
    }

    /// A task on a virtual thread, counted like one on the pool. execute() has
    /// already counted it active; runCounted's finally is the matching decrement.
    private static final class Counted implements Runnable {
        private final TaskExecutor owner;
        private final Runnable task;

        Counted(TaskExecutor owner, Runnable task) {
            this.owner = owner;
            this.task = task;
        }

        @Override
        public void run() {
            owner.runCounted(task);
        }
    }
}
