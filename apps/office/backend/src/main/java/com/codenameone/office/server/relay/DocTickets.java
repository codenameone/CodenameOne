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
package com.codenameone.office.server.relay;

import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Scheduled;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.office.api.TicketDto;
import com.codenameone.office.server.Ids;

import java.io.IOException;
import java.time.Instant;

/// One-time tickets that open a document's live channel.
///
/// A browser cannot put a bearer token on a WebSocket handshake, so the app
/// asks for a ticket with its token (`POST /api/documents/{id}/ticket`) and
/// puts the ticket in the address. A ticket is good once, for one document,
/// for [#TICKET_SECONDS].
@Component
public class DocTickets {
    public static final int TICKET_SECONDS = 30;

    private final DocTicketRepository tickets;

    public DocTickets(DocTicketRepository tickets) {
        this.tickets = tickets;
    }

    /// A ticket for the user and the document; the caller has checked access.
    @Transactional
    public TicketDto issue(String username, String documentId) throws IOException {
        String ticket = Ids.hex(Crypto.randomBytes(24));
        DocTicket row = new DocTicket();
        row.setTicketHash(Ids.sha256(ticket));
        row.setUsername(username);
        row.setDocumentId(documentId);
        row.setExpiresAt(Instant.now().plusSeconds(TICKET_SECONDS));
        tickets.insert(row);
        return new TicketDto(ticket, TICKET_SECONDS);
    }

    /// Uses the ticket up and answers what it was for, or null for one that is
    /// unknown, used or expired.
    @Transactional
    public DocTicket redeem(String ticket) throws IOException {
        if (ticket == null || ticket.length() == 0 || ticket.length() > 128) {
            return null;
        }
        String hash = Ids.sha256(ticket);
        DocTicket row = tickets.findById(hash);
        if (row == null) {
            return null;
        }
        // The count the delete answers is what says this connection, and not
        // another presenting the same ticket, used it.
        int removed = tickets.deleteByTicketHash(hash);
        if (removed != 1 || row.getExpiresAt().isBefore(Instant.now())) {
            return null;
        }
        return row;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    @Transactional
    public void sweep() throws IOException {
        tickets.deleteByExpiresAtLessThan(Instant.now());
    }
}
