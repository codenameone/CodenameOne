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
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfImage;
import com.codename1.pdf.PdfPage;
import com.codename1.pdf.PdfPageSize;
import com.codename1.pdf.ui.PdfViewer;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/// The Print dialog every editor opens from File > Print and Cmd-P: a live preview of the
/// pages as they will print beside the page range, copies, paper, orientation, scale and pages
/// per sheet, with a slot each editor fills with its own options (Slides' handouts and notes
/// pages, Sheets' fit to width, Docs' comments in the margin, Draw's fit to page).
///
/// The editor renders a PDF for its options ([Job#pdf]); the shared settings are applied to that
/// PDF here, so they behave the same everywhere. A PDF the shared settings leave alone is
/// printed as it is, keeping its text and vectors.
public final class PrintDialog {
    /// Paper names, "As document" first.
    public static final String[] PAPERS = {"As document", "Letter", "A4", "Legal", "A3", "A5", "Tabloid"};
    private static final PdfPageSize[] SIZES = {null, PdfPageSize.LETTER, PdfPageSize.A4, PdfPageSize.LEGAL,
        PdfPageSize.A3, PdfPageSize.A5, PdfPageSize.TABLOID};
    /// The pages-per-sheet choices.
    public static final int[] PER_SHEET = {1, 2, 3, 4, 6, 9};
    // how many preview pages are drawn at most
    private static final int PREVIEW_PAGES = 12;
    // the resolution pages are redrawn at when the shared settings change them, per point
    private static final double RASTER = 2;

    /// What is printed, as the dialog's controls set it.
    public static final class Settings {
        /// Pages to print, as "1-3, 5"; empty for all.
        public String range = "";
        /// Copies, at least one.
        public int copies = 1;
        /// An index into [#PAPERS].
        public int paper;
        /// Whether the paper is turned sideways.
        public boolean landscape;
        /// Scale in percent.
        public int scale = 100;
        /// Pages drawn on each sheet, one of [#PER_SHEET].
        public int perSheet = 1;
        /// The editor's own options, by name.
        public final Map<String, Object> options = new HashMap<String, Object>();

        /// An editor option that is a flag.
        ///
        /// #### Parameters
        ///
        /// - `name`: the option
        ///
        /// #### Returns
        ///
        /// whether it is on
        public boolean flag(String name) {
            return Boolean.TRUE.equals(options.get(name));
        }

        /// Whether the shared settings leave the editor's PDF as it is.
        ///
        /// #### Returns
        ///
        /// true when nothing is redrawn
        public boolean isPlain() {
            return range.trim().length() == 0 && copies <= 1 && paper == 0 && !landscape && scale == 100
                    && perSheet == 1;
        }
    }

    /// An editor's side of the dialog.
    public interface Job {
        /// The editor's own options, or null for none. Changing one calls `changed`.
        ///
        /// #### Parameters
        ///
        /// - `s`: the settings to keep the options in
        /// - `changed`: refreshes the preview
        ///
        /// #### Returns
        ///
        /// the options, or null
        Component options(Settings s, Runnable changed);

        /// The document as a PDF, for the editor's options.
        ///
        /// #### Parameters
        ///
        /// - `s`: the settings
        ///
        /// #### Returns
        ///
        /// the PDF
        ///
        /// #### Throws
        ///
        /// - `IOException`: when it cannot be written
        byte[] pdf(Settings s) throws IOException;
    }

    private PrintDialog() {
    }

    /// Opens the dialog; Print hands the finished PDF to `print`.
    ///
    /// #### Parameters
    ///
    /// - `title`: the document's title
    /// - `job`: the editor's side
    /// - `print`: prints the PDF
    public static void show(String title, final Job job, final Consumer<byte[]> print) {
        final Dialog d = new Dialog("Print " + title, new BorderLayout());
        d.add(BorderLayout.CENTER, content(job, new Settings(), print, d::dispose));
        d.setName("office.printDialog");
        d.showPacked(BorderLayout.CENTER, true);
    }

