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
package com.codename1.payment.terminal.mercadopago;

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
import java.util.List;
import java.util.Map;

/// A Mercado Pago Point terminal, driven through Mercado Pago's Orders API.
///
/// Each sale creates an order of type `point` for the terminal and polls it
/// until Mercado Pago reports a final state. It is plain HTTPS and JSON, so
/// it works on every platform with no native SDK.
///
/// #### Credentials
///
/// The Orders API takes an access token, which must not ship in an app a
/// customer can install. Pass null and point [#setApiBase(String)] at your
/// own server, which adds the token and forwards the same paths to Mercado
/// Pago.
///
/// ```java
/// String accessToken = null; // null: your server adds the token
/// MercadoPagoTerminal terminal = new MercadoPagoTerminal("NEWLAND_N950__N950NCB801293324", accessToken);
/// terminal.collect(new TerminalPaymentRequest(1250, "ARS").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales.
/// - [#cancel()] asks Mercado Pago to cancel the order. An order the
///   terminal has already picked up may still be paid; the next poll reads
///   what happened.
/// - [#refund(TerminalRefundRequest)] refunds an order, in full or in part,
///   by its order ID (`ORD...`).
/// - [#lookup(String)] reads an order by its ID.
///
/// Creating an order, cancelling it and refunding it carry an
/// `X-Idempotency-Key`, and a request whose answer is lost is repeated with
/// the same key, so a retry can never charge twice. Pre-authorizations,
/// tips and cashback are not described for Point orders in Mercado Pago's
/// documentation and are not supported.
public class MercadoPagoTerminal extends PaymentTerminal {
    private static final String API = "https://api.mercadopago.com";
    /// Retries of a request whose answer was lost, with the same key.
    private static final int RETRIES = 3;
    private static int keyCounter;

    private final String terminalId;
    private final String accessToken;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// #### Parameters
    ///
    /// - `terminalId`: the terminal's ID, as Mercado Pago's terminal list
    ///   reports it
    ///
    /// - `accessToken`: sent as a bearer token; may be null when your own
    ///   server adds it
    public MercadoPagoTerminal(String terminalId, String accessToken) {
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        this.terminalId = terminalId;
        this.accessToken = accessToken;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the access token.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, without `/v1` and with no trailing slash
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

    /// How often the order is polled, in milliseconds. Defaults to one
    /// second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long an order may stay open before it is reported as an unknown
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
        String key = nextKey();
        // external_reference is required and limited to 64 characters.
        String reference = request.getReference() != null ? request.getReference() : key;
        final Sale s = new Sale(out, reference);
        s.giveUpAt = System.currentTimeMillis() + maxWait;
        current = s;
        String body = "{\"type\":\"point\",\"external_reference\":" + quote(reference)
                + ",\"transactions\":{\"payments\":[{\"amount\":"
                + quote(decimal(request.getAmount(), request.getCurrency())) + "}]}"
                + ",\"config\":{\"point\":{\"terminal_id\":" + quote(terminalId) + "}}}";
        send("POST", "/v1/orders", body, key, 0, new CreateAnswer(this, s));
        return out;
    }

    void created(Sale s, Map<String, Object> json) {
        String id = string(json.get("id"));
        if (id == null) {
            fail(s, new TerminalOutcomeUnknownException("Mercado Pago answered no order ID; check the"
                    + " terminal before charging again", null));
            return;
        }
        s.orderId = id;
        if (s.cancelRequested) {
            sendCancel(s);
        }
        if (!evaluate(s, json)) {
            schedulePoll(s);
        }
    }

    @Override
    public void cancel() {
        Sale s = current;
        if (s == null || s.cancelRequested) {
            return;
        }
        s.cancelRequested = true;
        if (s.orderId != null) {
            sendCancel(s);
        }
    }

