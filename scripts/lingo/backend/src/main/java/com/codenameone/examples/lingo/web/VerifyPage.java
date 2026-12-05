/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.RestController;
import com.codenameone.examples.lingo.api.VerificationDto;
import com.codenameone.examples.lingo.cert.Certificates;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/// The page the QR code on a certificate opens: who earned it, for what,
/// and whether the signature on the PDF the server holds is intact.
///
/// It is a page and not the app because whoever checks a certificate -- an
/// employer, a school -- has no account and no app.
@RestController
public class VerifyPage {
    private final Certificates certificates;

    public VerifyPage(Certificates certificates) {
        this.certificates = certificates;
    }

    @GetMapping("/verify/{id}")
    public HttpServer.Response verify(@PathVariable("id") String id) throws IOException {
        VerificationDto result = certificates.verify(id);
        return new HttpServer.Response(result.found() ? 200 : 404, "text/html; charset=utf-8",
                page(result).getBytes(StandardCharsets.UTF_8))
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
                .header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "no-store");
    }

    static String page(VerificationDto r) {
        String state;
        String detail;
        String color;
        if (!r.found()) {
            state = "Not found";
            detail = "No certificate has this number. Check the address you were given.";
            color = "#c5292a";
        } else if (r.valid()) {
            state = "Genuine";
            detail = "The signature is intact and was made by " + escape(r.signer())
                    + ". Nothing in the certificate has changed since it was issued.";
            color = "#12805c";
        } else {
            state = "Not valid";
            detail = "The certificate exists, but its signature does not check out.";
            color = "#c5292a";
        }
        StringBuilder out = new StringBuilder();
        out.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>Lingo certificate check</title><style>")
                .append("body{margin:0;font-family:-apple-system,Segoe UI,Roboto,sans-serif;")
                .append("background:#f4f5f8;color:#12161c}")
                .append("main{max-width:520px;margin:48px auto;padding:0 16px}")
                .append(".card{background:#fff;border-radius:20px;padding:28px;")
                .append("box-shadow:0 8px 30px rgba(16,24,40,.08)}")
                .append(".brand{color:#4f46e5;font-weight:800;letter-spacing:.3em;font-size:13px}")
                .append(".state{display:inline-block;margin:18px 0 6px;padding:6px 14px;")
                .append("border-radius:999px;color:#fff;font-weight:700;background:").append(color)
                .append("}h1{font-size:26px;margin:14px 0 4px}p{color:#667085;line-height:1.5}")
                .append("dl{display:grid;grid-template-columns:auto 1fr;gap:8px 16px;margin:20px 0 0}")
                .append("dt{color:#667085}dd{margin:0;font-weight:600}")
                .append("@media(prefers-color-scheme:dark){body{background:#12161c;color:#f2f4f7}")
                .append(".card{background:#1c222b}dd{color:#f2f4f7}}")
                .append("</style></head><body><main><div class=\"card\">")
                .append("<div class=\"brand\">LINGO</div>")
                .append("<div class=\"state\">").append(state).append("</div>");
        if (r.found()) {
            out.append("<h1>").append(escape(r.learnerName())).append("</h1>")
                    .append("<p>completed <b>").append(escape(r.courseTitle())).append("</b></p>");
        }
        out.append("<p>").append(detail).append("</p>");
        if (r.found()) {
            out.append("<dl><dt>Issued</dt><dd>").append(Certificates.date(r.issuedAt()))
                    .append("</dd><dt>Number</dt><dd>").append(escape(r.id()))
                    .append("</dd><dt>Signature</dt><dd>").append(escape(r.algorithm()))
                    .append(r.wholeDocument() ? ", whole document" : ", partial").append("</dd></dl>");
        }
        out.append("</div></main></body></html>");
        return out.toString();
    }

    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int iter = 0; iter < text.length(); iter++) {
            char ch = text.charAt(iter);
            switch (ch) {
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '&':
                    out.append("&amp;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&#39;");
                    break;
                default:
                    out.append(ch);
            }
        }
        return out.toString();
    }
}
