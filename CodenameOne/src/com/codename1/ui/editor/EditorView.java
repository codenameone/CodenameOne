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

import com.codename1.impl.TextClusters;
import com.codename1.ui.animations.AnimationTime;
import com.codename1.util.Bidi;
import com.codename1.util.UndoHistory;
import com.codename1.util.UndoableEdit;
import com.codename1.ui.ComponentEdit;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.ClipboardContent;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.TextInputConfig;
import com.codename1.ui.TextInputState;
import com.codename1.ui.RichTextClipboardData;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.WheelEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityRole;

/// The pure Codename One text editing surface. It renders a plain text `EditorDocument` with its own
/// `Graphics` code, owns the caret and selection, handles pointer and keyboard interaction, and captures
/// text through the low level `TextInputClient` contract (soft keyboard / IME) when the platform
/// supports it, falling back to raw `keyPressed` capture on physical keyboard platforms.
///
/// This class provides the shared editing behavior. Feature layers (syntax highlighting, the gutter,
/// styled rich text) subclass it and override `#paintContent(Graphics, int, int, int, int)` and the
/// document/measurement hooks.
public class EditorView extends Component implements TextInputClient, TextInputClient.CompositionCancellation, com.codename1.ui.TextInputGeometry.Provider, com.codename1.ui.TextHolder {
    /// The key code a port delivers to a focused editor for F4. Function keys have no code of
    /// their own in Codename One, and a desktop key code for one is a printable character
    /// (F4 is 115, an `s`), so a port that has a keyboard uses this code instead.
    public static final int KEY_CODE_F4 = -0xF4;

    private EditorHost host;
    private final boolean codeMode;
    private EditorDocument doc = new EditorDocument();
    private final UndoManager undo = new UndoManager();
    private UndoHistory undoHistory = UndoHistory.getGlobal();
    // the step last put in the history, which typing may still extend
    private UndoableEdit lastStep;
    // replaced whenever the document is: steps of an earlier one expire
    private Object undoSession = new Object();

    private int caret;
    private int anchor = -1;
    private boolean multiKeyModeInstalled;
    private int composingStart = -1;
    private int composingEnd = -1;
    // pre-composition snapshot so the finalized composition forms a single undo unit
    private String composingBaseRemoved;
    private Object composingBeforeState;
    private int composingBeforeCaret;
    private int composingBeforeAnchor;
    private boolean editable = true;

    private int scrollY;
    private int scrollX;
    private boolean caretOn = true;
    private long lastBlink;
    private boolean animRegistered;

    /// The top level the caret animation was registered on.
    private TopLevelContainer caretAnimationHost;

    private Object inputHandle;
    private boolean inputActive;

    private int bgColor = 0xffffff;
    private int fgColor = 0x111111;
    private int selColor = 0xb3d4fc;

