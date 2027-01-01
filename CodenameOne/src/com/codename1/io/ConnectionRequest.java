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

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.impl.HandlesSilentFailure;
import com.codename1.l10n.ParseException;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Image;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import com.codename1.util.CallbackAdapter;
import com.codename1.util.CallbackDispatcher;
import com.codename1.util.FailureCallback;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// This class represents a connection object in the form of a request response
/// typically common for HTTP/HTTPS connections. A connection request is added to
/// the `com.codename1.io.NetworkManager` for processing in a queue on one of the
/// network threads. You can read more about networking in Codename One `here`
///
/// The sample
/// code below fetches a page of data from the nestoria housing listing API.
///
/// You can see instructions on how to display the data in the `com.codename1.components.InfiniteScrollAdapter`
/// class. You can read more about networking in Codename One `here`.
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
public class ConnectionRequest implements IOProgressListener {

    /// A critical priority request will "push" through the queue to the highest point
    /// regardless of anything else and ignoring anything that is not in itself of
    /// critical priority.
    /// A critical priority will stop any none critical connection in progress
    public static final byte PRIORITY_CRITICAL = (byte) 100;

    /// A high priority request is the second highest level, it will act exactly like
    /// a critical priority with one difference. It doesn't block another incoming high priority
    /// request. E.g. if a high priority request
    public static final byte PRIORITY_HIGH = (byte) 80;

    /// Normal priority executes as usual on the queue
    public static final byte PRIORITY_NORMAL = (byte) 50;

    /// Low priority requests are mostly background tasks that should still be accomplished though
    public static final byte PRIORITY_LOW = (byte) 30;

    /// Redundant elements can be discarded from the queue when paused
    public static final byte PRIORITY_REDUNDANT = (byte) 0;
    /// The default value for the cacheMode property see `#getCacheMode()`
    private static CachingMode defaultCacheMode = CachingMode.OFF;
    private static String defaultUserAgent = null;
    private static boolean defaultFollowRedirects = true;
    private static boolean readResponseForErrorsDefault = true;
    private static boolean cookiesEnabledDefault = true;
    /// When set to true (the default), the global error handler in
    /// `NetworkManager` should receive errors for response code as well
    private static boolean handleErrorCodesInGlobalErrorHandler = true;
    /// Workaround for https://bugs.php.net/bug.php?id=65633 allowing developers to
    /// customize the name of the cookie header to Cookie
    private static String cookieHeader = "cookie";
    @SuppressWarnings("PMD.AvoidUsingVolatile") // Publishes completion to synchronous waiting threads.
    volatile boolean complete;
    boolean retrying;
    /// Connection ID.  Can be used for callbacks from native layer.
    private int id;
    /// There are 5 caching modes:
    ///
    /// - `OFF` is the default, meaning no caching.
    ///
    /// - `SMART` means all get requests are cached intelligently and caching is "mostly" seamless.
    ///
    /// - `MANUAL` means that the developer is responsible for the actual caching but the system will not do a
    /// request on a resource that's already "fresh".
    ///
    /// - `OFFLINE` will fetch data from the cache and wont try to go to the server. It will generate a 404 error
    /// if data isn't available.
    ///
    /// - `OFFLINE_FIRST` works the same way as offline but if data isn't available locally it will try to
    /// connect to the server.
    private CachingMode cacheMode = defaultCacheMode;
    private EventDispatcher actionListeners;
    private byte priority = PRIORITY_NORMAL;
    private long timeSinceLastUpdate;
    private LinkedHashMap requestArguments;
    private boolean post = true;
    private String contentType = "application/x-www-form-urlencoded; charset=UTF-8";
    private String userAgent = getDefaultUserAgent();
    private String url;
    private boolean writeRequest;
    private boolean readRequest = true;
    private boolean paused;
    @SuppressWarnings("PMD.AvoidUsingVolatile") // Cancellation is observed by the EDT and network threads.
    private volatile boolean killed = false;
    /// Whether somebody has the outcome of this attempt, its answer or its failure:
    /// the thread that watches for timeouts can be just too late. Only a request that
    /// does not fail silently can hear of a failure after its answer, when the
    /// connection fails to close.
    private final AtomicInteger told = new AtomicInteger(OPEN);
    /// Whether that was its answer.
    private final AtomicBoolean answered = new AtomicBoolean();
    /// The values of `told`. The network manager says that it is about to end the
    /// request, see [#claimEnd], and then that everybody heard of it.
    private static final int OPEN = 0;
    private static final int TOLD = 1;
    private static final int ENDING = 2;
    private static final int ENDED = 3;
    /// Whether the exception listeners have the failure that a handler is told of now.
    private boolean listenersTold;
    private boolean followRedirects = defaultFollowRedirects;
    private int timeout = -1;
    private int readTimeout = -1;
    private InputStream input;
    private OutputStream output;
    private int progress = NetworkEvent.PROGRESS_TYPE_OUTPUT;
    private int contentLength = -1;
    private boolean duplicateSupported = true;
    private EventDispatcher responseCodeListeners;
    private EventDispatcher exceptionListeners;
    private Hashtable userHeaders;
    private Dialog showOnInit;
    private Dialog disposeOnCompletion;
    private byte[] data;
    private int responseCode;
    private String responseErrorMessge;
    private String httpMethod;
    private int silentRetryCount = 0;
    private boolean failSilently;
    private boolean readResponseForErrors = readResponseForErrorsDefault;
    private String responseContentType;
    private boolean redirecting;
    /// The authorizer given to this request, or null to use the default one for its URL.
    private RequestAuthorizer authorizer;
    /// Whose header the attempt in flight carries, and what it was. Null when the attempt was
    /// sent without an authorizer's header, which is also what makes a 401 nobody's to renew.
    private RequestAuthorizer attachedAuthorizer;
    private String attachedAuthorization;
    /// Where this request stands with its authorizer: [#AUTHORIZATION_FIRST] until a 401 is
    /// held, then one of the other two for the single attempt that follows.
    private int authorizationAttempt;
    /// The header the service refused, sent again by the attempt that delivers the refusal.
    private String refusedAuthorization;
    /// What the event dispatch thread decided about this request's header when it queued or
    /// released it: an immutable value, handed over with the request. The network thread
    /// reads this and never calls the authorizer, whose state belongs to the EDT.
    private CapturedAuthorization capturedAuthorization;
    /// True from the moment a 401 is held until the request is queued again or given up.
    boolean authorizationPending;
    /// Whether the request is being kept out of the queue while its authorizer renews a
    /// credential that is about to expire; see [RequestAuthorizer.Proactive].
    boolean heldBeforeSending;
    NetworkManager.HeldAuthorization heldAuthorization;
    /// What the network tracer answered when a held request was first asked to be queued,
    /// kept for when it really is: the thread that queues it then is not the one that asked.
    Object heldTracerParent;
    NetworkTracer heldTracerOwner;
    boolean heldTracerCaptured;
    private static final int AUTHORIZATION_FIRST = 0;
    private static final int AUTHORIZATION_RENEWED = 1;
    private static final int AUTHORIZATION_REFUSED = 2;
    private boolean cookiesEnabled = cookiesEnabledDefault;
    private int chunkedStreamingLen = -1;
    private Exception failureException;
    private int failureErrorCode;
    private String destinationFile;
    private String destinationStorage;
    private SSLCertificate[] sslCertificates;
    private boolean checkSSLCertificates;

    /// Set when a [NetworkGuard] rejected this request's certificate chain, so the failure can be
    /// rethrown as itself instead of surfacing as a generic connection error (or, worse, as a
    /// successful empty response).
    private IOException pinFailure;

    /// Whether to ask the platform for the richer certificate details that include public-key
    /// digests. Off unless a guard says this host is pinned, so every existing caller keeps
    /// receiving byte-identical data from [#getSSLCertificates()].
    private boolean collectPublicKeyDigests;
    /// A flag that turns off checking for invalid certificates.
    private boolean insecure;
    private String clientCertificateChain;
    private com.codename1.security.PrivateKey clientCertificateKey;
    /// The request body can be used instead of arguments to pass JSON data to a restful request,
    /// it can't be used in a get request and will fail if you have arguments
    private String requestBody;
    /// The request body can be used instead of arguments to pass JSON data to a restful request.  It
    /// can't be used in a get request and will fail if you have arguments.
    private Data requestBodyData;
    // Flag to indicate if the contentType was explicitly set for this
    // request
    private boolean contentTypeSetExplicitly;
    private Object _connection;

    /// What the [NetworkTracer] returned when this request was queued: the context
    /// its spans are children of. Kept across retries, which are the same request.
    ///
    /// The tracer fields are per REQUEST OBJECT, like every other field of one
    /// execution here -- the URL, the response code, the streams, the guard's
    /// capture. The same instance queued to run twice at once (duplicates are
    /// allowed by default) already has its two runs overwrite each other's response
    /// state; tracing is no more per-execution than the request it observes, and
    /// is not the place to make it so. Queue separate instances to run in parallel.
    Object tracerParent;

    /// The tracer that produced [#tracerParent]. The context is that tracer's own
    /// state, so it is handed only to that tracer: one installed between queuing and
    /// running gets no parent rather than an object it cannot interpret -- or, for a
    /// telemetry reinstall, a trace id belonging to the previous installation.
    NetworkTracer tracerParentOwner;

    /// The attempt in flight, as the tracer's own state; null when none is being
    /// traced. Set on the network thread and cleared there when the attempt ends.
    Object tracerAttempt;

    /// The tracer that started [#tracerAttempt], which is the one that ends it. The
    /// slot can be replaced or emptied while the attempt is in flight, and handing
    /// one tracer's state to another -- or to none -- would leak it and lose the span.
    NetworkTracer tracerOwner;

    /// Whether this attempt received a status line. Set the moment the status is
    /// read, because a followed redirect and a 304 revalidation both return before
    /// the guard's capture runs, and reporting them as "no response" hid the very
    /// 3xx that explains the attempt.
    boolean tracerResponded;

    /// The network thread running [#tracerAttempt]; only it may end the attempt.
    Thread tracerThread;

    /// The last attempt that ended, and its tracer: the parent a retry of a request
    /// queued with no context continues from, so the attempts share one trace.
    Object tracerLastAttempt;
    NetworkTracer tracerLastOwner;

    /// Whether [#tracerParent] is such an earlier attempt rather than the context
    /// the request was queued under; a later retry then moves it to the newest one.
    boolean tracerParentChained;

    /// A generation, advanced by every accepted enqueue -- a retry, a redirect or a
    /// fresh reuse. An attempt that ends with it unchanged was the request's last,
    /// and a cleanup queued for one generation never touches the next.
    int tracerRequeues;

    /// Default constructor
    public ConnectionRequest() {
        if (NetworkManager.getInstance().isAPSupported()) {
            silentRetryCount = 1;
        }
    }

    /// Construct a connection request to a url
    ///
    /// #### Parameters
    ///
    /// - `url`: the url
    public ConnectionRequest(String url) {
        this();
        setUrl(url);
    }

    /// Construct a connection request to a url
    ///
    /// #### Parameters
    ///
    /// - `url`: the url
    ///
    /// - `post`: whether the request is a post url or a get URL
    public ConnectionRequest(String url, boolean post) {
        this(url);
        setPost(post);
    }

    /// The default value for the cacheMode property see `#getCacheMode()`
    ///
    /// #### Returns
    ///
    /// the defaultCacheMode
    public static CachingMode getDefaultCacheMode() {
        return defaultCacheMode;
    }

    /// The default value for the cacheMode property see `#getCacheMode()`
    ///
    /// #### Parameters
    ///
    /// - `aDefaultCacheMode`: the defaultCacheMode to set
    public static void setDefaultCacheMode(CachingMode aDefaultCacheMode) {
        defaultCacheMode = aDefaultCacheMode;
    }

    /// Determines the default value for `#isReadResponseForErrors()`
    ///
    /// #### Returns
    ///
    /// the readResponseForErrorsDefault
    public static boolean isReadResponseForErrorsDefault() {
        return readResponseForErrorsDefault;
    }

    /// Determines the default value for `#setReadResponseForErrors(boolean)`
    ///
    /// #### Parameters
    ///
    /// - `aReadResponseForErrorsDefault`: the readResponseForErrorsDefault to set
    public static void setReadResponseForErrorsDefault(boolean aReadResponseForErrorsDefault) {
        readResponseForErrorsDefault = aReadResponseForErrorsDefault;
    }

    /// When set to true (the default), the global error handler in
    /// `NetworkManager` should receive errors for response code as well
    ///
    /// #### Returns
    ///
    /// the handleErrorCodesInGlobalErrorHandler
    public static boolean isHandleErrorCodesInGlobalErrorHandler() {
        return handleErrorCodesInGlobalErrorHandler;
    }

    /// When set to true (the default), the global error handler in
    /// `NetworkManager` should receive errors for response code as well
    ///
    /// #### Parameters
    ///
    /// - `aHandleErrorCodesInGlobalErrorHandler`: the handleErrorCodesInGlobalErrorHandler to set
    public static void setHandleErrorCodesInGlobalErrorHandler(
            boolean aHandleErrorCodesInGlobalErrorHandler) {
        handleErrorCodesInGlobalErrorHandler =
                aHandleErrorCodesInGlobalErrorHandler;
    }

    /// Workaround for https://bugs.php.net/bug.php?id=65633 allowing developers to
    /// customize the name of the cookie header to Cookie
    ///
    /// #### Returns
    ///
    /// the cookieHeader
    public static String getCookieHeader() {
        return cookieHeader;
    }

    /// Workaround for https://bugs.php.net/bug.php?id=65633 allowing developers to
    /// customize the name of the cookie header to Cookie
    ///
    /// #### Parameters
    ///
    /// - `aCookieHeader`: the cookieHeader to set
    public static void setCookieHeader(String aCookieHeader) {
        cookieHeader = aCookieHeader;
    }

    /// #### Returns
    ///
    /// the cookiesEnabledDefault
    public static boolean isCookiesEnabledDefault() {
        return cookiesEnabledDefault;
    }

    /// #### Parameters
    ///
    /// - `aCookiesEnabledDefault`: the cookiesEnabledDefault to set
    public static void setCookiesEnabledDefault(boolean aCookiesEnabledDefault) {
        if (!aCookiesEnabledDefault) {
            setUseNativeCookieStore(false);
        }
        cookiesEnabledDefault = aCookiesEnabledDefault;
    }

    /// Enables/Disables automatic redirects globally and returns the 302 error code, **IMPORTANT**
    /// this feature doesn't work on all platforms and currently doesn't work on iOS which always implicitly redirects
    ///
    /// #### Returns
    ///
    /// the defaultFollowRedirects
    public static boolean isDefaultFollowRedirects() {
        return defaultFollowRedirects;
    }

    /// Enables/Disables automatic redirects globally and returns the 302 error code, **IMPORTANT**
    /// this feature doesn't work on all platforms and currently doesn't work on iOS which always implicitly redirects
    ///
    /// #### Parameters
    ///
    /// - `aDefaultFollowRedirects`: the defaultFollowRedirects to set
    public static void setDefaultFollowRedirects(boolean aDefaultFollowRedirects) {
        defaultFollowRedirects = aDefaultFollowRedirects;
    }

    /// Checks if this platform supports read timeouts.
    ///
    /// #### Returns
    ///
    /// True if this connection supports read timeouts;
    ///
    public static boolean isReadTimeoutSupported() {
        return Util.getImplementation().isReadTimeoutSupported();
    }

    /// Purges all locally cached files
    public static void purgeCacheDirectory() throws IOException {
        Set<String> s = Preferences.keySet();
        Iterator<String> i = s.iterator();
        ArrayList<String> remove = new ArrayList<String>();
        while (i.hasNext()) {
            String ss = i.next();
            if (ss.startsWith("cn1MSince") || ss.startsWith("cn1Etag")) {
                remove.add(ss);
            }
        }
        for (String ss : remove) {
            Preferences.set(ss, null);
        }
        String root;
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fs.hasCachesDir()) {
            root = fs.getCachesDir() + "cn1ConCache/";
        } else {
            root = fs.getAppHomePath() + "cn1ConCache/";
        }

