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
import com.codename1.maven.annotations.ProcessorContext;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/// Finds the application's calls to the typed `Json` methods, so the build
/// writes a codec for each class they name.
///
/// `Json.read(body, Release.class)` names its class with the literal right
/// before the call: the class is the last argument, so its `LDC` is the last
/// instruction before the `INVOKESTATIC`. `Json.write(release)` names nothing,
/// and the type of what is written is taken from the instruction that put it on
/// the stack -- a method's return type, a field's, a cast, or for a local what
/// was stored in it and its declared type in the debug table. A site that says nothing still makes the build
/// generate the registry, and a class some other use gave a codec works there.
final class JsonCallSites {
    private static final String JSON = "com/codename1/backend/Json";
    private static final String TEMPLATE = "com/codename1/backend/messaging/MessageTemplate";
    private static final String SESSION = "com/codename1/backend/HttpSession";

    private JsonCallSites() {
    }

    /// Hands every typed call site of the application's own classes to `codecs`,
    /// and reports a class the build cannot write a codec for at its call.
    static void scan(final ProcessorContext ctx, final BackendJsonCodecs codecs) {
        for (final AnnotatedClass cls : new ArrayList<AnnotatedClass>(
                ctx.getClassIndex().values())) {
            File file = cls.getClassFile();
            if (file == null || !file.isFile() || ctx.isDependencyClass(cls)
                    || cls.isFromBackendLibrary()) {
                continue;
            }
            registered(ctx, codecs, cls, cls.getClassAnnotation(REGISTER), cls.getSourceName());
            for (com.codename1.maven.annotations.MethodInfo m : cls.getMethods()) {
                registered(ctx, codecs, cls, m.getAnnotation(REGISTER), cls.getSourceName() + "." + m.getName());
            }
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(file.toPath());
            } catch (IOException e) {
                ctx.error(cls, "Cannot read " + file + ": " + e.getMessage());
                continue;
            }
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, final String name, String desc,
                                                 String signature, String[] exceptions) {
                    return new Sites(ctx, codecs, cls, name);
                }
            }, ClassReader.SKIP_FRAMES);
        }
    }

    private static final String REGISTER = "Lcom/codename1/backend/annotations/RegisterReflectionForBinding;";

    /// The classes a `@RegisterReflectionForBinding` names: read and write roots,
    /// as a call site reading one and another writing it would be (issue 6240).
    private static void registered(ProcessorContext ctx, BackendJsonCodecs codecs, AnnotatedClass cls,
                                   com.codename1.maven.annotations.AnnotationValues a, String where) {
        if (a == null) {
            return;
        }
        for (String attribute : new String[] {"value", "classes"}) {
            Object listed = a.get(attribute);
            if (!(listed instanceof List)) {
                continue;
            }
            for (Object o : (List<?>) listed) {
                if (!(o instanceof Type)) {
                    continue;
                }
                String binary = ((Type) o).getClassName();
                String why = codecs.typedUse(binary, true);
                if (why == null) {
                    why = codecs.typedUse(binary, false);
                }
                if (why != null) {
                    ctx.error(cls, "@RegisterReflectionForBinding on " + where + " names "
                            + BackendJsonCodecs.source(binary) + ", which cannot be read and written as JSON: "
                            + why);
                }
            }
        }
    }

    /// One method: the type the last instruction left on the stack, and the
    /// writes of a local whose type only the debug table at the end can say.
    private static final class Sites extends MethodVisitor {
        private final ProcessorContext ctx;
        private final BackendJsonCodecs codecs;
        private final AnnotatedClass cls;
        private final String method;
        /// The class the last instruction pushed, as a binary name, or null.
        private String last;
        /// The local the last instruction loaded, or -1.
        private int lastLocal = -1;
        private final List<Integer> writtenLocals = new ArrayList<Integer>();
        private final List<Integer> sessionLocals = new ArrayList<Integer>();
        private final Map<Integer, List<String>> localTypes = new HashMap<Integer, List<String>>();
        /// NEWs whose constructor has not been called yet: an `<init>` with
        /// none pending is a `super(..)` or `this(..)` and leaves nothing.
        private int pendingNew;

        Sites(ProcessorContext ctx, BackendJsonCodecs codecs, AnnotatedClass cls, String method) {
            super(Opcodes.ASM9);
            this.ctx = ctx;
            this.codecs = codecs;
            this.cls = cls;
            this.method = method;
        }

        private void pushed(String type) {
            last = type;
            lastLocal = -1;
        }

        @Override
        public void visitLdcInsn(Object value) {
            pushed(value instanceof Type && ((Type) value).getSort() == Type.OBJECT
                    ? ((Type) value).getClassName() : null);
        }

        @Override
        public void visitVarInsn(int opcode, int var) {
            if (opcode == Opcodes.ASTORE && last != null) {
                // What the slot was given: the type a class compiled without its
                // debug table still says, through the cast that came before.
                local(var, last);
            }
            pushed(null);
            if (opcode == Opcodes.ALOAD) {
                lastLocal = var;
            }
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            if (opcode == Opcodes.NEW) {
                pendingNew++;
            }
            pushed(opcode == Opcodes.CHECKCAST ? objectType(Type.getObjectType(type)) : null);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
            pushed(opcode == Opcodes.GETFIELD || opcode == Opcodes.GETSTATIC
                    ? objectType(Type.getType(desc)) : null);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String desc,
                                    boolean itf) {
            if (opcode == Opcodes.INVOKEVIRTUAL && TEMPLATE.equals(owner) && "send".equals(name)
                    && ("(Ljava/lang/String;Ljava/lang/Object;)V".equals(desc)
                    || "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)V".equals(desc))) {
                // A payload is written by Json.write inside the template, so the
                // type sent needs a codec exactly as a Json.write of it does.
                if (lastLocal >= 0) {
                    writtenLocals.add(Integer.valueOf(lastLocal));
                } else if (last != null) {
                    use(last, false, "write");
                }
            }
            if (opcode == Opcodes.INVOKEVIRTUAL && SESSION.equals(owner)) {
                // A session attribute is JSON in the database and key/value
                // stores, so its class needs a codec there -- and without one
                // the request failed at run time, only once a deployment
                // switched stores (issue 6353). Registered leniently: under the
                // memory store any object is a valid attribute, so a class that
                // cannot be JSON is not a build error here.
                if ("setAttribute".equals(name)
                        && "(Ljava/lang/String;Ljava/lang/Object;)V".equals(desc)) {
                    if (lastLocal >= 0) {
                        sessionLocals.add(Integer.valueOf(lastLocal));
                    } else if (last != null) {
                        session(last);
                    }
                } else if ("getAttribute".equals(name)
                        && "(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;".equals(desc)
                        && last != null) {
                    codecs.typedUse(last, true);
                }
            }
            if (opcode == Opcodes.INVOKESTATIC && JSON.equals(owner)) {
                if (("read".equals(name) || "readList".equals(name))
                        && "(Ljava/lang/String;Ljava/lang/Class;)".equals(params(desc))
                        || "convert".equals(name)
                        && "(Ljava/lang/Object;Ljava/lang/Class;)".equals(params(desc))) {
                    use(last, true, name);
                } else if ("write".equals(name)
                        && "(Ljava/lang/Object;)Ljava/lang/String;".equals(desc)) {
                    if (lastLocal >= 0) {
                        writtenLocals.add(Integer.valueOf(lastLocal));
                    } else if (last != null) {
                        use(last, false, name);
                    }
                }
            }
            if (opcode == Opcodes.INVOKESPECIAL && "<init>".equals(name)) {
                // NEW; DUP; args; <init> leaves the new object on the stack, so
                // `setAttribute("k", new Visit(..))` or `Json.write(new Reply(..))`
                // names its class here rather than nothing. An anonymous or
                // local class -- `new HashMap<..>() {{ put(..); }}` -- names
                // nothing: Json writes it by its JDK supertype, as it did before
                // constructors were typed, and checking it as an application
                // class would fail a build that runs.
                String made = null;
                if (pendingNew > 0) {
                    pendingNew--;
                    made = anonymousOrLocal(owner) ? null : objectType(Type.getObjectType(owner));
                }
                pushed(made);
            } else {
                pushed(objectType(Type.getReturnType(desc)));
            }
        }

        @Override
        public void visitInsn(int opcode) {
            pushed(null);
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            pushed(null);
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            pushed(null);
        }

        @Override
        public void visitLabel(Label label) {
            pushed(null);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String desc,
                                           org.objectweb.asm.Handle bsm, Object... args) {
            pushed(null);
        }

        @Override
        public void visitLocalVariable(String name, String desc, String signature, Label start,
                                       Label end, int index) {
            String type = objectType(Type.getType(desc));
            if (type != null) {
                local(index, type);
            }
        }

        private void local(int index, String type) {
            List<String> types = localTypes.get(Integer.valueOf(index));
            if (types == null) {
                types = new ArrayList<String>();
                localTypes.put(Integer.valueOf(index), types);
            }
            if (!types.contains(type)) {
                types.add(type);
            }
        }

        @Override
        public void visitEnd() {
            for (Integer local : sessionLocals) {
                List<String> types = localTypes.get(local);
                if (types != null) {
                    for (String type : types) {
                        if (!type.startsWith("java.")) {
                            session(type);
                        }
                    }
                }
            }
            for (Integer local : writtenLocals) {
                List<String> types = localTypes.get(local);
                if (types != null) {
                    // A slot reused for another variable names every type it held;
                    // a codec too many is harmless.
                    for (String type : types) {
                        use(type, false, "write");
                    }
                }
            }
        }

        /// A session attribute's class: written into the db and kv stores, and
        /// read back by `getAttribute(name, Class)`. Lenient, because under the
        /// memory store any object is a valid attribute: a class that cannot be
        /// JSON just gets no codec, and its writer does not wait on its reader.
        private void session(String type) {
            codecs.typedUse(type, false);
            codecs.typedUse(type, true);
        }

        private void use(String type, boolean read, String call) {
            if (!read && (type == null || type.startsWith("java."))) {
                // Json writes the JDK's shapes itself, and an Object says nothing.
                return;
            }
            String why = codecs.typedUse(type, read);
            if (why != null) {
                ctx.error(cls, "Json." + call + " in " + cls.getSourceName() + "." + method
                        + " " + (read ? "reads " : "writes ")
                        + BackendJsonCodecs.source(type) + ", which cannot be "
                        + (read ? "read" : "written") + " as JSON: " + why);
            }
        }
    }

    /// `Outer$1` or `Outer$1Local`: javac's names for anonymous and local classes.
    private static boolean anonymousOrLocal(String internalName) {
        int dollar = internalName.lastIndexOf('$');
        return dollar >= 0 && dollar + 1 < internalName.length()
                && Character.isDigit(internalName.charAt(dollar + 1));
    }

    private static String params(String desc) {
        return desc.substring(0, desc.indexOf(')') + 1);
    }

    /// The binary name of `type` when it is a class, else null.
    private static String objectType(Type type) {
        return type.getSort() == Type.OBJECT ? type.getClassName() : null;
    }
}
