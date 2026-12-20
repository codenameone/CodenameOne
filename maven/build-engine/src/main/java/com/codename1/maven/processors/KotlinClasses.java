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

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessorContext;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/// What the backend's wiring needs to know about a class compiled by kotlinc,
/// read from the class file alone -- no Kotlin library at build time, so a Java
/// project downloads nothing more for it:
///
/// - **Nullability** of a parameter: kotlinc writes `@NotNull` or `@Nullable`
///   (`org.jetbrains.annotations`, class retention) on every reference
///   parameter of a non-private member.
/// - **Defaults**: a member with default arguments gets a synthetic twin --
///   `<init>(..., int, DefaultConstructorMarker)` or a static `name$default(...,
///   int, Object)` -- whose body tests one bit of the mask per parameter that
///   has a default (`mask & 1 << i`). Which bits it tests is which parameters
///   have one.
/// - **Parameter names**: from the local variable table kotlinc writes by
///   default, since a Kotlin parameter is addressed by its name (a body member,
///   a request parameter) where Java code names it in an annotation.
final class KotlinClasses {
    static final String METADATA = "Lkotlin/Metadata;";
    static final String NOT_NULL = "Lorg/jetbrains/annotations/NotNull;";
    static final String NULLABLE = "Lorg/jetbrains/annotations/Nullable;";
    static final String MARKER = "kotlin/jvm/internal/DefaultConstructorMarker";
    static final String CONTINUATION = "kotlin/coroutines/Continuation";

    /// Per class file: method key (`name + descriptor`) to what was read. Keyed
    /// by the file's path, time and length as well as its name, because a Gradle
    /// daemon keeps this class loaded across builds and a recompiled class keeps
    /// its path.
    private static final Map<String, Map<String, Method>> CACHE = new HashMap<String, Map<String, Method>>();

    private KotlinClasses() {
    }

    static final class Method {
        /// Parameter names by position, null where the class keeps none.
        final List<String> names = new ArrayList<String>();
        /// For a `$default` twin: the positions whose bit its body tests.
        final Set<Integer> defaults = new HashSet<Integer>();
    }

    static boolean isKotlin(AnnotatedClass cls) {
        return cls != null && cls.getClassAnnotation(METADATA) != null;
    }

    /// Whether parameter `index` of `m` is declared nullable. A primitive is
    /// never nullable; a reference parameter with neither annotation (a Java
    /// caller's view of a platform type) counts as nullable.
    static boolean nullable(MethodInfo m, int index) {
        Type[] types = Type.getArgumentTypes(m.getDescriptor());
        if (index >= types.length || types[index].getSort() != Type.OBJECT
                && types[index].getSort() != Type.ARRAY) {
            return false;
        }
        List<Map<String, AnnotationValues>> annotations = m.getParameterAnnotations();
        Map<String, AnnotationValues> own = annotations == null || index >= annotations.size()
                ? null : annotations.get(index);
        return own == null || !own.containsKey(NOT_NULL);
    }

    /// The names of `m`'s parameters, or null when the class file keeps none.
    static List<String> parameterNames(AnnotatedClass cls, MethodInfo m) {
        List<String> own = parameterNames(cls, m.getName(), m.getDescriptor());
        if (own == null && !BackendWeaver.isBody(m.getName())) {
            // A method the weaver split keeps its local variable table on the
            // moved body, which has the same descriptor; the stub has none.
            own = parameterNames(cls, BackendWeaver.bodyName(cls.getInternalName(), m.getName()),
                    m.getDescriptor());
        }
        return own;
    }

    private static List<String> parameterNames(AnnotatedClass cls, String name, String descriptor) {
        Method read = read(cls).get(name + descriptor);
        if (read == null) {
            return null;
        }
        int count = Type.getArgumentTypes(descriptor).length;
        if (read.names.size() < count) {
            return null;
        }
        for (int i = 0; i < count; i++) {
            if (read.names.get(i) == null) {
                return null;
            }
        }
        return read.names.subList(0, count);
    }

