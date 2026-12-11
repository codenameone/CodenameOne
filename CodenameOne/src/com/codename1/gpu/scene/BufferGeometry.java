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

import com.codename1.gpu.GraphicsDevice;
import com.codename1.gpu.IndexBuffer;
import com.codename1.gpu.Mesh;
import com.codename1.gpu.PrimitiveType;
import com.codename1.gpu.VertexBuffer;
import com.codename1.gpu.VertexFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/// Vertex data on the CPU, shaped like three.js `BufferGeometry`: positions,
/// normals and texture coordinates as flat float arrays, plus an optional
/// index. The GPU mesh is built from it on first draw and rebuilt after
/// `setNeedsUpdate()`.
///
/// Indices are 16 bit, as everywhere in `com.codename1.gpu`, so one geometry
/// holds at most 65536 vertices.
public class BufferGeometry {
    private float[] positions = new float[0];
    private float[] normals;
    private float[] uvs;
    private int[] index;
    private Mesh mesh;
    private boolean meshDirty;
    // GPU meshes this layer replaced or dropped, as {device, mesh} pairs. A
    // buffer has no finalizer, so one that is just forgotten keeps its native
    // memory; each renderer frees its own device's entries on the GPU thread at
    // the start of the next frame. dispose() may run on the EDT, so the list is
    // an immutable array swapped atomically, never a shared mutable list.
    private static final AtomicReference<Object[]> RETIRED = new AtomicReference<Object[]>(new Object[0]);
    // The device whose draw uploaded `mesh`; its handles belong to that device.
    private GraphicsDevice meshDevice;
    private PrimitiveType primitive = PrimitiveType.TRIANGLES;
    private float boundingRadius = -1f;
    private final Vector3 boundingCenter = new Vector3();
    private BufferGeometry wireframe;
    private int revision;

    /// Copies `xyz` into this geometry's own positions, marking it changed
    /// only when a value differs; for helpers that refresh every frame.
    ///
    /// #### Parameters
    ///
    /// - `xyz`: the positions; the geometry keeps a copy
    void updatePositions(float[] xyz) {
        if (positions == null || positions == xyz || positions.length != xyz.length) { // NOPMD CompareObjectsWithEquals - identity is the intent
            float[] own = new float[xyz.length];
            System.arraycopy(xyz, 0, own, 0, xyz.length);
            setPositions(own);
            return;
        }
        boolean same = true;
        for (int i = 0; i < xyz.length; i++) {
            if (positions[i] != xyz[i]) {
                positions[i] = xyz[i];
                same = false;
            }
        }
        if (!same) {
            setNeedsUpdate();
        }
    }

    /// Sets the positions, three floats per vertex (three.js
    /// `setAttribute('position', ...)`).
    ///
    /// #### Parameters
    ///
    /// - `xyz`: the positions; kept, not copied
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setPositions(float[] xyz) {
        if (xyz.length % 3 != 0) {
            throw new IllegalArgumentException("positions must be a multiple of 3");
        }
        if (xyz.length / 3 > 65536) {
            throw new IllegalArgumentException("more than 65536 vertices");
        }
        positions = xyz;
        return setNeedsUpdate();
    }

    /// Sets the normals, three floats per vertex.
    ///
    /// #### Parameters
    ///
    /// - `xyz`: the normals; kept, not copied
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setNormals(float[] xyz) {
        normals = xyz;
        return setNeedsUpdate();
    }

    /// Sets the texture coordinates, two floats per vertex.
    ///
    /// #### Parameters
    ///
    /// - `uv`: the coordinates; kept, not copied
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setUvs(float[] uv) {
        uvs = uv;
        return setNeedsUpdate();
    }

    /// Sets the triangle (or line) index (three.js `setIndex`).
    ///
    /// #### Parameters
    ///
    /// - `indices`: vertex indices; null for non-indexed drawing
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setIndex(int[] indices) {
        index = indices;
        return setNeedsUpdate();
    }

