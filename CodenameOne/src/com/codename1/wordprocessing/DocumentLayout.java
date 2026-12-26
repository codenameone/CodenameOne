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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A document broken into pages: every line, table, picture and footnote placed, in points.
///
/// Layout is pure: it reads a `Document` and a `Measurer` and touches no user interface, so the
/// same result paints `DocumentView`, is written by the PDF export, and can run on a server.
///
/// ```java
/// DocumentModel model = new DocumentModel(new Document());
/// model.insertBlock(0, new Paragraph(model.newId('p'), RichText.of("Quarterly review")));
/// DocumentLayout layout = new DocumentLayout(model.getDocument(), new PdfMeasurer());
/// for (int i = 0; i < layout.getPageCount(); i++) {
///     for (LayoutItem item : layout.getPage(i).getItems()) {
///         Log.p("page " + i + ": item at " + item.x + ", " + item.y);
///     }
/// }
/// ```
///
/// Paragraphs break at spaces (a word wider than the line breaks between letters) and honor
/// alignment, justification, indents, spacing, line spacing, page breaks and keep-with-next.
/// List items get bullets or numbers, restarted where the paragraph says so. Table rows move to
/// the next page whole, repeating the header rows; a row taller than a page is split. Footnotes
/// are placed at the bottom of the page that references them and endnotes after the text. `PAGE`
/// and `NUMPAGES` fields show the real page number and count.
public final class DocumentLayout {
    private static final float TAB = 36;
    private static final float LIST_INDENT = 18;
    private static final float CELL_PAD = 4;
    private static final int BORDER = 0x9aa3ad;
    private static final int HEADER_FILL = 0xeef1f4;
    private static final float NOTE_SCALE = 0.8f;

    private static final float MIN_LINE = 36;

    private final Measurer measurer;
    private final PageSpec spec;
    /// Every section's page when the layout reflows to a screen, or null for the document's.
    private final PageSpec override;
    private final Document doc;
    // the language of the paragraph being laid out when its runs state none
    private String paraLanguage = "";
    /// The page of the section being sliced or paged.
    private PageSpec cur;
    private final List<LayoutPage> pages = new ArrayList<LayoutPage>();
    // the sheet of each page: its section's size and margins
    private final List<PageSpec> pageSpecs = new ArrayList<PageSpec>();
    private final int[] listCounters = new int[9];
    // the format each level last counted in: a list of another format is another list, and
    // starts again, as the separate list definitions it is written with do in Word
    private final String[] listFormats = new String[9];
    private int noteCounter;
    // the endnotes counted so far and the rules both kinds are numbered by now
    private int endnoteCounter;
    private NoteNumbering footnoteRules;
    private NoteNumbering endnoteRules;

    // a section's own note rules take over; a section restarting its count starts again
    private void noteRules(PageSpec section, boolean first) {
        NoteNumbering f = section.footnoteNumbering();
        NoteNumbering e = section.endnoteNumbering();
        if (f != null) {
            footnoteRules = f;
        }
        if (e != null) {
            endnoteRules = e;
        }
        if (first || footnoteRules.restart == NoteNumbering.RESTART_SECTION) {
            noteCounter = 0;
        }
        if (first || endnoteRules.restart == NoteNumbering.RESTART_SECTION) {
            endnoteCounter = 0;
        }
    }

    private String noteMark(Note n) {
        if (Note.ENDNOTE.equals(n.kind)) {
            return endnoteRules.mark(endnoteCounter++);
        }
        if (footnoteRules.restart == NoteNumbering.RESTART_PAGE) {
            // numbered again where the paginator assigns the note to its page
            pageNoteRules.put(n.id, footnoteRules);
        }
        return footnoteRules.mark(noteCounter++);
    }

    // footnotes counted per page: the rules each one was referenced under, by note id
    private final Map<String, NoteNumbering> pageNoteRules = new HashMap<String, NoteNumbering>();

    /// The field a note reference's item carries, naming its note.
    static final String NOTE_REF = "NOTEREF:";
    private int fieldDigits = 1;
    private boolean hasFields;

    /// Lays a document out.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `measurer`: measures text; use the same one for everything that must match
    public DocumentLayout(Document doc, Measurer measurer) {
        this(doc, measurer, null);
    }

    /// Lays a document out on pages of one size, whatever its sections ask for: how a phone
    /// shows a document, its text reflowed to the width of the screen.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `measurer`: measures text; use the same one for everything that must match
    ///
    /// - `page`: the page every section is laid out on, or null for the document's own
    public DocumentLayout(Document doc, Measurer measurer, PageSpec page) {
        this(doc, measurer, page, false);
    }

    /// Lays a document out for the draft view: as the reflowing constructor, with no headers
    /// or footers and every floating picture placed in line with the text where it is
    /// anchored, so it stays in view and stays editable without covering any text.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `measurer`: measures text
    ///
    /// - `page`: the page every section is laid out on, or null for the document's own
    ///
    /// - `draft`: true for the draft view
    public DocumentLayout(Document doc, Measurer measurer, PageSpec page, boolean draft) {
        this.draft = draft;
        if (doc == null || measurer == null) {
            throw new IllegalArgumentException("Document and measurer are required");
        }
        this.measurer = EffectsMeasurer.wrap(measurer);
        this.doc = doc;
        this.override = page;
        this.spec = page != null ? page : doc.page == null ? PageSpec.A4 : doc.page;
        this.cur = spec;
        run(doc);
        if (hasFields && digits(pages.size()) > fieldDigits) {
            // page numbers grew wider than the room the fields were given: lay out again
            fieldDigits = digits(pages.size());
            run(doc);
        }
    }

    private static int digits(int n) {
        return String.valueOf(n).length();
    }

    /// True for the draft view: no headers or footers, every picture in line.
    private final boolean draft;

    /// True when this layout was made for the draft view.
    ///
    /// #### Returns
    ///
    /// true for the draft view
    public boolean isDraft() {
        return draft;
    }

    private void run(Document doc) {
        pages.clear();
        pageSpecs.clear();
        resident.clear();
        live = null;
        hfActive = doc.headerFooters();
        hfPending = null;
        hfFirstNumber = 1;
        for (int i = 0; i < listCounters.length; i++) {
            listCounters[i] = 0;
            listFormats[i] = null;
        }
        // with no rules in the file both kinds count 1, 2, 3
        footnoteRules = NoteNumbering.FOOTNOTES;
        endnoteRules = NoteNumbering.FOOTNOTES;
        noteRules(spec, true);
        cur = spec;
        Paginator pg = new Paginator(new Source(), true);
        pg.open(spec, null, Restart.TOP);
        List<LayoutItem> items = pg.nextPage();
        while (items != null) {
            Restart r = pg.finished;
            LayoutPage lp = new LayoutPage(this, pages.size(), pg.finishedSpec.width,
                    pg.finishedSpec.height, r.block, r.pinned ? null : r);
            pageSpecs.add(pg.finishedSpec);
            if (r.pinned || resident.size() < cacheSize) {
                lp.hold(items);
                if (!r.pinned) {
                    resident.add(lp);
                }
            }
            pages.add(lp);
            items = pg.nextPage();
        }
        // the state a far page's restart needs was captured on the way; what is left in the
        // fields belongs to nobody
        String count = String.valueOf(pages.size());
        for (LayoutPage lp : pages) {
            List<LayoutItem> held = lp.held();
            if (held != null) {
                List<LayoutItem> patched = numPages(held, count);
                if (patched != held) { //NOPMD CompareObjectsWithEquals - whether a copy was made
                    lp.hold(patched);
                }
            }
        }
    }

    /// The items with every NUMPAGES field showing `count`, or the same list when it has none.
    private static List<LayoutItem> numPages(List<LayoutItem> list, String count) {
        List<LayoutItem> items = null;
        for (int k = 0; k < list.size(); k++) {
            LayoutItem it = list.get(k);
            if ("NUMPAGES".equals(it.field)) {
                if (items == null) {
                    items = new ArrayList<LayoutItem>(list);
                }
                items.set(k, it.withText(count));
            }
        }
        return items == null ? list : items;
    }

    // ------------------------------------------------------------------ lazy pages
    //
    // A long document is laid out once, front to back, but only the pages near what is shown
    // keep their items: a word is an item, so a book held whole is gigabytes. Every page keeps
    // its size and a restart point -- the state of the slicer before the block its first slice
    // came from, which of that block's slices it starts with, and the state of the page
    // numbering -- and its items are made again from there when asked for. Making a block's
    // slices again from the same state gives the same slices, and paginating them from the
    // same page gives the same page. A page whose making depends on more than that (notes,
    // floats, several columns, repeated table headers, endnotes) keeps its items for good.

    /// The cache size a new layout starts with.
    static int defaultCacheSize = 24; //NOPMD AssignmentToNonFinalStatic - tests lay out eagerly by raising it

    /// How many pages without a pinned reason keep their items at once.
    int cacheSize = defaultCacheSize;

    /// The pages holding remade items, oldest first.
    private final List<LayoutPage> resident = new ArrayList<LayoutPage>();

    /// The run that made the last remade page, kept so the page after it continues from it
    /// instead of starting over: a reader going through the pages in order pays one layout.
    private Paginator live;

    /// The index of the page `live` makes next.
    private int liveNext = -1;

    /// The number of pages holding items now, pinned ones included.
    int residentPages() {
        int n = 0;
        for (LayoutPage lp : pages) {
            if (lp.held() != null) {
                n++;
            }
        }
        return n;
    }

    /// Makes the items of a page that dropped them, and drops the oldest remade page past the
    /// cache.
    void load(LayoutPage lp) {
        int index = lp.getIndex();
        Restart r = lp.restart();
        Saved outer = new Saved();
        outer.save(this);
        Paginator pg;
        if (live != null && liveNext == index) {
            pg = live;
            pg.state.load(this);
        } else {
            pg = replay(r);
        }
        List<LayoutItem> items = pg.nextPage();
        pg.state.save(this);
        outer.load(this);
        live = pg;
        liveNext = index + 1;
        if (items == null) {
            // cannot happen for a page pass one made; an empty page is still a page
            items = new ArrayList<LayoutItem>();
        }
        lp.hold(numPages(items, String.valueOf(pages.size())));
        resident.add(lp);
        while (resident.size() > Math.max(1, cacheSize)) {
            resident.remove(0).hold(null);
        }
    }

    /// A run positioned at the start of the page a restart point describes.
    private Paginator replay(Restart r) {
        Source src = new Source();
        r.gen.load(this, src);
        List<Slice> block = new ArrayList<Slice>();
        src.more(block);
        Slice first = block.get(r.ordinal);
        List<Slice> rest = new ArrayList<Slice>(block.subList(r.ordinal + 1, block.size()));
        if (r.splitMax != null) {
            for (int level = 0; level < r.splitMax.length; level++) {
                List<Slice> parts = split(first, r.splitMax[level]);
                int j = r.splitIdx[level];
                List<Slice> after = new ArrayList<Slice>(parts.subList(j + 1, parts.size()));
                after.addAll(rest);
                rest = after;
                first = parts.get(j);
            }
        }
        Paginator pg = new Paginator(src, false);
        pg.buf.add(first);
        pg.buf.addAll(rest);
        hfActive = r.hfActive;
        hfPending = r.hfPending;
        hfFirstNumber = r.hfFirstNumber;
        pg.count = r.number - 1;
        pg.page = new PageBuilder(this, r.spec, r.number);
        if (r.mode == Restart.PLACE) {
            pg.headersOf = first.table;
            pg.placeOnly(first);
            pg.i = 1;
        } else {
            // a section marker: the page it opened is open, the marker is spent
            pg.i = 1;
        }
        return pg;
    }

    /// The fields the slicer and the page numbering change as they go.
    static class Saved {
        PageSpec cur;
        final int[] listCounters = new int[9];
        final String[] listFormats = new String[9];
        int noteCounter;
        int endnoteCounter;
        NoteNumbering footnoteRules;
        NoteNumbering endnoteRules;
        String paraLanguage;
        HeaderFooters hfActive;
        HeaderFooters hfPending;
        int hfFirstNumber;

        void save(DocumentLayout l) {
            cur = l.cur;
            System.arraycopy(l.listCounters, 0, listCounters, 0, 9);
            System.arraycopy(l.listFormats, 0, listFormats, 0, 9);
            noteCounter = l.noteCounter;
            endnoteCounter = l.endnoteCounter;
            footnoteRules = l.footnoteRules;
            endnoteRules = l.endnoteRules;
            paraLanguage = l.paraLanguage;
            hfActive = l.hfActive;
            hfPending = l.hfPending;
            hfFirstNumber = l.hfFirstNumber;
        }

        void load(DocumentLayout l) {
            l.cur = cur;
            System.arraycopy(listCounters, 0, l.listCounters, 0, 9);
            System.arraycopy(listFormats, 0, l.listFormats, 0, 9);
            l.noteCounter = noteCounter;
            l.endnoteCounter = endnoteCounter;
            l.footnoteRules = footnoteRules;
            l.endnoteRules = endnoteRules;
            l.paraLanguage = paraLanguage;
            l.hfActive = hfActive;
            l.hfPending = hfPending;
            l.hfFirstNumber = hfFirstNumber;
        }
    }

    /// The slicer's state before one block: the fields, the block and the section's flow.
    static final class Gen extends Saved {
        int block;
        float flowWidth;
        float flowY;
        final List<float[]> floats = new ArrayList<float[]>();

        void load(DocumentLayout l, Source src) {
            load(l);
            src.next = block;
            src.flow = new Flow(flowWidth);
            src.flow.y = flowY;
            src.flow.floats.addAll(floats);
        }
    }

    /// Where a page starts, enough to make it again.
    static final class Restart {
        /// The first page: the run starts from the top of the document.
        static final int TOP = 0;
        /// A page opened for a slice that did not fit: the slice is placed on it first.
        static final int PLACE = 1;
        /// A page opened by a section marker.
        static final int AFTER = 2;

        int mode;
        Gen gen;
        int ordinal;
        float[] splitMax;
        int[] splitIdx;
        PageSpec spec;
        int number;
        HeaderFooters hfActive;
        HeaderFooters hfPending;
        int hfFirstNumber;
        /// The top level block the page starts in, for finding a paragraph's pages.
        int block;
        /// True when the page keeps its items: it cannot be made again from here alone.
        boolean pinned;

        // the slice the page starts with, fixed when the page opens; all null for the first
        Restart(Gen gen, int ordinal, float[] splitMax, int[] splitIdx) {
            this.gen = gen;
            this.ordinal = ordinal;
            this.splitMax = splitMax;
            this.splitIdx = splitIdx;
        }
    }

    /// Slices the document's blocks one at a time, in order, as the paginator asks for them.
    final class Source {
        int next;
        Flow flow;
        final List<Note> endnotes = new ArrayList<Note>();
        boolean done;

        Source() {
            flow = new Flow(bodyWidth());
        }

