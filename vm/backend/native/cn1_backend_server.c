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
 * Listening sockets and a readiness poller for server-side binaries.
 *
 * Why a reactor rather than a thread per connection: a parked ParparVM thread was
 * measured at 243KB on musl/arm64 (see vm/benchmarks ThreadCost), so ten thousand
 * connections would be gigabytes of threads. A connection here is an fd; only the
 * ones with a request in flight occupy a worker.
 *
 * epoll on Linux, kqueue on the BSDs and macOS, behind one interface. Level-
 * triggered on purpose: edge-triggered requires draining every fd to EAGAIN on
 * every wake-up, and the whole point of this design is that the poller hands a
 * ready fd to a worker and stops thinking about it.
 */
#include "cn1_globals.h"
#include "cn1_virtual_thread.h"
#include "java_lang_String.h"
#include <stdatomic.h>
#include <stdio.h>
#include <string.h>
#include <errno.h>
#include <signal.h>
#ifndef _WIN32
#include <poll.h>
#endif
#include <stdlib.h>

#ifndef _WIN32
#include <unistd.h>
#include <fcntl.h>
#include <sys/types.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
#include <netdb.h>
#endif

#if defined(__linux__)
#include <sys/epoll.h>
#define CN1_HAVE_EPOLL 1
#include <time.h>
/* How long a busy reactor polls before it sleeps; see waitImpl. */
#ifndef CN1_REACTOR_SPIN_NS
#define CN1_REACTOR_SPIN_NS 20000L
#endif
/* Per host thread: whether this thread's last timed wait found work. */
static __thread int cn1ReactorBusy;
#elif defined(__APPLE__) || defined(__FreeBSD__) || defined(__NetBSD__) || defined(__OpenBSD__)
#include <sys/event.h>
#include <sys/time.h>
#define CN1_HAVE_KQUEUE 1
#endif

/*
 * Whether the running code may PARK: it is on a virtual thread that holds no
 * monitor. A pinned virtual thread -- one inside `synchronized` -- waits the way a
 * platform thread does instead, holding its host; see cn1VirtualThreadPinned for
 * why switching out there would let another virtual thread into the same
 * critical section. Every park in the backend asks this, never "am I virtual".
 */
int cn1BackendCanPark(void) {
    if(cn1VirtualThreadCurrent() == 0) {
        return 0;
    }
    if(cn1VirtualThreadPinned()) {
        /* About to block the host instead of parking: CN1_TRACE_PINNED=1 reports it. */
        cn1TracePinned("blocking I/O while holding a monitor");
        return 0;
    }
    return 1;
}

#ifndef _WIN32
struct cn1PollWait {
    struct pollfd* fds;
    int count;
    int timeout;
    int rc;
    int err;
};

static void cn1PollRun(void* arg) {
    struct cn1PollWait* w = (struct cn1PollWait*)arg;
    w->rc = poll(w->fds, (nfds_t)w->count, w->timeout); // cn1-blocking: the caller of cn1BackendPoll has parked the thread, and cn1VirtualThreadWaitStopped its host
    w->err = errno;
}

/*
 * poll() for a wait that keeps its thread; every wait in the backend that does not park goes
 * through here. On a virtual thread that is its host as well, which a collection must not
 * have to wait for. Call it inside CN1_YIELD_THREAD, as poll().
 */
int cn1BackendPoll(struct pollfd* fds, int count, long long timeoutMillis) {
    struct cn1PollWait w;
    w.fds = fds;
    w.count = count;
    w.timeout = timeoutMillis > 0x7fffffffLL ? 0x7fffffff : timeoutMillis < 0 ? -1 : (int)timeoutMillis;
    cn1VirtualThreadWaitStopped(cn1PollRun, &w);
    errno = w.err;
    return w.rc;
}
#endif

/* Mirrors the Java side; keep in sync with Reactor. */
#define CN1_EVENT_READ  1
#define CN1_EVENT_WRITE 2
#define CN1_EVENT_ONESHOT 4

#ifdef MSG_NOSIGNAL
#define CN1_SEND_FLAGS MSG_NOSIGNAL
#else
#define CN1_SEND_FLAGS 0
#endif

/* Start-up milestones for CN1_STARTUP_PHASES, each printed once, the first time it
   happens; unset, a milestone costs one relaxed load. The backend performance gate
   sets it on every start it times, so a slow start names the interval that grew:
   before main, main to listening, listening to the first accept, or the first
   request's read to its answer. */
static _Atomic int cn1PhaseListening;
static _Atomic int cn1PhaseAccepted;
static _Atomic int cn1PhaseRead;
static _Atomic int cn1PhaseWritten;
static void cn1BackendPhase(_Atomic int* seen, const char* name) {
    if(!atomic_load_explicit(seen, memory_order_relaxed)
            && !atomic_exchange_explicit(seen, 1, memory_order_relaxed)) {
        cn1StartupPhase(name);
    }
}

JAVA_INT com_codename1_backend_ServerSocket_bindImpl___java_lang_String_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT host, JAVA_INT port, JAVA_INT backlog) {
#ifdef _WIN32
    (void)host; (void)port; (void)backlog;
    return -1;
#else
    struct sockaddr_in addr;
    int fd;
    int on = 1;
    const char* h = host == JAVA_NULL ? NULL : stringToUTF8(threadStateData, host);

    /* SIGPIPE's default action is to kill the process, and a client that goes away
       mid-response makes send() raise it. Ignoring it here rather than only inside
       Signals.installShutdownHandler(): that call is optional, so a server that
       never made it died the first time a browser closed a tab. Setting it once at
       bind costs nothing and cannot be skipped by a server that listens. */
    signal(SIGPIPE, SIG_IGN);

    if(h != NULL && h[0] != 0 && strcmp(h, "0.0.0.0") != 0) {
        /* Resolved, not parsed as numeric IPv4.
           inet_pton alone accepted only a dotted quad, so "localhost" -- the most
           ordinary bind host there is -- and every IPv6 address failed startup, but
           ONLY once packaged natively: the JavaSE side goes through
           InetSocketAddress and takes all of them, so the configuration was proven
           under cn1:backend and then would not start. */
        struct addrinfo hints;
        struct addrinfo* res = NULL;
        struct addrinfo* it;
        char portStr[16];
        memset(&hints, 0, sizeof(hints));
        hints.ai_family = AF_UNSPEC;
        hints.ai_socktype = SOCK_STREAM;
        hints.ai_flags = AI_PASSIVE;
        snprintf(portStr, sizeof(portStr), "%d", (int)port);
        /* The same reason the outbound connect yields around this: getaddrinfo
           blocks, and a thread the VM believes is running holds up a collection
           for as long as the resolver takes. `h` is in the thread state's own
           malloc'd buffer, so it survives the yield. */
        CN1_YIELD_THREAD;
        if(getaddrinfo(h, portStr, &hints, &res) != 0) {
            CN1_RESUME_THREAD;
            return -1;
        }
        CN1_RESUME_THREAD;
        for(it = res ; it != NULL ; it = it->ai_next) {
            fd = socket(it->ai_family, it->ai_socktype, it->ai_protocol);
            if(fd < 0) {
                continue;
            }
            setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, (const char*)&on, sizeof(on));
            if(bind(fd, it->ai_addr, it->ai_addrlen) == 0 && listen(fd, backlog) == 0) {
                freeaddrinfo(res);
                cn1BackendPhase(&cn1PhaseListening, "listening");
                return fd;
            }
            close(fd);
        }
        freeaddrinfo(res);
        return -1;
    }

    /* A null host means "every interface", and that has to include the v6 ones:
       an AF_INET socket cannot accept an IPv6 client, so the default binding was
       unreachable in an IPv6-only deployment while an explicitly named host --
       which takes the getaddrinfo path above -- worked. A v6 socket with
       V6ONLY cleared serves both families through one descriptor. Falling back
       to AF_INET keeps hosts with no IPv6 at all working exactly as before. */
    {
        struct sockaddr_in6 addr6;
        int off = 0;
        fd = socket(AF_INET6, SOCK_STREAM, 0);
        if(fd >= 0) {
            setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, (const char*)&on, sizeof(on));
            if(setsockopt(fd, IPPROTO_IPV6, IPV6_V6ONLY, (const char*)&off,
                    sizeof(off)) == 0) {
                memset(&addr6, 0, sizeof(addr6));
                addr6.sin6_family = AF_INET6;
                addr6.sin6_port = htons((unsigned short)port);
                addr6.sin6_addr = in6addr_any;
                if(bind(fd, (struct sockaddr*)&addr6, sizeof(addr6)) == 0
                        && listen(fd, backlog) == 0) {
                    cn1BackendPhase(&cn1PhaseListening, "listening");
                    return fd;
                }
            }
            close(fd);
        }
    }

    fd = socket(AF_INET, SOCK_STREAM, 0);
    if(fd < 0) {
        return -1;
    }
    /* Without SO_REUSEADDR a restart inside the TIME_WAIT window fails to bind,
       which in a container is every restart. */
    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, (const char*)&on, sizeof(on));

    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons((unsigned short)port);
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    if(bind(fd, (struct sockaddr*)&addr, sizeof(addr)) != 0) {
        close(fd);
        return -1;
    }
    if(listen(fd, backlog) != 0) {
        close(fd);
        return -1;
    }
    cn1BackendPhase(&cn1PhaseListening, "listening");
    return fd;
#endif
}

/* The port actually bound, so a caller may ask for 0 and be told what it got. */
/*
 * A byte[] whose storage is a C buffer this file owns, handed to Java with no
 * copy and never allocated by the collector.
 *
 * This works because of three properties of ParparVM that a moving or precise VM
 * would not give us, all of them already true -- nothing about GC semantics is
 * changed here:
 *
 *   1. `struct JavaArrayPrototype` holds `void* data` as a POINTER, separate from
 *      the header. allocArray happens to point it just past itself, but nothing
 *      requires that, so it can address a buffer the GC never allocated.
 *   2. gcMarkObject validates a pointer against the page/extent tables BEFORE it
 *      dereferences anything, and returns for one that does not resolve. A header
 *      outside every heap page is therefore ignored rather than corrupted.
 *   3. The sweep walks heap pages, so an object that is in none is never freed.
 *
 * The header is registered as an immortal root anyway. That is not needed to keep
 * THIS array alive -- nothing sweeps it -- it is needed so the mark guard accepts
 * the pointer, which is what lets a foreign array hold references that still get
 * traced. A byte[] has no reference children, so for this one it is belt and
 * braces; for the same trick applied to an object with fields it is load bearing.
 * cn1AddImmortalRoot documents the off-heap registrant case explicitly.
 *
 * One per thread, allocated once and reused, so the steady-state allocation rate
 * contributed by the read path is zero rather than small.
 */
static __thread struct JavaArrayPrototype* cn1BackendReadArray = 0;
static __thread char* cn1BackendReadStorage = 0;
static __thread JAVA_INT cn1BackendReadCap = 0;

/*
 * A zero-length array handed back to mean "nothing ready", kept SEPARATE from the
 * read buffer above.
 *
 * The first version of this signalled by setting the read array's own length to
 * zero, which corrupts anything still borrowing it: that header is one object per
 * host thread, and a connection parsing out of it saw buffer.length become 0
 * underneath and died with an ArrayIndexOutOfBoundsException inside serveOne. The
 * signal must not touch the buffer it is a signal about.
 */
static __thread struct JavaArrayPrototype* cn1BackendWouldBlockArray = 0;

/*
 * An off-heap byte[] whose payload follows its header in the SAME block, as every
 * ParparVM array's does: the header records the payload as an offset from itself
 * (CN1_ARRAY_DATA), not as a pointer, so storage cannot live anywhere else.
 */
static struct JavaArrayPrototype* cn1BackendNewOffHeapBytes(JAVA_INT capacity) {
    struct JavaArrayPrototype* a = (struct JavaArrayPrototype*)
            calloc(1, CN1_ARRAY_ALLOC_BYTES(capacity));
    if(a == 0) {
        return 0;
    }
    CN1_OBJ_SET_CLASS(a, &class_array1__JAVA_BYTE);
    CN1_OBJ_SET_MARK(a, -1);
    CN1_OBJ_SET_HEAPPOS(a, -1);
    a->dimensions = 1;
    a->primitiveSize = sizeof(JAVA_ARRAY_BYTE);
    a->length = capacity;
    a->dataOffset = (unsigned short)CN1_ARRAY_PAYLOAD_OFFSET;
    cn1AddImmortalRoot((JAVA_OBJECT)a);
    return a;
}

static struct JavaArrayPrototype* cn1BackendEnsureWouldBlockArray(void) {
    if(cn1BackendWouldBlockArray == 0) {
        cn1BackendWouldBlockArray = cn1BackendNewOffHeapBytes(0);
    }
    return cn1BackendWouldBlockArray;
}

