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

package java.lang;

import java.util.HashMap;

/**
 * A thread is a thread of execution in a program. The Java Virtual Machine allows an application to have multiple threads of execution running concurrently.
 * Every thread has a priority. Threads with higher priority are executed in preference to threads with lower priority.
 * There are two ways to create a new thread of execution. One is to declare a class to be a subclass of Thread. This subclass should override the run method of class Thread. An instance of the subclass can then be allocated and started. For example, a thread that computes primes larger than a stated value could be written as follows:
 */
public class Thread implements java.lang.Runnable{
    /**
     * This thread's ThreadLocal values, keyed by the ThreadLocal object itself.
     *
     * Keyed WEAKLY by the ThreadLocal object itself, so nothing here keeps one
     * alive; see the comment on ThreadLocal. Package private and touched only by
     * that class, which reaches it through Thread.currentThread() -- so every read
     * and write is by the thread that owns it and no lock is needed. It used to
     * live the other way round, one shared HashMap per ThreadLocal written by
     * every thread at once, which corrupted that map's probe sequence and spun.
     *
     * Null until the thread actually uses a ThreadLocal, and it dies with the
     * thread, which is what stops the per-thread entries leaking.
     */
    ThreadLocal.Entry[] threadLocalValues;
    /// Lookups that found their entry since the last stale-entry sweep (ThreadLocal).
    int threadLocalHits;

    /**
     * The maximum priority that a thread can have.
     * See Also:Constant Field Values
     */
    public static final int MAX_PRIORITY=10;

    /**
     * The minimum priority that a thread can have.
     * See Also:Constant Field Values
     */
    public static final int MIN_PRIORITY=1;

    /**
     * The default priority that is assigned to a thread.
     * See Also:Constant Field Values
     */
    public static final int NORM_PRIORITY=5;

    private Runnable target;
    private boolean alive;
    private boolean terminated;
    private ClassLoader contextClassLoader;
    private String name;
    private int priority = NORM_PRIORITY;
    private long nativeThreadId;
    private boolean daemon;
    private long id;
    // Plain, like the default handler below: a handler is installed on a
    // thread before it starts, or by the thread itself. Installing one on
    // a running thread from another is not a supported pattern; the target
    // sees it after its next synchronization.
    private UncaughtExceptionHandler uncaughtExceptionHandler;
    private static int activeThreads = 0;
    private static long lastId;
    // Plain, not volatile: the default handler is set once at start-up,
    // before the threads that read it exist, and a field read on every
    // uncaught exception is not worth a barrier on each access. Replacing it
    // later from another thread is not a supported pattern: Codename One
    // code runs on the EDT, and a worker sees the new handler after its
    // next synchronization (a start, a monitor, a queue hand-off) anyway.
    private static UncaughtExceptionHandler defaultUncaughtExceptionHandler;

    /**
     * Handles what a thread's run method throws.
     */
    public interface UncaughtExceptionHandler {
        /**
         * Called with the thread and what its run method threw; anything
         * this throws in turn is ignored.
         */
        void uncaughtException(Thread t, Throwable e);
    }
    
    /**
     * Allocates a new Thread object.
     * Threads created this way must have overridden their run() method to actually do anything.
     */
    public Thread(){
        target = this;
    }

    /**
     * Allocates a new Thread object with a specific target object whose run method is called.
     * target - the object whose run method is called.
     */
    public Thread(java.lang.Runnable target){
         this.target = target;
    }

    /**
     * Allocates a new Thread object with the given target and name.
     * target - the object whose run method is called.name - the name of the new thread.
     */
    public Thread(java.lang.Runnable target, java.lang.String name){
         this.target = target;
         this.name = name;
    }

    /**
     * Allocates a new Thread object with the given name. Threads created this way must have overridden their run() method to actually do anything.
     * name - the name of the new thread.
     */
    public Thread(java.lang.String name){
         this.name = name;
         target = this;
    }

    /**
     * Returns the current number of active threads in the virtual machine.
     */
    public static int activeCount() {
        return activeThreads;
    }

    /**
     * Marks this thread as either a daemon thread or a user thread. Stored for
     * API compatibility; the concurrent GC tracks lightweight threads regardless.
     */
    public final void setDaemon(boolean on) {
        this.daemon = on;
    }

    /**
     * Tests whether this thread is a daemon thread.
     */
    public final boolean isDaemon() {
        return daemon;
    }

    /**
     * Returns a reference to the currently executing Thread object.
     */
    public native static java.lang.Thread currentThread();

    private static native long getNativeThreadId();
    
    /**
     * Returns this thread's name. Note that in CLDC the name of the thread can only be set when creating the thread.
     */
    public final java.lang.String getName(){
        return name; 
    }

