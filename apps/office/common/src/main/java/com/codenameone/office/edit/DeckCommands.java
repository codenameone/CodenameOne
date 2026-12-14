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

import com.codename1.presentation.Build;
import com.codename1.presentation.Fill;
import com.codename1.presentation.GroupElement;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.Transition;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The deck's commands beyond adding slides and shapes: ordering and hiding slides, their
/// backgrounds and transitions, and the selected element's clipboard, look and place. Every
/// change is one step of the deck's undo.
final class DeckCommands {
    private static final String SLIDES = "Slides";
    private static final String SHAPE = "Shape";
    private static final String ARRANGE = "Arrange";
    private static final String NO_SHAPE = "Select a shape first";

    // the copied element, kept for paste across slides and decks of this app
    private static SlideElement clipboard;

    private final SlideView view;
    private final PresentationModel model;
    // the docked inspector the transition and animation commands open, or null
    private DeckInspector inspector;

    // whether the speaker notes are under the slide; the view's own preferred height is kept to
    // restore them, since Component.setHidden would forget it
    private boolean notesShown = true;
    private int notesHeight;

    private DeckCommands(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
        // Keynote opens a deck with the presenter notes closed and the slide fitted to the
        // whole canvas; shown by default, the empty notes page sat under every slide as a
        // stray white sheet. View > Speaker notes opens them.
        //
        // The notes are one continuous sheet the pane's width, as in Keynote's presenter notes.
        // Laid out as a letter page fitted to the width, the page's inch of top margin was
        // taller than the pane: the notes opened as a blank white strip, and showed only once a
        // click put the caret in them and scrolled the text into view.
        view.getNotesView().setReflow(true);
        showNotes(false);
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the deck's commands
    /// - `view`: the deck's view
    /// - `model`: the deck
    static void register(CommandSet set, SlideView view, PresentationModel model) {
        register(set, view, model, null);
    }

    /// Adds the commands to a set; Transition and Add animation open the inspector's
    /// Animate pane instead of a menu of choices.
    ///
    /// #### Parameters
    ///
    /// - `set`: the deck's commands
    /// - `view`: the deck's view
    /// - `model`: the deck
    /// - `inspector`: the deck's inspector, or null
    static void register(CommandSet set, SlideView view, PresentationModel model, DeckInspector inspector) {
        DeckCommands c = new DeckCommands(view, model);
        c.inspector = inspector;
        c.add(set);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check shape = () -> selected() != null;
        OfficeCommand.Check styled = () -> selected() instanceof ShapeElement;
        OfficeCommand.Check filled = () -> selected() instanceof ShapeElement
                && ((ShapeElement) selected()).fill != null && ((ShapeElement) selected()).fill.isVisible();
        set.add(new OfficeCommand("slide.moveUp", SLIDES, SLIDES, "Move slide up", FontImage.MATERIAL_ARROW_UPWARD,
                a -> moveSlide(-1)).enabledWhen(() -> view.getSlideIndex() > 0, "This is the first slide"));
        set.add(new OfficeCommand("slide.moveDown", SLIDES, SLIDES, "Move slide down",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> moveSlide(1))
                .enabledWhen(() -> view.getSlideIndex() < model.getSlideCount() - 1, "This is the last slide"));
        set.add(new OfficeCommand("slide.moveTo", SLIDES, SLIDES, "Move slide to",
                FontImage.MATERIAL_SWAP_VERT, a -> {
                    String err = moveTo(Ask.value("Move slide to", "Slide and position, such as 4 3, or 4 end", null));
                    if (err != null) {
                        Ask.tell("Move slide to", err);
                    }
                }).hide().arg("slide and position, such as 4 3, or 4 end", this::moveTo));
        set.add(new OfficeCommand("slide.hide", SLIDES, SLIDES, "Hide slide", FontImage.MATERIAL_VISIBILITY_OFF,
                a -> model.setSlide(view.getSlideIndex(), slide().withHidden(!slide().hidden)))
                .on(() -> slide() != null && slide().hidden).keywords("skip show"));
        set.add(new OfficeCommand("slide.presentFromStart", SLIDES, "Show", "Present from the start",
                FontImage.MATERIAL_SLIDESHOW, a -> ToolStrips.present(model)));
        set.add(new OfficeCommand("slide.background", "Design", "Slide", "Background",
                FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> palette(a, "Background", c -> model.setSlide(
                        view.getSlideIndex(), slide().withBackground(c < 0 ? null : Fill.solid(c)))))
                .arg("a colour name or #rrggbb", v -> colorArg(v, c -> model.setSlide(view.getSlideIndex(),
                        slide().withBackground(c < 0 ? null : Fill.solid(c))))));
        set.add(new OfficeCommand("slide.transition", "Transitions", "Transition", "Transition",
                FontImage.MATERIAL_MOVIE, a -> openTransition(a))
                .arg("an effect: none, fade, push, cube, flip, page-flip, doorway, ...", this::transitionArg));
        set.add(new OfficeCommand("slide.notes", SLIDES, "Notes", "Speaker notes", FontImage.MATERIAL_SPEAKER_NOTES,
                a -> {
                    String v = Ask.value("Speaker notes", "Notes for this slide", notesText());
                    if (v != null) {
                        setNotes(v);
                    }
                }).arg("the notes", v -> {
                    setNotes(v);
                    return null;
                }));

        set.add(new OfficeCommand("edit.copy", "Home", "Clipboard", "Copy", FontImage.MATERIAL_CONTENT_COPY,
                a -> copy(selected())).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("edit.cut", "Home", "Clipboard", "Cut", FontImage.MATERIAL_CONTENT_CUT,
                a -> {
                    copy(selected());
                    view.deleteSelection();
                }).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("edit.paste", "Home", "Clipboard", "Paste", FontImage.MATERIAL_CONTENT_PASTE,
                a -> paste(clipboard, 0)).enabledWhen(() -> clipboard != null, "Nothing is copied"));
        set.add(new OfficeCommand("edit.duplicate", "Home", "Clipboard", "Duplicate", FontImage.MATERIAL_LIBRARY_ADD,
                a -> paste(selected(), 12)).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("edit.delete", "Home", "Clipboard", "Delete", FontImage.MATERIAL_DELETE,
                a -> view.deleteSelection()).enabledWhen(shape, NO_SHAPE));

        set.add(new OfficeCommand("insert.line", "Insert", "Shapes", "Line", FontImage.MATERIAL_HORIZONTAL_RULE,
                a -> addLine(false)));
        set.add(new OfficeCommand("insert.arrow", "Insert", "Shapes", "Arrow", FontImage.MATERIAL_ARROW_RIGHT_ALT,
                a -> addLine(true)));

        set.add(new OfficeCommand("shape.fill", SHAPE, "Style", "Fill", FontImage.MATERIAL_FORMAT_COLOR_FILL,
                a -> palette(a, "Fill", c -> fill(c)))
                .arg("a colour name or #rrggbb", v -> colorArg(v, this::fill))
                .enabledWhen(styled, "Select a shape; a picture has no fill"));
        set.add(new OfficeCommand("shape.outline", SHAPE, "Style", "Outline", FontImage.MATERIAL_BORDER_COLOR,
                a -> palette(a, "Outline", c -> outline(c)))
                .arg("a colour name or #rrggbb", v -> colorArg(v, this::outline))
                .enabledWhen(styled, "Select a shape; a picture has no outline"));
        set.add(new OfficeCommand("shape.opacity", SHAPE, "Style", "Opacity", FontImage.MATERIAL_OPACITY,
                a -> choose(a, "Opacity", OPACITY_NAMES, i -> opacity(OPACITY[i])))
                .arg("a percentage such as 50", this::opacityArg)
                .enabledWhen(filled, "Opacity is the fill's; give the shape a fill first"));
        set.add(new OfficeCommand("shape.rotate", ARRANGE, "Rotate", "Rotate right 90 degrees",
                FontImage.MATERIAL_ROTATE_RIGHT, a -> rotate(90))
                .arg("degrees, such as 45", this::rotateArg).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("shape.flip", ARRANGE, "Rotate", "Flip horizontally", FontImage.MATERIAL_FLIP,
                a -> flip()).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("shape.shadow", ARRANGE, "Picture", "Shadow", FontImage.MATERIAL_LAYERS,
                a -> {
                    SlideElement e = selected();
                    if (e instanceof ShapeElement) {
                        replace(((ShapeElement) e).withShadow(!((ShapeElement) e).isShadow()));
                    }
                }).on(() -> selected() instanceof ShapeElement && ((ShapeElement) selected()).isShadow())
                .enabledWhen(() -> selected() instanceof ShapeElement, "Select a shape first")
                .keywords("drop shadow effect depth"));
        set.add(new OfficeCommand("shape.crop", ARRANGE, "Picture", "Crop picture", FontImage.MATERIAL_CROP,
                a -> chooseCrop(a)).arg("percent cut from each side: left top right bottom, or one for all",
                this::cropArg).enabledWhen(() -> selected() instanceof PictureElement, "Select a picture first")
                .keywords("trim cut image"));

        set.add(new OfficeCommand("arrange.forward", ARRANGE, "Order", "Bring forward",
                FontImage.MATERIAL_ARROW_UPWARD, a -> step(1)).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("arrange.backward", ARRANGE, "Order", "Send backward",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> step(-1)).enabledWhen(shape, NO_SHAPE));
        set.add(new OfficeCommand("arrange.align", ARRANGE, "Align", "Align on the slide",
                FontImage.MATERIAL_ALIGN_HORIZONTAL_CENTER, a -> choose(a, "Align", ALIGN_NAMES, this::align))
                .arg("left, center, right, top, middle or bottom", this::alignArg).enabledWhen(shape, NO_SHAPE));
        addArrange(set);
        addText(set);
        addAnimation(set, shape);
        set.add(new OfficeCommand("slide.size", "Design", "Customize", "Slide size", FontImage.MATERIAL_ASPECT_RATIO,
                a -> choose(a, "Slide size", SIZE_NAMES, i -> resize(SIZES[i][0], SIZES[i][1])))
                .arg("widescreen or standard", v -> {
                    for (int i = 0; i < SIZE_WORDS.length; i++) {
                        if (SIZE_WORDS[i].equalsIgnoreCase(v == null ? "" : v.trim())) {
                            resize(SIZES[i][0], SIZES[i][1]);
                            return null;
                        }
                    }
                    return "A slide size is widescreen or standard";
                }).keywords("aspect ratio 16:9 4:3 page setup"));
        set.add(new OfficeCommand("view.notes", "View", "Show", "Speaker notes", FontImage.MATERIAL_NOTES,
                a -> showNotes(!notesShown)).on(() -> notesShown));
        set.add(new OfficeCommand("view.zoomIn", "View", "Zoom", "Zoom in", FontImage.MATERIAL_ZOOM_IN,
                a -> {
                    view.setZoom(view.getZoom() * 1.25f);
                    com.codenameone.office.ui.ZoomControl.refresh(view);
                })
                .enabledWhen(() -> view.getZoom() < 3.99f, "The slide is as large as it goes").keywords("bigger magnify"));
        set.add(new OfficeCommand("view.zoomOut", "View", "Zoom", "Zoom out", FontImage.MATERIAL_ZOOM_OUT,
                a -> {
                    view.setZoom(view.getZoom() * 0.8f);
                    com.codenameone.office.ui.ZoomControl.refresh(view);
                })
                .enabledWhen(() -> view.getZoom() > 0.26f, "The slide is as small as it goes").keywords("smaller fit"));
        new com.codenameone.office.ui.ZoomControl(view).register(set);
        set.add(new OfficeCommand("view.grid", "View", "Show", "Grid", FontImage.MATERIAL_GRID_ON,
                a -> view.setGrid(view.getGrid() > 0 ? 0 : 18)).on(() -> view.getGrid() > 0)
                .keywords("snap align"));
        set.add(new OfficeCommand("view.sorter", "View", "Show", "Slide sorter", FontImage.MATERIAL_GRID_VIEW,
                a -> view.setSorterShown(!view.isSorterShown())).on(view::isSorterShown)
                .keywords("overview reorder thumbnails"));
        set.add(new OfficeCommand("view.guides", "View", "Show", "Guides", FontImage.MATERIAL_STRAIGHTEN,
                a -> view.setGuides(!view.isGuides())).on(view::isGuides).keywords("smart snap align"));
    }

    private void showNotes(boolean show) {
        Component n = view.getNotesView();
        if (!show && notesShown) {
            notesHeight = n.getPreferredH();
        }
        notesShown = show;
        n.setVisible(show);
        n.setPreferredH(show ? notesHeight : 0);
        view.revalidate();
    }

    private static final String[] SIZE_NAMES = {"Widescreen (16:9)", "Standard (4:3)"};
    private static final String[] SIZE_WORDS = {"widescreen", "standard"};
    private static final float[][] SIZES = {{960, 540}, {720, 540}};

    // every element keeps its place and size relative to the slide, as one undo step
    private void resize(float w, float h) {
        com.codename1.presentation.Presentation p = model.getPresentation();
        if (Float.compare(p.width, w) == 0 && Float.compare(p.height, h) == 0) {
            return;
        }
        float sx = w / p.width;
        float sy = h / p.height;
        java.util.List<Slide> slides = new java.util.ArrayList<Slide>();
        for (Slide s : p.slides) {
            java.util.List<SlideElement> els = new java.util.ArrayList<SlideElement>();
            for (SlideElement e : s.elements) {
                els.add(e.withBounds(e.x * sx, e.y * sy, e.width * sx, e.height * sy));
            }
            slides.add(s.withElements(els));
        }
        model.setPresentation(p.withSize(w, h).withSlides(slides));
    }

    private static final String[] EFFECTS = {Build.APPEAR, Build.FADE, Build.FLY, Build.ZOOM, Build.WIPE};
    private static final String[] EFFECT_NAMES = {"Appear", "Fade", "Fly in", "Zoom", "Wipe"};

    private void addAnimation(CommandSet set, OfficeCommand.Check shape) {
        set.add(new OfficeCommand("animate.add", "Animations", "Animation", "Add animation",
                FontImage.MATERIAL_AUTO_AWESOME, a -> {
                    if (inspector != null) {
                        inspector.show(DeckInspector.ANIMATE, DeckInspector.BUILD_IN);
                    } else {
                        choose(a, "Animation", EFFECT_NAMES, i -> animate(EFFECTS[i]));
                    }
                })
                .arg("appear, fade, fly, zoom or wipe", v -> {
                    for (String e : EFFECTS) {
                        if (e.equalsIgnoreCase(v == null ? "" : v.trim())) {
                            animate(e);
                            return null;
                        }
                    }
                    return "An animation is appear, fade, fly, zoom or wipe";
                }).enabledWhen(shape, NO_SHAPE).keywords("build effect entrance"));
        set.add(new OfficeCommand("animate.remove", "Animations", "Animation", "Remove animation",
                FontImage.MATERIAL_CLEAR, a -> unanimate()).enabledWhen(() -> buildAt() >= 0, "It has no animation"));
        set.add(new OfficeCommand("animate.order", "Animations", "Timing", "Animate earlier",
                FontImage.MATERIAL_ARROW_UPWARD, a -> earlier()).enabledWhen(() -> buildAt() > 0,
                        "It already animates first"));
    }

    // the selected element's entrance in the slide's builds, or -1
    private int buildAt() {
        SlideElement e = selected();
        Slide s = slide();
        if (e == null || s == null) {
            return -1;
        }
        for (int i = 0; i < s.builds.size(); i++) {
            if (e.id.equals(s.builds.get(i).elementId)) {
                return i;
            }
        }
        return -1;
    }

    // one entrance per element: a second choice replaces the first in its place
    private void animate(String effect) {
        SlideElement e = selected();
        if (e == null) {
            return;
        }
        Build b = new Build(e.id, Build.ENTRANCE, effect, Build.ON_CLICK, 500, 0, Transition.FROM_BOTTOM);
        java.util.List<Build> l = new java.util.ArrayList<Build>(slide().builds);
        int at = buildAt();
        if (at < 0) {
            l.add(b);
        } else {
            l.set(at, b);
        }
        model.setSlide(view.getSlideIndex(), slide().withBuilds(l));
    }

    private void unanimate() {
        int at = buildAt();
        if (at >= 0) {
            java.util.List<Build> l = new java.util.ArrayList<Build>(slide().builds);
            l.remove(at);
            model.setSlide(view.getSlideIndex(), slide().withBuilds(l));
        }
    }

    private void earlier() {
        int at = buildAt();
        if (at > 0) {
            java.util.List<Build> l = new java.util.ArrayList<Build>(slide().builds);
            l.add(at - 1, l.remove(at));
            model.setSlide(view.getSlideIndex(), slide().withBuilds(l));
        }
    }

    private static void copy(SlideElement e) {
        clipboard = e;
    }

    private void addText(CommandSet set) {
        OfficeCommand.Check text = () -> view.getTextEditor() != null || selected() instanceof ShapeElement;
        String noText = "Select a shape or click into its text";
        set.add(new OfficeCommand("format.bold", "Home", "Font", "Bold", FontImage.MATERIAL_FORMAT_BOLD,
                a -> text(v -> DocFormat.toggle(v, DocFormat.BOLD))).enabledWhen(text, noText));
        set.add(new OfficeCommand("format.italic", "Home", "Font", "Italic", FontImage.MATERIAL_FORMAT_ITALIC,
                a -> text(v -> DocFormat.toggle(v, DocFormat.ITALIC))).enabledWhen(text, noText));
        set.add(new OfficeCommand("format.underline", "Home", "Font", "Underline",
                FontImage.MATERIAL_FORMAT_UNDERLINED, a -> text(v -> DocFormat.toggle(v, DocFormat.UNDERLINE)))
                .enabledWhen(text, noText));
        set.add(new OfficeCommand("format.font", "Home", "Font", "Font", FontImage.MATERIAL_FONT_DOWNLOAD,
                a -> choose(a, "Font", DocHome.FONTS, i -> text(v -> new DocHome(v, null).setFont(DocHome.FONTS[i]))))
                .arg("a font name", f -> {
                    text(v -> new DocHome(v, null).setFont(f.trim()));
                    return null;
                }).enabledWhen(text, noText));
        String[] sizes = new String[DocHome.SIZES.length];
        for (int i = 0; i < sizes.length; i++) {
            sizes[i] = DocHome.sizeLabel(DocHome.SIZES[i]);
        }
        set.add(new OfficeCommand("format.size", "Home", "Font", "Font size", FontImage.MATERIAL_FORMAT_SIZE,
                a -> choose(a, "Font size", sizes, i -> text(v -> new DocHome(v, null).setSize(DocHome.SIZES[i]))))
                .arg("a size in points", f -> {
                    float n = Ask.number(f, -1);
                    if (n <= 0 || n > 1638) {
                        return "Not a font size: " + f;
                    }
                    text(v -> new DocHome(v, null).setSize(n));
                    return null;
                }).enabledWhen(text, noText));
        set.add(new OfficeCommand("format.color", "Home", "Font", "Font color", FontImage.MATERIAL_FORMAT_COLOR_TEXT,
                a -> choose(a, "Font color", DocHome.COLOR_NAMES, i -> textColor(DocHome.COLORS[i])))
                .arg("a colour name or #rrggbb", v -> colorArg(v, c -> textColor(c < 0 ? DocHome.COLORS[0] : c)))
                .enabledWhen(text, noText));
        align(set, "format.alignLeft", "Align left", FontImage.MATERIAL_FORMAT_ALIGN_LEFT, Paragraph.LEFT, text);
        align(set, "format.alignCenter", "Center", FontImage.MATERIAL_FORMAT_ALIGN_CENTER, Paragraph.CENTER, text);
        align(set, "format.alignRight", "Align right", FontImage.MATERIAL_FORMAT_ALIGN_RIGHT, Paragraph.RIGHT, text);
        set.add(new OfficeCommand("format.bullets", "Home", "Paragraph", "Bullets",
                FontImage.MATERIAL_FORMAT_LIST_BULLETED, a -> text(v -> DocFormat.toggleList(v, Paragraph.BULLET)))
                .enabledWhen(text, noText));
        set.add(new OfficeCommand("format.numbering", "Home", "Paragraph", "Numbering",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> text(v -> DocFormat.toggleList(v, Paragraph.NUMBERED)))
                .enabledWhen(text, noText));
        final float[] spacing = {1, 1.15f, 1.5f, 2};
        set.add(new OfficeCommand("format.lineSpacing", "Home", "Paragraph", "Line spacing",
                FontImage.MATERIAL_FORMAT_LINE_SPACING, a -> choose(a, "Line spacing",
                        new String[] {"1.0", "1.15", "1.5", "2.0"}, i -> lineSpacing(spacing[i])))
                .arg("a multiple of a line, such as 1.5", f -> {
                    float n = Ask.number(f, -1);
                    if (n <= 0 || n > 10) {
                        return "Not a line spacing: " + f;
                    }
                    lineSpacing(n);
                    return null;
                }).enabledWhen(text, noText));
    }

    private void align(CommandSet set, String id, String label, char icon, final String how,
            OfficeCommand.Check text) {
        set.add(new OfficeCommand(id, "Home", "Paragraph", label, icon, a -> text(v -> DocFormat.setAlign(v, how)))
                .enabledWhen(text, "Select a shape or click into its text"));
    }

    private void textColor(final int c) {
        text(v -> v.formatSelection(st -> st.withColor(c)));
    }

    private void lineSpacing(final float f) {
        text(v -> v.formatParagraphs(p -> p.withSpacing(p.before, p.after, f)));
    }

    private interface OnText {
        void on(DocumentView v);
    }

    // into the text being edited, or else all of the selected shape's text as one step
    private void text(OnText change) {
        DocumentView v = view.getTextEditor();
        if (v != null) {
            change.on(v);
            return;
        }
        SlideElement e = selected();
        if (e == null) {
            return;
        }
        model.beginGroup();
        if (!view.beginTextEdit(e.id)) {
            model.endGroup();
            return;
        }
        try {
            v = view.getTextEditor();
            v.selectAll();
            change.on(v);
        } finally {
            view.endTextEdit();
            model.endGroup();
        }
        view.setSelection(e.id);
    }

    private interface Pick {
        void at(int index);
    }

    interface Color {
        void set(int color);
    }

    private static void choose(Component anchor, String title, String[] names, final Pick pick) {
        Runnable[] acts = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final int at = i;
            acts[i] = () -> pick.at(at);
        }
        Ask.choose(anchor, title, names, -1, acts);
    }

