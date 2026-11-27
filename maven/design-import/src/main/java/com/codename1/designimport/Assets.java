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

package com.codename1.designimport;

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtRenderer;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.Raster;
import com.codename1.ui.Image;
import java.util.LinkedHashMap;
import java.util.Map;

/// Renders the layers the form shows as pictures -- photos, icons, shapes that are not
/// rectangles -- each on its own, without whatever lies under it in the design.
final class Assets {
    /// Assets are rendered at this many pixels per dp, crisp on a 3x screen.
    static final double PIXELS_PER_DP = 3;
    private final ImportSession session;
    final Map<String, Image> images = new LinkedHashMap<String, Image>();
    private int counter;

    Assets(ImportSession session) {
        this.session = session;
    }

    void run(ImportSession.Variant v, String stem) {
        visit(v.root, v, stem);
    }

    private void visit(DNode n, ImportSession.Variant v, String stem) {
        boolean picture = n.rasterize || n.imageBackground || n.role == DNode.Role.ICON || n.role == DNode.Role.IMAGE;
        if (picture && n.source != null && n.parentToDoc != null) {
            Image img = render(n, v);
            if (img != null) {
                String base = Text.lower(stem) + "_" + (n.fieldName != null ? Text.lower(n.fieldName) : "image" + counter);
                counter++;
                String name = base + ".png";
                int k = 2;
                while (images.containsKey(name)) {
                    name = base + "_" + k++ + ".png";
                }
                n.imageName = name;
                images.put(name, img);
            }
        }
        if (!n.rasterize) {
            for (int i = 0; i < n.children.size(); i++) {
                visit(n.children.get(i), v, stem);
            }
        }
    }

    /// The layer alone, cropped to its box, at [#PIXELS_PER_DP].
    private Image render(DNode n, ImportSession.Variant v) {
        double s = PIXELS_PER_DP / session.getEffectiveScale();
        int w = (int) Math.max(1, Math.ceil(n.w * s));
        int h = (int) Math.max(1, Math.ceil(n.h * s));
        if ((long) w * h > 16L * 1024 * 1024) {
            return null;
        }
        ArtNode copy = n.source.copy();
        Matrix place = Matrix.scale(s, s).multiply(Matrix.translate(-(n.x + v.originX), -(n.y + v.originY)))
                .multiply(n.parentToDoc).multiply(n.source.getTransform());
        copy.setTransform(place);
        ArtDocument doc = new ArtDocument(w, h);
        GroupNode root = new GroupNode();
        root.add(copy);
        doc.setRoot(root);
        try {
            Raster r = new ArtRenderer().render(doc, Matrix.IDENTITY, new int[]{0, 0, w, h});
            return Image.createImage(r.getPixels(), r.getWidth(), r.getHeight());
        } catch (RuntimeException ex) {
            session.issue("style", Issue.Severity.WARNING, n, "render-failed",
                    "\"" + n.name + "\" could not be rendered: " + ex.getMessage(), null);
            return null;
        }
    }
}
