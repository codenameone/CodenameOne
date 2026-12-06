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
package com.codename1.payment.terminal.paytm;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalFactory;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A Paytm EDC terminal, driven through Paytm's cloud "payment request"
/// integration.
///
/// A sale sends a payment request to Paytm (`/edc-integration-service/payment/request`),
/// which queues it for the merchant's EDC terminal and answers with a
/// payment request ID (`cpayId`). The terminal then polls
/// `/edc-integration-service/txn/status` until Paytm reports the sale
/// completed, failed, expired or canceled.
///
/// #### Credentials and the request hash
///
/// Every request carries a `reqHash` that the merchant computes with a key
/// Paytm issues, which must not ship in an app a customer can install. Point
/// the terminal at your own server, which adds `head.reqHash` and forwards
/// the same paths to Paytm. Alternatively install a [Signer] that obtains
/// the hash (for example from your server) for the fields it is given.
///
/// ```java
/// PaytmTerminal terminal = new PaytmTerminal("YOUR_MID", "abcd", "https://pos.example.com/paytm");
/// terminal.collect(new TerminalPaymentRequest(50000, "INR").setReference("INV-1007"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales, in INR, with amounts in paise. The request's reference becomes
///   the `merchantTxnId`; without one a unique ID is generated.
///
/// Paytm's documentation does not define the status values it lists, so
/// they are read conservatively: `COMPLETED` is approved, `FAILED` is
/// declined, `EXPIRED` and `CANCELLED` (requests that never reached a
/// payment) are canceled, and anything else keeps the sale polling until
/// the deadline, after which it is an unknown outcome. A payment request
/// whose answer is lost is never repeated. The cancel, void and refund APIs
/// are not described in the pages this integration follows, so
/// [#cancel()] does nothing and refunds, lookups and tips are not offered.
public class PaytmTerminal extends PaymentTerminal {
    private static int keyCounter;

    private final String mid;
    private final String clientId;
    private final String apiBase;
    private Signer signer;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 3000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// Computes Paytm's `reqHash` for a request. Paytm documents the hash as
    /// built from specific fields in a specific order with a key it issues;
    /// an implementation typically asks your server for it.
    public interface Signer {
        /// Returns the `reqHash` for a request.
        ///
        /// #### Parameters
        ///
        /// - `api`: `payment/request` or `txn/status`
        ///
        /// - `fields`: the request's fields by Paytm's names (`mid`,
        ///   `merchantTxnId`, `txnAmount`, `txnDate`, and `cpayId` for a
        ///   status request)
        ///
        /// #### Returns
        ///
        /// the hash, or null to send none and let a proxy add it
        String sign(String api, Map<String, String> fields);
    }

    /// #### Parameters
    ///
    /// - `mid`: the Paytm merchant ID
    ///
    /// - `clientId`: the `clientId` Paytm issued for the integration
    ///
    /// - `apiBase`: the base URL, with no trailing slash: your server that
    ///   adds the request hash, or the Paytm host from your dashboard
    public PaytmTerminal(String mid, String clientId, String apiBase) {
        if (mid == null || mid.length() == 0) {
            throw new IllegalArgumentException("mid");
        }
        if (apiBase == null || apiBase.length() == 0) {
            // Paytm's pages show staging hosts only; no production host is
            // assumed.
            throw new IllegalArgumentException("apiBase");
        }
        this.mid = mid;
        this.clientId = clientId;
        this.apiBase = apiBase;
    }

