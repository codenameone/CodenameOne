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

import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class Api {
    private static final class Item {
        final int id;
        final String name;
        Item(int id, String name) { this.id = id; this.name = name; }
    }

    @GetMapping("/hello")
    public Map<String, Object> hello() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("message", "Hello, v1");
        return out;
    }

    /** Builds 10000 small objects and strings per request, then answers a checksum. */
    @GetMapping("/alloc")
    public Map<String, Object> alloc() {
        List<Item> items = new ArrayList<Item>();
        for (int i = 0; i < 10000; i++) {
            items.add(new Item(i, "item-" + i));
        }
        long sum = 0;
        for (Item it : items) {
            sum += it.name.length() + it.id;
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("n", items.size());
        out.put("checksum", sum);
        return out;
    }
}
