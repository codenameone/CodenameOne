/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */

package com.codename1.io;

import com.codename1.annotations.Async;
import com.codename1.ui.CN;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;

/// Main entry point for managing the connection requests, this is essentially a
/// threaded queue that makes sure to route all connections via the network thread
/// while sending the callbacks through the Codename One EDT.
///
/// The sample
/// code below fetches a page of data from the nestoria housing listing API.
///
/// You can see instructions on how to display the data in the `com.codename1.components.InfiniteScrollAdapter`
/// class. You can read more about networking in Codename One `here`
///
/// ```java
/// int pageNumber = 1;
/// java.util.List<Map<String, Object>> fetchPropertyData(String text) {
///     try {
///         ConnectionRequest r = new ConnectionRequest();
///         r.setPost(false);
///         r.setUrl("http://api.nestoria.co.uk/api");
///         r.addArgument("pretty", "0");
///         r.addArgument("action", "search_listings");
///         r.addArgument("encoding", "json");
///         r.addArgument("listing_type", "buy");
///         r.addArgument("page", "" + pageNumber);
///         pageNumber++;
///         r.addArgument("country", "uk");
///         r.addArgument("place_name", text);
///         NetworkManager.getInstance().addToQueueAndWait(r);
///         Map result = new JSONParser().parseJSON(new InputStreamReader(new ByteArrayInputStream(r.getResponseData()), "UTF-8"));
///         Map response = (Map)result.get("response");
///         return (java.util.List<Map<String, Object>>)response.get("listings");
///     } catch(Exception err) {
///         Log.e(err);
///         return null;
///     }
/// }
/// ```
public final class NetworkManager {
    /// Indicates an unknown access point type
    public static final int ACCESS_POINT_TYPE_UNKNOWN = 1;

    /// Indicates a wlan (802.11b/c/g/n) access point type
    public static final int ACCESS_POINT_TYPE_WLAN = 2;

    /// Indicates an access point based on a cable
    public static final int ACCESS_POINT_TYPE_CABLE = 3;

    /// Indicates a 3g network access point type
    public static final int ACCESS_POINT_TYPE_NETWORK3G = 4;

    /// Indicates a 2g network access point type
    public static final int ACCESS_POINT_TYPE_NETWORK2G = 5;


    /// Indicates a corporate routing server access point type (e.g. BIS etc.)
    public static final int ACCESS_POINT_TYPE_CORPORATE = 6;

    /// Active network type reported by `getCurrentNetworkType()` /
    /// `NetworkTypeListener`: no usable connectivity.
    public static final int NETWORK_TYPE_NONE = 0;
    /// Active network type: WiFi / 802.11 / WLAN.
    public static final int NETWORK_TYPE_WIFI = 1;
    /// Active network type: cellular data (2G/3G/4G/5G).
    public static final int NETWORK_TYPE_CELLULAR = 2;
    /// Active network type: wired Ethernet.
    public static final int NETWORK_TYPE_ETHERNET = 3;
    /// Active network type: short-range Bluetooth PAN.
    public static final int NETWORK_TYPE_BLUETOOTH = 4;
    /// Active network type reported by the platform but not classified into
    /// one of the named buckets above.
    public static final int NETWORK_TYPE_OTHER = 5;

    private static final Object LOCK = new Object();
    private static final NetworkManager INSTANCE = new NetworkManager();
    private EventDispatcher networkTypeListeners;
    private int lastNetworkType = -1;
    private boolean lastVpnActive;
    private static String autoDetectURL = "https://www.google.com/";
    private final Vector pending = new Vector();
    private final Hashtable threadAssignements = new Hashtable();
    private boolean running;
    private int threadCount = 1;
    private NetworkThread[] networkThreads;
    /// Threads that were replaced since their request was killed, until they end.
    /// Only touched with LOCK held.
    private final List<NetworkThread> replaced = new ArrayList<NetworkThread>();
    /// How long such a thread has to say that its request is over.
    private static final int GRACE = 500;
    /// In the place of a priority: the request is not queued.
    private static final int DROPPED = Integer.MIN_VALUE;
    private EventDispatcher errorListeners;
    private EventDispatcher progressListeners;
    private int timeout = 300000;
    private Hashtable userHeaders;
    private boolean autoDetected;
    private int nextConnectionId = 1;

    private NetworkManager() {
    }

    /// This URL is used to check whether an Internet connection is available
    ///
    /// #### Returns
    ///
    /// the autoDetectURL
    public static String getAutoDetectURL() {
        return autoDetectURL;
    }

    /// This URL is used to check whether an Internet connection is available
    ///
    /// #### Parameters
    ///
    /// - `aAutoDetectURL`: the autoDetectURL to set
    public static void setAutoDetectURL(String aAutoDetectURL) {
        autoDetectURL = aAutoDetectURL;
    }

    /// Callback for native layer to check the certificates of a connection request.
    ///
    /// #### Parameters
    ///
    /// - `connectionId`: THe connection ID of the connection request to check.
    ///
    /// #### Returns
    ///
    /// @return True if the certificates check out, or if the ConnectionRequest is not set
    /// to check certificates.
    ///
    /// Currently this is only used by iOS.
    /// To use this method in other ports, you need to implement the `CodenameOneImplementation#checkSSLCertificatesRequiresCallbackFromNative()` to return true.
    ///
    /// #### Deprecated
    ///
    /// For internal use only
    ///
    /// #### See also
    ///
    /// - CodenameOneImplementation#checkSSLCertificatesRequiresCallbackFromNative()
    static boolean checkCertificatesNativeCallback(int connectionId) {
        ArrayList<NetworkThread> threads = new ArrayList<NetworkThread>();
        synchronized (LOCK) {
            if (INSTANCE == null || INSTANCE.networkThreads == null) {
                return true;
            }

            for (NetworkThread nt : INSTANCE.networkThreads) {
                if (nt != null) {
                    threads.add(nt);
                }
            }
        }
        for (NetworkThread nt : threads) {
            if (nt.currentRequest == null) {
                continue;
            }
            if (nt.currentRequest.getId() == connectionId) {

                return nt.currentRequest.checkCertificatesNativeCallback();
            }
        }
        return true;
    }

    /// Returns the singleton instance of this class
    ///
    /// #### Returns
    ///
    /// instance of this class
    public static NetworkManager getInstance() {
        return INSTANCE;
    }

    /// Read through [#getNetworkGuard()], which synchronizes on the same monitor the two
    /// writers below take. Not `volatile`: the core is built for Java 5 semantics and the
    /// repo's PMD gate forbids the modifier outright, so the lock is what publishes the
    /// write to the network thread.
    private static NetworkGuard networkGuard;
    private static boolean networkGuardSealed;

    /// Installs the app-wide [NetworkGuard].
    ///
    /// The first call wins and the slot then seals. A guard can veto requests and enforce
    /// certificate pins, so allowing it to be replaced at runtime would let any code that runs
    /// later -- including code an attacker injected -- swap in a permissive one.
    ///
    /// @throws IllegalStateException if a guard is already installed
    public static void setNetworkGuard(NetworkGuard guard) {
        if (guard == null) {
            throw new IllegalArgumentException("guard is null");
        }
        synchronized (NetworkManager.class) {
            if (networkGuardSealed) {
                throw new IllegalStateException("A network guard is already installed");
            }
            networkGuard = guard;
            networkGuardSealed = true;
        }
    }

    /// The installed guard, or null when none was installed.
    public static synchronized NetworkGuard getNetworkGuard() {
        return networkGuard;
    }

    /// Read through [#getNetworkTracer()], for the same publication reason as the guard.
    private static NetworkTracer networkTracer;

    /// Installs the app-wide [NetworkTracer], replacing any earlier one; null removes it.
    ///
    /// Unlike the guard this slot does not seal: a tracer only observes, so replacing
    /// one cannot weaken anything, and telemetry that is switched off at run time has
    /// to be able to take itself out.
    public static synchronized void setNetworkTracer(NetworkTracer tracer) {
        networkTracer = tracer;
    }

    /// The installed tracer, or null.
    public static synchronized NetworkTracer getNetworkTracer() {
        return networkTracer;
    }

    /// Test hook: drops the installed guard and unseals the slot.
    static void resetNetworkGuardForTesting() {
        synchronized (NetworkManager.class) {
            networkGuard = null;
            networkGuardSealed = false;
        }
    }

    void resetAPN() {
        autoDetected = false;
    }

    boolean handleErrorCode(ConnectionRequest r, int code, String message) {
        if (errorListeners != null) {
            ActionEvent ev = new NetworkEvent(r, code, message);
            errorListeners.fireActionEvent(ev);
            return ev.isConsumed();
        }
        return false;
    }

    boolean handleException(ConnectionRequest r, Exception o) {
        if (errorListeners != null) {
            ActionEvent ev = new NetworkEvent(r, o);
            errorListeners.fireActionEvent(ev);
            return ev.isConsumed();
        }
        return false;
    }

    /// The number of threads
    ///
    /// #### Returns
    ///
    /// the threadCount
    public int getThreadCount() {
        return threadCount;
    }

    /// Thread count should never be changed when the network is running since it will have no effect.
    /// Increasing the thread count can bring many race conditions and problems to the surface,
    /// furthermore some platforms don't support more than one network thread hence increasing
    /// the thread count might fail.
    ///
    /// #### Parameters
    ///
    /// - `threadCount`: the threadCount to set
    ///
    /// #### Deprecated
    ///
    /// @deprecated since the network is always running in Codename One this method is quite confusing
    /// unfortunately fixing it will probably break working code. You should migrate the code to use
    /// `#updateThreadCount(int)`
    public void setThreadCount(int threadCount) {
        // in auto detect mode multiple threads can break the detections
        if (!Util.getImplementation().shouldAutoDetectAccessPoint()) {
            this.threadCount = threadCount;
        }
    }

