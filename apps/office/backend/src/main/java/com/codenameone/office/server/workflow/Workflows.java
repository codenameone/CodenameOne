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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.mail.Mail;
import com.codename1.backend.mail.MailSender;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.WorkflowDefinitionDto;
import com.codenameone.office.api.WorkflowDto;
import com.codenameone.office.api.WorkflowEventDto;
import com.codenameone.office.api.WorkflowStepDto;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.policy.AuditEntry;
import com.codenameone.office.server.policy.AuditEntryRepository;

import com.codenameone.office.server.scim.Groups;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/// Approval chains: definitions per document type, starting one on a document, and
/// deciding its steps. Only the current step's assignee decides it; every start,
/// decision and delegation is a history event and an audit entry, and the next
/// assignee is told by mail when they are a user with an address.
@Component
public class Workflows {
    /// The states an approval ends in, besides `pending`.
    public static final String PENDING = "pending";

    private final WorkflowDefinitionRepository definitions;
    private final WorkflowInstanceRepository instances;
    private final WorkflowEventRepository events;
    private final AuditEntryRepository audit;
    private final Groups groups;

    public Workflows(WorkflowDefinitionRepository definitions, WorkflowInstanceRepository instances,
            WorkflowEventRepository events, AuditEntryRepository audit, Groups groups) {
        this.groups = groups;
        this.definitions = definitions;
        this.instances = instances;
        this.events = events;
        this.audit = audit;
    }

    /// Whether `actor` is in the named group; a lookup that fails counts as no.
    private Predicate<String> inGroup(String actor) {
        return name -> {
            try {
                return groups.isMember(name, actor);
            } catch (IOException ex) {
                return false;
            }
        };
    }

    /// Every definition.
    public List<WorkflowDefinitionDto> definitions() throws IOException {
        List<WorkflowDefinitionDto> out = new ArrayList<>();
        for (WorkflowDefinition d : definitions.findAll()) {
            out.add(dto(d));
        }
        return out;
    }

    /// Creates or replaces the definition for its document type.
    public WorkflowDefinitionDto define(String actor, WorkflowDefinitionDto in) throws IOException {
        if (in.documentType() == null || in.documentType().isEmpty() || in.steps() == null
                || in.steps().isEmpty()) {
            throw new ResponseStatusException(400, "A workflow needs a document type and at least one step");
        }
        for (WorkflowStepDto s : in.steps()) {
            if (s.assignee() == null || s.assignee().indexOf(':') <= 0) {
                throw new ResponseStatusException(400, "Each step names user:, role: or group:");
            }
        }
        List<WorkflowDefinition> existing = definitions.findByDocumentType(in.documentType());
        WorkflowDefinition d = existing.isEmpty() ? new WorkflowDefinition() : existing.get(0);
        boolean fresh = existing.isEmpty();
        if (fresh) {
            d.setId(Ids.next());
        }
        d.setDocumentType(in.documentType());
        d.setName(in.name() == null ? in.documentType() : in.name());
        d.setSteps(ApprovalChain.encode(in.steps()));
        if (fresh) {
            definitions.insert(d);
        } else {
            definitions.save(d);
        }
        audit(actor, "workflow.define", d.getDocumentType(), d.getName());
        return dto(d);
    }

    /// Starts the chain for the document's type, routed by its fields.
    public WorkflowDto start(String actor, StartWorkflowDto in) throws IOException {
        List<WorkflowDefinition> found = definitions.findByDocumentType(in.documentType());
        if (found.isEmpty()) {
            throw new ResponseStatusException(404, "No workflow is defined for " + in.documentType());
        }
        List<WorkflowStepDto> routed = ApprovalChain.route(ApprovalChain.decode(found.get(0).getSteps()),
                ApprovalChain.fields(in.fields()));
        if (routed.isEmpty()) {
            throw new ResponseStatusException(400, "No step of the workflow applies to this document");
        }
        WorkflowInstance w = new WorkflowInstance();
        w.setId(Ids.next());
        w.setDocumentId(in.documentId());
        w.setDocumentType(in.documentType());
        w.setStarter(actor);
        w.setState(PENDING);
        w.setSteps(ApprovalChain.encode(routed));
        w.setVersionHash(in.versionHash() == null ? "" : in.versionHash());
        enter(w, routed, 0);
        instances.insert(w);
        event(w, actor, "start", "", "");
        notifyAssignee(w);
        return dto(w);
    }

    /// The document an approval is about, or null when there is no such approval.
    public String documentOf(String id) throws IOException {
        WorkflowInstance w = id == null ? null : instances.findById(id);
        return w == null ? null : w.getDocumentId();
    }

