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
 * Outbound (client-side) TLS on OpenSSL, as an UPGRADE of a connected socket.
 *
 * It is an upgrade rather than a secure connect because that is the shape the
 * database protocols need: PostgreSQL sends an SSLRequest packet and MySQL an
 * SSLRequest capability flag, both in plaintext, and only then does the handshake
 * begin on the same descriptor. A connect-time flag could not express that.
 *
 * Two things here are the whole security value, and both are easy to leave out:
 *
 * - SSL_CTX_set_default_verify_paths plus SSL_VERIFY_PEER, so an untrusted chain
 *   fails the handshake. Without the mode, OpenSSL completes the handshake and
 *   reports the failure only if you go looking, which nobody does.
 * - SSL_set1_host, so the certificate has to be FOR the host we asked for. A
 *   verified chain for someone else's name is not authentication, and OpenSSL
 *   does not check the name unless it is told to.
 *
 * SNI is sent separately (SSL_set_tlsext_host_name): it tells the server which
 * certificate to present and proves nothing on its own.
 *
 * Built as a stub when the backend is compiled without TLS (CN1_BACKEND_NO_TLS),
 * rather than left out of the build: Tcp always declares these natives, and a
 * native whose symbol is absent is dropped from the Java side by the dead-code
 * pass, which would make Tcp.startTls silently do nothing.
 */
#include "cn1_globals.h"
#include <limits.h>
#include <stdio.h>
#include <string.h>
#include <pthread.h>
#include <stdlib.h>

#ifndef CN1_BACKEND_NO_TLS


/* How long an outbound handshake may take in total, in milliseconds.
   CN1_TLS_HANDSHAKE_MS, default 15000, 0 or less for no bound. Read here and in
   the Java SE twin from the same name, so the two arms agree. */
static long long cn1ClientTlsHandshakeBudget(void) {
    const char* raw = getenv("CN1_TLS_HANDSHAKE_MS");
    if(raw != NULL && *raw != 0) {
        char* end = NULL;
        long long parsed = strtoll(raw, &end, 10);
        if(end != NULL && *end == 0) {
            return parsed;
        }
    }
    return 15000;
}

#ifndef _WIN32
#include <unistd.h> /* CN1_RESUME_THREAD expands to usleep */
#include <errno.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h> /* inet_pton, for telling an IP literal from a DNS name */
#include <sys/stat.h> /* stat: a CA bundle rotated in place must not keep its old roots */
#endif
#include <openssl/ssl.h>
#include <openssl/err.h>
#include <openssl/x509v3.h>

/*
 * The bounded handshake loop, defined beside the inbound one in
 * cn1_backend_tls.c. Declared here rather than in a header because that file is
 * REMOVED from a no-TLS build while this one stays and is stubbed -- so the
 * reference must vanish with the TLS code around it, which it does.
 */
#if !defined(_WIN32)
int cn1BackendTlsHandshakeWithin(SSL* ssl, int fd, long long budgetMillis,
                                 int connecting);
/* Defined in cn1_backend_server.c: parks a virtual thread, polls anywhere else. */
int cn1BackendAwaitFd(int fd, int events, long long deadline);
long long cn1BackendDeadline(long long millis);

/*
 * The wait behind an SSL_read or SSL_write that answered WANT_READ/WANT_WRITE.
 *
 * The descriptor is non-blocking -- cn1_backend_net.c leaves every outbound one
 * that way -- so OpenSSL hands the wait back rather than blocking in it, and this
 * is where it happens: parked on the host's poller on a virtual thread, polled
 * anywhere else. `which` is the socket option whose deadline bounds it
 * (SO_RCVTIMEO or SO_SNDTIMEO, which Tcp.setReadTimeout sets together), so a
 * stalled peer still fails the call after the time a blocking read allowed.
 * `*deadline` starts at -1 and is resolved on the first wait, so a call that
 * never waits never asks. Returns 1 to retry, 0 to give up.
 */
static int cn1ClientTlsAwait(SSL* ssl, int rc, int which, long long* deadline) {
    int err = SSL_get_error(ssl, rc);
    int fd = SSL_get_fd(ssl);
    if(err != SSL_ERROR_WANT_READ && err != SSL_ERROR_WANT_WRITE) {
        return 0;
    }
    if(*deadline < 0) {
        struct timeval tv;
        socklen_t tvLen = (socklen_t)sizeof(tv);
        *deadline = 0;
        if(getsockopt(fd, SOL_SOCKET, which, (char*)&tv, &tvLen) == 0) {
            *deadline = cn1BackendDeadline((long long)tv.tv_sec * 1000LL
                                           + (long long)(tv.tv_usec / 1000));
        }
    }
    return cn1BackendAwaitFd(fd, err == SSL_ERROR_WANT_READ ? 1 : 2, *deadline) > 0;
}
#endif

static int cn1ClientTlsInitialised = 0;
/* One context per trust root, because a context holds the trust store. The
 * system store is the common case and gets slot 0; a caller that supplies its own
 * CA bundle -- which is how a managed database or a development container is
 * reached -- gets a slot keyed by the file's path. The table is small and never
 * shrinks: the number of distinct trust roots a process uses is the number of
 * databases and services it talks to. */
