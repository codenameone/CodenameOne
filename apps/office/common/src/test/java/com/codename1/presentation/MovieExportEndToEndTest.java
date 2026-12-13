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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.edit.DeckExports;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The real movie export, end to end: a recorded deck with a fade, a Magic Move and an
/// m4a narration goes through the JavaSE port's ffmpeg writer, and ffprobe reads the
/// result back.
@CodenameOneTest
public class MovieExportEndToEndTest {

    private static Slide slide(String id, int bg, float boxX, Transition t) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new ShapeElement("box", "rect", boxX, 200, 160, 160, Fill.solid(0xff0000), null, null));
        return new Slide(id, "blank", Fill.solid(bg), els, new ArrayList<Block>(), t,
                new ArrayList<Build>(), false);
    }

    // the bytedeco ffmpeg build the JavaSE port runs; on the runtime class path only
    private static String tool(String name) throws Exception {
        if (System.getProperty("org.bytedeco.javacpp.cachedir") == null) {
            // the natives unpack where this user can write, which a container's home may not be
            System.setProperty("org.bytedeco.javacpp.cachedir",
                    Files.createTempDirectory("javacpp").toString());
        }
        Class<?> loader = Class.forName("org.bytedeco.javacpp.Loader");
        return (String) loader.getMethod("load", Class.class).invoke(null,
                Class.forName("org.bytedeco.ffmpeg." + name));
    }

    private static byte[] run(String... cmd) throws Exception {
        Process pr = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = pr.getInputStream()) {
            byte[] b = new byte[65536];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                out.write(b, 0, n);
            }
        }
        pr.waitFor();
        return out.toByteArray();
    }

    private static String runMerged(String... cmd) throws Exception {
        Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        byte[] b = pr.getInputStream().readAllBytes();
        pr.waitFor();
        return new String(b, "UTF-8");
    }

    // frame n scaled to 32x18 RGB
    private static byte[] frame(String ffmpeg, File movie, int n) throws Exception {
        byte[] b = run(ffmpeg, "-v", "error", "-i", movie.getPath(), "-vf",
                "select=eq(n\\," + n + "),scale=32:18", "-vframes", "1", "-f", "rawvideo",
                "-pix_fmt", "rgb24", "-");
        assertEquals(32 * 18 * 3, b.length, "frame " + n + " decoded");
        return b;
    }

    private static double diff(byte[] a, byte[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += Math.abs((a[i] & 0xff) - (b[i] & 0xff));
        }
        return sum / a.length;
    }

    @Test
    public void recordedDeckBecomesAMovieWithItsTransitionsAndNarration() throws Exception {
        String ffmpeg;
        String ffprobe;
        try {
            ffmpeg = tool("ffmpeg");
            ffprobe = tool("ffprobe");
        } catch (Throwable t) { //NOPMD AvoidCatchingThrowable - an UnsatisfiedLinkError is how a missing native shows
            // the bytedeco natives link against libpulse; an image without it has no ffmpeg
            // for the port either (localhost/cn1-office-xvfb-cef2-media adds it)
            Assumptions.assumeTrue(false, "no runnable ffmpeg here: " + t);
            return;
        }
        File dir = Files.createTempDirectory("movie-e2e").toFile();
        File m4a = new File(dir, "n.m4a");
        run(ffmpeg, "-v", "error", "-f", "lavfi", "-i", "sine=f=440:d=2", "-c:a", "aac", m4a.getPath());
        assertTrue(m4a.length() > 1000, "narration encoded");

        Presentation p = new Presentation(960, 540, Arrays.asList(
                slide("a", 0x0000ff, 40, null),
                slide("b", 0xffff00, 40, Transition.of(Transition.FADE, 1000)),
                slide("c", 0xffff00, 760, Transition.of(Transition.MAGIC_MOVE, 1000))),
                null, null, 1, null);
        Recording r = new Recording(6000);
        r.addStep(0, "a", 0);
        r.addStep(2000, "b", 0);
        r.addStep(4000, "c", 0);
        r.addAudio(2500, new Picture("n1", Files.readAllBytes(m4a.toPath()), "audio/mp4", 1, 1, null));
        p = p.withRecording(r);

        byte[] mp4 = DeckExports.movie(p, 360, new SlideMovieExport.Options().recorded(true));
        assertTrue(mp4.length > 1000, "an mp4 written; VideoIO " + com.codename1.media.VideoIO.isSupported()
                + ", " + mp4.length + " bytes");
        File movie = new File(dir, "movie.mp4");
        try (FileOutputStream o = new FileOutputStream(movie)) {
            o.write(mp4);
        }
        String out = System.getProperty("journey.out");
        if (out != null) {
            new File(out).mkdirs();
            Files.copy(movie.toPath(), new File(out, "movie-e2e.mp4").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        String probe = new String(run(ffprobe, "-v", "error", "-show_entries",
                "format=duration:stream=codec_type,avg_frame_rate", "-of", "default=nw=1",
                movie.getPath()), "UTF-8");
        System.out.println("MOVIE-PROBE " + probe.replace('\n', ' '));
        assertTrue(probe.contains("codec_type=video"), probe);
        assertTrue(probe.contains("codec_type=audio"), "the narration is the sound track: " + probe);
        assertTrue(probe.contains("avg_frame_rate=30/1"), probe);
        int at = probe.indexOf("duration=");
        double duration = Double.parseDouble(probe.substring(at + 9, probe.indexOf('\n', at)).trim());
        assertEquals(6.0, duration, 0.2, probe);

        String loud = runMerged(ffmpeg, "-ss", "2.7", "-t", "1.5", "-i", movie.getPath(), "-vn",
                "-af", "volumedetect", "-f", "null", "-");
        String quiet = runMerged(ffmpeg, "-ss", "0.5", "-t", "1.5", "-i", movie.getPath(), "-vn",
                "-af", "volumedetect", "-f", "null", "-");
        double loudDb = meanVolume(loud);
        double quietDb = meanVolume(quiet);
        System.out.println("MOVIE-VOLUME narration " + loudDb + " dB, before it " + quietDb + " dB");
        assertTrue(loudDb > -30, "the narration is heard at 2.5 s: " + loudDb);
        assertTrue(quietDb < loudDb - 20, "and is silent before it: " + quietDb);

        // the fade: 2.0 s to 3.0 s, frames 60 to 90; Magic Move: 4.0 s to 5.0 s
        assertMidway(ffmpeg, movie, 55, 75, 100, "fade");
        assertMidway(ffmpeg, movie, 115, 135, 160, "magic move");
    }

    private static void assertMidway(String ffmpeg, File movie, int before, int mid, int after,
            String what) throws Exception {
        byte[] a = frame(ffmpeg, movie, before);
        byte[] m = frame(ffmpeg, movie, mid);
        byte[] b = frame(ffmpeg, movie, after);
        System.out.println("MOVIE-FRAMES " + what + " ends " + diff(a, b) + " mid-start "
                + diff(m, a) + " mid-end " + diff(m, b));
        assertTrue(diff(m, a) > 3, what + ": mid frame differs from the slide before");
        assertTrue(diff(m, b) > 3, what + ": mid frame differs from the slide after");
    }

    private static double meanVolume(String log) {
        int at = log.indexOf("mean_volume:");
        assertTrue(at >= 0, log.length() > 400 ? log.substring(log.length() - 400) : log);
        String rest = log.substring(at + 12).trim();
        return Double.parseDouble(rest.substring(0, rest.indexOf(' ')));
    }
}
