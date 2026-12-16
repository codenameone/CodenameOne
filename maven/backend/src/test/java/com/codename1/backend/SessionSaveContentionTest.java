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
package com.codename1.backend;

import com.codename1.backend.security.HttpSessionSecurityContextRepository;
import com.codename1.backend.security.SimpleGrantedAuthority;
import com.codename1.backend.security.UsernamePasswordAuthenticationToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A burst of requests on ONE session -- a console tab firing its fetches -- must
/// not fail any of them with "other requests kept changing it". Found as a 500 on
/// the native server under a push burst: every authenticated request rewrote the
/// security context, so every one was a versioned write racing the others.
class SessionSaveContentionTest {

    /// toMap is protected; the test only needs to see what the repository stores.
    static final class Repo extends HttpSessionSecurityContextRepository {
        Map<String, Object> stored(UsernamePasswordAuthenticationToken auth) {
            return toMap(auth);
        }
    }

    @Test
    @DisplayName("the stored security context reads back EQUAL, so an unchanged one is not rewritten")
    void contextRoundTripsEqual(@TempDir File dir) throws Exception {
        DataSource pool = DataSource.open(new File(dir, "ctx.db").getAbsolutePath(), 2, 5000, 10000);
        try {
            Sessions.Db store = new Sessions.Db(pool);
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("ada", null,
                    Arrays.asList(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("SCOPE_full")));
            Map<String, Object> ctx = new Repo().stored(auth);
            long now = System.currentTimeMillis();
            HttpSession created = new HttpSession("ctx", now, now, 1800);
            created.markNew();
            created.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, ctx);
            store.save(created, null);
            Object back = store.load("ctx").getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
            // saveContext skips the write on equals(); if the database round trip
            // changed the shape, every request would write again.
            assertEquals(ctx, back);
        } finally {
            pool.close();
        }
    }

    @Test
    @DisplayName("concurrent saves of one session all land, none gives up")
    void concurrentSavesAllLand(@TempDir File dir) throws Exception {
        DataSource pool = DataSource.open(new File(dir, "burst.db").getAbsolutePath(), 4, 5000, 10000);
        try {
            Sessions.Db store = new Sessions.Db(pool);
            long now = System.currentTimeMillis();
            HttpSession created = new HttpSession("burst", now, now, 1800);
            created.markNew();
            store.save(created, null);
            int n = 24;
            CountDownLatch start = new CountDownLatch(1);
            AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
            List<Thread> threads = new ArrayList<Thread>();
            for (int i = 0; i < n; i++) {
                final int k = i;
                Thread t = new Thread(() -> {
                    try {
                        HttpSession mine = store.load("burst");
                        mine.setAttribute("k" + k, "v" + k);
                        start.await();
                        store.save(mine, null);
                    } catch (Throwable err) {
                        failed.compareAndSet(null, err);
                    }
                });
                threads.add(t);
                t.start();
            }
            start.countDown();
            for (Thread t : threads) {
                t.join(60000);
            }
            assertNull(failed.get(), "a save gave up: " + failed.get());
            HttpSession merged = store.load("burst");
            for (int i = 0; i < n; i++) {
                assertEquals("v" + i, merged.getAttribute("k" + i), "lost attribute k" + i);
            }
        } finally {
            pool.close();
        }
    }
}
