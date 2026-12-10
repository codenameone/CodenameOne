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

import com.codename1.tools.translator.classfile.Handle;
import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.Type;
import com.codename1.tools.translator.classfile.tree.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Rewrites lambdas and method references into ordinary classes.
 *
 * <p>A lambda compiles to an {@code invokedynamic} that asks
 * {@code LambdaMetafactory} to spin a class at run time. Neither target can do
 * that: ParparVM has no {@code invokedynamic} and no {@code defineClass}, and
 * Android is barred from loading dex it generates. The translator already
 * desugars lambdas when it compiles an application ahead of time; a pushed
 * bundle gets no such pass, which is why this one exists.</p>
 *
 * <p>It runs on the desktop, over ASM trees, and produces exactly what the
 * metafactory would have: one class per lambda site implementing the functional
 * interface, holding the captured values in fields and forwarding the single
 * abstract method to the lambda body. The call site becomes a plain static
 * call. Nothing is left for the device to resolve.</p>
 *
 * <p>The synthesized class inherits the source file of the class that contained
 * the lambda, which is both true -- that is where the lambda is written -- and
 * required, since the runtime refuses to execute a class whose source it cannot
 * show the user.</p>
 */
final class InterpLambdaDesugar {
    private static final String METAFACTORY = "java/lang/invoke/LambdaMetafactory";

    private InterpLambdaDesugar() {
    }

