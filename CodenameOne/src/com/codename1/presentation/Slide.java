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

import com.codename1.wordprocessing.Block;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// One slide: a background, elements in painting order, speaker notes, a transition and the
/// builds that animate its elements. Immutable; `with...` methods answer changed copies.
public final class Slide {
    /// The id, unique within the presentation.
    public final String id;

    /// The name of the layout it was made from (`Title Slide`, `Title and Content`...), or
    /// null.
    public final String layout;

    /// The background.
    public final Fill background;

    /// The elements, back to front, never null.
    public final List<SlideElement> elements;

    /// The speaker notes as word processing blocks, never null.
    public final List<Block> notes;

    /// How the slide comes on screen.
    public final Transition transition;

    /// The animation steps, in order, never null.
    public final List<Build> builds;

    /// True when a slide show skips the slide.
    public final boolean hidden;

    /// The package part the slide was read from, or null; see [#getSource()].
    private final String source;

    /// The color map override, in the order `bg1`, `tx1`, `bg2`, `tx2`, `accent1`-`accent6`, `hlink`, `folHlink`, or null to use the master's.
    private final String[] colorMap;

    /// The scheme color names a color map override assigns, in the order
    /// [#getColorMapOverride()] lists their targets: `bg1`, `tx1`, `bg2`, `tx2`, the six
    /// accents, `hlink` and `folHlink`.
    static final String[] COLOR_MAP_KEYS = {"bg1", "tx1", "bg2", "tx2", "accent1",
        "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"};

    /// The builds as they were read from [#source], or null.
    private final List<Build> readBuilds;

    /// The notes as they were read from [#source], or null.
    private final List<Block> readNotes;

