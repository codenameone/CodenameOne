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

import com.codename1.components.SpanLabel;
import com.codename1.ai.SystemLlmClient;
import com.codename1.io.Log;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import java.io.IOException;

/// The assistant's settings, as a dialog over the current window: a card per place the
/// assistant can run, the endpoint's fields under its card, and Done. Escape closes it.
public final class AiSetup {
    private AiSetup() {
    }

    /// Shows the settings over `owner`.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the window the dialog opens over
    public static void show(final Form owner) {
        final Dialog d = new Dialog(new BorderLayout());
        d.setDisposeWhenPointerOutOfBounds(false);
        final Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        fill(d, list);
        Label title = new Label("Assistant", "DialogTitle");
        title.getAllStyles().setPaddingLeft(0);
        SpanLabel intro = new SpanLabel("Pick where the assistant thinks. Nothing leaves this computer "
                + "unless you choose an endpoint.", "SecondaryLabel");
        Button done = new Button("Done", "RaisedButton");
        done.addActionListener(e -> d.dispose());
        // the title goes in the content, not the dialog's title area, which this theme
        // leaves empty in desktop mode
        d.add(BorderLayout.NORTH, BoxLayout.encloseY(title, intro));
        d.add(BorderLayout.CENTER, list);
        d.add(BorderLayout.SOUTH, FlowLayout.encloseRight(done));
        d.setBackCommand(new com.codename1.ui.Command("Close") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                d.dispose();
            }
        });
        // packed to its content, at a readable width; the list scrolls only when the
        // window is too short for it
        int w = Math.min(CN.getDisplayWidth() * 9 / 10, CN.convertToPixels(130));
        list.setPreferredW(w);
        int room = CN.getDisplayHeight() * 7 / 10;
        if (list.getPreferredH() > room) {
            list.setPreferredH(room);
        }
        d.showPacked(BorderLayout.CENTER, true);
    }

    /// Rebuilds the cards, after a choice changed which one is in use.
    private static void fill(final Dialog d, final Container list) {
        list.removeAll();
        loadCatalog();
        final Runnable again = () -> {
            fill(d, list);
            list.revalidate();
        };
        if (SystemLlmClient.isSupported()) {
            list.add(card(FontImage.MATERIAL_COMPUTER, "This computer's built-in model",
                    "Private and free; quality depends on the operating system",
                    AiSettings.SYSTEM.equals(AiSettings.getKind()), () -> {
                        AiSettings.useSystem();
                        again.run();
                    }));
        }
        list.add(new Label("Download a model", "SectionHeading"));
        if (ModelCatalog.models().isEmpty()) {
            list.add(new SpanLabel("This installation lists no models to download.", "SecondaryLabel"));
        }
        for (final ModelCatalog.Model m : ModelCatalog.models()) {
            boolean inUse = AiSettings.DOWNLOADED.equals(AiSettings.getKind())
                    && m.id.equals(AiSettings.getDownloadedModel());
            String meta = ModelCatalog.isInstalled(m.id) ? "On this computer"
                    : (m.size / (1024 * 1024)) + " MB download" + (m.license == null ? "" : " \u00b7 " + m.license);
            final Container[] self = new Container[1];
            self[0] = card(FontImage.MATERIAL_DOWNLOAD, m.name, meta, inUse, () -> {
                if (ModelCatalog.isInstalled(m.id)) {
                    AiSettings.useDownloaded(m.id);
                    again.run();
                    return;
                }
                String refused = ModelCatalog.checkCanDownload(m.id);
                if (refused != null) {
                    Dialog.show("Cannot download", refused, "OK", null);
                    return;
                }
                final Label status = (Label) self[0].getClientProperty("meta");
                ModelCatalog.download(m.id, e -> CN.callSerially(() -> {
                    long total = e.getLength() > 0 ? e.getLength() : m.size;
                    status.setText("Downloading " + (total > 0 ? e.getSentReceived() * 100L / total : 0) + "%");
                    status.repaint();
                })).ready(path -> CN.callSerially(() -> {
                    AiSettings.useDownloaded(m.id);
                    again.run();
                })).except(err -> CN.callSerially(() -> com.codenameone.office.commands.Trouble.show(
                        "Download failed", err)));
            });
            list.add(self[0]);
        }
        list.add(new Label("Use a server", "SectionHeading"));
        boolean endpoint = AiSettings.ENDPOINT.equals(AiSettings.getKind());
        final TextField url = new TextField(AiSettings.getEndpointUrl(), "http://localhost:11434/v1", 40, TextField.URL);
        final TextField model = new TextField(AiSettings.getEndpointModel(), "llama3.2", 20, TextField.ANY);
        final TextField key = new TextField("", "Only if the server asks for one", 40, TextField.PASSWORD);
        Container fields = BoxLayout.encloseY(new Label("Address", "FieldLabel"), url,
                new Label("Model", "FieldLabel"), model, new Label("API key", "FieldLabel"), key);
        Button use = new Button(endpoint ? "Save" : "Use this server", "RaisedButton");
        use.addActionListener(e -> {
            if (url.getText().trim().length() == 0) {
                Dialog.show("Use a server", "Enter the server's address first.", "OK", null);
                return;
            }
            AiSettings.useEndpoint(url.getText().trim(), key.getText(), model.getText().trim());
            again.run();
        });
        Container server = card(FontImage.MATERIAL_DNS, "Ollama, llama.cpp, vLLM or a hosted API",
                "Any server that speaks the OpenAI chat API", endpoint, null);
        server.add(BorderLayout.SOUTH, BoxLayout.encloseY(fields, FlowLayout.encloseRight(use)));
        list.add(server);
    }

    /// A selectable card: icon, title, one line of detail, and "In use" when it is.
    private static Container card(char icon, String title, String meta, boolean selected, final Runnable pick) {
        Container c = new Container(new BorderLayout(), selected ? "ChoiceCardSelected" : "ChoiceCard");
        Label ic = new Label("", "BarIcon");
        ic.setMaterialIcon(icon, 4f);
        Label t = new Label(title, "CardTitle");
        Label m = new Label(meta, "CardMeta");
        c.putClientProperty("meta", m);
        Container text = BoxLayout.encloseY(t, m);
        Container row = new Container(new BorderLayout());
        row.add(BorderLayout.WEST, ic);
        row.add(BorderLayout.CENTER, text);
        if (selected) {
            row.add(BorderLayout.EAST, new Label("In use", "ChoiceBadge"));
        }
        c.add(BorderLayout.CENTER, row);
        if (pick != null && !selected) {
            Button lead = new Button();
            lead.setUIID("Container");
            lead.setAccessibilityText(title);
            lead.addActionListener(e -> pick.run());
            row.add(BorderLayout.SOUTH, lead);
            row.setLeadComponent(lead);
        }
        return c;
    }

    private static void loadCatalog() {
        String at = com.codenameone.office.server.OfficeConfig.get("office.ai.catalog");
        if (at == null || !ModelCatalog.models().isEmpty()) {
            return;
        }
        Response<String> r = Rest.get(at).getAsString();
        if (r.getResponseCode() == 200 && r.getResponseData() != null) {
            try {
                ModelCatalog.load(r.getResponseData());
            } catch (IOException ex) {
                Log.e(ex);
            }
        }
    }
}
