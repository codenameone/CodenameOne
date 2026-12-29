/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.webauthn;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.io.NetworkManager;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codename1.util.AsyncResource;
import com.codename1.util.EasyThread;
import com.codename1.util.StringUtil;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Zero-tap sign-in restoration: a user who signed in on their old Android
/// device is signed in on the new one, with no screen and no tap.
///
/// Google Play requires it of every phone and tablet application that lets a
/// user sign in. The mechanism is Credential Manager's Restore Credentials:
/// after sign-in the application creates a *restore key*, a WebAuthn
/// credential the user never sees; Android carries it to the new device in
/// the backup or the device-to-device transfer; on the first launch there the
/// application signs a challenge from its server with it, and the server,
/// having verified the signature against the public key it stored, signs the
/// user in.
///
/// Set the server in `init(Object)` and restore in
/// [com.codename1.system.Lifecycle] `onReady(boolean)`, which runs once the
/// first form is on screen and `start()` has returned; only the first launch
/// needs it, and only when the application has no session of its own:
///
/// ```java
/// RestoreCredentials.setServer(RestoreCredentials.backend("https://api.example.com"));
/// RestoreCredentials.restore().ready(signedIn -> {
///     Log.p(signedIn ? "signed in again" : "show the sign-in form");
/// });
/// ```
///
/// Then call [#signedIn()] after your own sign-in succeeds and [#signedOut()]
/// when the user signs out.
///
/// [com.codename1.social.Login] (Google, Facebook, Auth0 and the other
/// subclasses), [com.codename1.social.FirebaseAuth] and
/// [com.codename1.io.oidc.OidcClient] call [#signedIn()] and [#signedOut()]
/// themselves, so an application built on one of them adds only the first two
/// calls. Every call is a no-op answering `false` where restore keys do not
/// exist: iOS, whose passkeys sync through iCloud Keychain, the simulator, the
/// web, and Android before version 9 or without Google Play services.
///
/// [#backend(String)] talks to a Codename One backend whose security chain
/// calls `webAuthn(passkeys -> passkeys.restoreCredentials())`. Any other
/// server implements [Server]: it is a WebAuthn relying party whose sign-in
/// accepts an assertion with user presence and without user verification.
public final class RestoreCredentials {

    private static Server server;
    private static boolean cloudBackup = true;

    private RestoreCredentials() {
    }

    /// The server half of the restore key: five requests, each taking or
    /// answering the JSON the WebAuthn specification defines. Every method is
    /// called off the EDT and may block.
    public interface Server {
        /// Asks for the options of a new restore key for the signed-in user.
        ///
        /// #### Returns
        ///
        /// PublicKeyCredentialCreationOptionsJSON
        String creationOptions() throws IOException;

        /// Hands the server the new restore key, for it to store its public key.
        ///
        /// #### Parameters
        ///
        /// - `registrationResponseJson`: RegistrationResponseJSON from the device
        void register(String registrationResponseJson) throws IOException;

        /// Asks for the options of a restore: a fresh challenge.
        ///
        /// #### Returns
        ///
        /// PublicKeyCredentialRequestOptionsJSON
        String requestOptions() throws IOException;

        /// Hands the server the signed challenge, for it to sign the user in.
        ///
        /// #### Parameters
        ///
        /// - `authenticationResponseJson`: AuthenticationResponseJSON from the device
        ///
        /// #### Returns
        ///
        /// true when the user is now signed in; false when the server refused
        /// the key, which is then deleted from the device
        boolean signIn(String authenticationResponseJson) throws IOException;

        /// Tells the server to forget this installation's restore key, when
        /// the user signs out. Called before the key is deleted from the
        /// device, so while the user's session is usually still valid. Without
        /// it a backup taken before the sign-out still carries a key the
        /// server accepts.
        ///
        /// #### Parameters
        ///
        /// - `credentialId`: the key's credential id, base64url, as the
        ///   registration response named it
        void revoke(String credentialId) throws IOException;
    }

    /// `true` when this device can create and read restore keys.
    public static boolean isSupported() {
        return provider() != null;
    }

