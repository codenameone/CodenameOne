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
package com.codename1.search;

import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SearchIndexTest extends UITestBase {
    private static final byte[] KEY = new byte[32];

    private static SearchIndex sample() {
        SearchIndex ix = new SearchIndex();
        ix.put(new SearchDocument("body", "Notes").add(SearchDocument.FIELD_BODY, "p1",
                "We talked about the budget and many other things for a long while today"));
        ix.put(new SearchDocument("title", "Budget 2027").add(SearchDocument.FIELD_BODY, "p1",
                "Numbers for next year"));
        ix.put(new SearchDocument("none", "Recipes").add(SearchDocument.FIELD_BODY, "p1", "Bread and soup"));
        return ix;
    }

    @EdtTest
    void titleMatchOutranksBodyMatch() {
        List<SearchHit> hits = sample().search("budget", 10);
        assertEquals(2, hits.size());
        assertEquals("title", hits.get(0).getDocumentId());
        assertEquals("body", hits.get(1).getDocumentId());
    }

    @EdtTest
    void foldsCaseAccentsAndStems() {
        SearchIndex ix = new SearchIndex();
        ix.put(new SearchDocument("d", "").add(SearchDocument.FIELD_HEADING, "h", "Caf\u00e9 RUNNING reports"));
        assertEquals(1, ix.search("cafe run report", 5).size());
        assertEquals(1, ix.search("CAF\u00c9 runs", 5).size());
    }

    @EdtTest
    void phraseMustMatchInOrder() {
        SearchIndex ix = new SearchIndex();
        ix.put(new SearchDocument("a", "").add(null, "1", "the quarterly sales report"));
        ix.put(new SearchDocument("b", "").add(null, "1", "sales were quarterly, not the report"));
        List<SearchHit> hits = ix.search("\"quarterly sales\"", 5);
        assertEquals(1, hits.size());
        assertEquals("a", hits.get(0).getDocumentId());
        assertEquals("the [quarterly] [sales] report", hits.get(0).getMarkedSnippet("[", "]"));
    }

    @EdtTest
    void prefixMatchesTrailingWordAndStar() {
        SearchIndex ix = sample();
        assertEquals("title", ix.search("budg", 5).get(0).getDocumentId());
        assertEquals(1, ix.search("rec* soup", 5).size());
        assertEquals(0, ix.search("\"budg\"", 5).size());
    }

    @EdtTest
    void incrementalUpdateAndDelete() {
        SearchIndex ix = sample();
        ix.put(new SearchDocument("none", "Recipes").add(null, "p1", "Budget friendly bread"));
        assertEquals(3, ix.search("budget", 5).size());
        assertEquals(0, ix.search("soup", 5).size());
        assertTrue(ix.remove("title"));
        assertEquals(2, ix.search("budget", 5).size());
        assertEquals(0, ix.search("numbers", 5).size());
        assertFalse(ix.contains("title"));
    }

    @EdtTest
    void encryptedAtRestAndRoundTrips() throws Exception {
        Storage.getInstance().clearStorage();
        SearchIndex ix = sample();
        ix.setVectors("none", new float[][]{{1, 0}, {0, 1}});
        ix.save("cn1-search-test", KEY);
        InputStream in = Storage.getInstance().createInputStream("cn1-search-test");
        byte[] raw = Util.readInputStream(in);
        in.close();
        String latin = new String(raw, "ISO-8859-1");
        assertFalse(latin.contains("budget") || latin.contains("Budget") || latin.contains("Recipes"));
        SearchIndex back = SearchIndex.load("cn1-search-test", KEY);
        assertEquals(3, back.size());
        assertEquals("title", back.search("budget", 5).get(0).getDocumentId());
        byte[] wrong = new byte[32];
        wrong[0] = 1;
        assertEquals(0, SearchIndex.load("cn1-search-test", wrong).size());
    }

    @EdtTest
    void hybridRankingUsesVectors() {
        SearchIndex ix = sample();
        ix.setVectors("none", new float[][]{{1, 0}, {1, 0}});
        List<SearchHit> hits = ix.search("cooking", new float[]{1, 0}, 0.5, 5);
        assertEquals(1, hits.size());
        assertEquals("none", hits.get(0).getDocumentId());
    }

    // A platform without AES-GCM failed to open an index as if the key were wrong, and an app
    // that recovers from a wrong key by rebuilding would have thrown its index away for it.
    @EdtTest
    void aPlatformWithoutTheCipherIsNotAWrongKey() throws Exception {
        SearchIndex ix = new SearchIndex();
        ix.put(new SearchDocument("d", "Notes").add(SearchDocument.FIELD_BODY, "p1", "Bread and soup"));
        byte[] key = new byte[32];
        byte[] sealed = ix.toEncryptedBytes(key);
        com.codename1.testing.TestCodenameOneImplementation impl =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        impl.setAesUnsupported(true);
        try {
            assertThrows(com.codename1.security.CryptoException.class,
                    () -> SearchIndex.fromEncryptedBytes(sealed, key));
        } finally {
            impl.setAesUnsupported(false);
        }
        byte[] other = new byte[32];
        other[0] = 1;
        java.io.IOException wrong = assertThrows(java.io.IOException.class,
                () -> SearchIndex.fromEncryptedBytes(sealed, other));
        assertTrue(wrong.getMessage().indexOf("this key") > 0, wrong.getMessage());
        assertEquals(1, SearchIndex.fromEncryptedBytes(sealed, key).search("soup", 10).size());
    }
}
