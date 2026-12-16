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
package com.codename1.payment.terminal.clover;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloverTerminalTest extends UITestBase {
    private static final String PAID = "{\"payment\":{\"id\":\"PAY0123456789\",\"result\":\"SUCCESS\","
            + "\"amount\":1000,\"tipAmount\":100,\"externalPaymentId\":\"order7\","
            + "\"cardTransaction\":{\"last4\":\"1111\",\"cardType\":\"VISA\",\"entryType\":\"EMV_CONTACTLESS\","
            + "\"authCode\":\"A1\",\"type\":\"AUTH\"}}}";

    private static CloverTerminal terminal(ScriptedTransport t) {
        CloverTerminal term = new CloverTerminal("dev1", "till1", "tok");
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
    void approvedSaleReadsTheCard() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        TerminalResult r = await(terminal(t).collect(new TerminalPaymentRequest(1000, "USD")
                .setReference("order7").setTipAmount(100)));
        assertTrue(r.isApproved());
        assertEquals("PAY0123456789", r.getTransactionId());
        assertEquals(1100, r.getApprovedAmount());
        assertEquals(100, r.getTipAmount());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals(CardReceipt.EntryMode.CONTACTLESS, r.getReceipt().getEntryMode());
        assertEquals("A1", r.getReceipt().getAuthorizationCode());
        ScriptedTransport.Sent s = t.sent.get(0);
        assertTrue(s.url.endsWith("/connect/v1/payments"), s.url);
        assertTrue(s.body.contains("\"externalPaymentId\":\"order7\""), s.body);
        assertTrue(s.body.contains("\"final\":true") && s.body.contains("\"tipAmount\":100"), s.body);
        assertEquals("dev1", s.headers.get("X-Clover-Device-Id"));
        assertEquals("till1", s.headers.get("X-POS-Id"));
        assertEquals("Bearer tok", s.headers.get("Authorization"));
        assertTrue(s.headers.get("Idempotency-Key").length() >= 13);
        assertNotNull(s.headers.get("User-Agent"));
    }

    @Test
    void declinedAndCanceled() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"payment\":{\"id\":\"PAY1\",\"result\":\"FAIL\",\"amount\":100}}")
                .answer(209, "");
        CloverTerminal term = terminal(t);
        assertEquals(TerminalResult.Status.DECLINED,
                await(term.collect(new TerminalPaymentRequest(100, "USD"))).getStatus());
        assertEquals(TerminalResult.Status.CANCELED,
                await(term.collect(new TerminalPaymentRequest(100, "USD"))).getStatus());
        assertFalse(term.supports(TerminalOperation.TIPPING));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "USD").setAskForTip(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void cancelWhileTheDeviceHoldsThePayment() {
        CloverTerminal term = new CloverTerminal("dev1", "till1", null);
        RecordingTransport t = new RecordingTransport();
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "USD"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "USD"))) instanceof IllegalStateException);
        term.cancel();
        assertTrue(t.urls.get(1).endsWith("/v1/device/cancel"));
        assertNull(t.headers.get(0).get("Authorization"));
        t.pending.onResponse(209, "");
        assertEquals(TerminalResult.Status.CANCELED, await(r).getStatus());
    }

    @Test
    void aRefusalBeforeTheDeviceStartedIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(503, "{\"message\":\"Device busy\",\"type\":\"BUSY\"}");
        Throwable e = failure(terminal(t).collect(new TerminalPaymentRequest(100, "USD")));
        assertEquals("Device busy", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);
        assertEquals(1, t.sent.size());
    }

    @Test
    void aLostSaleIsRecoveredByItsExternalId() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(200, PAID);
        TerminalResult r = await(terminal(t).collect(new TerminalPaymentRequest(1000, "USD")
                .setReference("order7")));
        assertTrue(r.isApproved());
        assertTrue(t.sent.get(1).url.endsWith("/v1/payments/external/order7"), t.sent.get(1).url);
        assertEquals("GET", t.sent.get(1).method);
    }

    @Test
    void anIndeterminateSaleThatCannotBeFoundIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(500, "{\"message\":\"oops\"}").answer(500, "{}");
        Throwable e = failure(terminal(t).collect(new TerminalPaymentRequest(100, "USD").setReference("order8")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("order8", ((TerminalOutcomeUnknownException) e).getTransactionId());
        assertEquals(2, t.sent.size(), "the payment itself is never repeated");
    }

    @Test
    void preAuthCaptureVoidRefund() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"payment\":{\"id\":\"PAY1\",\"result\":\"AUTH\",\"amount\":500}}")
                .answer(200, "{\"paymentId\":\"PAY1\",\"amount\":450,\"tipAmount\":0}")
                .answer(200, "{\"paymentId\":\"PAY2\",\"voidStatus\":\"SENT_TO_SERVER\"}")
                .answer(200, "{\"paymentId\":\"PAY1\",\"refund\":{\"id\":\"REF1\",\"amount\":200}}")
                .answer(504, "")
                .answer(400, "{\"message\":\"bad\"}");
        CloverTerminal term = terminal(t);
        assertTrue(await(term.collect(new TerminalPaymentRequest(500, "USD").setPreAuthorization(true)))
                .isApproved());
        assertTrue(t.sent.get(0).body.contains("\"capture\":false"));
        TerminalResult cap = await(term.capture("PAY1", 450, "USD"));
        assertTrue(cap.isApproved());
        assertEquals(450, cap.getApprovedAmount());
        assertTrue(t.sent.get(1).url.endsWith("/v1/payments/PAY1/capture"));
        assertTrue(await(term.reverse("PAY2")).isApproved());
        assertTrue(t.sent.get(2).body.contains("voidReason"));
        TerminalResult rf = await(term.refund(new TerminalRefundRequest(200, "USD")
                .setOriginalTransactionId("PAY1")));
        assertEquals("REF1", rf.getTransactionId());
        assertEquals(200, rf.getApprovedAmount());
        assertTrue(t.sent.get(3).url.endsWith("/v1/payments/PAY1/refunds"));
        assertTrue(failure(term.refund(new TerminalRefundRequest(200, "USD").setOriginalTransactionId("PAY1")))
                instanceof TerminalOutcomeUnknownException);
        assertEquals(TerminalResult.Status.FAILED, await(term.capture("PAY1", 1, "USD")).getStatus());
        assertTrue(failure(term.refund(new TerminalRefundRequest(200, "USD")))
                instanceof UnsupportedOperationException);
    }

    @Test
    void lookupByExternalId() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        assertEquals("PAY0123456789", await(terminal(t).lookup("order7")).getTransactionId());
    }

    @Test
    void factoryFromSettings() {
        CloverTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("clover", new TerminalSettings().set("deviceId", "dev1")
                .set("posId", "till1").set("apiBase", "https://10.0.0.5:12346/connect"));
        assertTrue(p instanceof CloverTerminal);
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        ((CloverTerminal) p).setTransport(t);
        p.lookup("x");
        assertTrue(t.sent.get(0).url.startsWith("https://10.0.0.5:12346/connect/v1/"));
    }

    private static final class RecordingTransport implements TerminalTransport {
        final List<String> urls = new ArrayList<String>();
        final List<Map<String, String>> headers = new ArrayList<Map<String, String>>();
        Callback pending;

        @Override
        public void send(String method, String url, Map<String, String> h, String contentType,
                String body, Callback callback) {
            urls.add(url);
            headers.add(h);
            if (pending == null) {
                pending = callback;
            }
        }
    }

    @Test
    void aRefundAnswerWithoutARefundIsUnknown() {
        assertNull(CloverTerminal.answer(CloverTerminal.Kind.REFUND, new java.util.HashMap<String, Object>(), "P1"));
    }
}
