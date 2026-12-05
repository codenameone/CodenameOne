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
package com.codename1.cloud.supabase;

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpException;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.io.Preferences;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Email and password auth against Supabase GoTrue.
///
/// The session is saved in `Preferences` and restored on the next launch,
/// so a user stays signed in until `signOut()`.
public class SupabaseAuth {
    private final Supabase supabase;
    private SupabaseSession session;
    private boolean loaded;
    private List<AsyncResource<SupabaseSession>> refreshing;
    // bumped by every setSession; a refresh applies its answer only when no
    // sign in, sign out or other session change happened while it was in flight
    private int generation;

    SupabaseAuth(Supabase supabase) {
        this.supabase = supabase;
    }

    private String prefKey() {
        return "cn1.supabase.session." + supabase.getUrl();
    }

    /// The current session, restored from `Preferences` on first use.
    ///
    /// #### Returns
    ///
    /// the session, or null when nobody is signed in
    public SupabaseSession getSession() {
        if (!loaded) {
            loaded = true;
            String s = Preferences.get(prefKey(), (String) null);
            if (s != null && s.length() > 0) {
                session = SupabaseSession.fromJson(CloudHttp.parseJson(StringUtil.getBytes(s)));
            }
        }
        return session;
    }

    /// Replaces the session and saves it. Pass null to forget it.
    ///
    /// #### Parameters
    ///
    /// - `s`: the session, or null
    public void setSession(SupabaseSession s) {
        loaded = true;
        session = s;
        generation++;
        // a refresh still in flight belongs to the old session; the next refresh()
        // starts its own request instead of joining that one
        refreshing = null;
        if (s == null) {
            Preferences.delete(prefKey());
        } else {
            Preferences.set(prefKey(), StringUtil.newString(CloudHttp.toJson(s.toJson())));
        }
        SupabaseRealtime rt = supabase.existingRealtime();
        if (rt != null) {
            rt.accessTokenChanged();
        }
    }

    /// True when a session exists.
    ///
    /// #### Returns
    ///
    /// whether a user is signed in
    public boolean isSignedIn() {
        return getSession() != null;
    }

    /// Creates a user. When the project requires email confirmation the
    /// result completes with null, since there is no session yet.
    ///
    /// #### Parameters
    ///
    /// - `email`: the email
    ///
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// the new session, or null pending confirmation
    public AsyncResource<SupabaseSession> signUp(String email, String password) {
        return tokenRequest(supabase.getUrl() + "/auth/v1/signup", credentials(email, password), true, -1);
    }

    /// Signs in with email and password.
    ///
    /// #### Parameters
    ///
    /// - `email`: the email
    ///
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// the session
    public AsyncResource<SupabaseSession> signIn(String email, String password) {
        return tokenRequest(supabase.getUrl() + "/auth/v1/token?grant_type=password",
                credentials(email, password), false, -1);
    }

    /// Exchanges the refresh token for a new session. Concurrent calls share one request.
    ///
    /// #### Returns
    ///
    /// the new session; fails when there is no refresh token
    public AsyncResource<SupabaseSession> refresh() {
        AsyncResource<SupabaseSession> out = new AsyncResource<SupabaseSession>();
        SupabaseSession s = getSession();
        if (s == null || s.getRefreshToken() == null) {
            out.error(new CloudHttpException(401, "No refresh token"));
            return out;
        }
        if (refreshing != null) {
            refreshing.add(out);
            return out;
        }
        final List<AsyncResource<SupabaseSession>> l = new ArrayList<AsyncResource<SupabaseSession>>();
        refreshing = l;
        l.add(out);
        final int startedAt = generation;
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("refresh_token", s.getRefreshToken());
        AsyncResource<SupabaseSession> r = tokenRequest(
                supabase.getUrl() + "/auth/v1/token?grant_type=refresh_token", body, false, startedAt);
        r.ready(new com.codename1.util.SuccessCallback<SupabaseSession>() {
            @Override
            public void onSucess(SupabaseSession value) {
                if (refreshing == l) { //NOPMD CompareObjectsWithEquals
                    refreshing = null;
                }
                // the stored session: the refreshed one, or -- when a sign in or
                // sign out replaced it meanwhile -- that newer one
                SupabaseSession answer = getSession();
                for (AsyncResource<SupabaseSession> e : l) {
                    e.complete(answer);
                }
            }
        }).except(new com.codename1.util.SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                if (refreshing == l) { //NOPMD CompareObjectsWithEquals
                    refreshing = null;
                }
                if (generation == startedAt && t instanceof CloudHttpException) {
                    int st = ((CloudHttpException) t).getStatus();
                    if (st == 400 || st == 401) {
                        setSession(null);
                    }
                }
                for (AsyncResource<SupabaseSession> e : l) {
                    e.error(t);
                }
            }
        });
        return out;
    }

    /// Signs out on the server and forgets the session locally.
    ///
    /// #### Returns
    ///
    /// completes with true once the local session is cleared
    public AsyncResource<Boolean> signOut() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        SupabaseSession current = getSession();
        if (current == null) {
            out.complete(Boolean.TRUE);
            return out;
        }
        Map<String, String> h = new HashMap<String, String>();
        h.put("apikey", supabase.getKey());
        h.put("Authorization", "Bearer " + current.getAccessToken());
        setSession(null);
        supabase.getTransport().send("POST", supabase.getUrl() + "/auth/v1/logout", h, new byte[0],
                new AlwaysTrue(out));
        return out;
    }

    private static final class AlwaysTrue implements CloudHttpTransport.Handler {
        private final AsyncResource<Boolean> out;

        AlwaysTrue(AsyncResource<Boolean> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            out.complete(Boolean.TRUE);
        }
    }

    private static Map<String, Object> credentials(String email, String password) {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("email", email);
        body.put("password", password);
        return body;
    }

    private AsyncResource<SupabaseSession> tokenRequest(String url, Map<String, Object> body,
                                                        final boolean allowNoSession,
                                                        final int onlyAtGeneration) {
        final AsyncResource<SupabaseSession> out = new AsyncResource<SupabaseSession>();
        Map<String, String> h = new HashMap<String, String>();
        h.put("apikey", supabase.getKey());
        h.put("Authorization", "Bearer " + supabase.getKey());
        h.put("Content-Type", "application/json; charset=utf-8");
        supabase.getTransport().send("POST", url, h, CloudHttp.toJson(body), new CloudHttpTransport.Handler() {
            @Override
            public void onResponse(int status, byte[] resp, Map<String, String> headers) {
                if (CloudHttp.failed(out, status, resp)) {
                    return;
                }
                SupabaseSession s = SupabaseSession.fromJson(CloudHttp.parseJson(resp));
                if (s == null && !allowNoSession) {
                    out.error(new CloudHttpException(status, resp == null ? "" : StringUtil.newString(resp)));
                    return;
                }
                // onlyAtGeneration >= 0: a refresh, stored only if nothing replaced
                // the session while the request was in flight
                if (s != null && (onlyAtGeneration < 0 || generation == onlyAtGeneration)) {
                    setSession(s);
                }
                out.complete(s);
            }
        });
        return out;
    }
}
