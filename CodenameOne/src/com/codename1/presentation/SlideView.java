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

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Stroke;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityChildProvider;
import com.codename1.ui.accessibility.AccessibilityCollectionInfo;
import com.codename1.ui.accessibility.AccessibilityCollectionItemInfo;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNode;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.MathUtil;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentListener;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import java.util.ArrayList;
import java.util.List;

/// An editor for a presentation: a strip of slide thumbnails, the slide being edited and its
/// speaker notes.
///
/// Tap an element to select it, drag it to move, drag a corner or edge handle to resize and
/// the round handle above it to rotate (snapping to 15 degrees); every drag is one undo step.
/// Double tap a shape to edit its text in place -- the editor is a
/// `com.codename1.wordprocessing.DocumentView`, so typing, selection, the clipboard and the
/// keyboard behave exactly as they do in a document. Every edit goes through the
/// `PresentationModel`, so `getModel().undo()` undoes it.
///
/// ```java
/// void edit(Form form, byte[] bytes) throws IOException {
///     PresentationModel model = new PresentationModel(Presentation.read(bytes));
///     SlideView editor = new SlideView(model);
///     form.add(BorderLayout.CENTER, editor);
///     editor.addShape("roundRect");
/// }
/// ```
public class SlideView extends Container {
    private static final int DESK = 0xe4e7eb;
    private static final int ACCENT = 0x1f6feb;
    // the width in pixels of the ring around the selected navigator thumbnail
    static final int SELECTION_RING = 3;
    // the hairline around a navigator thumbnail that is not selected
    static final int THUMB_EDGE = 0xc4c8ce;
    private static final float HANDLE_MM = 1.6f;

    private final PresentationModel model;
    private final SlideRenderer renderer = new SlideRenderer();
    private final EventDispatcher selectionListeners = new EventDispatcher();
    private final ThumbStrip thumbs = new ThumbStrip();
    private final Sorter sorter = new Sorter();
    private boolean sorterShown;
    private boolean notesShown = true;
    private final Canvas canvas = new Canvas();
    private final DocumentView notes;
    private final PresentationListener modelListener = new PresentationListener() {
        @Override
        public void presentationChanged(PresentationModel m, Presentation before,
                Presentation after) {
            if (slide >= after.slides.size()) {
                slide = Math.max(0, after.slides.size() - 1);
            }
            pruneSelection(after);
            if (!syncingNotes) {
                loadNotes();
            }
            thumbs.setShouldCalcPreferredSize(true);
            describedChanged();
            revalidateLater();
            repaint();
        }
    };
    private int slide;
    private String selection;
    // every selected id, the primary `selection` last
    private final List<String> selectedIds = new ArrayList<String>();
    private String[] findIds = new String[0];
    private boolean syncingNotes;
    private TextEdit textEdit;

