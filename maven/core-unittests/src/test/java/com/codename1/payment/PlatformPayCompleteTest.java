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
package com.codename1.payment;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.impl.DeviceServices;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.util.SuccessCallback;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlatformPayCompleteTest extends UITestBase {

    static final class PayImpl extends TestCodenameOneImplementation {
        final List<Boolean> completions = new ArrayList<Boolean>();
        String answer = "ok:tok";

        PayImpl() {
            super(true);
        }

        @Override
        public boolean isPlatformPaySupported() {
            return true;
        }

        @Override
        public void requestPlatformPayment(String merchantId, String countryCode, String currencyCode,
                String label, String amount, String networks, SuccessCallback<String> callback) {
            callback.onSucess(answer);
        }

        @Override
        public void completePlatformPayment(boolean success) {
            completions.add(Boolean.valueOf(success));
        }
    }

    static final class Capture implements SuccessCallback<PlatformPay.Result> {
        final List<PlatformPay.Result> results = new ArrayList<PlatformPay.Result>();

        public void onSucess(PlatformPay.Result r) {
            results.add(r);
        }
    }

    @Test
    void completeReachesThePortOnceAndOnlyForASuccess() {
        CodenameOneImplementation old = DeviceServices.get();
        PayImpl impl = new PayImpl();
        DeviceServices.setImplementation(impl);
        try {
            Capture cap = new Capture();
            PlatformPay.requestPayment(new PlatformPay.Request("x", "1.00", "USD", "US"), cap);
            flushSerialCalls();
            assertEquals(1, cap.results.size());
            PlatformPay.Result r = cap.results.get(0);
            assertEquals(PlatformPay.Result.SUCCESS, r.getStatus());
            r.complete(false);
            r.complete(true);
            assertEquals(1, impl.completions.size());
            assertFalse(impl.completions.get(0).booleanValue());

            impl.answer = "cancel";
            PlatformPay.requestPayment(new PlatformPay.Request("x", "1.00", "USD", "US"), cap);
            flushSerialCalls();
            cap.results.get(1).complete(true);
            assertEquals(1, impl.completions.size());

            // A decoded result that came from no port closes nothing.
            PlatformPay.Result.decode("ok:t").complete(true);
            assertEquals(1, impl.completions.size());
        } finally {
            DeviceServices.setImplementation(old);
        }
    }
}
