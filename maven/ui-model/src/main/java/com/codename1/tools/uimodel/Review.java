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
package com.codename1.tools.uimodel;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONStringer;
import org.json.JSONWriter;

/// The verdicts on a comparison, by people and by agents, in one file of the project.
///
/// The file is a log, one JSON object a line, that is only ever added to: it says who
/// decided what, when and why, and two writers -- the visualizer's window and a command
/// line -- can share it. A verdict names each change with a print of how it looked in every
/// size and mode, so a change that comes out differently later is open again.
///
/// What the file held at the base revision is history: those verdicts were on changes the base
/// has in it by now, and one of them must not approve the same thing happening once more.
final class Review {
    static final String APPROVED = "approved";
    static final String REJECTED = "rejected";
    private static final Object WRITING = new Object();
    private static final long LOCKED = 1L << 40;
    static final String COMMENT = "comment";
    static final String NEW = "new";
    /// Decided once, and different since.
    static final String REOPENED = "reopened";

    /// A verdict as it applies to one change.
    static final class Decision {
        final String state;
        final JSONObject entry;

        Decision(String state, JSONObject entry) {
            this.state = state;
            this.entry = entry;
        }
    }

    private final File file;
    private final Set<String> history;
    private final List<JSONObject> entries = new ArrayList<JSONObject>();
    /// Those of `entries` that decide.
    private final List<JSONObject> current = new ArrayList<JSONObject>();

    Review(File file) throws IOException {
        this(file, Collections.<String>emptyList());
    }

    /// @param history the lines the file had at the base revision
    Review(File file, Collection<String> history) throws IOException {
        this.file = file;
        this.history = new HashSet<String>(history);
        if (!file.isFile()) {
            return;
        }
        synchronized (WRITING) {
            try (FileChannel from = FileChannel.open(file.toPath(), StandardOpenOption.READ);
                    FileLock whole = shared(from)) {
                load(whole == null || whole.isValid() ? text(bytes(from)) : "");
            }
        }
    }

    /// Keeps whoever adds a verdict from being in the middle of it. Null where files cannot be locked.
    private static FileLock shared(FileChannel file) {
        try {
            return file.lock(LOCKED, 1, true);
        } catch (IOException noLocks) {
            return null;
        }
    }

    private static byte[] bytes(FileChannel file) throws IOException {
        ByteBuffer all = ByteBuffer.allocate((int) file.size());
        file.position(0);
        while (all.hasRemaining()) {
            if (file.read(all) < 0) {
                break;
            }
        }
        return Arrays.copyOf(all.array(), all.position());
    }

    private static String text(byte[] file) {
        return new String(file, StandardCharsets.UTF_8);
    }

