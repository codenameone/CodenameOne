/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.build.SystemStreamLog;
import com.codename1.builders.BuildException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreMetadataTest {
    @TempDir
    Path tmp;

    private static void write(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void scaffoldCreatesBothStoresAndNeverOverwrites() throws Exception {
        File dir = tmp.resolve("cn1-metadata").toFile();
        StoreMetadata m = new StoreMetadata(new SystemStreamLog());
        m.scaffold(dir, "both", "fr-FR");
        File name = new File(dir, "google/fr-FR/name.txt");
        assertTrue(name.isFile());
        assertTrue(new File(dir, "google/fr-FR/screenshots/featureGraphic/.gitkeep").isFile());
        assertTrue(new File(dir, "apple/fr-FR/screenshots/APP_IPHONE_67/.gitkeep").isFile());
        assertTrue(new File(dir, "apple/fr-FR/keywords.txt").isFile());
        write(name, "Mon app");
        m.scaffold(dir, "google", "fr-FR");
        assertEquals("Mon app", new String(Files.readAllBytes(name.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    void ageRatingIsSentOnlyWhenAnswered() throws Exception {
        File store = tmp.resolve("apple").toFile();
        write(new File(store, "en-US/name.txt"), "App");
        // The scaffold's template answers nothing, so nothing is sent.
        new StoreMetadata(new SystemStreamLog()).scaffold(tmp.toFile(), "apple", "en-US");
        assertTrue(new File(store, StoreMetadata.APPLE_AGE_RATING_FILE).isFile());
        assertEquals("{\"primaryLocale\":\"en-US\",\"locales\":{\"en-US\":{\"name\":\"App\"}}}",
                StoreMetadata.descriptor(store));

        write(new File(store, StoreMetadata.APPLE_AGE_RATING_FILE), "sharedLocation=false\n");
        assertEquals("{\"primaryLocale\":\"en-US\",\"ageRating\":{\"sharedLocation\":false},"
                + "\"locales\":{\"en-US\":{\"name\":\"App\"}}}", StoreMetadata.descriptor(store));

        write(new File(store, StoreMetadata.APPLE_AGE_RATING_FILE),
                "# answered\ndatingAndRelationships = TRUE\nsharedLocation=false\n");
        assertTrue(StoreMetadata.descriptor(store).contains(
                "\"ageRating\":{\"sharedLocation\":false,\"datingAndRelationships\":true}"));
    }

    @Test
    void ageRatingRejectsAnythingButTrueOrFalse() throws Exception {
        File store = tmp.resolve("apple").toFile();
        write(new File(store, StoreMetadata.APPLE_AGE_RATING_FILE), "sharedLocation=yes\n");
        assertThrows(BuildException.class, () -> StoreMetadata.descriptor(store));
        write(new File(store, StoreMetadata.APPLE_AGE_RATING_FILE), "sharedLocations=true\n");
        assertThrows(BuildException.class, () -> StoreMetadata.descriptor(store));
        // validate() runs before the sign-in, so the mistake costs no browser round trip.
        assertThrows(BuildException.class, () -> StoreMetadata.validate("a.b", "apple", tmp.toFile()));
        StoreMetadata.validate("a.b", "google", tmp.toFile());
    }

    @Test
    void descriptorSkipsEmptyFieldsAndEscapes() throws Exception {
        File store = tmp.resolve("apple").toFile();
        write(new File(store, "en-US/name.txt"), "Way \"line\"\n");
        write(new File(store, "en-US/description.txt"), "One\nTwo\n");
        write(new File(store, "en-US/keywords.txt"), "   \n");
        write(new File(store, "he/name.txt"), "\u05d5\u05d9\u05d9");
        write(new File(store, "primary_category.txt"), "6003");
        new File(store, "screens-only/screenshots").mkdirs();
        assertEquals("{\"primaryLocale\":\"en-US\",\"primaryCategory\":\"6003\",\"locales\":{"
                + "\"en-US\":{\"name\":\"Way \\\"line\\\"\",\"description\":\"One\\nTwo\"},"
                + "\"he\":{\"name\":\"\u05d5\u05d9\u05d9\"}}}", StoreMetadata.descriptor(store));
    }

    @Test
    void shotsAreOrderedPerFolder() throws Exception {
        File store = tmp.resolve("google").toFile();
        write(new File(store, "en-US/screenshots/phoneScreenshots/2.png"), "b");
        write(new File(store, "en-US/screenshots/phoneScreenshots/1.png"), "a");
        write(new File(store, "en-US/screenshots/phoneScreenshots/.gitkeep"), "");
        write(new File(store, "en-US/screenshots/featureGraphic/1.PNG"), "c");
        List<StoreMetadata.Shot> shots = StoreMetadata.collectShots(store);
        assertEquals(3, shots.size());
        assertEquals("featureGraphic", shots.get(0).displayType);
        assertEquals(Arrays.asList("1.png", "2.png"),
                Arrays.asList(shots.get(1).file.getName(), shots.get(2).file.getName()));
        assertEquals(1, shots.get(2).ordinal);
        write(new File(store, "en-US/screenshots/phoneScreenshots/10.png"), "d");
        write(new File(store, "en-US/images/phoneScreenshots/extra.png"), "e");
        shots = StoreMetadata.collectShots(store);
        assertEquals("10.png", shots.get(3).file.getName());
        assertEquals(2, shots.get(3).ordinal);
        assertEquals("extra.png", shots.get(4).file.getName());
        assertEquals(3, shots.get(4).ordinal);
    }

    @Test
    void rejectsAnUnknownStoreAndMissingInputsBeforeSigningIn() {
        assertEquals(Arrays.asList("apple", "google"), assertDoesNotThrowStores("BOTH"));
        assertThrows(BuildException.class, () -> StoreMetadata.stores("huawei"));
        File missing = tmp.resolve("nope").toFile();
        assertThrows(BuildException.class, () -> StoreMetadata.validate("com.example.app", "both", missing));
        assertThrows(BuildException.class, () -> StoreMetadata.validate(" ", "both", tmp.toFile()));
    }

    private static List<String> assertDoesNotThrowStores(String s) {
        try {
            return StoreMetadata.stores(s);
        } catch (BuildException e) {
            throw new AssertionError(e);
        }
    }
}
