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

import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.Table;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Change picture, compress pictures, remove background and the alt text pane. The picture
/// commands act on the picture `DocPictures` targets; the pane lists every picture, drawing and
/// table of the document.
final class DocPictureTools {
    private static final String NO_PICTURE = "There is no picture";
    private static final String NOT_IMAGE = "The picture is not an embedded image";

    private final DocumentView view;
    private final DocPictures pictures;

    DocPictureTools(DocumentView view, DocPictures pictures) {
        this.view = view;
        this.pictures = pictures;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    void register(CommandSet set) {
        set.add(pictures.pictureCommand("picture.change", "Adjust", "Change picture", FontImage.MATERIAL_SWAP_HORIZ,
                a -> {
                    String v = Ask.value("Change picture", "The image file to show instead", "");
                    if (v != null) {
                        report("Change picture", change(v));
                    }
                }).arg("the image file", this::change));
        set.add(pictures.pictureCommand("picture.compress", "Adjust", "Compress pictures",
                FontImage.MATERIAL_COMPRESS, a -> {
                    String v = Ask.value("Compress pictures", "JPEG quality 1-100, then the target DPI", "80 150");
                    if (v != null) {
                        report("Compress pictures", compress(v));
                    }
                }).arg("JPEG quality 1-100 and an optional target DPI", this::compress));
        set.add(pictures.pictureCommand("picture.removeBackground", "Adjust", "Remove background",
                FontImage.MATERIAL_AUTO_FIX_HIGH, a -> removeBackgroundAsked())
                .arg("the colour tolerance, 0-255", this::removeBackground));
        set.add(new OfficeCommand("view.altTextPane", "Review", "Accessibility", "Alt text pane",
                FontImage.MATERIAL_CLOSED_CAPTION, this::pane)
                .arg("the item number, then its alt text", this::setAlt));
    }

    private static void report(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    // ---- Change picture ----

    private String change(String path) {
        DocPictures.Found f = pictures.target();
        if (f == null) {
            return NO_PICTURE;
        }
        final byte[] data;
        try {
            data = DocInserts.read(path.trim());
        } catch (IOException e) {
            return "Cannot read " + path.trim();
        } catch (IllegalArgumentException e) {
            return "Cannot read " + path.trim();
        }
        if (data == null || data.length == 0) {
            return "The file is empty";
        }
        final String type = DocInserts.mime(path.trim());
        return pictures.edit(p -> p.withImage(data, type));
    }

    // ---- Compress ----

    private String compress(String v) {
        String t = v == null ? "" : v.trim();
        int space = t.indexOf(' ');
        int quality = (int) Ask.number(space < 0 ? t : t.substring(0, space), -1);
        float dpi = space < 0 ? 0 : Ask.number(t.substring(space + 1).trim(), 0);
        if (quality < 1 || quality > 100 || dpi < 0) {
            return "Give a quality from 1 to 100 and an optional DPI";
        }
        DocPictures.Found f = pictures.target();
        if (f == null) {
            return NO_PICTURE;
        }
        Picture p = f.picture;
        Image img = decode(p);
        if (img == null) {
            return NOT_IMAGE;
        }
        int maxW = dpi > 0 ? Math.max(1, Math.round(p.width / 72f * dpi)) : img.getWidth();
        if (img.getWidth() > maxW) {
            img = img.scaled(maxW, Math.max(1, img.getHeight() * maxW / img.getWidth()));
        }
        byte[] out = encode(img, ImageIO.FORMAT_JPEG, quality / 100f);
        if (out.length == 0) {
            return "The picture could not be encoded";
        }
        return pictures.edit(q -> q.withImage(out, "image/jpeg"));
    }

    // ---- Remove background ----

    private void removeBackgroundAsked() {
        DocPictures.Found f = pictures.target();
        Image img = f == null ? null : decode(f.picture);
        if (img == null) {
            Ask.tell("Remove background", f == null ? NO_PICTURE : NOT_IMAGE);
            return;
        }
        String v = Ask.value("Remove background", "Colour tolerance 0-255; the edges' colour turns transparent", "32");
        if (v == null) {
            return;
        }
        int tol = (int) Ask.number(v.trim(), -1);
        if (tol < 0 || tol > 255) {
            Ask.tell("Remove background", "Give a tolerance from 0 to 255");
            return;
        }
        int[] rgb = img.getRGB();
        int cleared = clearBackground(rgb, img.getWidth(), img.getHeight(), tol);
        // the preview: how much of the picture would go, confirmed before anything changes
        if (Ask.confirm("Remove background", cleared + " of " + rgb.length
                + " pixels become transparent.", "Keep changes")) {
            report("Remove background", removeBackground(v));
        }
    }

    private String removeBackground(String v) {
        int tol = (int) Ask.number(v == null ? "" : v.trim(), -1);
        if (tol < 0 || tol > 255) {
            return "Give a tolerance from 0 to 255";
        }
        DocPictures.Found f = pictures.target();
        if (f == null) {
            return NO_PICTURE;
        }
        Image img = decode(f.picture);
        if (img == null) {
            return NOT_IMAGE;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[] rgb = img.getRGB();
        if (clearBackground(rgb, w, h, tol) == 0) {
            return "No background matched";
        }
        byte[] out = encode(Image.createImage(rgb, w, h), ImageIO.FORMAT_PNG, 1);
        if (out.length == 0) {
            return "The picture could not be encoded";
        }
        return pictures.edit(q -> q.withImage(out, "image/png"));
    }

    /// Flood-fills transparency from every edge pixel whose colour is within `tol` of the
    /// top-left corner's, through 4-connected neighbours; answers how many pixels it cleared.
    static int clearBackground(int[] rgb, int w, int h, int tol) {
        if (w <= 0 || h <= 0) {
            return 0;
        }
        int base = rgb[0];
        boolean[] seen = new boolean[w * h];
        int[] stack = new int[w * h];
        int top = 0;
        for (int x = 0; x < w; x++) {
            top = push(rgb, seen, stack, top, x, base, tol);
            top = push(rgb, seen, stack, top, (h - 1) * w + x, base, tol);
        }
        for (int y = 0; y < h; y++) {
            top = push(rgb, seen, stack, top, y * w, base, tol);
            top = push(rgb, seen, stack, top, y * w + w - 1, base, tol);
        }
        int cleared = 0;
        while (top > 0) {
            int i = stack[--top];
            rgb[i] &= 0x00ffffff;
            cleared++;
            int x = i % w;
            if (x > 0) {
                top = push(rgb, seen, stack, top, i - 1, base, tol);
            }
            if (x < w - 1) {
                top = push(rgb, seen, stack, top, i + 1, base, tol);
            }
            if (i >= w) {
                top = push(rgb, seen, stack, top, i - w, base, tol);
            }
            if (i + w < rgb.length) {
                top = push(rgb, seen, stack, top, i + w, base, tol);
            }
        }
        return cleared;
    }

    private static int push(int[] rgb, boolean[] seen, int[] stack, int top, int i, int base, int tol) {
        if (seen[i]) {
            return top;
        }
        int c = rgb[i];
        if (Math.abs(((c >> 16) & 0xff) - ((base >> 16) & 0xff)) > tol
                || Math.abs(((c >> 8) & 0xff) - ((base >> 8) & 0xff)) > tol
                || Math.abs((c & 0xff) - (base & 0xff)) > tol) {
            return top;
        }
        seen[i] = true;
        stack[top] = i;
        return top + 1;
    }

    private static Image decode(Picture p) {
        if (p.shape != null || p.isLinked() || p.dataLength() == 0) {
            return null;
        }
        try {
            byte[] d = p.data();
            return Image.createImage(d, 0, d.length);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[] encode(Image img, String format, float quality) {
        ImageIO io = ImageIO.getImageIO();
        if (io == null) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            io.save(img, out, format, quality);
        } catch (IOException e) {
            return new byte[0];
        }
        return out.toByteArray();
    }

    // ---- Alt text pane ----

    /// One picture, drawing or table and how to rewrite its alt text.
    private static final class Item {
        final String label;
        final String alt;
        final Block block;
        final Paragraph paragraph;
        final int offset;

        Item(String label, String alt, Block block, Paragraph paragraph, int offset) {
            this.label = label;
            this.alt = alt;
            this.block = block;
            this.paragraph = paragraph;
            this.offset = offset;
        }
    }

    private List<Item> items() {
        List<Item> out = new ArrayList<Item>();
        int pics = 0;
        int tables = 0;
        for (Block b : model().getDocument().blocks) {
            if (b instanceof Table) {
                tables++;
                out.add(new Item("Table " + tables, ((Table) b).description(), b, null, -1));
            } else if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                for (int i = 0; i < p.text.length(); i++) {
                    Inline o = p.text.objectAt(i);
                    if (o instanceof Picture) {
                        pics++;
                        Picture pic = (Picture) o;
                        out.add(new Item((pic.shape != null ? "Shape " : "Picture ") + pics, pic.description,
                                null, p, i));
                    }
                }
            }
        }
        return out;
    }

    private void pane(Component anchor) {
        final List<Item> all = items();
        if (all.isEmpty()) {
            Ask.tell("Alt text pane", "The document has no pictures, shapes or tables.");
            return;
        }
        String[] labels = new String[all.size()];
        Runnable[] acts = new Runnable[all.size()];
        for (int i = 0; i < labels.length; i++) {
            final Item it = all.get(i);
            final int n = i + 1;
            labels[i] = it.label + ": " + (it.alt.length() == 0 ? "(no alt text)" : it.alt);
            acts[i] = () -> {
                String v = Ask.value("Alt text", "Describe " + it.label + " for people who cannot see it", it.alt);
                if (v != null) {
                    report("Alt text pane", setAlt(n + " " + v));
                }
            };
        }
        Ask.choose(anchor, "Alt text pane", labels, -1, acts);
    }

    private String setAlt(String v) {
        String t = v == null ? "" : v.trim();
        int space = t.indexOf(' ');
        int n = (int) Ask.number(space < 0 ? t : t.substring(0, space), -1);
        String text = space < 0 ? "" : t.substring(space + 1).trim();
        List<Item> all = items();
        if (n < 1 || n > all.size()) {
            return "There is no such item";
        }
        Item it = all.get(n - 1);
        DocumentModel m = model();
        if (it.block instanceof Table) {
            Table tb = (Table) it.block;
            for (int i = 0; i < m.size(); i++) {
                if (m.getBlock(i) == tb) { //NOPMD CompareObjectsWithEquals - the very block listed
                    m.setBlock(i, tb.withAltText(tb.caption(), text));
                    return null;
                }
            }
            return "The table moved";
        }
        Inline o = it.paragraph.text.objectAt(it.offset);
        if (!(o instanceof Picture)) {
            return "The picture moved";
        }
        m.replaceParagraph(it.paragraph.withText(it.paragraph.text.withObject(it.offset,
                ((Picture) o).withDescription(text.length() == 0 ? null : text))));
        return null;
    }
}
