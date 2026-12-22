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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.AbstractVerticle;
import io.vertx.core.DeploymentOptions;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;

/** The orders service on Vert.x 4 Web, one verticle per core with Jackson databind. */
public final class App extends AbstractVerticle {
    static final ObjectMapper JSON = new ObjectMapper();

    static void send(RoutingContext ctx, Object o) {
        try {
            ctx.response().putHeader("content-type", "application/json").end(io.vertx.core.buffer.Buffer.buffer(JSON.writeValueAsBytes(o)));
        } catch (Exception e) { ctx.response().setStatusCode(500).end(); }
    }

    @Override
    public void start() {
        Router r = Router.router(vertx);
        r.post("/orders").handler(BodyHandler.create());
        r.post("/orders").handler(ctx -> {
            Model.Order o;
            try { o = Model.place(JSON.readValue(ctx.body().buffer().getBytes(), Model.NewOrder.class)); } catch (Exception e) { o = null; }
            if (o == null) { ctx.response().setStatusCode(400).end(); } else { send(ctx, o); }
        });
        r.get("/orders/:id").handler(ctx -> {
            Model.Order o = Model.STORE.get(Long.parseLong(ctx.pathParam("id")));
            if (o == null) { ctx.response().setStatusCode(404).end(); } else { send(ctx, o); }
        });
        r.get("/orders").handler(ctx -> {
            String l = ctx.queryParams().get("limit");
            send(ctx, Model.list(l == null ? 20 : Integer.parseInt(l)));
        });
        r.get("/hello").handler(ctx -> send(ctx, Model.hello()));
        vertx.createHttpServer().requestHandler(r).listen(18080);
    }

    public static void main(String[] args) {
        Vertx.vertx().deployVerticle(App::new, new DeploymentOptions().setInstances(Runtime.getRuntime().availableProcessors()));
    }
}
