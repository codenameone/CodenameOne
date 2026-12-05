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
/// The protobuf wire format a server shares with the client: the same
/// encoder, decoder and codec contract the application's gRPC client runs, so
/// a message encoded on a device decodes on a server byte for byte.
///
/// - [ProtoWriter] / [ProtoReader] -- the protobuf wire format: varints,
///   zigzag integers, fixed-width numbers, length-delimited strings, bytes and
///   nested messages, and packed repeated fields.
/// - [ProtoCodec] -- encodes and decodes one message class. The build writes
///   one per `@ProtoMessage` class, `<Message>ProtoCodec`, with an `INSTANCE`.
/// - [ProtoCodecs] -- the registry of those codecs by class.
///
/// The gRPC transport of a server is not here: calls, streaming, status codes,
/// metadata and the client channel are in `com.codename1.backend.grpc`, and a
/// service is served by a `@GrpcService` bean.
package com.codename1.io.grpc;
