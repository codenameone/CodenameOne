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
import com.codename1.io.Util;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.CN;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Map;

/// Runs `google-drive-ops.js` in a browser inside the app that is never shown, sitting on a
/// Drive page, so its `fetch()` carries Google's cookies from the browser's persistent
/// profile (where `GoogleSignIn` put them). The page's own origin signs the requests and
/// its public key is read from the page. This is the transport that needs nothing
/// installed, and the fallback when the browser extension is not paired.
public final class HiddenBrowserTransport implements GoogleTransport {
    private static final int TIMEOUT = 120000;
    private static String module;

    private final String home;
    private final String api;
    private final Object lock = new Object();
    private BrowserComponent browser;
    // guarded by lock
    private boolean loading;
    private boolean ready;
    private String failure;

    /// Creates the transport.
    ///
    /// #### Parameters
    ///
    /// - `drivePage`: the Drive page the browser sits on
    /// - `apiHost`: the host the script sends Drive requests to
    public HiddenBrowserTransport(String drivePage, String apiHost) {
        home = drivePage;
        api = apiHost;
    }

    @Override
    public void reset() {
        synchronized (lock) {
            ready = false;
            loading = false;
            failure = null;
        }
    }

    @Override
    public void signOut(final String signOutPage) {
        reset();
        onEdt(new Runnable() {
            @Override
            public void run() {
                browser().setURL(signOutPage);
            }
        });
    }

    // the script, read once from the app's resources
    static synchronized String module() throws IOException {
        if (module == null) {
            InputStream in = HiddenBrowserTransport.class.getResourceAsStream("/google-drive-ops.js");
            if (in == null) {
                throw new IOException("google-drive-ops.js is missing from the app");
            }
            try {
                module = new String(Util.readInputStream(in), "UTF-8");
            } finally {
                in.close();
            }
        }
        return module;
    }

    @Override
    public String exchange(String request) throws IOException {
        ensureReady();
        // the module, then one call into it; the page's env: its origin, its key, its cookies
        final String js = module() + "\n;(function(){var h=document.documentElement?"
                + "document.documentElement.innerHTML:'';var k=h.match(/AIza[0-9A-Za-z_-]{35}/);"
                + "function ck(n){var a=(document.cookie||'').split('; ');for(var i=0;i<a.length;i++){"
                + "var p=a[i].indexOf('=');if(p>0&&a[i].substring(0,p)===n){return Promise.resolve(a[i].substring(p+1));}}"
                + "return Promise.resolve(null);}"
                + "GoogleDriveOps.create({api:${1},origin:location.origin,key:k?k[0]:null,cookie:ck,"
                + "fetch:function(u,o){return fetch(u,o);}}).handle(JSON.parse(${0})).then(function(r){"
                + "callback.onSuccess(JSON.stringify(r));});})()";
        final Object[] params = {request, api};
        final String[] answer = new String[1];
        final boolean[] arrived = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                browser().execute(TIMEOUT, js, params, value -> {
                    synchronized (lock) {
                        answer[0] = value == null ? null : value.getValue();
                        arrived[0] = true;
                        lock.notifyAll();
                    }
                });
            }
        });
        await(() -> arrived[0]);
        if (answer[0] == null) {
            throw new IOException("Google Drive did not answer.");
        }
        return answer[0];
    }

    private BrowserComponent browser() {
        if (browser == null) {
            browser = new BrowserComponent();
            browser.setName("GoogleSession-browser");
            browser.addWebEventListener(BrowserComponent.onLoad, e -> probe());
        }
        return browser;
    }

    // after a page loaded: is it Drive, with a session
    private void probe() {
        boolean waiting;
        synchronized (lock) {
            waiting = loading;
        }
        if (!waiting) {
            return;
        }
        browser.execute(TIMEOUT, PROBE, new Object[]{GoogleWebSession.origin(home)}, value -> {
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
                    ready = true;
                }
                loading = false;
                lock.notifyAll();
            }
        });
    }

    // whether this is the Drive page with a session on it
    private static final String PROBE = "callback.onSuccess(JSON.stringify({home:location.origin===${0},"
            + "sid:/(^|; )(SAPISID|__Secure-3PAPISID)=/.test(document.cookie||'')}))";

    // loads the Drive page in the hidden browser, once, and waits for it
    private void ensureReady() throws IOException {
        boolean start = false;
        synchronized (lock) {
            if (ready) {
                return;
            }
            if (!loading) {
                loading = true;
                failure = null;
                start = true;
            }
        }
        if (start) {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    browser().setURL(home);
                }
            });
        }
        await(() -> !loading);
        synchronized (lock) {
            if (!ready) {
                String why = failure == null ? "Google Drive did not load." : failure;
                loading = false;
                throw new GoogleWebSession.SignedOut(why);
            }
        }
    }

    private interface Check {
        boolean ok();
    }

    // waits for the browser under the lock: on the EDT through invokeAndBlock, so the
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

    static Map<String, Object> parse(String json) {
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
}
