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

import com.codename1.backend.aws.Aws;
import com.codename1.backend.aws.Credentials;
import com.codenameone.office.server.storage.FileObjectStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlobStorageTest {
    private static final String SECRET = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";

    @TempDir
    File dir;

    @Test
    void theDiskStoreRoundTripsListsAndRefusesToClimbOut() throws IOException {
        FileObjectStorage store = new FileObjectStorage(dir);
        store.createBucket("org");
        store.putObject("org", "docs/a/1.bin", new byte[] {1, 2, 3}, null);
        store.putObject("org", "docs/b.bin", new byte[] {4}, null);
        store.putObject("org", "docs/b.bin", new byte[] {5, 6}, null);
        assertArrayEquals(new byte[] {5, 6}, store.getObject("org", "docs/b.bin"));
        assertEquals(Arrays.asList("docs/a/1.bin", "docs/b.bin"), store.listObjects("org", "docs/", 10));
        assertEquals(3, store.headObject("org", "docs/a/1.bin").getSize());
        store.deleteObject("org", "docs/a/1.bin");
        assertNull(store.headObject("org", "docs/a/1.bin"));
        assertThrows(IOException.class, () -> store.putObject("org", "../escape", new byte[1], null));
        assertThrows(IOException.class, () -> store.getObject("..", "x"));
        assertThrows(IOException.class, () -> store.presignGet("org", "docs/b.bin", 60));
        assertTrue(!new File(dir.getParentFile(), "escape").exists());
    }

    /// AWS's published SigV4 example: the signing key for IAM on 2012-02-15.
    @Test
    void theSigningKeyMatchesAwsPublishedExample() throws IOException {
        assertEquals("f4780e2d9f65fa895f9c67b32ce1baf0b0d8a43505a000a1a9e090d414db404d",
                Ids.hex(Aws.signingKey(SECRET, "20120215", "us-east-1", "iam")));
    }

    /// AWS's SigV4 test suite, `get-vanilla`.
    @Test
    void aRequestSignatureMatchesAwsTestSuite() throws IOException {
        Map<String, String> headers = new TreeMap<>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", "20150830T123600Z");
        String auth = Aws.authorization(new Credentials("AKIDEXAMPLE", SECRET, null),
                "us-east-1", "service", "GET", "/", new HashMap<String, String>(), headers,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "20150830T123600Z");
        assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/us-east-1/service/aws4_request, "
                + "SignedHeaders=host;x-amz-date, "
                + "Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31", auth);
    }
}
