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

/// A sign-in that did not finish, with the cause sorted into a [Kind] so the app can
/// offer the step that fixes it instead of showing the provider's text.
public class SignInException extends IOException {
    private static final long serialVersionUID = 1L;

    /// Why a sign-in did not finish.
    public enum Kind {
        /// The person closed the browser or cancelled.
        CANCELLED,
        /// The browser did not come back in time; often an error page the provider showed there.
        TIMEOUT,
        /// The person, or the provider's consent screen, refused access.
        DENIED,
        /// Another program holds the port the browser answers on.
        PORT_BUSY,
        /// The client id or secret is wrong or not registered for this kind of app.
        BAD_CLIENT,
        /// Signed in, but the service's API is not enabled in the person's own project.
        API_DISABLED,
        /// The provider could not be reached.
        OFFLINE,
        /// Anything else; the message says what.
        FAILED
    }

    private final Kind kind;

    /// A failure.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the cause
    /// - `message`: what happened, in words a person can read
    public SignInException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    /// A failure with its cause.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the cause
    /// - `message`: what happened
    /// - `cause`: the underlying exception
    public SignInException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    /// The cause.
    ///
    /// #### Returns
    ///
    /// the kind
    public Kind getKind() {
        return kind;
    }

    /// Sorts any failure of a sign-in: a [SignInException] keeps its kind, an
    /// unanswered request is [Kind#OFFLINE], a service refusing because its API is
    /// switched off in the person's project is [Kind#API_DISABLED].
    ///
    /// #### Parameters
    ///
    /// - `e`: the failure
    ///
    /// #### Returns
    ///
    /// the kind
    public static Kind classify(IOException e) {
        if (e instanceof SignInException) {
            return ((SignInException) e).getKind();
        }
        if (e instanceof CloudException) {
            CloudException c = (CloudException) e;
            String body = c.getBody();
            if (c.getStatus() == 403 && body != null && (body.indexOf("accessNotConfigured") >= 0
                    || body.indexOf("SERVICE_DISABLED") >= 0 || body.indexOf("has not been used in project") >= 0)) {
                return Kind.API_DISABLED;
            }
            return Kind.FAILED;
        }
        String m = e.getMessage();
        if (m != null && m.startsWith("No response from")) {
            return Kind.OFFLINE;
        }
        return Kind.FAILED;
    }
}
