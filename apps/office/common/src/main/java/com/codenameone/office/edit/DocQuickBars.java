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

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.ui.Shell;

/// The two bars that come to the text instead of the text going to the toolbar: a small
/// format bar floating over a selection, and the insert menu that a `/` typed on an empty
/// line opens at the caret.
public final class DocQuickBars {
    /// The commands the floating bar offers, in order.
    static final String[] SELECTION_TOOLS = {
        "format.bold", "format.italic", "format.underline", "format.strikethrough",
        "format.highlight", "insert.link", com.codenameone.office.ui.CommentCommands.INSERT};

    /// The clipboard commands the bar adds above them under a finger, in order.
    static final String[] TOUCH_TOOLS = {"edit.cut", "edit.copy", "edit.paste"};

    private final DocumentView view;
    private final CommandBar bar;
    // the card on screen: the clipboard row under a finger, and the format row
    private final Container card = new Container(BoxLayout.y(), "SelectionBar");
    private final Container clipboard = new Container(BoxLayout.x());
    private final Container floating = new Container(BoxLayout.x());
    private Container layer;
    private boolean slashPending;

    private DocQuickBars(DocumentView view, CommandSet commands, CommandBar bar) {
        this.view = view;
        this.bar = bar;
        card.setName("selection.bar");
        clipboard.setName("selection.clipboard");
        for (String id : SELECTION_TOOLS) {
            addTool(floating, commands, id);
        }
        for (String id : TOUCH_TOOLS) {
            addTool(clipboard, commands, id);
        }
        Button all = Shell.tool(FontImage.MATERIAL_SELECT_ALL, "Select all", e -> {
            view.selectAll();
            place();
        });
        all.setName("selection:edit.selectAll");
        clipboard.add(all);
        card.add(floating);
        // A finger has no Ctrl-C, and the document's own touch toolbar sat under this card,
        // each covering the other: under a finger the card carries the clipboard instead.
        view.setTouchToolbarEnabled(false);
    }

    private void addTool(Container row, CommandSet commands, String id) {
        final OfficeCommand c = commands.get(id);
        if (c == null || c.isHidden()) {
            return;
        }
        final Button[] holder = new Button[1];
        Button b = Shell.tool(c.getIcon(), c.getLabel(), e -> {
            if (c.run(holder[0])) {
                commands.fireChanged();
            }
            place();
        });
        b.setName("selection:" + id);
        holder[0] = b;
        row.add(b);
    }

    /// Attaches both bars to a document.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document
    /// - `commands`: its commands
    /// - `bar`: its command bar, which holds the insert menu
    ///
    /// #### Returns
    ///
    /// the bars
    public static DocQuickBars install(DocumentView view, CommandSet commands, CommandBar bar) {
        final DocQuickBars q = new DocQuickBars(view, commands, bar);
        view.addCaretListener(e -> q.caretMoved());
        commands.addChangeListener(q::place);
        return q;
    }

    /// The floating format bar's row of format buttons, for tests and the app's own probes.
    ///
    /// #### Returns
    ///
    /// the format buttons
    public Container getSelectionBar() {
        return floating;
    }

    /// The row of clipboard buttons the bar adds under a finger, for tests.
    ///
    /// #### Returns
    ///
    /// the clipboard buttons, on screen only while the selection is made by touch
    public Container getClipboardRow() {
        return clipboard;
    }

    /// Whether the floating bar is on screen.
    ///
    /// #### Returns
    ///
    /// true while a selection shows it
    public boolean isSelectionBarShowing() {
        return card.getParent() != null;
    }

    private void caretMoved() {
        place();
        if (slashTyped()) {
            if (!slashPending) {
                // the listener fires inside the edit; open once the edit is done
                slashPending = true;
                CN.callSerially(this::openSlashMenu);
            }
        }
    }

    /// True when the caret's paragraph is exactly `/` with the caret after it.
    boolean slashTyped() {
        TextPosition c = view.getCaret();
        if (c == null || view.getSelection() != null || c.offset != 1) {
            return false;
        }
        Paragraph p = paragraph(c.paragraphId);
        return p != null && "/".equals(p.text.plainText());
    }

    private void openSlashMenu() {
        slashPending = false;
        if (!slashTyped() || view.getComponentForm() == null) {
            return;
        }
        TextPosition c = view.getCaret();
        int[] r = view.getCaretRect();
        // the slash only asked for the menu; it is not text
        view.setCaret(view.getModel().delete(new TextPosition(c.paragraphId, 0), c));
        bar.showMenu(new Rectangle(r[0], r[1], Math.max(1, r[2]), r[3]), "Insert");
    }

