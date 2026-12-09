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
package com.codename1.io;

import com.codename1.io.PreferenceListener;
import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.*;

class PreferencesTest extends UITestBase {
    private String originalLocation;

    @BeforeEach
    void setUpPreferences() throws Exception {
        Storage.setStorageInstance(null);
        Storage storage = Storage.getInstance();
        storage.clearCache();
        storage.clearStorage();
        implementation.clearStorage();
        originalLocation = Preferences.getPreferencesLocation();
        Preferences.setPreferencesLocation("PreferencesTest-" + System.nanoTime());
        Preferences.clearAll();
    }

    @AfterEach
    void tearDownPreferences() throws Exception {
        Preferences.clearAll();
        if (originalLocation != null) {
            Preferences.setPreferencesLocation(originalLocation);
        }
        Storage storage = Storage.getInstance();
        storage.clearCache();
        storage.clearStorage();
        implementation.clearStorage();
    }

    @EdtTest
    void setAndGetVariousTypes() {
        Preferences.set("string", "value");
        Preferences.set("int", 42);
        Preferences.set("long", 1000L);
        Preferences.set("double", 3.5d);
        Preferences.set("float", 2.5f);
        Preferences.set("bool", true);

        assertEquals("value", Preferences.get("string", ""));
        assertEquals(42, Preferences.get("int", 0));
        assertEquals(1000L, Preferences.get("long", 0L));
        assertEquals(3.5d, Preferences.get("double", 0d));
        assertEquals(2.5f, Preferences.get("float", 0f));
        assertTrue(Preferences.get("bool", false));
    }

    @EdtTest
    void rewritingTheSameTypedValueIsNotAChange() {
        // The prior value used to be read as its toString(), so it never equalled
        // the Boolean or Integer being stored and every write looked like a change.
        final int[] fired = new int[1];
        final Object[] prior = new Object[1];
        Preferences.set("flag", true);
        Preferences.set("count", 3);
        PreferenceListener l = (pref, before, after) -> {
            fired[0]++;
            prior[0] = before;
        };
        Preferences.addPreferenceListener("flag", l);
        Preferences.addPreferenceListener("count", l);
        Preferences.set("flag", true);
        Preferences.set("count", 3);
        assertEquals(0, fired[0]);
        Preferences.set("count", 4);
        assertEquals(1, fired[0]);
        assertEquals(Integer.valueOf(3), prior[0], "the prior value is the stored object");
        Preferences.removePreferenceListener("flag", l);
        Preferences.removePreferenceListener("count", l);
    }

    @EdtTest
    void getAndSetPersistsDefaults() {
        assertEquals("fallback", Preferences.getAndSet("missingString", "fallback"));
        assertEquals("fallback", Preferences.get("missingString", ""));

        assertEquals(10, Preferences.getAndSet("missingInt", 10));
        assertEquals(10, Preferences.get("missingInt", 0));

        Preferences.set("missingInt", 20);
        assertEquals(20, Preferences.getAndSet("missingInt", 0));
    }

    @EdtTest
    void batchSetUpdatesMultipleValues() {
        Map<String, Object> updates = new HashMap<String, Object>();
        updates.put("one", "1");
        updates.put("two", 2);
        Preferences.set(updates);

        assertEquals("1", Preferences.get("one", ""));
        assertEquals(2, Preferences.get("two", 0));
    }

    @EdtTest
    void deleteAndClearAllTriggerListeners() {
        final AtomicReference<Object> prior = new AtomicReference<Object>();
        final AtomicReference<Object> current = new AtomicReference<Object>();
        PreferenceListener listener = new PreferenceListener() {
            public void preferenceChanged(String pref, Object oldValue, Object newValue) {
                prior.set(oldValue);
                current.set(newValue);
            }
        };
        Preferences.addPreferenceListener("key", listener);
        Preferences.set("key", "first");
        Preferences.set("key", "second");
        assertEquals("first", prior.get());
        assertEquals("second", current.get());

        Preferences.delete("key");
        assertEquals("second", prior.get());
        assertNull(current.get());

        Preferences.set("key", "restored");
        Preferences.clearAll();
        assertEquals("restored", prior.get());
        assertNull(current.get());
        Preferences.removePreferenceListener("key", listener);
    }

    @EdtTest
    void preferenceLocationIsolation() {
        Preferences.set("shared", "original");
        String defaultLocation = Preferences.getPreferencesLocation();

        Preferences.setPreferencesLocation("CustomPrefs");
        assertEquals("fallback", Preferences.get("shared", "fallback"));
        Preferences.set("shared", "custom");

        Preferences.setPreferencesLocation(defaultLocation);
        assertEquals("original", Preferences.get("shared", ""));
    }
}
