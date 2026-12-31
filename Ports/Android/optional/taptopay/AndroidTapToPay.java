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
package com.codename1.impl.android.taptopay;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import com.codename1.impl.android.AndroidImplementation;
import com.codename1.payment.terminal.tap.TapToPayCallbacks;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.stripe.stripeterminal.Terminal;
import com.stripe.stripeterminal.TerminalApplicationDelegate;
import com.stripe.stripeterminal.external.callable.Callback;
import com.stripe.stripeterminal.external.callable.Cancelable;
import com.stripe.stripeterminal.external.callable.ConnectionTokenCallback;
import com.stripe.stripeterminal.external.callable.ConnectionTokenProvider;
import com.stripe.stripeterminal.external.callable.DiscoveryListener;
import com.stripe.stripeterminal.external.callable.PaymentIntentCallback;
import com.stripe.stripeterminal.external.callable.ReaderCallback;
import com.stripe.stripeterminal.external.callable.TerminalListener;
import com.stripe.stripeterminal.external.models.ConnectionConfiguration;
import com.stripe.stripeterminal.external.models.DiscoveryConfiguration;
import com.stripe.stripeterminal.external.models.LocaleConfig;
import com.stripe.stripeterminal.external.models.PaymentIntent;
import com.stripe.stripeterminal.external.models.PaymentIntentStatus;
import com.stripe.stripeterminal.external.models.Reader;
import com.stripe.stripeterminal.external.models.TapUseCase;
import com.stripe.stripeterminal.external.models.TerminalErrorCode;
import com.stripe.stripeterminal.external.models.TerminalException;
import com.stripe.stripeterminal.log.LogLevel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Tap to Pay on Android, over the Stripe Terminal SDK
/// (`com.stripe:stripeterminal-taptopay`).
///
/// Loaded by name from `AndroidImplementation.getTapToPayBridge()`.
///
/// This file is NOT in the port's source tree. `Ports/Android/src` carries a
/// stub of the same name that names nothing of Stripe, so the port sources
/// compile in every generated project whatever the builder decided. The
/// builder copies this file over the stub only for an app that referenced
/// `com.codename1.payment.terminal.tap` -- the same decision that adds the
/// Stripe Terminal SDK to the Gradle project. A builder older than this file
/// leaves the stub, and Tap to Pay reports unsupported instead of breaking
/// the build.
///
/// Every SDK call and every field is confined to the main thread, through
/// [#main]: the SDK answers on threads of its own, and one thread owning the
/// state is what lets it go without locks. Answers to Java go through
/// [TapToPayCallbacks], which moves to the EDT itself.
///
/// The SDK runs the card read in a separate process (`:stripetaptopay`,
/// declared by its own manifest). That process starts the app's
/// `Application` class, which for a Codename One app is the platform's own
/// and does nothing, so no `TapToPay.isInTapToPayProcess()` guard is needed.
public class AndroidTapToPay implements TapToPayBridge {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Map<Integer, ConnectionTokenCallback> tokenCallbacks =
            new HashMap<Integer, ConnectionTokenCallback>();
    private int nextTokenId = 1;

    private int activeRequest = -1;
    private Cancelable collecting;
    private Cancelable discovering;
    private boolean cancelRequested;
    private boolean connecting;

    public AndroidTapToPay(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public boolean isDeviceSupported() {
        if (Build.VERSION.SDK_INT < 26) {
            return false;
        }
        if (!context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC)) {
            return false;
        }
        return NfcAdapter.getDefaultAdapter(context) != null;
    }

