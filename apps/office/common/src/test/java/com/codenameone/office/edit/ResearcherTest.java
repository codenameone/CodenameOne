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
package com.codenameone.office.edit;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.EmbeddingRequest;
import com.codename1.ai.EmbeddingResponse;
import com.codename1.ai.LlmClient;
import com.codename1.ai.StreamingListener;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.AsyncResource;
import com.codename1.wordprocessing.Note;
import com.codename1.wordprocessing.Paragraph;
import com.codenameone.office.ai.AiSettings;
import com.codenameone.office.commands.Ask;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Researcher with a fake model: the summary is typed at the caret and the source lands
/// in a footnote; a failing model and an empty answer each say so.
@CodenameOneTest
public class ResearcherTest {
    @AfterEach
    public void reset() {
        AiSettings.setClientOverride(null);
        Ask.setAnswers(null);
    }

    /// Answers every chat with a fixed text, or fails with an error.
    static final class FakeLlm extends LlmClient {
        final String answer;
        final RuntimeException failure;
        final List<ChatRequest> asked = new ArrayList<ChatRequest>();

        FakeLlm(String answer, RuntimeException failure) {
            super("fake");
            this.answer = answer;
            this.failure = failure;
        }

        @Override
        public AsyncResource<ChatResponse> chat(ChatRequest req) {
            asked.add(req);
            AsyncResource<ChatResponse> r = new AsyncResource<ChatResponse>();
            if (failure != null) {
                r.error(failure);
            } else {
                r.complete(new ChatResponse(ChatMessage.assistant(answer), null, "stop", null, "fake"));
            }
            return r;
        }

        @Override
        public AsyncResource<ChatResponse> chatStream(ChatRequest req, StreamingListener listener) {
            return chat(req);
        }

        @Override
        public AsyncResource<EmbeddingResponse> embed(EmbeddingRequest req) {
            return new AsyncResource<EmbeddingResponse>();
        }

        @Override
        public String getProvider() {
            return "fake";
        }
    }

    private static List<String> told() {
        final List<String> told = new ArrayList<String>();
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return 0;
            }

            @Override
            public void told(String title, String text) {
                told.add(text);
            }
        });
        return told;
    }

    private static Note note(Paragraph p) {
        for (int i = 0; i < p.text.length(); i++) {
            if (p.text.objectAt(i) instanceof Note) {
                return (Note) p.text.objectAt(i);
            }
        }
        return null;
    }

    @Test
    public void summaryAtTheCaretAndSourceInAFootnote() throws Throwable {
        final FakeLlm llm = new FakeLlm("Tides follow the moon.\nSource: Tide Tables, https://example.org/tides", null);
        AiSettings.setClientOverride(llm);
        final DocCommandsTest.Doc[] d = new DocCommandsTest.Doc[1];
        DocCommandsTest.onEdt(() -> {
            d[0] = new DocCommandsTest.Doc();
            assertNull(d[0].run("references.researcher", "tides"));
            assertEquals(1, llm.asked.size());
        });
        DocCommandsTest.onEdt(() -> {
            Paragraph p = (Paragraph) d[0].view.getModel().getBlock(0);
            assertTrue(p.text.plainText().startsWith("Tides follow the moon."), p.text.plainText());
            Note n = note(p);
            assertTrue(n != null, "the source is a footnote");
            assertEquals(Note.FOOTNOTE, n.kind);
            assertEquals("Tide Tables, https://example.org/tides",
                    ((Paragraph) n.blocks.get(0)).text.plainText());
        });
    }

    @Test
    public void modelErrorGivesAMessage() throws Throwable {
        AiSettings.setClientOverride(new FakeLlm(null, new RuntimeException()));
        final List<String> told = told();
        DocCommandsTest.onEdt(() -> new DocCommandsTest.Doc().run("references.researcher", "tides"));
        DocCommandsTest.onEdt(() -> {
            assertEquals(1, told.size(), told.toString());
            assertTrue(told.get(0).startsWith("The model failed: "), told.get(0));
        });
    }

    @Test
    public void emptyAnswerGivesAMessage() throws Throwable {
        AiSettings.setClientOverride(new FakeLlm("  \nSource: somewhere", null));
        final List<String> told = told();
        final DocCommandsTest.Doc[] d = new DocCommandsTest.Doc[1];
        DocCommandsTest.onEdt(() -> {
            d[0] = new DocCommandsTest.Doc();
            d[0].run("references.researcher", "tides");
        });
        DocCommandsTest.onEdt(() -> {
            assertEquals(1, told.size(), told.toString());
            assertTrue(told.get(0).contains("found nothing"), told.get(0));
            Paragraph p = (Paragraph) d[0].view.getModel().getBlock(0);
            assertNull(note(p), "nothing was inserted");
        });
    }
}
