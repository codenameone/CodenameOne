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
package com.codename1.presentation;

import com.codename1.impl.office.ClipSource;
import com.codename1.impl.office.Protobuf;
import com.codename1.impl.office.Snappy;
import com.codename1.impl.office.ZipParts;
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.chart.View3D;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Reads a modern Keynote package: a zip of `Index/*.iwa` object archives, `Data/` media and
/// preview images.
///
/// Each `.iwa` is Snappy compressed in Apple's chunk framing. Decompressed, it is a run of
/// length-prefixed `ArchiveInfo` messages, each followed by the payloads it describes. Every
/// payload is a protobuf message with an object identifier and a type number; objects name
/// each other by identifier. The field and type numbers used here were written from public
/// descriptions of the format and cover the common archives only: geometry, shape fill and
/// stroke, text with bold, italic, size, font and colour, images, placeholders and notes.
/// A slide that yields nothing is shown as its thumbnail picture, with a warning, rather than
/// left blank.
final class KeynoteReader {
    private static final int MAX_OBJECTS = 200000;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_SLIDES = 5000;
    private static final char PARAGRAPH_SEPARATOR = (char) 0x2029;
    private static final char LINE_SEPARATOR = (char) 0x2028;
    private static final char OBJECT_ANCHOR = (char) 0xfffc;

    private static final int T_DOCUMENT = 1;
    private static final int T_SHOW = 2;
    private static final int T_SLIDE_NODE = 4;
    private static final int T_RECORDING = 16;
    private static final int T_RECORDING_EVENTS = 17;
    private static final int T_RECORDING_MOVIE = 18;
    private static final int T_SLIDE = 5;
    private static final int T_PLACEHOLDER = 7;
    private static final int T_SLIDE_STYLE = 9;
    private static final int T_NOTE = 15;
    private static final int T_STORAGE = 2001;
    private static final int T_SHAPE_INFO = 2011;
    private static final int T_CHAR_STYLE = 2021;
    private static final int T_PARA_STYLE = 2022;
    private static final int T_LIST_STYLE = 2023;
    // the label type of a list level (TSWP.ListStyleArchive field 11) that draws a character
    private static final int LABEL_TEXT = 2;
    // the indent DocumentLayout already adds per list level, taken out of Keynote's own
    private static final float LAYOUT_LIST_INDENT = 18;
    // the room a character bullet takes before its text, as a fraction of the text size
    private static final float BULLET_GAP = 0.55f;
    private static final int T_SHAPE = 3004;
    private static final int T_IMAGE = 3005;
    private static final int T_SHAPE_STYLE = 3016;
    private static final int T_MASK = 3006;
    private static final int T_MOVIE = 3007;
    private static final int T_GROUP = 3008;
    // movies are stored as they are, so a package of them is as large as the movies; the zip
    // budget still grows only with the package, at the ratio no bomb stays under
    private static final long PACKAGE_CEILING = 3L * 1024 * 1024 * 1024 + 512L * 1024 * 1024;
    private static final int MAX_GROUP_DEPTH = 32;
    private static final int T_TEXT_SHAPE_STYLE = 2025;
    private static final int T_CONNECTION_LINE = 3009;
    private static final int T_CHART_DRAWABLE = 5021;
    // TSCH.ChartArchive, an extension of TSCH.ChartDrawableArchive
    private static final int CHART_EXTENSION = 10000;
    // TSCH.ChartType values 1 to 9 and 12 to 19, in enum order; null where unmapped
    private static final String[] CHART_KINDS = {null, ChartElement.COLUMN, ChartElement.BAR,
        ChartElement.LINE, ChartElement.AREA, ChartElement.PIE, ChartElement.COLUMN,
        ChartElement.BAR, ChartElement.AREA, ChartElement.SCATTER, null, null,
        ChartElement.COLUMN, ChartElement.BAR, ChartElement.LINE, ChartElement.AREA,
        ChartElement.PIE, ChartElement.COLUMN, ChartElement.BAR, ChartElement.AREA};
    private static final int T_PACKAGE_METADATA = 11006;

    private final Map<Long, Integer> types = new HashMap<Long, Integer>();
    private final Map<Long, byte[]> payloads = new HashMap<Long, byte[]>();
    private final Map<Long, String> dataNames = new HashMap<Long, String>();
    private final Map<String, Picture> clips = new HashMap<String, Picture>();
    private final List<String> warnings = new ArrayList<String>();
    private final Set<String> warned = new HashSet<String>();
    private final Map<String, ClipSource> media = new HashMap<String, ClipSource>();
    private Map<String, byte[]> parts;
    private int counter;
    // the transition the slide read last leaves by, as Keynote stores it (see [#leaving])
    private Transition leaving;
    // a Pages body: the U+FFFC placeholders of objects anchored in the text are not read
    private boolean dropAnchors;

    private KeynoteReader() {
    }

    static Presentation read(InputStream in) throws IOException {
        return new KeynoteReader().readPackage(in);
    }

    private void warn(String w) {
        if (warned.add(w)) {
            warnings.add(w);
        }
    }

