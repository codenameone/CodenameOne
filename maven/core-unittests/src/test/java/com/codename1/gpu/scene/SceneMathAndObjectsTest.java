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

class SceneMathAndObjectsTest {
    @Test
    void box3FromObjectAndQueries() {
        Group g = new Group();
        MeshNode m = new MeshNode(new BoxGeometry(2f, 2f, 2f));
        m.position.set(5f, 0f, 0f);
        g.add(m);
        Box3 b = new Box3().setFromObject(g);
        assertEquals(4f, b.min.x, 1e-5f);
        assertEquals(6f, b.max.x, 1e-5f);
        Vector3 size = b.getSize(new Vector3());
        assertEquals(2f, size.y, 1e-5f);
        assertTrue(b.containsPoint(new Vector3(5f, 0f, 0f)));
        assertFalse(b.intersectsBox(new Box3(new Vector3(-1f, -1f, -1f), new Vector3(1f, 1f, 1f))));
        assertTrue(new Box3().isEmpty());
    }

    @Test
    void planeDistanceAndProjection() {
        Plane p = new Plane().setFromNormalAndCoplanarPoint(new Vector3(0f, 2f, 0f), new Vector3(0f, 1f, 0f));
        assertEquals(2f, p.distanceToPoint(new Vector3(7f, 3f, 1f)), 1e-5f);
        Vector3 q = p.projectPoint(new Vector3(7f, 3f, 1f), new Vector3());
        assertEquals(1f, q.y, 1e-5f);
        Plane c = new Plane().setFromCoplanarPoints(new Vector3(0, 0, 0), new Vector3(1, 0, 0), new Vector3(0, 1, 0));
        assertEquals(1f, c.normal.z, 1e-5f);
    }

    @Test
    void catmullRomPassesThroughItsPoints() {
        for (String type : new String[] {CatmullRomCurve3.CENTRIPETAL, CatmullRomCurve3.CHORDAL,
                CatmullRomCurve3.CATMULLROM}) {
            CatmullRomCurve3 c = new CatmullRomCurve3(Arrays.asList(new Vector3(0, 0, 0), new Vector3(1, 2, 0),
                    new Vector3(3, 2, 1), new Vector3(4, 0, 0)), false, type, 0.5f);
            Vector3 p = c.getPoint(1f / 3f, new Vector3());
            assertEquals(1f, p.x, 1e-4f, type);
            assertEquals(2f, p.y, 1e-4f, type);
            assertEquals(4f, c.getPoint(1f, new Vector3()).x, 1e-4f, type);
        }
        LineCurve3 l = new LineCurve3(new Vector3(0, 0, 0), new Vector3(10, 0, 0));
        assertEquals(10f, l.getLength(), 1e-3f);
        assertEquals(2.5f, l.getPointAt(0.25f, new Vector3()).x, 1e-3f);
        assertEquals(1f, l.getTangent(0.5f, new Vector3()).x, 1e-4f);
    }

    @Test
    void edgesAndWireframeOfABox() {
        BoxGeometry box = new BoxGeometry(1f, 1f, 1f);
        assertEquals(24, new EdgesGeometry(box).getVertexCount());
        // 6 faces of 2 triangles: 4 sides + 1 diagonal per face, sides
        // shared between faces only when the faces share vertices
        assertTrue(new WireframeGeometry(box).getVertexCount() >= 24 * 2);
    }

    @Test
    void lineLoopClosesAndRebuildsOnUpdate() {
        BufferGeometry g = new BufferGeometry().setPositions(new float[] {0, 0, 0, 1, 0, 0, 1, 1, 0});
        LineLoop loop = new LineLoop(g, new LineBasicMaterial());
        int[] idx = loop.renderGeometry().getIndex();
        assertArrayEquals(new int[] {0, 1, 1, 2, 2, 0}, idx);
        g.setPositions(new float[] {0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0});
        assertEquals(8, loop.renderGeometry().getIndex().length);
    }

    @Test
    void lodPicksTheLevelForTheDistance() {
        LOD lod = new LOD();
        Group near = new Group();
        Group mid = new Group();
        Group far = new Group();
        lod.addLevel(far, 50f).addLevel(near, 0f).addLevel(mid, 10f);
        PerspectiveCamera cam = new PerspectiveCamera(50);
        cam.position.set(0f, 0f, 20f);
        cam.updateMatrixWorld();
        lod.updateMatrixWorld();
        lod.update(cam);
        assertEquals(1, lod.getCurrentLevel());
        assertTrue(mid.visible);
        assertFalse(near.visible);
        assertFalse(far.visible);
        assertSame(far, lod.getObjectForDistance(100f));
    }

    @Test
    void layersAndSpritesFaceTheCamera() {
        Layers a = new Layers();
        Layers b = new Layers();
        b.set(3);
        assertFalse(a.test(b));
        a.enable(3);
        assertTrue(a.test(b));
        PerspectiveCamera cam = new PerspectiveCamera(50);
        cam.position.set(10f, 0f, 0f);
        cam.lookAt(0f, 0f, 0f);
        cam.updateMatrixWorld();
        Sprite s = new Sprite();
        s.scale.set(2f, 3f, 1f);
        s.updateMatrixWorld();
        float[] m = s.renderMatrix(cam);
        // the sprite's normal (+Z) points back at the camera, along +X
        assertEquals(1f, m[8], 1e-4f);
        assertEquals(3f, (float) Math.sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6]), 1e-4f);
    }

    @Test
    void skeletonIsIdentityAtRest() {
        Bone root = new Bone();
        Bone child = new Bone();
        child.position.set(0f, 1f, 0f);
        root.add(child);
        root.updateMatrixWorld();
        Skeleton sk = new Skeleton(Arrays.asList(root, child));
        float[] m = sk.getBoneMatrices();
        assertEquals(32, m.length);
        assertEquals(1f, m[16 + 5], 1e-5f);
        assertEquals(0f, m[16 + 13], 1e-5f);
        child.name = "c";
        assertSame(child, sk.getBoneByName("c"));
    }

    @Test
    void rotationFollowsQuaternionAndTakesOverWhenEdited() {
        Euler e = new Euler().set(0.3f, -0.7f, 1.1f);
        float[] q = new float[4];
        e.toQuaternion(q);
        Euler back = new Euler().setFromQuaternion(q);
        assertEquals(0.3f, back.x, 1e-5f);
        assertEquals(-0.7f, back.y, 1e-5f);
        assertEquals(1.1f, back.z, 1e-5f);

        Group o = new Group();
        o.position.set(3, 2, 5);
        o.lookAt(0, 0, 0);
        float[] looked = new float[4];
        o.getQuaternion(looked);
        float[] fromEuler = new float[4];
        o.rotation.toQuaternion(fromEuler);
        assertEquals(1f, Math.abs(dot(looked, fromEuler)), 1e-5f, "rotation matches lookAt");
        o.rotation.y += 0.25f;
        float[] turned = new float[4];
        o.getQuaternion(turned);
        float[] expected = new float[4];
        o.rotation.toQuaternion(expected);
        assertEquals(1f, Math.abs(dot(turned, expected)), 1e-6f, "the edit applies on top");
        assertTrue(Math.abs(dot(turned, looked)) < 0.9999f);
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    }
}
