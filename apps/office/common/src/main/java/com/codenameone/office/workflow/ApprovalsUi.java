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
package com.codenameone.office.workflow;

import com.codename1.ui.layouts.BorderLayout;
import com.codename1.components.ToastBar;
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.Base64;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.SubmitDto;
import com.codenameone.office.api.SubmitTargetDto;
import com.codenameone.office.api.SubmissionDto;
import com.codenameone.office.api.WorkflowApi;
import com.codenameone.office.api.WorkflowDto;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.server.OfficeServer;

import java.util.List;

/// The approval and submission screens: Start approval, the My approvals inbox, the
/// decision dialog (which signs the decision into the file), the banner a document
/// with approvals opens with, and the Submit dialog.
public final class ApprovalsUi {
    private ApprovalsUi() {
    }

    /// What the screens act on: the open document.
    public interface Doc {
        /// The server id of the document, or null when it is not on the server.
        ///
        /// #### Returns
        ///
        /// the id
        String id();

        /// The open file, where signed records are added.
        ///
        /// #### Returns
        ///
        /// the file
        OfficeFile file();

        /// The exact content approvers decide on, as it would be saved now.
        ///
        /// #### Returns
        ///
        /// the bytes
        byte[] content();

        /// Saves the file after a record was added.
        void saved();
    }

    private static WorkflowApi api() {
        WorkflowApi api = OfficeServer.isSignedIn() ? OfficeServer.workflows() : null;
        if (api == null) {
            Ask.tell("Approvals", "Sign in to a server to use approvals.");
        }
        return api;
    }

    private static boolean failed(Response<?> r, String title) {
        if (r.getResponseCode() / 100 == 2) {
            return false;
        }
        Ask.tell(title, "The server refused (" + r.getResponseCode() + ").");
        return true;
    }

