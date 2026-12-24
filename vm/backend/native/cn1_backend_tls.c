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
 * Server-side TLS on OpenSSL.
 *
 * One SSL_CTX for the process (it holds the certificate and the session cache) and
 * one SSL per connection. The handshake runs on the worker that picks the
 * connection up, where the descriptor is already blocking -- doing it on the
 * reactor thread would block every other connection behind one slow client.
 *
 * TLS 1.2 is the floor. Everything below it is broken in ways that are not worth
 * carrying, and OpenSSL's defaults above that are better than a hand-written
 * cipher list that goes stale.
 */
#include "cn1_globals.h"
#include "cn1_virtual_thread.h"
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#ifndef _WIN32
#include <unistd.h> /* CN1_RESUME_THREAD expands to usleep */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <time.h>
#include <pthread.h>
#include <sys/socket.h>
#endif
#include <openssl/ssl.h>
#include <openssl/err.h>

static int cn1TlsInitialised = 0;

/*
 * ALPN. HTTP/2 over TLS is only ever reached this way -- there is no upgrade
 * handshake for h2 over TLS, so a server that does not advertise "h2" here will
 * never speak it however complete the rest of its implementation is.
 *
 * The wire format is a list of length-prefixed names. h2 is offered first so a
 * client that supports both gets it; http/1.1 stays in the list because most
 * clients still ask for it and a server that only offers h2 refuses them.
 */
static const unsigned char CN1_ALPN_BOTH[] = { 2, 'h', '2', 8, 'h', 't', 't', 'p', '/', '1', '.', '1' };
static const unsigned char CN1_ALPN_HTTP11[] = { 8, 'h', 't', 't', 'p', '/', '1', '.', '1' };
/* The h2 policy travels in the callback's own arg rather than in a variable
   beside it: a process that serves two TLS ports had the second createContext
   overwrite the first one's setting, and every context shares this callback, so
   a server built for http/1.1 could start negotiating h2 (or stop offering it)
   because of an unrelated server elsewhere in the same process. */

static int cn1AlpnSelect(SSL* ssl, const unsigned char** out, unsigned char* outlen,
                         const unsigned char* in, unsigned int inlen, void* arg) {
    int offerH2 = (int)(intptr_t)arg;
    const unsigned char* offered = offerH2 ? CN1_ALPN_BOTH : CN1_ALPN_HTTP11;
    unsigned int offeredLen = offerH2 ? (unsigned int)sizeof(CN1_ALPN_BOTH)
                                      : (unsigned int)sizeof(CN1_ALPN_HTTP11);
    (void)ssl;
    if(SSL_select_next_proto((unsigned char**)out, outlen, offered, offeredLen, in, inlen)
            != OPENSSL_NPN_NEGOTIATED) {
        /* No overlap. NOACK rather than ALERT_FATAL: a client that offered only
           protocols we do not speak still gets a working http/1.1 connection,
           which is what it would have had with no ALPN at all. */
        return SSL_TLSEXT_ERR_NOACK;
    }
    return SSL_TLSEXT_ERR_OK;
}

JAVA_LONG com_codename1_backend_Tls_createContextImpl___java_lang_String_java_lang_String_boolean_R_long(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT certPath, JAVA_OBJECT keyPath, JAVA_BOOLEAN offerHttp2) {
    SSL_CTX* ctx;
    char* cert;
    const char* key;
    if(certPath == JAVA_NULL || keyPath == JAVA_NULL) {
        return 0;
    }
    if(!cn1TlsInitialised) {
        SSL_library_init();
        SSL_load_error_strings();
        cn1TlsInitialised = 1;
    }
    /* stringToUTF8 hands back this thread's scratch buffer, so the first path is
       copied before the second conversion overwrites it. */
    {
        const char* tmp = stringToUTF8(threadStateData, certPath);
        if(tmp == NULL) {
            return 0;
        }
        cert = strdup(tmp);
        /* Checked like every other failure on this path: free(NULL) is harmless,
           so the only consequence of skipping it was handing a null filename to
           SSL_CTX_use_certificate_chain_file, which opens it -- a crash inside
           OpenSSL in place of the context-creation failure this returns. */
        if(cert == NULL) {
            return 0;
        }
    }
    key = stringToUTF8(threadStateData, keyPath);
    if(key == NULL) {
        free(cert);
        return 0;
    }
    ctx = SSL_CTX_new(TLS_server_method());
    if(ctx == NULL) {
        free(cert);
        return 0;
    }
    SSL_CTX_set_min_proto_version(ctx, TLS1_2_VERSION);
#ifdef SSL_OP_NO_RENEGOTIATION
    /* No TLS 1.2 renegotiation. A client-started one makes SSL_write want a READ
       while the socket stays writable, so a pool connection parked for write
       readiness would wake to no progress for as long as the peer withheld its
       half; it is also a known CPU-exhaustion lever. TLS 1.3 has none. */
    SSL_CTX_set_options(ctx, SSL_OP_NO_RENEGOTIATION);
#endif
    SSL_CTX_set_alpn_select_cb(ctx, cn1AlpnSelect,
            (void*)(intptr_t)(offerHttp2 ? 1 : 0));
    /* The handshake and the record layer both want to retry on a partial write
       with a moved buffer; without this OpenSSL refuses and the connection dies
       on a large response. */
    SSL_CTX_set_mode(ctx, SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER | SSL_MODE_AUTO_RETRY);
    if(SSL_CTX_use_certificate_chain_file(ctx, cert) != 1 ||
       SSL_CTX_use_PrivateKey_file(ctx, key, SSL_FILETYPE_PEM) != 1 ||
       SSL_CTX_check_private_key(ctx) != 1) {
        SSL_CTX_free(ctx);
        free(cert);
        return 0;
    }
    free(cert);
    return (JAVA_LONG)(intptr_t)ctx;
}

