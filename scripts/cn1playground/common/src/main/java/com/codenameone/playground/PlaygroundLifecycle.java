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

import com.codename1.io.NetworkEvent;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.Resources;

/**
 * What a class that extends {@code Lifecycle} extends in Playground code. An application's
 * theme, network handlers and first form would otherwise be the Playground's own.
 */
public class PlaygroundLifecycle extends Lifecycle {
    @Override
    public void init(Object context) {
        // The Playground is initialized already. What a program overrides is still called.
        getNetworkThreadCount();
        bindCrashProtection();
        PlaygroundContext.addNetworkErrorListener(this::handleNetworkError);
    }

    @Override
    protected void bindCrashProtection() {
        // The Playground reports errors itself.
    }

    @Override
    protected void handleNetworkError(NetworkEvent err) {
        // As above: an application's own is called.
    }

    @Override
    public Resources getTheme() {
        return PlaygroundContext.initTheme(getThemeName());
    }

    @Override
    public void runApp() {
        Form hello = new Form("Hello", BoxLayout.y());
        hello.add(new Label("You should override runApp() with your code"));
        PlaygroundContext.showForm(hello);
    }

    @Override
    protected void onResume(Form current) {
        PlaygroundContext.showForm(current);
    }
}
