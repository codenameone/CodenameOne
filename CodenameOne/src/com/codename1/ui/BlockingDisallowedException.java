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
package com.codename1.ui;

/// Exception that is thrown if attempting to run invokeAndBlock while blocking is disabled.  This exception is thrown
/// by `Display#invokeAndBlock(java.lang.Runnable)` if blocking is currently disabled.  Blocking is
/// disabled on any code run inside the `Display#invokeWithoutBlocking(java.lang.Runnable)` method, which will propagate
/// this exception if `Display#invokeAndBlock(java.lang.Runnable)` throws this exception.
///
/// #### See also
///
/// - Display#invokeWithoutBlocking(java.lang.Runnable)
///
/// - Display#invokeAndBlock(java.lang.Runnable)
///
/// - Display#invokeAndBlock(java.lang.Runnable, boolean)
public class BlockingDisallowedException extends IllegalStateException {
    public BlockingDisallowedException() {
        super("Attempt to run invokeAndBlock while blocking is disabled.");
    }

    /// Creates the exception with a message that explains why blocking is disabled here.
    ///
    /// #### Parameters
    ///
    /// - `message`: the explanation shown to the developer
    public BlockingDisallowedException(String message) {
        super(message);
    }
}
