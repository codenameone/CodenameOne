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
package com.codenameone.office.commands;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;

/// A menu that floats over the form without dimming it: under what opened it (above when
/// there is no room below), scrolling when long, gone on a press outside it or on Escape.
/// A modal dialog tinted the whole page and picked its own side, which for a menu opened
/// from the caret was beside the text, the height of the window.
public final class Popover {
    private static final int ESCAPE = 27;
    // the frame paints the menu's rounded box and the items scroll inside its padding: a
    // scrolling PopupDialog painted its last row over its own bottom edge, into the space
    // its baked-in shadow takes, so the menu's frame draws no shadow
    private final Container frame = new Container(new com.codename1.ui.layouts.BorderLayout(), "PopoverMenu");
    private final Container box = new Container(BoxLayout.y());
    private Form form;
    private Container layer;
    private ActionListener<ActionEvent> outside;
    private ActionListener<ActionEvent> escape;
    // Android's Back closes it, as Escape does: with no back command of its own, Back went to
    // the form under it, and on a form with none the app was sent to the background with the
    // menu still open
    private final com.codename1.ui.Command back = new com.codename1.ui.Command("Close") {
        @Override
        public void actionPerformed(ActionEvent evt) {
            close();
        }
    };
    private com.codename1.ui.Command previousBack;

    /// Creates an empty popover.
    public Popover() {
        box.setScrollableY(true);
        // a bar inside a narrow menu took its width from the labels and cut them off
        box.setScrollVisible(false);
        box.setName("popover");
        frame.add(com.codename1.ui.layouts.BorderLayout.CENTER, box);
    }

    /// The box the items go in.
    ///
    /// #### Returns
    ///
    /// the content
    public Container getContent() {
        return box;
    }

    /// Whether it is on screen.
    ///
    /// #### Returns
    ///
    /// true while shown
    public boolean isShowing() {
        return frame.getParent() != null;
    }

    /// Shows it by a rectangle of the screen.
    ///
    /// #### Parameters
    ///
    /// - `at`: the rectangle, in screen coordinates
    public void show(Rectangle at) {
        form = CN.getCurrentForm();
        if (form == null) {
            return;
        }
        layer = form.getLayeredPane(Popover.class, true);
        if (!(layer.getLayout() instanceof LayeredLayout)) {
            layer.setLayout(new LayeredLayout());
        }
        layer.add(frame);
        if (layer.getWidth() == 0 || layer.getHeight() == 0) {
            // a layer made just now has no size until the form lays it out
            form.revalidate();
        }
        int gap = CN.convertToPixels(1);
        // sideways it stays clear of a notch or a rounded corner: a phone on its side put the
        // menu under the camera, and the inset the form then added cut its longest item
        int left = gap;
        int right = layer.getWidth() - gap;
        Rectangle safe = form.getSafeArea();
        if (safe != null && safe.getWidth() > 0) {
            left = Math.max(left, safe.getX() - layer.getAbsoluteX() + gap);
            right = Math.min(right, safe.getX() + safe.getWidth() - layer.getAbsoluteX() - gap);
        }
        int w = Math.min(frame.getPreferredW(), Math.max(0, right - left));
        int below = layer.getAbsoluteY() + layer.getHeight() - (at.getY() + at.getHeight()) - 2 * gap;
        int above = at.getY() - layer.getAbsoluteY() - 2 * gap;
        // the items' whole height: a scrolling container reports only part of it
        int h = Math.min(box.getPreferredH() + frame.getStyle().getVerticalPadding(),
                layer.getHeight() * 11 / 20);
        int y;
        if (h <= below || below >= above) {
            h = Math.min(h, below);
            y = at.getY() + at.getHeight() + gap - layer.getAbsoluteY();
        } else {
            h = Math.min(h, above);
            y = at.getY() - gap - h - layer.getAbsoluteY();
        }
        int x = Math.max(left, Math.min(at.getX() - layer.getAbsoluteX(), right - w));
        LayeredLayout ll = (LayeredLayout) layer.getLayout();
        ll.setInsets(frame, y + "px auto auto " + x + "px");
        frame.setPreferredW(w);
        frame.setPreferredH(h);
        outside = e -> {
            if (!frame.contains(e.getX(), e.getY())) {
                close();
            }
        };
        form.addPointerPressedListener(outside);
        escape = e -> close();
        form.addKeyListener(ESCAPE, escape);
        if (form.getBackCommand() != back) { //NOPMD CompareObjectsWithEquals - this popover's own command
            previousBack = form.getBackCommand();
            form.setBackCommand(back);
        }
        layer.revalidate();
    }

    /// Shows it under a component.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: what opened it
    public void show(Component anchor) {
        show(new Rectangle(anchor.getAbsoluteX(), anchor.getAbsoluteY(), anchor.getWidth(), anchor.getHeight()));
    }

    /// Takes it away.
    public void close() {
        if (form != null) {
            form.removePointerPressedListener(outside);
            form.removeKeyListener(ESCAPE, escape);
            if (form.getBackCommand() == back) { //NOPMD CompareObjectsWithEquals - only the command this showing set
                form.setBackCommand(previousBack);
            }
            previousBack = null;
        }
        if (frame.getParent() != null) {
            frame.remove();
            layer.repaint();
        }
    }
}
