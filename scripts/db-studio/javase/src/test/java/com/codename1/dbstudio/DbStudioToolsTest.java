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

import com.codename1.mcp.MCP;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.table.Table;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Drives the studio the way an assistant does -- JSON-RPC into its MCP tools -- over two
/// compiled entities and a SQLite database that lacks one of their columns, and checks
/// what each tool answers and each view puts on screen.
class DbStudioToolsTest {
    private static DbStudio app;
    private static int requestId;

    @BeforeAll
    static void start() throws Exception {
        Path root = Files.createTempDirectory("dbstudio");
        File classes = root.resolve("target/classes").toFile();
        Files.createDirectories(classes.toPath());
        String imports = "import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("shop.Customer", "package shop; " + imports + "@Entity public class Customer { @Id public long id; "
                + "public String name; @OneToMany(mappedBy=\"customer\", fetch=FetchType.EAGER) "
                + "public java.util.List<Purchase> purchases; }");
        sources.put("shop.Purchase", "package shop; " + imports + "@Entity public class Purchase { @Id public long id; "
                + "@ManyToOne public Customer customer; public String note; }");
        File core = new File(com.codename1.annotations.Entity.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        com.codename1.maven.annotations.JavaSourceCompiler.compile(sources, classes, Collections.singletonList(core));
        File db = root.resolve("shop.db").toFile();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE Customer (id INTEGER PRIMARY KEY, name TEXT)");
            // No note column: the mapping reads one, so this is MAP-COLUMN-MISSING.
            s.execute("CREATE TABLE Purchase (id INTEGER PRIMARY KEY, customer_id INTEGER REFERENCES Customer(id))");
            s.execute("INSERT INTO Customer VALUES (1, 'Ada')");
        }
        List<String> args = new ArrayList<String>(Arrays.asList("--classes", classes.getPath(), "--flavour", "client",
                "--url", "jdbc:sqlite:" + db));
        DbStudio.setService(new LocalModelService(root.toString(), args));
        System.setProperty("codename1.arg.desktop.themeMode", "native");
        com.codename1.impl.javase.JavaSEPort.setNativeTheme("/NativeTheme.res");
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            app = new DbStudio();
            app.init(null);
            app.start();
        });
        Map<String, Object> state = waitFor("summary");
        assertEquals("summary", state.get("view"), "the app never finished starting: " + state);
    }

    @Test
    void findingsAreTheValidationList() throws Exception {
        String all = callRaw("db_findings", "{}");
        assertTrue(all.contains("\"ORM-EAGER-COLLECTION\""), all);
        assertTrue(all.contains("\"MAP-COLUMN-MISSING\""), all);
        String map = callRaw("db_findings", "{\"category\":\"MAP\"}");
        assertTrue(map.contains("Purchase.note") || map.contains("note"), map);
        assertTrue(!map.contains("ORM-EAGER-COLLECTION"), map);
        assertEquals(all, callRaw("db_findings", "{\"reload\":true}"), "the same input answers the same bytes");
    }

    @Test
    void eachViewShowsWhatItNames() throws Exception {
        call("db_show", "{\"view\":\"mapping\",\"target\":\"shop.Purchase\",\"note\":\"Entities and their tables\"}");
        boolean missing = false;
        for (MappingView.Connector line : findAll(center(), MappingView.Connector.class)) {
            missing |= line.getColor() == Views.ERROR;
        }
        assertTrue(missing, "Purchase.note has no column in the database, and its line says so");
        assertEquals("Entities and their tables", call("db_state", "{}").get("note"));
        shot("mapping");

        call("db_show", "{\"view\":\"er\",\"target\":\"Purchase\",\"note\":\"\"}");
        NodeGraph er = find(center(), NodeGraph.class);
        assertNotNull(er.getModel().getNode("t:customer"), "a table's neighbour through its foreign key");
        shot("er");

        call("db_show", "{\"view\":\"summary\"}");
        assertNotNull(find(center(), Chart.class), "the summary charts the findings");
        shot("summary");
        call("db_show", "{\"view\":\"findings\"}");
        shot("findings");

        Map<String, Object> s = call("db_show", "{\"view\":\"entity\",\"target\":\"shop.Customer\"}");
        assertEquals("entity", s.get("view"));
        assertNotNull(find(center(), MappingView.Connector.class), "an entity maps its fields to columns");
        shot("entity");

        assertTrue(Data.error(call("db_show", "{\"view\":\"nope\"}")) != null);
    }

    @Test
    void sqlIsReadOnly() throws Exception {
        String rows = callRaw("db_query", "{\"sql\":\"SELECT name FROM Customer\"}");
        assertTrue(rows.contains("Ada"), rows);
        String refused = callRaw("db_query", "{\"sql\":\"DELETE FROM Customer\"}");
        assertTrue(refused.contains("error"), refused);
        assertTrue(callRaw("db_query", "{\"sql\":\"SELECT count(*) FROM Customer\"}").contains("1"));
        String plan = callRaw("db_explain", "{\"sql\":\"SELECT * FROM Purchase WHERE customer_id = 1\"}");
        assertTrue(!plan.contains("\"error\""), plan);
    }

    // ------------------------------------------------------------------ helpers

    /// Paints the form off screen into `target/screens`, for a person to look at.
    private static void shot(String name) throws Exception {
        Thread.sleep(300);
        Path dir = new File("target/screens").toPath();
        Files.createDirectories(dir);
        final String file = dir.resolve(name + ".png").toString();
        Display.getInstance().callSeriallyAndWait(() -> {
            com.codename1.ui.Form f = Display.getInstance().getCurrent();
            f.setSize(new com.codename1.ui.geom.Dimension(1440, 900));
            f.layoutContainer();
            f.revalidate();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(1440, 900, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            try (java.io.OutputStream o = new java.io.FileOutputStream(file)) {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1f);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static Component center() throws Exception {
        final Component[] c = new Component[1];
        Display.getInstance().callSeriallyAndWait(() -> c[0] = app.getCurrentCenter());
        return c[0];
    }

    private static <T> java.util.List<T> findAll(Component c, Class<T> type) {
        java.util.List<T> out = new java.util.ArrayList<T>();
        if (type.isInstance(c)) {
            out.add(type.cast(c));
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                out.addAll(findAll(((Container) c).getComponentAt(i), type));
            }
        }
        return out;
    }

    private static <T> T find(Component c, Class<T> type) {
        if (type.isInstance(c)) {
            return type.cast(c);
        }
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                T t = find(((Container) c).getComponentAt(i), type);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static Map<String, Object> waitFor(String view) throws Exception {
        long deadline = System.currentTimeMillis() + 60000;
        Map<String, Object> s = call("db_state", "{}");
        while (!view.equals(s.get("view")) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
            s = call("db_state", "{}");
        }
        return s;
    }

    private static Map<String, Object> call(String tool, String args) throws Exception {
        return Data.parse(callRaw(tool, args));
    }

    private static String callRaw(String tool, String args) throws Exception {
        String response = MCP.getServer().handleMessage("{\"jsonrpc\":\"2.0\",\"id\":" + (++requestId)
                + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + args + "}}");
        Map<String, Object> result = Data.map(Data.parse(response), "result");
        assertNotNull(result, response);
        return Data.s(Data.maps(result, "content").get(0), "text", "{}");
    }
}
