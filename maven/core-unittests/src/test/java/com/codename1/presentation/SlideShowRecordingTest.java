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
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.codename1.presentation.KeynoteReaderTest.iwa;
import static com.codename1.presentation.KeynoteReaderTest.read;
import static com.codename1.presentation.KeynoteReaderTest.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A narration recorded over a show (Keynote's "Record Slideshow"): read from a hand-built
/// package, and played by the slide show at the recorded moments.
class SlideShowRecordingTest extends UITestBase {

    // navigation event: at `t` seconds, slide node `node`, event `build`, phase `phase`
    private static Pb nav(double t, long node, int build, int phase) {
        return new Pb().d(1, t).m(1000, new Pb().ref(1, node).v(2, build).v(3, phase));
    }

    /// Two slides (nodes 11, 12) and a recording (60) of 9 s: slide 1 at 0, slide 2 arriving
    /// at 4.5 s, with the narration in two segments (0 s and 5 s) of data 903.
    static byte[] recordedDeck() throws IOException {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11).ref(2, 12))
                .m(4, KeynoteReaderTest.pair(1920, 1080)).ref(7, 60));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(12, 4, new Pb().ref(2, 22));
        a.add(21, 5, new Pb());
        a.add(22, 5, new Pb());
        a.add(60, 16, new Pb().ref(1, 61).ref(1, 62).ref(2, 63).d(3, 9.0));
        a.add(61, 17, new Pb().m(2, nav(0, 11, 0, 0)).m(2, nav(4.5, 12, 0, 1))
                .m(2, nav(4.6, 12, 0, 2)).m(2, nav(6, 99, 0, 1)));
        // a movie on the slide starting: not a navigation, so it moves nothing
        a.add(62, 17, new Pb().m(2, new Pb().d(1, 2).m(1003, new Pb().v(2, 1))));
        a.add(63, 18, new Pb().m(1, new Pb().d(2, 5).ref(3, 903))
                .m(1, new Pb().d(2, 0).ref(3, 903)).v(2, 1));
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 903).s(3, "narration.m4a")));
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", iwa(a.raw()));
        e.put("Data/narration.m4a", new byte[] {0, 0, 0, 8, 'f', 't', 'y', 'p'});
        return zip(e);
    }

    @Test
    void recordingIsReadWithItsStepsAndAudio() throws IOException {
        Presentation p = read(recordedDeck());
        Recording r = p.getRecording();
        assertNotNull(r, "the recording was dropped");
        assertEquals(9000, r.duration);
        assertEquals(2, r.steps(), "phase-2 ends and the vanished slide add no steps");
        assertEquals(0, r.stepAt(0));
        assertEquals(p.slides.get(0).id, r.stepSlide(0));
        assertEquals(4500, r.stepAt(1));
        assertEquals(p.slides.get(1).id, r.stepSlide(1));
        assertEquals(2, r.audioSegments());
        assertEquals(0, r.audioAt(0), "segments are kept in time order");
        assertEquals(5000, r.audioAt(1));
        assertEquals("audio/mp4", r.audio(0).mimeType);
        assertTrue(p.getWarnings().toString().indexOf("no longer has") >= 0);
        assertNotNull(p.withTitle("x").getRecording(), "a copy keeps the recording");
    }

    @Test
    void showAdvancesAtTheRecordedTimes() {
        Slide a = new Slide("a");
        Slide b = new Slide("b");
        Slide c = new Slide("c");
        List<Slide> l = new ArrayList<Slide>();
        l.add(a);
        l.add(b);
        l.add(c);
        Recording r = new Recording(10000);
        r.addStep(7000, "c", 0);
        r.addStep(0, "a", 0);
        r.addStep(3000, "b", 0);
        Presentation p = new Presentation(960, 540, l, null, null, 1, null).withRecording(r);
        SlideShow show = new SlideShow(p);
        assertTrue(show.hasRecording());
        show.playRecording();
        assertTrue(show.isPlayingRecording());
        assertEquals(0, show.getSlideIndex());
        show.tickRecording(2999);
        assertEquals(0, show.getSlideIndex());
        show.tickRecording(3000);
        assertEquals(1, show.getSlideIndex());
        show.tickRecording(8000);
        assertEquals(2, show.getSlideIndex());
        show.tickRecording(10000);
        assertFalse(show.isPlayingRecording(), "the recording ends after its length");
        show.playRecording();
        show.tickRecording(3500);
        show.previous();
        assertFalse(show.isPlayingRecording(), "moving by hand stops the recording");
        assertEquals(0, show.getSlideIndex());
    }

    @Test
    void playingFromALaterSlideJoinsTheRecordingThere() {
        Slide a = new Slide("a");
        Slide b = new Slide("b");
        Slide c = new Slide("c");
        Slide d = new Slide("d");
        List<Slide> l = new ArrayList<Slide>();
        l.add(a);
        l.add(b);
        l.add(c);
        l.add(d);
        Recording r = new Recording(10000);
        r.addStep(0, "a", 0);
        r.addStep(3000, "b", 0);
        r.addStep(7000, "c", 0);
        Presentation p = new Presentation(960, 540, l, null, null, 1, null).withRecording(r);
        SlideShow show = new SlideShow(p);
        show.goTo(1);
        assertTrue(show.playRecordingFromCurrentSlide(), "slide 2 was recorded, so it plays");
        assertTrue(show.isPlayingRecording());
        assertEquals(1, show.getSlideIndex(), "joining the recording does not go back to slide 1");
        show.tickRecording(6999);
        assertEquals(1, show.getSlideIndex());
        show.tickRecording(7000);
        assertEquals(2, show.getSlideIndex(), "the recording goes on from where it was joined");
        show.goTo(3);
        assertFalse(show.playRecordingFromCurrentSlide(), "a slide the recording never reached");
        assertFalse(show.isPlayingRecording());
        assertEquals(3, show.getSlideIndex());
        show.goTo(0);
        assertTrue(show.playRecordingFromCurrentSlide(), "the first slide plays from the start");
        show.tickRecording(3000);
        assertEquals(1, show.getSlideIndex());
    }

    @Test
    void deckWithoutRecordingHasNone() {
        Presentation p = new Presentation();
        assertNull(p.getRecording());
        SlideShow show = new SlideShow(p);
        assertFalse(show.hasRecording());
        show.playRecording();
        assertFalse(show.isPlayingRecording());
    }

    @Test
    void stepsAndSegmentsAreFoundByTime() {
        Recording r = new Recording(1000);
        r.addAudio(400, new Picture("x", new byte[1], "audio/mp4", 1, 1, null));
        assertEquals(-1, r.audioAtTime(399));
        assertEquals(0, r.audioAtTime(400));
        assertEquals(-1, r.stepAtTime(0));
    }
}