JAVA_VOID com_codename1_backend_Tls_freeContextImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL_CTX* ctx = (SSL_CTX*)(intptr_t)handle;
    if(ctx != NULL) {
        SSL_CTX_free(ctx);
    }
}

#ifndef _WIN32
/* Milliseconds on a clock that does not move when the system clock is set. */
static long long cn1TlsNowMillis(void) {
    struct timespec ts;
#ifdef CLOCK_MONOTONIC
    if(clock_gettime(CLOCK_MONOTONIC, &ts) == 0) {
        return (long long)ts.tv_sec * 1000LL + ts.tv_nsec / 1000000LL;
    }
#endif
    return (long long)time(NULL) * 1000LL;
}

/*
 * Runs the handshake with a TOTAL time budget.
 *
 * SO_RCVTIMEO bounds one read, and OpenSSL does several inside SSL_accept: a
 * client that delivers a byte just inside each timeout never causes one, so a
 * single blocking SSL_accept could be held open for as long as the client cared
 * to drip-feed it. That is slowloris against the handshake, and it is worse than
 * the request-head version it mirrors, because the head's wall-clock deadline is
 * only armed once the handshake has finished -- and a TLS handshake occupies a
 * worker for its whole duration, so workerCount of these starve every legitimate
 * connection. Unauthenticated, and a few hundred bytes each.
 *
 * So the descriptor goes non-blocking for the handshake and the wait happens
 * here, against a deadline that does not restart. Blocking is restored before
 * returning, because Tls.readImpl maps WANT_READ to a hard error and the rest of
 * the connection's life depends on a blocking descriptor.
 */
/*
 * Shared with the OUTBOUND client in cn1_backend_tlsclient.c, which has the same
 * problem and must not grow a second copy of the answer: `connecting` picks
 * SSL_connect over SSL_accept and nothing else differs. Not static for that
 * reason; the client declares it itself rather than through a header, because
 * this file is REMOVED in the no-TLS build while the client file stays and is
 * stubbed -- so the reference has to disappear with the client's own TLS code,
 * which it does, both being inside CN1_BACKEND_NO_TLS.
 */
/* Below, beside the read and write paths that need them. */
static int cn1TlsAttachLock(SSL* ssl);
static int cn1TlsNonBlocking(int fd);

/* Defined in cn1_backend_server.c: parks a virtual thread, polls anywhere else. */
int cn1BackendAwaitFd(int fd, int events, long long deadline);
long long cn1BackendDeadline(long long millis);

