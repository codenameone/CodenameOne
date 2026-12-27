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
package com.codename1.backend.sync;

import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.log.Logger;
import com.codename1.backend.orm.EntityManager;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.SecurityContextHolder;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/// The address devices sync with. The build adds it to a server that has a
/// [SyncRules] bean.
///
/// It answers a signed-in user only, so the application's `SecurityFilterChain`
/// has to cover its path. The user of [SyncRules] is `Authentication.getName()`.
///
/// The settings:
///
/// - `cn1.sync.path`: the path, `/sync` by default
/// - `cn1.sync.keepDays`: how long deletions are remembered, 90 by default. A
///   device that was away longer reads all its rows again; its own edits are
///   applied all the same.
public final class SyncEndpoint implements HttpServer.Handler {
    /// The setting for the path.
    public static final String PATH = "cn1.sync.path";
    /// The setting for how many days deletions are remembered.
    public static final String KEEP_DAYS = "cn1.sync.keepDays";

    private static final Logger LOG = Logger.getLogger(SyncEndpoint.class);
    private static final long DAY = 24L * 60 * 60 * 1000;

    private final SyncServer server;
    private final byte[] path;
    private final long keep;
    private final AtomicLong pruned = new AtomicLong();

    private SyncEndpoint(SyncServer server, String path, long keep) throws IOException {
        this.server = server;
        this.path = path.getBytes("UTF-8");
        this.keep = keep;
    }

    /// Opens the server side of sync with the application's settings.
    public static SyncEndpoint fromConfig(Config config, EntityManager entities, SyncRules rules)
            throws IOException {
        String path = config.getRoutePath(PATH, "/sync");
        int days = config.getInt(KEEP_DAYS, 90);
        if (!path.startsWith("/") || days < 1) {
            throw new IOException(PATH + " must start with / and " + KEEP_DAYS + " be at least 1");
        }
        return new SyncEndpoint(SyncServer.open(entities, rules), path, days * DAY);
    }

    /// The server behind this address.
    public SyncServer getServer() {
        return server;
    }

    @Override
    public HttpServer.Response handle(HttpServer.Request request) throws Exception {
        if (!request.pathIs(path)) {
            return null;
        }
        if (!"POST".equals(request.getMethod())) {
            return HttpServer.Response.text(405, "Sync takes POST");
        }
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        if (who == null || !who.isAuthenticated() || who.getName() == null) {
            return HttpServer.Response.text(401, "Sign in to sync");
        }
        Object body;
        try {
            body = Json.parse(request.getBody());
        } catch (IOException error) {
            body = null;
        } catch (RuntimeException error) {
            body = null;
        }
        if (!(body instanceof Map)) {
            return HttpServer.Response.text(400, "Not a sync request");
        }
        String answer = Json.write(server.sync(who.getName(), (Map<?, ?>) body));
        prune();
        return HttpServer.Response.json(200, answer);
    }

    /// Once a day, after some request.
    private void prune() {
        long now = System.currentTimeMillis();
        long last = pruned.get();
        if (now - last < DAY || !pruned.compareAndSet(last, now)) {
            return;
        }
        try {
            server.prune(keep);
        } catch (IOException error) {
            LOG.warn("sync: could not forget old deletions", error);
        } catch (RuntimeException error) {
            LOG.warn("sync: could not forget old deletions", error);
        }
    }
}