    /// Sets the server [#restore()], [#signedIn()] and [#signedOut()] talk
    /// to. Until one is set they do nothing and answer `false`.
    ///
    /// #### Parameters
    ///
    /// - `s`: the server, or null for none
    public static void setServer(Server s) {
        server = s;
    }

    /// The server set with [#setServer(Server)], or null.
    public static Server getServer() {
        return server;
    }

    /// Whether restore keys may travel through cloud backup as well as a
    /// device-to-device transfer. On unless set; turn it off only when policy
    /// forbids cloud backup of credentials. A device without end-to-end
    /// encrypted backup falls back to transfer only by itself.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: false for device-to-device transfer only
    public static void setCloudBackup(boolean enabled) {
        cloudBackup = enabled;
    }

    private static boolean isCloudBackup() {
        return cloudBackup;
    }

    /// A [Server] for a Codename One backend at `baseUrl`, whose chain enables
    /// `webAuthn(passkeys -> passkeys.restoreCredentials())`. The session
    /// cookie the network layer keeps is what tells it who is signed in.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: the server's address, such as `https://api.example.com`
    public static BackendServer backend(String baseUrl) {
        return new BackendServer(baseUrl);
    }

    /// Signs the user in with this device's restore key, if it has one. Call
    /// it on launch, before showing a sign-in screen.
    ///
    /// #### Returns
    ///
    /// completes with true when the server signed the user in; false when
    /// there is no key, no server, or no support on this device, and also when
    /// the server refused the key, could not be reached or answered something
    /// unexpected: that is an ordinary signed-out launch, and the log says why.
    /// Only a key the server refused is deleted; otherwise the next launch
    /// tries again.
    public static AsyncResource<Boolean> restore() {
        return start(Op.RESTORE, null);
    }

    /// Creates this installation's restore key, unless it already did. Call it
    /// after every successful sign-in; it is cheap when there is nothing to do.
    ///
    /// #### Returns
    ///
    /// completes with true when a key was created and registered, false when
    /// there was nothing to do
    public static AsyncResource<Boolean> signedIn() {
        return start(Op.SIGNED_IN, null);
    }

    /// Like [#signedIn()], naming the user. When this installation's key was
    /// made for a different user -- another account signed in without a
    /// sign-out in between -- the old key is deleted and a new one made, so the
    /// next device restores the user who is signed in now.
    ///
    /// #### Parameters
    ///
    /// - `userId`: a stable id of the user, such as the subject of an ID
    ///   token; null behaves like [#signedIn()]
    ///
    /// #### Returns
    ///
    /// completes with true when a key was created and registered, false when
    /// there was nothing to do
    public static AsyncResource<Boolean> signedIn(String userId) {
        return start(Op.SIGNED_IN, userId);
    }

    /// Deletes the restore key. Call it when the user signs out, so they are
    /// not signed back in on their next device.
    ///
    /// #### Returns
    ///
    /// completes with true when a key was cleared, false when restore keys are
    /// not supported here
    public static AsyncResource<Boolean> signedOut() {
        return start(Op.SIGNED_OUT, null);
    }

    /// Creates a restore key from options a server of your own supplied,
    /// without a [Server]. Most applications use [#signedIn()].
    ///
    /// #### Parameters
    ///
    /// - `creationOptionsJson`: PublicKeyCredentialCreationOptionsJSON
    ///
    /// #### Returns
    ///
    /// completes with the RegistrationResponseJSON, or errors with
    /// [WebAuthnException#NOT_IMPLEMENTED] where restore keys do not exist
    public static AsyncResource<String> createKey(String creationOptionsJson) {
        return start(Op.CREATE, nonNull(creationOptionsJson));
    }

    /// Signs a challenge with the restore key, without a [Server]. Most
    /// applications use [#restore()].
    ///
    /// #### Parameters
    ///
    /// - `requestOptionsJson`: PublicKeyCredentialRequestOptionsJSON
    ///
    /// #### Returns
    ///
    /// completes with the AuthenticationResponseJSON, or null when there is no
    /// restore key
    public static AsyncResource<String> getKey(String requestOptionsJson) {
        return start(Op.GET, nonNull(requestOptionsJson));
    }

    /// Deletes the restore key, without a [Server].
    ///
    /// #### Returns
    ///
    /// completes with true once cleared
    public static AsyncResource<Boolean> clearKey() {
        return start(Op.CLEAR, null);
    }

