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

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/// The default screenshots of an app, in one command: every screen at phone and
/// desktop size, in light and dark mode, with both UI linters run over the result.
/// It is the "look at every screen before calling UI work done" step, automated.
///
/// What it does:
///   1. finds the screens: the form the app starts on, plus every public `Form`
///      subclass with a public no-arg constructor in the compiled classes (dialogs
///      excluded; `--forms` overrides the list);
///   2. runs `tools/DumpForm.java` once per size and mode -- the app's own
///      `init`/`runApp` first, so app state exists, then each form in turn --
///      writing `<out>/<size>-<mode>/<Form>.png` and the form model `.tsv`;
///   3. writes `<out>/contact-<size>.png`, one row per screen with light and dark
///      side by side (one image to look at), and `<out>/index.html`;
///   4. runs `tools/GuiLint.java` over every model and `tools/UiLint.java` over the
///      classes with the UIIDs the running theme defines (`<out>/lint.txt`).
///
/// Usage (the project + Codename One jars on the classpath, as for DumpForm):
///     CP="common/target/classes:$(mvn -q -pl common dependency:build-classpath \
///           -Dmdep.outputFile=/dev/stdout | tail -1)"
///     java tools/UiShots.java com.example.myapp.MyApp --cp "$CP" [--classes common/target/classes]
///          [--out target/ui-shots] [--forms com.example.A,com.example.B]
///          [--sizes phone=390x844@6,desktop=1280x800@3.78] [--modes light,dark]
///          [--tour com.example.myapp.ScreenTour] [--allow RULE:UIID,...]
///   `--tour` names a class that opens the screens a Form list cannot reach (an
///   editor with a file in it, dialogs, panels); see `DumpForm`'s `--tour` for the
///   contract. Put it in the test sources and add their output to `--cp`.
///   `--allow` is passed to GuiLint: a finding made on purpose, by rule and exact
///   UIID (see GuiLint). An anonymous or local Form subclass is never a screen of
///   its own and is not listed.
///   A size is `name=WIDTHxHEIGHT@PIXELS_PER_MM`; fixing the density keeps shots
///   identical across machines. A form whose constructor needs arguments, or throws,
///   is listed as skipped -- show it from the app and capture it with DumpForm.
///   It opens a window per run: on a Linux server run it under `xvfb-run`.
///
/// Exit codes: 0 every screen captured and both linters clean, 1 findings or
/// skipped screens, 2 usage / boot error.
public class UiShots {

