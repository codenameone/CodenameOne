/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.TableElement;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// The deck's find and replace, and its picture, table and link inserts. Each change is one
/// step of the deck's undo.
final class DeckInserts {
    private static final String INSERT = "Insert";
    private static final int LINK_COLOR = 0x2f6bff;

    private final SlideView view;
    private final PresentationModel model;
    private final DeckFind find;

    private DeckInserts(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
        this.find = new DeckFind(view, model);
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the deck's commands
    /// - `view`: the deck's view
    /// - `model`: the deck
    static void register(CommandSet set, SlideView view, PresentationModel model) {
        new DeckInserts(view, model).add(set);
    }

    private void add(CommandSet set) {
        set.add(new OfficeCommand("edit.find", "Home", "Editing", "Find", FontImage.MATERIAL_SEARCH, a -> {
            String v = Ask.value("Find", "Text to find", find.last());
            if (v != null && !find.find(v)) {
                Ask.tell("Find", "\"" + v + "\" is not on any slide.");
            }
        }).arg("the text to find", v -> find.find(v) ? null : "Not found: " + v).keywords("search"));
        set.add(new OfficeCommand("edit.replace", "Home", "Editing", "Replace", FontImage.MATERIAL_FIND_REPLACE,
                a -> {
                    String what = Ask.value("Replace", "Text to find", find.last());
                    if (what == null) {
                        return;
                    }
                    String with = Ask.value("Replace with", "Replacement", "");
                    int n = find.replaceAll(what, with == null ? "" : with);
                    Ask.tell("Replace", n == 0 ? "Nothing matched." : "Replaced " + n
                            + (n == 1 ? " occurrence." : " occurrences."));
                }).arg("find=>replacement", v -> {
                    int at = v.indexOf("=>");
                    if (at <= 0) {
                        return "Give the text and its replacement as find=>replacement";
                    }
                    return find.replaceAll(v.substring(0, at), v.substring(at + 2)) == 0
                            ? "Nothing matched." : null;
                }));
        set.add(new OfficeCommand("insert.image", INSERT, "Images", "Picture", FontImage.MATERIAL_IMAGE,
                a -> pickImage()).arg("a file path or storage name", this::imageArg).keywords("photo picture"));
        set.add(new OfficeCommand("insert.video", INSERT, "Media", "Video", FontImage.MATERIAL_MOVIE,
                a -> pickVideo()).arg("a file path or storage name of an mp4, mov or mp3", this::videoArg)
                .keywords("movie clip audio sound media"));
        set.add(new OfficeCommand("insert.table", INSERT, "Tables", "Table", FontImage.MATERIAL_TABLE_CHART, a -> {
            String v = Ask.value("Insert table", "Rows x columns, such as 3x4", "3x3");
            if (v != null) {
                String err = tableArg(v);
                if (err != null) {
                    Ask.tell("Insert table", err);
                }
            }
        }).arg("rows x columns, such as 3x4", this::tableArg));
        set.add(new OfficeCommand("insert.link", INSERT, "Links", "Link", FontImage.MATERIAL_LINK, a -> {
            String v = Ask.value("Insert link", "https://", "https://");
            if (v != null && !"https://".equals(v.trim())) {
                link(v.trim());
            }
        }).arg("the address", v -> {
            if (v == null || v.trim().length() == 0) {
                return "Give the link's address";
            }
            link(v.trim());
            return null;
        }).enabledWhen(() -> view.getTextEditor() != null || selected() instanceof ShapeElement,
                "Select a shape or click into its text").keywords("hyperlink url"));
    }

    private SlideElement selected() {
        int i = view.getSlideIndex();
        String id = view.getSelection();
        return id == null || i < 0 || i >= model.getSlideCount() ? null : model.getSlide(i).find(id);
    }

    private void pickImage() {
        OpenFileRequest req = new OpenFileRequest().title("Insert picture");
        req.addFilter(new FileTypeFilter("Images").extensions("png", "jpg", "jpeg", "gif"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            String err = imageArg(r.getPath());
            if (err != null) {
                Ask.tell("Insert picture", err);
            }
        });
    }

    private void pickVideo() {
        OpenFileRequest req = new OpenFileRequest().title("Insert video");
        req.addFilter(new FileTypeFilter("Video and sound").extensions("mp4", "m4v", "mov", "mp3"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            String err = videoArg(r.getPath());
            if (err != null) {
                Ask.tell("Insert video", err);
            }
        });
    }

    // the MIME type of a clip by its extension, or null for a kind a slide cannot carry
    static String clipType(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        if ("mp4".equalsIgnoreCase(ext) || "m4v".equalsIgnoreCase(ext)) {
            return "video/mp4";
        }
        if ("mov".equalsIgnoreCase(ext)) {
            return "video/quicktime";
        }
        return "mp3".equalsIgnoreCase(ext) ? "audio/mpeg" : null;
    }

    // A clip goes on the slide as a poster, a dark 16:9 card with its name, that plays it when
    // the deck is presented.
    private String videoArg(String name) {
        if (name == null || name.trim().length() == 0) {
            return "Give the video's file path or storage name";
        }
        String n = name.trim();
        String type = clipType(n);
        if (type == null) {
            return "A slide plays mp4, mov and mp3 files";
        }
        byte[] data;
        try {
            if (Storage.getInstance().exists(n)) {
                InputStream in = Storage.getInstance().createInputStream(n);
                try {
                    data = Util.readInputStream(in);
                } finally {
                    in.close();
                }
            } else if (FileSystemStorage.getInstance().exists(n)) {
                data = DocInserts.read(n);
            } else {
                return "No such file: " + n;
            }
        } catch (IOException e) {
            return "That file could not be read.";
        }
        if (data.length == 0) {
            return "That file is empty.";
        }
        byte[] poster = poster(n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1));
        if (poster.length == 0) {
            return "The video's poster could not be made.";
        }
        float sw = model.getPresentation().width;
        float sh = model.getPresentation().height;
        float w = sw * 0.6f;
        float h = w * 9 / 16;
        Picture still = new Picture(model.newId('i'), poster, "image/png", w, h, n);
        Picture clip = new Picture(model.newId('i'), data, type, w, h, null);
        PictureElement e = new PictureElement(model.newId('e'), still, (sw - w) / 2, (sh - h) / 2, w, h)
                .withMedia(clip);
        endText();
        model.addElement(view.getSlideIndex(), e);
        view.setSelection(e.id);
        return null;
    }

