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
package com.codename1.payment.terminal.viva;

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
import java.util.Random;

/// A Viva.com card terminal, driven through Viva's Cloud Terminal API.
///
/// Every operation creates a session on Viva's server under an ID this
/// class generates, and then reads that session until the terminal has
/// finished with it. It is plain HTTPS and JSON, so it works on every
/// platform with no native SDK.
///
/// #### Credentials
///
/// The API takes an OAuth2 bearer token, obtained with client credentials
/// that must not ship in an app a customer can install. This class does not
/// run the OAuth flow: pass a token your server issued (and replace it with
/// [#setAccessToken(String)] before it expires), or pass null and point
/// [#setApiBase(String)] at your own server, which adds the token and
/// forwards the same paths to Viva. Use `https://demo-api.vivapayments.com`
/// as the base for Viva's demo environment.
///
/// ```java
/// String token = null; // null: your server adds the token
/// VivaTerminal terminal = new VivaTerminal("16000010", "till-1", token);
/// terminal.collect(new TerminalPaymentRequest(1250, "EUR").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Sales, and pre-authorizations captured with
///   [#capture(String, long, String)].
/// - [#cancel()] asks Viva to abort the session. Viva can only abort before
///   the card is read; the next read of the session tells what happened.
/// - [#refund(TerminalRefundRequest)] refunds a session by its ID, or
///   without one as an unreferenced refund.
/// - [#lookup(String)] reads a session by its ID.
///
/// The transaction ID this class reports is Viva's session ID, because that
/// is what Viva's refund and capture calls name as the parent. A tip amount
/// the till already knows is sent with the sale; Viva documents no way to
/// ask the card holder for a tip, so asking for one is not supported.
/// Amounts are in minor units and currencies are sent as ISO 4217 numeric
/// codes, translated from the alphabetic code for the currencies Viva
/// serves (a numeric code is passed through as it is).
public class VivaTerminal extends PaymentTerminal {
    private static final String API = "https://api.vivapayments.com";
    /// Retries of a create whose answer was lost, with the same session ID.
    private static final int RETRIES = 3;
    private static final String[] CURRENCIES = {
        "EUR", "978", "GBP", "826", "USD", "840", "PLN", "985", "RON", "946", "CZK", "203",
        "HUF", "348", "BGN", "975", "DKK", "208", "SEK", "752", "NOK", "578", "CHF", "756",
        "ISK", "352"
    };
    private static final Random RANDOM = new Random();

    private final String terminalId;
    private final String cashRegisterId;
    private String accessToken;
    private String apiBase = API;
    private TerminalTransport transport = new HttpTerminalTransport();
    private int pollInterval = 1000;
    private long maxWait = 5 * 60 * 1000L;
    private Session current;

    /// #### Parameters
    ///
    /// - `terminalId`: the terminal's ID, as Viva's device search reports it
    ///
    /// - `cashRegisterId`: this till's ID, chosen by the merchant; only the
    ///   till that created a session can abort it
    ///
    /// - `accessToken`: the OAuth2 bearer token; may be null when your own
    ///   server adds it
    public VivaTerminal(String terminalId, String cashRegisterId, String accessToken) {
        if (terminalId == null || terminalId.length() == 0) {
            throw new IllegalArgumentException("terminalId");
        }
        if (cashRegisterId == null || cashRegisterId.length() == 0) {
            throw new IllegalArgumentException("cashRegisterId");
        }
        this.terminalId = terminalId;
        this.cashRegisterId = cashRegisterId;
        this.accessToken = accessToken;
    }

    /// Replaces the bearer token, such as when the previous one expires.
    ///
    /// #### Parameters
    ///
    /// - `accessToken`: the token, or null when your server adds it
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    /// Sends requests to another base URL, such as Viva's demo environment
    /// or a server of yours that adds the token.
    ///
    /// #### Parameters
    ///
    /// - `apiBase`: the base URL, without `/ecr` and with no trailing slash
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

    /// How often a session is read, in milliseconds. Defaults to one second.
    ///
    /// #### Parameters
    ///
    /// - `pollInterval`: the interval in milliseconds
    public void setPollInterval(int pollInterval) {
        this.pollInterval = pollInterval;
    }

