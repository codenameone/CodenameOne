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

import com.codename1.io.Preferences;
import com.codename1.ui.CN;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/// Google Drive on the session a person signed in to Google with: no client id, no OAuth
/// consent screen and no server of ours. The person signs in once, on Google's own page in
/// a small sheet (`GoogleSignIn`), and every Drive call after that is an operation of
/// `google-drive-ops.js` -- one plain script that holds all of them -- run where Google's
/// cookies are, by a `GoogleTransport`: the Quantum Office browser extension in the
/// person's own Safari or Firefox while it is paired and connected (`ExtensionTransport`),
/// else the app's hidden browser (`HiddenBrowserTransport`). What comes
/// back is JSON; `GoogleSessionProvider` turns it into the app's files.
///
/// #### How fragile this is
///
/// Nothing here is a documented Google API contract. The script uses the public Drive v3
/// paths and JSON on `clients6.google.com`, signed the way drive.google.com signs its own
/// requests (`SAPISIDHASH` over the `SAPISID` cookie, `X-Origin`, and the page's own public
/// key, read from the page so a rotated key is picked up). Google can change any of this
/// without notice; the symptom is a refusal on every call, the app then offers to sign in
/// again, and Drive for desktop's folder remains the way in. Every host is a field a test
/// points at a local fake, and nothing in the test suite ever reaches Google.
public final class GoogleWebSession implements GoogleSession {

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
    // where the script sends Drive requests: the cookie-session twin of www.googleapis.com
    private static String api = "https://clients6.google.com";
    // where "Open in browser" opens a Docs, Sheets or Slides file
    private static String docs = "https://docs.google.com";

    private static final String CONNECTED = "office.google.web.connected";
    private static final String ACCOUNT = "office.google.web.account";

    private static final GoogleWebSession INSTANCE = new GoogleWebSession();

    private GoogleTransport transport;
    private int nextId;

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
        INSTANCE.useTransport(null);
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
        return new GoogleSessionProvider(this, shared);
    }

    /// Chooses how the operations reach Google: a paired browser extension, or (null) the
    /// app's hidden browser.
    ///
    /// #### Parameters
    ///
    /// - `t`: the transport, or null for the hidden browser
    public synchronized void useTransport(GoogleTransport t) {
        transport = t;
    }

    private synchronized GoogleTransport transport() {
        if (transport == null) {
            transport = new Preferred(ExtensionTransport.get(), new HiddenBrowserTransport(home, api));
        }
        return transport;
    }

    /// Whether the calls go through the browser extension now: it is paired and connected.
    ///
    /// #### Returns
    ///
    /// true while the extension carries the calls
    public boolean viaExtension() {
        GoogleTransport t = transport();
        return t instanceof Preferred && ((Preferred) t).extension.isConnected();
    }

    /// The browser extension when it is connected, else the hidden browser. The choice is
    /// made before a request is sent and never after: a request the extension took and lost
    /// is not sent again through the hidden browser, since `update` and `create` are not
    /// safe to repeat.
    static final class Preferred implements GoogleTransport {
        final ExtensionTransport extension;
        final GoogleTransport fallback;

        Preferred(ExtensionTransport extension, GoogleTransport fallback) {
            this.extension = extension;
            this.fallback = fallback;
        }

        @Override
        public String exchange(String request) throws IOException {
            return extension.isConnected() ? extension.exchange(request) : fallback.exchange(request);
        }

        @Override
        public void reset() {
            extension.reset();
            fallback.reset();
        }

        @Override
        public void signOut(String signOutPage) {
            // the extension is unpaired; the person's own browser stays signed in to Google
            extension.signOut(signOutPage);
            fallback.signOut(signOutPage);
        }
    }

    /// Records a completed sign-in: the transport starts over on the new cookies and the
    /// account's address is read for Settings. Called on the EDT by the sign-in sheet.
    ///
    /// #### Parameters
    ///
    /// - `done`: run on the EDT once the address is known (or could not be read)
    public void signedIn(final Runnable done) {
        Preferences.set(CONNECTED, true);
        transport().reset();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String who = null;
                try {
                    Object e = call("account", new LinkedHashMap<String, Object>()).get("email");
                    who = e == null ? null : String.valueOf(e);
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

    /// Ends the session: Google's own sign-out page drops the cookies, and the app forgets
    /// the account.
    public void signOut() {
        Preferences.delete(CONNECTED);
        Preferences.delete(ACCOUNT);
        transport().signOut(signOut);
    }

    @Override
    public Map<String, Object> call(String op, Map<String, Object> args) throws IOException {
        if (!isSignedIn()) {
            throw new SignedOut("Not signed in to Google.");
        }
        int id;
        synchronized (this) {
            id = ++nextId;
        }
        StringBuilder req = new StringBuilder("{\"id\":").append(id).append(",\"op\":");
        json(req, op);
        req.append(",\"args\":");
        json(req, args);
        req.append('}');
        GoogleTransport t = transport();
        Map<String, Object> reply = HiddenBrowserTransport.parse(t.exchange(req.toString()));
        if (reply == null) {
            throw new IOException("Google Drive did not answer " + op + ".");
        }
        if ("true".equals(String.valueOf(reply.get("ok")))) {
            Object r = reply.get("result");
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            if (r instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) r).entrySet()) {
                    out.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            return out;
        }
        Object err = reply.get("error");
        Map<?, ?> e = err instanceof Map ? (Map<?, ?>) err : new LinkedHashMap<String, Object>();
        String code = String.valueOf(e.get("code"));
        String message = e.get("message") == null ? "Google Drive refused " + op + "." : String.valueOf(e.get("message"));
        if ("signedOut".equals(code)) {
            t.reset();
            throw new SignedOut(message);
        }
        if ("conflict".equals(code)) {
            throw new RevisionConflictException(message);
        }
        if ("http".equals(code)) {
            Object st = e.get("status");
            int status = st instanceof Number ? ((Number) st).intValue() : 0;
            throw new CloudException(status, message);
        }
        throw new IOException(message);
    }

    // writes strings, numbers, booleans, maps and collections as JSON
    static void json(StringBuilder b, Object v) {
        if (v == null) {
            b.append("null");
        } else if (v instanceof Boolean || v instanceof Number) {
            b.append(v);
        } else if (v instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    b.append(',');
                }
                first = false;
                json(b, String.valueOf(e.getKey()));
                b.append(':');
                json(b, e.getValue());
            }
            b.append('}');
        } else if (v instanceof Collection) {
            b.append('[');
            boolean first = true;
            for (Object o : (Collection<?>) v) {
                if (!first) {
                    b.append(',');
                }
                first = false;
                json(b, o);
            }
            b.append(']');
        } else {
            String s = String.valueOf(v);
            b.append('"');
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
            b.append('"');
        }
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
