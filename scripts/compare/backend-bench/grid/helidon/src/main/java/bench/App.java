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

package bench;

import io.helidon.http.Status;
import io.helidon.webserver.WebServer;

/** The orders service on Helidon 4 SE (virtual-thread web server, Jackson media support). */
public final class App {
    private App() { }

    public static void main(String[] args) {
        WebServer.builder().port(18080).routing(r -> r
            .post("/orders", (req, res) -> {
                Model.Order o;
                try { o = Model.place(req.content().as(Model.NewOrder.class)); } catch (RuntimeException e) { o = null; }
                if (o == null) { res.status(Status.BAD_REQUEST_400).send(); } else { res.send(o); }
            })
            .get("/orders/{id}", (req, res) -> {
                Model.Order o = Model.STORE.get(Long.parseLong(req.path().pathParameters().get("id")));
                if (o == null) { res.status(Status.NOT_FOUND_404).send(); } else { res.send(o); }
            })
            .get("/orders", (req, res) -> res.send(Model.list(req.query().first("limit").asInt().orElse(20))))
            .get("/hello", (req, res) -> res.send(Model.hello())))
            .build().start();
    }
}