        /// Appends the next block's slices; false when the document is used up.
        boolean more(List<Slice> out) {
            List<Block> blocks = doc.blocks;
            if (next < blocks.size()) {
                Gen g = new Gen();
                g.save(DocumentLayout.this);
                g.block = next;
                g.flowWidth = flow.width;
                g.flowY = flow.y;
                g.floats.addAll(flow.floats);
                Block b = blocks.get(next);
                next++;
                List<Slice> made;
                if (b instanceof SectionBreak) {
                    SectionBreak br = (SectionBreak) b;
                    if (endnoteRules.position == NoteNumbering.POSITION_SECTION_END
                            && !endnotes.isEmpty()) {
                        // the ending section's endnotes close it, before the next one starts
                        flushEndnotes(out);
                    }
                    Slice mark = new Slice(0);
                    mark.section = override != null ? override : br.page;
                    mark.sectionNewPage = br.newPage && override == null;
                    mark.headers = br.headers;
                    made = new ArrayList<Slice>();
                    made.add(mark);
                    cur = mark.section;
                    noteRules(cur, false);
                    flow = new Flow(bodyWidth());
                    if (br.isHidden()) {
                        // a hidden section keeps its blocks in the document, off the page
                        while (next < blocks.size() && !(blocks.get(next) instanceof SectionBreak)) {
                            next++;
                        }
                    }
                } else {
                    List<Block> one = new ArrayList<Block>(1);
                    one.add(b);
                    made = blocks(one, flow, endnotes);
                }
                for (int k = 0; k < made.size(); k++) {
                    Slice s = made.get(k);
                    s.gen = g;
                    s.ordinal = k;
                    out.add(s);
                }
                return true;
            }
            if (done) {
                return false;
            }
            done = true;
            if (!endnotes.isEmpty()) {
                flushEndnotes(out);
            }
            return true;
        }

        // a rule and the endnotes collected so far; slices without a restart point pin their pages
        private void flushEndnotes(List<Slice> out) {
            Slice rule = new Slice(12);
            rule.items.add(LayoutItem.line(0, 6, bodyWidth() / 3, 0, BORDER));
            out.add(rule);
            for (Note n : endnotes) {
                out.addAll(noteSlices(n, bodyWidth()));
            }
            endnotes.clear();
        }
    }

    /// The page geometry used.
    ///
    /// #### Returns
    ///
    /// the document's page, or A4 when it has none
    public PageSpec getPageSpec() {
        return spec;
    }

    /// The sheet one page was laid out on: the size and margins of its own section, which may
    /// differ from the document's.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page index
    ///
    /// #### Returns
    ///
    /// the page's section sheet, or the document's page when the index is out of range
    public PageSpec getPageSpec(int page) {
        if (page < 0 || page >= pageSpecs.size()) {
            return spec;
        }
        return pageSpecs.get(page);
    }

    /// The number of pages; at least one.
    ///
    /// #### Returns
    ///
    /// the page count
    public int getPageCount() {
        return pages.size();
    }

    /// A page.
    ///
    /// #### Parameters
    ///
    /// - `index`: from zero
    ///
    /// #### Returns
    ///
    /// the page
    public LayoutPage getPage(int index) {
        return pages.get(index);
    }

    /// The measurer this layout was made with.
    ///
    /// #### Returns
    ///
    /// the measurer
    public Measurer getMeasurer() {
        return measurer;
    }

    /// The width of a column of the section being laid out.
    private float bodyWidth() {
        return cur.columnWidth();
    }

    private float bodyHeight() {
        return cur.contentHeight();
    }

    // ------------------------------------------------------------------ slices

    /// An unbreakable horizontal band: one line, one table row or one picture, with its items
    /// relative to the band's top left.
    static final class Slice {
        float height;
        final List<LayoutItem> items = new ArrayList<LayoutItem>();
        final List<Note> notes = new ArrayList<Note>();
        boolean keepNext;
        boolean breakBefore;
        boolean columnBreak;
        Table table;
        boolean header;
        /// How far floating pictures reach below the slice's top; at least `height` is needed.
        float extent;
        /// The page of a section that starts here, on a marker slice of no height.
        PageSpec section;
        /// On a section marker, the section's own headers and footers, or null when linked.
        HeaderFooters headers;
        boolean sectionNewPage;
        /// The slicer state before the block this slice came from; null for endnotes.
        Gen gen;
        /// The slice's place among its block's slices.
        int ordinal;
        /// The splits that made this slice: each one's height limit and the part taken.
        float[] splitMax;
        int[] splitIdx;

        Slice(float height) {
            this.height = height;
        }

        void shift(float dx, float dy) {
            for (int i = 0; i < items.size(); i++) {
                items.set(i, items.get(i).moved(dx, dy));
            }
            extent += dy;
        }

        float need() {
            return Math.max(height, extent);
        }
    }

    /// One column-wide stream being sliced: how far down it has got and the floating pictures
    /// its text wraps around, each `{left, top, right, bottom}` in the stream's coordinates.
    static final class Flow {
        final float width;
        float y;
        final List<float[]> floats = new ArrayList<float[]>();

        Flow(float width) {
            this.width = width;
        }

        /// The free stretch `{left, right}` of a band, between `lo` and `hi`. A float takes the
        /// side of the band it sits nearer to, so text runs down the wider side.
        float[] free(float top, float h, float lo, float hi) {
            float l = lo;
            float r = hi;
            for (float[] f : floats) {
                if (f[3] <= top + 0.01f || f[1] >= top + h - 0.01f || f[2] <= l || f[0] >= r) {
                    continue;
                }
                if (f[0] - l <= r - f[2]) {
                    l = Math.max(l, f[2]);
                } else {
                    r = Math.min(r, f[0]);
                }
            }
            return new float[] {l, Math.max(l, r)};
        }

        /// The nearest float bottom below `top` among the floats that cross the band, or
        /// `top` when none does.
        float nextClear(float top, float h) {
            float best = Float.MAX_VALUE;
            for (float[] f : floats) {
                if (f[3] > top + 0.01f && f[1] < top + h - 0.01f) {
                    best = Math.min(best, f[3]);
                }
            }
            return best == Float.MAX_VALUE ? top : best;
        }

        /// The bottom of the lowest float, or `y` when that is higher.
        float clearAll() {
            float b = y;
            for (float[] f : floats) {
                b = Math.max(b, f[3]);
            }
            return b;
        }
    }

    private List<Slice> blocks(List<Block> list, float width, List<Note> endnotes) {
        return blocks(list, new Flow(width), endnotes);
    }

    private List<Slice> blocks(List<Block> list, Flow flow, List<Note> endnotes) {
        List<Slice> out = new ArrayList<Slice>();
        float width = flow.width;
        for (Block b : list) {
            if (b instanceof Paragraph) {
                out.addAll(paragraph((Paragraph) b, flow, endnotes, 1));
                continue;
            }
            List<Slice> made = new ArrayList<Slice>();
            if (b instanceof Table) {
                // a table is not wrapped: it starts below every float
                float clear = flow.clearAll();
                if (clear > flow.y + 0.01f) {
                    made.add(new Slice(clear - flow.y));
                }
                made.addAll(table((Table) b, width, endnotes));
            } else if (b instanceof Picture) {
                Picture p = (Picture) b;
                if (p.isFloating() && !draft) {
                    Slice s = new Slice(0);
                    addFloat(flow, p, flow.y, s, flow.y, p.id, 0);
                    made.add(s);
                } else {
                    float[] size = fit(p.width, p.height, width, bodyHeight());
                    Slice s = new Slice(size[1] + 6);
                    s.items.add(new LayoutItem(LayoutItem.PICTURE, 0, 3, size[0], size[1], 0,
                            null, null, p.id, 0, flowed(p), null, 0, null));
                    made.add(s);
                }
            }
            for (Slice s : made) {
                flow.y += s.height;
                out.add(s);
            }
        }
        return out;
    }

    // linked text boxes: picture id -> {the slice of the chain's text the box shows, where
    // that slice starts in the chain's text}; built once, from the boxes' sizes in the model
    private Map<String, Object[]> chainSlices;

    /// Where the text a box of a linked chain shows starts in the chain's whole text, which
    /// the first box of the chain holds: 0 for the first box and for a box of its own. An
    /// edit at an offset of a later box lands at this plus the offset in the first box.
    ///
    /// #### Parameters
    ///
    /// - `pictureId`: the box's picture id
    ///
    /// #### Returns
    ///
    /// the offset in the chain's text, or 0
    public int chainStart(String pictureId) {
        Object[] slice = chainSlices().get(pictureId);
        return slice == null ? 0 : ((Integer) slice[1]).intValue();
    }

    /// The id of the picture holding the whole text of the chain a box belongs to: the
    /// chain's first box. The box's own id when it is in no chain.
    ///
    /// #### Parameters
    ///
    /// - `pictureId`: the box's picture id
    ///
    /// #### Returns
    ///
    /// the first box's id
    public String chainHead(String pictureId) {
        Object[] slice = chainSlices().get(pictureId);
        return slice == null ? pictureId : (String) slice[2];
    }

    // a box of a chain as it is placed: showing its share of the chain's text
    private Picture flowed(Picture p) {
        if (p == null || p.shape == null || p.shape.chain() == null) {
            return p;
        }
        Object[] slice = chainSlices().get(p.id);
        if (slice == null || slice[0].equals(p.shape.text)) {
            return p;
        }
        return p.withShape(p.shape.withText((String) slice[0]));
    }

    private Map<String, Object[]> chainSlices() {
        if (chainSlices == null) {
            chainSlices = new HashMap<String, Object[]>();
            Map<String, List<Picture>> chains = new HashMap<String, List<Picture>>();
            for (Block b : doc.blocks) {
                if (b instanceof Picture) {
                    chainMember((Picture) b, chains);
                } else if (b instanceof Paragraph) {
                    RichText t = ((Paragraph) b).text;
                    for (int r = 0; r < t.runCount(); r++) {
                        Inline o = t.runObject(r);
                        if (o instanceof Picture) {
                            chainMember((Picture) o, chains);
                        }
                    }
                }
            }
            for (List<Picture> boxes : chains.values()) {
                flowChain(boxes);
            }
        }
        return chainSlices;
    }

    private static void chainMember(Picture p, Map<String, List<Picture>> chains) {
        if (p.shape == null || p.shape.chain() == null) {
            return;
        }
        List<Picture> boxes = chains.get(p.shape.chain());
        if (boxes == null) {
            boxes = new ArrayList<Picture>();
            chains.put(p.shape.chain(), boxes);
        }
        int at = boxes.size();
        while (at > 0 && boxes.get(at - 1).shape.chainSequence() > p.shape.chainSequence()) {
            at--;
        }
        boxes.add(at, p);
    }

    // lays the first box's text into the boxes in order, each taking the lines its height
    // holds at the text's own size, the last taking the rest; measured with the layout's
    // measurer at the same insets the painter sets the text in
    private void flowChain(List<Picture> boxes) {
        if (boxes.size() < 2) {
            return;
        }
        Picture head = boxes.get(0);
        final String text = head.shape.text;
        final TextStyle st = TextStyle.DEFAULT.withSize(head.shape.textSize).withBold(head.shape.bold);
        float lh = measurer.ascent(st) + measurer.descent(st);
        int pos = 0;
        for (int i = 0; i < boxes.size(); i++) {
            Picture box = boxes.get(i);
            String rest = text.substring(pos);
            String shown = rest;
            if (i < boxes.size() - 1 && rest.length() > 0) {
                List<String> lines = DrawingShape.lines(rest, box.width - 2 * 7.2f, new DrawingShape.Widths() {
                    @Override
                    public float width(String t) {
                        return measurer.width(t, st);
                    }
                });
                int fit = Math.max(1, (int) Math.floor((box.height - 2 * 3.6f) / Math.max(1, lh)));
                if (fit < lines.size()) {
                    int[] starts = LayoutPainter.lineStarts(rest, lines);
                    int end = starts[fit];
                    shown = rest.substring(0, end);
                    while (shown.endsWith("\n")) {
                        shown = shown.substring(0, shown.length() - 1);
                    }
                    chainSlices.put(box.id, new Object[] {shown, Integer.valueOf(pos), head.id});
                    pos += end;
                    continue;
                }
            }
            chainSlices.put(box.id, new Object[] {shown, Integer.valueOf(pos), head.id});
            pos = text.length();
        }
    }

    /// Places a floating picture in a slice and, unless it lies behind or over the text, keeps
    /// its box out of the lines that follow.
    private void addFloat(Flow flow, Picture pic, float top, Slice slice, float sliceTop,
            String paragraphId, int start) {
        float[] size = fit(pic.width, pic.height, flow.width, bodyHeight() * 0.9f);
        float w = size[0];
        float h = size[1];
        float x = pic.hasOffsetX() ? Math.max(0, Math.min(flow.width - w, pic.offsetX))
                : Picture.CENTER.equals(pic.align) ? (flow.width - w) / 2
                : Picture.RIGHT.equals(pic.align) ? flow.width - w : 0;
        float y = top + Math.max(0, pic.offsetY);
        slice.items.add(new LayoutItem(LayoutItem.PICTURE, x, y - sliceTop, w, h, 0, null, null,
                paragraphId, start, flowed(pic), null, 0, null));
        slice.extent = Math.max(slice.extent, y - sliceTop + h);
        float d = pic.distance;
        if (Picture.SQUARE.equals(pic.wrap)) {
            flow.floats.add(new float[] {x - d, y, x + w + d, y + h + d});
        } else if (Picture.TOP_BOTTOM.equals(pic.wrap)) {
            flow.floats.add(new float[] {-1, y - d, flow.width + 1, y + h + d});
        }
    }

    private static float[] fit(float w, float h, float maxW, float maxH) {
        float scale = Math.min(1, Math.min(maxW / w, maxH / h));
        return new float[] {Math.max(1, w * scale), Math.max(1, h * scale)};
    }

    /// One unit of a line: a word with its trailing spaces, a tab, a line break or a box.
    static final class Piece {
        static final int WORD = 0;
        static final int TAB = 1;
        static final int BREAK = 2;
        static final int BOX = 3;
        static final int TO_PAGE = 1;
        static final int TO_COLUMN = 2;

        int kind;
        /// On a `BREAK`, `TO_PAGE` or `TO_COLUMN` when it is a page or column break.
        int pageBreak;
        String text = "";
        TextStyle style;
        int start;
        float width;
        float spaceWidth;
        float ascent;
        float descent;
        Picture picture;
        EmbeddedComponent component;
        MathLayout.Box math;
        String field;
        Note note;
        ContentControl control;
        char leader;
        boolean hyphen;
    }

    /// A picture that floats out of a paragraph, with the offset of its character.
    static final class Anchored {
        final Picture picture;
        final int start;

        Anchored(Picture picture, int start) {
            this.picture = picture;
            this.start = start;
        }
    }

