/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.codegen;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/// Reads the public shape of compiled classes -- access, supertypes, fields
/// and methods -- from a class path of jars and directories, and from the
/// running JDK for `java.*`. Only what the interop generator needs, and no
/// bytecode library: a class file's constant pool and member tables.
public final class ClassPathReader implements AutoCloseable {
    public static final int PUBLIC = 0x1;
    public static final int STATIC = 0x8;
    public static final int FINAL = 0x10;
    public static final int BRIDGE = 0x40;
    public static final int VARARGS = 0x80;
    public static final int INTERFACE = 0x200;
    public static final int ABSTRACT = 0x400;
    public static final int SYNTHETIC = 0x1000;

    /// One field or method.
    public static final class Member {
        public final int access;
        public final String name;
        public final String desc;
        /// The generic signature (`Signature` attribute), or null: it names
        /// the classes erasure hides, `Callback<PlayerDto>`.
        public final String signature;

        Member(int access, String name, String desc) {
            this(access, name, desc, null);
        }

        Member(int access, String name, String desc, String signature) {
            this.access = access;
            this.name = name;
            this.desc = desc;
            this.signature = signature;
        }

        public boolean is(int flag) {
            return (access & flag) != 0;
        }
    }

    /// One class.
    public static final class ClassInfo {
        public final int access;
        public final String superName;
        public final List<String> interfaces;
        public final List<Member> fields;
        public final List<Member> methods;

        ClassInfo(int access, String superName, List<String> interfaces, List<Member> fields,
                List<Member> methods) {
            this.access = access;
            this.superName = superName;
            this.interfaces = interfaces;
            this.fields = fields;
            this.methods = methods;
        }

        public boolean is(int flag) {
            return (access & flag) != 0;
        }
    }

    private final List<Object> roots = new ArrayList<Object>();
    /// Whether the class path carries a class library of its own (an
    /// application's `java-runtime`, ParparVM's `JavaAPI`): then `java.*`
    /// resolves there alone, and an API the device lacks is reported at the
    /// import instead of being bridged from the host JDK.
    private final boolean ownClassLibrary;
    private final Map<String, ClassInfo> cache = new HashMap<String, ClassInfo>();
    /// The names in each class directory, read once, for [#exactName(File)].
    private final Map<String, java.util.Set<String>> dirNames = new HashMap<String, java.util.Set<String>>();
    private FileSystem jrt;
    private ZipFile rtJar;
    private ZipFile ctSym;
    /// `java/lang/Math.class` to its Java 17 entry in `ct.sym`.
    private Map<String, ZipEntry> release17;

    /// The release the generated Java is compiled for (`javac --release
    /// 17`), as `ct.sym` spells releases: one base-36 digit each.
    private static final char RELEASE = Character.toUpperCase(Character.forDigit(17, 36));

    public ClassPathReader(List<File> classPath) throws IOException {
        for (File f : classPath) {
            if (f.isDirectory()) {
                roots.add(f);
            } else if (f.isFile() && !f.getName().endsWith(".pom")) {
                // A cn1lib reaches a project's class path as a pom-type
                // dependency (cn1-app-kit-lib), and Maven lists the .pom file
                // itself; it holds no classes, and is no archive to open.
                roots.add(new ZipFile(f));
            }
        }
        ownClassLibrary = fromRoots("java/lang/Object.class") != null;
    }

