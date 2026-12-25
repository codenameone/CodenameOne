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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.SupportApiServer;
import com.codenameone.office.api.SupportConversationDto;
import com.codenameone.office.api.SupportMessageDto;
import com.codenameone.office.api.SupportStatusDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.apikeys.ApiKeys;

import java.util.List;

/// [com.codenameone.office.api.SupportApi]: a person's own conversation, and the
/// administrators' side of every conversation.
@Component
public class SupportEndpoint implements SupportApiServer {
    private final Support support;
    private final Accounts accounts;

    public SupportEndpoint(Support support, Accounts accounts) {
        this.support = support;
        this.accounts = accounts;
    }

    @Override
    public List<SupportMessageDto> messages() throws Exception {
        return support.read(person(), false);
    }

    @Override
    public SupportMessageDto send(SupportMessageDto message) throws Exception {
        String person = person();
        return support.send(person, message == null ? null : message.body(),
                message == null ? null : message.client());
    }

    @Override
    public SupportStatusDto status() throws Exception {
        return new SupportStatusDto(support.unreadReplies(person()));
    }

    @Override
    public List<SupportConversationDto> conversations() throws Exception {
        admin();
        return support.conversations();
    }

    @Override
    public List<SupportMessageDto> conversation(String user) throws Exception {
        admin();
        if (user == null || user.length() == 0) {
            throw new ResponseStatusException(400, "Name the user whose conversation to read");
        }
        return support.read(user, true);
    }

    @Override
    public SupportMessageDto reply(SupportMessageDto message) throws Exception {
        admin();
        if (message == null) {
            throw new ResponseStatusException(400, "Write a reply first");
        }
        String owner = message.owner();
        if (owner == null || owner.length() == 0) {
            throw new ResponseStatusException(400, "Name the account to write to");
        }
        // an administrator may also start the conversation, with any account
        return support.reply(Caller.name(), owner, message.body(), accounts.exists(owner));
    }

    // a person, signed in: an API key speaks for a script, which has nothing to say to support
    private static String person() {
        if (ApiKeys.current() != null) {
            throw new ResponseStatusException(403, "API keys cannot use support chat");
        }
        return Caller.name();
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }
}