    private String marker(Paragraph p) {
        if (Paragraph.NO_LIST.equals(p.list) || p.listHeader) {
            return null;
        }
        int level = Math.max(0, Math.min(8, p.listLevel));
        if (Paragraph.BULLET.equals(p.list)) {
            if (p.listFormat.length() > 0) {
                return p.listFormat;
            }
            return level % 3 == 0 ? "\u2022" : level % 3 == 1 ? "o" : "-";
        }
        if (p.listStart > 0) {
            listCounters[level] = p.listStart;
        } else if (listFormats[level] != null && !listFormats[level].equals(p.listFormat)) {
            listCounters[level] = 1;
        } else {
            listCounters[level]++;
        }
        listFormats[level] = p.listFormat;
        for (int i = level + 1; i < listCounters.length; i++) {
            listCounters[i] = 0;
        }
        int n = listCounters[level];
        String f = p.listFormat;
        if (Paragraph.FORMAT_NONE.equals(f)) {
            return "";
        }
        if (Paragraph.FORMAT_MULTILEVEL.equals(f)) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i <= level; i++) {
                b.append(Math.max(1, listCounters[i])).append('.');
            }
            return b.toString();
        }
        if (Paragraph.FORMAT_DECIMAL.equals(f)) {
            return n + ".";
        }
        if (Paragraph.FORMAT_LOWER_LETTER.equals(f)) {
            return alpha(n) + ".";
        }
        if (Paragraph.FORMAT_UPPER_LETTER.equals(f)) {
            return Ids.asciiUpper(alpha(n)) + ".";
        }
        if (Paragraph.FORMAT_LOWER_ROMAN.equals(f)) {
            return roman(n) + ".";
        }
        if (Paragraph.FORMAT_UPPER_ROMAN.equals(f)) {
            return Ids.asciiUpper(roman(n)) + ".";
        }
        switch (level % 3) {
            case 1:
                return alpha(n) + ".";
            case 2:
                return roman(n) + ".";
            default:
                return n + ".";
        }
    }

    private static String alpha(int n) {
        StringBuilder b = new StringBuilder();
        int v = Math.max(1, n);
        while (v > 0) {
            v--;
            b.insert(0, (char) ('a' + v % 26));
            v /= 26;
        }
        return b.toString();
    }

    private static String roman(int n) {
        int v = Math.max(1, Math.min(3999, n));
        int[] values = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] digits = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            while (v >= values[i]) {
                b.append(digits[i]);
                v -= values[i];
            }
        }
        return b.toString();
    }

    private TextStyle scaled(TextStyle s, float scale) {
        return scale == 1 ? s : s.withSize(Math.max(1, s.size * scale));
    }

    /// A run's style under its paragraph's named style. A heading's runs that carry no size or
    /// weight of their own take the heading's; anything set directly on a run wins.
    static TextStyle styled(int heading, TextStyle s) {
        if (heading <= 0) {
            return s;
        }
        TextStyle out = s;
        if (Float.floatToIntBits(s.size) == Float.floatToIntBits(TextStyle.DEFAULT.size)) {
            out = out.withSize(HtmlFormat.headingSize(heading));
        }
        return out.bold ? out : out.withBold(true);
    }

    /// The built-in heading look, then the document theme's.
    private TextStyle themed(int heading, TextStyle s) {
        TextStyle out = styled(heading, s);
        return doc == null ? out : doc.theme.style(heading, out);
    }

    /// The line spacing, the theme's spacing preset for a paragraph left at the default 1.15.
    private float lineSpacing(Paragraph p) {
        if (doc != null && doc.theme.hasSpacing()
                && Float.floatToIntBits(p.lineSpacing) == Float.floatToIntBits(1.15f)) {
            return doc.theme.lineSpacing();
        }
        return p.lineSpacing;
    }

    /// The space after, the theme's spacing preset for a paragraph left at the default 8pt.
    private float spaceAfter(Paragraph p) {
        if (doc != null && doc.theme.hasSpacing() && p.after == 8) {
            return doc.theme.spaceAfter();
        }
        return p.after;
    }

    private static TextStyle defined(StyleDef def, TextStyle s) {
        return def == null ? s : def.apply(s);
    }

    private List<Piece> pieces(RichText text, float avail, float scale, int heading,
            StyleDef def, List<Anchored> floats) {
        List<Piece> out = new ArrayList<Piece>();
        for (int r = 0, at = 0; r < text.runCount(); r++) {
            String s = text.runText(r);
            TextStyle st = scaled(defined(def, themed(heading, text.runStyle(r))), scale);
            Inline obj = text.runObject(r);
            if (!draft && obj instanceof Picture && ((Picture) obj).isFloating()) {
                floats.add(new Anchored((Picture) obj, at));
                at++;
                continue;
            }
            if (obj != null) {
                out.add(objectPiece(obj, st, at, avail, scale));
                at++;
                continue;
            }
            if ((st.ruby.length() > 0 || st.enclose != TextStyle.ENCLOSE_NONE) && s.length() > 0
                    && s.indexOf('\n') < 0 && s.indexOf('\t') < 0) {
                // a phonetic guide or an enclosure belongs to the whole run: it never breaks
                out.add(guided(s, st, at));
                at += s.length();
                continue;
            }
            int i = 0;
            while (i < s.length()) {
                char c = s.charAt(i);
                Piece p = new Piece();
                p.style = st;
                p.start = at + i;
                p.ascent = measurer.ascent(st);
                p.descent = measurer.descent(st);
                if (c == '\n') {
                    p.kind = Piece.BREAK;
                    p.text = "";
                    i++;
                } else if (c == '\t') {
                    p.kind = Piece.TAB;
                    p.text = "\t";
                    i++;
                } else {
                    int end = i;
                    while (end < s.length() && s.charAt(end) != ' ' && s.charAt(end) != '\t'
                            && s.charAt(end) != '\n') {
                        end++;
                        if (end < s.length()
                                && LineBreaking.canBreakBetween(s.charAt(end - 1), s.charAt(end))) {
                            // East Asian text breaks between characters, kept by kinsoku
                            break;
                        }
                    }
                    int spaces = end;
                    while (spaces < s.length() && s.charAt(spaces) == ' ') {
                        spaces++;
                    }
                    p.kind = Piece.WORD;
                    p.text = s.substring(i, spaces);
                    float word = measurer.width(s.substring(i, end), st);
                    p.width = measurer.width(p.text, st);
                    p.spaceWidth = p.width - word;
                    cjkPitch(p, st);
                    i = spaces;
                }
                out.add(p);
            }
            at += s.length();
        }
        return out;
    }

    /// A run with a phonetic guide or an enclosure as one unbreakable piece, tall enough for the
    /// guide and wide enough for the longer of the base and the guide.
    private Piece guided(String s, TextStyle st, int at) {
        Piece p = new Piece();
        p.kind = Piece.WORD;
        p.style = st;
        p.start = at;
        p.text = s;
        p.ascent = measurer.ascent(st);
        p.descent = measurer.descent(st);
        float w = measurer.width(s, st);
        if (st.enclose != TextStyle.ENCLOSE_NONE) {
            float side = p.ascent + p.descent;
            w = Math.max(w, side) + side * 0.2f;
            p.ascent += side * 0.1f;
            p.descent += side * 0.1f;
        }
        if (st.ruby.length() > 0) {
            TextStyle rs = rubyStyle(st);
            w = Math.max(w, measurer.width(st.ruby, rs));
            p.ascent += measurer.ascent(rs) + measurer.descent(rs);
        }
        p.width = w;
        return p;
    }

    /// The style a phonetic guide is drawn in: half the base size, plain.
    static TextStyle rubyStyle(TextStyle st) {
        return st.withRuby(null).withEnclose(TextStyle.ENCLOSE_NONE)
                .withSize(Math.max(1, st.size / 2)).withUnderline(false).withStrike(false);
    }

    /// The character grid and punctuation compression for a piece of East Asian text.
    private void cjkPitch(Piece p, TextStyle st) {
        String t = p.text.trim();
        if (t.length() == 0 || !LineBreaking.isCjk(t.charAt(0))) {
            return;
        }
        if (spec.charsPerLine > 0) {
            int k = 0;
            for (int j = 0; j < t.length(); j++) {
                if (LineBreaking.isCjk(t.charAt(j))) {
                    k++;
                }
            }
            if (k == t.length()) {
                p.width = k * spec.contentWidth() / spec.charsPerLine + p.spaceWidth;
            }
        }
        char last = t.charAt(t.length() - 1);
        if (spec.has(PageSpec.COMPRESS_PUNCTUATION) && LineBreaking.isCompressible(last)) {
            p.width -= measurer.width(String.valueOf(last), st) / 2;
        }
    }

    /// The head of `q` up to the last hyphenation point that fits `room` with its hyphen, or
    /// null when none does. `q` keeps the rest.
    private Piece hyphenate(Piece q, float room) {
        int[] at = LineBreaking.hyphenPoints(q.text, spec.has(PageSpec.HYPHENATE), language(q));
        int k = at.length - 1;
        while (k >= 0 && measurer.width(visible(q.text.substring(0, at[k])) + "-", q.style) > room) {
            k--;
        }
        if (k < 0) {
            return null;
        }
        return splitAt(q, at[k]);
    }

    /// The head of `q` up to `offset`, drawn with a hyphen; `q` keeps the rest.
    private Piece splitAt(Piece q, int offset) {
        Piece head = new Piece();
        head.kind = Piece.WORD;
        head.style = q.style;
        head.start = q.start;
        head.ascent = q.ascent;
        head.descent = q.descent;
        head.text = q.text.substring(0, offset);
        head.width = measurer.width(visible(head.text) + "-", q.style);
        head.hyphen = true;
        q.text = q.text.substring(offset);
        q.start += offset;
        float word = measurer.width(q.text.trim(), q.style);
        q.width = measurer.width(q.text, q.style);
        q.spaceWidth = q.width - word;
        return head;
    }

    /// Paragraphs with more pieces than this are broken greedily: total fit costs a pass
    /// over every pair of break candidates a line apart.
    static final int TOTAL_FIT_LIMIT = 400;

    /// Knuth and Plass's total-fit line breaking: the break points, hyphenation points
    /// included, that minimise the summed demerits of every line of the paragraph rather
    /// than filling each line in turn. A line's spaces may stretch, and shrink by up to
    /// [#SPACE_SHRINK] of their width (TeX's adjustment ratio down to -1), so a tight line
    /// can take one more word instead of leaving a loose one.
    ///
    /// #### Parameters
    ///
    /// - `pieces`: the paragraph's pieces, no tab or break among them
    ///
    /// - `firstAvail`: the width of the first line
    ///
    /// - `avail`: the width of every other line
    ///
    /// #### Returns
    ///
    /// `{pieceIndex, offset}` pairs, one per line but the last: the line ends before piece
    /// `pieceIndex` when `offset` is 0 and inside it, hyphenated, otherwise; null when no
    /// break sequence fits
    /// How far a justified line's interword spaces may shrink, as a fraction of their
    /// natural width: TeX's plain format gives a space a third of its width in shrink.
    static final float SPACE_SHRINK = 1f / 3f;

    int[][] totalFit(List<Piece> pieces, float firstAvail, float avail) {
        int n = pieces.size();
        float[] cum = new float[n + 1];
        float[] spaces = new float[n + 1];
        for (int i = 0; i < n; i++) {
            cum[i + 1] = cum[i] + pieces.get(i).width;
            spaces[i + 1] = spaces[i] + pieces.get(i).spaceWidth;
        }
        List<int[]> cands = new ArrayList<int[]>();
        List<float[]> sizes = new ArrayList<float[]>();
        cands.add(new int[] {0, 0});
        sizes.add(new float[] {0, 0});
        boolean auto = spec.has(PageSpec.HYPHENATE);
        for (int e = 0; e < n; e++) {
            Piece q = pieces.get(e);
            if (e > 0 && pieces.get(e - 1).spaceWidth > 0) {
                cands.add(new int[] {e, 0});
                sizes.add(new float[] {0, 0});
            }
            if (q.kind == Piece.WORD) {
                int[] at = LineBreaking.hyphenPoints(q.text, auto, language(q));
                for (int off : at) {
                    float head = measurer.width(visible(q.text.substring(0, off)) + "-", q.style);
                    float rest = measurer.width(q.text.substring(off), q.style);
                    cands.add(new int[] {e, off});
                    sizes.add(new float[] {head, rest});
                }
            }
        }
        cands.add(new int[] {n, 0});
        sizes.add(new float[] {0, 0});
        int m = cands.size();
        float[] best = new float[m];
        int[] prev = new int[m];
        for (int c = 1; c < m; c++) {
            best[c] = Float.MAX_VALUE;
        }
        for (int a = 0; a < m - 1; a++) {
            if (best[a] == Float.MAX_VALUE) {
                continue;
            }
            int[] ca = cands.get(a);
            float room = a == 0 ? firstAvail : avail;
            boolean aHyphen = ca[1] > 0;
            for (int b = a + 1; b < m; b++) {
                int[] cb = cands.get(b);
                float nat;
                float stretch;
                if (cb[0] == ca[0]) {
                    if (cb[1] == 0) {
                        continue;
                    }
                    Piece q = pieces.get(cb[0]);
                    nat = measurer.width(visible(q.text.substring(ca[1], cb[1])) + "-", q.style);
                    stretch = 0;
                } else {
                    nat = (ca[1] > 0 ? sizes.get(a)[1] : pieces.get(ca[0]).width)
                            + cum[cb[0]] - cum[ca[0] + 1];
                    stretch = spaces[cb[0]] - spaces[ca[0]];
                    if (cb[1] > 0) {
                        nat += sizes.get(b)[0];
                    } else {
                        float trailing = pieces.get(cb[0] - 1).spaceWidth;
                        nat -= trailing;
                        stretch -= trailing;
                    }
                }
                // the last line is set ragged, so it never shrinks
                float give = b == m - 1 ? 0 : stretch * SPACE_SHRINK;
                if (nat > room + give + 0.01f) {
                    if (cb[1] == 0) {
                        // every later candidate is wider still
                        break;
                    }
                    continue;
                }
                float total = best[a] + demerits(b == m - 1, room - nat, stretch,
                        cb[1] > 0, aHyphen);
                if (total < best[b]) {
                    best[b] = total;
                    prev[b] = a;
                }
            }
        }
        if (best[m - 1] == Float.MAX_VALUE) {
            return null;
        }
        int lines = 0;
        for (int c = prev[m - 1]; c != 0; c = prev[c]) {
            lines++;
        }
        int[][] plan = new int[lines][];
        int k = lines;
        for (int c = prev[m - 1]; c != 0; c = prev[c]) {
            plan[--k] = cands.get(c);
        }
        return plan;
    }

    /// TeX's demerits for one line: the cube of how far its spaces stretch, squared with the
    /// line penalty, plus a penalty for a hyphen and more for a second in a row. The last
    /// line is set ragged and costs nothing for its slack.
    private static float demerits(boolean lastLine, float slack, float stretch,
            boolean hyphen, boolean afterHyphen) {
        if (lastLine) {
            return 1;
        }
        float badness;
        if (slack < -0.01f) {
            // shrinking: the adjustment ratio runs from 0 down to -1
            float r = -slack / (stretch * SPACE_SHRINK);
            badness = Math.min(10000, 100 * r * r * r);
        } else if (stretch <= 0.01f) {
            badness = slack > 0.5f ? 10000 : 0;
        } else {
            float r = slack / (stretch * 0.5f);
            badness = Math.min(10000, 100 * r * r * r);
        }
        float d = (10 + badness) * (10 + badness);
        if (hyphen) {
            d += 2500;
            if (afterHyphen) {
                d += 3000;
            }
        }
        return d;
    }

    private static boolean hasTabOrBreak(List<Piece> pieces) {
        for (Piece q : pieces) {
            int k = q.kind;
            if (k == Piece.TAB || k == Piece.BREAK) {
                return true;
            }
        }
        return false;
    }

    private static String visible(String part) {
        return part.length() > 0 && part.charAt(part.length() - 1) == LineBreaking.SOFT_HYPHEN
                ? part.substring(0, part.length() - 1) : part;
    }

    /// The phonetic guide and the enclosure of a guided piece, as items of no paragraph.
    private void guides(List<LayoutItem> items, Piece q, float x, float baseline, float height) {
        TextStyle st = q.style;
        float asc = measurer.ascent(st);
        float desc = measurer.descent(st);
        if (st.ruby.length() > 0) {
            TextStyle rs = rubyStyle(st);
            float rw = measurer.width(st.ruby, rs);
            items.add(new LayoutItem(LayoutItem.TEXT, x + (q.width - rw) / 2, 0, rw, height,
                    baseline - asc - measurer.descent(rs), st.ruby, rs, null, 0, null, null, 0,
                    null));
        }
        if (st.enclose != TextStyle.ENCLOSE_NONE) {
            float side = asc + desc;
            float r = Math.min(q.width / 2, side * 0.6f);
            float cx = x + q.width / 2;
            float cy = baseline - (asc - desc) / 2;
            int color = st.color & 0xffffff;
            if (st.enclose == TextStyle.ENCLOSE_SQUARE) {
                items.add(LayoutItem.line(cx - r, cy - r, 2 * r, 0, color));
                items.add(LayoutItem.line(cx - r, cy + r, 2 * r, 0, color));
                items.add(LayoutItem.line(cx - r, cy - r, 0, 2 * r, color));
                items.add(LayoutItem.line(cx + r, cy - r, 0, 2 * r, color));
            } else {
                int n = 24;
                for (int k = 0; k < n; k++) {
                    double a0 = 2 * Math.PI * k / n;
                    double a1 = 2 * Math.PI * (k + 1) / n;
                    float x0 = cx + (float) (r * Math.cos(a0));
                    float y0 = cy + (float) (r * Math.sin(a0));
                    items.add(LayoutItem.line(x0, y0, cx + (float) (r * Math.cos(a1)) - x0,
                            cy + (float) (r * Math.sin(a1)) - y0, color));
                }
            }
        }
    }

    private static final int PLACEHOLDER_COLOR = 0x808080;
    private static final int BOUNDARY_COLOR = 0xa0a0a0;
    private static final int DESIGN_COLOR = 0x2b579a;

    /// A content control's boundary: a hairline box, blue in design mode, and
    /// a light shade behind a placeholder.
    private static void controlBoundary(List<LayoutItem> items, Piece q, float x, float w,
            float baseline) {
        float top = baseline - q.ascent;
        float h = q.ascent + q.descent;
        if (q.control.isShowingPlaceholder()) {
            items.add(LayoutItem.fill(x, top, w, h, 0xf0f0f0));
        }
        int color = q.control.design ? DESIGN_COLOR : BOUNDARY_COLOR;
        items.add(LayoutItem.line(x, top, w, 0, color));
        items.add(LayoutItem.line(x, top + h, w, 0, color));
        items.add(LayoutItem.line(x, top, 0, h, color));
        items.add(LayoutItem.line(x + w, top, 0, h, color));
    }

    private Piece objectPiece(Inline obj, TextStyle st, int at, float avail, float scale) {
        Piece p = new Piece();
        p.style = st;
        p.start = at;
        p.ascent = measurer.ascent(st);
        p.descent = measurer.descent(st);
        p.kind = Piece.WORD;
        if (obj instanceof TextBreak) {
            // ends the line like a line break; the line after it starts a page or column
            p.kind = Piece.BREAK;
            p.pageBreak = ((TextBreak) obj).isPage() ? Piece.TO_PAGE : Piece.TO_COLUMN;
            return p;
        }
        if (obj instanceof PositionalTab) {
            // advances to the next stop as a tab character does
            p.kind = Piece.TAB;
            p.text = "\t";
            return p;
        }
        if (obj instanceof Equation && ((Equation) obj).professional) {
            Equation e = (Equation) obj;
            MathLayout.Box box = new MathLayout(measurer, st, e.display).layout(e.tree());
            p.math = box;
            p.kind = Piece.BOX;
            p.width = box.width;
            p.ascent = Math.max(p.ascent, box.ascent);
            p.descent = Math.max(p.descent, box.descent);
            return p;
        }
        if (obj instanceof Picture || obj instanceof EmbeddedComponent) {
            float w;
            float h;
            if (obj instanceof Picture) {
                p.picture = (Picture) obj;
                w = p.picture.width;
                h = p.picture.height;
            } else {
                p.component = (EmbeddedComponent) obj;
                w = p.component.width;
                h = p.component.height;
            }
            float[] size = fit(w * scale, h * scale, Math.max(1, avail), bodyHeight() * 0.9f);
            p.kind = Piece.BOX;
            p.width = size[0];
            p.ascent = size[1];
            p.descent = 0;
            return p;
        }
        if (obj instanceof Note) {
            Note n = (Note) obj;
            p.note = n;
            p.style = st.withScript(TextStyle.SUPERSCRIPT);
            p.text = n.mark != null && n.mark.length() > 0 ? n.mark : noteMark(n);
            // one object character, and the paginator finds it to renumber per page
            p.field = NOTE_REF + n.id;
        } else if (obj instanceof ContentControl) {
            ContentControl c = (ContentControl) obj;
            p.control = c;
            p.text = c.displayText();
            if (c.isShowingPlaceholder()) {
                p.style = p.style.withColor(PLACEHOLDER_COLOR);
            }
        } else if (obj instanceof Field) {
            Field f = (Field) obj;
            String kind = f.showCode ? null : fieldKind(f.instruction);
            p.field = kind;
            if (kind != null) {
                hasFields = true;
                StringBuilder room = new StringBuilder();
                for (int d = 0; d < fieldDigits; d++) {
                    room.append('0');
                }
                p.text = room.toString();
            } else {
                p.text = f.displayText();
            }
        } else {
            p.text = obj.displayText();
        }
        p.width = measurer.width(p.text, p.style);
        return p;
    }

    private static String fieldKind(String instruction) {
        String s = Ids.asciiLower(instruction.trim());
        if ("page".equals(s) || s.startsWith("page ")) {
            return "PAGE";
        }
        if ("numpages".equals(s) || s.startsWith("numpages ")) {
            return "NUMPAGES";
        }
        return null;
    }

    /// A paragraph's lines, each a slice. The first carries the space before and the last the
    /// space after. Each line takes the stretch of the column the floats leave free at its
    /// height, and moves down past them when that stretch is too narrow to hold text.
    private List<Slice> paragraph(Paragraph p, Flow flow, List<Note> endnotes, float scale) {
        String outer = paraLanguage;
        paraLanguage = doc == null ? "" : doc.languageFor(p.style);
        try {
            return paragraphIn(p, flow, endnotes, scale);
        } finally {
            paraLanguage = outer;
        }
    }

    /// The language a piece's text hyphenates in: its run's own, else its paragraph style's,
    /// else the document's default. A reader leaves a run's language unset when it equals the
    /// default, so the default has to be looked up here or a German document breaks as English.
    private String language(Piece q) {
        String own = q.style.getLanguage();
        return own.length() > 0 ? own : paraLanguage;
    }

    private List<Slice> paragraphIn(Paragraph p, Flow flow, List<Note> endnotes, float scale) {
        float width = flow.width;
        String marker = marker(p);
        float left = Math.min(width * 0.8f, Math.max(0, p.indent * scale));
        if (marker != null) {
            left = Math.min(width * 0.8f, left + LIST_INDENT * (Math.max(0, p.listLevel) + 1));
        }
        float right = Math.max(0, Math.min(width * 0.5f, p.rightIndent * scale));
        if (left + right > width - 10) {
            right = Math.max(0, width - 10 - left);
        }
        List<Anchored> floats = new ArrayList<Anchored>();
        StyleDef def = doc == null ? null : doc.styleDef(p.style);
        List<Piece> pieces = pieces(p.text, Math.max(10, width - left - right), scale,
                p.headingLevel(), def, floats);
        if (!pieces.isEmpty() && pieces.get(pieces.size() - 1).pageBreak != 0) {
            // a page or column break that ends the paragraph leaves its mark, an empty line, at
            // the top of the next page, as Word draws it; without one the break would have no
            // line to move there
            Piece brk = pieces.get(pieces.size() - 1);
            Piece mark = new Piece();
            mark.kind = Piece.WORD;
            mark.style = brk.style;
            mark.start = brk.start + 1;
            mark.ascent = brk.ascent;
            mark.descent = brk.descent;
            pieces.add(mark);
        }
        List<Slice> out = new ArrayList<Slice>();
        TextStyle base = scaled(defined(def, themed(p.headingLevel(), p.text.runCount() > 0
                ? p.text.runStyle(0) : TextStyle.DEFAULT)), scale);
        float paraTop = flow.y;
        // spacing never exceeds a page: Word caps it there too, and more would only add pages
        // of nothing
        float before = Math.min(p.before * scale, bodyHeight());
        Slice floatHolder = new Slice(0);
        for (Anchored a : floats) {
            addFloat(flow, a.picture, paraTop + before, floatHolder, paraTop, p.id, a.start);
        }
        float lineGuess = (measurer.ascent(base) + measurer.descent(base))
                * Math.max(0.5f, lineSpacing(p));
        float y = paraTop + before;
        int i = 0;
        boolean first = true;
        float carry = 0;
        List<Float> pres = new ArrayList<Float>();
        Slice cap = dropCap(p, pieces, base, lineGuess, left, endnotes);
        float capIndent = cap == null || p.dropCapMargin ? 0 : cap.height;
        int lineNo = 0;
        int pendingBreak = 0;
        List<Integer> breakLines = new ArrayList<Integer>();
        int[][] plan = null;
        if (Paragraph.JUSTIFY.equals(p.align) && cap == null && floats.isEmpty()
                && pieces.size() > 1 && pieces.size() <= TOTAL_FIT_LIMIT && !hasTabOrBreak(pieces)) {
            float firstLeft = Math.max(0, Math.min(width * 0.8f, left + p.firstLine * scale));
            plan = totalFit(pieces, Math.max(10, width - right - firstLeft),
                    Math.max(10, width - right - left));
        }
        // the piece the last planned hyphen split, and the offset its remainder starts at
        int splitPiece = -1;
        int splitBase = 0;
        // a line break that ends the paragraph opens an empty line after it, as word
        // processors and Keynote draw a trailing Shift-Return
        boolean emptyTail = false;
        do {
            float lineLeft = left;
            if (first && !labelHangs(p, marker)) {
                lineLeft = Math.max(0, Math.min(width * 0.8f, left + p.firstLine * scale));
            }
            if (lineNo < p.dropCapLines && capIndent > 0) {
                lineLeft = Math.min(width * 0.8f, left + capIndent);
            }
            lineNo++;
            float hi = width - right;
            float[] fr = flow.free(y, lineGuess, lineLeft, hi);
            float gap = carry;
            carry = 0;
            for (int guard = 0; fr[1] - fr[0] < Math.min(MIN_LINE, hi - lineLeft) && guard < 64;
                    guard++) {
                float next = flow.nextClear(y, lineGuess);
                if (next <= y + 0.01f) {
                    break;
                }
                gap += next - y;
                y = next;
                fr = flow.free(y, lineGuess, lineLeft, hi);
            }
            float x0 = fr[0];
            float avail = Math.max(10, fr[1] - fr[0]);
            List<Piece> line = new ArrayList<Piece>();
            float x = 0;
            boolean hard = false;
            int breakAfter = 0;
            boolean narrowed = fr[1] - fr[0] < hi - lineLeft - 0.01f;
            boolean pushDown = false;
            if (narrowed) {
                // a float narrows the line: the plan assumed the full measure
                plan = null;
            }
            int[] planned = plan != null && out.size() < plan.length ? plan[out.size()] : null;
            while (i < pieces.size()) {
                Piece q = pieces.get(i);
                if (planned != null && i == planned[0]
                        && (planned[1] > 0 || !line.isEmpty())) {
                    if (planned[1] > 0) {
                        int off = planned[1] - (splitPiece == i ? splitBase : 0);
                        line.add(splitAt(q, off));
                        splitPiece = i;
                        splitBase = planned[1];
                    }
                    break;
                }
                if (q.kind == Piece.BREAK) {
                    line.add(q);
                    i++;
                    hard = true;
                    breakAfter = q.pageBreak;
                    break;
                }
                if (q.kind == Piece.TAB) {
                    q.width = tabWidth(p, pieces, i, x0 + x, left, scale);
                }
                float w = q.width;
                // a planned line may shrink its spaces, as totalFit allowed it to
                float shrink = 0;
                if (planned != null) {
                    for (Piece lp : line) {
                        shrink += lp.spaceWidth;
                    }
                    shrink *= SPACE_SHRINK;
                }
                if (x + w - q.spaceWidth > avail + shrink + 0.01f && !line.isEmpty()) {
                    // the plan no longer matches the room: break greedily from here on
                    plan = null;
                    Piece head = q.kind == Piece.WORD ? hyphenate(q, avail - x) : null;
                    if (head != null) {
                        line.add(head);
                    }
                    break;
                }
                if (x + w - q.spaceWidth > avail + 0.01f && narrowed && line.isEmpty()) {
                    // too wide for the room beside a float: go below it instead of breaking
                    pushDown = true;
                    break;
                }
                if (x + w - q.spaceWidth > avail + shrink + 0.01f && q.kind == Piece.WORD
                        && q.text.length() > 1) {
                    // a word wider than the line: break it between letters
                    Piece head = splitWord(q, avail - x);
                    line.add(head);
                    break;
                }
                line.add(q);
                x += w;
                i++;
            }
            if (pushDown) {
                float next = flow.nextClear(y, lineGuess);
                if (next > y + 0.01f) {
                    carry = gap + next - y;
                    y = next;
                    continue;
                }
                // nothing to go below: break the word after all
                Piece head = splitWord(pieces.get(i), avail);
                line.add(head);
            }
            boolean last = i >= pieces.size();
            Slice s = line(p, line, marker != null && first ? marker : null, left,
                    labelHangs(p, marker) ? Math.max(0, left + p.firstLine * scale) : -1, x0, avail,
                    base, hard || last, endnotes);
            float pre = gap + (first ? before : 0);
            if (pre > 0) {
                s.height += pre;
                s.shift(0, pre);
                s.extent = 0;
            }
            y += s.height - pre;
            if (pendingBreak != 0) {
                // the line after an inline page or column break; the line before it must not
                // drag it back by keeping with it
                s.breakBefore = pendingBreak == Piece.TO_PAGE;
                s.columnBreak = pendingBreak == Piece.TO_COLUMN;
                breakLines.add(Integer.valueOf(out.size()));
            }
            pendingBreak = breakAfter;
            out.add(s);
            pres.add(Float.valueOf(Math.max(0, pre)));
            first = false;
            emptyTail = hard && breakAfter == 0 && i >= pieces.size();
        } while (i < pieces.size() || emptyTail);
        Slice firstSlice = out.get(0);
        for (LayoutItem it : floatHolder.items) {
            firstSlice.items.add(it);
        }
        if (cap != null) {
            float pre = pres.get(0).floatValue();
            for (LayoutItem it : cap.items) {
                firstSlice.items.add(it.moved(0, pre));
            }
        }
        firstSlice.extent = Math.max(firstSlice.extent, floatHolder.extent);
        firstSlice.breakBefore = p.pageBreak;
        firstSlice.columnBreak = p.columnBreak;
        Slice lastSlice = out.get(out.size() - 1);
        decorate(p, out, pres, Math.min(left, Math.max(0, left + p.firstLine * scale)), width - right);
        lastSlice.height += Math.min(spaceAfter(p) * scale, bodyHeight());
        lastSlice.keepNext = p.keepNext;
        int n = out.size();
        if (p.keepLines) {
            for (int k = 0; k < n - 1; k++) {
                out.get(k).keepNext = true;
            }
        } else if (p.widowControl && n >= 2) {
            // no orphan (a first line alone at a page's foot) and no widow (a last line alone
            // at the top of the next)
            out.get(0).keepNext = true;
            out.get(n - 2).keepNext = true;
        }
        for (Integer k : breakLines) {
            out.get(k.intValue() - 1).keepNext = false;
        }
        float total = 0;
        for (Slice s : out) {
            total += s.height;
        }
        flow.y = paraTop + total;
        return out;
    }

    // The paragraph's shading and borders, under and around its lines; `pres` is the space each
    // slice carries above its line.
    private static void decorate(Paragraph p, List<Slice> out, List<Float> pres, float x0, float x1) {
        if (p.shading < 0 && p.borders == 0) {
            return;
        }
        float pad = 2;
        float bw = p.borderWidth;
        int n = out.size();
        for (int k = 0; k < n; k++) {
            Slice s = out.get(k);
            float top = pres.get(k).floatValue();
            float bottom = s.height;
            if (k == 0) {
                top = Math.max(0, top - pad);
            }
            List<LayoutItem> under = new ArrayList<LayoutItem>();
            if (p.shading >= 0) {
                under.add(LayoutItem.fill(x0 - pad, top, x1 - x0 + 2 * pad, bottom - top, p.shading));
            }
            if ((p.borders & Paragraph.BORDER_LEFT) != 0) {
                under.add(LayoutItem.fill(x0 - pad - bw, top, bw, bottom - top, p.borderColor));
            }
            if ((p.borders & Paragraph.BORDER_RIGHT) != 0) {
                under.add(LayoutItem.fill(x1 + pad, top, bw, bottom - top, p.borderColor));
            }
            if (k == 0 && (p.borders & Paragraph.BORDER_TOP) != 0) {
                under.add(LayoutItem.fill(x0 - pad - bw, top - bw, x1 - x0 + 2 * pad + 2 * bw, bw, p.borderColor));
            }
            if (k == n - 1 && (p.borders & Paragraph.BORDER_BOTTOM) != 0) {
                under.add(LayoutItem.fill(x0 - pad - bw, bottom, x1 - x0 + 2 * pad + 2 * bw, bw, p.borderColor));
            }
            s.items.addAll(0, under);
        }
    }

    /// The width a tab takes: up to the next stop past `at`, less the text the stop aligns.
    private float tabWidth(Paragraph p, List<Piece> pieces, int index, float at, float left,
            float scale) {
        Piece tab = pieces.get(index);
        tab.leader = 0;
        TabStop stop = null;
        for (TabStop t : p.tabs) {
            if (left + t.position * scale > at + 0.5f) {
                stop = t;
                break;
            }
        }
        if (stop == null) {
            float rel = at - left;
            float next = left + ((int) Math.floor(rel / TAB) + 1) * TAB;
            return Math.max(1, next - at);
        }
        tab.leader = stop.leader;
        float target = left + stop.position * scale - at;
        if (TabStop.LEFT.equals(stop.alignment)) {
            return Math.max(1, target);
        }
        float seg = 0;
        boolean decimal = TabStop.DECIMAL.equals(stop.alignment);
        for (int k = index + 1; k < pieces.size(); k++) {
            Piece q = pieces.get(k);
            if (q.kind == Piece.TAB || q.kind == Piece.BREAK) {
                break;
            }
            int dot = decimal ? q.text.indexOf('.') : -1;
            if (dot >= 0) {
                seg += measurer.width(q.text.substring(0, dot), q.style);
                break;
            }
            boolean lastOfSegment = k + 1 >= pieces.size() || pieces.get(k + 1).kind != Piece.WORD;
            seg += lastOfSegment ? q.width - q.spaceWidth : q.width;
        }
        float w = TabStop.CENTER.equals(stop.alignment) ? target - seg / 2 : target - seg;
        return Math.max(1, w);
    }

    /// Takes a drop cap's letter off the first word and lays it out as a slice of its own, its
    /// top on the first line's and its baseline on the last spanned line's. The slice's height
    /// field carries the room the letter takes from the lines beside it.
    private Slice dropCap(Paragraph p, List<Piece> pieces, TextStyle base, float lineGuess,
            float left, List<Note> endnotes) {
        if (p.dropCapLines <= 0 || pieces.isEmpty()) {
            return null;
        }
        Piece q = pieces.get(0);
        if (q.kind != Piece.WORD || q.text.length() < 2 || q.text.charAt(0) == ' ') {
            return null;
        }
        float baseAscent = measurer.ascent(base);
        float want = baseAscent + lineGuess * (p.dropCapLines - 1);
        TextStyle unit = q.style.withSize(100);
        float ascentAt100 = Math.max(1, measurer.ascent(unit));
        TextStyle big = q.style.withSize(Math.max(q.style.size, 100 * want / ascentAt100 * 0.95f));
        Piece letter = new Piece();
        letter.kind = Piece.WORD;
        letter.style = big;
        letter.start = q.start;
        letter.text = q.text.substring(0, 1);
        letter.width = measurer.width(letter.text, big);
        letter.ascent = measurer.ascent(big);
        letter.descent = measurer.descent(big);
        q.text = q.text.substring(1);
        q.start++;
        float word = measurer.width(q.text.trim(), q.style);
        q.width = measurer.width(q.text, q.style);
        q.spaceWidth = q.width - word;
        float gap = 4;
        float x = p.dropCapMargin ? left - letter.width - gap : left;
        List<Piece> one = new ArrayList<Piece>();
        one.add(letter);
        Slice s = line(p, one, null, left, -1, x, letter.width + gap, big, true, endnotes);
        s.shift(0, baseAscent + lineGuess * (p.dropCapLines - 1) - letter.ascent);
        s.height = letter.width + gap;
        return s;
    }

    private Piece splitWord(Piece q, float room) {
        int n = 1;
        while (n < q.text.length() - 1
                && measurer.width(q.text.substring(0, n + 1), q.style) <= room) {
            n++;
        }
        // a path or a compound breaks after its last slash or hyphen that fits, as Keynote and
        // Word break "retro/rim/j2me/winphone7", rather than between two letters of a name
        for (int k = n; k > 0; k--) {
            char c = q.text.charAt(k - 1);
            if (c == '/' || c == '-' || c == '\\') {
                n = k;
                break;
            }
        }
        Piece head = new Piece();
        head.kind = Piece.WORD;
        head.style = q.style;
        head.start = q.start;
        head.ascent = q.ascent;
        head.descent = q.descent;
        head.text = q.text.substring(0, n);
        head.width = measurer.width(head.text, q.style);
        q.text = q.text.substring(n);
        q.start += n;
        float word = measurer.width(q.text.trim(), q.style);
        q.width = measurer.width(q.text, q.style);
        q.spaceWidth = q.width - word;
        return head;
    }

    /// Whether a list paragraph places its label by its first-line indent: a hanging indent
    /// wider than the default label room puts the label that far left of the text, which
    /// starts every line at the text indent, as Keynote and PowerPoint lay a list out. A
    /// narrower one keeps the label just left of the text.
    private static boolean labelHangs(Paragraph p, String marker) {
        return marker != null && p.firstLine < -LIST_INDENT;
    }

    private Slice line(Paragraph p, List<Piece> line, String marker, float left, float labelX,
            float x0, float avail, TextStyle base, boolean lastLine, List<Note> endnotes) {
        float ascent = measurer.ascent(base);
        float descent = measurer.descent(base);
        float used = 0;
        int gaps = 0;
        for (int k = 0; k < line.size(); k++) {
            Piece q = line.get(k);
            if (q.kind == Piece.BREAK) {
                continue;
            }
            ascent = Math.max(ascent, q.ascent);
            descent = Math.max(descent, q.descent);
            used += q.width;
            if (k < line.size() - 1 && q.spaceWidth > 0) {
                gaps++;
            }
        }
        Piece tail = line.isEmpty() ? null : line.get(line.size() - 1);
        if (tail != null && tail.kind == Piece.BREAK && line.size() > 1) {
            tail = line.get(line.size() - 2);
        }
        if (tail != null && tail.kind == Piece.WORD) {
            used -= tail.spaceWidth;
        }
        boolean justified = Paragraph.JUSTIFY.equals(p.align) && !lastLine && gaps > 0;
        // a justified line that totalFit planned tight shrinks its spaces: negative extra
        float extra = justified ? avail - used : Math.max(0, avail - used);
        float x = x0;
        float gapExtra = 0;
        if (Paragraph.CENTER.equals(p.align)) {
            x += extra / 2;
        } else if (Paragraph.RIGHT.equals(p.align)) {
            x += extra;
        } else if (justified
                || Paragraph.DISTRIBUTE.equals(p.align) && gaps > 0) {
            gapExtra = extra / gaps;
        } else if (Paragraph.DISTRIBUTE.equals(p.align)) {
            x += extra / 2;
        }
        float natural = ascent + descent;
        float height = natural * Math.max(0.5f, lineSpacing(p));
        if (spec.linesPerPage > 0) {
            // the line grid: every line takes a whole number of pitches
            float pitch = spec.contentHeight() / spec.linesPerPage;
            height = Math.max(1, (float) Math.ceil(height / pitch - 0.01f)) * pitch;
        }
        float baseline = ascent;
        Slice s = new Slice(height);
        if (marker != null) {
            TextStyle ms = base.withScript(TextStyle.BASELINE).withLink(null).withRevision(null)
                    .withUnderline(false).withStrike(false).withBackground(TextStyle.NO_BACKGROUND);
            float mw = measurer.width(marker, ms);
            Picture lp = Paragraph.BULLET.equals(p.list) ? p.listPicture : null;
            if (lp != null && lp.width > 0 && lp.height > 0) {
                // a picture bullet: drawn at its own size, centred on the text's x-height
                float pw = lp.width;
                float ph = lp.height;
                float px = Math.max(0, left - LIST_INDENT * 0.85f - Math.max(0, pw - LIST_INDENT * 0.7f));
                float py = Math.max(0, baseline - ascent * 0.35f - ph / 2);
                s.items.add(new LayoutItem(LayoutItem.PICTURE, px, py, pw, ph, 0, null, null,
                        p.id, 0, lp, null, 0, null));
                mw = -1;
            }
            if (mw >= 0) {
                float mx = labelX >= 0 ? labelX
                        : Math.max(0, left - LIST_INDENT * 0.85f - Math.max(0, mw - LIST_INDENT * 0.7f));
                s.items.add(new LayoutItem(LayoutItem.TEXT, mx, 0, mw, height, baseline, marker, ms,
                        null, 0, null, null, 0, null));
            }
        }
        for (int k = 0; k < line.size(); k++) {
            Piece q = line.get(k);
            if (q.kind == Piece.BREAK) {
                s.items.add(new LayoutItem(LayoutItem.TEXT, x, 0, 0, height, baseline, "",
                        q.style, p.id, q.start, null, null, 0, null));
                continue;
            }
            float w = q.width + (q.spaceWidth > 0 && k < line.size() - 1 ? gapExtra : 0);
            if (q.kind == Piece.TAB && q.leader != 0) {
                s.items.add(leader(q, x, w, height, baseline));
            }
            if (q.math != null) {
                // the anchor carries the equation's character for the caret; the glyphs and
                // strokes belong to no paragraph, so hit testing passes over them
                s.items.add(new LayoutItem(LayoutItem.TEXT, x, 0, q.width, height, baseline, "",
                        q.style, p.id, q.start, null, null, 0, null));
                for (int g = 0; g < q.math.glyphs.size(); g++) {
                    MathLayout.Glyph gl = q.math.glyphs.get(g);
                    s.items.add(new LayoutItem(LayoutItem.TEXT, x + gl.x, 0, gl.width, height,
                            baseline + gl.y, gl.text, gl.style, null, 0, null, null, 0, null));
                }
                for (int g = 0; g < q.math.lines.size(); g++) {
                    float[] l = q.math.lines.get(g);
                    s.items.add(LayoutItem.line(x + l[0], baseline + l[1], l[2], l[3],
                            q.style.color & 0xffffff));
                }
            } else if (q.kind == Piece.BOX) {
                float top = baseline - q.ascent;
                if (q.picture != null) {
                    s.items.add(new LayoutItem(LayoutItem.PICTURE, x, top, q.width, q.ascent,
                            baseline, null, q.style, p.id, q.start, flowed(q.picture), null, 0, null));
                } else {
                    s.items.add(new LayoutItem(LayoutItem.COMPONENT, x, top, q.width, q.ascent,
                            baseline, null, q.style, p.id, q.start, null, q.component, 0, null));
                }
            } else {
                if (q.style.background != TextStyle.NO_BACKGROUND && q.kind == Piece.WORD) {
                    s.items.add(LayoutItem.fill(x, baseline - q.ascent, w, q.ascent + q.descent,
                            q.style.background));
                }
                float shift = TextStyle.SUPERSCRIPT.equals(q.style.script) ? -q.style.size * 0.35f
                        : TextStyle.SUBSCRIPT.equals(q.style.script) ? q.style.size * 0.15f
                        : -q.style.position;
                if (q.control != null) {
                    controlBoundary(s.items, q, x, w, baseline);
                }
                float tx = x;
                if (q.style.ruby.length() > 0 || q.style.enclose != TextStyle.ENCLOSE_NONE) {
                    guides(s.items, q, x, baseline + shift, height);
                    tx = x + Math.max(0, (q.width - measurer.width(q.text, q.style)) / 2);
                }
                s.items.add(new LayoutItem(LayoutItem.TEXT, tx, 0, w - (tx - x), height,
                        baseline + shift, q.kind == Piece.TAB ? "" : q.text, q.style, p.id,
                        q.start, null, null, 0, q.field));
                if (q.hyphen) {
                    float hx = x + measurer.width(visible(q.text), q.style);
                    s.items.add(new LayoutItem(LayoutItem.TEXT, hx, 0, w - (hx - x), height,
                            baseline + shift, "-", q.style, null, 0, null, null, 0, null));
                }
            }
            if (q.note != null) {
                if (Note.ENDNOTE.equals(q.note.kind)) {
                    endnotes.add(markedNote(q.note, q.text));
                } else if (pageNoteRules.containsKey(q.note.id)) {
                    // marked when its page is known
                    s.notes.add(q.note);
                } else {
                    s.notes.add(markedNote(q.note, q.text));
                }
            }
            x += w;
        }
        if (line.isEmpty()) {
            // an empty paragraph still has a line the caret stands on (and a hint is drawn
            // at); without an item of its own, caretRect found nothing and the caret
            // vanished after every Enter
            s.items.add(new LayoutItem(LayoutItem.TEXT, x, 0, 0, height, baseline, "", base,
                    p.id, 0, null, null, 0, null));
        }
        if (p.isRtlIn(cur.has(PageSpec.RTL))) {
            // right to left: the line reads from its right edge, so every item is mirrored
            // within the line's box, the alignment with it
            for (int k = 0; k < s.items.size(); k++) {
                LayoutItem it = s.items.get(k);
                float dx = 2 * x0 + avail - 2 * it.x - it.width;
                if (it.kind == LayoutItem.TEXT && it.paragraphId != null && it.text != null
                        && it.text.length() > 0 && it.text.charAt(it.text.length() - 1) == ' ') {
                    // a word carries the spaces after it, and the painter draws a text from
                    // its left edge. Mirrored, those spaces belong on the word's left, between
                    // it and the word read after it; drawn from the box's left they ended up
                    // on the right, and two words of a right-to-left line ran together. The
                    // glyphs are moved to end at the right edge of the word's mirrored box.
                    float glyphs = measurer.width(LayoutPainter.rtrim(it.text), it.style);
                    dx += Math.max(0, it.width - glyphs);
                }
                s.items.set(k, it.moved(dx, 0));
            }
        }
        return s;
    }

    /// The dots, dashes or rule that fill a tab with a leader. The item belongs to no paragraph,
    /// so the caret and the hit testing never land on it.
    private LayoutItem leader(Piece q, float x, float w, float height, float baseline) {
        TextStyle ls = q.style.withUnderline(false).withStrike(false).withLink(null)
                .withRevision(null).withBackground(TextStyle.NO_BACKGROUND);
        float one = Math.max(0.5f, measurer.width(String.valueOf(q.leader), ls));
        int n = (int) Math.floor((w - one) / one);
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < n && k < 2000; k++) {
            b.append(q.leader);
        }
        String t = b.toString();
        float tw = measurer.width(t, ls);
        return new LayoutItem(LayoutItem.TEXT, x + w - tw - one * 0.5f, 0, tw, height, baseline,
                t, ls, null, 0, null, null, 0, null);
    }

    /// A note whose first paragraph starts with its reference mark.
    private static Note markedNote(Note n, String mark) {
        List<Block> blocks = new ArrayList<Block>(n.blocks);
        TextStyle sup = TextStyle.DEFAULT.withScript(TextStyle.SUPERSCRIPT);
        if (!blocks.isEmpty() && blocks.get(0) instanceof Paragraph) {
            Paragraph p = (Paragraph) blocks.get(0);
            TextStyle s = p.text.runCount() > 0 ? p.text.runStyle(0) : TextStyle.DEFAULT;
            sup = s.withScript(TextStyle.SUPERSCRIPT);
            RichText t = new RichText.Builder().append(mark, sup).append(" ", s).append(p.text)
                    .build();
            blocks.set(0, p.withText(t));
        } else {
            blocks.add(0, new Paragraph(n.id + "-mark", new RichText.Builder()
                    .append(mark, sup).build()));
        }
        return new Note(n.id, n.kind, mark, blocks);
    }

    private List<Slice> noteSlices(Note n, float width) {
        List<Slice> out = new ArrayList<Slice>();
        for (Block b : n.blocks) {
            if (b instanceof Paragraph) {
                out.addAll(paragraph((Paragraph) b, new Flow(width), new ArrayList<Note>(),
                        NOTE_SCALE));
            } else {
                List<Block> one = new ArrayList<Block>();
                one.add(b);
                out.addAll(blocks(one, width, new ArrayList<Note>()));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ tables

    private List<Slice> table(Table t, float width, List<Note> endnotes) {
        int rows = t.rows();
        int cols = Math.max(1, t.columns());
        float[] colX = columnEdges(t, cols, width);
        float[] rowH = new float[rows];
        List<List<Slice>> content = new ArrayList<List<Slice>>();
        List<int[]> anchors = new ArrayList<int[]>();
        for (int r = 0; r < rows; r++) {
            rowH[r] = 0;
            for (int c = 0; c < cols; c++) {
                if (t.covered(r, c)) {
                    continue;
                }
                Table.Merge m = t.span(r, c);
                int spanR = m == null ? 1 : m.rows;
                int spanC = m == null ? 1 : m.columns;
                Table.CellFormat cf = t.cellFormat(r, c);
                float pad = pad(cf);
                float inner = Math.max(4, colX[Math.min(cols, c + spanC)] - colX[c] - 2 * pad);
                float h = 2 * pad;
                List<Slice> cell;
                if (cf.isVertical()) {
                    // vertical text is set along the row's height: a fixed row gives its lines
                    // that length, otherwise they run as long as the page allows and the row
                    // grows to the longest one
                    float along = t.rowHeight(r) > 2 * pad + 4 ? t.rowHeight(r) - 2 * pad
                            : Math.max(4, cur.contentHeight() / 2);
                    cell = blocks(t.cell(r, c), along, endnotes);
                    float extent = 0;
                    for (Slice s : cell) {
                        for (LayoutItem it : s.items) {
                            extent = Math.max(extent, it.x + it.width);
                        }
                    }
                    h += t.rowHeight(r) > 2 * pad + 4 ? along : extent;
                } else {
                    cell = blocks(t.cell(r, c), inner, endnotes);
                    for (Slice s : cell) {
                        h += s.height;
                    }
                }
                content.add(cell);
                anchors.add(new int[] {r, c, spanR, spanC, Math.round(h * 100)});
                if (spanR == 1) {
                    rowH[r] = Math.max(rowH[r], h);
                }
            }
            if (rowH[r] == 0) {
                rowH[r] = 2 * CELL_PAD + measurer.ascent(TextStyle.DEFAULT)
                        + measurer.descent(TextStyle.DEFAULT);
            }
            rowH[r] = Math.max(rowH[r], t.rowHeight(r));
        }
        for (int[] a : anchors) {
            if (a[2] > 1) {
                float h = a[4] / 100f;
                float sum = 0;
                for (int r = a[0]; r < Math.min(rows, a[0] + a[2]); r++) {
                    sum += rowH[r];
                }
                if (h > sum) {
                    rowH[Math.min(rows, a[0] + a[2]) - 1] += h - sum;
                }
            }
        }
        List<Slice> out = new ArrayList<Slice>();
        for (int r = 0; r < rows; r++) {
            Slice s = new Slice(rowH[r]);
            s.table = t;
            s.header = r < t.headerRows;
            out.add(s);
        }
        for (int k = 0; k < anchors.size(); k++) {
            int[] a = anchors.get(k);
            Slice s = out.get(a[0]);
            float h = 0;
            for (int r = a[0]; r < Math.min(rows, a[0] + a[2]); r++) {
                h += rowH[r];
            }
            for (int r = a[0]; r < Math.min(rows, a[0] + a[2]) - 1; r++) {
                out.get(r).keepNext = true;
            }
            float x = colX[a[1]];
            float w = colX[Math.min(cols, a[1] + a[3])] - x;
            if (t.rtl() || cur.has(PageSpec.RTL)) {
                // the first column sits at the right edge
                x = colX[cols] - x - w;
            }
            if (a[1] < t.gridBefore(a[0])) {
                // a grid column the row skips before its first cell: nothing is drawn there
                continue;
            }
            Table.CellFormat f = t.cellFormat(a[0], a[1]);
            int fill = f.shading >= 0 || f.clearsFill() ? f.shading : t.styleFill(a[0], a[1]);
            if (fill < 0 && s.header && t.style().length() == 0 && !f.clearsFill()) {
                fill = HEADER_FILL;
            }
            if (fill >= 0) {
                s.items.add(LayoutItem.fill(x, 0, w, h, fill));
            }
            float pad = pad(f);
            if (f.isVertical()) {
                verticalCell(s, content.get(k), f, x + pad, pad, Math.max(1, w - 2 * pad),
                        Math.max(1, h - 2 * pad));
                borders(s, f, x, w, h);
                continue;
            }
            float y = pad;
            float used = a[4] / 100f;
            if (f.verticalAlign == Table.CellFormat.CENTER) {
                y += Math.max(0, h - used) / 2;
            } else if (f.verticalAlign == Table.CellFormat.BOTTOM) {
                y += Math.max(0, h - used);
            }
            for (Slice c : content.get(k)) {
                for (LayoutItem item : c.items) {
                    s.items.add(item.moved(x + pad, y));
                }
                s.notes.addAll(c.notes);
                y += c.height;
            }
            borders(s, f, x, w, h);
        }
        if (!out.isEmpty()) {
            Slice gap = out.get(out.size() - 1);
            gap.height += 6;
        }
        return out;
    }

    /// Places the content of a cell whose text runs vertically: every item is turned a quarter
    /// into the cell's box, lines stacking from the right edge for top to bottom text and from
    /// the left edge for bottom to top, and the cell's vertical alignment moves the block across.
    private static void verticalCell(Slice s, List<Slice> content, Table.CellFormat f, float x, float y,
            float w, float h) {
        boolean down = f.textDirection == Table.CellFormat.TOP_TO_BOTTOM;
        float thick = 0;
        for (Slice c : content) {
            thick += c.height;
        }
        // across the lines the alignment reads from where the first line sits
        float shift = 0;
        if (f.verticalAlign == Table.CellFormat.CENTER) {
            shift = (w - thick) / 2;
        } else if (f.verticalAlign == Table.CellFormat.BOTTOM) {
            shift = w - thick;
        }
        float dx = down ? -shift : shift;
        float top = 0;
        for (Slice c : content) {
            for (LayoutItem item : c.items) {
                s.items.add(item.moved(0, top).turned(down, h, w).moved(x + dx, y));
            }
            s.notes.addAll(c.notes);
            top += c.height;
        }
    }

    private static float pad(Table.CellFormat f) {
        return f.margin >= 0 ? f.margin : CELL_PAD;
    }

    /// A cell's edges: the table's thin border, none (a gridline the screen may show), or a
    /// border of its own drawn as filled bands so its width shows on screen and in a PDF.
    private static void borders(Slice s, Table.CellFormat f, float x, float w, float h) {
        if (f.borderWidth > 0) {
            float b = f.borderWidth;
            s.items.add(LayoutItem.fill(x - b / 2, -b / 2, w + b, b, f.borderColor));
            s.items.add(LayoutItem.fill(x - b / 2, h - b / 2, w + b, b, f.borderColor));
            s.items.add(LayoutItem.fill(x - b / 2, -b / 2, b, h + b, f.borderColor));
            s.items.add(LayoutItem.fill(x + w - b / 2, -b / 2, b, h + b, f.borderColor));
            return;
        }
        int color = f.borderWidth == 0 ? LayoutItem.GRIDLINE : BORDER;
        s.items.add(LayoutItem.line(x, 0, w, 0, color));
        s.items.add(LayoutItem.line(x, h, w, 0, color));
        s.items.add(LayoutItem.line(x, 0, 0, h, color));
        s.items.add(LayoutItem.line(x + w, 0, 0, h, color));
    }

    /// Where each column of a table starts, plus where the last one ends. Columns without
    /// widths share the space equally; with widths, a table that fits keeps them and one that
    /// does not is narrowed in proportion, as Word fits a table to its column.
    static float[] columnEdges(Table t, int cols, float width) {
        float[] x = new float[cols + 1];
        List<Float> w = t.columnWidths();
        float total = 0;
        for (Float f : w) {
            total += f.floatValue();
        }
        float scale = w.size() == cols && total > width ? width / total : 1;
        for (int c = 0; c < cols; c++) {
            x[c + 1] = x[c] + (w.size() == cols ? w.get(c).floatValue() * scale : width / cols);
        }
        return x;
    }

    /// Splits a band taller than a page into page-high pieces. No text line is cut: a cut that
    /// would cross one moves up to its top, and lines and fills are clipped to each piece.
    private List<Slice> split(Slice s, float max) {
        List<Slice> out = new ArrayList<Slice>();
        float from = 0;
        while (from < s.height - 0.01f) {
            float cut = Math.min(s.height, from + max);
            if (cut < s.height) {
                for (LayoutItem item : s.items) {
                    boolean whole = item.kind == LayoutItem.TEXT || item.kind == LayoutItem.PICTURE
                            || item.kind == LayoutItem.COMPONENT;
                    if (whole && item.y < cut && item.y + item.height > cut && item.y > from) {
                        cut = item.y;
                    }
                }
                // a line taller than the page itself, starting the piece, cannot move up: it
                // takes one overfull piece, clipped at the page edge as Word clips it, instead
                // of leaving a blank page for every page-height of it
                for (LayoutItem item : s.items) {
                    boolean whole = item.kind == LayoutItem.TEXT || item.kind == LayoutItem.PICTURE
                            || item.kind == LayoutItem.COMPONENT;
                    if (whole && item.y >= from - 0.01f && item.y <= from + 0.01f
                            && item.y + item.height > cut) {
                        cut = Math.min(s.height, Math.max(cut, item.y + item.height));
                    }
                }
            }
            Slice part = new Slice(cut - from);
            part.table = s.table;
            for (LayoutItem item : s.items) {
                float top = item.y;
                float bottom = item.y + Math.max(0, item.height);
                if (item.kind == LayoutItem.LINE || item.kind == LayoutItem.FILL) {
                    float a = Math.max(top, from);
                    float b = Math.min(bottom, cut);
                    if (b < a || item.height == 0 && (top < from || top > cut)) {
                        continue;
                    }
                    part.items.add(item.withBox(item.x, a - from, item.width,
                            item.height == 0 ? 0 : b - a));
                } else if (top >= from && (top < cut || top == from)) {
                    part.items.add(item.moved(0, -from));
                }
            }
            if (from == 0) {
                part.notes.addAll(s.notes);
                part.breakBefore = s.breakBefore;
            }
            // nothing but the space after an overfull line: no page of its own
            if (from == 0 || !part.items.isEmpty()) {
                out.add(part);
            }
            from = cut;
        }
        out.get(out.size() - 1).keepNext = s.keepNext;
        return out;
    }

    // ------------------------------------------------------------------ pages

    /// A page being filled: its frame (the body between header and footer), its columns and
    /// what each column holds so far.
    private static final class PageBuilder {
        final List<LayoutItem> items = new ArrayList<LayoutItem>();
        final List<LayoutItem> behind = new ArrayList<LayoutItem>();
        /// Footnotes numbered on this page so far, for notes that restart per page.
        int pageNotes;
        final PageSpec page;
        final int number;
        final float top;
        final float bottom;
        final List<Slice> head;
        final List<Slice> foot;
        PageSpec section;
        int column;
        float[] y;
        final List<List<Slice>> notes = new ArrayList<List<Slice>>();
        float[] notesHeight;
        boolean[] columnEmpty;
        boolean empty = true;
        float sectionTop;
        int sectionItems;
        final List<Slice> sectionSlices = new ArrayList<Slice>();
        boolean sectionHasNotes;
        /// Where the page starts, while pass one is recording.
        Restart restart;
        /// True when the page cannot be made again from its restart point alone.
        boolean pin;

        PageBuilder(DocumentLayout owner, PageSpec page, int number) {
            this.page = page;
            this.number = number;
            HeaderFooters hf = owner.headersFor(number);
            boolean first = number == owner.hfFirstNumber;
            boolean even = number % 2 == 0;
            head = owner.draft ? new ArrayList<Slice>() : owner.furniture(hf.headerFor(first, even), page);
            foot = owner.draft ? new ArrayList<Slice>() : owner.furniture(hf.footerFor(first, even), page);
            float edge = page.headerEdge();
            float t = page.top;
            if (!head.isEmpty()) {
                t = Math.max(t, edge + height(head) + 6);
            }
            float footEdge = page.footerEdge();
            float b = page.height - page.bottom;
            if (!foot.isEmpty()) {
                b = Math.min(b, page.height - footEdge - height(foot) - 6);
            }
            // a header or footer may not take more than half the page from the body
            float minBody = page.contentHeight() * 0.5f;
            if (b - t < minBody) {
                t = page.top;
                b = page.height - page.bottom;
            }
            top = t;
            bottom = b;
            startSection(page, 0);
        }

        void startSection(PageSpec s, float at) {
            section = s;
            column = 0;
            if (s.columns > 1) {
                pin = true;
            }
            y = new float[s.columns];
            notesHeight = new float[s.columns];
            columnEmpty = new boolean[s.columns];
            notes.clear();
            for (int c = 0; c < s.columns; c++) {
                y[c] = at;
                // only a column at the top of the frame must take what it is given
                columnEmpty[c] = at <= 0.01f;
                notes.add(new ArrayList<Slice>());
            }
            sectionTop = at;
            sectionItems = items.size();
            sectionSlices.clear();
            sectionHasNotes = false;
        }

        float columnX(int c) {
            // a right-to-left section fills its columns from the right edge
            int k = section.has(PageSpec.RTL) ? section.columns - 1 - c : c;
            return section.left + k * (section.columnWidth() + section.columnGap);
        }

        float frame() {
            return bottom - top;
        }

        float lowest() {
            float m = sectionTop;
            for (float v : y) {
                m = Math.max(m, v);
            }
            return m;
        }
    }

    private List<Slice> furniture(List<Block> blocks, PageSpec page) {
        if (blocks.isEmpty()) {
            return new ArrayList<Slice>();
        }
        PageSpec saved = cur;
        // the section's direction does not reach its header and footer: Word mirrors those
        // only by their own paragraphs' and tables' direction
        PageSpec one = page.withColumns(1, page.columnGap);
        cur = one.withTextFlags(one.textFlags & ~PageSpec.RTL);
        try {
            return blocks(blocks, page.contentWidth(), new ArrayList<Note>());
        } finally {
            cur = saved;
        }
    }

    /// The height a page gives a header or footer story: the sum of its laid out slices, as
    /// the page places its footer, spacing after the last paragraph included.
    float furnitureHeight(List<Block> blocks, PageSpec page) {
        return height(furniture(blocks, page));
    }

    private static float height(List<Slice> slices) {
        float h = 0;
        for (Slice s : slices) {
            h += s.height;
        }
        return h;
    }

    private static boolean sameSheet(PageSpec a, PageSpec b) {
        return Float.floatToIntBits(a.width) == Float.floatToIntBits(b.width)
                && Float.floatToIntBits(a.height) == Float.floatToIntBits(b.height)
                && Float.floatToIntBits(a.top) == Float.floatToIntBits(b.top)
                && Float.floatToIntBits(a.bottom) == Float.floatToIntBits(b.bottom)
                && Float.floatToIntBits(a.left) == Float.floatToIntBits(b.left)
                && Float.floatToIntBits(a.right) == Float.floatToIntBits(b.right);
    }

    /// The headers and footers of the pages being made, those waiting for the next page (a
    /// section's own set starts with the section's first new page) and the page number that is
    /// the first of the active set.
    private HeaderFooters hfActive;
    private HeaderFooters hfPending;
    private int hfFirstNumber = 1;

    /// The set a new page numbered `number` uses, switching to a pending section set.
    HeaderFooters headersFor(int number) {
        if (hfPending != null) {
            hfActive = hfPending;
            hfPending = null;
            hfFirstNumber = number;
        }
        return hfActive;
    }

    /// Breaks the slices a source makes into pages, one page per call.
    final class Paginator {
        final Source src;
        final boolean record;
        final List<Slice> buf = new ArrayList<Slice>();
        int i;
        PageBuilder page;
        int count;
        final List<Slice> headers = new ArrayList<Slice>();
        Table headersOf;
        /// The fields as this run left them, while another run uses them.
        final Saved state = new Saved();
        /// A page finished in the middle of a step, handed out at the start of the next.
        private List<LayoutItem> out;
        /// The restart point and paper of the page `nextPage` returned last.
        Restart finished;
        PageSpec finishedSpec;

        Paginator(Source src, boolean record) {
            this.src = src;
            this.record = record;
        }

        private boolean have(int n) {
            boolean more = true;
            while (buf.size() < n && more) {
                more = src.more(buf);
            }
            return buf.size() >= n;
        }

        /// Opens the next page, recording where it starts.
        void open(PageSpec ps, Slice s, int mode) {
            HeaderFooters a = hfActive;
            HeaderFooters pd = hfPending;
            int f = hfFirstNumber;
            page = new PageBuilder(DocumentLayout.this, ps, count + 1);
            if (!record) {
                return;
            }
            Restart r = s == null ? new Restart(null, 0, null, null)
                    : new Restart(s.gen, s.ordinal, s.splitMax, s.splitIdx);
            r.mode = mode;
            r.spec = ps;
            r.number = count + 1;
            r.hfActive = a;
            r.hfPending = pd;
            r.hfFirstNumber = f;
            if (s == null) {
                r.block = 0;
                // the first page is never remade from here: it holds its items
                r.pinned = true;
            } else {
                r.block = s.gen == null ? doc.blocks.size() : s.gen.block;
                r.pinned = s.gen == null
                        || mode == Restart.PLACE && (!headers.isEmpty() || !s.notes.isEmpty())
                        || mode == Restart.AFTER && !headers.isEmpty();
            }
            page.restart = r;
        }

        private void close() {
            List<LayoutItem> items = finish(page);
            count++;
            Restart r = page.restart;
            if (r != null && !r.pinned) {
                r.pinned = page.pin || floating(items);
            }
            finished = r;
            finishedSpec = page.page;
            out = items;
        }

        /// Places a slice on the page just opened for it, as a step does after the break.
        void placeOnly(Slice s) {
            place(page, s);
            if (s.header && s.table != null) {
                headers.add(s);
            }
        }

        /// The items of the next page, or null after the last.
        List<LayoutItem> nextPage() {
            while (true) {
                if (out != null) {
                    List<LayoutItem> r = out;
                    out = null;
                    return r;
                }
                if (page == null) {
                    return null;
                }
                if (i > 512) {
                    buf.subList(0, i).clear();
                    i = 0;
                }
                if (!have(i + 1)) {
                    close();
                    page = null;
                    continue;
                }
                step();
                i++;
            }
        }

        private void step() {
            Slice s = buf.get(i);
            if (s.section != null) {
                if (s.headers != null) {
                    hfPending = s.headers;
                }
                balance(page);
                PageSpec next = s.section;
                if (!page.empty && (s.sectionNewPage || !sameSheet(next, page.page))) {
                    close();
                    open(next, s, Restart.AFTER);
                } else if (page.empty && !sameSheet(next, page.page)) {
                    Restart was = page.restart;
                    open(next, was == null || was.mode == Restart.TOP ? null : s, Restart.AFTER);
                } else {
                    page.startSection(next, page.lowest());
                }
                return;
            }
            float colH = page.frame() - page.sectionTop;
            if (s.need() > page.frame() + 0.01f && s.height > 0) {
                float max = Math.max(10, page.frame());
                List<Slice> parts = split(s, max);
                for (int j = 0; j < parts.size(); j++) {
                    Slice part = parts.get(j);
                    part.gen = s.gen;
                    part.ordinal = s.ordinal;
                    part.splitMax = appendF(s.splitMax, max);
                    part.splitIdx = appendI(s.splitIdx, j);
                }
                buf.remove(i);
                buf.addAll(i, parts);
                s = buf.get(i);
            }
            if (s.table != headersOf) { //NOPMD CompareObjectsWithEquals - identity of the table being paged
                headers.clear();
                headersOf = s.table;
            }
            float noteW = page.section.columnWidth();
            List<Slice> noteParts = new ArrayList<Slice>();
            float noteH = noteParts(s, page.pageNotes, noteW, noteParts);
            float need = s.need();
            float chain = s.height;
            for (int k = i; have(k + 2) && buf.get(k).keepNext
                    && buf.get(k + 1).section == null; k++) {
                chain += buf.get(k + 1).need();
            }
            if (chain <= colH * 0.8f) {
                need = Math.max(need, chain);
            }
            int noteStart = page.pageNotes;
            int c = page.column;
            float separator = noteParts.isEmpty() || !page.notes.get(c).isEmpty() ? 0 : 10;
            float room = page.frame() - page.y[c] - page.notesHeight[c] - separator - noteH;
            if (s.breakBefore && !page.empty) {
                close();
                open(page.section, s, Restart.PLACE);
            } else if (s.columnBreak && !page.columnEmpty[c]) {
                if (c + 1 < page.section.columns) {
                    page.column = c + 1;
                } else {
                    close();
                    open(page.section, s, Restart.PLACE);
                }
            } else if (need > room + 0.01f && !page.columnEmpty[c]) {
                if (c + 1 < page.section.columns) {
                    page.column = c + 1;
                } else {
                    close();
                    open(page.section, s, Restart.PLACE);
                }
                if (s.table != null && !s.header && !headers.isEmpty()) {
                    for (Slice h : headers) {
                        place(page, h);
                    }
                }
            }
            if (pageNumbered(s) && page.pageNotes != noteStart) {
                // the slice moved to a new page: its notes start that page's count
                noteParts.clear();
                noteH = noteParts(s, page.pageNotes, noteW, noteParts);
            }
            page.pageNotes += pageNumberedCount(s);
            place(page, s);
            if (s.gen == null) {
                // endnotes: a run made again from a body page has not collected them
                page.pin = true;
            }
            if (s.header && s.table != null) {
                headers.add(s);
            }
            if (!noteParts.isEmpty()) {
                int col = page.column;
                if (page.notes.get(col).isEmpty()) {
                    page.notesHeight[col] += 10;
                }
                page.notes.get(col).addAll(noteParts);
                page.notesHeight[col] += noteH;
                page.sectionHasNotes = true;
                page.pin = true;
            }
        }
    }

    // a slice's note slices, footnotes restarting per page numbered from `first`; their height
    private float noteParts(Slice s, int first, float width, List<Slice> out) {
        float h = 0;
        int k = first;
        for (Note n : s.notes) {
            Note marked = n;
            NoteNumbering r = unmarked(n) ? pageNoteRules.get(n.id) : null;
            if (r != null) {
                String mark = r.mark(k++);
                marked = markedNote(n, mark);
                for (int i = 0; i < s.items.size(); i++) {
                    LayoutItem it = s.items.get(i);
                    if (it.field != null && it.field.equals(NOTE_REF + n.id)) {
                        s.items.set(i, it.withText(mark));
                    }
                }
            }
            for (Slice ns : noteSlices(marked, width)) {
                out.add(ns);
                h += ns.height;
            }
        }
        return h;
    }

    private static boolean unmarked(Note n) {
        return n.mark == null || n.mark.length() == 0;
    }

    private boolean pageNumbered(Slice s) {
        return pageNumberedCount(s) > 0;
    }

    private int pageNumberedCount(Slice s) {
        int n = 0;
        for (Note note : s.notes) {
            if (unmarked(note) && pageNoteRules.containsKey(note.id)) {
                n++;
            }
        }
        return n;
    }

    private static boolean floating(List<LayoutItem> items) {
        for (LayoutItem it : items) {
            if (it.picture != null && it.picture.isFloating()) {
                return true;
            }
        }
        return false;
    }

    private static float[] appendF(float[] a, float v) {
        int n = a == null ? 0 : a.length;
        float[] r = new float[n + 1];
        if (n > 0) {
            System.arraycopy(a, 0, r, 0, n);
        }
        r[n] = v;
        return r;
    }

    private static int[] appendI(int[] a, int v) {
        int n = a == null ? 0 : a.length;
        int[] r = new int[n + 1];
        if (n > 0) {
            System.arraycopy(a, 0, r, 0, n);
        }
        r[n] = v;
        return r;
    }

    /// Evens out the columns of the section that ends on this page, as a continuous section
    /// break does, so the text below starts under the shortest arrangement rather than under
    /// a full first column.
    private void balance(PageBuilder page) {
        int cols = page.section.columns;
        if (cols < 2 || page.sectionSlices.isEmpty() || page.sectionHasNotes) {
            return;
        }
        float total = 0;
        for (Slice s : page.sectionSlices) {
            total += s.height;
        }
        float target = total / cols;
        List<LayoutItem> placed = new ArrayList<LayoutItem>();
        float[] y = new float[cols];
        for (int c = 0; c < cols; c++) {
            y[c] = page.sectionTop;
        }
        int c = 0;
        boolean columnEmpty = true;
        for (Slice s : page.sectionSlices) {
            if (!columnEmpty && c < cols - 1 && y[c] - page.sectionTop + s.height > target + 0.5f) {
                c++;
                columnEmpty = true;
            }
            if (y[c] + s.need() > page.frame() + 0.01f) {
                return;
            }
            addItems(page, placed, s, page.columnX(c), page.top + y[c]);
            y[c] += s.height;
            columnEmpty = false;
        }
        while (page.items.size() > page.sectionItems) {
            page.items.remove(page.items.size() - 1);
        }
        page.items.addAll(placed);
        page.y = y;
        page.column = c;
    }

    private void place(PageBuilder page, Slice s) {
        int c = page.column;
        addItems(page, page.items, s, page.columnX(c), page.top + page.y[c]);
        page.y[c] += s.height;
        page.empty = false;
        page.columnEmpty[c] = false;
        page.sectionSlices.add(s);
    }

    private void addItems(PageBuilder page, List<LayoutItem> into, Slice s, float dx, float dy) {
        String number = page.page.formatNumber(page.number - 1 + page.page.numberStart);
        for (LayoutItem item : s.items) {
            LayoutItem moved = item.moved(dx, dy);
            if ("PAGE".equals(moved.field)) {
                moved = moved.withText(number);
            }
            if (moved.picture != null && Picture.BEHIND.equals(moved.picture.wrap)
                    && moved.kind == LayoutItem.PICTURE
                    && into == page.items) { //NOPMD CompareObjectsWithEquals - which list, not its contents
                page.behind.add(moved);
            } else {
                into.add(moved);
            }
        }
    }

    private void addFurniture(PageBuilder page, List<Slice> slices, float y) {
        String number = page.page.formatNumber(page.number - 1 + page.page.numberStart);
        for (Slice s : slices) {
            for (LayoutItem item : s.items) {
                LayoutItem moved = item.moved(page.page.left, y).detached();
                if ("PAGE".equals(moved.field)) {
                    moved = moved.withText(number);
                }
                page.items.add(moved);
            }
            y += s.height;
        }
    }

    /// The light gray color a watermark is drawn in.
    static final int WATERMARK_COLOR = 0xd0d0d0;

    /// The watermark of a page: its text along the diagonal, sized so it spans about four
    /// fifths of the diagonal, centred on the page.
    private LayoutItem watermark(PageSpec ps) {
        String text = doc.watermark;
        TextStyle st = TextStyle.DEFAULT.withFont("SansSerif").withBold(true)
                .withColor(WATERMARK_COLOR).withSize(72);
        float w = measurer.width(text, st);
        float diag = (float) Math.sqrt(ps.width * ps.width + ps.height * ps.height);
        float size = 72;
        if (w > 0) {
            size = Math.max(12, Math.min(200, 72 * diag * 0.8f / w));
        }
        st = st.withSize(size);
        float tw = measurer.width(text, st);
        float lh = size * 1.2f;
        // the item's box is the unrotated text centred on the page; painters turn it about
        // the page centre
        float x = (ps.width - tw) / 2;
        float y = (ps.height - lh) / 2;
        return new LayoutItem(LayoutItem.WATERMARK, x, y, tw, lh, y + size * 0.95f, text, st,
                null, 0, null, null, WATERMARK_COLOR, null);
    }

    // a page that asks for centred or bottom text moves its body down into the room it left
    // empty; footnotes stay on the bottom margin, so the room ends where they begin
    private void alignVertically(PageBuilder page) {
        int align = page.section == null ? PageSpec.VALIGN_TOP : page.section.verticalAlign;
        if (override != null || align == PageSpec.VALIGN_TOP || page.items.isEmpty()) {
            return;
        }
        float end = page.top;
        for (int i = 0; i < page.items.size(); i++) {
            LayoutItem it = page.items.get(i);
            end = Math.max(end, it.y + it.height);
        }
        float notes = 0;
        if (page.notesHeight != null) {
            for (int c = 0; c < page.notesHeight.length; c++) {
                notes = Math.max(notes, page.notesHeight[c]);
            }
        }
        float room = page.bottom - notes - end;
        if (room <= 0) {
            return;
        }
        float dy = align == PageSpec.VALIGN_CENTER ? room / 2 : room;
        for (int i = 0; i < page.items.size(); i++) {
            page.items.set(i, page.items.get(i).moved(0, dy));
        }
    }

    private List<LayoutItem> finish(PageBuilder page) {
        alignVertically(page);
        for (int c = 0; c < page.notes.size(); c++) {
            List<Slice> list = page.notes.get(c);
            if (list.isEmpty()) {
                continue;
            }
            float x = page.columnX(c);
            float y = page.bottom - page.notesHeight[c];
            NoteNumbering fr = page.section.footnoteNumbering();
            if (fr != null && fr.position == NoteNumbering.POSITION_BENEATH_TEXT) {
                // right under the column's last line instead of on the bottom margin
                y = Math.min(y, page.top + page.y[c]);
            }
            page.items.add(LayoutItem.line(x, y + 4, page.section.columnWidth() / 3, 0, BORDER));
            y += 10;
            String number = page.page.formatNumber(page.number - 1 + page.page.numberStart);
            for (Slice ns : list) {
                for (LayoutItem item : ns.items) {
                    LayoutItem moved = item.moved(x, y);
                    if ("PAGE".equals(moved.field)) {
                        moved = moved.withText(number);
                    }
                    page.items.add(moved);
                }
                y += ns.height;
            }
        }
        // a reflowed screen has no printed page to head or foot
        if (override == null && !page.head.isEmpty()) {
            addFurniture(page, page.head, page.page.headerEdge());
        }
        if (override == null && !page.foot.isEmpty()) {
            addFurniture(page, page.foot, page.page.height - page.page.footerEdge()
                    - height(page.foot));
        }
        List<LayoutItem> all = new ArrayList<LayoutItem>();
        PageSpec ps = page.page;
        if (override == null && ps.pageColor >= 0) {
            all.add(LayoutItem.fill(0, 0, ps.width, ps.height, ps.pageColor));
        }
        if (override == null && doc.watermark.length() > 0) {
            all.add(watermark(ps));
        }
        if (override == null && ps.borderWidth > 0) {
            // halfway into each margin, as Word measures a border from the page edge
            float bw = ps.borderWidth;
            float x0 = ps.left * 0.5f;
            float y0 = ps.top * 0.5f;
            float x1 = ps.width - ps.right * 0.5f;
            float y1 = ps.height - ps.bottom * 0.5f;
            all.add(LayoutItem.fill(x0, y0, x1 - x0, bw, ps.borderColor));
            all.add(LayoutItem.fill(x0, y1 - bw, x1 - x0, bw, ps.borderColor));
            all.add(LayoutItem.fill(x0, y0, bw, y1 - y0, ps.borderColor));
            all.add(LayoutItem.fill(x1 - bw, y0, bw, y1 - y0, ps.borderColor));
        }
        all.addAll(page.behind);
        all.addAll(page.items);
        if (override == null && ps.lineNumbers > 0) {
            lineNumbers(ps, page.items, all);
        }
        return all;
    }

    /// Numbers the body's lines in the left margin of each column, restarting on every page.
    /// Furniture is detached from its paragraphs, so only body text has lines to count.
    private void lineNumbers(PageSpec ps, List<LayoutItem> items, List<LayoutItem> out) {
        float pitch = ps.columnWidth() + ps.columnGap;
        List<float[]> lines = new ArrayList<float[]>();
        for (LayoutItem it : items) {
            if (it.kind != LayoutItem.TEXT || it.paragraphId == null) {
                continue;
            }
            int c = pitch <= 0 ? 0 : (int) Math.floor((it.x - ps.left + 0.01f) / pitch);
            c = Math.max(0, Math.min(ps.columns - 1, c));
            boolean seen = false;
            for (float[] l : lines) {
                if ((int) l[0] == c && Math.abs(l[1] - it.baseline) < 0.5f) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                lines.add(new float[] {c, it.baseline, it.y, it.height});
            }
        }
        // in reading order: column by column, top to bottom
        for (int i = 1; i < lines.size(); i++) {
            float[] v = lines.get(i);
            int j = i - 1;
            while (j >= 0 && (lines.get(j)[0] > v[0]
                    || (lines.get(j)[0] == v[0] && lines.get(j)[1] > v[1]))) {
                lines.set(j + 1, lines.get(j));
                j--;
            }
            lines.set(j + 1, v);
        }
        TextStyle st = TextStyle.DEFAULT.withSize(8).withColor(0x7f7f7f).withBold(false)
                .withItalic(false);
        for (int i = 0; i < lines.size(); i++) {
            int n = i + 1;
            if (n % ps.lineNumbers != 0) {
                continue;
            }
            float[] l = lines.get(i);
            String text = String.valueOf(n);
            float w = measurer.width(text, st);
            float x = ps.left + l[0] * pitch - 9 - w;
            out.add(new LayoutItem(LayoutItem.TEXT, Math.max(0, x), l[2], w, l[3], l[1], text, st,
                    null, 0, null, null, 0, null));
        }
    }

    // ------------------------------------------------------------------ hit testing

    /// The caret position nearest a point on a page.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page index
    ///
    /// - `x`: from the page's left edge, in points
    ///
    /// - `y`: from the page's top edge, in points
    ///
    /// #### Returns
    ///
    /// the position, or null when the page holds no text
    public TextPosition positionAt(int page, float x, float y) {
        if (page < 0 || page >= pages.size()) {
            return null;
        }
        LayoutItem bestLine = null;
        float bestDy = Float.MAX_VALUE;
        float bestLineDx = Float.MAX_VALUE;
        for (LayoutItem it : pages.get(page).getItems()) {
            if (it.paragraphId == null || it.kind == LayoutItem.FILL
                    || it.kind == LayoutItem.LINE) {
                continue;
            }
            float dy = y < it.y ? it.y - y : y > it.y + it.height ? y - it.y - it.height : 0;
            // the nearest line wins; with columns or text beside a float several lines share a
            // height, and then the horizontally nearest of them
            float dx = x < it.x ? it.x - x : x > it.x + it.width ? x - it.x - it.width : 0;
            if (dy < bestDy - 0.01f || Math.abs(dy - bestDy) <= 0.01f && dx < bestLineDx) {
                bestDy = dy;
                bestLineDx = dx;
                bestLine = it;
            }
        }
        if (bestLine == null) {
            return null;
        }
        if (bestLine.turn != 0) {
            return turnedPositionAt(page, bestLine, x, y);
        }
        LayoutItem best = null;
        float bestDx = Float.MAX_VALUE;
        for (LayoutItem it : pages.get(page).getItems()) {
            if (it.paragraphId == null || it.kind == LayoutItem.FILL
                    || it.kind == LayoutItem.LINE || Math.abs(it.y - bestLine.y) > 0.01f
                    || Math.abs(it.height - bestLine.height) > 0.01f) {
                continue;
            }
            float dx = x < it.x ? it.x - x : x > it.x + it.width ? x - it.x - it.width : 0;
            if (dx < bestDx || dx == bestDx && best != null && it.x > best.x && dx == 0) {
                bestDx = dx;
                best = it;
            }
        }
        if (best == null) {
            best = bestLine;
        }
        if (best.kind != LayoutItem.TEXT || best.text == null || best.text.length() == 0) {
            return new TextPosition(best.paragraphId, best.start
                    + (best.kind != LayoutItem.TEXT && x > best.x + best.width / 2 ? 1 : 0));
        }
        if (best.field != null) {
            return new TextPosition(best.paragraphId, best.start
                    + (x > best.x + best.width / 2 ? 1 : 0));
        }
        String t = best.text;
        if (isRtlWord(best)) {
            // a right-to-left word: its caret places run leftwards from its right end
            float prevX = along(best, 0);
            for (int i = 1; i <= t.length(); i++) {
                float cx = along(best, i);
                if (x > (prevX + cx) / 2) {
                    return new TextPosition(best.paragraphId, best.start + i - 1);
                }
                prevX = cx;
            }
            return new TextPosition(best.paragraphId, best.start + t.length());
        }
        float prev = 0;
        for (int i = 1; i <= t.length(); i++) {
            float w = measurer.width(t.substring(0, i), best.style);
            if (best.x + (prev + w) / 2 > x) {
                return new TextPosition(best.paragraphId, best.start + i - 1);
            }
            prev = w;
        }
        return new TextPosition(best.paragraphId, best.start + t.length());
    }

    /// Hit testing within turned text: a turned line is a column of items sharing an x and a
    /// width, read down it or up it, so the point is measured along the line instead of across.
    private TextPosition turnedPositionAt(int page, LayoutItem line, float x, float y) {
        LayoutItem best = null;
        float bestDy = Float.MAX_VALUE;
        for (LayoutItem it : pages.get(page).getItems()) {
            if (it.paragraphId == null || it.turn != line.turn || Math.abs(it.x - line.x) > 0.01f
                    || Math.abs(it.width - line.width) > 0.01f) {
                continue;
            }
            float dy = y < it.y ? it.y - y : y > it.y + it.height ? y - it.y - it.height : 0;
            if (dy < bestDy) {
                bestDy = dy;
                best = it;
            }
        }
        if (best == null) {
            best = line;
        }
        // the extent along the line is the turned box's height
        float along = best.along(x, y);
        if (best.kind != LayoutItem.TEXT || best.field != null || best.text == null
                || best.text.length() == 0) {
            return new TextPosition(best.paragraphId, best.start
                    + (best.kind == LayoutItem.TEXT && best.field == null || along <= best.height / 2 ? 0 : 1));
        }
        String t = best.text;
        float prev = 0;
        for (int i = 1; i <= t.length(); i++) {
            float w = measurer.width(t.substring(0, i), best.style);
            if ((prev + w) / 2 > along) {
                return new TextPosition(best.paragraphId, best.start + i - 1);
            }
            prev = w;
        }
        return new TextPosition(best.paragraphId, best.start + t.length());
    }

    /// Where the caret for a position is drawn.
    ///
    /// #### Parameters
    ///
    /// - `position`: the position
    ///
    /// #### Returns
    ///
    /// `{page, x, top, height, width}` in points, or null when the paragraph is not laid out.
    /// The width is 0 for the usual upright bar; in turned text the caret lies across the
    /// turned line, so its height is 0 and its width is the line's thickness.
    public float[] caretRect(TextPosition position) {
        // only the pages the paragraph's block can reach: a far page would be laid out again
        int from = 0;
        int to = pages.size() - 1;
        int b = topBlockOf(position.paragraphId);
        if (b < 0) {
            // a header, footer or note paragraph: the pages holding items (the first page
            // and every note page among them) answer without laying any page out again
            float[] held = caretRect(position, true);
            if (held != null) {
                return held;
            }
        }
        if (b >= 0) {
            while (from + 1 < pages.size() && pages.get(from + 1).block() < b) {
                from++;
            }
            while (to > from && pages.get(to).block() > b) {
                to--;
            }
        }
        return caretRect(position, from, to, false);
    }

    private float[] caretRect(TextPosition position, boolean heldOnly) {
        return caretRect(position, 0, pages.size() - 1, heldOnly);
    }

    private float[] caretRect(TextPosition position, int from, int to, boolean heldOnly) {
        float[] fallback = null;
        float[] floating = null;
        for (int p = from; p <= to; p++) {
            List<LayoutItem> list = heldOnly ? pages.get(p).held() : pages.get(p).getItems();
            if (list == null) {
                continue;
            }
            for (LayoutItem it : list) {
                if (!position.paragraphId.equals(it.paragraphId)) {
                    continue;
                }
                if (it.picture != null && it.picture.isFloating()) {
                    // a floating drawing sits wherever its anchor put it, not on the
                    // paragraph's line: the caret beside it stood at the drawing's left
                    // edge, far from the line it types into (the start of a centred or
                    // right-to-left line). It is the caret's place only when the
                    // paragraph has no line item at all.
                    if (floating == null && position.offset >= it.start
                            && position.offset <= it.start + 1) {
                        floating = caretAt(p, position.offset > it.start ? it.width : 0, it);
                    }
                    continue;
                }
                int len = it.kind == LayoutItem.TEXT ? it.field != null ? 1
                        : it.text.length() : 1;
                if (position.offset >= it.start && position.offset < it.start + len) {
                    float dx = it.kind == LayoutItem.TEXT && it.field == null
                            ? along(it, position.offset - it.start) - it.x : 0;
                    return caretAt(p, dx, it);
                }
                if (position.offset == it.start + len) {
                    float end = it.turn != 0 ? it.height : it.width;
                    if (it.kind == LayoutItem.TEXT && it.field == null && isRtlWord(it)) {
                        end = along(it, len) - it.x;
                    } else if (it.kind == LayoutItem.TEXT && it.text.endsWith(" ")) {
                        end = measurer.width(it.text, it.style);
                    }
                    fallback = caretAt(p, end, it);
                } else if (fallback == null && position.offset <= it.start) {
                    fallback = caretAt(p, 0, it);
                }
            }
        }
        return fallback != null ? fallback : floating;
    }

    /// The index of the top level block holding a paragraph, itself or in a table, or -1 when
    /// it is in none (a header, a footer or a note).
    private int topBlockOf(String id) {
        List<Block> list = doc.blocks;
        for (int b = 0; b < list.size(); b++) {
            if (holds(list.get(b), id)) {
                return b;
            }
        }
        return -1;
    }

    private static boolean holds(Block x, String id) {
        if (x instanceof Paragraph) {
            return id.equals(((Paragraph) x).id);
        }
        if (x instanceof Table) {
            Table t = (Table) x;
            for (int r = 0; r < t.rows(); r++) {
                for (int c = 0; c < t.columns(); c++) {
                    for (Block in : t.cell(r, c)) {
                        if (holds(in, id)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /// True when a page may hold a floating picture; a page that does keeps its items.
    boolean mayHoldFloat(int page) {
        return pages.get(page).restart() == null;
    }

    /// The items a page holds now, or null when it has dropped them.
    List<LayoutItem> heldItems(int page) {
        return pages.get(page).held();
    }

    // whether a text item is a right-to-left word: the platform draws its letters from the
    // right, so the caret after its first letter stands at its right end, not its left
    private static boolean isRtlWord(LayoutItem it) {
        return it.kind == LayoutItem.TEXT && it.turn == 0 && it.text != null
                && LayoutPainter.startsRtl(it.text);
    }

    // the x of the caret after the first k characters of a text item. A right-to-left word
    // is measured from the right end of its letters, leftwards, its trailing spaces after
    // them on the left; anything else from its left edge. Measured from the left, the caret
    // and every click in a Hebrew word stood at the mirror image of its place.
    private float along(LayoutItem it, int k) {
        String t = it.text;
        int n = Math.max(0, Math.min(t.length(), k));
        if (!isRtlWord(it)) {
            return it.x + measurer.width(t.substring(0, n), it.style);
        }
        float glyphs = measurer.width(LayoutPainter.rtrim(t), it.style);
        return it.x + glyphs - measurer.width(t.substring(0, n), it.style);
    }

    /// The caret beside `it`: as tall as the item for text, one line of text standing
    /// on the bottom of anything else. A caret as tall as an embedded drawing read as
    /// a bar the height of the page blinking beside it.
    private float[] caretAt(int page, float along, LayoutItem it) {
        if (it.turn == 90) {
            return new float[] {page, it.x, it.y + along, 0, it.width};
        }
        if (it.turn == 270) {
            return new float[] {page, it.x, it.y + it.height - along, 0, it.width};
        }
        float x = it.x + along;
        if (it.kind == LayoutItem.TEXT) {
            return new float[] {page, x, it.y, it.height, 0};
        }
        TextStyle st = it.style != null ? it.style : TextStyle.DEFAULT;
        float h = Math.min(it.height, measurer.ascent(st) + measurer.descent(st));
        return new float[] {page, x, it.y + it.height - h, h, 0};
    }
}
