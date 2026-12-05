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
package com.codename1.payment.terminal.adyen;

import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;

/// Any Adyen payment terminal, through Adyen's cloud Terminal API.
///
/// Each payment is one synchronous `PaymentRequest` to Adyen's `/sync`
/// endpoint, answered once the customer has tapped (or after about 150
/// seconds). It is plain HTTPS and JSON, so it works on every platform --
/// the desktop ports, mobile and the web -- with no native SDK.
///
/// #### Credentials
///
/// The cloud Terminal API takes an API key, which must not ship in an app a
/// customer can install. On a till you control, use a key whose only role is
/// the Terminal API. Otherwise point [#setEndpoint(String)] at your own
/// server, which adds the key and forwards the body to Adyen.
///
/// ```java
/// String apiKey = null; // null: your endpoint adds the key
/// AdyenCloudTerminal terminal = new AdyenCloudTerminal(apiKey, "POS-1", "V400m-346403161");
/// terminal.collect(new TerminalPaymentRequest(1099, "EUR").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// Starts against Adyen's test environment; call [#setLive(boolean)] for
/// production.
public class AdyenCloudTerminal implements PaymentTerminal {
    private static final String TEST_BASE = "https://terminal-api-test.adyen.com";
    /// How often a lost answer is followed up with a status request: past
    /// the 150 seconds a terminal waits for a card.
    private static final int STATUS_ATTEMPTS = 32;
    private static final int STATUS_RETRY_DELAY = 5000;
    private static final String LIVE_BASE = "https://terminal-api-live.adyen.com";

    private final String apiKey;
    private final String saleId;
    private final String poiId;
    private String base = TEST_BASE;
    private TerminalTransport transport = new HttpTerminalTransport();
    private static int serviceCounter;

    private AsyncResource<TerminalResult> pending;
    private String pendingServiceId;
    private boolean cancelRequested;

    /// #### Parameters
    ///
    /// - `apiKey`: the Terminal API key, sent as `X-API-Key`; may be null when
    ///   the transport or your own server authenticates instead
    ///
    /// - `saleId`: your identifier for this point of sale, such as a till
    ///   number
    ///
    /// - `poiId`: the terminal's ID, `[model]-[serial number]`
    public AdyenCloudTerminal(String apiKey, String saleId, String poiId) {
        if (saleId == null || saleId.length() == 0) {
            throw new IllegalArgumentException("saleId");
        }
        if (poiId == null || poiId.length() == 0) {
            throw new IllegalArgumentException("poiId");
        }
        this.apiKey = apiKey;
        this.saleId = saleId;
        this.poiId = poiId;
    }

    /// Switches between Adyen's test (the default) and live endpoints.
    ///
    /// #### Parameters
    ///
    /// - `live`: true for production
    public void setLive(boolean live) {
        base = live ? LIVE_BASE : TEST_BASE;
    }

