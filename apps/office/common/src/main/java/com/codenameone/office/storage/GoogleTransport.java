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

/// Carries `google-drive-ops.js` messages to wherever the script runs with the person's
/// Google session: `HiddenBrowserTransport`, a browser inside the app that nobody sees;
/// or, later, a browser extension in the person's own browser, over a localhost WebSocket
/// paired with a token. A transport neither reads nor changes the messages.
public interface GoogleTransport {
    /// Sends one request and waits for its reply.
    ///
    /// #### Parameters
    ///
    /// - `request`: `{id, op, args}` as JSON
    ///
    /// #### Returns
    ///
    /// `{id, ok, result}` or `{id, ok, error}` as JSON
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the script cannot be reached; `GoogleWebSession.SignedOut`
    ///   when there is no Google session to run it in
    String exchange(String request) throws IOException;

    /// Forgets what the transport learned of the session, so the next request starts over:
    /// after a sign-in, or when Google asked to sign in again.
    void reset();

    /// Ends the Google session the transport runs in.
    ///
    /// #### Parameters
    ///
    /// - `signOutPage`: Google's sign-out page
    void signOut(String signOutPage);
}
