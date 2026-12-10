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
package com.codenameone.office.storage;

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Cloud saves and opens of big files stream: a resumable Drive upload and a Graph upload
/// session send the file in pieces no larger than one chunk, resume after a failed piece
/// from what the service holds, and a download is written to a file piece by piece.
@CodenameOneTest
public class StreamingCloudTest {
    private static final CloudProvider.TokenSource TOKEN = () -> "tok";

    /// A service that keeps only a running digest of what it was sent, never the bytes.
    private abstract static class Upload implements Http {
        final MessageDigest got;
        long committed;
        long total = -1;
        int largest;
        int failAtPiece = -1;
        int pieces;
        final List<String> ranges = new ArrayList<String>();
        final List<String> calls = new ArrayList<String>();
        final List<String> auth = new ArrayList<String>();

        Upload() {
            try {
                got = MessageDigest.getInstance("SHA-256");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        // a piece: commits it, or half of it when this piece is to fail
        Reply piece(String range, byte[] body) {
            largest = Math.max(largest, body.length);
            ranges.add(range);
            String r = range.substring("bytes ".length());
            int slash = r.indexOf('/');
            total = Long.parseLong(r.substring(slash + 1));
            if (r.charAt(0) == '*') {
                return status();
            }
            long start = Long.parseLong(r.substring(0, r.indexOf('-')));
            if (start != committed) {
                return new Reply(400, null);
            }
            if (pieces++ == failAtPiece) {
                int half = body.length / 2 + 7;
                got.update(body, 0, half);
                committed += half;
                return new Reply(503, null);
            }
            got.update(body, 0, body.length);
            committed += body.length;
            return committed == total ? finished() : progress();
        }

        abstract Reply status();

        abstract Reply progress();

        abstract Reply finished();
    }

    private static final class Drive extends Upload {
        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) {
            calls.add(method + " " + url);
            auth.add(headers.get("Authorization"));
            if (url.indexOf("uploadType=resumable") > 0) {
                Map<String, String> h = new LinkedHashMap<String, String>();
                h.put("Location", "https://upload.example/session-1");
                return new Reply(200, null, h);
            }
            if (url.indexOf("fields=version") > 0) {
                return new Reply(200, utf("{\"version\":\"3\"}"));
            }
            return piece(headers.get("Content-Range"), body);
        }

        @Override
        Reply status() {
            if (committed == total) {
                return finished();
            }
            return progress();
        }

        @Override
        Reply progress() {
            Map<String, String> h = new LinkedHashMap<String, String>();
            if (committed > 0) {
                h.put("Range", "bytes=0-" + (committed - 1));
            }
            return new Reply(308, null, h);
        }

        @Override
        Reply finished() {
            return new Reply(200, utf("{\"id\":\"f1\",\"version\":\"4\"}"));
        }
    }

    private static final class Graph extends Upload {
        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) {
            calls.add(method + " " + url);
            auth.add(headers.get("Authorization"));
            if (url.endsWith("createUploadSession")) {
                return new Reply(200, utf("{\"uploadUrl\":\"https://up.example/s1\"}"));
            }
            if ("GET".equals(method)) {
                return status();
            }
            if ("PATCH".equals(method)) {
                return new Reply(200, utf("{\"id\":\"i1\",\"eTag\":\"e9\"}"));
            }
            return piece(headers.get("Content-Range"), body);
        }

        @Override
        Reply status() {
            return new Reply(200, utf("{\"nextExpectedRanges\":[\"" + committed + "-\"]}"));
        }

        @Override
        Reply progress() {
            return new Reply(202, utf("{\"nextExpectedRanges\":[\"" + committed + "-" + (total - 1) + "\"]}"));
        }

        @Override
        Reply finished() {
            return new Reply(201, utf("{\"id\":\"i1\",\"eTag\":\"e2\"}"));
        }
    }

    static byte[] utf(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // a file of pseudo-random bytes, written in small pieces; answers its digest
    static byte[] synthetic(String path, long size) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        OutputStream out = FileSystemStorage.getInstance().openOutputStream(path);
        byte[] buf = new byte[65536];
        long seed = 12345;
        try {
            for (long left = size; left > 0; ) {
                int n = (int) Math.min(buf.length, left);
                for (int i = 0; i < n; i++) {
                    seed = seed * 6364136223846793005L + 1442695040888963407L;
                    buf[i] = (byte) (seed >>> 56);
                }
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                left -= n;
            }
        } finally {
            out.close();
        }
        return md.digest();
    }

    static String temp(String name) {
        return FileSystemStorage.getInstance().getAppHomePath() + name;
    }

    @Test
    public void driveStreamsFiftyMegabytesInChunksAndResumesMidPiece() throws Exception {
        String path = temp("drive-50mb.pptx");
        byte[] digest = synthetic(path, 50L * 1024 * 1024 + 123);
        Drive d = new Drive();
        d.failAtPiece = 2;
        GoogleDriveProvider p = new GoogleDriveProvider(d, TOKEN);
        assertEquals("f1", p.saveAsFile(null, "Big.pptx", path));
        assertArrayEquals(digest, d.got.digest());
        assertTrue(d.largest <= CloudProvider.CHUNK, "largest body " + d.largest);
        assertTrue(d.ranges.contains("bytes */" + (50L * 1024 * 1024 + 123)), d.ranges.toString());
        // the retry starts where Drive said it stopped, inside the failed piece
        long resumed = 2L * CloudProvider.CHUNK + CloudProvider.CHUNK / 2 + 7;
        assertTrue(d.ranges.toString().indexOf("bytes " + resumed + "-") >= 0, d.ranges.toString());
        assertEquals("4", p.getRevision("f1"));
        FileSystemStorage.getInstance().delete(path);
    }

