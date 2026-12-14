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
package com.codenameone.office.storage;

import java.io.IOException;

/// A cloud service answered with an error status.
public class CloudException extends IOException {
    private static final long serialVersionUID = 1L;
    private final int status;
    private final String body;

    /// An error.
    ///
    /// #### Parameters
    ///
    /// - `status`: the HTTP status
    /// - `message`: what was asked and what came back
    public CloudException(int status, String message) {
        this(status, message, null);
    }

    /// An error with the service's own answer, which names causes such as an API that
    /// is not enabled.
    ///
    /// #### Parameters
    ///
    /// - `status`: the HTTP status
    /// - `message`: what was asked and what came back
    /// - `body`: the service's error body, or null
    public CloudException(int status, String message, String body) {
        super(message);
        this.status = status;
        this.body = body;
    }

    /// The service's error body.
    ///
    /// #### Returns
    ///
    /// the body, or null when none was kept
    public String getBody() {
        return body;
    }

    /// The HTTP status.
    ///
    /// #### Returns
    ///
    /// the status
    public int getStatus() {
        return status;
    }
}
