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
package com.codename1.ui.chart;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.chart.axis.Axis;
import com.codename1.ui.chart.axis.CategoryAxis;
import com.codename1.ui.chart.axis.NumberAxis;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.ui.chart.series.GaugeSeries;
import com.codename1.ui.chart.series.LineSeries;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.UIManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Hashtable;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a chart needs in which one day or hour is always selected: the whole column takes a tap, ticks
/// end where the axis does, a marked point, and series colours from the style sheet.
public class ChartColumnSelectionTest extends UITestBase {
    private final List<Integer> selections = new ArrayList<Integer>();

    private ChartContext paint(Chart c) {
        c.setWidth(600);
        c.setHeight(400);
        c.paint(Image.createImage(600, 400).getGraphics());
        return c.getLastContext();
    }

    private Chart columns(Chart c) {
        selections.clear();
        c.setAnimationDuration(0);
        c.setZoomEnabled(false);
        c.setSelectionMode(Chart.SELECT_COLUMN);
        c.addSelectionListener((chart, point) -> selections.add(point == null ? -1 : point.getIndex()));
        return c;
    }

    private static void tap(Chart c, int x, int y) {
        c.pointerPressed(x, y);
        c.pointerReleased(x, y);
    }

    @FormTest
    public void theWholeColumnOfABarSelectsIt() {
        BarSeries bars = new BarSeries("Use");
        bars.setValues(100, 1, 50);
        Chart c = columns(new Chart().addSeries(bars));
        ChartContext ctx = paint(c);
        int low = Math.round(ctx.screenX(bars, 1, 0));
        tap(c, low, ctx.getPlotY() + 5);                                    // far above the low bar
        tap(c, low, ctx.getPlotY() + 5);                                    // which a second tap keeps
        assertEquals(1, c.getSelection().getIndex());
        tap(c, Math.round(ctx.screenX(bars, 2, 0)), ctx.getPlotY() + ctx.getPlotHeight() + 8);  // its label
        assertEquals(Arrays.asList(1, 2), selections);
        c.setSelection(null, 0);
        assertNull(c.getSelection());
        c.setSelectionMode(Chart.SELECT_POINT);
        tap(c, low, ctx.getPlotY() + 5);
        assertNull(c.getSelection());
    }

    @FormTest
    public void aScreenReaderStepsFromPointToPoint() {
        BarSeries bars = new BarSeries("Use");
        bars.setValues(100, Double.NaN, 50);
        Chart c = columns(new Chart().addSeries(bars));
        AccessibilityAction next = null;
        AccessibilityAction previous = null;
        for (AccessibilityAction action : c.getSemantics().getActions()) {
            if (AccessibilityAction.INCREMENT.equals(action.getId())) {
                next = action;
            } else if (AccessibilityAction.DECREMENT.equals(action.getId())) {
                previous = action;
            }
        }
        assertFalse(next.perform(c, null), "nothing to step to before the chart is on screen");
        paint(c);
        assertTrue(next.perform(c, null));
        assertTrue(next.perform(c, null), "over the day without a value");
        assertFalse(next.perform(c, null), "there is none after the last");
        assertTrue(previous.perform(c, null));
        assertEquals(Arrays.asList(0, 2, 0), selections, "the listener hears of each step, as of a tap");
        c.setRotated(true);
        paint(c);
        assertTrue(next.perform(c, null));
        assertEquals(2, c.getSelection().getIndex());
    }

    @FormTest
    public void theSharedTooltipAndTheSelectionAreAtTheSameHour() {
        LineSeries use = new LineSeries("Use");
        use.setValues(5, 100, 3, Double.NaN);
        LineSeries solar = new LineSeries("Solar");
        solar.setValues(0, 20, 90, 40);
        Chart c = columns(new Chart().addSeries(use).addSeries(solar).setTooltipMode(Chart.TOOLTIP_SHARED));
        ChartContext ctx = paint(c);
        assertTrue(Double.isNaN(c.getTooltipX()));
        int y = ctx.getPlotY() + ctx.getPlotHeight() / 2;
        tap(c, Math.round(ctx.screenX(use, 2, 0)) - 20, y);
        assertEquals(2, c.getTooltipX());
        assertEquals(2, c.getSelection().getIndex());
        // the only line that has a value there
        tap(c, Math.round(ctx.screenX(use, 3, 0)), y);
        assertEquals("Solar", c.getSelection().getSeries().getName());
        c.pointerHover(new int[] {ctx.getPlotX()}, new int[] {y});
        assertEquals(0, c.getTooltipX());
        c.pointerHoverReleased(new int[] {0}, new int[] {0});
        assertEquals(3, c.getTooltipX(), "back at the selection when the mouse has left");
        c.setSelection(use, 1);
        assertEquals(1, c.getTooltipX());
        assertEquals(Arrays.asList(2, 3), selections, "listeners hear only of the user");
        c.setSelection(null, 0);
        assertTrue(Double.isNaN(c.getTooltipX()));
    }

