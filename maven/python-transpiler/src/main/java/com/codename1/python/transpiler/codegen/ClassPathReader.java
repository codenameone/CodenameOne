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

import com.codename1.python.transpiler.api.ClassSource;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads the public shape of compiled classes -- access, supertypes, fields
/// and methods -- from a [ClassSource]: a build's class path of jars and
/// directories with the running JDK for `java.*`, or a device's stub library. Only what the interop generator needs, and no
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

    private final ClassSource source;
    /// Whether the class path carries a class library of its own (an
    /// application's `java-runtime`, ParparVM's `JavaAPI`, the device's stub
    /// library): then `java.*` resolves there alone, and an API the device
    /// lacks is reported at the import instead of being bridged from the host
    /// JDK.
    private final boolean ownClassLibrary;
    private final Map<String, ClassInfo> cache = new HashMap<String, ClassInfo>();

    public ClassPathReader(ClassSource source) throws IOException {
        this.source = source;
        ownClassLibrary = source.classFile("java/lang/Object.class") != null;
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
        byte[] jdk = source.jdkClass(name + ".class");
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
        return source.poolNames(prefix);
    }

    /// Adds to `out` every identifier among the constant pool strings of the
    /// class file `b`; see [ClassSource#poolNames(String)].
    public static void poolNames(byte[] b, java.util.Set<String> out) throws IOException {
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
        byte[] b = source.classFile(path);
        if (b != null) {
            return b;
        }
        if (!ownClassLibrary && (path.startsWith("java/") || path.startsWith("javax/"))) {
            return source.jdkClass(path);
        }
        return null;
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
                pass(in, len);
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

    /** Passes over an attribute nobody reads. A damaged length is an error here, not an array of that size. */
    private static void pass(DataInputStream in, int len) throws IOException {
        // cn1-rule: SkipsPastTheEnd - the class is in memory, where a skip ends with the bytes
        if (len < 0 || in.skipBytes(len) != len) {
            throw new IOException("attribute cut short");
        }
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
                    pass(in, len);
                }
            }
            r.add(new Member(access, name, desc, sig));
        }
        return r;
    }

    @Override
    public void close() throws IOException {
        source.close();
    }
}
