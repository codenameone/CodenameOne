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
package com.codename1.impl.android.review;

import android.app.Activity;
import com.codename1.impl.android.InAppReviewProvider;
import com.codename1.util.SuccessCallback;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.android.play.core.review.ReviewInfo;
import com.google.android.play.core.review.ReviewManager;
import com.google.android.play.core.review.ReviewManagerFactory;
import java.util.logging.Level;
import java.util.logging.Logger;

/// [InAppReviewProvider] over the Play In-App Review library, called directly so
/// R8 can shrink and obfuscate it. Kept by the builder only for an app that uses
/// the app-review API; `AppReviewSupport` checks for the Play Store first.
public final class PlayInAppReviewProvider implements InAppReviewProvider {

    public void requestReview(final Activity activity, final SuccessCallback<Boolean> done) {
        try {
            final ReviewManager manager = ReviewManagerFactory.create(activity);
            manager.requestReviewFlow().addOnCompleteListener(new OnCompleteListener<ReviewInfo>() {
                public void onComplete(Task<ReviewInfo> request) {
                    if (!request.isSuccessful()) {
                        complete(done, false);
                        return;
                    }
                    manager.launchReviewFlow(activity, request.getResult())
                            .addOnCompleteListener(new OnCompleteListener<Void>() {
                                public void onComplete(Task<Void> flow) {
                                    complete(done, true);
                                }
                            });
                }
            });
        } catch (RuntimeException err) {
            Logger.getLogger("Codename One").log(Level.WARNING, "Native in-app review failed", err);
            complete(done, false);
        }
    }

    private static void complete(SuccessCallback<Boolean> done, boolean value) {
        if (done != null) {
            done.onSucess(value ? Boolean.TRUE : Boolean.FALSE);
        }
    }
}
