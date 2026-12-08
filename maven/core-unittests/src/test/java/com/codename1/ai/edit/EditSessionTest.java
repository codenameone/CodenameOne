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
package com.codename1.ai.edit;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.EmbeddingRequest;
import com.codename1.ai.EmbeddingResponse;
import com.codename1.ai.LlmClient;
import com.codename1.ai.Role;
import com.codename1.ai.StreamingListener;
import com.codename1.ai.ToolCall;
import com.codename1.art.AdjustmentNode;
import com.codename1.art.ArtDocument;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtRenderer;
import com.codename1.art.NativeFormat;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.art.TextNode;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Agentic editing: scripts, operations, undo and both agent modes.
class EditSessionTest {

    private static EditSession photo(int w, int h, int color) {
        ArtDocument doc = new ArtDocument(w, h);
        int[] px = new int[w * h];
        Arrays.fill(px, color);
        RasterNode n = new RasterNode(new Raster(0, 0, w, h, px));
        n.setName("photo");
        doc.getRoot().add(n);
        return new EditSession(doc);
    }

    private static String photoId(EditSession s) {
        return s.getDocument().getRoot().getChildren().get(0).getId();
    }

    private static <T> T get(AsyncResource<T> r) {
        assertTrue(r.isDone(), "operation did not settle");
        return r.get();
    }

    @Test
    void scriptParsesQuotesJsonFencesAndComments() {
        List<EditScript.Command> c = EditScript.parse("```\n# a comment\nadd_text text=\"Hello \\\"you\\\"\" x=4 bold\n"
                + "add_effect id=3 kind=dropShadow params={\"radius\": 8, \"color\": \"#80000000\"}\n```");
        assertEquals(2, c.size());
        assertEquals("add_text", c.get(0).getName());
        assertEquals("Hello \"you\"", c.get(0).getArguments().getString("text", null));
        assertEquals(4, c.get(0).getArguments().getNumber("x", 0), 0);
        assertTrue(c.get(0).getArguments().getBoolean("bold", false));
        assertEquals(8, ((Number) c.get(1).getArguments().getMap("params").get("radius")).intValue());
        String line = EditScript.format("add_text", c.get(0).getArguments().asMap());
        assertEquals("Hello \"you\"", EditScript.parse(line).get(0).getArguments().getString("text", null));
    }

    @Test
    void cropRendersTheRegionAndUndoRestoresTheSize() {
        EditSession s = photo(40, 20, 0xff0000ff);
        EditResult r = get(s.runScript("add_shape x=10 y=0 width=10 height=20 color=#ff00ff00\n"
                + "crop x=10 y=0 width=10 height=20"));
        assertTrue(r.getErrors().isEmpty(), r.getErrors().toString());
        assertEquals(10, s.getDocument().getWidth(), 0);
        Raster out = ArtRenderer.render(s.getDocument(), 1);
        assertEquals(10, out.getWidth());
        assertEquals(0xff00ff00, out.get(out.getX() + 5, out.getY() + 10));
        assertTrue(s.getModel().undo());
        assertEquals(40, s.getDocument().getWidth(), 0);
        assertEquals(1, s.getDocument().getRoot().getChildren().size(), "a script is one undo step");
    }

    @Test
    void canvasFilterIsAnAdjustmentLayerAndReplacesTheLastFilter() {
        EditSession s = photo(8, 8, 0xffff0000);
        get(s.runScript("filter name=sepia"));
        get(s.runScript("filter name=mono"));
        int adjustments = 0;
        for (ArtNode n : s.getDocument().getRoot().getChildren()) {
            if (n instanceof AdjustmentNode) {
                adjustments++;
            }
        }
        assertEquals(1, adjustments, "mono is one effect and sepia's two were replaced");
        int p = ArtRenderer.render(s.getDocument(), 1).getPixels()[0];
        assertEquals((p >> 16) & 0xff, p & 0xff, "mono makes red gray");
    }

