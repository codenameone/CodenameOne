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
package com.codename1.tools.uimodel;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// A Codename One project on disk, compiled with its own build so that a base revision is
/// captured with the framework version and the dependencies it had.
final class Project {
    private static final String SETTINGS = "codenameone_settings.properties";
    /// How many directories down applications are looked for.
    private static final int DEEPEST = 4;
    private static final List<String> WRITTEN = Arrays.asList("target", "build", "node_modules");
    private static final String GRADLE_TASK = "cn1UiDiffClasspath";
    private static final Pattern CORE = Pattern.compile("codenameone-core-(\\d.*)\\.jar");

    final File root;
    /// The directory with `codenameone_settings.properties`: the root, or its `common` module.
    final File module;
    final String mainClass;
    String classpath;
    /// A command that runs the build, such as one that gives it a display; none as a rule.
    final List<String> through = new ArrayList<String>();
    /// Where its compiled classes are, as a path: with Kotlin beside Java, Gradle has two.
    String classes;

    /// @param path the application's directory in the project, or null to look for it
    Project(File root, String path) throws IOException {
        this.root = root;
        if (path != null && !isApplication(root, path)) {
            throw new IOException("no " + SETTINGS + " in " + new File(root, path));
        }
        module = path == null ? findModule(root) : within(root, path);
        mainClass = mainClass(module);
        if (mainClass == null) {
            throw new IOException(new File(module, SETTINGS) + " has no codename1.mainName");
        }
    }

    /// `path` in `root` by the one name it has: `./common` is `common`.
    private static File within(File root, String path) {
        java.nio.file.Path base = root.toPath().toAbsolutePath().normalize();
        String name = base.relativize(base.resolve(path).normalize()).toString();
        return name.length() == 0 ? root : new File(root, name);
    }

