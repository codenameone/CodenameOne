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
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.Rectangle;

/// Shows an image under a crop rectangle the user can move and resize, and returns
/// the part inside it: the profile picture and attachment cropping step.
///
/// ```java
/// ImageCropper cropper = new ImageCropper(Image.createImage(600, 400, 0xff336699));
/// cropper.setAspectRatio(1f);
/// cropper.setCircle(true);
/// Image avatar = cropper.getCroppedImage();
/// Log.p("Cropped to " + avatar.getWidth() + "x" + avatar.getHeight());
/// ```
///
/// Drag inside the rectangle to move it and drag a corner to resize it. Drag
/// outside it to pan the image, and pinch to zoom the image. With an aspect ratio
/// set, a resize keeps the rectangle's proportions. With the circle overlay on, a
/// round outline is drawn and `#getCroppedImage()` makes the corners transparent.
/// The image starts scaled to fit the component, and the rectangle starts at most
/// of the visible image.
public class ImageCropper extends Component {
    private static final int NONE = 0;
    private static final int MOVE = 1;
    private static final int PAN = 2;
    private static final int RESIZE = 3;
    private Image image;
    private float aspectRatio;
    private boolean circle;
    private float imgScale = -1f;
    private float imgX;
    private float imgY;
    private float cropX;
    private float cropY;
    private float cropW;
    private float cropH;
    private int mode = NONE;
    private int corner;
    private int lastX;
    private int lastY;
    private float pinchStartScale = -1f;
    /// The crop in image pixels and the zoom over the fit scale, kept across a
    /// resize so `ensureInit` restores the user's crop instead of the default.
    private float[] keptCrop;
    private float keptZoom;

    /// A cropper over an image.
    ///
    /// #### Parameters
    ///
    /// - `image`: the image to crop
    public ImageCropper(Image image) {
        if (image == null) {
            throw new IllegalArgumentException("ImageCropper needs an image, got null");
        }
        this.image = image;
        setUIID(Palette.uiid(this, "ImageCropper", "Container"));
        setFocusable(true);
    }

    /// The image being cropped.
    ///
    /// #### Returns
    ///
    /// the source image
    public Image getImage() {
        return image;
    }

    /// Replaces the image and resets the zoom and the rectangle.
    ///
    /// #### Parameters
    ///
    /// - `image`: the image to crop
    public void setImage(Image image) {
        if (image == null) {
            throw new IllegalArgumentException("ImageCropper needs an image, got null");
        }
        this.image = image;
        imgScale = -1f;
        repaint();
    }

    /// Fixes the shape of the rectangle.
    ///
    /// #### Parameters
    ///
    /// - `aspectRatio`: width divided by height, 1 for a square; 0 for a free shape
    public void setAspectRatio(float aspectRatio) {
        this.aspectRatio = Math.max(0f, aspectRatio);
        if (imgScale > 0f) {
            applyAspect();
            repaint();
        }
    }

    /// The fixed shape of the rectangle.
    ///
    /// #### Returns
    ///
    /// width divided by height, or 0 for a free shape
    public float getAspectRatio() {
        return aspectRatio;
    }

    /// Shows a round mask and makes the corners of the result transparent.
    ///
    /// #### Parameters
    ///
    /// - `circle`: true for a round crop
    public void setCircle(boolean circle) {
        this.circle = circle;
        repaint();
    }

    /// Whether the crop is round.
    ///
    /// #### Returns
    ///
    /// true when the circle overlay is on
    public boolean isCircle() {
        return circle;
    }

    /// The crop rectangle in pixels of the source image.
    ///
    /// #### Returns
    ///
    /// the area `#getCroppedImage()` copies, inside the image
    public Rectangle getCropBounds() {
        ensureInit();
        int x = Math.round((cropX - imgX) / imgScale);
        int y = Math.round((cropY - imgY) / imgScale);
        int w = Math.round(cropW / imgScale);
        int h = Math.round(cropH / imgScale);
        x = Math.max(0, Math.min(image.getWidth() - 1, x));
        y = Math.max(0, Math.min(image.getHeight() - 1, y));
        w = Math.max(1, Math.min(image.getWidth() - x, w));
        h = Math.max(1, Math.min(image.getHeight() - y, h));
        return new Rectangle(x, y, w, h);
    }