    @Test
    public void driveChunkBoundariesAreExact() throws Exception {
        String path = temp("drive-bounds.pptx");
        int chunk = 256 * 1024;
        byte[] digest = synthetic(path, 3L * chunk);
        Drive d = new Drive();
        GoogleDriveProvider p = new GoogleDriveProvider(d, TOKEN);
        p.setChunk(chunk);
        p.saveAsFile(null, "B.pptx", path);
        assertArrayEquals(digest, d.got.digest());
        assertEquals(Arrays.asList("bytes 0-262143/786432", "bytes 262144-524287/786432",
                "bytes 524288-786431/786432"), d.ranges);
        FileSystemStorage.getInstance().delete(path);
    }

    @Test
    public void driveUpdateChecksTheVersionFirst() throws Exception {
        String path = temp("drive-update.pptx");
        synthetic(path, 1000);
        Drive d = new Drive();
        GoogleDriveProvider p = new GoogleDriveProvider(d, TOKEN);
        p.setRevision("f1", "3");
        p.saveAsFile("f1", "B.pptx", path);
        assertTrue(d.calls.get(0).indexOf("fields=version") > 0, d.calls.toString());
        assertTrue(d.calls.get(1).startsWith("PATCH ") && d.calls.get(1).indexOf("uploadType=resumable") > 0,
                d.calls.toString());
        FileSystemStorage.getInstance().delete(path);
    }

    @Test
    public void oneDriveSessionStreamsResumesAndSendsNoTokenToTheUploadUrl() throws Exception {
        String path = temp("graph-50mb.pptx");
        long size = 50L * 1024 * 1024 + 99;
        byte[] digest = synthetic(path, size);
        Graph g = new Graph();
        g.failAtPiece = 1;
        OneDriveProvider p = new OneDriveProvider(g, TOKEN);
        assertEquals("i1", p.saveAsFile(null, "Big.pptx", path));
        assertArrayEquals(digest, g.got.digest());
        assertTrue(g.largest <= CloudProvider.CHUNK, "largest body " + g.largest);
        assertEquals("Bearer tok", g.auth.get(0));
        for (int i = 1; i < g.calls.size(); i++) {
            assertEquals(null, g.auth.get(i), g.calls.get(i));
        }
        assertTrue(g.calls.contains("GET https://up.example/s1"), g.calls.toString());
        assertEquals("e2", p.getRevision("i1"));
        FileSystemStorage.getInstance().delete(path);
    }

    @Test
    public void oneDriveFragmentsAreMultiplesOf320KiB() throws Exception {
        String path = temp("graph-bounds.pptx");
        int chunk = 320 * 1024;
        synthetic(path, 2L * chunk + 5);
        Graph g = new Graph();
        OneDriveProvider p = new OneDriveProvider(g, TOKEN);
        p.setChunk(chunk);
        p.saveAsFile(null, "B.pptx", path);
        assertEquals(Arrays.asList("bytes 0-327679/655365", "bytes 327680-655359/655365",
                "bytes 655360-655364/655365"), g.ranges);
        FileSystemStorage.getInstance().delete(path);
    }

    /// A ranged download: serves pieces of a generated file, failing one once.
    private static final class Serve implements Http {
        final byte[] all;
        int largest;
        boolean failed;
        final List<String> ranges = new ArrayList<String>();

        Serve(byte[] all) {
            this.all = all;
        }

        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) {
            if (url.indexOf("fields=") > 0) {
                return new Reply(200, utf("{\"id\":\"f1\",\"mimeType\":\"application/vnd.openxmlformats-"
                        + "officedocument.presentationml.presentation\",\"version\":\"11\"}"));
            }
            String r = headers.get("Range");
            ranges.add(r);
            if (!failed && ranges.size() == 2) {
                failed = true;
                return new Reply(503, null);
            }
            String v = r.substring("bytes=".length());
            int s = Integer.parseInt(v.substring(0, v.indexOf('-')));
            int e = Math.min(all.length - 1, Integer.parseInt(v.substring(v.indexOf('-') + 1)));
            byte[] b = Arrays.copyOfRange(all, s, e + 1);
            largest = Math.max(largest, b.length);
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Content-Range", "bytes " + s + "-" + e + "/" + all.length);
            return new Reply(206, b, h);
        }
    }

    @Test
    public void driveDownloadStreamsToACacheFileInPieces() throws Exception {
        byte[] all = new byte[3 * 262144 + 17];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) (i * 31 + 7);
        }
        Serve s = new Serve(all);
        GoogleDriveProvider p = new GoogleDriveProvider(s, TOKEN);
        p.setChunk(262144);
        String path = p.loadToFile("f1", "pptx");
        assertTrue(path.endsWith(".pptx") && path.indexOf("11") > 0, path);
        InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        byte[] back;
        try {
            back = com.codename1.io.Util.readInputStream(in);
        } finally {
            in.close();
        }
        assertArrayEquals(all, back);
        assertTrue(s.largest <= 262144);
        assertEquals("11", p.getRevision("f1"));
        // the same revision is opened from the cache, not downloaded again
        int asked = s.ranges.size();
        assertEquals(path, p.loadToFile("f1", "pptx"));
        assertEquals(asked, s.ranges.size());
        FileSystemStorage.getInstance().delete(path);
    }
}
