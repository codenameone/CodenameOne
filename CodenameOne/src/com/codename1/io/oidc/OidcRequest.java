/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.oidc;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.Util;

import java.io.IOException;
import java.io.InputStream;

/// A request of [OidcClient], whose result tells of a failure.
///
/// Nothing else does. An application's error listener consumes what it is told,
/// and then the result would never come: whoever waits for a renewed token would
/// wait for good. And `Lifecycle` has one that shows a dialog, which is not for
/// what happens behind the user's back, such as the revocation of a token after
/// they signed out without a connection.
class OidcRequest extends ConnectionRequest implements HandlesSilentFailure {
    private boolean secure;

    OidcRequest() {
        setFailSilently(true);
    }

    static boolean isHttps(String url) {
        return url.regionMatches(true, 0, "https://", 0, 8);
    }

    @Override
    public void setUrl(String url) {
        secure = isHttps(url);
        super.setUrl(url);
    }

    /// What these requests fetch decides who is let in, so one made over https
    /// does not go on over a connection anybody on the way can write to.
    @Override
    public boolean onRedirect(String url) {
        if (!secure || isHttps(url)) {
            return false;
        }
        handleException(new IOException("The server redirects to an address that is not https"));
        return true;
    }

    /// The whole answer; or null, with the failure told, when the request was ended
    /// before all of it was there. What had arrived by then can look complete.
    final byte[] read(InputStream input) throws IOException {
        byte[] body = Util.readInputStream(input);
        if (!shouldStop()) {
            return body;
        }
        handleException(new IOException("The request was ended"));
        return null;
    }

    /// Each has a result somebody waits for. The network queue drops one that equals
    /// another in it, and its result would never come.
    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
