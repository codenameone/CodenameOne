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

import com.codename1.components.SplitPane;
import com.codename1.ui.CN;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.editor.LatexSyntax;
import com.codename1.ui.editor.MarkupSyntax;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.UITimer;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentListener;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentReconciler;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Source;
import com.codename1.wordprocessing.TextPosition;
import java.util.ArrayList;
import java.util.List;

/// A Markdown or AsciiDoc document shown as a page, as source, or as both side by side.
///
/// Both panes edit the same `DocumentModel`, so a person can type in either and see the
/// other follow, and two collaborators can each pick the pane they like: the model is
/// what is shared. Source edits are parsed after a short pause and reconciled into the
/// model block by block (`DocumentReconciler`), which keeps the ids collaboration is
/// anchored to. Model edits -- typing on the page, or a collaborator's -- rewrite the
/// source, holding the caret where it was, unless the source has typing that has not
/// been parsed yet; that typing wins and the source catches up right after.
public final class MarkupPane extends Container {
    /// Which panes are showing.
    public enum Mode {
        /// The formatted page only.
        PAGE,
        /// Source on the left, page on the right.
        SPLIT,
        /// The source only.
        SOURCE
    }

    private static final int PARSE_DELAY = 300;

    private final DocumentModel model;
    private final DocumentView view;
    private final CodeEditor source;
    private Document.Format format;
    private DocumentReconciler reconciler;
    private Mode mode;
    private String lastText = "";
    private boolean fromSource;
    private boolean settingText;
    private boolean dirty;
    // the BibTeX database a LaTeX source is reparsed against, or null
    private String bib;
    private boolean stale;
    private UITimer pending;
    private Runnable modeListener;
    private MarkupPositions map;
    private Document mapDoc;
    private String mapText;

    static {
        MarkupSyntax.register();
        LatexSyntax.register();
    }

