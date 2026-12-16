/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.impl.android;

import android.app.Activity;
import com.codename1.ui.Display;
import com.codename1.ui.DevicePosture;
import com.codename1.ui.geom.Rectangle;

/// The device fold posture. androidx.window is reached through a
/// [FoldPostureSource] the generated stub registers when the app opts in with
/// `android.foldableSupport=true`, which is also what adds androidx.window to the
/// build; without it, or on a device that is not foldable, every query answers
/// "not foldable".
public final class AndroidFoldablePosture {
    private static volatile boolean foldable;
    private static volatile int posture = DevicePosture.POSTURE_UNKNOWN;
    private static volatile int foldOrientation = DevicePosture.FOLD_ORIENTATION_NONE;
    private static volatile boolean separating;
    private static volatile boolean hasBounds;
    private static volatile int boundsX;
    private static volatile int boundsY;
    private static volatile int boundsW;
    private static volatile int boundsH;
    private static boolean started;
    private static FoldPostureSource source;

    private AndroidFoldablePosture() {
    }

    /// Installs the androidx.window listener. Called by the generated stub.
    ///
    /// #### Parameters
    ///
    /// - `s`: the source, or null for none
    public static void setSource(FoldPostureSource s) {
        source = s;
    }

    static boolean isFoldable() {
        return foldable;
    }

    static int getPosture() {
        return foldable ? posture : DevicePosture.POSTURE_UNKNOWN;
    }

    static int getFoldOrientation() {
        return foldable ? foldOrientation : DevicePosture.FOLD_ORIENTATION_NONE;
    }

    static boolean isSeparating() {
        return separating;
    }

    static Rectangle getFoldBounds(Rectangle rect) {
        if (!hasBounds) {
            return null;
        }
        return new Rectangle(boundsX, boundsY, boundsW, boundsH);
    }

    /// Starts the layout listener if it has not been started yet. Safe to call
    /// repeatedly, and does nothing when no source is registered.
    static synchronized void start(final Activity activity) {
        if (started || activity == null || source == null) {
            return;
        }
        started = true;
        try {
            source.start(activity);
        } catch (RuntimeException t) {
            // A device whose window library misbehaves stays non-foldable.
            com.codename1.io.Log.e(t);
        }
    }

    /// Reports one layout. Called by the [FoldPostureSource] on the UI thread.
    ///
    /// #### Parameters
    ///
    /// - `foldFound`: whether the layout has a folding feature
    /// - `newPosture`: a `DevicePosture.POSTURE_*` value
    /// - `newOrientation`: a `DevicePosture.FOLD_ORIENTATION_*` value
    /// - `newSeparating`: whether the fold separates the window
    /// - `x`: left of the fold
    /// - `y`: top of the fold
    /// - `w`: width of the fold
    /// - `h`: height of the fold
    public static void update(boolean foldFound, int newPosture, int newOrientation, boolean newSeparating,
            int x, int y, int w, int h) {
        if (foldFound) {
            // Once a folding feature is observed, the device is foldable for the rest of the session.
            foldable = true;
            posture = newPosture;
            foldOrientation = newOrientation;
            separating = newSeparating;
            if (newSeparating) {
                boundsX = x;
                boundsY = y;
                boundsW = w;
                boundsH = h;
                hasBounds = true;
            } else {
                hasBounds = false;
            }
        } else if (foldable) {
            // A known foldable currently reporting no folding feature is open and flat.
            posture = DevicePosture.POSTURE_FLAT;
            foldOrientation = DevicePosture.FOLD_ORIENTATION_NONE;
            separating = false;
            hasBounds = false;
        }
        Display.getInstance().postureChanged();
    }
}
