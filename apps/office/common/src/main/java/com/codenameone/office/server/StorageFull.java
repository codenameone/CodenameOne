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
package com.codenameone.office.server;

import com.codename1.io.JSONParser;
import com.codenameone.office.api.StoragePlanDto;

import java.io.IOException;
import java.io.StringReader;
import java.util.Map;

/// Why the server refused a write: the account that pays for the document is full.
///
/// The server answers such a write with HTTP 413 and a JSON body whose `error` is
/// `quota`; the other 413s (a document or a blob past its size limit) are plain text and
/// are not this. [#parse] reads that body; [#fromPlan] builds the same picture from the
/// account's plan when only the status reached the client.
public final class StorageFull {
    private final String accountKind;
    private final String accountName;
    private final String plan;
    private final long usedBytes;
    private final long quotaBytes;
    private final long requestedBytes;
    private final boolean canUpgrade;

    /// The refusal, field by field.
    ///
    /// #### Parameters
    ///
    /// - `accountKind`: `user`, `group` or `org`
    /// - `accountName`: who pays, as people know them
    /// - `plan`: the plan's label
    /// - `usedBytes`: what the account holds
    /// - `quotaBytes`: what it may hold, -1 for no limit
    /// - `requestedBytes`: what the write would have added
    /// - `canUpgrade`: whether this person may get the account more space
    public StorageFull(String accountKind, String accountName, String plan, long usedBytes, long quotaBytes,
            long requestedBytes, boolean canUpgrade) {
        this.accountKind = accountKind == null ? StorageText.USER : accountKind;
        this.accountName = accountName;
        this.plan = plan;
        this.usedBytes = usedBytes;
        this.quotaBytes = quotaBytes;
        this.requestedBytes = requestedBytes;
        this.canUpgrade = canUpgrade;
    }

    /// Reads a 413 body.
    ///
    /// #### Parameters
    ///
    /// - `body`: the answer's body, as text
    ///
    /// #### Returns
    ///
    /// the refusal, or null when the body is not a quota refusal (plain text, or JSON
    /// without `"error":"quota"`)
    public static StorageFull parse(String body) {
        if (body == null) {
            return null;
        }
        String t = body.trim();
        if (!t.startsWith("{")) {
            return null;
        }
        Map<String, Object> m;
        try {
            m = new JSONParser().parseJSON(new StringReader(t));
        } catch (IOException ex) {
            return null;
        }
        if (m == null || !"quota".equals(m.get("error"))) {
            return null;
        }
        return new StorageFull(text(m.get("accountKind")), text(m.get("accountName")), text(m.get("plan")),
                number(m.get("usedBytes")), number(m.get("quotaBytes")), number(m.get("requestedBytes")),
                flag(m.get("canUpgrade")));
    }

    /// The refusal as the account's plan describes it, when the body did not reach the client.
    ///
    /// #### Parameters
    ///
    /// - `p`: the plan `GET /api/storage` answered
    /// - `requested`: what the write would have added, or -1 when not known
    ///
    /// #### Returns
    ///
    /// the refusal, or null when the plan has room for the write (the 413 was something else)
    public static StorageFull fromPlan(StoragePlanDto p, long requested) {
        if (p == null || p.quotaBytes() < 0) {
            return null;
        }
        if (requested >= 0 && p.usedBytes() + requested <= p.quotaBytes()) {
            return null;
        }
        return new StorageFull(p.accountKind(), p.accountName(), p.plan(), p.usedBytes(), p.quotaBytes(),
                Math.max(0, requested), p.canUpgrade());
    }

    private static String text(Object o) {
        return o == null ? null : o.toString();
    }

    private static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof String) {
            try {
                return (long) Double.parseDouble((String) o);
            } catch (NumberFormatException ex) {
                return 0;
            }
        }
        return 0;
    }

    private static boolean flag(Object o) {
        if (o instanceof Boolean) {
            return (Boolean) o;
        }
        return o != null && "true".equals(o.toString());
    }

    /// `user`, `group` or `org`.
    public String getAccountKind() {
        return accountKind;
    }

    /// Who pays, as people know them; may be null.
    public String getAccountName() {
        return accountName;
    }

    /// The plan's label; may be null.
    public String getPlan() {
        return plan;
    }

    /// What the account holds, in bytes.
    public long getUsedBytes() {
        return usedBytes;
    }

    /// What the account may hold, in bytes; -1 for no limit.
    public long getQuotaBytes() {
        return quotaBytes;
    }

    /// What the refused write would have added, in bytes.
    public long getRequestedBytes() {
        return requestedBytes;
    }

    /// Whether this person may get the account more space.
    public boolean canUpgrade() {
        return canUpgrade;
    }
}
