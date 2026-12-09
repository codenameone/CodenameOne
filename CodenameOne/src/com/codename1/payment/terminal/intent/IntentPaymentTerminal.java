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
package com.codename1.payment.terminal.intent;

import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalFactory;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.pos.spi.PosBridge;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/// Takes a payment by handing it to another Android application -- the payment app of a
/// smart-POS terminal or an acquirer's app -- with an intent, and reads the outcome from
/// the extras of the activity's result. Every name involved is configurable, since each
/// payment app documents its own: the action, the package, the request extras and the
/// result extras.
///
/// The outcome is read from the result extra (`resultKey`): a value in the approved list is
/// [TerminalResult.Status#APPROVED], in the declined list
/// [TerminalResult.Status#DECLINED], in the canceled list
/// [TerminalResult.Status#CANCELED]. Once the other application started, anything else --
/// no result extra at all (even with `RESULT_CANCELED`, which a crash or the back button
/// also produce) or a value in none of the lists -- fails with
/// [TerminalOutcomeUnknownException]: the other application may have charged the card,
/// so the sale must be looked up in that application rather than retried. Only when the
/// activity could not be started at all is the result
/// [TerminalResult.Status#FAILED].
///
/// Supported where the platform can launch activities (Android); elsewhere
/// [#isSupported()] is false and [#collect(TerminalPaymentRequest)] fails.
///
/// ```java
/// IntentPaymentTerminal terminal = new IntentPaymentTerminal("com.example.pay.SALE",
///         "com.example.pay");
/// terminal.setAmountKey("AMOUNT");
/// terminal.setResultKey("STATUS");
/// terminal.collect(new TerminalPaymentRequest(1250, "EUR"))
///         .ready(r -> System.out.println(r.getStatus()))
///         .except(err -> System.out.println("Check the payment app: " + err));
/// ```
public class IntentPaymentTerminal extends PaymentTerminal {
    /// Android's `Activity.RESULT_CANCELED`.
    public static final int RESULT_CANCELED = 0;

    private final PosBridge bridge;
    private final String action;
    private final String packageName;
    private String amountKey = "amount";
    private String currencyKey = "currency";
    private String referenceKey = "reference";
    private boolean amountAsString;
    private String resultKey = "result";
    private String approvedValues = "APPROVED";
    private String declinedValues = "DECLINED";
    private String canceledValues = "CANCELED";
    private String transactionIdKey = "transactionId";
    private String messageKey = "message";
    private final AtomicBoolean busy = new AtomicBoolean();

    /// Uses the platform's bridge.
    ///
    /// #### Parameters
    ///
    /// - `action`: the intent action the payment app handles
    ///
    /// - `packageName`: the payment app's package, or null to let the platform choose
    public IntentPaymentTerminal(String action, String packageName) {
        this(Display.getInstance().getPosBridge(), action, packageName);
    }

    /// Uses the given bridge, for tests and custom ports.
    ///
    /// #### Parameters
    ///
    /// - `bridge`: the bridge, or null for none
    ///
    /// - `action`: the intent action the payment app handles
    ///
    /// - `packageName`: the payment app's package, or null to let the platform choose
    public IntentPaymentTerminal(PosBridge bridge, String action, String packageName) {
        this.bridge = bridge;
        this.action = action;
        this.packageName = packageName;
    }

    /// Answers whether this platform can launch the payment app.
    ///
    /// #### Returns
    ///
    /// true on Android
    public boolean isSupported() {
        return bridge != null;
    }

    /// Sets the request extra holding the amount in minor units (default "amount").
    ///
    /// #### Parameters
    ///
    /// - `amountKey`: the extra's key
    public void setAmountKey(String amountKey) {
        this.amountKey = amountKey;
    }

    /// Sets the request extra holding the ISO currency code (default "currency"); null omits it.
    ///
    /// #### Parameters
    ///
    /// - `currencyKey`: the extra's key
    public void setCurrencyKey(String currencyKey) {
        this.currencyKey = currencyKey;
    }

