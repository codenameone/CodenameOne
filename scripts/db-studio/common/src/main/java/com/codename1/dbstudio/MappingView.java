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
package com.codename1.dbstudio;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.table.TableLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The ORM mapping: how each object is stored. A searchable list of entities on the
/// left; on the right the selected entity's mapping sheet, its fields on one side, the
/// columns they become on the other and a line from each field to its column, colored by
/// whether the compared schema agrees. Under it, what each relation really becomes: a key
/// column pointing at the target's key, a join table, or nothing on this side.
final class MappingView {
    /// The engine whose planned SQL types the sheet shows; null picks the first.
    private static String engine;
    private static String search = "";

    private MappingView() {
    }

    static Component show(final DbStudio app, final Map<String, Object> model, String target) {
        List<Map<String, Object>> entities = Data.maps(model, "entities");
        if (entities.isEmpty()) {
            return new SpanLabel("The project has no @Entity classes, or they are not compiled yet.");
        }
        Map<String, Object> selected = null;
        for (Map<String, Object> e : entities) {
            String n = Data.s(e, "name", "");
            if (n.equals(target) || Data.simple(n).equals(target)) {
                selected = e;
            }
        }
        if (selected == null) {
            selected = entities.get(0);
        }
        final String selectedName = Data.s(selected, "name", "");

        Container list = new Container(BoxLayout.y());
        list.setUIID("StudioMapList");
        list.setScrollableY(true);
        final Container rows = new Container(BoxLayout.y());
        final TextField filter = new TextField(search, "Search entities", 20, TextField.ANY);
        filter.setUIID("StudioFilter");
        fillList(app, model, rows, selectedName);
        filter.addDataChangedListener((type, index) -> {
            search = filter.getText();
            fillList(app, model, rows, selectedName);
            rows.getParent().revalidate();
        });
        Container listPane = new Container(new BorderLayout());
        listPane.setUIID("StudioMapListPane");
        listPane.add(BorderLayout.NORTH, filter);
        list.add(rows);
        listPane.add(BorderLayout.CENTER, list);

        Container page = new Container(new BorderLayout());
        page.add(BorderLayout.WEST, listPane);
        page.add(BorderLayout.CENTER, sheet(app, model, selected));
        return page;
    }

    private static void fillList(final DbStudio app, Map<String, Object> model, Container rows, String selected) {
        rows.removeAll();
        String q = Data.asciiLower(search == null ? "" : search.trim());
        for (Map<String, Object> e : Data.maps(model, "entities")) {
            final String name = Data.s(e, "name", "");
            String table = Data.s(e, "table", "");
            if (q.length() > 0 && Data.asciiLower(name).indexOf(q) < 0 && Data.asciiLower(table).indexOf(q) < 0) {
                continue;
            }
            Button b = new Button(Data.simple(name) + "  →  " + table);
            b.setUIID(name.equals(selected) ? "StudioNavOn" : "StudioNav");
            String worst = Views.worst(model, name, table);
            if (!"OK".equals(worst) && !name.equals(selected)) {
                b.getAllStyles().setFgColor(Views.color(worst));
            }
            b.addActionListener(ev -> app.go("mapping", name));
            rows.add(b);
        }
    }

    private static String currentEngine(Map<String, Object> model) {
        List<String> engines = Data.strings(Data.map(model, "summary"), "engines");
        if (engine == null || !engines.contains(engine)) {
            engine = engines.isEmpty() ? null : engines.get(0);
        }
        return engine;
    }