    /// An empty white slide.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    public Slide(String id) {
        this(id, null, Fill.solid(0xffffff), null, null, null, null, false);
    }

    /// A slide.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id, not empty
    ///
    /// - `layout`: the layout name, or null
    ///
    /// - `background`: the background, or null for white
    ///
    /// - `elements`: the elements, or null
    ///
    /// - `notes`: the speaker notes, or null
    ///
    /// - `transition`: the transition, or null for none
    ///
    /// - `builds`: the builds, or null
    ///
    /// - `hidden`: whether a slide show skips it
    public Slide(String id, String layout, Fill background, List<SlideElement> elements,
            List<Block> notes, Transition transition, List<Build> builds, boolean hidden) {
        this(id, layout, background, elements, notes, transition, builds, hidden, null, null, null, null);
    }

    private Slide(String id, String layout, Fill background, List<SlideElement> elements,
            List<Block> notes, Transition transition, List<Build> builds, boolean hidden,
            String source, List<Build> readBuilds, List<Block> readNotes, String[] colorMap) {
        this.source = source;
        this.colorMap = colorMap == null ? null : copyMap(colorMap);
        this.readBuilds = readBuilds;
        this.readNotes = readNotes;
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("A slide needs an id");
        }
        this.id = id;
        this.layout = layout;
        this.background = background == null ? Fill.solid(0xffffff) : background;
        this.elements = list(elements);
        this.notes = list(notes);
        this.transition = transition == null ? Transition.DEFAULT : transition;
        this.builds = list(builds);
        this.hidden = hidden;
    }

    private List<SlideComment> comments = new ArrayList<SlideComment>();
    // the comments are as the source package had them, so a save over it keeps its own parts
    boolean commentsRead;

    private Slide carry(Slide s) {
        s.comments = comments;
        s.commentsRead = commentsRead;
        return s;
    }

    /// The comments on this slide, replies included (a reply names its thread root in
    /// `SlideComment.parentId`).
    ///
    /// #### Returns
    ///
    /// an unmodifiable list, never null
    public List<SlideComment> getComments() {
        return Collections.unmodifiableList(comments);
    }

    /// Replaces the comments on this slide.
    ///
    /// #### Parameters
    ///
    /// - `comments`: the comments, or null for none
    public void setComments(List<SlideComment> comments) {
        this.comments = list(comments);
        this.commentsRead = false;
    }

    /// This slide with other comments, leaving this one as it is: what an undoable edit of the
    /// comments hands [PresentationModel#setSlide(int, Slide)].
    ///
    /// #### Parameters
    ///
    /// - `value`: the comments, replies included, or null for none
    ///
    /// #### Returns
    ///
    /// the new slide
    public Slide withComments(List<SlideComment> value) {
        Slide s = carry(new Slide(id, layout, background, elements, notes, transition, builds, hidden,
                source, readBuilds, readNotes, colorMap));
        s.setComments(value);
        return s;
    }

    private static <T> List<T> list(List<T> in) {
        List<T> out = new ArrayList<T>();
        if (in != null) {
            for (T t : in) {
                if (t != null) {
                    out.add(t);
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    /// The index of an element by id among the top level elements.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the id
    ///
    /// #### Returns
    ///
    /// the index or -1
    public int indexOf(String elementId) {
        for (int i = 0; i < elements.size(); i++) {
            if (elements.get(i).id.equals(elementId)) {
                return i;
            }
        }
        return -1;
    }

    /// An element by id, searching inside groups.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the id
    ///
    /// #### Returns
    ///
    /// the element or null
    public SlideElement find(String elementId) {
        return find(elements, elementId);
    }

    private static SlideElement find(List<SlideElement> list, String elementId) {
        for (SlideElement e : list) {
            if (e.id.equals(elementId)) {
                return e;
            }
            if (e instanceof GroupElement) {
                SlideElement f = find(((GroupElement) e).children, elementId);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    /// The title: the text of the title placeholder, or else of the first element with text.
    ///
    /// #### Returns
    ///
    /// the title, empty when the slide has no text
    public String title() {
        for (SlideElement e : elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                return e.plainText();
            }
        }
        for (SlideElement e : elements) {
            String t = e.plainText();
            if (t.length() > 0) {
                int nl = t.indexOf('\n');
                return nl < 0 ? t : t.substring(0, nl);
            }
        }
        return "";
    }

    /// All the slide's text, element by element.
    ///
    /// #### Returns
    ///
    /// the text
    public String plainText() {
        StringBuilder sb = new StringBuilder();
        for (SlideElement e : elements) {
            String t = e.plainText();
            if (t.length() > 0) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(t);
            }
        }
        return sb.toString();
    }

    /// This slide with other elements.
    ///
    /// #### Parameters
    ///
    /// - `value`: the elements
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withElements(List<SlideElement> value) {
        Slide s = carry(new Slide(id, layout, background, value, notes, transition, builds, hidden,
                source, readBuilds, readNotes, colorMap));
        // the forms go on with the page; a writer leaves out each control whose shape is gone
        s.formParts = formParts;
        s.formIds = formIds;
        s.notesForms = notesForms;
        return s;
    }

    /// This slide with one element replaced, inserted or removed.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// - `element`: the new element
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withElement(int index, SlideElement element) {
        List<SlideElement> l = new ArrayList<SlideElement>(elements);
        l.set(index, element);
        return withElements(l);
    }

    /// This slide with an element inserted.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position, 0 to the element count
    ///
    /// - `element`: the element
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide insert(int index, SlideElement element) {
        List<SlideElement> l = new ArrayList<SlideElement>(elements);
        l.add(index, element);
        return withElements(l);
    }

    /// This slide without an element, and without the builds that animate it.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide remove(int index) {
        List<SlideElement> l = new ArrayList<SlideElement>(elements);
        SlideElement gone = l.remove(index);
        List<Build> b = new ArrayList<Build>();
        for (Build x : builds) {
            if (!x.elementId.equals(gone.id)) {
                b.add(x);
            }
        }
        return carry(new Slide(id, layout, background, l, notes, transition, b, hidden,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide with another background.
    ///
    /// #### Parameters
    ///
    /// - `value`: the background
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withBackground(Fill value) {
        return carry(new Slide(id, layout, value, elements, notes, transition, builds, hidden,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide with other notes.
    ///
    /// #### Parameters
    ///
    /// - `value`: the notes
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withNotes(List<Block> value) {
        return carry(new Slide(id, layout, background, elements, value, transition, builds, hidden,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide with another transition.
    ///
    /// #### Parameters
    ///
    /// - `value`: the transition
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withTransition(Transition value) {
        return carry(new Slide(id, layout, background, elements, notes, value, builds, hidden,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide with other builds.
    ///
    /// #### Parameters
    ///
    /// - `value`: the builds
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withBuilds(List<Build> value) {
        return carry(new Slide(id, layout, background, elements, notes, transition, value, hidden,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide hidden or shown.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to skip it in a show
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withHidden(boolean value) {
        return carry(new Slide(id, layout, background, elements, notes, transition, builds, value,
                source, readBuilds, readNotes, colorMap));
    }

    /// This slide with another id, for copies.
    ///
    /// #### Parameters
    ///
    /// - `value`: the id
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withId(String value) {
        // a duplicate has no source, so it takes no comments with it: a reviewer's note is never
        // doubled onto a slide it was not written on
        return new Slide(value, layout, background, elements, notes, transition, builds, hidden, null, null, null, colorMap);
    }

    /// This slide with another layout name.
    ///
    /// #### Parameters
    ///
    /// - `value`: the layout name
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide withLayout(String value) {
        return carry(new Slide(id, value, background, elements, notes, transition, builds, hidden, source,
                readBuilds, readNotes, colorMap));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Slide)) {
            return false;
        }
        Slide s = (Slide) o;
        return id.equals(s.id) && (layout == null ? s.layout == null : layout.equals(s.layout))
                && background.equals(s.background) && elements.equals(s.elements)
                && notes.equals(s.notes) && transition.equals(s.transition)
                && builds.equals(s.builds) && hidden == s.hidden
                && java.util.Arrays.equals(colorMap, s.colorMap) && comments.equals(s.comments);
    }

    @Override
    public int hashCode() {
        return id.hashCode() * 31 + elements.hashCode();
    }

    @Override
    public String toString() {
        return "Slide[" + id + " " + elements.size() + " elements]";
    }

    private static String[] copyMap(String[] in) {
        if (in.length != COLOR_MAP_KEYS.length) {
            throw new IllegalArgumentException("A color map override names "
                    + COLOR_MAP_KEYS.length + " colors");
        }
        String[] out = new String[in.length];
        System.arraycopy(in, 0, out, 0, in.length);
        return out;
    }

    /// The theme color each scheme name maps to on this slide, overriding the master's map,
    /// in the order `bg1`, `tx1`, `bg2`, `tx2`, `accent1`-`accent6`, `hlink`, `folHlink` (`lt1`, `dk1`, `accent1`...), or null when the slide
    /// uses the master's map.
    ///
    /// #### Returns
    ///
    /// a copy of the override, or null
    public String[] getColorMapOverride() {
        return colorMap == null ? null : copyMap(colorMap);
    }

    /// A copy with another color map override.
    ///
    /// #### Parameters
    ///
    /// - `value`: twelve theme color names in the order `bg1`, `tx1`, `bg2`, `tx2`, `accent1`-`accent6`, `hlink`, `folHlink`, or null for the
    ///   master's map
    ///
    /// #### Returns
    ///
    /// the copy
    public Slide withColorMapOverride(String[] value) {
        return carry(new Slide(id, layout, background, elements, notes, transition, builds, hidden,
                source, readBuilds, readNotes, value));
    }

    /// The part of the opened package this slide was read from (`ppt/slides/slide3.xml`),
    /// or null for a slide made since. Every edit keeps it, so a save can pair the slide with
    /// its source part whatever its place in the deck now; [#withId(String)] -- a duplicate --
    /// drops it, since the copy is a new slide.
    ///
    /// #### Returns
    ///
    /// the source part name, or null
    public String getSource() {
        return source;
    }

    /// A copy that remembers the package part it was read from; see [#getSource()].
    ///
    /// #### Parameters
    ///
    /// - `value`: the part name, or null
    ///
    /// #### Returns
    ///
    /// the copy
    public Slide withSource(String value) {
        return carry(new Slide(id, layout, background, elements, notes, transition, builds, hidden, value,
                value == null ? null : builds, value == null ? null : notes, colorMap));
    }

    /// Whether the slide still has the source part's animation exactly as it was read: true
    /// while its builds are the ones read, so a save can keep the source's timing markup,
    /// which says more than the builds do.
    ///
    /// #### Returns
    ///
    /// true when the builds are unedited since the slide was read
    public boolean isTimingUneditedSinceRead() {
        return readBuilds != null && readBuilds.equals(builds);
    }

    // whether the notes are the ones read from the source part, so a save over that package
    // can put its notes page back as it was (PptxWriter marks it, PackagePassthrough swaps it)
    boolean isNotesUneditedSinceRead() {
        return readNotes != null && !readNotes.isEmpty() && readNotes.equals(notes);
    }

    // how an OpenDocument writer wrote the slide when its file was read, when the reader took
    // one; every edit makes a new slide, which has none
    long readPrint;
    // the page's office:forms block as an OpenDocument reader read it, in pieces, with the
    // control id of each piece that is a control (null for the rest); a copy has none, and
    // the writer then falls back on each control's plain shape
    List<String> formParts;
    List<String> formIds;
    // the notes page's office:forms block as read, without controls, while the notes are
    // the ones read
    String notesForms;
    boolean printed;
    // whether readPrint is the PowerPoint writer's hash rather than the OpenDocument one
    boolean pptxPrint;

    /// Whether the slide is known to be written exactly as it was when its file was read, so
    /// a save can put the source page back verbatim with everything the model does not hold
    /// (custom shape geometry, forms, animation). Only a slide read from an OpenDocument or a
    /// PowerPoint (`.pptx`) presentation keeps what this compares against; for any other slide
    /// the answer is `false`.
    ///
    /// #### Parameters
    ///
    /// - `deck`: the presentation the slide is in, whose page size its layout depends on
    ///
    /// #### Returns
    ///
    /// true when the slide is unedited since it was read
    public boolean isUneditedSinceRead(Presentation deck) {
        if (!printed || deck == null) {
            return false;
        }
        try {
            long now = pptxPrint ? PptxWriter.fingerprint(deck, this)
                    : OdpWriter.fingerprint(deck, this);
            return now == readPrint;
        } catch (java.io.IOException e) {
            return false;
        }
    }
}
