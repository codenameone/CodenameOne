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

/// An account's connection to a bucket of its own, and the move of its documents
/// between stores. The id is the account's ([StorageAccount#key]); the row stays
/// after a move finishes, to remember the plan the account had before it connected.
///
/// While a move runs, `source*` describe the bucket the content leaves (empty when
/// it leaves the server's own store) with its credential, encrypted as the
/// account's is; stubs still naming it carry `sourceTag`. They are cleared, the
/// credential with them, only once every document has moved.
///
/// The table is new, so `cn1.orm.createTables` creates it on an existing database.
@Entity
public class StorageMigration {
    /// No move has been asked for.
    public static final String NONE = "none";
    /// Documents are being moved.
    public static final String RUNNING = "running";
    /// The last pass left documents behind; the next one retries them.
    public static final String FAILED = "failed";
    /// Every document is where its account writes.
    public static final String DONE = "done";

    @Id(autoIncrement = false)
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String state = "none";

    @Column(nullable = false, type = "VARCHAR(32)")
    private String sourceProvider = "";

    @Column(nullable = false, type = "VARCHAR(255)")
    private String sourceEndpoint = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String sourceRegion = "";

    @Column(nullable = false, type = "VARCHAR(255)")
    private String sourceBucket = "";

    @Column(nullable = false)
    private String sourceCredential = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String sourceTag = "";

    @Column(nullable = false)
    private long done;

    @Column(nullable = false)
    private long total;

    @Column(nullable = false)
    private long failed;

    @Column(nullable = false, type = "VARCHAR(255)")
    private String lastError = "";

    @Column(nullable = false)
    private long priorQuota;

    @Column(nullable = false, type = "VARCHAR(64)")
    private String priorPlan = "";

    @Column(nullable = false)
    private long priorPaidUntil;

    @Column(nullable = false)
    private int created;

    @Column(nullable = false)
    private long updatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getSourceProvider() {
        return sourceProvider;
    }

    public void setSourceProvider(String sourceProvider) {
        this.sourceProvider = sourceProvider;
    }

    public String getSourceEndpoint() {
        return sourceEndpoint;
    }

    public void setSourceEndpoint(String sourceEndpoint) {
        this.sourceEndpoint = sourceEndpoint;
    }

    public String getSourceRegion() {
        return sourceRegion;
    }

    public void setSourceRegion(String sourceRegion) {
        this.sourceRegion = sourceRegion;
    }

    public String getSourceBucket() {
        return sourceBucket;
    }

    public void setSourceBucket(String sourceBucket) {
        this.sourceBucket = sourceBucket;
    }

    public String getSourceCredential() {
        return sourceCredential;
    }

    public void setSourceCredential(String sourceCredential) {
        this.sourceCredential = sourceCredential;
    }

    public String getSourceTag() {
        return sourceTag;
    }

    public void setSourceTag(String sourceTag) {
        this.sourceTag = sourceTag;
    }

    public long getDone() {
        return done;
    }

    public void setDone(long done) {
        this.done = done;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public long getFailed() {
        return failed;
    }

    public void setFailed(long failed) {
        this.failed = failed;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public long getPriorQuota() {
        return priorQuota;
    }

    public void setPriorQuota(long priorQuota) {
        this.priorQuota = priorQuota;
    }

    public String getPriorPlan() {
        return priorPlan;
    }

    public void setPriorPlan(String priorPlan) {
        this.priorPlan = priorPlan;
    }

    public long getPriorPaidUntil() {
        return priorPaidUntil;
    }

    public void setPriorPaidUntil(long priorPaidUntil) {
        this.priorPaidUntil = priorPaidUntil;
    }

    public int getCreated() {
        return created;
    }

    public void setCreated(int created) {
        this.created = created;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    /// Whether a move is under way, or left documents behind.
    public boolean isMoving() {
        return RUNNING.equals(state) || FAILED.equals(state);
    }

    @Override
    public String toString() {
        return "StorageMigration[" + id + " " + state + " " + done + "/" + total + "]";
    }
}
