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
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.storage.BlobFolder;
import com.codenameone.office.storage.CloudProvider;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// One person's place in an end-to-end encrypted shared session kept in a folder on
/// their OneDrive: the folder, the drive's sharing, the document key
/// and the [DriveRelay] that moves sealed edits through it.
///
/// The person who starts a session owns it. They invite people by account address,
/// which shares the folder through the drive; once an invited person opens the
/// session, their device publishes its public keys there and the owner's next
/// [#poll()] wraps the document key, with its history, for them. Removing someone
/// takes the drive's access away first and then rotates the key, so whatever they
/// kept of the folder does not open anything written afterwards.
///
/// Keys stay where the rest of the suite keeps them: each device's private keys in
/// its secure storage ([DeviceIdentity#loadOrCreate(String)]), public keys and key
/// wraps as files in the folder, the document keys only in memory.
///
/// A session lives while the editor is open. Opening it again later starts from the
/// folder's latest snapshot; the key it needs is wrapped again by the owner's device.
public final class DriveSession {
    /// The drive's sharing, for the session's folder.
    public interface Access {
        /// Gives a person access to the folder.
        ///
        /// #### Parameters
        ///
        /// - `folderId`: the session's folder
        /// - `email`: the person's account address
        ///
        /// #### Throws
        ///
        /// - `IOException`: the drive refused or could not be reached
        void share(String folderId, String email) throws IOException;

        /// Takes a person's access to the folder away.
        ///
        /// #### Parameters
        ///
        /// - `folderId`: the session's folder
        /// - `email`: the person's account address
        ///
        /// #### Throws
        ///
        /// - `IOException`: the drive refused or could not be reached
        void unshare(String folderId, String email) throws IOException;
    }

    /// Where an owner's device keeps what it needs to take its session up again after
    /// the app restarts: who was invited, let in or removed, and the keys each member
    /// was first seen with. No key material is kept here; the document keys are wrapped
    /// for the owner's own device in the folder, like everyone else's.
    public interface Store {
        /// The value kept under a key.
        ///
        /// #### Parameters
        ///
        /// - `key`: the key
        ///
        /// #### Returns
        ///
        /// the value, null when there is none
        String get(String key);

        /// Keeps a value, or forgets it.
        ///
        /// #### Parameters
        ///
        /// - `key`: the key
        /// - `value`: the value, null to forget it
        void put(String key, String value);
    }

    /// Waiting for the owner's device to wrap the document key for this one.
    public static final String WAITING = "Waiting for the owner to let this device in";
    /// Editing: edits are sealed and exchanged.
    public static final String LIVE = "Live";
    /// Left: nothing is read or written any more.
    public static final String LEFT = "Left";

    private final Access access;
    private final String folderId;
    private final String me;
    private final boolean owner;
    private final DocumentCrypto crypto;
    private final DriveRelay relay;
    private final Set<String> invited = new LinkedHashSet<String>();
    // the keys each member was first seen with: a member whose keys change mid session
    // is refused rather than silently trusted, the way the server's share dialog asks
    private final Map<String, String> pinned = new HashMap<String, String>();
    private final Map<String, String> members = new HashMap<String, String>();
    private final List<MemberKeys> fresh = new ArrayList<MemberKeys>();
    private final Set<String> wrapped = new LinkedHashSet<String>();
    private final Set<String> refused = new LinkedHashSet<String>();
    // people removed and not let in since: a returning one gets a fresh key generation,
    // never the keys of the edits made while they were out
    private final Set<String> removedOnce = new LinkedHashSet<String>();
    private final Store store;
    private boolean left;
    private final BlobFolder clipFolder;
    private final String replica;
    private com.codenameone.office.sync.ClipBlobs clipBlobs;

    /// The name of the folder inside a session's folder that holds its clips: each clip
    /// piece is a sealed blob there, apart from the relay's own files, so a poll of the
    /// session folder never lists them.
    public static final String CLIPS = "clips";

