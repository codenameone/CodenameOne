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

class MonerisTerminalTest extends UITestBase {
    private static final String ACCEPTED = "{\"receipt\":{\"apiVersion\":\"3.0\",\"statusCode\":\"5201\","
            + "\"status\":\"Request accepted\",\"data\":{\"response\":[{\"statusCode\":\"5201\","
            + "\"cloudTicket\":\"t1\",\"completed\":\"false\","
            + "\"receiptUrl\":\"https://cloudreceiptct.moneris.com/receipt/123\"}]}}}";

    private static String done(String code, String action) {
        return "{\"receipt\":{\"apiVersion\":\"3.0\",\"statusCode\":\"" + code + "\",\"status\":\"S\","
                + "\"data\":{\"response\":[{\"orderId\":\"order-7\",\"transactionId\":\"660\","
                + "\"statusCode\":\"" + code + "\",\"status\":\"Status " + code + "\",\"completed\":\"true\","
                + "\"approvedAmount\":\"1250\",\"tipAmount\":\"50\",\"cardType\":\"V\",\"authCode\":\"A1B2\","
                + "\"maskedPan\":\"************4242\",\"action\":\"" + action + "\",\"receipt\":\"L1\\nL2\","
                + "\"terminalId\":\"E1023456\"}]}}}";
    }

