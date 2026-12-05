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

/// A submission target an administrator configured: a webhook, an address or an LTI 1.3 platform.
@Entity
public class SubmitTarget {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String kind = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String name = "";

    @Column(nullable = false)
    private String url = "";

    @Column(nullable = false)
    private String secret = "";

    @Column(nullable = false)
    private String issuer = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String clientId = "";

    @Column(nullable = false)
    private String jwksUri = "";

    /// The id.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public void setId(String id) {
        this.id = id;
    }

    /// The kind.
    public String getKind() {
        return kind;
    }

    /// Sets the kind.
    public void setKind(String kind) {
        this.kind = kind;
    }

    /// The name.
    public String getName() {
        return name;
    }

    /// Sets the name.
    public void setName(String name) {
        this.name = name;
    }

    /// The url.
    public String getUrl() {
        return url;
    }

    /// Sets the url.
    public void setUrl(String url) {
        this.url = url;
    }

    /// The secret.
    public String getSecret() {
        return secret;
    }

    /// Sets the secret.
    public void setSecret(String secret) {
        this.secret = secret;
    }

    /// The issuer.
    public String getIssuer() {
        return issuer;
    }

    /// Sets the issuer.
    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    /// The clientId.
    public String getClientId() {
        return clientId;
    }

    /// Sets the clientId.
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /// The jwksUri.
    public String getJwksUri() {
        return jwksUri;
    }

    /// Sets the jwksUri.
    public void setJwksUri(String jwksUri) {
        this.jwksUri = jwksUri;
    }
}