    /// Sets the number of network threads and restarts the network threads
    ///
    /// #### Parameters
    ///
    /// - `threadCount`: the new number of threads
    public void updateThreadCount(int threadCount) {
        this.threadCount = threadCount;
        shutdown();
        start();
    }

    boolean hasProgressListeners() {
        return progressListeners != null;
    }

    void fireProgressEvent(ConnectionRequest c, int type, int length, int sentReceived) {
        // progressListeners might be made null by a separate thread
        EventDispatcher d = progressListeners;
        if (d != null) {
            NetworkEvent n = new NetworkEvent(c, type);
            n.setLength(length);
            n.setSentReceived(sentReceived);
            d.fireActionEvent(n);
        }
    }

    private NetworkThread createNetworkThread() {
        return new NetworkThread();
    }

    /// There is no need to invoke this method since the network manager is started
    /// implicitly. It is useful only if you explicitly stop the network manager.
    /// Invoking this method otherwise will just do nothing.
    public void start() {
        if (networkThreads != null) {
            //throw new IllegalStateException("Network manager already initialized");
            return;
        }
        running = true;
        networkThreads = new NetworkThread[getThreadCount()];
        for (int iter = 0; iter < getThreadCount(); iter++) {
            networkThreads[iter] = createNetworkThread();
            networkThreads[iter].start();
        }
        // we need to implement a timeout thread of our own for this case...
        if (!Util.getImplementation().isTimeoutSupported()) {
            Util.getImplementation().startThread("Timeout Thread", new Runnable() {
                @Override
                public void run() {
                    // detect timeout violations by polling
                    while (running) {
                        try {
                            awaitNextCheck();
                        } catch (InterruptedException ex) {
                            ex.printStackTrace();
                        }
                        NetworkThread[] networkThreads = NetworkManager.this.networkThreads;
                        if (networkThreads == null) {
                            return;
                        }
                        // check for timeout violations on the currently executing threads
                        for (NetworkThread busy : networkThreads) {
                            if (busy != null) {
                                endIfTimedOut(busy);
                            }
                        }
                        giveUpStuck();
                    }
                }
            });
        }
    }

    /// Also returns early, when something happens: the time to wait is another once a
    /// thread was replaced, and a check that comes too soon finds nothing.
    private void awaitNextCheck() throws InterruptedException {
        synchronized (LOCK) {
            if (networkThreads != null) {
                int interval = replaced.isEmpty() ? timeout / 10 : Math.min(timeout / 10, GRACE);
                LOCK.wait(Math.max(1, interval)); //NOPMD - run() is the loop around it
            }
        }
    }

    private void endIfTimedOut(NetworkThread busy) {
        ConnectionRequest c;
        int attempt;
        boolean tell;
        synchronized (LOCK) {
            c = busy.getCurrentRequest();
            if (c == null) {
                return;
            }
            int cTimeout = c.getTimeout() < 0 ? timeout : Math.min(timeout, c.getTimeout());
            if (c.getTimeSinceLastActivity() <= cTimeout) {
                return;
            }
            attempt = c.getId();
            tell = c.claimEnd();
        }
        // we have a timeout problem on our hands! We need to try and kill!
        end(busy, c, attempt, tell, "The request timed out");
    }

    /// Kills a request in the place of the application, which does not know. It is
    /// told first, since whoever waits goes on after the kill.
    private void end(NetworkThread thread, ConnectionRequest request, int attempt, boolean tell, String why) {
        if (tell) {
            request.tellEnd(why, attempt);
        }
        synchronized (LOCK) {
            // Its thread may wait for that, see awaitEnd.
            LOCK.notifyAll();
            // Unless its thread is done with it. It may be queued again by now, and
            // would never be sent, or be running again, which has another number.
            if (thread.currentRequest == request && request.getId() == attempt) { //NOPMD CompareObjectsWithEquals - this very request
                // It interrupts its thread and puts another in the place of that.
                request.kill();
            }
        }
    }

    /// A replaced thread may never say that its request is over: does that for those
    /// that had their time.
    private void giveUpStuck() {
        List<ConnectionRequest> stuck = new ArrayList<ConnectionRequest>();
        synchronized (LOCK) {
            for (NetworkThread thread : replaced) {
                if (thread.currentRequest != null && System.currentTimeMillis() - thread.replacedAt >= GRACE
                        && !thread.over.getAndSet(true)) {
                    stuck.add(thread.currentRequest);
                }
            }
        }
        for (ConnectionRequest request : stuck) {
            giveUp(request);
        }
    }

    /// Says that a request is over in the place of a thread that does not.
    private void giveUp(ConnectionRequest request) {
        request.complete = true;
        EventDispatcher waiting = progressListeners;
        if (waiting != null) {
            waiting.fireActionEvent(new NetworkEvent(request, NetworkEvent.PROGRESS_TYPE_COMPLETED));
        }
        disposeDialog(request);
    }