    private Paragraph paragraph(String id) {
        for (int i = 0; i < view.getModel().size(); i++) {
            if (view.getModel().getBlock(i) instanceof Paragraph) {
                Paragraph p = (Paragraph) view.getModel().getBlock(i);
                if (p.id.equals(id)) {
                    return p;
                }
            }
        }
        return null;
    }

    /// Shows the floating bar over the selection, or takes it away when nothing is selected.
    void place() {
        Form f = view.getComponentForm();
        TextPosition[] sel = view.getSelection();
        // a selected object is formatted from the inspector: the text bar belongs to text only
        boolean show = f != null && sel != null && !sel[0].equals(sel[1]) && floating.getComponentCount() > 0
                && view.getSelectedObjects().isEmpty();
        if (!show) {
            if (card.getParent() != null) {
                Container p = card.getParent();
                card.remove();
                p.repaint();
            }
            return;
        }
        // a mouse has its shortcuts and its context menu; a finger gets the clipboard here
        boolean touch = !view.isDragEdits() && clipboard.getComponentCount() > 0;
        if (touch != (clipboard.getParent() != null)) {
            if (touch) {
                card.addComponent(0, clipboard);
            } else {
                clipboard.remove();
            }
        }
        // a document that cannot be changed is copied from, never cut from or pasted into
        for (int i = 0; i < clipboard.getComponentCount(); i++) {
            Component c = clipboard.getComponentAt(i);
            boolean changes = "selection:edit.cut".equals(c.getName()) || "selection:edit.paste".equals(c.getName());
            c.setHidden(changes && !view.isEditable());
        }
        if (layer == null || layer.getComponentForm() != f) { //NOPMD CompareObjectsWithEquals - the same form, not an equal one
            layer = f.getLayeredPane(DocQuickBars.class, true);
            layer.setLayout(new LayeredLayout());
        }
        if (card.getParent() != layer) { //NOPMD CompareObjectsWithEquals - the same container
            if (card.getParent() != null) {
                card.remove();
            }
            layer.add(card);
        }
        int[] r = selectionExtent(sel);
        int w = card.getPreferredW();
        int h = card.getPreferredH();
        int gap = CN.convertToPixels(1.5f);
        // under a finger the selection's handles stand above its start and below its end, and
        // a card laid against the line covered the one a person reaches for
        int clear = touch ? gap + CN.convertToPixels(2.5f) : gap;
        int x = r[0] - layer.getAbsoluteX() - w / 2;
        // above the selection's first line; laid against the caret's, which ends a selection
        // made downward, it covered the selected lines above that one
        int y = r[1] - layer.getAbsoluteY() - h - clear;
        if (y < view.getAbsoluteY() - layer.getAbsoluteY()) {
            // no room above it: under its last line
            y = r[2] - layer.getAbsoluteY() + clear;
        }
        // a layer made for this bar is laid out only after it: its width is the form's until then,
        // and clamping to its 0 put the first bar shown at the left edge, far from the selection
        int room = layer.getWidth() > 0 ? layer.getWidth() : f.getWidth();
        x = Math.max(gap, Math.min(x, room - w - gap));
        LayeredLayout ll = (LayeredLayout) layer.getLayout();
        ll.setInsets(card, y + "px auto auto " + x + "px");
        layer.revalidate();
    }

    // the selection's centre, its top and its bottom on the screen, as {x, top, bottom}. The
    // view gives the caret's rectangle only, which is one of the two ends; the other is found
    // from the layout, relative to the caret on the same page. An end on another page leaves
    // the caret's line to stand for it.
    private int[] selectionExtent(TextPosition[] sel) {
        int[] caret = view.getCaretRect();
        int[] out = {caret[0], caret[1], caret[1] + caret[3]};
        TextPosition at = view.getCaret();
        com.codename1.wordprocessing.DocumentLayout layout = view.getLayout();
        float[] c = at == null || layout == null ? null : layout.caretRect(at);
        if (c == null) {
            return out;
        }
        float scale = view.getScale();
        int left = caret[0];
        int right = caret[0];
        for (TextPosition end : sel) {
            float[] e = layout.caretRect(end);
            if (e == null || (int) e[0] != (int) c[0]) {
                continue;
            }
            int ex = caret[0] + Math.round((e[1] - c[1]) * scale);
            int ey = caret[1] + Math.round((e[2] - c[2]) * scale);
            out[1] = Math.min(out[1], ey);
            out[2] = Math.max(out[2], ey + Math.max(1, Math.round(e[3] * scale)));
            left = Math.min(left, ex);
            right = Math.max(right, ex);
        }
        // over the selected words when they are on one line; over the caret when they run on
        boolean oneLine = out[2] - out[1] <= caret[3] * 3 / 2;
        out[0] = oneLine ? (left + right) / 2 : caret[0];
        return out;
    }
}
