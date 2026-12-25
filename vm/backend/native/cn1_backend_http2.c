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

/*
 * HTTP/2 on nghttp2.
 *
 * The framing layer is not written here and should not be. HPACK alone is a
 * static table, a dynamic table with eviction, and Huffman coding, and getting any
 * of it subtly wrong produces a connection that works until it does not. nghttp2
 * is the library curl already links, and it owns framing, HPACK, flow control,
 * stream state, priority, CONTINUATION reassembly and GOAWAY.
 *
 * What is written here is the shape of the boundary. nghttp2 is callback-driven,
 * but this deliberately does NOT call back into Java: a C callback reaching into
 * the VM has to survive dead-code elimination and must not run while the collector
 * is moving, and neither is worth arranging for a protocol adapter. Instead the
 * callbacks accumulate COMPLETED requests into a queue on the session, and Java
 * pulls from it. Data flows one way across the boundary at a time, and every
 * native here is a plain function that returns.
 */
#include "cn1_globals.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <fcntl.h>
#include <nghttp2/nghttp2.h>

#define CN1_H2_MAX_HEADERS 64
/* HttpServer.MAX_HEADER_BYTES. The count above bounds how MANY fields arrive,
   never how large they are, so without this a peer stays under 64 fields and
   still spends this process's memory a megabyte at a time -- across
   CONTINUATION frames, and again on each stream its SETTINGS allows at once.
   HTTP/1 has always refused that; this is the same ceiling for HTTP/2. */
#define CN1_H2_MAX_HEADER_BYTES (64 * 1024)
/* And a ceiling across the whole session, for the same reason the body limit has
   one: the per-stream figure is what ONE request may hold, and a client may hold
   the advertised stream concurrency open at once without ever sending END_STREAM,
   so the per-stream ceiling alone permits that multiple. Periodic control frames
   keep such a connection alive indefinitely. */
#define CN1_H2_MAX_SESSION_HEADER_BYTES (4 * CN1_H2_MAX_HEADER_BYTES)
/* The per-stream limit bounds ONE upload; it says nothing about how many run at
   once. With the advertised concurrency a single connection could hold a hundred
   nearly-complete 8 MiB bodies -- some 800 MiB of native buffers that live until
   each stream completes or resets, and nothing stopped a second connection doing
   the same. This is the ceiling for everything one session is holding. */
#define CN1_H2_MAX_SESSION_BODY_BYTES (4 * CN1_H2_MAX_BODY_BYTES)
/* Mirrors HttpServer.MAX_BODY_BYTES: the HTTP/1 paths refuse a larger body and
   HTTP/2 must agree, or the limit is only as good as the protocol chosen. */
#define CN1_H2_MAX_BODY_BYTES (8 * 1024 * 1024)

/* Set from HttpServer through setBodyLimitsImpl, so the two protocols take the
   same upload: the largest body accepted at all, and the size past which it
   goes to disk rather than the heap. The in-memory ceilings above then bound
   only what is in memory. Defaults are the HTTP/1 side's own defaults. */
static _Atomic long cn1H2BodyLimit = CN1_H2_MAX_BODY_BYTES;
static _Atomic long cn1H2SpoolThreshold = 1024 * 1024;
static char cn1H2SpoolDir[1024];
static _Atomic int cn1H2SpoolDirSet = 0;

typedef struct CN1H2Header {
    char* name;
    char* value;
} CN1H2Header;

typedef struct CN1H2Request {
    int32_t streamId;
    char* method;
    char* path;
    char* scheme;
    char* authority;
    CN1H2Header headers[CN1_H2_MAX_HEADERS];
    int headerCount;
    size_t headerBytes;
    unsigned char* body;
    size_t bodyLength;
    size_t bodyCapacity;
    /* A body past the spool threshold lives in an unlinked temporary file
       instead of `body` (spooled set, spoolFd its descriptor until Java takes
       it with bodyFdImpl, -1 after). bodyLength still counts all of it. */
    int spooled;
    int spoolFd;
    int complete;
    /* A DATA chunk of this stream was refused, so nghttp2 is resetting it. The
       peer's frames already in flight are still delivered, the last one with
       END_STREAM, and that must not complete a request missing part of its
       body: the handler would answer for an upload it never received whole. */
    int refused;
    /* The largest body this stream may carry, decided from its headers on its
       first DATA chunk (0 until then); see cn1H2BodyCap. */
    long bodyCap;
    /* Delivered at the end of its HEADERS (gRPC), so `body` stays empty and the
       DATA that follows goes to the stream's CN1H2Inbound instead. */
    int streaming;
    struct CN1H2Request* next;
} CN1H2Request;

/*
 * The request body of a STREAMING request (gRPC), received while the handler runs.
 *
 * Not a field of CN1H2Request, because that request leaves every list Java can
 * reach the moment it is delivered: nextRequest frees it as soon as Java moves
 * on to the next one, which for a bidirectional call is long before the client
 * has finished sending. This lives on the session from the end of the HEADERS
 * until the stream closes, and takeData empties it. Its memory is charged to the
 * same process-wide inbound total as any other request body, at its capacity.
 */
typedef struct CN1H2Inbound {
    int32_t streamId;
    unsigned char* data;
    size_t length;
    size_t capacity;
    /* remoteState: 0 open, 1 the peer sent END_STREAM, -1 reset. */
    int state;
    struct CN1H2Inbound* next;
} CN1H2Inbound;

/* How much of a streaming body may wait for takeData. One maximum gRPC message
   (4 MiB default, 8 MiB is the budget the plain body path already allows) plus
   its 5-byte frame prefix: a client that sends more than one full message ahead
   of a handler that is not reading is resetting itself, not being throttled --
   flow control is nghttp2's automatic window, which does not wait on Java. */
#define CN1_H2_MAX_STREAMING_BYTES (CN1_H2_MAX_BODY_BYTES + 5)

/*
 * One response body, owned by the stream that is sending it.
 *
 * This used to be a single buffer on the session, and nghttp2 reads a body AFTER
 * submit returns, while it pumps output. serveHttp2 submits every finished
 * response before it drains, so with two streams completing in one receive cycle
 * the second submit freed the first one's buffer and reset the shared offset:
 * whichever body was submitted last got sent for both streams, or an empty one
 * did. The provider's own source pointer is what nghttp2 offers for exactly this,
 * and the session keeps the list so a stream reset before EOF still frees.
 */
typedef struct CN1H2Body {
    int32_t streamId;
    /* Exactly one of these carries the body. `data` is a buffer this owns; `fd` is
       an open descriptor this owns and reads each frame out of, which is how a file
       is served without its size ever existing in the heap. */
    unsigned char* data;
    int fd;
    int64_t fileOffset;
    size_t length;
    size_t offset;
    int streaming;
    int finished;
    /* streamEnd's trailer section: the "name: value" block (owned, terminated)
       and the nghttp2_nv entries pointing into it, submitted from the read
       callback at EOF. NULL when the stream ends with its last DATA frame. */
    char* trailerBlock;
    nghttp2_nv* trailerNva;
    size_t trailerCount;
    struct CN1H2Body* next;
} CN1H2Body;

typedef struct {
    nghttp2_session* session;
    /* Streams still being received, and requests ready for Java to take. */
    CN1H2Request* open;
    CN1H2Request* readyHead;
    CN1H2Request* readyTail;
    CN1H2Request* current;   /* the one Java is currently reading */
    /* Bytes nghttp2 wants written to the socket. Java drains this. */
    unsigned char* out;
    size_t outLength;
    size_t outCapacity;
    /* Response bodies still being written, one per stream. See CN1H2Body. */
    struct CN1H2Body* bodies;
    /* Streams closed since Java last asked, as (id, error code) pairs. A server
       span ends when its stream closes -- a response is fully sent only then,
       which for a body held back by the peer's flow-control window is turns
       after it was submitted -- and a nonzero code is a stream reset before it
       was. Grown by doubling; drained by closedStreamsImpl every flush. */
    JAVA_INT* closed;
    int closedPairs;
    int closedCapacity;
    /* The stream a RST_STREAM was just received for. nghttp2 delivers the frame
       and then closes the stream within the same receive, and a reset with
       NO_ERROR closes with error code 0 -- exactly like a response sent in full.
       This is how the close tells the two apart. */
    int32_t resetStream;
    /* Streaming request bodies, one per stream; see CN1H2Inbound. */
    CN1H2Inbound* inbound;
} CN1H2Session;

/*
 * Frees one body, closing the descriptor when that is what it holds.
 *
 * Separate from cn1H2ReleaseBody, which unlinks it first, so that teardown can walk
 * the list straight through instead of searching it once per body -- and so that
 * there is no way to free a body without closing its descriptor. Doing it inline in
 * two places is how the descriptor leaked from the teardown path: a client that
 * dropped the connection mid-download left one open per request.
 */
/* File-backed response bodies alive across ALL sessions. Descriptors are a
   process resource, not a per-connection one: bounding them per session still
   multiplies by the connection count, and running out stops the process
   accepting sockets or opening files at all -- a failure with nothing to do
   with whichever client caused it. Every such body is created in respondFile
   and destroyed in cn1H2FreeBody, so those two are the whole accounting. */
static _Atomic long cn1H2OpenFileBodies = 0;

/* Heap held by submitted response bodies across ALL sessions, for the same
   reason the descriptors are counted that way: a per-session limit is a limit
   per CONNECTION, and the connection ceiling is in the thousands. Each session
   pausing itself after one oversized body still lets the process hold that body
   times every connection, which is gigabytes of native memory pinned by small
   GET requests whose senders never open their windows. Maintained at the three
   points that already exist -- submitted, drained, freed -- so it cannot drift
   from what the bodies actually hold. */
static _Atomic long cn1H2PendingBodyBytes = 0;

/* The ceiling cn1H2PendingBodyBytes is reserved against, or 0 for none.
   Kept here rather than passed per call so that the RESERVATION can sit next to
   the allocation it bounds: a limit tested in Java and enforced in C is two
   steps with a gap, and two sessions processed at once both read the counter
   below the limit and then both allocate. Set once from Java at startup. */
static _Atomic long cn1H2MaxBodyBytes = 0;

/* The ceiling cn1H2OpenFileBodies is reserved against, or 0 for none. Same
   reasoning as the byte ceiling above: tested in Java and taken in C is two
   steps with a gap, so every worker finishing a file response at once passed
   the check before any of them incremented, and the process-wide cap was really
   the cap plus one per concurrent worker -- each holding a DESCRIPTOR. */
static _Atomic long cn1H2MaxFileBodies = 0;

/* Reserves one descriptor slot, atomically. Returns 0 when the ceiling is
   reached, in which case nothing is taken. */
static int cn1H2ReserveFileBody(void) {
    long limit = atomic_load_explicit(&cn1H2MaxFileBodies, memory_order_relaxed);
    long current = atomic_load_explicit(&cn1H2OpenFileBodies, memory_order_relaxed);
    for(;;) {
        if(limit > 0 && current + 1 > limit) {
            return 0;
        }
        if(atomic_compare_exchange_weak_explicit(&cn1H2OpenFileBodies, &current,
                                                 current + 1,
                                                 memory_order_relaxed,
                                                 memory_order_relaxed)) {
            return 1;
        }
    }
}

/* Reserves `bytes` against the ceiling, atomically. Returns 0 when the
   reservation would cross it, in which case nothing is added. */
