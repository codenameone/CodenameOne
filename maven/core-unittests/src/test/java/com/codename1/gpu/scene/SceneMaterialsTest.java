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

import com.codename1.gpu.Light;
import com.codename1.gpu.Material;
import com.codename1.gpu.shader.ShaderMaterial;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneMaterialsTest {
    private static float[] uniform(Material m, String name) {
        ShaderMaterial s = m.getShader();
        int slot = s.getUniformSlot(name);
        float[] v = s.getUniformValues();
        return new float[] {v[slot * 4], v[slot * 4 + 1], v[slot * 4 + 2], v[slot * 4 + 3]};
    }

    @Test
    void viewSpaceMaterialsFollowTheCamera() {
        PerspectiveCamera cam = new PerspectiveCamera(50, 1, 0.5f, 20);
        cam.position.set(5, 0, 0);
        cam.lookAt(0, 0, 0);
        cam.updateMatrixWorld();
        Light light = new Light();
        for (NodeMaterial m : new NodeMaterial[] {new MeshNormalMaterial(), new MeshMatcapMaterial(),
                new MeshDepthMaterial()}) {
            m.beforeDraw(cam, cam.toEngineCamera(1f), light);
            Material em = m.toEngineMaterial();
            assertNotNull(em.getShader(), m.getClass().getSimpleName());
            assertNotNull(em.getShader().get(ShaderMaterial.Hook.BASE_COLOR));
            // the camera looks down -X, so its back axis is +X
            assertEquals(1f, uniform(em, NodeMaterial.BACK)[0], 1e-4f);
        }
        MeshDepthMaterial depth = new MeshDepthMaterial();
        depth.beforeDraw(cam, cam.toEngineCamera(1f), light);
        float[] range = uniform(depth.toEngineMaterial(), "cn1DepthRange");
        assertEquals(0.5f, range[0], 1e-5f);
        assertEquals(20f, range[1], 1e-5f);
    }

    @Test
    void toonTakesTheAmbientLight() {
        MeshToonMaterial toon = new MeshToonMaterial(0xff8800);
        Light light = new Light();
        light.setAmbientColor(0xff336699);
        toon.beforeDraw(null, null, light);
        float[] a = uniform(toon.toEngineMaterial(), "cn1ToonAmbient");
        assertEquals(0x33 / 255f, a[0], 1e-5f);
        assertEquals(0x99 / 255f, a[2], 1e-5f);
        assertEquals(Material.Type.UNLIT, toon.toEngineMaterial().getType());
    }

    @Test
    void dashedLinesMeasureTheirLength() {
        Line line = new Line(new BufferGeometry().setPositions(new float[] {0, 0, 0, 3, 0, 0, 3, 4, 0}),
                new LineDashedMaterial(0xffffff, 1f, 0.5f));
        line.computeLineDistances();
        float[] uv = line.geometry.getUvs();
        assertEquals(3f, uv[2], 1e-5f);
        assertEquals(7f, uv[4], 1e-5f);
        LineSegments seg = new LineSegments(new BufferGeometry().setPositions(
                new float[] {0, 0, 0, 1, 0, 0, 5, 0, 0, 5, 2, 0}), new LineDashedMaterial());
        seg.computeLineDistances();
        assertArrayEquals(new float[] {0, 0, 1, 0, 1, 0, 3, 0}, seg.geometry.getUvs(), 1e-5f);
        LineDashedMaterial m = (LineDashedMaterial) line.material;
        m.beforeDraw(null, null, new Light());
        assertNotNull(m.toEngineMaterial().getShader().get(ShaderMaterial.Hook.DISCARD));
        assertEquals(0.5f, uniform(m.toEngineMaterial(), "cn1Dash")[1], 1e-6f);
    }

    @Test
    void physicalLayersOnlyWhenUsed() {
        MeshPhysicalMaterial p = new MeshPhysicalMaterial(0x3366ff);
        assertNull(p.toEngineMaterial().getShader());
        assertFalse(p.isBlended());
        p.clearcoat = 1f;
        assertNotNull(p.toEngineMaterial().getShader().get(ShaderMaterial.Hook.EMISSIVE));
        p.transmission = 1f;
        assertTrue(p.isBlended());
        int alpha = p.toEngineMaterial().getColor() >>> 24;
        assertTrue(alpha < 40, "alpha " + alpha);
        assertFalse(p.transparent);
        assertEquals(Material.Type.PBR, p.toEngineMaterial().getType());
    }
}
