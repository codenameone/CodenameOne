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

package com.codename1.designimport;

import com.codename1.io.JSONParser;
import com.codename1.ui.Display;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import javax.swing.JPanel;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The prototype mode, from a design file to a compiled app somebody taps through.
class PrototypeTest {
    @BeforeAll
    static void init() {
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
    }

    private static String text(double x, double y, int size, String fill, String extra, String s) {
        return "<text x=\"" + x + "\" y=\"" + y + "\" font-size=\"" + size + "\" fill=\"" + fill + "\" " + extra + ">" + s + "</text>";
    }

    private static String button(String id, double x, double y, double w, String bg, String ink, String s) {
        return "<g id=\"" + id + "\"><rect x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"52\" rx=\"12\" fill=\"" + bg + "\"/>"
                + text(x + w / 2, y + 32, 17, ink, "text-anchor=\"middle\"", s) + "</g>";
    }

    private static String screen(String id, double x, String content) {
        return "<g id=\"" + id + "\" transform=\"translate(" + x + ",0)\"><rect width=\"390\" height=\"844\" fill=\"#ffffff\"/>"
                + content + "</g>";
    }

    /// Home, Details and Settings side by side: a card and a tab named after the others, a
    /// chevron nobody named, a button nothing says anything about, and a way out.
    static String shop(String ink) {
        String home = text(24, 96, 28, "#111827", "id=\"heading\" font-weight=\"bold\"", "Fresh bread")
                + text(24, 130, 16, "#6b7280", "id=\"intro\"", "Baked this morning, near you")
                + "<g id=\"Loaf card\"><rect x=\"24\" y=\"160\" width=\"342\" height=\"120\" rx=\"16\" fill=\"#eef2ff\"/>"
                + text(44, 206, 20, "#3730a3", "id=\"details\" font-weight=\"bold\"", "Details")
                + text(44, 236, 15, "#4b5563", "id=\"price\"", "Sourdough, 750 g") + "</g>"
                + "<g id=\"Search field\"><rect x=\"24.5\" y=\"310\" width=\"341\" height=\"48\" rx=\"10\" fill=\"#f3f4f6\" stroke=\"#d1d5db\"/>"
                + text(40, 340, 15, "#9ca3af", "", "Search") + "</g>"
                + button("Order button", 24, 390, 342, ink, "#ffffff", "Order now")
                + "<g id=\"Tab bar\"><rect x=\"0\" y=\"780\" width=\"390\" height=\"64\" fill=\"#f3f4f6\"/>"
                + "<g id=\"Tab home\"><rect x=\"40\" y=\"788\" width=\"110\" height=\"48\" fill=\"#f3f4f6\"/>"
                + text(95, 818, 14, ink, "text-anchor=\"middle\"", "Home") + "</g>"
                + "<g id=\"Tab settings\"><rect x=\"240\" y=\"788\" width=\"110\" height=\"48\" fill=\"#f3f4f6\"/>"
                + text(295, 818, 14, "#6b7280", "text-anchor=\"middle\"", "Settings") + "</g></g>";
        String details = "<path d=\"M34 62 l-10 10 l10 10\" fill=\"none\" stroke=\"#111827\" stroke-width=\"3\"/>"
                + text(195, 78, 18, "#111827", "text-anchor=\"middle\" font-weight=\"bold\"", "Sourdough")
                + "<rect id=\"photo\" x=\"24\" y=\"120\" width=\"342\" height=\"220\" rx=\"16\" fill=\"#fde68a\"/>"
                + text(24, 380, 16, "#374151", "id=\"body\"", "Stone baked, with a dark crust.")
                + button("Buy button", 24, 740, 342, "#16a34a", "#ffffff", "Buy")
                + button("Share button", 24, 660, 342, "#ffffff", "#111827", "Share this loaf");
        String settings = text(24, 96, 28, "#111827", "id=\"heading2\" font-weight=\"bold\"", "Your account")
                + text(24, 160, 18, ink, "id=\"start again\"", "Home")
                + text(24, 220, 16, "#374151", "id=\"plan\"", "One loaf a week")
                + button("Close button", 24, 740, 342, "#e5e7eb", "#111827", "Close");
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1290\" height=\"844\">" + screen("Home", 0, home)
                + screen("Details", 450, details) + screen("Settings screen", 900, settings) + "</svg>";
    }

    private static File write(File f, String s) throws Exception {
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static File project(Path tmp) throws Exception {
        File p = new File(tmp.toFile(), "app");
        write(new File(p, "src/main/css/theme.css"), "Button { color: red; }\n");
        return p;
    }

    /// Runs the mode in this process and answers its exit status and what it printed.
    private static String[] run(String... args) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(b, true, "UTF-8");
        int code = Prototype.main(new DesignImportService(), args, out);
        return new String[]{String.valueOf(code), b.toString("UTF-8")};
    }

    static String[] run(String name, File project, File design, File out, String... more) throws Exception {
        List<String> a = new ArrayList<String>(Arrays.asList("--prototype", name, "--project", project.getPath(), "--design",
                design.getPath(), "--package", "com.example.shop", "--out", out.getPath()));
        a.addAll(Arrays.asList(more));
        return run(a.toArray(new String[0]));
    }

    static Map<String, Object> manifest(File out) throws Exception {
        return new JSONParser().parseJSON(new StringReader(read(new File(out, "prototype.json"))));
    }

    /// The manifest's links as `from tap to source` lines.
    private static List<String> links(File out) throws Exception {
        List<String> l = new ArrayList<String>();
        for (Object o : (List<?>) manifest(out).get("links")) {
            Map<?, ?> m = (Map<?, ?>) o;
            l.add(m.get("from") + " " + m.get("tap") + " " + m.get("to") + " " + m.get("source"));
        }
        return l;
    }

