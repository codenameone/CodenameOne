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

import com.codenameone.office.api.ApiKeyDto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The API keys screen sends scopes the way the server reads them and never lists
/// a secret.
public class ApiKeysUiTest {
    @Test
    public void scopesAreSpaceSeparatedInOrder() {
        assertEquals("documents:read workflows", ApiKeysUi.scopes(new boolean[] {true, false, true, false}));
        assertEquals("", ApiKeysUi.scopes(new boolean[4]));
    }

    @Test
    public void theListLineShowsTheLastFourAndNeverTheSecret() {
        ApiKeyDto k = new ApiKeyDto("1", "CI", "me", "documents:read", "d1", "abcd", "", true,
                "cn1o_1_hiddenabcd");
        String line = ApiKeysUi.describe(k);
        assertTrue(line.contains("...abcd") && line.contains("one document") && line.contains("revoked"), line);
        assertFalse(line.contains("hidden"), line);
    }
}
