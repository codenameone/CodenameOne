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
/// their Google Drive or OneDrive: the folder, the drive's sharing, the document key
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
    private boolean left;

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
        this.access = access;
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
        relay.publishKeys(identity.publicKeys());
        if (owner) {
            relay.writeWraps(crypto.createFirstEpoch());
            relay.push();
            // a snapshot, so a member joins from the document as it is now rather than
            // from every edit ever made
            relay.compact();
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
        String account = drive.account();
        String id = drive.createFolder(null, title + " (encrypted session)");
        return new DriveSession(drive.folder(id), access(drive), id, identity(account), doc, true);
    }

    /// Joins a session another person shared.
    ///
    /// Google Drive gives this app access only to what it created or the person opened
    /// with it, so on Drive the folder has to be opened from the invitation link first;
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
        return new DriveSession(drive.folder(folderId), access(drive), folderId, identity(drive.account()), doc, false);
    }

    private static DeviceIdentity identity(String account) throws IOException {
        DeviceIdentity id = DeviceIdentity.loadOrCreate(account);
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
        if (who == null || (owner && !invited.contains(key(who)) && !key(who).equals(key(me)))) {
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
            for (MemberKeys k : fresh) {
                String who = key(k.getMember());
                if (!who.equals(key(me)) && invited.contains(who) && !wrapped.contains(who)) {
                    relay.writeWraps(crypto.shareHistory(k));
                    wrapped.add(who);
                }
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
        wrapped.remove(key(email));
        // the member id as the device published it, which may differ in case
        String member = members.get(key(email));
        relay.revoke(Collections.singletonList(member == null ? email : member));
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
