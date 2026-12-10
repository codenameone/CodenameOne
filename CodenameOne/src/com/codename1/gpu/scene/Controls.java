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
package com.codename1.gpu.scene;

import com.codename1.ui.Component;

/// Input driven camera or object controls, as three.js `Controls`.
/// `SceneView.addControls` attaches one to the view and updates it before
/// every frame. Input arrives on the EDT and only accumulates into fields;
/// `update`, on the GPU thread, applies it.
public interface Controls {
    /// Applies the input since the last call.
    ///
    /// #### Parameters
    ///
    /// - `deltaSeconds`: time since the previous update
    ///
    /// #### Returns
    ///
    /// true if anything moved
    boolean update(float deltaSeconds);

    /// Listens to pointer input on a view.
    ///
    /// #### Parameters
    ///
    /// - `view`: the component that receives the gestures
    void attach(Component view);
}
