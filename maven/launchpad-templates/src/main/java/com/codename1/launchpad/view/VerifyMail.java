/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.launchpad.view;

/// The model of the double opt-in mail.
public final class VerifyMail {
    private String siteTitle;
    private String verifyUrl;
    private String statusUrl;
    private String unsubscribeUrl;

    /// Returns the siteTitle.
    public String getSiteTitle() {
        return siteTitle;
    }

    /// Sets the siteTitle.
    public VerifyMail setSiteTitle(String value) {
        this.siteTitle = value;
        return this;
    }

    /// Returns the verifyUrl.
    public String getVerifyUrl() {
        return verifyUrl;
    }

    /// Sets the verifyUrl.
    public VerifyMail setVerifyUrl(String value) {
        this.verifyUrl = value;
        return this;
    }

    /// Returns the statusUrl.
    public String getStatusUrl() {
        return statusUrl;
    }

    /// Sets the statusUrl.
    public VerifyMail setStatusUrl(String value) {
        this.statusUrl = value;
        return this;
    }

    /// Returns the unsubscribeUrl.
    public String getUnsubscribeUrl() {
        return unsubscribeUrl;
    }

    /// Sets the unsubscribeUrl.
    public VerifyMail setUnsubscribeUrl(String value) {
        this.unsubscribeUrl = value;
        return this;
    }
}
