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
package com.codenameone.office.api;

import com.codename1.annotations.Mapped;

/// What an organization's administrator decides for every account on the
/// server: how the apps look, who documents may be shared with, whether
/// macros and AI run, whether new documents are end-to-end encrypted, and how
/// long deleted work is kept.
///
/// `sharing` is `internal` (accounts on this server only), `domains` (only
/// addresses in `allowedDomains`, a comma separated list) or `open`.
/// `macros` is `disabled`, `signed` or `allowed`; `ai` is `any` (the default: no restriction), `none`, `local` or
/// `org` (only `aiEndpoint`). `logoData` is a base64 image used when there is
/// no `logoUrl`; colors are `#rrggbb`.
@Mapped
public record PolicyDto(String orgName, String logoUrl, String logoData, String primaryColor,
        String accentColor, String fontFamily, String sharing, String allowedDomains,
        boolean publicLinks, String macros, String ai, String aiEndpoint,
        boolean endToEndDefault, int retentionDays, boolean legalHold, String residency,
        String macroSigningKeys) {
}