    /// The class with internal name `name` (`java/util/List`), or null.
    public ClassInfo find(String name) {
        if (cache.containsKey(name)) {
            return cache.get(name);
        }
        ClassInfo c = null;
        try {
            byte[] b = bytes(name + ".class");
            if (b != null) {
                c = parse(b);
                if (ownClassLibrary && (name.startsWith("java/") || name.startsWith("javax/"))) {
                    c = compilable(c, name);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read class " + name + ": " + e.getMessage(), e);
        }
        cache.put(name, c);
        return c;
    }

    /// `device` (a class of the project's own class library) with only the
    /// members Java 17 declares too. The generated Java is compiled by javac
    /// with `--release 17`, against the JDK's record of that release, so a
    /// member only the device library has (`String.indexOf(int, int, int)`,
    /// which JavaAPI carries from a later JDK) would be bridged and then not
    /// compile; one only the JDK has is already absent here. A class Java 17
    /// does not know is left as it is: there is nothing to compare it with.
    private ClassInfo compilable(ClassInfo device, String name) throws IOException {
        byte[] jdk = jdkClass(name + ".class");
        if (jdk == null) {
            return device;
        }
        ClassInfo release = parse(jdk);
        return new ClassInfo(device.access, device.superName, device.interfaces,
                common(device.fields, release.fields), common(device.methods, release.methods));
    }

    private static List<Member> common(List<Member> device, List<Member> release) {
        java.util.Set<String> known = new java.util.HashSet<String>();
        for (Member m : release) {
            // Accessible in Java 17 too: JavaAPI's Math has a public
            // constructor where the JDK's is private.
            if ((m.access & 0x5) != 0) {
                known.add(m.name + m.desc);
            }
        }
        List<Member> out = new ArrayList<Member>();
        for (Member m : device) {
            if (known.contains(m.name + m.desc)) {
                out.add(m);
            }
        }
        return out;
    }

    /// Every string in the constant pools of the classes under `prefix`
    /// (`com/codename1/python/`) that could be a Python name, or null
    /// when the class path has no class there. These are the names such
    /// classes may look up in a module or on an object.
    public java.util.Set<String> names(String prefix) throws IOException {
        java.util.Set<String> out = new java.util.HashSet<String>();
        boolean any = false;
        for (Object r : roots) {
            if (r instanceof File) {
                File d = new File((File) r, prefix);
                if (d.isDirectory()) {
                    try (java.util.stream.Stream<Path> w = Files.walk(d.toPath())) {
                        for (Path c : (Iterable<Path>) w::iterator) {
                            if (c.toString().endsWith(".class")) {
                                poolNames(Files.readAllBytes(c), out);
                                any = true;
                            }
                        }
                    }
                }
            } else {
                ZipFile z = (ZipFile) r; // NOPMD CloseResource - a class path root, closed by close()
                java.util.Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.getName().startsWith(prefix) && e.getName().endsWith(".class")) {
                        try (InputStream in = z.getInputStream(e)) {
                            poolNames(readAll(in), out);
                            any = true;
                        }
                    }
                }
            }
        }
        return any ? out : null;
    }