    /// Sets the crop rectangle in pixels of the source image.
    ///
    /// #### Parameters
    ///
    /// - `x`: the left edge
    ///
    /// - `y`: the top edge
    ///
    /// - `w`: the width
    ///
    /// - `h`: the height
    public void setCropBounds(int x, int y, int w, int h) {
        ensureInit();
        cropX = imgX + x * imgScale;
        cropY = imgY + y * imgScale;
        cropW = w * imgScale;
        cropH = h * imgScale;
        applyAspect();
        repaint();
    }

    /// The part of the image inside the rectangle.
    ///
    /// #### Returns
    ///
    /// a new image; with the circle on, its corners are transparent
    public Image getCroppedImage() {
        Rectangle r = getCropBounds();
        int w = r.getWidth();
        int h = r.getHeight();
        Image sub = image.subImage(r.getX(), r.getY(), w, h, true);
        if (!circle) {
            return sub;
        }
        Image maskSource = Image.createImage(w, h, 0xff000000);
        Graphics mg = maskSource.getGraphics();
        mg.setAntiAliased(true);
        mg.setColor(0xffffff);
        mg.fillArc(0, 0, w, h, 0, 360);
        return sub.applyMask(maskSource.createMask());
    }

    /// The zoom of the image on screen.
    ///
    /// #### Returns
    ///
    /// screen pixels per image pixel
    public float getImageScale() {
        ensureInit();
        return imgScale;
    }

    /// Zooms the image around the center of the rectangle.
    ///
    /// #### Parameters
    ///
    /// - `s`: screen pixels per image pixel, at least what keeps the rectangle covered
    public void setImageScale(float s) {
        ensureInit();
        float minS = Math.max(cropW / Math.max(1, image.getWidth()), cropH / Math.max(1, image.getHeight()));
        s = Math.max(minS, Math.min(minS * 20f, s));
        float fx = cropX + cropW / 2f;
        float fy = cropY + cropH / 2f;
        float ix = (fx - imgX) / imgScale;
        float iy = (fy - imgY) / imgScale;
        imgScale = s;
        imgX = fx - ix * s;
        imgY = fy - iy * s;
        constrainImage();
        repaint();
    }

    private void ensureInit() {
        if (imgScale > 0f) {
            return;
        }
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        if (getWidth() <= 0 || getHeight() <= 0) {
            w = image.getWidth();
            h = image.getHeight();
        }
        imgScale = Math.min(w / (float) Math.max(1, image.getWidth()), h / (float) Math.max(1, image.getHeight()));
        if (keptCrop != null) {
            float[] k = keptCrop;
            keptCrop = null;
            imgScale *= keptZoom;
            cropW = Math.min(w, k[2] * imgScale);
            cropH = Math.min(h, k[3] * imgScale);
            cropX = (w - cropW) / 2f;
            cropY = (h - cropH) / 2f;
            imgX = cropX - k[0] * imgScale;
            imgY = cropY - k[1] * imgScale;
            constrainImage();
            constrainCrop();
            return;
        }
        float dw = image.getWidth() * imgScale;
        float dh = image.getHeight() * imgScale;
        imgX = (w - dw) / 2f;
        imgY = (h - dh) / 2f;
        cropW = dw * 0.8f;
        cropH = dh * 0.8f;
        cropX = imgX + (dw - cropW) / 2f;
        cropY = imgY + (dh - cropH) / 2f;
        applyAspect();
    }

    private void applyAspect() {
        if (aspectRatio > 0f) {
            float cx = cropX + cropW / 2f;
            float cy = cropY + cropH / 2f;
            float w = cropW;
            float h = w / aspectRatio;
            if (h > cropH) {
                h = cropH;
                w = h * aspectRatio;
            }
            cropW = w;
            cropH = h;
            cropX = cx - w / 2f;
            cropY = cy - h / 2f;
        }
        constrainCrop();
    }

