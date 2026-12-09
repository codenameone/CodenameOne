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
package com.codename1.settings;

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.spinner.Picker;

import java.util.ArrayList;
import java.util.List;

/// The settings screen `Settings#show()` opens: every registered setting the
/// user may see, grouped into sections, each with the control its type calls
/// for. A change is stored the moment it is made; there is no save button.
///
/// The screen styles itself with the UIIDs `SettingsGroupHeader`,
/// `SettingsTitle`, `SettingsDescription` and `SettingsRow` when the theme
/// defines them, and with the theme's list text styles otherwise.
///
/// An application rarely needs this class directly; it is public so the screen
/// can be shown from a custom command or filtered from code.
public class SettingsForm extends Form {
    private final Form previous;
    private final Container list;
    private boolean advanced;
    private String filter = "";
    private int versionTaps;

    /// Creates the screen.
    ///
    /// #### Parameters
    ///
    /// - `previous`: the form its back command returns to, or null for none
    public SettingsForm(Form previous) {
        super(Settings.getTitle(), new BorderLayout());
        this.previous = previous;
        list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        add(BorderLayout.CENTER, list);
        if (getToolbar() == null) {
            setToolbar(new Toolbar());
            // A toolbar installed after the constructor starts out without the title.
            setTitle(Settings.getTitle());
        }
        if (previous != null) {
            getToolbar().setBackCommand(new Command("") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    Form p = SettingsForm.this.previous;
                    p.showBack();
                }
            });
        }
        getToolbar().addSearchCommand(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                Object src = evt.getSource();
                String text = src instanceof String ? (String) src : "";
                setFilter(text);
            }
        });
        rebuild();
    }

    /// Shows only the settings whose title, description or group contains
    /// `text`, ignoring case. Empty shows all of them.
    public void setFilter(String text) {
        filter = text == null ? "" : text;
        rebuild();
    }

    /// Whether advanced settings are shown.
    public boolean isShowAdvanced() {
        return advanced;
    }

    /// Shows or hides the advanced settings.
    public void setShowAdvanced(boolean show) {
        advanced = show;
        rebuild();
    }

    /// Rebuilds the list from the registry, for after settings were added or
    /// the unlock state changed.
    public final void rebuild() {
        list.removeAll();
        List<Setting> all = Settings.getAll();
        List<String> groups = new ArrayList<String>();
        boolean anyAdvanced = false;
        for (int i = 0; i < all.size(); i++) {
            Setting s = all.get(i);
            if (s.getVisibility() == Setting.VISIBILITY_ADVANCED) {
                anyAdvanced = true;
            }
            String g = s.getGroup();
            if (!groups.contains(g)) {
                groups.add(g);
            }
        }
        for (int gi = 0; gi < groups.size(); gi++) {
            String g = groups.get(gi);
            List<Setting> rows = rowsOf(all, g);
            if (rows.isEmpty()) {
                continue;
            }
            if (g != null) {
                list.add(label(g, "SettingsGroupHeader", "MultiLine2"));
            }
            for (int i = 0; i < rows.size(); i++) {
                list.add(row(rows.get(i)));
            }
        }
        if (anyAdvanced && filter.length() == 0) {
            final Switch sw = new Switch();
            sw.setValue(advanced);
            sw.addChangeListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    setShowAdvanced(sw.isValue());
                }
            });
            list.add(rowOf("Show advanced settings", null, sw));
        }
        if (Settings.isDebugUnlocked() && filter.length() == 0
                && Settings.getDebugUnlock().getMode() == DebugUnlock.TAPS) {
            Button hide = new Button("Hide debug settings");
            hide.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    Settings.setDebugUnlocked(false);
                    rebuild();
                }
            });
            list.add(rowOf(null, null, hide));
        }
        list.add(versionRow());
        if (isInitialized()) {
            revalidate();
        }
    }

    private List<Setting> rowsOf(List<Setting> all, String group) {
        List<Setting> out = new ArrayList<Setting>();
        for (int i = 0; i < all.size(); i++) {
            Setting s = all.get(i);
            boolean sameGroup = group == null ? s.getGroup() == null : group.equals(s.getGroup());
            if (sameGroup && Settings.isVisible(s, advanced || filter.length() > 0) && matches(s)) {
                // Insertion keeps the registration order between equal orders.
                int at = out.size();
                while (at > 0 && out.get(at - 1).getOrder() > s.getOrder()) {
                    at--;
                }
                out.add(at, s);
            }
        }
        return out;
    }

    private boolean matches(Setting s) {
        if (filter.length() == 0) {
            return true;
        }
        return contains(s.getTitle()) || contains(s.getDescription()) || contains(s.getGroup());
    }

    private boolean contains(String text) {
        if (text == null) {
            return false;
        }
        int n = filter.length();
        for (int i = 0; i + n <= text.length(); i++) {
            if (text.regionMatches(true, i, filter, 0, n)) {
                return true;
            }
        }
        return false;
    }

    private static Label label(String text, String uiid, String fallback) {
        Label l = new Label(text);
        l.setUIID(uiid(uiid, fallback));
        return l;
    }

    private static String uiid(String preferred, String fallback) {
        return UIManager.getInstance().isThemeStyleDefined(preferred) ? preferred : fallback;
    }

    private Container rowOf(String title, String description, Component control) {
        Container text = new Container(BoxLayout.y());
        if (title != null) {
            text.add(label(title, "SettingsTitle", "MultiLine1"));
        }
        if (description != null && description.length() > 0) {
            SpanLabel d = new SpanLabel(description);
            d.setTextUIID(uiid("SettingsDescription", "MultiLine2"));
            text.add(d);
        }
        Container row = new Container(new BorderLayout());
        String rowUiid = uiid("SettingsRow", "Container");
        row.setUIID(rowUiid);
        if (!"SettingsRow".equals(rowUiid)) {
            // No theme styles the rows: keep controls off the screen edge.
            row.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS);
            row.getAllStyles().setPadding(0, 0, 1, 2);
        }
        row.add(BorderLayout.CENTER, text);
        if (control != null) {
            row.add(title == null ? BorderLayout.CENTER : BorderLayout.EAST, control);
        }
        return row;
    }

    /// The row for one setting. Private because the constructor builds the
    /// rows: an override would run before the subclass is constructed.
    private Component row(Setting s) {
        String description = s.getDescription();
        if (s.isRequiresRestart()) {
            description = description == null || description.length() == 0
                    ? "Takes effect after a restart"
                    : description + " (takes effect after a restart)";
        }
        if (s instanceof BooleanSetting) {
            return rowOf(s.getTitle(), description, booleanControl((BooleanSetting) s));
        }
        if (s instanceof ChoiceSetting) {
            return rowOf(s.getTitle(), description, choiceControl((ChoiceSetting) s));
        }
        if (s instanceof IntSetting) {
            return rowOf(s.getTitle(), description, intControl((IntSetting) s));
        }
        if (s instanceof DoubleSetting) {
            return rowOf(s.getTitle(), description, doubleControl((DoubleSetting) s));
        }
        if (s instanceof TextSetting) {
            Container r = rowOf(s.getTitle(), description, null);
            Container stack = new Container(BoxLayout.y());
            stack.setUIID(uiid("SettingsRow", "Container"));
            stack.add(r).add(textControl((TextSetting) s));
            return stack;
        }
        if (s instanceof ActionSetting) {
            Button b = new Button(s.getTitle());
            b.addActionListener(new RunAction((ActionSetting) s));
            return rowOf(null, description, b);
        }
        return rowOf(s.getTitle(), description, new Label(s.getValueAsString()));
    }

    private static Component booleanControl(final BooleanSetting s) {
        final Switch sw = new Switch();
        sw.setValue(s.get());
        sw.addChangeListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                s.set(sw.isValue());
            }
        });
        return sw;
    }

    private static Component choiceControl(final ChoiceSetting s) {
        final Picker p = new Picker();
        p.setType(Display.PICKER_TYPE_STRINGS);
        String[] labels = new String[s.getChoiceCount()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = s.getChoiceLabel(i);
        }
        p.setStrings(labels);
        p.setSelectedStringIndex(s.getSelectedIndex());
        p.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                int i = p.getSelectedStringIndex();
                if (i >= 0) {
                    s.set(s.getChoiceValue(i));
                }
            }
        });
        return p;
    }

    private static Component intControl(final IntSetting s) {
        // In long: an unbounded int setting spans the whole int range.
        long span = ((long) s.getMax() - (long) s.getMin()) / s.getStep() + 1;
        if (span <= 1000) {
            int count = (int) span;
            final Picker p = new Picker();
            p.setType(Display.PICKER_TYPE_STRINGS);
            String[] values = new String[count];
            for (int i = 0; i < count; i++) {
                values[i] = String.valueOf(s.getMin() + i * s.getStep());
            }
            p.setStrings(values);
            p.setSelectedString(String.valueOf(s.get()));
            p.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    int i = p.getSelectedStringIndex();
                    if (i >= 0) {
                        s.set(s.getMin() + i * s.getStep());
                    }
                }
            });
            return p;
        }
        final TextField t = new TextField(String.valueOf(s.get()), "", 8, TextArea.NUMERIC);
        t.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                try {
                    s.set(Integer.parseInt(t.getText().trim()));
                } catch (NumberFormatException e) {
                    // Not a number: put the stored value back.
                }
                t.setText(String.valueOf(s.get()));
            }
        });
        return t;
    }

    private static Component doubleControl(final DoubleSetting s) {
        final TextField t = new TextField(String.valueOf(s.get()), "", 8, TextArea.DECIMAL);
        t.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                try {
                    s.set(Double.parseDouble(t.getText().trim()));
                } catch (NumberFormatException e) {
                    // Not a number: put the stored value back.
                }
                t.setText(String.valueOf(s.get()));
            }
        });
        return t;
    }

    private static Component textControl(final TextSetting s) {
        String v = s.get();
        final TextField t = new TextField(v == null ? "" : v, "", 20, s.getConstraint());
        t.addDataChangedListener(new com.codename1.ui.events.DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                s.set(t.getText());
            }
        });
        return t;
    }

    private Component versionRow() {
        Button version = new Button(Settings.getVersionText());
        version.setUIID(uiid("SettingsDescription", "MultiLine2"));
        version.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                versionTapped();
            }
        });
        return version;
    }

    private void versionTapped() {
        DebugUnlock policy = Settings.getDebugUnlock();
        if (policy.getMode() != DebugUnlock.TAPS || Settings.isDebugUnlocked()) {
            return;
        }
        versionTaps++;
        if (versionTaps < policy.getTaps()) {
            return;
        }
        versionTaps = 0;
        String code = policy.getPasscode();
        if (code != null) {
            TextField entry = new TextField("", "Passcode", 12, TextArea.PASSWORD);
            Command ok = new Command("OK");
            Command picked = Dialog.show("Debug settings", entry, ok, new Command("Cancel"));
            if (!ok.equals(picked) || !code.equals(entry.getText())) {
                return;
            }
        }
        Settings.setDebugUnlocked(true);
        rebuild();
    }

    /// Runs an action setting; static so the button does not hold the form.
    private static final class RunAction implements ActionListener {
        private final ActionSetting action;

        RunAction(ActionSetting action) {
            this.action = action;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            action.run();
        }
    }
}
