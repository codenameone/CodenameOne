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
package com.codename1.impl.android.appupdate;

import android.app.Activity;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.io.Log;
import com.codename1.system.AppUpdates;
import com.codename1.util.SuccessCallback;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallState;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.UpdateAvailability;

/// Google Play in-app updates behind `com.codename1.system.AppUpdates`.
///
/// Compiled inside the generated application rather than into the port jar,
/// because it names `com.google.android.play:app-update`, which
/// `PlatformFeatureCatalog` adds only for an application that referenced
/// `AppUpdates`. `AndroidGradleBuilder` deletes this package for every other
/// application, and splices the `setProvider` call for the ones that kept it.
public class PlayAppUpdateProvider implements AppUpdates.Provider {
    private static final int REQUEST_CODE = 0x7a11;
    private AppUpdateInfo lastInfo;
    private AppUpdateManager manager;
    private InstallStateUpdatedListener installListener;

    // one manager: the install listener has to be registered on the same
    // instance that completes the update
    private AppUpdateManager manager() {
        if (manager == null) {
            manager = AppUpdateManagerFactory.create(AndroidNativeUtil.getContext());
        }
        return manager;
    }

    // A flexible update downloads in the background and installs only when
    // completeUpdate() is called; without this it would download and sit there.
    // Installing restarts the app, which is what the user agreed to in Play's
    // dialog. The listener is removed once the update is installed or fails.
    private void listenForFlexibleDownload() {
        final AppUpdateManager m = manager();
        if (installListener != null) {
            return;
        }
        installListener = new InstallStateUpdatedListener() {
            @Override
            public void onStateUpdate(InstallState state) {
                int status = state.installStatus();
                if (status == InstallStatus.DOWNLOADED) {
                    stopListening(m);
                    m.completeUpdate();
                } else if (status == InstallStatus.FAILED || status == InstallStatus.CANCELED
                        || status == InstallStatus.INSTALLED) {
                    stopListening(m);
                }
            }
        };
        m.registerListener(installListener);
    }

    private void stopListening(AppUpdateManager m) {
        if (installListener != null) {
            m.unregisterListener(installListener);
            installListener = null;
        }
    }

    @Override
    public void check(final SuccessCallback<AppUpdates.UpdateInfo> callback) {
        try {
            manager().getAppUpdateInfo()
                    .addOnSuccessListener(new OnSuccessListener<AppUpdateInfo>() {
                        @Override
                        public void onSuccess(AppUpdateInfo info) {
                            lastInfo = info;
                            int availability = info.updateAvailability();
                            boolean available = availability == UpdateAvailability.UPDATE_AVAILABLE;
                            // A version code only for a definite answer: AppUpdates reads one as
                            // Play attesting what it sells, and UNKNOWN or an update already in
                            // progress attests nothing, so they must not open a required gate.
                            boolean definite = available
                                    || availability == UpdateAvailability.UPDATE_NOT_AVAILABLE;
                            callback.onSucess(new AppUpdates.UpdateInfo(available,
                                    definite ? String.valueOf(info.availableVersionCode()) : null, null));
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.e(e);
                            callback.onSucess(new AppUpdates.UpdateInfo(false, null, null));
                        }
                    });
        } catch (Throwable t) {
            Log.e(t);
            callback.onSucess(new AppUpdates.UpdateInfo(false, null, null));
        }
    }

    @Override
    public boolean startUpdate(boolean immediate) {
        AppUpdateInfo info = lastInfo;
        Activity activity = AndroidNativeUtil.getActivity();
        if (info == null || activity == null) {
            return false;
        }
        int type = immediate ? AppUpdateType.IMMEDIATE : AppUpdateType.FLEXIBLE;
        if (!info.isUpdateTypeAllowed(type)) {
            return false;
        }
        try {
            if (!immediate) {
                listenForFlexibleDownload();
            }
            boolean started = manager().startUpdateFlowForResult(info, activity,
                    AppUpdateOptions.newBuilder(type).build(), REQUEST_CODE);
            if (!started) {
                stopListening(manager());
            }
            return started;
        } catch (Throwable t) {
            Log.e(t);
            stopListening(manager());
            return false;
        }
    }
}
