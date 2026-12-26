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
    // whether the fake lists the document as end-to-end encrypted
    private boolean sealed;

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
                                0L, 0L, sealed));
                    } else if ("shares".equals(m.getName())) {
                        body = new ArrayList<ShareDto>(members);
                    } else if ("share".equals(m.getName())) {
                        // as the server answers: no such account, and your own document
                        String to = ((ShareDto) args[1]).username();
                        if (to.startsWith("nobody@")) {
                            done.completed(TestResponses.of(404, null));
                            return null;
                        }
                        if (to.equals("alice@example.com")) {
                            done.completed(TestResponses.of(400, null));
                            return null;
                        }
                        // sharing again with a member changes their access, as the server does
                        final ShareDto in = (ShareDto) args[1];
                        members.removeIf(s -> s.username().equals(in.username()));
                        members.add(in);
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

    private static String problem() {
        final String[] t = new String[1];
        final com.codename1.components.SpanLabel l = (com.codename1.components.SpanLabel) UserInput.byName("share.problem");
        UserInput.onEdt(() -> t[0] = l == null || l.isHidden() || l.getHeight() == 0 ? null : l.getText());
        return t[0];
    }

    private void open(final ServerStorageProvider p, final String id) {
        UserInput.onEdt(() -> CN.callSerially(() -> ShareDialog.show(p, id, "Plan", () -> new byte[0])));
        UserInput.settle();
    }

    private static void close() {
        UserInput.onEdt(() -> {
            if (CN.getCurrentForm() instanceof Dialog) {
                ((Dialog) CN.getCurrentForm()).dispose();
            }
        });
        UserInput.settle();
    }

    // An invalid address, an unknown person and your own address each said "Something stopped
    // this from finishing"; each now says what is wrong, under the address, which is kept to be
    // corrected. Done closes the dialog: its command row was not drawn on the web.
    @Test
    public void eachSharingMistakeSaysWhatIsWrong() throws Exception {
        final String id = "share-mistakes-" + System.nanoTime();
        final ServerStorageProvider p = server(id);
        open(p, id);
        try {
            share("bob at example");
            assertTrue(String.valueOf(problem()).startsWith("Enter the e-mail address"), "invalid: " + problem());
            final TextField who = (TextField) UserInput.byName("share.email");
            UserInput.onEdt(() -> assertEquals("bob at example", who.getText(), "the address stays to be corrected"));
            share("nobody@example.com");
            assertTrue(String.valueOf(problem()).startsWith("Nobody with the address nobody@example.com"),
                    "unknown: " + problem());
            share("alice@example.com");
            assertTrue(String.valueOf(problem()).startsWith("That is your own address"), "own: " + problem());
            assertEquals(1, members.size(), "nobody was added: " + members);
            share("bob@example.com");
            assertEquals(null, problem(), "a share that worked clears the problem");
            assertEquals(2, members.size());
            // the document is not end-to-end encrypted: a link can be made, with no note
            final Component create = UserInput.byName("share.createLink");
            final Component plainNote = UserInput.byName("share.linkNote");
            assertNotNull(create, "a link can be made");
            UserInput.onEdt(() -> {
                assertTrue(create.isEnabled());
                // only what is shown is found: a hidden note is not there to find
                assertTrue(plainNote == null || plainNote.isHidden(), "no note on a plain document");
            });
            Component done = UserInput.byName("share.done");
            assertNotNull(done, "Done is drawn");
            int[] at = UserInput.centre(done);
            UserInput.click(at[0], at[1]);
            UserInput.settle();
            UserInput.onEdt(() -> assertFalse(CN.getCurrentForm() instanceof Dialog, "Done closed it"));
        } finally {
            close();
        }
    }

    // Create link failed on an end-to-end encrypted document with "Something stopped this from
    // finishing", and nothing said that a link needs server processing. The dialog says so
    // in place of the link's options, which come back with the switch.
    @Test
    public void anEncryptedDocumentSaysWhyItHasNoLink() throws Exception {
        final String id = "share-sealed-" + System.nanoTime();
        sealed = true;
        final ServerStorageProvider p = server(id);
        UserInput.onEdt(() -> {
            try {
                p.refreshEncryption(id);
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        open(p, id);
        try {
            final Component note = UserInput.byName("share.linkNote");
            final Component create = UserInput.byName("share.createLink");
            assertNotNull(note);
            UserInput.onEdt(() -> {
                assertFalse(note.isHidden(), "the note shows");
                assertTrue(note.getHeight() > 0, "and is laid out");
                assertEquals(ShareDialog.LINK_NEEDS_PROCESSING, ((com.codename1.components.SpanLabel) note).getText());
                assertTrue(create == null || !create.isVisible() || create.getParent().isHidden(),
                        "no Create link to try for");
            });
        } finally {
            close();
        }
    }

    private String roleOf(String user) {
        for (ShareDto s : members) {
            if (s.username().equals(user)) {
                return s.role();
            }
        }
        return null;
    }

    // Sharing by address always made the person an editor: there was no way to let someone
    // only read. The access is chosen beside the address, shown on each person's row in
    // words, and changed there.
    @Test
    public void aPersonCanBeGivenReadOnlyAccessAndChangedLater() throws Exception {
        final String id = "share-role-" + System.nanoTime();
        final ServerStorageProvider p = server(id);
        open(p, id);
        try {
            @SuppressWarnings("unchecked")
            final com.codename1.ui.ComboBox<String> access =
                    (com.codename1.ui.ComboBox<String>) UserInput.byName("share.access");
            assertNotNull(access, "the access is chosen beside the address");
            UserInput.onEdt(() -> access.setSelectedItem(ShareDialog.CAN_VIEW));
            share("bob@example.com");
            assertEquals("reader", roleOf("bob@example.com"), "Bob may only read: " + members);
            @SuppressWarnings("unchecked")
            final com.codename1.ui.ComboBox<String> bobs =
                    (com.codename1.ui.ComboBox<String>) UserInput.byName("share.access.bob@example.com");
            assertNotNull(bobs, "Bob's row says what he may do");
            UserInput.onEdt(() -> assertEquals(ShareDialog.CAN_VIEW, bobs.getSelectedItem()));
            UserInput.onEdt(() -> bobs.setSelectedItem(ShareDialog.CAN_EDIT));
            UserInput.settle();
            assertEquals("editor", roleOf("bob@example.com"), "and it is changed there: " + members);
            assertEquals(2, members.size(), "still one Bob");
        } finally {
            close();
        }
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
