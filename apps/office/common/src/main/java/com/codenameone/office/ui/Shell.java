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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// Building blocks the shell's screens share: sizes, icon buttons, rows.
public final class Shell {
    private Shell() {
    }

    /// Millimetres to pixels on this display.
    ///
    /// #### Parameters
    ///
    /// - `mm`: the length
    ///
    /// #### Returns
    ///
    /// pixels, at least one
    public static int mm(float mm) {
        return Math.max(1, CN.convertToPixels(mm));
    }

    /// A button with an icon and a text, in a theme style.
    ///
    /// #### Parameters
    ///
    /// - `text`: the label, or null for an icon alone
    ///
    /// - `icon`: a material icon
    ///
    /// - `uiid`: the style
    ///
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// the button
    public static Button button(String text, char icon, String uiid, ActionListener action) {
        Button b = new Button(text == null ? "" : text, uiid);
        if (text != null && text.length() > 0) {
            // read aloud by its label; an icon-only button must be given one by its caller
            b.setAccessibilityText(text);
        }
        if (icon != 0) {
            b.setMaterialIcon(icon, 3.6f);
            b.setGap(mm(2));
        }
        if (action != null) {
            b.addActionListener(action);
        }
        return b;
    }

    /// A label in a theme style.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `uiid`: the style
    ///
    /// #### Returns
    ///
    /// the label
    public static Label label(String text, String uiid) {
        return new Label(text, uiid);
    }

    /// A horizontal row with `west` at the start and `east` at the end.
    ///
    /// #### Parameters
    ///
    /// - `west`: the start, or null
    ///
    /// - `center`: what fills the middle, or null
    ///
    /// - `east`: the end, or null
    ///
    /// #### Returns
    ///
    /// the row
    public static Container row(Component west, Component center, Component east) {
        Container c = new Container(new BorderLayout());
        ((BorderLayout) c.getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE);
        if (west != null) {
            c.add(BorderLayout.WEST, west);
        }
        if (center != null) {
            c.add(BorderLayout.CENTER, center);
        }
        if (east != null) {
            c.add(BorderLayout.EAST, east);
        }
        return c;
    }

    /// Components side by side, centred on one line.
    ///
    /// #### Parameters
    ///
    /// - `items`: the components
    ///
    /// #### Returns
    ///
    /// the strip
    public static Container line(Component... items) {
        Container c = new Container(BoxLayout.xCenter());
        for (Component i : items) {
            c.add(i);
        }
        return c;
    }

    /// When a file was last changed, the way a person says it.
    ///
    /// #### Parameters
    ///
    /// - `time`: milliseconds since the epoch
    ///
    /// - `now`: the present, in the same unit
    ///
    /// #### Returns
    ///
    /// a short phrase
    /// Shows a menu of choices under a component.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: what the menu opens from
    /// - `labels`: the choices
    /// - `checked`: the index of the current choice, -1 for none
    /// - `actions`: what each choice does
    public static void popup(Component anchor, String[] labels, int checked, final Runnable[] actions) {
        final com.codename1.ui.Dialog d = new com.codename1.ui.Dialog();
        d.setDialogUIID("PopupDialog");
        d.getContentPane().setUIID("Container");
        d.setLayout(BoxLayout.y());
        d.setDisposeWhenPointerOutOfBounds(true);
        Button current = null;
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            Button b = button(labels[i], i == checked ? FontImage.MATERIAL_CHECK : 0, i == checked
                    ? "MenuItemSelected" : "MenuItem", e -> {
                        d.dispose();
                        actions[n].run();
                    });
            d.add(b);
            if (i == checked) {
                current = b;
            }
        }
        if (current != null && CN.isDesktop()) {
            // a choice with a current value opens as a desktop popup button's menu does:
            // over the button, the current item on the button's value
            d.showPopupMenu(anchor, current);
        } else {
            d.showPopupDialog(anchor);
        }
    }

    /// A toolbar button that leaves the keyboard focus where it is, so the caret stays in
    /// the text it formats.
    ///
    /// #### Parameters
    ///
    /// - `icon`: its icon
    /// - `tip`: what it does, for a tooltip and a screen reader
    /// - `action`: what it does
    ///
    /// #### Returns
    ///
    /// the button
    public static Button tool(char icon, String tip, ActionListener action) {
        // reached by Tab, never focused by a click: the caret stays in the text it formats
        Button b = new KeyButton("", "Tool");
        b.setMaterialIcon(icon, 3.4f);
        b.setAccessibilityText(tip);
        b.setTooltip(tip);
        if (action != null) {
            b.addActionListener(action);
        }
        return b;
    }

    /// Shows a tool as on or off.
    ///
    /// #### Parameters
    ///
    /// - `tool`: the tool
    /// - `on`: whether it is on
    public static void setOn(Component tool, boolean on) {
        String want = on ? "ToolOn" : "Tool";
        if (!want.equals(tool.getUIID())) {
            tool.setUIID(want);
            tool.repaint();
        }
    }

    /// The thin line between groups of tools.
    ///
    /// #### Returns
    ///
    /// the divider
    public static Component divider() {
        Container l = new Container();
        l.setUIID("ToolDivider");
        l.setPreferredSize(new com.codename1.ui.geom.Dimension(Math.max(1, CN.convertToPixels(0.25f)), mm(4.5f)));
        return l;
    }

    public static String ago(long time, long now) {
        return ago("Edited", time, now);
    }

    /// How long ago something happened, as a file card says it.
    ///
    /// #### Parameters
    ///
    /// - `verb`: what happened, `"Edited"` or `"Opened"`
    ///
    /// - `time`: when, milliseconds since the epoch
    ///
    /// - `now`: the current time
    ///
    /// #### Returns
    ///
    /// the phrase, or an empty string for an unknown time (0)
    public static String ago(String verb, long time, long now) {
        if (time <= 0) {
            // a time nobody knows is no date: 0 read as "Jan 1, 1970"
            return "";
        }
        return verb + agoPhrase(time, now).substring("Edited".length());
    }

    private static String agoPhrase(long time, long now) {
        long s = Math.max(0, (now - time) / 1000);
        if (s < 60) {
            return "Edited just now";
        }
        if (s < 3600) {
            return "Edited " + s / 60 + " min ago";
        }
        if (s < 86400) {
            long h = s / 3600;
            return "Edited " + h + (h == 1 ? " hour ago" : " hours ago");
        }
        long d = s / 86400;
        if (d == 1) {
            return "Edited yesterday";
        }
        if (d < 30) {
            return "Edited " + d + " days ago";
        }
        return "Edited " + new com.codename1.l10n.SimpleDateFormat("MMM d, yyyy").format(new java.util.Date(time));
    }
}
