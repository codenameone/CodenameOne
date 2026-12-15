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
package com.codenameone.office.storage;

import com.codename1.io.JSONParser;
import com.codename1.io.Preferences;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.CN;
import com.codename1.util.Base64;

import java.io.IOException;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/// Google Drive on the session a person signed in to Google with, inside the app: no client
/// id, no OAuth consent screen and no server of ours. The person signs in once, on Google's
/// own page in a small sheet (`GoogleSignIn`); the browser keeps Google's cookies in its
/// persistent profile; and every Drive request after that is made by a browser nobody
/// sees, sitting on a Drive page, with `fetch()` -- so Google's own cookies, and the
/// header Google's own web client signs its requests with, go with each one. What comes
/// back reaches Java as JSON and Base64, and `GoogleDriveProvider` reads it exactly as it
/// reads the public API: this class is only its `Http` and its `TokenSource`.
///
/// #### How the requests are signed, and how fragile that is
///
/// Nothing here is a documented Google API contract. It is what drive.google.com itself
/// does, observed and described by many third-party clients:
///
/// - The host is `clients6.google.com`, the first-party twin of `www.googleapis.com`, which
///   accepts a cookie session where `www.googleapis.com` wants an OAuth token. The paths and
///   the JSON are the public Drive API v3's (`/drive/v3/files`, `/upload/drive/v3/files`,
///   `.../export`), so the shapes this reads are the documented ones; only the host and the
///   authorisation differ.
/// - `Authorization: SAPISIDHASH <time>_<sha1("<time> <SAPISID> <origin>")>`, with the
///   `SAPISID` cookie, which Google sets readable by page script precisely so its pages can
///   compute this, and `X-Origin` naming the page's origin. Some accounts carry only
///   `__Secure-3PAPISID`; it is used the same way when `SAPISID` is absent.
/// - `key=` is the web client's public API key, read from the Drive page itself (the first
///   `AIza...` string in it) rather than written here, so a key Google rotates is picked up.
///
/// Google can change any of this without notice, and has changed similar internals before.
/// When it does, the symptom is a 401, 403 or 404 on every call: the app then says that
/// Google refused, offers to sign in again, and Drive for desktop's folder (which needs none
/// of this) remains the way in. Every host is a field a test points at a local fake, and
/// nothing in the test suite ever reaches Google.
public final class GoogleWebSession implements Http, CloudProvider.TokenSource {

    /// Google answered as if nobody were signed in: a redirect to the sign-in page, a 401,
    /// or a Drive page with no session cookie. The app shows the sign-in sheet.
    public static final class SignedOut extends IOException {
        private static final long serialVersionUID = 1L;

        /// Creates the failure.
        ///
        /// #### Parameters
        ///
        /// - `message`: what happened
        public SignedOut(String message) {
            super(message);
        }
    }

    // where the hidden browser sits: a Drive page, so the origin, the cookies and the key
    // are Drive's own
    private static String home = "https://drive.google.com/drive/my-drive";
    // Google's sign-in page; the address to come back to follows it, encoded
    private static String signIn = "https://accounts.google.com/ServiceLogin?service=wise&continue=";
    private static String signOut = "https://accounts.google.com/Logout";
    // replaces https://www.googleapis.com in every request GoogleDriveProvider makes
    private static String api = "https://clients6.google.com";
    // where "Open in browser" opens a Docs, Sheets or Slides file
    private static String docs = "https://docs.google.com";

    private static final String PUBLIC_API = "https://www.googleapis.com";
    private static final String CONNECTED = "office.google.web.connected";
    private static final String ACCOUNT = "office.google.web.account";
    private static final String TOKEN = "browser-session";
    private static final int TIMEOUT = 120000;

    private static final GoogleWebSession INSTANCE = new GoogleWebSession();

    private final Object lock = new Object();
    private BrowserComponent browser;
    // guarded by lock
    private boolean loading;
    private boolean ready;
    private String failure;
    private String key;

    private GoogleWebSession() {
    }

    /// The app's one session.
    ///
    /// #### Returns
    ///
    /// the session
    public static GoogleWebSession get() {
        return INSTANCE;
    }

