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
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.EventDispatcher;

/// A strip of important information inside the page, with optional actions
/// and a close button: the Material banner.
///
/// ```java
/// Form form = new Form("Inbox", BoxLayout.y());
/// Banner offline = new Banner("You are offline. Changes are saved on this device.");
/// offline.addAction("Retry", e -> Log.p("Retry"));
/// offline.setDismissible(true);
/// form.add(offline);
/// form.show();
/// ```
///
/// Unlike a `ToastBar` it stays until it is dismissed and takes its own
/// space, so it suits a state that lasts, such as being offline. `dismiss()`
/// removes it with an animation and tells the dismiss listeners. The UIIDs
/// are `Banner`, `BannerText`, `BannerIcon`, `BannerAction` and
/// `BannerClose`.
public class Banner extends Container {
    private final SpanLabel text;
    private final Label icon = new Label("", "Label");
    private final Container actions = new Container(new FlowLayout(RIGHT));
    private Button close;
    private final EventDispatcher dismissListeners = new EventDispatcher();

    /// A banner showing a message.
    ///
    /// #### Parameters
    ///
    /// - `message`: the text of the banner
    public Banner(String message) {
        super(new BorderLayout(), "Container");
        setUIID(Palette.uiid(this, "Banner", "Container"));
        icon.setUIID(Palette.uiid(this, "BannerIcon", "Label"));
        text = new SpanLabel(message);
        text.setTextUIID(Palette.uiid(this, "BannerText", "Label"));
        add(BorderLayout.CENTER, text);
        add(BorderLayout.SOUTH, actions);
        actions.setHidden(true);
    }

    /// The message.
    public String getText() {
        return text.getText();
    }

    /// Replaces the message.
    ///
    /// #### Parameters
    ///
    /// - `message`: the text
    public void setText(String message) {
        text.setText(message);
    }

    /// Shows an icon before the message; null removes it.
    ///
    /// #### Parameters
    ///
    /// - `image`: the icon
    public void setIcon(Image image) {
        icon.setIcon(image);
        if (image == null) {
            removeComponent(icon);
        } else if (icon.getParent() == null) {
            add(BorderLayout.WEST, icon);
        }
    }

    /// Adds a text button under the message. It does not dismiss the banner;
    /// call `dismiss()` from the listener when it should.
    ///
    /// #### Parameters
    ///
    /// - `label`: the text of the button
    /// - `l`: called when it is tapped
    ///
    /// #### Returns
    ///
    /// the button
    public Button addAction(String label, ActionListener l) {
        Button b = new Button(label, Palette.uiid(this, "BannerAction", "Button"));
        if (l != null) {
            b.addActionListener(l);
        }
        actions.add(b);
        actions.setHidden(false);
        return b;
    }

    /// Shows or hides a close button that dismisses the banner.
    ///
    /// #### Parameters
    ///
    /// - `dismissible`: true for a close button
    public void setDismissible(boolean dismissible) {
        if (dismissible && close == null) {
            close = new Button("", Palette.uiid(this, "BannerClose", "Button"));
            FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE);
            close.setAccessibilityText("Dismiss");
            close.addActionListener(new Dismiss(this));
            add(BorderLayout.EAST, close);
        } else if (!dismissible && close != null) {
            removeComponent(close);
            close = null;
        }
    }

    /// True when the banner has a close button.
    public boolean isDismissible() {
        return close != null;
    }

    /// Adds a listener told when the banner is dismissed.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addDismissListener(ActionListener l) {
        dismissListeners.addListener(l);
    }

    /// Removes a dismiss listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeDismissListener(ActionListener l) {
        dismissListeners.removeListener(l);
    }

    /// Removes the banner from its parent and tells the dismiss listeners.
    public void dismiss() {
        Container parent = getParent();
        if (parent != null) {
            parent.removeComponent(this);
            if (parent.getComponentForm() != null) {
                parent.animateLayout(200);
            }
        }
        dismissListeners.fireActionEvent(new ActionEvent(this));
    }

    private static final class Dismiss implements ActionListener {
        private final Banner owner;

        Dismiss(Banner owner) {
            this.owner = owner;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            owner.dismiss();
        }
    }
}
