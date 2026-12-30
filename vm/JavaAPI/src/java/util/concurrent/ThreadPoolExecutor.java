/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package java.util.concurrent;

import com.codename1.impl.JdkHost;

import java.util.ArrayList;
import java.util.List;

/// A thread pool whose size, queue and answer to overload the caller chooses.
///
/// A task starts a new worker while there are fewer than the core size, then
/// goes to the queue, then starts a worker up to the maximum size, and is then
/// handed to the [RejectedExecutionHandler]. A bounded queue is therefore what
/// makes the pool grow past its core size, and what makes it reject.
///
/// Two things differ from the JDK, as they do for the pools of [Executors]. A
/// core worker that has been idle for a minute ends and is replaced when a task
/// needs it, since an idle thread is not free here. And a worker outlives a task
/// that throws: the exception is logged, and [#afterExecute] is given it.
public class ThreadPoolExecutor extends AbstractExecutorService {
    /// Guards every field below. A task is offered to the queue under it, so a
    /// worker that finds the queue empty under it can end without losing one.
    private final Object lock = new Object();
    private final BlockingQueue<Runnable> queue;
    private final List<Worker> workers = new ArrayList<Worker>();
    private ThreadFactory factory;
    private RejectedExecutionHandler handler;
    private int corePoolSize;
    private int maximumPoolSize;
    private long keepAliveNanos;
    private boolean coreTimeOut;
    private int largestPoolSize;
    private long completed;
    private boolean shutdown;
    /// Set by shutdownNow: workers stop without draining the queue.
    private boolean stop;
    private boolean ended;
    private boolean ending;

    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime,
                              TimeUnit unit, BlockingQueue<Runnable> workQueue) {
        this(corePoolSize, maximumPoolSize, keepAliveTime, unit, workQueue,
                Executors.defaultThreadFactory(), new AbortPolicy());
    }

    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime,
                              TimeUnit unit, BlockingQueue<Runnable> workQueue,
                              ThreadFactory threadFactory) {
        this(corePoolSize, maximumPoolSize, keepAliveTime, unit, workQueue, threadFactory,
                new AbortPolicy());
    }

    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime,
                              TimeUnit unit, BlockingQueue<Runnable> workQueue,
                              RejectedExecutionHandler handler) {
        this(corePoolSize, maximumPoolSize, keepAliveTime, unit, workQueue,
                Executors.defaultThreadFactory(), handler);
    }

    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime,
                              TimeUnit unit, BlockingQueue<Runnable> workQueue,
                              ThreadFactory threadFactory, RejectedExecutionHandler handler) {
        if (corePoolSize < 0 || maximumPoolSize <= 0 || maximumPoolSize < corePoolSize
                || keepAliveTime < 0) {
            throw new IllegalArgumentException();
        }
        if (workQueue == null || threadFactory == null || handler == null) {
            throw new NullPointerException();
        }
        this.corePoolSize = corePoolSize;
        this.maximumPoolSize = maximumPoolSize;
        this.keepAliveNanos = unit.toNanos(keepAliveTime);
        this.queue = workQueue;
        this.factory = threadFactory;
        this.handler = handler;
    }

    public void execute(Runnable command) {
        if (command == null) {
            throw new NullPointerException();
        }
        RejectedExecutionHandler reject;
        synchronized (lock) {
            if (!shutdown) {
                if (workers.size() < corePoolSize && addWorker(command)) {
                    return;
                }
                if (queue.offer(command)) {
                    if (workers.isEmpty()) {
                        addWorker(null);
                    }
                    return;
                }
                if (workers.size() < maximumPoolSize && addWorker(command)) {
                    return;
                }
            }
            reject = handler;
        }
        // Outside the lock: CallerRunsPolicy runs the task right here.
        reject.rejectedExecution(command, this);
    }

    /// Starts a worker that runs `first` before it looks at the queue; false when
    /// the factory made no thread. Called holding the lock.
    private boolean addWorker(Runnable first) {
        Worker worker = new Worker(first);
        Thread thread = factory.newThread(worker);
        if (thread == null) {
            return false;
        }
        worker.thread = thread;
        workers.add(worker);
        boolean started = false;
        try {
            thread.start();
            started = true;
        } finally {
            if (!started) {
                workers.remove(worker);
            }
        }
        largestPoolSize = Math.max(largestPoolSize, workers.size());
        return true;
    }

    /// Ends the life of the pool once it is shut down and has nothing left.
    /// Called holding the lock.
    private void endIfDone() {
        if (shutdown && !ending && workers.isEmpty() && (stop || queue.isEmpty())) {
            // First, since the hook may call shutdown() itself.
            ending = true;
            try {
                terminated();
            } finally {
                ended = true;
                lock.notifyAll();
            }
        }
    }

    public void shutdown() {
        synchronized (lock) {
            shutdown = true;
            interruptWorkers(false);
            endIfDone();
        }
    }

    public List<Runnable> shutdownNow() {
        List<Runnable> pending = new ArrayList<Runnable>();
        synchronized (lock) {
            shutdown = true;
            stop = true;
            queue.drainTo(pending);
            interruptWorkers(true);
            endIfDone();
        }
        return pending;
    }

    /// An idle worker waits inside the queue, which only an interrupt ends.
    private void interruptWorkers(boolean busyToo) {
        for (int i = 0; i < workers.size(); i++) {
            Worker worker = workers.get(i);
            if (busyToo || !worker.busy) {
                worker.thread.interrupt();
            }
        }
    }

    public boolean isShutdown() {
        synchronized (lock) {
            return shutdown;
        }
    }

    public boolean isTerminating() {
        synchronized (lock) {
            return shutdown && !ended;
        }
    }

    public boolean isTerminated() {
        synchronized (lock) {
            return ended;
        }
    }

    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = BlockingWait.deadline(BlockingWait.millis(timeout, unit));
        if (!isTerminated()) {
            new Termination(this, deadline).await();
        }
        return isTerminated();
    }

    /// The next task for a worker, or null when it is to end; it is taken off
    /// the list here, under the lock.
    private Runnable next(Worker worker) {
        boolean timedOut = false;
        boolean waitedAsCore = false;
        while (true) {
            long wait;
            synchronized (lock) {
                worker.busy = false;
                boolean surplus = workers.size() > corePoolSize || coreTimeOut;
                // One that waited as a surplus worker stays when others left
                // first and it is a core worker by now.
                boolean idle = timedOut && (surplus || waitedAsCore);
                if (stop || shutdown && queue.isEmpty() || workers.size() > maximumPoolSize
                        || idle && queue.isEmpty()) {
                    workers.remove(worker);
                    endIfDone();
                    return null;
                }
                waitedAsCore = !surplus;
                wait = surplus ? keepAliveNanos
                        : Executors.idleWorkerKeepAliveMillis() * 1000000L;
            }
            Runnable task = null;
            try {
                task = queue.poll(wait, TimeUnit.NANOSECONDS);
                timedOut = task == null;
            } catch (InterruptedException e) {
                // A shutdown, or a changed size; the loop reads which.
                timedOut = false;
            }
            if (task != null) {
                return task;
            }
        }
    }

    private void run(Worker worker, Runnable task) {
        synchronized (lock) {
            // An interrupt meant for an idle worker must not reach the task,
            // unless the pool is stopping. Cleared under the lock: after it the
            // worker is busy, and only shutdownNow interrupts it.
            Thread.interrupted();
            worker.busy = true;
            if (stop) {
                worker.thread.interrupt();
            }
        }
        Throwable thrown = null;
        try {
            beforeExecute(worker.thread, task);
            try {
                task.run();
            } catch (Throwable t) {
                thrown = t;
            }
            afterExecute(task, thrown);
        } catch (Throwable t) {
            thrown = t;
        }
        synchronized (lock) {
            completed++;
        }
        if (thrown != null) {
            try {
                JdkHost.get().log(JdkHost.LOG_ERROR,
                        "Exception in thread \"" + worker.thread.getName() + "\" " + thrown, thrown);
            } catch (Throwable unprintable) {
                // An exception whose toString() throws must not end the worker.
                thrown = null;
            }
        }
    }

    /// Called in the worker before each task.
    protected void beforeExecute(Thread t, Runnable r) {
    }

    /// Called in the worker after each task, with what it threw, or null. A task
    /// given to `submit` keeps its exception in its future instead.
    protected void afterExecute(Runnable r, Throwable t) {
    }

    /// Called once, when the pool has terminated.
    protected void terminated() {
    }

    /// Takes a task back out of the queue if no worker has started it.
    public boolean remove(Runnable task) {
        synchronized (lock) {
            boolean removed = queue.remove(task);
            endIfDone();
            return removed;
        }
    }

    public BlockingQueue<Runnable> getQueue() {
        return queue;
    }

    public int getPoolSize() {
        synchronized (lock) {
            return workers.size();
        }
    }

    public int getLargestPoolSize() {
        synchronized (lock) {
            return largestPoolSize;
        }
    }

    /// How many workers are running a task.
    public int getActiveCount() {
        synchronized (lock) {
            int active = 0;
            for (int i = 0; i < workers.size(); i++) {
                if (workers.get(i).busy) {
                    active++;
                }
            }
            return active;
        }
    }

    public long getCompletedTaskCount() {
        synchronized (lock) {
            return completed;
        }
    }

    public long getTaskCount() {
        synchronized (lock) {
            return completed + getActiveCount() + queue.size();
        }
    }

    public int getCorePoolSize() {
        synchronized (lock) {
            return corePoolSize;
        }
    }

    public void setCorePoolSize(int corePoolSize) {
        synchronized (lock) {
            if (corePoolSize < 0 || maximumPoolSize < corePoolSize) {
                throw new IllegalArgumentException();
            }
            int more = Math.min(corePoolSize - Math.max(this.corePoolSize, workers.size()),
                    queue.size());
            this.corePoolSize = corePoolSize;
            interruptWorkers(false);
            for (int i = 0; i < more && !shutdown; i++) {
                addWorker(null);
            }
        }
    }

    public int getMaximumPoolSize() {
        synchronized (lock) {
            return maximumPoolSize;
        }
    }

    public void setMaximumPoolSize(int maximumPoolSize) {
        synchronized (lock) {
            if (maximumPoolSize <= 0 || maximumPoolSize < corePoolSize) {
                throw new IllegalArgumentException();
            }
            this.maximumPoolSize = maximumPoolSize;
            interruptWorkers(false);
        }
    }

    public long getKeepAliveTime(TimeUnit unit) {
        synchronized (lock) {
            return unit.convert(keepAliveNanos, TimeUnit.NANOSECONDS);
        }
    }

    public void setKeepAliveTime(long time, TimeUnit unit) {
        synchronized (lock) {
            if (time < 0 || time == 0 && coreTimeOut) {
                throw new IllegalArgumentException();
            }
            keepAliveNanos = unit.toNanos(time);
            interruptWorkers(false);
        }
    }

    public boolean allowsCoreThreadTimeOut() {
        synchronized (lock) {
            return coreTimeOut;
        }
    }

    /// Whether core workers end after the keep-alive time, like the others.
    public void allowCoreThreadTimeOut(boolean value) {
        synchronized (lock) {
            if (value && keepAliveNanos <= 0) {
                throw new IllegalArgumentException("Core threads must have nonzero keep alive times");
            }
            coreTimeOut = value;
            interruptWorkers(false);
        }
    }

    public ThreadFactory getThreadFactory() {
        synchronized (lock) {
            return factory;
        }
    }

    public void setThreadFactory(ThreadFactory threadFactory) {
        if (threadFactory == null) {
            throw new NullPointerException();
        }
        synchronized (lock) {
            factory = threadFactory;
        }
    }

    public RejectedExecutionHandler getRejectedExecutionHandler() {
        synchronized (lock) {
            return handler;
        }
    }

    public void setRejectedExecutionHandler(RejectedExecutionHandler handler) {
        if (handler == null) {
            throw new NullPointerException();
        }
        synchronized (lock) {
            this.handler = handler;
        }
    }

    public String toString() {
        synchronized (lock) {
            return super.toString() + "[" + (ended ? "Terminated" : shutdown ? "Shutting down" : "Running")
                    + ", pool size = " + workers.size() + ", active threads = " + getActiveCount()
                    + ", queued tasks = " + queue.size() + ", completed tasks = " + completed + "]";
        }
    }

    private final class Worker implements Runnable {
        private Runnable first;
        /// Both guarded by the pool's lock; the thread is set before it starts.
        private Thread thread;
        private boolean busy;

        Worker(Runnable first) {
            this.first = first;
            this.busy = first != null;
        }

        public void run() {
            Runnable task = first;
            first = null;
            if (task == null) {
                task = next(this);
            }
            while (task != null) {
                ThreadPoolExecutor.this.run(this, task);
                task = next(this);
            }
        }
    }

    private static final class Termination extends BlockingWait {
        private final ThreadPoolExecutor pool;

        Termination(ThreadPoolExecutor pool, long deadline) {
            super(pool.lock, deadline);
            this.pool = pool;
        }

        boolean ready() {
            return pool.ended;
        }
    }

    /// Throws [RejectedExecutionException]; the default.
    public static class AbortPolicy implements RejectedExecutionHandler {
        public AbortPolicy() {
        }

        public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
            throw new RejectedExecutionException("Task " + r + " rejected from " + e);
        }
    }

    /// Runs the task on the thread that submitted it, which slows the
    /// submissions down; drops it once the pool is shut down.
    public static class CallerRunsPolicy implements RejectedExecutionHandler {
        public CallerRunsPolicy() {
        }

        public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
            if (!e.isShutdown()) {
                r.run();
            }
        }
    }

    /// Drops the task.
    public static class DiscardPolicy implements RejectedExecutionHandler {
        public DiscardPolicy() {
        }

        public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
        }
    }

    /// Drops the task that has waited longest and submits this one again.
    public static class DiscardOldestPolicy implements RejectedExecutionHandler {
        public DiscardOldestPolicy() {
        }

        public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
            if (!e.isShutdown()) {
                e.getQueue().poll();
                e.execute(r);
            }
        }
    }
}