int cn1BackendTlsHandshakeWithin(SSL* ssl, int fd, long long budgetMillis,
                                 int connecting) {
    long long deadline = cn1TlsNowMillis() + budgetMillis;
    int flags = fcntl(fd, F_GETFL, 0);
    int restored;
    int out = 0;
    if(flags < 0 || fcntl(fd, F_SETFL, flags | O_NONBLOCK) < 0) {
        /* Cannot bound it; the old behaviour is still the best answer available,
           and it is what every other Windows-or-unsupported path here does. */
        CN1_YIELD_THREAD;
        out = connecting ? SSL_connect(ssl) : SSL_accept(ssl);
        CN1_RESUME_THREAD;
        return out;
    }
    for(;;) {
        int err;
        long long remaining;
        int polled;
        CN1_YIELD_THREAD;
        /* Emptied before every attempt: the error queue is per OS thread, and a
           virtual thread that parked below shares its host's with every other
           virtual thread that ran meanwhile -- SSL_get_error reads it first. */
        ERR_clear_error();
        out = connecting ? SSL_connect(ssl) : SSL_accept(ssl);
        /* Classified BEFORE the resume, which can hand the host to another
           virtual thread (the collector's backpressure) and so to its errors. */
        err = out == 1 ? SSL_ERROR_NONE : SSL_get_error(ssl, out);
        CN1_RESUME_THREAD;
        if(out == 1) {
            break;
        }
        if(err != SSL_ERROR_WANT_READ && err != SSL_ERROR_WANT_WRITE) {
            break;
        }
        remaining = deadline - cn1TlsNowMillis();
        if(remaining <= 0) {
            out = 0;                  /* out of time: an unfinished handshake */
            break;
        }
        /* A virtual thread PARKS here, on its host's poller, rather than holding
           the host for the peer's round trips; any other thread polls as before.
           Both honour the same budget, which the helper takes on its own clock. */
        CN1_YIELD_THREAD;
        polled = cn1BackendAwaitFd(fd, err == SSL_ERROR_WANT_READ ? 1 : 2,
                                   cn1BackendDeadline(remaining));
        CN1_RESUME_THREAD;
        if(polled <= 0) {
            out = 0;                  /* the budget expired inside the wait, or it failed */
            break;
        }
    }
    restored = fcntl(fd, F_SETFL, flags);
    if(restored < 0 && out == 1) {
        /* A session whose descriptor cannot go back to blocking would fail its
           first read instead, with no explanation attached. */
        return 0;
    }
    return out;
}
#endif

/* Runs the handshake. Returns the session handle, or 0. */
JAVA_LONG com_codename1_backend_Tls_acceptImpl___long_int_long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctxHandle, JAVA_INT fd, JAVA_LONG budgetMillis) {
    SSL_CTX* ctx = (SSL_CTX*)(intptr_t)ctxHandle;
    SSL* ssl;
    int rc;
    if(ctx == NULL || fd < 0) {
        return 0;
    }
    ssl = SSL_new(ctx);
    if(ssl == NULL) {
        return 0;
    }
    if(SSL_set_fd(ssl, fd) != 1) {
        SSL_free(ssl);
        return 0;
    }
#ifndef _WIN32
    /* Reads and writes wait outside OpenSSL (see cn1TlsAwait), so a write is
       retried after WANT_WRITE -- possibly with the Java array moved by the
       collector in between, which OpenSSL refuses unless told it is fine. */
    SSL_set_mode(ssl, SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER);
    if(!cn1TlsAttachLock(ssl)) {
        SSL_free(ssl);
        return 0;
    }
    if(budgetMillis > 0) {
        rc = cn1BackendTlsHandshakeWithin(ssl, (int)fd, (long long)budgetMillis, 0);
    } else {
        CN1_YIELD_THREAD;
        rc = SSL_accept(ssl);
        CN1_RESUME_THREAD;
    }
#else
    /* Unbounded here, as it has always been: this platform has no poll and no
       socket timeout in this backend either -- ServerSocket.setTimeoutImpl and
       awaitReadableImpl both answer -1 -- so there is nothing to bound it
       against and nothing it would make worse. */
    CN1_YIELD_THREAD;
    rc = SSL_accept(ssl);
    CN1_RESUME_THREAD;
#endif
    if(rc != 1) {
        /* A failed handshake is ordinary traffic -- a scanner, a client with no
           common cipher, a plaintext request to an https port. Drain the error
           queue so it cannot be misattributed to the next connection on this
           thread. */
        ERR_clear_error();
        SSL_free(ssl);
        return 0;
    }
#ifndef _WIN32
    /* Non-blocking for the rest of the session, in pool mode and on virtual
       threads alike: the lock above may only be held for one call, never for a
       sleep in the kernel, so every wait happens in cn1TlsAwait instead. */
    if(!cn1TlsNonBlocking((int)fd)) {
        SSL_free(ssl);
        return 0;
    }
#endif
    return (JAVA_LONG)(intptr_t)ssl;
}

/*
 * A STEPWISE handshake, for a pool server that must not hold a worker while a
 * client takes its time: beginImpl prepares the session on a non-blocking
 * descriptor, and stepImpl advances it as far as the bytes that have arrived
 * allow. 1 is done, 2 is "waiting for the client" -- the caller hands the
 * descriptor back to its poller and calls again when it is readable -- and 0 is
 * failure. A session that is abandoned is released with closeImpl.
 *
 * acceptImpl blocks a worker for up to the whole budget, which is the right
 * shape on a virtual thread (it parks) and the wrong one on a pool: a client that
 * connects and says nothing -- a scanner, a load balancer probe, a mobile radio
 * waking up -- held a worker for every second of it.
 */
