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
package com.codename1.payment.terminal.mollie;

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

/// A Mollie point-of-sale terminal, driven through Mollie's Payments API.
///
/// Each sale creates a `pointofsale` payment for the terminal and polls it
/// until Mollie reports a final state. It is plain HTTPS and JSON, so it
/// works on every platform with no native SDK.
///
/// #### Credentials
///
/// Mollie's API takes an API key, which must not ship in an app a customer
/// can install. Pass null and point [#setApiBase(String)] at your own
/// server, which adds the key and forwards the same paths to Mollie. Test
/// and live mode follow the key.
///
/// ```java
/// String apiKey = null; // null: your server adds the key
/// MollieTerminal terminal = new MollieTerminal("term_7MgL4wea46qkRcoTZjWEH", apiKey);
/// terminal.collect(new TerminalPaymentRequest(1250, "EUR").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales.
/// - [#cancel()] asks Mollie to cancel the open payment; Mollie decides
///   whether it still can, and the next poll reads what happened.
/// - [#refund(TerminalRefundRequest)] refunds a payment by its ID.
/// - [#lookup(String)] reads a payment by its ID.
///
/// Creating a payment or a refund carries an `Idempotency-Key` and is
/// repeated with the same key when its answer is lost, so a retry can never
/// charge twice. Pre-authorizations, tips and cashback are not offered for
/// terminals in Mollie's documentation and are not supported.
public class MollieTerminal extends PaymentTerminal {
    private static final String API = "https://api.mollie.com";
    /// Retries of a request whose answer was lost, with the same key.
    private static final int RETRIES = 3;
    private static int keyCounter;

