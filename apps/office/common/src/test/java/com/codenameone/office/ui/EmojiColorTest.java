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
package com.codenameone.office.ui;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.RichTextDocuments;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Emoji in a document draw in colour, as Pages and Word draw them.
///
/// The characters here are ones a text font also has a black glyph for: the
/// heart and the sun with `U+FE0F`, and the star, which is an emoji by default.
/// The simulator drew all of them black, from the text font.
@CodenameOneTest
public class EmojiColorTest {
    private static final String[] EMOJI = {"\u2764\ufe0f", "\u2600\ufe0f", "\u2b50"};

    /// Pixels that are clearly coloured, not grey.
    private static int chromatic(int[] px) {
        int n = 0;
        for (int p : px) {
            int r = (p >> 16) & 255;
            int g = (p >> 8) & 255;
            int b = p & 255;
            if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 60) {
                n++;
            }
        }
        return n;
    }

    /// Whether this JDK and host draw the heart in colour at all, asked of Java2D
    /// directly so the answer does not depend on the code under test.
    private static boolean hostDrawsColorEmoji() {
        String[] families = {"Apple Color Emoji", "Segoe UI Emoji", "Noto Color Emoji"};
        for (String family : families) {
            Font f = new Font(family, Font.PLAIN, 32);
            if (!family.equals(f.getFamily())) {
                continue;
            }
            BufferedImage img = new BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 48, 48);
            g.setColor(Color.BLACK);
            g.setFont(f);
            g.drawString("\u2764\ufe0f", 4, 40);
            g.dispose();
            if (chromatic(img.getRGB(0, 0, 48, 48, null, 0, 48)) > 20) {
                return true;
            }
        }
        return false;
    }

    private static int paintDocument(String text) {
        DocumentView v = new DocumentView(RichTextDocuments.fromHtml("<p>" + text + "</p>"));
        Form form = new Form(new BorderLayout());
        form.add(BorderLayout.CENTER, v);
        form.setWidth(800);
        form.setHeight(300);
        form.layoutContainer();
        v.setWidth(800);
        v.setHeight(300);
        Image img = Image.createImage(800, 300, 0xffffffff);
        v.paintComponent(img.getGraphics(), true);
        return chromatic(img.getRGB());
    }

    @Test
    public void documentEmojiDrawInColour() {
        assumeTrue(hostDrawsColorEmoji(), "this JDK draws no colour emoji font");
        StringBuilder text = new StringBuilder();
        for (String e : EMOJI) {
            text.append("word ").append(e).append(' ');
        }
        // the page chrome is coloured too: count only what the emoji add to it
        int added = paintDocument(text.toString()) - paintDocument("word word word");
        assertTrue(added > 100, "emoji drew " + added + " coloured pixels; black glyphs draw none");
    }

    @Test
    public void drawStringDrawsEachEmojiInColour() {
        assumeTrue(hostDrawsColorEmoji(), "this JDK draws no colour emoji font");
        for (String e : EMOJI) {
            Image img = Image.createImage(80, 60, 0xffffffff);
            com.codename1.ui.Graphics g = img.getGraphics();
            g.setColor(0);
            g.setFont(com.codename1.ui.Font.createSystemFont(com.codename1.ui.Font.FACE_SYSTEM,
                    com.codename1.ui.Font.STYLE_PLAIN, com.codename1.ui.Font.SIZE_LARGE));
            g.drawString(e, 5, 5);
            int n = chromatic(img.getRGB());
            assertTrue(n > 20, "U+" + Integer.toHexString(e.codePointAt(0)) + " drew " + n
                    + " coloured pixels");
        }
    }
}
