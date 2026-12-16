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

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class SceneControlsTest {
    private static PerspectiveCamera camera() {
        PerspectiveCamera cam = new PerspectiveCamera(60, 1, 0.1f, 100);
        cam.position.set(0, 0, 5);
        cam.lookAt(new Vector3());
        cam.updateMatrixWorld();
        return cam;
    }

    @Test
    void trackballKeepsDistanceAndCanPassThePole() {
        PerspectiveCamera cam = camera();
        TrackballControls c = new TrackballControls(cam);
        c.staticMoving = true;
        c.rotate(0, 400);
        assertTrue(c.update(0.016f));
        assertEquals(5f, cam.position.length(), 1e-3f);
        c.rotate(0, 400);
        c.update(0.016f);
        // 800 px * 0.005 = 4 rad, past straight overhead; OrbitControls would clamp
        assertEquals(5f, cam.position.length(), 1e-3f);
        assertTrue(cam.position.z < 0f, "went over the top: " + cam.position.z);
        c.zoom(0.5f);
        c.update(0.016f);
        assertEquals(2.5f, cam.position.length(), 1e-3f);
        assertFalse(c.update(0.016f));
    }

    @Test
    void flyMovesAlongItsOwnAxes() {
        PerspectiveCamera cam = camera();
        FlyControls c = new FlyControls(cam);
        c.movementSpeed = 2f;
        c.keyDown('W');
        c.update(0.5f);
        assertEquals(4f, cam.position.z, 1e-4f);
        c.keyUp('w');
        assertFalse(c.update(0.5f));
        c.setTurn(1f, 0f);
        c.rollSpeed = (float) Math.PI;
        c.update(0.5f);
        c.setTurn(0f, 0f);
        c.setMovement(1f, 0f, 0f);
        c.update(0.5f);
        // turned right a quarter, so forward is now +x
        assertEquals(1f, cam.position.x, 1e-3f);
        assertEquals(4f, cam.position.z, 1e-3f);
    }

    @Test
    void dragMovesTheObjectUnderThePointer() {
        PerspectiveCamera cam = camera();
        Scene scene = new Scene();
        MeshNode box = new MeshNode(new BoxGeometry(1f), new MeshBasicMaterial(0xffffff));
        scene.add(box);
        scene.updateMatrixWorld();
        DragControls c = new DragControls(Arrays.asList(box), cam);
        final int[] events = new int[3];
        c.addListener(new DragControls.Listener() {
            public void dragStart(Object3D o) { // NOPMD MissingOverride
                events[0]++;
            }

            public void drag(Object3D o) { // NOPMD MissingOverride
                events[1]++;
            }

            public void dragEnd(Object3D o) { // NOPMD MissingOverride
                events[2]++;
            }
        });
        c.pointerDown(0f, 0f);
        c.update(0f);
        assertSame(box, c.getSelected());
        c.pointerMove(0.2f, 0f);
        c.update(0f);
        assertTrue(box.position.x > 0.3f, "x " + box.position.x);
        assertEquals(0f, box.position.y, 1e-4f);
        c.pointerUp();
        c.update(0f);
        assertNull(c.getSelected());
        assertArrayEquals(new int[] {1, 1, 1}, events);
        c.pointerDown(0.9f, 0.9f);
        c.update(0f);
        assertNull(c.getSelected(), "a miss picks nothing");
    }

    @Test
    void transformMovesAlongTheHeldAxisOnly() {
        PerspectiveCamera cam = camera();
        cam.position.set(3, 3, 5);
        cam.lookAt(new Vector3());
        cam.updateMatrixWorld();
        Scene scene = new Scene();
        MeshNode box = new MeshNode(new BoxGeometry(0.2f), new MeshBasicMaterial(0xffffff));
        scene.add(box);
        TransformControls t = new TransformControls(cam);
        scene.add(t.getHelper());
        t.attach(box);
        assertTrue(t.visible);
        scene.updateMatrixWorld();
        // aim at the X arrow tip: the gizmo is d * 0.15 long
        float len = cam.position.length() * 0.15f;
        Vector3 tip = new Vector3(len * 1.05f, 0, 0).applyMatrix4(cam.toEngineCamera(1f).getViewProjection());
        t.pointerDown(tip.x, tip.y);
        t.update(0f);
        assertTrue(t.dragging);
        assertEquals("X", t.axis);
        Vector3 further = new Vector3(len * 2f, 0.3f, 0).applyMatrix4(cam.toEngineCamera(1f).getViewProjection());
        t.pointerMove(further.x, further.y);
        assertTrue(t.update(0f));
        assertTrue(box.position.x > 0.2f, "x " + box.position.x);
        assertEquals(0f, box.position.y, 1e-4f);
        assertEquals(0f, box.position.z, 1e-4f);
        t.pointerUp();
        t.update(0f);
        assertFalse(t.dragging);
        t.setMode(TransformControls.SCALE);
        assertEquals(TransformControls.SCALE, t.getMode());
        t.detach();
        assertFalse(t.visible);
    }
}
