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
import com.codename1.backend.Config;
import com.codename1.backend.DataSource;
import com.codename1.ai.LlmEndpoint;
import com.codename1.backend.WebRpcTransport;
import com.codename1.ai.guard.GuardResult;
import com.codename1.ai.guard.GuardRules;
import com.codename1.ai.guard.GuardSource;
import com.codename1.ai.guard.PromptGuard;
import com.codename1.ai.rag.InMemoryVectorStore;
import com.codename1.ai.rag.KnowledgeBase;
import com.codename1.backend.mail.MailSender;
import com.codename1.backend.push.CloudPush;
import com.codename1.backend.messaging.support.InMemorySupportStore;
import com.codename1.backend.messaging.support.MailAndPushNotifier;
import com.codename1.backend.messaging.support.SqlSupportStore;
import com.codename1.backend.messaging.support.SupportAgents;
import com.codename1.backend.messaging.support.SupportAi;
import com.codename1.backend.messaging.support.SupportCampaign;
import com.codename1.backend.messaging.support.SupportHours;
import com.codename1.backend.messaging.support.SupportIdentity;
import com.codename1.backend.messaging.support.SupportListener;
import com.codename1.backend.messaging.support.SupportProactive;
import com.codename1.backend.messaging.support.SupportHandler;
import com.codename1.backend.messaging.support.SupportService;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Map;

/// A support desk with an assistant, a knowledge base, mail and push.
public final class SupportServer {
    private SupportServer() {
    }

    /// Starts the desk.
    public static void main(String[] args) throws Exception {
        // tag::support-server[]
        LlmEndpoint model = new LlmEndpoint(new WebRpcTransport()
                .header("Authorization", "Bearer " + System.getenv("OPENAI_API_KEY")),
                LlmEndpoint.OPENAI_URL, "gpt-6-luna");
        KnowledgeBase kb = new KnowledgeBase(new InMemoryVectorStore(), model,
                "text-embedding-3-small");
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

    /// The guard with a model judging what the phrase lists miss.
    static PromptGuard withClassifier() {
        // tag::support-guard-classifier[]
        LlmEndpoint judge = new LlmEndpoint(new WebRpcTransport()
                .header("Authorization", "Bearer " + System.getenv("OPENAI_API_KEY")),
                LlmEndpoint.OPENAI_URL, "gpt-6-luna");
        PromptGuard guard = PromptGuard.defaults()
                .addRule(GuardRules.classifier(judge));
        // end::support-guard-classifier[]
        return guard;
    }

    /// A local model instead of a provider.
    static LlmEndpoint local() {
        // tag::support-local-model[]
        LlmEndpoint local = new LlmEndpoint(new WebRpcTransport(),
                LlmEndpoint.OLLAMA_URL, "qwen2.5:3b");
        // end::support-local-model[]
        return local;
    }

    /// Signed-in visitors, the conversations kept in the database, and the
    /// key that signs the widget's tokens and the unsubscribe links.
    static SupportHandler production(Config config, byte[] tokenKey) throws Exception {
        // tag::support-production[]
        SupportService desk = new SupportService(new SqlSupportStore(DataSource.fromConfig(config)));
        SupportHandler support = new SupportHandler(desk, "/support")
                .setIdentity(SupportIdentity.securityContext())
                .setLoginUrl("https://www.example.com/login?next={return}")
                .setTokenSecret(tokenKey)
                .setPublicUrl("https://api.example.com/support")
                .setFrameAncestors("https://www.example.com");
        // end::support-production[]
        return support;
    }

    /// Agents from the app's own accounts, and a listener for the desk's events.
    static void agentsAndEvents(SupportHandler support, SupportService desk, Crm crm) {
        // tag::support-agents[]
        support.setAgents(SupportAgents.securityContext("ROLE_SUPPORT", "ROLE_SUPPORT_ADMIN"));
        // end::support-agents[]
        // tag::support-listener[]
        desk.addListener((event, c, detail) -> {
            if (event == SupportListener.Event.RATED) {
                crm.recordRating(c.getEmail(), c.getRating(), c.getRatingComment());
            }
        });
        // end::support-listener[]
    }

    /// Stands in for the app's own CRM client.
    interface Crm {
        void recordRating(String email, int stars, String comment);
    }

    /// Office hours, quiet mode, proactive messages, campaigns and numbers.
    static void team(SupportService desk) {
        // tag::support-hours[]
        desk.setHours(new SupportHours("America/New_York")
                .weekdays(9 * 60, 17 * 60)
                .day(Calendar.SATURDAY, 10 * 60, 14 * 60));
        desk.setQuietMode(true); // away now, whatever the hours say
        // end::support-hours[]
        // tag::support-proactive[]
        desk.addProactive(new SupportProactive("pricing", "Questions about plans? We're here.")
                .page("/pricing")
                .afterSeconds(20));
        desk.addProactive(new SupportProactive("sync-help", "Trouble syncing? Ask us.")
                .form("Sync"));
        // end::support-proactive[]
        // tag::support-campaign[]
        SupportCampaign.Result sent = desk.sendCampaign(
                new SupportCampaign("Sync is now twice as fast. Update to 3.2 to get it.")
                        .channel("app")
                        .activeWithinDays(90)
                        .email("Faster sync in Acme Notes 3.2"));
        System.out.println(sent.getChats() + " conversations, " + sent.getEmails() + " emails");
        // end::support-campaign[]
        // tag::support-metrics[]
        Map<String, Object> month = desk.metrics(30);
        System.out.println("median first answer: " + month.get("firstResponseMedianMs") + "ms, CSAT "
                + month.get("csat") + "%");
        // end::support-metrics[]
    }
}
