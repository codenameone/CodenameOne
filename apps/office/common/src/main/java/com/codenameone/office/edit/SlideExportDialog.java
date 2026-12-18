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

import com.codenameone.office.commands.Trouble;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.SlideMovieExport;
import com.codename1.presentation.SlidePdfExport;
import com.codename1.ui.Button;
import com.codenameone.office.ui.HomeScreen;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

import java.io.IOException;
import java.util.Date;

/// Keynote's File > Export To dialog for a deck: a tab each for PDF, Movie, Images and
/// PowerPoint, the choices of the one chosen, and Next to write it. Opened from the menu
/// only; the export commands themselves (command search, the automation server) keep
/// writing the defaults without asking.
public final class SlideExportDialog {
    /// What the dialog's Next does with the export.
    public interface Handler {
        /// Saves a written export.
        ///
        /// #### Parameters
        ///
        /// - `ext`: its file extension
        /// - `data`: its content
        void save(String ext, byte[] data);

        /// Writes an export that has no choices here, the way the plain command does.
        ///
        /// #### Parameters
        ///
        /// - `ext`: the format's extension
        void plain(String ext);
    }

    static final String PDF = "pdf";
    static final String MOVIE = "movie";
    static final String IMAGES = "images";
    static final String PPTX = "pptx";
    private static final String[] TABS = {PDF, MOVIE, IMAGES, PPTX};
    private static final String[] TAB_TITLES = {"PDF", "Movie", "Images", "PowerPoint"};

    private final Presentation deck;
    private final Handler handler;
    private final Dialog dialog = new Dialog("Export Your Presentation", new BorderLayout());
    private final Container body = new Container(new BorderLayout());
    private final RadioButton[] tabs = new RadioButton[TABS.length];
    private String tab;
    // the PowerPoint tab writes the format the menu named: pptx, or odp
    private String plainExt = PPTX;
    final CheckBox pdfNotes = check("exportPdfNotes", "Include presenter notes");
    final CheckBox pdfBuilds = check("exportPdfBuilds", "Print each stage of builds");
    final CheckBox pdfSkipped = check("exportPdfSkipped", "Include skipped slides");
    final CheckBox pdfNumbers = check("exportPdfNumbers", "Add slide numbers");
    final CheckBox pdfDate = check("exportPdfDate", "Add date");
    final RadioButton[] pdfQuality = radios("exportPdfQuality", new String[] {"Good", "Better", "Best"}, 2);
    final RadioButton[] movieSize = radios("exportMovieSize", new String[] {"720p", "1080p", "4K"}, 1);
    final CheckBox movieRecorded = check("exportMovieRecorded", "Slideshow recording");
    final RadioButton[] imageFormat = radios("exportImageFormat", new String[] {"PNG", "JPEG"}, 0);
    final CheckBox imageSkipped = check("exportImagesSkipped", "Include skipped slides");
    private int slideSeconds = 5;
    private final Label secondsLabel = new Label();

