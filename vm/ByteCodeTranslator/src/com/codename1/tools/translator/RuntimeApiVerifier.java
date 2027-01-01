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
import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.Type;
import com.codename1.tools.translator.classfile.tree.AbstractInsnNode;
import com.codename1.tools.translator.classfile.tree.ClassNode;
import com.codename1.tools.translator.classfile.tree.FieldInsnNode;
import com.codename1.tools.translator.classfile.tree.FieldNode;
import com.codename1.tools.translator.classfile.tree.InvokeDynamicInsnNode;
import com.codename1.tools.translator.classfile.tree.LdcInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodNode;
import com.codename1.tools.translator.classfile.tree.MultiANewArrayInsnNode;
import com.codename1.tools.translator.classfile.tree.TryCatchBlockNode;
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
 * Finds JDK classes and members that the code of our own translated classes
 * uses and the device class library (vm/JavaAPI) does not have.
 *
 * <p>The ports compile against the JDK, so a call such as {@code String.split}
 * compiles. An application's own classes are checked, and such calls moved to
 * the framework's equivalents, by the application's build; a port is a prebuilt
 * jar that build never looks into. The reference then reaches the C linker as
 * an undefined symbol, and only in an application that uses the feature: the
 * desktop ports' contacts failed the link of every application that read them
 * while our sample application, which reads none, stayed green.</p>
 *
 * <p>Read are the supertypes of a class, its caught exceptions and every
 * instruction that names a class or a member, method references among them. A
 * member named through one of our own classes is looked up through its parents.
 * Not read: types that only a signature or an annotation names, and a class with
 * a parent that is neither ours nor the library's.</p>
 *
 * <pre>
 *   java -cp classes com.codename1.tools.translator.RuntimeApiVerifier \
 *       --runtime vm/JavaAPI/target/classes core-dir [port-dir ...]
 * </pre>
 *
 * <p>Exit status 0 when nothing is missing, 1 when something is, 2 when there
 * was nothing to read.</p>
 */
public final class RuntimeApiVerifier {
    private static final String STATIC = "static ";
    private static final String[] PLATFORM = {"java/", "javax/", "jdk/", "sun/", "com/sun/",
        "org/w3c/", "org/xml/", "org/ietf/", "org/omg/"};

    /** Key of every member, by internal class name: the library's and our own. */
    private final Map<String, Set<String>> members = new HashMap<String, Set<String>>();
    private final Map<String, List<String>> parents = new HashMap<String, List<String>>();

    /**
     * @param runtimeClasses the device class library
     * @param ourClasses every tree of ours that the checked code may extend
     */
    public RuntimeApiVerifier(File runtimeClasses, List<File> ourClasses) throws IOException {
        for (File root : ourClasses) {
            index(root);
        }
        // Last, so that the library's own class is the one that answers for its name.
        index(runtimeClasses);
    }