/*
 * The poller's event array, one per thread, grown on demand and reused.
 *
 * This ran as a malloc/free pair on EVERY poller wait. The read path above is
 * pooled precisely "so the steady-state allocation rate contributed by the read
 * path is zero rather than small", and the poller sits on the same loop -- once
 * per scheduling turn, which under virtual threads is about once per request --
 * so it was contributing the allocation the read path had been taught not to.
 *
 * epoll and kqueue never both compile in (#if / #elif below), so one buffer with
 * a byte capacity serves whichever is built, and the entry size is passed in
 * rather than baked in.
 */
static __thread void* cn1BackendEventBuf = 0;
static __thread int cn1BackendEventCap = 0;

static void* cn1BackendEnsureEventBuf(int capacity, size_t entrySize) {
    void* grown;
    if(capacity <= 0) {
        return 0;
    }
    if(cn1BackendEventBuf != 0 && cn1BackendEventCap >= capacity) {
        return cn1BackendEventBuf;
    }
    grown = realloc(cn1BackendEventBuf, entrySize * (size_t)capacity);
    if(grown == 0) {
        return 0;
    }
    cn1BackendEventBuf = grown;
    cn1BackendEventCap = capacity;
    return grown;
}

/* This host's other read buffers: with a request, or back from one and free. See
 * keepThreadBufferImpl. */
struct cn1BackendOtherRead {
    struct JavaArrayPrototype* array;
    JAVA_INT capacity;          /* the array's own length says what was last read */
    int free;
};
static __thread struct cn1BackendOtherRead* cn1BackendOtherReads = 0;
static __thread int cn1BackendOtherReadCount = 0;
static __thread int cn1BackendOtherReadRoom = 0;

static struct JavaArrayPrototype* cn1BackendEnsureReadArray(JAVA_INT capacity) {
    if(capacity <= 0) {
        return 0;
    }
    for(int i = 0 ; cn1BackendReadArray == 0 && i < cn1BackendOtherReadCount ; i++) {
        struct cn1BackendOtherRead* other = &cn1BackendOtherReads[i];
        if(other->free && other->capacity >= capacity) {
            cn1BackendReadArray = other->array;
            cn1BackendReadStorage = (char*)CN1_ARRAY_DATA(other->array);
            cn1BackendReadCap = other->capacity;
            *other = cn1BackendOtherReads[--cn1BackendOtherReadCount];
        }
    }
    if(cn1BackendReadArray != 0 && cn1BackendReadCap >= capacity) {
        return cn1BackendReadArray;
    }
    {
        // A LARGER BUFFER IS A NEW ARRAY. The payload lives inside its header's block,
        // so it cannot be moved under an existing header the way the old separate
        // storage was realloc'd. The previous block is left allocated and rooted: a
        // connection may still be borrowing it, and it now keeps its own bytes rather
        // than seeing the storage change underneath it. At least doubling bounds what
        // that retains to less than the final buffer, and callers ask for one fixed
        // size (HttpServer passes its 8KB scratch length), so in practice it happens
        // once per thread.
        JAVA_INT want = capacity;
        if(cn1BackendReadArray != 0 && want < cn1BackendReadCap * 2) {
            want = cn1BackendReadCap * 2;
        }
        struct JavaArrayPrototype* grown = cn1BackendNewOffHeapBytes(want);
        if(grown == 0) {
            return 0;
        }
        cn1BackendReadArray = grown;
        cn1BackendReadStorage = (char*)CN1_ARRAY_DATA(grown);
        cn1BackendReadCap = want;
    }
    return cn1BackendReadArray;
}

/*
 * Leaves the host's read buffer with the request borrowing it: the next read takes
 * another. For a request that was stopped in the middle of whatever it was doing, which
 * may be a loop over this very array; see Conn.keepBorrowed. Never freed, but handed back
 * when the request is over, so a host has no more of them than requests it was ever in
 * the middle of at once.
 */
JAVA_VOID com_codename1_backend_ServerSocket_keepThreadBufferImpl__(CODENAME_ONE_THREAD_STATE) {
    if(cn1BackendReadArray == 0) {
        return;
    }
    if(cn1BackendOtherReadCount == cn1BackendOtherReadRoom) {
        int room = cn1BackendOtherReadRoom == 0 ? 8 : cn1BackendOtherReadRoom * 2;
        struct cn1BackendOtherRead* grown = (struct cn1BackendOtherRead*)realloc(
                cn1BackendOtherReads, sizeof(*grown) * (size_t)room);
        if(grown != 0) {
            cn1BackendOtherReads = grown;
            cn1BackendOtherReadRoom = room;
        }
    }
    if(cn1BackendOtherReadCount < cn1BackendOtherReadRoom) {
        struct cn1BackendOtherRead* other = &cn1BackendOtherReads[cn1BackendOtherReadCount++];
        other->array = cn1BackendReadArray;
        other->capacity = cn1BackendReadCap;
        other->free = 0;
    }
    /* Out of memory it is only never used again; the request has it either way. */
    cn1BackendReadArray = 0;
    cn1BackendReadStorage = 0;
    cn1BackendReadCap = 0;
}

/* Hands back a buffer keepThreadBufferImpl left with a request, on the same host. */
JAVA_VOID com_codename1_backend_ServerSocket_returnThreadBufferImpl___byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT buffer) {
    for(int i = 0 ; i < cn1BackendOtherReadCount ; i++) {
        if((JAVA_OBJECT)cn1BackendOtherReads[i].array == buffer) {
            cn1BackendOtherReads[i].free = 1;
            return;
        }
    }
}

JAVA_OBJECT com_codename1_backend_ServerSocket_threadReadBufferImpl___int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_INT capacity) {
    struct JavaArrayPrototype* a = cn1BackendEnsureReadArray(capacity);
    if(a == 0) {
        return JAVA_NULL;
    }
    a->length = capacity;
    return (JAVA_OBJECT)a;
}

/*
 * Read straight into this thread's buffer and hand back an array whose length is
 * exactly the byte count, so the parser can scan to array.length as it always has.
 *
 * Setting `length` per read is the whole trick, and it is sound here for a reason
 * worth stating: `length` is an ordinary int in a struct this file allocated and
 * owns, the array is reachable only through the return value for the duration of
 * one callback, and no Java reference points INTO the storage -- only at the
 * header. A VM that packed the length into an object header the collector reads,
 * or that moved objects, could not do this.
 *
 * Returns null at end of stream or on error, which the caller treats as the peer
 * having gone away -- the same contract the copying path has. A ZERO-LENGTH array
 * is the third answer: the descriptor had nothing ready. read() cannot produce it
 * otherwise, since a zero-byte read IS end of stream, so the caller can tell the
 * two apart.
 */
JAVA_OBJECT com_codename1_backend_ServerSocket_readIntoThreadBufferImpl___int_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_INT capacity) {
    struct JavaArrayPrototype* a = cn1BackendEnsureReadArray(capacity);
    ssize_t n;
    int readErrno;
    if(a == 0 || fd < 0) {
        return JAVA_NULL;
    }
    if(cn1VirtualThreadCurrent() != 0) {
        // ON A VIRTUAL THREAD THE READ MUST NOT BE BRACKETED, because the bracket
        // can hand the host to another virtual thread while the bytes are sitting
        // in the shared storage.
        //
        // CN1_RESUME_THREAD waits out a collection that has this thread blocked,
        // and on a virtual thread it waits by YIELDING -- to the other virtual
        // threads multiplexed onto this host. Any of them may call this function,
        // and its read lands in the same __thread storage. So: this read
        // completes, a collection is in progress, the resume yields, another
        // connection's read overwrites the storage, and this one resumes, stamps
        // its own length on the array and returns ANOTHER CONNECTION'S REQUEST
        // as its own. That request is then answered twice -- once to its own
        // client and once, with whatever it carried, to this one -- and this
        // connection's real request is never answered at all. advance() cannot
        // catch it: it sees to a buffer the connection is borrowing, and this
        // one has not taken the borrow yet. Measured with a stress client: about
        // one request in 300k under virtual threads, zero with the zero-copy read
        // switched off; CI saw it as a pipelined request answered 400 "duplicate
        // Host header", the bytes of some other client's head.
        //
        // Leaving the thread active is what the bracket exists to avoid, and it
        // is fine here because this read cannot wait: descriptors are
        // non-blocking in virtual-thread mode, and MSG_DONTWAIT makes that true
        // of this call whatever the descriptor's flags say, so a collection
        // waits for one syscall that returns at once -- the same as any other
        // short native call. Nothing between the read and the return can yield.
        do {
#ifdef MSG_DONTWAIT
            n = recv(fd, cn1BackendReadStorage, (size_t)capacity, MSG_DONTWAIT);
#else
            n = read(fd, cn1BackendReadStorage, (size_t)capacity);
#endif
        } while(n < 0 && errno == EINTR);
        readErrno = errno;
    } else {
        // YIELD around the blocking read, exactly as readImpl does. Without it the
        // thread stays marked active while it sits in the kernel, so the collector
        // has to wait for every worker that is parked on a socket before it can
        // stop the world. Omitting it cost HALF the throughput -- 147k against
        // 288k req/s -- and it is a liveness bug before it is a performance one: a
        // quiet connection would hold the collector for as long as the client
        // stayed silent. Safe off a virtual thread: the resume below then waits
        // with usleep, so nothing else runs on this OS thread to touch the storage.
        CN1_YIELD_THREAD;
        do {
            n = read(fd, cn1BackendReadStorage, (size_t)capacity);
        } while(n < 0 && errno == EINTR);
        readErrno = errno;
        CN1_RESUME_THREAD;
    }
    if(n < 0 && (readErrno == EAGAIN || readErrno == EWOULDBLOCK)) {
        // NOT end of stream. serveOne leaves plaintext descriptors non-blocking in
        // virtual-thread mode, so a request whose bytes have not landed yet -- the
        // headers in one packet and the first chunk in the next -- lands here, and
        // reporting null dropped a perfectly good upload as though the peer had
        // hung up.
        //
        // Answered rather than parked. readImpl parks on EAGAIN, but it reads into
        // the CALLER'S array; this reads into a buffer that is __thread, so it is
        // shared by every virtual thread multiplexed onto this host. Parking here
        // hands the host to one of them, and its read would overwrite the storage
        // this one is about to return -- trading a dropped upload for one request's
        // bytes appearing inside another's. The caller falls back to the copying
        // path instead, which parks correctly and owns its buffer.
        struct JavaArrayPrototype* pending = cn1BackendEnsureWouldBlockArray();
        return pending == 0 ? JAVA_NULL : (JAVA_OBJECT)pending;
    }
    if(n <= 0) {
        return JAVA_NULL;
    }
    cn1BackendPhase(&cn1PhaseRead, "firstRead");
    a->length = (int)n;
    return (JAVA_OBJECT)a;
}

JAVA_INT com_codename1_backend_ServerSocket_boundPortImpl___int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifdef _WIN32
    (void)fd;
    return -1;
#else
    /* sockaddr_storage, because the bind above may have chosen IPv6 and the port
       does not sit at the same offset in the two families -- reading a v6 socket
       through sockaddr_in reports a number that was never the port. */
    struct sockaddr_storage addr;
    socklen_t len = sizeof(addr);
    if(fd < 0 || getsockname(fd, (struct sockaddr*)&addr, &len) != 0) {
        return -1;
    }
    if(addr.ss_family == AF_INET6) {
        return (JAVA_INT)ntohs(((struct sockaddr_in6*)&addr)->sin6_port);
    }
    return (JAVA_INT)ntohs(((struct sockaddr_in*)&addr)->sin_port);
#endif
}

/*
 * The address of a connection's other end, as its raw bytes: 4 for IPv4, 16 for
 * IPv6. Null when the descriptor is not a connected internet socket.
 *
 * Asked of the descriptor when somebody wants to know, rather than captured at
 * accept: most requests are never asked where they came from, and accept is the
 * one call every connection pays for. Bytes rather than text, so the two
 * runtimes cannot come to spell one address two ways -- the Java side formats.
 */
JAVA_OBJECT com_codename1_backend_ServerSocket_peerAddressImpl___int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifdef _WIN32
    (void)fd;
    return JAVA_NULL;