JAVA_LONG com_codename1_backend_Tls_beginImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctxHandle, JAVA_INT fd) {
#ifndef _WIN32
    SSL_CTX* ctx = (SSL_CTX*)(intptr_t)ctxHandle;
    SSL* ssl;
    if(ctx == NULL || fd < 0) {
        return 0;
    }
    ssl = SSL_new(ctx);
    if(ssl == NULL) {
        return 0;
    }
    if(SSL_set_fd(ssl, fd) != 1) {
        SSL_free(ssl);
        return 0;
    }
    SSL_set_mode(ssl, SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER);
    if(!cn1TlsAttachLock(ssl) || !cn1TlsNonBlocking((int)fd)) {
        SSL_free(ssl);
        return 0;
    }
    SSL_set_accept_state(ssl);
    return (JAVA_LONG)(intptr_t)ssl;
#else
    return 0;
#endif
}

JAVA_INT com_codename1_backend_Tls_stepImpl___long_long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_LONG budgetMillis) {
#ifndef _WIN32
    SSL* ssl = (SSL*)(intptr_t)handle;
    int out;
    int err;
    /* Never waits, for reads OR writes. A write that would block is the
       server's flight not fitting the send buffer, and a client that holds its
       receive window shut keeps it that way -- so it is the client's pace after
       all, and polling for it here held a pool worker (up to two seconds, on a
       budget of its own rather than the handshake's). It returns 3 instead and
       the caller parks the descriptor for write readiness under the handshake's
       one deadline. budgetMillis is kept for the signature; the caller enforces
       the budget. */
    (void)budgetMillis;
    if(ssl == NULL) {
        return 0;
    }
    CN1_YIELD_THREAD;
    ERR_clear_error();
    out = SSL_do_handshake(ssl);
    err = out == 1 ? SSL_ERROR_NONE : SSL_get_error(ssl, out);
    ERR_clear_error();
    CN1_RESUME_THREAD;
    if(out == 1) {
        return 1;
    }
    if(err == SSL_ERROR_WANT_READ) {
        return 2;
    }
    if(err == SSL_ERROR_WANT_WRITE) {
        return 3;
    }
    return 0;
#else
    return 0;
#endif
}

#ifndef _WIN32
/*
 * One lock per session, held around each SSL_read / SSL_write / SSL_shutdown
 * call and NEVER across a wait.
 *
 * OpenSSL forbids two threads inside the same SSL object, and a websocket has
 * exactly that shape: its own thread reads while a broadcast (any other thread)
 * writes. WebSocketSession's writeLock orders the writers among themselves but
 * the reader takes no lock, so a send landing during a read raced inside
 * OpenSSL. The lock lives on the SSL object as ex_data, so a session handle is
 * still just the SSL pointer and nothing that passes one around changes.
 *
 * It can be held only briefly because the descriptor is NON-BLOCKING for the
 * session's whole life: SSL_read answers WANT_READ instead of sleeping in the
 * kernel, the lock is dropped, and the wait happens outside it -- a virtual
 * thread parks on its host's poller, any other thread polls against the
 * socket's own SO_RCVTIMEO / SO_SNDTIMEO, which is the bound the blocking call
 * used to give.
 */
static int cn1TlsLockIndex = -1;
static pthread_once_t cn1TlsLockOnce = PTHREAD_ONCE_INIT;

static void cn1TlsLockFree(void* parent, void* ptr, CRYPTO_EX_DATA* ad, int idx,
                           long argl, void* argp) {
    (void)parent; (void)ad; (void)idx; (void)argl; (void)argp;
    if(ptr != NULL) {
        pthread_mutex_destroy((pthread_mutex_t*)ptr);
        free(ptr);
    }
}

static void cn1TlsLockInit(void) {
    cn1TlsLockIndex = SSL_get_ex_new_index(0, NULL, NULL, NULL, cn1TlsLockFree);
}

/* Attaches the lock; 0 when it could not be made, and the session is refused. */
static int cn1TlsAttachLock(SSL* ssl) {
    pthread_mutex_t* lock;
    pthread_once(&cn1TlsLockOnce, cn1TlsLockInit);
    if(cn1TlsLockIndex < 0) {
        return 0;
    }
    lock = (pthread_mutex_t*)malloc(sizeof(pthread_mutex_t));
    if(lock == NULL || pthread_mutex_init(lock, NULL) != 0) {
        free(lock);
        return 0;
    }
    if(SSL_set_ex_data(ssl, cn1TlsLockIndex, lock) != 1) {
        pthread_mutex_destroy(lock);
        free(lock);
        return 0;
    }
    return 1;
}