    /// Points the session at other hosts, which a test's local fake answers for.
    ///
    /// #### Parameters
    ///
    /// - `drivePage`: the Drive page the hidden browser sits on
    /// - `signInPage`: the sign-in page, to which the address to return to is appended
    /// - `signOutPage`: the page that ends the session
    /// - `apiHost`: what stands for `https://www.googleapis.com`
    /// - `docsHost`: where Docs, Sheets and Slides open in a browser
    public static void useHosts(String drivePage, String signInPage, String signOutPage, String apiHost,
            String docsHost) {
        home = drivePage;
        signIn = signInPage;
        signOut = signOutPage;
        api = apiHost;
        docs = docsHost;
        INSTANCE.reset();
    }

    /// The Drive page signing in returns to.
    ///
    /// #### Returns
    ///
    /// the address
    public static String drivePage() {
        return home;
    }

    /// The page that signs in, returning to the Drive page.
    ///
    /// #### Returns
    ///
    /// the address
    public static String signInPage() {
        return signIn + enc(home);
    }

    /// Where a Google file opens in a browser.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file's id
    /// - `format`: the office format it exports to: docx, xlsx or pptx
    ///
    /// #### Returns
    ///
    /// the address
    public static String webUrl(String id, String format) {
        String kind = "xlsx".equalsIgnoreCase(format) ? "spreadsheets"
                : "pptx".equalsIgnoreCase(format) ? "presentation" : "document";
        return docs + "/" + kind + "/d/" + id + "/edit";
    }

    /// Whether a sign-in completed and has not been signed out of. The session itself can still
    /// have expired; the first request then fails with `SignedOut`.
    ///
    /// #### Returns
    ///
    /// true after a sign-in
    public boolean isSignedIn() {
        return Preferences.get(CONNECTED, false);
    }

    /// The signed-in account's address, as Drive gave it at sign-in.
    ///
    /// #### Returns
    ///
    /// the address, or null
    public String account() {
        String a = Preferences.get(ACCOUNT, (String) null);
        return a == null || a.length() == 0 ? null : a;
    }

    /// A Drive over this session.
    ///
    /// #### Parameters
    ///
    /// - `shared`: the files shared with the account instead of its own
    ///
    /// #### Returns
    ///
    /// the provider
    public GoogleDriveProvider provider(boolean shared) {
        GoogleDriveProvider p = new GoogleDriveProvider(this, this).namingFolders();
        return shared ? p.sharedWithMe() : p;
    }