    private void sendCancel(Sale s) {
        // A created order is canceled at once; one at the terminal only when
        // the terminal agrees (the header asks for that), and a refusal
        // (409) means it is too late. Either way the next poll reads the
        // outcome.
        Map<String, String> h = headers(nextKey());
        h.put("x-allow-cancelable-status", "at_terminal");
        transport.send("POST", apiBase + "/v1/orders/" + Util.encodeUrl(s.orderId) + "/cancel", h,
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
            fail(s, new TerminalOutcomeUnknownException("Mercado Pago has not settled order " + s.orderId
                    + "; check it before charging again", s.orderId));
            return;
        }
        transport.send("GET", apiBase + "/v1/orders/" + Util.encodeUrl(s.orderId), headers(null), null, null,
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

    /// Reads an order; true when it reached a final state.
    private boolean evaluate(Sale s, Map<String, Object> order) {
        if (inReview(order)) {
            fail(s, new TerminalOutcomeUnknownException("Mercado Pago reports order " + s.orderId
                    + " as in review; check it before charging again", s.orderId));
            return true;
        }
        TerminalResult r = orderResult(order, s.reference);
        if (r == null) {
            return false;
        }
        finish(s, r);
        return true;
    }

    @Override
    public AsyncResource<TerminalResult> refund(final TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        final String orderId = request.getOriginalTransactionId();
        // A partial refund names the payment inside the order, so the order
        // is read first; a refund of the whole paid amount sends no body,
        // which Mercado Pago documents as a total refund.
        send("GET", "/v1/orders/" + Util.encodeUrl(orderId), null, null, 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                Map<String, Object> payment = firstPayment(json);
                String paymentId = payment == null ? null : string(payment.get("id"));
                String currency = string(json.get("currency"));
                long paid = payment == null ? -1 : minorUnits(amountString(payment), currency);
                String body = null;
                if (request.getAmount() > 0 && request.getAmount() != paid) {
                    if (paymentId == null) {
                        out.error(new IOException("Mercado Pago answered no payment in order " + orderId));
                        return;
                    }
                    body = "{\"transactions\":[{\"id\":" + quote(paymentId) + ",\"amount\":"
                            + quote(decimal(request.getAmount(), request.getCurrency())) + "}]}";
                }
                send("POST", "/v1/orders/" + Util.encodeUrl(orderId) + "/refund", body, nextKey(), 0,
                        new RefundAnswer(out, orderId));
            }

            @Override
            void error(int status, String message) {
                out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                        .transactionId(orderId).message(message).build());
            }

            @Override
            void lost(Throwable why) {
                // Nothing was refunded yet: only the read was lost.
                out.error(why);
            }
        });
        return out;
    }

    @Override
    public AsyncResource<TerminalResult> lookup(final String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        send("GET", "/v1/orders/" + Util.encodeUrl(reference), null, null, 0, new Answer() {
            @Override
            void ok(Map<String, Object> json) {
                TerminalResult r = inReview(json) ? null : orderResult(json, null);
                if (r == null) {
                    out.error(new IOException("Mercado Pago has not settled order " + reference));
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
    /// its answer is lost or Mercado Pago is unavailable.
    private void send(final String method, final String path, final String body, final String key,
            final int attempt, final Answer answer) {
        transport.send(method, apiBase + path, headers(key), body == null ? null : "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        boolean transientStatus = status == 429 || status >= 500;
                        Map<String, Object> json = parse(text);
                        if (transientStatus || (json == null && status >= 200 && status < 300)) {
                            if (attempt < RETRIES) {
                                retry(method, path, body, key, attempt, answer);
                            } else {
                                answer.lost(new IOException("Mercado Pago answered HTTP " + status));
                            }
                        } else if ((status < 200 || status >= 300) && attempt > 0) {
                            // A retry refused (key in use, order already on the
                            // terminal) says nothing about the first attempt.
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

    /// True when the payment is `failed` with detail `in_review`, which
    /// Mercado Pago documents as "status unknown"; it is never a decline.
    static boolean inReview(Map<String, Object> order) {
        Map<String, Object> p = firstPayment(order);
        return p != null && "failed".equals(string(p.get("status")))
                && "in_review".equals(string(p.get("status_detail")));
    }

    /// Maps an order; null while it is not final (`created`, `at_terminal`,
    /// `action_required`). Package-private for the tests.
    static TerminalResult orderResult(Map<String, Object> order, String reference) {
        if (order == null) {
            return null;
        }
        String status = string(order.get("status"));
        TerminalResult.Status s;
        if ("processed".equals(status) || "refunded".equals(status)) {
            // A refunded order was paid first; the money moved.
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
        Map<String, Object> payment = firstPayment(order);
        String detail = payment == null ? null : string(payment.get("status_detail"));
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(order.get("id")))
                .reference(reference != null ? reference : string(order.get("external_reference")))
                .message(detail != null ? detail : status);
        if (payment != null) {
            String currency = string(order.get("currency"));
            long minor = minorUnits(amountString(payment), currency);
            if (minor >= 0 && currency != null) {
                b.amount(minor, currency);
            }
            Map<String, Object> method = map(payment.get("payment_method"));
            if (method != null) {
                CardReceipt r = new CardReceipt();
                r.setBrand(string(method.get("id")));
                r.setApplicationLabel(string(method.get("type")));
                b.receipt(r);
            }
        }
        return b.build();
    }

    /// Maps the answer to a refund request. Package-private for the tests.
    static TerminalResult refundResult(Map<String, Object> order, String orderId) {
        String status = string(order.get("status"));
        // refunded (total) and processed (partial) both mean Mercado Pago
        // accepted the refund.
        TerminalResult.Status s = "refunded".equals(status) || "processed".equals(status)
                ? TerminalResult.Status.APPROVED : TerminalResult.Status.FAILED;
        String detail = string(order.get("status_detail"));
        return new TerminalResult.Builder(s).transactionId(orderId)
                .message(detail != null ? detail : status).build();
    }

    private static String amountString(Map<String, Object> payment) {
        String paid = string(payment.get("paid_amount"));
        return paid != null ? paid : string(payment.get("amount"));
    }

    static Map<String, Object> firstPayment(Map<String, Object> order) {
        Map<String, Object> tx = order == null ? null : map(order.get("transactions"));
        Object payments = tx == null ? null : tx.get("payments");
        if (payments instanceof List && !((List<?>) payments).isEmpty()) {
            return map(((List<?>) payments).get(0));
        }
        return null;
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

    private Map<String, String> headers(String idempotencyKey) {
        Map<String, String> h = new HashMap<String, String>();
        if (accessToken != null) {
            h.put("Authorization", "Bearer " + accessToken);
        }
        if (idempotencyKey != null) {
            h.put("X-Idempotency-Key", idempotencyKey);
        }
        return h;
    }

    /// Digits after the decimal point for a currency. Mercado Pago's
    /// documentation shows amounts as decimal strings with two digits and
    /// does not list exceptions; Chilean pesos have no minor unit, so they
    /// are sent whole and every other currency takes two.
    private static int decimals(String currency) {
        return "CLP".equalsIgnoreCase(currency) ? 0 : 2;
    }

    /// Formats minor units as a decimal string. Package-private for the
    /// tests.
    static String decimal(long amount, String currency) {
        if (decimals(currency) == 0) {
            return Long.toString(amount);
        }
        long abs = Math.abs(amount);
        long cents = abs % 100;
        return (amount < 0 ? "-" : "") + abs / 100 + "." + (cents < 10 ? "0" : "") + cents;
    }

    /// Parses a decimal string to minor units; -1 when unreadable.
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
        String m = json == null ? null : string(json.get("message"));
        return m != null ? m : "Mercado Pago answered HTTP " + status;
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
        String orderId;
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

    /// The answer to creating a sale's order.
    private static final class CreateAnswer extends Answer {
        private final MercadoPagoTerminal terminal;
        private final Sale sale;

        CreateAnswer(MercadoPagoTerminal terminal, Sale sale) {
            this.terminal = terminal;
            this.sale = sale;
        }

        @Override
        void ok(Map<String, Object> json) {
            terminal.created(sale, json);
        }

        @Override
        void error(int status, String message) {
            terminal.fail(sale, new IOException(message));
        }

        @Override
        void lost(Throwable why) {
            terminal.fail(sale, new TerminalOutcomeUnknownException("Mercado Pago's answer was lost; the order"
                    + " may be on the terminal. Check it before charging again", null));
        }
    }

    /// The answer to a refund request.
    private static final class RefundAnswer extends Answer {
        private final AsyncResource<TerminalResult> out;
        private final String orderId;

        RefundAnswer(AsyncResource<TerminalResult> out, String orderId) {
            this.out = out;
            this.orderId = orderId;
        }

        @Override
        void ok(Map<String, Object> json) {
            out.complete(refundResult(json, orderId));
        }

        @Override
        void error(int status, String message) {
            out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                    .transactionId(orderId).message(message).build());
        }

        @Override
        void lost(Throwable why) {
            out.error(new TerminalOutcomeUnknownException("Mercado Pago's answer to the refund was lost;"
                    + " check " + orderId + " before retrying", orderId));
        }
    }

    /// Registers this provider with [TerminalRegistry] as "mercadopago". Its
    /// settings:
    ///
    /// - `terminalId`: the Point terminal's ID (required)
    /// - `accessToken`: the access token, or absent when your server adds it
    /// - `apiBase`: another base URL, such as your server; defaults to
    ///   Mercado Pago's API
    public static void register() {
        TerminalRegistry.register("mercadopago", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            MercadoPagoTerminal t = new MercadoPagoTerminal(s.require("terminalId"), s.get("accessToken"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
