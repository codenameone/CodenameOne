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
package com.codename1.payment.terminal.moneris;

import com.codename1.io.JSONParser;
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
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// A Moneris Go terminal, driven through the Moneris Go Cloud API (version
/// 3.0).
///
/// Every operation is one POST to Moneris' cloud, which forwards it to the
/// terminal and answers with a receipt URL; this class then polls that URL
/// (every two seconds, the floor Moneris asks for) until the transaction is
/// complete. It is plain HTTPS and JSON, so it works on every platform with
/// no native SDK. Moneris' postback alternative needs a public HTTPS server
/// and is not used.
///
/// #### Credentials
///
/// The cloud API takes the store ID, an API token and the integration
/// configuration code in the request body. The API token must not ship in an
/// app a customer can install: pass null and point [#setApiBase(String)] at
/// your own server, which adds `apiToken` to the body and forwards it to
/// Moneris. Use `https://ippostest.moneris.com/v3/Terminal/` as the base for
/// Moneris' testing environment.
///
/// ```java
/// String apiToken = null; // null: your server adds the token
/// MonerisTerminal terminal = new MonerisTerminal("store5", "E1023456", "ABC123", apiToken);
/// terminal.collect(new TerminalPaymentRequest(1250, "CAD").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales (`purchase`) and pre-authorizations (`preAuthorization`),
///   completed with [#capture(String, long, String)] (`completion`).
/// - [#reverse(String)] voids a transaction (`void`).
/// - [#refund(TerminalRefundRequest)] is a card present refund
///   (`independentRefund`): the card holder presents the card again and it
///   names no original transaction, so only unlinked refunds are accepted.
/// - A tip amount the till already knows is sent with the sale.
///
/// Moneris documents cancelling a transaction from the POS only for its
/// direct (local network) integration, not for the cloud, so [#cancel()]
/// does nothing; cancel on the terminal instead. Moneris documents no
/// transaction lookup for the cloud either.
///
/// Moneris' void and completion name both the original order ID and its
/// transaction ID, so the transaction ID this class reports is the two joined
/// as `orderId:transactionId`; pass it back unchanged. The order ID is the
/// request's reference when there is one (Moneris wants it unique per
/// transaction), otherwise a generated one. Amounts are in cents.
public class MonerisTerminal extends PaymentTerminal {
    private static final String API = "https://ippos.moneris.com/v3/Terminal/";
    /// Retries of a request whose answer was lost, with the same idempotency key.
    private static final int RETRIES = 3;
    private static final Random RANDOM = new Random();

    private final String storeId;
    private final String terminalId;
    private final String istConfigCode;
    private String apiToken;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 2000;
    private long maxWait = 5 * 60 * 1000L;
    private Op current;

    /// #### Parameters
    ///
    /// - `storeId`: the Moneris store ID
    ///
    /// - `terminalId`: the terminal's ID, as printed on it
    ///
    /// - `istConfigCode`: the integration configuration code Moneris issued
    ///
    /// - `apiToken`: the API token; may be null when your own server adds it
    public MonerisTerminal(String storeId, String terminalId, String istConfigCode, String apiToken) {
        if (storeId == null || storeId.length() == 0) {
            throw new IllegalArgumentException("storeId");
        }
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        if (istConfigCode == null || istConfigCode.length() == 0) {
            throw new IllegalArgumentException("istConfigCode");
        }
        this.storeId = storeId;
        this.terminalId = terminalId;
        this.istConfigCode = istConfigCode;
        this.apiToken = apiToken;
    }

    /// Replaces the API token.
    ///
    /// #### Parameters
    ///
    /// - `apiToken`: the token, or null when your server adds it
    public void setApiToken(String apiToken) {
        this.apiToken = apiToken;
    }

    /// Sends requests to another URL, such as Moneris' testing environment
    /// or a server of yours that adds the token.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the full URL requests are posted to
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

