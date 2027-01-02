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
package com.codename1.tools.advisor;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/// Compiles what is changed in the window, so a finding about a class is gone only when it is.
///
/// The classes go to a copy of the build's own. Those in the project are left alone: a class written
/// there without the rest of the build would be taken for a built one by the next.
final class SourceCompiler {
    /// A member or a message at a place of a text.
    static final class Mark {
        final String path;
        final int line;
        final int column;
        final String text;

        Mark(String path, int line, int column, String text) {
            this.path = path;
            this.line = line;
            this.column = column;
            this.text = text;
        }
    }

    /// One thing that can be written at the cursor.
    static final class Member {
        final String shown;
        final String inserted;
        final String type;
        final String detail;

        Member(String shown, String inserted, String type, String detail) {
            this.shown = shown;
            this.inserted = inserted;
            this.type = type;
            this.detail = detail;
        }
    }

    private static final String HERE = "cn1WhatIsHere";
    private static final int MEMBERS = 3000;

    private final List<File> classes;
    private final List<File> classpath;
    private final File work;
    private final List<File> staged = new ArrayList<File>();

    /// @param classes the directories the build compiled to
    /// @param classpath what else the sources are compiled against
    SourceCompiler(List<File> classes, List<File> classpath) throws IOException {
        this.classes = classes;
        this.classpath = classpath;
        this.work = Files.createTempDirectory("app-advisor").toFile();
        for (int i = 0; i < classes.size(); i++) {
            File to = new File(work, "classes" + i);
            copy(classes.get(i).toPath(), to.toPath());
            staged.add(to);
        }
        Files.createDirectories(new File(work, "none").toPath());
    }

    /// The copies, in the order of the originals.
    List<File> staged() {
        return staged;
    }

    /// The class file of a source in the project's own classes, or null.
    File built(String type) {
        for (File dir : classes) {
            File f = new File(dir, type + ".class");
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }

    /// The type a source's file name declares, as `com/acme/Main`.
    static String type(String path, String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;").matcher(text);
        String name = path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf('.'));
        return m.find() ? m.group(1).replace('.', '/') + '/' + name : name;
    }

    /// Compiles sources, by path, into the copy, and answers the errors. With any, the copy is as it was.
    List<Mark> compile(Map<String, String> sources) throws IOException {
        File out = Files.createTempDirectory(work.toPath(), "out").toFile();
        List<Mark> errors = run(sources, out, null, "-proc:none");
        if (errors.isEmpty() && !staged.isEmpty()) {
            for (Map.Entry<String, String> s : sources.entrySet()) {
                // A class the source has no more must not stay.
                forget(type(s.getKey(), s.getValue()));
            }
            copy(out.toPath(), staged.get(0).toPath());
        }
        delete(out);
        return errors;
    }

    /// Takes the classes of a source out of the copy: those named after it, and the others that say they
    /// come from its file. `type` is what the name of the file declares.
    void forget(String type) throws IOException {
        String name = type.substring(type.lastIndexOf('/') + 1);
        for (File dir : staged) {
            File[] old = new File(dir, type).getParentFile().listFiles();
            for (File f : old == null ? new File[0] : old) {
                if (f.isFile() && f.getName().endsWith(".class") && (f.getName().equals(name + ".class")
                        || f.getName().startsWith(name + '$') || (name + ".java").equals(sourceOf(f)))) {
                    Files.delete(f.toPath());
                }
            }
        }
    }

