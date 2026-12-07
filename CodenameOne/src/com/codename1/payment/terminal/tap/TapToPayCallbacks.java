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
package com.codename1.payment.terminal.tap;

import com.codename1.io.Log;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/// The entry points a port's [TapToPayBridge] calls back into. Not for
/// applications.
///
/// Every method may be called from any thread; each moves to the EDT before
/// touching state. On iOS these are reached from native code by their C
/// names, which is also what keeps them in a translated build.
public final class TapToPayCallbacks {
    /// The card was charged.
    public static final int STATUS_APPROVED = 0;
    /// The card was declined.
    public static final int STATUS_DECLINED = 1;
    /// The payment was canceled.
    public static final int STATUS_CANCELED = 2;
    /// The reader reported an error that is not a decline.
    public static final int STATUS_FAILED = 3;
    /// The payment could not be attempted (SDK setup, connection, the
    /// PaymentIntent could not be retrieved); completes the request with an
    /// error rather than a result.
    public static final int STATUS_ERROR = 4;
    /// The card may have been charged and the SDK could not say: completes
    /// the request with a [TerminalOutcomeUnknownException] carrying the
    /// transaction ID.
    public static final int STATUS_UNKNOWN = 5;

    private static final Map<Integer, Pending> PENDING = new HashMap<Integer, Pending>();
    private static TapToPay tokenOwner;
    private static int nextId = 1;

    private TapToPayCallbacks() {
    }

    static int register(TapToPay owner, AsyncResource<TerminalResult> out, String reference) {
        int id = nextId++;
        PENDING.put(Integer.valueOf(id), new Pending(owner, out, reference));
        tokenOwner = owner;
        return id;
    }

    static boolean hasPending() {
        return !PENDING.isEmpty();
    }

    /// The SDK needs a connection token. Asks the [ConnectionTokenProvider]
    /// of the most recent payment and answers with
    /// [TapToPayBridge#connectionTokenReady(int, String, String)].
    ///
    /// #### Parameters
    ///
    /// - `tokenRequestId`: the port's ID for this request, echoed back
    public static void fetchConnectionToken(final int tokenRequestId) {
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                final TapToPayBridge bridge = Display.getInstance().getTapToPayBridge();
                if (bridge == null) {
                    return;
                }
                TapToPay owner = tokenOwner;
                if (owner == null) {
                    bridge.connectionTokenReady(tokenRequestId, null,
                            "No TapToPay instance has started a payment");
                    return;
                }
                AsyncResource<String> token;
                try {
                    token = owner.getTokens().fetchConnectionToken();
                } catch (RuntimeException e) {
                    Log.e(e);
                    bridge.connectionTokenReady(tokenRequestId, null, String.valueOf(e.getMessage()));
                    return;
                }
                if (token == null) {
                    bridge.connectionTokenReady(tokenRequestId, null,
                            "The ConnectionTokenProvider returned null");
                    return;
                }
                token.ready(new SuccessCallback<String>() {
                    @Override
                    public void onSucess(String value) {
                        if (value == null || value.length() == 0) {
                            bridge.connectionTokenReady(tokenRequestId, null,
                                    "The ConnectionTokenProvider supplied an empty token");
                        } else {
                            bridge.connectionTokenReady(tokenRequestId, value, null);
                        }
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable value) {
                        bridge.connectionTokenReady(tokenRequestId, null,
                                value == null ? "Connection token failed" : String.valueOf(value.getMessage()));
                    }
                });
            }
        });
    }

    /// The outcome of [TapToPayBridge#collect].
    ///
    /// #### Parameters
    ///
    /// - `requestId`: the request's ID
    ///
    /// - `status`: one of the `STATUS_` constants
    ///
    /// - `transactionId`: the PaymentIntent ID, or null
    ///
    /// - `message`: the SDK's explanation, or null
    public static void deliverResult(final int requestId, final int status,
            final String transactionId, final String message) {
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                Pending p = PENDING.remove(Integer.valueOf(requestId));
                if (p == null) {
                    return;
                }
                p.owner.requestFinished(requestId);
                TerminalResult.Status s;
                switch (status) {
                    case STATUS_APPROVED:
                        s = TerminalResult.Status.APPROVED;
                        break;
                    case STATUS_DECLINED:
                        s = TerminalResult.Status.DECLINED;
                        break;
                    case STATUS_CANCELED:
                        s = TerminalResult.Status.CANCELED;
                        break;
                    case STATUS_FAILED:
                        s = TerminalResult.Status.FAILED;
                        break;
                    case STATUS_UNKNOWN:
                        p.out.error(new TerminalOutcomeUnknownException(
                                message == null ? "The payment's outcome is unknown" : message, transactionId));
                        return;
                    case STATUS_ERROR:
                        p.out.error(new IOException(message == null ? "Tap to Pay failed" : message));
                        return;
                    default:
                        // A status this version does not know may be an approval.
                        p.out.error(new TerminalOutcomeUnknownException("Tap to Pay answered status " + status
                                + (message == null ? "" : ": " + message), transactionId));
                        return;
                }
                p.out.complete(new TerminalResult.Builder(s).transactionId(transactionId).message(message)
                        .reference(p.reference).build());
            }
        });
    }

    private static final class Pending {
        final TapToPay owner;
        final AsyncResource<TerminalResult> out;
        final String reference;

        Pending(TapToPay owner, AsyncResource<TerminalResult> out, String reference) {
            this.owner = owner;
            this.out = out;
            this.reference = reference;
        }
    }
}
