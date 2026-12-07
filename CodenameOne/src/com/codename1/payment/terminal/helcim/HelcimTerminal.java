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
package com.codename1.payment.terminal.helcim;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A Helcim Smart Terminal, driven through Helcim's Payment Hardware API.
///
/// A sale sends a purchase to the device, which Helcim accepts with
/// `202 Accepted` before the customer has paid. The result arrives as a
/// Helcim webhook on your server; hand its body to [#onWebhook(String)].
/// Without webhooks the terminal still finds the result by polling Helcim's
/// card transactions for the sale's invoice number.
///
/// #### Credentials
///
/// Helcim's API takes an `api-token`, which must not ship in an app a
/// customer can install. Pass null and point [#setApiBase(String)] at your
/// own server, which adds the token and forwards the same paths to Helcim.
///
/// ```java
/// String apiToken = null; // null: your server adds the token
/// HelcimTerminal terminal = new HelcimTerminal("DY6L", apiToken);
/// terminal.collect(new TerminalPaymentRequest(1099, "CAD").setReference("INV-1007"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales. The request's reference becomes the Helcim invoice number;
///   without one, a unique invoice number is generated.
/// - [#lookup(String)] reads a card transaction by its ID.
/// - [#ping()] checks that the device is reachable.
///
/// The Payment Hardware API documents no way to cancel a purchase from the
/// software, so [#cancel()] does nothing: the customer cancels on the
/// device, and Helcim's `terminalCancel` webhook ends the sale as canceled.
/// Its purchase call takes no idempotency key, so a purchase whose answer is
/// lost is never repeated; it is reported as an unknown outcome instead.
/// Refunds through the device are debit only and refunds through the Payment
/// API need the customer's IP address, so neither is offered here;
/// pre-authorizations, tips and cashback are not described for the device
/// and are not supported.
public class HelcimTerminal extends PaymentTerminal {
    private static final String API = "https://api.helcim.com";
    private static int keyCounter;

    private final String deviceCode;
    private final String apiToken;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 2000;
    private int declineGrace = 20000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// #### Parameters
    ///
    /// - `deviceCode`: the four character device code shown on the
    ///   terminal (for example `DY6L`)
    ///
    /// - `apiToken`: sent as the `api-token` header; may be null when your
    ///   own server adds it
    public HelcimTerminal(String deviceCode, String apiToken) {
        if (deviceCode == null || deviceCode.length() == 0) {
            throw new IllegalArgumentException("deviceCode");
        }
        this.deviceCode = deviceCode;
        this.apiToken = apiToken;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the API token.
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

    /// How often card transactions are polled for the sale's result, in
    /// milliseconds. Defaults to two seconds; zero or less stops polling and
    /// waits for [#onWebhook(String)] alone.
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
            // Helcim discards a second request to a busy device.
            out.error(new IllegalStateException("A payment is already in progress on " + deviceCode));
            return out;
        }
        String invoice = request.getReference() != null ? request.getReference() : nextKey();
        final Sale s = new Sale(out, invoice);
        current = s;
        String body = "{\"currency\":" + quote(request.getCurrency()) + ",\"transactionAmount\":"
                + decimal(request.getAmount()) + ",\"invoiceNumber\":" + quote(invoice) + "}";
        transport.send("POST", apiBase + "/v2/devices/" + Util.encodeUrl(deviceCode) + "/payment/purchase",
                headers(), "application/json", body, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        accepted(s, status, text);
                    }

