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
package com.codename1.impl.android.integrity;

import android.content.Context;
import com.codename1.impl.android.IntegrityProvider;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.android.gms.tasks.Task;
import com.google.android.play.core.integrity.IntegrityManagerFactory;
import com.google.android.play.core.integrity.IntegrityTokenRequest;
import com.google.android.play.core.integrity.IntegrityTokenResponse;
import com.google.android.play.core.integrity.StandardIntegrityException;
import com.google.android.play.core.integrity.StandardIntegrityManager;
import com.google.android.play.core.integrity.model.StandardIntegrityErrorCode;

/// [IntegrityProvider] over the Play Integrity SDK, called directly so R8 can
/// shrink and obfuscate the SDK like any other code. The builder keeps this
/// package, with the SDK, only for an app built with `android.playIntegrity`,
/// and registers it from the generated stub. Availability of the Play Store is
/// checked by `GoogleServices` before any call reaches it.
public final class PlayIntegrityProvider implements IntegrityProvider {

    public void requestToken(Context context, String nonce, final Callback<String> cb) {
        Task<IntegrityTokenResponse> task = IntegrityManagerFactory.create(context)
                .requestIntegrityToken(IntegrityTokenRequest.builder().setNonce(nonce).build());
        task.addOnSuccessListener(new OnSuccessListener<IntegrityTokenResponse>() {
            public void onSuccess(IntegrityTokenResponse response) {
                cb.success(response.token());
            }
        });
        task.addOnFailureListener(failure(cb));
    }

    public void prepareStandard(Context context, long cloudProjectNumber, final Callback<Object> cb) {
        Task<StandardIntegrityManager.StandardIntegrityTokenProvider> task =
                IntegrityManagerFactory.createStandard(context).prepareIntegrityToken(
                        StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                                .setCloudProjectNumber(cloudProjectNumber).build());
        task.addOnSuccessListener(new OnSuccessListener<StandardIntegrityManager.StandardIntegrityTokenProvider>() {
            public void onSuccess(StandardIntegrityManager.StandardIntegrityTokenProvider provider) {
                cb.success(provider);
            }
        });
        task.addOnFailureListener(failure(cb));
    }

    public void requestStandardToken(Object provider, String requestHash, final Callback<String> cb) {
        if (!(provider instanceof StandardIntegrityManager.StandardIntegrityTokenProvider)) {
            cb.failure(new IllegalStateException("not a prepared Play Integrity provider"));
            return;
        }
        Task<StandardIntegrityManager.StandardIntegrityToken> task =
                ((StandardIntegrityManager.StandardIntegrityTokenProvider) provider).request(
                        StandardIntegrityManager.StandardIntegrityTokenRequest.builder()
                                .setRequestHash(requestHash).build());
        task.addOnSuccessListener(new OnSuccessListener<StandardIntegrityManager.StandardIntegrityToken>() {
            public void onSuccess(StandardIntegrityManager.StandardIntegrityToken token) {
                cb.success(token.token());
            }
        });
        task.addOnFailureListener(failure(cb));
    }

    public boolean isProviderInvalid(Throwable err) {
        return err instanceof StandardIntegrityException
                && ((StandardIntegrityException) err).getErrorCode()
                        == StandardIntegrityErrorCode.INTEGRITY_TOKEN_PROVIDER_INVALID;
    }

    private static OnFailureListener failure(final Callback<?> cb) {
        return new OnFailureListener() {
            public void onFailure(Exception err) {
                cb.failure(err);
            }
        };
    }
}
