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
package com.codename1.system;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.media.Cast;
import com.codename1.media.GoogleCast;
import com.codename1.payment.PlatformPay;
import com.codename1.ui.Haptics;

import static org.junit.jupiter.api.Assertions.*;

class DeviceServicesPartCTest extends UITestBase {

    @FormTest
    void googlePayJsonCarriesTheRequest() {
        PlatformPay.Request r = new PlatformPay.Request("Coffee \"large\"", "4.50", "USD", "US");
        r.setGateway("stripe", "acct_1");
        r.setNetworks("VISA");
        String json = r.toGooglePayJson();
        assertTrue(json.contains("\"totalPrice\":\"4.50\""), json);
        assertTrue(json.contains("\"gateway\":\"stripe\""), json);
        assertTrue(json.contains("Coffee \\\"large\\\""), json);
        assertTrue(json.contains("\"allowedCardNetworks\":[\"VISA\"]"), json);
        assertFalse(r.toGoogleReadyJson().contains("tokenizationSpecification"));
    }

    @FormTest
    void resultDecoding() {
        assertEquals(PlatformPay.Result.SUCCESS, PlatformPay.Result.decode("ok:tok").getStatus());
        assertEquals("tok", PlatformPay.Result.decode("ok:tok").getToken());
        assertEquals(PlatformPay.Result.CANCELLED, PlatformPay.Result.decode("cancel").getStatus());
        PlatformPay.Result f = PlatformPay.Result.decode("error:boom");
        assertEquals(PlatformPay.Result.FAILED, f.getStatus());
        assertEquals("boom", f.getError());
    }

    @FormTest
    void providerIsUsedWhenInstalled() {
        PlatformPay.setProvider(new PlatformPay.Provider() {
            public void isReadyToPay(String json, boolean test, com.codename1.util.SuccessCallback<Boolean> cb) {
                cb.onSucess(Boolean.TRUE);
            }

            public void requestPayment(String json, boolean test, com.codename1.util.SuccessCallback<String> cb) {
                cb.onSucess("ok:abc");
            }
        });
        try {
            assertTrue(PlatformPay.isSupported());
            final String[] token = new String[1];
            PlatformPay.requestPayment(new PlatformPay.Request("x", "1.00", "USD", "US"),
                    new com.codename1.util.SuccessCallback<PlatformPay.Result>() {
                        public void onSucess(PlatformPay.Result r) {
                            token[0] = r.getToken();
                        }
                    });
            flushSerialCalls();
            assertEquals("abc", token[0]);
        } finally {
            PlatformPay.setProvider(null);
        }
    }

    @FormTest
    void castDegradesWithoutAPort() {
        assertFalse(GoogleCast.getInstance().isSupported());
        assertEquals(Cast.KIND_GOOGLE_CAST, GoogleCast.getInstance().getKind());
        assertFalse(Cast.getPlatform().load("http://x/y.mp4", "video/mp4", null, null, null, 0));
        assertFalse(Cast.getPlatform().play());
    }

    @FormTest
    void patternValidates() {
        assertThrows(IllegalArgumentException.class, () -> Haptics.pattern(new long[0]));
        assertThrows(IllegalArgumentException.class, () -> Haptics.pattern(new long[]{0, -1}));
        Haptics.pattern(new long[]{0, 40, 60, 40});
    }
}
