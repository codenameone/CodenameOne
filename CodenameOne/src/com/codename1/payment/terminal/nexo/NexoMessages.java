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

import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/// Builds nexo Retailer requests.
///
/// A message is a tree of `Map<String, Object>` nodes whose values are
/// strings, nested nodes, or lists of nodes, which is the shape of the JSON
/// dialect. [#toJson(Map)] renders it as JSON with every value a string;
/// [#toXml(Map, String[])] renders it in the XML dialect, where a string is an
/// attribute unless its key is named as a text element.
///
/// The JSON fragment builders (`jsonHeader` and friends) render the subset
/// with numeric amounts that Adyen's Terminal API expects.
public final class NexoMessages {
    private static int serviceCounter;

    private NexoMessages() {
    }

    /// A new, ordered message node.
    ///
    /// #### Returns
    ///
    /// an empty node that keeps insertion order
    public static Map<String, Object> node() {
        return new LinkedHashMap<String, Object>();
    }

    /// A complete `SaleToPOIRequest` tree: the message header followed by
    /// one request body.
    ///
    /// #### Parameters
    ///
    /// - `protocolVersion`: such as "3.1", or null to leave it out
    ///
    /// - `category`: the message category, such as Payment or Abort
    ///
    /// - `saleId`: this POS's SaleID, or null when the dialect has none
    ///
    /// - `serviceId`: the ServiceID of this message
    ///
    /// - `poiId`: the terminal's POIID, or null to leave it out
    ///
    /// - `bodyName`: such as PaymentRequest
    ///
    /// - `body`: the request body
    ///
    /// #### Returns
    ///
    /// the root node, holding one `SaleToPOIRequest` entry
    public static Map<String, Object> request(String protocolVersion, String category, String saleId,
            String serviceId, String poiId, String bodyName, Map<String, Object> body) {
        Map<String, Object> header = node();
        if (protocolVersion != null) {
            header.put("ProtocolVersion", protocolVersion);
        }
        header.put("MessageClass", "Service");
        header.put("MessageCategory", category);
        header.put("MessageType", "Request");
        if (saleId != null) {
            header.put("SaleID", saleId);
        }
        header.put("ServiceID", serviceId);
        if (poiId != null) {
            header.put("POIID", poiId);
        }
        Map<String, Object> msg = node();
        msg.put("MessageHeader", header);
        msg.put(bodyName, body);
        Map<String, Object> root = node();
        root.put("SaleToPOIRequest", msg);
        return root;
    }

    /// Renders a message tree as JSON, every leaf a string.
    ///
    /// #### Parameters
    ///
    /// - `tree`: the message
    ///
    /// #### Returns
    ///
    /// the JSON text
    public static String toJson(Map<String, Object> tree) {
        StringBuilder b = new StringBuilder();
        appendJson(b, tree);
        return b.toString();
    }