    public static void main(String[] args) throws Exception {
        String main = null, cp = null, classes = "common/target/classes", out = "target/ui-shots", tools = null;
        String sizesArg = "phone=390x844@6,desktop=1280x800@3.78", modesArg = "light,dark";
        List<String> forms = null;
        String tour = null, allow = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--cp": cp = args[++i]; break;
                case "--classes": classes = args[++i]; break;
                case "--out": out = args[++i]; break;
                case "--tools": tools = args[++i]; break;
                case "--sizes": sizesArg = args[++i]; break;
                case "--modes": modesArg = args[++i]; break;
                case "--tour": tour = args[++i]; break;
                case "--allow": allow = args[++i]; break;
                case "--forms":
                    forms = new ArrayList<>();
                    for (String f : args[++i].split(",")) if (!f.isBlank()) forms.add(f.trim());
                    break;
                default:
                    if (args[i].startsWith("--")) usage();
                    main = args[i];
            }
        }
        if (main == null || cp == null) usage();
        Path toolsDir = findTools(tools);
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        TreeSet<String> notShown = new TreeSet<>();
        if (forms == null) forms = discoverForms(Paths.get(classes), cp, notShown);
        System.out.println("UiShots: " + (forms.size() + 1) + " screens (start form + " + forms.size() + " Form classes)");

        Map<String, String[]> sizes = new LinkedHashMap<>();
        for (String s : sizesArg.split(",")) {
            String[] kv = s.split("=");
            String[] dim = kv[1].split("@");
            String[] wh = dim[0].split("x");
            sizes.put(kv[0], new String[]{wh[0], wh[1], dim.length > 1 ? dim[1] : "-1"});
        }
        String[] modes = modesArg.split(",");
        String java = ProcessHandle.current().info().command().orElse("java");
        Path uiids = outDir.resolve("theme-uiids.txt");
        // regenerated on every run: the theme may have changed since the last one
        Files.deleteIfExists(uiids);
        boolean uiidsAsked = false;
        boolean bootFailed = false;
        for (var size : sizes.entrySet()) {
            for (String mode : modes) {
                Path dir = outDir.resolve(size.getKey() + "-" + mode);
                clear(dir);   // a screen that is no longer produced must not show last run's picture
                List<String> cmd = new ArrayList<>(List.of(java, "-cp", cp,
                        toolsDir.resolve("DumpForm.java").toString(), main,
                        "--width", size.getValue()[0], "--height", size.getValue()[1],
                        "--ppmm", size.getValue()[2], "--shots-dir", dir.toString()));
                if (!forms.isEmpty()) { cmd.add("--forms"); cmd.add(String.join(",", forms)); }
                if (mode.equals("dark")) cmd.add("--dark");
                if (tour != null) { cmd.add("--tour"); cmd.add(tour); }
                if (!uiidsAsked) { cmd.add("--uiids-out"); cmd.add(uiids.toString()); uiidsAsked = true; }
                System.out.println("UiShots: capturing " + size.getKey() + " / " + mode + " ...");
                Path log = outDir.resolve(size.getKey() + "-" + mode + ".log");
                int rc = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start().waitFor();
                if (rc != 0 || !Files.exists(dir.resolve("_start.png"))) {
                    System.out.println("UiShots: the app did not boot for " + size.getKey() + "/" + mode + " -- see " + log);
                    bootFailed = true;
                }
            }
        }
        if (bootFailed) System.exit(2);

        // screens in a stable order: start first, then by name
        TreeSet<String> skipped = new TreeSet<>(notShown);
        List<String> screens = new ArrayList<>();
        screens.add("_start");
        for (String f : forms) screens.add(screenName(f, forms));
        if (tour != null) {
            // the tour's screens, in its order, from the first run that listed them
            LinkedHashSet<String> toured = new LinkedHashSet<>();
            for (var size : sizes.keySet()) for (String mode : modes) {
                Path order = outDir.resolve(size + "-" + mode).resolve("_tour.txt");
                if (Files.exists(order)) {
                    for (String l : Files.readAllLines(order)) if (!l.isBlank()) toured.add(l.trim());
                } else {
                    skipped.add("_tour (" + size + "/" + mode + ")");
                }
            }
            screens.addAll(toured);
            for (var size : sizes.keySet()) for (String mode : modes) {
                Path d = outDir.resolve(size + "-" + mode);
                if (!Files.isDirectory(d)) continue;
                try (Stream<Path> st = Files.list(d)) {
                    st.map(p -> p.getFileName().toString())
                            .filter(n -> n.startsWith("tour-step-") || n.equals("_tour.error.txt"))
                            .forEach(n -> skipped.add(n.replace(".error.txt", "") + " (" + size + "/" + mode + ")"));
                }
            }
        }
        for (String s : screens) {
            for (var size : sizes.keySet()) for (String mode : modes) {
                if (!Files.exists(outDir.resolve(size + "-" + mode).resolve(s + ".png"))) skipped.add(s);
            }
        }
        for (var size : sizes.keySet()) contactSheet(outDir, size, modes, screens);
        index(outDir, sizes.keySet(), modes, screens, skipped);

        // both linters, into one report
        StringBuilder report = new StringBuilder();
        List<String> models = new ArrayList<>();
        try (Stream<Path> st = Files.walk(outDir)) {
            st.filter(p -> p.toString().endsWith(".tsv")).sorted().forEach(p -> models.add(p.toString()));
        }
        if (allow != null) { models.add(0, allow); models.add(0, "--allow"); }
        int guiRc = run(report, "GuiLint", java, toolsDir, models);
        List<String> uiArgs = new ArrayList<>(List.of(classes, "--theme-uiids", uiids.toString()));
        int uiRc = run(report, "UiLint", java, toolsDir, uiArgs);
        if (!skipped.isEmpty()) {
            report.append("\n== skipped screens (constructor needs arguments or threw; see the .error.txt files)\n");
            for (String s : skipped) report.append(s).append('\n');
        }
        Files.writeString(outDir.resolve("lint.txt"), report.toString());
        System.out.print(report);
        System.out.println("UiShots: look at " + outDir.resolve("contact-" + sizes.keySet().iterator().next() + ".png")
                + " (and the other contact sheets); index: " + outDir.resolve("index.html"));
        System.exit(guiRc != 0 || uiRc != 0 || !skipped.isEmpty() ? 1 : 0);
    }

    /// The file name of a screen; DumpForm.screenName computes the same. The simple
    /// name, unless another listed form shares it (two packages), then the full name.
    static String screenName(String cls, List<String> all) {
        String simple = cls.substring(cls.lastIndexOf('.') + 1);
        int same = 0;
        for (String o : all) if (o.substring(o.lastIndexOf('.') + 1).equals(simple)) same++;
        return (same > 1 ? cls.replace('.', '_') : simple).replace('$', '_');
    }

    static void clear(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> st = Files.list(dir)) {
            for (Path p : (Iterable<Path>) st::iterator) {
                String n = p.getFileName().toString();
                if (n.endsWith(".png") || n.endsWith(".tsv") || n.endsWith(".error.txt") || n.equals("_tour.txt")) Files.delete(p);
            }
        }
    }

    static void usage() {
        System.err.println("Usage: java UiShots.java <MainClass> --cp <project-classpath> [--classes DIR] [--out DIR]"
                + " [--forms A,B] [--tour CLASS] [--sizes name=WxH@ppmm,...] [--modes light,dark] [--tools DIR]");
        System.exit(2);
    }

    static Path findTools(String given) {
        List<String> candidates = new ArrayList<>();
        if (given != null) candidates.add(given);
        // Source-file mode: the directory this tool was started from holds DumpForm too.
        for (String a : ProcessHandle.current().info().arguments().orElse(new String[0])) {
            if (a.endsWith("UiShots.java")) {
                Path dir = Paths.get(a).toAbsolutePath().getParent();
                if (dir != null) candidates.add(dir.toString());
            }
        }
        candidates.addAll(List.of("tools", ".agent-skills/codename-one/tools", ".claude/skills/codename-one/tools",
                ".agents/skills/codename-one/tools"));
        for (String c : candidates) {
            if (Files.isRegularFile(Paths.get(c, "DumpForm.java"))) return Paths.get(c);
        }
        System.err.println("UiShots: cannot find DumpForm.java next to this tool; pass --tools <skill>/tools");
        System.exit(2);
        return null;
    }

    static int run(StringBuilder report, String tool, String java, Path toolsDir, List<String> toolArgs)
            throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(java, toolsDir.resolve(tool + ".java").toString()));
        cmd.addAll(toolArgs);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String text = new String(p.getInputStream().readAllBytes());
        int rc = p.waitFor();
        report.append("== ").append(tool).append(rc == 0 ? " (clean)" : "").append('\n').append(text);
        if (!text.endsWith("\n")) report.append('\n');
        return rc;
    }

    // ------------------------------------------------------------ discovery
    /// Every public, concrete Form subclass with a public no-arg constructor,
    /// read from the class files (super chains resolved inside the app's classes).
    static List<String> discoverForms(Path classes, String cp, TreeSet<String> notShown) throws IOException {
        Map<String, String[]> info = new HashMap<>();   // name -> {super, "1" if public concrete with ()V}
        Set<String> app = new HashSet<>();
        if (!Files.isDirectory(classes)) {
            System.err.println("UiShots: no classes at " + classes + " (build first, or pass --classes)");
            System.exit(2);
        }
        try (Stream<Path> st = Files.walk(classes)) {
            for (Path p : (Iterable<Path>) st.filter(x -> x.toString().endsWith(".class"))::iterator) {
                String[] r = read(Files.readAllBytes(p));
                if (r != null) { info.put(r[0], new String[]{r[1], r[2]}); app.add(r[0]); }
            }
        }
        // A form may extend a base class from a library (a cn1lib, another module):
        // read the super chains of the class path's jars and directories too.
        for (String entry : cp.split(java.io.File.pathSeparator)) {
            Path e = Paths.get(entry);
            if (Files.isDirectory(e) && !e.toAbsolutePath().equals(classes.toAbsolutePath())) {
                try (Stream<Path> st = Files.walk(e)) {
                    for (Path p : (Iterable<Path>) st.filter(x -> x.toString().endsWith(".class"))::iterator) {
                        String[] r = read(Files.readAllBytes(p));
                        if (r != null) info.putIfAbsent(r[0], new String[]{r[1], "0"});
                    }
                }
            } else if (entry.endsWith(".jar") && Files.isRegularFile(e)) {
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(e.toFile())) {
                    for (var en : java.util.Collections.list(z.entries())) {
                        if (!en.getName().endsWith(".class") || en.getName().startsWith("com/codename1/")) continue;
                        try (java.io.InputStream in = z.getInputStream(en)) {
                            String[] r = read(in.readAllBytes());
                            if (r != null) info.putIfAbsent(r[0], new String[]{r[1], "0"});
                        }
                    }
                }
            }
        }
        TreeSet<String> unresolved = new TreeSet<>();
        List<String> out = new ArrayList<>();
        TreeSet<String> needsArgs = new TreeSet<>();
        for (var e : info.entrySet()) {
            if (!app.contains(e.getKey())) continue;
            // an anonymous or local class (Outer$1, Outer$1Local) has no name to
            // construct it by: it is a part of the screen its outer class opens
            String simple = e.getKey().substring(e.getKey().lastIndexOf('/') + 1);
            int dollar = simple.lastIndexOf('$');
            if (dollar >= 0 && dollar + 1 < simple.length() && Character.isDigit(simple.charAt(dollar + 1))) continue;
            String s = e.getValue()[0];
            boolean form = false;
            for (int guard = 0; s != null && guard < 32; guard++) {
                if (s.equals("com/codename1/ui/Form")) { form = true; break; }
                if (s.equals("com/codename1/ui/Dialog")) break;
                String[] up = info.get(s);
                if (up == null && !s.startsWith("com/codename1/") && !s.startsWith("java/")) unresolved.add(e.getKey()
                        .replace('/', '.') + " (extends " + s.replace('/', '.') + ")");
                s = up == null ? null : up[0];
            }
            if (!form) continue;
            if (e.getValue()[1].equals("1")) out.add(e.getKey().replace('/', '.'));
            else needsArgs.add(e.getKey().replace('/', '.'));
        }
        out.sort(null);
        for (String n : needsArgs) {
            System.out.println("UiShots: not shown (abstract or no public no-arg constructor): " + n
                    + " -- capture it from the app with DumpForm, or list a no-arg subclass with --forms");
            notShown.add(n.substring(n.lastIndexOf('.') + 1) + " (needs constructor arguments)");
        }
        for (String u : unresolved) {
            System.out.println("UiShots: cannot tell whether " + u + " is a Form: its superclass is not on --cp."
                    + " List it with --forms if it is a screen.");
        }
        return out;
    }

    /// {this, super, "1"|"0"} for a class file, or null.
    static String[] read(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(b));
        if (in.readInt() != 0xCAFEBABE) return null;
        in.readInt();
        int n = in.readUnsignedShort();
        String[] utf = new String[n];
        int[] cls = new int[n];
        for (int i = 1; i < n; i++) {
            int t = in.readUnsignedByte();
            switch (t) {
                case 1: utf[i] = in.readUTF(); break;
                case 3: case 4: in.readInt(); break;
                case 5: case 6: in.readLong(); i++; break;
                case 7: cls[i] = in.readUnsignedShort(); break;
                case 8: case 16: case 19: case 20: in.readUnsignedShort(); break;
                case 9: case 10: case 11: case 12: case 17: case 18: in.readInt(); break;
                case 15: in.readUnsignedByte(); in.readUnsignedShort(); break;
                default: return null;
            }
        }
        int access = in.readUnsignedShort();
        String self = utf[cls[in.readUnsignedShort()]];
        int sup = in.readUnsignedShort();
        String superName = sup == 0 ? null : utf[cls[sup]];
        in.skipBytes(2 * in.readUnsignedShort());
        int fields = in.readUnsignedShort();
        for (int i = 0; i < fields; i++) { in.skipBytes(6); skipAttrs(in); }
        boolean noArg = false;
        int methods = in.readUnsignedShort();
        for (int i = 0; i < methods; i++) {
            int ma = in.readUnsignedShort();
            String name = utf[in.readUnsignedShort()], desc = utf[in.readUnsignedShort()];
            if (name.equals("<init>") && desc.equals("()V") && (ma & 1) != 0) noArg = true;
            skipAttrs(in);
        }
        boolean ok = (access & 0x0001) != 0 && (access & 0x0400) == 0 && (access & 0x0200) == 0 && noArg;
        return new String[]{self, superName, ok ? "1" : "0"};
    }

    static void skipAttrs(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        for (int i = 0; i < n; i++) { in.readUnsignedShort(); in.skipBytes(in.readInt()); }
    }

    // ------------------------------------------------------------ output
    static void contactSheet(Path outDir, String size, String[] modes, List<String> screens) throws IOException {
        int thumbW = 0, thumbH = 0;
        Map<String, BufferedImage> imgs = new HashMap<>();
        for (String s : screens) for (String m : modes) {
            File f = outDir.resolve(size + "-" + m).resolve(s + ".png").toFile();
            if (!f.exists()) continue;
            BufferedImage im = ImageIO.read(f);
            imgs.put(s + "|" + m, im);
            thumbW = Math.max(thumbW, im.getWidth());
            thumbH = Math.max(thumbH, im.getHeight());
        }
        if (imgs.isEmpty()) return;
        // scale so a row (all modes) is at most 1600 px wide
        double scale = Math.min(1.0, 1600.0 / (thumbW * modes.length + 16 * modes.length));
        int tw = (int) (thumbW * scale), th = (int) (thumbH * scale), label = 28, gap = 16;
        int cols = modes.length;
        int height = gap;
        for (String s : screens) {
            boolean any = false;
            for (String m : modes) any |= imgs.containsKey(s + "|" + m);
            height += (any ? th : 48) + label + gap;
        }
        BufferedImage sheet = new BufferedImage(cols * (tw + gap) + gap, height,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x808890));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        int y = gap;
        for (String s : screens) {
            boolean any = false;
            for (String m : modes) any |= imgs.containsKey(s + "|" + m);
            int rowH = any ? th : 48;
            for (int c = 0; c < cols; c++) {
                int x = gap + c * (tw + gap);
                g.setColor(Color.WHITE);
                g.drawString((s.equals("_start") ? "start form" : s) + "  (" + modes[c] + ")", x, y + 18);
                BufferedImage im = imgs.get(s + "|" + modes[c]);
                if (im != null) {
                    g.drawImage(im, x, y + label, (int) (im.getWidth() * scale), (int) (im.getHeight() * scale), null);
                } else {
                    g.setColor(new Color(0x40454d));
                    g.fillRect(x, y + label, tw, rowH);
                    g.setColor(Color.WHITE);
                    g.drawString("not captured", x + 12, y + label + 30);
                }
            }
            y += rowH + label + gap;
        }
        g.dispose();
        ImageIO.write(sheet, "png", outDir.resolve("contact-" + size + ".png").toFile());
    }

    static void index(Path outDir, Iterable<String> sizes, String[] modes, List<String> screens, TreeSet<String> skipped)
            throws IOException {
        StringBuilder h = new StringBuilder("<!doctype html><meta charset=utf-8><title>UI shots</title>"
                + "<style>body{font:14px sans-serif;background:#f3f4f7;margin:16px}figure{display:inline-block;"
                + "margin:8px;vertical-align:top}img{max-width:360px;border:1px solid #ccd}h2{margin-top:32px}</style>");
        for (String s : screens) {
            h.append("<h2>").append(s.equals("_start") ? "start form" : s)
                    .append(skipped.contains(s) ? " (not captured everywhere)" : "").append("</h2>");
            for (String size : sizes) for (String m : modes) {
                String rel = size + "-" + m + "/" + s + ".png";
                if (Files.exists(outDir.resolve(rel))) {
                    h.append("<figure><img src=\"").append(rel).append("\" alt=\"").append(s).append(' ')
                            .append(size).append(' ').append(m).append("\"><figcaption>").append(size).append(' ')
                            .append(m).append("</figcaption></figure>");
                }
            }
        }
        Files.writeString(outDir.resolve("index.html"), h.toString());
    }
}
