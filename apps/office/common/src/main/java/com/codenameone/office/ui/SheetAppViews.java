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
package com.codenameone.office.ui;

import com.codename1.spreadsheet.SheetTable;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The board and calendar screens of a sheet app: a kanban of the records laid out in lanes
/// by a choice column, where dragging a card to another lane writes that lane into the
/// card's cell, and a month grid of the records by a date column.
public final class SheetAppViews {
    private static final String LANE = "cn1SheetAppLane";
    private static final String[] WEEKDAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    private final SheetTable table;
    private final SheetTable.Role role;
    private final String user;

    /// Views of a table as a role and user sees it.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    ///
    /// - `role`: the role, or null for every column and record
    ///
    /// - `user`: the user, for a role that sees only its own records
    public SheetAppViews(SheetTable table, SheetTable.Role role, String user) {
        this.table = table;
        this.role = role;
        this.user = user;
    }

    /// The lanes of a board: every choice of the column in order, empty or not, and then any
    /// other value the records hold, each with the records in it.
    ///
    /// #### Parameters
    ///
    /// - `column`: a choice column
    ///
    /// #### Returns
    ///
    /// lane to record indexes
    public Map<String, List<Integer>> lanes(String column) {
        return table.groupBy(table.search(role, user, ""), column);
    }

    /// Moves a card to a lane, writing the lane into the record's cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the record
    ///
    /// - `column`: the board's column
    ///
    /// - `lane`: the lane it now stands in
    ///
    /// #### Returns
    ///
    /// null when moved, or why the record refused the value
    public String move(int row, String column, String lane) {
        if (role != null && !role.canEdit(column)) {
            return "You cannot change " + column;
        }
        Map<String, Object> values = new LinkedHashMap<String, Object>(table.getRow(row));
        values.put(column, lane);
        List<String> errors = table.validate(values);
        if (!errors.isEmpty()) {
            return errors.get(0);
        }
        table.update(row, values);
        return null;
    }

    /// The days of a month grid, Monday first, six weeks of seven: the day of the month in
    /// each cell, or 0 for a cell outside the month.
    ///
    /// #### Parameters
    ///
    /// - `year`: the year
    ///
    /// - `month`: the month, 1 for January
    ///
    /// #### Returns
    ///
    /// 42 day numbers
    public static int[] monthGrid(int year, int month) {
        int[] cells = new int[42];
        int first = weekday(year, month, 1);
        int days = daysIn(year, month);
        for (int d = 1; d <= days; d++) {
            cells[first + d - 1] = d;
        }
        return cells;
    }

    /// The records on each day of a month, keyed by day of the month.
    ///
    /// #### Parameters
    ///
    /// - `column`: a date column
    ///
    /// - `year`: the year
    ///
    /// - `month`: the month, 1 for January
    ///
    /// #### Returns
    ///
    /// day to record indexes, only days with records
    public Map<Integer, List<Integer>> month(String column, int year, int month) {
        String prefix = pad(year, 4) + "-" + pad(month, 2) + "-";
        Map<Integer, List<Integer>> out = new LinkedHashMap<Integer, List<Integer>>();
        for (Map.Entry<String, List<Integer>> e : table.byDay(table.search(role, user, ""), column).entrySet()) {
            String k = e.getKey();
            if (k.length() != 10 || !k.startsWith(prefix)) {
                continue;
            }
            int day = (k.charAt(8) - '0') * 10 + (k.charAt(9) - '0');
            if (day >= 1 && day <= 31) {
                out.put(Integer.valueOf(day), e.getValue());
            }
        }
        return out;
    }

    /// The board: a lane per value of the column, each card draggable onto another lane.
    ///
    /// #### Parameters
    ///
    /// - `column`: a choice column
    ///
    /// - `titleColumn`: the column a card shows
    ///
    /// #### Returns
    ///
    /// the board
    public Container createBoard(final String column, final String titleColumn) {
        final Container board = new Container(new GridLayout(1, Math.max(1, lanes(column).size())));
        fillBoard(board, column, titleColumn);
        return board;
    }

    private void fillBoard(final Container board, final String column, final String titleColumn) {
        board.removeAll();
        Map<String, List<Integer>> lanes = lanes(column);
        board.setLayout(new GridLayout(1, Math.max(1, lanes.size())));
        for (Map.Entry<String, List<Integer>> e : lanes.entrySet()) {
            final String lane = e.getKey();
            Container box = new Container(BoxLayout.y());
            box.putClientProperty(LANE, lane);
            box.setDropTarget(true);
            Label head = new Label(lane.length() == 0 ? "(none)" : lane + " (" + e.getValue().size() + ")");
            head.putClientProperty(LANE, lane);
            box.add(head);
            for (Integer r : e.getValue()) {
                final int row = r.intValue();
                Object title = table.getRow(row).get(titleColumn);
                Button card = new Button(title == null ? "" : String.valueOf(title));
                card.setDraggable(true);
                card.addDropListener(evt -> {
                    String to = laneOf(evt.getDropTarget());
                    if (to != null && !to.equals(lane)) {
                        evt.consume();
                        move(row, column, to);
                        fillBoard(board, column, titleColumn);
                    }
                });
                box.add(card);
            }
            board.add(box);
        }
        board.revalidate();
    }

    private static String laneOf(Component c) {
        for (Component at = c; at != null; at = at.getParent()) {
            Object v = at.getClientProperty(LANE);
            if (v instanceof String) {
                return (String) v;
            }
        }
        return null;
    }

    /// The month grid, the records of each day listed in its cell.
    ///
    /// #### Parameters
    ///
    /// - `column`: a date column
    ///
    /// - `titleColumn`: the column an entry shows
    ///
    /// - `year`: the year
    ///
    /// - `month`: the month, 1 for January
    ///
    /// #### Returns
    ///
    /// the calendar
    public Container createCalendar(String column, String titleColumn, int year, int month) {
        Container grid = new Container(new GridLayout(7, 7));
        for (String w : WEEKDAYS) {
            grid.add(new Label(w));
        }
        Map<Integer, List<Integer>> days = month(column, year, month);
        for (int d : monthGrid(year, month)) {
            Container cell = new Container(BoxLayout.y());
            if (d > 0) {
                cell.add(new Label(String.valueOf(d)));
                List<Integer> rows = days.get(Integer.valueOf(d));
                for (Integer r : rows == null ? new ArrayList<Integer>() : rows) {
                    Object title = table.getRow(r.intValue()).get(titleColumn);
                    cell.add(new Label(title == null ? "" : String.valueOf(title)));
                }
            }
            grid.add(cell);
        }
        return grid;
    }

    // 0 for Monday through 6 for Sunday (Sakamoto's method)
    static int weekday(int year, int month, int day) {
        int[] t = {0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4};
        int y = month < 3 ? year - 1 : year;
        int sundayFirst = (y + y / 4 - y / 100 + y / 400 + t[month - 1] + day) % 7;
        return (sundayFirst + 6) % 7;
    }

    static int daysIn(int year, int month) {
        if (month == 2) {
            boolean leap = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
            return leap ? 29 : 28;
        }
        return month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31;
    }

    private static String pad(int v, int width) {
        StringBuilder b = new StringBuilder();
        b.append(v);
        while (b.length() < width) {
            b.insert(0, '0');
        }
        return b.toString();
    }
}