    /// An editor of a model.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model every edit goes through
    public SlideView(PresentationModel model) {
        super(new BorderLayout());
        if (model == null) {
            throw new IllegalArgumentException("model");
        }
        this.model = model;
        setUIIDFinal("SlideView");
        notes = new DocumentView(new DocumentModel(new Document()));
        notes.setAccessibilityText(say("Speaker notes"));
        notes.setFitWidth(true);
        notes.setPreferredH(Display.getInstance().convertToPixels(22));
        notes.getModel().addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(DocumentModel m, Document before, Document after) {
                if (syncingNotes || getSlideCount() == 0) {
                    return;
                }
                syncingNotes = true;
                try {
                    SlideView.this.model.setNotes(slide, after.blocks);
                } finally {
                    syncingNotes = false;
                }
            }
        });
        add(BorderLayout.WEST, thumbs);
        add(BorderLayout.CENTER, canvas);
        add(BorderLayout.SOUTH, notes);
        loadNotes();
    }

    private int getSlideCount() {
        return model.getSlideCount();
    }

    /// True while the slide sorter shows every slide in a grid in place of the canvas.
    ///
    /// #### Returns
    ///
    /// true when the sorter is shown
    public boolean isSorterShown() {
        return sorterShown;
    }

    /// Shows the slide sorter, a grid of every slide where a tap opens a slide and a drag
    /// moves it, or goes back to editing the current slide.
    ///
    /// #### Parameters
    ///
    /// - `show`: true for the sorter
    public void setSorterShown(boolean show) {
        if (show == sorterShown) {
            return;
        }
        endTextEdit();
        sorterShown = show;
        removeComponent(show ? canvas : sorter);
        removeComponent(thumbs);
        if (show) {
            add(BorderLayout.CENTER, sorter);
        } else {
            add(BorderLayout.WEST, thumbs);
            add(BorderLayout.CENTER, canvas);
        }
        notes.setVisible(notesShown && !show);
        revalidate();
    }

    /// Shows or hides the speaker notes under the slide. A view that edits something with no
    /// notes of its own, such as the slide layouts, hides them: the empty notes page would
    /// otherwise show below the slide as if it were another one.
    ///
    /// #### Parameters
    ///
    /// - `shown`: false to hide the notes
    public void setNotesShown(boolean shown) {
        notesShown = shown;
        notes.setVisible(shown && !sorterShown);
        revalidate();
    }

    /// Whether the speaker notes are shown under the slide.
    ///
    /// #### Returns
    ///
    /// true when shown
    public boolean isNotesShown() {
        return notesShown;
    }

    private void loadNotes() {
        syncingNotes = true;
        try {
            List<Block> n = getSlideCount() == 0 ? new ArrayList<Block>()
                    : model.getSlide(slide).notes;
            notes.getModel().reset(new Document(n.isEmpty() ? placeholderNotes() : n, null, null,
                    1));
        } finally {
            syncingNotes = false;
        }
    }

    private static List<Block> placeholderNotes() {
        List<Block> l = new ArrayList<Block>();
        l.add(new Paragraph("notes", RichText.of("")));
        return l;
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        model.addPresentationListener(modelListener);
    }

    @Override
    protected void deinitialize() {
        // a drag or a text edit cut short by leaving the form must not leave an undo group
        // open, or every later edit would join it
        endTextEdit();
        canvas.endDrag();
        model.removePresentationListener(modelListener);
        super.deinitialize();
    }

    /// The model.
    ///
    /// #### Returns
    ///
    /// the model
    public PresentationModel getModel() {
        return model;
    }

    /// The renderer the slides are painted with.
    ///
    /// #### Returns
    ///
    /// the renderer
    public SlideRenderer getRenderer() {
        return renderer;
    }

    /// The notes editor, to hide it or style it.
    ///
    /// #### Returns
    ///
    /// the notes view
    public DocumentView getNotesView() {
        return notes;
    }

    /// The index of the slide being edited.
    ///
    /// #### Returns
    ///
    /// the index
    public int getSlideIndex() {
        return slide;
    }

    /// Edits another slide.
    ///
    /// #### Parameters
    ///
    /// - `index`: the slide
    public void setSlideIndex(int index) {
        if (index < 0 || index >= getSlideCount()) {
            throw new IndexOutOfBoundsException("slide " + index);
        }
        endTextEdit();
        slide = index;
        clearSelection();
        loadNotes();
        fireSelection();
        thumbs.reveal(index);
        repaint();
    }

    /// The id of the selected element, or null.
    ///
    /// #### Returns
    ///
    /// the id
    public String getSelection() {
        return selection;
    }

    /// Selects an element of the current slide.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the id, or null for nothing
    public void setSelection(String elementId) {
        if (elementId != null && (getSlideCount() == 0
                || model.getSlide(slide).find(elementId) == null)) {
            throw new IllegalArgumentException("No element " + elementId);
        }
        if (textEdit != null && !textEdit.id.equals(elementId)) {
            endTextEdit();
        }
        clearSelection();
        if (elementId != null) {
            selectedIds.add(elementId);
            selection = elementId;
        }
        fireSelection();
        canvas.repaint();
    }

    /// The ids of every selected element, the primary one (`getSelection()`) last.
    ///
    /// #### Returns
    ///
    /// a copy, empty when nothing is selected
    public List<String> getSelectedIds() {
        return new ArrayList<String>(selectedIds);
    }

    /// Selects several elements of the current slide; the last becomes the primary one.
    ///
    /// #### Parameters
    ///
    /// - `ids`: the ids, or null or empty for nothing
    public void setSelectedIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            setSelection(null);
            return;
        }
        for (String id : ids) {
            if (getSlideCount() == 0 || model.getSlide(slide).find(id) == null) {
                throw new IllegalArgumentException("No element " + id);
            }
        }
        String last = ids.get(ids.size() - 1);
        if (textEdit != null && (ids.size() > 1 || !textEdit.id.equals(last))) {
            endTextEdit();
        }
        clearSelection();
        for (String id : ids) {
            if (!selectedIds.contains(id)) {
                selectedIds.add(id);
            }
        }
        selectedIds.remove(last);
        selectedIds.add(last);
        selection = last;
        fireSelection();
        canvas.repaint();
    }

    /// Selects every element of the current slide.
    public void selectAll() {
        Slide s = currentSlide();
        List<String> ids = new ArrayList<String>();
        if (s != null) {
            for (SlideElement e : s.elements) {
                ids.add(e.id);
            }
        }
        setSelectedIds(ids);
    }

    private void clearSelection() {
        selectedIds.clear();
        selection = null;
    }

    private void toggleSelected(String id) {
        List<String> ids = getSelectedIds();
        if (!ids.remove(id)) {
            ids.add(id);
        }
        setSelectedIds(ids);
    }

    private void pruneSelection(Presentation after) {
        Slide s = after.slides.isEmpty() ? null : after.slides.get(slide);
        for (int i = selectedIds.size() - 1; i >= 0; i--) {
            if (s == null || s.find(selectedIds.get(i)) == null) {
                selectedIds.remove(i);
            }
        }
        selection = selectedIds.isEmpty() ? null : selectedIds.get(selectedIds.size() - 1);
    }

    /// Adds a listener told when the selection or the slide changes.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSelectionListener(ActionListener<ActionEvent> l) {
        selectionListeners.addListener(l);
    }

    /// Removes a selection listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSelectionListener(ActionListener<ActionEvent> l) {
        selectionListeners.removeListener(l);
    }

    private void fireSelection() {
        describedChanged();
        if (selectionListeners.hasListeners()) {
            selectionListeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Other));
        }
    }

    private Slide currentSlide() {
        return getSlideCount() == 0 ? null : model.getSlide(slide);
    }

    private SlideElement selected() {
        Slide s = currentSlide();
        return s == null || selection == null ? null : s.find(selection);
    }

    // ------------------------------------------------------------ editing commands

    /// Adds a preset shape in the middle of the slide and selects it.
    ///
    /// #### Parameters
    ///
    /// - `geometry`: a preset name, see `ShapeGeometry.presets()`
    ///
    /// #### Returns
    ///
    /// the new element's id
    public String addShape(String geometry) {
        Presentation p = model.getPresentation();
        float w = p.width / 4;
        float h = ShapeGeometry.isLine(geometry) ? 0 : p.height / 4;
        String id = model.newId('e');
        Theme t = p.theme;
        ShapeElement e = new ShapeElement(id, null, geometry, (p.width - w) / 2,
                (p.height - h) / 2, w, h, 0, false, false,
                ShapeGeometry.isLine(geometry) ? Fill.NO_FILL
                        : Fill.solid(t.color(Theme.ACCENT1)),
                new LineStyle(ShapeGeometry.isLine(geometry) ? t.color(Theme.DARK1)
                        : t.color(Theme.ACCENT1), 1.5f), null, null, null);
        return addAndSelect(e);
    }

    /// Adds a text box and starts editing it, its placeholder text selected so that what is
    /// typed replaces it.
    ///
    /// #### Returns
    ///
    /// the new element's id
    public String addTextBox() {
        Presentation p = model.getPresentation();
        String id = model.newId('e');
        TextFrame f = TextFrame.of(id + "p", "Text", TextStyle.DEFAULT.withSize(24)
                .withFont(p.theme.minorFont), Paragraph.LEFT);
        addAndSelect(ShapeElement.textBox(id, p.width / 4, p.height / 2 - 30, p.width / 2, 60,
                f));
        if (beginTextEdit(id)) {
            // the caret went in before the placeholder, and typing went in front of it
            textEdit.view.selectAll();
        }
        return id;
    }

    // A new element went exactly where the last one of its kind went, so a second text box
    // hid the first and looked like nothing had been added: each one steps down and right
    // past any element already at its place, starting over at the top left of the slide
    // when the next step would leave it.
    static SlideElement clearOfOthers(Slide s, SlideElement e, Presentation p) {
        if (s == null) {
            return e;
        }
        float step = Math.max(8, Math.min(p.width, p.height) / 24);
        float x = e.x;
        float y = e.y;
        boolean moved = false;
        for (int tries = 0; tries < 64 && occupied(s, x, y); tries++) {
            moved = true;
            x += step;
            y += step;
            if (x + e.width > p.width || y + e.height > p.height) {
                x = step * (tries % 8 + 1) / 2;
                y = x;
            }
        }
        return moved ? e.withBounds(x, y, e.width, e.height) : e;
    }

    private static boolean occupied(Slide s, float x, float y) {
        for (SlideElement o : s.elements) {
            if (Math.abs(o.x - x) < 1 && Math.abs(o.y - y) < 1) {
                return true;
            }
        }
        return false;
    }

    /// Adds a picture, fitted inside half the slide, and selects it.
    ///
    /// #### Parameters
    ///
    /// - `picture`: the picture
    ///
    /// #### Returns
    ///
    /// the new element's id
    public String addPicture(Picture picture) {
        Presentation p = model.getPresentation();
        float w = Math.max(1, picture.width);
        float h = Math.max(1, picture.height);
        float k = Math.min(1, Math.min(p.width / 2 / w, p.height / 2 / h));
        w *= k;
        h *= k;
        return addAndSelect(new PictureElement(model.newId('e'), picture, (p.width - w) / 2,
                (p.height - h) / 2, w, h));
    }

    private String addAndSelect(SlideElement e) {
        if (getSlideCount() == 0) {
            model.addSlide(-1);
            slide = 0;
        }
        e = clearOfOthers(currentSlide(), e, model.getPresentation());
        model.addElement(slide, e);
        setSelection(e.id);
        return e.id;
    }

    /// Removes the selected elements that are not locked, as one undo step.
    ///
    /// #### Returns
    ///
    /// false when nothing was removed
    public boolean deleteSelection() {
        if (selection == null) {
            return false;
        }
        endTextEdit();
        List<String> ids = getSelectedIds();
        boolean done = false;
        model.beginGroup();
        try {
            for (String id : ids) {
                done |= model.removeElement(slide, id);
            }
        } finally {
            model.endGroup();
        }
        // the model listener is only attached while the view is showing
        pruneSelection(model.getPresentation());
        fireSelection();
        return done;
    }

    /// Moves the selected element in front of every other.
    public void bringToFront() {
        if (selection != null) {
            model.moveElement(slide, selection, Integer.MAX_VALUE);
        }
    }

    /// Moves the selected element behind every other.
    public void sendToBack() {
        if (selection != null) {
            model.moveElement(slide, selection, 0);
        }
    }

    // ------------------------------------------------------------ text editing

    /// Starts editing a shape's text in place.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: a shape on the current slide
    ///
    /// #### Returns
    ///
    /// false when the element is not a shape
    public boolean beginTextEdit(String elementId) {
        Slide s = currentSlide();
        SlideElement e = s == null ? null : s.find(elementId);
        if (!(e instanceof ShapeElement) || ((ShapeElement) e).isLine()) {
            return false;
        }
        endTextEdit();
        clearSelection();
        selectedIds.add(elementId);
        selection = elementId;
        ShapeElement shape = (ShapeElement) e;
        TextFrame frame = shape.text == null ? new TextFrame(placeholderNotes()) : shape.text;
        textEdit = new TextEdit(elementId, frame);
        canvas.add(textEdit.view);
        canvas.revalidate();
        textEdit.view.requestFocus();
        fireSelection();
        return true;
    }

    /// The text editor while a shape's text is being edited, else null.
    ///
    /// #### Returns
    ///
    /// the editor
    public DocumentView getTextEditor() {
        return textEdit == null ? null : textEdit.view;
    }

    /// Ends in-place text editing; the text is already in the model.
    public void endTextEdit() {
        if (textEdit == null) {
            return;
        }
        TextEdit t = textEdit;
        textEdit = null;
        t.close();
        canvas.removeComponent(t.view);
        canvas.repaint();
    }

    /// The editing of one shape's text: a chromeless document view at the canvas scale whose
    /// every change replaces the shape's text, all of it one undo step.
    private final class TextEdit implements DocumentListener {
        final String id;
        final DocumentView view;
        final TextFrame frame;
        private boolean grouped;

        TextEdit(String id, TextFrame frame) {
            this.id = id;
            this.frame = frame;
            DocumentModel dm = new DocumentModel(new Document(frame.blocks, null, null, 1));
            // Escape ends the edit and leaves the box selected, so Delete and the arrows act
            // on the box again: the view took Escape for typing, and kept every key after it.
            view = new DocumentView(dm) {
                @Override
                public void onKeyCommand(int command, int modifiers) {
                    if (command == TextInputClient.KEY_ESCAPE) {
                        escape();
                    } else {
                        super.onKeyCommand(command, modifiers);
                    }
                }

                @Override
                public void keyPressed(int keyCode) {
                    if (keyCode == 27) {
                        escape();
                    } else {
                        super.keyPressed(keyCode);
                    }
                }
           
                // a theme that colours DocumentView painted that colour over the slide, black
                // in dark mode under dark text: the editor stays transparent through every
                // refresh, as the mode switch refreshes the theme with no merge
                // the view is transparent, and a repaint of it alone was filled in behind with
                // the canvas's style colour, the desk (black in dark mode), not the slide the
                // canvas paints: the slide goes under it first
                @Override
                public void paintBackgrounds(Graphics g) {
                    super.paintBackgrounds(g);
                    int tx = canvas.getAbsoluteX() - canvas.getX();
                    int ty = canvas.getAbsoluteY() - canvas.getY();
                    g.translate(tx, ty);
                    canvas.paintUnder(g);
                    g.translate(-tx, -ty);
                }

                @Override
                protected void refreshTheme(String id, boolean merge) {
                    super.refreshTheme(id, merge);
                    clearChrome(this);
                }
            };
            Slide on = currentSlide();
            SlideElement edited = on == null ? null : on.find(id);
            view.setAccessibilityText(edited != null && isTitle(edited) ? say("Slide title") : say("Slide text"));
            view.setChromeless(true);
            clearChrome(view);
            dm.addDocumentListener(this);
        }

        @Override
        public void documentChanged(DocumentModel m, Document before, Document after) {
            if (!grouped) {
                model.beginGroup();
                grouped = true;
            }
            model.setText(slide, id, after.blocks);
        }

        private void clearChrome(Component c) {
            c.getAllStyles().setBgTransparency(0);
            c.getAllStyles().setPadding(0, 0, 0, 0);
            c.getAllStyles().setMargin(0, 0, 0, 0);
            c.getAllStyles().setBorder(null);
        }

        // After the key has been handled: the view is still delivering it, and removing it
        // ends its text input session.
        void escape() {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    if (textEdit == TextEdit.this) { //NOPMD CompareObjectsWithEquals
                        endTextEdit();
                        canvas.requestFocus();
                    }
                }
            });
        }

        void close() {
            view.getModel().removeDocumentListener(this);
            if (grouped) {
                model.endGroup();
                grouped = false;
            }
        }
    }

    // ------------------------------------------------------------ the canvas

    // how far the slide is enlarged past fitting the canvas, and the slide point at the middle
    private float zoom = 1;

    private final EventDispatcher zoomListeners =
            new EventDispatcher();

    /// Adds a listener told after the zoom changed, by a command, a pinch or a fit; the
    /// event's source is this view. A zoom control showing the percentage follows it.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addZoomListener(ActionListener l) {
        zoomListeners.addListener(l);
    }

    /// Removes a listener `addZoomListener` added.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeZoomListener(ActionListener l) {
        zoomListeners.removeListener(l);
    }

    private void fireZoomChanged() {
        zoomListeners.fireActionEvent(new ActionEvent(this));
    }
    private float viewX = -1;
    private float viewY = -1;
    // the snapping grid, in slide points; 0 when off
    private float grid;

    /// How much larger than fitting the canvas the slide is drawn.
    ///
    /// #### Returns
    ///
    /// the zoom, 1 for the whole slide in view
    public float getZoom() {
        return zoom;
    }

    /// Enlarges or shrinks the slide from fitting the canvas, between a quarter and four
    /// times. Zooming in brings the selection, or the slide's middle, to the middle of the view.
    ///
    /// #### Parameters
    ///
    /// - `z`: the zoom, 1 to fit
    public void setZoom(float z) {
        zoom = Math.max(0.25f, Math.min(4f, z));
        Slide sl = currentSlide();
        String sel = getSelection();
        SlideElement e = sl == null || sel == null ? null : sl.find(sel);
        Presentation p = model.getPresentation();
        viewX = e != null ? e.x + e.width / 2 : p.width / 2;
        viewY = e != null ? e.y + e.height / 2 : p.height / 2;
        describedChanged();
        canvas.repaint();
        fireZoomChanged();
    }

    /// Moves the view over an enlarged slide.
    ///
    /// #### Parameters
    ///
    /// - `dx`: slide points to the right
    /// - `dy`: slide points down
    public void panBy(float dx, float dy) {
        Presentation p = model.getPresentation();
        viewX = (viewX < 0 ? p.width / 2 : viewX) + dx;
        viewY = (viewY < 0 ? p.height / 2 : viewY) + dy;
        describedChanged();
        canvas.repaint();
    }

    /// The spacing of the grid shapes snap to while they are moved or sized, and that is
    /// drawn over the slide.
    ///
    /// #### Returns
    ///
    /// the spacing in slide points, 0 when there is no grid
    public float getGrid() {
        return grid;
    }

    /// Shows a grid and snaps moved and sized shapes to it.
    ///
    /// #### Parameters
    ///
    /// - `points`: the spacing in slide points, 0 for none
    public void setGrid(float points) {
        grid = Math.max(0, points);
        canvas.repaint();
    }

    // smart guides: while a shape moves its edges and middle snap to the slide's and the
    // other shapes', and the line it snapped to is drawn
    private boolean guides;
    private float guideX = -1;
    private float guideY = -1;

    /// True when moved shapes snap to the edges and middles of the slide and of other shapes.
    ///
    /// #### Returns
    ///
    /// true when guides are on
    public boolean isGuides() {
        return guides;
    }

    /// Turns alignment guides on or off.
    ///
    /// #### Parameters
    ///
    /// - `on`: true for guides
    public void setGuides(boolean on) {
        guides = on;
        canvas.repaint();
    }

    // the offset that brings one of a moving shape's three lines onto the nearest target
    // line within reach, and records it; the offset unchanged when none is near
    private float guide(float start, float size, float d, boolean horizontal, float reach) {
        Presentation p = model.getPresentation();
        Slide sl = currentSlide();
        float total = horizontal ? p.width : p.height;
        float best = reach;
        float found = Float.NaN;
        float line = -1;
        float[] mine = {start + d, start + d + size / 2, start + d + size};
        List<Float> targets = new ArrayList<Float>();
        targets.add(Float.valueOf(0));
        targets.add(Float.valueOf(total / 2));
        targets.add(Float.valueOf(total));
        if (sl != null) {
            for (SlideElement o : sl.elements) {
                if (selectedIds.contains(o.id)) {
                    continue;
                }
                float a = horizontal ? o.x : o.y;
                float b = horizontal ? o.width : o.height;
                targets.add(Float.valueOf(a));
                targets.add(Float.valueOf(a + b / 2));
                targets.add(Float.valueOf(a + b));
            }
        }
        for (Float t : targets) {
            for (float m : mine) {
                float gap = Math.abs(t.floatValue() - m);
                if (gap < best) {
                    best = gap;
                    found = d + t.floatValue() - m;
                    line = t.floatValue();
                }
            }
        }
        if (horizontal) {
            guideX = line;
        } else {
            guideY = line;
        }
        return Float.isNaN(found) ? d : found;
    }

    private float snap(float v) {
        return grid <= 0 ? v : Math.round(v / grid) * grid;
    }

    /// Where the slide is drawn in the canvas: x, y in canvas coordinates and the scale.
    float[] slideArea() {
        Presentation p = model.getPresentation();
        // 4mm round the slide, but 1.5mm on a phone-wide canvas, where 8mm of a 50mm
        // canvas left the slide noticeably smaller than the room it had
        int margin = Display.getInstance().convertToPixels(
                canvas.getWidth() < Display.getInstance().convertToPixels(60) ? 1.5f : 4f, com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        float w = Math.max(1, canvas.getWidth() - 2 * margin);
        float h = Math.max(1, canvas.getHeight() - 2 * margin);
        float scale = Math.min(w / p.width, h / p.height) * zoom;
        return new float[] {place(canvas.getWidth(), p.width, scale, viewX, margin),
            place(canvas.getHeight(), p.height, scale, viewY, margin), scale};
    }

    // a slide that fits is centred; a larger one puts the view point in the middle, never
    // leaving more than the margin past either edge
    private static float place(int room, float size, float scale, float view, int margin) {
        float drawn = size * scale;
        if (drawn + 2 * margin <= room || view < 0) {
            return (room - drawn) / 2;
        }
        float at = room / 2f - view * scale;
        return Math.max(room - drawn - margin, Math.min(margin, at));
    }

    /// A point of the shown slide, in slide points, as absolute screen pixels: where an
    /// overlay such as a comment marker is drawn for it.
    ///
    /// #### Parameters
    ///
    /// - `x`: slide x, in points
    /// - `y`: slide y, in points
    ///
    /// #### Returns
    ///
    /// `{x, y}` in absolute pixels
    public int[] toScreen(float x, float y) {
        float[] a = slideArea();
        return new int[] {canvas.getAbsoluteX() + Math.round(a[0] + x * a[2]),
            canvas.getAbsoluteY() + Math.round(a[1] + y * a[2])};
    }

    /// A point of the canvas, in absolute pixels, in slide points.
    float[] toSlide(int absX, int absY) {
        float[] a = slideArea();
        return new float[] {(absX - canvas.getAbsoluteX() - a[0]) / a[2],
            (absY - canvas.getAbsoluteY() - a[1]) / a[2]};
    }

    /// The corners and handle points of an element in slide points, rotated: 8 resize handles
    /// clockwise from the top left, then the rotation handle.
    static float[][] handles(SlideElement e, float handleOffset) {
        float[][] local = {
            {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};
        float cx = e.x + e.width / 2;
        float cy = e.y + e.height / 2;
        double a = Math.toRadians(e.rotation);
        float cos = (float) Math.cos(a);
        float sin = (float) Math.sin(a);
        float[][] out = new float[9][];
        for (int i = 0; i < 8; i++) {
            float lx = local[i][0] * e.width / 2;
            float ly = local[i][1] * e.height / 2;
            out[i] = new float[] {cx + lx * cos - ly * sin, cy + lx * sin + ly * cos};
        }
        float ly = -e.height / 2 - handleOffset;
        out[8] = new float[] {cx - ly * sin, cy + ly * cos};
        return out;
    }

    /// The resize directions of the 8 handles.
    private static final int[][] HANDLE_DIR = {
        {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};

    /// The element's box resized by dragging a handle by (`dx`, `dy`) slide points, keeping
    /// the opposite side where it is under any rotation.
    static float[] resize(SlideElement e, int handle, float dx, float dy) {
        double a = Math.toRadians(e.rotation);
        float cos = (float) Math.cos(a);
        float sin = (float) Math.sin(a);
        float ldx = dx * cos + dy * sin;
        float ldy = -dx * sin + dy * cos;
        int sx = HANDLE_DIR[handle][0];
        int sy = HANDLE_DIR[handle][1];
        float nw = Math.max(1, e.width + sx * ldx);
        float nh = e.height == 0 && sy == 0 ? 0 : Math.max(e.height == 0 ? 0 : 1,
                e.height + sy * ldy);
        float shx = sx * (nw - e.width) / 2;
        float shy = sy * (nh - e.height) / 2;
        float cx = e.x + e.width / 2 + shx * cos - shy * sin;
        float cy = e.y + e.height / 2 + shx * sin + shy * cos;
        return new float[] {cx - nw / 2, cy - nh / 2, nw, nh};
    }

    /// The rotation a drag of the rotation handle to a point gives, snapped near multiples
    /// of 15 degrees.
    static float rotationTo(SlideElement e, float px, float py) {
        float cx = e.x + e.width / 2;
        float cy = e.y + e.height / 2;
        double deg = Math.toDegrees(MathUtil.atan2(py - cy, px - cx)) + 90;
        // atan2 answers -180..180, so one turn at most brings it into 0..360
        if (deg < 0) {
            deg += 360;
        }
        if (deg >= 360) {
            deg -= 360;
        }
        double snap = Math.round(deg / 15) * 15.0;
        if (Math.abs(deg - snap) < 3) {
            deg = snap % 360;
        }
        return (float) deg;
    }

    /// Highlights the elements a find matched on the slide shown, until it is given an empty
    /// array or null. Ids not on the slide shown are ignored, so the caller can pass every
    /// match of the deck's current slide.
    ///
    /// #### Parameters
    ///
    /// - `ids`: the matched elements' ids
    public void setFindMatches(String[] ids) {
        if (ids == null) {
            findIds = new String[0];
        } else {
            findIds = new String[ids.length];
            System.arraycopy(ids, 0, findIds, 0, ids.length);
        }
        canvas.repaint();
    }

    /// The element ids a find highlights now.
    ///
    /// #### Returns
    ///
    /// a copy of the ids, empty when nothing is highlighted
    public String[] getFindMatches() {
        String[] out = new String[findIds.length];
        System.arraycopy(findIds, 0, out, 0, out.length);
        return out;
    }

    // A phrase a screen reader says, in the application's language: the English is its key, as
    // core's other spoken labels are, and {0}, {1} stand for the values, replaced in one pass so
    // a value that itself holds "{1}" is left as it is.
    private static String say(String english, String... values) {
        String t = UIManager.getInstance().localize(english, english);
        StringBuilder b = new StringBuilder(t.length() + 16);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int v = c == '{' && i + 2 < t.length() && t.charAt(i + 2) == '}' ? t.charAt(i + 1) - '0' : -1;
            if (v >= 0 && v < values.length) {
                b.append(values[v]);
                i += 2;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    // ------------------------------------------------------------ screen readers

    // A screen reader cannot read a painted slide. The slide being edited is read as "Slide 2
    // of 5", and what is on it as a node per element where it is drawn: the title first as a
    // heading, then the rest in the slide's own order, which is the order PowerPoint reads them
    // in; text by what it says, a picture by its alternative text. Activating an element
    // selects it and activating it again edits its text, as two taps do. Scrolling moves to
    // the next or the previous slide. Each thumbnail is a stop of its own, and so is each
    // slide in the sorter.

    // What a screen reader is told changed: another slide, another selection, an edit, or
    // the slide moved under a zoom or a pan.
    private void describedChanged() {
        int change = AccessibilityManager.CHANGE_STRUCTURE | AccessibilityManager.CHANGE_CONTENT
                | AccessibilityManager.CHANGE_STATE | AccessibilityManager.CHANGE_BOUNDS;
        canvas.accessibilityChanged(change);
        thumbs.accessibilityChanged(change);
        sorter.accessibilityChanged(change);
    }

    // "Slide 2 of 5: Results", what a slide is called in the editor, the strip and the sorter
    private String slideName(int index) {
        String number = String.valueOf(index + 1);
        String count = String.valueOf(getSlideCount());
        Slide s = model.getSlide(index);
        String title = "";
        for (SlideElement e : s.elements) {
            title = isTitle(e) ? e.plainText().trim() : "";
            if (title.length() > 0) {
                break;
            }
        }
        String name = title.length() > 0 ? say("Slide {0} of {1}: {2}", number, count, title)
                : say("Slide {0} of {1}", number, count);
        return s.hidden ? say("{0}, hidden", name) : name;
    }

    private static boolean isTitle(SlideElement e) {
        return e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder);
    }

    private List<AccessibilityNode> elementNodes() {
        List<AccessibilityNode> out = new ArrayList<AccessibilityNode>();
        Slide s = currentSlide();
        if (s == null || canvas.getWidth() <= 0 || canvas.getHeight() <= 0) {
            return out;
        }
        float[] area = slideArea();
        List<SlideElement> order = new ArrayList<SlideElement>(s.elements.size());
        for (SlideElement e : s.elements) {
            if (isTitle(e)) {
                order.add(e);
            }
        }
        for (SlideElement e : s.elements) {
            if (!isTitle(e)) {
                order.add(e);
            }
        }
        int at = 0;
        for (SlideElement e : order) {
            // the text being edited is read from its editor, which is in the tree itself
            if (textEdit == null || !textEdit.id.equals(e.id)) {
                out.add(elementNode(e, area).setSortKey(at++));
            }
        }
        return out;
    }

    private AccessibilityNode elementNode(final SlideElement e, float[] area) {
        // the box round the element as drawn, turned
        float[][] corners = handles(e, 0);
        float minX = corners[0][0];
        float minY = corners[0][1];
        float maxX = minX;
        float maxY = minY;
        for (int i = 1; i < 8; i++) {
            minX = Math.min(minX, corners[i][0]);
            minY = Math.min(minY, corners[i][1]);
            maxX = Math.max(maxX, corners[i][0]);
            maxY = Math.max(maxY, corners[i][1]);
        }
        int x = Math.round(area[0] + minX * area[2]);
        int y = Math.round(area[1] + minY * area[2]);
        int w = Math.max(1, Math.round((maxX - minX) * area[2]));
        int h = Math.max(1, Math.round((maxY - minY) * area[2]));
        String text = e.plainText().trim();
        AccessibilityNode n = new AccessibilityNode("el" + e.id);
        if (isTitle(e)) {
            n.setRole(AccessibilityRole.HEADING).setHeadingLevel(1)
                    .setLabel(text.length() > 0 ? text : say("Empty title"));
        } else if (e instanceof PictureElement) {
            n.setRole(AccessibilityRole.IMAGE).setLabel(text.length() > 0 ? text
                    : ((PictureElement) e).isMedia() ? say("Movie") : say("Picture"));
        } else if (e instanceof ChartElement) {
            n.setRole(AccessibilityRole.IMAGE).setLabel(text.length() > 0 ? say("Chart: {0}", text) : say("Chart"));
        } else if (e instanceof TableElement) {
            n.setRole(AccessibilityRole.STATIC_TEXT).setLabel(text.length() > 0 ? say("Table: {0}", text) : say("Table"));
        } else if (text.length() > 0) {
            n.setRole(AccessibilityRole.STATIC_TEXT).setLabel(text);
        } else {
            n.setRole(AccessibilityRole.IMAGE).setLabel(unnamedElement(e));
        }
        n.setBounds(new Rectangle(x, y, w, h)).setSelected(Boolean.valueOf(selectedIds.contains(e.id)));
        n.addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null, new AccessibilityAction.Handler() {
            @Override
            public boolean perform(Component component, Object argument) {
                Slide now = currentSlide();
                if (now == null || now.find(e.id) == null) {
                    return false;
                }
                // a tap selects, and a second one on the only selection edits its text
                if (e.id.equals(selection) && selectedIds.size() == 1 && beginTextEdit(e.id)) {
                    return true;
                }
                setSelection(e.id);
                return true;
            }
        }));
        return n;
    }

    // an element with no text: by the name it was given, or by what it is
    private static String unnamedElement(SlideElement e) {
        if (e instanceof ShapeElement && ((ShapeElement) e).placeholder != null) {
            return say("Empty placeholder");
        }
        if (e.name != null && e.name.trim().length() > 0) {
            return e.name.trim();
        }
        if (e instanceof ShapeElement && ((ShapeElement) e).isLine()) {
            return say("Line");
        }
        return e instanceof GroupElement ? say("Group") : say("Shape");
    }

    // moves to the next (1) or the previous (-1) slide, and says which it is now
    private AccessibilityAction slideStep(String id, final int direction) {
        return new AccessibilityAction(id, null, new AccessibilityAction.Handler() {
            @Override
            public boolean perform(Component component, Object argument) {
                int to = slide + direction;
                if (to < 0 || to >= getSlideCount()) {
                    return false;
                }
                setSlideIndex(to);
                component.announceForAccessibility(slideName(to));
                return true;
            }
        });
    }

    // where a strip of slides scrolls to, most of its height on and keeping the last slide in
    // view, or -1 when it is already at that end
    private static int stripScrollTarget(Component strip, int direction) {
        int max = Math.max(0, strip.getScrollDimension().getHeight() - strip.getHeight());
        int from = strip.getScrollY();
        int to = Math.max(0, Math.min(max, from + direction * strip.getHeight() * 4 / 5));
        return to == from ? -1 : to;
    }

    // how many slides a strip holds, set while its tree is built and only when it changed: a
    // change of semantics asks for another build
    private static void stripSize(Component strip, int count) {
        AccessibilityCollectionInfo was = strip.getSemantics().getCollectionInfo();
        if (was == null || was.getRowCount() != count) {
            strip.getSemantics().setCollectionInfo(new AccessibilityCollectionInfo(count, 1));
        }
    }

    // a node for slide `index` of a strip, at its place in the strip
    private AccessibilityNode slideNode(String prefix, final int index, Rectangle bounds, final boolean edit) {
        return new AccessibilityNode(prefix + index).setRole(AccessibilityRole.LIST_ITEM)
                .setLabel(slideName(index)).setSelected(Boolean.valueOf(index == slide))
                .setCollectionItemInfo(new AccessibilityCollectionItemInfo(index, 0)).setBounds(bounds)
                .addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                        new AccessibilityAction.Handler() {
                            @Override
                            public boolean perform(Component component, Object argument) {
                                if (index >= getSlideCount()) {
                                    return false;
                                }
                                setSlideIndex(index);
                                if (edit) {
                                    setSorterShown(false);
                                }
                                return true;
                            }
                        }));
    }

    private final class Canvas extends Container {
        private static final int NONE = -1;
        private static final int MOVE = 9;
        private static final int ROTATE = 8;
        private int mode = NONE;
        private float[] pressAt;
        private SlideElement pressed;
        private boolean grouped;
        // the selected elements as the press found them, for moving them together
        private final List<SlideElement> pressedAll = new ArrayList<SlideElement>();
        // the rubber band: its start, then start and far corner, while one is dragged
        private float[] band;
        private boolean bandAdds;
        private long lastTap;
        private String lastTapId;

        Canvas() {
            super(new EditorPlacement());
            setUIIDFinal("SlideViewCanvas");
            setFocusable(true);
            setGrabsPointerEvents(true);
            getSemantics().setRole(AccessibilityRole.GENERIC).setChildProvider(new AccessibilityChildProvider() {
                @Override
                public List<AccessibilityNode> getAccessibilityChildren(Component host) {
                    return elementNodes();
                }
            });
            getSemantics().addAction(slideStep(AccessibilityAction.SCROLL_FORWARD, 1));
            getSemantics().addAction(slideStep(AccessibilityAction.SCROLL_BACKWARD, -1));
        }

        // the slide being edited, unless the application named the editor itself
        @Override
        public String getAccessibilityText() {
            String own = super.getAccessibilityText();
            if (own != null) {
                return own;
            }
            return getSlideCount() == 0 ? say("No slides") : slideName(slide);
        }

        private float handleRadius() {
            return Display.getInstance().convertToPixels(HANDLE_MM) / slideArea()[2];
        }

        @Override
        public void paintBackground(Graphics g) {
            // the desk is the theme's when it styles this UIID, dark mode included
            g.setColor(UIManager.getInstance().isThemeStyleDefined(getUIID()) ? getStyle().getBgColor() : DESK);
            g.fillRect(getX(), getY(), getWidth(), getHeight());
        }

        @Override
        public void paint(Graphics g) {
            paintUnder(g);
            super.paint(g);
        }

        // everything but the children: the slide, the guides and the selection
        void paintUnder(Graphics g) {
            Slide s = currentSlide();
            if (s == null) {
                return;
            }
            float[] a = slideArea();
            int sx = getX() + Math.round(a[0]);
            int sy = getY() + Math.round(a[1]);
            Presentation p = model.getPresentation();
            g.setColor(0xc5cad1);
            g.fillRect(sx + 2, sy + 2, Math.round(p.width * a[2]), Math.round(p.height * a[2]));
            // while text is edited the editor draws it; the shape itself stays
            renderer.paint(g, p, textEdit != null ? withoutText(s, textEdit.id) : s, sx, sy,
                    a[2]);
            if (grid > 0 && grid * a[2] >= 4) {
                paintGrid(g, p, sx, sy, a[2]);
            }
            if (guides && mode == MOVE && pressed != null) {
                g.setColor(0xe91e63);
                if (guideX >= 0) {
                    int gx = sx + Math.round(guideX * a[2]);
                    g.drawLine(gx, sy, gx, sy + Math.round(p.height * a[2]));
                }
                if (guideY >= 0) {
                    int gy = sy + Math.round(guideY * a[2]);
                    g.drawLine(sx, gy, sx + Math.round(p.width * a[2]), gy);
                }
            }
            paintFindMatches(g, s, sx, sy, a[2]);
            for (String id : selectedIds) {
                SlideElement e = s.find(id);
                if (e != null) {
                    paintSelection(g, e, sx, sy, a[2]);
                }
            }
            if (band != null && band.length == 4) {
                g.setColor(ACCENT);
                float[] b = bandRect();
                g.drawRect(sx + Math.round(b[0] * a[2]), sy + Math.round(b[1] * a[2]),
                        Math.round(b[2] * a[2]), Math.round(b[3] * a[2]));
            }
        }

        private void paintGrid(Graphics g, Presentation p, int sx, int sy, float scale) {
            int alpha = g.getAlpha();
            g.setColor(ACCENT);
            g.setAlpha(40);
            int w = Math.round(p.width * scale);
            int h = Math.round(p.height * scale);
            int across = (int) Math.ceil(p.width / grid);
            for (int i = 1; i < across; i++) {
                int px = sx + Math.round(i * grid * scale);
                g.drawLine(px, sy, px, sy + h);
            }
            int down = (int) Math.ceil(p.height / grid);
            for (int i = 1; i < down; i++) {
                int py = sy + Math.round(i * grid * scale);
                g.drawLine(sx, py, sx + w, py);
            }
            g.setAlpha(alpha);
        }

        private Slide withoutText(Slide s, String id) {
            SlideElement e = s.find(id);
            int i = s.indexOf(id);
            if (!(e instanceof ShapeElement) || i < 0) {
                return s;
            }
            return s.withElement(i, ((ShapeElement) e).withText(null));
        }

        // every match on this slide a translucent wash of the accent over the element's box
        private void paintFindMatches(Graphics g, Slide s, int sx, int sy, float scale) {
            if (findIds.length == 0 || !g.isShapeSupported()) {
                return;
            }
            int alpha = g.getAlpha();
            g.setColor(ACCENT);
            g.setAlpha(64);
            int[] order = {0, 2, 4, 6};
            for (String id : findIds) {
                SlideElement e = s.find(id);
                if (e == null) {
                    continue;
                }
                float[][] h = handles(e, handleRadius() * 5);
                GeneralPath box = new GeneralPath();
                for (int i = 0; i < order.length; i++) {
                    float px = sx + h[order[i]][0] * scale;
                    float py = sy + h[order[i]][1] * scale;
                    if (i == 0) {
                        box.moveTo(px, py);
                    } else {
                        box.lineTo(px, py);
                    }
                }
                box.closePath();
                g.fillShape(box);
            }
            g.setAlpha(alpha);
        }

        private void paintSelection(Graphics g, SlideElement e, int sx, int sy, float scale) {
            float r = handleRadius();
            float[][] h = handles(e, r * 5);
            g.setColor(ACCENT);
            GeneralPath box = new GeneralPath();
            int[] order = {0, 2, 4, 6};
            for (int i = 0; i < order.length; i++) {
                float[] pt = h[order[i]];
                float px = sx + pt[0] * scale;
                float py = sy + pt[1] * scale;
                if (i == 0) {
                    box.moveTo(px, py);
                } else {
                    box.lineTo(px, py);
                }
            }
            box.closePath();
            int rp = Math.max(3, Math.round(r * scale));
            if (g.isShapeSupported()) {
                g.drawShape(box, new Stroke(1, Stroke.CAP_BUTT, Stroke.JOIN_MITER, 1));
            }
            if (e.isLocked()) {
                // a locked element shows its box and no handles, since none would work
                return;
            }
            g.drawLine(Math.round(sx + h[1][0] * scale), Math.round(sy + h[1][1] * scale),
                    Math.round(sx + h[8][0] * scale), Math.round(sy + h[8][1] * scale));
            for (int i = 0; i < 9; i++) {
                int px = Math.round(sx + h[i][0] * scale);
                int py = Math.round(sy + h[i][1] * scale);
                g.setColor(0xffffff);
                g.fillArc(px - rp, py - rp, rp * 2, rp * 2, 0, 360);
                g.setColor(ACCENT);
                g.drawArc(px - rp, py - rp, rp * 2, rp * 2, 0, 360);
            }
        }

        private int handleAt(SlideElement e, float px, float py) {
            float r = handleRadius() * 1.8f;
            float[][] h = handles(e, handleRadius() * 5);
            for (int i = 8; i >= 0; i--) {
                float dx = px - h[i][0];
                float dy = py - h[i][1];
                if (dx * dx + dy * dy <= r * r) {
                    return i;
                }
            }
            return NONE;
        }

        private SlideElement elementAt(float px, float py) {
            Slide s = currentSlide();
            if (s == null) {
                return null;
            }
            float slop = handleRadius();
            for (int i = s.elements.size() - 1; i >= 0; i--) {
                SlideElement e = s.elements.get(i);
                if (e.contains(px, py) || (e.width < slop * 2 || e.height < slop * 2)
                        && e.withBounds(e.x - slop, e.y - slop, e.width + 2 * slop,
                        e.height + 2 * slop).contains(px, py)) {
                    return e;
                }
            }
            return null;
        }

        @Override
        public void pointerPressed(int x, int y) {
            // a press with a drag still open means its release was lost
            endDrag();
            float[] pt = toSlide(x, y);
            SlideElement sel = selected();
            int h = sel == null ? NONE : handleAt(sel, pt[0], pt[1]);
            if (textEdit != null) {
                SlideElement edited = currentSlide().find(textEdit.id);
                if (edited != null && edited.contains(pt[0], pt[1])) {
                    super.pointerPressed(x, y);
                    return;
                }
                endTextEdit();
            }
            Display d = Display.getInstance();
            boolean adding = d.isShiftKeyDown() || d.isControlKeyDown() || d.isMetaKeyDown();
            if (h != NONE && !adding) {
                mode = h;
                pressed = sel;
            } else {
                SlideElement hit = elementAt(pt[0], pt[1]);
                if (adding || hit == null) {
                    if (hit != null) {
                        toggleSelected(hit.id);
                    } else {
                        if (!adding) {
                            setSelection(null);
                        }
                        band = new float[] {pt[0], pt[1], pt[0], pt[1]};
                        bandAdds = adding;
                    }
                    mode = NONE;
                    pressed = null;
                    pressAt = pt;
                    requestFocus();
                    return;
                }
                if (selectedIds.size() > 1 && selectedIds.contains(hit.id)) {
                    // pressing one of several selected keeps them all, to move together
                    mode = MOVE;
                    pressed = hit;
                    snapshotSelection();
                    pressAt = pt;
                    requestFocus();
                    return;
                }
                long now = System.currentTimeMillis();
                if (hit.id.equals(lastTapId) && now - lastTap < 400) {
                    beginTextEdit(hit.id);
                    mode = NONE;
                    return;
                }
                lastTap = now;
                lastTapId = hit.id;
                setSelection(hit.id);
                mode = MOVE;
                pressed = hit;
            }
            snapshotSelection();
            pressAt = pt;
            requestFocus();
        }

        private void snapshotSelection() {
            pressedAll.clear();
            Slide s = currentSlide();
            for (String id : selectedIds) {
                SlideElement e = s == null ? null : s.find(id);
                if (e != null) {
                    pressedAll.add(e);
                }
            }
        }

        private float[] bandRect() {
            float l = Math.min(band[0], band[2]);
            float t = Math.min(band[1], band[3]);
            return new float[] {l, t, Math.abs(band[2] - band[0]), Math.abs(band[3] - band[1])};
        }

        @Override
        public void pointerDragged(int x, int y) {
            if (band != null) {
                float[] pt = toSlide(x, y);
                band = new float[] {band[0], band[1], pt[0], pt[1]};
                repaint();
                return;
            }
            if (mode == NONE || pressed == null) {
                super.pointerDragged(x, y);
                return;
            }
            float[] pt = toSlide(x, y);
            if (!grouped) {
                model.beginGroup();
                grouped = true;
            }
            float dx = pt[0] - pressAt[0];
            float dy = pt[1] - pressAt[1];
            if (grid > 0 && mode == MOVE) {
                // the pressed shape's corner lands on the grid; the others keep their offsets
                dx = snap(pressed.x + dx) - pressed.x;
                dy = snap(pressed.y + dy) - pressed.y;
            }
            if (guides && mode == MOVE) {
                float reach = 6 / Math.max(0.01f, slideArea()[2]);
                dx = guide(pressed.x, pressed.width, dx, true, reach);
                dy = guide(pressed.y, pressed.height, dy, false, reach);
            }
            if (mode == MOVE) {
                for (SlideElement e : pressedAll) {
                    model.setBounds(slide, e.id, e.x + dx, e.y + dy, e.width, e.height);
                }
                if (!pressedAll.contains(pressed)) {
                    model.setBounds(slide, pressed.id, pressed.x + dx, pressed.y + dy,
                            pressed.width, pressed.height);
                }
            } else if (mode == ROTATE) {
                model.setRotation(slide, pressed.id, rotationTo(pressed, pt[0], pt[1]));
            } else {
                float[] b = resize(pressed, mode, dx, dy);
                if (grid > 0) {
                    float x2 = snap(b[0] + b[2]);
                    float y2 = snap(b[1] + b[3]);
                    b[0] = snap(b[0]);
                    b[1] = snap(b[1]);
                    b[2] = Math.max(grid, x2 - b[0]);
                    b[3] = Math.max(grid, y2 - b[1]);
                }
                model.setBounds(slide, pressed.id, b[0], b[1], b[2], b[3]);
            }
        }

        @Override
        public void pointerReleased(int x, int y) {
            if (band != null) {
                selectInBand();
            }
            endDrag();
            super.pointerReleased(x, y);
        }

        /// Ends a drag, closing its undo group; also when its release never arrived.
        void endDrag() {
            if (grouped) {
                model.endGroup();
                grouped = false;
            }
            mode = NONE;
            pressed = null;
            pressedAll.clear();
            if (band != null) {
                band = null;
                repaint();
            }
        }

        // selects what lies wholly inside the band, adding to the selection with a modifier
        private void selectInBand() {
            float[] b = bandRect();
            if (b[2] < 1 && b[3] < 1) {
                return;
            }
            Slide s = currentSlide();
            List<String> ids = bandAdds ? getSelectedIds() : new ArrayList<String>();
            if (s != null) {
                for (SlideElement e : s.elements) {
                    if (e.x >= b[0] && e.y >= b[1] && e.x + e.width <= b[0] + b[2]
                            && e.y + e.height <= b[1] + b[3] && !ids.contains(e.id)) {
                        ids.add(e.id);
                    }
                }
            }
            setSelectedIds(ids);
        }

        @Override
        public void keyPressed(int keyCode) {
            if (textEdit != null) {
                super.keyPressed(keyCode);
                return;
            }
            SlideElement e = selected();
            int game = Display.getInstance().getGameAction(keyCode);
            if (e != null && (keyCode == 8 || keyCode == 127 || keyCode == -8)) {
                deleteSelection();
            } else if (e != null && (game == Display.GAME_LEFT || game == Display.GAME_RIGHT
                    || game == Display.GAME_UP || game == Display.GAME_DOWN)) {
                float nx = game == Display.GAME_LEFT ? -1 : game == Display.GAME_RIGHT ? 1 : 0;
                float ny = game == Display.GAME_UP ? -1 : game == Display.GAME_DOWN ? 1 : 0;
                model.setBounds(slide, e.id, e.x + nx, e.y + ny, e.width, e.height);
            } else if (e == null && (game == Display.GAME_UP || game == Display.GAME_LEFT) && slide > 0) {
                // with nothing selected the arrows page through the deck
                setSlideIndex(slide - 1);
            } else if (e == null && (game == Display.GAME_DOWN || game == Display.GAME_RIGHT)
                    && slide < getSlideCount() - 1) {
                setSlideIndex(slide + 1);
            } else {
                super.keyPressed(keyCode);
            }
        }
    }

    /// Lays the in-place text editor over the shape it edits.
    private final class EditorPlacement extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            if (textEdit == null || parent.getComponentCount() == 0) {
                return;
            }
            Slide s = currentSlide();
            SlideElement e = s == null ? null : s.find(textEdit.id);
            if (!(e instanceof ShapeElement)) {
                return;
            }
            float[] a = slideArea();
            TextBoxLayout tl = TextBoxLayout.of(textEdit.frame, e.width, e.height,
                    renderer.getMeasurer());
            Component c = textEdit.view;
            c.setX(Math.round(a[0] + (e.x + tl.offsetX) * a[2]));
            c.setY(Math.round(a[1] + (e.y + tl.offsetY) * a[2]));
            c.setWidth(Math.max(1, Math.round((e.width - 2 * tl.offsetX) * a[2])));
            c.setHeight(Math.max(1, Math.round(Math.max(tl.usedHeight, e.height - tl.offsetY)
                    * a[2])));
            textEdit.view.setFixedScale(a[2] * tl.shrink);
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            return new Dimension(Display.getInstance().convertToPixels(100),
                    Display.getInstance().convertToPixels(60));
        }
    }

    // ------------------------------------------------------------ thumbnails

    /// The width of a navigator thumbnail: 40mm, as wide as Keynote's navigator draws one, so
    /// the titles on it read, but never more than a fifth of the window on a narrow screen.
    /// It was 22mm, where a slide's body text came out two pixels high. The floor is 10mm.
    /// A phone (see `#isPhoneWidth(int, int)`) gets a narrow strip instead, an eighth of the
    /// window with a 7mm floor: a fifth plus the gaps around it took over a third of the
    /// screen and left the slide a sliver.
    static int navigatorWidth(int pixelsPerMm, int displayWidth) {
        if (isPhoneWidth(pixelsPerMm, displayWidth)) {
            return Math.max(pixelsPerMm * 7, displayWidth / 8);
        }
        return Math.max(pixelsPerMm * 10, Math.min(pixelsPerMm * 40, displayWidth / 5));
    }

    /// True for a window under 100mm wide, a phone held upright, where the navigator is a
    /// narrow strip with tight gaps.
    static boolean isPhoneWidth(int pixelsPerMm, int displayWidth) {
        return displayWidth < pixelsPerMm * 100;
    }

    /// The whole width of the navigator strip: the thumbnail, two gaps on the left for the
    /// slide number, and on the right one gap, or three where the scroll bar draws over the
    /// strip on a desktop and covered the thumbnails.
    static int navigatorStripWidth(int pixelsPerMm, int displayWidth) {
        boolean phone = isPhoneWidth(pixelsPerMm, displayWidth);
        int gap = phone ? pixelsPerMm * 3 / 2 : pixelsPerMm * 2;
        return navigatorWidth(pixelsPerMm, displayWidth) + gap * (phone ? 3 : 5);
    }

    /// The slides as a column of thumbnails; tap one to edit it.
    private final class ThumbStrip extends Component {
        private int pressY;
        private int pressScroll;

        ThumbStrip() {
            setUIIDFinal("SlideViewThumbnails");
            // only a Container takes drag scrolling from the look and feel; a plain
            // Component starts with it off, and a drag over it then scrolled nothing
            setSmoothScrolling(UIManager.getInstance().getLookAndFeel().isDefaultSmoothScrolling());
            // focusable so a click on a thumbnail leaves the arrow keys moving through the
            // slides, as a slide list does
            setFocusable(true);
            setAccessibilityText(say("Slides"));
            getSemantics().setRole(AccessibilityRole.LIST).setChildProvider(new AccessibilityChildProvider() {
                @Override
                public List<AccessibilityNode> getAccessibilityChildren(Component host) {
                    return thumbNodes();
                }
            });
            getSemantics().addAction(scroll(AccessibilityAction.SCROLL_FORWARD, 1));
            getSemantics().addAction(scroll(AccessibilityAction.SCROLL_BACKWARD, -1));
        }

        private AccessibilityAction scroll(String id, final int direction) {
            return new AccessibilityAction(id, null, new AccessibilityAction.Handler() {
                @Override
                public boolean perform(Component component, Object argument) {
                    int to = stripScrollTarget(ThumbStrip.this, direction);
                    if (to < 0) {
                        return false;
                    }
                    setScrollY(to);
                    return true;
                }
            });
        }

        // the thumbnails in view, each where it is drawn
        private List<AccessibilityNode> thumbNodes() {
            List<AccessibilityNode> out = new ArrayList<AccessibilityNode>();
            int n = getSlideCount();
            stripSize(this, n);
            int tw = thumbWidth();
            int th = thumbHeight();
            for (int i = 0; i < n; i++) {
                int y = gap() + i * (th + gap()) - getScrollY();
                if (y + th > 0 && y < getHeight()) {
                    out.add(slideNode("thumb", i, new Rectangle(gap() * 2, y, tw, th), false));
                }
            }
            return out;
        }

        // the arrows are the strip's own: without this the form also moved the focus on to
        // the next component after the first press, and the rest went to the notes
        @Override
        public boolean handlesInput() {
            return true;
        }

        @Override
        public void keyPressed(int keyCode) {
            int game = Display.getInstance().getGameAction(keyCode);
            if (game == Display.GAME_UP && slide > 0) {
                setSlideIndex(slide - 1);
            } else if (game == Display.GAME_DOWN && slide < getSlideCount() - 1) {
                setSlideIndex(slide + 1);
            } else {
                super.keyPressed(keyCode);
            }
        }

        // A Component has no scrollable flag of its own: the setScrollableY(true) this
        // constructor once called resolved to the enclosing SlideView, so the strip never
        // scrolled by wheel or drag and every slide past the first screenful was unreachable
        @Override
        public boolean isScrollableY() {
            return getScrollDimension().getHeight() > getHeight();
        }

        /// Scrolls just enough to show a slide's thumbnail whole.
        void reveal(int index) {
            int h = getHeight();
            if (h <= 0) {
                return;
            }
            int top = gap() + index * (thumbHeight() + gap()) - gap();
            int bottom = top + thumbHeight() + 2 * gap();
            int max = Math.max(0, getScrollDimension().getHeight() - h);
            int sy = getScrollY();
            if (top < sy) {
                sy = top;
            } else if (bottom > sy + h) {
                sy = bottom - h;
            }
            sy = Math.max(0, Math.min(max, sy));
            if (sy != getScrollY()) {
                setScrollY(sy);
            }
        }

        private int thumbWidth() {
            return navigatorWidth(Display.getInstance().convertToPixels(1),
                    Display.getInstance().getDisplayWidth());
        }

        private int thumbHeight() {
            Presentation p = model.getPresentation();
            return Math.round(thumbWidth() * p.height / p.width);
        }

        private int gap() {
            int mm = Display.getInstance().convertToPixels(1);
            // a phone's gaps are tighter, but still clear the selection tint and the number
            return isPhoneWidth(mm, Display.getInstance().getDisplayWidth()) ? mm * 3 / 2 : mm * 2;
        }

        // the window width the cached preferred size was measured for
        private int sizedFor = -1;

        @Override
        public Dimension getPreferredSize() {
            // the strip's width follows the window's: a window widened from a phone's size
            // kept the phone's narrow strip while the thumbnails, measured as they are drawn,
            // grew past it and were cut off
            int w = Display.getInstance().getDisplayWidth();
            if (w != sizedFor) {
                sizedFor = w;
                setShouldCalcPreferredSize(true);
            }
            return super.getPreferredSize();
        }

        @Override
        protected Dimension calcPreferredSize() {
            int n = getSlideCount();
            return new Dimension(navigatorStripWidth(Display.getInstance().convertToPixels(1),
                    Display.getInstance().getDisplayWidth()), n * (thumbHeight() + gap()) + gap());
        }

        @Override
        public void paint(Graphics g) {
            Presentation p = model.getPresentation();
            int tw = thumbWidth();
            int th = thumbHeight();
            int x = getX() + gap() * 2;
            float scale = tw / p.width;
            for (int i = 0; i < p.slides.size(); i++) {
                int y = getY() + gap() + i * (th + gap());
                if (y + th < getY() + getScrollY() || y > getY() + getScrollY() + getHeight()) {
                    continue;
                }
                boolean current = i == slide;
                if (current) {
                    // Keynote's selection: the whole row tinted, so the slide being edited
                    // is found at a glance, light theme or dark
                    int was = g.getAlpha();
                    g.setColor(ACCENT);
                    g.setAlpha(56 * was / 255);
                    int pad = gap() / 2;
                    g.fillRoundRect(getX() + 1, y - pad, getWidth() - 2, th + 2 * pad, gap(), gap());
                    g.setAlpha(was);
                }
                renderer.paint(g, p, p.slides.get(i), x, y, scale);
                if (p.slides.get(i).hidden) {
                    int was = g.getAlpha();
                    g.setColor(0xffffff);
                    g.setAlpha(150 * was / 255);
                    g.fillRect(x, y, tw, th);
                    g.setAlpha(was);
                }
                // in the strip's own font: the renderer leaves the graphics on whatever
                // scaled slide font it used last, which after a slide of small table
                // text drew the number a pixel high
                Font font = getStyle().getFont();
                if (current) {
                    paintSelectionRing(g, x, y, tw, th);
                    font = boldOf(font);
                } else {
                    // a hairline edge, as Keynote draws one: a white slide on the light
                    // strip had none, and a slide a script had just added looked missing
                    g.setColor(THUMB_EDGE);
                    g.drawRect(x - 1, y - 1, tw + 1, th + 1);
                }
                g.setFont(font);
                g.setColor(current ? ACCENT : 0x6b7280);
                g.drawString(String.valueOf(i + 1), getX() + 2, y);
            }
        }

        /// A rounded accent ring three pixels wide around the selected thumbnail, outside it
        /// so the slide itself is never covered. It was a filled rectangle three pixels out
        /// behind the slide, which a white slide on a white strip all but hid.
        private void paintSelectionRing(Graphics g, int x, int y, int tw, int th) {
            int arc = Display.getInstance().convertToPixels(1) * 2;
            g.setColor(ACCENT);
            for (int r = 1; r <= SELECTION_RING; r++) {
                g.drawRoundRect(x - r, y - r, tw + 2 * r - 1, th + 2 * r - 1, arc, arc);
            }
        }

        private Font boldOf(Font f) {
            if (f.isTTFNativeFont()) {
                return f.derive(f.getPixelSize(), Font.STYLE_BOLD);
            }
            return Font.createSystemFont(f.getFace(), Font.STYLE_BOLD, f.getSize());
        }

        @Override
        public void pointerPressed(int x, int y) {
            super.pointerPressed(x, y);
            pressY = y;
            pressScroll = getScrollY();
        }

        @Override
        public void pointerReleased(int x, int y) {
            super.pointerReleased(x, y);
            // the end of a drag that scrolled the strip is not a tap on the thumbnail under it
            if (getScrollY() != pressScroll
                    || Math.abs(y - pressY) > Display.getInstance().convertToPixels(1)) {
                return;
            }
            // getAbsoluteY() already takes the scroll off: adding it again shifted every
            // tap down by the scroll, onto a later slide, and past the end of the deck once
            // the list was scrolled far enough, where taps did nothing at all
            int ry = y - getAbsoluteY() - gap();
            int i = ry / (thumbHeight() + gap());
            if (ry >= 0 && i >= 0 && i < getSlideCount()) {
                setSlideIndex(i);
            }
        }
    }

    // Every slide in rows of thumbnails: a tap opens one in the editor, a drag moves it to
    // where it is dropped, as one undoable move
    private final class Sorter extends Component {
        private int from = -1;
        private int over = -1;

        Sorter() {
            setUIIDFinal("SlideSorter");
            // only a Container takes drag scrolling from the look and feel; a plain
            // Component starts with it off, and a drag over it then scrolled nothing
            setSmoothScrolling(UIManager.getInstance().getLookAndFeel().isDefaultSmoothScrolling());
            setFocusable(true);
            setAccessibilityText(say("Slide sorter"));
            getSemantics().setRole(AccessibilityRole.LIST).setChildProvider(new AccessibilityChildProvider() {
                @Override
                public List<AccessibilityNode> getAccessibilityChildren(Component host) {
                    return sorterNodes();
                }
            });
            getSemantics().addAction(scroll(AccessibilityAction.SCROLL_FORWARD, 1));
            getSemantics().addAction(scroll(AccessibilityAction.SCROLL_BACKWARD, -1));
        }

        private AccessibilityAction scroll(String id, final int direction) {
            return new AccessibilityAction(id, null, new AccessibilityAction.Handler() {
                @Override
                public boolean perform(Component component, Object argument) {
                    int to = stripScrollTarget(Sorter.this, direction);
                    if (to < 0) {
                        return false;
                    }
                    setScrollY(to);
                    return true;
                }
            });
        }

        // the slides in view, each where it is drawn; activating one opens it, as a tap does
        private List<AccessibilityNode> sorterNodes() {
            List<AccessibilityNode> out = new ArrayList<AccessibilityNode>();
            int n = getSlideCount();
            stripSize(this, n);
            if (!sorterShown) {
                return out;
            }
            int cols = columns();
            int tw = thumbWidth();
            int th = thumbHeight();
            for (int i = 0; i < n; i++) {
                int x = gap() + (i % cols) * (tw + gap());
                int y = gap() + (i / cols) * (th + gap() * 2) - getScrollY();
                if (y + th > 0 && y < getHeight()) {
                    out.add(slideNode("sorted", i, new Rectangle(x, y, tw, th), true));
                }
            }
            return out;
        }

        // as the strip: setScrollableY here once marked the enclosing SlideView instead
        @Override
        public boolean isScrollableY() {
            return getScrollDimension().getHeight() > getHeight();
        }

        private int gap() {
            return Display.getInstance().convertToPixels(3);
        }

        private int columns() {
            int w = Math.max(1, getWidth() - gap());
            return Math.max(1, w / (thumbWidth() + gap()));
        }

        private int thumbWidth() {
            return Display.getInstance().convertToPixels(42);
        }

        private int thumbHeight() {
            Presentation p = model.getPresentation();
            return Math.round(thumbWidth() * p.height / p.width);
        }

        @Override
        protected Dimension calcPreferredSize() {
            int cols = Math.max(1, columns());
            int rows = (getSlideCount() + cols - 1) / cols;
            return new Dimension(thumbWidth() * 3, rows * (thumbHeight() + gap() * 2) + gap());
        }

        // the slide under a point of the component, -1 for none; with `between` the place a
        // drop there would put a slide
        int slideAt(int x, int y) {
            int cols = columns();
            int cx = x - getAbsoluteX() - gap();
            // getAbsoluteY() already takes the scroll off
            int cy = y - getAbsoluteY() - gap();
            if (cx < 0 || cy < 0) {
                return -1;
            }
            int c = Math.min(cols - 1, cx / (thumbWidth() + gap()));
            int r = cy / (thumbHeight() + gap() * 2);
            int i = r * cols + c;
            return i < getSlideCount() ? i : -1;
        }

        @Override
        public void paint(Graphics g) {
            Presentation p = model.getPresentation();
            int tw = thumbWidth();
            int th = thumbHeight();
            int cols = columns();
            float scale = tw / p.width;
            g.setColor(0xe8eaee);
            g.fillRect(getX(), getY() + getScrollY(), getWidth(), getHeight());
            for (int i = 0; i < p.slides.size(); i++) {
                int x = getX() + gap() + (i % cols) * (tw + gap());
                int y = getY() + gap() + (i / cols) * (th + gap() * 2);
                if (y + th < getY() + getScrollY() || y > getY() + getScrollY() + getHeight()) {
                    continue;
                }
                if (i == slide || i == over) {
                    g.setColor(ACCENT);
                    g.fillRect(x - 3, y - 3, tw + 6, th + 6);
                }
                renderer.paint(g, p, p.slides.get(i), x, y, scale);
                if (i == from && over >= 0) {
                    int was = g.getAlpha();
                    g.setColor(0xffffff);
                    g.setAlpha(140 * was / 255);
                    g.fillRect(x, y, tw, th);
                    g.setAlpha(was);
                }
                g.setFont(getStyle().getFont());
                g.setColor(0x4b5563);
                g.drawString(String.valueOf(i + 1), x, y + th + 2);
            }
        }

        @Override
        public void pointerPressed(int x, int y) {
            super.pointerPressed(x, y);
            from = slideAt(x, y);
            over = -1;
        }

        @Override
        public void pointerDragged(int x, int y) {
            if (from < 0) {
                super.pointerDragged(x, y);
                return;
            }
            int at = slideAt(x, y);
            if (at != over) {
                over = at;
                repaint();
            }
        }

        @Override
        public void pointerReleased(int x, int y) {
            super.pointerReleased(x, y);
            int start = from;
            int target = over;
            from = -1;
            over = -1;
            if (start < 0) {
                return;
            }
            if (target >= 0 && target != start) {
                model.moveSlide(start, target);
                setSlideIndex(target);
            } else if (target < 0) {
                // a tap opens the slide for editing
                setSlideIndex(start);
                setSorterShown(false);
            }
            repaint();
        }
    }
}
