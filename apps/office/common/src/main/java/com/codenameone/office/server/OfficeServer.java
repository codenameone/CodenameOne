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
package com.codenameone.office.server;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkEvent;
import com.codename1.io.NetworkManager;
import com.codename1.io.Preferences;
import com.codename1.io.RequestAuthorizer;
import com.codename1.io.Util;
import com.codename1.io.oidc.OidcClient;
import com.codename1.io.oidc.OidcConfiguration;
import com.codename1.io.oidc.OidcRequestAuthorizer;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.PkceChallenge;
import com.codename1.io.oidc.SecureStorageTokenStore;
import com.codename1.io.oidc.TokenStore;
import com.codename1.io.rest.RestClients;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;
import com.codenameone.office.api.AccountApi;
import com.codenameone.office.api.ApiKeysApi;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.KeyApi;
import com.codenameone.office.api.PolicyApi;
import com.codenameone.office.api.PrivacyApi;
import com.codenameone.office.api.ServerSettingsApi;
import com.codenameone.office.api.WorkflowApi;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Map;

/// The Office server this app is signed in to, modeled on Wayline's `Session`.
///
/// [#connect] turns a host name into the server's addresses through its
/// `/.well-known/cn1-office` document and remembers them; [#signIn] is the app-kit's
/// password sign-in (`/login`, then `/oauth2/authorize` with PKCE, then `/oauth2/token`)
/// for the client `office-app`; the tokens are kept in secure storage and attached to every
/// `/api` call. Everything here runs on the EDT.
///
/// Signing in from the JavaScript build is not covered: that needs the page-origin
/// redirect Wayline's web flow uses, and the server registers only the loopback one.
public final class OfficeServer {
    /// The hosted server a build of the app offers to people who have no server of their own,
    /// set as the `office.hostedServer` property (a build hint, or `Display.setProperty`). Null
    /// when none is configured: the development default is never offered to an end user, so
    /// the first-run choice is hidden rather than pointing at `localhost`.
    ///
    /// #### Returns
    ///
    /// the server's address, or null
    public static String hostedServer() {
        String s = com.codename1.ui.Display.getInstance().getProperty(HOSTED_PROPERTY, null);
        if (s == null) {
            return null;
        }
        s = s.trim();
        if (!(s.startsWith("https://") || s.startsWith("http://")) || s.indexOf("://localhost") >= 0
                || s.indexOf("://127.0.0.1") >= 0) {
            return null;
        }
        return s;
    }

    /// The server the app is connected to without anyone choosing one; Connect to Server
    /// remains for any other. In a browser it is the server the page came from: an Office
    /// server serves the web app itself, and a page on any other host finds no server there
    /// and changes nothing. Elsewhere it is the server the build names as
    /// `office.hostedServer`, and otherwise [#DEFAULT_SERVER].
    ///
    /// #### Returns
    ///
    /// the server's address
    public static String defaultServer() {
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        String platform = d.getPlatformName();
        if ("HTML5".equals(platform)) {
            String origin = d.getProperty("browser.window.location.origin", null);
            if (isHttp(origin)) {
                return origin.trim();
            }
        }
        String named = d.getProperty(HOSTED_PROPERTY, null);
        String s = isHttp(named) ? named.trim() : DEFAULT_SERVER;
        return "and".equals(platform) ? onAndroid(s) : s;
    }

    /// Whether the app is a page the server it is connected to served. There the server is
    /// simply where the app came from, so Connect to Server means nothing and is not offered;
    /// a page from any other host still offers it.
    ///
    /// #### Returns
    ///
    /// true in a browser whose page came from the connected server
    public static boolean servesThisPage() {
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        return "HTML5".equals(d.getPlatformName()) && servedFrom(Preferences.get(API_KEY, (String) null),
                d.getProperty("browser.window.location.origin", null));
    }

    // the server's API lives at the page's origin, or under a path of it
    static boolean servedFrom(String apiUrl, String pageOrigin) {
        if (apiUrl == null || !isHttp(pageOrigin)) {
            return false;
        }
        String o = origin(pageOrigin);
        int n = o.length();
        return apiUrl.length() >= n && apiUrl.regionMatches(true, 0, o, 0, n)
                && (apiUrl.length() == n || apiUrl.charAt(n) == '/');
    }

    private static boolean isHttp(String s) {
        if (s == null) {
            return false;
        }
        String t = s.trim();
        return t.regionMatches(true, 0, "http://", 0, 7) || t.regionMatches(true, 0, "https://", 0, 8);
    }

    // localhost on Android is the phone itself, which never runs a server; the computer an
    // emulator runs on is 10.0.2.2 from inside it, and a real phone reaches neither
    static String onAndroid(String address) {
        String[] local = {"://localhost", "://127.0.0.1"};
        for (String l : local) {
            int at = address.indexOf(l);
            if (at > 0) {
                return address.substring(0, at) + "://10.0.2.2" + address.substring(at + l.length());
            }
        }
        return address;
    }