#else
    struct sockaddr_storage addr;
    socklen_t len = sizeof(addr);
    const void* bytes;
    int count;
    JAVA_OBJECT out;
    if(fd < 0 || getpeername(fd, (struct sockaddr*)&addr, &len) != 0) {
        return JAVA_NULL;
    }
    if(addr.ss_family == AF_INET) {
        bytes = &((struct sockaddr_in*)&addr)->sin_addr;
        count = 4;
    } else if(addr.ss_family == AF_INET6) {
        bytes = &((struct sockaddr_in6*)&addr)->sin6_addr;
        count = 16;
    } else {
        return JAVA_NULL;
    }
    out = allocArray(threadStateData, count, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    memcpy((JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA((JAVA_ARRAY)out), bytes, (size_t)count);
    return out;
#endif
}

/* -1 means "nothing waiting" (EAGAIN) as well as a real error; the caller is a
   poller that will be told again if there is more. */
JAVA_INT com_codename1_backend_ServerSocket_acceptImpl___int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT serverFd) {
#ifdef _WIN32
    (void)serverFd;
    return -1;
#else
    int fd;
    if(serverFd < 0) {
        return -1;
    }
    CN1_YIELD_THREAD;
    fd = accept(serverFd, NULL, NULL);
    CN1_RESUME_THREAD;
    if(fd < 0) {
        return -1;
    }
    cn1BackendPhase(&cn1PhaseAccepted, "firstAccept");
    /* Nagle batches small writes, which on a request/response protocol means the
       response header waits for the body. Off. */
    {
        int on = 1;
        setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, (const char*)&on, sizeof(on));
    }
    return fd;
#endif
}

JAVA_INT com_codename1_backend_ServerSocket_setBlockingImpl___int_boolean_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_BOOLEAN blocking) {
#ifdef _WIN32
    (void)fd; (void)blocking;
    return -1;
#else
    int flags;
    if(fd < 0) {
        return -1;
    }
    flags = fcntl(fd, F_GETFL, 0);
    if(flags < 0) {
        return -1;
    }
    flags = blocking ? (flags & ~O_NONBLOCK) : (flags | O_NONBLOCK);
    return fcntl(fd, F_SETFL, flags) == 0 ? 0 : -1;
#endif
}

/*
 * A receive and send deadline for one descriptor, in milliseconds.
 *
 * This is what stops a connection that opens and then says nothing from holding a
 * worker forever. The worker pool is bounded on purpose, so without a deadline a
 * handful of silent connections is a complete denial of service -- open as many as
 * there are workers and the server stops answering anyone.
 */
/*
 * Wait for the socket to become readable, for at most timeoutMillis.
 *
 * ONE syscall, and it changes no socket state -- which is the whole point. The
 * caller uses this between requests on a keep-alive connection, and the obvious
 * alternatives both cost more: SO_RCVTIMEO has to be set and restored around
 * every wait (two setsockopt each way, measured at 4 per request), and switching
 * the descriptor to non-blocking costs an fcntl pair. poll leaves the descriptor
 * exactly as it was, so the deadline that governs a real request read is never
 * disturbed.
 *
 * Returns 1 readable, 0 timed out, -1 error. EINTR retries rather than reporting
 * a timeout: the collector signals threads, and a signal is not a quiet client.
 */
JAVA_INT com_codename1_backend_ServerSocket_awaitReadableImpl___int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_INT timeoutMillis) {
#ifdef _WIN32
    (void)fd; (void)timeoutMillis;
    return -1;
#else
    struct pollfd p;
    int rc;
    if(fd < 0) {
        return -1;
    }
    p.fd = fd;
    p.events = POLLIN;
    // On a virtual thread, ask once without blocking; if nothing is there, park
    // rather than hold the host thread for the timeout. The scheduler only
    // resumes a parked virtual thread once the poller reports its descriptor
    // ready, so coming back IS the readiness answer.
    if(cn1BackendCanPark()) {
        // -2 is parkUntilReadable: the caller's last read came back short or
        // would have blocked, so a probe could only say "not yet". Anything else
        // asks once without blocking, so a caller that does not know gets its
        // answer for one cheap syscall instead of a park and a resume.
        //
        // The HTTP keep-alive loop no longer comes through here per request. It
        // used to probe before EVERY read, one ppoll per request that neither
        // Rust's nor Go's server makes, because the zero-copy read could not park
        // when nothing had arrived. That read now parks through the -2 path, and
        // only after a short read -- tokio's rule: a read that did not fill the
        // buffer drained the socket, so wait for the poller rather than read
        // again to learn EAGAIN. Measured under a profiler, two pinned cores, 32
        // connections: 87,551 requests/s with the probe, 162,875 reading first
        // (still one EAGAIN recv and one ppoll per request), 175,295 parking
        // after a short read -- one recvfrom and one sendto per request, the
        // same two syscalls axum makes, which measured 181,815 in that run.
        if(timeoutMillis != -2) {
            p.revents = 0;
            rc = poll(&p, 1, 0);
            if(rc > 0) {
                return 1;
            }
            if(rc < 0 && errno != EINTR) {
                return -1;
            }
            if(timeoutMillis == 0) {
                return 0;               // a pure probe: no data, do not park
            }
        }
        // YIELD around the park, and this is not optional bookkeeping.
        //
        // A parked virtual thread is not running and never will be until somebody
        // resumes it, so leaving it marked ACTIVE tells the collector to wait for
        // it to reach a safepoint that it cannot reach. This is the keep-alive
        // wait, so in this mode every idle connection is parked here: the first
        // burst of traffic works, and the moment the connections go quiet the
        // collector stops being able to finish a cycle and every mutator ends up
        // in the pacing park behind it. Observed exactly that -- 204712 requests
        // served, then nothing, with no thread in epoll_pwait, five in futex,
        // five in nanosleep, and the process at 7% CPU.
        CN1_YIELD_THREAD;
        // SAID, not assumed. The reason is sticky: a collector-backpressure yield
        // leaves it RUNNABLE, and the host's reset before resume runs where no
        // virtual thread is current and so changes nothing. Left unsaid, this
        // park was reported runnable after any such yield, and the host spun
        // resuming a connection with no bytes to read.
        cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_IO);
        cn1VirtualThreadYield();
        CN1_RESUME_THREAD;
        return 1;
    }
    for(;;) {
        int pollErrno;
        p.revents = 0;
        CN1_YIELD_THREAD;
        rc = cn1BackendPoll(&p, 1, timeoutMillis);
        /* CAPTURED HERE, before CN1_RESUME_THREAD. The resume is a GC safepoint: it
           can park this thread on a timed condition wait, and that leaves errno set
           to ETIMEDOUT. Reading errno after it therefore reported the WAIT's outcome
           rather than the poll's, so an ordinary EINTR from the collector's stop
           signal was misread as a fatal poll error and a healthy keep-alive
           connection was closed -- which the client sees as a reset, because there
           is already a pipelined request sitting unread in the receive buffer.
           Rare, load dependent, and it took several connections down at once because
           one collector pause signals every worker. */
        pollErrno = errno;
        CN1_RESUME_THREAD;
        if(rc >= 0) {
            break;
        }
        if(pollErrno != EINTR) {
            return -1;
        }
    }
    return rc > 0 ? 1 : 0;
#endif
}

JAVA_INT com_codename1_backend_ServerSocket_setTimeoutImpl___int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_INT millis) {
#ifdef _WIN32
    (void)fd; (void)millis;
    return -1;
#else
    struct timeval tv;
    if(fd < 0) {
        return -1;
    }
    tv.tv_sec = millis / 1000;
    tv.tv_usec = (millis % 1000) * 1000;
    if(setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, (const char*)&tv, sizeof(tv)) != 0) {
        return -1;
    }
    /* A send deadline too: a peer that stops reading would otherwise block a
       worker in send() just as effectively as one that stops writing. */
    return setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, (const char*)&tv, sizeof(tv)) == 0 ? 0 : -1;
#endif
}

/* Blocking read while a worker owns the connection. -1 is end of stream, -2 an
   error; the fd is set blocking before a worker gets it, so there is no EAGAIN. */
JAVA_INT com_codename1_backend_ServerSocket_readImpl___int_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
#ifdef _WIN32
    (void)fd; (void)buffer; (void)offset; (void)length;
    return -2;
#else
    JAVA_ARRAY_BYTE* data;
    long n;
    int readErrno;
    if(fd < 0 || buffer == JAVA_NULL) {
        return -2;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    for(;;) {
        n = (long)recv(fd, (char*)&data[offset], (size_t)length, 0);
        if(n >= 0 || (errno != EINTR && errno != EAGAIN && errno != EWOULDBLOCK)) {
            break;
        }
        if(errno == EINTR) {
            continue;
        }
        // EAGAIN on a VIRTUAL thread is not an error and not a deadline: it means
        // the bytes have not arrived. Park, and the scheduler resumes this virtual
        // thread when the poller says the descriptor is readable -- the host thread
        // goes and runs somebody else in the meantime, which is the entire point.
        //
        // On a platform thread there is no one to hand the host to, so the old
        // answer stands: report the deadline and let the caller decide.
        if(!cn1BackendCanPark()) {
            break;
        }
        // The array may MOVE while we are parked -- a collection can run, and the
        // buffer is an ordinary Java object -- so re-read the data pointer after
        // every resume rather than trusting the one taken before the park.
        // Classified explicitly, for the reason given at the keep-alive park.
        cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_IO);
        cn1VirtualThreadYield();
        data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    }
    /* Captured before CN1_RESUME_THREAD for the same reason as the poll loop above:
       the resume is a GC safepoint and can park this thread on a timed wait, which
       overwrites errno. Reading it afterwards classified an ordinary deadline as a
       fault (-2 instead of -3), and could equally hide a real error behind -3. */
    readErrno = errno;
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    if(n == 0) {
        return -1;
    }
    if(n < 0) {
        /* -3 is the deadline expiring, which is an ordinary event a server sheds
           rather than a fault worth logging as one. */
        return (readErrno == EAGAIN || readErrno == EWOULDBLOCK) ? -3 : -2;
    }
    cn1BackendPhase(&cn1PhaseRead, "firstRead");
    return (JAVA_INT)n;
#endif
}

/*
 * Waits for a descriptor to become writable, bounded by its own send deadline.
 *
 * Needed because serveOne leaves plaintext descriptors NON-BLOCKING in
 * virtual-thread mode, so send() answers EAGAIN as soon as the client's receive
 * window fills. Both write paths treated that as a permanent failure and dropped
 * the connection, which truncates any response a client reads slowly -- while a
 * blocking descriptor, which is what they were written against, simply waited.
 *
 * Waiting here rather than parking the virtual thread: a park is resumed by the
 * poller, and a connection descriptor is registered for READ only, so a thread
 * parked on writability would never be woken. Yielding as RUNNABLE instead would
 * spin, and a running thread has no idle deadline to expire it. SO_SNDTIMEO is
 * already set per connection, so this bounds the wait the same way a blocking
 * send would have.
 *
 * Returns 1 when writable, 0 on timeout, -1 on error.
 */
static int cn1AwaitWritable(int fd) {
    struct pollfd waiting;
    struct timeval tv;
    socklen_t len = (socklen_t)sizeof(tv);
    int timeout = -1;
    int rc;
    if(getsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, (char*)&tv, &len) == 0) {
        long millis = (long)tv.tv_sec * 1000L + (long)(tv.tv_usec / 1000);
        if(millis > 0) {
            timeout = (int)millis;
        }
    }
    waiting.fd = fd;
    waiting.events = POLLOUT;
    waiting.revents = 0;
    do {
        rc = cn1BackendPoll(&waiting, 1, timeout);
    } while(rc < 0 && errno == EINTR);
    if(rc < 0) {
        return -1;
    }
    return rc == 0 ? 0 : 1;
}

JAVA_INT com_codename1_backend_ServerSocket_writeImpl___int_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
#ifdef _WIN32
    (void)fd; (void)buffer; (void)offset; (void)length;
    return -1;
#else
    JAVA_ARRAY_BYTE* data;
    JAVA_INT written = 0;
    if(fd < 0 || buffer == JAVA_NULL) {
        return -1;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    while(written < length) {
        /* MSG_NOSIGNAL where it exists, so this write cannot raise SIGPIPE even if
           the disposition were somehow restored. It is 0 on platforms without it --
           macOS among them -- where the SIG_IGN set at bind is what covers this. */
        long n = (long)send(fd, (const char*)&data[offset + written],
                            (size_t)(length - written), CN1_SEND_FLAGS);
        if(n < 0 && errno == EINTR) {
            continue;
        }
        if(n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            /* Backpressure, not failure: the client has not drained its window
               yet. Returning -1 here dropped the connection and truncated the
               response the moment a client read slower than the server wrote. */
            int ready = cn1AwaitWritable(fd);
            if(ready > 0) {
                continue;
            }
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return ready == 0 ? -3 : -1;    /* -3 is the deadline, as on the read side */
        }
        if(n <= 0) {
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return -1;
        }
        written += (JAVA_INT)n;
    }
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    cn1BackendPhase(&cn1PhaseWritten, "firstWrite");
    return written;
#endif
}