    @Test
    void adjustSettingsAreIndependentAndReplaceThemselves() {
        EditSession s = photo(8, 8, 0xff808080);
        get(s.runScript("adjust brightness=0.2\nadjust contrast=0.3\nadjust brightness=0.4"));
        int n = 0;
        for (ArtNode a : s.getDocument().getRoot().getChildren()) {
            if (a instanceof AdjustmentNode) {
                n++;
            }
        }
        assertEquals(2, n, "brightness replaced, contrast kept");
    }

    @Test
    void failingLinesAreReportedAndTheRestStillRun() {
        EditSession s = photo(8, 8, 0xff808080);
        EditResult r = get(s.runScript("set_opacity id=nope opacity=0.5\nadjust id=" + photoId(s)
                + " brightness=0.3\nwiggle"));
        assertEquals(2, r.getErrors().size());
        assertEquals(1, r.getApplied().size());
        assertFalse(s.getDocument().getRoot().getChildren().get(0).getEffects().isEmpty());
    }

    @Test
    void textAndClipTimingSurviveNativeFormat() throws Exception {
        EditSession s = photo(8, 8, 0xff000000);
        ArtNode clip = s.getDocument().getRoot().getChildren().get(0);
        clip.setAttribute(VideoClips.SOURCE, "/tmp/a.mp4");
        VideoClips.setRange(clip, 0, 4000);
        get(s.runScript("add_text text=Hi x=1 y=1 size=4 color=#ffffff\nsplit_clip id=" + clip.getId()
                + " at_ms=1000\ntrim_clip id=" + clip.getId() + " in_ms=200"));
        assertEquals(4000, VideoClips.duration(s.getDocument()));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        NativeFormat.write(s.getDocument(), bo);
        ArtDocument back = NativeFormat.read(new ByteArrayInputStream(bo.toByteArray()));
        assertEquals(2, VideoClips.clips(back).size());
        assertEquals(VideoClips.duration(s.getDocument()), VideoClips.duration(back));
        assertEquals(800, VideoClips.getEnd(VideoClips.clips(back).get(0)));
        assertTrue(s.describe().contains("text=\"Hi\""));
    }

    @Test
    void mixClipResamplesAndPlacesAudio() {
        float[] mix = new float[10 * 2];
        float[] src = {1f, 1f, 1f, 1f, 1f};
        VideoExporter.mixClip(mix, 10, 2, src, 5, 1, 0, 1000, 500, 0.5f);
        assertEquals(0f, mix[0], 0);
        assertEquals(0.5f, mix[5 * 2], 0.001);
        assertEquals(0.5f, mix[5 * 2 + 1], 0.001);
    }

    // ---- agent ----

    /// Answers scripted responses and records what it was sent.
    private static final class FakeClient extends LlmClient {
        final LinkedList<ChatResponse> replies = new LinkedList<ChatResponse>();
        final List<ChatRequest> seen = new ArrayList<ChatRequest>();

        FakeClient() {
            super("http://localhost");
        }

        @Override
        public AsyncResource<ChatResponse> chat(ChatRequest req) {
            seen.add(req);
            AsyncResource<ChatResponse> r = new AsyncResource<ChatResponse>();
            r.complete(replies.removeFirst());
            return r;
        }

        @Override
        public AsyncResource<ChatResponse> chatStream(ChatRequest req, StreamingListener listener) {
            return chat(req);
        }

        @Override
        public AsyncResource<EmbeddingResponse> embed(EmbeddingRequest req) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getProvider() {
            return "fake";
        }
    }

    private static ChatResponse text(String t) {
        return new ChatResponse(ChatMessage.assistant(t), null, "stop", null, null);
    }