    /// The client the server registers for the app.
    public static final String CLIENT_ID = "office-app";
    /// The redirect the server's app-kit accepts from a native client.
    public static final String REDIRECT_URI = "http://127.0.0.1/callback";
    /// Where the code of a sign-in from a browser is sent: a page on the server that hands
    /// it straight back as JSON. A page cannot read a redirect it did not follow, so the
    /// app in a browser follows this one to the end instead of stopping at the loopback
    /// address the installed app reads its code off. The server registers it beside the
    /// loopback address for this client.
    public static final String WEB_REDIRECT_PATH = "/signin/code";
    /// The server the app connects to by itself ([#defaultServer]): Codename One's cloud
    /// server. Production will be `https://qc.codenameone.com`; until it is up this is the
    /// development server, run with `CN1_PROFILE=dev backend/server.sh run` on its default port.
    public static final String DEFAULT_SERVER = "http://localhost:8080";
    /// The application property that names a hosted server offered on first run.
    public static final String HOSTED_PROPERTY = "office.hostedServer";
    private static final String DISCOVERY = "/.well-known/cn1-office";
    private static final String SESSION_COOKIE = "CN1SESSION";
    private static final String API_KEY = "office.server.api";
    private static final String WS_KEY = "office.server.ws";
    private static final String NAME_KEY = "office.server.name";
    private static final String USER_KEY = "office.server.user";
    // the server's own name for the signed-in account (`/api/me`), which is what the app shows
    private static final String ACCOUNT_KEY = "office.server.account";

    /// Reports a failure.
    public interface Failed {
        /// Called on the EDT.
        ///
        /// #### Parameters
        ///
        /// - `status`: the HTTP status, 0 when the server could not be reached
        /// - `message`: what to show
        void failed(int status, String message);
    }

    private static String base;
    private static OidcRequestAuthorizer authorizer;
    private static OidcClient client;
    private static TokenStore store;
    private static DocumentApi documents;
    private static AccountApi account;
    private static ApiKeysApi apiKeys;
    private static com.codenameone.office.api.GroupsApi groups;
    private static ServerSettingsApi serverSettings;
    private static com.codenameone.office.api.AdminApi adminApi;
    private static com.codenameone.office.api.StorageApi storageApi;
    private static KeyApi keys;
    private static PolicyApi policy;
    private static PrivacyApi privacyApi;
    private static boolean admin;
    private static Runnable onRefused;
    // whether the policy in force is a server's (EDT only); else it is the installed file's
    private static boolean serverPolicy;
    private static WorkflowApi workflows;

    private OfficeServer() {
    }

    /// Whether a server was connected to before, so [#restore] has something to do.
    ///
    /// #### Returns
    ///
    /// true when a server address is remembered
    public static boolean isKnown() {
        return Preferences.get(API_KEY, (String) null) != null;
    }

    /// Picks up the server remembered from an earlier run, and its tokens.
    ///
    /// #### Parameters
    ///
    /// - `done`: called on the EDT with whether there are tokens to use
    public static void restore(final com.codename1.util.SuccessCallback<Boolean> done) {
        String api = Preferences.get(API_KEY, (String) null);
        if (api == null) {
            done.onSucess(Boolean.FALSE);
            return;
        }
        start(api);
        authorizer.load().ready(t -> {
            boolean in = t != null && t.getAccessToken() != null;
            if (in) {
                // start() asked before the stored tokens were read, when nobody looked signed
                // in: an administrator came back from a relaunch as not one, and the
                // organization's policy went unfetched until the app next resumed
                refreshPolicy();
            }
            done.onSucess(Boolean.valueOf(in));
        }).except(err -> done.onSucess(Boolean.FALSE));
    }

    /// Finds the server at a host name and remembers its addresses.
    ///
    /// #### Parameters
    ///
    /// - `host`: a host name, `host:port`, or a full `http(s)://` address
    /// - `done`: called on the EDT once connected
    /// - `failed`: called on the EDT when the host is not an Office server
    public static void connect(String host, final Runnable done, final Failed failed) {
        final String origin = origin(host);
        String refused = plainHttpRefused(origin, com.codename1.ui.Display.getInstance().getPlatformName());
        if (refused != null) {
            failed.failed(0, refused);
            return;
        }
        final Step d = new Step("GET", origin + DISCOVERY);
        d.send(() -> {
            Map<String, Object> json = d.status == 200 ? d.json() : null;
            Object api = json == null ? null : json.get("api");
            Object ws = json == null ? null : json.get("ws");
            if (!(api instanceof String) || !(ws instanceof String)) {
                failed.failed(d.status, d.status == 0 ? "Could not reach " + origin
                        : origin + " is not an Office server.");
                return;
            }
            String apiUrl = resolve(origin, (String) api);
            Preferences.set(API_KEY, apiUrl);
            Preferences.set(WS_KEY, resolve(socketOrigin(origin), (String) ws));
            Object name = json.get("name");
            Preferences.set(NAME_KEY, name instanceof String ? (String) name : origin);
            OfficeConfig.advertised(json);
            start(apiUrl);
            done.run();
        });
    }

