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

import com.codename1.io.FileSystemStorage;
import com.codename1.junit.UITestBase;
import com.codename1.media.Media;
import com.codename1.ui.animations.AnimationTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Recording a narrated show: the slides are timed as the presenter moves, the microphone
/// is kept as segments, and the result plays back and survives a save.
class SlideShowRecorderTest extends UITestBase {

    @AfterEach
    void clock() {
        AnimationTime.reset();
    }

    private static Presentation deck() {
        List<Slide> l = new ArrayList<Slide>();
        l.add(new Slide("a"));
        l.add(new Slide("b"));
        l.add(new Slide("c"));
        return new Presentation(960, 540, l, null, null, 1, null);
    }

    // a microphone that writes `bytes` to wherever the recorder asked, when it stops
    private Media mic(final SlideShowRecorder[] rec, final byte[] bytes) {
        return (Media) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Media.class},
                (proxy, m, args) -> {
                    if ("pause".equals(m.getName())) {
                        String path = rec[0].micPath();
                        try (OutputStream o = FileSystemStorage.getInstance().openOutputStream(path)) {
                            o.write(bytes);
                        }
                    }
                    Class<?> r = m.getReturnType();
                    if (r == boolean.class) {
                        return Boolean.FALSE;
                    }
                    return r == int.class ? Integer.valueOf(0) : null;
                });
    }

    @Test
    void theShowIsTimedAndTheNarrationKeptInSegments() throws Exception {
        SlideShow show = new SlideShow(deck());
        final SlideShowRecorder[] rec = {new SlideShowRecorder(show)};
        implementation.setAvailableRecordingMimeTypes(new String[] {"audio/wav"});
        implementation.setMediaRecorder(mic(rec, new byte[] {'R', 'I', 'F', 'F'}));
        AnimationTime.setTime(1000);
        rec[0].start();
        assertTrue(rec[0].isRecording());
        AnimationTime.setTime(4000);
        show.next();
        flushSerialCalls();
        AnimationTime.setTime(5000);
        rec[0].pause();
        assertTrue(rec[0].isPaused());
        AnimationTime.setTime(9000);
        show.next();
        flushSerialCalls();
        rec[0].resume();
        AnimationTime.setTime(10000);
        assertEquals(5000, rec[0].getElapsed(), "the pause is not part of the recording");
        Presentation narrated = rec[0].stop();
        assertFalse(rec[0].isRecording());

        Recording r = narrated.getRecording();
        assertNotNull(r, "stop() answers the presentation with its recording");
        assertEquals(5000, r.duration);
        assertEquals(3, r.steps());
        assertEquals("a", r.stepSlide(0));
        assertEquals(0, r.stepAt(0));
        assertEquals("b", r.stepSlide(1));
        assertEquals(3000, r.stepAt(1));
        assertEquals("c", r.stepSlide(2), "the slide moved during the pause starts the resumed part");
        assertEquals(4000, r.stepAt(2));
        assertEquals(2, r.audioSegments(), "pausing ends a segment and resuming starts one");
        assertEquals(0, r.audioAt(0));
        assertEquals(4000, r.audioAt(1));
        assertEquals("audio/wav", r.audio(0).mimeType);

        SlideShow replay = new SlideShow(narrated);
        replay.goTo(1);
        assertTrue(replay.playRecordingFromCurrentSlide(), "the recorded show plays from slide 2");
        replay.tickRecording(4000);
        assertEquals(2, replay.getSlideIndex());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NativeSlidesFormat.write(narrated, out);
        Presentation back = NativeSlidesFormat.read(new ByteArrayInputStream(out.toByteArray()));
        assertTrue(back.hasRecording(), "the recording is saved with the deck");
        assertEquals(3, back.getRecording().steps());
        assertEquals(2, back.getRecording().audioSegments());
        assertFalse(back.withoutRecording().hasRecording(), "and can be cleared");
    }

    @Test
    void aRefusedMicrophoneStillRecordsTheTiming() {
        SlideShow show = new SlideShow(deck());
        SlideShowRecorder rec = new SlideShowRecorder(show);
        implementation.setAvailableRecordingMimeTypes(new String[] {"audio/wav"});
        implementation.setMediaRecorder((Media) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Media.class}, (proxy, m, args) -> {
                    if ("play".equals(m.getName())) {
                        throw new RuntimeException("Failed to access microphone");
                    }
                    return m.getReturnType() == boolean.class ? Boolean.FALSE
                            : m.getReturnType() == int.class ? Integer.valueOf(0) : null;
                }));
        AnimationTime.setTime(0);
        rec.start();
        AnimationTime.setTime(1000);
        show.next();
        flushSerialCalls();
        Presentation p = rec.stop();
        assertEquals(2, p.getRecording().steps());
        assertEquals(0, p.getRecording().audioSegments());
    }

    @Test
    void wavIsPreferredSoAMovieCanUseTheNarration() {
        assertEquals("audio/wav", SlideShowRecorder.pick(new String[] {"audio/mp4", "audio/wav"}));
        assertEquals("audio/mp4", SlideShowRecorder.pick(new String[] {"audio/amr", "audio/mp4"}));
    }

    @Test
    void withoutAMicrophoneTheTimingIsStillRecorded() {
        SlideShow show = new SlideShow(deck());
        SlideShowRecorder rec = new SlideShowRecorder(show);
        implementation.setAvailableRecordingMimeTypes(new String[0]);
        AnimationTime.setTime(0);
        rec.start();
        AnimationTime.setTime(2500);
        show.next();
        flushSerialCalls();
        AnimationTime.setTime(3000);
        Presentation p = rec.stop();
        assertTrue(p.hasRecording());
        assertEquals(2, p.getRecording().steps());
        assertEquals(0, p.getRecording().audioSegments());
    }
}
