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
package com.codename1.payment.terminal.square;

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

/// A Square Terminal, driven through Square's Terminal API.
///
/// Each sale creates a terminal checkout for the paired device and polls it
/// until the customer has paid or it is canceled. It is plain HTTPS and
/// JSON, so it works on every platform with no native SDK.
///
/// #### Credentials
///
/// Square's API takes an access token, which must not ship in an app a
/// customer can install. On a till you control, use a token limited to the
/// `PAYMENTS_WRITE` and `PAYMENTS_READ` permissions. Otherwise point
/// [#setApiBase(String)] at your own server, which adds the token and
/// forwards the same paths to Square.
///
/// ```java
/// String accessToken = null; // null: your server adds the token
/// SquareTerminal terminal = new SquareTerminal("121CS145A5000029", accessToken);
/// terminal.collect(new TerminalPaymentRequest(1250, "USD").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales, with tipping on the device when the request asks for it.
/// - Pre-authorizations (the checkout does not complete the payment), then
///   [#capture(String, long, String)] completes it -- at the authorized
///   amount, which Square cannot lower on completion.
/// - [#reverse(String)] cancels a payment that is not completed yet.
/// - [#refund(TerminalRefundRequest)] refunds a payment by its ID; Square
///   needs no card for it, and refunds no card that is not linked to one.
/// - [#lookup(String)] reads a payment by its ID.
///
/// Every request that moves money carries an idempotency key and is
/// repeated with the same key when its answer is lost, so a retry can
/// never charge twice. Starts against Square's sandbox; call
/// [#setLive(boolean)] for production.
public class SquareTerminal extends PaymentTerminal {
    private static final String SANDBOX = "https://connect.squareupsandbox.com";
    private static final String LIVE = "https://connect.squareup.com";
    private static final String VERSION = "2024-07-17";
    /// Retries of a request whose answer was lost, with the same key.
    private static final int RETRIES = 3;
    private static int keyCounter;

    private final String deviceId;
    private final String accessToken;
    private String apiBase = SANDBOX;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Checkout current;

    /// #### Parameters
    ///
    /// - `deviceId`: the paired Square Terminal's device ID
    ///
    /// - `accessToken`: sent as a bearer token; may be null when your own
    ///   server adds it
    public SquareTerminal(String deviceId, String accessToken) {
        if (deviceId == null || deviceId.length() == 0) {
            throw new IllegalArgumentException("deviceId");
        }
        this.deviceId = deviceId;
        this.accessToken = accessToken;
    }

    /// Switches between Square's sandbox (the default) and production.
    ///
    /// #### Parameters
    ///
    /// - `live`: true for production
    public void setLive(boolean live) {
        apiBase = live ? LIVE : SANDBOX;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the access token.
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

    /// How often the checkout is polled, in milliseconds. Defaults to one
    /// second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long the device waits for the customer before the checkout times
    /// out. Defaults to five minutes; Square accepts one to five.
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
            out.error(new IllegalStateException("A payment is already in progress on " + deviceId));
            return out;
        }
        final Checkout c = new Checkout(out, request.getReference());
        // The device ends the checkout at its deadline; past that plus a
        // margin, an unreachable server leaves the outcome unknown.
        c.giveUpAt = System.currentTimeMillis() + Math.max(60000L, Math.min(300000L, maxWait)) + 120000L;
        current = c;
        long seconds = Math.max(60, Math.min(300, maxWait / 1000));
        StringBuilder body = new StringBuilder();
        body.append("{\"idempotency_key\":").append(quote(nextKey()))
                .append(",\"checkout\":{\"amount_money\":").append(money(request.getAmount(), request.getCurrency()))
                .append(",\"deadline_duration\":\"PT").append(seconds).append("S\"")
                .append(",\"device_options\":{\"device_id\":").append(quote(deviceId))
                .append(",\"skip_receipt_screen\":true")
                .append(",\"tip_settings\":{\"allow_tipping\":").append(request.isAskForTip()).append("}}");
        if (request.getReference() != null) {
            body.append(",\"reference_id\":").append(quote(request.getReference()));
        }
        if (request.isPreAuthorization()) {
            body.append(",\"payment_options\":{\"autocomplete\":false}");
        }
        body.append("}}");
        send("POST", "/v2/terminals/checkouts", body.toString(), 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                Map<String, Object> co = map(json.get("checkout"));
                String id = co == null ? null : string(co.get("id"));
                if (id == null) {
                    // Accepted, so the checkout may be live on the device.
                    fail(c, new TerminalOutcomeUnknownException("Square accepted the checkout but answered no"
                            + " checkout ID. Check the device before charging again", null));
                    return;
                }
                c.checkoutId = id;
                if (c.cancelRequested) {
                    sendCancel(c);
                }
                schedulePoll(c);
            }

