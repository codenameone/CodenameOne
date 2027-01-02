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
package com.codename1.codevisualizer;

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.io.Preferences;
import com.codename1.tools.uimodel.UiModelCLI;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Desktop;
import com.codename1.ui.Display;
import com.codename1.ui.TextArea;
import com.codename1.ui.Window;
import com.codename1.ui.events.PointerEvent;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Screens view on a comparison the real command line wrote from two captures.
class ScreensViewTest {
    private static final int W = 390;
    private static final int H = 844;
    private static Path root;
    private static Path out;
    private static CodeVisualizer app;

    @BeforeAll
    static void start() throws Exception {
        root = Files.createTempDirectory("cvscreens").toRealPath();
        out = root.resolve("target/cn1-ui-diff");
        Path css = root.resolve("src/main/css/theme.css");
        Path java = root.resolve("src/main/java/com/example/CartForm.java");
        Files.createDirectories(css.getParent());
        Files.createDirectories(java.getParent());
        VisualizerToolsTest.write(root.resolve("pom.xml"), "<project/>");
        VisualizerToolsTest.write(root.resolve(".gitignore"), "target/\nui-review.jsonl\n");
        VisualizerToolsTest.write(root.resolve("codenameone_settings.properties"),
                "codename1.packageName=com.example\ncodename1.mainName=Shop\n");
        VisualizerToolsTest.write(css, "Label {\n    margin: 0;\n}\n\nPayButton {\n"
                + "    background-color: #18794e;\n}\n");
        VisualizerToolsTest.write(java, "package com.example;\n\npublic class CartForm extends Form {\n"
                + "    CartForm() {\n        add(new Label(\"Total 12.00\"));\n    }\n}\n");
        VisualizerToolsTest.git(root, "init", "-q");
        VisualizerToolsTest.git(root, "add", ".");
        VisualizerToolsTest.git(root, "-c", "user.email=t@t", "-c", "user.name=t", "commit", "-q", "-m", "one");
        VisualizerToolsTest.write(css, "Label {\n    margin: 0;\n}\n\nPayButton {\n"
                + "    background-color: #aa2211;\n}\n");
        VisualizerToolsTest.write(java, "package com.example;\n\npublic class CartForm extends Form {\n"
                + "    CartForm() {\n        add(new Label(\"Total: $12.00\"));\n    }\n}\n");
        captures(out.resolve("base/one"), "Total 12.00", "18794e", false);
        captures(out.resolve("current"), "Total: $12.00", "aa2211", true);
        compareWith(out.resolve("current"));

        CodeVisualizer.setService(new LocalModelService(root.toString(), "HEAD"));
        System.setProperty("codename1.arg.desktop.themeMode", "native");
        com.codename1.impl.javase.JavaSEPort.setNativeTheme("/NativeTheme.res");
        if (!Display.isInitialized()) {
            // As large as `shot` makes the form: a menu finds its place by the size of the display.
            JPanel display = new JPanel();
            display.setSize(1600, 1000);
            Display.init(display);
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            Preferences.set("cv.tourShown", true);
            Approvals.setHiding(false);
            app = new CodeVisualizer();
            app.init(null);
            app.start();
        });
        until("the application starts", () -> app.current() != null);
    }

    private static void compareWith(Path after) throws Exception {
        compare(out.resolve("base/one"), after);
    }

    private static void compare(Path before, Path after) throws Exception {
        Process p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                System.getProperty("java.class.path"), UiModelCLI.class.getName(), "compare", "--root",
                root.toString(), "--before", before.toString(), "--after", after.toString(), "--out",
                out.toString()).inheritIO().start();
        assertEquals(0, p.waitFor());
    }

    @AfterAll
    static void deleteFixture() throws IOException {
        Approvals.setHiding(false);
        try (java.util.stream.Stream<Path> all = Files.walk(root)) {
            all.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    @BeforeEach
    void noVerdicts() throws Exception {
        Files.deleteIfExists(root.resolve("ui-review.jsonl"));
        Approvals.setHiding(false);
        // The tools stay on from screen to screen, and would from a test that failed to the next.
        Component shown = app.getCurrentCenter();
        if (shown != null && VisualizerToolsTest.findNamed(shown, "Screen comparison") != null) {
            LayoutTools tools = tools();
            tools.getGuides().clear();
            tools.setRulers(false);
            tools.setMeasuring(false);
        }
    }

    /// Two sizes of a cart, the dark one a little less changed, and a screen without changes.
    private static void captures(Path dir, String total, String pay, boolean taller) throws IOException {
        for (String variant : new String[]{"phone-light", "phone-dark"}) {
            Path v = Files.createDirectories(dir.resolve(variant));
            int payHeight = taller && variant.endsWith("light") ? 120 : 90;
            VisualizerToolsTest.write(v.resolve("CartForm.tsv"), "# cn1-form-model v1\nDISPLAY\t" + W + "\t" + H + "\n"
                    + line(0, "com.example.CartForm", "Form", 0, H, "", "ffffff")
                    + line(1, "com.codename1.ui.Label", "Label", 60, 40, total, "ffffff")
                    + line(1, "com.codename1.ui.Button", "PayButton", 300, payHeight, "Pay now", pay));
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(variant.endsWith("dark") ? new Color(0x1c1c1e) : Color.WHITE);
            g.fillRect(0, 0, W, H);
            g.setColor(variant.endsWith("dark") ? Color.WHITE : Color.BLACK);
            g.drawString(total, 20, 84);
            g.setColor(new Color(Integer.parseInt(pay, 16)));
            g.fillRect(10, 304, W - 20, payHeight - 8);
            g.dispose();
            ImageIO.write(img, "png", v.resolve("CartForm.png").toFile());
            VisualizerToolsTest.write(v.resolve("AboutForm.tsv"), "# cn1-form-model v1\nDISPLAY\t" + W + "\t" + H
                    + "\n" + line(0, "com.example.AboutForm", "Form", 0, H, "", "ffffff"));
            ImageIO.write(new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB), "png",
                    v.resolve("AboutForm.png").toFile());
        }
        VisualizerToolsTest.write(dir.resolve("screens.tsv"), "AboutForm\tform\tcom.example.AboutForm\tok\n"
                + "CartForm\tform\tcom.example.CartForm\tok\nLoginForm\tform\tcom.example.LoginForm\t"
                + "needs a constructor argument\n");
    }

    private static String line(int depth, String cls, String uiid, int y, int h, String text, String bg) {
        return "C\t" + depth + "\t" + cls.substring(cls.lastIndexOf('.') + 1) + "\t" + uiid + "\t0\t" + y + "\t" + W
                + "\t" + h + "\t0\t0\t1\t1\t" + bg + "\t255\tnone\t0\tBoxLayout\t-\t" + text + "\nS\t" + cls
                + "\t000000\tMainRegular:18\t2,2,2,2\t0,0,0,0\tleft\t255\t-\t-\t-\n";
    }

    // ------------------------------------------------------------------ helpers

    private static <T> T onEdt(final Callable<T> c) {
        final Object[] result = new Object[1];
        final Throwable[] failure = new Throwable[1];
        Runnable run = () -> {
            try {
                result[0] = c.call();
            } catch (Exception | AssertionError e) {
                failure[0] = e;
            }
        };
        if (Display.getInstance().isEdt()) {
            run.run();
        } else {
            Display.getInstance().callSeriallyAndWait(run);
        }
        if (failure[0] != null) {
            throw new AssertionError(failure[0]);
        }
        @SuppressWarnings("unchecked")
        T t = (T) result[0];
        return t;
    }

    private static void until(String what, Callable<Boolean> done) throws Exception {
        long deadline = System.currentTimeMillis() + 60000;
        while (!onEdt(done).booleanValue()) {
            assertTrue(System.currentTimeMillis() < deadline, "never happened: " + what);
            Thread.sleep(50);
        }
    }

    private static Component center() {
        return onEdt(() -> app.getCurrentCenter());
    }

    private static Component named(String name) {
        return onEdt(() -> VisualizerToolsTest.findNamed(app.getCurrentCenter(), name));
    }

    private static ScreenCompare compare() {
        return (ScreenCompare) named("Screen comparison");
    }

    private static void show(String target) throws Exception {
        Map<String, Object> state = VisualizerToolsTest.call("visualizer_show",
                "{\"view\":\"screens\",\"target\":\"" + target + "\"}");
        assertNull(state.get("warning"), String.valueOf(state));
        assertEquals("screens", state.get("view"), String.valueOf(state));
    }

    private static Map<String, Object> ask(String request) throws Exception {
        return VisualizerToolsTest.call("visualizer_model", "{\"request\":" + quote(request) + "}");
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String text(Component c) {
        StringBuilder sb = new StringBuilder();
        onEdt(() -> {
            collect(c, sb);
            return null;
        });
        return sb.toString();
    }

    private static void collect(Component c, StringBuilder sb) {
        if (c instanceof com.codename1.ui.Label) {
            sb.append(((com.codename1.ui.Label) c).getText()).append('\n');
        } else if (c instanceof com.codename1.ui.TextArea) {
            sb.append(((com.codename1.ui.TextArea) c).getText()).append('\n');
        } else if (c instanceof com.codename1.ui.Container) {
            for (Component k : (com.codename1.ui.Container) c) {
                collect(k, sb);
            }
        }
    }

    private static String reviewFile() throws IOException {
        Path f = root.resolve("ui-review.jsonl");
        return Files.isRegularFile(f) ? new String(Files.readAllBytes(f), StandardCharsets.UTF_8) : "";
    }

    // ------------------------------------------------------------------ tests

    @Test
    void opensOnTheScreenThatChangedWithBothPictures() throws Exception {
        show("");
        ScreenCompare c = compare();
        assertNotNull(c, text(center()));
        VisualizerToolsTest.shot("screens");
        int[] before = onEdt(() -> c.frame(false));
        int[] after = onEdt(() -> c.frame(true));
        assertTrue(before[2] > 0 && before[0] + before[2] <= after[0], Arrays.toString(before) + " beside "
                + Arrays.toString(after));
        assertEquals(before[2] * H / W, before[3], 3, "in proportion");
        String all = text(center());
        assertTrue(all.contains("CHANGED") && all.contains("NO FLOW REACHES") && all.contains("UNCHANGED"), all);
        assertTrue(all.indexOf("CartForm") < all.indexOf("AboutForm"), "changed screens lead: " + all);
        assertTrue(all.contains("Total 12.00") && all.contains("theme.css:5"), all);
        assertFalse(all.contains("and with it"), "a label that kept its size did not make the button taller: " + all);
    }

    @Test
    void clickingAComponentOpensTheCssBehindIt() throws Exception {
        show("CartForm");
        VisualizerToolsTest.shot("screens-pick-before");
        ScreenCompare c = compare();
        int[] f = onEdt(() -> c.frame(true));
        int x = onEdt(() -> c.getAbsoluteX()) + f[0] + f[2] / 2;
        int y = onEdt(() -> c.getAbsoluteY()) + f[1] + f[3] * 340 / H;
        onEdt(() -> {
            c.pointerPressed(x, y);
            c.pointerReleased(x, y);
            return null;
        });
        until("the stylesheet opens", () -> VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Changes") != null
                && find(app.getCurrentCenter(), DiffView.class) != null);
        assertNotNull(c.getPicked());
        assertTrue(text(center()).contains("src/main/css/theme.css"), text(center()));
        VisualizerToolsTest.shot("screens-picked");
        // A click on nothing takes the mark off.
        int empty = onEdt(() -> c.getAbsoluteY()) + f[1] + f[3] * 700 / H;
        onEdt(() -> {
            c.pointerPressed(x, empty);
            c.pointerReleased(x, empty);
            return null;
        });
        assertNull(c.getPicked());
    }

    /// A film in which a red box goes down, 48 ms a frame, and with `flash` shows at its end at 64 ms.
    private static void film(Path side, int[] ys, boolean flash) throws IOException {
        Path dir = Files.createDirectories(side.resolve("phone-light/CartForm.film"));
        StringBuilder list = new StringBuilder("# cn1-film v1\nEND\t" + 48 * (ys.length - 1) + "\trest\nTRACE\t1\n");
        for (int i = 0; i < ys.length; i++) {
            String name = String.format(java.util.Locale.ROOT, "%04d", i * 48);
            box(dir.resolve(name + ".png"), ys[i]);
            VisualizerToolsTest.write(dir.resolve(name + ".tsv"), "# cn1-form-model v1\nDISPLAY\t" + W + "\t" + H + "\n"
                    + line(0, "com.example.CartForm", "Form", 0, H, "", "ffffff")
                    + line(1, "com.codename1.ui.Label", "Label", ys[i], 40, "moving", "ff0000"));
            list.append("FRAME\t").append(i * 48).append('\n');
        }
        if (flash) {
            box(dir.resolve("flash-0064.png"), ys[ys.length - 1]);
            list.append("PROBLEM\tlaid-out\t64\tLabel moving\tcom.example.CartForm\tCartForm.java\t5\t"
                    + "laid out while it was moving\n");
        }
        VisualizerToolsTest.write(dir.resolve("film.tsv"), list.toString());
    }

    /// The id of the one broken animation in the report.
    private static String brokenId() throws IOException {
        org.json.JSONArray screens = new org.json.JSONObject(new String(Files.readAllBytes(out.resolve("report/report.json")),
                StandardCharsets.UTF_8)).getJSONArray("screens");
        for (int i = 0; i < screens.length(); i++) {
            org.json.JSONArray changes = screens.getJSONObject(i).optJSONArray("changes");
            for (int j = 0; changes != null && j < changes.length(); j++) {
                if ("broken".equals(changes.getJSONObject(j).optString("kind"))) {
                    return changes.getJSONObject(j).getString("id");
                }
            }
        }
        throw new AssertionError("nothing is broken");
    }

    private static void deleteFilm(Path side) throws IOException {
        try (java.util.stream.Stream<Path> all = Files.walk(side.resolve("phone-light/CartForm.film"))) {
            all.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private static void box(Path file, int y) throws IOException {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.RED);
        g.fillRect(0, y, W, 40);
        g.dispose();
        ImageIO.write(img, "png", file.toFile());
    }

    /// About where the red box of a side is on screen, in pixels of the picture, or -1.
    private static int boxAt(boolean ofAfter) {
        return onEdt(() -> {
            ScreenCompare c = compare();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(c.getWidth(), c.getHeight(), 0xff000000);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.translate(-c.getX(), -c.getY());
            c.paint(g);
            int[] f = c.frame(ofAfter);
            int[] rgb = img.getRGB();
            // The picture can be shown small, where the box is a few smoothed lines: the reddest is its middle.
            int best = -1;
            int least = 150;
            for (int y = 0; y < f[3]; y++) {
                int p = rgb[(f[1] + y) * c.getWidth() + f[0] + f[2] / 2];
                int green = p >> 8 & 0xff;
                if ((p >> 16 & 0xff) > 200 && green < least) {
                    least = green;
                    best = y * H / f[3];
                }
            }
            return best;
        });
    }

    private static void press(String name) {
        onEdt(() -> {
            Button b = (Button) VisualizerToolsTest.findNamed(app.getCurrentCenter(), name);
            b.pressed();
            b.released();
            return null;
        });
    }

    @Test
    void playsBothFilmsAtTheSameTimeAndStopsAtAProblem() throws Exception {
        Path before = out.resolve("filmed/before");
        Path after = out.resolve("filmed/after");
        captures(before, "Total 12.00", "18794e", false);
        captures(after, "Total 12.00", "18794e", false);
        int[] way = {0, 200, 400, 600};
        film(before, way, false);
        film(after, way, true);
        compare(before, after);
        try {
            show("CartForm");
            FilmStrip strip = (FilmStrip) named("Animation");
            assertNotNull(strip, text(center()));
            assertEquals(-1, strip.getTime(), "opens at rest");
            String all = text(center());
            assertTrue(all.contains("64 ms: Label moving") && all.contains("laid out while it was moving"), all);
            assertEquals(-1, boxAt(true), "the screen at rest has no red box");
            assertEquals("phone light", ((Button) named("phone-light")).getText(), "it moves another way");
            assertEquals("phone dark: same", ((Button) named("phone-dark")).getText());

            press("Problem at 64");
            until("the flash shows", () -> boxAt(true) > 560);
            int held = boxAt(false);
            assertTrue(Math.abs(held - 220) < 50, "before is at the same time, where it still moves: " + held);
            VisualizerToolsTest.shot("screens-film-problem");

            assertEquals("Next frame", named("Next frame").getAccessibilityText());
            press("Next frame");
            until("the moment is over", () -> Math.abs(boxAt(true) - 220) < 50);
            press("Previous frame");
            press("Previous frame");
            assertEquals(48, strip.getTime());

            // What is measured from is the same component in the next frame, where that is.
            until("what the frame consists of", () -> compare().getPartCount() > 0);
            tool("Measure");
            int[] label = on(compare(), false, 200, 220);
            click(compare(), label[0], label[1]);
            assertEquals(200, compare().getAnchor().box[1]);
            // By the moment of the problem and the one it is over.
            press("Next frame");
            press("Next frame");
            press("Next frame");
            assertEquals(96, strip.getTime());
            until("it is where it has moved to", () -> compare().getAnchor() != null
                    && compare().getAnchor().box[1] == 400);
            tool("Measure");

            press("Problem at 64");
            press(ScreenCompare.DIFFERENCE);
            assertEquals(ScreenCompare.DIFFERENCE, compare().getMode(), "a screen that is the same at rest");
            until("what differs in this frame", () -> colored(compare(), 0xff2d55) > 0);
            VisualizerToolsTest.shot("screens-film-difference");

            // It shows while it plays, too: from rest, where there is none, to a frame that has it and on to
            // one that has not.
            press("Play the animation");
            until("it is at rest", () -> !strip.isPlaying() && strip.getTime() == -1);
            assertEquals(0, colored(compare(), 0xff2d55), "nothing differs at rest");
            press("Slow motion");
            press("Play the animation");
            until("what differs while it plays", () -> strip.isPlaying() && colored(compare(), 0xff2d55) > 0);
            until("what differs is over", () -> strip.isPlaying() && colored(compare(), 0xff2d55) == 0);
            until("it ends", () -> !strip.isPlaying() && strip.getTime() == -1);
            assertEquals(0, colored(compare(), 0xff2d55), "nothing differs at rest");
            assertEquals(0, colored(compare(), 0x18794e), "and the screen itself is no picture of that");
            press(ScreenCompare.SIDE);

            // A frame it is stopped at can be measured.
            press("Play the animation");
            until("it moves", () -> strip.getTime() >= 48);
            press("Play the animation");
            assertFalse(strip.isPlaying());
            until("what the frame consists of", () -> compare().getPartCount() > 0);
            press("Slow motion");

            press("Play the animation");
            assertTrue(strip.isPlaying());
            until("it ends at rest", () -> !strip.isPlaying() && strip.getTime() == -1);
            assertEquals(-1, boxAt(true));

            // A change that is opened by its id shows its moment, as its Show button does.
            String broken = brokenId();
            show("AboutForm");
            show(broken);
            assertEquals(64, ((FilmStrip) named("Animation")).getTime());
            until("the flash shows", () -> boxAt(true) > 560);

            // The screen at rest stands for a side that was not filmed.
            deleteFilm(before);
            compare(before, after);
            show("AboutForm");
            show("CartForm");
            assertEquals(-1, ((FilmStrip) named("Animation")).getTime());
            assertTrue(((Button) named(ScreenCompare.DIFFERENCE)).isEnabled());
            press("Problem at 64");
            press(ScreenCompare.DIFFERENCE);
            until("what differs from the screen at rest", () -> colored(compare(), 0xff2d55) > 0);
        } finally {
            press(ScreenCompare.SIDE);
            compareWith(out.resolve("current"));
        }
    }

    private static <T> T find(Component c, Class<T> type) {
        if (type.isInstance(c)) {
            return type.cast(c);
        }
        if (c instanceof com.codename1.ui.Container) {
            for (Component k : (com.codename1.ui.Container) c) {
                T f = find(k, type);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    @Test
    void comparesInEveryModeAndSize() throws Exception {
        show("CartForm");
        for (String mode : ScreenCompare.MODES) {
            VisualizerToolsTest.press((Button) named(mode));
            assertEquals(mode, compare().getMode());
            VisualizerToolsTest.shot("screens-" + mode.replace(' ', '-'));
        }
        VisualizerToolsTest.press((Button) named(ScreenCompare.SIDE));
        ScreenCompare light = compare();
        VisualizerToolsTest.press((Button) named("phone-dark"));
        until("the dark screen shows", () -> {
            Component c = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Screen comparison");
            return c != null && c != light;
        });
        VisualizerToolsTest.shot("screens-dark");
        assertNull(named("Dark as light"), "it is dark");
        assertEquals("VizSegButtonOn", named("phone-dark").getUIID());
        VisualizerToolsTest.press((Button) named("phone-light"));
        until("the light one is back", () -> {
            Component b = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "phone-light");
            return b != null && "VizSegButtonOn".equals(b.getUIID());
        });
    }

    /// A row that grew with its only label is as large as that: pointing there is about the label.
    @Test
    void ofTwoAsLargeTheOneThatWasChangedIsMeant() throws Exception {
        int[] box = {0, 60, W, 40};
        ScreenCompare.Mark row = new ScreenCompare.Mark("a", ScreenCompare.Kind.PLACED, Arrays.asList("Container"), box,
                box, false);
        ScreenCompare.Mark grown = new ScreenCompare.Mark("b", ScreenCompare.Kind.PLACED, Arrays.asList("Container"),
                box, box, true);
        ScreenCompare.Mark label = new ScreenCompare.Mark("c", ScreenCompare.Kind.CHANGED, Arrays.asList("Label"), box,
                box, false);
        for (List<ScreenCompare.Mark> marks : Arrays.asList(Arrays.asList(row, grown, label),
                Arrays.asList(label, grown, row), Arrays.asList(grown, label, row))) {
            String id = onEdt(() -> {
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(W, H, 0xffffffff);
                ScreenCompare c = new ScreenCompare("x", img, img, null, marks, java.util.Collections.emptySet(),
                        ScreenCompare.SIDE, picked -> { });
                c.setWidth(1000);
                c.setHeight(900);
                int[] f = c.frame(true);
                return c.markAt(f[0] + f[2] / 2, f[1] + 80 * f[3] / H).id;
            });
            assertEquals("c", id);
        }
    }

    /// A label in a larger font is a larger label. That is one thing to say about it, and not that its size
    /// follows from itself.
    @Test
    void whatIsSaidAboutAComponentIsNotAboutItself() throws Exception {
        String seen = "'seen':{'phone-light':{'before':[0,0,100,20],'after':[0,0,110,24],'values':[%s]}}},";
        String json = ("{'changes':[{'id':'a','kind':'restyled','component':'Label x','summary':'restyled',"
                + String.format(seen, "{'property':'font','before':'1','after':'2'}")
                + "{'id':'b','follows':'a','kind':'resized','component':'Label x','summary':'resized',"
                + String.format(seen, "{'property':'size','before':'100x20','after':'110x24'}")
                + "{'id':'c','follows':'a','kind':'moved','component':'Label y','summary':'moved',"
                + String.format(seen, "").replace("[0,0,", "[0,30,") + "]}").replace(",]", "]").replace('\'', '"');
        Map<String, Object> screen = com.codename1.io.JSONParser.parseJSON(json);
        List<ScreenCompare.Mark> marks = ScreensView.marks(new java.util.HashMap<>(), screen, "phone-light");
        assertEquals(Arrays.asList("Label x", "font: 1 -> 2", "1 component moved or resized because of it."),
                marks.get(0).says);
        assertSame(marks.get(1), marks.get(0).also);
        assertEquals(Arrays.asList("Label x", "size: 100x20 -> 110x24"), marks.get(1).says);
        assertEquals(Arrays.asList("Label y", "It follows from this: restyled"), marks.get(2).says);
    }

    private static ScreenCompare.Part part(String what, ScreenCompare.Part in, int... box) {
        return new ScreenCompare.Part(what, box, what, new int[4], new int[4], in);
    }

    /// A row that scrolled under the bar at the bottom is there as well, and smaller. What is seen there,
    /// and meant by pointing at it, is the bar.
    @Test
    void whatIsUnderABarIsNotMeant() throws Exception {
        ScreenCompare.Part form = part("Form", null, 0, 0, W, H);
        ScreenCompare.Part page = part("Page", form, 0, 0, W, 700);
        ScreenCompare.Part row = part("Row", page, 20, 720, 200, 40);
        ScreenCompare.Part shown = part("Shown", page, 20, 600, 200, 40);
        ScreenCompare.Part bar = part("Bar", form, 0, 700, W, 144);
        ScreenCompare.Part pay = part("Pay", bar, 10, 710, W - 20, 100);
        List<ScreenCompare.Part> parts = Arrays.asList(form, page, row, shown, bar, pay);
        List<ScreenCompare.Mark> marks = Arrays.asList(
                new ScreenCompare.Mark("row", ScreenCompare.Kind.CHANGED, Arrays.asList("Row"), row.box, row.box,
                        false),
                new ScreenCompare.Mark("shown", ScreenCompare.Kind.CHANGED, Arrays.asList("Shown"), null, shown.box,
                        false),
                new ScreenCompare.Mark("pay", ScreenCompare.Kind.CHANGED, Arrays.asList("Pay"), pay.box, pay.box,
                        false));
        onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(W, H, 0xffffffff);
            ScreenCompare c = new ScreenCompare("x", img, img, null, marks, java.util.Collections.emptySet(),
                    ScreenCompare.SIDE, picked -> { });
            c.setWidth(1000);
            c.setHeight(900);
            int[] f = c.frame(true);
            int x = f[0] + 100 * f[2] / W;
            assertEquals("row", c.markAt(x, f[1] + 740 * f[3] / H).id, "all there is to go by");
            c.setParts(parts, parts);
            assertEquals("pay", c.markAt(x, f[1] + 740 * f[3] / H).id);
            assertSame(pay, c.partAt(x, f[1] + 740 * f[3] / H));
            assertEquals("shown", c.markAt(x, f[1] + 620 * f[3] / H).id);
            assertNull(c.markAt(x, f[1] + 830 * f[3] / H), "the bar itself did not change");
            // Nor is there an outline of the row on the bar.
            ScreenCompare all = new ScreenCompare("x", img, img, null, marks.subList(0, 1),
                    java.util.Collections.singleton(ScreenCompare.Kind.CHANGED), ScreenCompare.SIDE, picked -> { });
            all.setWidth(1000);
            all.setHeight(900);
            assertTrue(colored(all, ScreenCompare.Kind.CHANGED.color()) > 0);
            all.setParts(parts, parts);
            assertEquals(0, colored(all, ScreenCompare.Kind.CHANGED.color()));
            return null;
        });
    }

    /// The dark picture of the other screen is the light one, which is said rather than left to be wondered at.
    @Test
    void darkThatLooksLikeLightIsSaidToBe() throws Exception {
        show("AboutForm");
        assertNull(named("Dark as light"), "this is the light one");
        VisualizerToolsTest.press((Button) named("phone-dark"));
        until("it is said", () -> VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Dark as light") != null);
        VisualizerToolsTest.shot("screens-as-light");
        VisualizerToolsTest.press((Button) named("phone-light"));
        until("the light one is back", () -> VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Dark as light")
                == null);
    }

    /// The colour drawn where the pay button is, so far across the picture.
    private static int payAt(ScreenCompare c, float across) throws Exception {
        return onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(c.getWidth(), c.getHeight(), 0xff000000);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.translate(-c.getX(), -c.getY());
            c.paint(g);
            int[] f = c.frame(true);
            return img.getRGB()[(f[1] + f[3] * 340 / H) * c.getWidth() + f[0] + (int) (f[2] * across)] & 0xffffff;
        });
    }

    private static void drag(ScreenCompare c, float to) throws Exception {
        int[] f = onEdt(() -> c.frame(true));
        drag(c, f[0] + f[2] / 2, f[1] + f[3] / 2, f[0] + (int) (f[2] * to), f[1] + f[3] / 2);
    }

    /// A drag from one point of the component to another, in steps as a hand makes it.
    private static void drag(ScreenCompare c, int fromX, int fromY, int toX, int toY) throws Exception {
        onEdt(() -> {
            int x = c.getAbsoluteX();
            int y = c.getAbsoluteY();
            c.pointerPressed(x + fromX, y + fromY);
            for (int i = 1; i <= 10; i++) {
                c.pointerDragged(x + fromX + (toX - fromX) * i / 10, y + fromY + (toY - fromY) * i / 10);
            }
            c.pointerReleased(x + toX, y + toY);
            return null;
        });
    }

    private static void hover(ScreenCompare c, int x, int y) throws Exception {
        onEdt(() -> {
            c.pointerHover(new int[]{c.getAbsoluteX() + x}, new int[]{c.getAbsoluteY() + y});
            return null;
        });
    }

    private static int colored(ScreenCompare c, int color) throws Exception {
        return onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(c.getWidth(), c.getHeight(), 0xff000000);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.translate(-c.getX(), -c.getY());
            c.paint(g);
            int n = 0;
            for (int p : img.getRGB()) {
                n += (p & 0xffffff) == color ? 1 : 0;
            }
            return n;
        });
    }

    /// The colours say what they mean, and each can be switched off.
    @Test
    void outlinesAreExplainedAndCanBeSwitchedOff() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int amber = Theme.modified();
        assertTrue(text(named("Outlines")).contains("Changed"), text(named("Outlines")));
        assertTrue(colored(c, amber) > 0, "what changed is outlined");
        VisualizerToolsTest.press((Button) named("Outline Changed"));
        assertEquals(0, colored(c, amber), "switched off");
        VisualizerToolsTest.shot("screens-no-outlines");
        VisualizerToolsTest.press((Button) named("Outline Changed"));
        assertTrue(colored(c, amber) > 0, "and on again");
        VisualizerToolsTest.press((Button) named("All outlines"));
        assertEquals(0, colored(c, amber), "all of them off");
        // One screen after the other is looked at the way the last one was.
        show("CartForm");
        assertEquals(0, colored(compare(), amber), "still off");
        VisualizerToolsTest.press((Button) named("All outlines"));
        assertTrue(colored(compare(), amber) > 0, "all of them on");
    }

    @Test
    void pointingAtAnythingSaysWhatItIs() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int[] f = onEdt(() -> c.frame(true));
        hover(c, f[0] + f[2] / 2, f[1] + f[3] * 340 / H);
        ScreenCompare.Mark m = (ScreenCompare.Mark) onEdt(c::getHoverTarget);
        String says = String.join("\n", m.says);
        assertTrue(says.contains("Pay now") && says.contains("background: ") && says.contains("theme.css:"), says);
        VisualizerToolsTest.shot("screens-hover");
        // What did not change has a name too.
        until("the components are known", () -> c.partAt(f[0] + f[2] / 2, f[1] + f[3] * 700 / H) != null);
        hover(c, f[0] + f[2] / 2, f[1] + f[3] * 700 / H);
        assertEquals("CartForm [Form]", ((ScreenCompare.Part) onEdt(c::getHoverTarget)).what);
        VisualizerToolsTest.shot("screens-hover-same");
        hover(c, 1, 1);
        assertNull(onEdt(c::getHoverTarget));
    }

    /// Both pictures go where one is moved, at the same scale: there is nothing to compare otherwise.
    @Test
    void zoomingAndDraggingMoveBothPictures() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int[] whole = onEdt(() -> c.frame(true));
        int x = whole[0] + whole[2] / 2;
        int y = whole[1] + whole[3] / 2;
        onEdt(() -> c.zoomBy(4, x, y));
        int[] after = onEdt(() -> c.frame(true));
        int[] before = onEdt(() -> c.frame(false));
        assertEquals(4f, after[2] / (float) whole[2], 0.1f);
        assertEquals(before[2], after[2]);
        assertEquals(before[1], after[1]);
        assertEquals(0.5f, (y - after[1]) / (float) after[3], 0.01f, "what was under the pointer stays there");
        VisualizerToolsTest.shot("screens-zoomed");
        drag(c, x, y, x, y - 60);
        int[] moved = onEdt(() -> c.frame(true));
        assertTrue(moved[1] < after[1] - 30, moved[1] + " from " + after[1]);
        assertEquals(moved[1], onEdt(() -> c.frame(false))[1]);
        // Another way of comparing has another room for the pictures, and shows the same part as large.
        float[] seen = middle(compare());
        for (String way : new String[]{ScreenCompare.SLIDER, ScreenCompare.OVERLAY, ScreenCompare.SIDE}) {
            VisualizerToolsTest.press((Button) named(way));
            float[] now = middle(compare());
            assertEquals(seen[0], now[0], seen[0] / 100, "as large in " + way);
            assertEquals(seen[1], now[1], 0.01f, "the same height in the middle in " + way);
        }
        VisualizerToolsTest.press((Button) named("Show all of it"));
        assertEquals(1f, compare().getZoom());
        VisualizerToolsTest.press((Button) named("Zoom in"));
        assertTrue(compare().getZoom() > 1.2f);
        VisualizerToolsTest.press((Button) named("Show all of it"));
    }

    /// How wide a picture is drawn, and which part of its height is in the middle.
    private static float[] middle(ScreenCompare c) throws Exception {
        return onEdt(() -> {
            int[] f = c.frame(true);
            int[] p = c.pane(true);
            return new float[]{f[2], (p[1] + p[3] / 2 - f[1]) / (float) f[3]};
        });
    }

    /// A wide picture has more room by itself than beside another: the zoom that was enough to fill one of two
    /// panes is another then, and what was looked at has to stay.
    @Test
    void aWidePictureStaysWhereItWasInAnotherComparison() throws Exception {
        com.codename1.ui.Image wide = onEdt(() -> com.codename1.ui.Image.createImage(1200, 300, 0xff336699));
        ScreenCompare c = onEdt(() -> wide(wide, ScreenCompare.SIDE));
        ScreenCompare slider = onEdt(() -> {
            c.refreshLayout();
            int[] p = c.pane(true);
            c.zoomBy(5, p[0] + p[2] / 2, p[1] + p[3] / 3);
            c.scrollTo(c.getOffsetX() + 90, c.getOffsetY());
            ScreenCompare other = wide(wide, ScreenCompare.OVERLAY);
            other.like(c);
            // Changed once more before it was ever laid out.
            ScreenCompare third = wide(wide, ScreenCompare.SLIDER);
            third.like(other);
            third.refreshLayout();
            return third;
        });
        assertTrue(slider.getZoom() < c.getZoom() - 1, slider.getZoom() + " of a wider pane, " + c.getZoom());
        int[][] at = onEdt(() -> new int[][]{c.frame(true), c.pane(true), slider.frame(true), slider.pane(true)});
        assertEquals(at[0][2], at[2][2], 2);
        float was = (at[1][0] + at[1][2] / 2 - at[0][0]) / (float) at[0][2];
        float is = (at[3][0] + at[3][2] / 2 - at[2][0]) / (float) at[2][2];
        assertEquals(was, is, 0.01f, "what was in the middle");
    }

    private static ScreenCompare wide(com.codename1.ui.Image img, String mode) {
        ScreenCompare c = new ScreenCompare("Wide", img, img, null, java.util.Collections.emptyList(),
                java.util.Collections.emptySet(), mode, id -> { });
        c.setWidth(900);
        c.setHeight(500);
        return c;
    }

    /// Two screens asked for at once: the pictures of the first can be there last, and nobody looks at it.
    @Test
    void aScreenThatIsNotAskedForAnyMoreIsNotMade() throws Exception {
        show("CartForm");
        ScreenCompare first = compare();
        onEdt(() -> {
            app.go(new Place("screens", "AboutForm", "Screen AboutForm"));
            app.go(new Place("screens", "CartForm", "Screen CartForm"));
            return null;
        });
        until("the last one is shown", () -> compare() != null && compare() != first);
        Thread.sleep(500);
        assertEquals("CartForm", compare().describe(0, 0).get("screen"));
    }

    /// Whichever answer is the last to arrive: the report for the first screen, or the pictures of it.
    @Test
    void theScreenAskedForLastIsShownHoweverLateTheOthersAnswersAre() throws Exception {
        for (String late : new String[]{"ui screens", "AboutForm.png"}) {
            LocalModelService real = new LocalModelService(root.toString(), "HEAD");
            CountDownLatch asked = new CountDownLatch(1);
            CountDownLatch first = new CountDownLatch(1);
            CountDownLatch pictures = new CountDownLatch(1);
            AtomicBoolean second = new AtomicBoolean();
            List<String> parts = new CopyOnWriteArrayList<String>();
            CodeVisualizer.setService((ModelService) Proxy.newProxyInstance(ModelService.class.getClassLoader(),
                    new Class<?>[]{ModelService.class}, (proxy, method, args) -> {
                        String what = args == null || args.length == 0 ? "" : String.valueOf(args[0]);
                        if (what.startsWith("ui parts")) {
                            parts.add(what);
                        }
                        if (what.endsWith(late) && !second.get()) {
                            asked.countDown();
                            assertTrue(first.await(1, TimeUnit.MINUTES));
                        } else if (what.contains("CartForm") && what.endsWith(".png")) {
                            assertTrue(pictures.await(1, TimeUnit.MINUTES));
                        }
                        try {
                            return method.invoke(real, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }));
            try {
                onEdt(() -> {
                    app.setDark(Theme.isDark());
                    app.go(new Place("screens", "AboutForm", "Screen AboutForm"));
                    return null;
                });
                assertTrue(asked.await(1, TimeUnit.MINUTES), late);
                second.set(true);
                onEdt(() -> {
                    app.go(new Place("screens", "CartForm", "Screen CartForm"));
                    return null;
                });
                Thread.sleep(300);
                first.countDown();
                Thread.sleep(300);
                pictures.countDown();
                until("the last one is shown, with a late " + late, () -> compare() != null
                        && "CartForm".equals(compare().describe(0, 0).get("screen")) && !parts.isEmpty());
                Thread.sleep(300);
                assertFalse(parts.toString().contains("AboutForm"), "made for nobody, with a late " + late);
            } finally {
                first.countDown();
                pictures.countDown();
                CodeVisualizer.setService(real);
                onEdt(() -> {
                    app.setDark(Theme.isDark());
                    return null;
                });
            }
        }
    }

    /// What is said about the place of the pointer is about what is there after the pictures moved under it.
    @Test
    void theExplanationFollowsThePictures() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int[] pay = on(c, true, 200, 330);
        until("the components are known", () -> c.partAt(pay[0], pay[1]) != null);
        hover(c, pay[0], pay[1]);
        ScreenCompare.Mark mark = (ScreenCompare.Mark) onEdt(() -> c.getHoverTarget());
        assertTrue(mark.says.get(0).startsWith("Button"), mark.says.toString());
        // Zoomed about the top of the form, the button is further down and the empty form is under the pointer.
        int[] top = on(c, true, 200, 0);
        onEdt(() -> c.zoomBy(6, top[0], top[1]));
        assertNotSame(mark, onEdt(() -> c.getHoverTarget()));
        hoverStays(c, pay[0], pay[1]);
        onEdt(() -> {
            c.fit();
            return null;
        });
        assertSame(mark, onEdt(() -> c.getHoverTarget()));
        onEdt(() -> c.zoomBy(6, top[0], top[1]));
        drag(c, pay[0], pay[1], pay[0], pay[1] - 60);
        hoverStays(c, pay[0], pay[1] - 60);
    }

    private static void hoverStays(ScreenCompare c, int x, int y) throws Exception {
        // In one go: after a drag the pictures go on moving for a moment.
        onEdt(() -> {
            assertSame(c.markAt(x, y) == null ? c.partAt(x, y) : c.markAt(x, y), c.getHoverTarget());
            return null;
        });
    }

    @Test
    void theBarBetweenThePicturesIsDragged() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int[] left = onEdt(() -> c.pane(false));
        int[] right = onEdt(() -> c.pane(true));
        int bar = (left[0] + left[2] + right[0]) / 2;
        int y = left[1] + left[3] / 2;
        drag(c, bar, y, bar - left[2] / 2, y);
        int[] narrow = onEdt(() -> c.pane(false));
        assertEquals(left[2] / 2f, narrow[2], left[2] * 0.05f);
        assertTrue(onEdt(() -> c.pane(true))[2] > right[2]);
        assertEquals(onEdt(() -> c.frame(false))[2], onEdt(() -> c.frame(true))[2], "at one scale still");
        assertNull(c.getPicked(), "a drag is not a click");
        VisualizerToolsTest.shot("screens-bar");
    }

    /// `x, y` of a picture of the fixture in the component.
    private static int[] on(ScreenCompare c, boolean ofAfter, int x, int y) throws Exception {
        int[] f = onEdt(() -> c.frame(ofAfter));
        return new int[]{f[0] + Math.round(x * f[2] / (float) W), f[1] + Math.round(y * f[3] / (float) H)};
    }

    private static void clicked(Button b) {
        b.pressed();
        b.released();
    }

    private static void tool(String name) throws Exception {
        VisualizerToolsTest.press((Button) named(name));
    }

    private static void grid(String name) throws Exception {
        onEdt(() -> {
            Button b = (Button) VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Grid");
            // The popup is modal: a press that waited for it would never come back.
            Display.getInstance().callSerially(() -> clicked(b));
            return null;
        });
        until("the grids are offered", () -> VisualizerToolsTest.findNamed(JavaSEPort.instance.getCurrentForm(),
                "Grid " + name) != null);
        onEdt(() -> {
            clicked((Button) VisualizerToolsTest.findNamed(JavaSEPort.instance.getCurrentForm(), "Grid " + name));
            return null;
        });
        until("the grid is set", () -> ("off".equals(name) ? "Grid" : "Grid: " + name).equals(((Button)
                VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Grid")).getText()));
    }

    /// The same line of the grid is at the same place of both pictures, and it is still there on the
    /// next screen and in another way of comparing.
    @Test
    void aGridIsOverBothPictures() throws Exception {
        show("CartForm");
        ScreenCompare c = compare();
        int[] onLine = on(c, false, 200, 160);
        int[] beside = on(c, false, 204, 156);
        int[] afterLine = on(c, true, 200, 160);
        assertEquals(pixel(c, onLine), pixel(c, beside), "white without a grid");
        grid("16 px");
        assertNotEquals(pixel(c, beside), pixel(c, onLine));
        assertEquals(pixel(c, onLine), pixel(c, afterLine));
        assertEquals(0xffffff, pixel(c, beside));
        VisualizerToolsTest.shot("screens-grid");
        VisualizerToolsTest.press((Button) named(ScreenCompare.DIFFERENCE));
        assertEquals("Grid: 16 px", ((Button) named("Grid")).getText());
        VisualizerToolsTest.press((Button) named(ScreenCompare.SIDE));
        grid(LayoutTools.COLUMNS);
        assertNotEquals(pixel(compare(), on(compare(), true, 8, 200)), pixel(compare(), on(compare(), true, 40, 200)),
                "the margin is not a column");
        VisualizerToolsTest.shot("screens-columns");
        grid("off");
        assertEquals(0xffffff, pixel(compare(), on(compare(), true, 40, 200)));
    }

    private static int pixel(ScreenCompare c, int[] at) throws Exception {
        return onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(c.getWidth(), c.getHeight(), 0xff000000);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.translate(-c.getX(), -c.getY());
            c.paint(g);
            return img.getRGB()[at[1] * c.getWidth() + at[0]] & 0xffffff;
        });
    }

    /// A guide is dragged out of a ruler, keeps to the edge it comes near, is on both pictures, can be
    /// moved, and is gone once it is dragged off again.
    @Test
    void guidesAreDraggedOutOfTheRulers() throws Exception {
        show("CartForm");
        int[] without = onEdt(() -> compare().pane(true));
        tool("Rulers");
        ScreenCompare c = compare();
        int[] with = onEdt(() -> c.pane(true));
        assertTrue(with[1] > without[1] && with[3] < without[3], "room for a ruler above");
        int[] from = on(c, false, 100, 0);
        int[] to = on(c, false, 100, 298);
        drag(c, from[0], from[1] - 4, to[0], to[1]);
        LayoutTools tools = tools();
        assertEquals(1, tools.getGuides().size());
        assertTrue(tools.getGuides().get(0).across);
        assertEquals(300, tools.getGuides().get(0).at, "the edge of the button, which it came near");
        int[] left = on(c, true, 0, 500);
        int[] middle = on(c, true, 200, 500);
        drag(c, left[0] - 4, left[1], middle[0], middle[1]);
        assertEquals(2, tools.getGuides().size());
        assertFalse(tools.getGuides().get(1).across);
        assertEquals(200, tools.getGuides().get(1).at, 3);
        assertEquals(pixel(c, new int[]{on(c, false, tools.getGuides().get(1).at, 0)[0], left[1]}),
                pixel(c, new int[]{on(c, true, tools.getGuides().get(1).at, 0)[0], left[1]}));
        VisualizerToolsTest.shot("screens-guides");
        int[] guide = on(c, true, tools.getGuides().get(1).at, 600);
        int[] further = on(c, true, 330, 600);
        drag(c, guide[0], guide[1], further[0], further[1]);
        assertEquals(330, tools.getGuides().get(1).at, 3);
        int[] line = on(c, true, 60, 300);
        assertFalse(onEdt(() -> c.getHoverTarget()) instanceof LayoutTools.Guide, "no note on what was just placed");
        hover(c, line[0], line[1]);
        hover(c, further[0], further[1]);
        assertTrue(onEdt(() -> c.getHoverTarget()) instanceof LayoutTools.Guide);
        drag(c, line[0], line[1], line[0], from[1] - 4);
        assertEquals(1, tools.getGuides().size(), "back on its ruler it is gone");
        drag(c, further[0], further[1], left[0] - 4, left[1]);
        assertTrue(tools.getGuides().isEmpty());
        tool("Rulers");
        assertArrayEquals(without, onEdt(() -> compare().pane(true)));
    }

    /// A form that is gone has the one picture, and its rulers are beside that.
    @Test
    void theRulersOfAScreenThatIsGone() throws Exception {
        com.codename1.ui.Image img = onEdt(() -> com.codename1.ui.Image.createImage(100, 200, 0xffffffff));
        LayoutTools of = new LayoutTools();
        of.setRulers(true);
        ScreenCompare c = onEdt(() -> {
            ScreenCompare made = new ScreenCompare("OldForm", img, null, null, java.util.Collections.emptyList(),
                    java.util.Collections.emptySet(), ScreenCompare.SIDE, id -> { });
            made.setTools(of);
            made.setWidth(600);
            made.setHeight(600);
            return made;
        });
        int[] f = onEdt(() -> c.frame(false));
        drag(c, f[0] + f[2] / 2, f[1] - 4, f[0] + f[2] / 2, f[1] + f[3] / 2);
        assertEquals(1, of.getGuides().size());
        assertTrue(of.getGuides().get(0).across);
        assertEquals(100, of.getGuides().get(0).at, 2);

        // Enlarged, the picture goes on under the ruler, and a guide that is put there is gone all the same.
        onEdt(() -> {
            c.setZoom(4);
            return null;
        });
        int[] pane = onEdt(() -> c.pane(false));
        int x = pane[0] + pane[2] / 2;
        int y = pane[1] + pane[3] / 3;
        drag(c, x, pane[1] + pane[3] - 20, x, y);
        int[] large = onEdt(() -> c.frame(false));
        assertTrue(large[1] < pane[1], "it begins above what can be seen: " + large[1] + " and " + pane[1]);
        drag(c, x, pane[1] - 4, x, y);
        assertEquals(2, of.getGuides().size());
        drag(c, x, y, x, pane[1] - 4);
        assertEquals(1, of.getGuides().size());
    }

    private static LayoutTools tools() throws Exception {
        java.lang.reflect.Field f = ScreenCompare.class.getDeclaredField("tools");
        f.setAccessible(true);
        return (LayoutTools) f.get(compare());
    }

    /// Pointing says how large a component is and what it was before, a click makes it the one distances
    /// are from, and a drag measures anything.
    @Test
    void measuresComponentsAndWhatIsBetweenThem() throws Exception {
        show("CartForm");
        until("the components are known", () -> compare().partAt(on(compare(), true, 100, 80)[0],
                on(compare(), true, 100, 80)[1]) != null);
        tool("Measure");
        ScreenCompare c = compare();
        int[] pay = on(c, true, 200, 340);
        int[] label = on(c, true, 200, 80);
        hover(c, pay[0], pay[1]);
        ScreenCompare.Part button = (ScreenCompare.Part) onEdt(() -> c.getHoverTarget());
        List<String> says = onEdt(() -> c.measuresSay(button));
        assertTrue(says.contains("Size: 390 x 120 px"), says.toString());
        assertTrue(says.contains("Position: 0, 300"), says.toString());
        assertTrue(says.contains("Padding: 2   Margin: 0"), says.toString());
        assertTrue(says.contains("Before: size 390 x 90 px"), says.toString());
        assertTrue(says.get(says.size() - 1).endsWith("#aa2211, before #18794e"), says.toString());
        assertNull(c.getPicked());
        click(c, pay[0], pay[1]);
        assertSame(button, c.getAnchor());
        assertNull(c.getPicked(), "a click measures, and opens no code");
        hover(c, label[0], label[1]);
        ScreenCompare.Part total = (ScreenCompare.Part) onEdt(() -> c.getHoverTarget());
        says = onEdt(() -> c.measuresSay(total));
        assertTrue(says.contains("Vertical gap: 200 px"), says.toString());
        assertTrue(says.contains("Before: the same"), says.toString());
        VisualizerToolsTest.shot("screens-measure");
        int[] a = on(c, true, 50, 99);
        int[] b = on(c, true, 52, 299);
        drag(c, a[0], a[1], b[0], b[1]);
        int[] rule = c.getRule();
        assertEquals(4, rule.length);
        assertEquals(100, rule[1], "from the edge of the label");
        assertEquals(300, rule[3], "to the edge of the button");
        assertEquals(rule[0], rule[2], "and straight down");
        for (int i = 0; i < 2; i++) {
            assertFalse(onEdt(() -> c.getHoverTarget()) instanceof ScreenCompare.Part, "no note on the number");
            hover(c, b[0] + 1, b[1]);
        }
        VisualizerToolsTest.shot("screens-ruled");
        hover(c, pay[0], pay[1]);
        assertSame(button, onEdt(() -> c.getHoverTarget()));
        click(c, a[0], a[1]);
        assertEquals(0, c.getRule().length);
        assertNull(c.getAnchor());
        tool("Measure");
        click(compare(), pay[0], pay[1]);
        assertNotNull(compare().getPicked(), "clicks open the code again");
    }

    private static void click(ScreenCompare c, int x, int y) throws Exception {
        onEdt(() -> {
            c.pointerPressed(c.getAbsoluteX() + x, c.getAbsoluteY() + y);
            c.pointerReleased(c.getAbsoluteX() + x, c.getAbsoluteY() + y);
            return null;
        });
    }

    private static void near(int expected, int actual, String what) {
        for (int shift = 0; shift < 24; shift += 8) {
            assertEquals(expected >> shift & 255, actual >> shift & 255, 6, what + " is " + Integer.toHexString(actual)
                    + " and not " + Integer.toHexString(expected));
        }
    }

    @Test
    void eachModeDrawsWhatItSays() throws Exception {
        int before = 0x18794e;
        int after = 0xaa2211;
        show("CartForm");
        VisualizerToolsTest.press((Button) named(ScreenCompare.SLIDER));
        ScreenCompare slider = compare();
        near(before, payAt(slider, 0.25f), "left of the line");
        near(after, payAt(slider, 0.75f), "right of the line");
        drag(slider, 0.1f);
        near(after, payAt(slider, 0.25f), "the line was dragged left, and what it uncovered");
        drag(slider, 0.9f);
        near(before, payAt(slider, 0.75f), "the line was dragged right, and what it covered");
        VisualizerToolsTest.press((Button) named(ScreenCompare.OVERLAY));
        ScreenCompare overlay = compare();
        near(0x614d2f, payAt(overlay, 0.25f), "half way");
        drag(overlay, 0);
        near(before, payAt(overlay, 0.25f), "faded out");
        drag(overlay, 1);
        near(after, payAt(overlay, 0.25f), "faded in");
        VisualizerToolsTest.press((Button) named(ScreenCompare.DIFFERENCE));
        BufferedImage diff = ImageIO.read(out.resolve("report/diff/CartForm.phone-light.diff.png").toFile());
        near(diff.getRGB(W / 4, 340) & 0xffffff, payAt(compare(), 0.25f), "the difference");
        VisualizerToolsTest.press((Button) named(ScreenCompare.SIDE));
    }

    /// Most people press, look, and then drag. A button held for that long used to open the menu that
    /// is there for a finger, and the line stayed where it was.
    @Test
    void aButtonHeldStillDragsAndClicksAsEver() throws Exception {
        show("CartForm");
        VisualizerToolsTest.press((Button) named(ScreenCompare.SLIDER));
        ScreenCompare c = compare();
        int[] f = onEdt(() -> c.frame(true));
        int y = f[1] + f[3] / 2;
        mouse(c, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, f[0] + f[2] / 2, y);
        Thread.sleep(900);
        assertFalse(menuIsOpen(), "a held button is no long press");
        for (int i = 1; i <= 10; i++) {
            mouse(c, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON1, f[0] + f[2] / 2 - f[2] * 4 * i / 100, y);
        }
        mouse(c, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, f[0] + f[2] / 10, y);
        until("the line follows", () -> isNear(0xaa2211, payAt(c, 0.25f)));
        // A slow click on a change opens it, as a quick one does.
        int x = f[0] + f[2] / 2;
        int pay = f[1] + f[3] * 340 / H;
        mouse(c, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, x, pay);
        Thread.sleep(900);
        mouse(c, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, x, pay);
        until("the change is picked", () -> compare().getPicked() != null);
        assertFalse(menuIsOpen());
        // The menu is on the other button, at once.
        mouse(compare(), MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON3, x, pay);
        until("the menu", ScreensViewTest::menuIsOpen);
        onEdt(() -> {
            com.codename1.ui.Form form = JavaSEPort.instance.getCurrentForm();
            form.pointerPressed(2, form.getHeight() - 2);
            form.pointerReleased(2, form.getHeight() - 2);
            return null;
        });
        until("the menu is gone", () -> !menuIsOpen());
        VisualizerToolsTest.press((Button) named(ScreenCompare.SIDE));
    }

    private static boolean menuIsOpen() {
        return text(JavaSEPort.instance.getCurrentForm()).contains("Explain This");
    }

    /// The mouse as the port reports it, through the event queue and its timers, at a place within a
    /// component.
    private static void mouse(Component c, int event, int button, int x, int y) throws Exception {
        onEdt(() -> {
            JavaSEPort.instance.setPointerEventMetadata(button == MouseEvent.BUTTON1 ? PointerEvent.BUTTON_PRIMARY
                    : PointerEvent.BUTTON_SECONDARY, 0, PointerEvent.TYPE_MOUSE, 1, 0, 0, 0, 0, false);
            int[] ax = {c.getAbsoluteX() + x};
            int[] ay = {c.getAbsoluteY() + y};
            if (event == MouseEvent.MOUSE_PRESSED) {
                Display.getInstance().pointerPressed(ax, ay);
            } else if (event == MouseEvent.MOUSE_DRAGGED) {
                Display.getInstance().pointerDragged(ax, ay);
            } else {
                Display.getInstance().pointerReleased(ax, ay);
            }
            return null;
        });
    }

    private static boolean isNear(int expected, int actual) {
        for (int shift = 0; shift < 24; shift += 8) {
            if (Math.abs((expected >> shift & 255) - (actual >> shift & 255)) > 6) {
                return false;
            }
        }
        return true;
    }

    /// Its lines touch the component at every size, neither inside it nor away from it.
    @Test
    void anOutlineIsAroundWhatItIsFor() throws Exception {
        int[] box = {21, 63, 57, 41};
        com.codename1.ui.Image img = onEdt(() -> {
            com.codename1.ui.Image made = com.codename1.ui.Image.createImage(100, 200, 0xffffffff);
            made.getGraphics().setColor(0);
            made.getGraphics().fillRect(box[0], box[1], box[2], box[3]);
            return made;
        });
        List<ScreenCompare.Mark> marks = java.util.Arrays.asList(new ScreenCompare.Mark("c1",
                ScreenCompare.Kind.REMOVED, java.util.Arrays.asList("Label"), box, box, false));
        for (float zoom : new float[]{1, 1.37f, 1.8f, 2.2f}) {
            onEdt(() -> {
                ScreenCompare c = new ScreenCompare("Cart", img, img, null, marks,
                        java.util.Collections.singleton(ScreenCompare.Kind.REMOVED), ScreenCompare.SIDE, id -> { });
                c.setWidth(900);
                c.setHeight(500);
                c.setZoom(zoom);
                com.codename1.ui.Image to = com.codename1.ui.Image.createImage(900, 500, 0xff808080);
                com.codename1.ui.Graphics g = to.getGraphics();
                g.setClip(0, 0, 900, 500);
                c.paint(g);
                int[] rgb = to.getRGB();
                int[] f = c.frame(false);
                int middle = f[1] + Math.round((box[1] + box[3] / 2f) * f[3] / 200);
                int centre = f[0] + Math.round((box[0] + box[2] / 2f) * f[2] / 100);
                assertTrue(middle < 480 && centre < 440, "in view at " + zoom);
                for (int[] way : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    int x = centre;
                    int y = middle;
                    while (x > 0 && x < 899 && y > 0 && y < 499 && (rgb[y * 900 + x] & 0xffffff) != Theme.removed()) {
                        x += way[0];
                        y += way[1];
                    }
                    // The line ends where the component begins, and begins where that ends.
                    int found = way[0] != 0 ? x + (way[0] < 0 ? 1 : 0) : y + (way[1] < 0 ? 1 : 0);
                    float edge = way[0] != 0 ? f[0] + (box[0] + (way[0] < 0 ? 0 : box[2])) * f[2] / 100f
                            : f[1] + (box[1] + (way[1] < 0 ? 0 : box[3])) * f[3] / 200f;
                    assertTrue(Math.abs(found - edge) <= 1, "at " + found + " and not " + edge + ", zoom " + zoom);
                }
                return null;
            });
        }
    }

    /// With one picture over the other there is no place beside it for what is gone.
    @Test
    void whatWasRemovedIsOutlinedWhereItWas() throws Exception {
        com.codename1.ui.Image img = onEdt(() -> com.codename1.ui.Image.createImage(100, 200, 0xffffffff));
        List<String> says = java.util.Arrays.asList("Label");
        // The second is further down the form than the picture goes.
        List<ScreenCompare.Mark> marks = java.util.Arrays.asList(
                new ScreenCompare.Mark("c1", ScreenCompare.Kind.REMOVED, says, new int[]{20, 60, 60, 40}, null, false),
                new ScreenCompare.Mark("c2", ScreenCompare.Kind.REMOVED, says, new int[]{20, 210, 60, 10}, null, false));
        for (String mode : new String[]{ScreenCompare.SIDE, ScreenCompare.SLIDER, ScreenCompare.OVERLAY}) {
            ScreenCompare c = onEdt(() -> {
                ScreenCompare made = new ScreenCompare("Cart", img, img, null, marks,
                        java.util.Collections.singleton(ScreenCompare.Kind.REMOVED), mode, id -> { });
                made.setWidth(600);
                made.setHeight(600);
                return made;
            });
            onEdt(() -> {
                int[] f = c.frame(false);
                int x = f[0] + f[2] / 3;
                assertNotNull(c.markAt(x, f[1] + f[3] * 80 / 200), mode);
                com.codename1.ui.Image to = com.codename1.ui.Image.createImage(600, 600, 0xff000000);
                com.codename1.ui.Graphics g = to.getGraphics();
                g.setClip(0, 0, 600, 600);
                c.paint(g);
                int[] rgb = to.getRGB();
                int seen = 0;
                for (int y = f[1] + f[3] * 55 / 200; y <= f[1] + f[3] * 62 / 200; y++) {
                    seen += (rgb[y * 600 + x] & 0xffffff) == Theme.removed() ? 1 : 0;
                }
                assertTrue(seen > 0, "nothing is drawn around it in " + mode);
                for (int y = f[1] + f[3] + com.codename1.ui.Display.getInstance().convertToPixels(2); y < 600; y++) {
                    assertTrue((rgb[y * 600 + x] & 0xffffff) != Theme.removed(), "drawn below the picture in " + mode);
                }
                return null;
            });
        }
    }

    /// The dark screen is on show, and the change that was asked for is in the light one alone.
    @Test
    void aChangeOpensWhereItCanBeSeen() throws Exception {
        String id = null;
        for (Map<String, Object> s : Data.maps(ask("ui screens"), "screens")) {
            for (Map<String, Object> c : Data.maps(s, "changes")) {
                List<Object> in = Data.list(c.get("variants"));
                id = in.size() == 1 && in.contains("phone-light") ? Data.s(c, "id", "") : id;
            }
        }
        assertNotNull(id, "the button is taller in the light one only");
        show("CartForm");
        VisualizerToolsTest.press((Button) named("phone-dark"));
        until("the dark screen shows", () -> "VizSegButtonOn".equals(VisualizerToolsTest.findNamed(
                app.getCurrentCenter(), "phone-dark").getUIID()));
        show(id);
        until("the light one shows", () -> {
            Component b = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "phone-light");
            return b != null && "VizSegButtonOn".equals(b.getUIID());
        });
        assertEquals(id, compare().getPicked());
        show("CartForm");
        assertEquals("VizSegButtonOn", named("phone-dark").getUIID(), "the size that was picked is still the one");
        VisualizerToolsTest.press((Button) named("phone-light"));
        until("the light one is back", () -> "VizSegButtonOn".equals(VisualizerToolsTest.findNamed(
                app.getCurrentCenter(), "phone-light").getUIID()));
    }

    /// Opened on the code as it is, which has no changes, and on screens that were compared.
    @Test
    void theCodeBehindAChangeIsComparedWithWhatTheScreensWere() throws Exception {
        Path report = out.resolve("report/report.json");
        String was = new String(Files.readAllBytes(report), StandardCharsets.UTF_8);
        VisualizerToolsTest.write(report, was.replaceFirst("\\{", "{\"sha\":\"" + head() + "\","));
        try {
            CodeVisualizer.setService(new LocalModelService(root.toString(), null));
            assertTrue(app.hasBase());
            show("CartForm");
            Component link = onEdt(() -> causeLink(app.getCurrentCenter(), "removed"));
            assertNotNull(link, "the words that are gone are a line of the class that is gone");
            VisualizerToolsTest.press((Button) link);
            until("the class opens", () -> "file".equals(app.current().kind)
                    && find(app.getCurrentCenter(), DiffView.class) != null);
            DiffView diff = onEdt(() -> find(app.getCurrentCenter(), DiffView.class));
            assertEquals(1, diff.getRemoved());
            assertEquals(1, diff.getAdded());
            assertTrue(app.current().removed);
            VisualizerToolsTest.shot("screens-cause");
        } finally {
            VisualizerToolsTest.write(report, was);
            CodeVisualizer.setService(new LocalModelService(root.toString(), "HEAD"));
        }
    }

    /// Someone who looks at the code alone, and has the screens compared: from then on the window
    /// shows all there is to see of the change, and not its screens only.
    @Test
    void comparingTheScreensBringsTheOtherViewsOfTheChange() throws Exception {
        Path report = out.resolve("report/report.json");
        String was = new String(Files.readAllBytes(report), StandardCharsets.UTF_8);
        LocalModelService service = new LocalModelService(root.toString(), null);
        CodeVisualizer.setService(service);
        try {
            assertFalse(app.hasBase(), "nothing says what to compare with");
            onEdt(() -> {
                app.setDark(Theme.isDark());
                return null;
            });
            assertEquals("Code Base Screens Calls Flow", views());
            VisualizerToolsTest.write(report, was.replaceFirst("\\{", "{\"sha\":\"" + head() + "\","));
            show("CartForm");
            until("the views of a change", () -> "Summary Highlights Graph Screens Calls Flow".equals(views()));
            VisualizerToolsTest.shot("screens-all-views");
            assertEquals(head().substring(0, 10), service.getBase());
            Map<String, Object> summary = VisualizerToolsTest.call("visualizer_show", "{\"view\":\"summary\"}");
            assertNull(summary.get("warning"), String.valueOf(summary));
            until("the changed files", () -> text(app.getCurrentCenter()).contains("CartForm.java"));
            VisualizerToolsTest.shot("screens-summary");
            assertNotNull(Data.error(ask("ui follow " + head())), "it changes what the window shows");
        } finally {
            VisualizerToolsTest.write(report, was);
            CodeVisualizer.setService(new LocalModelService(root.toString(), "HEAD"));
            onEdt(() -> {
                app.setDark(Theme.isDark());
                return null;
            });
        }
    }

    private static String head() throws Exception {
        Process p = new ProcessBuilder("git", "rev-parse", "HEAD").directory(root.toFile()).start();
        return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
    }

    /// The buttons of the toolbar that switch between views, in their order.
    private static String views() {
        return onEdt(() -> {
            StringBuilder sb = new StringBuilder();
            for (Component c : (com.codename1.ui.Container) VisualizerToolsTest.findNamed(app.form(), "Views")) {
                sb.append(sb.length() == 0 ? "" : " ").append(((Button) c).getText());
            }
            return sb.toString();
        });
    }

    private static Component causeLink(Component c, String text) {
        if (c instanceof Button && "VizLink".equals(c.getUIID()) && ((Button) c).getText().contains(text)) {
            return c;
        }
        Component found = null;
        if (c instanceof com.codename1.ui.Container) {
            for (Component k : (com.codename1.ui.Container) c) {
                found = found == null ? causeLink(k, text) : found;
            }
        }
        return found;
    }

    /// The words of a screen are in a bundle as often as in its class.
    @Test
    void aBundleThatChangedOpensToo() throws Exception {
        Path bundle = root.resolve("src/main/l10n/Messages.properties");
        Files.createDirectories(bundle.getParent());
        VisualizerToolsTest.write(bundle, "total=Total\npay=Pay now\n");
        try {
            Map<String, Object> diff = ask("filediff src/main/l10n/Messages.properties");
            assertNull(diff.get("error"), String.valueOf(diff));
            assertEquals("A", diff.get("ch"));
            VisualizerToolsTest.call("visualizer_show",
                    "{\"view\":\"file\",\"target\":\"src/main/l10n/Messages.properties\"}");
            until("the bundle opens", () -> find(app.getCurrentCenter(), DiffView.class) != null);
        } finally {
            Files.delete(bundle);
        }
    }

    @Test
    void approvingHidesTheScreenHereAndNotFromAnAudit() throws Exception {
        show("CartForm");
        VisualizerToolsTest.press((Button) named("Approve screen CartForm"));
        until("the approval is on screen", () -> {
            Component b = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Approve screen CartForm");
            return b != null && "Approved".equals(((Button) b).getText());
        });
        assertTrue(reviewFile().contains("\"role\":\"person\""), reviewFile());
        onEdt(() -> {
            Approvals.setHiding(true);
            return null;
        });
        show("");
        assertNull(named("Screen CartForm"), "hidden with the approved ones");
        assertTrue(text(center()).contains("1 approved screen hidden"), text(center()));
        assertTrue(text(center()).contains("Every changed screen is approved"), text(center()));
        VisualizerToolsTest.shot("screens-hidden");
        boolean listed = false;
        for (Map<String, Object> s : Data.maps(ask("ui screens"), "screens")) {
            listed |= "CartForm".equals(s.get("name")) && "approved".equals(s.get("review"));
        }
        assertTrue(listed, "an assistant is told about approved screens whatever the window hides");
    }

    /// Six rows of a list with one style, which got another background, and one that reads differently too.
    private static void rows(Path dir, String bg, String last) throws IOException {
        Path v = Files.createDirectories(dir.resolve("phone-light"));
        StringBuilder tsv = new StringBuilder("# cn1-form-model v1\nDISPLAY\t" + W + "\t" + H + "\n"
                + line(0, "com.example.CartForm", "Form", 0, H, "", "ffffff"));
        for (int i = 0; i < 6; i++) {
            tsv.append(line(1, "com.codename1.ui.Label", "RowTitle", 40 * i, 40, i == 5 ? last : "Row " + i, bg));
        }
        VisualizerToolsTest.write(v.resolve("CartForm.tsv"), tsv.toString());
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(Integer.parseInt(bg, 16)));
        g.fillRect(0, 0, W, 240);
        g.dispose();
        ImageIO.write(img, "png", v.resolve("CartForm.png").toFile());
        VisualizerToolsTest.write(dir.resolve("screens.tsv"), "CartForm\tform\tcom.example.CartForm\tok\n");
    }

    private static List<Component> entries() {
        return onEdt(() -> {
            List<Component> out = new java.util.ArrayList<Component>();
            for (Component c : (com.codename1.ui.Container) VisualizerToolsTest.findNamed(app.getCurrentCenter(),
                    "Changes")) {
                if (c.getName() != null && c.getName().startsWith("Change ")) {
                    out.add(c);
                }
            }
            return out;
        });
    }

    /// Whether all that is in `c` has the room it needs, down to the last line.
    private static void isWhole(Component c) {
        onEdt(() -> {
            assertTrue(c.getHeight() >= c.getPreferredH(), "cut off: " + c.getHeight() + " of " + c.getPreferredH());
            if (c instanceof com.codename1.ui.Container) {
                for (Component k : (com.codename1.ui.Container) c) {
                    assertTrue(k.getY() + k.getHeight() <= c.getHeight(), "sticks out: " + k);
                }
            }
            return null;
        });
    }

    /// One edited rule is one entry however many components have the style, and one verdict.
    @Test
    void whatOneEditDidToManyComponentsIsOneEntry() throws Exception {
        Path was = out.resolve("rows-before");
        Path is = out.resolve("rows-after");
        rows(was, "eeeeee", "Last");
        rows(is, "aa2211", "The last one");
        try {
            compare(was, is);
            show("CartForm");
            until("the list is laid out", () -> {
                Component e = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Changes");
                return e != null && e.getWidth() > 0;
            });
            List<Component> listed = entries();
            String all = text(named("Changes"));
            assertEquals(2, listed.size(), all);
            assertTrue(all.contains("CHANGED  7"), all);
            assertTrue(all.contains("6 x Label [RowTitle]"), all);
            assertTrue(all.contains("\"Row 0\", \"Row 1\", \"Row 2\", \"Row 3\" and 2 more"), all);
            assertTrue(all.contains("background: #eeeeee -> #aa2211"), all);
            until("the text has settled", () -> listed.get(0).getHeight() >= listed.get(0).getPreferredH());
            for (Component e : entries()) {
                isWhole(e);
            }
            assertTrue(!text(center()).contains("cannot be read"), text(center()));
            VisualizerToolsTest.shot("screens-rows");
            final String many = listed.get(text(listed.get(0)).contains("6 x") ? 0 : 1).getName()
                    .substring("Change ".length());
            VisualizerToolsTest.press((Button) named("Show " + many));
            until("the entry is marked", () -> "VizRowOn".equals(named("Change " + many).getUIID()));
            assertEquals(1, entries().stream().filter(e -> "VizRowOn".equals(e.getUIID())).count());
            VisualizerToolsTest.press((Button) named("Apart " + many));
            until("each has its own entry", () -> entries().size() == 7);
            for (Component e : entries()) {
                isWhole(e);
            }
            VisualizerToolsTest.press((Button) named("Approve " + many));
            until("one is approved", () -> reviewFile().split("\n").length == 1 && reviewFile().contains(many));
            until("that is on screen", () -> text(named("Changes")).contains("approved by"));
            assertEquals(7, entries().size(), "they stay apart: " + text(named("Changes")));
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    @Test
    void oneVerdictIsForEveryComponentOfTheEntry() throws Exception {
        // Not where the window reads pictures from.
        Path was = root.resolve("target/rows-before");
        Path is = root.resolve("target/rows-after");
        rows(was, "eeeeee", "Last");
        rows(is, "bb3322", "Last");
        try {
            compare(was, is);
            show("CartForm");
            until("the entry is there", () -> entries().size() == 1);
            assertTrue(text(center()).contains("The pictures of this comparison cannot be read"), text(center()));
            String id = entries().get(0).getName().substring("Change ".length());
            VisualizerToolsTest.press((Button) named("Approve " + id));
            until("all six are approved", () -> reviewFile().split("\n").length == 6);
            until("and so is the screen", () -> text(named("Changes")).contains("approved by"));
            assertEquals(1, entries().size(), "still one entry: " + text(named("Changes")));

            // Rejected after all, which says why. Without that it is not, and the window says so.
            pressLater((Button) named("Reject " + id));
            until("the reason is asked for", () -> dialog() != null);
            pressLater(onEdt(() -> button(dialog(), "Reject")));
            until("the window says that nothing was recorded", () -> {
                StringBuilder sb = new StringBuilder();
                collect(app.getCurrentCenter().getComponentForm(), sb);
                return dialog() == null && sb.indexOf("Not rejected: say what should be different") >= 0;
            });
            assertEquals(6, reviewFile().split("\n").length);
            pressLater((Button) named("Reject " + id));
            until("the reason is asked for", () -> dialog() != null);
            onEdt(() -> {
                assertEquals("Reject These 6 Changes", dialog().getTitle());
                ((TextArea) VisualizerToolsTest.findNamed(dialog(), "Reason")).setText("Too red");
                return null;
            });
            pressLater(onEdt(() -> button(dialog(), "Reject")));
            until("all six are rejected", () -> reviewFile().split("\n").length == 12);
            until("the reason is on screen", () -> text(named("Changes")).contains("Too red"));
            assertEquals(1, entries().size(), "still one entry: " + text(named("Changes")));
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    /// Does not wait for what it opens, which can be a box that waits for an answer.
    private static void pressLater(Button b) {
        CN.callSerially(() -> {
            b.pressed();
            b.released();
        });
    }

    /// The box that waits for an answer, which is a window of its own on a desktop.
    private static Window dialog() {
        for (Window w : Desktop.getInstance().getWindows()) {
            if (VisualizerToolsTest.findNamed(w, "Reason") != null) {
                return w;
            }
        }
        return null;
    }

    private static Button button(Container in, String text) {
        for (Component c : in) {
            Button b = c instanceof Container ? button((Container) c, text) : null;
            if (b != null || c instanceof Button && text.equals(((Button) c).getText())) {
                return b == null ? (Button) c : b;
            }
        }
        return null;
    }

    /// It has no picture, and is a change like any other to say yes or no to.
    @Test
    void aNewFormThatCannotBeShownIsDecidedOn() throws Exception {
        Path crashed = out.resolve("crashed");
        captures(crashed, "Total 12.00", "18794e", false);
        VisualizerToolsTest.write(crashed.resolve("screens.tsv"), "NewForm\tform\tcom.example.NewForm\t"
                + "java.lang.NullPointerException at com.example.NewForm.<init>(NewForm.java:9)\n");
        compareWith(crashed);
        try {
            show("NewForm");
            String all = text(center());
            assertTrue(all.contains("it cannot be shown") && all.contains("NewForm.java:9"), all);
            assertFalse(all.contains("ui-flows"), "no flow makes it work: " + all);
            VisualizerToolsTest.shot("screens-crash");
            VisualizerToolsTest.press((Button) named("Approve screen NewForm"));
            until("the approval is on screen", () -> {
                Component b = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Approve screen NewForm");
                return b != null && "Approved".equals(((Button) b).getText());
            });
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    /// The rest of the screen is there to look at, and says so instead of loading for ever.
    @Test
    void aPictureThatIsNoneDoesNotStopTheView() throws Exception {
        Path broken = out.resolve("broken");
        captures(broken, "Total 19.00", "18794e", false);
        compareWith(broken);
        for (Path picture : new Path[]{broken.resolve("phone-light/CartForm.png"),
            broken.resolve("phone-dark/CartForm.png")}) {
            VisualizerToolsTest.write(picture, "no picture at all");
        }
        try {
            show("CartForm");
            until("the picture before is there", () -> VisualizerToolsTest.findNamed(app.getCurrentCenter(),
                    "Screen comparison") != null);
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    /// Nothing is known to have changed. That is not the same as that nothing has.
    @Test
    void whatCouldNotBeComparedIsNotCalledUnchanged() throws Exception {
        Path other = out.resolve("lost");
        captures(other, "Total 12.00", "18794e", false);
        for (String variant : new String[]{"phone-light", "phone-dark"}) {
            Files.delete(other.resolve(variant).resolve("CartForm.tsv"));
            Files.delete(other.resolve(variant).resolve("CartForm.png"));
        }
        VisualizerToolsTest.write(other.resolve("screens.tsv"), "AboutForm\tform\tcom.example.AboutForm\tok\n"
                + "CartForm\tform\tcom.example.CartForm\tIllegalStateException: no connection\n");
        compareWith(other);
        try {
            show("");
            assertTrue(text(center()).contains("No change was found, and 1 screen could not be compared"),
                    text(center()));
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    /// A build in a terminal compared again behind the window. What its button would approve is
    /// another change by now, which nobody has looked at.
    @Test
    void theWindowApprovesOnlyWhatItShows() throws Exception {
        show("CartForm");
        Path other = out.resolve("other");
        captures(other, "Total: $15.00", "aa2211", true);
        compareWith(other);
        try {
            VisualizerToolsTest.press((Button) named("Approve screen CartForm"));
            until("the new result is on screen", () -> {
                StringBuilder sb = new StringBuilder();
                collect(app.getCurrentCenter(), sb);
                return sb.indexOf("$15.00") >= 0;
            });
            assertEquals("", reviewFile());
            VisualizerToolsTest.press((Button) named("Approve screen CartForm"));
            until("the approval is on screen", () -> {
                Component b = VisualizerToolsTest.findNamed(app.getCurrentCenter(), "Approve screen CartForm");
                return b != null && "Approved".equals(((Button) b).getText());
            });
        } finally {
            compareWith(out.resolve("current"));
        }
    }

    /// What became of changes the report does not have any more, in words.
    @Test
    void verdictsOnChangesThatAreGoneSayWhatTheyWere() throws Exception {
        String line = "{\"when\":\"2026-01-01T00:00:00Z\",\"by\":\"dana\",\"role\":\"person\",\"verdict\":\"rejected\","
                + "\"screen\":\"%1$s\",\"key\":\"com.example.%1$s\",\"source\":\"form\",\"reason\":\"no\","
                + "\"changes\":[{\"id\":\"%2$s\",\"prints\":"
                + "{\"phone-light\":\"1\"},\"what\":\"%3$s\"}]}\n";
        VisualizerToolsTest.write(root.resolve("ui-review.jsonl"), String.format(line, "CartForm", "00000001",
                "resized Button \\\"Pay\\\"") + String.format(line, "Elsewhere", "00000002", "moved Label"));
        show("");
        String all = text(center());
        assertTrue(all.contains("NO LONGER THERE") && all.contains("CartForm: resized Button \"Pay\""), all);
        assertTrue(all.contains("REJECTED, NOT CHECKED THIS TIME") && all.contains("Elsewhere: moved Label"), all);
    }

    @Test
    void anAssistantsRejectionShowsInTheWindow() throws Exception {
        show("CartForm");
        List<Map<String, Object>> changes = Data.maps(ask("ui screen CartForm"), "changes");
        String id = Data.s(changes.get(0), "id");
        String refused = Data.error(ask("ui verdict {\"verdict\":\"rejected\",\"target\":\"" + id + "\"}"));
        assertTrue(refused != null && refused.contains("reason"), refused);
        String posing = Data.error(ask("ui verdict {\"verdict\":\"approved\",\"target\":\"" + id
                + "\",\"role\":\"person\"}"));
        assertTrue(posing != null && posing.contains("recorded as an agent's"), posing);
        String spaced = Data.error(ask("ui   verdict {\"verdict\":\"approved\",\"target\":\"" + id
                + "\",\"role\":\"person\"}"));
        assertTrue(spaced != null && spaced.contains("recorded as an agent's"), spaced);
        // The engine's parser reads what this one does not, so it must not get to see it as it was written.
        for (String loose : new String[]{"{'verdict':'approved','target':'" + id + "','role':'person'}",
            "{verdict:approved,target:" + id + ",role:person}"}) {
            assertNotNull(Data.error(ask("ui verdict " + loose)), loose);
            assertEquals("", reviewFile(), loose);
        }
        assertNull(Data.error(ask("ui verdict {\"verdict\":\"rejected\",\"target\":\"" + id
                + "\",\"reason\":\"keep the old wording\",\"by\":\"helper\",\"role\":\"agent\"}")));
        until("the rejection is on screen", () -> {
            StringBuilder sb = new StringBuilder();
            collect(app.getCurrentCenter(), sb);
            return sb.indexOf("rejected by helper (agent): keep the old wording") >= 0;
        });
    }

    @Test
    void refusesWhatTheReportHasNoBusinessNaming() throws Exception {
        LocalModelService service = new LocalModelService(root.toString(), "HEAD");
        assertTrue(service.picture(out.resolve("current/phone-light/CartForm.png").toString()).length > 0);
        for (Path p : new Path[]{root.resolve("pom.xml"), out.resolve("../../pom.xml")}) {
            try {
                service.picture(p.toString());
            } catch (IOException expected) {
                continue;
            }
            throw new AssertionError(p + " was read as a picture");
        }
        assertNotNull(Data.error(ask("ui run")), "a build is not something a tool call waits for");
        assertFalse(new LocalModelService(root.resolve("src").toString(), null).hasScreens());
    }
}