    /// Records a decision by `actor`, who must be the current step's assignee.
    public WorkflowDto decide(String actor, Predicate<String> hasRole, String id, DecisionDto in)
            throws IOException {
        WorkflowInstance w = instances.findById(id);
        if (w == null) {
            throw new ResponseStatusException(404, "No such approval");
        }
        if (!PENDING.equals(w.getState())) {
            throw new ResponseStatusException(409, "This approval is already " + w.getState());
        }
        if (!ApprovalChain.isAssignee(w.getAssignee(), actor, hasRole, inGroup(actor))) {
            throw new ResponseStatusException(403, "Only the current approver can decide this step");
        }
        List<WorkflowStepDto> steps = ApprovalChain.decode(w.getSteps());
        String decision = in.decision() == null ? "" : in.decision();
        String comment = in.comment() == null ? "" : in.comment();
        String signature = in.signature() == null ? "" : in.signature();
        switch (decision) {
            case "approve":
                event(w, actor, decision, comment, signature);
                if (w.getStep() + 1 >= steps.size()) {
                    w.setState("approved");
                    w.setAssignee("");
                } else {
                    enter(w, steps, w.getStep() + 1);
                }
                break;
            case "reject":
                event(w, actor, decision, comment, signature);
                w.setState("rejected");
                w.setAssignee("");
                break;
            case "changes":
                event(w, actor, decision, comment, signature);
                w.setState("changes");
                w.setAssignee("user:" + w.getStarter());
                break;
            case "delegate":
                if (in.delegateTo() == null || in.delegateTo().isEmpty()) {
                    throw new ResponseStatusException(400, "Delegating names who decides instead");
                }
                w.setAssignee("user:" + in.delegateTo());
                event(w, actor, decision, "to " + in.delegateTo() + (comment.isEmpty() ? "" : ": " + comment), "");
                break;
            default:
                throw new ResponseStatusException(400, "A decision is approve, reject, changes or delegate");
        }
        instances.save(w);
        notifyAssignee(w);
        return dto(w);
    }

    /// The approvals waiting on `actor`, directly or through a role or group.
    public List<WorkflowDto> pending(String actor, Predicate<String> hasRole) throws IOException {
        List<WorkflowDto> out = new ArrayList<>();
        for (WorkflowInstance w : instances.findByState(PENDING)) {
            if (ApprovalChain.isAssignee(w.getAssignee(), actor, hasRole, inGroup(actor))) {
                out.add(dto(w));
            }
        }
        return out;
    }

    /// An approval's history, oldest first. Its starter, anyone who decided it and the
    /// current assignee may read it.
    public List<WorkflowEventDto> history(String actor, Predicate<String> hasRole, String id)
            throws IOException {
        WorkflowInstance w = instances.findById(id);
        if (w == null) {
            throw new ResponseStatusException(404, "No such approval");
        }
        List<WorkflowEvent> all = new ArrayList<>(events.findByInstanceId(id));
        all.sort((a, b) -> a.getAt().compareTo(b.getAt()));
        boolean allowed = actor.equals(w.getStarter()) || ApprovalChain.isAssignee(w.getAssignee(), actor, hasRole, inGroup(actor));
        List<WorkflowEventDto> out = new ArrayList<>();
        for (WorkflowEvent e : all) {
            allowed |= actor.equals(e.getActor());
            out.add(new WorkflowEventDto(e.getAt().toString(), e.getActor(), e.getDecision(), e.getStep(),
                    e.getComment(), e.getSignature(), ""));
        }
        if (!allowed) {
            throw new ResponseStatusException(403, "Not your approval");
        }
        return out;
    }

    private static void enter(WorkflowInstance w, List<WorkflowStepDto> steps, int index) {
        WorkflowStepDto s = steps.get(index);
        w.setStep(index);
        w.setAssignee(s.assignee());
        w.setDue(s.dueHours() > 0 ? Instant.now().plusSeconds(3600L * s.dueHours()) : Instant.EPOCH);
    }

    private void event(WorkflowInstance w, String actor, String decision, String comment, String signature)
            throws IOException {
        WorkflowEvent e = new WorkflowEvent();
        e.setId(Ids.next());
        e.setInstanceId(w.getId());
        e.setAt(Instant.now());
        e.setActor(actor);
        e.setDecision(decision);
        e.setStep(w.getStep());
        e.setComment(comment);
        e.setSignature(signature);
        events.insert(e);
        audit(actor, "workflow." + decision, w.getDocumentId(), w.getDocumentType() + " step " + w.getStep());
    }

    private void audit(String actor, String action, String subject, String detail) throws IOException {
        AuditEntry e = new AuditEntry();
        e.setId(Ids.next());
        e.setAt(Instant.now());
        e.setActor(actor);
        e.setAction(action.length() > 32 ? action.substring(0, 32) : action);
        e.setSubject(subject == null ? "" : subject);
        e.setDetail(detail == null ? "" : detail);
        audit.insert(e);
    }

    /// Mail is best effort: the inbox endpoint ([#pending]) is the source of truth, so
    /// a server without a mail transport still routes every approval.
    private static void notifyAssignee(WorkflowInstance w) {
        String a = w.getAssignee();
        if (!a.startsWith("user:") || !Mail.isAddress(a.substring(5))) {
            return;
        }
        try {
            MailSender.current().send(Mail.to(a.substring(5)).subject("Approval waiting: " + w.getDocumentType())
                    .text("A " + w.getDocumentType() + " from " + w.getStarter()
                            + " is waiting for your decision in Quantum Office.").build());
        } catch (IOException | RuntimeException noMail) {
            // no transport configured: the inbox still lists it
        }
    }

    private static WorkflowDefinitionDto dto(WorkflowDefinition d) {
        return new WorkflowDefinitionDto(d.getId(), d.getDocumentType(), d.getName(),
                ApprovalChain.decode(d.getSteps()));
    }

    static WorkflowDto dto(WorkflowInstance w) {
        List<WorkflowStepDto> steps = ApprovalChain.decode(w.getSteps());
        String stepName = w.getStep() < steps.size() ? steps.get(w.getStep()).name() : "";
        String due = Instant.EPOCH.equals(w.getDue()) ? "" : w.getDue().toString();
        return new WorkflowDto(w.getId(), w.getDocumentId(), w.getDocumentType(), w.getStarter(), w.getState(),
                w.getStep(), stepName, w.getAssignee(), due, w.getVersionHash());
    }
}
