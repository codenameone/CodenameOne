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
package com.codename1.payment.terminal.clover;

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
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/// A Clover Flex, Mini or Compact, driven through Clover's REST Pay Display
/// API.
///
/// Every call is one HTTPS request that Clover holds open until the device
/// finishes: a sale answers once the customer has paid, declined or
/// canceled. It works through Clover's cloud (the default) or, with
/// [#setApiBase(String)], straight to the device on the local network at
/// `https://<device address>:12346/connect`.
///
/// #### Credentials
///
/// Clover wants an OAuth API token, which must not ship in an app a customer
/// can install. Pass null and point [#setApiBase(String)] at your own server,
/// which adds the token and forwards the same paths to Clover. The device
/// ID and the POS ID (your Remote App ID's integration) are not secrets.
///
/// ```java
/// String apiToken = null; // null: your server adds the token
/// CloverTerminal terminal = new CloverTerminal("C043UQ93340123", "till-1", apiToken);
/// terminal.collect(new TerminalPaymentRequest(1250, "USD").setReference("order7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales. A fixed tip from [TerminalPaymentRequest#getTipAmount()] closes
///   the sale with that tip; Clover's API has no field to prompt for one on
///   the device, so asking the customer for a tip is not supported.
/// - Pre-authorizations, then [#capture(String, long, String)].
/// - [#reverse(String)] voids a payment.
/// - [#refund(TerminalRefundRequest)] refunds a payment by its ID.
/// - [#lookup(String)] reads a payment by the external payment ID it was
///   started with: the request's provider reference, else its reference.
///
/// Clover's guidance is that a request answered HTTP 500 or not at all must
/// not be repeated blindly, so none is. A sale whose answer is lost is
/// looked up by its external payment ID; when even that fails the outcome
/// is reported as unknown, carrying that ID. Starts against Clover's cloud
/// sandbox; Clover's reference documents no production URL of its own, so
/// production goes through [#setApiBase(String)].
public class CloverTerminal extends PaymentTerminal {
    private static final String SANDBOX = "https://apisandbox.dev.clover.com/connect";
    private static int keyCounter;

    private final String deviceId;
    private final String posId;
    private final String apiToken;
    private String apiBase = SANDBOX;
    private String userAgent = "CodenameOne-PaymentTerminal/1.0";
    private TerminalTransport transport = new HttpTerminalTransport();
    private Sale current;

    /// #### Parameters
    ///
    /// - `deviceId`: the Clover device's ID or serial, sent as
    ///   `X-Clover-Device-Id`
    ///
    /// - `posId`: identifies this till, sent as `X-POS-Id`
    ///
    /// - `apiToken`: the OAuth API token, sent as a bearer token; may be null
    ///   when your own server adds it
    public CloverTerminal(String deviceId, String posId, String apiToken) {
        if (deviceId == null || deviceId.length() == 0) {
            throw new IllegalArgumentException("deviceId");
        }
        if (posId == null || posId.length() == 0) {
            throw new IllegalArgumentException("posId");
        }
        this.deviceId = deviceId;
        this.posId = posId;
        this.apiToken = apiToken;
    }

    /// Sends requests to another base URL: your own server, or the device
    /// itself in local mode (`https://<device address>:12346/connect`).
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, ending in `/connect` with no trailing slash
    public void setApiBase(String apiBase) {
        this.apiBase = apiBase;
    }

