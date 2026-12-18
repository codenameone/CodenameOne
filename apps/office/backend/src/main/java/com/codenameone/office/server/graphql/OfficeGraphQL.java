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
package com.codenameone.office.server.graphql;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Argument;
import com.codename1.backend.annotations.Controller;
import com.codename1.backend.annotations.MutationMapping;
import com.codename1.backend.annotations.QueryMapping;
import com.codename1.backend.annotations.SchemaMapping;
import com.codename1.backend.graphql.DataFetchingEnvironment;
import com.codename1.backend.graphql.GraphQLException;
import com.codename1.backend.security.apikey.ApiKey;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.WorkflowDto;
import com.codenameone.office.api.WorkflowEventDto;
import com.codenameone.office.server.apikeys.ApiKeys;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.policy.Privacy;
import com.codenameone.office.server.workflow.Workflows;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The GraphQL face of the Office API, served at `/api/graphql` from the schema in
/// `graphql/office.graphqls`.
///
/// It is a thin layer over the same [Documents] and [Workflows] services the REST
/// endpoints call, so sharing, roles and audit behave identically. The scope check
/// is per field rather than per URL: one request can touch documents and
/// workflows, and [com.codenameone.office.server.apikeys.ApiKeyFilter] lets every
/// key through to `/api/graphql` for that reason. A session (no key) holds every
/// scope. A key limited to one document sees only that document.
///
/// Errors reach the client as GraphQL errors with the service's own message; an
/// unknown failure stays `INTERNAL_ERROR`, as the engine does by default.
@Controller
public class OfficeGraphQL {
    /// The marker a refused field's error carries in `extensions.classification`.
    public static final String FORBIDDEN = "FORBIDDEN";

    private final Documents documents;
    private final Workflows workflows;
    private final Policies policies;

    private final Privacy privacy;

    public OfficeGraphQL(Documents documents, Workflows workflows, Policies policies, Privacy privacy) {
        this.privacy = privacy;
        this.documents = documents;
        this.workflows = workflows;
        this.policies = policies;
    }

