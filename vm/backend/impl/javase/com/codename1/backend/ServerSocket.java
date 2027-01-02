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
package com.codename1.backend;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;

/// Java SE twin of ServerSocket, over NIO channels behind synthetic descriptors.
///
/// Blocking mode is real here, as it is on the translated side: the reactor runs a
/// Selector over non-blocking channels, and a worker that takes a connection flips
/// it to blocking so request parsing is a read loop rather than a state machine.
public final class ServerSocket {
    private final ServerSocketChannel channel;
    private final int fd;

    private ServerSocket(ServerSocketChannel channel, int fd) {
        this.channel = channel;
        this.fd = fd;
    }

    /// Thrown when a read or write deadline expires.
    public static final class TimeoutException extends IOException {
        TimeoutException(String message) {
            super(message);
        }
    }

    public static ServerSocket bind(String host, int port, int backlog) throws IOException {
        // A NUL ENDS THE NAME where it becomes a C string, and what is left is
        // a different address: "0.0.0.0" followed by a NUL and ".example" binds
        // every interface on this host while whoever approved the name saw an
        // .example one. Null is still the wildcard on purpose -- that is this
        // method's own way of saying "every interface" -- but a name that was
        // GIVEN has to survive the crossing intact. The Java SE arm fails such a
        // name at resolution, so without this the two arms disagreed about which
        // interfaces a configured host means.
        if (host != null) {
            Urls.requireHostName(host);
        }
        ServerSocketChannel channel = ServerSocketChannel.open();
        try {
            channel.setOption(StandardSocketOptions.SO_REUSEADDR, Boolean.TRUE);
            channel.bind(host == null || "0.0.0.0".equals(host) //NOPMD AvoidUsingHardCodedIP - recognises the "every interface" wildcard, connects to nothing
                    ? new InetSocketAddress(port)
                    : new InetSocketAddress(host, port), backlog);
            return new ServerSocket(channel, Descriptors.add(channel));
        } catch (IOException err) {
            channel.close();
            throw new IOException("Could not bind " + (host == null ? "*" : host) + ":" + port, err);
        }
    }

    public int getFd() {
        return fd;
    }

    public int getPort() {
        try {
            return ((InetSocketAddress) channel.getLocalAddress()).getPort();
        } catch (IOException err) {
            return -1;
        }
    }

    public int accept() {
        try {
            SocketChannel client = channel.accept(); //NOPMD CloseResource - handed to the descriptor table, or closed below
            if (client == null) {
                return -1;
            }
            try {
                client.setOption(StandardSocketOptions.TCP_NODELAY, Boolean.TRUE);
            } catch (IOException err) {
                // Accepted and then refused an option: nothing holds this channel
                // yet, so the -1 below would leak an open connection.
                client.close();
                throw err;
            }
            return Descriptors.add(client);
        } catch (IOException err) {
            return -1;
        }
    }

    public void close() {
        Descriptors.remove(fd);
        try {
            channel.close();
        } catch (IOException ignored) {
            // already gone
        }
    }

    public static void setBlocking(int fd, boolean blocking) throws IOException {
        Object entry = Descriptors.get(fd);
        if (entry instanceof SocketChannel) {
            Deadlines.setBlocking(fd, (SocketChannel) entry, blocking);
            return;
        }
        if (entry instanceof ServerSocketChannel) {
            ((ServerSocketChannel) entry).configureBlocking(blocking);
            return;
        }
        throw new IOException("Not a socket: " + fd);
    }

    /// A read deadline. NIO channels have no SO_RCVTIMEO, so the deadline is
    /// enforced by the reader below; without one a silent client would hold a
    /// worker for as long as it liked, and the pool is bounded.
    public static void setTimeout(int fd, int millis) throws IOException {
        Deadlines.set(fd, millis);
    }

    /// Read from `fd` into this thread's reusable buffer and return an array
    /// whose length is exactly the number of bytes read, or null at end of stream.
    ///
    /// On the translated target this allocates nothing and copies nothing: the array
    /// header and its storage are C memory the collector never touches, and the
    /// length is set per read so the caller can scan to `array.length`. Java SE
    /// cannot resize an array and returns a right-sized copy instead -- same
    /// contract, different allocation accounting.
    ///
    /// The bytes belong to the current callback on the current thread. Anything that
    /// must outlive either has to be copied out first.
    public static byte[] readIntoThreadBuffer(int fd, int capacity) throws IOException {
        byte[] scratch = threadReadBuffer(capacity);
        int n = read(fd, scratch, 0, capacity);
        if (n <= 0) {
            return null;
        }
        byte[] exact = new byte[n];
        System.arraycopy(scratch, 0, exact, 0, n);
        return exact;
    }