#define CN1_TLS_CONTEXT_SLOTS 8
static SSL_CTX* cn1ClientTlsContexts[CN1_TLS_CONTEXT_SLOTS];
static char cn1ClientTlsRoots[CN1_TLS_CONTEXT_SLOTS][1024];
static int cn1ClientTlsContextCount = 0;

/*
 * The identity of the file each cached context was BUILT FROM, so a bundle
 * rotated in place is noticed.
 *
 * Keying the cache on the path alone was wrong: a CA bundle is a mount, and
 * mounts are rotated under a stable name -- a Kubernetes secret or configmap,
 * cert-manager, an RDS bundle refresh. The path never changes, so a process that
 * cached a context at startup went on trusting the OLD roots for its whole life
 * and every new connection failed the moment the service switched to a
 * certificate signed by the new one, with a restart as the only remedy. The Java
 * SE arm has no such cache and reads the file per upgrade, so the two arms
 * disagreed about a deployment that is meant to be routine.
 *
 * st_ino and st_dev catch the atomic-rename form (Kubernetes swaps a symlink, so
 * stat -- which follows it -- lands on a different inode), size and mtime catch a
 * rewrite in place. The nanoseconds matter: a bundle rewritten within the same
 * second at the same size and inode is otherwise indistinguishable.
 */
#if defined(__APPLE__)
#define CN1_TLS_MTIME_NS(st) ((long)(st).st_mtimespec.tv_nsec)
#else
#define CN1_TLS_MTIME_NS(st) ((long)(st).st_mtim.tv_nsec)
#endif
struct cn1ClientTlsStamp {
    int valid;
    dev_t dev;
    ino_t ino;
    off_t size;
    time_t mtime;
    long mtimeNs;
};
static struct cn1ClientTlsStamp cn1ClientTlsStamps[CN1_TLS_CONTEXT_SLOTS];

static int cn1ClientTlsStampMatches(const struct cn1ClientTlsStamp* stamp,
                                    const struct stat* st) {
    return stamp->dev == st->st_dev && stamp->ino == st->st_ino
            && stamp->size == st->st_size && stamp->mtime == st->st_mtime
            && stamp->mtimeNs == CN1_TLS_MTIME_NS(*st);
}
/*
 * The cache is shared by every request thread, so building an entry has to be
 * exclusive. Two threads opening their first TLS connection at once could pick the
 * same slot and interleave the strcpy of the root name with the store of the
 * context, leaving an entry labelled for one CA bundle holding the context built
 * for another -- a later connection then validates against a trust root the caller
 * did not choose, which is the one failure mode TLS exists to prevent.
 */
static pthread_mutex_t cn1ClientTlsMutex = PTHREAD_MUTEX_INITIALIZER;
/* The last handshake failure, for the message Java throws. Per process rather
 * than per thread: a failed connect is reported immediately by the thread that
 * saw it, and a race here would at worst attach the wrong reason to a failure
 * that happened anyway. */
static char cn1ClientTlsError[512];

static void cn1ClientTlsRecordError(const char* stage) {
    unsigned long code = ERR_get_error();
    char buffer[256];
    buffer[0] = 0;
    if(code != 0) {
        ERR_error_string_n(code, buffer, sizeof(buffer));
    }
    snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "%s%s%s", stage,
             buffer[0] ? ": " : "", buffer);
}

