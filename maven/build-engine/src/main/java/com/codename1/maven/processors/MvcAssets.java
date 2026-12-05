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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.ProcessingException;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Embeds explicitly public assets; templates never enter the public registry. */
final class MvcAssets {
    private MvcAssets() {}

    static Map<String, String> sources(File project) {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        StringBuilder registry =
                new StringBuilder(
                        "package com.codename1.generated.mvc;\n"
                                + "@com.codename1.backend.annotations.Generated public final class"
                                + " Assets implements com.codename1.backend.HttpServer.Handler {\n"
                                + "public com.codename1.backend.HttpServer.Response"
                                + " handle(com.codename1.backend.HttpServer.Request request) {\n"
                                + "if(!\"GET\".equals(request.getMethod()) &&"
                                + " !\"HEAD\".equals(request.getMethod())) return null;\n");
        File root = new File(project, "src/main/resources/static");
        if (Files.isSymbolicLink(root.toPath()))
            throw new IllegalArgumentException("Static asset symlinks are not supported: " + root);
        collect(root, root, sources, registry);
        registry.append("return null; } }\n");
        sources.put("com.codename1.generated.mvc.Assets", registry.toString());
        return sources;
    }

    /** Remove only obsolete bytecode carrying our generator marker, after a successful compile. */
    static void removeObsoleteClasses(File output, Set<String> currentSources)
            throws IOException, ProcessingException {
        File directory = new File(output, "com/codename1/generated/mvc");
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (!name.matches("(Views|Assets|Asset[0-9]+(_[0-9]+)?)\\.class")) continue;
            String type = "com.codename1.generated.mvc." + name.substring(0, name.length() - 6);
            if (!currentSources.contains(type)
                    && ClassScanner.readClass(file)
                            .getClassAnnotations()
                            .containsKey("Lcom/codename1/backend/annotations/Generated;")) {
                Files.delete(file.toPath());
            }
        }
    }

    private static void collect(
            File root, File directory, Map<String, String> sources, StringBuilder registry) {
        File[] files = directory.listFiles();
        if (files == null) return;
        Arrays.sort(files);
        for (File file : files) {
            if (Files.isSymbolicLink(file.toPath()))
                throw new IllegalArgumentException(
                        "Static asset symlinks are not supported: " + file);
            if (file.isDirectory()) {
                collect(root, file, sources, registry);
                continue;
            }
            String path =
                    "/static/"
                            + root.toPath()
                                    .relativize(file.toPath())
                                    .toString()
                                    .replace(File.separatorChar, '/');
            if (!path.matches("/static/[A-Za-z0-9_./-]+") || path.contains("/../"))
                throw new IllegalArgumentException(
                        "Asset path requires ASCII URL-safe characters: " + path);
            byte[] data;
            try {
                checkSize(Files.size(file.toPath()), file);
                data = Files.readAllBytes(file.toPath());
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot read asset " + file, e);
            }
            checkSize(data.length, file);
            int index = 0;
            for (String key : sources.keySet())
                if (key.matches("com\\.codename1\\.generated\\.mvc\\.Asset[0-9]+")) index++;
            // Numbered by asset, not by source: the part classes must not move
            // the next asset's name, which incremental builds compare.
            String name = "Asset" + index;
            // One class per MiB of the asset, whose fill() decodes 1024 Base64
            // constants of 1 KiB: the method stays below the JVM's 64 KiB code
            // limit, each constant below the 64 KiB string limit, and load()
            // makes one call per MiB -- so
            // the size cap is a build-cost choice, not a class-file limit.
            int groups = (data.length + GROUP - 1) / GROUP;
            StringBuilder s =
                    new StringBuilder(
                            "package com.codename1.generated.mvc;\n"
                                    + "@com.codename1.backend.annotations.Generated final class "
                                    + name
                                    + " {\n"
                                    + "static final byte[] DATA = load();\n"
                                    + "static byte[] load() { byte[] data = new byte["
                                    + data.length
                                    + "];\n");
            for (int group = 0; group < groups; group++)
                s.append(name).append('_').append(group).append(".fill(data);\n");
            s.append("return data; }\n");
            // Decodes one Base64 chunk into data at o. Hand-written because the
            // backend runtime has no Base64 class to call, and a chunk is
            // standard Base64 with its padding, which this skips.
            s.append(
                    "static void put(String s, byte[] d, int o) {\n"
                            + "int acc = 0; int bits = 0; int n = s.length();\n"
                            + "for (int i = 0; i < n; i++) { char c = s.charAt(i); int v;\n"
                            + "if (c >= 'A' && c <= 'Z') v = c - 'A';\n"
                            + "else if (c >= 'a' && c <= 'z') v = c - 'a' + 26;\n"
                            + "else if (c >= '0' && c <= '9') v = c - '0' + 52;\n"
                            + "else if (c == '+') v = 62; else if (c == '/') v = 63;\n"
                            + "else continue;\n"
                            + "acc = ((acc << 6) | v) & 0xFFFF; bits += 6;\n"
                            + "if (bits >= 8) { bits -= 8; d[o++] = (byte) (acc >> bits); } }\n"
                            + "}\n}\n");
            sources.put("com.codename1.generated.mvc." + name, s.toString());
            for (int group = 0; group < groups; group++) {
                String part = name + "_" + group;
                int from = group * GROUP;
                int to = Math.min(data.length, from + GROUP);
                StringBuilder g =
                        new StringBuilder(
                                "package com.codename1.generated.mvc;\n"
                                        + "@com.codename1.backend.annotations.Generated final class "
                                        + part
                                        + " {\nstatic void fill(byte[] data) {\n");
                // Each KiB is a Base64 string constant, not a byte[] initializer.
                // An initializer is four instructions per byte, which ParparVM
                // turns into about 220 bytes of C: a 913 KiB script became one
                // 202 MB C file whose clang -O3 compile peaked at 16 GB and
                // starved a 16 GB CI runner. A string constant translates to
                // its own text, about 1.4 bytes of C per byte.
                java.util.Base64.Encoder base64 = java.util.Base64.getEncoder();
                for (int chunk = from; chunk < to; chunk += 1024) {
                    int len = Math.min(1024, to - chunk);
                    byte[] slice = new byte[len];
                    System.arraycopy(data, chunk, slice, 0, len);
                    g.append(name)
                            .append(".put(\"")
                            .append(base64.encodeToString(slice))
                            .append("\", data, ")
                            .append(chunk)
                            .append(");\n");
                }
                g.append("}\n");
                g.append("}\n");
                sources.put("com.codename1.generated.mvc." + part, g.toString());
            }
            registry.append("if(")
                    .append(MvcForms.q(path))
                    .append(
                            ".equals(request.pathFrom(0))) return new"
                                    + " com.codename1.backend.HttpServer.Response(200, ")
                    .append(MvcForms.q(mime(path)))
                    .append(", ")
                    .append(name)
                    .append(
                            ".DATA).header(\"Cache-Control\","
                                    + " \"no-cache\").header(\"X-Content-Type-Options\","
                                    + " \"nosniff\");\n");
        }
    }

    /// Bytes per generated part class.
    private static final int GROUP = 1024 * 1024;

    /// The largest asset embedded in the jar. It was 2 MiB, which a Codename
    /// One JavaScript-port bundle outgrows (issue 6353); past this the build's
    /// own cost (about 1.4 characters of source per byte, and the C a
    /// translation writes from it) argues for serving
    /// the file from disk.
    static final int MAX_ASSET = 32 * 1024 * 1024;

    private static void checkSize(long size, File file) {
        if (size > MAX_ASSET)
            throw new IllegalArgumentException(
                    "Embedded MVC assets must be at most 32 MiB; serve larger files with"
                            + " cn1.static.root: "
                            + file);
    }

    private static String mime(String path) {
        int dot = path.lastIndexOf('.');
        String ext = dot < 0 ? "" : path.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        if ("html".equals(ext) || "htm".equals(ext)) {
            return "text/html; charset=utf-8";
        }
        if ("css".equals(ext)) {
            return "text/css; charset=utf-8";
        }
        if ("js".equals(ext) || "mjs".equals(ext)) {
            return "text/javascript; charset=utf-8";
        }
        if ("json".equals(ext)) {
            return "application/json; charset=utf-8";
        }
        if ("svg".equals(ext)) {
            return "image/svg+xml";
        }
        if ("png".equals(ext)) {
            return "image/png";
        }
        if ("jpg".equals(ext) || "jpeg".equals(ext)) {
            return "image/jpeg";
        }
        if ("gif".equals(ext)) {
            return "image/gif";
        }
        if ("webp".equals(ext)) {
            return "image/webp";
        }
        if ("ico".equals(ext)) {
            return "image/x-icon";
        }
        if ("woff2".equals(ext)) {
            return "font/woff2";
        }
        if ("woff".equals(ext)) {
            return "font/woff";
        }
        if ("ttf".equals(ext)) {
            return "font/ttf";
        }
        if ("wasm".equals(ext)) {
            return "application/wasm";
        }
        if ("pdf".equals(ext)) {
            return "application/pdf";
        }
        if ("txt".equals(ext) || "md".equals(ext)) {
            return "text/plain; charset=utf-8";
        }
        if ("xml".equals(ext)) {
            return "application/xml";
        }
        if ("mp4".equals(ext)) {
            return "video/mp4";
        }
        if ("zip".equals(ext)) {
            return "application/zip";
        }
        return "application/octet-stream";
    }
}
