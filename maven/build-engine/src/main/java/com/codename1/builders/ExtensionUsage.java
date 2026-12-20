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
package com.codename1.builders;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an application's classes ask of a browser extension: which class, if any, is its
 * {@code com.codename1.extension.ExtensionApplication}, which of the extension's pages that
 * class creates, and which browser APIs the application calls. The manifest is written from
 * this, so an extension asks for exactly the permissions it uses.
 *
 * <p>Reads class files directly (constant pool, super class, method names); the build never
 * loads application classes.</p>
 */
final class ExtensionUsage {
    static final String APPLICATION = "com/codename1/extension/ExtensionApplication";
    static final String EXTENSION = "com/codename1/extension/Extension";
    static final String BROWSER_EXTENSION = "com/codename1/extension/BrowserExtension";
    static final String PAGE = "com/codename1/extension/Page";
    static final String GUIDE = "com/codename1/extension/Guide";

    /** Page factories, by the method that creates the page. */
    static final String[][] PAGES = {
        {"createPopup", "popup"},
        {"createOptions", "options"},
        {"createSidePanel", "sidepanel"},
    };

    /**
     * Methods of {@code Extension}, as {@code name + descriptor}, and the permission each needs.
     * Matched against the method references in the constant pool, owner included, so a call to
     * {@code Object.notify()} never asks for notifications.
     */
    static final String[][] PERMISSIONS = {
        {"setAlarm(Ljava/lang/String;DD)V", "alarms"},
        {"cancelAlarm(Ljava/lang/String;)V", "alarms"},
        {"notify(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "notifications"},
        {"addContextMenu(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "contextMenus"},
        {"removeContextMenu(Ljava/lang/String;)V", "contextMenus"},
        // The active tab's address and title, once the user has invoked the extension.
        {"getActiveTab()Lcom/codename1/extension/BrowserTab;", "activeTab"},
        // Every tab's address and title: browsers warn that this reads the browsing history.
        {"getTabs()Ljava/util/List;", "tabs"},
    };

    /** The binary name of the application class, or null for a companion-only extension. */
    String applicationClass;
    /** How generated source names {@link #applicationClass}: {@code Main.Addon} for a member class. */
    String applicationSourceName;

    /** Every concrete ExtensionApplication found (dotted names); several only when not validated. */

    final List<String> applicationClasses = new ArrayList<String>();
    /** The pages the application class creates: {@code popup}, {@code options}, {@code sidepanel}. */
    final Set<String> pages = new LinkedHashSet<String>();
    /** Permissions beyond {@code storage}. */
    final Set<String> permissions = new LinkedHashSet<String>();
    /** Whether the application drives web pages ({@code Page}). */
    boolean usesPage;
    /** Whether the web application talks to an extension ({@code BrowserExtension}). */
    boolean usesBrowserExtension;
    /** Whether the application runs guides. */
    boolean usesGuides;
    /** The translation's leading chunks ({@code translated_app_NN.js}), in load order. */
    final List<String> translatedChunks = new ArrayList<String>();

    /** One parsed class. */
    static final class ClassInfo {
        // Set by read() from the class file before the class is used; never null.
        String name = "";
        String superName;
        boolean isAbstract;
        final Set<String> methods = new HashSet<String>();
        final Set<String> utf8 = new HashSet<String>();
        /** The methods this class calls, {@code owner.name descriptor}. */
        final Set<String> calls = new HashSet<String>();
        /** The classes this class names in its constant pool (internal names). */
        final Set<String> classRefs = new HashSet<String>();
        /** Whether the class lies in the framework's own package tree, {@code com/codename1/}. */
        boolean framework;
        /** The enclosing class when this one is a member class (InnerClasses), else null. */
        String outer;
    }

    /**
     * Scans the classes under {@code classesDir}. The framework's classes are read only to
     * resolve superclasses: what the framework itself calls never counts. An application class
     * is anything outside {@code com/codename1/}, and the extension application's own package
     * tree when the developer put it inside that namespace. {@code META-INF/} (a multi-release
     * jar's versioned copies) and the JDK are not read at all.
     *
     * @throws IOException when a class cannot be read, or two classes are extension applications
     */
    static ExtensionUsage scan(File classesDir) throws IOException {
        return scan(classesDir, null, true);
    }

    /**
     * Like {@link #scan(File)}, with the project's main class ({@code com.example.Main}, or null).
     * The main class's package tree is the application's own too, so a web application under
     * {@code com.codename1} that calls BrowserExtension is still seen calling it. With
     * {@code validate} false, finding two extension applications is not an error: a build that
     * turned the extension off only asks which classes they are.
     */
    static ExtensionUsage scan(File classesDir, String mainClass, boolean validate) throws IOException {
        ExtensionUsage u = new ExtensionUsage();
        if (classesDir == null || !classesDir.isDirectory()) {
            return u;
        }
        List<ClassInfo> classes = new ArrayList<ClassInfo>();
        Map<String, ClassInfo> all = new HashMap<String, ClassInfo>();
        collect(classesDir, "", classes, all);
        List<String> found = new ArrayList<String>();
        for (ClassInfo c : classes) {
            if (!c.isAbstract && !APPLICATION.equals(c.name) && extendsApplication(c, all)) {
                found.add(c.name);
            }
        }
        Collections.sort(found);
        for (String name : found) {
            u.applicationClasses.add(name.replace('/', '.'));
        }
        if (validate && found.size() > 1) {
            throw new IOException("An application has one browser extension, but " + found.size()
                    + " classes extend ExtensionApplication: " + found);
        }
        // An application placed under com.codename1 still owns its own package tree, and so
        // does the project's main class.
        List<String> appTrees = new ArrayList<String>();
        for (String name : found) {
            appTrees.add(ownTree(name));
        }
        if (mainClass != null && !mainClass.isEmpty()) {
            appTrees.add(ownTree(mainClass.replace('.', '/')));
        }
        for (ClassInfo c : classes) {
            if (c.framework && !inAny(c.name, appTrees)) {
                continue;
            }
            if (c.classRefs.contains(PAGE)) {
                u.usesPage = true;
            }
            if (c.classRefs.contains(BROWSER_EXTENSION)) {
                u.usesBrowserExtension = true;
            }
            if (c.classRefs.contains(GUIDE)) {
                u.usesGuides = true;
            }
            for (String[] p : PERMISSIONS) {
                if (c.calls.contains(EXTENSION + "." + p[0])) {
                    u.permissions.add(p[1]);
                }
            }
        }
        if (!found.isEmpty()) {
            String name = found.get(0);
            u.applicationClass = name.replace('/', '.');
            u.applicationSourceName = sourceName(name, all);
            for (ClassInfo c = all.get(name); c != null && !APPLICATION.equals(c.name); c = all.get(c.superName)) {
                for (String[] p : PAGES) {
                    if (c.methods.contains(p[0] + "()Lcom/codename1/ui/Form;")) {
                        u.pages.add(p[1]);
                    }
                }
            }
        }
        if (u.usesPage) {
            u.permissions.add("scripting");
            u.permissions.add("activeTab");
        }
        if (u.pages.contains("sidepanel")) {
            u.permissions.add("sidePanel");
        }
        return u;
    }

    /** A class's package tree, or the class itself when it sits directly in com/codename1/. */
    private static String ownTree(String internalName) {
        int slash = internalName.lastIndexOf('/');
        String pkg = slash < 0 ? "" : internalName.substring(0, slash + 1);
        return "com/codename1/".equals(pkg) || pkg.isEmpty() ? internalName : pkg;
    }

    private static boolean inAny(String name, List<String> trees) {
        for (String t : trees) {
            // A package tree ends in '/'; a lone class owns its nested classes too.
            if (t.endsWith("/") ? name.startsWith(t) : name.equals(t) || name.startsWith(t + "$")) {
                return true;
            }
        }
        return false;
    }

    private static boolean extendsApplication(ClassInfo c, Map<String, ClassInfo> all) {
        int depth = 0;
        for (ClassInfo k = c; k != null && depth < 64; k = all.get(k.superName), depth++) {
            if (APPLICATION.equals(k.superName)) {
                return true;
            }
        }
        return false;
    }

    private static void collect(File dir, String path, List<ClassInfo> classes, Map<String, ClassInfo> all)
            throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            throw new IOException("Cannot list " + dir);
        }
        for (File child : children) {
            String p = path + child.getName();
            if (child.isDirectory()) {
                // The JDK never holds the application's classes, and a multi-release jar's
                // META-INF/versions copies would count each class twice.
                String d = p + "/";
                if (!"java/".equals(d) && !"javax/".equals(d) && !"kotlin/".equals(d) && !"META-INF/".equals(d)) {
                    collect(child, d, classes, all);
                }
            } else if (child.getName().endsWith(".class")) {
                ClassInfo c = read(child);
                if (c != null) {
                    c.framework = p.startsWith("com/codename1/");
                    all.put(c.name, c);
                    classes.add(c);
                }
            }
        }
    }

