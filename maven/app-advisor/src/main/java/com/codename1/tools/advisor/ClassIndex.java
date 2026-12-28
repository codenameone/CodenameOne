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

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/// What the application's compiled classes, and those of its cn1libs, refer to, and on which line.
final class ClassIndex {
    /// One reference.
    static final class Use {
        /// `com/x/Type` or `com/x/Type#member`.
        final String api;
        /// The internal name of the class holding it.
        final String from;
        /// The source file that class was compiled from, without a path, or null.
        final String sourceFile;
        /// The line, or 0.
        final int line;
        /// The library the class came from, or null for the application's own.
        final String library;

        Use(String api, String from, String sourceFile, int line, String library) {
            this.api = api;
            this.from = from;
            this.sourceFile = sourceFile;
            this.line = line;
            this.library = library;
        }
    }

    /// The first use of each API in each class, by API.
    private final Map<String, List<Use>> uses = new LinkedHashMap<String, List<Use>>();
    private final Map<String, List<Use>> byClass = new HashMap<String, List<Use>>();
    private final java.util.Set<String> application = new java.util.HashSet<String>();
    private int applicationClasses;
    /// The runtime of a compatibility layer, which the build copies among the application's classes.
    private static final Pattern RUNTIME = Pattern.compile("com/codename1/(android|desktop|fx|unity)compat/.*");
    /// What an application has to extend: that alone says nothing of what it uses.
    private static final Pattern FRAME = Pattern.compile(".*(Activity|Fragment|Application|Service|Lifecycle|BroadcastReceiver"
            + "|ContentProvider)");
    private static final Pattern SCREEN = Pattern.compile("com/codename1/ui/Form"
            + "|com/codename1/(android|desktop|fx)compat/.*(Activity|Fragment|JFrame|JDialog|Stage|Scene)");
    /// Where the application first calls a class of a runtime, by the outermost class around it.
    private final Map<String, Use> called = new HashMap<String, Use>();
    /// The constructors of a map that take no centre, so it opens where the user is.
    private static final Pattern CENTRES_ITSELF = Pattern.compile("<init>\\((Lcom/codename1/maps/providers/MapProvider;)?\\)V");
    static final String HERE = "(here)";
    private final Map<String, String> parents = new HashMap<String, String>();

    /// What the constants a method is called with say about it, as a suffix of its name: a null puts a
    /// store back to asking nothing, and a camera or a call may be without sound or without a picture.
    private static String said(String method, String constants) {
        if ("requireBiometrics".equals(method)) {
            return constants.endsWith("n") ? "(null)" : "";
        }
        if ("captureAudio".equals(method)) {
            return constants.endsWith("0") ? "(false)" : "";
        }
        if ("openUserMedia".equals(method) && constants.matches(".*[01]{3}")) {
            String c = constants.substring(constants.length() - 3);
            return c.startsWith("10") ? "(audio)" : c.startsWith("01") ? "(video)" : "";
        }
        return "";
    }

    private ClassIndex() {
    }

    /// Reads a directory of the application's classes and the archives of its libraries.
    static ClassIndex read(List<File> classes, List<File> libraries) throws IOException {
        ClassIndex index = new ClassIndex();
        for (File dir : classes) {
            index.directory(dir);
        }
        for (File lib : libraries) {
            index.archive(lib);
        }
        return index;
    }

    /// How many classes the application itself has.
    int applicationClasses() {
        return applicationClasses;
    }

    /// Whether the application itself declares this class, under its internal name.
    boolean isApplication(String cls) {
        return application.contains(cls);
    }

    /// The reference itself, or for one in a runtime the place where the application calls that class,
    /// and null when it calls it nowhere: a runtime holds everything its layer can do.
    private Use inApplication(Use u) {
        if (!RUNTIME.matcher(u.from).matches()) {
            return u;
        }
        Use c = called.get(outer(u.from));
        return c == null ? null : new Use(u.api, c.from, c.sourceFile, c.line, c.library);
    }

    private Use located(Use u) {
        Use here = u == null ? null : inApplication(u);
        return here == null ? u : here;
    }

    /// How many classes of the application are a screen.
    int screens() {
        int n = 0;
        for (String cls : application) {
            String c = cls;
            // A class cannot be its own ancestor, but the files of two builds can say so.
            for (int i = 0; c != null && i < 50 && !SCREEN.matcher(c).matches(); i++) {
                c = parents.get(c);
            }
            n += c != null && SCREEN.matcher(c).matches() ? 1 : 0;
        }
        return n;
    }