    /// The name of the file a class was compiled from, or null when it does not say.
    private static String sourceOf(File f) throws IOException {
        final String[] name = new String[1];
        new org.objectweb.asm.ClassReader(Files.readAllBytes(f.toPath())).accept(
                new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitSource(String source, String debug) {
                        name[0] = source;
                    }
                }, org.objectweb.asm.ClassReader.SKIP_CODE);
        return name[0];
    }

    /// The errors of a source that is not saved.
    List<Mark> check(String path, String text) throws IOException {
        Map<String, String> one = new TreeMap<String, String>();
        one.put(path, text);
        File out = Files.createTempDirectory(work.toPath(), "out").toFile();
        List<Mark> errors = run(one, out, null, "-proc:none");
        delete(out);
        return errors;
    }

    /// What can follow the dot before `offset`.
    List<Member> members(String path, String text, int offset) throws IOException {
        int start = offset;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        if (start == 0 || text.charAt(start - 1) != '.') {
            return new ArrayList<Member>();
        }
        File out = Files.createTempDirectory(work.toPath(), "out").toFile();
        String owner = owner(path, text, start, offset, false, out);
        if (owner == null) {
            // A lambda on one line that is not closed yet.
            owner = owner(path, text, start, offset, true, out);
        }
        List<Member> found = new ArrayList<Member>();
        if (owner != null) {
            int name = start - 1;
            while (name > 0 && Character.isJavaIdentifierPart(text.charAt(name - 1))) {
                name--;
            }
            // `Button.` asks for what is static, and `button.` or `button().` for the rest.
            boolean statics = name < start - 1 && Character.isUpperCase(text.charAt(name));
            Map<String, String> one = new TreeMap<String, String>();
            one.put("Cn1Members.java", "class Cn1Members { }");
            // cn1-rule: DropsProblems - the source is an empty class of ours, and the answer is what the reader
            // found
            run(one, out, new Reader(owner, type(path, text), statics, found));
        }
        delete(out);
        return found;
    }

    /// The type of what is before the dot at `start`, asked of the compiler by calling something it
    /// cannot have. Null when the rest of the file does not parse either.
    private String owner(String path, String text, int start, int offset, boolean blocks, File out) throws IOException {
        int end = text.indexOf('\n', offset);
        String rest = text.substring(offset, end < 0 ? text.length() : end).trim();
        StringBuilder probe = new StringBuilder(text.substring(0, start)).append(HERE).append("()");
        if (rest.isEmpty()) {
            // The line is not finished: close what it opened, so the rest of the file still parses.
            StringBuilder open = new StringBuilder();
            for (int i = text.lastIndexOf('\n', start - 1) + 1; i < start; i++) {
                char c = text.charAt(i);
                if (c == '(' || c == '{' && blocks) {
                    open.append(c);
                } else if ((c == ')' || c == '}' && blocks) && open.length() > 0) {
                    open.setLength(open.length() - 1);
                }
            }
            for (int i = open.length() - 1; i >= 0; i--) {
                probe.append(open.charAt(i) == '(' ? ")" : "; }");
            }
            probe.append(';');
        }
        probe.append(text.substring(offset));
        Map<String, String> one = new TreeMap<String, String>();
        one.put(path, probe.toString());
        for (Mark m : run(one, out, null, "-proc:none", "-XDdiags.formatterOptions=-simpleNames,-where")) {
            java.util.regex.Matcher at = java.util.regex.Pattern.compile("(?s).*" + HERE
                    + ".*location: .*?(?:of type|class|interface|enum) ([\\w.$]+).*").matcher(m.text);
            if (at.matches()) {
                return at.group(1);
            }
        }
        return null;
    }

    private List<Mark> run(Map<String, String> sources, File out, AbstractProcessor processor, String... more)
            throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new IOException("This Java has no compiler. Start the advisor with a JDK.");
        }
        DiagnosticCollector<JavaFileObject> said = new DiagnosticCollector<JavaFileObject>();
        StandardJavaFileManager files = javac.getStandardFileManager(said, Locale.ENGLISH, StandardCharsets.UTF_8);
        List<Mark> errors = new ArrayList<Mark>();
        try {
            StringBuilder cp = new StringBuilder();
            List<File> all = new ArrayList<File>(staged);
            all.addAll(classpath);
            for (File f : all) {
                cp.append(cp.length() == 0 ? "" : File.pathSeparator).append(f.getPath());
            }
            String level = level(sources);
            List<String> options = new ArrayList<String>(Arrays.asList("-d", out.getPath(), "-cp", cp.toString(),
                    "-sourcepath", new File(work, "none").getPath(), "-source", level, "-target", level,
                    "-nowarn", "-g", "-encoding", "UTF-8", "-Xmaxerrs", "50"));
            options.addAll(Arrays.asList(more));
            List<JavaFileObject> units = new ArrayList<JavaFileObject>();
            for (Map.Entry<String, String> s : sources.entrySet()) {
                units.add(new Text(s.getKey(), s.getValue()));
            }
            JavaCompiler.CompilationTask task = javac.getTask(null, files, said, options, null, units);
            if (processor != null) {
                task.setProcessors(java.util.Collections.singletonList(processor));
            }
            boolean ok = task.call();
            for (Diagnostic<? extends JavaFileObject> d : said.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) {
                    errors.add(new Mark(d.getSource() instanceof Text ? ((Text) d.getSource()).path : "",
                            (int) Math.max(1, d.getLineNumber()), (int) Math.max(1, d.getColumnNumber()),
                            d.getMessage(Locale.ENGLISH)));
                }
            }
            if (!ok && errors.isEmpty()) {
                errors.add(new Mark("", 1, 1, "The compiler failed without a message."));
            }
        } finally {
            files.close();
        }
        return errors;
    }

    /// The language level the build compiled these sources for.
    private String level(Map<String, String> sources) throws IOException {
        int major = 52;
        for (Map.Entry<String, String> s : sources.entrySet()) {
            File f = built(type(s.getKey(), s.getValue()));
            if (f != null) {
                byte[] b = Files.readAllBytes(f.toPath());
                major = Math.max(major, b.length > 7 ? (b[6] & 0xff) << 8 | b[7] & 0xff : 0);
            }
        }
        return major == 52 ? "1.8" : String.valueOf(major - 44);
    }

    void close() throws IOException {
        delete(work);
    }

    private static void copy(final Path from, final Path to) throws IOException {
        if (!Files.isDirectory(from)) {
            Files.createDirectories(to);
            return;
        }
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.copy(f, to.resolve(from.relativize(f)), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /// Only ever a directory this class made.
    private static void delete(File dir) throws IOException {
        Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static final class Text extends SimpleJavaFileObject {
        private final String path;
        private final String text;

        Text(String path, String text) {
            super(uri(path.substring(path.lastIndexOf('/') + 1)), Kind.SOURCE);
            this.path = path;
            this.text = text;
        }

        /// The compiler holds the name of a public class to this, so it is the file's own.
        private static URI uri(String name) {
            try {
                return new URI("string", null, '/' + name, null);
            } catch (java.net.URISyntaxException e) {
                throw new IllegalArgumentException(name, e);
            }
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return text;
        }
    }

    /// Lists the members of a type, which only a processor may look up.
    private static final class Reader extends AbstractProcessor {
        private final String owner;
        private final String from;
        private final boolean statics;
        private final List<Member> to;

        Reader(String owner, String from, boolean statics, List<Member> to) {
            this.owner = owner;
            this.from = from;
            this.statics = statics;
            this.to = to;
        }

        @Override
        public Set<String> getSupportedAnnotationTypes() {
            return java.util.Collections.singleton("*");
        }

        @Override
        public SourceVersion getSupportedSourceVersion() {
            return SourceVersion.latest();
        }

        @Override
        public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
            TypeElement type = round.processingOver() ? null : processingEnv.getElementUtils().getTypeElement(owner);
            if (type == null) {
                return false;
            }
            Set<String> seen = new TreeSet<String>();
            Map<String, Member> sorted = new TreeMap<String, Member>();
            for (Element e : (Collection<? extends Element>) processingEnv.getElementUtils().getAllMembers(type)) {
                Set<Modifier> m = e.getModifiers();
                boolean mine = processingEnv.getElementUtils().getPackageOf(e).getQualifiedName().toString().replace('.', '/')
                        .equals(from.contains("/") ? from.substring(0, from.lastIndexOf('/')) : "");
                if (m.contains(Modifier.STATIC) != statics || m.contains(Modifier.PRIVATE)
                        || !m.contains(Modifier.PUBLIC) && !mine) {
                    continue;
                }
                String name = e.getSimpleName().toString();
                String of = e.getEnclosingElement().getSimpleName().toString();
                if (e.getKind() == ElementKind.METHOD) {
                    ExecutableElement x = (ExecutableElement) e;
                    StringBuilder args = new StringBuilder();
                    for (VariableElement v : x.getParameters()) {
                        args.append(args.length() == 0 ? "" : ", ").append(simple(v.asType().toString()));
                    }
                    String shown = name + '(' + args + ')';
                    if (seen.add(shown)) {
                        // What every object has comes last.
                        sorted.put(("Object".equals(of) ? "1" : "0") + shown, new Member(shown,
                                name + (args.length() == 0 ? "()" : "("), "method", simple(x.getReturnType().toString()) + "  " + of));
                    }
                } else if (e.getKind().isField()) {
                    sorted.put('0' + name, new Member(name, name, "field", simple(e.asType().toString()) + "  " + of));
                }
            }
            for (Member m : sorted.values()) {
                if (to.size() < MEMBERS) {
                    to.add(m);
                }
            }
            return false;
        }

        private static String simple(String type) {
            return type.replaceAll("@[\\w.]+ ?", "").replaceAll("\\b(?:\\w+\\.)+(\\w)", "$1");
        }
    }
}