    @FormTest
    public void aLinkedChartFollowsEveryMoveOfTheCrosshair() {
        LineSeries use = new LineSeries("Use");
        use.setValues(5, 100, 3);
        LineSeries other = new LineSeries("Other");
        other.setValues(1, 2, 3);
        Chart c = columns(new Chart().addSeries(use).setTooltipMode(Chart.TOOLTIP_SHARED));
        Chart linked = new Chart().addSeries(other).setTooltipMode(Chart.TOOLTIP_SHARED);
        c.syncWith(linked);
        ChartContext ctx = paint(c);
        c.setSelection(use, 1);
        assertEquals(1, linked.getTooltipX());
        c.pointerHover(new int[] {Math.round(ctx.screenX(use, 2, 0))}, new int[] {ctx.getPlotY() + 9});
        assertEquals(2, linked.getTooltipX());
        c.pointerHoverReleased(new int[] {0}, new int[] {0});
        assertEquals(1, linked.getTooltipX());
        c.setSelection(null, 0);
        assertTrue(Double.isNaN(linked.getTooltipX()));
    }

    @FormTest
    public void aTapBesideTheColumnsKeepsTheSelection() {
        BarSeries bars = new BarSeries("Use");
        bars.setValues(100, 1, 50);
        Chart c = columns(new Chart().addSeries(bars).setTitle("Week"));
        paint(c);
        c.setSelection(bars, 1);
        tap(c, 2, 2);
        assertEquals(1, c.getSelection().getIndex());
        assertTrue(selections.isEmpty());
    }

    @FormTest
    public void aDragAlongTheRowsOfARotatedChartMovesTheSelection() {
        BarSeries bars = new BarSeries("Use");
        bars.setValues(100, 60, 50);
        Chart c = columns(new Chart().addSeries(bars));
        c.setRotated(true);
        c.setTooltipMode(Chart.TOOLTIP_NONE);
        ChartContext ctx = paint(c);
        int x = ctx.getPlotX() + 20;
        int first = Math.round(ctx.screenY(bars, 0, 0));
        int last = Math.round(ctx.screenY(bars, 2, 0));
        c.pointerPressed(x, first);
        c.pointerDragged(new int[] {x}, new int[] {(first + last) / 2});
        c.pointerDragged(new int[] {x}, new int[] {last});
        c.pointerReleased(x, last);
        assertEquals(Arrays.asList(1, 2), selections);
    }

    @FormTest
    public void theSelectionKeepsItsValueWhenTheDataMovesOn() {
        LineSeries line = new LineSeries("Use");
        line.setData(new double[] {10, 11, 12}, new double[] {1, 2, 3});
        Chart c = columns(new Chart().setXAxis(new NumberAxis(Axis.BOTTOM)).addSeries(line));
        c.setTooltipMode(Chart.TOOLTIP_NONE);
        paint(c);
        c.setSelection(line, 1);
        line.setData(new double[] {11, 12, 13}, new double[] {2, 3, 4});
        assertEquals(11, c.getSelection().getX());
        assertEquals(0, c.getSelection().getIndex());
        ChartContext ctx = paint(c);
        tap(c, Math.round(ctx.screenX(line, 12, 0)), ctx.getPlotY() + 5);
        assertEquals(12, c.getSelection().getX(), "the point that has the old index of the selected one");
    }

    @FormTest
    public void aSelectionMadeBeforeTheFirstPaintIsInThatPaint() {
        final List<Integer> seen = new ArrayList<Integer>();
        BarSeries bars = new BarSeries("Use") {
            @Override
            public void paint(ChartContext ctx) {
                seen.add(getChart().getSelection() == null ? -1 : getChart().getSelection().getIndex());
                super.paint(ctx);
            }
        };
        bars.setValues(100, 60, 50);
        Chart c = columns(new Chart().addSeries(bars));
        c.setSelection(bars, 1);
        paint(c);
        assertEquals(Arrays.asList(1), seen);
    }

