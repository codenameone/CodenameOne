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

class VivaTerminalTest extends UITestBase {
    private static final String APPROVED = "{\"sessionId\":\"s1\",\"amount\":1250,\"currencyCode\":\"978\","
            + "\"tipAmount\":50,\"success\":true,\"eventId\":0,\"cardType\":\"Debit Mastercard \","
            + "\"authorizationId\":\"266207\",\"applicationLabel\":\"VISA Debit\",\"aid\":\"A0000000031010\","
            + "\"primaryAccountNumberMasked\":\"479275XXXXXX9999\",\"tid\":\"16031291\","
            + "\"message\":\"Transaction successful\"}";

    private static VivaTerminal immediate(ScriptedTransport t) {
        VivaTerminal term = new VivaTerminal("16000010", "till-1", "tok") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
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
    void saleIsPolledToSuccess() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "").answer(202, "{}").answer(200, APPROVED);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1250, "EUR")
                .setReference("order-7").setTipAmount(50)));
        assertTrue(r.isApproved());
        assertEquals("s1", r.getTransactionId());
        assertEquals(1250, r.getApprovedAmount());
        assertEquals("EUR", r.getCurrency());
        assertEquals(50, r.getTipAmount());
        assertEquals("479275XXXXXX9999", r.getReceipt().getMaskedPan());
        assertEquals("266207", r.getReceipt().getAuthorizationCode());
        assertEquals("Debit Mastercard", r.getReceipt().getBrand());
        String body = t.sent.get(0).body;
        assertTrue(t.sent.get(0).url.endsWith("/ecr/v1/transactions:sale"));
        assertTrue(body.contains("\"currencyCode\":\"978\"") && body.contains("\"amount\":1250")
                && body.contains("\"tipAmount\":50") && body.contains("\"terminalId\":\"16000010\"")
                && body.contains("\"cashRegisterId\":\"till-1\"")
                && body.contains("\"merchantReference\":\"order-7\""), body);
        assertEquals("Bearer tok", t.sent.get(0).headers.get("Authorization"));
        assertTrue(t.sent.get(1).url.contains("/ecr/v1/sessions/"));
    }

    @Test
    void anUnsuccessfulSessionIsDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "")
                .answer(200, "{\"sessionId\":\"s1\",\"success\":false,\"message\":\"Declined\"}");
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("Declined", r.getMessage());
    }

    @Test
    void cancelAbortsTheSession() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "").answer(200, "")
                .answer(200, "{\"sessionId\":\"s1\",\"success\":false,\"abortSuccess\":true}");
        Runnable[] pending = new Runnable[1];
        VivaTerminal term = new VivaTerminal("16000010", "till-1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                pending[0] = task;
            }
        };
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "EUR"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "EUR"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals("DELETE", t.sent.get(1).method);
        assertTrue(t.sent.get(1).url.endsWith("?cashRegisterId=till-1"), t.sent.get(1).url);
        assertNull(t.sent.get(0).headers.get("Authorization"));
        assertFalse(r.isDone(), "the session read, not the abort, decides");
        pending[0].run();
        assertEquals(TerminalResult.Status.CANCELED, await(r).getStatus());
    }

    @Test
    void aRefusedCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(400, "{\"Message\":\"Bad Request.\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("Bad Request.", e.getMessage());
    }

    @Test
    void aLostCreateIsRetriedWithTheSameSession() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(409, "{}").answer(200, APPROVED);
        assertTrue(await(immediate(t).collect(new TerminalPaymentRequest(1250, "EUR"))).isApproved());
        assertEquals(t.sent.get(0).body, t.sent.get(1).body);
    }

    @Test
    void aCreateLostForGoodIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(503, "{}").drop().drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertNotNull(((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void aSessionThatNeverFinishesIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "");
        VivaTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }

    @Test
    void refundsCapturesAndLookups() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "").answer(200, APPROVED)
                .answer(200, "").answer(200, APPROVED)
                .answer(200, "").answer(200, APPROVED)
                .answer(200, APPROVED);
        VivaTerminal term = immediate(t);
        assertTrue(await(term.refund(new TerminalRefundRequest(500, "EUR").setOriginalTransactionId("p1")))
                .isApproved());
        assertTrue(t.sent.get(0).url.endsWith("/ecr/v1/transactions:refund"));
        assertTrue(t.sent.get(0).body.contains("\"parentSessionId\":\"p1\""));
        assertTrue(await(term.refund(new TerminalRefundRequest(500, "EUR"))).isApproved());
        assertTrue(t.sent.get(2).url.endsWith("/ecr/v1/transactions:unreferenced-refund"));
        assertTrue(await(term.capture("p1", 900, "EUR")).isApproved());
        assertTrue(t.sent.get(4).url.endsWith("/ecr/v1/transactions:preauth-completion"));
        assertEquals("s1", await(term.lookup("s1")).getTransactionId());
        assertTrue(t.sent.get(6).url.endsWith("/ecr/v1/sessions/s1"));
        assertFalse(term.supports(TerminalOperation.TIPPING));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "EUR").setAskForTip(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void preAuthorizationSetsTheFlag() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "").answer(200, APPROVED);
        await(immediate(t).collect(new TerminalPaymentRequest(100, "GBP").setPreAuthorization(true)));
        assertTrue(t.sent.get(0).body.contains("\"preauth\":true") && t.sent.get(0).body.contains("\"826\""));
        assertTrue(VivaTerminal.newSessionId().matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"));
    }

    @Test
    void factoryReadsSettings() {
        VivaTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("viva", new TerminalSettings()
                .set("terminalId", "16000010").set("cashRegisterId", "till-1")
                .set("apiBase", "https://demo-api.vivapayments.com"));
        assertTrue(p instanceof VivaTerminal);
        assertThrows(RuntimeException.class, () -> TerminalRegistry.create("viva",
                new TerminalSettings().set("terminalId", "1")));
    }

    @Test
    void aSessionWithoutAVerdictIsNotADecline() {
        assertFalse(VivaTerminal.isFinished(new java.util.HashMap<String, Object>()));
        java.util.Map<String, Object> m = new java.util.HashMap<String, Object>();
        m.put("success", "false");
        assertTrue(VivaTerminal.isFinished(m));
    }
}
