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
import com.codename1.security.SecureStorage;
import com.codename1.ui.CN;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/// Google Drive and OneDrive accounts, signed in to from this device alone.
///
/// The sign-in is OAuth 2.0 for installed apps with PKCE ([InstalledAppAuth]): the
/// provider's page opens in the system browser, the answer comes back to a loopback port
/// on a desktop or the app's scheme on a phone ([RedirectCatcher]), and the code is
/// exchanged at the provider straight from the device. Every Drive and Graph call after
/// that goes from the device to the service too. No Office server is involved, so a
/// person can open their own Drive with nothing deployed, exactly as a browser would.
///
/// The client ids are the app's own properties, set from the build hints
/// `codename1.arg.office.google.clientId` and `codename1.arg.office.microsoft.clientId`
/// (and `office.google.clientSecret` for Google's Desktop client type, whose "secret" Google
/// documents as not confidential for an installed app). An Office server can still
/// advertise ids for devices that were built without them, but only as a fallback:
/// what the build says wins.
///
/// The refresh token is kept in the platform's secure storage (the keychain, the
/// Android keystore); the access token lives in memory only. Where the platform has no
/// secure storage nothing is written down, and the person signs in again next launch.
/// Only a "connected" marker, which holds no secret, is kept in `Preferences`.
public final class CloudAccounts implements CloudProvider.TokenSource {
    private static final String GOOGLE_AUTH = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN = "https://oauth2.googleapis.com/token";
    private static final String MS_AUTH = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize";
    private static final String MS_TOKEN = "https://login.microsoftonline.com/common/oauth2/v2.0/token";

    /// Where tokens are kept; secure storage on a device, a map in tests.
    public interface Vault {
        /// Reads a value.
        ///
        /// #### Parameters
        ///
        /// - `key`: the key
        ///
        /// #### Returns
        ///
        /// the value, or null
        String get(String key);

        /// Writes a value, or removes it when `value` is null.
        ///
        /// #### Parameters
        ///
        /// - `key`: the key
        /// - `value`: the value, or null
        void set(String key, String value);
    }

    // the device's secure storage; a platform without one keeps nothing
    private static final class Secure implements Vault {
        @Override
        public String get(String key) {
            return SecureStorage.getInstance().get(key);
        }

        @Override
        public void set(String key, String value) {
            if (value == null) {
                SecureStorage.getInstance().remove(key);
            } else {
                SecureStorage.getInstance().set(key, value);
            }
        }
    }

    // access tokens in memory, per service; EDT and the sign-in worker both reach it
    private static final Map<String, InstalledAppAuth.Tokens> LIVE = new HashMap<String, InstalledAppAuth.Tokens>();
    private static Http http = new Http.Network();
    private static Vault vault = new Secure();
    private static RedirectCatcher catcher;

    private final String key;
    private final String authUrl;
    private final String tokenUrl;

    private CloudAccounts(String key, String authUrl, String tokenUrl) {
        this.key = key;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        // tokens once lived in plain Preferences; never leave one behind there
        Preferences.delete(pref("token"));
        Preferences.delete(pref("refresh"));
        Preferences.delete(pref("expires"));
    }

    /// Replaces the network, the token vault and the redirect catcher; for tests.
    ///
    /// #### Parameters
    ///
    /// - `h`: the network, or null for the real one
    /// - `v`: the vault, or null for secure storage
    /// - `c`: the redirect catcher, or null for the device's own
    public static void use(Http h, Vault v, RedirectCatcher c) {
        http = h == null ? new Http.Network() : h;
        vault = v == null ? new Secure() : v;
        catcher = c;
        synchronized (LIVE) {
            LIVE.clear();
        }
    }

    /// The Google account.
    ///
    /// #### Returns
    ///
    /// the account
    public static CloudAccounts google() {
        return new CloudAccounts("google", GOOGLE_AUTH, GOOGLE_TOKEN);
    }

    /// The Microsoft account.
    ///
    /// #### Returns
    ///
    /// the account
    public static CloudAccounts microsoft() {
        return new CloudAccounts("microsoft", MS_AUTH, MS_TOKEN);
    }

    /// The client id: the build's own, else what a signed-in Office server advertised.
    ///
    /// #### Returns
    ///
    /// the id, or null when this build has none
    public String clientId() {
        String own = CN.getProperty("office." + key + ".clientId", null);
        if (own != null && own.length() > 0) {
            return own;
        }
        return com.codenameone.office.server.OfficeConfig.get("office." + key + ".clientId");
    }

    /// The build hint that sets this service's client id, for messages.
    ///
    /// #### Returns
    ///
    /// the hint name
    public String hintName() {
        return "codename1.arg.office." + key + ".clientId";
    }

