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

import com.codename1.ai.LlmClient;
import com.codename1.ai.LocalLlmClient;
import com.codename1.ai.inference.ModelCache;
import com.codename1.ai.inference.ModelSource;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkEvent;
import com.codename1.io.Preferences;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.AsyncResource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The models this installation offers to download, from the catalog its server publishes
/// (`office.ai.catalog`), and which of them are on this device. Downloading is core's
/// [ModelCache], which verifies each model's digest; where a model landed is remembered here,
/// so asking whether it is installed reads no model file.
///
/// The catalog is JSON: `{"models": [{"id", "name", "url", "sha256", "size", "license"}]}`.
/// EDT only.
public final class ModelCatalog {
    /// One model of the catalog.
    public static final class Model {
        public final String id;
        public final String name;
        public final String url;
        public final String sha256;
        public final long size;
        public final String license;

        Model(String id, String name, String url, String sha256, long size, String license) {
            this.id = id;
            this.name = name == null ? id : name;
            this.url = url;
            this.sha256 = sha256;
            this.size = Math.max(0, size);
            this.license = license;
        }
    }

    private static final String INSTALLED = "office.ai.model.";
    private static final Map<String, Model> CATALOG = new LinkedHashMap<String, Model>();

    private ModelCatalog() {
    }

    /// Adds the catalog's models, keeping those already known.
    ///
    /// @return how many models it named
    public static int load(String json) throws IOException {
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
            CATALOG.put(id, new Model(id, str(m.get("name")), url, str(m.get("sha256")),
                    size instanceof Number ? ((Number) size).longValue() : 0, str(m.get("license"))));
            added++;
        }
        return added;
    }

    /// The catalog, in the order it was published.
    public static List<Model> models() {
        return Collections.unmodifiableList(new ArrayList<Model>(CATALOG.values()));
    }

    /// Whether the model was downloaded and its file is still there.
    public static boolean isInstalled(String id) {
        String path = Preferences.get(INSTALLED + id, (String) null);
        return path != null && FileSystemStorage.getInstance().exists(path);
    }

    /// Why the model cannot be downloaded now, or null when it can.
    public static String checkCanDownload(String id) {
        Model m = CATALOG.get(id);
        if (m == null) {
            return "Unknown model " + id;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        long free = fs.getRootAvailableSpace(fs.getAppHomePath());
        if (m.size > 0 && free > 0 && m.size > free) {
            return m.name + " needs " + (m.size / (1024 * 1024)) + " MB and "
                    + (free / (1024 * 1024)) + " MB are free";
        }
        return null;
    }

    /// Downloads the model, reporting the bytes received to `progress`, and remembers where
    /// it landed. A model already cached is verified and answered without a download.
    public static AsyncResource<String> download(final String id, ActionListener<NetworkEvent> progress) {
        final AsyncResource<String> out = new AsyncResource<String>();
        Model m = CATALOG.get(id);
        String refused = checkCanDownload(id);
        if (refused != null) {
            out.error(new IOException(refused));
            return out;
        }
        AsyncResource<ModelSource> fetch;
        try {
            fetch = ModelCache.fetch(m.url, "office-" + id, m.sha256, progress);
        } catch (IllegalArgumentException bad) {
            // an http address, or no digest on a platform that requires one
            out.error(new IOException(m.name + " cannot be downloaded: " + bad.getMessage()));
            return out;
        }
        fetch.ready(source -> {
            Preferences.set(INSTALLED + id, source.getPath());
            out.complete(source.getPath());
        }).except(out::error);
        return out;
    }

    /// A client for an installed model.
    public static LocalLlmClient createClient(String id) {
        String path = Preferences.get(INSTALLED + id, (String) null);
        if (path == null || !FileSystemStorage.getInstance().exists(path)) {
            throw new IllegalStateException("Model " + id + " is not installed");
        }
        // llama.cpp reads the model by its content; the cache's file name does not matter
        return LlmClient.local(path);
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

    private static String str(Object o) {
        return o instanceof String && ((String) o).length() > 0 ? (String) o : null;
    }
}