    /// Records a completed sign-in: the hidden browser reloads on the new cookies and the
    /// account's address is read for Settings. Called on the EDT by the sign-in sheet.
    ///
    /// #### Parameters
    ///
    /// - `done`: run on the EDT once the address is known (or could not be read)
    public void signedIn(final Runnable done) {
        Preferences.set(CONNECTED, true);
        reset();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String who = null;
                try {
                    who = provider(false).account();
                } catch (IOException ex) {
                    com.codename1.io.Log.p("Google sign-in: no account address: " + ex.getMessage());
                }
                final String found = who;
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (found != null) {
                            Preferences.set(ACCOUNT, found);
                        }
                        if (done != null) {
                            done.run();
                        }
                    }
                });
            }
        }, "office-google-account");
        t.start();
    }

    /// Ends the session: Google's own sign-out page runs in the hidden browser, which drops
    /// the cookies, and the app forgets the account.
    public void signOut() {
        Preferences.delete(CONNECTED);
        Preferences.delete(ACCOUNT);
        synchronized (lock) {
            ready = false;
            loading = false;
            key = null;
        }
        browser().setURL(signOut);
    }

    // the next request loads the Drive page again: after a sign-in, or new hosts
    private void reset() {
        synchronized (lock) {
            ready = false;
            loading = false;
            failure = null;
            key = null;
        }
    }

    @Override
    public String token() {
        // CloudProvider wants a token to send; the session sends cookies instead, and send
        // replaces the bearer header it builds with the session's signature
        return isSignedIn() ? TOKEN : null;
    }

    private BrowserComponent browser() {
        if (browser == null) {
            browser = new BrowserComponent();
            browser.setName("GoogleSession-browser");
            browser.addWebEventListener(BrowserComponent.onLoad, e -> probe());
        }
        return browser;
    }

    // after a page loaded: is it Drive, with a session, and which key does it use
    private void probe() {
        boolean waiting;
        synchronized (lock) {
            waiting = loading;
        }
        if (!waiting) {
            return;
        }
        final String origin = origin(home);
        browser.execute(TIMEOUT, PROBE, new Object[]{origin}, value -> {
            Map<String, Object> m = parse(value == null ? null : value.getValue());
            synchronized (lock) {
                if (!loading) {
                    return;
                }
                if (m == null || !"true".equals(String.valueOf(m.get("home")))) {
                    // the sign-in page, or a Drive page that sent us elsewhere
                    failure = "Google asked to sign in again.";
                } else if (!"true".equals(String.valueOf(m.get("sid")))) {
                    failure = "Google has no session for Drive in this app.";
                } else {
                    Object k = m.get("key");
                    key = k == null || "null".equals(String.valueOf(k)) ? null : String.valueOf(k);
                    ready = true;
                }
                loading = false;
                lock.notifyAll();
            }
        });
    }

    // the page script that answers whether this is the Drive page with a session on it, and
    // which web key it carries
    private static final String PROBE = "(function(){var o=${0};"
            + "var c=document.cookie||'';"
            + "var sid=/(^|; )(SAPISID|__Secure-3PAPISID)=/.test(c);"
            + "var h=document.documentElement?document.documentElement.innerHTML:'';"
            + "var k=h.match(/AIza[0-9A-Za-z_-]{35}/);"
            + "callback.onSuccess(JSON.stringify({home:location.origin===o,sid:sid,key:k?k[0]:null}));})()";

    // the page script that makes one request on the session and answers its status, headers
    // and body (Base64). A redirect is not followed: Google redirects a signed-out request
    // to its sign-in page, and that is reported, never read as the answer
    private static final String FETCH = "(function(){var m=${0},u=${1},hs=JSON.parse(${2}),b=${3};"
            + "function ck(n){var a=(document.cookie||'').split('; ');for(var i=0;i<a.length;i++){"
            + "var p=a[i].indexOf('=');if(p>0&&a[i].substring(0,p)===n){return a[i].substring(p+1);}}return null;}"
            + "function done(o){callback.onSuccess(JSON.stringify(o));}"
            + "var sid=ck('SAPISID')||ck('__Secure-3PAPISID');var o=location.origin;"
            + "function go(auth){if(auth){hs['Authorization']=auth;}hs['X-Origin']=o;hs['X-Goog-AuthUser']='0';"
            + "var body=null;if(b!==null){var s=atob(b);body=new Uint8Array(s.length);"
            + "for(var i=0;i<s.length;i++){body[i]=s.charCodeAt(i);}}"
            + "fetch(u,{method:m,headers:hs,body:body,credentials:'include',redirect:'manual'}).then(function(r){"
            + "if(r.type==='opaqueredirect'){done({s:-302});return;}"
            + "var h={};r.headers.forEach(function(v,k){h[k]=v;});"
            + "return r.arrayBuffer().then(function(ab){var x=new Uint8Array(ab),t='',n=32768;"
            + "for(var i=0;i<x.length;i+=n){t+=String.fromCharCode.apply(null,x.subarray(i,i+n));}"
            + "done({s:r.status,h:h,b:btoa(t)});});}).catch(function(e){done({s:0,e:String(e)});});}"
            + "if(!sid){go(null);return;}var ts=Math.floor(Date.now()/1000);"
            + "crypto.subtle.digest('SHA-1',new TextEncoder().encode(ts+' '+sid+' '+o)).then(function(d){"
            + "var x=new Uint8Array(d),hex='';for(var i=0;i<x.length;i++){hex+=(x[i]<16?'0':'')+x[i].toString(16);}"
            + "go('SAPISIDHASH '+ts+'_'+hex);}).catch(function(e){done({s:0,e:String(e)});});})()";

    // loads the Drive page in the hidden browser, once, and waits for the answer
    private void ensureReady() throws IOException {
        final boolean[] start = new boolean[1];
        synchronized (lock) {
            if (ready) {
                return;
            }
            if (!loading) {
                loading = true;
                failure = null;
                start[0] = true;
            }
        }
        if (start[0]) {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    browser().setURL(home);
                }
            });
        }
        await(new Check() {
            @Override
            public boolean ok() {
                return !loading;
            }
        });
        synchronized (lock) {
            if (!ready) {
                String why = failure == null ? "Google Drive did not load." : failure;
                loading = false;
                throw new SignedOut(why);
            }
        }
    }

    @Override
    public Reply send(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
        if (!isSignedIn()) {
            throw new SignedOut("Not signed in to Google.");
        }
        ensureReady();
        String target = url;
        if (target.startsWith(PUBLIC_API)) {
            target = api + target.substring(PUBLIC_API.length());
        }
        String k;
        synchronized (lock) {
            k = key;
        }
        if (k != null && target.startsWith(api)) {
            target += (target.indexOf('?') < 0 ? "?" : "&") + "key=" + k;
        }
        StringBuilder h = new StringBuilder("{");
        for (Map.Entry<String, String> e : headers.entrySet()) {
            // the bearer CloudProvider builds is replaced by the session's signature
            if ("Authorization".equalsIgnoreCase(e.getKey())) {
                continue;
            }
            if (h.length() > 1) {
                h.append(',');
            }
            h.append(quote(e.getKey())).append(':').append(quote(e.getValue()));
        }
        h.append('}');
        final Object[] params = {method, target, h.toString(), body == null ? null : Base64.encodeNoNewline(body)};
        final String[] answer = new String[1];
        final boolean[] arrived = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                browser().execute(TIMEOUT, FETCH, params, value -> {
                    synchronized (lock) {
                        answer[0] = value == null ? null : value.getValue();
                        arrived[0] = true;
                        lock.notifyAll();
                    }
                });
            }
        });
        await(() -> arrived[0]);
        Map<String, Object> m = parse(answer[0]);
        if (m == null) {
            throw new IOException("Google Drive did not answer " + method + " " + url);
        }
        int status = (int) number(m.get("s"));
        if (status == -302 || status == 401) {
            reset();
            throw new SignedOut("Google asked to sign in again.");
        }
        if (status == 0) {
            throw new IOException("Could not reach Google Drive: " + m.get("e"));
        }
        Map<String, String> back = new LinkedHashMap<String, String>();
        Object hv = m.get("h");
        if (hv instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) hv).entrySet()) {
                back.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
            }
        }
        Object b = m.get("b");
        byte[] data = b == null ? new byte[0] : Base64.decode(String.valueOf(b).getBytes("UTF-8"));
        return new Reply(status, data, back);
    }

    private interface Check {
        boolean ok();
    }

    // waits for the hidden browser under the lock: on the EDT through invokeAndBlock, so the
    // browser's own callbacks, which arrive on the EDT, keep running
    private void await(final Check c) throws IOException {
        final long end = System.currentTimeMillis() + TIMEOUT;
        Runnable wait = new Runnable() {
            @Override
            public void run() {
                synchronized (lock) {
                    while (!c.ok() && System.currentTimeMillis() < end) {
                        try {
                            lock.wait(250);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
            }
        };
        if (CN.isEdt()) {
            CN.invokeAndBlock(wait);
        } else {
            wait.run();
        }
        synchronized (lock) {
            if (!c.ok()) {
                loading = false;
                throw new IOException("Google Drive did not answer in time.");
            }
        }
    }

    private static void onEdt(Runnable r) {
        if (CN.isEdt()) {
            r.run();
        } else {
            CN.callSerially(r);
        }
    }

    private static Map<String, Object> parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            return new JSONParser().parseJSON(new InputStreamReader(
                    new java.io.ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
        } catch (IOException ex) {
            return null;
        }
    }

    private static double number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        try {
            return o == null ? 0 : Double.parseDouble(String.valueOf(o));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < ' ') {
                String hex = Integer.toHexString(c);
                b.append("\\u");
                for (int j = hex.length(); j < 4; j++) {
                    b.append('0');
                }
                b.append(hex);
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /// The origin of an address: its scheme, host and port.
    ///
    /// #### Parameters
    ///
    /// - `url`: the address
    ///
    /// #### Returns
    ///
    /// the origin
    public static String origin(String url) {
        int scheme = url.indexOf("://");
        int path = url.indexOf('/', scheme < 0 ? 0 : scheme + 3);
        return path < 0 ? url : url.substring(0, path);
    }

    private static String enc(String s) {
        return com.codename1.io.Util.encodeUrl(s);
    }
}
