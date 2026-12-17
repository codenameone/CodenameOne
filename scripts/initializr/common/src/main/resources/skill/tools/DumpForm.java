/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
import com.codename1.impl.javase.JavaSEPort;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.Style;

import javax.swing.JFrame;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/// Boots a Codename One app as a DESKTOP app (no phone skin, desktop px/mm) and
/// prints a flat, machine-readable model of the current Form to stdout. This is
/// the capture step for the form-analysis tools - it lets an agent "see" a screen
/// without vision and feed it to DescribeForm / AlignmentCheck / GuiLint.
///
/// Why desktop mode: the simulator's phone skins are high-DPI, so `mm`-sized
/// chrome is blown up and the responsive layout never reaches its wide form. The
/// Initializr (and most CN1 web/desktop UIs) ship as desktop/web apps, so this
/// mirrors the generated desktop-app stub: `Display.init(JFrame contentPane)`
/// with no skin and `setDefaultPixelMilliRatio(screenDPI/25.4 * retina)`.
///
/// Usage (run with the project + Codename One jars on the classpath):
///
///     CP="common/target/classes:$(mvn -q -pl common dependency:build-classpath \
///           -Dmdep.outputFile=/dev/stdout | tail -1)"
///     # Gradle: CP="$(./gradlew -q printSimulatorClasspath)" -- the task is in tools/README.md
///     java -cp "$CP" tools/DumpForm.java com.example.myapp.MyApp > target/form-model.tsv
///     # then analyse it:
///     java tools/DescribeForm.java   target/form-model.tsv
///     java tools/AlignmentCheck.java target/form-model.tsv
///     java tools/GuiLint.java        target/form-model.tsv
///
/// Options:
///     --width N    content width in px  (default 1180)
///     --height N   content height in px (default 800)
///     --ppmm N     pixels per millimetre (default: this screen's); fix it for
///                  shots that must match across machines -- `tools/UiShots.java`
///                  passes 6.0 for a phone and 3.78 (96 dpi) for a desktop
///     --dark       boot in dark mode
///     --png FILE   also save a screenshot of the form
///     --forms A,B  after the app starts, show each of these Form classes (public
///                  no-arg constructor) in turn; with --shots-dir each one is
///                  written as <dir>/<SimpleName>.tsv and .png (the start form as
///                  _start); a form whose constructor throws is reported and skipped
///     --shots-dir DIR
///     --uiids-out FILE  write every UIID the loaded theme defines, one per line
///                  (the input of `tools/UiLint.java --theme-uiids`)
///     --tour CLASS a screen tour, for screens that are not Form subclasses (an
///                  editor opened from a file, a dialog, a panel): a public class
///                  with a no-arg constructor implementing `java.util.Iterator<String>`,
///                  on the same class path. Each `next()` runs on the EDT, puts
///                  one screen up and returns its name; DumpForm waits for the
///                  screen to stop changing and writes `<dir>/<name>.png` and `.tsv`
///                  (needs --shots-dir). A step that returns null is not
///                  captured: use one to close the last step's dialog before
///                  the next opens. `next()` must not block: show a modal
///                  dialog with `callSerially`. A step that throws is reported
///                  and skipped.
///
/// Every run starts from a fresh, empty app home (storage, preferences), deleted
/// on exit, so one run's state never reaches the next, and dark mode is set the
/// way the operating system would set it: an app that follows the system shows
/// dark, one the person set to light stays light.
///
/// Output format (TAB-delimited, one `C` line per component, depth gives the tree):
///     # cn1-form-model v1
///     DISPLAY <w> <h>
///     C <depth> <class> <uiid> <x> <y> <w> <h> <sx> <sy> <svis> <opaque> <bg> <bgAlpha> <border> <imgBorder> <layout> <name> <text>
///   where sx/sy/svis/opaque/imgBorder are 0/1, bg is hex, bgAlpha is 0..255,
///   x/y are ABSOLUTE coordinates, and <text> (last field) is sanitised of tabs.
///
/// Exit codes: 0 dumped, 2 usage / boot error.
public class DumpForm {
    public static void main(String[] args) throws Exception {
        String mainClass = null;
        String outPath = "cn1-form-model.tsv";
        String png = null, shotsDir = null, uiidsOut = null;
        List<String> forms = new ArrayList<>();
        String tour = null;
        int w = 1180, h = 800;
        double ppmm = -1;
        boolean dark = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--width":  w = Integer.parseInt(args[++i]); break;
                case "--height": h = Integer.parseInt(args[++i]); break;
                case "--ppmm":   ppmm = Double.parseDouble(args[++i]); break;
                case "--out":    outPath = args[++i]; break;
                case "--png":    png = args[++i]; break;
                case "--shots-dir": shotsDir = args[++i]; break;
                case "--uiids-out": uiidsOut = args[++i]; break;
                case "--forms":
                    for (String f : args[++i].split(",")) if (!f.trim().isEmpty()) forms.add(f.trim());
                    break;
                case "--dark":   dark = true; break;
                case "--tour":   tour = args[++i]; break;
                default:
                    if (args[i].startsWith("--")) { usage(); return; }
                    mainClass = args[i];
            }
        }
        if (mainClass == null) { usage(); return; }

        JavaSEPort.blockMonitors();
        // a fresh home per run: the previous size's or mode's preferences (an app's
        // appearance setting, a banner already dismissed) must not reach this one
        final String home = ".cn1-dumpform" + java.io.File.separator + "run-" + ProcessHandle.current().pid();
        JavaSEPort.setAppHomeDir(home);
        Runtime.getRuntime().addShutdownHook(new Thread(() ->
                deleteTree(Paths.get(System.getProperty("user.home"), home))));
        JavaSEPort.setUseNativeInput(true);
        JavaSEPort.setShowEDTViolationStacks(false);
        JavaSEPort.setShowEDTWarnings(false);
        JavaSEPort.setFontFaces("Arial", "SansSerif", "Monospaced");

        JFrame frm = new JFrame("DumpForm");
        Toolkit tk = Toolkit.getDefaultToolkit();
        JavaSEPort.setDefaultPixelMilliRatio(ppmm > 0 ? ppmm
                : tk.getScreenResolution() / 25.4 * JavaSEPort.getRetinaScale());
        frm.getContentPane().setPreferredSize(new Dimension(w, h));
        frm.pack();
        Display.init(frm.getContentPane());
        forceSystemAppearance(dark);

        final String mc = mainClass;
        final int fw = w, fh = h;
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                Object app = Class.forName(mc).getDeclaredConstructor().newInstance();
                if (app instanceof Lifecycle) {
                    Lifecycle lc = (Lifecycle) app;
                    lc.init(null);
                    lc.runApp();
                } else {
                    // Legacy main with init(Object)/start() reflection.
                    try { app.getClass().getMethod("init", Object.class).invoke(app, new Object[]{null}); } catch (NoSuchMethodException ignore) { }
                    app.getClass().getMethod("start").invoke(app);
                }
            } catch (Throwable t) {
                System.err.println("[DumpForm] failed to start " + mc + ": " + t);
                t.printStackTrace();
            }
        });
        settle();
        settleStill(fw, fh);

        if (uiidsOut != null) {
            final StringBuilder ids = new StringBuilder();
            Display.getInstance().callSeriallyAndWait(() -> {
                TreeSet<String> set = new TreeSet<>();
                java.util.Map<?, ?> props;
                try {
                    // package-private in UIManager; this is a desktop tool, reflection is fine
                    java.lang.reflect.Method m = UIManager.class.getDeclaredMethod("getThemeProps");
                    m.setAccessible(true);
                    props = (java.util.Map<?, ?>) m.invoke(UIManager.getInstance());
                } catch (ReflectiveOperationException ex) {
                    System.err.println("[DumpForm] cannot read the theme: " + ex);
                    return;
                }
                for (Object key : props.keySet()) {
                    String k = String.valueOf(key);
                    if (k.startsWith("@")) continue;               // theme constants
                    int dot = k.indexOf('.');
                    if (dot <= 0) continue;
                    String id = k.substring(0, dot);
                    int hash = id.indexOf('#');                  // sel#, press#, dis#, Dark... prefixes
                    if (hash >= 0) id = id.substring(hash + 1);
                    if (!id.isEmpty()) set.add(id);
                }
                for (String id : set) ids.append(id).append('\n');
            });
            write(Paths.get(uiidsOut), ids.toString());
        }

        String model = capture(fw, fh, png);
        if (model == null) System.err.println("[DumpForm] no current form after start");
        else if (shotsDir == null) write(Paths.get(outPath), model);
        if (shotsDir != null) {
            Path dir = Paths.get(shotsDir);
            if (model != null) {
                write(dir.resolve("_start.tsv"), model);
                capture(fw, fh, dir.resolve("_start.png").toString());
            }
            for (String fc : forms) {
                final Throwable[] err = new Throwable[1];
                Display.getInstance().callSeriallyAndWait(() -> {
                    try {
                        Form f = (Form) Class.forName(fc).getDeclaredConstructor().newInstance();
                        f.show();
                    } catch (Throwable t) {
                        err[0] = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null
                                ? t.getCause() : t;
                    }
                });
                if (err[0] != null) {
                    System.err.println("[DumpForm] SKIPPED " + fc + ": " + err[0]);
                    write(dir.resolve(screenName(fc, forms) + ".error.txt"), String.valueOf(err[0]) + "\n");
                    continue;
                }
                settleStill(fw, fh);
                String m = capture(fw, fh, dir.resolve(screenName(fc, forms) + ".png").toString());
                if (m != null) write(dir.resolve(screenName(fc, forms) + ".tsv"), m);
            }
            if (tour != null) runTour(tour, dir, fw, fh);
        }
        System.exit(0);
    }

    /// Makes the platform report dark (or light) mode, the way the OS setting would.
    /// `Display.setDarkMode` alone is an app-level override: an app with an
    /// appearance preference of "follow the system" calls `setDarkMode(null)` while
    /// it starts, which clears the override and the shot comes out light. Setting the
    /// port's own value survives that, while an app the user set to always light or
    /// always dark still shows its choice, as it would on a device.
    private static void forceSystemAppearance(boolean dark) {
        Boolean value = dark ? Boolean.TRUE : Boolean.FALSE;
        try {
            // a desktop tool: reflection on the port is fine here
            java.lang.reflect.Field implField = Display.class.getDeclaredField("impl");
            implField.setAccessible(true);
            Object impl = implField.get(Display.getInstance());
            java.lang.reflect.Field f = JavaSEPort.class.getDeclaredField("darkMode");
            f.setAccessible(true);
            f.set(impl, value);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            System.err.println("[DumpForm] cannot set the platform appearance, using the app override: " + ex);
        }
        Display.getInstance().setDarkMode(value);
    }

    /// Walks a `--tour` class: each step puts a screen up, then it is captured once
    /// it has stopped changing.
    @SuppressWarnings("unchecked")
    private static void runTour(String cls, Path dir, int fw, int fh) throws Exception {
        final java.util.Iterator<String>[] it = new java.util.Iterator[1];
        final Throwable[] err = new Throwable[1];
        edt(() -> {
            try {
                it[0] = (java.util.Iterator<String>) Class.forName(cls).getDeclaredConstructor().newInstance();
            } catch (Throwable t) {
                err[0] = t;
            }
        });
        if (it[0] == null) {
            System.err.println("[DumpForm] cannot start the tour " + cls + ": " + err[0]);
            write(dir.resolve("_tour.error.txt"), String.valueOf(err[0]) + "\n");
            return;
        }
        int step = 0;
        StringBuilder order = new StringBuilder();
        while (true) {
            final boolean[] more = new boolean[1];
            final String[] name = new String[1];
            err[0] = null;
            edt(() -> {
                try {
                    more[0] = it[0].hasNext();
                    if (more[0]) name[0] = it[0].next();
                } catch (Throwable t) {
                    err[0] = t;
                }
            });
            step++;
            if (err[0] != null) {
                String n = "tour-step-" + step;
                System.err.println("[DumpForm] SKIPPED " + n + ": " + err[0]);
                err[0].printStackTrace();
                write(dir.resolve(n + ".error.txt"), String.valueOf(err[0]) + "\n");
                continue;
            }
            if (!more[0]) {
                // the screens in tour order, for UiShots' contact sheet
                write(dir.resolve("_tour.txt"), order.toString());
                return;
            }
            if (name[0] == null) {
                // a housekeeping step (closing a dialog): let it run, capture nothing
                settle();
                continue;
            }
            String n = name[0].replaceAll("[^A-Za-z0-9_.-]", "_");
            order.append(n).append('\n');
            settle();
            settleStill(fw, fh);
            String m = capture(fw, fh, dir.resolve(n + ".png").toString());
            if (m != null) write(dir.resolve(n + ".tsv"), m);
        }
    }

    /// Waits until two paints in a row are identical, so a shot never catches a
    /// transition or an animation half way; gives up after about six seconds (a
    /// blinking caret, an endless spinner) and says so.
    private static void settleStill(int fw, int fh) throws InterruptedException {
        int[] last = null;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(200);
            final int[][] px = new int[1][];
            edt(() -> {
                Form f = Display.getInstance().getCurrent();
                if (f == null) return;
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(fw, fh, 0xff000000);
                f.paintComponent(img.getGraphics(), true);
                px[0] = img.getRGB();
            });
            if (px[0] != null && last != null && java.util.Arrays.equals(px[0], last)) return;
            last = px[0];
        }
        System.err.println("[DumpForm] the screen kept changing for 6s; captured as it was");
    }

    /// Runs on the EDT and waits for it, but never longer than 20 seconds: an app that
    /// stops serving the EDT queue must fail the screen, not hang the whole run.
    private static void edt(Runnable r) throws InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Display.getInstance().callSerially(() -> {
            try {
                r.run();
            } finally {
                done.countDown();
            }
        });
        if (!done.await(20, java.util.concurrent.TimeUnit.SECONDS)) {
            System.err.println("[DumpForm] the EDT did not run a call within 20s; going on without it");
        }
    }

    private static void deleteTree(Path root) {
        if (!Files.exists(root)) return;
        try (java.util.stream.Stream<Path> st = Files.walk(root)) {
            st.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (java.io.IOException ignore) {
            // a temp directory left behind is harmless
        }
    }

    /// Lets queued callSerially work, network-free timers and the show
    /// transition run before a capture.
    private static void settle() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            edt(() -> { });
            Thread.sleep(250);
        }
    }

    /// Lays the current form out at the content size, optionally saves a PNG of it,
    /// and returns its model (null when there is no current form).
    private static String capture(int fw, int fh, String pngPath) throws Exception {
        final StringBuilder out = new StringBuilder();
        final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
        edt(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f == null) return;
            f.setX(0); f.setY(0); f.setWidth(fw); f.setHeight(fh);
            f.revalidate();
            f.layoutContainer();
            out.append("# cn1-form-model v1\n");
            out.append("DISPLAY\t").append(fw).append('\t').append(fh).append('\n');
            dump(f, 0, out);
            if (pngPath != null) {
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(fw, fh, 0xff000000);
                f.paintComponent(img.getGraphics(), true);
                shot[0] = (java.awt.image.BufferedImage) img.getImage();
            }
        });
        if (out.length() == 0) return null;
        if (pngPath != null && shot[0] != null) {
            Path p = Paths.get(pngPath);
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            javax.imageio.ImageIO.write(shot[0], "png", p.toFile());
            System.err.println("[DumpForm] wrote " + p.toAbsolutePath());
        }
        return out.toString();
    }

    // The model goes to a FILE, not stdout: the CN1 boot logs to stdout, which
    // would otherwise corrupt the model. Logs are noise; the file is the result.
    private static void write(Path outFile, String text) throws java.io.IOException {
        Path parent = outFile.getParent();
        if (parent != null && !Files.isDirectory(parent)) Files.createDirectories(parent);
        Files.writeString(outFile, text);
        System.err.println("[DumpForm] wrote " + outFile.toAbsolutePath() + " ("
                + (text.isEmpty() ? 0 : text.split("\n").length) + " lines)");
    }

    /// The file name of a screen; UiShots.screenName computes the same. The simple
    /// name, unless another listed form shares it (two packages), then the full name.
    private static String screenName(String cls, java.util.List<String> all) {
        String simple = cls.substring(cls.lastIndexOf('.') + 1);
        int same = 0;
        for (String o : all) if (o.substring(o.lastIndexOf('.') + 1).equals(simple)) same++;
        return (same > 1 ? cls.replace('.', '_') : simple).replace('$', '_');
    }

    private static void dump(Component c, int depth, StringBuilder out) {
        // the model is what is on screen: a component hidden or made invisible (a toolbar
        // tool collapsed into an overflow menu, details behind "Show details") is not, and
        // listing it made GuiLint report its deliberate 0x0 size as a clipped label
        if (depth > 0 && (!c.isVisible() || c.isHidden())) {
            return;
        }
        Style s = c.getStyle();
        Border b = s.getBorder();
        String[] bt = borderType(b);
        String layout = "-";
        if (c instanceof Container && ((Container) c).getLayout() != null) {
            layout = ((Container) c).getLayout().getClass().getSimpleName();
            if (((Container) c).getLayout() instanceof BoxLayout) {
                int axis = ((BoxLayout) ((Container) c).getLayout()).getAxis();
                layout += (axis == BoxLayout.X_AXIS || axis == BoxLayout.X_AXIS_NO_GROW) ? "-X" : "-Y";
            }
        }
        out.append("C\t").append(depth)
           .append('\t').append(c.getClass().getSimpleName())
           .append('\t').append(nz(c.getUIID()))
           .append('\t').append(c.getAbsoluteX())
           .append('\t').append(c.getAbsoluteY())
           .append('\t').append(c.getWidth())
           .append('\t').append(c.getHeight())
           .append('\t').append(c.isScrollableX() ? 1 : 0)
           .append('\t').append(c.isScrollableY() ? 1 : 0)
           .append('\t').append(c.isScrollVisible() ? 1 : 0)
           .append('\t').append(s.getBgTransparency() == (byte) 0xff || (s.getBgTransparency() & 0xff) == 255 ? 1 : 0)
           .append('\t').append(hex(s.getBgColor()))
           .append('\t').append(s.getBgTransparency() & 0xff)
           .append('\t').append(bt[0])
           .append('\t').append(bt[1])
           .append('\t').append(layout)
           .append('\t').append(nz(c.getName()))
           .append('\t').append(text(c))
           .append('\n');
        if (c instanceof Container) {
            Container cnt = (Container) c;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                dump(cnt.getComponentAt(i), depth + 1, out);
            }
        }
    }

    /// Returns {borderTypeName, isImage("1"/"0")}.
    private static String[] borderType(Border b) {
        if (b == null) return new String[]{"none", "0"};
        String cls = b.getClass().getSimpleName();
        if (!"Border".equals(cls)) {
            // RoundBorder / RoundRectBorder / custom - vector, not image.
            return new String[]{cls, "0"};
        }
        try {
            if (b.isEmptyBorder()) return new String[]{"empty", "0"};
        } catch (Throwable ignore) { }
        // Base Border: read the private int 'type' and compare to the IMAGE_* ids.
        try {
            Field tf = Border.class.getDeclaredField("type");
            tf.setAccessible(true);
            int type = tf.getInt(b);
            for (String name : new String[]{"TYPE_IMAGE", "TYPE_IMAGE_SCALED",
                    "TYPE_IMAGE_HORIZONTAL", "TYPE_IMAGE_VERTICAL"}) {
                Field cf = Border.class.getDeclaredField(name);
                cf.setAccessible(true);
                if (cf.getInt(null) == type) return new String[]{"image", "1"};
            }
        } catch (Throwable ignore) { }
        return new String[]{"line", "0"};
    }

    private static String text(Component c) {
        String t = null;
        if (c instanceof Button) t = ((Button) c).getText();
        else if (c instanceof Label) t = ((Label) c).getText();
        else if (c instanceof TextArea) t = ((TextArea) c).getText();
        if (t == null) return "";
        return t.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static String hex(int rgb) {
        return String.format("%06x", rgb & 0xffffff);
    }

    private static String nz(String s) {
        return (s == null || s.isEmpty()) ? "-" : s.replace('\t', ' ');
    }

    private static void usage() {
        System.err.println("Usage: java -cp <project-cp> tools/DumpForm.java <MainClass> [--width N] [--height N] [--ppmm N]"
                + " [--dark] [--out FILE] [--png FILE] [--forms A,B --shots-dir DIR] [--tour CLASS] [--uiids-out FILE]");
        System.exit(2);
    }
}