static int cn1H2ReserveBodyBytes(long bytes) {
    long limit = atomic_load_explicit(&cn1H2MaxBodyBytes, memory_order_relaxed);
    long current = atomic_load_explicit(&cn1H2PendingBodyBytes, memory_order_relaxed);
    for(;;) {
        if(limit > 0 && current + bytes > limit) {
            return 0;
        }
        if(atomic_compare_exchange_weak_explicit(&cn1H2PendingBodyBytes, &current,
                                                 current + bytes,
                                                 memory_order_relaxed,
                                                 memory_order_relaxed)) {
            return 1;
        }
        /* current now holds what another thread left; try again against that. */
    }
}

/* And the INBOUND side, for the identical reason. The per-session ceilings below
   bound one connection; the connection ceiling is in the thousands, so a few
   clients holding streams just under their session limit still add up to the
   whole machine. Counted where a request's bytes are added -- header fields and
   body chunks -- and released in cn1H2FreeRequest, which is the one place a
   request's memory goes away. */
static _Atomic long cn1H2InboundBytes = 0;
/* The ceiling on that total. Four sessions' worth: enough that no honest client
   meets it, small enough that a dishonest fleet cannot walk past it. */
#define CN1_H2_MAX_PROCESS_INBOUND_BYTES (4 * (CN1_H2_MAX_SESSION_BODY_BYTES \
        + CN1_H2_MAX_SESSION_HEADER_BYTES))

/* Reserves `bytes` of that total, atomically, exactly as cn1H2ReserveBodyBytes
   does for the pending side. Returns 0 when the reservation would cross the
   ceiling, in which case nothing is added.

   A load, a comparison and an add is not a reservation: every worker processing
   a session can read the same below-the-ceiling total and then add its own
   share. That was written off as an overshoot of one DATA chunk per session,
   which was wrong twice over. The charge is a CAPACITY DELTA, not a chunk -- the
   buffer grows to twice what is needed, so the last doubling under an 8MB
   per-body ceiling reserves about 4MB for a 16KB frame -- and it is bounded by
   the worker count, so the default 16 can walk tens of megabytes past a ceiling
   other sessions have already filled. A client choosing its upload sizes decides
   when they all cross together.

   The caller charges BEFORE allocating and gives the reservation back if the
   allocation fails, which is what keeps the counter from drifting up: the
   previous order -- test, allocate, charge -- was chosen for that same reason
   and is what made the test and the charge two steps. */
static int cn1H2ReserveInboundBytes(long bytes) {
    long current = atomic_load_explicit(&cn1H2InboundBytes, memory_order_relaxed);
    for(;;) {
        if(current + bytes > CN1_H2_MAX_PROCESS_INBOUND_BYTES) {
            return 0;
        }
        if(atomic_compare_exchange_weak_explicit(&cn1H2InboundBytes, &current,
                                                 current + bytes,
                                                 memory_order_relaxed,
                                                 memory_order_relaxed)) {
            return 1;
        }
        /* current now holds what another worker left; try again against that. */
    }
}

/* Gives back a reservation the allocation it was made for did not use. */
static void cn1H2ReleaseInboundBytes(long bytes) {
    atomic_fetch_sub_explicit(&cn1H2InboundBytes, bytes, memory_order_relaxed);
}

static void cn1H2FreeBody(CN1H2Body* body) {
    /* The WHOLE length, matching what was reserved: the buffer is one allocation
       and free() below returns all of it at once, however much of it had been
       sent. Releasing only the unsent remainder here paired with a per-byte
       decrement on the send path, which together tracked "bytes not yet written"
       rather than "bytes still held" -- and the ceiling exists for the second. A
       file body holds no buffer and was never charged. */
    if(body->data != NULL) {
        atomic_fetch_sub_explicit(&cn1H2PendingBodyBytes,
                (long)(body->streaming ? 16384 : body->length), memory_order_relaxed);
    }
    if(body->fd >= 0) {
        atomic_fetch_sub_explicit(&cn1H2OpenFileBodies, 1, memory_order_relaxed);
        /* The descriptor became the session's when the response was submitted, so
           this is the one place that closes it: at EOF, at an early stream reset,
           and at teardown, all of which arrive here. */
        close(body->fd);
    }
    free(body->data);
    free(body->trailerBlock);
    free(body->trailerNva);
    free(body);
}

static void cn1H2ReleaseBody(CN1H2Session* s, CN1H2Body* body) {
    CN1H2Body** link = &s->bodies;
    while(*link != NULL) {
        if(*link == body) {
            *link = body->next;
            break;
        }
        link = &(*link)->next;
    }
    cn1H2FreeBody(body);
}

static void cn1H2ReleaseBodyForStream(CN1H2Session* s, int32_t streamId) {
    CN1H2Body* body = s->bodies;
    while(body != NULL) {
        CN1H2Body* next = body->next;
        if(body->streamId == streamId) {
            cn1H2ReleaseBody(s, body);
        }
        body = next;
    }
}

static CN1H2Request* cn1H2FindOpen(CN1H2Session* s, int32_t streamId) {
    CN1H2Request* r = s->open;
    while(r != NULL) {
        if(r->streamId == streamId) {
            return r;
        }
        r = r->next;
    }
    return NULL;
}

static void cn1H2FreeRequest(CN1H2Request* r) {
    int i;
    if(r == NULL) {
        return;
    }
    /* bodyCapacity, matching what the growth path charged: free() below returns
       the whole allocation, not the part of it that was filled. */
    atomic_fetch_sub_explicit(&cn1H2InboundBytes,
            (long)(r->bodyCapacity + r->headerBytes + sizeof(CN1H2Request)),
            memory_order_relaxed);
    free(r->method);
    free(r->path);
    free(r->scheme);
    free(r->authority);
    for(i = 0 ; i < r->headerCount ; i++) {
        free(r->headers[i].name);
        free(r->headers[i].value);
    }
    free(r->body);
    if(r->spooled && r->spoolFd >= 0) {
        close(r->spoolFd);
    }
    free(r);
}

static void cn1H2Unlink(CN1H2Request** list, CN1H2Request* target) {
    CN1H2Request** link = list;
    while(*link != NULL) {
        if(*link == target) {
            *link = target->next;
            target->next = NULL;
            return;
        }
        link = &(*link)->next;
    }
}

static CN1H2Inbound* cn1H2FindInbound(CN1H2Session* s, int32_t streamId) {
    CN1H2Inbound* in;
    if(s == NULL) {
        return NULL;
    }
    for(in = s->inbound; in != NULL; in = in->next) {
        if(in->streamId == streamId) {
            return in;
        }
    }
    return NULL;
}

/* Frees a streaming buffer's bytes and returns their charge. The entry itself
   stays (state still answers remoteState) until cn1H2FreeInbound. */
static void cn1H2DropInboundData(CN1H2Inbound* in) {
    if(in->capacity > 0) {
        cn1H2ReleaseInboundBytes((long)in->capacity);
    }
    free(in->data);
    in->data = NULL;
    in->length = 0;
    in->capacity = 0;
}

static void cn1H2FreeInbound(CN1H2Session* s, int32_t streamId) {
    CN1H2Inbound** link = &s->inbound;
    while(*link != NULL) {
        if((*link)->streamId == streamId) {
            CN1H2Inbound* gone = *link;
            *link = gone->next;
            cn1H2DropInboundData(gone);
            free(gone);
            return;
        }
        link = &(*link)->next;
    }
}

/* Whether a request is gRPC: content-type "application/grpc" followed by
   nothing, "+proto"-style suffixes or parameters -- a prefix match, ASCII case
   folded by hand (see the CLAUDE.md note on toLowerCase; the same holds here). */
static int cn1H2IsGrpc(CN1H2Request* r) {
    static const char prefix[] = "application/grpc";
    int i;
    for(i = 0 ; i < r->headerCount ; i++) {
        if(strcmp(r->headers[i].name, "content-type") == 0) {
            const char* v = r->headers[i].value;
            size_t k;
            for(k = 0 ; k < sizeof(prefix) - 1 ; k++) {
                char c = v[k];
                if(c >= 'A' && c <= 'Z') {
                    c = (char)(c - 'A' + 'a');
                }
                if(c != prefix[k]) {
                    return 0;   /* also stops at the terminator of a short value */
                }
            }
            return 1;
        }
    }
    return 0;
}

/* Appends one DATA chunk of a streaming request. Over the bound, or out of
   memory, the stream is reset and remoteState answers -1 from then on: a handler
   reading a message that silently lost its middle would decode garbage. */
static void cn1H2AppendInbound(CN1H2Session* s, CN1H2Inbound* in,
                               const uint8_t* data, size_t length) {
    if(in->state < 0 || length == 0) {
        return;
    }
    if(in->length + length > CN1_H2_MAX_STREAMING_BYTES) {
        in->state = -1;
        cn1H2DropInboundData(in);
        nghttp2_submit_rst_stream(s->session, NGHTTP2_FLAG_NONE, in->streamId,
                                  NGHTTP2_ENHANCE_YOUR_CALM);
        return;
    }
    if(in->length + length > in->capacity) {
        size_t grown = in->capacity == 0 ? 16384 : in->capacity * 2;
        unsigned char* bigger;
        while(grown < in->length + length) {
            grown *= 2;
        }
        if(grown > CN1_H2_MAX_STREAMING_BYTES) {
            grown = CN1_H2_MAX_STREAMING_BYTES;
        }
        /* Charged before the allocation, given back if it fails -- the order
           cn1H2ReserveInboundBytes explains. */
        if(!cn1H2ReserveInboundBytes((long)(grown - in->capacity))) {
            bigger = NULL;
        } else {
            bigger = (unsigned char*)realloc(in->data, grown);
            if(bigger == NULL) {
                cn1H2ReleaseInboundBytes((long)(grown - in->capacity));
            }
        }
        if(bigger == NULL) {
            in->state = -1;
            cn1H2DropInboundData(in);
            nghttp2_submit_rst_stream(s->session, NGHTTP2_FLAG_NONE, in->streamId,
                                      NGHTTP2_ENHANCE_YOUR_CALM);
            return;
        }
        in->data = bigger;
        in->capacity = grown;
    }
    memcpy(in->data + in->length, data, length);
    in->length += length;
}

static void cn1H2Enqueue(CN1H2Session* s, CN1H2Request* r) {
    r->next = NULL;
    if(s->readyTail == NULL) {
        s->readyHead = r;
        s->readyTail = r;
    } else {
        s->readyTail->next = r;
        s->readyTail = r;
    }
}

/* nghttp2 hands us bytes to put on the wire; they are buffered for Java to drain. */
/* How much serialised output one session may hold before it has to be drained.
   nghttp2 will happily fill this in one nghttp2_session_send() -- it emits as
   much as the peer's flow-control window allows -- so a client that raises its
   windows and asks for a large file could grow this buffer toward the whole
   window before Java got a chance to write any of it out. Returning WOULDBLOCK
   is the backpressure nghttp2 understands: it stops, keeps what it has not
   handed over, and offers it again after the drain. */
#define CN1_H2_MAX_OUT_BYTES (1024 * 1024)

/* What a session is worth keeping between responses. The same figure as
   HttpServer.MAX_IDLE_BUFFER_BYTES, which bounds the HTTP/1.1 side's per
   connection buffers for the same reason and with the same arithmetic behind it:
   the connection ceiling is in the thousands, so anything a session holds while
   it is doing nothing is multiplied by that. */
#define CN1_H2_IDLE_OUT_BYTES (16 * 1024)

