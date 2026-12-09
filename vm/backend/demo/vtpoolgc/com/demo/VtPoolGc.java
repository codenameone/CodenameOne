/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.demo;

import com.codename1.backend.DataSource;
import com.codename1.backend.Database;
import com.codename1.backend.HttpServer;

import java.util.List;
import java.util.Map;

/**
 * Collection against virtual threads that hold a POOLED database connection --
 * the shape that corrupted a real server's heap (BuildCloud, 2026-12). While a
 * connection is borrowed, the only references to it, its wire buffers and its
 * packet streams are the borrowing virtual thread's own; the pool has let go.
 * Each request borrows, runs queries in a transaction while allocating enough
 * garbage to keep the collector busy, checks every row, and gives it back.
 *
 * Run against a MySQL/MariaDB server with the vtgc.r table (vtpoolgc.py makes
 * it). Usage: VtPoolGc PORT URL. A damaged row answers 500 naming it; the heap
 * corruption this guards against usually kills the process outright, which the
 * driver reports as well.
 */
public class VtPoolGc {
    public static void main(String[] args) throws Exception {
        Database.useEngine(com.codename1.db.sql.MySql.CONNECTOR);
        int port = Integer.parseInt(args[0]);
        final DataSource pool = DataSource.open(args[1], 10, 10000, 30000);
        HttpServer.start("127.0.0.1", port, 512, 8, new HttpServer.Handler() {
            public HttpServer.Response handle(HttpServer.Request request) throws Exception {
                Object bad = pool.inTransaction(new DataSource.Work() {
                    public Object run(Database borrowed) throws Exception {
                        // As a request-scoped transaction holds it: through a
                        // ThreadLocal, so the virtual thread's Thread object is
                        // the only path to the connection.
                        CURRENT.set(borrowed);
                        borrowed = null;
                        try {
                            return checkRows();
                        } finally {
                            CURRENT.remove();
                        }
                    }
                });
                return bad == null ? HttpServer.Response.text(200, "ok")
                        : HttpServer.Response.text(500, String.valueOf(bad));
            }
        });
        System.out.println("vtpoolgc listening on " + port);
        while(true) {
            Thread.sleep(60000);
        }
    }

    static final ThreadLocal CURRENT = new ThreadLocal();

    static Object checkRows() throws Exception {
                        {
                        for(int round = 0 ; round < 3 ; round++) {
                            int from = (int)(System.nanoTime() & 127);
                            List rows = ((Database)CURRENT.get()).query("SELECT id, name, body FROM r WHERE id > ? ORDER BY id LIMIT 60",
                                    new Object[] {Integer.valueOf(from)});
                            Object[] garbage = new Object[64];
                            for(int g = 0 ; g < garbage.length ; g++) {
                                garbage[g] = new byte[512 + g * 16];
                            }
                            for(int i = 0 ; i < rows.size() ; i++) {
                                Map row = (Map)rows.get(i);
                                int id = ((Number)row.get("id")).intValue();
                                if(!("name-" + id).equals(row.get("name"))) {
                                    return "row " + id + " name " + row.get("name");
                                }
                                String body = String.valueOf(row.get("body"));
                                if(!body.startsWith("b" + id + "-") || body.length() != 40 * ("b" + id + "-").length()) {
                                    return "row " + id + " body";
                                }
                            }
                        }
                        return null;
                        }
    }
}
