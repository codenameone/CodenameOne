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
package com.codename1.codevisualizer;

import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.editor.LanguageDef;
import com.codename1.ui.editor.SyntaxHighlightResult;
import com.codename1.ui.editor.SyntaxToken;
import com.codename1.ui.editor.ThemePalette;
import com.codename1.ui.editor.Tokenizer;
import com.codename1.ui.geom.Dimension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A unified diff of one file, painted the way a code review shows it: removed lines on
/// red with a `-`, added lines on green with a `+`, both line numbers in the gutter, and
/// long unchanged stretches folded into a row that opens when tapped.
///
/// It paints only the rows in view, so a file of thousands of lines scrolls freely. The
/// syntax colors come from the core editor's own tokenizer.
final class DiffView extends Component {
    /// Unchanged lines kept on each side of a change before the rest is folded.
    static final int CONTEXT = 4;

    /// Told about a tap on a line that exists in the new file.
    interface LineListener {
        void lineTapped(int newLine);
    }

    private static final class Line {
        final char kind;
        final int oldNo;
        final int newNo;
        final String text;
        List<SyntaxToken> tokens;

        Line(char kind, int oldNo, int newNo, String text) {
            this.kind = kind;
            this.oldNo = oldNo;
            this.newNo = newNo;
            this.text = text;
        }
    }

    /// One painted row: a line, or a fold standing for `lines[from..to)`.
    private static final class Row {
        final Line line;
        final int from;
        final int to;

        Row(Line line) {
            this.line = line;
            this.from = -1;
            this.to = -1;
        }

        Row(int from, int to) {
            this.line = null;
            this.from = from;
            this.to = to;
        }
    }

    private final List<Line> lines = new ArrayList<Line>();
    private final List<Row> rows = new ArrayList<Row>();
    private final boolean[] open;
    private final Tokenizer tokenizer;
    private final ThemePalette palette;
    private final int added;
    private final int removed;
    private int focusFrom;
    private int focusTo;
    /// A base-revision line picked from the "before" chart, or 0.
    private int focusOld;
    private LineListener listener;
    private int pressX;
    private int pressY;
    private int maxWidth = -1;