static ssize_t cn1H2Send(nghttp2_session* session, const uint8_t* data, size_t length,
                         int flags, void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    (void)session;
    (void)flags;
    if(s->outLength >= CN1_H2_MAX_OUT_BYTES) {
        return NGHTTP2_ERR_WOULDBLOCK;
    }
    if(s->outLength + length > s->outCapacity) {
        size_t grown = (s->outLength + length) * 2 + 4096;
        unsigned char* buf = (unsigned char*)realloc(s->out, grown);
        if(buf == NULL) {
            return NGHTTP2_ERR_CALLBACK_FAILURE;
        }
        s->out = buf;
        s->outCapacity = grown;
    }
    memcpy(s->out + s->outLength, data, length);
    s->outLength += length;
    return (ssize_t)length;
}

static int cn1H2OnBeginHeaders(nghttp2_session* session, const nghttp2_frame* frame,
                               void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* r;
    (void)session;
    if(frame->hd.type != NGHTTP2_HEADERS || frame->headers.cat != NGHTTP2_HCAT_REQUEST) {
        return 0;
    }
    /* The STRUCTURE counts too, not only what arrives in it. It embeds
       CN1_H2_MAX_HEADERS slots, so one is about a kilobyte before a single
       header byte is read -- and a client that opens the advertised stream
       concurrency and sends minimal headers keeps the payload counters near
       zero while holding one of these per stream, per connection. Counted as
       what it is: a fixed cost per open request, charged here and released in
       cn1H2FreeRequest with everything else the request holds. */
    if(!cn1H2ReserveInboundBytes((long)sizeof(CN1H2Request))) {
        /* Refusing the stream rather than the connection: nghttp2 resets this
           one and the peer's other streams carry on, which is the proportionate
           answer to a process that is momentarily full. */
        return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
    }
    r = (CN1H2Request*)calloc(1, sizeof(CN1H2Request));
    if(r == NULL) {
        cn1H2ReleaseInboundBytes((long)sizeof(CN1H2Request));
        return NGHTTP2_ERR_CALLBACK_FAILURE;
    }
    r->streamId = frame->hd.stream_id;
    r->next = s->open;
    s->open = r;
    return 0;
}

static char* cn1H2Dup(const uint8_t* value, size_t length) {
    char* out = (char*)malloc(length + 1);
    if(out == NULL) {
        return NULL;
    }
    memcpy(out, value, length);
    out[length] = 0;
    return out;
}

