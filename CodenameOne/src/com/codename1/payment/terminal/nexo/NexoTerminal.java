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
package com.codename1.payment.terminal.nexo;

import com.codename1.io.Log;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import com.codename1.payment.terminal.ProviderSupport;

/// A terminal that speaks nexo Retailer over HTTP request/response: the
/// POS posts each request and the terminal answers it in the HTTP response.
/// The vendor subclasses supply the dialect (JSON or XML), the endpoint and
/// the login message, and say whether the terminal offers
/// `TransactionStatusRequest` and `AbortRequest`.
///
/// A login session is opened with a `LoginRequest` before the first
/// operation, and again after the terminal reports `LoggedOut`. Payments
/// (`PaymentType` Normal) and card-present refunds (`PaymentType` Refund)
/// are `PaymentRequest`s; reversals are `ReversalRequest`s and need the
/// time stamp of the original POI transaction, so only transactions this
/// object approved can be reversed.
///
/// When the answer to a payment is lost, a terminal with
/// `TransactionStatusRequest` is asked what became of it until it knows;
/// without one, or when it never finds out, the operation fails with
/// [TerminalOutcomeUnknownException] -- never DECLINED, since the card may
/// have been charged.
public abstract class NexoTerminal extends PaymentTerminal {
    private static final int STATUS_ATTEMPTS = 24;
    private static final int STATUS_RETRY_DELAY = 5000;

    private final String saleId;
    private final String poiId;
    private TerminalTransport transport = new HttpTerminalTransport();
    private boolean loggedIn;
    private AsyncResource<TerminalResult> pending;
    private String pendingServiceId;
    private String pendingCategory;
    private boolean cancelRequested;
    private final Map<String, String> serviceIds = new HashMap<String, String>();
    private final Map<String, String> timeStamps = new HashMap<String, String>();

    /// Creates the terminal.
    ///
    /// #### Parameters
    ///
    /// - `saleId`: this POS's SaleID, or null when the dialect has none
    ///
    /// - `poiId`: the terminal's POIID
    protected NexoTerminal(String saleId, String poiId) {
        this.saleId = saleId;
        this.poiId = poiId;
    }

    /// Replaces the HTTP transport, for tests or a custom stack.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    /// The URL every request is posted to.
    ///
    /// #### Returns
    ///
    /// the endpoint
    protected abstract String endpoint();

    /// The content type of a request body.
    ///
    /// #### Returns
    ///
    /// such as application/json
    protected abstract String contentType();

    /// Renders a message tree in this terminal's dialect.
    ///
    /// #### Parameters
    ///
    /// - `message`: the tree built by [NexoMessages#request(String, String, String, String, String, String, Map)]
    ///
    /// #### Returns
    ///
    /// the request body
    protected abstract String render(Map<String, Object> message);

    /// Parses an answer in this terminal's dialect.
    ///
    /// #### Parameters
    ///
    /// - `body`: the HTTP response body
    ///
    /// #### Returns
    ///
    /// the message tree
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the body is not a message
    protected abstract Map<String, Object> parse(String body) throws IOException;

    /// The body of the `LoginRequest` that opens a session.
    ///
    /// #### Returns
    ///
    /// the LoginRequest node
    protected abstract Map<String, Object> loginRequest();

    /// Whether the terminal answers `TransactionStatusRequest`.
    ///
    /// #### Returns
    ///
    /// true when a lost answer can be recovered
    protected abstract boolean hasTransactionStatus();

    /// Whether the terminal accepts `AbortRequest`.
    ///
    /// #### Returns
    ///
    /// true when [#cancel()] can reach it
    protected abstract boolean hasAbort();

    /// HTTP headers sent with every request; none by default.
    ///
    /// #### Returns
    ///
    /// the headers
    protected Map<String, String> headers() {
        return new HashMap<String, String>();
    }

