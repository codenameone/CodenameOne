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
package com.codename1.impl.interp;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Vector;

/// Reads a `.cn1ip` bundle.
///
/// Deliberately dull: every structure is a length followed by that many fixed
/// records, so the reader is a loop over `readInt` with no lookahead and no
/// allocation beyond the arrays it is filling. It has to run on ParparVM, where
/// `java.io` is a subset -- `DataInputStream` over a byte stream is available
/// and is all this uses.
public final class InterpBundleReader {
    private InterpBundleReader() {
    }

    /// Reads a bundle and links its interpreted classes to each other. Host
    /// symbols stay unresolved until first use.
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the stream is truncated, not a bundle, or a version
    ///   this runtime does not know
    public static InterpBundle read(InputStream rawIn) throws IOException {
        DataInputStream in = new DataInputStream(rawIn);
        InterpBundle b = new InterpBundle();

        int magic = in.readInt();
        if (magic != InterpBundle.MAGIC) {
            throw new IOException("not a Codename One interpreter bundle");
        }
        int version = in.readInt();
        if (version != InterpBundle.VERSION && version != InterpBundle.VERSION_NO_LOCALS) {
            throw new IOException("bundle format version " + version
                    + " but this runtime speaks " + InterpBundle.VERSION
                    + " -- rebuild the bundle against the installed app");
        }
        String main = in.readUTF();
        b.mainClass = main.length() == 0 ? null : main;
        String framework = in.readUTF();
        b.frameworkVersion = framework.length() == 0 ? null : framework;

        int stringCount = count(in);
        b.strings = new String[stringCount];
        for (int i = 0; i < stringCount; i++) {
            b.strings[i] = in.readUTF();
        }

        int externCount = count(in);
        b.externKind = new int[externCount];
        b.externOwner = new int[externCount];
        b.externName = new int[externCount];
        b.externDesc = new int[externCount];
        b.externResolved = new Object[externCount];
        b.externResolveAttempted = new boolean[externCount];
        for (int i = 0; i < externCount; i++) {
            b.externKind[i] = in.readInt();
            b.externOwner[i] = stringIndex(in, b);
            b.externName[i] = stringIndex(in, b);
            b.externDesc[i] = stringIndex(in, b);
        }

        int classCount = count(in);
        b.classes = new InterpClass[classCount];
        // Two passes: create every class first so a forward reference between
        // interpreted classes resolves without ordering constraints.
        String[][] pendingSupers = new String[classCount][];
        for (int i = 0; i < classCount; i++) {
            pendingSupers[i] = readClass(in, b, i, version);
        }
        for (int i = 0; i < classCount; i++) {
            InterpClass c = b.classes[i];
            String superName = pendingSupers[i][0];
            if (superName != null) {
                c.superInterp = b.findClass(superName);
                if (c.superInterp == null) {
                    throw new IOException("bundle names interpreted superclass "
                            + superName + " but does not contain it");
                }
            }
            int ifaceCount = pendingSupers[i].length - 1;
            c.interpInterfaces = new InterpClass[ifaceCount];
            for (int j = 0; j < ifaceCount; j++) {
                c.interpInterfaces[j] = b.findClass(pendingSupers[i][j + 1]);
                if (c.interpInterfaces[j] == null) {
                    throw new IOException("bundle names interpreted interface "
                            + pendingSupers[i][j + 1] + " but does not contain it");
                }
            }
        }
        // A cycle is impossible in a real program and would send every walk up
        // the hierarchy -- the field bases below first -- round it forever.
        // Interfaces are checked too: a corrupt bundle can loop through them.
        java.util.Hashtable acyclic = new java.util.Hashtable();
        for (int i = 0; i < classCount; i++) {
            checkAcyclic(b.classes[i], new Vector(), classCount, acyclic);
        }
        // Field bases depend on the superclass chain, so they can only be
        // computed once every link above exists.
        for (int i = 0; i < classCount; i++) {
            assignFieldBase(b.classes[i]);
        }

        int sourceCount = count(in);
        for (int i = 0; i < sourceCount; i++) {
            String fileName = in.readUTF();
            int len = count(in);
            byte[] utf8 = new byte[len];
            in.readFully(utf8);
            b.sources.put(fileName, new String(utf8, "UTF-8"));
        }

        // The version is 7 or 8 by the check above, so the section is
        // always present -- a bundle from an older desktop was already refused.
        int resourceCount = count(in);
        for (int i = 0; i < resourceCount; i++) {
            String path = in.readUTF();
            int len = count(in);
            byte[] data = new byte[len];
            in.readFully(data);
            b.resources.put(path, data);
        }

        // Classes the desktop marked as coming from a cn1lib -- third-party
        // library code, which may run without its source (see requireSourcesFor).
        int libraryCount = count(in);
        for (int i = 0; i < libraryCount; i++) {
            String name = in.readUTF();
            b.libraryClasses.put(name, name);
        }

        requireSourcesFor(b);
        return b;
    }