    /// Hands the owner's deck the session's clip store before the first snapshot is written,
    /// so the snapshot carries references to the clips instead of the clips.
    public interface Clips {
        /// Starts keeping the deck's clips in `blobs`.
        ///
        /// #### Parameters
        ///
        /// - `blobs`: the session's sealed clip store
        void share(com.codenameone.office.sync.ClipBlobs blobs);
    }

    /// Opens a session over a folder.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the session's folder
    /// - `access`: the drive's sharing for it
    /// - `folderId`: the folder's id, which others join with
    /// - `identity`: this device's keys; its member is the account address
    /// - `doc`: the document being edited
    /// - `owner`: true for the person who started the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the folder could not be written
    public DriveSession(BlobFolder folder, Access access, String folderId, DeviceIdentity identity,
            CollabDocument doc, boolean owner) throws IOException {
        this(folder, access, folderId, identity, doc, owner, null, false);
    }

    /// Opens a session over a folder, keeping the owner's state in `store`.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the session's folder
    /// - `access`: the drive's sharing for it
    /// - `folderId`: the folder's id, which others join with
    /// - `identity`: this device's keys; its member is the account address
    /// - `doc`: the document being edited; empty when joining or resuming
    /// - `owner`: true for the person who started the session
    /// - `store`: where the owner's state is kept, or null to keep nothing
    /// - `resume`: true when the owner takes up a session it started earlier: the
    ///   document key is not created again but read from the wraps for this device
    ///
    /// #### Throws
    ///
    /// - `IOException`: the folder could not be written
    public DriveSession(BlobFolder folder, Access access, String folderId, DeviceIdentity identity,
            CollabDocument doc, boolean owner, Store store, boolean resume) throws IOException {
        this(folder, access, folderId, identity, doc, owner, store, resume, null, null);
    }

    /// Opens a session over a folder whose clips are kept in `clipFolder`.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the session's folder
    /// - `access`: the drive's sharing for it
    /// - `folderId`: the folder's id, which others join with
    /// - `identity`: this device's keys; its member is the account address
    /// - `doc`: the document being edited; empty when joining or resuming
    /// - `owner`: true for the person who started the session
    /// - `store`: where the owner's state is kept, or null to keep nothing
    /// - `resume`: true when the owner takes up a session it started earlier
    /// - `clipFolder`: the session's clip folder ([#CLIPS]), or null to send clips inline
    /// - `clips`: for a new session's owner, what moves the deck's clips into that folder
    ///   before the first snapshot; null otherwise
    ///
    /// #### Throws
    ///
    /// - `IOException`: the folder could not be written
    public DriveSession(BlobFolder folder, Access access, String folderId, DeviceIdentity identity,
            CollabDocument doc, boolean owner, Store store, boolean resume, BlobFolder clipFolder, Clips clips)
            throws IOException {
        this.access = access;
        this.clipFolder = clipFolder;
        this.replica = doc.getReplica();
        this.store = store;
        this.folderId = folderId;
        this.me = identity.getMember();
        this.owner = owner;
        crypto = new DocumentCrypto(folderId, identity);
        crypto.addMember(identity.publicKeys());
        pinned.put(key(me), identity.publicKeys().serialize());
        relay = new DriveRelay(folder, crypto, me, doc, new DriveRelay.Trust() {
            @Override
            public boolean accept(MemberKeys keys) {
                return trust(keys);
            }
        });
        if (owner && resume) {
            restore();
        }
        relay.publishKeys(identity.publicKeys());
        if (owner && !resume) {
            relay.writeWraps(crypto.createFirstEpoch());
            if (clips != null && getClipBlobs() != null) {
                clips.share(getClipBlobs());
            }
            relay.push();
            // a snapshot, so a member joins from the document as it is now rather than
            // from every edit ever made
            relay.compact();
            save();
        }
    }

