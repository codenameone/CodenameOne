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
package com.codenameone.office.server;

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.UserInput;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Every step of connecting and signing in ends in exactly one answer, whatever the network
/// does. A failure the network reports as an exception -- nothing listening, a lookup that
/// fails, a plain http address iOS refuses -- left the steps waiting for good, and the sign-in
/// page said "Signing in..." until the app was closed.
@CodenameOneTest
public class OfficeServerReachTest {
    private static final String[] REMEMBERED = {"office.server.api", "office.server.ws", "office.server.name"};

    @AfterEach
    public void forget() {
        UserInput.onEdt(() -> {
            OfficeServer.signOut();
            for (String k : REMEMBERED) {
                Preferences.delete(k);
            }
        });
    }

    @Test
    public void anAddressNothingAnswersIsReportedAtOnce() throws Exception {
        String origin = "http://127.0.0.1:" + nobody();
        Outcome connect = new Outcome();
        UserInput.onEdt(() -> OfficeServer.connect(origin, connect::done, connect::failed));
        connect.await();
        assertEquals(List.of("0 Could not reach " + origin), connect.answers());
    }

    @Test
    public void aServerThatNeverAnswersIsReportedAfterAWhile() throws Exception {
        // listening, so the connection is taken, and never accepted, so nothing is said
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            String origin = "http://127.0.0.1:" + silent.getLocalPort();
            Outcome connect = new Outcome();
            UserInput.onEdt(() -> OfficeServer.connect(origin, connect::done, connect::failed));
            connect.await(60000);
            assertEquals(List.of("0 Could not reach " + origin), connect.answers());
        }
    }

    @Test
    public void aSignInToAServerThatWentAwayIsReported() throws Exception {
        HttpServer server = office(200);
        Outcome connect = new Outcome();
        UserInput.onEdt(() -> OfficeServer.connect(origin(server), connect::done, connect::failed));
        connect.await();
        assertEquals(List.of("done"), connect.answers());

        server.stop(0);
        Outcome signIn = new Outcome();
        UserInput.onEdt(() -> OfficeServer.signIn("a@office.example", "a long enough password",
                signIn::done, signIn::failed));
        signIn.await();
        assertEquals(List.of("0 Could not reach the server. Check your connection."), signIn.answers());
    }

    @Test
    public void aServerIsAnsweredOnceWhateverItSays() throws Exception {
        HttpServer server = office(200);
        try {
            Outcome connect = new Outcome();
            UserInput.onEdt(() -> OfficeServer.connect(origin(server), connect::done, connect::failed));
            connect.await();
            assertEquals(List.of("done"), connect.answers());

            // an answer with no session: failed once, not failed and then "unreachable" -- and
            // not as a wrong password, which only a 401 is: a session that never reached the
            // app sent people to reset a password that was right
            Outcome signIn = new Outcome();
            UserInput.onEdt(() -> OfficeServer.signIn("a@office.example", "wrong", signIn::done, signIn::failed));
            signIn.await();
            assertEquals(List.of("200 Signing in failed. Try again."), signIn.answers());
        } finally {
            server.stop(0);
        }

        HttpServer broken = office(500);
        try {
            Outcome connect = new Outcome();
            UserInput.onEdt(() -> OfficeServer.connect(origin(broken), connect::done, connect::failed));
            connect.await();
            assertEquals(List.of("500 " + origin(broken) + " is not an Office server."), connect.answers());
        } finally {
            broken.stop(0);
        }
    }

    // a server whose discovery answers `status`, and whose sign-in answers without a session
    private static HttpServer office(int status) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", ex -> {
            boolean discovery = "/.well-known/cn1-office".equals(ex.getRequestURI().getPath());
            byte[] body = discovery && status == 200
                    ? "{\"name\":\"Quantum Office\",\"api\":\"/\",\"ws\":\"/ws/doc\"}".getBytes("UTF-8")
                    : "{}".getBytes("UTF-8");
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(discovery ? status : 200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
            ex.close();
        });
        s.start();
        return s;
    }

    private static String origin(HttpServer s) {
        return "http://127.0.0.1:" + s.getAddress().getPort();
    }

    // a port that was just free, so nothing listens on it. Not a JDK HttpServer created and
    // stopped: stopping one that never started leaves its port listening, so connections are
    // taken and never answered -- the case below, not this one
    private static int nobody() throws Exception {
        ServerSocket closed = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        int port = closed.getLocalPort();
        closed.close();
        return port;
    }

    // what a step reported, in order; a second report would be a bug of its own
    private static final class Outcome {
        private final List<String> answers = Collections.synchronizedList(new ArrayList<String>());
        private final AtomicInteger count = new AtomicInteger();

        void done() {
            answers.add("done");
            count.incrementAndGet();
        }

        void failed(int status, String message) {
            answers.add(status + " " + message);
            count.incrementAndGet();
        }

        void await() throws InterruptedException {
            await(20000);
        }

        // the first answer, then long enough for a late second one to arrive
        void await(long patience) throws InterruptedException {
            long until = System.currentTimeMillis() + patience;
            while (count.get() == 0 && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
            Thread.sleep(1500);
        }

        List<String> answers() {
            return new ArrayList<String>(answers);
        }
    }
}
