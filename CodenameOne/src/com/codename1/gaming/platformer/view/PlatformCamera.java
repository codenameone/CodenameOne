/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

package com.codename1.gaming.platformer.view;

/// A side-scroller camera: follows a target through a dead zone, leads in the
/// direction it faces, eases toward where it wants to be, stays inside the level
/// and shakes on demand.
///
/// It is pure arithmetic in pixels and knows nothing of the world or the
/// renderer, so it can be tested and reused: call `#update` once per rendered
/// frame with the target's center, then read `#getX()`/`#getY()`, the top-left
/// corner of the view in world pixels.
public class PlatformCamera {
    private double x;
    private double y;
    private double viewWidth;
    private double viewHeight;
    private double minX;
    private double minY;
    private double maxX = Double.MAX_VALUE;
    private double maxY = Double.MAX_VALUE;
    private double deadZoneWidth = 0.15;
    private double deadZoneHeight = 0.25;
    private double lookAhead = 0.12;
    private double smoothing = 8;
    private double lead;
    private double shakeAmplitude;
    private double shakeTime;
    private double shakeDuration;
    private double offsetX;
    private double offsetY;
    private long shakeSeed = 0x2545F4914F6CDD1DL;
    private boolean placed;

    /// Sets the size of the view in world pixels.
    ///
    /// #### Parameters
    ///
    /// - `width`: the width
    /// - `height`: the height
    public void setViewSize(double width, double height) {
        this.viewWidth = width;
        this.viewHeight = height;
    }

    /// Keeps the view inside a rectangle, normally the level.
    ///
    /// #### Parameters
    ///
    /// - `left`: the left edge
    /// - `top`: the top edge
    /// - `right`: the right edge
    /// - `bottom`: the bottom edge
    public void setBounds(double left, double top, double right, double bottom) {
        minX = left;
        minY = top;
        maxX = right;
        maxY = bottom;
    }

    /// Sets the dead zone, as fractions of the view, inside which the target moves
    /// without moving the camera.
    ///
    /// #### Parameters
    ///
    /// - `width`: fraction of the view width
    /// - `height`: fraction of the view height
    public void setDeadZone(double width, double height) {
        deadZoneWidth = width;
        deadZoneHeight = height;
    }

    /// How far ahead of the target the camera leads, as a fraction of the view
    /// width.
    ///
    /// #### Parameters
    ///
    /// - `fraction`: 0 for none
    public void setLookAhead(double fraction) {
        lookAhead = fraction;
    }

    /// How quickly the camera catches up; higher is snappier, 0 snaps at once.
    ///
    /// #### Parameters
    ///
    /// - `rate`: per second
    public void setSmoothing(double rate) {
        smoothing = rate;
    }

    /// Starts a shake that fades out.
    ///
    /// #### Parameters
    ///
    /// - `amplitude`: the strongest offset in pixels
    /// - `seconds`: how long it lasts
    public void shake(double amplitude, double seconds) {
        if (amplitude >= shakeAmplitude * remainingShake()) {
            shakeAmplitude = amplitude;
            shakeDuration = seconds;
            shakeTime = seconds;
        }
    }

    private double remainingShake() {
        return shakeDuration <= 0 ? 0 : shakeTime / shakeDuration;
    }

    /// Jumps straight to a target, as at the start of a level or after a respawn.
    ///
    /// #### Parameters
    ///
    /// - `targetX`: the target's center
    /// - `targetY`: the target's center
    public void snapTo(double targetX, double targetY) {
        x = targetX - viewWidth / 2;
        y = targetY - viewHeight / 2;
        lead = 0;
        clamp();
        placed = true;
    }

    /// Moves the camera for one frame.
    ///
    /// #### Parameters
    ///
    /// - `targetX`: the target's center
    /// - `targetY`: the target's center
    /// - `facing`: 1 right, -1 left
    /// - `seconds`: time since the last frame
    public void update(double targetX, double targetY, int facing, double seconds) {
        if (!placed) {
            snapTo(targetX, targetY);
        }
        double wantLead = facing * lookAhead * viewWidth;
        double k = smoothing <= 0 ? 1 : Math.min(1, smoothing * seconds);
        lead += (wantLead - lead) * k * 0.5;
        double cx = x + viewWidth / 2 - lead;
        double cy = y + viewHeight / 2;
        double hw = deadZoneWidth * viewWidth / 2;
        double hh = deadZoneHeight * viewHeight / 2;
        double wantX = x;
        double wantY = y;
        if (targetX > cx + hw) {
            wantX += targetX - (cx + hw);
        } else if (targetX < cx - hw) {
            wantX += targetX - (cx - hw);
        }
        if (targetY > cy + hh) {
            wantY += targetY - (cy + hh);
        } else if (targetY < cy - hh) {
            wantY += targetY - (cy - hh);
        }
        x += (wantX - x) * k;
        y += (wantY - y) * k;
        clamp();
        offsetX = 0;
        offsetY = 0;
        if (shakeTime > 0) {
            shakeTime = Math.max(0, shakeTime - seconds);
            double a = shakeAmplitude * remainingShake();
            offsetX = (nextUnit() * 2 - 1) * a;
            offsetY = (nextUnit() * 2 - 1) * a;
        }
    }

    private double nextUnit() {
        shakeSeed ^= shakeSeed << 13;
        shakeSeed ^= shakeSeed >>> 7;
        shakeSeed ^= shakeSeed << 17;
        return ((shakeSeed >>> 11) & 0xfffff) / (double) 0x100000;
    }

    private void clamp() {
        double right = maxX - viewWidth;
        double bottom = maxY - viewHeight;
        x = right < minX ? (minX + maxX - viewWidth) / 2 : Math.max(minX, Math.min(right, x));
        // A level shorter than the view keeps its floor on the bottom edge: the
        // extra room goes to the sky above, never to a void under the ground.
        y = bottom < minY ? bottom : Math.max(minY, Math.min(bottom, y));
    }

    /// The left edge of the view, shake included.
    ///
    /// #### Returns
    ///
    /// world pixels
    public double getX() {
        return x + offsetX;
    }

    /// The top edge of the view, shake included.
    ///
    /// #### Returns
    ///
    /// world pixels
    public double getY() {
        return y + offsetY;
    }

    /// The view width.
    ///
    /// #### Returns
    ///
    /// world pixels
    public double getViewWidth() {
        return viewWidth;
    }

    /// The view height.
    ///
    /// #### Returns
    ///
    /// world pixels
    public double getViewHeight() {
        return viewHeight;
    }
}
