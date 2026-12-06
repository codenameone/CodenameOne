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
package com.codenameone.office.edit;

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import java.util.ArrayList;
import java.util.List;

/// Formatting commands of the word processor, shared by its toolbar and the Format menu.
public final class DocFormat {
    /// The paragraph styles offered, by style name.
    private static final String[] STYLES = {"Normal", "Title", "Heading1", "Heading2", "Heading3", "Quote", "Code"};
    /// The names the styles are shown as.
    private static final String[] STYLE_LABELS = {"Normal text", "Title", "Heading 1", "Heading 2", "Heading 3",
        "Quote", "Code"};

    /// The number of paragraph styles offered.
    ///
    /// #### Returns
    ///
    /// the count
    public static int styleCount() {
        return STYLES.length;
    }

    /// The name a style is shown as.
    ///
    /// #### Parameters
    ///
    /// - `i`: the style's index
    ///
    /// #### Returns
    ///
    /// its label
    public static String styleLabel(int i) {
        return STYLE_LABELS[i];
    }

    /// The names every style is shown as, in order.
    ///
    /// #### Returns
    ///
    /// a copy
    public static String[] styleLabels() {
        String[] out = new String[STYLE_LABELS.length];
        System.arraycopy(STYLE_LABELS, 0, out, 0, out.length);
        return out;
    }

    /// A character attribute.
    public static final int BOLD = 0;
    /// A character attribute.
    public static final int ITALIC = 1;
    /// A character attribute.
    public static final int UNDERLINE = 2;
    /// A character attribute.
    public static final int STRIKE = 3;

    private DocFormat() {
    }

    /// Whether the text at the caret has an attribute.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `attribute`: `BOLD`, `ITALIC`, `UNDERLINE` or `STRIKE`
    ///
    /// #### Returns
    ///
    /// true when it has
    public static boolean has(DocumentView view, int attribute) {
        TextStyle s = caretStyle(view);
        if (s == null) {
            return false;
        }
        switch (attribute) {
            case BOLD:
                return s.bold;
            case ITALIC:
                return s.italic;
            case UNDERLINE:
                return s.underline;
            default:
                return s.strike;
        }
    }

    /// Turns an attribute on for the selection, or for what is typed next, when the caret
    /// does not have it, and off when it does.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `attribute`: `BOLD`, `ITALIC`, `UNDERLINE` or `STRIKE`
    public static void toggle(DocumentView view, final int attribute) {
        final boolean on = !has(view, attribute);
        view.formatSelection(style -> {
            switch (attribute) {
                case BOLD:
                    return style.withBold(on);
                case ITALIC:
                    return style.withItalic(on);
                case UNDERLINE:
                    return style.withUnderline(on);
                default:
                    return style.withStrike(on);
            }
        });
    }

    /// The paragraph style at the caret.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    ///
    /// #### Returns
    ///
    /// its index in `STYLES`, 0 for a style not offered
    public static int styleIndex(DocumentView view) {
        Paragraph p = view.getParagraphAtCaret();
        if (p != null) {
            for (int i = 0; i < STYLES.length; i++) {
                if (STYLES[i].equals(p.style)) {
                    return i;
                }
            }
        }
        return 0;
    }

    /// Gives the selected paragraphs a style.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `index`: the style's index in `STYLES`
    public static void setStyle(DocumentView view, int index) {
        final String style = STYLES[index];
        view.formatParagraphs(p -> p.withStyle(style));
    }

    /// The alignment at the caret.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    ///
    /// #### Returns
    ///
    /// one of `Paragraph.LEFT`, `CENTER`, `RIGHT` and `JUSTIFY`
    public static String align(DocumentView view) {
        Paragraph p = view.getParagraphAtCaret();
        return p == null || p.align == null || p.align.length() == 0 ? Paragraph.LEFT : p.align;
    }

    /// Aligns the selected paragraphs.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `align`: one of `Paragraph.LEFT`, `CENTER`, `RIGHT` and `JUSTIFY`
    public static void setAlign(DocumentView view, final String align) {
        view.formatParagraphs(p -> p.withAlign(align));
    }

    /// Whether the paragraph at the caret is in a list of a kind.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `kind`: `Paragraph.BULLET` or `Paragraph.NUMBERED`
    ///
    /// #### Returns
    ///
    /// true when it is
    public static boolean inList(DocumentView view, String kind) {
        Paragraph p = view.getParagraphAtCaret();
        return p != null && kind.equals(p.list);
    }

    /// Puts the selected paragraphs in a list of a kind, or takes them out of it when the
    /// paragraph at the caret is already in one.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `kind`: `Paragraph.BULLET` or `Paragraph.NUMBERED`
    public static void toggleList(DocumentView view, final String kind) {
        final boolean off = inList(view, kind);
        view.formatParagraphs(p -> p.withList(off ? Paragraph.NO_LIST : kind, 0));
    }

    /// Counts the words of a document.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document
    ///
    /// #### Returns
    ///
    /// the number of words
    public static int words(DocumentModel model) {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < model.size(); i++) {
            blocks.add(model.getBlock(i));
        }
        return words(blocks);
    }

    /// Counts the words of blocks the way Word does: the text of every paragraph, those
    /// inside table cells too, and the text of every text box or shape anchored in them.
    /// Counting top-level paragraphs alone said "1 word" for a document laid out in tables.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the blocks
    ///
    /// #### Returns
    ///
    /// the number of words
    public static int words(List<Block> blocks) {
        List<Paragraph> paragraphs = new ArrayList<Paragraph>();
        DocWalk.collect(blocks, paragraphs);
        int n = 0;
        for (Paragraph p : paragraphs) {
            n += words(p.text.plainText());
            RichText t = p.text;
            for (int c = 0; c < t.length(); c++) {
                Inline o = t.objectAt(c);
                if (o instanceof Picture && ((Picture) o).shape != null) {
                    n += words(((Picture) o).shape.text);
                }
            }
        }
        return n;
    }

    /// Counts the words of a text: runs of characters that are not spaces.
    ///
    /// #### Parameters
    ///
    /// - `t`: the text
    ///
    /// #### Returns
    ///
    /// the number of words
    public static int words(String t) {
        int n = 0;
        boolean in = false;
        for (int c = 0; c < t.length(); c++) {
            char ch = t.charAt(c);
            boolean letter = ch > ' ' && ch != '\u00a0' && ch != '\ufffc';
            if (letter && !in) {
                n++;
            }
            in = letter;
        }
        return n;
    }

    /// The style text typed at the caret takes, or the default style while there is no caret.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    ///
    /// #### Returns
    ///
    /// the style, never null
    static TextStyle caretStyle(DocumentView view) {
        TextStyle s = view.getStyleAtCaret();
        return s == null ? TextStyle.DEFAULT : s;
    }
}
