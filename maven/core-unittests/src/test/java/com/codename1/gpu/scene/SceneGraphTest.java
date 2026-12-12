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

import com.codename1.gpu.Camera;
import com.codename1.gpu.GpuCapabilities;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Material;
import com.codename1.gpu.Matrix4;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.Texture;
import com.codename1.gpu.VertexBuffer;
import com.codename1.ui.Image;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneGraphTest {
    private static final class Recorder extends GraphicsDevice {
        final List<Material> materials = new ArrayList<Material>();
        final List<float[]> models = new ArrayList<float[]>();
        int instancedCopies;
        int clearColor;

        public GpuCapabilities getCapabilities() { // NOPMD MissingOverride
            return null;
        }

        public Texture createTexture(Image image) { // NOPMD MissingOverride
            return null;
        }

        public Texture createTexture(int width, int height, int[] argb) { // NOPMD MissingOverride
            return null;
        }

        public void clear(int argbColor, boolean color, boolean depth) { // NOPMD MissingOverride
            clearColor = argbColor;
        }

        public void setViewport(int x, int y, int width, int height) { // NOPMD MissingOverride
        }

        public void draw(Mesh mesh, Material material, float[] modelMatrix) { // NOPMD MissingOverride
            materials.add(material);
            models.add(modelMatrix.clone());
        }

        @Override
        public void drawInstanced(Mesh mesh, Material material, float[] matrices, int[] colors, int count) {
            instancedCopies += count;
        }

        public void dispose(VertexBuffer buffer) { // NOPMD MissingOverride
        }

        public void dispose(IndexBuffer buffer) { // NOPMD MissingOverride
        }

        public void dispose(Texture texture) { // NOPMD MissingOverride
        }
    }

    @Test
    void childInheritsParentTransform() {
        Group parent = new Group();
        parent.position.set(1f, 2f, 3f);
        parent.scale.set(2f, 2f, 2f);
        Group child = new Group();
        child.position.set(1f, 0f, 0f);
        parent.add(child);
        parent.updateMatrixWorld();
        Vector3 p = child.getWorldPosition(new Vector3());
        assertEquals(3f, p.x, 1e-5f);
        assertEquals(2f, p.y, 1e-5f);
        assertEquals(3f, p.z, 1e-5f);
    }

    @Test
    void rotationAboutYTurnsXIntoMinusZ() {
        Group parent = new Group();
        parent.rotation.y = (float) (Math.PI / 2);
        Group child = new Group();
        child.position.set(1f, 0f, 0f);
        parent.add(child);
        parent.updateMatrixWorld();
        Vector3 p = child.getWorldPosition(new Vector3());
        assertEquals(0f, p.x, 1e-5f);
        assertEquals(-1f, p.z, 1e-5f);
    }

    @Test
    void addReparentsAndRemoveDetaches() {
        Group a = new Group();
        Group b = new Group();
        Group c = new Group();
        c.name = "c";
        a.add(c);
        b.add(c);
        assertTrue(a.getChildren().isEmpty());
        assertSame(b, c.getParent());
        assertSame(c, b.getObjectByName("c"));
        b.remove(c);
        assertNull(c.getParent());
    }

    @Test
    void cameraLookAtFacesTarget() {
        PerspectiveCamera cam = new PerspectiveCamera(60f, 1f, 0.1f, 100f);
        cam.position.set(3f, 4f, 5f);
        cam.lookAt(0f, 0f, 0f);
        cam.updateMatrixWorld();
        Camera c = cam.toEngineCamera(1f);
        float[] m = cam.getMatrixWorld();
        Vector3 forward = new Vector3(-m[8], -m[9], -m[10]);
        Vector3 toTarget = new Vector3(-3f, -4f, -5f).normalize();
        assertEquals(1f, forward.dot(toTarget), 1e-4f);
        assertEquals(3f, c.getEyeX(), 1e-5f);
    }

    @Test
    void ordinaryObjectLookAtPointsPlusZAtTarget() {
        Group g = new Group();
        g.lookAt(0f, 10f, 0f);
        g.updateMatrixWorld();
        float[] m = g.getMatrixWorld();
        assertEquals(1f, m[9], 1e-4f);
    }

    @Test
    void geometriesFaceOutward() {
        BufferGeometry[] all = {
            new BoxGeometry(1f, 2f, 3f), new SphereGeometry(1f, 12, 8), new PlaneGeometry(2f, 2f, 3, 3),
            new CylinderGeometry(0.5f, 1f, 2f), new ConeGeometry(1f, 2f), new TorusGeometry(1f, 0.3f),
            new TorusKnotGeometry(1f, 0.3f), new CircleGeometry(1f), new RingGeometry(0.5f, 1f),
            new CapsuleGeometry(0.5f, 1f), new IcosahedronGeometry(1f, 1), new OctahedronGeometry(1f, 0),
            new TetrahedronGeometry(1f, 0), new DodecahedronGeometry(1f, 0),
            new LatheGeometry(new float[]{0.2f, -1f, 0.6f, 0f, 0.3f, 1f})
        };
        for (BufferGeometry g : all) {
            String name = g.getClass().getSimpleName();
            assertTrue(g.getVertexCount() > 0, name);
            assertNotNull(g.getNormals(), name);
            float[] p = g.getPositions();
            float[] n = g.getNormals();
            int[] idx = g.getIndex();
            double agree = 0;
            for (int t = 0; t < idx.length; t += 3) {
                int a = idx[t] * 3;
                int b = idx[t + 1] * 3;
                int c = idx[t + 2] * 3;
                Vector3 e1 = new Vector3(p[b] - p[a], p[b + 1] - p[a + 1], p[b + 2] - p[a + 2]);
                Vector3 e2 = new Vector3(p[c] - p[a], p[c + 1] - p[a + 1], p[c + 2] - p[a + 2]);
                Vector3 face = e1.cross(e2);
                agree += face.dot(new Vector3(n[a], n[a + 1], n[a + 2]));
            }
            assertTrue(agree > 0, name + " winds against its normals");
            Mesh m = g.toMesh();
            assertNotNull(m, name);
        }
    }

    @Test
    void boxHasTwentyFourVerticesAndSphereBounds() {
        assertEquals(24, new BoxGeometry().getVertexCount());
        SphereGeometry s = new SphereGeometry(2f, 16, 8);
        assertEquals(2f, s.getBoundingSphereRadius(), 1e-3f);
    }

    @Test
    void dodecahedronHasTwelvePentagons() {
        // 12 pentagons as 3 triangles each, flat shaded
        assertEquals(12 * 3 * 3, new DodecahedronGeometry(1f, 0).getVertexCount());
    }

    @Test
    void rendererDrawsOpaqueThenBlendedBackToFront() {
        Scene scene = new Scene();
        scene.background = 0x112233;
        MeshNode near = new MeshNode(new BoxGeometry(), new MeshBasicMaterial(0xff0000));
        near.material.transparent = true;
        near.material.opacity = 0.5f;
        near.position.z = 2f;
        MeshNode far = new MeshNode(new BoxGeometry(), new MeshBasicMaterial(0x00ff00));
        far.material.transparent = true;
        far.position.z = -2f;
        MeshNode solid = new MeshNode(new SphereGeometry(), new MeshStandardMaterial(0x0000ff));
        MeshNode hidden = new MeshNode(new SphereGeometry(), new MeshStandardMaterial());
        hidden.visible = false;
        scene.add(near, far, solid, hidden, new AmbientLight(0x404040, 1f), new DirectionalLight());
        PerspectiveCamera cam = new PerspectiveCamera();
        cam.position.z = 10f;
        Recorder d = new Recorder();
        SceneRenderer r = new SceneRenderer();
        r.setSize(d, 200, 100);
        r.render(d, scene, cam, 0f);
        assertEquals(0xff112233, d.clearColor);
        assertEquals(3, d.materials.size());
        assertEquals(0xff0000ff, d.materials.get(0).getColor());
        assertEquals(0xff00ff00, d.materials.get(1).getColor());
        assertEquals(0x80ff0000, d.materials.get(2).getColor());
        assertEquals(0xff404040, d.getLight().getAmbientColor());
    }

    @Test
    void instancedMeshDrawsEveryCopy() {
        Scene scene = new Scene();
        InstancedMesh im = new InstancedMesh(new BoxGeometry(), new MeshLambertMaterial(), 50);
        for (int i = 0; i < 50; i++) {
            im.setMatrixAt(i, Matrix4.translation(i, 0f, 0f));
        }
        im.count = 40;
        scene.add(im);
        Recorder d = new Recorder();
        new SceneRenderer().render(d, scene, new PerspectiveCamera(), 0f);
        assertEquals(40, d.instancedCopies);
    }

    @Test
    void raycasterHitsNearestMesh() {
        Scene scene = new Scene();
        MeshNode front = new MeshNode(new BoxGeometry(), new MeshBasicMaterial());
        front.position.z = 1f;
        MeshNode back = new MeshNode(new BoxGeometry(), new MeshBasicMaterial());
        back.position.z = -3f;
        MeshNode aside = new MeshNode(new BoxGeometry(), new MeshBasicMaterial());
        aside.position.x = 5f;
        scene.add(front, back, aside);
        scene.updateMatrixWorld();
        PerspectiveCamera cam = new PerspectiveCamera(50f, 1f, 0.1f, 100f);
        cam.position.z = 10f;
        cam.updateMatrixWorld();
        Raycaster ray = new Raycaster();
        ray.setFromCamera(0f, 0f, cam, 1f);
        List<Raycaster.Intersection> hits = ray.intersectObject(scene, true);
        assertEquals(2, hits.size());
        assertSame(front, hits.get(0).object);
        assertEquals(8.5f, hits.get(0).distance, 1e-3f);
        assertSame(back, hits.get(1).object);
    }

    @Test
    void orbitControlsKeepDistanceWhileRotating() {
        PerspectiveCamera cam = new PerspectiveCamera();
        cam.position.set(0f, 0f, 5f);
        OrbitControls c = new OrbitControls(cam);
        c.enableDamping = false;
        c.rotate(100f, 40f);
        assertTrue(c.update());
        assertEquals(5f, cam.position.length(), 1e-4f);
        c.dolly(0.5f);
        c.update();
        assertEquals(2.5f, cam.position.length(), 1e-4f);
    }

    @Test
    void orbitDampingTurnsAsFarAsNoDamping() {
        PerspectiveCamera plain = new PerspectiveCamera();
        plain.position.set(0f, 0f, 5f);
        OrbitControls a = new OrbitControls(plain);
        a.enableDamping = false;
        a.rotate(120f, 0f);
        a.update(1f / 60f);
        PerspectiveCamera damped = new PerspectiveCamera();
        damped.position.set(0f, 0f, 5f);
        OrbitControls b = new OrbitControls(damped);
        b.enableDamping = true;
        b.rotate(120f, 0f);
        for (int i = 0; i < 2000; i++) {
            b.update(1f / 60f);
        }
        assertEquals(plain.position.x, damped.position.x, 1e-3f);
        assertEquals(plain.position.z, damped.position.z, 1e-3f);
    }

    @Test
    void raycasterHitsInstancesFrontFacesAndLists() {
        PerspectiveCamera cam = new PerspectiveCamera(50f, 1f, 0.1f, 100f);
        cam.position.z = 10f;
        cam.updateMatrixWorld();
        Raycaster ray = new Raycaster();
        ray.setFromCamera(0f, 0f, cam, 1f);

        InstancedMesh im = new InstancedMesh(new BoxGeometry(), new MeshBasicMaterial(), 2);
        im.setMatrixAt(0, com.codename1.gpu.Matrix4.translation(5f, 0f, 0f));
        im.setMatrixAt(1, com.codename1.gpu.Matrix4.translation(0f, 0f, 2f));
        im.updateMatrixWorld();
        List<Raycaster.Intersection> hits = ray.intersectObject(im, false);
        assertEquals(1, hits.size());
        assertEquals(1, hits.get(0).instanceId);
        assertEquals(7.5f, hits.get(0).distance, 1e-3f);

        // A camera inside a front-sided box sees only back faces: no hit.
        MeshNode room = new MeshNode(new BoxGeometry(40, 40, 40), new MeshBasicMaterial());
        room.updateMatrixWorld();
        assertTrue(ray.intersectObject(room, false).isEmpty());
        room.material.side = SceneMaterial.BACK_SIDE;
        assertEquals(1, ray.intersectObject(room, false).size());
        room.material.side = SceneMaterial.DOUBLE_SIDE;
        assertEquals(1, ray.intersectObject(room, false).size());

        MeshNode near = new MeshNode(new BoxGeometry(), new MeshBasicMaterial());
        near.position.z = 1f;
        near.updateMatrixWorld();
        List<Raycaster.Intersection> both = ray.intersectObjects(java.util.Arrays.asList(room, near));
        assertSame(near, both.get(0).object);
        assertSame(room, both.get(1).object);
    }

    @Test
    void cylinderArcAndCapsShareTheirEdge() {
        float start = 0.3f;
        float len = 1.2f;
        CylinderGeometry c = new CylinderGeometry(1f, 1f, 2f, 16, 1, false, start, len);
        float[] p = c.getPositions();
        // every vertex lies within the arc, three.js angle = atan2(x, z)
        for (int i = 0; i < p.length; i += 3) {
            if (p[i] * p[i] + p[i + 2] * p[i + 2] < 1e-6f) {
                continue;
            }
            double a = Math.atan2(p[i], p[i + 2]);
            assertTrue(a >= start - 1e-4 && a <= start + len + 1e-4, "vertex outside the arc at " + a);
        }
        TorusGeometry half = new TorusGeometry(2f, 0.5f, 8, 16, (float) Math.PI);
        float[] t = half.getPositions();
        for (int i = 1; i < t.length; i += 3) {
            assertTrue(t[i] >= -1e-4f, "half torus stays above y = 0");
        }
    }

    @Test
    void orbitDampingSettlesAndHugePinchesStayFinite() {
        PerspectiveCamera cam = new PerspectiveCamera();
        cam.position.set(0f, 0f, 5f);
        OrbitControls c = new OrbitControls(cam);
        c.enableDamping = true;
        c.rotate(50f, 0f);
        int moving = 0;
        while (c.update(1f / 60f) && moving < 5000) {
            moving++;
        }
        assertTrue(moving < 200, "damping stops at an epsilon, took " + moving);
        c.maxDistance = 50f;
        for (int i = 0; i < 300; i++) {
            c.dolly(2f);
            c.update(1f / 60f);
        }
        assertEquals(50f, cam.position.length(), 1e-2f);
        c.dolly(0.5f);
        c.update(1f / 60f);
        assertEquals(25f, cam.position.length(), 1e-2f);
    }

    @Test
    void raycasterClampsInstanceCountAndTestsThePosedGeometry() {
        PerspectiveCamera cam = new PerspectiveCamera(50f, 1f, 0.1f, 100f);
        cam.position.z = 10f;
        cam.updateMatrixWorld();
        Raycaster ray = new Raycaster();
        ray.setFromCamera(0f, 0f, cam, 1f);
        InstancedMesh im = new InstancedMesh(new BoxGeometry(), new MeshBasicMaterial(), 1);
        im.count = 5;
        im.updateMatrixWorld();
        assertEquals(1, ray.intersectObject(im, false).size());
    }

    @Test
    void largeConvexOutlineTriangulatesCompletely() {
        java.util.List<Vector2> outline = new ArrayList<Vector2>();
        for (int i = 0; i < 40; i++) {
            double a = 2 * Math.PI * i / 40;
            outline.add(new Vector2((float) Math.cos(a), (float) Math.sin(a)));
        }
        assertEquals(38, ShapeUtils.triangulateShape(outline, new ArrayList<java.util.List<Vector2>>()).size());
    }

    @Test
    void farTranslatedClockwiseSquareKeepsItsWinding() {
        java.util.List<Vector2> sq = new ArrayList<Vector2>();
        float o = 32768f;
        sq.add(new Vector2(o, o));
        sq.add(new Vector2(o, o + 1));
        sq.add(new Vector2(o + 1, o + 1));
        sq.add(new Vector2(o + 1, o));
        assertEquals(-1f, ShapeUtils.area(sq), 1e-3f);
        assertEquals(2, ShapeUtils.triangulateShape(sq, new ArrayList<java.util.List<Vector2>>()).size());
    }

    @Test
    void holesWithoutAnOutlineGiveNoFaces() {
        java.util.List<java.util.List<Vector2>> holes = new ArrayList<java.util.List<Vector2>>();
        java.util.List<Vector2> h = new ArrayList<Vector2>();
        h.add(new Vector2(0, 0));
        h.add(new Vector2(1, 0));
        h.add(new Vector2(0, 1));
        holes.add(h);
        assertEquals(0, ShapeUtils.triangulateShape(new ArrayList<Vector2>(), holes).size());
    }

    @Test
    void holeBridgeNeverRunsThroughTheHole() {
        java.util.List<Vector2> out = new ArrayList<Vector2>();
        out.add(new Vector2(0, 0));
        out.add(new Vector2(8, 0));
        out.add(new Vector2(8, 8));
        out.add(new Vector2(0, 8));
        java.util.List<Vector2> hole = new ArrayList<Vector2>();
        hole.add(new Vector2(1, 1));
        hole.add(new Vector2(1, 2));
        hole.add(new Vector2(2, 2));
        hole.add(new Vector2(2, 1));
        java.util.List<java.util.List<Vector2>> holes = new ArrayList<java.util.List<Vector2>>();
        holes.add(hole);
        java.util.List<Vector2> all = new ArrayList<Vector2>(out);
        all.addAll(hole);
        double area = 0;
        for (int[] f : ShapeUtils.triangulateShape(out, holes)) {
            Vector2 a = all.get(f[0]);
            Vector2 b = all.get(f[1]);
            Vector2 c = all.get(f[2]);
            area += Math.abs((b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)) / 2;
        }
        assertEquals(63.0, area, 1e-3);
    }
}
