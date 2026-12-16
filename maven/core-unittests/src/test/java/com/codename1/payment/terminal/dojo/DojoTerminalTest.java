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
package com.codename1.payment.terminal.dojo;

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
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DojoTerminalTest extends UITestBase {
    private static final String INTENT = "{\"id\":\"pi_1\",\"status\":\"Created\"}";
    private static final String SESSION = "{\"id\":\"ts_1\",\"status\":\"InitiateRequested\"}";
    private static final String PAID = "{\"id\":\"pi_1\",\"captureMode\":\"Auto\",\"status\":\"Captured\","
            + "\"amount\":{\"value\":1000,\"currencyCode\":\"GBP\"},\"totalAmount\":{\"value\":1100,"
            + "\"currencyCode\":\"GBP\"},\"tipsAmount\":{\"value\":100,\"currencyCode\":\"GBP\"},"
            + "\"reference\":\"o-1\",\"paymentDetails\":{\"authCode\":\"123456\",\"card\":{\"cardNumber\":"
            + "\"44565300****1096\",\"cardType\":\"VISA\",\"entryMode\":\"Contactless\",\"verificationMethod\":\"Pin\"}}}";

    private static DojoTerminal immediate(ScriptedTransport t) {
        DojoTerminal term = new DojoTerminal("tm_1", "sk_sandbox_test") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setPartnerIds("softwareHouse1", "reseller1");
        term.setTransport(t);
        return term;
    }

    private static String status(String s) {
        return "{\"id\":\"ts_1\",\"status\":\"" + s + "\"}";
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
    void saleApprovedReadsTheIntent() {
        ScriptedTransport t = new ScriptedTransport().answer(200, INTENT).answer(200, SESSION)
                .answer(200, status("Initiated")).answer(200, status("Authorized"))
                .answer(200, status("Captured")).answer(200, PAID);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1000, "gbp").setReference("o-1")));
        assertTrue(r.isApproved());
        assertEquals("pi_1", r.getTransactionId());
        assertEquals(1100, r.getApprovedAmount());
        assertEquals(100, r.getTipAmount());
        assertEquals("o-1", r.getReference());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals("44565300****1096", r.getReceipt().getMaskedPan());
        assertEquals(CardReceipt.EntryMode.CONTACTLESS, r.getReceipt().getEntryMode());
        assertEquals(CardReceipt.Verification.PIN, r.getReceipt().getVerification());
        assertTrue(t.sent.get(0).url.endsWith("/payment-intents"));
        String intent = t.sent.get(0).body;
        assertTrue(intent.contains("\"currencyCode\":\"GBP\""), intent);
        assertTrue(intent.contains("\"captureMode\":\"Auto\""));
        assertEquals("Basic sk_sandbox_test", t.sent.get(0).headers.get("Authorization"));
        assertNotNull(t.sent.get(0).headers.get("version"));
        assertTrue(t.sent.get(1).url.endsWith("/terminal-sessions"));
        assertTrue(t.sent.get(1).body.contains("\"paymentIntentId\":\"pi_1\""));
        assertTrue(t.sent.get(1).body.contains("\"terminalId\":\"tm_1\""));
        assertEquals("softwareHouse1", t.sent.get(1).headers.get("software-house-id"));
        assertEquals("reseller1", t.sent.get(1).headers.get("reseller-id"));
        assertTrue(t.sent.get(5).url.endsWith("/payment-intents/pi_1"));
    }

    @Test
    void declinedCanceledAndExpired() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, INTENT).answer(200, SESSION).answer(200, status("Declined"))
                .answer(200, INTENT).answer(200, SESSION).answer(200, status("Canceled"))
                .answer(200, INTENT).answer(200, SESSION).answer(200, status("Expired"));
        DojoTerminal term = immediate(t);
        assertEquals(TerminalResult.Status.DECLINED,
                await(term.collect(new TerminalPaymentRequest(100, "GBP"))).getStatus());
        assertEquals(TerminalResult.Status.CANCELED,
                await(term.collect(new TerminalPaymentRequest(100, "GBP"))).getStatus());
        assertEquals(TerminalResult.Status.FAILED,
                await(term.collect(new TerminalPaymentRequest(100, "GBP"))).getStatus());
    }

    @Test
    void cancelAndSignatureAndOneSaleAtATime() {
        ScriptedTransport t = new ScriptedTransport().answer(200, INTENT).answer(200, SESSION);
        DojoTerminal term = new DojoTerminal("tm_1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        term.collect(new TerminalPaymentRequest(100, "GBP"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "GBP"))) instanceof IllegalStateException);
        term.verifySignature(false);
        assertTrue(t.sent.get(2).url.endsWith("/terminal-sessions/ts_1/signature"));
        assertEquals("{\"accepted\":false}", t.sent.get(2).body);
        term.cancel();
        assertEquals("PUT", t.sent.get(3).method);
        assertTrue(t.sent.get(3).url.endsWith("/terminal-sessions/ts_1/cancel"));
        assertNull(t.sent.get(0).headers.get("Authorization"));
    }

    @Test
    void aLostIntentIsAPlainErrorButALostSessionIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().drop().drop().drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "GBP")));
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals(4, t.sent.size());

        ScriptedTransport t2 = new ScriptedTransport().answer(200, INTENT).drop();
        Throwable e2 = failure(immediate(t2).collect(new TerminalPaymentRequest(100, "GBP")));
        assertTrue(e2 instanceof TerminalOutcomeUnknownException, String.valueOf(e2));
        assertEquals("pi_1", ((TerminalOutcomeUnknownException) e2).getTransactionId());
        assertEquals(2, t2.sent.size(), "a session start is never repeated");
    }

    @Test
    void aRefusedSessionIsAPlainErrorAndASilentOneIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(200, INTENT)
                .answer(400, "{\"message\":\"Terminal busy\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "GBP")));
        assertEquals("Terminal busy", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);

        ScriptedTransport t2 = new ScriptedTransport().answer(200, INTENT).answer(200, SESSION);
        DojoTerminal term = immediate(t2);
        term.setMaxWait(-1);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "GBP")))
                instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void preAuthorizationCaptureReversalRefund() {
        ScriptedTransport t = new ScriptedTransport().answer(200, INTENT).answer(200, SESSION)
                .answer(200, status("Authorized"))
                .answer(200, "{\"id\":\"pi_1\",\"status\":\"Authorized\",\"amount\":{\"value\":500,"
                        + "\"currencyCode\":\"GBP\"}}")
                .answer(200, "{\"message\":\"ok\",\"captureId\":\"c_1\"}")
                .answer(200, "{}")
                .drop().answer(200, "{}");
        DojoTerminal term = immediate(t);
        TerminalResult auth = await(term.collect(new TerminalPaymentRequest(500, "GBP").setPreAuthorization(true)));
        assertTrue(auth.isApproved());
        assertEquals(500, auth.getApprovedAmount());
        assertTrue(t.sent.get(0).body.contains("\"captureMode\":\"Manual\""));
        assertTrue(await(term.capture("pi_1", 400, "GBP")).isApproved());
        assertTrue(t.sent.get(4).url.endsWith("/payment-intents/pi_1/captures"));
        assertEquals("{\"amount\":400}", t.sent.get(4).body);
        assertTrue(await(term.reverse("pi_1")).isApproved());
        assertTrue(t.sent.get(5).url.endsWith("/payment-intents/pi_1/reversal"));
        TerminalResult rf = await(term.refund(new TerminalRefundRequest(200, "GBP").setOriginalTransactionId("pi_1")));
        assertTrue(rf.isApproved());
        assertEquals(200, rf.getApprovedAmount());
        String key = t.sent.get(6).headers.get("IdempotencyKey");
        assertNotNull(key);
        assertEquals(key, t.sent.get(7).headers.get("IdempotencyKey"), "a lost refund is repeated with its key");
        assertTrue(failure(term.refund(new TerminalRefundRequest(200, "GBP")))
                instanceof UnsupportedOperationException);
    }

    @Test
    void aLostCaptureIsUnknownAndNeverRepeated() {
        ScriptedTransport t = new ScriptedTransport().drop();
        Throwable e = failure(immediate(t).capture("pi_1", 100, "GBP"));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals(1, t.sent.size());
    }

    @Test
    void lookupAndFactory() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        DojoTerminal term = immediate(t);
        assertEquals("pi_1", await(term.lookup("pi_1")).getTransactionId());
        assertFalse(term.supports(TerminalOperation.TIPPING));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "GBP").setCashbackAmount(10)))
                instanceof UnsupportedOperationException);
        DojoTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("dojo", new TerminalSettings().set("terminalId", "tm_1")
                .set("softwareHouseId", "softwareHouse1").set("resellerId", "reseller1"));
        assertTrue(p instanceof DojoTerminal);
        assertTrue(p.supports(TerminalOperation.CAPTURE));
    }
}
