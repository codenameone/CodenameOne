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

/// An approval chain for one document type; its steps in [ApprovalChain#encode] form.
@Entity
public class WorkflowDefinition {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(64)")
    private String documentType = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String name = "";

    @Column(nullable = false)
    private String steps = "";

    /// The id.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public void setId(String id) {
        this.id = id;
    }

    /// The documentType.
    public String getDocumentType() {
        return documentType;
    }

    /// Sets the documentType.
    public void setDocumentType(String documentType) {
        this.documentType = documentType;
    }

    /// The name.
    public String getName() {
        return name;
    }

    /// Sets the name.
    public void setName(String name) {
        this.name = name;
    }

    /// The steps.
    public String getSteps() {
        return steps;
    }

    /// Sets the steps.
    public void setSteps(String steps) {
        this.steps = steps;
    }
}