static int cn1H2OnHeader(nghttp2_session* session, const nghttp2_frame* frame,
                         const uint8_t* name, size_t nameLen,
                         const uint8_t* value, size_t valueLen,
                         uint8_t flags, void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* r;
    (void)session;
    (void)flags;
    if(frame->hd.type != NGHTTP2_HEADERS) {
        return 0;
    }
    /* THE INITIAL BLOCK ONLY. A request may end with a trailer section, and
       appending those fields here put them in the same array Request.getHeader
       reads -- so a client could place "x-authenticated-user" (or anything else a
       proxy in front of this server sets and strips in the INITIAL block) after
       the body and have the handler read it as though it had arrived with the
       request. The HTTP/1.1 path consumes its trailer section and discards it;
       this is the same answer on the other protocol, and the two must agree about
       what a header is. */
    if(frame->headers.cat != NGHTTP2_HCAT_REQUEST) {
        return 0;
    }
    r = cn1H2FindOpen(s, frame->hd.stream_id);
    if(r == NULL) {
        return 0;
    }
    /* Charged before anything is duplicated, and charged for the pseudo-headers
       too: a single enormous :path would otherwise walk straight past a ceiling
       that only looked at ordinary fields. */
    r->headerBytes += (size_t)nameLen + (size_t)valueLen;
    /* Charged in the SAME breath as r->headerBytes, and before every rejection
       below, because cn1H2FreeRequest gives back r->headerBytes whichever way
       this stream ends. Charging after the checks -- which is what this did --
       left the rejected field counted by headerBytes and never added to the
       global, so the free subtracted bytes the global had never gained and the
       total drifted DOWNWARD. Repeat a rejected header block and the process
       cap stops being a cap at all, which is the opposite of what it is for.
       The two figures have to move together or neither means anything. */
    atomic_fetch_add_explicit(&cn1H2InboundBytes, (long)(nameLen + valueLen),
                              memory_order_relaxed);
    if(r->headerBytes > CN1_H2_MAX_HEADER_BYTES) {
        return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
    }
    {
        /* The same walk the body limit does, and bounded the same way: the
           streams are capped by the concurrency setting, and a field is capped
           by the per-stream ceiling above, so this cannot become the expensive
           part of parsing a header block. r is already on s->open, so its own
           bytes are counted by the walk rather than added to it. */
        size_t total = 0;
        CN1H2Request* other = s->open;
        while(other != NULL) {
            total += other->headerBytes;
            other = other->next;
        }
        other = s->readyHead;
        while(other != NULL) {
            total += other->headerBytes;
            other = other->next;
        }
        if(total > CN1_H2_MAX_SESSION_HEADER_BYTES) {
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
    }
    /* Already charged above, so this only asks whether the process is over. */
    if(atomic_load_explicit(&cn1H2InboundBytes, memory_order_relaxed)
            > CN1_H2_MAX_PROCESS_INBOUND_BYTES) {
        return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
    }
    /* The pseudo-headers carry what a request line carries in HTTP/1.1.
       A FAILED COPY FAILS THE STREAM, the same answer the ordinary header below
       gives to the same failure: reporting success left the request queued with a
       required pseudo-header missing, and it was answered much later with an
       unrelated 400, 501 or 500 that says nothing about what happened. */
    if(nameLen == 7 && memcmp(name, ":method", 7) == 0) {
        r->method = cn1H2Dup(value, valueLen);
        return r->method == NULL ? NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE : 0;
    }
    if(nameLen == 5 && memcmp(name, ":path", 5) == 0) {
        r->path = cn1H2Dup(value, valueLen);
        return r->path == NULL ? NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE : 0;
    }
    if(nameLen == 7 && memcmp(name, ":scheme", 7) == 0) {
        r->scheme = cn1H2Dup(value, valueLen);
        return r->scheme == NULL ? NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE : 0;
    }
    if(nameLen == 10 && memcmp(name, ":authority", 10) == 0) {
        r->authority = cn1H2Dup(value, valueLen);
        return r->authority == NULL ? NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE : 0;
    }
    if(nameLen > 0 && name[0] == ':') {
        return 0; /* an unknown pseudo-header; nghttp2 has already validated it */
    }
    if(r->headerCount >= CN1_H2_MAX_HEADERS) {
        /* Reset the stream rather than keep the first CN1_H2_MAX_HEADERS and report
           success, which handed the handler a request with a later cookie,
           content-type or tracing header simply missing -- and nothing anywhere said
           so. TEMPORAL_CALLBACK_FAILURE fails this one stream and leaves the
           connection up; the client sees the request fail, which is the honest
           answer and the closest thing HTTP/2 has to HTTP/1's 431. */
        return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
    }
    {
        /* BOTH COPIES OR NEITHER. Either malloc can fail under native memory
           pressure, and incrementing headerCount over a half-copied entry
           published a NULL that headerNameImpl/headerValueImpl then handed to
           strlen -- taking the whole backend down instead of this one stream.
           Failing the stream is the answer the row above already gives for too
           many headers, and it leaves the connection up. */
        char* dupName = cn1H2Dup(name, nameLen);
        char* dupValue = dupName == NULL ? NULL : cn1H2Dup(value, valueLen);
        if(dupName == NULL || dupValue == NULL) {
            free(dupName);
            free(dupValue);
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
        r->headers[r->headerCount].name = dupName;
        r->headers[r->headerCount].value = dupValue;
        r->headerCount++;
    }
    return 0;
}

/* Writes all of `length` or fails. */
static int cn1H2WriteAll(int fd, const uint8_t* data, size_t length) {
    size_t done = 0;
    while(done < length) {
        ssize_t n = write(fd, data + done, length - done);
        if(n < 0 && errno == EINTR) {
            continue;
        }
        if(n <= 0) {
            return 0;
        }
        done += (size_t)n;
    }
    return 1;
}

/* Moves a request's body from the heap to a fresh unlinked temporary file,
   which the kernel reclaims when the descriptor closes however the request
   ends. */
static int cn1H2Spill(CN1H2Request* r) {
    char path[1100];
    const char* dir = NULL;
    int fd;
    if(atomic_load_explicit(&cn1H2SpoolDirSet, memory_order_acquire) && cn1H2SpoolDir[0] != 0) {
        dir = cn1H2SpoolDir;
    }
    if(dir == NULL) {
        dir = getenv("TMPDIR");
    }
    if(dir == NULL || dir[0] == 0) {
        dir = "/tmp";
    }
    if(snprintf(path, sizeof(path), "%s/cn1-spool-XXXXXX", dir) >= (int)sizeof(path)) {
        return 0;
    }
    fd = mkstemp(path);
    if(fd < 0) {
        return 0;
    }
    unlink(path);
    fcntl(fd, F_SETFD, FD_CLOEXEC);
    if(r->bodyLength > 0 && !cn1H2WriteAll(fd, r->body, r->bodyLength)) {
        close(fd);
        return 0;
    }
    atomic_fetch_sub_explicit(&cn1H2InboundBytes, (long)r->bodyCapacity, memory_order_relaxed);
    free(r->body);
    r->body = NULL;
    r->bodyCapacity = 0;
    r->spooled = 1;
    r->spoolFd = fd;
    return 1;
}

static int cn1H2OnDataChunk(nghttp2_session* session, uint8_t flags, int32_t streamId,
                            const uint8_t* data, size_t length, void* userData);
static long cn1H2BodyCap(CN1H2Request* r);
/* Only its address is used: the stream user data that marks a refused upload. */
static char cn1H2ResetAfterAnswer;
static void cn1H2RefuseTooLarge(CN1H2Session* s, CN1H2Request* r);

static int cn1H2OnData(nghttp2_session* session, uint8_t flags, int32_t streamId,
                       const uint8_t* data, size_t length, void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* open;
    int result;
    CN1H2Inbound* in = cn1H2FindInbound(s, streamId);
    if(in != NULL) {
        /* Never the body cap, the 413 or the spool: none of them fit a body that
           is consumed while it arrives. CN1_H2_MAX_STREAMING_BYTES bounds it. */
        cn1H2AppendInbound(s, in, data, length);
        return 0;
    }
    open = cn1H2FindOpen(s, streamId);
    /* Too large is answered, as HTTP/1 answers it: a 413 the client can read,
       then RST_STREAM(NO_ERROR) so it stops sending (RFC 9113 8.1). Only a
       plain reset used to follow, which an uploader reports as a protocol
       error rather than the limit it ran into. */
    if(open != NULL && !open->refused
            && (long)(open->bodyLength + length) > cn1H2BodyCap(open)) {
        cn1H2RefuseTooLarge(s, open);
        return 0;
    }
    result = cn1H2OnDataChunk(session, flags, streamId, data, length, userData);
    if(result != 0) {
        CN1H2Request* r = cn1H2FindOpen((CN1H2Session*)userData, streamId);
        if(r != NULL) {
            r->refused = 1;
        }
    }
    return result;
}

static int cn1H2OnDataChunk(nghttp2_session* session, uint8_t flags, int32_t streamId,
                            const uint8_t* data, size_t length, void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* r = cn1H2FindOpen(s, streamId);
    (void)session;
    (void)flags;
    if(r == NULL) {
        return 0;
    }
    /* The same ceiling both HTTP/1 framing paths enforce (HttpServer.MAX_BODY_BYTES).
       Without it a peer can stream DATA on one stream -- or on each of the streams
       its SETTINGS allows at once -- until this process is out of native memory,
       which the HTTP/1 side simply does not permit. Resetting the stream rather
       than failing the callback keeps the connection and its other streams alive:
       one oversized upload is that request's problem, not the session's. */
    if((long)(r->bodyLength + length) > atomic_load_explicit(&cn1H2BodyLimit, memory_order_relaxed)) {
        return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
    }
    if(!r->spooled && (long)(r->bodyLength + length)
            > atomic_load_explicit(&cn1H2SpoolThreshold, memory_order_relaxed)) {
        /* Past the threshold the body goes to disk, where it costs no heap and
           none of the in-memory ceilings below. A file that cannot be made is
           this stream's failure, as running out of buffer would be. */
        if(!cn1H2Spill(r)) {
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
    }
    if(r->spooled) {
        if(!cn1H2WriteAll(r->spoolFd, data, length)) {
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
        r->bodyLength += length;
        return 0;
    }
    {
        /* Walked rather than counted in a running total: the total would have to
           be decremented everywhere a request is freed, and one missed path
           leaks budget until the session refuses everything. Both lists hold
           bodies -- open ones are still arriving, ready ones are waiting for
           Java to read them -- and neither is longer than the concurrency
           setting. r is on the open list, so its own bodyLength is already in
           the sum and only the new bytes are added. */
        size_t total = length;
        CN1H2Request* other = s->open;
        /* Heap only: a spooled body is on disk and bounded by its own limit. */
        while(other != NULL) {
            total += other->spooled ? 0 : other->bodyLength;
            other = other->next;
        }
        other = s->readyHead;
        while(other != NULL) {
            total += other->spooled ? 0 : other->bodyLength;
            other = other->next;
        }
        if(total > CN1_H2_MAX_SESSION_BODY_BYTES) {
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
    }
    /* Reserved before the buffer grows and given back if the growth fails, so
       the counter neither drifts up nor admits two workers on the strength of
       one reading. cn1H2FreeRequest gives back the capacity when the request
       ends, which is the other half of the same arrangement. */
    if(r->bodyLength + length > r->bodyCapacity) {
        /* CAPACITY, NOT LENGTH, on both the test and the charge. This grows to
           twice what is needed, so charging the payload left roughly half of every
           buffer unaccounted -- a client that stopped just after a growth boundary
           held 8MB while the guard had been told 4MB, and across the permitted
           sessions and streams that is a process-wide ceiling admitting twice what
           it says. The capacity is what free() gives back, so it is what the
           counter has to follow.

           RESERVED, not tested and then charged. The delta below is a capacity
           step, so the last doubling under the per-body ceiling reserves about
           4MB for one 16KB frame: every worker reading the same total before any
           of them adds to it is how a fleet of sessions crosses the process
           ceiling together, by far more than the one chunk each this used to
           claim. Given back below if the growth fails, which is the whole reason
           the charge used to come after it. */
        size_t grown = (r->bodyLength + length) * 2 + 1024;
        size_t added;
        unsigned char* buf;
        size_t cap = (size_t)atomic_load_explicit(&cn1H2SpoolThreshold, memory_order_relaxed);
        if(cap > CN1_H2_MAX_BODY_BYTES) {
            cap = CN1_H2_MAX_BODY_BYTES;
        }
        if(grown > cap) {
            grown = cap;
        }
        if(grown < r->bodyLength + length) {
            grown = r->bodyLength + length;
        }
        added = grown - r->bodyCapacity;
        if(!cn1H2ReserveInboundBytes((long)added)) {
            return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
        }
        buf = (unsigned char*)realloc(r->body, grown);
        if(buf == NULL) {
            cn1H2ReleaseInboundBytes((long)added);
            return NGHTTP2_ERR_CALLBACK_FAILURE;
        }
        r->body = buf;
        r->bodyCapacity = grown;
    }
    memcpy(r->body + r->bodyLength, data, length);
    r->bodyLength += length;
    return 0;
}

/*
 * Whether the `length` bytes at `at` are `lower`, ignoring ASCII case.
 *
 * A field VALUE is not required to be lower case -- only a field name is -- so
 * an Expect token has to be compared this way. Folded by hand rather than with
 * strncasecmp, which folds by the C locale: the token is ASCII by specification
 * and must not depend on where the process is running, which is the same reason
 * nothing in this project reaches for toLowerCase on a protocol token.
 */
static int cn1H2EqualsLower(const char* at, size_t length, const char* lower) {
    size_t iter;
    for(iter = 0 ; iter < length ; iter++) {
        char c = at[iter];
        if(c >= 'A' && c <= 'Z') {
            c = (char)(c - 'A' + 'a');
        }
        if(c != lower[iter]) {
            return 0;
        }
    }
    return lower[length] == 0 ? 1 : 0;
}

/* Whether an ASCII value ends with `lower` (given in lower case), ignoring case. */
static int cn1H2EndsWithLower(const char* value, size_t length, const char* lower) {
    size_t n = strlen(lower);
    return length >= n && cn1H2EqualsLower(value + length - n, n, lower);
}

/*
 * HttpServer.isSpoolable, for the headers of one stream: a binary content type
 * sent identity encoded. The rule is Java's and lives there; this is the same
 * rule where it has to be applied, as the body arrives, so that a text or
 * compressed body is refused at the in-memory limit HTTP/1 holds it to rather
 * than written to disk up to the far larger spooled one and refused after.
 */
static int cn1H2Spoolable(CN1H2Request* r) {
    const char* type = NULL;
    const char* coding = NULL;
    size_t iter;
    size_t length;
    for(iter = 0 ; iter < (size_t)r->headerCount ; iter++) {
        if(r->headers[iter].name == NULL || r->headers[iter].value == NULL) {
            continue;
        }
        if(strcmp(r->headers[iter].name, "content-type") == 0) {
            type = r->headers[iter].value;
        } else if(strcmp(r->headers[iter].name, "content-encoding") == 0) {
            coding = r->headers[iter].value;
        }
    }
    if(coding != NULL) {
        while(*coding == ' ' || *coding == '\t') {
            coding++;
        }
        length = strlen(coding);
        while(length > 0 && (coding[length - 1] == ' ' || coding[length - 1] == '\t')) {
            length--;
        }
        if(length != 0 && !(length == 8 && cn1H2EqualsLower(coding, 8, "identity"))) {
            return 0;
        }
    }
    if(type == NULL) {
        return 0;
    }
    while(*type == ' ' || *type == '\t') {
        type++;
    }
    {
        const char* semi = strchr(type, ';');
        length = semi == NULL ? strlen(type) : (size_t)(semi - type);
    }
    while(length > 0 && (type[length - 1] == ' ' || type[length - 1] == '\t')) {
        length--;
    }
    if(length == 0 || (length >= 5 && cn1H2EqualsLower(type, 5, "text/"))) {
        return 0;
    }
    if((length == 16 && cn1H2EqualsLower(type, 16, "application/json"))
            || (length == 15 && cn1H2EqualsLower(type, 15, "application/xml"))
            || (length == 33 && cn1H2EqualsLower(type, 33, "application/x-www-form-urlencoded"))
            || (length == 22 && cn1H2EqualsLower(type, 22, "application/javascript"))
            || (length == 19 && cn1H2EqualsLower(type, 19, "application/graphql"))) {
        return 0;
    }
    return !(cn1H2EndsWithLower(type, length, "+json") || cn1H2EndsWithLower(type, length, "+xml"));
}

/* The spooled limit for a body that may be spooled, the in-memory one for any
   other -- the two limits HTTP/1 applies, chosen by the same rule. */
static long cn1H2BodyCap(CN1H2Request* r) {
    if(r->bodyCap == 0) {
        long limit = atomic_load_explicit(&cn1H2BodyLimit, memory_order_relaxed);
        r->bodyCap = cn1H2Spoolable(r) || limit < CN1_H2_MAX_BODY_BYTES
                ? limit : CN1_H2_MAX_BODY_BYTES;
    }
    return r->bodyCap;
}

/* Answers 413 and stops the upload; the request never reaches Java. */
static void cn1H2RefuseTooLarge(CN1H2Session* s, CN1H2Request* r) {
    nghttp2_nv tooLarge[1];
    tooLarge[0].name = (uint8_t*)":status";
    tooLarge[0].namelen = 7;
    tooLarge[0].value = (uint8_t*)"413";
    tooLarge[0].valuelen = 3;
    tooLarge[0].flags = NGHTTP2_NV_FLAG_NONE;
    nghttp2_submit_response(s->session, r->streamId, tooLarge, 1, NULL);
    /* The reset waits for the 413 to be on the wire (cn1H2OnFrameSend): nghttp2
       sends a queued RST_STREAM ahead of queued HEADERS, so submitting both here
       closed the stream before the client ever saw a status. */
    nghttp2_session_set_stream_user_data(s->session, r->streamId, &cn1H2ResetAfterAnswer);
    cn1H2Unlink(&s->open, r);
    cn1H2FreeRequest(r);
}

/* After a 413 for an upload still in progress, tell the client to stop
   sending (RFC 9113 8.1): the answer is complete and the rest is unwanted. */
static int cn1H2OnFrameSend(nghttp2_session* session, const nghttp2_frame* frame,
                            void* userData) {
    (void)userData;
    if(frame->hd.type == NGHTTP2_HEADERS
            && (frame->hd.flags & NGHTTP2_FLAG_END_STREAM) != 0
            && nghttp2_session_get_stream_user_data(session, frame->hd.stream_id)
                == &cn1H2ResetAfterAnswer) {
        nghttp2_session_set_stream_user_data(session, frame->hd.stream_id, NULL);
        nghttp2_submit_rst_stream(session, NGHTTP2_FLAG_NONE, frame->hd.stream_id,
                NGHTTP2_NO_ERROR);
    }
    return 0;
}

/*
 * Whether every token of an Expect field is 100-continue, which is the only
 * expectation this server can make true.
 *
 * The twin of HttpServer.onlyExpects100Continue, token for token, including its
 * two decisions: EVERY token is tested rather than just whether the one we know
 * is among them -- "100-continue, custom-extension" carries something nobody can
 * satisfy -- and an empty field expects nothing, so it is not an expectation
 * this server has met.
 */
static int cn1H2OnlyExpects100Continue(const char* value) {
    const char* at = value;
    int any = 0;
    for(;;) {
        const char* comma = strchr(at, ',');
        const char* end = comma == NULL ? at + strlen(at) : comma;
        const char* start = at;
        size_t length;
        while(start < end && (*start == ' ' || *start == '\t')) {
            start++;
        }
        while(end > start && (end[-1] == ' ' || end[-1] == '\t')) {
            end--;
        }
        length = (size_t)(end - start);
        if(length > 0) {
            any = 1;
            if(length != 12 || cn1H2EqualsLower(start, 12, "100-continue") == 0) {
                return 0;
            }
        }
        if(comma == NULL) {
            return any;
        }
        at = comma + 1;
    }
}

/*
 * Answers the Expect field as soon as the request's headers are in, rather than
 * after a body that is waiting to be invited.
 *
 * The point of 100-continue is that the client does not send the body until it is
 * told to. Enqueuing a request only on END_STREAM meant serveHttp2 never saw one
 * that was waiting, so it could not answer, and the client sat until its own
 * timeout before sending anyway -- every upload from such a client paying that
 * wait. And an expectation this server cannot satisfy was simply ignored here,
 * while the HTTP/1.1 path refuses it with 417: the same request answered two
 * ways depending on the protocol that carried it.
 *
 * Answered in C because this is where the headers are, and because the interim
 * response has to go out before the stream is anything Java can see. The rule
 * itself is the same rule, and the tests check both protocols against it.
 *
 * Returns 1 when the stream has been answered and freed, 0 when it continues.
 */
static int cn1H2ResolveExpect(CN1H2Session* s, CN1H2Request* r, int bodyToCome) {
    int found = 0;
    int satisfiable = 1;
    int iter;
    /* EVERY occurrence, not the first. A list field may be split across field
       lines -- "expect: 100-continue" then "expect: custom-extension" is the same
       field value as the comma form, and RFC 9110 5.3 says a recipient combines
       them -- so stopping at the first one answered 100 to a client that had also
       asked for something nobody can satisfy. The HTTP/1.1 path never had this
       hole: getHeader joins repeated fields with ", " before the same rule reads
       them, which is why only this loop needed the correction. */
    for(iter = 0 ; iter < r->headerCount ; iter++) {
        /* Lower case by the protocol: RFC 9113 requires it of a field name and
           nghttp2 has already refused anything else, which is how the
           pseudo-headers above are matched too. */
        if(r->headers[iter].name == NULL
                || strcmp(r->headers[iter].name, "expect") != 0) {
            continue;
        }
        found = 1;
        if(cn1H2OnlyExpects100Continue(r->headers[iter].value) == 0) {
            satisfiable = 0;
        }
    }
    if(found == 0) {
        return 0;
    }
    /* BEFORE THE INVITATION. 100-continue exists so a client can find out before
       it uploads, and cn1H2OnData resets the stream the moment the body crosses
       CN1_H2_MAX_BODY_BYTES -- so answering "go ahead" to a declared length
       already past it makes the client send megabytes to have them refused. The
       HTTP/1.1 path checks its own limit before answering the expectation; this
       is that check on the other protocol. */
    if(satisfiable != 0 && bodyToCome != 0) {
        for(iter = 0 ; iter < r->headerCount ; iter++) {
            if(r->headers[iter].name == NULL
                    || strcmp(r->headers[iter].name, "content-length") != 0
                    || r->headers[iter].value == NULL) {
                continue;
            }
            {
                char* end = NULL;
                long long declared = strtoll(r->headers[iter].value, &end, 10);
                /* Only a length this server can read is judged here. A malformed
                   one is nghttp2's to refuse, and an unreadable value must not be
                   turned into a refusal of its own by this loop. */
                if(end != NULL && *end == '\0' && declared > cn1H2BodyCap(r)) {
                    /* Answered, then reset once the 413 is out, so a client that
                       sends anyway after its wait is told to stop. */
                    cn1H2RefuseTooLarge(s, r);
                    return 1;
                }
            }
        }
    }
    if(satisfiable == 0) {
        /* 417, now. Per-stream rather than closing the connection, which is the
           h2 answer to one bad request -- the status is what has to agree with
           the HTTP/1.1 path, not the framing. */
        nghttp2_nv nva[1];
        nva[0].name = (uint8_t*)":status";
        nva[0].namelen = 7;
        nva[0].value = (uint8_t*)"417";
        nva[0].valuelen = 3;
        nva[0].flags = NGHTTP2_NV_FLAG_NONE;
        nghttp2_submit_response(s->session, r->streamId, nva, 1, NULL);
        cn1H2Unlink(&s->open, r);
        cn1H2FreeRequest(r);
        return 1;
    }
    if(bodyToCome) {
        /* The interim response the client is waiting for. A failure to submit it
           is not fatal to the stream: the client sends the body once its own wait
           expires, which is exactly the behaviour this removes. */
        nghttp2_nv nva[1];
        nva[0].name = (uint8_t*)":status";
        nva[0].namelen = 7;
        nva[0].value = (uint8_t*)"100";
        nva[0].valuelen = 3;
        nva[0].flags = NGHTTP2_NV_FLAG_NONE;
        nghttp2_submit_headers(s->session, NGHTTP2_FLAG_NONE, r->streamId,
                               NULL, nva, 1, NULL);
    }
    return 0;
}

static int cn1H2OnFrameRecv(nghttp2_session* session, const nghttp2_frame* frame,
                            void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* r;
    int endStream = (frame->hd.flags & NGHTTP2_FLAG_END_STREAM) != 0;
    (void)session;
    if(frame->hd.type == NGHTTP2_RST_STREAM) {
        s->resetStream = frame->hd.stream_id;
        return 0;
    }
    if(frame->hd.type != NGHTTP2_HEADERS && frame->hd.type != NGHTTP2_DATA) {
        return 0;
    }
    {
        /* A streaming request was delivered already; all that is left to learn
           is that the peer finished -- on its last DATA frame or a trailer
           HEADERS, whose fields are dropped as on_header drops every trailer. */
        CN1H2Inbound* in = cn1H2FindInbound(s, frame->hd.stream_id);
        if(in != NULL) {
            if(endStream && in->state == 0) {
                in->state = 1;
            }
            return 0;
        }
    }
    r = cn1H2FindOpen(s, frame->hd.stream_id);
    if(r == NULL || r->refused) {
        return 0;   /* a refused stream is freed when its reset closes it */
    }
    if(frame->hd.type == NGHTTP2_HEADERS
            && frame->headers.cat == NGHTTP2_HCAT_REQUEST
            && cn1H2IsGrpc(r)) {
        /* gRPC: delivered at the end of its HEADERS, because a streaming call
           needs its handler running before the client stops sending -- waiting
           for END_STREAM would deadlock every bidirectional call. Expect is not
           resolved: gRPC clients do not send it. END_STREAM may already be on
           this frame (a call with no request message), hence the initial state. */
        CN1H2Inbound* in = (CN1H2Inbound*)calloc(1, sizeof(CN1H2Inbound));
        if(in == NULL) {
            r->refused = 1;
            nghttp2_submit_rst_stream(s->session, NGHTTP2_FLAG_NONE, r->streamId,
                                      NGHTTP2_INTERNAL_ERROR);
            return 0;
        }
        in->streamId = r->streamId;
        in->state = endStream ? 1 : 0;
        in->next = s->inbound;
        s->inbound = in;
        cn1H2Unlink(&s->open, r);
        r->complete = 1;
        r->streaming = 1;
        cn1H2Enqueue(s, r);
        return 0;
    }
    /* BEFORE the END_STREAM test below, because a request that is waiting to be
       told to send its body has not set it. */
    if(frame->hd.type == NGHTTP2_HEADERS
            && frame->headers.cat == NGHTTP2_HCAT_REQUEST
            && cn1H2ResolveExpect(s, r, endStream == 0)) {
        return 0;
    }
    if(endStream == 0) {
        return 0;
    }
    /* The request is complete only now: END_STREAM is what says the client has
       finished, whether it arrived on HEADERS or on the last DATA frame. */
    cn1H2Unlink(&s->open, r);
    r->complete = 1;
    cn1H2Enqueue(s, r);
    return 0;
}

static int cn1H2OnStreamClose(nghttp2_session* session, int32_t streamId,
                              uint32_t errorCode, void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Request* r = cn1H2FindOpen(s, streamId);
    (void)session;
    if(s->closedPairs == s->closedCapacity) {
        int grown = s->closedCapacity == 0 ? 16 : s->closedCapacity * 2;
        JAVA_INT* bigger = (JAVA_INT*)realloc(s->closed, (size_t)grown * 2 * sizeof(JAVA_INT));
        /* Out of memory: the entry is lost, and Java then ends that span as an
           unwritten response when the connection goes -- a wrong status on one
           span, never a crash or a leak. */
        if(bigger != NULL) {
            s->closed = bigger;
            s->closedCapacity = grown;
        }
    }
    if(s->closedPairs < s->closedCapacity) {
        JAVA_INT code = (JAVA_INT)errorCode;
        if(streamId == s->resetStream) {
            /* The peer reset it. With NO_ERROR that is still a stream the response
               may not have finished on -- a client cancelling a download -- so it
               is reported as a failure, never as delivery. */
            s->resetStream = 0;
            if(code == 0) {
                code = -1;
            }
        }
        s->closed[s->closedPairs * 2] = (JAVA_INT)streamId;
        s->closed[s->closedPairs * 2 + 1] = code;
        s->closedPairs++;
    }
    if(r != NULL) {
        /* Reset before it completed: drop it rather than leak the stream state. */
        cn1H2Unlink(&s->open, r);
        cn1H2FreeRequest(r);
    } else {
        /* Not open, so it may be COMPLETE and waiting for Java to take it. Looking
           only at the open list left a cancelled request queued: serveHttp2() then
           ran its handler and tried to respond on a stream nghttp2 had already
           closed, and that failure reached the outer catch and dropped the whole
           connection -- resetting every other stream multiplexed on it. Not
           s->current, which Java is reading right now; nextRequest frees that one
           when it moves on. */
        CN1H2Request* ready = s->readyHead;
        while(ready != NULL && ready->streamId != streamId) {
            ready = ready->next;
        }
        if(ready != NULL) {
            cn1H2Unlink(&s->readyHead, ready);
            /* cn1H2Unlink does not know about the tail, and this may have BEEN the
               tail. The list is bounded by the concurrency setting, so finding the
               new one is cheaper than a second link to keep in step. */
            s->readyTail = s->readyHead;
            while(s->readyTail != NULL && s->readyTail->next != NULL) {
                s->readyTail = s->readyTail->next;
            }
            cn1H2FreeRequest(ready);
        }
    }
    /* A response whose body nghttp2 never read to EOF -- the peer reset the stream,
       or the body limit above reset it -- would otherwise sit on the list until the
       session ends. */
    cn1H2ReleaseBodyForStream(s, streamId);
    /* Closed means both sides are done or it was reset; either way no handler
       can still need what it had not taken, and remoteState answers -1. */
    cn1H2FreeInbound(s, streamId);
    return 0;
}

JAVA_LONG com_codename1_backend_Http2_createImpl___R_long(CODENAME_ONE_THREAD_STATE) {
    nghttp2_session_callbacks* callbacks;
    CN1H2Session* s;
    nghttp2_settings_entry settings[2];

    s = (CN1H2Session*)calloc(1, sizeof(CN1H2Session));
    if(s == NULL) {
        return 0;
    }
    if(nghttp2_session_callbacks_new(&callbacks) != 0) {
        free(s);
        return 0;
    }
    nghttp2_session_callbacks_set_send_callback(callbacks, cn1H2Send);
    nghttp2_session_callbacks_set_on_begin_headers_callback(callbacks, cn1H2OnBeginHeaders);
    nghttp2_session_callbacks_set_on_header_callback(callbacks, cn1H2OnHeader);
    nghttp2_session_callbacks_set_on_data_chunk_recv_callback(callbacks, cn1H2OnData);
    nghttp2_session_callbacks_set_on_frame_recv_callback(callbacks, cn1H2OnFrameRecv);
    nghttp2_session_callbacks_set_on_stream_close_callback(callbacks, cn1H2OnStreamClose);
    nghttp2_session_callbacks_set_on_frame_send_callback(callbacks, cn1H2OnFrameSend);

    if(nghttp2_session_server_new(&s->session, callbacks, s) != 0) {
        nghttp2_session_callbacks_del(callbacks);
        free(s);
        return 0;
    }
    nghttp2_session_callbacks_del(callbacks);

    /* The connection preface. A server MUST send SETTINGS first; a client that
       does not see it will not proceed. */
    settings[0].settings_id = NGHTTP2_SETTINGS_MAX_CONCURRENT_STREAMS;
    settings[0].value = 100;
    settings[1].settings_id = NGHTTP2_SETTINGS_INITIAL_WINDOW_SIZE;
    settings[1].value = 1024 * 1024;
    if(nghttp2_submit_settings(s->session, NGHTTP2_FLAG_NONE, settings, 2) != 0) {
        nghttp2_session_del(s->session);
        free(s);
        return 0;
    }
    return (JAVA_LONG)(intptr_t)s;
}

/* Feeds received bytes in. Returns how many were consumed, or -1. */
JAVA_INT com_codename1_backend_Http2_receiveImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    JAVA_ARRAY_BYTE* data;
    ssize_t n;
    if(s == NULL || buffer == JAVA_NULL) {
        return -1;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    n = nghttp2_session_mem_recv(s->session, (const uint8_t*)&data[offset], (size_t)length);
    return n < 0 ? -1 : (JAVA_INT)n;
}

/* Runs nghttp2's output side, filling the outbound buffer. */
JAVA_INT com_codename1_backend_Http2_pumpImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL) {
        return -1;
    }
    return nghttp2_session_send(s->session) == 0 ? 0 : -1;
}

JAVA_INT com_codename1_backend_Http2_pendingOutputImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    return s == NULL ? 0 : (JAVA_INT)s->outLength;
}

/*
 * Heap held by response bodies that have been SUBMITTED and not yet fully
 * written. This is not outLength: that buffer is what nghttp2 has already
 * serialised, while a submitted body is pulled from its provider only as the
 * peer's flow-control window allows. A client that stops sending WINDOW_UPDATE
 * therefore leaves every body it asked for retained here, which is the figure a
 * caller has to cap -- flushing frees nothing when the window is shut.
 *
 * A file-backed body owns a descriptor rather than a buffer, so it adds no heap
 * and is not counted; descriptors are bounded by the stream concurrency limit.
 */
JAVA_LONG com_codename1_backend_Http2_pendingBodyBytesImpl___long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    CN1H2Body* body;
    int64_t total = 0;
    if(s == NULL) {
        return 0;
    }
    for(body = s->bodies ; body != NULL ; body = body->next) {
        if(body->data != NULL && body->length > body->offset) {
            total += (int64_t)(body->length - body->offset);
        }
    }
    return (JAVA_LONG)total;
}

/*
 * File-backed response bodies outstanding across the process. Reported
 * separately from the byte figure because it is a different resource with a
 * different limit: such a body holds a DESCRIPTOR and no heap, so it is
 * invisible to the byte accounting, and a peer that never opens its window
 * keeps one per stream for as long as it likes.
 */
/*
 * Response-body heap outstanding across the PROCESS. The per-session figure says
 * what one connection is holding; this says what the machine is holding, which
 * is the number that decides whether there is memory left.
 */
JAVA_LONG com_codename1_backend_Http2_pendingBodyBytesAllImpl___R_long(CODENAME_ONE_THREAD_STATE) {
    return (JAVA_LONG)atomic_load_explicit(&cn1H2PendingBodyBytes, memory_order_relaxed);
}

JAVA_INT com_codename1_backend_Http2_pendingBodyFilesImpl___R_int(CODENAME_ONE_THREAD_STATE) {
    return (JAVA_INT)atomic_load_explicit(&cn1H2OpenFileBodies, memory_order_relaxed);
}

/* The ceiling for outstanding response bodies across the process. */
JAVA_VOID com_codename1_backend_Http2_setMaxBodyBytesImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG limit) {
    atomic_store_explicit(&cn1H2MaxBodyBytes, (long)limit, memory_order_relaxed);
}

