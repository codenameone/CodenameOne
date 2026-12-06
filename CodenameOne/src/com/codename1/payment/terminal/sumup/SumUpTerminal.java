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
package com.codename1.payment.terminal.sumup;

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

/// A SumUp Solo reader, driven through SumUp's Cloud API.
///
/// Each sale creates a reader checkout on the paired Solo and polls it
/// until the customer has paid, the payment failed or it was terminated.
/// It is plain HTTPS and JSON, so it works on every platform with no
/// native SDK.
///
/// #### Credentials
///
/// SumUp's API takes an API key, which must not ship in an app a customer
/// can install. Point [#setApiBase(String)] at your own server, which adds
/// the key and forwards the same paths to SumUp, and pass a null key.
///
/// ```java
/// String apiKey = null; // null: your server adds the key
/// SumUpTerminal terminal = new SumUpTerminal("MH4H92C7", "rdr_3MSAFM23CK82VSTT4BN6RWSQ65", apiKey);
/// terminal.collect(new TerminalPaymentRequest(1250, "EUR").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales, with the reader offering three tip rates when the request asks
///   for a tip ([#setTipRates(double, double, double)]).
/// - [#cancel()] terminates the checkout while the reader still waits for
///   the card.
/// - [#refund(TerminalRefundRequest)] refunds a transaction by its ID.
/// - [#lookup(String)] reads a transaction by its ID.
/// - [#getReaderStatus()] reads the reader's last known status.
///
/// SumUp also posts the outcome (`solo.transaction.updated`) to a
/// `return_url`. When your server receives it, hand the body to
/// [#onTransactionUpdated(String)] to settle the sale without waiting for
/// the next poll.
///
/// SumUp documents no idempotency key for creating a checkout or a refund,
/// so neither is ever repeated: a lost answer is reported as an unknown
/// outcome rather than risking a second charge.
public class SumUpTerminal extends PaymentTerminal {
    private static final String API = "https://api.sumup.com";
    /// Retries of a read whose answer was lost.
    private static final int RETRIES = 3;

    private final String merchantCode;
    private final String readerId;
    private final String apiKey;
    private String apiBase = API;
    private String returnUrl;
    private String affiliateAppId;
    private String affiliateKey;
    private double[] tipRates = {0.05, 0.10, 0.15};
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1500;
    private long maxWait = 5 * 60 * 1000L;
    private Checkout current;

    /// #### Parameters
    ///
    /// - `merchantCode`: the SumUp merchant code
    ///
    /// - `readerId`: the paired reader's ID
    ///
    /// - `apiKey`: sent as a bearer token; may be null when your own server
    ///   adds it
    public SumUpTerminal(String merchantCode, String readerId, String apiKey) {
        if (merchantCode == null || merchantCode.length() == 0) {
            throw new IllegalArgumentException("merchantCode");
        }
        if (readerId == null || readerId.length() == 0) {
            throw new IllegalArgumentException("readerId");
        }
        this.merchantCode = merchantCode;
        this.readerId = readerId;
        this.apiKey = apiKey;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the API key.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, with no trailing slash
    public void setApiBase(String apiBase) {
        this.apiBase = apiBase;
    }

    /// The public HTTPS URL SumUp posts each checkout's outcome to, or null
    /// (the default) to rely on polling alone.
    ///
    /// #### Parameters
    ///
    /// - `returnUrl`: the webhook URL
    public void setReturnUrl(String returnUrl) {
        this.returnUrl = returnUrl;
    }

    /// Your affiliate application ID and key, sent with every checkout.
    ///
    /// #### Parameters
    ///
    /// - `appId`: the application ID from SumUp's Affiliate Keys page
    ///
    /// - `key`: the affiliate key
    public void setAffiliate(String appId, String key) {
        this.affiliateAppId = appId;
        this.affiliateKey = key;
    }

    /// The three tip rates the reader offers when a request asks for a tip,
    /// as fractions between 0.01 and 1. Defaults to 5, 10 and 15 percent.
    ///
    /// #### Parameters
    ///
    /// - `low`: the first rate
    ///
    /// - `middle`: the second rate
    ///
    /// - `high`: the third rate
    public void setTipRates(double low, double middle, double high) {
        this.tipRates = new double[] {low, middle, high};
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// How often the checkout is polled, in milliseconds.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long to keep polling a checkout before its outcome is reported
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
            case REFUND:
            case LOOKUP:
            case TIPPING:
            case RECEIPT_DATA:
                return true;
            default:
                return false;
        }
    }

