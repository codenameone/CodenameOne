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
package com.codenameone.office.server;

import com.codename1.io.oidc.OidcException;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.TokenStore;
import com.codename1.util.AsyncResource;

import java.util.HashMap;
import java.util.Map;

/// A [TokenStore] that keeps sign-in tokens in secure storage, and in memory alone
/// where secure storage cannot take them.
///
/// A refresh token is a standing key to every document of the account. It is never
/// written anywhere the operating system does not encrypt: on a device with no
/// secure storage, or one whose secure storage refuses, the tokens last as long as
/// the application runs and the person signs in again the next time. That costs a
/// sign-in; the other choice is a token in a file any program can read.
final class SessionTokenStore implements TokenStore {
    private final TokenStore secure;
    private final Map<String, OidcTokens> session = new HashMap<String, OidcTokens>();
    // keys whose leftover plain copy was already removed; guarded by session
    private final java.util.Set<String> purged = new java.util.HashSet<String>();

    /// A store over the secure one.
    ///
    /// #### Parameters
    ///
    /// - `secure`: the store that writes to secure storage and fails where there is none
    SessionTokenStore(TokenStore secure) {
        this.secure = secure;
    }

    private static boolean unavailable(Throwable err) {
        return err instanceof OidcException
                && OidcException.STORAGE_UNAVAILABLE.equals(((OidcException) err).getError());
    }

    @Override
    public AsyncResource<OidcTokens> load(final String key) {
        final AsyncResource<OidcTokens> out = new AsyncResource<OidcTokens>();
        final OidcTokens held;
        synchronized (session) {
            held = session.get(key);
        }
        if (held != null) {
            out.complete(held);
            return out;
        }
        boolean first;
        synchronized (session) {
            first = purged.add(key);
        }
        if (first) {
            // An earlier build kept tokens in ordinary storage when the keychain was
            // out of reach. Nothing reads that copy now; it is removed so it does not
            // stay on disk.
            new TokenStore.DefaultStorageTokenStore().clear(key);
        }
        secure.load(key).ready(out::complete).except(err -> {
            if (unavailable(err)) {
                // nothing can have been kept: signed out, not an error
                out.complete(null);
            } else {
                out.error(err);
            }
        });
        return out;
    }

    @Override
    public AsyncResource<Boolean> save(final String key, final OidcTokens tokens) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        secure.save(key, tokens).ready(saved -> {
            synchronized (session) {
                session.remove(key);
            }
            out.complete(saved);
        }).except(err -> {
            if (unavailable(err)) {
                synchronized (session) {
                    session.put(key, tokens);
                }
                out.complete(Boolean.TRUE);
            } else {
                out.error(err);
            }
        });
        return out;
    }

    @Override
    public AsyncResource<Boolean> clear(final String key) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        synchronized (session) {
            session.remove(key);
        }
        secure.clear(key).ready(out::complete).except(err -> {
            if (unavailable(err)) {
                out.complete(Boolean.TRUE);
            } else {
                out.error(err);
            }
        });
        return out;
    }
}
