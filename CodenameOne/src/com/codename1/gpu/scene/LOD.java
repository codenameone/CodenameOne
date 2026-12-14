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

import java.util.ArrayList;
import java.util.List;

/// Level of detail, as three.js `LOD`: several versions of one object, of
/// which only the one for the camera's distance is drawn. Add levels nearest
/// first with `addLevel`; the renderer picks one each frame.
public class LOD extends Object3D {
    private final List<Object3D> levels = new ArrayList<Object3D>();
    private final List<Float> distances = new ArrayList<Float>();
    private int current;
    /// Whether the renderer picks the level each frame.
    public boolean autoUpdate = true;
    private final Vector3 tmp = new Vector3();
    private final Vector3 eye = new Vector3();

    /// Adds a level shown from a distance on.
    ///
    /// #### Parameters
    ///
    /// - `object`: the version of the object
    ///
    /// - `distance`: the camera distance from which it shows
    ///
    /// #### Returns
    ///
    /// this LOD
    public LOD addLevel(Object3D object, float distance) {
        float d = Math.abs(distance);
        int i = 0;
        while (i < distances.size() && distances.get(i) < d) {
            i++;
        }
        levels.add(i, object);
        distances.add(i, d);
        add(object);
        return this;
    }

    /// Returns the index of the level shown.
    ///
    /// #### Returns
    ///
    /// the level index
    public int getCurrentLevel() {
        return current;
    }

    /// Returns the object of a level for a distance.
    ///
    /// #### Parameters
    ///
    /// - `distance`: the camera distance
    ///
    /// #### Returns
    ///
    /// the level's object, or null when there are none
    public Object3D getObjectForDistance(float distance) {
        if (levels.isEmpty()) {
            return null;
        }
        return levels.get(levelFor(distance));
    }

    private int levelFor(float distance) {
        int i = 0;
        while (i + 1 < levels.size() && distance >= distances.get(i + 1)) {
            i++;
        }
        return i;
    }

    /// Shows the level for a camera's distance and hides the others.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera
    public void update(SceneCamera camera) {
        if (levels.isEmpty()) {
            return;
        }
        camera.getWorldPosition(eye);
        getWorldPosition(tmp);
        current = levelFor(tmp.distanceTo(eye) / Math.max(1e-6f, camera.zoomFactor()));
        for (int i = 0; i < levels.size(); i++) {
            levels.get(i).visible = i == current;
        }
    }

    @Override
    void beforeRender(SceneCamera camera) {
        if (autoUpdate) {
            update(camera);
        }
    }
}
