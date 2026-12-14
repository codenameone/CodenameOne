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

import com.codename1.util.AsyncResource;

/// Modern WebAuthn / passkey client. Wraps the OS public-key credential APIs
/// (`ASAuthorizationPlatformPublicKeyCredentialProvider` on iOS 16+ and
/// macOS, `androidx.credentials.CredentialManager` on Android API 28+,
/// `navigator.credentials` in the browser, `webauthn.dll` on native Windows,
/// and a test authenticator in the simulator) behind a
/// portable, JSON-friendly Java surface so you can talk to any relying-party
/// server -- your own backend, Auth0, Firebase, or one of the WebAuthn server
/// libraries -- with the same code.
///
/// ### When to reach for this class
///
/// - Your app talks to *your own* backend and you want to add passkeys for
///   passwordless sign-in / step-up auth.
/// - You are wiring up a passkey flow against Auth0 or Firebase that those
///   providers' OIDC ceremonies don't already give you for free. (When the
///   user signs into Google / Apple / Microsoft via [com.codename1.io.oidc.OidcClient],
///   the IdP handles the passkey on its end -- you get the resulting tokens
///   without ever calling this class.)
///
/// ### Typical registration flow
///
/// ```java
/// // 1. Ask your server for the registration challenge JSON.
/// AsyncResource<String> challenge = httpPost("/passkey/register/start", body);
///
/// // 2. Hand it to the OS for the actual passkey creation.
/// PublicKeyCredentialCreationOptions opts =
///         PublicKeyCredentialCreationOptions.fromJson(challenge.get());
///
/// WebAuthnClient.getInstance().create(opts)
///         .ready(new SuccessCallback<PublicKeyCredential>() {
///             public void onSucess(PublicKeyCredential cred) {
///                 // 3. Forward the authenticator response back to the server.
///                 httpPost("/passkey/register/verify", cred.toJson());
///             }
///         });
/// ```
///
/// ### Typical sign-in flow
///
/// Symmetrical: ask the server for an assertion challenge, hand to
/// [#get(PublicKeyCredentialRequestOptions)], POST the response back. The
/// server verifies the signature and returns a session token.
///
/// ### Passkeys in autofill
///
/// [#getConditional(PublicKeyCredentialRequestOptions)] is the W3C
/// `mediation: "conditional"` request: no sheet appears, and the platform
/// lists the user's passkeys beside saved passwords while a field hinted
/// `AutofillHint.withPasskeys(AutofillHint.USERNAME)` is being edited.
/// Start it when the sign-in form is shown, cancel the returned resource
/// when the form is left, and keep a sign-in button that calls [#get] for
/// devices where [#isConditionalSupported()] is false:
///
/// ```java
/// TextField username = new TextField();
/// username.setAutofillHint(AutofillHint.withPasskeys(AutofillHint.USERNAME));
/// if (WebAuthnClient.isConditionalSupported()) {
///     // The options come from your relying-party server.
///     PublicKeyCredentialRequestOptions options = PublicKeyCredentialRequestOptions.fromJson(
///             "{\"challenge\":\"Y2hhbGxlbmdl\",\"rpId\":\"example.com\"}");
///     AsyncResource<PublicKeyCredential> pending =
///             WebAuthnClient.getInstance().getConditional(options);
///     pending.ready(cred -> Log.p("Signed in as " + cred.getId()));
/// }
/// ```
///
/// ### What this class deliberately does NOT do
///
/// - **Verify the attestation / assertion.** That is the relying party's
///   responsibility -- it requires the server-side credential record and a
///   counter check that only the RP can do safely. Use a server library:
///   `webauthn4j` (Java), `@simplewebauthn/server` (Node), `webauthn-rs`
///   (Rust), or your IdP's built-in verifier.
/// - **Replace OIDC.** Most apps using [com.codename1.io.oidc.OidcClient]
///   already get passkey-backed sign-in for free (the IdP handles the
///   passkey ceremony). Use this class when you specifically have your own
///   relying party.
///
public final class WebAuthnClient {

    private static WebAuthnClient INSTANCE = new WebAuthnClient();
    private static WebAuthnNative provider;

    private WebAuthnClient() {}

    public static WebAuthnClient getInstance() {
        return INSTANCE;
    }

    /// `true` when a native, OS-level passkey implementation is available on
    /// the current platform. When `false`, [#create] and [#get] fail with
    /// [WebAuthnException#NOT_IMPLEMENTED] so the caller can present a
    /// fallback UI.
    public static boolean isSupported() {
        WebAuthnNative n = getProvider();
        return n != null && n.isSupported();
    }

