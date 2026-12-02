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

import com.codename1.mapping.JsonValues;

import java.util.HashMap;
import java.util.Map;

/// A signed-in Supabase user session: the access token, the refresh token
/// and when the access token expires.
public final class SupabaseSession {
    private final String accessToken;
    private final String refreshToken;
    private final long expiresAt;
    private final String userId;
    private final String email;

    /// Creates a session.
    ///
    /// #### Parameters
    ///
    /// - `accessToken`: the JWT sent with requests
    ///
    /// - `refreshToken`: the token that renews the session
    ///
    /// - `expiresAt`: when the access token expires, in seconds since the epoch
    ///
    /// - `userId`: the user ID
    ///
    /// - `email`: the user's email, may be null
    public SupabaseSession(String accessToken, String refreshToken, long expiresAt, String userId, String email) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresAt = expiresAt;
        this.userId = userId;
        this.email = email;
    }

    /// Reads a session from a GoTrue token response.
    ///
    /// #### Parameters
    ///
    /// - `json`: the parsed response
    ///
    /// #### Returns
    ///
    /// the session, or null when the response holds no access token
    public static SupabaseSession fromJson(Map<String, Object> json) {
        String access = JsonValues.getString(json, "access_token");
        if (access == null) {
            return null;
        }
        long expiresAt = (long) JsonValues.getDouble(json, "expires_at", 0);
        if (expiresAt == 0) {
            expiresAt = System.currentTimeMillis() / 1000 + (long) JsonValues.getDouble(json, "expires_in", 3600);
        }
        Map<String, Object> user = JsonValues.getMap(json, "user");
        String id = JsonValues.getString(user, "id");
        if (id == null) {
            id = JsonValues.getString(json, "user_id");
        }
        String email = JsonValues.getString(user, "email");
        if (email == null) {
            email = JsonValues.getString(json, "email");
        }
        return new SupabaseSession(access, JsonValues.getString(json, "refresh_token"), expiresAt, id, email);
    }

    Map<String, Object> toJson() {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("access_token", accessToken);
        if (refreshToken != null) {
            m.put("refresh_token", refreshToken);
        }
        m.put("expires_at", Long.valueOf(expiresAt));
        if (userId != null) {
            m.put("user_id", userId);
        }
        if (email != null) {
            m.put("email", email);
        }
        return m;
    }

    /// The access token (a JWT).
    ///
    /// #### Returns
    ///
    /// the token
    public String getAccessToken() {
        return accessToken;
    }

    /// The refresh token.
    ///
    /// #### Returns
    ///
    /// the token, may be null
    public String getRefreshToken() {
        return refreshToken;
    }

    /// When the access token expires.
    ///
    /// #### Returns
    ///
    /// seconds since the epoch
    public long getExpiresAt() {
        return expiresAt;
    }

    /// The user ID.
    ///
    /// #### Returns
    ///
    /// the ID, may be null
    public String getUserId() {
        return userId;
    }

    /// The user's email.
    ///
    /// #### Returns
    ///
    /// the email, may be null
    public String getEmail() {
        return email;
    }

    /// True when the access token expires within the next minute.
    ///
    /// #### Returns
    ///
    /// whether the session needs a refresh
    public boolean isExpired() {
        return expiresAt - 60 <= System.currentTimeMillis() / 1000;
    }
}