    // "None" first, then the document colours; -1 is none
    private static final String[] COLOR_NAMES;

    static {
        COLOR_NAMES = new String[DocHome.COLOR_NAMES.length];
        COLOR_NAMES[0] = "None";
        System.arraycopy(DocHome.COLOR_NAMES, 1, COLOR_NAMES, 1, COLOR_NAMES.length - 1);
    }

    private static void palette(Component anchor, String title, final Color color) {
        choose(anchor, title, COLOR_NAMES, i -> color.set(i == 0 ? -1 : DocHome.COLORS[i]));
    }

    // the colour names a picker offers, "None" first
    static String[] colorNames() {
        String[] out = new String[COLOR_NAMES.length];
        System.arraycopy(COLOR_NAMES, 0, out, 0, out.length);
        return out;
    }

    static String colorArg(String v, Color color) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < COLOR_NAMES.length; i++) {
            if (COLOR_NAMES[i].equalsIgnoreCase(t)) {
                color.set(i == 0 ? -1 : DocHome.COLORS[i]);
                return null;
            }
        }
        int c = DocHome.parseColor(t);
        if (c < 0) {
            return "Not a colour: " + v;
        }
        color.set(c);
        return null;
    }

    private Slide slide() {
        int i = view.getSlideIndex();
        return i < 0 || i >= model.getSlideCount() ? null : model.getSlide(i);
    }

    private SlideElement selected() {
        Slide s = slide();
        String id = view.getSelection();
        return s == null || id == null ? null : s.find(id);
    }

    /// Moves a slide to a position, both counted from 1; "end" is the last position.
    /// What voice's "move slide 4 after 2" runs.
    private String moveTo(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        int space = t.indexOf(' ');
        int count = model.getSlideCount();
        int from = space < 0 ? -1 : (int) Ask.number(t.substring(0, space), -1);
        String rest = space < 0 ? "" : t.substring(space + 1).trim();
        int to = "end".equalsIgnoreCase(rest) ? count : (int) Ask.number(rest, -1);
        if (from < 1 || from > count || to < 1 || to > count) {
            return "Give a slide and a position between 1 and " + count;
        }
        model.moveSlide(from - 1, to - 1);
        view.setSlideIndex(to - 1);
        return null;
    }

    private void moveSlide(int delta) {
        int from = view.getSlideIndex();
        int to = from + delta;
        if (to < 0 || to >= model.getSlideCount()) {
            return;
        }
        model.moveSlide(from, to);
        view.setSlideIndex(to);
    }

    private static final String[] TRANSITIONS = Transition.types();
    private static final String[] TRANSITION_NAMES = Transition.names();

    // the slide's transition is the Animate pane's, with nothing selected, as in Keynote
    private void openTransition(Component anchor) {
        if (inspector == null) {
            chooseTransition(anchor);
            return;
        }
        if (view.getSelection() != null) {
            view.setSelection(null);
        }
        inspector.show(DeckInspector.ANIMATE, DeckInspector.TRANSITION);
    }

    private void chooseTransition(Component anchor) {
        choose(anchor, "Transition", TRANSITION_NAMES, i -> transition(TRANSITIONS[i]));
    }

    private String transitionArg(String v) {
        for (String t : TRANSITIONS) {
            if (t.equalsIgnoreCase(v == null ? "" : v.trim())) {
                transition(t);
                return null;
            }
        }
        StringBuilder b = new StringBuilder("A transition is one of:");
        for (String t : TRANSITIONS) {
            b.append(' ').append(t);
        }
        return b.toString();
    }

    private void transition(String type) {
        model.setTransition(view.getSlideIndex(),
                Transition.NONE.equals(type) ? Transition.DEFAULT : Transition.of(type, 500));
    }

    private String notesText() {
        Slide s = slide();
        if (s == null || s.notes == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (com.codename1.wordprocessing.Block block : s.notes) {
            if (block instanceof Paragraph) {
                if (b.length() > 0) {
                    b.append('\n');
                }
                b.append(((Paragraph) block).plainText());
            }
        }
        return b.toString();
    }

    private void setNotes(String text) {
        java.util.ArrayList<com.codename1.wordprocessing.Block> blocks =
                new java.util.ArrayList<com.codename1.wordprocessing.Block>();
        int start = 0;
        String t = text == null ? "" : text;
        while (true) {
            int nl = t.indexOf('\n', start);
            blocks.add(new Paragraph(model.newId('n'),
                    com.codename1.wordprocessing.RichText.of(nl < 0 ? t.substring(start) : t.substring(start, nl))));
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        model.setNotes(view.getSlideIndex(), blocks);
    }

    // a copy with an id of its own, offset so it does not hide the original
    private void paste(SlideElement e, float offset) {
        if (e == null || slide() == null) {
            return;
        }
        SlideElement copy = e.withId(model.newId('e')).withBounds(e.x + offset, e.y + offset, e.width, e.height);
        model.addElement(view.getSlideIndex(), copy);
        view.setSelection(copy.id);
    }

    private void addLine(boolean arrow) {
        float w = model.getPresentation().width;
        float h = model.getPresentation().height;
        ShapeElement line = ShapeElement.line(model.newId('e'), w * 0.3f, h / 2, w * 0.7f, h / 2,
                arrow ? new LineStyle(0x202833, 2).withArrows(LineStyle.ARROW_NONE, LineStyle.ARROW_TRIANGLE)
                        : new LineStyle(0x202833, 2));
        model.addElement(view.getSlideIndex(), line);
        view.setSelection(line.id);
    }

    private static final String[] CROPS = {"None", "10% all round", "Widescreen 16:9", "Standard 4:3", "Square"};

    private void chooseCrop(Component anchor) {
        Runnable[] acts = new Runnable[CROPS.length];
        for (int i = 0; i < CROPS.length; i++) {
            final int k = i;
            acts[i] = () -> cropPreset(k);
        }
        Ask.choose(anchor, "Crop picture", CROPS, -1, acts);
    }

    // a preset keeps the picture's middle; an aspect crop cuts the longer way only
    private void cropPreset(int k) {
        SlideElement e = selected();
        if (!(e instanceof PictureElement)) {
            return;
        }
        PictureElement p = (PictureElement) e;
        if (k == 0) {
            replace(p.withCrop(0, 0, 0, 0));
        } else if (k == 1) {
            replace(p.withCrop(0.1f, 0.1f, 0.1f, 0.1f));
        } else {
            float want = k == 2 ? 16f / 9f : k == 3 ? 4f / 3f : 1f;
            float have = p.width / Math.max(1f, p.height);
            if (have > want) {
                float cut = (1 - want / have) / 2;
                replace(p.withCrop(cut, 0, cut, 0).withBounds(p.x + p.width * cut, p.y, p.width * (1 - 2 * cut), p.height));
            } else {
                float cut = (1 - have / want) / 2;
                replace(p.withCrop(0, cut, 0, cut).withBounds(p.x, p.y + p.height * cut, p.width, p.height * (1 - 2 * cut)));
            }
        }
    }

    private String cropArg(String v) {
        SlideElement e = selected();
        if (!(e instanceof PictureElement)) {
            return "Select a picture first";
        }
        String[] parts = Words.of(v);
        if (parts.length != 1 && parts.length != 4) {
            return "Give one percentage, or four: left top right bottom";
        }
        float[] f = new float[4];
        try {
            for (int i = 0; i < 4; i++) {
                String t = parts[parts.length == 1 ? 0 : i];
                if (t.endsWith("%")) {
                    t = t.substring(0, t.length() - 1);
                }
                f[i] = Float.parseFloat(t) / 100f;
            }
        } catch (NumberFormatException bad) {
            return "Not a percentage: " + v;
        }
        if (f[0] < 0 || f[1] < 0 || f[2] < 0 || f[3] < 0 || f[0] + f[2] >= 1 || f[1] + f[3] >= 1) {
            return "A crop leaves some of the picture";
        }
        replace(((PictureElement) e).withCrop(f[0], f[1], f[2], f[3]));
        return null;
    }

    private void replace(SlideElement e) {
        model.replaceElement(view.getSlideIndex(), e);
    }

    private void fill(int c) {
        SlideElement e = selected();
        if (e instanceof ShapeElement) {
            replace(((ShapeElement) e).withFill(c < 0 ? Fill.NO_FILL : Fill.solid(c)));
        }
    }

    private void outline(int c) {
        SlideElement e = selected();
        if (e instanceof ShapeElement) {
            ShapeElement s = (ShapeElement) e;
            float width = s.line != null && s.line.isVisible() ? s.line.width : 1.5f;
            replace(s.withLine(c < 0 ? LineStyle.NONE : new LineStyle(c, width)
                    .withArrows(s.line == null ? LineStyle.ARROW_NONE : s.line.head,
                            s.line == null ? LineStyle.ARROW_NONE : s.line.tail)));
        }
    }

    private static final float[] OPACITY = {1f, 0.75f, 0.5f, 0.25f};
    private static final String[] OPACITY_NAMES = {"100%", "75%", "50%", "25%"};

    private String opacityArg(String v) {
        String t = v == null ? "" : v.trim();
        if (t.endsWith("%")) {
            t = t.substring(0, t.length() - 1);
        }
        try {
            double p = Double.parseDouble(t);
            if (p < 0 || p > 100) {
                return "Opacity is between 0 and 100";
            }
            opacity((float) (p / 100));
            return null;
        } catch (NumberFormatException bad) {
            return "Not a percentage: " + v;
        }
    }

    private void opacity(float alpha) {
        SlideElement e = selected();
        if (e instanceof ShapeElement) {
            ShapeElement s = (ShapeElement) e;
            Fill f = s.fill == null || !s.fill.isVisible() ? s.fill : s.fill.withAlpha(alpha);
            if (f != null) {
                replace(s.withFill(f));
            }
        }
    }

    private void rotate(float degrees) {
        SlideElement e = selected();
        if (e != null) {
            float r = (e.rotation + degrees) % 360;
            model.setRotation(view.getSlideIndex(), e.id, r < 0 ? r + 360 : r);
        }
    }

    private String rotateArg(String v) {
        try {
            SlideElement e = selected();
            if (e == null) {
                return NO_SHAPE;
            }
            float r = (float) Double.parseDouble(v.trim()) % 360;
            model.setRotation(view.getSlideIndex(), e.id, r < 0 ? r + 360 : r);
            return null;
        } catch (NumberFormatException bad) {
            return "Not an angle: " + v;
        }
    }

    private void flip() {
        SlideElement e = selected();
        if (e != null) {
            replace(e.withTransform(e.x, e.y, e.width, e.height, e.rotation, !e.flipH, e.flipV));
        }
    }

    private void step(int delta) {
        SlideElement e = selected();
        Slide s = slide();
        if (e == null || s == null) {
            return;
        }
        int at = s.indexOf(e.id) + delta;
        if (at >= 0 && at < s.elements.size()) {
            model.moveElement(view.getSlideIndex(), e.id, at);
        }
    }

    private void addArrange(CommandSet set) {
        set.add(new OfficeCommand("edit.selectAll", "Home", "Editing", "Select all", FontImage.MATERIAL_SELECT_ALL,
                a -> view.selectAll()).enabledWhen(() -> slide() != null && !slide().elements.isEmpty(),
                "The slide is empty").keywords("select everything"));
        set.add(new OfficeCommand("arrange.distribute", ARRANGE, "Align", "Distribute",
                FontImage.MATERIAL_VIEW_WEEK, a -> choose(a, "Distribute", DISTRIBUTE_NAMES, i -> distribute(i == 0)))
                .arg("horizontally or vertically", this::distributeArg)
                .enabledWhen(() -> view.getSelectedIds().size() >= 3, "Select three or more shapes")
                .keywords("space evenly"));
        set.add(new OfficeCommand("arrange.group", ARRANGE, "Group", "Group", FontImage.MATERIAL_GROUP_WORK,
                a -> group()).enabledWhen(() -> view.getSelectedIds().size() >= 2, "Select two or more shapes"));
        set.add(new OfficeCommand("arrange.ungroup", ARRANGE, "Group", "Ungroup", FontImage.MATERIAL_LAYERS_CLEAR,
                a -> ungroup()).enabledWhen(() -> selected() instanceof GroupElement, "Select a group"));
        set.add(new OfficeCommand("arrange.lock", ARRANGE, "Group", "Lock", FontImage.MATERIAL_LOCK,
                a -> toggleLock()).on(() -> selected() != null && selected().isLocked())
                .enabledWhen(() -> selected() != null, NO_SHAPE).keywords("unlock pin protect"));
    }

    private static final String[] DISTRIBUTE_NAMES = {"Horizontally", "Vertically"};

    private String distributeArg(String v) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < DISTRIBUTE_NAMES.length; i++) {
            if (DISTRIBUTE_NAMES[i].equalsIgnoreCase(t)) {
                return distribute(i == 0) ? null : "Select three or more unlocked shapes";
            }
        }
        return "Distribute is horizontally or vertically";
    }

    private boolean distribute(boolean horizontal) {
        return model.distribute(view.getSlideIndex(), view.getSelectedIds(), horizontal);
    }

    private void group() {
        String id = model.newId('g');
        if (model.group(view.getSlideIndex(), view.getSelectedIds(), id)) {
            view.setSelection(id);
        }
    }

    private void ungroup() {
        SlideElement e = selected();
        java.util.List<String> kids = e == null ? null : model.ungroup(view.getSlideIndex(), e.id);
        if (kids != null) {
            view.setSelectedIds(kids);
        }
    }

    // locks or unlocks every selected element together, as one undo step
    private void toggleLock() {
        SlideElement e = selected();
        if (e == null) {
            return;
        }
        boolean lock = !e.isLocked();
        int at = view.getSlideIndex();
        model.beginGroup();
        try {
            for (String id : view.getSelectedIds()) {
                model.setLocked(at, id, lock);
            }
        } finally {
            model.endGroup();
        }
    }

    private static final String[] ALIGN_NAMES = {"Left", "Center", "Right", "Top", "Middle", "Bottom"};

    private String alignArg(String v) {
        for (int i = 0; i < ALIGN_NAMES.length; i++) {
            if (ALIGN_NAMES[i].equalsIgnoreCase(v == null ? "" : v.trim())) {
                align(i);
                return null;
            }
        }
        return "Align is left, center, right, top, middle or bottom";
    }

    // to the slide's edges or centre
    private void align(int how) {
        SlideElement e = selected();
        if (e == null) {
            return;
        }
        float w = model.getPresentation().width;
        float h = model.getPresentation().height;
        float x = e.x;
        float y = e.y;
        switch (how) {
            case 0:
                x = 0;
                break;
            case 1:
                x = (w - e.width) / 2;
                break;
            case 2:
                x = w - e.width;
                break;
            case 3:
                y = 0;
                break;
            case 4:
                y = (h - e.height) / 2;
                break;
            default:
                y = h - e.height;
                break;
        }
        model.setBounds(view.getSlideIndex(), e.id, x, y, e.width, e.height);
    }
}
