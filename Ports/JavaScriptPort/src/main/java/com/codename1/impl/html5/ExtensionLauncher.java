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
package com.codename1.impl.html5;

import com.codename1.extension.Extension;
import com.codename1.extension.ExtensionApplication;
import com.codename1.impl.ExtensionTransport;

/// Starts an `ExtensionApplication` in whichever part of the browser extension loaded this
/// bundle. The build generates a launcher class whose `main` calls `launch`; one translated
/// bundle serves the background and every page.
///
/// The background never reaches `Display`: it has no document, and Chrome runs it in a service
/// worker. It installs the transport and hands browser events to the application until the host
/// has none left. Every page boots the port as a web application would, with a lifecycle that
/// shows the form of the page's factory.
public final class ExtensionLauncher {
    private ExtensionLauncher() {
    }

    /// Runs the application.
    ///
    /// #### Parameters
    ///
    /// - `app`: the application
    /// - `afterInit`: run after `Display.init` in a page, as `ParparVMBootstrap.bootstrap(com.codename1.system.Lifecycle, Runnable)`; may be null
    public static void launch(ExtensionApplication app, Runnable afterInit) {
        ExtensionTransport.install(HTML5ExtensionBridge.getInstance());
        if (Extension.CONTEXT_BACKGROUND.equals(Extension.getContext())) {
            Extension.runBackground(app);
            return;
        }
        ParparVMBootstrap.bootstrap(Extension.createPageLifecycle(app), afterInit);
    }
}
