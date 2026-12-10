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

import java.util.ArrayList;
import java.util.List;

/// Finds which meshes a ray hits: tapping objects in a scene, as three.js
/// `Raycaster`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// MeshNode cube = new MeshNode(new BoxGeometry(1, 1, 1), new MeshStandardMaterial(0x44aa88));
/// scene.add(cube);
/// scene.updateMatrixWorld();
/// Raycaster ray = new Raycaster();
/// ray.setFromCamera(0f, 0f, camera, 1f); // the centre of a square view
/// java.util.List<Raycaster.Intersection> hits = ray.intersectObject(scene, true);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, new Label(hits.isEmpty() ? "missed" : "hit at " + hits.get(0).distance));
/// form.show();
/// ```
///
/// Tests run on the CPU against triangles, after a bounding sphere check.
/// Call it on the GPU thread (an animation loop), where world matrices are
/// current.
public class Raycaster {
    /// The ray's origin.
    public final Vector3 origin = new Vector3();
    /// The ray's direction, unit length.
    public final Vector3 direction = new Vector3(0f, 0f, -1f);
    /// The ray, sharing `origin` and `direction` (three.js `raycaster.ray`).
    public final Ray ray = new Ray(origin, direction, true);
    /// Hits nearer than this are ignored.
    public float near;
    /// Hits farther than this are ignored.
    public float far = Float.MAX_VALUE;

    private final float[] inv = new float[16];

    /// Sets the ray.
    ///
    /// #### Parameters
    ///
    /// - `origin`: the origin
    ///
    /// - `direction`: the direction; normalized here
    public void set(Vector3 origin, Vector3 direction) {
        this.origin.copyFrom(origin);
        this.direction.copyFrom(direction).normalize();
    }

    /// Sets the ray from the camera through a point of the view, given in
    /// normalized device coordinates: x and y from -1 to 1, y up. For a tap
    /// at pixel `(px, py)` in a view of `w` by `h`, that is
    /// `x = px * 2f / w - 1` and `y = 1 - py * 2f / h`.
    ///
    /// #### Parameters
    ///
    /// - `x`: horizontal NDC
    ///
    /// - `y`: vertical NDC
    ///
    /// - `camera`: the camera, with a current world matrix
    ///
    /// - `aspect`: the view's width over height
    public void setFromCamera(float x, float y, SceneCamera camera, float aspect) {
        camera.updateMatrixWorld();
        float[] vp = camera.toEngineCamera(aspect).getViewProjection();
        if (!Matrix4.invert(vp, inv)) {
            return;
        }
        Vector3 a = new Vector3(x, y, -1f).applyMatrix4(inv);
        Vector3 b = new Vector3(x, y, 1f).applyMatrix4(inv);
        direction.copyFrom(b).sub(a).normalize();
        if (camera instanceof PerspectiveCamera) {
            // three.js starts a perspective ray at the eye, so distances are
            // measured from the camera, not from the near plane.
            camera.getWorldPosition(origin);
        } else {
            origin.copyFrom(a);
        }
    }

    /// Points the ray through normalized device coordinates, as three.js
    /// `setFromCamera(pointer, camera)` does, using the aspect of the view the
    /// camera was last rendered into.
    ///
    /// #### Parameters
    ///
    /// - `x`: horizontal NDC, -1 at the left edge
    ///
    /// - `y`: vertical NDC, -1 at the bottom edge
    ///
    /// - `camera`: the camera
    public void setFromCamera(float x, float y, SceneCamera camera) {
        setFromCamera(x, y, camera, camera.getLastViewAspect());
    }

    /// Tests one object, and optionally its descendants.
    ///
    /// #### Parameters
    ///
    /// - `object`: the object
    ///
    /// - `recursive`: whether to test descendants
    ///
    /// #### Returns
    ///
    /// the hits, nearest first
    public List<Intersection> intersectObject(Object3D object, boolean recursive) {
        final List<Intersection> out = new ArrayList<Intersection>();
        if (recursive) {
            object.traverseVisible(new Object3D.Visitor() {
                @Override
                public void visit(Object3D o) {
                    test(o, out);
                }
            });
        } else {
            test(object, out);
        }
        for (int i = 1; i < out.size(); i++) {
            for (int j = i; j > 0 && out.get(j).distance < out.get(j - 1).distance; j--) {
                Intersection t = out.get(j);
                out.set(j, out.get(j - 1));
                out.set(j - 1, t);
            }
        }
        return out;
    }

