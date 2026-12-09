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
package com.codename1.pos;

import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.ui.Image;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import java.util.HashMap;
import java.util.Map;

/// An Epson network receipt printer driven through ePOS-Print, the XML
/// service built into Epson's TM-m30, TM-T88VI/VII and other ePOS-capable
/// models. The app posts each receipt to the printer over HTTP on the shop
/// network; no driver or SDK is involved.
///
/// ```java
/// EpsonEposPrinter printer = new EpsonEposPrinter("192.168.1.61");
/// printer.print(new com.codename1.pos.ReceiptDocument().line("Hello").cut());
/// printer.open();
/// ```
///
/// Enable ePOS-Print in the printer's web configuration first. A printer
/// set up for HTTPS only needs `setSecure(true)`; its self-signed
/// certificate is then accepted with `setTransport` and an
/// [HttpTerminalTransport] marked insecure.
public class EpsonEposPrinter implements ReceiptPrinter, CashDrawer {
    private final String host;
    private String deviceId = "local_printer";
    private int timeout = 10000;
    private boolean secure;
    private TerminalTransport transport = new HttpTerminalTransport();

    /// Creates a printer.
    ///
    /// #### Parameters
    ///
    /// - `host`: the printer's address on the shop network
    public EpsonEposPrinter(String host) {
        if (host == null || host.length() == 0) {
            throw new IllegalArgumentException("host");
        }
        this.host = host;
    }

    /// Sets the device ID configured on the printer; "local_printer" by
    /// default.
    ///
    /// #### Parameters
    ///
    /// - `deviceId`: the ID
    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    /// Sets how long the printer may take to print, in milliseconds.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout; 10000 by default
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    /// Uses HTTPS instead of HTTP.
    ///
    /// #### Parameters
    ///
    /// - `secure`: true for HTTPS
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    /// Replaces the HTTP transport, for tests or a custom network setup.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(TerminalTransport transport) {
        this.transport = transport;
    }

    @Override
    public AsyncResource<Boolean> print(ReceiptDocument receipt) {
        return send(render(receipt));
    }

    /// Opens the drawer connected to the printer's drawer port.
    @Override
    public AsyncResource<Boolean> open() {
        return send("<pulse drawer=\"drawer_1\" time=\"pulse_100\"/>");
    }

    /// The ePOS-Print document for a receipt, without the SOAP envelope.
    ///
    /// #### Parameters
    ///
    /// - `receipt`: the receipt
    ///
    /// #### Returns
    ///
    /// the XML body of an `epos-print` element
    public static String render(ReceiptDocument receipt) {
        StringBuilder x = new StringBuilder();
        for (ReceiptDocument.Op op : receipt.getOps()) {
            switch (op.getType()) {
                case ReceiptDocument.Op.LINE:
                    x.append("<text>");
                    escape(x, op.getText());
                    x.append("&#10;</text>");
                    break;
                case ReceiptDocument.Op.BOLD:
                    x.append("<text em=\"").append(op.getValue() != 0).append("\"/>");
                    break;
                case ReceiptDocument.Op.UNDERLINE:
                    x.append("<text ul=\"").append(op.getValue() != 0).append("\"/>");
                    break;
                case ReceiptDocument.Op.ALIGN:
                    x.append("<text align=\"").append(op.getValue() == ReceiptDocument.CENTER ? "center"
                            : op.getValue() == ReceiptDocument.RIGHT ? "right" : "left").append("\"/>");
                    break;
                case ReceiptDocument.Op.SIZE:
                    x.append("<text width=\"").append(op.getValue()).append("\" height=\"")
                            .append(op.getValue()).append("\"/>");
                    break;
                case ReceiptDocument.Op.FEED:
                    x.append("<feed line=\"").append(op.getValue()).append("\"/>");
                    break;
                case ReceiptDocument.Op.QR:
                    x.append("<symbol type=\"qrcode_model_2\" level=\"level_m\" width=\"6\">");
                    escape(x, op.getText());
                    x.append("</symbol>");
                    break;
                case ReceiptDocument.Op.BARCODE:
                    x.append("<barcode type=\"code128\" hri=\"below\" width=\"2\" height=\"64\">{B");
                    escape(x, op.getText());
                    x.append("</barcode>");
                    break;
                case ReceiptDocument.Op.IMAGE:
                    image(x, op.getImage());
                    break;
                case ReceiptDocument.Op.CUT:
                    x.append("<cut type=\"feed\"/>");
                    break;
                default:
                    break;
            }
        }
        return x.toString();
    }

    private static void image(StringBuilder x, Image img) {
        if (img == null) {
            return;
        }
        x.append("<image width=\"").append(img.getWidth()).append("\" height=\"").append(img.getHeight())
                .append("\" color=\"color_1\" mode=\"mono\">")
                .append(Base64.encodeNoNewline(EscPosPrinter.monoRaster(img)))
                .append("</image>");
    }

    static void escape(StringBuilder x, String s) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': x.append("&lt;"); break;
                case '>': x.append("&gt;"); break;
                case '&': x.append("&amp;"); break;
                case '"': x.append("&quot;"); break;
                default:
                    if (c < 0x20) {
                        x.append(' ');
                    } else {
                        x.append(c);
                    }
            }
        }
    }

    private String url() {
        return (secure ? "https://" : "http://") + host + "/cgi-bin/epos/service.cgi?devid=" + deviceId
                + "&timeout=" + timeout;
    }

    private AsyncResource<Boolean> send(String body) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        String soap = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>"
                + "<epos-print xmlns=\"http://www.epson-pos.com/schemas/2011/03/epos-print\">"
                + body + "</epos-print></s:Body></s:Envelope>";
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("SOAPAction", "\"\"");
        transport.send("POST", url(), headers, "text/xml; charset=utf-8", soap, new Answer(out));
        return out;
    }

    private static final class Answer implements TerminalTransport.Callback {
        private final AsyncResource<Boolean> out;

        Answer(AsyncResource<Boolean> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, String body) {
            if (status / 100 != 2) {
                out.error(new java.io.IOException("The printer answered HTTP " + status));
                return;
            }
            String b = body == null ? "" : body;
            if (b.indexOf("success=\"true\"") >= 0) {
                out.complete(Boolean.TRUE);
                return;
            }
            String code = attribute(b, "code");
            out.error(new java.io.IOException("The printer refused the job"
                    + (code == null || code.length() == 0 ? "" : ": " + code)));
        }

        @Override
        public void onError(Throwable error) {
            out.error(error);
        }
    }

    static String attribute(String xml, String name) {
        String key = name + "=\"";
        int i = xml.indexOf(key);
        if (i < 0) {
            return null;
        }
        int start = i + key.length();
        int end = xml.indexOf('"', start);
        return end < 0 ? null : xml.substring(start, end);
    }
}
