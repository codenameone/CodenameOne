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
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.ShareDto;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A save went up unsealed whenever this session had not yet listed the document: one opened
/// from a copy kept on the device while the account was full, after a restart, was uploaded
/// in the clear although the server lists it as end-to-end encrypted. The provider asks the
/// server before the first upload of a document it has not seen listed.
@CodenameOneTest
public class SealedSaveTest {
    private final List<String> sent = new ArrayList<String>();
    private final List<String> asked = new ArrayList<String>();

    @SuppressWarnings("unchecked")
    private ServerStorageProvider server(final String id) {
        DocumentApi api = (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, (proxy, m, args) -> {
                    if (args == null || !(args[args.length - 1] instanceof OnComplete)) {
                        return null;
                    }
                    OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                    asked.add(m.getName());
                    Object body = null;
                    if ("list".equals(m.getName())) {
                        body = Collections.singletonList(new DocumentDto(id, "Plan", "alice@example.com", "owner",
                                0L, 0L, true));
                    } else if ("save".equals(m.getName())) {
                        sent.add(((ContentDto) args[1]).data());
                        body = new DocumentDto(id, "Plan", "alice@example.com", "owner", 0L, 0L, true);
                    } else if ("shares".equals(m.getName())) {
                        body = new ArrayList<ShareDto>();
                    }
                    done.completed(TestResponses.of(200, body));
                    return null;
                });
        return new ServerStorageProvider(api);
    }

    @Test
    public void anUnlistedEncryptedDocumentIsNeverSentInTheClear() throws Exception {
        final String id = "sealed-save-" + System.nanoTime();
        final ServerStorageProvider p = server(id);
        final boolean[] refused = new boolean[1];
        UserInput.onEdt(() -> {
            try {
                p.save(id, "Plan", "PK-plain-content".getBytes("UTF-8"));
            } catch (IOException noKeys) {
                // this device has no keys to seal with: refusing is right, sending is not
                refused[0] = true;
            }
        });
        for (String s : sent) {
            assertTrue(s.startsWith("RTEJ"), "content went up unsealed: " + s);
        }
        assertTrue(refused[0] || !sent.isEmpty(), "the save neither went up sealed nor said why: " + asked);
        assertEquals(true, asked.contains("list"), "the server was asked what the document is: " + asked);
    }
}