    /// Sends requests to another base URL, such as a server of yours that
    /// adds the API key. The paths `/sync` and `/async` are appended.
    ///
    /// #### Parameters
    ///
    /// - `endpoint`: the base URL, with no trailing slash
    public void setEndpoint(String endpoint) {
        base = endpoint;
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
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (pending != null) {
            out.error(new IllegalStateException("A payment is already in progress on " + poiId));
            return out;
        }
        final String serviceId = nextServiceId();
        pending = out;
        pendingServiceId = serviceId;
        cancelRequested = false;
        String reference = request.getReference() != null ? request.getReference() : serviceId;
        String body = "{\"SaleToPOIRequest\":{"
                + header("Payment", serviceId) + ","
                + "\"PaymentRequest\":{"
                + "\"SaleData\":{\"SaleTransactionID\":{\"TransactionID\":" + quote(reference)
                + ",\"TimeStamp\":" + quote(timestamp()) + "}},"
                + "\"PaymentTransaction\":{\"AmountsReq\":{\"Currency\":" + quote(request.getCurrency())
                + ",\"RequestedAmount\":" + majorUnits(request.getAmount(), request.getCurrency())
                + "}}}}}";
        if (transport instanceof HttpTerminalTransport
                && !((HttpTerminalTransport) transport).prepareForLongRequest()) {
            Log.p("AdyenCloudTerminal: one network thread is busy; cancel() will reach the terminal"
                    + " only after the payment request ends", Log.WARNING);
        }
        transport.send("POST", base + "/sync", headers(), "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String responseBody) {
                        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
                            return;
                        }
                        if (status == 429 || status >= 500
                                || responseBody == null || responseBody.trim().length() == 0) {
                            // The terminal may still be taking the payment.
                            checkStatus(out, serviceId, 0);
                            return;
                        }
                        if (status < 200 || status >= 300) {
                            fail(new IOException("Adyen answered HTTP " + status + ": " + responseBody));
                            return;
                        }
                        try {
                            finish(parseResponse(responseBody, cancelRequested));
                        } catch (IOException e) {
                            fail(e);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (pending == out) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
                            // A dropped connection says nothing about the
                            // payment, which may have been charged: ask.
                            checkStatus(out, serviceId, 0);
                        }
                    }
                });
        return out;
    }

    @Override
    public void cancel() {
        if (pending == null || cancelRequested) {
            return;
        }
        cancelRequested = true;
        // The synchronous payment request answers with the outcome.
        sendAbort(pendingServiceId);
    }

    private void sendAbort(String serviceId) {
        String body = "{\"SaleToPOIRequest\":{"
                + header("Abort", nextServiceId()) + ","
                + "\"AbortRequest\":{\"AbortReason\":\"MerchantAbort\",\"MessageReference\":{"
                + "\"MessageCategory\":\"Payment\",\"SaleID\":" + quote(saleId)
                + ",\"ServiceID\":" + quote(serviceId) + "}}}}";
        transport.send("POST", base + "/async", headers(), "application/json", body,
                TerminalTransport.IGNORE);
    }

    /// Asks the terminal what became of the payment `serviceId` after its
    /// answer was lost, so a charged card is never reported as an error that
    /// invites a second charge. Repeats while the terminal says the payment
    /// is still in progress, up to [#STATUS_ATTEMPTS] times.
    private void checkStatus(final AsyncResource<TerminalResult> out, final String serviceId,
            final int attempt) {
        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
            return;
        }
        if (attempt >= STATUS_ATTEMPTS) {
            // Stop the terminal from finishing a payment nobody is waiting
            // for any more; it may still have been charged already.
            sendAbort(serviceId);
            fail(new IOException("The answer from Adyen was lost and the payment's outcome is unknown;"
                    + " look up sale " + saleId + " service " + serviceId + " before charging again"));
            return;
        }
        String body = "{\"SaleToPOIRequest\":{"
                + header("TransactionStatus", nextServiceId()) + ","
                + "\"TransactionStatusRequest\":{\"ReceiptReprintFlag\":false,"
                + "\"MessageReference\":{\"MessageCategory\":\"Payment\",\"SaleID\":" + quote(saleId)
                + ",\"ServiceID\":" + quote(serviceId) + "}}}}";
        transport.send("POST", base + "/sync", headers(), "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String responseBody) {
                        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the payment in flight
                            return;
                        }
                        TerminalResult r = null;
                        if (status >= 200 && status < 300) {
                            try {
                                r = parseStatusResponse(responseBody, cancelRequested);
                            } catch (IOException e) {
                                r = null;
                            }
                        }
                        if (r != null) {
                            finish(r);
                        } else {
                            retryStatus(out, serviceId, attempt);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        retryStatus(out, serviceId, attempt);
                    }
                });
    }

    private void retryStatus(final AsyncResource<TerminalResult> out, final String serviceId,
            final int attempt) {
        schedule(STATUS_RETRY_DELAY, new Runnable() {
            @Override
            public void run() {
                checkStatus(out, serviceId, attempt + 1);
            }
        });
    }

    /// Runs `task` on the EDT after `delay` milliseconds. Overridable so a
    /// subclass can drive the retries from its own clock.
    ///
    /// #### Parameters
    ///
    /// - `delay`: the delay in milliseconds
    ///
    /// - `task`: what to run
    protected void schedule(int delay, Runnable task) {
        CN.setTimeout(delay, task);
    }

    /// Maps a `TransactionStatus` answer to the payment's result, or null
    /// while the outcome is not known yet (in progress, or no answer the
    /// terminal could find). Package-private for the tests.
    static TerminalResult parseStatusResponse(String body, boolean cancelRequested) throws IOException {
        if (body == null || body.trim().length() == 0) {
            return null;
        }
        Map<String, Object> root = JSONParser.parseJSON(body);
        Map<String, Object> resp = map(root.get("SaleToPOIResponse"));
        Map<String, Object> status = resp == null ? null : map(resp.get("TransactionStatusResponse"));
        Map<String, Object> response = status == null ? null : map(status.get("Response"));
        if (response == null || !"Success".equals(string(response.get("Result")))) {
            return null;
        }
        Map<String, Object> repeated = map(status.get("RepeatedMessageResponse"));
        Map<String, Object> body2 = repeated == null ? null
                : map(repeated.get("RepeatedResponseMessageBody"));
        Map<String, Object> payment = body2 == null ? null : map(body2.get("PaymentResponse"));
        return payment == null ? null : parsePayment(payment, cancelRequested);
    }

    /// Maps a `/sync` answer to a result. Package-private for the tests.
    static TerminalResult parseResponse(String body, boolean cancelRequested) throws IOException {
        if (body == null || body.trim().length() == 0) {
            throw new IOException("Adyen answered an empty body");
        }
        Map<String, Object> root = JSONParser.parseJSON(body);
        Map<String, Object> resp = map(root.get("SaleToPOIResponse"));
        Map<String, Object> payment = resp == null ? null : map(resp.get("PaymentResponse"));
        if (payment == null) {
            // An EventNotification (the terminal rejected the request
            // outright) arrives inside a SaleToPOIRequest.
            Map<String, Object> req = map(root.get("SaleToPOIRequest"));
            Map<String, Object> event = req == null ? null : map(req.get("EventNotification"));
            String detail = event == null ? null : string(event.get("EventDetails"));
            if (detail == null && event != null) {
                detail = string(event.get("EventToNotify"));
            }
            return new TerminalResult(TerminalResult.Status.FAILED, null,
                    detail != null ? detail : "Adyen answered no PaymentResponse");
        }
        return parsePayment(payment, cancelRequested);
    }

    private static TerminalResult parsePayment(Map<String, Object> payment, boolean cancelRequested) {
        Map<String, Object> response = map(payment.get("Response"));
        String result = response == null ? null : string(response.get("Result"));
        String condition = response == null ? null : string(response.get("ErrorCondition"));
        String additional = response == null ? null : string(response.get("AdditionalResponse"));
        String pspReference = formValue(additional, "pspReference");
        if (pspReference == null) {
            Map<String, Object> poiData = map(payment.get("POIData"));
            Map<String, Object> poiTx = poiData == null ? null : map(poiData.get("POITransactionID"));
            pspReference = poiTx == null ? null : string(poiTx.get("TransactionID"));
        }
        if ("Success".equals(result)) {
            return new TerminalResult(TerminalResult.Status.APPROVED, pspReference, null);
        }
        String message = formValue(additional, "refusalReason");
        if (message == null) {
            message = formValue(additional, "message");
        }
        if (message == null) {
            message = condition;
        }
        TerminalResult.Status s;
        // The terminal's own condition wins: a refusal that lands after the
        // cashier pressed cancel is still a refusal.
        if ("Refusal".equals(condition)) {
            s = TerminalResult.Status.DECLINED;
        } else if ("Aborted".equals(condition) || "Cancel".equals(condition) || cancelRequested) {
            s = TerminalResult.Status.CANCELED;
        } else {
            s = TerminalResult.Status.FAILED;
        }
        return new TerminalResult(s, pspReference, message);
    }

    /// Formats a minor-unit amount as the decimal Adyen expects, by the
    /// currency's ISO 4217 exponent. Package-private for the tests.
    static String majorUnits(long minor, String currency) {
        int exponent = exponent(currency);
        if (exponent == 0) {
            return Long.toString(minor);
        }
        long div = exponent == 3 ? 1000L : 100L;
        String frac = Long.toString(minor % div);
        while (frac.length() < exponent) {
            frac = "0" + frac;
        }
        return (minor / div) + "." + frac;
    }

    private static int exponent(String currency) {
        // Folded by hand: toUpperCase() is locale sensitive, and a Turkish
        // device would turn the i of an ISO code into a dotted capital.
        StringBuilder u = new StringBuilder(currency.length());
        for (int i = 0; i < currency.length(); i++) {
            char ch = currency.charAt(i);
            u.append(ch >= 'a' && ch <= 'z' ? (char) (ch - ('a' - 'A')) : ch);
        }
        String c = u.toString();
        String zero = ",BIF,CLP,DJF,GNF,ISK,JPY,KMF,KRW,PYG,RWF,UGX,UYI,VND,VUV,XAF,XOF,XPF,";
        String three = ",BHD,IQD,JOD,KWD,LYD,OMR,TND,";
        if (zero.indexOf("," + c + ",") >= 0) {
            return 0;
        }
        if (three.indexOf("," + c + ",") >= 0) {
            return 3;
        }
        return 2;
    }

    private String header(String category, String serviceId) {
        return "\"MessageHeader\":{\"ProtocolVersion\":\"3.0\",\"MessageClass\":\"Service\","
                + "\"MessageCategory\":" + quote(category) + ",\"MessageType\":\"Request\","
                + "\"SaleID\":" + quote(saleId) + ",\"ServiceID\":" + quote(serviceId)
                + ",\"POIID\":" + quote(poiId) + "}";
    }

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        if (apiKey != null) {
            h.put("X-API-Key", apiKey);
        }
        return h;
    }

    private void finish(TerminalResult r) {
        AsyncResource<TerminalResult> out = pending;
        pending = null;
        out.complete(r);
    }

    private void fail(Throwable t) {
        AsyncResource<TerminalResult> out = pending;
        pending = null;
        out.error(t);
    }

    /// A ServiceID: at most ten characters and unique per sale within a
    /// day. The low digits of the clock plus a counter satisfy both.
    private static String nextServiceId() {
        serviceCounter = (serviceCounter + 1) % 100;
        long t = (System.currentTimeMillis() / 10) % 100000000L;
        String c = Integer.toString(serviceCounter);
        return t + (c.length() < 2 ? "0" + c : c);
    }

    /// ISO 8601 in UTC, which the Terminal API requires for TimeStamp.
    private static String timestamp() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.setTimeInMillis(System.currentTimeMillis());
        return cal.get(Calendar.YEAR) + "-" + pad(cal.get(Calendar.MONTH) + 1, 2)
                + "-" + pad(cal.get(Calendar.DAY_OF_MONTH), 2)
                + "T" + pad(cal.get(Calendar.HOUR_OF_DAY), 2)
                + ":" + pad(cal.get(Calendar.MINUTE), 2)
                + ":" + pad(cal.get(Calendar.SECOND), 2)
                + "." + pad(cal.get(Calendar.MILLISECOND), 3) + "Z";
    }

    private static String pad(int v, int width) {
        String s = Integer.toString(v);
        while (s.length() < width) {
            s = "0" + s;
        }
        return s;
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

    /// Reads one key out of Adyen's `AdditionalResponse`, a URL-encoded
    /// `k=v&k=v` string.
    private static String formValue(String form, String key) {
        if (form == null) {
            return null;
        }
        String prefix = key + "=";
        int start = 0;
        while (start <= form.length()) {
            int end = form.indexOf('&', start);
            if (end < 0) {
                end = form.length();
            }
            if (form.startsWith(prefix, start)) {
                return decode(form.substring(start + prefix.length(), end));
            }
            start = end + 1;
        }
        return null;
    }

    private static String decode(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '+') {
                b.append(' ');
            } else if (c == '%' && i + 2 < s.length() && isHex(s.charAt(i + 1)) && isHex(s.charAt(i + 2))) {
                // Byte-wise: the keys read here (pspReference, refusalReason,
                // message) are ASCII.
                b.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16));
                i += 2;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }
}
