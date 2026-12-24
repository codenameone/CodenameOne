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
package com.codenameone.playground;

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.ArrayList;
import java.util.List;

final class PlaygroundSamplesPanel {
    interface Listener {
        void onSampleSelected(PlaygroundExamples.Sample sample);
    }

    private final PlaygroundSidePanel panel;
    private final TextField search;
    private final Container listContainer;
    private final List<Button> itemButtons = new ArrayList<Button>();
    private final Listener listener;
    private String selectedSlug;
    private boolean darkMode;
    private PlaygroundLanguage language;

    PlaygroundSamplesPanel(PlaygroundLanguage language, boolean darkMode, Runnable onClose, Listener listener) {
        this.language = language;
        this.darkMode = darkMode;
        this.listener = listener;
        panel = new PlaygroundSidePanel("Samples", darkMode, onClose);

        search = new TextField();
        search.setHint("Search");
        search.setSingleLineTextArea(true);
        search.setUIID(darkMode ? "PlaygroundSearchFieldDark" : "PlaygroundSearchField");
        applySearchHintIcon(search);
        search.addDataChangedListener((type, index) -> rebuildList());

        listContainer = new Container(BoxLayout.y());
        listContainer.getAllStyles().setBgTransparency(0);

        Container header = new Container(new BorderLayout());
        header.getAllStyles().setBgTransparency(0);
        header.add(BorderLayout.CENTER, search);

        Container body = panel.getBody();
        body.add(header);
        body.add(listContainer);

        rebuildList();
    }

    Component getComponent() {
        return panel;
    }

    /// Lists the samples written in a language.
    void setLanguage(PlaygroundLanguage language) {
        this.language = language;
        rebuildList();
    }

    void setSelected(String slug) {
        selectedSlug = slug;
        applyItemStyles();
    }

    void applyTheme(boolean dark) {
        this.darkMode = dark;
        panel.applyTheme(dark);
        search.setUIID(dark ? "PlaygroundSearchFieldDark" : "PlaygroundSearchField");
        applySearchHintIcon(search);
        applyItemStyles();
    }

    /// Render a magnifying-glass glyph on the hint label so the hint reads
    /// "[search icon] Search" until the user starts typing, at which point
    /// the hint hides and only the user's text remains.
    private static void applySearchHintIcon(TextField field) {
        Label hint = field.getHintLabel();
        if (hint == null) {
            return;
        }
        FontImage.setMaterialIcon(hint, FontImage.MATERIAL_SEARCH, 3f);
        hint.setTextPosition(Component.RIGHT);
        hint.setGap(com.codename1.ui.Display.getInstance().convertToPixels(1.3f));
    }

    private void rebuildList() {
        listContainer.removeAll();
        itemButtons.clear();
        String filter = search.getText();
        String needle = filter == null ? "" : filter.trim().toLowerCase();
        for (int i = 0; i < PlaygroundExamples.SAMPLES.length; i++) {
            PlaygroundExamples.Sample sample = PlaygroundExamples.SAMPLES[i];
            if (sample.in(language) == null) {
                continue;
            }
            if (!needle.isEmpty() && sample.title.toLowerCase().indexOf(needle) < 0) {
                continue;
            }
            Button row = new Button(sample.title);
            row.addActionListener(e -> {
                selectedSlug = sample.slug;
                applyItemStyles();
                if (listener != null) {
                    listener.onSampleSelected(sample);
                }
            });
            itemButtons.add(row);
            listContainer.add(row);
        }
        applyItemStyles();
        if (listContainer.getComponentForm() != null) {
            listContainer.revalidate();
        }
    }

    private void applyItemStyles() {
        for (int i = 0; i < itemButtons.size(); i++) {
            Button btn = itemButtons.get(i);
            String label = btn.getText();
            PlaygroundExamples.Sample match = null;
            for (int j = 0; j < PlaygroundExamples.SAMPLES.length; j++) {
                if (PlaygroundExamples.SAMPLES[j].title.equals(label)) {
                    match = PlaygroundExamples.SAMPLES[j];
                    break;
                }
            }
            boolean selected = match != null && match.slug.equals(selectedSlug);
            String uiid;
            if (selected) {
                uiid = darkMode ? "PlaygroundSampleItemSelectedDark" : "PlaygroundSampleItemSelected";
            } else {
                uiid = darkMode ? "PlaygroundSampleItemDark" : "PlaygroundSampleItem";
            }
            btn.setUIID(uiid);
        }
    }
}
