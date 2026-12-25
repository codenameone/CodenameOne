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
package com.codenameone.office.server.account;

import com.codename1.appkit.server.Grants;
import com.codename1.backend.DataSource;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.SecuritySchema;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.core.userdetails.UserDetails;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;
import com.codenameone.office.server.apikeys.OfficeApiKey;
import com.codenameone.office.server.apikeys.OfficeApiKeyRepository;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.keys.KeyService;
import com.codenameone.office.server.policy.DocumentLabelRepository;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.scim.GroupDirectory;
import com.codenameone.office.server.scim.ScimUser;
import com.codenameone.office.server.scim.ScimUserRepository;
import com.codename1.backend.messaging.support.SupportService;
import com.codenameone.office.server.workflow.LtiLaunchRecord;
import com.codenameone.office.server.workflow.LtiLaunchRecordRepository;
import com.codenameone.office.server.workflow.Submission;
import com.codenameone.office.server.workflow.SubmissionRepository;
import com.codenameone.office.server.workflow.WorkflowInstance;
import com.codenameone.office.server.workflow.WorkflowInstanceRepository;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Deleting one's own account, for good.
///
/// What goes: every document the account owns, with its content, shares, public
/// links and keys -- also for the people it was shared with, because the owner's
/// data is the owner's to take away -- the shares other people gave the account, its
/// device keys and certificates, its API keys, group memberships, platform launches
/// and sign-in links to identity providers, every session it holds, and the account.
///
/// What stays: the audit trail, which records that things happened and by whom and is
/// the organization's record, and the history of workflows over other people's
/// documents, where the account's name is part of their record of who decided what.
/// A workflow step waiting on the account stays for its starter to reassign. An organization under legal hold deletes nothing, and
/// the only administrator of a server cannot leave it without one.
@Component
public class AccountDeletion {
    /// The audit action recorded when an account is deleted.
    public static final String ACCOUNT_DELETED = "account-delete";

    private final JdbcUserDetailsManager users;
    private final PasswordEncoder encoder;
    private final Grants grants;
    private final Documents documents;
    private final KeyService keys;
    private final OfficeApiKeyRepository apiKeys;
    private final GroupDirectory groups;
    private final LtiLaunchRecordRepository launches;
    private final FederatedIdentityRepository identities;
    private final Policies policies;
    private final DataSource db;
    private final DocumentLabelRepository labels;
    private final SubmissionRepository submissions;
    private final WorkflowInstanceRepository workflows;
    private final ScimUserRepository scimUsers;
    private final SupportService support;

    /// The deletion over the stores an account has rows in.
    public AccountDeletion(JdbcUserDetailsManager users, PasswordEncoder encoder, Grants grants,
            Documents documents, KeyService keys, OfficeApiKeyRepository apiKeys, GroupDirectory groups,
            LtiLaunchRecordRepository launches, FederatedIdentityRepository identities, Policies policies,
            DataSource db, DocumentLabelRepository labels, SubmissionRepository submissions,
            WorkflowInstanceRepository workflows, ScimUserRepository scimUsers, SupportService support) {
        this.support = support;
        this.db = db;
        this.labels = labels;
        this.submissions = submissions;
        this.workflows = workflows;
        this.scimUsers = scimUsers;
        this.users = users;
        this.encoder = encoder;
        this.grants = grants;
        this.documents = documents;
        this.keys = keys;
        this.apiKeys = apiKeys;
        this.groups = groups;
        this.launches = launches;
        this.identities = identities;
        this.policies = policies;
    }

