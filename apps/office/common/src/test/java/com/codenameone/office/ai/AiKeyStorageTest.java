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
package com.codenameone.office.ai;

import com.codename1.io.Preferences;
import com.codename1.security.SecureStorage;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// The key to an AI endpoint is a credential: kept in the device's secure storage,
/// never in preferences, which are a plain file that backups copy.
@CodenameOneTest
public class AiKeyStorageTest {
    @Test
    void theEndpointKeyIsKeptInSecureStorageAndNotInPreferences() {
        // what a build that kept it in preferences left behind
        Preferences.set("office.ai.key", "sk-left-behind");
        AiSettings.useEndpoint("http://localhost:11434/v1", "sk-test-key", "llama3.2");
        assertEquals("sk-test-key", AiSettings.endpointKey());
        assertEquals("", Preferences.get("office.ai.key", ""));
        assertEquals("sk-test-key", SecureStorage.getInstance().get("office.ai.endpointKey"));

        AiSettings.useEndpoint("http://localhost:11434/v1", "", "llama3.2");
        assertEquals("", AiSettings.endpointKey());
        assertNull(SecureStorage.getInstance().get("office.ai.endpointKey"));
        assertEquals("", Preferences.get("office.ai.key", ""));
    }
}