    private void test(Object3D o, List<Intersection> out) {
        if (!(o instanceof MeshNode) || o instanceof Points || o instanceof Line
                || o instanceof LineSegments) {
            return;
        }
        MeshNode mesh = (MeshNode) o;
        BufferGeometry g = mesh.geometry;
        if (g == null || g.getVertexCount() < 3) {
            return;
        }
        float[] m = mesh.getMatrixWorld();
        Vector3 c = g.getBoundingSphereCenter().copy().applyMatrix4(m);
        float sx = (float) Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
        float sy = (float) Math.sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6]);
        float sz = (float) Math.sqrt(m[8] * m[8] + m[9] * m[9] + m[10] * m[10]);
        float r = g.getBoundingSphereRadius() * Math.max(sx, Math.max(sy, sz));
        Vector3 oc = c.sub(origin);
        float along = oc.dot(direction);
        if (oc.dot(oc) - along * along > r * r) {
            return;
        }
        float[] p = g.getPositions();
        int[] idx = g.getIndex();
        int tris = idx != null ? idx.length / 3 : p.length / 9;
        Vector3 a = new Vector3();
        Vector3 b = new Vector3();
        Vector3 d = new Vector3();
        float best = Float.MAX_VALUE;
        int bestFace = -1;
        for (int t = 0; t < tris; t++) {
            int ia = idx != null ? idx[t * 3] : t * 3;
            int ib = idx != null ? idx[t * 3 + 1] : t * 3 + 1;
            int ic = idx != null ? idx[t * 3 + 2] : t * 3 + 2;
            a.set(p[ia * 3], p[ia * 3 + 1], p[ia * 3 + 2]).applyMatrix4(m);
            b.set(p[ib * 3], p[ib * 3 + 1], p[ib * 3 + 2]).applyMatrix4(m);
            d.set(p[ic * 3], p[ic * 3 + 1], p[ic * 3 + 2]).applyMatrix4(m);
            float dist = triangle(a, b, d);
            if (dist >= near && dist <= far && dist < best) {
                best = dist;
                bestFace = t;
            }
        }
        if (bestFace >= 0) {
            Intersection hit = new Intersection();
            hit.distance = best;
            hit.object = mesh;
            hit.faceIndex = bestFace;
            hit.point = direction.copy().multiplyScalar(best).add(origin);
            out.add(hit);
        }
    }

    /// Moller-Trumbore, both faces; returns the distance or -1.
    private float triangle(Vector3 a, Vector3 b, Vector3 c) {
        float e1x = b.x - a.x;
        float e1y = b.y - a.y;
        float e1z = b.z - a.z;
        float e2x = c.x - a.x;
        float e2y = c.y - a.y;
        float e2z = c.z - a.z;
        float px = direction.y * e2z - direction.z * e2y;
        float py = direction.z * e2x - direction.x * e2z;
        float pz = direction.x * e2y - direction.y * e2x;
        float det = e1x * px + e1y * py + e1z * pz;
        if (Math.abs(det) < 1e-9f) {
            return -1f;
        }
        float inv = 1f / det;
        float tx = origin.x - a.x;
        float ty = origin.y - a.y;
        float tz = origin.z - a.z;
        float u = (tx * px + ty * py + tz * pz) * inv;
        if (u < 0f || u > 1f) {
            return -1f;
        }
        float qx = ty * e1z - tz * e1y;
        float qy = tz * e1x - tx * e1z;
        float qz = tx * e1y - ty * e1x;
        float v = (direction.x * qx + direction.y * qy + direction.z * qz) * inv;
        if (v < 0f || u + v > 1f) {
            return -1f;
        }
        float t = (e2x * qx + e2y * qy + e2z * qz) * inv;
        return t >= 0f ? t : -1f;
    }

    /// One hit.
    public static final class Intersection {
        /// Distance from the ray's origin.
        public float distance;
        /// The world point hit.
        public Vector3 point;
        /// The mesh hit.
        public MeshNode object;
        /// The index of the triangle hit.
        public int faceIndex;
    }
}