    /// Nothing to do: every read answers with an array of its own here.
    public static void keepThreadBuffer() {
    }

    /// The other half of [#keepThreadBuffer].
    public static void returnThreadBuffer(byte[] buffer) {
    }

    /// A reusable per-thread read buffer of at least `capacity` bytes.
    ///
    /// The same array comes back on every call for a thread, so a server that reads
    /// through it allocates nothing per request. Its contents belong to the current
    /// callback only -- the next read on this thread overwrites them, so nothing may
    /// retain it or hand it to code that might.
    ///
    /// On the translated target the storage is a C buffer that the collector never
    /// allocated and never sweeps, so the read path contributes nothing at all to
    /// the allocation rate that paces the GC. Java SE cannot do that and returns an
    /// ordinary cached array; the observable contract is the same, which is the
    /// point -- only the allocation accounting differs.
    public static byte[] threadReadBuffer(int capacity) {
        byte[] cached = (byte[]) THREAD_READ_BUFFER.get();
        if (cached == null || cached.length < capacity) {
            cached = new byte[capacity];
            THREAD_READ_BUFFER.set(cached);
        }
        return cached;
    }

    private static final ThreadLocal THREAD_READ_BUFFER = new ThreadLocal();

    /// Java SE twin of the probe-free park: a readiness wait with no deadline.
    public static boolean parkUntilReadable(int fd) throws IOException {
        return awaitReadable(fd, -1);
    }

    /// Java SE twin of the readiness wait. See the translated version for why the
    /// shared code asks for this rather than juggling deadlines.
    ///
    /// A Selector is heavier than the single poll the translated side makes, which
    /// is acceptable here: this arm is the development loop, and its job is to
    /// behave the same, not to match the deployed binary's syscall count.
    public static boolean awaitReadable(int fd, int timeoutMillis) throws IOException {
        Object entry = Descriptors.get(fd);
        if (!(entry instanceof SocketChannel)) {
            throw new IOException("Not a socket: " + fd);
        }
        SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
        Selector selector = null;
        try {
            // Through Deadlines' per-descriptor count, never a private toggle:
            // a websocket writer may be inside writeWithDeadline on this same
            // channel, and a mode saved and restored here independently of it
            // can leave the channel non-blocking (or flip it back to blocking
            // under the writer's registered selector).
            Deadlines.enterNonBlocking(fd, channel);
            selector = Selector.open();
            channel.register(selector, SelectionKey.OP_READ);
            // ZERO IS A PROBE, NOT A WAIT. The translated twin is a poll(), where
            // a zero timeout returns at once and says "not readable"; Selector's
            // zero means the opposite -- select(0) is select(), which waits until
            // something arrives. A caller asking "is there anything there?" on
            // this arm hung until a client spoke, and the two arms have to answer
            // the same question the same way. Negative is the other end of the
            // same mapping: poll(-1) waits without a deadline, and select() is how
            // that is spelled here.
            if (timeoutMillis == 0) {
                return selector.selectNow() > 0;
            }
            if (timeoutMillis < 0) {
                return selector.select() > 0;
            }
            return selector.select(timeoutMillis) > 0;
        } finally {
            if (selector != null) {
                selector.close();
            }
            Deadlines.leaveNonBlocking(fd, channel);
        }
    }

    public static int read(int fd, byte[] buffer, int offset, int length) throws IOException {
        Object entry = Descriptors.get(fd);
        if (!(entry instanceof SocketChannel)) {
            throw new IOException("Not a socket: " + fd);
        }
        SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
        ByteBuffer target = ByteBuffer.wrap(buffer, offset, length);
        if (Deadlines.isLogicallyBlocking(fd, channel)) {
            // A blocking channel read cannot be interrupted by a timer, so the
            // deadline is applied with a selector around it.
            return Deadlines.readWithDeadline(fd, channel, target);
        }
        return channel.read(target);
    }