/* The ceiling for outstanding file-backed response bodies across the process. */
JAVA_VOID com_codename1_backend_Http2_setMaxFileBodiesImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT limit) {
    atomic_store_explicit(&cn1H2MaxFileBodies, (long)limit, memory_order_relaxed);
}

/* Takes everything nghttp2 wants written, and empties the buffer. */
/* The streams closed since the last call, as (id, error code) pairs, and forgets
   them; null when there are none, so a turn with nothing closed allocates nothing. */
JAVA_OBJECT com_codename1_backend_Http2_closedStreamsImpl___long_R_int_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    JAVA_OBJECT arr;
    if(s == NULL || s->closedPairs == 0) {
        return JAVA_NULL;
    }
    arr = allocArray(threadStateData, s->closedPairs * 2, &class_array1__JAVA_INT,
                     sizeof(JAVA_ARRAY_INT), 1);
    memcpy((JAVA_ARRAY_INT*)CN1_ARRAY_DATA(arr), s->closed,
           (size_t)s->closedPairs * 2 * sizeof(JAVA_ARRAY_INT));
    s->closedPairs = 0;
    return arr;
}

JAVA_OBJECT com_codename1_backend_Http2_drainImpl___long_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    JAVA_OBJECT arr;
    if(s == NULL) {
        return JAVA_NULL;
    }
    arr = allocArray(threadStateData, (int)s->outLength, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    if(s->outLength > 0) {
        memcpy((JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr), s->out, s->outLength);
        s->outLength = 0;
    }
    /* Give the CAPACITY back too, not just the length. A session that once sent
       something large otherwise keeps that buffer for as long as it stays open,
       and a keep-alive pool of them holds every peak it ever reached.

       ONE CONSTANT for the test and for the size it shrinks to, because them
       being two different numbers is what went wrong: the test asked for more
       than CN1_H2_MAX_OUT_BYTES while the shrink went to 8KB, so a peer whose
       window kept the buffer just under a megabyte -- which the doubling growth
       lands on easily -- was never shrunk at all, and that capacity is in no
       accounting the process-wide ceilings cover. Multiplied by the connection
       limit, a client that fills and drains one response per connection and then
       leaves it open holds gigabytes the response-body guard never sees.

       So: anything above the idle size goes back to the idle size. The cost is a
       realloc per drain for a session whose framing exceeds 16KB, against a
       memcpy of the whole payload and a write syscall on the same path. */
    if(s->outCapacity > CN1_H2_IDLE_OUT_BYTES) {
        unsigned char* shrunk = (unsigned char*)realloc(s->out,
                                                        CN1_H2_IDLE_OUT_BYTES);
        if(shrunk != NULL) {
            s->out = shrunk;
            s->outCapacity = CN1_H2_IDLE_OUT_BYTES;
        }
    }
    return arr;
}

