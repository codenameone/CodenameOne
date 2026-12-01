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
package com.codename1.tools.codemodel;

import java.util.ArrayDeque;
import java.util.Deque;

/// Computes how far a branch's changes reach: every method that calls a changed one,
/// directly or through a chain of callers, gets the length of the shortest such chain
/// as its `impact` (0 for a changed method itself).
///
/// A call through a supertype reaches an override at run time, so a changed method's
/// impact also flows to the callers of every method it overrides. A type's impact is
/// the nearest of its methods'.
final class Impact {
    /// Callers further than this are not marked: past a few hops nearly everything is
    /// reachable in a framework-sized tree and the mark stops meaning anything.
    static final int DEFAULT_DEPTH = 4;

    private Impact() {
    }

    static void compute(CodeModel model, int maxDepth) {
        Deque<CodeModel.Method> queue = new ArrayDeque<CodeModel.Method>();
        for (CodeModel.Method m : model.methods) {
            if (m.change != null) {
                m.impact = 0;
                queue.add(m);
            }
        }
        while (!queue.isEmpty()) {
            CodeModel.Method m = queue.poll();
            if (m.impact >= maxDepth) {
                continue;
            }
            int next = m.impact + 1;
            for (CodeModel.Method caller : m.callers) {
                reach(caller, next, queue);
            }
            for (CodeModel.Method over : m.overrides) {
                for (CodeModel.Method caller : over.callers) {
                    reach(caller, next, queue);
                }
            }
        }
        for (CodeModel.Method m : model.methods) {
            if (m.impact >= 0 && (m.owner.impact < 0 || m.impact < m.owner.impact)) {
                m.owner.impact = m.impact;
            }
        }
        for (CodeModel.Type t : model.types) {
            if (t.change != null) {
                t.impact = 0;
            }
        }
    }

    private static void reach(CodeModel.Method m, int distance, Deque<CodeModel.Method> queue) {
        if (m.impact < 0 || distance < m.impact) {
            m.impact = distance;
            queue.add(m);
        }
    }
}
