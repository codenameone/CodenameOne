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
package com.codenameone.office.ui;

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.model.PartKind;
import java.util.List;

/// The Get Info window, drawn as the Finder's: the file's icon and name over its kind and
/// size, then quiet label and value rows. Every value can be taken away -- drag over the
/// text to select it, click a row and press Command-C (Control-C elsewhere), or right-click
/// a row for Copy -- and Copy Path is a small action at the bottom, not the only way.
public final class InfoPanel {
    private InfoPanel() {
    }

    /// One row of the panel: focusable, so a click selects it and the copy shortcut takes
    /// its value.
    static final class Row extends Container {
        final String value;
        final Label label;

        Row(String label, String value) {
            super(new BorderLayout(), "InfoRow");
            this.value = value;
            setFocusable(true);
            setName("info:" + label);
            Label l = new Label(label, HomeScreen.isNarrow() ? "InfoLabelStacked" : "InfoLabel");
            this.label = l;
            // a long value (the folder path) wraps instead of being cut off at the edge
            com.codename1.components.SpanLabel v = new com.codename1.components.SpanLabel(value, "InfoValue");
            v.setTextSelectionEnabled(true);
            // on a phone the label column took half the dialog and a path wrapped a few
            // letters a line: there the label sits above its value, which gets the width
            add(HomeScreen.isNarrow() ? BorderLayout.NORTH : BorderLayout.WEST, l);
            add(BorderLayout.CENTER, v);
        }

        @Override
        public void pointerReleased(int x, int y) {
            super.pointerReleased(x, y);
            requestFocus();
        }

        @Override
        public void longPointerPress(int x, int y) {
            requestFocus();
            copyMenu(this);
        }
    }

    /// Shows the panel.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the file's kind, for its icon
    /// - `name`: its name
    /// - `rows`: label and value pairs, the name's own row included or not
    /// - `path`: its path on the device, or null
    public static void show(PartKind kind, String name, List<String[]> rows, final String path) {
        final Dialog d = new Dialog(new BorderLayout());
        d.setDialogUIID("InfoDialog");
        d.getContentPane().setUIID("InfoBody");
        d.getTitleComponent().setVisible(false);
        d.getTitleArea().setUIID("Container");

        Label icon = new Label("", tile(kind));
        icon.setMaterialIcon(kind.getIcon(), 6f);
        Label title = new Label(name, "InfoName");
        title.setTextSelectionEnabled(true);
        title.setName("info:title");
        String kindText = value(rows, "Kind");
        String size = value(rows, "Size");
        Label sub = new Label((kindText == null ? "" : kindText) + (size == null ? "" : " \u2014 " + size),
                "InfoSubtitle");
        String modified = value(rows, "Modified");
        Container names = BoxLayout.encloseY(title, sub);
        if (modified != null) {
            names.add(new Label("Modified " + modified, "InfoSubtitle"));
        }
        Container header = new Container(new BorderLayout(), "InfoHeader");
        header.add(BorderLayout.WEST, icon);
        header.add(BorderLayout.CENTER, names);

        Container list = new Container(BoxLayout.y(), "InfoSection");
        list.add(new Label("General", "InfoSectionTitle"));
        for (String[] r : rows) {
            if ("Name".equals(r[0])) {
                continue;
            }
            list.add(new Row(r[0], r[1]));
        }
        // the labels share one column, right aligned against the values, as the Finder sets them
        int w = 0;
        for (Component c : list) {
            if (c instanceof Row) {
                w = Math.max(w, ((Row) c).label.getPreferredW());
            }
        }
        for (Component c : list) {
            if (c instanceof Row) {
                ((Row) c).label.setPreferredW(w);
            }
        }
        list.setScrollableY(true);
        list.setScrollVisible(false);
        // wide enough for a full path on one line, as the Finder's window is
        // and for the header's own lines: "Modified" with a full date is the widest thing in a
        // phone's panel, and sized by the rows alone it lost its last letters
        int width = Math.min(Display.getInstance().getDisplayWidth() * 94 / 100,
                Math.max(Display.getInstance().convertToPixels(110),
                        Math.max(list.getPreferredW(), header.getPreferredW())));
        list.setPreferredW(width);

        Container south = new Container(new BorderLayout(), "InfoFooter");
        if (path != null) {
            Button copy = new Button("Copy Path", "InfoAction");
            copy.setMaterialIcon(com.codename1.ui.FontImage.MATERIAL_CONTENT_COPY, 3f);
            copy.setName("info:copyPath");
            copy.addActionListener(e -> copy(path));
            south.add(BorderLayout.WEST, copy);
        }
        Button done = new Button("Done", "InfoDone");
        done.addActionListener(e -> d.dispose());
        south.add(BorderLayout.EAST, done);

        d.add(BorderLayout.NORTH, header);
        d.add(BorderLayout.CENTER, list);
        d.add(BorderLayout.SOUTH, south);
        // Command-C copies the selected row; a drag over the text selects and copies it as text
        d.addKeyListener('c', e -> {
            if (Display.getInstance().isMetaKeyDown() || Display.getInstance().isControlKeyDown()) {
                if (copyFocused()) {
                    e.consume();
                }
            }
        });
        d.addKeyListener(27, e -> d.dispose());
        d.getTextSelection().setEnabled(true);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setTransitionInAnimator(CommonTransitions.createEmpty());
        d.setTransitionOutAnimator(CommonTransitions.createEmpty());
        // nothing is selected until a row is clicked, as in the Finder
        d.setFocused(null);
        d.show();
    }

    /// Copies the value of the selected row, as Command-C does.
    ///
    /// #### Returns
    ///
    /// true when a row was selected and copied
    public static boolean copyFocused() {
        Form f = Display.getInstance().getCurrent();
        Component c = f == null ? null : f.getFocused();
        if (c instanceof Row) {
            copy(((Row) c).value);
            return true;
        }
        return false;
    }

    private static void copy(String text) {
        Display.getInstance().copyToClipboard(text);
        com.codename1.components.ToastBar.showInfoMessage("Copied");
    }

    private static void copyMenu(final Row row) {
        final Dialog menu = new Dialog(BoxLayout.y());
        menu.setDialogUIID("PopupDialog");
        menu.getTitleComponent().setVisible(false);
        Button copy = new Button("Copy", "MenuItem");
        copy.setName("info:menuCopy");
        copy.addActionListener(e -> {
            menu.dispose();
            copy(row.value);
        });
        menu.add(copy);
        // every row as "Label: value" lines, for pasting the whole sheet into a message
        Button all = new Button("Copy All", "MenuItem");
        all.setName("info:menuCopyAll");
        all.addActionListener(e -> {
            menu.dispose();
            StringBuilder sb = new StringBuilder();
            Container list = row.getParent();
            for (Component c : list) {
                if (c instanceof Row) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(((Row) c).label.getText()).append(": ").append(((Row) c).value);
                }
            }
            copy(sb.toString());
        });
        menu.add(all);
        menu.setDisposeWhenPointerOutOfBounds(true);
        menu.setTransitionInAnimator(CommonTransitions.createEmpty());
        menu.setTransitionOutAnimator(CommonTransitions.createEmpty());
        menu.showPopupDialog(row);
    }

    private static String value(List<String[]> rows, String label) {
        for (String[] r : rows) {
            if (r[0].equals(label)) {
                return r[1];
            }
        }
        return null;
    }

    private static String tile(PartKind kind) {
        switch (kind) {
            case SHEET:
                return "KindTileSheet";
            case DECK:
                return "KindTileDeck";
            case DRAWING:
                return "KindTileDrawing";
            default:
                return "KindTile";
        }
    }
}
