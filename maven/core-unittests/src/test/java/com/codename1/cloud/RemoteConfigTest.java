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
package com.codename1.cloud;

import com.codename1.io.Preferences;
import com.codename1.junit.UITestBase;
import com.codename1.util.StringUtil;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RemoteConfigTest extends UITestBase {

    static final class Fake implements CloudHttpTransport {
        final List<String> urls = new ArrayList<String>();
        final List<String> bodies = new ArrayList<String>();
        final List<Object[]> answers = new ArrayList<Object[]>();

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] bodyBytes, CloudHttpTransport.Handler h) {
            String body = bodyBytes == null ? null : StringUtil.newString(bodyBytes);
            urls.add(method + " " + url);
            bodies.add(body);
            Object[] a = answers.remove(0);
            h.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes((String) a[1]), new HashMap<String, String>());
        }
    }

    @Test
    void jsonUrlFetchActivateAndInterval() {
        Fake t = new Fake();
        JsonUrlRemoteConfigProvider p = new JsonUrlRemoteConfigProvider("https://example.com/cfg.json");
        p.setTransport(t);
        RemoteConfig c = new RemoteConfig(p);
        c.reset();
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("flag", Boolean.FALSE);
        d.put("name", "def");
        c.setDefaults(d);
        assertFalse(c.getBoolean("flag"));
        assertEquals(RemoteConfig.SOURCE_DEFAULT, c.getSource("flag"));

        t.answers.add(new Object[]{Integer.valueOf(200), "{\"flag\":true,\"max\":20,\"ratio\":0.5,\"obj\":{\"a\":1}}"});
        assertTrue(c.fetch().get().booleanValue());
        // Fetched but not active yet.
        assertFalse(c.getBoolean("flag"));
        assertTrue(c.activate());
        assertTrue(c.getBoolean("flag"));
        assertEquals(20, c.getLong("max"));
        assertEquals(0.5, c.getDouble("ratio"), 0.0001);
        assertEquals("def", c.getString("name"));
        assertEquals(RemoteConfig.SOURCE_REMOTE, c.getSource("flag"));
        assertEquals(RemoteConfig.SOURCE_STATIC, c.getSource("nope"));
        assertTrue(c.getString("obj").contains("\"a\""));

        // Within the minimum interval: no request.
        assertFalse(c.fetch().get().booleanValue());
        assertEquals(1, t.urls.size());

        // A new instance reads the persisted active values.
        assertTrue(new RemoteConfig(p).getBoolean("flag"));
        c.reset();
    }

    @Test
    void nullValuesFallBackInsteadOfThrowing() {
        Fake t = new Fake();
        JsonUrlRemoteConfigProvider p = new JsonUrlRemoteConfigProvider("https://example.com/null.json");
        p.setTransport(t);
        RemoteConfig c = new RemoteConfig(p);
        c.reset();
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("n", null);
        d.put("withDefault", "7");
        c.setDefaults(d);
        assertEquals("", c.getString("n"));
        assertFalse(c.getBoolean("n"));
        assertEquals(0, c.getLong("n"));
        assertEquals(0.0, c.getDouble("n"), 0.0);
        t.answers.add(new Object[]{Integer.valueOf(200), "{\"n\":null,\"withDefault\":null}"});
        assertTrue(c.fetch().get().booleanValue());
        // the JSON parser may drop null members, so "changed" is not asserted
        c.activate();
        assertEquals("", c.getString("n"));
        assertEquals(0, c.getLong("n"));
        assertEquals(7, c.getLong("withDefault"));
        c.reset();
    }

    @Test
    void firebaseRegistersInstallationThenFetches() {
        Preferences.delete("cn1.firebase.installation.fid");
        Preferences.delete("cn1.firebase.installation.token");
        Fake t = new Fake();
        FirebaseRemoteConfigProvider p = new FirebaseRemoteConfigProvider("proj", "KEY", "1:2:web:3");
        p.setTransport(t);
        t.answers.add(new Object[]{Integer.valueOf(200),
                "{\"fid\":\"fid1\",\"authToken\":{\"token\":\"tok\",\"expiresIn\":\"604800s\"}}"});
        t.answers.add(new Object[]{Integer.valueOf(200), "{\"entries\":{\"color\":\"blue\"},\"state\":\"UPDATE\"}"});
        Map<String, String> v = p.fetch().get();
        assertEquals("blue", v.get("color"));
        assertEquals("POST https://firebaseinstallations.googleapis.com/v1/projects/proj/installations", t.urls.get(0));
        assertTrue(t.urls.get(1).endsWith("/v1/projects/proj/namespaces/firebase:fetch?key=KEY"));
        assertTrue(t.bodies.get(1).contains("\"appInstanceIdToken\":\"tok\""));

        // The installation is cached: the next fetch is a single request.
        t.answers.add(new Object[]{Integer.valueOf(200), "{\"state\":\"NO_TEMPLATE\"}"});
        assertTrue(p.fetch().get().isEmpty());
        assertEquals(3, t.urls.size());
        assertEquals(22, FirebaseRemoteConfigProvider.generateFid().length());
        Preferences.delete("cn1.firebase.installation.fid");
        Preferences.delete("cn1.firebase.installation.token");
    }
}
