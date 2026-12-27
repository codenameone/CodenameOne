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
package com.codenameone.office.e2ee;

import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.security.Cipher;
import com.codename1.security.CryptoException;
import com.codename1.security.Hkdf;
import com.codename1.security.HybridKem;
import com.codename1.security.SecretKey;
import com.codename1.security.SecureRandom;
import com.codename1.util.Base64;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// One member's view of an end-to-end encrypted document: its epoch keys, the
/// members' public keys, and the last sequence number accepted from each sender.
///
/// A sealed message is one line the server can store and relay but not read:
///
/// `E1 TAB seq@replica TAB epoch TAB sender TAB kind TAB alg TAB iv TAB ciphertext TAB signature`
///
/// The second field has the shape of an operation id, so the relay's de-duplication
/// and acknowledgement work unchanged. The ciphertext is AES-256-GCM under the epoch
/// key with the document id, epoch, kind, sender, replica and sequence number as
/// associated data; the signature, by the sender's device key, covers all of that
/// plus the IV and ciphertext. A receiver checks the sender is a member, verifies,
/// requires the sequence number to grow per sender, replica and kind, and only then
/// decrypts.
///
/// A document key reaches a member as a wrap line,
/// `W1 TAB epoch TAB sender TAB recipient TAB alg TAB body TAB signature TAB device`, the
/// key encrypted under a secret only the recipient device's hybrid KEM key recovers,
/// signed by the sharer's device so the server cannot hand a member a key of its own
/// choosing. An account has a device for each phone, tablet and computer it signed in
/// on, and each gets a wrap of its own, named by `device` ([MemberKeys#deviceId()]); the
/// field is not signed because the KEM already binds a wrap to the one device that can
/// open it. A wrap without it was written before devices were told apart, for the
/// account's only device. The sender and the sender of a sealed message are accounts:
/// whichever of the account's devices signed is found by trying them.
///
/// Who receives a key is the document's own record, never the server's member list.
/// The owner's wrap to themselves carries the *roster* after the key: every reader the
/// owner shared with, and the account root their keys were vouched under at the time.
/// It is encrypted and signed like the key, so the server can neither read it nor add
/// a name to it, and a new epoch is wrapped for the roster alone: an account the
/// server lists as a member that the owner never shared with gets nothing. A server
/// that hands back an older copy of that wrap can only make a reader miss the next
/// key, which is the rollback any relay can do.
public final class DocumentCrypto {
    /// The kind of a batch of CRDT operations.
    public static final String OPS = "ops";
    /// The kind of a document snapshot.
    public static final String SNAPSHOT = "snapshot";
    /// The kind of a presence frame.
    public static final String PRESENCE = "presence";
    /// The kind of a file or picture blob.
    public static final String BLOB = "blob";

    private static final String HASH = "SHA-256";

    private final String documentId;
    private final DeviceIdentity identity;
    // every device whose keys this document knows, by account and device id
    private final Map<String, MemberKeys> members = new LinkedHashMap<String, MemberKeys>();
    // the device a sender account's messages from one replica verified under, so the
    // account's devices are tried once per replica rather than for every message
    private final Map<String, MemberKeys> signers = new HashMap<String, MemberKeys>();
    private final String device;
    /// The readers the owner shared with, each with the account root seen then ("" when
    /// the account had no certificate chain). This device is always a reader.
    private final Map<String, String> roster = new LinkedHashMap<String, String>();
    // true while the newest own wrap read has no roster section; EDT only
    private boolean rosterLegacy;
    private boolean rosterSeen;
    private ReaderCheck legacyReaders = ACCEPT_ALL;

    /// Decides which members of a document shared before readers were recorded become
    /// its readers when its key next moves on.
    public interface ReaderCheck {
        /// Whether `keys` may be a reader.
        ///
        /// #### Parameters
        ///
        /// - `keys`: a member's keys
        ///
        /// #### Returns
        ///
        /// true to keep them as a reader
        boolean accepts(MemberKeys keys);
    }

    private static final ReaderCheck ACCEPT_ALL = k -> true;