    /// Creates an editor view.
    ///
    /// #### Parameters
    ///
    /// - `host`: the bridge to the owning editor component / platform input source
    ///
    /// - `codeMode`: true for a code editor (autocorrect and autocapitalize disabled)
    public EditorView(EditorHost host, boolean codeMode) {
        undo.owner = this;
        this.host = host;
        this.codeMode = codeMode;
        setFocusable(true);
        setGrabsPointerEvents(true);
        // The text is drawn, so a screen reader is told this is a field to type into; what it
        // holds is its value (getText). Without it an editor had no node at all.
        getSemantics().setRole(AccessibilityRole.TEXT_FIELD);
        getSemantics().addAction(new AccessibilityAction(AccessibilityAction.SET_TEXT, null, new SetTextAsUser()));
        // own the arrow / enter / tab keys so the form's focus traversal does not steal them
        setHandlesInput(true);
        // handle the mouse wheel / trackpad (shift = horizontal) ourselves so scrolling works without a
        // scrollable ancestor; consuming the event stops the default scroll gesture from selecting text
        addMouseWheelListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (evt instanceof WheelEvent) {
                    WheelEvent we = (WheelEvent) evt;
                    scrollByPixels(we.getDeltaX(), we.getDeltaY());
                    evt.consume();
                }
            }
        });
    }

    /// Scrolls the content by the given pixel deltas (as delivered by the mouse wheel gesture).
    protected void scrollByPixels(int deltaX, int deltaY) {
        scrollX = clampInt(scrollX - deltaX, 0, maxScrollX());
        scrollY = clampInt(scrollY - deltaY, 0, maxScroll());
        repaint();
    }

    /// Binds the editor host after construction. Used by a subclass that is its own host (see
    /// `com.codename1.ui.EditField`), which cannot pass `this` to the constructor.
    protected final void setEditorHost(EditorHost h) {
        this.host = h;
    }

    /// Returns the backing document.
    public EditorDocument getDocument() {
        return doc;
    }

    /// Returns the undo manager, which keeps this editor's own steps. Undo
    /// through `performUndo` or the history, not through the manager: the
    /// history holds one step for each of the manager's.
    public UndoManager getUndoManager() {
        return undo;
    }

    /// The history this editor's steps are recorded in, or null.
    public UndoHistory getUndoHistory() {
        return undoHistory;
    }

    /// Records each step of typing, deleting, pasting or formatting in a
    /// history, so a single "Undo" anywhere in the application takes back the
    /// last change wherever it was made. The application's history,
    /// `UndoHistory.getGlobal()`, by default; null keeps the steps in this
    /// editor alone. A run of typing is one step.
    public void setUndoHistory(UndoHistory undoHistory) {
        this.undoHistory = undoHistory;
        lastStep = null;
    }

    boolean canExtendUndoStep() {
        return undoHistory == null || undoHistory.isLastEdit(lastStep);
    }

    void undoStepAdded() {
        if (undoHistory == null || undoHistory.isReplaying()) {
            return;
        }
        lastStep = new ComponentEdit(this, new TextStep(this, undoSession));
        undoHistory.record(lastStep);
    }

    /// One of the undo manager's steps, as the history sees it.
    private static final class TextStep extends UndoableEdit {
        private final EditorView view;
        private final Object session;

        TextStep(EditorView view, Object session) {
            this.view = view;
            this.session = session;
        }

        @Override
        public void undo() {
            view.undoLocal();
        }

        @Override
        public void redo() {
            view.redoLocal();
        }

        @Override
        public String getName() {
            return "Typing";
        }

        @Override
        public boolean isAlive() {
            return view.undoSession == session;
        }
    }

    /// Returns the current caret offset.
    public int getCaretOffset() {
        return caret;
    }

    /// Sets the surface background color.
    public void setBackgroundColor(int color) {
        this.bgColor = color;
    }

    /// Sets the default text color.
    public void setTextColor(int color) {
        this.fgColor = color;
    }

    /// Sets the selection highlight color.
    public void setSelectionColor(int color) {
        this.selColor = color;
    }

    /// Returns the default text color used by the base renderer.
    protected int getTextColor() {
        return fgColor;
    }

    /// Replaces the whole document text and resets the caret and history.
    @Override
    public void setText(String text) {
        doc.setText(text);
        caret = 0;
        anchor = -1;
        composingStart = -1;
        composingEnd = -1;
        undo.clear();
        // the steps of the text that was replaced go; the rest of a shared
        // history stays
        undoSession = new Object();
        lastStep = null;
        if (undoHistory != null) {
            undoHistory.discardDead();
        }
        scrollY = 0;
        scrollX = 0;
        documentEdited(0);
        documentReset();
        onDocumentChanged();
    }

    // A screen reader's or voice control's replacement of the text is the user's edit, not the
    // application's setText: it can be undone, and changes nothing that may not be edited.
    private static final class SetTextAsUser implements AccessibilityAction.Handler {
        @Override
        public boolean perform(Component source, Object argument) {
            return argument instanceof String && source instanceof EditorView
                    && ((EditorView) source).replaceAllAsUser((String) argument);
        }
    }

    private boolean replaceAllAsUser(String text) {
        if (!isEditableState()) {
            return false;
        }
        finishComposing();
        String now = getText();
        String value = EditorDocument.normalizeText(text);
        // only what differs, so that text around it that is locked is no obstacle
        int max = Math.min(now.length(), value.length());
        int start = 0;
        while (start < max && now.charAt(start) == value.charAt(start)) {
            start++;
        }
        int tail = 0;
        while (tail < max - start && now.charAt(now.length() - 1 - tail) == value.charAt(value.length() - 1 - tail)) {
            tail++;
        }
        int end = now.length() - tail;
        int stop = value.length() - tail;
        if (start == end && start == stop) {
            return true;
        }
        // The same change can often be made a little earlier: a line added above a locked region is
        // a break at the end of the line before it as well as one at the region's start.
        while (!mayEdit(start, end) && start > 0 && now.charAt(start - 1) == now.charAt(end - 1)
                && value.charAt(start - 1) == value.charAt(stop - 1)) {
            start--;
            end--;
            stop--;
        }
        if (!isEditAllowed(start, end)) {
            return false;
        }
        replaceRange(start, end, value.substring(start, stop), true);
        return true;
    }

    // What isEditAllowed answers, asked without the host being told of a refusal.
    boolean mayEdit(int start, int end) {
        return true;
    }

    /// Returns the whole document text.
    @Override
    public String getText() {
        return doc.getText();
    }

    /// Enables or disables editing.
    public void setEditableState(boolean editable) {
        if (this.editable == editable) {
            return;
        }
        this.editable = editable;
        getSemantics().setReadOnly(editable ? null : Boolean.TRUE);
        if (editable) {
            getSemantics().addAction(new AccessibilityAction(AccessibilityAction.SET_TEXT, null, new SetTextAsUser()));
        } else {
            getSemantics().removeAction(AccessibilityAction.SET_TEXT);
        }
        // keep the platform session in step: a read-only editor must not hold the soft
        // keyboard open, and re-enabling while focused should bring it back
        if (!editable) {
            stopInput();
        } else if (hasFocus()) {
            startInput();
        }
    }

    /// The name a screen reader gives the field: the name of the editor component it is the view of,
    /// as `CodeEditor.setAccessibilityText`, before anything of its own.
    ///
    /// #### Returns
    ///
    /// the name, or what the view would be called by itself
    @Override
    public String getAccessibilityText() {
        com.codename1.ui.Container owner = getParent();
        if (owner instanceof com.codename1.ui.AbstractEditorComponent) {
            String named = owner.getAccessibilityText();
            if (named != null && named.length() > 0) {
                return named;
            }
        }
        String own = super.getAccessibilityText();
        // the view is a TextHolder for tools that read its text, and a TextHolder with no
        // name is named by its text; an editor's text is a whole document, which is the
        // field's value and never its name
        if (own != null && own.equals(getText())) {
            return null;
        }
        return own;
    }

    /// True when editing is enabled.
    public boolean isEditableState() {
        return editable;
    }

    /// Relinquishes focus and stops the active platform text-input session.
    public void blur() {
        // The top level rather than the form: getComponentForm() is null by design
        // inside a Window, so blurring there took the else branch and merely stopped
        // the input session. focusLost() then never ran, leaving the caret animation
        // registered and the global multi-key mode switched on while the editor still
        // reported itself focused.
        TopLevelContainer top = getTopLevelContainer();
        if (top != null && equals(top.getFocused())) {
            top.setFocused(null);
        } else {
            stopInput();
        }
    }

    // ---- font / geometry ----

    private Font cachedBase;
    private Font cachedFrom;
    private int fontSizeOverridePx;

    /// Returns the base editor font size in pixels.
    protected int baseFontSizePixels() {
        return getEditorFont().getHeight();
    }

    /// Optionally overrides the editor font size in device independent pixels. Pass 0 to use the font
    /// supplied by the component's style (the default, which is correctly sized for the current skin).
    public void setFontSizeDips(int dips) {
        this.fontSizeOverridePx = dips <= 0 ? 0 : Display.getInstance().convertToPixels((float) dips);
        cachedBase = null;
        invalidateLayout();
        repaint();
    }

    /// Returns the font used to render text. By default this is the component's style font (managed and
    /// correctly sized by Codename One, and refreshed when the skin / theme reloads, which avoids stale
    /// native font handles rendering as squares). Subclasses may override to supply styled variants.
    protected Font getEditorFont() {
        Font sf = getStyle().getFont();
        if (sf == null) {
            sf = Font.getDefaultFont();
        }
        if (cachedBase != null && cachedFrom == sf) { // NOPMD - intentional identity comparison
            return cachedBase;
        }
        cachedFrom = sf;
        Font result = sf;
        if (fontSizeOverridePx > 0) {
            try {
                // a size can only be derived from a TrueType font; a bitmap or system
                // style font gives way to the platform's main face
                Font ttf = sf.isTTFNativeFont() || !Font.isTrueTypeFileSupported()
                        ? sf : Font.createTrueTypeFont("native:MainRegular");
                result = ttf.isTTFNativeFont() ? ttf.derive(fontSizeOverridePx, Font.STYLE_PLAIN) : sf;
            } catch (Throwable t) {
                result = sf;
            }
        }
        cachedBase = result;
        return result;
    }

    /// Returns the default height of a single visual line in pixels.
    protected int getLineHeight() {
        int h = getEditorFont().getHeight();
        return h + Math.max(2, h / 8);
    }

    /// Returns the height of the given line. The default is uniform (`#getLineHeight()`); the rich text
    /// editor overrides this for headings and font size runs.
    protected int lineHeightAt(int line) {
        return getLineHeight();
    }

    /// True when every line has the same height (the common case, and the fast path). Feature layers with
    /// variable line heights override this to return false.
    protected boolean uniformLineHeight() {
        return true;
    }

    private int[] cumTops;
    private boolean layoutDirty = true;

    /// Invalidates the cached line layout (used by feature layers when line heights change).
    protected void invalidateLayout() {
        layoutDirty = true;
        cachedMaxLineWidth = -1;
    }

    private void ensureCum() {
        int lc = doc.getLineCount();
        if (!layoutDirty && cumTops != null && cumTops.length == lc + 1) {
            return;
        }
        cumTops = new int[lc + 1];
        int y = 0;
        for (int i = 0; i < lc; i++) {
            cumTops[i] = y;
            y += lineHeightAt(i);
        }
        cumTops[lc] = y;
        layoutDirty = false;
    }

    /// Returns the top y pixel of the given line relative to the content top (before scroll).
    protected int lineTopContent(int line) {
        if (uniformLineHeight()) {
            return line * getLineHeight();
        }
        ensureCum();
        int l = line < 0 ? 0 : (line > doc.getLineCount() ? doc.getLineCount() : line);
        return cumTops[l];
    }

    /// Returns the total content height in pixels.
    protected int contentTotalHeight() {
        if (uniformLineHeight()) {
            return doc.getLineCount() * getLineHeight();
        }
        ensureCum();
        return cumTops[doc.getLineCount()];
    }

    /// Returns the line index at the given content relative y pixel.
    protected int lineAtContentY(int y) {
        int lc = doc.getLineCount();
        if (uniformLineHeight()) {
            return clampInt(y / getLineHeight(), 0, lc - 1);
        }
        ensureCum();
        int lo = 0;
        int hi = lc - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (cumTops[mid] <= y) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /// Returns the left inset (padding plus any gutter) at which text starts.
    protected int getContentLeftInset() {
        return getStyle().getPaddingLeftNoRTL();
    }

    private int contentX() {
        return getX() + getContentLeftInset();
    }

    private int contentY() {
        return getY() + getStyle().getPaddingTop();
    }

    /// Returns the width available for text (component width minus padding and any gutter).
    protected int contentWidth() {
        return getWidth() - getContentLeftInset() - getStyle().getPaddingRightNoRTL();
    }

    private int contentHeight() {
        int visibleHeight = getHeight();
        TopLevelContainer top = getTopLevelContainer();
        if (top != null && top.getInvisibleAreaUnderVKB() > 0) {
            int keyboardTop = top.asContainer().getAbsoluteY() + top.asContainer().getHeight()
                    - top.getInvisibleAreaUnderVKB();
            visibleHeight = Math.min(visibleHeight, Math.max(0, keyboardTop - getAbsoluteY()));
        }
        return visibleHeight - getStyle().getPaddingTop() - getStyle().getPaddingBottom();
    }

    // ---- selection helpers ----

    /// True when a non empty selection exists.
    public boolean hasSelection() {
        return anchor >= 0 && anchor != caret;
    }

    /// Returns the inclusive start offset of the selection (or the caret when none).
    public int getSelectionStart() {
        if (anchor < 0) {
            return caret;
        }
        return Math.min(anchor, caret);
    }

    /// Returns the exclusive end offset of the selection (or the caret when none).
    public int getSelectionEnd() {
        if (anchor < 0) {
            return caret;
        }
        return Math.max(anchor, caret);
    }

    // ---- painting ----

    @Override
    public void paint(Graphics g) {
        g.setColor(bgColor);
        g.fillRect(getX(), getY(), getWidth(), getHeight());
        paintContent(g, contentX(), contentY() - scrollY, contentWidth(), contentHeight());
        if (hasSelection()) {
            touchChrome.paint(g, this);
        }
        if (loupeActive) {
            paintLoupe(g);
        }
    }

    // ---- touch selection UI (long-press, draggable handles, context toolbar, magnifier loupe) ----

    private final TouchSelection touchChrome = new TouchSelection(new TouchSelection.Host() {
        @Override
        public int[] edgeRect(boolean start) {
            return offsetLocal(start ? getSelectionStart() : getSelectionEnd());
        }

        @Override
        public boolean canEdit() {
            return editable;
        }

        @Override
        public void toolbarAction(int action) {
            if (action == TouchSelection.COPY) {
                copySelection();
            } else if (action == TouchSelection.CUT) {
                cutSelection();
            } else if (action == TouchSelection.PASTE) {
                pasteClipboard();
            } else {
                selectAll();
            }
        }

        @Override
        public Font chromeFont() {
            return getEditorFont();
        }
    });
    private int draggingHandle;
    private boolean loupeActive;
    private int loupeOffset;
    private Font loupeFontCache;
    private Font loupeBaseFont;

    /// The magnified font used inside the loupe (1.5x the editor font), cached against the base font so a
    /// theme/skin change regenerates it.
    private Font loupeFont() {
        Font base = getEditorFont();
        if (loupeFontCache == null || loupeBaseFont != base) { // NOPMD - intentional identity comparison
            loupeBaseFont = base;
            loupeFontCache = base.derive(base.getHeight() * 1.5f, Font.STYLE_PLAIN);
        }
        return loupeFontCache;
    }

    /// Draws the selection magnifier: a rounded callout above the touched offset showing the text around
    /// it enlarged, with a caret marker centered on the touch. Shown while placing the caret with a long
    /// press and while dragging a selection handle, mirroring the native touch selection feel.
    private void paintLoupe(Graphics g) {
        int off = doc.clamp(loupeOffset);
        int ln = doc.lineOfOffset(off);
        String line = doc.getLineText(ln);
        int col = off - doc.getLineStart(ln);
        Font base = getEditorFont();
        Font big = loupeFont();
        int lh = big.getHeight();
        int pad = base.charWidth('m');
        int bubbleH = lh + pad;
        int bubbleW = Math.min(getWidth() - 8, big.charWidth('m') * 16);
        int caretBaseX = measureColumnX(ln, line, col, base);
        int caretLocalX = getContentLeftInset() + lineContentOffsetX(ln) + caretBaseX - scrollX;
        int caretLocalY = getStyle().getPaddingTop() + lineTopContent(ln) - scrollY;
        int bx = clampInt(caretLocalX - bubbleW / 2, 4, Math.max(4, getWidth() - 4 - bubbleW));
        int by = caretLocalY - bubbleH - handleRadius() * 3;
        if (by < 4) {
            by = caretLocalY + lineHeightAt(ln) + handleRadius() * 3;
        }
        int ax = getX() + bx;
        int ay = getY() + by;
        int arc = Math.max(8, bubbleH / 2);
        g.setColor(0xffffff);
        g.fillRoundRect(ax, ay, bubbleW, bubbleH, arc, arc);
        g.setColor(0x1a73e8);
        g.drawRoundRect(ax, ay, bubbleW, bubbleH, arc, arc);
        g.pushClip();
        g.clipRect(ax + 2, ay + 2, bubbleW - 4, bubbleH - 4);
        // scale the (bidi aware) caret x from the base to the magnified font so the touched glyph is centered
        int scaledCaretX = caretBaseX * lh / Math.max(1, base.getHeight());
        int textX = ax + bubbleW / 2 - scaledCaretX;
        int textY = ay + (bubbleH - lh) / 2;
        g.setColor(fgColor);
        g.setFont(big);
        g.drawString(line, textX, textY);
        g.setColor(0x1a73e8);
        g.fillRect(ax + bubbleW / 2, textY, Math.max(1, lh / 14), lh);
        g.popClip();
        g.setFont(base);
    }

    private int handleRadius() {
        return Math.max(6, getEditorFont().getHeight() / 3);
    }

    // returns {localX, localYTop, lineHeight} for an offset (component-local, matches paint origin getX/getY)
    private int[] offsetLocal(int off) {
        Font f = getEditorFont();
        int line = doc.lineOfOffset(off);
        int col = off - doc.getLineStart(line);
        String text = doc.getLineText(line);
        if (col > text.length()) {
            col = text.length();
        }
        int lx = getContentLeftInset() + lineContentOffsetX(line) + measureColumnX(line, text, col, f) - scrollX;
        int ly = getStyle().getPaddingTop() + lineTopContent(line) - scrollY;
        return new int[]{lx, ly, lineHeightAt(line)};
    }

    @Override
    public void longPointerPress(int x, int y) {
        int off = offsetAtPoint(x, y);
        selectWordAt(off);
        touchChrome.setShown(hasSelection());
        loupeActive = true;
        loupeOffset = off;
        repaint();
    }

    private boolean handleTouchSelectionPress(int x, int y) {
        int hit = touchChrome.press(this, x, y);
        if (hit == TouchSelection.START_HANDLE) {
            anchor = getSelectionEnd();
            caret = getSelectionStart();
            draggingHandle = 1;
        } else if (hit == TouchSelection.END_HANDLE) {
            anchor = getSelectionStart();
            caret = getSelectionEnd();
            draggingHandle = 2;
        }
        return hit != TouchSelection.MISSED;
    }

    /// Paints the document content. `originY` is already offset by the scroll position, so line `n` is at
    /// `originY + n * getLineHeight()`. Subclasses override to add highlighting, a gutter or styled runs
    /// but should call through for the shared caret / selection rendering, or reimplement it.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics context
    ///
    /// - `originX`: the x pixel at which line text starts
    ///
    /// - `originY`: the y pixel of the first line (scroll adjusted)
    ///
    /// - `width`: the content width
    ///
    /// - `height`: the content height
    protected void paintContent(Graphics g, int originX, int originY, int width, int height) {
        Font f = getEditorFont();
        g.setFont(f);
        int lineCount = doc.getLineCount();
        int first = lineAtContentY(scrollY);
        int last = Math.min(lineCount - 1, lineAtContentY(scrollY + height) + 1);
        paintBeforeContent(g, originX, originY, first, last, getLineHeight(), f);
        // clip the text area (so horizontally scrolled text does not paint over the gutter) and apply
        // the horizontal scroll offset
        g.pushClip();
        g.clipRect(originX, getY() + getStyle().getPaddingTop(), width, height);
        int tx = originX - scrollX;
        int ss = getSelectionStart();
        int se = getSelectionEnd();
        int eolPad = f.charWidth(' ');
        for (int ln = first; ln <= last; ln++) {
            int ly = originY + lineTopContent(ln);
            int lh = lineHeightAt(ln);
            String text = doc.getLineText(ln);
            int lineStart = doc.getLineStart(ln);
            int lineEnd = doc.getLineEnd(ln);
            if (ss != se && ss <= lineEnd && se >= lineStart) {
                int lineOff = lineContentOffsetX(ln);
                int a = clampInt(ss - lineStart, 0, text.length());
                boolean pastEol = se > lineEnd;
                int b = pastEol ? text.length() : clampInt(se - lineStart, 0, text.length());
                g.setColor(selColor);
                int[] segs = lineVisualSegments(ln, text, a, b, f);
                for (int si = 0; si < segs.length; si += 2) {
                    g.fillRect(tx + lineOff + segs[si], ly, segs[si + 1], lh);
                }
                if (pastEol) {
                    // selection continues across the line break: pad at the visual end of the line
                    int endX = tx + lineOff + measureColumnX(ln, text, text.length(), f);
                    g.fillRect(endX, ly, eolPad, lh);
                }
            }
            paintLine(g, ln, text, tx, ly, lh, f);
            paintLineDecorations(g, ln, text, tx, ly, lh, f);
            paintComposingUnderline(g, ln, text, lineStart, lineEnd, tx, ly, lh, f);
        }
        paintCaret(g, tx, originY, f);
        paintGhostCaret(g, tx, originY, f);
        g.popClip();
    }

    // the mirrored caret of another view of the same text, or -1
    private int ghostCaret = -1;
    private int ghostColor;
    // the caret offset last reported through the host, so moves are reported once
    private int reportedCaret = -1;

    /// Shows a second, passive caret at `offset`: a thin translucent bar that does not blink,
    /// for the position another view of the same text is at.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the character offset, or -1 to hide it
    ///
    /// - `color`: the bar's RGB colour
    public void setGhostCaret(int offset, int color) {
        if (offset != ghostCaret || color != ghostColor) {
            ghostCaret = offset;
            ghostColor = color;
            repaint();
        }
    }

    /// The offset of the passive caret, or -1 when none shows.
    ///
    /// #### Returns
    ///
    /// the offset
    public int getGhostCaret() {
        return ghostCaret;
    }

    private void paintGhostCaret(Graphics g, int originX, int originY, Font f) {
        if (ghostCaret < 0) {
            return;
        }
        int at = doc.clamp(ghostCaret);
        int cl = doc.lineOfOffset(at);
        String line = doc.getLineText(cl);
        int col = Math.min(line.length(), at - doc.getLineStart(cl));
        int cx = originX + lineContentOffsetX(cl) + measureColumnX(cl, line, col, f);
        int cy = originY + lineTopContent(cl);
        int alpha = g.getAlpha();
        g.setColor(ghostColor);
        g.setAlpha(alpha * 140 / 255);
        g.fillRect(cx, cy, Math.max(2, f.getHeight() / 10), lineHeightAt(cl));
        g.setAlpha(alpha);
    }

    /// Scrolls the least distance that brings `offset` into view with a line of margin, and
    /// not at all while it is already in view. The caret does not move.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the character offset
    public void revealOffset(int offset) {
        if (contentHeight() <= 0) {
            return;
        }
        int cl = doc.lineOfOffset(doc.clamp(offset));
        int lh = lineHeightAt(cl);
        int margin = Math.min(lh, contentHeight() / 4);
        int top = lineTopContent(cl);
        int bottom = top + lh;
        int y = scrollY;
        if (top < scrollY) {
            y = top - margin;
        } else if (bottom > scrollY + contentHeight()) {
            y = bottom - contentHeight() + margin;
        }
        y = clampInt(y, 0, maxScroll());
        String line = doc.getLineText(cl);
        int col = Math.min(line.length(), doc.clamp(offset) - doc.getLineStart(cl));
        int at = lineContentOffsetX(cl) + measureColumnX(cl, line, col, getEditorFont());
        int side = Math.min(getEditorFont().charWidth('m') * 2, contentWidth() / 4);
        int x = scrollX;
        if (at < scrollX) {
            x = at - side;
        } else if (at + caretWidth(getEditorFont()) > scrollX + contentWidth()) {
            x = at - contentWidth() + side;
        }
        x = clampInt(x, 0, Math.max(maxScrollX(), scrollX));
        if (y != scrollY || x != scrollX) {
            scrollY = y;
            scrollX = x;
            repaint();
        }
    }

    /// The vertical scroll position, in pixels.
    ///
    /// #### Returns
    ///
    /// the scroll
    public int getEditorScrollY() {
        return scrollY;
    }

    /// Sets the vertical scroll position, clamped to the content.
    ///
    /// #### Parameters
    ///
    /// - `y`: the position in pixels
    public void setEditorScrollY(int y) {
        int v = clampInt(y, 0, Math.max(0, maxScroll()));
        if (v != scrollY) {
            scrollY = v;
            repaint();
        }
    }

    private void reportCaret() {
        if (host != null && caret != reportedCaret) {
            reportedCaret = caret;
            host.fireEditorEvent("caret", String.valueOf(caret));
            caretMoved();
        }
    }

    // Told once per change of the caret's place, by a key, a tap or an edit.
    void caretMoved() {
    }

    /// Draws the IME composition (marked text) underline for the portion of the active composing range
    /// that falls on the given line. The composing range is set by `#setComposingText(String, int)` while
    /// an input method is composing (e.g. CJK) and cleared by `#finishComposing()`.
    protected void paintComposingUnderline(Graphics g, int line, String text, int lineStart, int lineEnd,
            int tx, int ly, int lineHeight, Font f) {
        if (composingStart < 0 || composingEnd <= composingStart) {
            return;
        }
        if (composingStart > lineEnd || composingEnd < lineStart) {
            return;
        }
        int lineOff = lineContentOffsetX(line);
        int a = clampInt(composingStart - lineStart, 0, text.length());
        int b = clampInt(Math.min(composingEnd, lineEnd) - lineStart, 0, text.length());
        int xa = tx + lineOff + measureColumnX(line, text, a, f);
        int xb = tx + lineOff + measureColumnX(line, text, b, f);
        int left = Math.min(xa, xb);
        int w = Math.abs(xb - xa);
        if (w <= 0) {
            return;
        }
        int thickness = Math.max(1, lineHeight / 16);
        int uy = ly + lineHeight - thickness - Math.max(1, lineHeight / 12);
        g.setColor(fgColor);
        g.fillRect(left, uy, w, thickness);
    }

    /// Hook invoked before the visible lines are drawn, used by the code editor to paint the line number
    /// gutter. `originY` is scroll adjusted so line `n` sits at `originY + n * lineHeight`.
    protected void paintBeforeContent(Graphics g, int originX, int originY, int firstLine, int lastLine, int lineHeight, Font f) {
    }

    /// Hook invoked after a line's text is drawn, used by the code editor to paint diagnostic squiggles.
    protected void paintLineDecorations(Graphics g, int line, String text, int x, int y, int lineHeight, Font f) {
    }

    /// Returns the y pixel of the top of the given line in component local coordinates (scroll adjusted).
    protected int lineTop(int line) {
        return getStyle().getPaddingTop() - scrollY + lineTopContent(line);
    }

    /// Returns the first fully or partially visible line index.
    protected int firstVisibleLine() {
        return lineAtContentY(scrollY);
    }

    /// Returns the current horizontal scroll offset in pixels.
    protected int getHorizontalScroll() {
        return scrollX;
    }

    /// Returns the current vertical scroll offset in pixels.
    protected int getVerticalScroll() {
        return scrollY;
    }

    /// Returns the largest valid vertical content offset.
    protected int getMaximumVerticalScroll() {
        return maxScroll();
    }

    /// Paints a single line of text. Subclasses override to add syntax coloring; the base implementation
    /// draws the whole line in the default text color.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics context
    ///
    /// - `line`: the zero based line index
    ///
    /// - `text`: the line text
    ///
    /// - `x`: the x pixel at which the line text starts
    ///
    /// - `y`: the top y pixel of the line
    ///
    /// - `lineHeight`: the line height
    ///
    /// - `f`: the font
    protected void paintLine(Graphics g, int line, String text, int x, int y, int lineHeight, Font f) {
        if (text.length() == 0) {
            return;
        }
        g.setColor(fgColor);
        if (Bidi.isLeftToRight(text, isRTL())) {
            g.drawString(text, x, y);
            return;
        }
        // Draw each directional run as its own substring at its visual x; the platform font engine shapes
        // and orders the glyphs within the (single-direction) run.
        int[][] runs = bidiRuns(text, f);
        for (int[] run : runs) {
            g.drawString(text.substring(run[0], run[1]), x + run[3], y);
        }
    }

    private void paintCaret(Graphics g, int originX, int originY, Font f) {
        if (!caretOn || !hasFocus() || !editable) {
            return;
        }
        int cl = doc.lineOfOffset(caret);
        int col = caret - doc.getLineStart(cl);
        String line = doc.getLineText(cl);
        if (col > line.length()) {
            col = line.length();
        }
        int cx = originX + lineContentOffsetX(cl) + measureColumnX(cl, line, col, f);
        int cy = originY + lineTopContent(cl);
        g.setColor(fgColor);
        g.fillRect(cx, cy, caretWidth(f), lineHeightAt(cl));
    }

    private static int caretWidth(Font f) {
        return Math.max(1, f.getHeight() / 16);
    }

    private static int clampInt(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        if (v > hi) {
            return hi;
        }
        return v;
    }

    // ---- hit testing ----

    /// Returns the document offset nearest the given absolute screen point.
    ///
    /// #### Parameters
    ///
    /// - `absX`: absolute x
    ///
    /// - `absY`: absolute y
    @Override
    public int offsetAtPoint(int absX, int absY) {
        Font f = getEditorFont();
        // pointer coordinates are absolute (form space); convert to content-local
        int localY = absY - getAbsoluteY() - getStyle().getPaddingTop() + scrollY;
        int ln = lineAtContentY(localY);
        int lineStart = doc.getLineStart(ln);
        String text = doc.getLineText(ln);
        int localX = absX - getAbsoluteX() - getContentLeftInset() + scrollX - lineContentOffsetX(ln);
        return lineStart + columnAtX(ln, text, localX, f);
    }

    // ---- editing primitives ----

    /// This view edits text, so key codes reaching it are characters rather than commands.
    ///
    /// Only while it is editable. A read only view declines the insert in `keyReleased`, so
    /// claiming the code anyway took a colliding soft key away from the menu bar and then did
    /// nothing with it -- the command was silently lost.
    @Override
    protected boolean consumesRawTextInput() {
        return isEditableState();
    }

    /// Whether the given range may be modified. Subclasses that make part of the document read only
    /// override this so every mutation path is covered, including input method composition, which
    /// writes to the document without going through `#replaceRange(int, int, String, boolean)`.
    ///
    /// #### Parameters
    ///
    /// - `start`: inclusive start offset of the edit
    ///
    /// - `end`: exclusive end offset of the edit
    ///
    /// **Returns:** true when the edit may proceed
    protected boolean isEditAllowed(int start, int end) {
        return true;
    }

    /// Replaces the range `[start, end)` with `text`, updating the caret, history and platform input
    /// state.
    ///
    /// #### Parameters
    ///
    /// - `start`: inclusive start offset
    ///
    /// - `end`: exclusive end offset
    ///
    /// - `text`: the replacement text (may be empty)
    ///
    /// - `record`: true to record the mutation for undo
    protected void replaceRange(int start, int end, String text, boolean record) {
        start = doc.clamp(start);
        end = doc.clamp(end);
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        String value = EditorDocument.normalizeText(text == null ? "" : text);
        String removed = doc.substring(start, end);
        Object beforeState = record ? captureDocumentState() : null;
        doc.delete(start, end);
        doc.insert(start, value);
        caret = start + value.length();
        anchor = -1;
        documentEdited(start);
        documentReplaced(start, removed, value);
        if (record) {
            undo.record(start, removed, value, beforeState, captureDocumentState());
        }
        onDocumentChanged();
    }

    /// Hook invoked when the document is mutated at `fromOffset`, used by feature layers (e.g. the code
    /// editor) to invalidate cached tokenization from the affected line onward.
    protected void documentEdited(int fromOffset) {
    }

    /// Hook invoked when a range is replaced, carrying the exact removed and inserted text so feature
    /// layers (e.g. the rich text editor) can keep a parallel style / block model in sync. The default is
    /// a no-op.
    ///
    /// #### Parameters
    ///
    /// - `start`: the offset at which the replacement happened
    ///
    /// - `removed`: the removed text
    ///
    /// - `inserted`: the inserted text
    protected void documentReplaced(int start, String removed, String inserted) {
    }

    /// Hook invoked when the whole document is reset (e.g. by `#setText(String)`), so feature layers can
    /// rebuild their parallel models. The default is a no-op.
    protected void documentReset() {
    }

    /// Captures feature-layer state associated with the document for undo/redo. Plain and code editors
    /// return null; rich editors override this to snapshot formatting, blocks, links and images.
    protected Object captureDocumentState() {
        return null;
    }

    /// Restores a feature-layer snapshot captured by `#captureDocumentState()`.
    protected void restoreDocumentState(Object state) {
    }

    /// Refreshes the most recent undo unit after a feature layer finishes decorating an inserted range.
    protected final void refreshUndoAfterState() {
        undo.updateLastAfterState(captureDocumentState());
    }

    /// Inserts text at the caret, replacing any active selection.
    public void insertText(String text) {
        if (!editable || text == null || text.length() == 0) {
            return;
        }
        if (handleTypedText(text)) {
            return;
        }
        replaceRange(getSelectionStart(), getSelectionEnd(), text, true);
    }

    /// Hook giving feature layers a chance to intercept typed text before the default insertion (used by
    /// the code editor for bracket / quote auto close, tab expansion and auto indent). Return true when
    /// the text was consumed. The default returns false.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text being typed / committed
    protected boolean handleTypedText(String text) {
        return false;
    }

    /// Handles a tab key press (delivered as `#KEY_TAB`). Feature layers override this for indent /
    /// dedent behavior. The default inserts a tab character on a plain tab and does nothing on a
    /// dedent (a plain editor has no indentation to remove).
    ///
    /// #### Parameters
    ///
    /// - `dedent`: true when shift was held (shift-tab)
    protected void handleTab(boolean dedent) {
        if (!dedent) {
            replaceRange(getSelectionStart(), getSelectionEnd(), "\t", true);
        }
    }

    /// Returns the host bridge, for feature layers that need to fire editor events.
    protected EditorHost host() {
        return host;
    }

    /// Deletes the selection, or the character before the caret when there is none. This is what
    /// Backspace does, including its handling of a surrogate pair, and it is public so a host that
    /// has swallowed the keystroke -- a desktop menu accelerator, for instance -- can hand it back
    /// rather than approximating it with the IME oriented `#deleteSurroundingText(int, int)`.
    public void deleteBackward() {
        if (!editable) {
            return;
        }
        if (hasSelection()) {
            replaceRange(getSelectionStart(), getSelectionEnd(), "", true);
            return;
        }
        if (caret > 0) {
            int prev = caretLeft();
            replaceRange(prev, caret, "", true);
        }
    }

    private void deleteForward() {
        if (!editable) {
            return;
        }
        if (hasSelection()) {
            replaceRange(getSelectionStart(), getSelectionEnd(), "", true);
            return;
        }
        if (caret < doc.length()) {
            int next = caretRight();
            replaceRange(caret, next, "", true);
        }
    }

    // ---- navigation ----

    /// Moves the caret to a new offset, optionally extending the selection.
    ///
    /// #### Parameters
    ///
    /// - `newCaret`: the target offset (clamped to the document)
    ///
    /// - `extend`: true to extend the selection from the current anchor
    public void moveCaret(int newCaret, boolean extend) {
        touchChrome.setShown(false);
        newCaret = doc.clamp(newCaret);
        if (extend) {
            if (anchor < 0) {
                anchor = caret;
            }
        } else {
            anchor = -1;
        }
        caret = newCaret;
        undo.breakRun();
        resetBlink();
        scrollCaretVisible();
        pushInputState();
        repaint();
    }

    // the character before the caret, as a reader counts characters
    private int caretLeft() {
        int line = doc.lineOfOffset(caret);
        int start = doc.getLineStart(line);
        return caret <= start ? caret - 1 : start + TextClusters.previous(doc.getLineText(line), caret - start);
    }

    private int caretRight() {
        int line = doc.lineOfOffset(caret);
        int start = doc.getLineStart(line);
        String text = doc.getLineText(line);
        return caret - start >= text.length() ? caret + 1
                : start + TextClusters.next(text, caret - start, text.length());
    }

    // the left or right arrow: the way it points, which in a right-to-left line is on through
    // the text for the left one. Without Shift it leaves a selection at that end of it
    private void arrow(boolean right, boolean extend) {
        boolean forward = right != (Bidi.direction(doc.getLineText(doc.lineOfOffset(caret))) == Bidi.RTL);
        if (!extend && hasSelection()) {
            moveCaret(forward ? getSelectionEnd() : getSelectionStart(), false);
        } else {
            moveCaret(forward ? caretRight() : caretLeft(), extend);
        }
    }

    private int caretVertical(int delta) {
        int cl = doc.lineOfOffset(caret);
        int col = caret - doc.getLineStart(cl);
        int target = clampInt(cl + delta, 0, doc.getLineCount() - 1);
        int lineLen = doc.getLineEnd(target) - doc.getLineStart(target);
        return doc.getLineStart(target) + Math.min(col, lineLen);
    }

    private int caretPage(boolean down) {
        int line = doc.lineOfOffset(caret);
        Font font = getEditorFont();
        int x = lineContentOffsetX(line) + measureColumnX(line, doc.getLineText(line),
                caret - doc.getLineStart(line), font);
        int target = lineAtContentY(lineTopContent(line) + (down ? 1 : -1) * Math.max(1, contentHeight()));
        return doc.getLineStart(target) + columnAtX(target, doc.getLineText(target),
                x - lineContentOffsetX(target), font);
    }

    private void lineHome(boolean extend) {
        moveCaret(doc.getLineStart(doc.lineOfOffset(caret)), extend);
    }

    private void lineEndKey(boolean extend) {
        moveCaret(doc.getLineEnd(doc.lineOfOffset(caret)), extend);
    }

    /// Selects the entire document.
    public void selectAll() {
        anchor = 0;
        caret = doc.length();
        resetBlink();
        pushInputState();
        repaint();
    }

    // ---- clipboard ----

    /// Copies the selection to the clipboard. Public so a host that owns the platform menu bar can
    /// route its Copy item here: a menu accelerator consumes the keystroke before the editor sees
    /// it, so the host has to perform the operation on the editor's behalf.
    public void copySelection() {
        if (hasSelection()) {
            Display.getInstance().copyToClipboard(doc.substring(getSelectionStart(), getSelectionEnd()));
        }
    }

    /// Cuts the selection to the clipboard. See `#copySelection()` for why this is public.
    public void cutSelection() {
        if (hasSelection() && editable) {
            copySelection();
            replaceRange(getSelectionStart(), getSelectionEnd(), "", true);
        }
    }

    /// Inserts the clipboard contents at the caret. See `#copySelection()` for why this is public.
    public void pasteClipboard() {
        if (!editable) {
            return;
        }
        ClipboardContent content = Display.getInstance().getClipboardContent();
        Object data = content == null ? Display.getInstance().getPasteDataFromClipboard() : content;
        pasteClipboardData(data);
    }

    /// Inserts clipboard data. Rich editor subclasses may override this to preserve formatting.
    protected void pasteClipboardData(Object data) {
        if (data instanceof ClipboardContent) {
            insertText(((ClipboardContent) data).getText(ClipboardContent.MIME_TEXT));
            return;
        }
        if (data instanceof RichTextClipboardData) {
            insertText(((RichTextClipboardData) data).getPlainText());
            return;
        }
        if (data instanceof String) {
            insertText((String) data);
        }
    }

    // ---- document change plumbing ----

    private void onDocumentChanged() {
        composingStart = -1;
        composingEnd = -1;
        composingBaseRemoved = null;
        composingBeforeState = null;
        touchChrome.setShown(false);
        invalidateLayout();
        resetBlink();
        scrollCaretVisible();
        if (host != null) {
            host.editorChanged();
        }
        pushInputState();
        accessibilityChanged(AccessibilityManager.CHANGE_VALUE | AccessibilityManager.CHANGE_CONTENT);
        repaint();
    }

    private int maxScroll() {
        return Math.max(0, contentTotalHeight() - contentHeight());
    }

    private int cachedMaxLineWidth = -1;

    private int maxScrollX() {
        if (cachedMaxLineWidth < 0) {
            Font f = getEditorFont();
            int w = 0;
            int lc = doc.getLineCount();
            for (int i = 0; i < lc; i++) {
                int lw = lineContentOffsetX(i) + f.stringWidth(doc.getLineText(i));
                if (lw > w) {
                    w = lw;
                }
            }
            cachedMaxLineWidth = w;
        }
        return Math.max(0, cachedMaxLineWidth - contentWidth() + getEditorFont().charWidth('m') * 2);
    }

    /// Returns the extra left offset of a line's text within the content area (0 for plain text and
    /// code; the rich text editor overrides this for list bullets, indentation, block quotes and
    /// alignment so the caret and selection line up with the drawn text).
    protected int lineContentOffsetX(int line) {
        return 0;
    }

    /// Pixel width of the substring `text[from, to)`. `Font.substringWidth` takes an offset and a length,
    /// so this converts an end index to a length for the bidi geometry helpers.
    private static int subw(Font f, String text, int from, int to) {
        if (to <= from) {
            return 0;
        }
        return f.substringWidth(text, from, to - from);
    }

    /// Returns the visual pixel x (from the start of a line) of the caret before logical column `col`.
    /// For plain left-to-right text this is simply the substring width; for lines containing right-to-left
    /// or mixed (bidirectional) text it maps the logical column through the resolved visual order so the
    /// caret lines up with the reordered glyphs. The rich text editor overrides this to measure per styled
    /// run.
    protected int measureColumnX(int line, String text, int col, Font f) {
        if (Bidi.isLeftToRight(text, isRTL())) {
            return f.substringWidth(text, 0, col);
        }
        int[][] runs = bidiRuns(text, f);
        for (int[] run : runs) {
            int lo = run[0];
            int hi = run[1];
            int lvl = run[2];
            int rx = run[3];
            if (col >= lo && col <= hi) {
                if ((lvl & 1) == 0) {
                    return rx + subw(f, text, lo, col);
                }
                return rx + subw(f, text, col, hi);
            }
        }
        return f.substringWidth(text, 0, Math.min(col, text.length()));
    }

    /// Returns the column nearest a given content-local x pixel on a line. Bidi aware: it locates the
    /// visual run containing the pixel and maps back to a logical column. The rich text editor overrides
    /// it to be styled-run aware.
    protected int columnAtX(int line, String text, int localX, Font f) {
        if (Bidi.isLeftToRight(text, isRTL())) {
            int col = 0;
            while (col < text.length()) {
                int wFull = measureColumnX(line, text, col + 1, f);
                int wHalf = (measureColumnX(line, text, col, f) + wFull) / 2;
                if (localX < wHalf) {
                    break;
                }
                col++;
            }
            return col;
        }
        int[][] runs = bidiRuns(text, f);
        for (int r = 0; r < runs.length; r++) {
            int lo = runs[r][0];
            int hi = runs[r][1];
            int lvl = runs[r][2];
            int rx = runs[r][3];
            int rw = subw(f, text, lo, hi);
            boolean lastRun = r == runs.length - 1;
            if (localX < rx + rw || lastRun) {
                if ((lvl & 1) == 0) {
                    int col = lo;
                    while (col < hi) {
                        int wa = rx + subw(f, text, lo, col);
                        int wb = rx + subw(f, text, lo, col + 1);
                        if (localX < (wa + wb) / 2) {
                            break;
                        }
                        col++;
                    }
                    return col;
                }
                int col = hi;
                while (col > lo) {
                    int wa = rx + subw(f, text, col, hi);
                    int wb = rx + subw(f, text, col - 1, hi);
                    if (localX < (wa + wb) / 2) {
                        break;
                    }
                    col--;
                }
                return col;
            }
        }
        return text.length();
    }

    /// Builds the visual directional runs of a line for bidi layout. Each entry is
    /// `{logicalStart, logicalEnd, level, runX}` where `runX` is the pixel offset of the run's left edge
    /// from the line content start. Runs are returned in visual (left to right) order.
    private int[][] bidiRuns(String text, Font f) {
        int n = text.length();
        byte[] levels = Bidi.levels(text, isRTL());
        int[] v2l = Bidi.visualOrder(levels);
        java.util.List<int[]> runs = new java.util.ArrayList<int[]>();
        int i = 0;
        while (i < n) {
            int lvl = levels[v2l[i]];
            int j = i;
            int lo = v2l[i];
            int hi = v2l[i];
            while (j < n && levels[v2l[j]] == lvl) {
                if (v2l[j] < lo) {
                    lo = v2l[j];
                }
                if (v2l[j] > hi) {
                    hi = v2l[j];
                }
                j++;
            }
            runs.add(new int[]{lo, hi + 1, lvl, 0});
            i = j;
        }
        int x = 0;
        int[][] out = runs.toArray(new int[runs.size()][]);
        for (int r = 0; r < out.length; r++) {
            out[r][3] = x;
            x += subw(f, text, out[r][0], out[r][1]);
        }
        return out;
    }

    /// Returns the visual selection segments for the logical range `[from, to)` on a line as a flat array
    /// of `{x, width, x, width, ...}` in content-local pixels. A bidi line can yield several disjoint
    /// segments; a plain line yields a single segment.
    protected int[] lineVisualSegments(int line, String text, int from, int to, Font f) {
        from = clampInt(from, 0, text.length());
        to = clampInt(to, 0, text.length());
        if (from >= to) {
            return new int[0];
        }
        if (Bidi.isLeftToRight(text, isRTL())) {
            int xa = measureColumnX(line, text, from, f);
            int xb = measureColumnX(line, text, to, f);
            return new int[]{Math.min(xa, xb), Math.abs(xb - xa)};
        }
        int[][] runs = bidiRuns(text, f);
        java.util.List<int[]> segs = new java.util.ArrayList<int[]>();
        for (int[] run : runs) {
            int lo = run[0];
            int hi = run[1];
            int lvl = run[2];
            int rx = run[3];
            int a = Math.max(from, lo);
            int b = Math.min(to, hi);
            if (a >= b) {
                continue;
            }
            int xl;
            int xr;
            if ((lvl & 1) == 0) {
                xl = rx + subw(f, text, lo, a);
                xr = rx + subw(f, text, lo, b);
            } else {
                xl = rx + subw(f, text, b, hi);
                xr = rx + subw(f, text, a, hi);
            }
            segs.add(new int[]{Math.min(xl, xr), Math.abs(xr - xl)});
        }
        int[] flat = new int[segs.size() * 2];
        for (int k = 0; k < segs.size(); k++) {
            flat[k * 2] = segs.get(k)[0];
            flat[k * 2 + 1] = segs.get(k)[1];
        }
        return flat;
    }

    private void scrollCaretVisible() {
        if (contentHeight() <= 0) {
            // The component has not been laid out yet (height is 0, so contentHeight() is
            // negative once padding is subtracted). Scrolling to the caret here would push
            // scrollY to roughly one line, hiding the first line under the title bar once the
            // real bounds arrive. Defer until laidOut() runs with a real viewport.
            return;
        }
        int cl = doc.lineOfOffset(caret);
        int top = lineTopContent(cl);
        int bottom = top + lineHeightAt(cl);
        if (top - scrollY < 0) {
            scrollY = top;
        } else if (bottom - scrollY > contentHeight()) {
            scrollY = bottom - contentHeight();
        }
        scrollY = clampInt(scrollY, 0, maxScroll());

        int caretX = caretContentX();
        int viewW = contentWidth();
        int margin = getEditorFont().charWidth('m') * 2;
        if (caretX - scrollX < margin) {
            scrollX = Math.max(0, caretX - margin);
        } else if (caretX - scrollX > viewW - margin) {
            scrollX = caretX - viewW + margin;
        }
        int maxX = Math.max(0, caretLineWidth() - viewW + margin);
        scrollX = clampInt(scrollX, 0, maxX);
    }

    private int caretContentX() {
        int cl = doc.lineOfOffset(caret);
        int col = caret - doc.getLineStart(cl);
        String line = doc.getLineText(cl);
        if (col > line.length()) {
            col = line.length();
        }
        return lineContentOffsetX(cl) + measureColumnX(cl, line, col, getEditorFont());
    }

    private int caretLineWidth() {
        int cl = doc.lineOfOffset(caret);
        return lineContentOffsetX(cl) + getEditorFont().stringWidth(doc.getLineText(cl));
    }

    private void resetBlink() {
        caretOn = true;
        lastBlink = AnimationTime.now();
    }

    @Override
    protected void laidOut() {
        super.laidOut();
        // Now that the real viewport height is known, apply any scroll-to-caret that was
        // deferred while the component was unlaid-out (see scrollCaretVisible), and re-clamp
        // a stale scroll offset into range.
        scrollY = clampInt(scrollY, 0, maxScroll());
        scrollCaretVisible();
    }

    // ---- focus + input source lifecycle ----

    @Override
    protected void focusGained() {
        super.focusGained();
        // Typing happens on key release, and Display drops any release whose code does not match
        // the most recent press. Anyone typing at speed presses the next key before releasing the
        // last one, so releases were being discarded and characters silently vanished -- always
        // the same ones, because it depends on which pairs overlap. Multi key mode delivers every
        // release. Only an editor that found the mode off turns it on, and only that editor turns
        // it back off on focus loss; an application that runs in multi key mode by choice is left
        // alone rather than having the mode switched off underneath it.
        if (!multiKeyModeInstalled && !Display.getInstance().isMultiKeyMode()) {
            Display.getInstance().setMultiKeyMode(true);
            multiKeyModeInstalled = true;
        }
        startInput();
        // Gated on the top level, not on an enclosing Form: getComponentForm() is
        // null by design inside a Window, so the old guard skipped the registration
        // there entirely and the caret never blinked.
        TopLevelContainer focusTop = getTopLevelContainer();
        if (!animRegistered && focusTop != null) {
            caretAnimationHost = focusTop;
            focusTop.registerAnimated(this);
            animRegistered = true;
        }
        resetBlink();
        repaint();
    }

    /// Switches multi key mode back off, and only if this editor is the one that switched it on.
    /// An editor that found the mode already on, or that was initialized but never focused, must
    /// not touch it: doing so would switch the mode off underneath whoever does own it, bringing
    /// back the dropped keystrokes this exists to prevent.
    private void restoreMultiKeyMode() {
        if (!multiKeyModeInstalled) {
            return;
        }
        multiKeyModeInstalled = false;
        Display.getInstance().setMultiKeyMode(false);
    }

    @Override
    protected void focusLost() {
        super.focusLost();
        restoreMultiKeyMode();
        stopInput();
        // Deregistration is driven by animRegistered rather than by an enclosing
        // Form, so an editor that registered inside a Window is also released.
        if (animRegistered) {
            // The top level that took the registration, not whatever this editor
            // resolves to now: focus can be lost *because* the editor was removed, in
            // which case resolving again answers null and the caret animation stays on
            // the original for good.
            if (caretAnimationHost != null) {
                caretAnimationHost.deregisterAnimated(this);
                caretAnimationHost = null;
            }
            animRegistered = false;
        }
        repaint();
    }

    @Override
    protected void deinitialize() {
        super.deinitialize();
        // Removing a focused component clears the form's focus without firing focusLost
        // (Container.removeComponentImpl uses setFocusedInternal), so release the platform
        // input session here or the stale handle would block startInput on the next focus
        // gain, leaving the editor deaf until an explicit focus round-trip. The form also
        // drops animation registrations on deinit, so reset the flag to re-register the
        // caret blink when focus returns. Multi key mode is restored here for the same reason:
        // focusLost never runs on this path and the setting is global.
        restoreMultiKeyMode();
        stopInput();
        animRegistered = false;
    }

    private void startInput() {
        if (host != null && editable && host.isTextInputSupported()) {
            // a leftover handle means an unbalanced lifecycle (e.g. the view was re-added while
            // a session was bound); release it so the session is rebound to the current state
            if (inputHandle != null) {
                host.stopTextInput(inputHandle);
            }
            inputHandle = host.startTextInput(this, getConfig());
            inputActive = inputHandle != null;
        }
    }

    private void stopInput() {
        if (host != null && inputHandle != null) {
            host.stopTextInput(inputHandle);
        }
        inputHandle = null;
        inputActive = false;
        lateKey = 0;
    }

    private void pushInputState() {
        reportCaret();
        if (host != null && inputActive) {
            host.updateTextInputState(inputHandle, getEditingState());
        }
    }

    @Override
    public boolean animate() {
        boolean sup = super.animate();
        if (hasFocus()) {
            long now = AnimationTime.now();
            if (now - lastBlink >= 500) {
                caretOn = !caretOn;
                lastBlink = now;
                return true;
            }
        }
        return sup;
    }

    // ---- pointer ----

    private long lastClickTime;
    private int lastClickOffset = -1;
    private int clickCount;
    private boolean multiClickSelecting;
    private boolean touchPointerGesture;
    private boolean touchScrolling;
    private int pointerPressX;
    private int pointerPressY;
    private int pointerPressScrollX;
    private int pointerPressScrollY;
    private int pointerPressCaret;
    private int pointerPressAnchor;

    @Override
    public void pointerPressed(int x, int y) {
        requestFocus();
        touchPointerGesture = !Display.getInstance().isDesktop();
        touchScrolling = false;
        pointerPressX = x;
        pointerPressY = y;
        pointerPressScrollX = scrollX;
        pointerPressScrollY = scrollY;
        pointerPressCaret = caret;
        pointerPressAnchor = anchor;
        if (handleTouchSelectionPress(x, y)) {
            return;
        }
        int off = offsetAtPoint(x, y);
        long now = System.currentTimeMillis();
        if (now - lastClickTime < 400 && Math.abs(off - lastClickOffset) <= 1) {
            clickCount++;
        } else {
            clickCount = 1;
        }
        lastClickTime = now;
        lastClickOffset = off;
        if (clickCount == 2) {
            multiClickSelecting = true;
            selectWordAt(off);
            return;
        }
        if (clickCount >= 3) {
            multiClickSelecting = true;
            selectLineAt(off);
            return;
        }
        multiClickSelecting = false;
        caret = off;
        anchor = off;
        resetBlink();
        pushInputState();
        repaint();
    }

    @Override
    public void pointerDragged(int x, int y) {
        if (draggingHandle != 0) {
            caret = offsetAtPoint(x, y);
            loupeActive = true;
            loupeOffset = caret;
            resetBlink();
            scrollCaretVisible();
            reportCaret();
            repaint();
            return;
        }
        if (loupeActive) {
            // long-press caret placement drag: keep the magnifier following the finger
            caret = offsetAtPoint(x, y);
            loupeOffset = caret;
            resetBlink();
            scrollCaretVisible();
            reportCaret();
            repaint();
            return;
        }
        if (touchPointerGesture && !multiClickSelecting) {
            int dx = x - pointerPressX;
            int dy = y - pointerPressY;
            int threshold = Math.max(4, getEditorFont().getHeight() / 3);
            if (touchScrolling || Math.abs(dx) > threshold || Math.abs(dy) > threshold) {
                touchScrolling = true;
                caret = pointerPressCaret;
                anchor = pointerPressAnchor;
                reportCaret();
                scrollX = clampInt(pointerPressScrollX - dx, 0, maxScrollX());
                scrollY = clampInt(pointerPressScrollY - dy, 0, maxScroll());
                clickCount = 0;
                lastClickOffset = -1;
                repaint();
            }
            return;
        }
        if (multiClickSelecting) {
            return;
        }
        caret = offsetAtPoint(x, y);
        resetBlink();
        scrollCaretVisible();
        reportCaret();
        repaint();
    }

    @Override
    public void pointerReleased(int x, int y) {
        boolean wasLoupe = loupeActive;
        loupeActive = false;
        if (touchScrolling) {
            touchScrolling = false;
            pushInputState();
            repaint();
            return;
        }
        if (draggingHandle != 0) {
            caret = offsetAtPoint(x, y);
            draggingHandle = 0;
            touchChrome.setShown(hasSelection());
            pushInputState();
            repaint();
            return;
        }
        if (wasLoupe) {
            // finished a long-press caret placement / word selection; keep the current selection or caret
            pushInputState();
            repaint();
            return;
        }
        if (multiClickSelecting) {
            multiClickSelecting = false;
            return;
        }
        caret = offsetAtPoint(x, y);
        if (anchor == caret) {
            anchor = -1;
        }
        pushInputState();
        repaint();
    }

    // ---- raw keyboard (reference path when no platform input source) ----

    private boolean isPrimaryModifierDown() {
        Display d = Display.getInstance();
        return d.isMetaKeyDown() || d.isControlKeyDown();
    }

    private boolean handleShortcut(int keyCode) {
        Display d = Display.getInstance();
        if (!(d.isMetaKeyDown() || d.isControlKeyDown()) || d.isAltKeyDown()) {
            return false;
        }
        char ch = Character.toLowerCase((char) keyCode);
        if (ch == 'c') {
            copySelection();
            return true;
        }
        if (ch == 'x') {
            cutSelection();
            return true;
        }
        if (ch == 'v') {
            pasteClipboard();
            return true;
        }
        if (ch == 'a') {
            selectAll();
            return true;
        }
        if (ch == 'z') {
            if (d.isShiftKeyDown()) {
                performRedo();
            } else {
                performUndo();
            }
            return true;
        }
        if (ch == 'y') {
            performRedo();
            return true;
        }
        return false;
    }

    private boolean handleNavKey(int keyCode) {
        Display d = Display.getInstance();
        boolean shift = d.isShiftKeyDown();
        boolean word = d.isAltKeyDown();
        boolean lineJump = d.isMetaKeyDown() || d.isControlKeyDown();
        int action = d.getGameAction(keyCode);
        if (action == Display.GAME_LEFT) {
            if (lineJump) {
                lineHome(shift);
            } else if (word) {
                moveCaret(wordLeft(), shift);
            } else {
                arrow(false, shift);
            }
            return true;
        }
        if (action == Display.GAME_RIGHT) {
            if (lineJump) {
                lineEndKey(shift);
            } else if (word) {
                moveCaret(wordRight(), shift);
            } else {
                arrow(true, shift);
            }
            return true;
        }
        if (action == Display.GAME_UP) {
            if (lineJump) {
                moveCaret(0, shift);
            } else {
                moveCaret(caretVertical(-1), shift);
            }
            return true;
        }
        if (action == Display.GAME_DOWN) {
            if (lineJump) {
                moveCaret(doc.length(), shift);
            } else {
                moveCaret(caretVertical(1), shift);
            }
            return true;
        }
        if (keyCode == 8) {
            deleteBackward();
            return true;
        }
        if (keyCode == 127) {
            deleteForward();
            return true;
        }
        return false;
    }

    private int wordCodePointAt(int offset) {
        char first = doc.charAt(offset);
        if (Character.isHighSurrogate(first) && offset + 1 < doc.length()
                && Character.isLowSurrogate(doc.charAt(offset + 1))) {
            return Character.toCodePoint(first, doc.charAt(offset + 1));
        }
        return first;
    }

    private int previousWordOffset(int offset) {
        int previous = offset - 1;
        if (previous > 0 && Character.isLowSurrogate(doc.charAt(previous))
                && Character.isHighSurrogate(doc.charAt(previous - 1))) {
            previous--;
        }
        return previous;
    }

    private boolean wordCharacterAt(int offset) {
        int cp = wordCodePointAt(offset);
        while (WordCharacters.isMark(cp)) {
            if (offset == 0) {
                return false;
            }
            offset = previousWordOffset(offset);
            cp = wordCodePointAt(offset);
        }
        return WordCharacters.isWordCharacter(cp);
    }

    private int visualWord(boolean right) {
        int line = doc.lineOfOffset(caret);
        int start = doc.getLineStart(line);
        String text = doc.getLineText(line);
        Font font = getEditorFont();
        int x = measureColumnX(line, text, caret - start, font);
        int best = caret;
        int distance = Integer.MAX_VALUE;
        // Examine word edges in rendered order, so mixed-direction runs retain
        // spatial left/right semantics instead of reversing the whole paragraph.
        int[][] runs = bidiRuns(text, font);
        for (int[] run : runs) {
            int p = run[0];
            while (p < run[1]) {
                if (!wordCharacterAt(start + p)) {
                    p += Character.charCount(wordCodePointAt(start + p));
                    continue;
                }
                int lo = p;
                do {
                    p += Character.charCount(wordCodePointAt(start + p));
                } while (p < run[1] && wordCharacterAt(start + p));
                boolean rtl = (run[2] & 1) != 0;
                int edge = right == rtl ? lo : p;
                int[] segments = lineVisualSegments(line, text, lo, p, font);
                int edgeX = right ? Integer.MIN_VALUE : Integer.MAX_VALUE;
                for (int i = 0; i < segments.length; i += 2) {
                    edgeX = right ? Math.max(edgeX, segments[i] + segments[i + 1])
                            : Math.min(edgeX, segments[i]);
                }
                int delta = right ? edgeX - x : x - edgeX;
                if (delta > 0 && delta < distance) {
                    distance = delta;
                    best = start + edge;
                }
            }
        }
        if (best != caret) {
            return best;
        }
        // A line can end in punctuation or contain no word characters at all.
        if (runs.length > 0) {
            int[] edgeRun = runs[right ? runs.length - 1 : 0];
            boolean rtl = (edgeRun[2] & 1) != 0;
            int edge = start + edgeRun[right == rtl ? 0 : 1];
            if (edge != caret) {
                return edge;
            }
        }
        // At the visual line edge continue in the paragraph's reading order.
        boolean forward = right != isRTL();
        int adjacent = line + (forward ? 1 : -1);
        if (adjacent >= 0 && adjacent < doc.getLineCount()) {
            return forward ? doc.getLineStart(adjacent) : doc.getLineEnd(adjacent);
        }
        return caret;
    }

    private int wordLeft() {
        int p = caret;
        while (p > 0 && !wordCharacterAt(previousWordOffset(p))) {
            p = previousWordOffset(p);
        }
        while (p > 0 && wordCharacterAt(previousWordOffset(p))) {
            p = previousWordOffset(p);
        }
        return p;
    }

    private int wordRight() {
        int p = caret;
        int n = doc.length();
        while (p < n && !wordCharacterAt(p)) {
            p += Character.charCount(wordCodePointAt(p));
        }
        while (p < n && wordCharacterAt(p)) {
            p += Character.charCount(wordCodePointAt(p));
        }
        return p;
    }

    private void selectWordAt(int offset) {
        int s = offset;
        int e = offset;
        while (s > 0 && wordCharacterAt(previousWordOffset(s))) {
            s = previousWordOffset(s);
        }
        while (e < doc.length() && wordCharacterAt(e)) {
            e += Character.charCount(wordCodePointAt(e));
        }
        anchor = s;
        caret = e;
        resetBlink();
        pushInputState();
        repaint();
    }

    private void selectLineAt(int offset) {
        int line = doc.lineOfOffset(offset);
        anchor = doc.getLineStart(line);
        caret = doc.getLineEnd(line);
        resetBlink();
        pushInputState();
        repaint();
    }

    // The last key typed by isLateKey, whose release is then not typed again.
    private int lateKey;

    // A key that reaches the view through the key pipeline while a session is bound. Every port
    // hands a typed key to the session once one is bound and to the pipeline only before that,
    // deciding as the key arrives; the session is bound on an EDT cycle after the focus arrives,
    // so the keys typed just before -- the rest of a word whose first letter opened this editor
    // in a grid cell -- were queued for the pipeline and are delivered here with the session
    // already up. Ignoring them lost them ("Revenue" became "R"), and they cannot come through
    // the session as well, so they are typed here. On the press: Android hands the release of
    // such a key to the session instead.
    private boolean isLateKey(int keyCode) {
        if (!inputActive || !editable || keyCode < 32 || keyCode == 127 || keyCode >= 0xFFFF
                || isPrimaryModifierDown() || Display.getInstance().isAltKeyDown()) {
            return false;
        }
        int action = Display.getInstance().getGameAction(keyCode);
        return action != Display.GAME_UP && action != Display.GAME_DOWN && action != Display.GAME_LEFT
                && action != Display.GAME_RIGHT && action != Display.GAME_FIRE;
    }

    @Override
    public void keyPressed(int keyCode) {
        if (isLateKey(keyCode)) {
            lateKey = keyCode;
            insertText(String.valueOf((char) keyCode));
            return;
        }
        if (!inputActive && editable) {
            if (handleShortcut(keyCode)) {
                return;
            }
            if (handleNavKey(keyCode)) {
                return;
            }
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void keyRepeated(int keyCode) {
        if (!inputActive && editable && !isPrimaryModifierDown() && handleNavKey(keyCode)) {
            return;
        }
        super.keyRepeated(keyCode);
    }

    @Override
    public void keyReleased(int keyCode) {
        if (lateKey != 0 && keyCode == lateKey) {
            lateKey = 0;
            return;
        }
        if (!inputActive && editable) {
            if (isPrimaryModifierDown() || Display.getInstance().isAltKeyDown()) {
                // modifier combos are handled in keyPressed; never type the raw character
                return;
            }
            if (keyCode == 10 || keyCode == 13) {
                insertText("\n");
                return;
            }
            if (keyCode == 9) {
                insertText("\t");
                return;
            }
            int action = Display.getInstance().getGameAction(keyCode);
            if (action == 0 && keyCode >= 32 && keyCode != 127) {
                insertText(String.valueOf((char) keyCode));
                return;
            }
        }
        super.keyReleased(keyCode);
    }

    // ---- TextInputClient ----

    @Override
    public void commitText(String text) {
        if (!editable) {
            return;
        }
        if (composingStart >= 0) {
            // Finalize the composition as ONE undo unit spanning from the pre-composition
            // document (including any selection the first compose replaced) to the committed
            // text. The intermediate compose updates were never recorded, so recording the
            // plain range replacement here would put stale offsets on the undo stack.
            int base = composingStart;
            String removed = composingBaseRemoved == null ? "" : composingBaseRemoved;
            Object before = composingBeforeState;
            replaceRange(composingStart, composingEnd, text, false);
            composingBaseRemoved = null;
            composingBeforeState = null;
            String inserted = doc.substring(base, caret);
            if (removed.length() > 0 || inserted.length() > 0) {
                undo.breakRun();
                undo.record(base, removed, inserted, before, captureDocumentState());
                undo.breakRun();
            }
            return;
        }
        if (handleTypedText(text)) {
            return;
        }
        replaceRange(getSelectionStart(), getSelectionEnd(), text, true);
    }

    @Override
    public void setComposingText(String text, int relativeCaret) {
        if (!editable) {
            return;
        }
        String value = EditorDocument.normalizeText(text == null ? "" : text);
        int start;
        int end;
        if (composingStart >= 0) {
            start = composingStart;
            end = composingEnd;
        } else {
            start = getSelectionStart();
            end = getSelectionEnd();
        }
        start = doc.clamp(start);
        end = doc.clamp(end);
        if (!isEditAllowed(start, end)) {
            return;
        }
        if (composingStart < 0) {
            // snapshot the pre-composition document so the whole composition (including the
            // selection this first compose replaces) finalizes as a single undo unit in
            // commitText / finishComposing; intermediate compose updates are never recorded
            composingBaseRemoved = doc.substring(start, end);
            composingBeforeState = captureDocumentState();
            composingBeforeCaret = caret;
            composingBeforeAnchor = anchor;
        }
        String removed = doc.substring(start, end);
        doc.delete(start, end);
        doc.insert(start, value);
        composingStart = start;
        composingEnd = start + value.length();
        caret = composingEnd;
        anchor = -1;
        // composition is not recorded until finalized; keep undo aware of the net removal only once
        undo.breakRun();
        documentEdited(start);
        documentReplaced(start, removed, value);
        if (removed.length() > 0 || value.length() > 0) {
            invalidateLayout();
            resetBlink();
            scrollCaretVisible();
            if (host != null) {
                host.editorChanged();
            }
            pushInputState();
            accessibilityChanged(AccessibilityManager.CHANGE_VALUE | AccessibilityManager.CHANGE_CONTENT);
            repaint();
        }
    }

    @Override
    public void cancelComposing() {
        if (composingStart < 0) {
            return;
        }
        Object before = composingBeforeState;
        int oldCaret = composingBeforeCaret;
        int oldAnchor = composingBeforeAnchor;
        replaceRange(composingStart, composingEnd,
                composingBaseRemoved == null ? "" : composingBaseRemoved, false);
        restoreDocumentState(before);
        caret = doc.clamp(oldCaret);
        anchor = oldAnchor < 0 ? -1 : doc.clamp(oldAnchor);
        invalidateLayout();
        scrollCaretVisible();
        pushInputState();
        repaint();
    }

    @Override
    public void finishComposing() {
        if (composingStart >= 0) {
            // the composed text stays; record the whole composition as one undo unit against
            // the pre-composition snapshot
            String inserted = doc.substring(composingStart, composingEnd);
            String removed = composingBaseRemoved == null ? "" : composingBaseRemoved;
            if (removed.length() > 0 || inserted.length() > 0) {
                undo.breakRun();
                undo.record(composingStart, removed, inserted, composingBeforeState, captureDocumentState());
                undo.breakRun();
            }
        }
        composingStart = -1;
        composingEnd = -1;
        composingBaseRemoved = null;
        composingBeforeState = null;
    }

    @Override
    public void deleteSurroundingText(int before, int after) {
        if (!editable) {
            return;
        }
        int s = doc.clamp(caret - Math.max(0, before));
        int e = doc.clamp(caret + Math.max(0, after));
        replaceRange(s, e, "", true);
    }

    private int paragraphBoundary(boolean forward, boolean advance) {
        int line = doc.lineOfOffset(caret);
        if (forward) {
            if (advance && caret == doc.getLineEnd(line) && line + 1 < doc.getLineCount()) {
                line++;
            }
            return doc.getLineEnd(line);
        }
        if (advance && caret == doc.getLineStart(line) && line > 0) {
            line--;
        }
        return doc.getLineStart(line);
    }

    @Override
    public void onKeyCommand(int command, int modifiers) {
        boolean extend = (modifiers & MOD_SHIFT) != 0;
        // Ctrl / Cmd jump to the line (horizontal) or document (vertical) edge; Alt jumps by word.
        // Mirrors the raw handleNavKey path so the modifiers behave the same whether or not a
        // platform text-input source is active.
        boolean lineJump = (modifiers & MOD_CTRL) != 0;
        boolean word = (modifiers & MOD_ALT) != 0;
        switch (command) {
            case KEY_WORD_LEFT:
                moveCaret(visualWord(false), extend);
                break;
            case KEY_WORD_RIGHT:
                moveCaret(visualWord(true), extend);
                break;
            case KEY_LEFT:
                if (lineJump) {
                    lineHome(extend);
                } else if (word) {
                    // a word back in reading order; KEY_WORD_LEFT is the one that goes the way
                    // the key points
                    moveCaret(wordLeft(), extend);
                } else {
                    arrow(false, extend);
                }
                break;
            case KEY_RIGHT:
                if (lineJump) {
                    lineEndKey(extend);
                } else if (word) {
                    moveCaret(wordRight(), extend);
                } else {
                    arrow(true, extend);
                }
                break;
            case KEY_UP:
                moveCaret(lineJump ? 0 : word ? paragraphBoundary(false, true) : caretVertical(-1), extend);
                break;
            case KEY_DOWN:
                moveCaret(lineJump ? doc.length() : word ? paragraphBoundary(true, true) : caretVertical(1), extend);
                break;
            case KEY_HOME:
                if (lineJump) {
                    moveCaret(0, extend);
                } else if (word) {
                    moveCaret(paragraphBoundary(false, false), extend);
                } else {
                    lineHome(extend);
                }
                break;
            case KEY_END:
                if (lineJump) {
                    moveCaret(doc.length(), extend);
                } else if (word) {
                    moveCaret(paragraphBoundary(true, false), extend);
                } else {
                    lineEndKey(extend);
                }
                break;
            case KEY_PAGE_UP:
                moveCaret(caretPage(false), extend);
                break;
            case KEY_PAGE_DOWN:
                moveCaret(caretPage(true), extend);
                break;
            case KEY_SCROLL_PAGE_UP:
                scrollByPixels(0, Math.max(1, contentHeight()));
                break;
            case KEY_SCROLL_PAGE_DOWN:
                scrollByPixels(0, -Math.max(1, contentHeight()));
                break;
            case KEY_BACKSPACE:
                if (word && !hasSelection() && editable) {
                    int start = wordLeft();
                    if (start != caret) {
                        replaceRange(start, caret, "", true);
                    }
                } else {
                    deleteBackward();
                }
                break;
            case KEY_DELETE:
                if (word && !hasSelection() && editable) {
                    int end = wordRight();
                    if (end != caret) {
                        replaceRange(caret, end, "", true);
                    }
                } else {
                    deleteForward();
                }
                break;
            case KEY_COPY:
                copySelection();
                break;
            case KEY_CUT:
                cutSelection();
                break;
            case KEY_PASTE:
                pasteClipboard();
                break;
            case KEY_SELECT_ALL:
                selectAll();
                break;
            case KEY_UNDO:
                performUndo();
                break;
            case KEY_REDO:
                performRedo();
                break;
            case KEY_TAB:
                if (editable) {
                    handleTab((modifiers & MOD_SHIFT) != 0);
                }
                break;
            default:
                break;
        }
    }

    /// Undoes the last edit: through the history when there is one, so the
    /// last change anywhere it serves is taken back, as an application's
    /// "Undo" button would.
    public void performUndo() {
        if (undoHistory != null) {
            undoHistory.undo();
        } else {
            undoLocal();
        }
    }

    /// Redoes the last undone edit, through the history when there is one.
    public void performRedo() {
        if (undoHistory != null) {
            undoHistory.redo();
        } else {
            redoLocal();
        }
    }

    void undoLocal() {
        UndoManager.Edit edit = undo.undoEdit(doc);
        if (edit != null) {
            caret = doc.clamp(edit.start + edit.removed.length());
            anchor = -1;
            documentEdited(edit.start);
            documentReplaced(edit.start, edit.inserted, edit.removed);
            restoreDocumentState(edit.beforeState);
            onDocumentChanged();
        }
    }

    void redoLocal() {
        UndoManager.Edit edit = undo.redoEdit(doc);
        if (edit != null) {
            caret = doc.clamp(edit.start + edit.inserted.length());
            anchor = -1;
            documentEdited(edit.start);
            documentReplaced(edit.start, edit.removed, edit.inserted);
            restoreDocumentState(edit.afterState);
            onDocumentChanged();
        }
    }

    @Override
    public void onEditorAction(int action) {
        if (action == TextInputConfig.ACTION_DEFAULT && editable) {
            insertText("\n");
        }
    }

    @Override
    public TextInputState getEditingState() {
        return new TextInputState(doc.getText(), anchor < 0 ? caret : anchor, caret, composingStart, composingEnd);
    }

    /// Measures all insertion positions with one bulk request per directional run. Subclasses
    /// with styled runs or inline objects override this alongside measureColumnX().
    protected int[] measureLineCaretPositions(int line, String text, Font font) {
        if (Bidi.isLeftToRight(text, isRTL())) {
            return font.getTextRunPositions(text, false);
        }
        int[] positions = new int[text.length() + 1];
        boolean[] assigned = new boolean[positions.length];
        for (int[] run : bidiRuns(text, font)) {
            int[] runPositions = font.getTextRunPositions(text.substring(run[0], run[1]), (run[2] & 1) != 0);
            for (int i = 0; i < runPositions.length; i++) {
                int column = run[0] + i;
                if (!assigned[column]) {
                    positions[column] = run[3] + runPositions[i];
                    assigned[column] = true;
                }
            }
        }
        return positions;
    }

    @Override
    public com.codename1.ui.TextInputGeometry getGeometrySnapshot() {
        Font font = getEditorFont();
        int first = lineAtContentY(scrollY);
        int last = Math.min(doc.getLineCount() - 1, lineAtContentY(scrollY + Math.max(0, contentHeight())));
        java.util.List<int[]> lines = new java.util.ArrayList<int[]>();
        int size = 0;
        int left = getAbsoluteX();
        int right = left + getWidth();
        for (int line = first; line <= last; line++) {
            String text = doc.getLineText(line);
            int[] positions = measureLineCaretPositions(line, text, font);
            int x = left + getContentLeftInset() + lineContentOffsetX(line) - scrollX;
            int y = getAbsoluteY() + getStyle().getPaddingTop() + lineTopContent(line) - scrollY;
            int height = lineHeightAt(line);
            int start = doc.getLineStart(line);
            int[] points = new int[positions.length * 5];
            int count = 0;
            for (int col = 0; col < positions.length; col++) {
                int px = x + positions[col];
                // Keep visible positions and the endpoints of a character crossing either edge.
                int previous = x + positions[Math.max(0, col - 1)];
                int next = x + positions[Math.min(positions.length - 1, col + 1)];
                if (Math.max(px, Math.max(previous, next)) < left
                        || Math.min(px, Math.min(previous, next)) > right) {
                    continue;
                }
                points[count++] = start + col;
                points[count++] = px;
                points[count++] = y;
                points[count++] = Math.max(1, font.getHeight() / 16);
                points[count++] = height;
            }
            int[] visible = new int[count];
            System.arraycopy(points, 0, visible, 0, count);
            lines.add(visible);
            size += count;
        }
        int[] points = new int[size];
        int at = 0;
        for (int[] line : lines) {
            System.arraycopy(line, 0, points, at, line.length);
            at += line.length;
        }
        return new com.codename1.ui.TextInputGeometry(points, anchor < 0 ? caret : anchor, caret,
                selectionRects(getSelectionStart(), getSelectionEnd(), first, last), getCaretRect());
    }

    @Override
    public int[] getCaretRect() {
        return rectForOffset(caret);
    }

    @Override
    public int[] rectForOffset(int offset) {
        offset = doc.clamp(offset);
        Font f = getEditorFont();
        int cl = doc.lineOfOffset(offset);
        int col = offset - doc.getLineStart(cl);
        String line = doc.getLineText(cl);
        if (col > line.length()) {
            col = line.length();
        }
        int localX = getContentLeftInset() + lineContentOffsetX(cl) + measureColumnX(cl, line, col, f) - scrollX;
        int localY = getStyle().getPaddingTop() + lineTopContent(cl) - scrollY;
        return new int[]{getAbsoluteX() + localX, getAbsoluteY() + localY, Math.max(1, f.getHeight() / 16), lineHeightAt(cl)};
    }

    @Override
    public int getTextLength() {
        return doc.length();
    }

    @Override
    public String getTextRange(int start, int end) {
        start = doc.clamp(start);
        end = doc.clamp(end);
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        return doc.substring(start, end);
    }

    @Override
    public int[] selectionRects(int start, int end) {
        return selectionRects(start, end, 0, doc.getLineCount() - 1);
    }

    private int[] selectionRects(int start, int end, int firstVisibleLine, int lastVisibleLine) {
        start = doc.clamp(start);
        end = doc.clamp(end);
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        Font f = getEditorFont();
        int firstLine = doc.lineOfOffset(start);
        int lastLine = doc.lineOfOffset(end);
        java.util.List<int[]> rects = new java.util.ArrayList<int[]>();
        for (int ln = Math.max(firstLine, firstVisibleLine); ln <= Math.min(lastLine, lastVisibleLine); ln++) {
            int ls = doc.getLineStart(ln);
            int le = doc.getLineEnd(ln);
            String text = doc.getLineText(ln);
            int a = clampInt(Math.max(start, ls) - ls, 0, text.length());
            int b = clampInt(Math.min(end, le) - ls, 0, text.length());
            int lx = getContentLeftInset() + lineContentOffsetX(ln) - scrollX;
            int y = getStyle().getPaddingTop() + lineTopContent(ln) - scrollY;
            // A bidi line can produce several disjoint visual rectangles for one logical range.
            int[] segs = lineVisualSegments(ln, text, a, b, f);
            boolean crossesEol = ln < lastLine && end > le;
            if (segs.length == 0 && crossesEol) {
                int ex = lx + measureColumnX(ln, text, text.length(), f);
                rects.add(new int[]{getAbsoluteX() + ex, getAbsoluteY() + y, f.charWidth(' '), lineHeightAt(ln)});
            }
            for (int si = 0; si < segs.length; si += 2) {
                int rx = lx + segs[si];
                int rw = segs[si + 1];
                // extend the last segment to cover the trailing newline when the selection wraps
                if (crossesEol && si == segs.length - 2) {
                    rw += f.charWidth(' ');
                }
                rects.add(new int[]{getAbsoluteX() + rx, getAbsoluteY() + y, Math.max(1, rw), lineHeightAt(ln)});
            }
        }
        int[] out = new int[rects.size() * 4];
        for (int i = 0; i < rects.size(); i++) {
            int[] r = rects.get(i);
            out[i * 4] = r[0];
            out[i * 4 + 1] = r[1];
            out[i * 4 + 2] = r[2];
            out[i * 4 + 3] = r[3];
        }
        return out;
    }

    @Override
    public void replaceRange(int start, int end, String text) {
        replaceRange(start, end, text, true);
    }

    @Override
    public void setSelectionRange(int start, int end) {
        start = doc.clamp(start);
        end = doc.clamp(end);
        anchor = start == end ? -1 : start;
        caret = end;
        resetBlink();
        scrollCaretVisible();
        repaint();
        // the platform chose it, so it is told the application and not the platform
        reportCaret();
    }

    @Override
    public TextInputConfig getConfig() {
        TextInputConfig cfg = new TextInputConfig();
        if (codeMode) {
            cfg.setAutoCorrect(false).setAutoCapitalize(false);
        }
        cfg.setMultiline(true);
        return cfg;
    }

    @Override
    public void inputFocusGained() {
    }

    @Override
    public void inputFocusLost() {
    }

    // ---- preferred size ----

    @Override
    protected Dimension calcPreferredSize() {
        Font f = getEditorFont();
        int w = 20 * f.charWidth('m') + getContentLeftInset() + getStyle().getPaddingRightNoRTL();
        int h = 6 * getLineHeight() + getStyle().getPaddingTop() + getStyle().getPaddingBottom();
        return new Dimension(w, h);
    }
}
