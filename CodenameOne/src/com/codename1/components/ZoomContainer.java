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
package com.codename1.components;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Graphics;
import com.codename1.ui.Transform;
import com.codename1.ui.layouts.BorderLayout;

/// Shows one component that the user can zoom with a pinch or a double tap and pan
/// with a drag while it is zoomed: a chart, a map drawn as a component, a page of a
/// document.
///
/// ```java
/// Label picture = new Label(Image.createImage(400, 300, 0xff336699));
/// ZoomContainer zoom = new ZoomContainer(picture);
/// zoom.setMaxScale(4f);
/// Form f = new Form("Zoom", new BorderLayout());
/// f.add(BorderLayout.CENTER, zoom);
/// f.show();
/// ```
///
/// The content is laid out at the container's size and drawn scaled, so it zooms
/// as a picture of itself: text grows instead of reflowing. While zoomed, the
/// content cannot leave the viewport; there is always content to the edge.
/// At scale 1 with no pan, pointer events reach the content's own components as
/// usual. While the content is zoomed or panned the container takes every pointer
/// event over its area, so the content shows but does not respond to taps. A port
/// without affine transforms never zooms: the content stays unscaled and keeps
/// its pointer events.
public class ZoomContainer extends Container {
    private static final long DOUBLE_TAP_MS = 350;
    private final Component content;
    private float scale = 1f;
    private float minScale = 1f;
    private float maxScale = 3f;
    private float doubleTapScale = 2f;
    private float panX;
    private float panY;
    private float pinchStartScale = -1f;
    private int lastX;
    private int lastY;
    private int pressX;
    private int pressY;
    private boolean moved;
    private long lastTapTime;
    private float pinchX = -1f;
    private float pinchY = -1f;
    private int lastTapX;
    private int lastTapY;

    /// Wraps a component.
    ///
    /// #### Parameters
    ///
    /// - `content`: the component to zoom
    public ZoomContainer(Component content) {
        super(new BorderLayout());
        this.content = content;
        setUIID(Palette.uiid(this, "ZoomContainer", "Container"));
        add(BorderLayout.CENTER, content);
    }

    /// The component being zoomed.
    ///
    /// #### Returns
    ///
    /// the content
    public Component getContent() {
        return content;
    }

    /// The current zoom.
    ///
    /// #### Returns
    ///
    /// 1 for the content at its laid out size, 2 for twice that
    public float getScale() {
        return scale;
    }

    /// Zooms around the center of the container.
    ///
    /// #### Parameters
    ///
    /// - `scale`: the zoom, clamped to the minimum and maximum
    public void setScale(float scale) {
        zoomAround(scale, getWidth() / 2f, getHeight() / 2f);
    }

    /// Zooms keeping one point of the container still.
    ///
    /// #### Parameters
    ///
    /// - `newScale`: the zoom, clamped to the minimum and maximum
    ///
    /// - `fx`: the x of the still point, relative to the container
    ///
    /// - `fy`: the y of the still point, relative to the container
    public void zoomAround(float newScale, float fx, float fy) {
        if (!Transform.isSupported()) {
            // No affine transform on this port: paint() could not show a
            // zoom, so none is kept and drags stay with the content.
            return;
        }
        float s = Math.max(minScale, Math.min(maxScale, newScale));
        float cx = (fx - panX) / scale;
        float cy = (fy - panY) / scale;
        scale = s;
        panX = fx - cx * s;
        panY = fy - cy * s;
        constrain();
        repaint();
    }

    /// The smallest zoom.
    ///
    /// #### Returns
    ///
    /// the minimum scale
    public float getMinScale() {
        return minScale;
    }

    /// Sets the smallest zoom.
    ///
    /// #### Parameters
    ///
    /// - `minScale`: a positive scale, 1 by default
    public void setMinScale(float minScale) {
        if (minScale <= 0f) {
            throw new IllegalArgumentException("The minimum scale must be positive");
        }
        this.minScale = minScale;
        setScale(scale);
    }

    /// The largest zoom.
    ///
    /// #### Returns
    ///
    /// the maximum scale
    public float getMaxScale() {
        return maxScale;
    }

    /// Sets the largest zoom.
    ///
    /// #### Parameters
    ///
    /// - `maxScale`: the maximum scale, 3 by default
    public void setMaxScale(float maxScale) {
        this.maxScale = Math.max(minScale, maxScale);
        setScale(scale);
    }

    /// Sets the zoom a double tap goes to from the minimum. A double tap while zoomed
    /// goes back to the minimum.
    ///
    /// #### Parameters
    ///
    /// - `doubleTapScale`: the zoom, 2 by default
    public void setDoubleTapScale(float doubleTapScale) {
        this.doubleTapScale = doubleTapScale;
    }

