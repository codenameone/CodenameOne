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

import com.codename1.util.MathUtil;

import com.codename1.gpu.Matrix4;
import com.codename1.gpu.Quaternion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The base of everything in a scene, shaped like three.js `Object3D`: a
/// position, rotation and scale relative to a parent, and children that
/// inherit its transform.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Scene scene = new Scene();
/// PerspectiveCamera camera = new PerspectiveCamera(60, 0, 0.1f, 100);
/// camera.position.set(0, 1.5f, 4);
/// scene.add(new HemisphereLight(0xffffff, 0x334455, 1f));
/// Group arm = new Group();
/// arm.position.set(0f, 1f, 0f);
/// arm.add(new MeshNode(new BoxGeometry(0.2f, 1f, 0.2f), new MeshStandardMaterial()));
/// scene.add(arm);
/// arm.rotation.z = 0.5f; // the box swings with it
/// SceneView view = new SceneView(scene, camera);
/// Form form = new Form("3D", new BorderLayout());
/// form.add(BorderLayout.CENTER, view);
/// form.show();
/// ```
///
/// Orientation is `rotation` (Euler angles, radians, XYZ order) and the
/// quaternion kept in step with it, as in three.js: `setQuaternion` and
/// `lookAt` also rewrite `rotation`, and an edit of `rotation` after them
/// (`rotation.y += 0.01f` every frame) turns on from that orientation.
/// All of this runs on the GPU thread, like the rest of `com.codename1.gpu`.
public class Object3D {
    /// The position relative to the parent.
    public final Vector3 position = new Vector3();
    /// The rotation relative to the parent, in radians.
    public final Euler rotation = new Euler();
    /// The scale relative to the parent.
    public final Vector3 scale = new Vector3(1f, 1f, 1f);
    /// Whether this object and its children are drawn.
    public boolean visible = true;
    /// Whether this object casts shadows; meshes only.
    public boolean castShadow;
    /// Whether this object is darkened by shadows; meshes only.
    public boolean receiveShadow;
    /// A name for `getObjectByName`.
    public String name = "";
    /// Application data, never read by the engine.
    public final Map<String, Object> userData = new HashMap<String, Object>();
    /// The layers this object is on; a camera draws it only when they share
    /// one, as three.js `layers`.
    public final Layers layers = new Layers();
    /// Draw order: lower values draw first, within the opaque and the blended
    /// groups, as three.js `renderOrder`. Blended objects of equal order are
    /// drawn back to front.
    public int renderOrder;
    /// Whether the renderer may skip this object when its bounds are outside
    /// the camera's view, as three.js `frustumCulled`.
    public boolean frustumCulled = true;

    private final float[] quaternion = Quaternion.identity();
    private boolean quaternionSet;
    private float syncedX;
    private float syncedY;
    private float syncedZ;
    private final float[] matrix = Matrix4.identity();
    private final float[] matrixWorld = Matrix4.identity();
    private final float[] tmp = new float[16];
    private final List<Object3D> children = new ArrayList<Object3D>();
    private Object3D parent;

    /// Adds children, removing each from its previous parent first.
    ///
    /// #### Parameters
    ///
    /// - `objects`: the children to add
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D add(Object3D... objects) {
        for (Object3D o : objects) {
            if (o == this || o == null) { // NOPMD CompareObjectsWithEquals - identity is the intent
                continue;
            }
            if (o.parent != null) {
                o.parent.remove(o);
            }
            o.parent = this;
            children.add(o);
        }
        return this;
    }

    /// Removes children.
    ///
    /// #### Parameters
    ///
    /// - `objects`: the children to remove
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D remove(Object3D... objects) {
        for (Object3D o : objects) {
            if (o != null && children.remove(o)) {
                o.parent = null;
            }
        }
        return this;
    }

    /// Removes every child.
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D clear() {
        for (Object3D o : children) {
            o.parent = null;
        }
        children.clear();
        return this;
    }

    /// The parent, or null for a root.
    ///
    /// #### Returns
    ///
    /// the parent
    public Object3D getParent() {
        return parent;
    }