    static ClassInfo read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            return read(in);
        } finally {
            in.close();
        }
    }

    static ClassInfo read(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        if (in.readInt() != 0xCAFEBABE) {
            return null;
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int count = in.readUnsignedShort();
        String[] utf8 = new String[count];
        int[] classIndex = new int[count];
        // Methodref/InterfaceMethodref: class and name-and-type; NameAndType: name and descriptor.
        int[] refA = new int[count];
        int[] refB = new int[count];
        boolean[] isMethodRef = new boolean[count];
        for (int i = 1; i < count; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1:
                    utf8[i] = in.readUTF();
                    break;
                case 7:
                    classIndex[i] = in.readUnsignedShort();
                    break;
                case 8:
                case 16:
                case 19:
                case 20:
                    in.readUnsignedShort();
                    break;
                case 10:
                case 11:
                    isMethodRef[i] = true;
                    refA[i] = in.readUnsignedShort();
                    refB[i] = in.readUnsignedShort();
                    break;
                case 12:
                    refA[i] = in.readUnsignedShort();
                    refB[i] = in.readUnsignedShort();
                    break;
                case 3:
                case 4:
                case 9:
                case 17:
                case 18:
                    in.readInt();
                    break;
                case 15:
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                    break;
                case 5:
                case 6:
                    in.readLong();
                    i++;
                    break;
                default:
                    throw new IOException("Unknown constant pool tag " + tag);
            }
        }
        ClassInfo c = new ClassInfo();
        int access = in.readUnsignedShort();
        c.isAbstract = (access & 0x0400) != 0 || (access & 0x0200) != 0;
        c.name = utf8[classIndex[in.readUnsignedShort()]];
        int superIdx = in.readUnsignedShort();
        c.superName = superIdx == 0 ? null : utf8[classIndex[superIdx]];
        for (String s : utf8) {
            if (s != null) {
                c.utf8.add(s);
            }
        }
        for (int i = 1; i < count; i++) {
            if (classIndex[i] != 0 && utf8[classIndex[i]] != null) {
                c.classRefs.add(utf8[classIndex[i]]);
            }
            if (isMethodRef[i]) {
                String owner = utf8[classIndex[refA[i]]];
                int nat = refB[i];
                c.calls.add(owner + "." + utf8[refA[nat]] + utf8[refB[nat]]);
            }
        }
        int interfaces = in.readUnsignedShort();
        for (int i = 0; i < interfaces; i++) {
            in.readUnsignedShort();
        }
        skipMembers(in, null);
        skipMembers(in, c.methods, utf8);
        // InnerClasses tells a member class (Main$Addon, source Main.Addon) from a top-level
        // class whose name merely contains a dollar.
        int classAttrs = in.readUnsignedShort();
        for (int a = 0; a < classAttrs; a++) {
            String attr = utf8[in.readUnsignedShort()];
            long len = in.readInt() & 0xffffffffL;
            if ("InnerClasses".equals(attr)) {
                int n = in.readUnsignedShort();
                for (int k = 0; k < n; k++) {
                    int inner = in.readUnsignedShort();
                    int outerIdx = in.readUnsignedShort();
                    in.readUnsignedShort();
                    in.readUnsignedShort();
                    if (inner != 0 && outerIdx != 0 && c.name.equals(utf8[classIndex[inner]])) {
                        c.outer = utf8[classIndex[outerIdx]];
                    }
                }
            } else {
                // Skipped, never allocated: a truncated class may declare a length of 4 GB.
                skipBytes(in, len);
            }
        }
        return c;
    }

    /** The name source code uses for {@code internal}: member classes joined with dots. */
    static String sourceName(String internal, Map<String, ClassInfo> all) {
        String simple = "";
        String current = internal;
        Set<String> seen = new HashSet<String>();
        while (seen.add(current)) {
            ClassInfo c = all.get(current);
            String outer = c == null ? null : c.outer;
            if (outer == null || !current.startsWith(outer + "$")) {
                return (current + simple).replace('/', '.');
            }
            simple = "." + current.substring(outer.length() + 1) + simple;
            current = outer;
        }
        return internal.replace('/', '.');
    }

    private static void skipMembers(DataInputStream in, Set<String> names) throws IOException {
        skipMembers(in, names, null);
    }

    private static void skipMembers(DataInputStream in, Set<String> names, String[] utf8) throws IOException {
        int n = in.readUnsignedShort();
        for (int i = 0; i < n; i++) {
            in.readUnsignedShort();
            int name = in.readUnsignedShort();
            int desc = in.readUnsignedShort();
            if (names != null) {
                names.add(utf8[name] + utf8[desc]);
            }
            int attrs = in.readUnsignedShort();
            for (int a = 0; a < attrs; a++) {
                in.readUnsignedShort();
                skipBytes(in, in.readInt() & 0xffffffffL);
            }
        }
    }

    // Read through a small buffer, not skip(): FileInputStream.skip may report bytes past the end
    // of the file, and readFully is what notices a truncated class. The buffer is fixed, so a
    // declared length of 4 GB allocates nothing either.
    private static void skipBytes(DataInputStream in, long len) throws IOException {
        byte[] buf = new byte[4096];
        long left = len;
        while (left > 0) {
            int n = (int) Math.min(buf.length, left);
            in.readFully(buf, 0, n);
            left -= n;
        }
    }
}