    static String java() {
        return System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
    }

    /// Runs a process and answers its standard output, with the exit status as the last line.
    static List<String> fork(File log, List<String> cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectError(log);
        Process p = pb.start();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        InputStream in = p.getInputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            b.write(buf, 0, n);
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(b.toString("UTF-8").split("\r?\n")));
        lines.add("exit " + p.waitFor());
        return lines;
    }

    private static void sources(File dir, List<File> into) {
        File[] fs = dir.listFiles();
        for (File f : fs == null ? new File[0] : fs) {
            if (f.isDirectory()) {
                sources(f, into);
            } else if (f.getName().endsWith(".java")) {
                into.add(f);
            }
        }
    }

    /// Compiles everything the import wrote into a project, as one application.
    static File compile(File project) throws Exception {
        File classes = new File(project, "target/classes");
        Files.createDirectories(classes.toPath());
        List<File> all = new ArrayList<File>();
        sources(new File(project, "src"), all);
        for (File f : all) {
            assertTrue(GeneratedCompiles.isAscii(read(f)), f + " is not ASCII");
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "tests need a JDK, not a JRE");
        java.io.StringWriter said = new java.io.StringWriter();
        try (StandardJavaFileManager fm = javac.getStandardFileManager(null, null, null)) {
            boolean ok = javac.getTask(said, fm, null, Arrays.asList("-classpath", System.getProperty("java.class.path"), "-proc:none",
                    "-encoding", "ascii", "-d", classes.getPath()), null, fm.getJavaFileObjectsFromFiles(all)).call().booleanValue();
            assertTrue(ok, "the project does not compile\n" + said);
        }
        return classes;
    }

    /// Plays a compiled prototype ([PrototypeDriver]) and answers what showed after each step.
    static List<String> play(File project, String app, String... steps) throws Exception {
        List<String> cmd = new ArrayList<String>(Arrays.asList(java(), "-Djava.awt.headless=true", "-cp",
                new File(project, "target/classes") + File.pathSeparator + new File(project, "src/main/resources") + File.pathSeparator
                        + System.getProperty("java.class.path"),
                "com.codename1.designimport.PrototypeDriver", app, new File(project, "src/main/css").getPath()));
        cmd.addAll(Arrays.asList(steps));
        File log = new File(project, "play.log");
        List<String> said = fork(log, cmd);
        assertEquals("exit 0", said.remove(said.size() - 1), said + "\n" + read(log));
        return said;
    }

    @Test
    void aDesignBecomesTwoPrototypesSomebodyCanPlay(@TempDir Path tmp) throws Exception {
        File project = project(tmp);
        File out = new File(tmp.toFile(), "out-a");
        File design = write(new File(tmp.toFile(), "shop.svg"), shop("#2563eb"));
        // The command itself, in a process of its own, since the pictures' density is set there.
        List<String> cmd = new ArrayList<String>(Arrays.asList(java(), "-cp", System.getProperty("java.class.path"),
                "com.codename1.designimport.DesignImportCli", "--prototype", "a", "--project", project.getPath(),
                "--design", design.getPath(), "--package", "com.example.shop", "--out", out.getPath()));
        List<String> said = fork(new File(tmp.toFile(), "cli.log"), cmd);
        System.out.println(String.join("\n", said));
        assertEquals("exit 0", said.get(said.size() - 1), String.valueOf(said));
        assertTrue(said.contains("       loafCard opens Details (name)"), String.valueOf(said));

        assertEquals(Arrays.asList("Home loafCard Details name", "Home tabSettings Settings screen name",
                "Details image back name", "Details buyButton Settings screen guess",
                "Settings screen startAgain Home name", "Settings screen closeButton back name"), links(out));
        Map<String, Object> m = manifest(out);
        assertEquals("com.example.shop.PrototypeA", m.get("mainClass"));
        assertEquals("Home", m.get("start"));
        assertEquals("shop", m.get("title"));
        List<?> screens = (List<?>) m.get("screens");
        String[] shots = {"shots/01-home.png", "shots/02-details.png", "shots/03-settings-screen.png"};
        for (int i = 0; i < shots.length; i++) {
            assertEquals(shots[i], ((Map<?, ?>) screens.get(i)).get("shot"));
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new File(out, shots[i]));
            assertEquals(1170, img.getWidth());
            assertEquals(2532, img.getHeight());
            // No scroll bar down the edge of a screen whose content only just does not fit.
            assertEquals(0xffffffff, img.getRGB(1168, 1200), shots[i]);
        }
        assertEquals("com.example.shop.prototype.a.ADetailsForm", ((Map<?, ?>) screens.get(1)).get("class"));
        // The phone's density: the order button, 52 of the design's 844 points, is 156 pixels tall.
        java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new File(out, shots[0]));
        int blue = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            blue += (img.getRGB(200, y) & 0xffffff) == 0x2563eb ? 1 : 0;
        }
        assertTrue(Math.abs(blue - 156) < 25, "the button is " + blue + " pixels tall");

        // The same screens again, as another prototype of the same project.
        List<String> before = files(project);
        String[] b = run("b", project, write(new File(tmp.toFile(), "shop2.svg"), shop("#dc2626")), new File(tmp.toFile(), "out-b"));
        assertEquals("0", b[0], b[1]);
        for (String f : before) {
            assertTrue(new File(project, f).isFile(), f);
        }
        assertTrue(read(new File(project, "src/main/css/AHomeForm.css")).contains("#2563eb"));
        assertTrue(read(new File(project, "src/main/css/BHomeForm.css")).contains("#dc2626"));
        List<String> added = files(project);
        assertEquals(2 * before.size() - 1, added.size(), "one prototype wrote over the other: " + added);
        String theme = read(new File(project, "src/main/css/theme.css"));
        for (String f : new String[]{"AHomeForm", "ADetailsForm", "BHomeForm", "BSettingsScreenForm"}) {
            assertTrue(theme.contains("@import \"" + f + ".css\";"), theme);
        }

        compile(project);
        assertEquals(Arrays.asList("start AHomeForm",
                // A label inside the linked card, then the drawn arrow, which is an image.
                "tap details ADetailsForm", "tap image AHomeForm",
                // A tab, which is a button; what is typed is kept; the field is not a link.
                "type searchField AHomeForm[rye]", "tap searchField AHomeForm[rye]", "tap tabSettings ASettingsScreenForm",
                "back AHomeForm[rye]", "no back AHomeForm[rye]",
                // Scrolling past a card does not open it, and a plain label opens nothing.
                "drag details AHomeForm[rye]", "tap intro AHomeForm[rye]",
                "tap loafCard ADetailsForm", "tap buyButton ASettingsScreenForm", "tap startAgain AHomeForm[rye]",
                "back ASettingsScreenForm", "tap closeButton ADetailsForm", "back AHomeForm[rye]"),
                play(project, "com.example.shop.PrototypeA", "tap", "details", "tap", "image", "type", "searchField", "tap", "searchField",
                        "tap", "tabSettings", "back", "back", "drag", "details", "tap", "intro", "tap", "loafCard", "tap", "buyButton",
                        "tap", "startAgain", "back", "tap", "closeButton", "back"));
        // A phone on its side lays the form out again, in new containers.
        assertEquals(Arrays.asList("start BHomeForm", "tap details BDetailsForm", "back BHomeForm", "turn BHomeForm",
                "tap details BDetailsForm", "tap image BHomeForm", "tap tabSettings BSettingsScreenForm"),
                play(project, "com.example.shop.PrototypeB", "tap", "details", "back", "turn", "tap", "details", "tap", "image",
                        "tap", "tabSettings"));
    }

    private static List<String> files(File dir) throws Exception {
        try (java.util.stream.Stream<Path> s = Files.walk(dir.toPath())) {
            List<String> l = new ArrayList<String>();
            s.filter(Files::isRegularFile).forEach(p -> l.add(dir.toPath().relativize(p).toString()));
            Collections.sort(l);
            return l;
        }
    }

    @Test
    void aLinksFileDecidesBeforeNamesDo(@TempDir Path tmp) throws Exception {
        File project = project(tmp);
        File out = new File(tmp.toFile(), "out");
        File design = write(new File(tmp.toFile(), "shop.svg"), shop("#2563eb"));
        File links = write(new File(tmp.toFile(), "links.json"), "{\"start\":\"settings\",\"links\":["
                + "{\"from\":\"Home\",\"tap\":\"tabSettings\",\"to\":\"Details\"},"
                + "{\"from\":\"Home\",\"tap\":\"Order now\",\"to\":\"Settings\"},"
                + "{\"from\":\"Home\",\"tap\":\"loafCard\",\"to\":\"none\"},"
                + "{\"from\":\"Details\",\"tap\":\"image\",\"to\":\"back\"},"
                + "{\"from\":\"Home\",\"tap\":\"searchField\",\"to\":\"Details\"},"
                + "{\"from\":\"Home\",\"tap\":\"noSuchThing\",\"to\":\"Details\"},"
                + "{\"from\":\"Home\",\"tap\":\"heading\",\"to\":\"Checkout\"}]}");
        String[] r = run("a", project, design, out, "--links", links.getPath());
        assertEquals("0", r[0], r[1]);
        assertEquals(Arrays.asList("Home tabSettings Details file", "Home orderButton Settings screen file",
                "Details image back file", "Details buyButton Settings screen guess",
                "Settings screen startAgain Home name", "Settings screen closeButton back name"), links(out));
        assertEquals("Settings screen", manifest(out).get("start"));
        assertTrue(r[1].contains("keeps its own use"), r[1]);
        assertTrue(r[1].contains("noSuchThing -> Details names nothing on \"Home\"; it has "), r[1]);
        assertTrue(r[1].contains("no such screen; the screens are Home, Details, Settings screen"), r[1]);

        // Run again: the developer's class stays, the app class and the pictures are new.
        File mine = new File(project, "src/main/java/com/example/shop/prototype/a/AHomeForm.java");
        write(mine, read(mine) + "// mine\n");
        File kept = write(new File(out, "shots/99-notes.png"), "not ours");
        write(design, shop("#2563eb").replace("id=\"Details\"", "id=\"Loaf\""));
        r = run("a", project, design, out);
        assertEquals("0", r[0], r[1]);
        assertTrue(read(mine).endsWith("// mine\n"));
        assertEquals("[01-home.png, 02-loaf.png, 03-settings-screen.png, 99-notes.png]",
                String.valueOf(new TreeSet<String>(Arrays.asList(kept.getParentFile().list()))));
        assertTrue(links(out).contains("Home tabSettings Settings screen name"), String.valueOf(links(out)));
        // Nothing on Home is called Loaf any more, so nothing leads there.
        assertTrue(r[1].contains("no tap leads to: Loaf; link it in the design or in a links file"), r[1]);
    }

    private static String node(String id, String type, String name, double x, double y, double w, double h, String more) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"name\":\"" + name + "\",\"absoluteBoundingBox\":{\"x\":" + x
                + ",\"y\":" + y + ",\"width\":" + w + ",\"height\":" + h + "}" + more + "}";
    }

    private static String fill(String rgb) {
        return ",\"fills\":[{\"type\":\"SOLID\",\"color\":{" + rgb + ",\"a\":1}}]";
    }

    private static String words(String id, String s, double x, double y, double w, String more) {
        return node(id, "TEXT", s, x, y, w, 20, ",\"characters\":\"" + s + "\",\"style\":{\"fontSize\":16,\"fontFamily\":\"Inter\"}"
                + fill("\"r\":0,\"g\":0,\"b\":0") + more);
    }

    private static String goes(String action) {
        return ",\"interactions\":[{\"trigger\":{\"type\":\"ON_HOVER\"},\"actions\":[{\"type\":\"NODE\",\"destinationId\":\"9:9\"}]},"
                + "{\"trigger\":{\"type\":\"ON_CLICK\"},\"actions\":[" + action + "]}]";
    }

    private static String frame(String id, String name, double x, String more, String... children) {
        return node(id, "FRAME", name, x, 0, 390, 844, fill("\"r\":1,\"g\":1,\"b\":1") + more + ",\"children\":["
                + String.join(",", children) + "]");
    }

    /// Names that would end a string, a comment or a line of the generated source, and one
    /// that is a placeholder of the app class's template.
    private static final String HOSTILE = "Pay \\\"now\\\"\\r\\n*/ \\\\u000a @opens@";

    @Test
    void figmaInteractionsLinkTheScreens(@TempDir Path tmp) throws Exception {
        String blue = fill("\"r\":0.1,\"g\":0.3,\"b\":0.9");
        String login = frame("1:1", "Login", 0, "",
                node("1:2", "FRAME", "Primary", 24, 600, 342, 52, blue + goes("{\"type\":\"NODE\",\"destinationId\":\"2:1\","
                        + "\"navigation\":\"NAVIGATE\"}") + ",\"children\":[" + words("1:3", "Sign in", 160, 616, 70, "") + "]"),
                // The older property, on a text.
                words("1:4", "Forgot it?", 24, 700, 120, ",\"transitionNodeID\":\"3:1\""),
                // A hotspot: a rectangle that paints nothing, drawn over the title.
                words("1:5", "Terms of use", 24, 100, 140, ""),
                // A field that opens a screen in the design is still a field in the form.
                node("1:7", "FRAME", "Input email", 24, 300, 342, 48, fill("\"r\":0.95,\"g\":0.95,\"b\":0.95")
                        + goes("{\"type\":\"NODE\",\"destinationId\":\"3:1\"}") + ",\"children\":["
                        + words("1:8", "Email", 40, 314, 60, "") + "]"),
                node("1:6", "RECTANGLE", "hotspot", 20, 95, 150, 30, ",\"fills\":[]" + goes("{\"type\":\"NODE\","
                        + "\"destinationId\":\"3:2\",\"navigation\":\"OVERLAY\"}")));
        String inbox = frame("2:1", HOSTILE, 450, "",
                words("2:2", "Later", 24, 100, 60, goes("{\"type\":\"BACK\"}")),
                words("2:3", HOSTILE, 24, 200, 200, goes("{\"type\":\"NODE\",\"destinationId\":\"2:4\",\"navigation\":\"SCROLL_TO\"}")),
                words("2:4", "Elsewhere", 24, 300, 100, goes("{\"type\":\"NODE\",\"destinationId\":\"7:7\"}")),
                // A toggle that swaps its own variant, which the older property repeats.
                words("2:6", "Swap", 24, 340, 100, goes("{\"type\":\"NODE\",\"destinationId\":\"8:8\",\"navigation\":\"CHANGE_TO\"}")
                        + ",\"transitionNodeID\":\"8:8\""),
                node("2:5", "RECTANGLE", "Banner", 24, 400, 342, 200, blue));
        // The whole frame goes on after a delay: its main button takes the link.
        String reset = frame("3:1", "Reset", 900, ",\"interactions\":[{\"trigger\":{\"type\":\"AFTER_TIMEOUT\"},\"actions\":"
                        + "[{\"type\":\"NODE\",\"destinationId\":\"1:1\",\"navigation\":\"NAVIGATE\"}]}]",
                words("3:2", "Check your mail", 24, 100, 180, ""),
                node("3:3", "FRAME", "Primary", 24, 600, 342, 52, blue + ",\"children\":[" + words("3:4", "Done", 160, 616, 70, "") + "]"));
        String json = "{\"name\":\"Mail\",\"document\":{\"id\":\"0:0\",\"type\":\"DOCUMENT\",\"name\":\"d\",\"children\":[{\"id\":\"0:1\","
                + "\"type\":\"CANVAS\",\"name\":\"Page 1\",\"flowStartingPoints\":[{\"nodeId\":\"1:1\",\"name\":\"Flow 1\"}],\"children\":["
                // Out of order in the file: the canvas's left to right is the order that counts.
                + reset + "," + login + "," + inbox + "]}]}}";
        File project = project(tmp);
        File out = new File(tmp.toFile(), "out");
        String[] r = run("mail", project, write(new File(tmp.toFile(), "mail.fig"), json), out);
        assertEquals("0", r[0], r[1]);
        List<String> l = links(out);
        assertEquals("Login", manifest(out).get("start"));
        assertEquals("Mail", manifest(out).get("title"));
        String second = String.valueOf(((Map<?, ?>) ((List<?>) manifest(out).get("screens")).get(1)).get("name"));
        assertTrue(second.startsWith("Pay \"now\""), second);
        assertTrue(l.contains("Login primary " + second + " design"), l + "\n" + r[1]);
        assertTrue(l.contains("Login forgotIt Reset design"), l + "\n" + r[1]);
        assertTrue(l.contains("Login termsOfUse Reset design"), l + "\n" + r[1]);
        assertTrue(l.contains(second + " later back design"), l + "\n" + r[1]);
        assertTrue(l.contains("Reset primary Login design"), l + "\n" + r[1]);
        // Only a way back, so the largest thing on it goes to the next screen.
        assertTrue(l.contains(second + " banner Reset guess"), l + "\n" + r[1]);
        assertEquals(6, l.size(), String.valueOf(l));
        assertTrue(r[1].contains("opens something that is not one of the screens"), r[1]);
        assertTrue(r[1].contains("\"Elsewhere\" on"), r[1]);
        assertFalse(r[1].contains("\"Swap\" on"), r[1]);
        compile(project);
        assertEquals("tap termsOfUse MailResetForm", play(project, "com.example.shop.PrototypeMail", "tap", "termsOfUse").get(1));
    }

    @Test
    void theLastOfSeveralDeadEndsGoesToTheFirst(@TempDir Path tmp) throws Exception {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"840\" height=\"844\">"
                + screen("One", 0, text(24, 96, 28, "#111827", "id=\"hello\"", "Hello")
                        + button("Small button", 24, 300, 120, "#dc2626", "#ffffff", "Help")
                        + button("Outline button", 24, 400, 342, "#ffffff", "#111827", "Not now")
                        + button("Large button", 24, 500, 300, "#2563eb", "#ffffff", "Go on"))
                + screen("Two", 450, text(24, 96, 28, "#111827", "id=\"bye\"", "Good bye")) + "</svg>";
        File out = new File(tmp.toFile(), "out");
        String[] r = run("ends", project(tmp), write(new File(tmp.toFile(), "ends.svg"), svg), out);
        assertEquals("0", r[0], r[1]);
        assertEquals(Arrays.asList("One largeButton Two guess", "Two bye One guess"), links(out), r[1]);
        assertFalse(r[1].contains("no tap leads to"), r[1]);
    }

    @Test
    void aPhoneAndATabletFrameAreOneScreen(@TempDir Path tmp) throws Exception {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"2700\" height=\"2100\">"
                + screen("Home / Phone", 0, text(24, 96, 28, "#111827", "id=\"hello\"", "Hello")
                        + button("Visit button", 24, 500, 342, "#2563eb", "#ffffff", "Visit"))
                + screen("Garden / Phone", 450, text(24, 96, 28, "#111827", "id=\"roses\"", "Roses")
                        + text(24, 200, 18, "#2563eb", "id=\"leave\"", "Home"))
                + tablet("Home / Tablet", 0, text(40, 96, 28, "#111827", "id=\"hello\"", "Hello")
                        + text(40, 200, 18, "#2563eb", "id=\"more\"", "Garden")
                        + button("Visit button", 40, 900, 754, "#2563eb", "#ffffff", "Visit"))
                + tablet("Garden / Tablet", 900, text(40, 96, 28, "#111827", "id=\"roses\"", "Roses")
                        + text(40, 200, 18, "#2563eb", "id=\"leave\"", "Home")) + "</svg>";
        File project = project(tmp);
        File out = new File(tmp.toFile(), "out");
        String[] r = run("two", project, write(new File(tmp.toFile(), "two.svg"), svg), out);
        assertEquals("0", r[0], r[1]);
        assertEquals(Arrays.asList("Home moreTablet Garden name", "Garden leave Home name"), links(out), r[1]);
        compile(project);
        assertEquals(Arrays.asList("start TwoHomeForm", "tap visitButton TwoHomeForm", "turn TwoHomeForm",
                "tap moreTablet TwoGardenForm", "tap leave TwoHomeForm"),
                play(project, "com.example.shop.PrototypeTwo", "tap", "visitButton", "turn", "tap", "moreTablet", "tap", "leave"));
    }

    /// The phone's frame and the tablet's both go on to Home by themselves. That is the main
    /// button's link once, and not also the next button's; and a main button with a link of its
    /// own keeps it.
    @Test
    void aLinkOfTheWholeFrameIsOneLink(@TempDir Path tmp) throws Exception {
        String[] whole = wholeFrame(new File(tmp.toFile(), "plain"), "", "Sign in");
        assertEquals("[Welcome getStartedButton Home design, Welcome signInButton Sign in name]", whole[0]);
        assertFalse(whole[1].contains("left out"), whole[1]);
        String[] own = wholeFrame(new File(tmp.toFile(), "own"), goes("{\"type\":\"NODE\",\"destinationId\":\"4:1\"}"), "Sign in");
        assertEquals("[Welcome getStartedButton Sign in design, Welcome signInButton Sign in name]", own[0]);
        assertTrue(own[1].contains("\"Welcome\" also goes to \"Home\" as a whole. That was left out"), own[1]);
        // A main button that only goes back: the design still says where the screen goes on to.
        String[] back = wholeFrame(new File(tmp.toFile(), "back"), goes("{\"type\":\"BACK\"}"), "Learn more");
        assertEquals("[Welcome getStartedButton back design, Welcome learnMoreButton Home design]", back[0]);
        assertFalse(back[1].contains("left out"), back[1]);
    }

    /// Not even one that was generated and then converted: Java would be written over it.
    @Test
    void aPrototypeWrittenInKotlinIsNotDefinedTwice(@TempDir Path tmp) throws Exception {
        File project = project(tmp);
        write(new File(project, "src/main/kotlin/com/example/shop/PrototypeOrbit.kt"), "// " + PrototypeEmitter.MARK + "\nclass PrototypeOrbit");
        File out = new File(tmp.toFile(), "out");
        String[] r = run("orbit", project, new File(tmp.toFile(), "none.fig"), out);
        assertEquals("1", r[0], r[1]);
        assertTrue(r[1].contains("PrototypeOrbit.kt was not made by this tool"), r[1]);
    }

    /// Welcome's links and what the import said, when `more` is on its main button and the other
    /// says `other`. The screens after it are Sign in and then Home.
    private static String[] wholeFrame(File dir, String more, String other) throws Exception {
        assertTrue(dir.mkdir());
        String blue = fill("\"r\":0.1,\"g\":0.3,\"b\":0.9");
        String goesOn = ",\"interactions\":[{\"trigger\":{\"type\":\"AFTER_TIMEOUT\"},\"actions\":[{\"type\":\"NODE\","
                + "\"destinationId\":\"3:1\",\"navigation\":\"NAVIGATE\"}]}]";
        List<String> frames = new ArrayList<String>();
        for (int i = 1; i < 3; i++) {
            double x = i == 1 ? 0 : 1500;
            double w = i == 1 ? 390 : 834;
            frames.add(node(i + ":1", "FRAME", i == 1 ? "Welcome / Phone" : "Welcome / Tablet", x, 0, w, i == 1 ? 844 : 1112,
                    fill("\"r\":1,\"g\":1,\"b\":1") + goesOn + ",\"children\":[" + words(i + ":2", "Hello", x + 24, 100, 60, "") + ","
                    + node(i + ":3", "FRAME", "Get started button", x + 24, 500, w - 48, 60, blue + more + ",\"children\":["
                            + words(i + ":4", "Get started", x + 150, 520, 90, "") + "]") + ","
                    + node(i + ":5", "FRAME", other + " button", x + 24, 600, w - 48, 48, blue + ",\"children\":["
                            + words(i + ":6", other, x + 160, 614, 60, "") + "]") + "]"));
        }
        frames.add(frame("3:1", "Home", 900, "", words("3:2", "Your week", 24, 100, 100, "")));
        frames.add(frame("4:1", "Sign in", 450, "", words("4:2", "Your address", 24, 100, 100, "")));
        String json = "{\"name\":\"Whole\",\"document\":{\"id\":\"0:0\",\"type\":\"DOCUMENT\",\"name\":\"d\",\"children\":[{\"id\":\"0:1\","
                + "\"type\":\"CANVAS\",\"name\":\"Page 1\",\"children\":[" + String.join(",", frames) + "]}]}}";
        File out = new File(dir, "out");
        String[] r = run("whole", project(dir.toPath()), write(new File(dir, "whole.fig"), json), out);
        assertEquals("0", r[0], r[1]);
        List<String> l = links(out);
        l.removeIf(line -> !line.startsWith("Welcome "));
        return new String[]{l.toString(), r[1]};
    }

    /// The title in the middle of a bar names the screen it is on. It does not lead to another
    /// screen of that name, whether it is the bar's own or in the group its middle became.
    @Test
    void aBarsTitleLeadsNowhere(@TempDir Path tmp) throws Exception {
        for (int icons = 0; icons < 3; icons++) {
            StringBuilder bar = new StringBuilder(words("1:3", "Back", 16, 58, 40, ""));
            bar.append(',').append(words("1:4", "Home", 170, 58, 50, ""));
            // Then an icon at the end, one beside the title too, or another place to go to.
            if (icons > 0) {
                bar.append(',').append(icons == 1 ? node("1:5", "FRAME", "Star", 270, 58, 20, 20, fill("\"r\":1,\"g\":0,\"b\":0"))
                        : words("1:5", "Pricing", 250, 58, 50, ""));
            }
            bar.append(',').append(node("1:6", "FRAME", "More", 354, 58, 20, 20, fill("\"r\":0,\"g\":0,\"b\":0")));
            String filter = frame("1:1", "Home filter", 0, "", node("1:2", "FRAME", "Header", 0, 44, 390, 48,
                    fill("\"r\":0.9,\"g\":0.9,\"b\":0.95") + ",\"layoutMode\":\"HORIZONTAL\",\"primaryAxisAlignItems\":\"SPACE_BETWEEN\","
                            + "\"paddingLeft\":16,\"paddingRight\":16,\"layoutSizingHorizontal\":\"FIXED\",\"children\":[" + bar + "]"),
                    words("1:9", "Show everything", 24, 200, 150, ""));
            String home = frame("2:1", "Home", 450, "", words("2:2", "Your week", 24, 100, 100, ""));
            String json = "{\"name\":\"Bar\",\"document\":{\"id\":\"0:0\",\"type\":\"DOCUMENT\",\"name\":\"d\",\"children\":[{\"id\":\"0:1\","
                    + "\"type\":\"CANVAS\",\"name\":\"Page 1\",\"children\":[" + filter + "," + home + "]}]}}";
            File dir = new File(tmp.toFile(), "bar" + icons);
            assertTrue(dir.mkdir());
            File out = new File(dir, "out");
            String[] r = run("bar", project(dir.toPath()), write(new File(dir, "bar.fig"), json), out);
            assertEquals("0", r[0], r[1]);
            List<String> named = links(out);
            named.removeIf(line -> !line.startsWith("Home filter ") || !line.endsWith(" Home name"));
            assertEquals(icons == 2 ? "[Home filter home Home name]" : "[]", named.toString(), r[1]);
        }
    }

    private static String tablet(String id, double x, String content) {
        return "<g id=\"" + id + "\" transform=\"translate(" + x + ",950)\"><rect width=\"834\" height=\"1112\" fill=\"#ffffff\"/>"
                + content + "</g>";
    }

    @Test
    void theDrawnBackArrowIsKnownFromOtherIcons() throws Exception {
        String[] left = {"M15 18 l-6 -6 l6 -6", "M19 12 H5 M12 19 l-7 -7 l7 -7"};
        String[] other = {"M9 18 l6 -6 l-6 -6", "M3 6 H21 M3 12 H21 M3 18 H21", "M12 3 a9 9 0 1 0 0.01 0 Z", "M18 6 L6 18 M6 6 L18 18",
            "M11 4 a7 7 0 1 0 0.01 0 Z M21 21 l-5 -5", "M3 10 L12 3 L21 10 V21 H3 Z", "M12 5 V19 M5 12 H19", "M18 15 l-6 -6 l-6 6"};
        for (String d : left) {
            assertTrue(PrototypeLinks.pointsLeft(icon(d)), d);
        }
        for (String d : other) {
            assertFalse(PrototypeLinks.pointsLeft(icon(d)), d);
        }
    }

    private static com.codename1.ui.Image icon(String path) throws Exception {
        com.codename1.art.Raster r = com.codename1.art.ArtRenderer.render(com.codename1.art.ArtFormats.read((
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\"><path fill=\"none\" stroke=\"#000000\" "
                        + "stroke-width=\"2\" d=\"" + path + "\"/></svg>").getBytes(StandardCharsets.UTF_8)), 3);
        return com.codename1.ui.Image.createImage(r.getPixels(), r.getWidth(), r.getHeight());
    }

    @Test
    void aFolderOfPagesIsReadInOrder(@TempDir Path tmp) throws Exception {
        for (String f : new String[]{"plans.html", "index.html", "order-details.htm", "notes.txt"}) {
            write(new File(tmp.toFile(), f), "x");
        }
        List<File> pages = HtmlPrototypeReader.pages(tmp.toFile());
        List<String> names = new ArrayList<String>();
        for (File f : pages) {
            names.add(HtmlPrototypeReader.screenName(f, pages));
        }
        assertEquals(Arrays.asList("Home", "Order details", "Plans"), names);
        List<List<Map<String, Object>>> dumps = new ArrayList<List<Map<String, Object>>>();
        for (String to : new String[]{"./ORDER-details.htm", "../index.html", "back"}) {
            dumps.add(Collections.singletonList(HtmlPrototypeReader.parseJson("{\"w\":390,\"h\":844,\"bg\":4294967295,\"root\":{\"ch\":["
                    + "{\"t\":\"a\",\"href\":\"" + to + "\",\"x\":10,\"y\":10,\"w\":100,\"h\":40,\"s\":{\"bg\":4278190335}}]}}")));
        }
        com.codename1.art.ArtNode page = HtmlPrototypeReader.buildPages(pages, dumps, null).getRoot().getChildren().get(0);
        List<String> targets = new ArrayList<String>();
        for (com.codename1.art.ArtNode board : ((com.codename1.art.GroupNode) page).getChildren()) {
            List<com.codename1.art.ArtNode> in = ((com.codename1.art.GroupNode) board).getChildren();
            targets.add(board.getId() + " " + in.get(in.size() - 1).getAttribute("linkTarget"));
        }
        assertEquals(Arrays.asList("page:index.html page:order-details.htm", "page:order-details.htm null", "page:plans.html back"), targets);
    }

    /// However an anchor spells the way to a page of its own folder, and no page of another.
    @Test
    void aLinkMayNameItsOwnFolder(@TempDir Path tmp) throws Exception {
        File week = new File(tmp.toFile(), "week");
        List<File> pages = new ArrayList<File>();
        for (String f : new String[]{"index.html", "task one.html", "a+b.html"}) {
            write(new File(week, f), "x");
            pages.add(new File(week, f));
        }
        String[] here = {"task%20one.html", "./task%20one.html", "../week/task%20one.html", "/task%20one.html", "/week/Task%20One.html"};
        String[] elsewhere = {"../task%20one.html", "../month/task%20one.html", "/month/task%20one.html", "old/task%20one.html",
            "../../task%20one.html", "/../task%20one.html", "https://example.com/task%20one.html", "/", ""};
        List<String> all = new ArrayList<String>(Arrays.asList(here));
        all.addAll(Arrays.asList(elsewhere));
        all.add("a+b.html");
        for (String to : all) {
            List<List<Map<String, Object>>> dumps = new ArrayList<List<Map<String, Object>>>();
            for (int i = 0; i < 3; i++) {
                dumps.add(Collections.singletonList(HtmlPrototypeReader.parseJson("{\"w\":390,\"h\":844,\"bg\":4294967295,\"root\":{\"ch\":["
                        + "{\"t\":\"a\",\"href\":\"" + to + "\",\"x\":10,\"y\":10,\"w\":100,\"h\":40,\"s\":{\"bg\":4278190335}}]}}")));
            }
            com.codename1.art.ArtNode page = HtmlPrototypeReader.buildPages(pages, dumps, null).getRoot().getChildren().get(0);
            List<com.codename1.art.ArtNode> in = ((com.codename1.art.GroupNode) ((com.codename1.art.GroupNode) page).getChildren().get(0)).getChildren();
            assertEquals(Arrays.asList(here).contains(to) ? "page:task one.html" : to.startsWith("a+") ? "page:a+b.html" : null, in.get(in.size() - 1).getAttribute("linkTarget"), to);
        }
    }

    @Test
    void htmlPagesAreScreensAndTheirAnchorsLinks(@TempDir Path tmp) throws Exception {
        Assumptions.assumeTrue(HtmlPrototypeReader.findChrome() != null, "no Chrome installed");
        File site = new File(tmp.toFile(), "site");
        String head = "<!doctype html><html><head><meta name=viewport content='width=device-width'><style>body{margin:0;font:16px "
                + "sans-serif}main{padding:24px}.b{display:block;background:#2563eb;color:#fff;padding:16px;text-align:center;"
                + "border-radius:12px;margin-top:24px}</style></head><body><main>";
        write(new File(site, "index.html"), head + "<h1>Welcome</h1><p id=ask>Have an account? <a href='sign-in.html#top'>Sign in</a></p>"
                + "<a class=b href='./plans.html'>See what it costs</a></main></body></html>");
        write(new File(site, "plans.html"), head + "<h1>Plans</h1><button onclick=\"history.back()\">Not today</button>"
                + "<button onclick=\"location.href='sign-in.html'\">Take this one</button></main></body></html>");
        write(new File(site, "sign-in.html"), head + "<h1>Your account</h1><input placeholder='Email'>"
                + "<p><a href='https://example.com/x.html'>Terms</a></p></main></body></html>");
        File project = project(tmp);
        File out = new File(tmp.toFile(), "out");
        String[] r = run("web", project, site, out);
        assertEquals("0", r[0], r[1]);
        List<?> screens = (List<?>) manifest(out).get("screens");
        assertEquals(3, screens.size(), r[1]);
        assertEquals("shots/01-home.png", ((Map<?, ?>) screens.get(0)).get("shot"));
        assertEquals("com.example.shop.prototype.web.WebSignInForm", ((Map<?, ?>) screens.get(2)).get("class"));
        List<String> l = links(out);
        System.out.println(r[1]);
        assertTrue(l.stream().anyMatch(s -> s.startsWith("Home ") && s.endsWith(" Plans design")), String.valueOf(l));
        assertTrue(l.stream().anyMatch(s -> s.startsWith("Home ") && s.endsWith(" Sign in design")), String.valueOf(l));
        assertTrue(l.stream().anyMatch(s -> s.startsWith("Plans ") && s.endsWith(" back design")), String.valueOf(l));
        assertTrue(l.stream().anyMatch(s -> s.startsWith("Plans ") && s.endsWith(" Sign in design")), String.valueOf(l));
        assertTrue(l.stream().noneMatch(s -> s.startsWith("Sign in ") && s.endsWith(" design")), String.valueOf(l));
        compile(project);
    }

    @Test
    void badArgumentsAndFailuresHaveTheirOwnStatus(@TempDir Path tmp) throws Exception {
        File project = project(tmp);
        File design = write(new File(tmp.toFile(), "shop.svg"), shop("#2563eb"));
        File out = new File(tmp.toFile(), "out");
        assertEquals("2", run("--prototype", "a")[0]);
        assertEquals("2", run("Big", project, design, out)[0]);
        assertEquals("2", run("new", project, design, out)[0]);
        assertEquals("2", run("a", project, design, out, "--link", "x")[0]);
        String[] missing = run("a", project, design, out, "--links", "/no/such/file");
        assertEquals("2", missing[0]);
        // Said where the build tools show it, not on the error stream they keep quiet about.
        assertTrue(missing[1].contains("no links file at"), missing[1]);
        assertEquals("2", run("a", new File(project, "none"), design, out)[0]);
        assertEquals("1", run("a", project, new File(project, "none.svg"), out)[0]);
        String[] r = run("a", project, design, out, "--links", write(new File(tmp.toFile(), "l.json"), "[1").getPath());
        assertEquals("1", r[0]);
        assertTrue(r[1].contains("is not a links file"), r[1]);
        assertFalse(out.exists(), "a refused run wrote something");
        // A class somebody wrote is not replaced.
        File own = write(new File(project, "src/main/java/com/example/shop/PrototypeA.java"), "class PrototypeA {}");
        r = run("a", project, design, out);
        assertEquals("1", r[0]);
        assertEquals("class PrototypeA {}", read(own));
    }

    @Test
    void aNameAnotherPrototypeMadeIsNotTaken(@TempDir Path tmp) throws Exception {
        File project = project(tmp);
        String two = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"840\" height=\"844\">"
                + screen("NAME", 0, text(24, 96, 28, "#111827", "id=\"hello\"", "Hello"))
                + screen("Two", 450, text(24, 96, 28, "#111827", "id=\"bye\"", "Good bye")) + "</svg>";
        File design = new File(tmp.toFile(), "d.svg");
        assertEquals("0", run("a", project, write(design, two.replace("NAME", "B Home")), new File(tmp.toFile(), "1"))[0]);
        for (int again = 0; again < 2; again++) {
            File out = new File(tmp.toFile(), "2");
            assertEquals("0", run("ab", project, write(design, two.replace("NAME", "Home")), out)[0]);
            assertEquals("com.example.shop.prototype.ab.AbHome2Form",
                    ((Map<?, ?>) ((List<?>) manifest(out).get("screens")).get(0)).get("class"));
        }
        compile(project);
    }

    @Test
    void namesAreComparedWithoutTheirDress() {
        assertEquals("details", PrototypeLinks.norm(" Details - Screen"));
        assertEquals("orderdetails", PrototypeLinks.norm("order_details page"));
        assertEquals("page", PrototypeLinks.norm("Page"));
        assertEquals("Login", Prototype.screenName("Login / Phone"));
        assertEquals("Login", Prototype.screenName("Mobile - Login"));
        assertEquals("Login", Prototype.screenName("Login (tablet)"));
        assertEquals("Phone number", Prototype.screenName("Phone number"));
        assertEquals("Phone", Prototype.screenName("Phone"));
        assertEquals("shots/04-screen.png", Prototype.shotName(3, 9, "\u65e5\u672c"));
        assertEquals(Arrays.asList("ic", "arrow", "left"), PrototypeLinks.words("ic_arrowLeft"));
        assertFalse(PrototypeLinks.pointsLeft(null));
        assertNull(new DesignImportService().getSession());
    }
}
