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

package com.codename1.designimport;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Where the parts of a Figma auto layout land, on the screen it was drawn for and on a wider
/// one. Every design is 390 wide with a column from 24 to 366.
class FigmaLayoutTest {
    @BeforeAll
    static void init() {
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
    }

    @Test
    void actionsAtTheEndOfARowStayAtItsEnd() throws Exception {
        String row = frame("row", "HORIZONTAL", "FILL", "MAX", 0, 24, 342, chip("cancel", 206, 76), chip("save", 290, 76));
        assertAt(place(column("MIN", row), 390), "cancel", 206, "save", 290);
        assertAt(place(column("MIN", row), 600), "cancel", 416, "save", 500);
    }

    @Test
    void theEndsOfASpacedRowStayAtItsEdges() throws Exception {
        String two = frame("row", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 24, 342, chip("title", 24, 80), chip("all", 296, 70));
        assertAt(place(column("MIN", two), 390), "title", 24, "all", 296);
        Map<String, double[]> wide = place(column("MIN", two), 600);
        assertAt(wide, "title", 24, "all", 506);
        assertEquals(80, wide.get("title")[1], 6, "a painted item keeps its width");

        String four = frame("row", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 24, 342,
                chip("a", 24, 60), chip("b", 114, 60), chip("c", 204, 72), chip("d", 306, 60));
        Map<String, double[]> placed = place(column("MIN", four), 390);
        assertAt(placed, "a", 24, "b", 114, "c", 204, "d", 306);
        assertEquals(72, placed.get("c")[1], 6, "an item in the middle does not take the free space");
    }

    @Test
    void aRowAsWideAsItsItemsIsNotSpreadOverTheColumn() throws Exception {
        String row = frame("row", "HORIZONTAL", "HUG", "SPACE_BETWEEN", 0, 24, 112, text("a", 24), chip("b", 66, 70));
        assertAt(place(column("MIN", row), 390), "a", 24, "b", 66);
        String end = frame("row", "HORIZONTAL", "HUG", "MAX", 12, 24, 136, text("a", 36), chip("b", 78, 70));
        assertAt(place(column("MIN", end), 390), "a", 36, "b", 78);
    }

    @Test
    void theWidestOfSeveralCentredRowsIsCentredToo() throws Exception {
        String narrow = frame("one", "HORIZONTAL", "HUG", null, 0, 121, 148, chip("a", 121, 70), chip("b", 199, 70));
        String widest = frame("two", "HORIZONTAL", "HUG", null, 0, 95, 200, chip("c", 95, 96), chip("d", 199, 96));
        assertAt(place(column("CENTER", narrow, widest), 390), "a", 121, "b", 199, "c", 95, "d", 199);
        String right = frame("three", "HORIZONTAL", "HUG", null, 0, 166, 200, chip("e", 166, 96), chip("f", 270, 96));
        assertAt(place(column("MAX", right), 390), "e", 166, "f", 270);
    }

    /// A number beside a tall picture is at its top, and a title and subtitle at its middle, as
    /// the row says.
    @Test
    void whatIsBesideATallItemIsWhereTheRowHasIt() throws Exception {
        for (String primary : new String[]{null, "SPACE_BETWEEN"}) {
            for (String side : new String[]{"MIN", "CENTER", "MAX"}) {
                int y = "MIN".equals(side) ? 80 : "MAX".equals(side) ? 150 : 115;
                String lines = "{'id':'lines','type':'FRAME','name':'Lines','fills':[],'layoutMode':'VERTICAL'," + box(180, y, 34, 40)
                        + ",'children':[" + text("title", 180).replace("'y':0", "'y':" + y).replace("'height':40", "'height':20") + ","
                        + text("subtitle", 180).replace("'y':0", "'y':" + (y + 20)).replace("'height':40", "'height':20") + "]}";
                String row = frame("row", "HORIZONTAL", "FILL", primary, 0, 24, 342, chip("tall", 24, 60).replace("'height':40", "'height':110"),
                        lines, text("number", 332).replace("'y':0", "'y':" + y)).replaceFirst("'height':40", "'height':110");
                row = row.replace("'itemSpacing':8", "'itemSpacing':8,'counterAxisAlignItems':'" + side + "'");
                Map<String, double[]> placed = place(column("MIN", row).replace("'height':40,'children'", "'height':110,'children'"), 390);
                assertEquals(y - 80, placed.get("title")[2] - placed.get("tall")[2], 14, primary + " " + side + " title");
                assertEquals(y - 80 + 20, placed.get("number")[2] + placed.get("number")[3] / 2 - placed.get("tall")[2], 14,
                        primary + " " + side + " number");
            }
        }
    }

