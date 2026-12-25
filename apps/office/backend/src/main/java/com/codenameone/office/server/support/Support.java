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
package com.codenameone.office.server.support;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.office.api.SupportConversationDto;
import com.codenameone.office.api.SupportMessageDto;
import com.codenameone.office.server.Ids;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/// The support conversations: one per account, between it and the server's
/// administrators. Every message keeps the conversation's summary row current, so the
/// administrators' list and both unread counts never scan messages.
@Component
public class Support {
    /// The longest message, in characters.
    public static final int MAX_BODY = 4000;
    /// How many messages a user may leave unanswered before being asked to wait.
    public static final int MAX_UNANSWERED = 20;
    /// The longest `client` description kept, and the list's preview length.
    static final int MAX_SHORT = 190;

    private final SupportMessageRepository messages;
    private final SupportConversationRepository conversations;

    public Support(SupportMessageRepository messages, SupportConversationRepository conversations) {
        this.messages = messages;
        this.conversations = conversations;
    }

    /// `owner`'s conversation, oldest first. Read by the owner it marks the replies
    /// read; read by an administrator it marks the owner's messages read.
    @Transactional(rollbackFor = IOException.class)
    public List<SupportMessageDto> read(String owner, boolean bySupport) throws IOException {
        List<SupportMessage> list = new ArrayList<>(messages.findByOwner(owner));
        Collections.sort(list, Comparator.comparing(SupportMessage::getCreatedAt));
        SupportConversation c = conversations.findById(owner);
        if (c != null) {
            if (bySupport && c.getUnreadForSupport() != 0) {
                c.setUnreadForSupport(0);
                conversations.save(c);
            } else if (!bySupport && c.getUnreadForUser() != 0) {
                c.setUnreadForUser(0);
                conversations.save(c);
            }
        }
        List<SupportMessageDto> out = new ArrayList<>(list.size());
        for (SupportMessage m : list) {
            out.add(dto(m));
        }
        return out;
    }

    /// A message from `owner` to support.
    @Transactional(rollbackFor = IOException.class)
    public SupportMessageDto send(String owner, String body, String client) throws IOException {
        String text = body(body);
        SupportConversation c = conversations.findById(owner);
        if (c != null && c.getUnreadForSupport() >= MAX_UNANSWERED) {
            throw new ResponseStatusException(429, "We have your earlier messages and will answer them soon. "
                    + "You can write again once we reply.");
        }
        return add(owner, owner, false, text, client == null ? "" : clip(client.trim(), MAX_SHORT), c);
    }

    /// An administrator's message to `owner`: an answer, or the first message of a
    /// conversation support starts. `ownerExists` says whether `owner` is an account;
    /// without one, and with no conversation, there is no one to write to.
    @Transactional(rollbackFor = IOException.class)
    public SupportMessageDto reply(String author, String owner, String body, boolean ownerExists)
            throws IOException {
        String text = body(body);
        SupportConversation c = owner == null ? null : conversations.findById(owner);
        if (c == null && !ownerExists) {
            throw new ResponseStatusException(404, "There is no account " + owner);
        }
        return add(owner, author, true, text, "", c);
    }

    /// How many replies `owner` has not read.
    public int unreadReplies(String owner) throws IOException {
        SupportConversation c = conversations.findById(owner);
        return c == null ? 0 : c.getUnreadForUser();
    }

    /// Every conversation, the latest first.
    public List<SupportConversationDto> conversations() throws IOException {
        List<SupportConversation> list = new ArrayList<>(conversations.findAll());
        Collections.sort(list, Comparator.comparing(SupportConversation::getLastAt).reversed());
        List<SupportConversationDto> out = new ArrayList<>(list.size());
        for (SupportConversation c : list) {
            out.add(new SupportConversationDto(c.getOwner(), c.getLastBody(), c.getLastAt().toString(),
                    c.isLastFromSupport(), c.getUnreadForSupport(), c.getClient()));
        }
        return out;
    }

    /// Removes everything `owner` said and was told, when the account is deleted.
    @Transactional(rollbackFor = IOException.class)
    public void deleteAllOf(String owner) throws IOException {
        for (SupportMessage m : messages.findByOwner(owner)) {
            messages.deleteById(m.getId());
        }
        if (conversations.findById(owner) != null) {
            conversations.deleteById(owner);
        }
    }

    private SupportMessageDto add(String owner, String author, boolean fromSupport, String text, String client,
            SupportConversation existing) throws IOException {
        Instant now = Instant.now();
        SupportMessage m = new SupportMessage();
        m.setId(Ids.next());
        m.setOwner(owner);
        m.setAuthor(author);
        m.setFromSupport(fromSupport);
        m.setBody(text);
        m.setClient(client);
        m.setCreatedAt(now);
        messages.save(m);
        SupportConversation c = existing;
        if (c == null) {
            c = new SupportConversation();
            c.setOwner(owner);
        }
        c.setLastBody(clip(text.replace('\n', ' '), MAX_SHORT));
        c.setLastAt(now);
        c.setLastFromSupport(fromSupport);
        if (fromSupport) {
            c.setUnreadForUser(c.getUnreadForUser() + 1);
            // an answer reads what it answers
            c.setUnreadForSupport(0);
        } else {
            c.setUnreadForSupport(c.getUnreadForSupport() + 1);
            if (client.length() > 0) {
                c.setClient(client);
            }
        }
        conversations.save(c);
        return dto(m);
    }

    private static String body(String body) {
        String text = body == null ? "" : body.trim();
        if (text.length() == 0) {
            throw new ResponseStatusException(400, "Write a message first");
        }
        if (text.length() > MAX_BODY) {
            throw new ResponseStatusException(400, "A message can be at most " + MAX_BODY
                    + " characters; send it in parts");
        }
        return text;
    }

    private static String clip(String s, int max) {
        if (s.length() <= max) {
            return s;
        }
        // never half of a surrogate pair: an emoji cut in two is not valid UTF-8
        int end = Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max;
        return s.substring(0, end);
    }

    private static SupportMessageDto dto(SupportMessage m) {
        return new SupportMessageDto(m.getId(), m.getOwner(), m.getAuthor(), m.isFromSupport(), m.getBody(),
                m.getCreatedAt().toString(), m.getClient());
    }
}
