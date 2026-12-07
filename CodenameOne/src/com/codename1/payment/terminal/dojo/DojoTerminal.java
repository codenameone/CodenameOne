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
package com.codename1.payment.terminal.dojo;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalFactory;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/// A Dojo card machine, driven through Dojo's Pay at Counter API.
///
/// Each sale creates a payment intent, starts a terminal session for it on
/// the card machine and polls the session until the customer has paid or
/// it ended. It is plain HTTPS and JSON, so it works on every platform
/// with no native SDK.
///
/// #### Credentials
///
/// Dojo's API takes a secret key (`sk_sandbox_...` or `sk_prod_...`; the
/// key selects the environment), which must not ship in an app a customer
/// can install. Point [#setApiBase(String)] at your own server, which adds
/// the key and forwards the same paths to Dojo, and pass a null key. The
/// terminal endpoints also need the software house and reseller IDs Dojo
/// assigns ([#setPartnerIds(String, String)]).
///
/// ```java
/// String secretKey = null; // null: your server adds the key
/// DojoTerminal terminal = new DojoTerminal("tm_sandbox_65c5fe8a104a1222b2d8b968", secretKey);
/// terminal.setPartnerIds("softwareHouse1", "reseller1");
/// terminal.collect(new TerminalPaymentRequest(1250, "GBP").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales.
/// - Pre-authorizations (a manual-capture payment intent), then
///   [#capture(String, long, String)] captures them, releasing any
///   remainder to the cardholder.
/// - [#reverse(String)] reverses a payment intent.
/// - [#refund(TerminalRefundRequest)] refunds a payment intent through the
///   API, with no card needed.
/// - [#lookup(String)] reads a payment intent by its ID.
/// - [#cancel()] cancels the terminal session before a card is presented.
/// - [#verifySignature(boolean)] answers a signature check. Unanswered,
///   Dojo accepts the signature after 80 seconds.
///
/// Refunds carry an idempotency key and are repeated with it when their
/// answer is lost. Dojo documents no such key for starting a terminal
/// session or capturing, so those are never repeated: a lost answer is an
/// unknown outcome rather than a second charge.
public class DojoTerminal extends PaymentTerminal {
    private static final String API = "https://api.dojo.tech";
    /// The API version the Pay at Counter examples use.
    private static final String VERSION = "2024-02-05";
    /// Retries of a request whose answer was lost, where repeating it is safe.
    private static final int RETRIES = 3;
    private static int keyCounter;

    private final String terminalId;
    private final String secretKey;
    private String apiBase = API;
    private String softwareHouseId;
    private String resellerId;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// #### Parameters
    ///
    /// - `terminalId`: the card machine's terminal ID
    ///
    /// - `secretKey`: sent as `Authorization: Basic <key>`, as Dojo
    ///   specifies; may be null when your own server adds it
    public DojoTerminal(String terminalId, String secretKey) {
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        this.terminalId = terminalId;
        this.secretKey = secretKey;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the secret key.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, with no trailing slash
    public void setApiBase(String apiBase) {
        this.apiBase = apiBase;
    }

    /// The software house and reseller IDs the terminal endpoints require.
    /// In the sandbox they are `softwareHouse1` and `reseller1`.
    ///
    /// #### Parameters
    ///
    /// - `softwareHouseId`: the software house ID
    ///
    /// - `resellerId`: the reseller ID
    public void setPartnerIds(String softwareHouseId, String resellerId) {
        this.softwareHouseId = softwareHouseId;
        this.resellerId = resellerId;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// How often the terminal session is polled, in milliseconds.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long to keep polling a session before its outcome is reported
    /// unknown. Defaults to five minutes.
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
            out.error(new IllegalStateException("A payment is already in progress on " + terminalId));
            return out;
        }
        Sale s = new Sale(out, request.getReference(), request.isPreAuthorization());
        s.giveUpAt = System.currentTimeMillis() + maxWait;
        current = s;
        // Dojo requires a reference on every payment intent.
        String reference = request.getReference() != null ? request.getReference() : nextKey();
        String body = "{\"amount\":" + money(request.getAmount(), request.getCurrency())
                + ",\"reference\":" + quote(reference)
                + ",\"captureMode\":\"" + (request.isPreAuthorization() ? "Manual" : "Auto") + "\"}";
        // A payment intent moves no money by itself, so creating one may be
        // repeated, and losing it for good is a plain error.
        send("POST", "/payment-intents", body, null, RETRIES, new IntentAnswer(this, s));
        return out;
    }

