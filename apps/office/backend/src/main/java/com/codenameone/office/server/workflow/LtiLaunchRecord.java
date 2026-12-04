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

/// What a verified LTI 1.3 launch told Office about one user and one assignment, kept so a
/// later Submit knows the platform, the user's platform id and the line item to score.
@Entity
public class LtiLaunchRecord {
    @Id(autoIncrement = false)
    @Column(nullable = false, type = "VARCHAR(32)")
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String username = "";

    @Column(nullable = false, type = "VARCHAR(32)")
    private String targetId = "";

    @Column(nullable = false)
    private String issuer = "";

    @Column(nullable = false)
    private String deploymentId = "";

    @Column(nullable = false)
    private String subject = "";

    @Column(nullable = false)
    private String lineItem = "";

    @Column(nullable = false)
    private String scopes = "";

    @Column(nullable = false)
    private String deepLinkReturnUrl = "";

    @Column(nullable = false)
    private String deepLinkData = "";

    /// The id.
    public String getId() {
        return id;
    }

    /// Sets the value of [#getId].
    public void setId(String v) {
        this.id = v == null ? "" : v;
    }

    /// The Office user who launched.
    public String getUsername() {
        return username;
    }

    /// Sets the value of [#getUsername].
    public void setUsername(String v) {
        this.username = v == null ? "" : v;
    }

    /// The LTI submission target launched from.
    public String getTargetId() {
        return targetId;
    }

    /// Sets the value of [#getTargetId].
    public void setTargetId(String v) {
        this.targetId = v == null ? "" : v;
    }

    /// The platform issuer (`iss`).
    public String getIssuer() {
        return issuer;
    }

    /// Sets the value of [#getIssuer].
    public void setIssuer(String v) {
        this.issuer = v == null ? "" : v;
    }

    /// The LTI deployment id.
    public String getDeploymentId() {
        return deploymentId;
    }

    /// Sets the value of [#getDeploymentId].
    public void setDeploymentId(String v) {
        this.deploymentId = v == null ? "" : v;
    }

    /// The platform's user id (`sub`), the `userId` of a score.
    public String getSubject() {
        return subject;
    }

    /// Sets the value of [#getSubject].
    public void setSubject(String v) {
        this.subject = v == null ? "" : v;
    }

    /// The AGS line item URL, empty when the launch carried none.
    public String getLineItem() {
        return lineItem;
    }

    /// Sets the value of [#getLineItem].
    public void setLineItem(String v) {
        this.lineItem = v == null ? "" : v;
    }

    /// The AGS scopes granted, space separated.
    public String getScopes() {
        return scopes;
    }

    /// Sets the value of [#getScopes].
    public void setScopes(String v) {
        this.scopes = v == null ? "" : v;
    }

    /// The deep-link return URL of a deep-linking launch, else empty.
    public String getDeepLinkReturnUrl() {
        return deepLinkReturnUrl;
    }

    /// Sets the value of [#getDeepLinkReturnUrl].
    public void setDeepLinkReturnUrl(String v) {
        this.deepLinkReturnUrl = v == null ? "" : v;
    }

    /// The deep-linking `data` to echo, else empty.
    public String getDeepLinkData() {
        return deepLinkData;
    }

    /// Sets the value of [#getDeepLinkData].
    public void setDeepLinkData(String v) {
        this.deepLinkData = v == null ? "" : v;
    }
}
