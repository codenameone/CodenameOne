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
package com.codename1.payment.terminal.pinelabs;

import com.codename1.io.JSONParser;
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

/// A Pine Labs Plutus terminal, driven through Pine Labs' Plutus Cloud
/// integration.
///
/// A sale uploads the bill to Pine Labs' cloud (`UploadBilledTransaction`),
/// which answers with a Plutus transaction reference ID. The cashier then
/// picks that transaction on the terminal and the customer pays; the
/// terminal polls the transaction's status until Pine Labs reports it.
///
/// #### Credentials
///
/// Every request carries the merchant's `SecurityToken`, which must not ship
/// in an app a customer can install. Pass null and point
/// [#setApiBase(String)] at your own server, which adds the token to the
/// JSON body and forwards the same paths to Pine Labs.
///
/// ```java
/// String securityToken = null; // null: your server adds the token
/// PineLabsTerminal terminal = new PineLabsTerminal("29610", securityToken, "1221258", "1234");
/// terminal.setApiBase("https://pos.example.com/pinelabs");
/// terminal.collect(new TerminalPaymentRequest(10000, "INR").setReference("INV-1007"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Card sales, in INR, with amounts in paise. The request's reference
///   becomes the Plutus `TransactionNumber`; without one a unique number is
///   generated.
/// - [#cancel()] cancels an uploaded sale with `CancelTransaction`; it ends
///   as canceled only when Pine Labs confirms the cancellation.
/// - [#lookup(String)] reads a transaction's status by its Plutus
///   transaction reference ID.
///
/// Pine Labs documents no idempotency for the upload, so an upload whose
/// answer is lost is never repeated; it is reported as an unknown outcome.
/// The documented status response defines `ResponseCode` 0 as approved and
/// every other code as "failure" without separating a decline from a sale
/// still waiting on the terminal, so a non-zero code keeps the sale polling
/// and a sale with no approval by the deadline is an unknown outcome, never
/// a decline. Refunds (whose "Transaction ID of original sale" is not
/// defined against the IDs the API returns), voids and tips are not offered.
public class PineLabsTerminal extends PaymentTerminal {
    /// Pine Labs' documented UAT (test) host.
    public static final String UAT = "https://www.plutuscloudserviceuat.in:8201";
    // The published guide spells out this prefix only for its force cancel
    // URL (.../V1/CancelTransactionForced); the other APIs are named by the
    // same section titles under it.
    private static final String PATH = "/API/CloudBasedIntegration/V1/";
    /// The status code Pine Labs' examples show for a voided transaction.
    private static final int VOIDED = 1008;
    private static int keyCounter;

    private final String merchantId;
    private final String securityToken;
    private final String storeId;
    private final String clientId;
    private String apiBase = UAT;
    private String allowedPaymentMode = "1";
    private String userId;
    private int autoCancelMinutes = 5;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 3000;
    private Sale current;

    /// #### Parameters
    ///
    /// - `merchantId`: the Plutus `MerchantID`
    ///
    /// - `securityToken`: the Plutus `SecurityToken`; may be null when your
    ///   own server adds it
    ///
    /// - `storeId`: the Plutus `StoreID`
    ///
    /// - `clientId`: the `ClientID` of the terminal the bill goes to; may be
    ///   null when the store's bills may be picked on any of its terminals
    public PineLabsTerminal(String merchantId, String securityToken, String storeId, String clientId) {
        if (merchantId == null || merchantId.length() == 0) {
            throw new IllegalArgumentException("merchantId");
        }
        if (storeId == null || storeId.length() == 0) {
            throw new IllegalArgumentException("storeId");
        }
        this.merchantId = merchantId;
        this.securityToken = securityToken;
        this.storeId = storeId;
        this.clientId = clientId;
    }

    /// Sends requests to another base URL: Pine Labs' production host, or a
    /// server of yours that adds the security token. Defaults to [#UAT].
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, without `/API` and with no trailing slash
    public void setApiBase(String apiBase) {
        this.apiBase = apiBase;
    }

    /// The Plutus `AllowedPaymentMode` sent with each sale. Defaults to `1`
    /// (card); `0` allows every mode enabled on the terminal.
    ///
    /// #### Parameters
    ///
    /// - `allowedPaymentMode`: the mode code from Pine Labs' table
    public void setAllowedPaymentMode(String allowedPaymentMode) {
        this.allowedPaymentMode = allowedPaymentMode;
    }

    /// The cashier's `UserID` sent with each sale; omitted when null.
    ///
    /// #### Parameters
    ///
    /// - `userId`: the cashier's ID
    public void setUserId(String userId) {
        this.userId = userId;
    }

