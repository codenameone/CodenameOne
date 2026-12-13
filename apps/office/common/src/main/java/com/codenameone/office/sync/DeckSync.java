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
package com.codenameone.office.sync;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.SharedList;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedObject;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationListener;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.util.Base64;

import com.codename1.wordprocessing.Picture;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A presentation as shared objects: a list of slide ids, each slide's own properties
/// (background, notes, transition) as a last-writer-wins snapshot, and per slide a list
/// of element ids with each element a last-writer-wins snapshot. Two people moving
/// different shapes on one slide both keep their change; two people moving the same
/// shape end with one of the two positions, the same one everywhere.
public final class DeckSync implements PartSync {
    private static final List<SlideElement> NONE = new ArrayList<SlideElement>();
    private final PresentationModel model;
    private final CollabDocument doc;
    private final String prefix;
    private final Mirror mirror = new Mirror();
    private final Listener listener = new Listener();
    private final Map<String, Object> decoded = new HashMap<String, Object>();
    private boolean applying;
    private boolean issuing;
    // the review comments, beside the content
    private final CommentSync comments;

    /// A sync for a presentation.
    ///
    /// #### Parameters
    ///
    /// - `model`: the presentation being edited
    ///
    /// - `doc`: the collaborative document
    ///
    /// - `prefix`: the part's namespace, such as `root/`
    public DeckSync(PresentationModel model, CollabDocument doc, String prefix) {
        this.model = model;
        this.doc = doc;
        this.prefix = prefix;
        model.setIdSuffix("~" + doc.getReplica());
        model.addPresentationListener(mirror);
        doc.addListener(listener);
        comments = new CommentSync(doc, prefix, CommentSides.slides(model));
    }

    private SharedList slides() {
        return doc.getList(prefix + "slides");
    }

    private SharedMap shells() {
        return doc.getMap(prefix + "slide");
    }

    private SharedList elements(String slideId) {
        return doc.getList(prefix + "e/" + slideId);
    }

    // the deck's own settings: "size" is "width height" in points
    private SharedMap deck() {
        return doc.getMap(prefix + "deck");
    }

    private static String sizeOf(Presentation p) {
        return p.width + " " + p.height;
    }

    // the presentation at the shared size, or as it is when none is shared or it cannot be read
    private static Presentation sized(Presentation p, String size) {
        int sp = size == null ? -1 : size.indexOf(' ');
        if (sp < 0) {
            return p;
        }
        try {
            float w = Float.parseFloat(size.substring(0, sp));
            float h = Float.parseFloat(size.substring(sp + 1));
            return w > 0 && h > 0 && (Float.compare(w, p.width) != 0 || Float.compare(h, p.height) != 0) ? p.withSize(w, h) : p;
        } catch (NumberFormatException bad) {
            return p;
        }
    }

    private SharedMap elementData() {
        return doc.getMap(prefix + "el");
    }

    private ClipBlobs blobs;

    /// Sends the deck's streamed clips as blobs beside the snapshot, referenced from it,
    /// rather than inside it; a peer fetches each one when it is first played. Without
    /// this a streamed clip is read whole into the slide it is on.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where the session keeps the clips, or null to send them inline
    public void setClipBlobs(ClipBlobs blobs) {
        this.blobs = blobs;
    }

