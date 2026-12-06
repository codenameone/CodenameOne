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

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// The Adyen Terminal API request and its response mapping.
class AdyenCloudTerminalTest extends UITestBase {

    private static String payment(String result, String condition, String additional) {
        return "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"" + result + "\""
                + (condition == null ? "" : ",\"ErrorCondition\":\"" + condition + "\"")
                + (additional == null ? "" : ",\"AdditionalResponse\":\"" + additional + "\"")
                + "}}}}";
    }

    @Test
    void successCarriesThePspReference() throws Exception {
        TerminalResult r = AdyenCloudTerminal.parseResponse(
                payment("Success", null, "pspReference=ABC123&other=1"), false);
        assertTrue(r.isApproved());
        assertEquals("ABC123", r.getTransactionId());
    }

    @Test
    void failureConditionsMapToStatuses() throws Exception {
        assertEquals(TerminalResult.Status.DECLINED, AdyenCloudTerminal.parseResponse(
                payment("Failure", "Refusal", "refusalReason=Not%20enough%20balance"), false).getStatus());
        assertEquals("Not enough balance", AdyenCloudTerminal.parseResponse(
                payment("Failure", "Refusal", "refusalReason=Not%20enough%20balance"), false).getMessage());
        assertEquals(TerminalResult.Status.CANCELED, AdyenCloudTerminal.parseResponse(
                payment("Failure", "Aborted", null), false).getStatus());
        assertEquals(TerminalResult.Status.CANCELED, AdyenCloudTerminal.parseResponse(
                payment("Failure", "Busy", null), true).getStatus());
        assertEquals(TerminalResult.Status.FAILED, AdyenCloudTerminal.parseResponse(
                payment("Failure", "Busy", null), false).getStatus());
    }

    @Test
    void anEventNotificationIsAFailure() throws Exception {
        TerminalResult r = AdyenCloudTerminal.parseResponse(
                "{\"SaleToPOIRequest\":{\"EventNotification\":{\"EventToNotify\":\"Reject\","
                + "\"EventDetails\":\"message=Did+not+receive+a+response\"}}}", false);
        assertEquals(TerminalResult.Status.FAILED, r.getStatus());
        assertNotNull(r.getMessage());
    }

    @Test
    void amountsUseTheCurrencyExponent() {
        assertEquals("4.50", AdyenCloudTerminal.majorUnits(450, "USD"));
        assertEquals("0.05", AdyenCloudTerminal.majorUnits(5, "eur"));
        assertEquals("450", AdyenCloudTerminal.majorUnits(450, "JPY"));
        assertEquals("1.500", AdyenCloudTerminal.majorUnits(1500, "KWD"));
    }

