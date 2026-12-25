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

import com.codename1.components.SpanLabel;
import com.codename1.io.rest.TestResponses;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.SupportApi;
import com.codenameone.office.api.SupportConversationDto;
import com.codenameone.office.api.SupportMessageDto;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Help > Contact Us and the administrators' Support section: what each side sees, what a send
/// carries, and that a refused send keeps the message.
@CodenameOneTest
public class SupportChatTest {
    // a fake server: answers every call from `messages` and records what was sent
    private static final class Fake {
        final List<SupportMessageDto> messages = new ArrayList<>();
        final List<SupportMessageDto> sent = new ArrayList<>();
        final List<SupportConversationDto> conversations = new ArrayList<>();
        final List<String> read = new ArrayList<>();
        int refuseWith;

        SupportApi api() {
            return (SupportApi) Proxy.newProxyInstance(SupportApi.class.getClassLoader(),
                    new Class<?>[]{SupportApi.class}, (proxy, m, args) -> {
                        @SuppressWarnings("unchecked")
                        OnComplete<Object> done = (OnComplete<Object>) args[args.length - 1];
                        switch (m.getName()) {
                            case "messages":
                                done.completed(TestResponses.of(200, new ArrayList<>(messages)));
                                break;
                            case "conversation":
                                read.add((String) args[0]);
                                done.completed(TestResponses.of(200, new ArrayList<>(messages)));
                                break;
                            case "conversations":
                                done.completed(TestResponses.of(200, new ArrayList<>(conversations)));
                                break;
                            case "send":
                            case "reply":
                                SupportMessageDto in = (SupportMessageDto) args[0];
                                sent.add(in);
                                if (refuseWith != 0) {
                                    // the generated client hands an error's body over as text
                                    done.completed(TestResponses.of(refuseWith,
                                            (Object) "{\"status\":404,\"message\":\"There is no account x\"}"));
                                } else {
                                    SupportMessageDto out = new SupportMessageDto("m" + sent.size(),
                                            in.owner() == null ? "ann@x.test" : in.owner(),
                                            "reply".equals(m.getName()) ? "admin@x.test" : "ann@x.test",
                                            "reply".equals(m.getName()), in.body(), "2026-12-25T10:15:00Z",
                                            in.client());
                                    messages.add(out);
                                    done.completed(TestResponses.of(200, out));
                                }
                                break;
                            default:
                                done.completed(TestResponses.of(404, null));
                        }
                        return null;
                    });
        }
    }

    @Test
    public void aPersonSeesTheirOwnMessagesOnTheRightAndSupportsOnTheLeft() {
        final Fake fake = new Fake();
        fake.messages.add(new SupportMessageDto("1", "ann@x.test", "ann@x.test", false, "My chart vanished",
                "2026-12-25T09:00:00Z", "Quantum Office on ios"));
        fake.messages.add(new SupportMessageDto("2", "ann@x.test", "admin@x.test", true, "Which document?",
                "2026-12-25T09:05:00Z", null));
        final Form[] f = new Form[1];
        UserInput.onEdt(() -> {
            f[0] = SupportChat.conversation(fake.api(), null);
            f[0].show();
        });
        UserInput.settle();
        List<SpanLabel> bubbles = bubbles(f[0]);
        assertEquals(2, bubbles.size());
        assertEquals("ChatBubbleUser", bubbles.get(0).getUIID(), "my message is on my side");
        assertEquals("ChatBubbleAssistant", bubbles.get(1).getUIID(), "support's answer on the other");
        assertEquals(SupportChat.TITLE, f[0].getTitle());

        UserInput.onEdt(() -> {
            ((TextArea) find(f[0], "support.field")).setText("  The budget sheet  ");
            ((Button) find(f[0], "support.send")).pressed();
            ((Button) find(f[0], "support.send")).released();
        });
        UserInput.settle();
        assertEquals(1, fake.sent.size());
        SupportMessageDto sent = fake.sent.get(0);
        assertEquals("The budget sheet", sent.body());
        assertNull(sent.owner(), "a person writes in their own conversation");
        assertTrue(sent.client().startsWith("Quantum Office"), "says what it runs: " + sent.client());
        assertEquals("", ((TextArea) find(f[0], "support.field")).getText(), "the box is cleared");
        assertEquals(3, bubbles(f[0]).size(), "the message appears at once");
    }

