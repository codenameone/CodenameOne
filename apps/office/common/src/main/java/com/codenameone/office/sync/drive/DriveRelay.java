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
package com.codenameone.office.sync.drive;

import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.storage.BlobFolder;
import com.codenameone.office.storage.BlobFolder.Blob;
import com.codenameone.office.storage.IncrementalFolder;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// One replica's end-to-end encrypted link to a shared document kept in a folder of
/// the user's own cloud drive. See the package description for the folder layout and
/// the security model.
///
/// Everything runs on the caller's thread and blocks on the network; the app calls
/// `push` after local edits and `pull` on a timer, off the EDT or through
/// `invokeAndBlock`, and applies nothing itself except what `CollabDocument` does.
public final class DriveRelay {
    /// Decides whether a member key found in the folder is accepted. The folder is the
    /// provider's, so a key read from it is only as good as this check: the app
    /// compares it with the key pinned for that member (`KeyPins`) or asks the user to
    /// compare safety numbers.
    public interface Trust {
        /// Whether to accept a member's published keys.
        ///
        /// #### Parameters
        ///
        /// - `keys`: the keys
        ///
        /// #### Returns
        ///
        /// true to add the member
        boolean accept(MemberKeys keys);
    }

    static final String MEMBER = "m~";
    static final String WRAP = "w~";
    static final String OPS = "o~";
    static final String SNAPSHOT = "s~";
    static final String PRESENCE = "p~";

    private final BlobFolder folder;
    private final DocumentCrypto crypto;
    private final CollabDocument doc;
    private final String replica;
    private final String member;
    private final Trust trust;
    // names already applied, so a poll reads only what is new
    private final Set<String> seen = new HashSet<String>();
    private final Map<String, String> presence = new LinkedHashMap<String, String>();
    // the folder as its change feed last left it, when it has one: a blob that cannot
    // be applied yet (a batch whose predecessor is not visible, a wrap or member not
    // yet acceptable) stays here and is tried again, although the feed names it once
    private final Map<String, Blob> view = new HashMap<String, Blob>();
    private long pushed;
    // a snapshot or a batch from another replica was applied
    private boolean received;
    private long lastStamp;

    /// A link.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the document's folder
    /// - `crypto`: this device's crypto state for the document
    /// - `member`: this device's member name, as in its `MemberKeys`
    /// - `doc`: the replica
    /// - `trust`: the check for member keys read from the folder
    public DriveRelay(BlobFolder folder, DocumentCrypto crypto, String member, CollabDocument doc, Trust trust) {
        this.folder = folder;
        this.crypto = crypto;
        this.member = member;
        this.doc = doc;
        this.replica = doc.getReplica();
        this.trust = trust;
    }

    /// Publishes this device's public keys so others can add it and wrap the key for it.
    ///
    /// #### Parameters
    ///
    /// - `keys`: this device's public keys
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    public void publishKeys(MemberKeys keys) throws IOException {
        folder.put(MEMBER + hex(keys.getMember()), utf8(keys.serialize()));
    }

    /// Writes key wraps (from `DocumentCrypto.createFirstEpoch`, `share`,
    /// `shareHistory` or `rotate`) where their recipients find them.
    ///
    /// #### Parameters
    ///
    /// - `wraps`: wrap lines
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    public void writeWraps(Collection<String> wraps) throws IOException {
        for (String w : wraps) {
            String[] f = split(w);
            // W1, epoch, sender, recipient, ... -- the recipient's device is not in the
            // name: a folder knows one device per account (DriveSession pins the first
            // keys it reads under a name and refuses any other), so it names one wrap
            if (f.length < 4) {
                continue;
            }
            folder.put(WRAP + f[1] + "~" + hex(f[3]) + "~" + hex(f[2]), utf8(w));
        }
    }

    /// Uploads this replica's operations that are not in the folder yet, as one new
    /// file named after the first and last sequence numbers it holds.
    ///
    /// #### Returns
    ///
    /// the number of operations written
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error; nothing is marked written, so
    ///   the next call sends the same operations again under the same name
    public int push() throws IOException {
        List<Op> mine = new ArrayList<Op>();
        long top = pushed;
        for (Op op : doc.getLog()) {
            if (replica.equals(op.getId().getReplica()) && op.getSeq() > pushed) {
                mine.add(op);
                top = Math.max(top, op.getSeq());
            }
        }
        if (mine.isEmpty()) {
            return 0;
        }
        String sealed = crypto.sealOps(mine);
        folder.put(OPS + hex(replica) + "~" + pad(top) + "~" + pad(pushed + 1), utf8(sealed));
        pushed = top;
        return mine.size();
    }