    /// Sets the request extra holding the request's reference (default "reference"); null omits it.
    ///
    /// #### Parameters
    ///
    /// - `referenceKey`: the extra's key
    public void setReferenceKey(String referenceKey) {
        this.referenceKey = referenceKey;
    }

    /// Sends the amount as a string extra instead of a long.
    ///
    /// #### Parameters
    ///
    /// - `amountAsString`: true for a string
    public void setAmountAsString(boolean amountAsString) {
        this.amountAsString = amountAsString;
    }

    /// Sets the result extra holding the outcome (default "result").
    ///
    /// #### Parameters
    ///
    /// - `resultKey`: the extra's key
    public void setResultKey(String resultKey) {
        this.resultKey = resultKey;
    }

    /// Sets the outcome values meaning approved, comma separated, compared ignoring case
    /// (default "APPROVED").
    ///
    /// #### Parameters
    ///
    /// - `approvedValues`: the values
    public void setApprovedValues(String approvedValues) {
        this.approvedValues = approvedValues;
    }

    /// Sets the outcome values meaning declined (default "DECLINED").
    ///
    /// #### Parameters
    ///
    /// - `declinedValues`: the values, comma separated
    public void setDeclinedValues(String declinedValues) {
        this.declinedValues = declinedValues;
    }

    /// Sets the outcome values meaning canceled with no money moved (default "CANCELED").
    ///
    /// #### Parameters
    ///
    /// - `canceledValues`: the values, comma separated
    public void setCanceledValues(String canceledValues) {
        this.canceledValues = canceledValues;
    }

    /// Sets the result extra holding the payment app's transaction ID (default "transactionId").
    ///
    /// #### Parameters
    ///
    /// - `transactionIdKey`: the extra's key
    public void setTransactionIdKey(String transactionIdKey) {
        this.transactionIdKey = transactionIdKey;
    }

    /// Sets the result extra holding a message for the operator (default "message").
    ///
    /// #### Parameters
    ///
    /// - `messageKey`: the extra's key
    public void setMessageKey(String messageKey) {
        this.messageKey = messageKey;
    }

    /// Only [TerminalOperation#SALE].
    ///
    /// #### Parameters
    ///
    /// - `operation`: the operation
    ///
    /// #### Returns
    ///
    /// true for a sale
    @Override
    public boolean supports(TerminalOperation operation) {
        return operation == TerminalOperation.SALE;
    }

