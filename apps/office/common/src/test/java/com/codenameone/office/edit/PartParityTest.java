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

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Holds the spreadsheet and presentation editors to their command catalogs the way
/// [DocCommandsTest] holds the document to the word processor's: every catalog row is
/// registered (`yes`), refused with a reason (`n/a: why`) or still owed (`todo`); every command
/// the editor registers is in its catalog, so nothing grows untracked; and the owed rows can
/// only go down.
@CodenameOneTest
public class PartParityTest {
    /// The most `todo` rows each catalog may hold; lower them as rows are implemented.
    static final int SHEET_TODO_CEILING = 61;
    static final int DECK_TODO_CEILING = 62;

    @Test
    public void theSheetCatalogIsAccountedFor() throws Throwable {
        DocCommandsTest.onEdt(() -> check(PartKind.SHEET, "/sheet-parity.txt", SHEET_TODO_CEILING));
    }

    @Test
    public void theDeckCatalogIsAccountedFor() throws Throwable {
        DocCommandsTest.onEdt(() -> check(PartKind.DECK, "/deck-parity.txt", DECK_TODO_CEILING));
    }

    private static void check(PartKind kind, String catalog, int ceiling) throws Exception {
        PartEditor editor = PartEditors.open(kind, kind.empty());
        ToolStrips s = new ToolStrips(editor);
        s.build(() -> { }, () -> { }, k -> { });
        CommandSet set = s.getCommands();
        assertNotNull(set, kind + " has commands");
        com.codenameone.office.commands.HostCommands.register(set, kind, new RecordingHost(new ArrayList<String>()));
        Map<String, String> table = read(catalog);
        List<String> wrong = new ArrayList<String>();
        int todo = 0;
        int yes = 0;
        for (Map.Entry<String, String> e : table.entrySet()) {
            boolean registered = set.get(e.getKey()) != null;
            String v = e.getValue();
            if ("yes".equals(v)) {
                yes++;
                if (!registered) {
                    wrong.add(e.getKey() + " is marked yes but not registered");
                }
            } else if (v.startsWith("n/a: ") && v.length() > 8) {
                if (registered) {
                    wrong.add(e.getKey() + " is registered but marked n/a");
                }
            } else if ("todo".equals(v)) {
                todo++;
                if (registered) {
                    wrong.add(e.getKey() + " is registered; mark it yes");
                }
            } else {
                wrong.add(e.getKey() + ": unknown status " + v);
            }
        }
        for (OfficeCommand c : set.all()) {
            if (!table.containsKey(c.getId())) {
                wrong.add(c.getId() + " is registered but not in " + catalog);
            }
        }
        System.out.println(kind + " parity: " + yes + " yes, " + todo + " todo of " + table.size());
        if (!wrong.isEmpty()) {
            fail(String.join("\n", wrong));
        }
        assertTrue(todo <= ceiling, todo + " rows are still todo; the ceiling is " + ceiling);
    }

    private static Map<String, String> read(String name) throws Exception {
        Map<String, String> out = new LinkedHashMap<String, String>();
        InputStream in = PartParityTest.class.getResourceAsStream(name);
        assertNotNull(in, name);
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                int tab = line.indexOf('\t');
                out.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } finally {
            r.close();
        }
        return out;
    }
}
