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
package com.codename1.payment.terminal.paystack;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;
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
import java.util.Map;

/// A Paystack Terminal, driven through Paystack's REST API.
///
/// A sale checks that the terminal is online and available, creates a
/// payment request for the customer, pushes it to the terminal as an
/// `invoice` event with the `process` action, and then reads the payment
/// request until Paystack reports it paid or failed. It is plain HTTPS and
/// JSON, so it works on every platform with no native SDK.
///
/// #### Credentials
///
/// Paystack's API takes the integration's secret key, which must not ship in
/// an app a customer can install. Pass null and point [#setApiBase(String)]
/// at your own server, which adds the key and forwards the same paths to
/// Paystack. Test and live mode follow the key.
///
/// ```java
/// String secretKey = null; // null: your server adds the key
/// PaystackTerminal terminal = new PaystackTerminal("Z0R4orOU", "CUS_xqp6o5oja5cackf", secretKey);
/// terminal.collect(new TerminalPaymentRequest(10000, "NGN").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales, and [#lookup(String)] of a payment request by its ID, which is
///   the transaction ID this class reports.
///
/// A payment request needs a customer, so the terminal is created with the
/// customer code (or ID) to bill; walk-in sales typically use one customer
/// kept for the till. The request is created with email notification off,
/// so only the terminal can collect it. Paystack documents no way to take a
/// pushed request back off the terminal, so [#cancel()] does nothing and
/// the card holder cancels on the terminal. Refunds, pre-authorizations,
/// tips and cashback are not part of Paystack's terminal flow and are not
/// supported.
public class PaystackTerminal extends PaymentTerminal {
    private static final String API = "https://api.paystack.co";

    private final String terminalId;
    private final String customer;
    private final String secretKey;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Sale current;

    /// #### Parameters
    ///
    /// - `terminalId`: the terminal's ID
    ///
    /// - `customer`: the code or ID of the Paystack customer each payment
    ///   request is issued to
    ///
    /// - `secretKey`: sent as a bearer token; may be null when your own
    ///   server adds it
    public PaystackTerminal(String terminalId, String customer, String secretKey) {
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        if (customer == null || customer.length() == 0) {
            throw new IllegalArgumentException("customer");
        }
        this.terminalId = terminalId;
        this.customer = customer;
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

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// How often the payment request is read, in milliseconds. Defaults to
    /// one second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a pushed payment request may stay pending before it is
    /// reported as an unknown outcome. Defaults to five minutes.
    ///
    /// #### Parameters
    ///
    /// - `maxWait`: the limit in milliseconds
    public void setMaxWait(long maxWait) {
        this.maxWait = maxWait;
    }

    @Override
    public boolean supports(TerminalOperation operation) {
        return operation == TerminalOperation.SALE || operation == TerminalOperation.LOOKUP;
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
        Sale s = new Sale(out, request.getReference());
        current = s;
        StringBuilder body = new StringBuilder();
        body.append("{\"customer\":").append(quote(customer))
                .append(",\"amount\":").append(request.getAmount())
                .append(",\"currency\":").append(quote(request.getCurrency()))
                .append(",\"send_notification\":false");
        if (request.getReference() != null) {
            body.append(",\"description\":").append(quote(request.getReference()));
        }
        body.append('}');
        checkPresence(s, body.toString());
        return out;
    }

    private void checkPresence(final Sale s, final String createBody) {
        transport.send("GET", apiBase + "/terminal/" + Util.encodeUrl(terminalId) + "/presence", headers(), null,
                null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        Map<String, Object> data = data(status, text);
                        if (data == null) {
                            fail(s, new IOException(errorMessage(text, status)));
                        } else if (!isTrue(data.get("online"))
                                || !isTrue(data.get("available"))) {
                            fail(s, new IOException("Paystack terminal " + terminalId
                                    + " is offline or busy"));
                        } else {
                            createRequest(s, createBody);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        fail(s, error);
                    }
                });
    }

