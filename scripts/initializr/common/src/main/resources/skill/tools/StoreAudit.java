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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// Runs the App Advisor without its window: the pre-submission review of a Codename One project
/// against the App Store and Google Play rules in `references/store-review.md`.
///
/// ```
/// java tools/StoreAudit.java                       # the project in .
/// java tools/StoreAudit.java path/to/project
/// java tools/StoreAudit.java --checklist submission-checklist.md
/// java tools/StoreAudit.java --network --url https://example.com/privacy
/// ```
///
/// It is a shorthand for `./mvnw cn1:advisor -Dadvisor.headless=true` (Gradle:
/// `./gradlew advisor -Padvisor.headless=true`), which compiles the project and reviews the
/// classes, the build hints and the store listing. The same project always gets the same answer.
/// `./mvnw cn1:advisor` alone shows it to the user in a window.
///
/// - `--checklist <file>` writes the review as a Markdown checklist.
/// - `--strict` also fails on a WARNING.
/// - `--network` fetches the listing's addresses and every `--url`, and looks up the hosts.
/// - `--accepted <file>`, `--policy <file>`, `--capabilities <file>` and `--metadata-dir <dir>` name
///   those files when they are not where the review looks for them.
///
/// - `--help` prints the options.
///
/// Exit status: 0 nothing fails, 1 a finding fails or the project does not build, 2 usage error or
/// no project found.
public class StoreAudit {
    static final String USAGE = "java StoreAudit.java [project] [--checklist file] [--strict] [--network] [--url address]..."
            + " [--accepted file] [--policy file] [--capabilities file] [--metadata-dir dir]";

    public static void main(String[] args) throws Exception {
        File project = new File(".");
        List<String> options = new ArrayList<>();
        List<String> urls = new ArrayList<>();
        String checklist = null;
        boolean strict = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "-h", "--help" -> {
                    System.out.println(USAGE);
                    return;
                }
                case "--checklist" -> checklist = path(args, ++i);
                case "--network" -> options.add("advisor.network=true");
                case "--strict" -> strict = true;
                case "--url" -> urls.add(need(args, ++i));
                case "--accepted" -> options.add("advisor.accepted=" + existing(args, ++i));
                case "--policy" -> options.add("advisor.policy=" + existing(args, ++i));
                case "--capabilities" -> options.add("advisor.capabilities=" + existing(args, ++i));
                case "--metadata-dir" -> options.add("advisor.metadata=" + existing(args, ++i));
                default -> {
                    if (args[i].startsWith("-")) {
                        usage();
                    }
                    project = new File(args[i]);
                }
            }
        }
        if (!urls.isEmpty()) {
            if (options.contains("advisor.network=true")) {
                options.add("advisor.urls=" + String.join(" ", urls));
            } else {
                System.err.println("--url given without --network; the URLs are not fetched.");
            }
        }
        options.add("advisor.failOn=" + (strict ? "warning" : "blocker"));
        if (checklist != null) {
            options.add("advisor.report=md");
            options.add("advisor.out=" + checklist);
        }
        System.exit(run(project.getCanonicalFile(), options));
    }

    static int run(File project, List<String> options) throws IOException, InterruptedException {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        boolean maven = new File(project, "pom.xml").isFile();
        if (!maven && !new File(project, "build.gradle").isFile() && !new File(project, "build.gradle.kts").isFile()) {
            System.err.println("No Codename One project in " + project + ". Name its directory, the one with the build file.");
            return 2;
        }
        String wrapper = maven ? windows ? "mvnw.cmd" : "mvnw" : windows ? "gradlew.bat" : "gradlew";
        List<String> command = new ArrayList<>();
        if (!new File(project, wrapper).isFile()) {
            command.add(maven ? windows ? "mvn.cmd" : "mvn" : windows ? "gradle.bat" : "gradle");
        } else if (windows) {
            command.add(new File(project, wrapper).getPath());
        } else {
            // Through the shell: an unzipped wrapper is often not executable.
            command.add("sh");
            command.add(new File(project, wrapper).getPath());
        }
        if (maven) {
            command.add("-B");
        }
        command.add(maven ? "cn1:advisor" : "advisor");
        String flag = maven ? "-D" : "-P";
        command.add(flag + "advisor.headless=true");
        for (String o : options) {
            // A .cmd or .bat goes through cmd.exe, where & in an address would start another command. Java
            // quotes an argument by itself only when it holds a space.
            command.add(windows && !o.contains(" ") ? '"' + flag + o + '"' : flag + o);
        }
        Process p = new ProcessBuilder(command).directory(project).redirectErrorStream(true).start();
        p.getOutputStream().close();
        boolean missing = false;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                missing |= line.contains("Could not find goal 'advisor'") || line.contains("Task 'advisor' not found");
                System.out.println(line.startsWith("[INFO] ") ? line.substring(7) : line);
            }
        }
        int status = p.waitFor();
        if (missing) {
            System.err.println("This project's Codename One release has no App Advisor. Raise cn1.version and"
                    + " cn1.plugin.version (Gradle: the com.codenameone version) to the current release and run again.");
        }
        return status == 0 ? 0 : 1;
    }

    static String path(String[] args, int i) {
        return new File(need(args, i)).getAbsolutePath();
    }

    static String existing(String[] args, int i) {
        String path = path(args, i);
        if (!new File(path).exists()) {
            System.err.println("There is no " + path);
            System.exit(2);
        }
        return path;
    }

    static String need(String[] args, int i) {
        if (i >= args.length) {
            usage();
        }
        return args[i];
    }

    static void usage() {
        System.err.println(USAGE);
        System.exit(2);
    }
}
