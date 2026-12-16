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
package com.codename1.extension.spi;

/// Carries messages from the framework to an installed browser extension. Implemented by ports;
/// the base implementation of `CodenameOneImplementation.getExtensionBridge()` returns null, which
/// makes the whole `com.codename1.extension` API an inert no-op. Messages the extension sends go
/// the other way through `com.codename1.extension.BrowserExtension.dispatchMessage(String)`, which
/// the port calls on any thread.
public interface ExtensionBridge {

    /// Returns the version of the installed extension, or null when no extension answers. May
    /// block for a short time while the extension is asked; the framework caches the answer.
    ///
    /// #### Returns
    ///
    /// the extension version, or null
    String getVersion();

    /// Sends one message to the extension. Never blocks for a reply; a message sent while no
    /// extension is installed is dropped.
    ///
    /// #### Parameters
    ///
    /// - `json`: the message, a JSON object with a `type` member
    void post(String json);
}
