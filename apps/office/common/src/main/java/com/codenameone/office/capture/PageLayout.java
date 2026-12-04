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
package com.codenameone.office.capture;

import com.codename1.ai.vision.TextRecognitionResult;
import com.codename1.ai.vision.VisionRect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// Rebuilds a page's structure from where its words sit: lines, paragraphs, and the
/// rows and columns of a table. The recognizer finds the words; this decides what they
/// form, by geometry alone, so it is the same on every platform and fully testable.
public final class PageLayout {
    /// How far apart two words of one line may be, in line heights, before they are
    /// read as two table cells.
    private static final float CELL_GAP = 1.2f;
    /// The space between two lines, in line heights, that starts a new paragraph.
    private static final float PARAGRAPH_GAP = 0.6f;

    private PageLayout() {
    }

    /// Groups words into lines, top to bottom, each left to right. A word joins a line
    /// when its vertical middle falls within half a height of the line's.
    ///
    /// #### Parameters
    ///
    /// - `words`: the words, in any order
    ///
    /// #### Returns
    ///
    /// the lines
    public static List<List<WordBox>> lines(List<WordBox> words) {
        List<WordBox> sorted = new ArrayList<WordBox>(words);
        Collections.sort(sorted, (a, b) -> Float.compare(a.middle(), b.middle()));
        List<List<WordBox>> lines = new ArrayList<List<WordBox>>();
        List<WordBox> current = null;
        float middle = 0;
        float height = 0;
        for (WordBox w : sorted) {
            if (w.text == null || w.text.length() == 0) {
                continue;
            }
            if (current != null && Math.abs(w.middle() - middle) <= Math.max(height, w.height) / 2) {
                current.add(w);
                middle = (middle * (current.size() - 1) + w.middle()) / current.size();
                height = Math.max(height, w.height);
            } else {
                current = new ArrayList<WordBox>();
                current.add(w);
                lines.add(current);
                middle = w.middle();
                height = w.height;
            }
        }
        for (List<WordBox> l : lines) {
            Collections.sort(l, (a, b) -> Float.compare(a.x, b.x));
        }
        return lines;
    }

    /// Reads the words as running text: lines join into paragraphs, a paragraph ends at
    /// a gap between lines taller than a fraction of a line, and a word broken by a
    /// hyphen at a line's end is joined again.
    ///
    /// #### Parameters
    ///
    /// - `words`: the words
    ///
    /// #### Returns
    ///
    /// the paragraphs' text
    public static List<String> paragraphs(List<WordBox> words) {
        List<List<WordBox>> lines = lines(words);
        List<String> out = new ArrayList<String>();
        float h = medianHeight(lines);
        StringBuilder para = new StringBuilder();
        float lastBottom = 0;
        for (List<WordBox> line : lines) {
            float top = top(line);
            if (para.length() > 0 && top - lastBottom > h * PARAGRAPH_GAP) {
                out.add(para.toString());
                para.setLength(0);
            }
            String text = text(line, 0, line.size());
            if (para.length() > 0) {
                if (para.charAt(para.length() - 1) == '-' && para.length() > 1
                        && isLetter(para.charAt(para.length() - 2))) {
                    para.setLength(para.length() - 1);
                } else {
                    para.append(' ');
                }
            }
            para.append(text);
            lastBottom = bottom(line);
        }
        if (para.length() > 0) {
            out.add(para.toString());
        }
        return out;
    }

