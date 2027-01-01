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
package com.codename1.tools.translator;

import com.codename1.tools.translator.classfile.ClassReader;
import com.codename1.tools.translator.classfile.Handle;
import com.codename1.tools.translator.classfile.tree.AbstractInsnNode;
import com.codename1.tools.translator.classfile.tree.ClassNode;
import com.codename1.tools.translator.classfile.tree.FieldInsnNode;
import com.codename1.tools.translator.classfile.tree.FieldNode;
import com.codename1.tools.translator.classfile.tree.InvokeDynamicInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodNode;
import com.codename1.tools.translator.classfile.tree.TypeInsnNode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds java.* classes and members that our own translated code names and the
 * device class library (vm/JavaAPI) does not have.
 *
 * <p>The ports compile against the JDK, so a call such as {@code String.split}
 * compiles. An application's own classes are checked, and such calls moved to
 * the framework's equivalents, by the application's build; a port is a prebuilt
 * jar that build never looks into. The reference then reaches the C linker as
 * an undefined symbol, and only in an application that uses the feature: the
 * desktop ports' contacts failed every link this way while our sample
 * application, which reads no contacts, stayed green.</p>
 *
 * <pre>
 *   java -cp classes com.codename1.tools.translator.RuntimeApiVerifier \
 *       --runtime vm/JavaAPI/target/classes class-dir [class-dir ...]
 * </pre>
 *
 * <p>Exit status 0 when every reference resolves, 1 when one does not, 2 when
 * there was nothing to read.</p>
 */
public final class RuntimeApiVerifier {
    /** Name and descriptor of every member, by internal class name. */
    private final Map<String, Set<String>> members = new HashMap<String, Set<String>>();
    private final Map<String, List<String>> parents = new HashMap<String, List<String>>();

    public RuntimeApiVerifier(File runtimeClasses) throws IOException {
        for (File file : classFiles(runtimeClasses)) {
            ClassNode cn = read(file, ClassReader.SKIP_CODE);
            Set<String> names = new HashSet<String>();
            for (MethodNode m : cn.methods) {
                names.add(m.name + m.desc);
            }
            for (FieldNode f : cn.fields) {
                names.add(f.name + ":" + f.desc);
            }
            members.put(cn.name, names);
            List<String> up = new ArrayList<String>();
            if (cn.superName != null) {
                up.add(cn.superName);
            }
            up.addAll(cn.interfaces);
            parents.put(cn.name, up);
        }
    }

    int runtimeClassCount() {
        return members.size();
    }

    /** One line for each reference in the tree that the runtime cannot answer. */
    public Collection<String> check(File classes) throws IOException {
        Set<String> out = new TreeSet<String>();
        for (File file : classFiles(classes)) {
            ClassNode cn = read(file, ClassReader.SKIP_FRAMES);
            for (MethodNode m : cn.methods) {
                String from = cn.name.replace('/', '.') + "." + m.name;
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    checkInstruction(from, insn, out);
                }
            }
        }
        return out;
    }

    private void checkInstruction(String from, AbstractInsnNode insn, Set<String> out) {
        if (insn instanceof MethodInsnNode) {
            MethodInsnNode call = (MethodInsnNode) insn;
            checkMember(from, call.owner, call.name + call.desc, out);
        } else if (insn instanceof FieldInsnNode) {
            FieldInsnNode field = (FieldInsnNode) insn;
            checkMember(from, field.owner, field.name + ":" + field.desc, out);
        } else if (insn instanceof TypeInsnNode) {
            checkMember(from, ((TypeInsnNode) insn).desc, null, out);
        } else if (insn instanceof InvokeDynamicInsnNode) {
            // A method reference, String::split say, is an argument of the bootstrap.
            // The bootstrap itself is the translator's to answer.
            for (Object arg : ((InvokeDynamicInsnNode) insn).bsmArgs) {
                if (arg instanceof Handle) {
                    Handle h = (Handle) arg;
                    boolean isMethod = h.getDesc().startsWith("(");
                    checkMember(from, h.getOwner(), h.getName() + (isMethod ? "" : ":") + h.getDesc(), out);
                }
            }
        }
    }

    private void checkMember(String from, String owner, String member, Set<String> out) {
        // An array's own members (clone, length) are the translator's.
        if (!owner.startsWith("java/")) {
            return;
        }
        if (!members.containsKey(owner)) {
            out.add(from + " uses " + owner.replace('/', '.') + ", a class vm/JavaAPI does not have");
        } else if (member != null && !has(owner, member, new HashSet<String>())) {
            out.add(from + " uses " + owner.replace('/', '.') + "." + member
                    + ", which vm/JavaAPI does not have");
        }
    }

    private boolean has(String type, String member, Set<String> seen) {
        if (!seen.add(type)) {
            return false;
        }
        Set<String> own = members.get(type);
        if (own == null) {
            return false;
        }
        if (own.contains(member)) {
            return true;
        }
        // A constructor is never inherited.
        if (member.startsWith("<init>")) {
            return false;
        }
        for (String parent : parents.get(type)) {
            if (has(parent, member, seen)) {
                return true;
            }
        }
        // An interface's reference may name a member of Object.
        return has("java/lang/Object", member, seen);
    }

    private static List<File> classFiles(File root) {
        List<File> out = new ArrayList<File>();
        File[] children = root.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    out.addAll(classFiles(child));
                } else if (child.getName().endsWith(".class")) {
                    out.add(child);
                }
            }
        }
        return out;
    }

    private static ClassNode read(File file, int flags) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int length = in.read(buffer);
            while (length >= 0) {
                bytes.write(buffer, 0, length);
                length = in.read(buffer);
            }
            ClassNode cn = new ClassNode();
            new ClassReader(bytes.toByteArray()).accept(cn, flags);
            return cn;
        } finally {
            in.close();
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 3 || !"--runtime".equals(args[0])) {
            System.err.println("usage: RuntimeApiVerifier --runtime <classes> <classes> [<classes> ...]");
            System.exit(2);
            return;
        }
        RuntimeApiVerifier verifier = new RuntimeApiVerifier(new File(args[1]));
        // Against an empty library everything is missing; an empty tree has nothing
        // missing. Neither is an answer.
        if (!verifier.members.containsKey("java/lang/Object")) {
            System.err.println("runtime-api: no class library under " + args[1]);
            System.exit(2);
            return;
        }
        int found = 0;
        for (int iter = 2; iter < args.length; iter++) {
            File root = new File(args[iter]);
            int classes = classFiles(root).size();
            if (classes == 0) {
                System.err.println("runtime-api: no classes under " + root);
                System.exit(2);
                return;
            }
            Collection<String> missing = verifier.check(root);
            for (String line : missing) {
                System.err.println("runtime-api: " + line);
            }
            found += missing.size();
            System.out.println("runtime-api: " + classes + " classes read under " + root
                    + ", " + missing.size() + " missing reference(s)");
        }
        if (found > 0) {
            System.err.println("runtime-api: this code is translated as it is, so a missing member is an"
                    + " undefined symbol at link. Call what the device has; for the String members that"
                    + " take a regular expression that is com.codename1.util.regex.StringRegex.");
            System.exit(1);
        }
    }
}
