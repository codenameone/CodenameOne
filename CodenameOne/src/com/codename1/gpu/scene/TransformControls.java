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
import com.codename1.gpu.Quaternion;
import com.codename1.ui.Component;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.MathUtil;

import java.util.ArrayList;
import java.util.List;

/// A gizmo that moves, turns or scales an object along one axis at a time,
/// as three.js `TransformControls`. Add `getHelper()` to the scene, `attach`
/// an object and the view (`SceneView.addControls` does the view), then drag
/// a red, green or blue handle.
///
/// The handles keep their size on screen and draw over the scene. Moving and
/// scaling follow `space` ("world" or "local" axes); turning is about world
/// axes. Listeners run on the GPU thread; a typical one turns
/// `OrbitControls.enabled` off while `dragging` is true.
public class TransformControls extends Group implements Controls {
    /// Moves along an axis.
    public static final String TRANSLATE = "translate";
    /// Turns about an axis.
    public static final String ROTATE = "rotate";
    /// Scales along an axis.
    public static final String SCALE = "scale";

    /// What a drag reports.
    public interface Listener {
        /// A drag began or ended.
        ///
        /// #### Parameters
        ///
        /// - `dragging`: whether a handle is held
        void draggingChanged(boolean dragging);

        /// The attached object changed.
        ///
        /// #### Parameters
        ///
        /// - `object`: the object
        void objectChange(Object3D object);
    }

    /// Whether input is applied.
    public boolean enabled = true;
    /// Size of the gizmo, times this.
    public float size = 1f;
    /// "world" or "local" axes for moving and scaling.
    public String space = "world";
    /// Whether the X handle shows.
    public boolean showX = true;
    /// Whether the Y handle shows.
    public boolean showY = true;
    /// Whether the Z handle shows.
    public boolean showZ = true;
    /// True while a handle is held.
    public boolean dragging;
    /// The axis held, "X", "Y" or "Z", or null.
    public String axis;

    private String mode = TRANSLATE;
    private Object3D object;
    private final SceneCamera camera;
    private final Group[] modes = new Group[3];
    private final List<Listener> listeners = new ArrayList<Listener>();
    private final Raycaster raycaster = new Raycaster();
    private final Plane plane = new Plane();
    private final Vector3 start = new Vector3();
    private final Vector3 hit = new Vector3();
    private final Vector3 axisWorld = new Vector3();
    private final Vector3 center = new Vector3();
    private final Vector3 startPosition = new Vector3();
    private final Vector3 startScale = new Vector3();
    private final float[] startQuaternion = new float[4];
    private final float[] inverse = new float[16];
    // scratch for the per frame placement
    private final float[] placeQ = new float[4];
    private final float[] stepQ = new float[4];
    private final float[] tempQ = new float[4];
    private final Vector3 eye = new Vector3();
    private float gizmoScale = 1f;
    private float pointerX;
    private float pointerY;
    private int presses;
    private int releases;
    private int handledPresses;
    private int handledReleases;

    /// Creates the gizmo for a camera.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the camera the view renders with
    public TransformControls(SceneCamera camera) {
        this.camera = camera;
        name = "TransformControls";
        frustumCulled = false;
        modes[0] = handles(TRANSLATE);
        modes[1] = handles(ROTATE);
        modes[2] = handles(SCALE);
        for (Group g : modes) {
            add(g);
        }
        visible = false;
    }

    private static Group handles(String mode) {
        Group root = new Group();
        int[] colors = {0xff3352, 0x8adb00, 0x2c8fff};
        String[] names = {"X", "Y", "Z"};
        for (int a = 0; a < 3; a++) {
            Group g = new Group();
            g.userData.put("axis", names[a]);
            MeshBasicMaterial m = new MeshBasicMaterial(colors[a]);
            m.depthTest = false;
            m.depthWrite = false;
            m.fog = false;
            m.side = SceneMaterial.DOUBLE_SIDE;
            if (ROTATE.equals(mode)) {
                // a ring whose axis is the handle's axis
                MeshNode ring = new MeshNode(new TorusGeometry(1f, 0.03f, 6, 48), m);
                if (a == 0) {
                    ring.rotation.y = (float) (Math.PI / 2);
                } else if (a == 1) {
                    ring.rotation.x = (float) (Math.PI / 2);
                }
                g.add(ring);
            } else {
                // a shaft along +Y turned onto the axis, with a cone or a box
                MeshNode shaft = new MeshNode(new CylinderGeometry(0.03f, 0.03f, 1f, 6), m);
                shaft.position.y = 0.5f;
                MeshNode tip = TRANSLATE.equals(mode)
                        ? new MeshNode(new ConeGeometry(0.08f, 0.25f, 12), m)
                        : new MeshNode(new BoxGeometry(0.16f), m);
                tip.position.y = 1.05f;
                Group arm = new Group();
                arm.add(shaft, tip);
                if (a == 0) {
                    arm.rotation.z = (float) (-Math.PI / 2);
                } else if (a == 2) {
                    arm.rotation.x = (float) (Math.PI / 2);
                }
                g.add(arm);
            }
            g.traverse(o -> o.renderOrder = 1000);
            root.add(g);
        }
        return root;
    }

