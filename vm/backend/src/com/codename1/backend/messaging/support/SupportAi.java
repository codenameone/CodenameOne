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
package com.codename1.backend.messaging.support;

import com.codename1.ai.LlmEndpoint;
import com.codename1.ai.guard.GuardResult;
import com.codename1.ai.guard.PromptGuard;
import com.codename1.messaging.support.SupportPrompt;
import com.codename1.ai.rag.KnowledgeBase;
import com.codename1.ai.rag.ScoredChunk;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The support assistant: an [LlmEndpoint] answering from a [KnowledgeBase],
/// behind a [PromptGuard].
///
/// Every visitor message is checked before the model sees it, every retrieved
/// passage is checked as `RETRIEVED` text and dropped when it carries
/// instructions, everything untrusted is framed, and every reply is checked for
/// a leaked canary or system prompt, foreign links and credentials. The
/// assistant has no tools that change anything: when it cannot help it hands
/// the conversation to a person, which is also what it does when the visitor
/// asks for one.
public final class SupportAi {
    /// What the model writes, alone on a line, to hand over to a person.
    public static final String HANDOFF_TOKEN = SupportPrompt.HANDOFF_TOKEN;

    private final LlmEndpoint model;
    private final String operatorPrompt;
    private PromptGuard guard = PromptGuard.defaults();
    private KnowledgeBase knowledgeBase;
    private List<String> allowedHosts;
    private int maxTokens = 600;
    private int historyMessages = 12;
    private int passages = 4;

    /// An assistant.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model endpoint: a provider, or a model server on your own
    ///   hardware
    ///
    /// - `operatorPrompt`: who the assistant is and what it helps with, for
    ///   example "You are the support assistant for the Acme Notes app."
    public SupportAi(LlmEndpoint model, String operatorPrompt) {
        if (model == null) {
            throw new NullPointerException("model");
        }
        this.model = model;
        this.operatorPrompt = operatorPrompt == null ? "" : operatorPrompt;
    }

    /// The knowledge base answers are grounded in, or null for none.
    public SupportAi setKnowledgeBase(KnowledgeBase kb) {
        knowledgeBase = kb;
        return this;
    }

    /// The knowledge base, or null.
    public KnowledgeBase getKnowledgeBase() {
        return knowledgeBase;
    }

    /// Replaces the default guard.
    public SupportAi setGuard(PromptGuard guard) {
        if (guard == null) {
            throw new NullPointerException("guard");
        }
        this.guard = guard;
        return this;
    }

    /// The guard.
    public PromptGuard getGuard() {
        return guard;
    }

    /// Hosts a reply may link to; links elsewhere are removed. Null allows any
    /// host, which is not recommended.
    public SupportAi setAllowedHosts(List<String> hosts) {
        allowedHosts = hosts;
        return this;
    }

    /// The reply length bound in tokens; 600 by default.
    public SupportAi setMaxTokens(int n) {
        maxTokens = n;
        return this;
    }

    /// How many earlier messages the model sees; 12 by default.
    public SupportAi setHistoryMessages(int n) {
        historyMessages = n;
        return this;
    }

    /// How many knowledge-base passages the model sees; 4 by default.
    public SupportAi setPassages(int n) {
        passages = n;
        return this;
    }

    /// True when the text asks for a person.
    public static boolean asksForHuman(String text) {
        return SupportPrompt.asksForHuman(text);
    }

    /// Answers the newest visitor message.
    ///
    /// #### Parameters
    ///
    /// - `history`: the conversation so far, oldest first, without the new message
    ///
    /// - `visitorText`: the new message
    ///
    /// #### Returns
    ///
    /// the reply, never null
    public Reply answer(List<SupportMessage> history, String visitorText) {
        SupportPrompt prompt = new SupportPrompt(guard, operatorPrompt);
        GuardResult in = prompt.checkQuestion(visitorText);
        if (!in.isAllowed()) {
            // A person cannot be prompt-injected, so text the guard refuses goes
            // to the team rather than ending the conversation; agents see why.
            return new Reply("I'll pass this to a member of the team. They'll reply here.",
                    true, in.describe(), true);
        }
        if (SupportPrompt.asksForHuman(in.getText())) {
            return new Reply("I'll bring in a member of the team. They'll reply here.", true,
                    prompt.getLog(), false);
        }
        int from = Math.max(0, history.size() - historyMessages);
        for (int i = from; i < history.size(); i++) {
            SupportMessage m = history.get(i);
            switch (m.getAuthor()) {
                case VISITOR:
                    prompt.user(m.getText());
                    break;
                case BOT:
                case AGENT:
                    prompt.assistant(m.getText());
                    break;
                default:
                    break;
            }
        }
        if (knowledgeBase != null && passages > 0) {
            for (ScoredChunk hit : knowledgeBase.search(in.getText(), passages)) {
                prompt.passage(hit.getChunk().getId(), hit.getChunk().getTitle(), hit.getChunk().getUrl(),
                        hit.getChunk().getText());
            }
        }
        String raw;
        try {
            raw = model.complete(prompt.build(), maxTokens);
        } catch (IOException e) {
            return new Reply("I can't answer right now, so I've asked a member of the team to"
                    + " reply here.", true, "model error: " + e.getMessage(), false);
        }
        SupportPrompt.Answer out = prompt.read(raw, allowedHosts);
        if (out.isBlocked()) {
            return new Reply("I'm not able to help with that here. A member of the team will"
                    + " follow up.", true, out.getLog(), true);
        }
        String text = out.getText();
        if (text.length() == 0) {
            text = out.isHandoff() ? "Let me bring in a member of the team." : "Could you tell me a bit more?";
        }
        return new Reply(text, out.isHandoff(), out.getLog(), false);
    }

    /// The assistant's answer to one message.
    public static final class Reply {
        private final String text;
        private final boolean handoff;
        private final String guardLog;
        private final boolean blocked;

        Reply(String text, boolean handoff, String guardLog, boolean blocked) {
            this.text = text;
            this.handoff = handoff;
            this.guardLog = guardLog;
            this.blocked = blocked;
        }

        /// What to show the visitor.
        public String getText() {
            return text;
        }

        /// True when the conversation should go to a person.
        public boolean isHandoff() {
            return handoff;
        }

        /// What the guard reported, for agents; null when nothing.
        public String getGuardLog() {
            return guardLog;
        }

        /// True when the guard blocked the input or the reply.
        public boolean isBlocked() {
            return blocked;
        }
    }
}
