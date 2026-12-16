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

import com.codename1.gpu.GpuCapabilities;
import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Material;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PrimitiveType;
import com.codename1.gpu.Texture;
import com.codename1.gpu.VertexBuffer;
import com.codename1.ui.Image;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Drives the real render pass, so culling, layers, order, wireframe and LOD
/// are judged by what reaches the device rather than by direct calls.
class SceneRendererPassTest {
    private static final class Recorder extends GraphicsDevice {
        final List<Integer> colors = new ArrayList<Integer>();
        final List<PrimitiveType> types = new ArrayList<PrimitiveType>();
        int disposed;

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
        }

        public void setViewport(int x, int y, int width, int height) { // NOPMD MissingOverride
        }

        public void draw(Mesh mesh, Material material, float[] modelMatrix) { // NOPMD MissingOverride
            colors.add(material.getColor() & 0xffffff);
            types.add(mesh.getPrimitiveType());
        }

        public void dispose(VertexBuffer buffer) { // NOPMD MissingOverride
            disposed++;
        }

        public void dispose(IndexBuffer buffer) { // NOPMD MissingOverride
        }

        public void dispose(Texture texture) { // NOPMD MissingOverride
        }
    }

    private static MeshNode box(int color, float x, float y, float z) {
        MeshNode m = new MeshNode(new BoxGeometry(0.5f, 0.5f, 0.5f), new MeshBasicMaterial(color));
        m.position.set(x, y, z);
        return m;
    }

    private static Recorder render(Scene scene, SceneCamera cam) {
        Recorder d = new Recorder();
        SceneRenderer r = new SceneRenderer();
        r.setSize(d, 200, 200);
        r.render(d, scene, cam, 0f);
        return d;
    }

    private static PerspectiveCamera camera() {
        PerspectiveCamera cam = new PerspectiveCamera(60, 1, 0.1f, 100);
        cam.position.set(0, 0, 10);
        return cam;
    }

    @Test
    void frustumCullingKeepsOnlyWhatIsInView() {
        Scene scene = new Scene();
        MeshNode behind = box(0x0000ff, 0, 0, 20);
        MeshNode beside = box(0x00ff00, 40, 0, 0);
        MeshNode above = box(0x00ffff, 0, 40, 0);
        MeshNode inView = box(0xff0000, 2, 1, 0);
        MeshNode corner = box(0xffff00, 5.5f, 0, 0);
        scene.add(behind, beside, above, inView, corner);
        Recorder d = render(scene, camera());
        assertTrue(d.colors.contains(0xff0000));
        // half width at z=0 is 10*tan(30deg) = 5.77; a box at 5.5 straddles it
        assertTrue(d.colors.contains(0xffff00));
        assertFalse(d.colors.contains(0x0000ff));
        assertFalse(d.colors.contains(0x00ff00));
        assertFalse(d.colors.contains(0x00ffff));
        beside.frustumCulled = false;
        assertTrue(render(scene, camera()).colors.contains(0x00ff00));
    }

    @Test
    void cameraLayersFilterObjects() {
        Scene scene = new Scene();
        MeshNode a = box(0xff0000, 0, 0, 0);
        MeshNode b = box(0x00ff00, 1, 0, 0);
        b.layers.set(2);
        scene.add(a, b);
        PerspectiveCamera cam = camera();
        Recorder d = render(scene, cam);
        assertEquals(1, d.colors.size());
        assertEquals(0xff0000, (int) d.colors.get(0));
        cam.layers.enable(2);
        assertEquals(2, render(scene, cam).colors.size());
    }

    @Test
    void renderOrderSetsDrawOrder() {
        Scene scene = new Scene();
        MeshNode first = box(0xff0000, 0, 0, 0);
        MeshNode second = box(0x00ff00, 1, 0, 0);
        first.renderOrder = 5;
        second.renderOrder = -1;
        scene.add(first, second);
        Recorder d = render(scene, camera());
        assertEquals(0x00ff00, (int) d.colors.get(0));
        assertEquals(0xff0000, (int) d.colors.get(1));
    }

    @Test
    void wireframeDrawsLines() {
        Scene scene = new Scene();
        MeshNode m = box(0xff0000, 0, 0, 0);
        m.material.wireframe = true;
        scene.add(m);
        assertEquals(PrimitiveType.LINES, render(scene, camera()).types.get(0));
        m.material.wireframe = false;
        assertEquals(PrimitiveType.TRIANGLES, render(scene, camera()).types.get(0));
    }

    @Test
    void lodPicksTheLevelOnTheFirstFrame() {
        Scene scene = new Scene();
        LOD lod = new LOD();
        lod.addLevel(box(0xff0000, 0, 0, 0), 0);
        lod.addLevel(box(0x00ff00, 0, 0, 0), 5);
        lod.addLevel(box(0x0000ff, 0, 0, 0), 50);
        scene.add(lod);
        Recorder d = render(scene, camera());
        assertEquals(1, d.colors.size());
        assertEquals(0x00ff00, (int) d.colors.get(0));
        PerspectiveCamera close = camera();
        close.position.z = 2;
        d = render(scene, close);
        assertEquals(0xff0000, (int) d.colors.get(0));
        assertEquals(1, d.colors.size());
    }

    @Test
    void updatedGeometryReusesOrFreesItsBuffers() {
        Recorder d = new Recorder();
        Recorder other = new Recorder();
        SceneRenderer r = new SceneRenderer();
        r.setSize(d, 200, 200);
        SceneRenderer r2 = new SceneRenderer();
        r2.setSize(other, 200, 200);
        BufferGeometry g = new BufferGeometry().setPositions(new float[] {0, 0, 0, 1, 0, 0});
        Mesh first = g.toMesh(d);
        g.setPositions(new float[] {0, 0, 0, 2, 0, 0});
        assertSame(first, g.toMesh(d), "same size refills in place");
        assertEquals(2f, first.getVertices().getData()[8], 0f);
        g.setPositions(new float[] {0, 0, 0, 2, 0, 0, 3, 0, 0, 4, 0, 0});
        assertNotSame(first, g.toMesh(d));
        r2.render(other, new Scene(), camera(), 0f);
        assertEquals(0, other.disposed, "another device never frees this device's buffers");
        r.render(d, new Scene(), camera(), 0f);
        assertEquals(1, d.disposed, "the replaced buffer is freed on its own device's next frame");
        r.render(d, new Scene(), camera(), 0f);
        assertEquals(1, d.disposed, "and only once");
        BoxHelper helper = new BoxHelper(box(0xff0000, 0, 0, 0));
        Mesh hm = helper.geometry.toMesh();
        int rev = helper.geometry.getRevision();
        helper.update();
        assertEquals(rev, helper.geometry.getRevision(), "an unchanged box does not touch the geometry");
        assertSame(hm, helper.geometry.toMesh());
    }

    @Test
    void geometrySharedByMeshAndPointsKeepsItsBuffers() {
        BufferGeometry g = new SphereGeometry(1f, 8, 6);
        Scene scene = new Scene();
        scene.add(new MeshNode(g, new MeshBasicMaterial(0xff0000)));
        scene.add(new Points(g, new PointsMaterial(0x00ff00)));
        Recorder d = new Recorder();
        SceneRenderer r = new SceneRenderer();
        r.setSize(d, 200, 200);
        r.render(d, scene, camera(), 0f);
        com.codename1.gpu.VertexBuffer vb = g.toMesh(d).getVertices();
        for (int i = 0; i < 3; i++) {
            r.render(d, scene, camera(), 0f);
        }
        assertSame(vb, g.toMesh(d).getVertices(), "switching triangles and points reuses the buffers");
        assertEquals(0, d.disposed);
        assertTrue(d.types.contains(PrimitiveType.POINTS));
        assertTrue(d.types.contains(PrimitiveType.TRIANGLES));
    }
}
