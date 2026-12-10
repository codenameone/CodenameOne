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

import com.codename1.gpu.Matrix4;
import com.codename1.ui.Component;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import java.util.ArrayList;
import java.util.List;

/// Drags objects with the pointer, as three.js `DragControls`: press on one
/// of `objects` (or a descendant of one) and it follows the pointer across a
/// plane facing the camera through the point that was hit.
///
/// The listener runs on the GPU thread; a typical one turns
/// `OrbitControls.enabled` off while a drag is under way.
public class DragControls implements Controls {
    /// What a drag reports.
    public interface Listener {
        /// A drag began on an object.
        ///
        /// #### Parameters
        ///
        /// - `object`: the dragged object
        void dragStart(Object3D object);

        /// The object moved.
        ///
        /// #### Parameters
        ///
        /// - `object`: the dragged object
        void drag(Object3D object);

        /// The drag ended.
        ///
        /// #### Parameters
        ///
        /// - `object`: the dragged object
        void dragEnd(Object3D object);
    }

    /// The objects that can be dragged.
    public final List<Object3D> objects = new ArrayList<Object3D>();
    /// Whether input is applied.
    public boolean enabled = true;
    /// Whether the descendants of `objects` move the top object (three.js
    /// `transformGroup`); otherwise the object that was hit moves.
    public boolean transformGroup;

    private final SceneCamera camera;
    private final List<Listener> listeners = new ArrayList<Listener>();
    private final Raycaster raycaster = new Raycaster();
    private final Plane plane = new Plane();
    private final Vector3 offset = new Vector3();
    private final Vector3 hit = new Vector3();
    private final float[] inverse = new float[16];
    private Object3D selected;
    // EDT writes the pointer and counts presses and releases; the GPU thread
    // handles each count once
    private float pointerX;
    private float pointerY;
    private int presses;
    private int releases;
    private int handledPresses;
    private int handledReleases;

    /// Creates drag controls.
    ///
    /// #### Parameters
    ///
    /// - `objects`: what can be dragged
    ///
    /// - `camera`: the camera the view renders with
    public DragControls(List<? extends Object3D> objects, SceneCamera camera) {
        this.objects.addAll(objects);
        this.camera = camera;
    }

    /// Adds a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addListener(Listener l) {
        listeners.add(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /// The object being dragged, or null.
    ///
    /// #### Returns
    ///
    /// the object
    public Object3D getSelected() {
        return selected;
    }

    /// Presses at a point, in normalized device coordinates.
    ///
    /// #### Parameters
    ///
    /// - `x`: horizontal NDC
    ///
    /// - `y`: vertical NDC
    public void pointerDown(float x, float y) {
        pointerX = x;
        pointerY = y;
        presses++;
    }

    /// Moves the pointer.
    ///
    /// #### Parameters
    ///
    /// - `x`: horizontal NDC
    ///
    /// - `y`: vertical NDC
    public void pointerMove(float x, float y) {
        pointerX = x;
        pointerY = y;
    }

    /// Releases the pointer.
    public void pointerUp() {
        releases++;
    }

    @Override
    public boolean update(float deltaSeconds) {
        boolean moved = false;
        if (handledPresses != presses) {
            handledPresses = presses;
            if (enabled && selected == null) {
                pick();
            }
        }
        if (selected != null) {
            raycaster.setFromCamera(pointerX, pointerY, camera);
            if (raycaster.ray.intersectPlane(plane, hit) != null) {
                Vector3 world = hit.copy().sub(offset);
                Object3D parent = selected.getParent();
                if (parent != null && Matrix4.invert(parent.getMatrixWorld(), inverse)) {
                    world.applyMatrix4(inverse);
                }
                if (world.x != selected.position.x || world.y != selected.position.y
                        || world.z != selected.position.z) {
                    selected.position.copyFrom(world);
                    selected.updateMatrixWorld();
                    for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                        listeners.get(i).drag(selected);
                    }
                    moved = true;
                }
            }
        }
        if (handledReleases != releases) {
            handledReleases = releases;
            if (selected != null) {
                Object3D done = selected;
                selected = null;
                for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                    listeners.get(i).dragEnd(done);
                }
            }
        }
        return moved;
    }

    private void pick() {
        raycaster.setFromCamera(pointerX, pointerY, camera);
        Raycaster.Intersection best = null;
        Object3D owner = null;
        for (int i = 0; i < objects.size(); i++) { // NOPMD ForLoopCanBeForeach - also tracks the owner
            Object3D o = objects.get(i);
            List<Raycaster.Intersection> hits = raycaster.intersectObject(o, true);
            if (!hits.isEmpty() && (best == null || hits.get(0).distance < best.distance)) {
                best = hits.get(0);
                owner = o;
            }
        }
        if (best == null) {
            return;
        }
        selected = transformGroup ? owner : best.object;
        float[] right = new float[3];
        float[] up = new float[3];
        float[] back = new float[3];
        ControlInput.cameraAxes(camera, right, up, back);
        plane.setFromNormalAndCoplanarPoint(new Vector3(back[0], back[1], back[2]), best.point);
        selected.updateMatrixWorld();
        Vector3 pos = selected.getWorldPosition(new Vector3());
        offset.copyFrom(best.point).sub(pos);
        for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            listeners.get(i).dragStart(selected);
        }
    }

    @Override
    public void attach(final Component view) {
        view.addPointerPressedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                pointerDown(ControlInput.ndcX(view, e), ControlInput.ndcY(view, e));
            }
        });
        view.addPointerDraggedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                pointerMove(ControlInput.ndcX(view, e), ControlInput.ndcY(view, e));
            }
        });
        view.addPointerReleasedListener(e -> pointerUp());
    }
}
