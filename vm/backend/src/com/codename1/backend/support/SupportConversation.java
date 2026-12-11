/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.support;

/// A support conversation between one visitor and the team, from an app or the
/// web widget.
public final class SupportConversation {
    /// Where the conversation stands.
    public enum Status {
        /// Being answered by the assistant, or by an agent who has replied.
        OPEN,
        /// Waiting for an agent.
        PENDING,
        /// Finished.
        CLOSED
    }

    private final String id;
    private final String visitorId;
    private final String channel;
    private final long createdAt;
    private String visitorName;
    private String email;
    private Status status = Status.OPEN;
    private boolean humanMode;
    private String assignedAgent;
    private long updatedAt;
    private String pushTarget;
    private int unreadForAgents;
    private long visitorSeenAt;
    private String lastPreview = "";

    /// A conversation.
    ///
    /// #### Parameters
    ///
    /// - `id`: unique, unguessable; it is the visitor's credential for it
    ///
    /// - `visitorId`: the visitor, stable across their conversations
    ///
    /// - `channel`: `app` or `web`
    ///
    /// - `createdAt`: milliseconds since the epoch
    public SupportConversation(String id, String visitorId, String channel, long createdAt) {
        this.id = id;
        this.visitorId = visitorId;
        this.channel = channel == null ? "app" : channel;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /// Its id.
    public String getId() {
        return id;
    }

    /// The visitor.
    public String getVisitorId() {
        return visitorId;
    }

    /// `app` or `web`.
    public String getChannel() {
        return channel;
    }

    /// When it started.
    public long getCreatedAt() {
        return createdAt;
    }

    /// The visitor's name, or null.
    public String getVisitorName() {
        return visitorName;
    }

    /// Sets the visitor's name.
    public void setVisitorName(String name) {
        visitorName = name;
    }

    /// The visitor's email address, or null when not collected yet.
    public String getEmail() {
        return email;
    }

    /// Sets the email address.
    public void setEmail(String email) {
        this.email = email;
    }

    /// Where it stands.
    public Status getStatus() {
        return status;
    }

    /// Sets where it stands.
    public void setStatus(Status status) {
        this.status = status;
    }

    /// True once a person has taken over from the assistant.
    public boolean isHumanMode() {
        return humanMode;
    }

    /// Hands the conversation to people, or back to the assistant.
    public void setHumanMode(boolean human) {
        humanMode = human;
    }

    /// The agent it is assigned to, or null.
    public String getAssignedAgent() {
        return assignedAgent;
    }

    /// Assigns it.
    public void setAssignedAgent(String agent) {
        assignedAgent = agent;
    }

    /// When it last changed.
    public long getUpdatedAt() {
        return updatedAt;
    }

    /// Records a change.
    public void setUpdatedAt(long t) {
        updatedAt = t;
    }

    /// The visitor's device key for push notifications, or null.
    public String getPushTarget() {
        return pushTarget;
    }

    /// Sets the device key.
    public void setPushTarget(String deviceKey) {
        pushTarget = deviceKey;
    }

    /// Visitor messages no agent has read.
    public int getUnreadForAgents() {
        return unreadForAgents;
    }

    /// Sets the agents' unread count.
    public void setUnreadForAgents(int n) {
        unreadForAgents = n;
    }

    /// When the visitor last had the conversation open.
    public long getVisitorSeenAt() {
        return visitorSeenAt;
    }

    /// Records that the visitor has it open.
    public void setVisitorSeenAt(long t) {
        visitorSeenAt = t;
    }

    /// The start of the last message, for a list.
    public String getLastPreview() {
        return lastPreview;
    }

    /// Sets the preview.
    public void setLastPreview(String preview) {
        lastPreview = preview == null ? "" : preview;
    }
}
