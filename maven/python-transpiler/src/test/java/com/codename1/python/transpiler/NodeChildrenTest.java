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
package com.codename1.python.transpiler;

import com.codename1.python.transpiler.ast.Node;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `Node.children` and `Node.structure` are written per class so the
/// transpiler needs no reflection on a device. This holds each override to
/// the fields the JVM reports: every field is set to a distinct value, and
/// the two lists must hold exactly those values, in declaration order. A field
/// added to a node without updating its overrides fails here.
class NodeChildrenTest {

    @Test
    void overridesMatchDeclaredFields() throws Exception {
        int checked = 0;
        for (Class<?> c : Node.class.getDeclaredClasses()) {
            if (!Node.class.isAssignableFrom(c) || Modifier.isAbstract(c.getModifiers())) {
                continue;
            }
            Node n = (Node) allocate(c);
            List<Object> children = new ArrayList<Object>();
            List<Object> structure = new ArrayList<Object>();
            int seed = 1;
            for (Class<?> k = c; k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    f.setAccessible(true);
                    Object v = sample(f.getType(), seed++);
                    if (v == null) {
                        continue;
                    }
                    f.set(n, v);
                    boolean child = Node.class.isAssignableFrom(f.getType()) || List.class.isAssignableFrom(f.getType());
                    if (child) {
                        children.add(v);
                    }
                    if (!"line".equals(f.getName()) && !"col".equals(f.getName())
                            && (child || f.getType().isPrimitive() || f.getType() == String.class || f.getType().isEnum())) {
                        structure.add(v);
                    }
                }
            }
            List<Object> gotChildren = new ArrayList<Object>();
            n.children(gotChildren);
            assertSameValues(c + ".children", children, gotChildren);
            List<Object> gotStructure = new ArrayList<Object>();
            n.structure(gotStructure);
            assertEquals(structure, gotStructure, c + ".structure");
            checked++;
        }
        assertTrue(checked > 40, "found only " + checked + " node classes");
    }

    private static void assertSameValues(String what, List<Object> want, List<Object> got) {
        assertEquals(want.size(), got.size(), what + ": " + got);
        for (int i = 0; i < want.size(); i++) {
            assertSame(want.get(i), got.get(i), what + "[" + i + "]");
        }
    }

    /// A value of type `t` distinct from every other the test makes, or null
    /// for a type the overrides never read (a `Scope`).
    private static Object sample(Class<?> t, int seed) throws Exception {
        if (t == int.class) {
            return Integer.valueOf(seed);
        }
        if (t == boolean.class) {
            return Boolean.valueOf(seed % 2 == 0);
        }
        if (t == char.class) {
            return Character.valueOf((char) ('a' + seed));
        }
        if (t == String.class) {
            return "s" + seed;
        }
        if (t.isEnum()) {
            Object[] values = t.getEnumConstants();
            return values[seed % values.length];
        }
        if (List.class.isAssignableFrom(t)) {
            List<Object> l = new ArrayList<Object>();
            l.add("marker" + seed);
            return l;
        }
        if (Node.class.isAssignableFrom(t)) {
            for (Class<?> c : Node.class.getDeclaredClasses()) {
                if (t.isAssignableFrom(c) && !Modifier.isAbstract(c.getModifiers())) {
                    return allocate(c);
                }
            }
            throw new IllegalStateException("no concrete node for " + t);
        }
        return null;
    }

    private static Object allocate(Class<?> c) throws Exception {
        Field f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        return unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, c);
    }
}
