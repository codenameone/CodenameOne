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
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The status bar's word count reaches into tables and text boxes.
@CodenameOneTest
public class DocWordCountTest {
    @Test
    public void countsTableCellsAndTextBoxes() {
        Picture box = Picture.shape("tb", DrawingShape.textBox("alpha beta gamma"), 200, 30)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 0, 0);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(box, TextStyle.DEFAULT)));
        blocks.add(Table.ofText("t1", new String[][] {{"one", "two words"}, {"three", "four"}}));
        blocks.add(new Paragraph("p2", RichText.of("last one", TextStyle.DEFAULT)));
        // 3 in the box, 5 in the table, 2 after it
        assertEquals(10, DocFormat.words(blocks));
    }
}