/* Holds cn1ClientTlsMutex for the whole lookup-and-build; see the mutex above. */
static SSL_CTX* cn1ClientTlsEnsureContextLocked(const char* caFile) {
    const char* key = caFile == 0 ? "" : caFile;
    SSL_CTX* ctx;
    int iter;
    int slot = -1;
    struct stat st;
    int stamped = 0;
    if(key[0] != 0 && stat(key, &st) == 0) {
        stamped = 1;
    }
    for(iter = 0 ; iter < cn1ClientTlsContextCount ; iter++) {
        if(strcmp(cn1ClientTlsRoots[iter], key) == 0) {
            /* An unstattable file keeps the cached context rather than failing:
             * the roots we already loaded are the ones this process has been
             * using, and a bundle that vanished for an instant mid-rotation is
             * not a reason to refuse every connection. The stamp is left alone
             * either way, so the next connect looks again. */
            if(!stamped || !cn1ClientTlsStamps[iter].valid
                    || cn1ClientTlsStampMatches(&cn1ClientTlsStamps[iter], &st)) {
                return cn1ClientTlsContexts[iter];
            }
            slot = iter;
            break;
        }
    }
    if(slot < 0 && cn1ClientTlsContextCount >= CN1_TLS_CONTEXT_SLOTS) {
        snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError),
                 "too many distinct TLS trust roots (limit %d)", CN1_TLS_CONTEXT_SLOTS);
        return 0;
    }
    if(strlen(key) >= sizeof(cn1ClientTlsRoots[0])) {
        snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "the CA path is too long");
        return 0;
    }
    if(!cn1ClientTlsInitialised) {
        SSL_library_init();
        SSL_load_error_strings();
        cn1ClientTlsInitialised = 1;
    }
    ctx = SSL_CTX_new(TLS_client_method());
    if(ctx == 0) {
        cn1ClientTlsRecordError("could not create a TLS context");
        return 0;
    }
    /* TLS 1.2 is the floor; everything below it is broken in ways not worth
     * carrying, and OpenSSL's defaults above it beat a hand-written cipher list
     * that goes stale. */
    SSL_CTX_set_min_proto_version(ctx, TLS1_2_VERSION);
    if(key[0] == 0) {
        if(SSL_CTX_set_default_verify_paths(ctx) != 1) {
            /* No system trust store. Refuse rather than fall back to trusting
             * everything: an unverified connection that looks encrypted is worse
             * than a plaintext one that looks plaintext. */
            cn1ClientTlsRecordError("no system CA store is available");
            SSL_CTX_free(ctx);
            return 0;
        }
    } else if(SSL_CTX_load_verify_locations(ctx, key, 0) != 1) {
        /* The caller named a CA bundle and it did not load. Falling back to the
         * system store would verify against roots the caller deliberately did not
         * choose, which is not what was asked for. */
        cn1ClientTlsRecordError("could not load the CA bundle");
        SSL_CTX_free(ctx);
        return 0;
    }
    SSL_CTX_set_verify(ctx, SSL_VERIFY_PEER, 0);
    /* BUILD FIRST, SWAP SECOND. Every failure above returns with the existing
     * entry untouched, so a rotation caught halfway -- the file replaced but not
     * yet readable, or briefly holding a truncated bundle -- leaves the old
     * context serving connections instead of emptying the slot and handing the
     * next caller a null. The stamp is only written for a context that loaded,
     * so the rebuild is retried until one does. */
    if(slot >= 0) {
        /* Drops OUR reference only. SSL_new took its own, so a handshake still
         * running against the old roots finishes on them and frees the context
         * when its SSL does. */
        SSL_CTX_free(cn1ClientTlsContexts[slot]);
    } else {
        slot = cn1ClientTlsContextCount;
        strcpy(cn1ClientTlsRoots[slot], key);
    }
    cn1ClientTlsContexts[slot] = ctx;
    if(stamped) {
        cn1ClientTlsStamps[slot].dev = st.st_dev;
        cn1ClientTlsStamps[slot].ino = st.st_ino;
        cn1ClientTlsStamps[slot].size = st.st_size;
        cn1ClientTlsStamps[slot].mtime = st.st_mtime;
        cn1ClientTlsStamps[slot].mtimeNs = CN1_TLS_MTIME_NS(st);
        /* valid LAST, so the fields it vouches for are all written. */
        cn1ClientTlsStamps[slot].valid = 1;
    } else {
        cn1ClientTlsStamps[slot].valid = 0;
    }
    if(slot == cn1ClientTlsContextCount) {
        /* The count LAST: a reader that sees it has already seen both writes above it. */
        cn1ClientTlsContextCount++;
    }
    return ctx;
}

/*
 * The caller gets a context it OWNS A REFERENCE TO, and must SSL_CTX_free it.
 *
 * Returning the cache's raw pointer was safe only while contexts were never
 * freed. Rotation made them mortal: between this unlock and the caller's
 * SSL_new, another thread can notice the same bundle changed, rebuild the slot
 * and drop the cache's reference -- which was the only one -- so the first
 * thread hands OpenSSL freed memory. Taking the reference here, under the same
 * mutex that guards the slot, closes the window at its only edge; the caller
 * releases it the moment SSL_new has taken its own.
 */
static SSL_CTX* cn1ClientTlsEnsureContext(const char* caFile) {
    SSL_CTX* ctx;
    /* Parked for the lookup-and-build and while queued for it: the holder stats the
     * CA bundle and may load it from disk (SSL_CTX_load_verify_locations). Nothing
     * Java runs under the mutex. IF_ATTACHED so a parked caller stays parked. On a
     * virtual thread this still blocks the host pthread, which is acceptable here:
     * the holder never waits on another virtual thread, so the wait is bounded by
     * file I/O and cannot wedge the hosts (unlike Object.wait in a handler). */
    CN1_YIELD_THREAD_IF_ATTACHED(cn1TlsTs);
    pthread_mutex_lock(&cn1ClientTlsMutex); // cn1-blocking: parked above; a holder may stat and load a CA bundle from disk
    ctx = cn1ClientTlsEnsureContextLocked(caFile);
    if(ctx != 0 && SSL_CTX_up_ref(ctx) != 1) {
        /* Cannot happen short of a corrupted refcount, and answering NULL fails
         * the connection rather than handing back a pointer we do not own. */
        cn1ClientTlsRecordError("could not retain the TLS context");
        ctx = 0;
    }
    pthread_mutex_unlock(&cn1ClientTlsMutex);
    CN1_RESUME_THREAD_IF_ATTACHED(cn1TlsTs);
    return ctx;
}

/*
 * Whether this host is an IP literal rather than a DNS name.
 *
 * inet_pton is the check, not a scan for dots and digits: "1.2.3.4.5" and
 * "999.1.1.1" look like addresses to a hand-rolled test and are not ones, and a
 * name wrongly treated as an address would be verified against IP SANs it can
 * never have. v6 is tried as well, with the brackets a URL may carry removed.
 */
