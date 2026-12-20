/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.maven.processors;

import com.codename1.build.SystemStreamLog;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessorContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/// [KotlinClasses] over class files shaped the way kotlinc writes them for
///
/// ```kotlin
/// class Order(val item: String, val quantity: Int = 1, val note: String? = null) {
///     fun search(q: String?, limit: Int = 10): String
///     suspend fun one(id: Int): Order
/// }
/// ```
///
/// Built with ASM so the test needs no Kotlin compiler; the sample in
/// scripts/backend-kotlin-sample runs the same reading over real kotlinc output.
public class KotlinClassesTest {
    private static final String OWNER = "demo/Order";
    private static final String CTOR = "(Ljava/lang/String;ILjava/lang/String;)V";
    private static final String DEFAULTS_CTOR = "(Ljava/lang/String;ILjava/lang/String;IL"
            + KotlinClasses.MARKER + ";)V";
    private static final String SEARCH = "(Ljava/lang/String;I)Ljava/lang/String;";
    private static final String SEARCH_DEFAULT = "(L" + OWNER + ";Ljava/lang/String;IILjava/lang/Object;)"
            + "Ljava/lang/String;";
    private static final String ONE = "(IL" + KotlinClasses.CONTINUATION + ";)Ljava/lang/Object;";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void readsMetadataNullabilityNamesAndDefaults() throws Exception {
        File dir = tmp.newFolder("classes");
        AnnotatedClass cls = scan(dir);
        assertTrue(KotlinClasses.isKotlin(cls));
        MethodInfo ctor = method(cls, "<init>", CTOR);
        assertFalse("@NotNull String", KotlinClasses.nullable(ctor, 0));
        assertFalse("a primitive is never nullable", KotlinClasses.nullable(ctor, 1));
        assertTrue("@Nullable String", KotlinClasses.nullable(ctor, 2));
        assertEquals(Arrays.asList("item", "quantity", "note"), KotlinClasses.parameterNames(cls, ctor));

        MethodInfo defaults = KotlinClasses.defaultsConstructor(cls, ctor);
        assertNotNull(defaults);
        assertEquals(new HashSet<Integer>(Arrays.asList(1, 2)), KotlinClasses.defaultPositions(cls, defaults, 3));

        MethodInfo search = method(cls, "search", SEARCH);
        MethodInfo twin = KotlinClasses.defaultsMethod(cls, search);
        assertNotNull(twin);
        assertEquals(Collections.singleton(1), KotlinClasses.defaultPositions(cls, twin, 2));
        assertNull("a member with no twin has no defaults",
                KotlinClasses.defaultsConstructor(cls, method(cls, "<init>", DEFAULTS_CTOR)));

        assertTrue(KotlinClasses.isSuspend(method(cls, "one", ONE)));
        assertFalse(KotlinClasses.isSuspend(search));
    }

    @Test
    public void readsTheResultOfASuspendFunction() {
        assertEquals("Ldemo/Order;", KotlinClasses.continuationResult(
                "Lkotlin/coroutines/Continuation<-Ldemo/Order;>;"));
        assertEquals("Ljava/util/List<Ldemo/Order;>;", KotlinClasses.continuationResult(
                "Lkotlin/coroutines/Continuation<-Ljava/util/List<Ldemo/Order;>;>;"));
        assertNull(KotlinClasses.continuationResult("Lkotlin/coroutines/Continuation<*>;"));
        assertNull(KotlinClasses.continuationResult("Lkotlin/coroutines/Continuation<-TT;>;"));
        assertNull(KotlinClasses.continuationResult(null));
    }

