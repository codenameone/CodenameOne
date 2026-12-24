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
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/// Change picture, compress, remove background and the alt text pane change the picture.
@CodenameOneTest
public class DocPictureToolsTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static Picture first(DocumentModel m) {
        Paragraph p = (Paragraph) m.getBlock(0);
        for (int i = 0; i < p.text.length(); i++) {
            if (p.text.objectAt(i) instanceof Picture) {
                return (Picture) p.text.objectAt(i);
            }
        }
        throw new AssertionError("no picture");
    }

    private static byte[] png(int w, int h) throws Exception {
        int[] rgb = new int[w * h];
        for (int i = 0; i < rgb.length; i++) {
            int x = i % w;
            int y = i / w;
            boolean middle = x > w / 4 && x < w * 3 / 4 && y > h / 4 && y < h * 3 / 4;
            rgb[i] = middle ? 0xff2040c0 : 0xffffffff;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(Image.createImage(rgb, w, h), out, ImageIO.FORMAT_PNG, 1);
        return out.toByteArray();
    }

    @Test
    public void autoCorrectFixesWordsAndCapitalisesAsYouType() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            Assertions.assertNull(d.set.run("tools.autocorrect", "wrk=work"));
            Assertions.assertNull(d.set.run("tools.autocorrect", "teh=the"));
            Assertions.assertNull(d.set.run("tools.autocorrect", "capitalize on"));
            Paragraph p = (Paragraph) m.getBlock(0);
            m.replaceParagraph(p.withText(com.codename1.wordprocessing.RichText.of("")));
            d.view.setCaret(new TextPosition(p.id, 0));
            String typed = "teh wrk is done. next ";
            for (int i = 0; i < typed.length(); i++) {
                d.view.typeText(typed.substring(i, i + 1));
            }
            Assertions.assertEquals("The work is done. Next ", ((Paragraph) m.getBlock(0)).text.plainText());
            Assertions.assertNull(d.set.run("tools.autocorrect", "-wrk"));
            Assertions.assertFalse(AutoCorrect.list().containsKey("wrk"));
            Assertions.assertNotNull(d.set.run("tools.autocorrect", "nothing"));
        });
    }

    @Test
    public void floodFillClearsOnlyTheBorderRegion() {
        int[] rgb = {-1, -1, -1, -1, 0xff000000, -1, -1, -1, -1};
        Assertions.assertEquals(8, DocPictureTools.clearBackground(rgb, 3, 3, 10));
        Assertions.assertEquals(0xff000000, rgb[4]);
        Assertions.assertEquals(0x00ffffff, rgb[0]);
    }

    @Test
    public void commandsRewriteThePicture() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            Paragraph p = (Paragraph) m.getBlock(0);
            m.insertObject(new TextPosition(p.id, 0), new Picture(m.newId('i'), png(40, 40), "image/png",
                    20, 20, "old"));
            Assertions.assertNull(d.set.run("picture.removeBackground", "16"));
            Picture q = first(m);
            Assertions.assertEquals("image/png", q.mimeType);
            byte[] d1 = q.data();
            int[] px = Image.createImage(d1, 0, d1.length).getRGB();
            Assertions.assertEquals(0, px[0] >>> 24, "the corner is transparent");
            Assertions.assertEquals(0xff, px[20 * 40 + 20] >>> 24, "the middle stays");
            Assertions.assertNull(d.set.run("picture.compress", "50 72"));
            q = first(m);
            Assertions.assertEquals("image/jpeg", q.mimeType);
            byte[] d2 = q.data();
            Assertions.assertEquals(20, Image.createImage(d2, 0, d2.length).getWidth(), "downscaled to 72 DPI");
            Assertions.assertEquals(20f, q.width, 0.01f);

            String path = FileSystemStorage.getInstance().getAppHomePath() + "last-change.png";
            OutputStream os = FileSystemStorage.getInstance().openOutputStream(path);
            os.write(png(8, 8));
            os.close();
            Assertions.assertNull(d.set.run("picture.change", path));
            q = first(m);
            Assertions.assertEquals("image/png", q.mimeType);
            Assertions.assertEquals(20f, q.width, 0.01f);
            Assertions.assertEquals("old", q.description);
            FileSystemStorage.getInstance().delete(path);

            Assertions.assertNull(d.set.run("view.altTextPane", "1 A blue square"));
            Assertions.assertEquals("A blue square", first(m).description);
            Assertions.assertNotNull(d.set.run("view.altTextPane", "9 nothing"));
        });
    }
}