    /// Reads a package from a file or a package directory, leaving its sounds and movies
    /// there: they are read only when played or saved, so the file must stay as it is while
    /// the presentation is open (see [ClipSource]).
    static Presentation read(String path) throws IOException {
        KeynoteReader r = new KeynoteReader();
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fs.isDirectory(path)) {
            r.parts = new LinkedHashMap<String, byte[]>();
            r.readDirectory(path.endsWith("/") ? path : path + "/", "", new long[] {PACKAGE_CEILING}, 0);
        } else {
            r.parts = ZipParts.readFile(path, "Keynote", ZipParts.MAX_TOTAL, PACKAGE_CEILING, r.media);
        }
        return r.readParts();
    }

    private void readDirectory(String dir, String prefix, long[] left, int depth) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (depth > 16) {
            throw new IOException("The Keynote package nests folders too deeply");
        }
        String[] names = fs.listFiles(dir);
        for (int i = 0; names != null && i < names.length; i++) {
            String n = names[i];
            if (n.startsWith(dir)) {
                // a file system that answers whole paths rather than names
                n = n.substring(dir.length());
            }
            while (n.endsWith("/")) {
                n = n.substring(0, n.length() - 1);
            }
            if (n.length() == 0 || ".".equals(n) || "..".equals(n) || n.indexOf('/') >= 0) {
                continue;
            }
            String file = dir + n;
            String name = prefix + n;
            if (fs.isDirectory(file) || fs.isDirectory(file + "/")) {
                readDirectory(file + "/", name + "/", left, depth + 1);
            } else if (ClipSource.isMedia(name)) {
                media.put(name, ClipSource.file(file, name));
                parts.put(name, new byte[0]);
            } else {
                long len = fs.getLength(file);
                left[0] -= len;
                if (left[0] < 0 || len > Integer.MAX_VALUE - 16) {
                    throw new IOException("The Keynote package is larger than " + PACKAGE_CEILING + " bytes");
                }
                byte[] b = new byte[(int) len];
                InputStream in = fs.openInputStream(file);
                try {
                    int p = 0;
                    while (p < b.length) {
                        int r = in.read(b, p, b.length - p);
                        if (r < 0) {
                            throw new IOException("The Keynote package changed while it was read");
                        }
                        p += r;
                    }
                } finally {
                    in.close();
                }
                parts.put(name, b);
            }
        }
    }

    /// A clip or narration track: left in its package when the package was read from a file,
    /// otherwise the bytes read with the rest.
    static Picture clip(Map<String, byte[]> parts, Map<String, ClipSource> media, String id,
            String name, String mime, float width, float height) {
        ClipSource s = media.get(name);
        return s != null ? Picture.streamed(id, s, mime, width, height)
                : new Picture(id, parts.get(name), mime, width, height, null);
    }

    /// The body text of a Pages document: the same `Index/*.iwa` object archives as Keynote,
    /// whose main text is a `TSWP.StorageArchive` (2001) of kind body (field 1, 0). The
    /// longest such storage is the document's body; the others are text boxes, headers and
    /// table cells, which are not read. Objects anchored in the text (pictures, tables,
    /// shapes) stand in it as U+FFFC and are dropped.
    static List<Block> pagesBody(byte[] data) throws IOException {
        KeynoteReader r = new KeynoteReader();
        r.parts = ZipParts.read(new ByteArrayInputStream(data), "Pages", ZipParts.MAX_TOTAL, PACKAGE_CEILING);
        int budget = Snappy.DEFAULT_LIMIT;
        boolean iwa = false;
        Iterator<Map.Entry<String, byte[]>> entries = r.parts.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<String, byte[]> e = entries.next();
            String n = e.getKey();
            if (n.endsWith(".iwph")) {
                throw new IOException("This Pages document is encrypted");
            }
            if (n.startsWith("Index/") && n.endsWith(".iwa")) {
                byte[] raw = Snappy.decompressIwa(e.getValue(), budget);
                budget -= raw.length;
                r.readArchive(raw);
                iwa = true;
            }
        }
        if (!iwa) {
            throw new IOException("This Pages document was saved by a Pages older than 2013, which is not supported");
        }
        long best = -1;
        int bestLength = -1;
        Iterator<Map.Entry<Long, Integer>> it = r.types.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Integer> e = it.next();
            if (e.getValue().intValue() != T_STORAGE) {
                continue;
            }
            Protobuf st = msg(r.payloads.get(e.getKey()));
            long kind = 0;
            int length = 0;
            while (st.next()) {
                if (st.field() == 1 && st.wireType() == Protobuf.VARINT) {
                    kind = st.varint();
                } else if (st.field() == 3 && st.wireType() == Protobuf.BYTES) {
                    length += st.string().length();
                }
            }
            if (kind == 0 && length > bestLength) {
                best = e.getKey().longValue();
                bestLength = length;
            }
        }
        if (best < 0) {
            throw new IOException("This Pages document has no body text");
        }
        r.dropAnchors = true;
        return r.storage(best).blocks;
    }

    private static String withoutAnchors(String s) {
        if (s.indexOf(OBJECT_ANCHOR) < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c != OBJECT_ANCHOR) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private Presentation readPackage(InputStream in) throws IOException {
        parts = ZipParts.read(in, "Keynote", ZipParts.MAX_TOTAL, PACKAGE_CEILING);
        return readParts();
    }

    private Presentation readParts() throws IOException {
        byte[] index = parts.get("Index.zip");
        if (index != null) {
            // a package saved as a directory keeps its archives in a zip of their own, which
            // zipping the directory nests inside the package
            Map<String, byte[]> inner = ZipParts.read(new ByteArrayInputStream(index), "Keynote index");
            for (Map.Entry<String, byte[]> e : inner.entrySet()) {
                if (!parts.containsKey(e.getKey())) {
                    parts.put(e.getKey(), e.getValue());
                }
            }
        }
        boolean iwa = false;
        String apxl = null;
        Iterator<String> names = parts.keySet().iterator();
        while (names.hasNext()) {
            String n = names.next();
            if (n.endsWith(".iwph")) {
                throw new IOException("This Keynote presentation is encrypted");
            }
            if ("index.apxl".equals(n) || n.endsWith("/index.apxl")
                    || "index.apxl.gz".equals(n) || n.endsWith("/index.apxl.gz")) {
                apxl = n;
            }
            if (n.startsWith("Index/") && n.endsWith(".iwa")) {
                iwa = true;
            }
        }
        if (!iwa && apxl != null) {
            return Keynote09Reader.read(parts, apxl, media);
        }
        if (!iwa) {
            throw new IOException("Not a Keynote package: no Index/*.iwa archives");
        }
        // one budget for every archive: Snappy expands about twenty times, so a cap per
        // archive would let a package of many archives unpack to gigabytes
        int budget = Snappy.DEFAULT_LIMIT;
        Iterator<Map.Entry<String, byte[]>> entries = parts.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<String, byte[]> e = entries.next();
            String n = e.getKey();
            if (n.startsWith("Index/") && n.endsWith(".iwa")) {
                byte[] raw = Snappy.decompressIwa(e.getValue(), budget);
                budget -= raw.length;
                readArchive(raw);
            }
        }
        readMetadata();
        return build();
    }

    private void readArchive(byte[] raw) throws IOException {
        int[] at = new int[1];
        while (at[0] < raw.length) {
            long infoLen = Protobuf.readVarint(raw, at, raw.length);
            if (infoLen < 0 || infoLen > raw.length - at[0]) {
                throw new IOException("Damaged Keynote archive: bad header length");
            }
            Protobuf info = new Protobuf(raw, at[0], (int) infoLen);
            at[0] += (int) infoLen;
            long id = -1;
            List<long[]> msgs = new ArrayList<long[]>();
            while (info.next()) {
                if (info.field() == 1 && info.wireType() == Protobuf.VARINT) {
                    id = info.varint();
                } else if (info.field() == 2 && info.wireType() == Protobuf.BYTES) {
                    Protobuf mi = info.message();
                    long type = 0;
                    long len = 0;
                    while (mi.next()) {
                        if (mi.wireType() == Protobuf.VARINT) {
                            if (mi.field() == 1) {
                                type = mi.varint();
                            } else if (mi.field() == 3) {
                                len = mi.varint();
                            }
                        }
                    }
                    msgs.add(new long[] {type, len});
                }
            }
            for (int i = 0; i < msgs.size(); i++) {
                long[] m = msgs.get(i);
                if (m[1] < 0 || m[1] > raw.length - at[0]) {
                    throw new IOException("Damaged Keynote archive: bad object length");
                }
                int len = (int) m[1];
                if (i == 0 && id >= 0) {
                    if (types.size() >= MAX_OBJECTS) {
                        throw new IOException("Keynote package has too many objects");
                    }
                    byte[] b = new byte[len];
                    System.arraycopy(raw, at[0], b, 0, len);
                    Long key = Long.valueOf(id);
                    types.put(key, Integer.valueOf((int) m[0]));
                    payloads.put(key, b);
                }
                at[0] += len;
            }
        }
    }

    private void readMetadata() throws IOException {
        Iterator<Map.Entry<Long, Integer>> it = types.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Integer> e = it.next();
            if (e.getValue().intValue() != T_PACKAGE_METADATA) {
                continue;
            }
            Protobuf p = msg(payloads.get(e.getKey()));
            while (p.next()) {
                if (p.field() == 3 && p.wireType() == Protobuf.BYTES) {
                    readDataInfo(p.message());
                }
            }
        }
    }

    private void readDataInfo(Protobuf d) throws IOException {
        long id = -1;
        String preferred = null;
        String file = null;
        while (d.next()) {
            if (d.field() == 1 && d.wireType() == Protobuf.VARINT) {
                id = d.varint();
            } else if (d.field() == 3 && d.wireType() == Protobuf.BYTES) {
                preferred = d.string();
            } else if (d.field() == 4 && d.wireType() == Protobuf.BYTES) {
                file = d.string();
            }
        }
        if (id >= 0) {
            dataNames.put(Long.valueOf(id), file != null ? file : preferred);
        }
    }

    private static Protobuf msg(byte[] b) {
        return new Protobuf(b, 0, b.length);
    }

    private static Protobuf empty() {
        return new Protobuf(new byte[0], 0, 0);
    }

    private Protobuf object(long id, int type) {
        if (typeOf(id) != type) {
            return null;
        }
        return msg(payloads.get(Long.valueOf(id)));
    }

    private int typeOf(long id) {
        Integer t = types.get(Long.valueOf(id));
        return t == null ? -1 : t.intValue();
    }

    /// The identifier inside a `TSP.Reference` at the reader's current field, or -1.
    private static long ref(Protobuf p) throws IOException {
        if (p.wireType() != Protobuf.BYTES) {
            return -1;
        }
        Protobuf r = p.message();
        while (r.next()) {
            if (r.field() == 1 && r.wireType() == Protobuf.VARINT) {
                return r.varint();
            }
        }
        return -1;
    }

    /// The first nested message with this field number, or null.
    private static Protobuf sub(Protobuf p, int field) throws IOException {
        while (p.next()) {
            if (p.field() == field && p.wireType() == Protobuf.BYTES) {
                return p.message();
            }
        }
        return null;
    }

    private String nextId(String prefix) {
        counter++;
        return prefix + counter;
    }

    private Protobuf findShow() throws IOException {
        long docId = findFirst(T_DOCUMENT);
        if (docId >= 0) {
            Protobuf doc = object(docId, T_DOCUMENT);
            while (doc.next()) {
                if (doc.field() == 2) {
                    Protobuf show = object(ref(doc), T_SHOW);
                    if (show != null) {
                        return show;
                    }
                }
            }
        }
        long s = findFirst(T_SHOW);
        return s >= 0 ? object(s, T_SHOW) : null;
    }

    private Presentation build() throws IOException {
        float width = 1024;
        float height = 768;
        List<Long> slideNodes = new ArrayList<Long>();
        long recordingId = -1;
        Protobuf show = findShow();
        if (show == null) {
            warn("No Keynote show archive found");
        } else {
            while (show.next()) {
                if (show.field() == 7 && show.wireType() == Protobuf.BYTES) {
                    // KN.ShowArchive.recording: a narration recorded over the show
                    recordingId = ref(show);
                } else if (show.field() == 4 && show.wireType() == Protobuf.BYTES) {
                    float[] wh = pair(show.message());
                    if (wh[0] > 0 && wh[1] > 0 && wh[0] <= 100000 && wh[1] <= 100000) {
                        width = wh[0];
                        height = wh[1];
                    }
                } else if (show.field() == 3 && show.wireType() == Protobuf.BYTES) {
                    // KN.ShowArchive.slideTree; the tree's slides are field 2 (a flat list in
                    // every current file; older ones nest children under each node)
                    Protobuf tree = show.message();
                    Set<Long> seen = new HashSet<Long>();
                    while (tree.next()) {
                        if (tree.field() == 2 && tree.wireType() == Protobuf.BYTES) {
                            collectNodes(ref(tree), 0, seen, slideNodes);
                        }
                    }
                }
            }
        }
        List<String> thumbs = thumbnails();
        List<Slide> slides = new ArrayList<Slide>();
        List<Transition> leavings = new ArrayList<Transition>();
        for (int i = 0; i < slideNodes.size(); i++) {
            leaving = null;
            slides.add(readSlideNode(slideNodes.get(i).longValue(), i, width, height, thumbs));
            leavings.add(leaving);
        }
        applyTransitions(slides, leavings);
        if (slides.isEmpty()) {
            slides.add(fallback(new Slide(nextId("s")), 0, width, height, thumbs));
        }
        Recording rec = recordingId < 0 ? null : recording(recordingId, slideNodes, slides);
        Presentation out = new Presentation(width, height, slides, null, null, counter + 1L,
                warnings.isEmpty() ? null : warnings);
        if (!layouts.isEmpty()) {
            out = out.withLayouts(new ArrayList<Slide>(layouts.values()));
        }
        return rec == null ? out : out.withRecording(rec);
    }

    /// KN.RecordingArchive: field 1 lists the event tracks, field 2 is the movie track and
    /// field 3 the length in seconds. An event track (type 17) lists events in field 2, each a
    /// time in seconds (field 1) and one payload: 1000 is navigation, 1003 a movie on the slide
    /// starting or stopping, 1002 a pause. Only navigation drives the show; the slide's own
    /// movies are started by the build that shows them, and a pause leaves no gap in the audio
    /// it would need to bridge, since the audio was paused with it. The movie track (type 18)
    /// lists the audio in field 1, each segment a start (field 2, seconds) and a data reference
    /// (field 3).
    private Recording recording(long id, List<Long> slideNodes, List<Slide> slides)
            throws IOException {
        Protobuf r = object(id, T_RECORDING);
        if (r == null) {
            return null;
        }
        List<Long> tracks = new ArrayList<Long>();
        long movieTrack = -1;
        double duration = 0;
        while (r.next()) {
            if (r.field() == 1 && r.wireType() == Protobuf.BYTES) {
                tracks.add(Long.valueOf(ref(r)));
            } else if (r.field() == 2 && r.wireType() == Protobuf.BYTES) {
                movieTrack = ref(r);
            } else if (r.field() == 3 && r.wireType() == Protobuf.FIXED64) {
                duration = r.float64();
            }
        }
        Map<Long, String> slideIds = new HashMap<Long, String>();
        for (int i = 0; i < slideNodes.size() && i < slides.size(); i++) {
            slideIds.put(slideNodes.get(i), slides.get(i).id);
        }
        Recording rec = new Recording(seconds(duration));
        boolean lost = false;
        for (Long t : tracks) {
            Protobuf track = object(t.longValue(), T_RECORDING_EVENTS);
            while (track != null && track.next()) {
                if (track.field() == 2 && track.wireType() == Protobuf.BYTES) {
                    lost |= !navigation(track.message(), slideIds, rec);
                }
            }
        }
        if (lost) {
            warn("The recording names slides the Keynote file no longer has; those steps were skipped");
        }
        Protobuf movies = movieTrack < 0 ? null : object(movieTrack, T_RECORDING_MOVIE);
        while (movies != null && movies.next()) {
            if (movies.field() == 1 && movies.wireType() == Protobuf.BYTES) {
                Protobuf seg = movies.message();
                double start = 0;
                long data = -1;
                while (seg.next()) {
                    if (seg.field() == 2 && seg.wireType() == Protobuf.FIXED64) {
                        start = seg.float64();
                    } else if (seg.field() == 3 && seg.wireType() == Protobuf.BYTES) {
                        data = ref(seg);
                    }
                }
                String name = dataFile(data);
                if (name == null) {
                    warn("A recorded narration's audio file is missing from the Keynote package");
                } else {
                    // the narration is sound alone, whatever its container: a player handed
                    // a video type would open a video surface for it
                    String mime = mediaMime(name);
                    if (mime.startsWith("video/")) {
                        mime = "audio/" + mime.substring(6);
                    }
                    rec.addAudio(seconds(start), clip(parts, media, nextId("r"), name,
                            mime, 1, 1));
                }
            }
        }
        return rec.steps() == 0 && rec.audioSegments() == 0 ? null : rec;
    }

    /// One recorded event; a navigation payload (field 1000) names the slide node (field 1),
    /// the event on the slide (field 2: 0 its arrival, n its n-th build) and the phase (field
    /// 3: 0 the state the recording began in, 1 the event starting, 2 it ending). A step is
    /// taken when an event starts. Answers false when the slide is gone.
    private boolean navigation(Protobuf ev, Map<Long, String> slideIds, Recording rec)
            throws IOException {
        double at = 0;
        Protobuf nav = null;
        while (ev.next()) {
            if (ev.field() == 1 && ev.wireType() == Protobuf.FIXED64) {
                at = ev.float64();
            } else if (ev.field() == 1000 && ev.wireType() == Protobuf.BYTES) {
                nav = ev.message();
            }
        }
        if (nav == null) {
            return true;
        }
        long node = -1;
        long build = 0;
        long phase = 1;
        while (nav.next()) {
            if (nav.field() == 1 && nav.wireType() == Protobuf.BYTES) {
                node = ref(nav);
            } else if (nav.field() == 2 && nav.wireType() == Protobuf.VARINT) {
                build = nav.varint();
            } else if (nav.field() == 3 && nav.wireType() == Protobuf.VARINT) {
                phase = nav.varint();
            }
        }
        if (phase == 2) {
            return true;
        }
        String slide = slideIds.get(Long.valueOf(node));
        if (slide == null) {
            return false;
        }
        rec.addStep(seconds(at), slide, (int) Math.min(build, 10000));
        return true;
    }

    private static long seconds(double s) {
        // !(s > 0) also refuses NaN
        return !(s > 0) || s > 1.0e7 ? 0 : Math.round(s * 1000); // NOPMD LogicInversion
    }

    private long findFirst(int type) {
        long best = -1;
        Iterator<Map.Entry<Long, Integer>> it = types.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Integer> e = it.next();
            if (e.getValue().intValue() == type) {
                long k = e.getKey().longValue();
                if (best < 0 || k < best) {
                    best = k;
                }
            }
        }
        return best;
    }

    /// Walks the slide tree depth first; a node's own slide comes before its children's.
    private void collectNodes(long id, int depth, Set<Long> seen, List<Long> out)
            throws IOException {
        if (id < 0 || out.size() >= MAX_SLIDES) {
            return;
        }
        if (depth > MAX_DEPTH) {
            warn("Keynote slide tree is nested too deeply; deeper slides were skipped");
            return;
        }
        if (!seen.add(Long.valueOf(id))) {
            warn("Keynote slide tree refers to a slide twice; the repeat was skipped");
            return;
        }
        Protobuf n = object(id, T_SLIDE_NODE);
        if (n == null) {
            return;
        }
        List<Long> children = new ArrayList<Long>();
        boolean hasSlide = false;
        while (n.next()) {
            if (n.field() == 1) {
                children.add(Long.valueOf(ref(n)));
            } else if (n.field() == 2) {
                hasSlide = true;
            }
        }
        if (hasSlide) {
            out.add(Long.valueOf(id));
        }
        for (Long child : children) {
            collectNodes(child.longValue(), depth + 1, seen, out);
        }
    }

    // the master slides, by object id, as the deck's layouts, in the order slides first use them
    private final Map<Long, Slide> layouts = new LinkedHashMap<Long, Slide>();

    // a Keynote master slide as a layout: its background, its artwork and its title and body
    // placeholders at the frame it gives them
    private Slide layoutFor(long template, SlideParts master) throws IOException {
        Long key = Long.valueOf(template);
        Slide had = layouts.get(key);
        if (had != null) {
            return had;
        }
        Map<Long, String> keep = drawn;
        drawn = new HashMap<Long, String>();
        List<SlideElement> els = new ArrayList<SlideElement>();
        Set<Long> done = new HashSet<Long>();
        for (Long r : master.drawables) {
            if (isMasterArt(master, r) && done.add(r)) {
                SlideElement e = drawable(r.longValue(), null);
                if (e != null) {
                    els.add(e.withId(SlideLayouts.ART + nextId("a")));
                }
            }
        }
        long[] roles = {master.title, master.body};
        String[] names = {ShapeElement.TITLE, ShapeElement.BODY};
        for (int i = 0; i < roles.length; i++) {
            if (roles[i] >= 0 && done.add(Long.valueOf(roles[i]))) {
                SlideElement e = drawable(roles[i], names[i]);
                if (e != null) {
                    els.add(e);
                }
            }
        }
        drawn = keep;
        Fill bg = slideFill(master.style, 0);
        Slide l = new Slide(nextId("l"), "Master " + (layouts.size() + 1), bg == null ? Fill.NO_FILL : bg,
                els, null, null, null, false);
        layouts.put(key, l);
        return l;
    }

    /// Whether a drawable a master lists paints under its slides. Its title and body
    /// placeholders do not, and neither does a text box it tags as a text placeholder: that
    /// one is a template too, which Keynote copies onto each slide when the slide is made, so
    /// a slide lists its own copy (at the same frame, with the slide's text) when it shows
    /// one, and drawing the master's as well printed its sample text under the slide's.
    private boolean isMasterArt(SlideParts master, Long r) {
        return typeOf(r.longValue()) != T_PLACEHOLDER && !master.tagged.contains(r);
    }

    private Slide readSlideNode(long nodeId, int index, float width, float height,
            List<String> thumbs) throws IOException {
        Protobuf n = object(nodeId, T_SLIDE_NODE);
        long slideId = -1;
        boolean hidden = false;
        while (n.next()) {
            if (n.field() == 2) {
                slideId = ref(n);
            } else if (n.field() == 4 && n.wireType() == Protobuf.VARINT) {
                hidden = n.varint() != 0;
            }
        }
        String sid = nextId("s");
        List<SlideElement> elements = new ArrayList<SlideElement>();
        List<Block> notes = null;
        Fill background = null;
        String layoutName = null;
        Protobuf s = object(slideId, T_SLIDE);
        if (s != null) {
            SlideParts own = slideParts(s);
            SlideParts master = null;
            if (own.template >= 0 && own.template != slideId) {
                Protobuf m = object(own.template, T_SLIDE);
                if (m != null) {
                    master = slideParts(m);
                }
            }
            Set<Long> done = new HashSet<Long>();
            drawn = new HashMap<Long, String>();
            if (master != null) {
                // the master's own artwork paints under the slide; its placeholders are only
                // templates for the slide's, which the slide lists itself when they show. The
                // master is the slide's layout, and its artwork the layout's (SlideLayouts), so
                // an edit to the layout reaches every slide on it
                layoutName = layoutFor(own.template, master).layout;
                for (Long r : master.drawables) {
                    if (isMasterArt(master, r) && done.add(r)) {
                        SlideElement e = drawable(r.longValue(), null);
                        if (e != null) {
                            SlideElement art = e.withId(SlideLayouts.ART + nextId("a"));
                            art.inherited = true;
                            elements.add(art);
                        }
                    }
                }
            }
            for (Long r : own.drawables) {
                if (done.add(r)) {
                    String role = null;
                    if (r.longValue() == own.title) {
                        role = ShapeElement.TITLE;
                    } else if (r.longValue() == own.body) {
                        role = ShapeElement.BODY;
                    }
                    SlideElement e = drawable(r.longValue(), role);
                    if (e != null) {
                        elements.add(e);
                        drawn.put(r, e.id);
                    }
                }
            }
            background = slideFill(own.style, 0);
            if (background == null && master != null) {
                background = slideFill(master.style, 0);
            }
            notes = readNote(own.note);
            if (own.transitionArchive != null) {
                leaving = leaving(own.transitionArchive);
            }
        }
        Slide slide = new Slide(sid, layoutName, background, elements, notes, null, null, hidden);
        if (s != null && !elements.isEmpty()) {
            try {
                List<Build> builds = builds(object(slideId, T_SLIDE));
                if (!builds.isEmpty()) {
                    slide = slide.withBuilds(builds);
                }
            } catch (IOException e) {
                // the build fields are read by guess; a deck they misread still opens
                warn("A Keynote slide's builds could not be read and were left out");
            }
        }
        if (elements.isEmpty()) {
            slide = fallback(slide, index, width, height, thumbs);
        }
        return slide;
    }

    /// Moves Keynote's transitions where the model keeps them. Keynote stores on a slide how
    /// the show leaves it; the model, as PowerPoint, stores on a slide how the show arrives,
    /// and on the same slide when it moves on by itself. So slide n's effect, length and
    /// direction go to the next slide that shows (a skipped slide is passed over, as the
    /// show passes over it), while its automatic start stays on slide n.
    static void applyTransitions(List<Slide> slides, List<Transition> leavings) {
        int n = slides.size();
        Transition[] arriving = new Transition[n];
        for (int i = 0; i < n; i++) {
            Transition t = i < leavings.size() ? leavings.get(i) : null;
            // a skipped slide is never left, so its transition never plays
            if (t == null || Transition.NONE.equals(t.type) || slides.get(i).hidden) {
                continue;
            }
            for (int j = i + 1; j < n; j++) {
                if (!slides.get(j).hidden) {
                    arriving[j] = t;
                    break;
                }
            }
        }
        for (int i = 0; i < n; i++) {
            Transition in = arriving[i];
            Transition out = i < leavings.size() ? leavings.get(i) : null;
            boolean click = out == null || out.advanceOnClick;
            int after = out == null ? -1 : out.advanceAfter;
            if (in == null && click && after < 0) {
                continue;
            }
            Transition t = new Transition(in == null ? Transition.NONE : in.type,
                    in == null ? 0 : in.duration, in == null ? Transition.FROM_RIGHT : in.direction,
                    click, after);
            slides.set(i, slides.get(i).withTransition(t));
        }
    }

    /// A `KN.TransitionArchive` (field 4 of a `KN.SlideArchive`): how the show leaves the
    /// slide. Its attributes (`KN.TransitionAttributesArchive`, field 2) hold the animation
    /// (`KN.AnimationAttributesArchive`, field 8): the effect in field 2 (`none`,
    /// `apple:dissolve`, `apple:wipe`, `apple:magic-move-implied-motion-path`...), the length
    /// in seconds in 3, the direction in 4, the delay in seconds in 5 and `is_automatic` in 6,
    /// as the descriptors Keynote carries name them. The attributes also say whether a Magic
    /// Move fades unmatched objects (13) and its timing curve (15); every deck seen fades them
    /// and eases in and out, which is what the show does. The returned transition carries the effect, length and
    /// direction, and whether the show waits for a click or moves on after the delay; null
    /// when the archive says nothing.
    Transition leaving(Protobuf archive) throws IOException {
        Protobuf attrs = sub(archive, 2);
        Protobuf anim = attrs == null ? null : sub(attrs, 8);
        if (anim == null) {
            return null;
        }
        String effect = null;
        double seconds = 0;
        double delay = 0;
        long direction = 0;
        boolean automatic = false;
        while (anim.next()) {
            int f = anim.field();
            if (f == 2 && anim.wireType() == Protobuf.BYTES) {
                effect = anim.string();
            } else if (f == 3 && anim.wireType() == Protobuf.FIXED64) {
                seconds = anim.float64();
            } else if (f == 4 && anim.wireType() == Protobuf.VARINT) {
                direction = anim.varint();
            } else if (f == 5 && anim.wireType() == Protobuf.FIXED64) {
                delay = anim.float64();
            } else if (f == 6 && anim.wireType() == Protobuf.VARINT) {
                automatic = anim.varint() != 0;
            }
        }
        if (effect == null) {
            return null;
        }
        String type = transitionType(effect);
        if (type == null) {
            warn("A Keynote transition of kind " + effect + " was read as a dissolve");
            type = Transition.FADE;
        }
        long ms = seconds(seconds);
        return new Transition(type, (int) Math.min(60000, ms), transitionDirection(direction),
                !automatic, automatic ? (int) Math.min(Integer.MAX_VALUE, seconds(delay)) : -1);
    }

    // Keynote's transition identifiers, as its binaries spell them, with the model
    // transition each is read as. None, dissolve and the magic moves are the ones real decks
    // were seen to use; the rest are spelled as the binaries spell them, but which name is a
    // transition rather than a build is read from the name alone.
    private static final String[] TRANSITIONS = {
        "apple:dissolve", Transition.FADE,
        "com.apple.iWork.Keynote.BLTFadeThruColor", Transition.FADE,
        "apple:move in", Transition.COVER,
        "apple:reveal", Transition.UNCOVER,
        "apple:push", Transition.PUSH,
        "apple:ca-push", Transition.PUSH,
        "apple:wipe", Transition.WIPE,
        "apple:wipe-iris", Transition.IRIS,
        "apple:zoom", Transition.ZOOM,
        "apple:ca-zoom", Transition.ZOOM,
        "apple:ca-cube", Transition.CUBE,
        "apple:FlipThrough", Transition.FLIP,
        "apple:pageflip", Transition.PAGE_FLIP,
        "apple:doorway", Transition.DOORWAY,
        "com.apple.iWork.Keynote.KLNSwap", Transition.SWAP,
        "com.apple.iWork.Keynote.Gizmo.Swap", Transition.SWAP,
        "apple:ca-swing", Transition.SWING,
        "com.apple.iWork.Keynote.BUKTwist", Transition.TWIST,
        "apple:scale", Transition.SCALE,
        "apple:ClotheslinePush", Transition.CLOTHESLINE,
        "com.apple.iWork.Keynote.KLNConfetti", Transition.CONFETTI,
        "apple:apple-grid", Transition.GRID,
        "com.apple.iWork.Keynote.Gizmo.Grid", Transition.GRID,
        "com.apple.iWork.Keynote.KLNShimmer", Transition.SHIMMER,
        "com.apple.iWork.Keynote.KLNSparkle", Transition.SPARKLE,
        "com.apple.iWork.Keynote.BLTMosaicFlip", Transition.MOSAIC,
        "com.apple.iWork.Keynote.Gizmo.Push", Transition.OBJECT_PUSH,
    };

    /// The model's transition for a Keynote effect identifier, or null for one it has no
    /// name for.
    static String transitionType(String effect) {
        if ("none".equals(effect) || effect.length() == 0) {
            return Transition.NONE;
        }
        if (effect.startsWith("apple:magic-move")) {
            return Transition.MAGIC_MOVE;
        }
        for (int i = 0; i < TRANSITIONS.length; i += 2) {
            if (TRANSITIONS[i].equals(effect)) {
                return TRANSITIONS[i + 1];
            }
        }
        return null;
    }

    /// Keynote's direction as the side the new slide comes from; anything else is the
    /// default. The values are Keynote's own `KNDirection`, which its descriptors leave as a
    /// bare number: 11 left to right, 12 right to left, 13 top to bottom and 14 bottom to top
    /// is inferred, not documented: no descriptor names the values, and builds in real
    /// decks carry 12 and 14.
    static String transitionDirection(long d) {
        if (d == 11) {
            return Transition.FROM_LEFT;
        }
        if (d == 13) {
            return Transition.FROM_TOP;
        }
        if (d == 14) {
            return Transition.FROM_BOTTOM;
        }
        return Transition.FROM_RIGHT;
    }

    // the slide's own drawables by archive id, as their elements are named
    private Map<Long, String> drawn = new HashMap<Long, String>();

    /// The builds of a `KN.SlideArchive`, in the order the show plays them.
    ///
    /// The field numbers are those of the protobuf descriptors Keynote carries
    /// (`KNArchives.proto`), checked against real decks:
    ///
    /// - The slide references its builds (`KN.BuildArchive`, type 8) in field 2 and its build
    ///   chunks in field 43 (`KN.BuildChunkArchive`, type 153, one object each). Field 3 holds
    ///   the same chunks inline in older files and is read when 43 is absent.
    /// - A chunk references its build in field 1; 3 is its delay and 4 its length, in
    ///   seconds; 5 is `automatic` and 6 `referent`. A chunk that is not automatic starts on a
    ///   click. An automatic one starts after the previous build when it is a referent and
    ///   with it when it is not: that reading is inferred from the real chunks seen, where an
    ///   exit on a click is followed by the exits that leave with it, each automatic and no
    ///   referent; the descriptors name the fields but not their meaning.
    /// - A build with several chunks (a bulleted text box built by bullet) is one build here,
    ///   taking its first chunk's start.
    ///
    /// Without chunks every build is on a click, in field 2's order.
    private List<Build> builds(Protobuf slide) throws IOException {
        List<Build> out = new ArrayList<Build>();
        if (slide == null) {
            return out;
        }
        SlideParts p = slideParts(slide);
        List<Protobuf> chunks = new ArrayList<Protobuf>();
        for (Long r : p.chunkRefs) {
            // msg() reads the payload's length, so an unresolved reference is skipped here
            byte[] payload = payloads.get(r);
            if (payload != null) {
                chunks.add(msg(payload));
            }
        }
        if (chunks.isEmpty()) {
            chunks = p.chunks;
        }
        if (chunks.isEmpty()) {
            for (Long b : p.builds) {
                addBuild(out, b.longValue(), Build.ON_CLICK, 0, -1);
            }
            return out;
        }
        List<Long> seen = new ArrayList<Long>();
        for (Protobuf c : chunks) {
            long build = -1;
            double delay = 0;
            double seconds = -1;
            boolean automatic = false;
            boolean referent = false;
            while (c.next()) {
                int f = c.field();
                if (f == 1 && c.wireType() == Protobuf.BYTES) {
                    build = ref(c);
                } else if (f == 3 && c.wireType() == Protobuf.FIXED64) {
                    delay = c.float64();
                } else if (f == 4 && c.wireType() == Protobuf.FIXED64) {
                    seconds = c.float64();
                } else if (f == 5 && c.wireType() == Protobuf.VARINT) {
                    automatic = c.varint() != 0;
                } else if (f == 6 && c.wireType() == Protobuf.VARINT) {
                    referent = c.varint() != 0;
                }
            }
            Long key = Long.valueOf(build);
            if (build < 0 || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            String trigger = !automatic ? Build.ON_CLICK
                    : referent ? Build.AFTER_PREVIOUS : Build.WITH_PREVIOUS;
            addBuild(out, build, trigger, (int) Math.min(60000, seconds(delay)),
                    seconds < 0 ? -1 : (int) Math.min(60000, seconds(seconds)));
        }
        return out;
    }

    /// One `KN.BuildArchive`: field 1 references the drawable, 2 is the delivery as Keynote's
    /// menu names it ("All at Once", "By Series", "By Bullet"...), 3 the length in seconds and
    /// 4 the `KN.BuildAttributesArchive`. Its field 18 is the animation
    /// (`KN.AnimationAttributesArchive`): the kind in 1 ("In", "Out", "Action"), the effect
    /// in 2, seconds in 3, direction in 4. Field 20 of the attributes delivers text by
    /// object (1), word (2), character (3) or line (4); an action rotates by field 9 (field
    /// 10 is 31 clockwise, 32 counterclockwise), scales by 11 and fades to 12, and follows
    /// a path in 22. Rotation, scale and opacity actions are read; a motion path is left
    /// out with a warning.
    private void addBuild(List<Build> out, long id, String trigger, int delay, int duration)
            throws IOException {
        Protobuf b = id < 0 ? null : msg(payloads.get(Long.valueOf(id)));
        if (b == null || out.size() >= 1000) {
            return;
        }
        String element = null;
        String series = null;
        double buildSeconds = -1;
        Protobuf attrs = null;
        while (b.next()) {
            int f = b.field();
            int w = b.wireType();
            if (f == 1 && w == Protobuf.BYTES) {
                long r = ref(b);
                element = r < 0 ? null : drawn.get(Long.valueOf(r));
            } else if (f == 2 && w == Protobuf.BYTES) {
                series = b.string();
            } else if (f == 3 && w == Protobuf.FIXED64) {
                buildSeconds = b.float64();
            } else if (f == 4 && w == Protobuf.BYTES) {
                attrs = b.message();
            }
        }
        if (element == null) {
            warn("A Keynote build of an object that is not on its slide was left out");
            return;
        }
        String type = null;
        String effectName = null;
        double animSeconds = -1;
        long direction = 0;
        long unit = 0;
        double angle = Double.NaN;
        long rotation = 0;
        double scale = Double.NaN;
        double alpha = Double.NaN;
        boolean path = false;
        while (attrs != null && attrs.next()) {
            int f = attrs.field();
            int w = attrs.wireType();
            if (f == 18 && w == Protobuf.BYTES) {
                Protobuf a = attrs.message();
                while (a.next()) {
                    int g = a.field();
                    if (g == 1 && a.wireType() == Protobuf.BYTES) {
                        type = a.string();
                    } else if (g == 2 && a.wireType() == Protobuf.BYTES) {
                        effectName = a.string();
                    } else if (g == 3 && a.wireType() == Protobuf.FIXED64) {
                        animSeconds = a.float64();
                    } else if (g == 4 && a.wireType() == Protobuf.VARINT) {
                        direction = a.varint();
                    }
                }
            } else if (f == 20 && w == Protobuf.VARINT) {
                unit = attrs.varint();
            } else if (f == 9 && w == Protobuf.FIXED64) {
                angle = attrs.float64();
            } else if (f == 10 && w == Protobuf.VARINT) {
                rotation = attrs.varint();
            } else if (f == 11 && w == Protobuf.FIXED64) {
                scale = attrs.float64();
            } else if (f == 12 && w == Protobuf.FIXED64) {
                alpha = attrs.float64();
            } else if (f == 22 || f == 15) {
                path = true;
            }
        }
        String kind = "Out".equals(type) ? Build.EXIT
                : "Action".equals(type) ? Build.EMPHASIS : Build.ENTRANCE;
        int ms = duration >= 0 ? duration
                : buildSeconds >= 0 ? (int) Math.min(60000, seconds(buildSeconds))
                : animSeconds >= 0 ? (int) Math.min(60000, seconds(animSeconds)) : 500;
        String dir = transitionDirection(direction);
        if (Build.EMPHASIS.equals(kind)) {
            if (!Double.isNaN(angle)) {
                float deg = (float) (rotation == 32 ? -angle : angle);
                out.add(new Build(element, kind, Build.ROTATE, trigger, ms, delay, dir, deg, 0,
                        0));
            } else if (!Double.isNaN(scale)) {
                out.add(new Build(element, kind, Build.SCALE, trigger, ms, delay, dir,
                        (float) scale, 0, 0));
            } else if (!Double.isNaN(alpha)) {
                out.add(new Build(element, kind, Build.OPACITY, trigger, ms, delay, dir,
                        (float) alpha, 0, 0));
            } else {
                warn(path ? "A Keynote motion path build was left out"
                        : "A Keynote action build was left out");
            }
            return;
        }
        String delivery = unit == 2 ? Build.BY_WORD : unit == 3 ? Build.BY_LETTER
                : unit == 4 ? Build.BY_PARAGRAPH : textDelivery(series);
        if (effectName != null && has(effectName, "typewriter")) {
            delivery = Build.TYPEWRITER;
        }
        out.add(new Build(element, kind, buildEffect(effectName), trigger, ms, delay, dir, 0,
                0, 0, delivery));
    }

    /// The delivery a build's field 2 names: "By Bullet", "By Bullet Group", "By Paragraph"
    /// deliver a paragraph at a time; "All at Once", "By Series" and the rest the whole
    /// object. Words and letters come from the attributes' field 20, not from here.
    static String textDelivery(String s) {
        if (s != null && (has(s, "bullet") || has(s, "paragraph"))) {
            return Build.BY_PARAGRAPH;
        }
        return Build.ALL_AT_ONCE;
    }

    // whether a word appears in a string, ignoring case
    private static boolean has(String s, String word) {
        int n = word.length();
        for (int i = 0; i + n <= s.length(); i++) {
            if (s.regionMatches(true, i, word, 0, n)) {
                return true;
            }
        }
        return false;
    }

    // Keynote's build effect identifiers, as its binaries spell them (spaces, not hyphens),
    // with the model effect each is read as; a " character" suffix only names the variant
    // that animates per letter, the delivery itself is field 20
    private static final String[] BUILD_EFFECTS = {
        "apple:appear", Build.APPEAR,
        "apple:dissolve", Build.FADE,
        "apple:bc-dissolve", Build.FADE,
        "apple:c-dissolve", Build.FADE,
        "apple:fade", Build.FADE,
        "apple:motion dissolve", Build.FADE,
        "com.apple.iWork.Keynote.Blur", Build.FADE,
        "com.apple.iWork.Keynote.KLNBlur", Build.FADE,
        "apple:move in", Build.MOVE_IN,
        "apple:fade and move", Build.FLY,
        "apple:fade-and-move", Build.FLY,
        "apple:drift", Build.FLY,
        "apple:drift and scale", Build.FLY,
        "apple:wipe", Build.WIPE,
        "com.apple.iWork.Keynote.LineDraw", Build.WIPE,
        "com.apple.iWork.Keynote.LineDrawForLine", Build.WIPE,
        "com.apple.iWork.Keynote.LineDrawForDrawing", Build.WIPE,
        "com.apple.iWork.Keynote.Trace", Build.WIPE,
        "apple:scale", Build.SCALE,
        "apple:bc-scale-big", Build.SCALE,
        "apple:pop", Build.POP,
        "apple:bc-pop", Build.POP,
        "apple:bw-pop", Build.POP,
        "apple:ca-pop", Build.POP,
        "apple:zoom", Build.ZOOM,
        "apple:bc-zoom", Build.ZOOM,
        "apple:bc-zoom-big", Build.ZOOM,
        "apple:bw-zoom-big", Build.ZOOM,
        "apple:ca-zoom", Build.ZOOM,
    };

    /// The model's build effect for a Keynote effect identifier. Every identifier listed is
    /// spelled as Keynote's binaries spell it; an unlisted one is read as a fade.
    static String buildEffect(String effect) {
        if (effect == null || "none".equals(effect)) {
            return Build.APPEAR;
        }
        String n = effect.endsWith(" character") ? effect.substring(0, effect.length() - 10)
                : effect;
        if (has(n, "typewriter")) {
            return Build.APPEAR;
        }
        for (int i = 0; i < BUILD_EFFECTS.length; i += 2) {
            if (BUILD_EFFECTS[i].equals(n)) {
                return BUILD_EFFECTS[i + 1];
            }
        }
        return Build.FADE;
    }

    /// The references of a `KN.SlideArchive` this reader uses.
    private static final class SlideParts {
        long style = -1;
        long title = -1;
        long body = -1;
        long template = -1;
        long note = -1;
        Protobuf transitionArchive;
        final List<Long> drawables = new ArrayList<Long>();
        final List<Long> builds = new ArrayList<Long>();
        final List<Protobuf> chunks = new ArrayList<Protobuf>();
        final List<Long> chunkRefs = new ArrayList<Long>();
        // the text boxes a master tags as placeholders (Keynote's "Define as Text Placeholder")
        final Set<Long> tagged = new HashSet<Long>();
    }

    /// Field 1 the slide style, 5 and 6 the title and body placeholders, 7 the drawables
    /// that show, bottom first, 17 the master slide, 27 the note, 28 the tagged text
    /// placeholders (a tag name in field 1 and the text box in field 2). A placeholder that is
    /// listed in 5 or 6 but not in 7 is hidden on this slide; only a slide with no field 7
    /// at all falls back to drawing its placeholders.
    private static SlideParts slideParts(Protobuf s) throws IOException {
        SlideParts p = new SlideParts();
        while (s.next()) {
            int f = s.field();
            if (s.wireType() != Protobuf.BYTES) {
                continue;
            }
            if (f == 1) {
                p.style = ref(s);
            } else if (f == 5) {
                p.title = ref(s);
            } else if (f == 6) {
                p.body = ref(s);
            } else if (f == 7) {
                long r = ref(s);
                if (r >= 0) {
                    p.drawables.add(Long.valueOf(r));
                }
            } else if (f == 17) {
                p.template = ref(s);
            } else if (f == 27) {
                p.note = ref(s);
            } else if (f == 28) {
                Protobuf t = s.message();
                while (t.next()) {
                    if (t.field() == 2 && t.wireType() == Protobuf.BYTES) {
                        long r = ref(t);
                        if (r >= 0) {
                            p.tagged.add(Long.valueOf(r));
                        }
                    }
                }
            } else if (f == 4) {
                p.transitionArchive = s.message();
            } else if (f == 2) {
                long r = ref(s);
                if (r >= 0) {
                    p.builds.add(Long.valueOf(r));
                }
            } else if (f == 3) {
                p.chunks.add(s.message());
            } else if (f == 43) {
                long r = ref(s);
                if (r >= 0) {
                    p.chunkRefs.add(Long.valueOf(r));
                }
            }
        }
        if (p.drawables.isEmpty()) {
            if (p.title >= 0) {
                p.drawables.add(Long.valueOf(p.title));
            }
            if (p.body >= 0) {
                p.drawables.add(Long.valueOf(p.body));
            }
        }
        return p;
    }

    /// The background of a `KN.SlideStyleArchive` (9): the fill in field 1 of its
    /// properties (field 11), from its parent style (field 3 of field 1) when it sets none.
    /// A fill is a color (1) or an image (3, its data in field 6 and its fallback color in
    /// field 9); null when neither the style nor its parents set one.
    private Fill slideFill(long style, int depth) throws IOException {
        Protobuf st = object(style, T_SLIDE_STYLE);
        if (st == null || depth > 16) {
            return null;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = st.message();
                while (base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf fill = sub(st.message(), 1);
                if (fill != null) {
                    Fill f = fill(fill);
                    if (f != null) {
                        return f;
                    }
                }
            }
        }
        return parent == style ? null : slideFill(parent, depth + 1);
    }

    private Fill fill(Protobuf f) throws IOException {
        while (f.next()) {
            if (f.wireType() != Protobuf.BYTES) {
                continue;
            }
            if (f.field() == 1) {
                return Fill.solid(color(f.message()));
            }
            if (f.field() == 2) {
                Fill g = gradient(f.message());
                if (g != null) {
                    return g;
                }
                continue;
            }
            if (f.field() == 3) {
                Protobuf img = f.message();
                long data = -1;
                Fill tint = null;
                while (img.next()) {
                    if (img.field() == 6 && img.wireType() == Protobuf.BYTES) {
                        data = ref(img);
                    } else if (img.field() == 9 && img.wireType() == Protobuf.BYTES) {
                        tint = Fill.solid(color(img.message()));
                    }
                }
                String name = dataFile(data);
                if (name != null && !isPdf(name)) {
                    // a PDF (Keynote's vector backgrounds) has no decoder here: drawn as a
                    // picture it painted nothing, and the theme's dark slides came out white
                    // with their white text invisible. The tint Keynote stores beside it is
                    // the colour the image is made of, and stands in for it.
                    return Fill.picture(new Picture(nextId("e") + "p", parts.get(name),
                            mime(name), 1, 1, null));
                }
                return tint;
            }
        }
        return null;
    }

    /// A `TSD.GradientArchive`: 1 the type (1 radial), 2 the stops (each a color in 1 and
    /// its place in 2), 3 the opacity, 5 a `TSD.AngleGradientArchive` whose field 1 is the
    /// angle, counterclockwise from pointing right. Null with fewer than two stops.
    private static Fill gradient(Protobuf g) throws IOException {
        boolean radial = false;
        float opacity = 1;
        float angle = 0;
        List<float[]> stops = new ArrayList<float[]>();
        while (g.next()) {
            int fld = g.field();
            if (fld == 1 && g.wireType() == Protobuf.VARINT) {
                radial = g.varint() == 1;
            } else if (fld == 2 && g.wireType() == Protobuf.BYTES) {
                Protobuf st = g.message();
                // the color, then the place, NaN where the stop does not say
                float[] stop = new float[] {0, Float.NaN};
                while (st.next()) {
                    if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                        stop[0] = color(st.message());
                    } else if (st.field() == 2 && st.wireType() == Protobuf.FIXED32) {
                        stop[1] = st.float32();
                    }
                }
                stops.add(stop);
            } else if (fld == 3 && g.wireType() == Protobuf.FIXED32) {
                float o = g.float32();
                opacity = o != o ? 1 : Math.max(0, Math.min(1, o));
            } else if (fld == 5 && g.wireType() == Protobuf.BYTES) {
                Protobuf a = g.message();
                while (a.next()) {
                    if (a.field() == 1 && a.wireType() == Protobuf.FIXED32) {
                        float v = a.float32();
                        // radians in the files seen; a value past a full turn is degrees
                        angle = v != v ? 0 : Math.abs(v) > 6.3f ? v
                                : (float) Math.toDegrees(v);
                    }
                }
            }
        }
        if (stops.size() < 2) {
            return null;
        }
        int n = stops.size();
        float[] pos = new float[n];
        int[] cols = new int[n];
        for (int i = 0; i < n; i++) {
            float[] s = stops.get(i);
            cols[i] = (int) s[0] & 0xffffff;
            pos[i] = s[1] == s[1] ? s[1] : i / (float) (n - 1);
        }
        // Keynote turns counterclockwise; the fill's angle runs clockwise
        float a = -angle % 360;
        Fill f = Fill.gradient(pos, cols, a < 0 ? a + 360 : a, radial);
        return opacity < 1 ? f.withAlpha(opacity) : f;
    }

    /// A `TSD.ShadowArchive`, or null when it is turned off: 1 the color, 2 the angle in
    /// degrees counterclockwise from pointing right, 3 the offset, 4 the blur radius, 5 the
    /// opacity, 6 whether it shows.
    private static Shadow shadow(Protobuf s) throws IOException {
        int col = 0;
        float angle = 315;
        float offset = 5;
        float blur = 1;
        float opacity = 0.5f;
        boolean enabled = false;
        while (s.next()) {
            int fld = s.field();
            if (fld == 1 && s.wireType() == Protobuf.BYTES) {
                col = color(s.message());
            } else if (fld == 2 && s.wireType() == Protobuf.FIXED32) {
                angle = s.float32();
            } else if (fld == 3 && s.wireType() == Protobuf.FIXED32) {
                offset = s.float32();
            } else if (fld == 4 && s.wireType() == Protobuf.VARINT) {
                blur = (int) s.varint();
            } else if (fld == 5 && s.wireType() == Protobuf.FIXED32) {
                opacity = s.float32();
            } else if (fld == 6 && s.wireType() == Protobuf.VARINT) {
                enabled = s.varint() != 0;
            }
        }
        if (!enabled || angle != angle || offset != offset || opacity != opacity) {
            return null;
        }
        return new Shadow(Math.min(offset, 1000), 360 - angle, Math.min(blur, 1000), col,
                opacity);
    }

    private List<Block> readNote(long noteId) throws IOException {
        Protobuf n = object(noteId, T_NOTE);
        if (n == null) {
            return null;
        }
        while (n.next()) {
            if (n.field() == 1) {
                TextFrame t = storage(ref(n));
                return t == null ? null : t.blocks;
            }
        }
        return null;
    }

    private Slide fallback(Slide slide, int index, float width, float height,
            List<String> thumbs) {
        String name = null;
        if (index < thumbs.size()) {
            name = thumbs.get(index);
        } else if (index == 0 && parts.containsKey("preview.jpg")) {
            name = "preview.jpg";
        }
        List<SlideElement> l = new ArrayList<SlideElement>();
        String eid = nextId("e");
        if (name == null) {
            warn("Slide " + (index + 1) + " could not be read and has no thumbnail");
            String msg = "Slide " + (index + 1) + " could not be read";
            l.add(ShapeElement.textBox(eid, width / 10, height / 2 - 30, width * 8 / 10, 60,
                    TextFrame.of(eid + "t", msg, TextStyle.DEFAULT, "center")));
        } else {
            warn("Slide " + (index + 1) + " could not be read; showing its thumbnail");
            Picture pic = new Picture(eid + "p", parts.get(name), mime(name), width, height,
                    null);
            l.add(new PictureElement(eid, pic, 0, 0, width, height));
        }
        return slide.withElements(l);
    }

    private List<String> thumbnails() {
        List<String> st = new ArrayList<String>();
        List<String> mt = new ArrayList<String>();
        Iterator<String> it = parts.keySet().iterator();
        while (it.hasNext()) {
            String n = it.next();
            if (n.startsWith("Data/st-")) {
                st.add(n);
            } else if (n.startsWith("Data/mt-")) {
                mt.add(n);
            }
        }
        Collections.sort(st);
        Collections.sort(mt);
        return st.isEmpty() ? mt : st;
    }

    /// Whether a data file is a PDF, which no picture decoder reads.
    static boolean isPdf(String name) {
        return name.endsWith(".pdf") || name.endsWith(".PDF");
    }

    static String mime(String name) {
        if (name.endsWith(".png") || name.endsWith(".PNG")) {
            return "image/png";
        }
        if (name.endsWith(".gif") || name.endsWith(".GIF")) {
            return "image/gif";
        }
        if (name.endsWith(".tif") || name.endsWith(".tiff")) {
            return "image/tiff";
        }
        return "image/jpeg";
    }

    /// Reads one drawable. Unknown kinds are warned about and skipped.
    private SlideElement drawable(long id, String role) throws IOException {
        return drawable(id, role, 0);
    }

    private SlideElement drawable(long id, String role, int depth) throws IOException {
        int t = typeOf(id);
        if (t == T_MOVIE) {
            return movie(object(id, T_MOVIE));
        }
        if (t == T_GROUP) {
            return depth < MAX_GROUP_DEPTH ? group(object(id, T_GROUP), depth) : null;
        }
        if (t == T_PLACEHOLDER) {
            Protobuf info = sub(object(id, T_PLACEHOLDER), 1);
            return info == null ? null : shapeInfo(info, role);
        }
        if (t == T_SHAPE_INFO) {
            return shapeInfo(object(id, T_SHAPE_INFO), role);
        }
        if (t == T_SHAPE) {
            return shape(object(id, T_SHAPE), null, role);
        }
        if (t == T_IMAGE) {
            return image(object(id, T_IMAGE));
        }
        if (t == T_CONNECTION_LINE) {
            Protobuf line = sub(object(id, T_CONNECTION_LINE), 1);
            return line == null ? null : shape(line, null, null);
        }
        if (t == T_CHART_DRAWABLE) {
            SlideElement c = chart(object(id, T_CHART_DRAWABLE));
            if (c == null) {
                warn("A Keynote chart of a kind that is not supported was skipped");
            }
            return c;
        }
        if (t >= 0) {
            warn("Keynote object type " + t + " is not supported and was skipped");
        }
        return null;
    }

    /// A `TSCH.ChartDrawableArchive`: the drawable's geometry in field 1, and the
    /// `TSCH.ChartArchive` extension holding the chart type (field 1) and the grid of data
    /// (field 4: row names, column names, rows of values). Each row is a series and each
    /// column a category, as Keynote lays a new chart out. Null for a chart type with no
    /// model equivalent or a chart with no data.
    private SlideElement chart(Protobuf p) throws IOException {
        float[] g = null;
        Protobuf chart = null;
        while (p.next()) {
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                g = geometry(p.message());
            } else if (p.field() == CHART_EXTENSION && p.wireType() == Protobuf.BYTES) {
                chart = p.message();
            }
        }
        if (g == null || chart == null) {
            return null;
        }
        int type = 0;
        Protobuf grid = null;
        while (chart.next()) {
            if (chart.field() == 1 && chart.wireType() == Protobuf.VARINT) {
                type = (int) chart.varint();
            } else if (chart.field() == 4 && chart.wireType() == Protobuf.BYTES) {
                grid = chart.message();
            }
        }
        String kind = type > 0 && type < CHART_KINDS.length ? CHART_KINDS[type] : null;
        if (kind == null || grid == null) {
            return null;
        }
        List<String> rows = new ArrayList<String>();
        List<String> cols = new ArrayList<String>();
        List<double[]> data = new ArrayList<double[]>();
        while (grid.next()) {
            if (grid.wireType() != Protobuf.BYTES) {
                continue;
            }
            if (grid.field() == 1) {
                rows.add(grid.string());
            } else if (grid.field() == 2) {
                cols.add(grid.string());
            } else if (grid.field() == 3) {
                data.add(gridRow(grid.message()));
            }
        }
        if (data.isEmpty()) {
            return null;
        }
        boolean stacked = type >= 6 && type <= 8 || type >= 17;
        boolean threeD = type >= 12;
        return new ChartElement(nextId("e"), null, kind, g[0], g[1], g[2], g[3], g[4], null,
                stacked, true, cols.toArray(new String[cols.size()]),
                rows.toArray(new String[rows.size()]),
                data.toArray(new double[data.size()][]), null,
                threeD ? new View3D() : null);
    }

    // a TSCH.ChartGridArchive row: values whose numeric_value is field 1
    private static double[] gridRow(Protobuf r) throws IOException {
        List<Double> out = new ArrayList<Double>();
        while (r.next()) {
            if (r.field() != 1 || r.wireType() != Protobuf.BYTES) {
                continue;
            }
            Protobuf v = r.message();
            double d = Double.NaN;
            while (v.next()) {
                if (v.field() == 1 && v.wireType() == Protobuf.FIXED64) {
                    d = v.float64();
                }
            }
            out.add(Double.valueOf(d));
        }
        double[] a = new double[out.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = out.get(i).doubleValue();
        }
        return a;
    }

    private SlideElement shapeInfo(Protobuf p, String role) throws IOException {
        Protobuf shape = null;
        long storage = -1;
        while (p.next()) {
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                shape = p.message();
            } else if (p.field() == 2) {
                storage = ref(p);
            }
        }
        if (shape == null) {
            return null;
        }
        return shape(shape, storage(storage), role);
    }

    /// Geometry of a `TSD.DrawableArchive`: x, y, width, height and angle.
    private static float[] geometry(Protobuf drawable) throws IOException {
        // the sixth value is the geometry's flags, -1 when it carries none
        float[] g = new float[] {0, 0, 100, 100, 0, -1};
        Protobuf geo = sub(drawable, 1);
        if (geo == null) {
            return g;
        }
        while (geo.next()) {
            if (geo.field() == 1 && geo.wireType() == Protobuf.BYTES) {
                float[] xy = pair(geo.message());
                g[0] = xy[0];
                g[1] = xy[1];
            } else if (geo.field() == 2 && geo.wireType() == Protobuf.BYTES) {
                float[] wh = pair(geo.message());
                g[2] = wh[0];
                g[3] = wh[1];
            } else if (geo.field() == 3 && geo.wireType() == Protobuf.VARINT) {
                g[5] = geo.varint() & 0xff;
            } else if (geo.field() == 4 && geo.wireType() == Protobuf.FIXED32) {
                g[4] = geo.float32();
            }
        }
        if (g[4] != 0 && !Float.isNaN(g[4])) {
            // Keynote's angle turns counterclockwise, the model's (PowerPoint's) clockwise: an
            // arrow stored at 146 degrees pointed up and right where Keynote draws it up and left
            float a = (360 - g[4] % 360) % 360;
            g[4] = a;
        }
        for (int i = 0; i < 5; i++) {
            if (Float.isNaN(g[i]) || Math.abs(g[i]) > 100000) {
                g[i] = i == 2 || i == 3 ? 100 : 0;
            }
        }
        if (g[2] <= 0) {
            g[2] = 1;
        }
        if (g[3] <= 0) {
            g[3] = 1;
        }
        return g;
    }

    /// Sizes a text box Keynote grows to fit its text. Its geometry's flags say which of the
    /// stored width (bit 1) and height (bit 2) are real; a box that grows leaves the other at
    /// zero, and its path holds the size it has grown to. An older Keynote (as of 2017-2018)
    /// wrote every title and body this way, and read as given each was a box a point high,
    /// so no slide showed its title or bullets. The stored position is then where the box
    /// grows from: the middle of its width, and the edge of its height the text anchors to
    /// (`anchor`, null for a box with no text: the bottom), which matches the thumbnails
    /// Keynote saved for those slides.
    static void autoSize(float[] g, float[] natural, String anchor) {
        int flags = (int) g[5];
        if (flags < 0 || natural[0] <= 0 || natural[1] <= 0) {
            return;
        }
        if ((flags & 1) == 0 && g[2] <= 1) {
            g[2] = natural[0];
            g[0] -= natural[0] / 2;
        }
        if ((flags & 2) == 0 && g[3] <= 1) {
            // the height grows away from the stored y as the text anchors: up from it for
            // bottom-anchored text, both ways for middle, down for top. Taking every box as
            // growing up put a title slide's top-anchored author line a box higher than
            // Keynote, over the title, and a heading stored at y 29 off the top of the slide.
            g[3] = natural[1];
            if (TextFrame.TOP.equals(anchor)) {
                return;
            }
            g[1] -= TextFrame.MIDDLE.equals(anchor) ? natural[1] / 2 : natural[1];
        }
    }

    /// Whether a box's geometry flags (`geometry`'s sixth value, -1 when it has none) say
    /// its width is not fixed: Keynote sizes such a box to its text, so its stored width is
    /// only the width the text had when it was last saved, in whatever font was at hand.
    /// "APMs" at 81 points is 241 points of Montserrat Bold in a box stored 220 wide, which
    /// Keynote shows on one line and the layout broke into "APM" and "s".
    static boolean sizesToText(float flags) {
        return flags >= 0 && ((int) flags & 1) == 0;
    }

    /// The natural size of a `TSD.PathSourceArchive`: field 2 of its bezier source (field 5),
    /// or null when it has none.
    private static float[] naturalSize(Protobuf path) throws IOException {
        while (path.next()) {
            if (path.field() == 5 && path.wireType() == Protobuf.BYTES) {
                Protobuf b = path.message();
                while (b.next()) {
                    if (b.field() == 2 && b.wireType() == Protobuf.BYTES) {
                        return pair(b.message());
                    }
                }
            }
        }
        return null;
    }

    /// Two floats in fields 1 and 2: a point or a size.
    private static float[] pair(Protobuf p) throws IOException {
        float[] r = new float[2];
        while (p.next()) {
            if (p.wireType() == Protobuf.FIXED32 && (p.field() == 1 || p.field() == 2)) {
                r[p.field() - 1] = p.float32();
            }
        }
        return r;
    }

    private SlideElement shape(Protobuf p, TextFrame text, String role) throws IOException {
        Protobuf drawable = empty();
        long style = -1;
        String geometry = "rect";
        float[] ends = null;
        float[] segment = null;
        float[] natural = null;
        while (p.next()) {
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                drawable = p.message();
            } else if (p.field() == 2) {
                style = ref(p);
            } else if (p.field() == 3 && p.wireType() == Protobuf.BYTES) {
                geometry = pathGeometry(p.message());
                ends = connectionEnds(p.message());
                natural = naturalSize(p.message());
                if (ends == null) {
                    segment = straightSegment(p.message());
                }
            }
        }
        float[] g = geometry(drawable);
        if (natural != null) {
            autoSize(g, natural, text == null ? null : textAnchor(style, 0));
        }
        boolean flipV = false;
        boolean flipH = false;
        if (segment != null) {
            // a drawn line: one straight segment, from its first point to its last
            geometry = "line";
            flipH = segment[2] < segment[0];
            flipV = segment[3] < segment[1];
        } else if (ends != null) {
            // a connection line: drawn corner to corner of its box, flipped when it rises
            geometry = "line";
            flipV = ends[1] > ends[3] == ends[0] < ends[2];
        }
        Object[] fl = new Object[5];
        shapeStyle(style, fl, 0);
        Fill fill = (Fill) fl[0];
        LineStyle line = (LineStyle) fl[1];
        if (LineStyle.NONE.equals(line)) {
            line = null;
        }
        String headEnd = fl[3] instanceof String ? (String) fl[3] : null;
        String tailEnd = fl[4] instanceof String ? (String) fl[4] : null;
        if (line != null && (headEnd != null || tailEnd != null)) {
            // Keynote's head end (field 6) is the arrowhead at the path's last point, which
            // the model calls the line's tail; an arrow pointing at a word in Keynote had
            // none at all
            line = line.withArrows(tailEnd == null ? LineStyle.ARROW_NONE : tailEnd,
                    headEnd == null ? LineStyle.ARROW_NONE : headEnd);
        }
        if (text != null) {
            String anchor = textAnchor(style, 0);
            if (anchor != null) {
                text = text.withAnchor(anchor);
            }
            if (textShrinks(style, 0)) {
                // Keynote's "Shrink text to fit", on by default in a theme's body placeholder:
                // without it the text set at its full size and overflowed or wrapped where
                // Keynote's own preview shows it smaller and on fewer lines
                text = text.withAutofit(TextFrame.FIT_SHRINK);
            } else if (sizesToText(g[5])) {
                text = text.withAutofit(TextFrame.FIT_GROW);
            }
            float[] pad = textPadding(style, 0);
            if (pad != null) {
                text = text.withInsets(pad[0], pad[1], pad[2], pad[3]);
            }
            if (line != null && line.width > 0) {
                // Keynote sets the text inside a border, not under it: its own PDF puts the
                // first glyph of a box with a 5 point border 3.5 points further in than the
                // padding says (half the border, its inner edge, and a point), at 42, 52 and
                // 76 points alike. Without it a line of code that Keynote wraps fit here, and
                // every highlight box drawn over the lines below framed the wrong words.
                float b = line.width / 2 + 1;
                text = text.withInsets(text.left + b, text.top + b, text.right + b,
                        text.bottom + b);
            }
            float[] cols = textColumns(style, 0);
            if (cols != null && cols[0] > 1) {
                // Keynote keeps the gap as a fraction of the text's width, the box less its
                // side insets; the model keeps points
                float body = Math.max(0, g[2] - text.left - text.right);
                float gap = cols[1] < 1 ? cols[1] * body : cols[1];
                text = text.withColumns((int) cols[0], gap);
            }
        }
        ShapeElement se = new ShapeElement(nextId("e"), null, geometry, g[0], g[1], g[2],
                g[3], g[4], flipH, flipV, fill, line, text, role, null);
        return fl[2] instanceof Shadow ? se.withShadow((Shadow) fl[2]) : se;
    }

    /// The fill and stroke of a shape style, taken from its parents where it sets none.
    /// A `TSWP.ShapeStyleArchive` (2025, a text box's) wraps the `TSD.ShapeStyleArchive`
    /// (3016) in field 1; the properties are field 11 of the latter and the parent style is
    /// field 3 of its `TSS.StyleArchive` (field 1).
    private void shapeStyle(long style, Object[] out, int depth) throws IOException {
        if (style < 0 || depth > 16 || out[0] != null && out[1] != null && out[2] != null) {
            return;
        }
        int t = typeOf(style);
        Protobuf st;
        if (t == T_TEXT_SHAPE_STYLE) {
            st = sub(object(style, T_TEXT_SHAPE_STYLE), 1);
        } else if (t == T_SHAPE_STYLE) {
            st = object(style, T_SHAPE_STYLE);
        } else {
            return;
        }
        if (st == null) {
            return;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = st.message();
                while (base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 1 && props.wireType() == Protobuf.BYTES
                            && out[0] == null) {
                        Fill f = fill(props.message());
                        out[0] = f == null ? Fill.NO_FILL : f;
                    } else if (props.field() == 2 && props.wireType() == Protobuf.BYTES
                            && out[1] == null) {
                        out[1] = stroke(props.message());
                    } else if (props.field() == 4 && props.wireType() == Protobuf.BYTES
                            && out[2] == null) {
                        // a shadow turned off still decides: the parent's does not show
                        Shadow sh = shadow(props.message());
                        out[2] = sh == null ? (Object) Boolean.FALSE : sh;
                    } else if ((props.field() == 6 || props.field() == 7)
                            && props.wireType() == Protobuf.BYTES && out.length > 4
                            && out[props.field() - 3] == null) {
                        out[props.field() - 3] = lineEnd(props.message());
                    }
                }
            }
        }
        shapeStyle(parent, out, depth + 1);
    }

    /// The vertical placement of a text box's or placeholder's text: field 2 of the
    /// `TSWP.ShapeStylePropertiesArchive` (field 11 of a `TSWP.ShapeStyleArchive`), 0 top,
    /// 1 middle, 2 bottom, taken from the parent style when the style sets none; null when
    /// no style in the chain says.
    private String textAnchor(long style, int depth) throws IOException {
        if (style < 0 || depth > 16 || typeOf(style) != T_TEXT_SHAPE_STYLE) {
            return null;
        }
        Protobuf st = object(style, T_TEXT_SHAPE_STYLE);
        if (st == null) {
            return null;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = sub(st.message(), 1);
                while (base != null && base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 2 && props.wireType() == Protobuf.VARINT) {
                        long v = props.varint();
                        return v == 1 ? TextFrame.MIDDLE : v == 2 ? TextFrame.BOTTOM
                                : TextFrame.TOP;
                    }
                }
            }
        }
        return parent == style ? null : textAnchor(parent, depth + 1);
    }

    /// Whether a text box's or placeholder's text shrinks to fit it: field 1 of the
    /// `TSWP.ShapeStylePropertiesArchive`, taken from the parent style when the style sets
    /// none; false when no style in the chain says.
    private boolean textShrinks(long style, int depth) throws IOException {
        if (style < 0 || depth > 16 || typeOf(style) != T_TEXT_SHAPE_STYLE) {
            return false;
        }
        Protobuf st = object(style, T_TEXT_SHAPE_STYLE);
        if (st == null) {
            return false;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = sub(st.message(), 1);
                while (base != null && base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 1 && props.wireType() == Protobuf.VARINT) {
                        return props.varint() != 0;
                    }
                }
            }
        }
        return parent != style && textShrinks(parent, depth + 1);
    }

    /// The columns of a text box's or placeholder's text: field 4 of the
    /// `TSWP.ShapeStylePropertiesArchive`, a `TSWP.ColumnsArchive` whose field 1 holds equal
    /// columns (count in field 1, the gap in field 2 as a fraction of the text's width) and
    /// field 2 unequal ones (count in field 1). Taken from the parent style when the style
    /// sets none; null when no style in the chain says. Returns the count and the gap.
    private float[] textColumns(long style, int depth) throws IOException {
        if (style < 0 || depth > 16 || typeOf(style) != T_TEXT_SHAPE_STYLE) {
            return null;
        }
        Protobuf st = object(style, T_TEXT_SHAPE_STYLE);
        if (st == null) {
            return null;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = sub(st.message(), 1);
                while (base != null && base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 4 && props.wireType() == Protobuf.BYTES) {
                        return columns(props.message());
                    }
                }
            }
        }
        return parent == style ? null : textColumns(parent, depth + 1);
    }

    /// A text box's or placeholder's insets, left, top, right and bottom in points: field 6
    /// of the `TSWP.ShapeStylePropertiesArchive`, a `TSWP.PaddingArchive` of four floats
    /// (an absent float is 0, so an empty one is no inset at all), taken from the parent
    /// style when the style sets none; null when no style in the chain says. Without it every
    /// box had PowerPoint's 7.2 and 3.6, and a box Keynote grew to exactly the width of its
    /// word with no inset, "DevOps" at 40 points, broke it into "DevOp" and "s".
    private float[] textPadding(long style, int depth) throws IOException {
        if (style < 0 || depth > 16 || typeOf(style) != T_TEXT_SHAPE_STYLE) {
            return null;
        }
        Protobuf st = object(style, T_TEXT_SHAPE_STYLE);
        if (st == null) {
            return null;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = sub(st.message(), 1);
                while (base != null && base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 6 && props.wireType() == Protobuf.BYTES) {
                        return padding(props.message());
                    }
                }
            }
        }
        return parent == style ? null : textPadding(parent, depth + 1);
    }

    static float[] padding(Protobuf p) throws IOException {
        float[] r = {0, 0, 0, 0};
        while (p.next()) {
            int f = p.field();
            if (f >= 1 && f <= 4 && p.wireType() == Protobuf.FIXED32) {
                float v = p.float32();
                r[f - 1] = v >= 0 && v < 1000 ? v : 0;
            }
        }
        return r;
    }

    private static float[] columns(Protobuf c) throws IOException {
        float[] r = {1, 0};
        while (c.next()) {
            if ((c.field() == 1 || c.field() == 2) && c.wireType() == Protobuf.BYTES) {
                Protobuf eq = c.message();
                while (eq.next()) {
                    if (eq.field() == 1 && eq.wireType() == Protobuf.VARINT) {
                        r[0] = Math.max(1, Math.min(12, (int) eq.varint()));
                    } else if (eq.field() == 2 && eq.wireType() == Protobuf.FIXED32) {
                        float gap = eq.float32();
                        r[1] = gap >= 0 && gap < 1000 ? gap : 0;
                    }
                }
            }
        }
        return r;
    }

    /// The first and last points of a connection line's path (field 7 of a
    /// `TSD.PathSourceArchive`), or null for any other path.
    private static float[] connectionEnds(Protobuf p) throws IOException {
        Protobuf conn = sub(p, 7);
        Protobuf path = conn == null ? null : sub(conn, 1);
        Protobuf bezier = path == null ? null : sub(path, 3);
        if (bezier == null) {
            return null;
        }
        float[] r = null;
        while (bezier.next()) {
            if (bezier.field() == 1 && bezier.wireType() == Protobuf.BYTES) {
                Protobuf el = bezier.message();
                float[] last = null;
                while (el.next()) {
                    if (el.field() == 2 && el.wireType() == Protobuf.BYTES) {
                        last = pair(el.message());
                    }
                }
                if (last != null) {
                    if (r == null) {
                        r = new float[] {last[0], last[1], last[0], last[1]};
                    } else {
                        r[2] = last[0];
                        r[3] = last[1];
                    }
                }
            }
        }
        return r;
    }

    /// The two ends of a `TSD.PathSourceArchive` whose bezier path (field 5, its elements in
    /// field 3: a type in 1, 1 move and 2 line, and a point in 2) is one open straight
    /// segment, as x1, y1, x2, y2; null for any other path. Keynote's drawn lines and arrows
    /// are such paths, and read as their bounding rectangle they lost their direction and
    /// their arrowheads.
    static float[] straightSegment(Protobuf p) throws IOException {
        Protobuf bezier = sub(p, 5);
        Protobuf path = bezier == null ? null : sub(bezier, 3);
        if (path == null) {
            return null;
        }
        float[] r = new float[4];
        int n = 0;
        while (path.next()) {
            if (path.field() != 1 || path.wireType() != Protobuf.BYTES) {
                continue;
            }
            Protobuf el = path.message();
            long type = -1;
            float[] pt = null;
            while (el.next()) {
                if (el.field() == 1 && el.wireType() == Protobuf.VARINT) {
                    type = el.varint();
                } else if (el.field() == 2 && el.wireType() == Protobuf.BYTES) {
                    pt = pair(el.message());
                }
            }
            if (pt == null || type != (n == 0 ? 1 : 2) || n > 1) {
                return null;
            }
            r[n * 2] = pt[0];
            r[n * 2 + 1] = pt[1];
            n++;
        }
        return n == 2 ? r : null;
    }

    private static LineStyle stroke(Protobuf s) throws IOException {
        int c = 0;
        float w = 1;
        boolean brush = false;
        while (s.next()) {
            if (s.field() == 1 && s.wireType() == Protobuf.BYTES) {
                c = color(s.message());
            } else if (s.field() == 2 && s.wireType() == Protobuf.FIXED32) {
                float v = s.float32();
                if (v >= 0 && v < 1000) {
                    w = v;
                }
            } else if (s.field() == 7 && s.wireType() == Protobuf.BYTES) {
                // a brush stroke (TSD.SmartStrokeArchive, "Chalk2", "Pen"...): its texture
                // covers about half the nominal width, as Keynote's PDF shows a 14 point
                // chalk arrow; drawn solid at full width it read twice as heavy
                brush = true;
            } else if (s.field() == 6 && s.wireType() == Protobuf.BYTES) {
                // TSD.StrokePatternArchive: type 2 is the empty pattern, a stroke that is
                // switched off (what every text box and placeholder carries)
                Protobuf pat = s.message();
                while (pat.next()) {
                    if (pat.field() == 1 && pat.wireType() == Protobuf.VARINT
                            && pat.varint() == 2) {
                        return LineStyle.NONE;
                    }
                }
            }
        }
        if (brush) {
            w = w / 2;
        }
        return w > 0 ? new LineStyle(c, w) : LineStyle.NONE;
    }

    /// The arrowhead a `TSD.LineEndArchive` names (field 5, "simple arrow", "filled
    /// arrow", "filled circle" and so on), as the model's arrow kind; `ARROW_NONE` for a line end of
    /// another kind or none, which still decides over the parent style's.
    private static String lineEnd(Protobuf e) throws IOException {
        String name = null;
        while (e.next()) {
            if (e.field() == 5 && e.wireType() == Protobuf.BYTES) {
                name = e.string();
            }
        }
        if (name == null) {
            return LineStyle.ARROW_NONE;
        }
        if (name.indexOf("arrow") >= 0) {
            return name.indexOf("filled") >= 0 ? LineStyle.ARROW_TRIANGLE : LineStyle.ARROW_OPEN;
        }
        if (name.indexOf("circle") >= 0) {
            return LineStyle.ARROW_OVAL;
        }
        return LineStyle.ARROW_NONE;
    }

    /// A `TSD.PathSourceArchive`. A scalar path of type 0 is a (rounded) rectangle, 1 a
    /// polygon, 2 a star; a bezier path is drawn as an ellipse only when it is one, and
    /// anything not recognized as its bounding rectangle.
    private static String pathGeometry(Protobuf p) throws IOException {
        while (p.next()) {
            if (p.field() == 2 && p.wireType() == Protobuf.BYTES) {
                return scalarGeometry(p.message());
            }
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                Protobuf pp = p.message();
                while (pp.next()) {
                    if (pp.field() == 1 && pp.wireType() == Protobuf.VARINT) {
                        long t = pp.varint();
                        if (t == 1 || t == 10) {
                            return "rightArrow";
                        }
                        if (t == 100) {
                            return "star5";
                        }
                    }
                }
            } else if (p.field() == 3 && p.wireType() == Protobuf.BYTES) {
                return "ellipse";
            }
        }
        return "rect";
    }

    private static String scalarGeometry(Protobuf sc) throws IOException {
        long type = 0;
        float scalar = 0;
        while (sc.next()) {
            if (sc.field() == 1 && sc.wireType() == Protobuf.VARINT) {
                type = sc.varint();
            } else if (sc.field() == 2 && sc.wireType() == Protobuf.FIXED32) {
                scalar = sc.float32();
            }
        }
        if (type == 1) {
            return "triangle";
        }
        if (type == 2) {
            return "star5";
        }
        return scalar > 0 ? "roundRect" : "rect";
    }

    /// A `TSP.Color`: RGB floats in fields 3, 4 and 5.
    private static int color(Protobuf c) throws IOException {
        float[] rgb = new float[3];
        while (c.next()) {
            int f = c.field();
            if (f >= 3 && f <= 5 && c.wireType() == Protobuf.FIXED32) {
                rgb[f - 3] = c.float32();
            }
        }
        int r = 0;
        for (int i = 0; i < 3; i++) {
            float v = rgb[i];
            int b = Float.isNaN(v) ? 0 : (int) (Math.max(0, Math.min(1, v)) * 255 + 0.5f);
            r = r << 8 | b;
        }
        return r;
    }

    /// A `TSD.GroupArchive`: the group's geometry in its drawable (field 1) and its children,
    /// bottom first, in field 2. A child's position is relative to the group's corner. Null
    /// for a group none of whose children could be read.
    private SlideElement group(Protobuf p, int depth) throws IOException {
        Protobuf drawable = empty();
        List<Long> kids = new ArrayList<Long>();
        while (p.next()) {
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                drawable = p.message();
            } else if (p.field() == 2 && p.wireType() == Protobuf.BYTES) {
                long r = ref(p);
                if (r >= 0) {
                    kids.add(Long.valueOf(r));
                }
            }
        }
        float[] g = geometry(drawable);
        List<SlideElement> children = new ArrayList<SlideElement>();
        for (Long k : kids) {
            SlideElement c = drawable(k.longValue(), null, depth + 1);
            if (c != null) {
                children.add(c.withTransform(c.x + g[0], c.y + g[1], c.width, c.height, c.rotation,
                        c.flipH, c.flipV));
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        if (children.size() == 1 && g[4] == 0) {
            return children.get(0);
        }
        return new GroupElement(nextId("g"), null, children, g[0], g[1], g[2], g[3], g[4], false, false);
    }

    /// A `TSD.MovieArchive`, a video or a sound: the drawable in field 1, the trim's start and
    /// end in seconds in fields 3 and 4, audio only in 9, the movie's data in 14, its poster
    /// frame in 15 and the repeat option in 24 (0 none, 1 loop, 2 back and forth, played here
    /// as a loop). A sound, or a movie with no poster, shows a neutral placeholder. A media
    /// placeholder of a master, which holds no movie, is skipped.
    private SlideElement movie(Protobuf p) throws IOException {
        Protobuf drawable = empty();
        long data = -1;
        long poster = -1;
        float start = 0;
        float end = 0;
        boolean loop = false;
        while (p.next()) {
            int f = p.field();
            int w = p.wireType();
            if (f == 1 && w == Protobuf.BYTES) {
                drawable = p.message();
            } else if (f == 3 && w == Protobuf.FIXED32) {
                start = p.float32();
            } else if (f == 4 && w == Protobuf.FIXED32) {
                end = p.float32();
            } else if (f == 14 && w == Protobuf.BYTES) {
                data = ref(p);
            } else if (f == 15 && w == Protobuf.BYTES) {
                poster = ref(p);
            } else if (f == 24 && w == Protobuf.VARINT) {
                loop = p.varint() != 0;
            }
            // Volume and autoplay are deliberately not read. Compared across 1890 movies in
            // 436 decks, no field behaves like a volume: the only per-movie float besides the
            // trim (field 7) is 0 in 1828 movies and 1 in 60, where a volume would be 1 almost
            // everywhere. Of the 0/1 flags (9, 23, 28), none can be tied to autoplay without a
            // deck known to set it, and guessing would start clips the author meant to be
            // clicked, or silence ones meant to be heard.
        }
        String clipName = dataFile(data);
        if (clipName == null) {
            if (data >= 0) {
                warn("A movie's data file is missing from the Keynote package");
            }
            return null;
        }
        float[] g = geometry(drawable);
        String id = nextId("e");
        String posterName = dataFile(poster);
        Picture pic = posterName == null
                ? new Picture(id + "p", OdpReader.placeholderPng(), "image/png", 1, 1, null)
                : new Picture(id + "p", parts.get(posterName), mime(posterName), g[2], g[3], null);
        // a movie shown on many slides, each trimmed its own way, is one file; one copy of it
        Picture clip = clips.get(clipName);
        if (clip == null) {
            clip = clip(parts, media, id + "m", clipName, mediaMime(clipName), g[2], g[3]);
            clips.put(clipName, clip);
        }
        PictureElement pe = new PictureElement(id, null, pic, g[0], g[1], g[2], g[3], g[4],
                false, false, 0, 0, 0, 0, null).withMedia(clip);
        return pe.withPlayback(start, end, loop);
    }

    /// The MIME type of a movie or sound, from its file name.
    static String mediaMime(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        if ("mp4".equalsIgnoreCase(ext) || "m4v".equalsIgnoreCase(ext)) {
            return "video/mp4";
        }
        if ("mp3".equalsIgnoreCase(ext)) {
            return "audio/mpeg";
        }
        if ("m4a".equalsIgnoreCase(ext) || "aac".equalsIgnoreCase(ext)) {
            return "audio/mp4";
        }
        if ("wav".equalsIgnoreCase(ext)) {
            return "audio/wav";
        }
        if ("aif".equalsIgnoreCase(ext) || "aiff".equalsIgnoreCase(ext)) {
            return "audio/aiff";
        }
        return "video/quicktime";
    }

    private SlideElement image(Protobuf p) throws IOException {
        Protobuf drawable = empty();
        long data = -1;
        long mask = -1;
        long style = -1;
        long raster = -1;
        while (p.next()) {
            if (p.field() == 1 && p.wireType() == Protobuf.BYTES) {
                drawable = p.message();
            } else if (p.field() == 3 && p.wireType() == Protobuf.BYTES) {
                style = ref(p);
            } else if (p.field() == 11) {
                data = ref(p);
            } else if (p.field() == 5 && p.wireType() == Protobuf.BYTES) {
                mask = ref(p);
            } else if (p.field() > 11 && p.field() < 24 && p.wireType() == Protobuf.BYTES) {
                long r = ref(p);
                String n = dataFile(r);
                if (n != null && !isPdf(n)) {
                    raster = r;
                }
            }
        }
        if (raster >= 0 && isPdf(String.valueOf(dataFile(data)))) {
            // a PDF image (a theme's vector art) has no decoder here and drew as an empty
            // white box; Keynote keeps a raster rendering of it beside the PDF (the
            // "-small-" file), which is what the slide shows instead
            data = raster;
        }
        float[] g = geometry(drawable);
        float[] crop = new float[4];
        Protobuf m = object(mask, T_MASK);
        if (m != null && g[2] > 0 && g[3] > 0) {
            // TSD.MaskArchive: its drawable's box is the visible part of the image, in the
            // image's own coordinates; the picture becomes that box, the rest cut away
            Protobuf md = sub(m, 1);
            float[] k = md == null ? null : geometry(md);
            if (k != null && k[2] > 0 && k[3] > 0) {
                float l = Math.max(0, k[0]);
                float t = Math.max(0, k[1]);
                float r = Math.min(g[2], k[0] + k[2]);
                float b = Math.min(g[3], k[1] + k[3]);
                if (r > l && b > t) {
                    crop[0] = l / g[2];
                    crop[1] = t / g[3];
                    crop[2] = (g[2] - r) / g[2];
                    crop[3] = (g[3] - b) / g[3];
                    g[0] += l;
                    g[1] += t;
                    g[2] = r - l;
                    g[3] = b - t;
                }
            }
        }
        String name = dataFile(data);
        if (name == null) {
            warn("An image's data file is missing from the Keynote package");
            return null;
        }
        String id = nextId("e");
        Picture pic = new Picture(id + "p", parts.get(name), mime(name), g[2], g[3], null);
        PictureElement pe = new PictureElement(id, null, pic, g[0], g[1], g[2], g[3], g[4],
                false, false, crop[0], crop[1], crop[2], crop[3], null);
        float opacity = mediaOpacity(style, 0);
        return opacity < 1 ? pe.withOpacity(opacity) : pe;
    }

    /// The opacity of a `TSD.MediaStyleArchive` (3016), an image's style: field 2 of its
    /// properties (field 11), from its parent style (field 3 of its `TSS.StyleArchive`,
    /// field 1) when it sets none; 1 when no style in the chain sets one.
    private float mediaOpacity(long style, int depth) throws IOException {
        if (style < 0 || depth > 16 || typeOf(style) != T_SHAPE_STYLE) {
            return 1;
        }
        Protobuf st = object(style, T_SHAPE_STYLE);
        if (st == null) {
            return 1;
        }
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = st.message();
                while (base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            } else if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                Protobuf props = st.message();
                while (props.next()) {
                    if (props.field() == 2 && props.wireType() == Protobuf.FIXED32) {
                        float o = props.float32();
                        return o != o ? 1 : Math.max(0, Math.min(1, o));
                    }
                }
            }
        }
        return parent == style ? 1 : mediaOpacity(parent, depth + 1);
    }

    private String dataFile(long id) {
        if (id < 0) {
            return null;
        }
        String n = dataNames.get(Long.valueOf(id));
        if (n != null && parts.containsKey("Data/" + n)) {
            return "Data/" + n;
        }
        String suffix = "-" + id + ".";
        Iterator<String> it = parts.keySet().iterator();
        while (it.hasNext()) {
            String k = it.next();
            if (k.startsWith("Data/") && k.indexOf(suffix) >= 5) {
                return k;
            }
        }
        return null;
    }

    /// A `TSWP.StorageArchive`: the text in field 3, paragraphs broken at U+2029 or a line
    /// break, paragraph style runs from the attribute table in field 5 and character style
    /// runs from the one in field 8. A paragraph style gives its paragraphs their alignment
    /// and the font, size and colour its characters start from; a character style overrides
    /// only what it sets.
    private TextFrame storage(long id) throws IOException {
        Protobuf s = object(id, T_STORAGE);
        if (s == null) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        List<int[]> runs = new ArrayList<int[]>();
        List<Long> styles = new ArrayList<Long>();
        List<int[]> paraRuns = new ArrayList<int[]>();
        List<Long> paraStyles = new ArrayList<Long>();
        List<int[]> listRuns = new ArrayList<int[]>();
        List<Long> listStyles = new ArrayList<Long>();
        List<int[]> levelRuns = new ArrayList<int[]>();
        while (s.next()) {
            if (s.field() == 3 && s.wireType() == Protobuf.BYTES) {
                text.append(s.string());
            } else if (s.field() == 5 && s.wireType() == Protobuf.BYTES) {
                readRuns(s.message(), paraRuns, paraStyles);
                // A paragraph entry with no style continues the one before it: an older
                // Keynote (as of 2017-2018) wrote only the first bullet's style, and read as
                // "no style" every bullet after the first came out in the default size.
                for (int k = 1; k < paraStyles.size(); k++) {
                    if (paraStyles.get(k).longValue() < 0) {
                        paraStyles.set(k, paraStyles.get(k - 1));
                    }
                }
            } else if (s.field() == 6 && s.wireType() == Protobuf.BYTES) {
                readLevels(s.message(), levelRuns);
            } else if (s.field() == 7 && s.wireType() == Protobuf.BYTES) {
                readRuns(s.message(), listRuns, listStyles);
                // as for paragraph styles, an entry with no list style continues the one before
                for (int k = 1; k < listStyles.size(); k++) {
                    if (listStyles.get(k).longValue() < 0) {
                        listStyles.set(k, listStyles.get(k - 1));
                    }
                }
            } else if (s.field() == 8 && s.wireType() == Protobuf.BYTES) {
                readRuns(s.message(), runs, styles);
            }
        }
        List<Block> blocks = new ArrayList<Block>();
        String all = text.toString();
        int start = 0;
        int len = all.length();
        for (int i = 0; i <= len; i++) {
            char c = i < len ? all.charAt(i) : '\n';
            if (c == '\n' || c == PARAGRAPH_SEPARATOR || c == '\r') {
                int pk = styleIndex(paraRuns, start);
                // style, alignment, line spacing multiple, space before, space after: Keynote's
                // defaults are single spacing and no paragraph spacing, not a word processor's
                Object[] para = new Object[] {TextStyle.DEFAULT, null, Float.valueOf(1),
                    Float.valueOf(0), Float.valueOf(0)};
                if (pk >= 0) {
                    paraStyle(paraStyles.get(pk).longValue(), para, 0);
                }
                TextStyle base = (TextStyle) para[0];
                RichText.Builder b = new RichText.Builder();
                int pos = start;
                while (pos < i) {
                    int k = styleIndex(runs, pos);
                    int next = i;
                    if (k + 1 < runs.size() && runs.get(k + 1)[0] < next) {
                        next = runs.get(k + 1)[0];
                    }
                    TextStyle ts = k < 0 ? base : charStyle(styles.get(k).longValue(), base, 0);
                    // Keynote's line break (Shift-Return) is U+2028 inside the paragraph; the
                    // layout breaks a line at '\n' and took U+2028 for a space, so a list
                    // with a blank line in it came out a line short and its middle-anchored
                    // box centred text Keynote shows filling the box from the top
                    String piece = all.substring(pos, next).replace(LINE_SEPARATOR, '\n');
                    if (dropAnchors) {
                        piece = withoutAnchors(piece);
                    }
                    if (piece.length() > 0) {
                        b.append(piece, ts);
                    }
                    pos = next;
                }
                Paragraph para0 = new Paragraph(nextId("p"), "Normal", Paragraph.LEFT,
                        Paragraph.NO_LIST, 0, 0, ((Float) para[3]).floatValue(),
                        ((Float) para[4]).floatValue(), 0, ((Float) para[2]).floatValue(), false,
                        false, b.build());
                if (para[1] != null) {
                    para0 = para0.withAlign((String) para[1]);
                }
                int lk = styleIndex(listRuns, start);
                if (lk >= 0 && listStyles.get(lk).longValue() >= 0 && i > start) {
                    int vk = styleIndex(levelRuns, start);
                    int level = vk < 0 ? 0 : Math.max(0, Math.min(8, levelRuns.get(vk)[1]));
                    para0 = listed(para0, listStyles.get(lk).longValue(), level);
                }
                blocks.add(para0);
                start = i + 1;
            }
        }
        return new TextFrame(blocks);
    }

    private void readRuns(Protobuf table, List<int[]> runs, List<Long> styles)
            throws IOException {
        while (table.next()) {
            if (table.field() == 1 && table.wireType() == Protobuf.BYTES) {
                Protobuf e = table.message();
                long at = 0;
                long styleId = -1;
                while (e.next()) {
                    if (e.field() == 1 && e.wireType() == Protobuf.VARINT) {
                        at = e.varint();
                    } else if (e.field() == 2) {
                        styleId = ref(e);
                    }
                }
                int last = runs.isEmpty() ? -1 : runs.get(runs.size() - 1)[0];
                // runs must ascend; an out of order or absurd entry is dropped
                if (at > last && at < Integer.MAX_VALUE) {
                    runs.add(new int[] {(int) at});
                    styles.add(Long.valueOf(styleId));
                }
            }
        }
    }

    // the paragraph level table (a storage's field 6): entries of a character index and a level
    private static void readLevels(Protobuf table, List<int[]> runs) throws IOException {
        while (table.next()) {
            if (table.field() == 1 && table.wireType() == Protobuf.BYTES) {
                Protobuf e = table.message();
                long at = 0;
                long level = 0;
                while (e.next()) {
                    if (e.field() == 1 && e.wireType() == Protobuf.VARINT) {
                        at = e.varint();
                    } else if (e.field() == 2 && e.wireType() == Protobuf.VARINT) {
                        level = e.varint();
                    }
                }
                int last = runs.isEmpty() ? -1 : runs.get(runs.size() - 1)[0];
                if (at > last && at < Integer.MAX_VALUE) {
                    runs.add(new int[] {(int) at, (int) Math.min(8, level)});
                }
            }
        }
    }

    /// A paragraph as its list style shows it at `level`: a bulleted paragraph when that level
    /// draws a character, indented as Keynote indents the level; unchanged for a level with no
    /// label (the "None" style every title uses) and for picture and number labels, which are
    /// not read yet.
    private Paragraph listed(Paragraph p, long listStyle, int level) throws IOException {
        Object[] out = new Object[4];
        listLevel(listStyle, level, out, 0);
        float indent = out[2] instanceof Float ? ((Float) out[2]).floatValue() : 0;
        if (!(out[0] instanceof Integer) || ((Integer) out[0]).intValue() != LABEL_TEXT
                || !(out[1] instanceof String) || ((String) out[1]).trim().length() == 0) {
            // a level with no label still indents its text: code pasted at level 2 of the
            // "None" list started 36 points in, and read flush left every line wrapped
            // elsewhere and a highlight box drawn over a word framed another one
            return indent > 0 ? p.withIndent(indent) : p;
        }
        Paragraph q = p.withList(Paragraph.BULLET, level).withListFormat(((String) out[1]).trim());
        // the layout draws the bullet just left of the text and stops at the box's edge, so
        // the text starts a bullet's width (about half the text size, as Keynote spaces it)
        // past the level's indent or a large bullet ran into the first letters
        float size = p.text.runCount() > 0 ? p.text.runStyle(0).size : 0;
        float own = Math.max(0, indent - LAYOUT_LIST_INDENT * level + size * BULLET_GAP);
        // the label stands at the level's label indent (field 12), not just left of the text:
        // a hanging first-line indent reaching back to it puts it there, and keeps Keynote's
        // gap between a check mark and its words that the layout's default label room lost
        float label = out[3] instanceof Float ? ((Float) out[3]).floatValue() : 0;
        float text = own + LAYOUT_LIST_INDENT * (level + 1);
        if (text - label > LAYOUT_LIST_INDENT) {
            q = q.withIndents(own, label - text, q.rightIndent);
            return q;
        }
        return own > 0 ? q.withIndent(own) : q;
    }

    /// One level of a `TSWP.ListStyleArchive` (2023), resolved through its parents: the label
    /// type in `out[0]` (field 11, one entry per level), the label character in `out[1]`
    /// (field 16), the level's indent in `out[2]` (field 13) and its label's indent in
    /// `out[3]` (field 12). A style that overrides only
    /// the character, as a slide's own list style does, takes the type from its parent.
    private void listLevel(long id, int level, Object[] out, int depth) throws IOException {
        Protobuf st = depth > 16 ? null : object(id, T_LIST_STYLE);
        if (st == null) {
            return;
        }
        long parent = parentStyle(st);
        if (parent >= 0 && parent != id) {
            listLevel(parent, level, out, depth + 1);
        }
        st = object(id, T_LIST_STYLE);
        int types = 0;
        int labels = 0;
        int indents = 0;
        int labelIndents = 0;
        while (st.next()) {
            int f = st.field();
            if (f == 11 && st.wireType() == Protobuf.VARINT) {
                long v = st.varint();
                if (types == level) {
                    out[0] = Integer.valueOf((int) v);
                }
                types++;
            } else if (f == 16 && st.wireType() == Protobuf.BYTES) {
                String v = st.string();
                if (labels == level) {
                    out[1] = v;
                }
                labels++;
            } else if (f == 12 && st.wireType() == Protobuf.FIXED32) {
                float v = st.float32();
                if (labelIndents == level && v >= 0 && v < 2000) {
                    out[3] = Float.valueOf(v);
                }
                labelIndents++;
            } else if (f == 13 && st.wireType() == Protobuf.FIXED32) {
                float v = st.float32();
                if (indents == level && v >= 0 && v < 2000) {
                    out[2] = Float.valueOf(v);
                }
                indents++;
            }
        }
    }

    private static int styleIndex(List<int[]> runs, int pos) {
        // the last run starting at or before pos; runs are in ascending order, so a binary
        // search keeps a storage of many runs linear overall
        int lo = 0;
        int hi = runs.size() - 1;
        int k = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (runs.get(mid)[0] <= pos) {
                k = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return k;
    }

    /// A `TSWP.ParagraphStyleArchive` (2022) resolved into `out`: the character style its
    /// text starts from in `out[0]`, its alignment in `out[1]` (null for natural). Its parent
    /// (field 3 of its `TSS.StyleArchive`, field 1) applies first; then its character
    /// properties (field 11) and the alignment of its paragraph properties (field 12, field 1:
    /// 0 left, 1 right, 2 centre, 3 justified, 4 natural), with their line spacing (field 13)
    /// in `out[2]`.
    private void paraStyle(long id, Object[] out, int depth) throws IOException {
        Protobuf st = depth > 16 ? null : object(id, T_PARA_STYLE);
        if (st == null) {
            return;
        }
        long parent = parentStyle(st);
        if (parent >= 0 && parent != id) {
            paraStyle(parent, out, depth + 1);
        }
        st = object(id, T_PARA_STYLE);
        while (st.next()) {
            if (st.field() == 11 && st.wireType() == Protobuf.BYTES) {
                out[0] = charProps(st.message(), (TextStyle) out[0]);
            } else if (st.field() == 12 && st.wireType() == Protobuf.BYTES) {
                Protobuf pp = st.message();
                while (pp.next()) {
                    if (pp.field() == 1 && pp.wireType() == Protobuf.VARINT) {
                        long a = pp.varint();
                        out[1] = a == 1 ? Paragraph.RIGHT : a == 2 ? Paragraph.CENTER
                                : a == 3 ? Paragraph.JUSTIFY : a == 0 ? Paragraph.LEFT : null;
                    } else if ((pp.field() == 13 || pp.field() == 8) && pp.wireType() == Protobuf.BYTES) {
                        // field 13 is the TSWP.LineSpacingArchive in what Keynote writes (field
                        // 8 there is a flag); a message in 8 is read the same for older fixtures
                        float m = lineSpacing(pp.message());
                        if (m > 0) {
                            out[2] = Float.valueOf(m);
                        }
                    } else if ((pp.field() == 14 || pp.field() == 15)
                            && pp.wireType() == Protobuf.FIXED32) {
                        float v = pp.float32();
                        if (v >= 0 && v < 2000) {
                            out[pp.field() == 15 ? 3 : 4] = Float.valueOf(v);
                        }
                    }
                }
            }
        }
    }

    /// A `TSWP.LineSpacingArchive`: mode (field 1, 0 relative) and amount (field 2). The
    /// multiple of a relative spacing; 0 for the other modes (minimum, exact, between), which
    /// a multiple cannot express and which therefore keep single spacing.
    static float lineSpacing(Protobuf ls) throws IOException {
        long mode = 0;
        float amount = 1;
        while (ls.next()) {
            if (ls.field() == 1 && ls.wireType() == Protobuf.VARINT) {
                mode = ls.varint();
            } else if (ls.field() == 2 && ls.wireType() == Protobuf.FIXED32) {
                amount = ls.float32();
            }
        }
        return mode == 0 && amount > 0.1f && amount < 10 ? amount : 0;
    }

    // field 3 of a style's TSS.StyleArchive (its field 1): the parent style, or -1
    private long parentStyle(Protobuf st) throws IOException {
        long parent = -1;
        while (st.next()) {
            if (st.field() == 1 && st.wireType() == Protobuf.BYTES) {
                Protobuf base = st.message();
                while (base.next()) {
                    if (base.field() == 3 && base.wireType() == Protobuf.BYTES) {
                        parent = ref(base);
                    }
                }
            }
        }
        return parent;
    }

    /// A `TSWP.CharacterStyleArchive` over `base`: its parent first, then its properties
    /// (field 11).
    private TextStyle charStyle(long id, TextStyle base, int depth) throws IOException {
        Protobuf s = depth > 16 ? null : object(id, T_CHAR_STYLE);
        if (s == null) {
            return base;
        }
        long parent = parentStyle(s);
        TextStyle t = parent >= 0 && parent != id ? charStyle(parent, base, depth + 1) : base;
        Protobuf props = sub(object(id, T_CHAR_STYLE), 11);
        return props == null ? t : charProps(props, t);
    }

    /// Character style properties (a `TSWP.CharacterStyleArchive` field 11) over `base` -- bold 1, italic 2, size 3,
    /// font name 5, colour 7.
    private TextStyle charProps(Protobuf props, TextStyle base) throws IOException {
        TextStyle t = base;
        while (props.next()) {
            int f = props.field();
            int w = props.wireType();
            if (f == 1 && w == Protobuf.VARINT) {
                t = t.withBold(props.varint() != 0);
            } else if (f == 2 && w == Protobuf.VARINT) {
                t = t.withItalic(props.varint() != 0);
            } else if (f == 3 && w == Protobuf.FIXED32) {
                float v = props.float32();
                if (v > 0 && v < 2000) {
                    t = t.withSize(v);
                }
            } else if (f == 5 && w == Protobuf.BYTES) {
                String font = props.string();
                if (font.length() > 0) {
                    t = t.withFont(font);
                }
            } else if (f == 7 && w == Protobuf.BYTES) {
                t = t.withColor(color(props.message()));
            }
        }
        return t;
    }
}
