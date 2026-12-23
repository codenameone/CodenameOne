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
package com.example.notes;

import com.codename1.extension.BrowserTab;
import com.codename1.extension.Extension;
import com.codename1.extension.ExtensionApplication;
import com.codename1.extension.ExtensionMessage;
import com.codename1.extension.Locator;
import com.codename1.extension.Page;
import com.codename1.extension.PageEvent;
import com.codename1.extension.PagePanel;
import com.codename1.ui.Button;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

import java.util.HashMap;
import java.util.Map;

/// The sample extension: background callbacks, a popup, a side panel and an options page, a
/// web page driven through Page, and a guide the background runs. test.mjs drives each.
public class NotesExt extends ExtensionApplication {
    @Override
    public void onInstalled(String reason) {
        Extension.storage().put("installed", reason);
        Extension.setAlarm("tick", 0.01, 0);
        Extension.addContextMenu("save", "Save to Notes", "selection");
        Extension.setBadge("on", 0x2e7d32);
    }

    @Override
    public void onAlarm(String name) {
        String n = Extension.storage().get("alarms");
        Extension.storage().put("alarms", String.valueOf(n == null ? 1 : Integer.parseInt(n) + 1));
    }

    @Override
    public void onMessage(ExtensionMessage m) {
        if ("ping".equals(m.getType())) {
            m.reply("pong:" + Extension.storage().get("installed"));
        } else if ("guide".equals(m.getType())) {
            String id = Extension.startGuide(new com.codename1.extension.Guide("t", "Read the total", m.getString("url"))
                    .addStep(new com.codename1.extension.GuideStep("read", "Read the total")
                            .addExtract("total", Locator.label("Total"), null, null)));
            Extension.storage().put("guide-session", id);
            m.reply(id);
        } else if ("drive".equals(m.getType())) {
            BrowserTab tab = Extension.openTab(m.getString("url"), true);
            Page page = tab.getPage();
            page.waitFor(Locator.text("Hello page"), 10000);
            String total = page.read(Locator.label("Total"));
            page.highlight(Locator.role("button", "Checkout"), "Total " + total);
            page.watch("checkout", Locator.role("button", "Checkout"));
            page.showPanel(new PagePanel("Notes").setText("Save a note").addField("note", "Note", "")
                    .addButton("save", "Save"));
            Map<String, Object> r = new HashMap<String, Object>();
            r.put("total", total);
            r.put("count", Integer.valueOf(page.count(Locator.css("li"))));
            m.reply(r);
        }
    }

    @Override
    public void onGuideStep(String session, int step) {
        Extension.storage().put("guide-step", session + ":" + step);
    }

    @Override
    public void onGuideComplete(String session, Map<String, String> values) {
        Extension.storage().put("guide-done", session + ":" + values.get("total"));
    }

    @Override
    public void onGuideCancelled(String session, String reason) {
        Extension.storage().put("guide-cancelled", session + ":" + reason);
    }

    @Override
    public void onPageEvent(PageEvent e) {
        Extension.storage().put("event-" + e.getKind() + "-" + e.getId(),
                e.getKind() + ":" + e.getValue() + ":" + e.getValues().get("note"));
    }

    @Override
    public Form createPopup() {
        final Form f = new Form("Notes", BoxLayout.y());
        Extension.storage().put("popup-opened", "yes");
        f.add(new Label("Installed: " + Extension.storage().get("installed")));
        final Label answer = new Label("...");
        Button b = new Button("Ping");
        b.setName("ping");
        b.addActionListener(new com.codename1.ui.events.ActionListener() {
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                Object r = Extension.send("ping", null);
                answer.setText(String.valueOf(r));
                Extension.storage().put("popup-saw", String.valueOf(r));
                f.revalidate();
            }
        });
        f.add(b).add(answer);
        return f;
    }

    @Override
    public Form createSidePanel() {
        Extension.storage().put("sidepanel-opened", "yes");
        Form f = new Form("Notes", BoxLayout.y());
        f.add(new Label("Side panel"));
        return f;
    }

    @Override
    public Form createOptions() {
        Form f = new Form("Options", BoxLayout.y());
        f.add(new Label("Options page"));
        return f;
    }
}