    /// Sets the rule [ReaderCheck] applies; the default accepts every member.
    ///
    /// #### Parameters
    ///
    /// - `check`: the rule, or null for the default
    public void setLegacyReaders(ReaderCheck check) {
        legacyReaders = check == null ? ACCEPT_ALL : check;
    }
    /// False writes this account's own wrap as it was before readers were recorded in
    /// it, the bare key: how a test makes a document that was shared back then.
    boolean writeRoster = true;
    private int rosterEpoch = -1;
    private final Map<Integer, byte[]> keys = new HashMap<Integer, byte[]>();
    private final Map<String, Long> lastSeq = new HashMap<String, Long>();
    private int epoch = -1;
    /// The highest epoch whose key arrived under a member's current signing key. A
    /// retired key verifies only content of epochs below it: what it signed before the
    /// member moved, never anything new.
    private int floor;
    private long nextSeq = 1;
    private int rejected;

    /// The crypto state of a document for this device.
    ///
    /// #### Parameters
    ///
    /// - `documentId`: the document id
    /// - `identity`: this device's keys
    public DocumentCrypto(String documentId, DeviceIdentity identity) {
        this.documentId = documentId;
        this.identity = identity;
        MemberKeys mine = identity.publicKeys();
        this.device = mine.deviceId();
        addMember(mine);
    }

    /// Adds or replaces the public keys of one of a member's devices; every device of an
    /// account added here is a device a new key is wrapped for.
    ///
    /// #### Parameters
    ///
    /// - `keys`: the device's keys
    public void addMember(MemberKeys keys) {
        members.put(keys.member + "\n" + keys.deviceId(), keys.verifyHistory() ? keys : keys.base());
    }

    // the devices of `account` this document knows
    List<MemberKeys> devicesOf(String account) {
        List<MemberKeys> out = new ArrayList<MemberKeys>();
        for (MemberKeys m : members.values()) {
            if (m.member.equals(account)) {
                out.add(m);
            }
        }
        return out;
    }

    private boolean hasAccount(String account) {
        for (MemberKeys m : members.values()) {
            if (m.member.equals(account)) {
                return true;
            }
        }
        return false;
    }

    /// Starts the document's first epoch with a fresh random key.
    ///
    /// #### Returns
    ///
    /// a wrap line for every current member
    public List<String> createFirstEpoch() {
        return newEpoch();
    }

    /// Removes members and moves to a new epoch whose key only the rest receive. What
    /// a removed member already had stays readable to them; nothing sealed from now on is.
    ///
    /// #### Parameters
    ///
    /// - `removed`: the member ids to drop
    ///
    /// #### Returns
    ///
    /// a wrap line for every remaining member
    public List<String> rotate(Collection<String> removed) {
        for (String m : removed) {
            if (!m.equals(identity.getMember())) {
                // every device of the account: a member's tablet keeps no key the phone lost
                java.util.Iterator<MemberKeys> it = members.values().iterator();
                while (it.hasNext()) {
                    if (it.next().member.equals(m)) {
                        it.remove();
                    }
                }
                roster.remove(m);
            }
        }
        signers.clear();
        return newEpoch();
    }

    private List<String> newEpoch() {
        int next = epoch < 0 ? 1 : epoch + 1;
        byte[] key = SecureRandom.bytes(32);
        keys.put(Integer.valueOf(next), key);
        epoch = next;
        if (rosterLegacy) {
            // a document shared before its readers were written down: the people it is
            // shared with now are its readers, or rotating would lock every one of them out
            // as far as the device's own rule lets it: at the stricter level only people
            // whose safety number was compared
            for (MemberKeys m : members.values()) {
                if (legacyReaders.accepts(m)) {
                    addReader(m.member, null);
                }
            }
            rosterLegacy = false;
        }
        List<String> out = new ArrayList<String>();
        for (MemberKeys m : members.values()) {
            // the roster decides, not who the server says is a member
            if (isReader(m.member)) {
                out.add(wrap(m, next, key));
            }
        }
        rosterEpoch = next;
        return out;
    }

