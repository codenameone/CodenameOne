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

import com.codename1.backend.Crypto;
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
import java.util.Base64;
import java.util.List;

/// Stores and hands out end-to-end keys. Authorization: anyone signed in
/// publishes their own keys; only members read a document's keys, and only
/// their own wraps. The owner stores wraps for the current epoch (adding a member),
/// the next one (a rotation, as after an unshare), and any earlier one; any other
/// member stores wraps only for their own account and only for epochs that exist.
///
/// #### Devices
///
/// An account has a device for each phone, tablet and computer it signed in on, and
/// each device has keys of its own: the private half never leaves it. The server keeps
/// one [AccountDevice] row per device, filed under the device id -- the hex SHA-256 of
/// its KEM key, the key its wraps are encrypted to -- so a new device that publishes
/// while it waits to be approved never replaces the keys of a device in use, and a
/// device that moves to a new signing key replaces its own row. A bundle, as [#own]
/// and [#members] hand it out, is every device's keys line in the order the devices
/// first published, then the account's certificates.
///
/// A document key is wrapped for each device apart, since only that device's KEM key
/// opens it; a device wrap's line ends in a field naming the device, and is stored
/// under the document, the epoch, the account and that device. A device approved after
/// a document was written gets its keys from a device of the same account that has
/// them, which is why a member who is not the owner may store wraps for their own
/// account at an existing epoch.
@Component
public class KeyService {
    /// The longest keys line accepted; certificates are counted apart.
    static final int MAX_KEYS = 256 * 1024;

    /// The longest certificate line accepted: about 7K of hybrid key and signature.
    static final int MAX_CERTIFICATE = 32 * 1024;

    /// The most certificates one account keeps: a device, a vouch and a revocation
    /// each, for hundreds of devices.
    static final int MAX_CERTIFICATES = 2000;

    /// The most devices one account keeps published.
    static final int MAX_DEVICES = 200;

    private final AccountDeviceRepository keys;
    private final DocumentWrapRepository wraps;
    private final DeviceCertificateRepository certificates;
    private final Documents documents;
    private final OfficeDocumentRepository docs;

    /// The key service.
    public KeyService(AccountDeviceRepository keys, DocumentWrapRepository wraps, Documents documents,
            OfficeDocumentRepository docs, DeviceCertificateRepository certificates) {
        this.keys = keys;
        this.certificates = certificates;
        this.wraps = wraps;
        this.documents = documents;
        this.docs = docs;
    }

    /// Publishes `text` as `username`'s keys; the text must name the caller. The
    /// first line is the keys of one device, which replace that device's earlier ones
    /// and those of every device whose keys the line retires; the other devices
    /// keep theirs. Every further line is a device certificate, stored as a row of its
    /// own and added to the ones already stored, so a write from a stale copy cannot
    /// drop another device's certificate or revocation.
    public KeyDto publish(String username, String text) throws IOException {
        if (text == null || !text.startsWith(username + "\t")) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        int nl = text.indexOf('\n');
        String line = nl < 0 ? text : text.substring(0, nl);
        if (line.length() > MAX_KEYS) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        String[] k = split(line);
        if (k.length < 4 || (k.length - 4) % 4 != 0) {
            throw new ResponseStatusException(400, "Publish your own keys");
        }
        String device = deviceId(k[3]);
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
        List<AccountDevice> devices = keys.findByUsername(username);
        // a replaced device's keys go: its successor carries them, retired, in its own line
        for (int r = 4; r < k.length; r += 4) {
            String retired = deviceId(k[r + 2]);
            if (!retired.equals(device) && keys.existsById(username + "/" + retired)) {
                keys.deleteById(username + "/" + retired);
            }
        }
        AccountDevice row = keys.findById(username + "/" + device);
        if (row == null) {
            long last = 0;
            for (AccountDevice d : devices) {
                last = Math.max(last, d.getSeq());
            }
            if (devices.size() >= MAX_DEVICES) {
                throw new ResponseStatusException(400, "Too many devices");
            }
            row = new AccountDevice();
            row.setId(username + "/" + device);
            row.setUsername(username);
            row.setSeq(last + 1);
            row.setKeys(line);
            keys.insert(row);
        } else {
            row.setKeys(line);
            keys.save(row);
        }
        return own(username);
    }

