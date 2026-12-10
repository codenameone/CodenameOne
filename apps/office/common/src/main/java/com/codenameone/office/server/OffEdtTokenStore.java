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

import com.codename1.io.Log;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.TokenStore;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.List;

/// A [TokenStore] that runs another store's work on a background thread. The sign-in tokens
/// live in secure storage, and reading it may block on a prompt (the macOS keychain asks the
/// person); here a load, save or clear returns at once and completes on the EDT when the
/// storage answers. Operations run one at a time in the order they were asked for, so a save
/// followed by a clear never lands the other way around.
final class OffEdtTokenStore implements TokenStore {
    private final TokenStore delegate;
    // the queue and the busy flag are touched on the EDT only; the worker hands each
    // result back with callSerially
    private final List<Op<?>> queue = new ArrayList<Op<?>>();
    private boolean busy;

    /// A store running `delegate`'s work off the EDT.
    ///
    /// #### Parameters
    ///
    /// - `delegate`: the store that may block
    OffEdtTokenStore(TokenStore delegate) {
        this.delegate = delegate;
    }

    /// One queued call on the delegate.
    private abstract static class Op<T> {
        final AsyncResource<T> out = new AsyncResource<T>();

        abstract AsyncResource<T> run(TokenStore store);
    }

    @Override
    public AsyncResource<OidcTokens> load(final String key) {
        return enqueue(new Op<OidcTokens>() {
            @Override
            AsyncResource<OidcTokens> run(TokenStore store) {
                return store.load(key);
            }
        });
    }

    @Override
    public AsyncResource<Boolean> save(final String key, final OidcTokens tokens) {
        return enqueue(new Op<Boolean>() {
            @Override
            AsyncResource<Boolean> run(TokenStore store) {
                return store.save(key, tokens);
            }
        });
    }

    @Override
    public AsyncResource<Boolean> clear(final String key) {
        return enqueue(new Op<Boolean>() {
            @Override
            AsyncResource<Boolean> run(TokenStore store) {
                return store.clear(key);
            }
        });
    }

    private <T> AsyncResource<T> enqueue(final Op<T> op) {
        if (CN.isEdt()) {
            add(op);
        } else {
            CN.callSerially(() -> add(op));
        }
        return op.out;
    }

    private void add(Op<?> op) {
        queue.add(op);
        next();
    }

    private void next() {
        if (busy || queue.isEmpty()) {
            return;
        }
        busy = true;
        start(queue.remove(0));
    }

    private <T> void start(final Op<T> op) {
        final TokenStore store = delegate;
        CN.startThread(() -> {
            AsyncResource<T> r;
            try {
                r = op.run(store);
            } catch (RuntimeException ex) {
                Log.e(ex);
                CN.callSerially(() -> finish(op, null, ex));
                return;
            }
            r.ready(v -> CN.callSerially(() -> finish(op, v, null)))
                    .except(err -> CN.callSerially(() -> finish(op, null, err)));
        }, "office-token-store").start();
    }

    private <T> void finish(Op<T> op, T value, Throwable err) {
        busy = false;
        if (err != null) {
            op.out.error(err);
        } else {
            op.out.complete(value);
        }
        next();
    }
}