static pthread_mutex_t* cn1TlsLockOf(SSL* ssl) {
    return cn1TlsLockIndex < 0 ? NULL
            : (pthread_mutex_t*)SSL_get_ex_data(ssl, cn1TlsLockIndex);
}

/* Defined in cn1_backend_server.c. */
int cn1BackendCanPark(void);

/* The socket's own timeout in one direction, in milliseconds; -1 for none. */
static int cn1TlsSocketTimeout(int fd, int option) {
    struct timeval tv;
    socklen_t len = (socklen_t)sizeof(tv);
    if(getsockopt(fd, SOL_SOCKET, option, (char*)&tv, &len) == 0) {
        long millis = (long)tv.tv_sec * 1000L + (long)(tv.tv_usec / 1000);
        if(millis > 0) {
            return (int)millis;
        }
    }
    return -1;
}

/*
 * Waits for the descriptor after OpenSSL asked for it. 1 to retry the call, 0
 * when the socket's deadline passed (the caller answers -3), -1 on failure.
 *
 * A read wait on a virtual thread is the SAME park the plaintext recv does
 * (CN1_VT_YIELD_IO): the descriptor is registered with the host's poller for
 * reading, the poller resumes this thread when bytes arrive, and the host's
 * deadline bookkeeping expires an idle connection exactly as it does a
 * plaintext one. Parking only after WANT_READ is what keeps buffered records
 * safe: OpenSSL answers WANT_READ only once it holds nothing decrypted, so the
 * socket really is the thing to wait for.
 *
 * A write wait polls even on a virtual thread, for the reason the plaintext
 * send gives in cn1AwaitWritable: the poller watches connections for READ
 * only, so a thread parked on writability would never be resumed.
 */
int cn1BackendPoll(struct pollfd* fds, int count, long long timeoutMillis);

static int cn1TlsAwait(int fd, int wantRead) {
    struct pollfd p;
    int rc;
    if(wantRead && cn1BackendCanPark()) {
        cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_IO);
        cn1VirtualThreadYield();
        return 1;
    }
    p.fd = fd;
    p.events = wantRead ? POLLIN : POLLOUT;
    p.revents = 0;
    do {
        rc = cn1BackendPoll(&p, 1, cn1TlsSocketTimeout(fd, wantRead ? SO_RCVTIMEO : SO_SNDTIMEO));
    } while(rc < 0 && errno == EINTR);
    if(rc < 0) {
        return -1;
    }
    return rc == 0 ? 0 : 1;
}

/* Leaves the descriptor non-blocking for the session; 0 if it cannot be. */
static int cn1TlsNonBlocking(int fd) {
    int flags = fcntl(fd, F_GETFL, 0);
    if(flags < 0) {
        return 0;
    }
    return (flags & O_NONBLOCK) != 0 || fcntl(fd, F_SETFL, flags | O_NONBLOCK) == 0;
}
#endif

/* -1 at end of stream, -2 on error, -3 when the socket's read deadline passed,
   otherwise the byte count. */
JAVA_INT com_codename1_backend_Tls_readImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    JAVA_ARRAY_BYTE* data;
    int n;
    int err;
#ifndef _WIN32
    pthread_mutex_t* lock;
    int fd;
#endif
    if(ssl == NULL || buffer == JAVA_NULL) {
        return -2;
    }
#ifdef _WIN32
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    n = SSL_read(ssl, &data[offset], length);
    err = n > 0 ? SSL_ERROR_NONE : SSL_get_error(ssl, n);
    ERR_clear_error();
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    if(n > 0) {
        return (JAVA_INT)n;
    }
    return err == SSL_ERROR_ZERO_RETURN ? -1 : -2;
#else
    lock = cn1TlsLockOf(ssl);
    fd = SSL_get_fd(ssl);
    CN1_YIELD_THREAD;
    for(;;) {
        int waited;
        /* Re-read every pass: a park is a safepoint and the collector can move
           the array while this thread is away. */
        data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
        if(lock != NULL) {
            pthread_mutex_lock(lock);
        }
        /* Emptied before the call and classified before anything else runs:
           the error queue is per OS thread, and virtual threads share a host's. */
        ERR_clear_error();
        n = SSL_read(ssl, &data[offset], length);
        err = n > 0 ? SSL_ERROR_NONE : SSL_get_error(ssl, n);
        ERR_clear_error();
        if(lock != NULL) {
            pthread_mutex_unlock(lock);
        }
        if(n > 0) {
            break;
        }
        if(err == SSL_ERROR_WANT_READ || err == SSL_ERROR_WANT_WRITE) {
            waited = cn1TlsAwait(fd, err == SSL_ERROR_WANT_READ);
            if(waited > 0) {
                continue;
            }
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return waited == 0 ? -3 : -2;
        }
        if(err == SSL_ERROR_SYSCALL && n == 0) {
            /* EOF with no close_notify -- a client that just closed the socket,
               which is what most of them do. End of stream, not a fault. */
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return -1;
        }
        CN1_RESUME_THREAD;
        CN1_KEEP_ALIVE(buffer);
        return err == SSL_ERROR_ZERO_RETURN ? -1 : -2;
    }
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    return (JAVA_INT)n;
#endif
}

