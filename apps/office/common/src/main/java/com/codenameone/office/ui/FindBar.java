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
import com.codename1.ui.CheckBox;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.ArrayList;
import java.util.List;

/// The one find and replace bar of every editor: a find field, a replace field, match case,
/// whole words and wildcards, the editor's own option, previous and next, Replace and Replace
/// All, and "3 of 12". It floats over the top right of the window in the same place and with
/// the same look in a document, a sheet, a deck and a drawing; the editor supplies only a
/// [FindTarget].
public final class FindBar extends Container {
    private static FindBar showing;
    private final FindTarget target;
    private final TextField find = new TextField("", "Find", 14, TextField.ANY);
    private final TextField replace = new TextField("", "Replace with", 14, TextField.ANY);
    private final CheckBox matchCase = new CheckBox("Match case");
    private final CheckBox wholeWords = new CheckBox("Whole words");
    private final CheckBox wildcards = new CheckBox("Wildcards");
    private final CheckBox option = new CheckBox("");
    private final Label count = new Label("", "FindBarCount");
    private final Container replaceRow = new Container(new BorderLayout());
    private List<Object> matches = new ArrayList<Object>();
    private int index = -1;

    /// A bar over an editor.
    ///
    /// #### Parameters
    ///
    /// - `target`: the editor's side of find
    public FindBar(FindTarget target) {
        super(BoxLayout.y(), "FindBar");
        this.target = target;
        setName("find.bar");
        find.setName("find.text");
        replace.setName("find.replace");
        matchCase.setName("find.matchCase");
        wholeWords.setName("find.wholeWords");
        wildcards.setName("find.wildcards");
        option.setName("find.option");
        count.setName("find.count");
        find.addDataChangedListener((t, i) -> search());
        find.setDoneListener(e -> next(true));
        Container top = new Container(new BorderLayout());
        top.add(BorderLayout.CENTER, find);
        Container nav = new Container(BoxLayout.x());
        nav.add(count);
        nav.add(icon("find.previous", "Previous match", FontImage.MATERIAL_EXPAND_LESS, () -> next(false)));
        nav.add(icon("find.next", "Next match", FontImage.MATERIAL_EXPAND_MORE, () -> next(true)));
        nav.add(icon("find.close", "Close find", FontImage.MATERIAL_CLOSE, this::close));
        top.add(BorderLayout.EAST, nav);
        add(top);
        // On a phone the options are one row that scrolls sideways: wrapped to a second row
        // the bar grew past the editor's own title and tool bars it floats over and hid the
        // top of the document (the formula bar, the slide strip's first thumbnail).
        boolean narrow = HomeScreen.isNarrow();
        Container opts = new Container(narrow ? BoxLayout.x() : new FlowLayout());
        if (narrow) {
            opts.setScrollableX(true);
            opts.setScrollVisible(false);
        }
        opts.add(matchCase).add(wholeWords).add(wildcards);
        String label = target.optionLabel();
        if (label != null) {
            option.setText(label);
            opts.add(option);
        }
        CheckBox[] boxes = {matchCase, wholeWords, wildcards, option};
        for (CheckBox b : boxes) {
            b.setUIID("FindBarOption");
            b.addActionListener(e -> search());
        }
        add(opts);
        replaceRow.add(BorderLayout.CENTER, replace);
        Container acts = new Container(BoxLayout.x());
        Button one = new Button("Replace", "FindBarButton");
        one.setName("find.replaceOne");
        one.addActionListener(e -> replaceOne());
        Button all = new Button("All", "FindBarButton");
        all.setName("find.replaceAll");
        all.addActionListener(e -> replaceAll());
        acts.add(one).add(all);
        replaceRow.add(BorderLayout.EAST, acts);
        add(replaceRow);
    }

    private Button icon(String name, String label, char icon, final Runnable r) {
        Button b = new Button("", "FindBarButton");
        b.setName(name);
        b.setMaterialIcon(icon);
        b.setAccessibilityText(label);
        b.addActionListener(e -> r.run());
        return b;
    }

    /// Opens the bar for an editor over the current form, or brings the open one back to it.
    ///
    /// #### Parameters
    ///
    /// - `target`: the editor's side of find
    /// - `withReplace`: whether the replace row shows
    ///
    /// #### Returns
    ///
    /// the bar
    public static FindBar open(FindTarget target, boolean withReplace) {
        FindBar b = showing;
        if (b == null || b.target != target) { // NOPMD CompareObjectsWithEquals - the same editor
            if (b != null) {
                b.close();
            }
            b = new FindBar(target);
            showing = b;
            Form f = Display.getInstance().getCurrent();
            if (f != null) {
                Container layer = f.getFormLayeredPane(FindBar.class, true);
                if (!(layer.getLayout() instanceof BorderLayout)) {
                    layer.setLayout(new BorderLayout());
                }
                Container corner = new Container(new BorderLayout());
                corner.add(BorderLayout.EAST, b);
                layer.add(BorderLayout.NORTH, corner);
                layer.revalidate();
            }
        }
        b.replaceRow.setHidden(!withReplace);
        b.replaceRow.setVisible(withReplace);
        b.find.startEditingAsync();
        b.search();
        return b;
    }

    /// The bar showing, or null.
    ///
    /// #### Returns
    ///
    /// the bar
    public static FindBar current() {
        return showing;
    }

    /// Sets what to find and its options, as a command line or a test does, and searches.
    ///
    /// #### Parameters
    ///
    /// - `text`: what to find
    /// - `mc`: match case
    /// - `ww`: whole words
    /// - `wc`: wildcards
    /// - `opt`: the editor's own option
    public void setQuery(String text, boolean mc, boolean ww, boolean wc, boolean opt) {
        find.setText(text);
        matchCase.setSelected(mc);
        wholeWords.setSelected(ww);
        wildcards.setSelected(wc);
        option.setSelected(opt);
        search();
    }

