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

import com.codename1.extension.BrowserExtension;
import com.codename1.extension.Guide;
import com.codename1.extension.GuideListener;
import com.codename1.extension.GuideSession;
import com.codename1.extension.GuideStep;
import com.codename1.extension.Locator;
import com.codename1.ui.Button;
import com.codename1.io.Log;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BoxLayout;

import java.util.Map;

/// Snippets for the Browser Extensions chapter of the developer guide.
public class BrowserExtensionSnippets {

    void offerGuide() {
        // tag::detect[]
        Form form = new Form("Account", BoxLayout.y());
        if (BrowserExtension.isInstalled()) {
            Button guideMe = new Button("Guide me");
            guideMe.addActionListener(e -> Log.p("Start the guide here"));
            form.add(guideMe);
        }
        form.show();
        // end::detect[]
    }

    void badge() {
        // tag::badge[]
        int unread = 3;
        BrowserExtension.setBadge(unread == 0 ? "" : String.valueOf(unread), 0xffd93025);
        // end::badge[]
    }

    void startKeyGuide() {
        // tag::guide[]
        Guide guide = new Guide("api-key", "Create an API key",
                "https://portal.example.org/settings")
            .addStep(new GuideStep("open", "Open the keys page")
                .setText("Click Keys in the settings menu.")
                .setHighlight(Locator.role("link", "Keys")))
            .addStep(new GuideStep("create", "Create a key")
                .setText("Click Generate key and give it a name.")
                .setUrlPattern("https://portal.example.org/settings/keys*")
                .setHighlight(Locator.role("button", "Generate key"))
                .setWaitFor(Locator.text("Key created").partial())
                .addExtract("keyId", Locator.label("Key ID"))
                .addFile("keyFile", "Drop the key file you downloaded", ".pem"));

        BrowserExtension.startGuide(guide, new GuideListener() {
            @Override
            public void stepChanged(GuideSession session, int step) {
                // Mirror progress in the application, if you like.
            }

            @Override
            public void completed(GuideSession session, Map<String, String> values) {
                // keyFile holds the file's bytes, Base64 encoded.
                Log.p("Key " + values.get("keyId") + " received");
            }

            @Override
            public void cancelled(GuideSession session, String reason) {
                // "user", "closed", "app", "unavailable", or the extension's explanation.
            }
        });
        // end::guide[]
    }
}
