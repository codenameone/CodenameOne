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

import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.tree.AbstractInsnNode;
import com.codename1.tools.translator.classfile.tree.InsnList;
import com.codename1.tools.translator.classfile.tree.InsnNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/// InsnList.addFirst, which the bundle writer uses to prepend the generated
/// bootstraps. The list caches an index array, so a prepend that forgot to
/// drop it would hand out stale indexes and positions.
class InsnListAddFirstTest {

    @Test
    void prependToAnEmptyList() {
        InsnList list = new InsnList();
        InsnNode n = new InsnNode(Opcodes.NOP);
        list.addFirst(n);
        assertEquals(1, list.size());
        assertSame(n, list.getFirst());
        assertSame(n, list.getLast());
        assertNull(n.getPrevious());
        assertNull(n.getNext());
    }

    @Test
    void prependKeepsLinksSizeAndIndexes() {
        InsnList list = new InsnList();
        InsnNode ret = new InsnNode(Opcodes.RETURN);
        list.add(ret);
        assertSame(ret, list.get(0)); // builds the index cache
        InsnNode pop = new InsnNode(Opcodes.POP);
        InsnNode dup = new InsnNode(Opcodes.DUP);
        list.addFirst(pop);
        list.addFirst(dup);
        assertEquals(3, list.size());
        assertSame(dup, list.get(0));
        assertSame(pop, list.get(1));
        assertSame(ret, list.get(2));
        assertEquals(2, list.indexOf(ret));
        assertSame(ret, list.getLast());
        assertSame(pop, ret.getPrevious());
        assertSame(dup, pop.getPrevious());
        assertNull(dup.getPrevious());
        AbstractInsnNode[] all = list.toArray();
        assertEquals(3, all.length);
        assertSame(dup, all[0]);
    }

    @Test
    void appendAfterPrependStillWorks() {
        InsnList list = new InsnList();
        InsnNode a = new InsnNode(Opcodes.NOP);
        InsnNode b = new InsnNode(Opcodes.RETURN);
        list.addFirst(a);
        list.add(b);
        assertSame(b, a.getNext());
        assertSame(a, b.getPrevious());
        assertSame(b, list.getLast());
        InsnNode c = new InsnNode(Opcodes.POP);
        list.set(a, c);
        assertSame(c, list.getFirst());
        assertSame(c, list.get(0));
        assertEquals(2, list.size());
    }
}