    /// Builds the `PaymentRequest` body. Subclasses add vendor fields.
    ///
    /// #### Parameters
    ///
    /// - `reference`: the SaleTransactionID
    ///
    /// - `paymentType`: Normal or Refund
    ///
    /// - `amount`: the amount the card is charged, in minor units,
    ///   cashback included
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// - `cashback`: the cashback in minor units, zero for none
    ///
    /// - `request`: the payment request, or null for a refund
    ///
    /// #### Returns
    ///
    /// the PaymentRequest node
    protected Map<String, Object> paymentRequest(String reference, String paymentType, long amount,
            String currency, long cashback, TerminalPaymentRequest request) {
        String code = ProviderSupport.asciiUpper(currency);
        Map<String, Object> saleTx = NexoMessages.node();
        saleTx.put("TransactionID", reference);
        saleTx.put("TimeStamp", NexoMessages.timestamp());
        Map<String, Object> saleData = NexoMessages.node();
        saleData.put("SaleTransactionID", saleTx);
        Map<String, Object> amounts = NexoMessages.node();
        amounts.put("Currency", code);
        amounts.put("RequestedAmount", ProviderSupport.toDecimal(amount, code));
        if (cashback > 0) {
            amounts.put("CashBackAmount", ProviderSupport.toDecimal(cashback, code));
        }
        Map<String, Object> tx = NexoMessages.node();
        tx.put("AmountsReq", amounts);
        Map<String, Object> data = NexoMessages.node();
        data.put("PaymentType", paymentType);
        Map<String, Object> body = NexoMessages.node();
        body.put("SaleData", saleData);
        body.put("PaymentTransaction", tx);
        body.put("PaymentData", data);
        return body;
    }

    /// Adjusts a parsed result before it is delivered; returns it as it is
    /// by default.
    ///
    /// #### Parameters
    ///
    /// - `result`: the result
    ///
    /// #### Returns
    ///
    /// the result to deliver
    protected TerminalResult adjust(TerminalResult result) {
        return result;
    }

    @Override
    public boolean supports(TerminalOperation operation) {
        switch (operation) {
            case SALE:
            case CASHBACK:
            case UNLINKED_REFUND:
            case REVERSAL:
                return true;
            case LOOKUP:
                return hasTransactionStatus();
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
        String serviceId = NexoMessages.nextServiceId();
        String reference = request.getReference() != null ? request.getReference() : serviceId;
        long cashback = request.getCashbackAmount();
        Map<String, Object> body = paymentRequest(reference, "Normal", request.getAmount() + cashback,
                request.getCurrency(), cashback, request);
        return run("Payment", serviceId, reference, "PaymentRequest", body);
    }

    /// A card-present refund (`PaymentType` Refund) to whichever card is
    /// presented. The vendors' public docs describe no refund by reference,
    /// so a linked refund is unsupported; reverse a payment instead.
    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (!request.isUnlinked()) {
            return unsupported(TerminalOperation.REFUND);
        }
        String serviceId = NexoMessages.nextServiceId();
        String reference = request.getReference() != null ? request.getReference() : serviceId;
        Map<String, Object> body = paymentRequest(reference, "Refund", request.getAmount(),
                request.getCurrency(), 0, null);
        return run("Payment", serviceId, reference, "PaymentRequest", body);
    }

