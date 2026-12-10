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
package com.codename1.payment.terminal.intent;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.pos.FakePosBridge;
import com.codename1.ui.DisplayTest;
import com.codename1.util.AsyncResource;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IntentPaymentTerminalTest extends UITestBase {
    private static Map<String, String> extras(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Throwable failure(AsyncResource<?> r) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    private static AsyncResource<TerminalResult> answer(FakePosBridge b, IntentPaymentTerminal t,
            int code, Map<String, String> result) {
        AsyncResource<TerminalResult> r = t.collect(new TerminalPaymentRequest(1250, "EUR").setReference("o-7"));
        b.intentCallback.onStarted();
        b.intentCallback.onResult(code, result);
        DisplayTest.flushEdt();
        return r;
    }

    @Test
    void saleSendsTheConfiguredExtrasAndReadsApproval() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "com.pay.SALE", "com.pay");
        AsyncResource<TerminalResult> r = answer(b, t, -1,
                extras("result", "approved", "transactionId", "tx9"));
        assertEquals("com.pay.SALE", b.launchedAction);
        assertEquals("com.pay", b.launchedPackage);
        assertEquals(Long.valueOf(1250), b.launchedExtras.get("amount"));
        assertEquals("EUR", b.launchedExtras.get("currency"));
        assertEquals("o-7", b.launchedExtras.get("reference"));
        TerminalResult res = r.get();
        assertTrue(res.isApproved());
        assertEquals("tx9", res.getTransactionId());
        assertEquals(1250, res.getApprovedAmount());
    }

    @Test
    void declinedAndCanceledValuesMap() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "a", null);
        t.setDeclinedValues("DECLINED, REFUSED");
        assertEquals(TerminalResult.Status.DECLINED,
                answer(b, t, -1, extras("result", "refused")).get().getStatus());
        assertEquals(TerminalResult.Status.CANCELED,
                answer(b, t, 0, extras("result", "CANCELED")).get().getStatus());
    }

    @Test
    void canceledWithoutAResultIsUnknown() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "a", null);
        Throwable e = failure(answer(b, t, IntentPaymentTerminal.RESULT_CANCELED, extras()));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void anUnrecognizedOutcomeIsUnknownWithTheId() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "a", null);
        Throwable e = failure(answer(b, t, -1, extras("result", "PENDING", "transactionId", "tx1")));
        assertEquals("tx1", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void aLaunchFailureIsFailed() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "a", null);
        AsyncResource<TerminalResult> r = t.collect(new TerminalPaymentRequest(100, "USD"));
        b.intentCallback.onError("no app");
        DisplayTest.flushEdt();
        assertEquals(TerminalResult.Status.FAILED, r.get().getStatus());
        // the terminal is free again
        t.collect(new TerminalPaymentRequest(100, "USD"));
        assertNotNull(b.intentCallback);
    }

    @Test
    void oneSaleAtATimeAndOnlySales() {
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal t = new IntentPaymentTerminal(b, "a", null);
        assertTrue(t.supports(TerminalOperation.SALE));
        assertFalse(t.supports(TerminalOperation.REFUND));
        t.collect(new TerminalPaymentRequest(100, "USD"));
        failure(t.collect(new TerminalPaymentRequest(100, "USD")));
        failure(new IntentPaymentTerminal(null, "a", null).collect(new TerminalPaymentRequest(1, "USD")));
    }

    @Test
    void factoryReadsTheSettings() {
        IntentPaymentTerminal.register();
        PaymentTerminal pt = TerminalRegistry.create("intent", new TerminalSettings()
                .set("action", "x.SALE").set("package", "x").set("amountKey", "AMT")
                .set("amountAsString", "true").set("resultKey", "STATUS"));
        assertTrue(pt instanceof IntentPaymentTerminal);
        IntentPaymentTerminal t = (IntentPaymentTerminal) pt;
        assertTrue(t.supports(TerminalOperation.SALE));
        FakePosBridge b = new FakePosBridge();
        IntentPaymentTerminal copy = new IntentPaymentTerminal(b, "x.SALE", "x");
        copy.configure(new TerminalSettings().set("amountKey", "AMT").set("amountAsString", "true")
                .set("resultKey", "STATUS"));
        TerminalResult res = answer(b, copy, -1, extras("STATUS", "APPROVED")).get();
        assertEquals("1250", b.launchedExtras.get("AMT"));
        assertTrue(res.isApproved());
    }
}