    void intentCreated(Sale s, Map<String, Object> json) {
        String id = string(json.get("id"));
        if (id == null) {
            fail(s, new IOException("Dojo answered no payment intent ID"));
            return;
        }
        s.paymentIntentId = id;
        if (s.cancelRequested) {
            finish(s, new TerminalResult.Builder(TerminalResult.Status.CANCELED).transactionId(id)
                    .reference(s.reference).build());
            return;
        }
        String body = "{\"terminalId\":" + quote(terminalId) + ",\"details\":{\"sale\":{\"paymentIntentId\":"
                + quote(id) + "},\"sessionType\":\"Sale\"}}";
        send("POST", "/terminal-sessions", body, null, 0, new SessionAnswer(this, s));
    }

    void sessionCreated(Sale s, Map<String, Object> json) {
        String id = string(json.get("id"));
        if (id == null) {
            fail(s, new TerminalOutcomeUnknownException("Dojo started a session without an ID; check payment"
                    + " intent " + s.paymentIntentId + " before charging again", s.paymentIntentId));
            return;
        }
        s.sessionId = id;
        if (s.cancelRequested) {
            sendCancel(s);
        }
        schedulePoll(s);
    }

    @Override
    public void cancel() {
        Sale s = current;
        if (s == null || s.cancelRequested) {
            return;
        }
        s.cancelRequested = true;
        if (s.sessionId != null) {
            sendCancel(s);
        }
    }

    private void sendCancel(Sale s) {
        // The next poll reads the outcome.
        transport.send("PUT", apiBase + "/terminal-sessions/" + Util.encodeUrl(s.sessionId) + "/cancel",
                headers(true, null), "application/json", "{}", TerminalTransport.IGNORE);
    }

    /// Answers the signature check of the session in progress, when its
    /// status was `SignatureVerificationRequired`. Does nothing when no
    /// session is in progress.
    ///
    /// #### Parameters
    ///
    /// - `accepted`: true when the signature matches the card
    public void verifySignature(boolean accepted) {
        Sale s = current;
        if (s == null || s.sessionId == null) {
            return;
        }
        transport.send("PUT", apiBase + "/terminal-sessions/" + Util.encodeUrl(s.sessionId) + "/signature",
                headers(true, null), "application/json", "{\"accepted\":" + accepted + "}",
                TerminalTransport.IGNORE);
    }

    void schedulePoll(Sale s) {
        schedule(pollInterval, new PollTask(this, s));
    }

    void poll(Sale s) {
        if (s.done) {
            return;
        }
        if (System.currentTimeMillis() > s.giveUpAt) {
            fail(s, new TerminalOutcomeUnknownException("Dojo stopped answering about payment intent "
                    + s.paymentIntentId + "; check it before charging again", s.paymentIntentId));
            return;
        }
        transport.send("GET", apiBase + "/terminal-sessions/" + Util.encodeUrl(s.sessionId), headers(true, null),
                null, null, new PollCallback(this, s));
    }

    void polled(Sale s, int status, String body) {
        if (s.done) {
            return;
        }
        Map<String, Object> json = null;
        if (status >= 200 && status < 300) {
            try {
                json = JSONParser.parseJSON(body == null ? "{}" : body);
            } catch (IOException e) {
                json = null;
            }
        }
        if (json == null || !evaluate(s, string(json.get("status")))) {
            // Keep polling through errors and in-flight states.
            schedulePoll(s);
        }
    }

    /// Applies a terminal session status; true when it is final.
    /// Package-private for the tests.
    boolean evaluate(Sale s, String status) {
        if ("Captured".equals(status) || ("Authorized".equals(status) && s.manual)) {
            completed(s);
            return true;
        }
        TerminalResult.Status r = null;
        if ("Declined".equals(status)) {
            r = TerminalResult.Status.DECLINED;
        } else if ("Canceled".equals(status)) {
            r = TerminalResult.Status.CANCELED;
        } else if ("Expired".equals(status)) {
            r = s.cancelRequested ? TerminalResult.Status.CANCELED : TerminalResult.Status.FAILED;
        }
        if (r == null) {
            // InitiateRequested, Initiated, CancelRequested, the signature
            // states, and Authorized on an auto-capture sale (Captured
            // follows): still in flight.
            return false;
        }
        finish(s, new TerminalResult.Builder(r).transactionId(s.paymentIntentId).message(status)
                .reference(s.reference).build());
        return true;
    }

    /// The payment went through: reads the payment intent for its amounts
    /// and card. The money has moved, so a failure to read it still
    /// approves.
    private void completed(Sale s) {
        s.done = true;
        transport.send("GET", apiBase + "/payment-intents/" + Util.encodeUrl(s.paymentIntentId),
                headers(false, null), null, null, new CompletedCallback(this, s));
    }

