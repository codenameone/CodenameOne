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

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.PrivacyDto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The privacy policy the server pushes, as the client hides and refuses what it blocks.
@CodenameOneTest
public class PrivacyPolicyClientTest {
    private static PrivacyDto school(boolean student) {
        return new PrivacyDto("school", "students", false, "local", "server", false, false, true, "block",
                true, true, true, student);
    }

    @AfterEach
    public void reset() {
        OrgPolicy.set(null);
        OrgPolicy.setPrivacy(null);
        OrgPolicy.setClassRoster(null);
    }

    @Test
    public void aStudentUnderTheSchoolPresetIsLimited() {
        assertNull(OrgPolicy.exportRefusal(null));
        OrgPolicy.setPrivacy(school(true));
        assertNotNull(OrgPolicy.exportRefusal(null));
        assertNotNull(OrgPolicy.printRefusal(null));
        assertFalse(OrgPolicy.publicLinkOffered("Public"));
        assertNotNull(OrgPolicy.aiRefusal("endpoint", "https://ai.example"));
        assertNull(OrgPolicy.aiRefusal("system", null));
        String pat = com.codenameone.office.nearby.NearbyIdentity.encode("pat", "Pat's tablet");
        assertFalse(OrgPolicy.nearbyAllowed(pat));
        OrgPolicy.setClassRoster(new HashSet<String>(Collections.singletonList("pat")));
        assertTrue(OrgPolicy.nearbyAllowed(pat));
    }

    @Test
    public void theClassRosterMatchesTheUserIdNotTheDisplayName() {
        OrgPolicy.setPrivacy(school(true));
        OrgPolicy.setClassRoster(new HashSet<String>(Collections.singletonList("auth0|pat")));
        // Pat renamed the tablet: still a classmate
        assertTrue(OrgPolicy.nearbyAllowed(
                com.codenameone.office.nearby.NearbyIdentity.encode("auth0|pat", "Patricia (new name)")));
        // someone else typing Pat's name is not
        assertFalse(OrgPolicy.nearbyAllowed(
                com.codenameone.office.nearby.NearbyIdentity.encode("mallory", "Pat's tablet")));
        // nor is a device that is not signed in, whatever it calls itself
        assertFalse(OrgPolicy.nearbyAllowed("auth0|pat"));
        assertFalse(OrgPolicy.nearbyAllowed("#9#pat"));
    }

    @Test
    public void staffKeepTheirActionsButLabelsStillBlock() {
        OrgPolicy.setPrivacy(school(false));
        assertNull(OrgPolicy.exportRefusal("Internal"));
        assertNotNull(OrgPolicy.exportRefusal("Restricted"));
        assertTrue(OrgPolicy.publicLinkOffered("Internal"));
        assertFalse(OrgPolicy.publicLinkOffered("Confidential"));
        assertTrue(OrgPolicy.nearbyAllowed("anything"));
        assertTrue(OrgPolicy.aiPanelVisible());
    }

    @Test
    public void theTrackedLabelDecidesThePublicLinkOption() {
        assertEquals("Internal", OrgPolicy.labelOf("doc-label"));
        assertTrue(OrgPolicy.publicLinkOffered(OrgPolicy.labelOf("doc-label")));
        OrgPolicy.setLabel("doc-label", "Confidential");
        assertFalse(OrgPolicy.publicLinkOffered(OrgPolicy.labelOf("doc-label")));
        OrgPolicy.setLabel("doc-label", null);
        assertEquals("Internal", OrgPolicy.labelOf("doc-label"));
        assertEquals(ShareDialog.EXPIRY_NAMES.length, ShareDialog.EXPIRY_SECONDS.length);
    }

    @Test
    public void theViewModelTogglesBadgesPromptsAndExports() {
        PrivacyDto p = PrivacyModel.toggle(school(false), "studentExport", true);
        assertEquals("custom", p.preset());
        assertTrue(p.studentExport());
        assertEquals("Internal", PrivacyModel.badge(null));
        assertTrue(PrivacyModel.badgeWarns("Restricted"));
        assertEquals("This document holds 12 phone numbers. Send it anyway?",
                PrivacyModel.dlpMessage("warn", "12 phone numbers", false));
        assertNull(PrivacyModel.dlpMessage("off", "x", false));
        assertEquals("time,user,action,subject,detail\n\"t\",\"u\",\"a\",\"d\",\"say \"\"hi\"\"\"\n",
                PrivacyModel.auditCsv(Arrays.asList(new AuditDto("t", "u", "a", "d", "say \"hi\""))));
    }
}
