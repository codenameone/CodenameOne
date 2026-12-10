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
import com.codename1.ui.Display;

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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Takes the developer guide's DB Studio pictures from a made-up shop: six entities, a
/// SQLite database with a few rows that has drifted from the mapping, and every view.
/// Run on its own, `mvn test -Pexecutable-jar -Dtest=GuideShots -Ddbstudio.guideShots=true`;
/// skipped otherwise. Images land in `target/guide-screens`, to be copied to
/// `docs/developer-guide/img` by hand.
class GuideShots {
    private static int requestId;

    @Test
    void shoot() throws Exception {
        assumeTrue(Boolean.getBoolean("dbstudio.guideShots"), "set dbstudio.guideShots to run");
        Path root = Files.createTempDirectory("dbstudio-guide");
        File classes = root.resolve("target/classes").toFile();
        Files.createDirectories(classes.toPath());
        String head = "package shop; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("shop.Customer", head + "@Entity public class Customer { @Id public long id; "
                + "@Column(unique=true, nullable=false) public String email; public String name; "
                + "@OneToMany(mappedBy=\"customer\") public java.util.List<Order> orders; }");
        sources.put("shop.Order", head + "@Entity public class Order { @Id public long id; "
                + "@ManyToOne public Customer customer; public java.util.Date placedAt; public String status; "
                + "@OneToMany(mappedBy=\"order\", fetch=FetchType.EAGER) public java.util.List<OrderLine> lines; }");
        sources.put("shop.OrderLine", head + "@Entity public class OrderLine { @Id public long id; "
                + "@ManyToOne public Order order; @ManyToOne public Product product; public int quantity; "
                + "public double price; }");
        sources.put("shop.Product", head + "@Entity public class Product { @Id public long id; "
                + "@Column(unique=true, nullable=false) public String sku; @Column(nullable=false) public String name; "
                + "public String description; @ManyToOne public Category category; }");
        sources.put("shop.Category", head + "@Entity public class Category { @Id public long id; "
                + "@Column(nullable=false) public String name; }");
        sources.put("shop.Review", head + "@Entity public class Review { @Id public long id; "
                + "@ManyToOne public Product product; @ManyToOne public Customer author; public int rating; "
                + "public String body; }");
        File core = new File(com.codename1.annotations.Entity.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        com.codename1.maven.annotations.JavaSourceCompiler.compile(sources, classes, Collections.singletonList(core));

        File db = root.resolve("shop.db").toFile();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE Customer (id INTEGER PRIMARY KEY, email TEXT NOT NULL UNIQUE, name TEXT)");
            s.execute("CREATE TABLE Category (id INTEGER PRIMARY KEY, name TEXT NOT NULL)");
            s.execute("CREATE TABLE Product (id INTEGER PRIMARY KEY, sku TEXT NOT NULL UNIQUE, name TEXT NOT NULL, "
                    + "description TEXT, category_id INTEGER REFERENCES Category(id))");
            s.execute("CREATE INDEX Product_category ON Product (category_id)");
            s.execute("CREATE TABLE \"Order\" (id INTEGER PRIMARY KEY, customer_id INTEGER REFERENCES Customer(id), "
                    + "placedAt INTEGER, status TEXT)");
            s.execute("CREATE INDEX Order_customer ON \"Order\" (customer_id)");
            // No index on product_id: the drift the studio reports as PERF-FOREIGN-KEY-UNINDEXED.
            s.execute("CREATE TABLE OrderLine (id INTEGER PRIMARY KEY, order_id INTEGER REFERENCES \"Order\"(id), "
                    + "product_id INTEGER REFERENCES Product(id), quantity INTEGER NOT NULL, price REAL NOT NULL)");
            s.execute("CREATE INDEX OrderLine_order ON OrderLine (order_id)");
            // No body column: a field added to Review without a migration.
            s.execute("CREATE TABLE Review (id INTEGER PRIMARY KEY, product_id INTEGER REFERENCES Product(id), "
                    + "author_id INTEGER REFERENCES Customer(id), rating INTEGER NOT NULL)");
            s.execute("CREATE INDEX Review_product ON Review (product_id)");
            s.execute("CREATE INDEX Review_author ON Review (author_id)");
            String[] customers = {"Ada Lovelace", "Grace Hopper", "Alan Turing", "Edsger Dijkstra", "Barbara Liskov"};
            for (int i = 0; i < customers.length; i++) {
                String mail = customers[i].toLowerCase(java.util.Locale.ROOT).replace(' ', '.') + "@example.com";
                s.execute("INSERT INTO Customer VALUES (" + (i + 1) + ", '" + mail + "', '" + customers[i] + "')");
            }
            s.execute("INSERT INTO Category VALUES (1, 'Coffee'), (2, 'Tea'), (3, 'Equipment')");
            s.execute("INSERT INTO Product VALUES (1, 'CF-ETH-250', 'Ethiopia Guji, 250 g', 'Washed, light roast', 1),"
                    + " (2, 'CF-COL-250', 'Colombia Huila, 250 g', 'Natural, medium roast', 1),"
                    + " (3, 'TE-SEN-100', 'Sencha, 100 g', 'First flush', 2),"
                    + " (4, 'EQ-V60-02', 'Pour-over dripper', 'Ceramic, size 02', 3),"
                    + " (5, 'EQ-GRN-01', 'Hand grinder', 'Conical burrs', 3)");
            for (int i = 1; i <= 12; i++) {
                s.execute("INSERT INTO \"Order\" VALUES (" + i + ", " + (i % 5 + 1) + ", " + (1765000000000L + i * 86400000L)
                        + ", '" + (i < 10 ? "shipped" : "open") + "')");
                s.execute("INSERT INTO OrderLine VALUES (" + (2 * i - 1) + ", " + i + ", " + (i % 5 + 1) + ", " + (i % 3 + 1)
                        + ", " + (12.5 + i % 4) + ")");
                s.execute("INSERT INTO OrderLine VALUES (" + (2 * i) + ", " + i + ", " + ((i + 2) % 5 + 1) + ", 1, 9.0)");
            }
            s.execute("INSERT INTO Review VALUES (1, 1, 1, 5), (2, 4, 2, 4), (3, 5, 3, 5)");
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
            DbStudio app = new DbStudio();
            app.init(null);
            app.start();
        });
        waitFor("summary");
        shot("summary", "{\"view\":\"summary\"}");
        shot("mapping", "{\"view\":\"mapping\"}");
        shot("er", "{\"view\":\"er\"}");
        shot("findings", "{\"view\":\"findings\"}");
        shot("entity", "{\"view\":\"entity\",\"target\":\"shop.Order\"}");
        shot("table", "{\"view\":\"table\",\"target\":\"Product\"}");
        shot("sql", "{\"view\":\"sql\",\"target\":\"SELECT c.name, COUNT(o.id) AS orders FROM Customer c "
                + "LEFT JOIN \\\"Order\\\" o ON o.customer_id = c.id GROUP BY c.name ORDER BY orders DESC\"}");
        shot("note", "{\"view\":\"er\",\"target\":\"OrderLine\",\"note\":\"OrderLine.product_id has no index, so "
                + "every product page scans the whole table. Add CREATE INDEX OrderLine_product ON OrderLine (product_id) "
                + "in the next migration.\"}");
    }

    private static void shot(String name, String show) throws Exception {
        call("db_show", show);
        // Let the queries the view started come back, and a diagram fit itself.
        Thread.sleep(2500);
        Path dir = new File("target/guide-screens").toPath();
        Files.createDirectories(dir);
        final String file = dir.resolve("db-studio-" + name + ".png").toString();
        for (int pass = 0; pass < 2; pass++) {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codename1.ui.Form f = Display.getInstance().getCurrent();
                f.setSize(new com.codename1.ui.geom.Dimension(1440, 900));
                f.layoutContainer();
                f.revalidate();
            });
            Thread.sleep(500);
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            com.codename1.ui.Form f = Display.getInstance().getCurrent();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(1440, 900, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            try (java.io.OutputStream o = new java.io.FileOutputStream(file)) {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1f);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void waitFor(String view) throws Exception {
        long deadline = System.currentTimeMillis() + 60000;
        while (!view.equals(call("db_state", "{}").get("view")) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
    }

    private static Map<String, Object> call(String tool, String args) throws Exception {
        String response = MCP.getServer().handleMessage("{\"jsonrpc\":\"2.0\",\"id\":" + (++requestId)
                + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + args + "}}");
        Map<String, Object> result = Data.map(Data.parse(response), "result");
        return Data.parse(Data.s(Data.maps(result, "content").get(0), "text", "{}"));
    }
}
