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
package com.codenameone.office.server.workflow;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.Base64;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Web;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.mail.Mail;
import com.codename1.backend.mail.MailSender;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.SubmissionDto;
import com.codenameone.office.api.SubmitDto;
import com.codenameone.office.api.SubmitTargetDto;
import com.codenameone.office.api.WorkflowApiServer;
import com.codenameone.office.api.WorkflowDefinitionDto;
import com.codenameone.office.api.WorkflowDto;
import com.codenameone.office.api.WorkflowEventDto;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Privacy;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// The REST face of [Workflows] and of the submission targets administrators keep.
@Component
public class WorkflowEndpoint implements WorkflowApiServer {
    private final Workflows workflows;
    private final SubmitTargetRepository targets;
    private final LtiSubmissions lti;
    private final Privacy privacy;
    private final Submissions submissions;
    private final Documents documents;

    public WorkflowEndpoint(Workflows workflows, SubmitTargetRepository targets, LtiSubmissions lti,
            Privacy privacy, Submissions submissions, Documents documents) {
        this.documents = documents;
        this.privacy = privacy;
        this.submissions = submissions;
        this.workflows = workflows;
        this.targets = targets;
        this.lti = lti;
    }

    @Override
    public List<WorkflowDefinitionDto> definitions() throws Exception {
        return workflows.definitions();
    }

    @Override
    public WorkflowDefinitionDto define(WorkflowDefinitionDto definition) throws Exception {
        admin();
        return workflows.define(Caller.name(), definition);
    }

    @Override
    public WorkflowDto start(StartWorkflowDto start) throws Exception {
        documents.mayReference(Caller.name(), start.documentId());
        return workflows.start(Caller.name(), start);
    }

    @Override
    public WorkflowDto decide(String id, DecisionDto decision) throws Exception {
        return workflows.decide(Caller.name(), Caller::hasRole, id, decision);
    }

    @Override
    public List<WorkflowDto> pending() throws Exception {
        return workflows.pending(Caller.name(), Caller::hasRole);
    }

    @Override
    public List<WorkflowEventDto> history(String id) throws Exception {
        return workflows.history(Caller.name(), Caller::hasRole, id);
    }

    @Override
    public List<SubmitTargetDto> targets() throws Exception {
        boolean admin = Caller.hasRole(Accounts.ADMIN);
        List<SubmitTargetDto> out = new ArrayList<>();
        for (SubmitTarget t : targets.findAll()) {
            out.add(new SubmitTargetDto(t.getId(), t.getKind(), t.getName(), admin ? t.getUrl() : "",
                    "", admin ? t.getIssuer() : "", admin ? t.getClientId() : "", admin ? t.getJwksUri() : ""));
        }
        return out;
    }

    @Override
    public SubmitTargetDto saveTarget(SubmitTargetDto in) throws Exception {
        admin();
        String kind = in.kind() == null ? "" : in.kind();
        if (!"webhook".equals(kind) && !"email".equals(kind) && !"lti".equals(kind)) {
            throw new ResponseStatusException(400, "A target is a webhook, email or lti");
        }
        if ("webhook".equals(kind) && !in.url().startsWith("https://")) {
            throw new ResponseStatusException(400, "A webhook URL must be https");
        }
        if ("email".equals(kind) && !Mail.isAddress(in.url())) {
            throw new ResponseStatusException(400, "Not an address");
        }
        SubmitTarget t = in.id() == null || in.id().isEmpty() ? null : targets.findById(in.id());
        boolean fresh = t == null;
        if (fresh) {
            t = new SubmitTarget();
            t.setId(Ids.next());
        }
        t.setKind(kind);
        t.setName(in.name() == null ? kind : in.name());
        t.setUrl(in.url() == null ? "" : in.url());
        if (in.secret() != null && !in.secret().isEmpty()) {
            t.setSecret(in.secret());
        }
        t.setIssuer(in.issuer() == null ? "" : in.issuer());
        t.setClientId(in.clientId() == null ? "" : in.clientId());
        t.setJwksUri(in.jwksUri() == null ? "" : in.jwksUri());
        if (fresh) {
            targets.insert(t);
        } else {
            targets.save(t);
        }
        return new SubmitTargetDto(t.getId(), t.getKind(), t.getName(), t.getUrl(), "", t.getIssuer(),
                t.getClientId(), t.getJwksUri());
    }

