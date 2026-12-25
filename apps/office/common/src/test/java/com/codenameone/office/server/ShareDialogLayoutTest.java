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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.TextField;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.LinkDto;
import com.codenameone.office.api.ShareDto;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Adding a person in the Share dialog lays it out again. The dialog kept the size it opened
/// with, the new person's row was squeezed to a pixel, and its Remove button lay over the
/// Share button: the next address shared removed the person just added instead.
@CodenameOneTest
public class ShareDialogLayoutTest {
    private final List<ShareDto> members = new ArrayList<ShareDto>();

    @org.junit.jupiter.api.BeforeAll
    public static void theme() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
    }

    @org.junit.jupiter.api.AfterAll
    public static void restore() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.restoreMode();
    }

    @SuppressWarnings("unchecked")
    private ServerStorageProvider server(final String id) {
        members.add(new ShareDto("alice@example.com", "owner"));
        DocumentApi api = (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, (proxy, m, args) -> {
                    if (args == null || !(args[args.length - 1] instanceof OnComplete)) {
                        return null;
                    }
                    OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                    Object body = null;
                    if ("list".equals(m.getName())) {
                        body = Collections.singletonList(new DocumentDto(id, "Plan", "alice@example.com", "owner",
                                0L, 0L, false));
                    } else if ("shares".equals(m.getName())) {
                        body = new ArrayList<ShareDto>(members);
                    } else if ("share".equals(m.getName())) {
                        members.add((ShareDto) args[1]);
                    } else if ("unshare".equals(m.getName())) {
                        String gone = ((ShareDto) args[1]).username();
                        members.removeIf(s -> s.username().equals(gone));
                    } else if ("links".equals(m.getName())) {
                        body = new ArrayList<LinkDto>();
                    }
                    done.completed(TestResponses.of(200, body));
                    return null;
                });
        return new ServerStorageProvider(api);
    }

    private static void share(String address) {
        TextField who = (TextField) UserInput.byName("share.email");
        assertNotNull(who, "the dialog asks for an address");
        UserInput.onEdt(() -> who.setText(address));
        int[] at = UserInput.centre(UserInput.byName("share.add"));
        UserInput.click(at[0], at[1]);
        UserInput.settle();
    }

    private static boolean overlaps(Component a, Component b) {
        return a.getAbsoluteX() < b.getAbsoluteX() + b.getWidth() && b.getAbsoluteX() < a.getAbsoluteX() + a.getWidth()
                && a.getAbsoluteY() < b.getAbsoluteY() + b.getHeight()
                && b.getAbsoluteY() < a.getAbsoluteY() + a.getHeight();
    }

    @Test
    public void aSecondPersonIsAddedAndTheFirstKept() throws Exception {
        final String id = "share-layout-" + System.nanoTime();
        final ServerStorageProvider p = server(id);
        UserInput.onEdt(() -> CN.callSerially(() -> ShareDialog.show(p, id, "Plan", () -> new byte[0])));
        UserInput.settle();
        try {
            share("bob@example.com");
            Component remove = UserInput.byName("share.remove.bob@example.com");
            assertNotNull(remove, "Bob's row shows");
            Component add = UserInput.byName("share.add");
            UserInput.onEdt(() -> {
                assertTrue(remove.getHeight() >= remove.getPreferredH() - 1,
                        "Bob's Remove is laid out at its size, not " + remove.getHeight() + "px");
                assertFalse(overlaps(remove, add), "and not over the Share button");
            });
            share("carol@example.com");
            assertEquals(3, members.size(), "Carol was added and Bob kept: " + members);
        } finally {
            UserInput.onEdt(() -> {
                if (CN.getCurrentForm() instanceof Dialog) {
                    ((Dialog) CN.getCurrentForm()).dispose();
                }
            });
            UserInput.settle();
        }
    }
}
