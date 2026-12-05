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
package com.codenameone.office.server.scim;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

/// What a group is beyond its name: its kind (`class`, `division`, `team`,
/// `project`, any label), its parent in a hierarchy (school > grade > class,
/// company > division > team), whether it is archived, the term it runs for, the
/// privacy preset its members get, and the id the system that feeds it knows it
/// by. Kept beside [ScimGroup] rather than in it so existing tables keep working;
/// a group with no row is an unarchived top-level `group` with no term.
@Entity
public class GroupInfo {
    /// The group's id, the same as its [ScimGroup].
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String kind = "group";

    @Column(nullable = false, type = "VARCHAR(32)")
    private String parentId = "";

    @Column(nullable = false)
    private boolean archived = false;

    @Column(nullable = false)
    private long startsAt = 0L;

    @Column(nullable = false)
    private long endsAt = 0L;

    @Column(nullable = false, type = "VARCHAR(32)")
    private String policyPreset = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String externalId = "";

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }

    public long getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(long startsAt) {
        this.startsAt = startsAt;
    }

    public long getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(long endsAt) {
        this.endsAt = endsAt;
    }

    public String getPolicyPreset() {
        return policyPreset;
    }

    public void setPolicyPreset(String policyPreset) {
        this.policyPreset = policyPreset;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }
}
