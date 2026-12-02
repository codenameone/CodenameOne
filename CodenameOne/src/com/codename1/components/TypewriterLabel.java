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

import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.util.EventDispatcher;

/// A label that types its text out a character at a time.
///
/// ```java
/// TypewriterLabel hello = new TypewriterLabel();
/// hello.setCharactersPerSecond(20);
/// hello.addCompletionListener(e -> Log.p("Done typing"));
/// hello.type("Welcome back!");
/// ```
///
/// `type(String)` starts typing; `setText` still shows a text at once.
/// `skip()` shows the rest straight away, for a user who taps to hurry it.
/// The typing runs while the label is on a showing form.
public class TypewriterLabel extends Label {
    private String full = "";
    private int shown;
    private int charsPerSecond = 30;
    private long elapsed;
    private long last;
    private boolean typing;
    private final EventDispatcher completion = new EventDispatcher();

    /// An empty label.
    public TypewriterLabel() {
        super("", "Label");
    }

    /// Starts typing a text from its first character.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to type
    public void type(String text) {
        full = text == null ? "" : text;
        shown = 0;
        elapsed = 0;
        last = System.currentTimeMillis();
        typing = full.length() > 0;
        super.setText("");
        Form f = getComponentForm();
        if (typing && f != null) {
            register(f);
        }
    }
    /// The form the animation is registered with, so it is deregistered from
    /// that form even after this component left it.
    private Form animForm;

    private void register(Form f) {
        if (animForm != null && animForm != f) { //NOPMD CompareObjectsWithEquals
            animForm.deregisterAnimated(this);
        }
        animForm = f;
        f.registerAnimated(this);
    }

    private void unregister() {
        if (animForm != null) {
            animForm.deregisterAnimated(this);
            animForm = null;
        }
    }


    /// The whole text being typed.
    public String getFullText() {
        return full;
    }

    /// True while characters are left to type.
    public boolean isTyping() {
        return typing;
    }

    /// Sets the typing speed; 30 characters a second by default.
    ///
    /// #### Parameters
    ///
    /// - `cps`: characters a second
    public void setCharactersPerSecond(int cps) {
        charsPerSecond = Math.max(1, cps);
    }

    /// Shows the whole text at once.
    public void skip() {
        if (typing) {
            // Exactly enough time to type the rest. A huge constant here overflowed
            // elapsed * charsPerSecond in advance() and asked substring for a
            // negative length.
            advance((long) full.length() * 1000L / charsPerSecond + 1000L);
        }
    }

    /// Adds a listener told when the text is fully typed.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addCompletionListener(ActionListener l) {
        completion.addListener(l);
    }

    /// Removes a completion listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeCompletionListener(ActionListener l) {
        completion.removeListener(l);
    }

    // Moves the typing on by a time.
    void advance(long millis) {
        if (!typing) {
            return;
        }
        elapsed += millis;
        long n = elapsed * charsPerSecond / 1000;
        int count = (int) Math.min(full.length(), n);
        if (count != shown) {
            shown = count;
            super.setText(full.substring(0, count));
        }
        if (shown >= full.length()) {
            typing = false;
            unregister();
            completion.fireActionEvent(new ActionEvent(this));
        }
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Form f = getComponentForm();
        if (typing && f != null) {
            last = System.currentTimeMillis();
            register(f);
        }
    }

    @Override
    protected void deinitialize() {
        unregister();
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        boolean parent = super.animate();
        if (typing) {
            long now = System.currentTimeMillis();
            advance(Math.max(0, now - last));
            last = now;
        }
        return parent;
    }
}
