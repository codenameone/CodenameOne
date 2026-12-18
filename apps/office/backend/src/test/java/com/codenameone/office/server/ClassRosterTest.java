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
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Privacy;
import com.codenameone.office.server.scim.GroupMember;
import com.codenameone.office.server.scim.GroupMemberRepository;
import com.codenameone.office.server.scim.ScimGroup;
import com.codenameone.office.server.scim.ScimGroupRepository;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

/// The class roster a Classroom student's nearby picker is limited to, the
/// share list a student sees under the minimal profile, and where the tests'
/// blobs go.
@BackendTest
class ClassRosterTest {
    private static final String ADMIN = "root-roster@office.test";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private ScimGroupRepository groups;
    @Autowired
    private GroupMemberRepository members;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private void group(String name, String... users) throws Exception {
        String id = "g" + System.nanoTime();
        ScimGroup g = new ScimGroup();
        g.setId(id);
        g.setDisplayName(name);
        groups.save(g);
        for (String u : users) {
            GroupMember m = new GroupMember();
            m.setId(id + "/" + u);
            m.setGroupId(id);
            m.setUsername(u);
            members.save(m);
        }
    }

    private static String preset(String group, boolean minimal) {
        return "{\"preset\":\"custom\",\"studentGroup\":\"" + group + "\",\"studentPublicLinks\":true,"
                + "\"studentAi\":\"server\",\"staffAi\":\"cloud\",\"studentExport\":true,"
                + "\"studentPrint\":true,\"watermark\":false,\"dlp\":\"off\",\"minimalProfile\":" + minimal + ","
                + "\"classOnlyNearby\":true,\"staffViewSubmissions\":false,\"student\":false}";
    }

    private String create(String owner) throws Exception {
        String data = Base64.getEncoder().encodeToString("essay".getBytes(StandardCharsets.ISO_8859_1));
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Roster\",\"data\":\"" + data + "\"}"), owner)));
        return "/api/documents/" + made.get("id");
    }

    private List<String> roster(String who) throws Exception {
        List<String> out = new ArrayList<String>();
        for (Object o : (List) Json.parse(Http.body(mvc, as(get("/api/privacy/roster"), who)))) {
            out.add((String) ((Map) o).get("value"));
        }
        return out;
    }

    @Test
    void aStudentsRosterIsTheirClassNotTheWholeSchool() throws Exception {
        String kim = Http.account(accounts, "kim-roster");
        String lee = Http.account(accounts, "lee-roster");
        String max = Http.account(accounts, "max-roster");
        String teacher = Http.account(accounts, "teach-roster");
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset("pupils-roster", false)))));
        group("pupils-roster", kim, lee, max);
        group("Class 7B", teacher, kim, lee);
        List<String> r = roster(kim);
        assertTrue(r.contains(lee) && r.contains(teacher), r.toString());
        assertFalse(r.contains(max), "the student group is not a class: " + r);
        assertFalse(r.contains(kim), "the caller is not their own classmate");
        assertTrue(roster(max).isEmpty(), roster(max).toString());
    }

    /// A non-admin's roster names only people who share one of their classes, and
    /// the policy every client reads names nobody: neither reveals other accounts.
    @Test
    void theRosterAndThePolicyRevealNothingAboutOthersToANonAdmin() throws Exception {
        String loner = Http.account(accounts, "loner-roster");
        String a = Http.account(accounts, "pair-a-roster");
        String b = Http.account(accounts, "pair-b-roster");
        group("Pair roster", a, b);
        assertTrue(roster(loner).isEmpty(), "someone in no class sees nobody: " + roster(loner));
        assertEquals(List.of(b), roster(a), "a class member sees only their class");
        // the policy is read by every client; it carries settings, not people
        String policy = Http.body(mvc, as(get("/api/policy"), loner));
        assertFalse(policy.indexOf('@') >= 0, "the policy names an account: " + policy);
        String audit = Http.body(mvc, as(get("/api/audit"), loner));
        assertFalse(audit.indexOf(a) >= 0 || audit.indexOf(ADMIN) >= 0, "the audit log leaked: " + audit);
        assertEquals(403, status(mvc, as(get("/api/audit"), loner)));
    }

    @Test
    void aStudentSeesOtherStudentsMaskedOnTheShareList() throws Exception {
        String owner = Http.account(accounts, "own-mask");
        String sam = Http.account(accounts, "sam-mask");
        String ana = Http.account(accounts, "ana-mask");
        String staff = Http.account(accounts, "staff-mask");
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset("pupils-mask", true)))));
        group("pupils-mask", sam, ana);
        String base = create(owner);
        for (String who : new String[] {sam, ana, staff}) {
            assertEquals(200, status(mvc, as(json(put(base + "/shares"),
                    "{\"username\":\"" + who + "\",\"role\":\"reader\"}"), owner)));
        }
        String seen = Http.body(mvc, as(get(base + "/shares"), sam));
        assertTrue(seen.contains(sam) && seen.contains(staff) && seen.contains(Privacy.HIDDEN_STUDENT), seen);
        assertFalse(seen.contains(ana), seen);
        // and GraphQL answers what REST answers, not the list behind it
        String id = base.substring(base.lastIndexOf('/') + 1);
        String query = "{\"query\":\"{ document(id: \\\"" + id + "\\\") { members { username } } }\"}";
        String overGraphQl = Http.body(mvc, as(json(post("/api/graphql"), query), sam));
        assertTrue(overGraphQl.contains(staff), overGraphQl);
        assertFalse(overGraphQl.contains(ana), overGraphQl);
        String ownerSees = Http.body(mvc, as(get(base + "/shares"), owner));
        assertTrue(ownerSees.contains(ana), ownerSees);
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset("pupils-mask", false)))));
    }

    private static boolean holdsFile(File dir) {
        File[] all = dir.listFiles();
        if (all == null) {
            return false;
        }
        for (File f : all) {
            if (f.isFile() || holdsFile(f)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void testBlobsGoUnderTargetNotTheSourceTree() throws Exception {
        create(Http.account(accounts, "blob-roster"));
        assertFalse(holdsFile(new File("data")), "a test wrote content into the source tree");
    }
}
