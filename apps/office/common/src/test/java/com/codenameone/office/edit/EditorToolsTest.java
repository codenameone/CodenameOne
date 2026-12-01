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
import com.codenameone.office.model.PartKind;

import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The tools the assistant and MCP clients call, against real editors.
@CodenameOneTest
public class EditorToolsTest {
    private static Tool tool(List<Tool> l, String name) {
        for (Tool t : l) {
            if (t.getName().equals(name)) {
                return t;
            }
        }
        throw new AssertionError(name);
    }

    @Test
    public void sheetToolsWriteAndReadThroughTheModel() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor e = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        c.set(e, "Budget");
        List<Tool> l = EditorTools.create(c);
        tool(l, "sheet_write").invoke("{\"cell\":\"a1\",\"value\":\"2\"}");
        tool(l, "sheet_write").invoke("{\"cell\":\"B1\",\"value\":\"=A1*3\"}");
        String out = tool(l, "sheet_read").invoke("{\"range\":\"A1:B1\"}");
        assertTrue(out.contains("2.0\\t=A1*3"), out);
        assertTrue(e.undo(), "a tool edit is undoable like a user's");
        assertTrue(tool(l, "office_open_file").invoke("{}").contains("\"kind\":\"sheet\""));
    }

    /// An agent opens a file by path the way the Open dialog does, and hears why when it cannot.
    @Test
    public void anAgentOpensAFileByPath() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        final java.util.List<String> asked = new java.util.ArrayList<String>();
        List<Tool> l = EditorTools.create(c, path -> {
            asked.add(path);
            return path.endsWith(".docx") ? null : "not a document";
        });
        assertTrue(tool(l, "office_open_path").invoke("{\"path\":\"/tmp/a.docx\"}").contains("\"opened\":true"));
        assertTrue(tool(l, "office_open_path").invoke("{\"path\":\"/tmp/a.bin\"}").contains("not a document"));
        assertTrue(tool(l, "office_open_path").invoke("{}").contains("path is required"));
        assertEquals(2, asked.size());
        for (Tool t : EditorTools.create(c)) {
            assertFalse("office_open_path".equals(t.getName()), "no opener, no tool");
        }
    }

    /// The menus, the command search and an agent run the same registered commands: the
    /// host's file commands are among them, reached by id.
    @Test
    public void anAgentRunsTheRegisteredCommandsByTheirIds() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor e = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        c.set(e, "Budget");
        com.codenameone.office.commands.CommandSet set = new com.codenameone.office.commands.CommandSet();
        java.util.List<String> log = new java.util.ArrayList<String>();
        com.codenameone.office.commands.HostCommands.register(set, PartKind.SHEET, new RecordingHost(log));
        List<Tool> l = EditorTools.create(c);
        assertTrue(tool(l, "office_list_commands").invoke("{}").contains("No file"), "nothing registered yet");
        c.setCommands(set);
        String listed = tool(l, "office_list_commands").invoke("{}");
        assertTrue(listed.contains("file.exportXlsx\tDownload as Excel workbook\tenabled"), listed);
        assertEquals("Done.", tool(l, "office_run_command").invoke("{\"id\":\"file.save\"}"));
        assertEquals("Done.", tool(l, "office_run_command").invoke("{\"id\":\"file.exportCsv\"}"));
        assertEquals("Done.", tool(l, "office_run_command").invoke("{\"id\":\"file.new\",\"value\":\"presentation\"}"));
        assertEquals("[save, export csv, new DECK]", log.toString());
        assertTrue(tool(l, "office_run_command").invoke("{\"id\":\"file.nope\"}").startsWith("No command"));
    }

    @Test
    public void documentAppendAddsParagraphs() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor e = PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
        c.set(e, "Notes");
        List<Tool> l = EditorTools.create(c);
        assertEquals("{\"paragraphs\":2}", tool(l, "document_append").invoke("{\"text\":\"one\\ntwo\"}"));
        String md = tool(l, "document_read").invoke("{}");
        assertTrue(md.contains("one") && md.contains("two"), md);
        assertThrows(Exception.class, () -> tool(l, "sheet_read").invoke("{\"range\":\"A1\"}"));
    }

    @Test
    public void rangesParse() throws Exception {
        int[] r = EditorTools.range("c5:a1");
        assertEquals(0, r[0]);
        assertEquals(0, r[1]);
        assertEquals(4, r[2]);
        assertEquals(2, r[3]);
    }
}