    @FormTest
    public void theNearerSideOfAGapIsSelected() {
        LineSeries line = new LineSeries("Use");
        line.setData(new double[] {0, 99, 100, 101}, new double[] {1, Double.NaN, Double.NaN, 1});
        assertEquals(3, line.nearestIndexOfX(99));
        assertEquals(0, line.nearestIndexOfX(20));
        line.setData(new double[] {0, 1, 2}, new double[] {Double.NaN, Double.NaN, 5});
        assertEquals(2, line.nearestIndexOfX(0));
        line.setData(new double[] {0, 1}, new double[] {Double.NaN, Double.NaN});
        assertEquals(-1, line.nearestIndexOfX(0));
    }

    @FormTest
    public void aSeriesPutBackOnScreenHasTheColourOfTheThemeNow() {
        LineSeries line = new LineSeries("Use");
        line.setValues(1, 2);
        line.setUIID("EnergyUse");
        Chart c = new Chart().addSeries(line);
        Form f = new Form("Chart", new BorderLayout());
        f.add(BorderLayout.CENTER, c);
        f.show();
        int before = line.getColor();
        c.remove();
        Hashtable theme = new Hashtable();
        theme.put("EnergyUse.fgColor", "abcdef");
        UIManager.getInstance().addThemeProps(theme);
        assertTrue(before != 0xabcdef);
        f.add(BorderLayout.CENTER, c);
        f.revalidate();
        assertEquals(0xabcdef, line.getColor());
    }

    @FormTest
    public void aGaugeSelectedBeforeItsFirstPaintIsWhereItWasPainted() {
        GaugeSeries gauge = new GaugeSeries("Load", 0, 100);
        gauge.setValue(40);
        Chart c = new Chart().addSeries(gauge);
        c.setAnimationDuration(0);
        c.setSelection(gauge, 0);
        ChartContext ctx = paint(c);
        ChartPoint painted = gauge.getPoint(ctx, 0);
        assertTrue(painted.getScreenX() > 0);
        assertEquals(painted.getScreenX(), c.getSelection().getScreenX());
        assertEquals(painted.getScreenY(), c.getSelection().getScreenY());
    }

    @FormTest
    public void ticksEndWhereTheAxisDoes() {
        NumberAxis axis = new NumberAxis(Axis.LEFT);
        axis.setRange(0.0, 500.0).setDataBounds(0, 500);
        assertArrayEquals(new double[] {0, 100, 200, 300, 400, 500}, axis.ticks(6), 1e-9);
        assertArrayEquals(new double[] {0, 250, 500}, axis.ticks(4), 1e-9);
        axis.setRange(0.0, 23.0).setDataBounds(0, 23);
        assertArrayEquals(new double[] {0, 5, 10, 15, 20}, axis.ticks(6), 1e-9, "no round step ends at 23");
        axis.setTickStep(3);
        assertArrayEquals(new double[] {0, 3, 6, 9, 12, 15, 18, 21}, axis.ticks(8), 1e-9);
        assertArrayEquals(new double[] {0, 6, 12, 18}, axis.ticks(7), 1e-9);
        axis.setRange(0.0, 10000.0).setDataBounds(0, 10000);
        axis.setTickStep(2000);
        assertArrayEquals(new double[] {0, 2000, 4000, 6000, 8000, 10000}, axis.ticks(6), 1e-9);
        assertArrayEquals(new double[] {0, 5000, 10000}, axis.ticks(4), 1e-9, "the end keeps its number");
        axis.setTickStep(3);
        axis.setRange(-0.5, 23.5).setDataBounds(0, 23);
        assertArrayEquals(new double[] {0, 12}, axis.ticks(3), 1e-9);
        NumberAxis huge = new NumberAxis(Axis.LEFT);
        huge.setRange(0.0, Double.MAX_VALUE).setDataBounds(0, 1);
        huge.setTickStep(Math.nextUp(Double.MAX_VALUE / 2));
        double[] hugeTicks = huge.ticks(3);
        assertTrue(hugeTicks.length > 1, "an axis up to the largest number has its numbers");
        for (double tick : hugeTicks) {
            assertTrue(tick <= Double.MAX_VALUE);
        }
        axis.setVisibleRange(4, 5);
        assertTrue(axis.ticks(5).length > 1, "between two steps they are automatic");
        axis.setVisibleRange(4, 7);
        assertTrue(axis.ticks(5).length > 1, "and where only one step is in view");
    }

    @FormTest
    public void aMarkedPointIsOnTheAxisAndPainted() {
        LineSeries line = new LineSeries("Use");
        line.setValues(1, 4, 2);
        Chart c = columns(new Chart().addSeries(line).addAnnotation(Annotation.point(1, 9, "Peak").setColor(0x123456)));
        for (int i = 0; i < 2; i++) {
            c.setRotated(i == 1);
            paint(c);
            assertTrue(c.getYAxis().getVisibleMax() >= 9);
        }
        c.addAnnotation(Annotation.point(Double.NaN, 1, "nowhere")).addAnnotation(Annotation.point(1, 2, null));
        paint(c);
    }