/*
 * Makes the next completed request current, so the accessors below describe it.
 * Returns its stream id, or -1 when there is none waiting.
 */
JAVA_INT com_codename1_backend_Http2_nextRequestImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL) {
        return -1;
    }
    if(s->current != NULL) {
        cn1H2FreeRequest(s->current);
        s->current = NULL;
    }
    if(s->readyHead == NULL) {
        return -1;
    }
    s->current = s->readyHead;
    s->readyHead = s->readyHead->next;
    if(s->readyHead == NULL) {
        s->readyTail = NULL;
    }
    s->current->next = NULL;
    return (JAVA_INT)s->current->streamId;
}

JAVA_OBJECT com_codename1_backend_Http2_methodImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL || s->current->method == NULL) {
        return JAVA_NULL;
    }
    /* Byte for byte, as asciiString() in HttpServer does for HTTP/1. Not a
       UTF-8 decode: an HTTP target is a sequence of OCTETS, and decoding
       them here made Request.byteAt -- which narrows each char back to a
       byte for percentDecode -- see different bytes than arrived. */
    return newStringFromAsciiLen(threadStateData, s->current->method,
                                 (int)strlen(s->current->method));
}

JAVA_OBJECT com_codename1_backend_Http2_pathImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL || s->current->path == NULL) {
        return JAVA_NULL;
    }
    /* Byte for byte, as asciiString() in HttpServer does for HTTP/1. Not a
       UTF-8 decode: an HTTP target is a sequence of OCTETS, and decoding
       them here made Request.byteAt -- which narrows each char back to a
       byte for percentDecode -- see different bytes than arrived. */
    return newStringFromAsciiLen(threadStateData, s->current->path,
                                 (int)strlen(s->current->path));
}

JAVA_OBJECT com_codename1_backend_Http2_authorityImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL || s->current->authority == NULL) {
        return JAVA_NULL;
    }
    /* Byte for byte, as asciiString() in HttpServer does for HTTP/1. Not a
       UTF-8 decode: an HTTP target is a sequence of OCTETS, and decoding
       them here made Request.byteAt -- which narrows each char back to a
       byte for percentDecode -- see different bytes than arrived. */
    return newStringFromAsciiLen(threadStateData, s->current->authority,
                                 (int)strlen(s->current->authority));
}

JAVA_INT com_codename1_backend_Http2_headerCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    return (s == NULL || s->current == NULL) ? 0 : (JAVA_INT)s->current->headerCount;
}

JAVA_OBJECT com_codename1_backend_Http2_headerNameImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT index) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL || index < 0 || index >= s->current->headerCount) {
        return JAVA_NULL;
    }
    /* A field value is OCTETS, not text: RFC 9110 allows obs-text, and the
       HTTP/1 path widens each byte to a char. Decoding UTF-8 here turned a
       lone 0xE9 into U+FFFD and collapsed a multi-byte run into one
       character, so a handler or a @RequestHeader binding saw a different
       value depending on which protocol carried it. */
    return newStringFromAsciiLen(threadStateData, s->current->headers[index].name,
            (int)strlen(s->current->headers[index].name));
}

JAVA_OBJECT com_codename1_backend_Http2_headerValueImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT index) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL || index < 0 || index >= s->current->headerCount) {
        return JAVA_NULL;
    }
    /* A field value is OCTETS, not text: RFC 9110 allows obs-text, and the
       HTTP/1 path widens each byte to a char. Decoding UTF-8 here turned a
       lone 0xE9 into U+FFFD and collapsed a multi-byte run into one
       character, so a handler or a @RequestHeader binding saw a different
       value depending on which protocol carried it. */
    return newStringFromAsciiLen(threadStateData, s->current->headers[index].value,
            (int)strlen(s->current->headers[index].value));
}

/* The descriptor of the current request's spooled body, handed to Java, which
   closes it from here on; -1 when the body is in memory. */
JAVA_INT com_codename1_backend_Http2_bodyFdImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    int fd;
    if(s == NULL || s->current == NULL || !s->current->spooled) {
        return -1;
    }
    fd = s->current->spoolFd;
    s->current->spoolFd = -1;
    return fd;
}

JAVA_LONG com_codename1_backend_Http2_bodyLengthImpl___long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL || s->current == NULL) {
        return 0;
    }
    return (JAVA_LONG)s->current->bodyLength;
}

JAVA_VOID com_codename1_backend_Http2_setBodyLimitsImpl___long_int_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG limit, JAVA_INT threshold, JAVA_OBJECT dir) {
    atomic_store_explicit(&cn1H2BodyLimit, (long)limit, memory_order_relaxed);
    atomic_store_explicit(&cn1H2SpoolThreshold, (long)threshold, memory_order_relaxed);
    /* Written once: the directory comes from the environment and every session
       passes the same one, so later calls have nothing to change and must not
       rewrite a buffer another worker may be reading. */
    if(dir != JAVA_NULL && !atomic_load_explicit(&cn1H2SpoolDirSet, memory_order_acquire)) {
        const char* d = stringToUTF8(threadStateData, dir);
        if(d != NULL && strlen(d) < sizeof(cn1H2SpoolDir)) {
            strcpy(cn1H2SpoolDir, d);
            atomic_store_explicit(&cn1H2SpoolDirSet, 1, memory_order_release);
        }
    }
}