    /// The synthetic constructor taking a mask for `primary`, or null.
    static MethodInfo defaultsConstructor(AnnotatedClass cls, MethodInfo primary) {
        String desc = primary.getDescriptor();
        String want = desc.substring(0, desc.lastIndexOf(')')) + "IL" + MARKER + ";)V";
        for (MethodInfo m : cls.getMethods()) {
            if (m.isConstructor() && m.isSynthetic() && want.equals(m.getDescriptor())) {
                return m;
            }
        }
        return null;
    }

    /// The synthetic `name$default` of an instance or static method, or null.
    static MethodInfo defaultsMethod(AnnotatedClass cls, MethodInfo method) {
        String desc = method.getDescriptor();
        String params = desc.substring(1, desc.lastIndexOf(')'));
        String ret = desc.substring(desc.lastIndexOf(')') + 1);
        String self = method.isStatic() ? "" : "L" + cls.getInternalName() + ";";
        String want = "(" + self + params + "ILjava/lang/Object;)" + ret;
        for (MethodInfo m : cls.getMethods()) {
            if (m.isStatic() && m.isSynthetic() && (method.getName() + "$default").equals(m.getName())
                    && want.equals(m.getDescriptor())) {
                return m;
            }
        }
        return null;
    }

    /// The positions, among `declared` parameters, that have a default in the
    /// twin `defaults`; empty when there is none. One int mask covers 32
    /// parameters (kotlinc emits (n + 31) / 32 of them); a member of more than
    /// 32 takes a second mask, which is not read, so its defaults are not known
    /// and its non-null parameters are required. Such a handler or body is far
    /// past anything a request maps onto, so it is not worth a second mask.
    static Set<Integer> defaultPositions(AnnotatedClass cls, MethodInfo defaults, int declared) {
        if (defaults == null || declared > 32) {
            return Collections.emptySet();
        }
        Method read = read(cls).get(defaults.getName() + defaults.getDescriptor());
        if (read == null) {
            return Collections.emptySet();
        }
        Set<Integer> out = new HashSet<Integer>();
        for (Integer i : read.defaults) {
            if (i.intValue() < declared) {
                out.add(i);
            }
        }
        return out;
    }

    /// Whether `m` is a `suspend` function: its last parameter is the
    /// continuation kotlinc adds, and it returns Object.
    static boolean isSuspend(MethodInfo m) {
        Type[] args = Type.getArgumentTypes(m.getDescriptor());
        return args.length > 0 && CONTINUATION.equals(args[args.length - 1].getInternalName())
                && "Ljava/lang/Object;".equals(Type.getReturnType(m.getDescriptor()).getDescriptor());
    }

    /// A public class `bridge` with one static `create` that calls the defaults
    /// constructor `defaults` of `owner`: generated Java source cannot name a
    /// synthetic member, so the codec calls this instead.
    /// The source-file attribute every bridge carries: it marks a class file as
    /// one this build wrote, which it may replace on the next build.
    static final String BRIDGE_SOURCE = "Cn1KotlinBridge.generated";