    /// The object to add to the scene, as three.js `getHelper()`.
    ///
    /// #### Returns
    ///
    /// the gizmo
    public Object3D getHelper() {
        return this;
    }

    /// Sets the mode.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `TRANSLATE`, `ROTATE` or `SCALE`
    public void setMode(String mode) {
        if (TRANSLATE.equals(mode) || ROTATE.equals(mode) || SCALE.equals(mode)) {
            this.mode = mode;
        }
    }

    /// The mode.
    ///
    /// #### Returns
    ///
    /// `TRANSLATE`, `ROTATE` or `SCALE`
    public String getMode() {
        return mode;
    }

    /// Attaches the gizmo to an object.
    ///
    /// #### Parameters
    ///
    /// - `object`: the object to transform
    ///
    /// #### Returns
    ///
    /// this gizmo
    public TransformControls attach(Object3D object) {
        this.object = object;
        visible = object != null;
        return this;
    }

    /// Detaches the gizmo, which hides it.
    ///
    /// #### Returns
    ///
    /// this gizmo
    public TransformControls detach() {
        return attach((Object3D) null);
    }

    /// The attached object, or null.
    ///
    /// #### Returns
    ///
    /// the object
    public Object3D getObject() {
        return object;
    }

    /// Adds a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addListener(Listener l) {
        listeners.add(l);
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

    private int modeIndex() {
        return ROTATE.equals(mode) ? 1 : SCALE.equals(mode) ? 2 : 0;
    }

    // Puts the gizmo on the object at a constant size on screen.
    private void place() {
        if (object == null) {
            return;
        }
        object.updateMatrixWorld();
        object.getWorldPosition(center);
        position.copyFrom(center);
        if ("local".equals(space) && !ROTATE.equals(mode)) {
            worldQuaternion(object, placeQ);
        } else {
            Quaternion.setIdentity(placeQ);
        }
        setQuaternion(placeQ);
        camera.getWorldPosition(eye);
        float d = camera instanceof PerspectiveCamera ? eye.distanceTo(center) : 10f / camera.zoomFactor();
        gizmoScale = Math.max(1e-4f, d * 0.15f * size);
        scale.set(gizmoScale, gizmoScale, gizmoScale);
        for (int i = 0; i < 3; i++) {
            modes[i].visible = i == modeIndex();
            List<Object3D> axes = modes[i].getChildren();
            axes.get(0).visible = showX;
            axes.get(1).visible = showY;
            axes.get(2).visible = showZ;
        }
        updateMatrixWorld();
    }

    private void worldQuaternion(Object3D o, float[] out) {
        Quaternion.setIdentity(out);
        for (Object3D p = o; p != null; p = p.getParent()) {
            p.getQuaternion(stepQ);
            Quaternion.multiply(stepQ, out, tempQ);
            Quaternion.copy(tempQ, out);
        }
    }

    @Override
    void beforeRender(SceneCamera frameCamera) {
        place();
    }