JAVA_OBJECT com_codename1_backend_Http2_bodyImpl___long_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    JAVA_OBJECT arr;
    size_t length;
    if(s == NULL || s->current == NULL) {
        return JAVA_NULL;
    }
    length = s->current->spooled ? 0 : s->current->bodyLength;
    arr = allocArray(threadStateData, (int)length, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    if(length > 0) {
        memcpy((JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr), s->current->body, length);
    }
    return arr;
}

/* nghttp2 reads the response body through this, after submit returns. */
static ssize_t cn1H2ReadBody(nghttp2_session* session, int32_t streamId, uint8_t* buf,
                             size_t length, uint32_t* dataFlags, nghttp2_data_source* source,
                             void* userData) {
    CN1H2Session* s = (CN1H2Session*)userData;
    CN1H2Body* body = (CN1H2Body*)source->ptr;
    size_t remaining;
    if(body == NULL) {
        *dataFlags |= NGHTTP2_DATA_FLAG_EOF;
        return 0;
    }
    if(body->streaming && body->offset == body->length && !body->finished) {
        return NGHTTP2_ERR_DEFERRED;
    }
    remaining = body->length - body->offset;
    if(remaining > length) {
        remaining = length;
    }
    if(remaining > 0) {
        if(body->fd >= 0) {
            /* Straight into nghttp2's frame buffer. pread rather than read so the
               descriptor needs no seek position of its own -- two streams may be
               serving the same file. */
            ssize_t got;
            /* Retried here rather than deferred. NGHTTP2_ERR_DEFERRED suspends the
               provider until nghttp2_session_resume_data() is called, and nothing
               calls it -- a single EINTR would have left the download open and
               silent forever. A regular file never returns EAGAIN, so an error that
               is not EINTR is a real one. */
            do {
                got = pread(body->fd, buf, remaining,
                            (off_t)(body->fileOffset + (int64_t)body->offset));
            } while(got < 0 && errno == EINTR);
            if(got < 0) {
                return NGHTTP2_ERR_TEMPORAL_CALLBACK_FAILURE;
            }
            if(got == 0) {
                /* The file is shorter than Content-Length said -- it was truncated
                   under us. Ending the stream here sends fewer bytes than promised,
                   which the client detects; stalling forever would not. */
                *dataFlags |= NGHTTP2_DATA_FLAG_EOF;
                cn1H2ReleaseBody(s, body);
                return 0;
            }
            remaining = (size_t)got;
        } else {
            memcpy(buf, body->data + body->offset, remaining);
        }
        body->offset += remaining;
        /* NOT DECREMENTED HERE. What the ceiling bounds is memory held, and
           body->data stays allocated at its full length until the stream ends --
           sending a byte frees nothing. Counting sent bytes instead let a client
           grant credit for all but the last byte of one body after another and
           leave each multi-megabyte allocation charged at one byte, so the budget
           admitted the next one. The whole allocation is released in
           cn1H2FreeBody, which is the moment the memory actually goes away. */
    }
    if(body->offset >= body->length && (!body->streaming || body->finished)) {
        *dataFlags |= NGHTTP2_DATA_FLAG_EOF;
        if(body->trailerNva != NULL) {
            /* The documented way to end with trailers: EOF without END_STREAM on
               this DATA frame, and nghttp2_submit_trailer from inside the read
               callback, which queues the HEADERS(END_STREAM) right behind it.
               nghttp2 copies the fields during the submit, so the body (which
               owns them) can go immediately after. If the submit fails the
               stream is reset instead: closing it without the grpc-status the
               client waits for would leave it hanging on a half-closed call. */
            *dataFlags |= NGHTTP2_DATA_FLAG_NO_END_STREAM;
            if(nghttp2_submit_trailer(session, streamId, body->trailerNva,
                                      body->trailerCount) != 0) {
                nghttp2_submit_rst_stream(session, NGHTTP2_FLAG_NONE, streamId,
                                          NGHTTP2_INTERNAL_ERROR);
            }
        }
        cn1H2ReleaseBody(s, body);
    }
    return (ssize_t)remaining;
}

/*
 * Builds the response header block shared by both response forms.
 *
 * The nva entries point INTO *statusOut and *headerOut, which the caller frees
 * after submitting -- nghttp2 copies what it needs during the submit call. Returns
 * the header count, or -1 when the status could not be read.
 */
static long cn1H2BuildHeaders(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT status,
                              JAVA_OBJECT headerLines, nghttp2_nv* nva,
                              char** statusOut, char** headerOut) {
    char* statusCopy;
    char* headerCopy = NULL;
    size_t count = 0;

    *statusOut = NULL;
    *headerOut = NULL;
    /* A NULL status builds a trailer section: the same field validation, and no
       :status, which a trailer must not carry (RFC 9113 8.1). */
    if(status == JAVA_NULL) {
        statusCopy = NULL;
    } else {
        const char* tmp = stringToUTF8(threadStateData, status);
        if(tmp == NULL) {
            return -1;
        }
        statusCopy = strdup(tmp);
        if(statusCopy == NULL) {
            return -1;
        }
    }
    if(headerLines != JAVA_NULL) {
        /* BYTES, one per field-value character, because that is what a field
           value is -- see Http2.headerBytes. stringToUTF8 was encoding them, so
           an obs-text character the server's own validation accepts went out as
           one byte over HTTP/1.1 and two here. */
        int headerLength = (int)((JAVA_ARRAY)headerLines)->length;
        if(headerLength > 0) {
            headerCopy = (char*)malloc((size_t)headerLength + 1);
            if(headerCopy != NULL) {
                memcpy(headerCopy, (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(headerLines),
                       (size_t)headerLength);
                /* Terminated because the parsing below walks a C string. Nothing
                   in the block can be a NUL: the validation refuses every
                   character under 0x20. */
                headerCopy[headerLength] = 0;
            }
            if(headerCopy == NULL) {
                /* A FAILED COPY IS NOT "NO HEADERS". Leaving headerCopy null here
                   is indistinguishable below from a response that carried none, so
                   the status and body went out and reported success while every
                   header the handler set was dropped -- the same silent loss the
                   comment below describes for a block that did not fit, which is
                   why that one counts first. A Set-Cookie that does not travel
                   ends the session; a CORS or cache header that does not travel
                   changes what the client is allowed to do with the answer. */
                free(statusCopy);
                return -1;
            }
        }
    }
    *statusOut = statusCopy;
    *headerOut = headerCopy;

    if(statusCopy != NULL) {
        nva[count].name = (uint8_t*)":status";
        nva[count].namelen = 7;
        nva[count].value = (uint8_t*)statusCopy;
        nva[count].valuelen = strlen(statusCopy);
        nva[count].flags = NGHTTP2_NV_FLAG_NONE;
        count++;
    }

    if(headerCopy != NULL) {
        char* line = headerCopy;
        /* Counted first, because running out of room used to end the loop quietly:
           the response went out with the headers that fit and reported success, so
           a late Set-Cookie, a CORS header or a security header simply was not
           there over HTTP/2 while HTTP/1 sent all of them. Refusing is the honest
           answer -- the handler asked for something this path cannot deliver. */
        {
            int wanted = count;
            char* scan = headerCopy;
            while(scan != NULL && *scan != 0) {
                char* nl = strchr(scan, '\n');
                char* colon = strchr(scan, ':');
                /* The colon has to be on THIS line: strchr runs to the end of the
                   whole block, so a colon further down would have counted a line
                   that has none, and the count would refuse responses that fit. */
                if(colon != NULL && (nl == NULL || colon < nl)) {
                    wanted++;
                }
                scan = nl == NULL ? NULL : nl + 1;
            }
            if(wanted > CN1_H2_MAX_HEADERS) {
                free(statusCopy);
                free(headerCopy);
                return -1;
            }
        }
        while(line != NULL && *line != 0 && count < CN1_H2_MAX_HEADERS) {
            char* nl = strchr(line, '\n');
            char* colon;
            if(nl != NULL) {
                *nl = 0;
            }
            colon = strchr(line, ':');
            if(colon != NULL) {
                char* value = colon + 1;
                *colon = 0;
                while(*value == ' ') {
                    value++;
                }
                /* HTTP/2 header names must be lower case; a capital is a protocol
                   error the peer will reset the stream over. */
                {
                    char* c = line;
                    while(*c != 0) {
                        if(*c >= 'A' && *c <= 'Z') {
                            *c = (char)(*c - 'A' + 'a');
                        }
                        c++;
                    }
                }
                /* Connection-specific headers are forbidden in HTTP/2, and RFC
                   9113 8.2.2 names FIVE of them. Proxy-Connection was the one
                   missing, so a handler that forwarded response metadata sent a
                   field the peer may reset the stream over -- and only when h2
                   was negotiated, while the same handler answered fine over
                   HTTP/1.1. One server, two answers, decided by ALPN. */
                if(strcmp(line, "connection") != 0 && strcmp(line, "keep-alive") != 0
                        && strcmp(line, "proxy-connection") != 0
                        && strcmp(line, "transfer-encoding") != 0 && strcmp(line, "upgrade") != 0) {
                    nva[count].name = (uint8_t*)line;
                    nva[count].namelen = strlen(line);
                    nva[count].value = (uint8_t*)value;
                    nva[count].valuelen = strlen(value);
                    nva[count].flags = NGHTTP2_NV_FLAG_NONE;
                    count++;
                }
            }
            line = nl == NULL ? NULL : nl + 1;
        }
    }
    return (long)count;
}

/*
 * Submits a response. headerLines is "name: value" separated by '\n'; the status
 * is passed separately because :status is a pseudo-header nghttp2 requires first.
 */
JAVA_INT com_codename1_backend_Http2_respondImpl___long_int_java_lang_String_byte_1ARRAY_byte_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId, JAVA_OBJECT status, JAVA_OBJECT headerLines, JAVA_OBJECT body) {
    CN1H2Body* pending;
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    nghttp2_nv nva[CN1_H2_MAX_HEADERS + 1];
    char* headerCopy = NULL;
    char* statusCopy = NULL;
    size_t count = 0;
    nghttp2_data_provider provider;
    int rc;

    if(s == NULL) {
        return -1;
    }
    {
        long built = cn1H2BuildHeaders(threadStateData, status, headerLines, nva,
                                       &statusCopy, &headerCopy);
        if(built < 0) {
            return -1;
        }
        count = (size_t)built;
    }

    /* A resubmission for the same stream would otherwise leave the old one to be
       freed only at stream close. */
    cn1H2ReleaseBodyForStream(s, streamId);
    pending = NULL;
    if(body != JAVA_NULL && ((JAVA_ARRAY)body)->length > 0) {
        JAVA_ARRAY arr = (JAVA_ARRAY)body;
        /* RESERVED first. Charging after the copy spends exactly what the
           ceiling exists to withhold, and does it once per session that happens
           to be running -- so the real peak was the limit plus a body for every
           concurrent responder, whatever the configured number said. */
        if(!cn1H2ReserveBodyBytes((long)arr->length)) {
            free(statusCopy);
            free(headerCopy);
            return -2;
        }
        pending = (CN1H2Body*)calloc(1, sizeof(CN1H2Body));
        if(pending != NULL) {
            pending->data = (unsigned char*)malloc((size_t)arr->length);
            if(pending->data == NULL) {
                free(pending);
                pending = NULL;
            } else {
                memcpy(pending->data, (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr), (size_t)arr->length);
                pending->streamId = streamId;
                pending->fd = -1;
                pending->fileOffset = 0;
                pending->length = (size_t)arr->length;
                pending->offset = 0;
                pending->next = s->bodies;
                s->bodies = pending;
            }
        }
        if(pending == NULL) {
            /* The reservation outlived its body; give it back or the ceiling
               ratchets down one failed allocation at a time. */
            atomic_fetch_sub_explicit(&cn1H2PendingBodyBytes, (long)arr->length,
                                      memory_order_relaxed);
            /* The body could not be copied. Submitting anyway sends the headers with
               an EMPTY body and reports success, so the caller ships a 200 whose
               content silently went missing under memory pressure. Failing here lets
               it be seen. */
            free(statusCopy);
            free(headerCopy);
            return -1;
        }
    }
    provider.source.ptr = pending;
    provider.read_callback = cn1H2ReadBody;

    rc = nghttp2_submit_response(s->session, streamId, nva, count,
                                 pending != NULL ? &provider : NULL);
    free(statusCopy);
    free(headerCopy);
    return rc == 0 ? 0 : -1;
}