    /// The device id of a keys line's base64 KEM key: the hex SHA-256 of the key.
    static String deviceId(String signPublic) throws IOException {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(signPublic);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(400, "Publish your own keys", e);
        }
        return Ids.hex(Crypto.sha256(key));
    }

    /// The caller's own published bundle; its keys are null when none.
    public KeyDto own(String username) throws IOException {
        // An account with nothing published yet is an answer, not a missing resource:
        // a null return is served as 404, which the client's await reports as a failure,
        // so every fresh account's first device setup failed. Keys null means "none yet".
        return new KeyDto(username, bundle(username));
    }

    /// Removes the keys one device of the caller's account published: a request another
    /// device turned down, or a device it revoked. Nothing is wrapped for them after.
    ///
    /// #### Parameters
    ///
    /// - `username`: the caller
    /// - `device`: the device id
    ///
    /// #### Returns
    ///
    /// the caller's bundle as it is now
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the store fails
    public KeyDto forgetDevice(String username, String device) throws IOException {
        if (!isDeviceId(device)) {
            throw new ResponseStatusException(400, "Not a device");
        }
        if (keys.existsById(username + "/" + device)) {
            keys.deleteById(username + "/" + device);
        }
        return own(username);
    }

    private static boolean isDeviceId(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) {
                return false;
            }
        }
        return true;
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
        String b = bundle(user);
        if (b != null) {
            out.add(new KeyDto(user, b));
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
        boolean owner = Documents.OWNER.equals(documents.role(username, id));
        int current = epoch(id);
        if (!owner && epoch > current) {
            throw new ResponseStatusException(403, "Only the owner changes the document key");
        }
        if (epoch < 1 || lines == null || epoch > current + 1) {
            throw new ResponseStatusException(409, "The document key changed; fetch it again");
        }
        List<String[]> parsed = new ArrayList<String[]>();
        int at = 0;
        while (at < lines.length()) {
            int end = lines.indexOf('\n', at);
            if (end < 0) {
                end = lines.length();
            }
            String line = lines.substring(at, end);
            if (line.length() > 0) {
                parsed.add(check(username, id, epoch, line, owner));
            }
            at = end + 1;
        }
        // every line is checked before any is stored: a refused batch stores nothing
        for (String[] f : parsed) {
            store(id, epoch, f);
        }
        return wraps(username, id);
    }

    // the fields of a wrap the caller may store, or the refusal
    private String[] check(String username, String id, int epoch, String line, boolean owner) throws IOException {
        String[] f = split(line);
        if (f.length != 7 && f.length != 8 || !"W1".equals(f[0]) || !String.valueOf(epoch).equals(f[1])
                || !username.equals(f[2]) || f.length == 8 && !isDeviceId(f[7])) {
            throw new ResponseStatusException(400, "Not a key wrap for this epoch");
        }
        String recipient = Accounts.email(f[3]);
        if (!owner && !recipient.equals(username)) {
            throw new ResponseStatusException(403, "Only the owner shares the document key");
        }
        if (!recipient.equals(username) && !documents.isMember(id, recipient)) {
            throw new ResponseStatusException(400, "Wraps go to members only");
        }
        return new String[] {recipient, f.length == 8 ? f[7] : null, line};
    }

    private void store(String id, int epoch, String[] wrap) throws IOException {
        String recipient = wrap[0];
        String line = wrap[2];
        // A key column holds 255 characters on MySQL, and an account name is up to 190 of
        // them before the 64 of a device id: the pair is hashed into one.
        String key = wrap[1] == null ? id + "/" + epoch + "/" + recipient
                : id + "/" + epoch + "/" + Ids.sha256(recipient + "/" + wrap[1]);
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
        for (AccountDevice d : keys.findByUsername(u)) {
            keys.deleteById(d.getId());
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

    // every device's keys line, oldest first, then the certificates; null for no device
    private String bundle(String user) throws IOException {
        AccountDevice[] devices = keys.findByUsername(user).toArray(new AccountDevice[0]);
        if (devices.length == 0) {
            return null;
        }
        for (int i = 1; i < devices.length; i++) {
            AccountDevice d = devices[i];
            int j = i - 1;
            while (j >= 0 && devices[j].getSeq() > d.getSeq()) {
                devices[j + 1] = devices[j];
                j--;
            }
            devices[j + 1] = d;
        }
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
        StringBuilder sb = new StringBuilder();
        for (AccountDevice d : devices) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(d.getKeys());
        }
        for (DeviceCertificate d : sorted) {
            sb.append('\n').append(d.getLine());
        }
        return sb.toString();
    }

    private static String[] split(String line) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (true) {
            int tab = line.indexOf('\t', at);
            if (tab < 0) {
                out.add(line.substring(at));
                return out.toArray(new String[0]);
            }
            out.add(line.substring(at, tab));
            at = tab + 1;
        }
    }
}
