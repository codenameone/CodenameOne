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
package com.codename1.payment.terminal.swedbankpay;

import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.nexo.NexoMessages;
import com.codename1.payment.terminal.nexo.NexoResponse;
import com.codename1.payment.terminal.nexo.NexoTerminal;
import com.codename1.util.Base64;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.Map;

/// A Swedbank Pay (PAX) payment terminal on the local network, through
/// Swedbank Pay's nexo Retailer 3.1 interface: XML messages posted over
/// HTTP to `/EPASSaleToPOI/3.1` on the terminal, each answered in its HTTP
/// response.
///
/// It logs in as a client-only ("light") integration -- `SaleCapabilities`
/// is just `PrinterReceipt` -- so the terminal never calls back into the
/// app, and works the same on every platform.
///
/// ```java
/// SwedbankPayTerminal terminal = new SwedbankPayTerminal("http://192.168.1.20:11000", "POS-1", "A-POIID");
/// terminal.collect(new TerminalPaymentRequest(3800, "SEK").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### What it does
///
/// - Purchases, with cashback.
/// - Card-present refunds (`PaymentType` Refund) as unlinked refunds.
/// - [#reverse(String)] reverses a payment this object approved; Swedbank
///   Pay allows it on the last transaction only.
/// - [#cancel()] sends an `AbortRequest`.
/// - A lost answer is recovered with `TransactionStatusRequest`, which is
///   also what [#lookup(String)] uses.
/// - Card fields from `CardData`; receipts are Swedbank Pay's Base64
///   encoded JSON, decoded to one JSON line per receipt.
///
/// Not supported: Swedbank Pay's cloud connection (it needs an access
/// token flow its public docs do not specify for this transport), tipping
/// and pre-authorizations.
public class SwedbankPayTerminal extends NexoTerminal {
    private static final String[] TEXT_ELEMENTS = {"DateTime", "SaleCapabilities", "AbortReason"};
    private final String endpoint;
    private String language = "sv";
    private String applicationName = "Codename One";

    /// Creates the terminal.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: the terminal, such as http://192.168.1.20:11000
    ///
    /// - `saleId`: this POS's SaleID
    ///
    /// - `poiId`: the terminal's POIID
    public SwedbankPayTerminal(String baseUrl, String saleId, String poiId) {
        super(saleId, poiId);
        String b = baseUrl;
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.endpoint = b + "/EPASSaleToPOI/3.1";
    }

    /// The operator language sent at login: sv, no, fi or da.
    ///
    /// #### Parameters
    ///
    /// - `language`: the language code
    public void setLanguage(String language) {
        this.language = language;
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
    protected String endpoint() {
        return endpoint;
    }

    @Override
    protected String contentType() {
        return "application/xml; charset=utf-8";
    }

    @Override
    protected String render(Map<String, Object> message) {
        return NexoMessages.toXml(message, TEXT_ELEMENTS);
    }

    @Override
    protected Map<String, Object> parse(String body) throws IOException {
        return NexoResponse.parseXml(body);
    }

    @Override
    protected Map<String, Object> loginRequest() {
        Map<String, Object> software = NexoMessages.node();
        software.put("ProviderIdentification", "Codename One");
        software.put("ApplicationName", applicationName);
        software.put("SoftwareVersion", "1.0");
        Map<String, Object> terminal = NexoMessages.node();
        terminal.put("TerminalEnvironment", "Attended");
        // PrinterReceipt alone: a client-only integration the terminal
        // never sends requests back to.
        terminal.put("SaleCapabilities", "PrinterReceipt");
        Map<String, Object> login = NexoMessages.node();
        login.put("OperatorLanguage", language);
        login.put("DateTime", NexoMessages.timestamp());
        login.put("SaleSoftware", software);
        login.put("SaleTerminalData", terminal);
        return login;
    }

    @Override
    protected boolean hasTransactionStatus() {
        return true;
    }

    @Override
    protected boolean hasAbort() {
        return true;
    }

    /// Decodes Swedbank Pay's Base64 receipts into their JSON text.
    @Override
    protected TerminalResult adjust(TerminalResult result) {
        CardReceipt r = result.getReceipt();
        if (r != null) {
            r.setCustomerReceipt(decode(r.getCustomerReceipt()));
            r.setMerchantReceipt(decode(r.getMerchantReceipt()));
        }
        return result;
    }

    private static String[] decode(String[] lines) {
        if (lines == null) {
            return null;
        }
        String[] out = new String[lines.length];
        for (int i = 0; i < lines.length; i++) {
            out[i] = lines[i];
            try {
                byte[] raw = Base64.decode(lines[i].trim().getBytes("UTF-8"));
                if (raw != null && raw.length > 0) {
                    out[i] = new String(raw, "UTF-8");
                }
            } catch (UnsupportedEncodingException e) {
                out[i] = lines[i];
            }
        }
        return out;
    }

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "swedbankpay".
    /// Its settings:
    ///
    /// - `url`: the terminal, such as http://192.168.1.20:11000 (required)
    /// - `saleId`: this POS's SaleID (required)
    /// - `poiId`: the terminal's POIID (required)
    /// - `language`: the operator language, sv (default), no, fi or da
    /// - `applicationName`: the POS name reported at login, optional
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("swedbankpay", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public com.codename1.payment.terminal.PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            SwedbankPayTerminal t = new SwedbankPayTerminal(s.require("url"), s.require("saleId"), s.require("poiId"));
            t.setLanguage(s.get("language", "sv"));
            if (s.get("applicationName") != null) {
                t.setApplicationName(s.get("applicationName"));
            }
            return t;
        }
    }
}
