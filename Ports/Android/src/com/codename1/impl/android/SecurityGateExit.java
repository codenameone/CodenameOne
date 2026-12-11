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
package com.codename1.impl.android;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.util.Log;

/// Ends the app when a launch security gate (`android.rootCheck`, `android.fridaDetection`,
/// `android.debugGuard`, `android.accessibilityGuard`, `android.playIntegrity.verifyUrl`) trips.
///
/// The gates run in the main activity's `onCreate`, so the activity is the top of its task
/// when they fire. A bare `System.exit` there leaves the task and its activity record behind,
/// and Android restarts the dead top activity at once: the gate trips again, and the app
/// relaunches several times a second until the user leaves it. That looked like an app stuck
/// on startup rather than an app that refused to run. Removing the task first means there is
/// nothing left to restart.
public final class SecurityGateExit {
    private static final String TAG = "Codename One";

    private SecurityGateExit() {
    }

    /// Logs `message`, removes the activity's task and kills the process. `context` should be
    /// the gate's activity; any other context still terminates, without removing the task.
    /// Does not return.
    public static void terminate(Context context, String message) {
        Log.e(TAG, message);
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            try {
                // Both are synchronous binder calls: the task is gone from the activity
                // manager before they return, so the kill below cannot race a restart.
                if (Build.VERSION.SDK_INT >= 21) {
                    activity.finishAndRemoveTask();
                } else {
                    activity.finishAffinity();
                }
            } catch (Throwable t) {
                Log.e(TAG, "Could not remove the task before exiting", t);
            }
        }
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(0);
    }
}
