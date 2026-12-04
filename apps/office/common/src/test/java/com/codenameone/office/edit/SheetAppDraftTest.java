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

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetTable;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.PartKind;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The app builder: a selected range's inferred columns, edited, saved as a definition.
@CodenameOneTest
public class SheetAppDraftTest {
    @Test
    public void builderEditsInferredColumnsRolesViewAndMacro() throws Exception {
        PartEditor editor = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        Sheet sheet = ((PartEditors.SheetEditor) editor).getWorkbook().getSheet(0);
        sheet.setCellValue(0, 0, "Name");
        sheet.setCellValue(0, 1, "Qty");
        sheet.setCellValue(0, 2, "Owner");
        sheet.setCellValue(1, 0, "Pens");
        sheet.setCellValue(1, 1, Double.valueOf(3));
        sheet.setCellValue(1, 2, "ann");
        sheet.setCellValue(2, 0, "Ink");
        sheet.setCellValue(2, 1, Double.valueOf(5));
        sheet.setCellValue(2, 2, "bob");

        SheetAppDraft d = SheetAppDraft.infer(sheet, "Stock app!", 0, 0, 2, 2);
        assertEquals("Stockapp", d.getName());
        assertEquals(3, d.getFields().size());
        assertEquals(SheetTable.NUMBER, d.getFields().get(1).getType());

        SheetAppDraft.Field name = d.getFields().get(0);
        name.setType(SheetTable.CHOICE);
        name.setChoices("Pens|Ink, Paper");
        name.setRequired(true);
        d.getFields().get(1).setMinimum("0");
        d.getFields().get(1).setMaximum("100");
        SheetAppDraft.RoleSpec staff = d.addRole("Staff");
        staff.setView(SheetAppBuilder.columnList(d, "name, qty, nope"));
        staff.setEdit(Arrays.asList("Qty"));
        staff.setOwner("Owner");
        d.setDefaultView("list");
        d.setSubmitMacro("notify.js");
        d.save(sheet.getWorkbook());

        List<SheetTable> all = SheetTable.load(sheet.getWorkbook());
        assertEquals(1, all.size());
        SheetTable t = all.get(0);
        assertEquals("Stockapp", t.getName());
        assertEquals(SheetTable.CHOICE, t.getColumn("Name").getType());
        assertEquals(Arrays.asList("Pens", "Ink", "Paper"), t.getColumn("Name").getChoices());
        assertTrue(t.getColumn("Name").isRequired());
        assertEquals(Double.valueOf(100), t.getColumn("Qty").getMaximum());
        assertEquals("list", t.getDefaultView());
        assertEquals("notify.js", t.getSubmitMacro());
        SheetTable.Role r = t.getRole("Staff");
        assertEquals("Owner", r.getOwnerColumn());
        assertTrue(r.canView("Name"));
        assertFalse(r.canView("Owner"));
        assertTrue(r.canEdit("Qty"));
        assertFalse(r.canEdit("Name"));
        assertEquals(2, t.getRowCount());
    }

    @Test
    public void pictureColumnsEmbedOnSubmitAndReferencesListKeys() throws Exception {
        PartEditor editor = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        Sheet sheet = ((PartEditors.SheetEditor) editor).getWorkbook().getSheet(0);
        SheetTable customers = SheetApps.create(sheet, "Customers: Code text, City text", 0, 0);
        java.util.Map<String, Object> rec = new java.util.HashMap<String, Object>();
        rec.put("Code", "C1");
        customers.append(rec);
        rec.put("Code", "C2");
        customers.append(rec);
        SheetTable visits = SheetApps.create(sheet, "Visits: Who reference(Customers), Photo image, Sig signature",
                0, 4);
        assertEquals(Arrays.asList("C1", "C2"), com.codenameone.office.ui.SheetAppForm.referenceKeys(visits,
                visits.getColumn("Who")));

        com.codenameone.office.ui.SheetAppForm form = new com.codenameone.office.ui.SheetAppForm(visits, null, null);
        form.edit(-1);
        form.getValues().put("Who", "C2");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        form.setPicture("Sig", png);
        assertTrue(form.submit().isEmpty());
        Object name = sheet.getCellValue(1, 6);
        assertTrue(name instanceof String && ((String) name).length() > 0, "the cell names the picture");
        com.codename1.spreadsheet.SheetPicture pic = null;
        for (com.codename1.spreadsheet.SheetPicture p : sheet.getPictures()) {
            if (p.getRow() == 1 && p.getColumn() == 6) {
                pic = p;
            }
        }
        assertTrue(pic != null, "the signature is embedded on its cell");
        assertEquals(name, pic.getName());
        assertEquals(Arrays.toString(png), Arrays.toString(pic.getData()));
        assertEquals("C2", sheet.getCellValue(1, 4));
    }

    @Test
    public void macroPickerOffersNoneThenTheFilesMacros() {
        String[] c = SheetAppBuilder.macroChoices(Arrays.asList("a.js", "b.js"));
        assertEquals(Arrays.asList(SheetAppBuilder.NO_MACRO, "a.js", "b.js"), Arrays.asList(c));
    }
}