/* Writes what the kernel takes right now and returns the count -- 0 when the
   send buffer is full -- or -1 on error. Never waits: a pool-mode response to a
   slow reader parks the rest in the reactor (write readiness) instead of holding
   a worker in cn1AwaitWritable for the whole transfer. */
JAVA_INT com_codename1_backend_ServerSocket_writeNowImpl___int_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
#ifdef _WIN32
    (void)fd; (void)buffer; (void)offset; (void)length;
    return -1;
#else
    JAVA_ARRAY_BYTE* data;
    JAVA_INT written = 0;
    if(fd < 0 || buffer == JAVA_NULL) {
        return -1;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    while(written < length) {
        long n = (long)send(fd, (const char*)&data[offset + written],
                            (size_t)(length - written), CN1_SEND_FLAGS | MSG_DONTWAIT);
        if(n < 0 && errno == EINTR) {
            continue;
        }
        if(n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            break;
        }
        if(n <= 0) {
            return -1;
        }
        written += (JAVA_INT)n;
    }
    if(written > 0) {
        cn1BackendPhase(&cn1PhaseWritten, "firstWrite");
    }
    return written;
#endif
}

JAVA_VOID com_codename1_backend_ServerSocket_closeFdImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifndef _WIN32
    if(fd >= 0) {
        close(fd);
    }
#else
    (void)fd;
#endif
}

/*
 * Breaks a connection in both directions without freeing the descriptor number.
 *
 * The websocket teardown path needs this: a thread parked in writeImpl below is
 * inside cn1AwaitWritable waiting for POLLOUT, bounded by SO_SNDTIMEO -- fifteen
 * seconds by default. A close would hand that number to the next accept while the
 * parked writer still holds it. shutdown(2) makes POLLOUT ready at once and the
 * pending send fails with EPIPE, so the writer leaves and the close is safe.
 *
 * Return value ignored deliberately: ENOTCONN means the peer already went, which
 * is the state the caller was asking for.
 */
/*
 * The receive deadline alone, leaving SO_SNDTIMEO untouched.
 *
 * setTimeoutImpl above sets both on purpose. A websocket needs them apart: its
 * read allowance is minutes or unlimited because it is idle by design, while a
 * send to a peer that stopped reading must still time out or a broadcast thread
 * blocks for ever.
 */
JAVA_INT com_codename1_backend_ServerSocket_setReceiveTimeoutImpl___int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_INT millis) {
#ifdef _WIN32
    (void)fd; (void)millis;
    return -1;
#else
    struct timeval tv;
    if(fd < 0) {
        return -1;
    }
    tv.tv_sec = millis / 1000;
    tv.tv_usec = (millis % 1000) * 1000;
    return setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, (const char*)&tv, sizeof(tv)) == 0 ? 0 : -1;
#endif
}

JAVA_VOID com_codename1_backend_ServerSocket_shutdownImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifndef _WIN32
    if(fd >= 0) {
        shutdown(fd, SHUT_RDWR);
    }
#else
    (void)fd;
#endif
}

/* The sending half alone: what still arrives is accepted rather than answered with a
 * reset, which would take the answer just written with it. */
JAVA_VOID com_codename1_backend_ServerSocket_shutdownOutputImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifndef _WIN32
    if(fd >= 0) {
        shutdown(fd, SHUT_WR);
    }
#else
    (void)fd;
#endif
}

/* ------------------------------------------------------------------ */
/* Reactor                                                            */
/* ------------------------------------------------------------------ */

JAVA_INT com_codename1_backend_Reactor_createImpl___R_int(CODENAME_ONE_THREAD_STATE) {
#if defined(CN1_HAVE_EPOLL)
    return epoll_create1(0);
#elif defined(CN1_HAVE_KQUEUE)
    return kqueue();
#else
    return -1;
#endif
}

JAVA_INT com_codename1_backend_Reactor_registerImpl___int_int_int_boolean_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT poller, JAVA_INT fd, JAVA_INT events, JAVA_BOOLEAN modify) {
#if defined(CN1_HAVE_EPOLL)
    struct epoll_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.data.fd = fd;
    if(events & CN1_EVENT_READ) {
        ev.events |= EPOLLIN;
    }
    if(events & CN1_EVENT_WRITE) {
        ev.events |= EPOLLOUT;
    }
    if(events & CN1_EVENT_ONESHOT) {
        // EPOLLONESHOT is what makes it safe for the WORKERS to poll the same
        // epoll set directly instead of a reactor thread dispatching to them.
        // After an event is delivered the kernel disarms the fd, so exactly one
        // waiter can ever receive it and the "two workers on one connection"
        // hazard that forces the reactor path to EPOLL_CTL_DEL before handing
        // over cannot arise. Re-arming afterwards is one EPOLL_CTL_MOD, against
        // the DEL + ADD that path pays, and it costs no cross-thread wake.
        ev.events |= EPOLLONESHOT;
    }
    /*
     * ADD and MOD both mean "this descriptor should now be watched for these
     * events", and which one is correct depends on whether the kernel already
     * holds it -- which the caller tracks in a flag of its own, per host, from
     * several threads. Getting that wrong is not a wrong flag: epoll answers
     * EEXIST for an ADD it already has and ENOENT for a MOD it does not, the
     * caller sees an IOException, and it drops a connection it has already read
     * a request from WITHOUT writing a response. That is an empty reply to a
     * valid request, and it is what BackendHttpIntegrationTest kept catching
     * intermittently on Linux.
     *
     * Only on Linux, and that is the tell. The kqueue branch below has always
     * been idempotent -- EV_ADD on a knote that exists updates it rather than
     * refusing -- so the same mistaken flag costs nothing on macOS and the
     * development loop never saw any of this. The asymmetry was the bug: the
     * caller's flag is an optimisation, saving a syscall on the common path, and
     * only epoll was treating it as a precondition.
     *
     * So each falls back to the other, and both platforms now mean the same
     * thing by this call. The flag still keeps the fast path fast; it just no
     * longer decides correctness.
     */
    if(epoll_ctl(poller, modify ? EPOLL_CTL_MOD : EPOLL_CTL_ADD, fd, &ev) == 0) {
        return 0;
    }
    if(!modify && errno == EEXIST) {
        if(epoll_ctl(poller, EPOLL_CTL_MOD, fd, &ev) == 0) {
            return 0;
        }
    } else if(modify && errno == ENOENT) {
        if(epoll_ctl(poller, EPOLL_CTL_ADD, fd, &ev) == 0) {
            return 0;
        }
    }
    /* -errno rather than -1: what is left is a real failure, and EBADF (closed
       under us) and EPERM (not pollable) ask for different answers from a reader
       of the log. A bare -1 could not tell them apart, and a CI failure saying
       only "could not watch fd 20" cost a round to classify. */
    return errno > 0 ? -errno : -1;
#elif defined(CN1_HAVE_KQUEUE)
    struct kevent ev[2];
    int n = 0;
    if(modify) {
        /*
         * EV_DISPATCH IS LATCHED AT CREATION on this kernel, which is what the
         * line here used to assume away: "kevent's ADD is idempotent, so a modify
         * is the same call". Re-adding an existing knote updates its parameters
         * and re-enables it, but it neither sets nor clears EV_DISPATCH -- so a
         * modify() that changed the one-shot bit silently did nothing, in both
         * directions. Measured: a descriptor added ONESHOT and modified to level
         * still fired once and stopped, and one added level and modified to
         * ONESHOT kept firing. epoll has no such problem, because EPOLL_CTL_MOD
         * replaces the whole event mask, EPOLLONESHOT included -- so this was the
         * kqueue arm alone disagreeing with the other two about a documented call.
         *
         * Deleting first makes the EV_ADD below create the filter afresh with the
         * flags actually asked for. A filter that is not there answers ENOENT,
         * which is not an error here, and each delete goes in its own call
         * because a failing change stops kevent() from applying the rest of a
         * batch. Nothing can be missed in the gap: an EV_ADD reports current
         * readiness, so a socket that is still readable or writable is reported
         * again the moment it is re-added.
         */
        // BOTH FILTERS, not the ones the new set happens to name. A modify
        // REPLACES a descriptor's interest -- that is what EPOLL_CTL_MOD does with
        // its mask, and what interestOps() does on a Selector -- so dropping only
        // the filters being re-added left the previous ones in place: changing
        // READ to WRITE kept EVFILT_READ armed, and await() went on reporting the
        // descriptor readable for an interest the caller had explicitly replaced.
        // On a kqueue several hosts wait on, that hands the connection to a host
        // that was never told to expect it.
        struct kevent drop;
        EV_SET(&drop, fd, EVFILT_READ, EV_DELETE, 0, 0, NULL);
        kevent(poller, &drop, 1, NULL, 0, NULL);
        EV_SET(&drop, fd, EVFILT_WRITE, EV_DELETE, 0, 0, NULL);
        kevent(poller, &drop, 1, NULL, 0, NULL);
    }
    if(events & CN1_EVENT_READ) {
        // EV_DISPATCH is kqueue's EPOLLONESHOT: deliver once, then disable the
        // filter until it is re-enabled. EV_ENABLE on the re-arm turns it back on.
        EV_SET(&ev[n++], fd, EVFILT_READ,
               EV_ADD | EV_ENABLE | ((events & CN1_EVENT_ONESHOT) ? EV_DISPATCH : 0),
               0, 0, NULL);
    }
    if(events & CN1_EVENT_WRITE) {
        // AND THE SAME FOR WRITE. Without EV_DISPATCH this filter stays armed, so
        // a descriptor registered WRITE | ONESHOT is reported writable again and
        // again with no modify() in between -- and on a kqueue several hosts wait
        // on, to more than one of them at once. That is the ownership the
        // one-shot contract exists to give: exactly one waiter holds a connection
        // until it re-arms. epoll gets this from EPOLLONESHOT above; kqueue needs
        // it said.
        EV_SET(&ev[n++], fd, EVFILT_WRITE,
               EV_ADD | EV_ENABLE | ((events & CN1_EVENT_ONESHOT) ? EV_DISPATCH : 0),
               0, 0, NULL);
    }
    if(n == 0) {
        return 0;
    }
    return kevent(poller, ev, n, NULL, 0, NULL) < 0 ? -1 : 0;
#else
    (void)poller; (void)fd; (void)events; (void)modify;
    return -1;
#endif
}

JAVA_INT com_codename1_backend_Reactor_unregisterImpl___int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT poller, JAVA_INT fd) {
#if defined(CN1_HAVE_EPOLL)
    return epoll_ctl(poller, EPOLL_CTL_DEL, fd, NULL) == 0 ? 0 : -1;
#elif defined(CN1_HAVE_KQUEUE)
    /* ONE CALL EACH, because a batch stops at its first failure. An absent
       filter answers ENOENT -- which is fine in itself, and the comment here used
       to say so and leave it there -- but with no eventlist to report per-change
       errors into, kevent() returns at that point and does not apply what
       follows. A descriptor registered for WRITE alone therefore kept its write
       filter: the read delete failed first, the write delete was never reached,
       and remove() reported success while await() went on returning a descriptor
       its caller believes is gone. The modify path above splits its deletes for
       exactly this reason; this one did not. */
    struct kevent drop;
    EV_SET(&drop, fd, EVFILT_READ, EV_DELETE, 0, 0, NULL);
    kevent(poller, &drop, 1, NULL, 0, NULL);
    EV_SET(&drop, fd, EVFILT_WRITE, EV_DELETE, 0, 0, NULL);
    kevent(poller, &drop, 1, NULL, 0, NULL);
    return 0;
#else
    (void)poller; (void)fd;
    return -1;
#endif
}

/*
 * Fills readyFds with the descriptors that became ready and returns how many.
 * Bracketed with CN1_YIELD_THREAD because this blocks for as long as the server
 * is idle, which is most of its life -- without it the collector could not mark
 * past the reactor thread.
 */
/*
 * A pipe a host thread polls alongside its connections, so another thread can
 * wake it: a background task handed to a virtual-thread host would otherwise
 * wait out the host's poll timeout before it ran. Both ends non-blocking --
 * a full pipe already means the host will wake, so a write that would block is
 * simply dropped -- and close-on-exec.
 */
JAVA_INT com_codename1_backend_Reactor_createWakePipeImpl___int_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT out) {
#ifdef _WIN32
    (void)out;
    return -1;
#else
    int fds[2];
    int i;
    JAVA_ARRAY arr;
    if(out == JAVA_NULL || ((JAVA_ARRAY)out)->length < 2) {
        return -1;
    }
    if(pipe(fds) != 0) {
        return -1;
    }
    for(i = 0 ; i < 2 ; i++) {
        int flags = fcntl(fds[i], F_GETFL, 0);
        fcntl(fds[i], F_SETFL, flags | O_NONBLOCK);
        fcntl(fds[i], F_SETFD, FD_CLOEXEC);
    }
    arr = (JAVA_ARRAY)out;
    ((JAVA_ARRAY_INT*)CN1_ARRAY_DATA(arr))[0] = fds[0];
    ((JAVA_ARRAY_INT*)CN1_ARRAY_DATA(arr))[1] = fds[1];
    return 0;
#endif
}