    private static byte[] poster(String title) {
        Image img = Image.createImage(640, 360, 0xff1f2430);
        com.codename1.ui.Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        g.setColor(0xc8cdd8);
        com.codename1.ui.Font f = com.codename1.ui.Font.createSystemFont(com.codename1.ui.Font.FACE_SYSTEM,
                com.codename1.ui.Font.STYLE_PLAIN, com.codename1.ui.Font.SIZE_LARGE);
        g.setFont(f);
        g.drawString(title, Math.max(8, (640 - f.stringWidth(title)) / 2), 360 - f.getHeight() - 16);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            com.codename1.ui.util.ImageIO.getImageIO().save(img, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            return new byte[0];
        }
    }

    private String imageArg(String name) {
        if (name == null || name.trim().length() == 0) {
            return "Give the picture's file path or storage name";
        }
        String n = name.trim();
        byte[] data;
        try {
            if (Storage.getInstance().exists(n)) {
                InputStream in = Storage.getInstance().createInputStream(n);
                try {
                    data = Util.readInputStream(in);
                } finally {
                    in.close();
                }
            } else if (FileSystemStorage.getInstance().exists(n)) {
                data = DocInserts.read(n);
            } else {
                return "No such picture: " + n;
            }
            placeImage(data, n);
            return null;
        } catch (IOException | RuntimeException e) {
            return "That file could not be read as a picture.";
        }
    }

