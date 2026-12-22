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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** The orders model every arm without a validating binder shares: records, the 1,000 prefilled orders, and the 400 rules. */
public final class Model {
    public record Address(String street, String city, String region, String postalCode, String country) { }
    public record OrderLine(String sku, String description, int quantity, double unitPrice) { }
    public record NewOrder(String customer, String email, Address address, List<OrderLine> lines) { }
    public record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) { }

    public static final Map<Long, Order> STORE = new LinkedHashMap<>();
    public static final AtomicLong IDS = new AtomicLong(1000);

    private Model() { }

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

    /** Null when the order breaks a rule (the caller answers 400), else the stored order. */
    public static Order place(NewOrder n) {
        if (n == null || n.customer() == null || n.email() == null || n.address() == null || n.lines() == null) { return null; }
        Address a = n.address();
        if (a.street() == null || a.city() == null || a.region() == null || a.postalCode() == null || a.country() == null) { return null; }
        for (OrderLine l : n.lines()) {
            if (l == null || l.sku() == null || l.sku().isEmpty() || l.description() == null || l.quantity() < 1) { return null; }
        }
        return new Order(IDS.incrementAndGet(), n.customer(), n.email(), a, n.lines(), total(n.lines()));
    }

    public static List<Order> list(int limit) {
        return STORE.values().stream().limit(limit).toList();
    }

    public static Map<String, String> hello() { return Map.of("message", "Hello, v1"); }
}