/* One byte down the pipe; EAGAIN means it is full, which is as awake as it gets. */
JAVA_VOID com_codename1_backend_Reactor_wakeImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifndef _WIN32
    char b = 1;
    ssize_t n;
    do {
        n = write(fd, &b, 1);
    } while(n < 0 && errno == EINTR);
#else
    (void)fd;
#endif
}

/* Empties the pipe after a wake-up, so the next poll does not report it again. */
JAVA_VOID com_codename1_backend_Reactor_drainWakeImpl___int(CODENAME_ONE_THREAD_STATE, JAVA_INT fd) {
#ifndef _WIN32
    char buffer[64];
    ssize_t n;
    do {
        n = read(fd, buffer, sizeof(buffer));
    } while(n > 0 || (n < 0 && errno == EINTR));
#else
    (void)fd;
#endif
}

JAVA_INT com_codename1_backend_Reactor_waitImpl___int_int_1ARRAY_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_INT poller, JAVA_OBJECT readyFds, JAVA_INT timeoutMillis) {
    JAVA_ARRAY arr;
    JAVA_ARRAY_INT* out;
    int capacity;
    int count = 0;
    if(readyFds == JAVA_NULL) {
        return -1;
    }
    arr = (JAVA_ARRAY)readyFds;
    out = (JAVA_ARRAY_INT*)CN1_ARRAY_DATA(arr);
    capacity = arr->length;
#if defined(CN1_HAVE_EPOLL)
    {
        struct epoll_event* events = (struct epoll_event*)cn1BackendEnsureEventBuf(
                capacity, sizeof(struct epoll_event));
        int n, i;
        if(events == NULL) {
            return -1;
        }
        CN1_YIELD_THREAD;
        n = 0;
        /*
         * While busy, poll without blocking for up to CN1_REACTOR_SPIN_NS before
         * sleeping. A worker that drains its ready set a few microseconds before
         * the client's next request lands would otherwise block, and on a small
         * (2 vCPU) server the halt and wake-up of that sleep sits on the path of
         * every request. It is a cost that grows as the code gets FASTER: making
         * the generated code ~8% cheaper took the worker from ~23k to ~72k
         * sleeps in 6 s on the backend gate's runner (Neoverse-N2) and cost 4%
         * of throughput, 0.957 of the Rust server against the gate's 0.97.
         * Interleaved there, a 20 us spin measured 1.00 of Rust and master
         * 0.998; 100 us measured 0.989. The bound is TIME, not a count of
         * polls, so it does not shrink again as the code speeds up.
         *
         * Only after a wait that found work (cn1ReactorBusy), and never for a
         * zero timeout: an idle server blocks at once instead of spinning on
         * every timer tick. Measured cost at 2000 req/s over 4 connections:
         * 0.6 CPU s per 10 s against 0.3 without. One yield window covers the
         * spin and the blocking wait. kqueue keeps the plain wait: no
         * measurement says it needs this.
         */
        if(timeoutMillis != 0 && cn1ReactorBusy) {
            struct timespec t0, t1;
            clock_gettime(CLOCK_MONOTONIC, &t0);
            for(;;) {
                n = epoll_wait(poller, events, capacity, 0);
                if(n != 0) {
                    break;
                }
                clock_gettime(CLOCK_MONOTONIC, &t1);
                if((t1.tv_sec - t0.tv_sec) * 1000000000L + (t1.tv_nsec - t0.tv_nsec) >= CN1_REACTOR_SPIN_NS) {
                    break;
                }
            }
        }
        if(n <= 0) {
            do {
                n = epoll_wait(poller, events, capacity, timeoutMillis);
            } while(n < 0 && errno == EINTR);
        }
        CN1_RESUME_THREAD;
        if(timeoutMillis != 0) {
            cn1ReactorBusy = n > 0;
        }
        for(i = 0 ; i < n && count < capacity ; i++) {
            out[count++] = events[i].data.fd;
        }
        return n < 0 ? -1 : count;
    }
#elif defined(CN1_HAVE_KQUEUE)
    {
        struct kevent* events = (struct kevent*)cn1BackendEnsureEventBuf(
                capacity, sizeof(struct kevent));
        struct timespec ts;
        struct timespec* tsp = NULL;
        int n, i;
        if(events == NULL) {
            return -1;
        }
        if(timeoutMillis >= 0) {
            ts.tv_sec = timeoutMillis / 1000;
            ts.tv_nsec = (long)(timeoutMillis % 1000) * 1000000L;
            tsp = &ts;
        }
        CN1_YIELD_THREAD;
        do {
            n = kevent(poller, NULL, 0, events, capacity, tsp);
        } while(n < 0 && errno == EINTR);
        CN1_RESUME_THREAD;
        for(i = 0 ; i < n && count < capacity ; i++) {
            /* ONE DESCRIPTOR, ONE SLOT. kqueue registers a filter at a time and
               reports one event per FILTER, so a descriptor watched for READ and
               WRITE that becomes both at once arrives here twice -- while epoll
               reports it once, with a combined mask, and so does a Selector key.
               Copied straight out, that is the same connection handed to two
               workers, each believing it owns it. And in an array with one slot
               the second event is simply left in the kqueue, so the descriptor
               comes back on the next wait with no modify() in between, which is
               exactly what a ONESHOT registration promises cannot happen.
               The scan is over what this call has already written, which is at
               most the capacity the caller asked for. */
            JAVA_INT fd = (JAVA_INT)events[i].ident;
            int seen = 0, j;
            for(j = 0 ; j < count ; j++) {
                if(out[j] == fd) {
                    seen = 1;
                    break;
                }
            }
            if(!seen) {
                out[count++] = fd;
            }
        }
        return n < 0 ? -1 : count;
    }
#else
    (void)poller; (void)timeoutMillis;
    return -1;
#endif
}

/* ===================== VIRTUAL THREADS FOR CONNECTIONS =====================
 *
 * One virtual thread per connection, which is the shape Go gets from a goroutine
 * per connection and the shape a bounded pool of OS threads cannot reach. The
 * measured reason: handing a request between OS threads costs 21181ns here and
 * switching a virtual thread costs 2.6ns.
 *
 * The scheduler is deliberately tiny, because the interesting part is done by
 * the parking above. A host thread polls, resumes the virtual thread belonging
 * to whichever descriptor is ready, and gets control back when that virtual
 * thread either finishes the connection or parks waiting for more bytes. It
 * never needs to know WHICH of those happened for any reason other than deciding
 * whether to re-arm the descriptor.
 */

/* The Java entry point a connection's virtual thread runs. Referencing the
 * symbol here is also what keeps it alive: the dead-code pass treats a method
 * named in native sources as used, and nothing in Java calls this one. */
extern JAVA_VOID com_codename1_backend_HttpServer_serveVirtual___int_int(CODENAME_ONE_THREAD_STATE, JAVA_INT host, JAVA_INT fd);
/* The number of the calling host in the process, or -1. */
static JAVA_INT cn1VtHostNumber(void);

#ifdef CN1_VIRTUAL_THREADS
/*
 * Object.wait's nap on a virtual thread (see cn1VirtualThreadNapHook): the same
 * HttpServer.napUntil that BlockingWait and the connection pool nap through, so
 * every nap goes through one scheduler table, behind napUntilQuietly so nothing
 * can throw while the wait's monitor is released. Installed at load: a virtual thread
 * only ever exists on a host this server runs, so the hook is only reached there.
 */
extern JAVA_VOID com_codename1_backend_HttpServer_napUntilQuietly___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG untilMillis);

static void cn1BackendWaitNap(void* threadState, long long untilMillis) {
    com_codename1_backend_HttpServer_napUntilQuietly___long((struct ThreadLocalData*)threadState, (JAVA_LONG)untilMillis);
}

__attribute__((constructor)) static void cn1BackendInstallWaitNap(void) {
    cn1VirtualThreadNapHook = cn1BackendWaitNap;
}
#endif

/* The most descriptors one wait can name. A database or TLS socket needs one;
 * libcurl can have a second open while it races an IPv4 and an IPv6 connect. */
#define CN1_BACKEND_VT_MAX_WAIT 8

static JAVA_LONG cn1BackendVtSerial = 0;

struct cn1BackendVtArg {
    JAVA_INT fd;
    /* Never reused, unlike this struct's address: what Db's gate keys its owner
       on, so a virtual thread freed by a stop while holding the gate cannot be
       mistaken for a later one allocated at the same address. */
    JAVA_LONG serial;
    /* For a background task's virtual thread: the key Tasks.runVirtual finds the
     * task by. The fd is then -1, which is how the host tells the two apart. */
    JAVA_LONG token;
    /* Whether the end of its slice may end this virtual thread's turn: set around the
     * application's code. */
    int sliced;
    /*
     * An OUTBOUND wait: descriptors that are not the one this virtual thread
     * serves -- a database socket, a TLS peer, libcurl's -- and what it waits for
     * on each. Written by the virtual thread just before it parks and read by its
     * host just after, on the same OS thread, so no publication is involved; the
     * virtual thread clears `waiting` as soon as it is resumed. Kept here, per
     * virtual thread, rather than in anything __thread: every virtual thread on a
     * host shares that host's thread-local storage.
     */
    int waiting;
    int waitCount;
    int waitFd[CN1_BACKEND_VT_MAX_WAIT];
    int waitEvents[CN1_BACKEND_VT_MAX_WAIT];
    /* Relative, in milliseconds, or -1 for none. Relative because the host keeps
     * its deadlines on its own clock. */
    JAVA_LONG waitTimeout;
    /*
     * Non-zero while a job of this virtual thread's is on the native I/O pool
     * (cn1_backend_offload.c). The job and the buffers it writes live on this
     * virtual thread's stack, so freeing it before the job reports would let a
     * pool thread write into freed memory. See freeImpl.
     */
    int offloading;
};

/* Brackets a cn1BackendOffload hand-off; called on the virtual thread itself. */
void cn1BackendVtOffloading(int delta) {
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a = vt == 0 ? 0 : (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    if(a != 0) {
        a->offloading += delta;
    }
}

/* The Java entry point a background task's virtual thread runs; named here for
 * the same reason serveVirtual is -- nothing in Java calls it. */
extern JAVA_VOID com_codename1_backend_Tasks_runVirtual___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG token);

extern void markDeadThread(struct ThreadLocalData* d);

static void cn1BackendVtBody(void* arg) {
    struct cn1BackendVtArg* a = (struct cn1BackendVtArg*)arg;
    /* getThreadLocalData returns THIS virtual thread's state, because it is the
     * one running -- see the hook in nativeMethods.m. Taking the host's state
     * here would give two threads of control one Java stack. */
    struct ThreadLocalData* mine = getThreadLocalData();
    com_codename1_backend_HttpServer_serveVirtual___int_int(mine, cn1VtHostNumber(), a->fd);

    /*
     * RETIRE THE THREAD STATE. This is not tidiness, it is the difference between
     * a server that works and one that stops after its first burst of traffic.
     *
     * A virtual thread's ThreadLocalData is registered in allThreads and marked
     * lightweightThread, and the collector's stop-the-world does this for every
     * such entry:
     *
     *     t->threadBlockedByGC = JAVA_TRUE;
     *     while(t->threadActive) { usleep(500); }      // no timeout
     *
     * A finished virtual thread will never run again, so nothing will ever clear
     * threadActive for it, and the collector waits on it for ever. Every GC cycle
     * after the first connection closes simply never completes; the allocation
     * pacing then never releases, and the whole server settles to a few hundred
     * requests a second while looking completely idle -- no crash, no spin, 8% of
     * a CPU. Found by asking gdb where the collector was, and reading what it was
     * waiting for.
     *
     * A platform thread has exactly this call at the end of threadRunner, for
     * exactly this reason. A virtual thread needs it just as much: it is a Java
     * thread of control as far as the collector is concerned, and it has to
     * announce its own death.
     */
    /*
     * Say "not running" here, but do NOT retire the state here.
     *
     * The collector waits on threadActive for any lightweightThread, so clearing
     * it closes the window between this virtual thread finishing and its host
     * getting round to freeing it. Retiring the state is a different matter:
     * markDeadThread calls collectThreadResources, which frees threadObjectStack
     * -- the Java stack this function is still standing on. Doing it here killed
     * the process inside the first burst. It belongs on the host, after the
     * switch back, which is where freeImpl runs.
     */
    mine->threadActive = JAVA_FALSE;
}

