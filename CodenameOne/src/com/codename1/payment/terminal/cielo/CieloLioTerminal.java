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
package com.codename1.payment.terminal.cielo;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalFactory;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// A Cielo LIO terminal, driven by an app that runs on the LIO itself
/// through the LIO deep link integration.
///
/// A sale opens `lio://payment` with the order as Base64 JSON; the LIO's
/// payment app takes the card and then opens the app's own callback URL with
/// the result. The app must route that URL to [#onCallback(String)], which
/// completes the pending operation. Register the callback scheme as the
/// Android intent filter the LIO documentation describes, and pass every URL
/// the app is opened with (for example from `AppArg` in `start()`) to
/// [#onCallback(String)]; it returns false for URLs that are not its own.
///
/// ```java
/// CieloLioTerminal terminal = new CieloLioTerminal("my-client-id", "my-access-token", "order://response");
/// terminal.collect(new TerminalPaymentRequest(1000, "BRL").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// // later, when the app is opened with the callback URL:
/// String openedWith = "order://response?response=e30%3D&responsecode=0";
/// terminal.onCallback(openedWith);
/// ```
///
/// #### Credentials
///
/// The deep link carries the Client-ID and access token from Cielo's
/// developer portal in the request itself, so they live on the LIO. The LIO
/// is the merchant's own device, not a customer's phone; still, fetch them
/// from your server rather than compiling them into the app.
///
/// #### What it does
///
/// - Sales in Brazilian reais. [#setPaymentCode(String)] fixes the payment
///   method (such as `CREDITO_AVISTA` or `DEBITO_AVISTA`); otherwise the
///   card holder picks it on the LIO.
/// - [#reverse(String)] cancels a payment through `lio://payment-reversal`.
///
/// The transaction ID this class reports joins what the reversal needs:
/// `orderId:cieloCode:authCode:amount`; pass it back unchanged. If the
/// callback never arrives within [#setMaxWait(long)], the operation fails
/// with [TerminalOutcomeUnknownException]: the payment may have gone
/// through, so check the LIO's order list before charging again.
/// [#cancel()] cannot stop the LIO's payment screen; cancel on the device.
///
/// Cielo also documents an Order Manager REST API, but it only stages orders
/// that an operator then opens and pays by hand on the LIO, and its published
/// order fields and status table disagree with each other; it is not used.
public class CieloLioTerminal extends PaymentTerminal {
    private static final Random RANDOM = new Random();

    private String clientId;
    private String accessToken;
    private final String callbackUrl;
    private String merchantCode;
    private String paymentCode;
    private long maxWait = 10 * 60 * 1000L;
    private Pending current;

    /// #### Parameters
    ///
    /// - `clientId`: the Client-ID from Cielo's developer portal
    ///
    /// - `accessToken`: the access token from Cielo's developer portal
    ///
    /// - `callbackUrl`: the URL the LIO opens with the result, in a scheme
    ///   this app handles, such as `order://response`
    public CieloLioTerminal(String clientId, String accessToken, String callbackUrl) {
        if (clientId == null || clientId.length() == 0) {
            throw new IllegalArgumentException("clientId");
        }
        if (accessToken == null || accessToken.length() == 0) {
            throw new IllegalArgumentException("accessToken");
        }
        if (callbackUrl == null || callbackUrl.length() == 0) {
            throw new IllegalArgumentException("callbackUrl");
        }
        this.clientId = clientId;
        this.accessToken = accessToken;
        this.callbackUrl = callbackUrl;
    }

    /// Replaces the credentials, such as when the access token is renewed.
    ///
    /// #### Parameters
    ///
    /// - `clientId`: the Client-ID
    ///
    /// - `accessToken`: the access token
    public void setCredentials(String clientId, String accessToken) {
        this.clientId = clientId;
        this.accessToken = accessToken;
    }

    /// Sets the 16 digit establishment code, for a LIO serving several
    /// establishments.
    ///
    /// #### Parameters
    ///
    /// - `merchantCode`: the establishment code, or null for the default
    public void setMerchantCode(String merchantCode) {
        this.merchantCode = merchantCode;
    }

    /// Fixes the payment method, such as `CREDITO_AVISTA`, `DEBITO_AVISTA`
    /// or `PIX`.
    ///
    /// #### Parameters
    ///
    /// - `paymentCode`: the Cielo payment code, or null to let the card
    ///   holder choose
    public void setPaymentCode(String paymentCode) {
        this.paymentCode = paymentCode;
    }

