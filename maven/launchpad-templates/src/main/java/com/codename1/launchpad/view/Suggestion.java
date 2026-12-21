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
package com.codename1.launchpad.view;

/// A feature suggestion visitors vote on.
public final class Suggestion {
    private String id;
    private String title;
    private String body;
    private String status;
    private int votes;
    private boolean voted;

    /// Returns the id.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public Suggestion setId(String value) {
        this.id = value;
        return this;
    }

    /// Returns the title.
    public String getTitle() {
        return title;
    }

    /// Sets the title.
    public Suggestion setTitle(String value) {
        this.title = value;
        return this;
    }

    /// Returns the body.
    public String getBody() {
        return body;
    }

    /// Sets the body.
    public Suggestion setBody(String value) {
        this.body = value;
        return this;
    }

    /// Returns the status.
    public String getStatus() {
        return status;
    }

    /// Sets the status.
    public Suggestion setStatus(String value) {
        this.status = value;
        return this;
    }

    /// Returns the votes.
    public int getVotes() {
        return votes;
    }

    /// Sets the votes.
    public Suggestion setVotes(int value) {
        this.votes = value;
        return this;
    }

    /// Returns the voted.
    public boolean isVoted() {
        return voted;
    }

    /// Sets the voted.
    public Suggestion setVoted(boolean value) {
        this.voted = value;
        return this;
    }
}