    /// Runs [#signedIn()] or [#signedOut()] on behalf of a sign-in API, where a
    /// failure must never reach the sign-in itself: it is logged.
    ///
    /// #### Parameters
    ///
    /// - `in`: true after a sign-in, false after a sign-out
    public static void notifySignInChanged(boolean in) {
        notifySignInChanged(in, null);
    }

    /// [#notifySignInChanged(boolean)] naming the user who signed in; see
    /// [#signedIn(String)].
    ///
    /// #### Parameters
    ///
    /// - `in`: true after a sign-in, false after a sign-out
    /// - `userId`: a stable id of the user, or null when unknown
    public static void notifySignInChanged(boolean in, String userId) {
        // Without a server the app has not opted in: neither direction may
        // touch Credential Manager, or every sign-out of an app that never
        // heard of restore keys would reach the platform.
        if (getServer() == null) {
            return;
        }
        if (provider() == null) {
            return;
        }
        AsyncResource<Boolean> r = in ? signedIn(userId) : signedOut();
        r.except(new LogFailure());
    }

    private static String nonNull(String json) {
        if (json == null) {
            throw new IllegalArgumentException("options JSON must not be null");
        }
        return json;
    }

    private static RestoreCredentialsNative provider() {
        WebAuthnNative n = WebAuthnClient.provider();
        if (n instanceof RestoreCredentialsNative) {
            RestoreCredentialsNative r = (RestoreCredentialsNative) n;
            if (r.isRestoreSupported()) {
                return r;
            }
        }
        return null;
    }

    private static <T> AsyncResource<T> start(int op, String json) {
        AsyncResource<T> out = new AsyncResource<T>();
        worker().run(new Op<T>(op, json, out));
        return out;
    }

    /// One thread runs every operation, in the order they were asked for, so a
    /// sign-out followed quickly by a sign-in cannot finish in the other order
    /// and leave the marker disagreeing with the key.
    private static EasyThread worker() {
        return Worker.THREAD;
    }

    /// Holder: the class initializer starts the thread on first use, which the
    /// VM makes safe without a lock.
    private static final class Worker {
        static final EasyThread THREAD = EasyThread.start("RestoreCredentials");
    }

    /// One operation, run on its own thread because every step blocks.
    private static final class Op<T> implements Runnable {
        static final int RESTORE = 0;
        static final int SIGNED_IN = 1;
        static final int SIGNED_OUT = 2;
        static final int CREATE = 3;
        static final int GET = 4;
        static final int CLEAR = 5;

        private final int op;
        private final String json;
        private final AsyncResource<T> out;

        Op(int op, String json, AsyncResource<T> out) {
            this.op = op;
            this.json = json;
            this.out = out;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void run() {
            try {
                out.complete((T) execute());
            } catch (Throwable t) {
                out.error(t);
            }
        }

        private Object execute() throws IOException {
            RestoreCredentialsNative n = provider();
            if (op >= CREATE) {
                if (n == null) {
                    throw new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                            "Restore keys are not available on this device");
                }
                if (op == CREATE) {
                    String r = n.createRestoreKey(json, isCloudBackup());
                    n.setRestoreKeyRecorded(true);
                    // Kept so a Server set later can still revoke it on sign-out.
                    rememberId(r);
                    return r;
                }
                if (op == GET) {
                    return n.getRestoreKey(json);
                }
                clear(n);
                return Boolean.TRUE;
            }
            if (n == null) {
                return Boolean.FALSE;
            }
            if (op == SIGNED_OUT) {
                revokeOnServer();
                clear(n);
                return Boolean.TRUE;
            }
            Server s = getServer();
            if (s == null) {
                return Boolean.FALSE;
            }
            if (op == SIGNED_IN) {
                return Boolean.valueOf(register(n, s, json));
            }
            String assertion;
            boolean accepted;
            try {
                String options = s.requestOptions();
                assertion = n.getRestoreKey(options);
                if (assertion == null) {
                    return Boolean.FALSE;
                }
                accepted = s.signIn(assertion);
            } catch (IOException offline) {
                // No network, or the server failed: an ordinary signed-out
                // launch. The key stays; the next launch tries again.
                Log.p("Restore sign-in failed: " + offline);
                return Boolean.FALSE;
            }
            if (!accepted) {
                try {
                    clear(n);
                } catch (WebAuthnException e) {
                    Log.p("Could not delete a refused restore key: " + e);
                }
                return Boolean.FALSE;
            }
            // This installation has no key of its own yet: the one that signed
            // the user in is the old device's. Best effort; the user is in.
            try {
                register(n, s, null);
            } catch (IOException e) {
                Log.e(e);
            }
            return Boolean.TRUE;
        }
    }

