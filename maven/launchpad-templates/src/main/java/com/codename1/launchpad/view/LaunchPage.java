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
 */package com.codename1.launchpad.view;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/// The model of a launch page (`page` in the templates): the site, the A/B variant
/// being shown and its ordered blocks.
///
/// Templates cannot carry dynamic style content, so a site's look is a choice among
/// fixed themes and accents, each a CSS class of `launchpad.css`. An unknown name
/// falls back to the default instead of reaching the markup.
public final class LaunchPage {
    /// The themes `launchpad.css` defines.
    public static final List<String> THEMES =
            Collections.unmodifiableList(Arrays.asList("light", "dark", "midnight", "paper", "sunset"));

    /// The accents `launchpad.css` defines.
    public static final List<String> ACCENTS =
            Collections.unmodifiableList(
                    Arrays.asList("blue", "violet", "green", "orange", "pink", "teal"));

    private String slug;
    private String title;
    private String description;
    private String theme = "light";
    private String accent = "blue";
    private String variant;
    private String referralCode;
    private String launchDate;
    private String formError;
    private String email;
    private int waitingCount;
    private boolean branding = true;
    private boolean leaderboard;
    private boolean suggestions;
    private boolean mock;
    private List<LaunchBlock> blocks = new ArrayList<LaunchBlock>();
    private List<SignupField> fields = new ArrayList<SignupField>();
    private List<RewardTier> rewards = new ArrayList<RewardTier>();

    /// Returns the URL slug of the site.
    public String getSlug() {
        return slug;
    }

    /// Sets the URL slug of the site.
    public LaunchPage setSlug(String value) {
        this.slug = value;
        return this;
    }

    /// Returns the page title.
    public String getTitle() {
        return title;
    }

    /// Sets the page title.
    public LaunchPage setTitle(String value) {
        this.title = value;
        return this;
    }

    /// Returns the meta description.
    public String getDescription() {
        return description;
    }

    /// Sets the meta description.
    public LaunchPage setDescription(String value) {
        this.description = value;
        return this;
    }

    /// Returns the theme name.
    public String getTheme() {
        return theme;
    }

    /// Sets the theme; a name not in [#THEMES] selects `light`.
    public LaunchPage setTheme(String value) {
        this.theme = THEMES.contains(value) ? value : "light";
        return this;
    }

    /// Returns the accent name.
    public String getAccent() {
        return accent;
    }

    /// Sets the accent; a name not in [#ACCENTS] selects `blue`.
    public LaunchPage setAccent(String value) {
        this.accent = ACCENTS.contains(value) ? value : "blue";
        return this;
    }

    /// Returns the CSS classes of the page body.
    public String getBodyClass() {
        return "lp lp-theme-" + theme + " lp-accent-" + accent;
    }

    /// Returns the A/B variant this page renders.
    public String getVariant() {
        return variant;
    }

    /// Sets the A/B variant this page renders; it is posted back with a sign-up.
    public LaunchPage setVariant(String value) {
        this.variant = value;
        return this;
    }

    /// Returns the referral code the visitor arrived with, if any.
    public String getReferralCode() {
        return referralCode;
    }

    /// Sets the referral code the visitor arrived with.
    public LaunchPage setReferralCode(String value) {
        this.referralCode = value;
        return this;
    }

    /// Returns the message shown above the waitlist form after a rejected sign-up.
    public String getFormError() {
        return formError;
    }

    /// Sets the message shown above the waitlist form after a rejected sign-up.
    public LaunchPage setFormError(String value) {
        this.formError = value;
        return this;
    }

    /// Returns the address the rejected form is refilled with.
    public String getEmail() {
        return email;
    }

    /// Sets the address the rejected form is refilled with.
    public LaunchPage setEmail(String value) {
        this.email = value;
        return this;
    }

    /// Returns the launch date as display text.
    public String getLaunchDate() {
        return launchDate;
    }

    /// Sets the launch date as display text.
    public LaunchPage setLaunchDate(String value) {
        this.launchDate = value;
        return this;
    }

    /// Returns the number of people on the waitlist.
    public int getWaitingCount() {
        return waitingCount;
    }

    /// Sets the number of people on the waitlist.
    public LaunchPage setWaitingCount(int value) {
        this.waitingCount = value;
        return this;
    }

    /// Whether the "Built with Codename One" footer shows.
    public boolean isBranding() {
        return branding;
    }

    /// Sets whether the "Built with Codename One" footer shows.
    public LaunchPage setBranding(boolean value) {
        this.branding = value;
        return this;
    }

    /// Whether a `leaderboard` model is supplied for the leaderboard block.
    public boolean isLeaderboard() {
        return leaderboard;
    }

    /// Sets whether a `leaderboard` model is supplied for the leaderboard block.
    public LaunchPage setLeaderboard(boolean value) {
        this.leaderboard = value;
        return this;
    }

    /// Whether a `board` model is supplied for the suggestions block.
    public boolean isSuggestions() {
        return suggestions;
    }

    /// Sets whether a `board` model is supplied for the suggestions block.
    public LaunchPage setSuggestions(boolean value) {
        this.suggestions = value;
        return this;
    }

    /// Whether the site has a published app mock at `/l/{slug}/mock/`.
    public boolean isMock() {
        return mock;
    }

    /// Sets whether the site has a published app mock at `/l/{slug}/mock/`.
    public LaunchPage setMock(boolean value) {
        this.mock = value;
        return this;
    }

    /// Returns the blocks in page order.
    public List<LaunchBlock> getBlocks() {
        return Collections.unmodifiableList(blocks);
    }

    /// Replaces the blocks; null clears them.
    public LaunchPage setBlocks(List<LaunchBlock> value) {
        this.blocks = value == null ? new ArrayList<LaunchBlock>() : new ArrayList<LaunchBlock>(value);
        return this;
    }

    /// Returns the extra waitlist questions.
    public List<SignupField> getFields() {
        return Collections.unmodifiableList(fields);
    }

    /// Replaces the extra waitlist questions; null clears them.
    public LaunchPage setFields(List<SignupField> value) {
        this.fields = value == null ? new ArrayList<SignupField>() : new ArrayList<SignupField>(value);
        return this;
    }

    /// Returns the referral reward ladder.
    public List<RewardTier> getRewards() {
        return Collections.unmodifiableList(rewards);
    }

    /// Replaces the referral reward ladder; null clears it.
    public LaunchPage setRewards(List<RewardTier> value) {
        this.rewards = value == null ? new ArrayList<RewardTier>() : new ArrayList<RewardTier>(value);
        return this;
    }
}