    void settle(Sale s, TerminalResult read) {
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the sale in flight
            current = null;
        }
        if (read != null && read.isApproved()) {
            s.out.complete(read);
        } else {
            s.out.complete(new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                    .transactionId(s.paymentIntentId).reference(s.reference).build());
        }
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return intentCall("/payment-intents/" + Util.encodeUrl(transactionId) + "/captures",
                "{\"amount\":" + amount + "}", null, transactionId, amount, currency);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return intentCall("/payment-intents/" + Util.encodeUrl(transactionId) + "/reversal", "{}", null,
                transactionId, 0, null);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            // Dojo's unlinked refund session is documented without its
            // request layout, so it is not offered.
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        String id = request.getOriginalTransactionId();
        StringBuilder body = new StringBuilder();
        body.append("{\"amount\":").append(request.getAmount());
        if (request.getReference() != null) {
            body.append(",\"refundReason\":").append(quote(request.getReference()));
        }
        body.append('}');
        return intentCall("/payment-intents/" + Util.encodeUrl(id) + "/refunds", body.toString(), nextKey(), id,
                request.getAmount(), upper(request.getCurrency()));
    }

    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        send("GET", "/payment-intents/" + Util.encodeUrl(reference), null, null, RETRIES, new LookupAnswer(out));
        return out;
    }

    /// Captures, reverses or refunds; repeated only with an idempotency
    /// key, and a lost answer is an unknown outcome.
    private AsyncResource<TerminalResult> intentCall(String path, String body, String idempotencyKey,
            String paymentIntentId, long amount, String currency) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        send("POST", path, body, idempotencyKey, idempotencyKey != null ? RETRIES : 0,
                new IntentCallAnswer(out, paymentIntentId, amount, currency));
        return out;
    }

    void send(String method, String path, String body, String idempotencyKey, int retries, Answer answer) {
        boolean terminal = path.startsWith("/terminal-sessions");
        transport.send(method, apiBase + path, headers(terminal, idempotencyKey),
                body == null ? null : "application/json", body,
                new SendCallback(this, method, path, body, idempotencyKey, retries, answer));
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

    /// Maps a Dojo payment intent; null while it is only created.
    /// Package-private for the tests.
    static TerminalResult intentResult(Map<String, Object> intent) {
        if (intent == null) {
            return null;
        }
        String status = string(intent.get("status"));
        TerminalResult.Status s;
        if ("Captured".equals(status) || "Authorized".equals(status) || "Refunded".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("Canceled".equals(status) || "Reversed".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else {
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(intent.get("id")))
                .reference(string(intent.get("reference"))).message(status);
        Map<String, Object> total = map(intent.get("totalAmount"));
        if (total == null) {
            total = map(intent.get("amount"));
        }
        if (total != null && total.get("value") instanceof Number) {
            b.amount(((Number) total.get("value")).longValue(), string(total.get("currencyCode")));
        }
        Map<String, Object> tips = map(intent.get("tipsAmount"));
        if (tips != null && tips.get("value") instanceof Number) {
            b.tip(((Number) tips.get("value")).longValue());
        }
        Map<String, Object> details = map(intent.get("paymentDetails"));
        if (details != null) {
            b.receipt(receipt(details));
        }
        return b.build();
    }

    private static CardReceipt receipt(Map<String, Object> details) {
        CardReceipt r = new CardReceipt();
        r.setAuthorizationCode(string(details.get("authCode")));
        Map<String, Object> card = map(details.get("card"));
        if (card != null) {
            r.setBrand(string(card.get("cardType")));
            r.setMaskedPan(string(card.get("cardNumber")));
            String entry = string(card.get("entryMode"));
            if ("Contactless".equalsIgnoreCase(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
            } else if ("Chip".equalsIgnoreCase(entry) || "Icc".equalsIgnoreCase(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.CHIP);
            } else if ("Swipe".equalsIgnoreCase(entry) || "Magstripe".equalsIgnoreCase(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
            }
            String cvm = string(card.get("verificationMethod"));
            if ("Pin".equalsIgnoreCase(cvm)) {
                r.setVerification(CardReceipt.Verification.PIN);
            } else if ("Signature".equalsIgnoreCase(cvm)) {
                r.setVerification(CardReceipt.Verification.SIGNATURE);
            } else if ("None".equalsIgnoreCase(cvm)) {
                r.setVerification(CardReceipt.Verification.NONE);
            }
        }
        return r;
    }

    void finish(Sale s, TerminalResult r) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the sale in flight
            current = null;
        }
        s.out.complete(r);
    }

    void fail(Sale s, Throwable t) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the sale in flight
            current = null;
        }
        s.out.error(t);
    }

    private Map<String, String> headers(boolean terminal, String idempotencyKey) {
        Map<String, String> h = new HashMap<String, String>();
        if (secretKey != null) {
            h.put("Authorization", "Basic " + secretKey);
        }
        h.put("version", VERSION);
        h.put("Accept", "application/json");
        if (terminal) {
            if (softwareHouseId != null) {
                h.put("software-house-id", softwareHouseId);
            }
            if (resellerId != null) {
                h.put("reseller-id", resellerId);
            }
        }
        if (idempotencyKey != null) {
            h.put("IdempotencyKey", idempotencyKey);
        }
        return h;
    }

    private static String money(long amount, String currency) {
        return "{\"value\":" + amount + ",\"currencyCode\":" + quote(upper(currency)) + "}";
    }

    /// A key unique to this request: the clock, a counter and a random
    /// part, so two tills started in the same millisecond differ.
    private static String nextKey() {
        keyCounter++;
        return Long.toString(System.currentTimeMillis(), 36) + "-" + keyCounter + "-"
                + Long.toString((long) (Math.random() * Long.MAX_VALUE), 36);
    }

    /// Dojo's error bodies are not specified for these endpoints, so the
    /// common fields are tried before the HTTP status.
    static String errorMessage(Map<String, Object> json, int status) {
        String[] keys = {"message", "detail", "title"};
        for (String k : keys) {
            if (string(json.get(k)) != null) {
                return string(json.get(k));
            }
        }
        return "Dojo answered HTTP " + status;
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
    static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// One sale's state. Package-private for the tests.
    static final class Sale {
        final AsyncResource<TerminalResult> out;
        final String reference;
        final boolean manual;
        String paymentIntentId;
        String sessionId;
        long giveUpAt;
        boolean cancelRequested;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String reference, boolean manual) {
            this.out = out;
            this.reference = reference;
            this.manual = manual;
        }
    }

    /// What a request's final answer is: a 2xx JSON body, a 4xx refusal, or
    /// nothing usable.
    abstract static class Answer {
        abstract void ok(Map<String, Object> json);

        abstract void error(int status, String message);

        abstract void lost(Throwable why);
    }

    private static final class IntentAnswer extends Answer {
        private final DojoTerminal t;
        private final Sale s;

        IntentAnswer(DojoTerminal t, Sale s) {
            this.t = t;
            this.s = s;
        }

        @Override
        void ok(Map<String, Object> json) {
            t.intentCreated(s, json);
        }

        @Override
        void error(int status, String message) {
            t.fail(s, new IOException(message));
        }

        @Override
        void lost(Throwable why) {
            // No session was started, so nothing can be charged.
            IOException e = new IOException("Dojo did not answer the payment intent");
            e.initCause(why);
            t.fail(s, e);
        }
    }

    private static final class SessionAnswer extends Answer {
        private final DojoTerminal t;
        private final Sale s;

        SessionAnswer(DojoTerminal t, Sale s) {
            this.t = t;
            this.s = s;
        }

        @Override
        void ok(Map<String, Object> json) {
            t.sessionCreated(s, json);
        }

        @Override
        void error(int status, String message) {
            t.fail(s, new IOException(message));
        }

        @Override
        void lost(Throwable why) {
            // The session may be on the card machine: the customer can pay it.
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("Dojo's answer was lost;"
                    + " the payment may be on the card machine. Check payment intent " + s.paymentIntentId
                    + " before charging again", s.paymentIntentId);
            e.initCause(why);
            t.fail(s, e);
        }
    }

    private static final class IntentCallAnswer extends Answer {
        private final AsyncResource<TerminalResult> out;
        private final String id;
        private final long amount;
        private final String currency;

        IntentCallAnswer(AsyncResource<TerminalResult> out, String id, long amount, String currency) {
            this.out = out;
            this.id = id;
            this.amount = amount;
            this.currency = currency;
        }

        @Override
        void ok(Map<String, Object> json) {
            TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(id)
                    .message(string(json.get("message")));
            if (currency != null) {
                b.amount(amount, currency);
            }
            out.complete(b.build());
        }

        @Override
        void error(int status, String message) {
            out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED).transactionId(id)
                    .message(message).build());
        }

        @Override
        void lost(Throwable why) {
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("Dojo's answer was lost;"
                    + " check " + id + " before retrying", id);
            e.initCause(why);
            out.error(e);
        }
    }

    private static final class LookupAnswer extends Answer {
        private final AsyncResource<TerminalResult> out;

        LookupAnswer(AsyncResource<TerminalResult> out) {
            this.out = out;
        }

        @Override
        void ok(Map<String, Object> json) {
            TerminalResult r = intentResult(json);
            if (r == null) {
                out.error(new IOException("That payment intent has not been paid"));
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
    }

    private static final class SendCallback implements TerminalTransport.Callback {
        private final DojoTerminal t;
        private final String method;
        private final String path;
        private final String body;
        private final String idempotencyKey;
        private final int retries;
        private final Answer answer;

        SendCallback(DojoTerminal t, String method, String path, String body, String idempotencyKey,
                int retries, Answer answer) {
            this.t = t;
            this.method = method;
            this.path = path;
            this.body = body;
            this.idempotencyKey = idempotencyKey;
            this.retries = retries;
            this.answer = answer;
        }

        private boolean retry() {
            if (retries <= 0) {
                return false;
            }
            t.schedule(t.pollInterval, new RetryTask(this));
            return true;
        }

        void resend() {
            t.send(method, path, body, idempotencyKey, retries - 1, answer);
        }

        @Override
        public void onResponse(int status, String text) {
            if ((status == 429 || status >= 500) && retry()) {
                return;
            }
            Map<String, Object> json;
            try {
                json = JSONParser.parseJSON(text == null || text.length() == 0 ? "{}" : text);
            } catch (IOException e) {
                if (!retry()) {
                    answer.lost(e);
                }
                return;
            }
            if (status == 429 || status >= 500) {
                answer.lost(new IOException("Dojo answered HTTP " + status));
            } else if ((status < 200 || status >= 300) && "POST".equals(method) && retries < RETRIES
                    && (idempotencyKey != null || "/payment-intents".equals(path))) {
                // A retried POST refused (key in use) says nothing about the
                // first attempt, which may have gone through.
                answer.lost(new IOException(errorMessage(json, status)));
            } else if (status < 200 || status >= 300) {
                answer.error(status, errorMessage(json, status));
            } else {
                answer.ok(json);
            }
        }

        @Override
        public void onError(Throwable error) {
            if (!retry()) {
                answer.lost(error);
            }
        }
    }

    private static final class RetryTask implements Runnable {
        private final SendCallback callback;

        RetryTask(SendCallback callback) {
            this.callback = callback;
        }

        @Override
        public void run() {
            callback.resend();
        }
    }

    private static final class PollTask implements Runnable {
        private final DojoTerminal t;
        private final Sale s;

        PollTask(DojoTerminal t, Sale s) {
            this.t = t;
            this.s = s;
        }

        @Override
        public void run() {
            t.poll(s);
        }
    }

    private static final class PollCallback implements TerminalTransport.Callback {
        private final DojoTerminal t;
        private final Sale s;

        PollCallback(DojoTerminal t, Sale s) {
            this.t = t;
            this.s = s;
        }

        @Override
        public void onResponse(int status, String body) {
            t.polled(s, status, body);
        }

        @Override
        public void onError(Throwable error) {
            if (!s.done) {
                t.schedulePoll(s);
            }
        }
    }

    private static final class CompletedCallback implements TerminalTransport.Callback {
        private final DojoTerminal t;
        private final Sale s;

        CompletedCallback(DojoTerminal t, Sale s) {
            this.t = t;
            this.s = s;
        }

        @Override
        public void onResponse(int status, String body) {
            TerminalResult r = null;
            if (status >= 200 && status < 300) {
                try {
                    r = intentResult(JSONParser.parseJSON(body == null ? "{}" : body));
                } catch (IOException e) {
                    r = null;
                }
            }
            t.settle(s, r);
        }

        @Override
        public void onError(Throwable error) {
            t.settle(s, null);
        }
    }

    /// Registers this provider with [TerminalRegistry] as "dojo". Its
    /// settings:
    ///
    /// - `terminalId`: the card machine's terminal ID (required)
    /// - `secretKey`: the secret key, or absent when your server adds it
    /// - `softwareHouseId` and `resellerId`: the partner IDs Dojo assigned
    /// - `apiBase`: your server's base URL, when it forwards to Dojo
    public static void register() {
        TerminalRegistry.register("dojo", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            DojoTerminal t = new DojoTerminal(s.require("terminalId"), s.get("secretKey"));
            t.setPartnerIds(s.get("softwareHouseId"), s.get("resellerId"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