    /// The scopes asked for. Google's default is full Drive access, because the narrow
    /// `drive.file` scope sees only files this app created or opened, so browsing and
    /// searching the person's existing Docs would show nothing. Full Drive access is a
    /// restricted scope: an unverified client works for the test users listed in its own
    /// Google Cloud project, which is what a personal or self-hosted build is.
    /// `office.google.scope` narrows it.
    ///
    /// #### Returns
    ///
    /// the space separated scopes
    public String scope() {
        if ("google".equals(key)) {
            return CN.getProperty("office.google.scope", GoogleDriveProvider.SCOPE);
        }
        return OneDriveProvider.SCOPE;
    }

    /// Whether this build has a client id for the service.
    ///
    /// #### Returns
    ///
    /// true when sign-in is possible
    public boolean isConfigured() {
        String id = clientId();
        return id != null && id.length() > 0;
    }

    /// Whether this device is connected to the service.
    ///
    /// #### Returns
    ///
    /// true when signed in
    public boolean isSignedIn() {
        if (live() != null) {
            return true;
        }
        return Preferences.get(pref("connected"), false) && vault.get(pref("refresh")) != null;
    }

    /// The flow this account signs in with.
    ///
    /// #### Returns
    ///
    /// the flow
    InstalledAppAuth auth() {
        String secret = "google".equals(key) ? CN.getProperty("office.google.clientSecret", null) : null;
        if ("google".equals(key)) {
            // offline + consent: Google grants a refresh token only when asked for both
            return new InstalledAppAuth(authUrl, tokenUrl, clientId(), secret, scope(),
                    "access_type", "offline", "prompt", "consent");
        }
        return new InstalledAppAuth(authUrl, tokenUrl, clientId(), null, scope(), "prompt", "select_account");
    }

    /// Opens the provider's page in the system browser and stores what it grants.
    ///
    /// #### Parameters
    ///
    /// - `done`: runs on the EDT once signed in
    /// - `failed`: runs on the EDT with a message a person can act on, or null
    public void signIn(final Runnable done, final SuccessCallback<String> failed) {
        if (!isConfigured()) {
            if (failed != null) {
                failed.onSucess("This build has no client id for " + label() + ". Set the build hint "
                        + hintName() + " to an OAuth client registered for installed apps.");
            }
            return;
        }
        final RedirectCatcher c = catcher != null ? catcher : RedirectCatcher.forDevice();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    InstalledAppAuth a = auth();
                    InstalledAppAuth.Pending p = a.begin(c.redirectUri());
                    String back = c.await(p.getUrl());
                    remember(a.finish(p, back, http));
                } catch (IOException ex) {
                    err = ex.getMessage();
                }
                final String error = err;
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (error == null) {
                            Preferences.set(pref("connected"), true);
                            if (done != null) {
                                done.run();
                            }
                        } else if (failed != null) {
                            failed.onSucess(error);
                        }
                    }
                });
            }
        }, "office-" + key + "-signin");
        t.start();
    }

    /// Signs in, showing a failure in a dialog.
    ///
    /// #### Parameters
    ///
    /// - `done`: runs on the EDT once signed in
    public void signIn(final Runnable done) {
        signIn(done, new SuccessCallback<String>() {
            @Override
            public void onSucess(String why) {
                com.codename1.ui.Dialog.show(label() + " sign-in failed", why, "OK", null);
            }
        });
    }

    /// Forgets this device's tokens for the service.
    public void signOut() {
        synchronized (LIVE) {
            LIVE.remove(key);
        }
        vault.set(pref("refresh"), null);
        Preferences.delete(pref("connected"));
    }

    @Override
    public String token() {
        InstalledAppAuth.Tokens t = live();
        boolean stale = t == null || t.getExpiresAt() > 0 && System.currentTimeMillis() > t.getExpiresAt() - 60000L;
        if (!stale) {
            return t.getAccess();
        }
        String refresh = t != null && t.getRefresh() != null ? t.getRefresh() : vault.get(pref("refresh"));
        if (refresh == null || !isConfigured()) {
            return t == null ? null : t.getAccess();
        }
        try {
            InstalledAppAuth.Tokens fresh = auth().refresh(refresh, http);
            remember(fresh);
            return fresh.getAccess();
        } catch (IOException ex) {
            // the old token then fails with the service's own 401, which the UI reports
            return t == null ? null : t.getAccess();
        }
    }

    /// A provider over this account.
    ///
    /// #### Returns
    ///
    /// Google Drive or OneDrive
    public StorageProvider provider() {
        return "google".equals(key) ? new GoogleDriveProvider(http, this) : new OneDriveProvider(http, this);
    }

    private String label() {
        return "google".equals(key) ? "Google Drive" : "OneDrive";
    }

    private InstalledAppAuth.Tokens live() {
        synchronized (LIVE) {
            return LIVE.get(key);
        }
    }

    private void remember(InstalledAppAuth.Tokens t) {
        synchronized (LIVE) {
            LIVE.put(key, t);
        }
        if (t.getRefresh() != null) {
            vault.set(pref("refresh"), t.getRefresh());
        }
    }

    private String pref(String what) {
        return "office.cloud." + key + "." + what;
    }
}
