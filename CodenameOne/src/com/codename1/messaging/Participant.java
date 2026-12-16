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
package com.codename1.messaging;

import com.codename1.ui.Image;

/// A person, bot or address taking part in a [Conversation]: an email
/// address, a Matrix user, an XMPP JID, an IRC nick, a Slack member.
///
/// The id is whatever the service uses to name the participant and is the
/// only field equality is based on. Everything else may be filled in later
/// as the service reports it.
public final class Participant {
    private final String id;
    private String displayName;
    private String avatarUrl;
    private Image avatar;
    private Presence presence = Presence.UNKNOWN;
    private boolean self;

    /// Creates a participant.
    ///
    /// #### Parameters
    ///
    /// - `id`: the service's name for the participant; never null
    ///
    /// - `displayName`: the name to show, or null to show the id
    public Participant(String id, String displayName) {
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        this.id = id;
        this.displayName = displayName;
    }

    /// The service's name for this participant.
    ///
    /// #### Returns
    ///
    /// the id, never null
    public String getId() {
        return id;
    }

    /// The name to show: the display name, or the id when there is none.
    ///
    /// #### Returns
    ///
    /// a name, never null
    public String getDisplayName() {
        return displayName == null || displayName.length() == 0 ? id : displayName;
    }

    /// Sets the name to show.
    ///
    /// #### Parameters
    ///
    /// - `displayName`: the name, or null to show the id
    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    /// The URL of the participant's picture, if the service has one.
    ///
    /// #### Returns
    ///
    /// a URL, or null
    public String getAvatarUrl() {
        return avatarUrl;
    }

    /// Sets the URL of the participant's picture.
    ///
    /// #### Parameters
    ///
    /// - `avatarUrl`: a URL, or null
    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    /// The participant's picture once loaded. A view shows initials until then.
    ///
    /// #### Returns
    ///
    /// the image, or null
    public Image getAvatar() {
        return avatar;
    }

    /// Sets the participant's picture.
    ///
    /// #### Parameters
    ///
    /// - `avatar`: the image, or null
    public void setAvatar(Image avatar) {
        this.avatar = avatar;
    }

    /// The participant's availability.
    ///
    /// #### Returns
    ///
    /// the presence, never null
    public Presence getPresence() {
        return presence;
    }

    /// Sets the participant's availability.
    ///
    /// #### Parameters
    ///
    /// - `presence`: the presence; null means [Presence#UNKNOWN]
    public void setPresence(Presence presence) {
        this.presence = presence == null ? Presence.UNKNOWN : presence;
    }

    /// True for the signed-in user.
    ///
    /// #### Returns
    ///
    /// whether this participant is the account's own user
    public boolean isSelf() {
        return self;
    }

    /// Marks this participant as the signed-in user.
    ///
    /// #### Parameters
    ///
    /// - `self`: true for the account's own user
    public void setSelf(boolean self) {
        this.self = self;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Participant && id.equals(((Participant) o).id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return getDisplayName();
    }
}