    private String merchantPath() {
        return "/merchants/" + Util.encodeUrl(merchantCode);
    }

    private String readerPath() {
        return "/v0.1" + merchantPath() + "/readers/" + Util.encodeUrl(readerId);
    }

    private String transactionByClientId(String clientId) {
        return "/v2.1" + merchantPath() + "/transactions?client_transaction_id=" + Util.encodeUrl(clientId);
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
        Checkout c = new Checkout(out, request.getReference(), request.getAmount(),
                upper(request.getCurrency()));
        c.giveUpAt = System.currentTimeMillis() + maxWait;
        current = c;
        StringBuilder body = new StringBuilder();
        body.append("{\"total_amount\":{\"currency\":").append(quote(c.currency))
                .append(",\"value\":").append(request.getAmount()).append('}');
        if (request.getReference() != null) {
            body.append(",\"description\":").append(quote(request.getReference()));
        }
        if (returnUrl != null) {
            body.append(",\"return_url\":").append(quote(returnUrl));
        }
        if (request.isAskForTip()) {
            body.append(",\"tip_rates\":[").append(tipRates[0]).append(',').append(tipRates[1]).append(',')
                    .append(tipRates[2]).append(']');
        }
        if (affiliateAppId != null && affiliateKey != null) {
            body.append(",\"affiliate\":{\"app_id\":").append(quote(affiliateAppId))
                    .append(",\"key\":").append(quote(affiliateKey));
            if (request.getReference() != null) {
                body.append(",\"foreign_transaction_id\":").append(quote(request.getReference()));
            }
            body.append('}');
        }
        body.append('}');
        send("POST", readerPath() + "/checkout", body.toString(), 0, new CreateAnswer(this, c));
        return out;
    }

    void created(Checkout c, Map<String, Object> json) {
        Map<String, Object> data = map(json.get("data"));
        String clientId = data == null ? null : string(data.get("client_transaction_id"));
        if (clientId == null) {
            // Accepted but unidentifiable: the reader may be showing it.
            fail(c, new TerminalOutcomeUnknownException("SumUp accepted the checkout without an ID; check the"
                    + " reader before charging again", null));
            return;
        }
        c.clientTransactionId = clientId;
        c.checkoutId = string(data.get("checkout_id"));
        if (c.cancelRequested) {
            sendTerminate();
        }
        schedulePoll(c);
    }

    @Override
    public void cancel() {
        Checkout c = current;
        if (c == null || c.cancelRequested) {
            return;
        }
        c.cancelRequested = true;
        if (c.clientTransactionId != null) {
            sendTerminate();
        }
    }

    private void sendTerminate() {
        // SumUp confirms nothing; the next poll reads the outcome.
        transport.send("POST", apiBase + readerPath() + "/terminate", headers(), "application/json", "{}",
                TerminalTransport.IGNORE);
    }

    /// Reads the reader's last known status, as SumUp answers it (the
    /// object under `data`).
    ///
    /// #### Returns
    ///
    /// the status object
    public AsyncResource<Map<String, Object>> getReaderStatus() {
        AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        send("GET", readerPath() + "/status", null, RETRIES, new StatusAnswer(out));
        return out;
    }

    /// Delivers a `solo.transaction.updated` webhook body that your server
    /// received at the return URL. It settles the checkout in progress when
    /// the client transaction ID matches, and is ignored otherwise.
    ///
    /// #### Parameters
    ///
    /// - `json`: the webhook's JSON body
    public void onTransactionUpdated(String json) {
        Checkout c = current;
        if (c == null || c.done || c.clientTransactionId == null || json == null) {
            return;
        }
        Map<String, Object> event;
        try {
            event = JSONParser.parseJSON(json);
        } catch (IOException e) {
            return;
        }
        Map<String, Object> payload = map(event.get("payload"));
        if (payload == null || !c.clientTransactionId.equals(string(payload.get("client_transaction_id")))) {
            return;
        }
        evaluate(c, string(payload.get("status")), string(payload.get("failure_reason")));
    }

    void schedulePoll(Checkout c) {
        schedule(pollInterval, new PollTask(this, c));
    }