    /// How long to wait for the callback before reporting an unknown
    /// outcome. Defaults to ten minutes.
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
            case REVERSAL:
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
        if (!"BRL".equalsIgnoreCase(request.getCurrency())) {
            return failed(new IllegalArgumentException("The LIO charges in BRL only, not " + request.getCurrency()));
        }
        String reference = request.getReference() != null ? request.getReference() : newReference();
        String amount = String.valueOf(request.getAmount());
        StringBuilder b = new StringBuilder();
        b.append("{\"accessToken\":").append(quote(accessToken))
                .append(",\"clientID\":").append(quote(clientId))
                .append(",\"reference\":").append(quote(reference))
                .append(",\"value\":").append(quote(amount));
        if (merchantCode != null) {
            b.append(",\"merchantCode\":").append(quote(merchantCode));
        }
        if (paymentCode != null) {
            b.append(",\"paymentCode\":").append(quote(paymentCode));
        }
        // Cielo's field table gives unitPrice in cents while one example
        // shows reais; the order total ("value") is in cents either way, so
        // the single item carries the same cents value.
        b.append(",\"items\":[{\"sku\":").append(quote(reference))
                .append(",\"name\":").append(quote(reference))
                .append(",\"unitPrice\":").append(amount)
                .append(",\"quantity\":1,\"unitOfMeasure\":\"UNIDADE\"}]}");
        return start("lio://payment", b.toString(), reference, false);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        String[] parts = transactionId == null ? null : Util.split(transactionId, ":");
        if (parts == null || parts.length != 4 || parts[0].length() == 0 || !digits(parts[3])) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        StringBuilder b = new StringBuilder();
        b.append("{\"id\":").append(quote(parts[0]))
                .append(",\"clientID\":").append(quote(clientId))
                .append(",\"accessToken\":").append(quote(accessToken))
                .append(",\"cieloCode\":").append(quote(parts[1]))
                .append(",\"authCode\":").append(quote(parts[2]))
                .append(",\"value\":").append(parts[3]).append('}');
        return start("lio://payment-reversal", b.toString(), parts[0], true);
    }

    /// Does nothing: the deep link integration has no way to withdraw a
    /// request the LIO's payment app is showing. Cancel on the device; the
    /// callback then reports the cancellation.
    @Override
    public void cancel() {
        // Not available through the deep link.
    }

    /// Completes the pending operation from the URL the LIO opened this app
    /// with.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL the app was opened with
    ///
    /// #### Returns
    ///
    /// true if the URL was this terminal's callback and settled the pending
    /// operation; false for any other URL, or when nothing is pending
    public boolean onCallback(String url) {
        Pending p = current;
        if (url == null || p == null || !url.startsWith(callbackUrl)) {
            return false;
        }
        String response = param(url, "response");
        Map<String, Object> json = response == null ? null : decode(response);
        if (json == null) {
            unknown(p, "The LIO's answer could not be read");
            return true;
        }
        Object code = json.get("code");
        if (code != null && json.get("payments") == null) {
            // Errors carry a code and a reason whatever responsecode says:
            // Cielo's own error example arrives with responsecode=0.
            String reason = string(json.get("reason"));
            String c = String.valueOf(code);
            if ("1".equals(c) || "1.0".equals(c)) {
                finish(p, new TerminalResult(TerminalResult.Status.CANCELED, null, reason));
            } else if ("3".equals(c) || "3.0".equals(c)) {
                finish(p, new TerminalResult(TerminalResult.Status.DECLINED, null, reason));
            } else {
                // 2 (generic error, invalid request) and 4 (authentication):
                // the LIO refused the request before taking a card.
                fail(p, new IOException(reason != null ? reason : "The LIO answered code " + c));
            }
            return true;
        }
        Map<String, Object> payment = firstPayment(json);
        if (payment == null) {
            unknown(p, "The LIO answered without a payment");
            return true;
        }
        finish(p, result(json, payment, p.reference));
        return true;
    }

    private AsyncResource<TerminalResult> start(String base, String request, String reference, boolean reversal) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (current != null) {
            out.error(new IllegalStateException("An operation is already in progress on the LIO"));
            return out;
        }
        final Pending p = new Pending(out, reference, reversal);
        current = p;
        String encoded;
        try {
            encoded = Base64.encodeNoNewline(request.getBytes("UTF-8"));
        } catch (UnsupportedEncodingException e) {
            current = null;
            out.error(e);
            return out;
        }
        // Cielo's examples paste the Base64 raw; its '+', '/' and '=' are
        // URL encoded here, which Android's query parsing decodes.
        launch(base + "?request=" + Util.encodeUrl(encoded) + "&urlCallback=" + Util.encodeUrl(callbackUrl));
        schedule((int) Math.min(Integer.MAX_VALUE, Math.max(0, maxWait)), new Runnable() {
            @Override
            public void run() {
                if (!p.done) {
                    unknown(p, "The LIO did not answer");
                }
            }
        });
        return out;
    }

    /// Opens a deep link on the LIO. Overridable for tests.
    ///
    /// #### Parameters
    ///
    /// - `url`: the deep link
    protected void launch(String url) {
        Display.getInstance().execute(url);
    }

    /// Runs `task` on the EDT after `delay` milliseconds. Overridable so a
    /// subclass can drive the timeout from its own clock.
    ///
    /// #### Parameters
    ///
    /// - `delay`: the delay in milliseconds
    ///
    /// - `task`: what to run
    protected void schedule(int delay, Runnable task) {
        CN.setTimeout(delay, task);
    }

    private static TerminalResult result(Map<String, Object> order, Map<String, Object> payment, String reference) {
        String orderId = string(order.get("id"));
        String cieloCode = string(payment.get("cieloCode"));
        String authCode = string(payment.get("authCode"));
        long amount = number(payment.get("amount"));
        if (amount < 0) {
            amount = number(order.get("paidAmount"));
        }
        String id = orderId == null ? null : orderId + ":" + (cieloCode == null ? "" : cieloCode) + ":"
                + (authCode == null ? "" : authCode) + ":" + (amount < 0 ? 0 : amount);
        TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(id)
                .reference(reference);
        if (amount >= 0) {
            b.amount(amount, "BRL");
        }
        CardReceipt c = new CardReceipt();
        c.setBrand(string(payment.get("brand")));
        c.setMaskedPan(string(payment.get("mask")));
        c.setAuthorizationCode(authCode);
        c.setMerchantId(string(payment.get("merchantCode")));
        Object fields = payment.get("paymentFields");
        if (fields instanceof Map) {
            Map<?, ?> f = (Map<?, ?>) fields;
            c.setApplicationLabel(string(f.get("cardLabelApplication")));
            if (c.getMaskedPan() == null) {
                c.setMaskedPan(string(f.get("pan")));
            }
        }
        b.receipt(c);
        return b.build();
    }

    private static Map<String, Object> firstPayment(Map<String, Object> json) {
        Object list = json.get("payments");
        if (list instanceof List && !((List<?>) list).isEmpty()) {
            Object first = ((List<?>) list).get(0);
            if (first instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) first;
                return m;
            }
        }
        return null;
    }

    /// The URL decoded value of a query parameter; null when absent.
    static String param(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0) {
            return null;
        }
        for (String pair : Util.split(url.substring(q + 1), "&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && name.equals(pair.substring(0, eq))) {
                return Util.decode(pair.substring(eq + 1), "UTF-8", false);
            }
        }
        return null;
    }

    private static Map<String, Object> decode(String base64) {
        try {
            byte[] bytes = Base64.decode(base64.getBytes("UTF-8"));
            if (bytes == null) {
                return null;
            }
            return JSONParser.parseJSON(new String(bytes, "UTF-8"));
        } catch (IOException e) {
            return null;
        }
    }

    private void unknown(Pending p, String why) {
        fail(p, new TerminalOutcomeUnknownException(why + "; check order " + p.reference
                + " in the LIO's order list before " + (p.reversal ? "cancelling" : "charging") + " again",
                p.reference));
    }

    private void finish(Pending p, TerminalResult r) {
        if (p.done) {
            return;
        }
        p.done = true;
        if (current == p) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            current = null;
        }
        p.out.complete(r);
    }

    private void fail(Pending p, Throwable t) {
        if (p.done) {
            return;
        }
        p.done = true;
        if (current == p) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            current = null;
        }
        p.out.error(t);
    }

    private static String newReference() {
        StringBuilder b = new StringBuilder(24);
        for (int i = 0; i < 24; i++) {
            b.append(Character.forDigit(RANDOM.nextInt(16), 16));
        }
        return b.toString();
    }

    private static boolean digits(String s) {
        if (s.length() == 0 || s.length() > 18) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof String && digits((String) o)) {
            return Long.parseLong((String) o);
        }
        return -1;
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

    private static String string(Object o) {
        if (o instanceof String) {
            return (String) o;
        }
        if (o instanceof Number) {
            // The parser reads JSON numbers as doubles; IDs and codes are integral.
            double d = ((Number) o).doubleValue();
            // Above 2^53 the double has already lost digits: refuse it rather
            // than hand back an ID that names another transaction.
            if (Math.abs(d) >= 9007199254740992d) {
                return null;
            }
            return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
        return null;
    }

    /// One operation waiting for the LIO's callback.
    static final class Pending {
        final AsyncResource<TerminalResult> out;
        final String reference;
        final boolean reversal;
        boolean done;

        Pending(AsyncResource<TerminalResult> out, String reference, boolean reversal) {
            this.out = out;
            this.reference = reference;
            this.reversal = reversal;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "cielo". Its
    /// settings:
    ///
    /// - `clientId`: the Client-ID from Cielo's developer portal (required)
    /// - `accessToken`: the access token (required)
    /// - `callbackUrl`: the URL the LIO opens with the result (required)
    /// - `merchantCode`: the establishment code, for a LIO serving several
    /// - `paymentCode`: a fixed payment method, such as `CREDITO_AVISTA`
    public static void register() {
        TerminalRegistry.register("cielo", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            CieloLioTerminal t = new CieloLioTerminal(s.require("clientId"), s.require("accessToken"),
                    s.require("callbackUrl"));
            t.setMerchantCode(s.get("merchantCode"));
            t.setPaymentCode(s.get("paymentCode"));
            return t;
        }
    }
}
