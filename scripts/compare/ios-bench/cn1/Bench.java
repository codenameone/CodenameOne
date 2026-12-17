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

package com.example.bench;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.ui.util.UITimer;
import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.List;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.list.DefaultListModel;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Map;

/// Mobile benchmark app: 1,000 records from a bundled JSON file, a filter field
/// and a detail form. Same behaviour as the Compose, Flutter and React Native apps.
public class Bench extends Lifecycle {
    private final ArrayList<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
    private final ArrayList<Map<String, Object>> shown = new ArrayList<Map<String, Object>>();
    private final DefaultListModel<String> model = new DefaultListModel<String>();
    private Form main;

    @Override
    @SuppressWarnings("unchecked")
    public void runApp() {
        try {
            InputStreamReader in = new InputStreamReader(CN.getResourceAsStream("/records.json"), "UTF-8");
            Map<String, Object> root = new JSONParser().parseJSON(in);
            in.close();
            for (Object o : (java.util.List<Object>) root.get("root")) {
                all.add((Map<String, Object>) o);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        final TextField filter = new TextField("", "Filter", 20, TextField.ANY);
        final List<String> list = new List<String>(model);
        refill("");
        filter.addDataChangedListener((type, index) -> refill(filter.getText()));
        list.addActionListener(e -> {
            int i = list.getSelectedIndex();
            if (i >= 0 && i < shown.size()) {
                detail(shown.get(i));
            }
        });
        main = new Form(new BorderLayout());
        main.add(BorderLayout.NORTH, filter).add(BorderLayout.CENTER, list);
        main.addShowListener(e -> CN.callSerially(() -> ping("frame", null, filter)));
        main.show();
    }

    // Bench harness: the same three host calls in every arm (see run.sh): /frame at first frame, /go held
    // by the host until it has read the idle footprint, /done after 50 filter changes.
    private void ping(String what, final Runnable then, final TextField filter) {
        ConnectionRequest r = new ConnectionRequest("http://127.0.0.1:18765/" + what, false);
        r.setFailSilently(true);
        r.setReadResponseForErrors(false);
        if (what.equals("frame")) {
            r.addResponseListener(ev -> ping("go", () -> filters(filter), filter));
        } else if (then != null) {
            r.addResponseListener(ev -> then.run());
        }
        NetworkManager.getInstance().addToQueue(r);
    }

    private void filters(final TextField filter) {
        final int[] n = {0};
        final UITimer[] t = new UITimer[1];
        t[0] = UITimer.timer(15, true, main, () -> {
            if (n[0] >= 50) {
                t[0].cancel();
                ping("done", null, filter);
                return;
            }
            filter.setText(n[0]++ % 2 == 0 ? "a" : "");
            refill(filter.getText());
        });
    }

    private void refill(String text) {
        String q = text.toLowerCase();
        model.removeAll();
        shown.clear();
        for (Map<String, Object> r : all) {
            String n = (String) r.get("name");
            if (q.length() == 0 || n.toLowerCase().indexOf(q) >= 0) {
                shown.add(r);
                model.addItem(n);
            }
        }
    }

    private void detail(Map<String, Object> r) {
        Form f = new Form((String) r.get("name"), BoxLayout.y());
        f.add(new Label((String) r.get("email"))).add(new Label((String) r.get("company")))
                .add(new Label((String) r.get("city"))).add(new Label((String) r.get("notes")));
        f.getToolbar().setBackCommand("Back", e -> main.showBack());
        f.show();
    }
}
