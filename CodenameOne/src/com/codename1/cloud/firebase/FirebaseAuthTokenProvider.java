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
package com.codename1.cloud.firebase;

import com.codename1.social.FirebaseAuth;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

/// A [TokenProvider] backed by the [FirebaseAuth] singleton. Sign in with
/// [FirebaseAuth] first. Requests then carry its ID token and refresh it when
/// the server answers 401.
public class FirebaseAuthTokenProvider implements TokenProvider {

    @Override
    public String getIdToken() {
        FirebaseAuth a = FirebaseAuth.getInstance();
        return a.isSignedIn() ? a.getIdToken() : null;
    }

    @Override
    public AsyncResource<String> refreshIdToken() {
        AsyncResource<String> out = new AsyncResource<String>();
        FirebaseAuth.getInstance().refresh().ready(new UserToToken(out)).except(new Fail(out));
        return out;
    }

    private static final class UserToToken implements SuccessCallback<FirebaseAuth.FirebaseUser> {
        private final AsyncResource<String> out;

        UserToToken(AsyncResource<String> out) {
            this.out = out;
        }

        @Override
        public void onSucess(FirebaseAuth.FirebaseUser u) {
            out.complete(u == null ? null : u.getIdToken());
        }
    }

    private static final class Fail implements SuccessCallback<Throwable> {
        private final AsyncResource<String> out;

        Fail(AsyncResource<String> out) {
            this.out = out;
        }

        @Override
        public void onSucess(Throwable t) {
            out.error(t);
        }
    }
}
