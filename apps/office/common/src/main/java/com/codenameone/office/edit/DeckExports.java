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
package com.codenameone.office.edit;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.media.VideoIO;
import com.codename1.media.VideoWriter;
import com.codename1.media.VideoWriterBuilder;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.SlideMovieExport;
import com.codename1.presentation.SlidePdfExport;
import com.codename1.presentation.SlideRenderer;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;

/// The Slides exports File > Export To's dialog writes, each with its choices: PDF, a movie,
/// and slide images as PNG or JPEG.
public final class DeckExports {
    private DeckExports() {
    }

    /// The deck as a PDF with Keynote's choices.
    ///
    /// #### Parameters
    ///
    /// - `p`: the deck
    /// - `o`: the choices
    ///
    /// #### Returns
    ///
    /// the PDF
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] pdf(Presentation p, SlidePdfExport.Options o) throws IOException {
        PdfFonts.install();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SlidePdfExport.toPdf(p, o).save(out);
        return out.toByteArray();
    }

    /// Every slide shown in the show as an image, in a zip, `Slide<n>.png` or `.jpg`.
    ///
    /// #### Parameters
    ///
    /// - `p`: the deck
    /// - `jpeg`: true for JPEG, false for PNG
    /// - `width`: the images' width in pixels
    /// - `skipped`: true to include skipped slides
    ///
    /// #### Returns
    ///
    /// the zip
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] images(Presentation p, boolean jpeg, int width, boolean skipped) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        SlideRenderer r = new SlideRenderer();
        String fmt = jpeg ? ImageIO.FORMAT_JPEG : ImageIO.FORMAT_PNG;
        for (int i = 0; i < p.slides.size(); i++) {
            if (p.slides.get(i).hidden && !skipped) {
                continue;
            }
            Image img = r.toImage(p, p.slides.get(i), width);
            zip.putNextEntry(new ZipEntry("Slide" + (i + 1) + (jpeg ? ".jpg" : ".png")));
            ImageIO.getImageIO().save(img, zip, fmt, jpeg ? 0.9f : 1);
            zip.closeEntry();
        }
        zip.finish();
        return out.toByteArray();
    }

    /// True when this platform can encode a movie.
    ///
    /// #### Returns
    ///
    /// whether `movie` can work here
    public static boolean canWriteMovie() {
        return VideoIO.isSupported();
    }

    /// The deck as an mp4 movie.
    ///
    /// #### Parameters
    ///
    /// - `p`: the deck
    /// - `height`: the movie's height in pixels; the width follows the slides' shape
    /// - `o`: the timing
    ///
    /// #### Returns
    ///
    /// the movie
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the platform has no encoder or writing fails
    public static byte[] movie(Presentation p, int height, SlideMovieExport.Options o) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + "slides-export-" + System.currentTimeMillis() + ".mp4";
        // encoders take even sizes
        int h = height & ~1;
        int w = Math.round(h * p.width / Math.max(1f, p.height)) & ~1;
        VideoWriter writer = new VideoWriterBuilder().path(path).container("mp4").width(w).height(h)
                .frameRate(30).hasAudio(SlideMovieExport.hasSoundTrack(p, o)).build();
        return movie(p, writer, o, path);
    }

    /// As `movie(Presentation, int, SlideMovieExport.Options)`, to a writer given; for tests.
    static byte[] movie(Presentation p, VideoWriter writer, SlideMovieExport.Options o, String path)
            throws IOException {
        SlideMovieExport.write(p, writer, o);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (path == null || !fs.exists(path)) {
            return new byte[0];
        }
        InputStream in = null; //NOPMD CloseResource - closed by Util.cleanup below
        try {
            in = fs.openInputStream(path);
            return Util.readInputStream(in);
        } finally {
            Util.cleanup(in);
            fs.delete(path);
        }
    }
}