    /// Whether the owner shared this document with `member`: the only people a key is
    /// ever wrapped for. This device's own account always is one.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    ///
    /// #### Returns
    ///
    /// true for a reader
    public boolean isReader(String member) {
        return identity.getMember().equals(member) || roster.containsKey(member)
                || rosterLegacy && hasAccount(member);
    }

    /// The account root `member` had when the owner shared with them, for a device
    /// that never saw this member to pin instead of trusting the server's first answer.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    ///
    /// #### Returns
    ///
    /// the root, or null when the member is no reader or had no certificate chain
    public String rosterRoot(String member) {
        String root = roster.get(member);
        return root == null || root.length() == 0 ? null : root;
    }

    /// Records that the owner shares with `member`, before [#share] or [#shareHistory]
    /// wraps a key for them.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    /// - `root`: the account root their keys are vouched under, or null
    public void addReader(String member, String root) {
        if (!identity.getMember().equals(member)) {
            roster.put(member, root == null ? "" : root);
        }
    }

    /// The current epoch's key wrapped again for every device of this account the document
    /// knows, this one included: those wraps carry the roster, so they are stored again
    /// after every change to who the document is shared with, or another device of the
    /// account would rotate the key for the readers it last saw.
    ///
    /// #### Returns
    ///
    /// the wrap lines
    public List<String> ownWraps() {
        List<String> out = new ArrayList<String>();
        byte[] key = keys.get(Integer.valueOf(epoch));
        for (MemberKeys m : devicesOf(identity.getMember())) {
            out.add(wrap(m, epoch, key));
        }
        return out;
    }

