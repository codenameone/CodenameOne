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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class App {
    record Address(@NotNull String street, @NotNull String city, @NotNull String region, @NotNull String postalCode, @NotNull String country) { }
    record OrderLine(@NotEmpty String sku, @NotNull String description, @Min(1) int quantity, double unitPrice) { }
    record NewOrder(@NotNull String customer, @NotNull String email, @NotNull @Valid Address address, @NotNull List<@Valid OrderLine> lines) { }
    record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) { }

    static final Map<Long, Order> STORE = new LinkedHashMap<>();
    static final AtomicLong IDS = new AtomicLong(1000);

    static double total(List<OrderLine> lines) {
        double t = 0;
        for (OrderLine l : lines) { t += l.quantity() * l.unitPrice(); }
        return t;
    }

    static {
        for (long i = 1; i <= 1000; i++) {
            java.util.ArrayList<OrderLine> lines = new java.util.ArrayList<>();
            for (long j = 0; j < 20; j++) {
                lines.add(new OrderLine("SKU-WIDGET-" + (i * 20 + j), "Widget number " + j + " of order " + i, (int) (1 + j % 5), 9.5 + j));
            }
            STORE.put(i, new Order(i, "Customer " + i, "customer" + i + "@example.com", new Address("1 Main Street", "Springfield", "IL", "62701", "US"), lines, total(lines)));
        }
    }

    @PostMapping("/orders")
    Order place(@Valid @RequestBody NewOrder n) {
        return new Order(IDS.incrementAndGet(), n.customer(), n.email(), n.address(), n.lines(), total(n.lines()));
    }

    @GetMapping("/orders/{id}")
    ResponseEntity<Order> find(@PathVariable long id) {
        Order o = STORE.get(id);
        return o == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(o);
    }

    @GetMapping("/orders")
    List<Order> list(@RequestParam(defaultValue = "20") int limit) {
        return STORE.values().stream().limit(limit).toList();
    }

    @GetMapping("/hello")
    Map<String, String> hello() { return Map.of("message", "Hello, v1"); }

    public static void main(String[] args) { SpringApplication.run(App.class, args); }
}
