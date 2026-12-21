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
package com.codename1.extension;

import java.util.Map;

/// Follows a running `Guide`. Every callback runs on the EDT.
public interface GuideListener {

    /// Called when the user reaches another step.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session
    /// - `step`: the index of the step now shown, counting from 0
    void stepChanged(GuideSession session, int step);

    /// Called once when the user sends the collected values from the extension's review.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session
    /// - `values`: the values by name, as the user confirmed them; files are Base64
    void completed(GuideSession session, Map<String, String> values);

    /// Called once when the guide ends without values: the user cancelled it or closed its tab,
    /// or the extension refused it.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session
    /// - `reason`: `user` when the user cancelled, `closed` when the guide's tab was closed,
    ///   `app` when the application called `GuideSession.cancel()`, otherwise the extension's
    ///   explanation of why it refused the guide
    void cancelled(GuideSession session, String reason);
}