    /**
     * Changes this thread's name.
     */
    public final void setName(String name) {
        if (name == null) {
            throw new NullPointerException("name cannot be null");
        }
        this.name = name;
    }

    /**
     * A number that identifies this thread for its lifetime, assigned the
     * first time it is asked for; never reused while the program runs.
     */
    public long getId() {
        synchronized (Thread.class) {
            if (id == 0) {
                id = ++lastId;
            }
            return id;
        }
    }

    /**
     * Sets the handler for what this thread's run method throws; null
     * leaves it to the default handler.
     */
    public void setUncaughtExceptionHandler(UncaughtExceptionHandler handler) {
        this.uncaughtExceptionHandler = handler;
    }

    /**
     * This thread's handler, or the default handler when it has none.
     */
    public UncaughtExceptionHandler getUncaughtExceptionHandler() {
        UncaughtExceptionHandler h = uncaughtExceptionHandler;
        return h != null ? h : defaultUncaughtExceptionHandler;
    }

    /**
     * Sets the handler for what any thread without its own handler throws.
     * In a Codename One application it also receives what an event
     * dispatch thread task throws, which then no longer reaches the
     * platform's own error handling.
     */
    public static void setDefaultUncaughtExceptionHandler(UncaughtExceptionHandler handler) {
        defaultUncaughtExceptionHandler = handler;
    }

    /**
     * The handler setDefaultUncaughtExceptionHandler set, or null.
     */
    public static UncaughtExceptionHandler getDefaultUncaughtExceptionHandler() {
        return defaultUncaughtExceptionHandler;
    }

    /**
     * Returns this thread's priority.
     */
    public final int getPriority(){
        return priority; 
    }

    /**
     * Interrupts this thread. In an implementation conforming to the CLDC Specification, this operation is not required to cancel or clean up any pending I/O operations that the thread may be waiting for.
     */
    public void interrupt(){
        interrupt0();
    }

    private native void interrupt0();

    public static boolean interrupted() {
        return currentThread().isInterrupted(true);
    }

    public boolean isInterrupted() {
        return isInterrupted(false);
    }

    private native boolean isInterrupted(boolean clearInterrupted);

    /// A thread's state, as far as this runtime tracks it: a thread that is alive is
    /// reported RUNNABLE whether or not it is blocked.
    public enum State {
        NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED
    }

    /// Kept for code that installs one; nothing here loads classes through it.
    public ClassLoader getContextClassLoader() {
        return contextClassLoader;
    }

    public void setContextClassLoader(ClassLoader cl) {
        contextClassLoader = cl;
    }

    public State getState() {
        if (alive) {
            return State.RUNNABLE;
        }
        return terminated ? State.TERMINATED : State.NEW;
    }

    /**
     * Tests if this thread is alive. A thread is alive if it has been started and has not yet died.
     */
    public final boolean isAlive(){
        return alive;
    }

    /**
     * Waits for this thread to die.
     */
    public final void join() throws java.lang.InterruptedException{
        join(0);
    }

    public final synchronized void join(long millis) throws java.lang.InterruptedException {
        long base = System.currentTimeMillis();
        long now = 0;

        if (millis < 0) {
            throw new IllegalArgumentException("timeout value is negative");
        }

        if (millis == 0) {
            while (isAlive()) {
                wait(0);
            }
        } else {
            while (isAlive()) {
                long delay = millis - now;
                if (delay <= 0) {
                    break;
                }
                wait(delay);
                now = System.currentTimeMillis() - base;
            }
        }
    }

    public final synchronized void join(long millis, int nanos) throws java.lang.InterruptedException {
        if (millis < 0) {
            throw new IllegalArgumentException("timeout value is negative");
        }
        if (nanos < 0 || nanos > 999999) {
            throw new IllegalArgumentException("nanosecond timeout value out of range");
        }
        if (nanos >= 500000 || (nanos != 0 && millis == 0)) {
            millis++;
        }
        join(millis);
    }

    /**
     * Invoked from native code...
     */
    private void runImpl(long tid) {
        alive = true;
        nativeThreadId = tid;
        Long nid = new Long(nativeThreadId);
        activeThreads++;
        try {
            target.run();
        } catch(Throwable t) {
            dispatchUncaught(t);
        }
        activeThreads--;
        // DROPPED HERE, because nothing else can ever drop it.
        //
        // ThreadLocal sweeps entries whose weak key has been collected, but it
        // sweeps them on the next access BY THIS THREAD -- and a thread that has
        // finished never accesses anything again. So an application that keeps a
        // reference to a completed Thread kept this array, and every value in it,
        // reachable for as long as it kept the Thread: dropping the ThreadLocal
        // released nothing, which is the one thing the old per-ThreadLocal map got
        // right. The values are what matter here; they can be arbitrarily large,
        // and a thread pool that retains its Thread objects would accumulate one
        // set per thread for the life of the process.
        //
        // Safe at this point by construction: the body has returned, so no code of
        // this thread's can look one up again, and ThreadLocal creates the table
        // lazily if anything somehow does.
        threadLocalValues = null;
        synchronized(this) {
            alive = false;
            terminated = true;
            notifyAll();
        }
    }
    
