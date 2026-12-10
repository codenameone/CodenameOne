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
package com.codename1.presentation;

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.LayoutPage;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;

/// The text of a shape laid out in its box: the word processing layout, where its first line
/// starts, and how much it was shrunk to fit.
///
/// `SlideRenderer` paints from this, and a `SlideView` editing the text in place uses it to
/// put its editor exactly over the painted words.
public final class TextBoxLayout {
    /// The layout, in points, of a page as wide as the box less nothing (the insets are the
    /// page margins); multiply by `shrink` to get box points.
    public final DocumentLayout layout;

    /// Where the layout's top is in the box, in box points: the anchor's offset.
    public final float offsetY;

    /// Where the layout's left is in the box, in box points: negative when a `FIT_GROW`
    /// frame grew about its centre to hold its widest word, 0 otherwise.
    public final float offsetX;

    /// The factor the text is drawn at, 1 unless the frame shrinks text to fit.
    public final float shrink;

    /// The height the text uses in box points, insets included.
    public final float usedHeight;

    private TextBoxLayout(DocumentLayout layout, float offsetX, float offsetY, float shrink,
            float usedHeight) {
        this.layout = layout;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.shrink = shrink;
        this.usedHeight = usedHeight;
    }

    /// Lays a frame out in a box.
    ///
    /// #### Parameters
    ///
    /// - `frame`: the text
    ///
    /// - `width`: the box width in points
    ///
    /// - `height`: the box height in points
    ///
    /// - `measurer`: measures text; the painter must use the same kind
    ///
    /// #### Returns
    ///
    /// the layout
    public static TextBoxLayout of(TextFrame frame, float width, float height,
            Measurer measurer) {
        float shrink = 1;
        float grow = 0;
        if (TextFrame.FIT_GROW.equals(frame.autofit) && frame.wrap && frame.columns == 1) {
            grow = Math.max(0, widestWord(frame, measurer) + frame.left + frame.right - width);
            width += grow;
        }
        DocumentLayout l = new DocumentLayout(frame.toDocument(width, height), measurer);
        float used = used(l, frame);
        if (TextFrame.FIT_SHRINK.equals(frame.autofit) && used > height && used > 0) {
            // Keynote and PowerPoint show the largest factor that fits, so it is searched for:
            // text that wraps less as it narrows fits at more than the proportional guess
            // the proportional guess is not even a floor in columns, where the overflow at full
            // size is measured in narrow columns: step down until it fits
            float high = 1;
            float low = Math.max(0.25f, height / used);
            DocumentLayout fit = new DocumentLayout(frame.toDocument(width / low, height / low), measurer);
            float fitUsed = used(fit, frame);
            while (fitUsed * low > height && low > 0.25f) {
                high = low;
                low = Math.max(0.25f, low * 0.8f);
                fit = new DocumentLayout(frame.toDocument(width / low, height / low), measurer);
                fitUsed = used(fit, frame);
            }
            for (int i = 0; i < 7 && high - low > 0.005f; i++) {
                float mid = (low + high) / 2;
                DocumentLayout m = new DocumentLayout(frame.toDocument(width / mid, height / mid), measurer);
                float u = used(m, frame);
                if (u * mid <= height) {
                    low = mid;
                    fit = m;
                    fitUsed = u;
                } else {
                    high = mid;
                }
            }
            shrink = low;
            l = fit;
            used = fitUsed;
        }
        float u = used * shrink;
        float off = 0;
        if (u < height) {
            if (TextFrame.MIDDLE.equals(frame.anchor)) {
                off = (height - u) / 2;
            } else if (TextFrame.BOTTOM.equals(frame.anchor)) {
                off = height - u;
            }
        }
        return new TextBoxLayout(l, -grow / 2, off, shrink, u);
    }

    /// The width of the widest run of text between two spaces in a frame's paragraphs; a
    /// word may change style part way and is measured run by run.
    static float widestWord(TextFrame frame, Measurer m) {
        float widest = 0;
        for (Block b : frame.blocks) {
            if (!(b instanceof Paragraph)) {
                continue;
            }
            RichText t = ((Paragraph) b).text;
            float word = 0;
            for (int r = 0; r < t.runCount(); r++) {
                String s = t.runText(r);
                TextStyle st = t.runStyle(r);
                if (s == null || st == null) {
                    word = 0;
                    continue;
                }
                int start = 0;
                for (int i = 0; i <= s.length(); i++) {
                    boolean gap = i < s.length() && isGap(s.charAt(i));
                    if (gap || i == s.length()) {
                        if (i > start) {
                            word += m.width(s.substring(start, i), st);
                            widest = Math.max(widest, word);
                        }
                        if (gap) {
                            word = 0;
                        }
                        start = i + 1;
                    }
                }
            }
        }
        return widest;
    }

    private static boolean isGap(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u2028';
    }

    private static float used(DocumentLayout l, TextFrame frame) {
        float bottom = frame.top;
        if (l.getPageCount() > 0) {
            LayoutPage p = l.getPage(0);
            for (LayoutItem it : p.getItems()) {
                bottom = Math.max(bottom, it.y + it.height);
            }
        }
        // text a multi-column box's last column could not hold went to a further page: count
        // it as running on below the box, so shrink-to-fit still sees it does not fit
        for (int i = 1; i < l.getPageCount(); i++) {
            float more = 0;
            for (LayoutItem it : l.getPage(i).getItems()) {
                more = Math.max(more, it.y + it.height - frame.top);
            }
            bottom += more;
        }
        return bottom + frame.bottom;
    }
}
