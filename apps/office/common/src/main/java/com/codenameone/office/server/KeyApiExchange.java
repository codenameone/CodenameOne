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

import com.codenameone.office.api.KeyApi;
import com.codenameone.office.api.KeyDto;
import com.codenameone.office.api.RotateDto;
import com.codenameone.office.api.WrapDto;
import com.codenameone.office.e2ee.E2eeClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// [E2eeClient.Exchange] over the server's key contract, [KeyApi].
///
/// The server only stores and hands out what this sends: public keys, and document keys
/// wrapped for each member. It refuses a wrap for someone the document is not shared
/// with, and a publish under another account's name.
final class KeyApiExchange implements E2eeClient.Exchange {
    private final KeyApi api;
    private final String user;

    /// An exchange for `user` over `api`.
    ///
    /// #### Parameters
    ///
    /// - `api`: the key contract, bound to the server
    /// - `user`: the signed-in account, which the published keys are filed under
    KeyApiExchange(KeyApi api, String user) {
        this.api = api;
        this.user = user;
    }

    @Override
    public void publish(final String keys) throws IOException {
        ServerStorageProvider.<KeyApi, KeyDto>await(api, (a, d) -> a.publish(new KeyDto(user, keys), d));
    }

    @Override
    public String own() throws IOException {
        KeyDto k = ServerStorageProvider.<KeyApi, KeyDto>await(api, (a, d) -> a.own(d));
        return k == null ? null : k.keys();
    }

    @Override
    public void forgetDevice(final String deviceId) throws IOException {
        ServerStorageProvider.<KeyApi, KeyDto>await(api, (a, d) -> a.forgetDevice(deviceId, d));
    }

    @Override
    public List<String> members(final String documentId) throws IOException {
        List<KeyDto> keys = ServerStorageProvider.<KeyApi, List<KeyDto>>await(api, (a, d) -> a.members(documentId, d));
        List<String> out = new ArrayList<String>();
        if (keys != null) {
            for (KeyDto k : keys) {
                if (k != null && k.keys() != null) {
                    out.add(k.keys());
                }
            }
        }
        return out;
    }

    @Override
    public List<String> wraps(final String documentId) throws IOException {
        List<WrapDto> wraps = ServerStorageProvider.<KeyApi, List<WrapDto>>await(api, (a, d) -> a.wraps(documentId, d));
        List<String> out = new ArrayList<String>();
        if (wraps != null) {
            for (WrapDto w : wraps) {
                if (w != null && w.line() != null) {
                    out.add(w.line());
                }
            }
        }
        return out;
    }

    @Override
    public void store(final String documentId, int epoch, List<String> lines) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        final RotateDto body = new RotateDto(epoch, sb.toString());
        ServerStorageProvider.<KeyApi, List<WrapDto>>await(api, (a, d) -> a.rotate(documentId, body, d));
    }
}