/* One read that never waits for the peer: -4 when OpenSSL holds no complete
   record (WANT_READ), otherwise as readImpl. A pool-mode worker reads with this,
   so a client that sends half a TLS record -- a slow link, or an attacker --
   leaves the connection in the reactor instead of holding the worker until the
   socket timeout. WANT_WRITE (a TLS 1.3 KeyUpdate reply or session ticket that
   a peer holding its receive window shut will not take) is -4 as well: the
   caller asks wantsWriteImpl and parks for write readiness too, so neither
   wait holds the worker. */
JAVA_INT com_codename1_backend_Tls_readNowImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
#ifndef _WIN32
    SSL* ssl = (SSL*)(intptr_t)handle;
    JAVA_ARRAY_BYTE* data;
    pthread_mutex_t* lock;
    int n;
    int err;
    if(ssl == NULL || buffer == JAVA_NULL) {
        return -2;
    }
    lock = cn1TlsLockOf(ssl);
    for(;;) {
        CN1_YIELD_THREAD;
        data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
        if(lock != NULL) {
            pthread_mutex_lock(lock);
        }
        ERR_clear_error();
        n = SSL_read(ssl, &data[offset], length);
        err = n > 0 ? SSL_ERROR_NONE : SSL_get_error(ssl, n);
        ERR_clear_error();
        if(lock != NULL) {
            pthread_mutex_unlock(lock);
        }
        CN1_RESUME_THREAD;
        if(n > 0) {
            return (JAVA_INT)n;
        }
        if(err == SSL_ERROR_WANT_READ) {
            return -4;
        }
        if(err == SSL_ERROR_WANT_WRITE) {
            return -4;
        }
        if(err == SSL_ERROR_SYSCALL && n == 0) {
            return -1;
        }
        return err == SSL_ERROR_ZERO_RETURN ? -1 : -2;
    }
#else
    return com_codename1_backend_Tls_readImpl___long_byte_1ARRAY_int_int_R_int(CN1_THREAD_STATE_PASS_ARG handle, buffer, offset, length);
#endif
}

/* The whole length, -1 on error, or -3 when the socket's send deadline passed. */
JAVA_INT com_codename1_backend_Tls_writeImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    JAVA_ARRAY_BYTE* data;
    JAVA_INT written = 0;
#ifndef _WIN32
    pthread_mutex_t* lock;
    int fd;
#endif
    if(ssl == NULL || buffer == JAVA_NULL) {
        return -1;
    }
#ifdef _WIN32
    data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    while(written < length) {
        int n = SSL_write(ssl, &data[offset + written], length - written);
        if(n <= 0) {
            ERR_clear_error();
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return -1;
        }
        written += (JAVA_INT)n;
    }
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    return written;
#else
    lock = cn1TlsLockOf(ssl);
    fd = SSL_get_fd(ssl);
    CN1_YIELD_THREAD;
    while(written < length) {
        int n;
        int err;
        int waited;
        data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
        if(lock != NULL) {
            pthread_mutex_lock(lock);
        }
        ERR_clear_error();
        /* A retry after WANT_WRITE must repeat the same arguments, which it does:
           `written` only advances on success, and the session accepts a moving
           buffer (SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER, set at accept) because the
           collector may relocate the array between attempts. */
        n = SSL_write(ssl, &data[offset + written], length - written);
        err = n > 0 ? SSL_ERROR_NONE : SSL_get_error(ssl, n);
        ERR_clear_error();
        if(lock != NULL) {
            pthread_mutex_unlock(lock);
        }
        if(n > 0) {
            written += (JAVA_INT)n;
            continue;
        }
        if(err == SSL_ERROR_WANT_WRITE || err == SSL_ERROR_WANT_READ) {
            waited = cn1TlsAwait(fd, err == SSL_ERROR_WANT_READ);
            if(waited > 0) {
                continue;
            }
            CN1_RESUME_THREAD;
            CN1_KEEP_ALIVE(buffer);
            return waited == 0 ? -3 : -1;
        }
        CN1_RESUME_THREAD;
        CN1_KEEP_ALIVE(buffer);
        return -1;
    }
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(buffer);
    return written;