    private static void disposeDialog(final ConnectionRequest request) {
        if (request.getDisposeOnCompletion() == null) {
            return;
        }
        // there may be a race condition where the dialog hasn't yet appeared but the
        // network request completed
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                Dialog dlg = request.getDisposeOnCompletion();
                if (dlg != null) {
                    dlg.dispose();
                }
            }
        });
    }

    /// Shuts down the network thread, this will trigger failures if you have network requests
    ///
    /// #### Deprecated
    ///
    /// This method is for internal use only
    public void shutdown() {
        running = false;
        if (networkThreads != null) {
            for (NetworkThread n : networkThreads) {
                if (n != null) {
                    n.stopped = true;
                }
            }
        }
        synchronized (LOCK) {
            networkThreads = null;
            LOCK.notifyAll();
        }

    }

    /// Shuts down the network thread and waits for shutdown to complete
    public void shutdownSync() {
        NetworkThread[] n = this.networkThreads;
        if (n != null) {
            NetworkThread t = n[0];
            if (t != null) {
                shutdown();
                t.join();
            }
        }
    }

    private void addSortedToQueue(ConnectionRequest request, int priority) {
        for (int iter = 0; iter < pending.size(); iter++) {
            ConnectionRequest r = (ConnectionRequest) pending.elementAt(iter);
            if (r.getPriority() < priority) {
                pending.insertElementAt(request, iter);
                return;
            }
        }
        pending.addElement(request);
    }

    /// Adds a header to the global default headers, this header will be implicitly added
    /// to all requests going out from this point onwards. The main use case for this is
    /// for authentication information communication via the header.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the header
    ///
    /// - `value`: the value of the header
    public void addDefaultHeader(String key, String value) {
        if (userHeaders == null) {
            userHeaders = new Hashtable();
        }
        userHeaders.put(key, value);
    }

    /// What [#setAuthorizer(String, RequestAuthorizer)] registered. Owned by the event
    /// dispatch thread: read and replaced there and nowhere else. A network thread never
    /// comes here -- it is handed the header with the request, see
    /// [ConnectionRequest#captureAuthorization(boolean)].
    private AuthorizerEntry[] authorizers = new AuthorizerEntry[0];
    /// Whether a default authorizer is registered. Cleared when the last one is removed, and
    /// the one thing about authorizers a thread other than the EDT looks at: it decides
    /// only whether a request queued from that thread has to pass through the EDT first.
    /// It is not what protects anything -- the registrations themselves are never read
    /// off the EDT.
    @SuppressWarnings("PMD.AvoidUsingVolatile") // Publishes the EDT's hint to background queuers.
    private volatile boolean authorizerRegistered;

    /// Runs `work` on the event dispatch thread and returns when it has run: at once on
    /// the EDT itself, and before there is one. This is how the methods that touch
    /// authorizer state take a call from another thread.
    private static void onEdt(Runnable work) {
        if (!Display.isInitialized() || Display.getInstance().isEdt()) {
            work.run();
        } else {
            Display.getInstance().callSeriallyAndWait(work);
        }
    }

    private static final class AuthorizerEntry {
        /// The base URL's origin, as [#originOf(String)] writes it.
        final String origin;
        /// The base URL's path, without a trailing slash; empty for the whole origin.
        final String path;
        final RequestAuthorizer authorizer;

        AuthorizerEntry(String origin, String path, RequestAuthorizer authorizer) {
            this.origin = origin;
            this.path = path;
            this.authorizer = authorizer;
        }
    }

    /// Makes `authorizer` the default for every request to `baseUrl` and below, so the
    /// application's own service gets its `Authorization` header -- and a renewed one after a
    /// `401` -- without each request being told. See [RequestAuthorizer].
    ///
    /// ```java
    /// NetworkManager.getInstance().setAuthorizer("https://api.example.com/v1", authorizer);
    /// ```
    ///
    /// A request is covered when its URL has the same origin as `baseUrl` and a path that is
    /// `baseUrl`'s path or below it.
    ///
    /// The origin is the scheme, the host and the port. Scheme and host compare without
    /// regard to case, and a port left out is the scheme's own, so `https://host`,
    /// `HTTPS://Host` and `https://host:443` are one base URL, and so are `http://host` and
    /// `http://host:80`. Anything else is another origin and never gets the header:
    /// `https://api.example.com` covers neither `https://api.example.com.evil.test/` nor
    /// `https://api.example.com@evil.test/`, nor the same host over `http` or on port 8443.
    ///
    /// The path compares exactly and stops at whole segments: `/api` covers `/api`,
    /// `/api/pets` and `/api?x=1`, and does not cover `/apiary` or `/API`. When several
    /// registrations cover a request the one with the longest path is used.
    ///
    /// The header is decided when the request is queued and follows a redirect only as far
    /// as `baseUrl` reaches: a request redirected to another origin, or to a path outside
    /// `baseUrl`, is sent there without it.
    ///
    /// A request with an authorizer of its own, or with an `Authorization` header already on
    /// it, is left alone.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: an absolute URL; a trailing slash is ignored
    ///
    /// - `authorizer`: the authorizer, or null to remove the one registered for `baseUrl`
    ///
    /// The registrations belong to the event dispatch thread. Called from another thread
    /// this waits for the EDT to make the change.
    public void setAuthorizer(String baseUrl, final RequestAuthorizer authorizer) {
        if (baseUrl == null || baseUrl.indexOf("://") < 0) {
            throw new IllegalArgumentException("baseUrl must be an absolute URL");
        }
        final String origin = originOf(baseUrl);
        String path = pathOf(baseUrl);
        if (path == null) {
            throw new IllegalArgumentException("baseUrl has an ambiguous path");
        }
        int end = path.length();
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        while (end > 0 && path.charAt(end - 1) == '/') {
            end--;
        }
        final String basePath = path.substring(0, end);
        if (authorizer != null) {
            // Before the registration, so the thread that registers one sees the hint in
            // what it queues next.
            authorizerRegistered = true;
        }
        onEdt(new Runnable() {
            @Override
            public void run() {
                if (authorizer != null) {
                    authorizerRegistered = true;
                }
                ArrayList<AuthorizerEntry> next = new ArrayList<AuthorizerEntry>();
                for (AuthorizerEntry e : authorizers) {
                    // The same base URL however it was spelled: https://host:443/ replaces,
                    // and removes, what https://HOST registered.
                    if (!(e.origin.equals(origin) && e.path.equals(basePath))) {
                        next.add(e);
                    }
                }
                if (authorizer != null) {
                    next.add(new AuthorizerEntry(origin, basePath, authorizer));
                }
                authorizers = next.toArray(new AuthorizerEntry[next.size()]);
                authorizerRegistered = authorizers.length != 0;
            }
        });
    }

    /// The default authorizer of a URL.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL of a request
    ///
    /// #### Returns
    ///
    /// the authorizer registered for the longest base URL that covers `url`, or null
    ///
    /// Called from a thread other than the event dispatch thread this waits for the EDT to
    /// answer.
    public RequestAuthorizer getAuthorizer(final String url) {
        final RequestAuthorizer[] out = new RequestAuthorizer[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                AuthorizerEntry e = authorizerEntry(url);
                out[0] = e == null ? null : e.authorizer;
            }
        });
        return out[0];
    }

    /// The default authorizer of a URL and the base URL it was registered for, with no
    /// header value yet. Null when no registration covers `url`. Called on the EDT.
    ConnectionRequest.CapturedAuthorization defaultAuthorization(String url) {
        AuthorizerEntry e = authorizerEntry(url);
        return e == null ? null
                : new ConnectionRequest.CapturedAuthorization(e.authorizer, null, e.origin, e.path);
    }

    /// Whether [#addDefaultHeader(String, String)] set an `Authorization` header, which
    /// then goes on every request and wins over any authorizer.
    boolean hasDefaultAuthorizationHeader() {
        if (userHeaders != null) {
            Enumeration keys = userHeaders.keys();
            while (keys.hasMoreElements()) {
                if ("Authorization".equalsIgnoreCase((String) keys.nextElement())) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The registration with the longest base URL that covers `url`. Called on the EDT.
    private AuthorizerEntry authorizerEntry(String url) {
        AuthorizerEntry[] current = authorizers;
        if (url == null || current.length == 0) {
            return null;
        }
        String origin = null;
        String path = null;
        AuthorizerEntry best = null;
        for (AuthorizerEntry e : current) {
            if (best != null && e.path.length() <= best.path.length()) {
                continue;
            }
            if (origin == null) {
                origin = originOf(url);
                path = pathOf(url);
            }
            if (e.origin.equals(origin) && pathCovers(e.path, path)) {
                best = e;
            }
        }
        return best;
    }

    /// Whether `url` is `base` or below it: the same origin, and a path at or under the
    /// base's on a segment boundary. See [#setAuthorizer(String, RequestAuthorizer)].
    static boolean covers(String base, String url) {
        if (base == null || url == null || !originOf(base).equals(originOf(url))) {
            return false;
        }
        String path = pathOf(base);
        if (path == null) {
            return false;
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return pathCovers(path, pathOf(url));
    }

    /// Whether `rest` -- what follows the authority of a URL -- is the path `base` or below
    /// it. `base` has no trailing slash. The comparison is exact, and `base` must end where
    /// a segment of `rest` ends: `/api` is not a prefix of `/apiary`.
    static boolean pathCovers(String base, String rest) {
        if (rest == null || !rest.startsWith(base)) {
            return false;
        }
        if (rest.length() == base.length()) {
            return true;
        }
        char next = rest.charAt(base.length());
        return next == '/' || next == '?' || next == '#';
    }

    /// Where the authority of `url` ends: the first `/`, `?` or `#` after `://`, or the end.
    private static int authorityEnd(String url, int from) {
        for (int i = from; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                return i;
            }
        }
        return url.length();
    }

    /// The normalized path, followed by the query and fragment. Literal and encoded dot
    /// segments are removed before authorization scope is compared. Ambiguous separators,
    /// nested encoding and control characters fail closed across differing HTTP transports.
    /// Empty when the URL has no path; null when the path is ambiguous.
    static String pathOf(String url) {
        int scheme = url == null ? -1 : url.indexOf("://");
        if (scheme < 0) {
            return "";
        }
        String rest = url.substring(authorityEnd(url, scheme + 3));
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            if (rest.charAt(i) == '?' || rest.charAt(i) == '#') {
                end = i;
                break;
            }
        }
        StringBuilder decoded = new StringBuilder(end);
        for (int i = 0; i < end; i++) {
            char c = rest.charAt(i);
            if (c == '\\' || c <= ' ' || c == 127) {
                return null;
            }
            if (c == '%') {
                if (i + 2 >= end) {
                    return null;
                }
                int high = Character.digit(rest.charAt(i + 1), 16);
                int low = Character.digit(rest.charAt(i + 2), 16);
                if (high < 0 || low < 0) {
                    return null;
                }
                int value = high * 16 + low;
                if (value == 46) {
                    c = '.';
                    i += 2;
                } else if (value == 47 || value == 92 || value == 37 || value >= 0 && value <= 32
                        || value == 127) {
                    return null;
                }
            }
            decoded.append(c);
        }
        String rawPath = decoded.toString();
        if (rawPath.indexOf("//") >= 0) {
            return null;
        }
        ArrayList<String> segments = new ArrayList<String>();
        for (String segment : Util.split(rawPath, "/")) {
            if ("..".equals(segment)) {
                if (!segments.isEmpty()) {
                    segments.remove(segments.size() - 1);
                }
            } else if (segment.length() > 0 && !".".equals(segment)) {
                segments.add(segment);
            }
        }
        StringBuilder normalized = new StringBuilder(rest.length());
        for (String segment : segments) {
            normalized.append('/').append(segment);
        }
        if (rawPath.length() > 0 && (normalized.length() == 0 || rawPath.endsWith("/")
                || rawPath.endsWith("/.") || rawPath.endsWith("/.."))) {
            normalized.append('/');
        }
        return normalized.append(rest.substring(end)).toString();
    }

    /// The origin of a URL in one spelling, so that two URLs of one origin compare equal as
    /// text: the scheme and the host in lower case, and the port always written --
    /// `https://Api.Example.com` and `https://api.example.com:443` are both
    /// `https://api.example.com:443`. The port left out of an `http` or `ws` URL is 80, of an
    /// `https` or `wss` one 443, and of any other scheme stays empty.
    ///
    /// User information is kept, as it was written, so that `https://host@evil.test` is not
    /// the origin `https://evil.test` either: a URL that carries credentials is nobody's
    /// base URL but its own. A URL with no `://` is returned as it is.
    ///
    /// Only `A` to `Z` are folded, by hand: a scheme and a host name are ASCII, and
    /// `toLowerCase()` follows the device's locale.
    static String originOf(String url) {
        if (url == null) {
            return "";
        }
        int scheme = url.indexOf("://");
        if (scheme < 0) {
            return url;
        }
        int end = authorityEnd(url, scheme + 3);
        int at = url.lastIndexOf('@', end - 1);
        int host = at >= scheme + 3 ? at + 1 : scheme + 3;
        // The port follows the last colon outside an IPv6 literal's brackets.
        int bracket = url.lastIndexOf(']', end - 1);
        int colon = -1;
        for (int i = end - 1; i >= host && i > bracket; i--) {
            if (url.charAt(i) == ':') {
                colon = i;
                break;
            }
        }
        int hostEnd = colon < 0 ? end : colon;
        String port = colon < 0 ? "" : url.substring(colon + 1, end);
        StringBuilder b = new StringBuilder(end + 6);
        appendAsciiLower(b, url, 0, scheme);
        String schemeName = b.toString();
        if (port.length() == 0) {
            if ("https".equals(schemeName) || "wss".equals(schemeName)) {
                port = "443";
            } else if ("http".equals(schemeName) || "ws".equals(schemeName)) {
                port = "80";
            }
        } else {
            // 0443 is 443: leading zeros are the same port.
            int digits = 0;
            while (digits < port.length() - 1 && port.charAt(digits) == '0') {
                digits++;
            }
            port = port.substring(digits);
        }
        b.append("://");
        b.append(url.substring(scheme + 3, host));
        appendAsciiLower(b, url, host, hostEnd);
        // A trailing dot names the same host.
        if (b.length() > 0 && b.charAt(b.length() - 1) == '.' && hostEnd - host > 1) {
            b.setLength(b.length() - 1);
        }
        b.append(':').append(port);
        return b.toString();
    }

    private static void appendAsciiLower(StringBuilder b, String text, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + ('a' - 'A'));
            }
            b.append(c);
        }
    }

    /// Tells whoever waits for a request that it will not be sent again: it was killed while
    /// its authorizer was renewing, after the attempt that would have completed it was held.
    void authorizationAbandoned(ConnectionRequest request) {
        scheduleTracerClear(request, request.tracerRequeues);
        EventDispatcher listeners = progressListeners;
        if (listeners != null) {
            listeners.fireActionEvent(new NetworkEvent(request, NetworkEvent.PROGRESS_TYPE_COMPLETED));
        }
    }

    /// Identical to add to queue but returns an AsyncResource object that will resolve to
    /// the ConnectionRequest.
    ///
    /// #### Parameters
    ///
    /// - `request`: the request object to add.
    ///
    /// #### Returns
    ///
    /// AsyncResource resolving to the connection request on complete.
    ///
    public AsyncResource<ConnectionRequest> addToQueueAsync(final ConnectionRequest request) {
        final AsyncResource<ConnectionRequest> out = new AsyncResource<ConnectionRequest>();
        class WaitingClass implements ActionListener<NetworkEvent> {


            @Override
            public void actionPerformed(NetworkEvent e) {
                if (e.getConnectionRequest() != request) { //NOPMD CompareObjectsWithEquals
                    // Of another request, which says nothing of this one.
                    return;
                }
                if (e.getError() != null && !isSentAgain(e)) {
                    removeProgressListener(this);
                    removeErrorListener(this);
                    if (!out.isDone()) {
                        out.error(e.getError());
                    }
                    return;
                }
                if (e.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED) {
                    if (request.retrying) {
                        request.retrying = false;
                        return;
                    }

                    removeProgressListener(this);
                    removeErrorListener(this);
                    if (!out.isDone()) {
                        out.complete(request);
                    }
                }
            }
        }
        WaitingClass w = new WaitingClass();
        queueFor(w, request);
        return out;
    }

    /// Whether this is the end of an attempt whose own failure handler has called `retry()`.
    private static boolean isSentAgain(NetworkEvent e) {
        return e.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED && e.getConnectionRequest().retrying;
    }

    /// Queues a request with a listener that hears how it goes, and removes itself. One
    /// that is refused is never heard of.
    private void queueFor(ActionListener<NetworkEvent> listener, ConnectionRequest request) {
        addProgressListener(listener);
        addErrorListener(listener);
        boolean queued = false;
        try {
            addToQueue(request);
            queued = true;
        } finally {
            if (!queued) {
                removeProgressListener(listener);
                removeErrorListener(listener);
            }
        }
    }

    /// Identical to add to queue but waits until the request is processed in the queue,
    /// this is useful for completely synchronous operations.
    ///
    /// #### Parameters
    ///
    /// - `request`: the request object to add
    public void addToQueueAndWait(final ConnectionRequest request) {
        class WaitingClass implements Runnable, ActionListener<NetworkEvent> {
            private final boolean edt = CN.isEdt();
            private boolean finishedWaiting;

            @Override
            public void run() {
                if (edt) {
                    while (!finishedWaiting) {
                        try {
                            Thread.sleep(30);
                        } catch (InterruptedException ex) {
                            ex.printStackTrace();
                        }
                    }
                } else {
                    while (!request.complete) {
                        try {
                            Thread.sleep(30);
                        } catch (InterruptedException ex) {
                            ex.printStackTrace();
                        }
                    }
                }
            }

            @Override
            public void actionPerformed(NetworkEvent e) {
                if (e.getConnectionRequest() != request) { //NOPMD CompareObjectsWithEquals
                    // Of another request, which says nothing of this one.
                    return;
                }
                if (e.getError() != null && !isSentAgain(e)) {
                    finishedWaiting = true;
                    removeProgressListener(this);
                    removeErrorListener(this);
                    return;
                }
                if (e.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED) {
                    if (request.retrying) {
                        request.retrying = false;
                        return;
                    }
                    finishedWaiting = true;
                    removeProgressListener(this);
                    removeErrorListener(this);
                }
            }
        }
        WaitingClass w = new WaitingClass();
        if (Display.getInstance().isEdt()) {
            queueFor(w, request);
            Display.getInstance().invokeAndBlock(w);
        } else {
            // The flag this thread is about to poll still says "complete" for a request that
            // has run before, and stays so until a network thread picks the request up
            // again -- long enough for the loop to return before anything was sent.
            request.complete = false;
            addToQueue(request);
            w.run();
        }
    }

    /// Adds the given network connection to the queue of execution
    ///
    /// #### Parameters
    ///
    /// - `request`: network request for execution
    public void addToQueue(final ConnectionRequest request) {
        if (Display.isInitialized() && !Display.getInstance().isEdt()) {
            if ((!authorizerRegistered && request.getAuthorizer() == null)
                    || request.getAuthorizer() == RequestAuthorizer.NONE //NOPMD CompareObjectsWithEquals - opt-out singleton
                    || request.getRequestHeader("Authorization") != null) {
                // No authorizer can have a header for it: queued from here as it always
                // was, without a look at anything the EDT owns.
                addToQueue(request, false);
                return;
            }
            // An authorizer may have a header for this request, and authorizers are only
            // ever called on the event dispatch thread. The request is handed over to it
            // here and queued from there; nothing waits on this thread.
            // It is refused here, where somebody can hear of that.
            request.validateImpl();
            captureHeldTracer(request);
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    queueOnEdt(request);
                }
            });
            return;
        }
        queueOnEdt(request);
    }

    /// Queues a request the application asked for: on the event dispatch thread, or on the
    /// one thread there is before a display exists.
    private void queueOnEdt(ConnectionRequest request) {
        if (holdForAuthorizer(request)) {
            return;
        }
        addToQueue(request, false, request.captureAuthorization(true), true);
    }

    /// Asks the network tracer, on the thread that asked for a request, what that thread
    /// was doing, and keeps the answer for when the request is really queued: the thread
    /// that queues it then is not the one that asked.
    private void captureHeldTracer(ConnectionRequest request) {
        if (request.heldTracerCaptured) {
            // Already asked, by the thread that handed the request to the EDT.
            return;
        }
        request.heldTracerParent = null;
        request.heldTracerOwner = null;
        NetworkTracer tracer = getNetworkTracer();
        if (tracer != null) {
            try {
                request.heldTracerParent = tracer.requestQueued(request);
                request.heldTracerOwner = tracer;
                request.heldTracerCaptured = true;
            } catch (Throwable t) {
                Log.e(t);
            }
        }
    }

    /// Gives up a held request that was killed while it waited: nobody will send it, so
    /// whoever waits for it has to be told here.
    ///
    /// #### Returns
    ///
    /// true when the request was killed and has been given up
    private boolean abandonIfKilled(ConnectionRequest request) {
        if (!request.isKilled()) {
            return false;
        }
        request.heldTracerCaptured = false;
        request.heldTracerParent = null;
        request.heldTracerOwner = null;
        request.complete = true;
        authorizationAbandoned(request);
        return true;
    }

    /// Asks the request's authorizer, if it is a [RequestAuthorizer.Proactive], whether its
    /// credential has to be renewed before this request is sent, and keeps the request out
    /// of the queue until it has been.
    ///
    /// Nothing blocks here. The request is not handed to a network thread yet, so the
    /// renewal -- a request of its own -- has the queue to itself even with one network
    /// thread, and the held request is queued exactly once, from the renewal's completion.
    /// Whoever waits for the request waits on its completion, which has not happened.
    ///
    /// #### Returns
    ///
    /// true when the request was taken and will be queued later
    private boolean holdForAuthorizer(final ConnectionRequest request) {
        if (request == null) {
            return false;
        }
        if (request.heldBeforeSending) {
            // Queued again while it waits: it will be queued, once, when the wait ends.
            return true;
        }
        RequestAuthorizer.Proactive proactive = request.proactiveAuthorizer();
        if (proactive == null) {
            return false;
        }
        AsyncResource<Boolean> preparing;
        try {
            preparing = proactive.prepareAuthorization(request);
        } catch (RuntimeException err) {
            // An authorizer that throws must not take the request down with it.
            Log.e(err);
            preparing = null;
        }
        if (preparing == null || preparing.isDone()) {
            return false;
        }
        request.heldBeforeSending = true;
        final HeldAuthorization held = new HeldAuthorization(request);
        request.heldAuthorization = held;
        // The context of whoever asked, captured now: by the time the request is queued
        // this thread has moved on.
        captureHeldTracer(request);
        preparing.ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ready) {
                releaseHeld(held);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                releaseHeld(held);
            }
        });
        if (request.isKilled()) {
            releaseHeld(held);
        }
        return true;
    }

    /// The renewal callbacks hold this detachable reference, so a renewal that
    /// never finishes cannot retain a cancelled request and its listeners.
    static final class HeldAuthorization {
        private ConnectionRequest request;

        HeldAuthorization(ConnectionRequest request) {
            this.request = request;
        }
    }

    /// Queues a request [#holdForAuthorizer(ConnectionRequest)] took, once.
    private void releaseHeld(HeldAuthorization held) {
        ConnectionRequest request = held.request;
        if (request == null) {
            // Answered twice: a resource can complete and then fail in a listener of its own.
            return;
        }
        held.request = null;
        request.heldAuthorization = null;
        request.heldBeforeSending = false;
        if (abandonIfKilled(request)) {
            return;
        }
        // The renewal is done, so this is the header it produced.
        addToQueue(request, false, request.captureAuthorization(true), true);
    }

    /// Kills the given request and waits until the request is killed if it is
    /// being processed by one of the threads. This method must not be invoked from
    /// a network thread!
    ///
    /// #### Parameters
    ///
    /// - `request`
    public void killAndWait(final ConnectionRequest request) {
        request.kill();
        class KillWaitingClass implements Runnable {
            @Override
            public void run() {
                NetworkThread[] threads = networkThreads;
                for (int iter = 0; threads != null && iter < threads.length; iter++) {
                    NetworkThread busy = threads[iter];
                    if (busy != null && busy.currentRequest == request) { //NOPMD CompareObjectsWithEquals - this very request
                        synchronized (LOCK) {
                            while (busy.currentRequest == request) { //NOPMD CompareObjectsWithEquals - this very request
                                try {
                                    LOCK.wait(20);
                                } catch (InterruptedException ex) {
                                    ex.printStackTrace();
                                }
                            }
                        }
                    }
                }
            }
        }
        Display.getInstance().invokeAndBlock(new KillWaitingClass());
    }

    void kill9(final ConnectionRequest request) {
        if (request.isKilled()) {
            Runnable abandonHeld = new Runnable() {
                @Override
                public void run() {
                    if (request.isKilled() && request.heldAuthorization != null) {
                        releaseHeld(request.heldAuthorization);
                    }
                }
            };
            if (!Display.isInitialized() || Display.getInstance().isEdt()) {
                abandonHeld.run();
            } else {
                Display.getInstance().callSerially(abandonHeld);
            }
            synchronized (LOCK) {
                // Not up to the thread count, which can have been set since they started.
                NetworkThread[] threads = networkThreads;
                for (int iter = 0; threads != null && iter < threads.length; iter++) {
                    NetworkThread busy = threads[iter];
                    if (busy != null && busy.currentRequest == request) { //NOPMD CompareObjectsWithEquals - this very request
                        busy.interrupt();
                        busy.stopped = true;
                        busy.replacedAt = System.currentTimeMillis();
                        replaced.add(busy);
                        threads[iter] = createNetworkThread();
                        threads[iter].start();
                    }
                }
                LOCK.notifyAll();
            }
        }
    }

    /// Ends the tracer attempt in flight on `req`, if any, with the tracer that
    /// started it. Cleared first, so an attempt is ended exactly once however the
    /// tracer behaves.
    ///
    /// Only the thread that started the attempt ends it. Once a retry has
    /// re-queued the request, another worker may already have begun the NEXT
    /// attempt by the time this one reaches its finally, and that attempt is
    /// not this thread's to end.
    static void endTracerAttempt(ConnectionRequest req, Throwable failure) {
        Object attempt;
        NetworkTracer owner;
        synchronized (req) {
            attempt = req.tracerAttempt;
            owner = req.tracerOwner;
            if (attempt == null || owner == null
                    || req.tracerThread != Thread.currentThread()) { //NOPMD CompareObjectsWithEquals
                return;
            }
            // Publish the ended attempt atomically with clearing the active one.
            // An EDT retry must never observe a gap between the two states.
            req.tracerLastAttempt = attempt;
            req.tracerLastOwner = owner;
            req.tracerAttempt = null;
            req.tracerOwner = null;
            req.tracerThread = null;
        }
        try {
            // Only a status THIS attempt received: a reused request still holds
            // the last one's.
            owner.afterRequest(req, attempt,
                    req.tracerResponded ? req.getResponseCode() : -1, failure);
        } catch (Throwable t) {
            // Observation must never change a request's outcome.
            Log.e(t);
        }
    }

    /// Clears `req`'s tracer state on the EDT, after whatever this attempt already
    /// queued there, unless the request was queued again in the meantime.
    private static void scheduleTracerClear(final ConnectionRequest req, final int requeues) {
        if (!Display.isInitialized()) {
            synchronized (req) {
                if (req.tracerRequeues == requeues) {
                    clearTracerState(req);
                }
            }
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                synchronized (req) {
                    if (req.tracerRequeues == requeues) {
                        clearTracerState(req);
                    }
                }
            }
        });
    }

    /// Forgets every tracer object a finished request holds.
    static void clearTracerState(ConnectionRequest req) {
        synchronized (req) {
            req.tracerParent = null;
            req.tracerParentOwner = null;
            req.tracerParentChained = false;
            req.tracerLastAttempt = null;
            req.tracerLastOwner = null;
        }
    }

    /// Adds the given network connection to the queue of execution
    ///
    /// #### Parameters
    ///
    /// - `request`: network request for execution
    void addToQueue(@Async.Schedule ConnectionRequest request, boolean retry) {
        addToQueue(request, retry, null, false);
    }

    /// Queues a request. `captured` is the header the event dispatch thread decided on for
    /// a request the application queued, taken by the request only once the enqueue is
    /// accepted; `withAuthorization` is false for a retry, which keeps what it has.
    private void addToQueue(@Async.Schedule ConnectionRequest request, boolean retry,
            ConnectionRequest.CapturedAuthorization captured, boolean withAuthorization) {
        if (retry) {
            // A redirect or retry re-queues THIS request object while its current
            // attempt is still open on the worker that ran it. With more than one
            // network thread another worker can pick it up before that worker
            // reaches its finally and overwrite the attempt's state -- losing the
            // span and leaving its traceparent on the request. So the attempt ends
            // here, on the thread that ran it, before the request is visible to
            // anyone else.
            endTracerAttempt(request, null);
            synchronized (request) {
                request.tracerRequeues++;
                // A request queued with no context -- the usual case for a generated
                // client used outside Telemetry.run -- would start a NEW trace on every
                // attempt: a 302 and the 200 it led to, or a failure and the retry that
                // succeeded, came out as unrelated traces with separate sampling
                // decisions, and the logical request could not be followed. So the
                // attempt that just ended becomes the next one's parent: one trace,
                // one decision, each attempt still its own span. A request that WAS
                // queued inside an action keeps that action as every attempt's parent.
                // A parent some OTHER tracer captured is as good as none: the tracer
                // that ran this attempt will not use it (it only takes its own), and
                // keeping it blocked the chain, so every retry started a new root.
                // The attempt to continue from is the last one that ENDED -- or, when a
                // listener retries from the EDT before the network thread has finished
                // the attempt it is reacting to, that attempt, still in flight. Waiting
                // for "ended" alone lost the race on a fast EDT, and the retry started
                // an unrelated trace.
                Object previous = request.tracerAttempt != null
                        ? request.tracerAttempt : request.tracerLastAttempt;
                NetworkTracer previousOwner = request.tracerAttempt != null
                        ? request.tracerOwner : request.tracerLastOwner;
                if ((request.tracerParent == null || request.tracerParentChained
                        || request.tracerParentOwner != previousOwner) //NOPMD CompareObjectsWithEquals
                        && previous != null) {
                    request.tracerParent = previous;
                    request.tracerParentOwner = previousOwner;
                    request.tracerParentChained = true;
                }
            }
        }
        // Captured HERE, on the thread that asked for the request, so the span it
        // becomes is a child of what the app was doing at the time. A retry keeps
        // the context of the request it retries. Held in locals and stored only once
        // the enqueue is accepted below: re-adding a request that is already pending
        // is rejected as a duplicate, and storing first would re-parent the queued
        // one under whatever the rejected call was doing.
        NetworkTracer queuedBy = null;
        Object queuedParent = null;
        if (!retry) {
            if (request.heldTracerCaptured) {
                // Asked for when it was held for its authorizer, on the thread that asked.
                queuedParent = request.heldTracerParent;
                queuedBy = request.heldTracerOwner;
                request.heldTracerCaptured = false;
                request.heldTracerParent = null;
                request.heldTracerOwner = null;
            } else {
                NetworkTracer tracer = getNetworkTracer();
                if (tracer != null) {
                    try {
                        queuedParent = tracer.requestQueued(request);
                        queuedBy = tracer;
                    } catch (Throwable t) {
                        Log.e(t);
                    }
                }
            }
        }
        Util.getImplementation().addConnectionToQueue(request);
        if (!running) {
            start();
        }
        if (!autoDetected) {
            autoDetected = true;
            if (Util.getImplementation().shouldAutoDetectAccessPoint()) {
                AutoDetectAPN r = new AutoDetectAPN();
                r.setPost(false);
                r.setUrl(autoDetectURL);
                r.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
                addToQueue(r, false);
            }
        }
        request.validateImpl();
        ConnectionRequest inTheWay = null;
        NetworkThread itsThread = null;
        int attempt = 0;
        boolean tell = false;
        boolean dropped = false;
        boolean known = false;
        synchronized (LOCK) {
            int i = request.getPriority();
            if (!retry) {
                if (!request.isDuplicateSupported()) {
                    boolean underWay = false;
                    for (NetworkThread thread : networkThreads) {
                        ConnectionRequest current = thread.getCurrentRequest();
                        // It is under way, and its thread says when it is over.
                        known |= !request.complete && current == request; //NOPMD CompareObjectsWithEquals - this very request
                        underWay |= current != null && !current.retrying && !current.isOver() && current.equals(request);
                    }
                    int queued = pending.indexOf(request);
                    if (queued >= 0) {
                        Log.p("Duplicate entry in the queue: " + request.getClass().getName() + ": " + request);
                        dropped = true;
                        for (int iter = queued; iter < pending.size(); iter++) {
                            known |= pending.elementAt(iter) == request; //NOPMD CompareObjectsWithEquals - this very request
                        }
                    } else if (underWay) {
                        System.out.println("Duplicate entry detected");
                        dropped = true;
                    }
                }
            }
            if (!dropped && !retry) {
                synchronized (request) {
                    request.tracerParent = queuedParent;
                    request.tracerParentOwner = queuedBy;
                    // A fresh enqueue is a new logical request, not a retry of the last.
                    // It advances the generation too: a cleanup the previous run queued
                    // on the EDT would otherwise still match, and clear the parent this
                    // enqueue just captured -- a listener can reuse a finished request
                    // with addToQueue before that cleanup runs.
                    request.tracerRequeues++;
                    request.tracerParentChained = false;
                    request.tracerLastAttempt = null;
                    request.tracerLastOwner = null;
                }
                // And nothing of the last run's dealings with its authorizer: a request the
                // application queues again gets its one renewal again. A retry mark the last
                // run left unread goes too -- with nobody waiting on that run it was never
                // consumed, and the first waiter of this one would take a completed request
                // for one still being retried and wait for good.
                request.resetAuthorization();
                // The header the EDT captured, handed over with the request. Internal
                // requests queued without one -- the access point probe -- carry none.
                request.setCapturedAuthorization(withAuthorization ? captured : null);
                request.retrying = false;
            } else if (retry) {
                i = ConnectionRequest.PRIORITY_HIGH;
            }
            switch (dropped ? DROPPED : i) {
                case DROPPED:
                    break;
                case ConnectionRequest.PRIORITY_CRITICAL:
                    pending.insertElementAt(request, 0);
                    itsThread = networkThreads[0];
                    ConnectionRequest currentRequest = itsThread.getCurrentRequest();
                    if (currentRequest != null && currentRequest.getPriority() < ConnectionRequest.PRIORITY_CRITICAL) {
                        if (currentRequest.isPausable()) {
                            currentRequest.pause();
                            pending.insertElementAt(currentRequest, 1);
                        } else {
                            inTheWay = currentRequest;
                            attempt = inTheWay.getId();
                            tell = inTheWay.claimEnd();
                        }
                    }
                    break;
                case ConnectionRequest.PRIORITY_HIGH:
                case ConnectionRequest.PRIORITY_NORMAL:
                case ConnectionRequest.PRIORITY_LOW:
                case ConnectionRequest.PRIORITY_REDUNDANT:
                    addSortedToQueue(request, i);
                    break;
                default:
                    addSortedToQueue(request, i);
                    break;
            }
            LOCK.notifyAll();
        }
        if (inTheWay != null) {
            end(itsThread, inTheWay, attempt, tell, "The request was ended by an urgent one");
        }
        if (dropped && !known) {
            // Whoever waits for it would wait for good.
            giveUp(request);
        }
    }

    /// Returns the timeout duration
    ///
    /// #### Returns
    ///
    /// timeout in milliseconds
    public int getTimeout() {
        return timeout;
    }

    /// Sets the timeout in milliseconds for network connections, a timeout may be "faked"
    /// for platforms that don't support the notion of a timeout
    ///
    /// #### Parameters
    ///
    /// - `t`: the timeout duration
    public void setTimeout(int t) {
        if (Util.getImplementation().isTimeoutSupported()) {
            Util.getImplementation().setTimeout(t);
        } else {
            timeout = t;
        }
    }

    /// Adds a generic listener to a network error. With the `modernDefaults` build hint, which new projects
    /// have, it hears what the request did not handle itself. Without it, it is invoked before the
    /// exception is propagated to the request.
    /// Note that this handles also server error codes by default! You can change this default behavior setting to false
    /// ConnectionRequest.setHandleErrorCodesInGlobalErrorHandler(boolean).
    /// Consume the event in order to prevent it from propagating further.
    ///
    /// #### Parameters
    ///
    /// - `e`: callback will be invoked with the Exception as the source object
    public void addErrorListener(ActionListener<NetworkEvent> e) {
        synchronized (LOCK) {
            if (errorListeners == null) {
                errorListeners = new EventDispatcher();
                errorListeners.setBlocking(true);
            }
            errorListeners.addListener(e);
        }
    }

    /// Removes the given error listener
    ///
    /// #### Parameters
    ///
    /// - `e`: callback to remove
    public void removeErrorListener(ActionListener<NetworkEvent> e) {
        if (errorListeners == null) {
            return;
        }

        errorListeners.removeListener(e);
    }

    /// Adds a listener to be notified when progress updates
    ///
    /// #### Parameters
    ///
    /// - `al`: action listener
    public void addProgressListener(ActionListener<NetworkEvent> al) {
        // Another thread may be removing the last one, and the dispatcher with it.
        synchronized (LOCK) {
            if (progressListeners == null) {
                progressListeners = new EventDispatcher();
                progressListeners.setBlocking(false);
            }
            progressListeners.addListener(al);
        }
    }

    /// Adds a listener to be notified when progress updates
    ///
    /// #### Parameters
    ///
    /// - `al`: action listener
    public void removeProgressListener(ActionListener<NetworkEvent> al) {
        synchronized (LOCK) {
            if (progressListeners == null) {
                return;
            }
            progressListeners.removeListener(al);
            Collection v = progressListeners.getListenerCollection();
            if (v == null || v.isEmpty()) {
                progressListeners = null;
            }
        }
    }

    /// Makes sure the given class (subclass of ConnectionRequest) is always assigned
    /// to the given thread number. This is useful for a case of an application that wants
    /// all background downloads to occur on one thread so it doesn't tie up the main
    /// network thread (but doesn't stop like a low priority request would).
    ///
    /// #### Parameters
    ///
    /// - `requestType`: the class of the specific connection request
    ///
    /// - `offset`: the offset of the thread starting from 0 and smaller than thread count
    public void assignToThread(Class requestType, int offset) {
        threadAssignements.put(requestType.getName(), Integer.valueOf(offset));
    }

    /// This method returns all pending ConnectioRequest connections.
    ///
    /// #### Returns
    ///
    /// the queue elements
    public Enumeration enumurateQueue() {
        Vector elements = new Vector();
        synchronized (LOCK) {
            Enumeration e = pending.elements();
            while (e.hasMoreElements()) {
                elements.addElement(e.nextElement());
            }
        }
        return elements.elements();
    }

    /// Indicates that the network queue is idle
    ///
    /// #### Returns
    ///
    /// true if no network activity is in progress or pending
    public boolean isQueueIdle() {
        return pending == null ||
                networkThreads == null ||
                networkThreads[0] == null ||
                (pending.isEmpty() && networkThreads[0].getCurrentRequest() == null);
    }

    /// Indicates whether looking up an access point is supported by this device
    ///
    /// #### Returns
    ///
    /// true if access point lookup is supported
    public boolean isAPSupported() {
        return Util.getImplementation().isAPSupported();
    }

    /// Returns the ids of the access points available if supported
    ///
    /// #### Returns
    ///
    /// ids of access points
    public String[] getAPIds() {
        return Util.getImplementation().getAPIds();
    }

    /// Returns the type of the access point
    ///
    /// #### Parameters
    ///
    /// - `id`: access point id
    ///
    /// #### Returns
    ///
    /// one of the supported access point types from network manager
    public int getAPType(String id) {
        return Util.getImplementation().getAPType(id);
    }

    /// Returns the user displayable name for the given access point
    ///
    /// #### Parameters
    ///
    /// - `id`: the id of the access point
    ///
    /// #### Returns
    ///
    /// the name of the access point
    public String getAPName(String id) {
        return Util.getImplementation().getAPName(id);
    }

    /// Returns the id of the current access point
    ///
    /// #### Returns
    ///
    /// id of the current access point
    public String getCurrentAccessPoint() {
        return Util.getImplementation().getCurrentAccessPoint();
    }

    /// Returns the id of the current access point
    ///
    /// #### Parameters
    ///
    /// - `id`: id of the current access point
    public void setCurrentAccessPoint(String id) {
        Util.getImplementation().setCurrentAccessPoint(id);
    }

    /// Indicates whether the current platform supports best-effort VPN detection.
    ///
    /// #### Returns
    ///
    /// `true` if `#isVPNActive()` is implemented on this platform.
    public boolean isVPNDetectionSupported() {
        return Util.getImplementation().isVPNDetectionSupported();
    }

    /// Best-effort check for whether a VPN appears to be active.
    ///
    /// This value should be treated as advisory only. Platform APIs and
    /// interface-name heuristics can miss some VPN configurations and may also
    /// report non-VPN tunnels as VPNs.
    ///
    /// #### Returns
    ///
    /// `true` if a VPN appears to be active on the current connection.
    public boolean isVPNActive() {
        return Util.getImplementation().isVPNActive();
    }

    /// Returns the device's currently active network type, one of the
    /// `NETWORK_TYPE_*` constants. Returns `NETWORK_TYPE_NONE` when there is
    /// no connectivity. Distinct from `getAPType` which describes a configured
    /// access point rather than the active data path.
    public int getCurrentNetworkType() {
        return Display.getInstance()
                .getNetworkTypePlatform().getCurrentNetworkType();
    }

    /// Fast best-effort connectivity check. Returns `false` only when the
    /// platform reports `NETWORK_TYPE_NONE`; all other states (WiFi,
    /// cellular, ethernet, VPN-only, or "other") return `true`. Avoids the
    /// HTTP probe that `getInstance().assignToThread(...)` performs against
    /// `autoDetectURL` so the check is suitable to call from the EDT.
    ///
    /// Apps that need a stronger "can I reach my server" guarantee should
    /// still fire a real `ConnectionRequest`; this method only reports
    /// whether the device has *any* usable network interface up.
    public boolean isConnected() {
        return getCurrentNetworkType() != NETWORK_TYPE_NONE;
    }

    /// Issues a blocking HTTP HEAD request to `url` and returns whether the
    /// server responded within `timeoutMillis`. Any response - including 4xx
    /// or 5xx - is treated as a successful ping (the network round-trip
    /// completed). Only socket errors, DNS failures, and timeouts return
    /// false.
    ///
    /// Use this for reachability probes against a known endpoint when
    /// [#isConnected] (a fast device-side network-type check) isn't strong
    /// enough. Must not be invoked from the EDT.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL to probe; typically a small static endpoint
    ///
    /// - `timeoutMillis`: maximum time to wait for the request to complete; pass
    /// 0 to use the connection's default timeout
    ///
    /// #### Returns
    ///
    /// true if the server responded, false on timeout, DNS, or socket error
    public boolean ping(String url, int timeoutMillis) {
        if (url == null) {
            throw new IllegalArgumentException("url is null");
        }
        ConnectionRequest cr = new ConnectionRequest();
        cr.setUrl(url);
        cr.setPost(false);
        cr.setHttpMethod("HEAD");
        cr.setFailSilently(true);
        cr.setReadResponseForErrors(false);
        if (timeoutMillis > 0) {
            cr.setTimeout(timeoutMillis);
            cr.setReadTimeout(timeoutMillis);
        }
        addToQueueAndWait(cr);
        return cr.getResponseCode() > 0;
    }

    /// Registers `l` to be notified when the device's active network type
    /// changes (WiFi <-> Cellular <-> None <-> ...). The listener is invoked
    /// on the EDT. Safe to call multiple times with the same listener; only
    /// the first registration takes effect.
    ///
    /// On platforms where network change events are unavailable the listener
    /// is still installed but never fires; `getCurrentNetworkType()` should
    /// be polled instead.
    public void addNetworkTypeListener(NetworkTypeListener l) {
        synchronized (LOCK) {
            if (networkTypeListeners == null) {
                networkTypeListeners = new EventDispatcher();
                networkTypeListeners.setBlocking(false);
                Display.getInstance()
                        .getNetworkTypePlatform().install(this);
                lastNetworkType = getCurrentNetworkType();
                lastVpnActive = isVPNActive();
            }
            if (!containsListener(networkTypeListeners, l)) {
                networkTypeListeners.addListener(l);
            }
        }
    }

    /// Removes a listener previously registered with
    /// `addNetworkTypeListener(NetworkTypeListener)`. If the last listener is
    /// removed the platform watcher is torn down too.
    public void removeNetworkTypeListener(NetworkTypeListener l) {
        synchronized (LOCK) {
            if (networkTypeListeners == null) {
                return;
            }
            networkTypeListeners.removeListener(l);
            Collection v = networkTypeListeners.getListenerCollection();
            if (v == null || v.isEmpty()) {
                Display.getInstance()
                        .getNetworkTypePlatform().uninstall(this);
                networkTypeListeners = null;
            }
        }
    }

    private boolean containsListener(EventDispatcher d, Object l) {
        Collection v = d.getListenerCollection();
        return v != null && v.contains(l);
    }

    /// Internal: invoked by platform implementations to deliver a network
    /// type change event. Public so platform code in other packages can call
    /// it; not intended for application use.
    public void fireNetworkTypeChange(int newType, boolean vpnActive) {
        EventDispatcher d;
        int oldType;
        boolean fire;
        synchronized (LOCK) {
            d = networkTypeListeners;
            oldType = lastNetworkType;
            fire = d != null && (oldType != newType || lastVpnActive != vpnActive);
            lastNetworkType = newType;
            lastVpnActive = vpnActive;
        }
        if (fire) {
            Collection listeners = d.getListenerCollection();
            if (listeners == null) {
                return;
            }
            Object[] arr = listeners.toArray();
            for (Object o : arr) {
                if (o instanceof NetworkTypeListener) {
                    ((NetworkTypeListener) o)
                            .onNetworkTypeChanged(oldType, newType, vpnActive);
                }
            }
        }
    }

    class NetworkThread implements Runnable {
        boolean stopped = false;
        /// When another took its place.
        private long replacedAt;
        /// Whether somebody said that the current request is over.
        private final AtomicBoolean over = new AtomicBoolean();
        private ConnectionRequest currentRequest;
        private Thread threadInstance;

        public NetworkThread() {
        }

        public ConnectionRequest getCurrentRequest() {
            return currentRequest;
        }

        public void join() {
            try {
                Thread t = threadInstance;
                if (t != null) {
                    t.join();
                }
            } catch (InterruptedException ex) {
                ex.printStackTrace();
            }
        }

        public void start() {
            Util.getImplementation().startThread("Network Thread", this);
        }

        public void interrupt() {
            if (threadInstance != null) {
                threadInstance.interrupt();
            }
        }

        public Thread getThreadInstance() {
            return threadInstance;
        }

        /// Waits until the listeners of a request that is being ended were told that. With
        /// its completion out before, it could be queued again and run, and they
        /// would hear of the old end while the new attempt is under way. Not for
        /// good: a listener may wait for something itself.
        private void awaitEnd(ConnectionRequest req) {
            long until = System.currentTimeMillis() + GRACE;
            synchronized (LOCK) {
                long left = GRACE;
                while (req.isEnding() && left > 0) {
                    try {
                        LOCK.wait(left);
                    } catch (InterruptedException ended) {
                        // By the kill that this waits for, or a stop: the time still counts.
                        Log.p("Interrupted at the end of a request", Log.DEBUG);
                    }
                    left = until - System.currentTimeMillis();
                }
            }
        }

        private void runCurrentRequest(@Async.Execute ConnectionRequest req) {
            int frameRate = -1;
            boolean requestWasCompleted = true;
            // What failed the attempt, for the tracer. Both catches below handle the
            // failure and do not rethrow, so the finally is the one place that sees
            // every ending.
            Throwable failure = null;
            // How many times the request had been re-queued when this attempt
            // began; compared in the finally to learn whether it was the last.
            int requeuesBefore = req.tracerRequeues;
            // Default this to true because if, for some reason an exception is thrown
            // before calling performOperationComplete(), then the request
            // won't be retried.
            try {
                // for higher priority tasks increase the thread priority, for lower
                // prioirty tasks decrease it. In critical priority reduce the Codename One
                // rendering thread speed for even faster download
                switch (req.getPriority()) {
                    case ConnectionRequest.PRIORITY_CRITICAL:
                        frameRate = Display.getInstance().getFrameRate();
                        Display.getInstance().setFramerate(4);
                        Thread.currentThread().setPriority(Thread.MAX_PRIORITY - 1);
                        break;
                    case ConnectionRequest.PRIORITY_HIGH:
                        Thread.currentThread().setPriority(Thread.NORM_PRIORITY + 2);
                        break;
                    case ConnectionRequest.PRIORITY_NORMAL:
                        break;
                    case ConnectionRequest.PRIORITY_LOW:
                        Thread.currentThread().setPriority(Thread.MIN_PRIORITY + 2);
                        break;
                    case ConnectionRequest.PRIORITY_REDUNDANT:
                        Thread.currentThread().setPriority(Thread.MIN_PRIORITY);
                        break;
                    default:
                        break;
                }

                // progressListeners might be made null by a separate thread
                EventDispatcher initListeners = progressListeners;
                if (initListeners != null) {
                    initListeners.fireActionEvent(new NetworkEvent(req, NetworkEvent.PROGRESS_TYPE_INITIALIZING));
                }
                if (req.getShowOnInit() != null) {
                    req.getShowOnInit().showModeless();
                }

                requestWasCompleted = req.performOperationComplete();
            } catch (IOException e) {
                failure = e;
                // Ended HERE, with the failure, before any handler runs: a handler
                // that retries re-queues the request, and ending the attempt at
                // that point has no failure to report, so the span came out with
                // neither a response nor an error.
                endTracerAttempt(req, e);
                if (!req.isFailSilently()) {
                    if (req.claimFailure() && (ConnectionRequest.isAskedFirst() || !handleException(req, e))) {
                        req.handleIOException(e);
                    }
                } else {
                    // for the record
                    Log.e(e);
                    req.failedSilently(e);
                }
            } catch (RuntimeException er) {
                failure = er;
                endTracerAttempt(req, er);
                if (!req.isFailSilently()) {
                    if (req.claimFailure() && (ConnectionRequest.isAskedFirst() || !handleException(req, er))) {
                        req.handleRuntimeException(er);
                    }
                } else {
                    // for the record
                    Log.e(er);
                    req.failedSilently(er);
                }
            } finally {
                Thread.currentThread().setPriority(Thread.NORM_PRIORITY);
                if (frameRate > -1) {
                    Display.getInstance().setFramerate(frameRate);
                }
                awaitEnd(req);
                if (requestWasCompleted) {
                    req.complete = true;
                }
                endTracerAttempt(req, failure);
                // Any tracer field, the owners included: a request queued outside an
                // action holds only tracerParentOwner, and that alone pins the whole
                // telemetry installation.
                boolean clearTracer;
                synchronized (req) {
                    clearTracer = req.tracerRequeues == requeuesBefore && !req.authorizationPending
                            && (req.tracerParent != null || req.tracerLastAttempt != null
                            || req.tracerParentOwner != null || req.tracerLastOwner != null);
                }
                if (clearTracer) {
                    // Nothing queued this request again YET. Its tracer state has
                    // to go once it is done -- the parent and the last attempt are
                    // the tracer's own objects, a span and through it the whole
                    // installation, and a request an app keeps for reuse held them
                    // for as long as it lived. But not from here: an exception or
                    // response-code listener runs LATER, on the EDT, and may still
                    // call retry(), which needs the last attempt to continue its
                    // trace. So the clear is queued on the EDT behind those
                    // listener callbacks, and skipped if one of them retried.
                    scheduleTracerClear(req, requeuesBefore);
                }
                NetworkGuard guard = getNetworkGuard();
                if (guard != null && req.hasGuardResponse()) {
                    try {
                        guard.afterResponse(req, req.getResponseCode(), req.getGuardHeaders());
                    } catch (Throwable t) {
                        // A guard's bookkeeping must never turn a completed
                        // request into a failed one.
                        Log.e(t);
                    }
                }
                // Read once into a local. A listener removed from the EDT --
                // which is where postResponse() runs, queued while this thread
                // was still finishing the request -- can null the field between
                // the check and the dispatch, and the NullPointerException that
                // followed would escape NetworkThread.run() and kill the only
                // network worker. Same reasoning as fireProgressEvent.
                EventDispatcher completionListeners = progressListeners;
                if (completionListeners != null && !over.getAndSet(true)) {
                    // A failure that the request handled by itself, or that an error listener consumed,
                    // is news to whoever waits for it.
                    completionListeners.fireActionEvent(failure instanceof Exception
                            && !req.isFailSilently() && ConnectionRequest.isAskedFirst()
                            ? NetworkEvent.completedWith(req, (Exception) failure)
                            : new NetworkEvent(req, NetworkEvent.PROGRESS_TYPE_COMPLETED));
                }
                // Read once: a renewal that answers at once clears it again below.
                boolean heldForAuthorizer = req.authorizationPending;
                if (heldForAuthorizer) {
                    // A 401 is being held for the request's authorizer. Queued here, behind
                    // the completion event just fired, and not from the request itself: the
                    // renewal may finish at once and queue the request again, and whoever
                    // waits must have read this attempt's completion as "retrying" before
                    // the next attempt can end.
                    final ConnectionRequest held = req;
                    if (Display.isInitialized()) {
                        Display.getInstance().callSerially(new Runnable() {
                            @Override
                            public void run() {
                                held.renewAuthorization();
                            }
                        });
                    } else {
                        held.renewAuthorization();
                    }
                }
                if (req.getDisposeOnCompletion() != null && !req.isRedirecting()
                        && !heldForAuthorizer) {
                    disposeDialog(req);
                }
            }
        }

        /// Whether the class of a request belongs to another thread. An offset beyond
        /// the threads there are binds nobody.
        private boolean isOfAnother(Object request, NetworkThread[] workers) {
            Integer offset = (Integer) threadAssignements.get(request.getClass().getName());
            return offset != null && workers != null && offset.intValue() >= 0 && offset.intValue() < workers.length
                    && workers[offset.intValue()] != this; //NOPMD CompareObjectsWithEquals
        }

        /// The first pending request that is not assigned to another worker, and that
        /// no OTHER worker is running, or -1. A listener
        /// that calls retry() on the EDT queues the request while the worker
        /// that ran the attempt is still finishing it; with more than one network
        /// thread a second worker took it at once and the same request object ran
        /// on two threads, sharing its connection, streams, response code and
        /// tracer attempt -- the first attempt's span was overwritten and lost.
        /// Called with LOCK held.
        private int nextRunnableIndex() {
            NetworkThread[] workers = networkThreads;
            int size = pending.size();
            for (int i = 0; i < size; i++) {
                Object candidate = pending.elementAt(i);
                boolean busy = isOfAnother(candidate, workers);
                if (workers != null) {
                    for (NetworkThread w : workers) {
                        if (w != null && w != this && w.currentRequest == candidate) { //NOPMD CompareObjectsWithEquals
                            busy = true;
                            break;
                        }
                    }
                }
                if (!busy) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public void run() {
            threadInstance = Thread.currentThread();
            try {
                runLoop();
            } finally {
                // A worker that leaves abnormally (an override throwing outside
                // runCurrentRequest's catch) must not keep naming its request:
                // nextRunnableIndex() would treat a retry of it as busy forever.
                synchronized (LOCK) {
                    currentRequest = null;
                    replaced.remove(this);
                    LOCK.notifyAll();
                }
            }
        }

        private void runLoop() {
            while (running && !stopped) {
                if (!pending.isEmpty()) {
                    ConnectionRequest dropped = null;
                    // the synchronization here isn't essential, only for good measure
                    synchronized (LOCK) {
                        //double lock to prevent a potential exception
                        if (pending.isEmpty()) {
                            continue;
                        }
                        int next = nextRunnableIndex();
                        if (next < 0) {
                            // Everything pending belongs to another worker, or is a
                            // request one is still running: a retry or redirect queued from the
                            // EDT before that worker finished the attempt. Wait
                            // for it; the worker notifies when it lets go.
                            try {
                                LOCK.wait(20);
                            } catch (InterruptedException ex) {
                                ex.printStackTrace();
                            }
                            continue;
                        }
                        currentRequest = (ConnectionRequest) pending.elementAt(next);
                        pending.removeElementAt(next);
                        if (currentRequest.isKilled()) {
                            // Killed while it waited: runCurrentRequest, whose
                            // finally forgets the tracer state addToQueue
                            // captured, never runs -- so forget it here, or a
                            // request the app keeps holds the parent span and
                            // through it the whole telemetry installation. And
                            // let go of the request itself: the worker would
                            // otherwise hold it as currentRequest until the
                            // next one arrives.
                            scheduleTracerClear(currentRequest, currentRequest.tracerRequeues);
                            dropped = currentRequest;
                            currentRequest = null;
                            LOCK.notifyAll();
                        } else {
                            // With the lock held: from here on it can be given up.
                            over.set(false);
                            currentRequest.prepare();
                            currentRequest.setId(nextConnectionId++);
                            if (nextConnectionId > 2000000000) {
                                nextConnectionId = 1;
                            }
                        }
                    }
                    if (dropped != null) {
                        // Whoever waits for it would wait for good.
                        giveUp(dropped);
                        continue;
                    }
                    if (userHeaders != null && currentRequest.shouldApplyDefaultHeaders()) {
                        Enumeration e = userHeaders.keys();
                        while (e.hasMoreElements()) {
                            String key = (String) e.nextElement();
                            String value = (String) userHeaders.get(key);
                            currentRequest.addRequestHeaderDontRepleace(key, value);
                        }
                    }
                    runCurrentRequest(currentRequest);

                    // wakeup threads waiting for the completion of this network operation
                    synchronized (LOCK) {
                        currentRequest = null;
                        LOCK.notifyAll();
                    }
                } else {
                    synchronized (LOCK) {
                        try {
                            // prevent waiting when there is still a pending request
                            // this can occur with a race condition since the synchronize
                            // scope is limited to prevent blocking on add...
                            while (pending.isEmpty() && running && !stopped) {
                                LOCK.wait();
                            }
                        } catch (InterruptedException ex) {
                            ex.printStackTrace();
                        }
                    }
                }
            }
        }
    }

    class AutoDetectAPN extends ConnectionRequest {
        private Vector aps = null;
        private int currentAP;

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            retryWithDifferentAPN();
        }

        @Override
        protected void handleException(Exception err) {
            retryWithDifferentAPN();
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            String s = Util.readToString(input);
            if (!"hi".equals(s)) {
                retryWithDifferentAPN();
            }
        }

        private String nextAP() {
            if (aps == null) {
                aps = new Vector();
                String[] ids = getAPIds();
                int idlen = ids.length;
                for (int iter = 0; iter < idlen; iter++) {
                    int t = getAPType(ids[iter]);
                    if (t == ACCESS_POINT_TYPE_WLAN) {
                        aps.insertElementAt(ids[iter], 0);
                    } else {
                        if (t == ACCESS_POINT_TYPE_CORPORATE || t == ACCESS_POINT_TYPE_NETWORK3G) {
                            aps.addElement(ids[iter]);
                        }
                    }
                }

                // add all the 2G networks at the end
                for (int iter = 0; iter < idlen; iter++) {
                    int t = getAPType(ids[iter]);
                    if (t == ACCESS_POINT_TYPE_NETWORK2G) {
                        aps.addElement(ids[iter]);
                    }
                }
            }
            if (currentAP >= aps.size()) {
                return null;
            }
            String s = (String) aps.elementAt(currentAP);
            currentAP++;
            return s;
        }

        private void retryWithDifferentAPN() {
            String n = nextAP();
            if (n == null) {
                return;
            }
            setCurrentAccessPoint(n);
            AutoDetectAPN r = new AutoDetectAPN();
            r.setPost(false);
            r.currentAP = currentAP;
            r.aps = aps;
            r.setUrl(autoDetectURL);
            r.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
            addToQueue(r);
        }

        @Override
        public boolean equals(Object o) {
            return this == o;
        }

        @Override
        public int hashCode() {
            int result = super.hashCode();
            result = 31 * result + (aps != null ? aps.hashCode() : 0);
            result = 31 * result + currentAP;
            return result;
        }
    }
}