    private static void assignFieldBase(InterpClass c) {
        if (c.superInterp == null) {
            c.fieldBase = 0;
            return;
        }
        assignFieldBase(c.superInterp);
        c.fieldBase = c.superInterp.fieldBase + c.superInterp.fieldNames.length;
    }

    /// The runtime will not execute code whose source the user cannot read.
    ///
    /// This is the condition Apple attaches to running downloaded code at all
    /// (App Store Review Guideline 2.5.2: an app that downloads code for
    /// teaching or testing "must make the source code provided by the app
    /// completely viewable and editable by the user"). Enforcing it here rather
    /// than trusting the tool chain means a bundle built by any other route
    /// still cannot bypass it.
    private static void requireSourcesFor(InterpBundle b) throws IOException {
        // The project's own classes must each be viewable. Classes from a
        // cn1lib are third-party library code the user did not write and are
        // allowed to run without source. The entry point is the project's by
        // definition, so a bundle cannot declare its way out by marking it.
        String main = b.getMainClass();
        if (main != null && b.libraryClasses.get(main) != null) {
            throw new IOException("the entry point " + main.replace('/', '.')
                    + " is marked as library code; the device runtime only starts "
                    + "a program whose source it can show");
        }
        StringBuilder missing = new StringBuilder();
        int count = 0;
        for (int i = 0; i < b.classes.length; i++) {
            InterpClass c = b.classes[i];
            if (b.libraryClasses.get(c.name) != null) {
                continue;
            }
            // Keyed by package, not by file name: two classes named Util in
            // different packages both declare "Util.java", and a bare-name map
            // keeps only one of them. Inner, anonymous and lambda classes carry
            // their outer class's SourceFile, so they share its file.
            if (c.sourceFile == null || c.sourceFile.length() == 0
                    || b.sources.get(sourceKey(c)) == null) {
                if (count < MAX_LISTED) {
                    if (count > 0) {
                        missing.append(", ");
                    }
                    missing.append(c.name.replace('/', '.'));
                }
                count++;
            }
        }
        if (count > 0) {
            if (count > MAX_LISTED) {
                missing.append(" and ").append(count - MAX_LISTED).append(" more");
            }
            throw new IOException("the push has no source for " + count
                    + (count == 1 ? " class" : " classes") + " of the project: " + missing
                    + ". The device runtime only executes the project's code when it can show "
                    + "its source; push the source roots, or compile with source information");
        }
    }

    /// How many classes a refusal names before it summarizes the rest.
    private static final int MAX_LISTED = 10;

    /// The largest count or length a bundle may declare: well past any real
    /// program, far short of an allocation that would take the app down.
    private static final int MAX_COUNT = 1 << 24;

