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
package com.codename1.payment.terminal.swedbankpay;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SwedbankPayTerminalTest extends UITestBase {
    private static final String LOGIN_OK = "<?xml version='1.0' encoding='UTF-8'?><SaleToPOIResponse>"
            + "<MessageHeader MessageCategory=\"Login\" MessageType=\"Response\"/>"
            + "<LoginResponse><Response Result=\"Success\"/></LoginResponse></SaleToPOIResponse>";
    // "eyJhIjoxfQ==" is {"a":1}
    private static final String APPROVED = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><SaleToPOIResponse>"
            + "<MessageHeader MessageCategory=\"Payment\" MessageType=\"Response\"/><PaymentResponse>"
            + "<Response Result=\"Success\"/><SaleData><SaleTransactionID TransactionID=\"order-7\"/></SaleData>"
            + "<POIData><POITransactionID TransactionID=\"8778880185\" TimeStamp=\"2023-08-24T15:04:00.498Z\"/></POIData>"
            + "<PaymentResult PaymentType=\"Normal\"><PaymentInstrumentData PaymentInstrumentType=\"Card\">"
            + "<CardData PaymentBrand=\"01,Mastercard Debit\" MaskedPAN=\"516815******9659\" EntryMode=\"Contactless\"/>"
            + "</PaymentInstrumentData><AmountsResp Currency=\"SEK\" AuthorizedAmount=\"56\" CashBackAmount=\"0.00\"/>"
            + "<PaymentAcquirerData MerchantID=\"10020001\" AcquirerPOIID=\"877888\"><ApprovalCode>611506</ApprovalCode>"
            + "</PaymentAcquirerData></PaymentResult><PaymentReceipt DocumentQualifier=\"CustomerReceipt\">"
            + "<OutputContent OutputFormat=\"Text\"><OutputText>eyJhIjoxfQ==</OutputText></OutputContent>"
            + "</PaymentReceipt></PaymentResponse></SaleToPOIResponse>";

    private static String failure(String condition) {
        return "<SaleToPOIResponse><PaymentResponse><Response Result=\"Failure\" ErrorCondition=\"" + condition
                + "\"><AdditionalResponse>no</AdditionalResponse></Response></PaymentResponse></SaleToPOIResponse>";
    }

    private static String status(String inner) {
        return "<SaleToPOIResponse><TransactionStatusResponse>" + inner + "</TransactionStatusResponse>"
                + "</SaleToPOIResponse>";
    }

    private static SwedbankPayTerminal immediate(ScriptedTransport t) {
        SwedbankPayTerminal term = new SwedbankPayTerminal("http://10.0.0.5:11000/", "POS-1", "A-POIID") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setTransport(t);
        return term;
    }

    private static Throwable error(AsyncResource<?> r) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    @Test
    void saleLogsInThenApprovesAndReadsTheCard() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200, APPROVED);
        AsyncResource<TerminalResult> res = immediate(t).collect(new TerminalPaymentRequest(5600, "sek")
                .setReference("order-7"));
        TerminalResult r = res.get();
        assertTrue(r.isApproved());
        assertEquals("8778880185", r.getTransactionId());
        assertEquals(5600, r.getApprovedAmount());
        assertEquals("order-7", r.getReference());
        CardReceipt c = r.getReceipt();
        assertEquals("Mastercard Debit", c.getBrand());
        assertEquals("516815******9659", c.getMaskedPan());
        assertEquals("611506", c.getAuthorizationCode());
        assertEquals(CardReceipt.EntryMode.CONTACTLESS, c.getEntryMode());
        assertEquals("{\"a\":1}", c.getCustomerReceipt()[0]);
        assertEquals(2, t.sent.size());
        assertEquals("http://10.0.0.5:11000/EPASSaleToPOI/3.1", t.sent.get(0).url);
        assertTrue(t.sent.get(0).body.contains("<SaleCapabilities>PrinterReceipt</SaleCapabilities>"));
        String pay = t.sent.get(1).body;
        assertTrue(pay.contains("MessageCategory=\"Payment\""), pay);
        assertTrue(pay.contains("<AmountsReq Currency=\"SEK\" RequestedAmount=\"56.00\"/>"), pay);
        assertTrue(pay.contains("<PaymentData PaymentType=\"Normal\"/>"), pay);
    }

    @Test
    void refusalIsDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200, failure("Refusal"));
        TerminalResult r = immediate(t).collect(new TerminalPaymentRequest(100, "SEK")).get();
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("no", r.getMessage());
    }

    /// Holds every callback so a test can answer later.
    static final class HeldTransport implements TerminalTransport {
        final List<String> bodies = new ArrayList<String>();
        final List<Callback> callbacks = new ArrayList<Callback>();

        @Override
        public void send(String method, String url, Map<String, String> headers, String contentType,
                String body, Callback callback) {
            bodies.add(body);
            callbacks.add(callback);
        }
    }

    @Test
    void cancelSendsAbortAndTheAnswerIsCanceled() {
        HeldTransport t = new HeldTransport();
        SwedbankPayTerminal term = new SwedbankPayTerminal("http://10.0.0.5:11000", "POS-1", "A-POIID");
        term.setTransport(t);
        AsyncResource<TerminalResult> res = term.collect(new TerminalPaymentRequest(100, "SEK"));
        t.callbacks.get(0).onResponse(200, LOGIN_OK);
        assertFalse(res.isDone());
        term.cancel();
        assertTrue(t.bodies.get(2).contains("<AbortReason>MerchantAbort</AbortReason>"), t.bodies.get(2));
        assertTrue(t.bodies.get(2).contains("MessageReference MessageCategory=\"Payment\""));
        t.callbacks.get(2).onResponse(204, "");
        t.callbacks.get(1).onResponse(200, failure("UnavailableService"));
        assertEquals(TerminalResult.Status.CANCELED, res.get().getStatus());
    }

    @Test
    void loginFailureIsAnErrorNotAnUnknownOutcome() {
        ScriptedTransport t = new ScriptedTransport().answer(500, "");
        Throwable e = error(immediate(t).collect(new TerminalPaymentRequest(100, "SEK")));
        assertFalse(e instanceof TerminalOutcomeUnknownException);
        assertEquals(1, t.sent.size());
    }

    @Test
    void lostAnswerIsRecoveredWithTransactionStatus() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(503, "")
                .answer(200, status("<Response Result=\"Failure\" ErrorCondition=\"Busy\"/>"))
                .answer(200, status("<Response Result=\"Success\"/><RepeatedMessageResponse>"
                        + APPROVED.substring(APPROVED.indexOf("<PaymentResponse>"),
                        APPROVED.indexOf("</SaleToPOIResponse>")) + "</RepeatedMessageResponse>"));
        TerminalResult r = immediate(t).collect(new TerminalPaymentRequest(5600, "SEK")).get();
        assertTrue(r.isApproved());
        assertEquals("8778880185", r.getTransactionId());
        assertTrue(t.sent.get(2).body.contains("<TransactionStatusRequest><MessageReference MessageCategory=\"Payment\""),
                t.sent.get(2).body);
    }

    @Test
    void neverKnownOutcomeIsUnknownNotDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK);
        for (int i = 0; i < 30; i++) {
            t.answer(500, "");
        }
        Throwable e = error(immediate(t).collect(new TerminalPaymentRequest(100, "SEK")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertTrue(t.sent.get(t.sent.size() - 1).body.contains("<AbortRequest>"));
    }

    @Test
    void refundAndReversal() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200, APPROVED)
                .answer(200, "<SaleToPOIResponse><ReversalResponse><Response Result=\"Success\"/>"
                        + "<POIData><POITransactionID TransactionID=\"8778880186\"/></POIData></ReversalResponse>"
                        + "</SaleToPOIResponse>")
                .answer(200, APPROVED);
        SwedbankPayTerminal term = immediate(t);
        TerminalResult r = term.collect(new TerminalPaymentRequest(5600, "SEK")).get();
        assertTrue(term.reverse(r.getTransactionId()).get().isApproved());
        String rev = t.sent.get(2).body;
        assertTrue(rev.contains("<ReversalRequest ReversalReason=\"MerchantCancel\">"), rev);
        assertTrue(rev.contains("TimeStamp=\"2023-08-24T15:04:00.498Z\""), rev);
        assertTrue(term.refund(new TerminalRefundRequest(500, "SEK")).get().isApproved());
        assertTrue(t.sent.get(3).body.contains("PaymentType=\"Refund\""));
        assertNotNull(error(term.reverse("unknown")));
        assertFalse(term.supports(TerminalOperation.TIPPING));
    }

    @Test
    void factoryReadsSettings() {
        SwedbankPayTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("swedbankpay", new TerminalSettings()
                .set("url", "http://10.0.0.5:11000").set("saleId", "POS-1").set("poiId", "A-POIID"));
        assertTrue(p instanceof SwedbankPayTerminal);
        assertTrue(p.supports(TerminalOperation.LOOKUP));
    }
}