static int cn1IsIpLiteral(const char* host) {
    struct in_addr v4;
    struct in6_addr v6;
    char trimmed[64];
    size_t length;
    if(host == NULL) {
        return 0;
    }
    if(inet_pton(AF_INET, host, &v4) == 1) {
        return 1;
    }
    length = strlen(host);
    if(length >= 2 && host[0] == '[' && host[length - 1] == ']') {
        if(length - 2 >= sizeof(trimmed)) {
            return 0;
        }
        memcpy(trimmed, host + 1, length - 2);
        trimmed[length - 2] = 0;
        return inet_pton(AF_INET6, trimmed, &v6) == 1;
    }
    return inet_pton(AF_INET6, host, &v6) == 1;
}

/*
 * The transport of a TLS handshake that travels INSIDE another protocol's
 * packets. SQL Server before TDS 8.0 negotiates encryption this way: every
 * handshake flight is the payload of TDS PRELOGIN packets, each under the
 * eight-byte TDS header, and when the handshake completes the framing stops and
 * the connection is ordinary TLS on the bare socket.
 *
 * One BIO does both halves, switched by `framed`, so the SSL keeps one transport
 * for its whole life and nothing has to be swapped under it at the moment the
 * handshake ends.
 *
 * The descriptor is non-blocking during the handshake, so every partial state
 * is kept here across a retry: a header that arrived in two pieces, a flight
 * that was only partly sent.
 */
struct cn1TunnelBio {
    int fd;
    int framed;
    int packetType;
    unsigned char header[8];    /* the inbound packet header being collected */
    int headerHave;
    int remaining;              /* payload bytes left in the inbound packet */
    unsigned char* pending;     /* a handshake flight, not yet framed */
    int pendingLength;
    int pendingCapacity;
    unsigned char* wire;        /* that flight framed, being sent */
    int wireLength;
    int wireSent;
};

#define CN1_TUNNEL_PACKET 4096

static int cn1TunnelWouldBlock(void) {
#ifdef _WIN32
    int err = WSAGetLastError();
    return err == WSAEWOULDBLOCK || err == WSAEINTR;
#else
    return errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR;
#endif
}

/* Sends what is framed and waiting. 1 when nothing is left, 0 when the socket
   would block (retry flagged), -1 on failure. */
static int cn1TunnelDrain(BIO* bio, struct cn1TunnelBio* t) {
    while(t->wireSent < t->wireLength) {
        int sent = (int)send(t->fd, (const char*)t->wire + t->wireSent,
                             (size_t)(t->wireLength - t->wireSent), 0);
        if(sent <= 0) {
            if(sent < 0 && cn1TunnelWouldBlock()) {
                BIO_set_retry_write(bio);
                return 0;
            }
            return -1;
        }
        t->wireSent += sent;
    }
    t->wireLength = 0;
    t->wireSent = 0;
    return 1;
}

/* Frames the collected flight as one TDS message and sends it. */
static int cn1TunnelFlush(BIO* bio, struct cn1TunnelBio* t) {
    BIO_clear_retry_flags(bio);
    if(t->wireLength == 0 && t->pendingLength > 0) {
        int payload = CN1_TUNNEL_PACKET - 8;
        int packets = (t->pendingLength + payload - 1) / payload;
        int total = t->pendingLength + packets * 8;
        int at = 0;
        int out = 0;
        int id = 1;
        unsigned char* framed = (unsigned char*)malloc((size_t)total);
        if(framed == 0) {
            return -1;
        }
        while(at < t->pendingLength) {
            int chunk = t->pendingLength - at;
            if(chunk > payload) {
                chunk = payload;
            }
            framed[out] = (unsigned char)t->packetType;
            framed[out + 1] = (unsigned char)(at + chunk == t->pendingLength ? 1 : 0);
            framed[out + 2] = (unsigned char)((chunk + 8) >> 8);
            framed[out + 3] = (unsigned char)(chunk + 8);
            framed[out + 4] = 0;
            framed[out + 5] = 0;
            framed[out + 6] = (unsigned char)id++;
            framed[out + 7] = 0;
            memcpy(framed + out + 8, t->pending + at, (size_t)chunk);
            out += chunk + 8;
            at += chunk;
        }
        free(t->wire);
        t->wire = framed;
        t->wireLength = total;
        t->wireSent = 0;
        t->pendingLength = 0;
    }
    return cn1TunnelDrain(bio, t);
}

static int cn1TunnelWrite(BIO* bio, const char* data, int length) {
    struct cn1TunnelBio* t = (struct cn1TunnelBio*)BIO_get_data(bio);
    BIO_clear_retry_flags(bio);
    if(t == 0 || data == 0 || length <= 0) {
        return 0;
    }
    if(!t->framed) {
        int sent = (int)send(t->fd, data, (size_t)length, 0);
        if(sent < 0 && cn1TunnelWouldBlock()) {
            BIO_set_retry_write(bio);
        }
        return sent;
    }
    if(length > t->pendingCapacity - t->pendingLength) {
        int wanted;
        if(length > INT_MAX / 2 - t->pendingLength) {
            return -1;
        }
        wanted = (t->pendingLength + length) * 2;
        unsigned char* grown = (unsigned char*)realloc(t->pending, (size_t)wanted);
        if(grown == 0) {
            return -1;
        }
        t->pending = grown;
        t->pendingCapacity = wanted;
    }
    memcpy(t->pending + t->pendingLength, data, (size_t)length);
    t->pendingLength += length;
    return length;
}