    private final String terminalId;
    private final String apiKey;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// #### Parameters
    ///
    /// - `terminalId`: the terminal's ID (`term_...`)
    ///
    /// - `apiKey`: sent as a bearer token; may be null when your own server
    ///   adds it
    public MollieTerminal(String terminalId, String apiKey) {
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        this.terminalId = terminalId;
        this.apiKey = apiKey;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the API key.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, without `/v2` and with no trailing slash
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

    /// How often the payment is polled, in milliseconds. Defaults to one
    /// second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a payment may stay open before it is reported as an unknown
    /// outcome. Defaults to five minutes.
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
        if (request.getTipAmount() > 0) {
            out.error(new UnsupportedOperationException("This terminal does not support " + TerminalOperation.TIPPING));
            return out;
        }
        if (current != null) {
            out.error(new IllegalStateException("A payment is already in progress on " + terminalId));
            return out;
        }
        final Sale s = new Sale(out, request.getReference());
        s.giveUpAt = System.currentTimeMillis() + maxWait;
        current = s;
        String description = request.getReference() != null ? request.getReference() : "Payment";
        String body = "{\"amount\":" + money(request.getAmount(), request.getCurrency())
                + ",\"description\":" + quote(description)
                + ",\"method\":\"pointofsale\",\"terminalId\":" + quote(terminalId) + "}";
        send("POST", "/v2/payments", body, nextKey(), 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                String id = string(json.get("id"));
                if (id == null) {
                    fail(s, new TerminalOutcomeUnknownException("Mollie answered no payment ID; check the"
                            + " terminal before charging again", null));
                    return;
                }
                s.paymentId = id;
                if (s.cancelRequested) {
                    sendCancel(s);
                }
                if (!evaluate(s, json)) {
                    schedulePoll(s);
                }
            }

            @Override
            void error(int status, String message) {
                fail(s, new IOException(message));
            }

            @Override
            void lost(Throwable why) {
                fail(s, new TerminalOutcomeUnknownException("Mollie's answer was lost; the payment may be on"
                        + " the terminal. Check it in the Mollie Dashboard before charging again", null));
            }
        });
        return out;
    }

    @Override
    public void cancel() {
        Sale s = current;
        if (s == null || s.cancelRequested) {
            return;
        }
        s.cancelRequested = true;
        if (s.paymentId != null) {
            sendCancel(s);
        }
    }

    private void sendCancel(Sale s) {
        // Mollie refuses (422) a payment it can no longer cancel; either way
        // the next poll reads the outcome.
        transport.send("DELETE", apiBase + "/v2/payments/" + Util.encodeUrl(s.paymentId), headers(null),
                null, null, TerminalTransport.IGNORE);
    }

    private void schedulePoll(final Sale s) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(s);
            }
        });
    }

    private void poll(final Sale s) {
        if (s.done) {
            return;
        }
        if (System.currentTimeMillis() > s.giveUpAt) {
            fail(s, new TerminalOutcomeUnknownException("Mollie has not settled payment " + s.paymentId
                    + "; check it before charging again", s.paymentId));
            return;
        }
        transport.send("GET", apiBase + "/v2/payments/" + Util.encodeUrl(s.paymentId), headers(null), null, null,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        if (s.done) {
                            return;
                        }
                        Map<String, Object> json = status >= 200 && status < 300 ? parse(body) : null;
                        if (json == null || !evaluate(s, json)) {
                            // Keep polling through errors until a final
                            // state or the deadline.
                            schedulePoll(s);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (!s.done) {
                            schedulePoll(s);
                        }
                    }
                });
    }

    /// Reads a payment; true when it reached a final state.
    private boolean evaluate(Sale s, Map<String, Object> payment) {
        TerminalResult r = paymentResult(payment, s.reference);
        if (r == null) {
            return false;
        }
        finish(s, r);
        return true;
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        final String paymentId = request.getOriginalTransactionId();
        StringBuilder body = new StringBuilder();
        body.append("{\"amount\":").append(money(request.getAmount(), request.getCurrency()));
        if (request.getReference() != null) {
            body.append(",\"description\":").append(quote(request.getReference()));
        }
        body.append('}');
        send("POST", "/v2/payments/" + Util.encodeUrl(paymentId) + "/refunds", body.toString(), nextKey(), 0,
                new Answer() {
                    @Override
                    void ok(Map<String, Object> json) {
                        out.complete(refundResult(json, paymentId));
                    }

                    @Override
                    void error(int status, String message) {
                        if (status == 409) {
                            // An idempotent replay of a refund that may already have gone through.
                            out.error(new TerminalOutcomeUnknownException("The refund of " + paymentId
                                    + " may already have been issued; check it before refunding again", paymentId));
                            return;
                        }
                        out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                                .transactionId(paymentId).message(message).build());
                    }

                    @Override
                    void lost(Throwable why) {
                        out.error(new TerminalOutcomeUnknownException("Mollie's answer to the refund was lost;"
                                + " check " + paymentId + " before retrying", paymentId));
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
        send("GET", "/v2/payments/" + Util.encodeUrl(reference), null, null, 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                TerminalResult r = paymentResult(json, null);
                if (r == null) {
                    out.error(new IOException("Mollie has not settled payment " + reference));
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

    /// Sends one request, repeating it with the same idempotency key while
    /// its answer is lost, Mollie is unavailable, or Mollie answers 409
    /// because the first attempt is still being processed.
    private void send(final String method, final String path, final String body, final String key,
            final int attempt, final Answer answer) {
        transport.send(method, apiBase + path, headers(key), body == null ? null : "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        boolean transientStatus = status == 429 || status >= 500 || (status == 409 && key != null);
                        Map<String, Object> json = parse(text);
                        if (transientStatus || (json == null && status >= 200 && status < 300)) {
                            if (attempt < RETRIES) {
                                retry(method, path, body, key, attempt, answer);
                            } else {
                                answer.lost(new IOException("Mollie answered HTTP " + status));
                            }
                        } else if (status < 200 || status >= 300) {
                            answer.error(status, errorMessage(json, status));
                        } else {
                            answer.ok(json);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (attempt < RETRIES) {
                            retry(method, path, body, key, attempt, answer);
                        } else {
                            answer.lost(error);
                        }
                    }
                });
    }

    private void retry(final String method, final String path, final String body, final String key,
            final int attempt, final Answer answer) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                send(method, path, body, key, attempt + 1, answer);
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

    /// Maps a Mollie payment; null while it is not final (`open`,
    /// `pending`, `authorized`). Package-private for the tests.
    static TerminalResult paymentResult(Map<String, Object> payment, String reference) {
        if (payment == null) {
            return null;
        }
        String status = string(payment.get("status"));
        TerminalResult.Status s;
        if ("paid".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("failed".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("canceled".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else if ("expired".equals(status)) {
            s = TerminalResult.Status.FAILED;
        } else {
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(payment.get("id")))
                .reference(reference != null ? reference : string(payment.get("description")))
                .message(status);
        Map<String, Object> reason = map(payment.get("statusReason"));
        if (reason != null && string(reason.get("message")) != null) {
            b.message(string(reason.get("message")));
        }
        Map<String, Object> amount = map(payment.get("amount"));
        if (amount != null) {
            String currency = string(amount.get("currency"));
            long minor = minorUnits(string(amount.get("value")), currency);
            if (minor >= 0) {
                b.amount(minor, currency);
            }
        }
        Map<String, Object> details = map(payment.get("details"));
        if (details != null) {
            CardReceipt r = new CardReceipt();
            r.setBrand(string(details.get("cardLabel")));
            String masked = string(details.get("maskedNumber"));
            String last4 = string(details.get("cardNumber"));
            if (masked != null) {
                r.setMaskedPan(masked);
            } else if (last4 != null) {
                r.setMaskedPan("**** **** **** " + last4);
            }
            r.setTerminalId(string(details.get("terminalId")));
            b.receipt(r);
        }
        return b.build();
    }

    /// Maps a Mollie refund. Package-private for the tests.
    static TerminalResult refundResult(Map<String, Object> refund, String paymentId) {
        String status = string(refund.get("status"));
        TerminalResult.Status s;
        if ("failed".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("canceled".equals(status)) {
            s = TerminalResult.Status.CANCELED;
        } else {
            // queued, pending, processing, refunded: Mollie has accepted it.
            s = TerminalResult.Status.APPROVED;
        }
        String id = string(refund.get("id"));
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(id != null ? id : paymentId)
                .message(status);
        Map<String, Object> amount = map(refund.get("amount"));
        if (amount != null) {
            String currency = string(amount.get("currency"));
            long minor = minorUnits(string(amount.get("value")), currency);
            if (minor >= 0) {
                b.amount(minor, currency);
            }
        }
        return b.build();
    }

    private void finish(Sale s, TerminalResult r) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the sale in flight
            current = null;
        }
        s.out.complete(r);
    }

    private void fail(Sale s, Throwable t) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the sale in flight
            current = null;
        }
        s.out.error(t);
    }

    private Map<String, String> headers(String idempotencyKey) {
        Map<String, String> h = new HashMap<String, String>();
        if (apiKey != null) {
            h.put("Authorization", "Bearer " + apiKey);
        }
        if (idempotencyKey != null) {
            h.put("Idempotency-Key", idempotencyKey);
        }
        return h;
    }

    /// Digits after the decimal point Mollie uses for a currency. Mollie
    /// formats amounts as decimal strings; the zero-decimal currencies are
    /// listed here and every other one takes two.
    private static int decimals(String currency) {
        return "JPY".equalsIgnoreCase(currency) || "ISK".equalsIgnoreCase(currency)
                || "KRW".equalsIgnoreCase(currency) ? 0 : 2;
    }

    /// Formats minor units as Mollie's amount object. Package-private for
    /// the tests.
    static String money(long amount, String currency) {
        String cur = upper(currency);
        int d = decimals(cur);
        String value;
        if (d == 0) {
            value = Long.toString(amount);
        } else {
            long abs = Math.abs(amount);
            long cents = abs % 100;
            value = (amount < 0 ? "-" : "") + abs / 100 + "." + (cents < 10 ? "0" : "") + cents;
        }
        return "{\"currency\":" + quote(cur) + ",\"value\":" + quote(value) + "}";
    }

    /// Parses Mollie's decimal string to minor units; -1 when unreadable.
    static long minorUnits(String value, String currency) {
        if (value == null || value.length() == 0) {
            return -1;
        }
        int d = decimals(currency);
        int dot = value.indexOf('.');
        String whole = dot < 0 ? value : value.substring(0, dot);
        StringBuilder frac = new StringBuilder(dot < 0 ? "" : value.substring(dot + 1));
        while (frac.length() < d) {
            frac.append('0');
        }
        if (frac.length() > d) {
            return -1;
        }
        try {
            return Long.parseLong(whole + frac);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /// A key unique to this request: the clock, a counter and a random
    /// part, so two tills started in the same millisecond differ.
    private static String nextKey() {
        keyCounter++;
        return Long.toString(System.currentTimeMillis(), 36) + "-" + keyCounter + "-"
                + Long.toString((long) (Math.random() * Long.MAX_VALUE), 36);
    }

    private static Map<String, Object> parse(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        try {
            return JSONParser.parseJSON(text);
        } catch (IOException e) {
            return null;
        }
    }

    private static String errorMessage(Map<String, Object> json, int status) {
        String m = json == null ? null : string(json.get("detail"));
        return m != null ? m : "Mollie answered HTTP " + status;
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

    /// One sale's state.
    static final class Sale {
        final AsyncResource<TerminalResult> out;
        final String reference;
        String paymentId;
        long giveUpAt;
        boolean cancelRequested;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String reference) {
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

    /// Registers this provider with [TerminalRegistry] as "mollie". Its
    /// settings:
    ///
    /// - `terminalId`: the terminal's ID, `term_...` (required)
    /// - `apiKey`: the API key, or absent when your server adds it
    /// - `apiBase`: another base URL, such as your server; defaults to
    ///   Mollie's API
    public static void register() {
        TerminalRegistry.register("mollie", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            MollieTerminal t = new MollieTerminal(s.require("terminalId"), s.get("apiKey"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
