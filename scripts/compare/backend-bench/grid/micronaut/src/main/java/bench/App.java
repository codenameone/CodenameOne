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

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.runtime.Micronaut;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.validation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Controller("/")
@Validated
public class App {
    @Serdeable public record Address(@NotNull String street, @NotNull String city, @NotNull String region, @NotNull String postalCode, @NotNull String country) { }
    @Serdeable public record OrderLine(@NotEmpty String sku, @NotNull String description, @Min(1) int quantity, double unitPrice) { }
    @Serdeable public record NewOrder(@NotNull String customer, @NotNull String email, @NotNull @Valid Address address, @NotNull List<@Valid OrderLine> lines) { }
    @Serdeable public record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) { }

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

    @Post("/orders")
    public Order place(@Body @Valid NewOrder n) {
        return new Order(IDS.incrementAndGet(), n.customer(), n.email(), n.address(), n.lines(), total(n.lines()));
    }

    @Get("/orders/{id}")
    public HttpResponse<Order> find(long id) {
        Order o = STORE.get(id);
        return o == null ? HttpResponse.notFound() : HttpResponse.ok(o);
    }

    @Get("/orders{?limit}")
    public List<Order> list(@QueryValue(defaultValue = "20") int limit) {
        return STORE.values().stream().limit(limit).toList();
    }

    @Get("/hello")
    public Map<String, String> hello() { return Map.of("message", "Hello, v1"); }

    public static void main(String[] args) { Micronaut.run(App.class, args); }
}
