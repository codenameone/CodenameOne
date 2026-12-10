/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.table;

import com.codename1.appkit.server.Caller;
import com.codename1.appkit.server.push.PushSender;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.push.PushNotification;
import com.codename1.backend.push.PushTarget;
import com.codenameone.examples.tells.account.Accounts;
import com.codenameone.examples.tells.api.FriendDto;
import com.codenameone.examples.tells.api.InviteDto;
import com.codenameone.examples.tells.api.PlayApiServer;
import com.codenameone.examples.tells.api.TicketDto;
import com.codenameone.examples.tells.friends.Friends;
import com.codenameone.examples.tells.push.PushDevices;
import java.util.List;

/// `PlayApi` on the server: tickets for the table socket, and invitations.
@Component
public class PlayEndpoint implements PlayApiServer {
    private final TableTickets tickets;
    private final Friends friends;
    private final PushDevices devices;
    private final PushSender sender;
    private final Accounts accounts;

    public PlayEndpoint(TableTickets tickets, Friends friends, PushDevices devices, PushSender sender,
            Accounts accounts) {
        this.tickets = tickets;
        this.friends = friends;
        this.devices = devices;
        this.sender = sender;
        this.accounts = accounts;
    }

    @Override
    public TicketDto ticket() throws Exception {
        return tickets.issue(Caller.name());
    }

    /// Only a friend can be invited, so an invitation cannot be used to push
    /// at strangers.
    @Override
    public InviteDto invite(InviteDto invite) throws Exception {
        String me = Caller.name();
        if (invite == null || invite.friend() == null || invite.code() == null
                || invite.code().length() != 6) {
            throw new ResponseStatusException(400, "Name a friend and a table code");
        }
        boolean isFriend = false;
        for (FriendDto f : friends.list(me)) {
            if (f.username().equals(invite.friend())) {
                isFriend = true;
            }
        }
        if (!isFriend) {
            throw new ResponseStatusException(404, "Not one of your friends");
        }
        List<PushTarget> targets = devices.targets(invite.friend());
        if (!targets.isEmpty()) {
            String name = accounts.describe(me).displayName();
            sender.send(targets, PushNotification.builder().id("invite-" + invite.code())
                    .title("Pull up a chair")
                    .body(name + " saved you a seat. Table " + invite.code() + ".")
                    .collapseKey("invite").ttlSeconds(30 * 60)
                    .data("screen", "table").data("code", invite.code()).build(), null);
        }
        return invite;
    }
}
