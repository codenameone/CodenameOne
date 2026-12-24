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
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.PictureFormat;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/// Crop, border, transparency, corrections, color, effects and picture styles change the
/// picture's format.
@CodenameOneTest
public class DocPictureLookTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static PictureFormat look(DocumentModel m) {
        Paragraph p = (Paragraph) m.getBlock(0);
        for (int i = 0; i < p.text.length(); i++) {
            if (p.text.objectAt(i) instanceof Picture) {
                return ((Picture) p.text.objectAt(i)).format;
            }
        }
        throw new AssertionError("no picture");
    }

    @Test
    public void commandsFormatThePicture() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            Paragraph p = (Paragraph) m.getBlock(0);
            m.insertObject(new TextPosition(p.id, 0), Picture.linked(m.newId('i'),
                    "https://example.com/a.png", 40, 30, null));
            Assertions.assertNull(d.set.run("picture.crop", "10 5 20 0"));
            Assertions.assertNull(d.set.run("picture.border", "#ff0000 2"));
            Assertions.assertNull(d.set.run("picture.transparency", "30"));
            Assertions.assertNull(d.set.run("picture.corrections", "20 -10"));
            Assertions.assertNull(d.set.run("picture.color", "grayscale"));
            Assertions.assertNull(d.set.run("picture.effects", "shadow"));
            PictureFormat f = look(m);
            Assertions.assertEquals(PictureFormat.NONE.withCrop(10, 5, 20, 0).withBorder(0xff0000, 2)
                    .withTransparency(30).withCorrections(20, -10).withGrayscale(true).withShadow(true), f);
            Assertions.assertNull(d.set.run("picture.size", "80"));
            Assertions.assertEquals(f, look(m), "resizing keeps the format");
            Assertions.assertNull(d.set.run("picture.style", "simple frame"));
            Assertions.assertEquals(0, look(m).borderColor);
            Assertions.assertFalse(look(m).shadow);
            Assertions.assertNotNull(d.set.run("picture.style", "sparkly"));
            Assertions.assertNotNull(d.set.run("picture.crop", "95"));
            Assertions.assertNotNull(d.set.run("picture.border", "red"));
        });
    }
}
