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

import com.codename1.impl.linux.LinuxImplementation;
import com.codename1.io.JSONParser;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.List;
import com.codename1.ui.TextField;
import com.codename1.ui.Container;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.util.UITimer;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Map;

/// Desktop benchmark app: 1,000 records from a bundled JSON file, a filter field
/// and a detail form. Same behaviour as the Electron and Tauri apps beside it.
public class BenchApp {
    static ArrayList<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
    static boolean first;
    static long startNanos = System.nanoTime();

    public static void main(String[] args) {
        Display.init(null);
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                show();
            }
        });
        LinuxImplementation.runMainEventLoop();
    }

    @SuppressWarnings("unchecked")
    static void show() {
        try {
            InputStreamReader in = new InputStreamReader(
                    Display.getInstance().getResourceAsStream(BenchApp.class, "/records.json"), "UTF-8");
            Map<String, Object> root = new JSONParser().parseJSON(in);
            in.close();
            for (Object o : (java.util.List<Object>) root.get("root")) {
                all.add((Map<String, Object>) o);
            }
        } catch (Exception e) {
            System.out.println("CN1BENCH load failed " + e);
        }
        final DefaultListModel<String> model = new DefaultListModel<String>();
        final List<String> list = new List<String>(model);
        final ArrayList<Map<String, Object>> shown = new ArrayList<Map<String, Object>>();
        final TextField filter = new TextField("", "Filter", 20, TextField.ANY);
        final Label name = new Label(), email = new Label(), company = new Label(), city = new Label(), notes = new Label();
        final Refill refill = new Refill(model, shown, filter, list);
        filter.addDataChangedListener(new DataChangedListener() {
            public void dataChanged(int type, int index) {
                refill.run();
            }
        });
        list.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                int i = list.getSelectedIndex();
                if (i >= 0 && i < shown.size()) {
                    Map<String, Object> r = shown.get(i);
                    name.setText("" + r.get("name"));
                    email.setText("" + r.get("email"));
                    company.setText("" + r.get("company"));
                    city.setText("" + r.get("city"));
                    notes.setText("" + r.get("notes"));
                }
            }
        });
        refill.run();
        Form f = new Form("Records", new BorderLayout()) {
            public void paint(com.codename1.ui.Graphics g) {
                super.paint(g);
                if (!first) {
                    first = true;
                    System.out.println("CN1BENCH first_frame_epoch_ms=" + System.currentTimeMillis());
                }
            }
        };
        Container left = new Container(new BorderLayout());
        left.add(BorderLayout.NORTH, filter).add(BorderLayout.CENTER, list);
        Container detail = new Container(BoxLayout.y());
        detail.add(name).add(email).add(company).add(city).add(notes);
        f.add(BorderLayout.CENTER, left).add(BorderLayout.EAST, detail);
        f.show();
        if (System.getenv("BENCH") != null) {
            // 6 s after the first frame, filter 50 times, one per frame so each
            // result is laid out and painted before the next, then report.
            final String[] q = {"a", "an", "ann", "o", "or", "", "ch", "e", "el", "k"};
            UITimer.timer(6000, false, f, new Runnable() {
                int i;
                public void run() {
                    filter.setText(i < 50 ? q[i % q.length] : "");
                    f.revalidate();
                    if (i++ < 50) {
                        UITimer.timer(16, false, f, this);
                    } else {
                        UITimer.timer(32, false, f, new Runnable() {
                            public void run() {
                                System.out.println("CN1BENCH filtered_epoch_ms=" + System.currentTimeMillis() + " rows=" + shown.size());
                            }
                        });
                    }
                }
            });
        }
    }

    static class Refill implements Runnable {
        final DefaultListModel<String> model;
        final ArrayList<Map<String, Object>> shown;
        final TextField filter;
        final List<String> list;

        Refill(DefaultListModel<String> m, ArrayList<Map<String, Object>> s, TextField f, List<String> l) {
            model = m; shown = s; filter = f; list = l;
        }

        public void run() {
            String q = filter.getText().toLowerCase();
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
    }
}
