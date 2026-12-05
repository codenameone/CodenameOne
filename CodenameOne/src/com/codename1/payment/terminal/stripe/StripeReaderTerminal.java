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
package com.codename1.payment.terminal.stripe;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/// A Stripe smart reader (WisePOS E, S700, S710) on the counter, driven
/// through Stripe's server-driven integration.
///
/// The reader is on the store's network and registered to a Stripe
/// location; nothing here talks to it directly. Each payment is a request
/// to Stripe's API that hands a PaymentIntent to the reader, followed by
/// polling the reader's action until the customer has tapped. That is plain
/// HTTPS, so this works on every platform -- the desktop ports, mobile and
/// the web -- with no native SDK.
///
/// #### Credentials
///
/// Stripe's API takes a secret key, which must not ship in an app a
/// customer can install. For a point-of-sale app on a till you control, use
/// a **restricted** key limited to Terminal readers and PaymentIntents.
/// Otherwise point [#setApiBase(String)] at your own server, which adds the
/// key and forwards the same paths to `https://api.stripe.com` -- the API key
/// passed here can then be your own session token, or null.
///
/// ```java
/// String restrictedKey = null; // null: your server adds the key
/// StripeReaderTerminal reader = new StripeReaderTerminal("tmr_FDOt2wlRZEdpd7", restrictedKey);
/// reader.collect(new TerminalPaymentRequest(1250, "USD")).ready(result -> {
///     if (result.isApproved()) {
///         // Confirm result.getTransactionId() on your server, then fulfill.
///     }
/// });
/// ```
///
/// A request with a [TerminalPaymentRequest#getProviderReference()] uses
/// that PaymentIntent (`pi_...`), created by your server. Without one, a
/// card-present PaymentIntent with automatic capture is created first.
public class StripeReaderTerminal implements PaymentTerminal {
    private final String readerId;
    private final String apiKey;
    private String apiBase = "https://api.stripe.com";
    private TerminalTransport transport = new HttpTerminalTransport();
    /// Polls made after the deadline, to read what the cancel did, before
    /// the payment is reported as failed with an unknown outcome.
    private static final int POLLS_AFTER_TIMEOUT = 30;
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;

    private Payment current;

    /// #### Parameters
    ///
    /// - `readerId`: the reader's ID, `tmr_...`
    ///
    /// - `apiKey`: sent as a bearer token; a restricted Stripe key, or
    ///   whatever your own server expects when [#setApiBase(String)] points
    ///   there. May be null when the transport authenticates by itself.
    public StripeReaderTerminal(String readerId, String apiKey) {
        if (readerId == null || readerId.length() == 0) {
            throw new IllegalArgumentException("readerId");
        }
        this.readerId = readerId;
        this.apiKey = apiKey;
    }

    /// The reader this terminal drives.
    public String getReaderId() {
        return readerId;
    }

    /// Sends requests to another base URL than `https://api.stripe.com`,
    /// such as a server of yours that adds the secret key.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, with no trailing slash
    public void setApiBase(String apiBase) {
        this.apiBase = apiBase;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// How often the reader is polled while a payment is in progress, in
    /// milliseconds. Defaults to one second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a payment may wait for the customer before it is canceled and
    /// reported as [TerminalResult.Status#FAILED]. Defaults to five minutes.
    ///
    /// #### Parameters
    ///
    /// - `maxWait`: the limit in milliseconds
    public void setMaxWait(long maxWait) {
        this.maxWait = maxWait;
    }

    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (current != null) {
            out.error(new IllegalStateException("A payment is already in progress on " + readerId));
            return out;
        }
        final Payment p = new Payment(out, System.currentTimeMillis() + maxWait);
        current = p;
        String pi = request.getProviderReference();
        if (pi != null && pi.length() > 0) {
            process(p, pi);
            return out;
        }
        String body = "amount=" + request.getAmount()
                + "&currency=" + Util.encodeUrl(asciiLower(request.getCurrency()))
                + "&payment_method_types%5B%5D=card_present"
                + "&capture_method=automatic";
        post("/v1/payment_intents", body, new Step(p) {
            @Override
            void ok(Map<String, Object> json) {
                Object id = json.get("id");
                if (!(id instanceof String)) {
                    fail(p, new IOException("Stripe answered no PaymentIntent ID"));
                    return;
                }
                process(p, (String) id);
            }
        });
        return out;
    }

