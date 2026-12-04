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

import com.codename1.ai.Tool;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetTable;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.script.MacroSigning;
import com.codenameone.office.script.OfficeScripting;
import com.codenameone.office.server.OrgPolicy;
import com.codenameone.office.ui.SheetAppForm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class SheetAppsTest {
    @Test
    public void openingAnAppHooksItsSubmitMacroOnce() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor editor = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        c.set(editor, "S");
        List<Tool> tools = EditorTools.create(c);
        Sheet sheet = ((PartEditors.SheetEditor) editor).getWorkbook().getSheet(0);
        SheetTable table = SheetApps.create(sheet, "Orders: Name text", 0, 0, null);
        table.submitMacro("count.js");
        table.save(sheet.getWorkbook());
        sheet.setCellValue(0, 5, "h");
        final String hook = "office.setCell('F1', office.cell('F1') + 'x');";
        SheetApps.MacroSource source = new SheetApps.MacroSource() {
            @Override
            public String source(String name) {
                return "count.js".equals(name) ? hook : null;
            }

            @Override
            public String signature(String name) {
                return null;
            }
        };
        OfficeScripting scripting = new OfficeScripting(tools);
        SheetAppBuilder.openApp(table, scripting, source);
        SheetAppForm form = SheetAppBuilder.openApp(table, scripting, source);
        form.edit(-1);
        form.getValues().put("Name", "Acme");
        assertTrue(form.submit().isEmpty());
        assertEquals("hx", String.valueOf(sheet.getCellValue(0, 5)));
    }

    @Test
    public void createSheetAppToolFormSubmitAndMacroHook() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor editor = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        c.set(editor, "S");
        List<Tool> tools = EditorTools.create(c);
        Tool create = null;
        for (Tool t : tools) {
            if (t.getName().equals("createSheetApp")) {
                create = t;
            }
        }
        String out = create.invoke("{\"description\":\"Leads: Name text required, Stage choice(New|Won|Lost), "
                + "Value number, Signed boolean\"}");
        assertTrue(out.indexOf("\"table\":\"Leads\"") >= 0, out);
        Sheet sheet = ((PartEditors.SheetEditor) editor).getWorkbook().getSheet(0);
        assertEquals("Stage", sheet.getCellValue(0, 1));
        SheetTable table = SheetTable.load(sheet.getWorkbook()).get(0);
        assertEquals(SheetTable.CHOICE, table.getColumn("Stage").getType());
        assertTrue(table.getColumn("Name").isRequired());

        // a signed-only organization must still run a hook signed by its key
        String[] org = MacroSigning.generateKeyPair();
        OrgPolicy.set(new PolicyDto("Acme", "", "", "", "", "", "open", "", true, "signed", "local",
                "", false, 0, false, "", org[0]));
        String hook = "office.setCell('F1', 'hooked');";
        SheetApps.runMacroOnSubmit(table, new OfficeScripting(tools), "hook.js", hook,
                MacroSigning.sign(org[1], "hook.js", hook));
        SheetAppForm form = new SheetAppForm(table, null, null);
        form.edit(-1);
        form.getValues().put("Stage", "Won");
        assertFalse(form.submit().isEmpty(), "Name is required");
        assertEquals(0, table.getRowCount());
        form.getValues().put("Name", "Acme");
        form.getValues().put("Value", "1200");
        assertTrue(form.submit().isEmpty());
        assertEquals("Acme", sheet.getCellValue(1, 0));
        assertEquals(Double.valueOf(1200), sheet.getCellValue(1, 2));
        assertEquals("hooked", sheet.getCellValue(0, 5));
        assertEquals(1, table.getRowCount());
        OrgPolicy.set(null);
    }
}
