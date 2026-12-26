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
package com.codename1.ai;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.security.Hash;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Downloadable on-device models: a catalog, resumable downloads checked against a SHA-256,
/// a storage quota, and a `LocalLlmClient` for any installed model.
///
/// ```java
/// ModelManager models = ModelManager.getDefault();
/// models.addToCatalog(new ModelManager.ModelInfo("qwen-small", "Qwen 0.5B",
///         "https://example.com/qwen.gguf", "9f2c...", 397000000L, "Apache-2.0"));
/// models.download("qwen-small", null).ready(path -> {
///     LlmClient llm = models.createClient("qwen-small");
/// });
/// ```
///
/// A download writes to `<id>.part` beside the model and asks the server for the rest
/// with a `Range` header when it starts again, so a download cut off by a lost connection
/// or a closed application continues where it stopped. A file whose digest does not match
/// the catalog is deleted and the download fails; nothing unverified is ever loaded.
public final class ModelManager {
    /// One model of the catalog.
    public static final class ModelInfo {
        /// The id, used as the file name; letters, digits, `-`, `_` and `.` only.
        public final String id;

        /// A name for people.
        public final String name;

        /// Where the model file is downloaded from.
        public final String url;

        /// The SHA-256 of the file in lower case hex, or null to skip the check.
        public final String sha256;

        /// The file size in bytes, or 0 when unknown.
        public final long size;

        /// The license, for example `"Apache-2.0"`, or null.
        public final String license;

        /// A model entry.
        ///
        /// #### Parameters
        ///
        /// - `id`: the id
        ///
        /// - `name`: a name for people
        ///
        /// - `url`: the download URL
        ///
        /// - `sha256`: the expected digest in hex, or null
        ///
        /// - `size`: the size in bytes, or 0
        ///
        /// - `license`: the license, or null
        public ModelInfo(String id, String name, String url, String sha256, long size,
                String license) {
            if (!validId(id)) {
                throw new IllegalArgumentException("Bad model id " + id);
            }
            if (url == null || url.length() == 0) {
                throw new IllegalArgumentException("A model needs a URL");
            }
            this.id = id;
            this.name = name == null ? id : name;
            this.url = url;
            this.sha256 = sha256 == null || sha256.length() == 0 ? null : asciiLower(sha256);
            this.size = Math.max(0, size);
            this.license = license;
        }
    }

    /// Hears about download progress, on the EDT.
    public interface ProgressListener {
        /// Bytes arrived.
        ///
        /// #### Parameters
        ///
        /// - `id`: the model
        ///
        /// - `done`: bytes on the device so far
        ///
        /// - `total`: the full size, or 0 when unknown
        void progress(String id, long done, long total);
    }

    private static final ModelManager[] DEFAULT = new ModelManager[1];

    private final String directory;
    private final Map<String, ModelInfo> catalog = new LinkedHashMap<String, ModelInfo>();
    private final Map<String, ConnectionRequest> running = new LinkedHashMap<String, ConnectionRequest>();
    private long quota;

    /// A manager keeping models in a directory.
    ///
    /// #### Parameters
    ///
    /// - `directory`: a `FileSystemStorage` directory path, created when missing
    public ModelManager(String directory) {
        if (directory == null || directory.length() == 0) {
            throw new IllegalArgumentException("A directory is required");
        }
        this.directory = directory.endsWith("/") ? directory : directory + "/";
    }

    /// The manager over the application's `models` directory.
    ///
    /// #### Returns
    ///
    /// the shared manager
    public static ModelManager getDefault() {
        // EDT only; the array holder keeps the lazy value out of a mutable static field
        if (DEFAULT[0] == null) {
            DEFAULT[0] = new ModelManager(FileSystemStorage.getInstance().getAppHomePath()
                    + "models/");
        }
        return DEFAULT[0];
    }