    /// Deletes the account `username`.
    ///
    /// #### Parameters
    ///
    /// - `username`: the caller
    /// - `typed`: the address the person typed to confirm; it must be their own
    /// - `password`: the password, for an account that signs in with one; an account
    ///   that signs in through an identity provider has none to give
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 400 for a wrong confirmation, 403 for a wrong
    ///   password, 409 under legal hold or for the only administrator
    @Transactional(rollbackFor = IOException.class)
    public void delete(String username, String typed, String password) throws IOException {
        if (username == null || !users.userExists(username)) {
            throw new ResponseStatusException(404, "No such account");
        }
        if (typed == null || !username.equals(Accounts.email(typed))) {
            throw new ResponseStatusException(400, "Type your own address to confirm");
        }
        UserDetails account = users.loadUserByUsername(username);
        // only an account an identity provider created: one with a password that linked
        // a provider later still has to give it
        boolean federated = has(account, Accounts.NO_PASSWORD) && !identities.findByUsername(username).isEmpty();
        boolean passwordOk = password != null && password.length() > 0
                && encoder.matches(password, account.getPassword());
        // an account an identity provider signs in has a password nobody knows; the
        // session it is asking with is the proof there is
        if (!passwordOk && !(federated && (password == null || password.length() == 0))) {
            throw new ResponseStatusException(403, "That is not the account's password");
        }
        if (policies.policy().legalHold()) {
            throw new ResponseStatusException(409,
                    "Your organization is under a legal hold, so nothing can be deleted. Ask its administrator.");
        }
        if (isAdmin(account) && leavesNoAdministrator(username)) {
            throw new ResponseStatusException(409,
                    "You are this server's only administrator. Make somebody else one first.");
        }
        grants.endAll(username);
        List<OfficeDocument> gone = documents.deleteAllOf(username);
        Set<String> goneIds = new HashSet<String>();
        for (OfficeDocument document : gone) {
            keys.forgetAll(document.getId());
            goneIds.add(document.getId());
            if (labels.existsById(document.getId())) {
                labels.deleteById(document.getId());
            }
        }
        // what the account handed in, and the workflows over the documents that went
        for (Submission s : submissions.findBySubmitter(username)) {
            submissions.deleteById(s.getId());
        }
        for (WorkflowInstance w : workflows.findAll()) {
            if (goneIds.contains(w.getDocumentId())) {
                workflows.deleteById(w.getId());
            }
        }
        for (ScimUser provisioned : scimUsers.findByLogin(username)) {
            scimUsers.deleteById(provisioned.getId());
        }
        keys.forgetAccount(username);
        for (OfficeApiKey k : apiKeys.findByOwner(username)) {
            apiKeys.deleteById(k.getId());
        }
        groups.forget(username);
        // the support conversation is the person's words too
        support.forgetAccount(username);
        for (LtiLaunchRecord r : launches.findByUsername(username)) {
            launches.deleteById(r.getId());
        }
        for (String[] link : identities.findByUsername(username)) {
            identities.unlink(link[0], link[1]);
        }
        users.deleteUser(username);
        policies.record(username, ACCOUNT_DELETED, username, "");
        // once the deletion is committed, never before: a failed commit brings the rows
        // back, and their content has to be there still
        final List<OfficeDocument> content = gone;
        if (!Transactions.isActive()) {
            documents.dropData(content);
            return;
        }
        Transactions.registerSynchronization(new Transactions.Synchronization() {
            @Override
            public void afterCompletion(Transactions.Outcome outcome) {
                if (outcome == Transactions.Outcome.COMMITTED) {
                    documents.dropData(content);
                }
            }
        });
    }

    private static boolean isAdmin(UserDetails account) {
        return has(account, Accounts.ADMIN);
    }

    private static boolean has(UserDetails account, String role) {
        for (GrantedAuthority held : account.getAuthorities()) {
            if (("ROLE_" + role).equals(held.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    // true when other accounts exist and none of them is an administrator
    private boolean leavesNoAdministrator(String username) throws IOException {
        String key = SecuritySchema.usernameKey(username);
        boolean others = false;
        for (Object o : db.query("SELECT username_key FROM " + SecuritySchema.table("cn1_users"), null)) {
            if (!key.equals(String.valueOf(((Map) o).get("username_key")))) {
                others = true;
                break;
            }
        }
        if (!others) {
            return false;
        }
        for (Object o : db.query("SELECT username_key, authority FROM "
                + SecuritySchema.table("cn1_authorities"), null)) {
            Map row = (Map) o;
            if (("ROLE_" + Accounts.ADMIN).equals(String.valueOf(row.get("authority")))
                    && !key.equals(String.valueOf(row.get("username_key")))) {
                return false;
            }
        }
        return true;
    }
}
