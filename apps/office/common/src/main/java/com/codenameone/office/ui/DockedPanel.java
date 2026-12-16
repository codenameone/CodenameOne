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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// A workspace docked beside the open document, the way Keynote and Pages dock a sidebar:
/// a titled panel at the window's trailing edge, with a sentence saying what it is for,
/// a Close button and Escape to close. The document stays in place and keeps working, so
/// what a tool does to it shows as it happens. Tools open here rather than replacing the
/// window with a form of their own, which left only a small back arrow to get home by.
public final class DockedPanel {
    /// The name the panel's container carries, for tests and the accessibility tree.
    public static final String NAME = "office.dockedPanel";
    private static final String KEY = "office.dockedPanel";

    private final Form form;
    private final Container root = new Container(new BorderLayout(), "SidePanel");
    private final Container body = new Container(new BorderLayout());
    private final Label title;
    private Runnable onClose;
    // the component the form had at its trailing edge before the panel took it
    private Component displaced;
    // the form's back command while the panel is docked: on the desktop Escape IS the back
    // key (Form.escapePressed runs the back command), so the panel takes it and closing
    // gives the form its own back again
    private Command formBack;
    private final Command escape = new Command("Close") {
        @Override
        public void actionPerformed(ActionEvent evt) {
            evt.consume();
            close();
        }
    };

    private DockedPanel(Form form, String titleText, String explanation) {
        this.form = form;
        root.setName(NAME);
        title = new Label(titleText, "PanelTitle");
        Button close = Shell.tool(FontImage.MATERIAL_CLOSE, "Close " + titleText, e -> close());
        close.setName(NAME + ".close");
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, title);
        head.add(BorderLayout.EAST, close);
        Container north = new Container(BoxLayout.y());
        north.add(head);
        if (explanation != null && explanation.length() > 0) {
            SpanLabel about = new SpanLabel(explanation);
            about.setTextUIID("SecondaryLabel");
            about.setName(NAME + ".about");
            north.add(about);
        }
        root.add(BorderLayout.NORTH, north);
        root.add(BorderLayout.CENTER, body);
    }

    /// Docks a panel beside the document in a form, replacing any panel docked there before.
    ///
    /// #### Parameters
    ///
    /// - `form`: the document's form
    /// - `title`: the panel's title
    /// - `explanation`: one paragraph on what the panel does, or null
    ///
    /// #### Returns
    ///
    /// the panel, empty; fill it with `setContent` and it shows at once
    public static DockedPanel open(Form form, String title, String explanation) {
        DockedPanel old = current(form);
        if (old != null) {
            old.close();
        }
        DockedPanel p = new DockedPanel(form, title, explanation);
        p.attach();
        return p;
    }

    /// The panel docked in a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the panel or null
    public static DockedPanel current(Form form) {
        if (form == null) {
            return null;
        }
        Object p = form.getClientProperty(KEY);
        return p instanceof DockedPanel ? (DockedPanel) p : null;
    }

    private void attach() {
        Container cp = form.getContentPane();
        if (cp.getLayout() instanceof BorderLayout) {
            BorderLayout l = (BorderLayout) cp.getLayout();
            displaced = l.getEast();
            if (displaced != null) {
                cp.removeComponent(displaced);
            }
        }
        root.setPreferredW(width());
        cp.add(BorderLayout.EAST, root);
        form.putClientProperty(KEY, this);
        formBack = form.getBackCommand();
        form.setBackCommand(escape);
        form.revalidate();
    }

    // a third of the window, never so narrow that code does not fit nor so wide that the
    // document is lost; on a phone the whole width, as a sheet over the document -- a
    // half-width column left both the panel and the page a few words wide
    private int width() {
        int w = form.getWidth() > 0 ? form.getWidth() : Display.getInstance().getDisplayWidth();
        if (HomeScreen.isNarrow()) {
            return w;
        }
        int lo = Shell.mm(80);
        int hi = Shell.mm(120);
        return Math.max(Math.min(lo, w / 2), Math.min(hi, w * 2 / 5));
    }

    /// Replaces what the panel shows under its title.
    ///
    /// #### Parameters
    ///
    /// - `c`: the content
    public void setContent(Component c) {
        body.removeAll();
        body.add(BorderLayout.CENTER, c);
        form.revalidate();
    }

    /// Changes the title.
    ///
    /// #### Parameters
    ///
    /// - `text`: the new title
    public void setTitle(String text) {
        title.setText(text);
    }

    /// The title shown.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title.getText();
    }

    /// Runs when the panel closes, by its button, Escape or another panel taking its place.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run, or null
    public void setOnClose(Runnable r) {
        onClose = r;
    }

    /// Whether the panel is still docked.
    ///
    /// #### Returns
    ///
    /// true while shown
    public boolean isOpen() {
        return root.getParent() != null;
    }

    /// The panel's own container.
    ///
    /// #### Returns
    ///
    /// the panel's component
    public Component getComponent() {
        return root;
    }

    /// Closes the panel and gives the document its room back.
    public void close() {
        if (!isOpen()) {
            return;
        }
        Container cp = root.getParent();
        cp.removeComponent(root);
        if (displaced != null) {
            cp.add(BorderLayout.EAST, displaced);
            displaced = null;
        }
        if (form.getBackCommand() == escape) { //NOPMD CompareObjectsWithEquals
            form.setBackCommand(formBack);
        }
        formBack = null;
        if (form.getClientProperty(KEY) == this) { //NOPMD CompareObjectsWithEquals - this very panel, not an equal one
            form.putClientProperty(KEY, null);
        }
        form.revalidate();
        Runnable r = onClose;
        onClose = null;
        if (r != null) {
            r.run();
        }
    }
}
