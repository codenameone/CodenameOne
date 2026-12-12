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

import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.model.PartKind;

/// The tours of the four editors: what each one's tools, panels, menus, sharing, assistant,
/// scripts and export are, pointed at on screen. Every anchor is a component name the
/// editor really carries (a command's id on its tool or menu row, or a name the shell
/// gives its controls), and `ToursTest` plays each tour through to hold that.
public final class Tours {
    private Tours() {
    }

    /// The key a tour's progress is remembered under.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the editor's kind
    ///
    /// #### Returns
    ///
    /// the tour id
    public static String id(PartKind kind) {
        return "tour." + kind.name();
    }

    /// Plays an editor's tour on its form: from a step, or where it was left.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `kind`: the editor's kind
    /// - `stepKey`: the key of the step to start at, or null to resume
    ///
    /// #### Returns
    ///
    /// the player, or null when the form has no command bar
    public static TourPlayer play(Form form, PartKind kind, String stepKey) {
        CommandBar bar = barOf(form);
        if (bar == null) {
            return null;
        }
        Tour t = forKind(kind, form, bar);
        if (stepKey == null) {
            return TourPlayer.resume(form, t);
        }
        return TourPlayer.start(form, t, Math.max(0, t.indexOf(stepKey)));
    }

    /// The command bar of an editor's form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the bar, or null
    public static CommandBar barOf(Form form) {
        return barIn(form);
    }