    /// How long a session may stay unfinished before it is reported as an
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
            case REFUND:
            case UNLINKED_REFUND:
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
        String code = numericCurrency(request.getCurrency());
        if (code == null) {
            return failed(new IllegalArgumentException("Unknown currency " + request.getCurrency()));
        }
        String sessionId = newSessionId();
        StringBuilder body = start(sessionId, request.getAmount(), code,
                request.getReference() != null ? request.getReference() : sessionId);
        body.append(",\"tipAmount\":").append(request.getTipAmount());
        if (request.isPreAuthorization()) {
            body.append(",\"preauth\":true");
        }
        body.append('}');
        return run("/ecr/v1/transactions:sale", sessionId, body.toString(), request.getReference());
    }

    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        String code = numericCurrency(currency);
        if (transactionId == null || code == null) {
            return failed(new IllegalArgumentException(transactionId == null ? "transactionId" : currency));
        }
        String sessionId = newSessionId();
        StringBuilder body = start(sessionId, amount, code, transactionId);
        body.append(",\"parentSessionId\":").append(quote(transactionId)).append('}');
        return run("/ecr/v1/transactions:preauth-completion", sessionId, body.toString(), null);
    }

    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (!request.isUnlinked() && request.getOriginalTransactionId() == null) {
            return failed(new IllegalArgumentException("originalTransactionId"));
        }
        String code = numericCurrency(request.getCurrency());
        if (code == null) {
            return failed(new IllegalArgumentException("Unknown currency " + request.getCurrency()));
        }
        String sessionId = newSessionId();
        String reference = request.getReference() != null ? request.getReference() : sessionId;
        StringBuilder body = start(sessionId, request.getAmount(), code, reference);
        String path;
        if (request.isUnlinked()) {
            path = "/ecr/v1/transactions:unreferenced-refund";
        } else {
            path = "/ecr/v1/transactions:refund";
            body.append(",\"parentSessionId\":").append(quote(request.getOriginalTransactionId()));
        }
        body.append('}');
        return run(path, sessionId, body.toString(), request.getReference());
    }

    @Override
    public AsyncResource<TerminalResult> lookup(final String reference) {
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (reference == null || reference.length() == 0) {
            out.error(new IllegalArgumentException("reference"));
            return out;
        }
        transport.send("GET", sessionUrl(reference), headers(), null, null, new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String body) {
                Map<String, Object> json = status == 200 ? parse(body) : null;
                if (json == null || !isFinished(json)) {
                    out.error(new IOException("Viva has no finished session " + reference + " (HTTP " + status + ")"));
                } else {
                    out.complete(sessionResult(json, null));
                }
            }

            @Override
            public void onError(Throwable error) {
                out.error(error);
            }
        });
        return out;
    }

    @Override
    public void cancel() {
        Session s = current;
        if (s == null || s.cancelRequested) {
            return;
        }
        s.cancelRequested = true;
        if (s.accepted) {
            sendAbort(s);
        }
    }

    private void sendAbort(Session s) {
        // Viva refuses the abort once the card has been read; either way the
        // next read of the session tells what happened.
        transport.send("DELETE", sessionUrl(s.sessionId) + "?cashRegisterId=" + Util.encodeUrl(cashRegisterId),
                headers(), null, null, TerminalTransport.IGNORE);
    }

    private StringBuilder start(String sessionId, long amount, String currencyCode, String merchantReference) {
        StringBuilder b = new StringBuilder();
        b.append("{\"sessionId\":").append(quote(sessionId))
                .append(",\"terminalId\":").append(quote(terminalId))
                .append(",\"cashRegisterId\":").append(quote(cashRegisterId))
                .append(",\"amount\":").append(amount)
                .append(",\"currencyCode\":").append(quote(currencyCode))
                .append(",\"merchantReference\":").append(quote(merchantReference));
        return b;
    }

    /// Creates a session and reads it to its end.
    private AsyncResource<TerminalResult> run(String path, String sessionId, String body, String reference) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (current != null) {
            out.error(new IllegalStateException("An operation is already in progress on " + terminalId));
            return out;
        }
        Session s = new Session(out, sessionId, reference);
        s.giveUpAt = System.currentTimeMillis() + maxWait;
        current = s;
        create(s, path, body, 0);
        return out;
    }

    private void create(final Session s, final String path, final String body, final int attempt) {
        transport.send("POST", apiBase + path, headers(), "application/json", body, new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String text) {
                if (status >= 200 && status < 300 || status == 409 && attempt > 0) {
                    // 409 on a retry: the lost first attempt created the
                    // session, which is the one we want.
                    accepted(s);
                } else if (status == 429 || status >= 500) {
                    // A 5xx may come after the session was saved; the
                    // session ID makes a retry safe.
                    lostCreate(s, path, body, attempt, new IOException("Viva answered HTTP " + status));
                } else if (attempt > 0) {
                    // The lost first attempt may have created the session,
                    // which the customer can still pay.
                    fail(s, new TerminalOutcomeUnknownException("Viva answered HTTP " + status
                            + " to a retried sale; check session " + s.sessionId + " before charging again", s.sessionId));
                } else {
                    fail(s, new IOException(errorMessage(parse(text), status)));
                }
            }

            @Override
            public void onError(Throwable error) {
                lostCreate(s, path, body, attempt, error);
            }
        });
    }

    private void lostCreate(final Session s, final String path, final String body, final int attempt,
            Throwable why) {
        if (attempt >= RETRIES) {
            TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException("Viva's answer was lost;"
                    + " session " + s.sessionId + " may be on the terminal. Look it up before charging again",
                    s.sessionId);
            e.initCause(why);
            fail(s, e);
            return;
        }
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                create(s, path, body, attempt + 1);
            }
        });
    }

    private void accepted(Session s) {
        s.accepted = true;
        if (s.cancelRequested) {
            sendAbort(s);
        }
        schedulePoll(s);
    }

    private void schedulePoll(final Session s) {
        schedule(pollInterval, new Runnable() {
            @Override
            public void run() {
                poll(s);
            }
        });
    }

    private void poll(final Session s) {
        if (s.done) {
            return;
        }
        if (System.currentTimeMillis() > s.giveUpAt) {
            fail(s, new TerminalOutcomeUnknownException("Viva has not finished session " + s.sessionId
                    + "; look it up before charging again", s.sessionId));
            return;
        }
        transport.send("GET", sessionUrl(s.sessionId), headers(), null, null, new TerminalTransport.Callback() {
            @Override
            public void onResponse(int status, String body) {
                if (s.done) {
                    return;
                }
                // 200 is a finished session. 202 is still processing, and a
                // 404 can mean the session is not readable yet; neither
                // proves anything, so polling goes on until the deadline.
                Map<String, Object> json = status == 200 ? parse(body) : null;
                if (json == null || !isFinished(json)) {
                    // Also a 200 without a verdict (an error object, a proxy
                    // page): not a decline.
                    schedulePoll(s);
                } else {
                    finish(s, sessionResult(json, s.reference));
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

    /// True when a session answer carries a verdict: `success` is a boolean.
    static boolean isFinished(Map<String, Object> session) {
        Object v = session.get("success");
        return v instanceof Boolean || "true".equals(v) || "false".equals(v);
    }

    /// Maps a finished Viva session. Package-private for the tests.
    static TerminalResult sessionResult(Map<String, Object> session, String reference) {
        TerminalResult.Status st;
        if (isTrue(session.get("success"))) {
            st = TerminalResult.Status.APPROVED;
        } else if (isTrue(session.get("abortSuccess"))) {
            st = TerminalResult.Status.CANCELED;
        } else {
            // A finished session that did not succeed moved no money.
            st = TerminalResult.Status.DECLINED;
        }
        String ref = reference != null ? reference : string(session.get("merchantReference"));
        TerminalResult.Builder b = new TerminalResult.Builder(st).transactionId(string(session.get("sessionId")))
                .message(string(session.get("message"))).reference(ref);
        Object amount = session.get("amount");
        if (amount instanceof Number) {
            b.amount(((Number) amount).longValue(), alphaCurrency(string(session.get("currencyCode"))));
        }
        Object tip = session.get("tipAmount");
        if (tip instanceof Number) {
            b.tip(((Number) tip).longValue());
        }
        if (st == TerminalResult.Status.APPROVED) {
            CardReceipt r = new CardReceipt();
            r.setBrand(trim(string(session.get("cardType"))));
            r.setApplicationLabel(string(session.get("applicationLabel")));
            r.setMaskedPan(string(session.get("primaryAccountNumberMasked")));
            r.setApplicationId(string(session.get("aid")));
            r.setAuthorizationCode(string(session.get("authorizationId")));
            r.setTerminalId(string(session.get("tid")));
            b.receipt(r);
        }
        return b.build();
    }

    /// The ISO 4217 numeric code Viva expects; null when unknown.
    /// Package-private for the tests.
    static String numericCurrency(String currency) {
        if (currency == null || currency.length() == 0) {
            return null;
        }
        boolean digits = true;
        for (int i = 0; i < currency.length(); i++) {
            char c = currency.charAt(i);
            if (c < '0' || c > '9') {
                digits = false;
            }
        }
        if (digits) {
            return currency;
        }
        for (int i = 0; i < CURRENCIES.length; i += 2) {
            if (CURRENCIES[i].equalsIgnoreCase(currency)) {
                return CURRENCIES[i + 1];
            }
        }
        return null;
    }

    private static String alphaCurrency(String numeric) {
        for (int i = 1; i < CURRENCIES.length; i += 2) {
            if (CURRENCIES[i].equals(numeric)) {
                return CURRENCIES[i - 1];
            }
        }
        return numeric;
    }

    /// A random (version 4) UUID, the format Viva requires for session IDs.
    static String newSessionId() {
        StringBuilder b = new StringBuilder(36);
        for (int i = 0; i < 32; i++) {
            int v = RANDOM.nextInt(16);
            if (i == 12) {
                v = 4;
            } else if (i == 16) {
                v = 8 | (v & 3);
            }
            if (i == 8 || i == 12 || i == 16 || i == 20) {
                b.append('-');
            }
            b.append(Character.forDigit(v, 16));
        }
        return b.toString();
    }

    private String sessionUrl(String sessionId) {
        return apiBase + "/ecr/v1/sessions/" + Util.encodeUrl(sessionId);
    }

    private void finish(Session s, TerminalResult r) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the session in flight
            current = null;
        }
        s.out.complete(r);
    }

    private void fail(Session s, Throwable t) {
        if (s.done) {
            return;
        }
        s.done = true;
        if (current == s) { //NOPMD CompareObjectsWithEquals - identity: is this still the session in flight
            current = null;
        }
        s.out.error(t);
    }

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<String, String>();
        if (accessToken != null) {
            h.put("Authorization", "Bearer " + accessToken);
        }
        return h;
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
        String m = json == null ? null : string(json.get("Message"));
        if (m == null && json != null) {
            m = string(json.get("message"));
        }
        return m != null ? m : "Viva answered HTTP " + status;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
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

    /// One session's state.
    static final class Session {
        final AsyncResource<TerminalResult> out;
        final String sessionId;
        final String reference;
        long giveUpAt;
        boolean accepted;
        boolean cancelRequested;
        boolean done;

        Session(AsyncResource<TerminalResult> out, String sessionId, String reference) {
            this.out = out;
            this.sessionId = sessionId;
            this.reference = reference;
        }
    }

    /// Registers this provider with [TerminalRegistry] as "viva". Its
    /// settings:
    ///
    /// - `terminalId`: the terminal's ID (required)
    /// - `cashRegisterId`: this till's ID (required)
    /// - `accessToken`: the OAuth2 bearer token, or absent when your server
    ///   adds it
    /// - `apiBase`: another base URL, such as Viva's demo environment or
    ///   your server; defaults to Viva's production API
    public static void register() {
        TerminalRegistry.register("viva", new Factory());
    }

    private static final class Factory implements TerminalFactory {
        @Override
        public PaymentTerminal create(TerminalSettings s) {
            VivaTerminal t = new VivaTerminal(s.require("terminalId"), s.require("cashRegisterId"),
                    s.get("accessToken"));
            String base = s.get("apiBase");
            if (base != null) {
                t.setApiBase(base);
            }
            return t;
        }
    }
}
