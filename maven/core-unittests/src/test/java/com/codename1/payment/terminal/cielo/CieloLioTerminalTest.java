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
package com.codename1.payment.terminal.cielo;

import com.codename1.io.Util;
import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CieloLioTerminalTest extends UITestBase {
    private static final String PAID = "{\"createdAt\":\"Jun 8, 2018 3:51:34 PM\",\"id\":\"ord-1\",\"number\":\"order-7\","
            + "\"paidAmount\":1000,\"payments\":[{\"amount\":1000,\"authCode\":\"065958\",\"brand\":\"Visa\","
            + "\"cieloCode\":\"694925\",\"mask\":\"424242-4242\",\"merchantCode\":\"0010000244470001\","
            + "\"paymentFields\":{\"cardLabelApplication\":\"CREDITO DE VISA\",\"statusCode\":\"1\"}}]}";

    /// Captures what the terminal launches and the timeout it arms.
    static final class Lio extends CieloLioTerminal {
        final List<String> launched = new ArrayList<String>();
        Runnable timeout;

        Lio() {
            super("cid", "tok", "order://response");
        }

        @Override
        protected void launch(String url) {
            launched.add(url);
        }

        @Override
        protected void schedule(int delay, Runnable task) {
            timeout = task;
        }

        String request() {
            String b64 = CieloLioTerminal.param(launched.get(launched.size() - 1), "request");
            return new String(Base64.decode(b64.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        }
    }

    private static String callback(String json) {
        return "order://response?response="
                + Util.encodeUrl(Base64.encodeNoNewline(json.getBytes(StandardCharsets.UTF_8))) + "&responsecode=0";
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
    void saleLaunchesTheDeepLinkAndTheCallbackApproves() {
        Lio lio = new Lio();
        lio.setPaymentCode("CREDITO_AVISTA");
        AsyncResource<TerminalResult> r = lio.collect(new TerminalPaymentRequest(1000, "BRL").setReference("order-7"));
        assertFalse(r.isDone());
        String url = lio.launched.get(0);
        assertTrue(url.startsWith("lio://payment?request="), url);
        assertTrue(url.endsWith("&urlCallback=" + Util.encodeUrl("order://response")), url);
        String req = lio.request();
        assertTrue(req.contains("\"accessToken\":\"tok\"") && req.contains("\"clientID\":\"cid\"")
                && req.contains("\"value\":\"1000\"") && req.contains("\"reference\":\"order-7\"")
                && req.contains("\"paymentCode\":\"CREDITO_AVISTA\"") && req.contains("\"items\":[{"), req);
        assertFalse(lio.onCallback("other://thing?response=x"));
        assertTrue(lio.onCallback(callback(PAID)));
        TerminalResult t = await(r);
        assertTrue(t.isApproved());
        assertEquals("ord-1:694925:065958:1000", t.getTransactionId());
        assertEquals(1000, t.getApprovedAmount());
        assertEquals("BRL", t.getCurrency());
        assertEquals("065958", t.getReceipt().getAuthorizationCode());
        assertEquals("Visa", t.getReceipt().getBrand());
        assertEquals("CREDITO DE VISA", t.getReceipt().getApplicationLabel());
        lio.timeout.run();
        assertTrue(t.isApproved(), "a late timeout changes nothing");
        assertFalse(lio.onCallback(callback(PAID)), "nothing pending");
    }

    @Test
    void cancelledAndDeclinedCallbacks() {
        Lio lio = new Lio();
        AsyncResource<TerminalResult> r = lio.collect(new TerminalPaymentRequest(100, "BRL"));
        lio.cancel();
        assertFalse(r.isDone(), "the LIO, not cancel(), decides");
        lio.onCallback(callback("{\"code\":1,\"reason\":\"Cancelado pelo usuario\"}"));
        assertEquals(TerminalResult.Status.CANCELED, await(r).getStatus());
        r = lio.collect(new TerminalPaymentRequest(100, "BRL"));
        lio.onCallback(callback("{\"code\":3,\"reason\":\"Erro no pagamento\"}"));
        assertEquals(TerminalResult.Status.DECLINED, await(r).getStatus());
    }

    @Test
    void aRefusedRequestIsAPlainError() {
        Lio lio = new Lio();
        AsyncResource<TerminalResult> r = lio.collect(new TerminalPaymentRequest(100, "BRL"));
        lio.onCallback(callback("{\"code\":2,\"reason\":\" Parametros invalidos: Json invalido\"}"));
        Throwable e = failure(r);
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertTrue(failure(lio.collect(new TerminalPaymentRequest(100, "USD"))) instanceof IllegalArgumentException);
    }

    @Test
    void noCallbackOrAnUnreadableOneIsUnknown() {
        Lio lio = new Lio();
        AsyncResource<TerminalResult> r = lio.collect(new TerminalPaymentRequest(100, "BRL").setReference("o-9"));
        assertTrue(failure(lio.collect(new TerminalPaymentRequest(100, "BRL"))) instanceof IllegalStateException);
        lio.timeout.run();
        Throwable e = failure(r);
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("o-9", ((TerminalOutcomeUnknownException) e).getTransactionId());
        r = lio.collect(new TerminalPaymentRequest(100, "BRL"));
        assertTrue(lio.onCallback("order://response?responsecode=0&response=!!!"));
        assertTrue(failure(r) instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void reversalUsesTheJoinedId() {
        Lio lio = new Lio();
        AsyncResource<TerminalResult> r = lio.reverse("ord-1:694925:065958:1000");
        assertTrue(lio.launched.get(0).startsWith("lio://payment-reversal?request="));
        String req = lio.request();
        assertTrue(req.contains("\"id\":\"ord-1\"") && req.contains("\"cieloCode\":\"694925\"")
                && req.contains("\"authCode\":\"065958\"") && req.contains("\"value\":1000"), req);
        lio.onCallback(callback(PAID));
        assertTrue(await(r).isApproved());
        assertTrue(failure(lio.reverse("ord-1")) instanceof IllegalArgumentException);
    }

    @Test
    void unsupportedOperations() {
        Lio lio = new Lio();
        assertTrue(lio.supports(TerminalOperation.SALE));
        assertFalse(lio.supports(TerminalOperation.PRE_AUTHORIZATION));
        assertFalse(lio.supports(TerminalOperation.REFUND));
        assertTrue(failure(lio.refund(new TerminalRefundRequest(100, "BRL"))) instanceof UnsupportedOperationException);
        assertTrue(failure(lio.collect(new TerminalPaymentRequest(100, "BRL").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
        assertTrue(lio.launched.isEmpty());
    }

    @Test
    void factoryReadsSettings() {
        CieloLioTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("cielo", new TerminalSettings()
                .set("clientId", "cid").set("accessToken", "tok").set("callbackUrl", "order://response"));
        assertTrue(p instanceof CieloLioTerminal);
        assertThrows(RuntimeException.class, () -> TerminalRegistry.create("cielo",
                new TerminalSettings().set("clientId", "cid")));
    }
}
