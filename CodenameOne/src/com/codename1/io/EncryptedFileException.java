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
package com.codename1.io;

import java.io.IOException;

/// Thrown when a file is password protected and was read without its password, or with the
/// wrong one. A caller that can ask the user tells the two apart with [#isWrongPassword()]
/// and reads again with the password.
public class EncryptedFileException extends IOException {
    private final boolean wrongPassword;

    /// Creates the exception.
    ///
    /// #### Parameters
    ///
    /// - `message`: what went wrong, fit to show the user
    /// - `wrongPassword`: true when a password was given and did not open the file, false when
    ///   none was given
    public EncryptedFileException(String message, boolean wrongPassword) {
        super(message);
        this.wrongPassword = wrongPassword;
    }

    /// True when a password was given and did not open the file; false when the file needs a
    /// password and none was given.
    public boolean isWrongPassword() {
        return wrongPassword;
    }
}
