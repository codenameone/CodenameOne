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
/// Private, end-to-end encrypted shared editing with the user's own Google Drive or
/// OneDrive as both the storage and the relay, so no Codename One server (and no
/// server of the deployment's) is involved and nothing needs maintaining.
///
/// #### What the provider sees
///
/// A document is a folder. Everything in it is ciphertext except the file names,
/// which carry hex encoded member and replica ids, sequence numbers and time stamps,
/// and the member files, which are public keys. The provider therefore learns who
/// takes part, when, and roughly how much is written, never what.
///
/// #### Folder layout
///
/// - `m~<member>`: the member's public keys (`MemberKeys`), cleartext.
/// - `w~<epoch>~<recipient>~<sender>`: a document key wrapped for one member under
///   their hybrid KEM key and signed by the sharer (`DocumentCrypto.share`).
/// - `o~<replica>~<last>~<first>`: one batch of a replica's CRDT operations, sequence
///   numbers `first..last`, sealed as `DocumentCrypto` op envelopes. Written once by
///   its replica and never rewritten, so concurrent writers never touch one file and
///   the services' last-writer-wins cannot lose an edit.
/// - `s~<stamp>~<replica>`: an encrypted snapshot (`CollabDocument.snapshot()` plus
///   its version vector).
/// - `p~<replica>`: the replica's presence frame, encrypted, overwritten in place.
///
/// #### Crypto
///
/// The envelopes are the app's existing E2EE format (`com.codenameone.office.e2ee`):
/// AES-256-GCM under a per-document epoch key with the document id, epoch, kind,
/// sender, replica and sequence number as associated data, signed by the sender's
/// device key. A file renamed, moved to another document, replayed, altered or
/// written by a non-member does not open. The document key is wrapped per
/// collaborator; the only out-of-band step is checking a collaborator's key, by the
/// safety number `KeyPins` computes (in person, by QR, or over any channel the user
/// trusts), because a key read from the folder is only as trustworthy as the
/// provider. `DriveRelay.Trust` is where that check is made.
///
/// #### Sync
///
/// `DriveRelay.push` uploads the replica's unsent operations as one new batch file;
/// `DriveRelay.pull` lists the folder, applies new snapshots (merging is idempotent and
/// commutes with operations) and then each replica's batches in sequence order,
/// stopping at a gap so the envelopes' per-sender replay check never refuses a batch
/// that is merely late in the listing. Offline edits are just batches uploaded later;
/// conflicts do not exist at the file level and are resolved by the CRDT merge.
/// Polling lists the folder; the Drive `changes` API and Graph `delta` are the
/// cheaper long-poll replacements and slot in behind `BlobFolder.list` without
/// touching this package.
///
/// `DriveRelay.compact` writes a snapshot and deletes only the batches and snapshots
/// this replica has applied, so two clients compacting at once never delete state
/// only the other one holds.
///
/// #### Revocation
///
/// `DriveRelay.revoke` rotates to a new epoch whose key only the remaining members
/// receive, then compacts under it. It cannot un-read what a removed member already
/// downloaded, and the folder must also be unshared at the provider, or the removed
/// member can still delete files (never forge or read new ones).
///
/// #### Joining, resuming and coming back
///
/// A person joins with an empty document and a join code (`DriveSessionUi.showJoin`),
/// the session id with the editor kind in front; the editor is opened only once the
/// key and the snapshot arrived, over the filled document (`CollabSession.attach`), so
/// nothing of a file of the joiner's own goes into the session.
///
/// The owner's device keeps who was invited, let in and removed, and the keys each
/// member was first seen with (`DriveSession.Store`, the app's preferences). The
/// document keys are not kept there: every epoch's key is wrapped for the owner's own
/// device in the folder, so after a restart `DriveSession.resume` reads them back like
/// any member would.
///
/// A removed person invited again gets a new epoch, wrapped for everyone in at that
/// moment, and a snapshot under it; the keys of the epochs they missed are never
/// wrapped for them. The snapshot is the document as it is then, so they see its
/// current content, as any new member does, but not the individual edits stored while
/// they were out.
///
/// #### Not done here
///
/// The folder must be shared with each collaborator through the provider's own
/// sharing, and with the `drive.file` scope a collaborator's app sees the shared
/// folder only after opening it through the Google Picker (or Drive's "Open with"),
/// which grants this app that folder. The Picker is a web API with no native
/// counterpart and is not built in here; until it is, the invited person opens the
/// folder with this app from Drive (Open with) once before joining. OneDrive needs nothing. Large binary parts (images)
/// would go as `DocumentCrypto.BLOB` files; this package moves operations only.
package com.codenameone.office.sync.drive;