#endif
}

/* Writes what the socket takes right now, one record (16 KB) per SSL_write,
   and returns the plaintext count -- 0 when nothing more fits -- or -1. On
   WANT_WRITE OpenSSL keeps the record it already built; the caller's next call
   starts at the same offset with the same remaining length, so the retry
   repeats that SSL_write exactly, as OpenSSL requires (the buffer may move:
   SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER). */
JAVA_INT com_codename1_backend_Tls_writeNowImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
#ifndef _WIN32
    SSL* ssl = (SSL*)(intptr_t)handle;
    JAVA_ARRAY_BYTE* data;
    JAVA_INT written = 0;
    pthread_mutex_t* lock;
    if(ssl == NULL || buffer == JAVA_NULL) {
        return -1;
    }
    lock = cn1TlsLockOf(ssl);
    while(written < length) {
        int n;
        int err;
        int piece = length - written > 16384 ? 16384 : length - written;
        CN1_YIELD_THREAD;
        data = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(buffer);
        if(lock != NULL) {
            pthread_mutex_lock(lock);
        }
        ERR_clear_error();
        n = SSL_write(ssl, &data[offset + written], piece);
        err = n > 0 ? SSL_ERROR_NONE : SSL_get_error(ssl, n);
        ERR_clear_error();
        if(lock != NULL) {
            pthread_mutex_unlock(lock);
        }
        CN1_RESUME_THREAD;
        if(n > 0) {
            written += (JAVA_INT)n;
            continue;
        }
        if(err == SSL_ERROR_WANT_WRITE || err == SSL_ERROR_WANT_READ) {
            break;
        }
        return -1;
    }
    return written;
#else
    return com_codename1_backend_Tls_writeImpl___long_byte_1ARRAY_int_int_R_int(CN1_THREAD_STATE_PASS_ARG handle, buffer, offset, length);
#endif
}

/* Decrypted bytes OpenSSL already holds, which the socket will not report as
   readable. A wait for readability must ask this first or strand them. */
JAVA_INT com_codename1_backend_Tls_pendingImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    int n;
#ifndef _WIN32
    pthread_mutex_t* lock;
#endif
    if(ssl == NULL) {
        return 0;
    }
#ifndef _WIN32
    lock = cn1TlsLockOf(ssl);
    if(lock != NULL) {
        pthread_mutex_lock(lock); // cn1-blocking: per-SSL lock serialises OpenSSL calls on one connection; holders make one SSL call on a non-blocking descriptor (cn1TlsNonBlocking), so none waits for the peer
    }
#endif
    n = SSL_pending(ssl);
#ifndef _WIN32
    if(lock != NULL) {
        pthread_mutex_unlock(lock);
    }
#endif
    return (JAVA_INT)n;
}

/* 1 when the session's last operation stopped because the socket would not
   take its output (SSL_want_write): the connection must be parked for write
   readiness as well as for reads, or that output waits on the client's next
   send. */
JAVA_INT com_codename1_backend_Tls_wantsWriteImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    int wants;
#ifndef _WIN32
    pthread_mutex_t* lock;
#endif
    if(ssl == NULL) {
        return 0;
    }
#ifndef _WIN32
    lock = cn1TlsLockOf(ssl);
    if(lock != NULL) {
        pthread_mutex_lock(lock); // cn1-blocking: per-SSL lock serialises OpenSSL calls on one connection; holders make one SSL call on a non-blocking descriptor (cn1TlsNonBlocking), so none waits for the peer
    }
#endif
    wants = SSL_want_write(ssl) ? 1 : 0;
#ifndef _WIN32
    if(lock != NULL) {
        pthread_mutex_unlock(lock);
    }
#endif
    return (JAVA_INT)wants;
}

/* The protocol ALPN settled on: "h2", "http/1.1", or null when there was none. */
JAVA_OBJECT com_codename1_backend_Tls_negotiatedProtocolImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    const unsigned char* proto = NULL;
    unsigned int len = 0;
    char name[32];
    if(ssl == NULL) {
        return JAVA_NULL;
    }
    SSL_get0_alpn_selected(ssl, &proto, &len);
    if(proto == NULL || len == 0 || len >= sizeof(name)) {
        return JAVA_NULL;
    }
    memcpy(name, proto, len);
    name[len] = 0;
    return newStringFromUtf8Len(threadStateData, name, (int)strlen(name));
}

