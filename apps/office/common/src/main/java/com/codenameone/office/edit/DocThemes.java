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

import com.codename1.io.Preferences;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DesignSystem;
import com.codename1.wordprocessing.DocTheme;
import com.codename1.wordprocessing.DocumentDesigner;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The Design tab's document formatting: theme, colours, fonts, style set, paragraph spacing,
/// effects, and saving the result as the default for new documents.
final class DocThemes {
    /// The preference holding the default theme of new documents, as `DocTheme#encode` wrote
    /// it; `PartKind#empty` reads it.
    static final String DEFAULT_KEY = com.codenameone.office.model.PartKind.DEFAULT_THEME_KEY;

    private static final String DESIGN = "Design";
    private static final String GROUP = "Document formatting";

    private final DocumentView view;

    DocThemes(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        String[] fonts = fontLabels();
        set.add(pick("design.theme", "Themes", FontImage.MATERIAL_STYLE, DocTheme.presetNames(), this::theme));
        set.add(new OfficeCommand("design.wizard", DESIGN, GROUP, "Design wizard", FontImage.MATERIAL_AUTO_FIX_HIGH,
                a -> DesignWizard.show(view.getModel())).arg(join(designNames()), this::design));
        set.add(pick("design.themeColors", "Colors", FontImage.MATERIAL_PALETTE, DocTheme.presetNames(),
                this::colors));
        set.add(pick("design.themeFonts", "Fonts", FontImage.MATERIAL_FONT_DOWNLOAD, fonts, this::fonts));
        set.add(pick("design.styleSet", "Style set", FontImage.MATERIAL_AUTO_AWESOME, DocTheme.styleSets(),
                this::styleSet));
        set.add(pick("design.paragraphSpacing", "Paragraph spacing", FontImage.MATERIAL_FORMAT_LINE_SPACING,
                DocTheme.spacings(), this::spacing));
        set.add(pick("design.effects", "Effects", FontImage.MATERIAL_COLOR_LENS, DocTheme.effectNames(),
                this::effects));
        set.add(new OfficeCommand("design.setDefault", DESIGN, GROUP, "Set as default", FontImage.MATERIAL_SAVE,
                a -> {
                    setDefault(null);
                    Ask.tell("Set as default", "New documents will use the " + current().name
                            + " theme with these settings.");
                }).arg("any value saves the default", this::setDefault));
    }

    private OfficeCommand pick(String id, String label, char icon, String[] labels,
            OfficeCommand.ArgAction apply) {
        return new OfficeCommand(id, DESIGN, GROUP, label, icon, a -> choose(a, label, labels, apply))
                .arg(join(labels), apply);
    }

    private static void choose(Component anchor, String title, String[] labels, OfficeCommand.ArgAction apply) {
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < acts.length; i++) {
            final String v = labels[i];
            acts[i] = () -> {
                String error = apply.run(v);
                if (error != null) {
                    Ask.tell(title, error);
                }
            };
        }
        Ask.choose(anchor, title, labels, -1, acts);
    }

    private static String join(String[] values) {
        StringBuilder b = new StringBuilder();
        for (String v : values) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(v);
        }
        return b.toString();
    }

    private static String[] fontLabels() {
        String[][] pairs = DocTheme.fontPairs();
        String[] out = new String[pairs.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = pairs[i][0] + " / " + pairs[i][1];
        }
        return out;
    }

    private static String[] designNames() {
        DesignSystem[] all = DesignSystem.builtIn();
        String[] out = new String[all.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = all[i].name;
        }
        return out;
    }

    /// Restyles the whole document by a built-in design, as one undoable edit.
    private String design(String name) {
        for (DesignSystem d : DesignSystem.builtIn()) {
            if (d.name.equalsIgnoreCase(name)) {
                DocumentDesigner.apply(view.getModel(), d);
                return null;
            }
        }
        return "Unknown design " + name + "; one of " + join(designNames());
    }

    private DocTheme current() {
        return view.getModel().getDocument().theme;
    }

    private String apply(DocTheme t) {
        Document d = view.getModel().getDocument();
        view.getModel().setDocument(d.withTheme(t));
        return null;
    }

    private static boolean isOneOf(String[] names, String v) {
        for (String n : names) {
            if (n.equals(v)) {
                return true;
            }
        }
        return false;
    }

    String theme(String v) {
        DocTheme t = DocTheme.preset(v == null ? "" : v.trim());
        return t == null ? "Not a theme: " + v : apply(current().withTheme(t));
    }

    String colors(String v) {
        DocTheme t = DocTheme.preset(v == null ? "" : v.trim());
        return t == null ? "Not a color set: " + v : apply(current().withColors(t));
    }

    /// Theme fonts as "heading / body", or one font for both.
    String fonts(String v) {
        if (v == null || v.trim().length() == 0) {
            return "Give a heading and a body font, as \"Georgia / Arial\"";
        }
        String t = v.trim();
        int slash = t.indexOf('/');
        String major = slash < 0 ? t : t.substring(0, slash).trim();
        String minor = slash < 0 ? t : t.substring(slash + 1).trim();
        if (major.length() == 0 || minor.length() == 0) {
            return "Not a font pair: " + v;
        }
        return apply(current().withFonts(major, minor));
    }

    String styleSet(String v) {
        String t = v == null ? "" : v.trim();
        return isOneOf(DocTheme.styleSets(), t) ? apply(current().withStyleSet(t)) : "Not a style set: " + v;
    }

    String spacing(String v) {
        String t = v == null ? "" : v.trim();
        return isOneOf(DocTheme.spacings(), t) ? apply(current().withSpacing(t)) : "Not a spacing: " + v;
    }

    String effects(String v) {
        String t = v == null ? "" : v.trim();
        return isOneOf(DocTheme.effectNames(), t) ? apply(current().withEffects(t)) : "Not an effect: " + v;
    }

    /// Saves the current theme, style set, spacing and effects for new documents.
    ///
    /// #### Returns
    ///
    /// null, as it always succeeds
    String setDefault(String ignored) {
        Preferences.set(DEFAULT_KEY, current().encode());
        return null;
    }
}
