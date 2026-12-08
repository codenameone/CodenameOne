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
package com.codenameone.developerguide.mediaedit;

import com.codename1.ai.LlmClient;
import com.codename1.ai.Tool;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.ai.edit.EditAgent;
import com.codename1.ai.edit.EditSession;
import com.codename1.ai.edit.ImglyCoDesign;
import com.codename1.ai.edit.MediaEditor;
import com.codename1.ai.edit.VideoClips;
import com.codename1.ai.edit.VideoExporter;
import com.codename1.art.ArtDocument;
import com.codename1.art.RasterNode;
import com.codename1.mcp.MCPServer;
import com.codename1.media.VideoWriterBuilder;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;

import java.io.IOException;

/// Samples for the agentic photo and video editing chapter.
public final class MediaEditSnippets {
    private MediaEditSnippets() {
    }

    /// A synthetic photo: a sunset sky over a dark hill, the same on every run.
    public static Image samplePhoto() {
        int w = 480;
        int h = 320;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            double t = y / (double) h;
            int r = (int) (250 - 90 * t);
            int g = (int) (170 - 110 * t);
            int b = (int) (90 + 80 * t);
            for (int x = 0; x < w; x++) {
                double dx = x - 330;
                double dy = y - 150;
                double sun = Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy) / 46);
                double hill = 230 + 40 * Math.sin(x / 70.0);
                int c;
                if (y > hill) {
                    c = 0xff000000 | (40 << 16) | (70 << 8) | 50;
                } else {
                    int rr = Math.min(255, (int) (r + 120 * sun));
                    int gg = Math.min(255, (int) (g + 120 * sun));
                    int bb = Math.min(255, (int) (b + 60 * sun));
                    c = 0xff000000 | (rr << 16) | (gg << 8) | bb;
                }
                px[y * w + x] = c;
            }
        }
        return Image.createImage(px, w, h);
    }

    /// The editor on its adjust panel, for the figure.
    public static Form editor() {
        return show(new MediaEditor(EditSession.forImage(samplePhoto())));
    }

    /// The editor on its filters panel after a script ran, for the figure.
    public static Form filters() {
        EditSession session = EditSession.forImage(samplePhoto());
        session.runScript("adjust contrast=0.2 vibrance=0.3\n"
                + "add_text text=\"Golden hour\" x=24 y=24 size=36 color=#ffffff shadow\n"
                + "filter name=warm");
        session.getModel().clearSelection();
        MediaEditor editor = new MediaEditor(session);
        editor.showPanel(1);
        return show(editor);
    }

    private static Form show(MediaEditor editor) {
        Form form = new Form("Edit", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        return form;
    }

    /// Shows the editor.
    public static void editorSnippet() {
        // tag::media-editor[]
        Image photo = Image.createImage(480, 320, 0xff3366cc);
        EditSession session = EditSession.forImage(photo);
        MediaEditor editor = new MediaEditor(session);
        editor.setAgent(EditAgent.create(LlmClient.system()));

        Form form = new Form("Edit", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        // end::media-editor[]
    }

    /// Runs a script.
    public static void script() {
        // tag::media-edit-script[]
        EditSession session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc));
        session.runScript("adjust contrast=0.2 vibrance=0.3\n"
                + "add_text text=\"Golden hour\" x=24 y=24 size=36 color=#ffffff shadow\n"
                + "filter name=warm");
        // end::media-edit-script[]
    }

    /// Asks a model for an edit.
    public static void agent() {
        // tag::media-edit-agent[]
        EditSession session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc));
        // A cloud model gets the operations as tools. An on-device model
        // (LlmClient.system() or LlmClient.local(...)) gets the same operations
        // as a one-command-per-line script, picked automatically.
        EditAgent agent = EditAgent.create(LlmClient.anthropic("YOUR_API_KEY"));
        agent.edit(session, "Crop to a square, make it moodier and add the caption 'Friday'")
                .ready(r -> {
                    Log.p(r.getText());                    // the model's summary
                    Log.p(String.valueOf(r.getApplied())); // the operations that ran
                    Log.p(String.valueOf(r.getErrors()));  // the ones that failed
                });
        // Everything the agent did is one undo step: session.getModel().undo()
        // end::media-edit-agent[]
    }

    /// Runs the edit on IMG.LY's CoDesign engine.
    public static void imgly() {
        // tag::media-edit-imgly[]
        EditSession session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc));
        ImglyCoDesign codesign = new ImglyCoDesign("https://design.example.com/mcp", "YOUR_TOKEN");
        codesign.edit(LlmClient.anthropic("YOUR_API_KEY"), "An Instagram post for our summer sale, export a PNG")
                .ready(r -> {
                    // Keep refining on the device, in the same session the local agent uses.
                    codesign.importInto(session);
                });
        // end::media-edit-imgly[]
    }

    /// Lets outside agents drive the editor.
    public static void mcp() {
        // tag::media-edit-mcp[]
        EditSession session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc));
        MCPServer server = new MCPServer();
        for (Tool t : session.toTools()) {
            server.addTool(t);
        }
        // end::media-edit-mcp[]
    }

    /// Builds a short video from two clips and exports it.
    public static void video() {
        // tag::media-edit-video[]
        String home = FileSystemStorage.getInstance().getAppHomePath();
        try {
            EditSession session = new EditSession(new ArtDocument(1280, 720));
            RasterNode first = VideoClips.open(home + "a.mp4", 0);
            session.getModel().add(first);
            RasterNode second = VideoClips.open(home + "b.mp4", VideoClips.getEnd(first));
            session.getModel().add(second);
            session.runScript("trim_clip id=" + first.getId() + " in_ms=500\n"
                    + "add_text text=\"Day one\" x=40 y=600 size=48 color=#ffffff shadow");
            VideoExporter.export(session.getDocument(), new VideoWriterBuilder().path(home + "out.mp4")
                    .width(1280).height(720).frameRate(30));
        } catch (IOException err) {
            Log.e(err);
        }
        // end::media-edit-video[]
    }
}
