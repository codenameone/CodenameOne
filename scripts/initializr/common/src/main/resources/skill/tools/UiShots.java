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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
///   identical across machines. With `:ios` or `:android` after it the app runs as on a
///   device of that platform, native theme included, as under a simulator skin; without,
///   as a desktop app. A form whose constructor needs arguments, or throws,
///   is listed as skipped -- reach it with a flow, a file of steps (`--flows DIR` plays
///   every `*.flow` in it; the steps are described in DumpForm.java) that also covers
///   screens which need a tap or some data first. A flow's shots are screens named
///   `<flow>.<shot>`.
///   Nothing is shown on the desktop, but the captures need a display: on a Linux
///   server run it under `xvfb-run`.
///
///   A flow's `film <Name> = <step>` films what the step starts, with `--stable`, into `<flow>.<Name>.film`
///   beside the picture of the screen it ends on (light mode only, when both are captured);
///   `--transitions` films how each form comes up too.
///
///   `--stable` is for shots that will be compared with another run's, and is how
///   `cn1:ui-diff` runs this tool: a frozen animation clock, storage that starts empty,
///   and one locale and time zone. `--no-lint` leaves out the linters, the sheets
///   and the index, and `--jobs N` captures N sizes, modes and flows at a time (default: one, since they share the
///   application's storage; with `--stable`, where each has its own, half the processors, up to 6).
///   `--cp @FILE` reads the class path from a file. `<out>/screens.tsv` lists every
///   screen: name, start|form|flow|tour, class, flow file or tour class, and `ok` or why it is missing.
///
/// Exit codes: 0 every screen captured and both linters clean, 1 findings or
/// skipped screens, 2 usage / boot error.
public class UiShots {

