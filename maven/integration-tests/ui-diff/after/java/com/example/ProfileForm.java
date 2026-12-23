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

import com.codename1.components.ImageViewer;
import com.codename1.components.Switch;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.layouts.BoxLayout;

/// What each of these shows is in no text and no style.
public class ProfileForm extends Form {
    public ProfileForm() {
        super("Profile", BoxLayout.y());
        // Pushes everything below it down, which must not hide what changed there.
        add(new Label("Tap the photo to change it"));
        ImageViewer photo = new ImageViewer(Image.createImage(60, 60, 0xffcc3311));
        add(photo);
        Slider volume = new Slider();
        volume.setProgress(70);
        add(volume);
        Switch news = new Switch();
        news.setValue(true);
        add(news);
    }
}
