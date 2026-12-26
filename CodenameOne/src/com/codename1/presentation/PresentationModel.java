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
import java.util.List;

/// The editable, undoable facade of a `Presentation`, the way `DocumentModel` is for a word
/// processing document.
///
/// Every edit replaces the immutable presentation and records the one it replaced, so undo
/// and redo are exact. Edits between `beginGroup` and `endGroup` undo as one step -- a drag
/// that moves a shape through a hundred positions is one undo. Listeners hear every change,
/// which is how a `SlideView` and its thumbnails follow the model.
///
/// ```java
/// import com.codename1.wordprocessing.TextStyle;
///
/// PresentationModel model = new PresentationModel(new Presentation());
/// String slideId = model.addSlide(-1);
/// model.addElement(0, ShapeElement.textBox(model.newId('e'), 60, 40, 840, 90,
///         TextFrame.of("t", "Quarterly review", TextStyle.DEFAULT.withSize(40), "center")));
/// model.undo();
/// ```
public final class PresentationModel {
    private String idSuffix = "";
    private Presentation presentation;
    private final List<Presentation> undo = new ArrayList<Presentation>();
    private final List<Presentation> redo = new ArrayList<Presentation>();
    // the edit state each undo and redo entry restores, parallel to the two stacks
    private final List<Integer> undoStates = new ArrayList<Integer>();
    private final List<Integer> redoStates = new ArrayList<Integer>();
    private int editState;
    private int editStateCounter;
    private final List<PresentationListener> listeners = new ArrayList<PresentationListener>();
    private int undoLimit = 100;
    private int groupDepth;
    private boolean groupRecorded;

    /// A model of an empty presentation.
    public PresentationModel() {
        this(new Presentation());
    }

    /// A model of a presentation.
    ///
    /// #### Parameters
    ///
    /// - `presentation`: the presentation, not null
    public PresentationModel(Presentation presentation) {
        if (presentation == null) {
            throw new IllegalArgumentException("presentation");
        }
        this.presentation = presentation;
    }

    /// The current presentation.
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation getPresentation() {
        return presentation;
    }

    /// Replaces the presentation as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new presentation
    public void setPresentation(Presentation value) {
        if (value == null) {
            throw new IllegalArgumentException("presentation");
        }
        if (value.equals(presentation) && value.nextId == presentation.nextId) {
            return;
        }
        if (groupDepth == 0 || !groupRecorded) {
            push(undo, undoStates, presentation);
            groupRecorded = groupDepth > 0;
        }
        redo.clear();
        redoStates.clear();
        replace(value);
    }

    /// Replaces the presentation and forgets the undo history, for opening another file.
    ///
    /// #### Parameters
    ///
    /// - `value`: the presentation
    public void reset(Presentation value) {
        if (value == null) {
            throw new IllegalArgumentException("presentation");
        }
        undo.clear();
        undoStates.clear();
        redo.clear();
        redoStates.clear();
        replace(value);
    }

    private void replace(Presentation value) {
        replace(value, ++editStateCounter);
    }

    private void replace(Presentation value, int state) {
        editState = state;
        Presentation before = presentation;
        presentation = value;
        PresentationListener[] l = listeners.toArray(new PresentationListener[listeners.size()]);
        for (PresentationListener listener : l) {
            listener.presentationChanged(this, before, value);
        }
    }

    private void push(List<Presentation> stack, List<Integer> states, Presentation p) {
        stack.add(p);
        states.add(Integer.valueOf(editState));
        while (stack.size() > undoLimit) {
            stack.remove(0);
            states.remove(0);
        }
    }

    /// Starts a group of edits that undo as one. Groups nest.
    public void beginGroup() {
        if (groupDepth == 0) {
            groupRecorded = false;
        }
        groupDepth++;
    }

    /// Ends a group started by `beginGroup`.
    public void endGroup() {
        if (groupDepth == 0) {
            throw new IllegalStateException("endGroup without beginGroup");
        }
        groupDepth--;
    }

