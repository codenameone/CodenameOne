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
package com.codenameone.office.server.keys;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.KeyDto;
import com.codenameone.office.api.WrapDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Stores and hands out end-to-end keys. Authorization: anyone signed in
/// publishes their own keys; only members read a document's keys, and only
/// their own wraps; only the owner stores wraps, and only for the current
/// epoch (adding a member) or the next one (a rotation, as after an unshare).
@Component
public class KeyService {
    /// The longest public key text accepted: the keys line plus the account's device
    /// certificates, each about 7K of hybrid key and signature.
    static final int MAX_KEYS = 256 * 1024;

    private final DeviceKeyRepository keys;
    private final DocumentWrapRepository wraps;
    private final Documents documents;
    private final OfficeDocumentRepository docs;

    /// The key service.
    public KeyService(DeviceKeyRepository keys, DocumentWrapRepository wraps, Documents documents,
            OfficeDocumentRepository docs) {
        this.keys = keys;
        this.wraps = wraps;
        this.documents = documents;
        this.docs = docs;
    }

    /// Publishes `text` as `username`'s keys; the text must name the caller.
    public KeyDto publish(String username, String text) throws IOException {
        if (text == null || text.length() > MAX_KEYS || !text.startsWith(username + "\t")) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        DeviceKey row = keys.findById(username);
        if (row == null) {
            row = new DeviceKey();
            row.setUsername(username);
            row.setKeys(text);
            keys.insert(row);
        } else {
            row.setKeys(text);
            keys.save(row);
        }
        return new KeyDto(username, text);
    }

    /// The caller's own published bundle, or null when none.
    public KeyDto own(String username) throws IOException {
        DeviceKey row = keys.findById(username);
        return row == null ? null : new KeyDto(username, row.getKeys());
    }

    /// The published keys of the document's owner and every member.
    public List<KeyDto> members(String username, String id) throws IOException {
        documents.role(username, id);
        List<KeyDto> out = new ArrayList<KeyDto>();
        OfficeDocument doc = docs.findById(id);
        add(out, doc.getOwner());
        for (String member : documents.memberNames(id)) {
            add(out, member);
        }
        return out;
    }

    private void add(List<KeyDto> out, String user) throws IOException {
        DeviceKey row = keys.findById(user);
        if (row != null) {
            out.add(new KeyDto(user, row.getKeys()));
        }
    }

    /// The caller's own wraps, every epoch.
    public List<WrapDto> wraps(String username, String id) throws IOException {
        documents.role(username, id);
        List<WrapDto> out = new ArrayList<WrapDto>();
        for (DocumentWrap w : wraps.findByDocumentId(id)) {
            if (w.getRecipient().equals(username)) {
                out.add(new WrapDto(w.getEpoch(), w.getRecipient(), w.getLine()));
            }
        }
        return out;
    }

    /// The highest epoch stored for a document, 0 for none.
    public int epoch(String id) throws IOException {
        int max = 0;
        for (DocumentWrap w : wraps.findByDocumentId(id)) {
            max = Math.max(max, w.getEpoch());
        }
        return max;
    }

    /// Stores newline separated `W1` lines for `epoch`.
    public List<WrapDto> rotate(String username, String id, int epoch, String lines) throws IOException {
        if (!Documents.OWNER.equals(documents.role(username, id))) {
            throw new ResponseStatusException(403, "Only the owner changes the document key");
        }
        int current = epoch(id);
        if (epoch < 1 || lines == null || epoch != current && epoch != current + 1) {
            throw new ResponseStatusException(409, "The document key changed; fetch it again");
        }
        int at = 0;
        while (at < lines.length()) {
            int end = lines.indexOf('\n', at);
            if (end < 0) {
                end = lines.length();
            }
            store(username, id, epoch, lines.substring(at, end));
            at = end + 1;
        }
        return wraps(username, id);
    }

    private void store(String username, String id, int epoch, String line) throws IOException {
        if (line.length() == 0) {
            return;
        }
        String[] f = fields(line);
        if (f.length != 4 || !"W1".equals(f[0]) || !String.valueOf(epoch).equals(f[1]) || !username.equals(f[2])) {
            throw new ResponseStatusException(400, "Not a key wrap for this epoch");
        }
        String recipient = Accounts.email(f[3]);
        if (!recipient.equals(username) && !documents.isMember(id, recipient)) {
            throw new ResponseStatusException(400, "Wraps go to members only");
        }
        String key = id + "/" + epoch + "/" + recipient;
        DocumentWrap row = wraps.findById(key);
        if (row == null) {
            row = new DocumentWrap();
            row.setId(key);
            row.setDocumentId(id);
            row.setEpoch(epoch);
            row.setRecipient(recipient);
            row.setLine(line);
            wraps.insert(row);
        } else {
            row.setLine(line);
            wraps.save(row);
        }
    }

    /// Drops every wrap of the document, so its next key starts again at epoch 1.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    public void forgetAll(String id) throws IOException {
        for (DocumentWrap w : wraps.findByDocumentId(id)) {
            wraps.deleteById(w.getId());
        }
    }

    /// Drops every wrap addressed to `user`, as after an unshare.
    public void forget(String id, String user) throws IOException {
        String u = Accounts.email(user);
        for (DocumentWrap w : wraps.findByDocumentId(id)) {
            if (w.getRecipient().equals(u)) {
                wraps.deleteById(w.getId());
            }
        }
    }

    private static String[] fields(String line) {
        String[] out = new String[4];
        int at = 0;
        for (int i = 0; i < 4; i++) {
            int tab = line.indexOf('\t', at);
            if (tab < 0) {
                return new String[0];
            }
            out[i] = line.substring(at, tab);
            at = tab + 1;
        }
        return out;
    }
}