    /// A row or a column with a width of its own keeps it, and the free space in it.
    @Test
    void aRowOfItsOwnWidthKeepsIt() throws Exception {
        String end = frame("row", "HORIZONTAL", "FIXED", "MAX", 0, 24, 200, chip("cancel", 64, 76), chip("save", 148, 76));
        String ends = frame("two", "HORIZONTAL", "FIXED", "SPACE_BETWEEN", 0, 24, 200, chip("less", 24, 80), chip("more", 154, 70));
        for (int width : new int[]{390, 600}) {
            assertAt(place(column("MIN", end), width), "cancel", 64, "save", 148);
            assertAt(place(column("MIN", ends), width), "less", 24, "more", 154);
        }
        String painted = end.replace("'fills':[]", fill(0.9));
        assertAt(place(column("MIN", painted), 390), "row", 24, "cancel", 64, "save", 148);
        assertEquals(200, place(column("MIN", painted), 390).get("row")[1], 12, "the painted row is as wide as it was drawn");
    }

    @Test
    void centredRowsAreInTheMiddleOfAWiderScreen() throws Exception {
        String narrow = frame("one", "HORIZONTAL", "HUG", null, 0, 121, 148, chip("a", 121, 70), chip("b", 199, 70));
        String widest = frame("two", "HORIZONTAL", "HUG", null, 0, 95, 200, chip("c", 95, 96), chip("d", 199, 96));
        assertAt(place(column("CENTER", narrow, widest), 430), "a", 141, "b", 219, "c", 115, "d", 219);
        // Figma leaves out a padding of zero.
        String column = column("CENTER", narrow, widest).replace("'paddingLeft':24,'paddingRight':24,", "").replace(box(0, 80, 390, 100), box(24, 80, 342, 100));
        assertAt(place(column, 430), "a", 141, "b", 219, "c", 115, "d", 219);
    }

    @Test
    void aRowThatGrowsInARowIsSpreadToo() throws Exception {
        String inner = frame("inner", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 72, 294, chip("language", 72, 80), chip("english", 296, 70))
                .replace("'layoutSizingHorizontal':'FILL'", "'layoutSizingHorizontal':'FILL','layoutGrow':1");
        String row = frame("row", "HORIZONTAL", "FILL", null, 0, 24, 342, chip("icon", 24, 40), inner);
        assertAt(place(column("MIN", row), 390), "icon", 24, "language", 72, "english", 296);
        assertAt(place(column("MIN", row), 430), "icon", 24, "language", 72, "english", 336);
    }

    /// Cards wider together than the row that holds them are a strip, not two ends of a row.
    @Test
    void anOverflowingRowIsNotSpread() throws Exception {
        String row = frame("row", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 24, 342, chip("a", 24, 280), chip("b", 312, 280), chip("c", 600, 280));
        Map<String, double[]> placed = place(column("MIN", row), 390);
        assertAt(placed, "a", 24);
        assertTrue(placed.get("b")[0] >= placed.get("a")[0] + placed.get("a")[1] - 1, "b is beside a, not over it");
    }

    @Test
    void aGapTheUserSetIsKept() throws Exception {
        String hugs = frame("row", "HORIZONTAL", "HUG", null, 0, 24, 148, chip("a", 24, 70), chip("b", 102, 70));
        assertAt(place(column("MIN", hugs), 390, "node", "row", "gap", 40), "a", 24, "b", 134);
        String end = frame("row", "HORIZONTAL", "FILL", "MAX", 0, 24, 342, chip("a", 218, 70), chip("b", 296, 70));
        assertAt(place(column("MIN", end), 390, "node", "row", "gap", 40), "a", 186, "b", 296);
    }

    /// What is beside the part of a row that grows is a group of the import's, not of the user's.
    @Test
    void aGapIsSetBetweenAllOfARow() throws Exception {
        String row = frame("row", "HORIZONTAL", "FILL", null, 0, 24, 342, grows(chip("title", 24, 246)), chip("a", 278, 40), chip("b", 326, 40));
        assertAt(place(column("MIN", row), 390), "title", 24, "a", 278, "b", 326);
        assertAt(place(column("MIN", row), 390, "node", "row", "gap", 40), "title", 24, "a", 246, "b", 326);
        Map<String, double[]> stacked = place(column("MIN", row), 390, "node", "row", "layout", "BOX_Y");
        assertTrue(stacked.get("a")[2] > stacked.get("title")[2] + 20 && stacked.get("b")[2] > stacked.get("a")[2] + 20, "one under the other");
        String ends = frame("row", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 24, 342, chip("a", 24, 80), chip("b", 296, 70));
        assertAt(place(column("MIN", ends), 390, "node", "row", "gap", 16), "a", 24, "b", 120);
    }

