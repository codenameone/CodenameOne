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

/* POSIX sockets. Tokens, rather than exposed heap addresses or descriptors, make
 * close/read/accept races safe: operations retain a peer while the registry owns
 * another reference. Shutdown wakes blocking I/O; the last operation closes the
 * descriptor, so it cannot be recycled underneath a blocked syscall. */
#define _GNU_SOURCE
#include "cn1_linux.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <limits.h>
#include <pthread.h>
#include <netdb.h>
#include <sys/socket.h>
#include <sys/ioctl.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <fcntl.h>
#include <poll.h>
#include <dlfcn.h>
#include <openssl/ssl.h>
#include <openssl/err.h>
#include <openssl/x509v3.h>

extern JAVA_OBJECT newStringFromCString(CODENAME_ONE_THREAD_STATE, const char* str);
extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT str);
/* The "memory" clobber is what keeps the barrier after the blocking call it follows: without it
 * the compiler may move even a volatile asm above a call (CN1_KEEP_ALIVE in cn1_globals.h). */
#define CN1_SOCKET_KEEP_ALIVE(obj) __asm__ __volatile__("" : : "r"(obj) : "memory")

typedef struct CN1Socket {
    JAVA_LONG token;
    int fd, lastError, connected, refs, port;
    /* Read timeout in milliseconds, 0 for none (setSocketReadTimeout). */
    int readTimeout;
    /* Non-null once startTls succeeded; every read and write then goes through
     * it. sslLock serialises the SSL calls themselves, never a wait: the socket
     * is non-blocking under TLS and threads poll outside the lock, so a reader
     * parked waiting for data cannot stall a writer. */
    SSL* ssl;
    pthread_mutex_t sslLock;
    char error[256];
    struct CN1Socket *next, *nextListener;
} CN1Socket;

#define CN1_SOCKET_BUCKETS 256
static pthread_mutex_t cn1SocketMutex = PTHREAD_MUTEX_INITIALIZER;
static CN1Socket* cn1Sockets[CN1_SOCKET_BUCKETS];
static CN1Socket* cn1Listeners;
static JAVA_LONG cn1NextSocketToken = 1;

/*
 * TLS over OpenSSL's libssl, loaded on the first startTls rather than linked,
 * as cn1_linux_crypto.c loads libcrypto: an application that never encrypts a
 * socket maps nothing more, and the binary carries no build-host symbol
 * versions. Every function used here has the same ABI in 1.1 and 3, so both
 * sonames are accepted (RHEL 8, Debian 11 and the Steam runtime ship only 1.1).
 * Macros such as SSL_set_tlsext_host_name are spelled as the SSL_ctrl calls
 * they expand to.
 */
#define CN1_SSL_FUNCTIONS(X) \
    X(TLS_client_method) \
    X(SSL_CTX_new) \
    X(SSL_CTX_ctrl) \
    X(SSL_CTX_set_default_verify_paths) \
    X(SSL_CTX_set_verify) \
    X(SSL_new) \
    X(SSL_free) \
    X(SSL_set_fd) \
    X(SSL_ctrl) \
    X(SSL_get0_param) \
    X(SSL_connect) \
    X(SSL_read) \
    X(SSL_write) \
    X(SSL_pending) \
    X(SSL_get_error) \
    X(SSL_get_verify_result) \
    X(X509_VERIFY_PARAM_set1_host) \
    X(X509_VERIFY_PARAM_set1_ip_asc) \
    X(X509_verify_cert_error_string) \
    X(ERR_get_error) \
    X(ERR_clear_error) \
    X(ERR_error_string_n)

#define CN1_SSL_POINTER(name) static __typeof__(name)* p_##name;
CN1_SSL_FUNCTIONS(CN1_SSL_POINTER)
#undef CN1_SSL_POINTER

static pthread_once_t cn1SslOnce = PTHREAD_ONCE_INIT;
static SSL_CTX* cn1SslContext;
static char cn1SslLoadError[200];