/* Instrumentation: a virtual thread that is never resumed again is still
 * registered with the collector, and if it is marked active the collector waits
 * for a safepoint it can never reach. Counting created against freed says
 * whether that is happening without having to infer it from thread states. */
static _Atomic long cn1VtCreated = 0;
static _Atomic long cn1VtFreed = 0;
static _Atomic long cn1VtFinished = 0;

static void cn1VtReport(const char* why) {
    fprintf(stderr, "[CN1-VT] %s created=%ld finished=%ld freed=%ld live=%ld\n", why,
            atomic_load(&cn1VtCreated), atomic_load(&cn1VtFinished),
            atomic_load(&cn1VtFreed),
            atomic_load(&cn1VtCreated) - atomic_load(&cn1VtFreed));
}

/*
 * A background task's body: the same shape as a connection's, with the task
 * looked up by token instead of a descriptor served. threadActive is cleared at
 * the end for the reason given above, and the state is retired by freeImpl on
 * the host once the switch back has happened.
 */
static void cn1BackendVtTaskBody(void* arg) {
    struct cn1BackendVtArg* a = (struct cn1BackendVtArg*)arg;
    struct ThreadLocalData* mine = getThreadLocalData();
    com_codename1_backend_Tasks_runVirtual___long(mine, a->token);
    mine->threadActive = JAVA_FALSE;
}

JAVA_VOID com_codename1_backend_VirtualThread_reportImpl__(CODENAME_ONE_THREAD_STATE) {
    cn1VtReport("report");
}

JAVA_LONG com_codename1_backend_VirtualThread_createImpl___int_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_INT fd, JAVA_INT stackBytes) {
    struct cn1BackendVtArg* a;
    struct cn1VirtualThread* vt;
    a = (struct cn1BackendVtArg*)malloc(sizeof(struct cn1BackendVtArg));
    if(a == 0) {
        return 0;
    }
    /* malloc, not calloc, so every field is said: a stale `waiting` would have
     * the host register descriptors this thread never asked for. */
    memset(a, 0, sizeof(struct cn1BackendVtArg));
    a->serial = __atomic_add_fetch(&cn1BackendVtSerial, 1, __ATOMIC_RELAXED);
    a->fd = fd;
    a->token = 0;
    vt = cn1SpawnVirtualThread(cn1BackendVtBody, a, (size_t)stackBytes);
    if(vt == 0) {
        static int reported = 0;
        if(!reported) {
            reported = 1;
            fprintf(stderr, "[CN1-VT] spawn failed (stackBytes=%d, errno=%d %s)\n",
                    (int)stackBytes, errno, strerror(errno));
        }
        free(a);
        return 0;
    }
    atomic_fetch_add(&cn1VtCreated, 1);
    return (JAVA_LONG)(intptr_t)vt;
}

/* A virtual thread for a background task rather than a connection. It has no
 * descriptor (descriptorOf answers -1), so the host runs it from its ring and
 * never hands it to the poller. 0 when no stack could be had. */
JAVA_LONG com_codename1_backend_VirtualThread_createTaskImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG token, JAVA_INT stackBytes) {
    struct cn1BackendVtArg* a;
    struct cn1VirtualThread* vt;
    a = (struct cn1BackendVtArg*)malloc(sizeof(struct cn1BackendVtArg));
    if(a == 0) {
        return 0;
    }
    memset(a, 0, sizeof(struct cn1BackendVtArg));
    a->serial = __atomic_add_fetch(&cn1BackendVtSerial, 1, __ATOMIC_RELAXED);
    a->fd = -1;
    a->token = token;
    vt = cn1SpawnVirtualThread(cn1BackendVtTaskBody, a, (size_t)stackBytes);
    if(vt == 0) {
        free(a);
        return 0;
    }
    atomic_fetch_add(&cn1VtCreated, 1);
    return (JAVA_LONG)(intptr_t)vt;
}

/*
 * TIME SLICES. A virtual thread stays on the host that accepted its connection, so a
 * handler that computes for a second held every connection of that host for a second --
 * and, on the host that accepts, every new one too (issue 6524).
 *
 * Each host says which turn it is in; a supervisor thread looks every slice and marks a
 * turn it has seen before as overdue. The loops of a backend build test one global flag
 * (CN1_VT_SLICE_POLL), and the turn that is overdue gives its host up as a runnable
 * thread, to go on after the connections that were waiting. Two stores a turn, and
 * nothing at all while every turn is short.
 */
#ifdef CN1_VIRTUAL_THREADS
#define CN1_VT_SLICE_MS 10
/* As many as HttpServer.HOST_SERVERS. */
#define CN1_VT_MAX_HOSTS 1024

struct cn1VtHost {
    unsigned turn;      /* the host's: odd while a virtual thread runs, never the same odd twice */
    unsigned seen;      /* the supervisor's: `turn` when it last looked */
    unsigned looks;     /* the supervisor's: how often in a row it has seen that */
    unsigned overdue;   /* the supervisor's: the turn that has outlasted its slice, or 0 */
    unsigned refused;   /* the host's: the turn that was asked to end and could not */
    char apart[44];     /* one cache line each */
};
/* One table for the process. Each server has hosts side by side in it (HttpServer.claimHosts)
 * and a supervisor of its own, whose state is at the index of the first of them. */
static struct cn1VtHost cn1VtHosts[CN1_VT_MAX_HOSTS] __attribute__((aligned(64)));
static __thread struct cn1VtHost* cn1VtThisHost = 0;
static __thread unsigned cn1VtThisTurn = 0;
/* How many supervisors want a turn ended. */
int cn1VtSliceOver = 0;

struct cn1VtWatch {
    int asleep;         /* it stopped looking, as nothing runs; the next turn wakes it */
    int idleLooks;
    int asked;          /* what it last asked for, across a return to Java */
    int asking;         /* its part of cn1VtSliceOver */
    pthread_cond_t wake;
};
static struct cn1VtWatch cn1VtWatches[CN1_VT_MAX_HOSTS] =
        { [0 ... CN1_VT_MAX_HOSTS - 1] = { .wake = PTHREAD_COND_INITIALIZER } };
static pthread_mutex_t cn1VtWatchLock = PTHREAD_MUTEX_INITIALIZER;
static __thread struct cn1VtWatch* cn1VtThisWatch = 0;

static JAVA_INT cn1VtHostNumber(void) {
    return cn1VtThisHost == 0 ? -1 : (JAVA_INT)(cn1VtThisHost - cn1VtHosts);
}

static void cn1VtAsk(struct cn1VtWatch* w, int ask) {
    if(w->asking != ask) {
        w->asking = ask;
        __atomic_fetch_add(&cn1VtSliceOver, ask ? 1 : -1, __ATOMIC_RELAXED);
    }
}
#define CN1_VT_IDLE_LOOKS 10
/* The most looks before the supervisor goes back to Java, to see whether the server stops. */
#define CN1_VT_LOOKS 10
/* How many looks pass before a turn that could not end is asked again: a collection waits
 * 50 ms for it, and it only lets one in when asked. */
#define CN1_VT_ASK_AGAIN 2
/* After this many, a turn that never answered is asked half the time. */
#define CN1_VT_SILENT_LOOKS 100
#define CN1_VT_IDLE_MS 250

static __attribute__((noinline)) void cn1VtWakeWatch(struct cn1VtWatch* w) {
    pthread_mutex_lock(&cn1VtWatchLock); // cn1-blocking: every holder only sets a flag or signals; the supervisor's wait releases it
    if(w->asleep) {
        __atomic_store_n(&w->asleep, 0, __ATOMIC_RELAXED);
        pthread_cond_signal(&w->wake);
    }
    pthread_mutex_unlock(&cn1VtWatchLock);
}

/* The calling thread is host `index` from here on. */
JAVA_VOID com_codename1_backend_VirtualThread_enterHostImpl___int_int(CODENAME_ONE_THREAD_STATE, JAVA_INT first, JAVA_INT index) {
    cn1VtThisHost = index >= 0 && index < CN1_VT_MAX_HOSTS ? &cn1VtHosts[index] : 0;
    cn1VtThisWatch = cn1VtThisHost != 0 && first >= 0 && first <= index ? &cn1VtWatches[first] : 0;
    cn1VirtualThreadHostState(threadStateData);
    /* On from where the slot's last thread stopped, in a process that starts a second
     * server: what the supervisor noted about a turn must never fit another one. */
    cn1VtThisTurn = cn1VtThisHost == 0 ? 0
            : (__atomic_load_n(&cn1VtThisHost->turn, __ATOMIC_RELAXED) + 1U) & ~1U;
}

/* Whether host `index` is in a turn that has outlasted its slice. */
JAVA_BOOLEAN com_codename1_backend_VirtualThread_overdueImpl___int_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_INT index) {
    unsigned turn;
    if(index < 0 || index >= CN1_VT_MAX_HOSTS) {
        return JAVA_FALSE;
    }
    turn = __atomic_load_n(&cn1VtHosts[index].turn, __ATOMIC_RELAXED);
    return (turn & 1U) != 0 && __atomic_load_n(&cn1VtHosts[index].overdue, __ATOMIC_RELAXED) == turn
            ? JAVA_TRUE : JAVA_FALSE;
}

/*
 * One look at a server's hosts. Answers whether a turn is overdue, and leaves cn1VtSliceOver up
 * until the next look if one should end.
 *
 * It stays up until the turn has answered: one that computes for longer than a look
 * between two of its polls, or was not given a processor, would miss a flag raised for a
 * moment. But every loop on every host takes the slow test meanwhile. So a turn that
 * answered it cannot end, because it holds a monitor, is asked again only now and then;
 * and one that says nothing for a second, which is one inside a native, half the time.
 */
static int cn1VtLook(struct cn1VtWatch* w, int first, int hosts, int* busy) {
    int ask = 0;
    int overdue = 0;
    int i;
    *busy = 0;
    for(i = first ; i < first + hosts ; i++) {
        struct cn1VtHost* h = &cn1VtHosts[i];
        unsigned turn = __atomic_load_n(&h->turn, __ATOMIC_RELAXED);
        if(turn != h->seen) {
            h->seen = turn;
            h->looks = 0;
            *busy = 1;
        } else if((turn & 1U) != 0) {
            h->looks++;
            *busy = 1;
            overdue = 1;
            __atomic_store_n(&h->overdue, turn, __ATOMIC_RELAXED);
            if(__atomic_load_n(&h->refused, __ATOMIC_RELAXED) == turn) {
                if(h->looks % CN1_VT_ASK_AGAIN == 0) {
                    __atomic_store_n(&h->refused, 0, __ATOMIC_RELAXED);
                    ask = 1;
                }
            } else if(h->looks < CN1_VT_SILENT_LOOKS || (h->looks / CN1_VT_ASK_AGAIN) % 2U == 0) {
                ask = 1;
            }
        }
    }
    cn1VtAsk(w, ask);
    return overdue;
}

/*
 * Returns when a host is overdue, so that its new connections can go to another, and
 * otherwise after a few looks. Not after each: on the way back to Java this thread waits
 * for a collection that has begun, and the collection may be waiting for the very turn
 * that is about to be found overdue.
 *
 * A turn that starts just as this goes to sleep waits for the next look: that is bounded,
 * and excluding it would cost every turn a full fence.
 */
JAVA_VOID com_codename1_backend_VirtualThread_superviseImpl___int_int(CODENAME_ONE_THREAD_STATE, JAVA_INT first, JAVA_INT hosts) {
    struct cn1VtWatch* w;
    int looks = 0;
    int overdue = 0;
    int busy = 0;
    int i;
    if(first < 0 || first >= CN1_VT_MAX_HOSTS) {
        return;
    }
    w = &cn1VtWatches[first];
    if(hosts <= 0) {
        cn1VtAsk(w, 0);
        w->asked = 0;
        w->idleLooks = 0;
        return;
    }
    if(hosts > CN1_VT_MAX_HOSTS - first) {
        hosts = CN1_VT_MAX_HOSTS - first;
    }
    CN1_YIELD_THREAD;
    cn1VtAsk(w, w->asked);
    while(!overdue && looks++ < CN1_VT_LOOKS) {
        if(w->idleLooks < CN1_VT_IDLE_LOOKS) {
            struct timespec slice;
            slice.tv_sec = 0;
            slice.tv_nsec = CN1_VT_SLICE_MS * 1000000L;
            nanosleep(&slice, 0);
        } else {
            struct timeval now;
            struct timespec until;
            looks = CN1_VT_LOOKS;
            gettimeofday(&now, 0);
            until.tv_sec = now.tv_sec;
            until.tv_nsec = now.tv_usec * 1000L + CN1_VT_IDLE_MS * 1000000L;
            if(until.tv_nsec >= 1000000000L) {
                until.tv_sec++;
                until.tv_nsec -= 1000000000L;
            }
            busy = 0;
            pthread_mutex_lock(&cn1VtWatchLock);
            __atomic_store_n(&w->asleep, 1, __ATOMIC_SEQ_CST);
            for(i = first ; i < first + hosts ; i++) {
                busy |= (int)(__atomic_load_n(&cn1VtHosts[i].turn, __ATOMIC_SEQ_CST) & 1U);
            }
            if(!busy) {
                pthread_cond_timedwait(&w->wake, &cn1VtWatchLock, &until);
            }
            __atomic_store_n(&w->asleep, 0, __ATOMIC_RELAXED);
            pthread_mutex_unlock(&cn1VtWatchLock);
        }
        overdue = cn1VtLook(w, first, hosts, &busy);
        w->idleLooks = busy ? 0 : w->idleLooks + 1;
    }
    /* Up for as long as this thread is in Java: a collection can hold it there, and may be
     * waiting itself for the overdue turn, which would then not be asked again. */
    w->asked = w->asking;
    if(overdue) {
        cn1VtAsk(w, 1);
    }
    CN1_RESUME_THREAD;
}