    /// Whether `line` breaks off: a program that was ended while it wrote leaves the beginning of an entry, and
    /// nobody was told that verdict had been recorded. In one that somebody edited there is something that cannot
    /// be the beginning of an entry, and that is a mistake to be told about and not to be left out.
    private static boolean isHalf(String line) {
        boolean quoted = false;
        // What closes the objects and lists that are open.
        StringBuilder open = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    quoted = false;
                    if (i + 1 < line.length() && ",:}]".indexOf(line.charAt(i + 1)) < 0) {
                        return false;
                    }
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == '{' || c == '[') {
                open.append(c == '{' ? '}' : ']');
            } else if (c == '}' || c == ']') {
                int last = open.length() - 1;
                if (last < 0 || open.charAt(last) != c) {
                    return false;
                }
                open.setLength(last);
            }
        }
        return line.startsWith("{") && (quoted || open.length() > 0);
    }

    /// Takes the entries of `text` for all there are. Returns false when the last line is only half of one.
    private boolean load(String text) throws IOException {
        entries.clear();
        current.clear();
        int n = 0;
        String[] lines = text.split("\r?\n", -1);
        for (String line : lines) {
            n++;
            if (line.trim().length() > 0) {
                try {
                    JSONObject e = new JSONObject(line);
                    for (int i = 0; e.has("changes") && i < e.getJSONArray("changes").length(); i++) {
                        e.getJSONArray("changes").getJSONObject(i).getString("id");
                    }
                    entries.add(e);
                    if (!history.contains(line)) {
                        current.add(e);
                    }
                } catch (JSONException e) {
                    if (n == lines.length && isHalf(line)) {
                        System.err.println("ui-diff: " + file + " ends in the middle of an entry, which is left out: "
                                + line);
                        return false;
                    }
                    throw new IOException(file + ":" + n + " is not a review entry (a merge conflict?): "
                            + e.getMessage(), e);
                }
            }
        }
        return true;
    }

    /// The last verdict on change `id`, against how it looks now in each size and mode.
    Decision decide(String id, JSONObject prints) {
        for (int i = current.size() - 1; i >= 0; i--) {
            JSONObject e = current.get(i);
            JSONObject c = change(e, id);
            if (c != null && !COMMENT.equals(e.optString("verdict"))) {
                return new Decision(holds(prints, c.optJSONObject("prints")) ? e.optString("verdict") : REOPENED, e);
            }
        }
        return new Decision(NEW, null);
    }

    /// Whether everything in `now` was seen when the verdict was given: a run of fewer sizes
    /// leaves it standing, and one that shows the change in a new size only if it is the same.
    private static boolean holds(JSONObject now, JSONObject then) {
        if (then == null) {
            return false;
        }
        Set<String> seen = new HashSet<String>();
        for (String variant : then.keySet()) {
            seen.add(then.getString(variant));
        }
        for (String variant : now.keySet()) {
            String print = now.getString(variant);
            if (then.has(variant) ? !Change.isSamePrint(print, then.getString(variant)) : !isIn(seen, print)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIn(Set<String> prints, String print) {
        for (String p : prints) {
            if (Change.isSamePrint(p, print)) {
                return true;
            }
        }
        return false;
    }

    /// Every entry about change `id`, oldest first.
    List<JSONObject> about(String id) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject e : entries) {
            if (change(e, id) != null) {
                out.add(e);
            }
        }
        return out;
    }

    /// Whether somebody rejected change `id` by itself and nobody has approved it since. A verdict
    /// it was only given along with the change it follows from is that one's.
    boolean isRejectedByItself(String id) {
        for (int i = current.size() - 1; i >= 0; i--) {
            JSONObject e = current.get(i);
            JSONObject c = change(e, id);
            if (c == null || COMMENT.equals(e.optString("verdict"))) {
                continue;
            }
            if (APPROVED.equals(e.optString("verdict"))) {
                return false;
            }
            if (!isGivenWithAnother(e, c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isGivenWithAnother(JSONObject entry, JSONObject change) {
        return change.has("follows") && change(entry, change.getString("follows")) != null;
    }

    private static JSONObject change(JSONObject entry, String id) {
        JSONArray changes = entry.optJSONArray("changes");
        for (int i = 0; changes != null && i < changes.length(); i++) {
            JSONObject c = changes.optJSONObject(i);
            if (c != null && id.equals(c.optString("id"))) {
                return c;
            }
        }
        return null;
    }

    /// The last verdict on every change that is not in `present` any more: a rejected one
    /// has been resolved, an approved one was taken back.
    List<JSONObject> gone(Collection<String> present) {
        Map<String, JSONObject> last = new LinkedHashMap<String, JSONObject>();
        for (JSONObject e : current) {
            JSONArray changes = e.optJSONArray("changes");
            if (COMMENT.equals(e.optString("verdict")) || changes == null) {
                continue;
            }
            for (int i = 0; i < changes.length(); i++) {
                JSONObject c = changes.getJSONObject(i);
                if (isGivenWithAnother(e, c)) {
                    // Decided with the change it follows from, which speaks for both.
                    last.remove(c.getString("id"));
                    continue;
                }
                last.remove(c.getString("id"));
                last.put(c.getString("id"), new JSONObject().put("id", c.getString("id"))
                        .put("what", c.optString("what")).put("screen", e.optString("screen"))
                        .put("key", e.optString("key", e.optString("screen")))
                        .put("source", e.optString("source"))
                        .put("prints", c.has("prints") ? c.getJSONObject("prints") : new JSONObject())
                        .put("verdict", e.optString("verdict")).put("by", e.optString("by"))
                        .put("role", e.optString("role")).put("when", e.optString("when"))
                        .put("reason", e.optString("reason")));
            }
        }
        last.keySet().removeAll(present);
        return new ArrayList<JSONObject>(last.values());
    }

    /// Appends an entry about `changes` of `screen`, both as a report has them, and about the `followers` of the
    /// one change it is on, which are decided with it. Not what somebody has rejected by itself: that one is on
    /// the list, and approving another does not answer it.
    void add(String verdict, String by, String role, JSONObject screen, String reason, List<JSONObject> changes,
            List<JSONObject> followers) throws IOException {
        File dir = file.getAbsoluteFile().getParentFile();
        Proc.mkdirs(dir);
        // The window and a shell can both have something to say, and a verdict on a screen is a long line. The
        // lock of a file is against other programs: two threads of this one it would fail for. It is on a byte
        // the file never gets to, because Windows lets nobody read what is locked.
        synchronized (WRITING) {
            try (FileChannel to = FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ,
                    StandardOpenOption.WRITE); FileLock alone = to.lock(LOCKED, 1, false)) {
                // As it is now: another can have rejected one of the followers since this was read.
                byte[] was = bytes(to);
                int end = was.length;
                if (!load(text(was))) {
                    while (end > 0 && was[end - 1] != '\n') {
                        end--;
                    }
                }
                List<JSONObject> all = new ArrayList<JSONObject>(changes);
                for (JSONObject c : followers) {
                    if (!APPROVED.equals(verdict) || !isRejectedByItself(c.getString("id"))) {
                        all.add(c);
                    }
                }
                String line = entry(verdict, by, role, screen, reason, all);
                // Somebody edited it and left out the last line's end: this would become part of that line.
                String start = end == 0 || was[end - 1] == '\n' ? "" : System.lineSeparator();
                ByteBuffer bytes = ByteBuffer.wrap((start + line + System.lineSeparator())
                        .getBytes(StandardCharsets.UTF_8));
                to.truncate(end);
                to.position(end);
                while (alone.isValid() && bytes.hasRemaining()) {
                    to.write(bytes);
                }
                JSONObject added = new JSONObject(line);
                entries.add(added);
                current.add(added);
            }
        }
    }

    private static String entry(String verdict, String by, String role, JSONObject screen, String reason,
            List<JSONObject> changes) {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONWriter w = new JSONStringer().object();
        w.key("when").value(iso.format(new Date())).key("by").value(by).key("role").value(role);
        w.key("verdict").value(verdict).key("screen").value(screen.getString("name"));
        w.key("key").value(Report.key(screen));
        w.key("source").value(screen.optString("source")).key("reason").value(reason);
        w.key("changes").array();
        for (JSONObject c : changes) {
            w.object().key("id").value(c.getString("id")).key("prints").value(c.getJSONObject("prints"))
                    .key("what").value(c.optString("summary"));
            if (c.has("follows")) {
                w.key("follows").value(c.getString("follows"));
            }
            w.endObject();
        }
        return w.endArray().endObject().toString();
    }

    File getFile() {
        return file;
    }
}
