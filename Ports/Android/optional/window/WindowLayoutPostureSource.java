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
package com.codename1.impl.android.window;

import android.app.Activity;
import android.graphics.Rect;
import androidx.core.util.Consumer;
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter;
import androidx.window.layout.DisplayFeature;
import androidx.window.layout.FoldingFeature;
import androidx.window.layout.WindowInfoTracker;
import androidx.window.layout.WindowLayoutInfo;
import com.codename1.impl.android.AndroidFoldablePosture;
import com.codename1.impl.android.FoldPostureSource;
import com.codename1.ui.DevicePosture;
import java.util.concurrent.Executor;

/// [FoldPostureSource] over androidx.window, called directly so R8 can shrink and
/// obfuscate it. Uses the Java callback adapter (`window-java`) rather than the
/// Kotlin flow. Kept by the builder only for `android.foldableSupport=true`.
public final class WindowLayoutPostureSource implements FoldPostureSource {

    public void start(final Activity activity) {
        WindowInfoTrackerCallbackAdapter adapter =
                new WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(activity));
        Executor executor = new Executor() {
            public void execute(Runnable command) {
                activity.runOnUiThread(command);
            }
        };
        adapter.addWindowLayoutInfoListener(activity, executor, new Consumer<WindowLayoutInfo>() {
            public void accept(WindowLayoutInfo info) {
                report(info);
            }
        });
    }

    private static void report(WindowLayoutInfo info) {
        for (DisplayFeature feature : info.getDisplayFeatures()) {
            if (feature instanceof FoldingFeature) {
                FoldingFeature fold = (FoldingFeature) feature;
                int posture = FoldingFeature.State.HALF_OPENED.equals(fold.getState())
                        ? DevicePosture.POSTURE_HALF_OPENED : DevicePosture.POSTURE_FLAT;
                int orientation = FoldingFeature.Orientation.VERTICAL.equals(fold.getOrientation())
                        ? DevicePosture.FOLD_ORIENTATION_VERTICAL : DevicePosture.FOLD_ORIENTATION_HORIZONTAL;
                Rect b = fold.getBounds();
                AndroidFoldablePosture.update(true, posture, orientation, fold.isSeparating(),
                        b.left, b.top, b.width(), b.height());
                return;
            }
        }
        AndroidFoldablePosture.update(false, DevicePosture.POSTURE_FLAT,
                DevicePosture.FOLD_ORIENTATION_NONE, false, 0, 0, 0, 0);
    }
}