    /// A count or length from the bundle, checked before anything is allocated
    /// from it. A push arrives over the network: a truncated, corrupt or hostile
    /// one must end in an IOException the runtime reports, never in a negative
    /// array size or an allocation that kills the app outright.
    private static int count(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > MAX_COUNT) {
            throw new IOException("corrupt bundle: count " + n);
        }
        return n;
    }

    /// A string-pool reference from the bundle, range checked.
    private static String str(DataInputStream in, InterpBundle b) throws IOException {
        return b.strings[stringIndex(in, b)];
    }

    /// Fails on a superclass or interface chain that comes back to a class
    /// already on the path. The depth cap stops a long chain of distinct
    /// classes from being walked more than once per class.
    private static void checkAcyclic(InterpClass c, Vector path, int classCount, java.util.Hashtable done)
            throws IOException {
        if (c == null || done.containsKey(c)) {
            return;
        }
        if (path.contains(c) || path.size() > classCount) {
            throw new IOException("corrupt bundle: class hierarchy cycle at " + c.name);
        }
        path.addElement(c);
        checkAcyclic(c.superInterp, path, classCount, done);
        if (c.interpInterfaces != null) {
            for (int i = 0; i < c.interpInterfaces.length; i++) {
                checkAcyclic(c.interpInterfaces[i], path, classCount, done);
            }
        }
        path.removeElementAt(path.size() - 1);
        done.put(c, c);
    }

    /// A reference to the extern table, range checked.
    private static int externIndex(DataInputStream in, InterpBundle b) throws IOException {
        int i = in.readInt();
        if (i < 0 || i >= b.externKind.length) {
            throw new IOException("corrupt bundle: extern " + i + " of " + b.externKind.length);
        }
        return i;
    }

    private static int stringIndex(DataInputStream in, InterpBundle b) throws IOException {
        int i = in.readInt();
        if (i < 0 || i >= b.strings.length) {
            throw new IOException("corrupt bundle: string " + i + " of " + b.strings.length);
        }
        return i;
    }

    /// The bundle key for a class's source: its package, then the file name the
    /// SourceFile attribute records. Mirrors InterpBundleWriter.sourceKey.
    static String sourceKey(InterpClass c) {
        int slash = c.name.lastIndexOf('/');
        if (slash < 0) {
            return c.sourceFile;
        }
        return c.name.substring(0, slash + 1) + c.sourceFile;
    }

    private static String[] readClass(DataInputStream in, InterpBundle b, int index,
            int version)
            throws IOException {
        String name = str(in, b);
        InterpClass c = new InterpClass(name);
        c.accessFlags = in.readInt();
        String src = in.readUTF();
        c.sourceFile = src.length() == 0 ? null : src;
        // What javac's InnerClasses attribute called this class. The flag says
        // whether there was an entry at all: without one the class is top-level
        // and its simple name is the last segment of its binary name, `$` and
        // all; with one but no name it is anonymous, and its simple name is
        // genuinely empty.
        boolean recorded = in.readBoolean();
        String simple = in.readUTF();
        c.simpleName = recorded ? simple : null;

        boolean superInterpreted = in.readBoolean();
        String superInterpName = null;
        if (superInterpreted) {
            superInterpName = str(in, b);
        } else {
            c.superExtern = externIndex(in, b);
        }

        int interpIfaceCount = count(in);
        String[] interpIfaceNames = new String[interpIfaceCount];
        for (int i = 0; i < interpIfaceCount; i++) {
            interpIfaceNames[i] = str(in, b);
        }
        int hostIfaceCount = count(in);
        c.hostInterfaces = new int[hostIfaceCount];
        for (int i = 0; i < hostIfaceCount; i++) {
            c.hostInterfaces[i] = externIndex(in, b);
        }

        int instanceFieldCount = count(in);
        c.fieldNames = new String[instanceFieldCount];
        c.fieldDescs = new String[instanceFieldCount];
        c.fieldAccess = new int[instanceFieldCount];
        for (int i = 0; i < instanceFieldCount; i++) {
            c.fieldNames[i] = str(in, b);
            c.fieldDescs[i] = str(in, b);
            // Access flags: only `ACC_VOLATILE` matters at run time -- the
            // interpreter wraps a volatile get/put in a `synchronized (io)`
            // so happens-before ordering matches Java's contract.
            c.fieldAccess[i] = in.readInt();
        }
        int staticFieldCount = count(in);
        for (int i = 0; i < staticFieldCount; i++) {
            String fname = str(in, b);
            String fdesc = str(in, b);
            // Static access flags are read past for format compatibility --
            // the writer serialises them alongside the field row -- but not
            // consulted: static storage goes through `Hashtable.get`/`put`,
            // whose synchronised bodies establish happens-before, so volatile
            // needs no extra wrapping the way instance fields do.
            in.readInt();
            Object initial = readConstantValue(in, b, fdesc);
            c.setStaticValue(fname, initial);
        }

        int methodCount = count(in);
        c.methods = new InterpMethod[methodCount];
        for (int i = 0; i < methodCount; i++) {
            c.methods[i] = readMethod(in, b, c, version);
        }

        b.classes[index] = c;
        b.classesByName.put(name, c);

        String[] result = new String[interpIfaceCount + 1];
        result[0] = superInterpName;
        for (int i = 0; i < interpIfaceCount; i++) {
            result[i + 1] = interpIfaceNames[i];
        }
        return result;
    }

    /// Pairs with {@code InterpBundleWriter.writeConstantValue}. A boolean,
    /// byte, char or short ConstantValue is stored as an int per JVMS 4.7.2;
    /// the descriptor tells us which one, so coerce the raw int to the
    /// right box on the way in. Absence (tag 0) falls back to the
    /// descriptor's default so a field with no ConstantValue reads as its
    /// zero.
    private static Object readConstantValue(DataInputStream in, InterpBundle b, String desc)
            throws IOException {
        byte tag = in.readByte();
        switch (tag) {
            case 1:
                int i = in.readInt();
                if (desc.length() == 1) {
                    switch (desc.charAt(0)) {
                        case 'Z': return i != 0 ? Boolean.TRUE : Boolean.FALSE;
                        case 'B': return Byte.valueOf((byte) i);
                        case 'C': return Character.valueOf((char) i);
                        case 'S': return Short.valueOf((short) i);
                        default:  break;
                    }
                }
                return Integer.valueOf(i);
            case 2: return Long.valueOf(in.readLong());
            case 3: return Float.valueOf(in.readFloat());
            case 4: return Double.valueOf(in.readDouble());
            case 5: return str(in, b);
            default: return InterpValues.defaultValue(desc);
        }
    }

    private static InterpMethod readMethod(DataInputStream in, InterpBundle b, InterpClass owner,
            int version)
            throws IOException {
        InterpMethod m = new InterpMethod(owner);
        m.name = str(in, b);
        m.desc = str(in, b);
        m.accessFlags = in.readInt();
        m.maxStack = count(in);
        m.maxLocals = count(in);

        int offsetCount = count(in);
        m.instructionOffsets = new int[offsetCount];
        for (int i = 0; i < offsetCount; i++) {
            m.instructionOffsets[i] = in.readInt();
        }
        int codeLen = count(in);
        m.code = new int[codeLen];
        for (int i = 0; i < codeLen; i++) {
            m.code[i] = in.readInt();
        }
        int excCount = count(in);
        m.exceptionTable = new int[excCount * 4];
        for (int i = 0; i < m.exceptionTable.length; i++) {
            m.exceptionTable[i] = in.readInt();
        }
        int lineCount = count(in);
        m.lineTable = new int[lineCount * 2];
        for (int i = 0; i < m.lineTable.length; i++) {
            m.lineTable[i] = in.readInt();
        }
        // Version 7 has no local variable table; the writer emits 8 only
        // when local names were asked for.
        int localCount = version == InterpBundle.VERSION_NO_LOCALS ? 0 : in.readInt();
        if (localCount > 0) {
            m.localRanges = new int[localCount * 3];
            m.localNames = new String[localCount];
            m.localDescs = new String[localCount];
            for (int i = 0; i < localCount; i++) {
                m.localRanges[i * 3] = in.readInt();
                m.localRanges[i * 3 + 1] = in.readInt();
                m.localRanges[i * 3 + 2] = in.readInt();
                m.localNames[i] = b.strings[in.readInt()];
                m.localDescs[i] = b.strings[in.readInt()];
            }
        }

        m.argKinds = InterpValues.argumentKinds(m.desc);
        m.returnKind = InterpValues.returnKind(m.desc);
        return m;
    }


    /// Reads every {@code .cn1ip} entry name in a bundle, for diagnostics.
    static Vector classNames(InterpBundle b) {
        Vector v = new Vector();
        for (int i = 0; i < b.classes.length; i++) {
            v.addElement(b.classes[i].name);
        }
        return v;
    }
}
