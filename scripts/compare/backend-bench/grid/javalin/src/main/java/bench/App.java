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

import io.javalin.Javalin;

/** The orders service on Javalin 6 (Jetty 11, Jackson). */
public final class App {
    private App() { }

    public static void main(String[] args) {
        Javalin.create()
            .post("/orders", ctx -> {
                Model.Order o;
                try { o = Model.place(ctx.bodyAsClass(Model.NewOrder.class)); } catch (RuntimeException e) { o = null; }
                if (o == null) { ctx.status(400); } else { ctx.json(o); }
            })
            .get("/orders/{id}", ctx -> {
                Model.Order o = Model.STORE.get(Long.parseLong(ctx.pathParam("id")));
                if (o == null) { ctx.status(404); } else { ctx.json(o); }
            })
            .get("/orders", ctx -> ctx.json(Model.list(ctx.queryParamAsClass("limit", Integer.class).getOrDefault(20))))
            .get("/hello", ctx -> ctx.json(Model.hello()))
            .start(18080);
    }
}
