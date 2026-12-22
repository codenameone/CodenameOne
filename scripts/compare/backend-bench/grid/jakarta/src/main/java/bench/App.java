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

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** The orders service as a Jakarta EE 10 application (Jakarta REST, JSON-B, Bean Validation) on Open Liberty. */
@Path("/")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class App {
    @ApplicationPath("/")
    public static class Config extends Application { }

    public record Address(@NotNull String street, @NotNull String city, @NotNull String region, @NotNull String postalCode, @NotNull String country) { }
    public record OrderLine(@NotEmpty String sku, @NotNull String description, @Min(1) int quantity, double unitPrice) { }
    public record NewOrder(@NotNull String customer, @NotNull String email, @NotNull @Valid Address address, @NotNull List<@Valid OrderLine> lines) { }
    public record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) { }

    static final Map<Long, Order> STORE = new LinkedHashMap<>();
    static final AtomicLong IDS = new AtomicLong(1000);

    static double total(List<OrderLine> lines) {
        double t = 0;
        for (OrderLine l : lines) { t += l.quantity() * l.unitPrice(); }
        return t;
    }

    static {
        for (long i = 1; i <= 1000; i++) {
            List<OrderLine> lines = new ArrayList<>();
            for (long j = 0; j < 20; j++) {
                lines.add(new OrderLine("SKU-WIDGET-" + (i * 20 + j), "Widget number " + j + " of order " + i, (int) (1 + j % 5), 9.5 + j));
            }
            STORE.put(i, new Order(i, "Customer " + i, "customer" + i + "@example.com", new Address("1 Main Street", "Springfield", "IL", "62701", "US"), lines, total(lines)));
        }
    }

    @POST @Path("orders")
    public Order place(@Valid @NotNull NewOrder n) {
        return new Order(IDS.incrementAndGet(), n.customer(), n.email(), n.address(), n.lines(), total(n.lines()));
    }

    @GET @Path("orders/{id}")
    public Response find(@PathParam("id") long id) {
        Order o = STORE.get(id);
        return o == null ? Response.status(404).build() : Response.ok(o).build();
    }

    @GET @Path("orders")
    public List<Order> list(@QueryParam("limit") @DefaultValue("20") int limit) { return STORE.values().stream().limit(limit).toList(); }

    @GET @Path("hello")
    public Map<String, String> hello() { return Map.of("message", "Hello, v1"); }
}
