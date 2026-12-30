/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.ui;

import com.codename1.ui.editor.CodePureEditor;
import com.codename1.ui.editor.PureEditor;
import com.codename1.ui.editor.SyntaxHighlighter;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.SuccessCallback;

import java.util.Hashtable;
import java.util.List;

/// An IDE style source code editor with syntax highlighting, a line-number gutter and asynchronous
/// code completion.
///
/// `CodeEditor` is built for editing source code on both touch devices (with the virtual keyboard) and
/// desktops (with a physical keyboard). Code completion is driven by a `CodeCompletionProvider`, which
/// can resolve proposals locally or from a remote language server.
///
/// Like `RichTextArea`, ports with low-level text input use the pure Codename One text engine
/// (`com.codename1.ui.editor`) with a built-in incremental syntax highlighter. Ports without that input
/// contract use an editable `BrowserComponent` fallback, and a port can transparently supply a native
/// code editor instead.
///
/// #### Example
///
/// ```java
/// CodeEditor editor = new CodeEditor();
/// editor.setLanguage("java");
/// editor.setText("public class Main {\n\n}");
/// editor.setCompletionProvider((ed, code, cursor, results) -> {
///     List<CodeCompletion> out = new ArrayList<>();
///     out.add(new CodeCompletion("System.out.println(", "System.out.println()").setType("method"));
///     results.onSucess(out);
/// });
/// form.add(BorderLayout.CENTER, editor);
/// ```
public class CodeEditor extends AbstractEditorComponent {
    private static final Hashtable<String, SyntaxHighlighter> syntaxHighlighters =
            new Hashtable<String, SyntaxHighlighter>();
    private String language = "text";
    private String theme = "light";
    private boolean showLineNumbers = true;
    private int tabSize = 4;
    private CodeCompletionProvider completionProvider;
    private CodeHoverProvider hoverProvider;
    private CodeSignatureHelpProvider signatureHelpProvider;
    private final EventDispatcher protectedEditListeners = new EventDispatcher();
    private final EventDispatcher keyListeners = new EventDispatcher();
    private final EventDispatcher caretListeners = new EventDispatcher();
    private final EventDispatcher breakpointListeners = new EventDispatcher();
    private boolean singleLine;

    /// Enter or the keyboard's action key, in an editor of one line. See `#setSingleLine(boolean)`.
    public static final int KEY_ENTER = 1;
    /// Tab, in an editor of one line.
    public static final int KEY_TAB = 2;
    /// Shift+Tab, in an editor of one line.
    public static final int KEY_BACK_TAB = 3;
    /// Escape, in an editor of one line.
    public static final int KEY_ESCAPE = 4;
    /// The up arrow, in an editor of one line.
    public static final int KEY_UP = 5;
    /// The down arrow, in an editor of one line.
    public static final int KEY_DOWN = 6;
    /// F4, in an editor of one line, on a port with a keyboard that delivers it.
    public static final int KEY_F4 = 7;

    /// Creates an empty code editor.
    public CodeEditor() {
        super("CodeEditor");
    }

    /// Creates a code editor initialized with the supplied source and language.
    ///
    /// #### Parameters
    ///
    /// - `language`: the language id used for syntax highlighting (e.g. `"java"`, `"javascript"`,
    ///   `"kotlin"`, `"css"`, `"xml"`, `"json"`, `"python"`, `"vb"` for VBA and StarBasic)
    ///
    /// - `text`: the initial source code
    public CodeEditor(String language, String text) {
        this();
        setLanguage(language);
        setText(text);
    }

    @Override
    String getEditorType() {
        return "code";
    }

    @Override
    PureEditor createPureEditor() {
        return new CodePureEditor(this, getEditorType());
    }

    /// Replaces the entire editor content.
    ///
    /// #### Parameters
    ///
    /// - `text`: the source code
    public void setText(String text) {
        command("setText", text == null ? "" : text);
    }

    /// Retrieves the current source code. The callback is invoked on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the source code
    public void getText(SuccessCallback<String> callback) {
        query("getText", null, callback);
    }

    /// Sets the language used for syntax highlighting.
    ///
    /// #### Parameters
    ///
    /// - `language`: the language id (e.g. `"java"`, `"javascript"`, `"kotlin"`, `"css"`, `"xml"`,
    ///   `"json"`, `"python"`)
    public void setLanguage(String language) {
        this.language = language == null ? "text" : language;
        command("setLanguage", this.language);
    }

    /// Returns the current highlighting language id.
    public String getLanguage() {
        return language;
    }

