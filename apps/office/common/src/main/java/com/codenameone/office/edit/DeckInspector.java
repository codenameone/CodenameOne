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
import com.codename1.presentation.ChartElement;
import com.codename1.presentation.ChartSpec;
import com.codename1.presentation.Fill;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.TextFrame;
import com.codename1.presentation.Transition;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.ui.ChoiceButton;
import com.codenameone.office.ui.InspectorPane;
import com.codenameone.office.ui.ReorderList;

import java.util.ArrayList;
import java.util.List;

/// The deck's inspector, docked at the right of the slide as Keynote docks its Format,
/// Animate and Document sidebars. What it shows follows the selection: the slide when nothing
/// is selected, a text box's style, text and arrangement, a picture's crop, and the builds of
/// whatever is selected. Every control writes through the deck's model, so each change is a
/// step of its undo, and every control reads the model back after any change, undo included.
/// The pane, its tabs, sections and rows are the suite's shared [InspectorPane].
final class DeckInspector extends InspectorPane {
    static final String FORMAT = "Format";
    static final String ANIMATE = "Animate";
    static final String DOCUMENT = "Document";

    static final String SLIDE = "Slide";
    static final String STYLE = "Style";
    static final String TEXT = "Text";
    static final String ARRANGE = "Arrange";
    static final String IMAGE = "Image";
    static final String TRANSITION = "Transition";
    static final String BUILD_IN = "Build In";
    static final String ACTION = "Action";
    static final String BUILD_OUT = "Build Out";

    private static final String[] PANES = {FORMAT, ANIMATE, DOCUMENT};
    private static final char[] PANE_ICONS = {FontImage.MATERIAL_BRUSH, FontImage.MATERIAL_ANIMATION,
        FontImage.MATERIAL_DESCRIPTION};
    private static final String[] PANE_IDS = {"view.format", "view.animate", "view.document"};

    private final SlideView view;
    private final PresentationModel model;
    private CommandSet set;

    private DeckInspector(String prefix, SlideView view, PresentationModel model) {
        super(prefix, PANES, PANE_ICONS, PANE_IDS);
        this.view = view;
        this.model = model;
        setPalette(DeckCommands.colorNames(), DocHome.COLORS);
        view.addSelectionListener(e -> refresh());
        model.addPresentationListener((m, before, after) -> refresh());
    }

    /// Makes the inspector of a deck and adds its commands: the three panes, which the tool bar
    /// and the View menu toggle.
    ///
    /// #### Parameters
    ///
    /// - `set`: the deck's commands
    /// - `view`: the deck's view
    /// - `model`: the deck
    ///
    /// #### Returns
    ///
    /// the inspector, not yet docked
    static DeckInspector register(CommandSet set, SlideView view, PresentationModel model) {
        final DeckInspector in = new DeckInspector("deck", view, model);
        in.set = set;
        in.register(set);
        return in;
    }

    /// Makes the inspector the slide layouts mode docks beside its canvas: the same panes over
    /// the mode's staging model, so a placeholder's position, size and text style are edited
    /// exactly as an element of a slide is. It keeps its own preferences ("decklayout"), so
    /// opening or closing it never changes what the deck's own inspector restores.
    ///
    /// #### Parameters
    ///
    /// - `view`: the mode's canvas
    /// - `model`: the mode's staging model
    ///
    /// #### Returns
    ///
    /// the inspector, not yet docked
    static DeckInspector forLayouts(SlideView view, PresentationModel model) {
        return new DeckInspector("decklayout", view, model);
    }

    static String paneCommand(String p) {
        return "view." + (FORMAT.equals(p) ? "format" : ANIMATE.equals(p) ? "animate" : "document");
    }

    // ---------------------------------------------------------------- what is selected

    private int slideIndex() {
        return view.getSlideIndex();
    }

    private Slide slide() {
        int i = slideIndex();
        return i < 0 || i >= model.getSlideCount() ? null : model.getSlide(i);
    }

