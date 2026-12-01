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
package com.codename1.codevisualizer;

import com.codename1.io.Preferences;
import com.codename1.io.Storage;
import com.codename1.ui.Button;
import com.codename1.ui.FontImage;

import java.util.HashMap;
import java.util.Map;

/// What the reviewer approved, kept in the app's storage per repository: each approved
/// method or file under its key, with the fingerprint its text had when it was approved.
/// The fingerprint is what makes a later push to the branch matter: an approved method the
/// branch changes again no longer matches, so it comes back for review on its own.
final class Approvals {
    private final String storageKey;
    private final Map<String, String> approved;

    @SuppressWarnings("unchecked")
    Approvals(String root) {
        storageKey = "cv-approvals-" + Integer.toHexString(root.hashCode());
        Object stored = null;
        try {
            stored = Storage.getInstance().readObject(storageKey);
        } catch (RuntimeException e) {
            stored = null;
        }
        approved = stored instanceof Map ? new HashMap<String, String>((Map<String, String>) stored)
                : new HashMap<String, String>();
    }

    /// Whether `key` is approved at fingerprint `fingerprint`, its text unchanged since.
    boolean isApproved(String key, String fingerprint) {
        return fingerprint != null && fingerprint.length() > 0 && fingerprint.equals(approved.get(key));
    }

    /// Whether `key` was approved at some other fingerprint: it changed after approval.
    boolean changedSinceApproval(String key, String fingerprint) {
        String was = approved.get(key);
        return was != null && !was.equals(fingerprint);
    }

    void approve(String key, String fingerprint) {
        approved.put(key, fingerprint);
        save();
    }

    void revoke(String key) {
        approved.remove(key);
        save();
    }

    int size() {
        return approved.size();
    }

    /// The `hide` request that leaves approved items out of every answer.
    String hideRequest() {
        StringBuilder sb = new StringBuilder("hide");
        boolean first = true;
        for (Map.Entry<String, String> e : approved.entrySet()) {
            sb.append(first ? " " : "|").append(e.getKey()).append('=').append(e.getValue());
            first = false;
        }
        return sb.toString();
    }

    /// Whether approved changes are left out of the views; remembered between runs.
    static boolean isHiding() {
        return Preferences.get("cv.hideApproved", false);
    }

    static void setHiding(boolean hide) {
        Preferences.set("cv.hideApproved", hide);
    }

    /// Approves the change of a method (or file) whose answer carries its key `k` and
    /// fingerprint `h`, or takes the approval back. An approval made before the branch
    /// changed the item again says so, and approving again records the new text.
    static Button button(final CodeVisualizer app, final Map<String, Object> item) {
        return button(app, item, false);
    }

    /// The approve button; `primary` is the filled one that leads a view's header.
    static Button button(final CodeVisualizer app, final Map<String, Object> item, boolean primary) {
        final String key = Data.s(item, "k", "");
        final String fp = Data.s(item, "h", "");
        final Approvals a = app.approvals();
        final boolean approved = a != null && a.isApproved(key, fp);
        boolean changed = a != null && a.changedSinceApproval(key, fp);
        Button b = new Button(approved ? "Approved" : changed ? "Changed Since Approval: Approve Again" : "Approve",
                approved ? (primary ? "VizPrimaryOn" : "VizActionOn") : primary ? "VizPrimary" : "VizAction");
        FontImage.setMaterialIcon(b, approved ? FontImage.MATERIAL_CHECK_CIRCLE : FontImage.MATERIAL_CHECK, 3.5f);
        b.setName("Approve " + key);
        b.setTooltip(approved ? "Click to take the approval back" : "Mark this change reviewed and good; "
                + "it is left out while approved changes are hidden, until the branch changes it again");
        b.setEnabled(key.length() > 0 && fp.length() > 0 && a != null);
        b.addActionListener(e -> {
            if (approved) {
                app.revoke(key);
            } else {
                app.approve(key, fp);
            }
        });
        return b;
    }

    private void save() {
        Storage.getInstance().writeObject(storageKey, new HashMap<String, String>(approved));
    }
}