    /// The class the application in `module` starts with, or null: a library has settings too.
    private static String mainClass(File module) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(new File(module, SETTINGS).toPath())) {
            p.load(in);
        } catch (IllegalArgumentException e) {
            // A path as Windows has it, with an escape that is none.
            throw new IOException(new File(module, SETTINGS) + " cannot be read: " + e.getMessage(), e);
        }
        String pkg = p.getProperty("codename1.packageName", "").trim();
        String main = p.getProperty("codename1.mainName", "").trim();
        return main.length() == 0 ? null : pkg.length() == 0 ? main : pkg + "." + main;
    }

    static boolean isApplication(File root, String path) {
        return path != null && new File(new File(root, path), SETTINGS).isFile();
    }

    /// Where the application is in the project, as Maven and a cache key name it.
    String path() {
        String p = root.toPath().relativize(module.toPath()).toString().replace('\\', '/');
        return p.length() == 0 ? "." : p;
    }

    /// This application as it was in `then`, the project at another commit: where it is now, or, if it was
    /// moved, the one with the same main class. Never just another one of the project: all of that would be
    /// reported as changed into this.
    Project asOf(File then) throws IOException {
        // Read where it is: one that was named can be further down than `applications` looks.
        if (isApplication(then, path()) && mainClass.equals(mainClass(new File(then, path())))) {
            return new Project(then, path());
        }
        Map<String, String> there = applications(then);
        Map<String, String> here = applications();
        for (Map.Entry<String, String> e : there.entrySet()) {
            // One that is still where it was did not move here: this is a copy of it.
            if (e.getValue().equals(mainClass) && !mainClass.equals(here.get(e.getKey()))) {
                return new Project(then, e.getKey());
            }
        }
        if (isApplication(then, path())) {
            // Its main class was given another name.
            return new Project(then, path());
        }
        // The only one there was, and it is none of those there are now: it was moved and given another name.
        String only = there.size() == 1 ? there.keySet().iterator().next() : null;
        if (only != null && !isApplication(root, only) && !here.containsValue(there.get(only))) {
            return new Project(then, only);
        }
        throw new IOException("the application " + mainClass + " is not in the project at the base, so there is "
                + "nothing to compare it with"
                + (there.isEmpty() ? "" : "; there is: " + String.join(", ", there.keySet()))
                + ". Name a commit that has it with cn1.uidiff.base");
    }

    /// The applications of the project, wherever they are in it: the directory of each, and its main class.
    Map<String, String> applications() {
        return applications(root);
    }

    private static Map<String, String> applications(File root) {
        Map<String, String> all = new TreeMap<String, String>();
        collect(root, "", all);
        return all;
    }

    private static void collect(File dir, String path, Map<String, String> all) {
        if (new File(dir, SETTINGS).isFile()) {
            try {
                String main = mainClass(dir);
                if (main != null) {
                    all.put(path.length() == 0 ? "." : path, main);
                }
            } catch (IOException broken) {
                // It keeps nobody from comparing another one.
                System.err.println("ui-diff: " + broken.getMessage());
            }
        }
        File[] children = path.split("/").length >= DEEPEST ? null : dir.listFiles();
        for (File c : children == null ? new File[0] : children) {
            String name = c.getName();
            // Neither what a build wrote nor what git or a tool keeps there, and no project a test reads.
            boolean sources = "src".equals(name) && (new File(c, "main").isDirectory()
                    || new File(c, "test").isDirectory());
            // Another checkout, with applications of its own.
            boolean repository = new File(c, ".git").exists();
            if (c.isDirectory() && !name.startsWith(".") && !WRITTEN.contains(name) && !sources && !repository
                    && !Files.isSymbolicLink(c.toPath())) {
                collect(c, path.length() == 0 ? name : path + "/" + name, all);
            }
        }
    }

    /// Fails when this application was taken for want of a better one among several.
    void requireOnly() throws IOException {
        // One further down is a sample, or is named by whoever builds it.
        List<String> all = beside(root);
        if (all.size() > 1 && !module.equals(root)) {
            throw new IOException("this project has several applications; name one with cn1.uidiff.module: "
                    + String.join(", ", all));
        }
    }

    /// The applications directly in `root`, also those that are repositories of their own.
    private static List<String> beside(File root) {
        List<String> all = new ArrayList<String>();
        File[] children = root.listFiles();
        for (File c : children == null ? new File[0] : children) {
            String name = c.getName();
            if (!name.startsWith(".") && !WRITTEN.contains(name) && isStarted(c)) {
                all.add(name);
            }
        }
        java.util.Collections.sort(all);
        return all;
    }

    /// Where the verdicts on this application are, or null for the project's own file. Each has its own: any can
    /// have a `HomeForm`. That goes by its place alone, because what else is or comes to be in the project must
    /// not make them disappear.
    File reviewFile() {
        return module.equals(mainModule(root)) ? null : new File(module, "ui-review.jsonl");
    }

    private static File mainModule(File root) {
        for (String dir : new String[]{"", "common", "app"}) {
            File m = dir.length() == 0 ? root : new File(root, dir);
            if (isStarted(m)) {
                return m;
            }
        }
        return null;
    }

    /// Whether `module` has the settings of an application, and not those of a library.
    private static boolean isStarted(File module) {
        try {
            return new File(module, SETTINGS).isFile() && mainClass(module) != null;
        } catch (IOException broken) {
            // It may be one, so it counts.
            System.err.println("ui-diff: " + broken.getMessage());
            return true;
        }
    }

    private static File findModule(File root) throws IOException {
        File main = mainModule(root);
        if (main != null) {
            return main;
        }
        List<String> named = beside(root);
        if (!named.isEmpty()) {
            return new File(root, named.get(0));
        }
        File[] children = root.listFiles();
        if (children != null) {
            java.util.Arrays.sort(children);
            for (File c : children) {
                if (new File(c, SETTINGS).isFile()) {
                    return c;
                }
            }
        }
        throw new IOException("no " + SETTINGS + " in " + root + " or a module of it; run this from the root of a "
                + "Codename One project");
    }

    boolean isMaven() {
        return new File(root, "pom.xml").isFile();
    }

    /// Compiles the application and records its class path. `maven` is the command of the
    /// Maven that is running, or null for the project's wrapper; `args` go to the build as
    /// they are (`-Dmaven.repo.local=...`, `-s settings.xml`, `-o`).
    void build(String maven, List<String> args, File log) throws IOException {
        if (isMaven()) {
            maven(maven, args, log);
        } else {
            gradle(args, log);
        }
        boolean compiled = false;
        for (String dir : String.valueOf(classes).split(File.pathSeparator)) {
            compiled |= new File(dir).isDirectory();
        }
        if (!compiled) {
            throw new IOException("the build of " + root + " left no classes in " + classes + "; see " + log);
        }
    }

    private void maven(String maven, List<String> args, File log) throws IOException {
        // Relative, so each module of the reactor writes its own.
        String out = "target" + File.separator + "cn1-ui-diff-classpath.txt";
        List<String> mvn = maven != null ? Arrays.asList(maven) : wrapper("mvnw", "mvn");
        List<String> cmd = new ArrayList<String>(through);
        cmd.addAll(mvn);
        cmd.add("-B");
        cmd.add("-f");
        cmd.add(new File(root, "pom.xml").getPath());
        if (!module.equals(root)) {
            cmd.add("-pl");
            cmd.add(path());
            cmd.add("-am");
        }
        cmd.addAll(args);
        // The stylesheet is compiled in this phase, after the classes: a capture of a tree that
        // was only compiled is a capture without its theme.
        cmd.add("process-classes");
        cmd.add("dependency:build-classpath");
        cmd.add("-Dmdep.outputFile=" + out);
        cmd.add("-DskipTests");
        File result = new File(module, out);
        Files.deleteIfExists(result.toPath());
        check(Proc.run(root, log, cmd), log);
        classes = new File(module, "target" + File.separator + "classes").getAbsolutePath();
        classpath = classes + File.pathSeparator
                + readPaths(result, Charset.defaultCharset());
        String release = withoutSimulator(classpath);
        if (release != null) {
            classpath += File.pathSeparator + simulator(release, mvn, args, log);
        }
    }

    /// The release of Codename One on a class path that does not have the simulator, else null.
    static String withoutSimulator(String classpath) {
        String release = null;
        for (String entry : classpath.split(Pattern.quote(File.pathSeparator))) {
            String jar = new File(entry).getName();
            if (jar.matches("codenameone-javase-\\d.*")) {
                return null;
            }
            Matcher m = CORE.matcher(jar);
            release = m.matches() ? m.group(1) : release;
        }
        return release;
    }

    /// The class path of the simulator, which is what an application is captured in. A new project
    /// has it on its own for its tests. One that an older archetype made, or that has no use for
    /// those tests, has it in its `javase` module alone.
    private String simulator(String release, List<String> mvn, List<String> args, File log) throws IOException {
        File pom = new File(module, "target" + File.separator + "cn1-ui-diff-simulator" + File.separator + "pom.xml");
        File result = new File(pom.getParentFile(), "classpath.txt");
        Proc.mkdirs(pom.getParentFile());
        String own = new String(Files.readAllBytes(new File(module, "pom.xml").toPath()), StandardCharsets.UTF_8);
        Files.write(pom.toPath(), simulatorPom(own, release).getBytes(StandardCharsets.UTF_8));
        List<String> cmd = new ArrayList<String>(mvn);
        cmd.addAll(Arrays.asList("-B", "-f", pom.getPath()));
        cmd.addAll(args);
        cmd.addAll(Arrays.asList("dependency:build-classpath", "-Dmdep.outputFile=" + result.getPath()));
        File itsLog = new File(log.getPath().replaceFirst("\\.log$", "") + "-simulator.log");
        check(Proc.run(root, itsLog, cmd), itsLog);
        return readPaths(result, Charset.defaultCharset());
    }

    /// The class path that Maven's dependency plugin wrote: in UTF-8, or in that of the machine when the
    /// plugin is an older one. They differ on Windows, for a home directory with an umlaut in it.
    static String readPaths(File f, Charset machine) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString().trim();
        } catch (CharacterCodingException older) {
            return new String(b, machine).trim();
        }
    }

    /// A pom two directories below that of a module, with the same parent and repositories, which are
    /// what says where Codename One comes from.
    static String simulatorPom(String modulePom, String release) {
        String own = modulePom.replaceAll("(?s)<!--.*?-->", "");
        Matcher from = Pattern.compile("(?s)<repositories>.*?</repositories>").matcher(own);
        Matcher m = Pattern.compile("(?s)<parent>(.*?)</parent>").matcher(own);
        String parent = "";
        if (m.find()) {
            String given = m.group(1).replaceAll("<relativePath\\s*/>", "<relativePath></relativePath>");
            Matcher path = Pattern.compile("(?s)<relativePath>\\s*(.*?)\\s*</relativePath>").matcher(given);
            String to = path.find() ? path.group(1) : "../pom.xml";
            parent = "<parent>" + path.replaceAll("").trim() + "<relativePath>"
                    + (to.length() == 0 ? "" : "../../" + to) + "</relativePath></parent>";
        }
        return "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>" + parent
                + "<groupId>com.codename1.uidiff</groupId><artifactId>simulator</artifactId><version>1</version>"
                + "<packaging>pom</packaging>" + (from.find() ? from.group() : "")
                + "<dependencies><dependency><groupId>com.codenameone</groupId>"
                + "<artifactId>codenameone-javase</artifactId><version>" + release + "</version><scope>compile</scope>"
                + "</dependency></dependencies></project>\n";
    }

    /// Gradle has no goal that prints a class path, so an init script adds a task to the
    /// project that applies the Codename One plugin; the build itself stays untouched.
    private void gradle(List<String> args, File log) throws IOException {
        File init = new File(log.getAbsoluteFile().getParentFile(), "cn1-ui-diff.init.gradle");
        File result = new File(log.getAbsoluteFile().getParentFile(), log.getName() + ".classpath");
        Proc.mkdirs(init.getParentFile());
        File other = new File(result.getPath() + ".other");
        Files.write(init.toPath(), gradleScript(module, result, other).getBytes(StandardCharsets.UTF_8));
        Files.deleteIfExists(result.toPath());
        Files.deleteIfExists(other.toPath());
        List<String> cmd = new ArrayList<String>(through);
        cmd.addAll(wrapper("gradlew", "gradle"));
        cmd.add("-q");
        cmd.add("--init-script");
        cmd.add(init.getAbsolutePath());
        cmd.addAll(args);
        cmd.add(GRADLE_TASK);
        check(Proc.run(root, log, cmd), log);
        File written = result.isFile() ? result : other;
        String[] lines = written.isFile() ? new String(Files.readAllBytes(written.toPath()),
                StandardCharsets.UTF_8).split("\n") : new String[0];
        if (lines.length != 2) {
            throw new IOException("in " + root + (lines.length == 0 ? " no project" : " none of the projects")
                    + " that applies the com.codenameone plugin is " + module);
        }
        classes = lines[0].trim();
        classpath = lines[1].trim();
    }

    private static String quoted(File f) {
        return "'" + f.getAbsolutePath().replace("\\", "/").replace("'", "\\'") + "'";
    }

    /// Every application of the build answers: that of `module` in a file of its own, and any other
    /// for a build that keeps the settings in another directory than the one that has the plugin.
    /// Several of those are several lines, and none of them is taken for the right one.
    static String gradleScript(File module, File result, File other) {
        return "allprojects {\n"
                + "  plugins.withId('com.codenameone') {\n"
                + "    tasks.register('" + GRADLE_TASK + "') {\n"
                + "      def main = project.sourceSets.main\n"
                + "      def cp = main.runtimeClasspath + main.compileClasspath"
                + " + project.configurations.getByName('cn1Simulator')\n"
                + "      def dirs = main.output.classesDirs\n"
                + "      dependsOn main.classesTaskName\n"
                + "      def mine = projectDir.canonicalFile == new File(" + quoted(module) + ").canonicalFile\n"
                + "      inputs.files(cp)\n"
                + "      outputs.upToDateWhen { false }\n"
                + "      doLast {\n"
                + "        def there = dirs.files.findAll { it.isDirectory() }.collect { it.path }\n"
                + "        def text = there.join(File.pathSeparator) + '\\n' + cp.asPath + '\\n'\n"
                + "        new File(mine ? " + quoted(result) + "\n"
                + "            : " + quoted(other) + ").append(text, 'UTF-8')\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
    }

    private void check(int status, File log) throws IOException {
        if (status != 0) {
            throw new IOException("the build of " + root + " failed; the end of " + log + ":\n" + Proc.tail(log));
        }
    }

    /// The project's own build tool, or the one that is installed. A wrapper that was unpacked from
    /// a zip or committed on Windows need not be executable, and it is not for this to change that.
    List<String> wrapper(String name, String fallback) {
        File w = new File(root, Proc.isWindows() ? name + ("mvnw".equals(name) ? ".cmd" : ".bat") : name);
        if (!w.isFile()) {
            return Arrays.asList(Proc.isWindows() ? fallback + ("mvn".equals(fallback) ? ".cmd" : ".bat") : fallback);
        }
        return w.canExecute() ? Arrays.asList(w.getAbsolutePath()) : Arrays.asList("sh", w.getAbsolutePath());
    }
}