    static boolean validId(String id) {
        if (id == null || id.length() == 0 || id.length() > 128 || id.charAt(0) == '.') {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '-' || c == '_' || c == '.';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    /// Adds or replaces a catalog entry.
    ///
    /// #### Parameters
    ///
    /// - `info`: the model
    public void addToCatalog(ModelInfo info) {
        catalog.put(info.id, info);
    }

    /// Adds every model of a JSON catalog:
    /// `{"models":[{"id":..,"name":..,"url":..,"sha256":..,"size":..,"license":..}]}`.
    /// Entries without an id or URL, or with a bad id, are skipped.
    ///
    /// #### Parameters
    ///
    /// - `json`: the catalog text
    ///
    /// #### Returns
    ///
    /// the number of models added
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the text is not JSON
    public int loadCatalog(String json) throws IOException {
        Map<String, Object> root = JSONParser.parseJSON(json);
        Object models = root.get("models");
        if (!(models instanceof List)) {
            return 0;
        }
        int added = 0;
        for (Object o : (List<?>) models) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map<?, ?> m = (Map<?, ?>) o;
            String id = str(m.get("id"));
            String url = str(m.get("url"));
            if (!validId(id) || url == null) {
                continue;
            }
            Object size = m.get("size");
            addToCatalog(new ModelInfo(id, str(m.get("name")), url, str(m.get("sha256")),
                    size instanceof Number ? ((Number) size).longValue() : 0,
                    str(m.get("license"))));
            added++;
        }
        return added;
    }

    private static String str(Object o) {
        return o instanceof String && ((String) o).length() > 0 ? (String) o : null;
    }

    /// The catalog, in the order models were added.
    ///
    /// #### Returns
    ///
    /// an unmodifiable list
    public List<ModelInfo> getCatalog() {
        return Collections.unmodifiableList(new ArrayList<ModelInfo>(catalog.values()));
    }

    /// A catalog entry.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// the entry, or null
    public ModelInfo getModel(String id) {
        return catalog.get(id);
    }

    /// Limits the bytes all installed models may take; 0 means no limit.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the quota
    public void setQuota(long bytes) {
        quota = Math.max(0, bytes);
    }

    /// The quota, 0 for none.
    ///
    /// #### Returns
    ///
    /// bytes
    public long getQuota() {
        return quota;
    }

    /// The file an installed model is in.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// the path, whether or not it exists
    public String getModelPath(String id) {
        if (!validId(id)) {
            throw new IllegalArgumentException("Bad model id " + id);
        }
        return directory + id + ".gguf";
    }

    String partPath(String id) {
        return getModelPath(id) + ".part";
    }

    /// True when the model is downloaded and verified.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// true when installed
    public boolean isInstalled(String id) {
        return FileSystemStorage.getInstance().exists(getModelPath(id));
    }

    /// True while a download of the model runs.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// true when downloading
    public boolean isDownloading(String id) {
        return running.containsKey(id);
    }

    /// The bytes of a partial download already on the device.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// bytes, 0 when there is none
    public long getDownloadedBytes(String id) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String p = partPath(id);
        return fs.exists(p) ? fs.getLength(p) : 0;
    }