    /// The user the current key was made for. It may travel in the app's
    /// backup; that is harmless, because the native marker, which never does,
    /// is checked first.
    private static final String KEY_USER = "cn1.restoreKey.user";

    private static boolean register(RestoreCredentialsNative n, Server s, String userId)
            throws IOException {
        if (n.isRestoreKeyRecorded()) {
            String keyUser = Preferences.get(KEY_USER, (String) null);
            if (userId == null || userId.equals(keyUser)) {
                return false;
            }
            // Another account signed in without a sign-out in between. The old
            // user's session is gone, so the server keeps that key until it
            // expires it; the device copy goes now.
            clear(n);
        }
        String created = n.createRestoreKey(s.creationOptions(), isCloudBackup());
        // Before register(): a reply lost after the server stored the key must
        // not leave a key this installation cannot revoke. A revoke of a key
        // the server never stored answers 404, which is not an error.
        rememberId(created);
        s.register(created);
        n.setRestoreKeyRecorded(true);
        if (userId != null) {
            Preferences.set(KEY_USER, userId);
        }
        return true;
    }

    private static void rememberId(String registrationJson) {
        String id = credentialId(registrationJson);
        if (id != null) {
            Preferences.set(KEY_ID, id);
        }
    }

    /// The id of the key this installation registered, kept so sign-out can
    /// ask the server to revoke it.
    private static final String KEY_ID = "cn1.restoreKey.id";

    private static String credentialId(String registrationJson) {
        if (registrationJson == null || !registrationJson.trim().startsWith("{")) {
            return null;
        }
        try {
            Object id = new JSONParser().parseJSON(new StringReader(registrationJson)).get("id");
            return id instanceof String ? (String) id : null;
        } catch (IOException e) {
            return null;
        }
    }

    /// Best effort: a server that cannot be reached still loses nothing but
    /// the revocation, and the device key is deleted regardless.
    private static void revokeOnServer() {
        String id = Preferences.get(KEY_ID, (String) null);
        Server s = getServer();
        if (id == null || s == null) {
            return;
        }
        try {
            s.revoke(id);
        } catch (IOException e) {
            Log.p("Restore key revocation failed: " + e);
        }
    }

    private static void clear(RestoreCredentialsNative n) throws WebAuthnException {
        // The key first: if deleting it fails, the marker still says a key
        // exists and the next sign-out tries again.
        n.clearRestoreKey();
        n.setRestoreKeyRecorded(false);
        Preferences.delete(KEY_USER);
        Preferences.delete(KEY_ID);
    }

    private static final class LogFailure implements com.codename1.util.SuccessCallback<Throwable> {
        @Override
        public void onSucess(Throwable t) {
            Log.p("Restore key update failed: " + t);
        }
    }

    /// The [Server] of a Codename One backend that enables
    /// `restoreCredentials()` on its `webAuthn()` configurer.
    ///
    /// | Request | Does |
    /// |---|---|
    /// | `POST /webauthn/restore/register/options` | options for a new restore key, for the signed-in user |
    /// | `POST /webauthn/restore/register` | stores the new key |
    /// | `DELETE /webauthn/restore/register/{credentialId}` | deletes a key |
    /// | `POST /webauthn/restore/options` | a challenge to restore with |
    /// | `POST /login/webauthn/restore` | verifies it and signs the user in |
    public static final class BackendServer implements Server {
        private final String baseUrl;
        // Replaced whole, never changed in place: header() runs on the EDT and
        // the requests read it on the worker, which then sees one complete
        // array or the other.
        private String[][] headers = new String[0][];

