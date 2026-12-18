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

import com.codename1.backend.log.Logger;
import com.codename1.backend.mail.Mail;
import com.codename1.backend.mail.MailSender;
import com.codename1.backend.push.CloudPush;
import com.codename1.backend.push.PushNotification;
import com.codename1.backend.push.PushTarget;

import java.util.ArrayList;
import java.util.List;

/// A [SupportNotifier] over email and push.
///
/// A visitor gets a push notification when the conversation came from an app
/// that registered its device, and an email otherwise, when they left an
/// address. Agents get an email at each configured address and a push on each
/// configured device (the agent app's).
public class MailAndPushNotifier implements SupportNotifier {
    private static final Logger LOG = Logger.getLogger(MailAndPushNotifier.class);

    private final MailSender mailer;
    private final CloudPush push;
    private final String teamName;
    private final List<String> agentEmails = new ArrayList<String>();
    private final List<String> agentDevices = new ArrayList<String>();
    private String conversationUrl;
    private String adminUrl;

    /// A notifier.
    ///
    /// #### Parameters
    ///
    /// - `mailer`: sends email, or null for none
    ///
    /// - `push`: sends push notifications, or null for none
    ///
    /// - `teamName`: the name replies come from, such as "Acme Support"
    public MailAndPushNotifier(MailSender mailer, CloudPush push, String teamName) {
        this.mailer = mailer;
        this.push = push;
        this.teamName = teamName == null ? "Support" : teamName;
    }

    /// Adds an address agents are emailed at.
    public MailAndPushNotifier addAgentEmail(String address) {
        agentEmails.add(address);
        return this;
    }

    /// Adds an agent device, by the key the agent app's `Push.getPushKey()`
    /// reported.
    public MailAndPushNotifier addAgentDevice(String deviceKey) {
        synchronized (agentDevices) {
            if (!agentDevices.contains(deviceKey)) {
                agentDevices.add(deviceKey);
            }
        }
        return this;
    }

    /// A URL a visitor's email links to; `{id}` is replaced with the
    /// conversation id. For example `https://example.com/support?c={id}`.
    public MailAndPushNotifier setConversationUrl(String url) {
        conversationUrl = url;
        return this;
    }

    /// The agents' inbox URL their email links to.
    public MailAndPushNotifier setAdminUrl(String url) {
        adminUrl = url;
        return this;
    }

    @Override
    public void notifyVisitor(SupportConversation c, SupportMessage m) {
        String preview = preview(m.getText());
        if (push != null && c.getPushTarget() != null) {
            try {
                push.send(PushNotification.builder().title(teamName).body(preview)
                        .data("supportConversation", c.getId()).build(),
                        PushTarget.fromDeviceKey(c.getPushTarget()));
                return;
            } catch (Exception e) {
                LOG.warn("support push to visitor failed: {}", e.getMessage());
            }
        }
        if (mailer != null && c.getEmail() != null) {
            StringBuilder body = new StringBuilder();
            body.append(m.getAuthorName()).append(" replied:\n\n").append(m.getText()).append("\n");
            if (conversationUrl != null) {
                body.append("\nContinue the conversation: ")
                        .append(conversationUrl.replace("{id}", c.getId())).append("\n");
            }
            try {
                mailer.send(Mail.to(c.getEmail()).subject("New reply from " + teamName)
                        .text(body.toString()).build());
            } catch (Exception e) {
                LOG.warn("support email to visitor failed: {}", e.getMessage());
            }
        }
    }

    @Override
    public void notifyAgents(SupportConversation c, SupportMessage m) {
        String who = c.getVisitorName() != null ? c.getVisitorName()
                : c.getEmail() != null ? c.getEmail() : "A visitor";
        if (push != null) {
            List<PushTarget> targets = new ArrayList<PushTarget>();
            synchronized (agentDevices) {
                for (String key : agentDevices) {
                    try {
                        targets.add(PushTarget.fromDeviceKey(key));
                    } catch (IllegalArgumentException e) {
                        LOG.warn("ignoring agent device key: {}", e.getMessage());
                    }
                }
            }
            if (!targets.isEmpty()) {
                try {
                    push.send(PushNotification.builder().title(who + " is waiting")
                            .body(preview(m.getText())).data("supportConversation", c.getId())
                            .build(), targets);
                } catch (Exception e) {
                    LOG.warn("support push to agents failed: {}", e.getMessage());
                }
            }
        }
        if (mailer != null && !agentEmails.isEmpty()) {
            StringBuilder body = new StringBuilder();
            body.append(who).append(" (").append(c.getChannel()).append(") wrote:\n\n")
                    .append(m.getText()).append("\n");
            if (adminUrl != null) {
                body.append("\nReply: ").append(adminUrl).append("\n");
            }
            try {
                mailer.send(Mail.to(agentEmails.toArray(new String[agentEmails.size()]))
                        .subject("[Support] " + who + " is waiting").text(body.toString())
                        .build());
            } catch (Exception e) {
                LOG.warn("support email to agents failed: {}", e.getMessage());
            }
        }
    }

    static String preview(String text) {
        String t = text.replace('\n', ' ').trim();
        return t.length() > 140 ? t.substring(0, 137) + "..." : t;
    }
}