    // A phone sends a password to its server, and Android and iOS refuse unencrypted http to
    // anything but the device itself, so such an address would fail as "could not reach" with
    // nothing to say why. A computer on the same desk (localhost, the emulator's 10.0.2.2) is
    // the development case and is let through; the browser and the desktop decide for
    // themselves. Null when the address may be tried.
    static String plainHttpRefused(String origin, String platform) {
        if (!origin.regionMatches(true, 0, "http://", 0, 7) || !("and".equals(platform) || "ios".equals(platform))) {
            return null;
        }
        if (onThisComputer(origin.substring(7))) {
            return null;
        }
        return origin + " is not encrypted (http://), so this app does not send your password to it. "
                + "Use the server's https:// address; whoever runs the server can tell you what it is.";
    }

    // the host part of an http address (after "http://") names this machine
    private static boolean onThisComputer(String rest) {
        String[] local = {"localhost", "127.0.0.1", "10.0.2.2"}; //NOPMD AvoidUsingHardCodedIP - the loopback and the emulator's host, matched, never dialled
        for (String l : local) {
            if (rest.regionMatches(true, 0, l, 0, l.length())
                    && (rest.length() == l.length() || rest.charAt(l.length()) == ':'
                    || rest.charAt(l.length()) == '/')) {
                return true;
            }
        }
        return false;
    }

    // A browser does not refuse a plain http page; it withholds what keeps a sign-in safe
    // (the Web Crypto API, which encrypts the stored tokens) on any http address but this
    // computer's own. The sign-in then got as far as the tokens and stopped at
    // "Signing in..." for good. Null in a page that can keep a sign-in.
    static String insecurePageRefused(String pageOrigin) {
        if (pageOrigin == null || !pageOrigin.regionMatches(true, 0, "http://", 0, 7)
                || onThisComputer(pageOrigin.substring(7))) {
            return null;
        }
        return "This page was opened at " + pageOrigin + ", which is not encrypted (http://). Browsers "
                + "only let a page keep a sign-in at an https:// address or on this computer. Open "
                + "the server's https:// address instead; whoever runs the server can tell you what it is.";
    }

    private static String insecurePage(String server) {
        return inBrowser(server) ? insecurePageRefused(com.codename1.ui.Display.getInstance()
                .getProperty("browser.window.location.origin", null)) : null;
    }

    static String origin(String host) {
        String h = host.trim();
        while (h.endsWith("/")) {
            h = h.substring(0, h.length() - 1);
        }
        if (h.regionMatches(true, 0, "http://", 0, 7) || h.regionMatches(true, 0, "https://", 0, 8)) {
            return h;
        }
        return "https://" + h;
    }

    static String socketOrigin(String origin) {
        if (origin.regionMatches(true, 0, "https://", 0, 8)) {
            return "wss://" + origin.substring(8);
        }
        return "ws://" + origin.substring(origin.indexOf("://") + 3);
    }

    // the discovery document names absolute addresses only when the server knows its
    // public name; otherwise they are paths on the host that was asked
    static String resolve(String origin, String address) {
        if (!address.startsWith("/") && address.indexOf("://") >= 0) {
            return trim(address);
        }
        return trim(origin + (address.startsWith("/") ? address : "/" + address));
    }

