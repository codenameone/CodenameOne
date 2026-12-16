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
package com.codenameone.office.server;

import com.codenameone.office.commands.Trouble;
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.TextField;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.PrivacyApi;
import com.codenameone.office.api.PrivacyDto;
import com.codenameone.office.commands.Ask;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// The privacy screens: the section of Server settings that picks a preset and
/// toggles each setting, the label badge and its picker, the DLP dialogs and
/// the administrator's audit view. The decisions are [PrivacyController]'s and
/// [PrivacyModel]'s; this class only lays them out.
public final class PrivacyUi {
    private static final String DLP = "Data protection";

    /// The prompts the flows ask through, as dialogs.
    public static final PrivacyController.Prompts DIALOGS = new PrivacyController.Prompts() {
        @Override
        public void confirm(String message, PrivacyController.Answer answer) {
            answer.chosen(Ask.confirm(DLP, message, "Send anyway"));
        }

        @Override
        public void block(String message) {
            Ask.tell(DLP, message);
        }
    };

    private PrivacyUi() {
    }

    private static PrivacyController controller() {
        PrivacyApi api = OfficeServer.isSignedIn() ? OfficeServer.privacy() : null;
        return api == null ? null : new PrivacyController(api, DIALOGS);
    }

    /// Runs `proceed` once DLP allows `action` on document `id`; offline, or
    /// without a server document, it runs at once.
    public static void guard(String id, String action, Runnable proceed) {
        PrivacyController c = controller();
        if (c == null || id == null) {
            proceed.run();
            return;
        }
        c.guard(id, action, proceed);
    }

    /// The label badge of document `id`: its label, in the warning style for
    /// Confidential and Restricted. Tapping it offers the label picker to the
    /// owner or an administrator.
    public static Button badge(final String id, final boolean owner) {
        final Button b = new Button(PrivacyModel.badge(OrgPolicy.labelOf(id)));
        style(b, OrgPolicy.labelOf(id));
        PrivacyController c = controller();
        if (c != null && id != null) {
            c.loadLabel(id, v -> CN.callSerially(() -> {
                b.setText(PrivacyModel.badge(OrgPolicy.labelOf(id)));
                style(b, OrgPolicy.labelOf(id));
                b.repaint();
            }));
        }
        b.addActionListener(e -> {
            if (!PrivacyController.canSetLabel(owner, OfficeServer.isAdmin())) {
                Ask.tell("Sensitivity label", "Only the owner or an administrator can change the label.");
                return;
            }
            chooseLabel(id, b);
        });
        return b;
    }

    private static void style(Button b, String label) {
        b.setUIID(PrivacyModel.badgeWarns(label) ? "LabelBadgeWarn" : "LabelBadge");
    }

    /// Offers the labels for document `id` and sets the one chosen.
    public static void chooseLabel(final String id, final Button badge) {
        final PrivacyController c = controller();
        if (c == null || id == null) {
            Ask.tell("Sensitivity label", "Save the document to a server to label it.");
            return;
        }
        int chosen = Ask.pick("Sensitivity label", "How sensitive is this document?", PrivacyController.LABELS);
        if (chosen < 0 || chosen >= PrivacyController.LABELS.length) {
            return;
        }
        c.setLabel(id, PrivacyController.LABELS[chosen], v -> {
            if (v != null && badge != null) {
                CN.callSerially(() -> {
                    badge.setText(PrivacyModel.badge(v));
                    style(badge, v);
                    badge.repaint();
                });
            }
        });
    }

