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
import com.codename1.presentation.KeynoteReaderTest.Archive;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.codename1.presentation.KeynoteMediaTest.MOVIE;
import static com.codename1.presentation.KeynoteMediaTest.deck;
import static com.codename1.presentation.KeynoteMediaTest.movie;
import static com.codename1.presentation.KeynoteMediaTest.onlyClip;
import static com.codename1.presentation.KeynoteMediaTest.pack;
import static com.codename1.presentation.KeynoteReaderTest.IMAGE;
import static com.codename1.presentation.KeynoteReaderTest.iwa;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Keynote deck read from a file leaves its movies there, reads them only when played or
/// saved, and fails clearly when the file changed underneath it.
class KeynoteLazyMediaTest extends UITestBase {
    private static Archive oneMovie() {
        Archive a = deck(33);
        a.add(33, 3007, movie(40, 50, 901, 900));
        return a;
    }

    private static String write(String name, byte[] b) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String home = fs.getAppHomePath();
        String path = home + (home.endsWith("/") ? "" : "/") + name;
        OutputStream o = fs.openOutputStream(path);
        o.write(b);
        o.close();
        return path;
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        for (int n = in.read(b); n > 0; n = in.read(b)) {
            o.write(b, 0, n);
        }
        in.close();
        return o.toByteArray();
    }

    private static byte[] entry(byte[] zip, String prefix) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().startsWith(prefix)) {
                return all(z);
            }
        }
        throw new AssertionError("no " + prefix + " entry");
    }

    @Test
    void clipStaysInTheFileAndStreamsIntoAnExport() throws IOException {
        String path = write("lazy.key", pack(oneMovie()));
        PictureElement clip = onlyClip(Presentation.read(path, Presentation.Format.KEY));
        assertTrue(clip.media.isStreamed(), "the movie was read into memory");
        assertArrayEquals(MOVIE, all(clip.media.openStream()));
        Presentation p = Presentation.read(path, Presentation.Format.KEY);
        assertArrayEquals(MOVIE, entry(p.toBytes(Presentation.Format.PPTX), "ppt/media/media"));
        Presentation back = Presentation.read(p.toBytes(Presentation.Format.NATIVE));
        assertArrayEquals(MOVIE, onlyClip(back).media.data());
    }

    @Test
    void aChangedFileFailsTheSaveRatherThanWritingOtherBytes() throws IOException {
        String path = write("changed.key", pack(oneMovie()));
        Presentation p = Presentation.read(path, Presentation.Format.KEY);
        // the same package with one byte of the movie altered: its CRC no longer matches
        byte[] other = MOVIE.clone();
        other[5] = 'X';
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        files.put("Index/Document.iwa", iwa(oneMovie().raw()));
        files.put("Data/pic.png", IMAGE);
        files.put("Data/clip.mov", other);
        files.put("Data/song.mp3", KeynoteMediaTest.SONG);
        byte[] swapped = KeynoteReaderTest.zip(files);
        write("changed.key", swapped);
        IOException e = assertThrows(IOException.class, () -> p.toBytes(Presentation.Format.PPTX));
        assertTrue(e.getMessage().contains("clip.mov"), e.getMessage());
    }

    @Test
    void aRemovedFileFailsPlayingClearly() throws IOException {
        String path = write("gone.key", pack(oneMovie()));
        PictureElement clip = onlyClip(Presentation.read(path, Presentation.Format.KEY));
        FileSystemStorage.getInstance().delete(path);
        IOException e = assertThrows(IOException.class, () -> clip.media.openStream());
        assertTrue(e.getMessage().contains("clip.mov"), e.getMessage());
    }

    @Test
    void packageDirectoryKeepsItsClipsAsFiles() throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String home = fs.getAppHomePath();
        String dir = home + (home.endsWith("/") ? "" : "/") + "Deck.key/";
        fs.mkdir(dir);
        fs.mkdir(dir + "Index/");
        fs.mkdir(dir + "Data/");
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        files.put("Index/Document.iwa", iwa(oneMovie().raw()));
        files.put("Data/pic.png", IMAGE);
        files.put("Data/clip.mov", MOVIE);
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            OutputStream o = fs.openOutputStream(dir + f.getKey());
            o.write(f.getValue());
            o.close();
        }
        PictureElement clip = onlyClip(Presentation.read(dir, Presentation.Format.KEY));
        assertTrue(clip.media.isStreamed());
        assertArrayEquals(MOVIE, all(clip.media.openStream()));
        fs.delete(dir + "Data/clip.mov");
        assertThrows(IOException.class, () -> clip.media.openStream());
    }
}
