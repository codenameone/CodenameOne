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

import com.codename1.impl.office.PackageCrypto;
import com.codename1.wordprocessing.Picture;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A slide presentation: slides of a common size, the theme they were designed with, and the
/// formats it is read from and written to.
///
/// A presentation is immutable. `PresentationModel` is the editable, undoable facade a
/// `SlideView` edits; `SlideShow` plays one.
///
/// ```java
/// void toPdf(InputStream in, OutputStream out) throws IOException {
///     Presentation deck = Presentation.read(in, Presentation.Format.PPTX);
///     Log.p(deck.getSlides().size() + " slides, first: " + deck.getSlides().get(0).title());
///     deck.write(out, Presentation.Format.PDF);
/// }
/// ```
///
/// Text inside slides is the word processing model of `com.codename1.wordprocessing`, so
/// every formatting feature a document has -- fonts, colors, lists, links, tables -- a slide
/// has too, laid out and drawn by the same code.
public final class Presentation {
    /// The formats a presentation is read from and written to.
    public enum Format {
        /// Codename One's own `.cn1slides`: a ZIP holding `presentation.xml`, with each text
        /// box in the `.cn1doc` vocabulary. Keeps everything the model holds, diagrams
        /// included.
        NATIVE("cn1slides", true, true),

        /// Office Open XML, the format of PowerPoint 2007 and later. Reads and writes shapes
        /// with preset geometry, fills, outlines and arrowheads, text with layout and master
        /// placeholder inheritance, pictures with cropping, tables with merged cells, groups,
        /// charts, speaker notes, transitions and entrance/exit animations. A diagram is
        /// written as a group of shapes.
        PPTX("pptx", true, true),

        /// OpenDocument presentation, the format of LibreOffice Impress and Keynote's
        /// export. Reads and writes the same features as PPTX.
        ODP("odp", true, true),

        /// Apple Keynote 2013 and later (`.key`). Read only: slides, text boxes and
        /// placeholders with their text, shapes, pictures and speaker notes are read from the
        /// package's archived objects. What cannot be decoded is listed in `getWarnings()`.
        KEY("key", true, false),

        /// PowerPoint 97-2003 (`.ppt`). Read only: text, shapes, pictures, notes and slide
        /// backgrounds.
        PPT("ppt", true, false),

        /// PDF, one page per visible slide. Write only.
        PDF("pdf", false, true);

        private final String extension;
        private final boolean readable;
        private final boolean writable;

        Format(String extension, boolean readable, boolean writable) {
            this.extension = extension;
            this.readable = readable;
            this.writable = writable;
        }

        /// The file extension without a dot.
        ///
        /// #### Returns
        ///
        /// the extension
        public String extension() {
            return extension;
        }

        /// True when a presentation can be read from this format.
        ///
        /// #### Returns
        ///
        /// true when readable
        public boolean canRead() {
            return readable;
        }

        /// True when a presentation can be written in this format.
        ///
        /// #### Returns
        ///
        /// true when writable
        public boolean canWrite() {
            return writable;
        }

        /// The format a file name's extension names, ignoring case.
        ///
        /// #### Parameters
        ///
        /// - `fileName`: the name
        ///
        /// #### Returns
        ///
        /// the format, or null when the extension is not a presentation format
        public static Format forFileName(String fileName) {
            if (fileName == null) {
                return null;
            }
            int dot = fileName.lastIndexOf('.');
            if (dot < 0) {
                return null;
            }
            String ext = fileName.substring(dot + 1);
            for (Format f : values()) {
                if (f.extension.equalsIgnoreCase(ext)) {
                    return f;
                }
            }
            return null;
        }
    }

    /// 16:9 at 960 by 540 points, PowerPoint's and Keynote's default.
    public static final float WIDE_WIDTH = 960;

    /// The height of a 16:9 slide in points.
    public static final float WIDE_HEIGHT = 540;

    /// The slide width in points.
    public final float width;

    /// The slide height in points.
    public final float height;

    /// The slides, never null.
    public final List<Slide> slides;

    /// The theme.
    public final Theme theme;

    /// The title, or null.
    public final String title;

    /// The next number `newId` hands out.
    public final long nextId;

    private final List<String> warnings;

