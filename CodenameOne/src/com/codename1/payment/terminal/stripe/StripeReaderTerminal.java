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
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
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
/// that PaymentIntent (`pi_...`), created by your server, as it is: its
/// amount, capture method and metadata are the server's. Without one, a
/// card-present PaymentIntent is created first, with manual capture for a
/// pre-authorization and the request's reference in its metadata, where
/// [#lookup(String)] finds it.
///
/// #### What else it does
///
/// - [#capture(String, long, String)] captures a pre-authorization.
/// - [#reverse(String)] cancels a PaymentIntent that is not captured yet.
/// - [#refund(TerminalRefundRequest)] refunds a payment by its PaymentIntent
///   ID. Stripe refunds a card-present payment to the card without the
///   reader, so unlinked refunds are not supported.
/// - [#lookup(String)] reads a PaymentIntent by ID (`pi_...`), or finds one
///   by the reference a sale was started with. The ID is the reliable key:
///   Stripe's search trails its writes by up to a minute, and a
///   PaymentIntent your server created carries no reference unless it set
///   `metadata[reference]`.
/// - Tipping on the reader needs a tipping configuration on the reader's
///   Stripe location.
///
/// Settlement happens on Stripe's side, so there is no reconciliation, and
/// cashback is not offered.
public class StripeReaderTerminal extends PaymentTerminal {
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
    public boolean supports(TerminalOperation operation) {
        switch (operation) {
            case SALE:
            case PRE_AUTHORIZATION:
            case CAPTURE:
            case REVERSAL:
            case REFUND:
            case LOOKUP:
            case TIPPING:
            case RECEIPT_DATA:
                return true;
            default:
                return false;
        }
    }

    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        TerminalOperation missing = missingCapability(request);
        if (missing != null) {
            return unsupported(missing);
        }
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (current != null) {
            out.error(new IllegalStateException("A payment is already in progress on " + readerId));
            return out;
        }
        final Payment p = new Payment(out, System.currentTimeMillis() + maxWait);
        p.reference = request.getReference();
        p.askForTip = request.isAskForTip();
        p.tipEligibleAmount = request.getAmount() - request.getTipAmount();
        current = p;
        String pi = request.getProviderReference();
        if (pi != null && pi.length() > 0) {
            process(p, pi);
            return out;
        }
        StringBuilder body = new StringBuilder();
        body.append("amount=").append(request.getAmount())
                .append("&currency=").append(Util.encodeUrl(asciiLower(request.getCurrency())))
                .append("&payment_method_types%5B%5D=card_present")
                .append("&capture_method=").append(request.isPreAuthorization() ? "manual" : "automatic");
        if (request.getTipAmount() > 0) {
            body.append("&amount_details%5Btip%5D%5Bamount%5D=").append(request.getTipAmount());
        }
        if (request.getReference() != null) {
            body.append("&metadata%5Breference%5D=").append(Util.encodeUrl(request.getReference()));
        }
        post("/v1/payment_intents", body.toString(), new Step(p) {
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
        StringBuilder body = new StringBuilder("payment_intent=").append(Util.encodeUrl(paymentIntentId));
        if (p.askForTip) {
            body.append("&process_config%5Btipping%5D%5Bamount_eligible%5D=").append(p.tipEligibleAmount);
        } else {
            body.append("&process_config%5Bskip_tipping%5D=true");
        }
        post(path, body.toString(), new Step(p, true) {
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
                fail(p, new TerminalOutcomeUnknownException("The reader did not report an outcome; check PaymentIntent "
                        + p.paymentIntentId + " before charging again", p.paymentIntentId));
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
            // The card may have been tapped as the cancel or timeout landed, and
            // the action cleared since: the PaymentIntent decides.
            if (p.cancelRequested) {
                confirmNotPaid(p, new TerminalResult(TerminalResult.Status.CANCELED, p.paymentIntentId, null));
                return true;
            }
            if (p.timedOut) {
                confirmNotPaid(p, new TerminalResult(TerminalResult.Status.FAILED, p.paymentIntentId,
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
            approved(p);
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

    /// Reports `notPaid` only once the PaymentIntent shows no money moved; an
    /// approved intent reports the approval, and anything else is unknown.
    private void confirmNotPaid(final Payment p, final TerminalResult notPaid) {
        transport.send("GET", apiBase + "/v1/payment_intents/" + Util.encodeUrl(p.paymentIntentId)
                + "?expand%5B%5D=latest_charge", headers(), null, null, new ConfirmNotPaid(this, p, notPaid));
    }

    private static final class ConfirmNotPaid implements TerminalTransport.Callback {
        private final StripeReaderTerminal t;
        private final Payment p;
        private final TerminalResult notPaid;

        ConfirmNotPaid(StripeReaderTerminal t, Payment p, TerminalResult notPaid) {
            this.t = t;
            this.p = p;
            this.notPaid = notPaid;
        }

        @Override
        public void onResponse(int status, String body) {
            Map<String, Object> pi = null;
            if (status >= 200 && status < 300) {
                try {
                    pi = JSONParser.parseJSON(body == null ? "{}" : body);
                } catch (IOException e) {
                    pi = null;
                }
            }
            String s = pi == null ? null : string(pi.get("status"));
            if ("succeeded".equals(s) || "requires_capture".equals(s)) {
                TerminalResult r = paymentIntentResult(pi);
                t.finish(p, r != null && r.isApproved() ? r
                        : new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                .transactionId(p.paymentIntentId).reference(p.reference).build());
            } else if ("canceled".equals(s) || "requires_payment_method".equals(s)
                    || "requires_confirmation".equals(s) || "requires_action".equals(s)) {
                t.finish(p, notPaid);
            } else {
                onError(new IOException("PaymentIntent status " + s + " (HTTP " + status + ")"));
            }
        }

        @Override
        public void onError(Throwable error) {
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("The reader stopped but"
                    + " PaymentIntent " + p.paymentIntentId + " could not be confirmed; check it before"
                    + " charging again", p.paymentIntentId);
            e.initCause(error);
            t.fail(p, e);
        }
    }

    /// The reader approved: reads the PaymentIntent for the amounts and the
    /// receipt fields. The money has moved, so a failure to read them still
    /// reports the approval, without the details.
    private void approved(final Payment p) {
        transport.send("GET", apiBase + "/v1/payment_intents/" + Util.encodeUrl(p.paymentIntentId)
                + "?expand%5B%5D=latest_charge", headers(), null, null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        TerminalResult r = null;
                        if (status >= 200 && status < 300) {
                            try {
                                r = paymentIntentResult(JSONParser.parseJSON(body == null ? "{}" : body));
                            } catch (IOException e) {
                                r = null;
                            }
                        }
                        finish(p, r != null && r.isApproved() ? r
                                : new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                        .transactionId(p.paymentIntentId).reference(p.reference).build());
                    }

                    @Override
                    public void onError(Throwable error) {
                        finish(p, new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                .transactionId(p.paymentIntentId).reference(p.reference).build());
                    }
                });
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return moneyCall("/v1/payment_intents/" + Util.encodeUrl(transactionId) + "/capture",
                "amount_to_capture=" + amount, transactionId, false, false);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return moneyCall("/v1/payment_intents/" + Util.encodeUrl(transactionId) + "/cancel",
                "", transactionId, true, false);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        StringBuilder body = new StringBuilder("payment_intent=")
                .append(Util.encodeUrl(request.getOriginalTransactionId()))
                .append("&amount=").append(request.getAmount());
        if (request.getReference() != null) {
            body.append("&metadata%5Breference%5D=").append(Util.encodeUrl(request.getReference()));
        }
        return moneyCall("/v1/refunds", body.toString(), request.getOriginalTransactionId(), false, true);
    }

    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        final boolean byId = reference.startsWith("pi_");
        String url = byId
                ? apiBase + "/v1/payment_intents/" + Util.encodeUrl(reference) + "?expand%5B%5D=latest_charge"
                : apiBase + "/v1/payment_intents/search?query="
                        + Util.encodeUrl("metadata['reference']:'" + reference.replace("'", "\\'") + "'")
                        + "&expand%5B%5D=data.latest_charge";
        final String ref = reference;
        transport.send("GET", url, headers(), null, null, new JsonCallback(out) {
            @Override
            void ok(Map<String, Object> json) {
                Map<String, Object> pi = json;
                if (!byId) {
                    Object data = json.get("data");
                    if (!(data instanceof List) || ((List<?>) data).isEmpty()
                            || !(((List<?>) data).get(0) instanceof Map)) {
                        // Stripe's search index trails its writes by up to a
                        // minute, so "not found" right after a lost answer
                        // is not proof that nothing was charged.
                        out.error(new TerminalOutcomeUnknownException("Stripe's search finds no PaymentIntent"
                                + " with reference " + ref + " yet; search lags by up to a minute, so ask again"
                                + " or look up the pi_ ID", null));
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> first = (Map<String, Object>) ((List<?>) data).get(0);
                    pi = first;
                }
                TerminalResult r = paymentIntentResult(pi);
                if (r == null) {
                    out.error(new TerminalOutcomeUnknownException("PaymentIntent " + pi.get("id")
                            + " is still processing", string(pi.get("id"))));
                    return;
                }
                out.complete(r);
            }
        });
        return out;
    }

    /// A capture, cancel or refund: one POST that moves money. A lost
    /// answer is an unknown outcome, not a failure.
    private AsyncResource<TerminalResult> moneyCall(String path, String body, final String paymentIntentId,
            final boolean isReversal, final boolean isRefund) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        post(path, body, new MoneyCallback(out, paymentIntentId, isReversal, isRefund));
        return out;
    }

    /// Delivers the answer to a capture, cancel or refund.
    private static final class MoneyCallback implements TerminalTransport.Callback {
        private final AsyncResource<TerminalResult> out;
        private final String paymentIntentId;
        private final boolean isReversal;
        private final boolean isRefund;

        MoneyCallback(AsyncResource<TerminalResult> out, String paymentIntentId, boolean isReversal,
                boolean isRefund) {
            this.out = out;
            this.paymentIntentId = paymentIntentId;
            this.isReversal = isReversal;
            this.isRefund = isRefund;
        }

        @Override
        public void onResponse(int status, String text) {
            if (status == 429 || status >= 500) {
                out.error(new TerminalOutcomeUnknownException("Stripe answered HTTP " + status
                        + "; check " + paymentIntentId + " before retrying", paymentIntentId));
                return;
            }
            Map<String, Object> json;
            try {
                json = JSONParser.parseJSON(text == null ? "{}" : text);
            } catch (IOException e) {
                out.error(new TerminalOutcomeUnknownException("Stripe's answer could not be read; check "
                        + paymentIntentId + " before retrying", paymentIntentId));
                return;
            }
            if (status < 200 || status >= 300) {
                out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                        .transactionId(paymentIntentId).message(errorMessage(json, status)).build());
                return;
            }
            if (isRefund) {
                out.complete(refundResult(json, paymentIntentId));
                return;
            }
            TerminalResult r = paymentIntentResult(json);
            if (isReversal && r != null && r.getStatus() == TerminalResult.Status.CANCELED) {
                // A canceled PaymentIntent is a reversal that went through.
                r = new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                        .transactionId(r.getTransactionId()).message(r.getMessage())
                        .amount(r.getApprovedAmount(), r.getCurrency()).reference(r.getReference()).build();
            }
            out.complete(r != null ? r : new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                    .transactionId(paymentIntentId).build());
        }

        @Override
        public void onError(Throwable error) {
            out.error(new TerminalOutcomeUnknownException("No answer from Stripe (" + error.getMessage()
                    + "); check " + paymentIntentId + " before retrying", paymentIntentId));
        }
    }

    /// Maps a refund object. Package-private for the tests.
    static TerminalResult refundResult(Map<String, Object> refund, String paymentIntentId) {
        String status = string(refund.get("status"));
        TerminalResult.Status s;
        if ("succeeded".equals(status) || "pending".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("canceled".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else {
            s = TerminalResult.Status.FAILED;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s)
                .transactionId(string(refund.get("id")) != null ? string(refund.get("id")) : paymentIntentId)
                .message(string(refund.get("failure_reason")) != null ? string(refund.get("failure_reason")) : status);
        long amount = number(refund.get("amount"));
        if (amount >= 0) {
            b.amount(amount, upper(string(refund.get("currency"))));
        }
        Object metadata = refund.get("metadata");
        if (metadata instanceof Map) {
            b.reference(string(((Map<?, ?>) metadata).get("reference")));
        }
        return b.build();
    }

    /// Maps a PaymentIntent, ideally with `latest_charge` expanded; null
    /// while it is still processing. Package-private for the tests.
    static TerminalResult paymentIntentResult(Map<String, Object> pi) {
        String status = string(pi.get("status"));
        String id = string(pi.get("id"));
        TerminalResult.Status s;
        String message = null;
        if ("succeeded".equals(status) || "requires_capture".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("canceled".equals(status)) {
            s = TerminalResult.Status.CANCELED;
            message = string(pi.get("cancellation_reason"));
        } else if ("processing".equals(status)) {
            return null;
        } else {
            // requires_payment_method / requires_confirmation /
            // requires_action: no money moved. A decline leaves its reason
            // in last_payment_error.
            Object err = pi.get("last_payment_error");
            if (err instanceof Map) {
                String code = string(((Map<?, ?>) err).get("code"));
                message = string(((Map<?, ?>) err).get("message"));
                s = "card_declined".equals(code) || "expired_card".equals(code)
                        || "incorrect_pin".equals(code) || "insufficient_funds".equals(code)
                        ? TerminalResult.Status.DECLINED : TerminalResult.Status.FAILED;
            } else {
                s = TerminalResult.Status.FAILED;
                message = status;
            }
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(id).message(message);
        long amount = number(pi.get("amount_received"));
        if (amount <= 0) {
            amount = number(pi.get("amount_capturable"));
        }
        if (amount <= 0) {
            amount = number(pi.get("amount"));
        }
        b.amount(amount, upper(string(pi.get("currency"))));
        Object details = pi.get("amount_details");
        if (details instanceof Map) {
            Object tip = ((Map<?, ?>) details).get("tip");
            if (tip instanceof Map) {
                long t = number(((Map<?, ?>) tip).get("amount"));
                if (t > 0) {
                    b.tip(t);
                }
            }
        }
        Object metadata = pi.get("metadata");
        if (metadata instanceof Map) {
            b.reference(string(((Map<?, ?>) metadata).get("reference")));
        }
        Object charge = pi.get("latest_charge");
        if (charge instanceof Map) {
            b.receipt(receipt((Map<?, ?>) charge));
        }
        return b.build();
    }

    private static CardReceipt receipt(Map<?, ?> charge) {
        Object pmd = charge.get("payment_method_details");
        if (!(pmd instanceof Map)) {
            return null;
        }
        Object cp = ((Map<?, ?>) pmd).get("card_present");
        if (!(cp instanceof Map)) {
            cp = ((Map<?, ?>) pmd).get("interac_present");
        }
        if (!(cp instanceof Map)) {
            return null;
        }
        Map<?, ?> card = (Map<?, ?>) cp;
        CardReceipt r = new CardReceipt().setBrand(string(card.get("brand")));
        String last4 = string(card.get("last4"));
        if (last4 != null) {
            r.setMaskedPan("**** **** **** " + last4);
        }
        String read = string(card.get("read_method"));
        if (read != null) {
            if (read.startsWith("contactless")) {
                r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
            } else if ("contact_emv".equals(read)) {
                r.setEntryMode(CardReceipt.EntryMode.CHIP);
            } else if (read.startsWith("magnetic_stripe")) {
                r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
            }
        }
        Object rc = card.get("receipt");
        if (rc instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) rc;
            r.setApplicationLabel(string(m.get("application_preferred_name")));
            r.setApplicationId(string(m.get("dedicated_file_name")));
            r.setAuthorizationCode(string(m.get("authorization_code")));
            String cvm = string(m.get("cardholder_verification_method"));
            if (cvm != null) {
                if (cvm.indexOf("pin") >= 0) {
                    r.setVerification(CardReceipt.Verification.PIN);
                } else if (cvm.indexOf("signature") >= 0) {
                    r.setVerification(CardReceipt.Verification.SIGNATURE);
                } else if ("none".equals(cvm)) {
                    r.setVerification(CardReceipt.Verification.NONE);
                }
            }
        }
        return r;
    }

    private static String errorMessage(Map<String, Object> json, int status) {
        Object err = json.get("error");
        if (err instanceof Map) {
            Object m = ((Map<?, ?>) err).get("message");
            if (m instanceof String) {
                return (String) m;
            }
        }
        return "Stripe answered HTTP " + status;
    }

    private static long number(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : -1;
    }

    /// Upper-cases an ASCII token without consulting the locale.
    private static String upper(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - ('a' - 'A')) : c);
        }
        return b.toString();
    }

    /// Parses a 2xx JSON answer into `ok`; anything else fails `out`.
    private abstract static class JsonCallback implements TerminalTransport.Callback {
        private final AsyncResource<TerminalResult> out;

        JsonCallback(AsyncResource<TerminalResult> out) {
            this.out = out;
        }

        abstract void ok(Map<String, Object> json);

        @Override
        public void onResponse(int status, String body) {
            Map<String, Object> json;
            try {
                json = JSONParser.parseJSON(body == null ? "{}" : body);
            } catch (IOException e) {
                out.error(e);
                return;
            }
            if (status < 200 || status >= 300) {
                out.error(new IOException(errorMessage(json, status)));
                return;
            }
            ok(json);
        }

        @Override
        public void onError(Throwable error) {
            out.error(error);
        }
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

    private void finish(Payment p, TerminalResult result) {
        TerminalResult r = result.getReference() == null && p.reference != null
                ? withReference(result, p.reference) : result;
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

    private static TerminalResult withReference(TerminalResult r, String reference) {
        return new TerminalResult.Builder(r.getStatus()).transactionId(r.getTransactionId())
                .message(r.getMessage()).amount(r.getApprovedAmount(), r.getCurrency())
                .tip(r.getTipAmount()).receipt(r.getReceipt()).reference(reference).build();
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
        String reference;
        boolean askForTip;
        long tipEligibleAmount;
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

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "stripe".
    /// Its settings:
    ///
    /// - `readerId`: the reader ID (required)
    /// - `apiKey`: the secret key, or absent when your server adds it
    /// - `apiBase`: your server's proxy URL, optional
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("stripe", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            StripeReaderTerminal t = new StripeReaderTerminal(s.require("readerId"), s.get("apiKey"));
            if (s.get("apiBase") != null) {
                t.setApiBase(s.get("apiBase"));
            }
            return t;
        }
    }
}