    @Test
    void whatTheUserSetsIsKept() throws Exception {
        String growing = frame("growing", "HORIZONTAL", "FILL", null, 0, 24, 342, chip("g1", 24, 40), chip("g2", 72, 40),
                grows(chip("g3", 120, 150)), chip("g4", 278, 40), chip("g5", 326, 40));
        String shares = frame("shares", "HORIZONTAL", "FILL", null, 0, 24, 342, grows(chip("s1", 24, 108)), grows(chip("s2", 140, 109)),
                grows(chip("s3", 257, 109)));
        String ends = frame("ends", "HORIZONTAL", "FILL", "SPACE_BETWEEN", 0, 24, 342, chip("e1", 24, 60), chip("e2", 150, 60),
                chip("e3", 306, 60));
        String end = frame("end", "HORIZONTAL", "FILL", "MAX", 0, 24, 342, chip("m1", 206, 76), chip("m2", 290, 76));
        String hugs = frame("hugs", "HORIZONTAL", "HUG", null, 0, 24, 148, chip("h1", 24, 70), chip("h2", 102, 70));
        String fills = chip("fills", 24, 342).replace("'FIXED'", "'FILL'");
        assertTrue(kept(column("MIN", growing, shares, ends, end, hugs, fills, text("words", 24))) > 50);

        // A list that takes the height a header and a footer leave.
        String list = "{'id':'list','type':'FRAME','name':'List','fills':[],'layoutMode':'VERTICAL','itemSpacing':8,'layoutGrow':1,"
                + "'layoutAlign':'STRETCH'," + box(24, 140, 342, 560) + ",'children':[" + chip("l1", 24, 342).replace("'y':0", "'y':140")
                + "," + chip("l2", 24, 200).replace("'y':0", "'y':188") + "]}";
        String screen = "{'id':'body','type':'FRAME','name':'Body','fills':[],'layoutMode':'VERTICAL','itemSpacing':20,'paddingLeft':24,"
                + "'paddingRight':24," + box(0, 0, 390, 844) + ",'children':[" + chip("top", 24, 342).replace("'y':0", "'y':80") + ","
                + list + "," + chip("foot", 24, 100).replace("'y':0", "'y':720") + "]}";
        assertTrue(kept(screen) > 20);
    }

    /// A column's free height is where the design has it: an empty layer takes it, or it is
    /// between its children, or before them.
    @Test
    void theButtonIsAtTheBottomOfTheScreen() throws Exception {
        String words = at(text("words", 24), 60);
        String go = at(chip("go", 24, 342), 784);
        String[] screens = {
            body("", words, "{'id':'space','type':'FRAME','name':'Space','fills':[],'layoutGrow':1," + box(24, 116, 342, 652) + ",'children':[]}", go),
            body("'primaryAxisAlignItems':'SPACE_BETWEEN',", words, go),
        };
        for (String screen : screens) {
            Map<String, double[]> placed = place(screen, 390);
            assertEquals(60, placed.get("words")[2], 12);
            assertEquals(784, placed.get("go")[2], 12);
        }
        Map<String, double[]> end = place(body("'primaryAxisAlignItems':'MAX',", at(text("words", 24), 728), go), 390);
        assertEquals(728, end.get("words")[2], 12);
        assertEquals(784, end.get("go")[2], 12);
    }

    /// A list that takes the height left and has its rows in its own middle.
    @Test
    void whatGrowsHasItsRowsWhereTheDesignHasThem() throws Exception {
        String words = at(chip("words", 24, 342), 60);
        String go = at(chip("go", 24, 342), 784);
        for (int width : new int[]{342, 240}) {
            String list = "{'id':'list','type':'FRAME','name':'List','fills':[],'layoutMode':'VERTICAL','itemSpacing':8,'layoutGrow':1,"
                    + "'primaryAxisAlignItems':'CENTER'," + box(24, 116, width, 652) + ",'children':["
                    + at(chip("l1", 24, 100), 398) + "," + at(chip("l2", 24, 100), 446) + "]}";
            Map<String, double[]> placed = place(body("", words, list, go), 390);
            assertEquals(398, placed.get("l1")[2], 12, "rows in the middle of a list " + width + " wide");
            assertEquals(446, placed.get("l2")[2], 12);
            assertEquals(784, placed.get("go")[2], 12);
        }
        // Nothing in it, and nothing to place.
        assertFalse(place(body("'primaryAxisAlignItems':'CENTER',"), 390).containsKey("go"));
    }