/* Whether the end of a slice may end the calling virtual thread's turn. */
JAVA_VOID com_codename1_backend_VirtualThread_slicedImpl___boolean(CODENAME_ONE_THREAD_STATE, JAVA_BOOLEAN sliced) {
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a = vt == 0 ? 0 : (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    if(a != 0) {
        a->sliced = sliced;
    }
}

JAVA_BOOLEAN com_codename1_backend_VirtualThread_isSlicedImpl___R_boolean(CODENAME_ONE_THREAD_STATE) {
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a = vt == 0 ? 0 : (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    return a != 0 && a->sliced ? JAVA_TRUE : JAVA_FALSE;
}

/*
 * CN1_VT_SLICE_POLL's slow half: some turn is overdue. If it is this one, and it may end
 * here, it does. Reached from loops on every thread, most of which are no host's.
 */
void cn1VtSliceEnd(void) {
    struct cn1VtHost* h = cn1VtThisHost;
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a;
    if(h == 0 || vt == 0 || __atomic_load_n(&h->overdue, __ATOMIC_RELAXED) != h->turn) {
        return;
    }
    a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    if(a == 0 || !a->sliced || cn1VirtualThreadPinned()) {
        __atomic_store_n(&h->refused, h->turn, __ATOMIC_RELAXED);
        cn1VirtualThreadLetCollectorIn();
        return;
    }
    CN1_YIELD_THREAD;
    cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_RUNNABLE);
    cn1VirtualThreadYield();
    CN1_RESUME_THREAD;
}

/* The start and the end of the calling host's turn, for the supervisor. */
static inline void cn1VtTurnBegins(void) {
    if(cn1VtThisHost != 0) {
        cn1VtThisTurn += 2;
        __atomic_store_n(&cn1VtThisHost->turn, cn1VtThisTurn | 1U, __ATOMIC_RELAXED);
        if(__builtin_expect(cn1VtThisWatch != 0 && __atomic_load_n(&cn1VtThisWatch->asleep, __ATOMIC_RELAXED), 0)) {
            cn1VtWakeWatch(cn1VtThisWatch);
        }
    }
}

static inline void cn1VtTurnEnds(void) {
    if(cn1VtThisHost != 0) {
        __atomic_store_n(&cn1VtThisHost->turn, cn1VtThisTurn, __ATOMIC_RELAXED);
    }
}
#else
static JAVA_INT cn1VtHostNumber(void) {
    return -1;
}

JAVA_VOID com_codename1_backend_VirtualThread_enterHostImpl___int_int(CODENAME_ONE_THREAD_STATE, JAVA_INT first, JAVA_INT index) {
}

JAVA_BOOLEAN com_codename1_backend_VirtualThread_overdueImpl___int_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_INT index) {
    return JAVA_FALSE;
}

JAVA_VOID com_codename1_backend_VirtualThread_superviseImpl___int_int(CODENAME_ONE_THREAD_STATE, JAVA_INT first, JAVA_INT hosts) {
}

JAVA_VOID com_codename1_backend_VirtualThread_slicedImpl___boolean(CODENAME_ONE_THREAD_STATE, JAVA_BOOLEAN sliced) {
}

JAVA_BOOLEAN com_codename1_backend_VirtualThread_isSlicedImpl___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return JAVA_FALSE;
}

static inline void cn1VtTurnBegins(void) {
}

static inline void cn1VtTurnEnds(void) {
}
#endif

/* True once the connection is done with. False means it parked and is waiting
 * for its descriptor to become readable again. */
/*
 * 0 finished, 1 parked waiting for its descriptor, 2 yielded but RUNNABLE.
 *
 * The third answer is the one that matters. A virtual thread that gave up its
 * host inside the collector's allocation backpressure is not waiting for bytes:
 * handing its descriptor to the poller waits for a client that is itself waiting
 * for the response this virtual thread still owes it, and neither side ever
 * moves. It has to go back on a run queue instead.
 */
JAVA_INT com_codename1_backend_VirtualThread_resumeImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1VirtualThread* vt = (struct cn1VirtualThread*)(intptr_t)handle;
    if(vt == 0) {
        return 0;
    }
    /*
     * THE HOST'S SAFEPOINT, between one virtual thread and the next.
     *
     * The collector stops a host through the host's OWN state, and the code a
     * virtual thread runs polls the virtual thread's state instead. So the only
     * place a host could be stopped was the poller's wait, once per pass of the
     * host loop -- and a pass resumes every ready connection first. Measured on
     * the orders sample, GET of 100 rows at 64 connections on 2 hosts: the
     * collector waited over 1 ms for a host in 367 of 768 handshakes, 9.3 ms at
     * worst, with the other host already parked and its connections stalled
     * behind it; with this stop, 77 and 4.1 ms, none over 5 ms where 129 were,
     * and 0.27 s of waiting in a minute where there were 1.5 s.
     *
     * One load when no collection is asking. Not from inside a virtual thread:
     * that state is never waited for, and its own polls cover it.
     */
    if(threadStateData->threadBlockedByGC && cn1VirtualThreadCurrent() == 0) {
        CN1_YIELD_THREAD_TS(threadStateData);
        CN1_RESUME_THREAD_TS(threadStateData);
    }
    cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_IO);   /* the default for a plain park */
    cn1VtTurnBegins();
    cn1ResumeVirtualThreadOn(threadStateData, vt);
    cn1VtTurnEnds();
    if(cn1VirtualThreadFinished(vt)) {
        atomic_fetch_add(&cn1VtFinished, 1);
        return 0;
    }
    if(cn1VirtualThreadYieldReason(vt) == CN1_VT_YIELD_RUNNABLE) {
        return 2;
    }
    {
        /* 3: parked on an OUTBOUND descriptor, which the host registers from the
         * wait record rather than re-arming the connection's own. */
        struct cn1BackendVtArg* a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
        if(a != 0 && a->waiting) {
            return 3;
        }
    }
    return 1;
}

static struct cn1BackendVtArg* cn1BackendWaitRecord(JAVA_LONG handle) {
    struct cn1VirtualThread* vt = (struct cn1VirtualThread*)(intptr_t)handle;
    struct cn1BackendVtArg* a;
    if(vt == 0) {
        return 0;
    }
    a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    return a != 0 && a->waiting ? a : 0;
}

/* How many descriptors a virtual thread that answered WAITING is waiting on. */
JAVA_INT com_codename1_backend_VirtualThread_waitCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1BackendVtArg* a = cn1BackendWaitRecord(handle);
    return a == 0 ? 0 : a->waitCount;
}

JAVA_INT com_codename1_backend_VirtualThread_waitDescriptorImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT index) {
    struct cn1BackendVtArg* a = cn1BackendWaitRecord(handle);
    if(a == 0 || index < 0 || index >= a->waitCount) {
        return -1;
    }
    return a->waitFd[index];
}

JAVA_INT com_codename1_backend_VirtualThread_waitEventsImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_INT index) {
    struct cn1BackendVtArg* a = cn1BackendWaitRecord(handle);
    if(a == 0 || index < 0 || index >= a->waitCount) {
        return 0;
    }
    return a->waitEvents[index];
}

JAVA_LONG com_codename1_backend_VirtualThread_waitTimeoutImpl___long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1BackendVtArg* a = cn1BackendWaitRecord(handle);
    return a == 0 ? -1 : a->waitTimeout;
}

/*
 * Parks the calling virtual thread until one of `fds` is ready for its events
 * (CN1_EVENT_READ / CN1_EVENT_WRITE), or `timeoutMillis` passes (-1: no bound).
 *
 * This is what lets OUTBOUND I/O -- a database socket, a TLS peer, an HTTP call --
 * give the host away instead of holding it in recv(). The host registers these
 * descriptors with its own poller for exactly as long as this wait lasts and
 * removes them before resuming, so a descriptor is never in a poller while the
 * virtual thread could close it.
 *
 * Returns 1 once resumed, which means "look again", never "ready": a deadline or
 * a stop can resume it too, and the caller re-tests with a zero-timeout poll.
 * Returns 0, doing nothing, when the caller is not a virtual thread -- the caller
 * then waits the way it always did. Call it inside CN1_YIELD_THREAD, as the
 * inbound park is: a parked virtual thread cannot answer the collector.
 */
int cn1BackendVtWait(int count, const int* fds, const int* events, long long timeoutMillis) {
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a;
    int i;
    if(vt == 0 || cn1VirtualThreadPinned()) {
        return 0;
    }
    a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    if(a == 0 || count < 0 || count > CN1_BACKEND_VT_MAX_WAIT) {
        return 0;
    }
    if(count == 0 && timeoutMillis < 0) {
        /* Nothing to wait for and no time to wait until: a turn, not a park. */
        cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_RUNNABLE);
        cn1VirtualThreadYield();
        return 1;
    }
    for(i = 0 ; i < count ; i++) {
        a->waitFd[i] = fds[i];
        a->waitEvents[i] = events[i];
    }
    a->waitCount = count;
    a->waitTimeout = (JAVA_LONG)timeoutMillis;
    a->waiting = 1;
    /* SAID, not assumed: the reason is sticky, as at the keep-alive park. */
    cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_IO);
    cn1VirtualThreadYield();
    a->waiting = 0;
    a->waitCount = 0;
    return 1;
}

#ifndef _WIN32
/* Milliseconds on a clock that does not jump; what every deadline below is on.
 * Windows has neither virtual threads nor these callers. */
long long cn1BackendNowMillis(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000LL + (long long)(ts.tv_nsec / 1000000L);
}

/* A deadline `millis` from now on cn1BackendNowMillis's clock; 0 (none) for 0 or less. */
long long cn1BackendDeadline(long long millis) {
    return millis > 0 ? cn1BackendNowMillis() + millis : 0;
}

/*
 * Waits for ONE descriptor the way a blocking call would have, on whichever kind
 * of thread the caller is: a virtual thread parks (cn1BackendVtWait) and its host
 * runs other virtual threads meanwhile; anything else polls, holding its thread
 * as the blocking call did. `deadline` is from cn1BackendDeadline, 0 for none.
 *
 * Returns 1 ready, 0 the deadline passed, -1 the wait itself failed. Call it
 * inside CN1_YIELD_THREAD.
 */
int cn1BackendAwaitFd(int fd, int events, long long deadline) {
    struct pollfd p;
    int rc;
    short want = 0;
    if(events & CN1_EVENT_READ) {
        want |= POLLIN;
    }
    if(events & CN1_EVENT_WRITE) {
        want |= POLLOUT;
    }
    for(;;) {
        long long remaining = -1;
        if(deadline > 0) {
            remaining = deadline - cn1BackendNowMillis();
            if(remaining < 0) {
                remaining = 0;
            }
        }
        p.fd = fd;
        p.events = want;
        p.revents = 0;
        if(cn1BackendCanPark()) {
            /* Ask first: an answer that is already there costs no park, and a
               park is a poller round trip plus a resume. */
            rc = poll(&p, 1, 0);
            if(rc > 0) {
                return 1;
            }
            if(rc < 0 && errno != EINTR) {
                return -1;
            }
            if(deadline > 0 && remaining == 0) {
                return 0;
            }
            cn1BackendVtWait(1, &fd, &events, remaining);
            continue;
        }
        rc = cn1BackendPoll(&p, 1, remaining);
        if(rc > 0) {
            return 1;
        }
        if(rc == 0) {
            return 0;
        }
        if(errno != EINTR) {
            return -1;
        }
    }
}
#endif

/* The descriptor this virtual thread serves. The run queue holds handles, and a
 * handle that comes back from the queue has to be matched to its slot again. */
JAVA_INT com_codename1_backend_VirtualThread_descriptorImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1VirtualThread* vt = (struct cn1VirtualThread*)(intptr_t)handle;
    struct cn1BackendVtArg* a;
    if(vt == 0) {
        return -1;
    }
    a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    return a == 0 ? -1 : a->fd;
}

