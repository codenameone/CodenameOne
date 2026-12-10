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
package com.codename1.impl.android.wallet;

import android.app.Activity;
import android.content.Intent;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.impl.android.CodenameOneActivity;
import com.codename1.impl.android.IntentResultListener;
import com.codename1.io.Log;
import com.codename1.payment.PlatformPay;
import com.codename1.util.SuccessCallback;
import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.wallet.IsReadyToPayRequest;
import com.google.android.gms.wallet.PaymentData;
import com.google.android.gms.wallet.PaymentDataRequest;
import com.google.android.gms.wallet.PaymentsClient;
import com.google.android.gms.wallet.Wallet;
import com.google.android.gms.wallet.WalletConstants;

/// Google Pay behind `com.codename1.payment.PlatformPay`.
///
/// Compiled inside the generated application rather than into the port jar,
/// because it names `com.google.android.gms:play-services-wallet`, which
/// `PlatformFeatureCatalog` adds only for an application that referenced
/// `PlatformPay`. `AndroidGradleBuilder` deletes this package for every other
/// application, and splices the `setProvider` call for the ones that kept it.
public class GooglePayProvider implements PlatformPay.Provider {
    private static final int REQUEST_CODE = 0x7a12;

    private static PaymentsClient client(Activity activity, boolean test) {
        Wallet.WalletOptions options = new Wallet.WalletOptions.Builder()
                .setEnvironment(test ? WalletConstants.ENVIRONMENT_TEST : WalletConstants.ENVIRONMENT_PRODUCTION)
                .build();
        return Wallet.getPaymentsClient(activity, options);
    }

    @Override
    public void isReadyToPay(String googlePayJson, boolean test, final SuccessCallback<Boolean> callback) {
        Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            callback.onSucess(Boolean.FALSE);
            return;
        }
        try {
            client(activity, test).isReadyToPay(IsReadyToPayRequest.fromJson(googlePayJson))
                    .addOnCompleteListener(new OnCompleteListener<Boolean>() {
                        @Override
                        public void onComplete(Task<Boolean> task) {
                            boolean ok = task.isSuccessful() && Boolean.TRUE.equals(task.getResult());
                            callback.onSucess(Boolean.valueOf(ok));
                        }
                    });
        } catch (Throwable t) {
            Log.e(t);
            callback.onSucess(Boolean.FALSE);
        }
    }

    @Override
    public void requestPayment(final String googlePayJson, final boolean test, final SuccessCallback<String> callback) {
        final Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            callback.onSucess("error:No activity");
            return;
        }
        activity.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    client(activity, test).loadPaymentData(PaymentDataRequest.fromJson(googlePayJson))
                            .addOnCompleteListener(new OnCompleteListener<PaymentData>() {
                                @Override
                                public void onComplete(Task<PaymentData> task) {
                                    if (task.isSuccessful()) {
                                        deliver(task.getResult(), callback);
                                        return;
                                    }
                                    Exception e = task.getException();
                                    if (e instanceof ResolvableApiException) {
                                        resolve(activity, (ResolvableApiException) e, callback);
                                        return;
                                    }
                                    callback.onSucess("error:" + (e == null ? "Google Pay failed" : e.getMessage()));
                                }
                            });
                } catch (Throwable t) {
                    Log.e(t);
                    callback.onSucess("error:" + t.getMessage());
                }
            }
        });
    }

    private static void resolve(Activity activity, ResolvableApiException e, final SuccessCallback<String> callback) {
        if (activity instanceof CodenameOneActivity) {
            ((CodenameOneActivity) activity).setIntentResultListener(new IntentResultListener() {
                public void onActivityResult(int requestCode, int resultCode, Intent data) {
                    if (requestCode != REQUEST_CODE) {
                        return;
                    }
                    ((CodenameOneActivity) AndroidNativeUtil.getActivity()).restoreIntentResultListener();
                    if (resultCode == Activity.RESULT_OK && data != null) {
                        deliver(PaymentData.getFromIntent(data), callback);
                    } else if (resultCode == Activity.RESULT_CANCELED) {
                        callback.onSucess("cancel");
                    } else {
                        callback.onSucess("error:Google Pay result " + resultCode);
                    }
                }
            });
        }
        try {
            e.startResolutionForResult(activity, REQUEST_CODE);
        } catch (Throwable t) {
            Log.e(t);
            // no result will ever arrive for REQUEST_CODE, so hand the activity
            // its previous listener back instead of leaving ours installed
            if (activity instanceof CodenameOneActivity) {
                ((CodenameOneActivity) activity).restoreIntentResultListener();
            }
            callback.onSucess("error:" + t.getMessage());
        }
    }

    private static void deliver(PaymentData data, SuccessCallback<String> callback) {
        if (data == null) {
            callback.onSucess("error:No payment data");
            return;
        }
        callback.onSucess("ok:" + data.toJson());
    }
}
