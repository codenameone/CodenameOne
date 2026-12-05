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

/// One entry of an approval's history: a start, a decision or a delegation, with the signed record when one came.
@Entity
public class WorkflowEvent {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(32)")
    private String instanceId = "";

    @Column(nullable = false)
    private Instant at = Instant.EPOCH;

    @Column(nullable = false, type = "VARCHAR(190)")
    private String actor = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String decision = "";

    @Column(nullable = false)
    private int step = 0;

    @Column(nullable = false)
    private String comment = "";

    @Column(nullable = false)
    private String signature = "";

    /// The id.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public void setId(String id) {
        this.id = id;
    }

    /// The instanceId.
    public String getInstanceId() {
        return instanceId;
    }

    /// Sets the instanceId.
    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

    /// The at.
    public Instant getAt() {
        return at;
    }

    /// Sets the at.
    public void setAt(Instant at) {
        this.at = at;
    }

    /// The actor.
    public String getActor() {
        return actor;
    }

    /// Sets the actor.
    public void setActor(String actor) {
        this.actor = actor;
    }

    /// The decision.
    public String getDecision() {
        return decision;
    }

    /// Sets the decision.
    public void setDecision(String decision) {
        this.decision = decision;
    }

    /// The step.
    public int getStep() {
        return step;
    }

    /// Sets the step.
    public void setStep(int step) {
        this.step = step;
    }

    /// The comment.
    public String getComment() {
        return comment;
    }

    /// Sets the comment.
    public void setComment(String comment) {
        this.comment = comment;
    }

    /// The signature.
    public String getSignature() {
        return signature;
    }

    /// Sets the signature.
    public void setSignature(String signature) {
        this.signature = signature;
    }
}
