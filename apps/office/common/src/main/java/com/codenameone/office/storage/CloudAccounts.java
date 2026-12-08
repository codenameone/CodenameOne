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

import com.codename1.io.AccessToken;
import com.codename1.io.Oauth2;
import com.codename1.io.Preferences;
import com.codename1.ui.CN;

/// Signing in to Google and Microsoft with OAuth 2, and the providers that use the
/// result. The client ids are the deployment's own, set as app properties
/// (`office.google.clientId`, `office.microsoft.clientId`, `office.oauth.redirect`), so a
/// self-hosted build registers its own apps and nothing is compiled in. Tokens are kept
/// in `Preferences` and refreshed when they expire.
///
/// The same names are declared as build hints (`codename1.arg.office.google.clientId`
/// and so on); this class reads them as app properties, and nothing stamps a hint into
/// the device's properties yet. Both services are used as public clients: `Oauth2`
/// sends a PKCE challenge with every authorization and no client secret exists
/// anywhere, so all Drive and Graph traffic, including the encrypted shared editing in
/// `com.codenameone.office.sync.drive`, goes from the device straight to the service.
/// Register the Google client as the iOS or Android type, which take PKCE without a
/// secret but need a custom-scheme redirect (`office.oauth.redirect`), not
/// `http://localhost`; Google's Desktop and Web types demand a secret at the token
/// endpoint.
public final class CloudAccounts implements CloudProvider.TokenSource {
    private static final String GOOGLE_AUTH = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN = "https://oauth2.googleapis.com/token";
    private static final String MS_AUTH = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize";
    private static final String MS_TOKEN = "https://login.microsoftonline.com/common/oauth2/v2.0/token";

    private final String key;
    private final String authUrl;
    private final String tokenUrl;
    private final String scope;

    private CloudAccounts(String key, String authUrl, String tokenUrl, String scope) {
        this.key = key;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        this.scope = scope;
    }

    // read each time, not once: an Office server signed in to later may advertise it
    private String clientId() {
        return com.codenameone.office.server.OfficeConfig.get("office." + key + ".clientId");
    }

    /// The Google account.
    ///
    /// #### Returns
    ///
    /// the account
    public static CloudAccounts google() {
        return new CloudAccounts("google", GOOGLE_AUTH, GOOGLE_TOKEN, GoogleDriveProvider.SCOPE);
    }

    /// The Microsoft account.
    ///
    /// #### Returns
    ///
    /// the account
    public static CloudAccounts microsoft() {
        return new CloudAccounts("microsoft", MS_AUTH, MS_TOKEN, OneDriveProvider.SCOPE);
    }

    /// Whether this deployment configured a client id for the service.
    ///
    /// #### Returns
    ///
    /// true when sign-in is possible
    public boolean isConfigured() {
        String clientId = clientId();
        return clientId != null && clientId.length() > 0;
    }

    /// Whether a token is stored.
    ///
    /// #### Returns
    ///
    /// true when signed in
    public boolean isSignedIn() {
        return Preferences.get(pref("token"), null) != null;
    }

    /// Opens the service's sign-in page and stores the token it grants.
    ///
    /// #### Parameters
    ///
    /// - `done`: runs on the EDT once signed in
    public void signIn(final Runnable done) {
        Oauth2 o = oauth();
        o.showAuthentication(e -> {
            Object src = e.getSource();
            if (src instanceof AccessToken) {
                store((AccessToken) src);
                if (done != null) {
                    done.run();
                }
            } else if (src instanceof String) {
                Preferences.set(pref("token"), (String) src);
                if (done != null) {
                    done.run();
                }
            }
        });
    }

    /// Forgets the stored token.
    public void signOut() {
        Preferences.delete(pref("token"));
        Preferences.delete(pref("refresh"));
        Preferences.delete(pref("expires"));
    }

    @Override
    public String token() {
        String t = Preferences.get(pref("token"), null);
        long expires = Preferences.get(pref("expires"), 0L);
        String refresh = Preferences.get(pref("refresh"), null);
        if (t != null && expires > 0 && System.currentTimeMillis() > expires - 60000L && refresh != null) {
            AccessToken fresh;
            try {
                // blocks through invokeAndBlock, so the EDT keeps painting. Held as an
                // Object and tested: a cast inside this try would rely on a
                // ClassCastException ParparVM never throws.
                Object got = oauth().refreshToken(refresh).get();
                fresh = got instanceof AccessToken ? (AccessToken) got : null;
            } catch (RuntimeException ex) { //NOPMD AvoidCatchingGenericException - AsyncResource reports failure as AsyncExecutionException; the stale token then fails with the service's own 401
                fresh = null;
            }
            if (fresh != null && fresh.getToken() != null) {
                store(fresh);
                return fresh.getToken();
            }
        }
        return t;
    }

    /// A provider over this account.
    ///
    /// #### Returns
    ///
    /// Google Drive or OneDrive
    public StorageProvider provider() {
        Http h = new Http.Network();
        return "google".equals(key) ? new GoogleDriveProvider(h, this) : new OneDriveProvider(h, this);
    }

    private Oauth2 oauth() {
        String redirect = CN.getProperty("office.oauth.redirect", "http://localhost");
        return new Oauth2(authUrl, clientId(), redirect, scope, tokenUrl, null);
    }

    private void store(AccessToken a) {
        Preferences.set(pref("token"), a.getToken());
        if (a.getRefreshToken() != null) {
            Preferences.set(pref("refresh"), a.getRefreshToken());
        }
        if (a.getExpiryDate() != null) {
            Preferences.set(pref("expires"), a.getExpiryDate().getTime());
        }
    }

    private String pref(String what) {
        return "office.cloud." + key + "." + what;
    }
}