    /**
     * Desugars every lambda in the given classes.
     *
     * <p>The classes are rewritten in place; the synthesized classes are
     * returned for the caller to add to the bundle.</p>
     */
    static List<ClassNode> desugar(List<ClassNode> classes) {
        List<ClassNode> generated = new ArrayList<ClassNode>();
        // Every already-known name, so a synthesised lambda cannot pick one --
        // a user class literally called `Owner$$Lambda$0` (unlikely but legal)
        // would otherwise be overwritten in `classesByName` by the first
        // lambda in `Owner`, silently redirecting allocations of the user
        // class to the lambda body. The set grows as generation goes so a
        // later `Owner$$Lambda$1` cannot collide either.
        java.util.HashSet<String> takenNames = new java.util.HashSet<String>();
        for (ClassNode cn : classes) {
            takenNames.add(cn.name);
        }
        for (ClassNode cn : classes) {
            int counter = 0;
            List<MethodNode> concatHelpers = new ArrayList<MethodNode>();
            for (MethodNode mn : cn.methods) {
                if (mn.instructions == null) {
                    continue;
                }
                AbstractInsnNode insn = mn.instructions.getFirst();
                while (insn != null) {
                    AbstractInsnNode next = insn.getNext();
                    if (insn instanceof InvokeDynamicInsnNode) {
                        InvokeDynamicInsnNode indy = (InvokeDynamicInsnNode) insn;
                        if (isLambda(indy)) {
                            counter = advancePastTaken(cn.name, counter, takenNames);
                            ClassNode lambda = synthesize(cn, indy, counter++);
                            takenNames.add(lambda.name);
                            generated.add(lambda);
                            mn.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC,
                                    lambda.name, "create", indy.desc, false));
                            // The captured values are already on the stack in
                            // the order the factory takes them, so replacing the
                            // instruction in place is the whole rewrite.
                        } else if (isRecordMethod(cn, indy)) {
                            MethodNode helper = recordHelper(cn, indy, concatHelpers);
                            mn.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC,
                                    cn.name, helper.name, helper.desc, false));
                        } else if (isStringConcat(indy)) {
                            MethodNode helper = concatHelper(cn, indy,
                                    cn.methods.size() + concatHelpers.size());
                            concatHelpers.add(helper);
                            mn.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC,
                                    cn.name, helper.name, helper.desc, false));
                        }
                    }
                    insn = next;
                }
            }
            cn.methods.addAll(concatHelpers);
            if ("java/lang/Record".equals(cn.superName)) {
                // Nothing in a record needs java.lang.Record once its three
                // methods are rewritten above, and Android has no such class
                // before API 34: the record becomes a plain final class.
                cn.superName = "java/lang/Object";
                for (MethodNode mn : cn.methods) {
                    if (mn.instructions == null) {
                        continue;
                    }
                    for (AbstractInsnNode i = mn.instructions.getFirst(); i != null; i = i.getNext()) {
                        if (i instanceof MethodInsnNode && i.getOpcode() == Opcodes.INVOKESPECIAL
                                && "java/lang/Record".equals(((MethodInsnNode) i).owner)
                                && "<init>".equals(((MethodInsnNode) i).name)) {
                            ((MethodInsnNode) i).owner = "java/lang/Object";
                        }
                    }
                }
            }
        }
        return generated;
    }

    private static final String OBJECT_METHODS = "java/lang/runtime/ObjectMethods";

    /// A record's equals, hashCode or toString, which javac writes as an
    /// invokedynamic of ObjectMethods.bootstrap: the class, the component
    /// names, then one getter handle per component.
    private static boolean isRecordMethod(ClassNode cn, InvokeDynamicInsnNode indy) {
        if (!OBJECT_METHODS.equals(indy.bsm.getOwner()) || !"bootstrap".equals(indy.bsm.getName())
                || indy.bsmArgs == null || indy.bsmArgs.length < 2 || !(indy.bsmArgs[0] instanceof Type)
                || !cn.name.equals(((Type) indy.bsmArgs[0]).getInternalName())) {
            return false;
        }
        for (int i = 2; i < indy.bsmArgs.length; i++) {
            if (!(indy.bsmArgs[i] instanceof Handle)
                    || ((Handle) indy.bsmArgs[i]).getTag() != Opcodes.H_GETFIELD) {
                return false;
            }
        }
        String owner = cn.name;
        return ("equals".equals(indy.name) && ("(L" + owner + ";Ljava/lang/Object;)Z").equals(indy.desc))
                || ("hashCode".equals(indy.name) && ("(L" + owner + ";)I").equals(indy.desc))
                || ("toString".equals(indy.name) && ("(L" + owner + ";)Ljava/lang/String;").equals(indy.desc));
    }

    /**
     * The static method that does what ObjectMethods would build for a record,
     * the same as the translator's own (Parser.recordMethod), so a record
     * behaves alike pushed and compiled: components compared, hashed as
     * 31 * h + each, and printed as Name[a=1, b=x]. A float or double is
     * compared and hashed by its bits with every NaN made the canonical one,
     * which is the JDK's answer. One helper per method and record, added to
     * the pending list so a second call site reuses it.
     */
    private static MethodNode recordHelper(ClassNode cn, InvokeDynamicInsnNode indy, List<MethodNode> pending) {
        String name = "cn1$interpRecord$" + indy.name;
        for (MethodNode m : pending) {
            if (m.name.equals(name)) {
                return m;
            }
        }
        String owner = cn.name;
        List<Handle> getters = new ArrayList<Handle>();
        for (int i = 2; i < indy.bsmArgs.length; i++) {
            getters.add((Handle) indy.bsmArgs[i]);
        }
        MethodNode mn = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                name, indy.desc);
        InsnList il = mn.instructions;
        if ("equals".equals(indy.name)) {
            LabelNode no = new LabelNode(new com.codename1.tools.translator.classfile.Label());
            il.add(new VarInsnNode(Opcodes.ALOAD, 1));
            il.add(new TypeInsnNode(Opcodes.INSTANCEOF, owner));
            il.add(new JumpInsnNode(Opcodes.IFEQ, no));
            for (Handle g : getters) {
                if ("F".equals(g.getDesc()) || "D".equals(g.getDesc())) {
                    recordBits(cn, il, g, 0, pending);
                    recordBits(cn, il, g, 1, pending);
                    if ("D".equals(g.getDesc())) {
                        il.add(new InsnNode(Opcodes.LCMP));
                        il.add(new JumpInsnNode(Opcodes.IFNE, no));
                    } else {
                        il.add(new JumpInsnNode(Opcodes.IF_ICMPNE, no));
                    }
                } else {
                    recordComponent(il, owner, g, 0);
                    recordComponent(il, owner, g, 1);
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Objects", "equals",
                            "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
                    il.add(new JumpInsnNode(Opcodes.IFEQ, no));
                }
            }
            il.add(new InsnNode(Opcodes.ICONST_1));
            il.add(new InsnNode(Opcodes.IRETURN));
            il.add(no);
            il.add(new InsnNode(Opcodes.ICONST_0));
            il.add(new InsnNode(Opcodes.IRETURN));
            mn.maxLocals = 2;
        } else if ("hashCode".equals(indy.name)) {
            il.add(new InsnNode(Opcodes.ICONST_0));
            for (Handle g : getters) {
                il.add(new IntInsnNode(Opcodes.BIPUSH, 31));
                il.add(new InsnNode(Opcodes.IMUL));
                if ("Z".equals(g.getDesc())) {
                    // Boolean.hashCode without a branch: 1237 - 6 * value.
                    il.add(new IntInsnNode(Opcodes.SIPUSH, 1237));
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new FieldInsnNode(Opcodes.GETFIELD, owner, g.getName(), "Z"));
                    il.add(new IntInsnNode(Opcodes.BIPUSH, 6));
                    il.add(new InsnNode(Opcodes.IMUL));
                    il.add(new InsnNode(Opcodes.ISUB));
                } else if ("F".equals(g.getDesc())) {
                    recordBits(cn, il, g, 0, pending);
                } else if ("D".equals(g.getDesc())) {
                    recordBits(cn, il, g, 0, pending);
                    il.add(new InsnNode(Opcodes.DUP2));
                    il.add(new IntInsnNode(Opcodes.BIPUSH, 32));
                    il.add(new InsnNode(Opcodes.LUSHR));
                    il.add(new InsnNode(Opcodes.LXOR));
                    il.add(new InsnNode(Opcodes.L2I));
                } else {
                    recordComponent(il, owner, g, 0);
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Objects", "hashCode",
                            "(Ljava/lang/Object;)I", false));
                }
                il.add(new InsnNode(Opcodes.IADD));
            }
            il.add(new InsnNode(Opcodes.IRETURN));
            mn.maxLocals = 1;
        } else {
            String simple = owner.substring(owner.lastIndexOf('/') + 1);
            for (InnerClassNode ic : cn.innerClasses) {
                if (owner.equals(ic.name) && ic.innerName != null) {
                    simple = ic.innerName;
                }
            }
            il.add(new TypeInsnNode(Opcodes.NEW, "java/lang/StringBuilder"));
            il.add(new InsnNode(Opcodes.DUP));
            il.add(new LdcInsnNode(simple + "["));
            il.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>",
                    "(Ljava/lang/String;)V", false));
            boolean first = true;
            for (Handle g : getters) {
                il.add(new LdcInsnNode((first ? "" : ", ") + g.getName() + "="));
                il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false));
                recordComponent(il, owner, g, 0);
                il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/Object;)Ljava/lang/StringBuilder;", false));
                first = false;
            }
            il.add(new LdcInsnNode("]"));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString",
                    "()Ljava/lang/String;", false));
            il.add(new InsnNode(Opcodes.ARETURN));
            mn.maxLocals = 1;
        }
        mn.maxStack = 8;
        pending.add(mn);
        return mn;
    }

    /// Pushes a record component, boxed when it is a primitive, read from local `local`.
    private static void recordComponent(InsnList il, String owner, Handle getter, int local) {
        il.add(new VarInsnNode(Opcodes.ALOAD, local));
        if (local != 0) {
            // Guarded by the INSTANCEOF the equals helper starts with.
            il.add(new TypeInsnNode(Opcodes.CHECKCAST, owner));
        }
        il.add(new FieldInsnNode(Opcodes.GETFIELD, owner, getter.getName(), getter.getDesc()));
        String wrapper;
        switch (getter.getDesc().charAt(0)) {
            case 'Z': wrapper = "Boolean"; break;
            case 'B': wrapper = "Byte"; break;
            case 'C': wrapper = "Character"; break;
            case 'S': wrapper = "Short"; break;
            case 'I': wrapper = "Integer"; break;
            case 'J': wrapper = "Long"; break;
            case 'F': wrapper = "Float"; break;
            case 'D': wrapper = "Double"; break;
            default: return;
        }
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/" + wrapper, "valueOf",
                "(" + getter.getDesc() + ")Ljava/lang/" + wrapper + ";", false));
    }

    /// Pushes a float or double component's canonical bits, an int or a long.
    private static void recordBits(ClassNode cn, InsnList il, Handle getter, int local, List<MethodNode> pending) {
        boolean isDouble = "D".equals(getter.getDesc());
        String bitsName = isDouble ? "cn1$interpRecordDoubleBits" : "cn1$interpRecordFloatBits";
        String bitsDesc = isDouble ? "(D)J" : "(F)I";
        boolean have = false;
        for (MethodNode m : pending) {
            have |= m.name.equals(bitsName);
        }
        if (!have) {
            MethodNode bits = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    bitsName, bitsDesc);
            InsnList b = bits.instructions;
            LabelNode notNaN = new LabelNode(new com.codename1.tools.translator.classfile.Label());
            int load = isDouble ? Opcodes.DLOAD : Opcodes.FLOAD;
            b.add(new VarInsnNode(load, 0));
            b.add(new VarInsnNode(load, 0));
            b.add(new InsnNode(isDouble ? Opcodes.DCMPL : Opcodes.FCMPL));
            b.add(new JumpInsnNode(Opcodes.IFEQ, notNaN));
            if (isDouble) {
                b.add(new LdcInsnNode(Long.valueOf(0x7ff8000000000000L)));
                b.add(new InsnNode(Opcodes.LRETURN));
            } else {
                b.add(new LdcInsnNode(Integer.valueOf(0x7fc00000)));
                b.add(new InsnNode(Opcodes.IRETURN));
            }
            b.add(notNaN);
            b.add(new VarInsnNode(load, 0));
            b.add(new MethodInsnNode(Opcodes.INVOKESTATIC, isDouble ? "java/lang/Double" : "java/lang/Float",
                    isDouble ? "doubleToLongBits" : "floatToIntBits", bitsDesc, false));
            b.add(new InsnNode(isDouble ? Opcodes.LRETURN : Opcodes.IRETURN));
            bits.maxStack = 4;
            bits.maxLocals = 2;
            pending.add(bits);
        }
        il.add(new VarInsnNode(Opcodes.ALOAD, local));
        if (local != 0) {
            il.add(new TypeInsnNode(Opcodes.CHECKCAST, cn.name));
        }
        il.add(new FieldInsnNode(Opcodes.GETFIELD, cn.name, getter.getName(), getter.getDesc()));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, cn.name, bitsName, bitsDesc, false));
    }

    private static final String CONCAT_FACTORY = "java/lang/invoke/StringConcatFactory";

    /// Java 9+ string concatenation: javac's default since JDK 9 (JEP 280).
    private static boolean isStringConcat(InvokeDynamicInsnNode indy) {
        return CONCAT_FACTORY.equals(indy.bsm.getOwner())
                && ("makeConcatWithConstants".equals(indy.bsm.getName())
                    || "makeConcat".equals(indy.bsm.getName()));
    }

    /**
     * Builds a static method on the owner that does what the concat
     * bootstrap would: a StringBuilder appending each operand in recipe order.
     *
     * <p>This is exactly what javac emits under {@code -XDstringConcat=inline},
     * so a project compiled for Java 9 or later needs no special flag to be
     * pushed. The operands are already on the stack in the order the method
     * takes them, so the call site is a one-instruction substitution, as for a
     * lambda. In a recipe, U+0001 is the next operand and U+0002 the next
     * bootstrap constant; constants are folded into the literal text here,
     * as {@code String.valueOf} would render them at run time.</p>
     */
    private static MethodNode concatHelper(ClassNode owner, InvokeDynamicInsnNode indy, int index) {
        Type[] args = Type.getArgumentTypes(indy.desc);
        String recipe;
        if ("makeConcatWithConstants".equals(indy.bsm.getName())) {
            recipe = (String) indy.bsmArgs[0];
        } else {
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < args.length; i++) {
                all.append('\u0001');
            }
            recipe = all.toString();
        }
        String name = "cn1$interpConcat$" + index;
        MethodNode mn = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
                | Opcodes.ACC_SYNTHETIC, name, indy.desc);
        InsnList il = mn.instructions;
        il.add(new TypeInsnNode(Opcodes.NEW, "java/lang/StringBuilder"));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder",
                "<init>", "()V", false));
        int arg = 0;
        int local = 0;
        int constant = 1;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < recipe.length(); i++) {
            char c = recipe.charAt(i);
            if (c == '\u0001') {
                appendLiteral(il, text);
                Type t = args[arg++];
                il.add(new VarInsnNode(t.getOpcode(Opcodes.ILOAD), local));
                local += t.getSize();
                il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder",
                        "append", "(" + appendType(t) + ")Ljava/lang/StringBuilder;", false));
            } else if (c == '\u0002') {
                text.append(String.valueOf(indy.bsmArgs[constant++]));
            } else {
                text.append(c);
            }
        }
        appendLiteral(il, text);
        il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder",
                "toString", "()Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.maxStack = 4;
        mn.maxLocals = local;
        return mn;
    }

    private static void appendLiteral(InsnList il, StringBuilder text) {
        if (text.length() == 0) {
            return;
        }
        il.add(new LdcInsnNode(text.toString()));
        il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder",
                "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false));
        text.setLength(0);
    }

    /// The StringBuilder.append overload javac's inline strategy picks.
    private static String appendType(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return "Z";
            case Type.CHAR: return "C";
            case Type.BYTE:
            case Type.SHORT:
            case Type.INT: return "I";
            case Type.LONG: return "J";
            case Type.FLOAT: return "F";
            case Type.DOUBLE: return "D";
            default:
                return "Ljava/lang/String;".equals(t.getDescriptor())
                        ? "Ljava/lang/String;" : "Ljava/lang/Object;";
        }
    }

    private static boolean isLambda(InvokeDynamicInsnNode indy) {
        return METAFACTORY.equals(indy.bsm.getOwner())
                && ("metafactory".equals(indy.bsm.getName())
                    || "altMetafactory".equals(indy.bsm.getName()));
    }

    /**
     * Builds the class the metafactory would have spun.
     *
     * <p>The first three bootstrap arguments mean the same thing for
     * {@code metafactory} and {@code altMetafactory}. The latter then carries a
     * flags word, marker interfaces and bridge signatures, and those are read
     * rather than dropped: an intersection cast such as {@code (A & B) () ->
     * "x"} names A as a marker and A's erased {@code ()Object} as a bridge, so
     * a class carrying only B and only B's method fails the call site's own
     * cast and cannot answer a call through A.</p>
     */
    /// Returns the next counter value whose synthesised lambda name is not
    /// already taken by an input class or a previously generated lambda.
    private static int advancePastTaken(String ownerName, int start,
                                        java.util.HashSet<String> takenNames) {
        int at = start;
        while (takenNames.contains(ownerName + "$$Lambda$" + at)) {
            at++;
        }
        return at;
    }

    private static ClassNode synthesize(ClassNode owner, InvokeDynamicInsnNode indy, int index) {
        Type[] captured = Type.getArgumentTypes(indy.desc);
        Type functionalInterface = Type.getReturnType(indy.desc);
        Type sam = (Type) indy.bsmArgs[0];
        Handle impl = (Handle) indy.bsmArgs[1];
        Type instantiated = (Type) indy.bsmArgs[2];

        ClassNode cn = new ClassNode();
        cn.version = owner.version;
        cn.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC;
        cn.name = owner.name + "$$Lambda$" + index;
        cn.superName = "java/lang/Object";
        cn.interfaces = new ArrayList<String>();
        cn.interfaces.add(functionalInterface.getInternalName());
        cn.sourceFile = owner.sourceFile;
        cn.fields = new ArrayList<FieldNode>();
        cn.methods = new ArrayList<MethodNode>();

        for (int i = 0; i < captured.length; i++) {
            cn.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                    "arg$" + i, captured[i].getDescriptor(), null, null));
        }

        cn.methods.add(constructor(cn, captured));
        cn.methods.add(factory(cn, captured, indy.desc));
        cn.methods.add(samMethod(cn, indy.name, sam, instantiated, impl, captured));
        addAltExtras(cn, indy, sam);
        return cn;
    }

    /// Set in altMetafactory's flags word when the lambda is serializable.
    private static final int FLAG_SERIALIZABLE = 1;

    /// Set in altMetafactory's flags word when marker interfaces follow.
    private static final int FLAG_MARKERS = 2;

    /// Set in altMetafactory's flags word when bridge signatures follow.
    private static final int FLAG_BRIDGES = 4;

    /**
     * Adds altMetafactory's marker interfaces and bridge methods.
     *
     * <p>The extras are positional: a flags word, then -- each only when its
     * flag is set, and in this order -- a count of marker interfaces followed
     * by that many types, then a count of bridge signatures followed by that
     * many method types. A shape that does not parse is left alone rather than
     * guessed at, which is the same outcome as before this was read at all.</p>
     */
    private static void addAltExtras(ClassNode cn, InvokeDynamicInsnNode indy, Type sam) {
        if (!"altMetafactory".equals(indy.bsm.getName()) || indy.bsmArgs.length < 4
                || !(indy.bsmArgs[3] instanceof Integer)) {
            return;
        }
        int flags = ((Integer) indy.bsmArgs[3]).intValue();
        int at = 4;
        if ((flags & FLAG_SERIALIZABLE) != 0
                && !cn.interfaces.contains("java/io/Serializable")) {
            // `(Runnable & Serializable) () -> {}` sets this flag and names no
            // marker at all, and javac still emits the cast to Serializable --
            // so a class carrying only Runnable fails an intersection cast that
            // is otherwise ordinary. The interface is added; writeReplace is
            // not, so such a lambda is Serializable and would fail to serialize,
            // which is what it does on the device anyway.
            cn.interfaces.add("java/io/Serializable");
        }
        if ((flags & FLAG_MARKERS) != 0) {
            if (at >= indy.bsmArgs.length || !(indy.bsmArgs[at] instanceof Integer)) {
                return;
            }
            int count = ((Integer) indy.bsmArgs[at++]).intValue();
            for (int i = 0; i < count && at < indy.bsmArgs.length; i++) {
                Object marker = indy.bsmArgs[at++];
                if (marker instanceof Type) {
                    String name = ((Type) marker).getInternalName();
                    if (!cn.interfaces.contains(name)) {
                        cn.interfaces.add(name);
                    }
                }
            }
        }
        if ((flags & FLAG_BRIDGES) == 0) {
            return;
        }
        if (at >= indy.bsmArgs.length || !(indy.bsmArgs[at] instanceof Integer)) {
            return;
        }
        int count = ((Integer) indy.bsmArgs[at++]).intValue();
        for (int i = 0; i < count && at < indy.bsmArgs.length; i++) {
            Object bridge = indy.bsmArgs[at++];
            if (bridge instanceof Type
                    && !sam.getDescriptor().equals(((Type) bridge).getDescriptor())) {
                cn.methods.add(bridgeMethod(cn, indy.name, sam, (Type) bridge));
            }
        }
    }

    /**
     * One bridge: another erasure of the same method, forwarding to the SAM.
     *
     * <p>Two interfaces can declare the same method with different erased
     * signatures -- {@code Object m()} and {@code String m()} -- and a class
     * implementing both needs a body for each. This one adapts its arguments,
     * calls the real implementation and adapts the result back.</p>
     */
    private static MethodNode bridgeMethod(ClassNode cn, String name, Type sam, Type bridge) {
        Type[] bridgeArgs = bridge.getArgumentTypes();
        Type[] samArgs = sam.getArgumentTypes();
        MethodNode mn = new MethodNode(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC,
                name, bridge.getDescriptor());
        InsnList il = mn.instructions;
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int local = 1;
        int stack = 1;
        for (int i = 0; i < bridgeArgs.length; i++) {
            il.add(new VarInsnNode(bridgeArgs[i].getOpcode(Opcodes.ILOAD), local));
            local += bridgeArgs[i].getSize();
            if (i < samArgs.length) {
                adapt(il, bridgeArgs[i], samArgs[i]);
            }
            stack += 2;
        }
        il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, cn.name, name,
                sam.getDescriptor(), false));
        Type samReturn = sam.getReturnType();
        Type bridgeReturn = bridge.getReturnType();
        if (bridgeReturn.getSort() == Type.VOID) {
            if (samReturn.getSort() != Type.VOID) {
                il.add(new InsnNode(samReturn.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
            }
            il.add(new InsnNode(Opcodes.RETURN));
        } else {
            adapt(il, samReturn, bridgeReturn);
            il.add(new InsnNode(bridgeReturn.getOpcode(Opcodes.IRETURN)));
        }
        mn.maxStack = Math.max(stack + 2, 4);
        mn.maxLocals = local;
        return mn;
    }

    private static MethodNode constructor(ClassNode cn, Type[] captured) {
        MethodNode mn = new MethodNode(Opcodes.ACC_PRIVATE, "<init>",
                Type.getMethodDescriptor(Type.VOID_TYPE, captured));
        InsnList il = mn.instructions;
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        int local = 1;
        for (int i = 0; i < captured.length; i++) {
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            il.add(new VarInsnNode(captured[i].getOpcode(Opcodes.ILOAD), local));
            il.add(new FieldInsnNode(Opcodes.PUTFIELD, cn.name, "arg$" + i,
                    captured[i].getDescriptor()));
            local += captured[i].getSize();
        }
        il.add(new InsnNode(Opcodes.RETURN));
        mn.maxStack = 3;
        mn.maxLocals = local;
        return mn;
    }

    /**
     * The static factory the call site invokes.
     *
     * <p>It exists so the rewrite is a one-instruction substitution. Doing
     * {@code new} at the call site would need the reference underneath the
     * captured values that are already on the stack, which cannot be arranged
     * without shuffling a stack whose shape depends on the captures.</p>
     */
    private static MethodNode factory(ClassNode cn, Type[] captured, String desc) {
        MethodNode mn = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "create",
                desc);
        InsnList il = mn.instructions;
        il.add(new TypeInsnNode(Opcodes.NEW, cn.name));
        il.add(new InsnNode(Opcodes.DUP));
        int local = 0;
        int size = 0;
        for (int i = 0; i < captured.length; i++) {
            il.add(new VarInsnNode(captured[i].getOpcode(Opcodes.ILOAD), local));
            local += captured[i].getSize();
            size += captured[i].getSize();
        }
        il.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, cn.name, "<init>",
                Type.getMethodDescriptor(Type.VOID_TYPE, captured), false));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.maxStack = size + 2;
        mn.maxLocals = Math.max(local, 1);
        return mn;
    }

    /** The functional interface's single abstract method, forwarding to the body. */
    private static MethodNode samMethod(ClassNode cn, String name, Type sam, Type instantiated,
                                        Handle impl, Type[] captured) {
        Type[] samArgs = sam.getArgumentTypes();
        Type[] instArgs = instantiated.getArgumentTypes();
        Type[] implArgs = Type.getArgumentTypes(impl.getDesc());

        MethodNode mn = new MethodNode(Opcodes.ACC_PUBLIC, name, sam.getDescriptor());
        InsnList il = mn.instructions;

        boolean isConstructorRef = impl.getTag() == Opcodes.H_NEWINVOKESPECIAL;
        boolean hasReceiver = impl.getTag() == Opcodes.H_INVOKEVIRTUAL
                || impl.getTag() == Opcodes.H_INVOKEINTERFACE
                || impl.getTag() == Opcodes.H_INVOKESPECIAL;

        // What the body expects, in order. A bound method reference takes its
        // receiver from the captures; an unbound one takes it from the first
        // argument of the interface method. Both are just the first value.
        List<Type> targets = new ArrayList<Type>();
        if (hasReceiver) {
            targets.add(Type.getObjectType(impl.getOwner()));
        }
        for (int i = 0; i < implArgs.length; i++) {
            targets.add(implArgs[i]);
        }

        if (isConstructorRef) {
            il.add(new TypeInsnNode(Opcodes.NEW, impl.getOwner()));
            il.add(new InsnNode(Opcodes.DUP));
        }

        int target = 0;
        int stack = isConstructorRef ? 2 : 0;
        for (int i = 0; i < captured.length; i++) {
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            il.add(new FieldInsnNode(Opcodes.GETFIELD, cn.name, "arg$" + i,
                    captured[i].getDescriptor()));
            adapt(il, captured[i], targets.get(target++));
            stack += 2;
        }
        int local = 1;
        for (int i = 0; i < samArgs.length; i++) {
            il.add(new VarInsnNode(samArgs[i].getOpcode(Opcodes.ILOAD), local));
            local += samArgs[i].getSize();
            // The interface signature is erased; the lambda body is written
            // against the instantiated one, so the value is narrowed first.
            Type given = i < instArgs.length ? instArgs[i] : samArgs[i];
            adapt(il, samArgs[i], given);
            adapt(il, given, targets.get(target++));
            stack += 2;
        }

        il.add(new MethodInsnNode(invokeOpcode(impl), impl.getOwner(), impl.getName(),
                impl.getDesc(), impl.isInterface()));

        Type implReturn = isConstructorRef
                ? Type.getObjectType(impl.getOwner())
                : Type.getReturnType(impl.getDesc());
        Type samReturn = sam.getReturnType();
        if (samReturn.getSort() == Type.VOID) {
            if (implReturn.getSort() != Type.VOID) {
                il.add(new InsnNode(implReturn.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
            }
            il.add(new InsnNode(Opcodes.RETURN));
        } else {
            adapt(il, implReturn, samReturn);
            il.add(new InsnNode(samReturn.getOpcode(Opcodes.IRETURN)));
        }

        mn.maxStack = Math.max(stack + 4, 6);
        mn.maxLocals = local;
        return mn;
    }

    private static int invokeOpcode(Handle impl) {
        switch (impl.getTag()) {
            case Opcodes.H_INVOKESTATIC:
                return Opcodes.INVOKESTATIC;
            case Opcodes.H_INVOKEINTERFACE:
                return Opcodes.INVOKEINTERFACE;
            case Opcodes.H_INVOKESPECIAL:
            case Opcodes.H_NEWINVOKESPECIAL:
                return Opcodes.INVOKESPECIAL;
            default:
                return Opcodes.INVOKEVIRTUAL;
        }
    }

    /**
     * Converts a value of one type to another, the way the metafactory would.
     *
     * <p>Boxing, unboxing, primitive widening and reference narrowing are all
     * permitted between a functional interface's erased signature and the body
     * it is bound to, and a lambda over {@code Integer} calling a method taking
     * {@code int} is entirely ordinary.</p>
     */
    private static void adapt(InsnList il, Type from, Type to) {
        if (from.equals(to) || to.getSort() == Type.VOID) {
            return;
        }
        boolean fromPrimitive = isPrimitive(from);
        boolean toPrimitive = isPrimitive(to);

        if (fromPrimitive && toPrimitive) {
            widen(il, from, to);
            return;
        }
        if (fromPrimitive) {
            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, boxed(from), "valueOf",
                    "(" + from.getDescriptor() + ")L" + boxed(from) + ";", false));
            return;
        }
        if (toPrimitive) {
            // Unbox what actually arrived, then widen. Casting to the
            // destination's wrapper instead is wrong whenever the two differ:
            // `Function<Integer, Long> f = Long::valueOf` hands the SAM an
            // Integer and the implementation wants a long, and a CHECKCAST to
            // Long fails on an Integer that was never anything else.
            Type source = from.getSort() == Type.OBJECT && isBoxed(from)
                    ? unboxedType(from) : to;
            String box = boxed(source);
            il.add(new TypeInsnNode(Opcodes.CHECKCAST, box));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, box, unboxMethod(source),
                    "()" + source.getDescriptor(), false));
            widen(il, source, to);
            return;
        }
        if (to.getSort() == Type.ARRAY) {
            // An array destination needs the same narrowing as a plain object
            // one. `Consumer<String[]>` reaches `adapt` as Object -> [Ljava/
            // lang/String;, and gating on OBJECT alone left the erased argument
            // uncast: the synthesized accept(Object) forwarded any reference
            // straight to the interpreted lambda body, so a raw
            // `Consumer.accept("bad")` reached the lambda instead of throwing
            // ClassCastException. `Type.getInternalName()` on an array returns
            // its descriptor form, which is what CHECKCAST expects.
            il.add(new TypeInsnNode(Opcodes.CHECKCAST, to.getInternalName()));
            return;
        }
        if (!"java/lang/Object".equals(to.getInternalName())
                && to.getSort() == Type.OBJECT) {
            il.add(new TypeInsnNode(Opcodes.CHECKCAST, to.getInternalName()));
        }
    }

    /// Whether a reference type is one of the eight primitive wrappers.
    private static boolean isBoxed(Type t) {
        return unboxedTypeOrNull(t) != null;
    }

    /// The primitive a wrapper wraps.
    private static Type unboxedType(Type t) {
        Type p = unboxedTypeOrNull(t);
        return p == null ? t : p;
    }

    private static Type unboxedTypeOrNull(Type t) {
        String n = t.getInternalName();
        if ("java/lang/Integer".equals(n)) {
            return Type.INT_TYPE;
        }
        if ("java/lang/Long".equals(n)) {
            return Type.LONG_TYPE;
        }
        if ("java/lang/Short".equals(n)) {
            return Type.SHORT_TYPE;
        }
        if ("java/lang/Byte".equals(n)) {
            return Type.BYTE_TYPE;
        }
        if ("java/lang/Character".equals(n)) {
            return Type.CHAR_TYPE;
        }
        if ("java/lang/Boolean".equals(n)) {
            return Type.BOOLEAN_TYPE;
        }
        if ("java/lang/Float".equals(n)) {
            return Type.FLOAT_TYPE;
        }
        if ("java/lang/Double".equals(n)) {
            return Type.DOUBLE_TYPE;
        }
        return null;
    }

    private static void widen(InsnList il, Type from, Type to) {
        // byte, short, char and boolean are all int on the stack, so only the
        // four wide conversions actually emit anything.
        int f = from.getSort();
        int t = to.getSort();
        if (t == Type.LONG && f != Type.LONG) {
            il.add(new InsnNode(f == Type.FLOAT ? Opcodes.F2L : f == Type.DOUBLE ? Opcodes.D2L : Opcodes.I2L));
        } else if (t == Type.FLOAT && f != Type.FLOAT) {
            il.add(new InsnNode(f == Type.LONG ? Opcodes.L2F : f == Type.DOUBLE ? Opcodes.D2F : Opcodes.I2F));
        } else if (t == Type.DOUBLE && f != Type.DOUBLE) {
            il.add(new InsnNode(f == Type.LONG ? Opcodes.L2D : f == Type.FLOAT ? Opcodes.F2D : Opcodes.I2D));
        }
    }

    private static boolean isPrimitive(Type t) {
        int s = t.getSort();
        return s != Type.OBJECT && s != Type.ARRAY && s != Type.METHOD;
    }

    private static String boxed(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return "java/lang/Boolean";
            case Type.BYTE: return "java/lang/Byte";
            case Type.CHAR: return "java/lang/Character";
            case Type.SHORT: return "java/lang/Short";
            case Type.INT: return "java/lang/Integer";
            case Type.LONG: return "java/lang/Long";
            case Type.FLOAT: return "java/lang/Float";
            default: return "java/lang/Double";
        }
    }

    private static String unboxMethod(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return "booleanValue";
            case Type.BYTE: return "byteValue";
            case Type.CHAR: return "charValue";
            case Type.SHORT: return "shortValue";
            case Type.INT: return "intValue";
            case Type.LONG: return "longValue";
            case Type.FLOAT: return "floatValue";
            default: return "doubleValue";
        }
    }
}
