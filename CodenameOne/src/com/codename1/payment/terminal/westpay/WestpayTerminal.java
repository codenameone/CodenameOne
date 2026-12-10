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
package com.codename1.payment.terminal.westpay;

import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.nexo.NexoMessages;
import com.codename1.payment.terminal.nexo.NexoResponse;
import com.codename1.payment.terminal.nexo.NexoTerminal;
import java.io.IOException;
import java.util.Map;
import com.codename1.payment.terminal.ProviderSupport;

/// A Westpay payment terminal on the local network, through Westpay's nexo
/// HTTPS interface: JSON nexo Retailer 3.1 messages posted to
/// `https://<terminal>:8443/nexo`, each answered in its HTTP response.
///
/// ```java
/// WestpayTerminal terminal = new WestpayTerminal("https://192.168.1.30:8443", "T-1");
/// terminal.collect(new TerminalPaymentRequest(20000, "SEK").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// The terminal presents its own server certificate; the device must trust
/// it (or the CA that issued it) for the HTTPS connection to open.
///
/// #### What it does
///
/// - Purchases, with tipping on the terminal (`DisableTip` false) or a
///   known tip, and cashback.
/// - Card-present refunds (`PaymentType` Refund) as unlinked refunds.
/// - [#reverse(String)] reverses a payment this object approved.
///
/// Westpay's public guide documents no `AbortRequest` and no
/// `TransactionStatusRequest`, so [#cancel()] does nothing (cancel on the
/// terminal itself) and a payment whose answer is lost fails with
/// [com.codename1.payment.terminal.TerminalOutcomeUnknownException]:
/// check the terminal or Westpay's portal before charging again.
public class WestpayTerminal extends NexoTerminal {
    private final String endpoint;
    private String applicationName = "Codename One";

    /// Creates the terminal.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: the terminal, such as https://192.168.1.30:8443
    ///
    /// - `poiId`: the terminal's POIID
    public WestpayTerminal(String baseUrl, String poiId) {
        // Westpay's messages carry no SaleID.
        super(null, poiId);
        String b = baseUrl;
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.endpoint = b + "/nexo";
    }

    /// The POS application name reported at login.
    ///
    /// #### Parameters
    ///
    /// - `applicationName`: the name
    public void setApplicationName(String applicationName) {
        this.applicationName = applicationName;
    }

    @Override
    public boolean supports(TerminalOperation operation) {
        return operation == TerminalOperation.TIPPING || super.supports(operation);
    }

    @Override
    protected String endpoint() {
        return endpoint;
    }

    @Override
    protected String contentType() {
        return "application/json";
    }

    @Override
    protected String render(Map<String, Object> message) {
        return NexoMessages.toJson(message);
    }

    @Override
    protected Map<String, Object> parse(String body) throws IOException {
        return NexoResponse.parseJson(body);
    }

    @Override
    protected Map<String, Object> loginRequest() {
        Map<String, Object> software = NexoMessages.node();
        software.put("ProviderIdentification", "Codename One");
        software.put("ApplicationName", applicationName);
        software.put("SoftwareVersion", "1.0");
        Map<String, Object> login = NexoMessages.node();
        login.put("OperatorLanguage", "en");
        login.put("DateTime", NexoMessages.timestamp());
        login.put("SaleSoftware", software);
        return login;
    }

    @Override
    protected boolean hasTransactionStatus() {
        return false;
    }

    @Override
    protected boolean hasAbort() {
        return false;
    }

    /// Adds Westpay's `TipAmount` and `TransactionConditions.DisableTip`.
    @Override
    protected Map<String, Object> paymentRequest(String reference, String paymentType, long amount,
            String currency, long cashback, TerminalPaymentRequest request) {
        Map<String, Object> body = super.paymentRequest(reference, paymentType, amount, currency, cashback,
                request);
        if (request != null) {
            Map<String, Object> tx = ProviderSupport.map(body.get("PaymentTransaction"));
            Map<String, Object> amounts = ProviderSupport.map(tx.get("AmountsReq"));
            if (request.getTipAmount() > 0) {
                amounts.put("TipAmount", ProviderSupport.toDecimal(request.getTipAmount(),
                        ProviderSupport.asciiUpper(currency)));
            }
            Map<String, Object> conditions = NexoMessages.node();
            conditions.put("DisableTip", request.isAskForTip() ? "false" : "true");
            tx.put("TransactionConditions", conditions);
        }
        return body;
    }

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "westpay".
    /// Its settings:
    ///
    /// - `url`: the terminal, such as https://192.168.1.30:8443 (required)
    /// - `poiId`: the terminal's POIID (required)
    /// - `applicationName`: the POS name reported at login, optional
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("westpay", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public com.codename1.payment.terminal.PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            WestpayTerminal t = new WestpayTerminal(s.require("url"), s.require("poiId"));
            if (s.get("applicationName") != null) {
                t.setApplicationName(s.get("applicationName"));
            }
            return t;
        }
    }
}
