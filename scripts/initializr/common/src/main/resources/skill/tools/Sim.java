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
/// Sim -- drive a running Codename One app (simulator, iOS simulator, Android
/// emulator or device) from a shell, for AI agents and CI.
///
/// Java 17 single-file source program; needs nothing but a JDK:
///
///   java Sim.java wait [timeoutSeconds]        block until the app answers
///   java Sim.java snapshot                     the screen as JSON (ui_snapshot)
///   java Sim.java freeze                       freeze animation time (ui_clock_freeze)
///   java Sim.java settle [maxMs]               run animations and transitions to rest (ui_clock_settle)
///   java Sim.java advance <ms>                 move frozen animation time forward (ui_clock_advance)
///   java Sim.java release                      back to the wall clock (ui_clock_release)
///   java Sim.java verify [dir]                 check this screen in light/dark, both orientations, largest text (sim_verify)
///   java Sim.java film <out.png> [overMs] [everyMs]  frozen-clock contact sheet of an animation (sim_record_film)
///   java Sim.java find <label text>            nodes whose label contains the text
///   java Sim.java tap <nodeId | label text>    tap a node (first label match)
///   java Sim.java type <nodeId | label> <text> type into an editable node
///   java Sim.java screenshot <out.png>         PNG of the current form
///   java Sim.java mark <name>                  save this screen as the "before" of an edit
///   java Sim.java mark <name> after            save it again and print how to compare the two
///   java Sim.java flow start <name> [form class]  note the taps and typing that follow as a flow
///   java Sim.java flow shot <Name>             this is a screen cn1:ui-diff should compare
///   java Sim.java flow film <Name>             film what the next tap or typing starts, and compare that
///   java Sim.java flow save | flow cancel      write src/test/ui-flows/<name>.flow, or forget it
///   java Sim.java record-start <out.mp4|.gif> [json]  start a video (simulator only, needs ffmpeg);
///                                              json adds options: frame, fps, script, ...
///   java Sim.java fold <flat|half|closed>      fold a foldable skin (animated)
///   java Sim.java caption <text>               caption over the recording
///   java Sim.java record-stop                  finish the video, prints its path
///   java Sim.java tools                        list every tool the app publishes
///   java Sim.java call <tool> ['<json args>']  call any tool
///   java Sim.java device-screenshot <ios|android> <out.png>
///   java Sim.java device-record <ios|android> <out.mp4> <seconds>
///
/// The app must serve MCP on 127.0.0.1:<port>: start it with `./mvnw cn1:agent`
/// (Gradle: ./gradlew cn1Agent), or call MCP.startSocketServer(8765) in a
/// development build on a device (Android: adb forward tcp:8765 tcp:8765 first).
/// The port is --port, else CN1_MCP_PORT, else what cn1:agent wrote to
/// common/target/cn1-agent.port (Gradle: build/cn1-agent.port; run Sim from
/// the project root), else 8765.
///
/// --visualizer talks to the Code Visualizer (`./mvnw cn1:visualize`) instead: its
/// port is CN1_VISUALIZER_PORT, else what it wrote to target/cn1-visualizer.port
/// (Gradle: build/cn1-visualizer.port). Use `tools` and `call` with it,
/// e.g. `java Sim.java --visualizer call visualizer_listen` (see
/// references/code-visualizer.md).
///
/// --design-import talks to the Design Import wizard (`./mvnw cn1:import-design`): its port is
/// CN1_DESIGN_IMPORT_PORT, else what it wrote to target/cn1-design-import.port (Gradle:
/// build/cn1-design-import.port). Use `tools` and `call` with it (see
/// references/mockup-comparison.md).
///
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Sim {
    private static int port = 8765;
    private static boolean visualizer;
    private static boolean designImport;
    private static int nextId = 1;

    public static void main(String[] argv) throws Exception {
        List<String> args = new ArrayList<>(List.of(argv));
        visualizer = args.remove("--visualizer");
        designImport = args.remove("--design-import");
        String env = System.getenv(designImport ? "CN1_DESIGN_IMPORT_PORT"
                : visualizer ? "CN1_VISUALIZER_PORT" : "CN1_MCP_PORT");
        boolean found = false;
        if (env != null && !env.isBlank()) {
            port = Integer.parseInt(env.trim());
            found = true;
        } else {
            // cn1:agent records the port it chose (8765, or a free one when 8765 is taken).
            String[] files = designImport
                    ? new String[] {"target/cn1-design-import.port", "build/cn1-design-import.port"}
                    : visualizer
                    ? new String[] {"target/cn1-visualizer.port", "build/cn1-visualizer.port"}
                    : new String[] {"common/target/cn1-agent.port", "target/cn1-agent.port", "build/cn1-agent.port"};
            for (String f : files) {
                Path pf = Path.of(f);
                if (Files.isRegularFile(pf)) {
                    port = Integer.parseInt(Files.readString(pf).trim());
                    found = true;
                    break;
                }
            }
        }
        int p = args.indexOf("--port");
        if (p >= 0 && p + 1 < args.size()) {
            port = Integer.parseInt(args.get(p + 1));
            args.remove(p + 1);
            args.remove(p);
            found = true;
        }
        if (designImport && !found) {
            System.err.println("The Design Import wizard is not open: no target/cn1-design-import.port"
                    + " (Gradle: build/cn1-design-import.port) here. Start `./mvnw cn1:import-design &`"
                    + " (Gradle: ./gradlew importDesign &) from the project root, or pass --port.");
            System.exit(1);
        }
        if (visualizer && !found) {
            // The window writes the file once it serves; without it there is nothing to
            // reach, and a guessed port may belong to some other program.
            System.err.println("The Code Visualizer is not running: no target/cn1-visualizer.port"
                    + " (Gradle: build/cn1-visualizer.port) here. Start `./mvnw cn1:visualize &`"
                    + " (Gradle: ./gradlew visualize &) from the project root, or pass --port.");
            System.exit(1);
        }
        if (args.isEmpty()) {
            usage();
            return;
        }
        try {
            dispatch(args);
        } catch (java.net.SocketException ex) {
            System.err.println(designImport
                    ? "The Design Import wizard is not answering on 127.0.0.1:" + port + ". If it is still opening,"
                    + " try again in a few seconds; otherwise start `./mvnw cn1:import-design &` again."
                    : visualizer
                    ? "The Code Visualizer is not answering on 127.0.0.1:" + port + ". If it is still opening, try"
                    + " again in a few seconds; otherwise a window that was killed left target/cn1-visualizer.port"
                    + " behind: delete it and start `./mvnw cn1:visualize &` (Gradle: ./gradlew visualize &)."
                    : "Nothing is listening on 127.0.0.1:" + port + ". Start `./mvnw cn1:agent &` first"
                    + " (a cn1-agent.port file left by a run that was killed can point at a dead port; delete it).");
            System.exit(1);
        } catch (RpcError ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }

    /** A JSON-RPC error reply; {@code wait} retries on it, every other command reports it. */
    private static final class RpcError extends Exception {
        RpcError(String reply) {
            super(reply);
        }
    }

    /// `record-start <out.mp4> [json]`: the optional JSON object adds any
    /// other `sim_record_start` option, such as
    /// `{"frame":"skin","fps":60,"script":[{"at":1000,"posture":"half"}]}`.
    private static String recordOptions(List<String> args) {
        String path = "\"path\":" + q(Path.of(need(args, 1)).toAbsolutePath().toString());
        if (args.size() < 3) {
            return "{" + path + "}";
        }
        String extra = args.get(2).trim();
        if (!extra.startsWith("{") || !extra.endsWith("}")) {
            throw new IllegalArgumentException("record-start options must be a JSON object: " + extra);
        }
        String body = extra.substring(1, extra.length() - 1).trim();
        return "{" + path + (body.isEmpty() ? "" : "," + body) + "}";
    }

    private static void dispatch(List<String> args) throws Exception {
        String cmd = args.get(0);
        switch (cmd) {
            case "wait" -> waitReady(args.size() > 1 ? Integer.parseInt(args.get(1)) : 180);
            case "snapshot" -> print(callTool("ui_snapshot", "{}"));
            case "freeze" -> print(callTool("ui_clock_freeze", "{}"));
            case "settle" -> print(callTool("ui_clock_settle", args.size() > 1
                    ? "{\"maxMs\":" + Long.parseLong(args.get(1)) + "}" : "{}"));
            case "advance" -> print(callTool("ui_clock_advance", "{\"ms\":" + Long.parseLong(need(args, 1)) + "}"));
            case "release" -> print(callTool("ui_clock_release", "{}"));
            case "verify" -> print(callTool("sim_verify", "{\"dir\":" + q(args.size() > 1 ? args.get(1) : "target/cn1-verify") + "}"));
            case "film" -> print(callTool("sim_record_film", "{\"path\":" + q(need(args, 1))
                    + (args.size() > 2 ? ",\"overMs\":" + Long.parseLong(args.get(2)) : "")
                    + (args.size() > 3 ? ",\"everyMs\":" + Long.parseLong(args.get(3)) : "") + "}"));
            case "find" -> print(callTool("ui_find", "{\"label\":" + q(rest(args, 1)) + "}"));
            case "tap" -> {
                String node = resolveNode(need(args, 1));
                String label = stepLabel(node, args.get(1), false);
                print(callTool("ui_activate", "{\"nodeId\":" + node + "}"));
                if (label != null) {
                    step("tap " + label);
                }
            }
            case "type" -> {
                String node = resolveNode(need(args, 1));
                String label = stepLabel(node, args.get(1), true);
                String typed = rest(args, 2);
                print(callTool("ui_set_text", "{\"nodeId\":" + node + ",\"text\":" + q(typed) + "}"));
                if (label != null && label.contains(" = ")) {
                    System.err.println("Not noted down: the label \"" + label + "\" has an equals sign, which ends a"
                            + " label in a flow. Give this control getSemantics().setIdentifier(\"...\"), and take the"
                            + " step again.");
                } else if (label != null && (typed.matches("(?s).*[\\r\\n].*") || !typed.equals(typed.stripTrailing()))
                        && Files.isRegularFile(flowFile())) {
                    System.err.println("Not noted down: a step of a flow is one line, and is read without the spaces at"
                            + " its end, so this text would be another when the flow is played. Take the step again with"
                            + " a text of one line.");
                } else if (label != null) {
                    step("type " + label + " = " + typed);
                }
            }
            case "mark" -> mark(need(args, 1), args.size() > 2 && args.get(2).equals("after"));
            case "flow" -> flow(args);
            case "screenshot" -> screenshot(need(args, 1));
            case "record-start" -> print(callTool("sim_record_start", recordOptions(args)));
            case "fold" -> print(callTool("sim_fold", "{\"posture\":" + q(need(args, 1)) + "}"));
            case "caption" -> print(callTool("sim_record_caption", "{\"text\":" + q(rest(args, 1)) + "}"));
            case "record-stop" -> print(callTool("sim_record_stop", "{}"));
            case "tools" -> print(request("tools/list", "{}"));
            case "call" -> print(callTool(need(args, 1), args.size() > 2 ? args.get(2) : "{}"));
            case "device-screenshot" -> deviceScreenshot(need(args, 1), need(args, 2));
            case "device-record" -> deviceRecord(need(args, 1), need(args, 2),
                    Integer.parseInt(need(args, 3)));
            default -> {
                usage();
                System.exit(2);
            }
        }
    }

    private static void usage() {
        System.err.println("usage: java Sim.java [--port N] wait|snapshot|freeze|settle|advance|release|film|verify|find|tap|type|screenshot|mark|flow|"
                + "record-start|fold|caption|record-stop|tools|call|device-screenshot|device-record ...");
        System.err.println("See the comment at the top of Sim.java for every command.");
    }

    // ------------------------------------------------------------ comparing screens

    /** Where cn1:ui-diff keeps its files: target, or build in a Gradle project. */
    private static Path uiDiffDir() {
        boolean gradle = false;
        for (String file : new String[]{"build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts"}) {
            gradle |= !Files.isRegularFile(Path.of("pom.xml")) && Files.isRegularFile(Path.of(file));
        }
        return Path.of(gradle ? "build" : "target", "cn1-ui-diff").toAbsolutePath();
    }

    private static void mark(String name, boolean after) throws Exception {
        String safe = fileName(name);
        Path dir = uiDiffDir().resolve("marks").resolve(safe);
        Path before = dir.resolve("before");
        if (after && !Files.isRegularFile(before.resolve(safe + ".png"))) {
            System.err.println("There is no \"before\" of " + safe + "; run `mark " + safe + "` first, then edit.");
            System.exit(1);
        }
        Path side = after ? dir.resolve("after") : before;
        String reply = callTool("sim_screen_capture", "{\"path\":" + q(side.resolve(safe).toString()) + "}");
        print(reply);
        if (reply.contains("\"isError\":true")) {
            System.exit(1);
        }
        if (!after) {
            System.out.println("Edit now, then run: mark " + safe + " after");
            return;
        }
        Path jar = uiDiffDir().resolve("ui-diff.jar");
        System.out.println("Compare: " + (Files.isRegularFile(jar)
                ? "java -jar " + quoted(jar) + " compare --before " + quoted(before) + " --after " + quoted(side)
                : dir.startsWith(Path.of("build").toAbsolutePath())
                ? "./gradlew cn1UiDiff -Pcn1.uidiff.before=" + quoted(before) + " -Pcn1.uidiff.after=" + quoted(side)
                : "./mvnw cn1:ui-diff -Dcn1.uidiff.before=" + quoted(before) + " -Dcn1.uidiff.after="
                + quoted(side)));
    }

    /** A path as a shell takes it. No name of a file on Windows has a double quote in it. */
    private static String quoted(Path p) {
        String s = p.toString();
        if (java.io.File.separatorChar == '\\') {
            return s.matches("[\\w:.\\\\/-]+") ? s : "\"" + s + "\"";
        }
        return s.matches("[\\w:.,/@%+=-]+") ? s : "'" + s.replace("'", "'\\''") + "'";
    }

    /** UiShots.fileName computes the same name. */
    static String fileName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9_-]+", "_");
        return name.chars().allMatch(c -> c < 128) ? safe : safe + "-" + Integer.toHexString(name.hashCode());
    }

    /** The flow being noted down, across runs of this tool. */
    private static Path flowFile() {
        return uiDiffDir().resolve("recording.flow");
    }

    private static void step(String line) throws Exception {
        if (Files.isRegularFile(flowFile())) {
            // After `flow film <Name>` the file ends in the middle of a line, which this step is the rest of.
            Files.writeString(flowFile(), line.replace('\n', ' ') + "\n", java.nio.file.StandardOpenOption.APPEND);
        }
    }

    private static void flow(List<String> args) throws Exception {
        String sub = need(args, 1);
        Path file = flowFile();
        if (!sub.equals("start") && !Files.isRegularFile(file)) {
            System.err.println("No flow is being noted down; begin one with `flow start <name>`.");
            System.exit(1);
        }
        switch (sub) {
            case "start" -> {
                String name = fileName(need(args, 2));
                Files.createDirectories(file.getParent());
                Files.writeString(file, "# " + name + "\n" + (args.size() > 3 ? "form " + args.get(3) + "\n" : ""));
                System.out.println("Noting down " + name + (args.size() > 3 ? "" : ". A flow is played from the"
                        + " application's first screen, so the simulator has to be there now; with a form class after"
                        + " the name it is played from that form"));
            }
            case "film" -> {
                need(args, 2);
                if (isFilmOpen(file) || rest(args, 2).contains("=")) {
                    System.err.println(isFilmOpen(file) ? "The film before this one still waits for the step it is of."
                            : "An equals sign ends the name of a film; give it another name.");
                    System.exit(1);
                }
                Files.writeString(file, "film " + rest(args, 2).trim() + " = ", java.nio.file.StandardOpenOption.APPEND);
                System.out.println("The next tap or typing is filmed when the flow is played");
            }
            case "shot" -> {
                need(args, 2);
                if (isFilmOpen(file)) {
                    System.err.println("The film waits for the step it is of: tap or type first.");
                    System.exit(1);
                }
                step("shot " + rest(args, 2));
                System.out.println("noted");
            }
            case "cancel" -> Files.delete(file);
            case "save" -> {
                List<String> lines = Files.readAllLines(file);
                if (isFilmOpen(file)) {
                    System.err.println("The film at the end of this flow is of nothing yet: tap or type first.");
                    System.exit(1);
                }
                if (lines.stream().noneMatch(l -> l.startsWith("shot ") || l.startsWith("film "))) {
                    System.err.println("This flow compares nothing yet: say which screens matter with `flow shot <Name>`.");
                    System.exit(1);
                }
                Path module = Files.isDirectory(Path.of("common", "src")) ? Path.of("common") : Path.of("");
                Path to = module.resolve(Path.of("src", "test", "ui-flows", lines.get(0).substring(2) + ".flow"));
                Files.createDirectories(to.toAbsolutePath().getParent());
                if (Files.exists(to)) System.out.println("Replaced the flow that was there:");
                Files.write(to, lines.subList(1, lines.size()));
                Files.delete(file);
                System.out.println(to + ":\n" + String.join("\n", lines.subList(1, lines.size())));
            }
            default -> {
                usage();
                System.exit(2);
            }
        }
    }

    private static boolean isFilmOpen(Path file) throws java.io.IOException {
        String s = Files.readString(file);
        return !s.endsWith("\n") && s.substring(s.lastIndexOf('\n') + 1).startsWith("film ");
    }

    /** What a flow calls this node: its identifier if it has one, else its label. Node ids do not last.
     *  Null, once it has said why, when a flow has no way to call it: DumpForm.find has to take this one. */
    private static String stepLabel(String node, String asked, boolean field) throws Exception {
        if (!Files.isRegularFile(flowFile())) {
            return asked;
        }
        String first = null;
        String called = null;
        java.util.Map<String, String> nodes = new java.util.LinkedHashMap<>();
        java.util.Set<String> said = new java.util.HashSet<>();
        for (String own : unwrap(callTool("ui_snapshot", "{}")).split("(?=\"id\":\\d)")) {
            Matcher id = Pattern.compile("^\"id\":(\\d+),").matcher(own);
            if (id.find()) {
                String name = field(own, "identifier");
                String label = field(own, "label");
                if (label != null && "control".equals(kind(field(own, "role")))) {
                    said.add(label);
                }
                name = name == null ? label : name;
                called = id.group(1).equals(node) ? name : called;
                nodes.put(id.group(1), kind(field(own, "role")) + " " + name);
            }
        }
        if (called == null) {
            if (asked.equals(node)) {
                System.err.println("Not noted down: this control has no label, and its id is another when the flow is"
                        + " played. Give it one, or getSemantics().setIdentifier(\"...\"), and take the step again.");
                return null;
            }
            return asked;
        }
        String mine = nodes.get(node);
        if (!field && mine.startsWith(FIELD)) {
            System.err.println("Not noted down: a flow fills in a field, with `type`, and does not tap it.");
            return null;
        }
        for (var n : nodes.entrySet()) {
            first = first == null && n.getValue().equals(mine) ? n.getKey() : first;
            // A control comes before words that are the same, wherever they are.
            first = mine.startsWith(WORDS) && n.getValue().equals(CONTROL + called) ? n.getKey() : first;
        }
        if (!node.equals(first) || mine.startsWith(WORDS) && said.contains(called)) {
            System.err.println("Not noted down: another control that a flow comes to first is called \"" + called
                    + "\" too, and the flow would take that. Give this one getSemantics().setIdentifier(\"...\"), and take the step"
                    + " again.");
            return null;
        }
        return called;
    }

    private static final String FIELD = "field ";
    private static final String CONTROL = "control ";
    private static final String WORDS = "words ";

    /** What DumpForm.find makes of a node with this role: it looks for fields, for buttons, or for anything else. */
    private static String kind(String role) {
        return switch (String.valueOf(role)) {
            case "TEXT_FIELD", "SEARCH_FIELD" -> "field";
            case "BUTTON", "TOGGLE_BUTTON", "CHECKBOX", "RADIO_BUTTON", "SWITCH", "TAB", "LINK", "MENU_ITEM" ->
                    "control";
            default -> "words";
        };
    }

    /** A text in the JSON of a node, or null if it has none. */
    private static String field(String node, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]++|\\\\.)++)\"").matcher(node);
        return m.find() ? unescape(m.group(1)) : null;
    }

    private static String need(List<String> args, int i) {
        if (args.size() <= i) {
            usage();
            System.exit(2);
        }
        return args.get(i);
    }

    private static String rest(List<String> args, int from) {
        need(args, from);
        return String.join(" ", args.subList(from, args.size()));
    }

    /** A numeric id is used as is; anything else is looked up by label. */
    private static String resolveNode(String idOrLabel) throws Exception {
        if (idOrLabel.matches("\\d+")) {
            return idOrLabel;
        }
        String found = unwrap(callTool("ui_find", "{\"label\":" + q(idOrLabel) + "}"));
        Matcher m = Pattern.compile("\"id\"\\s*:\\s*(\\d+)").matcher(found);
        if (!m.find()) {
            System.err.println("No node has a label containing \"" + idOrLabel + "\". Run `snapshot` to see the screen.");
            System.exit(1);
        }
        return m.group(1);
    }

    private static void waitReady(int seconds) throws Exception {
        long end = System.currentTimeMillis() + seconds * 1000L;
        Exception last = null;
        while (System.currentTimeMillis() < end) {
            try {
                // The server is up before the first form is shown: wait for a node on screen.
                String snap = callTool("ui_snapshot", "{}");
                if (!snap.contains("\"isError\":true") && unwrap(snap).contains("\"id\"")) {
                    System.out.println("ready on 127.0.0.1:" + port);
                    return;
                }
            } catch (Exception ex) {
                last = ex;
            }
            Thread.sleep(1000);
        }
        System.err.println("Nothing answered on 127.0.0.1:" + port + " within " + seconds + "s"
                + (last == null ? "" : " (" + last.getMessage() + ")")
                + ". Is `./mvnw cn1:agent` running? Read its output for a build error.");
        System.exit(1);
    }

    private static void screenshot(String out) throws Exception {
        String res = request("resources/read", "{\"uri\":\"cn1://screen.png\"}");
        Matcher m = Pattern.compile("\"blob\"\\s*:\\s*\"([^\"]+)\"").matcher(res);
        if (!m.find()) {
            System.err.println("No screenshot in the reply: " + res);
            System.exit(1);
        }
        Path path = Path.of(out).toAbsolutePath();
        Files.write(path, Base64.getDecoder().decode(m.group(1).replace("\\/", "/")));
        System.out.println(path);
    }

    private static void deviceScreenshot(String platform, String out) throws Exception {
        String path = Path.of(out).toAbsolutePath().toString();
        if (platform.equals("ios")) {
            run("xcrun", "simctl", "io", "booted", "screenshot", path);
        } else {
            ProcessBuilder pb = new ProcessBuilder("adb", "exec-out", "screencap", "-p");
            pb.redirectOutput(new java.io.File(path));
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            check(pb.start().waitFor(), "adb exec-out screencap");
        }
        System.out.println(path);
    }

    private static void deviceRecord(String platform, String out, int seconds) throws Exception {
        String path = Path.of(out).toAbsolutePath().toString();
        Process p;
        if (platform.equals("ios")) {
            p = new ProcessBuilder("xcrun", "simctl", "io", "booted", "recordVideo", "--force", path)
                    .inheritIO().start();
            Thread.sleep(seconds * 1000L);
            // simctl finishes the file on SIGINT, which destroy() does not send.
            new ProcessBuilder("kill", "-INT", String.valueOf(p.pid())).start().waitFor();
            p.waitFor();
        } else {
            String remote = "/sdcard/cn1-record.mp4";
            run("adb", "shell", "screenrecord", "--time-limit", String.valueOf(seconds), remote);
            run("adb", "pull", remote, path);
            run("adb", "shell", "rm", remote);
        }
        System.out.println(path);
    }

    private static void run(String... cmd) throws Exception {
        check(new ProcessBuilder(cmd).inheritIO().start().waitFor(), String.join(" ", cmd));
    }

    private static void check(int status, String what) {
        if (status != 0) {
            System.err.println(what + " exited with " + status);
            System.exit(status);
        }
    }

    private static String callTool(String name, String argsJson) throws Exception {
        return request("tools/call", "{\"name\":" + q(name) + ",\"arguments\":" + argsJson + "}");
    }

    /** One short-lived connection per call; the server accepts reconnects. */
    private static String request(String method, String paramsJson) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            // visualizer_listen waits up to ten minutes for the user's question.
            s.setSoTimeout(visualizer ? 660_000 : 120_000);
            OutputStream out = s.getOutputStream();
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            send(out, "{\"jsonrpc\":\"2.0\",\"id\":" + (nextId++) + ",\"method\":\"initialize\",\"params\":"
                    + "{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"cn1-sim-cli\",\"version\":\"1\"}}}");
            in.readLine();
            send(out, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            int id = nextId++;
            send(out, "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":" + q(method) + ",\"params\":" + paramsJson + "}");
            String line = in.readLine();
            if (line == null) {
                throw new java.io.IOException("connection closed without a reply");
            }
            if (line.contains("\"error\"") && !line.contains("\"result\"")) {
                throw new RpcError(line);
            }
            return line;
        }
    }

    private static void send(OutputStream out, String json) throws Exception {
        out.write((json + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** tools/call wraps the tool's own JSON in content[0].text; this returns that JSON. */
    private static String unwrap(String reply) {
        Matcher m = Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]++|\\\\.)*+)\"").matcher(reply);
        if (reply.contains("\"content\"") && m.find()) {
            return unescape(m.group(1));
        }
        return reply;
    }

    private static void print(String reply) {
        // Print the tool's answer, not the envelope, so the agent reads the screen.
        System.out.println(unwrap(reply));
        if (reply.contains("\"isError\":true")) {
            System.exit(1);
        }
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'u' -> {
                    b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> b.append(n);
            }
        }
        return b.toString();
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
                }
            }
        }
        return b.append('"').toString();
    }
}