JAVA_VOID com_codename1_backend_VirtualThread_freeImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1VirtualThread* vt = (struct cn1VirtualThread*)(intptr_t)handle;
    struct ThreadLocalData* victim;
    struct cn1BackendVtArg* offloadArg;
    if(vt == 0) {
        return;
    }
    /*
     * NEVER FREE ONE WHOSE JOB IS STILL ON THE I/O POOL. Only a server stop frees
     * a virtual thread that has not finished (freeParkedVirtualThreads), and one
     * parked in cn1BackendOffload has its job -- and the buffers the job writes --
     * on the stack this would release. A pool thread finishing a query or a read
     * after the stop would then write into freed memory. Leaking that one
     * virtual thread, once, at shutdown, is the safe answer: nothing resumes it,
     * and the job writes into memory that is still its own. Waiting for the job
     * instead could hang the stop for ever on an open that never returns.
     */
    offloadArg = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    if(offloadArg != 0 && offloadArg->offloading > 0) {
        return;
    }
    /*
     * RETIRE THE VIRTUAL THREAD'S VM STATE, and this is the whole bug fixed.
     *
     * That state is registered in allThreads and flagged lightweightThread, and
     * the collector's stop-the-world does this for every such entry:
     *
     *     t->threadBlockedByGC = JAVA_TRUE;
     *     while(t->threadActive) { usleep(500); }      // no timeout
     *
     * A finished virtual thread never runs again, so if its state stays in that
     * list the collector waits on it for ever: every cycle after the first
     * connection closes fails to complete, the allocation pacing never releases,
     * and the server settles at a few hundred requests a second while looking
     * completely idle -- 8% of a CPU, no crash, no spin. A platform thread makes
     * exactly this call at the end of threadRunner; a virtual thread is a Java
     * thread of control to the collector and owes it the same announcement.
     *
     * Here rather than at the end of the body because markDeadThread frees the
     * thread's object stack, and the body is still standing on it.
     */
    victim = (struct ThreadLocalData*)cn1VirtualThreadState(vt);
    if(victim != 0) {
        cn1VirtualThreadSetState(vt, 0);
        markDeadThread(victim);
        /*
         * ASK FOR THE RELEASE. markDeadThread only QUEUES the state: it sets
         * gcQueuedForDrain and hands the TLD to cn1DrainDeadThreadPending, which
         * migrates the pending allocations and then frees the TLD only if
         * gcReleaseRequested is set. Nothing else sets it for a virtual thread --
         * an OS thread gets it from the Thread object's finalizer, and
         * cn1RetireVirtualThread (the VM's own retirement path, which this native
         * duplicates) sets it right here for exactly this reason.
         *
         * Without it the drain runs, clears gcQueuedForDrain, and walks away
         * leaving the TLD allocated for ever. That is ~68KB per connection --
         * callStack arrays ~50KB, pendingHeapAllocations ~27KB, the try-block
         * array ~15KB, all malloc'd -- and it never comes back: 900 closed
         * connections took resident memory from 3MB to 65MB, and 249 collections
         * returned none of it, because every one of those drains found the flag
         * clear.
         *
         * Deferred rather than freed here, and that is deliberate: codenameOneGCMark
         * copies each ThreadLocalData* out of allThreads under the critical section
         * and dereferences it outside, so a mark already past that copy still holds
         * this pointer. The drain runs at the start of the next mark, which is the
         * one point where no collector iteration can.
         */
        lockCriticalSection();
        victim->gcReleaseRequested = JAVA_TRUE;
        unlockCriticalSection();
    }
    /* The argument block outlives the body, so it is freed here rather than at
     * the end of the body: the body's stack frame is gone by then. */
    free(cn1VirtualThreadArg(vt));
    cn1VirtualThreadFree(vt);
    atomic_fetch_add(&cn1VtFreed, 1);
}

/*
 * Whether this build actually has the context switch, so the server can DEFAULT
 * to virtual threads without breaking a target that lacks them.
 *
 * cn1_virtual_thread.h compiles the real implementation only on non-Windows
 * aarch64/x86_64; everywhere else every entry point is a stub and
 * cn1SpawnVirtualThread returns 0. A default of "virtual threads" that did not
 * ask this would drop every connection on those targets rather than fall back.
 */
JAVA_BOOLEAN com_codename1_backend_VirtualThread_supportedImpl___R_boolean(CODENAME_ONE_THREAD_STATE) {
#ifdef CN1_VIRTUAL_THREADS
    return JAVA_TRUE;
#else
    return JAVA_FALSE;
#endif
}

JAVA_BOOLEAN com_codename1_backend_VirtualThread_isVirtualImpl___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return cn1BackendCanPark() ? JAVA_TRUE : JAVA_FALSE;
}

/* The running virtual thread's handle -- the same pointer create() handed out --
 * or 0 on a host or platform thread. A waiter gives it to its host to nap. */
JAVA_LONG com_codename1_backend_VirtualThread_currentImpl___R_long(CODENAME_ONE_THREAD_STATE) {
    return (JAVA_LONG)(intptr_t)cn1VirtualThreadCurrent();
}

/* The current virtual thread's serial (see struct cn1BackendVtArg), or 0. */
JAVA_LONG com_codename1_backend_VirtualThread_currentSerialImpl___R_long(CODENAME_ONE_THREAD_STATE) {
    struct cn1VirtualThread* vt = cn1VirtualThreadCurrent();
    struct cn1BackendVtArg* a;
    if(vt == 0) {
        return 0;
    }
    a = (struct cn1BackendVtArg*)cn1VirtualThreadArg(vt);
    return a == 0 ? 0 : a->serial;
}

/*
 * Give up the host thread without waiting for anything.
 *
 * A virtual thread parks by itself when the bytes it wants have not arrived, and
 * under a load generator that always has the next request queued that never
 * happens -- so a virtual thread would hold its host for as long as the client
 * kept talking, and with fewer hosts than connections the rest starve. Removing
 * the burst cap entirely produced exactly that: two hosts serving two of sixty
 * four connections. The cap has to stay; what was wrong was closing the
 * connection to honour it rather than stepping aside.
 */
JAVA_VOID com_codename1_backend_VirtualThread_yieldImpl__(CODENAME_ONE_THREAD_STATE) {
    if(cn1BackendCanPark()) {
        // Marked inactive across the switch for the same reason the keep-alive
        // park is: a virtual thread that is not on a host cannot answer the
        // collector, and a collector waiting for it stops the whole server.
        CN1_YIELD_THREAD;
        // RUNNABLE: it wants its next turn, not bytes. Left at the default this
        // yield was reported as parked on I/O, so the host put the connection back
        // on the poller -- where a handler waiting to respond waits for a client
        // that is waiting for the response, and neither moves.
        cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_RUNNABLE);
        cn1VirtualThreadYield();
        CN1_RESUME_THREAD;
    }
}

/*
 * Cores available to this process.
 *
 * Virtual-thread mode needs it because the host count must track the cores and
 * not the expected concurrency: concurrency comes from the virtual threads, so
 * a host per core is enough, and more than that is actively harmful. Measured on
 * two pinned cores, 16 hosts served 117 requests where 2 served 257297 -- the
 * host threads simply contend for the cores the server needs. Unpinned, where
 * the machine has cores to spare, every host count from 2 to 32 behaves and the
 * difference disappears, which is why this has to be read at runtime rather than
 * guessed at build time.
 */
JAVA_INT com_codename1_backend_ServerSocket_availableProcessorsImpl___R_int(CODENAME_ONE_THREAD_STATE) {
#ifdef _WIN32
    return 1;
#else
    // The affinity mask and cgroup quota, not the machine: host threads past the
    // cores the process may use only contend for them.
    return cn1UsableCpuCount();
#endif
}

/*
 * JsonText.copyPlain: a string that is its own JSON spelling, copied into the
 * response buffer. A list response is thousands of short strings, and reading each
 * a character at a time, twice -- once looking for an escape, once copying -- was
 * most of what serializing one cost.
 *
 * Eight bytes a step. A word is refused when any byte of it is 0x80 or above,
 * below 0x20, a quote or a backslash; the three tests are the usual "has a byte
 * less than n" and "has a zero byte" expressions, which are exact as a yes/no for
 * the whole word. That is all this needs: a refusal anywhere sends the caller to
 * the escaping loop for the whole string, so which byte it was does not matter.
 *
 * Only a Latin-1 string is read here. A UTF-16 one has, by construction, a
 * character that needs encoding. The length is the String's count, never a
 * terminator: a NUL inside is below 0x20 and is refused like any control byte.
 */
JAVA_BOOLEAN com_codename1_backend_JsonText_copyPlain___java_lang_String_byte_1ARRAY_int_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT value, JAVA_OBJECT target, JAVA_INT at) {
    JAVA_INT n;
    JAVA_INT i = 0;
    const unsigned char* in;
    unsigned char* out;
    const uint64_t ones = 0x0101010101010101ULL;
    const uint64_t highs = 0x8080808080808080ULL;
    if(value == JAVA_NULL || target == JAVA_NULL) {
        return JAVA_FALSE;
    }
    n = ((struct obj__java_lang_String*)value)->java_lang_String_count;
    if(at < 0 || n > ((JAVA_ARRAY)target)->length - at || !cn1StrIsLatin1(value)) {
        return JAVA_FALSE;
    }
    in = (const unsigned char*)cn1StrChars(value);
    out = (unsigned char*)CN1_ARRAY_DATA(target) + at;
    for(; i + 8 <= n; i += 8) {
        uint64_t w;
        uint64_t quote;
        uint64_t slash;
        memcpy(&w, in + i, 8);
        quote = w ^ (ones * 0x22);
        slash = w ^ (ones * 0x5c);
        if(((w | ((w - ones * 0x20) & ~w) | ((quote - ones) & ~quote)
                | ((slash - ones) & ~slash)) & highs) != 0) {
            return JAVA_FALSE;
        }
        memcpy(out + i, &w, 8);
    }
    for(; i < n; i++) {
        unsigned char c = in[i];
        if(c < 0x20 || c >= 0x80 || c == '"' || c == '\\') {
            return JAVA_FALSE;
        }
        out[i] = c;
    }
    return JAVA_TRUE;
}

/*
 * JsonScan: where a run of plain bytes ends. A request body is checked for
 * UTF-8 and then parsed, and both read it a byte at a time through a bounds
 * check; nearly all of it is ASCII inside strings, so both are mostly this scan.
 *
 * Eight bytes a step, with the same "has a byte less than n" and "has a zero
 * byte" expressions as copyPlain above. They are exact as a yes/no for a whole
 * word, not for which byte, so a word that fails is walked a byte at a time.
 *
 * A range that is not inside the array answers `from`, as the JDK twin does: the
 * caller then finds nothing plain and takes its careful path.
 */
JAVA_INT com_codename1_impl_backend_JsonScan_asciiEnd___byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT bytes, JAVA_INT from, JAVA_INT to) {
    const unsigned char* in;
    JAVA_INT i = from;
    if(bytes == JAVA_NULL || from < 0 || to > ((JAVA_ARRAY)bytes)->length || from > to) {
        return from;
    }
    in = (const unsigned char*)CN1_ARRAY_DATA(bytes);
    for(; i + 8 <= to; i += 8) {
        uint64_t w;
        memcpy(&w, in + i, 8);
        if((w & 0x8080808080808080ULL) != 0) {
            break;
        }
    }
    while(i < to && in[i] < 0x80) {
        i++;
    }
    return i;
}

JAVA_INT com_codename1_impl_backend_JsonScan_plainEnd___byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT bytes, JAVA_INT from, JAVA_INT to) {
    const unsigned char* in;
    JAVA_INT i = from;
    const uint64_t ones = 0x0101010101010101ULL;
    const uint64_t highs = 0x8080808080808080ULL;
    if(bytes == JAVA_NULL || from < 0 || to > ((JAVA_ARRAY)bytes)->length || from > to) {
        return from;
    }
    in = (const unsigned char*)CN1_ARRAY_DATA(bytes);
    for(; i + 8 <= to; i += 8) {
        uint64_t w;
        uint64_t quote;
        uint64_t slash;
        memcpy(&w, in + i, 8);
        quote = w ^ (ones * 0x22);
        slash = w ^ (ones * 0x5c);
        if(((w | ((w - ones * 0x20) & ~w) | ((quote - ones) & ~quote)
                | ((slash - ones) & ~slash)) & highs) != 0) {
            break;
        }
    }
    for(; i < to; i++) {
        unsigned char c = in[i];
        if(c < 0x20 || c >= 0x80 || c == '"' || c == '\\') {
            break;
        }
    }
    return i;
}