    /// Reads what others wrote since the last call: member keys, key wraps for this
    /// member, snapshots and operation batches, and presence. A file that does not open
    /// yet (its key has not arrived, or the batch before it is missing) is left for the
    /// next call.
    ///
    /// #### Returns
    ///
    /// the number of operations applied
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the folder cannot be listed
    public int pull() throws IOException {
        List<Blob> all = listing();
        List<Blob> members = new ArrayList<Blob>();
        List<Blob> wraps = new ArrayList<Blob>();
        List<Blob> snaps = new ArrayList<Blob>();
        List<Blob> ops = new ArrayList<Blob>();
        List<Blob> pres = new ArrayList<Blob>();
        for (Blob b : all) {
            String n = b.getName();
            if (n == null || seen.contains(n)) {
                continue;
            }
            if (n.startsWith(MEMBER)) {
                members.add(b);
            } else if (n.startsWith(WRAP)) {
                wraps.add(b);
            } else if (n.startsWith(SNAPSHOT)) {
                snaps.add(b);
            } else if (n.startsWith(OPS)) {
                ops.add(b);
            } else if (n.startsWith(PRESENCE)) {
                pres.add(b);
            }
        }
        for (Blob b : members) {
            MemberKeys k = MemberKeys.parse(text(readQuietly(b)));
            if (k != null && trust.accept(k)) {
                crypto.addMember(k);
                seen.add(b.getName());
            }
        }
        String mineHex = hex(member);
        for (Blob b : wraps) {
            String[] f = split(b.getName().substring(WRAP.length()), '~');
            if (f.length == 3 && f[1].equals(mineHex) && crypto.acceptWrap(text(readQuietly(b)))) {
                seen.add(b.getName());
            }
        }
        sortByName(snaps);
        for (Blob b : snaps) {
            byte[] plain = crypto.open(text(readQuietly(b)), DocumentCrypto.SNAPSHOT);
            if (plain != null) {
                String s = text(plain);
                int nl = s.indexOf('\n');
                // merging is idempotent and commutes with operations, so every snapshot
                // is merged: a newer one cannot be trusted to contain an older one that
                // another client compacted concurrently
                doc.mergeSnapshot(s.substring(nl + 1));
                seen.add(b.getName());
                received = true;
            }
        }
        int applied = applyOps(ops);
        for (Blob b : pres) {
            String[] f = split(b.getName().substring(PRESENCE.length()), '~');
            if (f.length == 1 && !f[0].equals(hex(replica))) {
                byte[] plain = crypto.open(text(readQuietly(b)), DocumentCrypto.PRESENCE);
                if (plain != null) {
                    presence.put(unhex(f[0]), text(plain));
                }
            }
        }
        return applied;
    }

    private List<Blob> listing() throws IOException {
        if (folder instanceof IncrementalFolder) {
            ((IncrementalFolder) folder).update(view);
            return new ArrayList<Blob>(view.values());
        }
        return folder.list();
    }

    private int applyOps(List<Blob> ops) {
        Map<String, List<Blob>> byReplica = new HashMap<String, List<Blob>>();
        String self = hex(replica);
        for (Blob b : ops) {
            String[] f = split(b.getName().substring(OPS.length()), '~');
            if (f.length != 3 || f[0].equals(self)) {
                continue;
            }
            List<Blob> l = byReplica.get(f[0]);
            if (l == null) {
                l = new ArrayList<Blob>();
                byReplica.put(f[0], l);
            }
            l.add(b);
        }
        int applied = 0;
        for (Map.Entry<String, List<Blob>> e : byReplica.entrySet()) {
            String r = unhex(e.getKey());
            List<Blob> l = e.getValue();
            sortByName(l);
            for (Blob b : l) {
                String[] f = split(b.getName().substring(OPS.length()), '~');
                long last = parse(f[1]);
                long first = parse(f[2]);
                Long have = doc.getVersion().get(r);
                long h = have == null ? 0 : have.longValue();
                if (last <= h) {
                    // a snapshot already brought these
                    seen.add(b.getName());
                    continue;
                }
                if (first > h + 1) {
                    // the batch before this one is not visible yet: stop, so the
                    // envelope's per-sender ordering never refuses it as a replay later
                    break;
                }
                byte[] data = readQuietly(b);
                if (data.length == 0) {
                    break;
                }
                List<Op> got = crypto.openOps(text(data));
                if (got.isEmpty()) {
                    break;
                }
                doc.receiveAll(got);
                received = true;
                applied += got.size();
                seen.add(b.getName());
            }
        }
        return applied;
    }