    private static void appendJson(StringBuilder b, Object value) {
        if (value instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    b.append(',');
                }
                first = false;
                b.append(quote(String.valueOf(e.getKey()))).append(':');
                appendJson(b, e.getValue());
            }
            b.append('}');
        } else if (value instanceof List) {
            b.append('[');
            boolean first = true;
            for (Object o : (List<?>) value) {
                if (!first) {
                    b.append(',');
                }
                first = false;
                appendJson(b, o);
            }
            b.append(']');
        } else {
            b.append(quote(String.valueOf(value)));
        }
    }

    /// Renders a message tree as XML. The tree's single root entry becomes
    /// the document element; a string value becomes an attribute, unless its
    /// key is listed in `textElements`, which become child elements holding
    /// the text (`AbortReason`, `DateTime`).
    ///
    /// #### Parameters
    ///
    /// - `tree`: the message, as built by [#request(String, String, String, String, String, String, Map)]
    ///
    /// - `textElements`: keys rendered as text elements rather than attributes
    ///
    /// #### Returns
    ///
    /// the XML text, with an XML declaration
    public static String toXml(Map<String, Object> tree, String[] textElements) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        for (Map.Entry<String, Object> e : tree.entrySet()) {
            appendXml(b, e.getKey(), e.getValue(), textElements);
        }
        return b.toString();
    }

    private static boolean isText(String key, String[] textElements) {
        for (String t : textElements) {
            if (t.equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static void appendXml(StringBuilder b, String name, Object value, String[] textElements) {
        if (value instanceof List) {
            for (Object o : (List<?>) value) {
                appendXml(b, name, o, textElements);
            }
            return;
        }
        b.append('<').append(name);
        if (!(value instanceof Map)) {
            b.append('>').append(escapeXml(String.valueOf(value))).append("</").append(name).append('>');
            return;
        }
        Map<?, ?> node = (Map<?, ?>) value;
        boolean children = false;
        for (Map.Entry<?, ?> e : node.entrySet()) {
            String key = String.valueOf(e.getKey());
            if (e.getValue() instanceof String && !isText(key, textElements)) {
                b.append(' ').append(key).append("=\"").append(escapeXml((String) e.getValue())).append('"');
            } else {
                children = true;
            }
        }
        if (!children) {
            b.append("/>");
            return;
        }
        b.append('>');
        for (Map.Entry<?, ?> e : node.entrySet()) {
            String key = String.valueOf(e.getKey());
            if (!(e.getValue() instanceof String) || isText(key, textElements)) {
                appendXml(b, key, e.getValue(), textElements);
            }
        }
        b.append("</").append(name).append('>');
    }

    private static String escapeXml(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '&':
                    b.append("&amp;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }

    /// A JSON `MessageHeader` member, as Adyen's Terminal API expects it.
    ///
    /// #### Parameters
    ///
    /// - `protocolVersion`: such as "3.0"
    ///
    /// - `category`: the message category
    ///
    /// - `saleId`: this POS's SaleID
    ///
    /// - `serviceId`: the ServiceID of this message
    ///
    /// - `poiId`: the terminal's POIID
    ///
    /// #### Returns
    ///
    /// `"MessageHeader":{...}`
    public static String jsonHeader(String protocolVersion, String category, String saleId, String serviceId,
            String poiId) {
        return "\"MessageHeader\":{\"ProtocolVersion\":" + quote(protocolVersion) + ",\"MessageClass\":\"Service\","
                + "\"MessageCategory\":" + quote(category) + ",\"MessageType\":\"Request\","
                + "\"SaleID\":" + quote(saleId) + ",\"ServiceID\":" + quote(serviceId)
                + ",\"POIID\":" + quote(poiId) + "}";
    }

    /// A JSON `SaleData` member stamped with the current time.
    ///
    /// #### Parameters
    ///
    /// - `reference`: the SaleTransactionID
    ///
    /// - `acquirerData`: the SaleToAcquirerData, or "" for none
    ///
    /// #### Returns
    ///
    /// `"SaleData":{...}`
    public static String jsonSaleData(String reference, String acquirerData) {
        return "\"SaleData\":{\"SaleTransactionID\":{\"TransactionID\":" + quote(reference)
                + ",\"TimeStamp\":" + quote(timestamp()) + "}"
                + (acquirerData.length() > 0 ? ",\"SaleToAcquirerData\":" + quote(acquirerData) : "")
                + "}";
    }

    /// A JSON `OriginalPOITransaction` member naming a transaction to
    /// reverse.
    ///
    /// #### Parameters
    ///
    /// - `saleId`: this POS's SaleID
    ///
    /// - `poiId`: the terminal's POIID
    ///
    /// - `transactionId`: the POITransactionID's TransactionID
    ///
    /// - `timeStamp`: the POITransactionID's TimeStamp
    ///
    /// #### Returns
    ///
    /// `"OriginalPOITransaction":{...}`
    public static String jsonOriginalTransaction(String saleId, String poiId, String transactionId,
            String timeStamp) {
        return "\"OriginalPOITransaction\":{\"SaleID\":" + quote(saleId) + ",\"POIID\":" + quote(poiId)
                + ",\"POITransactionID\":{\"TransactionID\":" + quote(transactionId)
                + ",\"TimeStamp\":" + quote(timeStamp) + "}}";
    }

    /// A JSON `MessageReference` member pointing at an earlier request.
    ///
    /// #### Parameters
    ///
    /// - `category`: the earlier request's category
    ///
    /// - `saleId`: this POS's SaleID
    ///
    /// - `serviceId`: the earlier request's ServiceID
    ///
    /// #### Returns
    ///
    /// `"MessageReference":{...}`
    public static String jsonMessageReference(String category, String saleId, String serviceId) {
        return "\"MessageReference\":{\"MessageCategory\":" + quote(category) + ",\"SaleID\":" + quote(saleId)
                + ",\"ServiceID\":" + quote(serviceId) + "}";
    }

    /// Reads a decimal amount given as a JSON number as minor units. For
    /// dialects that send amounts as text use [NexoResponse#amount(Object, String)].
    ///
    /// #### Parameters
    ///
    /// - `amount`: the amount as the message carried it
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the amount in minor units, or -1 when absent or not a number
    public static long minorUnits(Object amount, String currency) {
        if (!(amount instanceof Number) || currency == null) {
            return -1;
        }
        int exponent = exponent(currency);
        double scale = exponent == 0 ? 1 : exponent == 3 ? 1000 : 100;
        double v = ((Number) amount).doubleValue() * scale;
        return (long) Math.floor(v + 0.5);
    }

    /// Formats a minor-unit amount as the decimal nexo expects, by the
    /// currency's ISO 4217 exponent.
    ///
    /// #### Parameters
    ///
    /// - `minor`: the amount in minor units
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the decimal text, such as 10.50
    public static String majorUnits(long minor, String currency) {
        int exponent = exponent(currency);
        if (exponent == 0) {
            return Long.toString(minor);
        }
        long div = exponent == 3 ? 1000L : 100L;
        String frac = Long.toString(minor % div);
        while (frac.length() < exponent) {
            frac = "0" + frac;
        }
        return (minor / div) + "." + frac;
    }

    private static int exponent(String currency) {
        String c = upperCurrency(currency);
        String zero = ",BIF,CLP,DJF,GNF,ISK,JPY,KMF,KRW,PYG,RWF,UGX,UYI,VND,VUV,XAF,XOF,XPF,";
        String three = ",BHD,IQD,JOD,KWD,LYD,OMR,TND,";
        if (zero.indexOf("," + c + ",") >= 0) {
            return 0;
        }
        if (three.indexOf("," + c + ",") >= 0) {
            return 3;
        }
        return 2;
    }

    /// The currency code folded to upper case by hand (locale independent).
    ///
    /// #### Parameters
    ///
    /// - `currency`: an ISO 4217 code in any case
    ///
    /// #### Returns
    ///
    /// the upper-case code
    public static String upperCurrency(String currency) {
        // Folded by hand: toUpperCase() is locale sensitive, and a Turkish
        // device would turn the i of an ISO code into a dotted capital.
        StringBuilder u = new StringBuilder(currency.length());
        for (int i = 0; i < currency.length(); i++) {
            char ch = currency.charAt(i);
            u.append(ch >= 'a' && ch <= 'z' ? (char) (ch - ('a' - 'A')) : ch);
        }
        return u.toString();
    }

    /// A ServiceID: at most ten characters and unique per sale within a
    /// day. The low digits of the clock plus a counter satisfy both.
    ///
    /// #### Returns
    ///
    /// a new ServiceID
    public static String nextServiceId() {
        serviceCounter = (serviceCounter + 1) % 100;
        long t = (System.currentTimeMillis() / 10) % 100000000L;
        String c = Integer.toString(serviceCounter);
        return t + (c.length() < 2 ? "0" + c : c);
    }

    /// The current time in ISO 8601, UTC, which nexo accepts for every
    /// TimeStamp.
    ///
    /// #### Returns
    ///
    /// such as 2026-01-08T14:19:03.530Z
    public static String timestamp() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.setTime(new Date());
        return cal.get(Calendar.YEAR) + "-" + pad(cal.get(Calendar.MONTH) + 1, 2)
                + "-" + pad(cal.get(Calendar.DAY_OF_MONTH), 2)
                + "T" + pad(cal.get(Calendar.HOUR_OF_DAY), 2)
                + ":" + pad(cal.get(Calendar.MINUTE), 2)
                + ":" + pad(cal.get(Calendar.SECOND), 2)
                + "." + pad(cal.get(Calendar.MILLISECOND), 3) + "Z";
    }

    private static String pad(int v, int width) {
        String s = Integer.toString(v);
        while (s.length() < width) {
            s = "0" + s;
        }
        return s;
    }

    /// A JSON string literal.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// #### Returns
    ///
    /// the quoted, escaped literal
    public static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                String hex = Integer.toHexString(c);
                b.append("\\u");
                for (int k = hex.length(); k < 4; k++) {
                    b.append('0');
                }
                b.append(hex);
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