    static Component sheet(final DbStudio app, final Map<String, Object> model, Map<String, Object> e) {
        final String full = Data.s(e, "name", "");
        final String table = Data.s(e, "table", "");
        String eng = currentEngine(model);
        boolean compared = Data.map(model, "actual") != null;

        Container tools = new Container(new FlowLayout());
        for (final String en : Data.strings(Data.map(model, "summary"), "engines")) {
            Button b = Views.tool(en, en.equals(eng));
            b.addActionListener(ev -> {
                engine = en;
                app.go("mapping", full);
            });
            tools.add(b);
        }
        Button tb = Views.tool("Open table", false);
        tb.addActionListener(ev -> app.go("table", table));
        tools.add(tb);

        StringBuilder sub = new StringBuilder(full).append(" is stored in table ").append(table);
        if ("no".equals(Data.s(e, "tableExists"))) {
            sub.append(", which the compared schema does not have");
        }
        sub.append(". Key: ").append(Data.s(e, "generation", "assigned"));
        String parent = Data.s(e, "parent", "");
        if (parent.length() > 0 && !parent.startsWith("java/") && !parent.startsWith("java.")) {
            sub.append(". Subclass of ").append(Data.simple(parent)).append(", stored in its hierarchy's table");
        }
        String disc = Data.s(e, "discriminator", "");
        if (disc.length() > 0) {
            sub.append(", discriminator value ").append(disc);
        }
        sub.append(". SQL types are what the ORM creates on ").append(eng).append(compared
                ? "; the right column is what the database really has." : ".");

        Container body = Views.body();
        body.add(Views.heading("Fields and columns"));
        TableLayout tl = new TableLayout(1, 4);
        Container grid = new Container(tl);
        grid.add(tl.createConstraint().widthPercentage(24), new Label("Java field", "StudioHeaderCell"));
        grid.add(tl.createConstraint().widthPercentage(5), new Label("", "StudioHeaderCell"));
        grid.add(tl.createConstraint().widthPercentage(41), new Label("Column", "StudioHeaderCell"));
        grid.add(tl.createConstraint().widthPercentage(30), new Label("Notes", "StudioHeaderCell"));
        List<Map<String, Object>> fields = Data.maps(e, "fields");
        for (Map<String, Object> f : fields) {
            String planned = Data.s(Data.map(f, "types"), eng, "");
            String actual = Data.s(f, "actualType", "");
            int status = !compared ? Views.NEUTRAL : "missing".equals(actual) ? Views.ERROR
                    : sameType(planned, actual) ? Views.OK : Views.WARNING;
            String jt = shortType(Data.s(f, "javaType", ""));
            grid.add(box(Data.s(f, "field", ""), jt.length() == 0 && Data.s(f, "relation", "").length() > 0
                    ? "reference" : jt));
            grid.add(new Connector(status));
            String colType = planned.length() == 0 ? "(no column)" : planned;
            if (compared) {
                colType += "missing".equals(actual) ? "   • missing in database"
                        : sameType(planned, actual) ? "" : "   • database: " + actual;
            }
            grid.add(box(Data.s(f, "column", ""), colType));
            SpanLabel notes = new SpanLabel(notes(f));
            notes.setTextUIID("StudioSubtle");
            grid.add(notes);
        }
        body.add(grid);

        List<Map<String, Object>> rels = Data.maps(e, "relations");
        if (!rels.isEmpty()) {
            body.add(Views.heading("Relations"));
            for (Map<String, Object> r : rels) {
                body.add(relation(app, r, Data.simple(full)));
            }
        }
        body.add(Views.heading("Findings"));
        int n = 0;
        for (Map<String, Object> f : Data.maps(model, "findings")) {
            if (Views.about(f, full, table)) {
                body.add(Views.findingRow(app, f));
                n++;
            }
        }
        if (n == 0) {
            body.add(new Label("None", "StudioSubtle"));
        }
        return Views.page(Views.header(Data.simple(full) + "  →  " + table, sub.toString(), tools), body);
    }

