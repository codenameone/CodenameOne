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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads Wavefront `.obj` text into a `Group`, as three.js `OBJLoader`: one
/// `MeshNode` per object, group and material (`o`, `g`, `usemtl`), faces of
/// any size fanned into triangles, negative indices, normals computed when
/// the file has none. Materials are grey `MeshStandardMaterial`s named after
/// `usemtl`; `.mtl` files are not read, so set colours and maps by name.
public final class OBJLoader {
    private static final int MAX_VERTICES = 65535;

    private OBJLoader() {
    }

    /// Parses OBJ text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the file's contents
    ///
    /// #### Returns
    ///
    /// a group of meshes
    public static Group parse(String text) {
        Parser p = new Parser();
        int start = 0;
        int len = text.length();
        while (start < len) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = len;
            }
            p.line(text.substring(start, end).trim());
            start = end + 1;
        }
        p.flush();
        return p.root;
    }

    /// The parser's state between lines.
    private static final class Parser {
        final Group root = new Group();
        final FloatList v = new FloatList();
        final FloatList vn = new FloatList();
        final FloatList vt = new FloatList();
        final Map<String, SceneMaterial> materials = new HashMap<String, SceneMaterial>();
        String objectName = "";
        String materialName = "";
        FloatList pos = new FloatList();
        FloatList nrm = new FloatList();
        FloatList uv = new FloatList();
        List<Integer> index = new ArrayList<Integer>();
        Map<String, Integer> keys = new HashMap<String, Integer>();
        boolean anyNormal;
        boolean anyUv;

        void line(String l) {
            if (l.length() == 0 || l.charAt(0) == '#') {
                return;
            }
            String[] t = split(l);
            String k = t[0];
            if ("v".equals(k) && t.length >= 4) {
                v.add(f(t[1]), f(t[2]), f(t[3]));
            } else if ("vn".equals(k) && t.length >= 4) {
                vn.add(f(t[1]), f(t[2]), f(t[3]));
            } else if ("vt".equals(k) && t.length >= 3) {
                vt.add(f(t[1]), f(t[2]));
            } else if ("f".equals(k) && t.length >= 4) {
                if (pos.size() / 3 + t.length > MAX_VERTICES) {
                    flush();
                }
                int first = vertex(t[1]);
                int prev = vertex(t[2]);
                for (int i = 3; i < t.length; i++) {
                    int cur = vertex(t[i]);
                    index.add(first);
                    index.add(prev);
                    index.add(cur);
                    prev = cur;
                }
            } else if ("o".equals(k) || "g".equals(k)) {
                flush();
                objectName = l.substring(1).trim();
            } else if ("usemtl".equals(k)) {
                flush();
                materialName = l.substring(6).trim();
            }
        }

        private int vertex(String token) {
            Integer known = keys.get(token);
            if (known != null) {
                return known;
            }
            String[] parts = slashes(token);
            int vi = ref(parts[0], v.size() / 3);
            pos.add(v.get(vi * 3), v.get(vi * 3 + 1), v.get(vi * 3 + 2));
            if (parts.length > 1 && parts[1].length() > 0) {
                int ti = ref(parts[1], vt.size() / 2);
                uv.add(vt.get(ti * 2), vt.get(ti * 2 + 1));
                anyUv = true;
            } else {
                uv.add(0f, 0f);
            }
            if (parts.length > 2 && parts[2].length() > 0) {
                int ni = ref(parts[2], vn.size() / 3);
                nrm.add(vn.get(ni * 3), vn.get(ni * 3 + 1), vn.get(ni * 3 + 2));
                anyNormal = true;
            } else {
                nrm.add(0f, 0f, 0f);
            }
            int id = pos.size() / 3 - 1;
            keys.put(token, id);
            return id;
        }

        private static String[] slashes(String token) {
            int a = token.indexOf('/');
            if (a < 0) {
                return new String[] {token};
            }
            int b = token.indexOf('/', a + 1);
            if (b < 0) {
                return new String[] {token.substring(0, a), token.substring(a + 1)};
            }
            return new String[] {token.substring(0, a), token.substring(a + 1, b), token.substring(b + 1)};
        }

        private static int ref(String s, int count) {
            int i = Integer.parseInt(s);
            int r = i < 0 ? count + i : i - 1;
            if (r < 0 || r >= count) {
                throw new IllegalArgumentException("OBJ index out of range: " + s);
            }
            return r;
        }

        void flush() {
            if (!index.isEmpty()) {
                BufferGeometry g = new BufferGeometry().setPositions(pos.toArray());
                int[] idx = new int[index.size()];
                for (int i = 0; i < idx.length; i++) {
                    idx[i] = index.get(i);
                }
                g.setIndex(idx);
                if (anyUv) {
                    g.setUvs(uv.toArray());
                }
                if (anyNormal) {
                    g.setNormals(nrm.toArray());
                } else {
                    g.computeVertexNormals();
                }
                SceneMaterial m = materials.get(materialName);
                if (m == null) {
                    m = new MeshStandardMaterial(0xcccccc);
                    m.name = materialName;
                    materials.put(materialName, m);
                }
                MeshNode mesh = new MeshNode(g, m);
                mesh.name = objectName;
                root.add(mesh);
            }
            pos = new FloatList();
            nrm = new FloatList();
            uv = new FloatList();
            index = new ArrayList<Integer>();
            keys = new HashMap<String, Integer>();
            anyNormal = false;
            anyUv = false;
        }

        private static float f(String s) {
            return Float.parseFloat(s);
        }

        private static String[] split(String l) {
            List<String> out = new ArrayList<String>();
            int i = 0;
            int n = l.length();
            while (i < n) {
                while (i < n && l.charAt(i) <= ' ') {
                    i++;
                }
                int s = i;
                while (i < n && l.charAt(i) > ' ') {
                    i++;
                }
                if (i > s) {
                    out.add(l.substring(s, i));
                }
            }
            return out.toArray(new String[out.size()]);
        }
    }

    /// A growable float array.
    private static final class FloatList {
        private float[] a = new float[256];
        private int n;

        void add(float... v) {
            if (n + v.length > a.length) {
                float[] b = new float[Math.max(a.length * 2, n + v.length)];
                System.arraycopy(a, 0, b, 0, n);
                a = b;
            }
            System.arraycopy(v, 0, a, n, v.length);
            n += v.length;
        }

        float get(int i) {
            return a[i];
        }

        int size() {
            return n;
        }

        float[] toArray() {
            float[] out = new float[n];
            System.arraycopy(a, 0, out, 0, n);
            return out;
        }
    }
}
