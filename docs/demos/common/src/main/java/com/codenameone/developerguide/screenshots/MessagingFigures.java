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
package com.codenameone.developerguide.screenshots;

import com.codename1.components.ChatView;
import com.codename1.components.ConversationList;
import com.codename1.components.MailComposer;
import com.codename1.components.MailReader;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.messaging.Reaction;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// The Messaging chapter's figures: an inbox, a mail, the composer and a chat,
/// built from model objects as a provider would hand them over. Times are
/// fixed in the past, so no figure shows "today" and the pictures stay the
/// same from one day (and year) to the next.
public final class MessagingFigures {
    /// Noon UTC, 2 March 2025.
    private static final long T = 1740916800000L;
    private static final long MIN = 60 * 1000L;
    private static final long DAY = 24 * 60 * MIN;

    private MessagingFigures() {
    }

    private static Participant person(String email, String name) {
        return new Participant(email, name);
    }

    private static ConversationMessage mail(String id, Participant from, String subject,
            String text, long time, boolean unread) {
        ConversationMessage m = new ConversationMessage(id, "c" + id, from, Direction.INCOMING,
                text);
        m.setSubject(subject);
        m.setTimestamp(time);
        m.setUnread(unread);
        return m;
    }

    private static Conversation thread(String id, String subject, ConversationMessage last,
            int unread) {
        Conversation c = new Conversation(id, ConversationKind.MAIL_THREAD, subject);
        c.addParticipant(last.getSender());
        c.setLastMessage(last);
        c.setUnreadCount(unread);
        return c;
    }

    private static final Participant ANA = person("ana@example.com", "Ana Duarte");
    private static final Participant LEO = person("leo@example.com", "Leo Park");
    private static final Participant MAYA = person("maya@example.com", "Maya Singh");
    private static final Participant ME = person("me@example.com", "Sam Rivera");

    private static ConversationMessage offsite() {
        ConversationMessage m = mail("1", ANA, "Offsite agenda",
                "Hi team,\n\nThe offsite is on Thursday in the Lisbon office. Morning: "
                        + "roadmap review. Afternoon: customer interviews, then dinner at "
                        + "7.\n\nThe agenda and the travel sheet are attached; reply with "
                        + "your arrival time.\n\nThanks,\nAna", T, true);
        m.addTo(ME);
        m.addTo(LEO);
        m.addCc(MAYA);
        m.addAttachment(new Attachment("agenda.pdf", "application/pdf", 48213, "imap:INBOX/1/2"));
        m.addAttachment(new Attachment("travel.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", 15022, "imap:INBOX/1/3"));
        return m;
    }

    /// The inbox: ConversationList over a folder's threads.
    static final class Inbox implements GuideFigure {
        @Override
        public String id() {
            return "messaging-inbox";
        }

        @Override
        public Form build() {
            Form f = new Form("Inbox", new BorderLayout());
            ConversationList list = new ConversationList();
            List<Conversation> threads = new ArrayList<Conversation>();
            threads.add(thread("1", "Offsite agenda", offsite(), 1));
            threads.add(thread("2", "Re: Q2 numbers", mail("2", LEO, "Re: Q2 numbers",
                    "Updated the sheet with March. Revenue is up 12% on February.",
                    T - 3 * 60 * MIN, true), 2));
            threads.add(thread("3", "Design review notes", mail("3", MAYA,
                    "Design review notes", "Here are the notes from today's review of the "
                            + "onboarding flow.", T - DAY, false), 0));
            threads.add(thread("4", "Your order has shipped", mail("4",
                    person("orders@shop.example", "Shop"), "Your order has shipped",
                    "Track your package: it arrives on Friday.", T - 2 * DAY, false), 0));
            threads.add(thread("5", "Lunch?", mail("5", ANA, "Lunch?",
                    "Want to try the new place on Rua Augusta?", T - 3 * DAY, false), 0));
            list.setConversations(threads);
            f.add(BorderLayout.CENTER, list);
            return f;
        }
    }

    /// One mail: MailReader with recipients and attachments.
    static final class Reader implements GuideFigure {
        @Override
        public String id() {
            return "messaging-mail-reader";
        }

        @Override
        public Form build() {
            Form f = new Form("Offsite agenda", new BorderLayout());
            MailReader reader = new MailReader();
            reader.setMessage(offsite());
            reader.addReplyListener(e -> { });
            f.add(BorderLayout.CENTER, reader);
            return f;
        }

        @Override
        public boolean fillsViewport() {
            return true;
        }
    }

    /// The composer, replying to all.
    static final class Composer implements GuideFigure {
        @Override
        public String id() {
            return "messaging-mail-composer";
        }

        @Override
        public Form build() {
            Form f = new Form("Reply", new BorderLayout());
            MailComposer composer = new MailComposer();
            composer.replyTo(offsite(), true);
            composer.getBodyArea().setText("Landing at 9:40 on Thursday, see you there.\n\n"
                    + MailComposer.quote(offsite()));
            composer.addAttachment(new Attachment("itinerary.pdf", "application/pdf", new byte[1]));
            f.add(BorderLayout.CENTER, composer);
            return f;
        }

        @Override
        public boolean fillsViewport() {
            return true;
        }
    }

    private static ConversationMessage chat(String id, Participant from, Direction d,
            String text, long time) {
        ConversationMessage m = new ConversationMessage(id, "team", from, d, text);
        m.setTimestamp(time);
        if (d == Direction.OUTGOING) {
            m.setStatus(DeliveryStatus.READ);
        }
        return m;
    }

    /// A group chat in ChatView: a day separator, runs from one sender, a
    /// reply quote, reactions and read ticks.
    static final class Chat implements GuideFigure {
        @Override
        public String id() {
            return "messaging-chat";
        }

        @Override
        public Form build() {
            Form f = new Form("Launch team", new BorderLayout());
            ChatView view = new ChatView();
            view.addMessage(chat("1", ANA, Direction.INCOMING,
                    "Build 412 is on the store review queue", T));
            view.addMessage(chat("2", ANA, Direction.INCOMING,
                    "Release notes are in the shared folder", T + MIN));
            ConversationMessage cheer = chat("3", LEO, Direction.INCOMING,
                    "Nice work, everyone!", T + 4 * MIN);
            cheer.setReactions(Arrays.asList(new Reaction("+1", 3, true)));
            view.addMessage(cheer);
            ConversationMessage reply = chat("4", ME, Direction.OUTGOING,
                    "I'll post the announcement once it's approved", T + 6 * MIN);
            reply.setReplyToId("1");
            view.addMessage(reply);
            view.addMessage(chat("5", MAYA, Direction.INCOMING, "Approved!", T + DAY));
            view.addMessage(chat("6", ME, Direction.OUTGOING, "Posting it now", T + DAY + MIN));
            f.add(BorderLayout.CENTER, view);
            return f;
        }

        @Override
        public boolean fillsViewport() {
            return true;
        }
    }

    /// The four figures, on the Android device like most of the guide's.
    ///
    /// #### Returns
    ///
    /// the variants to render
    public static FigureVariant[] variants() {
        return new FigureVariant[] {
            new FigureVariant(new Inbox(), FigureDevice.ANDROID, false, "messaging-inbox.png"),
            new FigureVariant(new Reader(), FigureDevice.ANDROID, false,
                    "messaging-mail-reader.png"),
            new FigureVariant(new Composer(), FigureDevice.ANDROID, false,
                    "messaging-mail-composer.png"),
            new FigureVariant(new Chat(), FigureDevice.ANDROID, false, "messaging-chat.png"),
        };
    }
}