    /// What a relation becomes in the database.
    private static Component relation(final DbStudio app, Map<String, Object> r, String owner) {
        final String target = Data.s(r, "target", "");
        String kind = Data.s(r, "kind", "");
        String mappedBy = Data.s(r, "mappedBy", "");
        String targetTable = Data.s(r, "targetTable", Data.simple(target));
        List<String> cols = Data.strings(r, "columns");
        List<String> tcols = Data.strings(r, "targetColumns");
        String how;
        if (mappedBy.length() > 0) {
            how = "Nothing is stored in this table: " + Data.simple(target) + "." + mappedBy
                    + " owns the relation, so the key column lives in " + targetTable + ".";
        } else if (!cols.isEmpty()) {
            how = "Column " + String.join(", ", cols) + " holds the key of " + targetTable + " ("
                    + String.join(", ", tcols) + ")" + (Data.b(r, "nullable") ? ", nullable." : ", required.");
        } else if (Data.s(r, "joinTable", "").length() > 0) {
            Map<String, Object> jt = Data.map(r, "joinColumns");
            List<String> names = new ArrayList<String>();
            for (Map<String, Object> c : Data.maps(jt, "columns")) {
                names.add(Data.s(c, "name", "") + " " + Data.s(c, "type", ""));
            }
            how = "Stored in join table " + Data.s(r, "joinTable", "") + (names.isEmpty() ? "" : " ("
                    + String.join(", ", names) + ")") + ", one row per link.";
        } else {
            how = "Stored outside this table.";
        }
        String extra = (Data.b(r, "lazy") ? "Lazy" : "Eager") + " fetch"
                + (Data.i(r, "cascade", 0) != 0 ? ", cascades" : "")
                + (Data.s(r, "orderBy", "").length() > 0 ? ", ordered by " + Data.s(r, "orderBy", "") : "")
                + (Data.s(r, "orderColumn", "").length() > 0 ? ", order column " + Data.s(r, "orderColumn", "") : "")
                + ".";
        Container row = new Container(BoxLayout.y());
        row.setUIID("StudioRow");
        Button title = new Button(owner + "." + Data.s(r, "field", "") + "   " + kind + "   →  "
                + Data.simple(target));
        title.setUIID("StudioRowName");
        title.addActionListener(ev -> app.go("mapping", target));
        row.add(title);
        SpanLabel h = new SpanLabel(how + " " + extra);
        h.setTextUIID("StudioMessage");
        row.add(h);
        return row;
    }

    private static Container box(String name, String type) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("StudioMapBox");
        c.add(new Label(name, "StudioMapName"));
        c.add(new Label(type, "StudioMapType"));
        return c;
    }

    private static String notes(Map<String, Object> f) {
        List<String> n = new ArrayList<String>();
        if (Data.b(f, "id")) {
            n.add(Data.b(f, "generated") ? "primary key, generated" : "primary key");
        }
        if (Data.s(f, "relation", "").length() > 0) {
            n.add("key of " + Data.s(f, "relation", ""));
        }
        if (Data.b(f, "version")) {
            n.add("optimistic lock version");
        }
        if (Data.b(f, "unique")) {
            n.add("unique");
        }
        n.add(Data.b(f, "nullable") ? "nullable" : "not null");
        if (Data.s(f, "explicitType", "").length() > 0) {
            n.add("type set by @Column");
        }
        if (Data.s(f, "collation", "").length() > 0) {
            n.add("collation " + Data.s(f, "collation", ""));
        }
        return String.join(", ", n);
    }

    private static String shortType(String javaType) {
        int dot = javaType.lastIndexOf('.');
        return dot < 0 ? javaType : javaType.substring(dot + 1);
    }

    /// Whether two SQL types name the same thing, ignoring case, spacing and a display
    /// width (`INT(11)` is `INT`).
    static boolean sameType(String planned, String actual) {
        return norm(planned).equals(norm(actual));
    }

    private static String norm(String t) {
        String s = Data.asciiLower(t == null ? "" : t).replace(" ", "");
        if ("bit(1)".equals(s)) {
            return "bit";
        }
        if (s.startsWith("int(") || s.startsWith("bigint(")) {
            s = s.substring(0, s.indexOf('('));
        }
        return s;
    }

    /// The line from a field to its column, in the color of whether they agree.
    static final class Connector extends Component {
        private final int color;

        Connector(int color) {
            this.color = color;
            setUIID("Container");
        }

        int getColor() {
            return color;
        }

        @Override
        public void paint(Graphics g) {
            int y = getY() + getHeight() / 2;
            int x0 = getX() + 2;
            int x1 = getX() + getWidth() - 4;
            g.setColor(color);
            g.setAntiAliased(true);
            g.fillRect(x0, y - 1, x1 - x0, 2);
            g.fillTriangle(x1 + 3, y, x1 - 5, y - 5, x1 - 5, y + 5);
            g.fillArc(x0 - 3, y - 4, 8, 8, 0, 360);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(40, 20);
        }
    }
}
