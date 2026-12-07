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
package com.codename1.payment.terminal.nexo;

import com.codename1.io.JSONParser;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.xml.Element;
import com.codename1.xml.XMLParser;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

/// Reads nexo Retailer answers.
///
/// Both dialects are read into the same tree: JSON as it parses, and XML
/// with each attribute as a string entry, each element as a nested node (a
/// list when it repeats), and an element holding only text as a string. A
/// reader written against that tree serves both.
public final class NexoResponse {
    private NexoResponse() {
    }

    /// Parses a JSON nexo message.
    ///
    /// #### Parameters
    ///
    /// - `body`: the JSON text
    ///
    /// #### Returns
    ///
    /// the message tree
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the body is empty or not JSON
    public static Map<String, Object> parseJson(String body) throws IOException {
        if (body == null || body.trim().length() == 0) {
            throw new IOException("Empty nexo message");
        }
        return JSONParser.parseJSON(body);
    }

    /// Parses an XML nexo message into the JSON-shaped tree.
    ///
    /// #### Parameters
    ///
    /// - `body`: the XML text
    ///
    /// #### Returns
    ///
    /// a tree with one entry named after the document element
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the body is empty or not XML
    public static Map<String, Object> parseXml(String body) throws IOException {
        if (body == null || body.trim().length() == 0) {
            throw new IOException("Empty nexo message");
        }
        XMLParser p = new XMLParser();
        p.setCaseSensitive(true);
        Element root = p.parse(new StringReader(body));
        if (root == null || root.isTextElement()) {
            throw new IOException("Not a nexo XML message");
        }
        Map<String, Object> out = NexoMessages.node();
        out.put(root.getTagName(), convert(root));
        return out;
    }

