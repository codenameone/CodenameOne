/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.webauthn;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.View;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.ui.AutofillHint;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/// Android implementation of [WebAuthnNative] and [RestoreCredentialsNative].
/// The ceremonies run through a [PasskeyBackend] over androidx.credentials'
/// CredentialManager, which the builder keeps (with the dependency) and
/// registers from the generated stub when the app references
/// `com.codename1.io.webauthn`. Without it every ceremony reports
/// `NOT_IMPLEMENTED` and [#isSupported()] answers false.
///
/// Every ceremony runs on a worker thread (the core spawns one), starts on the
/// UI thread and blocks until the backend reports.
public class WebAuthnNativeImpl implements WebAuthnConditionalNative, RestoreCredentialsNative {
    private static final int CREATE = 0;
    private static final int GET = 1;
    private static final int CREATE_RESTORE = 2;
    private static final int GET_RESTORE = 3;
    private static final int CLEAR_RESTORE = 4;

    /// Restore Credentials needs Android 9.
    private static final int RESTORE_MIN_SDK = 28;

    /// The marker that this installation created its restore key. It lives in
    /// the no-backup directory, so a restored installation has none and makes
    /// a key of its own, as Google's guide asks.
    private static final String MARKER = "cn1-restore-key-created";

    private static PasskeyBackend backend;

    /// Android 15: below it androidx keeps a pending request in a view tag
    /// and nothing ever offers it (CredentialManagerViewHandler checks 35).
    private static final int CONDITIONAL_MIN_SDK = 35;

    /// The conditional request a worker thread is blocked on, if any.
    private static final AtomicReference<Conditional> CONDITIONAL = new AtomicReference<Conditional>();

    // Guarded by CONDITIONAL_LOCK. WebAuthnClient numbers its conditional
    // requests in order; a cancellation names one. A cancel can reach here
    // before its request's worker does, and a delayed worker can arrive after
    // a newer request started -- both must answer null without installing.
    private static final Object CONDITIONAL_LOCK = new Object();
    private static int cancelledThrough;
    private static int newestStarted;

    // Main thread only: the in-place editor and the hint of the field it
    // edits, and which request is attached to which view right now.
    // A weak reference: the editor view belongs to the activity, which can be
    // destroyed while this class lives on.
    private static java.lang.ref.WeakReference<View> editorView;
    private static String editorHint;
    private static View attachedView;
    private static Conditional attachedRequest;

    private static final Runnable SYNC_EDITOR = new Runnable() {
        public void run() {
            syncEditor();
        }
    };

    private static final class Conditional implements PasskeyBackend.Result {
        final String optionsJson;
        final int id;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicReference<String> json = new AtomicReference<String>();
        final AtomicReference<WebAuthnException> error = new AtomicReference<WebAuthnException>();

        Conditional(int id, String optionsJson) {
            this.id = id;
            this.optionsJson = optionsJson;
        }

        public void success(String result) {
            if (done.compareAndSet(false, true)) {
                json.set(result);
                latch.countDown();
            }
        }

        public void failure(WebAuthnException err) {
            if (done.compareAndSet(false, true)) {
                error.set(err);
                latch.countDown();
            }
        }
    }

    public static void init() {
        WebAuthnClient.setProvider(new WebAuthnNativeImpl());
    }

    /// Installs the androidx.credentials backend. Called by the generated stub.
    ///
    /// #### Parameters
    ///
    /// - `b`: the backend, or null for none
    public static void setBackend(PasskeyBackend b) {
        backend = b;
    }

    public boolean isSupported() {
        return AndroidNativeUtil.getActivity() != null && backend != null;
    }

    public String createPasskey(String optionsJson) throws WebAuthnException {
        return runCredentialFlow(optionsJson, CREATE, false);
    }

    public String getPasskey(String optionsJson) throws WebAuthnException {
        return runCredentialFlow(optionsJson, GET, false);
    }

    public boolean isConditionalSupported() {
        return Build.VERSION.SDK_INT >= CONDITIONAL_MIN_SDK && isSupported();
    }

