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

/// The caller's storage: who pays for the documents they own, what that payer holds
/// and may hold, and whether the caller may raise it.
///
/// `accountKind` is `user` (the caller's own account or free tier), `group` or `org`;
/// `accountId` is the account's id, or `free:<user>` for the free tier; `plan` is the
/// label, `free` for the free tier. `quotaBytes` is -1 when unlimited and `paidUntil`
/// 0 when the plan does not lapse. `usedBytes` is what the whole account holds, so
/// for a group or the organization it includes colleagues' documents.
@Mapped
public record StoragePlanDto(String accountKind, String accountId, String accountName, String plan,
        long usedBytes, long quotaBytes, long paidUntil, boolean canUpgrade) {
}