    void poll(Checkout c) {
        if (c.done) {
            return;
        }
        if (System.currentTimeMillis() > c.giveUpAt) {
            fail(c, new TerminalOutcomeUnknownException("SumUp stopped answering about transaction "
                    + c.clientTransactionId + "; check it before charging again", c.clientTransactionId));
            return;
        }
        String path = c.checkoutId != null
                ? readerPath() + "/checkout/" + Util.encodeUrl(c.checkoutId)
                : transactionByClientId(c.clientTransactionId);
        transport.send("GET", apiBase + path, headers(), null, null, new PollCallback(this, c));
    }

    void polled(Checkout c, int status, String body) {
        if (c.done) {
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
        boolean decided = false;
        if (json != null) {
            Map<String, Object> data = map(json.get("data"));
            if (data != null) {
                decided = evaluate(c, string(data.get("status")), string(data.get("payment_failure_reason")));
            } else {
                decided = evaluate(c, string(json.get("status")), null);
            }
        }
        if (!decided && !c.done) {
            // Keep polling through errors and pending answers.
            schedulePoll(c);
        }
    }

    /// Applies a checkout, transaction or webhook status; true when it is
    /// final. Package-private for the tests.
    boolean evaluate(Checkout c, String status, String reason) {
        if (status == null || c.done) {
            return c.done;
        }
        if ("successful".equalsIgnoreCase(status)) {
            completed(c);
            return true;
        }
        if ("failed".equalsIgnoreCase(status)) {
            // A terminated checkout also reports failed. Either way SumUp
            // says no money moved.
            TerminalResult.Status s = c.cancelRequested ? TerminalResult.Status.CANCELED
                    : TerminalResult.Status.DECLINED;
            finish(c, new TerminalResult.Builder(s).transactionId(c.clientTransactionId).message(reason)
                    .reference(c.reference).build());
            return true;
        }
        if ("cancelled".equalsIgnoreCase(status) || "canceled".equalsIgnoreCase(status)) {
            finish(c, new TerminalResult.Builder(TerminalResult.Status.CANCELED)
                    .transactionId(c.clientTransactionId).message(reason).reference(c.reference).build());
            return true;
        }
        return false;
    }

    /// The payment went through: reads the transaction for its card and
    /// tip. The money has moved, so a failure to read it still approves.
    private void completed(Checkout c) {
        c.done = true;
        transport.send("GET", apiBase + transactionByClientId(c.clientTransactionId), headers(), null, null,
                new CompletedCallback(this, c));
    }

    void settle(Checkout c, TerminalResult read) {
        if (current == c) { //NOPMD CompareObjectsWithEquals - identity: is this still the checkout in flight
            current = null;
        }
        if (read != null && read.isApproved()) {
            c.out.complete(new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                    .transactionId(read.getTransactionId()).amount(c.amount + read.getTipAmount(), c.currency)
                    .tip(read.getTipAmount()).reference(c.reference).receipt(read.getReceipt()).build());
        } else {
            c.out.complete(new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                    .transactionId(c.clientTransactionId).amount(c.amount, c.currency).reference(c.reference)
                    .build());
        }
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        String txn = request.getOriginalTransactionId();
        send("POST", "/v1.0" + merchantPath() + "/payments/" + Util.encodeUrl(txn) + "/refunds",
                "{\"amount\":" + request.getAmount() + "}", 0,
                new RefundAnswer(out, txn, request.getAmount(), upper(request.getCurrency())));
        return out;
    }

    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        send("GET", "/v2.1" + merchantPath() + "/transactions?id=" + Util.encodeUrl(reference), null, RETRIES,
                new LookupAnswer(out));
        return out;
    }

