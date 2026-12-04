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
package com.codenameone.office.server.workflow;

import com.codename1.backend.Crypto;
import com.codenameone.office.server.Ids;

import java.io.IOException;

/// Signs a webhook delivery the way GitHub and Stripe do, so a receiver can check it
/// with a few lines: header `X-Office-Signature: t=<seconds>,v1=<hex>` where the hex is
/// HMAC-SHA256 under the target's secret of `<seconds>.` followed by the body bytes.
/// The timestamp is inside the MAC, so a captured delivery cannot be replayed later
/// than the receiver's tolerance.
public final class WebhookSigner {
    /// The header the signature travels in.
    public static final String HEADER = "X-Office-Signature";

    private WebhookSigner() {
    }

    /// The header value for a body sent at `epochSeconds`.
    public static String sign(byte[] secret, long epochSeconds, byte[] body) throws IOException {
        return "t=" + epochSeconds + ",v1=" + Ids.hex(Crypto.hmacSha256(secret, signed(epochSeconds, body)));
    }

    /// Whether `header` is a valid signature of `body` under `secret`, made no more
    /// than `toleranceSeconds` away from `nowSeconds`.
    public static boolean verify(byte[] secret, String header, byte[] body, long nowSeconds, long toleranceSeconds)
            throws IOException {
        if (header == null || !header.startsWith("t=")) {
            return false;
        }
        int comma = header.indexOf(",v1=");
        if (comma < 0) {
            return false;
        }
        long t;
        try {
            t = Long.parseLong(header.substring(2, comma));
        } catch (NumberFormatException bad) {
            return false;
        }
        if (Math.abs(nowSeconds - t) > toleranceSeconds) {
            return false;
        }
        byte[] expected = Ids.hex(Crypto.hmacSha256(secret, signed(t, body))).getBytes("UTF-8");
        return Crypto.equalsConstantTime(expected, header.substring(comma + 4).getBytes("UTF-8"));
    }

    private static byte[] signed(long t, byte[] body) throws IOException {
        byte[] prefix = (t + ".").getBytes("UTF-8");
        byte[] out = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        System.arraycopy(body, 0, out, prefix.length, body.length);
        return out;
    }
}