    private static Object convert(Element e) {
        Map<String, Object> node = NexoMessages.node();
        Hashtable attrs = e.getAttributes();
        if (attrs != null) {
            Enumeration keys = attrs.keys();
            while (keys.hasMoreElements()) {
                Object k = keys.nextElement();
                node.put(String.valueOf(k), String.valueOf(attrs.get(k)));
            }
        }
        StringBuilder text = new StringBuilder();
        int n = e.getNumChildren();
        for (int i = 0; i < n; i++) {
            Element c = e.getChildAt(i);
            if (c.isTextElement()) {
                text.append(c.getText());
                continue;
            }
            Object value = convert(c);
            Object prior = node.get(c.getTagName());
            if (prior instanceof List) {
                listOf(prior).add(value);
            } else if (prior != null) {
                List<Object> l = new ArrayList<Object>();
                l.add(prior);
                l.add(value);
                node.put(c.getTagName(), l);
            } else {
                node.put(c.getTagName(), value);
            }
        }
        if (node.isEmpty()) {
            return text.toString().trim();
        }
        return node;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listOf(Object o) {
        return (List<Object>) o;
    }

    /// The value as a node, or null.
    ///
    /// #### Parameters
    ///
    /// - `o`: a tree value
    ///
    /// #### Returns
    ///
    /// the node, or null when it is not one
    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    /// The value as a string, or null.
    ///
    /// #### Parameters
    ///
    /// - `o`: a tree value
    ///
    /// #### Returns
    ///
    /// the string, or null when it is not one
    public static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// Walks down a path of node names.
    ///
    /// #### Parameters
    ///
    /// - `node`: where to start, may be null
    ///
    /// - `names`: the entry names to follow
    ///
    /// #### Returns
    ///
    /// the node at the end of the path, or null when any step is missing
    public static Map<String, Object> path(Map<String, Object> node, String... names) {
        Map<String, Object> cur = node;
        for (String n : names) {
            if (cur == null) {
                return null;
            }
            cur = map(cur.get(n));
        }
        return cur;
    }

    /// Reads a decimal amount, a number or numeric text, as minor units.
    ///
    /// #### Parameters
    ///
    /// - `amount`: the amount as the message carried it
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// minor units, or -1 when absent or not a number
    public static long amount(Object amount, String currency) {
        if (amount instanceof String) {
            try {
                return NexoMessages.minorUnits(Double.valueOf(Double.parseDouble((String) amount)), currency);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return NexoMessages.minorUnits(amount, currency);
    }

    /// Maps a failed `Response` to a status. The terminal's own condition
    /// wins: a refusal that lands after the cashier pressed cancel is still
    /// a refusal.
    ///
    /// #### Parameters
    ///
    /// - `condition`: the ErrorCondition, may be null
    ///
    /// - `cancelRequested`: whether this POS asked to abort the request
    ///
    /// #### Returns
    ///
    /// DECLINED, CANCELED or FAILED
    public static TerminalResult.Status failureStatus(String condition, boolean cancelRequested) {
        if ("Refusal".equals(condition)) {
            return TerminalResult.Status.DECLINED;
        }
        if ("Aborted".equals(condition) || "Cancel".equals(condition) || cancelRequested) {
            return TerminalResult.Status.CANCELED;
        }
        return TerminalResult.Status.FAILED;
    }

    /// Whether a `Response` result means the operation succeeded.
    ///
    /// #### Parameters
    ///
    /// - `result`: the Result value
    ///
    /// #### Returns
    ///
    /// true for Success and Partial
    public static boolean isSuccess(String result) {
        return "Success".equals(result) || "Partial".equals(result);
    }

    /// The `PaymentResponse` or `ReversalResponse` of an answer.
    ///
    /// #### Parameters
    ///
    /// - `root`: the parsed answer
    ///
    /// #### Returns
    ///
    /// the response body, or null when the answer carries neither
    public static Map<String, Object> paymentBody(Map<String, Object> root) {
        Map<String, Object> resp = map(root.get("SaleToPOIResponse"));
        if (resp == null) {
            return null;
        }
        Map<String, Object> payment = map(resp.get("PaymentResponse"));
        return payment != null ? payment : map(resp.get("ReversalResponse"));
    }

    /// The payment or reversal answer a `TransactionStatusResponse` repeats,
    /// whether the terminal nests it directly in `RepeatedMessageResponse`
    /// or inside `RepeatedResponseMessageBody`.
    ///
    /// #### Parameters
    ///
    /// - `root`: the parsed status answer
    ///
    /// #### Returns
    ///
    /// the repeated response body, or null while the outcome is not known
    /// (still in progress, or nothing found)
    public static Map<String, Object> repeatedPaymentBody(Map<String, Object> root) {
        Map<String, Object> status = path(root, "SaleToPOIResponse", "TransactionStatusResponse");
        Map<String, Object> response = path(status, "Response");
        if (response == null || !"Success".equals(string(response.get("Result")))) {
            return null;
        }
        Map<String, Object> repeated = path(status, "RepeatedMessageResponse");
        if (repeated == null) {
            return null;
        }
        Map<String, Object> inner = map(repeated.get("RepeatedResponseMessageBody"));
        Map<String, Object> holder = inner != null ? inner : repeated;
        Map<String, Object> payment = map(holder.get("PaymentResponse"));
        return payment != null ? payment : map(holder.get("ReversalResponse"));
    }

    /// The text of an `EventNotification` an answer may carry instead of a
    /// response when the terminal rejects a request outright.
    ///
    /// #### Parameters
    ///
    /// - `root`: the parsed answer
    ///
    /// #### Returns
    ///
    /// the event details or name, or null
    public static String eventText(Map<String, Object> root) {
        Map<String, Object> event = path(root, "SaleToPOIRequest", "EventNotification");
        if (event == null) {
            return null;
        }
        String detail = string(event.get("EventDetails"));
        return detail != null ? detail : string(event.get("EventToNotify"));
    }

    /// The `EventToNotify` of an event notification.
    ///
    /// #### Parameters
    ///
    /// - `root`: the parsed message
    ///
    /// #### Returns
    ///
    /// the event, such as "Reject", or null when the message is not an event
    public static String eventKind(Map<String, Object> root) {
        Map<String, Object> event = path(root, "SaleToPOIRequest", "EventNotification");
        return event == null ? null : string(event.get("EventToNotify"));
    }

    /// Maps a standard `PaymentResponse` / `ReversalResponse` to a result,
    /// reading the nexo fields every vendor fills: the POI transaction, the
    /// sale reference, `AmountsResp`, `CardData` and the receipts.
    ///
    /// #### Parameters
    ///
    /// - `payment`: the response body
    ///
    /// - `cancelRequested`: whether this POS asked to abort it
    ///
    /// #### Returns
    ///
    /// the result
    public static TerminalResult parsePayment(Map<String, Object> payment, boolean cancelRequested) {
        Map<String, Object> response = map(payment.get("Response"));
        String result = response == null ? null : string(response.get("Result"));
        String condition = response == null ? null : string(response.get("ErrorCondition"));
        String additional = response == null ? null : string(response.get("AdditionalResponse"));
        Map<String, Object> poiTx = path(payment, "POIData", "POITransactionID");
        String transactionId = poiTx == null ? null : string(poiTx.get("TransactionID"));
        if (!isSuccess(result)) {
            return new TerminalResult(failureStatus(condition, cancelRequested), transactionId,
                    additional != null ? additional : condition);
        }
        TerminalResult.Builder b = new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                .transactionId(transactionId).receipt(receipt(payment));
        Map<String, Object> amounts = path(payment, "PaymentResult", "AmountsResp");
        if (amounts != null) {
            String currency = string(amounts.get("Currency"));
            long authorized = amount(amounts.get("AuthorizedAmount"), currency);
            if (authorized >= 0 && currency != null) {
                b.amount(authorized, currency);
            }
            long tip = amount(amounts.get("TipAmount"), currency);
            if (tip > 0) {
                b.tip(tip);
            }
        }
        Map<String, Object> saleTx = path(payment, "SaleData", "SaleTransactionID");
        if (saleTx != null) {
            b.reference(string(saleTx.get("TransactionID")));
        }
        return b.build();
    }

    /// The `TimeStamp` of the response's POI transaction, which a later
    /// reversal must quote back.
    ///
    /// #### Parameters
    ///
    /// - `payment`: the response body
    ///
    /// #### Returns
    ///
    /// the time stamp, or null
    public static String poiTimeStamp(Map<String, Object> payment) {
        Map<String, Object> poiTx = path(payment, "POIData", "POITransactionID");
        return poiTx == null ? null : string(poiTx.get("TimeStamp"));
    }

    private static CardReceipt receipt(Map<String, Object> payment) {
        CardReceipt r = new CardReceipt();
        boolean any = false;
        Map<String, Object> result = map(payment.get("PaymentResult"));
        Map<String, Object> card = path(result, "PaymentInstrumentData", "CardData");
        if (card == null) {
            card = path(result, "CardData");
        }
        if (card != null) {
            String brand = string(card.get("PaymentBrand"));
            if (brand != null) {
                // Swedbank Pay sends "01,Mastercard Debit": a card type code,
                // then the product name.
                int comma = brand.indexOf(',');
                r.setBrand(comma >= 0 ? brand.substring(comma + 1) : brand);
                any = true;
            }
            String pan = string(card.get("MaskedPAN"));
            if (pan != null) {
                r.setMaskedPan(pan);
                any = true;
            }
            String entry = string(card.get("EntryMode"));
            if ("Contactless".equals(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.CONTACTLESS);
            } else if ("ICC".equals(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.CHIP);
            } else if ("MagStripe".equals(entry) || "Magstripe".equals(entry)) {
                r.setEntryMode(CardReceipt.EntryMode.MAGSTRIPE);
            }
        }
        Map<String, Object> acquirer = path(result, "PaymentAcquirerData");
        if (acquirer != null) {
            String approval = string(acquirer.get("ApprovalCode"));
            if (approval != null) {
                r.setAuthorizationCode(approval);
                any = true;
            }
            String merchant = string(acquirer.get("MerchantID"));
            if (merchant != null) {
                r.setMerchantId(merchant);
            }
            String poi = string(acquirer.get("AcquirerPOIID"));
            if (poi != null) {
                r.setTerminalId(poi);
            }
        }
        for (Object o : asList(payment.get("PaymentReceipt"))) {
            Map<String, Object> pr = map(o);
            if (pr == null) {
                continue;
            }
            String[] lines = receiptLines(map(pr.get("OutputContent")));
            if ("CustomerReceipt".equals(string(pr.get("DocumentQualifier")))) {
                r.setCustomerReceipt(lines);
            } else {
                r.setMerchantReceipt(lines);
            }
            any = true;
        }
        return any ? r : null;
    }

    private static List<Object> asList(Object o) {
        if (o instanceof List) {
            return listOf(o);
        }
        List<Object> l = new ArrayList<Object>();
        if (o != null) {
            l.add(o);
        }
        return l;
    }

    /// The `OutputText` lines of an `OutputContent`, given either as text
    /// elements or as `{"Text": ...}` nodes.
    private static String[] receiptLines(Map<String, Object> content) {
        List<String> out = new ArrayList<String>();
        if (content != null) {
            for (Object o : asList(content.get("OutputText"))) {
                Map<String, Object> m = map(o);
                String text = m != null ? string(m.get("Text")) : string(o);
                if (text != null) {
                    out.add(text);
                }
            }
        }
        return out.toArray(new String[out.size()]);
    }
}