    /// Minutes after which Pine Labs cancels an uploaded sale nobody paid
    /// (`AutoCancelDurationInMinutes`). Defaults to five; the terminal stops
    /// polling a minute after that and reports an unknown outcome.
    ///
    /// #### Parameters
    ///
    /// - `minutes`: the duration in minutes
    public void setAutoCancelMinutes(int minutes) {
        this.autoCancelMinutes = minutes;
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
        if (!"INR".equalsIgnoreCase(request.getCurrency())) {
            out.error(new IllegalArgumentException("Plutus Cloud takes INR only, not " + request.getCurrency()));
            return out;
        }
        if (current != null) {
            out.error(new IllegalStateException("A payment is already in progress"));
            return out;
        }
        String number = request.getReference() != null ? request.getReference() : nextKey();
        final Sale s = new Sale(out, number, request.getAmount());
        current = s;
        StringBuilder b = new StringBuilder();
        b.append("{\"TransactionNumber\":").append(quote(number))
                .append(",\"SequenceNumber\":1,\"AllowedPaymentMode\":").append(quote(allowedPaymentMode))
                .append(",\"Amount\":").append(request.getAmount())
                .append(",\"AutoCancelDurationInMinutes\":").append(autoCancelMinutes);
        if (userId != null) {
            b.append(",\"UserID\":").append(quote(userId));
        }
        credentials(b);
        b.append('}');
        // The upload's parameter table also marks the PaperPOS fields as
        // mandatory without describing them for a cloud bill; they are left
        // out rather than guessed.
        post("UploadBilledTransaction", b.toString(), new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                uploaded(s, status, text);
            }

            @Override
            public void onError(Throwable error) {
                fail(s, new TerminalOutcomeUnknownException("Pine Labs' answer was lost; the bill may have"
                        + " been uploaded. Check transaction " + s.number + " before charging again", s.number));
            }
        });
        return out;
    }

    void uploaded(Sale s, int status, String text) {
        Map<String, Object> m = map(parseAny(text));
        if (status >= 500 || (status >= 200 && status < 300 && m == null)) {
            fail(s, new TerminalOutcomeUnknownException("Pine Labs answered HTTP " + status + "; check transaction "
                    + s.number + " before charging again", s.number));
            return;
        }
        Integer code = m == null ? null : integer(m.get("ResponseCode"));
        String ptrn = m == null ? null : text(m.get("PlutusTransactionReferenceID"));
        if (status >= 200 && status < 300 && code != null && code.intValue() == 0 && ptrn != null) {
            s.ptrn = ptrn;
            s.giveUpAt = System.currentTimeMillis() + (autoCancelMinutes + 1) * 60000L;
            if (s.cancelRequested) {
                sendCancel(s);
            }
            schedulePoll(s);
            return;
        }
        // A non-zero upload code is Pine Labs refusing the bill, which never
        // reached a terminal.
        String msg = m == null ? null : string(m.get("ResponseMessage"));
        fail(s, new IOException(msg != null ? msg : "Pine Labs answered HTTP " + status));
    }

    /// Asks Pine Labs to cancel the sale in flight. The sale ends as canceled
    /// when Pine Labs confirms; if the customer already paid, the
    /// cancellation fails and the sale ends with its real result.
    @Override
    public void cancel() {
        Sale s = current;
        if (s == null || s.done) {
            return;
        }
        s.cancelRequested = true;
        if (s.ptrn != null) {
            sendCancel(s);
        }
    }

    private void sendCancel(final Sale s) {
        StringBuilder b = new StringBuilder();
        b.append("{\"PlutusTransactionReferenceID\":").append(numberOrString(s.ptrn))
                .append(",\"Amount\":").append(s.amount);
        credentials(b);
        b.append('}');
        post("CancelTransaction", b.toString(), new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                Map<String, Object> m = map(parseAny(text));
                Integer code = m == null ? null : integer(m.get("ResponseCode"));
                if (status >= 200 && status < 300 && code != null && code.intValue() == 0) {
                    // The device may have approved the card just before the
                    // cancel landed: one more status read decides.
                    s.cancelAccepted = true;
                    poll(s);
                }
            }

            @Override
            public void onError(Throwable error) {
                // The poll still settles the sale.
            }
        });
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
            fail(s, new TerminalOutcomeUnknownException("Pine Labs has not approved transaction " + s.ptrn
                    + "; check it before charging again", s.ptrn));
            return;
        }
        post("GetCloudBasedTxnStatus", statusBody(s.ptrn), new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                if (s.done) {
                    return;
                }
                TerminalResult r = status >= 200 && status < 300 ? statusResult(map(parseAny(text)), s.number)
                        : null;
                if (r == null && s.cancelAccepted && status >= 200 && status < 300) {
                    // Pine Labs accepted the cancel and reports no approval.
                    finish(s, new TerminalResult.Builder(TerminalResult.Status.CANCELED).transactionId(s.ptrn)
                            .reference(s.number).message("Canceled").build());
                } else if (r == null) {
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
        post("GetCloudBasedTxnStatus", statusBody(reference), new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                Map<String, Object> m = map(parseAny(text));
                TerminalResult r = status >= 200 && status < 300 ? statusResult(m, null) : null;
                if (r != null) {
                    out.complete(r);
                } else {
                    String msg = m == null ? null : string(m.get("ResponseMessage"));
                    out.error(new IOException(msg != null ? msg : "Pine Labs answered HTTP " + status
                            + " for " + reference));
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

    private String statusBody(String ptrn) {
        StringBuilder b = new StringBuilder();
        b.append("{\"PlutusTransactionReferenceID\":").append(numberOrString(ptrn));
        credentials(b);
        return b.append('}').toString();
    }

    private void credentials(StringBuilder b) {
        b.append(",\"MerchantID\":").append(numberOrString(merchantId));
        if (securityToken != null) {
            b.append(",\"SecurityToken\":").append(quote(securityToken));
        }
        b.append(",\"StoreID\":").append(numberOrString(storeId));
        if (clientId != null) {
            b.append(",\"ClientID\":").append(numberOrString(clientId));
        }
    }

    private void post(String api, String body, TerminalTransport.Callback callback) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("accept", "application/json");
        transport.send("POST", apiBase + PATH + api, h, "application/json", body, callback);
    }

    /// Maps a GetStatus response: approved for code 0, canceled for the
    /// voided code, null for anything else (still waiting, or a failure the
    /// documentation does not tell apart from waiting). Package-private for
    /// the tests.
    static TerminalResult statusResult(Map<String, Object> m, String number) {
        if (m == null) {
            return null;
        }
        Integer code = integer(m.get("ResponseCode"));
        if (code == null) {
            return null;
        }
        String ptrn = text(m.get("PlutusTransactionReferenceID"));
        String msg = string(m.get("ResponseMessage"));
        if (code.intValue() == VOIDED) {
            return new TerminalResult.Builder(TerminalResult.Status.CANCELED).transactionId(ptrn).reference(number)
                    .message(msg).build();
        }
        if (code.intValue() != 0) {
            return null;
        }
        Map<String, String> data = tags(m.get("TransactionData"));
        TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED).transactionId(ptrn)
                .reference(number != null ? number : data.get("TransactionNumber")).message(msg);
        String paise = data.get("AmountInPaisa");
        if (paise != null && isDigits(paise)) {
            // "Amount" is not documented as paise or rupees; only the
            // explicitly named field is trusted.
            b.amount(Long.parseLong(paise), "INR");
        }
        CardReceipt r = new CardReceipt();
        r.setBrand(data.get("Card Type"));
        r.setMaskedPan(data.get("Card Number"));
        r.setAuthorizationCode(data.get("ApprovalCode"));
        r.setTerminalId(data.get("TID"));
        b.receipt(r);
        return b.build();
    }

    /// Flattens Plutus `Tag`/`Value` pairs.
    private static Map<String, String> tags(Object list) {
        Map<String, String> out = new HashMap<String, String>();
        if (list instanceof List) {
            for (Object o : (List<?>) list) {
                Map<String, Object> e = map(o);
                if (e != null) {
                    String tag = string(e.get("Tag"));
                    String value = text(e.get("Value"));
                    if (tag != null && value != null && value.length() > 0) {
                        out.put(tag, value);
                    }
                }
            }
        }
        return out;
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

    /// A unique transaction number for a sale with no reference.
    private static String nextKey() {
        keyCounter++;
        return "cn1" + Long.toString(System.currentTimeMillis(), 36) + keyCounter;
    }

    private static boolean isDigits(String s) {
        if (s.length() == 0 || s.length() > 18) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /// Plutus documents its IDs as numeric; send them as JSON numbers when
    /// they are, as strings otherwise.
    private static String numberOrString(String s) {
        return isDigits(s) && (s.length() == 1 || s.charAt(0) != '0') ? s : quote(s);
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

    private static Integer integer(Object o) {
        if (o instanceof Number) {
            return Integer.valueOf(((Number) o).intValue());
        }
        if (o instanceof String && isDigits((String) o) && ((String) o).length() < 10) {
            return Integer.valueOf(Integer.parseInt((String) o));
        }
        return null;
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
        final String number;
        final long amount;
        String ptrn;
        long giveUpAt;
        boolean cancelRequested;
        boolean cancelAccepted;
        boolean done;

        Sale(AsyncResource<TerminalResult> out, String number, long amount) {
            this.out = out;
            this.number = number;
            this.amount = amount;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "pinelabs". Its
    /// settings:
    ///
    /// - `merchantId`: the Plutus merchant ID (required)
    /// - `storeId`: the Plutus store ID (required)
    /// - `clientId`: the terminal's client ID, or absent
    /// - `securityToken`: the security token, or absent when your server
    ///   adds it
    /// - `apiBase`: Pine Labs' production host or your server; defaults to
    ///   the UAT host
    public static void register() {
        TerminalRegistry.register("pinelabs", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            PineLabsTerminal t = new PineLabsTerminal(s.require("merchantId"), s.get("securityToken"),
                    s.require("storeId"), s.get("clientId"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
