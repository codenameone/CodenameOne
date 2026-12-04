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
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.script.MacroGuidelines;
import com.codenameone.office.script.OfficeScripting;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Legacy macro migration: listing, reading, risk scanning and converting to a disabled draft,
/// with nothing of the legacy code ever run.
@CodenameOneTest
public class LegacyMacroToolsTest {
    private static final String BASIC = "Sub Main\n"
            + "  ' Shell \"only a comment\"\n"
            + "  Shell \"cmd.exe /c del x\"\n"
            + "  Set o = CreateObject(\"WScript.Shell\")\n"
            + "  s = Chr(99) & Chr(109) & Chr(100) & Chr(46)\n"
            + "  Open \"c:\\x.txt\" For Output As #1\n"
            + "  Kill \"c:\\y.txt\"\n"
            + "End Sub\n"
            + "Sub Workbook_Open()\nEnd Sub\n"
            + "Private Declare PtrSafe Function GetTickCount Lib \"kernel32\" () As Long\n";

    private static Tool tool(List<Tool> l, String name) {
        for (Tool t : l) {
            if (t.getName().equals(name)) {
                return t;
            }
        }
        throw new AssertionError(name);
    }

    private static String odsWithBasic() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<script:module xmlns:script="
                + "\"http://openoffice.org/2000/script\" script:name=\"Module1\" script:language=\"StarBasic\">"
                + BASIC.replace("&", "&amp;").replace("\"", "&quot;") + "</script:module>";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        z.putNextEntry(new ZipEntry("mimetype"));
        z.write("application/vnd.oasis.opendocument.spreadsheet".getBytes(StandardCharsets.UTF_8));
        z.putNextEntry(new ZipEntry("Basic/Standard/Module1.xml"));
        z.write(xml.getBytes(StandardCharsets.UTF_8));
        z.close();
        File f = File.createTempFile("mc80-legacy", ".ods");
        f.deleteOnExit();
        Files.write(f.toPath(), bo.toByteArray());
        return f.toURI().toString();
    }

    private static boolean has(List<LegacyMacroTools.Finding> f, String rule, int line) {
        for (LegacyMacroTools.Finding x : f) {
            if (x.rule.equals(rule) && x.line == line) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void theScanFindsWhatMakesAMacroDangerous() {
        List<LegacyMacroTools.Finding> f = LegacyMacroTools.analyze(BASIC);
        assertFalse(has(f, "shell", 2), "a comment is not code");
        assertTrue(has(f, "shell", 3));
        assertTrue(has(f, "object", 4));
        assertTrue(has(f, "obfuscation", 5));
        assertTrue(has(f, "file", 6));
        assertTrue(has(f, "file", 7));
        assertTrue(has(f, "autoexec", 9));
        assertTrue(has(f, "native", 11));
        assertTrue(LegacyMacroTools.analyze("Sub Shellfish()\nEnd Sub\n").isEmpty(), "whole words only");
    }

    @Test
    public void theLegacyViewListsModulesAndMarksRisks() throws Exception {
        String path = odsWithBasic();
        assertEquals(java.util.Collections.singletonList("Module1"), LegacyMacroView.moduleNames(path));
        boolean shell = false;
        for (com.codename1.ui.CodeDiagnostic d : LegacyMacroView.markers(BASIC)) {
            shell |= d.getLine() == 3 && d.getMessage().startsWith("shell");
        }
        assertTrue(shell);
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Book");
        assertEquals(0, LegacyMacroView.draft(file, "Module1").length);
        file.putMacro(LegacyMacroTools.draftName("Module1", true), "print(1)");
        assertEquals("print(1)", LegacyMacroView.draft(file, "Module1")[1]);
    }

    @Test
    public void theToolsReadTheOpenDocumentWhenGivenNoPath() throws Exception {
        byte[] bytes = Files.readAllBytes(new File(new java.net.URI(odsWithBasic())).toPath());
        EditorTools.Current c = new EditorTools.Current();
        c.setFile(new OfficeFile(PartKind.SHEET, "Book"));
        List<Tool> l = EditorTools.create(c);
        assertTrue(tool(l, "listLegacyMacros").invoke("{}").contains("error"), "nothing open was read from a file");
        c.setSource(bytes);
        String list = tool(l, "listLegacyMacros").invoke("{}");
        assertTrue(list.contains("\"name\":\"Module1\""), list);
        assertTrue(tool(l, "readLegacyMacro").invoke("{\"module\":\"Module1\"}").contains("GetTickCount"));
        assertTrue(tool(l, "analyzeMacroRisk").invoke("{\"module\":\"Module1\"}").contains("\"rule\":\"shell\""));
    }

    @Test
    public void listsReadsAndConvertsToADisabledDraft() throws Exception {
        String path = odsWithBasic();
        EditorTools.Current c = new EditorTools.Current();
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Book");
        c.setFile(file);
        List<Tool> l = EditorTools.create(c);
        String args = "{\"path\":\"" + EditorTools.esc(path) + "\",\"module\":\"Module1\"";
        String list = tool(l, "listLegacyMacros").invoke(args + "}");
        assertTrue(list.contains("\"name\":\"Module1\"") && list.contains("StarBasic"), list);
        assertTrue(tool(l, "readLegacyMacro").invoke(args + "}").contains("GetTickCount"));
        assertTrue(tool(l, "analyzeMacroRisk").invoke(args + "}").contains("\"rule\":\"autoexec\""));
        String brief = tool(l, "convertMacro").invoke(args + ",\"language\":\"python\"}");
        assertTrue(brief.contains("No dynamic code") && brief.contains("office.setCell") && brief.contains("notConverted"),
                brief);
        assertTrue(file.getMacros().isEmpty(), "asking for the brief saves nothing");
        String saved = tool(l, "convertMacro").invoke(args + ",\"language\":\"python\",\"draft\":\"print(1)\"}");
        assertTrue(saved.contains("\"disabled\":true"), saved);
        String draft = file.getMacros().get("Module1_converted.py");
        assertTrue(MacroGuidelines.isDisabled(draft), draft);
        OfficeScripting s = new OfficeScripting(l);
        String out = s.run("Module1_converted.py", draft);
        assertFalse(out.startsWith("1"), out);
        assertTrue(out.contains("awaiting review"), out);
        assertEquals("1\n", s.run("ok.py", "print(1)"));
        assertTrue(tool(l, "listLegacyMacros").invoke("{\"path\":\"/no/such/file.xlsm\"}").contains("error"));
    }
}