    /// Writes an encrypted snapshot of the whole document and deletes the operation
    /// batches and the snapshots it supersedes. Only what this replica has applied is
    /// deleted, so a batch or snapshot another client wrote concurrently survives until
    /// a later compaction covers it.
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error; a failure after the snapshot was
    ///   written leaves extra files, never missing state
    public void compact() throws IOException {
        Map<String, Long> version = doc.getVersion();
        long stamp = stamp();
        String plain = OpCodec.encodeVersion(version) + "\n" + doc.snapshot();
        String name = SNAPSHOT + pad(stamp) + "~" + hex(replica);
        folder.put(name, utf8(crypto.seal(DocumentCrypto.SNAPSHOT, replica, stamp, utf8(plain))));
        seen.add(name);
        for (Blob b : folder.list()) {
            String n = b.getName();
            if (n == null || n.equals(name)) {
                continue;
            }
            if (n.startsWith(SNAPSHOT) && seen.contains(n)) {
                folder.delete(b);
            } else if (n.startsWith(OPS)) {
                String[] f = split(n.substring(OPS.length()), '~');
                if (f.length == 3) {
                    Long have = version.get(unhex(f[0]));
                    if (have != null && parse(f[1]) <= have.longValue()) {
                        folder.delete(b);
                    }
                }
            }
        }
    }

    /// Removes members by rotating to a new document key that only the remaining
    /// members receive, then compacts so the current state exists under the new key.
    /// What a removed member already downloaded stays readable to them; the caller
    /// also removes their access to the folder at the service.
    ///
    /// #### Parameters
    ///
    /// - `removed`: the member names to remove
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    public void revoke(Collection<String> removed) throws IOException {
        writeWraps(crypto.rotate(removed));
        for (Blob b : folder.list()) {
            String n = b.getName();
            if (n != null && n.startsWith(MEMBER) && removed.contains(unhex(n.substring(MEMBER.length())))) {
                folder.delete(b);
                // forgotten, so the member's keys are read again if they are invited
                // back and publish them anew under the same name
                seen.remove(n);
            }
        }
        compact();
    }

    /// Publishes this replica's presence (cursor, selection, display name), encrypted
    /// like everything else. Best effort: it replaces the replica's previous frame.
    ///
    /// #### Parameters
    ///
    /// - `state`: the presence text
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    public void publishPresence(String state) throws IOException {
        folder.put(PRESENCE + hex(replica), utf8(crypto.seal(DocumentCrypto.PRESENCE, replica, stamp(), utf8(state))));
    }

    /// Whether anything written by another replica, or an earlier one of this device,
    /// was applied: a snapshot or a batch of operations.
    ///
    /// #### Returns
    ///
    /// true once the document holds the session's content
    public boolean hasReceived() {
        return received;
    }

    /// The other replicas' presence as last read by `pull`.
    ///
    /// #### Returns
    ///
    /// replica id to presence text
    public Map<String, String> getPresence() {
        return Collections.unmodifiableMap(presence);
    }

    // a sequence number for envelopes this replica numbers by time: strictly growing,
    // so the receivers' replay check accepts each new frame
    private long stamp() {
        long now = System.currentTimeMillis();
        lastStamp = now > lastStamp ? now : lastStamp + 1;
        return lastStamp;
    }

    private byte[] readQuietly(Blob b) {
        try {
            return folder.read(b);
        } catch (IOException e) {
            // deleted by a compaction between list and read: the snapshot covers it
            return new byte[0];
        }
    }

    private static void sortByName(List<Blob> l) {
        Collections.sort(l, new Comparator<Blob>() {
            @Override
            public int compare(Blob a, Blob b) {
                return a.getName().compareTo(b.getName());
            }
        });
    }

    static String pad(long v) {
        String s = Long.toString(v);
        StringBuilder b = new StringBuilder(19);
        for (int i = s.length(); i < 19; i++) {
            b.append('0');
        }
        return b.append(s).toString();
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // names carry ids hex encoded, so any character in a replica or member id is safe
    // in a file name and never collides with the separator
    static String hex(String s) {
        byte[] b = utf8(s);
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    static String unhex(String s) {
        int n = s.length() / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) ((Character.digit(s.charAt(2 * i), 16) << 4) | Character.digit(s.charAt(2 * i + 1), 16));
        }
        return text(b);
    }

    private static String[] split(String line) {
        return split(line, '\t');
    }

    private static String[] split(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (true) {
            int i = s.indexOf(sep, at);
            if (i < 0) {
                out.add(s.substring(at));
                return out.toArray(new String[out.size()]);
            }
            out.add(s.substring(at, i));
            at = i + 1;
        }
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String text(byte[] b) {
        if (b == null) {
            return "";
        }
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