            @Override
            void error(int status, String message) {
                fail(c, new IOException(message));
            }

            @Override
            void lost(Throwable why) {
                // The checkout may be on the device: the customer can pay it.
                fail(c, new TerminalOutcomeUnknownException("Square's answer was lost; the checkout may be on"
                        + " the device. Check it in the Square Dashboard before charging again", null));
            }
        });
        return out;
    }

    @Override
    public void cancel() {
        Checkout c = current;
        if (c == null || c.cancelRequested) {
            return;
        }
        c.cancelRequested = true;
        if (c.checkoutId != null) {
            sendCancel(c);
        }
    }

    private void sendCancel(Checkout c) {
        // The next poll reads the outcome.
        transport.send("POST", apiBase + "/v2/terminals/checkouts/" + Util.encodeUrl(c.checkoutId) + "/cancel",
                headers(), "application/json", "{}", TerminalTransport.IGNORE);
    }

    private void schedulePoll(final Checkout c) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(c);
            }
        });
    }

    private void poll(final Checkout c) {
        if (c.done) {
            return;
        }
        if (System.currentTimeMillis() > c.giveUpAt) {
            fail(c, new TerminalOutcomeUnknownException("Square stopped answering about checkout "
                    + c.checkoutId + "; check it before charging again", c.checkoutId));
            return;
        }
        transport.send("GET", apiBase + "/v2/terminals/checkouts/" + Util.encodeUrl(c.checkoutId), headers(),
                null, null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        if (c.done) {
                            return;
                        }
                        Map<String, Object> co = null;
                        if (status >= 200 && status < 300) {
                            try {
                                co = map(JSONParser.parseJSON(body == null ? "{}" : body).get("checkout"));
                            } catch (IOException e) {
                                co = null;
                            }
                        }
                        if (co == null || !evaluate(c, co)) {
                            // Keep polling through errors: the device decides,
                            // and the checkout's own deadline ends it.
                            schedulePoll(c);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (!c.done) {
                            schedulePoll(c);
                        }
                    }
                });
    }

    /// Reads a checkout; true when it reached an outcome. Package-private
    /// for the tests.
    boolean evaluate(Checkout c, Map<String, Object> checkout) {
        String status = string(checkout.get("status"));
        if ("COMPLETED".equals(status)) {
            Object ids = checkout.get("payment_ids");
            String paymentId = ids instanceof List && !((List<?>) ids).isEmpty()
                    ? string(((List<?>) ids).get(0)) : null;
            if (paymentId == null) {
                finish(c, new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                        .reference(c.reference).build());
            } else {
                completed(c, paymentId);
            }
            return true;
        }
        if ("CANCELED".equals(status)) {
            String reason = string(checkout.get("cancel_reason"));
            TerminalResult.Status s = "TIMED_OUT".equals(reason) && !c.cancelRequested
                    ? TerminalResult.Status.FAILED : TerminalResult.Status.CANCELED;
            finish(c, new TerminalResult.Builder(s).transactionId(c.checkoutId).message(reason)
                    .reference(c.reference).build());
            return true;
        }
        return false;
    }

    /// The checkout completed: reads the payment for its amounts and card.
    /// The money has moved, so a failure to read it still reports approval.
    private void completed(final Checkout c, final String paymentId) {
        transport.send("GET", apiBase + "/v2/payments/" + Util.encodeUrl(paymentId), headers(), null, null,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        TerminalResult r = null;
                        if (status >= 200 && status < 300) {
                            try {
                                r = paymentResult(map(JSONParser.parseJSON(body == null ? "{}" : body)
                                        .get("payment")));
                            } catch (IOException e) {
                                r = null;
                            }
                        }
                        finish(c, r != null ? r : new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                .transactionId(paymentId).reference(c.reference).build());
                    }

                    @Override
                    public void onError(Throwable error) {
                        finish(c, new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                .transactionId(paymentId).reference(c.reference).build());
                    }
                });
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return paymentCall("/v2/payments/" + Util.encodeUrl(transactionId) + "/complete", "{}", transactionId,
                false);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return paymentCall("/v2/payments/" + Util.encodeUrl(transactionId) + "/cancel", "{}", transactionId,
                true);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        final String paymentId = request.getOriginalTransactionId();
        StringBuilder body = new StringBuilder();
        body.append("{\"idempotency_key\":").append(quote(nextKey()))
                .append(",\"payment_id\":").append(quote(paymentId))
                .append(",\"amount_money\":").append(money(request.getAmount(), request.getCurrency()));
        if (request.getReference() != null) {
            body.append(",\"reason\":").append(quote(request.getReference()));
        }
        body.append('}');
        send("POST", "/v2/refunds", body.toString(), 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                out.complete(refundResult(map(json.get("refund")), paymentId));
            }

            @Override
            void error(int status, String message) {
                if (status == 409) {
                    // An idempotent replay of a refund that may already have gone through.
                    out.error(new TerminalOutcomeUnknownException("The refund of " + paymentId
                            + " may already have been issued; check it before refunding again", paymentId));
                    return;
                }
                out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED).transactionId(paymentId)
                        .message(message).build());
            }

            @Override
            void lost(Throwable why) {
                out.error(new TerminalOutcomeUnknownException("Square's answer to the refund was lost; check "
                        + paymentId + " before retrying", paymentId));
            }
        });
        return out;
    }

    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        send("GET", "/v2/payments/" + Util.encodeUrl(reference), null, 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                TerminalResult r = paymentResult(map(json.get("payment")));
                if (r == null) {
                    out.error(new IOException("Square answered no payment"));
                } else {
                    out.complete(r);
                }
            }

            @Override
            void error(int status, String message) {
                out.error(new IOException(message));
            }

            @Override
            void lost(Throwable why) {
                out.error(why);
            }
        });
        return out;
    }

    /// Completes or cancels a payment; a lost answer is an unknown outcome.
    private AsyncResource<TerminalResult> paymentCall(String path, String body, final String paymentId,
            final boolean isReversal) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        send("POST", path, body, 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                TerminalResult r = paymentResult(map(json.get("payment")));
                if (r == null) {
                    r = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(paymentId).build();
                } else if (isReversal && r.getStatus() == TerminalResult.Status.CANCELED) {
                    // A canceled payment is a reversal that went through.
                    r = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(paymentId)
                            .amount(r.getApprovedAmount(), r.getCurrency()).reference(r.getReference()).build();
                }
                out.complete(r);
            }

            @Override
            void error(int status, String message) {
                out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED).transactionId(paymentId)
                        .message(message).build());
            }

            @Override
            void lost(Throwable why) {
                out.error(new TerminalOutcomeUnknownException("Square's answer was lost; check " + paymentId
                        + " before retrying", paymentId));
            }
        });
        return out;
    }

    /// Sends one request, repeating it (with the same body, hence the same
    /// idempotency key) while its answer is lost or Square is unavailable.
    private void send(final String method, final String path, final String body, final int attempt,
            final Answer answer) {
        transport.send(method, apiBase + path, headers(), body == null ? null : "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if ((status == 429 || status >= 500) && attempt < RETRIES) {
                            retry(method, path, body, attempt, answer);
                            return;
                        }
                        Map<String, Object> json;
                        try {
                            json = JSONParser.parseJSON(text == null ? "{}" : text);
                        } catch (IOException e) {
                            if (attempt < RETRIES) {
                                retry(method, path, body, attempt, answer);
                            } else {
                                answer.lost(e);
                            }
                            return;
                        }
                        if (status == 429 || status >= 500) {
                            answer.lost(new IOException("Square answered HTTP " + status));
                        } else if ((status < 200 || status >= 300) && attempt > 0 && "POST".equals(method)) {
                            // A retried POST refused (idempotency key in use, device
                            // busy with it) says nothing about the first attempt.
                            answer.lost(new IOException(errorMessage(json, status)));
                        } else if (status < 200 || status >= 300) {
                            answer.error(status, errorMessage(json, status));
                        } else {
                            answer.ok(json);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (attempt < RETRIES) {
                            retry(method, path, body, attempt, answer);
                        } else {
                            answer.lost(error);
                        }
                    }
                });
    }

    private void retry(final String method, final String path, final String body, final int attempt,
            final Answer answer) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                send(method, path, body, attempt + 1, answer);
            }
        });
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

    /// Maps a Square payment; null when there is none. Package-private for
    /// the tests.
    static TerminalResult paymentResult(Map<String, Object> payment) {
        if (payment == null) {
            return null;
        }
        String status = string(payment.get("status"));
        TerminalResult.Status s;
        if ("COMPLETED".equals(status) || "APPROVED".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("CANCELED".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else if ("FAILED".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else {
            // PENDING: Square has not decided.
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(payment.get("id")))
                .reference(string(payment.get("reference_id")));
        Map<String, Object> total = map(payment.get("total_money"));
        if (total == null) {
            total = map(payment.get("amount_money"));
        }
        if (total != null && total.get("amount") instanceof Number) {
            b.amount(((Number) total.get("amount")).longValue(), string(total.get("currency")));
        }
        Map<String, Object> tip = map(payment.get("tip_money"));
        if (tip != null && tip.get("amount") instanceof Number) {
            b.tip(((Number) tip.get("amount")).longValue());
        }
        Map<String, Object> details = map(payment.get("card_details"));
        if (details != null) {
            b.receipt(receipt(details));
            if (s == TerminalResult.Status.DECLINED) {
                b.message(string(details.get("status")));
            }
        }
        return b.build();
    }

    private static CardReceipt receipt(Map<String, Object> details) {
        CardReceipt r = new CardReceipt();
        Map<String, Object> card = map(details.get("card"));
        if (card != null) {
            r.setBrand(string(card.get("card_brand")));
            String last4 = string(card.get("last_4"));
            if (last4 != null) {
                r.setMaskedPan("**** **** **** " + last4);
            }
        }
        String entry = string(details.get("entry_method"));
        if ("CONTACTLESS".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
        } else if ("EMV".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CHIP);
        } else if ("SWIPED".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
        } else if ("KEYED".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MANUAL);
        }
        r.setAuthorizationCode(string(details.get("auth_result_code")));
        r.setApplicationId(string(details.get("application_identifier")));
        r.setApplicationLabel(string(details.get("application_name")));
        String cvm = string(details.get("verification_method"));
        if (cvm != null) {
            if (cvm.indexOf("PIN") >= 0) {
                r.setVerification(CardReceipt.Verification.PIN);
            } else if (cvm.indexOf("SIGNATURE") >= 0) {
                r.setVerification(CardReceipt.Verification.SIGNATURE);
            } else if ("NONE".equals(cvm)) {
                r.setVerification(CardReceipt.Verification.NONE);
            }
        }
        return r;
    }

    /// Maps a Square refund. Package-private for the tests.
    static TerminalResult refundResult(Map<String, Object> refund, String paymentId) {
        if (refund == null) {
            return new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(paymentId).build();
        }
        String status = string(refund.get("status"));
        TerminalResult.Status s;
        if ("COMPLETED".equals(status) || "PENDING".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("REJECTED".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else {
            s = TerminalResult.Status.FAILED;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(refund.get("id")))
                .message(status);
        Map<String, Object> m = map(refund.get("amount_money"));
        if (m != null && m.get("amount") instanceof Number) {
            b.amount(((Number) m.get("amount")).longValue(), string(m.get("currency")));
        }
        return b.build();
    }

    private void finish(Checkout c, TerminalResult r) {
        if (c.done) {
            return;
        }
        c.done = true;
        if (current == c) { //NOPMD CompareObjectsWithEquals - identity: is this still the checkout in flight
            current = null;
        }
        c.out.complete(r);
    }

    private void fail(Checkout c, Throwable t) {
        if (c.done) {
            return;
        }
        c.done = true;
        if (current == c) { //NOPMD CompareObjectsWithEquals - identity: is this still the checkout in flight
            current = null;
        }
        c.out.error(t);
    }

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        if (accessToken != null) {
            h.put("Authorization", "Bearer " + accessToken);
        }
        h.put("Square-Version", VERSION);
        return h;
    }

    private static String money(long amount, String currency) {
        return "{\"amount\":" + amount + ",\"currency\":" + quote(upper(currency)) + "}";
    }

    /// A key unique to this request: the clock, a counter and a random
    /// part, so two tills started in the same millisecond differ.
    private static String nextKey() {
        keyCounter++;
        return Long.toString(System.currentTimeMillis(), 36) + "-" + keyCounter + "-"
                + Long.toString((long) (Math.random() * Long.MAX_VALUE), 36);
    }

    private static String errorMessage(Map<String, Object> json, int status) {
        Object errors = json.get("errors");
        if (errors instanceof List && !((List<?>) errors).isEmpty()) {
            Map<String, Object> e = map(((List<?>) errors).get(0));
            if (e != null) {
                String detail = string(e.get("detail"));
                return detail != null ? detail : string(e.get("code"));
            }
        }
        return "Square answered HTTP " + status;
    }

    /// A JSON string literal.
    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                String hex = Integer.toHexString(c);
                b.append("\\u");
                for (int k = hex.length(); k < 4; k++) {
                    b.append('0');
                }
                b.append(hex);
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /// Upper-cases an ASCII token without consulting the locale.
    private static String upper(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - ('a' - 'A')) : c);
        }
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// One checkout's state. Package-private for the tests.
    static final class Checkout {
        final AsyncResource<TerminalResult> out;
        final String reference;
        String checkoutId;
        long giveUpAt;
        boolean cancelRequested;
        boolean done;

        Checkout(AsyncResource<TerminalResult> out, String reference) {
            this.out = out;
            this.reference = reference;
        }
    }

    /// What a request's final answer is: a 2xx JSON body, a 4xx refusal, or
    /// nothing usable after the retries.
    private abstract static class Answer {
        abstract void ok(Map<String, Object> json);

        abstract void error(int status, String message);

        abstract void lost(Throwable why);
    }

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "square".
    /// Its settings:
    ///
    /// - `deviceId`: the device ID pairing gave (required)
    /// - `accessToken`: the access token, or absent when your server adds it
    /// - `live`: "true" for production
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("square", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            SquareTerminal t = new SquareTerminal(s.require("deviceId"), s.get("accessToken"));
            t.setLive(s.getBoolean("live", false));
            return t;
        }
    }
}
