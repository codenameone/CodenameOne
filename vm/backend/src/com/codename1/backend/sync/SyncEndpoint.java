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
/// has to cover its path, `/sync` and `/sync/**`. The user of [SyncRules] is
/// `Authentication.getName()`. A device remembers it and is refused under
/// another, so it has to be a name that an account keeps.
///
/// The settings:
///
/// - `cn1.sync.path`: the path, `/sync` by default. The files of
///   `@SyncedFile` fields are below it, at `/sync/file`.
/// - `cn1.sync.maxFileMegabytes`: the largest file taken from a device, 25 by
///   default
/// - `cn1.sync.keepDays`: how long deletions are remembered, 90 by default. A
///   device that was away longer reads all its rows again; its own edits are
///   applied all the same.
public final class SyncEndpoint implements HttpServer.Handler {
    /// The setting for the path.
    public static final String PATH = "cn1.sync.path";
    /// The setting for how many days deletions are remembered.
    public static final String KEEP_DAYS = "cn1.sync.keepDays";

    /// The setting for the largest file, in megabytes.
    public static final String MAX_FILE = "cn1.sync.maxFileMegabytes";

    private static final Logger LOG = Logger.getLogger(SyncEndpoint.class);
    private static final long DAY = 24L * 60 * 60 * 1000;

    private final SyncServer server;
    private final SyncRules rules;
    private final SyncFiles files;
    private final byte[] path;
    private final byte[] filePath;
    private final long maxFile;
    private final long keep;
    private final AtomicLong pruned = new AtomicLong();

    private SyncEndpoint(EntityManager entities, SyncRules rules, String path, long keep, long maxFile)
            throws IOException {
        this.server = SyncServer.open(entities, rules);
        this.rules = rules;
        this.files = new SyncFiles(entities);
        this.path = path.getBytes("UTF-8");
        this.filePath = (path + "/file").getBytes("UTF-8");
        this.maxFile = maxFile;
        this.keep = keep;
    }

    /// Opens the server side of sync with the application's settings.
    public static SyncEndpoint fromConfig(Config config, EntityManager entities, SyncRules rules)
            throws IOException {
        String path = config.getRoutePath(PATH, "/sync");
        int days = config.getInt(KEEP_DAYS, 90);
        int megabytes = config.getInt(MAX_FILE, 25);
        if (!path.startsWith("/") || days < 1 || megabytes < 1) {
            throw new IOException(PATH + " must start with /, " + KEEP_DAYS + " and " + MAX_FILE + " be at least 1");
        }
        return new SyncEndpoint(entities, rules, path, days * DAY, megabytes * 1024L * 1024);
    }

    /// The server behind this address.
    public SyncServer getServer() {
        return server;
    }

    @Override
    public HttpServer.Response handle(HttpServer.Request request) throws Exception {
        boolean file = request.pathIs(filePath);
        if (!file && !request.pathIs(path)) {
            return null;
        }
        if (!file && !"POST".equals(request.getMethod())) {
            return HttpServer.Response.text(405, "Sync takes POST");
        }
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        if (who == null || !who.isAuthenticated() || who.getName() == null) {
            return HttpServer.Response.text(401, "Sign in to sync");
        }
        if (who.getName().length() > SyncLog.MAX_NAME) {
            return HttpServer.Response.text(400, "The user name is too long to sync");
        }
        if (file) {
            return file(who.getName(), request);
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
        Object owner = ((Map<?, ?>) body).get("user");
        if (owner != null && !who.getName().equals(owner)) {
            // Waited in the device's queue while somebody else signed in there.
            return HttpServer.Response.text(409, "These changes belong to another user");
        }
        String answer = Json.write(server.sync(who.getName(), (Map<?, ?>) body));
        prune();
        return HttpServer.Response.json(200, answer);
    }

    /// `GET ?ref=&at=` answers the part of a file from `at` on, `PUT` stores one
    /// and answers how much there is.
    private HttpServer.Response file(String user, HttpServer.Request request) throws IOException {
        String ref = request.queryParam("ref");
        long at;
        try {
            at = Long.parseLong(String.valueOf(request.queryParam("at")));
        } catch (NumberFormatException error) {
            return HttpServer.Response.text(400, "No position");
        }
        if ("GET".equals(request.getMethod())) {
            byte[] part = files.get(user, rules, ref, at);
            return part == null ? HttpServer.Response.text(404, "No such file")
                    : new HttpServer.Response(200, "application/octet-stream", part);
        }
        if (!"PUT".equals(request.getMethod())) {
            return HttpServer.Response.text(405, "Files take GET and PUT");
        }
        long received = files.put(user, rules, ref, at, request.getBodyBytes(), maxFile);
        if (received == SyncFiles.NOT_READABLE) {
            return HttpServer.Response.text(404, "No row of yours refers to this file");
        }
        if (received == SyncFiles.TOO_LARGE) {
            return HttpServer.Response.text(413, "The file is larger than this server takes");
        }
        if (received == SyncFiles.DAMAGED) {
            return HttpServer.Response.text(422, "The file is not what its reference says");
        }
        return HttpServer.Response.text(200, String.valueOf(received));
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
