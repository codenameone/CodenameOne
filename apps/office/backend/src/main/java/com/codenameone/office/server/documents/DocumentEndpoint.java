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
package com.codenameone.office.server.documents;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.BlobDto;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentApiServer;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.LinkDto;
import com.codenameone.office.api.NewLinkDto;
import com.codenameone.office.api.NewDocumentDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.api.TicketDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.keys.KeyService;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.policy.Privacy;
import com.codenameone.office.server.relay.DocTickets;
import com.codenameone.office.server.relay.RelayHub;

import java.util.List;

/// The document half of the contract, [com.codenameone.office.api.DocumentApi].
/// Taking a document from someone, or deleting it, also closes the live
/// connections that no longer have a right to it.
@Component
public class DocumentEndpoint implements DocumentApiServer {
    private final Documents documents;
    private final DocTickets tickets;
    private final RelayHub hub;
    private final KeyService keys;
    private final Policies policies;
    private final Privacy privacy;

    public DocumentEndpoint(Documents documents, DocTickets tickets, RelayHub hub, KeyService keys,
            Policies policies, Privacy privacy) {
        this.privacy = privacy;
        this.policies = policies;
        this.keys = keys;
        this.documents = documents;
        this.tickets = tickets;
        this.hub = hub;
    }

    @Override
    public List<DocumentDto> list() throws Exception {
        return documents.list(Caller.name());
    }

    @Override
    public DocumentDto create(NewDocumentDto document) throws Exception {
        // an empty new document follows the organization's end-to-end default; one that
        // arrives with content keeps the form the client wrote it in
        boolean empty = document == null || document.data() == null || document.data().length() == 0;
        boolean endToEnd = document != null && document.endToEnd()
                || empty && policies.policy().endToEndDefault();
        return documents.create(Caller.name(), document == null ? null : document.title(),
                document == null ? null : document.data(), endToEnd);
    }

    @Override
    public ContentDto content(String id) throws Exception {
        return documents.content(Caller.name(), id);
    }

    @Override
    public DocumentDto save(String id, ContentDto content) throws Exception {
        return documents.save(Caller.name(), id, content);
    }

    @Override
    public DocumentDto delete(String id) throws Exception {
        policies.checkDelete();
        // a soft delete: Documents.delete records the move to the trash
        DocumentDto gone = documents.delete(Caller.name(), id);
        hub.dropDocument(id);
        return gone;
    }

    @Override
    public List<DocumentDto> trash() throws Exception {
        return documents.trash(Caller.name());
    }

    @Override
    public DocumentDto restore(String id) throws Exception {
        return documents.restore(Caller.name(), id);
    }

    @Override
    public List<ShareDto> shares(String id) throws Exception {
        return privacy.visibleShares(Caller.name(), id, documents.shares(Caller.name(), id));
    }

    @Override
    public List<ShareDto> share(String id, ShareDto share) throws Exception {
        String with = share == null ? null : share.username();
        String target = Accounts.email(with);
        policies.checkShare(target);
        // labels and DLP come before the share is looked up, so a refused share is a
        // 403 and never a 404
        privacy.checkShare(Caller.name(), id, target);
        List<ShareDto> out = documents.share(Caller.name(), id, with,
                share == null ? null : share.role());
        policies.record(Caller.name(), Policies.SHARED, id, Accounts.email(with) + " " + (share == null ? "" : share.role()));
        // A role changed from editor to reader must not keep an editor's
        // connection; the app reconnects and is told its new role.
        hub.reconnectUser(id, with);
        return out;
    }

    @Override
    public List<ShareDto> unshare(String id, ShareDto share) throws Exception {
        String with = share == null ? null : share.username();
        List<ShareDto> out = documents.unshare(Caller.name(), id, with);
        policies.record(Caller.name(), Policies.UNSHARED, id, Accounts.email(with));
        // The revoked member loses its wraps here; the owner client then rotates
        // to a new epoch, so keys it already holds open nothing written later.
        keys.forget(id, with);
        hub.dropUser(id, with);
        return out;
    }

    @Override
    public List<LinkDto> links(String id) throws Exception {
        return documents.links(Caller.name(), id);
    }

    @Override
    public LinkDto createLink(String id, NewLinkDto link) throws Exception {
        // the owner check first, so a stranger learns nothing from the policy's answer
        documents.links(Caller.name(), id);
        privacy.checkLink(Caller.name(), id);
        LinkDto made = documents.createLink(Caller.name(), id, link);
        policies.record(Caller.name(), Policies.SHARED, id, "link " + made.role());
        return made;
    }

    @Override
    public List<LinkDto> revokeLink(String id, String link) throws Exception {
        List<LinkDto> out = documents.revokeLink(Caller.name(), id, link);
        policies.record(Caller.name(), Policies.UNSHARED, id, "link");
        return out;
    }

    @Override
    public DocumentDto convert(String id, NewDocumentDto mode) throws Exception {
        DocumentDto out = documents.convert(Caller.name(), id, mode);
        // keys of the old form open nothing of the new one, and peers holding the old
        // form reconnect and load the new content
        keys.forgetAll(id);
        hub.reconnectDocument(id);
        return out;
    }

    @Override
    public TicketDto ticket(String id) throws Exception {
        documents.role(Caller.name(), id);
        return tickets.issue(Caller.name(), id);
    }

    @Override
    public BlobDto putBlob(String id, String name, BlobDto blob) throws Exception {
        if (blob == null || blob.data() == null) {
            throw new com.codename1.backend.ResponseStatusException(400, "Send the blob");
        }
        byte[] data;
        try {
            data = java.util.Base64.getDecoder().decode(blob.data());
        } catch (IllegalArgumentException bad) {
            throw new com.codename1.backend.ResponseStatusException(400, "The blob is not Base64"); //NOPMD PreserveStackTrace - the client's error, answered as a status
        }
        documents.putBlob(Caller.name(), id, name, data);
        return new BlobDto("");
    }

    @Override
    public BlobDto blob(String id, String name) throws Exception {
        return new BlobDto(java.util.Base64.getEncoder().encodeToString(documents.blob(Caller.name(), id, name)));
    }
}