static int cn1TunnelRead(BIO* bio, char* data, int length) {
    struct cn1TunnelBio* t = (struct cn1TunnelBio*)BIO_get_data(bio);
    int got;
    BIO_clear_retry_flags(bio);
    if(t == 0 || data == 0 || length <= 0) {
        return 0;
    }
    if(!t->framed) {
        got = (int)recv(t->fd, data, (size_t)length, 0);
        if(got < 0 && cn1TunnelWouldBlock()) {
            BIO_set_retry_read(bio);
        }
        return got;
    }
    /* Nothing is read while a flight of ours is unsent: the peer answers what
       it has received, and OpenSSL asks for the flush itself only where its
       state machine knows a flight ended. */
    if(t->pendingLength > 0 || t->wireLength > 0) {
        int flushed = cn1TunnelFlush(bio, t);
        if(flushed <= 0) {
            return -1;
        }
    }
    while(t->remaining == 0) {
        int total;
        while(t->headerHave < 8) {
            got = (int)recv(t->fd, (char*)t->header + t->headerHave,
                            (size_t)(8 - t->headerHave), 0);
            if(got <= 0) {
                if(got < 0 && cn1TunnelWouldBlock()) {
                    BIO_set_retry_read(bio);
                    return -1;
                }
                return got;
            }
            t->headerHave += got;
        }
        total = (t->header[2] << 8) | t->header[3];
        t->headerHave = 0;
        if(total < 8) {
            return -1;
        }
        t->remaining = total - 8;
    }
    got = (int)recv(t->fd, data, (size_t)(length < t->remaining ? length : t->remaining), 0);
    if(got < 0 && cn1TunnelWouldBlock()) {
        BIO_set_retry_read(bio);
        return -1;
    }
    if(got > 0) {
        t->remaining -= got;
    }
    return got;
}

static long cn1TunnelCtrl(BIO* bio, int command, long number, void* pointer) {
    struct cn1TunnelBio* t = (struct cn1TunnelBio*)BIO_get_data(bio);
    (void)number;
    switch(command) {
        case BIO_CTRL_FLUSH:
            if(t == 0 || !t->framed) {
                return 1;
            }
            return cn1TunnelFlush(bio, t) == 1 ? 1 : -1;
        case BIO_C_GET_FD:
            /* SSL_get_fd asks here, and the read and write paths wait on its
               answer when the socket would block. */
            if(t == 0) {
                return -1;
            }
            if(pointer != 0) {
                *(int*)pointer = t->fd;
            }
            return t->fd;
        case BIO_CTRL_GET_CLOSE:
        case BIO_CTRL_SET_CLOSE:
        case BIO_CTRL_DUP:
            return 1;
        default:
            return 0;
    }
}

static int cn1TunnelCreate(BIO* bio) {
    BIO_set_init(bio, 1);
    return 1;
}

/* The socket is not this BIO's to close: Tcp owns it, as with SSL_set_fd. */
static int cn1TunnelDestroy(BIO* bio) {
    struct cn1TunnelBio* t = bio == 0 ? 0 : (struct cn1TunnelBio*)BIO_get_data(bio);
    if(t != 0) {
        free(t->pending);
        free(t->wire);
        free(t);
        BIO_set_data(bio, 0);
    }
    return 1;
}

static BIO_METHOD* cn1TunnelMethod = 0;

/* Under cn1ClientTlsMutex: the method table is built once and never freed. */
static BIO_METHOD* cn1TunnelEnsureMethod(void) {
    /* Parked while queued: cn1ClientTlsEnsureContext holds this mutex across disk I/O. */
    CN1_YIELD_THREAD_IF_ATTACHED(cn1TlsTs);
    pthread_mutex_lock(&cn1ClientTlsMutex); // cn1-blocking: parked above; the other holder may stat and load a CA bundle from disk
    if(cn1TunnelMethod == 0) {
        BIO_METHOD* method = BIO_meth_new(BIO_get_new_index() | BIO_TYPE_SOURCE_SINK
                                          | BIO_TYPE_DESCRIPTOR, "cn1 tds tunnel");
        if(method != 0) {
            BIO_meth_set_write(method, cn1TunnelWrite);
            BIO_meth_set_read(method, cn1TunnelRead);
            BIO_meth_set_ctrl(method, cn1TunnelCtrl);
            BIO_meth_set_create(method, cn1TunnelCreate);
            BIO_meth_set_destroy(method, cn1TunnelDestroy);
            cn1TunnelMethod = method;
        }
    }
    pthread_mutex_unlock(&cn1ClientTlsMutex);
    CN1_RESUME_THREAD_IF_ATTACHED(cn1TlsTs);
    return cn1TunnelMethod;
}

/* tunnelType < 0 is a handshake on the bare socket; otherwise it travels in
   TDS packets of that type. */
