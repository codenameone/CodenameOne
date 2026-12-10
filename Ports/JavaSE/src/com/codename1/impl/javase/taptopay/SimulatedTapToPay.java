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
package com.codename1.impl.javase.taptopay;

import com.codename1.payment.terminal.tap.TapToPayCallbacks;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.codename1.ui.CN;
import java.util.HashMap;
import java.util.Map;

/// The simulator's Tap to Pay phone.
///
/// It goes through the same steps a device does where the app can see them:
/// it asks the app's connection token provider for a token first (so a
/// broken token endpoint fails here, not on a phone), then waits as a
/// customer would and answers. The amount picks the outcome -- one ending
/// in `01` is declined, one ending in `02` fails, anything else is approved --
/// so every path of an app can be exercised without a card.
public class SimulatedTapToPay implements TapToPayBridge {
    /// How long the simulated customer takes to tap, in milliseconds.
    private static final int TAP_DELAY = 1500;

    private final Map<Integer, Integer> tokenToRequest = new HashMap<Integer, Integer>();
    private final Map<Integer, Long> amounts = new HashMap<Integer, Long>();
    private int nextToken = 1;

    @Override
    public boolean isDeviceSupported() {
        return true;
    }

    @Override
    public void collect(int requestId, String clientSecret, long amount, String currency,
            String locationId, String merchantDisplayName, boolean simulated) {
        int token = nextToken++;
        tokenToRequest.put(Integer.valueOf(token), Integer.valueOf(requestId));
        amounts.put(Integer.valueOf(requestId), Long.valueOf(amount));
        TapToPayCallbacks.fetchConnectionToken(token);
    }

    @Override
    public void connectionTokenReady(int tokenRequestId, String token, String error) {
        Integer requestId = tokenToRequest.remove(Integer.valueOf(tokenRequestId));
        if (requestId == null) {
            return;
        }
        final int id = requestId.intValue();
        if (error != null) {
            amounts.remove(requestId);
            TapToPayCallbacks.deliverResult(id, TapToPayCallbacks.STATUS_ERROR, null,
                    "Connection token: " + error);
            return;
        }
        CN.setTimeout(TAP_DELAY, new Runnable() {
            @Override
            public void run() {
                Long amount = amounts.remove(Integer.valueOf(id));
                if (amount == null) {
                    // Canceled while waiting.
                    return;
                }
                long cents = amount.longValue() % 100;
                String pi = "pi_simulated_" + id;
                if (cents == 1) {
                    TapToPayCallbacks.deliverResult(id, TapToPayCallbacks.STATUS_DECLINED, pi,
                            "card_declined (simulated)");
                } else if (cents == 2) {
                    TapToPayCallbacks.deliverResult(id, TapToPayCallbacks.STATUS_FAILED, pi,
                            "The card was removed too soon (simulated)");
                } else {
                    TapToPayCallbacks.deliverResult(id, TapToPayCallbacks.STATUS_APPROVED, pi, null);
                }
            }
        });
    }

    @Override
    public void cancel(int requestId) {
        if (amounts.remove(Integer.valueOf(requestId)) != null) {
            TapToPayCallbacks.deliverResult(requestId, TapToPayCallbacks.STATUS_CANCELED, null, null);
        }
    }
}
