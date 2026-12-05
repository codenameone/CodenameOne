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
package com.codenameone.office.server.scim;

import com.codename1.appkit.server.Grants;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.DeleteMapping;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PatchMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RequestHeader;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.core.userdetails.UserDetails;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.account.Accounts;

import com.codenameone.office.server.settings.ServerSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The SCIM 2.0 service an identity provider (Entra ID, Okta, OneLogin)
/// provisions through: users, groups and the discovery documents.
///
/// Every request carries `Authorization: Bearer <office.scim.token>`; the token is
/// compared in constant time. With no token configured the whole service answers
/// 404, so an install that does not provision exposes nothing.
///
/// A user set `active: false`, or deleted, cannot sign in (the account is disabled,
/// which the sign-in and the API both check on every request) and every session
/// and refresh token it holds is ended at once.
@RestController
public class ScimEndpoint {
    /// The service's root.
    public static final String ROOT = "/scim/v2";
    static final String USER_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:User";
    static final String GROUP_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:Group";
    static final String LIST_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:ListResponse";
    static final String ERROR_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:Error";
    static final String CONTENT = "application/scim+json; charset=utf-8";

    private final ScimUserRepository scimUsers;
    private final ScimGroupRepository scimGroups;
    private final GroupMemberRepository members;
    private final JdbcUserDetailsManager users;
    private final Accounts accounts;
    private final Grants grants;
    private final byte[] configured;
    private final ServerSettings settings;

    public ScimEndpoint(ScimUserRepository scimUsers, ScimGroupRepository scimGroups,
            GroupMemberRepository members, JdbcUserDetailsManager users, Accounts accounts,
            Grants grants, @Value("${office.scim.token:}") String token, ServerSettings settings) {
        this.settings = settings;
        this.scimUsers = scimUsers;
        this.scimGroups = scimGroups;
        this.members = members;
        this.users = users;
        this.accounts = accounts;
        this.grants = grants;
        this.configured = token == null ? new byte[0] : token.trim().getBytes(StandardCharsets.UTF_8);
    }

    // An administrator sets or rotates the token through the server settings; a property
    // still wins. No token is generated on first start: one nobody was shown would only
    // turn SCIM's 404 into a 401, so the service stays off until an administrator rotates
    // one into force.
    private byte[] token() {
        if (configured.length > 0) {
            return configured;
        }
        return settings.stored(ServerSettings.SCIM_TOKEN).getBytes(StandardCharsets.UTF_8);
    }

    /// Whether `authorization` carries the configured token, compared in time
    /// that does not depend on where the two differ.
    boolean authorized(String authorization) {
        byte[] token = token();
        if (token.length == 0 || authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        return constantTimeEquals(authorization.substring(7).trim().getBytes(StandardCharsets.UTF_8), token);
    }

    static boolean constantTimeEquals(byte[] a, byte[] b) {
        int diff = a.length ^ b.length;
        for (int iter = 0; iter < b.length; iter++) {
            diff |= (iter < a.length ? a[iter] : 0) ^ b[iter];
        }
        return diff == 0;
    }

    private HttpServer.Response refused() {
        return token().length == 0 ? error(404, "Not found") : error(401, "Bad or missing bearer token");
    }

    // ---- users

    @PostMapping(ROOT + "/Users")
    public HttpServer.Response createUser(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody String body) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        Map in = Json.parseObject(body);
        String userName = Accounts.email(string(in.get("userName")));
        if (userName.length() == 0 || userName.indexOf('@') < 1) {
            return error(400, "userName must be an e-mail address");
        }
        if (!scimUsers.findByLogin(userName).isEmpty()) {
            return error(409, "That userName is already provisioned");
        }
        if (!accounts.exists(userName)) {
            accounts.createFederated(userName);
        }
        ScimUser row = new ScimUser();
        row.setId(Ids.next());
        row.setLogin(userName);
        row.setActive(true);
        scimUsers.insert(row);
        if (Boolean.FALSE.equals(in.get("active"))) {
            setActive(row, false);
        }
        return json(201, user(row));
    }

    @GetMapping(ROOT + "/Users/{id}")
    public HttpServer.Response getUser(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        ScimUser row = scimUsers.findById(id);
        return row == null ? error(404, "No such user") : json(200, user(row));
    }

