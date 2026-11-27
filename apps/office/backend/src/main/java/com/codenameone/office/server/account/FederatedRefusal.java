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
package com.codenameone.office.server.account;

/// A federated sign-in [FederatedAccounts] will not let through. The message
/// is written for the person signing in, and is what the refusal page shows.
public class FederatedRefusal extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String code;
    private final String registrationId;
    private final String subject;
    private final String address;

    public FederatedRefusal(String code, String message) {
        this(code, message, null, null, null);
    }

    /// A refusal that the person can turn into a link: the provider's user
    /// `subject` at `registrationId` could be tied to the account `address`
    /// once its password is given.
    public FederatedRefusal(String code, String message, String registrationId, String subject,
            String address) {
        super(message);
        this.code = code;
        this.registrationId = registrationId;
        this.subject = subject;
        this.address = address;
    }

    /// The registration a [FederatedAccounts#ACCOUNT_EXISTS] refusal can be
    /// linked through, or null.
    public String registrationId() {
        return registrationId;
    }

    /// The provider's user, or null.
    public String subject() {
        return subject;
    }

    /// The existing account the sign-in would be linked to, or null.
    public String address() {
        return address;
    }

    /// One of the `FederatedAccounts` codes.
    public String code() {
        return code;
    }
}