    private static String outer(String cls) {
        int nested = cls.indexOf('$');
        return nested < 0 ? cls : cls.substring(0, nested);
    }

    /// The references whose API matches `regex` as a whole, the application's own first.
    List<Use> find(String regex) {
        Pattern p = Pattern.compile(regex);
        List<Use> own = new ArrayList<Use>();
        List<Use> libs = new ArrayList<Use>();
        for (Map.Entry<String, List<Use>> e : uses.entrySet()) {
            if (p.matcher(e.getKey()).matches()) {
                for (Use u : e.getValue()) {
                    Use here = inApplication(u);
                    if (here != null) {
                        (here.library == null ? own : libs).add(here);
                    }
                }
            }
        }
        own.addAll(libs);
        return own;
    }

    /// Like [#first], and for a nested class without a line, such as a listener, a line of the class
    /// around it when that one uses the same.
    Use nearest(String from, String api) {
        Use u = first(from, api);
        if (u == null || u.line == 0) {
            Use around = first(outer(from), api);
            if (around != null && around.line > 0) {
                return new Use(api, around.from, around.sourceFile, around.line, around.library);
            }
        }
        return u;
    }

    /// The place in class `from` that refers to `api`, or null. A field or a parameter of a type has
    /// no line, so one with a line that is as near comes before it: a member of the type, then
    /// anything else of its package.
    Use first(String from, String api) {
        Use found = null;
        int best = 0;
        List<Use> all = byClass.get(from);
        if (all != null) {
            String near = api.substring(0, api.lastIndexOf('/') + 1);
            for (Use u : all) {
                boolean lined = u.line > 0;
                int rank = u.api.equals(api) ? lined ? 5 : 2 : u.api.startsWith(api) ? lined ? 4 : 1
                        : lined && !near.isEmpty() && u.api.startsWith(near) ? 3 : 0;
                if (rank > best) {
                    best = rank;
                    found = u;
                }
            }
        }
        return located(found);
    }

    /// Something class `from` refers to, or null when the application has no such class.
    Use anyIn(String from) {
        List<Use> all = byClass.get(from);
        return all == null || all.isEmpty() ? null : located(all.get(0));
    }

