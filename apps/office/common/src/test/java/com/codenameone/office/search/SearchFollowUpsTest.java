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

import com.codename1.search.SearchIndex;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codenameone.office.ai.AiSettings;
import com.codenameone.office.ai.DocumentAsk;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.LocalStorageProvider;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Opening a hit at its passage, confidential end-to-end documents, deletes leaving
/// the index, and which model may answer from the files.
@CodenameOneTest
class SearchFollowUpsTest {
    private static OfficeFile sheetFile(String cell) throws Exception {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Budget");
        s.setCellValue(1, 2, cell);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out, Workbook.Format.XLSX);
        OfficeFile f = new OfficeFile(PartKind.SHEET, "Costs");
        f.setPartData(f.getRoot().getId(), out.toByteArray());
        return f;
    }

    @Test
    void locationsLeadBackToThePassage() {
        assertArrayEquals(new int[] {1, 2}, SearchJump.cell("Budget!C2"));
        assertArrayEquals(new int[] {9, 26}, SearchJump.cell("My!Sheet!AA10"));
        assertEquals("Budget", SearchJump.sheet("Budget!C2"));
        assertEquals(0, SearchJump.cell("Budget").length);
        assertNull(SearchJump.sheet("Budget!"));
        assertEquals(2, SearchJump.slide("Slide 3 notes"));
        assertEquals(-1, SearchJump.slide("Drawing"));
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Intro")));
        b.add(new Paragraph("p2", RichText.of("The quarterly sales report")));
        assertEquals("p2", SearchJump.paragraph(new Document(b, null, null, 10), "quarterly sales").id);
    }

    @Test
    void endToEndDocumentsAreConfidential() throws Exception {
        LocalSearch ls = new LocalSearch();
        ls.use(new SearchIndex(), null);
        ls.update("e2ee", sheetFile("Office rent"), true);
        ls.update("plain", sheetFile("Office lease"), false);
        LocalSearch.Model cloud = (prompt, answer) -> answer.done("cloud", null);
        ls.setModels(null, cloud, true);
        assertTrue(ls.search("rent", 5).get(0).isConfidential());
        assertFalse(ls.search("lease", 5).get(0).isConfidential());
    }

    @Test
    void deletingAFileRemovesItFromTheIndex() throws Exception {
        LocalSearch.get().use(new SearchIndex(), null);
        LocalStorageProvider p = new LocalStorageProvider();
        String id = p.save(null, "Doomed", new byte[] {1});
        LocalSearch.get().update(id, sheetFile("Unique zebra"));
        assertEquals(1, LocalSearch.get().search("zebra", 5).size());
        p.delete(id);
        assertEquals(0, LocalSearch.get().search("zebra", 5).size());
    }

    @Test
    void onlyOnDeviceModelsAreLocal() {
        assertTrue(DocumentAsk.isLocal(AiSettings.SYSTEM));
        assertTrue(DocumentAsk.isLocal(AiSettings.DOWNLOADED));
        assertFalse(DocumentAsk.isLocal(AiSettings.ENDPOINT));
        LocalSearch ls = new LocalSearch();
        LocalSearch.Model local = (prompt, answer) -> answer.done("local", null);
        ls.setModels(local, null, false);
        assertSame(local, ls.chooseModel(new ArrayList<com.codename1.search.SearchHit>()));
    }
}