    /// Identifies the content's place in the undo history. Every edit gives a new value, and
    /// undo and redo give back the value the content had then, so a host that remembers the
    /// value when it saves knows the content is back to what it saved when the two are equal.
    ///
    /// #### Returns
    ///
    /// the current edit state
    public int getEditState() {
        return editState;
    }

    /// True when there is an edit to undo.
    ///
    /// #### Returns
    ///
    /// true when undo is possible
    public boolean canUndo() {
        return !undo.isEmpty();
    }

    /// True when there is an undone edit to redo.
    ///
    /// #### Returns
    ///
    /// true when redo is possible
    public boolean canRedo() {
        return !redo.isEmpty();
    }

    /// Undoes the last edit or group.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to undo
    public boolean undo() {
        if (undo.isEmpty()) {
            return false;
        }
        // an edit after this starts a step of its own even inside an open group, so what
        // was undone cannot be swallowed into the group's old step
        groupRecorded = false;
        push(redo, redoStates, presentation);
        replace(undo.remove(undo.size() - 1), undoStates.remove(undoStates.size() - 1).intValue());
        return true;
    }

    /// Redoes the last undone edit.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to redo
    public boolean redo() {
        if (redo.isEmpty()) {
            return false;
        }
        groupRecorded = false;
        push(undo, undoStates, presentation);
        replace(redo.remove(redo.size() - 1), redoStates.remove(redoStates.size() - 1).intValue());
        return true;
    }

    /// Sets how many edits are kept for undo; the default is 100.
    ///
    /// #### Parameters
    ///
    /// - `limit`: at least 1
    public void setUndoLimit(int limit) {
        undoLimit = Math.max(1, limit);
        while (undo.size() > undoLimit) {
            undo.remove(0);
            undoStates.remove(0);
        }
    }