    /// Sets the replacement text.
    ///
    /// #### Parameters
    ///
    /// - `with`: the replacement
    public void setReplacement(String with) {
        replace.setText(with);
    }

    private FindQuery query() {
        return new FindQuery(find.getText(), matchCase.isSelected(), wholeWords.isSelected(), wildcards.isSelected());
    }

    /// Finds every match again and highlights them all.
    public void search() {
        FindQuery q = query();
        matches = q.isEmpty() ? new ArrayList<Object>() : target.matches(q, option.isSelected());
        target.highlight(matches);
        index = matches.isEmpty() ? -1 : target.start(matches) - 1;
        label();
    }

    /// Selects the next or previous match, wrapping around.
    ///
    /// #### Parameters
    ///
    /// - `forward`: true for the next one
    ///
    /// #### Returns
    ///
    /// false when nothing matches
    public boolean next(boolean forward) {
        if (matches.isEmpty()) {
            return false;
        }
        int n = matches.size();
        index = forward ? (index + 1) % n : (index - 1 + n) % n;
        target.select(matches.get(index));
        label();
        return true;
    }

    /// Replaces the selected match, or selects the first when none is, then moves on.
    public void replaceOne() {
        if (matches.isEmpty()) {
            return;
        }
        if (index < 0) {
            next(true);
            return;
        }
        int at = index;
        target.replace(matches.get(index), query(), replace.getText(), option.isSelected());
        search();
        if (!matches.isEmpty()) {
            index = (at - 1 + matches.size()) % matches.size();
            next(true);
        }
    }

    /// Replaces every match as one step of undo.
    ///
    /// #### Returns
    ///
    /// how many were replaced
    public int replaceAll() {
        FindQuery q = query();
        int n = q.isEmpty() ? 0 : target.replaceAll(q, replace.getText(), option.isSelected());
        search();
        count.setText(n == 1 ? "1 replaced" : n + " replaced");
        return n;
    }

    /// How many matches there are now.
    ///
    /// #### Returns
    ///
    /// the count
    public int getMatchCount() {
        return matches.size();
    }

    private void label() {
        int n = matches.size();
        count.setText(find.getText().length() == 0 ? "" : n == 0 ? "No matches"
                : (index < 0 ? "" : index + 1 + " of ") + n);
        if (getParent() != null) {
            getParent().revalidate();
        }
    }

    /// Closes the bar and clears the highlights.
    public void close() {
        target.highlight(new ArrayList<Object>());
        if (showing == this) { // NOPMD CompareObjectsWithEquals - this bar
            showing = null;
        }
        Container corner = getParent();
        if (corner != null) {
            Container layer = corner.getParent();
            corner.remove();
            if (layer != null) {
                layer.revalidate();
            }
        }
    }

    /// Adds Find, Find Next, Find Previous, Replace and Replace All to an editor's commands,
    /// all opening this bar, so every editor's are the same commands with the same arguments.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `tab`: the tab they are listed under
    /// - `group`: their group
    /// - `target`: the editor's side of find
    public static void commands(CommandSet set, String tab, String group, final FindTarget target) {
        set.add(new OfficeCommand("edit.find", tab, group, "Find", FontImage.MATERIAL_SEARCH,
                a -> open(target, false)).arg("the text to find", v -> findArg(target, v)).keywords("search match case whole words wildcard"));
        set.add(new OfficeCommand("edit.findNext", tab, group, "Find next", (char) 0,
                a -> step(target, true)).hide());
        set.add(new OfficeCommand("edit.findPrevious", tab, group, "Find previous", (char) 0,
                a -> step(target, false)).hide());
        set.add(new OfficeCommand("edit.replace", tab, group, "Replace", FontImage.MATERIAL_FIND_REPLACE,
                a -> open(target, true)).arg("find=>replacement", v -> replaceArg(target, v)));
        set.add(new OfficeCommand("edit.replaceAll", tab, group, "Replace all", (char) 0,
                a -> open(target, true)).hide().arg("find=>replacement", v -> replaceArg(target, v)));
    }

    /// Find from a command line: "case:", "whole:" and "prev:" in front of the text, in any
    /// order, turn on match case, whole words and a backwards step.
    private static String findArg(FindTarget target, String v) {
        boolean mc = false;
        boolean ww = false;
        boolean back = false;
        String t = v == null ? "" : v;
        while (true) {
            if (t.regionMatches(true, 0, "case:", 0, 5)) {
                mc = true;
                t = t.substring(5);
            } else if (t.regionMatches(true, 0, "whole:", 0, 6)) {
                ww = true;
                t = t.substring(6);
            } else if (t.regionMatches(true, 0, "prev:", 0, 5)) {
                back = true;
                t = t.substring(5);
            } else {
                break;
            }
        }
        if (t.length() == 0) {
            return "Name the text to find";
        }
        FindBar b = open(target, false);
        b.setQuery(t, mc, ww, false, false);
        return b.next(!back) ? null : "Not found: " + t;
    }

    private static void step(FindTarget target, boolean forward) {
        FindBar b = showing;
        if (b == null || b.target != target) { // NOPMD CompareObjectsWithEquals - the same editor
            b = open(target, false);
        }
        b.next(forward);
    }

    private static String replaceArg(FindTarget target, String v) {
        int at = v == null ? -1 : v.indexOf("=>");
        if (at <= 0) {
            return "Give the text and its replacement as find=>replacement";
        }
        FindBar b = open(target, true);
        b.setQuery(v.substring(0, at), false, false, false, false);
        b.setReplacement(v.substring(at + 2));
        return b.replaceAll() == 0 ? "Nothing matched." : null;
    }
}