    @Override
    public void cancel() {
        Payment p = current;
        if (p == null || p.cancelRequested) {
            return;
        }
        p.cancelRequested = true;
        if (p.paymentIntentId != null) {
            // Before process_payment_intent the reader may be busy with
            // another till's sale; process() sees the flag instead.
            sendCancelAction();
        }
    }

    private void process(final Payment p, String paymentIntentId) {
        p.paymentIntentId = paymentIntentId;
        if (p.cancelRequested) {
            finish(p, new TerminalResult(TerminalResult.Status.CANCELED, paymentIntentId, null));
            return;
        }
        String path = "/v1/terminal/readers/" + Util.encodeUrl(readerId) + "/process_payment_intent";
        post(path, "payment_intent=" + Util.encodeUrl(paymentIntentId), new Step(p, true) {
            @Override
            void ok(Map<String, Object> json) {
                if (!evaluate(p, json)) {
                    schedulePoll(p);
                }
            }
        });
    }

    private void schedulePoll(final Payment p) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(p);
            }
        });
    }

    private void poll(final Payment p) {
        if (p.done) {
            return;
        }
        if (System.currentTimeMillis() > p.deadline) {
            if (!p.timedOut) {
                // Cancel, then keep reading: a card tapped in the last
                // interval may still have been charged, and reporting FAILED
                // over a success is how a sale gets charged twice.
                p.timedOut = true;
                sendCancelAction();
            } else if (p.pollsAfterTimeout >= POLLS_AFTER_TIMEOUT) {
                // Not FAILED: the action may still complete (a customer in
                // the middle of PIN entry cannot be canceled), and FAILED
                // invites a second charge.
                fail(p, new IOException("The reader did not report an outcome; check PaymentIntent "
                        + p.paymentIntentId + " on the server before charging again"));
                return;
            } else {
                p.pollsAfterTimeout++;
            }
        }
        Map<String, String> headers = headers();
        transport.send("GET", apiBase + "/v1/terminal/readers/" + Util.encodeUrl(readerId), headers, null, null,
                new Step(p, true) {
                    @Override
                    void ok(Map<String, Object> json) {
                        if (!evaluate(p, json)) {
                            schedulePoll(p);
                        }
                    }
                });
    }

    /// Reads a reader object; true when the payment reached an outcome.
    /// Package-private for the tests.
    boolean evaluate(Payment p, Map<String, Object> reader) {
        Object a = reader.get("action");
        if (!(a instanceof Map)) {
            // The action is cleared when it is canceled.
            if (p.cancelRequested) {
                finish(p, new TerminalResult(TerminalResult.Status.CANCELED, p.paymentIntentId, null));
                return true;
            }
            if (p.timedOut) {
                finish(p, new TerminalResult(TerminalResult.Status.FAILED, p.paymentIntentId,
                        "The customer did not present a card in time"));
                return true;
            }
            return false;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> action = (Map<String, Object>) a;
        if (!isOurs(p, action)) {
            // Another action is on the reader (a previous sale's, another
            // till's): its outcome is not this payment's.
            return false;
        }
        Object status = action.get("status");
        if ("succeeded".equals(status)) {
            finish(p, new TerminalResult(TerminalResult.Status.APPROVED, p.paymentIntentId, null));
            return true;
        }
        if ("failed".equals(status)) {
            String code = string(action.get("failure_code"));
            String message = string(action.get("failure_message"));
            TerminalResult.Status s;
            // The reader's own code wins: a decline that lands after the
            // cashier pressed cancel is still a decline.
            if ("card_declined".equals(code) || "expired_card".equals(code)
                    || "incorrect_pin".equals(code) || "insufficient_funds".equals(code)) {
                s = TerminalResult.Status.DECLINED;
            } else if (p.timedOut && !p.cancelRequested
                    && ("canceled".equals(code) || "action_canceled".equals(code))) {
                // Canceled by the timeout, not by anyone.
                s = TerminalResult.Status.FAILED;
                message = "The customer did not present a card in time";
            } else if (p.cancelRequested || "customer_canceled".equals(code)
                    || "canceled".equals(code) || "action_canceled".equals(code)) {
                s = TerminalResult.Status.CANCELED;
            } else {
                s = TerminalResult.Status.FAILED;
            }
            finish(p, new TerminalResult(s, p.paymentIntentId, message != null ? message : code));
            return true;
        }
        return false;
    }

    private static boolean isOurs(Payment p, Map<String, Object> action) {
        Object ppi = action.get("process_payment_intent");
        if (!(ppi instanceof Map)) {
            // Stripe always sends it for this action type; an answer without
            // it is treated as ours, as the tests' minimal readers are.
            return action.get("type") == null || "process_payment_intent".equals(action.get("type"));
        }
        Object pi = ((Map<?, ?>) ppi).get("payment_intent");
        if (pi instanceof Map) {
            pi = ((Map<?, ?>) pi).get("id");
        }
        return pi == null || pi.equals(p.paymentIntentId);
    }

    private void sendCancelAction() {
        // The next poll reads the outcome.
        post("/v1/terminal/readers/" + Util.encodeUrl(readerId) + "/cancel_action", "", TerminalTransport.IGNORE);
    }

    /// Runs `task` on the EDT after `delay` milliseconds. Overridable so a
    /// subclass can drive the polling from its own clock.
    ///
    /// #### Parameters
    ///
    /// - `delay`: the delay in milliseconds
    ///
    /// - `task`: what to run
    protected void schedule(int delay, Runnable task) {
        CN.setTimeout(delay, task);
    }

    private void post(String path, String body, TerminalTransport.Callback cb) {
        transport.send("POST", apiBase + path, headers(),
                "application/x-www-form-urlencoded", body, cb);
    }

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        if (apiKey != null) {
            h.put("Authorization", "Bearer " + apiKey);
        }
        return h;
    }

    private void finish(Payment p, TerminalResult r) {
        if (p.done) {
            return;
        }
        p.done = true;
        if (current == p) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
            current = null;
        }
        p.out.complete(r);
    }

    private void fail(Payment p, Throwable t) {
        if (p.done) {
            return;
        }
        p.done = true;
        if (current == p) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
            current = null;
        }
        p.out.error(t);
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// Lower-cases an ASCII token without consulting the locale.
    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return b.toString();
    }

    /// One payment's state. Package-private for the tests.
    static final class Payment {
        final AsyncResource<TerminalResult> out;
        final long deadline;
        String paymentIntentId;
        boolean cancelRequested;
        boolean timedOut;
        int pollsAfterTimeout;
        boolean done;

        Payment(AsyncResource<TerminalResult> out, long deadline) {
            this.out = out;
            this.deadline = deadline;
        }
    }

    /// Parses a 2xx JSON answer; anything else fails the payment with
    /// Stripe's own error message. A step that runs once the reader may
    /// already hold the payment (handing it over, polling) keeps polling
    /// through a network error, a 429 or a 5xx instead: failing there would
    /// report an error for a card that is being charged.
    private abstract class Step implements TerminalTransport.Callback {
        private final Payment p;
        private final boolean readerHasIt;

        Step(Payment p) {
            this(p, false);
        }

        Step(Payment p, boolean readerHasIt) {
            this.p = p;
            this.readerHasIt = readerHasIt;
        }

        private boolean retry() {
            if (!readerHasIt) {
                return false;
            }
            schedulePoll(p);
            return true;
        }

        abstract void ok(Map<String, Object> json);

        @Override
        public void onResponse(int status, String body) {
            if (p.done) {
                return;
            }
            Map<String, Object> json;
            try {
                json = JSONParser.parseJSON(body == null ? "{}" : body);
            } catch (IOException e) {
                if (!retry()) {
                    fail(p, e);
                }
                return;
            }
            if ((status == 429 || status >= 500) && retry()) {
                return;
            }
            if (status < 200 || status >= 300) {
                String message = "Stripe answered HTTP " + status;
                Object err = json.get("error");
                if (err instanceof Map) {
                    Object m = ((Map<?, ?>) err).get("message");
                    if (m instanceof String) {
                        message = (String) m;
                    }
                }
                fail(p, new IOException(message));
                return;
            }
            ok(json);
        }

        @Override
        public void onError(Throwable error) {
            if (p.done || retry()) {
                return;
            }
            fail(p, error);
        }
    }
}
