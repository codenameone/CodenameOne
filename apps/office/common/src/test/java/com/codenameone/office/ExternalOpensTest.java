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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.edit.Imports;
import com.codenameone.office.model.OfficeFile;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A document opened from Finder reaches the app as a file URL, through the launch
/// argument (cold) or the URL callback (warm), and opens once.
@CodenameOneTest
public class ExternalOpensTest {
    // a space, the Hebrew letter tet, a digit, brackets and a plus
    private static final String NAME = "notes " + (char) 0x5d8 + "4 (2)+x.csv";
    private static final String ESCAPED = "notes%20%D7%984%20(2)+x.csv";

    @Test
    public void launchAndCallbackOpenTheFileOnce() throws Exception {
        File dir = new File("target/external-opens").getAbsoluteFile();
        dir.mkdirs();
        File f = new File(dir, NAME);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write("a,b\n1,2\n".getBytes("UTF-8"));
        }
        String url = "file://" + dir.toURI().getRawPath() + ESCAPED;

        final List<String> opened = new ArrayList<String>();
        ExternalOpens opens = new ExternalOpens(path -> {
            try (java.io.InputStream in = FileSystemStorage.getInstance().openInputStream(path)) {
                OfficeFile file = Imports.read(path, com.codename1.io.Util.readInputStream(in));
                opened.add(path);
                return file == null ? "unread" : null;
            } catch (java.io.IOException e) {
                return e.getMessage();
            }
        });
        // cold: the launch argument waits for the file list, then opens
        opens.launch(url);
        assertTrue(opened.isEmpty());
        opens.ready();
        assertEquals(1, opened.size());
        assertTrue(opened.get(0).endsWith("/" + NAME), opened.get(0));
        // the cold launch's replay through the callback does not open it twice
        assertTrue(opens.deliver(url));
        assertEquals(1, opened.size());
        // warm: opened again from Finder, it opens again
        assertTrue(opens.deliver(url));
        assertEquals(2, opened.size());
        assertFalse(opens.deliver("https://example.com/a.docx"));
        assertEquals(2, opened.size());
    }

    @Test
    public void filePathsAreDecoded() {
        assertEquals("file:///a b/c+d.docx", ExternalOpens.toPath("file:///a%20b/c+d.docx"));
        assertEquals("file:///x.md", ExternalOpens.toPath("file://localhost/x.md"));
        assertEquals("file:///x.md", ExternalOpens.toPath("file:/x.md"));
        assertNull(ExternalOpens.toPath("myapp://open"));
        assertNull(ExternalOpens.toPath(null));
    }

    // A Numbers spreadsheet could not be chosen in the Open dialog, so nothing said what to do
    // with one; it can be chosen, and opening it says how to export it from Numbers.
    @Test
    public void aNumbersSpreadsheetCanBeChosenAndSaysHowToOpenIt() throws Exception {
        boolean offered = false;
        for (String e : Imports.openFilters()[0].getExtensions()) {
            offered |= "numbers".equals(e);
        }
        assertTrue(offered, "the Open dialog offers .numbers");
        String message = null;
        try {
            Imports.read("Budget.numbers", new byte[]{'P', 'K', 3, 4, 0, 0, 0, 0});
        } catch (java.io.IOException e) {
            message = e.getMessage();
        }
        assertTrue(message != null && message.contains("Export To"), "says how to open it: " + message);
    }
}
