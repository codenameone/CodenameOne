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

import com.codename1.art.ArtDocument;
import com.codename1.art.GroupNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.TextNode;
import com.codename1.ui.geom.GeneralPath;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/// Layer names and text are user input: keywords, digits, duplicates, comment terminators,
/// quotes, backslashes and non-ASCII must all come out as source that compiles.
class HostileNamesTest {
    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    private static GroupNode button(String name, String label, double y) {
        GroupNode g = new GroupNode();
        g.setName(name);
        GeneralPath p = new GeneralPath();
        p.moveTo(20, y);
        p.lineTo(300, y);
        p.lineTo(300, y + 44);
        p.lineTo(20, y + 44);
        p.closePath();
        ShapeNode bg = new ShapeNode(p);
        bg.getFills().add(new SolidPaint(0xff2563eb));
        g.getChildren().add(bg);
        TextNode t = new TextNode(label, 16, 0xffffffff);
        t.setName(name);
        t.setAlign(TextNode.ALIGN_CENTER);
        t.setPosition(160, y + 28);
        g.getChildren().add(t);
        return g;
    }

    @Test
    void hostileNamesCompile() throws Exception {
        ArtDocument doc = new ArtDocument(320, 640);
        GroupNode screen = new GroupNode();
        screen.setName("class");
        screen.setFrame(0, 0, 320, 640, true);
        String[] names = {"class", "1st button", "class", "\u00dcbersicht */ /* \\u0041", "new", "a\"b\\c", "",
            "\u65e5\u672c\u8a9e"};
        String[] labels = {"Sign \"in\"", "C:\\path\\u0041", "line one\r\nline two", "\u00e9t\u00e9 \u2192", "*/ end",
            "\\", "tab\there", "\u65e5\u672c"};
        for (int i = 0; i < names.length; i++) {
            screen.getChildren().add(button(names[i], labels[i], 20 + i * 60));
        }
        doc.getRoot().getChildren().add(screen);
        ImportSession s = new ImportSession(doc, "hostile \"*/\".sketch");
        s.className = "Hostile";
        Pipeline.run(s);
        GeneratedCompiles.check("hostile names", s.getCode());
        Preview p = Preview.build(s, s.primary().width / s.getEffectiveScale());
        org.junit.jupiter.api.Assertions.assertNull(p.cssError);
    }
}
