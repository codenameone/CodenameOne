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

import com.codename1.ui.Component;
import com.codename1.wordprocessing.Picture;

/// Another document embedded live on a slide: a spreadsheet range, a drawing, a text
/// document or anything else an application can show as a component.
///
/// The element names the part by type and id; it does not hold the part. An application
/// that owns the parts registers a `PartFactory`, and a slide show then places the
/// factory's live component over the element, the way it places a live chart. Everywhere
/// else -- thumbnails, the editor canvas, PDF, PPTX and ODP -- the element shows its
/// `preview`, a picture the application refreshes when the part changes, so a file opened
/// by another application still shows the embedded content.
public final class EmbeddedPartElement extends SlideElement {
    /// Makes the live component for an embedded part.
    public interface PartFactory {
        /// The component showing a part, or null when this factory does not know it.
        ///
        /// #### Parameters
        ///
        /// - `element`: the element naming the part
        ///
        /// #### Returns
        ///
        /// a new component, or null
        Component createComponent(EmbeddedPartElement element);
    }

    private static PartFactory factory;

    /// The kind of the part, for example `"sheet"`; never null.
    public final String partType;

    /// The part's id in the application's container; never null.
    public final String partId;

    /// What the part looked like when last saved, or null.
    public final Picture preview;

    /// An embedded part.
    ///
    /// #### Parameters
    ///
    /// - `id`: the element id
    ///
    /// - `partType`: the kind of part
    ///
    /// - `partId`: the part's id
    ///
    /// - `preview`: a picture of the part, or null
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    public EmbeddedPartElement(String id, String partType, String partId, Picture preview,
            float x, float y, float width, float height) {
        this(id, null, partType, partId, preview, x, y, width, height, 0);
    }

    /// An embedded part with a name and rotation.
    ///
    /// #### Parameters
    ///
    /// - `id`: the element id
    ///
    /// - `name`: a name, or null
    ///
    /// - `partType`: the kind of part
    ///
    /// - `partId`: the part's id
    ///
    /// - `preview`: a picture of the part, or null
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    ///
    /// - `rotation`: degrees clockwise
    public EmbeddedPartElement(String id, String name, String partType, String partId,
            Picture preview, float x, float y, float width, float height, float rotation) {
        super(id, name, x, y, width, height, rotation, false, false);
        if (partType == null || partType.length() == 0 || partId == null
                || partId.length() == 0) {
            throw new IllegalArgumentException("An embedded part needs a type and an id");
        }
        this.partType = partType;
        this.partId = partId;
        this.preview = preview;
    }

    /// Sets the factory slide shows ask for live components.
    ///
    /// #### Parameters
    ///
    /// - `f`: the factory, or null for previews only
    public static void setPartFactory(PartFactory f) {
        factory = f;
    }

    /// The live component for this part, from the registered factory.
    ///
    /// #### Returns
    ///
    /// a new component, or null when there is no factory or it does not know the part
    public Component createComponent() {
        PartFactory f = factory;
        return f == null ? null : f.createComponent(this);
    }

    /// This element with a fresh preview.
    ///
    /// #### Parameters
    ///
    /// - `value`: the picture, or null
    ///
    /// #### Returns
    ///
    /// the element
    public EmbeddedPartElement withPreview(Picture value) {
        return new EmbeddedPartElement(id, name, partType, partId, value, x, y, width, height,
                rotation);
    }

    /// The preview as a picture element in the same box, which is how the element is
    /// exported to formats that cannot embed it.
    ///
    /// #### Returns
    ///
    /// the picture element, or null without a preview
    public PictureElement toPictureElement() {
        if (preview == null) {
            return null;
        }
        return new PictureElement(id, name, preview, x, y, width, height, rotation, false,
                false, 0, 0, 0, 0, null);
    }

    @Override
    public SlideElement withTransform(float nx, float ny, float nw, float nh, float rot,
            boolean fh, boolean fv) {
        return new EmbeddedPartElement(id, name, partType, partId, preview, nx, ny, nw, nh,
                rot);
    }

    @Override
    public SlideElement withId(String value) {
        return new EmbeddedPartElement(value, name, partType, partId, preview, x, y, width,
                height, rotation);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof EmbeddedPartElement)) {
            return false;
        }
        EmbeddedPartElement e = (EmbeddedPartElement) o;
        return sameFrame(e) && partType.equals(e.partType) && partId.equals(e.partId)
                && (preview == null ? e.preview == null : preview.equals(e.preview));
    }

    @Override
    public int hashCode() {
        return frameHash() * 31 + partId.hashCode();
    }
}