    /// Registers a syntax highlighter for a language id. Registration is global and affects existing
    /// editors the next time their language is set. Passing null removes a previous registration.
    public static void registerSyntaxHighlighter(String language, SyntaxHighlighter highlighter) {
        String id = normalizeLanguage(language);
        if (highlighter == null) {
            syntaxHighlighters.remove(id);
        } else {
            syntaxHighlighters.put(id, highlighter);
        }
    }

    /// Returns the third-party syntax highlighter registered for a language, or null.
    public static SyntaxHighlighter getRegisteredSyntaxHighlighter(String language) {
        return syntaxHighlighters.get(normalizeLanguage(language));
    }

    private static String normalizeLanguage(String language) {
        return language == null ? "text" : language.trim().toLowerCase();
    }

    /// Sets the color theme. Currently `"light"` and `"dark"` are supported.
    ///
    /// #### Parameters
    ///
    /// - `theme`: the theme id
    public void setTheme(String theme) {
        this.theme = theme == null ? "light" : theme;
        command("setTheme", this.theme);
    }

    /// Returns the current theme id.
    public String getTheme() {
        return theme;
    }

    /// Shows or hides the line-number gutter.
    ///
    /// #### Parameters
    ///
    /// - `show`: true to show line numbers
    public void setShowLineNumbers(boolean show) {
        this.showLineNumbers = show;
        command("setLineNumbers", show ? "1" : "0");
    }

    /// Sets the size of the code font in device independent pixels; 0 restores the
    /// size the component's style gives.
    ///
    /// #### Parameters
    ///
    /// - `dips`: the size, or 0
    public void setFontSizeDips(int dips) {
        command("setFontSize", String.valueOf(dips));
    }

    /// Returns true if the line-number gutter is shown.
    public boolean isShowLineNumbers() {
        return showLineNumbers;
    }

    /// Sets the number of spaces inserted for a tab / used for indentation.
    ///
    /// #### Parameters
    ///
    /// - `tabSize`: the indentation width in spaces
    public void setTabSize(int tabSize) {
        this.tabSize = tabSize;
        command("setTabSize", String.valueOf(tabSize));
    }

    /// Returns the indentation width in spaces.
    public int getTabSize() {
        return tabSize;
    }

    /// Makes the editor read-only or editable. This is a convenience around
    /// `AbstractEditorComponent#setEditable(boolean)`.
    ///
    /// #### Parameters
    ///
    /// - `readOnly`: true to prevent editing
    public void setReadOnly(boolean readOnly) {
        setEditable(!readOnly);
    }

    /// Returns true when the editor is read-only.
    public boolean isReadOnly() {
        return !isEditable();
    }

    /// Inserts text at the current caret position, replacing any active selection.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to insert
    public void insertAtCursor(String text) {
        command("insertText", text);
    }

    /// Protects all text between matching marker lines from editing. This is intended for generated
    /// source previews that contain explicit user-editable regions. Passing null clears protection.
    public void setProtectedRegionMarkers(String startMarker, String endMarker) {
        command("setProtectedMarkers", startMarker == null || endMarker == null
                ? "" : startMarker + "\n" + endMarker);
    }

    /// Registers a listener notified when an edit is refused because it falls inside a protected
    /// region. Without it a protected region is silent, and one covering most of the document is
    /// indistinguishable from an editor that ignores the keyboard. The event source is this editor
    /// and the event is fired on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `listener`: invoked once per refused edit
    public void addProtectedEditListener(ActionListener listener) {
        protectedEditListeners.addListener(listener);
    }

    /// Removes a listener added by `#addProtectedEditListener(ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener to remove
    public void removeProtectedEditListener(ActionListener listener) {
        protectedEditListeners.removeListener(listener);
    }

    /// Moves the caret to a character offset, clamped by the editor backend to the document bounds.
    public void setCursorPosition(int offset) {
        command("setCursor", String.valueOf(Math.max(0, offset)));
    }

    /// Retrieves the current caret character offset. The callback is invoked on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the caret offset as an Integer
    public void getCursorPosition(final SuccessCallback<Integer> callback) {
        query("getCursor", null, new StringToIntCallback(callback));
    }

    private static final class StringToIntCallback implements SuccessCallback<String> {
        private final SuccessCallback<Integer> delegate;

        StringToIntCallback(SuccessCallback<Integer> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void onSucess(String value) {
            int v = 0;
            try {
                if (value != null && value.length() > 0) {
                    v = Integer.parseInt(value.trim());
                }
            } catch (NumberFormatException err) {
                v = 0;
            }
            delegate.onSucess(Integer.valueOf(v));
        }
    }