    /// The dialog's body: the preview beside the settings, Cancel and Print.
    ///
    /// #### Parameters
    ///
    /// - `job`: the editor's side
    /// - `s`: the settings the controls change
    /// - `print`: prints the finished PDF
    /// - `close`: closes whatever shows the body
    ///
    /// #### Returns
    ///
    /// the body
    public static Container content(final Job job, final Settings s, final Consumer<byte[]> print,
            final Runnable close) {
        final Container preview = new Container(BoxLayout.y());
        preview.setScrollableY(true);
        final Label count = new Label();
        count.setUIID("CardMeta");
        final Runnable refresh = () -> {
            preview.removeAll();
            try {
                byte[] pdf = finish(job.pdf(s), s);
                PdfViewer v = new PdfViewer(pdf);
                int n = v.getPageCount();
                count.setText(n == 1 ? "1 sheet" : n + " sheets");
                for (int i = 0; i < Math.min(n, PREVIEW_PAGES); i++) {
                    Image img = v.renderPage(i, 0.5);
                    Label page = new Label(img);
                    page.setUIID("CommentCard");
                    preview.add(page);
                }
            } catch (IOException ex) {
                preview.add(new SpanLabel("Cannot preview: " + ex.getMessage()));
            }
            preview.revalidateLater();
        };
        Container form = new Container(BoxLayout.y());
        final TextField range = new TextField("", "All pages, or 1-3, 5", 12, TextField.ANY);
        range.setUIID("InspectorField");
        range.addDataChangedListener((t, i) -> {
            s.range = range.getText();
            refresh.run();
        });
        form.add(row("Pages", range));
        final TextField copies = new TextField("1", "Copies", 4, TextField.NUMERIC);
        copies.setUIID("InspectorField");
        copies.addDataChangedListener((t, i) -> {
            s.copies = Math.max(1, Math.min(99, parseInt(copies.getText(), 1)));
            refresh.run();
        });
        form.add(row("Copies", copies));
        form.add(row("Paper", choice(PAPERS, 0, i -> {
            s.paper = i;
            refresh.run();
        })));
        form.add(row("Orientation", choice(new String[] {"Portrait", "Landscape"}, 0, i -> {
            s.landscape = i == 1;
            refresh.run();
        })));
        String[] scales = {"100%", "90%", "75%", "50%", "125%"};
        final int[] scaleValues = {100, 90, 75, 50, 125};
        form.add(row("Scale", choice(scales, 0, i -> {
            s.scale = scaleValues[i];
            refresh.run();
        })));
        String[] per = new String[PER_SHEET.length];
        for (int i = 0; i < per.length; i++) {
            per[i] = String.valueOf(PER_SHEET[i]);
        }
        form.add(row("Pages per sheet", choice(per, 0, i -> {
            s.perSheet = PER_SHEET[i];
            refresh.run();
        })));
        Component own = job.options(s, refresh);
        if (own != null) {
            Label h = new Label("Options");
            h.setUIID("InspectorSection");
            form.add(h).add(own);
        }
        Button cancel = new Button("Cancel");
        cancel.addActionListener(e -> close.run());
        Button ok = new Button("Print");
        ok.addActionListener(e -> {
            close.run();
            try {
                print.accept(finish(job.pdf(s), s));
            } catch (IOException ex) {
                Dialog.show("Cannot print", ex.getMessage(), "OK", null);
            }
        });
        form.add(BorderLayout.centerEastWest(count, FlowLayout.encloseRight(cancel, ok), null));
        form.setScrollableY(true);
        Container body = new Container(new GridLayout(1, 2));
        body.add(preview).add(form);
        refresh.run();
        return body;
    }

    private static Container row(String label, Component c) {
        Label l = new Label(label);
        l.setUIID("InspectorLabel");
        return BorderLayout.centerEastWest(c, null, l);
    }

    /// A segmented choice of labels, for editors' option slots too.
    ///
    /// #### Parameters
    ///
    /// - `labels`: the choices
    /// - `selected`: the one picked first
    /// - `picked`: told the index picked
    ///
    /// #### Returns
    ///
    /// the control
    public static Component choice(final String[] labels, int selected, final java.util.function.IntConsumer picked) {
        final Container c = new Container(new FlowLayout());
        final Button[] bs = new Button[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            bs[i] = new Button(labels[i]);
            bs[i].setUIID(i == selected ? "CommentAnchor" : "CommentAction");
            bs[i].addActionListener(e -> {
                for (int j = 0; j < bs.length; j++) {
                    bs[j].setUIID(j == k ? "CommentAnchor" : "CommentAction");
                }
                c.revalidateLater();
                picked.accept(k);
            });
            c.add(bs[i]);
        }
        return c;
    }

