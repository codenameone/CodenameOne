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
package com.codenameone.developerguide.backend.grpc;

import com.codename1.io.grpc.ProtoCodec;
import com.codename1.io.grpc.ProtoReader;
import com.codename1.io.grpc.ProtoWriter;
import java.io.IOException;

/// Stands in for the codec the build generates for HelloRequest.
public final class HelloRequestProtoCodec implements ProtoCodec<HelloRequest> {
    public static final HelloRequestProtoCodec INSTANCE = new HelloRequestProtoCodec();

    @Override
    public void write(ProtoWriter w, HelloRequest m) throws IOException {
        if (m.name != null) {
            w.writeString(1, m.name);
        }
    }

    @Override
    public HelloRequest read(ProtoReader r) throws IOException {
        HelloRequest m = new HelloRequest();
        while (!r.isAtEnd()) {
            int tag = r.readTag();
            if (tag >>> 3 == 1) {
                m.name = r.readString();
            } else {
                r.skipField(tag);
            }
        }
        return m;
    }
}
