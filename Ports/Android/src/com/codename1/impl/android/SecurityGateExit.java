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
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.util.List;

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

    /// Logs `message`, takes the app off the screen and kills the process. Does not return.
    ///
    /// Callable from any thread and with any context. The Play Integrity gate calls it from a
    /// background thread after a network round trip, by which time the activity it captured may
    /// have been destroyed and recreated; that is why the app's own tasks are looked up through
    /// `ActivityManager.getAppTasks()` instead of trusting the activity passed in.
    public static void terminate(Context context, String message) {
        Log.e(TAG, message);
        // Each step is guarded on its own: a task that is already gone throws, and that must not
        // stop the remaining ones from being removed. These are binder calls with no main-thread
        // requirement, so the background Play Integrity gate may call them directly.
        if (context instanceof Activity) {
            try {
                finishActivity((Activity) context);
            } catch (Throwable t) {
                Log.e(TAG, "Could not finish the activity before exiting", t);
            }
        }
        removeAppTasks(context);
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(0);
    }

    private static void finishActivity(Activity activity) {
        if (!activity.isTaskRoot()) {
            // Launched into another app's task (a deep link without NEW_TASK): removing the
            // task would close the caller as well, so only this activity goes. With nothing
            // of ours left in that task, there is nothing for Android to restart.
            activity.finish();
        } else if (Build.VERSION.SDK_INT >= 21) {
            activity.finishAndRemoveTask();
        } else {
            // Before API 21 a task cannot be removed. finishAffinity finishes every activity
            // of ours in it, which is what stops the restart; the empty task may stay in
            // recents.
            activity.finishAffinity();
        }
    }

    /// Only the tasks this app created, so never a caller's task (`getAppTasks` filters on the
    /// caller's uid and package). Removes the task even when the activity passed to `terminate`
    /// is stale and a recreated instance is on top. `finishAndRemoveTask` is a synchronous
    /// binder call: the task is gone before it returns, so the kill cannot race a restart.
    private static void removeAppTasks(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 21) {
            return;
        }
        List<ActivityManager.AppTask> tasks;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return;
            }
            tasks = am.getAppTasks();
        } catch (Throwable t) {
            Log.e(TAG, "Could not list the app's tasks before exiting", t);
            return;
        }
        for (int i = 0; i < tasks.size(); i++) {
            try {
                tasks.get(i).finishAndRemoveTask();
            } catch (Throwable t) {
                Log.e(TAG, "Could not remove a task before exiting", t);
            }
        }
    }
}