    @Test
    public void aRefusedSendKeepsTheMessageAndSaysWhy() {
        final Fake fake = new Fake();
        fake.refuseWith = 404;
        final Form[] f = new Form[1];
        UserInput.onEdt(() -> {
            f[0] = SupportChat.conversation(fake.api(), "x@x.test");
            f[0].show();
            ((TextArea) find(f[0], "support.field")).setText("Hello");
            ((Button) find(f[0], "support.send")).pressed();
            ((Button) find(f[0], "support.send")).released();
        });
        UserInput.settle();
        assertEquals("Hello", ((TextArea) find(f[0], "support.field")).getText(), "nothing typed is lost");
        SpanLabel problem = (SpanLabel) find(f[0], "support.problem");
        assertFalse(problem.isHidden());
        assertTrue(problem.getText().contains("There is no account x."), problem.getText());
        assertEquals("x@x.test", fake.sent.get(0).owner(), "an administrator writes to the named account");
        assertTrue(fake.sent.get(0).fromSupport());
    }

    @Test
    public void theInboxListsConversationsWithUnreadCountsAndOpensOne() {
        final Fake fake = new Fake();
        fake.conversations.add(new SupportConversationDto("bob@x.test", "Cannot share a deck",
                "2026-12-25T08:00:00Z", false, 2, "Quantum Office on and"));
        fake.conversations.add(new SupportConversationDto("cy@x.test", "Thanks!", "2026-12-24T08:00:00Z",
                true, 0, null));
        fake.messages.add(new SupportMessageDto("1", "bob@x.test", "bob@x.test", false, "Cannot share a deck",
                "2026-12-25T08:00:00Z", "Quantum Office on and"));
        final Form[] f = new Form[1];
        UserInput.onEdt(() -> {
            f[0] = SupportChat.inbox(fake.api());
            f[0].show();
        });
        UserInput.settle();
        assertNotNull(find(f[0], "support.row-bob@x.test"));
        assertNotNull(find(f[0], "support.unread-bob@x.test"), "unread replies show a count");
        assertNull(find(f[0], "support.unread-cy@x.test"), "nothing unread, no count");

        UserInput.onEdt(() -> {
            Button open = (Button) find(f[0], "support.open-bob@x.test");
            open.pressed();
            open.released();
        });
        UserInput.settle();
        Form conv = com.codename1.ui.CN.getCurrentForm();
        assertEquals("bob@x.test", conv.getTitle());
        assertEquals(Arrays.asList("bob@x.test"), fake.read.subList(0, 1));
        List<SpanLabel> b = bubbles(conv);
        assertEquals("ChatBubbleAssistant", b.get(0).getUIID(), "for the administrator, the person's on the left");
    }

    @Test
    public void signedOutTheChatOffersTheSignIn() {
        final boolean[] asked = new boolean[1];
        UserInput.onEdt(() -> {
            SupportChat.signInWith(() -> asked[0] = true);
            Form f = SupportChat.signedOut();
            f.show();
            Button in = (Button) find(f, "support.signIn");
            in.pressed();
            in.released();
        });
        UserInput.settle();
        SupportChat.signInWith(null);
        assertTrue(asked[0], "Sign in starts signing in");
    }

    private static List<SpanLabel> bubbles(Container c) {
        List<SpanLabel> out = new ArrayList<>();
        for (Component k : c) {
            if (k instanceof SpanLabel && "support.message".equals(k.getName())) {
                out.add((SpanLabel) k);
            } else if (k instanceof Container) {
                out.addAll(bubbles((Container) k));
            }
        }
        return out;
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }
}