JAVA_VOID com_codename1_backend_Tls_closeImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    if(ssl == NULL) {
        return;
    }
    /* One shutdown, not the two-step wait for the peer's close_notify: a client
       that has already gone would otherwise hold the worker until the deadline. */
#ifndef _WIN32
    {
        pthread_mutex_t* lock = cn1TlsLockOf(ssl);
        if(lock != NULL) {
            pthread_mutex_lock(lock); // cn1-blocking: per-SSL lock serialises OpenSSL calls on one connection; holders make one SSL call on a non-blocking descriptor (cn1TlsNonBlocking), so none waits for the peer
        }
        SSL_shutdown(ssl);
        ERR_clear_error();
        if(lock != NULL) {
            pthread_mutex_unlock(lock);
        }
    }
#else
    SSL_shutdown(ssl);
    ERR_clear_error();
#endif
    SSL_free(ssl);  /* frees the lock too, through its ex_data free callback */
}

/* Client certificates (RFC 8705).

   The handshake takes whatever certificate the client offers, a self-signed one
   included: self_signed_tls_client_auth identifies a client by a certificate no
   CA signed, so refusing those here would make that method impossible. What the
   chain proved is read afterwards instead -- peerVerifiedImpl answers whether it
   reached the configured CA, and the code that trusts a CA (tls_client_auth)
   asks it. Mode 1 asks for a certificate; mode 2 also ends the handshake of a
   client that sends none. */
static int cn1TlsAcceptAnyPeer(int preverified, X509_STORE_CTX* store) {
    (void)preverified;
    (void)store;
    return 1;
}

JAVA_BOOLEAN com_codename1_backend_Tls_clientAuthImpl___long_int_java_lang_String_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctxHandle, JAVA_INT mode, JAVA_OBJECT caPath) {
    SSL_CTX* ctx = (SSL_CTX*)(intptr_t)ctxHandle;
    if(ctx == NULL || mode < 1 || mode > 2) {
        return JAVA_FALSE;
    }
    if(caPath != JAVA_NULL) {
        const char* ca = stringToUTF8(threadStateData, caPath);
        STACK_OF(X509_NAME)* names;
        if(ca == NULL || SSL_CTX_load_verify_locations(ctx, ca, NULL) != 1) {
            return JAVA_FALSE;
        }
        /* The CAs named in the CertificateRequest, so a client holding several
           certificates offers the one this server can check. */
        names = SSL_load_client_CA_file(ca);
        if(names != NULL) {
            SSL_CTX_set_client_CA_list(ctx, names);
        }
    }
    SSL_CTX_set_verify(ctx, SSL_VERIFY_PEER | (mode == 2 ? SSL_VERIFY_FAIL_IF_NO_PEER_CERT : 0),
            cn1TlsAcceptAnyPeer);
    return JAVA_TRUE;
}

/* A reference the caller frees with X509_free, on either OpenSSL. */
static X509* cn1TlsPeerCertificate(SSL* ssl) {
#if OPENSSL_VERSION_NUMBER >= 0x30000000L
    return SSL_get1_peer_certificate(ssl);
#else
    return SSL_get_peer_certificate(ssl);
#endif
}

/* The client's certificate as DER, or NULL when it sent none. A byte array, not a
   string: DER is full of zero bytes. */
JAVA_OBJECT com_codename1_backend_Tls_peerCertificateImpl___long_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    X509* peer;
    int length;
    JAVA_OBJECT arr;
    unsigned char* p;
    if(ssl == NULL) {
        return JAVA_NULL;
    }
    peer = cn1TlsPeerCertificate(ssl);
    if(peer == NULL) {
        return JAVA_NULL;
    }
    length = i2d_X509(peer, NULL);
    if(length <= 0) {
        X509_free(peer);
        return JAVA_NULL;
    }
    arr = allocArray(threadStateData, length, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    p = (unsigned char*)(JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA((JAVA_ARRAY)arr);
    i2d_X509(peer, &p);
    X509_free(peer);
    return arr;
}

/* Whether the client sent a certificate AND it chained to the configured CA. */
JAVA_BOOLEAN com_codename1_backend_Tls_peerVerifiedImpl___long_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    SSL* ssl = (SSL*)(intptr_t)handle;
    X509* peer;
    if(ssl == NULL) {
        return JAVA_FALSE;
    }
    peer = cn1TlsPeerCertificate(ssl);
    if(peer == NULL) {
        return JAVA_FALSE;
    }
    X509_free(peer);
    return SSL_get_verify_result(ssl) == X509_V_OK ? JAVA_TRUE : JAVA_FALSE;
}