    /// Writes what the kernel takes now; 0 when the send buffer is full.
    public static int writeNow(int fd, byte[] buffer, int offset, int length) throws IOException {
        Object entry = Descriptors.get(fd);
        if (!(entry instanceof SocketChannel)) {
            throw new IOException("Not a socket: " + fd);
        }
        SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
        ByteBuffer source = ByteBuffer.wrap(buffer, offset, length);
        Deadlines.enterNonBlocking(fd, channel);
        try {
            int total = 0;
            while (source.hasRemaining()) {
                int n = channel.write(source);
                if (n < 0) {
                    throw new IOException("Write failed on " + fd);
                }
                if (n == 0) {
                    break;
                }
                total += n;
            }
            return total;
        } finally {
            Deadlines.leaveNonBlocking(fd, channel);
        }
    }

    public static void write(int fd, byte[] buffer, int offset, int length) throws IOException {
        Object entry = Descriptors.get(fd);
        if (!(entry instanceof SocketChannel)) {
            throw new IOException("Not a socket: " + fd);
        }
        SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
        // Through the deadline, as reads are. A client that stops reading otherwise
        // parks this worker in write() indefinitely.
        Deadlines.writeWithDeadline(fd, channel, ByteBuffer.wrap(buffer, offset, length));
    }

    public static void closeFd(int fd) {
        Object entry = Descriptors.remove(fd);
        Deadlines.clear(fd);
        Descriptors.closeQuietly(entry);
    }

    /// The receive deadline alone. See the note on the ParparVM twin.
    ///
    /// Declared to throw even though this arm never does: the two implementations
    /// are compiled against the same callers, so a signature that differs between
    /// them builds on one and fails on the other.
    public static void setReceiveTimeout(int fd, int millis) throws IOException {
        Deadlines.setReceive(fd, millis);
    }

    /// Ends what is sent on a connection and leaves it able to receive: the other side
    /// reads the end of the stream after everything written so far. Quiet about failure,
    /// as [#shutdown] is.
    public static void shutdownOutput(int fd) {
        Object entry = Descriptors.get(fd);
        if (entry instanceof SocketChannel) {
            SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
            try {
                channel.shutdownOutput();
            } catch (IOException | RuntimeException ignored) {
                // Already shut, closed, or never connected: see shutdown.
            }
        }
    }

    /// The address of a connection's other end as its raw bytes -- 4 for IPv4,
    /// 16 for IPv6 -- or null when the descriptor is not a connected socket.
    public static byte[] peerAddress(int fd) {
        Object entry = Descriptors.get(fd);
        if (!(entry instanceof SocketChannel)) {
            return null;
        }
        try {
            java.net.SocketAddress remote = ((SocketChannel) entry).getRemoteAddress();
            if (remote instanceof InetSocketAddress
                    && ((InetSocketAddress) remote).getAddress() != null) {
                return ((InetSocketAddress) remote).getAddress().getAddress();
            }
        } catch (IOException | RuntimeException gone) {
            // Closed under us: the same answer as never having been connected.
            return null;
        }
        return null;
    }

    /// Breaks a descriptor in both directions without closing it.
    ///
    /// For the one case a close cannot serve: a thread is parked inside a write to
    /// a peer that has stopped reading, and the connection has to go NOW. A close
    /// would free the number while that thread still holds it, and the number is
    /// reused immediately -- so the write lands in whatever connection was handed
    /// it next. shutdown(2) makes the parked write fail instead, and the close
    /// follows once the writer has left.
    ///
    /// Quiet about failure on purpose: every reason it can fail (the peer already
    /// went, the descriptor was already shut) is a state the caller wanted anyway.
    public static void shutdown(int fd) {
        Object entry = Descriptors.get(fd);
        if (entry instanceof SocketChannel) {
            SocketChannel channel = (SocketChannel) entry; //NOPMD CloseResource - owned by the descriptor table
            try {
                channel.shutdownInput();
            } catch (IOException | RuntimeException ignored) {
                // Already shut, closed, or never connected: see above.
            }
            try {
                channel.shutdownOutput();
            } catch (IOException | RuntimeException ignored) {
                // Already shut, closed, or never connected: see above.
            }
        }
    }
    /// Cores available to this process.
    public static int availableProcessors() {
        return Runtime.getRuntime().availableProcessors();
    }
}
