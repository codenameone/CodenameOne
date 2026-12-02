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

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.cloud.ConnectionRequestHttpTransport;
import com.codename1.util.SuccessCallback;

import java.util.HashMap;
import java.util.Map;

/// A Supabase client in pure Java over the project's REST endpoints:
/// PostgREST queries, GoTrue auth, Storage and Realtime.
///
/// Requests carry the anon key and, once a user signs in, the user's access
/// token, so your row level security policies apply. An expired session is
/// refreshed before a request, and a 401 refreshes it once and retries.
///
/// ```java
/// Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
/// supabase.from("countries").select("id,name").eq("continent", "Europe").order("name", true).limit(10)
///         .execute().ready(new SuccessCallback<List<Map<String, Object>>>() {
///     public void onSucess(List<Map<String, Object>> rows) {
///         Log.p("Got " + rows.size() + " countries");
///     }
/// });
/// ```
public class Supabase {
    private final String url;
    private final String key;
    private CloudHttpTransport transport = new ConnectionRequestHttpTransport();
    private final SupabaseAuth auth;
    private SupabaseStorage storage;
    private SupabaseRealtime realtime;

    /// Creates a client.
    ///
    /// #### Parameters
    ///
    /// - `url`: the project URL, `https://xyzcompany.supabase.co`
    ///
    /// - `anonKey`: the project's anon (public) key
    public Supabase(String url, String anonKey) {
        this.url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.key = anonKey;
        this.auth = new SupabaseAuth(this);
    }

    /// The project URL without a trailing slash.
    ///
    /// #### Returns
    ///
    /// the URL
    public String getUrl() {
        return url;
    }

    /// The anon key.
    ///
    /// #### Returns
    ///
    /// the key
    public String getKey() {
        return key;
    }

    /// Replaces the HTTP transport, for tests or a custom stack.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(CloudHttpTransport transport) {
        this.transport = transport;
    }

    CloudHttpTransport getTransport() {
        return transport;
    }

    /// The GoTrue auth client.
    ///
    /// #### Returns
    ///
    /// the auth client
    public SupabaseAuth auth() {
        return auth;
    }

    /// Starts a PostgREST query or write on a table or view.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table name
    ///
    /// #### Returns
    ///
    /// a new query builder
    public PostgrestQuery from(String table) {
        return new PostgrestQuery(this, table);
    }

    /// The Storage client.
    ///
    /// #### Returns
    ///
    /// the storage client
    public SupabaseStorage storage() {
        if (storage == null) {
            storage = new SupabaseStorage(this);
        }
        return storage;
    }

    /// The Realtime client.
    ///
    /// #### Returns
    ///
    /// the realtime client
    public SupabaseRealtime realtime() {
        if (realtime == null) {
            realtime = new SupabaseRealtime(this);
        }
        return realtime;
    }

    SupabaseRealtime existingRealtime() {
        return realtime;
    }

    String bearer() {
        SupabaseSession s = auth.getSession();
        return s != null && s.getAccessToken() != null ? s.getAccessToken() : key;
    }

    /// Sends an authenticated request. Refreshes an expired session first and
    /// retries once after a 401.
    void send(String method, String fullUrl, Map<String, String> headers, byte[] body,
              CloudHttpTransport.Handler handler) {
        SupabaseSession s = auth.getSession();
        if (s != null && s.isExpired() && s.getRefreshToken() != null) {
            auth.refresh().ready(new Resend(this, method, fullUrl, headers, body, handler, true))
                    .except(new ResendAfterError(this, method, fullUrl, headers, body, handler));
            return;
        }
        sendNow(method, fullUrl, headers, body, handler, true);
    }

    void sendNow(String method, String fullUrl, Map<String, String> headers, byte[] body,
                 CloudHttpTransport.Handler handler, boolean retry) {
        Map<String, String> h = headers == null ? new HashMap<String, String>() : new HashMap<String, String>(headers);
        h.put("apikey", key);
        h.put("Authorization", "Bearer " + bearer());
        SupabaseSession s = auth.getSession();
        if (retry && s != null && s.getRefreshToken() != null) {
            transport.send(method, fullUrl, h, body, new RetryOn401(this, method, fullUrl, headers, body, handler));
        } else {
            transport.send(method, fullUrl, h, body, handler);
        }
    }

    private static final class Resend implements SuccessCallback<SupabaseSession> {
        private final Supabase sb;
        private final String method;
        private final String url;
        private final Map<String, String> headers;
        private final byte[] body;
        private final CloudHttpTransport.Handler handler;
        private final boolean retry;

        Resend(Supabase sb, String method, String url, Map<String, String> headers, byte[] body,
               CloudHttpTransport.Handler handler, boolean retry) {
            this.sb = sb;
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
            this.handler = handler;
            this.retry = retry;
        }

        @Override
        public void onSucess(SupabaseSession value) {
            sb.sendNow(method, url, headers, body, handler, retry);
        }
    }

    private static final class ResendAfterError implements SuccessCallback<Throwable> {
        private final Resend resend;

        ResendAfterError(Supabase sb, String method, String url, Map<String, String> headers, byte[] body,
                         CloudHttpTransport.Handler handler) {
            resend = new Resend(sb, method, url, headers, body, handler, false);
        }

        @Override
        public void onSucess(Throwable t) {
            resend.onSucess(null);
        }
    }

    private static final class RetryOn401 implements CloudHttpTransport.Handler {
        private final Supabase sb;
        private final String method;
        private final String url;
        private final Map<String, String> headers;
        private final byte[] body;
        private final CloudHttpTransport.Handler handler;

        RetryOn401(Supabase sb, String method, String url, Map<String, String> headers, byte[] body,
                   CloudHttpTransport.Handler handler) {
            this.sb = sb;
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
            this.handler = handler;
        }

        @Override
        public void onResponse(final int status, final byte[] resp, final Map<String, String> h) {
            if (status != 401) {
                handler.onResponse(status, resp, h);
                return;
            }
            sb.auth().refresh().ready(new Resend(sb, method, url, headers, body, handler, false))
                    .except(new SuccessCallback<Throwable>() {
                        @Override
                        public void onSucess(Throwable t) {
                            handler.onResponse(status, resp, h);
                        }
                    });
        }
    }
}