    /// How often the receipt URL is read, in milliseconds. Defaults to two
    /// seconds, the shortest interval Moneris allows.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a transaction may stay incomplete before it is reported as an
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
            case PRE_AUTHORIZATION:
            case CAPTURE:
            case REVERSAL:
            case UNLINKED_REFUND:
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
        String orderId = request.getReference() != null ? request.getReference() : newId();
        StringBuilder item = item(request.isPreAuthorization() ? "preAuthorization" : "purchase", orderId);
        item.append(",\"totalAmount\":").append(quote(String.valueOf(request.getAmount())));
        if (request.getTipAmount() > 0) {
            item.append(",\"tipAmount\":").append(quote(String.valueOf(request.getTipAmount())));
        }
        return run(orderId, item, request.getReference());
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        String[] ids = splitId(transactionId);
        if (ids == null) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        StringBuilder item = item("completion", ids[0]);
        item.append(",\"transactionId\":").append(quote(ids[1]))
                .append(",\"totalAmount\":").append(quote(String.valueOf(amount)));
        return run(ids[0], item, null);
    }

    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        String[] ids = splitId(transactionId);
        if (ids == null) {
            return failed(new IllegalArgumentException("transactionId"));
        }
        StringBuilder item = item("void", ids[0]);
        item.append(",\"transactionId\":").append(quote(ids[1]));
        return run(ids[0], item, null);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (!request.isUnlinked()) {
            // Moneris Go's cloud refund is card present and names no
            // original transaction; refusing a linked request is more honest
            // than silently dropping the link.
            return unsupported(TerminalOperation.REFUND);
        }
        String orderId = request.getReference() != null ? request.getReference() : newId();
        StringBuilder item = item("independentRefund", orderId);
        item.append(",\"totalAmount\":").append(quote(String.valueOf(request.getAmount())));
        return run(orderId, item, request.getReference());
    }

    /// Does nothing: Moneris documents POS cancellation for its direct
    /// integration only, not for the cloud. Cancel on the terminal.
    @Override
    public void cancel() {
        // Not available through the cloud API.
    }

    private StringBuilder item(String action, String orderId) {
        StringBuilder b = new StringBuilder();
        b.append("{\"orderId\":").append(quote(orderId))
                .append(",\"idempotencyKey\":").append(quote(newId()))
                .append(",\"terminalId\":").append(quote(terminalId))
                .append(",\"action\":").append(quote(action));
        return b;
    }

    private String envelope(StringBuilder item) {
        StringBuilder b = new StringBuilder();
        b.append("{\"apiVersion\":\"3.0\"");
        if (apiToken != null) {
            b.append(",\"apiToken\":").append(quote(apiToken));
        }
        b.append(",\"storeId\":").append(quote(storeId))
                .append(",\"istConfigCode\":").append(quote(istConfigCode))
                .append(",\"polling\":\"true\"")
                .append(",\"dataId\":").append(quote(newId()))
                .append(",\"dataTimestamp\":").append(quote(timestamp()))
                .append(",\"data\":{\"request\":[").append(item).append("}]}}");
        return b.toString();
    }

    private AsyncResource<TerminalResult> run(String orderId, StringBuilder item, String reference) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (current != null) {
            out.error(new IllegalStateException("An operation is already in progress on " + terminalId));
            return out;
        }
        Op op = new Op(out, orderId, reference);
        op.giveUpAt = System.currentTimeMillis() + maxWait;
        current = op;
        send(op, envelope(item), 0);
        return out;
    }

    private void send(final Op op, final String body, final int attempt) {
        transport.send("POST", apiBase, new HashMap<String, String>(), "application/json", body,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if (status == 429 || status >= 500) {
                            // The request may have reached the terminal; the
                            // idempotency key makes a retry safe.
                            lost(op, body, attempt, new IOException("Moneris answered HTTP " + status));
                            return;
                        }
                        accepted(op, attempt, status, parse(text));
                    }

                    @Override
                    public void onError(Throwable error) {
                        lost(op, body, attempt, error);
                    }
                });
    }

    private void accepted(Op op, int attempt, int status, Map<String, Object> json) {
        Map<String, Object> r = json == null ? null : response(json);
        String code = r == null ? null : code(r, json);
        String url = r == null ? null : string(r.get("receiptUrl"));
        boolean ok = status >= 200 && status < 300;
        boolean duplicate = "5202".equals(code) || "5206".equals(code);
        if (ok && url != null && ("5201".equals(code) || duplicate)) {
            op.receiptUrl = url;
            schedulePoll(op);
        } else if (ok && r != null && "true".equals(string(r.get("completed")))) {
            complete(op, r, json);
        } else if (attempt > 0 || (ok && r == null)) {
            // A retry of a request whose first answer was lost: whatever it
            // says (duplicate, terminal busy), the first one may be running
            // on the terminal. An accepted answer we cannot read is the same.
            unknown(op, null);
        } else {
            // Validation failed (bad parameter, terminal busy): the terminal
            // never started the transaction.
            fail(op, new IOException(message(r, json, status)));
        }
    }

    private void lost(final Op op, final String body, final int attempt, Throwable why) {
        if (attempt >= RETRIES) {
            unknown(op, why);
            return;
        }
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                send(op, body, attempt + 1);
            }
        });
    }

    private void unknown(Op op, Throwable why) {
        TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("Moneris did not report how order "
                + op.orderId + " ended; check the terminal or the Moneris portal before charging again", op.orderId);
        if (why != null) {
            e.initCause(why);
        }
        fail(op, e);
    }

    private void schedulePoll(final Op op) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(op);
            }
        });
    }

    private void poll(final Op op) {
        if (op.done) {
            return;
        }
        if (System.currentTimeMillis() > op.giveUpAt) {
            unknown(op, null);
            return;
        }
        transport.send("GET", op.receiptUrl, new HashMap<String, String>(), null, null,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String text) {
                        if (op.done) {
                            return;
                        }
                        Map<String, Object> json = status == 200 ? parse(text) : null;
                        Map<String, Object> r = json == null ? null : response(json);
                        if (r != null && "true".equals(string(r.get("completed")))) {
                            complete(op, r, json);
                        } else {
                            schedulePoll(op);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (!op.done) {
                            schedulePoll(op);
                        }
                    }
                });
    }

    private void complete(Op op, Map<String, Object> r, Map<String, Object> json) {
        String code = code(r, json);
        TerminalResult.Status st = status(code);
        if (st != null) {
            finish(op, result(r, json, st, op.reference));
        } else if (op.receiptUrl != null && "5456".equals(code)) {
            // "Declined - retry in progress": the terminal is still at it.
            schedulePoll(op);
        } else {
            unknown(op, null);
        }
    }

    /// Maps a Moneris status code to an outcome; null when the code does not
    /// prove one. Package-private for the tests.
    static TerminalResult.Status status(String code) {
        if ("5207".equals(code) || "5210".equals(code) || "5211".equals(code)) {
            return TerminalResult.Status.APPROVED;
        }
        if ("5220".equals(code) || "5451".equals(code) || "5452".equals(code) || "5455".equals(code)
                || "5465".equals(code)) {
            return TerminalResult.Status.CANCELED;
        }
        if ("5450".equals(code) || "5454".equals(code) || "5464".equals(code) || "5472".equals(code)) {
            return TerminalResult.Status.DECLINED;
        }
        // 5453 "Not Completed", 5476 "Communication error" and anything
        // undocumented do not say whether the host approved: unknown.
        return null;
    }

    private static TerminalResult result(Map<String, Object> r, Map<String, Object> json,
            TerminalResult.Status st, String reference) {
        String orderId = string(r.get("orderId"));
        String txn = string(r.get("transactionId"));
        String id = orderId != null && txn != null ? orderId + ":" + txn : txn;
        String status = string(r.get("status"));
        TerminalResult.Builder b = new TerminalResult.Builder(st).transactionId(id)
                .message(status != null ? status : message(null, json, 200))
                .reference(reference != null ? reference : orderId);
        long approved = number(r.get("approvedAmount"));
        if (approved < 0) {
            approved = number(r.get("totalAmount"));
        }
        if (approved >= 0) {
            b.amount(approved, null);
        }
        long tip = number(r.get("tipAmount"));
        if (tip > 0) {
            b.tip(tip);
        }
        if (st == TerminalResult.Status.APPROVED) {
            CardReceipt c = new CardReceipt();
            c.setBrand(string(r.get("cardType")));
            c.setMaskedPan(string(r.get("maskedPan")));
            c.setAuthorizationCode(string(r.get("authCode")));
            c.setTerminalId(string(r.get("terminalId")));
            String text = string(r.get("receipt"));
            if (text != null) {
                c.setCustomerReceipt(lines(text));
            }
            b.receipt(c);
        }
        return b.build();
    }

    /// The cloud's `receipt` wrapper when there is one, else the JSON itself.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> root(Map<String, Object> json) {
        Object wrapped = json.get("receipt");
        return wrapped instanceof Map ? (Map<String, Object>) wrapped : json;
    }

    /// The first `data.response` entry, else the root.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> response(Map<String, Object> json) {
        Map<String, Object> root = root(json);
        Object data = root.get("data");
        if (data instanceof Map) {
            Object list = ((Map<String, Object>) data).get("response");
            if (list instanceof List && !((List<Object>) list).isEmpty()) {
                Object first = ((List<Object>) list).get(0);
                if (first instanceof Map) {
                    return (Map<String, Object>) first;
                }
            }
        }
        return root;
    }

    private static String code(Map<String, Object> r, Map<String, Object> json) {
        String c = string(r.get("statusCode"));
        return c != null ? c : string(root(json).get("statusCode"));
    }

    private static String message(Map<String, Object> r, Map<String, Object> json, int status) {
        String m = r == null ? null : string(r.get("status"));
        if (m == null && json != null) {
            m = string(root(json).get("status"));
        }
        return m != null ? m : "Moneris answered HTTP " + status;
    }

    private static String[] splitId(String transactionId) {
        if (transactionId == null) {
            return null;
        }
        int i = transactionId.lastIndexOf(':');
        if (i <= 0 || i == transactionId.length() - 1) {
            return null;
        }
        return new String[] {transactionId.substring(0, i), transactionId.substring(i + 1)};
    }

    private static String[] lines(String text) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                int end = i > start && text.charAt(i - 1) == '\r' ? i - 1 : i;
                out.add(text.substring(start, end));
                start = i + 1;
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private static String timestamp() {
        Calendar c = Calendar.getInstance();
        StringBuilder b = new StringBuilder(19);
        b.append(c.get(Calendar.YEAR)).append('-');
        pad(b, c.get(Calendar.MONTH) + 1).append('-');
        pad(b, c.get(Calendar.DAY_OF_MONTH)).append(' ');
        pad(b, c.get(Calendar.HOUR_OF_DAY)).append(':');
        pad(b, c.get(Calendar.MINUTE)).append(':');
        pad(b, c.get(Calendar.SECOND));
        return b.toString();
    }

    private static StringBuilder pad(StringBuilder b, int v) {
        if (v < 10) {
            b.append('0');
        }
        return b.append(v);
    }

    /// A random 32 digit hex identifier (Moneris allows up to 50 characters).
    static String newId() {
        StringBuilder b = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            b.append(Character.forDigit(RANDOM.nextInt(16), 16));
        }
        return b.toString();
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

    private void finish(Op op, TerminalResult r) {
        if (op.done) {
            return;
        }
        op.done = true;
        if (current == op) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            current = null;
        }
        op.out.complete(r);
    }

    private void fail(Op op, Throwable t) {
        if (op.done) {
            return;
        }
        op.done = true;
        if (current == op) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            current = null;
        }
        op.out.error(t);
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

    /// Moneris sends amounts as strings of cents; -1 when absent or not a number.
    private static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (!(o instanceof String) || ((String) o).length() == 0 || ((String) o).length() > 18) {
            return -1;
        }
        String s = (String) o;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return -1;
            }
        }
        return Long.parseLong(s);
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
        // Fields Moneris documents as strings may still arrive as numbers.
        return o instanceof Number || o instanceof Boolean ? String.valueOf(o) : null;
    }

    /// One operation's state.
    static final class Op {
        final AsyncResource<TerminalResult> out;
        final String orderId;
        final String reference;
        String receiptUrl;
        long giveUpAt;
        boolean done;

        Op(AsyncResource<TerminalResult> out, String orderId, String reference) {
            this.out = out;
            this.orderId = orderId;
            this.reference = reference;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "moneris". Its
    /// settings:
    ///
    /// - `storeId`: the Moneris store ID (required)
    /// - `terminalId`: the terminal's ID (required)
    /// - `istConfigCode`: the integration configuration code (required)
    /// - `apiToken`: the API token, or absent when your server adds it
    /// - `apiBase`: another URL to post to, such as Moneris' testing
    ///   environment or your server; defaults to Moneris' production cloud
    public static void register() {
        TerminalRegistry.register("moneris", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            MonerisTerminal t = new MonerisTerminal(s.require("storeId"), s.require("terminalId"),
                    s.require("istConfigCode"), s.get("apiToken"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