    /// A check box for an editor's flag option.
    ///
    /// #### Parameters
    ///
    /// - `label`: what it says
    /// - `name`: the option's name in [Settings#options]
    /// - `s`: the settings
    /// - `changed`: refreshes the preview
    ///
    /// #### Returns
    ///
    /// the check box
    public static CheckBox flag(String label, final String name, final Settings s, final Runnable changed) {
        final CheckBox b = new CheckBox(label);
        b.setSelected(s.flag(name));
        b.addActionListener(e -> {
            s.options.put(name, b.isSelected() ? Boolean.TRUE : Boolean.FALSE);
            changed.run();
        });
        return b;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /// The pages a range names, zero based, in order; every page for an empty or unreadable range.
    ///
    /// #### Parameters
    ///
    /// - `range`: as "1-3, 5"
    /// - `count`: the number of pages
    ///
    /// #### Returns
    ///
    /// the page indexes
    public static List<Integer> pages(String range, int count) {
        List<Integer> out = new ArrayList<Integer>();
        int i = 0;
        String r = range == null ? "" : range;
        while (i < r.length()) {
            int start = i;
            while (i < r.length() && r.charAt(i) != ',') {
                i++;
            }
            String part = r.substring(start, i).trim();
            i++;
            if (part.length() == 0) {
                continue;
            }
            int dash = part.indexOf('-');
            int a = parseInt(dash < 0 ? part : part.substring(0, dash), -1);
            int b = dash < 0 ? a : parseInt(part.substring(dash + 1), count);
            for (int p = Math.max(1, a); p <= Math.min(count, b); p++) {
                out.add(Integer.valueOf(p - 1));
            }
        }
        if (out.isEmpty()) {
            for (int p = 0; p < count; p++) {
                out.add(Integer.valueOf(p));
            }
        }
        return out;
    }

    /// Applies the shared settings to an editor's PDF: the pages picked, each copy, on the
    /// paper and orientation asked for, scaled and drawn so many to a sheet. A PDF the settings
    /// leave alone is returned as it is.
    ///
    /// #### Parameters
    ///
    /// - `pdf`: the editor's PDF
    /// - `s`: the settings
    ///
    /// #### Returns
    ///
    /// the PDF to print
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the PDF cannot be read
    public static byte[] finish(byte[] pdf, Settings s) throws IOException {
        if (s.isPlain()) {
            return pdf;
        }
        PdfViewer v = new PdfViewer(pdf);
        List<Integer> picked = pages(s.range, v.getPageCount());
        PdfDocument out = new PdfDocument();
        for (int copy = 0; copy < Math.max(1, s.copies); copy++) {
            for (int at = 0; at < picked.size(); at += s.perSheet) {
                int first = picked.get(at).intValue();
                Image img0 = v.renderPage(first, RASTER);
                float w;
                float h;
                if (SIZES[s.paper] != null) {
                    w = SIZES[s.paper].getWidth();
                    h = SIZES[s.paper].getHeight();
                } else {
                    w = (float) (img0.getWidth() / RASTER);
                    h = (float) (img0.getHeight() / RASTER);
                }
                if (s.landscape != (w > h)) {
                    float t = w;
                    w = h;
                    h = t;
                }
                PdfPage page = out.addPage(w, h);
                int cols = s.perSheet == 1 ? 1 : s.perSheet == 2 || s.perSheet == 3 ? 1 : s.perSheet <= 6 ? 2 : 3;
                if (w > h && s.perSheet > 1) {
                    cols = s.perSheet == 2 ? 2 : s.perSheet == 3 ? 3 : s.perSheet == 4 ? 2 : 3;
                }
                int rows = (s.perSheet + cols - 1) / cols;
                float margin = s.perSheet == 1 ? 0 : 18;
                float cellW = (w - margin * (cols + 1)) / cols;
                float cellH = (h - margin * (rows + 1)) / rows;
                for (int k = 0; k < s.perSheet && at + k < picked.size(); k++) {
                    Image img = k == 0 ? img0 : v.renderPage(picked.get(at + k).intValue(), RASTER);
                    float iw = img.getWidth();
                    float ih = img.getHeight();
                    float fit = Math.min(cellW / iw, cellH / ih) * s.scale / 100f;
                    float dw = iw * fit;
                    float dh = ih * fit;
                    int c = k % cols;
                    int r = k / cols;
                    float x = margin + c * (cellW + margin) + (cellW - dw) / 2;
                    float y = margin + r * (cellH + margin) + (cellH - dh) / 2;
                    page.getCanvas().drawImage(PdfImage.create(img.getRGB(), img.getWidth(), img.getHeight()),
                            x, y, dw, dh);
                }
            }
        }
        return out.toByteArray();
    }
}
