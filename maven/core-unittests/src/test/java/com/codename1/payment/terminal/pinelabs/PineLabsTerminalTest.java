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

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PineLabsTerminalTest extends UITestBase {
    private static final String UPLOADED = "{\"ResponseCode\":0,\"ResponseMessage\":\"APPROVED\","
            + "\"PlutusTransactionReferenceID\":20179066}";
    private static final String APPROVED = "{\"ResponseCode\":0,\"ResponseMessage\":\"TXN APPROVED\","
            + "\"PlutusTransactionReferenceID\":20179066,\"TransactionData\":["
            + "{\"Tag\":\"TID\",\"Value\":\"f7874878\"},{\"Tag\":\"Card Number\",\"Value\":\"************1234\"},"
            + "{\"Tag\":\"Card Type\",\"Value\":\"VISA\"},{\"Tag\":\"ApprovalCode\",\"Value\":\"00123X\"},"
            + "{\"Tag\":\"AmountInPaisa\",\"Value\":\"10000\"}]}";
    private static final String WAITING = "{\"ResponseCode\":1001,\"ResponseMessage\":\"TXN UPLOADED\","
            + "\"PlutusTransactionReferenceID\":20179066}";

    private static PineLabsTerminal immediate(ScriptedTransport t) {
        PineLabsTerminal term = new PineLabsTerminal("29610", "test_token", "1221258", "1234") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setTransport(t);
        return term;
    }

    private static PineLabsTerminal waiting(ScriptedTransport t) {
        PineLabsTerminal term = new PineLabsTerminal("29610", null, "1221258", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        return term;
    }

    private static TerminalResult await(AsyncResource<TerminalResult> r) {
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    private static Throwable failure(AsyncResource<?> r) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    @Test
    void saleIsUploadedAndPolledToApproved() {
        ScriptedTransport t = new ScriptedTransport().answer(200, UPLOADED).answer(200, WAITING)
                .answer(200, APPROVED);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(10000, "INR")
                .setReference("INV-1")));
        assertTrue(r.isApproved());
        assertEquals("20179066", r.getTransactionId());
        assertEquals("INV-1", r.getReference());
        assertEquals(10000, r.getApprovedAmount());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals("00123X", r.getReceipt().getAuthorizationCode());
        assertEquals("f7874878", r.getReceipt().getTerminalId());
        assertTrue(t.sent.get(0).url.endsWith("/API/CloudBasedIntegration/V1/UploadBilledTransaction"));
        String body = t.sent.get(0).body;
        assertTrue(body.contains("\"Amount\":10000") && body.contains("\"TransactionNumber\":\"INV-1\"")
                && body.contains("\"SecurityToken\":\"test_token\"") && body.contains("\"MerchantID\":29610")
                && body.contains("\"ClientID\":1234"), body);
        assertTrue(t.sent.get(2).url.endsWith("/V1/GetCloudBasedTxnStatus"));
        assertTrue(t.sent.get(2).body.contains("\"PlutusTransactionReferenceID\":20179066"));
    }

    @Test
    void aFailureCodeIsNeverADeclineAndEndsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(200, UPLOADED);
        PineLabsTerminal term = immediate(t);
        term.setAutoCancelMinutes(-2);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "INR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("20179066", ((TerminalOutcomeUnknownException) e).getTransactionId());
        assertNull(PineLabsTerminal.statusResult(map(WAITING), "x"));
    }

    @Test
    void cancelConfirmedByPineLabs() {
        ScriptedTransport t = new ScriptedTransport().answer(200, UPLOADED)
                .answer(200, "{\"ResponseCode\":0,\"ResponseMessage\":\"APPROVED\"}")
                .answer(200, WAITING);
        PineLabsTerminal term = waiting(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(500, "INR"));
        assertFalse(r.isDone());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "INR"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals(TerminalResult.Status.CANCELED, await(r).getStatus());
        assertTrue(t.sent.get(1).url.endsWith("/V1/CancelTransaction"));
        assertTrue(t.sent.get(1).body.contains("\"Amount\":500"));
        assertFalse(t.sent.get(1).body.contains("SecurityToken"));
    }

    @Test
    void aRejectedUploadIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"ResponseCode\":1,\"ResponseMessage\":\"INVALID SOURCE IMEI/DEVICE\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "INR")));
        assertFalse(e instanceof TerminalOutcomeUnknownException);
        assertEquals("INVALID SOURCE IMEI/DEVICE", e.getMessage());
    }

    @Test
    void aLostOrFailedUploadIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(502, "");
        PineLabsTerminal term = immediate(t);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "INR").setReference("INV-9")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("INV-9", ((TerminalOutcomeUnknownException) e).getTransactionId());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "INR")))
                instanceof TerminalOutcomeUnknownException);
        assertEquals(2, t.sent.size());
    }

    @Test
    void lookupVoidedAndUnsupported() {
        ScriptedTransport t = new ScriptedTransport().answer(200, APPROVED)
                .answer(200, "{\"ResponseCode\":1008,\"ResponseMessage\":\"TXN VOIDED\"}");
        PineLabsTerminal term = immediate(t);
        assertTrue(await(term.lookup("20179066")).isApproved());
        assertEquals(TerminalResult.Status.CANCELED, await(term.lookup("20179066")).getStatus());
        assertFalse(term.supports(TerminalOperation.REFUND));
        assertTrue(failure(term.refund(new TerminalRefundRequest(1, "INR").setOriginalTransactionId("1")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "USD"))) instanceof IllegalArgumentException);
    }

    @Test
    void factoryFromSettings() {
        PineLabsTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("pinelabs", new TerminalSettings().set("merchantId", "29610")
                .set("storeId", "1221258").set("apiBase", "https://pos.example.com/pine"));
        assertTrue(p instanceof PineLabsTerminal);
        ScriptedTransport t = new ScriptedTransport().answer(200, APPROVED);
        ((PineLabsTerminal) p).setTransport(t);
        p.lookup("7");
        assertEquals("https://pos.example.com/pine/API/CloudBasedIntegration/V1/GetCloudBasedTxnStatus",
                t.sent.get(0).url);
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> map(String json) {
        return (java.util.Map<String, Object>) PineLabsTerminal.parseAny(json);
    }
}
