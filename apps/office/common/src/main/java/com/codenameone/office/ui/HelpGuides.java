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

import com.codenameone.office.model.PartKind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// The task guides of Help > Quantum Office Help: how to do the common things in each
/// editor, step by step. Each guide names the commands it talks about, and `HelpGuidesTest`
/// holds every one of them to the editor's command set, so a guide cannot describe a feature
/// the app does not have. "Show me" plays the guide's step of the editor's tour ([Tours]).
public final class HelpGuides {
    /// One guide.
    public static final class Guide {
        private final String id;
        private final PartKind kind;
        private final String title;
        private final String[] steps;
        private final String[] commands;
        private final String tourStep;

        Guide(String id, PartKind kind, String title, String tourStep, String[] commands, String... steps) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.tourStep = tourStep;
            this.commands = commands;
            this.steps = steps;
        }

        /// The guide's id.
        ///
        /// #### Returns
        ///
        /// the id
        public String getId() {
            return id;
        }

        /// The editor it is about, or null for one about every editor.
        ///
        /// #### Returns
        ///
        /// the kind or null
        public PartKind getKind() {
            return kind;
        }

        /// The guide's title.
        ///
        /// #### Returns
        ///
        /// the title
        public String getTitle() {
            return title;
        }

        /// The steps, in order.
        ///
        /// #### Returns
        ///
        /// the steps
        public List<String> getSteps() {
            List<String> out = new ArrayList<String>();
            Collections.addAll(out, steps);
            return out;
        }

        /// The ids of the commands it talks about.
        ///
        /// #### Returns
        ///
        /// the command ids
        public List<String> getCommands() {
            List<String> out = new ArrayList<String>();
            Collections.addAll(out, commands);
            return out;
        }

        /// The key of the tour step "Show me" plays.
        ///
        /// #### Returns
        ///
        /// the step key
        public String getTourStep() {
            return tourStep;
        }