    private static String trim(String url) {
        String u = url;
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    /// The store the sign-in tokens are kept in: secure storage, worked off the EDT because
    /// it may block on a keychain prompt. Where there is no secure storage the tokens are
    /// kept for the session only ([SessionTokenStore]), never in plain storage.
    ///
    /// #### Parameters
    ///
    /// - `storage`: the secure storage, or null for the platform's own
    ///
    /// #### Returns
    ///
    /// the store
    static TokenStore tokenStore(com.codename1.security.SecureStorage storage) {
        return new OffEdtTokenStore(new SessionTokenStore(new SecureStorageTokenStore(storage)));
    }

    private static void start(String api) {
        if (store == null) { //NOPMD NonThreadSafeSingleton - EDT only
            store = tokenStore(null);
        }
        if (base != null) {
            NetworkManager.getInstance().setAuthorizer(base + "/api", null);
        }
        base = api;
        client = OidcClient.create(OidcConfiguration.newBuilder()
                        .issuer(base)
                        .authorizationEndpoint(base + "/oauth2/authorize")
                        .tokenEndpoint(base + "/oauth2/token")
                        .revocationEndpoint(base + "/oauth2/revoke")
                        .jwksUri(base + "/oauth2/jwks")
                        .build())
                .setClientId(CLIENT_ID)
                .setRedirectUri(popupRedirect(api))
                .setScopes("openid", "profile")
                .setTokenStore(store)
                .setStoreKey(storeKey(base));
        authorizer = new OidcRequestAuthorizer(client);
        // the refresh token was refused too: this device is signed out, and says so
        authorizer.addSignInRequiredListener((a, reason) -> sessionEnded());
        authorizer.install(base + "/api");
        documents = RestClients.create(DocumentApi.class, base);
        account = RestClients.create(AccountApi.class, base);
        apiKeys = RestClients.create(ApiKeysApi.class, base);
        groups = RestClients.create(com.codenameone.office.api.GroupsApi.class, base);
        serverSettings = RestClients.create(ServerSettingsApi.class, base);
        adminApi = RestClients.create(com.codenameone.office.api.AdminApi.class, base);
        storageApi = RestClients.create(com.codenameone.office.api.StorageApi.class, base);
        keys = RestClients.create(KeyApi.class, base);
        policy = RestClients.create(PolicyApi.class, base);
        privacyApi = RestClients.create(PrivacyApi.class, base);
        workflows = RestClients.create(WorkflowApi.class, base);
        // the last server's rules go with it; the installed policy file is the baseline
        // again. Without a server's policy in force that file's is, and stays: connecting
        // (which a launch does to the default server unasked) once switched it off
        boolean leftServerPolicy = serverPolicy;
        serverPolicy = false;
        if (leftServerPolicy) {
            OrgPolicy.set(null);
            LocalPolicy.applyInstalled();
        }
        OrgPolicy.setPrivacy(null);
        OrgPolicy.setClassRoster(null);
        admin = false;
        refreshPolicy();
    }

    /// Whether the signed-in account administers this server.
    public static boolean isAdmin() {
        return admin && isSignedIn();
    }

    /// Fetches the organization policy into [OrgPolicy]. Until it arrives, or
    /// when the server cannot be reached, the app is unrestricted; the server
    /// still refuses what its policy forbids (sharing, deleting under hold).
    public static void refreshPolicy() {
        if (policy == null || !isSignedIn()) {
            return;
        }
        policy.policy(resp -> {
            if (resp != null && resp.getResponseCode() == 200 && resp.getResponseData() != null) {
                CN.callSerially(() -> {
                    serverPolicy = true;
                    OrgPolicy.set(resp.getResponseData());
                });
            }
        });
        // the privacy policy as it applies to this account (student or staff), so the
        // client hides what the server would refuse anyway
        // the token carries no roles; the settings endpoint answers 200 to an
        // administrator only, which is the role the Server settings command needs
        serverSettings.settings(resp -> {
            boolean ok = resp != null && resp.getResponseCode() == 200;
            CN.callSerially(() -> admin = ok);
        });
        privacyApi.privacy(resp -> {
            if (resp != null && resp.getResponseCode() == 200 && resp.getResponseData() != null) {
                CN.callSerially(() -> OrgPolicy.setPrivacy(resp.getResponseData()));
            }
        });
        // the class roster: who a student under the Classroom preset may reach nearby
        privacyApi.roster(resp -> {
            if (resp != null && resp.getResponseCode() == 200 && resp.getResponseData() != null) {
                java.util.Set<String> names = new java.util.HashSet<String>();
                for (com.codenameone.office.api.LabelDto d : resp.getResponseData()) {
                    if (d != null && d.value() != null) {
                        names.add(d.value());
                    }
                }
                CN.callSerially(() -> OrgPolicy.setClassRoster(names));
            }
        });
    }

    static String storeKey(String server) {
        StringBuilder key = new StringBuilder("office-");
        for (int i = 0; i < server.length(); i++) {
            char c = server.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                key.append(c);
            } else {
                key.append('_').append(Integer.toHexString(c)).append('_');
            }
        }
        return key.toString();
    }

    /// Whether there are tokens for the current server.
    ///
    /// #### Returns
    ///
    /// true when signed in
    public static boolean isSignedIn() {
        OidcTokens t = authorizer == null ? null : authorizer.getTokens();
        return t != null && t.getAccessToken() != null;
    }

    /// The account this device signed in with, as the e-mail address it was typed as; what
    /// a file records as the name behind this device's edits.
    ///
    /// #### Returns
    ///
    /// the account, or `null` when nobody signed in with a password on this device
    public static String user() {
        return Preferences.get(USER_KEY, (String) null);
    }