    private static CommandBar barIn(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof CommandBar) {
                return (CommandBar) k;
            }
            if (k instanceof com.codename1.ui.Container) {
                CommandBar in = barIn((com.codename1.ui.Container) k);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    /// The tour of an editor.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the editor's kind
    /// - `form`: its form
    /// - `bar`: its command bar
    ///
    /// #### Returns
    ///
    /// the tour
    public static Tour forKind(PartKind kind, final Form form, final CommandBar bar) {
        Tour t = new Tour(id(kind), kind.getAppName() + " Tour");
        t.step("home", "topbar.home", "All your files",
                "This tile takes you back to the file list, where you create, open, rename and share files.")
                .step("title", "docTitle", "The file's name",
                        "Click the name to rename the file or move it. Right-click it to see the folders it is in.");
        switch (kind) {
            case SHEET:
                sheet(t);
                break;
            case DECK:
                deck(t, form);
                break;
            case DRAWING:
                drawing(t);
                break;
            default:
                doc(t);
                break;
        }
        t.step("search", "commands.search", "Search commands",
                "Every command is a search away: type what you want to do, such as \"sort\" or \"export\", and "
                        + "run it from the list. The shortcut is Cmd-/ (Ctrl-/ elsewhere).")
                .step("panel", "commands.panel", "Open the side panel",
                        "Click this button to open the side panel, where every command of a section is listed.")
                .waitFor(() -> bar.isPanelShowing());
        switch (kind) {
            case SHEET:
                sheetPanels(t, form, bar);
                break;
            case DECK:
                deckPanels(t, form, bar);
                break;
            case DRAWING:
                drawingPanels(t, bar);
                break;
            default:
                docPanels(t, form, bar);
                break;
        }
        // Scripts and Export are menu bar entries (Tools > Scripts..., File > Export To) that
        // the bar does not repeat; the search is where they are on screen
        t.step("scripts", "commands.search", "Scripts",
                "Tools > Scripts... in the menu bar, or \"scripts\" here, opens the script editor: run a script, "
                        + "save it with the file, or record your steps as a macro. A script in a file someone sent "
                        + "you runs only when you say so.")
                .step("export", "commands.search", "Export and print",
                        "File > Export To in the menu bar, or \"export\" here, downloads a copy in another format; "
                                + "File > Print... prints it.")
                .step("assistant", "topbar.assistant", "Assistant",
                        "Ask the assistant to write, summarize, explain or change the file. It needs an AI provider, "
                                + "set in Settings.")
                .step("share", "topbar.share", "Share and edit together",
                        "Share the file with people, or edit it live together. Co-editing with someone nearby works "
                                + "with no server at all.");
        return t;
    }

    // opens a section's commands as a menu, so a step can point at one of its rows
    private static Runnable menu(final Form form, final CommandBar bar, final String section) {
        return () -> {
            Component from = TourPlayer.find(form, "commands.search");
            if (from != null) {
                bar.showMenu(from, section);
            }
        };
    }

    private static Runnable section(final CommandBar bar, final String section) {
        return () -> bar.showSection(section);
    }

    private static void doc(Tour t) {
        t.step("styles", "para.style", "Styles",
                "Pick a paragraph style, such as a heading or a quote. Styles keep a document consistent, and "
                        + "the outline and table of contents are built from the headings.")
                .step("format", "format.bold", "Character formatting",
                        "Bold, italic, underline, the font, its size and colour work on the selected text.")
                .step("lists", "para.bullets", "Lists and alignment",
                        "Bulleted and numbered lists, and the paragraph's alignment.")
                .step("link", "insert.link", "Links", "Turn the selected text into a link.")
                .step("comment", "review.newComment", "Comments",
                        "Comment on the selection. Comments can be replied to, resolved and deleted.")
                .step("insert", "menu:Insert", "Insert",
                        "Tables, pictures, charts, equations, shapes, headers, footers and page numbers.");
    }

    private static void docPanels(Tour t, Form form, CommandBar bar) {
        t.step("review", "review.trackChanges", "Track changes",
                "With track changes on, every edit is kept as a suggestion until it is accepted or rejected.")
                .prepare(section(bar, "Review"))
                .step("toc", "references.toc", "Table of contents",
                        "Insert a table of contents built from the headings, and update it as the document grows.")
                .prepare(section(bar, "References"))
                .step("table", "insert.table", "Tables",
                        "Insert a table; once the caret is in it, the Table section has rows, columns, borders and "
                                + "styles.")
                .prepare(menu(form, bar, "Insert"))
                .step("design", "design.theme", "Design",
                        "Themes change the document's fonts and colours at once.")
                .prepare(menu(form, bar, "Design"));
    }

    private static void sheet(Tour t) {
        t.step("format", "cell.format", "Number formats",
                "Show numbers as currency, percentages, dates or times.")
                .step("sum", "cell.autoSum", "Sum and formulas",
                        "Sum the numbers above the selected cell. Type = in any cell to start a formula of your own.")
                .step("rows", "row.insertAbove", "Rows and columns",
                        "Insert rows and columns around the selection.")
                .step("insert", "menu:Insert", "Insert",
                        "Charts, pictures, a table from a photo and more.");
    }

    private static void sheetPanels(Tour t, Form form, CommandBar bar) {
        t.step("cells", "cell.conditional", "Conditional formatting",
                "Colour cells by their values, and validate what may be typed into them.")
                .prepare(section(bar, "Format"))
                .step("function", "cell.insertFunction", "Functions",
                        "Insert a function by name, with help on its arguments.")
                .prepare(menu(form, bar, "Formulas"))
                .step("chart", "chart.insert", "Charts",
                        "Select the data first, then insert a column, bar, line, pie or scatter chart.")
                .prepare(menu(form, bar, "Insert"))
                .step("sort", "data.sortAsc", "Sort and filter",
                        "Sort the sheet, show only the rows like the selected cell, remove duplicates or build a "
                                + "pivot table.")
                .prepare(menu(form, bar, "Data"));
    }

    private static void deck(Tour t, final Form form) {
        t.step("slides", "slide.new", "Slides",
                "Add Slide adds a slide. Duplicate, delete, move and hide slides from the Slide menu or the "
                        + "Slides section.")
                .step("text", "insert.textBox", "Text boxes",
                        "Add a text box to the slide. Table, Chart and Media beside it add the rest.")
                .step("shapes", "insert.shapes", "Shapes",
                        "Shape adds a rectangle, an ellipse, a triangle, a line or an arrow.")
                .step("inspector", "view.format", "Open the Format inspector",
                        "Click Format to open the inspector. Its header switches between Style, Text and "
                                + "Arrange; each section folds open and closed with its triangle. Arrange, and "
                                + "the Arrange menu, bring objects to the front or send them to the back.")
                .waitFor(() -> TourPlayer.find(form, "deck.inspector") != null)
                .step("animate", "view.animate", "Animate",
                        "Animate in the tool bar switches the inspector to the slide's transition and the "
                                + "builds that bring objects in and out.")
                .step("document", "view.document", "Document",
                        "The slide size, the theme and the presentation's settings.")
                .step("present", "slide.present", "Present",
                        "Play the slideshow. On a second display the presenter view shows the next slide, your "
                                + "notes and a timer, and the bar plays a narration recorded in the file.");
    }

    private static void deckPanels(Tour t, Form form, CommandBar bar) {
        t.step("layout", "slide.layout", "Layouts",
                "Change the slide's layout, and move, hide and reorder slides.")
                .prepare(section(bar, "Slides"))
                .step("transition", "slide.transition", "Transitions",
                        "Choose how the slide comes in when presenting.")
                .prepare(menu(form, bar, "Transitions"))
                .step("builds", "animate.add", "Builds",
                        "Animate the selected object in or out, and set the order the builds play in.")
                .prepare(menu(form, bar, "Animations"));
    }

    private static void drawing(Tour t) {
        t.step("select", "art.select", "Select",
                "Select, move and resize shapes.")
                .step("shapes", "art.rectangle", "Shapes",
                        "Draw rectangles, ellipses and lines.")
                .step("pen", "art.pen", "Pen", "Draw paths point by point, or freehand with the brush.")
                .step("text", "art.text", "Text", "Add text to the drawing.")
                .step("colors", "art.fillColor", "Fill and stroke", "The selection's fill and outline colours.")
                .step("order", "art.front", "Stacking order", "Bring the selection forward or send it back.")
                .step("layers", "art.panels", "Layers and properties",
                        "Show the layers list and the selection's properties beside the canvas.");
    }

    private static void drawingPanels(Tour t, CommandBar bar) {
        t.step("align", "art.alignLeft", "Align and distribute",
                "Line the selected shapes up, or space them evenly.")
                .prepare(section(bar, "Arrange"))
                .step("layer", "art.lock", "Hide, lock and rename",
                        "Hide or lock a shape so it stays put while you work on the others, and give it a name.")
                .prepare(section(bar, "Layers"));
    }
}