    @Test
    public void bridgesCallTheSyntheticTwins() throws Exception {
        File dir = tmp.newFolder("classes");
        AnnotatedClass cls = scan(dir);
        MethodInfo defaults = KotlinClasses.defaultsConstructor(cls, method(cls, "<init>", CTOR));
        write(dir, "demo/OrderCn1KotlinNew", KotlinClasses.constructorBridge("demo/OrderCn1KotlinNew",
                OWNER, defaults));
        MethodInfo twin = KotlinClasses.defaultsMethod(cls, method(cls, "search", SEARCH));
        write(dir, "demo/OrderCn1KotlinCalls", KotlinClasses.methodBridge("demo/OrderCn1KotlinCalls",
                OWNER, Collections.singletonList(twin)));
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toURI().toURL()}, null)) {
            Class<?> order = loader.loadClass("demo.Order");
            // Bits 1 and 2: the quantity and the note take their defaults.
            Object made = loader.loadClass("demo.OrderCn1KotlinNew")
                    .getMethod("create", String.class, int.class, String.class, int.class)
                    .invoke(null, "pen", 0, "ignored", 6);
            assertEquals("pen", order.getField("item").get(made));
            assertEquals(1, order.getField("quantity").get(made));
            assertNull(order.getField("note").get(made));
            Object given = loader.loadClass("demo.OrderCn1KotlinNew")
                    .getMethod("create", String.class, int.class, String.class, int.class)
                    .invoke(null, "pen", 3, "gift", 0);
            assertEquals(3, order.getField("quantity").get(given));
            assertEquals("gift", order.getField("note").get(given));

            java.lang.reflect.Method call = loader.loadClass("demo.OrderCn1KotlinCalls")
                    .getMethod("search", order, String.class, int.class, int.class);
            assertEquals("x/10", call.invoke(null, made, "x", 99, 2));
            assertEquals("x/99", call.invoke(null, made, "x", 99, 0));
        }
    }

    @Test
    public void addsANoArgumentConstructor() throws Exception {
        File dir = tmp.newFolder("classes");
        AnnotatedClass cls = scan(dir);
        ProcessorContext ctx = new ProcessorContext(dir, tmp.newFolder("stubs"),
                Collections.singletonMap(OWNER, cls), new SystemStreamLog());
        assertTrue(KotlinClasses.addNoArgConstructor(ctx, cls, true));
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toURI().toURL()}, null)) {
            Object row = loader.loadClass("demo.Order").getConstructor().newInstance();
            assertNull(row.getClass().getField("item").get(row));
        }
    }

    @Test
    public void aRecompiledClassIsReadAgain() throws Exception {
        File dir = tmp.newFolder("classes");
        AnnotatedClass cls = scan(dir);
        MethodInfo ctor = method(cls, "<init>", CTOR);
        assertEquals(2, KotlinClasses.defaultPositions(cls, KotlinClasses.defaultsConstructor(cls, ctor), 3)
                .size());
        // The same path, rewritten with only the quantity defaulted, as a Gradle
        // daemon sees a class recompiled between two builds.
        File file = new File(dir, OWNER + ".class");
        long before = file.lastModified();
        write(dir, OWNER, order(new int[] {2}));
        if (!file.setLastModified(before + 2000)) {
            throw new AssertionError("could not touch " + file);
        }
        AnnotatedClass again = scan(dir);
        MethodInfo ctor2 = method(again, "<init>", CTOR);
        assertEquals(Collections.singleton(1), KotlinClasses.defaultPositions(again,
                KotlinClasses.defaultsConstructor(again, ctor2), 3));
    }

    // ------------------------------------------------------------- fixtures

    private AnnotatedClass scan(File dir) throws Exception {
        File file = new File(dir, OWNER + ".class");
        if (!file.isFile()) {
            write(dir, OWNER, order(new int[] {2, 4}));
            // The standard library's marker, which the defaults constructor names.
            ClassWriter marker = new ClassWriter(0);
            marker.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                    KotlinClasses.MARKER, null, "java/lang/Object", null);
            marker.visitEnd();
            write(dir, KotlinClasses.MARKER, marker.toByteArray());
        }
        Map<String, AnnotatedClass> index = ClassScanner.scan(dir);
        AnnotatedClass cls = index.get(OWNER);
        assertNotNull(cls);
        return cls;
    }

    private static MethodInfo method(AnnotatedClass cls, String name, String desc) {
        for (MethodInfo m : cls.getMethods()) {
            if (m.getName().equals(name) && m.getDescriptor().equals(desc)) {
                return m;
            }
        }
        throw new AssertionError("no " + name + desc);
    }

    private static void write(File dir, String internal, byte[] bytes) throws Exception {
        File out = new File(dir, internal + ".class");
        Files.createDirectories(out.getParentFile().toPath());
        Files.write(out.toPath(), bytes);
    }

    /// The class, with the defaults constructor testing `bits` (2: quantity, 4: note).
    private static byte[] order(int[] bits) {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        w.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, OWNER, null,
                "java/lang/Object", null);
        w.visitAnnotation(KotlinClasses.METADATA, true).visitEnd();
        w.visitField(Opcodes.ACC_PUBLIC, "item", "Ljava/lang/String;", null, null).visitEnd();
        w.visitField(Opcodes.ACC_PUBLIC, "quantity", "I", null, null).visitEnd();
        w.visitField(Opcodes.ACC_PUBLIC, "note", "Ljava/lang/String;", null, null).visitEnd();

        MethodVisitor m = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", CTOR, null, null);
        m.visitParameterAnnotation(0, KotlinClasses.NOT_NULL, false).visitEnd();
        m.visitParameterAnnotation(2, KotlinClasses.NULLABLE, false).visitEnd();
        m.visitCode();
        Label start = new Label();
        Label end = new Label();
        m.visitLabel(start);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitFieldInsn(Opcodes.PUTFIELD, OWNER, "item", "Ljava/lang/String;");
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitFieldInsn(Opcodes.PUTFIELD, OWNER, "quantity", "I");
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 3);
        m.visitFieldInsn(Opcodes.PUTFIELD, OWNER, "note", "Ljava/lang/String;");
        m.visitInsn(Opcodes.RETURN);
        m.visitLabel(end);
        m.visitLocalVariable("this", "L" + OWNER + ";", null, start, end, 0);
        m.visitLocalVariable("item", "Ljava/lang/String;", null, start, end, 1);
        m.visitLocalVariable("quantity", "I", null, start, end, 2);
        m.visitLocalVariable("note", "Ljava/lang/String;", null, start, end, 3);
        m.visitMaxs(0, 0);
        m.visitEnd();

        // The defaults constructor: mask in slot 4, marker in slot 5.
        m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "<init>", DEFAULTS_CTOR, null, null);
        m.visitCode();
        for (int bit : bits) {
            Label skip = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 4);
            m.visitInsn(Opcodes.ICONST_0 + bit);
            m.visitInsn(Opcodes.IAND);
            m.visitJumpInsn(Opcodes.IFEQ, skip);
            if (bit == 2) {
                m.visitInsn(Opcodes.ICONST_1);
                m.visitVarInsn(Opcodes.ISTORE, 2);
            } else {
                m.visitInsn(Opcodes.ACONST_NULL);
                m.visitVarInsn(Opcodes.ASTORE, 3);
            }
            m.visitLabel(skip);
        }
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitVarInsn(Opcodes.ALOAD, 3);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, OWNER, "<init>", CTOR, false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();

        // search(q, limit) answers "q/limit".
        m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "search", SEARCH, null, null);
        m.visitCode();
        m.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
        m.visitInsn(Opcodes.DUP);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        m.visitLdcInsn("/");
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                "(I)Ljava/lang/StringBuilder;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString",
                "()Ljava/lang/String;", false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();

        // search$default(self, q, limit, mask, Object): bit 2 defaults limit to 10.
        m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "search$default",
                SEARCH_DEFAULT, null, null);
        m.visitCode();
        Label keep = new Label();
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitInsn(Opcodes.ICONST_2);
        m.visitInsn(Opcodes.IAND);
        m.visitJumpInsn(Opcodes.IFEQ, keep);
        m.visitIntInsn(Opcodes.BIPUSH, 10);
        m.visitVarInsn(Opcodes.ISTORE, 2);
        m.visitLabel(keep);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OWNER, "search", SEARCH, false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();

        // suspend fun one(id: Int): Order -- never called here.
        m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "one", ONE, null, null);
        m.visitCode();
        m.visitInsn(Opcodes.ACONST_NULL);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }
}