    /// Who this device is signed in to the server as, the way the server names the account:
    /// what the app shows wherever it says who you are. An organization's sign-in names the
    /// account only through the server, so the name is asked of it after every sign-in.
    ///
    /// #### Returns
    ///
    /// the account, or `null` when this device is not signed in
    public static String accountName() {
        if (!isSignedIn()) {
            return null;
        }
        String a = Preferences.get(ACCOUNT_KEY, (String) null);
        return a != null ? a : user();
    }

    // asks the server who signed in, then carries on whatever it answers: the name is what the
    // app shows, and a sign-in that worked is not undone by a profile that did not load
    private static void fetchAccount(final Runnable then) {
        AccountApi a = account;
        if (a == null) {
            then.run();
            return;
        }
        a.me(resp -> {
            com.codenameone.office.api.UserDto u = resp == null || resp.getResponseCode() != 200
                    ? null : resp.getResponseData();
            if (u != null && u.username() != null && u.username().trim().length() > 0) {
                Preferences.set(ACCOUNT_KEY, u.username().trim());
            }
            then.run();
        });
    }

    /// Opens an account on the server and signs this device in to it, in the app: the server
    /// applies its own rules (who may register, how long a password must be) and its words for
    /// a refusal are passed on as they are.
    ///
    /// #### Parameters
    ///
    /// - `email`: the e-mail address the account is for
    /// - `password`: its password
    /// - `done`: called on the EDT once the account exists and this device is signed in
    /// - `failed`: called on the EDT otherwise, with the server's reason
    public static void register(final String email, final String password, final Runnable done,
            final Failed failed) {
        final String server = base;
        if (server == null) {
            failed.failed(0, "Could not reach the server. Check your connection.");
            return;
        }
        String insecure = insecurePage(server);
        if (insecure != null) {
            failed.failed(0, insecure);
            return;
        }
        final Step reg = new Step("POST", server + "/api/account/register");
        reg.setContentType("application/json");
        reg.setRequestBody("{\"email\":\"" + jsonText(email.trim()) + "\",\"password\":\""
                + jsonText(password) + "\"}");
        reg.send(() -> {
            if (reg.status >= 200 && reg.status < 300) {
                signIn(email, password, done, failed);
                return;
            }
            String why = reg.text();
            failed.failed(reg.status, reg.status == 0 ? "Could not reach the server. Check your connection."
                    : reg.status == 429 ? "Too many tries. Wait a minute and try again."
                    : why.length() > 0 && why.length() < 300 && why.charAt(0) != '<' && why.charAt(0) != '{'
                    ? why : "The server did not open the account (" + reg.status + ").");
        });
    }

    // a string inside a JSON string literal
    private static String jsonText(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                String hex = Integer.toHexString(c);
                b.append("\\u");
                for (int k = hex.length(); k < 4; k++) {
                    b.append('0');
                }
                b.append(hex);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// What runs when the server refuses this device's sign-in (it expired, was revoked, or the
    /// server no longer accepts it): the app then shows itself signed out and offers the
    /// sign-in, instead of failing every request with the old account still on show.
    ///
    /// #### Parameters
    ///
    /// - `r`: called on the EDT, after the tokens are forgotten
    public static void setOnRefused(Runnable r) {
        onRefused = r;
    }

    /// Reports an answer of 401 to a request this device sent signed in. The authorizer has
    /// already tried its refresh token by then; when that failed it ended the session itself,
    /// and this does nothing. A server that refuses even a renewed token has stopped accepting
    /// this device, which is then signed out the same way. Safe to call from any thread.
    public static void refused() {
        CN.callSerially(() -> {
            if (isSignedIn()) {
                sessionEnded();
            }
        });
    }

    // the server no longer accepts this device's sign-in: forget it, then tell the app once
    private static void sessionEnded() {
        signOut();
        Runnable r = onRefused;
        if (r != null) {
            r.run();
        }
    }

    /// The server's name as it describes itself.
    ///
    /// #### Returns
    ///
    /// the name, or `null` before [#connect]
    public static String name() {
        return Preferences.get(NAME_KEY, (String) null);
    }

    /// The relay's address, `ws(s)://.../ws/doc`.
    ///
    /// #### Returns
    ///
    /// the address, or `null` before [#connect]
    public static String socketUrl() {
        return Preferences.get(WS_KEY, (String) null);
    }

    /// The document contract, bound to the current server.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static DocumentApi documents() {
        return documents;
    }