    /// The children, live. Do not add to it directly; use `add`.
    ///
    /// #### Returns
    ///
    /// the child list
    public List<Object3D> getChildren() {
        return children;
    }

    /// Visits this object and every descendant, depth first.
    ///
    /// #### Parameters
    ///
    /// - `visitor`: called once per object
    public void traverse(Visitor visitor) {
        visitor.visit(this);
        for (int i = 0; i < children.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            children.get(i).traverse(visitor);
        }
    }

    /// Visits this object and every visible descendant, skipping invisible
    /// subtrees.
    ///
    /// #### Parameters
    ///
    /// - `visitor`: called once per visible object
    public void traverseVisible(Visitor visitor) {
        if (!visible) {
            return;
        }
        visitor.visit(this);
        for (int i = 0; i < children.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            children.get(i).traverseVisible(visitor);
        }
    }

    /// Called by the renderer on each visible object, before its children,
    /// once per frame; `LOD` picks a level here.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera of the frame
    void beforeRender(SceneCamera camera) {
    }

    /// Finds the first object in this subtree with a name.
    ///
    /// #### Parameters
    ///
    /// - `n`: the name
    ///
    /// #### Returns
    ///
    /// the object, or null
    public Object3D getObjectByName(String n) {
        if (n.equals(name)) {
            return this;
        }
        for (int i = 0; i < children.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            Object3D o = children.get(i).getObjectByName(n);
            if (o != null) {
                return o;
            }
        }
        return null;
    }

    /// Sets the orientation from a unit quaternion `{x, y, z, w}`. As in
    /// three.js, `rotation` is updated to match, so changing `rotation`
    /// afterwards turns the object on from this orientation.
    ///
    /// #### Parameters
    ///
    /// - `q`: the quaternion; copied
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D setQuaternion(float[] q) {
        Quaternion.copy(q, quaternion);
        adoptQuaternion();
        return this;
    }

    // The quaternion drives the orientation until rotation is edited; the
    // Euler written here is remembered so an edit can be noticed.
    private void adoptQuaternion() {
        quaternionSet = true;
        rotation.setFromQuaternion(quaternion);
        syncedX = rotation.x;
        syncedY = rotation.y;
        syncedZ = rotation.z;
    }

    /// Returns orientation control to `rotation`.
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D useEulerRotation() {
        quaternionSet = false;
        return this;
    }

    /// The current orientation as a quaternion `{x, y, z, w}`.
    ///
    /// #### Parameters
    ///
    /// - `out`: a four element array to fill
    public void getQuaternion(float[] out) {
        if (quaternionSet && (Float.floatToIntBits(rotation.x) != Float.floatToIntBits(syncedX) || Float.floatToIntBits(rotation.y) != Float.floatToIntBits(syncedY)
                || Float.floatToIntBits(rotation.z) != Float.floatToIntBits(syncedZ))) {
            quaternionSet = false;
        }
        if (quaternionSet) {
            Quaternion.copy(quaternion, out);
        } else {
            rotation.toQuaternion(out);
        }
    }

    /// Turns this object to face a point in world space, whatever its parents'
    /// transforms. As in three.js, an ordinary object turns its local +Z axis
    /// toward the point, while cameras and lights turn -Z (the way they look).
    /// Like three.js it sets the quaternion and updates `rotation` to match.
    ///
    /// #### Parameters
    ///
    /// - `x`: target x
    ///
    /// - `y`: target y
    ///
    /// - `z`: target z
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D lookAt(float x, float y, float z) {
        float ex = position.x;
        float ey = position.y;
        float ez = position.z;
        float[] pw = null;
        if (parent != null) {
            pw = parent.freshWorldMatrix();
            ex = pw[0] * position.x + pw[4] * position.y + pw[8] * position.z + pw[12];
            ey = pw[1] * position.x + pw[5] * position.y + pw[9] * position.z + pw[13];
            ez = pw[2] * position.x + pw[6] * position.y + pw[10] * position.z + pw[14];
        }
        float fx = ex - x;
        float fy = ey - y;
        float fz = ez - z;
        if (pw != null) {
            // Into the parent's space: the transpose of its rotation, with
            // any scale divided out of each axis.
            float lx = axisDot(pw, 0, fx, fy, fz);
            float ly = axisDot(pw, 4, fx, fy, fz);
            float lz = axisDot(pw, 8, fx, fy, fz);
            fx = lx;
            fy = ly;
            fz = lz;
        }
        if (!lookAtFlipsForward()) {
            fx = -fx;
            fy = -fy;
            fz = -fz;
        }
        float len = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (len == 0f) {
            return this;
        }
        fx /= len;
        fy /= len;
        fz /= len;
        // Local +Z must land on (fx, fy, fz): yaw about Y, then pitch about X.
        float pitch = (float) -MathUtil.asin(Math.max(-1f, Math.min(1f, fy)));
        float yaw = (float) MathUtil.atan2(fx, fz);
        float[] qy = Quaternion.fromAxisAngle(yaw, 0f, 1f, 0f);
        float[] qx = Quaternion.fromAxisAngle(pitch, 1f, 0f, 0f);
        Quaternion.multiply(qy, qx, quaternion);
        adoptQuaternion();
        return this;
    }