    // a narration recorded over the show (Keynote's "Record Slideshow"), or null; set only on a
    // fresh copy before anyone else holds it, and carried by every with* copy. It names slides
    // by id, so a copy whose slides changed simply skips the steps of slides it no longer has.
    private Recording recording;

    // the slide layouts (Keynote's master slides), set only on a fresh copy before anyone
    // else holds it and carried by every with* copy like the recording
    private List<Slide> layouts = Collections.emptyList();
    // the slide master the layouts inherit from, or null; set like the layouts
    private Slide master;

    /// An empty 16:9 presentation with the default theme.
    public Presentation() {
        this(WIDE_WIDTH, WIDE_HEIGHT, null, Theme.DEFAULT, null, 1, null);
    }

    /// A presentation.
    ///
    /// #### Parameters
    ///
    /// - `width`: the slide width in points, greater than zero
    ///
    /// - `height`: the slide height in points, greater than zero
    ///
    /// - `slides`: the slides, or null
    ///
    /// - `theme`: the theme, or null for the default
    ///
    /// - `title`: the title, or null
    ///
    /// - `nextId`: the next id number
    ///
    /// - `warnings`: what a reader could not convert, or null
    public Presentation(float width, float height, List<Slide> slides, Theme theme,
            String title, long nextId, List<String> warnings) {
        // !(width > 0) also refuses NaN, which width <= 0 lets through
        if (!(width > 0) || !(height > 0) || width > 100000 || height > 100000) { // NOPMD LogicInversion
            throw new IllegalArgumentException("Bad slide size " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
        List<Slide> s = new ArrayList<Slide>();
        if (slides != null) {
            for (Slide x : slides) {
                if (x != null) {
                    s.add(x);
                }
            }
        }
        this.slides = Collections.unmodifiableList(s);
        this.theme = theme == null ? Theme.DEFAULT : theme;
        this.title = title;
        this.nextId = Math.max(1, nextId);
        List<String> w = new ArrayList<String>();
        if (warnings != null) {
            w.addAll(warnings);
        }
        this.warnings = Collections.unmodifiableList(w);
    }

    /// The slides.
    ///
    /// #### Returns
    ///
    /// the slides
    public List<Slide> getSlides() {
        return slides;
    }

    /// What the reader could not convert -- an unknown element, an undecodable Keynote
    /// object -- one line each. Empty for a presentation made in code.
    ///
    /// #### Returns
    ///
    /// the warnings
    public List<String> getWarnings() {
        return warnings;
    }

    /// An id that no element or slide in this presentation has, for a new element made from
    /// it. The presentation is immutable, so callers that make several ids in a row use
    /// `PresentationModel.newId` or `withNextId`.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: a letter that starts the id
    ///
    /// #### Returns
    ///
    /// the id
    public String newId(char prefix) {
        return String.valueOf(prefix) + nextId;
    }

    /// A slide by id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the index or -1
    public int indexOf(String id) {
        for (int i = 0; i < slides.size(); i++) {
            if (slides.get(i).id.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /// This presentation with other slides.
    ///
    /// #### Parameters
    ///
    /// - `value`: the slides
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withSlides(List<Slide> value) {
        return keepRecording(new Presentation(width, height, value, theme, title, nextId, warnings));
    }

    /// This presentation with one slide replaced.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// - `slide`: the slide
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withSlide(int index, Slide slide) {
        List<Slide> l = new ArrayList<Slide>(slides);
        l.set(index, slide);
        return withSlides(l);
    }

    /// This presentation with a slide inserted.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// - `slide`: the slide
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation insert(int index, Slide slide) {
        List<Slide> l = new ArrayList<Slide>(slides);
        l.add(index, slide);
        return withSlides(l);
    }

    /// This presentation without a slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation remove(int index) {
        List<Slide> l = new ArrayList<Slide>(slides);
        l.remove(index);
        return withSlides(l);
    }

    /// This presentation at another slide size. Elements keep their positions in points.
    ///
    /// #### Parameters
    ///
    /// - `w`: the width in points
    ///
    /// - `h`: the height in points
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withSize(float w, float h) {
        return keepRecording(new Presentation(w, h, slides, theme, title, nextId, warnings));
    }

    /// This presentation with another theme.
    ///
    /// #### Parameters
    ///
    /// - `value`: the theme
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withTheme(Theme value) {
        return keepRecording(new Presentation(width, height, slides, value, title, nextId, warnings));
    }

    /// This presentation with another title.
    ///
    /// #### Parameters
    ///
    /// - `value`: the title
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withTitle(String value) {
        return keepRecording(new Presentation(width, height, slides, theme, value, nextId, warnings));
    }

    /// This presentation with another next id number.
    ///
    /// #### Parameters
    ///
    /// - `value`: the number
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withNextId(long value) {
        return keepRecording(new Presentation(width, height, slides, theme, title, value, warnings));
    }

    /// This presentation with warnings.
    ///
    /// #### Parameters
    ///
    /// - `value`: the warnings
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withWarnings(List<String> value) {
        return keepRecording(new Presentation(width, height, slides, theme, title, nextId, value));
    }

    /// The text of every slide, slide by slide.
    ///
    /// #### Returns
    ///
    // this show's recording onto a copy of it
    private Presentation keepRecording(Presentation copy) {
        copy.recording = recording;
        copy.layouts = layouts;
        copy.master = master;
        return copy;
    }

    /// A copy of this presentation carrying a recorded narration.
    Presentation withRecording(Recording value) {
        Presentation p = new Presentation(width, height, slides, theme, title, nextId, warnings);
        p.recording = value;
        p.layouts = layouts;
        p.master = master;
        return p;
    }

    /// The slide layouts, Keynote's master slides. Each is a `Slide` whose `layout` is the
    /// layout's name, whose shapes with a `ShapeElement.placeholder` role are its placeholders
    /// and whose other elements are artwork shown behind every slide that uses it. A slide
    /// names its layout in its own `layout` and holds copies of what it takes from it, so a
    /// renderer never needs the layouts. Empty for a deck with none.
    ///
    /// #### Returns
    ///
    /// the layouts
    public List<Slide> getLayouts() {
        return layouts;
    }

    /// The layout with this name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the layout's name
    ///
    /// #### Returns
    ///
    /// the layout, or null
    public Slide getLayout(String name) {
        return SlideLayouts.byName(layouts, name);
    }

    /// This presentation with other layouts. The slides are left as they are; use
    /// `withLayoutChanged` or `withLayoutApplied` to make them follow.
    ///
    /// #### Parameters
    ///
    /// - `value`: the layouts, or null for none
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withLayouts(List<Slide> value) {
        Presentation p = keepRecording(new Presentation(width, height, slides, theme, title,
                nextId, warnings));
        List<Slide> l = new ArrayList<Slide>();
        if (value != null) {
            for (Slide s : value) {
                if (s != null) {
                    l.add(s);
                }
            }
        }
        p.layouts = Collections.unmodifiableList(l);
        return p;
    }

    /// This presentation with one layout added, replaced or removed, and every slide that used
    /// it following the change: its background where the slide kept the layout's, the
    /// layout's artwork, and each placeholder the slide left where the layout had it. A
    /// renamed layout renames the slides' reference to it; a slide whose layout was removed
    /// keeps everything it has and names no layout.
    ///
    /// #### Parameters
    ///
    /// - `index`: the layout's position; the size of the list adds one at the end
    ///
    /// - `layout`: the new layout, or null to remove the one at `index`
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withLayoutChanged(int index, Slide layout) {
        List<Slide> l = new ArrayList<Slide>(layouts);
        Slide before = index < l.size() ? l.get(index) : null;
        if (layout == null) {
            l.remove(index);
        } else if (before == null) {
            l.add(layout);
        } else {
            l.set(index, layout);
        }
        long[] next = {nextId};
        List<Slide> out = new ArrayList<Slide>();
        for (Slide s : slides) {
            if (before != null && before.layout != null && before.layout.equals(s.layout)) {
                s = layout == null ? s.withLayout(null)
                        : SlideLayouts.follow(s, before, layout, next);
            }
            out.add(s);
        }
        return new Presentation(width, height, out, theme, title, next[0], warnings)
                .carry(this).withLayoutsOnly(l);
    }

    /// This presentation with a layout given to one slide: the slide takes the layout's
    /// background and artwork, and each of its placeholders moves to the layout's frame for
    /// that role.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide's position
    ///
    /// - `name`: the name of one of `getLayouts`
    ///
    /// #### Returns
    ///
    /// the presentation, this one when no layout has that name
    public Presentation withLayoutApplied(int slide, String name) {
        Slide l = getLayout(name);
        if (l == null) {
            return this;
        }
        long[] next = {nextId};
        Slide s = SlideLayouts.follow(slides.get(slide), null, l, next);
        List<Slide> out = new ArrayList<Slide>(slides);
        out.set(slide, s);
        return new Presentation(width, height, out, theme, title, next[0], warnings)
                .carry(this).withLayoutsOnly(layouts);
    }

    private Presentation carry(Presentation from) {
        recording = from.recording;
        master = from.master;
        return this;
    }

    /// The slide master: the background, artwork and placeholder text styles every layout
    /// inherits, as a slide inherits from its layout (slide, then layout, then master). Each
    /// layout holds copies of what it takes from the master, so a reader of the layouts never
    /// needs it. Null for a deck with none.
    ///
    /// #### Returns
    ///
    /// the master, or null
    public Slide getMaster() {
        return master;
    }

    /// This presentation with another master. The layouts and slides are left as they are;
    /// use `withMasterChanged` to make them follow.
    ///
    /// #### Parameters
    ///
    /// - `value`: the master, or null for none
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withMaster(Slide value) {
        Presentation p = keepRecording(new Presentation(width, height, slides, theme, title,
                nextId, warnings));
        p.master = named(value);
        return p;
    }

    // a master always has a name, which is how a file refers to it
    private static Slide named(Slide m) {
        return m == null || m.layout != null ? m : m.withLayout("Master");
    }

    /// This presentation with its master changed, every layout following the master as a slide
    /// follows its layout -- background, artwork, the frame and text style of each placeholder
    /// the layout left as the master had it -- and every slide following its changed layout.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new master
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation withMasterChanged(Slide value) {
        if (value == null) {
            return withMaster(null);
        }
        long[] next = {nextId};
        // a deck given its first master takes it as the layouts already were: they gain its
        // artwork, and nothing of theirs moves or restyles
        Slide before = master == null ? value : master;
        List<Slide> nl = new ArrayList<Slide>();
        for (Slide l : layouts) {
            Slide f = SlideLayouts.follow(l, before, value, next);
            // a layout keeps its name: follow names the slide after what it follows
            nl.add(f.withLayout(l.layout));
        }
        List<Slide> out = new ArrayList<Slide>();
        for (Slide s : slides) {
            int i = s.layout == null ? -1 : layouts.indexOf(getLayout(s.layout));
            out.add(i < 0 ? s : SlideLayouts.follow(s, layouts.get(i), nl.get(i), next));
        }
        Presentation p = new Presentation(width, height, out, theme, title, next[0], warnings)
                .carry(this).withLayoutsOnly(nl);
        p.master = named(value);
        return p;
    }

    private Presentation withLayoutsOnly(List<Slide> l) {
        layouts = Collections.unmodifiableList(new ArrayList<Slide>(l));
        return this;
    }

    /// The narration recorded over the show, or null.
    Recording getRecording() {
        return recording;
    }

    /// the text
    public String plainText() {
        StringBuilder sb = new StringBuilder();
        for (Slide s : slides) {
            String t = s.plainText();
            if (t.length() > 0) {
                if (sb.length() > 0) {
                    sb.append("\n\n");
                }
                sb.append(t);
            }
        }
        return sb.toString();
    }

    /// Reads a presentation.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream; it is read to the end but not closed
    ///
    /// - `format`: the format, which must be readable
    ///
    /// #### Returns
    ///
    /// the presentation
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the file is not in that format
    public static Presentation read(InputStream in, Format format) throws IOException {
        if (in == null || format == null) {
            throw new IllegalArgumentException("A stream and a format are required");
        }
        switch (format) {
            case NATIVE:
                return NativeSlidesFormat.read(in);
            case PPTX:
                return PptxReader.read(new ByteArrayInputStream(PackageCrypto.unlock(PackageCrypto.readAll(in), null)));
            case ODP:
                return OdpReader.read(new ByteArrayInputStream(PackageCrypto.unlock(PackageCrypto.readAll(in), null)));
            case KEY:
                return KeynoteReader.read(in);
            case PPT:
                byte[] ppt = PackageCrypto.readAll(in);
                if (PackageCrypto.isEncryptedOoxml(ppt)) {
                    // an encrypted package named .ppt opens only with Office's default
                    // password, and inside is a PPTX, not a binary .ppt
                    return PptxReader.read(new ByteArrayInputStream(PackageCrypto.unlock(ppt, null)));
                }
                return PptReader.read(new ByteArrayInputStream(ppt));
            default:
                throw new IOException(format + " cannot be read");
        }
    }

    /// Reads a presentation from a file. A Keynote presentation, a `.key` file or a package
    /// directory, leaves its movies and sounds in the file and reads each only when it is
    /// played or saved, so a deck of large clips opens without holding them in memory; a
    /// PPTX or ODP package leaves its movies and sounds in the file the same way. The
    /// file must therefore stay as it is while the presentation is open: playing or saving a
    /// clip whose file was moved or changed fails with an `IOException` naming it. Save over
    /// the original by writing elsewhere first and renaming. Every other format is read as
    /// [#read(InputStream, Format)] reads it.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file or package directory, as `FileSystemStorage` names it
    /// - `format`: the format, which must be readable
    ///
    /// #### Returns
    ///
    /// the presentation
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read or is not in that format
    public static Presentation read(String path, Format format) throws IOException {
        if (path == null || format == null) {
            throw new IllegalArgumentException("A path and a format are required");
        }
        if (format == Format.KEY) {
            return KeynoteReader.read(path);
        }
        if (format == Format.PPTX && isZip(path)) {
            return PptxReader.read(path);
        }
        if (format == Format.ODP && isZip(path)) {
            Presentation odp = OdpReader.read(path);
            if (odp != null) {
                return odp;
            }
        }
        InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(path);
        try {
            return read(in, format);
        } finally {
            in.close();
        }
    }

    /// Points every clip read from `path` at the file now there, after this presentation was
    /// saved to a new file and that file renamed over `path`. The file is read again as
    /// [#read(String, Format)] reads it, and the clips are paired in slide and element order,
    /// which a save keeps, so playing and saving again work. Clips read from another file
    /// are left alone.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file that was replaced
    /// - `format`: the format it was written in
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read, or holds other clips than were written
    public void reattach(String path, Format format) throws IOException {
        reattach(path, path, format);
    }

    /// Points every clip read from `from` at the same clip in `to`, a copy of this
    /// presentation written in `format`: what a save that wrote the presentation to one file
    /// and renamed it over another does.
    ///
    /// #### Parameters
    ///
    /// - `from`: the file the clips stream from now
    /// - `to`: the file written from this presentation
    /// - `format`: the format `to` was written in
    ///
    /// #### Throws
    ///
    /// - `IOException`: when `to` cannot be read, or holds other clips than were written
    public void reattach(String from, String to, Format format) throws IOException {
        reattach(from, to, format, null);
    }

    /// Opens a password protected PowerPoint or OpenDocument file on this device without decrypting its
    /// movies and sounds: they stay encrypted in the file and only the bytes of a clip that is
    /// played or saved are decrypted, a 4096-byte segment at a time. Nothing decrypted is
    /// written to storage. Any other file is read as [#read(String, Format)] reads it.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file
    /// - `format`: its format
    /// - `password`: its password, or null for a file that has none
    ///
    /// #### Returns
    ///
    /// the presentation
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read, the password is wrong, or the file
    ///   fails its integrity check
    public static Presentation read(String path, Format format, String password) throws IOException {
        if (password != null && format == Format.PPTX
                && com.codename1.impl.office.EncryptedPackageFile.isCompoundFile(path)) {
            return PptxReader.read(com.codename1.impl.office.EncryptedPackageFile.open(path, password));
        }
        if (password != null && format == Format.ODP && isZip(path)) {
            Presentation odp = OdpReader.read(path, password);
            if (odp != null) {
                return odp;
            }
            InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(path);
            try {
                return read(in, format, password);
            } finally {
                in.close();
            }
        }
        return read(path, format);
    }

    /// Writes the presentation as an OpenDocument package encrypted entry by entry
    /// (AES-256-CBC, PBKDF2), as LibreOffice wrote before 24.2. Unlike
    /// [#write(OutputStream, Format, String)] nothing is held whole: a movie or sound left in
    /// its file is read from there and encrypted a buffer at a time, so a deck that streams
    /// its clips is saved with a password without a plain copy anywhere. Reading the file
    /// back with [#read(String, Format, String)] leaves its clips encrypted in it.
    ///
    /// #### Parameters
    ///
    /// - `out`: the destination, which is not closed
    /// - `password`: the password, not empty
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or a clip cannot be read
    public void writeEncryptedOdp(OutputStream out, String password) throws IOException {
        if (password == null || password.length() == 0) {
            throw new IllegalArgumentException("A password is required");
        }
        OdpWriter.write(this, out, password);
    }

    /// Points every clip read from `from` at the same clip in `to`, a copy of this
    /// presentation written in `format` and, when `password` is given, encrypted with it:
    /// the clips then decrypt from `to` when played, and no plain copy is needed.
    ///
    /// #### Parameters
    ///
    /// - `from`: the file the clips stream from now
    /// - `to`: the file written from this presentation
    /// - `format`: the format `to` was written in
    /// - `password`: the password `to` is protected with, or null
    ///
    /// #### Throws
    ///
    /// - `IOException`: when `to` cannot be read, or holds other clips than were written
    public void reattach(String from, String to, Format format, String password) throws IOException {
        String path = from;
        List<Picture> mine = new ArrayList<Picture>();
        streamedMedia(slides, mine);
        streamedNarration(recording, mine);
        boolean any = false;
        for (Picture p : mine) {
            any |= path.equals(p.streamFile());
        }
        if (!any) {
            return;
        }
        List<Picture> fresh = new ArrayList<Picture>();
        Presentation again = read(to, format, password);
        streamedMedia(again.slides, fresh);
        streamedNarration(again.recording, fresh);
        if (fresh.size() != mine.size()) {
            throw new IOException("The saved file " + to + " holds " + fresh.size() + " clips, not "
                    + mine.size());
        }
        for (int i = 0; i < mine.size(); i++) {
            if (path.equals(mine.get(i).streamFile())) {
                mine.get(i).restreamFrom(fresh.get(i));
            }
        }
    }

    /// Whether a movie or sound of the presentation is left in the file it was read from,
    /// so the file must stay as it is while the presentation is open.
    ///
    /// #### Returns
    ///
    /// true when a clip is streamed
    public boolean hasStreamedClips() {
        List<Picture> out = new ArrayList<Picture>();
        streamedMedia(slides, out);
        for (int i = 0; recording != null && i < recording.audioSegments(); i++) {
            Picture a = recording.audio(i);
            if (a != null && a.isStreamed()) {
                return true;
            }
        }
        return !out.isEmpty();
    }

    /// Whether the presentation carries a narration recorded over the show (Keynote's
    /// "Record Slideshow"). The native and PowerPoint formats keep it: PowerPoint plays it as
    /// recorded timings and narration sounds, and reading the file back gives the same
    /// recording. OpenDocument does not keep it.
    ///
    /// #### Returns
    ///
    /// true when there is a recording
    public boolean hasRecording() {
        return recording != null;
    }

    // the narration's streamed segments, in order, after the slides' clips
    private static void streamedNarration(Recording r, List<Picture> out) {
        for (int i = 0; r != null && i < r.audioSegments(); i++) {
            Picture a = r.audio(i);
            if (a != null && a.isStreamed()) {
                out.add(a);
            }
        }
    }

    /// Whether a clip or the recorded narration of this presentation is read from `path`, so
    /// that file must stay where it is.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file, as `FileSystemStorage` names it
    ///
    /// #### Returns
    ///
    /// true when something streams from it
    public boolean streamsFrom(String path) {
        List<Picture> all = new ArrayList<Picture>();
        streamedMedia(slides, all);
        streamedNarration(recording, all);
        for (Picture p : all) {
            if (path.equals(p.streamFile())) {
                return true;
            }
        }
        return false;
    }

    /// This presentation without its recorded narration, for a copy that must not read the
    /// narration's audio from the file it streams it from.
    ///
    /// #### Returns
    ///
    /// the copy, or this presentation when it has no recording
    public Presentation withoutRecording() {
        return recording == null ? this : withRecording(null);
    }

    private static void streamedMedia(List<Slide> slides, List<Picture> out) {
        for (Slide s : slides) {
            streamedMedia(s.elements, out);
        }
    }

    private static void streamedMedia(Iterable<SlideElement> elements, List<Picture> out) {
        for (SlideElement e : elements) {
            if (e instanceof PictureElement) {
                Picture m = ((PictureElement) e).media;
                if (m != null && m.isStreamed()) {
                    out.add(m);
                }
            } else if (e instanceof GroupElement) {
                streamedMedia(((GroupElement) e).children, out);
            }
        }
    }

    // a ZIP package, not an encrypted compound file, which only the stream reader opens
    private static boolean isZip(String path) throws IOException {
        InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(path);
        try {
            return in.read() == 'P' && in.read() == 'K';
        } finally {
            in.close();
        }
    }

    /// Reads a presentation that may be password protected: an encrypted PPTX (Agile or
    /// Standard Encryption) or ODP. A file that is not encrypted is read as
    /// [#read(InputStream, Format)] reads it, and an encrypted PPTX is read whether `format`
    /// says PPTX or PPT.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream; it is read to the end but not closed
    /// - `format`: the format, which must be readable
    /// - `password`: the password, or null when none is known
    ///
    /// #### Returns
    ///
    /// the presentation
    ///
    /// #### Throws
    ///
    /// - `com.codename1.io.EncryptedFileException`: when the file is encrypted and the
    ///   password is missing or wrong
    /// - `IOException`: when the stream fails or the file is not in that format
    public static Presentation read(InputStream in, Format format, String password) throws IOException {
        if (format != Format.PPTX && format != Format.ODP && format != Format.PPT) {
            return read(in, format);
        }
        byte[] data = PackageCrypto.readAll(in);
        if (format == Format.PPT && !PackageCrypto.isEncryptedOoxml(data)) {
            return PptReader.read(new ByteArrayInputStream(data), password);
        }
        Format f = PackageCrypto.isEncryptedOoxml(data) ? Format.PPTX : format;
        return read(new ByteArrayInputStream(PackageCrypto.unlock(data, password)), f);
    }

    /// Writes the presentation protected by a password: PPTX with ECMA-376 Agile Encryption
    /// (AES-256, SHA-512), ODP with ODF wholesome encryption (AES-256-GCM, Argon2id), as LibreOffice writes it.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream
    /// - `format`: `PPTX` or `ODP`; any writable format when `password` is null
    /// - `password`: the password, or null to write the file unprotected
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the format cannot carry a password
    public void write(OutputStream out, Format format, String password) throws IOException {
        if (password == null) {
            write(out, format);
            return;
        }
        if (format != Format.PPTX && format != Format.ODP) {
            throw PackageCrypto.unsupported(String.valueOf(format));
        }
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        write(plain, format);
        PackageCrypto.lockTo(out, plain.toByteArray(), format == Format.ODP, password);
    }

    /// The body text of an Apple Pages document, read with the same iWork archive reader as a
    /// Keynote package. `com.codename1.wordprocessing.Document` reads its `PAGES` format through
    /// this; text boxes, tables, pictures, headers and footers are not read.
    ///
    /// #### Parameters
    ///
    /// - `pages`: the `.pages` file, a zip of `Index/*.iwa` archives
    ///
    /// #### Returns
    ///
    /// the body's paragraphs
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file is not a Pages document this reads, or is encrypted
    public static List<com.codename1.wordprocessing.Block> readPagesBody(byte[] pages) throws IOException {
        return KeynoteReader.pagesBody(pages);
    }

    /// Reads a presentation from bytes, telling the format from the content: a ZIP holding
    /// `ppt/presentation.xml` is PPTX, one with an ODF presentation mimetype is ODP, one
    /// with `Index/` archives is Keynote, one holding `presentation.xml` alone is
    /// `.cn1slides`, and a compound file is PowerPoint 97-2003.
    ///
    /// #### Parameters
    ///
    /// - `data`: the file
    ///
    /// #### Returns
    ///
    /// the presentation
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the bytes are none of the formats
    public static Presentation read(byte[] data) throws IOException {
        return read(new ByteArrayInputStream(data), detect(data));
    }

    /// Tells the format of a file from its content.
    ///
    /// #### Parameters
    ///
    /// - `data`: the file
    ///
    /// #### Returns
    ///
    /// the format
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it is none of the readable formats
    public static Format detect(byte[] data) throws IOException {
        if (data == null || data.length < 8) {
            throw new IOException("Not a presentation");
        }
        if (com.codename1.impl.office.CompoundFile.hasSignature(data)) {
            return Format.PPT;
        }
        if (data[0] != 'P' || data[1] != 'K') {
            throw new IOException("Not a presentation");
        }
        // Decided by the package's entry names, not by scanning the bytes for them: the
        // scan named an eleven-megabyte PowerPoint file a Keynote package on the device.
        List<String> names = com.codename1.impl.office.ZipParts.entryNames(data);
        if (names == null) {
            throw new IOException("Not a presentation: the file is not a readable ZIP package");
        }
        boolean odp = false;
        boolean iwa = false;
        boolean nativeDeck = false;
        for (String n : names) {
            if ("ppt/presentation.xml".equals(n)) {
                return Format.PPTX;
            }
            if ("content.xml".equals(n) || "mimetype".equals(n)) {
                odp = true;
            }
            if (n.endsWith(".iwa")) {
                iwa = true;
            }
            if ("presentation.xml".equals(n)) {
                nativeDeck = true;
            }
        }
        if (odp && contains(data, "application/vnd.oasis.opendocument.presentation")) {
            return Format.ODP;
        }
        if (iwa) {
            return Format.KEY;
        }
        if (nativeDeck) {
            return Format.NATIVE;
        }
        throw new IOException("Not a presentation");
    }

    private static boolean contains(byte[] data, String s) {
        int n = s.length();
        for (int i = 0; i + n <= data.length; i++) {
            if (matchesAt(data, i, s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAt(byte[] data, int at, String s) {
        for (int j = 0; j < s.length(); j++) {
            if (data[at + j] != s.charAt(j)) {
                return false;
            }
        }
        return true;
    }

    /// Writes the presentation as PowerPoint for a save over the package it was read from: each
    /// unedited element is marked, so `PackagePassthrough.carry` can put back its markup as read.
    /// The output is only a step of that save, never a file: pass it straight to the carry,
    /// which removes every mark whether or not it uses it.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails
    public void writeForCarry(OutputStream out) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("A stream is required");
        }
        PptxWriter.write(this, out, true);
    }

    /// Writes the presentation.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// - `format`: the format, which must be writable
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the format cannot be written
    public void write(OutputStream out, Format format) throws IOException {
        if (out == null || format == null) {
            throw new IllegalArgumentException("A stream and a format are required");
        }
        switch (format) {
            case NATIVE:
                NativeSlidesFormat.write(this, out);
                break;
            case PPTX:
                PptxWriter.write(this, out, false);
                break;
            case ODP:
                OdpWriter.write(this, out);
                break;
            case PDF:
                SlidePdfExport.write(this, out);
                break;
            default:
                throw new IOException(format + " cannot be written");
        }
        out.flush();
    }

    /// The presentation as the bytes of a file.
    ///
    /// #### Parameters
    ///
    /// - `format`: a writable format
    ///
    /// #### Returns
    ///
    /// the bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the format cannot be written
    public byte[] toBytes(Format format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, format);
        return out.toByteArray();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Presentation)) {
            return false;
        }
        Presentation p = (Presentation) o;
        return Float.floatToIntBits(width) == Float.floatToIntBits(p.width) && Float.floatToIntBits(height) == Float.floatToIntBits(p.height) && slides.equals(p.slides)
                && theme.equals(p.theme) && (title == null ? p.title == null
                : title.equals(p.title)) && sameRecording(recording, p.recording)
                && layouts.equals(p.layouts)
                && (master == null ? p.master == null : master.equals(p.master));
    }

    // a recording made or cleared is a change, so the model takes it as an edit; two reads
    // of one recording are the same
    private static boolean sameRecording(Recording a, Recording b) {
        if (a == b) { //NOPMD CompareObjectsWithEquals - the same recording, or both none
            return true;
        }
        return a != null && b != null && a.duration == b.duration && a.steps() == b.steps()
                && a.audioSegments() == b.audioSegments();
    }

    @Override
    public int hashCode() {
        return slides.hashCode() * 31 + Float.floatToIntBits(width);
    }
}
