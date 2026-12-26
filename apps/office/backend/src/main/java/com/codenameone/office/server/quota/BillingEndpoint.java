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
package com.codenameone.office.server.quota;

import com.codename1.backend.Crypto;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RequestHeader;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Value;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.documents.Documents;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/// The billing hook: a payment processor sets a plan once it has been paid for.
///
/// Off (404) unless `office.billing.secret` is set. The caller signs the exact body
/// with HMAC-SHA256 under that secret and sends `X-Office-Signature: sha256=<hex>`.
/// The body is a JSON object:
///
/// ```json
/// {"ownerKind":"user","ownerId":"ann@example.com","plan":"Pro","quotaBytes":10737418240,
///  "paidUntil":1767225600000,"issuedAt":1764547200000}
/// ```
///
/// `ownerKind` is `user`, `group` (with the group's id) or `org`; `quotaBytes` -1 is
/// unlimited; `paidUntil` 0 never lapses. `issuedAt` (epoch ms) must be within five
/// minutes of the server's clock, so a captured request cannot be replayed later to
/// restore a plan that has since been changed, and must be newer than the last request
/// applied for the same owner, so one captured inside that window cannot undo a later change
/// either. A bad signature or a stale request answers 401, an out-of-order one 409, and
/// neither changes anything.
@RestController
public class BillingEndpoint {
    /// Where the hook listens.
    public static final String PATH = "/api/billing/plan";
    /// The header that carries the signature.
    public static final String SIGNATURE = "X-Office-Signature";
    private static final String SCHEME = "sha256=";
    private static final long WINDOW_MILLIS = 300000L;
    private static final String CONTENT = "application/json";

    private final StoragePlans plans;
    private final Documents documents;
    private final byte[] secret;

    public BillingEndpoint(StoragePlans plans, Documents documents,
            @Value("${office.billing.secret:}") String secret) {
        this.plans = plans;
        this.documents = documents;
        this.secret = secret == null ? new byte[0] : secret.trim().getBytes(StandardCharsets.UTF_8);
    }

    /// The signature of `body` under `secret`, as the header carries it.
    static String sign(byte[] secret, String body) {
        return SCHEME + Ids.hex(Crypto.hmacSha256(secret, body.getBytes(StandardCharsets.UTF_8)));
    }

    @PostMapping(PATH)
    public HttpServer.Response plan(@RequestHeader(value = SIGNATURE, required = false) String signature,
            @RequestBody String body) throws IOException {
        if (secret.length == 0) {
            return text(404, "Not found");
        }
        String text = body == null ? "" : body;
        byte[] expected = sign(secret, text).getBytes(StandardCharsets.UTF_8);
        byte[] given = (signature == null ? "" : signature.trim()).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, given)) {
            return text(401, "Bad signature");
        }
        Map in = Json.parseObject(text);
        long issued = number(in.get("issuedAt"));
        if (Math.abs(System.currentTimeMillis() - issued) > WINDOW_MILLIS) {
            return text(401, "The request is stale");
        }
        StorageAccount a = plans.grantIssued("billing", string(in.get("ownerKind")), string(in.get("ownerId")),
                number(in.get("quotaBytes")), number(in.get("paidUntil")), string(in.get("plan")), issued);
        documents.recountStorage();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", a.getId());
        out.put("ownerKind", a.getOwnerKind());
        out.put("ownerId", a.getOwnerId());
        out.put("plan", a.getPlan());
        out.put("quotaBytes", Long.valueOf(a.getQuotaBytes()));
        out.put("paidUntil", Long.valueOf(a.getPaidUntil()));
        return new HttpServer.Response(200, CONTENT, Json.write(out).getBytes(StandardCharsets.UTF_8));
    }

    private static String string(Object o) {
        return o == null ? "" : o.toString();
    }

    private static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        try {
            return o == null ? 0L : Long.parseLong(o.toString().trim());
        } catch (NumberFormatException bad) {
            return 0L;
        }
    }

    private static HttpServer.Response text(int status, String message) {
        return new HttpServer.Response(status, "text/plain; charset=utf-8",
                message.getBytes(StandardCharsets.UTF_8));
    }
}