    /// Whether `file` exists and is NOT a bridge this build wrote -- an
    /// application class that happens to have the bridge's name, which must
    /// never be overwritten.
    static boolean isForeignClass(java.io.File file) {
        if (!file.isFile()) {
            return false;
        }
        try {
            final String[] source = new String[1];
            new org.objectweb.asm.ClassReader(java.nio.file.Files.readAllBytes(file.toPath()))
                    .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public void visitSource(String name, String debug) {
                            source[0] = name;
                        }
                    }, org.objectweb.asm.ClassReader.SKIP_CODE);
            return !BRIDGE_SOURCE.equals(source[0]);
        } catch (java.io.IOException | RuntimeException ex) {
            return true;
        }
    }

    static byte[] constructorBridge(String bridge, String owner, MethodInfo defaults) {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        w.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, bridge,
                null, "java/lang/Object", null);
        w.visitSource(BRIDGE_SOURCE, null);
        MethodVisitor init = w.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        Type[] all = Type.getArgumentTypes(defaults.getDescriptor());
        // Every declared parameter and the mask; the marker is always null.
        Type[] params = new Type[all.length - 1];
        System.arraycopy(all, 0, params, 0, params.length);
        MethodVisitor m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "create",
                Type.getMethodDescriptor(Type.getObjectType(owner), params), null, null);
        m.visitCode();
        m.visitTypeInsn(Opcodes.NEW, owner);
        m.visitInsn(Opcodes.DUP);
        int slot = 0;
        for (Type t : params) {
            m.visitVarInsn(t.getOpcode(Opcodes.ILOAD), slot);
            slot += t.getSize();
        }
        m.visitInsn(Opcodes.ACONST_NULL);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", defaults.getDescriptor(), false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /// A public class `bridge` with, for each `$default` twin of `owner`, a static
    /// method named after the declared one that calls the twin with a null
    /// marker: `R name(Owner self, params..., int mask)`.
    static byte[] methodBridge(String bridge, String owner, java.util.Collection<MethodInfo> twins) {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        w.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, bridge,
                null, "java/lang/Object", null);
        w.visitSource(BRIDGE_SOURCE, null);
        for (MethodInfo twin : twins) {
            Type[] all = Type.getArgumentTypes(twin.getDescriptor());
            Type[] params = new Type[all.length - 1];
            System.arraycopy(all, 0, params, 0, params.length);
            Type ret = Type.getReturnType(twin.getDescriptor());
            String name = twin.getName().substring(0, twin.getName().length() - "$default".length());
            MethodVisitor m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name,
                    Type.getMethodDescriptor(ret, params), null, null);
            m.visitCode();
            int slot = 0;
            for (Type t : params) {
                m.visitVarInsn(t.getOpcode(Opcodes.ILOAD), slot);
                slot += t.getSize();
            }
            m.visitInsn(Opcodes.ACONST_NULL);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, owner, twin.getName(), twin.getDescriptor(), false);
            m.visitInsn(ret.getOpcode(Opcodes.IRETURN));
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        w.visitEnd();
        return w.toByteArray();
    }

    /// Writes a public `<init>()V` that calls the superclass's into `cls`'s class
    /// file in the output directory. False when the class is not there (it came
    /// from a jar), already has a `()V` of its own (a private or protected one,
    /// left as the author wrote it rather than duplicated), or its superclass
    /// has no no-argument constructor this class may call. With `write` false
    /// (the read-only analysis of a db model) it only answers whether it could.
    private static final String GIVEN_NO_ARG = "cn1.kotlin.givenNoArg";

    static boolean addNoArgConstructor(ProcessorContext ctx, AnnotatedClass cls, boolean write) {
        // The class index keeps each class as it was read, so a constructor this
        // build already gave a class (a parent, given one for its child) is
        // remembered here rather than found by scanning it.
        @SuppressWarnings("unchecked")
        java.util.Set<String> given = (java.util.Set<String>) ctx.getAttribute(GIVEN_NO_ARG);
        if (given == null) {
            given = new java.util.HashSet<String>();
            ctx.setAttribute(GIVEN_NO_ARG, given);
        }
        String self = cls.getInternalName() + (write ? "" : "?");
        if (given.contains(self)) {
            return true;
        }
        for (MethodInfo own : cls.getMethods()) {
            if (own.isConstructor() && "()V".equals(own.getDescriptor())) {
                return false;
            }
        }
        final String superName = cls.getSuperInternalName() == null ? "java/lang/Object"
                : cls.getSuperInternalName();
        if (!"java/lang/Object".equals(superName)) {
            AnnotatedClass parent = RestControllerAnnotationProcessor.resolveClass(ctx, superName);
            boolean ok = false;
            if (parent != null) {
                for (MethodInfo m : parent.getMethods()) {
                    // Package-private is callable only from the same package.
                    ok |= m.isConstructor() && "()V".equals(m.getDescriptor())
                            && (m.isPublic() || m.isProtected()
                            || !m.isPrivate() && packageOf(superName).equals(packageOf(cls.getInternalName())));
                }
            }
            // A Kotlin parent with no `()V` of its own gets one first, so two
            // concrete entities in one hierarchy both work.
            if (!ok && parent != null && isKotlin(parent) && !parent.isInterface()
                    && addNoArgConstructor(ctx, parent, write)) {
                ok = true; // the constructor given is public
            }
            if (!ok) {
                return false;
            }
        }
        java.io.File file = new java.io.File(ctx.getOutputClassDir(), cls.getInternalName() + ".class");
        if (!file.isFile()) {
            return false;
        }
        if (!write) {
            given.add(self);
            return true;
        }
        try {
            ClassReader reader = new ClassReader(java.nio.file.Files.readAllBytes(file.toPath()));
            ClassWriter w = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, w) {
                @Override
                public void visitEnd() {
                    MethodVisitor m = cv.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
                    m.visitCode();
                    m.visitVarInsn(Opcodes.ALOAD, 0);
                    m.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
                    m.visitInsn(Opcodes.RETURN);
                    m.visitMaxs(0, 0);
                    m.visitEnd();
                    super.visitEnd();
                }
            }, 0);
            java.nio.file.Files.write(file.toPath(), w.toByteArray());
            given.add(self);
            return true;
        } catch (java.io.IOException ex) {
            return false;
        }
    }

    private static String packageOf(String internalName) {
        int slash = internalName.lastIndexOf('/');
        return slash < 0 ? "" : internalName.substring(0, slash);
    }

    /// The signature prefix of a `kotlinx.coroutines.flow.Flow<...>`.
    static final String FLOW_SIG = "Lkotlinx/coroutines/flow/Flow";

    /// The result type of a suspend function, from the signature of its
    /// continuation parameter: `Lkotlin/coroutines/Continuation<-LFoo;>;`
    /// answers `LFoo;`. Null when there is none.
    static String continuationResult(String continuation) {
        if (continuation == null) {
            return null;
        }
        int open = continuation.indexOf('<');
        if (open < 0 || !continuation.endsWith(">;")) {
            return null;
        }
        String arg = continuation.substring(open + 1, continuation.length() - 2);
        if (arg.startsWith("-") || arg.startsWith("+")) {
            arg = arg.substring(1);
        }
        return arg.length() == 0 || "*".equals(arg) || arg.startsWith("T") ? null : arg;
    }

    /// The source of the helper the routers use to run a coroutine to its end
    /// on the request's own thread -- Spring's blocking bridge for a suspend
    /// handler under MVC. Only the standard library is named, and
    /// kotlinx.coroutines only when a route returns a Flow.
    static String coroutinesSource(String binary, boolean flow) {
        int dot = binary.lastIndexOf('.');
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(binary, 0, dot).append(";\n\n");
        sb.append("/** Generated: runs Kotlin coroutines for the routers. */\n");
        sb.append("public final class ").append(binary.substring(dot + 1)).append(" {\n");
        sb.append("    private static final Object PENDING = new Object();\n");
        sb.append("    private ").append(binary.substring(dot + 1)).append("() {\n    }\n\n");
        sb.append("    /** The call that starts the coroutine. */\n");
        sb.append("    public interface Body {\n");
        sb.append("        Object run(kotlin.coroutines.Continuation<Object> continuation);\n");
        sb.append("    }\n\n");
        sb.append("    private static final class Waiter implements kotlin.coroutines.Continuation<Object> {\n");
        sb.append("        final java.util.concurrent.atomic.AtomicReference<Object> result =\n");
        sb.append("                new java.util.concurrent.atomic.AtomicReference<Object>(PENDING);\n");
        sb.append("        public kotlin.coroutines.CoroutineContext getContext() {\n");
        sb.append("            return kotlin.coroutines.EmptyCoroutineContext.INSTANCE;\n");
        sb.append("        }\n");
        sb.append("        public void resumeWith(Object value) {\n");
        sb.append("            result.set(value);\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    /** The coroutine's result; what it threw is thrown. */\n");
        sb.append("    public static Object await(Body body) {\n");
        sb.append("        Waiter waiter = new Waiter();\n");
        sb.append("        Object value = body.run(waiter);\n");
        sb.append("        if (value != kotlin.coroutines.intrinsics.IntrinsicsKt.getCOROUTINE_SUSPENDED()) {\n");
        sb.append("            return value;\n");
        sb.append("        }\n");
        // Resumed from whatever thread its dispatcher runs; polled rather than
        // waited on, since a monitor wait or a sleep blocks the host of a virtual
        // thread. The nap gives the host back to the other requests, and grows
        // from 1 ms to 20 as an @Async Future's wait does (AsyncTask). Off a
        // virtual thread -- the JVM run, or a native platform thread -- the nap is
        // a no-op, so the thread sleeps instead.
        sb.append("        long nap = 1;\n");
        sb.append("        while ((value = waiter.result.get()) == PENDING) {\n");
        sb.append("            if (com.codename1.backend.VirtualThread.isVirtual()) {\n");
        sb.append("                com.codename1.impl.backend.BackendAccess.get()\n");
        sb.append("                        .napUntil(System.currentTimeMillis() + nap);\n");
        sb.append("            } else {\n");
        sb.append("                try {\n");
        sb.append("                    Thread.sleep(nap);\n");
        sb.append("                } catch (InterruptedException ex) {\n");
        sb.append("                    Thread.currentThread().interrupt();\n");
        sb.append("                    throw new IllegalStateException(\"interrupted waiting for a coroutine\", ex);\n");
        sb.append("                }\n");
        sb.append("            }\n");
        sb.append("            nap = Math.min(20, nap * 2);\n");
        sb.append("        }\n");
        sb.append("        kotlin.ResultKt.throwOnFailure(value);\n");
        sb.append("        return value;\n");
        sb.append("    }\n");
        if (flow) {
            sb.append("\n    /** Every element `flow` emits, in order. */\n");
            sb.append("    @SuppressWarnings(\"rawtypes\")\n");
            sb.append("    public static java.util.List collect(final Object flow) {\n");
            sb.append("        final java.util.List<Object> out = new java.util.ArrayList<Object>();\n");
            sb.append("        if (!(flow instanceof kotlinx.coroutines.flow.Flow)) {\n");
            sb.append("            return null;\n");
            sb.append("        }\n");
            sb.append("        final kotlinx.coroutines.flow.Flow<?> f = (kotlinx.coroutines.flow.Flow<?>) flow;\n");
            sb.append("        await(new Body() {\n");
            sb.append("            public Object run(kotlin.coroutines.Continuation<Object> c) {\n");
            sb.append("                return f.collect(new kotlinx.coroutines.flow.FlowCollector<Object>() {\n");
            sb.append("                    public Object emit(Object v, kotlin.coroutines.Continuation<? super kotlin.Unit> k) {\n");
            sb.append("                        out.add(v);\n");
            sb.append("                        return kotlin.Unit.INSTANCE;\n");
            sb.append("                    }\n");
            sb.append("                }, c);\n");
            sb.append("            }\n");
            sb.append("        });\n");
            sb.append("        return out;\n");
            sb.append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static synchronized Map<String, Method> read(AnnotatedClass cls) {
        File file = cls.getClassFile();
        if (file == null || !file.isFile()) {
            return Collections.emptyMap();
        }
        // A class read from a dependency jar keeps the jar as its file: the
        // class's own entry is read from it, and keyed by the class too, since
        // one jar holds many classes.
        boolean archive = !file.getName().endsWith(".class");
        String key = file.getAbsolutePath() + '\n' + file.lastModified() + '\n' + file.length()
                + (archive ? '\n' + cls.getInternalName() : "");
        Map<String, Method> cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        final Map<String, Method> out = new HashMap<String, Method>();
        try {
            byte[] bytes;
            if (archive) {
                java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file);
                try {
                    java.util.zip.ZipEntry entry = zip.getEntry(cls.getInternalName() + ".class");
                    if (entry == null) {
                        return Collections.emptyMap();
                    }
                    java.io.InputStream in = zip.getInputStream(entry);
                    try {
                        bytes = org.apache.commons.io.IOUtils.toByteArray(in);
                    } finally {
                        in.close();
                    }
                } finally {
                    zip.close();
                }
            } else {
                bytes = Files.readAllBytes(file.toPath());
            }
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                 String signature, String[] exceptions) {
                    final Method method = new Method();
                    out.put(name + descriptor, method);
                    final Type[] args = Type.getArgumentTypes(descriptor);
                    final int[] slots = new int[args.length];
                    int slot = (access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
                    for (int i = 0; i < args.length; i++) {
                        slots[i] = slot;
                        slot += args[i].getSize();
                        method.names.add(null);
                    }
                    // The mask: the int after the declared parameters, followed by the
                    // marker (a constructor) or an Object (a method).
                    final int mask = args.length >= 2 && args[args.length - 2].getSort() == Type.INT
                            && ((access & Opcodes.ACC_SYNTHETIC) != 0) ? slots[args.length - 2] : -1;
                    return new MethodVisitor(Opcodes.ASM9) {
                        /// 0: nothing; 1: mask loaded; 2: mask and a constant loaded.
                        private int state;
                        private int constant;

                        @Override
                        public void visitParameter(String pname, int paccess) {
                            int i = indexOfFirstNull();
                            if (i >= 0 && pname != null) {
                                method.names.set(i, pname);
                            }
                        }

                        private int indexOfFirstNull() {
                            for (int i = 0; i < method.names.size(); i++) {
                                if (method.names.get(i) == null) {
                                    return i;
                                }
                            }
                            return -1;
                        }

                        @Override
                        public void visitLocalVariable(String lname, String ldesc, String lsig,
                                                       Label start, Label end, int index) {
                            for (int i = 0; i < slots.length; i++) {
                                if (slots[i] == index && method.names.get(i) == null) {
                                    method.names.set(i, lname);
                                }
                            }
                        }

                        @Override
                        public void visitVarInsn(int opcode, int var) {
                            state = mask >= 0 && opcode == Opcodes.ILOAD && var == mask ? 1 : 0;
                        }

                        @Override
                        public void visitInsn(int opcode) {
                            if (state == 1 && opcode >= Opcodes.ICONST_0 && opcode <= Opcodes.ICONST_5) {
                                constant = opcode - Opcodes.ICONST_0;
                                state = 2;
                                return;
                            }
                            if (state == 2 && opcode == Opcodes.IAND) {
                                bit(constant);
                            }
                            state = 0;
                        }

                        @Override
                        public void visitIntInsn(int opcode, int operand) {
                            if (state == 1 && (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH)) {
                                constant = operand;
                                state = 2;
                                return;
                            }
                            state = 0;
                        }

                        @Override
                        public void visitLdcInsn(Object value) {
                            if (state == 1 && value instanceof Integer) {
                                constant = ((Integer) value).intValue();
                                state = 2;
                                return;
                            }
                            state = 0;
                        }

                        private void bit(int value) {
                            if (value != 0 && (value & (value - 1)) == 0) {
                                method.defaults.add(Integer.valueOf(
                                        Integer.numberOfTrailingZeros(value)));
                            }
                        }

                        @Override
                        public void visitJumpInsn(int opcode, Label label) {
                            state = 0;
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mname,
                                                    String mdesc, boolean itf) {
                            state = 0;
                        }

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fname, String fdesc) {
                            state = 0;
                        }

                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            state = 0;
                        }
                    };
                }
            }, ClassReader.SKIP_FRAMES);
        } catch (IOException | RuntimeException ex) {
            // An unreadable class reads as "nothing known": names and defaults are
            // then refused or ignored by the caller, never guessed.
            out.clear();
        }
        CACHE.put(key, out);
        return out;
    }
}