    /// How far the content is moved from the left edge.
    ///
    /// #### Returns
    ///
    /// the horizontal offset in pixels, zero or negative while zoomed in
    public float getPanX() {
        return panX;
    }

    /// How far the content is moved from the top edge.
    ///
    /// #### Returns
    ///
    /// the vertical offset in pixels, zero or negative while zoomed in
    public float getPanY() {
        return panY;
    }

    private void constrain() {
        float w = getWidth();
        float h = getHeight();
        panX = clampPan(panX, w, w * scale);
        panY = clampPan(panY, h, h * scale);
    }

    private static float clampPan(float pan, float view, float size) {
        if (size <= view) {
            return (view - size) / 2f;
        }
        return Math.max(view - size, Math.min(0f, pan));
    }

    /// Whether the content is drawn transformed. Only then does this container
    /// take the pointer for itself: the content's own components would get
    /// screen coordinates that no longer match where they are drawn.
    boolean isTransformed() {
        return Math.abs(scale - 1f) >= 0.0001f || Math.abs(panX) >= 0.5f || Math.abs(panY) >= 0.5f;
    }

    /// Whether the content is larger than the view, so a drag pans it. The
    /// single condition both `pointerDragged` and `isStickyDrag` use.
    boolean canPan() {
        return scale > 1.0001f;
    }

    @Override
    public Component getComponentAt(int x, int y) {
        if (isTransformed() && contains(x, y)) {
            return this;
        }
        return super.getComponentAt(x, y);
    }

    @Override
    protected boolean isStickyDrag() {
        return canPan();
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        lastX = x;
        lastY = y;
        pressX = x;
        pressY = y;
        moved = false;
    }

    @Override
    public void pointerDragged(int x, int y) {
        if (pinchStartScale > 0f) {
            return;
        }
        int slop = CN.convertToPixels(1);
        if (Math.abs(x - pressX) > slop || Math.abs(y - pressY) > slop) {
            moved = true;
        }
        if (canPan()) {
            panX += x - lastX;
            panY += y - lastY;
            constrain();
            repaint();
        } else {
            super.pointerDragged(x, y);
        }
        lastX = x;
        lastY = y;
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (moved || pinchStartScale > 0f) {
            lastTapTime = 0;
            return;
        }
        long now = System.currentTimeMillis();
        int slop = CN.convertToPixels(4);
        if (now - lastTapTime < DOUBLE_TAP_MS && Math.abs(x - lastTapX) < slop
                && Math.abs(y - lastTapY) < slop) {
            lastTapTime = 0;
            float target = scale > minScale + 0.01f ? minScale : doubleTapScale;
            zoomAround(target, x - getAbsoluteX(), y - getAbsoluteY());
            return;
        }
        lastTapTime = now;
        lastTapX = x;
        lastTapY = y;
    }

    @Override
    protected boolean pinch(int[] x, int[] y) {
        // Called just before pinch(float): remember the midpoint of the two
        // fingers so the zoom keeps the point between them in place.
        if (x != null && y != null && x.length > 1 && y.length > 1) {
            pinchX = (x[0] + x[1]) / 2f - getAbsoluteX();
            pinchY = (y[0] + y[1]) / 2f - getAbsoluteY();
        }
        return false;
    }

    @Override
    protected boolean pinch(float s) {
        if (pinchStartScale < 0f) {
            pinchStartScale = scale;
        }
        if (pinchX >= 0f && pinchY >= 0f) {
            zoomAround(pinchStartScale * s, pinchX, pinchY);
        } else {
            setScale(pinchStartScale * s);
        }
        return true;
    }

    @Override
    protected void pinchReleased(int x, int y) {
        pinchStartScale = -1f;
        pinchX = -1f;
        pinchY = -1f;
        lastX = x;
        lastY = y;
        moved = true;
    }

    @Override
    public void layoutContainer() {
        super.layoutContainer();
        constrain();
    }

    @Override
    public void paint(Graphics g) {
        if (!isTransformed() || !g.isAffineSupported()) {
            super.paint(g);
            return;
        }
        Transform t = g.getTransform();
        Transform orig = t.copy();
        float ox = getX() + g.getTranslateX();
        float oy = getY() + g.getTranslateY();
        t.translate(ox + panX, oy + panY);
        t.scale(scale, scale);
        t.translate(-ox, -oy);
        g.setTransform(t);
        super.paint(g);
        g.setTransform(orig);
    }
}