    /// The positions array.
    ///
    /// #### Returns
    ///
    /// the live array
    public float[] getPositions() {
        return positions;
    }

    /// The normals array, or null.
    ///
    /// #### Returns
    ///
    /// the live array
    public float[] getNormals() {
        return normals;
    }

    /// The texture coordinate array, or null.
    ///
    /// #### Returns
    ///
    /// the live array
    public float[] getUvs() {
        return uvs;
    }

    /// The index, or null.
    ///
    /// #### Returns
    ///
    /// the live array
    public int[] getIndex() {
        return index;
    }

    /// The number of vertices.
    ///
    /// #### Returns
    ///
    /// positions / 3
    public int getVertexCount() {
        return positions.length / 3;
    }

    /// Marks the arrays as changed, so the GPU copy is rebuilt (three.js
    /// `attribute.needsUpdate = true`).
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setNeedsUpdate() {
        // keep the mesh: toMesh() refills its buffers in place when the sizes
        // still fit, so a geometry updated every frame allocates nothing
        meshDirty = true;
        boundingRadius = -1f;
        dropWireframe();
        revision++;
        return this;
    }

    /// Counts `setNeedsUpdate` calls, so derived geometry knows when to rebuild.
    int getRevision() {
        return revision;
    }

    /// The edges of this geometry's triangles as line segments, built once
    /// and reused until `setNeedsUpdate`; what a `wireframe` material draws.
    ///
    /// #### Returns
    ///
    /// the edge geometry
    BufferGeometry wireframe() {
        if (wireframe == null || wireframe.getVertexCount() == 0 && getVertexCount() > 0) {
            wireframe = new WireframeGeometry(this);
        }
        return wireframe;
    }

    /// Recomputes smooth normals from the triangles, averaging the face
    /// normals around each shared vertex.
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry computeVertexNormals() {
        int vc = getVertexCount();
        float[] n = new float[vc * 3];
        int triCount = index != null ? index.length / 3 : vc / 3;
        for (int t = 0; t < triCount; t++) {
            int a = index != null ? index[t * 3] : t * 3;
            int b = index != null ? index[t * 3 + 1] : t * 3 + 1;
            int c = index != null ? index[t * 3 + 2] : t * 3 + 2;
            float ux = positions[b * 3] - positions[a * 3];
            float uy = positions[b * 3 + 1] - positions[a * 3 + 1];
            float uz = positions[b * 3 + 2] - positions[a * 3 + 2];
            float vx = positions[c * 3] - positions[a * 3];
            float vy = positions[c * 3 + 1] - positions[a * 3 + 1];
            float vz = positions[c * 3 + 2] - positions[a * 3 + 2];
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            int[] corners = {a, b, c};
            for (int k = 0; k < 3; k++) {
                n[corners[k] * 3] += nx;
                n[corners[k] * 3 + 1] += ny;
                n[corners[k] * 3 + 2] += nz;
            }
        }
        for (int i = 0; i < vc; i++) {
            float x = n[i * 3];
            float y = n[i * 3 + 1];
            float z = n[i * 3 + 2];
            float l = (float) Math.sqrt(x * x + y * y + z * z);
            if (l > 0f) {
                n[i * 3] = x / l;
                n[i * 3 + 1] = y / l;
                n[i * 3 + 2] = z / l;
            }
        }
        return setNormals(n);
    }

    /// Moves every vertex (three.js `translate`).
    ///
    /// #### Parameters
    ///
    /// - `x`: offset x
    ///
    /// - `y`: offset y
    ///
    /// - `z`: offset z
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry translate(float x, float y, float z) {
        for (int i = 0; i < positions.length; i += 3) {
            positions[i] += x;
            positions[i + 1] += y;
            positions[i + 2] += z;
        }
        return setNeedsUpdate();
    }

