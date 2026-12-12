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
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.office.model.PartKind;
import java.util.List;

/// Help > Quantum Office Help: a searchable list of task guides in a panel at the side of the
/// window, over the document's edge rather than in place of it, so the steps can be followed
/// while the document stays usable. A guide's "Show me" plays its step of the editor's tour.
public final class HelpViewer {
    /// The name of the panel, for tests and the accessibility tree.
    public static final String NAME = "help.viewer";
    private static final String KEY = "office.helpViewer";

    /// What "Show me" does.
    public interface Host {
        /// Plays a guide's tour step, opening an editor of its kind when needed.
        ///
        /// #### Parameters
        ///
        /// - `guide`: the guide
        void showMe(HelpGuides.Guide guide);
    }

    /// The features "What's New" lists, each with the guide that shows it.
    private static final String[][] WHATS_NEW = {
        {"Every editor has a guided tour: Help > Tour, or the offer on its first open.", "all.search"},
        {"Slides has Format, Animate and Document inspectors at the side of the slide.", "deck.animate"},
        {"Present with a presenter view, your notes and a timer on a second display.", "deck.present"},
        {"Search commands finds and runs any command by name.", "all.search"},
        {"Scripts automate a file, and a macro records your steps.", "all.scripts"},
        {"Co-edit with someone nearby, with no server.", "all.share"},
    };

    private final Form form;
    private final Host host;
    private final PartKind kind;
    private final Container root = new Container(new BorderLayout(), "SidePanel");
    private final Container body = new Container(BoxLayout.y());
    private final TextField search = new TextField("", "Search help", 20, TextField.ANY);
    // Escape: on the desktop the port's back key, so it reaches the form as its back command
    private final com.codename1.ui.Command escape = com.codename1.ui.Command.create("Close", null, e -> close());
    private com.codename1.ui.Command previousBack;
    private Container layer;

    private HelpViewer(Form form, PartKind kind, Host host) {
        this.form = form;
        this.kind = kind;
        this.host = host;
        root.setName(NAME);
        Label title = new Label("Quantum Office Help", "PanelTitle");
        Button close = Shell.tool(FontImage.MATERIAL_CLOSE, "Close help", e -> close());
        close.setName(NAME + ".close");
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, title);
        head.add(BorderLayout.EAST, close);
        search.setName("help.search");
        search.addDataChangedListener((type, index) -> list(search.getText()));
        root.add(BorderLayout.NORTH, BoxLayout.encloseY(head, search));
        body.setScrollableY(true);
        root.add(BorderLayout.CENTER, body);
    }

    /// Opens the help panel on a form with every guide listed, the open editor's first.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    /// - `kind`: the open editor's kind, or null on the file list
    /// - `host`: what "Show me" does
    ///
    /// #### Returns
    ///
    /// the viewer
    public static HelpViewer show(Form form, PartKind kind, Host host) {
        HelpViewer v = open(form, kind, host);
        v.list("");
        return v;
    }

    /// Opens the help panel on the features that are new.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    /// - `kind`: the open editor's kind, or null
    /// - `host`: what "Show me" does
    ///
    /// #### Returns
    ///
    /// the viewer
    public static HelpViewer whatsNew(Form form, PartKind kind, Host host) {
        final HelpViewer v = open(form, kind, host);
        v.body.removeAll();
        v.body.add(new Label("What's New", "MenuHeaderFirst"));
        for (final String[] item : WHATS_NEW) {
            final HelpGuides.Guide g = HelpGuides.get(item[1]);
            Button b = Shell.button(item[0], FontImage.MATERIAL_NEW_RELEASES, "MenuItem", e -> v.guide(g));
            b.setName("help.new:" + item[1]);
            v.body.add(b);
        }
        v.root.revalidate();
        return v;
    }

    /// The help panel open on a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the viewer or null
    public static HelpViewer current(Form form) {
        Object v = form == null ? null : form.getClientProperty(KEY);
        return v instanceof HelpViewer ? (HelpViewer) v : null;
    }

    private static HelpViewer open(Form form, PartKind kind, Host host) {
        HelpViewer old = current(form);
        if (old != null) {
            old.close();
        }
        HelpViewer v = new HelpViewer(form, kind, host);
        form.putClientProperty(KEY, v);
        v.layer = form.getLayeredPane(HelpViewer.class, true);
        if (!(v.layer.getLayout() instanceof LayeredLayout)) {
            v.layer.setLayout(new LayeredLayout());
        }
        v.layer.add(v.root);
        int w = Math.min(CN.convertToPixels(85), CN.getDisplayWidth());
        v.root.setPreferredW(w);
        ((LayeredLayout) v.layer.getLayout()).setInsets(v.root, "0 0 0 auto");
        v.previousBack = form.getBackCommand();
        form.setBackCommand(v.escape);
        form.revalidate();
        return v;
    }

    /// Searches the guides, as typing in the search field does.
    ///
    /// #### Parameters
    ///
    /// - `query`: the words to find
    ///
    /// #### Returns
    ///
    /// the guides listed
    public List<HelpGuides.Guide> find(String query) {
        if (!query.equals(search.getText())) {
            search.setText(query);
        }
        return list(query);
    }

    private List<HelpGuides.Guide> list(String query) {
        body.removeAll();
        List<HelpGuides.Guide> found = HelpGuides.search(query, kind);
        PartKind group = null;
        boolean first = true;
        for (final HelpGuides.Guide g : found) {
            if (first || g.getKind() != group) {
                body.add(new Label(g.getKind() == null ? "Every app" : g.getKind().getAppName(),
                        first ? "MenuHeaderFirst" : "MenuHeader"));
                group = g.getKind();
                first = false;
            }
            Button b = Shell.button(g.getTitle(), FontImage.MATERIAL_HELP_OUTLINE, "MenuItem", e -> guide(g));
            b.setName("help.guide:" + g.getId());
            body.add(b);
        }
        if (found.isEmpty()) {
            body.add(new SpanLabel("No guide matches \"" + query + "\". Search commands (Cmd-/) finds every "
                    + "command by name."));
        }
        root.revalidate();
        return found;
    }

    /// Shows one guide's steps.
    ///
    /// #### Parameters
    ///
    /// - `g`: the guide
    public void guide(final HelpGuides.Guide g) {
        body.removeAll();
        Button back = Shell.button("All guides", FontImage.MATERIAL_ARROW_BACK, "ToolLabel",
                e -> list(search.getText()));
        back.setName("help.back");
        body.add(back);
        body.add(new Label(g.getTitle(), "PanelTitle"));
        int n = 1;
        for (String s : g.getSteps()) {
            SpanLabel step = new SpanLabel(n + ". " + s);
            step.setName("help.step");
            body.add(step);
            n++;
        }
        Button showMe = Shell.button("Show me", FontImage.MATERIAL_PLAY_ARROW, "ShareButton", e -> {
            close();
            host.showMe(g);
        });
        showMe.setName("help.showMe");
        body.add(showMe);
        root.revalidate();
    }

    /// Closes the panel.
    public void close() {
        if (form.getBackCommand() == escape) { //NOPMD CompareObjectsWithEquals - only the command this set
            form.setBackCommand(previousBack);
        }
        if (root.getParent() != null) {
            root.remove();
        }
        if (form.getClientProperty(KEY) == this) { //NOPMD CompareObjectsWithEquals - this viewer's own entry
            form.putClientProperty(KEY, null);
        }
        form.repaint();
    }
}