    /**
     * Hands what the run method threw to this thread's handler, else to the
     * default one, else prints it. What a handler throws is ignored, as on
     * the JDK.
     */
    private void dispatchUncaught(Throwable t) {
        UncaughtExceptionHandler h = getUncaughtExceptionHandler();
        if (h == null) {
            t.printStackTrace();
            return;
        }
        try {
            h.uncaughtException(this, t);
        } catch (Throwable ignored) {
            // As the JDK: a handler's own failure goes nowhere.
        }
    }

    /**
     * If this thread was constructed using a separate Runnable run object, then that Runnable object's run method is called; otherwise, this method does nothing and returns.
     * Subclasses of Thread should override this method.
     */
    public void run(){
        if(!alive && target != null) {
            target.run();
        }
    }

    /**
     * Changes the priority of this thread.
     */
    public final void setPriority(int newPriority){
        this.priority = newPriority;
        setPriorityImpl(priority);
    }
    
    private native void setPriorityImpl(int p);

    /**
     * Causes the currently executing thread to sleep (temporarily cease execution) for the specified number of milliseconds. The thread does not lose ownership of any monitors.
     */
    public static void sleep(long millis) throws java.lang.InterruptedException {
        if (millis < 0) {
            throw new IllegalArgumentException("timeout value is negative");
        }
        // An interrupt that is pending, or that arrives while the thread
        // sleeps, ends the sleep with InterruptedException and clears the
        // status, as the JDK does. The native returns early when the status
        // is set; the JavaScript runtime's throws by itself.
        if (interrupted()) {
            throw new InterruptedException();
        }
        com.codename1.impl.JdkHost host = com.codename1.impl.JdkHost.get();
        if (millis > 0 && host.napsCurrentThread()) {
            // A virtual thread: the native sleep is a usleep that would hold its
            // host, and every virtual thread on it, for the whole sleep. Naps of
            // at most 50 ms keep an interrupt as prompt as the native's checks.
            long until = System.currentTimeMillis() + millis;
            if (until < 0) {
                until = Long.MAX_VALUE;
            }
            while (true) {
                if (interrupted()) {
                    throw new InterruptedException();
                }
                long left = until - System.currentTimeMillis();
                if (left <= 0) {
                    return;
                }
                host.napUntil(System.currentTimeMillis() + Math.min(50, left));
            }
        }
        sleepImpl(millis);
        if (interrupted()) {
            throw new InterruptedException();
        }
    }

    private static native void sleepImpl(long millis);

    /// The exception the native `Object.wait` throws when the waiting thread
    /// is interrupted. Called from `nativeMethods.m`, which is what keeps it
    /// (and the exception class) in a translated application.
    private static InterruptedException newInterruptedException() {
        return new InterruptedException();
    }

    public static void sleep(long millis, int nanos) throws java.lang.InterruptedException {
        if (millis < 0) {
            throw new IllegalArgumentException("timeout value is negative");
        }
        if (nanos < 0 || nanos > 999999) {
            throw new IllegalArgumentException("nanosecond timeout value out of range");
        }
        if (nanos >= 500000 || (nanos != 0 && millis == 0)) {
            millis++;
        }
        sleep(millis);
    }

    /**
     * Causes this thread to begin execution; the Java Virtual Machine calls the run method of this thread.
     * The result is that two threads are running concurrently: the current thread (which returns from the call to the start method) and the other thread (which executes its run method).
     */
    public native void start();

    /**
     * Returns a string representation of this thread, including the thread's name and priority.
     */
    public java.lang.String toString(){
        return "Thread " + name; 
    }
    
    public StackTraceElement[] getStackTrace() {
        return new StackTraceElement[0];
    }

    /**
     * Causes the currently executing thread object to temporarily pause and allow other threads to execute.
     */
    public static void yield(){
        try {
            sleep(1); 
        } catch(InterruptedException i) {
            // sleep cleared the status to throw; a yield must leave it set.
            currentThread().interrupt();
        }
    }

    protected void finalize() {
        releaseThreadNativeResources(nativeThreadId);
    }
    
    private static native void releaseThreadNativeResources(long nativeThreadId);
}
