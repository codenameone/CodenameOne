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
package com.codenameone.office.capture;

import com.codename1.ai.vision.TextRecognitionResult;
import com.codename1.ai.vision.VisionRect;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// Layout reconstruction and receipt reading on synthetic word boxes.
public class PageLayoutTest {
    /// Lays words out left to right from x on a line at y, 10 units tall, 6 per char.
    private static void line(List<WordBox> out, float x, float y, String... words) {
        float at = x;
        for (String w : words) {
            out.add(new WordBox(w, at, y, w.length() * 6, 10));
            at += w.length() * 6 + 4;
        }
    }

    @Test
    public void wordsFormLinesInAnyOrderAndWithJitter() {
        List<WordBox> w = new ArrayList<WordBox>();
        line(w, 0, 0, "The", "quick", "fox");
        line(w, 0, 14, "jumps", "over");
        // a word sitting slightly lower still belongs to its line
        w.add(new WordBox("again", 70, 17, 30, 10));
        Collections.reverse(w);
        assertEquals(Arrays.asList("The quick fox", "jumps over again"), PageLayout.lineTexts(w));
    }

    @Test
    public void paragraphsSplitAtGapsAndRejoinHyphens() {
        List<WordBox> w = new ArrayList<WordBox>();
        line(w, 0, 0, "A", "long", "para-");
        line(w, 0, 12, "graph", "here.");
        line(w, 0, 40, "Second", "one.");
        assertEquals(Arrays.asList("A long paragraph here.", "Second one."), PageLayout.paragraphs(w));
    }

    @Test
    public void tableColumnsAlignAcrossRowsWithGapsAndBlanks() {
        List<WordBox> w = new ArrayList<WordBox>();
        line(w, 0, 0, "Item");
        line(w, 100, 0, "Unit", "price");
        line(w, 200, 0, "Qty");
        line(w, 0, 14, "Green", "tea");
        line(w, 110, 14, "3.50");
        line(w, 205, 14, "2");
        line(w, 0, 28, "Scone");
        line(w, 205, 28, "1");
        List<List<String>> t = PageLayout.table(w);
        assertEquals(Arrays.asList("Item", "Unit price", "Qty"), t.get(0));
        assertEquals(Arrays.asList("Green tea", "3.50", "2"), t.get(1));
        assertEquals(Arrays.asList("Scone", "", "1"), t.get(2));
    }

    @Test
    public void recognizerBlocksAreDividedIntoWords() {
        TextRecognitionResult.TextBlock b = new TextRecognitionResult.TextBlock("ab cd\nef", 1f,
                new VisionRect(0, 0, 50, 20), null);
        List<WordBox> w = PageLayout.fromBlocks(new TextRecognitionResult.TextBlock[] {b});
        assertEquals(3, w.size());
        assertEquals(Arrays.asList("ab cd", "ef"), PageLayout.lineTexts(w));
        assertEquals(30f, w.get(1).x, 0.01f);
    }

    @Test
    public void receiptGivesDateMerchantAndTotal() {
        List<String> lines = Arrays.asList("RECEIPT", "Blue Bottle Coffee", "123 Main St", "03/14/2026 10:42",
                "Latte 4.50", "Scone 3.25", "Subtotal 7.75", "Tax 0.62", "TOTAL $8.37", "Card 8.37");
        Receipt r = Receipt.parse(lines);
        assertEquals("2026-03-14", r.getDate());
        assertEquals("Blue Bottle Coffee", r.getMerchant());
        assertEquals("8.37", r.getTotal());
        Map<String, Object> row = r.toRow(Arrays.asList("Date", "Vendor", "Category", "Amount"));
        assertEquals("2026-03-14", row.get("Date"));
        assertEquals("Blue Bottle Coffee", row.get("Vendor"));
        assertEquals(Double.valueOf(8.37), row.get("Amount"));
        assertNull(row.get("Category"));
    }

    @Test
    public void receiptDateFormsAndFallbackTotal() {
        assertEquals("2026-03-14", Receipt.date("14/03/2026"));
        assertEquals("2026-03-14", Receipt.date("date: 2026-03-14"));
        assertEquals("2026-03-14", Receipt.date("14 mar 2026"));
        assertEquals("2026-03-14", Receipt.date("march 14, 2026"));
        assertEquals("2026-03-14", Receipt.date("14.03.26"));
        assertNull(Receipt.date("total 12.50"));
        assertEquals("1234.56", Receipt.lastAmount("Grand total 1,234.56"));
        assertEquals("12.50", Receipt.lastAmount("12,50 EUR"));
        assertNull(Receipt.lastAmount("Table 12"));
        Receipt r = Receipt.parse(Arrays.asList("Corner Shop", "Milk 1.20", "Bread 2.40"));
        assertEquals("2.40", r.getTotal());
        assertNull(r.getDate());
    }
}
