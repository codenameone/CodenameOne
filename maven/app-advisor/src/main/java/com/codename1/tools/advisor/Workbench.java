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
package com.codename1.tools.advisor;

import com.codename1.build.shared.BuildHints;
import com.codename1.maven.AppIcon;
import com.codename1.maven.StoreMetadata;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The files of a project while they are changed in the window: reads one, writes it back without
/// touching a line nobody changed, compiles it and takes a change back.
final class Workbench {
    private static final long LARGEST = 2000000;
    private static final int KEYS = 200;
    /// Lines before times lines after, above which only the ends of a file are compared.
    private static final long LARGEST_CHANGE = 4000000;

    private final Project project;
    private final SourceCompiler compiler;
    /// The Java sources changed since the last build, by path, with the time of the change.
    private final Map<String, Long> changed = new TreeMap<String, Long>();
    /// What a file had before the last change, and what the change wrote. Null for no file.
    private final Map<String, byte[][]> undo = new HashMap<String, byte[][]>();

    Workbench(Project project, List<File> classpath) throws IOException {
        this.project = project;
        this.compiler = new SourceCompiler(project.classes(), classpath);
    }

    SourceCompiler compiler() {
        return compiler;
    }

    /// Takes over what another changed that no build has compiled since.
    void follow(Workbench old) throws IOException {
        undo.putAll(old.undo);
        for (Map.Entry<String, Long> c : old.changed.entrySet()) {
            File source = file(c.getKey());
            if (source.isFile()) {
                File built = compiler.built(SourceCompiler.type(c.getKey(), read(c.getKey())));
                if (built == null || built.lastModified() < c.getValue()) {
                    changed.put(c.getKey(), c.getValue());
                }
            }
        }
        if (!changed.isEmpty()) {
            // cn1-rule: DropsProblems - what is wrong in them is asked for again with the next report, which
            // compiles them too
            compile();
        }
    }

    File file(String path) throws IOException {
        File f = new File(path);
        return f.isAbsolute() ? f : new File(project.root(), path);
    }

    /// The text of a file with its lines ending in a line feed; of one to make, what it starts with.
    String read(String path) throws IOException {
        File f = file(path);
        if (!f.exists()) {
            return f.getName().equals(StoreMetadata.APPLE_AGE_RATING_FILE) ? StoreMetadata.ageRatingTemplate() : "";
        }
        if (!isText(path)) {
            throw new IOException(path + " is not a text file");
        }
        return decode(path, Files.readAllBytes(f.toPath())).replace("\r\n", "\n").replace('\r', '\n');
    }

    /// Whether the window can edit it, there or to be made.
    boolean isText(String path) throws IOException {
        File f = file(path);
        return path.matches("(?i).*\\.(java|kt|properties|xml|json|css|txt|md|gradle|kts|fxml|js|html)")
                && !f.isDirectory() && f.length() < LARGEST;
    }

    /// The name of its language in the editor.
    static String language(String path) {
        String end = path.substring(path.lastIndexOf('.') + 1);
        return "kt".equals(end) || "kts".equals(end) || "gradle".equals(end) ? "kotlin" : "fxml".equals(end) ? "xml" : end;
    }

    private Charset charset(String path) {
        return path.equals(project.path(project.settings())) ? SettingsFile.CHARSET : StandardCharsets.UTF_8;
    }

    private String decode(String path, byte[] b) throws IOException {
        try {
            return charset(path).newDecoder().decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            throw new IOException(path + " is not UTF-8, and writing it back would damage it", e);
        }
    }

    /// Writes a text over a file that still has `base`, and compiles it when it is Java.
    List<SourceCompiler.Mark> save(String path, String base, String text) throws IOException {
        if (!isText(path)) {
            throw new IOException(path + " cannot be changed here");
        }
        File f = file(path);
        if (!read(path).equals(base)) {
            throw new IOException(path + " was changed by another program. Open it again.");
        }
        byte[] old = f.isFile() ? Files.readAllBytes(f.toPath()) : null;
        String merged = merge(old == null ? "" : decode(path, old), text);
        if (charset(path) != StandardCharsets.UTF_8) {
            merged = escape(merged);
        }
        write(path, old, merged.getBytes(charset(path)));
        return path.endsWith(".java") ? compile(path) : new ArrayList<SourceCompiler.Mark>();
    }

    /// Whether what was written needs a build before a rule that reads classes can see it.
    boolean needsBuild(String path) {
        return path.endsWith(".kt") || path.endsWith(".java") && !isCompiledHere(path);
    }