static void cn1LoadSsl(void) {
    void* library = dlopen("libssl.so.3", RTLD_NOW | RTLD_LOCAL);
    SSL_CTX* ctx;
    if (library == NULL) {
        library = dlopen("libssl.so.1.1", RTLD_NOW | RTLD_LOCAL);
    }
    if (library == NULL) {
        snprintf(cn1SslLoadError, sizeof(cn1SslLoadError),
                "TLS needs OpenSSL (libssl.so.3 or libssl.so.1.1), which is not installed");
        return;
    }
    /* dlsym on the libssl handle also searches libcrypto, its dependency. */
#define CN1_SSL_RESOLVE(name) \
    if ((*(void**) (&p_##name) = dlsym(library, #name)) == NULL) { \
        snprintf(cn1SslLoadError, sizeof(cn1SslLoadError), "libssl is missing %s", #name); \
        dlclose(library); \
        return; \
    }
    CN1_SSL_FUNCTIONS(CN1_SSL_RESOLVE)
#undef CN1_SSL_RESOLVE
    ctx = p_SSL_CTX_new(p_TLS_client_method());
    if (ctx == NULL) {
        snprintf(cn1SslLoadError, sizeof(cn1SslLoadError), "SSL_CTX_new failed");
        return;
    }
    p_SSL_CTX_ctrl(ctx, SSL_CTRL_SET_MIN_PROTO_VERSION, TLS1_2_VERSION, NULL);
    p_SSL_CTX_set_verify(ctx, SSL_VERIFY_PEER, NULL);
    if (p_SSL_CTX_set_default_verify_paths(ctx) != 1) {
        snprintf(cn1SslLoadError, sizeof(cn1SslLoadError), "no system certificate store for TLS");
        return;
    }
    cn1SslContext = ctx;
}

static SSL_CTX* cn1SslContextGet(void) {
    pthread_once(&cn1SslOnce, cn1LoadSsl);
    return cn1SslContext;
}

/* Waits for the descriptor; 1 ready, 0 timed out, -1 failed. */
static int cn1SocketWait(int fd, short events, int timeoutMillis) {
    struct pollfd p;
    int r;
    p.fd = fd;
    p.events = events;
    p.revents = 0;
    do {
        r = poll(&p, 1, timeoutMillis > 0 ? timeoutMillis : -1);
    } while (r < 0 && errno == EINTR);
    return r > 0 ? 1 : r;
}

static void cn1SslErrorText(char* out, size_t size, const char* what) {
    unsigned long e = p_ERR_get_error();
    if (e != 0) {
        char buf[200];
        p_ERR_error_string_n(e, buf, sizeof(buf));
        snprintf(out, size, "%s: %s", what, buf);
    } else {
        snprintf(out, size, "%s", what);
    }
}

#define CN1_SSL_TIMEOUT (-2)

/*
 * One SSL_read or SSL_write, retried across WANT_READ/WANT_WRITE. Returns the
 * byte count, 0 at a clean end of stream, CN1_SSL_TIMEOUT when a read waited
 * timeoutMillis for nothing, or -1 with s->error filled in.
 */
static int cn1SslIo(CN1Socket* s, int writing, char* data, int length, int timeoutMillis) {
    for (;;) {
        int n, err, ready;
        pthread_mutex_lock(&s->sslLock); // cn1-blocking: s->sslLock serialises SSL calls on a non-blocking fd; the poll waits happen after unlocking, so holders never wait
        p_ERR_clear_error();
        n = writing ? p_SSL_write(s->ssl, data, length) : p_SSL_read(s->ssl, data, length);
        err = n > 0 ? SSL_ERROR_NONE : p_SSL_get_error(s->ssl, n);
        if (err == SSL_ERROR_SSL || (err == SSL_ERROR_SYSCALL && n != 0)) {
            cn1SslErrorText(s->error, sizeof(s->error), "TLS error");
        }
        pthread_mutex_unlock(&s->sslLock);
        if (n > 0) {
            return n;
        }
        if (err == SSL_ERROR_WANT_READ || err == SSL_ERROR_WANT_WRITE) {
            ready = cn1SocketWait(s->fd, err == SSL_ERROR_WANT_READ ? POLLIN : POLLOUT,
                    writing ? 0 : timeoutMillis);
            if (ready == 0) {
                return CN1_SSL_TIMEOUT;
            }
            if (ready < 0) {
                return -1;
            }
            continue;
        }
        if (err == SSL_ERROR_ZERO_RETURN || (err == SSL_ERROR_SYSCALL && n == 0)) {
            return 0;
        }
        return -1;
    }
}

/* All registry helpers require cn1SocketMutex. */
static CN1Socket* cn1SocketNew(int fd, int listenerPort) {
    CN1Socket* s;
    unsigned bucket;
    if (cn1NextSocketToken == LLONG_MAX) {
        close(fd);
        return NULL;
    }
    s = (CN1Socket*) calloc(1, sizeof(CN1Socket));
    if (!s) {
        close(fd);
        return NULL;
    }
    s->token = cn1NextSocketToken++;
    s->fd = fd;
    pthread_mutex_init(&s->sslLock, NULL);
    s->connected = 1;
    s->refs = 1;
    s->port = listenerPort;
    bucket = (unsigned) (s->token % CN1_SOCKET_BUCKETS);
    s->next = cn1Sockets[bucket];
    cn1Sockets[bucket] = s;
    if (listenerPort != 0) {
        s->nextListener = cn1Listeners;
        cn1Listeners = s;
    }
    return s;
}

static CN1Socket* cn1SocketFind(JAVA_LONG token) {
    CN1Socket* s;
    if (token <= 0) {
        return NULL;
    }
    for (s = cn1Sockets[token % CN1_SOCKET_BUCKETS]; s; s = s->next) {
        if (s->token == token) {
            return s;
        }
    }
    return NULL;
}

static void cn1SocketReleaseLocked(CN1Socket* s) {
    if (--s->refs == 0) {
        if (s->ssl) {
            p_SSL_free(s->ssl);
        }
        pthread_mutex_destroy(&s->sslLock);
        close(s->fd);
        free(s);
    }
}

static CN1Socket* cn1SocketAcquire(JAVA_LONG token) {
    CN1Socket* s;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketFind(token);
    if (s) {
        s->refs++;
    }
    pthread_mutex_unlock(&cn1SocketMutex);
    return s;
}

static void cn1SocketRelease(CN1Socket* s) {
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    cn1SocketReleaseLocked(s);
    pthread_mutex_unlock(&cn1SocketMutex);
}

static void cn1SocketCloseLocked(CN1Socket* s) {
    CN1Socket** link = &cn1Sockets[s->token % CN1_SOCKET_BUCKETS];
    while (*link != s) {
        link = &(*link)->next;
    }
    *link = s->next;
    if (s->port != 0) {
        link = &cn1Listeners;
        while (*link != s) {
            link = &(*link)->nextListener;
        }
        *link = s->nextListener;
    }
    s->connected = 0;
    shutdown(s->fd, SHUT_RDWR);
    cn1SocketReleaseLocked(s);
}

/* connect(), bounded by timeoutMillis when it is positive. 0 on success. */
static int cn1ConnectWithin(int fd, const struct sockaddr* addr, socklen_t len, int timeoutMillis) {
    int flags, r, err = 0;
    socklen_t errLen = sizeof(err);
    if (timeoutMillis <= 0) {
        return connect(fd, addr, len);
    }
    flags = fcntl(fd, F_GETFL, 0);
    fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    r = connect(fd, addr, len);
    if (r != 0 && errno == EINPROGRESS) {
        r = cn1SocketWait(fd, POLLOUT, timeoutMillis) == 1
                && getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &errLen) == 0 && err == 0 ? 0 : -1;
    }
    fcntl(fd, F_SETFL, flags);
    return r;
}

JAVA_LONG com_codename1_impl_linux_LinuxNative_socketConnect___java_lang_String_int_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT host, JAVA_INT port, JAVA_INT timeoutMillis) {
    const char* h = host == JAVA_NULL ? NULL : stringToUTF8(threadStateData, host);
    struct addrinfo hints, *res = NULL, *it;
    char portStr[16];
    int fd = -1;
    JAVA_LONG token = 0;
    CN1Socket* s;
    if (!h || port < 1 || port > 65535) {
        return 0;
    }
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    snprintf(portStr, sizeof(portStr), "%d", (int) port);
    CN1_YIELD_THREAD;
    if (getaddrinfo(h, portStr, &hints, &res) == 0) {
        for (it = res; it; it = it->ai_next) {
            fd = socket(it->ai_family, it->ai_socktype | SOCK_CLOEXEC, it->ai_protocol);
            if (fd < 0) {
                continue;
            }
            if (cn1ConnectWithin(fd, it->ai_addr, it->ai_addrlen, timeoutMillis) == 0) {
                break;
            }
            close(fd);
            fd = -1;
        }
        freeaddrinfo(res);
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(host);
    if (fd < 0) {
        return 0;
    }
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketNew(fd, 0);
    if (s) {
        token = s->token;
    }
    pthread_mutex_unlock(&cn1SocketMutex);
    return token;
}

JAVA_LONG com_codename1_impl_linux_LinuxNative_socketListenLoopback___int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_INT port) {
    CN1Socket *listener, *client;
    int fd, accepted;
    JAVA_LONG token = 0;
    if (port < 1 || port > 65535) {
        return 0;
    }
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    for (listener = cn1Listeners; listener && listener->port != port; listener = listener->nextListener) {}
    if (!listener) {
        struct sockaddr_in address;
        int reuse = 1;
        fd = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC, 0);
        if (fd >= 0) {
            setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse));
            memset(&address, 0, sizeof(address));
            address.sin_family = AF_INET;
            address.sin_port = htons((unsigned short) port);
            address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
            if (bind(fd, (struct sockaddr*) &address, sizeof(address)) != 0 || listen(fd, 16) != 0) {
                close(fd);
            } else {
                listener = cn1SocketNew(fd, port);
            }
        }
    }
    if (listener) {
        listener->refs++;
    }
    pthread_mutex_unlock(&cn1SocketMutex);
    if (!listener) {
        return 0;
    }
    CN1_YIELD_THREAD;
    do {
        accepted = accept4(listener->fd, NULL, NULL, SOCK_CLOEXEC);
    } while (accepted < 0 && errno == EINTR);
    CN1_RESUME_THREAD;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    if (accepted >= 0) {
        if (listener->connected) {
            client = cn1SocketNew(accepted, 0);
            if (client) {
                token = client->token;
            }
        } else {
            close(accepted);
        }
    }
    cn1SocketReleaseLocked(listener);
    pthread_mutex_unlock(&cn1SocketMutex);
    return token;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_socketStopListening___int(CODENAME_ONE_THREAD_STATE, JAVA_INT port) {
    CN1Socket* s;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    for (s = cn1Listeners; s && s->port != port; s = s->nextListener) {}
    if (s) {
        cn1SocketCloseLocked(s);
    }
    pthread_mutex_unlock(&cn1SocketMutex);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_socketRead___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    CN1Socket* s;
    ssize_t n;
    char* data;
    int savedError;
    if (buffer == JAVA_NULL || offset < 0 || length < 0 || offset > CN1_ARRAY_LENGTH(buffer) - length) {
        return -1;
    }
    s = cn1SocketAcquire(socket);
    if (!s) {
        return -1;
    }
    if (length == 0) {
        cn1SocketRelease(s);
        return 0;
    }
    data = (char*) CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    if (s->ssl) {
        n = cn1SslIo(s, 0, data + offset, length, s->readTimeout);
        savedError = n < 0 && n != CN1_SSL_TIMEOUT ? (errno ? errno : EPROTO) : 0;
    } else if (s->readTimeout > 0 && cn1SocketWait(s->fd, POLLIN, s->readTimeout) == 0) {
        n = CN1_SSL_TIMEOUT;
        savedError = 0;
    } else {
        do {
            n = recv(s->fd, data + offset, (size_t) length, 0);
        } while (n < 0 && errno == EINTR);
        savedError = n < 0 ? errno : 0;
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(buffer);
    if (n == CN1_SSL_TIMEOUT) {
        /* Timed out with the socket still usable: 0, not the -1 of EOF. */
        cn1SocketRelease(s);
        return 0;
    }
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    if (n <= 0) {
        s->lastError = savedError;
        s->connected = 0;
    }
    cn1SocketReleaseLocked(s);
    pthread_mutex_unlock(&cn1SocketMutex);
    return n <= 0 ? -1 : (JAVA_INT) n;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_socketWrite___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    CN1Socket* s;
    int written = 0, savedError = 0;
    char* data;
    if (buffer == JAVA_NULL || offset < 0 || length < 0 || offset > CN1_ARRAY_LENGTH(buffer) - length) {
        return -1;
    }
    s = cn1SocketAcquire(socket);
    if (!s) {
        return -1;
    }
    data = (char*) CN1_ARRAY_DATA(buffer);
    CN1_YIELD_THREAD;
    while (written < length) {
        ssize_t n = s->ssl
                ? (ssize_t) cn1SslIo(s, 1, data + offset + written, length - written, 0)
                : send(s->fd, data + offset + written, (size_t) (length - written), MSG_NOSIGNAL);
        if (n < 0 && errno == EINTR) {
            continue;
        }
        if (n <= 0) {
            savedError = n < 0 ? errno : EPIPE;
            break;
        }
        written += (int) n;
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(buffer);
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    if (savedError) {
        s->lastError = savedError;
        s->connected = 0;
    }
    cn1SocketReleaseLocked(s);
    pthread_mutex_unlock(&cn1SocketMutex);
    return written == 0 && savedError ? -1 : written;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_socketAvailable___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1Socket* s = cn1SocketAcquire(socket);
    int available = 0;
    if (s) {
        if (s->ssl) {
            /* Only decrypted bytes count: the descriptor's count includes
             * record framing and partial records a read cannot return yet. */
            pthread_mutex_lock(&s->sslLock); // cn1-blocking: s->sslLock serialises SSL calls on a non-blocking fd; the poll waits happen after unlocking, so holders never wait
            available = p_SSL_pending(s->ssl);
            pthread_mutex_unlock(&s->sslLock);
        } else if (ioctl(s->fd, FIONREAD, &available) != 0) {
            available = 0;
        }
        cn1SocketRelease(s);
    }
    return available;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_socketClose___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1Socket* s;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketFind(socket);
    if (s) {
        cn1SocketCloseLocked(s);
    }
    pthread_mutex_unlock(&cn1SocketMutex);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_socketErrorCode___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1Socket* s;
    int result;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketFind(socket);
    result = s ? s->lastError : -1;
    pthread_mutex_unlock(&cn1SocketMutex);
    return result;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_socketConnected___long_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1Socket* s;
    int connected;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketFind(socket);
    connected = s && s->connected;
    pthread_mutex_unlock(&cn1SocketMutex);
    return connected ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_linux_LinuxNative_getHostOrIP___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    char name[256];
    if (gethostname(name, sizeof(name)) == 0) {
        name[sizeof(name) - 1] = 0;
        return newStringFromCString(threadStateData, name);
    }
    return newStringFromCString(threadStateData, "localhost");
}

/* An IPv4 or IPv6 literal, which is checked against the certificate's IP
 * addresses and never sent as SNI. */
static int cn1IsIpLiteral(const char* host) {
    unsigned char buf[16];
    return inet_pton(AF_INET, host, buf) == 1 || inet_pton(AF_INET6, host, buf) == 1;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_socketStartTls___long_java_lang_String_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT host) {
    const char* h = host == JAVA_NULL ? NULL : stringToUTF8(threadStateData, host);
    CN1Socket* s = cn1SocketAcquire(socket);
    SSL_CTX* ctx;
    SSL* ssl;
    int ok = 0, flags, timeout;
    if (!s) {
        return JAVA_FALSE;
    }
    if (!h || s->ssl) {
        snprintf(s->error, sizeof(s->error), s->ssl ? "TLS already started" : "TLS needs a host name");
        cn1SocketRelease(s);
        return JAVA_FALSE;
    }
    CN1_YIELD_THREAD;
    ctx = cn1SslContextGet();
    if (ctx == NULL) {
        snprintf(s->error, sizeof(s->error), "%s", cn1SslLoadError);
    } else if ((ssl = p_SSL_new(ctx)) == NULL) {
        cn1SslErrorText(s->error, sizeof(s->error), "SSL_new failed");
    } else {
        p_SSL_set_fd(ssl, s->fd);
        /* SSL_write is retried after WANT_WRITE with the same bytes, but the
         * Java array may sit elsewhere between two native calls. */
        p_SSL_ctrl(ssl, SSL_CTRL_MODE, SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER, NULL);
        if (cn1IsIpLiteral(h)) {
            p_X509_VERIFY_PARAM_set1_ip_asc(p_SSL_get0_param(ssl), h);
        } else {
            p_SSL_ctrl(ssl, SSL_CTRL_SET_TLSEXT_HOSTNAME, TLSEXT_NAMETYPE_host_name, (void*) h);
            p_X509_VERIFY_PARAM_set1_host(p_SSL_get0_param(ssl), h, 0);
        }
        flags = fcntl(s->fd, F_GETFL, 0);
        fcntl(s->fd, F_SETFL, flags | O_NONBLOCK);
        timeout = s->readTimeout > 0 ? s->readTimeout : 30000;
        for (;;) {
            int n, err;
            p_ERR_clear_error();
            n = p_SSL_connect(ssl);
            if (n == 1) {
                ok = 1;
                break;
            }
            err = p_SSL_get_error(ssl, n);
            if (err == SSL_ERROR_WANT_READ || err == SSL_ERROR_WANT_WRITE) {
                int ready = cn1SocketWait(s->fd, err == SSL_ERROR_WANT_READ ? POLLIN : POLLOUT, timeout);
                if (ready == 1) {
                    continue;
                }
                snprintf(s->error, sizeof(s->error), ready == 0 ? "TLS handshake timed out" : "TLS handshake failed");
                break;
            }
            if (p_SSL_get_verify_result(ssl) != X509_V_OK) {
                snprintf(s->error, sizeof(s->error), "TLS certificate rejected: %s",
                        p_X509_verify_cert_error_string(p_SSL_get_verify_result(ssl)));
            } else {
                cn1SslErrorText(s->error, sizeof(s->error), "TLS handshake failed");
            }
            break;
        }
        if (ok) {
            pthread_mutex_lock(&s->sslLock);
            s->ssl = ssl;
            pthread_mutex_unlock(&s->sslLock);
        } else {
            p_SSL_free(ssl);
            fcntl(s->fd, F_SETFL, flags);
        }
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(host);
    cn1SocketRelease(s);
    return ok ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_socketSetReadTimeout___long_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_INT millis) {
    CN1Socket* s = cn1SocketAcquire(socket);
    if (s) {
        s->readTimeout = millis > 0 ? millis : 0;
        cn1SocketRelease(s);
    }
}

JAVA_OBJECT com_codename1_impl_linux_LinuxNative_socketErrorMessage___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    char copy[256];
    CN1Socket* s;
    copy[0] = 0;
    pthread_mutex_lock(&cn1SocketMutex); // cn1-blocking: cn1SocketMutex guards the socket handle table; holders never wait (socket/bind/listen do not block)
    s = cn1SocketFind(socket);
    if (s) {
        memcpy(copy, s->error, sizeof(copy));
    }
    pthread_mutex_unlock(&cn1SocketMutex);
    return copy[0] ? newStringFromCString(threadStateData, copy) : JAVA_NULL;
}
