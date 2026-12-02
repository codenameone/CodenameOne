#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# Licensed under the GNU General Public License version 2 with the Classpath
# Exception; see the LICENSE file at the root of this repository.
"""gRPC interop peer for the backend's gRPC server and client.

Uses grpcio (gRPC C-core), the reference implementation, so the backend is
checked against a gRPC that is not its own.

  interop.py server PORT     serve test.Echo until killed (prints READY)
  interop.py client TARGET   call test.Echo on TARGET (host:port), all shapes

The service matches GrpcEndToEndTest: Say (unary), Count (server streaming),
Join (client streaming), Chat (bidi). Messages have one string field, 1.
"""
import sys
import time
from concurrent import futures

import grpc


def enc(s):
    b = s.encode("utf-8")
    n, v = len(b), bytearray()
    while True:
        if n < 0x80:
            v.append(n)
            break
        v.append((n & 0x7F) | 0x80)
        n >>= 7
    return bytes([0x0A]) + bytes(v) + b


def dec(b):
    if not b:
        return ""
    i, n, shift = 1, 0, 0
    while True:
        c = b[i]
        i += 1
        n |= (c & 0x7F) << shift
        shift += 7
        if c < 0x80:
            break
    return b[i:i + n].decode("utf-8")


def say(req, ctx):
    s = dec(req)
    if s.startswith("fail:"):
        ctx.abort(grpc.StatusCode.INVALID_ARGUMENT, s[5:])
    who = dict(ctx.invocation_metadata()).get("x-who")
    ctx.set_trailing_metadata((("x-done", "yes"),))
    return enc("hello " + s + ("" if who is None else " from " + who))


def count(req, ctx):
    n = int(dec(req))
    for i in range(n):
        yield enc("n%d" % i)
    if n == 2:
        ctx.abort(grpc.StatusCode.ABORTED, "stopped at two")


def join(reqs, ctx):
    return enc("".join(dec(r) for r in reqs))


def chat(reqs, ctx):
    for r in reqs:
        yield enc("re:" + dec(r))


def serve(port):
    ident = dict(request_deserializer=None, response_serializer=None)
    handler = grpc.method_handlers_generic_handler("test.Echo", {
        "Say": grpc.unary_unary_rpc_method_handler(say, **ident),
        "Count": grpc.unary_stream_rpc_method_handler(count, **ident),
        "Join": grpc.stream_unary_rpc_method_handler(join, **ident),
        "Chat": grpc.stream_stream_rpc_method_handler(chat, **ident),
    })
    server = grpc.server(futures.ThreadPoolExecutor(max_workers=8))
    server.add_generic_rpc_handlers((handler,))
    server.add_insecure_port("127.0.0.1:%d" % port)
    server.start()
    print("READY", flush=True)
    while True:
        time.sleep(3600)


def check(cond, what):
    if not cond:
        raise SystemExit("FAILED: " + what)


def client(target):
    ch = grpc.insecure_channel(target)
    say_ = ch.unary_unary("/test.Echo/Say")
    count_ = ch.unary_stream("/test.Echo/Count")
    join_ = ch.stream_unary("/test.Echo/Join")
    chat_ = ch.stream_stream("/test.Echo/Chat")

    check(dec(say_(enc("py"))) == "hello py", "unary")
    check(dec(say_(enc("m"), metadata=(("x-who", "py"),))) == "hello m from py", "metadata")
    resp, call = say_.with_call(enc("t"))
    check(dict(call.trailing_metadata()).get("x-done") == "yes", "trailer")
    big = "x" * 300000
    check(dec(say_(enc(big), compression=grpc.Compression.Gzip)) == "hello " + big, "gzip")
    try:
        say_(enc("fail:bad input %"))
        check(False, "status")
    except grpc.RpcError as e:
        check(e.code() == grpc.StatusCode.INVALID_ARGUMENT, "status code %s" % e.code())
        check(e.details() == "bad input %", "status message %r" % e.details())
    try:
        ch.unary_unary("/test.Echo/Nope")(enc("x"))
        check(False, "unimplemented")
    except grpc.RpcError as e:
        check(e.code() == grpc.StatusCode.UNIMPLEMENTED, "unimplemented %s" % e.code())
    check([dec(m) for m in count_(enc("4"))] == ["n0", "n1", "n2", "n3"], "server streaming")
    got = []
    try:
        for m in count_(enc("2")):
            got.append(dec(m))
        check(False, "stream error")
    except grpc.RpcError as e:
        check(e.code() == grpc.StatusCode.ABORTED and got == ["n0", "n1"], "stream error")
    check(dec(join_(iter([enc("a"), enc("b"), enc("c")]))) == "abc", "client streaming")
    check([dec(m) for m in chat_(iter([enc("one"), enc("two")]))] == ["re:one", "re:two"], "bidi")
    print("INTEROP OK", flush=True)


if __name__ == "__main__":
    if sys.argv[1] == "server":
        serve(int(sys.argv[2]))
    else:
        client(sys.argv[2])