        /// Whether the guide's title or text contains every word of a query, ignoring case.
        ///
        /// #### Parameters
        ///
        /// - `query`: the words, separated by spaces
        ///
        /// #### Returns
        ///
        /// true when it matches; an empty query matches everything
        public boolean matches(String query) {
            StringBuilder all = new StringBuilder(title);
            if (kind != null) {
                all.append(' ').append(kind.getAppName());
            }
            for (String s : steps) {
                all.append(' ').append(s);
            }
            String text = fold(all.toString());
            String q = fold(query);
            int start = 0;
            for (int i = 0; i <= q.length(); i++) {
                if (i == q.length() || q.charAt(i) == ' ') {
                    if (i > start && text.indexOf(q.substring(start, i)) < 0) {
                        return false;
                    }
                    start = i + 1;
                }
            }
            return true;
        }
    }

    private static final String[] NONE = {};

    private static final Guide[] GUIDES = {
        new Guide("doc.styles", PartKind.DOCUMENT, "Format a document with styles", "styles",
                new String[] {"para.style", "styles.pane", "styles.create", "styles.modify"},
                "Put the caret in a paragraph and choose a style, such as Heading 1, from Styles on the bar.",
                "Open the Styles pane to see every style, and apply one with a click.",
                "To change how every heading looks, change one, then choose Update style to match selection, "
                        + "or Modify style to edit it directly.",
                "Create a style of your own to reuse a look you made."),
        new Guide("doc.review", PartKind.DOCUMENT, "Comment and track changes", "review",
                new String[] {"review.newComment", "review.reply", "review.resolveComment", "review.trackChanges",
                    "review.accept", "review.reject", "review.acceptAll"},
                "Select text and choose Comment to comment on it. Reply to a comment or resolve it when done.",
                "Turn on Track changes in the Review section; every edit is kept as a suggestion.",
                "Go through the suggestions with Accept and Reject, or accept them all at once."),
        new Guide("doc.tables", PartKind.DOCUMENT, "Add and format a table", "table",
                new String[] {"insert.table", "table.insertRowBelow", "table.insertColumnRight", "table.merge",
                    "table.style", "table.borders"},
                "Choose Insert > Table.",
                "With the caret in the table, the Table section adds rows and columns, merges cells, and sets "
                        + "borders and the table style."),
        new Guide("doc.toc", PartKind.DOCUMENT, "Add a table of contents", "toc",
                new String[] {"references.toc", "references.updateToc"},
                "Give your headings the Heading styles.",
                "In the References section, choose Table of contents; choose Update table after editing."),
        new Guide("doc.export", PartKind.DOCUMENT, "Export to Word or PDF", "export",
                new String[] {"file.exportDocx", "file.exportPdf", "file.print"},
                "Choose File > Export To > Word... or PDF... in the menu bar, or search for \"export\".",
                "Choose File > Print... to print it."),
        new Guide("sheet.formulas", PartKind.SHEET, "Write formulas", "sum",
                new String[] {"cell.autoSum", "cell.insertFunction", "view.formulas"},
                "Type = in a cell, then the formula, such as =A1*B1, and press Enter.",
                "Sum the numbers above on the bar adds up the column over the selected cell.",
                "Insert function in the Formulas section finds a function by name.",
                "Show Formulas shows every cell's formula instead of its value."),
        new Guide("sheet.charts", PartKind.SHEET, "Make a chart", "chart",
                new String[] {"chart.insert", "chart.column", "chart.line", "chart.pie", "chart.edit"},
                "Select the cells with the data, labels included.",
                "Choose Insert > Chart..., or one of the column, line or pie charts.",
                "Select the chart and choose Edit chart to change it."),
        new Guide("sheet.sort", PartKind.SHEET, "Sort and filter data", "sort",
                new String[] {"data.sortAsc", "data.sortDesc", "data.sortRange", "data.filter", "data.clearFilter",
                    "data.pivot"},
                "Put the selection in the column to sort by, and choose Sort sheet A to Z or Z to A in Data.",
                "To see some rows only, select a cell and choose Show only rows like this cell; Show all rows "
                        + "brings the rest back.",
                "Pivot table summarizes the data in a new table."),
        new Guide("sheet.csv", PartKind.SHEET, "Import and export CSV", "export",
                new String[] {"file.open", "file.exportCsv"},
                "Choose File > Open... and pick a .csv or .tsv file; it opens as a spreadsheet.",
                "To save a sheet as CSV, choose File > Export To > CSV...."),
        new Guide("deck.build", PartKind.DECK, "Build a deck", "slides",
                new String[] {"slide.new", "slide.duplicate", "slide.layout", "insert.textBox", "insert.image"},
                "Add slides with New slide, or duplicate one to keep its look.",
                "Change a slide's layout from the Slides section.",
                "Add text boxes, pictures and shapes from the bar and the Insert menu."),
        new Guide("deck.animate", PartKind.DECK, "Add transitions and builds", "transition",
                new String[] {"slide.transition", "animate.add", "animate.order", "view.animate"},
                "Choose Transition to set how a slide comes in.",
                "Select an object and choose Add animation to give it a build; Animate earlier changes the order.",
                "The Animate inspector (View > Animate) shows the slide's transition and builds together."),
        new Guide("deck.present", PartKind.DECK, "Present with presenter view and notes", "present",
                new String[] {"slide.present", "slide.presentFromStart", "view.notes"},
                "Write your notes in Presenter Notes (View > Presenter Notes).",
                "Choose Present, or Present from the start.",
                "On a second display the audience sees the slides and you see the presenter view: the current "
                        + "and next slide, your notes and a timer. The bar turns it on and off on one display.",
                "A deck with a recorded narration plays it from the same bar."),
        new Guide("deck.export", PartKind.DECK, "Export to PowerPoint or PDF", "export",
                new String[] {"file.exportPptx", "file.exportPdf", "file.exportImages"},
                "Choose File > Export To > PowerPoint... or PDF..., or export every slide as an image."),
        new Guide("draw.shapes", PartKind.DRAWING, "Draw shapes", "shapes",
                new String[] {"art.rectangle", "art.ellipse", "art.line", "art.pen", "art.fillColor",
                    "art.strokeColor"},
                "Pick a rectangle, ellipse, line or the pen on the bar and draw on the canvas.",
                "Select a shape and set its fill and stroke colours."),
        new Guide("draw.layers", PartKind.DRAWING, "Arrange shapes and layers", "layers",
                new String[] {"art.panels", "art.front", "art.back", "art.group", "art.hide", "art.lock",
                    "art.rename"},
                "Show Layers and properties to see every shape in stacking order.",
                "Bring shapes to the front or send them back, and group them to move them together.",
                "Hide, lock or rename a shape from the Layers section."),
        new Guide("draw.export", PartKind.DRAWING, "Export a drawing", "export",
                new String[] {"file.exportSvg", "file.exportPng", "file.exportPsd"},
                "Choose File > Export To and pick SVG..., PNG... or PSD... (Photoshop)."),
        new Guide("all.share", null, "Share and edit together", "share",
                new String[] {"file.share", "file.coEditNearby"},
                "Click Share at the top right to share the file.",
                "Co-edit nearby edits the file live with someone close by."),
        new Guide("all.scripts", null, "Automate with scripts", "scripts",
                new String[] {"tools.macros", "tools.recordMacro"},
                "Open Tools > Scripts... to write and run a script on the file.",
                "Record macro records your steps as a script to replay."),
        new Guide("all.assistant", null, "Ask the assistant", "assistant", NONE,
                "Click the sparkle button at the top right and ask in your own words.",
                "Set up an AI provider first in Quantum Office > Settings..."),
        new Guide("all.search", null, "Find any command", "search",
                new String[] {"tools.search"},
                "Press Cmd-/ (Ctrl-/ elsewhere), or click the magnifying glass at the right of the bar, "
                        + "and type what you want to do."),
    };

    private HelpGuides() {
    }

    /// Every guide, the general ones last.
    ///
    /// #### Returns
    ///
    /// the guides
    public static List<Guide> all() {
        List<Guide> out = new ArrayList<Guide>();
        Collections.addAll(out, GUIDES);
        return out;
    }

    /// The guides that match a query, those of one editor first.
    ///
    /// #### Parameters
    ///
    /// - `query`: the words to find
    /// - `first`: the editor whose guides come first, or null
    ///
    /// #### Returns
    ///
    /// the matching guides
    public static List<Guide> search(String query, PartKind first) {
        List<Guide> mine = new ArrayList<Guide>();
        List<Guide> rest = new ArrayList<Guide>();
        for (Guide g : GUIDES) {
            if (g.matches(query)) {
                if (first != null && g.kind == first) {
                    mine.add(g);
                } else {
                    rest.add(g);
                }
            }
        }
        mine.addAll(rest);
        return mine;
    }

    /// A guide by id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the guide, or null
    public static Guide get(String id) {
        for (Guide g : GUIDES) {
            if (g.id.equals(id)) {
                return g;
            }
        }
        return null;
    }

    // ASCII case folding; String.toLowerCase depends on the device's locale
    static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }
}