    /// Installs the signer that supplies each request's `reqHash`.
    ///
    /// #### Parameters
    ///
    /// - `signer`: the signer, or null when a proxy adds the hash
    public void setSigner(Signer signer) {
        this.signer = signer;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// How often the sale's status is polled, in milliseconds. Defaults to
    /// three seconds.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a sale may wait for its result before it is reported as an
    /// unknown outcome. Defaults to five minutes.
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
        if (!"INR".equalsIgnoreCase(request.getCurrency())) {
            out.error(new IllegalArgumentException("Paytm EDC takes INR only, not " + request.getCurrency()));
            return out;
        }
        if (current != null) {
            out.error(new IllegalStateException("A payment is already in progress"));
            return out;
        }
        String txnId = request.getReference() != null ? request.getReference() : nextKey();
        final Sale s = new Sale(out, txnId, formatDate(Calendar.getInstance()));
        current = s;
        Map<String, String> fields = new HashMap<String, String>();
        fields.put("mid", mid);
        fields.put("merchantTxnId", txnId);
        fields.put("txnAmount", Long.toString(request.getAmount()));
        fields.put("txnDate", s.txnDate);
        String body = "{\"head\":" + head("payment/request", fields) + ",\"body\":{\"txnDate\":"
                + quote(s.txnDate) + ",\"merchantTxnId\":" + quote(txnId) + ",\"txnAmount\":"
                + quote(Long.toString(request.getAmount())) + ",\"mid\":" + quote(mid) + "}}";
        transport.send("POST", apiBase + "/edc-integration-service/payment/request", headers(),
                "application/json", body, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        requested(s, status, text);
                    }

                    @Override
                    public void onError(Throwable error) {
                        fail(s, new TerminalOutcomeUnknownException("Paytm's answer was lost; the request may be"
                                + " queued on the terminal. Check " + s.txnId + " before charging again", s.txnId));
                    }
                });
        return out;
    }

    void requested(Sale s, int status, String text) {
        Map<String, Object> b = body(parseAny(text));
        String cpayId = b == null ? null : text(b.get("cpayId"));
        boolean ok = b != null && "SUCCESS".equals(string(b.get("resultStatus")));
        if (status >= 200 && status < 300 && ok && cpayId != null) {
            s.cpayId = cpayId;
            s.giveUpAt = System.currentTimeMillis() + maxWait;
            schedulePoll(s);
        } else if (status >= 500 || (status >= 200 && status < 300 && b == null)) {
            fail(s, new TerminalOutcomeUnknownException("Paytm answered HTTP " + status + "; check " + s.txnId
                    + " before charging again", s.txnId));
        } else {
            // A FAIL result (merchant not configured, invalid parameters,
            // authentication) means no request was queued.
            String msg = b == null ? null : string(b.get("resultMsg"));
            fail(s, new IOException(msg != null ? msg : "Paytm answered HTTP " + status));
        }
    }

    /// Does nothing: the payment request pages document no cancel request.
    /// The cashier cancels on the terminal, which ends the sale as canceled
    /// when Paytm reports it.
    @Override
    public void cancel() {
        // Not documented for this integration; see the method comment.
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
            fail(s, new TerminalOutcomeUnknownException("Paytm has not reported payment request " + s.cpayId
                    + "; check it before charging again", s.cpayId));
            return;
        }
        Map<String, String> fields = new HashMap<String, String>();
        fields.put("cpayId", s.cpayId);
        fields.put("mid", mid);
        fields.put("txnDate", s.txnDate);
        // The guide lists the status call as GET, while the API reference's
        // example posts the head (clientId, reqHash) as a JSON body; a GET
        // cannot carry that body, so it is posted.
        String url = apiBase + "/edc-integration-service/txn/status?cpayId=" + Util.encodeUrl(s.cpayId) + "&mid="
                + Util.encodeUrl(mid) + "&txnDate=" + Util.encodeUrl(s.txnDate);
        transport.send("POST", url, headers(), "application/json", "{\"head\":" + head("txn/status", fields) + "}",
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if (s.done) {
                            return;
                        }
                        TerminalResult r = status >= 200 && status < 300
                                ? statusResult(body(parseAny(text)), s.cpayId, s.txnId) : null;
                        if (r == null) {
                            schedulePoll(s);
                        } else {
                            finish(s, r);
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

    /// Maps a status response body; null while the request is still queued
    /// or pending, or when the status is not one this class knows.
    /// Package-private for the tests.
    static TerminalResult statusResult(Map<String, Object> b, String cpayId, String txnId) {
        if (b == null) {
            return null;
        }
        Map<String, Object> order = null;
        Object orders = b.get("Orders");
        if (orders == null) {
            orders = b.get("orders");
        }
        if (orders instanceof List && !((List<?>) orders).isEmpty()) {
            order = map(((List<?>) orders).get(0));
        }
        String st = string(b.get("txnStatus"));
        if (st == null && order != null) {
            st = string(order.get("status"));
        }
        TerminalResult.Status s;
        if ("COMPLETED".equals(st)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("FAILED".equals(st)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("EXPIRED".equals(st) || "CANCELLED".equals(st)) {
            s = TerminalResult.Status.CANCELED;
        } else {
            return null;
        }
        TerminalResult.Builder r = new TerminalResult.Builder(s).transactionId(cpayId).reference(txnId).message(st);
        if (order != null) {
            Object amount = order.get("amount");
            if (s == TerminalResult.Status.APPROVED && amount instanceof Number) {
                r.amount(((Number) amount).longValue(), "INR");
            } else if (s == TerminalResult.Status.APPROVED && amount instanceof String) {
                try {
                    r.amount(Long.parseLong((String) amount), "INR");
                } catch (NumberFormatException e) {
                    // Leave the amount unset.
                }
            }
            CardReceipt c = new CardReceipt();
            c.setBrand(string(order.get("cardScheme")));
            c.setMaskedPan(string(order.get("cardNo")));
            c.setAuthorizationCode(text(order.get("authCode")));
            c.setApplicationId(string(order.get("aid")));
            c.setTerminalId(text(order.get("tid")));
            c.setMerchantId(text(order.get("merchantId")));
            r.receipt(c);
        }
        return r.build();
    }

    private String head(String api, Map<String, String> fields) {
        StringBuilder b = new StringBuilder("{");
        if (clientId != null) {
            b.append("\"clientId\":").append(quote(clientId));
        }
        String hash = signer == null ? null : signer.sign(api, fields);
        if (hash != null) {
            if (clientId != null) {
                b.append(',');
            }
            b.append("\"reqHash\":").append(quote(hash));
        }
        return b.append('}').toString();
    }

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("accept", "application/json");
        return h;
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

    /// Formats a time as Paytm's `yyyy-MM-dd HH:mm:ss`. Package-private for
    /// the tests.
    static String formatDate(Calendar c) {
        StringBuilder b = new StringBuilder(19);
        b.append(c.get(Calendar.YEAR)).append('-');
        two(b, c.get(Calendar.MONTH) + 1).append('-');
        two(b, c.get(Calendar.DAY_OF_MONTH)).append(' ');
        two(b, c.get(Calendar.HOUR_OF_DAY)).append(':');
        two(b, c.get(Calendar.MINUTE)).append(':');
        return two(b, c.get(Calendar.SECOND)).toString();
    }

    private static StringBuilder two(StringBuilder b, int v) {
        if (v < 10) {
            b.append('0');
        }
        return b.append(v);
    }

    /// A unique merchant transaction ID for a sale with no reference.
    private static String nextKey() {
        keyCounter++;
        return "cn1" + Long.toString(System.currentTimeMillis(), 36) + keyCounter;
    }

    /// The `body` object of a Paytm response.
    private static Map<String, Object> body(Object json) {
        Map<String, Object> m = map(json);
        return m == null ? null : map(m.get("body"));
    }

    /// Parses a JSON object; null when unreadable. Package-private for the
    /// tests.
    static Object parseAny(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        try {
            return JSONParser.parseJSON(text);
        } catch (IOException e) {
            return null;
        }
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

    /// A string or a whole number as text.
    private static String text(Object o) {
        if (o instanceof String) {
            return (String) o;
        }
        if (o instanceof Number) {
            return Long.toString(((Number) o).longValue());
        }
        return null;
    }

    /// One sale's state.
    static final class Sale {
        final AsyncResource<TerminalResult> out;
        final String txnId;
        final String txnDate;
        String cpayId;
        long giveUpAt;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String txnId, String txnDate) {
            this.out = out;
            this.txnId = txnId;
            this.txnDate = txnDate;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "paytm". Its
    /// settings:
    ///
    /// - `mid`: the Paytm merchant ID (required)
    /// - `apiBase`: your server that adds the request hash, or the Paytm
    ///   host (required)
    /// - `clientId`: the integration's client ID, or absent when your server
    ///   adds it
    public static void register() {
        TerminalRegistry.register("paytm", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            return new PaytmTerminal(s.require("mid"), s.get("clientId"), s.require("apiBase"));
        }
    }
}