    @Test
    void toolModeRunsCallsFeedsResultsBackAndIsOneUndoStep() {
        EditSession s = photo(8, 8, 0xff808080);
        String id = photoId(s);
        FakeClient c = new FakeClient();
        c.replies.add(new ChatResponse(null, Arrays.asList(
                new ToolCall("1", "adjust", "{\"id\":\"" + id + "\",\"saturation\":-1}"),
                new ToolCall("2", "add_text", "{\"text\":\"Hi\",\"size\":3}"),
                new ToolCall("3", "set_opacity", "{\"id\":\"missing\",\"opacity\":0.2}")), "tool_calls", null, null));
        c.replies.add(text("Desaturated it and added a caption."));
        EditResult r = get(EditAgent.create(c).setMode(EditAgent.MODE_TOOLS).edit(s, "make it gray, caption Hi"));
        assertEquals("Desaturated it and added a caption.", r.getText());
        assertEquals(2, r.getApplied().size());
        assertEquals(1, r.getErrors().size());
        ChatRequest second = c.seen.get(1);
        int toolMessages = 0;
        for (ChatMessage m : second.getMessages()) {
            if (m.getRole() == Role.TOOL) {
                toolMessages++;
            }
        }
        assertEquals(3, toolMessages);
        assertEquals(EditOperations.standard().size(), c.seen.get(0).getTools().size());
        assertTrue(s.getModel().undo());
        assertFalse(s.getModel().canUndo(), "the whole turn undoes at once");
        assertEquals(1, s.getDocument().getRoot().getChildren().size());
    }

    @Test
    void scriptModeParsesTheReplyAndRetriesFailures() {
        EditSession s = photo(8, 8, 0xff808080);
        FakeClient c = new FakeClient();
        c.replies.add(text("add_text text=\"Sale\" size=3 color=#ff0000\ncrop x=0 y=0 width=0 height=4"));
        c.replies.add(text("crop x=0 y=0 width=4 height=4"));
        EditResult r = get(EditAgent.create(c).setMode(EditAgent.MODE_SCRIPT).edit(s, "square crop, add Sale"));
        assertTrue(r.getErrors().isEmpty(), r.getErrors().toString());
        assertEquals(2, r.getApplied().size());
        assertEquals(4, s.getDocument().getWidth(), 0);
        assertTrue(c.seen.get(0).getTools() == null || c.seen.get(0).getTools().isEmpty());
        assertTrue(c.seen.get(0).getMessages().get(0).getText().contains("crop [x=<number>] [y=<number>] width=<number>"));
        boolean hasText = false;
        for (ArtNode n : s.getDocument().getRoot().getChildren()) {
            hasText |= n instanceof TextNode;
        }
        assertTrue(hasText);
        assertNotNull(c.seen.get(1).getMessages().get(2).getText());
    }

    @Test
    void autoModeUsesScriptsForOnDeviceModels() {
        assertFalse(EditAgent.create(LlmClient.system()).usesTools());
        assertTrue(EditAgent.create(new FakeClient()).usesTools());
    }

    @Test
    void coordinatesStayInCanvasUnitsAfterCanvasOperations() {
        EditSession s = photo(40, 20, 0xff0000ff);
        EditResult r = get(s.runScript("crop x=10 y=5 width=20 height=10\nadd_text text=Hi x=2 y=3"));
        assertTrue(r.getErrors().isEmpty(), r.getErrors().toString());
        String list = s.describe();
        assertTrue(list.contains("x=-10 y=-5"), list);
        TextNode t = (TextNode) s.getDocument().getRoot().getChildren().get(1);
        EditSession plain = photo(20, 10, 0xff0000ff);
        get(plain.runScript("add_text text=Hi x=2 y=3"));
        double[] want = plain.getDocument().getRoot().getChildren().get(1).getBounds();
        double[] b = t.getBounds();
        assertEquals(want[0], b[0], 0.001);
        assertEquals(want[1], b[1], 0.001);
        assertTrue(s.getDocument().getRoot().getTransform().isIdentity(), "the root keeps no transform");
    }

    @Test
    void undoInsideARequestIsRefusedAndTheRequestStaysOneStep() {
        EditSession s = photo(8, 8, 0xff808080);
        EditResult r = get(s.runScript("adjust id=" + photoId(s) + " brightness=0.3\nadd_text text=x\nundo"));
        assertEquals(1, r.getErrors().size(), r.getErrors().toString());
        assertEquals(2, s.getDocument().getRoot().getChildren().size());
        assertTrue(s.getModel().undo());
        assertEquals(1, s.getDocument().getRoot().getChildren().size());
        assertTrue(s.getDocument().getRoot().getChildren().get(0).getEffects().isEmpty());
    }

