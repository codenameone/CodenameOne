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
package com.codenameone.office.search;

import com.codename1.search.SearchDocument;
import com.codename1.search.SearchHit;
import com.codename1.search.SearchIndex;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@CodenameOneTest
class LocalSearchTest {
    private static OfficeFile sheetFile(String title, String cell) throws Exception {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Budget");
        s.setCellValue(1, 2, cell);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out, Workbook.Format.XLSX);
        OfficeFile f = new OfficeFile(PartKind.SHEET, title);
        f.setPartData(f.getRoot().getId(), out.toByteArray());
        return f;
    }

    /// A save must never wait on the keychain: with a key source that does not return (a
    /// macOS keychain prompt nobody answers), updating the index on the EDT returns at once,
    /// the EDT keeps serving calls, and the change lands once the key arrives.
    @Test
    void aKeychainThatNeverAnswersNeverBlocksTheEdt() throws Exception {
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        final LocalSearch ls = new LocalSearch();
        ls.setKeySource(() -> {
            try {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
        final OfficeFile f = sheetFile("Costs", "Office rent");
        final boolean[] saved = new boolean[1];
        try {
            com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
                ls.update("f1", f);
                ls.remove("gone");
                saved[0] = true;
            }, 5000);
            org.junit.jupiter.api.Assertions.assertTrue(saved[0], "the save waited on the keychain");
            final boolean[] responsive = new boolean[1];
            com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> responsive[0] = true, 5000);
            org.junit.jupiter.api.Assertions.assertTrue(responsive[0], "the EDT is blocked");
        } finally {
            release.countDown();
        }
        final int[] found = new int[1];
        long deadline = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < deadline) {
            com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> found[0] = ls.search("rent", 5).size());
            if (found[0] == 1) {
                break;
            }
            Thread.sleep(20);
        }
        assertEquals(1, found[0]);
    }

    @Test
    void sheetCellsAreFoundWithTheirAddress() throws Exception {
        LocalSearch ls = new LocalSearch();
        ls.use(new SearchIndex(), null);
        ls.update("f1", sheetFile("Costs", "Office rent"));
        List<SearchHit> hits = ls.search("rent", 5);
        assertEquals(1, hits.size());
        assertEquals("Budget!C2", hits.get(0).getLocation());
        assertEquals("f1", ls.search("budget", 5).get(0).getDocumentId());
        ls.update("f1", sheetFile("Costs", "Travel"));
        assertEquals(0, ls.search("rent", 5).size());
        ls.remove("f1");
        assertEquals(0, ls.search("travel", 5).size());
    }

    /// A result shows a passage, which is content shown without the confirmation a
    /// document in privacy mode asks for.
    @Test
    void aDocumentInPrivacyModeIsNotSearchable() throws Exception {
        LocalSearch ls = new LocalSearch();
        ls.use(new SearchIndex(), null);
        OfficeFile f = sheetFile("Costs", "Office rent");
        ls.update("f1", f);
        assertEquals(1, ls.search("rent", 5).size());
        f.setConfirmIdentity(true);
        ls.update("f1", f);
        assertEquals(0, ls.search("rent", 5).size(), "a privacy-mode document is in search results");
    }

    @Test
    void documentParagraphsAreIndexed() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("The quarterly sales report")));
        SearchDocument d = new SearchDocument("d", "Report");
        DocumentText.document(d, new Document(b, null, null, 10));
        SearchIndex ix = new SearchIndex();
        ix.put(d);
        assertEquals(1, ix.search("\"quarterly sales\"", 5).size());
    }

    @Test
    void confidentialPassagesNeverGoToTheCloud() {
        LocalSearch ls = new LocalSearch();
        SearchIndex ix = new SearchIndex();
        SearchDocument secret = new SearchDocument("s", "Secret").add(null, "", "salary numbers");
        secret.setConfidential(true);
        ix.put(secret);
        ix.put(new SearchDocument("p", "Plan").add(null, "", "project numbers"));
        ls.use(ix, null);
        LocalSearch.Model cloud = (prompt, answer) -> answer.done("cloud", null);
        ls.setModels(null, cloud, true);
        assertNull(ls.chooseModel(ix.searchPassages("numbers", null, 0, 5)));
        assertSame(cloud, ls.chooseModel(ix.searchPassages("project", null, 0, 5)));
        ls.setModels(null, cloud, false);
        assertNull(ls.chooseModel(ix.searchPassages("project", null, 0, 5)));
        assertEquals("C", DocumentText.column(2));
        assertEquals("AA", DocumentText.column(26));
    }
}
