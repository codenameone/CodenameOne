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
package com.codename1.payment.terminal.tap;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.util.AsyncResource;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// The facade over a scripted bridge: the token round trip, each status,
/// and that a request is answered once.
class TapToPayTest extends UITestBase {

    /// Asks for a token first, the way the SDK does, then answers by amount.
    static final class Fake implements TapToPayBridge {
        final List<String> calls = new ArrayList<String>();
        boolean supported = true;
        int pendingRequest = -1;
        long pendingAmount;
        String token;
        String tokenError;

        public boolean isDeviceSupported() {
            return supported;
        }

        public void collect(int requestId, String secret, long amount, String currency,
                String locationId, String merchant, boolean simulated) {
            calls.add("collect " + secret + " " + amount + " " + currency + " " + locationId
                    + " " + merchant + " " + simulated);
            pendingRequest = requestId;
            pendingAmount = amount;
            TapToPayCallbacks.fetchConnectionToken(77);
        }

        public void cancel(int requestId) {
            calls.add("cancel " + requestId);
            TapToPayCallbacks.deliverResult(requestId, TapToPayCallbacks.STATUS_CANCELED, null, null);
        }

        public void connectionTokenReady(int tokenRequestId, String token, String error) {
            assertEquals(77, tokenRequestId);
            this.token = token;
            this.tokenError = error;
            if (token == null) {
                TapToPayCallbacks.deliverResult(pendingRequest, TapToPayCallbacks.STATUS_ERROR, null, error);
                return;
            }
            int s = pendingAmount % 100 == 1 ? TapToPayCallbacks.STATUS_DECLINED
                    : pendingAmount % 100 == 2 ? TapToPayCallbacks.STATUS_FAILED
                    : pendingAmount % 100 == 3 ? -1 : TapToPayCallbacks.STATUS_APPROVED;
            if (s >= 0) {
                TapToPayCallbacks.deliverResult(pendingRequest, s, "pi_" + pendingRequest, null);
            }
        }
    }

    private Fake fake;

    private Fake install() {
        fake = new Fake();
        TestCodenameOneImplementation.getInstance().setTapToPayBridge(fake);
        return fake;
    }

    @AfterEach
    void clear() {
        TestCodenameOneImplementation.getInstance().setTapToPayBridge(null);
    }

    private static ConnectionTokenProvider tokens(final String value) {
        return new ConnectionTokenProvider() {
            public AsyncResource<String> fetchConnectionToken() {
                AsyncResource<String> r = new AsyncResource<String>();
                r.complete(value);
                return r;
            }
        };
    }

    private TerminalResult pay(TapToPay tap, long amount) {
        AsyncResource<TerminalResult> r = tap.collect(
                new TerminalPaymentRequest(amount, "USD").setProviderReference("pi_x_secret_y"));
        flushSerialCalls();
        flushSerialCalls();
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    @Test
    void unsupportedWithoutABridge() {
        assertFalse(TapToPay.isSupported());
        AsyncResource<TerminalResult> r = new TapToPay(tokens("t"), "tml_1").collect(
                new TerminalPaymentRequest(100, "USD").setProviderReference("s"));
        assertTrue(r.isDone());
        assertThrows(Exception.class, r::get);
    }

    @Test
    void unsupportedHardwareIsUnsupported() {
        install().supported = false;
        assertFalse(TapToPay.isSupported());
    }

    @Test
    void approvesAfterTheTokenRoundTrip() {
        install();
        assertTrue(TapToPay.isSupported());
        TapToPay tap = new TapToPay(tokens("pst_test_1"), "tml_1");
        tap.setMerchantDisplayName("Bakery");
        tap.setSimulated(true);
        TerminalResult r = pay(tap, 450);
        assertTrue(r.isApproved());
        assertEquals("pst_test_1", fake.token);
        assertEquals("collect pi_x_secret_y 450 USD tml_1 Bakery true", fake.calls.get(0));
        assertNotNull(r.getTransactionId());
    }

    @Test
    void declinedAndFailedReachTheResult() {
        install();
        TapToPay tap = new TapToPay(tokens("t"), "tml_1");
        assertEquals(TerminalResult.Status.DECLINED, pay(tap, 1001).getStatus());
        assertEquals(TerminalResult.Status.FAILED, pay(tap, 1002).getStatus());
        // The previous payments finished, so another may start.
        assertTrue(pay(tap, 1000).isApproved());
    }

    @Test
    void aMissingTokenFailsThePayment() {
        install();
        AsyncResource<TerminalResult> r = new TapToPay(tokens(""), "tml_1").collect(
                new TerminalPaymentRequest(100, "USD").setProviderReference("s"));
        flushSerialCalls();
        flushSerialCalls();
        assertTrue(r.isDone());
        assertThrows(Exception.class, r::get);
        assertNotNull(fake.tokenError);
    }

    @Test
    void theClientSecretIsRequired() {
        install();
        AsyncResource<TerminalResult> r = new TapToPay(tokens("t"), "tml_1").collect(
                new TerminalPaymentRequest(100, "USD"));
        assertTrue(r.isDone());
        assertThrows(Exception.class, r::get);
        assertTrue(fake.calls.isEmpty());
    }

    @Test
    void cancelAndOneAtATime() {
        install();
        TapToPay tap = new TapToPay(tokens("t"), "tml_1");
        // 1003: the fake never answers, so the payment stays in flight.
        AsyncResource<TerminalResult> first = tap.collect(
                new TerminalPaymentRequest(1003, "USD").setProviderReference("s"));
        flushSerialCalls();
        flushSerialCalls();
        assertFalse(first.isDone());
        AsyncResource<TerminalResult> second = tap.collect(
                new TerminalPaymentRequest(100, "USD").setProviderReference("s"));
        assertTrue(second.isDone());
        assertThrows(Exception.class, second::get);
        tap.cancel();
        flushSerialCalls();
        assertTrue(first.isDone());
        assertEquals(TerminalResult.Status.CANCELED, first.get().getStatus());
    }
}
