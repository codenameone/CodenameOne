/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.domain;
import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;
/// A member's settings: theme, which notifications they want, and their privacy.
@Entity
public class Preference {
    @Id(autoIncrement = false)
    @Column(nullable = false, type = "VARCHAR(190)")
    private String username = "";

    @Column(nullable = false, type = "VARCHAR(8)")
    private String theme = "";

    @Column(nullable = false)
    private boolean notifyReplies;

    @Column(nullable = false)
    private boolean notifyReactions;

    @Column(nullable = false)
    private boolean notifyFollows;

    @Column(nullable = false)
    private boolean notifyMentions;

    @Column(nullable = false)
    private boolean privateAccount;

    @Column(nullable = false)
    private boolean showSensitive;

    public Preference() {
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getTheme() {
        return theme;
    }

    public void setTheme(String theme) {
        this.theme = theme;
    }

    public boolean isNotifyReplies() {
        return notifyReplies;
    }

    public void setNotifyReplies(boolean notifyReplies) {
        this.notifyReplies = notifyReplies;
    }

    public boolean isNotifyReactions() {
        return notifyReactions;
    }

    public void setNotifyReactions(boolean notifyReactions) {
        this.notifyReactions = notifyReactions;
    }

    public boolean isNotifyFollows() {
        return notifyFollows;
    }

    public void setNotifyFollows(boolean notifyFollows) {
        this.notifyFollows = notifyFollows;
    }

    public boolean isNotifyMentions() {
        return notifyMentions;
    }

    public void setNotifyMentions(boolean notifyMentions) {
        this.notifyMentions = notifyMentions;
    }

    public boolean isPrivateAccount() {
        return privateAccount;
    }

    public void setPrivateAccount(boolean privateAccount) {
        this.privateAccount = privateAccount;
    }

    public boolean isShowSensitive() {
        return showSensitive;
    }

    public void setShowSensitive(boolean showSensitive) {
        this.showSensitive = showSensitive;
    }
}