    /// Sets the diagnostics (errors / warnings / hints) displayed in the editor as squiggly underlines,
    /// gutter markers and tooltips. Pass an empty list (or null) to clear all diagnostics.
    ///
    /// #### Parameters
    ///
    /// - `diagnostics`: the diagnostics to display
    public void setDiagnostics(List<CodeDiagnostic> diagnostics) {
        command("setDiagnostics", diagnosticsJson(diagnostics));
    }

    /// Paints bands of whole lines behind the text, replacing any set before; pass an empty list
    /// (or null) to clear them. Useful to show what a change touched or which lines a tool is
    /// pointing at. A port's native editor may not support bands and then ignores them.
    ///
    /// #### Parameters
    ///
    /// - `highlights`: the bands to paint
    public void setLineHighlights(List<CodeLineHighlight> highlights) {
        StringBuilder sb = new StringBuilder("[");
        if (highlights != null) {
            for (CodeLineHighlight h : highlights) {
                if (h == null) {
                    continue;
                }
                if (sb.length() > 1) {
                    sb.append(',');
                }
                sb.append("{\"l\":").append(h.getStartLine())
                    .append(",\"el\":").append(h.getEndLine())
                    .append(",\"c\":").append(h.getColor())
                    .append(",\"a\":").append(h.getAlpha())
                    .append('}');
            }
        }
        sb.append(']');
        command("setLineHighlights", sb.toString());
    }

    /// Scrolls so that a line is in view, with the caret at its start, as a go-to-line command does.
    /// A line past the end of the document goes to the last line.
    ///
    /// #### Parameters
    ///
    /// - `line`: the 1-based line
    public void scrollToLine(int line) {
        command("scrollToLine", String.valueOf(Math.max(1, line)));
    }

    /// Scrolls the least distance that brings a character offset into view, and not at all
    /// while it is already in view. Unlike `#scrollToLine(int)` the caret stays where it is,
    /// so a view kept in step with another one can follow it without taking its place.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the character offset
    public void revealOffset(int offset) {
        command("revealOffset", String.valueOf(Math.max(0, offset)));
    }

    /// Shows a passive second caret: a thin translucent bar that does not blink, marking
    /// where another view of the same text is, such as the page beside a markup source.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the character offset, or -1 to hide it
    ///
    /// - `color`: the bar's RGB colour
    public void setGhostCaret(int offset, int color) {
        command("ghostCaret", offset + "," + (color & 0xffffff));
    }

    /// Retrieves the offset of the passive caret, -1 when none shows. The callback is
    /// invoked on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the offset
    public void getGhostCaret(SuccessCallback<Integer> callback) {
        query("ghostCaret", null, new StringToIntCallback(callback));
    }

    /// Retrieves the vertical scroll position in pixels. The callback is invoked on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the position
    public void getEditorScrollY(SuccessCallback<Integer> callback) {
        query("scrollY", null, new StringToIntCallback(callback));
    }

    /// Sets the vertical scroll position in pixels, clamped to the content. Replacing the
    /// text scrolls to the top; a view that rewrites its text from another one puts the
    /// scroll back with this so the reader is not moved.
    ///
    /// #### Parameters
    ///
    /// - `y`: the position
    public void setEditorScrollY(int y) {
        command("setScrollY", String.valueOf(Math.max(0, y)));
    }

    /// Adds a listener told whenever the caret moves, by the user, by an edit or by code.
    /// The event's source is this editor; `#getCursorPosition(SuccessCallback)` answers
    /// where it went.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addCaretListener(ActionListener l) {
        caretListeners.addListener(l);
    }

