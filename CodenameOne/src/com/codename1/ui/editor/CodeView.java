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

package com.codename1.ui.editor;

import com.codename1.ui.geom.Dimension;
import com.codename1.util.Bidi;
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeLineHighlight;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.TextInputConfig;

import java.util.ArrayList;
import java.util.List;

/// The pure code editor surface. It adds syntax highlighting (via an incremental `Tokenizer`), a line
/// number gutter, bracket / quote auto close, tab expansion, auto indent, diagnostic squiggles and a
/// code completion popup on top of the shared `EditorView` editing engine.
public class CodeView extends EditorView {
    private String languageId = "text";
    private LanguageDef def = LanguageDef.forName("text");
    private SyntaxHighlighter tokenizer = new Tokenizer(def);
    private boolean plainHighlighter = true;
    private ThemePalette palette = ThemePalette.LIGHT;
    private boolean showLineNumbers = true;
    private int tabSize = 4;
    private String protectedStartMarker;
    private String protectedEndMarker;

    private int[] endStates;
    private int validUpTo;

    private List<CodeDiagnostic> diagnostics;
    private List<CodeLineHighlight> lineHighlights;

    private boolean completionEnabled;
    private List<CodeCompletion> completionAll;
    private List<CodeCompletion> completionFiltered;
    private int completionIndex;
    private boolean completionVisible;
    private int completionAnchor;
    private int completionReqSeq;
    private int completionPending = -1;

    /// Creates a code editor view.
    public CodeView(EditorHost host) {
        super(host, true);
        applyTheme();
    }

    // ---- configuration ----

    /// Sets the highlighting language.
    public void setLanguage(String language) {
        this.languageId = language == null ? "text" : language;
        this.def = LanguageDef.forName(this.languageId);
        SyntaxHighlighter registered = CodeEditor.getRegisteredSyntaxHighlighter(this.languageId);
        this.tokenizer = registered == null ? new Tokenizer(def) : registered;
        this.plainHighlighter = registered == null && def.isPlain();
        validUpTo = 0;
        repaint();
    }

    /// Returns the highlighting language id.
    public String getLanguage() {
        return languageId;
    }

    /// Sets the color theme (`"light"` or `"dark"`).
    public void setTheme(String theme) {
        palette = ThemePalette.forName(theme);
        applyTheme();
        repaint();
    }

    private void applyTheme() {
        setBackgroundColor(palette.getBackground());
        setTextColor(palette.getForeground());
        setSelectionColor(palette.getSelection());
    }

    /// Shows or hides the line number gutter.
    public void setShowLineNumbers(boolean show) {
        this.showLineNumbers = show;
        repaint();
    }

    /// Sets the number of spaces used for a tab / indentation step.
    public void setTabSize(int tabSize) {
        this.tabSize = Math.max(1, tabSize);
    }

    /// Sets the bands of whole lines painted behind the text; null or empty clears them.
    public void setLineHighlights(List<CodeLineHighlight> highlights) {
        this.lineHighlights = highlights == null || highlights.isEmpty() ? null : highlights;
        repaint();
    }

    /// Moves the caret to the start of a 1-based line, which scrolls it into view.
    public void scrollToLine(int line) {
        EditorDocument d = getDocument();
        int ln = Math.max(0, Math.min(d.getLineCount() - 1, line - 1));
        moveCaret(d.getLineStart(ln), false);
    }

    /// Sets the diagnostics to render.
    public void setDiagnostics(List<CodeDiagnostic> diagnostics) {
        this.diagnostics = diagnostics;
        repaint();
    }

    /// Protects every range delimited by matching marker strings from user edits. Passing null or an
    /// empty marker clears the protection. Whole-document replacement remains available so generated
    /// source can still be refreshed by the host.
    public void setProtectedRegionMarkers(String startMarker, String endMarker) {
        protectedStartMarker = emptyToNull(startMarker);
        protectedEndMarker = emptyToNull(endMarker);
    }

    private static String emptyToNull(String value) {
        return value == null || value.length() == 0 ? null : value;
    }

