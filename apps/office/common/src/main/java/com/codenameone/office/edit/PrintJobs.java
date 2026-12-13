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

import com.codename1.art.ArtDocument;
import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfImage;
import com.codename1.pdf.PdfPage;
import com.codename1.pdf.PdfPageSize;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlidePdfExport;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.ui.PrintDialog;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// Each editor's side of the shared [PrintDialog]: the options only it has and the PDF it
/// prints. Docs can put its comments in the margin; Slides prints slides, handouts, notes pages
/// or an outline, with or without skipped slides; Sheets fits its pages to the paper; Draw prints
/// at its own size or fitted to the page.
public final class PrintJobs {
    /// Docs: comments and tracked changes in the margin.
    public static final String COMMENTS = "comments";
    /// Slides: what is printed, an index into [#LAYOUTS].
    public static final String LAYOUT = "layout";
    /// Slides: the layouts.
    // package-private: a public array could be changed by any caller
    static final String[] LAYOUTS = {"Slides", "Handouts", "Notes pages", "Outline"};
    /// Slides: skipped slides are printed too.
    public static final String SKIPPED = "skipped";
    /// Sheets and Draw: each page fitted to the paper.
    public static final String FIT = "fit";
    public static final String AREA = "area";
    public static final String GRIDLINES = "gridlines";
    public static final String HEADINGS = "headings";
    // package-private: a public array could be changed by any caller
    static final String[] AREAS = {"Active sheet", "Selection", "Entire workbook"};
    // package-private: a public array could be changed by any caller
    static final String[] FITS = {"Actual size", "Fit to page width", "Fit to page height",
        "Fit sheet on one page"};
    private static final String[] HANDOUTS = {"2", "3", "4", "6", "9"};
    private static final int[] HANDOUT_COUNTS = {2, 3, 4, 6, 9};

    private PrintJobs() {
    }

