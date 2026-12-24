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

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

/// A storage plan held by a user, a group or the organization.
///
/// The id is `<ownerKind>:<ownerId>` (`user:ann@example.com`, `group:<group id>`,
/// `org:`), so an owner has at most one account and granting twice changes the one
/// there is. Nobody needs a row to store anything: an owner without one is on the
/// free tier, which is not a row at all (see [StoragePlans#resolve]).
///
/// The table is new, so `cn1.orm.createTables` creates it on an existing database;
/// no existing table gains a column.
@Entity
public class StorageAccount {
    /// An account a user holds for their own documents.
    public static final String USER = "user";
    /// An account a group holds for its members, and those of the groups under it.
    public static final String GROUP = "group";
    /// The organization's account, for everyone no nearer account covers.
    public static final String ORG = "org";
    /// Content kept in the server's own store, `office.storage.url`.
    public static final String HOSTED = "hosted";

    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String ownerKind = USER;

    @Column(nullable = false, type = "VARCHAR(190)")
    private String ownerId = "";

    /// Bytes the account may hold; -1 is unlimited.
    @Column(nullable = false)
    private long quotaBytes;

    @Column(nullable = false, type = "VARCHAR(64)")
    private String plan = "";

    /// When a paid plan lapses, in epoch milliseconds; 0 for a plan that does not.
    @Column(nullable = false)
    private long paidUntil;

    /// Where the account's content goes: [#HOSTED], or a bucket of the account's own.
    @Column(nullable = false, type = "VARCHAR(16)")
    private String backend = HOSTED;

    // The descriptor of a bucket of the account's own. Empty for a hosted account;
    // connecting one is a later change, and these are the columns it fills.
    @Column(nullable = false, type = "VARCHAR(32)")
    private String provider = "";

    @Column(nullable = false, type = "VARCHAR(255)")
    private String endpoint = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String region = "";

    @Column(nullable = false, type = "VARCHAR(255)")
    private String bucket = "";

    /// The bucket's credential, encrypted with a server key; never stored in the clear.
    @Column(nullable = false)
    private String credential = "";

    @Column(nullable = false)
    private long updatedAt;

    /// The id of the account `ownerKind`/`ownerId` holds or would hold.
    ///
    /// #### Parameters
    ///
    /// - `ownerKind`: [#USER], [#GROUP] or [#ORG]
    /// - `ownerId`: the user name, the group id, or "" for the organization
    ///
    /// #### Returns
    ///
    /// the key
    public static String key(String ownerKind, String ownerId) {
        return ownerKind + ":" + (ORG.equals(ownerKind) ? "" : ownerId);
    }

    /// Whether the plan is in force at `now`: one whose paid-until date has passed
    /// covers nobody, and resolution falls through to the next level.
    ///
    /// #### Parameters
    ///
    /// - `now`: epoch milliseconds
    ///
    /// #### Returns
    ///
    /// true while it applies
    public boolean isActive(long now) {
        return paidUntil <= 0 || paidUntil > now;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerKind() {
        return ownerKind;
    }

    public void setOwnerKind(String ownerKind) {
        this.ownerKind = ownerKind;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public long getQuotaBytes() {
        return quotaBytes;
    }

    public void setQuotaBytes(long quotaBytes) {
        this.quotaBytes = quotaBytes;
    }

    public String getPlan() {
        return plan;
    }

    public void setPlan(String plan) {
        this.plan = plan;
    }

    public long getPaidUntil() {
        return paidUntil;
    }

    public void setPaidUntil(long paidUntil) {
        this.paidUntil = paidUntil;
    }

    public String getBackend() {
        return backend;
    }

    public void setBackend(String backend) {
        this.backend = backend;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getCredential() {
        return credential;
    }

    public void setCredential(String credential) {
        this.credential = credential;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    /// Names the account and its bucket; never the credential.
    @Override
    public String toString() {
        return "StorageAccount[" + id + " " + backend + " " + provider + " " + bucket + " credential=<redacted>]";
    }
}