    /// Scales every vertex (three.js `scale`); normals are renormalized.
    ///
    /// #### Parameters
    ///
    /// - `x`: factor x
    ///
    /// - `y`: factor y
    ///
    /// - `z`: factor z
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry scale(float x, float y, float z) {
        for (int i = 0; i < positions.length; i += 3) {
            positions[i] *= x;
            positions[i + 1] *= y;
            positions[i + 2] *= z;
        }
        if (normals != null) {
            for (int i = 0; i < normals.length; i += 3) {
                float nx = normals[i] / x;
                float ny = normals[i + 1] / y;
                float nz = normals[i + 2] / z;
                float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (l > 0f) {
                    normals[i] = nx / l;
                    normals[i + 1] = ny / l;
                    normals[i + 2] = nz / l;
                }
            }
        }
        return setNeedsUpdate();
    }

    /// Centre of the bounding sphere in local space.
    ///
    /// #### Returns
    ///
    /// the live centre
    public Vector3 getBoundingSphereCenter() {
        computeBounds();
        return boundingCenter;
    }

    /// Radius of the bounding sphere in local space.
    ///
    /// #### Returns
    ///
    /// the radius
    public float getBoundingSphereRadius() {
        computeBounds();
        return boundingRadius;
    }

    private void computeBounds() {
        if (boundingRadius >= 0f) {
            return;
        }
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < positions.length; i += 3) {
            minX = Math.min(minX, positions[i]);
            minY = Math.min(minY, positions[i + 1]);
            minZ = Math.min(minZ, positions[i + 2]);
            maxX = Math.max(maxX, positions[i]);
            maxY = Math.max(maxY, positions[i + 1]);
            maxZ = Math.max(maxZ, positions[i + 2]);
        }
        if (positions.length == 0) {
            boundingCenter.set(0f, 0f, 0f);
            boundingRadius = 0f;
            return;
        }
        boundingCenter.set((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f);
        float r2 = 0f;
        for (int i = 0; i < positions.length; i += 3) {
            float dx = positions[i] - boundingCenter.x;
            float dy = positions[i + 1] - boundingCenter.y;
            float dz = positions[i + 2] - boundingCenter.z;
            r2 = Math.max(r2, dx * dx + dy * dy + dz * dz);
        }
        boundingRadius = (float) Math.sqrt(r2);
    }

    /// How the vertices are assembled; triangles unless a line or point
    /// object says otherwise.
    ///
    /// #### Parameters
    ///
    /// - `type`: the primitive type
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry setPrimitiveType(PrimitiveType type) {
        if (type != primitive) {
            primitive = type;
            if (mesh != null) {
                // Same buffers, assembled differently: a geometry shared by a
                // mesh and a Points or LineSegments must not re-upload per draw.
                mesh = new Mesh(mesh.getVertices(), mesh.getIndices(), type);
            }
        }
        return this;
    }

