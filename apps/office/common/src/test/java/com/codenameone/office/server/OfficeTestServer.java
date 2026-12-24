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

import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.StorageApi;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.KeyPins;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/// The in-memory server [ServerStorageEndToEndTest] answers with, for tests outside this
/// package: providers over it in the states a test needs, and a switch that holds the
/// answers to creates and saves until the test lets them through -- a slow network.
public final class OfficeTestServer {
    final ServerStorageEndToEndTest.Server server = new ServerStorageEndToEndTest.Server();
    private final List<Runnable> held = new ArrayList<Runnable>();
    private boolean holding;
    private final List<Runnable> heldLists = new ArrayList<Runnable>();
    private boolean holdingLists;
    private boolean full;
    private int refusedSaves;

    /// How many saves the full account has refused so far.
    public int refusedSaves() {
        return refusedSaves;
    }

    /// A provider whose device identity is read from secure storage as a signed-in app's
    /// is: until the storage the test installed answers, its keys are still being made.
    public ServerStorageProvider keysPending(String user) {
        return new ServerStorageProvider(api(user), user, ServerStorageEndToEndTest.keys(server, user));
    }

    /// A provider whose keys are there from the start.
    public ServerStorageProvider withKeys(String user) {
        return new ServerStorageProvider(api(user), new E2eeClient(DeviceIdentity.generate(user),
                new KeyApiExchange(ServerStorageEndToEndTest.keys(server, user), user), new KeyPins()));
    }

    /// A provider for the device whose keys are `id`'s: the same device again, as an app
    /// that started again is.
    public ServerStorageProvider device(DeviceIdentity id) {
        String user = id.getMember();
        return new ServerStorageProvider(api(user), new E2eeClient(id,
                new KeyApiExchange(ServerStorageEndToEndTest.keys(server, user), user), new KeyPins()));
    }

    /// A provider with keys, for an account that is full: every save is refused with
    /// 413, and the plan it then asks for says the account has no room.
    public ServerStorageProvider full(String user) {
        full = true;
        ServerStorageProvider p = withKeys(user);
        p.storageApi((StorageApi) Proxy.newProxyInstance(StorageApi.class.getClassLoader(),
                new Class<?>[]{StorageApi.class}, (proxy, m, args) -> {
                    if ("storage".equals(m.getName())) {
                        @SuppressWarnings("unchecked")
                        com.codename1.util.OnComplete<Response<StoragePlanDto>> done =
                                (com.codename1.util.OnComplete<Response<StoragePlanDto>>) args[0];
                        done.completed(TestResponses.of(200, new StoragePlanDto("user", "free:" + user, user,
                                "free", 100L * 1024 * 1024, 100L * 1024 * 1024, 0, true)));
                    }
                    return null;
                }));
        return p;
    }

    /// The account has room again: saves are accepted from now on.
    public void room() {
        full = false;
    }

    /// Forgets that the storage-full guide was shown, as room coming back does.
    public static void resetStorageGuide() {
        StoragePage.resetGuide();
    }

    /// Holds every create and save answer from now until [#release()], or stops holding.
    public void hold(boolean on) {
        holding = on;
    }

    /// The creates and saves sent and not answered yet.
    public int heldCount() {
        synchronized (held) {
            return held.size();
        }
    }

    /// Answers what was held, in the order it was sent. Call on the EDT.
    public void release() {
        List<Runnable> now;
        synchronized (held) {
            now = new ArrayList<Runnable>(held);
            held.clear();
        }
        for (Runnable r : now) {
            r.run();
        }
    }

    /// Holds every file list answer from now on: the server reads its documents when the
    /// request comes, and the answer arrives only at [#releaseLists()] -- a list that was on
    /// its way while something else changed.
    public void holdLists() {
        holdingLists = true;
    }

    /// The file list requests answered by [#releaseLists()] once it is called.
    public int heldLists() {
        synchronized (heldLists) {
            return heldLists.size();
        }
    }

    /// Delivers the held file lists and stops holding them. Call on the EDT.
    public void releaseLists() {
        List<Runnable> now;
        synchronized (heldLists) {
            holdingLists = false;
            now = new ArrayList<Runnable>(heldLists);
            heldLists.clear();
        }
        for (Runnable r : now) {
            r.run();
        }
    }

    /// The documents the server has.
    public int documents() {
        return server.docs.size();
    }

    /// Whether every document reached the server end-to-end encrypted, its title sealed.
    public boolean allSealed() {
        for (ServerStorageEndToEndTest.Doc d : server.docs.values()) {
            if (!d.endToEnd || d.title == null || !d.title.startsWith("E1\t")) {
                return false;
            }
        }
        return true;
    }

    /// The id of the server's one document, or null when it has none or several.
    public String onlyId() {
        return server.docs.size() == 1 ? server.docs.keySet().iterator().next() : null;
    }

    private DocumentApi api(String user) {
        final DocumentApi real = ServerStorageEndToEndTest.docs(server, user);
        return (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, final Method m, final Object[] args) throws Throwable {
                        if (holdingLists && "list".equals(m.getName())) {
                            @SuppressWarnings("unchecked")
                            final com.codename1.util.OnComplete<Object> later =
                                    (com.codename1.util.OnComplete<Object>) args[0];
                            return call(real, m, new Object[]{(com.codename1.util.OnComplete<Object>) answer -> {
                                synchronized (heldLists) {
                                    heldLists.add(() -> later.completed(answer));
                                }
                            }});
                        }
                        // the list answers a moment later, as over a network: the app waits for it
                        // with the event queue running, which is where the guide was lost on the
                        // phone -- shown while the list loaded, then covered by the file list
                        if (full && "list".equals(m.getName())) {
                            @SuppressWarnings("unchecked")
                            final com.codename1.util.OnComplete<Object> later =
                                    (com.codename1.util.OnComplete<Object>) args[0];
                            return call(real, m, new Object[]{(com.codename1.util.OnComplete<Object>) answer -> {
                                Thread t = new Thread(() -> {
                                    try {
                                        Thread.sleep(300);
                                    } catch (InterruptedException ex) {
                                        Thread.currentThread().interrupt();
                                    }
                                    later.completed(answer);
                                });
                                t.setDaemon(true);
                                t.start();
                            }});
                        }
                        // as the real server: the empty document an end-to-end client creates
                        // costs nothing and is made; the content saved into it is refused
                        if (full && "save".equals(m.getName())) {
                            refusedSaves++;
                            @SuppressWarnings("unchecked")
                            com.codename1.util.OnComplete<Response<Object>> done =
                                    (com.codename1.util.OnComplete<Response<Object>>) args[args.length - 1];
                            done.completed(TestResponses.of(413, (Object) null));
                            return null;
                        }
                        if (holding && ("create".equals(m.getName()) || "save".equals(m.getName()))) {
                            synchronized (held) {
                                held.add(() -> call(real, m, args));
                            }
                            return null;
                        }
                        return call(real, m, args);
                    }
                });
    }

    private static Object call(Object real, Method m, Object[] args) {
        try {
            return m.invoke(real, args);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException(ex);
        } catch (InvocationTargetException ex) {
            throw new IllegalStateException(ex.getCause());
        }
    }
}