    /// A pane over `view`, in page mode.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document
    ///
    /// - `view`: the page view of the document
    ///
    /// - `format`: `Document.Format.MARKDOWN` or `Document.Format.ASCIIDOC`
    public MarkupPane(DocumentModel model, DocumentView view, Document.Format format) {
        super(new BorderLayout());
        this.model = model;
        this.view = view;
        // No initial text. The editor's backend starts on the next EDT cycle and replays its
        // queued commands then; a setText("") among them reported a change outside the
        // settingText guard, which read as typing in the source. That marked the source
        // dirty, every page edit for the next PARSE_DELAY (forever, when the timer was bound
        // to the screen being left) was parked as "stale" and never written to the source,
        // and the next real keystroke in the source parsed those page edits away again.
        source = new CodeEditor();
        source.setLanguage(language(format));
        source.setShowLineNumbers(true);
        source.setUIID("MarkupSource");
        source.setAccessibilityText("Source");
        // the code view's own style is the default font, far smaller than the page's text
        source.setFontSizeDips(3);
        followTheme();
        source.addChangeListener(e -> sourceChanged());
        source.addCaretListener(e -> sourceCaretMoved());
        view.addCaretListener(e -> pageCaretMoved());
        model.addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(DocumentModel m, Document before, Document after) {
                modelChanged();
            }
        });
        setFormat(format);
        setMode(defaultMode(format, isWide()));
    }

    /// The panes a markup document opens with: the source beside the page wherever there is
    /// room for both, the page alone on a phone (the mode toggle switches).
    ///
    /// #### Parameters
    ///
    /// - `f`: the markup format
    ///
    /// - `wide`: whether the screen is a desktop or a wide tablet
    ///
    /// #### Returns
    ///
    /// the mode
    static Mode defaultMode(Document.Format f, boolean wide) {
        boolean markup = f == Document.Format.MARKDOWN || f == Document.Format.ASCIIDOC
                || f == Document.Format.TEX;
        return markup && wide ? Mode.SPLIT : Mode.PAGE;
    }

    // a desktop, or a tablet at least 15 cm across as it is held now
    private static boolean isWide() {
        if (CN.isDesktop()) {
            return true;
        }
        return CN.isTablet() && CN.getDisplayWidth() >= CN.convertToPixels(150);
    }

    private static String language(Document.Format f) {
        if (f == Document.Format.TEX) {
            return "latex";
        }
        return f == Document.Format.MARKDOWN ? MarkupSyntax.MARKDOWN : MarkupSyntax.ASCIIDOC;
    }

    /// The diagnostics for `text` in format `f`. LaTeX gets its own checks, with citations
    /// held to the keys of `doc`'s sources when it has any; Markdown's would flag every
    /// backslash command.
    static List<CodeDiagnostic> diagnostics(String text, Document.Format f, Document doc) {
        if (f != Document.Format.TEX) {
            return MarkupSyntax.validate(text, language(f));
        }
        List<String> keys = null;
        if (doc != null && !doc.sources.isEmpty()) {
            keys = new ArrayList<String>();
            for (Source s : doc.sources) {
                keys.add(s.tag);
            }
        }
        return LatexSyntax.validate(text, keys);
    }

    /// Sets the BibTeX database a LaTeX source is reparsed against.
    ///
    /// #### Parameters
    ///
    /// - `value`: the BibTeX source, or null for none
    void setBib(String value) {
        bib = value;
    }

    /// The markup format the source is written in.
    ///
    /// #### Returns
    ///
    /// the format
    public Document.Format getFormat() {
        return format;
    }

    /// Changes the markup format, rewriting the source from the document.
    ///
    /// #### Parameters
    ///
    /// - `value`: `Document.Format.MARKDOWN` or `Document.Format.ASCIIDOC`
    public void setFormat(Document.Format value) {
        format = value;
        reconciler = new DocumentReconciler(value);
        source.setLanguage(language(value));
        lastText = null;
        regenerate();
    }

    /// The panes showing.
    ///
    /// #### Returns
    ///
    /// the mode
    public Mode getMode() {
        return mode;
    }

    /// Shows the page, the source, or both.
    ///
    /// #### Parameters
    ///
    /// - `value`: the mode
    public void setMode(Mode value) {
        if (value == mode) {
            return;
        }
        // leaving the source with unparsed typing: parse it now, nothing is dropped
        if (dirty) {
            flush();
        }
        mode = value;
        // the mirrored carets belong to the side by side view alone
        view.setGhostCaret(null, 0);
        source.setGhostCaret(-1, 0);
        removeAll();
        if (view.getParent() != null) {
            view.remove();
        }
        if (source.getParent() != null) {
            source.remove();
        }
        if (value == Mode.PAGE) {
            add(BorderLayout.CENTER, view);
        } else if (value == Mode.SOURCE) {
            add(BorderLayout.CENTER, source);
        } else {
            add(BorderLayout.CENTER, new SplitPane(new SplitPane.Settings(SplitPane.HORIZONTAL_SPLIT, "20%", "50%", "80%")
                    .showExpandCollapseButtons(false), source, view));
        }
        revalidate();
        if (value == Mode.SPLIT) {
            syncFromPage();
        }
        if (modeListener != null) {
            modeListener.run();
        }
    }

    /// Called whenever the mode changes, for tool bars that show it.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback, or null
    public void setModeListener(Runnable r) {
        modeListener = r;
    }

    /// The source editor.
    ///
    /// #### Returns
    ///
    /// the editor
    public CodeEditor getSource() {
        return source;
    }

    private void sourceChanged() {
        if (settingText) {
            return;
        }
        dirty = true;
        if (pending != null) {
            pending.cancel();
        }
        // bound to the pane's own screen when it has one: the current top level may be a
        // screen that is about to be left, and a timer on it would never fire
        Form f = getComponentForm();
        pending = f != null ? UITimer.timer(PARSE_DELAY, false, f, () -> flush())
                : UITimer.timer(PARSE_DELAY, false, () -> flush());
    }

    /// Parses the source now and brings the document in line with it.
    public void flush() {
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        // Only an edit in the source pane may change the page. Read otherwise, a
        // source editor still loading its text answers "" and the save that
        // flushes it would empty the document.
        if (!dirty) {
            return;
        }
        source.getText(text -> applySource(text));
    }

    void applySource(String text) {
        dirty = false;
        source.setDiagnostics(diagnostics(text, format, model.getDocument()));
        if (text.equals(lastText)) {
            // nothing typed after all; page edits parked meanwhile still go to the source
            if (stale) {
                stale = false;
                regenerate();
            }
            syncFromSource();
            return;
        }
        lastText = text;
        Document parsed;
        try {
            // LaTeX keeps its database, so citations and the references stay resolved
            parsed = format == Document.Format.TEX && bib != null
                    ? Document.fromTex(text, bib, null) : Document.fromString(text, format);
        } catch (java.io.IOException ex) {
            // the diagnostics above say what is wrong; the page keeps its last good state
            return;
        }
        fromSource = true;
        try {
            reconciler.apply(model, parsed);
        } finally {
            fromSource = false;
        }
        if (stale) {
            stale = false;
            regenerate();
        }
        syncFromSource();
    }

    private void modelChanged() {
        if (fromSource) {
            return;
        }
        if (dirty) {
            stale = true;
            return;
        }
        regenerate();
    }

    private void regenerate() {
        final String text = model.getDocument().toString(format);
        if (text.equals(lastText)) {
            return;
        }
        final String old = lastText == null ? "" : lastText;
        lastText = text;
        source.getCursorPosition(pos -> source.getEditorScrollY(scroll -> {
            settingText = true;
            try {
                // replacing the text scrolls to the top and moving the caret scrolls to it:
                // put the reader back where they were, the ghost reveal below moves it only
                // if the edit left their view
                source.setText(text);
                source.setCursorPosition(moveCaret(pos == null ? 0 : pos, old, text));
                source.setEditorScrollY(scroll == null ? 0 : scroll.intValue());
            } finally {
                settingText = false;
            }
            source.setDiagnostics(diagnostics(text, format, model.getDocument()));
            syncFromPage();
        }));
    }

    // ---- the ghost caret and scroll sync ----

    /// The position map between the source as it stands and the document, rebuilt only when
    /// either changed.
    MarkupPositions positions() {
        Document d = model.getDocument();
        String text = lastText == null ? "" : lastText;
        if (map == null || mapDoc != d || !text.equals(mapText)) { //NOPMD CompareObjectsWithEquals - a document is immutable; a new one is a new instance
            map = MarkupPositions.build(model, text, format);
            mapDoc = d;
            mapText = text;
        }
        return map;
    }

    private boolean sourceActive() {
        Form f = getComponentForm();
        Component c = f == null ? null : f.getFocused();
        while (c != null) {
            if (c == source) { //NOPMD CompareObjectsWithEquals - is it this very editor
                return true;
            }
            c = c.getParent();
        }
        return false;
    }

    private void pageCaretMoved() {
        // the page moving its caret because the source was parsed into it is not the page
        // leading; nor is anything while the source has the keyboard
        if (fromSource || mode != Mode.SPLIT || sourceActive()) {
            return;
        }
        syncFromPage();
    }

    private void sourceCaretMoved() {
        // the source's caret moved by regenerate() follows the page, it does not lead it
        if (settingText || mode != Mode.SPLIT || view.hasFocus()) {
            return;
        }
        syncFromSource();
    }

    /// The page leads: its caret is mirrored as a ghost in the source, which scrolls only if
    /// that ghost left its view.
    void syncFromPage() {
        if (mode != Mode.SPLIT || sourceActive() || dirty) {
            return;
        }
        int at = positions().toSource(view.getCaret());
        source.setGhostCaret(at, accent());
        view.setGhostCaret(null, 0);
        if (at >= 0) {
            source.revealOffset(at);
        }
    }

    /// The source leads: its caret is mirrored as a ghost on the page, which scrolls only if
    /// that ghost left its view.
    void syncFromSource() {
        if (mode != Mode.SPLIT || view.hasFocus() || dirty) {
            return;
        }
        source.getCursorPosition(pos -> {
            TextPosition at = positions().toDocument(pos == null ? 0 : pos.intValue());
            view.setGhostCaret(at, accent());
            source.setGhostCaret(-1, 0);
            if (at != null) {
                view.revealPosition(at);
            }
        });
    }

    // the theme's accent: the raised button is what the branding paints with it
    private int accent() {
        return getUIManager().getComponentStyle("RaisedButton").getBgColor();
    }

    /// Where a caret at `pos` in `before` belongs in `after`: it stays put before the
    /// first difference and keeps its distance from the end after the last one.
    static int moveCaret(int pos, String before, String after) {
        int p = 0;
        int max = Math.min(before.length(), after.length());
        while (p < max && before.charAt(p) == after.charAt(p)) {
            p++;
        }
        if (pos <= p) {
            return Math.min(pos, after.length());
        }
        int fromEnd = before.length() - pos;
        int s = 0;
        while (s < max - p && before.charAt(before.length() - 1 - s) == after.charAt(after.length() - 1 - s)) {
            s++;
        }
        if (fromEnd <= s) {
            return Math.max(0, after.length() - fromEnd);
        }
        return Math.min(after.length(), Math.max(p, pos + after.length() - before.length()));
    }

    @Override
    public void refreshTheme(boolean merge) {
        super.refreshTheme(merge);
        followTheme();
    }

    /// The source pane's colours follow the app's light or dark theme.
    private void followTheme() {
        if (source != null) {
            source.setTheme(Boolean.TRUE.equals(CN.isDarkMode()) ? "dark" : "light");
        }
    }
}