    private static float axisDot(float[] m, int col, float x, float y, float z) {
        float ax = m[col];
        float ay = m[col + 1];
        float az = m[col + 2];
        float l = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        return l == 0f ? 0f : (ax * x + ay * y + az * z) / l;
    }

    /// This object's world matrix from the current transforms of it and its
    /// ancestors, without touching its descendants.
    private float[] freshWorldMatrix() {
        updateMatrix();
        if (parent == null) {
            return matrix;
        }
        float[] out = new float[16];
        Matrix4.multiply(parent.freshWorldMatrix(), matrix, out);
        return out;
    }

    /// Turns this object toward a point; see `lookAt(float, float, float)`.
    ///
    /// #### Parameters
    ///
    /// - `target`: the point
    ///
    /// #### Returns
    ///
    /// this object
    public Object3D lookAt(Vector3 target) {
        return lookAt(target.x, target.y, target.z);
    }

    /// Whether `lookAt` points local -Z at the target (cameras, lights) rather
    /// than +Z (everything else), as three.js does.
    ///
    /// #### Returns
    ///
    /// false for ordinary objects
    protected boolean lookAtFlipsForward() {
        return false;
    }

    /// Recomputes the local matrix from position, orientation and scale.
    public void updateMatrix() {
        float[] q = tmp;
        getQuaternion(q);
        Quaternion.toMatrix(q, matrix);
        matrix[0] *= scale.x;
        matrix[1] *= scale.x;
        matrix[2] *= scale.x;
        matrix[4] *= scale.y;
        matrix[5] *= scale.y;
        matrix[6] *= scale.y;
        matrix[8] *= scale.z;
        matrix[9] *= scale.z;
        matrix[10] *= scale.z;
        matrix[12] = position.x;
        matrix[13] = position.y;
        matrix[14] = position.z;
        matrix[15] = 1f;
    }

    /// Recomputes the world matrix of this object and every descendant.
    public void updateMatrixWorld() {
        updateMatrix();
        if (parent == null) {
            Matrix4.copy(matrix, matrixWorld);
        } else {
            Matrix4.multiply(parent.matrixWorld, matrix, matrixWorld);
        }
        for (int i = 0; i < children.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            children.get(i).updateMatrixWorld();
        }
    }

    /// The local matrix, as of the last `updateMatrix`. Column major.
    ///
    /// #### Returns
    ///
    /// the live 16 element array
    public float[] getMatrix() {
        return matrix;
    }

    /// The world matrix, as of the last `updateMatrixWorld`. Column major.
    ///
    /// #### Returns
    ///
    /// the live 16 element array
    public float[] getMatrixWorld() {
        return matrixWorld;
    }

    /// The world position, as of the last `updateMatrixWorld`.
    ///
    /// #### Parameters
    ///
    /// - `target`: the vector to fill
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getWorldPosition(Vector3 target) {
        return target.set(matrixWorld[12], matrixWorld[13], matrixWorld[14]);
    }

    /// Called once for each object of a traversal.
    public interface Visitor {
        /// Visits one object.
        ///
        /// #### Parameters
        ///
        /// - `object`: the object
        void visit(Object3D object);
    }
}
