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
import com.codenameone.office.server.Ids;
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
    /// The longest keys line accepted; certificates are counted apart.
    static final int MAX_KEYS = 256 * 1024;

    /// The longest certificate line accepted: about 7K of hybrid key and signature.
    static final int MAX_CERTIFICATE = 32 * 1024;

    /// The most certificates one account keeps: a device, a vouch and a revocation
    /// each, for hundreds of devices.
    static final int MAX_CERTIFICATES = 2000;

    private final DeviceKeyRepository keys;
    private final DocumentWrapRepository wraps;
    private final DeviceCertificateRepository certificates;
    private final Documents documents;
    private final OfficeDocumentRepository docs;

    /// The key service.
    public KeyService(DeviceKeyRepository keys, DocumentWrapRepository wraps, Documents documents,
            OfficeDocumentRepository docs, DeviceCertificateRepository certificates) {
        this.keys = keys;
        this.certificates = certificates;
        this.wraps = wraps;
        this.documents = documents;
        this.docs = docs;
    }

    /// Publishes `text` as `username`'s keys; the text must name the caller. The
    /// first line is the keys; every further line is a device certificate, stored as
    /// a row of its own and added to the ones already stored, so a write from a stale
    /// copy cannot drop another device's certificate or revocation.
    public KeyDto publish(String username, String text) throws IOException {
        if (text == null || !text.startsWith(username + "\t")) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        int nl = text.indexOf('\n');
        String line = nl < 0 ? text : text.substring(0, nl);
        if (line.length() > MAX_KEYS) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        List<String> certs = new ArrayList<String>();
        int at = nl < 0 ? text.length() : nl + 1;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            String c = text.substring(at, end);
            if (c.length() > MAX_CERTIFICATE) {
                throw new ResponseStatusException(400, "Certificate too long");
            }
            if (c.length() > 0 && !certs.contains(c)) {
                certs.add(c);
            }
            at = end + 1;
        }
        List<DeviceCertificate> stored = certificates.findByUsername(username);
        long seq = 0;
        for (DeviceCertificate d : stored) {
            certs.remove(d.getLine());
            seq = Math.max(seq, d.getSeq());
        }
        if (stored.size() + certs.size() > MAX_CERTIFICATES) {
            throw new ResponseStatusException(400, "Too many device certificates");
        }
        for (String c : certs) {
            DeviceCertificate d = new DeviceCertificate();
            d.setId(username + "/" + Ids.sha256(c));
            d.setUsername(username);
            d.setSeq(++seq);
            d.setLine(c);
            certificates.insert(d);
        }
        DeviceKey row = keys.findById(username);
        if (row == null) {
            row = new DeviceKey();
            row.setUsername(username);
            row.setKeys(line);
            keys.insert(row);
        } else {
            row.setKeys(line);
            keys.save(row);
        }
        return new KeyDto(username, bundle(username, line));
    }

    /// The caller's own published bundle; its keys are null when none.
    public KeyDto own(String username) throws IOException {
        DeviceKey row = keys.findById(username);
        // An account with nothing published yet is an answer, not a missing resource:
        // a null return is served as 404, which the client's await reports as a failure,
        // so every fresh account's first device setup failed. Keys null means "none yet".
        return new KeyDto(username, row == null ? null : bundle(username, row.getKeys()));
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
            out.add(new KeyDto(user, bundle(user, row.getKeys())));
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

    /// Drops everything kept for an account that is being deleted: its published
    /// device keys, its certificates and every key wrapped for it.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account
    public void forgetAccount(String user) throws IOException {
        String u = Accounts.email(user);
        if (keys.existsById(u)) {
            keys.deleteById(u);
        }
        for (DeviceCertificate c : certificates.findByUsername(u)) {
            certificates.deleteById(c.getId());
        }
        for (DocumentWrap w : wraps.findAll()) {
            if (w.getRecipient().equals(u)) {
                wraps.deleteById(w.getId());
            }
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

    private String bundle(String user, String keysLine) throws IOException {
        DeviceCertificate[] sorted = certificates.findByUsername(user).toArray(new DeviceCertificate[0]);
        for (int i = 1; i < sorted.length; i++) {
            DeviceCertificate d = sorted[i];
            int j = i - 1;
            while (j >= 0 && sorted[j].getSeq() > d.getSeq()) {
                sorted[j + 1] = sorted[j];
                j--;
            }
            sorted[j + 1] = d;
        }
        StringBuilder sb = new StringBuilder(keysLine);
        for (DeviceCertificate d : sorted) {
            sb.append('\n').append(d.getLine());
        }
        return sb.toString();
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