    /// The GPU mesh for these arrays, built on first use.
    ///
    /// #### Returns
    ///
    /// the mesh
    public Mesh toMesh() {
        if (mesh != null && !meshDirty) {
            return mesh;
        }
        meshDirty = false;
        int vc = getVertexCount();
        if (normals == null && primitive == PrimitiveType.TRIANGLES && vc >= 3) {
            computeVertexNormals();
        }
        float[] v = new float[vc * 8];
        for (int i = 0; i < vc; i++) {
            int o = i * 8;
            v[o] = positions[i * 3];
            v[o + 1] = positions[i * 3 + 1];
            v[o + 2] = positions[i * 3 + 2];
            if (normals != null) {
                v[o + 3] = normals[i * 3];
                v[o + 4] = normals[i * 3 + 1];
                v[o + 5] = normals[i * 3 + 2];
            } else {
                v[o + 4] = 1f;
            }
            if (uvs != null) {
                v[o + 6] = uvs[i * 2];
                v[o + 7] = uvs[i * 2 + 1];
            }
        }
        if (mesh != null) {
            IndexBuffer old = mesh.getIndices();
            boolean sameIndex = index == null ? old == null : old != null && old.getIndexCount() == index.length;
            if (sameIndex && mesh.getVertices().getVertexCount() == Math.max(1, vc)) {
                mesh.getVertices().setData(v);
                if (index != null) {
                    old.setData(index);
                }
                return mesh;
            }
            retire(meshDevice, mesh);
        }
        VertexBuffer vb = new VertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, Math.max(1, vc));
        vb.setData(v);
        if (index != null) {
            IndexBuffer ib = new IndexBuffer(index.length);
            ib.setData(index);
            mesh = new Mesh(vb, ib, primitive);
        } else {
            mesh = new Mesh(vb, primitive);
        }
        return mesh;
    }

    /// Drops the GPU copy (three.js `dispose()`); it is rebuilt if the
    /// geometry is drawn again. Safe from any thread: it only queues the
    /// geometry, and the next frame of the device that uploaded it frees the
    /// buffers on the GPU thread, whether or not it is drawn again.
    public void dispose() {
        enqueue(null, this);
    }

    /// Queues an object whose GPU resources the next frame frees: a geometry
    /// or a material that asked to be disposed.
    static void requestRelease(Object o) {
        enqueue(null, o);
    }

    // GPU thread only: frees this geometry's buffers on the device that owns them.
    private void dropNow(GraphicsDevice device) {
        if (mesh != null && meshDevice == device) { // NOPMD CompareObjectsWithEquals - identity is the intent
            freeMesh(device, mesh);
        }
        mesh = null;
        meshDevice = null;
        if (wireframe != null) {
            wireframe.dropNow(device);
            wireframe = null;
        }
    }

    private static void freeMesh(GraphicsDevice device, Mesh m) {
        device.dispose(m.getVertices());
        if (m.getIndices() != null) {
            device.dispose(m.getIndices());
        }
    }

    // Whether a queued dispose request belongs to `device`'s frame: the device
    // that uploaded it, or any device when nothing was uploaded.
    private static boolean ownedBy(Object o, GraphicsDevice device) {
        GraphicsDevice owner = null;
        if (o instanceof BufferGeometry) {
            owner = ((BufferGeometry) o).meshDevice;
        } else if (o instanceof SceneMaterial) {
            owner = ((SceneMaterial) o).textureDevice();
        }
        return owner == null || owner == device // NOPMD CompareObjectsWithEquals - identity is the intent
                || isDead(owner);
    }

    // Devices whose view was torn down. Their handles died with the context,
    // so any frame drops a queued entry naming one without freeing anything,
    // instead of keeping it, and what it pins, forever.
    private static final AtomicReference<Object[]> DEAD = new AtomicReference<Object[]>(new Object[0]);

    private static boolean isDead(GraphicsDevice d) {
        Object[] dead = DEAD.get();
        for (int i = 0; i < dead.length; i++) { // NOPMD ForLoopCanBeForeach - per-frame loop
            if (dead[i] == d) { // NOPMD CompareObjectsWithEquals - identity is the intent
                return true;
            }
        }
        return false;
    }

    /// Called on the GPU thread as `device` is torn down: frees what is
    /// queued for it while it can, and marks it so later requests naming it
    /// are dropped by whichever view draws next.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device going away
    static void deviceDisposed(GraphicsDevice device) {
        releaseRetired(device);
        while (true) {
            Object[] cur = DEAD.get();
            if (isDead(device)) {
                return;
            }
            Object[] next = new Object[cur.length + 1];
            System.arraycopy(cur, 0, next, 0, cur.length);
            next[cur.length] = device;
            if (DEAD.compareAndSet(cur, next)) {
                return;
            }
        }
    }

    private void dropWireframe() {
        if (wireframe != null) {
            wireframe.dispose();
            wireframe = null;
        }
    }

    private static void retire(GraphicsDevice device, Mesh m) {
        if (m == null || device == null) {
            // never drawn, so it holds no GPU handles
            return;
        }
        enqueue(device, m);
    }

    private static void enqueue(GraphicsDevice device, Object m) {
        while (true) {
            Object[] cur = RETIRED.get();
            Object[] next = new Object[cur.length + 2];
            System.arraycopy(cur, 0, next, 0, cur.length);
            next[cur.length] = device;
            next[cur.length + 1] = m;
            if (RETIRED.compareAndSet(cur, next)) {
                return;
            }
        }
    }

    /// The GPU mesh for these arrays, recording `device` as the owner of its
    /// buffers so that a later drop frees them on that device only.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device about to draw it
    ///
    /// #### Returns
    ///
    /// the mesh
    Mesh toMesh(GraphicsDevice device) {
        if (meshDevice != device && mesh != null) {
            retire(meshDevice, mesh);
            mesh = null;
        }
        meshDevice = device;
        return toMesh();
    }

    /// Frees the GPU buffers of meshes `device` uploaded and that were dropped
    /// since the last call. The renderer calls it on the GPU thread once per
    /// frame; entries of other devices are left for their own renderers.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device that owns the buffers
    static void releaseRetired(GraphicsDevice device) {
        while (true) {
            Object[] cur = RETIRED.get();
            if (cur.length == 0) {
                return;
            }
            int keep = 0;
            for (int i = 0; i < cur.length; i += 2) {
                if (!mine(cur, i, device)) {
                    keep += 2;
                }
            }
            if (keep == cur.length) {
                return;
            }
            Object[] next = new Object[keep];
            int k = 0;
            for (int i = 0; i < cur.length; i += 2) {
                if (!mine(cur, i, device)) {
                    next[k++] = cur[i];
                    next[k++] = cur[i + 1];
                }
            }
            if (RETIRED.compareAndSet(cur, next)) {
                for (int i = 0; i < cur.length; i += 2) {
                    if (mine(cur, i, device)) {
                        release(cur[i + 1], device);
                    }
                }
                return;
            }
        }
    }

    // Ownership is decided on the GPU thread, which is the only writer of
    // meshDevice and of a material's texture device, so the decision made
    // while filtering still holds when the entry is released. That holds
    // because a geometry or material is drawn by one view at a time: moving
    // it to another view is supported (toMesh(device) retires the old
    // upload), drawing it in two live views on two GPU threads at once is
    // not, as every other GPU-thread field here would race too.
    private static boolean mine(Object[] cur, int i, GraphicsDevice device) {
        if (cur[i] != null) {
            return cur[i] == device; // NOPMD CompareObjectsWithEquals - identity is the intent
        }
        return ownedBy(cur[i + 1], device);
    }

    private static void release(Object o, GraphicsDevice device) {
        if (o instanceof Mesh) {
            freeMesh(device, (Mesh) o);
        } else if (o instanceof BufferGeometry) {
            ((BufferGeometry) o).dropNow(device);
        } else if (o instanceof SceneMaterial) {
            ((SceneMaterial) o).releaseTextures(device);
        }
    }

    /// Fills this geometry from a parametric surface: `(u, v)` over a grid of
    /// `uSegments` by `vSegments` cells. The shape generators are built on it.
    ///
    /// #### Parameters
    ///
    /// - `uSegments`: cells along u
    ///
    /// - `vSegments`: cells along v
    ///
    /// - `surface`: writes position and normal for each grid point
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry fromSurface(int uSegments, int vSegments, Surface surface) {
        int vc = (uSegments + 1) * (vSegments + 1);
        float[] p = new float[vc * 3];
        float[] n = new float[vc * 3];
        float[] t = new float[vc * 2];
        float[] pn = new float[6];
        int k = 0;
        for (int j = 0; j <= vSegments; j++) {
            float v = (float) j / vSegments;
            for (int i = 0; i <= uSegments; i++) {
                float u = (float) i / uSegments;
                surface.point(u, v, pn);
                p[k * 3] = pn[0];
                p[k * 3 + 1] = pn[1];
                p[k * 3 + 2] = pn[2];
                n[k * 3] = pn[3];
                n[k * 3 + 1] = pn[4];
                n[k * 3 + 2] = pn[5];
                t[k * 2] = u;
                t[k * 2 + 1] = v;
                k++;
            }
        }
        int[] idx = new int[uSegments * vSegments * 6];
        int o = 0;
        for (int j = 0; j < vSegments; j++) {
            for (int i = 0; i < uSegments; i++) {
                int a = j * (uSegments + 1) + i;
                int b = a + uSegments + 1;
                idx[o++] = a;
                idx[o++] = b;
                idx[o++] = a + 1;
                idx[o++] = b;
                idx[o++] = b + 1;
                idx[o++] = a + 1;
            }
        }
        orientOutward(p, n, idx);
        setPositions(p);
        setNormals(n);
        setUvs(t);
        return setIndex(idx);
    }

    /// Flips the winding of every triangle when, on balance, the triangles
    /// face against the supplied normals. Generators then need not derive
    /// which parameter direction is counter clockwise for each surface.
    static void orientOutward(float[] p, float[] n, int[] idx) {
        double sum = 0;
        for (int t = 0; t + 2 < idx.length; t += 3) {
            int a = idx[t] * 3;
            int b = idx[t + 1] * 3;
            int c = idx[t + 2] * 3;
            float ux = p[b] - p[a];
            float uy = p[b + 1] - p[a + 1];
            float uz = p[b + 2] - p[a + 2];
            float vx = p[c] - p[a];
            float vy = p[c + 1] - p[a + 1];
            float vz = p[c + 2] - p[a + 2];
            float fx = uy * vz - uz * vy;
            float fy = uz * vx - ux * vz;
            float fz = ux * vy - uy * vx;
            sum += fx * (n[a] + n[b] + n[c]) + fy * (n[a + 1] + n[b + 1] + n[c + 1])
                    + fz * (n[a + 2] + n[b + 2] + n[c + 2]);
        }
        if (sum < 0) {
            for (int t = 0; t + 2 < idx.length; t += 3) {
                int tmp = idx[t + 1];
                idx[t + 1] = idx[t + 2];
                idx[t + 2] = tmp;
            }
        }
    }

    /// Appends another geometry's triangles to this one; both must carry
    /// normals and texture coordinates and be indexed.
    ///
    /// #### Parameters
    ///
    /// - `other`: the geometry to append
    ///
    /// #### Returns
    ///
    /// this geometry
    public BufferGeometry merge(BufferGeometry other) {
        if (other.normals == null || other.uvs == null || other.index == null
                || (positions.length > 0 && (normals == null || uvs == null || index == null))) {
            throw new IllegalArgumentException("merge needs indexed geometries with normals and uvs");
        }
        int base = getVertexCount();
        float[] p = concat(positions, other.positions);
        float[] n = concat(normals == null ? new float[0] : normals, other.normals);
        float[] t = concat(uvs == null ? new float[0] : uvs, other.uvs);
        int[] own = index == null ? new int[0] : index;
        int[] idx = new int[own.length + other.index.length];
        System.arraycopy(own, 0, idx, 0, own.length);
        for (int i = 0; i < other.index.length; i++) {
            idx[own.length + i] = other.index[i] + base;
        }
        setPositions(p);
        setNormals(n);
        setUvs(t);
        return setIndex(idx);
    }

    private static float[] concat(float[] a, float[] b) {
        float[] r = new float[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /// A parametric surface for `fromSurface`.
    public interface Surface {
        /// Writes the point at `(u, v)`.
        ///
        /// #### Parameters
        ///
        /// - `u`: 0 to 1
        ///
        /// - `v`: 0 to 1
        ///
        /// - `out`: position x, y, z then normal x, y, z
        void point(float u, float v, float[] out);
    }
}