static JAVA_LONG cn1ClientTlsStart(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost, int tunnelType, JAVA_OBJECT alpn) {
    SSL_CTX* ctx;
    SSL* ssl;
    char* h;
    const char* ca;
    int fd = handle <= 0 ? -1 : (int)(handle - 1);
    int rc;
    if(fd < 0) {
        snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "the socket is closed");
        return 0;
    }
    /* stringToUTF8 hands back THIS THREAD'S single scratch buffer, and the next
     * conversion frees and reallocates it. The host has to be copied before the
     * CA path is converted; using it afterwards is a use-after-free that presents
     * as a wild pointer somewhere else entirely. */
    {
        const char* tmp = host == JAVA_NULL ? 0 : stringToUTF8(threadStateData, host);
        if(tmp == 0) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError),
                     "no host name to verify against");
            return 0;
        }
        h = strdup(tmp);
        if(h == 0) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "out of memory");
            return 0;
        }
    }
    ca = caFile == JAVA_NULL ? 0 : stringToUTF8(threadStateData, caFile);
    ctx = cn1ClientTlsEnsureContext(ca);
    if(ctx == 0) {
        free(h);
        return 0;
    }
    ssl = SSL_new(ctx);
    /* Done with OUR reference either way: on success the SSL took one of its own
     * and outlives the cache entry if that entry is rotated away underneath it,
     * and on failure there is nothing to keep it for. Released here rather than
     * on each of the exits below, so a later error path cannot forget it. */
    SSL_CTX_free(ctx);
    ctx = 0;
    if(ssl == 0) {
        cn1ClientTlsRecordError("could not create a TLS session");
        free(h);
        return 0;
    }
    if(tunnelType < 0) {
        SSL_set_fd(ssl, fd);
    } else {
        BIO_METHOD* method = cn1TunnelEnsureMethod();
        BIO* bio = method == 0 ? 0 : BIO_new(method);
        struct cn1TunnelBio* t = bio == 0 ? 0
                : (struct cn1TunnelBio*)calloc(1, sizeof(struct cn1TunnelBio));
        if(t == 0) {
            if(bio != 0) {
                BIO_free(bio);
            }
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "out of memory");
            SSL_free(ssl);
            free(h);
            return 0;
        }
        t->fd = fd;
        t->framed = 1;
        t->packetType = tunnelType;
        BIO_set_data(bio, t);
        SSL_set_bio(ssl, bio, bio);
        /* A server that tunnels the handshake does not speak TLS 1.3 this way;
           TDS 8.0, which does, starts TLS on the bare socket. */
        SSL_set_max_proto_version(ssl, TLS1_2_VERSION);
    }
    /* A write that answers WANT_WRITE is retried after a park, and the Java array
       it reads from is looked up again then: the retry must not be refused for
       arriving with a pointer OpenSSL has not seen before. */
    SSL_set_mode(ssl, SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER);
    SSL_set_tlsext_host_name(ssl, h);
    /* ALPN, when the protocol names one (TDS 8.0 asks for "tds/8.0"). The CA
     * path above is no longer needed, so the thread's scratch buffer is free to
     * hold this conversion. The wire form is each name behind its length byte. */
    unsigned char wire[256];
    size_t alpnLength = 0;
    if(alpn != JAVA_NULL) {
        const char* name = stringToUTF8(threadStateData, alpn);
        size_t len = name == 0 ? 0 : strlen(name);
        if(len == 0 || len > 255) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "an ALPN protocol name is 1 to 255 bytes");
            SSL_free(ssl);
            free(h);
            return 0;
        }
        wire[0] = (unsigned char)len;
        memcpy(wire + 1, name, len);
        alpnLength = len;
        /* Returns 0 on success, unlike the rest of OpenSSL. */
        if(SSL_set_alpn_protos(ssl, wire, (unsigned int)(len + 1)) != 0) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError), "ALPN could not be set");
            SSL_free(ssl);
            free(h);
            return 0;
        }
    }
    /* The name check. Without it a valid certificate for any other host would
     * pass, which is most of what TLS is for here.
     *
     * An IP literal takes a DIFFERENT call. SSL_set1_host matches DNS names and
     * does not look at iPAddress subjectAltNames at all, so a database URL naming
     * a host by address failed verification against a certificate that correctly
     * carried the IP -- after packaging only, since the Java SE arm checks both.
     * X509_VERIFY_PARAM_set1_ip_asc is the IP half of the same door. */
    /* verifyHost is false only for sslmode=verify-ca, where the caller named a
     * private trust root of its own (Database refuses verify-ca without one) and
     * asked for the chain to be checked but not the name: a development
     * container's generated certificate names no host anyone connects by. The
     * chain is still verified -- SSL_VERIFY_PEER is set on the context. */
    if(!verifyHost) {
        /* SNI above is still sent; only the name match is skipped. */
    } else if(cn1IsIpLiteral(h)) {
        if(X509_VERIFY_PARAM_set1_ip_asc(SSL_get0_param(ssl), h) != 1) {
            cn1ClientTlsRecordError("could not set the expected peer address");
            SSL_free(ssl);
            free(h);
            return 0;
        }
    } else if(SSL_set1_host(ssl, h) != 1) {
        cn1ClientTlsRecordError("could not set the expected host name");
        SSL_free(ssl);
        free(h);
        return 0;
    }
    /*
     * BOUNDED, because the peer chooses how long this takes. SSL_connect on a
     * blocking descriptor waits for as long as the other end cares to make it:
     * connectTimeout was spent reaching the port, and a peer that accepts TCP and
     * then stops talking parks the calling thread for good. Every handler opening
     * a database connection to a partially failed host does the same, and the
     * worker pool is bounded, so the server stops serving anything.
     *
     * The budget is TOTAL rather than per read: SO_RCVTIMEO bounds one read and
     * OpenSSL does several here, so a peer delivering a byte just inside each
     * window never trips it -- which is the whole argument the inbound handshake
     * settled, and this is that same loop rather than a second answer to it.
     * Zero or less leaves the old unbounded behaviour, and so does Windows, which
     * has no poll here.
     */