    @FormTest
    public void aSeriesTakesItsColourFromAStyle() {
        LineSeries line = new LineSeries("Use");
        line.setValues(1, 2);
        Chart c = new Chart().addSeries(line);
        line.setUIID("EnergyUse");
        assertEquals(c.getUIManager().getComponentStyle("EnergyUse").getFgColor(), line.getColor());
        line.setColor(0x123456);
        assertEquals(0x123456, line.getColor());

        Hashtable theme = new Hashtable();
        theme.put("EnergyUse.fgColor", "abcdef");
        final UIManager own = UIManager.createInstance();
        own.setThemeProps(theme);
        LineSeries moved = new LineSeries("Moved");
        moved.setUIID("EnergyUse");
        Chart themed = new Chart() {
            @Override
            public UIManager getUIManager() {
                return own;
            }
        };
        themed.addSeries(moved);
        assertEquals(0xabcdef, moved.getColor());
        themed.removeSeries(moved);
        assertEquals(UIManager.getInstance().getComponentStyle("EnergyUse").getFgColor(), moved.getColor());
    }

    @FormTest
    public void theNumberOfAFullBarHasRoomAboveIt() {
        BarSeries bars = new BarSeries("Use");
        bars.setValues(500, 100);
        Chart c = new Chart().addSeries(bars);
        c.setAnimationDuration(0);
        c.getYAxis().setRange(0.0, 500.0);
        int before = paint(c).getPlotY();
        bars.setShowValues(true);
        ChartContext ctx = paint(c);
        assertTrue(ctx.getPlotY() > before);
        assertTrue(ctx.getPlotY() - c.getY() >= ctx.getFont().getHeight());
        bars.setValues(200, 100);
        assertEquals(before, paint(c).getPlotY(), "a low bar needs none");
    }

    @FormTest
    public void theColourBehindATransparentChartIsThatOfItsParent() {
        Chart c = new Chart().addSeries(new LineSeries("Use").setValues(1, 2));
        c.getAllStyles().setBgTransparency(0);
        Container parent = new Container(new BorderLayout());
        parent.getAllStyles().setBgTransparency(255);
        parent.getAllStyles().setBgColor(0x123456);
        parent.add(BorderLayout.CENTER, c);
        assertEquals(0x123456, paint(c).getBackgroundColor());
        c.getAllStyles().setBgTransparency(255);
        c.getAllStyles().setBgColor(0x654321);
        assertEquals(0x654321, paint(c).getBackgroundColor());
        parent.getAllStyles().setBgColor(0xffffff);
        c.getAllStyles().setBgTransparency(51);
        c.getAllStyles().setBgColor(0);
        assertEquals(0xcccccc, paint(c).getBackgroundColor(), "a fifth of black over white");
    }

    /// The widest name was measured with the others and cost a chart a second name that had room.
    @FormTest
    public void aWideNameThatIsLeftOutTakesNoRoom() {
        boolean between = false;
        for (int width = 60; width < 400; width += 4) {
            Chart c = new Chart().setXAxis(new CategoryAxis(Axis.BOTTOM, "Start", "Sales", "Returned goods", "Costs", "Tax", "Net"));
            c.addSeries(new BarSeries("b").setData(null, new double[]{5, 6, 1, 4, 2, 3}));
            c.setAnimationDuration(0);
            c.setWidth(width);
            c.setHeight(300);
            implementation.setRecordDrawnStrings(true);
            try {
                c.paint(Image.createImage(width, 300).getGraphics());
                List<String> drawn = new ArrayList<String>();
                for (Object[] d : implementation.getDrawnStrings()) {
                    if (Character.isLetter(((String) d[0]).charAt(0))) {
                        drawn.add((String) d[0]);
                    }
                }
                Font f = c.getLastContext().getFont();
                int gap = Math.max(2, f.getHeight() / 2);
                int half = c.getLastContext().getPlotWidth() / 2;
                int costs = f.stringWidth("Costs");
                // the first name is moved in from the edge, towards the other one
                int from = c.getLastContext().getPlotWidth() * 7 / 12 - costs / 2;
                if (half >= Math.max(f.stringWidth("Start"), costs) + gap && from >= f.stringWidth("Start") + 2 * gap) {
                    assertTrue(drawn.size() > 1, width + " wide shows " + drawn);
                    between |= half < f.stringWidth("Returned goods") + gap;
                }
            } finally {
                implementation.setRecordDrawnStrings(false);
            }
        }
        assertTrue(between, "no width had room for the short names alone");
    }
}