    /// Starts a session for a document: creates its folder on the drive and opens it as
    /// the owner.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `title`: the document's title, which names the folder
    /// - `doc`: the document being edited
    ///
    /// #### Returns
    ///
    /// the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    public static DriveSession start(CloudProvider drive, String title, CollabDocument doc) throws IOException {
        return start(drive, title, doc, null);
    }

    /// Starts a session and keeps the owner's state in `store`, so this device can take
    /// it up again after the app restarts ([#resume]).
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `title`: the document's title, which names the folder
    /// - `doc`: the document being edited
    /// - `store`: where the owner's state is kept, or null
    ///
    /// #### Returns
    ///
    /// the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    public static DriveSession start(CloudProvider drive, String title, CollabDocument doc, Store store)
            throws IOException {
        return start(drive, title, doc, store, null);
    }

    /// Starts a session whose deck keeps its clips as sealed blobs in the session's
    /// [#CLIPS] folder.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `title`: the document's title, which names the folder
    /// - `doc`: the document being edited
    /// - `store`: where the owner's state is kept, or null
    /// - `clips`: moves the deck's clips into the session's clip store, or null
    ///
    /// #### Returns
    ///
    /// the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    public static DriveSession start(CloudProvider drive, String title, CollabDocument doc, Store store, Clips clips)
            throws IOException {
        String account = drive.account();
        String id = drive.createFolder(null, title + " (encrypted session)");
        // inside the session folder, so sharing the session shares its clips
        BlobFolder clipFolder = clips == null ? null : drive.folder(drive.createFolder(id, CLIPS));
        return new DriveSession(drive.folder(id), access(drive), id, identity(account), doc, true, store, false,
                clipFolder, clips);
    }

    // the session's clip folder, or null when the owner made none
    private static BlobFolder findClips(CloudProvider drive, String folderId) throws IOException {
        for (com.codenameone.office.storage.FileEntry f : drive.listFolders(folderId)) {
            if (CLIPS.equals(f.getTitle())) {
                return drive.folder(f.getId());
            }
        }
        return null;
    }

    /// Joins a session another person shared.
    ///
    /// OneDrive reaches it by the id the owner shares, which names the owner's drive.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `folderId`: the session id the owner shared
    /// - `doc`: the document to edit, empty until the session's snapshot arrives
    ///
    /// #### Returns
    ///
    /// the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    public static DriveSession join(CloudProvider drive, String folderId, CollabDocument doc) throws IOException {
        return new DriveSession(drive.folder(folderId), access(drive), folderId, identity(drive.account()), doc, false,
                null, false, findClips(drive, folderId), null);
    }

    /// Takes up a session this person started earlier, after the app restarted. The
    /// document is filled from the folder's snapshot once the key wrapped for this
    /// device has been read, so it must start empty, as when joining.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `folderId`: the session's id
    /// - `doc`: an empty document
    /// - `store`: where the session's state was kept
    ///
    /// #### Returns
    ///
    /// the session
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    public static DriveSession resume(CloudProvider drive, String folderId, CollabDocument doc, Store store)
            throws IOException {
        return new DriveSession(drive.folder(folderId), access(drive), folderId, identity(drive.account()), doc,
                true, store, true, findClips(drive, folderId), null);
    }

    /// Whether the owner's state for a session was kept on this device.
    ///
    /// #### Parameters
    ///
    /// - `store`: the store
    /// - `folderId`: the session's id
    ///
    /// #### Returns
    ///
    /// true when this device started the session
    public static boolean isOwnedHere(Store store, String folderId) {
        return store != null && store.get(STATE + folderId) != null;
    }

    static DeviceIdentity identity(String account) throws IOException {
        // secure storage may show a keychain prompt: read it off the EDT so the window keeps
        // painting and answering while the person decides
        DeviceIdentity id = DeviceIdentity.loadOrCreateWaiting(account);
        if (id == null) {
            throw new IOException("This device has no secure storage for encryption keys");
        }
        return id;
    }

    private static Access access(final CloudProvider drive) {
        return new Access() {
            @Override
            public void share(String folderId, String email) throws IOException {
                drive.share(folderId, email);
            }

            @Override
            public void unshare(String folderId, String email) throws IOException {
                drive.unshare(folderId, email);
            }
        };
    }

    private boolean trust(MemberKeys keys) {
        String who = keys.getMember();
        // a name is a field of the roster and of a wrap line: one with a separator in it
        // would read back as somebody else
        if (who == null || who.indexOf('\t') >= 0 || who.indexOf('\n') >= 0 || who.indexOf('\r') >= 0
                || (owner && !invited.contains(key(who)) && !key(who).equals(key(me)))) {
            return false;
        }
        String was = pinned.get(key(who));
        String now = keys.serialize();
        if (was != null && !was.equals(now)) {
            refused.add(who);
            return false;
        }
        pinned.put(key(who), now);
        members.put(key(who), who);
        fresh.add(keys);
        return true;
    }

    /// Exchanges edits: sends this device's, reads everyone else's, and, for the owner,
    /// wraps the document key for each invited member whose device has appeared.
    ///
    /// #### Returns
    ///
    /// the number of operations applied from others
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive could not be reached; the next poll tries again
    public int poll() throws IOException {
        if (left) {
            return 0;
        }
        if (crypto.getEpoch() >= 0) {
            relay.push();
        }
        int applied = relay.pull();
        if (owner) {
            boolean changed = false;
            for (MemberKeys k : fresh) {
                String who = key(k.getMember());
                if (!who.equals(key(me)) && invited.contains(who) && !wrapped.contains(who)) {
                    // invited by the person here: that is what makes them a reader,
                    // never a key file somebody put in the folder
                    crypto.addReader(k.getMember(), null);
                    if (removedOnce.remove(who)) {
                        // back after a removal: a new key generation, wrapped for everyone
                        // in now, them included, and a snapshot under it; the keys of the
                        // generations they missed are never wrapped for them
                        relay.revoke(Collections.<String>emptyList());
                    } else {
                        relay.writeWraps(crypto.shareHistory(k));
                    }
                    wrapped.add(who);
                    changed = true;
                }
            }
            if (changed) {
                save();
            }
        }
        fresh.clear();
        if (crypto.getEpoch() >= 0) {
            relay.push();
        }
        return applied;
    }

    /// Invites a person: shares the folder with them through the drive. Their device is
    /// let in on the first poll after they open the session.
    ///
    /// #### Parameters
    ///
    /// - `email`: the person's account address
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused or could not be reached
    public void invite(String email) throws IOException {
        requireOwner();
        access.share(folderId, email);
        invited.add(key(email));
        save();
    }

    /// Removes a person: takes the drive's access away, then rotates the document key
    /// so nothing written afterwards opens with what they hold.
    ///
    /// #### Parameters
    ///
    /// - `email`: the person's account address
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused or could not be reached; the key is rotated
    ///   only once the access is gone
    public void remove(String email) throws IOException {
        requireOwner();
        access.unshare(folderId, email);
        invited.remove(key(email));
        if (wrapped.remove(key(email))) {
            removedOnce.add(key(email));
        }
        // the member id as the device published it, which may differ in case
        String member = members.get(key(email));
        relay.revoke(Collections.singletonList(member == null ? email : member));
        save();
    }

    /// Whether the session's content has arrived: the key is held and the snapshot or
    /// edits were applied, so an editor can be opened over the document.
    ///
    /// #### Returns
    ///
    /// true once there is something to edit
    public com.codenameone.office.sync.ClipBlobs getClipBlobs() {
        if (clipBlobs == null && clipFolder != null) {
            clipBlobs = new com.codenameone.office.sync.ClipBlobs(com.codenameone.office.sync.ClipBlobs.over(clipFolder),
                    crypto.clipSealer(replica));
        }
        return clipBlobs;
    }

    /// Whether the session's content has arrived: the key is held and the snapshot or
    /// edits were applied, so an editor can be opened over the document.
    ///
    /// #### Returns
    ///
    /// true once it has
    public boolean hasContent() {
        return crypto.getEpoch() >= 0 && relay.hasReceived();
    }

    /// Stops reading and writing the folder. The folder and its files stay on the drive.
    public void leave() {
        left = true;
    }

    /// What the session is doing, one of [#WAITING], [#LIVE] or [#LEFT].
    ///
    /// #### Returns
    ///
    /// the state
    public String getState() {
        if (left) {
            return LEFT;
        }
        return crypto.getEpoch() < 0 ? WAITING : LIVE;
    }

    /// The id others join with.
    ///
    /// #### Returns
    ///
    /// the folder's id
    public String getId() {
        return folderId;
    }

    /// Whether this person started the session and so can invite and remove people.
    ///
    /// #### Returns
    ///
    /// true for the owner
    public boolean isOwner() {
        return owner;
    }

    /// The people invited and not removed, by address.
    ///
    /// #### Returns
    ///
    /// the addresses, in the order they were invited
    public List<String> getInvited() {
        return new ArrayList<String>(invited);
    }

    /// Whether an invited person's device has been let in.
    ///
    /// #### Parameters
    ///
    /// - `email`: the person's address
    ///
    /// #### Returns
    ///
    /// true once the key was wrapped for them
    public boolean isLetIn(String email) {
        return wrapped.contains(key(email));
    }

    /// Members whose keys changed during the session and so were not trusted.
    ///
    /// #### Returns
    ///
    /// the members
    public List<String> getRefused() {
        return new ArrayList<String>(refused);
    }

    /// The key generation in use, which grows each time someone is removed.
    ///
    /// #### Returns
    ///
    /// the epoch, -1 while waiting for a key
    public int getEpoch() {
        return crypto.getEpoch();
    }

    /// The other people editing now, by replica, with what each last published.
    ///
    /// #### Returns
    ///
    /// presence by replica
    public Map<String, String> getPresence() {
        return relay.getPresence();
    }

    private void requireOwner() throws IOException {
        if (!owner) {
            throw new IOException("Only the person who started the session can change who is in it");
        }
    }

    private static final String STATE = "state:";

    // the owner's state, one entry per line as a tag and a hex encoded value; hex keeps
    // any character of an address or a key out of the separators
    private void save() {
        if (!owner || store == null) {
            return;
        }
        StringBuilder b = new StringBuilder();
        line(b, "i", invited);
        line(b, "w", wrapped);
        line(b, "r", removedOnce);
        for (Map.Entry<String, String> e : pinned.entrySet()) {
            b.append("p ").append(DriveRelay.hex(e.getKey())).append(' ').append(DriveRelay.hex(e.getValue()))
                    .append('\n');
        }
        store.put(STATE + folderId, b.toString());
    }

    private static void line(StringBuilder b, String tag, Set<String> values) {
        for (String v : values) {
            b.append(tag).append(' ').append(DriveRelay.hex(v)).append('\n');
        }
    }

    private void restore() {
        String s = store == null ? null : store.get(STATE + folderId);
        if (s == null) {
            return;
        }
        int at = 0;
        while (at < s.length()) {
            int nl = s.indexOf('\n', at);
            if (nl < 0) {
                nl = s.length();
            }
            String l = s.substring(at, nl);
            at = nl + 1;
            int sp = l.indexOf(' ');
            if (sp < 0) {
                continue;
            }
            String tag = l.substring(0, sp);
            String rest = l.substring(sp + 1);
            if ("i".equals(tag)) {
                invited.add(DriveRelay.unhex(rest));
            } else if ("w".equals(tag)) {
                wrapped.add(DriveRelay.unhex(rest));
            } else if ("r".equals(tag)) {
                removedOnce.add(DriveRelay.unhex(rest));
            } else if ("p".equals(tag)) {
                int sp2 = rest.indexOf(' ');
                if (sp2 > 0) {
                    pinned.put(DriveRelay.unhex(rest.substring(0, sp2)), DriveRelay.unhex(rest.substring(sp2 + 1)));
                }
            }
        }
    }

    // addresses compare without case, folded by hand: toLowerCase is locale sensitive
    private static String key(String email) {
        StringBuilder b = new StringBuilder(email.length());
        for (int i = 0; i < email.length(); i++) {
            char c = email.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }
}