    @Override
    public WorkflowEventDto submit(SubmitDto in) throws Exception {
        SubmitTarget t = targets.findById(in.targetId());
        if (t == null) {
            throw new ResponseStatusException(404, "No such target");
        }
        // before the label check, whose refusal would say what a stranger's document is
        documents.mayReference(Caller.name(), in.documentId());
        byte[] file = Base64.decode(in.data());
        String name = in.fileName() == null ? "document" : in.fileName();
        String type = in.contentType() == null ? "application/octet-stream" : in.contentType();
        // label (Restricted never leaves) and DLP, over the source document and over the
        // file itself, before any kind of target sees a byte -- LTI included
        privacy.checkSubmit(Caller.name(), in.documentId(), file);
        String receipt;
        String returnPage = "";
        // recorded before delivery, so a failed delivery is on the record too
        List<String> recorded = submissions.record(Caller.name(), t.getName(), in.documentId(), name, file,
                "sending");
        try {
            receipt = deliver(t, in, name, type, file);
        } catch (IOException | RuntimeException e) {
            submissions.settle(recorded, "failed");
            throw e;
        }
        int bar = receipt.indexOf('\n');
        if (bar >= 0) {
            returnPage = receipt.substring(bar + 1);
            receipt = receipt.substring(0, bar);
        }
        submissions.settle(recorded, receipt);
        return new WorkflowEventDto(Instant.now().toString(), Caller.name(), "submit", 0, receipt, "", returnPage);
    }

    @Override
    public List<SubmissionDto> submissions() throws Exception {
        return submissions.visible(Caller.name());
    }

    @Override
    public List<SubmissionDto> groupSubmissions(String id) throws Exception {
        return submissions.ofGroup(Caller.name(), Caller.hasRole(Accounts.ADMIN), id);
    }

    // the receipt, and for an LTI deep link the return page after a newline
    private String deliver(SubmitTarget t, SubmitDto in, String name, String type, byte[] file)
            throws IOException {
        String receipt;
        String returnPage = "";
        if ("email".equals(t.getKind())) {
            MailSender.current().send(Mail.to(t.getUrl()).subject("Submission: " + name)
                    .text(Caller.name() + " submitted " + name + ".").attach(name, type, file).build());
            receipt = "mailed";
        } else if ("lti".equals(t.getKind())) {
            // an AGS score for the user's recorded launch, or for a deep-linking launch the
            // file as a signed link in the response the client opens; never a webhook post
            LtiSubmissions.Result r = lti.submit(Caller.name(), t, name, type, file, in.documentId());
            receipt = r.getReceipt();
            returnPage = r.getReturnPage();
        } else {
            receipt = post(t, name, type, file, in.documentId());
        }
        return returnPage.isEmpty() ? receipt : receipt + "\n" + returnPage;
    }

    /// Webhook: the file is the body, the
    /// metadata travels in headers, and the HMAC signature covers the body.
    private static String post(SubmitTarget t, String name, String type, byte[] file, String documentId)
            throws IOException {
        List<String> headers = new ArrayList<>();
        headers.add("Content-Type: " + type);
        headers.add("X-Office-File-Name: " + safe(name));
        headers.add("X-Office-Document: " + safe(documentId));
        headers.add("X-Office-Submitter: " + safe(Caller.name()));
        if (!t.getSecret().isEmpty()) {
            headers.add(WebhookSigner.HEADER + ": " + WebhookSigner.sign(t.getSecret().getBytes("UTF-8"),
                    System.currentTimeMillis() / 1000L, file));
        }
        Web.Result r = Web.request("POST", t.getUrl(), headers, file);
        if (!r.isSuccess()) {
            throw new ResponseStatusException(502, "The target answered " + r.getStatus());
        }
        return "delivered " + r.getStatus();
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c < 32 || c > 126 ? '_' : c);
        }
        return out.toString();
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }
}