    /// Sends one request. Only reads are repeated while their answer is
    /// lost; SumUp documents no idempotency key for its writes.
    void send(String method, String path, String body, int retries, Answer answer) {
        int r = "GET".equals(method) ? retries : 0;
        transport.send(method, apiBase + path, headers(), body == null ? null : "application/json", body,
                new SendCallback(this, method, path, body, r, answer));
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

    /// Maps a SumUp transaction; null while it is still pending.
    /// Package-private for the tests.
    static TerminalResult transactionResult(Map<String, Object> t) {
        if (t == null) {
            return null;
        }
        String status = string(t.get("status"));
        TerminalResult.Status s;
        if ("SUCCESSFUL".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("CANCELLED".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else if ("FAILED".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("REFUNDED".equals(status)) {
            // The card was charged and later refunded.
            s = TerminalResult.Status.APPROVED;
        } else {
            return null;
        }
        String currency = string(t.get("currency"));
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(t.get("id")))
                .message(status);
        if (t.get("amount") instanceof Number) {
            b.amount(minor(((Number) t.get("amount")).doubleValue(), currency), currency);
        }
        if (t.get("tip_amount") instanceof Number) {
            b.tip(minor(((Number) t.get("tip_amount")).doubleValue(), currency));
        }
        b.receipt(receipt(t));
        return b.build();
    }

    /// SumUp reports transaction amounts in major units. Its API reference
    /// names CLP, COP and HUF as the zero-decimal currencies; every other
    /// one is taken to have two.
    private static long minor(double major, String currency) {
        boolean zero = "CLP".equals(currency) || "COP".equals(currency) || "HUF".equals(currency);
        return Math.round(zero ? major : major * 100);
    }

    private static CardReceipt receipt(Map<String, Object> t) {
        CardReceipt r = new CardReceipt();
        Map<String, Object> card = map(t.get("card"));
        if (card != null) {
            r.setBrand(string(card.get("type")));
            String last4 = string(card.get("last_4_digits"));
            if (last4 != null) {
                r.setMaskedPan("**** **** **** " + last4);
            }
        }
        String entry = string(t.get("entry_mode"));
        if ("contactless".equalsIgnoreCase(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
        } else if ("chip".equalsIgnoreCase(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CHIP);
        } else if ("magstripe".equalsIgnoreCase(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
        } else if ("manual entry".equalsIgnoreCase(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MANUAL);
        }
        String cvm = string(t.get("verification_method"));
        if (cvm != null) {
            if (cvm.indexOf("PIN") >= 0) {
                r.setVerification(CardReceipt.Verification.PIN);
            } else if ("signature".equalsIgnoreCase(cvm)) {
                r.setVerification(CardReceipt.Verification.SIGNATURE);
            } else if ("none".equalsIgnoreCase(cvm)) {
                r.setVerification(CardReceipt.Verification.NONE);
            }
        }
        r.setAuthorizationCode(string(t.get("auth_code")));
        return r;
    }

    void finish(Checkout c, TerminalResult r) {
        if (c.done) {
            return;
        }
        c.done = true;
        if (current == c) { //NOPMD CompareObjectsWithEquals - identity: is this still the checkout in flight
            current = null;
        }
        c.out.complete(r);
    }

    void fail(Checkout c, Throwable t) {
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
        if (apiKey != null) {
            h.put("Authorization", "Bearer " + apiKey);
        }
        return h;
    }

    static String errorMessage(Map<String, Object> json, int status) {
        Map<String, Object> errors = map(json.get("errors"));
        if (errors != null && string(errors.get("detail")) != null) {
            return string(errors.get("detail"));
        }
        if (string(json.get("detail")) != null) {
            return string(json.get("detail"));
        }
        if (string(json.get("title")) != null) {
            return string(json.get("title"));
        }
        return "SumUp answered HTTP " + status;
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

    /// One checkout's state. Package-private for the tests.
    static final class Checkout {
        final AsyncResource<TerminalResult> out;
        final String reference;
        final long amount;
        final String currency;
        String clientTransactionId;
        String checkoutId;
        long giveUpAt;
        boolean cancelRequested;
        boolean done;

        Checkout(AsyncResource<TerminalResult> out, String reference, long amount, String currency) {
            this.out = out;
            this.reference = reference;
            this.amount = amount;
            this.currency = currency;
        }
    }

    /// What a request's final answer is: a 2xx JSON body, a 4xx refusal, or
    /// nothing usable.
    abstract static class Answer {
        abstract void ok(Map<String, Object> json);

        abstract void error(int status, String message);

        abstract void lost(Throwable why);
    }

    private static final class CreateAnswer extends Answer {
        private final SumUpTerminal t;
        private final Checkout c;

        CreateAnswer(SumUpTerminal t, Checkout c) {
            this.t = t;
            this.c = c;
        }

        @Override
        void ok(Map<String, Object> json) {
            t.created(c, json);
        }

        @Override
        void error(int status, String message) {
            t.fail(c, new IOException(message));
        }

        @Override
        void lost(Throwable why) {
            // The checkout may be on the reader: the customer can pay it.
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("SumUp's answer was lost;"
                    + " the checkout may be on the reader. Check it in SumUp before charging again", null);
            e.initCause(why);
            t.fail(c, e);
        }
    }

    private static final class StatusAnswer extends Answer {
        private final AsyncResource<Map<String, Object>> out;

        StatusAnswer(AsyncResource<Map<String, Object>> out) {
            this.out = out;
        }

        @Override
        void ok(Map<String, Object> json) {
            Map<String, Object> data = map(json.get("data"));
            out.complete(data != null ? data : json);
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

    private static final class RefundAnswer extends Answer {
        private final AsyncResource<TerminalResult> out;
        private final String txn;
        private final long amount;
        private final String currency;

        RefundAnswer(AsyncResource<TerminalResult> out, String txn, long amount, String currency) {
            this.out = out;
            this.txn = txn;
            this.amount = amount;
            this.currency = currency;
        }

        @Override
        void ok(Map<String, Object> json) {
            // SumUp answers 201 with an empty object: the refund was accepted.
            out.complete(new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(txn)
                    .amount(amount, currency).build());
        }

        @Override
        void error(int status, String message) {
            out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED).transactionId(txn)
                    .message(message).build());
        }

        @Override
        void lost(Throwable why) {
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("SumUp's answer to the refund"
                    + " was lost; check " + txn + " before retrying", txn);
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
            TerminalResult r = transactionResult(json);
            if (r == null) {
                out.error(new IOException("SumUp has no final outcome for that transaction yet"));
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
        private final SumUpTerminal t;
        private final String method;
        private final String path;
        private final String body;
        private final int retries;
        private final Answer answer;

        SendCallback(SumUpTerminal t, String method, String path, String body, int retries, Answer answer) {
            this.t = t;
            this.method = method;
            this.path = path;
            this.body = body;
            this.retries = retries;
            this.answer = answer;
        }

        private boolean retry() {
            if (retries <= 0) {
                return false;
            }
            t.schedule(t.pollInterval, new RetryTask(t, method, path, body, retries - 1, answer));
            return true;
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
                answer.lost(new IOException("SumUp answered HTTP " + status));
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
        private final SumUpTerminal t;
        private final String method;
        private final String path;
        private final String body;
        private final int retries;
        private final Answer answer;

        RetryTask(SumUpTerminal t, String method, String path, String body, int retries, Answer answer) {
            this.t = t;
            this.method = method;
            this.path = path;
            this.body = body;
            this.retries = retries;
            this.answer = answer;
        }

        @Override
        public void run() {
            t.send(method, path, body, retries, answer);
        }
    }

    private static final class PollTask implements Runnable {
        private final SumUpTerminal t;
        private final Checkout c;

        PollTask(SumUpTerminal t, Checkout c) {
            this.t = t;
            this.c = c;
        }

        @Override
        public void run() {
            t.poll(c);
        }
    }

    private static final class PollCallback implements TerminalTransport.Callback {
        private final SumUpTerminal t;
        private final Checkout c;

        PollCallback(SumUpTerminal t, Checkout c) {
            this.t = t;
            this.c = c;
        }

        @Override
        public void onResponse(int status, String body) {
            t.polled(c, status, body);
        }

        @Override
        public void onError(Throwable error) {
            if (!c.done) {
                t.schedulePoll(c);
            }
        }
    }

    private static final class CompletedCallback implements TerminalTransport.Callback {
        private final SumUpTerminal t;
        private final Checkout c;

        CompletedCallback(SumUpTerminal t, Checkout c) {
            this.t = t;
            this.c = c;
        }

        @Override
        public void onResponse(int status, String body) {
            TerminalResult r = null;
            if (status >= 200 && status < 300) {
                try {
                    r = transactionResult(JSONParser.parseJSON(body == null ? "{}" : body));
                } catch (IOException e) {
                    r = null;
                }
            }
            t.settle(c, r);
        }

        @Override
        public void onError(Throwable error) {
            t.settle(c, null);
        }
    }

    /// Registers this provider with [TerminalRegistry] as "sumup". Its
    /// settings:
    ///
    /// - `merchantCode`: the SumUp merchant code (required)
    /// - `readerId`: the paired reader's ID (required)
    /// - `apiKey`: the API key, or absent when your server adds it
    /// - `apiBase`: your server's base URL, when it forwards to SumUp
    /// - `returnUrl`: the webhook URL SumUp posts outcomes to
    /// - `affiliateAppId` and `affiliateKey`: your affiliate credentials
    public static void register() {
        TerminalRegistry.register("sumup", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            SumUpTerminal t = new SumUpTerminal(s.require("merchantCode"), s.require("readerId"),
                    s.get("apiKey"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            t.setReturnUrl(s.get("returnUrl"));
            t.setAffiliate(s.get("affiliateAppId"), s.get("affiliateKey"));
            return t;
        }
    }
}
