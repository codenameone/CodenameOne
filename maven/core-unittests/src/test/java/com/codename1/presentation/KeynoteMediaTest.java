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
import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.codename1.presentation.KeynoteReaderTest.IMAGE;
import static com.codename1.presentation.KeynoteReaderTest.drawable;
import static com.codename1.presentation.KeynoteReaderTest.iwa;
import static com.codename1.presentation.KeynoteReaderTest.read;
import static com.codename1.presentation.KeynoteReaderTest.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Movies and sounds in Keynote packages, built by hand since no real deck may be shipped.
class KeynoteMediaTest extends UITestBase {
    static final byte[] MOVIE = new byte[] {0, 0, 0, 20, 'f', 't', 'y', 'p', 'q', 't', ' ', ' ', 1, 2};
    static final byte[] SONG = new byte[] {'I', 'D', '3', 3, 0, 0, 7};

    /// One slide (21) listing `drawables`, with data 900 pic.png, 901 clip.mov, 902 song.mp3.
    static Archive deck(long... drawables) {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11)).m(4, KeynoteReaderTest.pair(1920, 1080)));
        a.add(11, 4, new Pb().ref(2, 21));
        Pb slide = new Pb();
        for (long d : drawables) {
            slide.ref(7, d);
        }
        a.add(21, 5, slide);
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 900).s(3, "pic.png"))
                .m(3, new Pb().v(1, 901).s(3, "clip.mov")).m(3, new Pb().v(1, 902).s(3, "song.mp3")));
        return a;
    }

    static Map<String, byte[]> data() {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Data/pic.png", IMAGE);
        e.put("Data/clip.mov", MOVIE);
        e.put("Data/song.mp3", SONG);
        return e;
    }

    static byte[] pack(Archive a) throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", iwa(a.raw()));
        e.putAll(data());
        return zip(e);
    }

    // TSD.MovieArchive: 1 drawable, 3/4 trim, 14 movie data, 15 poster, 24 repeat
    static Pb movie(float x, float y, long data, long poster) {
        Pb m = new Pb().m(1, drawable(x, y, 320, 180)).ref(14, data);
        return poster < 0 ? m : m.ref(15, poster);
    }

    static PictureElement onlyClip(Presentation p) {
        PictureElement found = null;
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof PictureElement && ((PictureElement) e).isMedia()) {
                found = (PictureElement) e;
            }
        }
        assertNotNull(found, "the clip was dropped");
        return found;
    }

    @Test
    void movieKeepsItsPosterTrimAndLoop() throws IOException {
        Archive a = deck(33);
        a.add(33, 3007, movie(40, 50, 901, 900).f(3, 2.5f).f(4, 7f).v(24, 1));
        PictureElement clip = onlyClip(read(pack(a)));
        assertEquals("video/quicktime", clip.media.mimeType);
        assertEquals(MOVIE.length, clip.media.dataLength());
        assertEquals(IMAGE.length, clip.picture.dataLength());
        assertEquals(40, clip.x, 0.01);
        assertEquals(320, clip.width, 0.01);
        assertEquals(2.5f, clip.getMediaStart(), 0.001);
        assertEquals(7f, clip.getMediaEnd(), 0.001);
        assertTrue(clip.isMediaLoop());
    }

    @Test
    void soundWithoutPosterShowsAPlaceholder() throws IOException {
        Archive a = deck(33);
        a.add(33, 3007, movie(0, 0, 902, -1).v(9, 1));
        PictureElement clip = onlyClip(read(pack(a)));
        assertEquals("audio/mpeg", clip.media.mimeType);
        assertEquals("image/png", clip.picture.mimeType);
        assertFalse(clip.isMediaLoop());
        assertEquals(0, clip.getMediaEnd(), 0.001);
    }

    @Test
    void movieInAGroupIsPlacedByTheGroup() throws IOException {
        Archive a = deck(30);
        // TSD.GroupArchive: 1 drawable, 2 children whose positions are relative to the group
        a.add(30, 3008, new Pb().m(1, drawable(100, 50, 500, 400)).ref(2, 33).ref(2, 34));
        a.add(33, 3007, movie(10, 20, 901, 900));
        a.add(34, 3005, new Pb().m(1, drawable(0, 0, 80, 40)).ref(11, 900));
        SlideElement g = read(pack(a)).getSlides().get(0).elements.get(0);
        assertTrue(g instanceof GroupElement);
        SlideElement m = ((GroupElement) g).children.get(0);
        assertTrue(m instanceof PictureElement && ((PictureElement) m).isMedia());
        assertEquals(110, m.x, 0.01);
        assertEquals(70, m.y, 0.01);
    }

    @Test
    void movieOnAMasterPlaysOnItsSlides() throws IOException {
        Archive a = deck();
        a.objects.clear();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11)).m(4, KeynoteReaderTest.pair(1920, 1080)));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(21, 5, new Pb().ref(17, 25).ref(7, 34));
        a.add(25, 5, new Pb().ref(7, 33));
        a.add(33, 3007, movie(5, 5, 901, 900));
        a.add(34, 3005, new Pb().m(1, drawable(0, 0, 80, 40)).ref(11, 900));
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 900).s(3, "pic.png"))
                .m(3, new Pb().v(1, 901).s(3, "clip.mov")));
        assertEquals("video/quicktime", onlyClip(read(pack(a))).media.mimeType);
    }

    @Test
    void packageSavedAsADirectoryKeepsItsArchivesInIndexZip() throws IOException {
        Archive a = deck(33);
        a.add(33, 3007, movie(0, 0, 901, 900));
        Map<String, byte[]> index = new LinkedHashMap<String, byte[]>();
        index.put("Index/Document.iwa", iwa(a.raw()));
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index.zip", zip(index));
        e.putAll(data());
        assertEquals(MOVIE.length, onlyClip(read(zip(e))).media.dataLength());
    }

    @Test
    void keynote09MovieAndPictureAreRead() throws IOException {
        String xml = "<?xml version=\"1.0\"?><key:presentation xmlns:key=\"k\" xmlns:sf=\"s\" xmlns:sfa=\"a\">"
                + "<key:size sfa:w=\"1024\" sfa:h=\"768\"/><key:slide-list><key:slide><key:page><sf:layers>"
                + "<sf:layer><sf:drawables>"
                + "<sf:media><sf:geometry><sf:size sfa:w=\"200\" sfa:h=\"100\"/><sf:position sfa:x=\"30\" sfa:y=\"40\"/>"
                + "</sf:geometry><sf:content><sf:image-media><sf:filtered-image><sf:unfiltered>"
                + "<sf:data sf:path=\"pic.png\"/></sf:unfiltered></sf:filtered-image></sf:image-media></sf:content></sf:media>"
                + "<sf:group><sf:media><sf:geometry><sf:size sfa:w=\"320\" sfa:h=\"180\"/>"
                + "<sf:position sfa:x=\"300\" sfa:y=\"200\"/></sf:geometry><sf:content>"
                + "<sf:movie-media sf:volume=\"1\" sf:looping=\"repeat\"><sf:self-contained-movie>"
                + "<sf:main-movie sf:path=\"clip.mov\"/></sf:self-contained-movie><sf:poster-image>"
                + "<sf:data sf:path=\"pic.png\"/></sf:poster-image></sf:movie-media></sf:content></sf:media></sf:group>"
                + "</sf:drawables></sf:layer></sf:layers></key:page></key:slide></key:slide-list></key:presentation>";
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("index.apxl", xml.getBytes("UTF-8"));
        e.put("pic.png", IMAGE);
        e.put("clip.mov", MOVIE);
        Presentation p = read(zip(e));
        assertEquals(1024, p.width, 0.01);
        assertEquals(2, p.getSlides().get(0).elements.size());
        PictureElement clip = onlyClip(p);
        assertEquals(MOVIE.length, clip.media.dataLength());
        assertEquals(300, clip.x, 0.01);
        assertTrue(clip.isMediaLoop());
    }

    @Test
    void keynote09PicturePlacedTwiceFindsItsFileThroughTheRef() throws IOException {
        String media = "<sf:media><sf:geometry><sf:size sfa:w=\"200\" sfa:h=\"100\"/>"
                + "<sf:position sfa:x=\"30\" sfa:y=\"40\"/></sf:geometry><sf:content><sf:image-media>";
        String xml = "<?xml version=\"1.0\"?><key:presentation xmlns:key=\"k\" xmlns:sf=\"s\" xmlns:sfa=\"a\">"
                + "<key:size sfa:w=\"1024\" sfa:h=\"768\"/><key:slide-list><key:slide><key:page><sf:layers>"
                + "<sf:layer><sf:drawables>" + media
                + "<sf:filtered-image><sf:unfiltered sfa:ID=\"u1\"><sf:data sf:path=\"pic.png\"/></sf:unfiltered>"
                + "</sf:filtered-image></sf:image-media></sf:content></sf:media>" + media
                + "<sf:filtered-image><sf:unfiltered-ref sfa:IDREF=\"u1\"/></sf:filtered-image>"
                + "</sf:image-media></sf:content></sf:media>"
                + "</sf:drawables></sf:layer></sf:layers></key:page></key:slide></key:slide-list></key:presentation>";
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("index.apxl", xml.getBytes("UTF-8"));
        e.put("pic.png", IMAGE);
        Presentation p = read(zip(e));
        assertEquals(2, p.getSlides().get(0).elements.size(), "the second placement was dropped");
        assertTrue(p.getWarnings().isEmpty(), p.getWarnings().toString());
    }
}
