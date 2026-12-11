/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.developerguide.backend.support;

import com.codename1.backend.Backend;
import com.codename1.backend.ai.OpenAiCompatibleModel;
import com.codename1.backend.ai.guard.GuardResult;
import com.codename1.backend.ai.guard.GuardSource;
import com.codename1.backend.ai.guard.PromptGuard;
import com.codename1.backend.ai.rag.InMemoryVectorStore;
import com.codename1.backend.ai.rag.KnowledgeBase;
import com.codename1.backend.mail.MailSender;
import com.codename1.backend.push.CloudPush;
import com.codename1.backend.support.InMemorySupportStore;
import com.codename1.backend.support.MailAndPushNotifier;
import com.codename1.backend.support.SupportAi;
import com.codename1.backend.support.SupportHandler;
import com.codename1.backend.support.SupportService;

import java.util.Arrays;

/// A support desk with an assistant, a knowledge base, mail and push.
public final class SupportServer {
    private SupportServer() {
    }

    /// Starts the desk.
    public static void main(String[] args) throws Exception {
        // tag::support-server[]
        OpenAiCompatibleModel model = OpenAiCompatibleModel.openai(
                System.getenv("OPENAI_API_KEY"), "gpt-4o-mini");
        KnowledgeBase kb = new KnowledgeBase(new InMemoryVectorStore(), model);
        kb.addDocument("sync", "Syncing notes",
                "Notes sync each time the app opens. Pull down on the list to sync now.",
                "https://help.example.com/sync");

        SupportService desk = new SupportService(new InMemorySupportStore())
                .setAssistant(new SupportAi(model,
                        "You are the support assistant for the Acme Notes app.")
                        .setKnowledgeBase(kb)
                        .setAllowedHosts(Arrays.asList("help.example.com")))
                .setMailer(MailSender.current())
                .setTranscriptFrom("support@example.com")
                .setNotifier(new MailAndPushNotifier(MailSender.current(),
                        new CloudPush(System.getenv("CN1_APP_ID"), System.getenv("CN1_PUSH_KEY")),
                        "Acme support")
                        .addAgentEmail("team@example.com"));

        Backend.builder()
                .handler(new SupportHandler(desk, "/support")
                        .addAgent(System.getenv("SUPPORT_AGENT_TOKEN"), "Dana")
                        .setFrameAncestors("https://www.example.com"))
                .start();
        // end::support-server[]
    }

    /// The guard on its own, around any model call.
    static String guarded(String userText) {
        // tag::support-guard[]
        PromptGuard guard = PromptGuard.defaults();
        GuardResult in = guard.check(userText, GuardSource.USER);
        if (!in.isAllowed()) {
            return "refused: " + in.describe();
        }
        String boundary = guard.newBoundary();
        String prompt = PromptGuard.framingInstructions(boundary) + "\n\n"
                + guard.frame(in.getText(), GuardSource.USER, boundary);
        // end::support-guard[]
        return prompt;
    }

    /// A local model instead of a provider.
    static OpenAiCompatibleModel local() {
        // tag::support-local-model[]
        OpenAiCompatibleModel local = new OpenAiCompatibleModel(
                OpenAiCompatibleModel.OLLAMA_URL, null, "qwen2.5:3b");
        // end::support-local-model[]
        return local;
    }
}
