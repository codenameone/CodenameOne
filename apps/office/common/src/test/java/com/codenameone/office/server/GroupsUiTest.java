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

import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codename1.util.OnComplete;
import com.codenameone.office.api.GroupDto;
import com.codenameone.office.api.GroupInviteDto;
import com.codenameone.office.api.GroupsApi;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.MemberDto;
import com.codenameone.office.api.RosterDto;
import com.codenameone.office.api.RosterReportDto;
import com.codenameone.office.commands.Ask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The groups screens drive the API the way the server expects: the tree is in
/// hierarchy order, a CSV import is previewed before it is applied, join
/// requests are decided by name, and a refusal is shown.
public class GroupsUiTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static GroupDto group(String id, String name, String parent, boolean archived, String role) {
        return new GroupDto(id, name, "class", parent, archived, 0L, 0L, "", "", role);
    }

    @Test
    public void theListIsATreeWithKindRoleAndArchived() {
        List<GroupDto> all = Arrays.asList(group("c", "Biology 1", "s", false, "lead"),
                group("s", "Science", "", false, ""), group("x", "Old class", "", true, "member"),
                group("loop", "Loop", "loop", false, ""));
        List<GroupDto> t = GroupsUi.tree(all);
        assertEquals("s", t.get(0).id());
        assertEquals("c", t.get(1).id());
        assertEquals(4, t.size());
        assertEquals("    Biology 1 (class) - lead", GroupsUi.describe(t.get(1), all));
        assertEquals("Old class (class) - member, archived", GroupsUi.describe(group("x", "Old class", "", true,
                "member"), all));
        assertEquals("pat - lead, from scim", GroupsUi.describe(new MemberDto("pat", "lead", "scim", "", 0L, 0L)));
    }

    @Test
    public void aCsvImportIsPreviewedThenApplied() {
        Stub api = new Stub();
        Script s = new Script().values("email,role\npat@school.example,member").choices(0);
        Ask.setAnswers(s);
        new GroupsUi(api).importCsv("g1");
        assertEquals(2, api.imports.size());
        assertTrue(api.imports.get(0).dryRun());
        assertEquals(false, api.imports.get(1).dryRun());
        assertTrue(s.told.get(0).startsWith("Added 1"), s.told.toString());

        // declining the preview applies nothing
        Stub api2 = new Stub();
        Ask.setAnswers(new Script().values("email\nx@y.example").choices(1));
        new GroupsUi(api2).importCsv("g1");
        assertEquals(1, api2.imports.size());
    }

    @Test
    public void requestsAreDecidedByNameAndMembersAddedAndRemoved() {
        Stub api = new Stub();
        api.pending = Arrays.asList(new MemberDto("avi", "member", "invite", "", 0L, 0L),
                new MemberDto("bo", "member", "request", "", 0L, 0L));
        Ask.setAnswers(new Script().choices(0, 1));
        new GroupsUi(api).requests("g1");
        assertEquals(Arrays.asList("avi:approve", "bo:deny"), api.decisions);

        Ask.setAnswers(new Script().values("kim").choices(1));
        new GroupsUi(api).add("g1");
        assertEquals("lead", api.assigned.get(0).role());
        assertEquals("kim", api.assigned.get(0).username());

        api.members = Collections.singletonList(new MemberDto("kim", "lead", "admin", "", 0L, 0L));
        Ask.setAnswers(new Script().choices(0, 0));
        new GroupsUi(api).remove("g1");
        assertEquals(Collections.singletonList("kim"), api.removed);
    }

    @Test
    public void joiningWithACodeAndARefusalAreTold() {
        Stub api = new Stub();
        api.joinAnswer = "pending";
        Script s = new Script().values("ABC123");
        Ask.setAnswers(s);
        new GroupsUi(api).join();
        assertEquals("ABC123", api.joinedWith);
        assertTrue(s.told.get(0).contains("approve"));

        api.code = 403;
        Script s2 = new Script();
        Ask.setAnswers(s2);
        new GroupsUi(api).list();
        assertTrue(s2.told.get(0).contains("refused (403)"));

        api.code = 200;
        Script s3 = new Script().choices(0);
        Ask.setAnswers(s3);
        new GroupsUi(api).invite("g1");
        assertTrue(api.invite.approval() == false && s3.told.get(0).contains("INV-1"));
    }

    static final class Script implements Ask.Answers {
        final ArrayDeque<String> values = new ArrayDeque<String>();
        final ArrayDeque<Integer> choices = new ArrayDeque<Integer>();
        final List<String> told = new ArrayList<String>();

        Script values(String... v) {
            values.addAll(Arrays.asList(v));
            return this;
        }

        Script choices(Integer... c) {
            choices.addAll(Arrays.asList(c));
            return this;
        }

        @Override
        public String value(String title) {
            return values.poll();
        }

        @Override
        public int choice(String title, String[] labels) {
            Integer c = choices.poll();
            return c == null ? -1 : c;
        }

        @Override
        public void told(String title, String text) {
            told.add(text);
        }
    }

    public static final class Stub implements GroupsApi {
        public List<LabelDto> reached = new ArrayList<LabelDto>();
        public String reachedFor;
        public int code = 200;
        final List<RosterDto> imports = new ArrayList<RosterDto>();
        final List<String> decisions = new ArrayList<String>();
        final List<MemberDto> assigned = new ArrayList<MemberDto>();
        final List<String> removed = new ArrayList<String>();
        List<MemberDto> pending = new ArrayList<MemberDto>();
        List<MemberDto> members = new ArrayList<MemberDto>();
        String joinAnswer = "joined";
        String joinedWith;
        GroupInviteDto invite;

        private <T> void answer(OnComplete<Response<T>> cb, T body) {
            cb.completed(TestResponses.of(code, code == 200 ? body : null));
        }

        @Override
        public void groups(OnComplete<Response<List<GroupDto>>> callback) {
            answer(callback, Collections.singletonList(group("g1", "Biology", "", false, "lead")));
        }

        @Override
        public void create(GroupDto group, OnComplete<Response<GroupDto>> callback) {
            answer(callback, group);
        }

        @Override
        public void update(String id, GroupDto group, OnComplete<Response<GroupDto>> callback) {
            answer(callback, group);
        }

        @Override
        public void members(String id, OnComplete<Response<List<MemberDto>>> callback) {
            answer(callback, members);
        }

        @Override
        public void reach(String id, OnComplete<Response<List<LabelDto>>> callback) {
            reachedFor = id;
            answer(callback, reached);
        }

        @Override
        public void assign(String id, MemberDto member, OnComplete<Response<MemberDto>> callback) {
            assigned.add(member);
            answer(callback, member);
        }

        @Override
        public void remove(String id, LabelDto username, OnComplete<Response<LabelDto>> callback) {
            removed.add(username.value());
            answer(callback, new LabelDto("removed"));
        }

        @Override
        public void importRoster(String id, RosterDto roster, OnComplete<Response<RosterReportDto>> callback) {
            imports.add(roster);
            answer(callback, new RosterReportDto(1, 0, 0, 0, new ArrayList<String>(), roster.dryRun()));
        }

        @Override
        public void ltiSync(String id, RosterDto roster, OnComplete<Response<RosterReportDto>> callback) {
            answer(callback, new RosterReportDto(0, 0, 0, 0, new ArrayList<String>(), roster.dryRun()));
        }

        @Override
        public void invite(String id, GroupInviteDto in, OnComplete<Response<GroupInviteDto>> callback) {
            invite = in;
            answer(callback, new GroupInviteDto("INV-1", id, in.role(), 1L, in.approval()));
        }

        @Override
        public void join(LabelDto c, OnComplete<Response<LabelDto>> callback) {
            joinedWith = c.value();
            answer(callback, new LabelDto(joinAnswer));
        }

        @Override
        public void request(String id, OnComplete<Response<LabelDto>> callback) {
            answer(callback, new LabelDto("pending"));
        }

        @Override
        public void requests(String id, OnComplete<Response<List<MemberDto>>> callback) {
            answer(callback, pending);
        }

        @Override
        public void decide(String id, LabelDto decision, OnComplete<Response<LabelDto>> callback) {
            decisions.add(decision.value());
            answer(callback, new LabelDto("ok"));
        }
    }
}
