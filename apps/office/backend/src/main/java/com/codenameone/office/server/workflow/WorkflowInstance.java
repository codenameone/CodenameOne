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

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

import java.time.Instant;

/// A chain started on a document: the steps routed for it, the one it waits on and who decides it.
@Entity
public class WorkflowInstance {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String documentId = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String documentType = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String starter = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String state = "";

    @Column(nullable = false)
    private int step = 0;

    @Column(nullable = false)
    private String steps = "";

    @Column(nullable = false, type = "VARCHAR(200)")
    private String assignee = "";

    @Column(nullable = false)
    private Instant due = Instant.EPOCH;

    @Column(nullable = false, type = "VARCHAR(64)")
    private String versionHash = "";

    /// The id.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public void setId(String id) {
        this.id = id;
    }

    /// The documentId.
    public String getDocumentId() {
        return documentId;
    }

    /// Sets the documentId.
    public void setDocumentId(String documentId) {
        this.documentId = documentId;
    }

    /// The documentType.
    public String getDocumentType() {
        return documentType;
    }

    /// Sets the documentType.
    public void setDocumentType(String documentType) {
        this.documentType = documentType;
    }

    /// The starter.
    public String getStarter() {
        return starter;
    }

    /// Sets the starter.
    public void setStarter(String starter) {
        this.starter = starter;
    }

    /// The state.
    public String getState() {
        return state;
    }

    /// Sets the state.
    public void setState(String state) {
        this.state = state;
    }

    /// The step.
    public int getStep() {
        return step;
    }

    /// Sets the step.
    public void setStep(int step) {
        this.step = step;
    }

    /// The steps.
    public String getSteps() {
        return steps;
    }

    /// Sets the steps.
    public void setSteps(String steps) {
        this.steps = steps;
    }

    /// The assignee.
    public String getAssignee() {
        return assignee;
    }

    /// Sets the assignee.
    public void setAssignee(String assignee) {
        this.assignee = assignee;
    }

    /// The due.
    public Instant getDue() {
        return due;
    }

    /// Sets the due.
    public void setDue(Instant due) {
        this.due = due;
    }

    /// The versionHash.
    public String getVersionHash() {
        return versionHash;
    }

    /// Sets the versionHash.
    public void setVersionHash(String versionHash) {
        this.versionHash = versionHash;
    }
}