#if !defined(_WIN32)
    {
        /* The helper yields around its own syscalls, as the loop below the
           budget check does. */
        long long budget = cn1ClientTlsHandshakeBudget();
        /* ALWAYS the waiting loop, even unbounded: the descriptor is
           non-blocking (cn1_backend_net.c leaves it so), and a bare SSL_connect
           on it answers WANT_READ at the first round trip. "No bound" is a
           budget of about 35 years rather than a second code path. */
        rc = cn1BackendTlsHandshakeWithin(ssl, SSL_get_fd(ssl),
                                          budget > 0 ? budget : (1LL << 40), 1);
    }
#else
    CN1_YIELD_THREAD;
    rc = SSL_connect(ssl);
    CN1_RESUME_THREAD;
#endif
    free(h);
    if(rc == 1 && tunnelType >= 0) {
        /* The handshake is over and so is the framing: from here the TLS
           records go to the socket as they are. */
        struct cn1TunnelBio* t = (struct cn1TunnelBio*)BIO_get_data(SSL_get_rbio(ssl));
        if(t == 0 || t->pendingLength > 0 || t->wireLength > 0 || t->remaining > 0 || t->headerHave > 0) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError),
                     "the tunnelled handshake ended mid-packet");
            SSL_free(ssl);
            return 0;
        }
        t->framed = 0;
    }
    if(rc != 1) {
        long verify = SSL_get_verify_result(ssl);
        if(verify != X509_V_OK) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError),
                     "certificate rejected: %s", X509_verify_cert_error_string(verify));
        } else {
            cn1ClientTlsRecordError("handshake failed");
        }
        SSL_free(ssl);
        return 0;
    }
    /* A protocol that asked for ALPN needs the server to have chosen it: an
       endpoint that ignored the extension (a TLS terminator, a server that does
       not speak it) is not the protocol this connection is for. */
    if(alpnLength > 0) {
        const unsigned char* chosen = 0;
        unsigned int chosenLength = 0;
        SSL_get0_alpn_selected(ssl, &chosen, &chosenLength);
        if(chosenLength != alpnLength || memcmp(chosen, wire + 1, alpnLength) != 0) {
            snprintf(cn1ClientTlsError, sizeof(cn1ClientTlsError),
                     "the server did not select ALPN protocol %.*s", (int)alpnLength, (const char*)(wire + 1));
            SSL_free(ssl);
            return 0;
        }
    }
    return (JAVA_LONG)(intptr_t)ssl;
}

JAVA_LONG com_codename1_backend_Tcp_startTlsImpl___long_java_lang_String_java_lang_String_boolean_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost) {
    return cn1ClientTlsStart(threadStateData, handle, host, caFile, verifyHost, -1, JAVA_NULL);
}

JAVA_LONG com_codename1_backend_Tcp_startTlsAlpnImpl___long_java_lang_String_java_lang_String_boolean_java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost, JAVA_OBJECT alpn) {
    return cn1ClientTlsStart(threadStateData, handle, host, caFile, verifyHost, -1, alpn);
}

JAVA_LONG com_codename1_backend_Tcp_startTlsTunnelledImpl___long_java_lang_String_java_lang_String_boolean_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost, JAVA_INT packetType) {
    return cn1ClientTlsStart(threadStateData, handle, host, caFile, verifyHost, packetType & 0xff, JAVA_NULL);
}

JAVA_OBJECT com_codename1_backend_Tcp_tlsErrorImpl___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    {
        const char* text = cn1ClientTlsError[0] ? cn1ClientTlsError : "unknown TLS failure";
        return newStringFromUtf8Len(threadStateData, text, (int)strlen(text));
    }
}

JAVA_INT com_codename1_backend_Tcp_tlsReadImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG session, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    SSL* ssl = (SSL*)(intptr_t)session;
    JAVA_ARRAY_BYTE* data;
    int n;
    if(ssl == 0 || buffer == JAVA_NULL) {
        return -2;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
#if !defined(_WIN32)
    {
        long long deadline = -1;
        for(;;) {
            /* Per attempt: the error queue is the host thread's, and other
               virtual threads ran on it while this one was parked. */
            ERR_clear_error();
            n = SSL_read(ssl, (char*)&data[offset], (int)length);
            if(n > 0 || !cn1ClientTlsAwait(ssl, n, SO_RCVTIMEO, &deadline)) {
                break;
            }
            data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
        }
    }
#else
    n = SSL_read(ssl, (char*)&data[offset], (int)length);
#endif
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    if(n > 0) {
        return (JAVA_INT)n;
    }
    /* A clean close_notify is end of stream, not an error; anything else is. */
    if(SSL_get_error(ssl, n) == SSL_ERROR_ZERO_RETURN) {
        return -1;
    }
    return -2;
}

