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
package com.codename1.impl.android.credentials;

import android.app.Activity;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.CreateCredentialResponse;
import androidx.credentials.CreatePublicKeyCredentialRequest;
import androidx.credentials.CreatePublicKeyCredentialResponse;
import androidx.credentials.CreateRestoreCredentialRequest;
import androidx.credentials.CreateRestoreCredentialResponse;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.GetPublicKeyCredentialOption;
import androidx.credentials.GetRestoreCredentialOption;
import androidx.credentials.PublicKeyCredential;
import androidx.credentials.RestoreCredential;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.CreateCredentialException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException;
import com.codename1.io.webauthn.PasskeyBackend;
import com.codename1.io.webauthn.WebAuthnException;
import java.util.concurrent.Executor;

/// [PasskeyBackend] over androidx.credentials' CredentialManager, called
/// directly so R8 can shrink and obfuscate it. Kept by the builder only for an
/// app that uses `com.codename1.io.webauthn`.
public final class CredentialManagerPasskeys implements PasskeyBackend {

    private static final Executor INLINE = new Executor() {
        public void execute(Runnable r) {
            r.run();
        }
    };

    public void create(Activity activity, String optionsJson, final Result result) {
        CredentialManager.create(activity).createCredentialAsync(activity,
                new CreatePublicKeyCredentialRequest(optionsJson), null, INLINE,
                new CredentialManagerCallback<CreateCredentialResponse, CreateCredentialException>() {
                    public void onResult(CreateCredentialResponse response) {
                        if (response instanceof CreatePublicKeyCredentialResponse) {
                            result.success(((CreatePublicKeyCredentialResponse) response)
                                    .getRegistrationResponseJson());
                        } else {
                            result.failure(new WebAuthnException(WebAuthnException.INVALID_RESPONSE,
                                    "Unexpected CreateCredentialResponse type"));
                        }
                    }

                    public void onError(CreateCredentialException err) {
                        result.failure(map(err.getType(), err));
                    }
                });
    }

    public void get(Activity activity, String optionsJson, final Result result) {
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(new GetPublicKeyCredentialOption(optionsJson)).build();
        CredentialManager.create(activity).getCredentialAsync(activity, request, null, INLINE,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    public void onResult(GetCredentialResponse response) {
                        Credential credential = response.getCredential();
                        if (credential instanceof PublicKeyCredential) {
                            result.success(((PublicKeyCredential) credential).getAuthenticationResponseJson());
                        } else {
                            result.failure(new WebAuthnException(WebAuthnException.INVALID_RESPONSE,
                                    "Unexpected Credential type"));
                        }
                    }

                    public void onError(GetCredentialException err) {
                        result.failure(map(err.getType(), err));
                    }
                });
    }

    public void createRestore(final Activity activity, final String optionsJson,
                              boolean cloudBackup, final Result result) {
        CredentialManager.create(activity).createCredentialAsync(activity,
                new CreateRestoreCredentialRequest(optionsJson, cloudBackup), null, INLINE,
                new CredentialManagerCallback<CreateCredentialResponse, CreateCredentialException>() {
                    public void onResult(CreateCredentialResponse response) {
                        if (response instanceof CreateRestoreCredentialResponse) {
                            result.success(((CreateRestoreCredentialResponse) response)
                                    .getResponseJson());
                        } else {
                            result.failure(new WebAuthnException(WebAuthnException.INVALID_RESPONSE,
                                    "Unexpected CreateCredentialResponse type"));
                        }
                    }

                    public void onError(CreateCredentialException err) {
                        // No end-to-end encrypted backup on this device: Google's
                        // guide is to fall back to a key that travels by
                        // device-to-device transfer alone.
                        if (err instanceof E2eeUnavailableException) {
                            createRestore(activity, optionsJson, false, result);
                            return;
                        }
                        result.failure(map(err.getType(), err));
                    }
                });
    }

    public void getRestore(Activity activity, String optionsJson, final Result result) {
        // A restore option must be the only option of its request.
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(new GetRestoreCredentialOption(optionsJson)).build();
        CredentialManager.create(activity).getCredentialAsync(activity, request, null, INLINE,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    public void onResult(GetCredentialResponse response) {
                        Credential credential = response.getCredential();
                        if (credential instanceof RestoreCredential) {
                            result.success(((RestoreCredential) credential)
                                    .getAuthenticationResponseJson());
                        } else {
                            result.failure(new WebAuthnException(WebAuthnException.INVALID_RESPONSE,
                                    "Unexpected Credential type"));
                        }
                    }

                    public void onError(GetCredentialException err) {
                        if (err instanceof NoCredentialException) {
                            // The ordinary first launch: nothing was restored.
                            result.success(null);
                            return;
                        }
                        result.failure(map(err.getType(), err));
                    }
                });
    }

    public void clearRestore(final Activity activity, final Result result) {
        // Google's guide clears twice: the app's ordinary credential state,
        // then the restore key itself.
        final CredentialManager manager = CredentialManager.create(activity);
        manager.clearCredentialStateAsync(new ClearCredentialStateRequest(), null, INLINE,
                new CredentialManagerCallback<Void, ClearCredentialException>() {
                    public void onResult(Void ignored) {
                        clearRestoreKey(manager, result);
                    }

                    public void onError(ClearCredentialException err) {
                        clearRestoreKey(manager, result);
                    }
                });
    }

    private static void clearRestoreKey(CredentialManager manager, final Result result) {
        manager.clearCredentialStateAsync(new ClearCredentialStateRequest(
                        ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL), null, INLINE,
                new CredentialManagerCallback<Void, ClearCredentialException>() {
                    public void onResult(Void ignored) {
                        result.success(null);
                    }

                    public void onError(ClearCredentialException err) {
                        result.failure(map(err.getType(), err));
                    }
                });
    }

    /// Maps a credential failure to a WebAuthn error code by its type string. The
    /// type is a constant the platform defines, so it survives R8; the exception's
    /// class name, which the reflective reader this replaced matched on, does not.
    static WebAuthnException map(String type, Throwable err) {
        String t = type == null ? "" : type;
        String code;
        if (t.contains("USER_CANCELED") || t.contains("INTERRUPTED") || t.contains("NO_CREDENTIAL")
                || t.contains("NOT_ALLOWED_ERROR")) {
            code = WebAuthnException.NOT_ALLOWED;
        } else if (t.contains("PROVIDER_CONFIGURATION") || t.contains("UNSUPPORTED")
                || t.contains("NOT_SUPPORTED")) {
            code = WebAuthnException.NOT_SUPPORTED;
        } else if (t.contains("DOM_EXCEPTION")) {
            // Every other DOM error (security, invalid state, constraint, abort) was
            // SECURITY_ERROR before this mapping moved off class names; kept so.
            code = WebAuthnException.SECURITY_ERROR;
        } else {
            code = WebAuthnException.TRANSPORT_ERROR;
        }
        String message = err.getMessage();
        return new WebAuthnException(code, message != null ? message : t, err);
    }
}
