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

import com.codename1.annotations.grpc.Rpc;
import com.codename1.backend.annotations.GrpcService;
import com.codename1.backend.grpc.StreamObserver;
import java.util.Iterator;

// tag::backend-grpc-service[]
@GrpcService("demo.Greeter")
public class Greeter {
    @Rpc("SayHello")                       // unary
    public HelloReply sayHello(HelloRequest request) {
        return reply("Hello " + request.name);
    }

    @Rpc("Countdown")                      // server streaming
    public void countdown(HelloRequest request, StreamObserver<HelloReply> out) {
        for (int i = 3; i > 0; i--) {
            out.onNext(reply(request.name + " " + i));
        }
    }

    @Rpc("Collect")                        // client streaming
    public HelloReply collect(Iterator<HelloRequest> requests) {
        StringBuilder names = new StringBuilder();
        while (requests.hasNext()) {
            names.append(requests.next().name).append(' ');
        }
        return reply(names.toString().trim());
    }

    @Rpc("Chat")                           // bidirectional streaming
    public void chat(Iterator<HelloRequest> in, StreamObserver<HelloReply> out) {
        while (in.hasNext()) {
            out.onNext(reply("Hi " + in.next().name));
        }
    }
// end::backend-grpc-service[]

    private static HelloReply reply(String text) {
        HelloReply r = new HelloReply();
        r.name = text;
        return r;
    }
// tag::backend-grpc-service[]
}
// end::backend-grpc-service[]