    /// Reads the words as a table. Within a line, a gap wider than a line height splits
    /// cells; the cells' horizontal extents, merged across every line, give the
    /// columns, so a short cell still lands under its heading.
    ///
    /// #### Parameters
    ///
    /// - `words`: the words
    ///
    /// #### Returns
    ///
    /// one list per row, each as wide as the widest row, empty where a row has no cell
    public static List<List<String>> table(List<WordBox> words) {
        List<List<WordBox>> lines = lines(words);
        float h = medianHeight(lines);
        // each cell is {row, left, right} with its text kept alongside
        List<float[]> cells = new ArrayList<float[]>();
        List<String> texts = new ArrayList<String>();
        for (int r = 0; r < lines.size(); r++) {
            List<WordBox> line = lines.get(r);
            int start = 0;
            for (int i = 1; i <= line.size(); i++) {
                if (i == line.size() || line.get(i).x - line.get(i - 1).right() > h * CELL_GAP) {
                    cells.add(new float[] {r, line.get(start).x, line.get(i - 1).right()});
                    texts.add(text(line, start, i));
                    start = i;
                }
            }
        }
        List<float[]> bands = new ArrayList<float[]>();
        for (float[] c : cells) {
            bands.add(new float[] {c[1], c[2]});
        }
        Collections.sort(bands, (a, b) -> Float.compare(a[0], b[0]));
        List<float[]> merged = new ArrayList<float[]>();
        for (float[] b : bands) {
            float[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && b[0] <= last[1]) {
                last[1] = Math.max(last[1], b[1]);
            } else {
                merged.add(new float[] {b[0], b[1]});
            }
        }
        List<List<String>> out = new ArrayList<List<String>>();
        for (int r = 0; r < lines.size(); r++) { // NOPMD ForLoopCanBeForeach - one empty row per line
            List<String> row = new ArrayList<String>();
            for (int c = 0; c < merged.size(); c++) { // NOPMD ForLoopCanBeForeach - one blank per column
                row.add("");
            }
            out.add(row);
        }
        for (int i = 0; i < cells.size(); i++) {
            float[] c = cells.get(i);
            int col = 0;
            while (col < merged.size() - 1 && c[1] > merged.get(col)[1]) {
                col++;
            }
            List<String> row = out.get((int) c[0]);
            String had = row.get(col);
            row.set(col, had.length() == 0 ? texts.get(i) : had + " " + texts.get(i));
        }
        return out;
    }

    /// The lines' text, top to bottom, for parsers that read line by line.
    ///
    /// #### Parameters
    ///
    /// - `words`: the words
    ///
    /// #### Returns
    ///
    /// one string per line
    public static List<String> lineTexts(List<WordBox> words) {
        List<String> out = new ArrayList<String>();
        for (List<WordBox> l : lines(words)) {
            out.add(text(l, 0, l.size()));
        }
        return out;
    }

    /// Turns what the platform recognizer returned into words. A block may hold
    /// several lines and words with one box for all of them; its box is divided
    /// evenly between its lines and, along a line, by character count, which is what
    /// the geometry steps need to tell lines and columns apart.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the recognizer's blocks
    ///
    /// #### Returns
    ///
    /// the words
    public static List<WordBox> fromBlocks(TextRecognitionResult.TextBlock[] blocks) {
        List<WordBox> out = new ArrayList<WordBox>();
        if (blocks == null) {
            return out;
        }
        for (TextRecognitionResult.TextBlock b : blocks) {
            VisionRect r = b.getBounds();
            String text = b.getText();
            if (r == null || text == null) {
                continue;
            }
            List<String> rows = pieces(text, '\n');
            float lineHeight = r.getHeight() / Math.max(1, rows.size());
            for (int i = 0; i < rows.size(); i++) {
                String row = rows.get(i);
                float y = r.getY() + i * lineHeight;
                float perChar = r.getWidth() / Math.max(1, row.length());
                int start = -1;
                for (int c = 0; c <= row.length(); c++) {
                    boolean space = c == row.length() || row.charAt(c) == ' ' || row.charAt(c) == '\t';
                    if (!space && start < 0) {
                        start = c;
                    } else if (space && start >= 0) {
                        out.add(new WordBox(row.substring(start, c), r.getX() + start * perChar, y,
                                (c - start) * perChar, lineHeight));
                        start = -1;
                    }
                }
            }
        }
        return out;
    }

    private static List<String> pieces(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == sep) {
                String p = s.substring(start, i).trim();
                if (p.length() > 0) {
                    out.add(p);
                }
                start = i + 1;
            }
        }
        return out;
    }

    private static String text(List<WordBox> line, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (b.length() > 0) {
                b.append(' ');
            }
            b.append(line.get(i).text);
        }
        return b.toString();
    }

    private static float top(List<WordBox> line) {
        float t = Float.MAX_VALUE;
        for (WordBox w : line) {
            t = Math.min(t, w.y);
        }
        return t;
    }

    private static float bottom(List<WordBox> line) {
        float b = -Float.MAX_VALUE;
        for (WordBox w : line) {
            b = Math.max(b, w.y + w.height);
        }
        return b;
    }

    private static float medianHeight(List<List<WordBox>> lines) {
        List<Float> hs = new ArrayList<Float>();
        for (List<WordBox> l : lines) {
            for (WordBox w : l) {
                hs.add(w.height);
            }
        }
        if (hs.isEmpty()) {
            return 1;
        }
        Collections.sort(hs);
        return hs.get(hs.size() / 2);
    }

    private static boolean isLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }
}
