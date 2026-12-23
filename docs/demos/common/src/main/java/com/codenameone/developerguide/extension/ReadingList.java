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
package com.codenameone.developerguide.extension;

import com.codename1.extension.BrowserTab;
import com.codename1.extension.Extension;
import com.codename1.extension.ExtensionApplication;
import com.codename1.extension.ExtensionMessage;
import com.codename1.extension.Guide;
import com.codename1.extension.GuideStep;
import com.codename1.extension.Locator;
import com.codename1.extension.Page;
import com.codename1.extension.PageEvent;
import com.codename1.extension.PagePanel;
import com.codename1.ui.Button;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

import java.util.Map;

/// Snippets for the extension written in Java, in the Browser Extensions chapter.
// tag::application[]
public class ReadingList extends ExtensionApplication {
    @Override
    public void onInstalled(String reason) {
        Extension.addContextMenu("save", "Save to reading list", "page");
        Extension.setAlarm("remind", 60, 24 * 60);
    }

    @Override
    public void onContextMenu(String menuId, BrowserTab tab, String selection) {
        Extension.storage().put("item:" + tab.getUrl(), tab.getTitle());
        Extension.setBadge(String.valueOf(count()), 0x1565c0);
    }

    @Override
    public void onAlarm(String name) {
        if (count() > 0) {
            Extension.notify("remind", "Reading list", count() + " pages are waiting");
        }
    }

    @Override
    public Form createPopup() {
        Form f = new Form("Reading list", BoxLayout.y());
        for (String key : Extension.storage().keys()) {
            if (key.startsWith("item:")) {
                final String url = key.substring(5);
                Button open = new Button(Extension.storage().get(key));
                open.addActionListener(e -> Extension.openTab(url, true));
                f.add(open);
            }
        }
        return f;
    }

    static int count() {
        int n = 0;
        for (String key : Extension.storage().keys()) {
            if (key.startsWith("item:")) {
                n++;
            }
        }
        return n;
    }
    // end::application[]

    // tag::messaging[]
    // In the popup or another page of the extension:
    void refresh(Label status) {
        Object reply = Extension.send("status", null);
        status.setText(String.valueOf(reply));
    }

    // In the background:
    @Override
    public void onMessage(ExtensionMessage message) {
        if ("status".equals(message.getType())) {
            message.reply(count() + " saved");
        }
    }
    // end::messaging[]

    // tag::page[]
    void checkPrice(BrowserTab tab) {
        Page page = tab.getPage();
        page.waitFor(Locator.role("heading", "Order summary"), 10000);
        String total = page.read(Locator.label("Total"));
        page.highlight(Locator.role("button", "Place order"), "Total: " + total);
        page.watch("order", Locator.role("button", "Place order"));
        page.showPanel(new PagePanel("Reading list")
                .setText("Save this order for later?")
                .addButton("save", "Save"));
    }

    @Override
    public void onPageEvent(PageEvent event) {
        if (PageEvent.KIND_PANEL.equals(event.getKind()) && "save".equals(event.getId())) {
            Extension.storage().put("item:" + event.getUrl(), "Order");
            event.getPage().hidePanel();
        }
    }
    // end::page[]

    // tag::guide[]
    void connectAccount() {
        String session = Extension.startGuide(new Guide("token", "Create an API token",
                "https://portal.example.org/tokens")
                .addStep(new GuideStep("create", "Create a token")
                        .setText("Click New token")
                        .setHighlight(Locator.role("button", "New token"))
                        .setWaitFor(Locator.text("Token created").partial())
                        .addExtract("token", Locator.label("Token"), null, null)));
        Extension.storage().put("pending-guide", session);
    }

    @Override
    public void onGuideComplete(String session, Map<String, String> values) {
        if (session.equals(Extension.storage().get("pending-guide"))) {
            Extension.syncStorage().put("token", values.get("token"));
        }
    }
    // end::guide[]
}
