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

/// Who pays for a document, as [StoragePlans#resolve] decided: an account, or the
/// owner's free tier.
public final class Payer {
    /// The prefix of a free-tier payer's key; the owner's name follows.
    public static final String FREE = "free:";

    private final String key;
    private final String kind;
    private final String ownerId;
    private final String name;
    private final String plan;
    private final long quotaBytes;
    private final long paidUntil;
    private final String backend;

    Payer(String key, String kind, String ownerId, String name, String plan, long quotaBytes, long paidUntil,
            String backend) {
        this.key = key;
        this.kind = kind;
        this.ownerId = ownerId;
        this.name = name;
        this.plan = plan;
        this.quotaBytes = quotaBytes;
        this.paidUntil = paidUntil;
        this.backend = backend;
    }

    /// The key usage is kept under: the account's id, or `free:<owner>`.
    public String getKey() {
        return key;
    }

    /// [StorageAccount#USER], [StorageAccount#GROUP] or [StorageAccount#ORG]; a free
    /// tier is a user's.
    public String getKind() {
        return kind;
    }

    /// The user name, the group id, or "" for the organization.
    public String getOwnerId() {
        return ownerId;
    }

    /// What a person calls the payer: the e-mail, the group's name, the server's name.
    public String getName() {
        return name;
    }

    /// The plan's label; `free` for the free tier.
    public String getPlan() {
        return plan;
    }

    /// Bytes the payer may hold; -1 is unlimited.
    public long getQuotaBytes() {
        return quotaBytes;
    }

    /// When the plan lapses, or 0.
    public long getPaidUntil() {
        return paidUntil;
    }

    /// The account's backend ([StorageAccount#HOSTED], or an own bucket's), or ""
    /// for the free tier, which holds no account.
    public String getBackend() {
        return backend;
    }
}
