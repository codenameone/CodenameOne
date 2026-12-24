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
package com.codenameone.office.server.keys;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.KeyApiServer;
import com.codenameone.office.api.KeyDto;
import com.codenameone.office.api.RotateDto;
import com.codenameone.office.api.WrapDto;

import java.util.List;

/// The REST face of [KeyService].
@Component
public class KeyEndpoint implements KeyApiServer {
    private final KeyService keys;

    /// The endpoint.
    public KeyEndpoint(KeyService keys) {
        this.keys = keys;
    }

    @Override
    public KeyDto publish(KeyDto body) throws Exception {
        return keys.publish(Caller.name(), body == null ? null : body.keys());
    }

    @Override
    public KeyDto own() throws Exception {
        return keys.own(Caller.name());
    }

    @Override
    public KeyDto forgetDevice(String device) throws Exception {
        return keys.forgetDevice(Caller.name(), device);
    }

    @Override
    public List<KeyDto> members(String id) throws Exception {
        return keys.members(Caller.name(), id);
    }

    @Override
    public List<WrapDto> wraps(String id) throws Exception {
        return keys.wraps(Caller.name(), id);
    }

    @Override
    public List<WrapDto> rotate(String id, RotateDto body) throws Exception {
        return keys.rotate(Caller.name(), id, body == null ? 0 : body.epoch(), body == null ? null : body.lines());
    }
}
