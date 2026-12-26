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
package com.codename1.presentation;

import com.codename1.impl.office.OdfText;

/// A slide element the model cannot edit, kept as the ODF markup it was read from: a 3D
/// scene (`dr3d:scene`) or a connector glued to other shapes (`draw:connector`).
///
/// The element is positioned by its bounds like any other and drawn as its `fallback` (a
/// placeholder box for a scene, the straight line for a connector) everywhere except ODP.
/// The ODP writer writes the markup back as read, with the automatic styles it names,
/// while it is unedited. A move only rewrites the position attributes when the markup
/// places itself by them alone; any other change, or a connector whose glue target is gone,
/// turns the element into its fallback.
public final class KeptMarkupElement extends SlideElement {
    private final String markup;
    private final String[] styles;
    private final String startShape;
    private final String endShape;
    private final SlideElement fallback;

    /// A kept element.
    ///
    /// #### Parameters
    ///
    /// - `fallback`: what the element is drawn and written as elsewhere; its id and bounds
    ///   are the element's
    ///
    /// - `markup`: the element's ODF markup, its style references already matching `styles`
    ///
    /// - `styles`: the automatic style elements the markup names, as markup
    ///
    /// - `startShape`: the id of the shape a connector starts at, or null
    ///
    /// - `endShape`: the id of the shape a connector ends at, or null
    public KeptMarkupElement(SlideElement fallback, String markup, String[] styles,
            String startShape, String endShape) {
        super(fallback.id, fallback.name, fallback.x, fallback.y, fallback.width, fallback.height,
                fallback.rotation, fallback.flipH, fallback.flipV);
        this.fallback = fallback;
        this.markup = markup;
        String[] s = new String[styles == null ? 0 : styles.length];
        for (int i = 0; i < s.length; i++) {
            s[i] = styles[i];
        }
        this.styles = s;
        this.startShape = startShape;
        this.endShape = endShape;
    }

    /// The element's ODF markup as read.
    ///
    /// #### Returns
    ///
    /// the markup; never null
    public String getMarkup() {
        return markup;
    }

    /// The number of automatic styles the markup names.
    ///
    /// #### Returns
    ///
    /// the count
    public int getStyleCount() {
        return styles.length;
    }

    /// One automatic style the markup names, as markup.
    ///
    /// #### Parameters
    ///
    /// - `index`: from 0 to `getStyleCount() - 1`
    ///
    /// #### Returns
    ///
    /// the style element
    public String getStyle(int index) {
        return styles[index];
    }

    /// The id of the shape a connector starts at.
    ///
    /// #### Returns
    ///
    /// the id, or null when the element is not glued there
    public String getStartShape() {
        return startShape;
    }

    /// The id of the shape a connector ends at.
    ///
    /// #### Returns
    ///
    /// the id, or null when the element is not glued there
    public String getEndShape() {
        return endShape;
    }

    /// What the element is drawn as, and written as by formats that cannot hold its markup.
    ///
    /// #### Returns
    ///
    /// the fallback element; never null
    public SlideElement getFallback() {
        return fallback;
    }

    @Override
    public SlideElement withTransform(float nx, float ny, float nw, float nh, float rot,
            boolean fh, boolean fv) {
        SlideElement f = fallback.withTransform(nx, ny, nw, nh, rot, fh, fv);
        if (Float.compare(nw, width) != 0 || Float.compare(nh, height) != 0
                || Float.compare(rot, rotation) != 0 || fh != flipH || fv != flipV) {
            return f;
        }
        String moved = moved(markup, nx - x, ny - y);
        return moved == null ? f : new KeptMarkupElement(f, moved, styles, startShape, endShape);
    }

    @Override
    public SlideElement withId(String value) {
        return new KeptMarkupElement(fallback.withId(value), markup, styles, startShape, endShape);
    }

    @Override
    public String plainText() {
        return fallback.plainText();
    }

    /// The markup with its root's position moved by `dx`, `dy` points; null when the root
    /// is not placed by `svg:x`/`svg:y` (or a connector's `svg:x1`..`svg:y2`) alone.
    static String moved(String m, float dx, float dy) {
        int end = m.indexOf('>');
        if (end < 0) {
            return null;
        }
        String head = m.substring(0, end);
        if (head.indexOf(" draw:transform=") >= 0) {
            return null;
        }
        String[] xs = {"svg:x", "svg:x1", "svg:x2"};
        String[] ys = {"svg:y", "svg:y1", "svg:y2"};
        int found = 0;
        for (int i = 0; i < 3; i++) {
            String h = shift(head, xs[i], dx);
            if (h != null) {
                head = h;
                found++;
            }
            h = shift(head, ys[i], dy);
            if (h != null) {
                head = h;
                found++;
            }
        }
        if (found != 2 && found != 4) {
            return null;
        }
        return head + m.substring(end);
    }

    private static String shift(String head, String attr, float d) {
        String key = " " + attr + "=\"";
        int s = head.indexOf(key);
        if (s < 0) {
            return null;
        }
        int v = s + key.length();
        int e = head.indexOf('"', v);
        if (e < 0) {
            return null;
        }
        if (d == 0) {
            return head;
        }
        float pt = OdfText.length(head.substring(v, e), Float.NaN);
        if (pt != pt) {
            return null;
        }
        float n = Math.round((pt + d) * 1000) / 1000f;
        return head.substring(0, v) + n + "pt" + head.substring(e);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof KeptMarkupElement)) {
            return false;
        }
        KeptMarkupElement k = (KeptMarkupElement) o;
        return fallback.equals(k.fallback) && markup.equals(k.markup);
    }

    @Override
    public int hashCode() {
        return markup.hashCode() * 31 + fallback.hashCode();
    }
}