    /// Removes a listener added with `#addCaretListener(ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeCaretListener(ActionListener l) {
        caretListeners.removeListener(l);
    }

    private static String diagnosticsJson(List<CodeDiagnostic> diagnostics) {
        StringBuilder sb = new StringBuilder("[");
        if (diagnostics != null) {
            for (CodeDiagnostic d : diagnostics) {
                if (d == null) {
                    continue;
                }
                if (sb.length() > 1) {
                    sb.append(",");
                }
                sb.append("{\"l\":").append(d.getLine())
                    .append(",\"c\":").append(d.getColumn())
                    .append(",\"el\":").append(d.getEndLine())
                    .append(",\"ec\":").append(d.getEndColumn())
                    .append(",\"s\":\"").append(jsonEscape(d.getSeverity()))
                    .append("\",\"m\":\"").append(jsonEscape(d.getMessage()))
                    .append("\"}");
            }
        }
        sb.append("]");
        return sb.toString();
    }

    /// Sets the provider that supplies code completion proposals. Passing null disables completion.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the completion provider, or null to disable completion
    public void setCompletionProvider(CodeCompletionProvider provider) {
        this.completionProvider = provider;
        command("setCompletionEnabled", provider != null ? "1" : "0");
    }

    /// Sets whether the editor holds one line, as a field does: the editor of a spreadsheet
    /// cell or a search box. Enter, Tab, Shift+Tab, Escape and the up and down arrows then
    /// change nothing in the text; each is reported to the listeners of
    /// `#addKeyListener(ActionListener)` instead, which decide what it does (end the edit,
    /// move to the next field, pick from a list the application shows). Line numbers are
    /// hidden, and a line break typed, pasted or set becomes a space.
    ///
    /// #### Parameters
    ///
    /// - `singleLine`: true for one line
    public void setSingleLine(boolean singleLine) {
        this.singleLine = singleLine;
        if (singleLine) {
            showLineNumbers = false;
        }
        command("setSingleLine", singleLine ? "1" : "0");
    }

    /// Whether the editor holds one line.
    ///
    /// #### Returns
    ///
    /// true when it was set to one line
    public boolean isSingleLine() {
        return singleLine;
    }

    /// Adds a listener told of the keys an editor of one line leaves to the application. The
    /// event's `ActionEvent#getKeyEvent()` is one of `#KEY_ENTER`, `#KEY_TAB`,
    /// `#KEY_BACK_TAB`, `#KEY_ESCAPE`, `#KEY_UP`, `#KEY_DOWN` and `#KEY_F4`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addKeyListener(ActionListener l) {
        keyListeners.addListener(l);
    }

    /// Adds a listener told when the person clicks or taps the line-number gutter, the
    /// gesture that toggles a breakpoint in an IDE. The editor keeps no breakpoints itself:
    /// the listener toggles its own and shows them, typically with
    /// `#setLineHighlights(List)`. The event's `getKeyEvent()` is the 1-based line.
    /// A tap on a diagnostic icon in the gutter shows the diagnostic instead.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addBreakpointListener(ActionListener l) {
        breakpointListeners.addListener(l);
    }

    /// Removes a listener added with `#addBreakpointListener(ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeBreakpointListener(ActionListener l) {
        breakpointListeners.removeListener(l);
    }

    /// Removes a listener added with `#addKeyListener(ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeKeyListener(ActionListener l) {
        keyListeners.removeListener(l);
    }

    /// Retrieves the selection: its start and end offsets and the selected text. With nothing
    /// selected both offsets are the caret's and the text is empty. The callback is invoked on the
    /// EDT.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the selection
    public void getSelection(final SuccessCallback<CodeSelection> callback) {
        query("getSelection", null, new SelectionCallback(callback));
    }

    private static final class SelectionCallback implements SuccessCallback<String> {
        private final SuccessCallback<CodeSelection> delegate;

        SelectionCallback(SuccessCallback<CodeSelection> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void onSucess(String value) {
            delegate.onSucess(CodeSelection.parse(value));
        }
    }

    /// Sets the provider of hover documentation: resting the mouse on a word, or long-pressing it
    /// on a touch screen, shows the text the provider gives for that offset in a popup. Passing
    /// null turns hover documentation off.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the hover provider, or null
    public void setHoverProvider(CodeHoverProvider provider) {
        this.hoverProvider = provider;
        command("setHoverEnabled", provider != null ? "1" : "0");
    }

    /// Returns the hover documentation provider, or null if none is set.
    ///
    /// #### Returns
    ///
    /// the provider
    public CodeHoverProvider getHoverProvider() {
        return hoverProvider;
    }

    /// Sets the provider of signature help: while the caret is inside the parentheses of a call,
    /// the signature the provider gives is shown above the line. Passing null turns it off.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the signature help provider, or null
    public void setSignatureHelpProvider(CodeSignatureHelpProvider provider) {
        this.signatureHelpProvider = provider;
        command("setSignatureHelpEnabled", provider != null ? "1" : "0");
    }

    /// Returns the signature help provider, or null if none is set.
    ///
    /// #### Returns
    ///
    /// the provider
    public CodeSignatureHelpProvider getSignatureHelpProvider() {
        return signatureHelpProvider;
    }

    /// Returns the current completion provider, or null if none is set.
    public CodeCompletionProvider getCompletionProvider() {
        return completionProvider;
    }

    @Override
    void onEditorEvent(String type, String value) {
        if ("complete".equals(type)) {
            handleCompletionRequest(value);
            return;
        }
        if ("hover".equals(type) || "signature".equals(type)) {
            handleDocRequest("hover".equals(type), value);
            return;
        }
        if ("caret".equals(type)) {
            caretListeners.fireActionEvent(new ActionEvent(this));
            return;
        }
        if ("key".equals(type)) {
            int key = "enter".equals(value) ? KEY_ENTER : "tab".equals(value) ? KEY_TAB
                    : "backtab".equals(value) ? KEY_BACK_TAB : "escape".equals(value) ? KEY_ESCAPE
                    : "up".equals(value) ? KEY_UP : "down".equals(value) ? KEY_DOWN
                    : "f4".equals(value) ? KEY_F4 : 0;
            if (key != 0) {
                keyListeners.fireActionEvent(new ActionEvent(this, key));
            }
            return;
        }
        if ("gutter".equals(type)) {
            int line = 0;
            for (int i = 0; value != null && i < value.length(); i++) {
                char c = value.charAt(i);
                if (c < '0' || c > '9') {
                    return;
                }
                line = line * 10 + (c - '0');
            }
            if (line > 0) {
                breakpointListeners.fireActionEvent(new ActionEvent(this, line));
            }
            return;
        }
        if ("protectedEdit".equals(type)) {
            protectedEditListeners.fireActionEvent(new ActionEvent(this));
            return;
        }
        super.onEditorEvent(type, value);
    }

    /// Hands a provider's answer to the editor on the EDT: a provider that asked a language
    /// server answers from whatever thread the reply came in on.
    private void answer(final String name, final String arg) {
        if (CN.isEdt()) {
            command(name, arg);
            return;
        }
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                command(name, arg);
            }
        });
    }

    private void handleDocRequest(final boolean hover, String value) {
        final CodeHoverProvider hovers = hoverProvider;
        final CodeSignatureHelpProvider signatures = signatureHelpProvider;
        if (value == null || (hover ? hovers == null : signatures == null)) {
            return;
        }
        int colon = value.indexOf(':');
        if (colon < 0) {
            return;
        }
        final String reqId = value.substring(0, colon);
        int c;
        try {
            c = Integer.parseInt(value.substring(colon + 1).trim());
        } catch (NumberFormatException err) {
            c = 0;
        }
        final int offset = c;
        getText(new SuccessCallback<String>() {
            @Override
            public void onSucess(String code) {
                final String safeCode = code == null ? "" : code;
                SuccessCallback<String> answer = new SuccessCallback<String>() {
                    @Override
                    public void onSucess(String text) {
                        answer(hover ? "showHover" : "showSignature", reqId + ":" + (text == null ? "" : text));
                    }
                };
                if (hover) {
                    hovers.getHover(CodeEditor.this, safeCode, offset, answer);
                } else {
                    signatures.getSignatureHelp(CodeEditor.this, safeCode, offset,
                            com.codename1.ui.editor.CodeView.callArgumentIndex(safeCode, offset), answer);
                }
            }
        });
    }

    private void handleCompletionRequest(String value) {
        final CodeCompletionProvider provider = completionProvider;
        if (provider == null || value == null) {
            return;
        }
        int colon = value.indexOf(':');
        if (colon < 0) {
            return;
        }
        final String reqId = value.substring(0, colon);
        final int cursor;
        int c;
        try {
            c = Integer.parseInt(value.substring(colon + 1).trim());
        } catch (NumberFormatException err) {
            c = 0;
        }
        cursor = c;
        getText(new SuccessCallback<String>() {
            @Override
            public void onSucess(String code) {
                final String safeCode = code == null ? "" : code;
                provider.getCompletions(CodeEditor.this, safeCode, cursor, new SuccessCallback<List<CodeCompletion>>() {
                    @Override
                    public void onSucess(List<CodeCompletion> results) {
                        answer("showCompletions", reqId + ":" + toJson(results));
                    }
                });
            }
        });
    }

    private static String toJson(List<CodeCompletion> items) {
        StringBuilder sb = new StringBuilder("[");
        if (items != null) {
            for (CodeCompletion cc : items) {
                if (cc == null) {
                    continue;
                }
                if (sb.length() > 1) {
                    sb.append(",");
                }
                sb.append("{\"d\":\"").append(jsonEscape(cc.getDisplayText()))
                    .append("\",\"i\":\"").append(jsonEscape(cc.getInsertText()))
                    .append("\",\"t\":\"").append(jsonEscape(cc.getType()))
                    .append("\",\"x\":\"").append(jsonEscape(cc.getDetail()))
                    .append("\"}");
            }
        }
        sb.append("]");
        return sb.toString();
    }

    private static String jsonEscape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        String hex = Integer.toHexString(ch);
                        sb.append("\\u");
                        for (int p = hex.length(); p < 4; p++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(ch);
                    }
                    break;
            }
        }
        return sb.toString();
    }

}