    /// Replaces the `User-Agent` header Clover requires, which it expects as
    /// `<AppName>/<Version>`.
    ///
    /// #### Parameters
    ///
    /// - `userAgent`: the header value
    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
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
            out.error(new IllegalStateException("A payment is already in progress on " + deviceId));
            return out;
        }
        final Sale s = new Sale(out, request.getReference(), externalId(request));
        current = s;
        StringBuilder body = new StringBuilder();
        body.append("{\"amount\":").append(request.getAmount())
                .append(",\"externalPaymentId\":").append(quote(s.externalId));
        if (request.isPreAuthorization()) {
            body.append(",\"capture\":false,\"final\":false");
        } else if (request.getTipAmount() > 0) {
            // Clover accepts a tip only on a final (closed) sale.
            body.append(",\"capture\":true,\"final\":true,\"tipAmount\":").append(request.getTipAmount());
        } else {
            body.append(",\"capture\":true");
        }
        body.append('}');
        transport.send("POST", apiBase + "/v1/payments", headers(true), "application/json", body.toString(),
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if (status == 209) {
                            finish(s, new TerminalResult.Builder(TerminalResult.Status.CANCELED)
                                    .reference(s.reference).message("Canceled").build());
                            return;
                        }
                        Map<String, Object> json = parse(text);
                        if (status == 200) {
                            TerminalResult r = json == null ? null
                                    : paymentResult(map(json.get("payment")), s.reference);
                            if (r != null) {
                                finish(s, r);
                            } else {
                                recover(s);
                            }
                        } else if (refused(status)) {
                            // 400, 401, 415, 501, 503 (busy): the device did
                            // not start this payment.
                            fail(s, new IOException(errorMessage(json, status)));
                        } else {
                            // 500 ("processing state indeterminate"), 504
                            // (the device did not answer in time) or anything
                            // undocumented.
                            recover(s);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        recover(s);
                    }
                });
        return out;
    }

    /// The sale's answer is lost: asks Clover for the payment by its
    /// external ID. Anything short of a decided payment is unknown.
    private void recover(final Sale s) {
        if (s.done) {
            return;
        }
        transport.send("GET", apiBase + "/v1/payments/external/" + Util.encodeUrl(s.externalId), headers(false),
                null, null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        Map<String, Object> json = status == 200 ? parse(text) : null;
                        TerminalResult r = json == null ? null : paymentResult(map(json.get("payment")), s.reference);
                        if (r != null) {
                            finish(s, r);
                        } else {
                            // Clover documents no "not found" answer, so a
                            // miss here cannot be read as a decline.
                            unknown(s);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        unknown(s);
                    }
                });
    }

    private void unknown(Sale s) {
        fail(s, new TerminalOutcomeUnknownException("Clover's answer was lost; look up external payment ID "
                + s.externalId + " before charging again", s.externalId));
    }

    @Override
    public void cancel() {
        Sale s = current;
        if (s == null || s.cancelRequested) {
            return;
        }
        s.cancelRequested = true;
        // Clover answers the held payment request with 209 once canceled.
        transport.send("POST", apiBase + "/v1/device/cancel", headers(false), "application/json", "{}",
                TerminalTransport.IGNORE);
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return call("/v1/payments/" + Util.encodeUrl(transactionId) + "/capture", "{\"amount\":" + amount + "}",
                transactionId, Kind.CAPTURE);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        if (transactionId == null || transactionId.length() == 0) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        return call("/v1/payments/" + Util.encodeUrl(transactionId) + "/void", "{\"voidReason\":\"USER_CANCEL\"}",
                transactionId, Kind.VOID);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (request.isUnlinked()) {
            return unsupported(TerminalOperation.UNLINKED_REFUND);
        }
        String paymentId = request.getOriginalTransactionId();
        return call("/v1/payments/" + Util.encodeUrl(paymentId) + "/refunds",
                "{\"amount\":" + request.getAmount() + "}", paymentId, Kind.REFUND);
    }

    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        transport.send("GET", apiBase + "/v1/payments/external/" + Util.encodeUrl(reference), headers(false),
                null, null, new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        Map<String, Object> json = parse(text);
                        TerminalResult r = status == 200 && json != null
                                ? paymentResult(map(json.get("payment")), null) : null;
                        if (r != null) {
                            out.complete(r);
                        } else {
                            out.error(new IOException(status == 200 ? "Clover answered no decided payment"
                                    : errorMessage(json, status)));
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        out.error(error);
                    }
                });
        return out;
    }

    /// Captures, voids or refunds a payment. HTTP 500, 504 or a lost answer
    /// is an unknown outcome: Clover says not to repeat those blindly.
    private AsyncResource<TerminalResult> call(String path, String body, final String paymentId, final Kind kind) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        transport.send("POST", apiBase + path, headers(true), "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        Map<String, Object> json = parse(text);
                        if (status == 200 && json != null) {
                            TerminalResult r = answer(kind, json, paymentId);
                            if (r == null) {
                                lost(out, paymentId);
                            } else {
                                out.complete(r);
                            }
                        } else if (status == 209) {
                            out.complete(new TerminalResult.Builder(TerminalResult.Status.CANCELED)
                                    .transactionId(paymentId).message("Canceled").build());
                        } else if (refused(status)) {
                            out.complete(new TerminalResult.Builder(TerminalResult.Status.FAILED)
                                    .transactionId(paymentId).message(errorMessage(json, status)).build());
                        } else {
                            lost(out, paymentId);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        lost(out, paymentId);
                    }
                });
        return out;
    }

    /// True for the answers Clover documents as "do not repeat" refusals,
    /// where the device did not carry the operation out.
    private static boolean refused(int status) {
        // 408 is excluded: an intermediary can answer it after forwarding.
        return (status >= 400 && status < 500 && status != 408) || status == 501 || status == 503;
    }

    private static void lost(AsyncResource<TerminalResult> out, String paymentId) {
        out.error(new TerminalOutcomeUnknownException("Clover's answer was lost; check payment " + paymentId
                + " before retrying", paymentId));
    }

    /// Reads a 200 answer to a capture, void or refund; null when a refund
    /// answer carries no refund, so the outcome is unknown. Package-private
    /// for the tests.
    static TerminalResult answer(Kind kind, Map<String, Object> json, String paymentId) {
        if (kind == Kind.REFUND) {
            Map<String, Object> refund = map(json.get("refund"));
            if (refund == null) {
                // No refund object: whether it was issued is not known.
                return null;
            }
            Object voided = refund.get("voided");
            if (Boolean.TRUE.equals(voided) || "true".equals(String.valueOf(voided))) {
                return new TerminalResult.Builder(TerminalResult.Status.FAILED).transactionId(string(refund.get("id")))
                        .message("The refund was voided").build();
            }
            TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                    .transactionId(string(refund.get("id")));
            if (refund.get("amount") instanceof Number) {
                b.amount(((Number) refund.get("amount")).longValue(), null);
            }
            return b.build();
        }
        TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(paymentId);
        if (kind == Kind.CAPTURE) {
            if (json.get("amount") instanceof Number) {
                b.amount(((Number) json.get("amount")).longValue(), null);
            }
            if (json.get("tipAmount") instanceof Number) {
                b.tip(((Number) json.get("tipAmount")).longValue());
            }
        } else {
            b.message(string(json.get("voidStatus")));
        }
        return b.build();
    }

    /// Maps a Clover payment; null when there is none or it is not decided
    /// (INITIATED, VOIDING). Package-private for the tests.
    static TerminalResult paymentResult(Map<String, Object> payment, String reference) {
        if (payment == null) {
            return null;
        }
        String result = string(payment.get("result"));
        TerminalResult.Status s;
        if ("SUCCESS".equals(result) || "AUTH".equals(result) || "AUTH_COMPLETED".equals(result)
                || "VOID_FAILED".equals(result)) {
            s = TerminalResult.Status.APPROVED;
        } else if ("FAIL".equals(result)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("VOIDED".equals(result)) {
            s = TerminalResult.Status.CANCELED;
        } else {
            return null;
        }
        TerminalResult.Builder b = new TerminalResult.Builder(s).transactionId(string(payment.get("id")))
                .reference(reference != null ? reference : string(payment.get("externalPaymentId")))
                .message(result);
        if (payment.get("amount") instanceof Number) {
            long amount = ((Number) payment.get("amount")).longValue();
            long tip = payment.get("tipAmount") instanceof Number ? ((Number) payment.get("tipAmount")).longValue() : 0;
            b.amount(amount + tip, null);
            b.tip(tip);
        }
        Map<String, Object> card = map(payment.get("cardTransaction"));
        if (card != null) {
            b.receipt(receipt(card));
        }
        return b.build();
    }

    private static CardReceipt receipt(Map<String, Object> card) {
        CardReceipt r = new CardReceipt();
        r.setBrand(string(card.get("cardType")));
        String last4 = string(card.get("last4"));
        if (last4 != null) {
            r.setMaskedPan("**** **** **** " + last4);
        }
        r.setAuthorizationCode(string(card.get("authCode")));
        String entry = string(card.get("entryType"));
        if ("EMV_CONTACT".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CHIP);
        } else if ("EMV_CONTACTLESS".equals(entry) || "MSD_CONTACTLESS".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
        } else if ("SWIPED".equals(entry) || "OFFLINE_SWIPED".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
        } else if ("KEYED".equals(entry) || "OFFLINE_KEYED".equals(entry) || "PINPAD_MANUAL_ENTRY".equals(entry)) {
            r.setEntryMode(CardReceipt.EntryMode.MANUAL);
        }
        return r;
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

    private Map<String, String> headers(boolean idempotent) {
        Map<String, String> h = new HashMap<String, String>();
        if (apiToken != null) {
            h.put("Authorization", "Bearer " + apiToken);
        }
        h.put("User-Agent", userAgent);
        h.put("X-Clover-Device-Id", deviceId);
        h.put("X-POS-Id", posId);
        if (idempotent) {
            h.put("Idempotency-Key", nextKey());
        }
        return h;
    }

    /// The external payment ID: the provider reference, else the reference
    /// when it fits Clover's 32 characters, else a generated one.
    private static String externalId(TerminalPaymentRequest request) {
        String id = request.getProviderReference();
        if (id != null && id.length() > 0 && id.length() <= 32) {
            return id;
        }
        id = request.getReference();
        if (id != null && id.length() > 0 && id.length() <= 32) {
            return id;
        }
        return nextKey();
    }

    /// A unique alphanumeric key of at least 13 characters, as Clover's
    /// idempotency guide asks: the clock, a counter and a random part.
    static String nextKey() {
        keyCounter++;
        String k = Long.toString(System.currentTimeMillis(), 36) + keyCounter
                + Long.toString((long) (Math.random() * Long.MAX_VALUE), 36);
        return k.length() > 32 ? k.substring(0, 32) : k;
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
        return m != null ? m : "Clover answered HTTP " + status;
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

    /// The follow-up calls on a payment. Package-private for the tests.
    enum Kind {
        CAPTURE, VOID, REFUND
    }

    /// One sale's state.
    static final class Sale {
        final AsyncResource<TerminalResult> out;
        final String reference;
        final String externalId;
        boolean cancelRequested;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String reference, String externalId) {
            this.out = out;
            this.reference = reference;
            this.externalId = externalId;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "clover". Its
    /// settings:
    ///
    /// - `deviceId`: the Clover device ID (required)
    /// - `posId`: this till's POS ID (required)
    /// - `apiToken`: the OAuth API token, or absent when your server adds it
    /// - `apiBase`: another base URL -- your server, production, or the
    ///   device in local mode; defaults to Clover's cloud sandbox
    public static void register() {
        TerminalRegistry.register("clover", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            CloverTerminal t = new CloverTerminal(s.require("deviceId"), s.require("posId"), s.get("apiToken"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