    public static void main(String[] args) throws Exception {
        String main = null, cp = null, classes = "common/target/classes", out = "target/ui-shots", tools = null;
        String flowsDir = null;
        boolean stable = false, lint = true, transitions = false;
        int jobs = 0;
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
                case "--flows": flowsDir = args[++i]; break;
                case "--stable": stable = true; break;
                case "--transitions": transitions = true; break;
                case "--no-lint": lint = false; break;
                case "--jobs": jobs = Math.max(1, Integer.parseInt(args[++i])); break;
                case "--forms":
                    forms = list(args[++i]);
                    break;
                default:
                    if (args[i].startsWith("--")) usage();
                    main = args[i];
            }
        }
        if (main == null || cp == null) usage();
        // Each capture of a --stable run has storage of its own. The others share one directory,
        // as one application would find it, and two at a time would read each other's half-written files.
        if (jobs == 0) jobs = stable ? Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 2)) : 1;
        if (cp.startsWith("@")) cp = Files.readString(Paths.get(cp.substring(1))).trim();
        Path toolsDir = findTools(tools);
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        TreeSet<String> notShown = new TreeSet<>();
        if (forms == null) forms = discoverForms(classes, cp, notShown);
        List<Path> flows = new ArrayList<>();
        if (flowsDir != null && Files.isDirectory(Paths.get(flowsDir))) {
            try (Stream<Path> st = Files.list(Paths.get(flowsDir))) {
                st.filter(p -> p.toString().endsWith(".flow")).sorted().forEach(flows::add);
            }
        }
        String taken = sameShot(flows);
        if (taken != null) {
            System.err.println("UiShots: " + taken);
            System.exit(2);
        }
        Map<String, Path> flowShots = new LinkedHashMap<>();
        for (Path flow : flows) {
            for (String l : steps(flow)) {
                String[] step = parts(l);
                if (isPicture(step[0])) flowShots.put(flowShot(flow, pictureName(l)), flow);
            }
        }
        System.out.println("UiShots: " + (forms.size() + 1) + " screens (start form + " + forms.size() + " Form classes)"
                + (flows.isEmpty() ? "" : " and " + flows.size() + " flows"));

        Map<String, String[]> sizes = new LinkedHashMap<>();
        for (String s : list(sizesArg)) {
            if (!s.matches("[^\\s=,/]+=\\d+x\\d+(@\\d+(\\.\\d+)?)?(:(ios|and(roid)?))?")) {
                System.err.println("UiShots: --sizes takes sizes such as phone=390x844@6:ios, with ios or android at"
                        + " the end or nothing, not \"" + s + "\"");
                System.exit(2);
            }
            String[] kv = s.split("=");
            String[] platform = kv[1].split(":");
            String[] dim = platform[0].split("@");
            String[] wh = dim[0].split("x");
            sizes.put(kv[0], new String[]{wh[0], wh[1], dim.length > 1 ? dim[1] : "-1",
                    platform.length > 1 ? platform[1] : ""});
        }
        String[] modes = new LinkedHashSet<>(list(modesArg)).toArray(new String[0]);
        if (modes.length == 0 || !List.of("light", "dark").containsAll(List.of(modes))) {
            System.err.println("UiShots: --modes takes light, dark or both, not \"" + modesArg + "\"");
            System.exit(2);
        }
        String java = ProcessHandle.current().info().command().orElse("java");
        Path uiids = outDir.resolve("theme-uiids.txt");
        // regenerated on every run: the theme may have changed since the last one
        Files.deleteIfExists(uiids);
        List<String> jvm = new ArrayList<>(List.of(java, "-Dapple.awt.UIElement=true"));
        if (stable) jvm.addAll(List.of("-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC"));
        // The tool is compiled once here; started from source, every process compiles it again.
        // These processes are short, so the quick compiler alone beats warming up the other.
        Path compiled = compile(toolsDir.resolve("DumpForm.java"), cp, outDir.toAbsolutePath().resolve("tool-classes"));
        String all = compiled + File.pathSeparator + cp;
        jvm.add("-XX:TieredStopAtLevel=1");
        if (all.length() > 8_000 && StandardCharsets.US_ASCII.newEncoder().canEncode(all)) {
            // Through a file: a long one does not fit a Windows command line. Only in ASCII, as
            // the launcher reads that file in whatever character set the system has.
            Path cpArgs = outDir.toAbsolutePath().resolve("classpath.args");
            Files.writeString(cpArgs, "-cp \"" + all.replace("\\", "\\\\") + "\"\n");
            jvm.add("@" + cpArgs);
        } else {
            jvm.addAll(List.of("-cp", all));
        }
        jvm.addAll(List.of("DumpForm", main));
        if (stable) jvm.add("--stable");
        if (transitions) jvm.add("--transitions");
        boolean uiidsAsked = !lint;
        List<Callable<String>> work = new ArrayList<>();
        for (var size : sizes.entrySet()) {
            for (String mode : modes) {
                String variant = size.getKey() + "-" + mode;
                Path dir = outDir.resolve(variant);
                Files.createDirectories(dir);
                clear(dir);   // a screen that is no longer produced must not show last run's picture
                List<String> cmd = new ArrayList<>(jvm);
                cmd.addAll(List.of("--width", size.getValue()[0], "--height", size.getValue()[1],
                        "--ppmm", size.getValue()[2], "--shots-dir", dir.toString()));
                if (mode.equals("dark")) cmd.add("--dark");
                // Things move in dark mode as they do in light, and filming takes longer than the rest.
                if (mode.equals("dark") && modes.length > 1) cmd.add("--no-films");
                if (!size.getValue()[3].isEmpty()) { cmd.add("--platform"); cmd.add(size.getValue()[3]); }
                for (Path flow : flows) {
                    List<String> fc = new ArrayList<>(cmd);
                    fc.addAll(List.of("--flow", flow.toString()));
                    String name = variant + "-" + baseName(flow);
                    work.add(() -> { launch(fc, outDir.resolve(name + ".log")); return null; });
                }
                // The tour runs once per size and mode, after the forms; a flow's process has no use for it.
                if (tour != null) {
                    cmd.addAll(List.of("--tour", tour));
                    if (!flowShots.isEmpty()) cmd.addAll(List.of("--taken", String.join("/", flowShots.keySet())));
                }
                if (!uiidsAsked) { cmd.add("--uiids-out"); cmd.add(uiids.toString()); uiidsAsked = true; }
                List<String> every = forms;
                work.add(() -> {
                    System.out.println("UiShots: capturing " + variant.replace("-", " / ") + " ...");
                    Path log = outDir.resolve(variant + ".log");
                    int rc = launch(withForms(cmd, every, every), log);
                    // A form that blocks the EDT ends the process. Those after it get one of their own.
                    for (List<String> left = started(dir) ? missing(dir, every, every) : List.of(); !left.isEmpty();) {
                        System.out.println("UiShots: " + variant + " ended early, with " + left.size()
                                + " screens to go -- see " + log);
                        log = outDir.resolve(variant + "-" + left.size() + ".log");
                        rc = launch(withForms(cmd, left, every), log);
                        List<String> still = missing(dir, left, every);
                        if (still.size() == left.size()) break;
                        left = still;
                    }
                    if (started(dir)) {
                        // It started; a screen it then failed on is listed with its reason.
                        if (rc != 0) System.out.println("UiShots: " + variant + " ended early -- see " + log);
                        return null;
                    }
                    return "UiShots: the app did not boot for " + variant + " -- see " + log;
                });
            }
        }
        boolean bootFailed = false;
        ExecutorService pool = Executors.newFixedThreadPool(jobs);
        try {
            for (Future<String> f : pool.invokeAll(work)) {
                if (f.get() != null) { System.out.println(f.get()); bootFailed = true; }
            }
        } finally {
            pool.shutdownNow();
        }
        if (bootFailed) System.exit(2);

        // screens in a stable order: start first, then by name
        List<String> screens = new ArrayList<>();
        Set<String> toured = new LinkedHashSet<>();
        screens.add("_start");
        for (String f : forms) screens.add(screenName(f, forms));
        screens.addAll(flowShots.keySet());
        TreeSet<String> skipped = new TreeSet<>();
        for (String n : notShown) skipped.add(hiddenName(n, forms, notShown) + " " + NOT_SHOWN);
        if (tour != null) {
            // the tour's screens, in its order, from every run that listed them; the list of a run
            // that did not get to the end of the tour has no "*" after them
            for (var size : sizes.keySet()) for (String mode : modes) {
                Path order = outDir.resolve(size + "-" + mode).resolve("_tour.txt");
                boolean ended = false;
                if (Files.exists(order)) {
                    for (String l : Files.readAllLines(order)) {
                        if (l.equals("*")) ended = true;
                        else if (!l.isBlank()) toured.add(l.trim());
                    }
                }
                if (!ended) skipped.add("_tour (" + size + "/" + mode + ")");
            }
            for (String s : toured) if (!screens.contains(s)) screens.add(s);
            for (var size : sizes.keySet()) for (String mode : modes) {
                Path d = outDir.resolve(size + "-" + mode);
                if (!Files.isDirectory(d)) continue;
                try (Stream<Path> st = Files.list(d)) {
                    st.map(p -> p.getFileName().toString())
                            .filter(n -> n.startsWith("tour-step-") && n.endsWith(".error.txt") || n.equals("_tour.error.txt"))
                            .forEach(n -> skipped.add(n.replace(".error.txt", "") + " (" + size + "/" + mode + ")"));
                }
            }
        }
        for (String s : screens) {
            for (var size : sizes.keySet()) for (String mode : modes) {
                Path d = outDir.resolve(size + "-" + mode);
                // an error beside a picture is another step's, which failed under the same name
                if (!Files.exists(d.resolve(s + ".png")) || Files.exists(d.resolve(s + ".error.txt"))) skipped.add(s);
            }
        }
        screenList(outDir, sizes.keySet(), modes, forms, flowShots, tour, toured, screens, notShown);
        if (!lint) {
            // A failed tour step is skipped but is no screen.
            long captured = screens.stream().filter(s -> !skipped.contains(s)).count();
            System.out.println("UiShots: " + captured + " screens captured, "
                    + skipped.size() + " skipped; list: " + outDir.resolve("screens.tsv"));
            System.exit(skipped.isEmpty() ? 0 : 1);
        }

        for (var size : sizes.keySet()) contactSheet(outDir, size, modes, screens);
        index(outDir, sizes.keySet(), modes, screens, skipped);

        // both linters, into one report
        StringBuilder report = new StringBuilder();
        List<String> models = new ArrayList<>();
        try (Stream<Path> st = Files.walk(outDir)) {
            // Not the list of screens, which is no screen.
            st.filter(p -> p.toString().endsWith(".tsv") && !p.endsWith("screens.tsv")
                            && !p.getParent().toString().endsWith(".film")).sorted()
                    .forEach(p -> models.add(p.toString()));
        }
        if (allow != null) { models.add(0, allow); models.add(0, "--allow"); }
        int guiRc = run(report, "GuiLint", java, toolsDir, models);
        List<String> uiArgs = new ArrayList<>(List.of("--theme-uiids", uiids.toString()));
        for (Path dir : classDirs(classes)) uiArgs.add(dir.toString());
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

    /// As `screenName` for a form that is not shown: captured ones have the simple names first.
    static String hiddenName(String cls, List<String> shown, TreeSet<String> notShown) {
        List<String> all = new ArrayList<>(notShown);
        all.addAll(shown);
        return screenName(cls, all);
    }

    /// The command that captures `forms`, every one named as it is among `all`.
    static List<String> withForms(List<String> cmd, List<String> forms, List<String> all) {
        List<String> out = new ArrayList<>(cmd);
        if (!forms.isEmpty()) out.addAll(List.of("--forms", String.join(",", forms), "--names", String.join(",", all)));
        return out;
    }

    /// The lines of a flow, without the mark some editors on Windows put before the first.
    static List<String> steps(Path flow) throws IOException {
        List<String> lines = Files.readAllLines(flow);
        if (!lines.isEmpty() && lines.get(0).startsWith("\uFEFF")) lines.set(0, lines.get(0).substring(1));
        return lines;
    }

    /// The first word of a flow's line and the rest. DumpForm.parts does the same.
    static String[] parts(String line) {
        String[] p = line.trim().split("\\s+", 2);
        return new String[]{p[0], p.length < 2 ? "" : p[1]};
    }

    static boolean isPicture(String verb) { return verb.equals("shot") || verb.equals("film"); }

    /// What a `shot` or a `film` calls its picture. DumpForm.pictureName does the same.
    static String pictureName(String line) {
        String[] p = parts(line);
        int eq = p[1].indexOf(" = ");
        return p[0].equals("film") && eq >= 0 ? p[1].substring(0, eq).trim() : p[1];
    }

    /// What is wrong with the names of the shots in `flows`, or null. Of two with one name only the last would
    /// be there to look at, and a file system can take `cart` for `Cart`.
    static String sameShot(List<Path> flows) throws IOException {
        Map<String, String> taken = new HashMap<>();
        for (Path flow : flows) {
            int line = 0;
            for (String l : steps(flow)) {
                line++;
                String[] step = parts(l);
                String here = flow.getFileName() + ":" + line;
                if (!isPicture(step[0])) continue;
                if (step[0].equals("film") && !step[1].contains(" = ")) return here + ": write it as: film <name> = <step>";
                if (pictureName(l).isEmpty()) return here + ": write it as: shot <name>";
                String name = flowShot(flow, pictureName(l));
                String other = taken.put(name.toLowerCase(Locale.ROOT), here);
                if (other != null) return other + " and " + here + " would both be the screen " + name + "; give one another name";
            }
        }
        return null;
    }

    static boolean started(Path dir) {
        return Files.exists(dir.resolve("_start.png")) || Files.exists(dir.resolve("_start.error.txt"));
    }

    /// Those of `forms` that have neither a picture nor a reason for having none.
    static List<String> missing(Path dir, List<String> forms, List<String> all) {
        List<String> out = new ArrayList<>();
        for (String f : forms) {
            String n = screenName(f, all);
            if (!Files.exists(dir.resolve(n + ".png")) && !Files.exists(dir.resolve(n + ".error.txt"))) out.add(f);
        }
        return out;
    }

    /// The name of a flow's shot, and the file it is written to; DumpForm.playFlow computes the same.
    static String flowShot(Path flow, String shot) {
        return baseName(flow) + "." + fileName(shot);
    }

    /// `name` in letters every file system and locale has. What stands for other letters differs as they
    /// do, or two shots named in Chinese would be one file. DumpForm and Sim compute the same.
    static String fileName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9_-]+", "_");
        return name.chars().allMatch(c -> c < 128) ? safe : safe + "-" + Integer.toHexString(name.hashCode());
    }

    static String baseName(Path flow) {
        String n = flow.getFileName().toString();
        return fileName(n.substring(0, n.lastIndexOf('.')));
    }

    /// What an option names, separated by commas and any space around them.
    private static List<String> list(String arg) {
        List<String> out = new ArrayList<>();
        for (String s : arg.split(",")) if (!s.isBlank()) out.add(s.trim());
        return out;
    }

    static Path compile(Path source, String cp, Path into) throws IOException {
        Files.createDirectories(into);
        java.io.StringWriter errors = new java.io.StringWriter();
        javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        try (var files = javac.getStandardFileManager(null, null, null)) {
            if (!javac.getTask(errors, files, null, List.of("-nowarn", "-proc:none", "-cp", cp, "-d", into.toString()),
                    null, files.getJavaFileObjects(source.toFile())).call()) {
                System.err.println("UiShots: DumpForm does not compile against this project's class path; does it have "
                        + "the simulator (codenameone-javase)?\n" + errors);
                System.exit(2);
            }
        }
        return into;
    }

    static int launch(List<String> cmd, Path log) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        int rc = p.waitFor();
        // DumpForm deletes the home it gave the application, which can log one more line as it ends.
        Path home = Paths.get(System.getProperty("user.home"), ".cn1-dumpform-" + p.pid());
        if (Files.isDirectory(home)) {
            try (Stream<Path> st = Files.walk(home)) {
                st.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
        return rc;
    }

    /// `screens.tsv`: every screen, and why one has no picture, for the tools that read a capture.
    static void screenList(Path outDir, Iterable<String> sizes, String[] modes, List<String> forms, Map<String, Path> flowShots,
            String tour, Set<String> toured, List<String> screens, TreeSet<String> notShown) throws IOException {
        Map<String, String> source = new HashMap<>();
        source.put("_start", "start\t-");
        for (String f : forms) source.put(screenName(f, forms), "form\t" + f);
        flowShots.forEach((s, f) -> source.put(s, "flow\t" + f.getFileName()));
        for (String s : toured) source.putIfAbsent(s, "tour\t" + tour);
        StringBuilder b = new StringBuilder();
        for (String s : screens) {
            String state = "ok";
            for (String size : sizes) for (String mode : modes) {
                Path dir = outDir.resolve(size + "-" + mode);
                Path error = dir.resolve(s + ".error.txt");
                if (Files.exists(dir.resolve(s + ".png")) && !Files.exists(error)) continue;
                state = Files.exists(error) ? Files.readString(error).trim().replaceAll("\\s+", " ")
                        : "not captured; see the logs beside the pictures";
            }
            b.append(s).append('\t').append(source.get(s)).append('\t').append(state).append('\n');
        }
        for (String n : notShown) {
            b.append(hiddenName(n, forms, notShown)).append("\tform\t").append(n)
                    .append('\t').append(NOT_SHOWN).append('\n');
        }
        Files.writeString(outDir.resolve("screens.tsv"), b.toString());
    }

    static void clear(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> st = Files.list(dir)) {
            for (Path p : (Iterable<Path>) st::iterator) {
                String n = p.getFileName().toString();
                if (n.endsWith(".film") && Files.isDirectory(p)) {
                    try (Stream<Path> frames = Files.list(p)) {
                        for (Path f : (Iterable<Path>) frames::iterator) Files.delete(f);
                    }
                    Files.delete(p);
                    continue;
                }
                if (n.endsWith(".png") || n.endsWith(".tsv") || n.endsWith(".error.txt") || n.equals("_tour.txt")) Files.delete(p);
            }
        }
    }

    /// Why a form has no picture that was not even tried. `cn1:ui-diff` knows it by its first word.
    static final String NOT_SHOWN = "(needs a flow: the class has no public constructor without arguments)";

    static void usage() {
        System.err.println("Usage: java UiShots.java <MainClass> --cp <project-classpath> [--classes DIR] [--out DIR]"
                + " [--forms A,B] [--tour CLASS] [--allow RULE:UIID,...] [--sizes name=WxH@ppmm[:ios|:android],...]"
                + " [--modes light,dark] [--flows DIR] [--stable] [--transitions] [--no-lint] [--jobs N] [--tools DIR]");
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
    static List<String> discoverForms(String classes, String cp, TreeSet<String> notShown) throws IOException {
        Map<String, String[]> info = new HashMap<>();   // name -> {super, what `read` says of it}
        Set<String> app = new HashSet<>();
        List<Path> own = classDirs(classes);
        for (Path dir : own) {
            try (Stream<Path> st = Files.walk(dir)) {
                for (Path p : (Iterable<Path>) st.filter(x -> x.toString().endsWith(".class"))::iterator) {
                    String[] r = read(Files.readAllBytes(p));
                    if (r != null) { info.put(r[0], new String[]{r[1], r[2]}); app.add(r[0]); }
                }
            }
        }
        // A form may extend a base class from a library (a cn1lib, another module):
        // read the super chains of the class path's jars and directories too.
        for (String entry : cp.split(java.io.File.pathSeparator)) {
            Path e = Paths.get(entry);
            if (Files.isDirectory(e) && !own.contains(e.toAbsolutePath())) {
                try (Stream<Path> st = Files.walk(e)) {
                    for (Path p : (Iterable<Path>) st.filter(x -> x.toString().endsWith(".class"))::iterator) {
                        String[] r = read(Files.readAllBytes(p));
                        if (r != null) info.putIfAbsent(r[0], new String[]{r[1], "0"});
                    }
                }
            } else if (entry.endsWith(".jar") && Files.isRegularFile(e)) {
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(e.toFile())) {
                    for (var en : java.util.Collections.list(z.entries())) {
                        if (!en.getName().endsWith(".class")) continue;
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
            // Nobody ever sees an abstract one: the screens are the classes that extend it.
            if (!form || e.getValue()[1].equals("abstract")) continue;
            if (e.getValue()[1].equals("1")) out.add(e.getKey().replace('/', '.'));
            else needsArgs.add(e.getKey().replace('/', '.'));
        }
        out.sort(null);
        for (String n : needsArgs) {
            System.out.println("UiShots: not shown (no public no-arg constructor): " + n
                    + " -- capture it from the app with DumpForm, or list a no-arg subclass with --forms");
            notShown.add(n);
        }
        for (String u : unresolved) {
            System.out.println("UiShots: cannot tell whether " + u + " is a Form: its superclass is not on --cp."
                    + " List it with --forms if it is a screen.");
        }
        return out;
    }

    /// The directories of `--classes`, a path: Gradle keeps Kotlin's classes apart from Java's.
    static List<Path> classDirs(String classes) {
        List<Path> out = new ArrayList<>();
        for (String dir : classes.split(File.pathSeparator)) {
            if (Files.isDirectory(Paths.get(dir))) out.add(Paths.get(dir).toAbsolutePath());
        }
        if (out.isEmpty()) {
            System.err.println("UiShots: no classes at " + classes + " (build first, or pass --classes)");
            System.exit(2);
        }
        return out;
    }

    /// {this, super, "1" if it can be shown by itself, "0" if not, "abstract"} for a class file, or null.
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
        return new String[]{self, superName, (access & 0x0400) != 0 ? "abstract" : ok ? "1" : "0"};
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
