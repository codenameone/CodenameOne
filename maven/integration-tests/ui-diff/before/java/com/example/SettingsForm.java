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
package com.example;

import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

/** The same on both sides: nothing may be reported here. */
public class SettingsForm extends BaseForm {
    public SettingsForm() {
        super("Settings");
        // A label of two lines, which a flow writes in one.
        CheckBox news = new CheckBox("Send me\nnews");
        news.setSelected(true);
        add(news);
        add(new CheckBox("Use mobile data"));
        // Every Material icon is an icon font's glyph, not an image with pixels to compare.
        Label about = new Label("About");
        FontImage.setMaterialIcon(about, FontImage.MATERIAL_INFO);
        add(about);
        // One control made of two labels: a tap anywhere on it goes to the button nobody sees.
        Label language = new Label("English");
        Button choose = new Button();
        choose.addActionListener(e -> language.setText("Hebrew"));
        choose.setHidden(true);
        Container row = BoxLayout.encloseY(new Label("Language"), language, choose);
        row.setLeadComponent(choose);
        add(row);
    }
}