    @Override
    public void collect(final int requestId, final String clientSecret, long amount,
            String currency, final String locationId, final String merchantDisplayName,
            final boolean simulated) {
        // Asked on the calling thread (the EDT): checkForPermission prompts
        // through the port's usual flow and blocks until the user answers.
        // Stripe refuses to connect a Tap to Pay reader without location.
        if (!AndroidImplementation.checkForPermission("android.permission.ACCESS_FINE_LOCATION",
                "Location is required to accept card payments")) {
            TapToPayCallbacks.deliverResult(requestId, TapToPayCallbacks.STATUS_ERROR, null,
                    "Location permission denied");
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (activeRequest >= 0) {
                    TapToPayCallbacks.deliverResult(requestId, TapToPayCallbacks.STATUS_ERROR, null,
                            "A Tap to Pay payment is already in progress");
                    return;
                }
                activeRequest = requestId; // NOPMD LateCallback - one payment at a time, asked above
                cancelRequested = false;
                try {
                    ensureInitialized();
                } catch (Throwable t) {
                    finishError(requestId, "Stripe Terminal could not start: " + t.getMessage());
                    return;
                }
                Reader connected = Terminal.getInstance().getConnectedReader();
                if (connected != null) {
                    retrieve(requestId, clientSecret);
                } else {
                    discoverAndConnect(requestId, clientSecret, locationId, merchantDisplayName, simulated);
                }
            }
        });
    }

    private void ensureInitialized() throws TerminalException {
        if (Terminal.isInitialized()) {
            return;
        }
        if (context instanceof Application) {
            TerminalApplicationDelegate.onCreate((Application) context);
        }
        Terminal.init(context, LogLevel.WARNING, new ConnectionTokenProvider() {
            @Override
            public void fetchConnectionToken(final ConnectionTokenCallback callback) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        int id = nextTokenId++;
                        tokenCallbacks.put(Integer.valueOf(id), callback);
                        TapToPayCallbacks.fetchConnectionToken(id);
                    }
                });
            }
        }, new TerminalListener() {
        }, null, LocaleConfig.CardLanguagePreferenceIfAvailable.INSTANCE);
    }

    @Override
    public void connectionTokenReady(final int tokenRequestId, final String token, final String error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                ConnectionTokenCallback cb = tokenCallbacks.remove(Integer.valueOf(tokenRequestId));
                if (cb == null) {
                    return;
                }
                if (token != null) {
                    cb.onSuccess(token);
                } else {
                    cb.onFailure(new com.stripe.stripeterminal.external.models.ConnectionTokenException(
                            error == null ? "No connection token" : error));
                }
            }
        });
    }

    private void discoverAndConnect(final int requestId, final String clientSecret,
            final String locationId, final String merchantDisplayName, boolean simulated) {
        connecting = false;
        discovering = Terminal.getInstance().discoverReaders(
                new DiscoveryConfiguration.TapToPayDiscoveryConfiguration(simulated),
                new DiscoveryListener() {
                    @Override
                    public void onUpdateDiscoveredReaders(final List<Reader> readers) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (connecting || readers == null || readers.isEmpty()
                                        || activeRequest != requestId) {
                                    return;
                                }
                                connecting = true;
                                connect(requestId, readers.get(0), clientSecret, locationId,
                                        merchantDisplayName);
                            }
                        });
                    }
                },
                new Callback() {
                    @Override
                    public void onSuccess() {
                        // Discovery ends once a reader is connected.
                    }

                    @Override
                    public void onFailure(final TerminalException e) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!connecting && activeRequest == requestId) {
                                    finishError(requestId, describe(e));
                                }
                            }
                        });
                    }
                });
    }

    private void connect(final int requestId, Reader reader, final String clientSecret,
            String locationId, String merchantDisplayName) {
        ConnectionConfiguration.TapToPayConnectionConfiguration config =
                new ConnectionConfiguration.TapToPayConnectionConfiguration(
                        new TapUseCase.Pay(locationId), true, null, merchantDisplayName);
        Terminal.getInstance().connectReader(reader, config, new ReaderCallback() {
            @Override
            public void onSuccess(Reader connected) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        retrieve(requestId, clientSecret);
                    }
                });
            }

            @Override
            public void onFailure(final TerminalException e) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        connecting = false;
                        finishError(requestId, describe(e));
                    }
                });
            }
        });
    }

    private void retrieve(final int requestId, String clientSecret) {
        if (cancelRequested) {
            finish(requestId, TapToPayCallbacks.STATUS_CANCELED, null, null);
            return;
        }
        Terminal.getInstance().retrievePaymentIntent(clientSecret, new IntentStep(requestId, false) {
            @Override
            void next(PaymentIntent intent) {
                collectMethod(requestId, intent);
            }
        });
    }

    private void collectMethod(final int requestId, PaymentIntent intent) {
        if (cancelRequested) {
            finish(requestId, TapToPayCallbacks.STATUS_CANCELED, intent.getId(), null);
            return;
        }
        collecting = Terminal.getInstance().collectPaymentMethod(intent, new IntentStep(requestId, true) {
            @Override
            void next(PaymentIntent collected) {
                collecting = null;
                confirm(requestId, collected);
            }
        });
    }

    private void confirm(final int requestId, PaymentIntent intent) {
        Terminal.getInstance().confirmPaymentIntent(intent, new IntentStep(requestId, true, true) {
            @Override
            void next(PaymentIntent confirmed) {
                PaymentIntentStatus s = confirmed.getStatus();
                if (s == PaymentIntentStatus.SUCCEEDED || s == PaymentIntentStatus.REQUIRES_CAPTURE) {
                    finish(requestId, TapToPayCallbacks.STATUS_APPROVED, confirmed.getId(), null);
                } else {
                    finish(requestId, TapToPayCallbacks.STATUS_FAILED, confirmed.getId(),
                            "PaymentIntent status " + s);
                }
            }
        });
    }

    @Override
    public void cancel(final int requestId) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (activeRequest != requestId) {
                    return;
                }
                cancelRequested = true;
                if (!connecting && discovering != null && !discovering.isCompleted()) {
                    // No reader yet: nothing is charged, end it now. The
                    // discovery is stopped by finish().
                    finish(requestId, TapToPayCallbacks.STATUS_CANCELED, null, null);
                    return;
                }
                if (collecting != null && !collecting.isCompleted()) {
                    collecting.cancel(new Callback() {
                        @Override
                        public void onSuccess() {
                            // collectPaymentMethod answers CANCELED.
                        }

                        @Override
                        public void onFailure(TerminalException e) {
                            // Too late: the card was read; the payment goes on.
                        }
                    });
                }
            }
        });
    }

    private void finish(int requestId, int status, String transactionId, String message) {
        if (activeRequest != requestId) {
            return;
        }
        activeRequest = -1;
        collecting = null;
        if (discovering != null && !discovering.isCompleted()) {
            // A discovery left running makes the next one fail.
            discovering.cancel(new Callback() {
                @Override
                public void onSuccess() {
                }

                @Override
                public void onFailure(TerminalException e) {
                }
            });
        }
        discovering = null;
        TapToPayCallbacks.deliverResult(requestId, status, transactionId, message);
    }

    private void finishError(int requestId, String message) {
        finish(requestId, TapToPayCallbacks.STATUS_ERROR, null, message);
    }

    private static String describe(TerminalException e) {
        if (e == null) {
            return "Stripe Terminal failed";
        }
        return e.getErrorCode() + ": " + e.getErrorMessage();
    }

    /// A PaymentIntent step: success continues, failure ends the payment
    /// with the status the error code means. Before a card was asked for
    /// (`afterCollect` false), a failure is an error, not a declined card.
    private abstract class IntentStep implements PaymentIntentCallback {
        private final int requestId;
        private final boolean afterCollect;
        private final boolean confirming;

        IntentStep(int requestId, boolean afterCollect) {
            this(requestId, afterCollect, false);
        }

        IntentStep(int requestId, boolean afterCollect, boolean confirming) {
            this.requestId = requestId;
            this.afterCollect = afterCollect;
            this.confirming = confirming;
        }

        abstract void next(PaymentIntent intent);

        @Override
        public void onSuccess(final PaymentIntent intent) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (activeRequest == requestId) {
                        next(intent);
                    }
                }
            });
        }

        @Override
        public void onFailure(final TerminalException e) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    TerminalErrorCode code = e == null ? null : e.getErrorCode();
                    PaymentIntent pi = e == null ? null : e.getPaymentIntent();
                    String id = pi == null ? null : pi.getId();
                    int status;
                    if (code == TerminalErrorCode.CANCELED || code == TerminalErrorCode.CANCELED_BY_READER) {
                        status = TapToPayCallbacks.STATUS_CANCELED;
                    } else if (code == TerminalErrorCode.DECLINED_BY_STRIPE_API
                            || code == TerminalErrorCode.DECLINED_BY_READER) {
                        status = TapToPayCallbacks.STATUS_DECLINED;
                    } else if (confirming) {
                        // Stripe: a confirm that fails for any other reason
                        // (network, timeout) may still have charged the
                        // card. Not FAILED, which invites a second charge.
                        finish(requestId, TapToPayCallbacks.STATUS_UNKNOWN, id,
                                "The payment's outcome is unknown; check PaymentIntent "
                                + id + " before charging again (" + describe(e) + ")");
                        return;
                    } else if (afterCollect) {
                        status = TapToPayCallbacks.STATUS_FAILED;
                    } else {
                        status = TapToPayCallbacks.STATUS_ERROR;
                    }
                    finish(requestId, status, id, describe(e));
                }
            });
        }
    }
}