    @Test
    void percentagesAreOnlyFractions() {
        EditSession s = photo(8, 8, 0xff808080);
        EditResult r = get(s.runScript("crop width=50% height=50%\nset_opacity id=" + photoId(s) + " opacity=50%"));
        assertEquals(1, r.getErrors().size(), r.getErrors().toString());
        assertEquals(8, s.getDocument().getWidth(), 0);
        assertEquals(0.5f, s.getDocument().getRoot().getChildren().get(0).getOpacity(), 0.001f);
    }

    @Test
    void formattedLinesRoundTripControlCharacters() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("text", "Line1\nLine2\tend");
        String line = EditScript.format("add_text", m);
        assertFalse(line.indexOf('\n') >= 0 || line.indexOf('\t') >= 0, line);
        List<EditScript.Command> c = EditScript.parse(line);
        assertEquals(1, c.size());
        assertEquals("Line1\nLine2\tend", c.get(0).getArguments().getString("text", null));
    }

    @Test
    void aHiddenClipStaysHiddenWhenFramesAreShown() throws Exception {
        EditSession s = photo(8, 8, 0xff808080);
        RasterNode clip = (RasterNode) s.getDocument().getRoot().getChildren().get(0);
        clip.setAttribute(VideoClips.SOURCE, "missing.mp4");
        clip.setAttribute(VideoClips.OUT, "0");
        get(s.runScript("set_visible id=" + clip.getId() + " visible=false"));
        assertTrue(VideoClips.isHidden(clip));
        assertTrue(s.describe().contains("hidden"));
        VideoExporter.seek(s.getDocument(), 0);
        assertFalse(clip.isVisible());
    }

    @Test
    void chunkedMixMatchesOneBuffer() {
        int rate = 44100;
        float[] src = new float[rate * 2];
        for (int i = 0; i < src.length; i++) {
            src[i] = (i % 97) / 97f;
        }
        float[] whole = new float[rate * 2];
        VideoExporter.mixClip(whole, rate, 1, src, rate, 1, 0, 1900, 1, 1f, 0);
        int chunk = 4410;
        for (int first = 0; first < whole.length; first += chunk) {
            float[] part = new float[chunk];
            VideoExporter.mixClip(part, rate, 1, src, rate, 1, 0, 1900, 1, 1f, first);
            for (int k = 0; k < chunk; k++) {
                assertEquals(whole[first + k], part[k], 0f, "frame " + (first + k));
            }
        }
    }

    @Test
    void formatQuotesValuesParseWouldReadAsJson() {
        for (String v : new String[] {"[draft]", "'hi'", "{x", "a\"b"}) {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("text", v);
            m.put("x", "4");
            EditScript.Command c = EditScript.parse(EditScript.format("add_text", m)).get(0);
            assertEquals(v, c.getArguments().getString("text", null));
            assertEquals(4, c.getArguments().getNumber("x", 0), 0);
        }
    }

    @Test
    void newLayersGoOnTheCanvasNotIntoTheSelectedGroup() {
        EditSession s = photo(8, 8, 0xff808080);
        com.codename1.art.GroupNode g = new com.codename1.art.GroupNode();
        s.getModel().add(g);
        s.getModel().select(g, false);
        get(s.runScript("add_text text=Hi x=1 y=2"));
        assertEquals(3, s.getDocument().getRoot().getChildren().size());
        assertTrue(g.getChildren().isEmpty());
    }

    @Test
    void hiddenClipsDoNotExtendTheTimeline() {
        EditSession s = photo(8, 8, 0xff808080);
        RasterNode clip = (RasterNode) s.getDocument().getRoot().getChildren().get(0);
        clip.setAttribute(VideoClips.SOURCE, "missing.mp4");
        clip.setAttribute(VideoClips.OUT, "3000");
        assertEquals(3000, VideoClips.duration(s.getDocument()));
        VideoClips.setHidden(clip, true);
        assertEquals(0, VideoClips.duration(s.getDocument()));
    }
}