    private void constrainCrop() {
        float dw = image.getWidth() * imgScale;
        float dh = image.getHeight() * imgScale;
        float min = Math.max(4, CN.convertToPixels(6));
        cropW = Math.max(Math.min(min, dw), Math.min(dw, cropW));
        cropH = Math.max(Math.min(min, dh), Math.min(dh, cropH));
        cropX = Math.max(imgX, Math.min(imgX + dw - cropW, cropX));
        cropY = Math.max(imgY, Math.min(imgY + dh - cropH, cropY));
    }

    private void constrainImage() {
        // the image must keep covering the rectangle
        float dw = image.getWidth() * imgScale;
        float dh = image.getHeight() * imgScale;
        imgX = Math.min(cropX, Math.max(cropX + cropW - dw, imgX));
        imgY = Math.min(cropY, Math.max(cropY + cropH - dh, imgY));
    }

    private int cornerAt(float x, float y) {
        float r = CN.convertToPixels(4);
        float[] xs = {cropX, cropX + cropW, cropX + cropW, cropX};
        float[] ys = {cropY, cropY, cropY + cropH, cropY + cropH};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(x - xs[i]) <= r && Math.abs(y - ys[i]) <= r) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        ensureInit();
        float lx = x - getAbsoluteX();
        float ly = y - getAbsoluteY();
        corner = cornerAt(lx, ly);
        if (corner >= 0) {
            mode = RESIZE;
        } else if (lx >= cropX && lx <= cropX + cropW && ly >= cropY && ly <= cropY + cropH) {
            mode = MOVE;
        } else {
            mode = PAN;
        }
        lastX = x;
        lastY = y;
    }

    @Override
    public void pointerDragged(int x, int y) {
        if (pinchStartScale > 0f || mode == NONE) {
            return;
        }
        float dx = x - lastX;
        float dy = y - lastY;
        lastX = x;
        lastY = y;
        if (mode == MOVE) {
            cropX += dx;
            cropY += dy;
            constrainCrop();
        } else if (mode == PAN) {
            imgX += dx;
            imgY += dy;
            constrainImage();
        } else {
            resize(dx, dy);
        }
        repaint();
    }

    private void resize(float dx, float dy) {
        // the corner opposite the dragged one stays put
        boolean left = corner == 0 || corner == 3;
        boolean top = corner == 0 || corner == 1;
        float ax = left ? cropX + cropW : cropX;
        float ay = top ? cropY + cropH : cropY;
        float w = cropW + (left ? -dx : dx);
        float h = cropH + (top ? -dy : dy);
        if (aspectRatio > 0f) {
            if (Math.abs(dx) >= Math.abs(dy)) {
                h = w / aspectRatio;
            } else {
                w = h * aspectRatio;
            }
        }
        float dw = image.getWidth() * imgScale;
        float dh = image.getHeight() * imgScale;
        float maxW = left ? ax - imgX : imgX + dw - ax;
        float maxH = top ? ay - imgY : imgY + dh - ay;
        float min = Math.min(Math.min(maxW, maxH), CN.convertToPixels(6));
        w = Math.max(min, Math.min(maxW, w));
        h = Math.max(min, Math.min(maxH, h));
        if (aspectRatio > 0f) {
            if (w / aspectRatio > h) {
                w = h * aspectRatio;
            } else {
                h = w / aspectRatio;
            }
        }
        cropW = w;
        cropH = h;
        cropX = left ? ax - w : ax;
        cropY = top ? ay - h : ay;
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        mode = NONE;
    }

    @Override
    protected boolean pinch(float s) {
        if (pinchStartScale < 0f) {
            pinchStartScale = getImageScale();
        }
        setImageScale(pinchStartScale * s);
        return true;
    }

    @Override
    protected void pinchReleased(int x, int y) {
        pinchStartScale = -1f;
        mode = NONE;
    }

    @Override
    protected boolean isStickyDrag() {
        return true;
    }

    @Override
    protected Dimension calcPreferredSize() {
        int size = CN.convertToPixels(60);
        return new Dimension(size, size);
    }

    @Override
    public void setWidth(int width) {
        if (width != getWidth()) {
            keepCropForResize();
        }
        super.setWidth(width);
    }

    @Override
    public void setHeight(int height) {
        if (height != getHeight()) {
            keepCropForResize();
        }
        super.setHeight(height);
    }

    /// Remembers the crop in image pixels, and the zoom, before the size
    /// changes; the next paint refits the image and maps the crop back.
    private void keepCropForResize() {
        if (imgScale > 0f && image != null && getWidth() > 0 && getHeight() > 0) {
            float fit = Math.min(getWidth() / (float) Math.max(1, image.getWidth()),
                getHeight() / (float) Math.max(1, image.getHeight()));
            keptCrop = new float[]{(cropX - imgX) / imgScale, (cropY - imgY) / imgScale,
                cropW / imgScale, cropH / imgScale};
            keptZoom = imgScale / fit;
        }
        imgScale = -1f;
    }

    @Override
    public void paint(Graphics g) {
        ensureInit();
        int x = getX();
        int y = getY();
        int oldColor = g.getColor();
        int oldAlpha = g.getAlpha();
        g.drawImage(image, x + Math.round(imgX), y + Math.round(imgY),
                Math.round(image.getWidth() * imgScale), Math.round(image.getHeight() * imgScale));
        int cx = x + Math.round(cropX);
        int cy = y + Math.round(cropY);
        int cw = Math.round(cropW);
        int ch = Math.round(cropH);
        g.setColor(0);
        g.setAlpha(140);
        g.fillRect(x, y, getWidth(), cy - y);
        g.fillRect(x, cy + ch, getWidth(), y + getHeight() - cy - ch);
        g.fillRect(x, cy, cx - x, ch);
        g.fillRect(cx + cw, cy, x + getWidth() - cx - cw, ch);
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        if (circle && g.isShapeSupported()) {
            // Dim the corners of the rectangle too: the cropped image keeps
            // only the circle, so the preview shows only the circle bright.
            GeneralPath corners = new GeneralPath();
            corners.setWindingRule(GeneralPath.WIND_EVEN_ODD);
            corners.moveTo(cx, cy);
            corners.lineTo(cx + cw, cy);
            corners.lineTo(cx + cw, cy + ch);
            corners.lineTo(cx, cy + ch);
            corners.closePath();
            corners.arc(cx, cy, cw, ch, 0, Math.PI * 2);
            corners.closePath();
            g.fillShape(corners);
        }
        g.setAlpha(255);
        g.setColor(0xffffff);
        if (circle) {
            g.drawArc(cx, cy, cw, ch, 0, 360);
        }
        g.drawRect(cx, cy, cw, ch);
        int k = Math.max(4, CN.convertToPixels(2));
        g.fillRect(cx - 2, cy - 2, k, 4);
        g.fillRect(cx - 2, cy - 2, 4, k);
        g.fillRect(cx + cw - k + 2, cy - 2, k, 4);
        g.fillRect(cx + cw - 2, cy - 2, 4, k);
        g.fillRect(cx - 2, cy + ch - 2, k, 4);
        g.fillRect(cx - 2, cy + ch - k + 2, 4, k);
        g.fillRect(cx + cw - k + 2, cy + ch - 2, k, 4);
        g.fillRect(cx + cw - 2, cy + ch - k + 2, 4, k);
        g.setAntiAliased(aa);
        g.setColor(oldColor);
        g.setAlpha(oldAlpha);
    }

    @Override
    public String getAccessibilityText() {
        String t = super.getAccessibilityText();
        if (t != null && t.length() > 0) {
            return t;
        }
        Rectangle r = getCropBounds();
        return "Crop " + r.getWidth() + " by " + r.getHeight();
    }
}
