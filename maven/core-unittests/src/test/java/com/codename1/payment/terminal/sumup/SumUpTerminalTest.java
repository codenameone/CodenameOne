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
package com.codename1.payment.terminal.sumup;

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

class SumUpTerminalTest extends UITestBase {
    private static final String CREATED = "{\"data\":{\"checkout_id\":\"ck_1\",\"client_transaction_id\":\"ct_1\"}}";
    private static final String TXN = "{\"id\":\"tx_1\",\"status\":\"SUCCESSFUL\",\"amount\":11.0,\"currency\":\"EUR\","
            + "\"tip_amount\":1.0,\"entry_mode\":\"contactless\",\"verification_method\":\"online PIN\","
            + "\"auth_code\":\"A1\",\"card\":{\"type\":\"VISA\",\"last_4_digits\":\"1111\"}}";

    private static SumUpTerminal immediate(ScriptedTransport t) {
        SumUpTerminal term = new SumUpTerminal("M1", "rdr_1", "key") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setTransport(t);
        return term;
    }

    private static String status(String s) {
        return "{\"data\":{\"status\":\"" + s + "\",\"payment_failure_reason\":\"why\"}}";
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
    void saleApprovedReadsTheTransaction() {
        ScriptedTransport t = new ScriptedTransport().answer(201, CREATED).answer(200, status("pending"))
                .answer(200, status("successful")).answer(200, TXN);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1000, "eur")
                .setReference("o-1").setAskForTip(true)));
        assertTrue(r.isApproved());
        assertEquals("tx_1", r.getTransactionId());
        assertEquals(1100, r.getApprovedAmount());
        assertEquals(100, r.getTipAmount());
        assertEquals("o-1", r.getReference());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals(CardReceipt.EntryMode.CONTACTLESS, r.getReceipt().getEntryMode());
        assertEquals(CardReceipt.Verification.PIN, r.getReceipt().getVerification());
        String create = t.sent.get(0).body;
        assertTrue(t.sent.get(0).url.endsWith("/v0.1/merchants/M1/readers/rdr_1/checkout"));
        assertTrue(create.contains("\"currency\":\"EUR\""), create);
        assertTrue(create.contains("\"value\":1000"));
        assertTrue(create.contains("\"tip_rates\":["));
        assertEquals("Bearer key", t.sent.get(0).headers.get("Authorization"));
        assertTrue(t.sent.get(1).url.endsWith("/readers/rdr_1/checkout/ck_1"));
        assertTrue(t.sent.get(3).url.contains("client_transaction_id=ct_1"));
    }

    @Test
    void failedIsDeclinedAndTerminatedIsCanceled() {
        ScriptedTransport t = new ScriptedTransport().answer(201, CREATED).answer(200, status("failed"));
        SumUpTerminal term = immediate(t);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("why", r.getMessage());

        ScriptedTransport t2 = new ScriptedTransport().answer(201, CREATED);
        SumUpTerminal never = new SumUpTerminal("M1", "rdr_1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // polls driven by hand
            }
        };
        never.setTransport(t2);
        AsyncResource<TerminalResult> sale = never.collect(new TerminalPaymentRequest(100, "EUR"));
        assertTrue(failure(never.collect(new TerminalPaymentRequest(100, "EUR"))) instanceof IllegalStateException);
        never.cancel();
        assertTrue(t2.sent.get(1).url.endsWith("/readers/rdr_1/terminate"));
        assertNull(t2.sent.get(0).headers.get("Authorization"));
        never.onTransactionUpdated("{\"event_type\":\"solo.transaction.updated\",\"payload\":"
                + "{\"client_transaction_id\":\"ct_1\",\"status\":\"failed\"}}");
        assertEquals(TerminalResult.Status.CANCELED, await(sale).getStatus());
    }

    @Test
    void webhookSettlesAnApprovedSale() {
        ScriptedTransport t = new ScriptedTransport().answer(201, CREATED).answer(200, TXN);
        SumUpTerminal term = new SumUpTerminal("M1", "rdr_1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // the webhook settles it
            }
        };
        term.setTransport(t);
        AsyncResource<TerminalResult> sale = term.collect(new TerminalPaymentRequest(1000, "EUR"));
        term.onTransactionUpdated("{\"payload\":{\"client_transaction_id\":\"other\",\"status\":\"failed\"}}");
        assertFalse(sale.isDone(), "another transaction's event is ignored");
        term.onTransactionUpdated("{\"payload\":{\"client_transaction_id\":\"ct_1\",\"status\":\"successful\"}}");
        assertTrue(await(sale).isApproved());
    }

    @Test
    void aRefusedCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(422, "{\"errors\":{\"detail\":\"Reader offline\",\"type\":\"x\"}}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals("Reader offline", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void aLostCreateIsUnknownAndNeverRepeated() {
        ScriptedTransport t = new ScriptedTransport().drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals(1, t.sent.size());
        ScriptedTransport t2 = new ScriptedTransport().answer(502, "");
        assertTrue(failure(immediate(t2).collect(new TerminalPaymentRequest(100, "EUR")))
                instanceof TerminalOutcomeUnknownException);
        assertEquals(1, t2.sent.size());
    }

    @Test
    void anUnreachableCheckoutAfterAcceptanceIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(201, CREATED);
        SumUpTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("ct_1", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void refundLookupAndUnsupported() {
        ScriptedTransport t = new ScriptedTransport().answer(201, "{}").drop().answer(200, TXN);
        SumUpTerminal term = immediate(t);
        TerminalResult rf = await(term.refund(new TerminalRefundRequest(200, "EUR").setOriginalTransactionId("tx_1")));
        assertTrue(rf.isApproved());
        assertEquals(200, rf.getApprovedAmount());
        assertTrue(t.sent.get(0).url.endsWith("/v1.0/merchants/M1/payments/tx_1/refunds"));
        assertEquals("{\"amount\":200}", t.sent.get(0).body);
        TerminalResult found = await(term.lookup("tx_1"));
        assertEquals(1100, found.getApprovedAmount());
        assertTrue(t.sent.get(2).url.endsWith("/transactions?id=tx_1"));
        assertTrue(failure(term.refund(new TerminalRefundRequest(200, "EUR")))
                instanceof UnsupportedOperationException);
        assertFalse(term.supports(TerminalOperation.PRE_AUTHORIZATION));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "EUR").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void aLostRefundIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop();
        Throwable e = failure(immediate(t).refund(new TerminalRefundRequest(200, "EUR")
                .setOriginalTransactionId("tx_1")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals(1, t.sent.size());
    }

    @Test
    void readerStatusAndFactory() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "{\"data\":{\"status\":\"ONLINE\"}}");
        SumUpTerminal term = immediate(t);
        assertEquals("ONLINE", term.getReaderStatus().get().get("status"));
        assertTrue(t.sent.get(0).url.endsWith("/readers/rdr_1/status"));
        SumUpTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("sumup", new TerminalSettings()
                .set("merchantCode", "M1").set("readerId", "rdr_1").set("apiBase", "https://pos.example.com"));
        assertTrue(p instanceof SumUpTerminal);
        assertTrue(p.supports(TerminalOperation.REFUND));
    }
}