    /// `true` when the platform can offer passkeys in its autofill suggestions,
    /// so [#getConditional(PublicKeyCredentialRequestOptions)] can be used.
    ///
    /// #### Returns
    ///
    /// true when conditional requests are supported
    public static boolean isConditionalSupported() {
        WebAuthnNative n = getProvider();
        return n instanceof WebAuthnConditionalNative && n.isSupported()
                && ((WebAuthnConditionalNative) n).isConditionalSupported();
    }

    /// Registers a port-supplied [WebAuthnNative] implementation. Called at
    /// app startup by the platform port (`WebAuthnNativeImpl.init()`).
    /// Cn1lib authors can also call this to plug in a custom implementation
    /// (e.g. a USB-HID security-key driver). Pass `null` to revert to "no
    /// platform support".
    public static void setProvider(WebAuthnNative p) {
        synchronized (WebAuthnClient.class) {
            provider = p;
        }
    }

    /// The registered provider, for [RestoreCredentials].
    static WebAuthnNative provider() {
        return getProvider();
    }

    private static WebAuthnNative getProvider() {
        synchronized (WebAuthnClient.class) {
            return provider;
        }
    }

    /// Drives the W3C `navigator.credentials.create()` ceremony with the
    /// given options. The returned [AsyncResource] completes with the
    /// authenticator's [PublicKeyCredential] response, or errors with
    /// [WebAuthnException] (e.g. [WebAuthnException#NOT_ALLOWED] when the
    /// user dismisses the OS sheet).
    ///
    /// **The work is done off the EDT** -- a background thread blocks on the
    /// native call. Callers can attach `.ready()` and `.except()` listeners
    /// without worrying about thread affinity; both fire on the EDT.
    public AsyncResource<PublicKeyCredential> create(final PublicKeyCredentialCreationOptions options) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        final AsyncResource<PublicKeyCredential> out = new AsyncResource<PublicKeyCredential>();
        final WebAuthnNative p = getProvider();
        if (p == null || !p.isSupported()) {
            out.error(new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "WebAuthn is not available on this platform"));
            return out;
        }
        cancelPendingConditional();
        Runnable task = new CreateRunnable(p, options.toJson(), out);
        new Thread(task, "WebAuthnCreate").start();
        return out;
    }

    /// Drives the W3C `navigator.credentials.get()` ceremony with the given
    /// options. Symmetrical to [#create(PublicKeyCredentialCreationOptions)].
    public AsyncResource<PublicKeyCredential> get(final PublicKeyCredentialRequestOptions options) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        final AsyncResource<PublicKeyCredential> out = new AsyncResource<PublicKeyCredential>();
        final WebAuthnNative p = getProvider();
        if (p == null || !p.isSupported()) {
            out.error(new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "WebAuthn is not available on this platform"));
            return out;
        }
        cancelPendingConditional();
        Runnable task = new GetRunnable(p, options.toJson(), out);
        new Thread(task, "WebAuthnGet").start();
        return out;
    }

    /// Starts a conditional sign-in: the W3C `navigator.credentials.get()`
    /// with `mediation: "conditional"`. No sheet is shown. While the request
    /// is pending, editing a field hinted
    /// `com.codename1.ui.AutofillHint#withPasskeys(String)` lists the
    /// relying party's passkeys in the platform's suggestions, and choosing
    /// one completes the returned resource with the assertion.
    ///
    /// Cancel the resource when the form is left; that ends the request. Only
    /// one conditional request is pending at a time, and starting one cancels
    /// the previous. Fails with [WebAuthnException#NOT_IMPLEMENTED] where
    /// [#isConditionalSupported()] is false.
    ///
    /// #### Parameters
    ///
    /// - `options`: the relying party's request options
    ///
    /// #### Returns
    ///
    /// the pending assertion
    public AsyncResource<PublicKeyCredential> getConditional(final PublicKeyCredentialRequestOptions options) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        final WebAuthnNative p = getProvider();
        if (!(p instanceof WebAuthnConditionalNative) || !isConditionalSupported()) {
            AsyncResource<PublicKeyCredential> out = new AsyncResource<PublicKeyCredential>();
            out.error(new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "Passkeys in autofill are not available on this platform"));
            return out;
        }
        final WebAuthnConditionalNative cp = (WebAuthnConditionalNative) p;
        ConditionalResource out;
        ConditionalResource previous;
        synchronized (WebAuthnClient.class) {
            out = new ConditionalResource(cp, ++conditionalIds);
            previous = pendingConditional;
            pendingConditional = out;
        }
        if (previous != null) {
            previous.cancel(false);
        }
        new Thread(new ConditionalRunnable(cp, options.toJson(), out), "WebAuthnConditional").start();
        return out;
    }

    private static ConditionalResource pendingConditional;

    /// The id of the newest conditional request. Ids let a provider tell a cancellation from the
    /// request that replaced it, and refuse a request whose cancellation arrived first.
    private static int conditionalIds;

    /// Ends a pending conditional request before a modal ceremony starts. A browser rejects a
    /// second `navigator.credentials.get()` while one is pending, and Android and iOS keep only
    /// one authorization in flight, so the modal request would otherwise fail or be ignored.
    private static void cancelPendingConditional() {
        ConditionalResource previous;
        synchronized (WebAuthnClient.class) {
            previous = pendingConditional;
            pendingConditional = null;
        }
        if (previous != null) {
            previous.cancel(false);
        }
    }

    /// A pending conditional request; cancelling it ends the native request.
    private static final class ConditionalResource extends AsyncResource<PublicKeyCredential> {
        private final WebAuthnConditionalNative provider;
        private final int id;

        ConditionalResource(WebAuthnConditionalNative provider, int id) {
            this.provider = provider;
            this.id = id;
        }

        /// Guards `settled`. A cancel and a result race (the form closes as the user picks a
        /// passkey); whichever claims the request first wins, so a cancelled request never then
        /// reports a credential to a sign-in flow that has left. Callbacks run outside it.
        private final Object monitor = new Object();
        private boolean settled;

        private boolean claim() {
            synchronized (monitor) {
                if (settled) {
                    return false;
                }
                settled = true;
                return true;
            }
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            if (!claim()) {
                return false;
            }
            boolean r = super.cancel(mayInterruptIfRunning);
            provider.cancelConditional(id);
            return r;
        }

        void publish(PublicKeyCredential credential) {
            if (claim()) {
                complete(credential);
            }
        }

        void fail(Throwable t) {
            if (claim()) {
                error(t);
            }
        }
    }

    private static final class ConditionalRunnable implements Runnable {
        private final WebAuthnConditionalNative provider;
        private final String optionsJson;
        private final ConditionalResource out;

        ConditionalRunnable(WebAuthnConditionalNative provider, String optionsJson,
                            ConditionalResource out) {
            this.provider = provider;
            this.optionsJson = optionsJson;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                String responseJson = provider.getPasskeyConditional(out.id, optionsJson);
                if (responseJson == null) {
                    out.cancel(false);
                    return;
                }
                out.publish(PublicKeyCredential.fromJson(responseJson));
            } catch (WebAuthnException wae) {
                out.fail(wae);
            } catch (Throwable t) {
                out.fail(new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                        "Native conditional passkey get failed: " + t.getMessage(), t));
            } finally {
                synchronized (WebAuthnClient.class) {
                    if (pendingConditional == out) { //NOPMD CompareObjectsWithEquals - identity: only this request clears itself
                        pendingConditional = null;
                    }
                }
            }
        }
    }

    /// Static-nested runnable wrappers (over anonymous inner classes) so
    /// SpotBugs SIC_INNER_SHOULD_BE_STATIC_ANON stays quiet and so the
    /// thread doesn't pin a [WebAuthnClient] reference.
    private static final class CreateRunnable implements Runnable {
        private final WebAuthnNative provider;
        private final String optionsJson;
        private final AsyncResource<PublicKeyCredential> out;

        CreateRunnable(WebAuthnNative provider, String optionsJson,
                       AsyncResource<PublicKeyCredential> out) {
            this.provider = provider;
            this.optionsJson = optionsJson;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                String responseJson = provider.createPasskey(optionsJson);
                if (responseJson == null) {
                    out.error(new WebAuthnException(WebAuthnException.NOT_ALLOWED,
                            "Passkey registration sheet was dismissed"));
                    return;
                }
                out.complete(PublicKeyCredential.fromJson(responseJson));
            } catch (WebAuthnException wae) {
                out.error(wae);
            } catch (Throwable t) {
                out.error(new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                        "Native passkey create failed: " + t.getMessage(), t));
            }
        }
    }

    private static final class GetRunnable implements Runnable {
        private final WebAuthnNative provider;
        private final String optionsJson;
        private final AsyncResource<PublicKeyCredential> out;

        GetRunnable(WebAuthnNative provider, String optionsJson,
                    AsyncResource<PublicKeyCredential> out) {
            this.provider = provider;
            this.optionsJson = optionsJson;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                String responseJson = provider.getPasskey(optionsJson);
                if (responseJson == null) {
                    out.error(new WebAuthnException(WebAuthnException.NOT_ALLOWED,
                            "Passkey sign-in sheet was dismissed"));
                    return;
                }
                out.complete(PublicKeyCredential.fromJson(responseJson));
            } catch (WebAuthnException wae) {
                out.error(wae);
            } catch (Throwable t) {
                out.error(new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                        "Native passkey get failed: " + t.getMessage(), t));
            }
        }
    }
}