    /// Asks for the document type and the fields its conditions read, then starts it.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the open document
    public static void start(Doc doc) {
        WorkflowApi api = api();
        if (api == null) {
            return;
        }
        if (doc.id() == null) {
            Ask.tell("Start approval", "Save the document to the server first.");
            return;
        }
        TextField type = new TextField("", "Document type, e.g. expense-report");
        TextArea fields = new TextArea("", 3, 30);
        fields.setHint("Fields, one name=value per line, e.g. total=1250");
        Command go = new Command("Start");
        Command answer = Dialog.show("Start approval", BoxLayout.encloseY(type, fields), go, new Command("Cancel"));
        if (answer != go) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            return;
        }
        String hash = ContentDigest.of(doc.content());
        api.start(new StartWorkflowDto(doc.id(), type.getText().trim(), fields.getText(), hash), r -> {
            if (!failed(r, "Start approval")) {
                WorkflowDto w = r.getResponseData();
                ToastBar.showInfoMessage("Sent to " + w.assignee() + " (" + w.stepName() + ")");
            }
        });
    }

    /// The approvals waiting on this user; picking one opens the decision dialog.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the open document, or null from the file list
    public static void inbox(Doc doc) {
        WorkflowApi api = api();
        if (api == null) {
            return;
        }
        api.pending(r -> {
            if (failed(r, "My approvals")) {
                return;
            }
            List<WorkflowDto> items = r.getResponseData();
            Container list = new Container(BoxLayout.y());
            final Dialog d = new Dialog("My approvals");
            if (items.isEmpty()) {
                list.add(new com.codename1.ui.Label("Nothing is waiting for you."));
            }
            for (WorkflowDto w : items) {
                Button b = new Button(w.documentType() + " from " + w.starter() + " - " + w.stepName()
                        + (w.due().isEmpty() ? "" : ", due " + w.due()), FontImage.MATERIAL_TASK_ALT, "Label");
                b.addActionListener(e -> {
                    d.dispose();
                    decide(w, doc != null && w.documentId().equals(doc.id()) ? doc : null);
                });
                list.add(b);
            }
            d.setLayout(new BorderLayout());
            d.add(BorderLayout.CENTER, list);
            d.add(BorderLayout.SOUTH, new Button(new Command("Close") {
                @Override
                public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                    d.dispose();
                }
            }));
            d.show();
        });
    }

    /// The Submissions screen: the caller's own submissions, and, for a group lead while the
    /// server's privacy settings let staff view submissions, those of the groups they lead.
    /// The server decides what is listed; this only shows it.
    public static void submissions() {
        WorkflowApi api = OfficeServer.isSignedIn() ? OfficeServer.workflows() : null;
        if (api == null) {
            Ask.tell("Submissions", "Sign in to a server to see submissions.");
            return;
        }
        api.submissions(r -> {
            if (failed(r, "Submissions")) {
                return;
            }
            List<SubmissionDto> items = r.getResponseData();
            final Dialog d = new Dialog("Submissions", new BorderLayout());
            Container list = new Container(BoxLayout.y());
            list.setScrollableY(true);
            if (items.isEmpty()) {
                list.add(new com.codename1.ui.Label("No submissions yet."));
            }
            for (SubmissionDto s : items) {
                TextArea row = new TextArea(describe(s));
                row.setEditable(false);
                row.setFocusable(false);
                row.setUIID("Label");
                row.setGrowByContent(true);
                list.add(row);
            }
            d.add(BorderLayout.CENTER, list);
            d.add(BorderLayout.SOUTH, new Button(new Command("Close") {
                @Override
                public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                    d.dispose();
                }
            }));
            d.show();
        });
    }

    /// One submission as the screen lists it.
    ///
    /// #### Parameters
    ///
    /// - `s`: the submission
    ///
    /// #### Returns
    ///
    /// the line
    public static String describe(SubmissionDto s) {
        StringBuilder b = new StringBuilder();
        b.append(s.fileName().isEmpty() ? "A " + s.label() + " document" : s.fileName());
        b.append(" by ").append(s.submitter());
        if (!s.groupName().isEmpty()) {
            b.append(" (").append(s.groupName()).append(')');
        }
        b.append(" to ").append(s.targetName()).append(", ").append(s.at());
        b.append(" - ").append(statusText(s.status()));
        if (!s.label().isEmpty()) {
            b.append(", labeled ").append(s.label());
        }
        b.append("\n").append(s.size()).append(" bytes, SHA-256 ")
                .append(s.digest().length() > 12 ? s.digest().substring(0, 12) : s.digest());
        if (!s.version().isEmpty()) {
            b.append(", version ").append(s.version());
        }
        return b.toString();
    }

    private static String statusText(String status) {
        if ("failed".equals(status)) {
            return "delivery failed";
        }
        if ("sending".equals(status)) {
            return "sending";
        }
        return "delivered (" + status + ")";
    }

    /// The decision dialog. With the document open, the decision is signed with this
    /// device's key over the document's hash and the record added to the file.
    ///
    /// #### Parameters
    ///
    /// - `w`: the approval
    /// - `doc`: the document when it is open, else null (the decision is then unsigned)
    public static void decide(WorkflowDto w, Doc doc) {
        WorkflowApi api = api();
        if (api == null) {
            return;
        }
        TextArea comment = new TextArea("", 3, 30);
        comment.setHint("Comment");
        TextField delegate = new TextField("", "Delegate to (user)");
        Command approve = new Command("Approve");
        Command reject = new Command("Reject");
        Command changes = new Command("Request changes");
        Command delegateCmd = new Command("Delegate");
        String note = doc == null ? "Open the document to sign your decision into it." : "";
        Command picked = Dialog.show(w.documentType() + ": " + w.stepName(),
                BoxLayout.encloseY(new com.codename1.ui.Label(note), comment, delegate),
                approve, reject, changes, delegateCmd, new Command("Cancel"));
        String decision = picked == approve ? "approve" : picked == reject ? "reject" //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
                : picked == changes ? "changes" : picked == delegateCmd ? "delegate" : null; //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
        if (decision == null) {
            return;
        }
        String record = "";
        if (doc != null && !"delegate".equals(decision)) {
            byte[] content = doc.content();
            if (!ContentDigest.of(content).equals(w.versionHash())) {
                Ask.tell("Approval", "This is not the version sent for approval.");
                return;
            }
            // the identity is in secure storage, which may show a keychain prompt: wait for it
            // off the EDT so the window keeps painting and answering
            final DeviceIdentity[] holder = new DeviceIdentity[1];
            final String user = OfficeServer.user();
            CN.invokeAndBlock(() -> holder[0] = DeviceIdentity.loadOrCreate(user));
            DeviceIdentity id = holder[0];
            record = SignedApproval.sign(id, content, decision, w.step(),
                    new java.util.Date().toString()).serialize();
        }
        final String signed = record;
        api.decide(w.id(), new DecisionDto(decision, comment.getText(), delegate.getText().trim(), signed), r -> {
            if (failed(r, "Approval")) {
                return;
            }
            if (doc != null && signed.length() > 0) {
                doc.file().addApproval(signed);
                doc.saved();
            }
            ToastBar.showInfoMessage("Decision recorded: " + r.getResponseData().state());
        });
    }

    /// Shows the approval banner for a file that carries signed records.
    ///
    /// #### Parameters
    ///
    /// - `file`: the opened file
    /// - `content`: its current content
    public static void banner(OfficeFile file, byte[] content) {
        String text = SignedApproval.banner(file.getApprovals(), content);
        if (text != null) {
            ToastBar.showMessage(text, text.endsWith("verified") ? FontImage.MATERIAL_VERIFIED
                    : FontImage.MATERIAL_WARNING, 8000);
        }
    }

    /// The Submit dialog: picks a configured target and sends the exported file.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the open document
    /// - `fileName`: the exported file's name
    /// - `contentType`: its media type
    /// - `exported`: the exported bytes
    public static void submit(Doc doc, String fileName, String contentType, byte[] exported) {
        WorkflowApi api = api();
        if (api == null) {
            return;
        }
        api.targets(r -> {
            if (failed(r, "Submit")) {
                return;
            }
            List<SubmitTargetDto> targets = r.getResponseData();
            if (targets.isEmpty()) {
                Ask.tell("Submit", "No submission target is configured. An administrator adds them.");
                return;
            }
            Command[] choices = new Command[targets.size() + 1];
            for (int i = 0; i < targets.size(); i++) {
                choices[i] = new Command(targets.get(i).name());
            }
            choices[targets.size()] = new Command("Cancel");
            Command picked = Dialog.show("Submit to", "Where should " + fileName + " go?", choices,
                    Dialog.TYPE_CONFIRMATION, null, 0);
            for (int i = 0; i < targets.size(); i++) {
                if (picked == choices[i]) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
                    api.submit(new SubmitDto(targets.get(i).id(), doc.id(), fileName, contentType,
                            Base64.encodeNoNewline(exported)), s -> {
                                if (!failed(s, "Submit")) {
                                    ToastBar.showInfoMessage("Submitted: " + s.getResponseData().comment());
                                }
                            });
                }
            }
        });
    }
}