    private static void poolNames(byte[] b, java.util.Set<String> out) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(b));
        if (in.readInt() != 0xCAFEBABE) {
            return;
        }
        in.readInt();
        int n = in.readUnsignedShort();
        for (int i = 1; i < n; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1:
                    String u = in.readUTF();
                    if (identifier(u)) {
                        out.add(u);
                    }
                    break;
                case 7: case 8: case 16: case 19: case 20:
                    in.readUnsignedShort();
                    break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                    in.readInt();
                    break;
                case 5: case 6:
                    in.readLong();
                    i++;
                    break;
                case 15:
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                    break;
                default:
                    throw new IOException("unknown constant pool tag " + tag);
            }
        }
    }

    private static boolean identifier(String u) {
        if (u.isEmpty() || u.length() > 80) {
            return false;
        }
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            boolean ok = c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || i > 0 && c >= '0' && c <= '9';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private byte[] bytes(String path) throws IOException {
        byte[] b = fromRoots(path);
        if (b != null) {
            return b;
        }
        if (!ownClassLibrary && (path.startsWith("java/") || path.startsWith("javax/"))) {
            return jdkClass(path);
        }
        return null;
    }

    /// Whether `f` is spelled on disk the way it was asked for. A case
    /// insensitive file system (macOS, Windows) answers `isFile` for
    /// `CityRoute$LANDMARK.class` with `CityRoute$Landmark.class`, so a
    /// constant read off a class that has a nested class of the same letters
    /// was taken for that class, and the generated interop named a class
    /// that does not exist. A jar's entries are matched exactly already.
    private boolean exactName(File f) {
        File dir = f.getParentFile();
        String key = dir.getPath();
        java.util.Set<String> names = dirNames.get(key);
        if (names == null) {
            names = new java.util.HashSet<String>();
            String[] listed = dir.list();
            if (listed != null) {
                java.util.Collections.addAll(names, listed);
            }
            dirNames.put(key, names);
        }
        return names.contains(f.getName());
    }

    private byte[] fromRoots(String path) throws IOException {
        for (Object r : roots) {
            if (r instanceof File) {
                File f = new File((File) r, path);
                if (f.isFile() && exactName(f)) {
                    return Files.readAllBytes(f.toPath());
                }
            } else {
                ZipFile z = (ZipFile) r; // NOPMD CloseResource - a class path root, closed by close()
                ZipEntry e = z.getEntry(path);
                if (e != null) {
                    try (InputStream in = z.getInputStream(e)) {
                        return readAll(in);
                    }
                }
            }
        }
        return null;
    }

    /// A JDK class, as Java 17 declares it. The generated Java is compiled
    /// with `--release 17`, which checks it against the JDK's own record of
    /// each release's API (`lib/ct.sym`); a member read from a newer
    /// running JDK instead (`Math.TAU`, from 19) would be bridged and then
    /// fail to compile. Without `ct.sym`, from the module image on JDK 9 and
    /// newer and from `rt.jar` on JDK 8.
    private byte[] jdkClass(String path) throws IOException {
        if (jrt == null && rtJar == null) {
            File home = new File(System.getProperty("java.home"));
            File rt = new File(home, "lib/rt.jar");
            File ct = new File(home, "lib/ct.sym");
            if (rt.isFile()) {
                rtJar = new ZipFile(rt);
            } else {
                jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
                if (ct.isFile()) {
                    ctSym = new ZipFile(ct);
                    release17 = indexRelease(ctSym);
                }
            }
        }
        if (release17 != null && !release17.isEmpty()) {
            ZipEntry e = release17.get(path);
            if (e == null) {
                return null;
            }
            try (InputStream in = ctSym.getInputStream(e)) {
                return readAll(in);
            }
        }
        if (rtJar != null) {
            ZipEntry e = rtJar.getEntry(path);
            if (e == null) {
                return null;
            }
            try (InputStream in = rtJar.getInputStream(e)) {
                return readAll(in);
            }
        }
        Path p = jrt.getPath("modules", "java.base", path);
        return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
    }

    /// The `java.base` classes of Java 17 in `ct.sym`, whose entries are
    /// `<releases>/java.base/java/lang/Math.sig`: the directory names every
    /// release that class file holds for.
    private static Map<String, ZipEntry> indexRelease(ZipFile ct) {
        Map<String, ZipEntry> out = new HashMap<String, ZipEntry>();
        java.util.Enumeration<? extends ZipEntry> en = ct.entries();
        String module = "/java.base/";
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String n = e.getName();
            int slash = n.indexOf('/');
            if (slash < 0 || !n.endsWith(".sig") || !n.startsWith(module, slash)
                    || n.substring(0, slash).indexOf(RELEASE) < 0) {
                continue;
            }
            out.put(n.substring(slash + module.length(), n.length() - 4) + ".class", e);
        }
        return out;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static ClassInfo parse(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(b));
        if (in.readInt() != 0xCAFEBABE) {
            throw new IOException("not a class file");
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int n = in.readUnsignedShort();
        String[] utf = new String[n];
        int[] classIdx = new int[n];
        for (int i = 1; i < n; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1:
                    utf[i] = in.readUTF();
                    break;
                case 7:
                    classIdx[i] = in.readUnsignedShort();
                    break;
                case 8: case 16: case 19: case 20:
                    in.readUnsignedShort();
                    break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                    in.readInt();
                    break;
                case 5: case 6:
                    in.readLong();
                    i++;
                    break;
                case 15:
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                    break;
                default:
                    throw new IOException("bad constant pool tag " + tag);
            }
        }
        int access = in.readUnsignedShort();
        int self = in.readUnsignedShort();
        int sup = in.readUnsignedShort();
        String superName = sup == 0 ? null : utf[classIdx[sup]];
        int ni = in.readUnsignedShort();
        List<String> interfaces = new ArrayList<String>();
        for (int i = 0; i < ni; i++) {
            interfaces.add(utf[classIdx[in.readUnsignedShort()]]);
        }
        List<Member> fields = members(in, utf);
        List<Member> methods = members(in, utf);
        // A nested class's real access is in InnerClasses: its own flags say
        // public for a protected member class, which code outside the
        // package cannot name.
        int na = in.readUnsignedShort();
        for (int a = 0; a < na; a++) {
            String an = utf[in.readUnsignedShort()];
            int len = in.readInt();
            if (!"InnerClasses".equals(an)) {
                in.readFully(new byte[len]);
                continue;
            }
            int entries = in.readUnsignedShort();
            for (int k = 0; k < entries; k++) {
                int inner = in.readUnsignedShort();
                in.readUnsignedShort();
                in.readUnsignedShort();
                int flags = in.readUnsignedShort();
                if (inner == self && (flags & PUBLIC) == 0) {
                    access &= ~PUBLIC;
                }
            }
        }
        return new ClassInfo(access, superName, interfaces, fields, methods);
    }

    private static List<Member> members(DataInputStream in, String[] utf) throws IOException {
        int n = in.readUnsignedShort();
        List<Member> r = new ArrayList<Member>(n);
        for (int i = 0; i < n; i++) {
            int access = in.readUnsignedShort();
            String name = utf[in.readUnsignedShort()];
            String desc = utf[in.readUnsignedShort()];
            int na = in.readUnsignedShort();
            String sig = null;
            for (int a = 0; a < na; a++) {
                String an = utf[in.readUnsignedShort()];
                int len = in.readInt();
                if ("Signature".equals(an) && len == 2) {
                    sig = utf[in.readUnsignedShort()];
                } else {
                    in.readFully(new byte[len]);
                }
            }
            r.add(new Member(access, name, desc, sig));
        }
        return r;
    }

    @Override
    public void close() throws IOException {
        for (Object r : roots) {
            if (r instanceof ZipFile) {
                ((ZipFile) r).close();
            }
        }
        if (rtJar != null) {
            rtJar.close();
        }
        if (ctSym != null) {
            ctSym.close();
        }
    }
}