    /// Sources a compatibility layer reads are relocated by the build, which this does not do.
    private static boolean isCompiledHere(String path) {
        return !path.matches(".*src/main/(android|desktop|kmp|unity|python)/.*") && !path.contains("/src/test/");
    }

    private List<SourceCompiler.Mark> compile(String path) throws IOException {
        if (!isCompiledHere(path)) {
            return new ArrayList<SourceCompiler.Mark>();
        }
        changed.put(path, System.currentTimeMillis());
        return compile();
    }

    /// All that changed goes together: one class may use what another just got.
    private List<SourceCompiler.Mark> compile() throws IOException {
        Map<String, String> sources = new TreeMap<String, String>();
        for (String p : changed.keySet()) {
            if (file(p).isFile()) {
                sources.put(p, read(p));
            }
        }
        return sources.isEmpty() ? new ArrayList<SourceCompiler.Mark>() : compiler.compile(sources);
    }

    List<SourceCompiler.Mark> check(String path, String text) throws IOException {
        return path.endsWith(".java") && isCompiledHere(path) ? compiler.check(path, text)
                : new ArrayList<SourceCompiler.Mark>();
    }

    /// Puts back what the last change of a file replaced.
    ///
    /// Answers what the compiler says of the text that is back.
    List<SourceCompiler.Mark> undo(String path) throws IOException {
        byte[][] u = undo.get(path);
        File f = file(path);
        if (u == null) {
            throw new IOException("There is no change of " + path + " to take back");
        }
        if (!f.isFile() || !Arrays.equals(Files.readAllBytes(f.toPath()), u[1])) {
            throw new IOException(path + " was changed since, so it is left alone");
        }
        if (u[0] == null) {
            Files.delete(f.toPath());
            if (path.endsWith(".java") && isCompiledHere(path)) {
                // Nothing compiles it any more, so nothing else would take its classes away. A test of the
                // same name never had any here: those are the application's.
                compiler.forget(SourceCompiler.type(path, new String(u[1], charset(path))));
                changed.remove(path);
            }
        } else {
            Files.write(f.toPath(), u[0]);
        }
        undo.remove(path);
        return !path.endsWith(".java") ? new ArrayList<SourceCompiler.Mark>() : f.isFile() ? compile(path) : compile();
    }

    boolean canUndo(String path) {
        return undo.containsKey(path);
    }

    /// Fills what is transparent in an icon with the colour the picture has nearest to its edge.
    void fillIcon(String path) throws IOException {
        File f = file(path);
        byte[] old = Files.readAllBytes(f.toPath());
        BufferedImage in = javax.imageio.ImageIO.read(f);
        if (in == null || !AppIcon.read(f).isTransparent()) {
            throw new IOException(path + " has nothing to fill");
        }
        int fill = edge(in);
        BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < in.getHeight(); y++) {
            for (int x = 0; x < in.getWidth(); x++) {
                int p = in.getRGB(x, y);
                int a = p >>> 24;
                int rgb = 0;
                for (int shift = 16; shift >= 0; shift -= 8) {
                    rgb |= ((p >> shift & 0xff) * a + (fill >> shift & 0xff) * (255 - a) + 127) / 255 << shift;
                }
                out.setRGB(x, y, rgb);
            }
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(out, "png", png);
        write(path, old, png.toByteArray());
    }

    /// The commonest colour among the first opaque pixels from each side; white when there is none.
    private static int edge(BufferedImage in) {
        Map<Integer, Integer> votes = new TreeMap<Integer, Integer>();
        int w = in.getWidth();
        int h = in.getHeight();
        for (int i = 0; i < w + h; i++) {
            boolean row = i >= w;
            int length = row ? w : h;
            for (int side = 0; side < 2; side++) {
                for (int d = 0; d < length; d++) {
                    int at = side == 0 ? d : length - 1 - d;
                    int p = row ? in.getRGB(at, i - w) : in.getRGB(i, at);
                    if (p >>> 24 == 255) {
                        // Near colours are one, or a gradient has no winner.
                        int key = p & 0xf0f0f0;
                        votes.put(key, votes.containsKey(key) ? votes.get(key) + 1 : 1);
                        break;
                    }
                }
            }
        }
        int best = 0xffffff;
        int most = 0;
        for (Map.Entry<Integer, Integer> v : votes.entrySet()) {
            if (v.getValue() > most) {
                most = v.getValue();
                best = v.getKey() == 0xf0f0f0 ? 0xffffff : v.getKey() | v.getKey() >> 4;
            }
        }
        return best;
    }

