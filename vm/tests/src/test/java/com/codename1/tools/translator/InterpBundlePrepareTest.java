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

import com.codename1.tools.translator.classfile.analysis.Analyzer;
import com.codename1.tools.translator.classfile.analysis.BasicInterpreter;
import com.codename1.tools.translator.classfile.tree.AbstractInsnNode;
import com.codename1.tools.translator.classfile.tree.ClassNode;
import com.codename1.tools.translator.classfile.tree.MethodInsnNode;
import com.codename1.tools.translator.classfile.tree.MethodNode;
import com.codename1.tools.translator.classfile.tree.TypeInsnNode;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What InterpBundleWriter rewrites in a pushed program before encoding it.
/// Both rewrites exist because a pushed program's main class is the runtime's:
/// no application stub creates the annotation processor's indexes, and no port
/// ever asks the program for a purchase or push callback.
class InterpBundlePrepareTest {

    private static final String LIFECYCLE = "com/codename1/system/Lifecycle";
    private static final String PURCHASE = "com/codename1/payment/PurchaseCallback";

    /// A class; when clinitMarker is non-null it gets a static initializer
    /// that stores it into a static field, so the original code is recognizable.
    private static byte[] cls(String name, String sup, String[] interfaces, String clinitMarker) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, sup, interfaces);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, sup, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        if (clinitMarker != null) {
            cw.visitField(Opcodes.ACC_STATIC, "marker", "Ljava/lang/String;", null, null).visitEnd();
            MethodVisitor ci = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            ci.visitCode();
            ci.visitLdcInsn(clinitMarker);
            ci.visitFieldInsn(Opcodes.PUTSTATIC, name, "marker", "Ljava/lang/String;");
            ci.visitInsn(Opcodes.RETURN);
            ci.visitMaxs(0, 0);
            ci.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode clinit(ClassNode cn) {
        for (MethodNode m : cn.methods) {
            if ("<clinit>".equals(m.name)) {
                return m;
            }
        }
        return null;
    }

    /// The classes whose constructors the static initializer calls, in order.
    private static List<String> constructed(MethodNode m) {
        List<String> out = new ArrayList<String>();
        for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n instanceof MethodInsnNode && "<init>".equals(((MethodInsnNode) n).name)) {
                out.add(((MethodInsnNode) n).owner);
            }
        }
        return out;
    }

    /// Stack heights and maxStack must hold, or the interpreter misreads the frame.
    private static void verify(ClassNode cn, MethodNode m) throws Exception {
        new Analyzer<>(new BasicInterpreter()).analyze(cn.name, m);
    }

    @Test
    void bootstrapsRunFirstInStubOrderBeforeTheProgramsOwnInitializer() throws Exception {
        InterpBundleWriter w = new InterpBundleWriter();
        // Added out of order on purpose: the stub's order is what counts.
        w.addClass(cls("com/codename1/router/generated/Routes", "java/lang/Object", null, null));
        w.addClass(cls("cn1app/RestClientBootstrap", "java/lang/Object", null, null));
        w.addClass(cls("cn1app/MapperBootstrap", "java/lang/Object", null, null));
        w.addClass(cls("com/example/App", LIFECYCLE, null, "original"));
        w.setMainClass("com/example/App");
        w.prepare();

        ClassNode app = w.classNamed("com/example/App");
        MethodNode ci = clinit(app);
        assertEquals(Arrays.asList("cn1app/MapperBootstrap", "cn1app/RestClientBootstrap",
                "com/codename1/router/generated/Routes"), constructed(ci));
        AbstractInsnNode first = ci.instructions.getFirst();
        assertTrue(first instanceof TypeInsnNode && first.getOpcode() == Opcodes.NEW,
                "the first thing the class does is create an index");
        boolean ldcAfterLastPop = false;
        for (AbstractInsnNode n = ci.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n.getOpcode() == Opcodes.LDC) {
                ldcAfterLastPop = true;
            }
        }
        assertTrue(ldcAfterLastPop, "the program's own initializer still runs");
        verify(app, ci);
    }

    @Test
    void anEntryClassWithoutAStaticInitializerGetsOne() throws Exception {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("cn1app/DaoBootstrap", "java/lang/Object", null, null));
        w.addClass(cls("com/example/App", LIFECYCLE, null, null));
        w.setMainClass("com/example/App");
        w.prepare();
        ClassNode app = w.classNamed("com/example/App");
        MethodNode ci = clinit(app);
        assertNotNull(ci);
        assertEquals(Arrays.asList("cn1app/DaoBootstrap"), constructed(ci));
        assertEquals(Opcodes.RETURN, ci.instructions.getLast().getOpcode());
        verify(app, ci);
    }

    @Test
    void noGeneratedIndexesLeaveTheEntryClassUntouched() {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("com/example/App", LIFECYCLE, null, null));
        w.setMainClass("com/example/App");
        w.prepare();
        assertNull(clinit(w.classNamed("com/example/App")));
    }

    @Test
    void onlyTheEntryClassIsRewritten() {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("cn1app/MapperBootstrap", "java/lang/Object", null, null));
        w.addClass(cls("com/example/App", LIFECYCLE, null, null));
        w.addClass(cls("com/example/Other", "java/lang/Object", null, "other"));
        w.setMainClass("com/example/App");
        w.prepare();
        assertTrue(constructed(clinit(w.classNamed("com/example/Other"))).isEmpty());
    }

    @Test
    void writingTwiceCreatesEachIndexOnce() throws Exception {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("cn1app/MapperBootstrap", "java/lang/Object", null, null));
        w.addClass(cls("com/example/App", LIFECYCLE, null, null));
        w.setMainClass("com/example/App");
        w.addSource("com/example/App.java", "package com.example; public class App {}");
        w.write(new ByteArrayOutputStream());
        w.write(new ByteArrayOutputStream());
        assertEquals(Arrays.asList("cn1app/MapperBootstrap"),
                constructed(clinit(w.classNamed("com/example/App"))));
    }

    @Test
    void callbacksAreDroppedFromALifecycleSubclassOnly() {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("com/example/App", LIFECYCLE, new String[] {PURCHASE, "java/lang/Runnable"}, null));
        w.addClass(cls("com/example/Store", "java/lang/Object", new String[] {PURCHASE}, null));
        w.prepare();
        List<String> app = w.classNamed("com/example/App").interfaces;
        assertFalse(app.contains(PURCHASE), "the app's main-class callback is dropped");
        assertTrue(app.contains("java/lang/Runnable"), "other interfaces stay");
        assertTrue(w.classNamed("com/example/Store").interfaces.contains(PURCHASE),
                "a separate PurchaseCallback object is real and is kept");
    }

    /// The superclass walk had a 64-step bound, the same bound that broke
    /// DevicePush.findEntryPoint: a deeper app kept its callback and was refused.
    @Test
    void callbacksAreDroppedThroughADeepHierarchy() {
        InterpBundleWriter w = new InterpBundleWriter();
        String parent = LIFECYCLE;
        for (int i = 0; i < 80; i++) {
            String name = "com/example/Base" + i;
            w.addClass(cls(name, parent, null, null));
            parent = name;
        }
        w.addClass(cls("com/example/App", parent, new String[] {PURCHASE}, null));
        w.prepare();
        assertFalse(w.classNamed("com/example/App").interfaces.contains(PURCHASE));
    }

    @Test
    void aSuperclassCycleDoesNotHang() {
        InterpBundleWriter w = new InterpBundleWriter();
        w.addClass(cls("com/example/A", "com/example/B", new String[] {PURCHASE}, null));
        w.addClass(cls("com/example/B", "com/example/A", null, null));
        w.prepare();
        assertTrue(w.classNamed("com/example/A").interfaces.contains(PURCHASE));
    }
}