    private List<SlideElement> selection() {
        List<SlideElement> out = new ArrayList<SlideElement>();
        Slide s = slide();
        if (s == null) {
            return out;
        }
        for (String id : view.getSelectedIds()) {
            SlideElement e = s.find(id);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    private SlideElement first() {
        List<SlideElement> l = selection();
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }

    private List<ShapeElement> shapes() {
        List<ShapeElement> out = new ArrayList<ShapeElement>();
        for (SlideElement e : selection()) {
            if (e instanceof ShapeElement) {
                out.add((ShapeElement) e);
            }
        }
        return out;
    }

    private List<ShapeElement> texts() {
        List<ShapeElement> out = new ArrayList<ShapeElement>();
        for (ShapeElement s : shapes()) {
            if (s.text != null && !s.isLine()) {
                out.add(s);
            }
        }
        return out;
    }

    private List<String> tabsFor(String p, List<SlideElement> sel) {
        List<String> out = new ArrayList<String>();
        if (DOCUMENT.equals(p)) {
            out.add(DOCUMENT);
        } else if (ANIMATE.equals(p)) {
            if (sel.isEmpty()) {
                out.add(TRANSITION);
            } else {
                out.add(BUILD_IN);
                out.add(ACTION);
                out.add(BUILD_OUT);
            }
        } else if (sel.isEmpty()) {
            out.add(SLIDE);
        } else {
            int n = sel.size();
            // a chart is neither a shape nor a picture, and without this its chart section on
            // Style, which every chart option lives in, could never be opened
            if (shapes().size() == n || picturesOnly(sel) || n == 1 && sel.get(0) instanceof ChartElement) {
                out.add(STYLE);
            }
            if (!texts().isEmpty() && texts().size() == n) {
                out.add(TEXT);
            }
            if (picturesOnly(sel) && n == 1) {
                out.add(IMAGE);
            }
            out.add(ARRANGE);
        }
        return out;
    }

    private static boolean picturesOnly(List<SlideElement> sel) {
        for (SlideElement e : sel) {
            if (!(e instanceof PictureElement)) {
                return false;
            }
        }
        return !sel.isEmpty();
    }

    @Override
    protected List<String> tabsFor(String p) {
        return tabsFor(p, selection());
    }

    @Override
    protected String contentKey() {
        List<SlideElement> sel = selection();
        StringBuilder key = new StringBuilder().append(slideIndex());
        for (SlideElement e : sel) {
            key.append('|').append(e.id).append(':').append(e.getClass().getName());
            if (e instanceof ShapeElement && ((ShapeElement) e).text != null) {
                key.append('t');
            }
        }
        // the rows a build shows depend on whether there is one
        if (ANIMATE.equals(getPane())) {
            key.append('|').append(buildKey(sel));
        }
        return key.toString();
    }


    private String buildKey(List<SlideElement> sel) {
        Slide s = slide();
        StringBuilder b = new StringBuilder();
        if (s == null) {
            return "";
        }
        b.append(s.builds.size()).append(s.transition.type).append(s.transition.advanceAfter < 0);
        SlideElement e = sel.isEmpty() ? null : sel.get(sel.size() - 1);
        if (e != null) {
            Build in = build(e.id, kindOf(getTab()));
            b.append(in == null ? "-" : in.effect);
        }
        return b.toString();
    }

    @Override
    protected void buildTab(String tab) {
        if (SLIDE.equals(tab)) {
            slidePane();
        } else if (STYLE.equals(tab)) {
            stylePane();
        } else if (TEXT.equals(tab)) {
            textPane();
        } else if (ARRANGE.equals(tab)) {
            arrangePane();
        } else if (IMAGE.equals(tab)) {
            imagePane();
        } else if (TRANSITION.equals(tab)) {
            transitionPane();
        } else if (DOCUMENT.equals(tab)) {
            documentPane();
        } else {
            buildPane(kindOf(getTab()));
        }
    }

    @Override
    protected String unitOf(String name, String label) {
        String u = super.unitOf(name, label);
        if (u != null) {
            return u;
        }
        if (name.startsWith("arrange.") || "style.borderWidth".equals(name) || "text.before".equals(name)
                || "text.after".equals(name)) {
            return "pt";
        }
        return "slide.bgAngle".equals(name) ? "deg" : null;
    }

    @Override
    protected float stepOf(String unit, String name) {
        return "text.lineSpacing".equals(name) ? 0.1f : super.stepOf(unit, name);
    }

    // every element, changed one by one as one step of undo
    interface Change {
        SlideElement apply(SlideElement e);
    }

    private void each(Change c) {
        List<SlideElement> sel = selection();
        if (sel.isEmpty()) {
            return;
        }
        int at = slideIndex();
        model.beginGroup();
        try {
            for (SlideElement e : sel) {
                SlideElement n = c.apply(e);
                if (n != null && !n.equals(e)) {
                    model.replaceElement(at, n);
                }
            }
        } finally {
            model.endGroup();
        }
    }

    private interface Of {
        float of(SlideElement e);
    }

    // one number the whole selection shares, or null
    private Float common(Of of) {
        Float v = null;
        for (SlideElement e : selection()) {
            float f = of.of(e);
            if (v == null) {
                v = f;
            } else if (Math.abs(v - f) > 0.0005f) {
                return null;
            }
        }
        return v;
    }

    // ---------------------------------------------------------------- Format > Slide

    private static final String[] BG_KINDS = {"Theme", "Color fill", "Gradient fill"};

    private void slidePane() {
        section("Slide Layout");
        choice("slide.layout", "Layout", DeckSlides.LAYOUTS, () -> {
            Slide s = slide();
            if (s == null || s.layout == null) {
                return -1;
            }
            for (int i = 0; i < DeckSlides.LAYOUTS.length; i++) {
                if (DeckSlides.LAYOUTS[i].equals(s.layout)) {
                    return i;
                }
            }
            return -1;
        }, i -> run("slide.layout", DeckSlides.LAYOUTS[i]));
        section("Background");
        choice("slide.bgKind", "Fill", BG_KINDS, () -> {
            Fill f = background();
            return f == null || !f.isVisible() ? 0 : f.kind == Fill.GRADIENT ? 2 : f.kind == Fill.SOLID ? 1 : -1;
        }, i -> {
            Fill f = background();
            int c = f != null && f.kind != Fill.NONE ? f.color : 0xffffff;
            setBackground(i == 0 ? null : i == 1 ? Fill.solid(c) : Fill.gradient(c, f != null
                    && f.kind == Fill.GRADIENT ? f.color2 : 0x1c4e80, 90));
        });
        color("slide.bgColor", "Color", () -> {
            Fill f = background();
            return f == null || !f.isVisible() ? -1f : (float) f.color;
        }, v -> {
            Fill f = background();
            int c = (int) v;
            if (c < 0) {
                setBackground(null);
            } else if (f != null && f.kind == Fill.GRADIENT) {
                setBackground(Fill.gradient(c, f.color2, f.angle));
            } else {
                setBackground(Fill.solid(c));
            }
        });
        if (background() != null && background().kind == Fill.GRADIENT) {
            color("slide.bgColor2", "End color", () -> (float) background().color2, v -> {
                Fill f = background();
                setBackground(Fill.gradient(f.color, v < 0 ? f.color : (int) v, f.angle));
            });
            number("slide.bgAngle", "Angle", () -> background().angle, v -> {
                Fill f = background();
                setBackground(Fill.gradient(f.color, f.color2, v));
            });
        }
        section("Appearance");
        tools(null, toggle("slide.skip", "Skip slide", FontImage.MATERIAL_VISIBILITY_OFF,
                () -> slide() != null && slide().hidden,
                () -> model.setSlide(slideIndex(), slide().withHidden(!slide().hidden))),
                new Label("Skip when playing", "FieldLabel"));
    }

    private Fill background() {
        Slide s = slide();
        return s == null ? null : s.background;
    }

    private void setBackground(Fill f) {
        model.setSlide(slideIndex(), slide().withBackground(f));
        if (f != null && f.kind == Fill.GRADIENT || background() != null && f == null) {
            // the gradient's own rows come and go with it
            invalidateControls();
            refresh();
        }
    }

    // ---------------------------------------------------------------- Format > Style

    private static final String[] FILL_KINDS = {"No fill", "Color fill", "Gradient fill"};
    private static final String[] BORDERS = {"No border", "Line", "Dashed", "Dotted"};
    private static final String[] TEXT_STYLES = {"Title", "Subtitle", "Heading", "Body", "Caption"};
    private static final float[] TEXT_STYLE_SIZES = {44, 28, 32, 20, 14};
    private static final boolean[] TEXT_STYLE_BOLD = {true, false, true, false, false};

    private void stylePane() {
        List<SlideElement> sel = selection();
        if (sel.size() == 1 && sel.get(0) instanceof ChartElement) {
            chartSection(DeckSlides.TYPE_LABELS, () -> {
                List<SlideElement> now = selection();
                return now.size() == 1 && now.get(0) instanceof ChartElement
                        ? ChartSpec.of((ChartElement) now.get(0)) : null;
            });
        }
        boolean allShapes = shapes().size() == selection().size();
        if (allShapes && !texts().isEmpty() && texts().size() == selection().size()) {
            section("Text Style");
            choice("style.textStyle", "Style", TEXT_STYLES, () -> -1, i -> styleText(s -> s
                    .withSize(TEXT_STYLE_SIZES[i]).withBold(TEXT_STYLE_BOLD[i])));
        }
        if (allShapes) {
            section("Fill");
            choice("style.fillKind", "Fill", FILL_KINDS, () -> {
                int k = -2;
                for (ShapeElement s : shapes()) {
                    int m = s.fill == null || !s.fill.isVisible() ? 0 : s.fill.kind == Fill.GRADIENT ? 2
                            : s.fill.kind == Fill.SOLID ? 1 : -1;
                    if (k != -2 && k != m) {
                        return -1;
                    }
                    k = m;
                }
                return k;
            }, i -> {
                each(e -> {
                    ShapeElement s = (ShapeElement) e;
                    int c = s.fill != null && s.fill.kind != Fill.NONE ? s.fill.color : 0x4472c4;
                    return s.withFill(i == 0 ? Fill.NO_FILL : i == 1 ? Fill.solid(c) : Fill.gradient(c, 0xffffff, 90));
                });
                invalidateControls();
                refresh();
            });
            color("style.fill", "Color", () -> common(e -> {
                Fill f = ((ShapeElement) e).fill;
                return f == null || !f.isVisible() ? -1 : f.color;
            }), v -> each(e -> {
                ShapeElement s = (ShapeElement) e;
                int c = (int) v;
                if (c < 0) {
                    return s.withFill(Fill.NO_FILL);
                }
                return s.withFill(s.fill != null && s.fill.kind == Fill.GRADIENT
                        ? Fill.gradient(c, s.fill.color2, s.fill.angle) : Fill.solid(c));
            }));
            boolean gradient = false;
            for (ShapeElement s : shapes()) {
                gradient |= s.fill != null && s.fill.kind == Fill.GRADIENT;
            }
            if (gradient) {
                color("style.fill2", "End color", () -> common(e -> {
                    Fill f = ((ShapeElement) e).fill;
                    return f == null ? -1 : f.color2;
                }), v -> each(e -> {
                    ShapeElement s = (ShapeElement) e;
                    return s.fill == null || s.fill.kind != Fill.GRADIENT || v < 0 ? s
                            : s.withFill(Fill.gradient(s.fill.color, (int) v, s.fill.angle));
                }));
            }
            section("Border");
            choice("style.border", "Border", BORDERS, () -> {
                int k = -2;
                for (ShapeElement s : shapes()) {
                    int m = s.line == null || !s.line.isVisible() ? 0 : LineStyle.DASH.equals(s.line.dash) ? 2
                            : LineStyle.DOT.equals(s.line.dash) ? 3 : 1;
                    if (k != -2 && k != m) {
                        return -1;
                    }
                    k = m;
                }
                return k;
            }, i -> each(e -> {
                ShapeElement s = (ShapeElement) e;
                if (i == 0) {
                    return s.withLine(LineStyle.NONE);
                }
                LineStyle l = s.line != null && s.line.isVisible() ? s.line : new LineStyle(0x202833, 1);
                return s.withLine(l.withDash(i == 2 ? LineStyle.DASH : i == 3 ? LineStyle.DOT : LineStyle.SOLID));
            }));
            color("style.borderColor", "Border color", () -> common(e -> {
                LineStyle l = ((ShapeElement) e).line;
                return l == null || !l.isVisible() ? -1 : l.color;
            }), v -> each(e -> {
                ShapeElement s = (ShapeElement) e;
                if (v < 0) {
                    return s.withLine(LineStyle.NONE);
                }
                LineStyle l = s.line != null && s.line.isVisible() ? s.line : new LineStyle(0x202833, 1);
                return s.withLine(new LineStyle((int) v, l.width, l.dash, 1, l.head, l.tail));
            }));
            number("style.borderWidth", "Border width", () -> common(e -> {
                LineStyle l = ((ShapeElement) e).line;
                return l == null || !l.isVisible() ? 0 : l.width;
            }), v -> each(e -> {
                ShapeElement s = (ShapeElement) e;
                if (v <= 0) {
                    return s.withLine(LineStyle.NONE);
                }
                LineStyle l = s.line != null && s.line.isVisible() ? s.line : new LineStyle(0x202833, 1);
                return s.withLine(new LineStyle(l.color, Math.min(v, 100), l.dash, l.alpha <= 0 ? 1 : l.alpha,
                        l.head, l.tail));
            }));
            section("Shadow");
            tools(null, toggle("style.shadow", "Shadow", FontImage.MATERIAL_LAYERS, () -> {
                for (ShapeElement s : shapes()) {
                    if (!s.isShadow()) {
                        return false;
                    }
                }
                return true;
            }, () -> {
                boolean on = true;
                for (ShapeElement s : shapes()) {
                    on &= s.isShadow();
                }
                final boolean to = !on;
                each(e -> ((ShapeElement) e).withShadow(to));
            }), new Label("Drop shadow", "FieldLabel"));
        }
        section("Opacity");
        number("style.opacity", "Opacity %", () -> {
            Float f = common(SlideElement::getOpacity);
            return f == null ? null : f * 100;
        }, v -> each(e -> e.withOpacity(Math.max(0, Math.min(100, v)) / 100f)));
    }

    // ---------------------------------------------------------------- Format > Text

    private static final String[] ALIGNS = {Paragraph.LEFT, Paragraph.CENTER, Paragraph.RIGHT, Paragraph.JUSTIFY};
    private static final char[] ALIGN_ICONS = {FontImage.MATERIAL_FORMAT_ALIGN_LEFT,
        FontImage.MATERIAL_FORMAT_ALIGN_CENTER, FontImage.MATERIAL_FORMAT_ALIGN_RIGHT,
        FontImage.MATERIAL_FORMAT_ALIGN_JUSTIFY};
    private static final String[] ANCHORS = {TextFrame.TOP, TextFrame.MIDDLE, TextFrame.BOTTOM};
    private static final char[] ANCHOR_ICONS = {FontImage.MATERIAL_VERTICAL_ALIGN_TOP,
        FontImage.MATERIAL_VERTICAL_ALIGN_CENTER, FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM};
    private static final String[] LISTS = {"None", "Bullet", "Numbered"};
    private static final String[] LIST_KINDS = {Paragraph.NO_LIST, Paragraph.BULLET, Paragraph.NUMBERED};

    interface StyleOf {
        Object of(TextStyle s);
    }

    interface ParaOf {
        Object of(Paragraph p);
    }

    // one value every run of the selected text shares, or null
    private Object commonRun(StyleOf of) {
        Object v = null;
        boolean any = false;
        for (ShapeElement s : texts()) {
            for (Block b : s.text.blocks) {
                if (!(b instanceof Paragraph)) {
                    continue;
                }
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    Object o = of.of(t.runStyle(i));
                    if (!any) {
                        v = o;
                        any = true;
                    } else if (v == null ? o != null : !v.equals(o)) {
                        return null;
                    }
                }
            }
        }
        return v;
    }

    private Object commonParagraph(ParaOf of) {
        Object v = null;
        boolean any = false;
        for (ShapeElement s : texts()) {
            for (Block b : s.text.blocks) {
                if (b instanceof Paragraph) {
                    Object o = of.of((Paragraph) b);
                    if (!any) {
                        v = o;
                        any = true;
                    } else if (v == null ? o != null : !v.equals(o)) {
                        return null;
                    }
                }
            }
        }
        return v;
    }

    /// Restyles the text being typed in, or else every run of every selected text box as one
    /// step of undo.
    void styleText(final RichText.StyleMapper m) {
        DocumentView v = view.getTextEditor();
        if (v != null) {
            v.formatSelection(m);
            return;
        }
        each(e -> {
            if (!(e instanceof ShapeElement) || ((ShapeElement) e).text == null) {
                return e;
            }
            ShapeElement s = (ShapeElement) e;
            List<Block> out = new ArrayList<Block>();
            for (Block b : s.text.blocks) {
                if (b instanceof Paragraph) {
                    Paragraph p = (Paragraph) b;
                    out.add(p.withText(p.text.restyle(0, p.text.length(), m)));
                } else {
                    out.add(b);
                }
            }
            return s.withText(s.text.withBlocks(out));
        });
    }

    private void paragraphs(final DocumentView.ParagraphMapper m) {
        DocumentView v = view.getTextEditor();
        if (v != null) {
            v.formatParagraphs(m);
            return;
        }
        each(e -> {
            if (!(e instanceof ShapeElement) || ((ShapeElement) e).text == null) {
                return e;
            }
            ShapeElement s = (ShapeElement) e;
            List<Block> out = new ArrayList<Block>();
            for (Block b : s.text.blocks) {
                out.add(b instanceof Paragraph ? m.map((Paragraph) b) : b);
            }
            return s.withText(s.text.withBlocks(out));
        });
    }

    private void frames(final FrameChange c) {
        each(e -> e instanceof ShapeElement && ((ShapeElement) e).text != null
                ? ((ShapeElement) e).withText(c.apply(((ShapeElement) e).text)) : e);
    }

    interface FrameChange {
        TextFrame apply(TextFrame f);
    }

    private Float frameNum(final FrameOf of) {
        return common(e -> e instanceof ShapeElement && ((ShapeElement) e).text != null
                ? of.of(((ShapeElement) e).text) : 0);
    }

    interface FrameOf {
        float of(TextFrame f);
    }

    private void textPane() {
        section("Font");
        choice("text.font", "Font", DocHome.FONTS, () -> {
            Object f = commonRun(s -> s.font);
            for (int i = 0; i < DocHome.FONTS.length; i++) {
                if (DocHome.FONTS[i].equals(f)) {
                    return i;
                }
            }
            return -1;
        }, i -> styleText(s -> s.withFont(DocHome.FONTS[i])));
        number("text.size", "Size (pt)", () -> {
            Object o = commonRun(s -> s.size);
            return o instanceof Float ? (Float) o : null;
        }, v -> {
            if (v > 0 && v <= 1638) {
                styleText(s -> s.withSize(v));
            }
        });
        color("text.color", "Text color", () -> {
            Object o = commonRun(s -> s.color);
            return o instanceof Integer ? Float.valueOf(((Integer) o).intValue()) : null;
        }, v -> {
            final int c = v < 0 ? DocHome.COLORS[0] : (int) v;
            styleText(s -> s.withColor(c));
        });
        tools("Style",
                toggle("text.bold", "Bold", FontImage.MATERIAL_FORMAT_BOLD,
                        () -> Boolean.TRUE.equals(commonRun(s -> s.bold)), () -> {
                            final boolean to = !Boolean.TRUE.equals(commonRun(s -> s.bold));
                            styleText(s -> s.withBold(to));
                        }),
                toggle("text.italic", "Italic", FontImage.MATERIAL_FORMAT_ITALIC,
                        () -> Boolean.TRUE.equals(commonRun(s -> s.italic)), () -> {
                            final boolean to = !Boolean.TRUE.equals(commonRun(s -> s.italic));
                            styleText(s -> s.withItalic(to));
                        }),
                toggle("text.underline", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                        () -> Boolean.TRUE.equals(commonRun(s -> s.underline)), () -> {
                            final boolean to = !Boolean.TRUE.equals(commonRun(s -> s.underline));
                            styleText(s -> s.withUnderline(to));
                        }),
                toggle("text.strike", "Strikethrough", FontImage.MATERIAL_STRIKETHROUGH_S,
                        () -> Boolean.TRUE.equals(commonRun(s -> s.strike)), () -> {
                            final boolean to = !Boolean.TRUE.equals(commonRun(s -> s.strike));
                            styleText(s -> s.withStrike(to));
                        }));
        section("Alignment");
        Component[] al = new Component[ALIGNS.length];
        for (int i = 0; i < ALIGNS.length; i++) {
            final String a = ALIGNS[i];
            al[i] = toggle("text.align:" + a, a, ALIGN_ICONS[i], () -> a.equals(commonParagraph(p -> p.align)),
                    () -> paragraphs(p -> p.withAlign(a)));
        }
        tools("Horizontal", al);
        Component[] an = new Component[ANCHORS.length];
        for (int i = 0; i < ANCHORS.length; i++) {
            final String a = ANCHORS[i];
            an[i] = toggle("text.anchor:" + a, a, ANCHOR_ICONS[i], () -> {
                for (ShapeElement s : texts()) {
                    if (!a.equals(s.text.anchor)) {
                        return false;
                    }
                }
                return true;
            }, () -> frames(f -> f.withAnchor(a)));
        }
        tools("Vertical", an);
        section("Spacing");
        number("text.lineSpacing", "Lines", () -> {
            Object o = commonParagraph(p -> p.lineSpacing);
            return o instanceof Float ? (Float) o : null;
        }, v -> {
            if (v > 0 && v <= 10) {
                paragraphs(p -> p.withSpacing(p.before, p.after, v));
            }
        });
        number("text.before", "Before paragraph", () -> {
            Object o = commonParagraph(p -> p.before);
            return o instanceof Float ? (Float) o : null;
        }, v -> paragraphs(p -> p.withSpacing(Math.max(0, v), p.after, p.lineSpacing)));
        number("text.after", "After paragraph", () -> {
            Object o = commonParagraph(p -> p.after);
            return o instanceof Float ? (Float) o : null;
        }, v -> paragraphs(p -> p.withSpacing(p.before, Math.max(0, v), p.lineSpacing)));
        section("Bullets & Lists");
        choice("text.list", "List", LISTS, () -> {
            Object o = commonParagraph(p -> p.list);
            for (int i = 0; i < LIST_KINDS.length; i++) {
                if (LIST_KINDS[i].equals(o)) {
                    return i;
                }
            }
            return -1;
        }, i -> paragraphs(p -> p.withList(LIST_KINDS[i], p.listLevel)));
        section("Columns");
        number("text.columns", "Columns", () -> frameNum(f -> Math.max(1, f.columns)), v -> {
            final int n = Math.max(1, Math.min(16, Math.round(v)));
            frames(f -> f.withColumns(n, f.columnGap));
        });
        number("text.columnGap", "Gutter (pt)", () -> frameNum(f -> f.columnGap),
                v -> frames(f -> f.withColumns(f.columns, Math.max(0, v))));
        section("Text Inset");
        number("text.inset", "Inset (pt)", () -> frameNum(f -> f.left),
                v -> {
                    final float n = Math.max(0, Math.min(200, v));
                    frames(f -> f.withInsets(n, n, n, n));
                });
    }

    // ---------------------------------------------------------------- Format > Arrange

    private void arrangePane() {
        boolean one = selection().size() == 1;
        section("Size");
        number("arrange.width", "Width", () -> common(e -> e.width),
                v -> bounds(e -> new float[] {e.x, e.y, Math.max(1, v), e.height}));
        number("arrange.height", "Height", () -> common(e -> e.height),
                v -> bounds(e -> new float[] {e.x, e.y, e.width, Math.max(1, v)}));
        section("Position");
        number("arrange.x", "X", () -> common(e -> e.x), v -> bounds(e -> new float[] {v, e.y, e.width, e.height}));
        number("arrange.y", "Y", () -> common(e -> e.y), v -> bounds(e -> new float[] {e.x, v, e.width, e.height}));
        section("Rotate");
        number("arrange.rotation", "Angle (deg)", () -> common(e -> e.rotation), v -> {
            float r = v % 360;
            final float to = r < 0 ? r + 360 : r;
            int at = slideIndex();
            model.beginGroup();
            try {
                for (SlideElement e : selection()) {
                    model.setRotation(at, e.id, to);
                }
            } finally {
                model.endGroup();
            }
        });
        tools("Flip",
                toggle("arrange.flipH", "Flip horizontally", FontImage.MATERIAL_FLIP, () -> {
                    SlideElement e = first();
                    return e != null && e.flipH;
                }, () -> each(e -> e.withTransform(e.x, e.y, e.width, e.height, e.rotation, !e.flipH, e.flipV))),
                toggle("arrange.flipV", "Flip vertically", FontImage.MATERIAL_SWAP_VERT, () -> {
                    SlideElement e = first();
                    return e != null && e.flipV;
                }, () -> each(e -> e.withTransform(e.x, e.y, e.width, e.height, e.rotation, e.flipH, !e.flipV))));
        section("Arrange");
        tools("Order",
                action("arrange.toBack", "Send to back", FontImage.MATERIAL_FLIP_TO_BACK, () -> run("arrange.back", null)),
                action("arrange.toBackward", "Send backward", FontImage.MATERIAL_ARROW_DOWNWARD,
                        () -> run("arrange.backward", null)),
                action("arrange.toForward", "Bring forward", FontImage.MATERIAL_ARROW_UPWARD,
                        () -> run("arrange.forward", null)),
                action("arrange.toFront", "Bring to front", FontImage.MATERIAL_FLIP_TO_FRONT,
                        () -> run("arrange.front", null)));
        tools("Align",
                action("arrange.alignLeft", "Align left", FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT,
                        () -> run("arrange.align", "left")),
                action("arrange.alignCenter", "Align center", FontImage.MATERIAL_ALIGN_HORIZONTAL_CENTER,
                        () -> run("arrange.align", "center")),
                action("arrange.alignRight", "Align right", FontImage.MATERIAL_ALIGN_HORIZONTAL_RIGHT,
                        () -> run("arrange.align", "right")),
                action("arrange.alignTop", "Align top", FontImage.MATERIAL_ALIGN_VERTICAL_TOP,
                        () -> run("arrange.align", "top")),
                action("arrange.alignMiddle", "Align middle", FontImage.MATERIAL_ALIGN_VERTICAL_CENTER,
                        () -> run("arrange.align", "middle")),
                action("arrange.alignBottom", "Align bottom", FontImage.MATERIAL_ALIGN_VERTICAL_BOTTOM,
                        () -> run("arrange.align", "bottom")));
        if (selection().size() >= 3) {
            tools("Distribute",
                    wide("arrange.distH", "Horizontally", () -> run("arrange.distribute", "horizontally")),
                    wide("arrange.distV", "Vertically", () -> run("arrange.distribute", "vertically")));
        }
        if (selection().size() >= 2) {
            tools(null, wide("arrange.groupNow", "Group", () -> run("arrange.group", null)));
        } else if (one && first() instanceof com.codename1.presentation.GroupElement) {
            tools(null, wide("arrange.ungroupNow", "Ungroup", () -> run("arrange.ungroup", null)));
        }
        tools(null, toggle("arrange.locked", "Lock", FontImage.MATERIAL_LOCK, () -> {
            SlideElement e = first();
            return e != null && e.isLocked();
        }, () -> run("arrange.lock", null)), new Label("Locked", "FieldLabel"));
    }

    interface Bounds {
        float[] of(SlideElement e);
    }

    private void bounds(Bounds b) {
        int at = slideIndex();
        model.beginGroup();
        try {
            for (SlideElement e : selection()) {
                float[] r = b.of(e);
                model.setBounds(at, e.id, r[0], r[1], r[2], r[3]);
            }
        } finally {
            model.endGroup();
        }
    }

    // ---------------------------------------------------------------- Format > Image

    private void imagePane() {
        section("Mask (crop, % of each side)");
        cropField("image.cropLeft", "Left", 0);
        cropField("image.cropTop", "Top", 1);
        cropField("image.cropRight", "Right", 2);
        cropField("image.cropBottom", "Bottom", 3);
        tools(null, wide("image.uncrop", "Reset Mask", () -> each(e -> e instanceof PictureElement
                ? ((PictureElement) e).withCrop(0, 0, 0, 0) : e)));
    }

    private static float crop(PictureElement p, int side) {
        return side == 0 ? p.cropLeft : side == 1 ? p.cropTop : side == 2 ? p.cropRight : p.cropBottom;
    }

    private void cropField(String name, String label, final int side) {
        number(name, label, () -> {
            SlideElement e = first();
            return e instanceof PictureElement ? crop((PictureElement) e, side) * 100 : null;
        }, v -> each(e -> {
            if (!(e instanceof PictureElement)) {
                return e;
            }
            PictureElement p = (PictureElement) e;
            float[] c = {p.cropLeft, p.cropTop, p.cropRight, p.cropBottom};
            c[side] = Math.max(0, Math.min(90, v)) / 100f;
            if (c[0] + c[2] >= 0.95f || c[1] + c[3] >= 0.95f) {
                return p;
            }
            return p.withCrop(c[0], c[1], c[2], c[3]);
        }));
    }

    // ---------------------------------------------------------------- Animate

    private static final String[] BUILD_EFFECTS = {"None", "Appear", "Dissolve", "Move In", "Scale", "Wipe"};
    private static final String[] BUILD_OUT_EFFECTS = {"None", "Disappear", "Dissolve", "Move Out", "Scale", "Wipe"};
    private static final String[] EFFECT_IDS = {null, Build.APPEAR, Build.FADE, Build.FLY, Build.ZOOM, Build.WIPE};
    private static final String[] ACTION_EFFECTS = {"None", "Pulse"};
    private static final String[] STARTS = {"On Click", "After Previous", "With Previous"};
    private static final String[] START_IDS = {Build.ON_CLICK, Build.AFTER_PREVIOUS, Build.WITH_PREVIOUS};
    private static final String[] BUILD_DIRECTIONS = {"Left", "Top", "Bottom"};
    private static final String[] BUILD_DIRECTION_IDS = {Transition.FROM_LEFT, Transition.FROM_TOP,
        Transition.FROM_BOTTOM};

    private static String kindOf(String t) {
        return BUILD_OUT.equals(t) ? Build.EXIT : ACTION.equals(t) ? Build.EMPHASIS : Build.ENTRANCE;
    }

    private Build build(String elementId, String kind) {
        Slide s = slide();
        if (s == null) {
            return null;
        }
        for (Build b : s.builds) {
            if (b.elementId.equals(elementId) && b.kind.equals(kind)) {
                return b;
            }
        }
        return null;
    }

    // puts a build of each selected element in the slide's order, or takes it out (null)
    interface BuildChange {
        Build apply(String elementId, Build was);
    }

    private void builds(String kind, BuildChange c) {
        Slide s = slide();
        if (s == null) {
            return;
        }
        List<Build> l = new ArrayList<Build>(s.builds);
        for (SlideElement e : selection()) {
            int at = -1;
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).elementId.equals(e.id) && l.get(i).kind.equals(kind)) {
                    at = i;
                    break;
                }
            }
            Build n = c.apply(e.id, at < 0 ? null : l.get(at));
            if (n == null && at >= 0) {
                l.remove(at);
            } else if (n != null && at >= 0) {
                l.set(at, n);
            } else if (n != null) {
                l.add(n);
            }
        }
        if (!l.equals(s.builds)) {
            model.setSlide(slideIndex(), s.withBuilds(l));
        }
    }

    private Build current(String kind) {
        SlideElement e = first();
        return e == null ? null : build(e.id, kind);
    }

    private void buildPane(final String kind) {
        final boolean emphasis = Build.EMPHASIS.equals(kind);
        final String[] labels = emphasis ? ACTION_EFFECTS : Build.EXIT.equals(kind) ? BUILD_OUT_EFFECTS : BUILD_EFFECTS;
        section(emphasis ? "Action" : Build.EXIT.equals(kind) ? "Build Out" : "Build In");
        choice("build.effect", "Effect", labels, () -> {
            Build b = current(kind);
            if (b == null) {
                return 0;
            }
            if (emphasis) {
                return 1;
            }
            for (int i = 1; i < EFFECT_IDS.length; i++) {
                if (EFFECT_IDS[i].equals(b.effect)) {
                    return i;
                }
            }
            return -1;
        }, i -> builds(kind, (id, was) -> {
            if (i == 0) {
                return null;
            }
            String effect = emphasis ? Build.APPEAR : EFFECT_IDS[i];
            return was == null ? new Build(id, kind, effect, Build.ON_CLICK, 500, 0, Transition.FROM_BOTTOM)
                    : was.withEffect(effect);
        }));
        Build b = current(kind);
        if (b != null) {
            number("build.duration", "Duration (s)", () -> {
                Build c = current(kind);
                return c == null ? null : c.duration / 1000f;
            }, v -> builds(kind, (id, was) -> was == null ? null : was.withDuration(Math.round(v * 1000))));
            if (Build.FLY.equals(b.effect)) {
                choice("build.direction", "Direction", BUILD_DIRECTIONS, () -> {
                    Build c = current(kind);
                    for (int i = 0; i < BUILD_DIRECTION_IDS.length; i++) {
                        if (c != null && BUILD_DIRECTION_IDS[i].equals(c.direction)) {
                            return i;
                        }
                    }
                    return -1;
                }, i -> builds(kind, (id, was) -> was == null ? null : new Build(id, kind, was.effect, was.trigger,
                        was.duration, was.delay, BUILD_DIRECTION_IDS[i])));
            }
            section("Delivery");
            choice("build.start", "Start", STARTS, () -> {
                Build c = current(kind);
                for (int i = 0; i < START_IDS.length; i++) {
                    if (c != null && START_IDS[i].equals(c.trigger)) {
                        return i;
                    }
                }
                return -1;
            }, i -> builds(kind, (id, was) -> was == null ? null : was.withTrigger(START_IDS[i])));
            if (!emphasis && !texts().isEmpty()) {
                choice("build.delivery", "Text", DELIVERIES, () -> {
                    Build c = current(kind);
                    return c == null ? -1 : indexOf(DELIVERY_IDS, c.delivery);
                }, i -> builds(kind, (id, was) -> was == null ? null
                        : was.withDelivery(DELIVERY_IDS[i])));
            }
            number("build.delay", "Delay (s)", () -> {
                Build c = current(kind);
                return c == null ? null : c.delay / 1000f;
            }, v -> builds(kind, (id, was) -> was == null ? null
                    : was.withDelay(Math.round(Math.max(0, v) * 1000))));
        }
        tools(null, wide("animate.preview", "Preview", () -> ToolStrips.present(model, slideIndex())));
        buildOrder();
    }

    private static final String[] DELIVERIES = {"All at Once", "By Paragraph", "By Word",
        "By Letter", "Typewriter"};
    private static final String[] DELIVERY_IDS = {Build.ALL_AT_ONCE, Build.BY_PARAGRAPH,
        Build.BY_WORD, Build.BY_LETTER, Build.TYPEWRITER};
    // the build the Build Order drawer has selected, kept across the pane's rebuilds
    private Build drawerBuild;

    private static int indexOf(String[] ids, String id) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == null ? id == null : ids[i].equals(id)) {
                return i;
            }
        }
        return -1;
    }

    // Keynote's Build Order drawer: every build of the slide, dragged into order by its
    // grip, each with its effect, when it starts and its delay and duration; selecting one
    // selects its element on the slide
    private void buildOrder() {
        final Slide s = slide();
        if (s == null || s.builds.isEmpty()) {
            return;
        }
        section("Build Order");
        final ReorderList list = new ReorderList("build.order", new ReorderList.Listener() {
            @Override
            public void moved(int from, int to) {
                moveBuild(from, to - from);
            }

            @Override
            public void selected(int index) {
                Slide now = slide();
                if (now != null && index < now.builds.size()) {
                    drawerBuild = now.builds.get(index);
                    view.setSelection(drawerBuild.elementId);
                }
            }
        });
        List<Component> rows = new ArrayList<Component>();
        int chosen = -1;
        for (int i = 0; i < s.builds.size(); i++) {
            Build b = s.builds.get(i);
            if (b.equals(drawerBuild)) {
                chosen = i;
            }
            rows.add(drawerRow(s, i, b));
        }
        list.setRows(rows);
        list.setSelected(chosen);
        rows().add(list);
    }

    private Component drawerRow(Slide s, final int at, Build b) {
        SlideElement e = s.find(b.elementId);
        String what = e == null ? b.elementId : e.name != null && e.name.length() > 0 ? e.name
                : shortText(e);
        boolean emphasis = Build.EMPHASIS.equals(b.kind);
        String kind = Build.EXIT.equals(b.kind) ? "Out" : emphasis ? "Action" : "In";
        Label l = new Label((at + 1) + ". " + what + " - " + kind, "BuildTitle");
        l.setName("build.title:" + at);
        l.setEndsWith3Points(true);
        Container top = new Container(new BorderLayout());
        top.add(BorderLayout.CENTER, l);
        if (!emphasis) {
            String[] labels = Build.EXIT.equals(b.kind) ? BUILD_OUT_EFFECTS : BUILD_EFFECTS;
            top.add(BorderLayout.EAST, new ChoiceButton("build.effect:" + at, "Effect", labels,
                    indexOf(EFFECT_IDS, b.effect), i -> {
                        if (i == 0) {
                            editBuild(at, null);
                        } else {
                            Build was = buildAt(at);
                            editBuild(at, was == null ? null : was.withEffect(EFFECT_IDS[i]));
                        }
                    }));
        }
        ChoiceButton start = new ChoiceButton("build.start:" + at, "Start", STARTS,
                indexOf(START_IDS, b.trigger), i -> {
                    Build was = buildAt(at);
                    editBuild(at, was == null ? null : was.withTrigger(START_IDS[i]));
                });
        TextField delay = drawerNumber("build.delay:" + at, "Delay (s)", b.delay, at, true);
        TextField duration = drawerNumber("build.duration:" + at, "Duration (s)", b.duration, at,
                false);
        Container times = new Container(new GridLayout(1, 2));
        times.add(secondsCell(delay));
        times.add(secondsCell(duration));
        Container bottom = new Container(new BorderLayout());
        bottom.add(BorderLayout.CENTER, start);
        bottom.add(BorderLayout.EAST, times);
        Container r = new Container(BoxLayout.y());
        r.add(top);
        r.add(bottom);
        return r;
    }

    // a number the way the other panes show one: in its own bordered cell, with its unit
    private static Container secondsCell(TextField f) {
        Container cell = new Container(new BorderLayout(), "InspectorNumber");
        cell.add(BorderLayout.CENTER, f);
        cell.add(BorderLayout.EAST, new Label("s", "InspectorUnit"));
        return cell;
    }

    private TextField drawerNumber(String name, final String label, int millis, final int at,
            final boolean isDelay) {
        final TextField f = new TextField(DocHome.sizeLabel(Math.round(millis / 10f) / 100f), "",
                4, TextArea.DECIMAL);
        f.setName(name);
        f.setUIID("InspectorField");
        f.setAccessibilityText(label);
        f.setHint(isDelay ? "Delay" : "Duration");
        final Runnable commit = () -> {
            float n = Ask.number(f.getText(), Float.NaN);
            Build was = buildAt(at);
            if (Float.isNaN(n) || was == null) {
                return;
            }
            int ms = Math.round(Math.max(0, n) * 1000);
            if (ms != (isDelay ? was.delay : was.duration)) {
                editBuild(at, isDelay ? was.withDelay(ms) : was.withDuration(ms));
            }
        };
        f.setDoneListener(e -> commit.run());
        f.addActionListener(e -> commit.run());
        f.addFocusListener(new CommitOnLeave(commit));
        return f;
    }

    private Build buildAt(int at) {
        Slide s = slide();
        return s == null || at < 0 || at >= s.builds.size() ? null : s.builds.get(at);
    }

    // replaces one build of the slide's order, or takes it out (null)
    private void editBuild(int at, Build n) {
        Slide s = slide();
        if (s == null || at < 0 || at >= s.builds.size()) {
            return;
        }
        List<Build> l = new ArrayList<Build>(s.builds);
        Build was = l.get(at);
        if (n == null) {
            l.remove(at);
        } else {
            l.set(at, n);
        }
        if (was.equals(drawerBuild)) {
            drawerBuild = n;
        }
        model.setSlide(slideIndex(), s.withBuilds(l));
        invalidateControls();
        refresh();
    }

    private static String shortText(SlideElement e) {
        String t = e.plainText();
        if (t == null || t.trim().length() == 0) {
            return e instanceof PictureElement ? "Image" : "Shape";
        }
        t = t.trim();
        return t.length() > 18 ? t.substring(0, 18) + "..." : t;
    }

    private void moveBuild(int at, int delta) {
        Slide s = slide();
        int to = at + delta;
        if (s == null || to < 0 || to >= s.builds.size()) {
            return;
        }
        List<Build> l = new ArrayList<Build>(s.builds);
        Build b = l.remove(at);
        l.add(to, b);
        model.setSlide(slideIndex(), s.withBuilds(l));
        invalidateControls();
        refresh();
    }

    // every effect the slides can play, by its Keynote name
    private static final String[] TRANSITIONS = Transition.types();
    private static final String[] TRANSITION_NAMES = Transition.names();
    private static final String[] TRANSITION_DIRECTIONS = {"Right to Left", "Left to Right", "Bottom to Top",
        "Top to Bottom"};
    // where the new slide comes from
    private static final String[] TRANSITION_DIRECTION_IDS = {Transition.FROM_RIGHT, Transition.FROM_LEFT,
        Transition.FROM_BOTTOM, Transition.FROM_TOP};
    private static final String[] TRANSITION_STARTS = {"On Click", "Automatically"};

    private Transition transition() {
        Slide s = slide();
        return s == null ? Transition.DEFAULT : s.transition;
    }

    private void setTransition(String type, int duration, String direction, int after) {
        Transition t = transition();
        Transition n = new Transition(type, duration, direction, t.advanceOnClick, after);
        if (!n.equals(t)) {
            model.setTransition(slideIndex(), n);
        }
    }

    private void transitionPane() {
        section("Transition");
        choice("transition.effect", "Effect", TRANSITION_NAMES, () -> {
            for (int i = 0; i < TRANSITIONS.length; i++) {
                if (TRANSITIONS[i].equals(transition().type)) {
                    return i;
                }
            }
            return -1;
        }, i -> {
            Transition t = transition();
            setTransition(TRANSITIONS[i], i == 0 ? 0 : t.duration > 0 ? t.duration : 500, t.direction,
                    t.advanceAfter);
        });
        Transition t = transition();
        if (!Transition.NONE.equals(t.type)) {
            number("transition.duration", "Duration (s)", () -> transition().duration / 1000f, v -> {
                Transition c = transition();
                setTransition(c.type, Math.round(Math.max(0, v) * 1000), c.direction, c.advanceAfter);
            });
            if (Transition.isDirectional(t.type)) {
                choice("transition.direction", "Direction", TRANSITION_DIRECTIONS, () -> {
                    for (int i = 0; i < TRANSITION_DIRECTION_IDS.length; i++) {
                        if (TRANSITION_DIRECTION_IDS[i].equals(transition().direction)) {
                            return i;
                        }
                    }
                    return -1;
                }, i -> {
                    Transition c = transition();
                    setTransition(c.type, c.duration, TRANSITION_DIRECTION_IDS[i], c.advanceAfter);
                });
            }
        }
        section("Start Transition");
        choice("transition.start", "Start", TRANSITION_STARTS, () -> transition().advanceAfter < 0 ? 0 : 1, i -> {
            Transition c = transition();
            setTransition(c.type, c.duration, c.direction, i == 0 ? -1 : Math.max(0, c.advanceAfter));
        });
        if (t.advanceAfter >= 0) {
            number("transition.delay", "Delay (s)", () -> transition().advanceAfter / 1000f, v -> {
                Transition c = transition();
                setTransition(c.type, c.duration, c.direction, Math.round(Math.max(0, v) * 1000));
            });
        }
        tools(null, wide("animate.preview", "Preview", () -> ToolStrips.present(model, slideIndex())));
        buildOrder();
    }

    // ---------------------------------------------------------------- Document

    private static final String[] SLIDE_SIZES = {"Widescreen (16:9)", "Standard (4:3)"};
    private static final String[] SLIDE_SIZE_ARGS = {"widescreen", "standard"};

    private void documentPane() {
        section("Presentation");
        choice("document.size", "Slide Size", SLIDE_SIZES, () -> {
            com.codename1.presentation.Presentation p = model.getPresentation();
            if (Math.abs(p.width - 960) < 1 && Math.abs(p.height - 540) < 1) {
                return 0;
            }
            return Math.abs(p.width - 720) < 1 && Math.abs(p.height - 540) < 1 ? 1 : -1;
        }, i -> run("slide.size", SLIDE_SIZE_ARGS[i]));
        if (set != null && set.get("view.notes") != null) {
            tools(null, toggle("document.notes", "Presenter notes", FontImage.MATERIAL_SPEAKER_NOTES,
                    () -> set.get("view.notes").isOn(), () -> {
                        run("view.notes", null);
                        sync();
                    }), new Label("Show presenter notes", "FieldLabel"));
        }
        section("Slides");
        Label count = new Label("", "FieldLabel");
        count.setName("document.count");
        addSync(() -> count.setText(model.getSlideCount() + (model.getSlideCount() == 1 ? " slide" : " slides")));
        rows().add(count);
    }
}