    /// Starts keeping the clips as blobs in a document that already holds them inline: every
    /// element holding a streamed clip is written again, as a reference, so the next snapshot
    /// carries references only. Used when a session starts over a deck that was being edited.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where the session keeps the clips
    public void shareClips(ClipBlobs blobs) {
        this.blobs = blobs;
        issuing = true;
        doc.beginGroup();
        try {
            for (Slide s : model.getPresentation().slides) {
                for (SlideElement e : s.elements) {
                    if (holdsStreamedClip(e)) {
                        elementData().put(e.id, elementOf(s, e));
                    }
                }
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    private static boolean holdsStreamedClip(SlideElement e) {
        if (e instanceof com.codename1.presentation.PictureElement) {
            Picture m = ((com.codename1.presentation.PictureElement) e).media;
            return m != null && m.isStreamed();
        }
        if (e instanceof com.codename1.presentation.GroupElement) {
            for (SlideElement c : ((com.codename1.presentation.GroupElement) e).children) {
                if (holdsStreamedClip(c)) {
                    return true;
                }
            }
        }
        return false;
    }

    // the slide with its streamed clips as references (outgoing) or the references as
    // clips (incoming); the elements keep their ids, so nothing reads as an edit
    private static List<SlideElement> swapClips(ClipBlobs blobs, List<SlideElement> in, boolean outgoing)
            throws IOException {
        List<SlideElement> out = new ArrayList<SlideElement>(in.size());
        for (SlideElement e : in) {
            if (e instanceof com.codename1.presentation.PictureElement) {
                com.codename1.presentation.PictureElement pe = (com.codename1.presentation.PictureElement) e;
                if (outgoing && pe.media != null && pe.media.isStreamed()) {
                    out.add(pe.withMedia(blobs.reference(pe.media)));
                    continue;
                }
                if (!outgoing && ClipBlobs.isReference(pe.media)) {
                    out.add(pe.withMedia(blobs.resolve(pe.media)));
                    continue;
                }
            } else if (e instanceof com.codename1.presentation.GroupElement) {
                com.codename1.presentation.GroupElement g = (com.codename1.presentation.GroupElement) e;
                out.add(g.withChildren(swapClips(blobs, g.children, outgoing)));
                continue;
            }
            out.add(e);
        }
        return out;
    }

    private String encode(Slide slide) {
        // comments travel through CommentSync, one entry each; inside the slide's snapshot a
        // reply on one replica and a resolve on another would overwrite each other whole
        Slide s = slide.getComments().isEmpty() ? slide : slide.withComments(null);
        if (blobs != null) {
            try {
                s = s.withElements(swapClips(blobs, s.elements, true));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot share the clips of slide " + slide.id, e);
            }
        }
        List<Slide> one = new ArrayList<Slide>();
        one.add(s);
        // a slide travels as native bytes; a clip the deck streams from its file is read
        // whole and Base64 encoded here unless the session keeps clips as blobs
        // (setClipBlobs), when only a reference to it is
        try {
            // the layouts and master travel once, under the deck's own key, not in every slide
            return Base64.encodeNoNewline(model.getPresentation().withSlides(one).withoutRecording()
                    .withLayouts(null).withMaster(null).toBytes(Presentation.Format.NATIVE));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode slide " + s.id, e);
        }
    }

    private Slide decodeSlide(String v) {
        if (v == null) {
            return null;
        }
        Object c = decoded.get(v);
        if (c instanceof Slide) {
            return (Slide) c;
        }
        try {
            Presentation p = Presentation.read(Base64.decode(v.getBytes(StandardCharsets.UTF_8)));
            Slide s = p.slides.isEmpty() ? null : p.slides.get(0);
            if (s != null && blobs != null) {
                s = s.withElements(swapClips(blobs, s.elements, false));
            }
            if (s != null) {
                decoded.put(v, s);
            }
            return s;
        } catch (IOException e) {
            return null;
        }
    }

    private String shellOf(Slide s) {
        return encode(s.withElements(NONE));
    }

    private String elementOf(Slide s, SlideElement e) {
        List<SlideElement> one = new ArrayList<SlideElement>();
        one.add(e);
        return encode(s.withElements(one).withNotes(new ArrayList<com.codename1.wordprocessing.Block>()));
    }

    private SlideElement decodeElement(String v) {
        Slide s = decodeSlide(v);
        return s == null || s.elements.isEmpty() ? null : s.elements.get(0);
    }

    private void writeSlide(int index, Slide s) {
        slides().insert(index, s.id);
        shells().put(s.id, shellOf(s));
        SharedList els = elements(s.id);
        for (SlideElement e : s.elements) {
            els.add(e.id);
            elementData().put(e.id, elementOf(s, e));
        }
    }

    @Override
    public void seed() {
        issuing = true;
        doc.beginGroup();
        try {
            deck().put("size", sizeOf(model.getPresentation()));
            List<Slide> all = model.getPresentation().slides;
            for (int i = 0; i < all.size(); i++) {
                writeSlide(i, all.get(i));
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
        comments.seed();
        doc.clearHistory();
    }

    private Slide sharedSlide(String id) {
        Slide shell = decodeSlide(shells().get(id));
        if (shell == null) {
            return null;
        }
        List<SlideElement> els = new ArrayList<SlideElement>();
        for (String eid : elements(id).toList()) {
            SlideElement e = decodeElement(elementData().get(eid));
            if (e != null) {
                els.add(e);
            }
        }
        Slide here = find(model.getPresentation().slides, id);
        Slide out = shell.withElements(els);
        return here == null || here.getComments().isEmpty() ? out : out.withComments(here.getComments());
    }

    // the layouts and master as one shared value: a deck with no slides holding them
    private static String layoutsOf(Presentation p) {
        try {
            return Base64.encodeNoNewline(p.withSlides(new ArrayList<Slide>()).withoutRecording()
                    .toBytes(Presentation.Format.NATIVE));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode the layouts", e);
        }
    }

    // the presentation with the shared layouts and master, as it is when none are shared
    private static Presentation withSharedLayouts(Presentation p, String v) {
        if (v == null) {
            return p;
        }
        try {
            Presentation l = Presentation.read(Base64.decode(v.getBytes(StandardCharsets.UTF_8)));
            return p.withLayouts(l.getLayouts()).withMaster(l.getMaster());
        } catch (IOException e) {
            return p;
        }
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    /// Rebuilds the presentation's slides from the shared objects.
    private void rebuild() {
        List<Slide> out = new ArrayList<Slide>();
        for (String id : slides().toList()) {
            Slide s = sharedSlide(id);
            if (s != null) {
                out.add(s);
            }
        }
        applying = true;
        try {
            model.setPresentation(withSharedLayouts(sized(model.getPresentation(), deck().get("size")),
                    deck().get("layouts")).withSlides(out));
        } finally {
            applying = false;
        }
    }

    @Override
    public void load() {
        rebuild();
        comments.load();
    }

    @Override
    public void detach() {
        comments.detach();
        model.removePresentationListener(mirror);
        doc.removeListener(listener);
    }

    private static Slide find(List<Slide> slides, String id) {
        for (Slide s : slides) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    /// Model edits into operations.
    private final class Mirror implements PresentationListener {
        @Override
        public void presentationChanged(PresentationModel m, Presentation before, Presentation after) {
            if (applying) {
                return;
            }
            issuing = true;
            doc.beginGroup();
            try {
                if (Float.compare(before.width, after.width) != 0 || Float.compare(before.height, after.height) != 0) {
                    deck().put("size", sizeOf(after));
                }
                // the layouts and master are one value: concurrent layout edits settle on one
                // replica's set, the same on every replica
                if (!before.getLayouts().equals(after.getLayouts())
                        || !same(before.getMaster(), after.getMaster())) {
                    deck().put("layouts", layoutsOf(after));
                }
                SharedList order = slides();
                for (int i = order.size() - 1; i >= 0; i--) {
                    if (find(after.slides, order.get(i)) == null) {
                        order.remove(i, 1);
                    }
                }
                List<String> ids = order.toList();
                for (int i = 0; i < after.slides.size(); i++) {
                    Slide s = after.slides.get(i);
                    int at = ids.indexOf(s.id);
                    if (at < 0) {
                        writeSlide(Math.min(i, order.size()), s);
                    } else {
                        if (at != i) {
                            order.move(at, i);
                        }
                        Slide was = find(before.slides, s.id);
                        if (was != s) { //NOPMD CompareObjectsWithEquals - slides are immutable, a new object is a change
                            slideChanged(was, s);
                        }
                    }
                    ids = order.toList();
                }
            } finally {
                doc.endGroup();
                issuing = false;
            }
        }

        private void slideChanged(Slide was, Slide s) {
            String shell = shellOf(s);
            if (!shell.equals(shells().get(s.id))) {
                shells().put(s.id, shell);
            }
            SharedList els = elements(s.id);
            for (int i = els.size() - 1; i >= 0; i--) {
                boolean kept = false;
                for (SlideElement e : s.elements) {
                    if (e.id.equals(els.get(i))) {
                        kept = true;
                        break;
                    }
                }
                if (!kept) {
                    els.remove(i, 1);
                }
            }
            List<String> ids = els.toList();
            for (int i = 0; i < s.elements.size(); i++) {
                SlideElement e = s.elements.get(i);
                int at = ids.indexOf(e.id);
                if (at < 0) {
                    els.insert(Math.min(i, els.size()), e.id);
                    elementData().put(e.id, elementOf(s, e));
                } else {
                    if (at != i) {
                        els.move(at, i);
                    }
                    SlideElement old = null;
                    if (was != null) {
                        for (SlideElement o : was.elements) {
                            if (o.id.equals(e.id)) {
                                old = o;
                                break;
                            }
                        }
                    }
                    if (old != e) { //NOPMD CompareObjectsWithEquals - elements are immutable, a new object is a change
                        elementData().put(e.id, elementOf(s, e));
                    }
                }
                ids = els.toList();
            }
        }
    }

    /// Operations this replica did not issue from the model, into the model.
    private final class Listener extends CollabAdapter {
        private void touched(SharedObject o) {
            if (!issuing && o.getName().startsWith(prefix)) {
                rebuild();
            }
        }

        @Override
        public void inserted(SharedObject object, int index, String value, boolean remote) {
            touched(object);
        }

        @Override
        public void deleted(SharedObject object, int index, String value, boolean remote) {
            touched(object);
        }

        @Override
        public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
            touched(map);
        }
    }
}