    private void directory(File dir) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File f : children) {
            if (f.isDirectory()) {
                directory(f);
            } else if (f.getName().endsWith(".class")) {
                byte[] bytes = Files.readAllBytes(f.toPath());
                boolean runtime = RUNTIME.matcher(new ClassReader(bytes).getClassName()).matches();
                applicationClasses += runtime ? 0 : 1;
                scan(bytes, runtime ? "the compatibility runtime" : null);
            }
        }
    }

    private void archive(File lib) throws IOException {
        if (lib.isDirectory()) {
            // Another module of the same project, not a library somebody else wrote.
            directory(lib);
            return;
        }
        for (byte[] c : entries(lib, "").values()) {
            scan(c, lib.getName());
        }
    }

    /// The classes of an archive by path, and the file called `other`. Those of an Android library are in
    /// archives within it.
    static Map<String, byte[]> entries(File lib, String other) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(lib)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                ZipEntry entry = e.nextElement();
                boolean nested = lib.getName().endsWith(".aar") && entry.getName().matches("classes\\.jar|libs/[^/]+\\.jar");
                if (nested || isWanted(entry.getName(), other)) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        if (nested) {
                            nested(new ZipInputStream(in), other, out);
                        } else {
                            out.put(entry.getName(), bytes(in));
                        }
                    }
                }
            }
        }
        return out;
    }

    private static void nested(ZipInputStream in, String other, Map<String, byte[]> out) throws IOException {
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            if (isWanted(e.getName(), other) && !out.containsKey(e.getName())) {
                out.put(e.getName(), bytes(in));
            }
        }
    }

    private static boolean isWanted(String name, String other) {
        return name.equals(other) || name.endsWith(".class") && !name.startsWith("META-INF/");
    }

    static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private void scan(byte[] bytes, String library) {
        new ClassReader(bytes).accept(new Scanner(library), ClassReader.SKIP_FRAMES);
    }

    /// Collects the references of one class.
    private final class Scanner extends ClassVisitor {
        private final String library;
        private String name;
        private String source;
        private final List<String> header = new ArrayList<String>();

        Scanner(String library) {
            super(Opcodes.ASM9);
            this.library = library;
        }

        private void add(String api, int line) {
            if (api.startsWith("java/lang/")) {
                return;
            }
            List<Use> l = uses.get(api);
            if (l == null) {
                l = new ArrayList<Use>();
                uses.put(api, l);
            }
            Use last = l.isEmpty() ? null : l.get(l.size() - 1);
            if (last == null || !last.from.equals(name)) {
                add(l, new Use(api, name, source, line, library));
            } else if (last.line == 0 && line > 0) {
                // A field or a superclass has no line; a call that follows does.
                l.remove(l.size() - 1);
                byClass.get(name).remove(last);
                add(l, new Use(api, name, source, line, library));
            }
        }

        private void add(List<Use> l, Use u) {
            l.add(u);
            List<Use> mine = byClass.get(u.from);
            if (mine == null) {
                mine = new ArrayList<Use>();
                byClass.put(u.from, mine);
            }
            mine.add(u);
        }

        private void member(String owner, String api, int line) {
            if (RUNTIME.matcher(owner).matches() && !RUNTIME.matcher(name).matches()
                    && !FRAME.matcher(outer(owner)).matches() && !called.containsKey(outer(owner))) {
                called.put(outer(owner), new Use(api, name, source, line, library));
            }
            add(api, line);
        }

        private void type(Type t, int line) {
            Type element = t.getSort() == Type.ARRAY ? t.getElementType() : t;
            if (element.getSort() == Type.OBJECT) {
                add(element.getInternalName(), line);
            }
        }

        @Override
        public void visit(int version, int access, String cls, String signature, String superName,
                          String[] interfaces) {
            name = cls;
            parents.put(cls, superName);
            if (library == null) {
                application.add(cls);
            }
            if (superName != null) {
                header.add(superName);
            }
            if (interfaces != null) {
                header.addAll(java.util.Arrays.asList(interfaces));
            }
        }

        /// What the class extends and implements is told before its source file is, so it waits.
        @Override
        public void visitEnd() {
            for (String type : header) {
                add(type, 0);
            }
        }

        @Override
        public void visitSource(String file, String debug) {
            source = file;
        }

        @Override
        public FieldVisitor visitField(int access, String field, String descriptor, String signature, Object value) {
            type(Type.getType(descriptor), 0);
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String method, String descriptor, String signature,
                                         String[] exceptions) {
            return new MethodVisitor(Opcodes.ASM9) {
                private int line;
                /// The constants the last instructions put on the stack: `n` null, `0` false, `1` true.
                private String constants = "";
                private final Set<Label> targets = new HashSet<Label>();

                @Override
                public void visitLineNumber(int number, Label start) {
                    line = number;
                }

                @Override
                public void visitTypeInsn(int opcode, String cls) {
                    type(Type.getObjectType(cls), line);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String field, String fieldDescriptor) {
                    constants = "";
                    member(owner, owner + '#' + field, line);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String called, String calledDescriptor,
                                            boolean itf) {
                    String said = said(called, constants);
                    constants = "";
                    boolean here = "com/codename1/maps/MapComponent".equals(owner)
                            && CENTRES_ITSELF.matcher(called + calledDescriptor).matches();
                    member(owner, owner + '#' + called + (here ? HERE : said), line);
                }

                @Override
                public void visitInsn(int opcode) {
                    constants = opcode == Opcodes.ACONST_NULL ? constants + 'n' : opcode == Opcodes.ICONST_0
                            ? constants + '0' : opcode == Opcodes.ICONST_1 ? constants + '1' : "";
                }

                @Override
                public void visitVarInsn(int opcode, int variable) {
                    constants = "";
                }

                @Override
                public void visitJumpInsn(int opcode, Label target) {
                    constants = "";
                    targets.add(target);
                }

                @Override
                public void visitLabel(Label label) {
                    // Another branch may arrive here with a value: `c ? "Unlock" : null`.
                    constants = targets.contains(label) ? "" : constants;
                }

                @Override
                public void visitInvokeDynamicInsn(String indy, String indyDescriptor, org.objectweb.asm.Handle bsm,
                                                   Object... args) {
                    for (Object a : args) {
                        if (a instanceof org.objectweb.asm.Handle) {
                            org.objectweb.asm.Handle h = (org.objectweb.asm.Handle) a;
                            member(h.getOwner(), h.getOwner() + '#' + h.getName(), line);
                        }
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    constants = "";
                    if (value instanceof Type && ((Type) value).getSort() != Type.METHOD) {
                        type((Type) value, line);
                    }
                }
            };
        }
    }
}
