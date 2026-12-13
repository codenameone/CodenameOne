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
package com.codenameone.office;

import com.codename1.presentation.Presentation;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codenameone.office.edit.SlideExportDialog;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.OfficeScreensTest;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote's File > Export To on a deck: one dialog with a tab per format, opened on the tab
/// the menu named, whose choices shape what Next writes.
@CodenameOneTest
public class SlideExportDialogTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static void tap(String name) {
        Component c = UserInput.byName(name);
        assertNotNull(c, name + " is shown: " + UserInput.shown());
        int[] at = UserInput.centre(c);
        UserInput.click(at[0], at[1]);
        UserInput.settle();
    }

    @Test
    public void exportToOpensTheDialogOnTheNamedTab() throws Exception {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(PartKind.DECK, "Export deck")));
        UserInput.settle();
        Form deck = Display.getInstance().getCurrent();
        AppMenus menus = AppMenus.of(deck);
        assertTrue(menus.paths().contains("File/Export To/Movie..."), "a deck exports a movie");
        assertTrue(menus.invoke("File/Export To/PDF..."));
        UserInput.settle();
        assertNotNull(UserInput.byName("exportNext"), "Export To opens the export dialog: " + UserInput.shown());
        assertTrue(UserInput.byName("exportPdfNotes") != null, "on the PDF tab with its choices");
        tap("exportCancel");
        UserInput.settle();
        assertTrue(UserInput.byName("exportNext") == null, "Cancel closes it");
    }

    @Test
    public void theChoicesShapeTheExport() throws Exception {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(PartKind.DECK, "Export choices")));
        UserInput.settle();
        Presentation p = new Presentation(960, 540,
                java.util.Collections.singletonList(new com.codename1.presentation.Slide("s1")), null, null, 2, null);
        final List<String> saved = new ArrayList<String>();
        final List<byte[]> data = new ArrayList<byte[]>();
        SlideExportDialog.Handler h = new SlideExportDialog.Handler() {
            @Override
            public void save(String ext, byte[] bytes) {
                saved.add(ext);
                data.add(bytes);
            }

            @Override
            public void plain(String ext) {
                saved.add("plain " + ext);
            }
        };
        UserInput.onEdt(() -> SlideExportDialog.show(p, "images", h));
        UserInput.settle();
        assertNotNull(UserInput.byName("exportImageFormatJPEG"), "the Images tab opens with its formats");
        tap("exportImageFormatJPEG");
        tap("exportNext");
        UserInput.settle();
        assertEquals("zip", saved.get(0));
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data.get(0)));
        ZipEntry e = z.getNextEntry();
        assertNotNull(e);
        assertTrue(e.getName().endsWith(".jpg"), "JPEG chosen, JPEG written: " + e.getName());

        UserInput.onEdt(() -> SlideExportDialog.show(p, "pdf", h));
        UserInput.settle();
        tap("exportPdfNotes");
        tap("exportNext");
        UserInput.settle();
        assertEquals("pdf", saved.get(1));
        com.codename1.pdf.PdfDocument plain = com.codename1.presentation.SlidePdfExport.toPdf(p);
        String pdf = new String(data.get(1), "ISO-8859-1");
        assertTrue(pdf.startsWith("%PDF-"));
        assertTrue(pdf.contains(" " + Math.round(p.height * 1.6f)), "notes chosen: the page is taller than the slide");
        assertEquals(1, plain.getPageCount());

        UserInput.onEdt(() -> SlideExportDialog.show(p, "odp", h));
        UserInput.settle();
        tap("exportNext");
        UserInput.settle();
        assertEquals("plain odp", saved.get(2), "the PowerPoint tab writes the format the menu named");
    }
}
