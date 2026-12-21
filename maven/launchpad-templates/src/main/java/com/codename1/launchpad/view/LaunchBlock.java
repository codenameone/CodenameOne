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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// One block of a launch page: its kind selects the markup, the rest is content.
/// Kinds: `hero`, `features`, `mock`, `waitlist`, `stats`, `rewards`, `leaderboard`,
/// `suggestions`, `faq`, `quote`, `cta`. An unknown kind renders nothing.
public final class LaunchBlock {
    private String kind;
    private String heading;
    private String body;
    private String ctaLabel;
    private String frame = "phone";
    private List<LaunchItem> items = new ArrayList<LaunchItem>();

    /// Returns the CSS classes of a `mock` block's device frame.
    public String getFrameClass() {
        return "lp-frame lp-frame-" + frame;
    }

    /// Returns the kind.
    public String getKind() {
        return kind;
    }

    /// Sets the kind.
    public LaunchBlock setKind(String value) {
        this.kind = value;
        return this;
    }

    /// Returns the heading.
    public String getHeading() {
        return heading;
    }

    /// Sets the heading.
    public LaunchBlock setHeading(String value) {
        this.heading = value;
        return this;
    }

    /// Returns the body.
    public String getBody() {
        return body;
    }

    /// Sets the body.
    public LaunchBlock setBody(String value) {
        this.body = value;
        return this;
    }

    /// Returns the ctaLabel.
    public String getCtaLabel() {
        return ctaLabel;
    }

    /// Sets the ctaLabel.
    public LaunchBlock setCtaLabel(String value) {
        this.ctaLabel = value;
        return this;
    }

    /// Returns the frame.
    public String getFrame() {
        return frame;
    }

    /// Sets the device frame of a `mock` block: `phone`, `tablet` or `desktop`. Any
    /// other value selects `phone`.
    public LaunchBlock setFrame(String value) {
        this.frame = "tablet".equals(value) || "desktop".equals(value) ? value : "phone";
        return this;
    }

    /// Returns the items.
    public List<LaunchItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    /// Replaces the items; null clears them.
    public LaunchBlock setItems(List<LaunchItem> value) {
        this.items = value == null ? new ArrayList<LaunchItem>() : new ArrayList<LaunchItem>(value);
        return this;
    }
}