    @Test
    void collectPostsAPaymentRequestToSync() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, payment("Success", null, "pspReference=P1"));
        AdyenCloudTerminal term = new AdyenCloudTerminal("key", "POS1", "V400m-123");
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(
                new TerminalPaymentRequest(1250, "EUR").setReference("order-7"));
        flushSerialCalls();
        assertTrue(r.isDone());
        assertTrue(r.get().isApproved());
        ScriptedTransport.Sent s = t.sent.get(0);
        assertTrue(s.url.endsWith("/sync"), s.url);
        assertTrue(s.url.contains("-test."), "test endpoint by default: " + s.url);
        assertEquals("key", s.headers.get("X-API-Key"));
        assertTrue(s.body.contains("\"RequestedAmount\":12.50"), s.body);
        assertTrue(s.body.contains("\"POIID\":\"V400m-123\""), s.body);
        assertTrue(s.body.contains("order-7"), s.body);
    }

    @Test
    void quoteEscapesJson() {
        assertEquals("\"a\\\"b\\\\c\\u000a\"", AdyenCloudTerminal.quote("a\"b\\c\n"));
    }

    private static TerminalResult await(AsyncResource<TerminalResult> r) {
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    /// Runs the status retries at once instead of on a timer.
    private static AdyenCloudTerminal immediate(ScriptedTransport t) {
        AdyenCloudTerminal term = new AdyenCloudTerminal(null, "POS1", "V400m-123") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setTransport(t);
        return term;
    }

    private static String status(String paymentResponse) {
        return "{\"SaleToPOIResponse\":{\"TransactionStatusResponse\":{\"Response\":{\"Result\":\"Success\"},"
                + "\"RepeatedMessageResponse\":{\"RepeatedResponseMessageBody\":{\"PaymentResponse\":"
                + paymentResponse + "}}}}}";
    }

    private static final String IN_PROGRESS = "{\"SaleToPOIResponse\":{\"TransactionStatusResponse\":"
            + "{\"Response\":{\"Result\":\"Failure\",\"ErrorCondition\":\"InProgress\"}}}}";

    @Test
    void aLostAnswerIsLookedUpNotFailed() {
        ScriptedTransport t = new ScriptedTransport()
                .drop()
                .answer(200, IN_PROGRESS)
                .answer(200, status("{\"Response\":{\"Result\":\"Success\","
                        + "\"AdditionalResponse\":\"pspReference=P9\"}}"));
        AsyncResource<TerminalResult> r = immediate(t).collect(new TerminalPaymentRequest(1250, "EUR"));
        flushSerialCalls();
        assertTrue(r.isDone());
        assertTrue(r.get().isApproved());
        assertEquals("P9", r.get().getTransactionId());
        assertTrue(t.sent.get(1).body.contains("TransactionStatusRequest"), t.sent.get(1).body);
        String first = t.sent.get(0).body;
        String serviceId = first.substring(first.indexOf("\"ServiceID\":\"") + 13);
        serviceId = serviceId.substring(0, serviceId.indexOf('"'));
        assertTrue(t.sent.get(1).body.contains("\"MessageReference\":{\"MessageCategory\":\"Payment\","
                + "\"SaleID\":\"POS1\",\"ServiceID\":\"" + serviceId + "\""), t.sent.get(1).body);
    }

    @Test
    void anUnknownOutcomeIsAnErrorThatSaysSo() {
        ScriptedTransport t = new ScriptedTransport().answer(503, "");
        for (int i = 0; i < 40; i++) {
            t.answer(200, IN_PROGRESS);
        }
        AsyncResource<TerminalResult> r = immediate(t).collect(new TerminalPaymentRequest(1250, "EUR"));
        flushSerialCalls();
        assertTrue(r.isDone());
        Exception e = assertThrows(Exception.class, r::get);
        assertTrue(String.valueOf(e.getMessage()).contains("unknown")
                || String.valueOf(e.getCause()).contains("unknown"), String.valueOf(e));
        // The terminal is told to stop before the app gives up on it.
        assertTrue(t.sent.get(t.sent.size() - 1).body.contains("AbortRequest"));
    }

    @Test
    void aRefusalAfterCancelIsStillARefusal() throws Exception {
        assertEquals(TerminalResult.Status.DECLINED, AdyenCloudTerminal.parseResponse(
                payment("Failure", "Refusal", null), true).getStatus());
    }

    @Test
    void cancelSendsAnAbortForThePayment() {
        ScriptedTransport t = new ScriptedTransport();
        AdyenCloudTerminal term = new AdyenCloudTerminal(null, "POS1", "V400m-123");
        term.setTransport(new com.codename1.payment.terminal.TerminalTransport() {
            @Override
            public void send(String m, String u, java.util.Map<String, String> h, String c, String b,
                    Callback cb) {
                t.sent.add(new ScriptedTransport.Sent(m, u, h, b));
            }
        });
        term.collect(new TerminalPaymentRequest(100, "EUR"));
        term.cancel();
        assertEquals(2, t.sent.size());
        assertTrue(t.sent.get(1).url.endsWith("/async"));
        assertTrue(t.sent.get(1).body.contains("AbortRequest"), t.sent.get(1).body);
    }

    @Test
    void malformedAnswersAreFailuresNotCrashes() throws Exception {
        assertEquals(TerminalResult.Status.FAILED,
                AdyenCloudTerminal.parseResponse("{\"SaleToPOIResponse\":{}}", false).getStatus());
        assertNull(AdyenCloudTerminal.parseStatusResponse("{}", false));
        assertNull(AdyenCloudTerminal.parseStatusResponse("[1,2]", false));
    }

    @Test
    void approvalCarriesAmountsReceiptAndCardFields() {
        String body = "{\"SaleToPOIResponse\":{\"PaymentResponse\":{"
                + "\"Response\":{\"Result\":\"Success\",\"AdditionalResponse\":"
                + "\"pspReference=PSP1&paymentMethod=visa&cardSummary=1111&authCode=ABC&posEntryMode=CLESS_CHIP\"},"
                + "\"SaleData\":{\"SaleTransactionID\":{\"TransactionID\":\"order-1\"}},"
                + "\"PaymentResult\":{\"AmountsResp\":{\"Currency\":\"EUR\",\"AuthorizedAmount\":11.5,\"TipAmount\":1.5}},"
                + "\"PaymentReceipt\":[{\"DocumentQualifier\":\"CustomerReceipt\",\"OutputContent\":{\"OutputText\":"
                + "[{\"Text\":\"name=Total&value=11.50\"},{\"Text\":\"name=APPROVED&value=\"}]}}]}}}";
        TerminalResult r = await(immediate(new ScriptedTransport().answer(200, body))
                .collect(new TerminalPaymentRequest(1000, "EUR").setReference("order-1").setAskForTip(true)));
        assertTrue(r.isApproved());
        assertEquals("PSP1", r.getTransactionId());
        assertEquals(1150, r.getApprovedAmount());
        assertEquals(150, r.getTipAmount());
        assertEquals("order-1", r.getReference());
        assertEquals("visa", r.getReceipt().getBrand());
        assertEquals("ABC", r.getReceipt().getAuthorizationCode());
        assertEquals(com.codename1.payment.terminal.CardReceipt.EntryMode.CONTACTLESS, r.getReceipt().getEntryMode());
        assertArrayEquals(new String[] {"Total: 11.50", "APPROVED"}, r.getReceipt().getCustomerReceipt());
    }

    @Test
    void preAuthTipAndCashbackGoIntoTheRequest() {
        ScriptedTransport t = new ScriptedTransport().answer(200, payment("Success", null, "pspReference=P"));
        await(immediate(t).collect(new TerminalPaymentRequest(1000, "EUR").setPreAuthorization(true)
                .setAskForTip(true).setCashbackAmount(500)));
        String sent = t.sent.get(0).body;
        assertTrue(sent.contains("authorisationType=PreAuth&tenderOption=AskGratuity"), sent);
        assertTrue(sent.contains("\"CashBackAmount\":5.00"), sent);
    }

    @Test
    void linkedAndUnlinkedRefunds() {
        String reversal = "{\"SaleToPOIResponse\":{\"ReversalResponse\":{\"Response\":{\"Result\":\"Success\","
                + "\"AdditionalResponse\":\"pspReference=R1\"}}}}";
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, reversal)
                .answer(200, payment("Success", null, "pspReference=R2"));
        AdyenCloudTerminal term = immediate(t);
        assertTrue(await(term.refund(new com.codename1.payment.terminal.TerminalRefundRequest(500, "EUR")
                .setOriginalTransactionId("PSP1"))).isApproved());
        // Referenced: a reversal with an amount, no card needed.
        assertTrue(t.sent.get(0).body.contains("\"ReversalRequest\""), t.sent.get(0).body);
        assertTrue(t.sent.get(0).body.contains("\"ReversedAmount\":5.00"));
        assertTrue(t.sent.get(0).body.contains("\"TransactionID\":\"PSP1\""));
        assertTrue(await(term.refund(new com.codename1.payment.terminal.TerminalRefundRequest(500, "EUR")))
                .isApproved());
        assertFalse(t.sent.get(1).body.contains("OriginalPOITransaction"));
        assertTrue(t.sent.get(1).body.contains("\"PaymentType\":\"Refund\""));
    }

    @Test
    void theTenderReferenceIsTheTransactionId() {
        String body = "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"Success\","
                + "\"AdditionalResponse\":\"pspReference=PSP1\"},"
                + "\"POIData\":{\"POITransactionID\":{\"TransactionID\":\"TR1.PSP1\"}}}}}";
        TerminalResult r = await(immediate(new ScriptedTransport().answer(200, body))
                .collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals("TR1.PSP1", r.getTransactionId());
    }

    @Test
    void reversalSendsAReversalRequest() {
        String body = "{\"SaleToPOIResponse\":{\"ReversalResponse\":{\"Response\":{\"Result\":\"Success\","
                + "\"AdditionalResponse\":\"pspReference=PSP1\"}}}}";
        ScriptedTransport t = new ScriptedTransport().answer(200, body);
        TerminalResult r = await(immediate(t).reverse("PSP1"));
        assertTrue(r.isApproved());
        assertTrue(t.sent.get(0).body.contains("\"ReversalRequest\""));
        assertTrue(t.sent.get(0).body.contains("\"MessageCategory\":\"Reversal\""));
    }

    @Test
    void lookupAsksTheTerminalAboutAKnownReference() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, payment("Success", null, "pspReference=P"))
                .answer(200, status("{\"Response\":{\"Result\":\"Success\",\"AdditionalResponse\":\"pspReference=P\"}}"));
        AdyenCloudTerminal term = immediate(t);
        await(term.collect(new TerminalPaymentRequest(100, "EUR").setReference("o-9")));
        TerminalResult r = await(term.lookup("o-9"));
        assertTrue(r.isApproved());
        assertTrue(t.sent.get(1).body.contains("TransactionStatusRequest"));
        AsyncResource<TerminalResult> unknown = term.lookup("unknown");
        assertTrue(unknown.isDone());
        Throwable[] seen = new Throwable[1];
        unknown.except(e -> seen[0] = e);
        assertNotNull(seen[0]);
    }
}
