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

    private AppUpdateManager manager() {
        return AppUpdateManagerFactory.create(AndroidNativeUtil.getContext());
    }

    @Override
    public void check(final SuccessCallback<AppUpdates.UpdateInfo> callback) {
        try {
            manager().getAppUpdateInfo()
                    .addOnSuccessListener(new OnSuccessListener<AppUpdateInfo>() {
                        @Override
                        public void onSuccess(AppUpdateInfo info) {
                            lastInfo = info;
                            boolean available = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE;
                            callback.onSucess(new AppUpdates.UpdateInfo(available,
                                    String.valueOf(info.availableVersionCode()), null));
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
            return manager().startUpdateFlowForResult(info, activity,
                    AppUpdateOptions.newBuilder(type).build(), REQUEST_CODE);
        } catch (Throwable t) {
            Log.e(t);
            return false;
        }
    }
}