    /// A view of a `filediff` answer; `language` picks the syntax colors. With `from` above
    /// 0 only the new-file lines `from..to` are shown, with the lines removed among them.
    DiffView(Map<String, Object> diff, String language, int from, int to) {
        setUIID("DiffContext");
        getAllStyles().setBorder(com.codename1.ui.plaf.Border.createEmpty());
        getAllStyles().setPadding(0, 0, 0, 0);
        setFocusable(true);
        tokenizer = new Tokenizer(LanguageDef.forName(language));
        palette = ThemePalette.forName(Theme.isDark() ? "dark" : "light");
        List<Line> all = new ArrayList<Line>();
        for (Object o : Data.list(diff, "lines")) {
            List<Object> l = Data.list(o);
            if (l.size() < 4) {
                continue;
            }
            String k = String.valueOf(l.get(0));
            char kind = k.length() == 0 ? ' ' : k.charAt(0);
            all.add(new Line(kind, Data.num(l.get(1), 0), Data.num(l.get(2), 0), expandTabs(String.valueOf(l.get(3)))));
        }
        // A removed line belongs where the next surviving line is.
        int following = Integer.MAX_VALUE;
        int[] at = new int[all.size()];
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).newNo > 0) {
                following = all.get(i).newNo;
            }
            at[i] = following;
        }
        int a = 0;
        int r = 0;
        for (int i = 0; i < all.size(); i++) {
            Line line = all.get(i);
            if (from > 0 && (at[i] < from || at[i] > to + (line.kind == '-' ? 1 : 0))) {
                continue;
            }
            lines.add(line);
            char kind = line.kind;
            if (kind == '+') {
                a++;
            } else if (kind == '-') {
                r++;
            }
        }
        added = a;
        removed = r;
        open = new boolean[lines.size()];
        tokenize();
        rebuild();
    }

    int getAdded() {
        return added;
    }

    int getRemoved() {
        return removed;
    }

    void setLineListener(LineListener l) {
        listener = l;
    }

    /// Unfolds everything (`true`) or folds unchanged stretches again.
    void setShowAll(boolean all) {
        for (int i = 0; i < open.length; i++) {
            open[i] = all;
        }
        rebuild();
        setShouldCalcPreferredSize(true);
        if (getParent() != null) {
            getParent().revalidate();
        }
    }

    /// Marks the new-file lines `from..to` (a method under review) with a bar in the
    /// gutter, unfolds them, and scrolls them into view once laid out.
    void focus(int from, int to) {
        focusFrom = from;
        focusTo = to;
        focusOld = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            int n = l.newNo > 0 ? l.newNo : nearestNew(i);
            if (n >= from && n <= to) {
                open[i] = true;
            }
        }
        rebuild();
        setShouldCalcPreferredSize(true);
    }

    /// Marks base-revision line `line` (a step of the "before" chart, often a removed line),
    /// unfolds it and scrolls it into view once laid out.
    void focusOld(int line) {
        focusFrom = 0;
        focusTo = 0;
        focusOld = line;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).oldNo == line) {
                open[i] = true;
            }
        }
        rebuild();
        setShouldCalcPreferredSize(true);
    }

    @Override
    public boolean isScrollableY() {
        return true;
    }

    @Override
    public boolean isScrollableX() {
        return true;
    }

    /// Scrolls the focused range, or the first change, near the top.
    void scrollToFocus() {
        int max = Math.max(0, getScrollDimension().getHeight() - getHeight());
        setScrollY(Math.min(focusScrollY(), max));
    }

    /// The scroll position that puts the first focused (or first changed) row near the top.
    int focusScrollY() {
        int rh = rowHeight();
        for (int i = 0; i < rows.size(); i++) {
            Line l = rows.get(i).line;
            if (l != null && (focusOld > 0 ? l.oldNo == focusOld && l.newNo <= 0 || l.oldNo == focusOld
                    : focusFrom > 0 ? l.newNo >= focusFrom : l.kind != ' ')) {
                return Math.max(0, (i - 2) * rh);
            }
        }
        return 0;
    }

    private int nearestNew(int index) {
        for (int i = index; i < lines.size(); i++) {
            if (lines.get(i).newNo > 0) {
                return lines.get(i).newNo;
            }
        }
        return Integer.MAX_VALUE;
    }

    private void tokenize() {
        int state = Tokenizer.STATE_NORMAL;
        int oldState = Tokenizer.STATE_NORMAL;
        for (Line l : lines) {
            // Removed lines follow the old file's state, the rest the new file's.
            int s = l.kind == '-' ? oldState : state;
            SyntaxHighlightResult r = tokenizer.tokenize(l.text, s);
            l.tokens = r.tokens;
            if (l.kind != '-') {
                state = r.endState;
            }
            if (l.kind != '+') {
                oldState = r.endState;
            }
        }
    }

    private void rebuild() {
        rows.clear();
        int n = lines.size();
        int i = 0;
        while (i < n) {
            if (lines.get(i).kind != ' ' || open[i]) {
                rows.add(new Row(lines.get(i)));
                i++;
                continue;
            }
            int end = i;
            while (end < n && lines.get(end).kind == ' ' && !open[end]) {
                end++;
            }
            int keepBefore = i == 0 ? 0 : CONTEXT;
            int keepAfter = end == n ? 0 : CONTEXT;
            if (end - i <= keepBefore + keepAfter + 2) {
                for (int k = i; k < end; k++) {
                    rows.add(new Row(lines.get(k)));
                }
            } else {
                for (int k = i; k < i + keepBefore; k++) {
                    rows.add(new Row(lines.get(k)));
                }
                rows.add(new Row(i + keepBefore, end - keepAfter));
                for (int k = end - keepAfter; k < end; k++) {
                    rows.add(new Row(lines.get(k)));
                }
            }
            i = end;
        }
    }

    private static String expandTabs(String s) {
        if (s.indexOf('\t') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\t') {
                do {
                    sb.append(' ');
                } while (sb.length() % 4 != 0);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private int rowHeight() {
        return Theme.code().getHeight() + Theme.px(0.7f);
    }

    private int numberWidth() {
        Font f = Theme.code();
        int max = 1;
        for (Line l : lines) {
            max = Math.max(max, Math.max(l.oldNo, l.newNo));
        }
        return f.stringWidth(String.valueOf(max)) + Theme.px(2);
    }

    private int gutterWidth() {
        return numberWidth() * 2 + Theme.px(4);
    }

    @Override
    protected Dimension calcPreferredSize() {
        if (maxWidth < 0) {
            Font f = Theme.code();
            int longest = 0;
            String sample = "";
            for (Line l : lines) {
                if (l.text.length() > longest) {
                    longest = l.text.length();
                    sample = l.text;
                }
            }
            maxWidth = f.stringWidth(sample);
        }
        return new Dimension(gutterWidth() + maxWidth + Theme.px(6), rows.size() * rowHeight() + Theme.px(4));
    }

    @Override
    public void paint(Graphics g) {
        Font f = Theme.code();
        g.setFont(f);
        int rh = rowHeight();
        int x0 = getX();
        int y0 = getY();
        int w = Math.max(getWidth(), calcPreferredSize().getWidth());
        int nw = numberWidth();
        int gutter = gutterWidth();
        g.setColor(Theme.panel());
        g.fillRect(x0, y0, w, getHeight());
        int first = Math.max(0, (g.getClipY() - y0) / rh - 1);
        int last = Math.min(rows.size(), (g.getClipY() + g.getClipHeight() - y0) / rh + 2);
        int textY = (rh - f.getHeight()) / 2;
        for (int i = first; i < last; i++) {
            Row row = rows.get(i);
            int y = y0 + i * rh;
            if (row.line == null) {
                g.setColor(Theme.fold());
                g.fillRect(x0, y, w, rh);
                g.setColor(Theme.foldText());
                int count = row.to - row.from;
                g.drawString("... " + count + " unchanged line" + (count == 1 ? "" : "s") + " (click to show)",
                        x0 + gutter, y + textY);
                continue;
            }
            Line l = row.line;
            int bg = l.kind == '+' ? Theme.addedBackground() : l.kind == '-' ? Theme.removedBackground() : Theme.panel();
            g.setColor(bg);
            g.fillRect(x0, y, w, rh);
            g.setColor(Theme.gutter());
            if (l.kind == ' ') {
                g.fillRect(x0, y, gutter - Theme.px(1), rh);
            }
            boolean picked = focusOld > 0 ? l.oldNo == focusOld
                    : focusFrom > 0 && l.newNo >= focusFrom && l.newNo <= focusTo;
            if (picked) {
                g.setColor(Theme.accent());
                g.fillRect(x0, y, Theme.px(0.6f), rh);
                if (focusOld > 0 || focusFrom == focusTo) {
                    // One step picked in a chart: the whole row lights up, so the eye finds it.
                    int alpha = g.getAlpha();
                    g.setAlpha(56);
                    g.fillRect(x0, y, w, rh);
                    g.setAlpha(alpha);
                }
            }
            g.setColor(Theme.muted());
            if (l.oldNo > 0) {
                String s = String.valueOf(l.oldNo);
                g.drawString(s, x0 + nw - f.stringWidth(s), y + textY);
            }
            if (l.newNo > 0) {
                String s = String.valueOf(l.newNo);
                g.drawString(s, x0 + nw * 2 - f.stringWidth(s), y + textY);
            }
            if (l.kind != ' ') {
                g.setColor(l.kind == '+' ? Theme.added() : Theme.removed());
                g.drawString(l.kind == '+' ? "+" : "-", x0 + nw * 2 + Theme.px(1.2f), y + textY);
            }
            paintText(g, f, l, x0 + gutter, y + textY);
        }
    }

    private void paintText(Graphics g, Font f, Line l, int x, int y) {
        int pos = 0;
        int cx = x;
        int plain = Theme.text();
        if (l.tokens != null) {
            for (SyntaxToken t : l.tokens) {
                int start = Math.min(l.text.length(), t.start);
                int end = Math.min(l.text.length(), t.start + t.length);
                if (start > pos) {
                    String s = l.text.substring(pos, start);
                    g.setColor(plain);
                    g.drawString(s, cx, y);
                    cx += f.stringWidth(s);
                }
                if (end > start) {
                    String s = l.text.substring(start, end);
                    g.setColor(palette.colorForKind(t.kind));
                    g.drawString(s, cx, y);
                    cx += f.stringWidth(s);
                }
                pos = Math.max(pos, end);
            }
        }
        if (pos < l.text.length()) {
            g.setColor(plain);
            g.drawString(l.text.substring(pos), cx, y);
        }
    }

    /// The line under absolute y, as `{newNo, oldNo}` (0 where the side has none), and its
    /// text in `text[0]`; null over a fold or past the end.
    int[] lineAt(int absY, String[] text) {
        int index = (absY - getAbsoluteY() + getScrollY()) / rowHeight();
        if (index < 0 || index >= rows.size() || rows.get(index).line == null) {
            return null;
        }
        Line l = rows.get(index).line;
        if (text != null && text.length > 0) {
            text[0] = l.text;
        }
        return new int[]{l.newNo, l.oldNo};
    }

    /// The text of new-file line `line`, or null when it is not in this diff.
    String textOf(int line) {
        for (Line l : lines) {
            if (l.newNo == line) {
                return l.text;
            }
        }
        return null;
    }

    /// The absolute bounds of the row showing new-file line `line`, or null when folded
    /// away or scrolled out of view.
    com.codename1.ui.geom.Rectangle rowBounds(int line) {
        int rh = rowHeight();
        for (int i = 0; i < rows.size(); i++) {
            Line l = rows.get(i).line;
            if (l != null && l.newNo == line) {
                int y = getAbsoluteY() + i * rh - getScrollY();
                if (y < getAbsoluteY() || y + rh > getAbsoluteY() + getHeight()) {
                    return null;
                }
                return new com.codename1.ui.geom.Rectangle(getAbsoluteX(), y, getWidth(), rh);
            }
        }
        return null;
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        pressX = x;
        pressY = y;
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        int slop = Theme.px(1.5f);
        if (Math.abs(x - pressX) > slop || Math.abs(y - pressY) > slop) {
            return;
        }
        int index = (y - getAbsoluteY() + getScrollY()) / rowHeight();
        if (index < 0 || index >= rows.size()) {
            return;
        }
        Row row = rows.get(index);
        if (row.line == null) {
            for (int k = row.from; k < row.to; k++) {
                open[k] = true;
            }
            rebuild();
            setShouldCalcPreferredSize(true);
            if (getParent() != null) {
                getParent().revalidate();
            }
        } else if (listener != null && row.line.newNo > 0) {
            listener.lineTapped(row.line.newNo);
        }
    }

    /// For tests: the number of rows of each kind on screen, as `{added, removed, folds}`.
    int[] rowCounts() {
        int[] c = new int[3];
        for (Row r : rows) {
            if (r.line == null) {
                c[2]++;
            } else if (r.line.kind == '+') {
                c[0]++;
            } else if (r.line.kind == '-') {
                c[1]++;
            }
        }
        return c;
    }
}
