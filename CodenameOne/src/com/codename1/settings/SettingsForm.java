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
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.spinner.Picker;

import java.util.ArrayList;
import java.util.List;

/// The settings screen `Settings#show()` opens: every registered setting the
/// user may see, grouped into sections, each with the control its type calls
/// for. A change is stored the moment it is made; there is no save button.
///
/// Every row has the same shape: title and description on the left, the
/// control on the right. A choice or a number shows its value with a chevron
/// and opens a picker, or a dialog for free text, when the row is tapped.
///
/// The screen styles itself with the UIIDs `SettingsGroupHeader`,
/// `SettingsTitle`, `SettingsDescription`, `SettingsValue`, `SettingsAction`,
/// `SettingsVersion` and `SettingsRow` when the theme defines them, and with
/// the theme's list text styles and its own spacing otherwise.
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
        for (Setting s : all) {
            if (s.getVisibility() == Setting.VISIBILITY_ADVANCED) {
                anyAdvanced = true;
            }
            String g = s.getGroup();
            if (!groups.contains(g)) {
                groups.add(g);
            }
        }
        for (String g : groups) {
            List<Setting> rows = rowsOf(all, g);
            if (rows.isEmpty()) {
                continue;
            }
            if (g != null) {
                list.add(groupHeader(g));
            }
            for (Setting s : rows) {
                list.add(row(s));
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
            Button hide = actionButton("Hide debug settings");
            hide.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    Settings.setDebugUnlocked(false);
                    rebuild();
                }
            });
            list.add(rowOf(hide, null, null));
        }
        list.add(versionRow());
        if (isInitialized()) {
            revalidate();
        }
    }

    private List<Setting> rowsOf(List<Setting> all, String group) {
        List<Setting> out = new ArrayList<Setting>();
        for (Setting s : all) {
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

    /// True when the theme styles `uiid` itself, so the screen must not
    /// override its spacing.
    private static boolean themed(String uiid) {
        return UIManager.getInstance().isThemeStyleDefined(uiid);
    }

    /// Sets padding in millimeters (`UNIT_TYPE_DIPS` is millimeters) and
    /// clears the margin, on every state.
    private static void space(Component c, float top, float bottom, float left, float right) {
        Style s = c.getAllStyles();
        s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        s.setPadding(top, bottom, left, right);
        s.setMargin(0, 0, 0, 0);
    }

    private static Label groupHeader(String text) {
        Label l = label(text, "SettingsGroupHeader", "MultiLine2");
        if (!themed("SettingsGroupHeader")) {
            // Aligned with the row text, with air above to separate groups.
            space(l, 3.5f, 1, ROW_SIDE, ROW_SIDE);
            l.getAllStyles().setFont(Font.createSystemFont(Font.FACE_SYSTEM,
                    Font.STYLE_BOLD, Font.SIZE_SMALL));
        }
        return l;
    }

    private static final float ROW_SIDE = 3;

    private Container rowOf(String title, String description, Component control) {
        return rowOf(title == null ? null : label(title, "SettingsTitle", "MultiLine1"),
                description, control);
    }

    /// One row: the title and description on the left, the control on the
    /// right and centered vertically. A row whose control is null and whose
    /// title is a button is tapped as a whole.
    private Container rowOf(Component title, String description, Component control) {
        Container text = new Container(BoxLayout.yCenter());
        if (title != null) {
            if (!themed("SettingsTitle")) {
                space(title, 0, 0, 0, 0);
            }
            text.add(title);
        }
        if (description != null && description.length() > 0) {
            SpanLabel d = new SpanLabel(description);
            d.setTextUIID(uiid("SettingsDescription", "MultiLine2"));
            if (!themed("SettingsDescription")) {
                space(d, title == null ? 0 : 0.5f, 0, 0, 0);
                space(d.getTextComponent(), 0, 0, 0, 0);
            }
            text.add(d);
        }
        Container row = new Container(new BorderLayout());
        row.setUIID(uiid("SettingsRow", "Container"));
        if (!themed("SettingsRow")) {
            space(row, 2, 2, ROW_SIDE, ROW_SIDE);
        }
        row.add(BorderLayout.CENTER, text);
        if (control != null) {
            Container east = FlowLayout.encloseRightMiddle(control);
            space(east, 0, 0, 2, 0);
            row.add(BorderLayout.EAST, east);
            if (control instanceof Button) {
                // The value buttons answer a tap anywhere on the row.
                row.setLeadComponent(control);
            }
        } else if (title instanceof Button) {
            row.setLeadComponent(title);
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
            return rowOf(s.getTitle(), description, textControl((TextSetting) s));
        }
        if (s instanceof ActionSetting) {
            Button b = actionButton(s.getTitle());
            b.addActionListener(new RunAction((ActionSetting) s));
            return rowOf(b, description, null);
        }
        return rowOf(s.getTitle(), description, new Label(s.getValueAsString()));
    }

    /// A row title that is itself the tap target, for actions.
    private static Button actionButton(String title) {
        Button b = new Button(title);
        b.setUIID(uiid("SettingsAction", "MultiLine1"));
        if (!themed("SettingsAction")) {
            space(b, 0, 0, 0, 0);
            b.getAllStyles().setAlignment(Component.LEFT);
        }
        return b;
    }

    /// Styles a value button: the current value in the secondary text style
    /// with a chevron after it, the way platform settings screens show a value
    /// that opens a chooser.
    private static void styleValue(Button b) {
        b.setUIID(uiid("SettingsValue", "MultiLine2"));
        if (!themed("SettingsValue")) {
            space(b, 0, 0, 0, 0);
        }
        b.setTextPosition(Component.LEFT);
        b.setGap(Display.getInstance().convertToPixels(1));
        b.setMaterialIcon(FontImage.MATERIAL_CHEVRON_RIGHT);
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
        styleValue(p);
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
            styleValue(p);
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
        return new EditValue(s, TextArea.NUMERIC);
    }

    private static Component doubleControl(final DoubleSetting s) {
        return new EditValue(s, TextArea.DECIMAL);
    }

    private static Component textControl(final TextSetting s) {
        return new EditValue(s, s.getConstraint());
    }

    /// A value that is edited in a dialog: numbers too wide for a picker,
    /// decimals and text. Showing the value in the row and editing it on tap
    /// keeps every row the same shape, as Android's and iOS's settings screens
    /// do, instead of a text field box in the middle of the list.
    private static final class EditValue extends Button {
        private final Setting setting;
        private final int constraint;

        EditValue(Setting setting, int constraint) {
            this.setting = setting;
            this.constraint = constraint;
            styleValue(this);
            refresh();
            addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    edit();
                }
            });
        }

        private void refresh() {
            String v = setting.getValueAsString();
            if (v == null || v.length() == 0) {
                setText("Not set");
            } else if ((constraint & TextArea.PASSWORD) != 0) {
                setText("********");
            } else {
                setText(v);
            }
        }

        private void edit() {
            String v = setting.getValueAsString();
            boolean secret = (constraint & TextArea.PASSWORD) != 0;
            TextField entry = new TextField(v == null || secret ? "" : v, setting.getTitle(), 20, constraint);
            Command ok = new Command("OK");
            Command clear = new Command("Clear");
            Command picked = secret
                    ? Dialog.show(setting.getTitle(), entry, ok, clear, new Command("Cancel"))
                    : Dialog.show(setting.getTitle(), entry, ok, new Command("Cancel"));
            if (secret && clear.equals(picked)) {
                ((TextSetting) setting).set("");
                refresh();
                return;
            }
            if (!ok.equals(picked)) {
                return;
            }
            String text = entry.getText().trim();
            if (secret && entry.getText().length() == 0) {
                // The field opens empty so the secret is never shown; OK on an
                // untouched field keeps it rather than erasing it. Clear erases.
                return;
            }
            try {
                if (setting instanceof IntSetting) {
                    ((IntSetting) setting).set(Integer.parseInt(text));
                } else if (setting instanceof DoubleSetting) {
                    ((DoubleSetting) setting).set(Double.parseDouble(text));
                } else if (setting instanceof TextSetting) {
                    ((TextSetting) setting).set(entry.getText());
                }
            } catch (NumberFormatException e) {
                // Not a number: the stored value stays.
            }
            refresh();
            Container parent = getParent();
            if (parent != null) {
                parent.revalidate();
            }
        }
    }

    private Component versionRow() {
        Button version = new Button(Settings.getVersionText());
        version.setUIID(uiid("SettingsVersion", "MultiLine2"));
        if (!themed("SettingsVersion")) {
            space(version, 4, 4, ROW_SIDE, ROW_SIDE);
            version.getAllStyles().setAlignment(Component.CENTER);
        }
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
