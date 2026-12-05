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
package com.codenameone.office.server;

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.api.MemberDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.scim.GroupDirectory;
import com.codenameone.office.server.scim.Groups;
import com.codenameone.office.server.workflow.ApprovalChain;
import com.codenameone.office.server.workflow.LtiTool;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The group model: many groups per person, hierarchy, every way of joining
/// ending in the same membership, and the consumers reading it.
@BackendTest
class GroupsTest {
    private static final String ADMIN = "root-groups@office.test";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Groups groups;
    @Autowired
    private GroupDirectory directory;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private String create(String name, String kind, String parent, String preset) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, admin(json(post("/api/groups"), "{\"name\":\"" + name
                + "\",\"kind\":\"" + kind + "\",\"parentId\":\"" + parent + "\",\"policyPreset\":\"" + preset
                + "\"}"))));
        return (String) made.get("id");
    }

    private int adminAssign(String group, String user, String role) throws Exception {
        return status(mvc, admin(json(put("/api/groups/" + group + "/members"),
                "{\"username\":\"" + user + "\",\"role\":\"" + role + "\"}")));
    }

    private Map report(MockRequestBuilder r) throws Exception {
        return Json.parseObject(Http.body(mvc, r));
    }

    private static int n(Map m, String key) {
        return ((Number) m.get(key)).intValue();
    }

    @Test
    void aPersonInSeveralGroupsIsInEach() throws Exception {
        String kim = Http.account(accounts, "kim-multi");
        String math = create("Math multi", "class", "", "");
        String art = create("Art multi", "class", "", "");
        assertEquals(200, adminAssign(math, kim, "member"));
        assertEquals(200, adminAssign(art, kim, "lead"));
        List<String> mine = groups.groupsOf(kim);
        assertTrue(mine.contains(math) && mine.contains(art), mine.toString());
        assertTrue(groups.isMember("Art multi#lead", kim));
        assertFalse(groups.isMember("Math multi#lead", kim), "a member is not a lead");
        String listed = Http.body(mvc, as(get("/api/groups"), kim));
        assertTrue(listed.contains("Math multi") && listed.contains("Art multi"), listed);
        assertTrue(ApprovalChain.isAssignee("group:Art multi#lead", kim, r -> false, g -> {
            try {
                return groups.isMember(g, kim);
            } catch (java.io.IOException e) {
                return false;
            }
        }));
    }

    @Test
    void aClassInheritsItsSchoolsPolicy() throws Exception {
        String pupil = Http.account(accounts, "pupil-inherit");
        String school = create("School inherit", "school", "", "school");
        String grade = create("Grade inherit", "grade", school, "");
        String cls = create("Class inherit", "class", grade, "");
        assertEquals(200, adminAssign(cls, pupil, "member"));
        assertEquals("school", groups.presetFor(pupil));
        assertEquals("school", Json.parseObject(Http.body(mvc, as(get("/api/privacy"), pupil))).get("preset"));
        assertEquals(400, status(mvc, admin(json(put("/api/groups/" + school), "{\"name\":\"x\",\"kind\":"
                + "\"school\",\"parentId\":\"" + cls + "\",\"policyPreset\":\"school\"}"))), "no cycles");
    }

    @Test
    void csvImportIsIdempotentAndDryRunChangesNothing() throws Exception {
        String a = Http.account(accounts, "a-csv");
        String b = Http.account(accounts, "b-csv");
        String g = create("Csv class", "class", "", "");
        String csv = "Email,Role,External_Id\\n" + a + ",member,s-1\\n\\\"" + b + "\\\",lead,s-2\\nnobody@x.test,,s-9\\n";
        String body = "{\"csv\":\"" + csv + "\",\"dryRun\":true}";
        Map dry = report(admin(json(post("/api/groups/" + g + "/import"), body)));
        assertEquals(2, n(dry, "added"));
        assertTrue(groups.membersOf(g).isEmpty(), "a dry run writes nothing");
        Map first = report(admin(json(post("/api/groups/" + g + "/import"), body.replace("true", "false"))));
        assertEquals(2, n(first, "added"));
        assertEquals(1, ((List) first.get("unknown")).size());
        Map again = report(admin(json(post("/api/groups/" + g + "/import"), body.replace("true", "false"))));
        assertEquals(0, n(again, "added"));
        assertEquals(0, n(again, "changed"));
        assertEquals(2, n(again, "unchanged"));
        assertTrue(groups.isLead(g, b));
    }

    @Test
    void ltiSyncFollowsTheExternalIdWhenTheUsernameChanges() throws Exception {
        String old = Http.account(accounts, "old-lti");
        String renamed = Http.account(accounts, "new-lti");
        String gone = Http.account(accounts, "gone-lti");
        String g = create("Lti course", "class", "", "");
        report(admin(json(post("/api/groups/" + g + "/lti-sync"), "{\"members\":[{\"username\":\"" + old
                + "\",\"externalId\":\"sub-1\",\"role\":\"member\"},{\"username\":\"" + gone
                + "\",\"externalId\":\"sub-2\",\"role\":\"member\"}]}")));
        assertTrue(groups.membersOf(g).contains(old));
        Map r = report(admin(json(post("/api/groups/" + g + "/lti-sync"), "{\"members\":[{\"username\":\""
                + renamed + "\",\"externalId\":\"sub-1\",\"role\":\"member\"}]}")));
        List<String> now = groups.membersOf(g);
        assertEquals(Arrays.asList(renamed), now);
        assertEquals(1, n(r, "changed"));
        assertEquals(1, n(r, "removed"));
    }

    @Test
    void invitesExpireAndCanNeedApproval() throws Exception {
        String lead = Http.account(accounts, "lead-inv");
        String joiner = Http.account(accounts, "join-inv");
        String late = Http.account(accounts, "late-inv");
        String g = create("Invite team", "team", "", "");
        assertEquals(200, adminAssign(g, lead, "lead"));
        Map code = Json.parseObject(Http.body(mvc, as(json(post("/api/groups/" + g + "/invites"), "{}"), lead)));
        assertEquals("joined", Json.parseObject(Http.body(mvc, as(json(post("/api/groups/join"),
                "{\"value\":\"" + code.get("code") + "\"}"), joiner))).get("value"));
        assertTrue(groups.membersOf(g).contains(joiner));
        Map expired = Json.parseObject(Http.body(mvc, as(json(post("/api/groups/" + g + "/invites"),
                "{\"expiresAt\":1000}"), lead)));
        assertEquals(410, status(mvc, as(json(post("/api/groups/join"), "{\"value\":\"" + expired.get("code")
                + "\"}"), late)));
        assertFalse(groups.membersOf(g).contains(late));
        Map gated = Json.parseObject(Http.body(mvc, as(json(post("/api/groups/" + g + "/invites"),
                "{\"approval\":true}"), lead)));
        assertEquals("pending", Json.parseObject(Http.body(mvc, as(json(post("/api/groups/join"),
                "{\"value\":\"" + gated.get("code") + "\"}"), late))).get("value"));
        assertFalse(groups.membersOf(g).contains(late));
        assertEquals(200, status(mvc, as(json(post("/api/groups/" + g + "/requests/decide"),
                "{\"value\":\"" + late + ":approve\"}"), lead)));
        assertTrue(groups.membersOf(g).contains(late));
    }

    @Test
    void selfEnrolmentWaitsForALeadAndOnlyLeadsManage() throws Exception {
        String lead = Http.account(accounts, "lead-self");
        String pupil = Http.account(accounts, "pupil-self");
        String other = Http.account(accounts, "other-self");
        String g = create("Self class", "class", "", "");
        assertEquals(200, adminAssign(g, lead, "lead"));
        assertEquals(200, adminAssign(g, other, "member"));
        assertEquals(200, status(mvc, as(post("/api/groups/" + g + "/requests"), pupil)));
        assertFalse(groups.membersOf(g).contains(pupil));
        assertEquals(403, status(mvc, as(json(post("/api/groups/" + g + "/requests/decide"),
                "{\"value\":\"" + pupil + ":approve\"}"), other)), "a member cannot decide");
        assertEquals(403, status(mvc, as(json(put("/api/groups/" + g + "/members"),
                "{\"username\":\"" + pupil + "\",\"role\":\"lead\"}"), other)), "a member cannot assign");
        assertEquals(403, status(mvc, as(json(post("/api/groups"), "{\"name\":\"rogue\"}"), lead)));
        assertEquals(200, status(mvc, as(json(post("/api/groups/" + g + "/requests/decide"),
                "{\"value\":\"" + pupil + ":approve\"}"), lead)));
        assertTrue(groups.membersOf(g).contains(pupil));
    }

    @Test
    void anOidcSignInAppliesTheConfiguredGroupsClaim() throws Exception {
        String user = Http.account(accounts, "user-oidc-claim");
        String ops = create("Ops oidc", "division", "", "");
        Map<String, Object> claims = new java.util.HashMap<String, Object>();
        claims.put("roles", Arrays.asList("Ops oidc", "NoSuchGroup"));
        // a different claim name is configured: nothing happens
        FederatedSignIn.syncGroups(directory, "groups", user, claims);
        assertFalse(groups.groupsOf(user).contains(ops));
        FederatedSignIn.syncGroups(directory, "roles", user, claims);
        assertTrue(groups.groupsOf(user).contains(ops));
        assertEquals(GroupDirectory.OIDC, groups.details(ops, user).getSource());
        // a sign-in without the claim leaves memberships alone; an empty one clears them
        FederatedSignIn.syncGroups(directory, "roles", user, new java.util.HashMap<String, Object>());
        assertTrue(groups.groupsOf(user).contains(ops));
        claims.put("roles", "");
        FederatedSignIn.syncGroups(directory, "roles", user, claims);
        assertFalse(groups.groupsOf(user).contains(ops));
        assertEquals(Arrays.asList("a", "b", "c"), FederatedSignIn.claimedGroups("a, b c"));
    }

    @Test
    void identityProviderClaimsAddAndRemoveTheirOwnMemberships() throws Exception {
        String user = Http.account(accounts, "user-claims");
        String sales = create("Sales claims", "division", "", "");
        String eng = create("Eng claims", "division", "", "");
        assertEquals(200, adminAssign(eng, user, "member"));
        directory.applyClaims(user, Arrays.asList("Sales claims"));
        assertTrue(groups.groupsOf(user).contains(sales));
        directory.applyClaims(user, new ArrayList<String>());
        List<String> after = groups.groupsOf(user);
        assertFalse(after.contains(sales), "an unclaimed claim membership goes");
        assertTrue(after.contains(eng), "an assigned membership stays");
    }

    @Test
    void sharingWithAGroupGrantsMembersAndRevokesOnLeave() throws Exception {
        String owner = Http.account(accounts, "own-gshare");
        String kim = Http.account(accounts, "kim-gshare");
        String g = create("Share team", "team", "", "");
        assertEquals(200, adminAssign(g, kim, "member"));
        String data = Base64.getEncoder().encodeToString("plan".getBytes(StandardCharsets.ISO_8859_1));
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Plan\",\"data\":\"" + data + "\"}"), owner)));
        String doc = "/api/documents/" + made.get("id");
        assertEquals(200, status(mvc, as(json(put(doc + "/shares"),
                "{\"username\":\"group:Share team\",\"role\":\"reader\"}"), owner)));
        assertEquals(200, status(mvc, as(get(doc + "/content"), kim)));
        assertEquals(200, status(mvc, as(json(post("/api/groups/" + g + "/members/remove"),
                "{\"value\":\"" + kim + "\"}"), kim)), "a member may leave");
        assertTrue(status(mvc, as(get(doc + "/content"), kim)) >= 400, "leaving revokes the share");
    }

    @Test
    void anArchivedGroupGrantsNothing() throws Exception {
        String kim = Http.account(accounts, "kim-arch");
        String g = create("Archived class", "class", "", "");
        assertEquals(200, adminAssign(g, kim, "member"));
        assertEquals(200, status(mvc, admin(json(put("/api/groups/" + g),
                "{\"kind\":\"class\",\"archived\":true}"))));
        assertFalse(groups.groupsOf(kim).contains(g));
        assertFalse(groups.isMember("Archived class", kim));
    }

    @Test
    void sourcesKeepTheirOwnLinksAndThePersonLeavesWithTheLast() throws Exception {
        String kim = Http.account(accounts, "kim-sources");
        String lee = Http.account(accounts, "lee-sources");
        String g = create("Sources class", "class", "", "");
        assertEquals(200, adminAssign(g, kim, "lead"));
        String body = "{\"csv\":\"email,external_id\\n" + kim + ",s-k\\n" + lee + ",s-l\\n\",\"dryRun\":false}";
        report(admin(json(post("/api/groups/" + g + "/import"), body)));
        assertTrue(directory.sourcesOf(g, kim).contains(GroupDirectory.ADMIN), "a re-import keeps the admin link");
        assertTrue(directory.sourcesOf(g, kim).contains(GroupDirectory.CSV));
        directory.applyClaims(kim, Arrays.asList("Sources class"));
        report(admin(json(post("/api/groups/" + g + "/lti-sync"), "{\"members\":[{\"username\":\"" + kim
                + "\",\"externalId\":\"sub-k\",\"role\":\"lead\"},{\"username\":\"" + lee
                + "\",\"externalId\":\"sub-l\",\"role\":\"member\"}]}")));
        assertEquals(4, directory.sourcesOf(g, kim).size(), directory.sourcesOf(g, kim).toString());
        directory.applyClaims(kim, new ArrayList<String>());
        Map r = report(admin(json(post("/api/groups/" + g + "/lti-sync"), "{\"members\":[]}")));
        assertEquals(2, n(r, "removed"));
        List<String> now = groups.membersOf(g);
        assertTrue(now.contains(kim) && now.contains(lee), "admin and csv links still hold: " + now);
        assertEquals(Arrays.asList(GroupDirectory.ADMIN, GroupDirectory.CSV), directory.sourcesOf(g, kim));
        assertEquals(Arrays.asList(GroupDirectory.CSV), directory.sourcesOf(g, lee));
        assertTrue(groups.isLead(g, kim));
        assertEquals(200, status(mvc, admin(json(post("/api/groups/" + g + "/members/remove"),
                "{\"value\":\"" + kim + "\"}"))));
        assertFalse(groups.membersOf(g).contains(kim), "an explicit removal removes the person");
        assertTrue(directory.sourcesOf(g, kim).isEmpty());
    }

    @Test
    void aTargetNamingAGradeReachesEveryClassUnderIt() throws Exception {
        String owner = Http.account(accounts, "own-grade");
        String pupil = Http.account(accounts, "pupil-grade");
        String other = Http.account(accounts, "other-grade");
        String school = create("School reach", "school", "", "");
        String grade = create("Grade reach", "grade", school, "");
        String cls = create("Class reach", "class", grade, "");
        String elsewhere = create("Class elsewhere", "class", "", "");
        assertEquals(200, adminAssign(cls, pupil, "member"));
        assertEquals(200, adminAssign(elsewhere, other, "member"));
        assertEquals(Arrays.asList(pupil), groups.membersUnder(school));
        assertTrue(groups.reachedBy(pupil).contains(grade));
        String data = Base64.getEncoder().encodeToString("task".getBytes(StandardCharsets.ISO_8859_1));
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Task\",\"data\":\"" + data + "\"}"), owner)));
        String doc = "/api/documents/" + made.get("id");
        assertEquals(200, status(mvc, as(json(put(doc + "/shares"),
                "{\"username\":\"group:Grade reach\",\"role\":\"reader\"}"), owner)));
        assertEquals(200, status(mvc, as(get(doc + "/content"), pupil)), "a grade's assignment reaches its class");
        assertTrue(status(mvc, as(get(doc + "/content"), other)) >= 400);
        assertTrue(Http.body(mvc, as(get("/api/documents"), pupil)).contains("Task"));
        status(mvc, admin(json(put("/api/groups/" + grade),
                "{\"name\":\"Grade reach\",\"kind\":\"grade\",\"parentId\":\"" + school + "\",\"archived\":true}")));
        assertTrue(groups.membersUnder(school).isEmpty(), "an archived grade reaches nobody below it");
    }

    @Test
    void theReachEndpointListsEveryActiveMemberUnderAGrade() throws Exception {
        String pupil = Http.account(accounts, "pupil-reach");
        String teacher = Http.account(accounts, "teacher-reach");
        String outsider = Http.account(accounts, "outsider-reach");
        String school = create("School reachep", "school", "", "");
        String grade = create("Grade reachep", "grade", school, "");
        String cls = create("Class reachep", "class", grade, "");
        String old = create("Class archived reachep", "class", grade, "");
        assertEquals(200, adminAssign(cls, pupil, "member"));
        assertEquals(200, adminAssign(grade, teacher, "lead"));
        assertEquals(200, adminAssign(old, outsider, "member"));
        status(mvc, admin(json(put("/api/groups/" + old),
                "{\"name\":\"Class archived reachep\",\"kind\":\"class\",\"parentId\":\"" + grade
                        + "\",\"archived\":true}")));
        String body = Http.body(mvc, as(get("/api/groups/" + grade + "/reach"), teacher));
        assertTrue(body.contains(pupil) && body.contains(teacher), body);
        assertFalse(body.contains(outsider), "an archived class under the grade is left out: " + body);
        assertEquals(403, status(mvc, as(get("/api/groups/" + grade + "/reach"), outsider)));
        assertEquals(404, status(mvc, admin(get("/api/groups/nope-reach/reach"))));
    }

    @Test
    void anNrpsRosterSyncsByExternalIdAcrossARename() throws Exception {
        String before = Http.account(accounts, "before-nrps");
        String after = Http.account(accounts, "after-nrps");
        String g = create("Nrps course", "class", "", "");
        KeyPairGenerator kg = KeyPairGenerator.getInstance("RSA");
        kg.initialize(2048);
        Jwk key = AuthorizationServerKeys.usable(Jwk.ofPrivateKey(kg.generateKeyPair().getPrivate().getEncoded()),
                "tool");
        String[] email = {before};
        List<String> asked = new ArrayList<String>();
        LtiTool tool = new LtiTool(key, "office-tool", new LtiTool.Http() {
            @Override
            public LtiTool.Reply post(String url, List<String> headers, byte[] body) {
                return new LtiTool.Reply(200, "{\"access_token\":\"t-1\"}");
            }

            @Override
            public LtiTool.Reply get(String url, List<String> headers) {
                asked.add(url + " " + String.join("|", headers));
                return new LtiTool.Reply(200, "{\"members\":[{\"user_id\":\"nrps-1\",\"email\":\"" + email[0]
                        + "\",\"status\":\"Active\",\"roles\":[\"http://purl.imsglobal.org/vocab/lis/v2/"
                        + "membership#Learner\"]},{\"user_id\":\"nrps-2\",\"status\":\"Inactive\"}]}");
            }
        });
        List<MemberDto> first = tool.roster("https://lms.test/token", "https://lms.test/nrps");
        assertEquals(1, first.size());
        assertEquals("nrps-1", first.get(0).externalId());
        assertTrue(asked.get(0).contains("Bearer t-1") && asked.get(0).contains(LtiTool.ROSTER_TYPE));
        report(admin(json(post("/api/groups/" + g + "/lti-sync"), rosterJson(first))));
        assertEquals(Arrays.asList(before), groups.membersOf(g));
        email[0] = after;
        Map r = report(admin(json(post("/api/groups/" + g + "/lti-sync"),
                rosterJson(tool.roster("https://lms.test/token", "https://lms.test/nrps")))));
        assertEquals(Arrays.asList(after), groups.membersOf(g), "the renamed member stays matched");
        assertEquals(1, n(r, "changed"));
        assertEquals(Arrays.asList(GroupDirectory.LTI), directory.sourcesOf(g, after));
    }

    private static String rosterJson(List<MemberDto> roster) {
        StringBuilder b = new StringBuilder("{\"members\":[");
        for (int i = 0; i < roster.size(); i++) {
            MemberDto m = roster.get(i);
            b.append(i == 0 ? "" : ",").append("{\"username\":\"").append(m.username())
                    .append("\",\"externalId\":\"").append(m.externalId()).append("\",\"role\":\"")
                    .append(m.role()).append("\"}");
        }
        return b.append("]}").toString();
    }
}
