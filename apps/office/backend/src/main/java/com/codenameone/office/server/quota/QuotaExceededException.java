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

import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/// A write that would take the paying account over its quota: HTTP 413, with a body
/// a client turns into a guided upgrade rather than a bare error.
///
/// A [ResponseStatusException]'s reason is the whole body and no header can be set
/// from a generated endpoint, so the body is a JSON object:
///
/// ```json
/// {"error":"quota","message":"...","accountKind":"user","accountId":"free:ann@example.com",
///  "accountName":"ann@example.com","plan":"free","usedBytes":104000000,
///  "quotaBytes":104857600,"requestedBytes":2000000,"canUpgrade":true}
/// ```
///
/// `error` is always `quota`, which tells it from the other 413s (a document past
/// its size limit, a session blob past its own), whose bodies are plain text.
public class QuotaExceededException extends ResponseStatusException {
    private static final long serialVersionUID = 1L;

    /// The value of `error` in the body.
    public static final String ERROR = "quota";

    /// The refusal of a write of `requested` more bytes against `payer`.
    ///
    /// #### Parameters
    ///
    /// - `payer`: the account that pays
    /// - `used`: what it holds now
    /// - `requested`: what the write would add
    /// - `canUpgrade`: whether the caller may raise this account's quota
    public QuotaExceededException(Payer payer, long used, long requested, boolean canUpgrade) {
        super(413, body(payer, used, requested, canUpgrade));
    }

    private static String body(Payer payer, long used, long requested, boolean canUpgrade) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("error", ERROR);
        out.put("message", StorageAccount.GROUP.equals(payer.getKind()) || StorageAccount.ORG.equals(payer.getKind())
                ? "Your organization's storage is full" : "Your storage is full");
        out.put("accountKind", payer.getKind());
        out.put("accountId", payer.getKey());
        out.put("accountName", payer.getName());
        out.put("plan", payer.getPlan());
        out.put("usedBytes", Long.valueOf(used));
        out.put("quotaBytes", Long.valueOf(payer.getQuotaBytes()));
        out.put("requestedBytes", Long.valueOf(requested));
        out.put("canUpgrade", Boolean.valueOf(canUpgrade));
        return Json.write(out);
    }
}
