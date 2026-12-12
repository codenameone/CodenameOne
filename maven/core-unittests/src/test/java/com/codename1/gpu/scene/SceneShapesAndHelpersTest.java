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

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneShapesAndHelpersTest {
    private static Shape square(float s) {
        Shape sh = new Shape();
        sh.moveTo(-s, -s);
        sh.lineTo(s, -s);
        sh.lineTo(s, s);
        sh.lineTo(-s, s);
        return sh;
    }

    private static float triangleArea(BufferGeometry g) {
        float[] p = g.getPositions();
        int[] idx = g.getIndex();
        float a = 0f;
        int n = idx != null ? idx.length : p.length / 3;
        for (int t = 0; t + 2 < n; t += 3) {
            int i = idx != null ? idx[t] : t;
            int j = idx != null ? idx[t + 1] : t + 1;
            int k = idx != null ? idx[t + 2] : t + 2;
            float ux = p[j * 3] - p[i * 3];
            float uy = p[j * 3 + 1] - p[i * 3 + 1];
            float uz = p[j * 3 + 2] - p[i * 3 + 2];
            float vx = p[k * 3] - p[i * 3];
            float vy = p[k * 3 + 1] - p[i * 3 + 1];
            float vz = p[k * 3 + 2] - p[i * 3 + 2];
            float cx = uy * vz - uz * vy;
            float cy = uz * vx - ux * vz;
            float cz = ux * vy - uy * vx;
            a += (float) (Math.sqrt(cx * cx + cy * cy + cz * cz) / 2);
        }
        return a;
    }

    @Test
    void shapeWithAHoleTriangulatesToTheRightArea() {
        Shape s = square(2f);
        Path hole = new Path();
        hole.moveTo(-1, -1);
        hole.lineTo(-1, 1);
        hole.lineTo(1, 1);
        hole.lineTo(1, -1);
        s.holes.add(hole);
        ShapeGeometry g = new ShapeGeometry(s);
        assertEquals(16f - 4f, triangleArea(g), 1e-3f);
        assertEquals(1f, g.getNormals()[2], 0f);
        Shape circle = new Shape();
        circle.absarc(0, 0, 1, 0, (float) (Math.PI * 2), false);
        assertEquals(Math.PI, triangleArea(new ShapeGeometry(circle)), 0.05);
    }

    @Test
    void extrudedSquareIsAClosedBoxWithOutwardNormals() {
        ExtrudeGeometry g = new ExtrudeGeometry(square(1f), 2f);
        // 2 caps of 2 triangles + 4 sides of 2 triangles
        assertEquals(12 * 3, g.getVertexCount());
        assertEquals(4 + 4 + 4 * 4, triangleArea(g), 1e-3f);
        float[] p = g.getPositions();
        float[] n = g.getNormals();
        for (int v = 0; v < g.getVertexCount(); v += 3) {
            // the centroid of each face lies on the side its normal faces
            float cx = (p[v * 3] + p[v * 3 + 3] + p[v * 3 + 6]) / 3;
            float cy = (p[v * 3 + 1] + p[v * 3 + 4] + p[v * 3 + 7]) / 3;
            float cz = (p[v * 3 + 2] + p[v * 3 + 5] + p[v * 3 + 8]) / 3 - 1f;
            assertTrue(cx * n[v * 3] + cy * n[v * 3 + 1] + cz * n[v * 3 + 2] > 0f, "face " + v / 3);
        }
        ExtrudeGeometry.ExtrudeOptions o = new ExtrudeGeometry.ExtrudeOptions();
        ExtrudeGeometry beveled = new ExtrudeGeometry(square(1f), o);
        Box3 b = new Box3().setFromArray(beveled.getPositions());
        assertEquals(-0.2f, b.min.z, 1e-4f);
        assertEquals(1.2f, b.max.z, 1e-4f);
        assertEquals(1.1f, b.max.x, 1e-4f);
    }

    @Test
    void tubeKeepsItsRadius() {
        Curve line = new LineCurve3(new Vector3(0, 0, 0), new Vector3(0, 0, 5));
        TubeGeometry t = new TubeGeometry(line, 10, 0.5f, 8, false);
        assertEquals(11 * 9, t.getVertexCount());
        float[] p = t.getPositions();
        for (int v = 0; v < t.getVertexCount(); v++) {
            assertEquals(0.5f, (float) Math.hypot(p[v * 3], p[v * 3 + 1]), 1e-4f);
        }
        Curve.FrenetFrames f = new CatmullRomCurve3(Arrays.asList(new Vector3(0, 0, 0), new Vector3(1, 1, 0),
                new Vector3(2, 0, 1))).computeFrenetFrames(20, false);
        for (int i = 0; i <= 20; i++) {
            assertEquals(0f, f.normals[i].dot(f.tangents[i]), 1e-3f);
            assertEquals(1f, f.binormals[i].length(), 1e-3f);
        }
    }

    @Test
    void textFromATrueTypeFont() throws Exception {
        byte[] ttf = Files.readAllBytes(Paths.get("../../scripts/ledge/common/src/main/resources/LilitaOne-Regular.ttf"));
        SceneFont font = FontLoader.parse(ttf);
        List<Shape> o = font.generateShapes("O", 1f);
        assertEquals(1, o.size());
        assertEquals(1, o.get(0).holes.size());
        TextGeometry g = new TextGeometry("Hi", font, 1f, 0.2f);
        Box3 b = new Box3().setFromArray(g.getPositions());
        assertTrue(b.max.x > 0.5f && b.max.x < 2f, "width " + b.max.x);
        assertTrue(b.max.y > 0.5f && b.max.y < 1.2f, "cap height " + b.max.y);
        assertEquals(0.2f, b.max.z, 1e-4f);
        assertTrue(font.measure("Hi", 1f) > b.max.x - 0.1f);
    }

    @Test
    void objWithGroupsNegativeIndicesAndQuads() {
        String obj = "o quad\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nvt 0 0\nvt 1 0\nvt 1 1\nvt 0 1\n"
                + "f 1/1 2/2 3/3 4/4\nusemtl red\nf -4 -2 -1\n";
        Group g = OBJLoader.parse(obj);
        assertEquals(2, g.getChildren().size());
        MeshNode quad = (MeshNode) g.getChildren().get(0);
        assertEquals("quad", quad.name);
        assertEquals(6, quad.geometry.getIndex().length);
        assertEquals(1f, quad.geometry.getNormals()[2], 1e-5f);
        assertEquals("red", ((MeshNode) g.getChildren().get(1)).material.name);
    }

    @Test
    void keyframeClipsBlendThroughTheMixer() {
        Group root = new Group();
        MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1));
        cube.name = "cube";
        root.add(cube);
        AnimationClip move = new AnimationClip("move", -1, Arrays.<KeyframeTrack>asList(
                new VectorKeyframeTrack("cube.position", new float[] {0, 2}, new float[] {0, 0, 0, 4, 0, 0}),
                new QuaternionKeyframeTrack(".quaternion", new float[] {0}, new float[] {0, 0, 0, 1})));
        assertEquals(2f, move.getDuration(), 0f);
        AnimationMixer mixer = new AnimationMixer(root);
        mixer.clipAction(move).play();
        mixer.update(0.5f);
        assertEquals(1f, cube.position.x, 1e-5f);
        AnimationClip still = new AnimationClip("still", 2, Arrays.<KeyframeTrack>asList(
                new VectorKeyframeTrack("cube.position", new float[] {0}, new float[] {0, 2, 0})));
        AnimationAction s = mixer.clipAction(still);
        s.play();
        mixer.update(0.5f);
        // equal weights: halfway between (2, 0, 0) and (0, 2, 0)
        assertEquals(1f, cube.position.x, 1e-4f);
        assertEquals(1f, cube.position.y, 1e-4f);
        assertThrows(IllegalArgumentException.class,
                () -> new KeyframeTrack("cube.color", new float[] {0}, new float[] {1, 1, 1}));
    }

    @Test
    void colorSphereAndRay() {
        Color c = new Color().setHSL(0f, 1f, 0.5f);
        assertEquals(0xff0000, c.getHex());
        Vector3 hsl = new Color(0x3366cc).getHSL(new Vector3());
        assertEquals(0x3366cc, new Color().setHSL(hsl.x, hsl.y, hsl.z).getHex());
        Sphere s = new Sphere(new Vector3(0, 0, -5), 1f);
        Ray r = new Ray();
        Vector3 hit = r.intersectSphere(s, new Vector3());
        assertEquals(-4f, hit.z, 1e-5f);
        assertNull(new Ray(new Vector3(3, 0, 0), new Vector3(0, 0, -1)).intersectSphere(s, new Vector3()));
        Plane ground = new Plane(new Vector3(0, 1, 0), 0f);
        Vector3 g = new Ray(new Vector3(0, 2, 0), new Vector3(1, -1, 0)).intersectPlane(ground, new Vector3());
        assertEquals(2f, g.x, 1e-5f);
        Box3 box = new Box3(new Vector3(-1, -1, -11), new Vector3(1, 1, -9));
        assertEquals(-9f, r.intersectBox(box, new Vector3()).z, 1e-5f);
        Raycaster rc = new Raycaster();
        rc.set(new Vector3(1, 2, 3), new Vector3(0, 1, 0));
        assertEquals(2f, rc.ray.origin.y, 0f);
        List<Vector3> pts = new ArrayList<Vector3>(Arrays.asList(new Vector3(-1, 0, 0), new Vector3(1, 0, 0)));
        assertEquals(1f, new Sphere().setFromPoints(pts).radius, 1e-5f);
    }

    @Test
    void helpersBuildTheirLines() {
        assertEquals(3, new AxesHelper(2f).getChildren().size());
        GridHelper grid = new GridHelper(10f, 10);
        assertEquals(2, grid.getChildren().size());
        assertEquals(20 * 2, ((MeshNode) grid.getChildren().get(0)).geometry.getVertexCount());
        MeshNode box = new MeshNode(new BoxGeometry(2, 2, 2));
        box.position.set(3, 0, 0);
        BoxHelper bh = new BoxHelper(box);
        Box3 b = new Box3().setFromArray(bh.geometry.getPositions());
        assertEquals(24, bh.geometry.getVertexCount());
        assertEquals(4f, b.max.x, 1e-5f);
        PerspectiveCamera cam = new PerspectiveCamera(60, 1, 1, 10);
        CameraHelper ch = new CameraHelper(cam);
        Box3 cb = new Box3().setFromArray(ch.geometry.getPositions());
        assertEquals(-10f, cb.min.z, 1e-3f);
        DirectionalLight sun = new DirectionalLight();
        sun.position.set(0, 5, 0);
        DirectionalLightHelper dh = new DirectionalLightHelper(sun);
        assertEquals(10, ((MeshNode) dh.getChildren().get(0)).geometry.getVertexCount());
        ArrowHelper arrow = new ArrowHelper(new Vector3(1, 0, 0), new Vector3(), 2f, 0xff0000);
        float[] q = new float[4];
        arrow.getQuaternion(q);
        // +Y turned onto +X: a quarter turn about -Z
        assertEquals(-Math.sqrt(0.5), q[2], 1e-4);
    }
}
