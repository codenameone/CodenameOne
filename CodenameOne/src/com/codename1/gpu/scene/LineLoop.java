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

import com.codename1.gpu.PrimitiveType;

/// A line through every vertex that closes back to the first, as three.js
/// `LineLoop`.
public class LineLoop extends Line {
    private BufferGeometry closed;
    private BufferGeometry closedFrom;
    private int closedRevision;

    /// Creates a closed line.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: the points, in order
    ///
    /// - `material`: usually a `LineBasicMaterial`
    public LineLoop(BufferGeometry geometry, SceneMaterial material) {
        super(geometry, material);
    }

    @Override
    protected PrimitiveType primitiveType() {
        return PrimitiveType.LINES;
    }

    @Override
    protected BufferGeometry renderGeometry() {
        if (closed == null || closedFrom != geometry // NOPMD CompareObjectsWithEquals - identity is the intent
                || closedRevision != geometry.getRevision()) {
            int n = geometry.getVertexCount();
            int[] idx = new int[n * 2];
            for (int i = 0; i < n; i++) {
                idx[i * 2] = i;
                idx[i * 2 + 1] = (i + 1) % n;
            }
            if (closed != null) {
                closed.dispose();
            }
            closed = new BufferGeometry().setPositions(geometry.getPositions()).setIndex(idx);
            if (geometry.getUvs() != null) {
                closed.setUvs(geometry.getUvs());
            }
            closedFrom = geometry;
            closedRevision = geometry.getRevision();
        }
        return closed;
    }
}
