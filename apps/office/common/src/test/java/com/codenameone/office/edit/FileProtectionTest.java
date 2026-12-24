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
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.FileCrypto;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.model.VersionStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// File > Encrypt with password and version history kept inside the saved file.
@CodenameOneTest
public class FileProtectionTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static void answer(final String... values) {
        final List<String> left = new ArrayList<String>();
        for (String v : values) {
            left.add(v);
        }
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return left.isEmpty() ? null : left.remove(0);
            }

            @Override
            public int choice(String title, String[] labels) {
                return -1;
            }

            @Override
            public void told(String title, String text) {
            }
        });
    }

    @Test
    public void encryptedFileRoundTrips() throws IOException {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Secret");
        byte[] plain = f.toBytes();
        f.setPassword("open sesame");
        byte[] sealed = f.toBytes();
        assertTrue(FileCrypto.isEncrypted(sealed));
        assertFalse(FileCrypto.isEncrypted(plain));
        assertThrows(IOException.class, () -> OfficeFile.read(sealed));
        OfficeFile back = OfficeFile.read(sealed, "open sesame");
        assertEquals("Secret", back.getTitle());
        assertEquals("open sesame", back.getPassword());
        assertArrayEquals(f.getRoot().getData(), back.getRoot().getData());
        answer("open sesame");
        assertEquals("Secret", Imports.unlock(sealed).getTitle());
        back.setPassword("");
        assertFalse(FileCrypto.isEncrypted(back.toBytes()));
    }

    @Test
    public void wrongPasswordIsAClearError() throws IOException {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Secret");
        f.setPassword("right");
        final byte[] sealed = f.toBytes();
        assertThrows(FileCrypto.WrongPasswordException.class, () -> OfficeFile.read(sealed, "wrong"));
        answer("wrong", "also wrong", "still wrong");
        IOException ex = assertThrows(IOException.class, () -> Imports.unlock(sealed));
        assertTrue(ex.getMessage().startsWith("Wrong password"));
        answer();
        assertThrows(IOException.class, () -> Imports.unlock(sealed));
        answer("wrong", "right");
        assertEquals("Secret", Imports.unlock(sealed).getTitle());
        byte[] damaged = sealed.clone();
        damaged[damaged.length / 2] ^= 1;
        assertThrows(FileCrypto.WrongPasswordException.class, () -> OfficeFile.read(damaged, "right"));
    }

    @Test
    public void encryptCommandAsksTheHost() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.set.run("file.encrypt", "pw"));
            assertTrue(d.inserted.contains("protect pw"));
        });
    }

    @Test
    public void versionsSurviveReopening() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficeFile file = new OfficeFile(PartKind.DOCUMENT, "Versions");
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            d.view.putClientProperty(VersionStore.KEY, file);
            Paragraph p = (Paragraph) d.view.getModel().getBlock(0);
            d.view.getModel().replaceParagraph(p.withText(RichText.of("First draft")));
            assertNull(d.set.run("file.versions", "save draft"));
            file.setPassword("pw");
            OfficeFile reopened = OfficeFile.read(file.toBytes(), "pw");
            assertEquals(1, reopened.getVersions().size());
            assertEquals("draft", reopened.getVersions().get(0).name);
            assertTrue(reopened.getVersions().get(0).time > 0);

            DocCommandsTest.Doc d2 = new DocCommandsTest.Doc();
            d2.view.putClientProperty(VersionStore.KEY, reopened);
            assertNull(d2.set.run("file.versions", "restore 1"));
            assertEquals("First draft", ((Paragraph) d2.view.getModel().getBlock(0)).text.plainText());
        });
    }
}
