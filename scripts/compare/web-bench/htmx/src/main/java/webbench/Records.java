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

package webbench;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.*;
import com.codename1.backend.mvc.*;

import java.util.ArrayList;
import java.util.List;

/** The list-filter-detail app: a page, a list fragment for the filter, a detail fragment. */
@Controller
public class Records {
    @GetMapping("/")
    public String page(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("records", filter(q));
        return "index";
    }

    @GetMapping("/list")
    public String list(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("records", filter(q));
        return "index :: rows";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") int id, Model model) {
        if (id < 1 || id > Data.ALL.size()) return null;
        model.addAttribute("rec", Data.ALL.get(id - 1));
        return "detail :: detail";
    }

    private static List<Rec> filter(String q) {
        if (q == null || q.length() == 0) return Data.ALL;
        String s = q.toLowerCase();
        List<Rec> out = new ArrayList<Rec>();
        for (int i = 0; i < Data.ALL.size(); i++) {
            Rec r = Data.ALL.get(i);
            if (r.getName().toLowerCase().indexOf(s) >= 0) out.add(r);
        }
        return out;
    }
}