    /// The bytes all installed models and partial downloads take.
    ///
    /// #### Returns
    ///
    /// bytes
    public long getUsedBytes() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(directory)) {
            return 0;
        }
        long total = 0;
        try {
            for (String f : fs.listFiles(directory)) {
                if (f.endsWith(".gguf") || f.endsWith(".gguf.part")) {
                    total += fs.getLength(f.startsWith(directory) ? f : directory + f);
                }
            }
        } catch (IOException e) {
            return total;
        }
        return total;
    }

    /// Deletes an installed model and any partial download of it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    public void delete(String id) {
        cancel(id);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fs.exists(getModelPath(id))) {
            fs.delete(getModelPath(id));
        }
        if (fs.exists(partPath(id))) {
            fs.delete(partPath(id));
        }
    }

    /// Stops a running download, keeping what arrived so a later `download` continues.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    public void cancel(String id) {
        ConnectionRequest r = running.remove(id);
        if (r != null) {
            r.kill();
        }
    }

    /// A client running an installed model on the device.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// the client
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when the model is not installed
    public LocalLlmClient createClient(String id) {
        if (!isInstalled(id)) {
            throw new IllegalStateException("Model " + id + " is not installed");
        }
        return LlmClient.local(getModelPath(id));
    }

    /// Why a download of the model cannot start, or null when it can: not in the catalog,
    /// over the quota, or not enough free space.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// the reason, or null
    public String checkCanDownload(String id) {
        ModelInfo m = catalog.get(id);
        if (m == null) {
            return "Unknown model " + id;
        }
        long have = getDownloadedBytes(id);
        long need = Math.max(0, m.size - have);
        if (quota > 0 && m.size > 0 && getUsedBytes() + need > quota) {
            return "Model " + id + " needs " + need + " bytes and the quota leaves "
                    + Math.max(0, quota - getUsedBytes());
        }
        long free = FileSystemStorage.getInstance().getRootAvailableSpace(directory);
        if (m.size > 0 && free > 0 && need > free) {
            return "Model " + id + " needs " + need + " bytes and " + free + " are free";
        }
        return null;
    }

    /// Downloads a catalog model, continuing a partial download, and verifies it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// - `listener`: progress, or null
    ///
    /// #### Returns
    ///
    /// the installed file's path, or an error
    public AsyncResource<String> download(final String id, final ProgressListener listener) {
        final AsyncResource<String> out = new AsyncResource<String>();
        if (isInstalled(id)) {
            out.complete(getModelPath(id));
            return out;
        }
        String why = checkCanDownload(id);
        if (why != null) {
            out.error(new IOException(why));
            return out;
        }
        if (running.containsKey(id)) {
            out.error(new IOException("Model " + id + " is already downloading"));
            return out;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(directory)) {
            fs.mkdir(directory);
        }
        ConnectionRequest r = newRequest(catalog.get(id), out, listener);
        running.put(id, r);
        NetworkManager.getInstance().addToQueue(r);
        return out;
    }

    ConnectionRequest newRequest(ModelInfo m, AsyncResource<String> out,
            ProgressListener listener) {
        long have = getDownloadedBytes(m.id);
        // FileSystemStorage appends at an int offset, so a partial file past 2 GB restarts.
        // So does one that is already whole (the app stopped between the last byte and the
        // check): asking for the bytes after its end is answered 416 on every try.
        boolean restart = have > Integer.MAX_VALUE || m.size > 0 && have >= m.size;
        return new Fetch(this, m, restart ? 0 : have, out, listener);
    }

    /// Moves a complete partial download into place after checking its digest.
    ///
    /// #### Parameters
    ///
    /// - `id`: the model
    ///
    /// #### Returns
    ///
    /// the model path
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the digest differs; the partial file is deleted
    String finish(String id) throws IOException {
        ModelInfo m = catalog.get(id);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String part = partPath(id);
        if (m != null && m.sha256 != null) {
            String got = sha256(part);
            if (!m.sha256.equals(got)) {
                fs.delete(part);
                throw new IOException("Model " + id + " failed verification: expected "
                        + m.sha256 + ", got " + got);
            }
        }
        String target = getModelPath(id);
        if (fs.exists(target)) {
            fs.delete(target);
        }
        fs.rename(part, id + ".gguf");
        if (!fs.exists(target)) {
            throw new IOException("Could not move " + part + " into place");
        }
        return target;
    }

    static String sha256(String path) throws IOException {
        Hash h = Hash.create(Hash.SHA256);
        InputStream in = FileSystemStorage.getInstance().openInputStream(path); //NOPMD CloseResource - closed in finally
        try {
            byte[] buf = new byte[65536];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                h.update(buf, 0, n);
            }
        } finally {
            Util.cleanup(in);
        }
        return Hash.toHex(h.digest());
    }

    void done(String id) {
        running.remove(id);
    }

    /// The request that streams a model into its partial file.
    static final class Fetch extends ConnectionRequest {
        private final ModelManager owner;
        private final ModelInfo model;
        private final long offset;
        private final AsyncResource<String> out;
        private final ProgressListener listener;
        private boolean failed;
        // the installed path, set on the network thread once the file is checked and in place
        private String installed;
        private String contentRange;

        Fetch(ModelManager owner, ModelInfo model, long offset, AsyncResource<String> out,
                ProgressListener listener) {
            this.owner = owner;
            this.model = model;
            this.offset = offset;
            this.out = out;
            this.listener = listener;
            setUrl(model.url);
            setPost(false);
            setReadResponseForErrors(false);
            setFailSilently(true);
            setDuplicateSupported(true);
            if (offset > 0) {
                addRequestHeader("Range", "bytes=" + offset + "-");
            }
        }

        long getOffset() {
            return offset;
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            super.readHeaders(connection);
            contentRange = getHeader(connection, "Content-Range");
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            try {
                installed = store(input, getResponseCode(), contentRange);
            } catch (IOException e) {
                fail(e);
            }
        }

        /// Writes the body to the partial file and, when it is whole, checks it and moves it
        /// into place. On the network thread: hashing a model of hundreds of megabytes on the
        /// EDT would stop the UI for seconds.
        ///
        /// #### Returns
        ///
        /// the installed path, or null when the request was killed
        String store(InputStream input, int code, String range) throws IOException {
            // a server that ignores Range answers 200 with the whole file; a 206 must be the
            // range asked for, or its bytes would land at the wrong place in the file
            long start = code == 206 ? offset : 0;
            if (code == 206 && (range == null || !range.startsWith("bytes " + offset + "-"))) {
                throw new IOException("Download of " + model.id + " answered range " + range
                        + " for bytes " + offset + "-");
            }
            FileSystemStorage fs = FileSystemStorage.getInstance();
            String part = owner.partPath(model.id);
            if (start == 0 && fs.exists(part)) {
                fs.delete(part);
            }
            OutputStream os = start > 0 ? fs.openOutputStream(part, (int) start) //NOPMD CloseResource - closed below
                    : fs.openOutputStream(part);
            long done = start;
            long last = 0;
            try {
                byte[] buf = new byte[65536];
                for (int n = input.read(buf); n > 0; n = input.read(buf)) {
                    if (isKilled()) {
                        return null;
                    }
                    os.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (listener != null && now - last > 200) {
                        last = now;
                        report(done);
                    }
                }
            } finally {
                Util.cleanup(os);
            }
            if (listener != null) {
                report(done);
            }
            // without a digest the size is all that tells a whole file from a cut one
            if (model.size > 0 && done != model.size) {
                if (done > model.size) {
                    fs.delete(part);
                }
                throw new IOException("Download of " + model.id + " ended at " + done + " of "
                        + model.size + " bytes");
            }
            return owner.finish(model.id);
        }

        private void report(final long done) {
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    listener.progress(model.id, done, model.size);
                }
            });
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            if (code == 416) {
                // the partial file does not fit what the server has: the next try starts over
                FileSystemStorage.getInstance().delete(owner.partPath(model.id));
            }
            fail(new IOException("Download of " + model.id + " failed: HTTP " + code));
        }

        @Override
        protected void handleException(Exception err) {
            fail(err);
        }

        private void fail(final Exception err) {
            failed = true;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    owner.done(model.id);
                    out.error(err);
                }
            });
        }

        @Override
        protected void postResponse() {
            owner.done(model.id);
            if (failed || isKilled() || installed == null) {
                return;
            }
            out.complete(installed);
        }
    }
}