    @Override
    public boolean update(float deltaSeconds) {
        boolean changed = false;
        if (handledPresses != presses) {
            handledPresses = presses;
            if (enabled && object != null && !dragging) {
                pick();
            }
        }
        if (dragging && object != null) {
            raycaster.setFromCamera(pointerX, pointerY, camera);
            if (raycaster.ray.intersectPlane(plane, hit) != null) {
                changed = apply();
                if (changed) {
                    for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                        listeners.get(i).objectChange(object);
                    }
                }
            }
        }
        if (handledReleases != releases) {
            handledReleases = releases;
            if (dragging) {
                dragging = false;
                axis = null;
                for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
                    listeners.get(i).draggingChanged(false);
                }
            }
        }
        return changed;
    }

    private void pick() {
        place();
        raycaster.setFromCamera(pointerX, pointerY, camera);
        List<Raycaster.Intersection> hits = raycaster.intersectObject(modes[modeIndex()], true);
        String found = null;
        for (int i = 0; i < hits.size() && found == null; i++) {
            for (Object3D o = hits.get(i).object; o != null && o != this; o = o.getParent()) { // NOPMD CompareObjectsWithEquals - identity is the intent
                Object a = o.userData.get("axis");
                if (a instanceof String && o.visible) {
                    found = (String) a;
                    break;
                }
            }
        }
        if (found == null) {
            return;
        }
        axis = found;
        int k = "XYZ".indexOf(found);
        float[] dir = new float[] {k == 0 ? 1f : 0f, k == 1 ? 1f : 0f, k == 2 ? 1f : 0f};
        if (("local".equals(space) || SCALE.equals(mode)) && !ROTATE.equals(mode)) {
            float[] q = new float[4];
            worldQuaternion(object, q);
            Quaternion.rotateVector(q, dir);
        }
        axisWorld.set(dir[0], dir[1], dir[2]).normalize();
        Vector3 view = new Vector3();
        ControlInput.worldBack(camera, view);
        Vector3 n;
        if (ROTATE.equals(mode)) {
            n = axisWorld.copy();
        } else {
            // the plane holding the axis that faces the camera best
            n = axisWorld.copy().cross(view.copy().cross(axisWorld));
            if (n.length() < 1e-5f) {
                n = view;
            }
            n.normalize();
        }
        plane.setFromNormalAndCoplanarPoint(n, center);
        if (raycaster.ray.intersectPlane(plane, start) == null) {
            axis = null;
            return;
        }
        startPosition.copyFrom(object.position);
        startScale.copyFrom(object.scale);
        object.getQuaternion(startQuaternion);
        dragging = true;
        for (int i = 0; i < listeners.size(); i++) { // NOPMD ForLoopCanBeForeach - per-frame loop; an iterator would allocate
            listeners.get(i).draggingChanged(true);
        }
    }

    private boolean apply() {
        Object3D parent = object.getParent();
        boolean hasParent = parent != null && Matrix4.invert(parent.getMatrixWorld(), inverse);
        if (TRANSLATE.equals(mode)) {
            float along = hit.copy().sub(start).dot(axisWorld);
            Vector3 world = new Vector3();
            if (parent != null) {
                world.copyFrom(startPosition).applyMatrix4(parent.getMatrixWorld());
            } else {
                world.copyFrom(startPosition);
            }
            world.add(axisWorld.copy().multiplyScalar(along));
            if (hasParent) {
                world.applyMatrix4(inverse);
            }
            return setIfChanged(object.position, world);
        }
        if (SCALE.equals(mode)) {
            float along = hit.copy().sub(start).dot(axisWorld);
            float factor = Math.max(0.01f, 1f + along / gizmoScale);
            Vector3 s = startScale.copy();
            int k = "XYZ".indexOf(axis);
            if (k == 0) {
                s.x *= factor;
            } else if (k == 1) {
                s.y *= factor;
            } else {
                s.z *= factor;
            }
            return setIfChanged(object.scale, s);
        }
        Vector3 a = start.copy().sub(center);
        Vector3 b = hit.copy().sub(center);
        if (a.length() < 1e-6f || b.length() < 1e-6f) {
            return false;
        }
        float angle = (float) MathUtil.atan2(a.copy().cross(b).dot(axisWorld), a.dot(b));
        Vector3 ax = axisWorld.copy();
        if (hasParent) {
            ax.transformDirection(inverse);
        }
        float[] spin = Quaternion.fromAxisAngle(angle, ax.x, ax.y, ax.z);
        float[] q = new float[4];
        Quaternion.multiply(spin, startQuaternion, q);
        Quaternion.normalize(q);
        object.setQuaternion(q);
        return angle != 0f;
    }

    private static boolean setIfChanged(Vector3 target, Vector3 v) {
        // exact change detection: any new value counts
        if (Float.floatToIntBits(target.x) == Float.floatToIntBits(v.x) && Float.floatToIntBits(target.y) == Float.floatToIntBits(v.y)
                && Float.floatToIntBits(target.z) == Float.floatToIntBits(v.z)) {
            return false;
        }
        target.copyFrom(v);
        return true;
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
