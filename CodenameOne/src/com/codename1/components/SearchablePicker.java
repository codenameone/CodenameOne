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

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Sheet;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.EventDispatcher;

/// A button that picks one value out of a long list -- a country, a currency, a time
/// zone -- through a sheet with a search field. Typing narrows the list to the
/// options that contain the text, ignoring case.
///
/// ```java
/// SearchablePicker currency = new SearchablePicker("Currency", "USD", "EUR", "GBP", "JPY");
/// currency.addActionListener(e -> Log.p("Picked " + currency.getSelected()));
/// ```
///
/// The button's UIID is `SearchablePicker`, falling back to `TextField`; each option
/// in the sheet is a `SearchablePickerItem`, falling back to `ListRenderer`.
public class SearchablePicker extends Button {
    private String[] options;
    private String selected;
    private String hint;
    private int maxShown = 200;
    private final EventDispatcher listeners = new EventDispatcher();

    /// A picker.
    ///
    /// #### Parameters
    ///
    /// - `hint`: the text shown while nothing is picked, and the sheet's title
    ///
    /// - `options`: the values to pick from
    public SearchablePicker(String hint, String... options) {
        this.hint = hint;
        if (options == null) {
            this.options = new String[0];
        } else {
            this.options = new String[options.length];
            System.arraycopy(options, 0, this.options, 0, options.length);
        }
        setUIID(getUIManager().isThemeStyleDefined("SearchablePicker") ? "SearchablePicker" : "TextField");
        setText(hint);
        super.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (evt.getSource() == SearchablePicker.this) { //NOPMD CompareObjectsWithEquals
                    evt.consume();
                    open();
                }
            }
        });
    }

    /// Replaces the options.
    ///
    /// #### Parameters
    ///
    /// - `options`: the values to pick from
    public void setOptions(String... options) {
        if (options == null) {
            this.options = new String[0];
        } else {
            // A copy, as getOptions hands out: the caller's array may change.
            String[] copy = new String[options.length];
            System.arraycopy(options, 0, copy, 0, options.length);
            this.options = copy;
        }
    }

    /// The options.
    ///
    /// #### Returns
    ///
    /// a copy of the values to pick from
    public String[] getOptions() {
        String[] copy = new String[options.length];
        System.arraycopy(options, 0, copy, 0, options.length);
        return copy;
    }

    /// The picked value.
    ///
    /// #### Returns
    ///
    /// the value, or null when nothing is picked
    public String getSelected() {
        return selected;
    }

    /// Picks a value without notifying listeners.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value, or null to clear
    public void setSelected(String value) {
        selected = value;
        setText(value == null ? hint : value);
    }

    /// Caps how many matches the sheet lists at once, so a list of thousands stays quick.
    ///
    /// #### Parameters
    ///
    /// - `max`: the most rows shown
    public void setMaxShown(int max) {
        maxShown = Math.max(1, max);
    }

    /// Listens for the user picking a value.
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

    /// Whether an option matches the search text. The default is a case-insensitive
    /// substring match; override it for prefix matching or aliases.
    ///
    /// #### Parameters
    ///
    /// - `option`: the option
    ///
    /// - `query`: the text typed
    ///
    /// #### Returns
    ///
    /// true to list the option
    protected boolean matches(String option, String query) {
        int ql = query.length();
        if (ql == 0) {
            return true;
        }
        for (int i = 0; i + ql <= option.length(); i++) {
            if (option.regionMatches(true, i, query, 0, ql)) {
                return true;
            }
        }
        return false;
    }

    private static final class Refill implements DataChangedListener {
        private final Runnable fill;

        Refill(Runnable fill) {
            this.fill = fill;
        }

        @Override
        public void dataChanged(int type, int index) {
            fill.run();
        }
    }

    /// Opens the search sheet.
    public void open() {
        final Sheet sheet = new Sheet(null, hint);
        final TextField search = new TextField();
        search.setHint("Search");
        final Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        sheet.getContentPane().setLayout(new BorderLayout());
        sheet.getContentPane().add(BorderLayout.NORTH, search);
        sheet.getContentPane().add(BorderLayout.CENTER, list);
        final String itemUiid = getUIManager().isThemeStyleDefined("SearchablePickerItem")
                ? "SearchablePickerItem" : "ListRenderer";
        final ActionListener pick = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                setSelected(((Button) evt.getComponent()).getText());
                sheet.back();
                listeners.fireActionEvent(new ActionEvent(SearchablePicker.this));
            }
        };
        final Runnable fill = new Runnable() {
            @Override
            public void run() {
                list.removeAll();
                String q = search.getText();
                int shown = 0;
                for (int i = 0; i < options.length && shown < maxShown; i++) {
                    if (matches(options[i], q)) {
                        Button b = new Button(options[i], itemUiid);
                        b.addActionListener(pick);
                        list.add(b);
                        shown++;
                    }
                }
                list.revalidate();
            }
        };
        search.addDataChangedListener(new Refill(fill));
        fill.run();
        sheet.show();
    }
}
