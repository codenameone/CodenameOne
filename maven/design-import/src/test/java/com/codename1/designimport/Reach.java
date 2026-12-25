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
package com.codename1.designimport;

import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Asserts that all of a screen's words are seen, or scrolled to, on a phone much lower than the
/// design, on the design's own and on a taller one.
final class Reach {
    private Reach() {
    }

    static void everything(ImportSession session) throws Exception {
        List<String> lost = new ArrayList<String>();
        CN.callSeriallyAndWait(() -> {
            for (int height : new int[]{600, 844, 950}) {
                Preview p = Preview.build(session, 390);
                double dp = Fidelity.dpPixels();
                p.snapshot((int) Math.round(390 * dp), (int) Math.round(height * dp));
                List<Component> all = new ArrayList<Component>();
                words(p.root, all);
                for (Component c : all) {
                    if (!reached(c, p.root, dp)) {
                        lost.add(said(c) + " at " + height);
                    }
                }
                if (all.isEmpty()) {
                    lost.add("no words at " + height);
                }
            }
        });
        assertEquals(new ArrayList<String>(), lost, "out of reach");
    }

    private static boolean reached(Component c, Container root, double dp) {
        if (c instanceof SpanLabel && c.getHeight() < c.getPreferredH() - 3 * dp) {
            return false;
        }
        int top = c.getAbsoluteY();
        int bottom = top + c.getHeight();
        for (Container k = c.getParent(); k != null; k = k.getParent()) {
            int from = k.getAbsoluteY();
            int to = from + k.getHeight();
            if (top < from - 2 || bottom > to + 2) {
                if (!k.isScrollableY()) {
                    return false;
                }
                top = from;
                bottom = from;
            }
            if (k == root) {
                break;
            }
        }
        return true;
    }

    private static void words(Component c, List<Component> out) {
        String said = said(c);
        if (said != null && said.length() > 0) {
            out.add(c);
        } else if (c instanceof Container) {
            for (Component k : (Container) c) {
                words(k, out);
            }
        }
    }

    private static String said(Component c) {
        return c instanceof SpanLabel ? ((SpanLabel) c).getText() : c instanceof Label ? ((Label) c).getText() : null;
    }
}