                    @Override
                    public void onError(Throwable error) {
                        fail(s, new TerminalOutcomeUnknownException("Helcim's answer was lost; the purchase may"
                                + " be on the device. Check invoice " + s.invoice + " before charging again",
                                s.invoice));
                    }
                });
        return out;
    }

    void accepted(Sale s, int status, String text) {
        if (status >= 200 && status < 300) {
            s.giveUpAt = System.currentTimeMillis() + maxWait;
            s.accepted = true;
            schedulePoll(s);
        } else if (status >= 500 || status == 408) {
            // 408 can come from an intermediary after forwarding. Helcim documents 500 as an unknown error while processing the
            // request, which may already have reached the device.
            fail(s, new TerminalOutcomeUnknownException("Helcim answered HTTP " + status + "; check invoice "
                    + s.invoice + " before charging again", s.invoice));
        } else {
            // 403, 404 (no such device), 409 (device not listening): the
            // device never received the purchase.
            fail(s, new IOException(errorMessage(parseAny(text), status)));
        }
    }

    /// Does nothing: the Payment Hardware API documents no cancel request.
    /// The customer cancels on the device, which ends the sale through the
    /// `terminalCancel` webhook.
    @Override
    public void cancel() {
        // Not documented by Helcim; see the method comment.
    }

    /// Hands the terminal a Helcim webhook body that your server received
    /// (after verifying its signature). A `cardTransaction` event reads that
    /// transaction and ends the sale in flight when the invoice number
    /// matches; a `terminalCancel` event for this device ends it as
    /// canceled. Other events and bodies are ignored.
    ///
    /// #### Parameters
    ///
    /// - `json`: the webhook's body
    public void onWebhook(String json) {
        final Sale s = current;
        Map<String, Object> event = map(parseAny(json));
        if (s == null || !s.accepted || event == null) {
            return;
        }
        String type = string(event.get("type"));
        if ("terminalCancel".equals(type)) {
            Map<String, Object> data = map(event.get("data"));
            String device = data == null ? null : string(data.get("deviceCode"));
            String invoice = data == null ? null : string(data.get("invoiceNumber"));
            if (deviceCode.equalsIgnoreCase(device)
                    && (invoice == null || invoice.length() == 0 || invoice.equals(s.invoice))) {
                finish(s, new TerminalResult.Builder(TerminalResult.Status.CANCELED).reference(s.invoice)
                        .message("Canceled on the device").build());
            }
        } else if ("cardTransaction".equals(type)) {
            String id = text(event.get("id"));
            if (id == null) {
                return;
            }
            transport.send("GET", apiBase + "/v2/card-transactions/" + Util.encodeUrl(id), headers(), null, null,
                    new TerminalTransport.Callback() {
                        @Override
                        public void onResponse(int status, String body) {
                            if (status >= 200 && status < 300) {
                                Map<String, Object> tx = map(parseAny(body));
                                if (tx != null && s.invoice.equals(string(tx.get("invoiceNumber")))) {
                                    evaluate(s, tx);
                                }
                            }
                        }

                        @Override
                        public void onError(Throwable error) {
                            // The poll, or the deadline, still settles it.
                        }
                    });
        }
    }

    /// Checks that the device is reachable, with Helcim's ping request.
    ///
    /// #### Returns
    ///
    /// true when Helcim reached the device, false when it answered that it
    /// could not; fails when Helcim could not be asked at all
    public AsyncResource<Boolean> ping() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        transport.send("GET", apiBase + "/v2/devices/" + Util.encodeUrl(deviceCode) + "/ping", headers(), null,
                null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        out.complete(status >= 200 && status < 300);
                    }

                    @Override
                    public void onError(Throwable error) {
                        out.error(error);
                    }
                });
        return out;
    }

    private void schedulePoll(final Sale s) {
        if (pollInterval <= 0) {
            schedule(1000, new Runnable() {
                @Override
                public void run() {
                    checkDeadline(s);
                }
            });
            return;
        }
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(s);
            }
        });
    }

    private boolean checkDeadline(Sale s) {
        if (s.done) {
            return true;
        }
        if (System.currentTimeMillis() > s.giveUpAt) {
            fail(s, new TerminalOutcomeUnknownException("Helcim has not reported invoice " + s.invoice
                    + "; check it before charging again", s.invoice));
            return true;
        }
        if (pollInterval <= 0) {
            schedulePoll(s);
        }
        return false;
    }

    private void poll(final Sale s) {
        if (checkDeadline(s)) {
            return;
        }
        transport.send("GET", apiBase + "/v2/card-transactions?invoiceNumber=" + Util.encodeUrl(s.invoice),
                headers(), null, null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        if (s.done) {
                            return;
                        }
                        Map<String, Object> tx = status >= 200 && status < 300
                                ? pickTransaction(parseAny(body), s.invoice) : null;
                        if (tx == null || !evaluate(s, tx)) {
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

    /// The purchase for `invoice` among the card transactions Helcim
    /// listed: an approved one when there is any, else the last one listed.
    static Map<String, Object> pickTransaction(Object list, String invoice) {
        if (!(list instanceof List)) {
            return null;
        }
        Map<String, Object> found = null;
        for (Object o : (List<?>) list) {
            Map<String, Object> tx = map(o);
            if (tx == null || !invoice.equals(string(tx.get("invoiceNumber")))) {
                continue;
            }
            String type = string(tx.get("type"));
            if (type != null && !"purchase".equals(type)) {
                continue;
            }
            if ("APPROVED".equals(string(tx.get("status")))) {
                return tx;
            }
            found = tx;
        }
        return found;
    }

    private boolean evaluate(Sale s, Map<String, Object> tx) {
        TerminalResult r = transactionResult(tx, s.invoice);
        if (r == null) {
            return false;
        }
        if (r.getStatus() == TerminalResult.Status.DECLINED) {
            // The customer may present another card on the same invoice after a
            // decline, and that purchase can still be approved. A decline is
            // final only once no approval has appeared for declineGrace ms.
            long now = System.currentTimeMillis();
            if (s.declinedAt == 0) {
                s.declinedAt = now;
            }
            if (now - s.declinedAt < declineGrace) {
                return false;
            }
        }
        finish(s, r);
        return true;
    }

    /// Sets how long a decline must stand, with no approval for the same
    /// invoice, before the sale is reported declined.
    ///
    /// #### Parameters
    ///
    /// - `declineGrace`: milliseconds; 20000 by default
    public void setDeclineGrace(int declineGrace) {
        this.declineGrace = declineGrace;
    }

    @Override
    public AsyncResource<TerminalResult> lookup(final String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        transport.send("GET", apiBase + "/v2/card-transactions/" + Util.encodeUrl(reference), headers(), null, null,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        TerminalResult r = status >= 200 && status < 300
                                ? transactionResult(map(parseAny(body)), null) : null;
                        if (r == null) {
                            out.error(new IOException("Helcim answered HTTP " + status + " for " + reference));
                        } else {
                            out.complete(r);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        out.error(error);
                    }
                });
        return out;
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

    /// Maps a Helcim card transaction; null when its status is neither
    /// `APPROVED` nor `DECLINED`. Package-private for the tests.
    static TerminalResult transactionResult(Map<String, Object> tx, String invoice) {
        if (tx == null) {
            return null;
        }
        String status = string(tx.get("status"));
        TerminalResult.Status s;
        if ("APPROVED".equals(status)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("DECLINED".equals(status)) {
            s = TerminalResult.Status.DECLINED;
        } else {
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(text(tx.get("transactionId")))
                .reference(invoice != null ? invoice : string(tx.get("invoiceNumber"))).message(status);
        Object amount = tx.get("amount");
        String currency = string(tx.get("currency"));
        if (amount instanceof Number && currency != null) {
            // Helcim's terminals take CAD and USD only, both with two decimals.
            b.amount(Math.round(((Number) amount).doubleValue() * 100), currency);
        }
        CardReceipt r = new CardReceipt();
        r.setBrand(string(tx.get("cardType")));
        r.setAuthorizationCode(text(tx.get("approvalCode")));
        String pan = text(tx.get("cardNumber"));
        if (pan != null && pan.length() == 10) {
            // Helcim returns the first six and last four digits.
            r.setMaskedPan(pan.substring(0, 6) + "******" + pan.substring(6));
        } else if (pan != null) {
            r.setMaskedPan(pan);
        }
        r.setTerminalId(string(tx.get("deviceCode")));
        b.receipt(r);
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

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("accept", "application/json");
        if (apiToken != null) {
            h.put("api-token", apiToken);
        }
        return h;
    }

    /// Formats minor units as a JSON number with two decimals, the format
    /// Helcim documents for `transactionAmount` (CAD and USD only).
    /// Package-private for the tests.
    static String decimal(long amount) {
        long abs = Math.abs(amount);
        long cents = abs % 100;
        return (amount < 0 ? "-" : "") + abs / 100 + "." + (cents < 10 ? "0" : "") + cents;
    }

    /// A unique invoice number for a sale with no reference.
    private static String nextKey() {
        keyCounter++;
        return "cn1-" + Long.toString(System.currentTimeMillis(), 36) + "-" + keyCounter + "-"
                + Long.toString((long) (Math.random() * Integer.MAX_VALUE), 36);
    }

    /// Parses a JSON object or array; null when unreadable.
    static Object parseAny(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        try {
            Map<String, Object> m = JSONParser.parseJSON(text);
            Object root = m.get("root");
            // JSONParser wraps a top level array as "root".
            return root instanceof List && m.size() == 1 ? root : m;
        } catch (IOException e) {
            return null;
        }
    }

    private static String errorMessage(Object json, int status) {
        Map<String, Object> m = map(json);
        Object errors = m == null ? null : m.get("errors");
        String e = text(errors);
        return e != null ? e : "Helcim answered HTTP " + status;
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

    /// A string or a whole number as text; Helcim's examples show IDs and
    /// card digits both ways.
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
        final String invoice;
        long giveUpAt;
        long declinedAt;
        boolean accepted;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String invoice) {
            this.out = out;
            this.invoice = invoice;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "helcim". Its
    /// settings:
    ///
    /// - `deviceCode`: the device's four character code (required)
    /// - `apiToken`: the API token, or absent when your server adds it
    /// - `apiBase`: another base URL, such as your server; defaults to
    ///   Helcim's API
    public static void register() {
        TerminalRegistry.register("helcim", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            HelcimTerminal t = new HelcimTerminal(s.require("deviceCode"), s.get("apiToken"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