        // Not limited to https: development backends run on http://localhost,
        // and every other ConnectionRequest leaves that choice to the app as
        // well. The guide says to use https in production.
        BackendServer(String baseUrl) {
            if (baseUrl == null || baseUrl.length() == 0) {
                throw new IllegalArgumentException("baseUrl must not be empty");
            }
            this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1)
                    : baseUrl;
        }

        /// Adds a header every request carries, such as an `Authorization`
        /// bearer token or a CSRF token. A header of the same name that was
        /// added before is replaced, so call it again after a token refresh.
        ///
        /// #### Parameters
        ///
        /// - `name`: the header
        /// - `value`: its value
        ///
        /// #### Returns
        ///
        /// this server, for chaining
        public BackendServer header(String name, String value) {
            String[][] old = headers;
            List<String[]> next = new ArrayList<String[]>();
            for (String[] h : old) {
                if (!h[0].equalsIgnoreCase(name)) {
                    next.add(h);
                }
            }
            next.add(new String[] {name, value});
            headers = next.toArray(new String[next.size()][]);
            return this;
        }

        @Override
        public String creationOptions() throws IOException {
            return ok(post("/webauthn/restore/register/options", ""));
        }

        @Override
        public void register(String registrationResponseJson) throws IOException {
            ok(post("/webauthn/restore/register", registrationResponseJson));
        }

        @Override
        public String requestOptions() throws IOException {
            return ok(post("/webauthn/restore/options", ""));
        }

        @Override
        public void revoke(String credentialId) throws IOException {
            JsonPost r = send("DELETE", "/webauthn/restore/register/" + credentialId, null);
            if (r.status == 404) {
                return;
            }
            ok(r);
        }

        @Override
        public boolean signIn(String authenticationResponseJson) throws IOException {
            JsonPost r = post("/login/webauthn/restore", authenticationResponseJson);
            if (r.status == 401) {
                return false;
            }
            Map<String, Object> answer = new JSONParser().parseJSON(new StringReader(ok(r)));
            if (answer.get("authenticated") == null) {
                // Cut off, or not from the server at all. No reason to give up
                // the key, as a refusal is.
                throw new IOException("The answer to the restore request says nothing");
            }
            return Boolean.TRUE.equals(answer.get("authenticated"))
                    || "true".equals(String.valueOf(answer.get("authenticated")));
        }

        private static String ok(JsonPost r) throws IOException {
            // A status the server refused with stands, also when its text was lost.
            if (r.failure != null && r.status < 300) {
                IOException failed = new IOException("Restore request failed: "
                        + (r.failure.getMessage() == null ? r.failure.toString() : r.failure.getMessage()));
                failed.initCause(r.failure);
                throw failed;
            }
            if (r.status < 200 || r.status >= 300) {
                throw new IOException("Restore request answered HTTP " + r.status);
            }
            return r.body;
        }

        private JsonPost post(String path, String body) {
            return send("POST", path, body);
        }

        private JsonPost send(String method, String path, String body) {
            JsonPost r = new JsonPost();
            r.setUrl(baseUrl + path);
            r.setPost(body != null);
            r.setHttpMethod(method);
            r.setContentType("application/json");
            r.addRequestHeader("Accept", "application/json");
            for (String[] h : headers) {
                r.addRequestHeader(h[0], h[1]);
            }
            if (body != null) {
                r.setRequestBody(body);
            }
            r.setFailSilently(true);
            r.setReadResponseForErrors(true);
            // The headers carry the app's credentials; a redirect would resend
            // them to wherever it points. A 3xx is a failed request instead.
            r.setFollowRedirects(false);
            r.setDuplicateSupported(true);
            NetworkManager.getInstance().addToQueueAndWait(r);
            return r;
        }
    }

    /// A JSON request that keeps the status and body, and never shows a dialog.
    private static final class JsonPost extends ConnectionRequest implements HandlesSilentFailure {
        int status;
        String body = "";
        Exception failure;

        @Override
        protected void readResponse(InputStream input) throws IOException {
            status = getResponseCode();
            body = StringUtil.newString(Util.readInputStream(input));
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            status = code;
        }

        @Override
        protected void handleException(Exception err) {
            failure = err;
        }
    }
}