    /// Reverses a payment this object approved, by its POI transaction ID.
    /// The request must quote the original transaction's time stamp, which
    /// only the approving answer carried.
    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        String ts = transactionId == null ? null : timeStamps.get(transactionId);
        if (ts == null) {
            return failed(new IllegalArgumentException("Only a transaction approved by this terminal object"
                    + " can be reversed: " + transactionId));
        }
        Map<String, Object> poiTx = NexoMessages.node();
        poiTx.put("TransactionID", transactionId);
        poiTx.put("TimeStamp", ts);
        Map<String, Object> original = NexoMessages.node();
        if (saleId != null) {
            original.put("SaleID", saleId);
        }
        original.put("POIID", poiId);
        original.put("POITransactionID", poiTx);
        Map<String, Object> body = NexoMessages.node();
        body.put("ReversalReason", "MerchantCancel");
        body.put("OriginalPOITransaction", original);
        return run("Reversal", NexoMessages.nextServiceId(), null, "ReversalRequest", body);
    }

    /// Asks the terminal what became of a payment this object started, by
    /// the reference it was started with.
    @Override
    public AsyncResource<TerminalResult> lookup(String reference) {
        if (!hasTransactionStatus()) {
            return unsupported(TerminalOperation.LOOKUP);
        }
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        String serviceId = reference == null ? null : serviceIds.get(reference);
        if (serviceId == null) {
            out.error(new IOException("No payment with reference " + reference + " was started here"));
            return out;
        }
        transport.send("POST", endpoint(), headers(), contentType(), statusRequest("Payment", serviceId),
                new LookupCallback(this, out));
        return out;
    }

    /// Sends an `AbortRequest` for the operation in flight, when the
    /// terminal accepts one; the operation then completes with its own
    /// answer. Does nothing on a terminal without `AbortRequest`.
    @Override
    public void cancel() {
        if (pending == null || cancelRequested || !hasAbort()) {
            return;
        }
        cancelRequested = true;
        sendAbort(pendingServiceId, pendingCategory);
    }

    private void sendAbort(String serviceId, String category) {
        Map<String, Object> body = NexoMessages.node();
        body.put("MessageReference", reference(category, serviceId));
        body.put("AbortReason", "MerchantAbort");
        transport.send("POST", endpoint(), headers(), contentType(),
                render(NexoMessages.request(null, "Abort", saleId, NexoMessages.nextServiceId(), poiId,
                        "AbortRequest", body)), TerminalTransport.IGNORE);
    }

    private Map<String, Object> reference(String category, String serviceId) {
        Map<String, Object> ref = NexoMessages.node();
        ref.put("MessageCategory", category);
        if (saleId != null) {
            ref.put("SaleID", saleId);
        }
        ref.put("ServiceID", serviceId);
        ref.put("POIID", poiId);
        return ref;
    }

    private String statusRequest(String category, String serviceId) {
        Map<String, Object> body = NexoMessages.node();
        body.put("MessageReference", reference(category, serviceId));
        return render(NexoMessages.request("3.1", "TransactionStatus", saleId, NexoMessages.nextServiceId(),
                poiId, "TransactionStatusRequest", body));
    }

    private AsyncResource<TerminalResult> run(String category, String serviceId, String reference,
            String bodyName, Map<String, Object> body) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (pending != null) {
            out.error(new IllegalStateException("An operation is already in progress on " + poiId));
            return out;
        }
        pending = out;
        pendingServiceId = serviceId;
        pendingCategory = category;
        cancelRequested = false;
        if (reference != null) {
            serviceIds.put(reference, serviceId);
        }
        String message = render(NexoMessages.request("3.1", category, saleId, serviceId, poiId, bodyName, body));
        if (loggedIn) {
            send(out, message);
        } else {
            String login = render(NexoMessages.request("3.1", "Login", saleId, NexoMessages.nextServiceId(),
                    poiId, "LoginRequest", loginRequest()));
            transport.send("POST", endpoint(), headers(), contentType(), login,
                    new LoginCallback(this, out, message));
        }
        return out;
    }

    void loginAnswered(AsyncResource<TerminalResult> out, String message, int status, String body,
            Throwable error) {
        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            return;
        }
        String problem = null;
        if (error != null || status < 200 || status >= 300) {
            problem = "The terminal did not answer the login (HTTP " + status + ")";
        } else {
            try {
                Map<String, Object> r = NexoResponse.path(parse(body), "SaleToPOIResponse", "LoginResponse",
                        "Response");
                if (r == null || !NexoResponse.isSuccess(ProviderSupport.string(r.get("Result")))) {
                    String detail = r == null ? null : ProviderSupport.string(r.get("AdditionalResponse"));
                    problem = "The terminal refused the login" + (detail != null ? ": " + detail : "");
                }
            } catch (IOException e) {
                problem = "The terminal answered the login with no LoginResponse";
            }
        }
        if (problem != null) {
            // Nothing was sent to the card reader yet.
            IOException e = new IOException(problem);
            if (error != null) {
                e.initCause(error);
            }
            fail(e);
            return;
        }
        loggedIn = true;
        send(out, message);
    }

    private void send(AsyncResource<TerminalResult> out, String message) {
        if (transport instanceof HttpTerminalTransport
                && !((HttpTerminalTransport) transport).prepareForLongRequest()) {
            Log.p("NexoTerminal: one network thread is busy; cancel() will reach the terminal"
                    + " only after the request ends", Log.WARNING);
        }
        transport.send("POST", endpoint(), headers(), contentType(), message, new RequestCallback(this, out));
    }

    void requestAnswered(AsyncResource<TerminalResult> out, int status, String body, Throwable error) {
        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            return;
        }
        if (error != null || status == 429 || status >= 500 || status == 204
                || body == null || body.trim().length() == 0) {
            // A dropped connection or an empty answer says nothing about
            // the payment, which may have been charged: ask.
            checkStatus(out, 0);
            return;
        }
        if (status == 400 || status == 401 || status == 403) {
            // The request itself was refused: malformed or not authorized, so
            // it never reached the card reader.
            fail(new IOException("The terminal answered HTTP " + status + ": " + body));
            return;
        }
        if (status < 200 || status >= 300) {
            // A timeout or a gateway error can arrive after the terminal took
            // the request; it says nothing about the payment: ask.
            checkStatus(out, 0);
            return;
        }
        Map<String, Object> root;
        try {
            root = parse(body);
        } catch (IOException e) {
            checkStatus(out, 0);
            return;
        }
        Map<String, Object> payment = NexoResponse.paymentBody(root);
        if (payment == null) {
            String event = NexoResponse.eventText(root);
            if (event == null) {
                checkStatus(out, 0);
                return;
            }
            if (!"Reject".equals(NexoResponse.eventKind(root))) {
                // Any other event (shutdown, maintenance) can arrive while a
                // payment is under way and settles nothing: ask.
                checkStatus(out, 0);
                return;
            }
            // The terminal rejected the request outright.
            finish(new TerminalResult(TerminalResult.Status.FAILED, null, event));
            return;
        }
        if (!deliver(payment)) {
            checkStatus(out, 0);
        }
    }

    // False when the answer carries no verdict yet; the caller asks again.
    private boolean deliver(Map<String, Object> payment) {
        Map<String, Object> response = ProviderSupport.map(payment.get("Response"));
        if (response != null && "LoggedOut".equals(ProviderSupport.string(response.get("ErrorCondition")))) {
            loggedIn = false;
        }
        String result = response == null ? null : ProviderSupport.string(response.get("Result"));
        if (result == null || "InProgress".equals(ProviderSupport.string(response.get("ErrorCondition")))) {
            // No verdict, or the terminal is still working on it: the payment
            // may yet be charged, so it is never reported failed or canceled.
            return false;
        }
        TerminalResult r = NexoResponse.parsePayment(payment, cancelRequested);
        String ts = NexoResponse.poiTimeStamp(payment);
        if (r.isApproved() && r.getTransactionId() != null && ts != null) {
            timeStamps.put(r.getTransactionId(), ts);
        }
        finish(adjust(r));
        return true;
    }

    private void checkStatus(AsyncResource<TerminalResult> out, int attempt) {
        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            return;
        }
        if (!hasTransactionStatus() || attempt >= STATUS_ATTEMPTS) {
            if (hasAbort()) {
                // Stop the terminal from finishing an operation nobody is
                // waiting for any more; it may have charged already.
                sendAbort(pendingServiceId, pendingCategory);
            }
            fail(new TerminalOutcomeUnknownException("The answer from the terminal was lost and the outcome is"
                    + " unknown; check service " + pendingServiceId + " on the terminal before charging again",
                    pendingServiceId));
            return;
        }
        transport.send("POST", endpoint(), headers(), contentType(),
                statusRequest(pendingCategory, pendingServiceId), new StatusCallback(this, out, attempt));
    }

    void statusAnswered(AsyncResource<TerminalResult> out, int attempt, int status, String body) {
        if (pending != out) { //NOPMD CompareObjectsWithEquals - identity: is this still the operation in flight
            return;
        }
        Map<String, Object> payment = null;
        if (status >= 200 && status < 300) {
            try {
                payment = NexoResponse.repeatedPaymentBody(parse(body));
            } catch (IOException e) {
                payment = null;
            }
        }
        if (payment == null || !deliver(payment)) {
            // Busy (still in progress) or not found yet: ask again.
            schedule(STATUS_RETRY_DELAY, new Retry(this, out, attempt + 1));
        }
    }

    TerminalResult lookupAnswer(int status, String body) {
        if (status < 200 || status >= 300) {
            return null;
        }
        try {
            Map<String, Object> payment = NexoResponse.repeatedPaymentBody(parse(body));
            return payment == null ? null : adjust(NexoResponse.parsePayment(payment, false));
        } catch (IOException e) {
            return null;
        }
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

    private static final class LoginCallback implements TerminalTransport.Callback {
        private final NexoTerminal t;
        private final AsyncResource<TerminalResult> out;
        private final String message;

        LoginCallback(NexoTerminal t, AsyncResource<TerminalResult> out, String message) {
            this.t = t;
            this.out = out;
            this.message = message;
        }

        @Override
        public void onResponse(int status, String body) {
            t.loginAnswered(out, message, status, body, null);
        }

        @Override
        public void onError(Throwable error) {
            t.loginAnswered(out, message, 0, null, error);
        }
    }

    private static final class RequestCallback implements TerminalTransport.Callback {
        private final NexoTerminal t;
        private final AsyncResource<TerminalResult> out;

        RequestCallback(NexoTerminal t, AsyncResource<TerminalResult> out) {
            this.t = t;
            this.out = out;
        }

        @Override
        public void onResponse(int status, String body) {
            t.requestAnswered(out, status, body, null);
        }

        @Override
        public void onError(Throwable error) {
            t.requestAnswered(out, 0, null, error);
        }
    }

    private static final class StatusCallback implements TerminalTransport.Callback {
        private final NexoTerminal t;
        private final AsyncResource<TerminalResult> out;
        private final int attempt;

        StatusCallback(NexoTerminal t, AsyncResource<TerminalResult> out, int attempt) {
            this.t = t;
            this.out = out;
            this.attempt = attempt;
        }

        @Override
        public void onResponse(int status, String body) {
            t.statusAnswered(out, attempt, status, body);
        }

        @Override
        public void onError(Throwable error) {
            t.statusAnswered(out, attempt, 0, null);
        }
    }

    private static final class Retry implements Runnable {
        private final NexoTerminal t;
        private final AsyncResource<TerminalResult> out;
        private final int attempt;

        Retry(NexoTerminal t, AsyncResource<TerminalResult> out, int attempt) {
            this.t = t;
            this.out = out;
            this.attempt = attempt;
        }

        @Override
        public void run() {
            t.checkStatus(out, attempt);
        }
    }

    private static final class LookupCallback implements TerminalTransport.Callback {
        private final NexoTerminal t;
        private final AsyncResource<TerminalResult> out;

        LookupCallback(NexoTerminal t, AsyncResource<TerminalResult> out) {
            this.t = t;
            this.out = out;
        }

        @Override
        public void onResponse(int status, String body) {
            TerminalResult r = t.lookupAnswer(status, body);
            if (r != null) {
                out.complete(r);
            } else {
                out.error(new TerminalOutcomeUnknownException("The terminal could not report the"
                        + " payment yet; ask again shortly", null));
            }
        }

        @Override
        public void onError(Throwable error) {
            out.error(error);
        }
    }
}