    /// What stays at the top and the bottom leaves a lower phone room for what scrolls.
    @Test
    void allOfAScreenIsReachedOnALowerPhone() throws Exception {
        String[] rows = new String[11];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = at(chip("row" + i, 24, 342), 60 + i * 56);
        }
        String content = "{'id':'content','type':'FRAME','name':'Content','fills':[],'layoutMode':'VERTICAL','itemSpacing':16,"
                + "'layoutSizingHorizontal':'FILL'," + box(24, 60, 342, 600) + ",'children':[" + String.join(",", rows) + "]}";
        String space = "{'id':'space','type':'FRAME','name':'Space','fills':[],'layoutGrow':1," + box(24, 676, 342, 92) + ",'children':[]}";
        String go = at(chip("go", 24, 342), 784);
        StringBuilder terms = new StringBuilder("Terms");
        for (int i = 0; i < 150; i++) {
            terms.append(" word").append(i);
        }
        String text = text("terms", 24).replace("'Word'", "'" + terms + "'").replace(box(24, 0, 34, 40), "'layoutGrow':1," + box(24, 100, 342, 660));
        for (String screen : new String[]{body("", content, space, go), body("", content, space), body("", at(text("title", 24), 60), text, go),
            body("'primaryAxisAlignItems':'MAX',", rows)}) {
            File f = design(screen);
            try {
                Reach.everything(open(f).getSession());
            } finally {
                f.delete();
            }
        }
    }

    /// A list that takes the height left between a title and a button, and is narrower than they are.
    @Test
    void whatGrowsInAColumnKeepsItsWidth() throws Exception {
        String list = "{'id':'list','type':'FRAME','name':'List','fills':[],'layoutMode':'VERTICAL','itemSpacing':8,'layoutGrow':1,"
                + "'layoutSizingHorizontal':'FIXED'," + box(75, 116, 240, 652) + ",'children':[" + at(chip("l1", 75, 240), 116) + "]}";
        String screen = body("'counterAxisAlignItems':'CENTER',", at(text("words", 178), 60), list, at(chip("go", 145, 100), 784));
        assertAt(place(screen, 390), "l1", 75, "go", 145);
        Map<String, double[]> wide = place(screen, 600);
        assertAt(wide, "go", 250);
        assertEquals(100, wide.get("go")[1], 6, "a button at the bottom is no wider on a wider screen");
    }

    /// A body under a header is as high as the design has it, and no part of it is free height:
    /// the login form stays in its middle, and the button at its end.
    @Test
    void aBodyUnderAHeaderKeepsItsHeight() throws Exception {
        String header = "{'id':'header','type':'FRAME','name':'Header'," + fill(0.9) + "," + box(0, 0, 390, 100)
                + ",'children':[" + at(text("hello", 24), 30) + "]}";
        for (String padding : new String[]{"", "'paddingTop':24,'paddingBottom':24,"}) {
            assertY(place(header + "," + high("CENTER", padding, 100, 744, at(chip("a", 24, 342), 424), at(chip("b", 24, 342), 480)), 390),
                    "a", 424, "b", 480);
        }
        assertY(place(header + "," + high("MAX", "", 100, 744, at(chip("a", 24, 342), 748), at(chip("b", 24, 342), 804)), 390),
                "a", 748, "b", 804);
        assertY(place(header + "," + high("SPACE_BETWEEN", "", 100, 744, at(chip("a", 24, 342), 100), at(chip("b", 24, 342), 804)), 390),
                "a", 100, "b", 804);
    }

    /// What is alone between the bars has all of the height there, and its content is in the
    /// middle or at the bottom of it.
    @Test
    void aBodyBetweenTheBarsHasTheHeight() throws Exception {
        String bar = "{'id':'bar','type':'FRAME','name':'Navigation Bar'," + fill(0.9) + "," + box(0, 0, 390, 56)
                + ",'children':[" + at(text("title", 170), 8) + "]}";
        for (int bars = 1; bars < 4; bars++) {
            int top = (bars & 1) == 0 ? 0 : 56;
            int bottom = (bars & 2) == 0 ? 844 : 761;
            String before = "{'id':'all','type':'FRAME','name':'All','fills':[],'layoutMode':'VERTICAL'," + box(0, 0, 390, 844)
                    + ",'children':[" + (top == 0 ? "" : bar + ",");
            String after = (bottom == 844 ? "" : "," + tabs(761).replace("'x':24", "'x':0").replace("'width':342", "'width':390")) + "]}";
            int middle = (top + bottom) / 2 - 48;
            for (String padding : new String[]{"", "'paddingTop':24,'paddingBottom':24,"}) {
                int p = padding.isEmpty() ? 0 : 24;
                assertY(place(before + takesTheRest(high("CENTER", padding, top, bottom - top, at(chip("a", 24, 342), middle),
                        at(chip("b", 24, 342), middle + 56))) + after, 390), "a", middle, "b", middle + 56);
                assertY(place(before + takesTheRest(high("MAX", padding, top, bottom - top, at(chip("a", 24, 342), bottom - p - 96),
                        at(chip("b", 24, 342), bottom - p - 40))) + after, 390), "a", bottom - p - 96, "b", bottom - p - 40);
                assertY(place(before + takesTheRest(high("SPACE_BETWEEN", padding, top, bottom - top, at(chip("a", 24, 342), top + p),
                        at(chip("b", 24, 342), bottom - p - 40))) + after, 390), "a", top + p, "b", bottom - p - 40);
            }
        }
    }

    private static String takesTheRest(String column) {
        return column.replace("'id':'high',", "'id':'high','layoutGrow':1,'layoutAlign':'STRETCH',");
    }

    /// The free height around a screen's one group is not padding, which a lower phone has no
    /// room for.
    @Test
    void whatIsInTheMiddleOfAScreenIsReachedOnALowerPhone() throws Exception {
        String tabs = tabs(465);
        for (String screen : new String[]{high("CENTER", "", 0, 844, at(chip("a", 24, 342), 340), at(text("words", 24), 396), at(chip("b", 24, 342), 452)),
            high("CENTER", "", 0, 844, at(chip("a", 24, 342), 296), at(text("words", 24), 352), tabs),
            high("MAX", "", 0, 844, at(chip("a", 24, 342), 649), at(text("words", 24), 705), tabs(761))}) {
            File f = design(screen);
            try {
                Reach.everything(open(f).getSession());
            } finally {
                f.delete();
            }
        }
    }

    /// Where a child takes the free height there is none left, whatever the column says, and also
    /// when the status bar was left out.
    @Test
    void aColumnWithSomethingThatGrowsHasNoFreeHeight() throws Exception {
        String status = "{'id':'status','type':'FRAME','name':'Status Bar','fills':[]," + box(0, 0, 390, 44) + ",'children':["
                + at(text("clock", 24), 2) + "]}";
        String list = "{'id':'list','type':'FRAME','name':'List','fills':[],'layoutMode':'VERTICAL','itemSpacing':8,'layoutGrow':1,"
                + "'layoutSizingHorizontal':'FILL'," + box(24, 116, 342, 672) + ",'children':[" + at(chip("l1", 24, 342), 116) + ","
                + at(chip("l2", 24, 342), 164) + "]}";
        for (String primary : new String[]{"MIN", "CENTER", "MAX", "SPACE_BETWEEN"}) {
            Map<String, double[]> p = place(high(primary, "", 0, 844, status, at(chip("title", 24, 342), 60), list, at(chip("go", 24, 342), 804)), 390);
            assertEquals(56, p.get("l1")[2] - p.get("title")[2], 6, primary);
            assertEquals(804, p.get("go")[2], 12, primary);
        }
    }

    /// Bars keep to the edges with the free height between them, unless they are drawn elsewhere.
    @Test
    void theFreeHeightIsBetweenTheBars() throws Exception {
        assertY(place(high("SPACE_BETWEEN", "", 0, 844, at(chip("title", 24, 342), 0), at(chip("card", 24, 342), 380), tabs(761)), 390),
                "title", 0, "card", 380, "tabs", 761);
        String bar = "{'id':'bar','type':'FRAME','name':'Navigation Bar'," + fill(0.9) + "," + box(24, 676, 342, 56) + ",'children':["
                + at(text("filters", 40), 684) + "]}";
        assertY(place(high("MAX", "", 0, 844, bar, at(chip("a", 24, 342), 748), at(chip("b", 24, 342), 804)), 390),
                "a", 748, "b", 804);
    }

    /// An empty layer in what grows keeps the last of it at the bottom of any phone.
    @Test
    void anEmptyLayerInWhatGrowsTakesItsHeight() throws Exception {
        String space = "{'id':'space','type':'FRAME','name':'Space','fills':[],'layoutGrow':1," + box(24, 112, 342, 676) + ",'children':[]}";
        String main = "{'id':'main','type':'FRAME','name':'Main','fills':[],'layoutMode':'VERTICAL','itemSpacing':16,'layoutGrow':1,"
                + "'primaryAxisAlignItems':'CENTER','layoutSizingHorizontal':'FILL'," + box(24, 56, 342, 788) + ",'children':["
                + at(chip("a", 24, 342), 56) + "," + space + "," + at(chip("b", 24, 342), 804) + "]}";
        String screen = high("MIN", "", 0, 844, at(chip("title", 24, 342), 0), main);
        assertY(place(screen, 390), "title", 0, "a", 56, "b", 804);
        assertY(place(950, screen, 390), "title", 0, "a", 56, "b", 910);
    }

    /// A tab is one button, which looks like the caption in it and has it in its middle.
    @Test
    void aTabHasItsCaptionInItsMiddle() throws Exception {
        String icon = "{'id':'icon','type':'FRAME','name':'Icon'," + fill(0.4) + "," + box(83, 779, 24, 24) + ",'children':[]}";
        String[] tabs = new String[2];
        for (int i = 0; i < tabs.length; i++) {
            tabs[i] = "{'id':'tab" + i + "','type':'FRAME','name':'Tab','fills':[],'layoutMode':'VERTICAL','itemSpacing':4,'layoutGrow':1,"
                    + "'layoutAlign':'STRETCH','primaryAxisAlignItems':'CENTER','counterAxisAlignItems':'CENTER'," + box(i * 195, 761, 195, 83)
                    + ",'children':[" + icon.replace("'icon'", "'icon" + i + "'").replace("'x':83", "'x':" + (i * 195 + 85)) + ","
                    + text("caption" + i, i * 195 + 80).replace("'y':0", "'y':807").replace("'height':40", "'height':18")
                            .replace(fill(0), fill(0.6)) + "]}";
        }
        String bar = "{'id':'bar','type':'FRAME','name':'Tab Bar'," + fill(0.9) + ",'layoutMode':'HORIZONTAL','layoutAlign':'STRETCH',"
                + box(0, 761, 390, 83) + ",'children':[" + String.join(",", tabs) + "]}";
        File f = design(at(chip("title", 24, 342), 60) + "," + bar);
        try {
            DesignImportService service = open(f);
            int[] look = new int[2];
            CN.callSeriallyAndWait(() -> {
                Component tab = Preview.build(service.getSession(), 390).components.get("tab1");
                look[0] = tab.getUnselectedStyle().getAlignment();
                look[1] = tab.getUnselectedStyle().getFgColor();
            });
            // Not in the call: what is thrown there is never heard of here, and the wait never ends.
            assertEquals(Component.CENTER, look[0]);
            assertEquals(0x999999, look[1]);
        } finally {
            f.delete();
        }
    }

    /// A dot at the end of a row is as high as it is wide, and a line in the middle of one is
    /// there although a phone's font makes it narrower than its box.
    @Test
    void aRowKeepsWhatIsInItsMiddle() throws Exception {
        String dot = "{'id':'dot','type':'RECTANGLE','name':'Dot'," + fill(0.2) + ",'cornerRadius':4," + box(348, 81, 8, 8) + "}";
        String row = "{'id':'row','type':'FRAME','name':'Row'," + fill(0.9) + ",'layoutMode':'HORIZONTAL','paddingLeft':14,'paddingRight':14,"
                + "'primaryAxisAlignItems':'SPACE_BETWEEN','counterAxisAlignItems':'CENTER','layoutAlign':'STRETCH'," + box(24, 60, 342, 50)
                + ",'children':[" + text("words", 38).replace("'y':0", "'y':76").replace("'height':40", "'height':18") + "," + dot + "]}";
        String line = "{'id':'line','type':'FRAME','name':'Line','fills':[],'layoutMode':'HORIZONTAL','primaryAxisAlignItems':'CENTER',"
                + "'layoutAlign':'STRETCH'," + box(24, 200, 342, 18) + ",'children':["
                + text("version", 165).replace("'y':0", "'y':200").replace("'width':34,'height':40", "'width':60,'height':18") + "]}";
        Map<String, double[]> placed = place(body("", row, line), 390);
        assertEquals(8, placed.get("dot")[3], 2);
        double[] version = placed.get("version");
        assertEquals(195, version[0] + version[1] / 2, 6);
    }

    /// A design much higher than a phone is a page that scrolls: none of its ends stays.
    @Test
    void aLongPageScrollsWhole() throws Exception {
        String[] sections = new String[9];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = at(chip("s" + i, 24, 342), i * 220);
        }
        File f = design(high("SPACE_BETWEEN", "", 0, 1800, sections));
        try {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Files.write(f.toPath(), text.replace("\"height\":844", "\"height\":1800").getBytes(StandardCharsets.UTF_8));
            DNode root = open(f).getSession().variants.get(0).root;
            assertEquals(DNode.Layout.BOX_Y, root.layout);
            assertTrue(root.scrolls);
        } finally {
            f.delete();
        }
    }

    private static String tabs(int y) {
        return "{'id':'tabs','type':'FRAME','name':'Tab Bar'," + fill(0.9) + "," + box(24, y, 342, 83) + ",'children':["
                + at(text("home", 40), y + 20) + "," + at(text("find", 180), y + 20) + "," + at(text("me", 320), y + 20) + "]}";
    }

    private static String high(String primary, String padding, int y, int h, String... children) {
        return "{'id':'high','type':'FRAME','name':'Body','fills':[],'layoutMode':'VERTICAL','itemSpacing':16,'paddingLeft':24,"
                + "'paddingRight':24,'primaryAxisAlignItems':'" + primary + "'," + padding + box(0, y, 390, h) + ",'children':["
                + String.join(",", children) + "]}";
    }

    private static void assertY(Map<String, double[]> placed, Object... expected) {
        for (int i = 0; i < expected.length; i += 2) {
            assertEquals(((Integer) expected[i + 1]).doubleValue(), placed.get(expected[i])[2], 12, "y of " + expected[i]);
        }
    }

    /// A frame as big as the screen becomes the screen, with what the user set for the frame.
    @Test
    void whatIsSetForAFrameThatBecomesTheScreenIsKept() throws Exception {
        String column = body("", at(chip("a", 24, 342), 60), at(chip("b", 24, 342), 116));
        double[] a = place(column, 390, "node", "body", "gap", 60).get("a");
        double[] b = place(column, 390, "node", "body", "gap", 60).get("b");
        assertEquals(60, b[2] - a[2] - a[3], 2);
    }

    private static String body(String more, String... children) {
        return "{'id':'body','type':'FRAME','name':'Body','fills':[],'layoutMode':'VERTICAL','itemSpacing':16,'paddingLeft':24,"
                + "'paddingRight':24,'paddingTop':60,'paddingBottom':20," + more + box(0, 0, 390, 844) + ",'children':["
                + String.join(",", children) + "]}";
    }

    private static String at(String layer, int y) {
        return layer.replace("'y':0", "'y':" + y);
    }

    private static int kept(String column) throws Exception {
        File f = design(column);
        try {
            return UserSettings.areKept(open(f));
        } finally {
            f.delete();
        }
    }

    private static String grows(String chip) {
        return chip.replaceFirst("'layoutSizingHorizontal':'FIXED'", "'layoutSizingHorizontal':'FILL','layoutGrow':1");
    }

    /// The screen's one frame gives its layout to the screen, and stays 16 from its edges.
    @Test
    void aFrameThatIsTheWholeScreenKeepsItsPlace() throws Exception {
        String rows = frame("one", "HORIZONTAL", "HUG", null, 0, 274, 100, chip("a", 274, 46), chip("b", 328, 46)).replace("'y':0", "'y':80")
                + "," + frame("two", "HORIZONTAL", "HUG", null, 0, 226, 148, chip("c", 226, 70), chip("d", 304, 70)).replace("'y':0", "'y':400")
                + "," + text("words", 340).replace("'y':0", "'y':700");
        String frame = "{'id':'body','type':'FRAME','name':'Body','fills':[],'layoutMode':'VERTICAL','counterAxisAlignItems':'MAX',"
                + box(16, 0, 358, 844) + ",'children':[" + rows + "]}";
        Map<String, double[]> placed = place(frame, 390);
        assertAt(placed, "a", 274, "b", 328, "c", 226, "d", 304);
        assertEquals(374, placed.get("words")[0] + placed.get("words")[1], 8, "words end where the frame does, whatever font draws them");
    }

    /// A plain frame with one thing in it is left out, and what was in it stays where it was.
    @Test
    void whatIsNotInTheMiddleIsNotCentred() throws Exception {
        String frame = "{'id':'wide','type':'FRAME','name':'Frame 12','fills':[]," + box(45, 0, 300, 40)
                + ",'children':[" + chip("a", 45, 120) + "]}";
        assertAt(place(column("CENTER", frame, chip("b", 145, 100)), 390), "a", 45, "b", 145);
    }

    @Test
    void aLoneItemAtTheEndOfARowKeepsItsHeight() throws Exception {
        String tall = "'height':110";
        String inner = frame("inner", "HORIZONTAL", "FILL", "MAX", 0, 92, 274,
                chip("skip", 290, 76).replace("'height':40", "'height':32").replace("'y':0", "'y':119"))
                .replace("'itemSpacing':8", "'itemSpacing':8,'layoutGrow':1,'layoutAlign':'STRETCH','paddingTop':4,'paddingBottom':4,"
                        + "'counterAxisAlignItems':'CENTER'").replace("'y':0", "'y':80").replaceFirst("'height':40", tall);
        String row = frame("row", "HORIZONTAL", "FILL", null, 0, 24, 342, chip("tall", 24, 60).replace("'height':40", tall), inner)
                .replaceFirst("'height':40", tall);
        Map<String, double[]> placed = place(column("MIN", row).replace("'height':40,'children'", tall + ",'children'"), 390);
        assertAt(placed, "skip", 290);
        assertEquals(32, placed.get("skip")[3], 8, "as high as it was drawn");
        assertEquals(39, placed.get("skip")[2] - placed.get("tall")[2], 12, "in the middle of the row");
    }

    /// Asserts where the parts begin: id, x, id, x. A pixel of the test's screen is more than one
    /// of the design's, and each width and padding is rounded to one.
    private static void assertAt(Map<String, double[]> placed, Object... expected) {
        for (int i = 0; i < expected.length; i += 2) {
            assertEquals(((Number) expected[i + 1]).doubleValue(), placed.get(expected[i])[0], 12, "x of " + expected[i]);
        }
    }

    /// Every part's x, width, y and height in the design's pixels, on a screen this wide.
    private static Map<String, double[]> place(String column, int width, Object... set) throws Exception {
        return place(844, column, width, set);
    }

    private static Map<String, double[]> place(int height, String column, int width, Object... set) throws Exception {
        File f = design(column);
        Map<String, double[]> placed = new LinkedHashMap<String, double[]>();
        try {
            DesignImportService s = open(f);
            Map<String, Object> change = new LinkedHashMap<String, Object>();
            for (int i = 0; i < set.length; i += 2) {
                change.put((String) set[i], set[i + 1]);
            }
            if (set.length > 0) {
                call(s, "set", change);
            }
            CN.callSeriallyAndWait(() -> {
                Preview p = Preview.build(s.getSession(), width);
                double dp = Fidelity.dpPixels();
                p.hideScrollBars();
                p.snapshot((int) Math.round(width * dp), (int) Math.round(height * dp));
                for (Map.Entry<String, Component> e : p.components.entrySet()) {
                    Component c = e.getValue();
                    placed.put(e.getKey(), new double[]{(c.getAbsoluteX() - p.root.getAbsoluteX()) / dp, c.getWidth() / dp,
                            (c.getAbsoluteY() - p.root.getAbsoluteY()) / dp, c.getHeight() / dp});
                }
            });
        } finally {
            f.delete();
        }
        return placed;
    }

    private static File design(String column) throws Exception {
        File f = File.createTempFile("figma-layout", ".fig");
        Files.write(f.toPath(), ("{'name':'F','document':{'id':'0:0','type':'DOCUMENT','name':'d','children':[{'id':'0:1',"
                + "'type':'CANVAS','name':'P','children':[{'id':'screen','type':'FRAME','name':'Screen'," + fill(1)
                + "," + box(0, 0, 390, 844) + ",'children':[" + column + "]}]}]}}").replace('\'', '"')
                .getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static DesignImportService open(File f) throws Exception {
        DesignImportService s = new DesignImportService();
        Map<String, Object> path = new LinkedHashMap<String, Object>();
        path.put("path", f.getPath());
        call(s, "open", path);
        call(s, "run", new LinkedHashMap<String, Object>());
        return s;
    }

    private static void call(DesignImportService s, String op, Map<String, Object> args) throws Exception {
        Map<String, Object> r = new DesignImportMcpTools(s).invokeOnEdt(op, args);
        assertEquals(Boolean.TRUE, r.get("success"), op + " failed: " + r.get("error"));
    }

    /// The screen's column, which holds rows one under the other.
    private static String column(String side, String... rows) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < rows.length; i++) {
            b.append(i == 0 ? "" : ",").append(rows[i].replace("'y':0", "'y':" + (80 + i * 60)));
        }
        return "{'id':'column','type':'FRAME','name':'Column','fills':[],'layoutMode':'VERTICAL','itemSpacing':20,"
                + "'paddingLeft':24,'paddingRight':24,'counterAxisAlignItems':'" + side + "','layoutSizingHorizontal':'FILL',"
                + box(0, 80, 390, rows.length * 60 - 20)
                + ",'children':[" + b + "]}";
    }

    private static String frame(String id, String mode, String sizing, String primary, int pad, int x, int w, String... children) {
        return "{'id':'" + id + "','type':'FRAME','name':'Row','fills':[],'layoutMode':'" + mode + "','itemSpacing':8,"
                + (pad == 0 ? "" : "'paddingLeft':" + pad + ",'paddingRight':" + pad + ",")
                + "'layoutSizingHorizontal':'" + sizing + "',"
                + (primary == null ? "" : "'primaryAxisAlignItems':'" + primary + "',") + box(x, 0, w, 40)
                + ",'children':[" + String.join(",", children) + "]}";
    }

    private static String chip(String id, int x, int w) {
        return "{'id':'" + id + "','type':'FRAME','name':'Chip'," + fill(0.7) + ",'cornerRadius':8,'layoutMode':'HORIZONTAL',"
                + "'primaryAxisAlignItems':'CENTER','counterAxisAlignItems':'CENTER','layoutSizingHorizontal':'FIXED'," + box(x, 0, w, 40)
                + ",'children':[" + text(id + "-text", x + w / 2 - 17) + "]}";
    }

    private static String text(String id, int x) {
        return "{'id':'" + id + "','type':'TEXT','name':'" + id + "','characters':'Word','style':{'fontSize':14},"
                + fill(0) + "," + box(x, 0, 34, 40) + "}";
    }

    private static String fill(double grey) {
        return "'fills':[{'type':'SOLID','color':{'r':" + grey + ",'g':" + grey + ",'b':" + grey + ",'a':1}}]";
    }

    private static String box(int x, int y, int w, int h) {
        return "'absoluteBoundingBox':{'x':" + x + ",'y':" + y + ",'width':" + w + ",'height':" + h + "}";
    }
}
