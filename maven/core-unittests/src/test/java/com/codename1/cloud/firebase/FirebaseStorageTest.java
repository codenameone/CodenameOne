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
package com.codename1.cloud.firebase;

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.junit.UITestBase;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FirebaseStorageTest extends UITestBase {

    static final class FakeTransport implements CloudHttpTransport {
        final List<Object[]> requests = new ArrayList<Object[]>();
        final List<Object[]> answers = new ArrayList<Object[]>();

        FakeTransport answer(int status, String body, String uploadUrl) {
            answers.add(new Object[]{Integer.valueOf(status), body, uploadUrl, null});
            return this;
        }

        FakeTransport answerQuery(String uploadStatus, long received, String body) {
            Map<String, String> extra = new HashMap<String, String>();
            extra.put("x-goog-upload-status", uploadStatus);
            extra.put("x-goog-upload-size-received", String.valueOf(received));
            answers.add(new Object[]{Integer.valueOf(200), body, null, extra});
            return this;
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler) {
            requests.add(new Object[]{method, url, headers, body});
            Object[] a = answers.remove(0);
            Map<String, String> h = new HashMap<String, String>();
            if (a[2] != null) {
                h.put("x-goog-upload-url", (String) a[2]);
            }
            if (a[3] != null) {
                h.putAll((Map<String, String>) a[3]);
            }
            handler.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes((String) a[1]), h);
        }

        Map<String, String> headers(int i) {
            return (Map<String, String>) requests.get(i)[2];
        }
    }

    static final class Tokens implements TokenProvider {
        String token = "T1";
        int refreshes;

        public String getIdToken() {
            return token;
        }

        public AsyncResource<String> refreshIdToken() {
            refreshes++;
            token = "T2";
            AsyncResource<String> r = new AsyncResource<String>();
            r.complete(token);
            return r;
        }
    }

    @Test
    void simpleUploadUrlAndAuth() {
        FakeTransport t = new FakeTransport().answer(200, "{\"name\":\"a/b c.txt\",\"size\":\"3\"}", null);
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.setTransport(t);
        s.setTokenProvider(new Tokens());
        final Map[] meta = new Map[1];
        s.upload("a/b c.txt", new byte[]{1, 2, 3}, "text/plain").ready(new SuccessCallback<Map<String, Object>>() {
            public void onSucess(Map<String, Object> v) {
                meta[0] = v;
            }
        });
        assertEquals("https://firebasestorage.googleapis.com/v0/b/p.appspot.com/o?uploadType=media&name=a%2Fb%20c.txt",
                t.requests.get(0)[1]);
        assertEquals("Firebase T1", t.headers(0).get("Authorization"));
        assertEquals("text/plain", t.headers(0).get("Content-Type"));
        assertEquals("a/b c.txt", meta[0].get("name"));
    }

    @Test
    void resumableUploadChunksAndReportsProgress() {
        int chunk = 256 * 1024;
        byte[] data = new byte[chunk * 2 + 10];
        FakeTransport t = new FakeTransport()
                .answer(200, "", "https://up/1")
                .answer(200, "", null)
                .answer(200, "", null)
                .answer(200, "{\"name\":\"big.bin\"}", null);
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.setTransport(t);
        s.setChunkSize(chunk);
        final List<Long> progress = new ArrayList<Long>();
        final Map[] meta = new Map[1];
        s.uploadResumable("big.bin", data, "application/octet-stream", new FirebaseStorage.UploadProgress() {
            public void onProgress(long sent, long total) {
                progress.add(Long.valueOf(sent));
            }
        }).ready(new SuccessCallback<Map<String, Object>>() {
            public void onSucess(Map<String, Object> v) {
                meta[0] = v;
            }
        });
        assertEquals(4, t.requests.size());
        assertEquals("start", t.headers(0).get("X-Goog-Upload-Command"));
        assertEquals(String.valueOf(data.length), t.headers(0).get("X-Goog-Upload-Header-Content-Length"));
        assertEquals("https://up/1", t.requests.get(1)[1]);
        assertEquals("upload", t.headers(1).get("X-Goog-Upload-Command"));
        assertEquals(String.valueOf(chunk), t.headers(2).get("X-Goog-Upload-Offset"));
        assertEquals("upload, finalize", t.headers(3).get("X-Goog-Upload-Command"));
        assertEquals(10, ((byte[]) t.requests.get(3)[3]).length);
        assertEquals(3, progress.size());
        assertEquals(Long.valueOf(data.length), progress.get(2));
        assertEquals("big.bin", meta[0].get("name"));
    }

    @Test
    void unauthorizedRefreshesTokenAndRetries() {
        FakeTransport t = new FakeTransport().answer(401, "{}", null).answer(200, "abc", null);
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.setTransport(t);
        Tokens tokens = new Tokens();
        s.setTokenProvider(tokens);
        final byte[][] got = new byte[1][];
        s.download("x.txt").ready(new SuccessCallback<byte[]>() {
            public void onSucess(byte[] v) {
                got[0] = v;
            }
        });
        assertEquals(1, tokens.refreshes);
        assertEquals("Firebase T2", t.headers(1).get("Authorization"));
        assertTrue(((String) t.requests.get(1)[1]).endsWith("/o/x.txt?alt=media"));
        assertEquals("abc", StringUtil.newString(got[0]));
    }

    @Test
    void downloadUrlUsesFirstToken() {
        FakeTransport t = new FakeTransport().answer(200, "{\"name\":\"p/q.png\",\"downloadTokens\":\"tok1,tok2\"}", null);
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.setTransport(t);
        final String[] url = new String[1];
        s.getDownloadUrl("p/q.png").ready(new SuccessCallback<String>() {
            public void onSucess(String v) {
                url[0] = v;
            }
        });
        assertEquals("https://firebasestorage.googleapis.com/v0/b/p.appspot.com/o/p%2Fq.png?alt=media&token=tok1", url[0]);
    }

    @Test
    void resumableUploadResumesAfterAFailedChunk() {
        int chunk = 256 * 1024;
        byte[] data = new byte[chunk * 2 + 10];
        FakeTransport t = new FakeTransport()
                .answer(200, "", "https://up/1")
                .answer(200, "", null)        // chunk 0
                .answer(503, "", null)        // chunk 1 fails
                .answer(0, "", null)          // the first query has no network
                .answerQuery("active", chunk + 1000, "")
                .answer(200, "{\"name\":\"big.bin\"}", null);
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.retryDelayMillis = 0;
        s.setTransport(t);
        s.setChunkSize(chunk);
        final Map[] meta = new Map[1];
        s.uploadResumable("big.bin", data, "application/octet-stream", null)
                .ready(new SuccessCallback<Map<String, Object>>() {
                    public void onSucess(Map<String, Object> v) {
                        meta[0] = v;
                    }
                });
        assertEquals(6, t.requests.size());
        assertEquals("query", t.headers(3).get("X-Goog-Upload-Command"));
        assertEquals("query", t.headers(4).get("X-Goog-Upload-Command"));
        assertEquals(String.valueOf(chunk + 1000), t.headers(5).get("X-Goog-Upload-Offset"));
        assertEquals("upload, finalize", t.headers(5).get("X-Goog-Upload-Command"));
        assertEquals(data.length - chunk - 1000, ((byte[]) t.requests.get(5)[3]).length);
        assertEquals("big.bin", meta[0].get("name"));
    }

    @Test
    void resumableUploadFinishesWhenQueryReportsFinal() {
        int chunk = 256 * 1024;
        byte[] data = new byte[chunk + 10];
        FakeTransport t = new FakeTransport()
                .answer(200, "", "https://up/1")
                .answer(200, "", null)
                .answer(502, "", null)
                .answerQuery("final", data.length, "{\"name\":\"x\"}");
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.retryDelayMillis = 0;
        s.setTransport(t);
        s.setChunkSize(chunk);
        final Map[] meta = new Map[1];
        s.uploadResumable("x", data, "application/octet-stream", null)
                .ready(new SuccessCallback<Map<String, Object>>() {
                    public void onSucess(Map<String, Object> v) {
                        meta[0] = v;
                    }
                });
        assertEquals("x", meta[0].get("name"));
    }

    @Test
    void resumableUploadGivesUpAfterBoundedRetriesAndOnCancel() {
        int chunk = 256 * 1024;
        byte[] data = new byte[chunk + 10];
        FakeTransport t = new FakeTransport().answer(200, "", "https://up/1").answer(500, "", null);
        for (int i = 0; i < FirebaseStorage.MAX_CHUNK_RETRIES; i++) {
            t.answer(500, "", null);
        }
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.retryDelayMillis = 0;
        s.setTransport(t);
        s.setChunkSize(chunk);
        final Throwable[] err = new Throwable[1];
        s.uploadResumable("x", data, "a/b", null).except(new SuccessCallback<Throwable>() {
            public void onSucess(Throwable e) {
                err[0] = e;
            }
        });
        assertNotNull(err[0]);
        assertTrue(t.answers.isEmpty());

        FakeTransport c = new FakeTransport().answer(200, "", "https://up/1").answer(500, "", null)
                .answerQuery("cancelled", 0, "");
        s.setTransport(c);
        err[0] = null;
        s.uploadResumable("x", data, "a/b", null).except(new SuccessCallback<Throwable>() {
            public void onSucess(Throwable e) {
                err[0] = e;
            }
        });
        assertNotNull(err[0]);
    }
}
