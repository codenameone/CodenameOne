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
package com.codenameone.office.e2ee;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Published keys as the backend's `KeyService` keeps them, for the tests' in-memory
/// servers: a row for each device under its [MemberKeys#deviceId()], kept in the order
/// the devices first published; the rows a keys line retires dropped; certificates merged,
/// never replaced.
public final class FakeKeyRows {
    private final Map<String, LinkedHashMap<String, String>> devices = new HashMap<String, LinkedHashMap<String, String>>();
    private final Map<String, LinkedHashSet<String>> certificates = new HashMap<String, LinkedHashSet<String>>();
    private final Map<String, String> served = new HashMap<String, String>();

    /// Publishes `text` for `user`, as the server's publish does.
    ///
    /// #### Parameters
    ///
    /// - `user`: the caller
    /// - `text`: one keys line, then certificate lines
    public void publish(String user, String text) {
        served.remove(user);
        int nl = text.indexOf('\n');
        String line = nl < 0 ? text : text.substring(0, nl);
        MemberKeys k = MemberKeys.parse(line);
        if (k == null || !user.equals(k.getMember())) {
            throw new IllegalArgumentException("Publish your own keys");
        }
        LinkedHashMap<String, String> rows = devices.get(user);
        if (rows == null) {
            rows = new LinkedHashMap<String, String>();
            devices.put(user, rows);
        }
        for (MemberKeys r : k.retired) {
            if (!r.deviceId().equals(k.deviceId())) {
                rows.remove(r.deviceId());
            }
        }
        rows.put(k.deviceId(), line);
        LinkedHashSet<String> certs = certificates.get(user);
        if (certs == null) {
            certs = new LinkedHashSet<String>();
            certificates.put(user, certs);
        }
        int at = nl < 0 ? text.length() : nl + 1;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            end = end < 0 ? text.length() : end;
            if (end > at) {
                certs.add(text.substring(at, end));
            }
            at = end + 1;
        }
    }

    /// The bundle the server hands out for `user`: every device's keys line, then the
    /// certificates; or what [#replace] set.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account
    ///
    /// #### Returns
    ///
    /// the bundle, or null when the account published nothing
    public String bundle(String user) {
        if (served.containsKey(user)) {
            return served.get(user);
        }
        LinkedHashMap<String, String> rows = devices.get(user);
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : rows.values()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(l);
        }
        for (String c : certificates.get(user)) {
            sb.append('\n').append(c);
        }
        return sb.toString();
    }

    /// Whether `user` has anything to hand out.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account
    ///
    /// #### Returns
    ///
    /// true when [#bundle] is not null
    public boolean has(String user) {
        return bundle(user) != null;
    }

    /// The accounts with anything to hand out.
    ///
    /// #### Returns
    ///
    /// the accounts
    public List<String> accounts() {
        Set<String> all = new LinkedHashSet<String>(devices.keySet());
        all.addAll(served.keySet());
        List<String> out = new ArrayList<String>();
        for (String u : all) {
            if (has(u)) {
                out.add(u);
            }
        }
        return out;
    }

    /// Removes one device's row, as the server's forget does.
    ///
    /// #### Parameters
    ///
    /// - `user`: the caller
    /// - `deviceId`: the device
    public void forget(String user, String deviceId) {
        LinkedHashMap<String, String> rows = devices.get(user);
        if (rows != null) {
            rows.remove(deviceId);
        }
    }

    /// Makes the server hand out exactly `bundle` for `user` until `user` publishes again:
    /// a malicious server's answer.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account
    /// - `bundle`: what to serve
    public void replace(String user, String bundle) {
        served.put(user, bundle);
    }

    /// Ends a [#replace]: `user`'s rows are served again.
    public void restore(String user) {
        served.remove(user);
    }
}