    /// The privacy section of Server settings: a preset picker, a toggle per
    /// setting and Save, which sends the policy to the server.
    public static Container section(final PrivacyApi api, PrivacyDto start) {
        final PrivacyDto[] p = {start};
        Container box = new Container(BoxLayout.y());
        box.add(new Label("Privacy"));
        ButtonGroup group = new ButtonGroup();
        Container presets = new Container(BoxLayout.x());
        final CheckBox[] toggles = new CheckBox[PrivacyController.TOGGLES.length];
        for (final String preset : PrivacyController.PRESETS) {
            RadioButton r = new RadioButton(preset);
            group.add(r);
            r.setSelected(preset.equals(start.preset()));
            r.addActionListener(e -> p[0] = new PrivacyDto(preset, p[0].studentGroup(), p[0].studentPublicLinks(),
                    p[0].studentAi(), p[0].staffAi(), p[0].studentExport(), p[0].studentPrint(), p[0].watermark(),
                    p[0].dlp(), p[0].minimalProfile(), p[0].classOnlyNearby(), p[0].staffViewSubmissions(),
                    p[0].student()));
            presets.add(r);
        }
        box.add(presets);
        for (int i = 0; i < toggles.length; i++) {
            final String name = PrivacyController.TOGGLES[i];
            final CheckBox cb = new CheckBox(name);
            cb.setSelected(PrivacyController.isOn(start, name));
            cb.addActionListener(e -> p[0] = PrivacyModel.toggle(p[0], name, cb.isSelected()));
            toggles[i] = cb;
            box.add(cb);
        }
        final TextField dlp = new TextField(start.dlp() == null ? "off" : start.dlp());
        dlp.setHint("off, warn or block");
        box.add(new Label("Data loss prevention"));
        box.add(dlp);
        box.add(new Button(new com.codename1.ui.Command("Save privacy") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                PrivacyDto q = PrivacyController.withDlp(p[0], dlp.getText());
                api.update(q, r -> {
                    if (r != null && r.getResponseCode() / 100 == 2 && r.getResponseData() != null) {
                        OrgPolicy.setPrivacy(r.getResponseData());
                        Ask.tell("Privacy", "Privacy settings saved.");
                    } else {
                        Ask.tell("Privacy", "The server refused (" + (r == null ? 0 : r.getResponseCode()) + ").");
                    }
                });
            }
        }));
        box.add(new Button(new com.codename1.ui.Command("Audit log") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                audit();
            }
        }));
        return box;
    }

    /// The audit view: filters by user, action and date, the matching rows and
    /// an Export CSV that saves the rows and offers them to share.
    public static void audit() {
        final PrivacyController c = controller();
        if (c == null) {
            Ask.tell("Audit log", "Sign in to a server to read its audit log.");
            return;
        }
        final Dialog d = new Dialog("Audit log", BoxLayout.y());
        final TextField user = new TextField();
        user.setHint("user");
        final TextField action = new TextField();
        action.setHint("action, such as dlp-warn or label");
        final TextField from = new TextField();
        from.setHint("from, 2026-01-31");
        final TextField to = new TextField();
        to.setHint("to, 2026-12-31");
        final Container rows = new Container(BoxLayout.y());
        rows.setScrollableY(true);
        final List<AuditDto> last = new ArrayList<AuditDto>();
        final boolean[] searched = {false};
        d.add(user);
        d.add(action);
        d.add(from);
        d.add(to);
        Container buttons = new Container(BoxLayout.x());
        buttons.add(new Button(new com.codename1.ui.Command("Search") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                c.searchAudit(user.getText(), action.getText(), from.getText(), to.getText(),
                        found -> CN.callSerially(() -> {
                            last.clear();
                            last.addAll(found);
                            searched[0] = true;
                            rows.removeAll();
                            for (AuditDto a : found) {
                                rows.add(new Label(a.at() + "  " + a.actor() + "  " + a.action() + "  "
                                        + a.subject() + "  " + (a.detail() == null ? "" : a.detail())));
                            }
                            d.revalidate();
                        }));
            }
        }));
        buttons.add(new Button(new com.codename1.ui.Command("Export CSV") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                if (!searched[0]) {
                    Ask.tell("Audit log", "Search first; the rows shown are what is exported.");
                    return;
                }
                exportCsv(PrivacyModel.auditCsv(last));
            }
        }));
        buttons.add(new Button(new com.codename1.ui.Command("Close") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                d.dispose();
            }
        }));
        d.add(buttons);
        Container wrap = new Container(new BorderLayout());
        wrap.add(BorderLayout.CENTER, rows);
        d.add(wrap);
        d.show();
    }

    private static void exportCsv(String csv) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + "audit.csv";
        try (OutputStream out = fs.openOutputStream(path)) {
            out.write(csv.getBytes("UTF-8"));
        } catch (IOException err) {
            Trouble.show("The CSV could not be saved", err);
            return;
        }
        com.codename1.ui.Display.getInstance().share(null, path, "text/csv");
    }
}