        for (String ss : fs.listFiles(root)) {
            fs.delete(ss);
        }
    }

    /// #### Returns
    ///
    /// the defaultUserAgent
    public static String getDefaultUserAgent() {
        return defaultUserAgent;
    }

    /// #### Parameters
    ///
    /// - `aDefaultUserAgent`: the defaultUserAgent to set
    public static void setDefaultUserAgent(String aDefaultUserAgent) {
        defaultUserAgent = aDefaultUserAgent;
    }

    /// Indicates whether the native Cookie stores should be used
    ///
    /// NOTE: If the platform doesn't support Native Cookie sharing, then this method will
    /// have no effect.  Use `#isNativeCookieSharingSupported()`} to check if the platform
    /// supports native cookie sharing at runtime.
    ///
    /// #### Parameters
    ///
    /// - `b`: true to enable native cookie stores when applicable
    public static void setUseNativeCookieStore(boolean b) {
        Util.getImplementation().setUseNativeCookieStore(b);
    }

    /// Checks if the platform supports sharing cookies between the native components (e.g. BrowserComponent)
    /// and ConnectionRequests.  Currently only iOS and Android support this.
    ///
    /// If the platform does not support native cookie sharing, then methods like `#setUseNativeCookieStore(boolean)` will
    /// have no effect.
    ///
    /// #### Returns
    ///
    /// true if the platform supports native cookie sharing.
    ///
    public static boolean isNativeCookieSharingSupported() {
        return Util.getImplementation().isNativeCookieSharingSupported();
    }

    /// Utility method that returns a JSON structure or throws an IOException in case of a failure.
    /// This method blocks the EDT legally and can be used synchronously. Notice that this method assumes
    /// all JSON data is UTF-8
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL hosing the JSON
    ///
    /// #### Returns
    ///
    /// map data
    ///
    /// #### Throws
    ///
    /// - `IOException`: in case of an error
    public static Map<String, Object> fetchJSON(String url) throws IOException {
        ConnectionRequest cr = new ConnectionRequest();
        cr.setFailSilently(true);
        cr.setPost(false);
        cr.setUrl(url);
        NetworkManager.getInstance().addToQueueAndWait(cr);
        return cr.parsedJSON();
    }

    private Map<String, Object> parsedJSON() throws IOException {
        byte[] content = getResponseData();
        // Before the content: what was read when the request ended can be there, and
        // the parser takes the beginning of a text for all of it.
        if (failureException != null) {
            throw new IOException(failureException.toString());
        }
        if (isKilled() && !answered.get()) {
            throw new IOException("The request was killed");
        }
        if (content == null) {
            throw new IOException("Server returned error code: " + failureErrorCode);
        }
        if (isErrorCode() && !isJson(content)) {
            // The parser would make an empty map of a page or of nothing.
            throw new IOException("Server returned error code: " + getResponseCode());
        }
        JSONParser jp = new JSONParser();
        return jp.parseJSON(new InputStreamReader(new ByteArrayInputStream(content), "UTF-8"));
    }

    private boolean isErrorCode() {
        int code = getResponseCode();
        if (code == 304) {
            // Otherwise the content is the one that was kept.
            return cacheMode == CachingMode.OFF;
        }
        return code > 0 && code < 200 || code >= 300;
    }

    /// Whether the text begins as an object or an array does.
    private static boolean isJson(byte[] content) {
        for (byte b : content) {
            // Below that are blanks, and the bytes of a byte order mark.
            if (b > ' ') {
                return b == '{' || b == '[';
            }
        }
        return false;
    }

    /// Fetches JSON asynchronously.
    ///
    /// #### Parameters
    ///
    /// - `url`: The URL to fetch.
    ///
    /// #### Returns
    ///
    /// AsyncResource that will resolve with either an exception or the parsed JSON data.
    ///
    public static AsyncResource<Map<String, Object>> fetchJSONAsync(String url) {
        final AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        final ConnectionRequest cr = new ConnectionRequest() {
            @Override
            public void kill() {
                super.kill();
                // Its listeners do not hear of that. Behind what they were told.
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (!out.isDone()) {
                            out.error(new IOException("The request was killed"));
                        }
                    }
                });
            }
        };
        cr.setFailSilently(true);
        cr.setPost(false);
        cr.setUrl(url);
        cr.addResponseListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                if (out.isDone()) {
                    return;
                }
                Map<String, Object> result;
                try {
                    result = cr.parsedJSON();
                } catch (IOException ex) {
                    out.error(ex);
                    return;
                }
                out.complete(result);
            }
        });
        cr.addResponseCodeListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                // Otherwise the body is read, and answers.
                if (!cr.isReadResponseForErrors() && !out.isDone()) {
                    out.error(new IOException("Server returned error code: " + evt.getResponseCode()));
                }
            }
        });
        cr.addExceptionListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                if (!out.isDone()) {
                    out.error(new IOException(evt.getError().toString()));
                }
            }
        });
        NetworkManager.getInstance().addToQueue(cr);
        return out;
    }

    /// There are 5 caching modes:
    ///
    /// - `OFF` is the default, meaning no caching.
    ///
    /// - `SMART` means all get requests are cached intelligently and caching is "mostly" seamless.
    ///
    /// - `MANUAL` means that the developer is responsible for the actual caching but the system will not do a
    /// request on a resource that's already "fresh".
    ///
    /// - `OFFLINE` will fetch data from the cache and wont try to go to the server. It will generate a 404 error
    /// if data isn't available.
    ///
    /// - `OFFLINE_FIRST` works the same way as offline but if data isn't available locally it will try to
    /// connect to the server.
    ///
    /// #### Returns
    ///
    /// the cacheMode
    public CachingMode getCacheMode() {
        return cacheMode;
    }

    /// There are 5 caching modes:
    ///
    /// - `OFF` is the default, meaning no caching.
    ///
    /// - `SMART` means all get requests are cached intelligently and caching is "mostly" seamless.
    ///
    /// - `MANUAL` means that the developer is responsible for the actual caching but the system will not do a
    /// request on a resource that's already "fresh".
    ///
    /// - `OFFLINE` will fetch data from the cache and wont try to go to the server. It will generate a 404 error
    /// if data isn't available.
    ///
    /// - `OFFLINE_FIRST` works the same way as offline but if data isn't available locally it will try to
    /// connect to the server.
    ///
    /// #### Parameters
    ///
    /// - `cacheMode`: the cacheMode to set
    public void setCacheMode(CachingMode cacheMode) {
        this.cacheMode = cacheMode;
    }

    /// #### Returns
    ///
    /// the checkSSLCertificates
    public boolean isCheckSSLCertificates() {
        return checkSSLCertificates;
    }

    /// #### Parameters
    ///
    /// - `checkSSLCertificates`: the checkSSLCertificates to set
    public void setCheckSSLCertificates(boolean checkSSLCertificates) {
        this.checkSSLCertificates = checkSSLCertificates;
    }

    /// Connection ID used for callbacks from native layer.
    int getId() {
        return id;
    }

    /// Connection ID used for callbacks from native layer
    ///
    /// #### Parameters
    ///
    /// - `id`
    void setId(int id) {
        this.id = id;
    }

    /// Checks if the request is insecure (default false).
    ///
    /// #### Returns
    ///
    /// True if the request is insecure, i.e. does not check SSL certificate for validity.
    ///
    public boolean isInsecure() {
        return insecure;
    }

    /// Turns off checking to make sure that SSL certificate is valid.
    ///
    /// #### Parameters
    ///
    /// - `insecure`
    ///
    public void setInsecure(boolean insecure) {
        this.insecure = insecure;
    }

    /// True when this platform can present a client certificate, see
    /// [#setClientCertificate(String, com.codename1.security.PrivateKey)].
    ///
    /// #### Returns
    ///
    /// true on the JavaSE, Android and Linux ports
    public static boolean isClientCertificateSupported() {
        return Util.getImplementation().isClientCertificateSupported();
    }

    /// Presents a client certificate during the TLS handshake: mutual TLS, where
    /// the server knows the device by its certificate instead of a password or a
    /// token. The certificate is typically what a certificate authority issued
    /// for a [com.codename1.security.CertificateRequest] the device signed with
    /// the same key.
    ///
    /// #### Parameters
    ///
    /// - `certificateChainPem`: the device certificate in PEM, optionally followed
    ///   by the intermediate certificates that lead to the authority; null to
    ///   present none
    ///
    /// - `key`: the private key of the device certificate, `EC` or `RSA`
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when the platform cannot present one, see
    ///   [#isClientCertificateSupported()]; sending the request without it would
    ///   only fail later and less clearly. Sending a request that also has
    ///   [#setInsecure(boolean)] on fails the same way: the server is always
    ///   verified before the device proves who it is
    public void setClientCertificate(String certificateChainPem, com.codename1.security.PrivateKey key) {
        if (certificateChainPem == null) {
            clientCertificateChain = null;
            clientCertificateKey = null;
            return;
        }
        if (key == null || certificateChainPem.indexOf("-----BEGIN CERTIFICATE-----") < 0) {
            throw new IllegalArgumentException("A client certificate needs a PEM certificate and its private key");
        }
        if (!isClientCertificateSupported()) {
            throw new IllegalStateException("This platform cannot present a client certificate");
        }
        clientCertificateChain = certificateChainPem;
        clientCertificateKey = key;
    }

    /// This method will return a valid value for only some of the responses and only after the response was processed
    ///
    /// #### Returns
    ///
    /// null or the actual data returned
    public byte[] getResponseData() {
        return data;
    }

    /// Returns the http method
    ///
    /// #### Returns
    ///
    /// the http method of the request
    public String getHttpMethod() {
        return httpMethod;
    }

    /// Sets the http method for the request
    ///
    /// #### Parameters
    ///
    /// - `httpMethod`: the http method string
    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
    }

    /// Gives this request an authorizer of its own, in place of the default
    /// [NetworkManager#setAuthorizer(String, RequestAuthorizer)] would pick for its URL.
    ///
    /// See [RequestAuthorizer] for what an authorizer does to a request. Two things are worth
    /// knowing about one set here rather than by URL:
    ///
    /// - An `Authorization` header set with [#addRequestHeader(String, String)] still wins; the
    ///   authorizer is then not consulted at all.
    /// - The header follows the request only as far as the origin it was first sent to: the
    ///   scheme, the host and the port. If the service redirects to another one, the
    ///   redirected request goes without it.
    ///
    /// #### Parameters
    ///
    /// - `authorizer`: the authorizer, [RequestAuthorizer#NONE] to send this request without
    ///   even the default one, or null to go back to the default
    public void setAuthorizer(RequestAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    /// The authorizer set with [#setAuthorizer(RequestAuthorizer)].
    ///
    /// #### Returns
    ///
    /// the authorizer, or null when this request uses the default for its URL
    public RequestAuthorizer getAuthorizer() {
        return authorizer;
    }

    /// The header an authorizer supplied for a request, with the addresses it may be sent
    /// to. Created on the event dispatch thread and never changed, so it can be handed to a
    /// network thread with the request.
    static final class CapturedAuthorization {
        /// Whose header this is. Only ever called on the EDT.
        final RequestAuthorizer authorizer;
        /// The header value, or null when the authorizer had none to give.
        final String value;
        /// The origin the header may be sent to.
        final String origin;
        /// The base path it may be sent under, without a trailing slash; null for an
        /// authorizer set on the request, which has no base URL and is held to the origin.
        final String path;

        CapturedAuthorization(RequestAuthorizer authorizer, String value, String origin,
                String path) {
            this.authorizer = authorizer;
            this.value = value;
            this.origin = origin;
            this.path = path;
        }
    }

    /// The authorizer this request would take its header from, and the addresses that
    /// header may go to; the value itself is still to be asked for. Null for a request that
    /// carries its own `Authorization` header, or has no authorizer. Called on the EDT.
    ///
    /// `fresh` says the request is being queued by the application, as opposed to sent again
    /// after a refusal: an authorizer set on the request is then held to the origin the
    /// request has now, and otherwise to the one it was first sent to.
    private CapturedAuthorization authorizerInCharge(boolean fresh) {
        NetworkManager nm = NetworkManager.getInstance();
        if (getRequestHeader("Authorization") != null || nm.hasDefaultAuthorizationHeader()) {
            // The caller's own header wins, and so does a default header of NetworkManager.
            // Neither is an authorizer's to renew, and the authorizer is not asked.
            return null;
        }
        if (authorizer != null) {
            // A default authorizer is matched against the URL of every attempt, so a redirect
            // away from its base URL drops it. One set on the request has no base URL to be
            // matched against, so it is held to the first origin instead.
            CapturedAuthorization before = capturedAuthorization;
            String origin = !fresh && before != null && before.path == null
                    ? before.origin : originOf(url);
            return new CapturedAuthorization(authorizer, null, origin, null);
        }
        return nm.defaultAuthorization(url);
    }

    /// The authorizer to ask, as this request is queued, whether its credential needs
    /// renewing first: the one that would add this request's header, when it is one that can
    /// tell. Null for a request that carries its own `Authorization` header, or none.
    /// Called on the EDT.
    RequestAuthorizer.Proactive proactiveAuthorizer() {
        CapturedAuthorization inCharge = authorizerInCharge(true);
        if (inCharge == null || !(inCharge.authorizer instanceof RequestAuthorizer.Proactive)) {
            return null;
        }
        return (RequestAuthorizer.Proactive) inCharge.authorizer;
    }

    /// Asks the authorizer for the header of the attempt about to be queued. Called on the
    /// EDT -- the only thread an authorizer is called on -- and answered with a value the
    /// network thread can be given.
    ///
    /// #### Parameters
    ///
    /// - `fresh`: true when the application is queueing the request, false when it is sent
    ///   again after a refusal
    ///
    /// #### Returns
    ///
    /// what to send and where, or null for a request no authorizer adds a header to
    CapturedAuthorization captureAuthorization(boolean fresh) {
        CapturedAuthorization inCharge = authorizerInCharge(fresh);
        if (inCharge == null) {
            return null;
        }
        String value;
        if (!fresh && authorizationAttempt == AUTHORIZATION_REFUSED) {
            value = refusedAuthorization;
        } else {
            try {
                value = inCharge.authorizer.getAuthorization(this);
            } catch (RuntimeException err) {
                // An authorizer that throws must not take the request down with it: the
                // request goes without a header and the service answers for itself.
                Log.e(err);
                value = null;
            }
        }
        return new CapturedAuthorization(inCharge.authorizer, value, inCharge.origin,
                inCharge.path);
    }

    /// Takes what [#captureAuthorization(boolean)] answered. Called where the request is
    /// handed to the queue, or on the EDT while no network thread has the request.
    void setCapturedAuthorization(CapturedAuthorization captured) {
        capturedAuthorization = captured;
    }

    /// Decides what `Authorization` header, if any, the attempt about to be made carries,
    /// and records whose it is so a 401 can be taken back to the same authorizer.
    ///
    /// Runs on a network thread and reads only this request: the value was captured on the
    /// EDT. The address is checked here, for every attempt, because a redirect changes it
    /// on this thread.
    private String resolveAuthorization() {
        attachedAuthorizer = null;
        attachedAuthorization = null;
        CapturedAuthorization captured = capturedAuthorization;
        if (captured == null || captured.value == null
                || getRequestHeader("Authorization") != null) {
            // The caller's own header wins, and so does a default header of NetworkManager,
            // which is on the request by now. Neither is this authorizer's to renew.
            return null;
        }
        if (!captured.origin.equals(originOf(url))) {
            return null;
        }
        if (captured.path != null
                && !NetworkManager.pathCovers(captured.path, NetworkManager.pathOf(url))) {
            return null;
        }
        attachedAuthorizer = captured.authorizer;
        attachedAuthorization = captured.value;
        return captured.value;
    }

    /// The origin of a URL as [NetworkManager] compares one: scheme and host in lower case,
    /// the port always written, so `https://host` and `https://host:443` are one origin.
    static String originOf(String url) {
        return NetworkManager.originOf(url);
    }

    /// Forgets what an earlier run of this request went through with its authorizer. Called
    /// when the request is queued afresh, which is a new request as far as renewing goes.
    void resetAuthorization() {
        authorizationAttempt = AUTHORIZATION_FIRST;
        refusedAuthorization = null;
        authorizationPending = false;
    }

    /// Asks the authorizer whose header was refused for a new one. Runs on the EDT, queued by
    /// the network thread behind the completion event of the attempt that was refused.
    void renewAuthorization() {
        final RequestAuthorizer a = attachedAuthorizer;
        final String refused = attachedAuthorization;
        if (isKilled() || a == null) {
            resumeAfterAuthorization(false, refused);
            return;
        }
        AsyncResource<Boolean> renewal;
        try {
            renewal = a.refreshAuthorization(this, refused);
        } catch (RuntimeException err) {
            Log.e(err);
            renewal = null;
        }
        if (renewal == null) {
            resumeAfterAuthorization(false, refused);
            return;
        }
        renewal.ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean renewed) {
                resumeAfterAuthorization(renewed != null && renewed.booleanValue(), refused);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                resumeAfterAuthorization(false, refused);
            }
        });
    }

    private void resumeAfterAuthorization(boolean renewed, String refused) {
        if (!authorizationPending) {
            // Answered twice. A resource can complete and then fail in a listener of its
            // own; the request has gone on by then and must not be queued a second time.
            return;
        }
        authorizationPending = false;
        if (isKilled()) {
            // Nobody will send it again, so whoever waits for it has to be told here.
            complete = true;
            NetworkManager.getInstance().authorizationAbandoned(this);
            return;
        }
        if (renewed) {
            authorizationAttempt = AUTHORIZATION_RENEWED;
        } else {
            // Sent once more exactly as it was refused, so that the 401 is read, handed to
            // the error handlers and delivered by the same code as any other response. The
            // refusal held earlier cannot be replayed instead: its connection is closed, and
            // the hooks that read headers and the body need one that is open.
            authorizationAttempt = AUTHORIZATION_REFUSED;
            refusedAuthorization = refused;
        }
        // On the EDT, and no network thread has this request: its refused attempt is over
        // and the next one is queued below.
        capturedAuthorization = captureAuthorization(false);
        NetworkManager.getInstance().addToQueue(this, true);
    }

    /// Adds the given header to the request that will be sent
    ///
    /// #### Parameters
    ///
    /// - `key`: the header key
    ///
    /// - `value`: the header value
    public void addRequestHeader(String key, String value) {
        if (userHeaders == null) {
            userHeaders = new Hashtable();
        }
        if ("content-type".equalsIgnoreCase(key)) {
            setContentType(value);
        } else {
            userHeaders.put(key, value);
        }
    }

    /// Removes a header previously added with [#addRequestHeader(String, String)].
    ///
    /// Needed because a redirect reuses the same request object with the same
    /// headers: anything scoped to the original host has to be removable before
    /// the retry, or it follows the redirect to wherever it points.
    public void removeRequestHeader(String key) {
        if (key == null) {
            return;
        }
        if ("content-type".equalsIgnoreCase(key)) {
            // addRequestHeader routes this one to a dedicated field rather than the
            // header map, so scanning the map alone left it set and initConnection went
            // on emitting it -- a removal that removed nothing, which is worse than an
            // unsupported one because the caller has been told otherwise. Back to the
            // default value and the not-explicitly-set flag, which is the state a request
            // that never mentioned it is in.
            contentType = "application/x-www-form-urlencoded; charset=UTF-8";
            contentTypeSetExplicitly = false;
            return;
        }
        if (userHeaders == null) {
            return;
        }
        userHeaders.remove(key);
        // And any other spelling of it. HTTP header names are case-insensitive, so a
        // token added as "X-CN1-Attest" and removed as "x-cn1-attest" would survive an
        // exact-key removal -- and initConnection emits everything left, which on a
        // redirect from a protected host to an unprotected one means handing the bearer
        // token to the redirect target. That is the case this method exists to prevent.
        Vector matches = null;
        Enumeration keys = userHeaders.keys();
        while (keys.hasMoreElements()) {
            String existing = (String) keys.nextElement();
            if (existing != null && existing.length() == key.length()
                    && equalsIgnoreAsciiCase(existing, key)) {
                if (matches == null) {
                    matches = new Vector();
                }
                matches.addElement(existing);
            }
        }
        if (matches != null) {
            for (int i = 0; i < matches.size(); i++) {
                userHeaders.remove(matches.elementAt(i));
            }
        }
    }

    /// Removes a header previously added with [#addRequestHeader(String, String)], but only
    /// while it still holds `value`.
    ///
    /// A layer that decorates a request it does not own -- an interceptor attaching a
    /// credential -- has to take its header back off before the request is reused for
    /// somewhere else. By name alone that removes whatever is under the name by then, and
    /// the app itself gets a turn in between: [#onRedirect(String)] runs between the
    /// response and the retry, and it is exactly where an app installs the headers the
    /// redirect target needs. If the two pick the same name, removing by name deletes the
    /// app's credential rather than the decorator's. The value is what tells them apart.
    ///
    /// #### Parameters
    ///
    /// - `key`: the header key, matched without regard to case as HTTP requires
    ///
    /// - `value`: the value the header must still have; anything else is left alone
    public void removeRequestHeaderIfUnchanged(String key, String value) {
        if (key == null || value == null) {
            return;
        }
        if ("content-type".equalsIgnoreCase(key)) {
            // addRequestHeader routes this one to a field rather than the header map, so
            // it has to be compared and reset there or the removal removes nothing.
            if (contentTypeSetExplicitly && value.equals(contentType)) {
                contentType = "application/x-www-form-urlencoded; charset=UTF-8";
                contentTypeSetExplicitly = false;
            }
            return;
        }
        if (userHeaders == null) {
            return;
        }
        // Every spelling of the name, for the reason removeRequestHeader gives: a value
        // set as "X-Api-Key" and removed as "x-api-key" would otherwise go out anyway.
        Vector matches = null;
        Enumeration keys = userHeaders.keys();
        while (keys.hasMoreElements()) {
            String existing = (String) keys.nextElement();
            if (existing != null && existing.length() == key.length()
                    && equalsIgnoreAsciiCase(existing, key)
                    && value.equals(userHeaders.get(existing))) {
                if (matches == null) {
                    matches = new Vector();
                }
                matches.addElement(existing);
            }
        }
        if (matches != null) {
            for (int i = 0; i < matches.size(); i++) {
                userHeaders.remove(matches.elementAt(i));
            }
        }
    }

    /// Adds a header only when the request does not already carry one of that name, in any
    /// spelling -- the counterpart of [#removeRequestHeaderIfUnchanged(String, String)] for
    /// a layer that decorates a request it does not own. A tracer adding `traceparent` is
    /// the case it exists for: when the app set its own, that is a deliberate choice of
    /// which trace the request belongs to, and replacing it would move the request into
    /// another one.
    ///
    /// #### Parameters
    ///
    /// - `key`: the header key, matched without regard to case as HTTP requires
    ///
    /// - `value`: the header value
    ///
    /// #### Returns
    ///
    /// true when the header was added, false when one was already there
    public boolean addRequestHeaderIfAbsent(String key, String value) {
        if (key == null || value == null || getRequestHeader(key) != null) {
            return false;
        }
        addRequestHeader(key, value);
        return true;
    }

    /// The value of a header added to this request, matched without regard to case as
    /// HTTP requires, or null when there is none. `Content-Type` answers only when it was
    /// set explicitly: [#addRequestHeader(String, String)] routes that one to a dedicated
    /// field, and the default it otherwise carries is not something anyone added.
    ///
    /// #### Parameters
    ///
    /// - `key`: the header name
    ///
    /// #### Returns
    ///
    /// the value, or null
    public String getRequestHeader(String key) {
        if (key == null) {
            return null;
        }
        if ("content-type".equalsIgnoreCase(key)) {
            return contentTypeSetExplicitly ? contentType : null;
        }
        if (userHeaders != null) {
            Enumeration keys = userHeaders.keys();
            while (keys.hasMoreElements()) {
                String existing = (String) keys.nextElement();
                if (existing != null && existing.length() == key.length()
                        && equalsIgnoreAsciiCase(existing, key)) {
                    Object value = userHeaders.get(existing);
                    return value == null ? null : value.toString();
                }
            }
        }
        return null;
    }

    /// ASCII-only case-insensitive comparison, so the result never depends on the device locale --
    /// under the Turkish locale an uppercase `I` does not fold to `i`.
    private static boolean equalsIgnoreAsciiCase(String a, String b) {
        for (int i = 0; i < a.length(); i++) {
            char x = a.charAt(i);
            char y = b.charAt(i);
            if (x >= 'A' && x <= 'Z') {
                x = (char) (x + 32);
            }
            if (y >= 'A' && y <= 'Z') {
                y = (char) (y + 32);
            }
            if (x != y) {
                return false;
            }
        }
        return true;
    }

    /// Adds the given header to the request that will be sent unless the header
    /// is already set to something else
    ///
    /// #### Parameters
    ///
    /// - `key`: the header key
    ///
    /// - `value`: the header value
    void addRequestHeaderDontRepleace(String key, String value) {
        if (userHeaders == null) {
            userHeaders = new Hashtable();
        }
        // In any spelling, as HTTP matches names. An exact-key check let a default
        // "traceparent" go out beside the request's own "Traceparent" -- two trace
        // contexts on one request, which a server may resolve either way. Content-Type
        // keeps the exact check: it lives in its own field, not in userHeaders, and
        // getRequestHeader answers for it only when it was set explicitly.
        if (key == null || (!"content-type".equalsIgnoreCase(key) && getRequestHeader(key) != null)) {
            return;
        }
        if (!userHeaders.containsKey(key)) {
            userHeaders.put(key, value);
        }
    }

    /// Whether the headers added with [NetworkManager#addDefaultHeader(String, String)]
    /// are sent with this request. They are meant for the app's own services -- an
    /// `Authorization` for its backend is the usual one -- so a request that goes
    /// somewhere else, a third-party collector for instance, overrides this to
    /// keep them from being disclosed there.
    ///
    /// #### Returns
    ///
    /// true, the default: every request carries the default headers
    protected boolean shouldApplyDefaultHeaders() {
        return true;
    }

    void prepare() {
        complete = false;
        told.set(OPEN);
        answered.set(false);
        failureException = null;
        // An attempt that gets no answer has no status, not the one before it.
        responseCode = 0;
        timeSinceLastUpdate = System.currentTimeMillis();
    }

    /// Whether the outcome of the current attempt is out, though its thread may be
    /// tidying up still. An equal request that is queued now is no duplicate.
    boolean isOver() {
        return isKilled() || told.get() != OPEN;
    }

    /// A callback that can be overridden by subclasses to check the SSL certificates
    /// for the server, and kill the connection if they don't pass muster.  This can
    /// be used for SSL pinning.
    ///
    /// **NOTE:** This method will only be called if `#isCheckSSLCertificates()` is true and the platform supports SSL certificates (`#canGetSSLCertificates()`.
    ///
    /// **WARNING:**  On iOS it is possible that certificates for a request would not be available even through the
    /// platform supports it, and checking certificates are enabled.  This could happen if the certificates had been cached by the
    /// TLS cache by some network mechanism other than ConnectionRequest (e.g. native code, websockets, etc..).  In such cases
    /// this method would receive an empty array as a parameter.
    ///
    /// This is called after the SSL handshake, but before any data has been sent.
    ///
    /// #### Parameters
    ///
    /// - `certificates`: The server's SSL certificates.
    ///
    /// #### See also
    ///
    /// - #setCheckSSLCertificates(boolean)
    ///
    /// - #isCheckSSLCertificates()
    protected void checkSSLCertificates(SSLCertificate[] certificates) {

    }

    /// Gets the read timeout for this connection. This is only used if `#isReadTimeoutSupported()`
    /// is true on this platform.  Currently Android, Mac Desktop, Windows Desktop, and Simulator supports read timeouts.
    ///
    /// #### Returns
    ///
    /// The read timeout.
    ///
    public int getReadTimeout() {
        return readTimeout;
    }

    /// Sets the read timeout for the connection.  This is only used if `#isReadTimeoutSupported()`
    /// is true on this platform.  Currently Android, Mac Desktop, Windows Desktop, and Simulator supports read timeouts.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: The read timeout. If less than or equal to zero, then there is no timeout.
    ///
    /// #### See also
    ///
    /// - #isReadTimeoutSupported()
    public void setReadTimeout(int timeout) {
        readTimeout = timeout;
    }

    /// Invoked to initialize HTTP headers, cookies etc.
    ///
    /// #### Parameters
    ///
    /// - `connection`: the connection object
    protected void initConnection(Object connection) {

        timeSinceLastUpdate = System.currentTimeMillis();
        CodenameOneImplementation impl = Util.getImplementation();
        impl.setPostRequest(connection, isPost());
        if (readTimeout > 0) {
            impl.setReadTimeout(connection, readTimeout);
        }
        if (insecure) {
            impl.setInsecure(connection, insecure);
        }
        if (clientCertificateChain != null) {
            if (insecure) {
                // Mutual TLS proves who the device is to a server it has verified;
                // with the server unchecked, anyone can collect the device's proof.
                throw new IllegalStateException("A client certificate cannot be sent on an insecure request; "
                        + "trust the server's certificate authority instead");
            }
            impl.setClientCertificate(connection, clientCertificateChain, clientCertificateKey.getAlgorithm(),
                    clientCertificateKey.getEncoded());
        }
        impl.setConnectionId(connection, id);

        if (getUserAgent() != null) {
            impl.setHeader(connection, "User-Agent", getUserAgent());
        }

        if (getContentType() != null) {
            // UWP will automatically filter out the Content-Type header from GET requests
            // Historically, CN1 has always included this header even though it has no meaning
            // for GET requests.  it would be be better if CN1 did not include this header
            // with GET requests, but for backward compatibility, I'll leave it on as
            // the default, and add a property to turn it off.
            //  -- SJH Sept. 15, 2016
            boolean shouldAddContentType = contentTypeSetExplicitly ||
                    "false".equals(Display.getInstance().getProperty("ConnectionRequest.excludeContentTypeFromGetRequests", "true"));

            if (isPost() || (getHttpMethod() != null && !"get".equalsIgnoreCase(getHttpMethod()))) {
                shouldAddContentType = true;
            }

            if (shouldAddContentType) {
                impl.setHeader(connection, "Content-Type", getContentType());
            }
        }

        if (chunkedStreamingLen > -1) {
            impl.setChunkedStreamingMode(connection, chunkedStreamingLen);
        }

        if (!post && (cacheMode == CachingMode.MANUAL || cacheMode == CachingMode.SMART
                || cacheMode == CachingMode.OFFLINE_FIRST)) {
            String msince = Preferences.get("cn1MSince" + createRequestURL(), null);
            if (msince != null) {
                impl.setHeader(connection, "If-Modified-Since", msince);
            } else {
                String etag = Preferences.get("cn1Etag" + createRequestURL(), null);
                if (etag != null) {
                    impl.setHeader(connection, "If-None-Match", etag);
                }
            }
        }

        if (userHeaders != null) {
            Enumeration e = userHeaders.keys();
            while (e.hasMoreElements()) {
                String k = (String) e.nextElement();
                String value = (String) userHeaders.get(k);
                impl.setHeader(connection, k, value);
            }
        }
    }

    /// This method should be overriden in `CacheMode.MANUAL` to provide offline caching. The default
    /// implementation will work as expected in the `CacheMode.SMART` and `CacheMode.OFFLINE_FIRST` modes.
    ///
    /// #### Returns
    ///
    /// the offline cached data or null/exception if unavailable
    protected InputStream getCachedData() throws IOException {
        if (destinationFile != null) {
            if (FileSystemStorage.getInstance().exists(destinationFile)) {
                return FileSystemStorage.getInstance().openInputStream(destinationFile);
            }
            return null;
        }

        if (destinationStorage != null) {
            if (Storage.getInstance().exists(destinationFile)) {
                return Storage.getInstance().createInputStream(destinationFile);
            }
            return null;
        }

        String s = getCacheFileName();
        if (FileSystemStorage.getInstance().exists(s)) {
            return FileSystemStorage.getInstance().openInputStream(s);
        }
        return null;
    }

    /// Deletes the cache file if it exists, notice that this will not work for download files
    public void purgeCache() {
        FileSystemStorage.getInstance().delete(getCacheFileName());
    }

    /// This callback is invoked on a 304 server response indicating the data in the server matches the result
    /// we currently have in the cache. This method can be overriden to detect this case
    protected void cacheUnmodified() throws IOException {
        if (destinationFile != null || destinationStorage != null) {
            if (hasResponseListeners() && !isKilled()) {
                if (destinationFile != null) {
                    data = Util.readInputStream(FileSystemStorage.getInstance().openInputStream(destinationFile));
                } else {
                    data = Util.readInputStream(Storage.getInstance().createInputStream(destinationStorage));
                }
                fireResponseListener(new NetworkEvent(this, data));
            }
            return;
        }
        InputStream is = null; //NOPMD CloseResource
        try {
            is = FileSystemStorage.getInstance().openInputStream(getCacheFileName());
            readResponse(is);
        } finally {
            Util.cleanup(is);
        }

    }

    private String getCacheFileName() {
        String root;
        if (FileSystemStorage.getInstance().hasCachesDir()) {
            root = FileSystemStorage.getInstance().getCachesDir() + "cn1ConCache/";
        } else {
            root = FileSystemStorage.getInstance().getAppHomePath() + "cn1ConCache/";
        }
        FileSystemStorage.getInstance().mkdir(root);
        String fileName = Base64.encodeNoNewline(StringUtil.getBytes(createRequestURL())).replace('/', '-').replace('+', '_');

        // limit file name length for portability: https://stackoverflow.com/questions/54644088/why-is-codenameone-rest-giving-me-file-name-too-long-error
        if (fileName.length() > 255) {
            String s = fileName.substring(0, 248);
            int checksum = 0;
            for (int iter = 248; iter < fileName.length(); iter++) {
                checksum += fileName.charAt(iter);
            }
            fileName = s + checksum;
        }

        return root + fileName;
    }

    /// This callback is used internally to check SSL certificates, only on platforms that require
    /// native callbacks for checking SSL certs.  Currently only iOS requires this.
    ///
    /// #### Returns
    ///
    /// True if the certificates checkout OK, or if the request doesn't require SSL cert checks.
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    ///
    /// #### See also
    ///
    /// - NetworkManager#checkCertificatesNativeCallback(int)
    boolean checkCertificatesNativeCallback() {
        if (!Util.getImplementation().checkSSLCertificatesRequiresCallbackFromNative()) {
            //throw new RuntimeException("checkCertificates() can only be explicitly called on platforms that require native callbacks for checking certificates.");
            return true;
        }
        if (!shouldInspectCertificates()) {
            // If the request doesn't require checking SSL certificates, then this returns true.
            // meaning that it checks out OK.
            return true;
        }
        try {
            SSLCertificate[] certs = getSSLCertificates();
            if (checkSSLCertificates) {
                // Same gate as the non-callback path.
                checkSSLCertificates(certs);
            }
            NetworkGuard guard = NetworkManager.getNetworkGuard();
            if (guard != null && guardWantsCertificates) {
                // Same split as the non-callback path: the hook above sees the flat view
                // it has always seen, the guard gets the enriched one when the platform
                // can produce it. And only for URLs the guard asked about -- the request
                // may have opted into inspection by itself.
                SSLCertificate[] forGuard = _connection == null
                        ? null : guardSSLCertificates(_connection, url);
                try {
                    guard.checkCertificates(this, forGuard == null ? certs : forGuard);
                } catch (RuntimeException t) {
                    // This runs on the iOS TLS delegate thread with the handshake open,
                    // so an unchecked exception escaping would take the process with it.
                    // A guard that crashes has not observed a mismatch, so it fails open;
                    // an IOException is a real veto and is left to propagate.
                    Log.e(t);
                }
            }
            return !shouldStop();
        } catch (IOException ex) {
            // Retained so the failure surfaces as a real error rather than an
            // empty successful response. This callback can only answer with a
            // boolean; performOperationComplete rethrows it.
            pinFailure = ex;
            Log.e(ex);
            return false;
        }

    }

    /// True when the certificate chain for this request should be fetched and vetted, either
    /// because the request opted in itself or because the installed [NetworkGuard] pins this host.
    /// Whether the guard asked to see this URL's chain, as answered by
    /// [#shouldInspectCertificates()]. Kept so the guard is only handed a chain for hosts
    /// it selected: a request can opt into inspection on its own, and a guard that
    /// declined this URL must not then be asked to judge it.
    private boolean guardWantsCertificates;

    private boolean shouldInspectCertificates() {
        guardWantsCertificates = false;
        NetworkGuard guard = NetworkManager.getNetworkGuard();
        if (guard == null) {
            return checkSSLCertificates;
        }
        try {
            if (guard.isCertificateCheckRequired(url)) {
                guardWantsCertificates = true;
                // Ask the platform for the richer chain details (public key
                // digests, per-certificate grouping). Off by default so every
                // existing caller keeps seeing byte-identical data. Asked even
                // when the request already opted in on its own: otherwise a
                // request that calls setCheckSSLCertificates(true) hands the
                // guard a chain with no public key digests at all, and a guard
                // pinning the SPKI would reject a perfectly valid chain.
                collectPublicKeyDigests = true;
                return true;
            }
        } catch (Throwable t) {
            Log.e(t);
        }
        return checkSSLCertificates;
    }

    /// Performs the actual network request on behalf of the network manager
    void performOperation() throws IOException {
        performOperationComplete();
    }

    /// Performs the actual network request on behalf of the network manager
    ///
    /// #### Returns
    ///
    /// true if the operation completed, false if the network request is scheduled to be retried.
    boolean performOperationComplete() throws IOException {
        if (shouldStop()) {
            return true;
        }
        pinFailure = null;
        // Each attempt gets its own chain. This field is populated lazily and
        // survives retries and redirects, so without clearing it the guard would
        // vet the previous connection's certificates -- accepting an unpinned
        // certificate on a retried request, or rejecting a redirect to a
        // differently pinned host.
        sslCertificates = null;
        // Same reasoning for the guard's view of the response. A ConnectionRequest can
        // be reused, and a retained 401 plus its rejection header would be replayed to
        // afterResponse() by an attempt that failed before reaching a response or was
        // served from the cache -- invalidating a token that was never refused.
        guardHeaders = null;
        guardResponseCaptured = false;
        if (cacheMode == CachingMode.OFFLINE || cacheMode == CachingMode.OFFLINE_FIRST) {
            InputStream is = null; //NOPMD CloseResource
            try {
                is = getCachedData();
                if (is != null) {
                    readResponse(is);
                    claimAnswer();
                    return true;
                } else {
                    if (cacheMode == CachingMode.OFFLINE) {
                        responseCode = 404;
                        throw new IOException("File unavilable in cache");
                    }
                }
            } finally {
                Util.cleanup(is);
            }
        }
        NetworkGuard requestGuard = NetworkManager.getNetworkGuard();
        if (requestGuard != null) {
            // After the offline-cache check: a cache hit needs no network, so a
            // fail-closed guard must not get the chance to block it by failing to
            // fetch a token on a device that is offline.
            //
            // Deliberately here rather than in initConnection(): that method is
            // protected, and a subclass that overrides it without calling super
            // would silently lose the decoration. Also deliberately not in
            // NetworkThread.prepare(), which runs inside the queue lock where a
            // blocking token fetch would stall every other request.
            requestGuard.beforeRequest(this);
        }
        tracerResponded = false;
        NetworkTracer tracer = NetworkManager.getNetworkTracer();
        if (tracer != null) {
            // After the guard, so the attempt the tracer times is the one that is
            // really made, and in the same place for the same reason: before
            // initConnection() writes the headers, and outside it so a subclass
            // that overrides it cannot drop the trace context. NetworkManager's
            // default headers are already on the request by now -- NetworkThread
            // copies them before it calls runCurrentRequest -- so a traceparent the
            // app supplies as a default is seen here and kept, not replaced.
            try {
                Object parent;
                synchronized (this) {
                    parent = tracer == tracerParentOwner ? tracerParent : null; //NOPMD CompareObjectsWithEquals
                }
                Object attempt = tracer.beforeRequest(this, parent);
                synchronized (this) {
                    tracerAttempt = attempt;
                    tracerOwner = attempt == null ? null : tracer;
                    tracerThread = Thread.currentThread();
                }
            } catch (Throwable t) {
                Log.e(t);
            }
        }

        // After the guard, whose own Authorization header -- if it adds one -- wins like any
        // other the request already carries. Resolved before the connection opens and written
        // after initConnection(), outside it for the same reason as the guard: a subclass
        // that overrides that method without calling super must not lose the header.
        String authorization = resolveAuthorization();

        CodenameOneImplementation impl = Util.getImplementation();
        Object connection = null;
        input = null;
        output = null;
        redirecting = false;
        try {
            String actualUrl = createRequestURL();
            if (timeout > 0) {
                connection = impl.connect(actualUrl, isReadRequest(), isPost() || isWriteRequest(), timeout);
            } else {
                connection = impl.connect(actualUrl, isReadRequest(), isPost() || isWriteRequest());
            }
            _connection = connection;
            if (shouldStop()) {
                return true;
            }
            initConnection(connection);
            if (authorization != null) {
                impl.setHeader(connection, "Authorization", authorization);
            }
            if (httpMethod != null) {
                impl.setHttpMethod(connection, httpMethod);
            }
            if (isCookiesEnabled()) {
                Vector v = impl.getCookiesForURL(actualUrl);
                if (v != null) {
                    int c = v.size();
                    if (c > 0) {
                        StringBuilder cookieStr = new StringBuilder();
                        Cookie first = (Cookie) v.elementAt(0);
                        cookieSent(first);
                        cookieStr.append(first.getName());
                        cookieStr.append("=");
                        cookieStr.append(first.getValue());
                        for (int iter = 1; iter < c; iter++) {
                            Cookie current = (Cookie) v.elementAt(iter);
                            cookieStr.append(";");
                            cookieStr.append(current.getName());
                            cookieStr.append("=");
                            cookieStr.append(current.getValue());
                            cookieSent(current);
                        }
                        impl.setHeader(connection, cookieHeader, initCookieHeader(cookieStr.toString()));
                    } else {
                        String s = initCookieHeader(null);
                        if (s != null) {
                            impl.setHeader(connection, cookieHeader, s);
                        }
                    }
                } else {
                    String s = initCookieHeader(null);
                    if (s != null) {
                        impl.setHeader(connection, cookieHeader, s);
                    }
                }
            }
            if (shouldInspectCertificates() && canGetSSLCertificates() &&
                    // For iOS only... it needs to use a callback from native code
                    // for checking the SSL certificates - otherwise it will send
                    // empty POST bodies.
                    !Util.getImplementation().checkSSLCertificatesRequiresCallbackFromNative()) {
                sslCertificates = getSSLCertificatesImpl(connection, url);
                // Only when the request asked for it. shouldInspectCertificates() is now
                // also true when the guard pins the host, and running the hook on that
                // basis would let a subclass that deliberately disabled it reject or
                // mutate requests purely because App Shield covers the host. The hook's
                // contract is that it runs when the request opted in.
                if (checkSSLCertificates) {
                    // The legacy flat view, so an app that already pins by overriding it
                    // keeps working; only the guard sees the enriched per-certificate
                    // form.
                    checkSSLCertificates(sslCertificates);
                }
                NetworkGuard certGuard = NetworkManager.getNetworkGuard();
                if (certGuard != null && guardWantsCertificates) {
                    SSLCertificate[] forGuard = guardSSLCertificates(connection, url);
                    certGuard.checkCertificates(this,
                            forGuard == null ? sslCertificates : forGuard);
                }
                if (shouldStop()) {
                    return true;
                }
            }
            if (pinFailure != null) {
                // Raised by the iOS native callback, which can only answer with a
                // boolean. Surfacing it here is what stops a rejected chain from
                // looking like a successful zero-byte response to the caller.
                IOException toThrow = pinFailure;
                pinFailure = null;
                throw toThrow;
            }
            if (isWriteRequest()) {
                progress = NetworkEvent.PROGRESS_TYPE_OUTPUT;
                output = impl.openOutputStream(connection);
                if (shouldStop()) {
                    return true;
                }
                if (NetworkManager.getInstance().hasProgressListeners() && output instanceof BufferedOutputStream) {
                    ((BufferedOutputStream) output).setProgressListener(this);
                }
                if (requestBody != null) {
                    if (shouldWriteUTFAsGetBytes()) {
                        output.write(requestBody.getBytes("UTF-8"));
                    } else {
                        OutputStreamWriter w = null; //NOPMD CloseResource
                        try {
                            w = new OutputStreamWriter(output, "UTF-8");
                            w.write(requestBody);
                            w.flush();
                        } finally {
                            Util.cleanup(w);
                        }
                    }
                } else if (requestBodyData != null) {
                    requestBodyData.appendTo(output);
                } else {
                    buildRequestBody(output);
                }
                if (shouldStop()) {
                    return true;
                }
                if (output instanceof BufferedOutputStream) {
                    ((BufferedOutputStream) output).flushBuffer();
                    if (shouldStop()) {
                        return true;
                    }
                }
            }
            timeSinceLastUpdate = System.currentTimeMillis();
            responseCode = impl.getResponseCode(connection);
            tracerResponded = true;

            if (isCookiesEnabled()) {
                String[] cookies = impl.getHeaderFields("Set-Cookie", connection);
                if (cookies != null && cookies.length > 0) {
                    ArrayList cook = new ArrayList();
                    int clen = cookies.length;
                    for (int iter = 0; iter < clen; iter++) {
                        Cookie coo = parseCookieHeader(cookies[iter]);
                        if (coo != null) {
                            cook.add(coo);
                            cookieReceived(coo);
                        }
                    }
                    impl.addCookie((Cookie[]) cook.toArray(new Cookie[cook.size()]));
                }
            }

            if (responseCode == 304 && cacheMode != CachingMode.OFF) {
                cacheUnmodified();
                claimAnswer();
                return true;
            }

            if (responseCode - 200 < 0 || responseCode - 200 > 100) {
                readErrorCodeHeaders(connection);
                // redirect to new location
                if (followRedirects && (responseCode == 301 || responseCode == 302
                        || responseCode == 303 || responseCode == 307)) {
                    String uri = impl.getHeaderField("location", connection);

                    if (!(uri.startsWith("http://") || uri.startsWith("https://"))) {
                        // relative URI's in the location header are illegal but some sites mistakenly use them
                        url = Util.relativeToAbsolute(url, uri);
                    } else {
                        url = uri;
                    }
                    if (requestArguments != null && url.indexOf('?') > -1) {
                        requestArguments.clear();
                    }

                    if ((responseCode == 302 || responseCode == 303)) {
                        if (this.post && shouldConvertPostToGetOnRedirect()) {
                            this.post = false;
                            setWriteRequest(false);
                        }
                    }

                    impl.cleanup(output);
                    impl.cleanup(connection);
                    connection = null;
                    output = null;
                    if (!onRedirect(url)) {
                        redirecting = true;
                        retry();
                        return false;
                    }
                    return true;
                }

                if (responseCode == 401 && attachedAuthorizer != null
                        && authorizationAttempt == AUTHORIZATION_FIRST) {
                    // The service refused the header an authorizer supplied. Held here,
                    // before any error handling: handleErrorResponseCode() is where the
                    // default error dialog and the application's error handlers are, and a
                    // token that only needed renewing must reach neither. The guard still
                    // sees the refusal, which is how a token layer of its own learns of one.
                    captureGuardHeaders(connection);
                    authorizationPending = true;
                    // Read by whoever waits for this request, as it is for a redirect: the
                    // completion event of this attempt is not the end of the request.
                    retrying = true;
                    return false;
                }
                responseErrorMessge = impl.getResponseMessage(connection);
                boolean last = !isReadResponseForErrors();
                // Nothing follows then, so this is the one time the request is told,
                // unless it was ended a moment ago and told that.
                if (last ? told.compareAndSet(OPEN, TOLD) : told.get() == OPEN) {
                    boolean handled = false;
                    try {
                        handleErrorResponseCode(responseCode, responseErrorMessge);
                        handled = true;
                    } finally {
                        if (last && !handled) {
                            // What it threw is still to be told.
                            told.set(OPEN);
                        }
                    }
                }
                if (last) {
                    // Capture before the early return. A 401/403 is exactly the
                    // response a guard needs to see -- it is how a token layer
                    // learns its token was refused -- and this branch is the
                    // common configuration for the requests that carry one.
                    captureGuardHeaders(connection);
                    return true;
                }
            }
            responseContentType = getHeader(connection, "Content-Type");

            if (cacheMode == CachingMode.SMART || cacheMode == CachingMode.MANUAL
                    || cacheMode == CachingMode.OFFLINE_FIRST) {
                String last = getHeader(connection, "Last-Modified");
                String etag = getHeader(connection, "ETag");
                Preferences.set("cn1MSince" + createRequestURL(), last);
                Preferences.set("cn1Etag" + createRequestURL(), etag);
            }
            readHeaders(connection);
            captureGuardHeaders(connection);
            contentLength = impl.getContentLength(connection);
            timeSinceLastUpdate = System.currentTimeMillis();

            progress = NetworkEvent.PROGRESS_TYPE_INPUT;
            if (isReadRequest()) {
                input = impl.openInputStream(connection);
                if (shouldStop()) {
                    return true;
                }
                if (input instanceof BufferedInputStream) {
                    if (NetworkManager.getInstance().hasProgressListeners()) {
                        ((BufferedInputStream) input).setProgressListener(this);
                    }
                    ((BufferedInputStream) input).setYield(getYield());
                }
                if (!post && (cacheMode == CachingMode.SMART || cacheMode == CachingMode.OFFLINE_FIRST)
                        && destinationFile == null && destinationStorage == null) {
                    byte[] d = Util.readInputStream(input);
                    OutputStream os = null; //NOPMD CloseResource
                    try {
                        os = FileSystemStorage.getInstance().openOutputStream(getCacheFileName());
                        os.write(d);
                    } finally {
                        Util.cleanup(os);
                    }
                    readResponse(new ByteArrayInputStream(d));
                } else {
                    readResponse(input);
                }
                if (shouldAutoCloseResponse()) {
                    if (input != null) {
                        input.close();
                    }
                }
            }
        } catch (IOException ioe) {
            // On iOS the certificate check runs in a native callback that can only
            // answer with a boolean, so the connection fails with a generic error
            // some way after the real cause. Substitute the recorded cause, or the
            // caller sees "connection reset" for what was actually a pin mismatch.
            if (pinFailure != null) {
                IOException cause = pinFailure;
                pinFailure = null;
                // Not a new exception: this is the original pin failure, recorded by the
                // certificate callback because that callback can only answer with a
                // boolean. Rethrowing it here is what preserves its stack trace, rather
                // than losing it behind the generic connection error.
                throw cause; //NOPMD rethrow of the recorded cause, see above
            }
            throw ioe;
        } finally {
            // always cleanup connections/streams even in case of an exception
            impl.cleanup(output);
            impl.cleanup(input);
            impl.cleanup(connection);
            timeSinceLastUpdate = -1;
            input = null;
            output = null;
            connection = null;
            _connection = null;
        }
        if (claimAnswer()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    postResponse();
                }
            });
        }
        return true;
    }

    /// Callback invoked for every cookie received from the server
    ///
    /// #### Parameters
    ///
    /// - `c`: the cookie
    protected void cookieReceived(Cookie c) {
    }

    /// Callback invoked for every cookie being sent to the server
    ///
    /// #### Parameters
    ///
    /// - `c`: the cookie
    protected void cookieSent(Cookie c) {
    }

    /// Allows subclasses to inject cookies into the request
    ///
    /// #### Parameters
    ///
    /// - `cookie`: the cookie that the implementation is about to send or null for no cookie
    ///
    /// #### Returns
    ///
    /// new cookie or the value of cookie
    protected String initCookieHeader(String cookie) {
        return cookie;
    }

    /// Returns the response code for this request, this is only relevant after the request completed and
    /// might contain a temporary (e.g. redirect) code while the request is in progress
    ///
    /// #### Returns
    ///
    /// the response code
    public int getResponseCode() {
        return responseCode;
    }

    /// Returns the response code for this request, this is only relevant after the request completed and
    /// might contain a temporary (e.g. redirect) code while the request is in progress
    ///
    /// #### Returns
    ///
    /// the response code
    ///
    /// #### Deprecated
    ///
    /// misspelled method name please use getResponseCode
    public int getResposeCode() {
        return responseCode;
    }

    /// This mimics the behavior of browsers that convert post operations to get operations when redirecting a
    /// request.
    ///
    /// #### Returns
    ///
    /// defaults to true, this case be modified by subclasses
    protected boolean shouldConvertPostToGetOnRedirect() {
        return true;
    }

    /// Allows reading the headers from the connection by calling the getHeader() method.
    ///
    /// #### Parameters
    ///
    /// - `connection`: used when invoking getHeader
    ///
    /// #### Throws
    ///
    /// - `java.io.IOException`: thrown on failure
    protected void readHeaders(Object connection) throws IOException {
    }

    /// Values of the headers the installed [NetworkGuard] asked for, captured while the connection
    /// is still open because it is closed before `afterResponse` runs.
    private String[] guardHeaders;

    /// Whether the current attempt got far enough to have a response of its own. Guards the
    /// reuse case: without it a retained response code from an earlier attempt is reported
    /// as though it belonged to this one.
    private boolean guardResponseCaptured;

    private void captureGuardHeaders(Object connection) {
        NetworkGuard guard = NetworkManager.getNetworkGuard();
        guardHeaders = null;
        guardResponseCaptured = true;
        if (guard == null) {
            return;
        }
        try {
            String[] names = guard.interestingResponseHeaders();
            if (names == null || names.length == 0) {
                return;
            }
            String[] values = new String[names.length];
            for (int i = 0; i < names.length; i++) {
                values[i] = getHeader(connection, names[i]);
            }
            guardHeaders = values;
        } catch (Throwable t) {
            // Diagnostics for the guard must never fail the request.
            Log.e(t);
        }
    }

    String[] getGuardHeaders() {
        return guardHeaders;
    }

    /// True when this attempt actually observed a response, so its code and headers describe
    /// this request rather than a previous use of the same object.
    boolean hasGuardResponse() {
        return guardResponseCaptured;
    }

    /// Allows reading the headers from the connection by calling the getHeader() method when a response that isn't 200 OK is sent.
    ///
    /// #### Parameters
    ///
    /// - `connection`: used when invoking getHeader
    ///
    /// #### Throws
    ///
    /// - `java.io.IOException`: thrown on failure
    protected void readErrorCodeHeaders(Object connection) throws IOException {
    }

    /// Returns the HTTP header field for the given connection, this method is only guaranteed to work
    /// when invoked from the readHeaders method.
    ///
    /// #### Parameters
    ///
    /// - `connection`: the connection to the network
    ///
    /// - `header`: the name of the header
    ///
    /// #### Returns
    ///
    /// the value of the header
    ///
    /// #### Throws
    ///
    /// - `java.io.IOException`: thrown on failure
    protected String getHeader(Object connection, String header) throws IOException {
        return Util.getImplementation().getHeaderField(header, connection);
    }

    /// Returns the HTTP header field for the given connection, this method is only guaranteed to work
    /// when invoked from the readHeaders method. Unlike the getHeader method this version works when
    /// the same header name is declared multiple times.
    ///
    /// #### Parameters
    ///
    /// - `connection`: the connection to the network
    ///
    /// - `header`: the name of the header
    ///
    /// #### Returns
    ///
    /// the value of the header
    ///
    /// #### Throws
    ///
    /// - `java.io.IOException`: thrown on failure
    protected String[] getHeaders(Object connection, String header) throws IOException {
        return Util.getImplementation().getHeaderFields(header, connection);
    }

    /// Returns the HTTP header field names for the given connection, this method is only guaranteed to work
    /// when invoked from the readHeaders method.
    ///
    /// #### Parameters
    ///
    /// - `connection`: the connection to the network
    ///
    /// #### Returns
    ///
    /// the names of the headers
    ///
    /// #### Throws
    ///
    /// - `java.io.IOException`: thrown on failure
    protected String[] getHeaderFieldNames(Object connection) throws IOException {
        return Util.getImplementation().getHeaderFieldNames(connection);
    }

    /// Returns the amount of time to yield for other processes, this is an implicit
    /// method that automatically generates values for lower priority connections
    ///
    /// #### Returns
    ///
    /// yield duration or -1 for no yield
    protected int getYield() {
        if (priority > PRIORITY_NORMAL) {
            return -1;
        }
        if (priority == PRIORITY_NORMAL) {
            return 20;
        }
        return 40;
    }

    /// Indicates whether the response stream should be closed automatically by
    /// the framework (defaults to true), this might cause an issue if the stream
    /// needs to be passed to a separate thread for reading.
    ///
    /// #### Returns
    ///
    /// true to close the response stream automatically.
    protected boolean shouldAutoCloseResponse() {
        return true;
    }

    /// Parses a raw cookie header and returns a cookie object to send back at the server
    ///
    /// #### Parameters
    ///
    /// - `h`: raw cookie header
    ///
    /// #### Returns
    ///
    /// the cookie object
    private Cookie parseCookieHeader(String h) {
        String lowerH = h.toLowerCase();

        Cookie c = new Cookie();
        int edge = h.indexOf(';');
        int equals = h.indexOf('=');
        if (equals < 0) {
            return null;
        }
        c.setName(h.substring(0, equals));
        if (edge < 0) {
            c.setValue(h.substring(equals + 1));
            c.setDomain(Util.getImplementation().getURLDomain(url));
            return c;
        } else {
            c.setValue(h.substring(equals + 1, edge));
        }

        int index = lowerH.indexOf("domain=");
        if (index > -1) {
            String domain = h.substring(index + 7);
            index = domain.indexOf(';');
            if (index != -1) {
                domain = domain.substring(0, index);
            }

            // Fix for https://github.com/codenameone/CodenameOne/issues/3565
            if (domain.startsWith(".")) {
                domain = domain.substring(1);
            }

            if (url.indexOf(domain) < 0) { //if (!hc.getHost().endsWith(domain)) {
                Log.p("Warning: Cookie tried to set to another domain");
                c.setDomain(Util.getImplementation().getURLDomain(url));
            } else {
                c.setDomain(domain);
            }
        } else {
            c.setDomain(Util.getImplementation().getURLDomain(url));
        }

        index = lowerH.indexOf("path=");
        if (index > -1) {
            String path = h.substring(index + 5);
            index = path.indexOf(';');
            if (index > -1) {
                path = path.substring(0, index);
            }

            if (Util.getImplementation().getURLPath(url).indexOf(path) != 0) { //if (!hc.getHost().endsWith(domain)) {
                c.setPath(path);
            }
        }

        // Check for secure and httponly.
        // SJH NOTE:  It would be better to rewrite this whole method to
        // split it up this way, rather than do the domain and path
        // separately.. but this is a patch job to just get secure
        // path, and httponly working... don't want to break any existing
        // code for now.
        java.util.List parts = StringUtil.tokenize(lowerH, ';');
        for (int i = 0; i < parts.size(); i++) {
            String part = (String) parts.get(i);
            part = part.trim();
            if (part.indexOf("secure") == 0) {
                c.setSecure(true);
            } else if (part.indexOf("httponly") == 0) {
                c.setHttpOnly(true);
            } else if (part.indexOf("expires") == 0) {
                //SimpleDateFormat format = new SimpleDateFormat("EEE, dd-MMM-yyyy HH:mm:ss z");
                String date = part.substring(part.indexOf("=") + 1);
                Date dt = parseDate(date,
                        "EEE, dd-MMM-yyyy HH:mm:ss z",
                        "EEE dd-MMM-yyyy HH:mm:ss z",
                        "EEE, dd MMM yyyy HH:mm:ss z",
                        "EEE dd MMM yyyy HH:mm:ss z",
                        "EEE, dd-MMM-yyyy HH:mm:ss Z",
                        "EEE dd-MMM-yyyy HH:mm:ss Z",
                        "EEE, dd MMM yyyy HH:mm:ss Z",
                        "EEE dd MMM yyyy HH:mm:ss Z",
                        "EEE, dd-MMM-yy HH:mm:ss z",
                        "EEE dd-MMM-yy HH:mm:ss z",
                        "EEE, dd MMM yy HH:mm:ss z",
                        "EEE dd MMM yy HH:mm:ss z",
                        "EEE, dd-MMM-yy HH:mm:ss Z",
                        "EEE dd-MMM-yy HH:mm:ss Z",
                        "EEE, dd MMM yy HH:mm:ss Z",
                        "EEE dd MMM yy HH:mm:ss Z",
                        "dd-MMM-yy HH:mm:ss z",
                        "EEE, dd-MMM-yy HH:mm:ss z"
                );
                if (dt != null) {
                    c.setExpires(dt.getTime());
                } else {
                    if ("true".equals(Display.getInstance().getProperty("com.codename1.io.ConnectionRequest.throwExceptionOnFailedCookieParse", "false"))) {
                        throw new RuntimeException("Failed to parse expires date " + date + " for cookie");
                    } else {
                        Log.p("Failed to parse expires date " + date + " for cookie", Log.WARNING);
                    }
                }
            }
        }


        return c;
    }

    private Date parseDate(String date, String... formats) {
        for (String format : formats) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(format);
                return sdf.parse(date);
            } catch (ParseException t) { // NOPMD EmptyCatchBlock
                // swallow the exception
            }
        }
        return null;

    }

    /// Handles IOException thrown when performing a network operation
    ///
    /// #### Parameters
    ///
    /// - `err`: the exception thrown
    protected void handleIOException(IOException err) {
        handleException(err);
    }

    /// Handles an exception thrown when performing a network operation
    ///
    /// #### Parameters
    ///
    /// - `err`: the exception thrown
    protected void handleRuntimeException(RuntimeException err) {
        handleException(err);
    }

    /// Whether a request hears of its own failure before the error listeners of `NetworkManager`, which
    /// then hear only of what it leaves to them. Error statuses always go that way, exceptions with
    /// the `modernDefaults` build hint.
    static boolean isAskedFirst() {
        return "true".equals(Display.getInstance().getProperty("modernDefaults", "false"));
    }

    /// Handles an exception thrown when performing a network operation, the default
    /// implementation shows a retry dialog.
    ///
    /// With the `modernDefaults` build hint, which new projects have, this is asked first: an exception
    /// that a listener of this request or an override handles goes no further. The default passes it
    /// on to the error listeners of `NetworkManager`, such as the one that calls
    /// `com.codename1.system.Lifecycle#handleNetworkError(NetworkEvent)`, and shows the dialog when none of them
    /// consumes it. Without the hint those listeners are asked first.
    ///
    /// #### Parameters
    ///
    /// - `err`: the exception thrown
    protected void handleException(Exception err) {
        if (exceptionListeners != null) {
            if (!isKilled() && !listenersTold) {
                NetworkEvent n = new NetworkEvent(this, err);
                exceptionListeners.fireActionEvent(n);
            }
            return;
        }
        if (!failSilently && isAskedFirst() && NetworkManager.getInstance().handleException(this, err)) {
            return;
        }
        if (killed || failSilently) {
            failureException = err;
            return;
        }
        Log.e(err);
        if (silentRetryCount > 0) {
            silentRetryCount--;
            NetworkManager.getInstance().resetAPN();
            retry();
            return;
        }
        if (Display.isInitialized() && !Display.getInstance().isMinimized() &&
                Dialog.show("Exception", err.toString() + ": for URL " + url + "\n" + err.getMessage(), "Retry", "Cancel")) {
            retry();
        } else {
            retrying = false;
            killed = true;
        }
    }

    /// Checks to see if the platform supports getting SSL certificates.
    ///
    /// #### Returns
    ///
    /// True if the platform supports getting SSL certificates.
    public boolean canGetSSLCertificates() {
        return Util.getImplementation().canGetSSLCertificates();
    }

    /// Gets the server's SSL certificates for this requests.  If this connection request
    /// does not have any certificates available, it returns an array of size 0.
    ///
    /// #### Returns
    ///
    /// The server's SSL certificates.   If not available, an empty array.
    public SSLCertificate[] getSSLCertificates() throws IOException {
        if (sslCertificates == null) {
            if (_connection != null && Util.getImplementation().checkSSLCertificatesRequiresCallbackFromNative()) {
                // On iOS we need to do some contortions to get the SSL certificates there at the right time.
                // The _connection object will only be set while a connection is in progress.
                // It is a reference to the native connection object.
                // The native certificate callback will be triggered in the iOS port after it has set its SSL certificates
                // so they should be available.

                sslCertificates = getSSLCertificatesImpl(_connection, url);
            }

        }
        if (sslCertificates == null) {
            sslCertificates = new SSLCertificate[0];
        }
        return sslCertificates;
    }

    /// Parses the richer per-certificate form of the platform's certificate list.
    ///
    /// Entries arrive as `algorithm:value`, exactly as in the flat form, with a `CHAIN:<n>`
    /// delimiter starting each certificate's group. Anything before the first delimiter is treated
    /// as the leaf, so a port that reports digests without grouping still yields usable data.
    static SSLCertificate[] parseGroupedCertificates(String[] entries) {
        if (entries == null) {
            // A port that returns null here would otherwise surface as an NPE on
            // the network path, i.e. as an unrelated connection failure.
            return new SSLCertificate[0];
        }
        Vector out = new Vector();
        SSLCertificate current = null;
        int index = 0;
        for (String entry : entries) {
            if (entry == null) {
                continue;
            }
            int splitPos = entry.indexOf(':');
            if (splitPos == -1) {
                continue;
            }
            String algorithm = entry.substring(0, splitPos);
            String value = entry.substring(splitPos + 1);
            if ("CHAIN".equals(algorithm)) {
                current = new SSLCertificate();
                try {
                    current.chainIndex = Integer.parseInt(value);
                } catch (NumberFormatException nfe) {
                    current.chainIndex = index;
                }
                index++;
                out.addElement(current);
                continue;
            }
            if (current == null) {
                current = new SSLCertificate();
                current.chainIndex = index++;
                out.addElement(current);
            }
            if ("SPKI-SHA-256".equals(algorithm)) {
                current.publicKeyDigest = value;
                current.publicKeyDigestAlgorithm = "SHA-256";
            } else if (current.certificateUniqueKey == null) {
                current.certificateAlgorithm = algorithm;
                current.certificateUniqueKey = value;
            }
        }
        SSLCertificate[] arr = new SSLCertificate[out.size()];
        out.copyInto(arr);
        return arr;
    }

    /// The enriched per-certificate view, or null when this platform or request cannot produce
    /// one. Only the [NetworkGuard] sees this; see [#getSSLCertificatesImpl] for why.
    private SSLCertificate[] guardSSLCertificates(Object connection, String url)
            throws IOException {
        CodenameOneImplementation impl = Util.getImplementation();
        if (!collectPublicKeyDigests || !impl.canGetPublicKeyDigests()) {
            return null;
        }
        SSLCertificate[] enriched =
                parseGroupedCertificates(impl.getSSLCertificatesEx(connection, url));
        // Null, not an empty array, when the richer form produced nothing. Ports return
        // empty on any failure, and the guard reads empty as "no chain available" and
        // fails open -- so a hiccup in the enriched path would silently disable pinning
        // while the flat fingerprints were still perfectly obtainable. Null makes the
        // caller fall back to those instead of to no enforcement.
        return enriched.length == 0 ? null : enriched;
    }

    /// The flat, one-entry-per-fingerprint view every existing caller has always seen.
    ///
    /// Deliberately not the grouped form even when the guard asked for it: grouping yields one
    /// object per certificate and keeps only the first fingerprint, so a hook that pins a SHA-1
    /// value -- or simply counts entries -- would start rejecting a chain it has always accepted.
    /// The enriched view exists for the guard and goes only to the guard.
    private SSLCertificate[] getSSLCertificatesImpl(Object connection, String url) throws IOException {
        CodenameOneImplementation impl = Util.getImplementation();
        String[] sslCerts = impl.getSSLCertificates(connection, url);
        SSLCertificate[] out = new SSLCertificate[sslCerts.length];
        int i = 0;
        for (String sslCertStr : sslCerts) {
            if (sslCertStr == null) {
                continue;
            }
            SSLCertificate sslCert = new SSLCertificate();
            int splitPos = sslCertStr.indexOf(':');
            if (splitPos == -1) {
                continue;
            }

            sslCert.certificateAlgorithm = sslCertStr.substring(0, splitPos);
            sslCert.certificateUniqueKey = sslCertStr.substring(splitPos + 1);
            out[i++] = sslCert;
        }
        return out;

    }

    /// Handles a server response code that is not 200 and not a redirect (unless redirect handling is disabled)
    ///
    /// #### Parameters
    ///
    /// - `code`: the response code from the server
    ///
    /// - `message`: the response message from the server
    protected void handleErrorResponseCode(int code, String message) {
        if (responseCodeListeners != null) {
            if (!isKilled()) {
                NetworkEvent n = new NetworkEvent(this, code, message);
                responseCodeListeners.fireActionEvent(n);
            }
            return;
        }
        if (failSilently) {
            failureErrorCode = code;
            return;
        }

        if (handleErrorCodesInGlobalErrorHandler) {
            if (NetworkManager.getInstance().handleErrorCode(this, code, message)) {
                failureErrorCode = code;
                return;
            }
        }

        Log.p("Unhandled error code: " + code + " for " + url);
        if (Display.isInitialized() && !Display.getInstance().isMinimized() &&
                Dialog.show("Error", code + ": " + message, "Retry", "Cancel")) {
            retry();
        } else {
            retrying = false;
            if (!isReadResponseForErrors()) {
                killed = true;
            }
        }
    }

    /// Retry the current operation in case of an exception. One that was killed is not
    /// sent again, which includes one that made way for an urgent request, or that
    /// timed out on a port without timeouts of its own: its thread can be at it still.
    /// Queue a new request instead.
    public void retry() {
        retrying = true;
        NetworkManager.getInstance().addToQueue(this, true);
    }

    /// This is a callback method that been called when there is a redirect.
    /// **IMPORTANT**
    /// this feature doesn't work on all platforms and currently doesn't work on iOS which always implicitly redirects
    ///
    /// #### Parameters
    ///
    /// - `url`: the url to be redirected
    ///
    /// #### Returns
    ///
    /// true if the implementation would like to handle this by itself
    public boolean onRedirect(String url) {
        return false;
    }

    /// Callback for the server response with the input stream from the server.
    /// This method is invoked on the network thread
    ///
    /// #### Parameters
    ///
    /// - `input`: the input stream containing the response
    ///
    /// #### Throws
    ///
    /// - `IOException`: when a read input occurs
    protected void readResponse(InputStream input) throws IOException {
        if (isKilled()) {
            return;
        }
        if (destinationFile != null) {
            OutputStream o = null; //NOPMD CloseResource
            try {
                o = FileSystemStorage.getInstance().openOutputStream(destinationFile);
                Util.copy(input, o);

                // was the download killed while we downloaded
                if (isKilled()) {
                    FileSystemStorage.getInstance().delete(destinationFile);
                }
            } finally {
                Util.cleanup(o);
            }
        } else {
            if (destinationStorage != null) {
                OutputStream o = null; //NOPMD CloseResource
                try {
                    o = Storage.getInstance().createOutputStream(destinationStorage);
                    Util.copy(input, o);

                    // was the download killed while we downloaded
                    if (isKilled()) {
                        Storage.getInstance().deleteStorageFile(destinationStorage);
                    }
                } finally {
                    Util.cleanup(o);
                }
            } else {
                data = Util.readInputStream(input);
            }
        }
        if (hasResponseListeners() && !isKilled()) {
            fireResponseListener(new NetworkEvent(this, data));
        }
    }

    /// A callback method that's invoked on the EDT after the readResponse() method has finished,
    /// this is the place where developers should change their Codename One user interface to
    /// avoid race conditions that might be triggered by modifications within readResponse.
    /// Notice this method is only invoked on a successful response and will not be invoked in case
    /// of a failure.
    protected void postResponse() {
    }

    /// Creates the request URL mostly for a get request
    ///
    /// #### Returns
    ///
    /// the string of a request
    protected String createRequestURL() {
        if (!post && requestArguments != null) {
            StringBuilder b = new StringBuilder(url);
            Iterator entries = requestArguments.entrySet().iterator();
            if (entries.hasNext()) {
                b.append("?");
            }
            while (entries.hasNext()) {
                Map.Entry entry = (Map.Entry) entries.next();
                String key = (String) entry.getKey();
                Object requestVal = entry.getValue();
                if (requestVal instanceof String) {
                    String value = (String) requestVal;
                    b.append(key);
                    b.append("=");
                    b.append(value);
                    if (entries.hasNext()) {
                        b.append("&");
                    }
                    continue;
                }
                String[] val = (String[]) requestVal;
                int vlen = val.length;
                for (int iter = 0; iter < vlen - 1; iter++) {
                    b.append(key);
                    b.append("=");
                    b.append(val[iter]);
                    b.append("&");
                }
                b.append(key);
                b.append("=");
                b.append(val[vlen - 1]);
                if (entries.hasNext()) {
                    b.append("&");
                }
            }
            return b.toString();
        }
        return url;
    }

    /// Invoked when send body is true, by default sends the request arguments based
    /// on "POST" conventions
    ///
    /// #### Parameters
    ///
    /// - `os`: output stream of the body
    protected void buildRequestBody(OutputStream os) throws IOException {
        if (post && requestArguments != null) {
            StringBuilder val = new StringBuilder();
            Iterator entries = requestArguments.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry entry = (Map.Entry) entries.next();
                String key = (String) entry.getKey();
                Object requestVal = entry.getValue();
                if (requestVal instanceof String) {
                    String value = (String) requestVal;
                    val.append(key);
                    val.append("=");
                    val.append(value);
                    if (entries.hasNext()) {
                        val.append("&");
                    }
                    continue;
                }
                String[] valArray = (String[]) requestVal;
                int vlen = valArray.length;
                for (int iter = 0; iter < vlen - 1; iter++) {
                    val.append(key);
                    val.append("=");
                    val.append(valArray[iter]);
                    val.append("&");
                }
                val.append(key);
                val.append("=");
                val.append(valArray[vlen - 1]);
                if (entries.hasNext()) {
                    val.append("&");
                }
            }
            if (shouldWriteUTFAsGetBytes()) {
                os.write(val.toString().getBytes("UTF-8"));
            } else {
                // Flushed, and not closed: the stream is the caller's. A writer may hold
                // what it was given until it is flushed -- the JDK's does, and the one of
                // the ports built on ParparVM has since it began buffering -- and this one
                // is dropped as the method returns. Without the flush a POST with
                // arguments went out with an empty body on every port that takes this
                // branch (Windows, Linux and Mac): a sign-in form with no name in it.
                OutputStreamWriter w = new OutputStreamWriter(os, "UTF-8"); //NOPMD CloseResource
                w.write(val.toString());
                w.flush();
            }
        }
    }

    /// Returns whether when writing a post body the platform expects something in the form of
    /// string.getBytes("UTF-8") or new OutputStreamWriter(os, "UTF-8").
    protected boolean shouldWriteUTFAsGetBytes() {
        return Util.getImplementation().shouldWriteUTFAsGetBytes();
    }

    /// Kills this request if possible
    public void kill() {
        killed = true;
        //if the connection is in the midle of a reading, stop it to release the
        //resources
        if (input instanceof BufferedInputStream) {
            ((BufferedInputStream) input).stop();
        }
        NetworkManager.getInstance().kill9(this);
    }

    /// Returns true if the request is paused or killed, developers should call this
    /// method periodically to test whether they should quit the current IO operation immediately
    ///
    /// #### Returns
    ///
    /// true if the request is paused or killed
    protected boolean shouldStop() {
        return isPaused() || isKilled();
    }

    /// Return true from this method if this connection can be paused and resumed later on.
    /// A pausable network operation receives a "pause" invocation and is expected to stop
    /// network operations as soon as possible. It will later on receive a resume() call and
    /// optionally start downloading again.
    ///
    /// #### Returns
    ///
    /// false by default.
    protected boolean isPausable() {
        return false;
    }

    /// Invoked to pause this opeation, this method will only be invoked if isPausable() returns true
    /// (its false by default). After this method is invoked current network operations should
    /// be stoped as soon as possible for this class.
    ///
    /// #### Returns
    ///
    /// @return This method can return false to indicate that there is no need to resume this
    /// method since the operation has already been completed or made redundant
    public boolean pause() {
        paused = true;
        return true;
    }

    /// Called when a previously paused operation now has the networking time to resume.
    /// Assuming this method returns true, the network request will be resent to the server
    /// and the operation can resume.
    ///
    /// #### Returns
    ///
    /// @return This method can return false to indicate that there is no need to resume this
    /// method since the operation has already been completed or made redundant
    public boolean resume() {
        paused = false;
        return true;
    }

    /// Returns true for a post operation and false for a get operation
    ///
    /// #### Returns
    ///
    /// the post
    public boolean isPost() {
        return post;
    }

    /// Set to true for a post operation and false for a get operation, this will implicitly
    /// set the method to post/get respectively (which you can change back by setting the method).
    /// The main importance of this method is how arguments are added to the request (within the
    /// body or in the URL) and so it is important to invoke this method before any argument was
    /// added.
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: if invoked after an addArgument call
    public void setPost(boolean post) {
        if (this.post != post && requestArguments != null && !requestArguments.isEmpty()) {
            throw new IllegalStateException("Request method (post/get) can't be modified once arguments have been assigned to the request");
        }
        this.post = post;
        if (this.post) {
            setWriteRequest(true);
        }
    }

    /// Add an argument to the request response
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    private void addArg(String key, Object value) {
        if (requestBody != null) {
            throw new IllegalStateException("Request body and arguments are mutually exclusive, you can't use both");
        }
        if (requestArguments == null) {
            requestArguments = new LinkedHashMap();
        }
        if (value == null || key == null) {
            return;
        }
        if (post) {
            // this needs to be implicit for a post request with arguments
            setWriteRequest(true);
        }
        requestArguments.put(key, value);
    }

    /// Add an argument to the request response
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    ///
    /// #### Deprecated
    ///
    /// use the version that accepts a string instead
    public void addArgument(String key, byte[] value) {
        key = key.intern();
        if (post) {
            addArg(Util.encodeBody(key), Util.encodeBody(value));
        } else {
            addArg(Util.encodeUrl(key), Util.encodeUrl(value));
        }
    }

    /// Removes the given argument from the request
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument no longer used
    public void removeArgument(String key) {
        if (requestArguments != null) {
            requestArguments.remove(key);
        }
    }

    /// Removes all arguments
    public void removeAllArguments() {
        requestArguments = null;
    }

    /// Add an argument to the request response without encoding it, this is useful for
    /// arguments which are already encoded
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgumentNoEncoding(String key, String value) {
        addArg(key, value);
    }

    /// Add an argument to the request response as an array of elements, this will
    /// trigger multiple request entries with the same key, notice that this doesn't implicitly
    /// encode the value
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgumentNoEncoding(String key, String[] value) {
        if (value == null || value.length == 0) {
            return;
        }
        if (value.length == 1) {
            addArgumentNoEncoding(key, value[0]);
            return;
        }
        // copying the array to prevent mutation
        String[] v = new String[value.length];
        System.arraycopy(value, 0, v, 0, value.length);
        addArg(key, v);
    }

    /// Add an argument to the request response as an array of elements, this will
    /// trigger multiple request entries with the same key, notice that this doesn't implicitly
    /// encode the value
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgumentNoEncodingArray(String key, String... value) {
        addArgumentNoEncoding(key, value);
    }

    /// Add an argument to the request response
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgument(String key, String value) {
        if (post) {
            addArg(Util.encodeBody(key), Util.encodeBody(value));
        } else {
            addArg(Util.encodeUrl(key), Util.encodeUrl(value));
        }
    }

    /// Add an argument to the request response as an array of elements, this will
    /// trigger multiple request entries with the same key
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgumentArray(String key, String... value) {
        addArgument(key, value);
    }

    /// Add an argument to the request response as an array of elements, this will
    /// trigger multiple request entries with the same key
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArgument(String key, String[] value) {
        // copying the array to prevent mutation
        String[] v = new String[value.length];
        if (post) {
            int vlen = value.length;
            for (int iter = 0; iter < vlen; iter++) {
                v[iter] = Util.encodeBody(value[iter]);
            }
            addArg(Util.encodeBody(key), v);
        } else {
            int vlen = value.length;
            for (int iter = 0; iter < vlen; iter++) {
                v[iter] = Util.encodeUrl(value[iter]);
            }
            addArg(Util.encodeUrl(key), v);
        }
    }

    /// Add an argument to the request response as an array of elements, this will
    /// trigger multiple request entries with the same key
    ///
    /// #### Parameters
    ///
    /// - `key`: the key of the argument
    ///
    /// - `value`: the value for the argument
    public void addArguments(String key, String... value) {
        if (value.length == 1) {
            addArgument(key, value[0]);
        } else {
            addArgument(key, value);
        }
    }

    /// #### Returns
    ///
    /// the contentType
    public String getContentType() {
        return contentType;
    }

    /// #### Parameters
    ///
    /// - `contentType`: the contentType to set
    public void setContentType(String contentType) {
        contentTypeSetExplicitly = true;
        this.contentType = contentType;
    }

    /// #### Returns
    ///
    /// the writeRequest
    public boolean isWriteRequest() {
        return writeRequest;
    }

    /// #### Parameters
    ///
    /// - `writeRequest`: the writeRequest to set
    public void setWriteRequest(boolean writeRequest) {
        this.writeRequest = writeRequest;
    }

    /// #### Returns
    ///
    /// the readRequest
    public boolean isReadRequest() {
        return readRequest;
    }

    /// #### Parameters
    ///
    /// - `readRequest`: the readRequest to set
    public void setReadRequest(boolean readRequest) {
        this.readRequest = readRequest;
    }

    /// #### Returns
    ///
    /// the paused
    protected boolean isPaused() {
        return paused;
    }

    /// #### Parameters
    ///
    /// - `paused`: the paused to set
    protected void setPaused(boolean paused) {
        this.paused = paused;
    }

    /// #### Returns
    ///
    /// the killed
    protected boolean isKilled() {
        return killed;
    }

    /// #### Parameters
    ///
    /// - `killed`: the killed to set
    protected void setKilled(boolean killed) {
        this.killed = killed;
    }

    /// The priority of this connection based on the constants in this class
    ///
    /// #### Returns
    ///
    /// the priority
    public byte getPriority() {
        return priority;
    }

    /// The priority of this connection based on the constants in this class
    ///
    /// #### Parameters
    ///
    /// - `priority`: the priority to set
    public void setPriority(byte priority) {
        this.priority = priority;
    }

    /// #### Returns
    ///
    /// the userAgent
    public String getUserAgent() {
        return userAgent;
    }

    /// #### Parameters
    ///
    /// - `userAgent`: the userAgent to set
    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    /// Enables/Disables automatic redirects globally and returns the 302 error code, **IMPORTANT**
    /// this feature doesn't work on all platforms and currently doesn't work on iOS which always implicitly redirects
    ///
    /// #### Returns
    ///
    /// the followRedirects
    public boolean isFollowRedirects() {
        return followRedirects;
    }

    /// Enables/Disables automatic redirects globally and returns the 302 error code, **IMPORTANT**
    /// this feature doesn't work on all platforms and currently doesn't work on iOS which always implicitly redirects
    ///
    /// #### Parameters
    ///
    /// - `followRedirects`: the followRedirects to set
    public void setFollowRedirects(boolean followRedirects) {
        this.followRedirects = followRedirects;
    }

    /// Indicates the timeout for this connection request
    ///
    /// #### Returns
    ///
    /// the timeout
    public int getTimeout() {
        return timeout;
    }

    /// Indicates the timeout for this connection request
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout to set
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    /// This method prevents a manual timeout from occurring when invoked at a frequency faster
    /// than the timeout.
    void updateActivity() {
        timeSinceLastUpdate = System.currentTimeMillis();
    }

    /// Returns the time since the last activity update
    int getTimeSinceLastActivity() {
        // Each is read once: the thread of the request clears them when it is over.
        long last = timeSinceLastUpdate;
        InputStream reading = input; //NOPMD CloseResource
        OutputStream writing = output; //NOPMD CloseResource
        if (last < 0) {
            // It is over, and only its thread is still tidying up.
            return 0;
        }
        if (reading instanceof BufferedInputStream) {
            last = Math.max(last, ((BufferedInputStream) reading).getLastActivityTime());
        }
        if (writing instanceof BufferedOutputStream) {
            last = Math.max(last, ((BufferedOutputStream) writing).getLastActivityTime());
        }
        return (int) (System.currentTimeMillis() - last);
    }

    /// Returns the content length header value
    ///
    /// #### Returns
    ///
    /// the content length
    public int getContentLength() {
        return contentLength;
    }

    /// {@inheritDoc}
    @Override
    public void ioStreamUpdate(Object source, int bytes) {
        if (!isKilled()) {
            NetworkManager.getInstance().fireProgressEvent(this, progress, getContentLength(), bytes);
        }
    }

    /// #### Returns
    ///
    /// the url
    public String getUrl() {
        return url;
    }

    /// #### Parameters
    ///
    /// - `url`: the url to set
    public void setUrl(String url) {
        if (url.indexOf(' ') > -1) {
            url = StringUtil.replaceAll(url, " ", "%20");
        }
        url = url.intern();
        this.url = url;
    }

    /// Adds a listener that would be notified on the CodenameOne thread of a response from the server.
    /// This event is specific to the connection request type and its firing will change based on
    /// how the connection request is read/processed
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void addResponseListener(ActionListener<NetworkEvent> a) {
        if (actionListeners == null) {
            actionListeners = new EventDispatcher();
            actionListeners.setBlocking(false);
        }
        actionListeners.addListener(a);
    }

    /// Removes the given listener
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void removeResponseListener(ActionListener<NetworkEvent> a) {
        if (actionListeners == null) {
            return;
        }
        actionListeners.removeListener(a);
        if (actionListeners.getListenerCollection() == null || actionListeners.getListenerCollection().isEmpty()) {
            actionListeners = null;
        }
    }

    /// Adds a listener that would be notified on the CodenameOne thread of a response code that
    /// is not a 200 (OK) or 301/2 (redirect) response code.
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void addResponseCodeListener(ActionListener<NetworkEvent> a) {
        if (responseCodeListeners == null) {
            responseCodeListeners = new EventDispatcher();
            responseCodeListeners.setBlocking(false);
        }
        responseCodeListeners.addListener(a);
    }

    /// Adds a listener that would be notified on the CodenameOne thread of an exception
    /// in this connection request
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void addExceptionListener(ActionListener<NetworkEvent> a) {
        if (exceptionListeners == null) {
            exceptionListeners = new EventDispatcher();
            exceptionListeners.setBlocking(false);
        }
        exceptionListeners.addListener(a);
    }

    /// Removes the given listener
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void removeResponseCodeListener(ActionListener<NetworkEvent> a) {
        if (responseCodeListeners == null) {
            return;
        }
        responseCodeListeners.removeListener(a);
        if (responseCodeListeners.getListenerCollection() == null || responseCodeListeners.getListenerCollection().isEmpty()) {
            responseCodeListeners = null;
        }
    }

    /// Removes the given listener
    ///
    /// #### Parameters
    ///
    /// - `a`: listener
    public void removeExceptionListener(ActionListener<NetworkEvent> a) {
        if (exceptionListeners == null) {
            return;
        }
        exceptionListeners.removeListener(a);
        if (exceptionListeners.getListenerCollection() == null || exceptionListeners.getListenerCollection().isEmpty()) {
            exceptionListeners = null;
        }
    }

    /// Whether the answer may be told, now or since an earlier call for this attempt:
    /// not after the application killed the request or it was ended. Asked before
    /// the first listener hears of the answer.
    private boolean claimAnswer() {
        if (isKilled()) {
            return false;
        }
        if (!answered.get() && told.compareAndSet(OPEN, TOLD)) {
            answered.set(true);
        }
        return answered.get();
    }

    /// Whether a failure of a request that does not fail silently is to be handled:
    /// not when it was ended and its listeners were told that.
    boolean claimFailure() {
        return answered.get() || told.compareAndSet(OPEN, TOLD);
    }

    /// The network thread's word that a request that fails silently got no answer.
    /// Silence is about the user and the error listeners of every request. A
    /// listener added to this very request asked to be told, and may be all
    /// that somebody is waiting for.
    void failedSilently(Exception err) {
        if (isKilled()) {
            // Whoever killed it knows, and tellEnd() tells of the rest. What it said
            // is the reason, and not what became of the connection then.
            if (failureException == null) {
                failureException = err;
            }
        } else if (told.compareAndSet(OPEN, TOLD)) {
            tell(err, getId());
        } else if (failureException == null && !answered.get()) {
            // It is being ended, and whoever does that is about to say why.
            failureException = err;
        }
    }

    /// Asked by the network manager about a request that it is going to kill: for a
    /// timeout, on a port that has none of its own, or to make way for an urgent
    /// one. Whether somebody is to hear of that, from [#tellEnd]. Nothing else is told
    /// of this attempt then.
    boolean claimEnd() {
        return (failSilently || exceptionListeners != null) && !isKilled() && told.compareAndSet(OPEN, ENDING);
    }

    /// Tells it, after [#claimEnd] said so of the attempt with that number.
    void tellEnd(String why, int attempt) {
        try {
            tell(new IOException(why), attempt);
        } finally {
            if (getId() == attempt) {
                told.compareAndSet(ENDING, ENDED);
            }
        }
    }

    /// Whether [#tellEnd] is still to be over. The attempt is not either until then:
    /// a request queued again meanwhile would hear of the end of the one before.
    boolean isEnding() {
        return told.get() == ENDING;
    }

    /// The threads that call this have other requests to serve, so what a listener or
    /// a handler throws ends here.
    ///
    /// A listener can take longer than its thread waits for it, and the request be
    /// under way again: whoever is left then does not hear of the attempt before.
    private void tell(Exception err, final int attempt) {
        if (getId() != attempt) {
            return;
        }
        failureException = err;
        // The other threads may remove a listener meanwhile.
        EventDispatcher listeners = exceptionListeners;
        if (listeners != null) {
            try {
                listeners.fireActionEvent(new NetworkEvent(this, err) {
                    @Override
                    public boolean isConsumed() {
                        return super.isConsumed() || getId() != attempt;
                    }
                });
            } catch (RuntimeException thrown) {
                Log.e(thrown);
            }
        }
        if (this instanceof HandlesSilentFailure && failSilently && getId() == attempt) {
            listenersTold = true;
            try {
                if (err instanceof IOException) {
                    handleIOException((IOException) err);
                } else if (err instanceof RuntimeException) {
                    handleRuntimeException((RuntimeException) err);
                } else {
                    handleException(err);
                }
            } catch (RuntimeException thrown) {
                Log.e(thrown);
            } finally {
                listenersTold = false;
            }
        }
    }

    /// Returns true if someone is listening to action response events, this is useful
    /// so we can decide whether to bother collecting data for an event in some cases
    /// since building the event object might be memory/CPU intensive.
    ///
    /// #### Returns
    ///
    /// true or false
    protected boolean hasResponseListeners() {
        return actionListeners != null;
    }

    /// Fires the response event to the listeners on this connection. Does nothing when
    /// the request timed out or made way for an urgent one in the meantime, and its
    /// exception listeners were told so.
    ///
    /// #### Parameters
    ///
    /// - `ev`: the event to fire
    protected void fireResponseListener(ActionEvent ev) {
        claimAnswer();
        if (actionListeners != null && told.get() < ENDING) {
            actionListeners.fireActionEvent(ev);
        }
    }

    /// Indicates whether this connection request supports duplicate entries in the request queue
    ///
    /// #### Returns
    ///
    /// the duplicateSupported value
    public boolean isDuplicateSupported() {
        return duplicateSupported;
    }

    /// Indicates whether this connection request supports duplicate entries in the request queue.
    /// One that does not is dropped while an equal one is waiting or running. It is then
    /// complete without an answer, and its listeners are not told
    ///
    /// #### Parameters
    ///
    /// - `duplicateSupported`: the duplicateSupported to set
    public void setDuplicateSupported(boolean duplicateSupported) {
        this.duplicateSupported = duplicateSupported;
    }

    /// {@inheritDoc}
    @Override
    public int hashCode() {
        if (url != null) {
            int i = url.hashCode();
            if (requestArguments != null) {
                i = i ^ requestArguments.hashCode();
            }
            return i;
        }
        return 0;
    }

    /// {@inheritDoc}
    @Override
    public boolean equals(Object o) {
        if (o != null && o.getClass() == getClass()) {
            ConnectionRequest r = (ConnectionRequest) o;

            // interned string comparison
            if (r.url == url) { //NOPMD CompareObjectsWithEquals
                if (requestArguments != null) {
                    if (r.requestArguments != null && requestArguments.size() == r.requestArguments.size()) {
                        Iterator entries = requestArguments.entrySet().iterator();
                        while (entries.hasNext()) {
                            Map.Entry entry = (Map.Entry) entries.next();
                            Object key = entry.getKey();
                            Object value = entry.getValue();
                            Object otherValue = r.requestArguments.get(key);
                            if (!value.equals(otherValue)) {
                                return false;
                            }
                        }
                        return r.killed == killed;
                    }
                } else {
                    if (r.requestArguments == null) {
                        return r.killed == killed;
                    }
                }
            }
        }
        return false;
    }

    void validateImpl() {
        if (url == null) {
            throw new IllegalStateException("URL is null");
        }
        if (url.length() == 0) {
            throw new IllegalStateException("URL is empty");
        }
        validate();
    }

    /// Validates that the request has the required information before being added to the queue
    /// e.g. checks if the URL is null. This method should throw an IllegalStateException for
    /// a case where one of the values required for this connection request is missing.
    /// This method can be overriden by subclasses to add additional tests. It is usefull
    /// to do tests here since the exception will be thrown immediately when invoking addToQueue
    /// which is more intuitive to debug than the alternative.
    protected void validate() {
        if (!url.toLowerCase().startsWith("http")) {
            throw new IllegalStateException("Only HTTP urls are supported!");
        }
    }

    /// A dialog that will be seamlessly disposed once the given request has been completed
    ///
    /// #### Returns
    ///
    /// the disposeOnCompletion
    public Dialog getDisposeOnCompletion() {
        return disposeOnCompletion;
    }

    /// A dialog that will be seamlessly disposed once the given request has been completed
    ///
    /// #### Parameters
    ///
    /// - `disposeOnCompletion`: the disposeOnCompletion to set
    public void setDisposeOnCompletion(Dialog disposeOnCompletion) {
        this.disposeOnCompletion = disposeOnCompletion;
    }

    /// This dialog will be shown when this request enters the network queue
    ///
    /// #### Returns
    ///
    /// the showOnInit
    public Dialog getShowOnInit() {
        return showOnInit;
    }

    /// This dialog will be shown when this request enters the network queue
    ///
    /// #### Parameters
    ///
    /// - `showOnInit`: the showOnInit to set
    public void setShowOnInit(Dialog showOnInit) {
        this.showOnInit = showOnInit;
    }

    /// Indicates the number of times to silently retry a connection that failed
    /// before prompting
    ///
    /// #### Returns
    ///
    /// the silentRetryCount
    public int getSilentRetryCount() {
        return silentRetryCount;
    }

    /// Indicates the number of times to silently retry a connection that failed
    /// before prompting
    ///
    /// #### Parameters
    ///
    /// - `silentRetryCount`: the silentRetryCount to set
    public void setSilentRetryCount(int silentRetryCount) {
        this.silentRetryCount = silentRetryCount;
    }

    /// Indicates that we are uninterested in error handling
    ///
    /// #### Returns
    ///
    /// the failSilently
    public boolean isFailSilently() {
        return failSilently;
    }

    /// Indicates that we are uninterested in error handling: no dialog appears,
    /// and neither [#handleException] nor the error listeners of the
    /// [NetworkManager] are called when there is no connection. A listener added to
    /// this request with [#addExceptionListener] still is, and a request whose
    /// result somebody waits for can pass that on to its own [#handleException], as
    /// `ImageDownloadService` does for its error listeners.
    ///
    /// #### Parameters
    ///
    /// - `failSilently`: the failSilently to set
    public void setFailSilently(boolean failSilently) {
        this.failSilently = failSilently;
    }

    /// When set to true the read response code will happen even for error codes such as 400 and 500
    ///
    /// #### Returns
    ///
    /// the readResponseForErrors
    public boolean isReadResponseForErrors() {
        return readResponseForErrors;
    }

    /// When set to true the read response code will happen even for error codes such as 400 and 500
    ///
    /// #### Parameters
    ///
    /// - `readResponseForErrors`: the readResponseForErrors to set
    public void setReadResponseForErrors(boolean readResponseForErrors) {
        this.readResponseForErrors = readResponseForErrors;
    }

    /// Returns the content type from the response headers
    ///
    /// #### Returns
    ///
    /// the content type
    public String getResponseContentType() {
        return responseContentType;
    }

    /// Returns true if this request is been redirected to a different url
    ///
    /// #### Returns
    ///
    /// true if redirecting
    public boolean isRedirecting() {
        return redirecting;
    }

    /// When set to a none null string saves the response to file system under
    /// this file name
    ///
    /// #### Returns
    ///
    /// the destinationFile
    public String getDestinationFile() {
        return destinationFile;
    }

    /// When set to a none null string saves the response to file system under
    /// this file name
    ///
    /// #### Parameters
    ///
    /// - `destinationFile`: the destinationFile to set
    public void setDestinationFile(String destinationFile) {
        this.destinationFile = destinationFile;
    }

    /// When set to a none null string saves the response to storage under
    /// this file name
    ///
    /// #### Returns
    ///
    /// the destinationStorage
    public String getDestinationStorage() {
        return destinationStorage;
    }

    /// When set to a none null string saves the response to storage under
    /// this file name
    ///
    /// #### Parameters
    ///
    /// - `destinationStorage`: the destinationStorage to set
    public void setDestinationStorage(String destinationStorage) {
        this.destinationStorage = destinationStorage;
    }

    /// #### Returns
    ///
    /// the cookiesEnabled
    public boolean isCookiesEnabled() {
        return cookiesEnabled;
    }

    /// #### Parameters
    ///
    /// - `cookiesEnabled`: the cookiesEnabled to set
    public void setCookiesEnabled(boolean cookiesEnabled) {
        this.cookiesEnabled = cookiesEnabled;
        if (!cookiesEnabled) {
            setUseNativeCookieStore(false);
        }
    }

    /// This method is used to enable streaming of a HTTP request body without
    /// internal buffering, when the content length is not known in advance.
    /// In this mode, chunked transfer encoding is used to send the request body.
    /// Note, not all HTTP servers support this mode.
    /// This mode is supported on Android and the Desktop ports.
    ///
    /// #### Parameters
    ///
    /// - `chunklen`: @param chunklen The number of bytes to write in each chunk. If chunklen
    /// is zero a default value will be used.
    public void setChunkedStreamingMode(int chunklen) {
        this.chunkedStreamingLen = chunklen;
    }

    /// Downloads an image to a specified storage file asynchronously and calls the onSuccessCallback with the resulting image.
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    /// - `onFail`: Callback called if we fail to load the image.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    public void downloadImageToStorage(String storageFile, final SuccessCallback<Image> onSuccess, FailureCallback<Image> onFail, boolean useCache) {
        setDestinationStorage(storageFile);
        downloadImage(onSuccess, onFail, useCache);
    }

    /// Downloads an image to a specified storage file asynchronously returning an AsyncResource that resolves to the resulting image..
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// #### Returns
    ///
    /// AsyncResource that will resolve to the loaded image.
    ///
    public AsyncResource<Image> downloadImageToStorage(String storageFile) {
        return downloadImageToStorage(storageFile, true);
    }

    /// Downloads an image to a specified storage file asynchronously returning an AsyncResource that resolves to the resulting image..
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    /// #### Returns
    ///
    /// AsyncResource that will resolve to the loaded image.
    ///
    public AsyncResource<Image> downloadImageToStorage(String storageFile, boolean useCache) {
        final AsyncResource<Image> out = new AsyncResource<Image>();
        downloadImageToStorage(storageFile, new ImageStorageSuccessCallback(out),
                new ImageStorageFailureCallback(out), useCache);
        return out;
    }

    /// Downloads an image to a specified storage file asynchronously and calls the onSuccessCallback with the resulting image.
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    public void downloadImageToStorage(String storageFile, SuccessCallback<Image> onSuccess, boolean useCache) {
        downloadImageToStorage(storageFile, onSuccess, new CallbackAdapter<Image>(), useCache);
    }

    /// Downloads an image to a specified storage file asynchronously and calls the onSuccessCallback with the resulting image.
    /// This will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    public void downloadImageToStorage(String storageFile, SuccessCallback<Image> onSuccess) {
        downloadImageToStorage(storageFile, onSuccess, new CallbackAdapter<Image>(), true);
    }

    /// Downloads an image to a specified storage file asynchronously and calls the onSuccessCallback with the resulting image.
    /// This will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `storageFile`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    public void downloadImageToStorage(String storageFile, SuccessCallback<Image> onSuccess, FailureCallback<Image> onFail) {
        downloadImageToStorage(storageFile, onSuccess, onFail, true);
    }

    /// Downloads an image to a the file system asynchronously returning an AsyncResource object that resolves to the loaded image..
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    /// #### Returns
    ///
    /// AsyncResource resolving to the downloaded image.
    ///
    public AsyncResource<Image> downloadImageToFileSystem(String file, boolean useCache) {
        final AsyncResource<Image> out = new AsyncResource<Image>();
        downloadImageToFileSystem(file, new ImageFileSystemSuccessCallback(out),
                new ImageFileSystemFailureCallback(out), useCache);
        return out;
    }

    /// Downloads an image to the file system asynchronously returning an AsyncResource object that resolves to the loaded image..
    /// If useCache is true, then this will first try to load the image from Storage if it exists.  This is a wrapper around `boolean)`
    /// with true as the 2nd parameter.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// #### Returns
    ///
    /// AsyncResource resolving to the downloaded image.
    ///
    public AsyncResource<Image> downloadImageToFileSystem(String file) {
        return downloadImageToFileSystem(file, true);
    }

    /// Downloads an image to a the file system asynchronously and calls the onSuccessCallback with the resulting image.
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    /// - `onFail`: Callback called if we fail to load the image.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    public void downloadImageToFileSystem(String file, final SuccessCallback<Image> onSuccess, FailureCallback<Image> onFail, boolean useCache) {
        setDestinationFile(file);
        downloadImage(onSuccess, onFail, useCache);
    }

    /// Downloads an image to a the file system asynchronously and calls the onSuccessCallback with the resulting image.
    /// If useCache is true, then this will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    /// - `useCache`: If true, then this will first check the storage to see if the image is already downloaded.
    ///
    public void downloadImageToFileSystem(String file, SuccessCallback<Image> onSuccess, boolean useCache) {
        downloadImageToFileSystem(file, onSuccess, new CallbackAdapter<Image>(), useCache);
    }

    /// Downloads an image to a the file system asynchronously and calls the onSuccessCallback with the resulting image.
    /// This will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    public void downloadImageToFileSystem(String file, SuccessCallback<Image> onSuccess) {
        downloadImageToFileSystem(file, onSuccess, new CallbackAdapter<Image>(), true);
    }

    /// Downloads an image to a the file system asynchronously and calls the onSuccessCallback with the resulting image.
    /// This will first try to load the image from Storage if it exists.
    ///
    /// #### Parameters
    ///
    /// - `file`: The storage file where the file should be saved.
    ///
    /// - `onSuccess`: Callback called if the image is successfully loaded.
    ///
    /// - `onFail`: Callback called if the image fails to load.
    ///
    public void downloadImageToFileSystem(String file, SuccessCallback<Image> onSuccess, FailureCallback<Image> onFail) {
        downloadImageToFileSystem(file, onSuccess, onFail, true);
    }

    private void downloadImage(final SuccessCallback<Image> onSuccess, final FailureCallback<Image> onFail, boolean useCache) {
        setReadResponseForErrors(false);
        if (useCache) {
            Display.getInstance().scheduleBackgroundTask(new Runnable() {
                @Override
                public void run() {
                    if (getDestinationFile() != null) {
                        String file = getDestinationFile();
                        FileSystemStorage fs = FileSystemStorage.getInstance();
                        // An empty entry is a download still being written by
                        // another request for the same URL, or one that failed:
                        // loading it would hand back an image of no bytes.
                        if (fs.exists(file) && fs.getLength(file) > 0) {
                            try {
                                EncodedImage img = EncodedImage.create(fs.openInputStream(file), (int) fs.getLength(file));
                                CallbackDispatcher.dispatchSuccess(onSuccess, img);
                            } catch (Exception ex) {
                                CallbackDispatcher.dispatchError(onFail, ex);
                            }
                        } else {
                            downloadImage(onSuccess, onFail, false);
                        }
                    } else if (getDestinationStorage() != null) {
                        String file = getDestinationStorage();
                        Storage fs = Storage.getInstance();
                        if (fs.exists(file) && fs.entrySize(file) > 0) {
                            try {
                                EncodedImage img = EncodedImage.create(fs.createInputStream(file), fs.entrySize(file));
                                CallbackDispatcher.dispatchSuccess(onSuccess, img);
                            } catch (Exception ex) {
                                CallbackDispatcher.dispatchError(onFail, ex);
                            }
                        } else {
                            downloadImage(onSuccess, onFail, false);
                        }
                    }
                }
            });

        } else {
            final ActionListener onDownload = new ActionListener<NetworkEvent>() {

                @Override
                public void actionPerformed(NetworkEvent nevt) {
                    int rc = nevt.getResponseCode();
                    if (rc == 200 || rc == 201) {
                        downloadImage(onSuccess, onFail, true);
                    } else {
                        if (nevt.getError() == null) {
                            nevt.setError(new IOException("Failed to get image:  Code was " + nevt.getResponseCode()));
                        }
                        CallbackDispatcher.dispatchError(onFail, nevt.getError());
                    }
                    removeResponseListener(this);
                }


            };
            addResponseListener(onDownload);
            NetworkManager.getInstance().addToQueue(this);
        }

    }

    /// The request body can be used instead of arguments to pass JSON data to a restful request,
    /// it can't be used in a get request and will fail if you have arguments
    ///
    /// #### Returns
    ///
    /// the requestBody
    public String getRequestBody() {
        if (requestBodyData != null) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try {
                requestBodyData.appendTo(baos);
                return new String(baos.toByteArray(), "UTF-8");
            } catch (Exception ex) {
                Log.e(ex);
                throw new RuntimeException("Failed to write request body to string", ex);
            }
        }
        return requestBody;
    }

    /// The request body can be used instead of arguments to pass JSON data to a restful request,
    /// it can't be used in a get request and will fail if you have arguments.
    ///
    /// Notice that invoking this method blocks the `#buildRequestBody(java.io.OutputStream)` method
    /// callback.
    ///
    /// #### Parameters
    ///
    /// - `requestBody`: a string to pass in the post body
    public void setRequestBody(String requestBody) {
        if (requestArguments != null) {
            throw new IllegalStateException("Request body and arguments are mutually exclusive, you can't use both");
        }
        this.requestBody = requestBody;
        this.requestBodyData = null;
    }

    /// The request body can be used instead of arguments to pass JSON data to a restful request,
    /// it can't be used in a get request and will fail if you have arguments.
    ///
    /// Notice that invoking this method blocks the `#buildRequestBody(java.io.OutputStream)` method
    /// callback.
    ///
    /// #### Parameters
    ///
    /// - `data`: a data to pass in the post body
    ///
    public void setRequestBody(Data data) {
        if (requestArguments != null) {
            throw new IllegalStateException("Request body and arguments are mutually exclusive, you can't use both");
        }
        this.requestBody = null;
        this.requestBodyData = data;
    }

    /// The request body can be used instead of arguments to pass JSON data to a restful request,
    /// it can't be used in a get request and will fail if you have arguments
    ///
    /// #### Returns
    ///
    /// the requestBody
    ///
    public Data getRequestBodyData() {
        if (requestBody != null) {
            return new Data() {
                @Override
                public void appendTo(OutputStream output) throws IOException {
                    output.write(requestBody.getBytes("UTF-8"));
                }

                @Override
                public long getSize() throws IOException {
                    return requestBody.getBytes("UTF-8").length;
                }
            };
        }
        return requestBodyData;
    }

    /// Returns error message associated with an error response code
    ///
    /// #### Returns
    ///
    /// the system error message
    public String getResponseErrorMessage() {
        return responseErrorMessge;
    }

    /// There are 5 caching modes:
    ///
    /// - `OFF` is the default, meaning no caching.
    ///
    /// - `SMART` means all get requests are cached intelligently and caching is "mostly" seamless.
    ///
    /// - `MANUAL` means that the developer is responsible for the actual caching but the system will not do a
    /// request on a resource that's already "fresh".
    ///
    /// - `OFFLINE` will fetch data from the cache and wont try to go to the server. It will generate a 404 error
    /// if data isn't available.
    ///
    /// - `OFFLINE_FIRST` works the same way as offline but if data isn't available locally it will try to
    /// connect to the server.
    public enum CachingMode {
        OFF,
        MANUAL,
        SMART,
        OFFLINE,
        OFFLINE_FIRST
    }

    /// Encapsulates an SSL certificate fingerprint.
    ///
    /// SSL Pinning
    ///
    /// The recommended approach to SSL Pinning is to override the `#checkSSLCertificates(com.codename1.io.ConnectionRequest.SSLCertificate[])`
    /// method in your `ConnectionRequest` object, and check the certificates that are provided
    /// as a parameter.  This callback if fired before sending data to the server, but after
    /// the SSL handshake is complete so that you have an opportunity to kill the request before sending
    /// your POST data.
    ///
    /// Example:
    ///
    /// ```java
    /// ConnectionRequest req = new ConnectionRequest() {
    /// @Override
    ///     protected void checkSSLCertificates(ConnectionRequest.SSLCertificate[] certificates) {
    ///         if (!trust(certificates)) {
    ///             // Assume that you've implemented method trust(SSLCertificate[] certs)
    ///             // to tell you whether you trust some certificates.
    ///             this.kill();
    ///         }
    ///     }
    /// };
    /// req.setCheckSSLCertificates(true);
    /// // ...
    /// ```
    ///
    /// #### See also
    ///
    /// - #getSSLCertificates()
    ///
    /// - #canGetSSLCertificates()
    ///
    /// - #isCheckSSLCertificates()
    ///
    /// - #setCheckSSLCertificates(boolean)
    ///
    /// - #checkSSLCertificates(com.codename1.io.ConnectionRequest.SSLCertificate[])
    public static final class SSLCertificate {

        private String certificateUniqueKey;
        private String certificateAlgorithm;
        private String publicKeyDigest;
        private String publicKeyDigestAlgorithm;
        private int chainIndex;

        /// Gets a fingerprint for the SSL certificate encoded using the algorithm
        /// specified by `#getCertificteAlgorithm()`
        public String getCertificteUniqueKey() {
            return certificateUniqueKey;
        }

        /// Gets the algorithm used to encode the fingerprint.  Default is SHA1
        ///
        /// #### Returns
        ///
        /// The algorithm used to encode the certificate fingerprint.
        public String getCertificteAlgorithm() {
            return certificateAlgorithm;
        }

        /// Same value as [#getCertificteUniqueKey()], under a spelling that is not a typo.
        /// The original name is kept because existing code calls it.
        public String getFingerprint() {
            return certificateUniqueKey;
        }

        /// Same value as [#getCertificteAlgorithm()], under a spelling that is not a typo.
        public String getFingerprintAlgorithm() {
            return certificateAlgorithm;
        }

        /// A base64 digest of this certificate's subject public key info, or null when the
        /// platform did not supply one.
        ///
        /// Prefer this over [#getFingerprint()] when pinning. A whole-certificate fingerprint
        /// changes every time the certificate is renewed, even on the same key pair, so pinning it
        /// means an expiry can take the app offline. The public key survives renewal.
        ///
        /// Populated only when something asked for it -- an installed [NetworkGuard] that pins
        /// this host. Otherwise it stays null so existing certificate handling is unaffected.
        public String getPublicKeyDigest() {
            return publicKeyDigest;
        }

        /// The digest algorithm behind [#getPublicKeyDigest()], normally `SHA-256`.
        public String getPublicKeyDigestAlgorithm() {
            return publicKeyDigestAlgorithm;
        }

        /// Position in the chain the server presented; 0 is the leaf. Meaningful only when the
        /// platform reported per-certificate grouping, otherwise 0.
        public int getChainIndex() {
            return chainIndex;
        }

        /// True for the server's own certificate as opposed to an issuer in the chain.
        public boolean isLeaf() {
            return chainIndex == 0;
        }
    }

    private static class ImageStorageSuccessCallback implements SuccessCallback<Image> {
        private final AsyncResource<Image> out;

        public ImageStorageSuccessCallback(AsyncResource<Image> out) {
            this.out = out;
        }

        @Override
        public void onSucess(Image value) {
            if (!out.isDone()) {
                out.complete(value);
            }
        }
    }

    private static class ImageStorageFailureCallback implements FailureCallback<Image> {
        private final AsyncResource<Image> out;

        public ImageStorageFailureCallback(AsyncResource<Image> out) {
            this.out = out;
        }

        @Override
        public void onError(Object sender, Throwable err, int errorCode, String errorMessage) {
            if (!out.isDone()) {
                out.error(err);
            }
        }
    }

    private static class ImageFileSystemSuccessCallback implements SuccessCallback<Image> {
        private final AsyncResource<Image> out;

        public ImageFileSystemSuccessCallback(AsyncResource<Image> out) {
            this.out = out;
        }

        @Override
        public void onSucess(Image value) {
            if (out.isDone()) {
                return;
            }
            out.complete(value);
        }
    }

    private static class ImageFileSystemFailureCallback implements FailureCallback<Image> {
        private final AsyncResource<Image> out;

        public ImageFileSystemFailureCallback(AsyncResource<Image> out) {
            this.out = out;
        }

        @Override
        public void onError(Object sender, Throwable err, int errorCode, String errorMessage) {
            if (out.isDone()) {
                return;
            }
            out.error(err);
        }
    }
}
