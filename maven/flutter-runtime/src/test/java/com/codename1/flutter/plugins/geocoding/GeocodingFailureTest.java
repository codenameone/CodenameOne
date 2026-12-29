/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.flutter.plugins.geocoding;

import com.codename1.flutter.testsupport.RasterDisplay;
import com.codename1.io.ConnectionRequestFailureTestAccess;
import com.codename1.io.Util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A lookup that gets no answer settles its future, once.
class GeocodingFailureTest {
    private final List<String> heard = new ArrayList<String>();
    private Geocoding.Lookup lookup;

    @BeforeEach
    void installNetworkImplementation() {
        Util.setImplementation(new RasterDisplay());
        lookup = new Geocoding.Lookup(new Geocoding.Answer() {
            @Override
            void results(List<?> results) {
                heard.add("results");
            }

            @Override
            void failed(Object error) {
                heard.add(error.getClass().getSimpleName());
            }
        });
    }

    @AfterEach
    void uninstallNetworkImplementation() {
        Util.setImplementation(null);
    }

    @Test
    void aLostConnectionIsAnswered() {
        assertTrue(lookup.isFailSilently());
        ConnectionRequestFailureTestAccess.simulateSilentFailure(lookup, new IOException("lost"));
        ConnectionRequestFailureTestAccess.simulateSilentFailure(lookup, new IOException("again"));
        assertEquals(Arrays.asList("NoResultFoundException"), heard);
    }

    /// The body of an error would be a second answer.
    @Test
    void anErrorIsAnsweredOnce() {
        ConnectionRequestFailureTestAccess.simulateErrorResponseCode(lookup, 500, "no");
        assertEquals(Arrays.asList("NoResultFoundException"), heard);
        assertFalse(lookup.isReadResponseForErrors());
    }

    @Test
    void oneThatIsKilledIsAnsweredOnce() {
        lookup.kill();
        lookup.kill();
        ConnectionRequestFailureTestAccess.simulateSilentFailure(lookup, new IOException("closed"));
        assertEquals(Arrays.asList("NoResultFoundException"), heard);
    }

    /// The parser gives what it could read, and the status is the last of it.
    @Test
    void anAnswerThatWasCutShortIsNoResult() throws Exception {
        for (String text : new String[] {
            "{\"results\":[{\"geometry\":{\"location\":{\"lat\":12.3,\"lng\":4",
            "{\"results\":[{}]}", "{\"results\":[{}],\"status\":\"REQUEST_DENIED\"}",
            "{\"results\":[],\"status\":\"ZERO_RESULTS\"}", ""}) {
            heard.clear();
            installNetworkImplementation();
            lookup.readResponse(new ByteArrayInputStream(text.getBytes("UTF-8")));
            lookup.postResponse();
            assertEquals(Arrays.asList("NoResultFoundException"), heard, text);
        }
        heard.clear();
        installNetworkImplementation();
        lookup.readResponse(new ByteArrayInputStream("{\"results\":[{}],\"status\":\"OK\"}".getBytes("UTF-8")));
        lookup.postResponse();
        assertEquals(Arrays.asList("results"), heard);
    }
}