/*
 * Submits a response whose body is a range of an open file.
 *
 * The descriptor becomes the session's here, whatever happens: on the failure paths
 * below and, once submitted, when the body is released at EOF, at an early stream
 * reset or at teardown. A caller that closed it itself would pull the file out from
 * under the provider mid-response.
 */
JAVA_INT com_codename1_backend_Http2_respondFileImpl___long_int_java_lang_String_byte_1ARRAY_int_long_long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId, JAVA_OBJECT status, JAVA_OBJECT headerLines, JAVA_INT fd, JAVA_LONG offset, JAVA_LONG length) {
    CN1H2Body* pending;
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    nghttp2_nv nva[CN1_H2_MAX_HEADERS + 1];
    char* headerCopy = NULL;
    char* statusCopy = NULL;
    size_t count = 0;
    nghttp2_data_provider provider;
    int rc;

    if(s == NULL || fd < 0) {
        if(fd >= 0) {
            close(fd);
        }
        return -1;
    }
    {
        long built = cn1H2BuildHeaders(threadStateData, status, headerLines, nva,
                                       &statusCopy, &headerCopy);
        if(built < 0) {
            close(fd);
            return -1;
        }
        count = (size_t)built;
    }

    cn1H2ReleaseBodyForStream(s, streamId);
    pending = (CN1H2Body*)calloc(1, sizeof(CN1H2Body));
    if(pending == NULL) {
        close(fd);
        free(statusCopy);
        free(headerCopy);
        return -1;
    }
    /* RESERVED before the descriptor is taken, not counted after. */
    if(!cn1H2ReserveFileBody()) {
        free(pending);
        free(statusCopy);
        free(headerCopy);
        return -2;
    }
    pending->streamId = streamId;
    pending->data = NULL;
    pending->fd = fd;
    pending->fileOffset = (int64_t)offset;
    pending->length = (size_t)length;
    pending->offset = 0;
    pending->next = s->bodies;
    s->bodies = pending;

    provider.source.ptr = pending;
    provider.read_callback = cn1H2ReadBody;

    rc = nghttp2_submit_response(s->session, streamId, nva, count, &provider);
    if(rc != 0) {
        /* The provider will never run, so nothing else will free this. */
        cn1H2ReleaseBody(s, pending);
    }
    free(statusCopy);
    free(headerCopy);
    return rc == 0 ? 0 : -1;
}

/* One reusable chunk per generated response. No callback enters Java from nghttp2. */
JAVA_INT com_codename1_backend_Http2_respondStreamImpl___long_int_java_lang_String_byte_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId, JAVA_OBJECT status, JAVA_OBJECT headers) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    CN1H2Body* body;
    nghttp2_nv nva[CN1_H2_MAX_HEADERS + 1];
    nghttp2_data_provider provider;
    char* statusCopy = NULL;
    char* headerCopy = NULL;
    long count;
    int rc;
    if(s == NULL) return -1;
    count = cn1H2BuildHeaders(threadStateData, status, headers, nva, &statusCopy, &headerCopy);
    if(count < 0) return -1;
    if(!cn1H2ReserveBodyBytes(16384)) {
        free(statusCopy);
        free(headerCopy);
        return -2;
    }
    body = (CN1H2Body*)calloc(1, sizeof(CN1H2Body));
    if(body != NULL) body->data = (unsigned char*)malloc(16384);
    if(body == NULL || body->data == NULL) {
        free(body);
        atomic_fetch_sub_explicit(&cn1H2PendingBodyBytes, 16384, memory_order_relaxed);
        free(statusCopy);
        free(headerCopy);
        return -1;
    }
    body->streamId = streamId;
    body->fd = -1;
    body->streaming = 1;
    body->next = s->bodies;
    s->bodies = body;
    provider.source.ptr = body;
    provider.read_callback = cn1H2ReadBody;
    rc = nghttp2_submit_response(s->session, streamId, nva, (size_t)count, &provider);
    if(rc != 0) cn1H2ReleaseBody(s, body);
    free(statusCopy);
    free(headerCopy);
    return rc == 0 ? 0 : -1;
}

static CN1H2Body* cn1H2StreamingBody(CN1H2Session* s, int32_t streamId) {
    CN1H2Body* body;
    if(s == NULL) return NULL;
    for(body = s->bodies; body != NULL; body = body->next) {
        if(body->streamId == streamId && body->streaming) return body;
    }
    return NULL;
}

JAVA_INT com_codename1_backend_Http2_streamChunkImpl___long_int_byte_1ARRAY_int_boolean_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId, JAVA_OBJECT bytes, JAVA_INT length, JAVA_BOOLEAN end) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    CN1H2Body* body = cn1H2StreamingBody(s, streamId);
    if(body == NULL || body->finished || body->offset != body->length
            || bytes == JAVA_NULL || length < 0 || length > 16384
            || length > ((JAVA_ARRAY)bytes)->length) return -1;
    if(length > 0) memcpy(body->data, CN1_ARRAY_DATA(bytes), (size_t)length);
    body->length = (size_t)length;
    body->offset = 0;
    body->finished = end != JAVA_FALSE;
    /* A consumed chunk may have exactly exhausted the peer window before the
       provider was called again to defer; resume is only needed when deferred. */
    nghttp2_session_resume_data(s->session, streamId);
    return 0;
}

JAVA_INT com_codename1_backend_Http2_resetStreamImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL) return -1;
    /* nghttp2 closes the stream and releases its provider through the usual
       on_stream_close callback when the reset is sent. */
    return nghttp2_submit_rst_stream(s->session, NGHTTP2_FLAG_NONE, streamId, NGHTTP2_INTERNAL_ERROR);
}

JAVA_INT com_codename1_backend_Http2_refuseStreamImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL) return -1;
    /* REFUSED_STREAM tells the peer no application processing happened, so it
       may retry the request, a POST included (RFC 9113 8.7). */
    return nghttp2_submit_rst_stream(s->session, NGHTTP2_FLAG_NONE, streamId, NGHTTP2_REFUSED_STREAM);
}

JAVA_INT com_codename1_backend_Http2_streamPendingImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId) {
    CN1H2Body* body = cn1H2StreamingBody((CN1H2Session*)(intptr_t)handle, streamId);
    return body == NULL ? -1 : (JAVA_INT)(body->length - body->offset);
}

/*
 * Ends a streamed response with a trailer section. The trailer is not submitted
 * here: a chunk queued by streamChunk may still be unsent, and nghttp2 requires
 * the trailer to follow the last DATA frame, so it is stored on the body and
 * submitted by cn1H2ReadBody when that body reaches EOF. Returns 0, or -1 when
 * the stream has no open streamed response or the fields are invalid.
 */
JAVA_INT com_codename1_backend_Http2_streamEndImpl___long_int_byte_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId, JAVA_OBJECT trailers) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    CN1H2Body* body = cn1H2StreamingBody(s, streamId);
    nghttp2_nv nva[CN1_H2_MAX_HEADERS + 1];
    char* statusCopy = NULL;
    char* block = NULL;
    long count;
    if(body == NULL || body->finished) {
        return -1;
    }
    count = cn1H2BuildHeaders(threadStateData, JAVA_NULL, trailers, nva, &statusCopy, &block);
    if(count < 0) {
        return -1;
    }
    if(count > 0) {
        body->trailerNva = (nghttp2_nv*)malloc((size_t)count * sizeof(nghttp2_nv));
        if(body->trailerNva == NULL) {
            free(block);
            return -1;
        }
        /* The entries point into `block`, which the body now owns with them. */
        memcpy(body->trailerNva, nva, (size_t)count * sizeof(nghttp2_nv));
        body->trailerBlock = block;
        body->trailerCount = (size_t)count;
    } else {
        /* No fields survived (all connection-specific): end with DATA. */
        free(block);
    }
    body->finished = 1;
    nghttp2_session_resume_data(s->session, streamId);
    return 0;
}

/* A streaming request's body bytes received since the last call, or null. */
JAVA_OBJECT com_codename1_backend_Http2_takeDataImpl___long_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId) {
    CN1H2Inbound* in = cn1H2FindInbound((CN1H2Session*)(intptr_t)handle, streamId);
    JAVA_OBJECT arr;
    if(in == NULL || in->length == 0) {
        return JAVA_NULL;
    }
    arr = allocArray(threadStateData, (int)in->length, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    memcpy((JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr), in->data, in->length);
    /* Back to empty rather than kept at its high-water mark: a long-lived call
       that once received a large message would otherwise pin it for its life. */
    cn1H2DropInboundData(in);
    return arr;
}

JAVA_INT com_codename1_backend_Http2_remoteStateImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT streamId) {
    CN1H2Inbound* in = cn1H2FindInbound((CN1H2Session*)(intptr_t)handle, streamId);
    return in == NULL ? -1 : (JAVA_INT)in->state;
}

JAVA_BOOLEAN com_codename1_backend_Http2_wantsMoreImpl___long_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    if(s == NULL) {
        return JAVA_FALSE;
    }
    return (nghttp2_session_want_read(s->session) || nghttp2_session_want_write(s->session))
            ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_backend_Http2_hasOpenStreamsImpl___long_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    return s != NULL && (s->open != NULL || s->readyHead != NULL || s->current != NULL
            || s->inbound != NULL || s->bodies != NULL || nghttp2_session_want_write(s->session))
            ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_backend_Http2_destroyImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    CN1H2Session* s = (CN1H2Session*)(intptr_t)handle;
    CN1H2Request* r;
    if(s == NULL) {
        return;
    }
    nghttp2_session_del(s->session);
    r = s->open;
    while(r != NULL) {
        CN1H2Request* next = r->next;
        cn1H2FreeRequest(r);
        r = next;
    }
    r = s->readyHead;
    while(r != NULL) {
        CN1H2Request* next = r->next;
        cn1H2FreeRequest(r);
        r = next;
    }
    cn1H2FreeRequest(s->current);
    free(s->out);
    free(s->closed);
    while(s->bodies != NULL) {
        CN1H2Body* next = s->bodies->next;
        cn1H2FreeBody(s->bodies);
        s->bodies = next;
    }
    while(s->inbound != NULL) {
        cn1H2FreeInbound(s, s->inbound->streamId);
    }
    free(s);
}
