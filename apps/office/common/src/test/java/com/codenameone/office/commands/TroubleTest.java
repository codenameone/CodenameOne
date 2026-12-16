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

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.storage.CloudException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Failures are told in words a person can act on, never as an exception's own text.
public class TroubleTest {
    /// An upload past the server's cap is refused before it is sent, as a 413 the
    /// dialog explains; sent, it was a connection reset with no reason.
    @Test
    void anOversizedUploadIsExplainedNotReset() {
        StringBuilder big = new StringBuilder(com.codenameone.office.server.ServerStorageProvider.MAX_DATA + 1);
        for (int i = 0; i <= com.codenameone.office.server.ServerStorageProvider.MAX_DATA; i++) {
            big.append('A');
        }
        try {
            com.codenameone.office.server.ServerStorageProvider.fits(big.toString());
            fail("an oversized upload was let through");
        } catch (CloudException expected) {
            assertEquals(413, expected.getStatus());
            assertTrue(Trouble.explain(expected).indexOf("larger than the server accepts") >= 0);
        }
    }

    @Test
    public void aWorkbookOverTheCellLimitIsToldAsTooLargeNotAsCoreText() throws Exception {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Data");
        for (int r = 0; r < 50; r++) {
            for (int c = 0; c < 10; c++) {
                s.setCellValue(r, c, Double.valueOf(r * c));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out, Workbook.Format.XLSX);
        long was = Workbook.getCellLimit();
        Workbook.setCellLimit(100);
        try {
            Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
            fail("the limit did not apply");
        } catch (IOException ex) {
            // core's own wording, which Trouble recognizes; if this fails core changed it
            assertTrue(ex.getMessage().indexOf(Trouble.CELL_LIMIT_TEXT) >= 0, ex.getMessage());
            String told = Trouble.explain(ex);
            assertTrue(told.startsWith("This spreadsheet is too large"), told);
            assertFalse(told.indexOf("setCellLimit") >= 0, told);
        } finally {
            Workbook.setCellLimit(was);
        }
    }

    @Test
    public void theCellLimitIsSizedToTheHeap() {
        // the 50,000 by 30 workbook with formulas counts 4.05 million cells
        assertTrue(PartEditors.cellLimitFor(2048L << 20) > 4100000L);
        assertEquals(1000000L, PartEditors.cellLimitFor(64L << 20));
    }

    @Test
    public void everyKindGetsANextStep() {
        String[] told = {
            Trouble.explain(new CloudException(0, "x")),
            Trouble.explain(new CloudException(401, "x")),
            Trouble.explain(new CloudException(413, "x")),
            Trouble.explain(new CloudException(503, "x")),
            Trouble.explain(new FileNotFoundException("/a/b (No such file or directory)")),
            Trouble.explain(new IOException("java.net.ConnectException: Connection refused")),
            Trouble.explain(new IOException("/Volumes/x: Permission denied")),
            Trouble.explain(new IOException("ZipException: invalid LOC header")),
            Trouble.explain(null),
        };
        for (String t : told) {
            assertTrue(t.indexOf(". ") > 0, "no next step: " + t);
            assertFalse(t.indexOf("Exception") >= 0 || t.indexOf("/a/b") >= 0 || t.indexOf("LOC") >= 0, t);
        }
        assertTrue(told[0].indexOf("connection") >= 0);
        assertTrue(told[2].indexOf("larger than the server accepts") >= 0);
    }

    @Test
    public void theTechnicalTextIsKeptForTheDetails() {
        assertEquals("IOException: boom", Trouble.details(new IOException("boom")));
    }

    /// No dialog, status line or message is built from an exception's own text: each goes
    /// through Trouble. Script and macro diagnostics are exempt; their text is for a programmer.
    @Test
    public void noDialogShowsAnExceptionsText() throws Exception {
        Pattern bad = Pattern.compile("(Dialog\\.show|Ask\\.tell|setText|setSaveStatus|new (Span)?Label)\\([^;]*"
                + "\\b(ex|e|err|error|t)\\.getMessage\\(\\)|return \"Cannot [^\"]*\" \\+ (ex|e)\\.getMessage\\(\\)"
                + "|(ex|e)\\.getMessage\\(\\) == null \\? \"[^\"]*\" : (ex|e)\\.getMessage\\(\\)");
        List<String> found = new ArrayList<String>();
        File root = new File("src/main/java/com/codenameone/office");
        scan(root, bad, found);
        assertTrue(found.isEmpty(), "raw exception text shown: " + found);
    }

    private static void scan(File f, Pattern bad, List<String> found) throws IOException {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            for (int i = 0; kids != null && i < kids.length; i++) {
                scan(kids[i], bad, found);
            }
            return;
        }
        String path = f.getPath().replace('\\', '/');
        if (!path.endsWith(".java") || path.indexOf("/script/") >= 0 || path.indexOf("/ai/AiPanel") >= 0
                || path.endsWith("/commands/Trouble.java")) {
            return;
        }
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Matcher m = bad.matcher(text);
        while (m.find()) {
            found.add(f.getName() + ": " + m.group());
        }
    }
}
