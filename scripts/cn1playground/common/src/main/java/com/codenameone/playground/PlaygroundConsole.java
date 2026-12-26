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
package com.codenameone.playground;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.ArrayList;
import java.util.List;

/// What a run had to say, under the editor: errors with their line, and what the program
/// printed. Takes no room at all when there is nothing to say, and never more than a
/// strip of the editor; past that it scrolls.
final class PlaygroundConsole extends Container {
    private static final float MAX_HEIGHT_MM = 26f;
    /// Printing in a timer must not grow the panel without bound.
    private static final int MAX_ROWS = 200;

    private final Container rows;
    private List<PlaygroundRunner.InlineMessage> messages = new ArrayList<PlaygroundRunner.InlineMessage>();
    private boolean dark;

    PlaygroundConsole(boolean dark) {
        super(new BorderLayout());
        this.dark = dark;
        rows = new Container(BoxLayout.y());
        rows.setScrollableY(true);
        rows.getAllStyles().setBgTransparency(0);
        add(BorderLayout.CENTER, rows);
        applyTheme(dark);
        setHidden(true);
    }

    void setMessages(List<PlaygroundRunner.InlineMessage> next) {
        List<PlaygroundRunner.InlineMessage> shown = messages;
        messages = new ArrayList<PlaygroundRunner.InlineMessage>();
        if (next != null) {
            for (PlaygroundRunner.InlineMessage m : next) {
                // The status pill already says a run worked.
                if (m.text != null && !"success".equals(m.kind)) {
                    messages.add(m);
                }
            }
        }
        int kept = kept(shown);
        if (kept > 0) {
            addRows(kept);
        } else {
            rebuild();
        }
    }

    /// How many of the messages are on show already, from the first: while a program keeps
    /// printing the list grows at its end, and loses its oldest once it is long.
    private int kept(List<PlaygroundRunner.InlineMessage> shown) {
        int dropped = 0;
        while (dropped < shown.size() && (messages.isEmpty() || shown.get(dropped) != messages.get(0))) {
            dropped++;
        }
        int kept = shown.size() - dropped;
        if (kept > messages.size()) {
            return 0;
        }
        for (int i = 0; i < kept; i++) {
            if (shown.get(dropped + i) != messages.get(i)) {
                return 0;
            }
        }
        return kept;
    }

    /// Follows the output only for a reader who is at its end, or for an error.
    private void addRows(int from) {
        boolean follow = rows.getScrollY() + rows.getHeight() >= rows.getScrollDimension().getHeight();
        for (int i = Math.max(from, messages.size() - MAX_ROWS); i < messages.size(); i++) {
            rows.add(row(messages.get(i)));
            follow |= "error".equals(messages.get(i).kind);
        }
        while (rows.getComponentCount() > Math.min(MAX_ROWS, messages.size())) {
            rows.removeComponent(rows.getComponentAt(0));
        }
        if (follow) {
            Display.getInstance().callSerially(() -> {
                if (rows.getComponentCount() > 0) {
                    rows.scrollComponentToVisible(rows.getComponentAt(rows.getComponentCount() - 1));
                }
            });
        }
    }

    void applyTheme(boolean dark) {
        this.dark = dark;
        setUIID(dark ? "PlaygroundConsoleDark" : "PlaygroundConsole");
        rebuild();
    }

    private void rebuild() {
        rows.removeAll();
        for (int i = Math.max(0, messages.size() - MAX_ROWS); i < messages.size(); i++) {
            rows.add(row(messages.get(i)));
        }
        setHidden(messages.isEmpty());
        // The panel shows a few rows: the first error, else the latest output.
        Display.getInstance().callSerially(this::showLatest);
    }

    private void showLatest() {
        int count = rows.getComponentCount();
        int from = messages.size() - count;
        for (int i = 0; i < count; i++) {
            if (i == count - 1 || "error".equals(messages.get(from + i).kind)) {
                rows.scrollComponentToVisible(rows.getComponentAt(i));
                return;
            }
        }
    }

    private Container row(PlaygroundRunner.InlineMessage message) {
        boolean error = "error".equals(message.kind);
        String suffix = dark ? "Dark" : "";
        Label icon = new Label();
        icon.setUIID((error ? "PlaygroundConsoleIconError" : "PlaygroundConsoleIcon") + suffix);
        FontImage.setMaterialIcon(icon, error ? FontImage.MATERIAL_ERROR_OUTLINE : FontImage.MATERIAL_CHEVRON_RIGHT, 3f);
        SpanLabel text = new SpanLabel(message.line > 0 ? "Line " + message.line + ": " + message.text : message.text);
        text.setUIID("Container");
        text.setTextUIID((error ? "PlaygroundConsoleTextError" : "PlaygroundConsoleText") + suffix);
        Container row = new Container(new BorderLayout());
        row.add(BorderLayout.WEST, icon);
        row.add(BorderLayout.CENTER, text);
        return row;
    }

    @Override
    protected Dimension calcPreferredSize() {
        Dimension d = super.calcPreferredSize();
        int max = Display.getInstance().convertToPixels(MAX_HEIGHT_MM);
        return d.getHeight() > max ? new Dimension(d.getWidth(), max) : d;
    }
}