    /// The print job of an editor.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `watermark`: the organization's stamp, "" for none
    ///
    /// #### Returns
    ///
    /// its job
    public static PrintDialog.Job of(final PartEditor editor, final String watermark) {
        PdfFonts.install();
        if (editor instanceof PartEditors.DocEditor) {
            return new PrintDialog.Job() {
                @Override
                public Component options(PrintDialog.Settings s, Runnable changed) {
                    return PrintDialog.flag("Comments in the margin", COMMENTS, s, changed);
                }

                @Override
                public byte[] pdf(PrintDialog.Settings s) throws IOException {
                    if (s.flag(COMMENTS)) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        com.codename1.wordprocessing.PdfExport.writeWithMarkup(
                                ((PartEditors.DocEditor) editor).getModel().getDocument(), out);
                        return out.toByteArray();
                    }
                    return Imports.export(editor, "pdf", null, watermark);
                }

                @Override
                public PdfDocument document(PrintDialog.Settings s) {
                    if (watermark != null && watermark.length() > 0) {
                        // the stamped copy goes through the export path, which owns the stamp
                        return null;
                    }
                    com.codename1.wordprocessing.Document doc = ((PartEditors.DocEditor) editor).getModel().getDocument();
                    com.codename1.wordprocessing.PdfMeasurer fonts = new com.codename1.wordprocessing.PdfMeasurer();
                    com.codename1.wordprocessing.DocumentLayout layout =
                            new com.codename1.wordprocessing.DocumentLayout(doc, fonts);
                    return s.flag(COMMENTS)
                            ? com.codename1.wordprocessing.PdfExport.toPdfWithMarkup(layout, fonts, doc.comments)
                            : com.codename1.wordprocessing.PdfExport.toPdf(layout, fonts);
                }
            };
        }
        if (editor instanceof PartEditors.DeckEditor) {
            return new PrintDialog.Job() {
                @Override
                public Component options(final PrintDialog.Settings s, final Runnable changed) {
                    final Container c = new Container(BoxLayout.y());
                    final Container handouts = new Container(BoxLayout.y());
                    handouts.add(PrintDialog.choice(HANDOUTS, 2, i -> {
                        s.perSheet = HANDOUT_COUNTS[i];
                        changed.run();
                    }));
                    handouts.setHidden(true);
                    c.add(PrintDialog.choice(LAYOUTS, 0, i -> {
                        s.options.put(LAYOUT, Integer.valueOf(i));
                        // handouts are slides drawn several to a sheet, four unless picked
                        s.perSheet = i == 1 ? 4 : 1;
                        handouts.setHidden(i != 1);
                        c.revalidateLater();
                        changed.run();
                    }));
                    c.add(handouts);
                    c.add(PrintDialog.flag("Include skipped slides", SKIPPED, s, changed));
                    return c;
                }

                @Override
                public byte[] pdf(PrintDialog.Settings s) throws IOException {
                    Presentation p = ((PartEditors.DeckEditor) editor).getModel().getPresentation();
                    Object l = s.options.get(LAYOUT);
                    int layout = l instanceof Integer ? ((Integer) l).intValue() : 0;
                    if (layout == 3) {
                        return outline(p, s.flag(SKIPPED));
                    }
                    return SlidePdfExport.toPdf(p, new SlidePdfExport.Options().includeNotes(layout == 2)
                            .includeSkipped(s.flag(SKIPPED))).toByteArray();
                }

                @Override
                public PdfDocument document(PrintDialog.Settings s) {
                    Presentation p = ((PartEditors.DeckEditor) editor).getModel().getPresentation();
                    Object l = s.options.get(LAYOUT);
                    int layout = l instanceof Integer ? ((Integer) l).intValue() : 0;
                    if (layout == 3) {
                        return outlineDocument(p, s.flag(SKIPPED));
                    }
                    return SlidePdfExport.toPdf(p, new SlidePdfExport.Options().includeNotes(layout == 2)
                            .includeSkipped(s.flag(SKIPPED)));
                }
            };
        }
        if (editor instanceof PartEditors.SheetEditor) {
            return new PrintDialog.Job() {
                @Override
                public Component options(final PrintDialog.Settings s, final Runnable changed) {
                    final Container c = new Container(BoxLayout.y());
                    c.add(PrintDialog.choice(AREAS, 0, i -> {
                        s.options.put(AREA, Integer.valueOf(i));
                        changed.run();
                    }));
                    c.add(PrintDialog.choice(FITS, 0, i -> {
                        s.options.put(FIT, Integer.valueOf(i));
                        changed.run();
                    }));
                    c.add(PrintDialog.flag("Gridlines", GRIDLINES, s, changed));
                    c.add(PrintDialog.flag("Row and column headings", HEADINGS, s, changed));
                    return c;
                }

                @Override
                public byte[] pdf(PrintDialog.Settings s) throws IOException {
                    return document(s).toByteArray();
                }

                @Override
                public PdfDocument document(PrintDialog.Settings s) {
                    return sheetDocument((PartEditors.SheetEditor) editor, s);
                }
            };
        }
        return new PrintDialog.Job() {
            @Override
            public Component options(PrintDialog.Settings s, Runnable changed) {
                s.options.put(FIT, Boolean.TRUE);
                return PrintDialog.flag("Fit to page", FIT, s, changed);
            }

            @Override
            public byte[] pdf(PrintDialog.Settings s) throws IOException {
                return drawing(((PartEditors.DrawingEditor) editor), s.flag(FIT));
            }
        };
    }

    // the workbook laid out on the dialog's paper with its sheet options, as vectors
    static PdfDocument sheetDocument(PartEditors.SheetEditor editor, PrintDialog.Settings s) {
        PdfPageSize size = PrintDialog.paperSize(s, PdfPageSize.A4);
        com.codename1.spreadsheet.SheetPdfExport.Options o = new com.codename1.spreadsheet.SheetPdfExport.Options()
                .size(size).gridlines(s.flag(GRIDLINES)).headings(s.flag(HEADINGS));
        int area = index(s.options.get(AREA));
        if (area != 2) {
            o.sheet(editor.getSheetIndex());
        }
        if (area == 1) {
            int[] r = SheetData.selection(editor.getGrid());
            if (r.length >= 4) {
                o.printArea(r[0], r[1], r[2], r[3]);
            }
        }
        int fit = index(s.options.get(FIT));
        o.fitTo(fit == 1 || fit == 3 ? 1 : 0, fit == 2 || fit == 3 ? 1 : 0);
        return com.codename1.spreadsheet.SheetPdfExport.toPdf(editor.getWorkbook(), o);
    }

    private static int index(Object o) {
        return o instanceof Integer ? ((Integer) o).intValue() : 0;
    }

    // the drawing on one page: fitted to a Letter page, or at its own size in points
    static byte[] drawing(PartEditors.DrawingEditor editor, boolean fit) throws IOException {
        ArtDocument doc = editor.getModel().getDocument();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        editor.getEditor().exportPng(png, 2);
        PdfDocument pdf = new PdfDocument();
        float dw = (float) doc.getWidth();
        float dh = (float) doc.getHeight();
        float w = fit ? (dw > dh ? PdfPageSize.LETTER.getHeight() : PdfPageSize.LETTER.getWidth()) : dw;
        float h = fit ? (dw > dh ? PdfPageSize.LETTER.getWidth() : PdfPageSize.LETTER.getHeight()) : dh;
        PdfPage page = pdf.addPage(w, h);
        float margin = fit ? 36 : 0;
        float k = Math.min((w - 2 * margin) / dw, (h - 2 * margin) / dh);
        page.getCanvas().drawImage(PdfImage.create(png.toByteArray()), (w - dw * k) / 2, (h - dh * k) / 2,
                dw * k, dh * k);
        return pdf.toByteArray();
    }

    // each slide's title and text, as Keynote's outline view prints it
    static byte[] outline(Presentation p, boolean skipped) throws IOException {
        return outlineDocument(p, skipped).toByteArray();
    }

    static PdfDocument outlineDocument(Presentation p, boolean skipped) {
        PdfDocument pdf = new PdfDocument();
        PdfPageSize size = PdfPageSize.LETTER;
        PdfPage page = pdf.addPage(size);
        float y = 54;
        int n = 0;
        for (Slide s : p.getSlides()) {
            n++;
            if (s.hidden && !skipped) {
                continue;
            }
            String title = s.title();
            String text = s.plainText();
            if (y > size.getHeight() - 90) {
                page = pdf.addPage(size);
                y = 54;
            }
            PdfCanvas c = page.getCanvas();
            c.setFont(PdfFont.HELVETICA_BOLD, 13);
            com.codename1.wordprocessing.PdfMeasurer.drawText(c, PdfFont.HELVETICA_BOLD, 13,
                    n + ". " + (title == null || title.length() == 0 ? "Untitled" : title), 54, y);
            y += 20;
            c.setFont(PdfFont.HELVETICA, 10);
            int i = 0;
            while (text != null && i < text.length()) {
                int end = text.indexOf('\n', i);
                if (end < 0) {
                    end = text.length();
                }
                String line = text.substring(i, end).trim();
                i = end + 1;
                if (line.length() == 0 || line.equals(title)) {
                    continue;
                }
                if (y > size.getHeight() - 54) {
                    page = pdf.addPage(size);
                    c = page.getCanvas();
                    c.setFont(PdfFont.HELVETICA, 10);
                    y = 54;
                }
                com.codename1.wordprocessing.PdfMeasurer.drawText(c, PdfFont.HELVETICA, 10,
                        line.length() > 110 ? line.substring(0, 110) : line, 72, y);
                y += 14;
            }
            y += 10;
        }
        return pdf;
    }
}
