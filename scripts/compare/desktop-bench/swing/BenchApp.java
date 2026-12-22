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

import java.awt.BorderLayout;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Swing arm of the desktop benchmark: same records, filter and detail pane as the other apps. */
public class BenchApp {
    static final List<String[]> all = new ArrayList<>();
    static final List<String[]> shown = new ArrayList<>();
    static boolean first;

    static void mark(String n) {
        System.out.println("BENCH " + n + "_epoch_ms=" + System.currentTimeMillis());
        System.out.flush();
    }

    public static void main(String[] a) throws IOException {
        String s = new String(BenchApp.class.getResourceAsStream("/records.json").readAllBytes(), "UTF-8");
        Matcher m = Pattern.compile("\"name\":\"(.*?)\",\"email\":\"(.*?)\",\"company\":\"(.*?)\",\"city\":\"(.*?)\",\"notes\":\"(.*?)\"").matcher(s);
        while (m.find()) {
            all.add(new String[] {m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)});
        }
        SwingUtilities.invokeLater(BenchApp::show);
    }

    static void show() {
        JFrame f = new JFrame("Records");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override public void paint(Graphics g) {
                super.paint(g);
                if (!first) { first = true; mark("first_frame"); }
            }
        };
        DefaultListModel<String> model = new DefaultListModel<>();
        JList<String> list = new JList<>(model);
        JTextField q = new JTextField();
        JLabel[] d = {new JLabel(), new JLabel(), new JLabel(), new JLabel(), new JLabel()};
        Runnable refill = () -> {
            String s = q.getText().toLowerCase();
            model.clear();
            shown.clear();
            for (String[] r : all) {
                if (s.isEmpty() || r[0].toLowerCase().contains(s)) { shown.add(r); model.addElement(r[0]); }
            }
        };
        q.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refill.run(); }
            public void removeUpdate(DocumentEvent e) { refill.run(); }
            public void changedUpdate(DocumentEvent e) { refill.run(); }
        });
        list.addListSelectionListener(e -> {
            int i = list.getSelectedIndex();
            if (i >= 0 && i < shown.size()) {
                for (int k = 0; k < 5; k++) d[k].setText(shown.get(i)[k]);
            }
        });
        JPanel left = new JPanel(new BorderLayout());
        left.add(q, BorderLayout.NORTH);
        left.add(new JScrollPane(list), BorderLayout.CENTER);
        JPanel detail = new JPanel(new GridLayout(5, 1));
        for (JLabel l : d) detail.add(l);
        root.add(left, BorderLayout.WEST);
        root.add(detail, BorderLayout.CENTER);
        left.setPreferredSize(new java.awt.Dimension(360, 600));
        f.setContentPane(root);
        refill.run();
        f.setSize(900, 600);
        f.setVisible(true);
        if (System.getenv("BENCH") != null) {
            // One filter per event-loop turn, each laid out and painted before the next.
            String[] qs = {"a", "an", "ann", "o", "or", "", "ch", "e", "el", "k"};
            int[] i = {0};
            Timer t = new Timer(16, null);
            t.addActionListener(e -> {
                q.setText(i[0] < 50 ? qs[i[0] % qs.length] : "");
                root.validate();
                root.paintImmediately(root.getBounds());
                if (i[0]++ == 50) { t.stop(); SwingUtilities.invokeLater(() -> mark("filtered")); }
            });
            t.setInitialDelay(6000);
            t.start();
        }
    }
}