    /// Adds a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addPresentationListener(PresentationListener l) {
        listeners.add(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removePresentationListener(PresentationListener l) {
        listeners.remove(l);
    }

    /// Appends `suffix` to every id this model issues from now on. Two models editing
    /// copies of one presentation concurrently (collaborators, each on their own device) issue
    /// ids from the same counter; giving each a different suffix keeps what one of them
    /// adds from taking the id of what the other adds.
    ///
    /// #### Parameters
    ///
    /// - `suffix`: the suffix, or null for none
    public void setIdSuffix(String suffix) {
        idSuffix = suffix == null ? "" : suffix;
    }

    /// Reserves an id no slide or element has. Reserving is not an edit.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: the letter the id starts with
    ///
    /// #### Returns
    ///
    /// the id
    public String newId(char prefix) {
        String id = presentation.newId(prefix) + idSuffix;
        presentation = presentation.withNextId(presentation.nextId + 1);
        return id;
    }

    /// The number of slides.
    ///
    /// #### Returns
    ///
    /// the count
    public int getSlideCount() {
        return presentation.slides.size();
    }

    /// A slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// #### Returns
    ///
    /// the slide
    public Slide getSlide(int index) {
        return presentation.slides.get(index);
    }

    /// Adds an empty white slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position, or -1 for the end
    ///
    /// #### Returns
    ///
    /// the new slide's id
    public String addSlide(int index) {
        String id = newId('s');
        insertSlide(index, new Slide(id));
        return id;
    }

    /// Inserts a slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position, or -1 for the end
    ///
    /// - `slide`: the slide
    public void insertSlide(int index, Slide slide) {
        int at = index < 0 || index > getSlideCount() ? getSlideCount() : index;
        setPresentation(presentation.insert(at, slide));
    }

    /// Replaces a slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    ///
    /// - `slide`: the slide
    public void setSlide(int index, Slide slide) {
        setPresentation(presentation.withSlide(index, slide));
    }

    /// Removes a slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position
    public void removeSlide(int index) {
        setPresentation(presentation.remove(index));
    }

    /// Moves a slide.
    ///
    /// #### Parameters
    ///
    /// - `from`: its position
    ///
    /// - `to`: the position it ends up at
    public void moveSlide(int from, int to) {
        if (from == to) {
            return;
        }
        List<Slide> l = new ArrayList<Slide>(presentation.slides);
        Slide s = l.remove(from);
        l.add(Math.max(0, Math.min(l.size(), to)), s);
        setPresentation(presentation.withSlides(l));
    }

    /// Copies a slide after itself, giving the copy and its elements new ids.
    ///
    /// #### Parameters
    ///
    /// - `index`: the slide
    ///
    /// #### Returns
    ///
    /// the copy's id
    public String duplicateSlide(int index) {
        Slide s = getSlide(index);
        List<SlideElement> copies = new ArrayList<SlideElement>();
        List<Build> builds = new ArrayList<Build>();
        for (SlideElement e : s.elements) {
            SlideElement c = copy(e);
            copies.add(c);
            for (Build b : s.builds) {
                if (b.elementId.equals(e.id)) {
                    builds.add(b.withElement(c.id));
                }
            }
        }
        String id = newId('s');
        insertSlide(index + 1, s.withId(id).withElements(copies).withBuilds(builds));
        return id;
    }

    private SlideElement copy(SlideElement e) {
        if (e instanceof GroupElement) {
            List<SlideElement> kids = new ArrayList<SlideElement>();
            for (SlideElement k : ((GroupElement) e).children) {
                kids.add(copy(k));
            }
            return ((GroupElement) e.withId(newId('e'))).withChildren(kids);
        }
        return e.withId(newId('e'));
    }

    /// Adds an element in front of the others.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `element`: the element
    public void addElement(int slide, SlideElement element) {
        Slide s = getSlide(slide);
        setSlide(slide, s.insert(s.elements.size(), element));
    }

    /// Replaces an element, found by its id among a slide's top level elements.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `element`: the new element, with the id of the one it replaces
    ///
    /// #### Returns
    ///
    /// false when the slide has no element with that id. A locked element stays locked:
    /// only `setLocked` unlocks one.
    public boolean replaceElement(int slide, SlideElement element) {
        SlideElement old = getSlide(slide).find(element.id);
        if (old != null && old.isLocked()) {
            element = element.withLocked(true);
        }
        return putElement(slide, element);
    }

    /// Locks or unlocks an element, as one undo step.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: the element, inside a group too
    ///
    /// - `locked`: true to lock
    ///
    /// #### Returns
    ///
    /// false when there is no such element
    public boolean setLocked(int slide, String elementId, boolean locked) {
        SlideElement e = getSlide(slide).find(elementId);
        return e != null && putElement(slide, e.withLocked(locked));
    }

    private boolean putElement(int slide, SlideElement element) {
        Slide s = getSlide(slide);
        // inside groups too: find() looks there, so every edit that finds an element must
        // be able to put it back
        List<SlideElement> out = replaceDeep(s.elements, element, 0);
        if (out == null) {
            return false;
        }
        setSlide(slide, s.withElements(out));
        return true;
    }

    /// The list with the element of the same id replaced, rebuilding the groups on its
    /// path; null when it is not there.
    private static List<SlideElement> replaceDeep(List<SlideElement> list, SlideElement element,
            int depth) {
        for (int i = 0; i < list.size(); i++) {
            SlideElement e = list.get(i);
            SlideElement r = null;
            if (e.id.equals(element.id)) {
                r = element;
            } else if (e instanceof GroupElement && depth < 64) {
                List<SlideElement> inner = replaceDeep(((GroupElement) e).children, element,
                        depth + 1);
                if (inner != null) {
                    r = ((GroupElement) e).withChildren(inner);
                }
            }
            if (r != null) {
                List<SlideElement> out = new ArrayList<SlideElement>(list);
                out.set(i, r);
                return out;
            }
        }
        return null;
    }

    /// Removes an element and its builds.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: the element
    ///
    /// #### Returns
    ///
    /// false when there is no such element, or it is locked
    public boolean removeElement(int slide, String elementId) {
        Slide s = getSlide(slide);
        int i = s.indexOf(elementId);
        if (i < 0 || s.elements.get(i).isLocked()) {
            return false;
        }
        setSlide(slide, s.remove(i));
        return true;
    }

    /// Moves an element in the painting order.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: the element
    ///
    /// - `to`: its new position, 0 at the back
    ///
    /// #### Returns
    ///
    /// false when there is no such element
    public boolean moveElement(int slide, String elementId, int to) {
        Slide s = getSlide(slide);
        int i = s.indexOf(elementId);
        if (i < 0) {
            return false;
        }
        List<SlideElement> l = new ArrayList<SlideElement>(s.elements);
        SlideElement e = l.remove(i);
        l.add(Math.max(0, Math.min(l.size(), to)), e);
        setSlide(slide, s.withElements(l));
        return true;
    }

    /// Moves and resizes an element.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: the element
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    ///
    /// #### Returns
    ///
    /// false when there is no such element, or it is locked
    public boolean setBounds(int slide, String elementId, float x, float y, float width,
            float height) {
        SlideElement e = getSlide(slide).find(elementId);
        return e != null && !e.isLocked() && replaceElement(slide, e.withBounds(x, y, width, height));
    }

    /// Rotates an element.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: the element
    ///
    /// - `degrees`: clockwise
    ///
    /// #### Returns
    ///
    /// false when there is no such element, or it is locked
    public boolean setRotation(int slide, String elementId, float degrees) {
        SlideElement e = getSlide(slide).find(elementId);
        return e != null && !e.isLocked() && replaceElement(slide, e.withRotation(degrees));
    }

    /// Replaces a shape's text.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementId`: a `ShapeElement`
    ///
    /// - `blocks`: the new text
    ///
    /// #### Returns
    ///
    /// false when there is no such shape
    public boolean setText(int slide, String elementId, List<Block> blocks) {
        SlideElement e = getSlide(slide).find(elementId);
        if (!(e instanceof ShapeElement)) {
            return false;
        }
        ShapeElement s = (ShapeElement) e;
        TextFrame f = s.text == null ? new TextFrame(blocks) : s.text.withBlocks(blocks);
        return replaceElement(slide, s.withText(f));
    }

    /// Replaces a slide's speaker notes.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `blocks`: the notes
    public void setNotes(int slide, List<Block> blocks) {
        setSlide(slide, getSlide(slide).withNotes(blocks));
    }

    /// Replaces a slide's transition.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `transition`: the transition
    public void setTransition(int slide, Transition transition) {
        setSlide(slide, getSlide(slide).withTransition(transition));
    }

    /// Appends a build to a slide's animation.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `build`: the build
    public void addBuild(int slide, Build build) {
        Slide s = getSlide(slide);
        List<Build> l = new ArrayList<Build>(s.builds);
        l.add(build);
        setSlide(slide, s.withBuilds(l));
    }

    /// Gathers elements of a slide into one group, as one undo step. Each keeps its place;
    /// the group goes where the frontmost of them was in the painting order.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementIds`: the top level elements, two or more, none locked
    ///
    /// - `groupId`: the new group's id
    ///
    /// #### Returns
    ///
    /// false when fewer than two of them are on the slide, or one is locked
    public boolean group(int slide, List<String> elementIds, String groupId) {
        Slide s = getSlide(slide);
        List<SlideElement> kids = new ArrayList<SlideElement>();
        List<SlideElement> rest = new ArrayList<SlideElement>();
        int at = -1;
        for (SlideElement e : s.elements) {
            if (elementIds.contains(e.id)) {
                if (e.isLocked()) {
                    return false;
                }
                kids.add(e);
                at = rest.size();
            } else {
                rest.add(e);
            }
        }
        if (kids.size() < 2) {
            return false;
        }
        rest.add(at, GroupElement.of(groupId, kids));
        setSlide(slide, s.withElements(rest));
        return true;
    }

    /// Replaces a group by its elements, in its place in the painting order, as one undo
    /// step. A rotated group's rotation goes to each element, about the group's centre.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `groupId`: a top level, unlocked `GroupElement`
    ///
    /// #### Returns
    ///
    /// the ids of its elements, or null when there is no such group
    public List<String> ungroup(int slide, String groupId) {
        Slide s = getSlide(slide);
        int i = s.indexOf(groupId);
        SlideElement found = i < 0 ? null : s.elements.get(i);
        if (!(found instanceof GroupElement) || found.isLocked()) {
            return null;
        }
        GroupElement g = (GroupElement) found;
        List<SlideElement> out = new ArrayList<SlideElement>(s.elements);
        out.remove(i);
        List<String> ids = new ArrayList<String>();
        double a = Math.toRadians(g.rotation);
        float gcx = g.x + g.width / 2;
        float gcy = g.y + g.height / 2;
        for (SlideElement c : g.children) {
            SlideElement placed = c;
            if (g.rotation != 0) {
                double dx = c.x + c.width / 2 - gcx;
                double dy = c.y + c.height / 2 - gcy;
                float cx = (float) (gcx + dx * Math.cos(a) - dy * Math.sin(a));
                float cy = (float) (gcy + dx * Math.sin(a) + dy * Math.cos(a));
                placed = c.withTransform(cx - c.width / 2, cy - c.height / 2, c.width, c.height,
                        c.rotation + g.rotation, c.flipH, c.flipV);
            }
            out.add(i++, placed);
            ids.add(c.id);
        }
        setSlide(slide, s.withElements(out));
        return ids;
    }

    /// Spaces three or more elements evenly between the two outermost, as one undo step.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide index
    ///
    /// - `elementIds`: top level elements, none locked
    ///
    /// - `horizontal`: true to space them left to right, false top to bottom
    ///
    /// #### Returns
    ///
    /// false when fewer than three are on the slide, or one is locked
    public boolean distribute(int slide, List<String> elementIds, boolean horizontal) {
        Slide s = getSlide(slide);
        List<SlideElement> sel = new ArrayList<SlideElement>();
        for (SlideElement e : s.elements) {
            if (elementIds.contains(e.id)) {
                if (e.isLocked()) {
                    return false;
                }
                sel.add(e);
            }
        }
        int n = sel.size();
        if (n < 3) {
            return false;
        }
        // insertion sort by leading edge; selections are small
        for (int i = 1; i < n; i++) {
            SlideElement e = sel.get(i);
            int j = i;
            while (j > 0 && lead(sel.get(j - 1), horizontal) > lead(e, horizontal)) {
                sel.set(j, sel.get(j - 1));
                j--;
            }
            sel.set(j, e);
        }
        float start = lead(sel.get(0), horizontal);
        float end = 0;
        float sizes = 0;
        for (SlideElement e : sel) {
            end = Math.max(end, lead(e, horizontal) + size(e, horizontal));
            sizes += size(e, horizontal);
        }
        float gap = (end - start - sizes) / (n - 1);
        List<SlideElement> out = new ArrayList<SlideElement>(s.elements);
        float pos = start;
        for (SlideElement e : sel) {
            SlideElement moved = horizontal ? e.withBounds(pos, e.y, e.width, e.height)
                    : e.withBounds(e.x, pos, e.width, e.height);
            out.set(out.indexOf(e), moved);
            pos += size(e, horizontal) + gap;
        }
        setSlide(slide, s.withElements(out));
        return true;
    }

    private static float lead(SlideElement e, boolean horizontal) {
        return horizontal ? e.x : e.y;
    }

    private static float size(SlideElement e, boolean horizontal) {
        return horizontal ? e.width : e.height;
    }
}
