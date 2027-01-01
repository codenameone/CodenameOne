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
import com.codename1.components.ImageViewer;
import com.codename1.components.Switch;
import com.codename1.impl.javase.JavaSEPort;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.Painter;
import com.codename1.ui.Slider;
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
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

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
///     --platform   ios or android: run as on a device of that platform, with the native
///                  theme the simulator installs for this project; a desktop app without it
///     --png FILE   also save a screenshot of the form
///     --forms A,B  after the app starts, show each of these Form classes (public
///                  no-arg constructor) in turn; with --shots-dir each one is
///                  written as <dir>/<SimpleName>.tsv and .png (the start form as
///                  _start); a form whose constructor throws is reported and skipped
///     --shots-dir DIR
///     --names A,B  all the form classes of this set of shots, when --forms is only some of
///                  them: two of the same simple name are written under their full names
///     --flow FILE  after the app starts, play the steps of this file and write a
///                  .tsv and .png into --shots-dir at each `shot` (see below)
///     --stable     for shots that are compared with another run's: animation time
///                  is frozen and stepped, and storage starts empty and is deleted,
///                  what is in SecureStorage and the simulator's own settings too
///     --no-films   play the `film` steps of a flow and keep only the screen each ends on
///     --transitions  with --stable: film how each of --forms comes up as well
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
///                  as `tour-step-<n>.error.txt` and skipped; the names, in order,
///                  go to `<dir>/_tour.txt`, with a last line `*` once the tour ends. A tour's run also
///                  waits for the start screen and each form to stop changing,
///                  and leaves hidden components out of its models.
///
/// A run with --tour or --stable starts from a fresh, empty app home (storage,
/// preferences), deleted on exit, so one run's state never reaches the next; the
/// others share one. Dark mode is set the way the operating system would set it:
/// an app that follows the system shows dark, one the person set to light stays
/// light.
///
/// Output format (TAB-delimited, one `C` line per component, depth gives the tree):
///     # cn1-form-model v1
///     DISPLAY <w> <h>
///     TIME <when it was captured, in milliseconds>
///     C <depth> <class> <uiid> <x> <y> <w> <h> <sx> <sy> <svis> <opaque> <bg> <bgAlpha> <border> <imgBorder> <layout> <name> <text>
///     S <fullClass> <fg> <font> <padding> <margin> <align> <opacity> <decoration> <state> <icon> <drawnBorder> <drawnBg> <value> <hint>
///   where sx/sy/svis/opaque/imgBorder are 0/1, bg is hex, bgAlpha is 0..255,
///   x/y are ABSOLUTE coordinates, and <text> (last field) is sanitised of tabs.
///   An S line follows the C line it describes: padding and margin are
///   top,right,bottom,left in pixels, state is `disabled`, `selected` or `-`, icon is
///   <w>x<h>:<checksum>, the next two are checksums of what the border and the background
///   draw (`-` for nothing but a plain colour), and value is a slider's progress, `on` or
///   `off` for a switch, and `invisible` for anything that is not shown, made
///   invisible or hidden. The hint is that of a field
///   without text, sanitised as the text is. Readers that want only the
///   geometry skip it. The simulator writes the same lines (`FormModelWriter` in the JavaSE port, `sim_screen_capture`);
///   the two are held equal by a test. This tool keeps its own copy because it also
///   has to run against the older releases a base revision can be built with.
///
/// A flow file has one step a line; `#` starts a comment:
///     form com.example.CartForm      show this form class
///     tap Add to cart                tap the control with this name, text or label
///     type Email = me@example.com    replace the text of a field
///     back                           the form's back command
///     wait 500                       real milliseconds, for work off the EDT
///     settle                         run animations to rest (tap and type already do)
///     ignore Last updated            leave this control out of later comparisons
///     shot Cart                      capture the screen as <flow file>.Cart
///     film Added = tap Add to cart   film what this tap, type, back or form starts, with --stable, and
///                                    capture the screen it ends on, as <flow file>.Added
///   A step that finds nothing stops the flow; the shots it did not reach get an
///   <name>.error.txt that says which step failed and what was on screen.
///
/// Exit codes: 0 dumped, 2 usage / boot error.
public class DumpForm {
    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable t) {
            // The EDT keeps the JVM alive, so a failure that only left main would hang the caller.
            t.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        String mainClass = null;
        String outPath = "cn1-form-model.tsv";
        String png = null, shotsDir = null, uiidsOut = null, flow = null, tour = null;
        boolean stable = false, transitions = false;
        List<String> forms = new ArrayList<>(), named = null;
        int w = 1180, h = 800;
        double ppmm = -1;
        boolean dark = false;
        String platform = "";
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--width":  w = Integer.parseInt(args[++i]); break;
                case "--height": h = Integer.parseInt(args[++i]); break;
                case "--ppmm":   ppmm = Double.parseDouble(args[++i]); break;
                case "--out":    outPath = args[++i]; break;
                case "--png":    png = args[++i]; break;
                case "--shots-dir": shotsDir = args[++i]; break;
                case "--uiids-out": uiidsOut = args[++i]; break;
                case "--flow": flow = args[++i]; break;
                case "--stable": stable = true; break;
                case "--no-films": films = false; break;
                case "--transitions": transitions = true; break;
                case "--forms":
                    for (String f : args[++i].split(",")) if (!f.trim().isEmpty()) forms.add(f.trim());
                    break;
                case "--names": named = java.util.Arrays.asList(args[++i].split(",")); break;
                case "--dark":   dark = true; break;
                case "--platform": platform = args[++i]; break;
                case "--tour":   tour = args[++i]; break;
                // UiShots: the names of its flows' shots, which processes of their own write here
                case "--taken":
                    for (String n : args[++i].split("/")) SHOT.add(n.toLowerCase(java.util.Locale.ROOT));
                    break;
                default:
                    if (args[i].startsWith("--")) { usage(); return; }
                    mainClass = args[i];
            }
        }
        appPackage = mainClass == null || mainClass.indexOf('.') < 0 ? "" : mainClass.substring(0, mainClass.lastIndexOf('.') + 1);
        if (mainClass == null || (flow != null || tour != null) && shotsDir == null) { usage(); return; }

        // Before anything reads a preference: which ones there are is settled by the first that does.
        // A tour's stay its own as well; its clock runs.
        if (stable || tour != null) {
            System.setProperty("java.util.prefs.PreferencesFactory", OwnPreferences.class.getName());
            // Run as a source file, this class is in a loader that only this makes known to the JDK.
            Thread.currentThread().setContextClassLoader(DumpForm.class.getClassLoader());
        }
        JavaSEPort.blockMonitors();
        // The port takes a directory name under the user's home. A stable run gets one of
        // its own, so what an earlier run stored cannot change this one's screens. So does a
        // tour's: what a tour leaves set (an appearance, a banner dismissed) must not reach
        // the run of the next size or mode.
        tourRun = tour != null;
        boolean ownHome = stable || tourRun;
        String appHome = ownHome ? ".cn1-dumpform-" + ProcessHandle.current().pid() : ".cn1-dumpform";
        JavaSEPort.setAppHomeDir(appHome);
        if (ownHome) {
            home = Paths.get(System.getProperty("user.home"), appHome);
            deleteTree(home);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteTree(home)));
        }
        if (stable) clock = clock();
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
        if (!platform.isEmpty()) device(platform.startsWith("and") ? "and" : platform, w, h, ppmm);
        Display.init(frm.getContentPane());
        Display.getInstance().setDarkMode(dark ? Boolean.TRUE : Boolean.FALSE);
        systemLook(dark);

        final String mc = mainClass;
        final int fw = w, fh = h;
        watch(shotsDir == null ? null : Paths.get(shotsDir));
        working("_start", 0);
        final java.util.concurrent.CountDownLatch through = new java.util.concurrent.CountDownLatch(1);
        boolean back = onEdt(() -> {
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
                if (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null) t = t.getCause();
                notStarted = "the application failed to start: " + t;
            } finally {
                through.countDown();
            }
        });
        // It waits with invokeAndBlock. For something it loads, what it shows meanwhile is not what it starts
        // with; for the user, who has to sign in before start() goes on, it is. The watchdog ends this when there is
        // nothing to see at all.
        long end = System.currentTimeMillis() + 40_000;
        while (!back && !through.await(200, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            step();
            java.util.Set<Component> usable = controls();
            back = usable != null && (!usable.isEmpty()
                    || Display.getInstance().getCurrent() != null && System.currentTimeMillis() > end);
        }
        settle();
        if (tourRun) settleStill();

        if (flow != null) {
            playFlow(Paths.get(flow), Paths.get(shotsDir), fw, fh);
            System.exit(0);
        }

        if (uiidsOut != null) {
            final StringBuilder ids = new StringBuilder();
            onEdtOrFail(() -> {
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

        if (shotsDir == null) {
            String model = capture(fw, fh, png);
            if (model == null) System.err.println("[DumpForm] no current form after start");
            else write(Paths.get(outPath), model);
        } else {
            Path dir = Paths.get(shotsDir);
            shoot(dir, "_start", fw, fh, "");
            for (String fc : forms) {
                String name = screenName(fc, named == null ? forms : named);
                working(name, 0);
                Throwable err;
                if (transitions && films && clock != null) {
                    final Throwable[] threw = new Throwable[1];
                    String problem = film(dir, name, shower(fc, threw), fc);
                    err = threw[0] != null || problem == null ? threw[0] : new IllegalStateException(problem);
                } else {
                    err = showForm(fc);
                }
                if (err != null) {
                    boolean late = LATE.equals(err.getMessage());
                    System.err.println("[DumpForm] SKIPPED " + fc + ": " + err);
                    write(dir.resolve(name + ".error.txt"), (late ? LATE + whereTheEdtIs() : err) + "\n");
                    if (late && named != null) {
                        // It can still show itself over the next one. UiShots, which gave the names,
                        // starts another process for those that are left.
                        if (home != null) deleteTree(home);
                        Runtime.getRuntime().halt(3);
                    }
                    continue;
                }
                settle();
                // A tour's run waits for every screen's paint to hold still, as for the tour's own.
                if (tourRun) settleStill();
                shoot(dir, name, fw, fh, "");
            }
            if (tour != null) runTour(tour, dir, fw, fh);
        }
        System.exit(0);
    }

    // ------------------------------------------------------------ tours
    /// Walks a `--tour` class: each step puts a screen up, which is captured once its paint holds
    /// still. A step that throws is written as `tour-step-<n>.error.txt` and the tour goes on; one
    /// that gets stuck is ended by the watchdog under the same name. The names of the screens, in
    /// tour order, go to `_tour.txt` as they are reached, for UiShots' contact sheets, and
    /// a last line `*` once the tour ends: the watchdog can end the process before that.
    private static void runTour(String cls, Path dir, int fw, int fh) throws Exception {
        working("_tour", 0);
        final Object[] made = new Object[1];
        final Throwable[] err = new Throwable[1];
        onEdt(() -> {
            try {
                made[0] = Class.forName(cls).getDeclaredConstructor().newInstance();
            } catch (Throwable t) {
                err[0] = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null
                        ? t.getCause() : t;
            }
        });
        if (!(made[0] instanceof java.util.Iterator)) {
            String why = made[0] != null ? cls + " is not a java.util.Iterator"
                    : err[0] != null ? String.valueOf(err[0]) : "its constructor did not come back in 20 seconds";
            System.err.println("[DumpForm] cannot start the tour " + cls + ": " + why);
            write(dir.resolve("_tour.error.txt"), why + "\n");
            return;
        }
        final java.util.Iterator<?> it = (java.util.Iterator<?>) made[0];
        StringBuilder order = new StringBuilder();
        int failures = 0;   // of next(), in a row
        for (int step = 1; ; step++) {
            String at = "tour-step-" + step;
            // Every step has the watchdog's time of its own: a whole tour takes longer than one screen.
            working(at, 0);
            final Object[] next = new Object[1];
            // what the step got to: null while it has not come back
            final java.util.concurrent.atomic.AtomicReference<String> reached =
                    new java.util.concurrent.atomic.AtomicReference<>();
            err[0] = null;
            boolean back = onEdt(() -> {
                String asking = "hasNext";
                try {
                    if (!it.hasNext()) {
                        reached.set("end");
                        return;
                    }
                    asking = "next";
                    next[0] = it.next();
                    reached.set("shown");
                } catch (Throwable t) {
                    err[0] = t;
                    reached.set(asking);
                }
            });
            String r = reached.get();
            if (r == null || r.equals("hasNext")) {
                // Nothing after this step can run: next() still holds the EDT (a modal dialog shown
                // with show(), not from callSerially), or the iterator cannot say whether there is
                // more, and asking again would ask forever.
                String why = r != null ? "hasNext() threw " + err[0]
                        : back ? "next() opened a modal dialog itself, and it holds next() until it closes;"
                                + " show it from callSerially"
                        : "the step did not come back in 20 seconds" + whereTheEdtIs();
                System.err.println("[DumpForm] the tour stopped at " + at + ": " + why);
                write(dir.resolve(at + ".error.txt"), why + "\n");
                break;
            }
            if (r.equals("next")) {
                System.err.println("[DumpForm] SKIPPED " + at + ": " + err[0]);
                err[0].printStackTrace();
                write(dir.resolve(at + ".error.txt"), err[0] + "\n");
                // one that throws before it moves on would throw forever
                if (++failures == 3) break;
                continue;
            }
            if (r.equals("end")) break;
            failures = 0;
            if (next[0] == null) {
                // a step that is not captured (closing the last one's dialog): let it run
                settle();
                continue;
            }
            String n = String.valueOf(next[0]).replaceAll("[^A-Za-z0-9_.-]", "_");
            if (SHOT.contains(n.toLowerCase(java.util.Locale.ROOT))) {
                String why = "the name " + next[0] + " is taken: another screen is in " + n + ".png";
                System.err.println("[DumpForm] SKIPPED " + at + ": " + why);
                write(dir.resolve(at + ".error.txt"), why + "\n");
                continue;
            }
            order.append(n).append('\n');
            write(dir.resolve("_tour.txt"), order.toString());
            working(n, 0);
            settle();
            settleStill();
            shoot(dir, n, fw, fh, "");
        }
        write(dir.resolve("_tour.txt"), order.append("*\n").toString());
    }

    /// On a tour's run: waits until two paints in a row are the same, so a shot never catches a
    /// transition or an animation half way; gives up after about six seconds (a blinking caret,
    /// an endless spinner) and says so.
    private static void settleStill() throws InterruptedException {
        long last = look();
        for (int i = 0; i < 30; i++) {
            Thread.sleep(200);
            long seen = look();
            if (seen == last) return;
            last = seen;
        }
        System.err.println("[DumpForm] the screen kept changing for 6s; captured as it was");
    }

    /// `--platform ios|android`: has the port answer as a phone or tablet of that platform, with
    /// the native theme a simulator skin of it would install for this project's build hints.
    /// Without it the application runs as a desktop one, which is what it believes it is.
    private static void device(String platform, int w, int h, double ppmm) {
        // A phone's short side is under 90 mm and the smallest tablet's over 110.
        final boolean tablet = ppmm > 0 && Math.min(w, h) / ppmm > 100;
        final String[] overrides = "ios".equals(platform)
                ? new String[]{tablet ? "tablet" : "phone", "ios", tablet ? "ipad" : "iphone"}
                : new String[]{tablet ? "tablet" : "phone", "android", tablet ? "android-tablet" : "android-phone"};
        com.codename1.impl.ImplementationFactory.setInstance(new com.codename1.impl.ImplementationFactory() {
            @Override public Object createImplementation() {
                return new JavaSEPort() {
                    @Override public String getPlatformName() { return platform; }
                    @Override public String[] getPlatformOverrides() { return overrides.clone(); }
                    @Override public boolean isDesktop() { return false; }
                    @Override public boolean isTablet() { return tablet; }
                };
            }
        });
        String theme = null;
        try {
            // The simulator's own choice, which reads the project's hints; private there.
            java.lang.reflect.Method m = JavaSEPort.class.getDeclaredMethod("resolveAutoNativeTheme", String.class);
            m.setAccessible(true);
            theme = (String) m.invoke(null, platform);
        } catch (ReflectiveOperationException olderRelease) {
            for (String t : "ios".equals(platform) ? new String[]{"iOSModernTheme", "iOS7Theme"}
                    : new String[]{"AndroidMaterialTheme", "android_holo_light"}) {
                if (theme == null && JavaSEPort.class.getResource("/" + t + ".res") != null) theme = t;
            }
        }
        if (theme != null) JavaSEPort.setNativeTheme("/" + theme + ".res");
        System.err.println("[DumpForm] platform " + platform + ", native theme " + theme);
    }

    /// The call that shows a form, while it has not come back.
    private static java.util.concurrent.CountDownLatch showing;
    private static String shown;

    /// `UiShots` and the comparison of captures know a form that never came by these words.
    private static final String LATE =
            "the application is stuck: the constructor and show() had not returned after 20 seconds";

    private static Runnable shower(String cls, Throwable[] err) {
        return () -> {
            try {
                ((Form) Class.forName(cls).getDeclaredConstructor().newInstance()).show();
            } catch (Throwable t) {
                err[0] = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null
                        ? t.getCause() : t;
            }
        };
    }

    /// Shows a form class; null, or what its constructor threw.
    private static Throwable showForm(String cls) throws InterruptedException {
        if (showing != null && !showing.await(20, java.util.concurrent.TimeUnit.SECONDS)) {
            // It would show itself over the next form, whose picture would then be of this one.
            return new IllegalStateException(shown + ", shown before it, is still loading");
        }
        final Throwable[] err = new Throwable[1];
        final java.util.concurrent.CountDownLatch through = new java.util.concurrent.CountDownLatch(1);
        showing = null;
        final Runnable show = shower(cls, err);
        boolean back = onEdt(() -> {
            try { show.run(); } finally { through.countDown(); }
        });
        Form f = Display.getInstance().getCurrent();
        if (!back && (f == null || !f.getClass().getName().equals(cls))) {
            showing = through;
            shown = cls;
            return new IllegalStateException(LATE);
        }
        return err[0];
    }

    // ------------------------------------------------------------ time
    /// `AnimationTime.setTime(long)` when --stable asked for it, else null. By name,
    /// because a base revision may be on a release that does not have the class.
    private static java.lang.reflect.Method clock;
    /// The frozen animation time. It starts at the same value in every run, so an
    /// animation that never ends is caught at the same frame.
    private static long now = 1_000_000;
    private static final int FRAME_MS = 16;

    private static java.lang.reflect.Method clock() {
        try {
            java.lang.reflect.Method m = Class.forName("com.codename1.ui.animations.AnimationTime")
                    .getMethod("setTime", long.class);
            m.invoke(null, now);
            return m;
        } catch (ReflectiveOperationException olderRelease) {
            return null;
        }
    }

    private static void step() {
        if (clock == null) return;
        try {
            clock.invoke(null, now += FRAME_MS);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /// Runs `r` on the EDT and waits for it; false when it had not come back after 20 seconds.
    /// Unlike callSeriallyAndWait it returns when `r` opened a modal dialog, whose show() does
    /// not come back until it is closed, and it moves a frozen clock on, without which a
    /// transition would never let the EDT go.
    ///
    /// An EDT that answers is no sign that `r` is through: a constructor that loads its data
    /// with invokeAndBlock lets the EDT go on while the screen before is still showing.
    private static boolean onEdt(Runnable r) throws InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final Form[] before = new Form[1];
        Display.getInstance().callSerially(() -> {
            before[0] = Display.getInstance().getCurrent();
            try { r.run(); } finally { done.countDown(); }
        });
        long end = System.currentTimeMillis() + 20_000;
        while (!done.await(20, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            step();
            if (System.currentTimeMillis() > end) return false;
            Form showing = Display.getInstance().getCurrent();
            if (showing instanceof com.codename1.ui.Dialog && showing != before[0] && pump(20)) return true;
        }
        return true;
    }

    /// Runs `r` on the EDT, waits for it and throws what it threw. callSeriallyAndWait does
    /// not come back from a call that fails, so one component that cannot be painted would
    /// hang the run.
    private static void onEdtOrFail(Runnable r) {
        final Throwable[] failed = new Throwable[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            try { r.run(); } catch (Throwable t) { failed[0] = t; }
        });
        if (failed[0] != null) {
            StackTraceElement[] at = failed[0].getStackTrace();
            throw new IllegalStateException(failed[0] + (at.length > 0 ? " at " + at(at[0]) : ""), failed[0]);
        }
    }

    /// The preferences of a --stable run, kept in memory. The simulator has its settings there and
    /// an application's SecureStorage, for everything the user of this computer runs: a sign-in from
    /// one capture was still there in the next, which then showed another screen.
    public static final class OwnPreferences implements PreferencesFactory {
        private static final Preferences USER = new Node(null, "");
        private static final Preferences SYSTEM = new Node(null, "");

        @Override public Preferences userRoot() { return USER; }
        @Override public Preferences systemRoot() { return SYSTEM; }

        private static final class Node extends AbstractPreferences {
            private final java.util.Map<String, String> values = new java.util.TreeMap<>();

            Node(Node parent, String name) { super(parent, name); }

            @Override protected void putSpi(String key, String value) { values.put(key, value); }
            @Override protected String getSpi(String key) { return values.get(key); }
            @Override protected void removeSpi(String key) { values.remove(key); }
            @Override protected void removeNodeSpi() { values.clear(); }
            @Override protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
            // The class above remembers every child there is.
            @Override protected String[] childrenNamesSpi() { return new String[0]; }
            @Override protected AbstractPreferences childSpi(String name) { return new Node(this, name); }
            @Override public void sync() { }
            @Override public void flush() { }
            @Override protected void syncSpi() { }
            @Override protected void flushSpi() { }
        }
    }

    /// The storage of a --stable or --tour run, deleted when it ends.
    private static Path home;
    /// Whether this run takes a `--tour`.
    private static boolean tourRun;
    /// How long one step may take before the application is taken to be stuck.
    private static final long STUCK_MS = 120_000;
    private static final java.util.concurrent.atomic.AtomicLong deadline = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicReference<String> doing =
            new java.util.concurrent.atomic.AtomicReference<>("_start");

    /// The screen being worked on from now, or null for the one before; `extra` is time it waits on purpose.
    private static void working(String screen, long extra) {
        if (screen != null) doing.set(screen);
        deadline.set(System.nanoTime() / 1_000_000 + STUCK_MS + extra);
    }

    /// Ends the process when a step never finishes, and records where the EDT was: an
    /// application that blocks its EDT would otherwise hold up the build that captures it.
    private static void watch(Path dir) {
        working(null, 0);
        Thread t = new Thread(() -> {
            while (System.nanoTime() / 1_000_000 < deadline.get()) {
                try { Thread.sleep(500); } catch (InterruptedException ex) { return; }
            }
            String where = "the application is stuck" + whereTheEdtIs();
            System.err.println("[DumpForm] " + doing.get() + ": " + where);
            try {
                if (dir != null) write(dir.resolve(doing.get() + ".error.txt"), where + "\n");
            } catch (java.io.IOException ex) {
                ex.printStackTrace();
            }
            if (home != null) deleteTree(home);   // halt runs no shutdown hook
            Runtime.getRuntime().halt(3);
        }, "DumpForm watchdog");
        t.setDaemon(true);
        t.start();
    }

    private static String whereTheEdtIs() {
        StringBuilder where = new StringBuilder();
        for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            if (!"EDT".equals(e.getKey().getName())) continue;
            where.append("; its EDT is at");
            for (int i = 0; i < Math.min(12, e.getValue().length); i++) where.append(' ').append(at(e.getValue()[i]));
        }
        return where.toString();
    }

    /// A stack frame without the module and class loader names it prints itself with.
    private static String at(StackTraceElement e) {
        return e.getClassName() + "." + e.getMethodName() + "(" + e.getFileName() + ":" + e.getLineNumber() + ")";
    }

    /// Whether the EDT ran a call queued now within `ms`.
    private static boolean pump(long ms) throws InterruptedException {
        java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);
        Display.getInstance().callSerially(ran::countDown);
        return ran.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /// Lets queued callSerially work, network-free timers and the show
    /// transition run before a capture.
    ///
    /// With `--stable` a screen that has stopped changing is left early, or every screen would
    /// cost the time of the longest one.
    private static void settle() throws InterruptedException {
        long before = 0;
        for (int i = 0; i < 3; i++) {
            // Two seconds of animation time: longer than any default transition.
            advance(42);
            if (clock != null && i == 0) before = look();
            Thread.sleep(clock != null ? 120 : 250);
            if (clock != null) {
                advance(8);
                long now = look();
                if (now == before) return;
                before = now;
            }
        }
    }

    /// Runs a form transition to its end, however long it is: until then the EDT takes no call.
    private static void endTransition() throws InterruptedException {
        long end = System.currentTimeMillis() + 20_000;
        while (clock != null && transition() != null && System.currentTimeMillis() < end) {
            step();
            pump(25);
        }
    }

    /// Animation frames under `--stable`, then whatever is queued on the EDT.
    private static void advance(int frames) throws InterruptedException {
        for (int f = 0; clock != null && f < frames; f++) { step(); pump(25); }
        endTransition();
        long end = System.currentTimeMillis() + 10_000;
        while (!pump(250) && System.currentTimeMillis() < end) step();
    }

    /// A checksum of what the current form shows.
    private static long look() {
        final java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        try {
            onEdtOrFail(() -> look(crc));
        } catch (IllegalStateException cannotPaint) {
            return 0;   // the capture that follows meets the same failure and reports it
        }
        return crc.getValue();
    }

    private static void look(java.util.zip.CRC32 crc) {
        Form f = Display.getInstance().getCurrent();
        if (f == null || f.getWidth() < 1 || f.getHeight() < 1) return;
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(f.getWidth(), f.getHeight(), 0xff000000);
        f.paintComponent(img.getGraphics(), true);
        for (int p : ((java.awt.image.BufferedImage) img.getImage()).getRGB(0, 0, f.getWidth(), f.getHeight(),
                null, 0, f.getWidth())) {
            crc.update(p);
            crc.update(p >> 8);
            crc.update(p >> 16);
        }
    }

    // ------------------------------------------------------------ films
    /// Off for a mode whose films would show what another mode's do.
    private static boolean films = true;
    /// The application's own package, for telling its lines from the framework's.
    private static String appPackage = "";
    /// Animation time between two pictures of a film. Every step between them is looked at too.
    private static final int PICTURE_MS = 3 * FRAME_MS;
    /// An animation that has not ended by then is cut.
    private static final int LONGEST_MS = 3000;
    /// How long nothing may change before the screen is taken to be at rest.
    private static final int REST_MS = 20 * FRAME_MS;

    /// Films what `action` starts: the clock is held, and moved on a frame at a time once the EDT has
    /// drawn the one before. `<dir>/<name>.film` gets a picture and a model for every 48 ms, and `film.tsv`:
    ///     # cn1-film v1
    ///     END <ms> rest|cut        when the last thing moved, or that it was still moving
    ///     TRACE 0|1                whether this release can say who laid something out
    ///     FRAME <ms>               one a picture
    ///     PLAYED <what>            a transition, in words
    ///     PROBLEM <kind> <ms> <component> <class> <file> <line> <what>
    /// Nothing here may lay anything out. That ends a layout animation, and is one of the problems looked for.
    private static String film(Path dir, String name, Runnable action, String form) throws Exception {
        if (form != null && showing != null && !showing.await(20, java.util.concurrent.TimeUnit.SECONDS)) {
            return shown + ", shown before it, is still loading";
        }
        Path into = dir.resolve(name + ".film");
        Files.createDirectories(into);
        final Film film = new Film(into);
        onEdtOrFail(film::begin);
        boolean trace = film.trace(true);
        String problem = null;
        boolean over;
        try {
            problem = film(film, action, form, trace);
        } finally {
            over = film.end();
            if (over) settle();
        }
        // An action that waited for a cut animation goes on once that has ended.
        if (problem == null && film.failed != null) problem = "its action failed: " + film.failed;
        if (problem == null) System.err.println("[DumpForm] filmed " + into.toAbsolutePath());
        return problem != null || over ? problem : "the transition it starts does not end";
    }

    private static String film(Film film, Runnable action, String form, boolean trace) throws Exception {
        final Form before = Display.getInstance().getCurrent();
        final java.util.concurrent.CountDownLatch done = film.done;
        Display.getInstance().callSerially(() -> {
            try { action.run(); } catch (Throwable t) { film.failed = t; } finally { done.countDown(); }
        });
        // Time stands still meanwhile. An action that waits for its own animation, or for the dialog it
        // opened, does not come back, and the EDT goes on without it. So it does for a form that loads its
        // data first, which is not to be seen until it has.
        long end = System.currentTimeMillis() + 20_000;
        while (!done.await(20, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            if (transition() != null) break;
            if (pump(200) && (form == null || Display.getInstance().getCurrent() != before)) break;
            if (System.currentTimeMillis() > end) {
                if (form == null) return "it had not come back after 20 seconds" + whereTheEdtIs();
                showing = done;
                shown = form;
                return LATE;
            }
        }
        int changed = 0;
        long first = 0;
        boolean rest = false;
        for (int ms = 0; ms <= LONGEST_MS; ms += FRAME_MS) {
            if (ms > 0) step();
            film.ms = ms;
            java.awt.image.BufferedImage picture;
            boolean waiting;
            // Time stands still while the action waits for something else, such as its data: how long that takes
            // is another every time, and what comes of it is to be in the same frame.
            // Asked before the look: an action that came back since then may not be in the picture.
            do {
                waiting = done.getCount() > 0;
                picture = film.look();
            } while (waiting && picture != null && !film.moving && film.goesOn(checksum(picture)));
            if (film.failed != null) return "the screen cannot be filmed: " + film.failed;
            if (picture == null) return "the screen cannot be filmed: its EDT does not answer" + whereTheEdtIs();
            long sum = checksum(picture);
            if (ms == 0 || sum != film.last) changed = ms;
            film.last = sum;
            if (ms % PICTURE_MS == 0 || changed == ms) film.keep(ms, picture, changed == ms);
            if (ms == 0) first = sum;
            if (!film.moving && ms - changed >= REST_MS) {
                if (done.getCount() > 0 && !isModal() && sum == first) {
                    return "it had not come back after 20 seconds, and the same screen is still showing" + whereTheEdtIs();
                }
                rest = true;
                break;
            }
        }
        film.close(changed, rest, trace);
        return null;
    }

    /// Whether the EDT is within a dialog that waits to be closed.
    private static boolean isModal() {
        for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            for (StackTraceElement at : "EDT".equals(e.getKey().getName()) ? e.getValue() : new StackTraceElement[0]) {
                if (at.getClassName().equals("com.codename1.ui.Dialog") && at.getMethodName().startsWith("show")) return true;
            }
        }
        return false;
    }

    private static long checksum(java.awt.image.BufferedImage img) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        int[] rgb = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        byte[] b = new byte[rgb.length * 3];
        for (int i = 0, o = 0; i < rgb.length; i++) {
            b[o++] = (byte) (rgb[i] >> 16);
            b[o++] = (byte) (rgb[i] >> 8);
            b[o++] = (byte) rgb[i];
        }
        crc.update(b, 0, b.length);
        return crc.getValue();
    }

    /// The form transition being drawn, or null; also on a release that cannot say.
    private static com.codename1.ui.animations.Transition transition() {
        try {
            return (com.codename1.ui.animations.Transition) Display.class.getMethod("getRunningTransition")
                    .invoke(Display.getInstance());
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            return null;
        }
    }

    /// Finds what is wrong with an animation. The simulator has this same class: edit both, a test holds them equal.
    private static final class AnimationWatch {
        /// Told when something was laid out in the middle of its animation, while it is still like that.
        interface Flash {
            void laidOut(Form f) throws java.io.IOException;
        }

        /// One thing that is wrong, in the words of the `PROBLEM` line of a film.
        static final class Problem {
            final long at;
            final String kind;
            final String component;
            /// The application's line that did it, or null.
            final StackTraceElement line;
            final String what;

            Problem(long at, String kind, String component, StackTraceElement line, String what) {
                this.at = at;
                this.kind = kind;
                this.component = component;
                this.line = line;
                this.what = what;
            }
        }

        private final String appPackage;
        private final Flash flash;
        /// Filled on the EDT, and read from elsewhere too: in a form transition the EDT answers nobody.
        private final java.util.List<Problem> problems =
                java.util.Collections.synchronizedList(new java.util.ArrayList<Problem>());
        /// Where the last layout put everything. Animations are not in it.
        private final java.util.Map<Component, int[]> put = new java.util.WeakHashMap<Component, int[]>();
        /// Who laid a container out so that something in it is elsewhere, and when.
        private final java.util.Map<Container, StackTraceElement[]> laidOut =
                new java.util.WeakHashMap<Container, StackTraceElement[]>();
        private long laidOutAt;
        /// Who began to animate a container.
        private final java.util.Map<Container, StackTraceElement[]> began =
                new java.util.WeakHashMap<Container, StackTraceElement[]>();
        /// Where everything was at the last look.
        private java.util.Map<Component, int[]> was = new java.util.IdentityHashMap<Component, int[]>();
        private java.util.List<Morph> morphs = new java.util.ArrayList<Morph>();
        private final java.util.Map<Object, Boolean> seen = new java.util.WeakHashMap<Object, Boolean>();
        private Throwable failed;
        /// Set while something is painted for a picture: what that lays out is not the application's doing.
        boolean painting;

        AnimationWatch(String appPackage, Flash flash) {
            this.appPackage = appPackage;
            this.flash = flash;
        }

        /// Has the framework tell what it lays out, or no longer; false on a release that cannot. On the EDT.
        boolean trace(boolean on) {
            try {
                java.lang.reflect.Method m = Container.class.getDeclaredMethod("setLayoutTrace",
                        com.codename1.util.SuccessCallback.class);
                m.setAccessible(true);
                m.invoke(null, on ? new com.codename1.util.SuccessCallback<Container>() {
                    public void onSucess(Container c) {
                        laidOut(c);
                    }
                } : null);
                return true;
            } catch (ReflectiveOperationException olderRelease) {
                return false;
            }
        }

        /// What went wrong in here, which is not the application's doing, or null.
        Throwable getFailure() {
            return failed;
        }

        /// Each problem once, as it was first found at `since` or later.
        java.util.List<Problem> getProblems(long since) {
            java.util.Map<String, Problem> first = new java.util.LinkedHashMap<String, Problem>();
            for (Problem p : problems.toArray(new Problem[0])) {
                String key = p.kind + " " + p.component + " " + p.line;
                if (p.at >= since && !first.containsKey(key)) {
                    first.put(key, p);
                }
            }
            return new java.util.ArrayList<Problem>(first.values());
        }

        /// Everything from here on is of a new action.
        void begin(Form f) {
            problems.clear();
            morphs.clear();
            laidOut.clear();
            was = places(f);
            put.putAll(was);
        }

        /// The animation clock, by name: the releases without one are of no use to a film, but have to run this.
        private static Object clock(String method) {
            try {
                return Class.forName("com.codename1.ui.animations.AnimationTime").getMethod(method).invoke(null);
            } catch (ReflectiveOperationException none) {
                return null;
            }
        }

        private static long now() {
            Object t = clock("now");
            return t instanceof Long ? ((Long) t).longValue() : System.currentTimeMillis();
        }

        private void laidOut(Container c) {
            if (painting || failed != null) {
                return;
            }
            try {
                StackTraceElement[] stack = null;
                if (Boolean.TRUE.equals(clock("isOverridden"))) {
                    stack = inThisTurn(new Throwable().getStackTrace());
                    for (StackTraceElement e : stack) {
                        // These lay out to learn where things go and put them back, or are through.
                        if (e.getClassName().startsWith("com.codename1.ui.Container")
                                && (e.getMethodName().startsWith("animate") || e.getMethodName().startsWith("morph")
                                || e.getClassName().endsWith("$MorphAnimation"))) {
                            if (application(stack) != null) {
                                // Not as it ends, when it lays out once more by itself.
                                began.put(c, stack);
                            }
                            return;
                        }
                    }
                }
                // The first layout there is moves nothing: it is how the screen comes up.
                boolean known = c.getComponentCount() == 0;
                boolean different = false;
                for (int i = 0; i < c.getComponentCount(); i++) {
                    Component k = c.getComponentAt(i);
                    int[] before = put.put(k, bounds(k));
                    known |= before != null;
                    different |= before == null || isFar(before, bounds(k), 0);
                }
                if (stack == null) {
                    return;
                }
                if (laidOutAt != now()) {
                    laidOut.clear();
                    laidOutAt = now();
                }
                if (known && different) {
                    laidOut.put(c, stack);
                }
                flashes(c, stack);
            } catch (Exception e) {
                failed = e;
            }
        }

        /// What the EDT is doing now. Below that is what waits for it, as `animateLayoutAndWait` does.
        private static StackTraceElement[] inThisTurn(StackTraceElement[] stack) {
            for (int i = 0; i < stack.length; i++) {
                if (stack[i].getMethodName().equals("edtLoopImpl")) {
                    return java.util.Arrays.copyOf(stack, i);
                }
            }
            return stack;
        }

        /// Whether the animation under way puts everything back before the next paint: a `UITimer` runs right
        /// before the animations do.
        private static boolean isPutBack(StackTraceElement[] stack) {
            boolean back = false;
            for (StackTraceElement e : stack) {
                if (e.getMethodName().equals("updateAnimations")) {
                    return false;
                }
                back |= e.getMethodName().equals("repaintAnimations");
            }
            return back;
        }

        private void flashes(Container c, StackTraceElement[] stack) throws java.io.IOException {
            Form f = Display.getInstance().getCurrent();
            java.util.List<Morph> all = running(f, new java.util.ArrayList<Object>());
            // The others wait for the first, and nothing puts those back.
            Object first = f == null || !isPutBack(stack) ? null : first(f);
            for (Morph m : all) {
                if (first != null && m.within == first) {
                    continue;
                }
                for (int i = 0; i < m.parts.size(); i++) {
                    Component k = m.parts.get(i);
                    if (k != null && k.getParent() == c && !m.isOver() && isFar(bounds(k), m.at(i), 2)
                            && isSeen(k, bounds(k), m.at(i))) {
                        problem("laid-out", k, stack, "laid out while it was moving, so it shows at its end for a moment");
                        if (flash != null) {
                            flash.laidOut(f);
                        }
                        return;
                    }
                }
            }
        }

        /// Looks at the screen after the EDT has drawn the current time, on the EDT, and says whether an
        /// animation is under way. `others` gets those that move no component, as a transition of `replace`.
        boolean look(Form f, java.util.List<Object> others) {
            java.util.List<Morph> now = running(f, others);
            for (Morph m : now) {
                if (seen.put(m.animation, Boolean.TRUE) != null) {
                    continue;
                }
                // Whoever laid it out first left the animation nothing to do.
                if (m.isStill() && laidOut.containsKey(m.of) && laidOutAt == now()) {
                    problem("nothing-to-animate", m.of, laidOut.get(m.of),
                            "laid out before its animation began, which then had nothing left to move");
                }
                for (int i = 0; i < m.parts.size(); i++) {
                    int[] to = m.end(i, false);
                    if (m.parts.get(i) != null && !isFar(m.end(i, true), new int[4], 0) && to[2] > 0 && to[3] > 0) {
                        problem("from-corner", m.parts.get(i), began.get(m.of),
                                "new, and had no place to start from, so it grows out of the corner");
                    }
                }
            }
            java.util.Map<Component, int[]> places = places(f);
            for (Morph m : morphs) {
                jump(m, now, places);
            }
            morphs = new java.util.ArrayList<Morph>();
            for (Morph m : now) {
                if (!m.isOver()) {
                    morphs.add(m);
                }
            }
            was = places;
            return !morphs.isEmpty() || !others.isEmpty();
        }

        /// What was put elsewhere at once as `m` ended: something it did not move, or not to there.
        private void jump(Morph m, java.util.List<Morph> now, java.util.Map<Component, int[]> places) {
            // What an animation that is not over has still to move is not where it belongs.
            java.util.Map<Component, Boolean> later = new java.util.IdentityHashMap<Component, Boolean>();
            for (Morph n : now) {
                if (n.isOver()) {
                    continue;
                }
                if (n.animation == m.animation) {
                    return;
                }
                for (Component k : n.parts) {
                    later.put(k, Boolean.TRUE);
                }
            }
            java.util.Map<Component, Boolean> moved = new java.util.IdentityHashMap<Component, Boolean>();
            for (int i = 0; i < m.parts.size(); i++) {
                Component k = m.parts.get(i);
                if (k == null) {
                    continue;
                }
                moved.put(k, Boolean.TRUE);
                if (places.containsKey(k) && !isWithin(k, later) && isFar(places.get(k), m.end(i, false), 2)
                        && isSeen(k, places.get(k), m.end(i, false))) {
                    problem("jump", k, began.get(m.of), "in another place than its animation took it to, once that ended");
                    return;
                }
            }
            for (java.util.Map.Entry<Component, int[]> e : places.entrySet()) {
                int[] before = was.get(e.getKey());
                if (before == null || !isFar(before, e.getValue(), 2)) {
                    continue;
                }
                if (!isWithin(e.getKey(), moved) && !isWithin(e.getKey(), later)
                        && isSeen(e.getKey(), before, e.getValue())) {
                    problem("jump", m.of, began.get(m.of), "animated by itself, and what is around it jumped when that"
                            + " ended; animate the container that holds both");
                    return;
                }
            }
        }

        private static boolean isWithin(Component k, java.util.Map<Component, Boolean> some) {
            for (Component c = k; c != null; c = c.getParent()) {
                if (some.containsKey(c)) {
                    return true;
                }
            }
            return false;
        }

        /// Whether anybody sees that `k` is at `a` and not at `b`: not what is scrolled out of view or hidden, nor
        /// that something got longer below the part of it that shows.
        private static boolean isSeen(Component k, int[] a, int[] b) {
            int[] one = shown(k, a);
            int[] two = shown(k, b);
            return one != null && two != null && (a[0] != b[0] || a[1] != b[1]) || (one == null) != (two == null)
                    || one != null && two != null && isFar(one, two, 2);
        }

        /// What is on the screen of `k` when it is at `at`, as left, top, right and bottom, or null.
        private static int[] shown(Component k, int[] at) {
            int x = at[0];
            int y = at[1];
            int right = x + at[2];
            int bottom = y + at[3];
            boolean visible = k.isVisible();
            for (Container p = k.getParent(); p != null && visible; p = p.getParent()) {
                x = Math.max(0, x - p.getScrollX());
                y = Math.max(0, y - p.getScrollY());
                right = Math.min(p.getWidth(), right - p.getScrollX());
                bottom = Math.min(p.getHeight(), bottom - p.getScrollY());
                visible = p.isVisible() && right > x && bottom > y;
                x += p.getX();
                right += p.getX();
                y += p.getY();
                bottom += p.getY();
            }
            return visible ? new int[]{x, y, right, bottom} : null;
        }

        /// The innermost line of the application's own code, or null.
        private StackTraceElement application(StackTraceElement[] stack) {
            for (int i = 0; stack != null && i < stack.length; i++) {
                String n = stack[i].getClassName();
                boolean framework = n.startsWith("com.codename1.") && !(appPackage.startsWith("com.codename1.")
                        && n.startsWith(appPackage));
                if (!framework && !n.startsWith("DumpForm") && !n.startsWith("java.") && !n.startsWith("jdk.")
                        && !n.startsWith("sun.")) {
                    return stack[i];
                }
            }
            return null;
        }

        private void problem(String kind, Component c, StackTraceElement[] stack, String what) {
            StackTraceElement at = application(stack);
            String name = c.getName() != null && c.getName().length() > 0 ? "#" + c.getName()
                    : c instanceof com.codename1.ui.Label ? ((com.codename1.ui.Label) c).getText() : "";
            String type = c.getClass().getSimpleName();
            String of = ((type.length() == 0 ? "Container" : type) + " " + (name == null ? "" : name))
                    .replaceAll("\\s+", " ").trim();
            Problem last = problems.isEmpty() ? null : problems.get(problems.size() - 1);
            if (last == null || last.at != now() || !last.kind.equals(kind) || !last.component.equals(of)
                    || !String.valueOf(last.line).equals(String.valueOf(at))) {
                problems.add(new Problem(now(), kind, of, at, what));
            }
        }

        /// The layout animations of a form that are under way; whatever else is, goes into `others`.
        private static java.util.List<Morph> running(Form f, java.util.List<Object> others) {
            java.util.List<Morph> out = new java.util.ArrayList<Morph>();
            for (Object a : animations(f)) {
                collect(a, a, out, others);
            }
            return out;
        }

        private static java.util.List<Object> animations(Form f) {
            Object all = f == null ? null : field(f.getAnimationManager(), "anims");
            return all instanceof java.util.List ? new java.util.ArrayList<Object>((java.util.List<?>) all)
                    : new java.util.ArrayList<Object>();
        }

        /// The one that is under way: they run one after the other.
        private static Object first(Form f) {
            java.util.List<Object> all = animations(f);
            return all.isEmpty() ? null : all.get(0);
        }

        private static void collect(Object a, Object within, java.util.List<Morph> out, java.util.List<Object> others) {
            Object parts = field(a, "anims");
            if (parts instanceof Object[]) {
                int turn = turn((Object[]) parts, field(a, "sequence"));
                for (int i = 0; i < ((Object[]) parts).length; i++) {
                    Object p = ((Object[]) parts)[i];
                    // Of a sequence one is moved on, and nothing puts back what the others are to move.
                    collect(p, turn < 0 || turn == i ? within : p, out, others);
                }
            } else if (a.getClass().getName().endsWith("$MorphAnimation")) {
                Morph m = new Morph(a, within);
                if (m.of != null && m.motions != null) {
                    out.add(m);
                }
            } else {
                others.add(a);
            }
        }

        /// Which of a sequence is under way, or -1 when they all are.
        private static int turn(Object[] parts, Object sequence) {
            int at = sequence instanceof Integer ? Math.min(((Integer) sequence).intValue(), parts.length - 1) : -1;
            while (at >= 0 && at < parts.length - 1 && Boolean.TRUE.equals(field(parts[at], "finished"))) {
                at++;
            }
            return at;
        }

        /// A private field of the framework, or null where this release has none of that name.
        static Object field(Object of, String name) {
            for (Class<?> c = of.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(of);
                } catch (NoSuchFieldException above) {
                    continue;
                } catch (IllegalAccessException closed) {
                    return null;
                }
            }
            return null;
        }

        private static boolean isFar(int[] a, int[] b, int by) {
            for (int i = 0; i < 4; i++) {
                if (Math.abs(a[i] - b[i]) > by) {
                    return true;
                }
            }
            return false;
        }

        private static int[] bounds(Component c) {
            return new int[]{c.getX(), c.getY(), c.getWidth(), c.getHeight()};
        }

        private static java.util.Map<Component, int[]> places(Form f) {
            java.util.Map<Component, int[]> out = new java.util.IdentityHashMap<Component, int[]>();
            if (f != null) {
                places(f, out);
            }
            return out;
        }

        private static void places(Container c, java.util.Map<Component, int[]> out) {
            for (int i = 0; i < c.getComponentCount(); i++) {
                Component k = c.getComponentAt(i);
                out.put(k, bounds(k));
                if (k instanceof Container) {
                    places((Container) k, out);
                }
            }
        }

        /// A running layout animation, as `Container.MorphAnimation` keeps it.
        private static final class Morph {
            final Object animation;
            /// What the animation manager runs it as: itself, or what it is a part of.
            final Object within;
            final Container of;
            final java.util.List<Component> parts = new java.util.ArrayList<Component>();
            final com.codename1.ui.animations.Motion[][] motions;

            Morph(Object animation, Object within) {
                this.animation = animation;
                this.within = within;
                of = (Container) field(animation, "thisContainer");
                motions = (com.codename1.ui.animations.Motion[][]) field(animation, "motions");
                java.util.List<?> some = (java.util.List<?>) field(animation, "animatedComponents");
                for (int i = 0; motions != null && i < motions[0].length; i++) {
                    parts.add(some != null ? i < some.size() ? (Component) some.get(i) : null
                            : of != null && i < of.getComponentCount() ? of.getComponentAt(i) : null);
                }
            }

            boolean isOver() {
                return Boolean.TRUE.equals(field(animation, "finished"));
            }

            int[] at(int i) {
                int[] b = new int[4];
                for (int m = 0; m < 4; m++) {
                    b[m] = motions[m][i].getValue();
                }
                return b;
            }

            int[] end(int i, boolean source) {
                int[] b = new int[4];
                for (int m = 0; m < 4; m++) {
                    b[m] = source ? motions[m][i].getSourceValue() : motions[m][i].getDestinationValue();
                }
                return b;
            }

            /// Nothing it takes anywhere, and nothing it fades.
            boolean isStill() {
                for (int i = 0; i < parts.size(); i++) {
                    if (isFar(end(i, true), end(i, false), 0)) {
                        return false;
                    }
                }
                com.codename1.ui.animations.Motion[] fade =
                        (com.codename1.ui.animations.Motion[]) field(animation, "opacity");
                for (int i = 0; fade != null && i < fade.length; i++) {
                    if (fade[i] != null && fade[i].getSourceValue() != fade[i].getDestinationValue()) {
                        return false;
                    }
                }
                return !parts.isEmpty();
            }
        }
    }

    private static final class Film {
        private final Path dir;
        private final java.util.TreeMap<Integer, Boolean> kept = new java.util.TreeMap<>();
        private final java.util.Set<String> played = new java.util.LinkedHashSet<>();
        private final AnimationWatch watch = new AnimationWatch(appPackage, this::flash);
        private final long start = AnimationWatch.now();
        private String model;
        /// Open until the action has come back.
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        volatile Throwable failed;
        volatile boolean moving;
        volatile int ms;
        long last;
        /// How long this film has waited for its action in all.
        private long waited;

        Film(Path dir) { this.dir = dir; }

        /// Of a screen on which nothing moves: whether the action that was still waiting comes back, or shows
        /// something, by the computer's clock. Not for a modal dialog, which is there to be looked at.
        boolean goesOn(long shows) throws InterruptedException {
            while (done.getCount() > 0 && !isModal() && waited < 20_000) {
                long from = System.currentTimeMillis();
                boolean back = done.await(50, java.util.concurrent.TimeUnit.MILLISECONDS);
                java.awt.image.BufferedImage now = back ? null : look();
                waited += System.currentTimeMillis() - from;
                if (now == null || moving || checksum(now) != shows) return true;
            }
            return done.getCount() == 0;
        }

        void begin() { watch.begin(Display.getInstance().getCurrent()); }

        boolean trace(boolean on) {
            boolean[] can = new boolean[1];
            onEdtOrFail(() -> can[0] = watch.trace(on));
            return can[0];
        }

        /// Runs a transition that was cut to its end, without which the EDT takes no call, and has the framework
        /// tell no more; false when the EDT cannot be reached.
        boolean end() throws InterruptedException {
            endTransition();
            final java.util.concurrent.CountDownLatch off = new java.util.concurrent.CountDownLatch(1);
            Display.getInstance().callSerially(() -> {
                try { watch.trace(false); } finally { off.countDown(); }
            });
            return off.await(5, java.util.concurrent.TimeUnit.SECONDS);
        }

        private void flash(Form f) throws java.io.IOException {
            write(paint(f), "flash-" + number((int) (AnimationWatch.now() - start)));
        }

        /// The screen once the EDT has drawn the current time, or null when it never does.
        java.awt.image.BufferedImage look() throws InterruptedException {
            long end = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < end && failed == null) {
                // An animation that ends takes a pass to go, one to have its callbacks run and one to draw what they did.
                if (pump(25) && pump(25) && pump(25) && pump(25)) {
                    final java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
                    final java.awt.image.BufferedImage[] out = new java.awt.image.BufferedImage[1];
                    final java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);
                    final boolean moved = moving;
                    Display.getInstance().callSerially(() -> {
                        if (!turn.compareAndSet(0, 1)) return;
                        try { out[0] = sample(); } catch (Throwable t) { failed = t; } finally { ran.countDown(); }
                    });
                    // One that has not begun is taken back: it would be of another time.
                    if (!ran.await(100, java.util.concurrent.TimeUnit.MILLISECONDS) && turn.compareAndSet(0, 2)) continue;
                    ran.await(20, java.util.concurrent.TimeUnit.SECONDS);
                    if (moved && !moving && done.getCount() > 0) {
                        // What waited for the animation goes on by a thread of its own, a little later by the
                        // computer's clock, and may begin the next one.
                        Thread.sleep(120);
                        continue;
                    }
                    return out[0];
                }
                // A form transition lets no call through until it is over. It draws the same as long as time
                // stands still, so two pictures that agree are the frame.
                com.codename1.ui.animations.Transition t = transition();
                if (t == null) continue;
                if (!isDrawn(t)) continue;
                try {
                    java.awt.image.BufferedImage one = paint(t);
                    Thread.sleep(12);
                    java.awt.image.BufferedImage two = paint(t);
                    if (transition() == t && checksum(one) == checksum(two)) {
                        played.add(said(t));
                        moving = true;
                        model = null;
                        return two;
                    }
                } catch (RuntimeException raced) {
                    Thread.sleep(5);
                }
            }
            return null;
        }

        /// Waits until the EDT has moved `t` on to the current time; false when `t` is over. The EDT moves it,
        /// draws it and flushes that, over and over: once it draws for the second time, it has moved it since.
        private static boolean isDrawn(com.codename1.ui.animations.Transition t) throws InterruptedException {
            Thread edt = null;
            for (Thread each : Thread.getAllStackTraces().keySet()) if (each.getName().equals("EDT")) edt = each;
            int turns = 0;
            boolean drawing = false;
            long end = System.currentTimeMillis() + 1000;
            while (edt != null && turns < 2 && System.currentTimeMillis() < end) {
                if (transition() != t) return false;
                StackTraceElement[] stack = edt.getStackTrace();
                boolean now = false;
                for (int i = 1; i < stack.length; i++) {
                    now |= stack[i].getMethodName().equals("paintTransitionAnimation")
                            && stack[i - 1].getMethodName().equals("paint");
                }
                if (now && !drawing) turns++;
                drawing = now;
            }
            return transition() == t;
        }

        private java.awt.image.BufferedImage sample() {
            Form f = Display.getInstance().getCurrent();
            if (f == null) return null;
            List<Object> others = new ArrayList<>();
            boolean busy = watch.look(f, others);
            if (watch.getFailure() != null) throw new IllegalStateException(watch.getFailure());
            java.awt.image.BufferedImage picture = paint(f, others);
            for (Object o : others) {
                Object t = AnimationWatch.field(o, "t");
                if (t instanceof com.codename1.ui.animations.Transition) {
                    played.add(said((com.codename1.ui.animations.Transition) t));
                }
            }
            moving = busy;
            StringBuilder b = new StringBuilder("# cn1-form-model v1\nDISPLAY\t" + f.getWidth() + "\t" + f.getHeight()
                    + "\nTIME\t" + System.currentTimeMillis() + "\n");
            dump(f, 0, b);
            model = b.toString();
            return picture;
        }

        private java.awt.image.BufferedImage paint(Form f) {
            List<Object> others = new ArrayList<>();
            AnimationWatch.running(f, others);
            return paint(f, others);
        }

        private java.awt.image.BufferedImage paint(Form f, List<Object> others) {
            watch.painting = true;
            try {
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(Math.max(1, f.getWidth()),
                        Math.max(1, f.getHeight()), 0xff000000);
                f.paintComponent(img.getGraphics(), true);
                for (Object o : others) {
                    // `replace` draws its transition over the form and not as a part of it.
                    Object t = AnimationWatch.field(o, "t");
                    if (t instanceof com.codename1.ui.animations.Transition && Boolean.TRUE.equals(AnimationWatch.field(o, "started"))
                            && !Boolean.TRUE.equals(AnimationWatch.field(o, "destroyed"))) {
                        ((com.codename1.ui.animations.Transition) t).paint(img.getGraphics());
                    }
                }
                return (java.awt.image.BufferedImage) img.getImage();
            } finally {
                watch.painting = false;
            }
        }

        private java.awt.image.BufferedImage paint(com.codename1.ui.animations.Transition t) {
            Component to = t.getDestination();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(Math.max(1, to.getWidth()),
                    Math.max(1, to.getHeight()), 0xff000000);
            t.paint(img.getGraphics());
            return (java.awt.image.BufferedImage) img.getImage();
        }

        /// A transition in words, so that one in place of another is seen where no component moves.
        private static String said(com.codename1.ui.animations.Transition t) {
            StringBuilder b = new StringBuilder(t.getClass().getSimpleName().isEmpty() ? "Transition"
                    : t.getClass().getSimpleName());
            Object type = AnimationWatch.field(t, "transitionType");
            String[] types = {"empty", "slide", "fade", "slide", "timeline", "slide and fade", "pulsate", "cover", "uncover"};
            if (t instanceof com.codename1.ui.animations.CommonTransitions && type instanceof Integer
                    && (Integer) type >= 0 && (Integer) type < types.length) {
                b = new StringBuilder(types[(Integer) type]);
                if (types[(Integer) type].matches("slide|cover|uncover")) {
                    b.append(Integer.valueOf(1).equals(AnimationWatch.field(t, "slideType")) ? " vertical" : " horizontal");
                    if (Boolean.TRUE.equals(AnimationWatch.field(t, "forward"))) b.append(" forward");
                }
            }
            Object speed = AnimationWatch.field(t, "speed");
            return b + (speed instanceof Integer ? " " + speed + " ms" : "");
        }

        private static String number(int ms) { return String.format(java.util.Locale.ROOT, "%04d", ms); }

        private void write(java.awt.image.BufferedImage picture, String name) throws java.io.IOException {
            javax.imageio.ImageIO.write(picture, "png", dir.resolve(name + ".png").toFile());
        }

        void keep(int ms, java.awt.image.BufferedImage picture, boolean changed) throws java.io.IOException {
            // Of those off the beat only the last is of interest: it is the screen at rest.
            Integer before = kept.isEmpty() ? null : kept.lastKey();
            if (changed && before != null && before % PICTURE_MS != 0) drop(before);
            write(picture, number(ms));
            if (model != null) Files.writeString(dir.resolve(number(ms) + ".tsv"), model);
            kept.put(ms, true);
        }

        private void drop(int ms) throws java.io.IOException {
            Files.deleteIfExists(dir.resolve(number(ms) + ".png"));
            Files.deleteIfExists(dir.resolve(number(ms) + ".tsv"));
            kept.remove(ms);
        }

        void close(int end, boolean rest, boolean trace) throws java.io.IOException {
            for (Integer k : new ArrayList<>(kept.keySet())) if (k > end) drop(k);
            StringBuilder b = new StringBuilder("# cn1-film v1\nEND\t" + end + "\t" + (rest ? "rest" : "cut")
                    + "\nTRACE\t" + (trace ? 1 : 0) + "\n");
            for (Integer k : kept.keySet()) b.append("FRAME\t").append(k).append('\n');
            for (String p : played) b.append("PLAYED\t").append(p).append('\n');
            for (AnimationWatch.Problem p : watch.getProblems(start)) {
                b.append("PROBLEM\t").append(p.kind).append('\t').append(p.at - start).append('\t').append(p.component)
                        .append('\t').append(p.line == null ? "-\t-\t0" : p.line.getClassName() + "\t"
                        + p.line.getFileName() + "\t" + p.line.getLineNumber())
                        .append('\t').append(p.what).append('\n');
            }
            Files.writeString(dir.resolve("film.tsv"), b.toString());
        }
    }

    // ------------------------------------------------------------ flows
    private static void playFlow(Path file, Path dir, int fw, int fh) throws Exception {
        List<String> ignored = new ArrayList<>();
        boolean started = true;
        String failure = null;
        String flow = file.getFileName().toString();
        flow = fileName(flow.substring(0, flow.lastIndexOf('.'))) + ".";
        int line = 0;
        // What a step is for: a flow that gets stuck on the way to its first picture is not the start's fault.
        java.util.ArrayDeque<String> shots = new java.util.ArrayDeque<>();
        List<String> steps = Files.readAllLines(file);
        // Some editors on Windows put a mark before the first line.
        if (!steps.isEmpty() && steps.get(0).startsWith("\uFEFF")) steps.set(0, steps.get(0).substring(1));
        for (String raw : steps) {
            String[] step = parts(raw);
            if (isPicture(step[0]) && !step[1].isEmpty()) shots.add(flow + fileName(pictureName(raw)));
        }
        for (String raw : steps) {
            line++;
            String step = raw.trim();
            if (step.isEmpty() || step.startsWith("#")) continue;
            String verb = parts(raw)[0], arg = parts(raw)[1];
            if (failure != null) {
                if (isPicture(verb)) write(dir.resolve(flow + fileName(pictureName(raw)) + ".error.txt"), failure + "\n");
                continue;
            }
            String problem = null;
            if (arg.isEmpty() && java.util.Arrays.asList("form", "tap", "type", "ignore", "shot", "film").contains(verb)) {
                // Of `ignore` alone, every component without a name would be left out.
                problem = "write it as: " + verb + (verb.equals("type") ? " <label> = <text>"
                        : verb.equals("form") ? " <class>" : verb.equals("shot") ? " <name>"
                        : verb.equals("film") ? " <name> = <step>" : " <label>");
            }
            // Still on what the application starts with, and as it was then.
            started &= verb.equals("ignore") || verb.equals("settle") || verb.equals("shot");
            working(shots.peek(), verb.equals("wait") ? 60_000 : 0);
            if (isPicture(verb)) shots.poll();
            if (problem == null) switch (verb) {
                case "form": {
                    Throwable t = showForm(arg);
                    if (t != null) problem = "cannot show the form: " + t;
                    settle();
                    break;
                }
                case "film": {
                    int eq = arg.indexOf(" = ");
                    String[] does = parts(eq < 0 ? "" : arg.substring(eq + 3));
                    final String[] wrong = new String[1];
                    final Throwable[] threw = new Throwable[1];
                    int of = (does[1] + " ").indexOf(" = ");
                    Runnable action = null;
                    switch (does[0]) {
                        case "tap": if (!does[1].isEmpty()) action = actor(does[1], null, wrong); break;
                        case "form": if (!does[1].isEmpty()) action = shower(does[1], threw); break;
                        case "back": action = goBack(wrong); break;
                        case "type":
                            if (of > 0) action = actor(does[1].substring(0, of).trim(),
                                    of + 3 > does[1].length() ? "" : does[1].substring(of + 3), wrong);
                            break;
                        default:
                    }
                    if (action == null) {
                        problem = "write it as: film <name> = <step>, where the step is a tap, type, back or form";
                        break;
                    }
                    String name = flow + fileName(pictureName(raw));
                    if (films && clock != null) {
                        problem = film(dir, name, action, does[0].equals("form") ? does[1] : null);
                    } else {
                        problem = take(action);
                        settle();
                    }
                    if (wrong[0] != null) problem = wrong[0];
                    if (threw[0] != null) problem = "cannot show the form: " + threw[0];
                    if (problem == null) problem = shoot(dir, name, fw, fh, ignoring(false, ignored));
                    break;
                }
                case "tap": problem = act(arg, null); settle(); break;
                case "type": {
                    // A field that was emptied ends in the equals sign: the line is trimmed.
                    int eq = (arg + " ").indexOf(" = ");
                    if (eq < 0) problem = "write it as: type <label> = <text>";
                    else { problem = act(arg.substring(0, eq).trim(), eq + 3 > arg.length() ? "" : arg.substring(eq + 3)); settle(); }
                    break;
                }
                case "back": {
                    final String[] wrong = new String[1];
                    problem = take(goBack(wrong));
                    if (wrong[0] != null) problem = wrong[0];
                    settle();
                    break;
                }
                case "wait":
                    if (!arg.matches("\\d{1,9}")) problem = "write it as: wait <milliseconds>";
                    else { Thread.sleep(Math.min(60_000, Long.parseLong(arg))); settle(); }
                    break;
                case "settle": settle(); break;
                case "ignore": ignored.add(arg); break;
                case "shot": {
                    problem = shoot(dir, flow + fileName(arg), fw, fh, ignoring(started, ignored));
                    break;
                }
                default: problem = "unknown step";
            }
            if (problem != null) {
                failure = file.getFileName() + ":" + line + ": " + step + " -- " + problem;
                System.err.println("[DumpForm] FLOW " + failure);
                if (isPicture(verb)) write(dir.resolve(flow + fileName(pictureName(raw)) + ".error.txt"), failure + "\n");
            }
        }
    }

    private static String ignoring(boolean started, List<String> ignored) {
        StringBuilder b = new StringBuilder(started ? "START\n" : "");
        for (String i : ignored) b.append("IGNORE\t").append(i.replace('\t', ' ')).append('\n');
        return b.toString();
    }

    private static boolean isPicture(String verb) { return verb.equals("shot") || verb.equals("film"); }

    /// What a `shot` or a `film` calls its picture. UiShots.pictureName does the same.
    static String pictureName(String line) {
        String[] p = parts(line);
        int eq = p[1].indexOf(" = ");
        return p[0].equals("film") && eq >= 0 ? p[1].substring(0, eq).trim() : p[1];
    }

    private static Runnable goBack(String[] problem) {
        return () -> {
            Form f = Display.getInstance().getCurrent();
            com.codename1.ui.Command c = f == null ? null : f.getBackCommand();
            if (c == null) problem[0] = "the form has no back command";
            else f.dispatchCommand(c, new com.codename1.ui.events.ActionEvent(c));
        };
    }

    /// The first word of a flow's line and the rest. UiShots.parts does the same.
    static String[] parts(String line) {
        String[] p = line.trim().split("\\s+", 2);
        return new String[]{p[0], p.length < 2 ? "" : p[1]};
    }

    /// Runs a step of a flow, and says when it did not get anywhere: the next `shot` would be of the screen it
    /// was taken on. One that never comes back because it goes on behind a screen it has shown is done, and so
    /// is one that asks something over the same form and waits for the answer.
    private static String take(Runnable step) throws InterruptedException {
        Form before = Display.getInstance().getCurrent();
        java.util.Set<Component> had = controls();
        if (onEdt(step) || Display.getInstance().getCurrent() != before) return null;
        java.util.Set<Component> now = controls();
        if (now != null && had != null) {
            for (Component c : now) if (!had.contains(c)) return null;
        }
        return "it had not come back after 20 seconds, and the same screen is still showing" + whereTheEdtIs();
    }

    /// What can be tapped or filled in now, or null when the EDT does not answer.
    private static java.util.Set<Component> controls() throws InterruptedException {
        final java.util.Set<Component> out = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        final java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);
        Display.getInstance().callSerially(() -> {
            try {
                List<Component> all = new ArrayList<>();
                Form f = Display.getInstance().getCurrent();
                if (f != null) collect(f, all);
                for (Component c : all) {
                    if (c.isEnabled() && (c instanceof Button || c instanceof TextArea && ((TextArea) c).isEditable())) out.add(c);
                }
            } finally {
                ran.countDown();
            }
        });
        return ran.await(2, java.util.concurrent.TimeUnit.SECONDS) ? out : null;
    }

    /// UiShots.fileName computes the same name.
    static String fileName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9_-]+", "_");
        return name.chars().allMatch(c -> c < 128) ? safe : safe + "-" + Integer.toHexString(name.hashCode());
    }

    /// Taps the control `label` names, or with `text` replaces what it holds.
    private static String act(String label, String text) throws InterruptedException {
        final String[] problem = new String[1];
        String late = take(actor(label, text, problem));
        return problem[0] == null ? late : problem[0];
    }

    private static Runnable actor(String label, String text, String[] problem) {
        return () -> {
            Form f = Display.getInstance().getCurrent();
            if (f == null) { problem[0] = "no form is showing"; return; }
            Component c = find(f, label, text != null);
            if (c == null) {
                TreeSet<String> seen = new TreeSet<>();
                labels(f, seen);
                problem[0] = "nothing on screen is called that; there is: " + String.join(" | ", seen);
                return;
            }
            if (text != null) {
                ((TextArea) c).setText(text);
                return;
            }
            f.scrollComponentToVisible(c);
            if (c instanceof Button) {
                if (!c.isEnabled()) { problem[0] = "the control is disabled"; return; }
                ((Button) c).pressed();
                ((Button) c).released();
            } else {
                int x = c.getAbsoluteX() + c.getWidth() / 2, y = c.getAbsoluteY() + c.getHeight() / 2;
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
        };
    }

    /// An exact match on the name, the text or the label before one that only contains it, and a control before a
    /// plain label or a title with the same words. Of two controls the one the accessibility tree calls that,
    /// which is what `Sim.java flow` notes down: "Save" and "Save draft" can both be painted as "Save".
    private static Component find(Form f, String label, boolean editable) {
        List<Component> all = new ArrayList<>();
        collect(f, all);
        for (int pass = 0; pass < 6; pass++) {
            boolean controls = pass < 2 || pass == 4;
            for (Component c : all) {
                if (editable != (c instanceof TextArea && ((TextArea) c).isEditable())) continue;
                if (controls && !editable && !(c instanceof Button) && merged(c) == null) continue;
                if (pass == 0 || pass == 2) {
                    if (label.equals(called(c))) return c;
                    continue;
                }
                for (String n : names(c)) {
                    if (pass < 4 ? n.equals(label) : n.contains(label)) return c;
                }
            }
        }
        return null;
    }

    /// The one name `Sim.java` has for `c`: its identifier, else its label.
    private static String called(Component c) {
        for (String s : new String[]{semantics(c, "getIdentifier"), semantics(c, "getLabel"), accessibility(c),
                merged(c)}) {
            if (s != null && !s.isEmpty()) return s.replace('\n', ' ');
        }
        return null;
    }

    private static void collect(Component c, List<Component> out) {
        if (!c.isVisible() || c.isHidden()) return;
        out.add(c);
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) collect(((Container) c).getComponentAt(i), out);
        }
    }

    private static List<String> names(Component c) {
        List<String> out = new ArrayList<>();
        for (String s : new String[]{c.getName(), c instanceof TextArea && ((TextArea) c).isEditable() ? null : text(c),
                c instanceof TextArea ? ((TextArea) c).getHint() : null, accessibility(c),
                semantics(c, "getIdentifier"), semantics(c, "getLabel"), merged(c)}) {
            // A step is one line, so that is how a label of several is written in a flow.
            if (s != null && !s.isEmpty() && !out.contains(s.replace('\n', ' '))) out.add(s.replace('\n', ' '));
        }
        return out;
    }

    /// What the application told the accessibility tree about `c`, which is what `Sim.java flow`
    /// writes into a flow. By name, because a base revision may be on a release without it.
    private static String semantics(Component c, String getter) {
        try {
            Object node = Component.class.getMethod("getSemantics").invoke(c);
            return (String) node.getClass().getMethod(getter).invoke(node);
        } catch (ReflectiveOperationException olderRelease) {
            return null;
        }
    }

    /// Also by name: an older release does not have it, and what a control says is its words then.
    private static String accessibility(Component c) {
        try {
            return (String) Component.class.getMethod("getAccessibilityText").invoke(c);
        } catch (ReflectiveOperationException olderRelease) {
            return c instanceof TextArea && ((TextArea) c).isEditable() ? null : text(c);
        }
    }

    /// The label the accessibility tree gives a container that acts as one control, by its lead
    /// component, and has no words of its own: all the words in it, in the components' order.
    private static String merged(Component c) {
        if (!(c instanceof Container) || c instanceof Form || ((Container) c).getLeadComponent() == null
                || c.getParent() != null && c.getParent().getLeadComponent() == ((Container) c).getLeadComponent()) {
            return null;
        }
        List<String> words = new ArrayList<>();
        wordsIn((Container) c, words);
        return String.join(", ", words.isEmpty() ? words(((Container) c).getLeadComponent(), words) : words);
    }

    /// The words under `c`, without the parts that act on their own, such as a row's delete button.
    private static void wordsIn(Container c, List<String> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component x = c.getComponentAt(i);
            if (!x.isVisible() || x.isHidden() || x.isBlockLead()) continue;
            words(x, out);
            if (x instanceof Container) wordsIn((Container) x, out);
        }
    }

    private static List<String> words(Component c, List<String> out) {
        String own = semantics(c, "getLabel");
        if (own == null || own.isEmpty()) own = accessibility(c);
        if (own != null && !own.isEmpty()) out.add(own);
        return out;
    }

    private static void labels(Component c, TreeSet<String> out) {
        List<Component> all = new ArrayList<>();
        collect(c, all);
        for (Component x : all) {
            if (x instanceof Button || x instanceof TextArea && ((TextArea) x).isEditable() || merged(x) != null) {
                out.addAll(names(x));
            }
        }
    }

    private static void deleteTree(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (java.util.stream.Stream<Path> st = Files.walk(dir)) {
            st.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (java.io.IOException ignore) { }
    }

    /// The names captured so far, each a file name, so no screen replaces another's -- in lower
    /// case, as a file system can take `cart` for `Cart`. This process's and those `--taken`:
    /// UiShots runs each flow in a process of its own, having checked their names (sameShot).
    private static final java.util.Set<String> SHOT = new java.util.HashSet<>();

    /// What the `.error.txt` of each screen that could not be captured says, by its name in lower
    /// case. Such a name is not taken: there is no picture under it.
    private static final java.util.Map<String, String> FAILED = new java.util.HashMap<>();

    /// Why the application has not started, or null.
    private static String notStarted;

    /// Writes the current screen's picture and model, the model ending in `extra`, or an
    /// `.error.txt` saying why it has none, which is also returned.
    private static String shoot(Path dir, String name, int fw, int fh, String extra) throws java.io.IOException {
        String problem = notStarted == null ? "no form is showing" : notStarted;
        try {
            String model = capture(fw, fh, dir.resolve(name + ".png").toString());
            if (model != null) {
                write(dir.resolve(name + ".tsv"), model + extra);
                SHOT.add(name.toLowerCase(java.util.Locale.ROOT));
                return null;
            }
        } catch (IllegalStateException ex) {
            problem = "the screen cannot be painted: " + ex.getMessage();
            ex.printStackTrace();
        }
        // A second failure whose name differs only in case can have the first one's file.
        String told = FAILED.get(name.toLowerCase(java.util.Locale.ROOT));
        String all = (told == null ? "" : told) + problem + "\n";
        FAILED.put(name.toLowerCase(java.util.Locale.ROOT), all);
        write(dir.resolve(name + ".error.txt"), all);
        return problem;
    }

    /// Lays the current form out at the content size, optionally saves a PNG of it,
    /// and returns its model (null when there is no current form).
    private static String capture(int fw, int fh, String pngPath) throws java.io.IOException {
        final StringBuilder out = new StringBuilder();
        final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
        onEdtOrFail(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f == null) return;
            f.setX(0); f.setY(0); f.setWidth(fw); f.setHeight(fh);
            f.revalidate();
            f.layoutContainer();
            out.append("# cn1-form-model v1\n");
            out.append("DISPLAY\t").append(fw).append('\t').append(fh).append('\n');
            out.append("TIME\t").append(System.currentTimeMillis()).append('\n');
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
        style(c, s, out);
        if (c instanceof Container) {
            Container cnt = (Container) c;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                dump(cnt.getComponentAt(i), depth + 1, out);
            }
        }
    }

    /// The look of the system itself. An application with a System, Light and Dark setting calls
    /// setDarkMode(null) in its start, which takes back what was set for this capture. From then on
    /// the simulated device decides, and without one the desktop of whoever runs this.
    private static void systemLook(boolean dark) {
        try {
            java.lang.reflect.Field look = JavaSEPort.class.getDeclaredField("darkMode");
            look.setAccessible(true);
            look.set(JavaSEPort.instance, dark ? Boolean.TRUE : Boolean.FALSE);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            System.err.println("[DumpForm] this release does not let the system's look be set: " + ex);
        }
    }

    /// The S line: what a stylesheet or a setter changes without moving anything.
    private static void style(Component c, Style s, StringBuilder out) {
        boolean selected = c instanceof Button && ((Button) c).isSelected();
        out.append("S\t").append(c.getClass().getName())
           .append('\t').append(hex(s.getFgColor()))
           .append('\t').append(font(s.getFont()))
           .append('\t').append(s.getPaddingTop()).append(',').append(s.getPaddingRightNoRTL())
           .append(',').append(s.getPaddingBottom()).append(',').append(s.getPaddingLeftNoRTL())
           .append('\t').append(s.getMarginTop()).append(',').append(s.getMarginRightNoRTL())
           .append(',').append(s.getMarginBottom()).append(',').append(s.getMarginLeftNoRTL())
           .append('\t').append(s.getAlignment())
           .append('\t').append(s.getOpacity())
           .append('\t').append(s.getTextDecoration())
           .append('\t').append(!c.isEnabled() ? "disabled" : selected ? "selected" : "-")
           .append('\t').append(icon(c))
           .append('\t').append(drawn(s))
           .append('\t').append(value(c))
           .append('\t').append(hint(c))
           .append('\t').append(drawnBy(c, s))
           .append('\n');
    }

    /// What an empty field shows instead of its text.
    private static String hint(Component c) {
        String text = c instanceof TextArea ? ((TextArea) c).getText() : "-";
        return text == null || text.length() == 0 ? nz(oneLine(((TextArea) c).getHint())) : "-";
    }

    /// The class that draws `c`, or "-" when the application gave it a painter: its own class or the
    /// first above it with a method that is given a Graphics. A label the application made a class of
    /// for its listener, or for its size, shows what any label does.
    private static String drawnBy(Component c, Style s) {
        Painter p = s.getBgPainter();
        // The one every component has is a class in Component. A chain of painters can have any in it.
        if (p != null && !p.getClass().getName().startsWith("com.codename1.ui.Component$")) {
            return "-";
        }
        Class<?> k = c.getClass();
        while (k != Component.class && !draws(k)) {
            k = k.getSuperclass();
        }
        return k.getName();
    }

    private static boolean draws(Class<?> k) {
        try {
            for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
                if (Arrays.asList(m.getParameterTypes()).contains(Graphics.class)) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError without) {
            return true;   // a class it names is not there, and what its methods are cannot be told
        }
    }

    /// What a component is set to that is neither words nor a picture.
    private static String value(Component c) {
        String v = c instanceof Slider ? String.valueOf(((Slider) c).getProgress())
                : c instanceof Switch ? ((Switch) c).isValue() ? "on" : "off" : "";
        // hidden is not shown either: setHidden collapses it to nothing where it stands
        return c.isVisible() && !c.isHidden() ? v.isEmpty() ? "-" : v : v.isEmpty() ? "invisible" : "invisible " + v;
    }

    private static String font(com.codename1.ui.Font f) {
        if (f == null) return "-";
        Object n = f.getNativeFont();
        if (n instanceof java.awt.Font) {
            java.awt.Font a = (java.awt.Font) n;
            return a.getFontName().replace('\t', ' ') + "@" + Math.round(a.getSize2D() * 10) / 10.0;
        }
        return f.getFace() + "/" + f.getStyle() + "/" + f.getSize() + "@" + f.getHeight();
    }

    /// Size and checksum of a label's icon or a viewer's picture, so a swapped icon of the same size shows.
    private static String icon(Component c) {
        com.codename1.ui.Image i = c instanceof Label ? ((Label) c).getIcon()
                : c instanceof ImageViewer ? ((ImageViewer) c).getImage() : null;
        if (i == null) return "-";
        // Drawn, because an icon font's glyph, an SVG or a timeline has no pixels to read; a large
        // one is drawn smaller.
        int w = Math.max(1, Math.min(256, i.getWidth()));
        int h = Math.max(1, Math.min(256, i.getHeight()));
        com.codename1.ui.Image drawn = com.codename1.ui.Image.createImage(w, h, 0);
        drawn.getGraphics().drawImage(i, 0, 0, w, h);
        return i.getWidth() + "x" + i.getHeight() + ":" + crc(drawn.getRGB());
    }

    /// What the border draws and what the background does, as two checksums: neither a type nor
    /// a colour tells one corner radius, shadow, picture or gradient from another. Drawn on a
    /// component of one size, so that one which only grew is not restyled as well.
    private static String drawn(Style s) {
        Style border = plain(s);
        border.setBgImage(null);
        border.setBackgroundType(Style.BACKGROUND_NONE);
        Style background = plain(s);
        background.setBorder(null);
        return checksum(border) + "\t" + checksum(background);
    }

    /// A copy of `s` without what the other fields say.
    private static Style plain(Style s) {
        Style own = new Style(s);
        own.setBgPainter(null);
        own.setBgColor(0x808080);
        own.setFgColor(0);
        own.setBgTransparency(255);
        own.setOpacity(255);
        return own;
    }

    private static String checksum(Style s) {
        Label on = new Label();
        on.setUnselectedStyle(s);
        on.setWidth(120);
        on.setHeight(80);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(120, 80, 0);
        try {
            on.paintComponent(img.getGraphics(), true);
        } catch (RuntimeException ex) {
            return "-";   // a border or a painter that only works where the application put it
        }
        int[] rgb = img.getRGB();
        boolean plain = true;
        for (int p : rgb) {
            plain &= p == rgb[0];
        }
        return plain ? "-" : crc(rgb);
    }

    private static String crc(int[] rgb) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        for (int p : rgb) {
            crc.update(p >>> 24);
            crc.update(p >> 16);
            crc.update(p >> 8);
            crc.update(p);
        }
        return Long.toHexString(crc.getValue());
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
        else if (c instanceof TextArea) t = shown((TextArea) c);
        return oneLine(t);
    }

    /// What is typed in, unless the field hides it: a model is kept in files and shown to others. How long
    /// it is stays in the picture alone.
    private static String shown(TextArea t) {
        return (t.getConstraint() & TextArea.PASSWORD) == 0 || t.getText() == null || t.getText().isEmpty()
                ? t.getText() : "********";
    }

    private static String oneLine(String t) {
        return t == null ? "" : t.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static String hex(int rgb) {
        return String.format("%06x", rgb & 0xffffff);
    }

    private static String nz(String s) {
        return (s == null || s.isEmpty()) ? "-" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static void usage() {
        System.err.println("Usage: java -cp <project-cp> tools/DumpForm.java <MainClass> [--width N] [--height N] [--ppmm N]"
                + " [--dark] [--platform ios|android] [--out FILE] [--png FILE] [--forms A,B --shots-dir DIR] [--flow FILE --shots-dir DIR]"
                + " [--tour CLASS --shots-dir DIR] [--stable] [--no-films] [--transitions] [--uiids-out FILE]");
        System.exit(2);
    }
}