    private void write(String path, byte[] old, byte[] now) throws IOException {
        File f = file(path);
        if (f.getParentFile() != null) {
            Files.createDirectories(f.getParentFile().toPath());
        }
        Files.write(f.toPath(), now);
        undo.put(path, new byte[][] {old, now});
    }

    /// `text` with the line ends of `old`: a line nobody changed keeps its own.
    static String merge(String old, String text) {
        List<String> before = new ArrayList<String>();
        List<String> ends = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < old.length(); i++) {
            char c = old.charAt(i);
            if (c == '\n' || c == '\r') {
                before.add(old.substring(start, i));
                boolean both = c == '\r' && i + 1 < old.length() && old.charAt(i + 1) == '\n';
                ends.add(both ? "\r\n" : String.valueOf(c));
                i += both ? 1 : 0;
                start = i + 1;
            }
        }
        before.add(old.substring(start));
        String usual = ends.isEmpty() ? "\n" : ends.get(0);
        List<String> after = Suggestion.lines(text);
        int head = 0;
        while (head < Math.min(before.size(), after.size()) && before.get(head).equals(after.get(head))) {
            head++;
        }
        int tail = 0;
        while (tail < Math.min(before.size(), after.size()) - head
                && before.get(before.size() - 1 - tail).equals(after.get(after.size() - 1 - tail))) {
            tail++;
        }
        int[] middle = same(before.subList(head, before.size() - tail), after.subList(head, after.size() - tail));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < after.size(); i++) {
            sb.append(after.get(i));
            if (i + 1 < after.size()) {
                int from = i < head ? i : i >= after.size() - tail ? i + before.size() - after.size()
                        : middle[i - head] < 0 ? -1 : middle[i - head] + head;
                sb.append(from >= 0 && from < ends.size() ? ends.get(from) : usual);
            }
        }
        return sb.toString();
    }

    /// For each line of `b` the line of `a` it is, or -1: the longest common part of two texts.
    private static int[] same(List<String> a, List<String> b) {
        int[] out = new int[b.size()];
        Arrays.fill(out, -1);
        if ((long) a.size() * b.size() > LARGEST_CHANGE) {
            return out;
        }
        int[][] common = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                common[i][j] = a.get(i).equals(b.get(j)) ? common[i + 1][j + 1] + 1
                        : Math.max(common[i + 1][j], common[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        while (i < a.size() && j < b.size()) {
            if (a.get(i).equals(b.get(j))) {
                out[j++] = i++;
            } else if (common[i + 1][j] >= common[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return out;
    }

    /// What a properties file cannot hold as it is.
    private static String escape(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0xff) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /// What can be written at `offset`.
    List<SourceCompiler.Member> complete(String path, String text, int offset) throws IOException {
        if (path.endsWith(".java") && isCompiledHere(path)) {
            return compiler.members(path, text, offset);
        }
        List<SourceCompiler.Member> out = new ArrayList<SourceCompiler.Member>();
        if (!path.equals(project.path(project.settings()))) {
            return out;
        }
        // cn1-rule: LineStartEveryTime - a line of the settings is looked up once for a key press
        String line = text.substring(text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1, offset);
        int eq = line.indexOf('=');
        if (offset > 0 && text.charAt(offset - 1) == '\n') {
            line = "";
        }
        // The editor replaces the word at the cursor, so what is before its last dot stays.
        String typed = eq < 0 ? line : line.substring(0, eq);
        if (eq >= 0) {
            BuildHints.Hint h = BuildHints.byName(BuildHints.strip(typed.trim()));
            if (h != null) {
                for (String v : values(h)) {
                    out.add(new SourceCompiler.Member(v, v, "value", h.name()));
                }
            }
            return out;
        }
        String done = typed.substring(0, typed.lastIndexOf('.') + 1);
        for (BuildHints.Hint h : BuildHints.entries()) {
            String key = BuildHints.ARG_PREFIX + h.name();
            if (!h.isDynamic() && key.startsWith(typed) && out.size() < KEYS) {
                String doc = h.doc() == null ? "" : h.doc();
                out.add(new SourceCompiler.Member(key.substring(done.length()), key.substring(done.length()) + '=', "hint",
                        doc.length() > 80 ? doc.substring(0, 80) + "..." : doc));
            }
        }
        return out;
    }

    private static List<String> values(BuildHints.Hint h) {
        return h.type() == com.codename1.build.shared.HintType.BOOLEAN ? Arrays.asList("true", "false") : h.values();
    }

    void close() throws IOException {
        compiler.close();
    }
}
