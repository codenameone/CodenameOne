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
package com.demo;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Tasks;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/// java.net.InetAddress on the native build: host names resolve through
/// getaddrinfo (they used to throw UnknownHostException -- a 21h push outage in
/// BuildCloud), unknown names still throw, literals still parse, and lookups on
/// virtual threads do not stop the server answering.
public class DnsCheck {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        for (String name : new String[] {"example.com", "api.push.apple.com", "fcm.googleapis.com"}) {
            try {
                InetAddress[] all = InetAddress.getAllByName(name);
                StringBuilder sb = new StringBuilder();
                for (InetAddress a : all) {
                    sb.append(a.getHostAddress()).append(' ');
                }
                boolean named = name.equals(all[0].getHostName());
                System.out.println("RESOLVED " + name + " -> " + sb + (named ? "" : " (hostName lost)"));
                if (!named) {
                    failures++;
                }
            } catch (UnknownHostException e) {
                System.out.println("FAIL " + name + ": " + e);
                failures++;
            }
        }
        try {
            InetAddress.getByName("no-such-host.invalid");
            System.out.println("FAIL .invalid resolved");
            failures++;
        } catch (UnknownHostException expected) {
            System.out.println("OK .invalid -> UnknownHostException");
        }
        if (!"10.1.2.3".equals(InetAddress.getByName("10.1.2.3").getHostAddress())) {
            System.out.println("FAIL literal");
            failures++;
        }
        Backend backend = Backend.builder(Config.of(new Properties(), "test"))
                .quiet().host("127.0.0.1").port(0).workers(1)
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        return HttpServer.Response.text(200, "ok");
                    }
                }).start();
        final AtomicInteger resolved = new AtomicInteger();
        final AtomicInteger done = new AtomicInteger();
        final int lookups = 20;
        for (int i = 0; i < lookups; i++) {
            final String name = "n" + i + ".example.com";
            Tasks.virtual(new Runnable() {
                public void run() {
                    try {
                        InetAddress.getAllByName(name);
                        resolved.incrementAndGet();
                    } catch (UnknownHostException ignored) {
                        // a wildcard-less zone answers NXDOMAIN; the wait is the point
                    } finally {
                        done.incrementAndGet();
                    }
                }
            });
        }
        System.out.println("DNSCHECK_PORT=" + backend.getServer().getPort());
        long until = System.currentTimeMillis() + 30000;
        while (done.get() < lookups && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        System.out.println("CONCURRENT " + done.get() + "/" + lookups + " finished");
        if (done.get() < lookups) {
            failures++;
        }
        System.out.println(failures == 0 ? "DNSCHECK PASS" : "DNSCHECK FAIL " + failures);
        backend.stop();
        System.exit(failures == 0 ? 0 : 1);
    }
}
