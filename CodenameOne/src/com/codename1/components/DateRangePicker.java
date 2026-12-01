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
package com.codename1.components;

import com.codename1.l10n.L10NManager;
import com.codename1.ui.Button;
import com.codename1.ui.Calendar;
import com.codename1.ui.Sheet;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.EventDispatcher;

import java.util.Date;

/// A button that picks a range of days: a hotel stay, a trip, a report period. A tap
/// opens a calendar in a sheet; the first day tapped is the start, the second the end,
/// and Done closes it. It is Material's date range picker.
///
/// ```java
/// DateRangePicker stay = new DateRangePicker();
/// stay.addActionListener(e -> Log.p(stay.getStart() + " to " + stay.getEnd()));
/// Form form = new Form("Book a stay", BoxLayout.y());
/// form.add(stay);
/// form.show();
/// ```
///
/// The button reads "start - end" in the device's short date format once a range is
/// picked, and the hint until then. The calendar is a `Calendar` with
/// `Calendar#setRangeSelectionEnabled(boolean)` on; the days of the range use the
/// `CalendarRangeDay` UIID. The button's UIID is `DateRangePicker`, falling back to
/// `TextField` so it looks like the other pickers of a form.
public class DateRangePicker extends Button {
    private Date start;
    private Date end;
    private String hint = "Select dates";
    private String sheetTitle = "Select dates";
    private String doneText = "Done";
    private final EventDispatcher listeners = new EventDispatcher();

    /// A picker with nothing picked.
    public DateRangePicker() {
        setUIID(getUIManager().isThemeStyleDefined("DateRangePicker") ? "DateRangePicker" : "TextField");
        updateText();
        super.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (evt.getSource() == DateRangePicker.this) { //NOPMD CompareObjectsWithEquals
                    evt.consume();
                    open();
                }
            }
        });
    }

    /// Opens the calendar sheet.
    public void open() {
        final Calendar cal = new Calendar();
        cal.setRangeSelectionEnabled(true);
        if (start != null) {
            cal.setRange(start, end);
            cal.setCurrentDate(start);
        }
        final Sheet sheet = new Sheet(null, sheetTitle);
        sheet.getContentPane().setLayout(new BorderLayout());
        sheet.getContentPane().add(BorderLayout.CENTER, cal);
        Button done = new Button(doneText,
                getUIManager().isThemeStyleDefined("RaisedButton") ? "RaisedButton" : "Button");
        done.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                Date s = cal.getRangeStart();
                Date e = cal.getRangeEnd();
                setRange(s, e == null ? s : e);
                sheet.back();
                listeners.fireActionEvent(new ActionEvent(DateRangePicker.this));
            }
        });
        sheet.getContentPane().add(BorderLayout.SOUTH, done);
        sheet.show();
    }

    /// Listens for the user confirming a range with Done.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    @Override
    public void addActionListener(ActionListener l) {
        listeners.addListener(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    @Override
    public void removeActionListener(ActionListener l) {
        listeners.removeListener(l);
    }

    /// Sets the range shown, without notifying listeners.
    ///
    /// #### Parameters
    ///
    /// - `start`: the first day, or null to clear the range
    ///
    /// - `end`: the last day; swapped with `start` when earlier
    public void setRange(Date start, Date end) {
        if (start != null && end != null && end.getTime() < start.getTime()) {
            Date t = start;
            start = end;
            end = t;
        }
        this.start = start;
        this.end = start == null ? null : end;
        updateText();
    }

    /// The first day of the range.
    ///
    /// #### Returns
    ///
    /// the start, or null when nothing is picked
    public Date getStart() {
        return start;
    }

    /// The last day of the range.
    ///
    /// #### Returns
    ///
    /// the end, or null when nothing is picked
    public Date getEnd() {
        return end;
    }

    /// Sets the text shown while nothing is picked.
    ///
    /// #### Parameters
    ///
    /// - `hint`: the hint
    public void setHint(String hint) {
        this.hint = hint;
        updateText();
    }

    /// Sets the sheet's title and the text of its Done button.
    ///
    /// #### Parameters
    ///
    /// - `title`: the sheet title
    ///
    /// - `done`: the button text
    public void setSheetTexts(String title, String done) {
        sheetTitle = title;
        doneText = done;
    }

    private void updateText() {
        if (start == null) {
            setText(hint);
            return;
        }
        L10NManager l = L10NManager.getInstance();
        setText(l.formatDateShortStyle(start) + " - " + l.formatDateShortStyle(end));
    }
}