    @QueryMapping
    public List<Map<String, Object>> documents() throws IOException {
        need(ApiKeys.DOCUMENTS_READ);
        String only = ApiKeys.restriction(ApiKeys.current());
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        try {
            for (DocumentDto d : documents.list(Caller.name())) {
                if (only == null || only.equals(d.id())) {
                    out.add(document(d));
                }
            }
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
        return out;
    }

    @QueryMapping
    public Map<String, Object> document(@Argument("id") String id) throws IOException {
        need(ApiKeys.DOCUMENTS_READ);
        onlyDocument(id);
        try {
            for (DocumentDto d : documents.list(Caller.name())) {
                if (d.id().equals(id)) {
                    return document(d);
                }
            }
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
        return null;
    }

    @QueryMapping
    public List<Map<String, Object>> myApprovals() throws IOException {
        need(ApiKeys.WORKFLOWS);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        String only = ApiKeys.restriction(ApiKeys.current());
        try {
            for (WorkflowDto w : workflows.pending(Caller.name(), Caller::hasRole)) {
                if (only == null || only.equals(w.documentId())) {
                    out.add(workflow(w));
                }
            }
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
        return out;
    }

    @MutationMapping
    public Map<String, Object> createDocument(@Argument("title") String title,
            @Argument("content") String content) throws IOException {
        need(ApiKeys.DOCUMENTS_WRITE);
        if (ApiKeys.restriction(ApiKeys.current()) != null) {
            throw forbidden("This API key is limited to one document");
        }
        try {
            // created in the server-processed form: content sent over this API is
            // plaintext by definition, so an end-to-end default cannot apply to it
            boolean empty = content == null || content.length() == 0;
            return document(documents.create(Caller.name(), title, content,
                    empty && policies.policy().endToEndDefault()));
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
    }

    @MutationMapping
    public Map<String, Object> updateText(@Argument("id") String id,
            @Argument("content") String content) throws IOException {
        need(ApiKeys.DOCUMENTS_WRITE);
        onlyDocument(id);
        try {
            DocumentDto d = find(id);
            if (d.endToEnd()) {
                throw forbidden("This document is end-to-end encrypted; the server cannot "
                        + "write its content");
            }
            return document(documents.save(Caller.name(), id, new ContentDto(null, content)));
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
    }

    @MutationMapping
    public Map<String, Object> startApproval(@Argument("documentId") String documentId,
            @Argument("documentType") String documentType, @Argument("fields") String fields)
            throws IOException {
        need(ApiKeys.WORKFLOWS);
        onlyDocument(documentId);
        try {
            documents.mayReference(Caller.name(), documentId);
            return workflow(workflows.start(Caller.name(), new StartWorkflowDto(documentId,
                    documentType == null ? "" : documentType, fields == null ? "" : fields, "")));
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
    }

    @MutationMapping
    public Map<String, Object> decide(@Argument("id") String id,
            @Argument("decision") String decision, @Argument("comment") String comment)
            throws IOException {
        need(ApiKeys.WORKFLOWS);
        // a key limited to one document decides approvals of that document only
        if (ApiKeys.restriction(ApiKeys.current()) != null) {
            onlyDocument(workflows.documentOf(id));
        }
        try {
            return workflow(workflows.decide(Caller.name(), Caller::hasRole, id,
                    new DecisionDto(decision, comment == null ? "" : comment, "", "")));
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
    }

    @SchemaMapping(typeName = "Document", field = "members")
    public List<Map<String, Object>> members(DataFetchingEnvironment env) throws IOException {
        String id = (String) source(env).get("id");
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        try {
            // what the REST list shows and no more: a student sees no classmate's address
            for (ShareDto s : privacy.visibleShares(Caller.name(), id, documents.shares(Caller.name(), id))) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("username", s.username());
                m.put("role", s.role());
                out.add(m);
            }
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
        return out;
    }

    @SchemaMapping(typeName = "Document", field = "content")
    public String content(DataFetchingEnvironment env) throws IOException {
        Map<String, Object> d = source(env);
        if (Boolean.TRUE.equals(d.get("endToEnd"))) {
            throw forbidden("This document is end-to-end encrypted; only its members' apps "
                    + "can read the content");
        }
        try {
            return documents.content(Caller.name(), (String) d.get("id")).data();
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
    }

    @SchemaMapping(typeName = "Workflow", field = "history")
    public List<Map<String, Object>> history(DataFetchingEnvironment env) throws IOException {
        String id = (String) source(env).get("id");
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        try {
            for (WorkflowEventDto e : workflows.history(Caller.name(), Caller::hasRole, id)) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("at", e.at());
                m.put("actor", e.actor());
                m.put("decision", e.decision());
                m.put("step", Integer.valueOf(e.step()));
                m.put("comment", e.comment());
                out.add(m);
            }
        } catch (ResponseStatusException e) {
            throw refused(e);
        }
        return out;
    }

    private DocumentDto find(String id) throws IOException {
        for (DocumentDto d : documents.list(Caller.name())) {
            if (d.id().equals(id)) {
                return d;
            }
        }
        throw new GraphQLException("No such document");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> source(DataFetchingEnvironment env) {
        Object s = env.getSource();
        if (s instanceof Map) {
            return (Map<String, Object>) s;
        }
        return new LinkedHashMap<String, Object>();
    }

    static Map<String, Object> document(DocumentDto d) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", d.id());
        // an end-to-end document's stored title is ciphertext only its members open
        String title = d.endToEnd() ? Documents.ENCRYPTED_TITLE : d.title();
        m.put("title", title);
        m.put("kind", kind(title));
        m.put("owner", d.owner());
        m.put("role", d.role());
        m.put("endToEnd", Boolean.valueOf(d.endToEnd()));
        m.put("updated", Instant.ofEpochMilli(d.updatedAt()).toString());
        return m;
    }

    static Map<String, Object> workflow(WorkflowDto w) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", w.id());
        m.put("documentId", w.documentId());
        m.put("state", w.state());
        m.put("step", Integer.valueOf(w.step()));
        m.put("stepName", w.stepName());
        m.put("assignee", w.assignee());
        m.put("due", w.due());
        return m;
    }

    /// The document's kind, from its title's extension: `docx`, `xlsx`, `pptx`, or
    /// `document` when the title has none.
    static String kind(String title) {
        int dot = title == null ? -1 : title.lastIndexOf('.');
        if (dot < 0 || dot == title.length() - 1) {
            return "document";
        }
        StringBuilder out = new StringBuilder();
        for (int i = dot + 1; i < title.length(); i++) {
            char c = title.charAt(i);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return out.toString();
    }

    private static void need(String scope) {
        ApiKey key = ApiKeys.current();
        if (key != null && !key.getScopes().contains(scope)) {
            throw forbidden("This API key lacks the " + scope + " scope");
        }
    }

    private static void onlyDocument(String id) {
        String only = ApiKeys.restriction(ApiKeys.current());
        if (only != null && !only.equals(id)) {
            throw forbidden("This API key is limited to another document");
        }
    }

    private static GraphQLException forbidden(String message) {
        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        ext.put("classification", FORBIDDEN);
        return new GraphQLException(message, ext);
    }

    private static GraphQLException refused(ResponseStatusException e) {
        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        ext.put("classification", e.getStatus() == 403 ? FORBIDDEN
                : e.getStatus() == 404 ? "NOT_FOUND" : "BAD_REQUEST");
        return new GraphQLException(e.getReason() == null ? "Refused" : e.getReason(), ext);
    }
}
