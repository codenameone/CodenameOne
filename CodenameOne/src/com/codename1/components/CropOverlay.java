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
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.Rectangle;

/// The crop mode of `ImageViewer` (`ImageViewer#setCropMode(boolean)`): a crop
/// rectangle the user moves and resizes over the image, and the part of the
/// image inside it.
///
/// While cropping, the image is placed by this class rather than by the
/// viewer's pan fractions: the image must keep covering the rectangle, a
/// constraint the viewer's centre-of-view model does not express. The zoom and
/// clamping arithmetic itself is `PinchZoom`'s, shared with `ZoomContainer`.
final class CropOverlay {
    private static final int NONE = 0;
    private static final int MOVE = 1;
    private static final int PAN = 2;
    private static final int RESIZE = 3;

    private final ImageViewer host;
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
    private float[] keptCrop;
    private float keptZoom;

    CropOverlay(ImageViewer host, Image image) {
        this.host = host;
        this.image = image;
    }

    Image getImage() {
        return image;
    }

    void setImage(Image image) {
        this.image = image;
        imgScale = -1f;
        host.repaint();
    }

    void setAspectRatio(float aspectRatio) {
        this.aspectRatio = Math.max(0f, aspectRatio);
        if (imgScale > 0f) {
            applyAspect();
            host.repaint();
        }
    }

    float getAspectRatio() {
        return aspectRatio;
    }

    void setCircle(boolean circle) {
        this.circle = circle;
        host.repaint();
    }

    boolean isCircle() {
        return circle;
    }

    Rectangle getCropBounds() {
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

    void setCropBounds(int x, int y, int w, int h) {
        ensureInit();
        cropX = imgX + x * imgScale;
        cropY = imgY + y * imgScale;
        cropW = w * imgScale;
        cropH = h * imgScale;
        applyAspect();
        host.repaint();
    }

    Image getCroppedImage() {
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

    float getImageScale() {
        ensureInit();
        return imgScale;
    }

    void setImageScale(float s) {
        ensureInit();
        float minS = Math.max(cropW / Math.max(1, image.getWidth()), cropH / Math.max(1, image.getHeight()));
        s = PinchZoom.clamp(s, minS, minS * 20f);
        imgX = PinchZoom.zoomAround(imgX, cropX + cropW / 2f, imgScale, s);
        imgY = PinchZoom.zoomAround(imgY, cropY + cropH / 2f, imgScale, s);
        imgScale = s;
        constrainImage();
        host.repaint();
    }

    private void ensureInit() {
        if (imgScale > 0f) {
            return;
        }
        int w = Math.max(1, host.getWidth());
        int h = Math.max(1, host.getHeight());
        if (host.getWidth() <= 0 || host.getHeight() <= 0) {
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
        imgX = PinchZoom.clampPan(imgX, cropX, cropW, dw);
        imgY = PinchZoom.clampPan(imgY, cropY, cropH, dh);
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

    void pointerPressed(int x, int y) {
        ensureInit();
        float lx = x - host.getAbsoluteX();
        float ly = y - host.getAbsoluteY();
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

    void pointerDragged(int x, int y) {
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
        host.repaint();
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

    void pointerReleased(int x, int y) {
        mode = NONE;
    }

    boolean pinch(float s) {
        if (pinchStartScale < 0f) {
            pinchStartScale = getImageScale();
        }
        setImageScale(pinchStartScale * s);
        return true;
    }

    void pinchReleased(int x, int y) {
        pinchStartScale = -1f;
        mode = NONE;
    }



    void sizeChanging() {
        keepCropForResize();
    }

    private void keepCropForResize() {
        if (imgScale > 0f && image != null && host.getWidth() > 0 && host.getHeight() > 0) {
            float fit = Math.min(host.getWidth() / (float) Math.max(1, image.getWidth()),
                    host.getHeight() / (float) Math.max(1, image.getHeight()));
            keptCrop = new float[]{(cropX - imgX) / imgScale, (cropY - imgY) / imgScale,
                cropW / imgScale, cropH / imgScale};
            keptZoom = imgScale / fit;
        }
        imgScale = -1f;
    }

    void paint(Graphics g) {
        ensureInit();
        int x = host.getX();
        int y = host.getY();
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
        g.fillRect(x, y, host.getWidth(), cy - y);
        g.fillRect(x, cy + ch, host.getWidth(), y + host.getHeight() - cy - ch);
        g.fillRect(x, cy, cx - x, ch);
        g.fillRect(cx + cw, cy, x + host.getWidth() - cx - cw, ch);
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

    String getAccessibilityText() {
        Rectangle r = getCropBounds();
        return "Crop " + r.getWidth() + " by " + r.getHeight();
    }
}