    private void createRequest(final Sale s, String body) {
        transport.send("POST", apiBase + "/paymentrequest", headers(), "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        Map<String, Object> data = data(status, text);
                        String id = data == null ? null : idString(data.get("id"));
                        if (id == null) {
                            // Whatever Paystack did, nothing was pushed to
                            // the terminal and notification is off, so no
                            // card can pay this request.
                            fail(s, new IOException(errorMessage(text, status)));
                            return;
                        }
                        s.requestId = id;
                        s.giveUpAt = System.currentTimeMillis() + maxWait;
                        push(s, data.get("id"), string(data.get("offline_reference")));
                    }

                    @Override
                    public void onError(Throwable error) {
                        // As above: an unpushed request cannot be paid at
                        // the terminal.
                        fail(s, error);
                    }
                });
    }

    private void push(final Sale s, Object id, String offlineReference) {
        StringBuilder body = new StringBuilder("{\"type\":\"invoice\",\"action\":\"process\",\"data\":{\"id\":");
        body.append(id instanceof Number ? Long.toString(((Number) id).longValue()) : quote(String.valueOf(id)));
        if (offlineReference != null) {
            body.append(",\"reference\":").append(quote(offlineReference));
        }
        body.append("}}");
        transport.send("POST", apiBase + "/terminal/" + Util.encodeUrl(terminalId) + "/event", headers(),
                "application/json", body.toString(), new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if (status >= 400 && status < 500) {
                            // Paystack refused the event: the terminal never
                            // received the request.
                            fail(s, new IOException(errorMessage(text, status)));
                        } else {
                            // Accepted, or an answer that proves nothing (5xx):
                            // the request may be on the terminal, so read it.
                            schedulePoll(s);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        schedulePoll(s);
                    }
                });
    }

    @Override
    public void cancel() {
        // Paystack documents no call that withdraws a pushed request from the
        // terminal; the card holder cancels on the device.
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
            fail(s, new TerminalOutcomeUnknownException("Paystack has not settled payment request " + s.requestId
                    + "; check it before charging again", s.requestId));
            return;
        }
        transport.send("GET", requestUrl(s.requestId), headers(), null, null, new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                if (s.done) {
                    return;
                }
                TerminalResult r = requestResult(data(status, text), s.reference);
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

    @Override
    public AsyncResource<TerminalResult> lookup(final String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        transport.send("GET", requestUrl(reference), headers(), null, null, new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                Map<String, Object> data = data(status, text);
                TerminalResult r = requestResult(data, null);
                if (data == null) {
                    out.error(new IOException(errorMessage(text, status)));
                } else if (r == null) {
                    out.error(new IOException("Paystack has not settled payment request " + reference));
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

    /// Maps a payment request; null while it is not final (`draft`,
    /// `pending`). Package-private for the tests.
    static TerminalResult requestResult(Map<String, Object> request, String reference) {
        if (request == null) {
            return null;
        }
        String status = string(request.get("status"));
        TerminalResult.Status st;
        if (isTrue(request.get("paid")) || "success".equals(status)) {
            st = TerminalResult.Status.APPROVED;
        } else if ("failed".equals(status)) {
            st = TerminalResult.Status.DECLINED;
        } else {
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(st).transactionId(idString(request.get("id")))
                .message(status)
                .reference(reference != null ? reference : string(request.get("description")));
        Object amount = request.get("amount");
        if (amount instanceof Number) {
            b.amount(((Number) amount).longValue(), string(request.get("currency")));
        }
        return b.build();
    }

    private String requestUrl(String id) {
        return apiBase + "/paymentrequest/" + Util.encodeUrl(id);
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

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        if (secretKey != null) {
            h.put("Authorization", "Bearer " + secretKey);
        }
        return h;
    }

    /// The `data` object of a successful Paystack answer; null otherwise.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(int status, String text) {
        if (status < 200 || status >= 300) {
            return null;
        }
        Map<String, Object> json = parse(text);
        if (json == null || !isTrue(json.get("status"))) {
            return null;
        }
        Object d = json.get("data");
        return d instanceof Map ? (Map<String, Object>) d : null;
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

    private static String errorMessage(String text, int status) {
        Map<String, Object> json = parse(text);
        String m = json == null ? null : string(json.get("message"));
        return m != null ? m : "Paystack answered HTTP " + status;
    }

    /// A numeric or string ID as text; null when absent.
    private static String idString(Object o) {
        if (o instanceof Number) {
            return Long.toString(((Number) o).longValue());
        }
        return string(o);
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

    /// A JSON true, which the parser reports as a Boolean or as the string
    /// "true" depending on its settings.
    private static boolean isTrue(Object o) {
        return Boolean.TRUE.equals(o) || "true".equals(o);
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// One sale's state.
    static final class Sale {
        final AsyncResource<TerminalResult> out;
        final String reference;
        String requestId;
        long giveUpAt;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String reference) {
            this.out = out;
            this.reference = reference;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "paystack". Its
    /// settings:
    ///
    /// - `terminalId`: the terminal's ID (required)
    /// - `customer`: the customer code or ID payment requests are issued to
    ///   (required)
    /// - `secretKey`: the secret key, or absent when your server adds it
    /// - `apiBase`: another base URL, such as your server; defaults to
    ///   Paystack's API
    public static void register() {
        TerminalRegistry.register("paystack", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            PaystackTerminal t = new PaystackTerminal(s.require("terminalId"), s.require("customer"),
                    s.get("secretKey"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