    private static MonerisTerminal immediate(ScriptedTransport t) {
        MonerisTerminal term = new MonerisTerminal("store5", "E1023456", "IST1", "tok") {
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
    void saleIsPolledToApproval() {
        ScriptedTransport t = new ScriptedTransport().answer(200, ACCEPTED)
                .answer(200, ACCEPTED).answer(200, done("5207", "purchase"));
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1250, "CAD")
                .setReference("order-7").setTipAmount(50)));
        assertTrue(r.isApproved());
        assertEquals("order-7:660", r.getTransactionId());
        assertEquals(1250, r.getApprovedAmount());
        assertEquals(50, r.getTipAmount());
        assertEquals("A1B2", r.getReceipt().getAuthorizationCode());
        assertEquals("************4242", r.getReceipt().getMaskedPan());
        assertArrayEquals(new String[] {"L1", "L2"}, r.getReceipt().getCustomerReceipt());
        String body = t.sent.get(0).body;
        assertEquals("POST", t.sent.get(0).method);
        assertTrue(body.contains("\"action\":\"purchase\"") && body.contains("\"totalAmount\":\"1250\"")
                && body.contains("\"tipAmount\":\"50\"") && body.contains("\"orderId\":\"order-7\"")
                && body.contains("\"storeId\":\"store5\"") && body.contains("\"apiToken\":\"tok\"")
                && body.contains("\"istConfigCode\":\"IST1\"") && body.contains("\"polling\":\"true\"")
                && body.contains("\"terminalId\":\"E1023456\""), body);
        assertTrue(body.matches(".*\"dataTimestamp\":\"\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\".*"), body);
        assertEquals("GET", t.sent.get(1).method);
        assertEquals("https://cloudreceiptct.moneris.com/receipt/123", t.sent.get(1).url);
    }

    @Test
    void declinedAndCancelledOnTheTerminal() {
        ScriptedTransport t = new ScriptedTransport().answer(200, ACCEPTED).answer(200, done("5450", "purchase"))
                .answer(200, ACCEPTED).answer(200, done("5451", "purchase"));
        MonerisTerminal term = immediate(t);
        assertEquals(TerminalResult.Status.DECLINED,
                await(term.collect(new TerminalPaymentRequest(100, "CAD"))).getStatus());
        term.cancel();
        assertEquals(TerminalResult.Status.CANCELED,
                await(term.collect(new TerminalPaymentRequest(100, "CAD"))).getStatus());
        assertEquals(4, t.sent.size(), "cancel sends nothing through the cloud");
    }

    @Test
    void aRefusedRequestIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "{\"receipt\":{\"statusCode\":\"5461\","
                + "\"status\":\"Terminal busy\",\"data\":{\"response\":[{\"statusCode\":\"5461\","
                + "\"status\":\"Pinpad is Currently Performing Another Transaction\",\"completed\":\"false\"}]}}}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "CAD")));
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("Pinpad is Currently Performing Another Transaction", e.getMessage());
    }

    @Test
    void aLostRequestIsRetriedWithTheSameKeyThenUnknown() {
        ScriptedTransport ok = new ScriptedTransport().drop().answer(200, ACCEPTED)
                .answer(200, done("5207", "purchase"));
        assertTrue(await(immediate(ok).collect(new TerminalPaymentRequest(1250, "CAD"))).isApproved());
        assertEquals(ok.sent.get(0).body, ok.sent.get(1).body);

        ScriptedTransport lost = new ScriptedTransport().drop().answer(503, "{}").drop().drop();
        Throwable e = failure(immediate(lost).collect(new TerminalPaymentRequest(100, "CAD")
                .setReference("order-9")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("order-9", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void anUnfinishedOrAmbiguousTransactionIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(200, ACCEPTED);
        MonerisTerminal term = immediate(t);
        term.setMaxWait(-1);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "CAD")))
                instanceof TerminalOutcomeUnknownException);
        ScriptedTransport ambiguous = new ScriptedTransport().answer(200, ACCEPTED)
                .answer(200, done("5453", "purchase"));
        assertTrue(failure(immediate(ambiguous).collect(new TerminalPaymentRequest(100, "CAD")))
                instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void voidCompletionPreAuthAndRefund() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, ACCEPTED).answer(200, done("5207", "preAuthorization"))
                .answer(200, ACCEPTED).answer(200, done("5207", "completion"))
                .answer(200, ACCEPTED).answer(200, done("5207", "void"))
                .answer(200, ACCEPTED).answer(200, done("5207", "independentRefund"));
        MonerisTerminal term = immediate(t);
        TerminalResult pre = await(term.collect(new TerminalPaymentRequest(1250, "CAD")
                .setPreAuthorization(true)));
        assertTrue(t.sent.get(0).body.contains("\"action\":\"preAuthorization\""));
        assertTrue(await(term.capture(pre.getTransactionId(), 900, "CAD")).isApproved());
        String completion = t.sent.get(2).body;
        assertTrue(completion.contains("\"action\":\"completion\"") && completion.contains("\"orderId\":\"order-7\"")
                && completion.contains("\"transactionId\":\"660\"") && completion.contains("\"totalAmount\":\"900\""),
                completion);
        assertTrue(await(term.reverse("order-7:660")).isApproved());
        assertTrue(t.sent.get(4).body.contains("\"action\":\"void\""));
        assertTrue(await(term.refund(new TerminalRefundRequest(500, "CAD"))).isApproved());
        assertTrue(t.sent.get(6).body.contains("\"action\":\"independentRefund\""));
        assertTrue(failure(term.refund(new TerminalRefundRequest(500, "CAD").setOriginalTransactionId("x:1")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.reverse("no-separator")) instanceof IllegalArgumentException);
        assertFalse(term.supports(TerminalOperation.LOOKUP));
        assertFalse(term.supports(TerminalOperation.REFUND));
        assertTrue(failure(term.lookup("order-7")) instanceof UnsupportedOperationException);
    }

    @Test
    void factoryReadsSettings() {
        MonerisTerminal.register();
        ScriptedTransport t = new ScriptedTransport().answer(400, "{}");
        PaymentTerminal p = TerminalRegistry.create("moneris", new TerminalSettings()
                .set("storeId", "store5").set("terminalId", "E1").set("istConfigCode", "IST1")
                .set("apiBase", "https://proxy.example.com/moneris"));
        assertTrue(p instanceof MonerisTerminal);
        ((MonerisTerminal) p).setTransport(t);
        p.collect(new TerminalPaymentRequest(100, "CAD"));
        assertEquals("https://proxy.example.com/moneris", t.sent.get(0).url);
        assertFalse(t.sent.get(0).body.contains("apiToken"), "the proxy adds the token");
        assertThrows(RuntimeException.class, () -> TerminalRegistry.create("moneris",
                new TerminalSettings().set("storeId", "1")));
    }

    @Test
    void aRefusedRetryIsUnknownNotAFailure() {
        // The first attempt's answer was lost and it may be running on the PIN pad.
        ScriptedTransport t = new ScriptedTransport().drop()
                .answer(200, "{\"receipt\":{\"statusCode\":\"5310\",\"status\":\"Terminal busy\"}}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "CAD")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }
}