    private SlideExportDialog(Presentation deck, String tab, Handler handler) {
        this.deck = deck;
        this.handler = handler;
        dialog.setName("slideExportDialog");
        // Keynote's format tabs as the app's segmented control: as bare toggles they showed no
        // choice at all and cut "PowerPoint" on a phone
        Container strip = new Container(new GridLayout(1, TABS.length), "Segmented");
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < TABS.length; i++) {
            final String t = TABS[i];
            tabs[i] = RadioButton.createToggle(TAB_TITLES[i], g);
            tabs[i].setName("exportTab" + TAB_TITLES[i]);
            if (HomeScreen.isNarrow() && TAB_TITLES[i].length() > 6) {
                // four segments do not fit "PowerPoint" across a phone; the file type does
                tabs[i].setText("PPTX");
            }
            tabs[i].addActionListener(e -> select(t));
            strip.add(tabs[i]);
        }
        movieRecorded.setEnabled(deck.hasRecording());
        movieRecorded.setSelected(deck.hasRecording());
        Button cancel = new Button("Cancel");
        cancel.setName("exportCancel");
        cancel.addActionListener(e -> dialog.dispose());
        Button next = new Button("Next...");
        next.setName("exportNext");
        next.addActionListener(e -> next());
        dialog.add(BorderLayout.NORTH, strip);
        dialog.add(BorderLayout.CENTER, body);
        dialog.add(BorderLayout.SOUTH, FlowLayout.encloseRight(cancel, next));
        select(indexOf(tab) < 0 ? PDF : tab);
    }

    /// Opens the dialog.
    ///
    /// #### Parameters
    ///
    /// - `deck`: the presentation
    /// - `tab`: the export format's extension the menu item named ("pdf", "images", "pptx",
    ///   "odp" or "movie")
    /// - `handler`: where Next sends the export
    ///
    /// #### Returns
    ///
    /// the dialog, shown modeless
    public static SlideExportDialog show(Presentation deck, String tab, Handler handler) {
        SlideExportDialog d = new SlideExportDialog(deck, "odp".equals(tab) ? PPTX : tab, handler);
        if ("odp".equals(tab)) {
            d.plainExt = "odp";
        }
        d.dialog.showModeless();
        return d;
    }

    String getTab() {
        return tab;
    }

    private static int indexOf(String t) {
        for (int i = 0; i < TABS.length; i++) {
            if (TABS[i].equals(t)) {
                return i;
            }
        }
        return -1;
    }

    private void select(String t) {
        tab = t;
        tabs[indexOf(t)].setSelected(true);
        for (int i = 0; i < TABS.length; i++) {
            tabs[i].setUIID(TABS[i].equals(t) ? "SegmentSelected" : "Segment");
        }
        body.removeAll();
        Container c = BoxLayout.encloseY();
        if (PDF.equals(t)) {
            c.addAll(pdfNotes, pdfBuilds, pdfSkipped, pdfNumbers, pdfDate,
                    row("Image quality:", pdfQuality));
        } else if (MOVIE.equals(t)) {
            Button less = small("exportMovieLess", "-", -1);
            Button more = small("exportMovieMore", "+", 1);
            seconds();
            c.addAll(row("Resolution:", movieSize), movieRecorded,
                    FlowLayout.encloseIn(new Label("Each slide for"), less, secondsLabel, more));
        } else if (IMAGES.equals(t)) {
            c.addAll(row("Format:", imageFormat), imageSkipped);
        } else {
            // two short lines: a SpanLabel asks for its text's whole width as one line, and
            // the packed dialog grew to the edges of a phone for it
            c.addAll(new Label("A PowerPoint file (.pptx)"), new Label("opens in PowerPoint and Keynote."));
        }
        body.add(BorderLayout.CENTER, c);
        if (dialog.isVisible()) {
            // the dialog was sized for the tab it opened on; another tab's options, and the
            // bold title of the tab now chosen, can be wider, and were cut off at its edge
            dialog.growOrShrink();
            dialog.revalidate();
        }
    }

    private Button small(String name, String text, final int by) {
        Button b = new Button(text);
        b.setName(name);
        b.addActionListener(e -> {
            slideSeconds = Math.max(1, Math.min(60, slideSeconds + by));
            seconds();
        });
        return b;
    }

    private void seconds() {
        secondsLabel.setName("exportMovieSeconds");
        secondsLabel.setText(slideSeconds + " s");
    }

    private static Container row(String title, RadioButton[] choices) {
        Container r = FlowLayout.encloseIn(new Label(title));
        for (RadioButton b : choices) {
            r.add(b);
        }
        return r;
    }

    private static CheckBox check(String name, String text) {
        CheckBox c = new CheckBox(text);
        c.setName(name);
        return c;
    }

    private static RadioButton[] radios(String name, String[] titles, int selected) {
        ButtonGroup g = new ButtonGroup();
        RadioButton[] out = new RadioButton[titles.length];
        for (int i = 0; i < titles.length; i++) {
            out[i] = new RadioButton(titles[i]);
            out[i].setName(name + titles[i]);
            g.add(out[i]);
        }
        out[selected].setSelected(true);
        return out;
    }

    private static int chosen(RadioButton[] r) {
        for (int i = 0; i < r.length; i++) {
            if (r[i].isSelected()) {
                return i;
            }
        }
        return 0;
    }

    /// The PDF choices as set.
    SlidePdfExport.Options pdfOptions() {
        float[] quality = {0.5f, 0.75f, 1};
        return new SlidePdfExport.Options().includeNotes(pdfNotes.isSelected())
                .eachBuildStage(pdfBuilds.isSelected()).includeSkipped(pdfSkipped.isSelected())
                .slideNumbers(pdfNumbers.isSelected())
                .date(pdfDate.isSelected() ? new SimpleDateFormat("MMMM d, yyyy").format(new Date()) : null)
                .imageQuality(quality[chosen(pdfQuality)]);
    }

    /// The movie's timing as set.
    SlideMovieExport.Options movieOptions() {
        return new SlideMovieExport.Options().slideSeconds(slideSeconds)
                .recorded(movieRecorded.isEnabled() && movieRecorded.isSelected());
    }

    int movieHeight() {
        int[] h = {720, 1080, 2160};
        return h[chosen(movieSize)];
    }

    private void next() {
        try {
            if (PDF.equals(tab)) {
                handler.save("pdf", DeckExports.pdf(deck, pdfOptions()));
            } else if (MOVIE.equals(tab)) {
                if (!DeckExports.canWriteMovie()) {
                    Dialog.show("Export", "This device cannot encode a movie.", "OK", null);
                    return;
                }
                handler.save("mp4", DeckExports.movie(deck, movieHeight(), movieOptions()));
            } else if (IMAGES.equals(tab)) {
                handler.save("zip", DeckExports.images(deck, chosen(imageFormat) == 1, 1920,
                        imageSkipped.isSelected()));
            } else {
                handler.plain(plainExt);
            }
        } catch (IOException ex) {
            Trouble.show("Cannot export", ex);
            return;
        }
        dialog.dispose();
    }

    // never exposed: the choices are read through the options above
    Component tabButton(String t) {
        return tabs[indexOf(t)];
    }
}