    // member TAB root, one reader a line; neither can hold a TAB or a line break
    private byte[] rosterBytes() {
        // the first line marks a wrap that has a roster, an empty one included: a wrap
        // of the bare key is one written before readers were recorded
        StringBuilder b = new StringBuilder("R1\n");
        for (Map.Entry<String, String> e : roster.entrySet()) {
            b.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        return Envelope.utf8(b.toString());
    }

    private void readRoster(byte[] plain, int from) {
        String text;
        try {
            text = new String(plain, from, plain.length - from, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return;
        }
        roster.clear();
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            int tab = text.indexOf('\t', at);
            if (tab > at && tab <= end) {
                roster.put(text.substring(at, tab), text.substring(tab + 1, end));
            }
            at = end + 1;
        }
    }

    /// Wraps the current epoch key for one member, after sharing the document with them.
    ///
    /// #### Parameters
    ///
    /// - `recipient`: the member's keys, which this also adds to the member list
    ///
    /// #### Returns
    ///
    /// the wrap line
    public String share(MemberKeys recipient) {
        addMember(recipient);
        return wrap(recipient, epoch, keys.get(Integer.valueOf(epoch)));
    }

    /// The wrap of every epoch key this device holds for `recipient`: a device a member
    /// added, which has to read what was written before it came, or one that replaced its
    /// keys -- follow that with [#rotate] so the retired key's epochs end.
    ///
    /// #### Parameters
    ///
    /// - `recipient`: the device's keys
    ///
    /// #### Returns
    ///
    /// the wrap lines, oldest epoch first, then the current epoch's wraps for this
    /// account's own devices, with the roster, when the recipient is someone else's
    public List<String> shareHistory(MemberKeys recipient) {
        addMember(recipient);
        List<String> out = new ArrayList<String>();
        for (int ep = 1; ep <= epoch; ep++) {
            byte[] k = keys.get(Integer.valueOf(ep));
            if (k != null) {
                out.add(wrap(recipient, ep, k));
            }
        }
        if (epoch > 0 && !recipient.member.equals(identity.getMember())) {
            // and this account's own wraps again: they are where the roster is kept
            out.addAll(ownWraps());
        }
        return out;
    }

    /// The epoch a wrap line is for.
    ///
    /// #### Parameters
    ///
    /// - `line`: a wrap line
    ///
    /// #### Returns
    ///
    /// the epoch, or -1 when it is no wrap line
    public static int wrapEpoch(String line) {
        String[] f = wrapFields(line);
        return f == null ? -1 : Envelope.parseInt(f[1]);
    }

    /// The account a wrap line is for.
    ///
    /// #### Parameters
    ///
    /// - `line`: a wrap line
    ///
    /// #### Returns
    ///
    /// the account, or null when it is no wrap line
    public static String wrapRecipient(String line) {
        String[] f = wrapFields(line);
        return f == null ? null : f[3];
    }

    /// The device a wrap line is for.
    ///
    /// #### Parameters
    ///
    /// - `line`: a wrap line
    ///
    /// #### Returns
    ///
    /// its [MemberKeys#deviceId()], or null for a wrap written before devices were told
    /// apart, and for what is no wrap line
    public static String wrapDevice(String line) {
        String[] f = wrapFields(line);
        return f == null || f.length < 8 ? null : f[7];
    }

    private static String[] wrapFields(String line) {
        String[] f = Envelope.fields(line, 8);
        if (f == null) {
            f = Envelope.fields(line, 7);
        }
        return f == null || !"W1".equals(f[0]) ? null : f;
    }

    // the device of `account` that signed `message`, under its current key; null for none
    private MemberKeys signedBy(String account, int alg, byte[] message, byte[] sig) {
        for (MemberKeys d : devicesOf(account)) {
            if (alg == d.signAlgorithm && HybridSigner.verify(alg, d.signPublic, message, sig)) {
                return d;
            }
        }
        return null;
    }

    // the device of `account` that signed `message` under a key it retired; null for none
    private MemberKeys signedBeforeBy(String account, int alg, byte[] message, byte[] sig) {
        for (MemberKeys d : devicesOf(account)) {
            if (retiredVerify(d, alg, message, sig)) {
                return d;
            }
        }
        return null;
    }

    private static boolean retiredVerify(MemberKeys sender, int alg, byte[] message, byte[] sig) {
        for (MemberKeys r : sender.retired) {
            if (r.signAlgorithm == alg && HybridSigner.verify(alg, r.signPublic, message, sig)) {
                return true;
            }
        }
        return false;
    }

    private static String wrapInfo(String documentId, int ep, String sender, String recipient) {
        return "W1\n" + documentId + "\n" + ep + "\n" + sender + "\n" + recipient;
    }

    private String wrap(MemberKeys to, int ep, byte[] key) {
        byte[] info = Envelope.utf8(wrapInfo(documentId, ep, identity.getMember(), to.member));
        byte[][] kem = HybridKem.encapsulate(to.kemPublic);
        byte[] kek = Hkdf.derive(HASH, null, kem[0], info, 32);
        byte[] iv = SecureRandom.bytes(12);
        // this account's own wraps carry the roster after the key
        byte[] plain = to.member.equals(identity.getMember()) && writeRoster
                ? Envelope.concat(key, rosterBytes()) : key;
        byte[] body = Envelope.concat(Envelope.concat(kem[1], iv), gcmSeal(kek, iv, info, plain));
        Signer s = identity.getSigner();
        byte[] sig = s.sign(Envelope.concat(info, body));
        return "W1\t" + ep + "\t" + identity.getMember() + "\t" + to.member + "\t" + s.algorithm() + "\t"
                + Base64.encodeNoNewline(body) + "\t" + Base64.encodeNoNewline(sig) + "\t" + to.deviceId();
    }

    /// Takes a wrapped epoch key addressed to this device.
    ///
    /// #### Parameters
    ///
    /// - `line`: a wrap line
    ///
    /// #### Returns
    ///
    /// false when it is not for this member, not signed by a device of a member, or does
    /// not decrypt -- each counted in [#getRejected()] -- and, without counting it, when it
    /// is for another device of this account
    public boolean acceptWrap(String line) {
        String[] f = wrapFields(line);
        if (f == null || !identity.getMember().equals(f[3])) {
            return reject();
        }
        if (f.length == 8 && !device.equals(f[7])) {
            // the account's other devices' wraps come back with this one's: nothing wrong
            return false;
        }
        int ep = Envelope.parseInt(f[1]);
        int alg = Envelope.parseInt(f[4]);
        byte[] body = Envelope.b64(f[5]);
        byte[] sig = Envelope.b64(f[6]);
        int head = HybridKem.CIPHERTEXT_BYTES + 12;
        if (ep < 1 || !hasAccount(f[2]) || alg < 0 || body == null || body.length <= head) {
            return reject();
        }
        byte[] info = Envelope.utf8(wrapInfo(documentId, ep, f[2], f[3]));
        byte[] signed = Envelope.concat(info, body);
        boolean current = signedBy(f[2], alg, signed, sig) != null;
        if (!current && signedBeforeBy(f[2], alg, signed, sig) == null) {
            return reject();
        }
        byte[] ct = new byte[HybridKem.CIPHERTEXT_BYTES];
        byte[] iv = new byte[12];
        byte[] sealed = new byte[body.length - head];
        System.arraycopy(body, 0, ct, 0, ct.length);
        System.arraycopy(body, ct.length, iv, 0, 12);
        System.arraycopy(body, head, sealed, 0, sealed.length);
        byte[] kek = Hkdf.derive(HASH, null, HybridKem.decapsulate(identity.kemPrivate(), ct), info, 32);
        byte[] opened = gcmOpen(kek, iv, info, sealed);
        boolean own = identity.getMember().equals(f[2]);
        // only a wrap this account made for itself carries more than the key
        if (opened == null || opened.length < 32 || opened.length > 32 && !own) {
            return reject();
        }
        byte[] key = opened;
        if (opened.length > 32) {
            key = new byte[32];
            System.arraycopy(opened, 0, key, 0, 32);
        }
        if (own && current && ep >= rosterEpoch) {
            // once a wrap with a roster was read, an older bare one served again does not
            // turn the document back into one whose readers are whoever the server lists
            // (the key in it is still taken: an older build on another of this account's
            // devices writes bare wraps, and its epochs must stay readable here)
            if (opened.length > 32 || !rosterSeen) {
                rosterSeen |= opened.length > 32;
                rosterLegacy = opened.length == 32;
                // the newest epoch's roster is the document's list of readers
                rosterEpoch = ep;
                readRoster(opened, 32);
            }
        }
        keys.put(Integer.valueOf(ep), key);
        if (current) {
            if (ep > epoch) {
                epoch = ep;
            }
            if (ep > floor) {
                floor = ep;
            }
        }
        return true;
    }

    /// The epoch new messages are sealed under, or -1 before any key arrived.
    ///
    /// #### Returns
    ///
    /// the epoch
    public int getEpoch() {
        return epoch;
    }

    /// How many messages and wraps were refused, for diagnostics and tests.
    ///
    /// #### Returns
    ///
    /// the count
    public int getRejected() {
        return rejected;
    }

    private boolean reject() {
        rejected++;
        return false;
    }

    private byte[] refuse() {
        rejected++;
        return null;
    }

    private static String aad(String documentId, int ep, String kind, String sender, String replica, long seq) {
        return "E1\n" + documentId + "\n" + ep + "\n" + kind + "\n" + sender + "\n" + replica + "\n" + seq;
    }

    /// Seals a message with an explicit sequence number.
    ///
    /// #### Parameters
    ///
    /// - `kind`: what the message is, [#OPS] or another kind constant
    /// - `replica`: the replica (session) it comes from, with no tab, newline or `@`
    /// - `seq`: a number greater than any this replica sent for this kind
    /// - `plain`: the message
    ///
    /// #### Returns
    ///
    /// the envelope line
    public String seal(String kind, String replica, long seq, byte[] plain) {
        if (epoch < 0) {
            throw new IllegalStateException("no document key yet");
        }
        String sender = identity.getMember();
        byte[] aad = Envelope.utf8(aad(documentId, epoch, kind, sender, replica, seq));
        byte[] iv = SecureRandom.bytes(12);
        byte[] ct = gcmSeal(keys.get(Integer.valueOf(epoch)), iv, aad, plain);
        Signer s = identity.getSigner();
        byte[] sig = s.sign(Envelope.concat(Envelope.concat(aad, iv), ct));
        return "E1\t" + seq + "@" + replica + "\t" + epoch + "\t" + sender + "\t" + kind + "\t" + s.algorithm()
                + "\t" + Base64.encodeNoNewline(iv) + "\t" + Base64.encodeNoNewline(ct) + "\t"
                + Base64.encodeNoNewline(sig);
    }

    /// Seals a message numbered by this object, for kinds with no counter of their own.
    ///
    /// #### Parameters
    ///
    /// - `kind`: what the message is
    /// - `replica`: the replica it comes from
    /// - `plain`: the message
    ///
    /// #### Returns
    ///
    /// the envelope line
    public String seal(String kind, String replica, byte[] plain) {
        return seal(kind, replica, nextSeq++, plain);
    }

    /// Verifies and decrypts a message.
    ///
    /// #### Parameters
    ///
    /// - `line`: the envelope line
    /// - `kind`: the kind expected here; another kind is refused
    ///
    /// #### Returns
    ///
    /// the message, or null when it is forged, tampered with, replayed, out of order,
    /// of another kind, or sealed under an epoch this member has no key for
    public byte[] open(String line, String kind) {
        return open(line, kind, true);
    }

    /// Verifies and decrypts a [#BLOB]: content-addressed, so read in any order and as often
    /// as needed, which the ordering check of [#open(String, String)] would refuse. The
    /// envelope is still authenticated and signed by a member; the reader checks the
    /// content against the hash it was named by.
    ///
    /// #### Parameters
    ///
    /// - `line`: the envelope line
    ///
    /// #### Returns
    ///
    /// the blob, or null when it is forged, tampered with or of another kind
    public byte[] openBlob(String line) {
        return open(line, BLOB, false);
    }

    private byte[] open(String line, String kind, boolean ordered) {
        String[] f = Envelope.fields(line, 9);
        if (f == null || !"E1".equals(f[0]) || !kind.equals(f[4])) {
            return refuse();
        }
        int at = f[1].indexOf('@');
        long seq = at > 0 ? Envelope.parseLong(f[1].substring(0, at)) : -1;
        String replica = at > 0 ? f[1].substring(at + 1) : "";
        int ep = Envelope.parseInt(f[2]);
        int alg = Envelope.parseInt(f[5]);
        byte[] iv = Envelope.b64(f[6]);
        byte[] ct = Envelope.b64(f[7]);
        byte[] sig = Envelope.b64(f[8]);
        byte[] key = keys.get(Integer.valueOf(ep));
        if (seq < 0 || replica.length() == 0 || !hasAccount(f[3]) || alg < 0 || iv == null
                || iv.length != 12 || ct == null || key == null) {
            return refuse();
        }
        byte[] aad = Envelope.utf8(aad(documentId, ep, kind, f[3], replica, seq));
        byte[] signed = Envelope.concat(Envelope.concat(aad, iv), ct);
        // a replica is one device's, so the device that signed its last message is tried first
        String signer = f[3] + "\n" + replica;
        MemberKeys known = signers.get(signer);
        MemberKeys sender = known != null && alg == known.signAlgorithm
                && HybridSigner.verify(alg, known.signPublic, signed, sig) ? known : signedBy(f[3], alg, signed, sig);
        boolean current = sender != null;
        if (!current && (ep >= floor || signedBeforeBy(f[3], alg, signed, sig) == null)) {
            return refuse();
        }
        if (current) {
            signers.put(signer, sender);
        }
        String slot = f[3] + "\n" + replica + "\n" + kind;
        Long last = lastSeq.get(slot);
        if (ordered && last != null && seq <= last.longValue()) {
            return refuse();
        }
        byte[] plain = gcmOpen(key, iv, aad, ct);
        if (plain == null) {
            return refuse();
        }
        if (ordered) {
            lastSeq.put(slot, Long.valueOf(seq));
        }
        return plain;
    }

    /// Seals operations, one envelope per replica so each carries a valid operation id
    /// (the replica's highest counter) for the relay to acknowledge.
    ///
    /// #### Parameters
    ///
    /// - `ops`: the operations
    ///
    /// #### Returns
    ///
    /// the envelope lines, newline separated
    public String sealOps(List<Op> ops) {
        Map<String, List<Op>> byReplica = new LinkedHashMap<String, List<Op>>();
        for (Op op : ops) {
            String r = op.getId().getReplica();
            List<Op> l = byReplica.get(r);
            if (l == null) {
                l = new ArrayList<Op>();
                byReplica.put(r, l);
            }
            l.add(op);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<Op>> e : byReplica.entrySet()) {
            long top = 0;
            for (Op op : e.getValue()) {
                top = Math.max(top, op.getId().getCounter());
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(seal(OPS, e.getKey(), top, Envelope.utf8(OpCodec.encodeAll(e.getValue()))));
        }
        return sb.toString();
    }

    /// Opens a frame of operation envelopes, dropping any line that fails to open and
    /// any operation whose replica is not the envelope's.
    ///
    /// #### Parameters
    ///
    /// - `text`: envelope lines, newline separated
    ///
    /// #### Returns
    ///
    /// the operations that verified
    public List<Op> openOps(String text) {
        List<Op> out = new ArrayList<Op>();
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            int stop = end > at && text.charAt(end - 1) == '\r' ? end - 1 : end;
            String line = text.substring(at, stop);
            at = end + 1;
            if (line.length() == 0) {
                continue;
            }
            byte[] plain = open(line, OPS);
            if (plain == null) {
                continue;
            }
            int sep = line.indexOf('@');
            String replica = line.substring(sep + 1, line.indexOf('\t', sep));
            for (Op op : OpCodec.decodeAll(Envelope.text(plain))) {
                if (replica.equals(op.getId().getReplica())) {
                    out.add(op);
                }
            }
        }
        return out;
    }

    /// A keyed name for a blob of content `hash`: the relay or the shared folder sees the
    /// name, never the hash, so it cannot tell which clip a blob holds.
    ///
    /// #### Parameters
    ///
    /// - `hash`: the content hash
    ///
    /// #### Returns
    ///
    /// the name, hex
    public String blobName(String hash) {
        if (epoch < 0) {
            throw new IllegalStateException("no document key yet");
        }
        return com.codename1.security.Hash.toHex(com.codename1.security.Hmac.create("SHA-256",
                keys.get(Integer.valueOf(epoch))).doFinal(Envelope.utf8("blob\n" + documentId + "\n" + hash)));
    }

    /// The sealer [com.codenameone.office.sync.ClipBlobs] encrypts a session's clips with:
    /// each blob is a [#BLOB] envelope under the document key.
    ///
    /// #### Parameters
    ///
    /// - `replica`: the replica sealing, with no tab, newline or `@`
    ///
    /// #### Returns
    ///
    /// the sealer
    public com.codenameone.office.sync.ClipBlobs.Sealer clipSealer(String replica) {
        return new ClipSealer(this, replica);
    }

    private static final class ClipSealer implements com.codenameone.office.sync.ClipBlobs.Sealer {
        private final DocumentCrypto crypto;
        private final String replica;

        ClipSealer(DocumentCrypto crypto, String replica) {
            this.crypto = crypto;
            this.replica = replica;
        }

        @Override
        public byte[] seal(byte[] plain) {
            return Envelope.utf8(crypto.seal(BLOB, replica, plain));
        }

        @Override
        public byte[] open(byte[] sealed) {
            return crypto.openBlob(new String(sealed, java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override
        public String name(String hash) {
            return crypto.blobName(hash);
        }
    }

    /// AES-GCM through the platform's cipher: the cipher text followed by the 16-byte tag.
    private static byte[] gcmSeal(byte[] key, byte[] iv, byte[] aad, byte[] plain) {
        return Cipher.aesEncrypt(Cipher.AES_GCM, new SecretKey("AES", key), iv, aad, plain);
    }

    /// The plain text, or null when the tag does not verify. A platform without AES-GCM throws
    /// instead: that is no tampered update, and must not be dropped as one.
    private static byte[] gcmOpen(byte[] key, byte[] iv, byte[] aad, byte[] sealed) {
        SecretKey k = new SecretKey("AES", key);
        try {
            return Cipher.aesDecrypt(Cipher.AES_GCM, k, iv, aad, sealed);
        } catch (CryptoException tampered) {
            // one that cannot seal throws its own error from this; the output is discarded
            Cipher.aesEncrypt(Cipher.AES_GCM, k, iv, aad, new byte[1]);
            return null;
        }
    }
}
