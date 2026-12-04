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
package com.codenameone.office.nearby;

import com.codename1.nearby.transport.Endpoint;
import com.codename1.nearby.transport.IncomingConnection;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A connection request waits for the person, who sees the device's name.
public class TransportLinkGateTest {
    static final class Asker implements TransportLink.Peers {
        final List<String> names = new ArrayList<String>();
        final List<Consumer<Boolean>> answers = new ArrayList<Consumer<Boolean>>();

        @Override
        public void peer(String peer, String name, boolean connected) {
        }

        @Override
        public void lost(String peer) {
        }

        @Override
        public void requested(String peer, String name, String token, Consumer<Boolean> answer) {
            names.add(name + "/" + token);
            answers.add(answer);
        }
    }

    @Test
    public void requestIsAskedNotAutoAccepted() {
        Asker a = new Asker();
        TransportLink link = new TransportLink("me", a);
        IncomingConnection req = new IncomingConnection(new Endpoint("e1", "Dana tablet", TransportLink.SERVICE),
                "4821");
        link.connectionRequested(req);
        assertFalse(req.isAnswered(), "nothing is accepted before the person answers");
        assertEquals(1, a.names.size());
        assertEquals("Dana tablet/4821", a.names.get(0));
        a.answers.get(0).accept(Boolean.FALSE);
        assertTrue(req.isAnswered());
    }
}