JAVA_INT com_codename1_backend_Tcp_tlsWriteImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG session, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    SSL* ssl = (SSL*)(intptr_t)session;
    JAVA_ARRAY_BYTE* data;
    int written = 0;
    if(ssl == 0 || buffer == JAVA_NULL) {
        return -2;
    }
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    /* SSL_write can return a short count, and the caller checks for the full
     * length, so the loop is here rather than in Java. */
    while(written < (int)length) {
        int n;
        CN1_YIELD_THREAD;
#if !defined(_WIN32)
        {
            long long deadline = -1;
            for(;;) {
                ERR_clear_error();
                n = SSL_write(ssl, (char*)&data[offset + written], (int)length - written);
                if(n > 0 || !cn1ClientTlsAwait(ssl, n, SO_SNDTIMEO, &deadline)) {
                    break;
                }
                data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
            }
        }
#else
        n = SSL_write(ssl, (char*)&data[offset + written], (int)length - written);
#endif
        CN1_RESUME_THREAD;
        CN1_KEEP_ALIVE(buffer);
        if(n <= 0) {
            return -2;
        }
        written += n;
    }
    return (JAVA_INT)written;
}

/*
 * Frees a session WITHOUT touching its descriptor.
 *
 * For the one case where a close raced a handshake that had just succeeded: the
 * descriptor is already closed and its number may belong to another connection
 * by now, so SSL_shutdown here would write TLS bytes into somebody else's
 * socket. There is nothing to tell the peer either -- the socket it was talking
 * on is gone.
 */
void com_codename1_backend_Tcp_tlsDiscardImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
    SSL* ssl = (SSL*)(intptr_t)session;
    if(ssl == 0) {
        return;
    }
    SSL_free(ssl);
}

void com_codename1_backend_Tcp_tlsCloseImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
    SSL* ssl = (SSL*)(intptr_t)session;
    if(ssl == 0) {
        return;
    }
    /* One shutdown attempt: the descriptor is closed right after this, so waiting
     * for the peer's close_notify would only delay it. */
    SSL_shutdown(ssl);
    SSL_free(ssl);
}

/* The chain the server sent, leaf first, as DER certificates end to end; NULL
   when there is none. SSL_get_peer_cert_chain on the client side includes the
   leaf. */
JAVA_OBJECT com_codename1_backend_Tcp_tlsPeerChainImpl___long_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
    SSL* ssl = (SSL*)(intptr_t)session;
    STACK_OF(X509)* chain;
    int count, iter, total = 0, at = 0;
    JAVA_OBJECT arr;
    if(ssl == NULL) {
        return JAVA_NULL;
    }
    chain = SSL_get_peer_cert_chain(ssl);
    if(chain == NULL) {
        return JAVA_NULL;
    }
    count = sk_X509_num(chain);
    for(iter = 0; iter < count; iter++) {
        int length = i2d_X509(sk_X509_value(chain, iter), NULL);
        if(length <= 0 || total > 0x7fffffff - length) {
            return JAVA_NULL;
        }
        total += length;
    }
    if(total == 0) {
        return JAVA_NULL;
    }
    arr = allocArray(threadStateData, total, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    for(iter = 0; iter < count; iter++) {
        unsigned char* p = (unsigned char*)(JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA((JAVA_ARRAY)arr) + at;
        at += i2d_X509(sk_X509_value(chain, iter), &p);
    }
    return arr;
}

#else /* CN1_BACKEND_NO_TLS */

JAVA_LONG com_codename1_backend_Tcp_startTlsImpl___long_java_lang_String_java_lang_String_boolean_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost) {
    return 0;
}

JAVA_LONG com_codename1_backend_Tcp_startTlsTunnelledImpl___long_java_lang_String_java_lang_String_boolean_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost, JAVA_INT packetType) {
    return 0;
}

JAVA_LONG com_codename1_backend_Tcp_startTlsAlpnImpl___long_java_lang_String_java_lang_String_boolean_java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT host, JAVA_OBJECT caFile, JAVA_BOOLEAN verifyHost, JAVA_OBJECT alpn) {
    return 0;
}

JAVA_OBJECT com_codename1_backend_Tcp_tlsErrorImpl___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    return newStringFromCString(threadStateData,
            "this binary was built without TLS (CN1_BACKEND_HTTPS=0)");
}

JAVA_INT com_codename1_backend_Tcp_tlsReadImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG session, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    return -2;
}

JAVA_INT com_codename1_backend_Tcp_tlsWriteImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG session, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    return -2;
}

void com_codename1_backend_Tcp_tlsCloseImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
}

void com_codename1_backend_Tcp_tlsDiscardImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
}

JAVA_OBJECT com_codename1_backend_Tcp_tlsPeerChainImpl___long_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG session) {
    return JAVA_NULL;
}

#endif
