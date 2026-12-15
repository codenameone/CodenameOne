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

import com.codename1.junit.UITestBase;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Builds Keynote packages by hand -- protobuf, literal-only Snappy, IWA chunks, zip -- since
/// no real fixture may be shipped.
class KeynoteReaderTest extends UITestBase {

    /// A minimal protobuf writer.
    static final class Pb {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        static void varint(ByteArrayOutputStream o, long v) {
            while ((v & ~0x7fL) != 0) {
                o.write((int) (v & 0x7f) | 0x80);
                v >>>= 7;
            }
            o.write((int) v);
        }

        Pb v(int field, long value) {
            varint(out, field << 3);
            varint(out, value);
            return this;
        }

        Pb b(int field, byte[] value) {
            varint(out, field << 3 | 2);
            varint(out, value.length);
            out.write(value, 0, value.length);
            return this;
        }

        Pb s(int field, String value) {
            try {
                return b(field, value.getBytes("UTF-8"));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        Pb m(int field, Pb value) {
            return b(field, value.bytes());
        }

        Pb f(int field, float value) {
            varint(out, field << 3 | 5);
            int bits = Float.floatToIntBits(value);
            for (int i = 0; i < 4; i++) {
                out.write(bits >>> (8 * i) & 0xff);
            }
            return this;
        }

        Pb d(int field, double value) {
            varint(out, field << 3 | 1);
            long bits = Double.doubleToLongBits(value);
            for (int i = 0; i < 8; i++) {
                out.write((int) (bits >>> (8 * i)) & 0xff);
            }
            return this;
        }

        Pb ref(int field, long id) {
            return m(field, new Pb().v(1, id));
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    static Pb pair(float a, float b) {
        return new Pb().f(1, a).f(2, b);
    }

    static Pb drawable(float x, float y, float w, float h) {
        return new Pb().m(1, new Pb().m(1, pair(x, y)).m(2, pair(w, h)));
    }

    static Pb color(float r, float g, float b) {
        return new Pb().v(1, 1).f(3, r).f(4, g).f(5, b).f(6, 1);
    }

    /// Objects of one archive file, in order: id, type, payload.
    static final class Archive {
        final List<Object[]> objects = new ArrayList<Object[]>();

        Archive add(long id, int type, Pb payload) {
            objects.add(new Object[] {Long.valueOf(id), Integer.valueOf(type),
                payload.bytes()});
            return this;
        }

        byte[] raw() {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            for (Object[] obj : objects) {
                byte[] p = (byte[]) obj[2];
                byte[] info = new Pb().v(1, (Long) obj[0])
                        .m(2, new Pb().v(1, (Integer) obj[1]).v(3, p.length)).bytes();
                Pb.varint(o, info.length);
                o.write(info, 0, info.length);
                o.write(p, 0, p.length);
            }
            return o.toByteArray();
        }
    }

    /// Valid Snappy using only literals, in IWA chunk framing.
    static byte[] iwa(byte[] raw) {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        Pb.varint(s, raw.length);
        int pos = 0;
        while (pos < raw.length) {
            int n = Math.min(60, raw.length - pos);
            s.write((n - 1) << 2);
            s.write(raw, pos, n);
            pos += n;
        }
        byte[] block = s.toByteArray();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0);
        o.write(block.length & 0xff);
        o.write(block.length >> 8 & 0xff);
        o.write(block.length >> 16 & 0xff);
        o.write(block, 0, block.length);
        return o.toByteArray();
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }

    static Presentation read(byte[] data) throws IOException {
        return Presentation.read(new ByteArrayInputStream(data), Presentation.Format.KEY);
    }

    static final byte[] IMAGE = new byte[] {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
    static final byte[] THUMB = new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 9};

    /// Document 1 -> show 2 -> root node 10 with children 11 and 12 (hidden).
    static Archive deck(int secondSlideType) {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        // KN.ShowArchive: 3 the slide tree, whose field 2 lists the slide nodes; 4 the size
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11).ref(2, 12)).m(4, pair(1920, 1080)));
        a.add(10, 4, new Pb().ref(1, 11).ref(1, 12));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(12, 4, new Pb().ref(2, 22).v(4, 1));
        // field 7 lists every drawable that shows, the visible title placeholder included
        a.add(21, 5, new Pb().ref(5, 31).ref(7, 31).ref(7, 32).ref(7, 33).ref(27, 40));
        a.add(31, 7, new Pb().m(1, new Pb().m(1, new Pb().m(1, drawable(10, 20, 300, 50)))
                .ref(2, 51)));
        a.add(51, 2001, new Pb().s(3, "Hello Keynote").m(8,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 61))));
        a.add(61, 2021, new Pb().m(11, new Pb().v(1, 1).f(3, 40).m(7, color(1, 0, 0))));
        a.add(32, 3004, new Pb().m(1, drawable(100, 200, 50, 60)).ref(2, 71)
                .m(3, new Pb().m(2, new Pb().v(1, 0).f(2, 0))));
        a.add(71, 3016, new Pb().m(11, new Pb().m(1, new Pb().m(1, color(0, 0, 1)))
                .m(2, new Pb().m(1, color(0, 1, 0)).f(2, 2))));
        a.add(33, 3005, new Pb().m(1, drawable(400, 300, 80, 40)).ref(11, 900));
        a.add(40, 15, new Pb().ref(1, 52));
        a.add(52, 2001, new Pb().s(3, "Speaker notes"));
        a.add(22, secondSlideType, new Pb().ref(7, 34));
        a.add(34, 2011, new Pb().m(1, new Pb().m(1, drawable(0, 0, 100, 100))).ref(2, 53));
        a.add(53, 2001, new Pb().s(3, "Second"));
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 900).s(3, "pic.png")));
        return a;
    }

    static byte[] pack(Archive a, boolean thumbs) throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", iwa(a.raw()));
        e.put("Data/pic.png", IMAGE);
        if (thumbs) {
            e.put("Data/st-0001.jpg", THUMB);
            e.put("Data/st-0002.jpg", THUMB);
        }
        e.put("preview.jpg", THUMB);
        return zip(e);
    }

    @Test
    void readsShapesTextImagesAndNotes() throws IOException {
        Presentation p = read(pack(deck(5), false));
        assertEquals(1920f, p.width);
        assertEquals(1080f, p.height);
        assertEquals(2, p.getSlides().size());
        Slide s1 = p.getSlides().get(0);
        assertFalse(s1.hidden);
        assertEquals(3, s1.elements.size());

        ShapeElement title = (ShapeElement) s1.elements.get(0);
        assertEquals(ShapeElement.TITLE, title.placeholder);
        assertEquals(10f, title.x);
        assertEquals(300f, title.width);
        Paragraph para = (Paragraph) title.text.blocks.get(0);
        assertEquals("Hello Keynote", para.text.plainText());
        TextStyle ts = para.text.styleAt(0);
        assertTrue(ts.bold);
        assertEquals(40f, ts.size);
        assertEquals(0xff0000, ts.color);

        ShapeElement box = (ShapeElement) s1.elements.get(1);
        assertEquals("rect", box.geometry);
        assertEquals(0x0000ff, box.fill.color);
        assertEquals(0x00ff00, box.line.color);
        assertEquals(2f, box.line.width);

        PictureElement pic = (PictureElement) s1.elements.get(2);
        assertEquals(400f, pic.x);
        assertEquals(IMAGE.length, pic.picture.data().length);

        assertNotNull(s1.notes);
        assertEquals("Speaker notes", ((Paragraph) s1.notes.get(0)).text.plainText());

        Slide s2 = p.getSlides().get(1);
        assertTrue(s2.hidden);
        assertEquals("Second", s2.plainText().trim());
    }

    @Test
    void unknownSlideFallsBackToThumbnailWithWarning() throws IOException {
        Presentation p = read(pack(deck(9999), true));
        Slide s2 = p.getSlides().get(1);
        assertEquals(1, s2.elements.size());
        assertTrue(s2.elements.get(0) instanceof PictureElement);
        assertTrue(s2.hidden);
        assertFalse(p.getWarnings().isEmpty());
    }

    @Test
    void noShowFallsBackToPreview() throws IOException {
        Archive a = new Archive().add(5, 9999, new Pb().v(1, 1));
        Presentation p = read(pack(a, false));
        assertEquals(1, p.getSlides().size());
        assertTrue(p.getSlides().get(0).elements.get(0) instanceof PictureElement);
        assertFalse(p.getWarnings().isEmpty());
    }

    @Test
    void cyclesAndDeepNestingTerminate() throws IOException {
        Archive a = deck(5);
        a.add(11, 4, new Pb().ref(2, 21).ref(1, 12).ref(1, 11));
        Presentation p = read(pack(a, false));
        assertEquals(2, p.getSlides().size());

        Archive d = new Archive();
        d.add(1, 1, new Pb().ref(2, 2));
        d.add(2, 2, new Pb().m(3, new Pb().ref(2, 1000)));
        for (int i = 0; i < 500; i++) {
            d.add(1000 + i, 4, new Pb().ref(1, 1001 + i).ref(2, 21));
        }
        d.add(21, 5, new Pb().ref(7, 53));
        d.add(53, 3004, new Pb().m(1, drawable(0, 0, 10, 10)));
        Presentation q = read(pack(d, false));
        assertTrue(q.getSlides().size() < 100);
        assertFalse(q.getWarnings().isEmpty());
    }

    @Test
    void hostileArchivesThrow() throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        byte[] good = iwa(deck(5).raw());
        byte[] cut = new byte[good.length / 2];
        System.arraycopy(good, 0, cut, 0, cut.length);
        e.put("Index/Document.iwa", cut);
        final byte[] truncated = zip(e);
        assertThrows(IOException.class, () -> read(truncated));

        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] info = new Pb().v(1, 1).m(2, new Pb().v(1, 1).v(3, 1L << 40)).bytes();
        Pb.varint(o, info.length);
        o.write(info, 0, info.length);
        e.put("Index/Document.iwa", iwa(o.toByteArray()));
        final byte[] giant = zip(e);
        assertThrows(IOException.class, () -> read(giant));

        ByteArrayOutputStream h = new ByteArrayOutputStream();
        Pb.varint(h, 1L << 40);
        e.put("Index/Document.iwa", iwa(h.toByteArray()));
        final byte[] giantHeader = zip(e);
        assertThrows(IOException.class, () -> read(giantHeader));
    }

    @Test
    void encryptedPackagesAreRefused() throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", iwa(deck(5).raw()));
        e.put(".iwph", new byte[] {1});
        final byte[] enc = zip(e);
        IOException x = assertThrows(IOException.class, () -> read(enc));
        assertTrue(x.getMessage().contains("encrypted"));
    }

    /// A deck of one slide (id 21) with the given payload, plus pic.png as data 900.
    static Archive oneSlide(Pb slide) {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11)).m(4, pair(1920, 1080)));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(21, 5, slide);
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 900).s(3, "pic.png")));
        return a;
    }

    static Pb placeholder(float y, long storage) {
        return new Pb().m(1, new Pb().m(1, new Pb().m(1, drawable(10, y, 300, 50)))
                .ref(2, storage));
    }

    @Test
    void drawablesFollowFieldSevenAndHiddenPlaceholdersAreSkipped() throws IOException {
        // title 31 and body 35 are the slide's placeholders, but only the title is listed in
        // field 7, after the full-bleed picture 33: the body is hidden, the title on top
        Archive a = oneSlide(new Pb().ref(5, 31).ref(6, 35).ref(7, 33).ref(7, 31));
        a.add(31, 7, placeholder(20, 51));
        a.add(35, 7, placeholder(200, 52));
        a.add(51, 2001, new Pb().s(3, "Title"));
        a.add(52, 2001, new Pb().s(3, "Body"));
        a.add(33, 3005, new Pb().m(1, drawable(0, 0, 1920, 1080)).ref(11, 900));
        Slide s = read(pack(a, false)).getSlides().get(0);
        assertEquals(2, s.elements.size());
        assertTrue(s.elements.get(0) instanceof PictureElement);
        ShapeElement title = (ShapeElement) s.elements.get(1);
        assertEquals(ShapeElement.TITLE, title.placeholder);
        assertEquals("Title", title.text.plainText().trim());
    }

    @Test
    void masterArtworkAndBackgroundAreInherited() throws IOException {
        // the slide sets no style; its master (90) has a dark background, a decoration (92)
        // and a placeholder (93) that the slide does not show
        Archive a = oneSlide(new Pb().ref(7, 32).ref(17, 90));
        a.add(32, 3004, new Pb().m(1, drawable(100, 200, 50, 60)));
        a.add(90, 5, new Pb().ref(1, 91).ref(5, 93).ref(7, 92).ref(7, 93));
        a.add(91, 9, new Pb().m(11, new Pb().m(1, new Pb().m(1, color(0.2f, 0.2f, 0.2f)))));
        a.add(92, 3004, new Pb().m(1, drawable(0, 900, 1920, 180)));
        a.add(93, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "Master title"));
        Slide s = read(pack(a, false)).getSlides().get(0);
        assertEquals(0x333333, s.background.color);
        assertEquals(2, s.elements.size());
        assertEquals(900f, s.elements.get(0).y);
        assertEquals(200f, s.elements.get(1).y);
    }

    /// A master's text box tagged as a text placeholder (field 28 of the slide archive, a tag
    /// name and the box) is a template like the title placeholder: the slide made from it
    /// lists its own copy at the same frame. Painting the master's as artwork as well put its
    /// sample text ("Slide Title") under every slide's own title.
    // a plain text box (TSWP.ShapeInfoArchive) at the title's frame
    private static Pb textBox(long storage) {
        return new Pb().m(1, new Pb().m(1, drawable(10, 20, 300, 50))).ref(2, storage);
    }

    @Test
    void taggedMasterTextPlaceholdersAreNotArtwork() throws IOException {
        Archive a = oneSlide(new Pb().ref(7, 34).ref(17, 90)
                .m(28, new Pb().s(1, "Title").ref(2, 34)));
        a.add(34, 2011, textBox(52));
        a.add(52, 2001, new Pb().s(3, "Agenda"));
        a.add(90, 5, new Pb().ref(7, 92).ref(7, 94)
                .m(28, new Pb().s(1, "Title").ref(2, 94)));
        a.add(92, 3004, new Pb().m(1, drawable(0, 900, 1920, 180)));
        a.add(94, 2011, textBox(51));
        a.add(51, 2001, new Pb().s(3, "Slide Title"));
        Presentation p = read(pack(a, false));
        Slide s = p.getSlides().get(0);
        StringBuilder texts = new StringBuilder();
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ((ShapeElement) e).text != null) {
                texts.append('[').append(((ShapeElement) e).text.plainText().trim()).append(']');
            }
        }
        assertEquals("[Agenda]", texts.toString(), "only the slide's own copy of the tagged box");
        assertEquals(2, s.elements.size(), "the master's band and the slide's text box");
        assertEquals(900f, s.elements.get(0).y);
    }

    /// A Keynote master slide becomes the deck's layout: slides on it name it, hold its
    /// artwork as the layout's (so they draw as before), and follow an edit to it.
    @Test
    void masterSlidesBecomeLayouts() throws IOException {
        Presentation p = read(pack(masterFixture(), false));
        masterSlidesBecomeLayouts(p);
    }

    // two slides on one master slide: a background, a band of artwork and a title placeholder;
    // the first slide also has a shape of its own
    private static Archive masterFixture() {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11).ref(2, 12)).m(4, pair(1920, 1080)));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(12, 4, new Pb().ref(2, 22));
        a.add(21, 5, new Pb().ref(7, 32).ref(17, 90));
        a.add(22, 5, new Pb().ref(17, 90));
        a.add(32, 3004, new Pb().m(1, drawable(100, 200, 50, 60)));
        a.add(90, 5, new Pb().ref(1, 91).ref(5, 93).ref(7, 92).ref(7, 93));
        a.add(91, 9, new Pb().m(11, new Pb().m(1, new Pb().m(1, color(0.2f, 0.2f, 0.2f)))));
        a.add(92, 3004, new Pb().m(1, drawable(0, 900, 1920, 180)));
        a.add(93, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "Master title"));
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 900).s(3, "pic.png")));
        return a;
    }

    private static void masterSlidesBecomeLayouts(Presentation p) {
        assertEquals(1, p.getLayouts().size());
        Slide l = p.getLayouts().get(0);
        assertEquals(0x333333, l.background.color & 0xffffff);
        assertEquals(2, l.elements.size());
        assertEquals(900f, l.elements.get(0).y);
        assertTrue(l.elements.get(0).id.startsWith(SlideLayouts.ART));
        assertEquals(ShapeElement.TITLE, SlideLayouts.roleOf(l.elements.get(1)));
        Slide s = p.getSlides().get(0);
        assertEquals(l.layout, s.layout);
        assertEquals(l.layout, p.getSlides().get(1).layout);
        // drawn as before: the artwork under the slide's own shape, the same frames
        assertEquals(2, s.elements.size());
        assertEquals(900f, s.elements.get(0).y);
        assertTrue(s.elements.get(0).id.startsWith(SlideLayouts.ART));
        assertEquals(200f, s.elements.get(1).y);
        assertEquals(0x333333, s.background.color & 0xffffff);
        // an edit to the layout's artwork reaches the slides on it
        List<SlideElement> moved = new ArrayList<SlideElement>(l.elements);
        moved.set(0, moved.get(0).withBounds(0, 800, 1920, 180));
        Presentation q = p.withLayoutChanged(0, l.withElements(moved));
        assertEquals(800f, q.getSlides().get(0).elements.get(0).y);
        assertEquals(800f, q.getSlides().get(1).elements.get(0).y);
    }

    /// Reading masters as layouts changes how a slide is held, not how it looks: each slide
    /// renders pixel for pixel as the same slide does with its master's artwork painted in as
    /// plain shapes and no layout behind it, which is how the reader held it before.
    @Test
    void masterSlidesAsLayoutsRenderAsBefore() throws IOException {
        Presentation p = read(pack(masterFixture(), false));
        // the fixture's shapes carry no style; give the master's band a fill (through the
        // layout, which the slides follow) so there is something to compare
        Slide l = p.getLayouts().get(0);
        List<SlideElement> painted = new ArrayList<SlideElement>(l.elements);
        assertTrue(painted.get(0) instanceof ShapeElement);
        painted.set(0, ((ShapeElement) painted.get(0)).withFill(Fill.solid(0xffff8800)));
        p = p.withLayoutChanged(0, l.withElements(painted));
        List<Slide> flat = new ArrayList<Slide>();
        for (Slide s : p.getSlides()) {
            List<SlideElement> els = new ArrayList<SlideElement>();
            int n = 0;
            for (SlideElement e : s.elements) {
                // the artwork as an ordinary shape of the slide's own
                els.add(e.id.startsWith(SlideLayouts.ART) ? e.withId("flat" + n++) : e);
            }
            flat.add(s.withElements(els).withLayout(null));
        }
        Presentation before = p.withSlides(flat).withLayouts(null);
        SlideRenderer r = new SlideRenderer();
        for (int i = 0; i < p.getSlides().size(); i++) {
            int[] now = r.toImage(p, p.getSlides().get(i), 480).getRGB();
            int[] was = r.toImage(before, before.getSlides().get(i), 480).getRGB();
            assertEquals(was.length, now.length);
            int differ = 0;
            for (int k = 0; k < now.length; k++) {
                if (now[k] != was[k]) {
                    differ++;
                }
            }
            assertEquals(0, differ, "slide " + i + " pixels that differ");
            // something besides the background is drawn, so the comparison is not of two blanks
            boolean drawn = false;
            for (int k = 1; k < now.length && !drawn; k++) {
                drawn = now[k] != now[0];
            }
            assertTrue(drawn, "slide " + i + " draws more than its background");
        }
    }

    @Test
    void emptyStrokePatternMeansNoOutline() throws IOException {
        Archive a = oneSlide(new Pb().ref(7, 32));
        a.add(32, 3004, new Pb().m(1, drawable(100, 200, 50, 60)).ref(2, 71));
        a.add(71, 3016, new Pb().m(11, new Pb().m(2, new Pb().m(1, color(0, 0, 0)).f(2, 2)
                .m(6, new Pb().v(1, 2)))));
        ShapeElement box = (ShapeElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        assertTrue(box.line == null || box.line.width == 0);
    }

    @Test
    void imageMaskCropsToTheVisibleBox() throws IOException {
        // a 2000x1000 image at (-100, 0) masked to its (100, 0, 1000, 500) part
        Archive a = oneSlide(new Pb().ref(7, 33));
        a.add(33, 3005, new Pb().m(1, drawable(-100, 0, 2000, 1000)).ref(5, 95)
                .ref(11, 900));
        a.add(95, 3006, new Pb().m(1, drawable(100, 0, 1000, 500)));
        PictureElement pic = (PictureElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        assertEquals(0f, pic.x);
        assertEquals(1000f, pic.width);
        assertEquals(500f, pic.height);
        assertEquals(0.05f, pic.cropLeft, 0.0001f);
        assertEquals(0.45f, pic.cropRight, 0.0001f);
        assertEquals(0.5f, pic.cropBottom, 0.0001f);
    }

    @Test
    void imageStyleOpacityIsInheritedAndApplied() throws IOException {
        // the image's style (field 3) sets none; its parent media style says 0.27
        Archive a = oneSlide(new Pb().ref(7, 33));
        a.add(33, 3005, new Pb().m(1, drawable(0, 0, 960, 540)).ref(3, 72).ref(11, 900));
        a.add(72, 3016, new Pb().m(1, new Pb().ref(3, 73)).m(11, new Pb()));
        a.add(73, 3016, new Pb().m(11, new Pb().f(2, 0.27f)));
        SlideElement pic = read(pack(a, false)).getSlides().get(0).elements.get(0);
        assertTrue(pic instanceof PictureElement);
        assertEquals(0.27f, pic.getOpacity(), 0.0001f);
    }

    @Test
    void paragraphStylesGiveAlignmentAndTheTextsStartingStyle() throws IOException {
        // the title's paragraph style 81 centres and inherits Produkt 120pt white from 82;
        // its character run only turns bold on
        Archive a = oneSlide(new Pb().ref(5, 31).ref(7, 31));
        a.add(31, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "Centred").m(5,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 81))).m(8,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 61))));
        a.add(81, 2022, new Pb().m(1, new Pb().s(1, "Title").ref(3, 82))
                .m(12, new Pb().v(1, 2)));
        a.add(82, 2022, new Pb().m(11, new Pb().f(3, 120).s(5, "Produkt")
                .m(7, color(1, 1, 1))).m(12, new Pb().v(1, 4)));
        a.add(61, 2021, new Pb().m(11, new Pb().v(1, 1)));
        ShapeElement title = (ShapeElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        com.codename1.wordprocessing.Paragraph para =
                (com.codename1.wordprocessing.Paragraph) title.text.blocks.get(0);
        assertEquals(com.codename1.wordprocessing.Paragraph.CENTER, para.align);
        com.codename1.wordprocessing.TextStyle ts = para.text.runStyle(0);
        assertEquals(120f, ts.size);
        assertEquals("Produkt", ts.font);
        assertEquals(0xffffff, ts.color & 0xffffff);
        assertTrue(ts.bold);
    }

    @Test
    void paragraphsKeepKeynoteSpacingNotAWordProcessorsDefault() throws IOException {
        // style 81 says nothing of spacing: single lines and no space after, never the 1.15
        // lines and 8pt after a new word processing paragraph starts with; style 83 asks for
        // 0.9 relative lines, 6pt before and 4pt after
        Archive a = oneSlide(new Pb().ref(5, 31).ref(7, 31));
        a.add(31, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "One\nTwo").m(5,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 81)).m(1, new Pb().v(1, 4).ref(2, 83))));
        a.add(81, 2022, new Pb().m(12, new Pb().v(1, 0)));
        a.add(83, 2022, new Pb().m(12, new Pb().m(8, new Pb().v(1, 0).f(2, 0.9f))
                .f(15, 6).f(14, 4)));
        ShapeElement box = (ShapeElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        com.codename1.wordprocessing.Paragraph one =
                (com.codename1.wordprocessing.Paragraph) box.text.blocks.get(0);
        com.codename1.wordprocessing.Paragraph two =
                (com.codename1.wordprocessing.Paragraph) box.text.blocks.get(1);
        assertEquals(1f, one.lineSpacing, 0.0001f);
        assertEquals(0f, one.after, 0.0001f);
        assertEquals(0.9f, two.lineSpacing, 0.0001f);
        assertEquals(6f, two.before, 0.0001f);
        assertEquals(4f, two.after, 0.0001f);
    }

    /// Keynote's line break (Shift-Return) is U+2028 inside a paragraph. It was kept as is,
    /// which the layout reads as a space: "Where We Stand" in a real deck lost its blank
    /// line, came out a line short, and its middle-anchored box centred the list Keynote
    /// shows from the top. It is a '\\n' in the run, a line break, as a PPTX a:br is.
    @Test
    void lineSeparatorIsALineBreak() throws IOException {
        Archive a = oneSlide(new Pb().ref(5, 31).ref(7, 31));
        a.add(31, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "One\u2028\nTwo"));
        ShapeElement box = (ShapeElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        assertEquals(2, box.text.blocks.size());
        assertEquals("One\n\nTwo", box.plainText());
    }

    /// Keynote writes a paragraph style's line spacing in field 13 of its properties (field 8
    /// there is a flag, a varint). Reading only field 8 set every bullet list a deck spaced at
    /// 2 lines at single spacing, half as tall as Keynote draws it.
    @Test
    void lineSpacingIsReadFromFieldThirteen() throws IOException {
        Archive a = oneSlide(new Pb().ref(5, 31).ref(7, 31));
        a.add(31, 7, placeholder(20, 51));
        a.add(51, 2001, new Pb().s(3, "One").m(5, new Pb().m(1, new Pb().v(1, 0).ref(2, 81))));
        a.add(81, 2022, new Pb().m(12, new Pb().v(1, 0).v(8, 1).m(13, new Pb().f(2, 2f))));
        ShapeElement box = (ShapeElement) read(pack(a, false)).getSlides().get(0)
                .elements.get(0);
        assertEquals(2f, ((com.codename1.wordprocessing.Paragraph) box.text.blocks.get(0)).lineSpacing,
                0.0001f);
    }

    @Test
    void textBoxStyleGivesTheVerticalAnchorThroughItsParent() throws IOException {
        // placeholder 31's shape style 90 sets nothing; its parent 91 says bottom (2), and
        // text box 32's style 92 says middle (1)
        Archive a = oneSlide(new Pb().ref(5, 31).ref(7, 31).ref(7, 32));
        a.add(31, 7, new Pb().m(1, new Pb().m(1, new Pb().m(1, drawable(10, 20, 300, 50))
                .ref(2, 90)).ref(2, 51)));
        a.add(51, 2001, new Pb().s(3, "Bottom"));
        a.add(90, 2025, new Pb().m(1, new Pb().m(1, new Pb().ref(3, 91))).m(11, new Pb()));
        a.add(91, 2025, new Pb().m(11, new Pb().v(2, 2)));
        a.add(32, 2011, new Pb().m(1, new Pb().m(1, drawable(0, 100, 100, 100)).ref(2, 92))
                .ref(2, 52));
        a.add(52, 2001, new Pb().s(3, "Middle"));
        a.add(92, 2025, new Pb().m(11, new Pb().v(2, 1)));
        List<SlideElement> els = read(pack(a, false)).getSlides().get(0).elements;
        assertEquals(TextFrame.BOTTOM, ((ShapeElement) els.get(0)).text.anchor);
        assertEquals(TextFrame.MIDDLE, ((ShapeElement) els.get(1)).text.anchor);
    }

    @Test
    void textBoxStyleGivesItsColumnsThroughItsParent() throws IOException {
        // text box 32's style 92 sets nothing but its parent 93, whose ColumnsArchive (field 4
        // of the properties) asks for two equal columns with a gap of 5% of the text's width
        Archive a = oneSlide(new Pb().ref(7, 32));
        a.add(32, 2011, new Pb().m(1, new Pb().m(1, drawable(0, 100, 400, 100)).ref(2, 92))
                .ref(2, 52));
        a.add(52, 2001, new Pb().s(3, "One\nTwo\nThree\nFour"));
        a.add(92, 2025, new Pb().m(1, new Pb().m(1, new Pb().ref(3, 93))).m(11, new Pb()));
        a.add(93, 2025, new Pb().m(11, new Pb().m(4, new Pb().m(1,
                new Pb().v(1, 2).f(2, 0.05f)))));
        TextFrame t = ((ShapeElement) read(pack(a, false)).getSlides().get(0).elements.get(0))
                .text;
        assertEquals(2, t.columns);
        assertEquals(0.05f * (400 - t.left - t.right), t.columnGap, 0.01f);
    }

    @Test
    void shrinkTextToFitComesThroughTheParentStyle() throws IOException {
        // the Debugging deck's two-column Agenda: Keynote shrinks the body placeholder's text
        // (field 1 of the properties, set on the parent style) so its fifth item stays in the
        // first column; read without it the text set at full size and wrapped
        Archive a = oneSlide(new Pb().ref(7, 32).ref(7, 33));
        a.add(32, 2011, new Pb().m(1, new Pb().m(1, drawable(0, 100, 400, 100)).ref(2, 92))
                .ref(2, 52));
        a.add(33, 2011, new Pb().m(1, new Pb().m(1, drawable(0, 300, 400, 100)).ref(2, 94))
                .ref(2, 53));
        a.add(52, 2001, new Pb().s(3, "One\nTwo"));
        a.add(53, 2001, new Pb().s(3, "Three"));
        a.add(92, 2025, new Pb().m(1, new Pb().m(1, new Pb().ref(3, 93))).m(11, new Pb()));
        a.add(93, 2025, new Pb().m(11, new Pb().v(1, 1)));
        a.add(94, 2025, new Pb().m(11, new Pb().v(1, 0)));
        List<SlideElement> els = read(pack(a, false)).getSlides().get(0).elements;
        assertEquals(TextFrame.FIT_SHRINK, ((ShapeElement) els.get(0)).text.autofit);
        assertEquals(TextFrame.FIT_NONE, ((ShapeElement) els.get(1)).text.autofit);
    }
}
