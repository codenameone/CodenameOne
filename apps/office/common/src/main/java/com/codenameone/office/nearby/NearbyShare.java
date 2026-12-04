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
package com.codenameone.office.nearby;

import com.codenameone.office.model.OfficeFile;

import java.io.IOException;

/// Sends the open document to a device in range, and receives one: no account, no
/// server. An offer is never opened by itself; the receiver is asked first, shown who
/// sent it, its title and size, and an accepted file opens with its macros disabled.
public final class NearbyShare implements NearbyLink.Receiver {
    /// Asks the person whether to take an offered file.
    public interface Prompt {
        /// An offer arrived.
        ///
        /// #### Parameters
        ///
        /// - `sender`: the sender's name, as the sender gave it
        /// - `title`: the document's title
        /// - `size`: its size in bytes
        /// - `accept`: run to open it; dropping it declines
        void ask(String sender, String title, int size, Runnable accept);
    }

    /// Opens an accepted file.
    public interface Opener {
        /// Opens a file.
        ///
        /// #### Parameters
        ///
        /// - `file`: the file, macros disabled
        /// - `sender`: who sent it
        void open(OfficeFile file, String sender);

        /// The bytes were not a document.
        ///
        /// #### Parameters
        ///
        /// - `message`: why
        void failed(String message);
    }

    private final NearbyLink link;
    private final String name;
    private final Prompt prompt;
    private final Opener opener;

    /// Shares over a link.
    ///
    /// #### Parameters
    ///
    /// - `link`: the link
    /// - `name`: this person's name, shown to receivers
    /// - `prompt`: asks before anything received opens
    /// - `opener`: opens what was accepted
    public NearbyShare(NearbyLink link, String name, Prompt prompt, Opener opener) {
        this.link = link;
        this.name = name;
        this.prompt = prompt;
        this.opener = opener;
        link.addReceiver(this);
    }

    /// Offers a document to a peer.
    ///
    /// #### Parameters
    ///
    /// - `peer`: the peer's id
    /// - `file`: the document
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written
    /// - `IllegalArgumentException`: when it is past the size limit
    public void offer(String peer, OfficeFile file) throws IOException {
        link.send(peer, new NearbyMessage(NearbyMessage.OFFER, name, file.getTitle(), null,
                System.currentTimeMillis(), file.toBytes()).encode());
    }

    /// Stops receiving offers.
    public void close() {
        link.removeReceiver(this);
    }

    @Override
    public void received(String peer, byte[] data) {
        final NearbyMessage m = NearbyMessage.decode(data);
        if (m == null || m.getType() != NearbyMessage.OFFER) {
            return;
        }
        prompt.ask(m.getSender(), m.getTitle(), m.getBody().length, new Runnable() {
            @Override
            public void run() {
                try {
                    opener.open(ReceivedFiles.open(m.getBody()), m.getSender());
                } catch (IOException e) {
                    opener.failed(e.getMessage() == null ? "The file could not be read." : e.getMessage());
                }
            }
        });
    }
}