    public String getPasskeyConditional(int requestId, String requestOptionsJson) throws WebAuthnException {
        final Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null || backend == null || Build.VERSION.SDK_INT < CONDITIONAL_MIN_SDK) {
            throw new WebAuthnException(WebAuthnException.NOT_SUPPORTED,
                    "Conditional passkey requests need Android 15 and androidx.credentials");
        }
        if (requestOptionsJson == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "requestOptionsJson must not be null");
        }
        Conditional c = new Conditional(requestId, requestOptionsJson);
        Conditional previous;
        synchronized (CONDITIONAL_LOCK) {
            if (requestId <= cancelledThrough || requestId < newestStarted) {
                return null;
            }
            newestStarted = requestId;
            previous = CONDITIONAL.getAndSet(c);
        }
        if (previous != null) {
            // One conditional request at a time, as in a browser: a new one
            // replaces the old, whose caller sees a cancellation.
            previous.success(null);
        }
        activity.runOnUiThread(SYNC_EDITOR);
        try {
            // No timeout: a conditional request waits for as long as the
            // sign-in screen is up, and cancelConditional() ends it.
            c.latch.await();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            c.failure(new WebAuthnException(WebAuthnException.ABORTED,
                    "Conditional passkey request interrupted", ie));
        } finally {
            CONDITIONAL.compareAndSet(c, null);
            activity.runOnUiThread(SYNC_EDITOR);
        }
        if (c.error.get() != null) {
            throw c.error.get();
        }
        return c.json.get();
    }

    public void cancelConditional(int requestId) {
        Conditional c;
        synchronized (CONDITIONAL_LOCK) {
            if (requestId > cancelledThrough) {
                cancelledThrough = requestId;
            }
            c = CONDITIONAL.get();
            if (c == null || c.id != requestId) {
                // Not installed yet (it will see cancelledThrough), or
                // already replaced by a newer request this must not end.
                return;
            }
            CONDITIONAL.set(null);
        }
        // The waiting thread detaches the request from the view.
        c.success(null);
    }

    /// Called on the main thread by the in-place editor whenever it opens on a
    /// field: a field whose hint carries `webauthn` gets the pending
    /// conditional request, and any other field loses it.
    public static void editorOpened(View view, String autofillHint) {
        editorView = view == null ? null : new java.lang.ref.WeakReference<View>(view);
        editorHint = autofillHint;
        syncEditor();
    }

    /// Main thread only. Makes the attached request match the current editor
    /// and the pending conditional request.
    private static void syncEditor() {
        PasskeyBackend b = backend;
        if (b == null) {
            return;
        }
        Conditional c = CONDITIONAL.get();
        if (c != null && c.done.get()) {
            c = null;
        }
        View editor = editorView == null ? null : editorView.get();
        View target = c != null && editor != null && AutofillHint.hasPasskeys(editorHint)
                ? editor : null;
        if (target == attachedView && c == attachedRequest) {
            return;
        }
        if (attachedView != null) {
            b.detachPending(attachedView);
        }
        attachedView = target;
        attachedRequest = target == null ? null : c;
        if (target != null) {
            try {
                b.attachPending(target, c.optionsJson, c);
            } catch (RuntimeException t) {
                // androidx rejects malformed options here, on the main
                // thread; the waiting worker gets the error instead, as the
                // modal path does in runCredentialFlow.
                try {
                    b.detachPending(target);
                } catch (RuntimeException ignored) {
                    // nothing was attached
                }
                attachedView = null;
                attachedRequest = null;
                c.failure(new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                        "Conditional passkey request rejected: " + t.getMessage(), t));
            }
        }
    }

    public boolean isRestoreSupported() {
        return Build.VERSION.SDK_INT >= RESTORE_MIN_SDK && isSupported();
    }

    public String createRestoreKey(String optionsJson, boolean cloudBackup)
            throws WebAuthnException {
        return runCredentialFlow(optionsJson, CREATE_RESTORE, cloudBackup);
    }

    public String getRestoreKey(String optionsJson) throws WebAuthnException {
        return runCredentialFlow(optionsJson, GET_RESTORE, false);
    }

    public void clearRestoreKey() throws WebAuthnException {
        runCredentialFlow("", CLEAR_RESTORE, false);
    }

    public boolean isRestoreKeyRecorded() {
        File f = marker();
        return f != null && f.exists();
    }

    public void setRestoreKeyRecorded(boolean recorded) {
        File f = marker();
        if (f == null) {
            return;
        }
        try {
            if (recorded) {
                if (!f.exists() && !f.createNewFile()) {
                    com.codename1.io.Log.p("Could not record the restore key marker");
                }
            } else if (f.exists() && !f.delete()) {
                com.codename1.io.Log.p("Could not delete the restore key marker");
            }
        } catch (IOException e) {
            com.codename1.io.Log.e(e);
        }
    }

    private static File marker() {
        Context ctx = AndroidNativeUtil.getContext();
        if (ctx == null || Build.VERSION.SDK_INT < RESTORE_MIN_SDK) {
            return null;
        }
        return new File(ctx.getNoBackupFilesDir(), MARKER);
    }

    private static String runCredentialFlow(final String optionsJson, final int kind,
                                            final boolean cloudBackup)
            throws WebAuthnException {
        final Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            throw new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "No Activity available");
        }
        final PasskeyBackend b = backend;
        if (b == null) {
            throw new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "androidx.credentials is not bundled with this build");
        }
        if (optionsJson == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "optionsJson must not be null");
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> resultRef = new AtomicReference<String>();
        final AtomicReference<WebAuthnException> errorRef = new AtomicReference<WebAuthnException>();
        final PasskeyBackend.Result result = new PasskeyBackend.Result() {
            public void success(String json) {
                resultRef.set(json);
                latch.countDown();
            }

            public void failure(WebAuthnException err) {
                errorRef.set(err);
                latch.countDown();
            }
        };
        // We are on a worker (the core spawns a Thread), so blocking on the
        // latch is safe; the ceremony starts on the UI thread.
        activity.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    switch (kind) {
                        case CREATE:
                            b.create(activity, optionsJson, result);
                            break;
                        case GET:
                            b.get(activity, optionsJson, result);
                            break;
                        case CREATE_RESTORE:
                            b.createRestore(activity, optionsJson, cloudBackup, result);
                            break;
                        case GET_RESTORE:
                            b.getRestore(activity, optionsJson, result);
                            break;
                        default:
                            b.clearRestore(activity, result);
                            break;
                    }
                } catch (RuntimeException t) {
                    result.failure(new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                            "Native credential flow failed: " + t.getMessage(), t));
                }
            }
        });
        try {
            // Credential Manager may never call back when the activity is
            // destroyed mid-ceremony; do not hold the operation thread forever.
            if (!latch.await(2, java.util.concurrent.TimeUnit.MINUTES)) {
                throw new WebAuthnException(WebAuthnException.ABORTED,
                        "Credential ceremony timed out");
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new WebAuthnException(WebAuthnException.ABORTED,
                    "Credential ceremony interrupted", ie);
        }
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
        return resultRef.get();
    }
}