    private void index(File root) throws IOException {
        for (File file : classFiles(root)) {
            ClassNode cn = read(file, ClassReader.SKIP_CODE);
            Set<String> names = new HashSet<String>();
            for (MethodNode m : cn.methods) {
                names.add(key((m.access & Opcodes.ACC_STATIC) != 0, m.name, m.desc));
            }
            for (FieldNode f : cn.fields) {
                names.add(key((f.access & Opcodes.ACC_STATIC) != 0, f.name, f.desc));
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

    private static String key(boolean isStatic, String name, String desc) {
        return (isStatic ? STATIC : "") + name + (desc.startsWith("(") ? "" : ":") + desc;
    }

    /** One line for each reference in the tree that the library cannot answer. */
    public Collection<String> check(File classes) throws IOException {
        Set<String> out = new TreeSet<String>();
        for (File file : classFiles(classes)) {
            ClassNode cn = read(file, ClassReader.SKIP_FRAMES);
            String type = cn.name.replace('/', '.');
            for (String parent : parents.get(cn.name)) {
                checkType(type, parent, out);
            }
            for (MethodNode m : cn.methods) {
                String from = type + "." + m.name;
                for (TryCatchBlockNode block : m.tryCatchBlocks) {
                    if (block.type != null) {
                        checkType(from, block.type, out);
                    }
                }
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    checkInstruction(from, insn, out);
                }
            }
        }
        return out;
    }

    private void checkInstruction(String from, AbstractInsnNode insn, Set<String> out) {
        int opcode = insn.getOpcode();
        if (insn instanceof MethodInsnNode) {
            MethodInsnNode call = (MethodInsnNode) insn;
            checkMember(from, call.owner, key(opcode == Opcodes.INVOKESTATIC, call.name, call.desc), out);
        } else if (insn instanceof FieldInsnNode) {
            FieldInsnNode field = (FieldInsnNode) insn;
            boolean isStatic = opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC;
            checkMember(from, field.owner, key(isStatic, field.name, field.desc), out);
        } else if (insn instanceof TypeInsnNode) {
            checkType(from, ((TypeInsnNode) insn).desc, out);
        } else if (insn instanceof MultiANewArrayInsnNode) {
            checkType(from, ((MultiANewArrayInsnNode) insn).desc, out);
        } else if (insn instanceof LdcInsnNode) {
            Object constant = ((LdcInsnNode) insn).cst;
            if (constant instanceof Type && ((Type) constant).getSort() != Type.METHOD) {
                checkType(from, ((Type) constant).getInternalName(), out);
            }
        } else if (insn instanceof InvokeDynamicInsnNode) {
            // A method reference, String::split say, is an argument of the bootstrap.
            // The bootstrap itself is the translator's to answer.
            for (Object arg : ((InvokeDynamicInsnNode) insn).bsmArgs) {
                if (arg instanceof Handle) {
                    Handle h = (Handle) arg;
                    boolean isStatic = h.getTag() == Opcodes.H_INVOKESTATIC;
                    checkMember(from, h.getOwner(), key(isStatic, h.getName(), h.getDesc()), out);
                }
            }
        }
    }

    /** @param type an internal name, or the descriptor of an array */
    private void checkType(String from, String type, Set<String> out) {
        String name = type;
        if (name.startsWith("[")) {
            name = name.substring(name.lastIndexOf('[') + 1);
            if (!name.startsWith("L")) {
                return;
            }
            name = name.substring(1, name.length() - 1);
        }
        if (isPlatform(name) && !members.containsKey(name)) {
            out.add(from + " uses " + name.replace('/', '.') + ", a class vm/JavaAPI does not have");
        }
    }

    /** A package of the JDK, java.* or another that javac resolves without a library. */
    private static boolean isPlatform(String name) {
        for (String prefix : PLATFORM) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private void checkMember(String from, String owner, String member, Set<String> out) {
        checkType(from, owner, out);
        // An array's own members (clone, length) are the translator's. A class that
        // is neither ours nor the library's was reported above, or is not ours to check.
        if (owner.startsWith("[") || !members.containsKey(owner)) {
            return;
        }
        Set<String> seen = new HashSet<String>();
        if (!has(owner, member, seen) && members.keySet().containsAll(seen)) {
            out.add(from + " uses " + owner.replace('/', '.') + "." + member
                    + ", which vm/JavaAPI does not have");
        }
    }

    /** @param seen receives every type looked at, those that are not known among them */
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

    /** Zero, one or two: the exit status. */
    static int run(String[] args) throws IOException {
        if (args.length < 3 || !"--runtime".equals(args[0])) {
            System.err.println("usage: RuntimeApiVerifier --runtime <classes> <core classes> [<port classes> ...]");
            return 2;
        }
        File runtime = new File(args[1]);
        // Against an empty library everything is missing; an empty tree has nothing
        // missing. Neither is an answer.
        if (!new File(runtime, "java/lang/Object.class").isFile()) {
            System.err.println("runtime-api: no class library under " + runtime);
            return 2;
        }
        File core = new File(args[2]);
        int found = 0;
        for (int iter = 2; iter < args.length; iter++) {
            File root = new File(args[iter]);
            int classes = classFiles(root).size();
            if (classes == 0) {
                System.err.println("runtime-api: no classes under " + root);
                return 2;
            }
            // One port at a time with the core, as an application has them: two ports
            // have different classes of one name.
            List<File> ours = new ArrayList<File>();
            ours.add(core);
            ours.add(root);
            Collection<String> missing = new RuntimeApiVerifier(runtime, ours).check(root);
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
            return 1;
        }
        return 0;
    }

    public static void main(String[] args) throws IOException {
        System.exit(run(args));
    }
}
