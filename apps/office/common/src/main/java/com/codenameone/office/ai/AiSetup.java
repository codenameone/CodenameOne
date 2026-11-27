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
package com.codenameone.office.ai;

import com.codename1.ai.ModelManager;
import com.codename1.ai.SystemLlmClient;
import com.codename1.components.MultiButton;
import com.codename1.io.Log;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;

import java.io.IOException;

/// Choosing the assistant's model: the system's, one to download, or an endpoint.
///
/// The download list is the deployment's catalog, a JSON document at the app property
/// `office.ai.catalog` in `ModelManager.loadCatalog`'s format, so an organization lists
/// the models it has vetted and nothing about a model (its URL, its checksum) is
/// compiled into the app.
public final class AiSetup {
    private AiSetup() {
    }

    /// Shows the settings, returning to `back`.
    ///
    /// #### Parameters
    ///
    /// - `back`: the form to return to
    public static void show(final Form back) {
        final Form f = new Form("Assistant settings", BoxLayout.y());
        f.getToolbar().setBackCommand("", e -> back.showBack());
        final ModelManager mm = ModelManager.getDefault();
        loadCatalog(mm);
        if (SystemLlmClient.isSupported()) {
            MultiButton sys = new MultiButton("This device's model");
            sys.setTextLine2(AiSettings.SYSTEM.equals(AiSettings.getKind()) ? "In use" : "Runs on the device");
            sys.addActionListener(e -> {
                AiSettings.useSystem();
                show(back);
            });
            f.add(sys);
        }
        f.add(new Label("Download a model"));
        if (mm.getCatalog().isEmpty()) {
            f.add(new Label("No models listed by this installation"));
        }
        for (final ModelManager.ModelInfo m : mm.getCatalog()) {
            final MultiButton b = new MultiButton(m.name);
            boolean inUse = AiSettings.DOWNLOADED.equals(AiSettings.getKind()) && m.id.equals(AiSettings.getDownloadedModel());
            b.setTextLine2(inUse ? "In use" : mm.isInstalled(m.id) ? "On this device"
                    : (m.size / (1024 * 1024)) + " MB" + (m.license == null ? "" : ", " + m.license));
            b.addActionListener(e -> {
                if (mm.isInstalled(m.id)) {
                    AiSettings.useDownloaded(m.id);
                    show(back);
                    return;
                }
                String refused = mm.checkCanDownload(m.id);
                if (refused != null) {
                    Dialog.show("Cannot download", refused, "OK", null);
                    return;
                }
                mm.download(m.id, (id, done, total) -> CN.callSerially(() -> {
                    b.setTextLine2("Downloading " + (total > 0 ? done * 100 / total : 0) + "%");
                    b.repaint();
                })).ready(path -> CN.callSerially(() -> {
                    AiSettings.useDownloaded(m.id);
                    show(back);
                })).except(err -> CN.callSerially(() -> Dialog.show("Download failed", err.getMessage(), "OK", null)));
            });
            f.add(b);
        }
        f.add(new Label("Or use an endpoint (Ollama, llama.cpp, vLLM, a hosted API)"));
        final TextField url = new TextField(AiSettings.getEndpointUrl(), "Base URL", 40, TextField.URL);
        final TextField model = new TextField(AiSettings.getEndpointModel(), "Model", 20, TextField.ANY);
        final TextField key = new TextField("", "API key (optional)", 40, TextField.PASSWORD);
        Button use = new Button(AiSettings.ENDPOINT.equals(AiSettings.getKind()) ? "Update endpoint" : "Use endpoint");
        use.addActionListener(e -> {
            AiSettings.useEndpoint(url.getText(), key.getText(), model.getText());
            show(back);
        });
        Container ep = BoxLayout.encloseY(url, model, key, use);
        f.add(ep);
        f.show();
    }

    private static void loadCatalog(ModelManager mm) {
        String at = com.codenameone.office.server.OfficeConfig.get("office.ai.catalog");
        if (at == null || !mm.getCatalog().isEmpty()) {
            return;
        }
        Response<String> r = Rest.get(at).getAsString();
        if (r.getResponseCode() == 200 && r.getResponseData() != null) {
            try {
                mm.loadCatalog(r.getResponseData());
            } catch (IOException ex) {
                Log.e(ex);
            }
        }
    }
}