    @GetMapping(ROOT + "/Users")
    public HttpServer.Response listUsers(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(value = "filter", required = false) String filter) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        List<Object> out = new ArrayList<Object>();
        String[] f = filter(filter);
        if (f.length > 0 && !"username".equals(f[0])) {
            return error(400, "Only userName eq is supported");
        }
        List<ScimUser> rows = f.length == 0 ? scimUsers.findAll() : scimUsers.findByLogin(Accounts.email(f[1]));
        for (ScimUser row : rows) {
            out.add(user(row));
        }
        return json(200, list(out));
    }

    @PatchMapping(ROOT + "/Users/{id}")
    public HttpServer.Response patchUser(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id, @RequestBody String body) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        ScimUser row = scimUsers.findById(id);
        if (row == null) {
            return error(404, "No such user");
        }
        for (Object o : operations(body)) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map op = (Map) o;
            String path = lower(string(op.get("path")));
            Object value = op.get("value");
            if ("active".equals(path)) {
                setActive(row, !isFalse(value));
            } else if (path.length() == 0 && value instanceof Map && ((Map) value).containsKey("active")) {
                setActive(row, !isFalse(((Map) value).get("active")));
            }
        }
        return json(200, user(row));
    }

    @DeleteMapping(ROOT + "/Users/{id}")
    public HttpServer.Response deleteUser(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        ScimUser row = scimUsers.findById(id);
        if (row == null) {
            return error(404, "No such user");
        }
        setActive(row, false);
        members.deleteByUsername(row.getLogin());
        scimUsers.deleteById(id);
        return HttpServer.Response.empty(204, CONTENT, null);
    }

    /// Enables or disables the account; disabling ends every session it holds.
    private void setActive(ScimUser row, boolean active) throws IOException {
        if (users.userExists(row.getLogin())) {
            UserDetails existing = users.loadUserByUsername(row.getLogin());
            users.updateUser(User.withUserDetails(existing).disabled(!active).build());
        }
        if (!active) {
            grants.endAll(row.getLogin());
        }
        row.setActive(active);
        scimUsers.save(row);
    }

    // ---- groups

    @PostMapping(ROOT + "/Groups")
    public HttpServer.Response createGroup(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody String body) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        Map in = Json.parseObject(body);
        String name = string(in.get("displayName")).trim();
        if (name.length() == 0) {
            return error(400, "displayName is required");
        }
        if (!scimGroups.findByDisplayName(name).isEmpty()) {
            return error(409, "That displayName is already provisioned");
        }
        ScimGroup g = new ScimGroup();
        g.setId(Ids.next());
        g.setDisplayName(name);
        scimGroups.insert(g);
        addMembers(g.getId(), in.get("members"));
        return json(201, group(g));
    }

    @GetMapping(ROOT + "/Groups/{id}")
    public HttpServer.Response getGroup(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        ScimGroup g = scimGroups.findById(id);
        return g == null ? error(404, "No such group") : json(200, group(g));
    }

    @GetMapping(ROOT + "/Groups")
    public HttpServer.Response listGroups(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(value = "filter", required = false) String filter) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        String[] f = filter(filter);
        if (f.length > 0 && !"displayname".equals(f[0])) {
            return error(400, "Only displayName eq is supported");
        }
        List<Object> out = new ArrayList<Object>();
        List<ScimGroup> rows = f.length == 0 ? scimGroups.findAll() : scimGroups.findByDisplayName(f[1]);
        for (ScimGroup g : rows) {
            out.add(group(g));
        }
        return json(200, list(out));
    }

    @PatchMapping(ROOT + "/Groups/{id}")
    public HttpServer.Response patchGroup(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id, @RequestBody String body) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        ScimGroup g = scimGroups.findById(id);
        if (g == null) {
            return error(404, "No such group");
        }
        for (Object o : operations(body)) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map op = (Map) o;
            String kind = lower(string(op.get("op")));
            String path = string(op.get("path"));
            Object value = op.get("value");
            if (path.length() == 0 && value instanceof Map) {
                Map v = (Map) value;
                if (v.containsKey("displayName")) {
                    g.setDisplayName(string(v.get("displayName")).trim());
                    scimGroups.save(g);
                }
                if (v.containsKey("members")) {
                    path = "members";
                    value = v.get("members");
                }
            }
            String lowered = lower(path);
            if ("displayname".equals(lowered)) {
                g.setDisplayName(string(value).trim());
                scimGroups.save(g);
            } else if (lowered.startsWith("members")) {
                if ("replace".equals(kind)) {
                    members.deleteByGroupId(id);
                    addMembers(id, value);
                } else if ("add".equals(kind)) {
                    addMembers(id, value);
                } else if ("remove".equals(kind)) {
                    String one = quoted(path);
                    if (one != null) {
                        removeMember(id, one);
                    } else if (value == null) {
                        members.deleteByGroupId(id);
                    } else {
                        for (String userId : memberIds(value)) {
                            removeMember(id, userId);
                        }
                    }
                }
            }
        }
        return json(200, group(g));
    }

    @DeleteMapping(ROOT + "/Groups/{id}")
    public HttpServer.Response deleteGroup(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable("id") String id) throws IOException {
        if (!authorized(auth)) {
            return refused();
        }
        if (scimGroups.findById(id) == null) {
            return error(404, "No such group");
        }
        members.deleteByGroupId(id);
        scimGroups.deleteById(id);
        return HttpServer.Response.empty(204, CONTENT, null);
    }

    private void addMembers(String groupId, Object value) throws IOException {
        for (String userId : memberIds(value)) {
            ScimUser u = scimUsers.findById(userId);
            if (u == null) {
                continue;
            }
            String key = groupId + "/" + u.getLogin();
            if (!members.existsById(key)) {
                GroupMember m = new GroupMember();
                m.setId(key);
                m.setGroupId(groupId);
                m.setUsername(u.getLogin());
                members.insert(m);
            }
        }
    }

    private void removeMember(String groupId, String userId) throws IOException {
        ScimUser u = scimUsers.findById(userId);
        if (u != null) {
            String key = groupId + "/" + u.getLogin();
            if (members.existsById(key)) {
                members.deleteById(key);
            }
        }
    }

    private static List<String> memberIds(Object value) {
        List<String> out = new ArrayList<String>();
        if (value instanceof Map) {
            out.add(string(((Map) value).get("value")));
        } else if (value instanceof List) {
            for (Object o : (List) value) {
                if (o instanceof Map) {
                    out.add(string(((Map) o).get("value")));
                }
            }
        }
        return out;
    }

    // ---- discovery

    @GetMapping(ROOT + "/ServiceProviderConfig")
    public HttpServer.Response serviceProviderConfig(
            @RequestHeader(value = "Authorization", required = false) String auth) {
        if (!authorized(auth)) {
            return refused();
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one("urn:ietf:params:scim:schemas:core:2.0:ServiceProviderConfig"));
        out.put("patch", supported(true));
        out.put("bulk", supported(false));
        out.put("filter", supported(true));
        out.put("changePassword", supported(false));
        out.put("sort", supported(false));
        out.put("etag", supported(false));
        Map<String, Object> scheme = new LinkedHashMap<String, Object>();
        scheme.put("type", "oauthbearertoken");
        scheme.put("name", "Bearer token");
        scheme.put("description", "The token set as office.scim.token");
        List<Object> schemes = new ArrayList<Object>();
        schemes.add(scheme);
        out.put("authenticationSchemes", schemes);
        return json(200, out);
    }

    @GetMapping(ROOT + "/ResourceTypes")
    public HttpServer.Response resourceTypes(
            @RequestHeader(value = "Authorization", required = false) String auth) {
        if (!authorized(auth)) {
            return refused();
        }
        List<Object> out = new ArrayList<Object>();
        out.add(resourceType("User", "/Users", USER_SCHEMA));
        out.add(resourceType("Group", "/Groups", GROUP_SCHEMA));
        return json(200, list(out));
    }

    @GetMapping(ROOT + "/Schemas")
    public HttpServer.Response schemas(@RequestHeader(value = "Authorization", required = false) String auth) {
        if (!authorized(auth)) {
            return refused();
        }
        List<Object> out = new ArrayList<Object>();
        out.add(schema(USER_SCHEMA, "User", "userName", "active"));
        out.add(schema(GROUP_SCHEMA, "Group", "displayName", "members"));
        return json(200, list(out));
    }

    private static Map<String, Object> resourceType(String name, String endpoint, String schema) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one("urn:ietf:params:scim:schemas:core:2.0:ResourceType"));
        out.put("id", name);
        out.put("name", name);
        out.put("endpoint", endpoint);
        out.put("schema", schema);
        return out;
    }

    private static Map<String, Object> schema(String id, String name, String... attributes) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one("urn:ietf:params:scim:schemas:core:2.0:Schema"));
        out.put("id", id);
        out.put("name", name);
        List<Object> attrs = new ArrayList<Object>();
        for (String a : attributes) {
            Map<String, Object> attr = new LinkedHashMap<String, Object>();
            attr.put("name", a);
            attr.put("type", "active".equals(a) ? "boolean" : "members".equals(a) ? "complex" : "string");
            attr.put("multiValued", "members".equals(a));
            attr.put("required", !"active".equals(a) && !"members".equals(a));
            attrs.add(attr);
        }
        out.put("attributes", attrs);
        return out;
    }

    private static Map<String, Object> supported(boolean yes) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("supported", yes);
        if (yes) {
            out.put("maxResults", 1000);
        }
        return out;
    }

    // ---- rendering and parsing

    private static Map<String, Object> user(ScimUser row) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one(USER_SCHEMA));
        out.put("id", row.getId());
        out.put("userName", row.getLogin());
        out.put("active", row.isActive());
        out.put("meta", meta("User", "/Users/" + row.getId()));
        return out;
    }

    private Map<String, Object> group(ScimGroup g) throws IOException {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one(GROUP_SCHEMA));
        out.put("id", g.getId());
        out.put("displayName", g.getDisplayName());
        List<Object> list = new ArrayList<Object>();
        for (GroupMember m : members.findByGroupId(g.getId())) {
            List<ScimUser> u = scimUsers.findByLogin(m.getUsername());
            if (!u.isEmpty()) {
                Map<String, Object> ref = new LinkedHashMap<String, Object>();
                ref.put("value", u.get(0).getId());
                ref.put("display", m.getUsername());
                list.add(ref);
            }
        }
        out.put("members", list);
        out.put("meta", meta("Group", "/Groups/" + g.getId()));
        return out;
    }

    private static Map<String, Object> meta(String type, String location) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("resourceType", type);
        out.put("location", ROOT + location);
        return out;
    }

    private static Map<String, Object> list(List<Object> resources) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one(LIST_SCHEMA));
        out.put("totalResults", resources.size());
        out.put("startIndex", 1);
        out.put("itemsPerPage", resources.size());
        out.put("Resources", resources);
        return out;
    }

    private static List<Object> one(String s) {
        List<Object> out = new ArrayList<Object>();
        out.add(s);
        return out;
    }

    private static List operations(String body) throws IOException {
        Object ops = Json.parseObject(body).get("Operations");
        return ops instanceof List ? (List) ops : new ArrayList<Object>();
    }

    /// `attr eq "value"` as the attribute folded to lower case and the value, or
    /// empty for no filter. Anything else is refused by the caller.
    static String[] filter(String filter) {
        if (filter == null || filter.trim().length() == 0) {
            return new String[0];
        }
        String f = filter.trim();
        int sp = f.indexOf(' ');
        String value = quoted(f);
        if (sp < 1 || value == null || !f.regionMatches(true, sp, " eq ", 0, 4)) {
            return new String[] {"", ""};
        }
        return new String[] {lower(f.substring(0, sp)), value};
    }

    /// The text between the first pair of double quotes, or null.
    static String quoted(String s) {
        int a = s.indexOf('"');
        int b = a < 0 ? -1 : s.indexOf('"', a + 1);
        return b < 0 ? null : s.substring(a + 1, b);
    }

    private static boolean isFalse(Object value) {
        return Boolean.FALSE.equals(value) || value instanceof String && "false".equalsIgnoreCase((String) value);
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : "";
    }

    private static String lower(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int iter = 0; iter < s.length(); iter++) {
            char c = s.charAt(iter);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return out.toString();
    }

    private static HttpServer.Response json(int status, Object value) {
        return new HttpServer.Response(status, CONTENT, Json.write(value).getBytes(StandardCharsets.UTF_8));
    }

    private static HttpServer.Response error(int status, String detail) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("schemas", one(ERROR_SCHEMA));
        out.put("status", String.valueOf(status));
        out.put("detail", detail);
        return json(status, out);
    }
}