    @Override
    protected void replaceRange(int start, int end, String text, boolean record) {
        if (singleLine && text != null && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
            // a pasted line break has no line to start: it becomes a space
            text = text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' '); //NOPMD AvoidReassigningParameters - the one text every path below writes
        }
        int clampedStart = getDocument().clamp(start);
        int clampedEnd = getDocument().clamp(end);
        if (clampedStart > clampedEnd) {
            int swap = clampedStart;
            clampedStart = clampedEnd;
            clampedEnd = swap;
        }
        if (!isEditAllowed(clampedStart, clampedEnd)) {
            return;
        }
        super.replaceRange(clampedStart, clampedEnd, text, record);
    }

    /// Refuses edits that fall inside a protected region, whichever path they arrive through.
    /// Input method composition writes to the document directly rather than through
    /// `#replaceRange(int, int, String, boolean)`, so checking only there let a composing keyboard
    /// insert provisional text into generated source that is meant to be read only.
    @Override
    protected boolean isEditAllowed(int start, int end) {
        int from = Math.min(start, end);
        int to = Math.max(start, end);
        if (!isProtectedEdit(from, to)) {
            return true;
        }
        // Tell the host rather than dropping the edit in silence. A protected region covering
        // most of the document is indistinguishable from an editor that ignores the keyboard,
        // so the application needs the chance to explain why nothing happened.
        host().fireEditorEvent("protectedEdit", String.valueOf(from));
        return false;
    }

    @Override
    boolean mayEdit(int start, int end) {
        return !isProtectedEdit(start, end);
    }

    /// Finds a marker that stands alone on its line.
    ///
    /// The documented contract is that a protected region is delimited by marker *lines*. Matching
    /// the raw text meant a mention of the marker inside a string or a comment started a protected
    /// region, and everything through the next end marker silently refused edits.
    ///
    /// #### Parameters
    ///
    /// - `source`: the text to search
    ///
    /// - `marker`: the marker text
    ///
    /// - `from`: the offset to search from
    ///
    /// #### Returns
    ///
    /// the offset of the marker, or -1 when there is none
    private static int markerLine(String source, String marker, int from) {
        int at = from;
        while (at >= 0 && at < source.length()) {
            at = source.indexOf(marker, at);
            if (at < 0) {
                return -1;
            }
            // cn1-rule: LineStartEveryTime - a line is looked up once for every marker, and a file has a few
            int lineStart = source.lastIndexOf('\n', at) + 1;
            int lineEnd = source.indexOf('\n', at);
            if (lineEnd < 0) {
                lineEnd = source.length();
            }
            if (source.substring(lineStart, at).trim().length() == 0
                    && source.substring(at + marker.length(), lineEnd).trim().length() == 0) {
                return at;
            }
            at += marker.length();
        }
        return -1;
    }

    /// The index of the newline ending the line `at` sits on, or the end of the text.
    ///
    /// #### Parameters
    ///
    /// - `source`: the text being edited
    /// - `at`: an offset on the line
    ///
    /// #### Returns
    ///
    /// the offset of the line's newline, or the length of the text
    private static int endOfLine(String source, int at) {
        int newline = source.indexOf('\n', at);
        return newline < 0 ? source.length() : newline;
    }

    private boolean isProtectedEdit(int start, int end) {
        if (protectedStartMarker == null || protectedEndMarker == null) {
            return false;
        }
        String source = getDocument().getText();
        int searchFrom = 0;
        while (searchFrom < source.length()) {
            int markerAt = markerLine(source, protectedStartMarker, searchFrom);
            if (markerAt < 0) {
                return false;
            }
            // From the start of the marker's line, not the marker text: an insertion in the
            // indentation before it, or a deletion of the newline that ends the line above, leaves
            // the marker sharing a line with something else, and markerLine() then cannot find it
            // at all -- which unprotects the whole generated block behind it.
            int protectedStart = source.lastIndexOf('\n', markerAt) + 1;
            int endMarker = markerLine(source, protectedEndMarker,
                    markerAt + protectedStartMarker.length());
            int protectedEnd = endMarker < 0
                    ? source.length() : endOfLine(source, endMarker + protectedEndMarker.length());
            // protectedEnd is the newline that ends the marker line, so a caret on the next line is
            // already outside the block. Treating that caret as protected made the first character
            // after a generated region impossible to type, and stopping at the marker text instead
            // let a keystroke land between the marker and its newline -- which turns the marker
            // into ordinary text, and the next scan then protects everything to the end of the
            // file, the user's own region included.
            // Inclusive at both ends. protectedEnd is the newline itself, so a caret between the
            // marker text and that newline is still on the marker line; a range ending exactly at
            // protectedStart is deleting the newline in front of it. The first editable offset is
            // the start of the line after the block.
            if ((start == end && start >= protectedStart && start <= protectedEnd)
                    || (start <= protectedEnd && end >= protectedStart)) {
                return true;
            }
            searchFrom = protectedEnd + 1;
        }
        return false;
    }

    /// Enables or disables hover documentation: when on, resting the mouse on a word or
    /// long-pressing it asks the host for its documentation through a `hover` editor event.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: true to ask for hover documentation
    public void setHoverEnabled(boolean enabled) {
        hoverEnabled = enabled;
        if (!enabled) {
            hideHover();
        }
    }

    /// Enables or disables signature help: when on, typing inside the parentheses of a call asks
    /// the host for the called function's signature through a `signature` editor event.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: true to ask for signature help
    public void setSignatureHelpEnabled(boolean enabled) {
        signatureEnabled = enabled;
        if (!enabled) {
            hideSignature();
        }
    }

    /// Enables or disables the completion popup.
    public void setCompletionEnabled(boolean enabled) {
        this.completionEnabled = enabled;
        if (!enabled) {
            hideCompletion();
        }
    }

    // ---- gutter ----

    @Override
    protected int getContentLeftInset() {
        return getStyle().getPaddingLeftNoRTL() + gutterWidth();
    }

    private int gutterWidth() {
        if (!showLineNumbers) {
            return 0;
        }
        Font f = getEditorFont();
        int digits = String.valueOf(Math.max(1, getDocument().getLineCount())).length();
        return f.charWidth('0') * digits + f.charWidth('0') * 2;
    }

    @Override
    protected void paintBeforeContent(Graphics g, int originX, int originY, int firstLine, int lastLine, int lineHeight, Font f) {
        paintLineHighlights(g, originX, originY, firstLine, lastLine, lineHeight);
        if (!showLineNumbers) {
            return;
        }
        g.setColor(palette.getGutterBackground());
        g.fillRect(getX(), getY(), originX - getX(), getHeight());
        int pad = f.charWidth('0');
        for (int ln = firstLine; ln <= lastLine; ln++) {
            String num = String.valueOf(ln + 1);
            int nx = originX - pad - f.stringWidth(num);
            int ny = originY + ln * lineHeight;
            int marker = gutterMarkerColor(ln);
            if (marker != -1) {
                g.setColor(marker);
                int dia = diagnosticIconSize();
                g.fillArc(getX() + pad / 2, ny + (lineHeight - dia) / 2, dia, dia, 0, 360);
            }
            g.setColor(palette.getGutterForeground());
            g.drawString(num, nx, ny);
        }
    }

    private void paintLineHighlights(Graphics g, int originX, int originY, int firstLine, int lastLine,
                                     int lineHeight) {
        if (lineHighlights == null) {
            return;
        }
        int oldAlpha = g.getAlpha();
        int right = getX() + getWidth();
        for (CodeLineHighlight h : lineHighlights) {
            int from = Math.max(firstLine, h.getStartLine() - 1);
            int to = Math.min(lastLine, h.getEndLine() - 1);
            if (from > to) {
                continue;
            }
            g.setColor(h.getColor());
            g.setAlpha(h.getAlpha());
            g.fillRect(originX, originY + from * lineHeight, right - originX, (to - from + 1) * lineHeight);
        }
        g.setAlpha(oldAlpha);
    }

    private int gutterMarkerColor(int line) {
        if (diagnostics == null) {
            return -1;
        }
        int color = -1;
        int rank = -1;
        for (CodeDiagnostic d : diagnostics) {
            if (d == null) {
                continue;
            }
            if (line >= d.getLine() - 1 && line <= d.getEndLine() - 1) {
                int r = severityRank(d.getSeverity());
                if (r > rank) {
                    rank = r;
                    color = severityColor(d.getSeverity());
                }
            }
        }
        return color;
    }

    // ---- syntax coloring ----

    @Override
    protected void paintLine(Graphics g, int line, String text, int x, int y, int lineHeight, Font f) {
        if (text.length() == 0) {
            return;
        }
        // Right-to-left / mixed lines need the bidi run renderer (per-token coloring falls back to the
        // default foreground on those lines; code keywords are ASCII so this only affects RTL string and
        // comment content).
        if (!Bidi.isLeftToRight(text, isRTL())) {
            super.paintLine(g, line, text, x, y, lineHeight, f);
            return;
        }
        if (plainHighlighter) {
            g.setColor(getTextColor());
            g.drawString(text, x, y);
            return;
        }
        ensureStates(line + 1);
        int startState = line == 0 ? 0 : endStates[line - 1];
        SyntaxHighlightResult tl = tokenizer.tokenize(text, startState);
        if (tl == null || tl.tokens == null) {
            // the SyntaxHighlighter contract allows a null result (no highlighting for
            // this line); paint plain instead of crashing the render loop
            g.setColor(getTextColor());
            g.drawString(text, x, y);
            return;
        }
        int pos = 0;
        int defColor = getTextColor();
        for (int i = 0; i < tl.tokens.size(); i++) {
            SyntaxToken t = tl.tokens.get(i);
            if (t.start > pos) {
                drawSegment(g, f, text, pos, t.start, x, y, defColor);
            }
            int color = ThemePalette.DARK.equals(palette) ? t.darkColor : t.lightColor;
            drawSegment(g, f, text, t.start, t.start + t.length, x, y,
                    color < 0 ? palette.colorForKind(t.kind) : color);
            pos = t.start + t.length;
        }
        if (pos < text.length()) {
            drawSegment(g, f, text, pos, text.length(), x, y, defColor);
        }
    }

    private void drawSegment(Graphics g, Font f, String text, int a, int b, int x, int y, int color) {
        if (b <= a) {
            return;
        }
        int sx = x + f.substringWidth(text, 0, a);
        g.setColor(color);
        g.drawString(text.substring(a, b), sx, y);
    }

    private void ensureStates(int upto) {
        int lc = getDocument().getLineCount();
        if (upto > lc) {
            upto = lc;
        }
        if (endStates == null || endStates.length < lc) {
            int[] ns = new int[Math.max(lc, 16)];
            if (endStates != null) {
                System.arraycopy(endStates, 0, ns, 0, Math.min(endStates.length, ns.length));
            }
            endStates = ns;
        }
        if (validUpTo > lc) {
            validUpTo = lc;
        }
        for (int i = validUpTo; i < upto; i++) {
            int st = i == 0 ? 0 : endStates[i - 1];
            SyntaxHighlightResult r = tokenizer.tokenize(getDocument().getLineText(i), st);
            endStates[i] = r == null ? st : r.endState;
        }
        if (upto > validUpTo) {
            validUpTo = upto;
        }
    }

    @Override
    protected void documentEdited(int fromOffset) {
        int line = getDocument().lineOfOffset(fromOffset);
        if (line < validUpTo) {
            validUpTo = line;
        }
        if (completionVisible) {
            refilterCompletion();
        }
        helpDocumentChanged();
    }

    // ---- diagnostics ----

    @Override
    protected void paintLineDecorations(Graphics g, int line, String text, int x, int y, int lineHeight, Font f) {
        if (diagnostics == null) {
            return;
        }
        for (CodeDiagnostic d : diagnostics) {
            if (d == null || line < d.getLine() - 1 || line > d.getEndLine() - 1) {
                continue;
            }
            int cs = line == d.getLine() - 1 ? d.getColumn() - 1 : 0;
            int ce = line == d.getEndLine() - 1 ? d.getEndColumn() - 1 : text.length();
            cs = clampI(cs, 0, text.length());
            ce = clampI(ce, 0, text.length());
            if (ce <= cs) {
                ce = Math.min(text.length(), cs + 1);
            }
            int x1 = x + f.substringWidth(text, 0, cs);
            int x2 = x + f.substringWidth(text, 0, ce);
            if (x2 <= x1) {
                x2 = x1 + f.charWidth('m');
            }
            drawSquiggle(g, x1, x2, y + lineHeight - 2, severityColor(d.getSeverity()));
        }
    }

    private void drawSquiggle(Graphics g, int x1, int x2, int y, int color) {
        g.setColor(color);
        int amp = 2;
        boolean up = true;
        int x = x1;
        while (x < x2) {
            int nx = Math.min(x2, x + 3);
            g.drawLine(x, up ? y : y - amp, nx, up ? y - amp : y);
            up = !up;
            x = nx;
        }
    }

    private int severityRank(String s) {
        if (CodeDiagnostic.ERROR.equals(s)) {
            return 3;
        }
        if (CodeDiagnostic.WARNING.equals(s)) {
            return 2;
        }
        return 1;
    }

    private int severityColor(String s) {
        if (CodeDiagnostic.ERROR.equals(s)) {
            return palette.getErrorColor();
        }
        if (CodeDiagnostic.WARNING.equals(s)) {
            return palette.getWarningColor();
        }
        return palette.getInfoColor();
    }

    // ---- typing behavior: auto close, tab, auto indent ----

    @Override
    protected boolean handleTypedText(String text) {
        if (!isEditableState()) {
            return false;
        }
        if (singleLine) {
            if ("\n".equals(text) || "\r".equals(text)) {
                return singleLineKey("enter");
            }
            if ("\t".equals(text)) {
                return singleLineKey("tab");
            }
        }
        if (completionVisible && ("\n".equals(text) || "\t".equals(text))) {
            acceptCompletion();
            return true;
        }
        if ("\n".equals(text)) {
            autoIndentNewline();
            return true;
        }
        if ("\t".equals(text)) {
            // a tab that still arrives as committed text (rather than KEY_TAB) indents
            indentSelection();
            return true;
        }
        if (text.length() == 1) {
            char c = text.charAt(0);
            if (c == '(' || c == '[' || c == '{') {
                insertPair(c, closeFor(c));
                onTypedChar(c);
                return true;
            }
            if (c == ')' || c == ']' || c == '}') {
                if (skipOver(c)) {
                    return true;
                }
                replaceRange(getSelectionStart(), getSelectionEnd(), text, true);
                onTypedChar(c);
                return true;
            }
            if (c == '"' || c == '\'' || c == '`') {
                if (skipOver(c)) {
                    return true;
                }
                insertPair(c, c);
                onTypedChar(c);
                return true;
            }
            replaceRange(getSelectionStart(), getSelectionEnd(), text, true);
            onTypedChar(c);
            return true;
        }
        return false;
    }

    private static char closeFor(char open) {
        if (open == '(') {
            return ')';
        }
        if (open == '[') {
            return ']';
        }
        return '}';
    }

    private void insertPair(char open, char close) {
        int s = getSelectionStart();
        int e = getSelectionEnd();
        String inner = getDocument().substring(s, e);
        replaceRange(s, e, open + inner + close, true);
        moveCaret(s + 1 + inner.length(), false);
    }

    private boolean skipOver(char c) {
        int caret = getCaretOffset();
        if (getSelectionStart() == getSelectionEnd() && caret < getDocument().length()
                && getDocument().charAt(caret) == c) {
            moveCaret(caret + 1, false);
            return true;
        }
        return false;
    }

    private void insertSpaces(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(' ');
        }
        replaceRange(getSelectionStart(), getSelectionEnd(), sb.toString(), true);
    }

    @Override
    protected void handleTab(boolean dedent) {
        if (singleLine) {
            singleLineKey(dedent ? "backtab" : "tab");
            return;
        }
        if (completionVisible && !dedent) {
            acceptCompletion();
            return;
        }
        // A plain caret tab (no selection) inserts to the next tab stop; a dedent, or a tab with a
        // selection, indents / dedents every covered line as a block (IDE behavior).
        if (!dedent && getSelectionStart() == getSelectionEnd()) {
            insertSpaces(tabSize);
            return;
        }
        indentOrDedentLines(dedent);
    }

    private void indentSelection() {
        if (getSelectionStart() == getSelectionEnd()) {
            insertSpaces(tabSize);
        } else {
            indentOrDedentLines(false);
        }
    }

    private void indentOrDedentLines(boolean dedent) {
        int ss = getSelectionStart();
        int se = getSelectionEnd();
        int startLine = getDocument().lineOfOffset(ss);
        int endLine = getDocument().lineOfOffset(se);
        // a selection that ends exactly at a line's first column doesn't include that line
        if (endLine > startLine && se == getDocument().getLineStart(endLine)) {
            endLine--;
        }
        int blockStart = getDocument().getLineStart(startLine);
        int blockEnd = getDocument().getLineEnd(endLine);
        StringBuilder out = new StringBuilder();
        for (int line = startLine; line <= endLine; line++) {
            if (line > startLine) {
                out.append('\n');
            }
            String text = getDocument().getLineText(line);
            if (dedent) {
                out.append(dedentLine(text));
            } else {
                for (int i = 0; i < tabSize; i++) {
                    out.append(' ');
                }
                out.append(text);
            }
        }
        replaceRange(blockStart, blockEnd, out.toString(), true);
        setSelectionRange(blockStart, blockStart + out.length());
    }

    /// Removes one indentation level from the front of `line`: a leading tab, or up to `tabSize`
    /// leading spaces.
    private String dedentLine(String line) {
        if (line.length() > 0 && line.charAt(0) == '\t') {
            return line.substring(1);
        }
        int remove = 0;
        while (remove < tabSize && remove < line.length() && line.charAt(remove) == ' ') {
            remove++;
        }
        return line.substring(remove);
    }

    private void autoIndentNewline() {
        int caret = getCaretOffset();
        int cl = getDocument().lineOfOffset(caret);
        int lineStart = getDocument().getLineStart(cl);
        int col = caret - lineStart;
        String line = getDocument().getLineText(cl);
        StringBuilder indent = new StringBuilder();
        for (int i = 0; i < col && i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == ' ' || ch == '\t') {
                indent.append(ch);
            } else {
                break;
            }
        }
        boolean extra = lastNonSpaceOpensBlock(line, col);
        StringBuilder ins = new StringBuilder("\n").append(indent);
        if (extra) {
            for (int i = 0; i < tabSize; i++) {
                ins.append(' ');
            }
        }
        replaceRange(getSelectionStart(), getSelectionEnd(), ins.toString(), true);
    }

    /// Returns whether the last non-whitespace character before `col` on `line` opens a block
    /// (one of `{`, `:`, `(`, `[`).
    private static boolean lastNonSpaceOpensBlock(String line, int col) {
        int i = col - 1;
        while (i >= 0 && i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i--;
        }
        if (i < 0 || i >= line.length()) {
            return false;
        }
        char ch = line.charAt(i);
        return ch == '{' || ch == ':' || ch == '(' || ch == '[';
    }

    // ---- completion ----

    private void onTypedChar(char c) {
        if (signatureEnabled) {
            if (c == '(' || c == ',' || c == ')' || signatureText != null) {
                refreshSignature();
            }
        }
        if (!completionEnabled) {
            return;
        }
        // '.' triggers member completion (the provider resolves the receiver's type); identifier
        // characters trigger / narrow the prefix. Anything else dismisses the popup.
        if (isIdentPart(c) || c == '.') {
            requestCompletion();
        } else {
            hideCompletion();
        }
    }

    private void requestCompletion() {
        completionReqSeq++;
        completionPending = completionReqSeq;
        if (host() != null) {
            host().fireEditorEvent("complete", completionReqSeq + ":" + getCaretOffset());
        }
    }

    /// Called by the backend with the provider's proposals for a request.
    ///
    /// #### Parameters
    ///
    /// - `reqId`: the request sequence id
    ///
    /// - `items`: the proposals
    public void showCompletions(int reqId, List<CodeCompletion> items) {
        if (reqId != completionPending) {
            return;
        }
        completionAll = items;
        completionAnchor = identifierStart(getCaretOffset());
        completionIndex = 0;
        refilterCompletion();
    }

    private int identifierStart(int off) {
        int i = off;
        while (i > 0 && isIdentPart(getDocument().charAt(i - 1))) {
            i--;
        }
        return i;
    }

    private void refilterCompletion() {
        if (completionAll == null) {
            hideCompletion();
            return;
        }
        int caret = getCaretOffset();
        if (caret < completionAnchor) {
            hideCompletion();
            return;
        }
        String prefix = getDocument().substring(completionAnchor, caret).toLowerCase();
        List<CodeCompletion> filtered = new ArrayList<CodeCompletion>();
        for (CodeCompletion cc : completionAll) {
            if (cc == null) {
                continue;
            }
            String disp = cc.getDisplayText() != null ? cc.getDisplayText() : cc.getInsertText();
            if (disp != null && disp.toLowerCase().startsWith(prefix)) {
                filtered.add(cc);
            }
        }
        if (filtered.isEmpty()) {
            hideCompletion();
            return;
        }
        completionFiltered = filtered;
        if (completionIndex >= filtered.size()) {
            completionIndex = filtered.size() - 1;
        }
        if (completionIndex < 0) {
            completionIndex = 0;
        }
        completionVisible = true;
        repaint();
    }

    private void hideCompletion() {
        completionVisible = false;
        completionAll = null;
        completionFiltered = null;
        completionPending = -1;
        repaint();
    }

    /// The proposals belong to the word being typed. A caret that goes anywhere else leaves them
    /// behind, and so does a request that has not been answered yet.
    private void dismissCompletion() {
        if (completionVisible || completionPending != -1) {
            hideCompletion();
        }
    }

    @Override
    public void moveCaret(int newCaret, boolean extend) {
        dismissCompletion();
        super.moveCaret(newCaret, extend);
    }

    @Override
    public void setSelectionRange(int start, int end) {
        int before = getCaretOffset();
        super.setSelectionRange(start, end);
        // A platform's text input also reports the caret where typing left it, and selects
        // the character before it to delete that.
        if (getCaretOffset() != before) {
            dismissCompletion();
        }
    }

    @Override
    public void selectAll() {
        dismissCompletion();
        super.selectAll();
    }

    @Override
    protected void focusLost() {
        dismissCompletion();
        super.focusLost();
    }

    private void acceptCompletion() {
        if (!completionVisible || completionFiltered == null || completionFiltered.isEmpty()) {
            return;
        }
        CodeCompletion cc = completionFiltered.get(clampI(completionIndex, 0, completionFiltered.size() - 1));
        String ins = cc.getInsertText() != null ? cc.getInsertText() : cc.getDisplayText();
        replaceRange(completionAnchor, getCaretOffset(), ins == null ? "" : ins, true);
        hideCompletion();
    }

    // ---- hover documentation and signature help ----

    private boolean hoverEnabled;
    private boolean signatureEnabled;
    private boolean docTooltip;
    private int hoverSeq;
    private int hoverPending = -1;
    private int hoverWordStart = -1;
    private int hoverRequestX;
    private int hoverRequestY;
    private int signatureSeq;
    private int signaturePending = -1;
    private String signatureText;
    // the call it is of: where its parenthesis stands, and the line up to there
    private String signatureCall;
    // what the last request was about: the caret then, and whether the text changed since
    private int signatureAskedAt = -1;
    private boolean signatureEdited;

    /// Asks the host for the documentation of the word at `offset`, shown as a tooltip at the
    /// given component-local point when the answer arrives.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the character offset
    ///
    /// - `localX`: where to show the tooltip, relative to this view
    ///
    /// - `localY`: where to show the tooltip, relative to this view
    public void requestHover(int offset, int localX, int localY) {
        if (!hoverEnabled || host() == null) {
            return;
        }
        hoverSeq++;
        hoverPending = hoverSeq;
        hoverRequestX = localX;
        hoverRequestY = localY;
        host().fireEditorEvent("hover", hoverSeq + ":" + Math.max(0, offset));
    }

    /// Shows the host's answer to a hover request; an empty or null text shows nothing.
    ///
    /// #### Parameters
    ///
    /// - `reqId`: the request sequence id
    ///
    /// - `text`: the documentation, which may span lines
    public void showHover(int reqId, String text) {
        if (reqId != hoverPending) {
            return;
        }
        hoverPending = -1;
        if (text == null || text.length() == 0) {
            // the word is remembered: nothing is said about it, and it is not asked about again
            // for every move of the pointer over it
            hideTooltip();
            return;
        }
        hoverTooltip = text;
        docTooltip = true;
        hoverLocalX = hoverRequestX;
        hoverLocalY = hoverRequestY;
        repaint();
    }

    /// The hover documentation or diagnostic shown, or null.
    ///
    /// #### Returns
    ///
    /// the tooltip text
    public String getHoverText() {
        return hoverTooltip;
    }

    private void hideHover() {
        hoverPending = -1;
        hoverWordStart = -1;
        hideTooltip();
    }

    private void hideTooltip() {
        if (hoverTooltip != null) {
            hoverTooltip = null;
            docTooltip = false;
            repaint();
        }
    }

    /// The help shown for what is under the pointer goes when the pointer leaves the editor.
    @Override
    public void setHovered(boolean hovered) {
        boolean left = isHovered() && !hovered;
        super.setHovered(hovered);
        if (left) {
            hideHover();
        }
    }

    /// Asks the host for signature help at the caret, or hides it when the caret is not inside
    /// the parentheses of a call. Typing does this by itself; a host calls it after moving the
    /// caret.
    public void requestSignatureHelp() {
        if (signatureEnabled) {
            requestSignature();
        }
    }

    // The help is for the call the caret is in: moved out, it goes; moved to another argument
    // or call, it is asked for again.
    @Override
    void caretMoved() {
        // an answer still on its way is for the place the caret has left
        if (signatureText != null || signaturePending >= 0) {
            refreshSignature();
        }
    }

    // An answer on its way, or shown, is about the text as it was. The caret may stand at the
    // same offset after an edit, so its move alone does not say so.
    private void helpDocumentChanged() {
        // the word under the pointer can be another now, so it is asked about again
        hoverWordStart = -1;
        if (docTooltip || hoverPending >= 0) {
            hideHover();
        }
        signatureEdited = true;
        if (signatureEnabled && (signatureText != null || signaturePending >= 0)) {
            requestSignature();
        }
    }

    // Asks again unless it was asked for this text and place already: an edit is heard of as
    // a change of the text, of the caret and as a typed character.
    private void refreshSignature() {
        if (signatureEdited || signatureAskedAt != getCaretOffset()) {
            requestSignature();
        }
    }

    // Escape closes the help shown, and drops an answer still on its way; whether it had any.
    private boolean dismissHelp() {
        if (signatureText == null && signaturePending < 0 && hoverTooltip == null && hoverPending < 0) {
            return false;
        }
        hideSignature();
        hideHover();
        return true;
    }

    private void requestSignature() {
        int caret = getCaretOffset();
        signatureEdited = false;
        signatureAskedAt = caret;
        if (callArgumentIndex(getText(), caret) < 0) {
            hideSignature();
            return;
        }
        int open = callStart(getText(), caret);
        String call = open + ":" + getText().substring(getText().lastIndexOf('\n', open) + 1, open);
        if (!call.equals(signatureCall)) {
            // another call: the help of the last one is not shown at it until the answer comes
            hideSignature();
            signatureCall = call;
        }
        signatureSeq++;
        signaturePending = signatureSeq;
        if (host() != null) {
            host().fireEditorEvent("signature", signatureSeq + ":" + caret);
        }
    }

    /// Shows the host's answer to a signature request; an empty or null text hides it.
    ///
    /// #### Parameters
    ///
    /// - `reqId`: the request sequence id
    ///
    /// - `text`: the signature, for example `setCell(sheet, cell, value)`
    public void showSignature(int reqId, String text) {
        if (reqId != signaturePending) {
            return;
        }
        signaturePending = -1;
        signatureText = text == null || text.length() == 0 ? null : text;
        repaint();
    }

    /// The signature help shown, or null.
    ///
    /// #### Returns
    ///
    /// the signature text
    public String getSignatureText() {
        return signatureText;
    }

    private void hideSignature() {
        signaturePending = -1;
        if (signatureText != null) {
            signatureText = null;
            repaint();
        }
    }

    /// The 0-based index of the argument the caret is in, when it is inside the parentheses of a
    /// call on its own line, or -1. Strings and nested brackets are skipped.
    ///
    /// #### Parameters
    ///
    /// - `text`: the source
    ///
    /// - `caret`: the caret offset
    ///
    /// #### Returns
    ///
    /// the argument index, or -1 outside a call
    public static int callArgumentIndex(String text, int caret) {
        int[] call = enclosingCall(text, caret);
        return call == null ? -1 : call[1];
    }

    // where the parenthesis of the call the caret is in stands, or -1
    private static int callStart(String text, int caret) {
        int[] call = enclosingCall(text, caret);
        return call == null ? -1 : call[0];
    }

    // the offset of the call's parenthesis and the index of the argument, or null outside a call
    private static int[] enclosingCall(String text, int caret) {
        if (text == null) {
            return null;
        }
        int end = Math.min(caret, text.length());
        int lineStart = text.lastIndexOf('\n', end - 1) + 1;
        // the open brackets of the line before the caret, innermost last, each with its comma count
        int[] opens = new int[16];
        int[] commas = new int[16];
        int[] at = new int[16];
        int depth = 0;
        char quote = 0;
        for (int i = lineStart; i < end; i++) {
            char ch = text.charAt(i);
            if (quote != 0) {
                if (ch == '\\') {
                    i++;
                } else if (ch == quote) {
                    quote = 0;
                }
                continue;
            }
            if (ch == '"' || ch == '\'' || ch == '`') {
                quote = ch;
            } else if (ch == '<') {
                i = pastTypeArguments(text, lineStart, i, end);
            } else if (ch == '(' || ch == '[' || ch == '{') {
                if (depth == opens.length) {
                    return null;
                }
                at[depth] = i;
                // a parenthesis with no name or closing bracket before it only groups
                opens[depth] = ch == '(' && !followsName(text, lineStart, i) ? 'g' : ch;
                commas[depth] = 0;
                depth++;
            } else if (ch == ')' || ch == ']' || ch == '}') {
                if (depth > 0) {
                    depth--;
                }
            } else if (ch == ',' && depth > 0) {
                commas[depth - 1]++;
            }
        }
        // a list, an object or a grouping still open is part of an argument of the call around it
        while (depth > 0 && opens[depth - 1] != '(') {
            depth--;
        }
        return depth == 0 ? null : new int[] {at[depth - 1], commas[depth - 1]};
    }

    // The closing bracket of the generic type arguments that open at `at`, whose commas
    // separate no arguments; `at` itself for a comparison. Type arguments stand right after a
    // name with a capital, or a dot, hold nothing but types, and are followed by what may
    // follow a type. `f(A < B, C > (d), ` is read as type arguments on purpose: with capitals
    // that is a constructor call in Kotlin, C++, Swift and Dart (`Pair<A, B>(d)`), which take no
    // `new`, and far likelier in any language than two constants compared and a parenthesis.
    private static int pastTypeArguments(String text, int lineStart, int at, int end) {
        int s = at;
        while (s > lineStart && Character.isJavaIdentifierPart(text.charAt(s - 1))) {
            s--;
        }
        boolean type = s < at ? text.charAt(s) >= 'A' && text.charAt(s) <= 'Z'
                : at > lineStart && text.charAt(at - 1) == '.';
        if (!type) {
            return at;
        }
        int depth = 0;
        for (int i = at; i < end; i++) {
            char c = text.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
                if (depth == 0) {
                    char next = i + 1 < text.length() ? text.charAt(i + 1) : ')';
                    return next == '\n' || "([{:.,) ".indexOf(next) >= 0 || s == at ? i : at;
                }
            } else if (!Character.isJavaIdentifierPart(c) && " ,.?[]&".indexOf(c) < 0) {
                return at;
            }
        }
        return at;
    }

    private static boolean followsName(String text, int from, int at) {
        int i = at - 1;
        if (i >= from && text.charAt(i) == '>') {
            // new ArrayList<String>(, but not a > (b
            return true;
        }
        while (i >= from && text.charAt(i) == ' ') {
            i--;
        }
        if (i < from) {
            return false;
        }
        char c = text.charAt(i);
        return isIdentPart(c) || c > 127 || c == ')' || c == ']';
    }

    @Override
    public void longPointerPress(int x, int y) {
        // a long press that began on the completion popup belongs to the popup
        if (pressOnCompletion || gutterLine > 0) {
            return;
        }
        super.longPointerPress(x, y);
        if (hoverEnabled) {
            requestHover(offsetAtPoint(x, y), x - getAbsoluteX(), y - getAbsoluteY());
        }
    }

    private boolean hoverDocumentation(int x, int y) {
        if (!hoverEnabled) {
            return false;
        }
        int off = offsetAtPoint(x, y);
        int start = identifierStart(off);
        if (off >= getDocument().length() || !isIdentPart(getDocument().charAt(off))) {
            hideHover();
            return true;
        }
        if (start != hoverWordStart) {
            hideHover();
            hoverWordStart = start;
            requestHover(off, x - getAbsoluteX(), y - getAbsoluteY());
        }
        return true;
    }

    // ---- popup painting ----

    private String hoverTooltip;
    private int hoverLocalX;
    private int hoverLocalY;

    @Override
    public void pointerHover(int[] x, int[] y) {
        if (x != null && x.length > 0 && diagnostics != null) {
            int off = offsetAtPoint(x[0], y[0]);
            int localX = x[0] - getAbsoluteX();
            String msg = diagnosticMessageAt(off, localX);
            if (msg != null) {
                hoverTooltip = msg;
                hoverLocalX = localX;
                hoverLocalY = y[0] - getAbsoluteY();
                docTooltip = false;
                // the word under it is asked about again once the pointer is back on it
                hoverPending = -1;
                hoverWordStart = -1;
                repaint();
                return;
            }
        }
        if (x != null && x.length > 0 && hoverDocumentation(x[0], y[0])) {
            return;
        }
        if (hoverTooltip != null) {
            hoverTooltip = null;
            repaint();
        }
    }

    private int diagnosticIconSize() {
        return Math.max(6, getLineHeight() / 2);
    }

    // where the icon of a diagnostic ends in the gutter; the line's number is right of it
    private int diagnosticIconRight() {
        return getEditorFont().charWidth('0') / 2 + diagnosticIconSize();
    }

    private String diagnosticMessageAt(int off, int localX) {
        int line = getDocument().lineOfOffset(off);
        boolean inGutter = localX < getContentLeftInset();
        for (CodeDiagnostic d : diagnostics) {
            if (d == null) {
                continue;
            }
            if (line < d.getLine() - 1 || line > d.getEndLine() - 1) {
                continue;
            }
            if (inGutter) {
                return d.getMessage();
            }
            int sOff = lineColToOffset(d.getLine(), d.getColumn());
            int eOff = lineColToOffset(d.getEndLine(), d.getEndColumn());
            if (off >= sOff && off < eOff) {
                return d.getMessage();
            }
        }
        return null;
    }

    private int lineColToOffset(int line1, int col1) {
        int line = clampI(line1 - 1, 0, getDocument().getLineCount() - 1);
        int base = getDocument().getLineStart(line);
        int max = getDocument().getLineEnd(line);
        return clampI(base + col1 - 1, base, max);
    }

    @Override
    public void paint(Graphics g) {
        super.paint(g);
        if (completionVisible && completionFiltered != null && !completionFiltered.isEmpty()) {
            paintCompletion(g);
        }
        if (signatureText != null) {
            paintSignature(g);
        }
        if (hoverTooltip != null) {
            paintTooltip(g);
        }
    }

    private void paintSignature(Graphics g) {
        Font f = getEditorFont();
        int pad = f.charWidth('m');
        int caret = getCaretOffset();
        int cl = getDocument().lineOfOffset(caret);
        int tw = Math.min(getWidth(), f.stringWidth(signatureText) + pad * 2);
        int th = f.getHeight() + pad;
        int tx = getX() + getContentLeftInset();
        int ty = getY() + lineTop(cl) - th;
        if (ty < getY()) {
            ty = getY() + lineTop(cl) + getLineHeight();
        }
        boolean dark = palette == ThemePalette.DARK; // NOPMD - intentional identity comparison
        g.setColor(dark ? 0x252526 : 0xf3f3f3);
        g.fillRect(tx, ty, tw, th);
        g.setColor(dark ? 0x454545 : 0xc0c0c0);
        g.drawRect(tx, ty, tw - 1, th - 1);
        g.setColor(palette.getForeground());
        g.setFont(f);
        g.drawString(signatureText, tx + pad, ty + pad / 2);
    }

    /// Splits a tooltip into its lines.
    private static List<String> tooltipLines(String text) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (at <= text.length() && out.size() < 12) {
            int nl = text.indexOf('\n', at);
            if (nl < 0) {
                out.add(text.substring(at));
                break;
            }
            out.add(text.substring(at, nl));
            at = nl + 1;
        }
        return out;
    }

    private void paintTooltip(Graphics g) {
        Font f = getEditorFont();
        int pad = f.charWidth('m');
        List<String> lines = tooltipLines(hoverTooltip);
        int widest = 0;
        for (String l : lines) {
            widest = Math.max(widest, f.stringWidth(l));
        }
        int tw = Math.min(getWidth(), widest + pad * 2);
        int th = f.getHeight() * lines.size() + pad;
        int tx = getX() + hoverLocalX;
        int ty = getY() + hoverLocalY + getLineHeight() / 2;
        if (tx + tw > getX() + getWidth()) {
            tx = getX() + getWidth() - tw;
        }
        if (tx < getX()) {
            tx = getX();
        }
        if (ty + th > getY() + getHeight()) {
            ty = getY() + hoverLocalY - th;
        }
        g.setColor(0x111111);
        g.fillRect(tx, ty, tw, th);
        g.setColor(0x454545);
        g.drawRect(tx, ty, tw - 1, th - 1);
        g.setColor(0xf0f0f0);
        g.setFont(f);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(lines.get(i), tx + pad, ty + pad / 2 + i * f.getHeight());
        }
    }

    private void paintCompletion(Graphics g) {
        Font f = getEditorFont();
        int lh = getLineHeight();
        int caret = getCaretOffset();
        int cl = getDocument().lineOfOffset(caret);
        int col = caret - getDocument().getLineStart(cl);
        String line = getDocument().getLineText(cl);
        if (col > line.length()) {
            col = line.length();
        }
        int px = getX() + getContentLeftInset() + f.substringWidth(line, 0, col) - getHorizontalScroll();
        int top = getY() + lineTop(cl);
        int visible = Math.min(completionFiltered.size(), 8);
        int itemH = lh;
        int boxW = 0;
        for (CodeCompletion cc : completionFiltered) {
            String d = cc.getDisplayText() != null ? cc.getDisplayText() : cc.getInsertText();
            if (d != null) {
                boxW = Math.max(boxW, f.stringWidth(d));
            }
        }
        boxW += f.charWidth('m') * 2;
        // A caret near the right edge would leave the proposals cut off there.
        px = Math.max(getX(), Math.min(px, getX() + getWidth() - boxW));
        int boxH = visible * itemH + 2;
        int boxY = top + lh;
        if (boxY + boxH > getY() + getHeight()) {
            boxY = top - boxH;
        }
        boolean dark = palette == ThemePalette.DARK; // NOPMD - intentional identity comparison
        int popupBg = dark ? 0x252526 : 0xffffff;
        int border = dark ? 0x454545 : 0xc0c0c0;
        g.setColor(popupBg);
        g.fillRect(px, boxY, boxW, boxH);
        g.setColor(border);
        g.drawRect(px, boxY, boxW - 1, boxH - 1);
        int start = 0;
        if (completionIndex >= visible) {
            start = completionIndex - visible + 1;
        }
        for (int i = 0; i < visible; i++) {
            int idx = start + i;
            if (idx >= completionFiltered.size()) {
                break;
            }
            CodeCompletion cc = completionFiltered.get(idx);
            int iy = boxY + 1 + i * itemH;
            if (idx == completionIndex) {
                g.setColor(palette.getSelection());
                g.fillRect(px + 1, iy, boxW - 2, itemH);
            }
            String d = cc.getDisplayText() != null ? cc.getDisplayText() : cc.getInsertText();
            g.setColor(palette.getForeground());
            g.drawString(d == null ? "" : d, px + f.charWidth('m'), iy);
        }
        // remember the popup bounds (component local) so touch taps can hit an item
        popupLocalX = px - getX();
        popupLocalY = boxY - getY();
        popupW = boxW;
        popupH = boxH;
        popupItemH = itemH;
        popupStart = start;
    }

    private int popupLocalX;
    private int popupLocalY;
    private int popupW;
    private int popupH;
    private int popupItemH = 1;
    private int popupStart;
    private boolean pressOnCompletion;
    // the line whose number is pressed, from 1, or 0; and where
    private int gutterLine;
    private int gutterX;
    private int gutterY;

    @Override
    public void pointerPressed(int x, int y) {
        int lx = x - getAbsoluteX();
        int ly = y - getAbsoluteY();
        // tap on the completion popup accepts the tapped proposal (touch has no arrow-key nav)
        if (completionVisible && completionFiltered != null && !completionFiltered.isEmpty()
                && popupItemH > 0 && lx >= popupLocalX && lx <= popupLocalX + popupW
                && ly >= popupLocalY && ly <= popupLocalY + popupH) {
            int idx = popupStart + (ly - popupLocalY) / popupItemH;
            if (idx >= 0 && idx < completionFiltered.size()) {
                completionIndex = idx;
                acceptCompletion();
            }
            pressOnCompletion = true;
            return;
        }
        pressOnCompletion = false;
        gutterLine = 0;
        dismissCompletion();
        // a click or tap on the line-number gutter toggles a breakpoint on that line, unless it
        // landed on a diagnostic icon, which keeps showing its message below
        if (showLineNumbers && !singleLine && lx >= 0 && lx < getStyle().getPaddingLeftNoRTL() + gutterWidth()) {
            int off = offsetAtPoint(x, y);
            if (diagnostics == null || lx >= diagnosticIconRight() || diagnosticMessageAt(off, lx) == null) {
                // it acts when it is let go of where it went down: a finger that moves
                // is scrolling
                gutterLine = getDocument().lineOfOffset(off) + 1;
                gutterX = x;
                gutterY = y;
                return;
            }
        }
        // tap on a squiggle / gutter icon shows its diagnostic (no hover on touch devices)
        if (diagnostics != null) {
            int off = offsetAtPoint(x, y);
            String msg = diagnosticMessageAt(off, lx);
            if (msg != null) {
                hoverTooltip = msg;
                hoverLocalX = lx;
                hoverLocalY = ly;
                repaint();
            } else if (hoverTooltip != null) {
                hoverTooltip = null;
                repaint();
            }
        }
        super.pointerPressed(x, y);
    }

    // The rest of a press on the proposals is not for the text under them: it would put the
    // caret there.

    @Override
    public void pointerDragged(int x, int y) {
        if (pressOnCompletion) {
            return;
        }
        if (gutterLine > 0) {
            int slop = Display.getInstance().convertToPixels(1.5f);
            if (Math.abs(x - gutterX) <= slop && Math.abs(y - gutterY) <= slop) {
                return;
            }
            // a drag after all, from where it went down
            gutterLine = 0;
            super.pointerPressed(gutterX, gutterY);
        }
        super.pointerDragged(x, y);
    }

    @Override
    public void pointerReleased(int x, int y) {
        if (pressOnCompletion) {
            pressOnCompletion = false;
            return;
        }
        if (gutterLine > 0) {
            int line = gutterLine;
            gutterLine = 0;
            if (host() != null) {
                host().fireEditorEvent("gutter", String.valueOf(line));
            }
            return;
        }
        super.pointerReleased(x, y);
    }

    // ---- key routing for completion ----

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == KEY_CODE_F4) {
            if (singleLine) {
                singleLineKey("f4");
            }
            return;
        }
        if (singleLine && singleLineVertical(Display.getInstance().getGameAction(keyCode))) {
            return;
        }
        if (completionVisible && navigateCompletion(Display.getInstance().getGameAction(keyCode))) {
            return;
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void keyRepeated(int keyCode) {
        if (singleLine && singleLineVertical(Display.getInstance().getGameAction(keyCode))) {
            return;
        }
        if (completionVisible && navigateCompletion(Display.getInstance().getGameAction(keyCode))) {
            return;
        }
        super.keyRepeated(keyCode);
    }

    @Override
    public void keyReleased(int keyCode) {
        if (keyCode == KEY_CODE_F4) {
            return;
        }
        if (singleLine && keyCode == 27) {
            // the host hears of it as well
            dismissHelp();
            singleLineKey("escape");
            return;
        }
        if (completionVisible) {
            if (keyCode == 27) {
                hideCompletion();
                return;
            }
            if (keyCode == 10 || keyCode == 13 || keyCode == 9) {
                acceptCompletion();
                return;
            }
        }
        if (keyCode == 27 && dismissHelp()) {
            return;
        }
        super.keyReleased(keyCode);
    }

    private boolean navigateCompletion(int action) {
        if (action == Display.GAME_UP) {
            completionIndex = Math.max(0, completionIndex - 1);
            repaint();
            return true;
        }
        if (action == Display.GAME_DOWN) {
            completionIndex = Math.min(completionFiltered.size() - 1, completionIndex + 1);
            repaint();
            return true;
        }
        return false;
    }

    @Override
    public void onKeyCommand(int command, int modifiers) {
        if (singleLine) {
            if (command == KEY_UP) {
                singleLineKey("up");
                return;
            }
            if (command == KEY_DOWN) {
                singleLineKey("down");
                return;
            }
            if (command == KEY_ESCAPE) {
                dismissHelp();
                singleLineKey("escape");
                return;
            }
        }
        if (completionVisible) {
            if (command == KEY_UP) {
                completionIndex = Math.max(0, completionIndex - 1);
                repaint();
                return;
            }
            if (command == KEY_DOWN) {
                completionIndex = Math.min(completionFiltered.size() - 1, completionIndex + 1);
                repaint();
                return;
            }
            if (command == KEY_ESCAPE) {
                hideCompletion();
                return;
            }
        }
        if (command == KEY_ESCAPE && dismissHelp()) {
            return;
        }
        super.onKeyCommand(command, modifiers);
    }

    @Override
    public void onEditorAction(int action) {
        if (singleLine && action == TextInputConfig.ACTION_DEFAULT) {
            singleLineKey("enter");
            return;
        }
        if (completionVisible && action == TextInputConfig.ACTION_DEFAULT) {
            acceptCompletion();
            return;
        }
        super.onEditorAction(action);
    }

    // ---- single line ----

    private boolean singleLine;

    /// Sets whether the editor holds one line, as a field in a form or a cell does. Enter,
    /// Tab, Shift+Tab, Escape and the up and down arrows are then reported to the host as a
    /// `"key"` event (`enter`, `tab`, `backtab`, `escape`, `up`, `down`) and change nothing
    /// in the text, line numbers are hidden, and a line break pasted or typed in becomes a
    /// space.
    ///
    /// #### Parameters
    ///
    /// - `singleLine`: true for one line
    public void setSingleLine(boolean singleLine) {
        this.singleLine = singleLine;
        if (singleLine) {
            setShowLineNumbers(false);
            String text = getDocument().getText();
            if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                replaceRange(0, getDocument().length(), text, false);
            }
        }
    }

    /// Whether the editor holds one line.
    ///
    /// #### Returns
    ///
    /// true for one line
    public boolean isSingleLine() {
        return singleLine;
    }

    private boolean singleLineKey(String key) {
        if (host() != null) {
            host().fireEditorEvent("key", key);
        }
        return true;
    }

    private boolean singleLineVertical(int action) {
        if (action == Display.GAME_UP) {
            return singleLineKey("up");
        }
        if (action == Display.GAME_DOWN) {
            return singleLineKey("down");
        }
        return false;
    }

    private static boolean isIdentPart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '$';
    }

    private static int clampI(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        if (v > hi) {
            return hi;
        }
        return v;
    }

    /// One line tall in single-line mode, the size of a text field; otherwise the editor's
    /// usual several lines.
    @Override
    protected Dimension calcPreferredSize() {
        Dimension d = super.calcPreferredSize();
        if (singleLine) {
            d.setHeight(getLineHeight() + getStyle().getPaddingTop() + getStyle().getPaddingBottom());
        }
        return d;
    }

}