    // centered, scaled down to fit two thirds of the slide
    private void placeImage(byte[] data, String name) {
        Image img = Image.createImage(data, 0, data.length);
        float w = Math.max(1, img.getWidth());
        float h = Math.max(1, img.getHeight());
        float sw = model.getPresentation().width;
        float sh = model.getPresentation().height;
        float k = Math.min(1, Math.min(sw * 2 / 3 / w, sh * 2 / 3 / h));
        w *= k;
        h *= k;
        Picture p = new Picture(model.newId('i'), data, DocInserts.mime(name), w, h, null);
        PictureElement e = new PictureElement(model.newId('e'), p, (sw - w) / 2, (sh - h) / 2, w, h);
        endText();
        model.addElement(view.getSlideIndex(), e);
        view.setSelection(e.id);
    }

    private String tableArg(String v) {
        String s = v == null ? "" : v.trim();
        int x = s.indexOf('x') < 0 ? s.indexOf('X') : s.indexOf('x');
        int r = (int) Ask.number(x < 0 ? s : s.substring(0, x), -1);
        int c = (int) Ask.number(x < 0 ? s : s.substring(x + 1), -1);
        if (r < 1 || c < 1 || r > 50 || c > 20) {
            return "Give the size as rows x columns, such as 3x4";
        }
        table(r, c);
        return null;
    }

    private void table(int rows, int columns) {
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        for (int r = 0; r < rows; r++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (int c = 0; c < columns; c++) {
                List<Block> cell = new ArrayList<Block>();
                cell.add(new Paragraph(model.newId('p'), RichText.of("")));
                row.add(cell);
            }
            cells.add(row);
        }
        float sw = model.getPresentation().width;
        float sh = model.getPresentation().height;
        float w = sw * 0.8f;
        float h = Math.min(sh * 0.8f, rows * 32f);
        TableElement e = new TableElement(model.newId('e'), new Table(model.newId('t'), cells, null, 1),
                (sw - w) / 2, (sh - h) / 2, w, h);
        endText();
        model.addElement(view.getSlideIndex(), e);
        view.setSelection(e.id);
    }

    // the selected text, or all of the selected shape's text; a shape with no text gets the
    // address itself as its linked text
    private void link(final String address) {
        if (view.getTextEditor() != null) {
            view.getTextEditor().formatSelection(s -> linked(s, address));
            return;
        }
        SlideElement e = selected();
        if (!(e instanceof ShapeElement)) {
            return;
        }
        ShapeElement s = (ShapeElement) e;
        List<Block> blocks = new ArrayList<Block>();
        if (s.text == null || s.text.plainText().length() == 0) {
            blocks.add(new Paragraph(model.newId('p'), RichText.of(address, linked(TextStyle.DEFAULT, address))));
        } else {
            for (Block b : s.text.blocks) {
                blocks.add(b instanceof Paragraph ? linkParagraph((Paragraph) b, address) : b);
            }
        }
        model.setText(view.getSlideIndex(), s.id, blocks);
        view.setSelection(s.id);
    }

    private static Paragraph linkParagraph(Paragraph p, String address) {
        RichText.Builder b = new RichText.Builder();
        for (int i = 0; i < p.text.runCount(); i++) {
            if (p.text.runObject(i) != null) {
                b.append(p.text.runObject(i), p.text.runStyle(i));
            } else {
                b.append(p.text.runText(i), linked(p.text.runStyle(i), address));
            }
        }
        return p.withText(b.build());
    }

    private static TextStyle linked(TextStyle s, String address) {
        return s.withLink(address).withUnderline(true).withColor(LINK_COLOR);
    }

    private void endText() {
        if (view.getTextEditor() != null) {
            view.endTextEdit();
        }
    }
}
