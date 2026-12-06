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
package com.codenameone.developerguide.snippets.generated;

import com.codename1.io.Log;
import com.codename1.payment.terminal.*;
import com.codename1.payment.terminal.adyen.*;
import com.codename1.payment.terminal.stripe.*;
import com.codename1.payment.terminal.tap.*;
import com.codename1.ui.*;
import com.codename1.util.*;

class CardTerminalsJava001Snippet {
    String clientSecretFromServer = "pi_123_secret_456";
    String stripeKey = "sk_test_123";
    String adyenKey = "test-key";

    AsyncResource<String> fetchTokenFromMyServer() {
        return new AsyncResource<String>();
    }

    void sample() {
        // tag::card-terminals-java-001[]
        // Both values come from your server; these are placeholders.
        String clientSecretFromServer = "pi_123_secret_456";
        ConnectionTokenProvider tokens = () -> {
            AsyncResource<String> token = new AsyncResource<>();
            token.complete("pst_test_connection_token");
            return token;
        };
        if (TapToPay.isSupported()) {
            TapToPay tap = new TapToPay(tokens, "tml_FDOtHwxAAdIJOh");
            tap.setMerchantDisplayName("Corner Bakery");
            TerminalPaymentRequest req = new TerminalPaymentRequest(450, "USD")
                    .setProviderReference(clientSecretFromServer);
            tap.collect(req).ready(result -> {
                if (result.isApproved()) {
                    Dialog.show("Paid", result.getTransactionId(), "OK", null);
                }
            });
        }
        // end::card-terminals-java-001[]
    }
}