    /// The key contract end-to-end encryption exchanges public and wrapped keys over.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static KeyApi keys() {
        return keys;
    }

    /// The account contract, bound to the current server.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static AccountApi account() {
        return account;
    }

    /// The API key contract, bound to the current server.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static ApiKeysApi apiKeys() {
        return apiKeys;
    }

    /// The groups client: classes, teams, members, invites and rosters.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static com.codenameone.office.api.GroupsApi groups() {
        return groups;
    }

    /// The server settings client, which only an administrator may use.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static ServerSettingsApi serverSettings() {
        return serverSettings;
    }

    /// The administration client: health, storage and accounts.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static com.codenameone.office.api.AdminApi adminApi() {
        return adminApi;
    }

    /// The client for the signed-in account's storage plan.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static com.codenameone.office.api.StorageApi storageApi() {
        return storageApi;
    }

    /// The access token, renewed first when it is about to expire, for a service that sends
    /// its own header rather than going through this server's request authorizer: the
    /// support chat and inbox. Answers on the event dispatch thread, with null signed out.
    ///
    /// #### Parameters
    ///
    /// - `got`: receives the token
    public static void freshAccessToken(final com.codename1.util.SuccessCallback<String> got) {
        if (authorizer == null) {
            got.onSucess(null);
            return;
        }
        final Runnable give = () -> {
            OidcTokens t = authorizer.getTokens();
            got.onSucess(t == null ? null : t.getAccessToken());
        };
        com.codename1.util.AsyncResource<Boolean> renewing = authorizer.prepareAuthorization(null);
        if (renewing == null) {
            give.run();
        } else {
            renewing.ready(ok -> CN.callSerially(give)).except(e -> CN.callSerially(give));
        }
    }

    /// The privacy, label, DLP and audit API.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static PrivacyApi privacy() {
        return privacyApi;
    }

    /// The approval and submission API.
    ///
    /// #### Returns
    ///
    /// the client, or `null` before [#connect]
    public static WorkflowApi workflows() {
        return workflows;
    }

    /// Signs in through the server's own sign-in page in the system browser, with
    /// PKCE. That page offers whatever the server is configured with: its own
    /// accounts, and every OpenID Connect, OAuth 2 or SAML identity provider
    /// (Google, Microsoft Entra ID, Okta, a company's own), so this is the way in
    /// for corporate accounts.
    ///
    /// #### Parameters
    ///
    /// - `done`: called on the EDT once signed in
    /// - `failed`: called on the EDT otherwise
    public static void signInWithBrowser(final Runnable done, final Failed failed) {
        String insecure = insecurePage(base);
        if (insecure != null) {
            failed.failed(0, insecure);
            return;
        }
        client.authorize().ready(tokens -> {
            authorizer.setTokens(tokens);
            // the account name end-to-end encryption needs, from the id token the
            // server just issued; the password path records the e-mail it sent
            String user = userOf(tokens);
            if (user != null) {
                Preferences.set(USER_KEY, user);
            }
            // a first-time sign-in has no policy yet: fetch it now, not on the next launch
            refreshPolicy();
            fetchAccount(done);
        }).except(err -> failed.failed(0, "Signing in did not finish. Try again."));
    }

    /// The account a token set signs in, as the server names its principal: the id
    /// token's `sub`, else its `email`.
    ///
    /// #### Parameters
    ///
    /// - `tokens`: the tokens
    ///
    /// #### Returns
    ///
    /// the account, lower case, or null when there is no id token
    static String userOf(OidcTokens tokens) {
        String jwt = tokens == null ? null : tokens.getIdToken();
        Map<String, Object> claims = jwt == null ? null : OidcTokens.decodeIdTokenClaims(jwt);
        if (claims == null) {
            return null;
        }
        Object v = claims.get("sub");
        if (!(v instanceof String) || ((String) v).trim().length() == 0) {
            v = claims.get("email");
        }
        return v instanceof String && ((String) v).trim().length() > 0 ? asciiLower(((String) v).trim()) : null;
    }

    /// `path` on the current server, as a full address.
    ///
    /// #### Parameters
    ///
    /// - `path`: an absolute path on the server, such as a public link's
    ///
    /// #### Returns
    ///
    /// the address
    public static String address(String path) {
        return base + path;
    }

    /// Signs in with an e-mail and password and keeps the tokens.
    ///
    /// #### Parameters
    ///
    /// - `email`: the account
    /// - `password`: its password
    /// - `done`: called on the EDT once signed in
    /// - `failed`: called on the EDT otherwise
    public static void signIn(String email, String password, final Runnable done, final Failed failed) {
        final String server = base;
        final PkceChallenge pkce = PkceChallenge.generate();
        final String state = PkceChallenge.generate().getVerifier();
        // In a browser the session cookie is the browser's: a script never sees Set-Cookie,
        // and the browser sends the cookie back on its own, to this same origin only.
        final boolean web = inBrowser(server);
        String insecure = insecurePage(server);
        if (insecure != null) {
            failed.failed(0, insecure);
            return;
        }
        final String redirect = web ? server + WEB_REDIRECT_PATH : REDIRECT_URI;
        final Step login = new Step("POST", server + "/login");
        login.addArgument("username", asciiLower(email.trim()));
        login.addArgument("password", password);
        login.send(() -> {
            if (login.status == 0) {
                failed.failed(0, "Could not reach the server. Check your connection.");
                return;
            }
            if (login.status == 429) {
                failed.failed(429, "Too many attempts. Wait a minute and try again.");
                return;
            }
            if (login.status == 401) {
                failed.failed(401, "That e-mail and password do not match an account.");
                return;
            }
            // Only a 401 is a wrong password. A sign-in the server accepted but whose session
            // never reached the app -- the web page that looked for a cookie it is never shown
            // -- said "do not match" too, and sent people to reset a password that was right.
            if (login.status != 200 || (web ? !login.signedIn() : login.session == null)) {
                failed.failed(login.status, "Signing in failed. Try again.");
                return;
            }
            final Step authorize = new Step("GET", server + "/oauth2/authorize");
            authorize.cookie(login.session);
            if (web) {
                // a session that did not take is then refused, not answered with the sign-in page
                authorize.addRequestHeader("Accept", "application/json");
            }
            authorize.addArgument("response_type", "code");
            authorize.addArgument("client_id", CLIENT_ID);
            authorize.addArgument("redirect_uri", redirect);
            authorize.addArgument("scope", "openid profile");
            authorize.addArgument("state", state);
            authorize.addArgument("code_challenge", pkce.getChallenge());
            authorize.addArgument("code_challenge_method", pkce.getMethod());
            authorize.send(() -> {
                // In a browser the redirect was followed to the server's code page, which
                // answers the code and state as JSON; the installed app reads them off it.
                String code = web ? authorize.answer("code") : parameter(authorize.location, "code");
                String returned = web ? authorize.answer("state")
                        : parameter(authorize.location, "state");
                if (code == null || !state.equals(returned)) {
                    failed.failed(authorize.status, "Signing in failed. Try again.");
                    return;
                }
                final Step token = new Step("POST", server + "/oauth2/token");
                token.addArgument("grant_type", "authorization_code");
                token.addArgument("code", code);
                token.addArgument("redirect_uri", redirect);
                token.addArgument("code_verifier", pkce.getVerifier());
                token.addArgument("client_id", CLIENT_ID);
                token.send(() -> {
                    OidcTokens tokens = token.status == 200 ? token.tokens() : null;
                    if (tokens == null || tokens.getAccessToken() == null || !server.equals(base)) {
                        failed.failed(token.status, "Signing in failed. Try again.");
                        return;
                    }
                    authorizer.setTokens(tokens);
                    store.save(storeKey(base), tokens);
                    Preferences.set(USER_KEY, asciiLower(email.trim()));
                    // the browser session was only the way to the code
                    Step end = new Step("POST", server + "/logout");
                    end.cookie(login.session);
                    end.send(() -> { });
                    // a first-time sign-in has no policy yet: fetch it now
                    refreshPolicy();
                    fetchAccount(done);
                });
            });
        });
    }

    /// Forgets the tokens for the current server.
    public static void signOut() {
        SupportChat.signedOut();
        Preferences.delete(USER_KEY);
        Preferences.delete(ACCOUNT_KEY);
        if (authorizer != null) {
            authorizer.signOut();
        }
        serverPolicy = false;
        OrgPolicy.set(null);
        // back to the install's own signed policy file, when it has one
        LocalPolicy.applyInstalled();
    }

    // an e-mail address is the account name, which the server folds the same way
    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return b.toString();
    }

    static String parameter(String url, String name) {
        int query = url == null ? -1 : url.indexOf('?');
        if (query < 0) {
            return null;
        }
        int at = query + 1;
        while (at < url.length()) {
            int end = url.indexOf('&', at);
            if (end < 0) {
                end = url.length();
            }
            if (url.startsWith(name + "=", at)) {
                return Util.decode(url.substring(at + name.length() + 1, end), "UTF-8", false);
            }
            at = end + 1;
        }
        return null;
    }

    /// Whether a sign-in to `server` runs in a browser page that server served, where the
    /// browser keeps the session cookie and follows redirects itself.
    ///
    /// #### Parameters
    ///
    /// - `server`: the server signed in to
    ///
    /// #### Returns
    ///
    /// true in a browser on the server's own origin
    static boolean inBrowser(String server) {
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        return "HTML5".equals(d.getPlatformName())
                && sameOrigin(server, d.getProperty("browser.window.location.origin", null));
    }

    // Where the organization sign-in, opened in the system browser, sends its code. In a
    // browser that is a popup, which can never reach the installed app's loopback address:
    // the port's own redirect page beside the app answers it instead, and the server
    // registers that page for this client (SecurityConfig#webAppRedirect).
    private static String popupRedirect(String api) {
        String page = com.codename1.io.oidc.SystemBrowser.getPlatformRedirectUri();
        return page != null && inBrowser(api) ? page : REDIRECT_URI;
    }

    // the scheme, host and port of both, compared without the path
    static boolean sameOrigin(String server, String pageOrigin) {
        if (!isHttp(server) || !isHttp(pageOrigin)) {
            return false;
        }
        return schemeHostPort(server).equalsIgnoreCase(schemeHostPort(pageOrigin));
    }

    private static String schemeHostPort(String url) {
        String u = url.trim();
        int hostAt = u.indexOf("://") + 3;
        int end = u.indexOf('/', hostAt);
        return end < 0 ? u : u.substring(0, end);
    }

    /// One unauthenticated request of the sign-in, read whatever its status.
    private static final class Step extends ConnectionRequest {
        private static final int TIMEOUT = 20000;
        int status;
        String location;
        String session;
        private byte[] body;
        private Runnable then;
        private boolean reported;

        Step(String method, String url) {
            setUrl(url);
            setHttpMethod(method);
            setPost(!"GET".equals(method));
            setFollowRedirects(false);
            setCookiesEnabled(false);
            setReadResponseForErrors(true);
            setDuplicateSupported(true);
            setFailSilently(true);
            setAuthorizer(RequestAuthorizer.NONE);
            // A server that takes the connection and never answers -- hung, or behind a
            // network that drops the packets -- held the step until the network gave up,
            // which on a plain socket is never: NetworkManager's watchdog abandons a thread
            // blocked waiting for the answer without ending its request. Both limits are
            // since the last byte, so a slow answer that is still arriving is not cut off.
            setTimeout(TIMEOUT);
            setReadTimeout(TIMEOUT);
        }

        void send(Runnable next) {
            then = next;
            final NetworkManager network = NetworkManager.getInstance();
            // A request that fails silently is never handed its own failure: NetworkManager
            // only logs the IOException of a refused connection, a failed lookup or a plain
            // http address iOS will not load, and postResponse() never runs -- the sign-in
            // page then said "Signing in..." for good. Failing silently still keeps the
            // failure away from the global error listeners and the framework's retry dialog:
            // the page says what went wrong in its own words. So the step learns it is over
            // from its own completion event, which NetworkManager fires for every request,
            // answered or not, and on the EDT after an answered one's postResponse().
            network.addProgressListener(new ActionListener<NetworkEvent>() {
                @Override
                public void actionPerformed(NetworkEvent e) {
                    if (e.getConnectionRequest() == Step.this //NOPMD CompareObjectsWithEquals - this request, not an equal one
                            && e.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED) {
                        network.removeProgressListener(this);
                        report();
                    }
                }
            });
            network.addToQueue(this);
        }

        // the session cookie by hand where the app holds it; a browser sends its own
        void cookie(String value) {
            if (value != null && value.length() > 0) {
                addRequestHeader("Cookie", value);
            }
        }

        boolean signedIn() {
            return status == 200 && "true".equals(answer("signedIn"));
        }

        String answer(String name) {
            Map<String, Object> json = json();
            Object value = json == null ? null : json.get(name);
            return value instanceof String || value instanceof Boolean ? String.valueOf(value) : null;
        }

        String text() {
            try {
                return body == null ? "" : new String(body, "UTF-8").trim();
            } catch (java.io.UnsupportedEncodingException e) {
                return "";
            }
        }

        Map<String, Object> json() {
            try {
                return new JSONParser().parseJSON(new InputStreamReader(
                        new ByteArrayInputStream(body == null ? new byte[0] : body), "UTF-8"));
            } catch (IOException malformed) {
                return null;
            }
        }

        OidcTokens tokens() {
            Map<String, Object> json = json();
            return json == null ? null : OidcTokens.fromTokenResponse(json, null);
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            location = getHeader(connection, "Location");
            String[] cookies = getHeaders(connection, "Set-Cookie");
            for (int i = 0; cookies != null && i < cookies.length; i++) {
                if (cookies[i] != null && cookies[i].startsWith(SESSION_COOKIE + "=")) {
                    int end = cookies[i].indexOf(';');
                    session = end < 0 ? cookies[i] : cookies[i].substring(0, end);
                }
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            status = code;
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            if (status == 0) {
                status = getResponseCode();
            }
            body = Util.readInputStream(input);
        }

        @Override
        protected void postResponse() {
            if (status == 0) {
                status = getResponseCode();
            }
            report();
        }

        @Override
        protected void handleException(Exception err) {
            status = 0;
            report();
        }

        private void report() {
            if (!reported) {
                reported = true;
                CN.callSerially(then);
            }
        }
    }
}