    /// Launches the payment app.
    ///
    /// #### Parameters
    ///
    /// - `request`: the payment
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (bridge == null) {
            out.error(new IOException("This platform cannot launch a payment app"));
            return out;
        }
        if (request.isPreAuthorization()) {
            return unsupported(TerminalOperation.PRE_AUTHORIZATION);
        }
        if (!busy.compareAndSet(false, true)) {
            out.error(new IOException("A payment is already in progress"));
            return out;
        }
        Map<String, Object> extras = new HashMap<String, Object>();
        if (amountAsString) {
            extras.put(amountKey, String.valueOf(request.getAmount()));
        } else {
            extras.put(amountKey, Long.valueOf(request.getAmount()));
        }
        if (currencyKey != null && request.getCurrency() != null) {
            extras.put(currencyKey, request.getCurrency());
        }
        if (referenceKey != null && request.getReference() != null) {
            extras.put(referenceKey, request.getReference());
        }
        bridge.launchForResult(action, packageName, extras, new Outcome(this, out, request));
        return out;
    }

    /// Does nothing: another application's screen cannot be closed from here. The
    /// operator cancels in the payment app, which then answers with its canceled value.
    @Override
    public void cancel() {
    }

    static boolean matches(String value, String list) {
        if (list == null) {
            return false;
        }
        List<String> items = StringUtil.tokenize(list, ',');
        for (String s : items) {
            if (value.equalsIgnoreCase(s.trim())) {
                return true;
            }
        }
        return false;
    }

    TerminalResult resultOf(int resultCode, Map<String, String> extras, TerminalPaymentRequest request)
            throws TerminalOutcomeUnknownException {
        String status = extras.get(resultKey);
        String txId = extras.get(transactionIdKey);
        String message = extras.get(messageKey);
        if (status != null) {
            TerminalResult.Status s = null;
            if (matches(status, approvedValues)) {
                s = TerminalResult.Status.APPROVED;
            } else if (matches(status, declinedValues)) {
                s = TerminalResult.Status.DECLINED;
            } else if (matches(status, canceledValues)) {
                s = TerminalResult.Status.CANCELED;
            }
            if (s != null) {
                TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(txId).message(message)
                        .reference(request.getReference());
                if (s == TerminalResult.Status.APPROVED) {
                    b.amount(request.getAmount(), request.getCurrency());
                }
                return b.build();
            }
            throw new TerminalOutcomeUnknownException("The payment app answered \"" + status
                    + "\", which is not a configured outcome; check the payment in that app", txId);
        }
        throw new TerminalOutcomeUnknownException("The payment app returned "
                + (resultCode == RESULT_CANCELED ? "canceled" : "result " + resultCode)
                + " without an outcome; check the payment in that app", txId);
    }

    void finished() {
        busy.set(false);
    }

    private static final class Outcome implements PosBridge.IntentCallback {
        private final IntentPaymentTerminal terminal;
        private final AsyncResource<TerminalResult> out;
        private final TerminalPaymentRequest request;

        Outcome(IntentPaymentTerminal terminal, AsyncResource<TerminalResult> out,
                TerminalPaymentRequest request) {
            this.terminal = terminal;
            this.out = out;
            this.request = request;
        }

        @Override
        public void onStarted() {
        }

        @Override
        public void onResult(int resultCode, Map<String, String> extras) {
            CN.callSerially(new Deliver(this, resultCode, extras, null));
        }

        @Override
        public void onError(String message) {
            CN.callSerially(new Deliver(this, 0, null, message));
        }

        void deliver(int resultCode, Map<String, String> extras, String error) {
            terminal.finished();
            if (extras == null) {
                out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                        .message(error).reference(request.getReference()).build());
                return;
            }
            try {
                out.complete(terminal.resultOf(resultCode, extras, request));
            } catch (TerminalOutcomeUnknownException e) {
                out.error(e);
            }
        }
    }

    private static final class Deliver implements Runnable {
        private final Outcome outcome;
        private final int resultCode;
        private final Map<String, String> extras;
        private final String error;

        Deliver(Outcome outcome, int resultCode, Map<String, String> extras, String error) {
            this.outcome = outcome;
            this.resultCode = resultCode;
            this.extras = extras;
            this.error = error;
        }

        @Override
        public void run() {
            outcome.deliver(resultCode, extras, error);
        }
    }

    /// Registers this provider with [TerminalRegistry] as "intent". Its settings:
    ///
    /// - `action`: the intent action (required)
    /// - `package`: the payment app's package
    /// - `amountKey`, `currencyKey`, `referenceKey`: request extras
    /// - `amountAsString`: "true" to send the amount as a string
    /// - `resultKey`, `transactionIdKey`, `messageKey`: result extras
    /// - `approvedValues`, `declinedValues`, `canceledValues`: comma separated outcome values
    public static void register() {
        TerminalRegistry.register("intent", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            IntentPaymentTerminal t = new IntentPaymentTerminal(s.require("action"), s.get("package"));
            t.configure(s);
            return t;
        }
    }

    void configure(TerminalSettings s) {
        amountKey = s.get("amountKey", amountKey);
        currencyKey = s.get("currencyKey", currencyKey);
        referenceKey = s.get("referenceKey", referenceKey);
        amountAsString = s.getBoolean("amountAsString", amountAsString);
        resultKey = s.get("resultKey", resultKey);
        transactionIdKey = s.get("transactionIdKey", transactionIdKey);
        messageKey = s.get("messageKey", messageKey);
        approvedValues = s.get("approvedValues", approvedValues);
        declinedValues = s.get("declinedValues", declinedValues);
        canceledValues = s.get("canceledValues", canceledValues);
    }
}
