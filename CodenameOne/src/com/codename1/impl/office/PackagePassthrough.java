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
package com.codename1.impl.office;

import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.impl.xml.XmlScanner;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// Carries what a writer does not know about from the file that was opened into the file that
/// is saved over it, and names what still cannot be carried.
///
/// The office writers serialize only the model, so a part the reader never parsed -- custom XML
/// data, a VBA project, embedded fonts, a glossary, custom properties, an ODF macro library --
/// would be destroyed by saving an opened file back. [#carry(byte[], byte[])] copies such parts
/// verbatim from the source package, with their own relationships and content types, when they
/// hang only off the package root or the main part, so nothing the writer regenerates refers to
/// them. Parts that something regenerated points at (a pivot table, a sheet's table, a
/// signature) cannot be carried safely and are named by [#losses(byte[], byte[])], as are the
/// element kinds of the source that the saved file no longer contains.
public final class PackagePassthrough {
    private static final String CT = "[Content_Types].xml";
    private static final String ROOT_RELS = "_rels/.rels";
    private static final String MANIFEST = "META-INF/manifest.xml";
    private static final String RELS_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String RELS_END = "</Relationships>";

    /// The relationship types (last path segment) whose target hangs off the root or main part
    /// alone and so survives being copied as it was.
    private static final String[] CARRY = {"customXml", "vbaProject", "people", "fontTable",
        "glossaryDocument", "webSettings", "extended-properties", "custom-properties", "thumbnail",
        "extensibility", "keyMapCustomizations", "attachedToolbars", "presProps", "viewProps",
        "tableStyles", "commentAuthors", "customData", "core-properties", "theme",
        // Word's own editor data (intelligence2.xml): document-level state, named by nothing
        "intelligence",
        // the sensitivity labels Office applied (docMetadata/LabelInfo.xml), which a save
        // keeps: a label names the file, not anything in it
        "classificationlabels"};

    /// Relationship kinds of a presentation the writer never makes, carried as they are:
    /// PowerPoint's revision record, which co-authoring reads to merge saves, and the change
    /// history it keeps beside it (saves already made, true whatever comes next).
    /// The text defaults PowerPoint 97 kept (legacyDocTextInfo) ride along too: a deck-wide
    /// record the model never writes, which an older reader still takes its text styles from.
    private static final String[] PRESENTATION_CARRY = {"revisionInfo", "changesInfo", "authors",
        "legacyDocTextInfo"};

    /// Part types (the end of the content type) whose absence loses nothing: caches
    /// the next application to save recomputes (the calculation chain), a copy of the styles
    /// part kept for Word 2010 alone, and printer driver state recorded per machine.
    private static final String[] DERIVED = {"calcChain+xml", "stylesWithEffects+xml",
        "printerSettings"};

    /// Elements that carry content a person would miss, by local name, with what to call them.
    /// Only these are named: a writer spells much of what it keeps differently (a bold run
    /// becomes a style, an extension becomes a model field), so a plain difference of element
    /// names would name a loss for every file and ask before every first save.
    private static final String[][] WATCH = {{"sdt", "content controls"},
        {"customXml", "custom XML markup"}, {"smartTag", "smart tags"},
        {"altChunk", "embedded documents"}, {"object", "embedded objects"},
        {"oleObj", "embedded objects"}, {"oleObject", "embedded objects"},
        {"control", "form controls"}, {"form", "form controls"}, {"permStart", "editing permissions"},
        {"subDoc", "subdocuments"}, {"oMath", "equations"}, {"sparklineGroup", "sparklines"},
        {"slicerList", "slicers"}, {"scenarios", "scenarios"}, {"customSheetView", "custom views"},
        {"dataConsolidate", "data consolidation"}, {"conditionalFormatting", "conditional formatting"},
        {"dataValidation", "data validation"}, {"custDataLst", "custom data"},
        {"data-pilot-table", "pivot tables"}, {"database-range", "database ranges"},
        {"event-listeners", "macro bindings"}, {"tracked-changes", "tracked changes"},
        {"annotation", "comments"}, {"table-of-content", "tables of contents"},
        {"ruby", "ruby text"}, {"protectedRange", "protected ranges"}};

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String W14 = "http://schemas.microsoft.com/office/word/2010/wordml";
    private static final String W15 = "http://schemas.microsoft.com/office/word/2012/wordml";
    private static final String M = "http://schemas.openxmlformats.org/officeDocument/2006/math";
    private static final String X = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String XR = "http://schemas.microsoft.com/office/spreadsheetml/2014/revision";
    private static final String X15AC = "http://schemas.microsoft.com/office/spreadsheetml/2010/11/ac";
    private static final String XCALC = "http://schemas.microsoft.com/office/spreadsheetml/2018/calcfeatures";
    private static final String P = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String P14 = "http://schemas.microsoft.com/office/powerpoint/2010/main";
    private static final String P15 = "http://schemas.microsoft.com/office/powerpoint/2012/main";
    private static final String A14 = "http://schemas.microsoft.com/office/drawing/2010/main";
    private static final String A16 = "http://schemas.microsoft.com/office/drawing/2014/main";
    private static final String VML_O = "urn:schemas-microsoft-com:office:office";
    private static final String EP = "http://schemas.openxmlformats.org/officeDocument/2006/extended-properties";
    private static final String VT = "http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes";
    private static final String CP = "http://schemas.openxmlformats.org/package/2006/metadata/core-properties";
    private static final String DCTERMS = "http://purl.org/dc/terms/";
    private static final String META = "urn:oasis:names:tc:opendocument:xmlns:meta:1.0";
    private static final String CONFIG = "urn:oasis:names:tc:opendocument:xmlns:config:1.0";
    private static final String OFFICE = "urn:oasis:names:tc:opendocument:xmlns:office:1.0";
    private static final String STYLE = "urn:oasis:names:tc:opendocument:xmlns:style:1.0";

    /// How many unnamed element kinds one label lists before it stops.
    private static final int MAX_NAMED = 6;

    /// Source elements whose absence from the written file is a re-encoding, not a loss, as
    /// `{namespace, local name}` (an empty namespace matches any, `*` any name). Every element of
    /// the source that is neither here nor in [#WATCH] and is missing after a save is named, so
    /// nothing is lost unnamed; this list keeps real files from asking for nothing. It was
    /// derived by saving every OOXML and ODF file of a real-world corpus (LibreOffice, Apache POI,
    /// ODF Toolkit and msoffcrypto-tool test documents) and reading each element the save dropped.
    private static final String[][] EQUIVALENT = {
        // revision and proofing bookkeeping Word rewrites on every save: editing session ids,
        // spelling state, where the last layout broke a page, document ids
        {W, "rsid"}, {W, "rsids"}, {W, "rsidRoot"}, {W, "proofErr"}, {W, "proofState"},
        {W, "lastRenderedPageBreak"}, {W, "noProof"},
        // a run's carriage return is read as a line break and written as w:br, which Word
        // lays out the same way
        {W, "cr"}, {W14, "docId"}, {W15, "docId"},
        // Word 2003's horizontal cell merge is read as a merge and written as w:gridSpan
        {W, "hMerge"},
        {W15, "chartTrackingRefBased"}, {P14, "creationId"}, {P14, "modId"}, {A16, "creationId"},
        {P15, "chartTrackingRefBased"}, {XR, "revisionPtr"}, {X15AC, "absPath"},
        // the style gallery's presentation of styles, not their formatting
        {W, "latentStyles"}, {W, "lsdException"}, {W, "semiHidden"}, {W, "unhideWhenUsed"},
        {W, "uiPriority"}, {W, "stylePaneFormatFilter"},
        // settings that only steer the editor: zoom, the theme's spelling languages, the
        // separators the UI shows, the drawing grid, VML shape id bookkeeping
        {W, "zoom"}, {W, "themeFontLang"}, {W, "decimalSymbol"}, {W, "listSeparator"},
        {W, "shapeDefaults"}, {W, "hdrShapeDefaults"}, {W, "clrSchemeMapping"},
        {W, "doNotIncludeSubdocsInStats"}, {W, "displayHorizontalDrawingGridEvery"},
        {W, "displayVerticalDrawingGridEvery"}, {W, "drawingGridHorizontalSpacing"},
        {W, "drawingGridVerticalSpacing"}, {W, "removePersonalInformation"}, {W, "removeDateAndTime"},
        {VML_O, "shapedefaults"}, {VML_O, "shapelayout"}, {VML_O, "idmap"},
        // the default equation settings of the settings part (equations themselves are oMath)
        {M, "mathPr"}, {M, "mathFont"}, {M, "brkBin"}, {M, "brkBinSub"}, {M, "smallFrac"},
        {M, "dispDef"}, {M, "lMargin"}, {M, "rMargin"}, {M, "defJc"}, {M, "wrapIndent"},
        {M, "intLim"}, {M, "naryLim"},
        // application statistics and save stamps, recomputed by whoever saves next
        {EP, "*"}, {VT, "*"}, {CP, "revision"}, {CP, "lastModifiedBy"}, {CP, "lastPrinted"},
        {DCTERMS, "modified"}, {META, "editing-cycles"}, {META, "editing-duration"},
        {META, "document-statistic"}, {META, "generator"},
        // spreadsheet caches and view state: the calculation chain, the version of the
        // application, the selected cell, the calculation features it used
        {X, "calcChain"}, {X, "fileVersion"}, {X, "selection"}, {X, "calcPr"}, {X, "dimension"},
        // extension wrappers: what an extension holds is named by its own elements
        {"", "extLst"}, {"", "ext"},
        // the Windows character set of a font, which the font's name already settles
        {X, "charset"},
        {XCALC, "calcFeatures"}, {XCALC, "feature"},
        // presentation view state (viewProps.xml is regenerated) and image editing caches
        {P, "slideViewPr"}, {P, "cSldViewPr"}, {P, "cViewPr"}, {P, "normalViewPr"},
        {P, "restoredLeft"}, {P, "restoredTop"}, {P, "notesTextViewPr"}, {P, "gridSpacing"},
        {P, "guideLst"}, {P, "origin"}, {P, "scale"}, {P14, "discardImageEditData"},
        {P14, "defaultImageDpi"}, {A14, "useLocalDpi"},
        // ODF settings.xml and font declarations, which the writer emits for the fonts it uses
        {CONFIG, "*"}, {OFFICE, "font-face-decls"}, {STYLE, "font-face"}, {OFFICE, "scripts"},
        // a lone space a producer spelled as text:s; the writer spells every run of spaces it
        // needs to keep that way, so one missing from the output was written as a plain space
        {"urn:oasis:names:tc:opendocument:xmlns:text:1.0", "s"},
        // where the producer's last layout broke a page, as w:lastRenderedPageBreak
        {"urn:oasis:names:tc:opendocument:xmlns:text:1.0", "soft-page-break"},
        // an attribute-less grouping of a table's body rows; the rows inside it are read as
        // the table's rows and written straight under table:table, which lays out the same
        {"urn:oasis:names:tc:opendocument:xmlns:table:1.0", "table-rows"},
    };

    private PackagePassthrough() {
    }

    /// Returns `written` with the parts of `source` it does not know about carried into it.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: the same document as a writer serialized it
    ///
    /// #### Returns
    ///
    /// the package to save; `written` itself when the two are not the same kind of package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static byte[] carry(byte[] source, byte[] written) throws IOException {
        return carry(source, written, new HashSet<String>());
    }

    /// Returns `written` with the parts of `source` it does not know about carried into it,
    /// including the parts that stay right only while the sheets they stand on are unedited:
    /// the pivot tables of a workbook, with their caches.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: the same document as a writer serialized it
    ///
    /// - `uneditedSheets`: the names of the sheets the writer saved exactly as they were read
    ///   (`Sheet.isUneditedSinceRead`); any other sheet counts as edited
    ///
    /// #### Returns
    ///
    /// the package to save; `written` itself when the two are not the same kind of package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static byte[] carry(byte[] source, byte[] written, Set<String> uneditedSheets) throws IOException {
        return carry(source, written, uneditedSheets, null);
    }

    /// Returns `written` with the parts of `source` it does not know about carried into it,
    /// pairing each written slide with the source slide it was read from, so the graphic
    /// frames the presentation model does not read (SmartArt, embedded objects) stay with
    /// their slide when slides are reordered, added or deleted.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: the same document as a writer serialized it
    ///
    /// - `uneditedSheets`: the names of the sheets the writer saved exactly as they were read
    ///
    /// - `slideSources`: for each written slide in deck order, the source part it was read
    ///   from (`Slide.getSource()`), null for a slide made since; or null when the caller
    ///   cannot say, which pairs slides by place and only while the count is unchanged
    ///
    /// #### Returns
    ///
    /// the package to save; `written` itself when the two are not the same kind of package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static byte[] carry(byte[] source, byte[] written, Set<String> uneditedSheets,
            List<String> slideSources) throws IOException {
        return carry(source, written, uneditedSheets, slideSources, null);
    }

    /// [#carry(byte[], byte[], Set, List)], putting back verbatim the source page of each
    /// written slide of an OpenDocument presentation that is unedited since it was read, with
    /// its automatic styles: custom shape geometry, forms, animation and everything else on
    /// it the presentation model does not hold.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: the same document as a writer serialized it
    ///
    /// - `uneditedSheets`: the names of the sheets the writer saved exactly as they were read
    ///
    /// - `slideSources`: for each written slide in deck order, `Slide.getSource()`, or null
    ///
    /// - `uneditedSlides`: the places in `slideSources` of the slides for which
    ///   `Slide.isUneditedSinceRead` holds, or null for none
    ///
    /// #### Returns
    ///
    /// the package to save; `written` itself when the two are not the same kind of package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static byte[] carry(byte[] source, byte[] written, Set<String> uneditedSheets,
            List<String> slideSources, Set<Integer> uneditedSlides) throws IOException {
        if (!zipped(source) || !zipped(written)) {
            return written;
        }
        Map<String, byte[]> src = parts(source);
        Map<String, byte[]> out = parts(written);
        if (src.containsKey(CT) && out.containsKey(CT)) {
            return withoutSourceMarks(pptxSourceElements(src, pptxSlideComments(src,
                    pptxEmptyNotes(src, pptxSourceNotes(src, pptxUneditedSlides(src,
                    ooxml(src, out, uneditedSheets, slideSources), slideSources, uneditedSlides),
                    slideSources), slideSources), slideSources), slideSources));
        }
        if (src.containsKey(MANIFEST) && out.containsKey(MANIFEST)) {
            return odf(src, out, uneditedSheets, slideSources, uneditedSlides);
        }
        return written;
    }

    /// Names, for a person, what saving `written` over `source` loses.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: what [#carry(byte[], byte[])] returned for it
    ///
    /// #### Returns
    ///
    /// short labels, empty when nothing is lost
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static List<String> losses(byte[] source, byte[] written) throws IOException {
        List<String> lost = new ArrayList<String>();
        if (!zipped(source) || !zipped(written)) {
            return lost;
        }
        Map<String, byte[]> src = parts(source);
        Map<String, byte[]> out = parts(written);
        Set<String> labels = new LinkedHashSet<String>();
        if (src.containsKey(CT) && out.containsKey(CT)) {
            ooxmlLosses(src, out, labels);
        } else if (src.containsKey(MANIFEST) && out.containsKey(MANIFEST)) {
            odfLosses(src, out, labels);
        }
        lost.addAll(labels);
        return lost;
    }

    // ------------------------------------------------------------------ OOXML

    /// Carries the pivot tables of the source, with their caches, onto the sheets of the same
    /// name, when neither the sheet a pivot table stands on nor the sheet its cache reads was
    /// edited, as the writer reported it. A pivot table on
    /// or over an edited sheet stays out, and the loss check names it.
    private static void pivots(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, String srcMain, String outMain,
            Map<String, byte[]> result, Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (srcMain == null || outMain == null) {
            return;
        }
        Map<String, String> outSheets = sheets(out, outMain);
        Set<String> edited = new HashSet<String>();
        for (String name : sheets(src, srcMain).keySet()) {
            if (outSheets.get(name) == null || !unedited.contains(name)) {
                edited.add(name);
            }
        }
        // the caches the workbook lists, by relationship id
        Map<String, String> cacheOf = new HashMap<String, String>();
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            String t = r.get("Type");
            if (t != null && t.endsWith("/pivotCacheDefinition") && r.get("Target") != null) {
                cacheOf.put(r.get("Id"), ZipParts.resolve(srcMain, r.get("Target")));
            }
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        StringBuilder caches = new StringBuilder();
        StringBuilder bookRels = new StringBuilder();
        int n = 1;
        for (Map<String, String> c : tags(src.get(srcMain), "pivotCache")) {
            String path = cacheOf.get(c.get("id"));
            if (path == null || !src.containsKey(path) || c.get("cacheId") == null) {
                continue;
            }
            List<Map<String, String>> ws = tags(src.get(path), "worksheetSource");
            String from = ws.isEmpty() ? null : ws.get(0).get("sheet");
            if (from == null ? !edited.isEmpty() : edited.contains(unescape(from))) {
                continue;
            }
            // every pivot table on this cache must stand on an unedited sheet
            List<String[]> tables = new ArrayList<String[]>();
            boolean ok = true;
            for (Map.Entry<String, String> sh : sheets(src, srcMain).entrySet()) {
                for (Map<String, String> r : tags(src.get(relsOf(sh.getValue())), "Relationship")) {
                    String t = r.get("Type");
                    if (t == null || !t.endsWith("/pivotTable") || r.get("Target") == null) {
                        continue;
                    }
                    String table = ZipParts.resolve(sh.getValue(), r.get("Target"));
                    if (!path.equals(related(src, table, "/pivotCacheDefinition"))) {
                        continue;
                    }
                    if (edited.contains(sh.getKey()) || outSheets.get(sh.getKey()) == null) {
                        ok = false;
                    }
                    tables.add(new String[] {outSheets.get(sh.getKey()), table});
                }
            }
            if (!ok) {
                continue;
            }
            String placed = moved.get(path);
            if (placed == null) {
                placed = carryPart(src, out, path, carried, moved);
            }
            String rid = "rIdCn1Pc" + n++;
            caches.append("<pivotCache cacheId=\"").append(attr(c.get("cacheId")))
                    .append("\" r:id=\"").append(rid).append("\"/>");
            bookRels.append("<Relationship Id=\"").append(rid).append("\" Type=\"")
                    .append("http://schemas.openxmlformats.org/officeDocument/2006/relationships/pivotCacheDefinition")
                    .append("\" Target=\"/").append(attr(placed)).append("\"/>");
            for (String[] t : tables) {
                String to = moved.get(t[1]);
                if (to == null) {
                    to = carryPart(src, out, t[1], carried, moved);
                }
                String rels = relsOf(t[0]);
                byte[] cur = result.get(rels);
                result.put(rels, insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur,
                        RELS_END, "<Relationship Id=\"rIdCn1Pt" + n++ + "\" Type=\""
                        + "http://schemas.openxmlformats.org/officeDocument/2006/relationships/pivotTable"
                        + "\" Target=\"/" + attr(to) + "\"/>"));
            }
        }
        if (caches.length() == 0) {
            return;
        }
        String book = str(result.get(outMain));
        String[] after = {"<smartTagPr", "<smartTagTypes", "<webPublishing", "<fileRecoveryPr",
            "<webPublishObjects", "<extLst", "</workbook>"};
        for (String a : after) {
            int at = book.indexOf(a);
            if (at >= 0) {
                book = book.substring(0, at) + "<pivotCaches>" + caches + "</pivotCaches>"
                        + book.substring(at);
                break;
            }
        }
        result.put(outMain, utf8(book));
        String rels = relsOf(outMain);
        result.put(rels, insertBefore(result.get(rels), RELS_END, bookRels));
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    private static byte[] ooxml(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, List<String> slideSources) throws IOException {
        String srcMain = mainPart(src);
        String outMain = mainPart(out);
        List<String[]> keptFrameIds = new ArrayList<String[]>();
        List<String[]> dataParts = new ArrayList<String[]>();
        out = keptFrames(src, out, srcMain, outMain, slideSources, keptFrameIds, dataParts);
        Map<String, String> moved = new LinkedHashMap<String, String>();
        Map<String, byte[]> carried = new LinkedHashMap<String, byte[]>();
        StringBuilder rootExtra = new StringBuilder();
        StringBuilder mainExtra = new StringBuilder();
        int[] ids = {1};
        carryFrom(src, out, "", ROOT_RELS, out.get(ROOT_RELS), carried, moved, rootExtra, ids);
        if (srcMain != null && outMain != null) {
            carryFrom(src, out, srcMain, relsOf(srcMain), out.get(relsOf(outMain)), carried, moved,
                    mainExtra, ids);
        }
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>(out);
        if (rootExtra.length() > 0) {
            result.put(ROOT_RELS, insertBefore(out.get(ROOT_RELS), RELS_END, rootExtra));
        }
        if (mainExtra.length() > 0 && outMain != null) {
            String rels = relsOf(outMain);
            byte[] cur = out.get(rels);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(rels, insertBefore(cur, RELS_END, mainExtra));
        }
        if (srcMain != null && outMain != null) {
            keptRelationships(src, out, srcMain, outMain, result, carried, moved);
            keptPartRelationships(src, out, srcMain, outMain, result, carried, moved);
            keptFrameRelationships(src, out, keptFrameIds, result, carried, moved);
            keptDiagramDrawings(dataParts, carried, moved);
            orphanHeaderFooters(src, out, srcMain, outMain, result, carried, moved);
        }
        if (srcMain != null && outMain != null) {
            externalLinks(src, srcMain, outMain, out, result, carried, moved);
            workbookParts(src, srcMain, outMain, out, result, carried, moved);
        }
        String types = str(out.get(CT));
        StringBuilder overrides = new StringBuilder();
        Map<String, String> srcOverrides = new HashMap<String, String>();
        Map<String, String> srcDefaults = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOverrides, srcDefaults);
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null) {
                overrides.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        // a macro-enabled document or a template keeps its own main content type
        if (srcMain != null && srcMain.equals(outMain)) {
            Map<String, String> outOverrides = new HashMap<String, String>();
            contentTypes(out.get(CT), outOverrides, new HashMap<String, String>());
            String want = srcOverrides.get(srcMain);
            String have = outOverrides.get(outMain);
            if (want != null && have != null && !want.equals(have)) {
                types = replaceOnce(types, "\"" + attr(have) + "\"", "\"" + attr(want) + "\"");
            }
        }
        if (overrides.length() > 0) {
            int at = types.lastIndexOf("</Types>");
            if (at >= 0) {
                types = types.substring(0, at) + overrides + types.substring(at);
            }
        }
        result.put(CT, utf8(types));
        Map<String, String> outOv = new HashMap<String, String>();
        Map<String, String> outDef = new HashMap<String, String>();
        contentTypes(out.get(CT), outOv, outDef);
        Set<String> typedNotes = SEPARATOR_IDS;
        if (srcMain != null && outMain != null) {
            continuationNotice(src, out, srcMain, outMain, "footnotes", result);
            continuationNotice(src, out, srcMain, outMain, "endnotes", result);
            orphanNotes(src, out, srcMain, outMain, "footnotes", "footnote", result);
            orphanNotes(src, out, srcMain, outMain, "endnotes", "endnote", result);
            typedNotes = typedNoteIds(out, outMain);
        }
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            byte[] was = src.get(e.getKey());
            String type = typeOf(e.getKey(), outOv, outDef);
            if (was != null && type != null
                    && type.equals(typeOf(e.getKey(), srcOverrides, srcDefaults))) {
                if (type.endsWith("wordprocessingml.settings+xml") && srcMain != null
                        && outMain != null) {
                    was = utf8(settingsNoteIds(str(was), src, out, srcMain, outMain));
                }
                byte[] written = e.getValue();
                if ((type.endsWith("wordprocessingml.footnotes+xml")
                        || type.endsWith("wordprocessingml.endnotes+xml")) && srcMain != null
                        && outMain != null && src.get(srcMain) != null
                        && out.get(outMain) != null) {
                    String kind = type.endsWith("footnotes+xml") ? "footnote" : "endnote";
                    String o = str(written);
                    String r = noteMarks(str(was), o, str(src.get(srcMain)),
                            str(out.get(outMain)), kind);
                    if (!r.equals(o)) {
                        written = utf8(r);
                        result.put(e.getKey(), written);
                    }
                }
                byte[] merged = mergePart(type, was, written, typedNotes);
                if (merged != null) {
                    result.put(e.getKey(), merged);
                }
            }
        }
        if (srcMain != null && outMain != null) {
            attachedTemplate(src, out, srcMain, outMain, result);
            mailMerge(src, out, srcMain, outMain, result);
            formattingProtection(src, out, srcMain, outMain, result);
        }
        mergeOrdered(src, out, srcMain, outMain, result, carried, moved, srcOverrides,
                srcDefaults, outOv, outDef, slideSources);
        pivots(src, out, unedited, srcMain, outMain, result, carried, moved, srcOverrides,
                srcDefaults);
        pageBackground(src, out, srcMain, outMain, result, carried, moved, srcOverrides,
                srcDefaults);
        uneditedCharts(src, out, unedited, srcMain, outMain, result, carried, moved, srcOverrides,
                srcDefaults);
        uneditedSheetDrawings(src, out, unedited, srcMain, outMain, result, carried, moved,
                srcOverrides, srcDefaults);
        uneditedLegacyDrawings(src, out, unedited, srcMain, outMain, result, carried, moved,
                srcOverrides, srcDefaults);
        editedSheetShapes(src, out, unedited, srcMain, outMain, result, carried, moved,
                srcOverrides, srcDefaults);
        deck(src, out, srcMain, outMain, result, carried, moved, srcOverrides, srcDefaults,
                outOv, outDef);
        notesMaster(src, out, srcMain, outMain, result, carried, moved, srcOverrides, srcDefaults);
        result.putAll(carried);
        return zip(result);
    }

    /// The source's chart parts, byte for byte, in place of the ones the writer made for a
    /// sheet saved exactly as it was read: the chart model holds a subset of a chart, and the
    /// rest (alternate content, axis crossing, text bodies) is lost by a rewrite. Charts are
    /// paired in the order their drawings name them, and only when both drawings name as many;
    /// a source chart with relationships of its own is carried only when every part it points
    /// to sits beside it in the saved package unchanged.
    private static void uneditedCharts(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (unedited == null || unedited.isEmpty() || srcMain == null || outMain == null) {
            return;
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        Map<String, String> srcSheets = sheets(src, srcMain);
        Map<String, String> outSheets = sheets(out, outMain);
        for (String name : unedited) {
            String sp = srcSheets.get(name);
            String op = outSheets.get(name);
            if (sp == null || op == null) {
                continue;
            }
            List<String> was = drawingCharts(src, related(src, sp, "/drawing"));
            List<String> now = drawingCharts(out, related(out, op, "/drawing"));
            if (was.isEmpty() || was.size() != now.size()) {
                continue;
            }
            for (int i = 0; i < was.size(); i++) {
                String from = was.get(i);
                String to = now.get(i);
                if (moved.containsKey(from) || out.containsKey(relsOf(to))) {
                    continue;
                }
                // carried under a name of its own first, so the parts it points to (style,
                // colours, user shapes) come along with relationships that resolve, and then
                // put where the writer's drawing points
                String placed = carryPart(src, out, from, carried, moved);
                moved.remove(from);
                result.put(to, carried.remove(placed));
                byte[] rels = carried.remove(relsOf(placed));
                if (rels != null) {
                    result.put(relsOf(to), rels);
                }
            }
        }
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// The source's legacy (VML) drawing of each sheet saved exactly as it was read: the
    /// shapes of its form controls and ActiveX controls, which the model does not hold. A
    /// sheet the writer gave no legacy drawing gets the source's back, with a `legacyDrawing`
    /// naming it, unless that drawing holds comment boxes (the writer wrote no comments, so
    /// they would stand on nothing). A sheet the writer gave its own, for its comments, gets
    /// the source's content in that part when the source's holds controls: the sheet is
    /// unedited, comments included, so the source's comment boxes stand on the same comments.
    /// A source drawing with relationships of its own replaces the writer's only when the
    /// writer's has none.
    private static void uneditedLegacyDrawings(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (unedited == null || unedited.isEmpty() || srcMain == null || outMain == null) {
            return;
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        Map<String, String> srcSheets = sheets(src, srcMain);
        Map<String, String> outSheets = sheets(out, outMain);
        for (String name : unedited) {
            String sp = srcSheets.get(name);
            String op = outSheets.get(name);
            if (sp == null || op == null || result.get(op) == null || src.get(sp) == null
                    || str(src.get(sp)).indexOf("<legacyDrawing ") < 0) {
                continue;
            }
            String vml = related(src, sp, "/vmlDrawing");
            if (vml == null) {
                continue;
            }
            String v = str(src.get(vml));
            boolean notes = v.indexOf("ObjectType=\"Note\"") >= 0;
            String o = str(result.get(op));
            if (o.indexOf("<legacyDrawing ") >= 0) {
                String mine = related(out, op, "/vmlDrawing");
                if (mine == null || !hasControlShape(v) || out.containsKey(relsOf(mine))
                        || moved.containsKey(vml)) {
                    continue;
                }
                String placed = carryPart(src, out, vml, carried, moved);
                moved.remove(vml);
                result.put(mine, carried.remove(placed));
                byte[] rels = carried.remove(relsOf(placed));
                if (rels != null) {
                    result.put(relsOf(mine), rels);
                }
                continue;
            }
            if (notes) {
                continue;
            }
            int from = o.indexOf("</sheetData>");
            if (from < 0) {
                from = o.indexOf("<sheetData/>");
            }
            if (from < 0) {
                continue;
            }
            int at = -1;
            int drawing = o.indexOf("<drawing ", from);
            if (drawing >= 0) {
                at = o.indexOf("/>", drawing);
                at = at < 0 ? -1 : at + 2;
            }
            String[] after = {"<legacyDrawingHF", "<drawingHF", "<picture", "<oleObjects",
                "<mc:AlternateContent", "<controls", "<webPublishItems", "<tableParts", "<extLst",
                "</worksheet>"};
            for (int i = 0; at < 0 && i < after.length; i++) {
                at = o.indexOf(after[i], from);
            }
            if (at < 0) {
                continue;
            }
            String to = moved.get(vml);
            if (to == null) {
                to = carryPart(src, out, vml, carried, moved);
            }
            String rid = "rIdCn1Lv";
            result.put(op, utf8(o.substring(0, at) + "<legacyDrawing r:id=\"" + rid + "\"/>"
                    + o.substring(at)));
            String rels = relsOf(op);
            byte[] cur = result.get(rels);
            result.put(rels, insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur, RELS_END,
                    "<Relationship Id=\"" + rid + "\" Type=\"http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/relationships/vmlDrawing\" Target=\"/" + attr(to)
                    + "\"/>"));
        }
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// The source's drawing of each sheet saved exactly as it was read, when the writer gave
    /// that sheet none: shapes, groups and connectors the model does not hold, or an empty
    /// drawing. The model holds a sheet's pictures and charts, and an unedited sheet still
    /// has every one it was read with, so a writer that wrote no drawing found none of them
    /// in it, and the source's takes nothing back that was deleted.
    private static void uneditedSheetDrawings(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (unedited == null || unedited.isEmpty() || srcMain == null || outMain == null) {
            return;
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        Map<String, String> srcSheets = sheets(src, srcMain);
        Map<String, String> outSheets = sheets(out, outMain);
        for (String name : unedited) {
            String sp = srcSheets.get(name);
            String op = outSheets.get(name);
            if (sp == null || op == null || result.get(op) == null || src.get(sp) == null
                    || str(src.get(sp)).indexOf("<drawing ") < 0) {
                continue;
            }
            String drawing = related(src, sp, "/drawing");
            String o = str(result.get(op));
            if (drawing != null && o.indexOf("<drawing ") >= 0 && src.get(drawing) != null
                    && unmodelledDrawing(str(src.get(drawing)))) {
                o = withoutWriterDrawing(result, op, o);
            }
            if (drawing == null || o.indexOf("<drawing ") >= 0) {
                continue;
            }
            int from = o.indexOf("</sheetData>");
            if (from < 0) {
                from = o.indexOf("<sheetData/>");
            }
            int at = -1;
            String[] after = {"<legacyDrawing ", "<legacyDrawingHF", "<drawingHF", "<picture",
                "<oleObjects", "<mc:AlternateContent", "<controls", "<webPublishItems",
                "<tableParts", "<extLst", "</worksheet>"};
            for (int i = 0; from >= 0 && at < 0 && i < after.length; i++) {
                at = o.indexOf(after[i], from);
            }
            if (at < 0) {
                continue;
            }
            String to = moved.get(drawing);
            if (to == null) {
                to = carryPart(src, out, drawing, carried, moved);
            }
            String rid = "rIdCn1Dr";
            result.put(op, utf8(o.substring(0, at) + "<drawing r:id=\"" + rid + "\"/>"
                    + o.substring(at)));
            String rels = relsOf(op);
            byte[] cur = result.get(rels);
            result.put(rels, insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur, RELS_END,
                    "<Relationship Id=\"" + rid + "\" Type=\"http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/relationships/drawing\" Target=\"/" + attr(to)
                    + "\"/>"));
        }
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// The shapes, text boxes, groups and connectors of the source drawing of each edited
    /// sheet, added to the drawing the writer gave it. The writer models a sheet's pictures
    /// and charts and writes only those, so without this an edit anywhere on a sheet dropped
    /// every shape on it. Each anchor goes back as read, with the relationships it uses (a
    /// hyperlink, a picture fill), while the sheet's rows and columns have not moved: a shape
    /// is anchored to cells, and the writer's `cn1-ext moved` mark says those are gone. A
    /// group holding a picture or a chart stays out, since the model already wrote those.
    private static void editedSheetShapes(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> unedited, String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (srcMain == null || outMain == null) {
            return;
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        Map<String, String> srcSheets = sheets(src, srcMain);
        Map<String, String> outSheets = sheets(out, outMain);
        for (Map.Entry<String, String> e : srcSheets.entrySet()) {
            String sp = e.getValue();
            String op = outSheets.get(e.getKey());
            if (op == null || unedited != null && unedited.contains(e.getKey())
                    || out.get(op) == null) {
                continue;
            }
            String written = str(out.get(op));
            int[][] moves = extMoves(written);
            boolean elsewhere = written.indexOf("<!--cn1-ext elsewhere-->") >= 0;
            String sd = related(src, sp, "/drawing");
            String od = related(result, op, "/drawing");
            if (sd == null || od == null || src.get(sd) == null || out.get(od) == null
                    || !od.equals(related(out, op, "/drawing"))) {
                continue;
            }
            String s = str(src.get(sd));
            String o = str(result.get(od));
            int close = o.lastIndexOf("</xdr:wsDr>");
            if (close < 0 || s.indexOf("<xdr:wsDr") < 0) {
                continue;
            }
            Map<String, Map<String, String>> rels = new HashMap<String, Map<String, String>>();
            for (Map<String, String> r : tags(src.get(relsOf(sd)), "Relationship")) {
                if (r.get("Id") != null) {
                    rels.put(r.get("Id"), r);
                }
            }
            String srcRoot = s.substring(s.indexOf("<xdr:wsDr"), s.indexOf('>', s.indexOf("<xdr:wsDr")));
            StringBuilder add = new StringBuilder();
            StringBuilder relXml = new StringBuilder();
            StringBuilder ns = new StringBuilder();
            String outRoot = o.substring(o.indexOf("<xdr:wsDr"), o.indexOf('>', o.indexOf("<xdr:wsDr")));
            int i = 0;
            while (true) {
                int at = nextAnchor(s, i);
                if (at < 0) {
                    break;
                }
                int ne = at + 1;
                while (ne < s.length() && s.charAt(ne) != ' ' && s.charAt(ne) != '>') {
                    ne++;
                }
                String name = s.substring(at + 1, ne);
                int end = s.indexOf("</" + name + ">", at);
                if (end < 0) {
                    break;
                }
                end += name.length() + 3;
                i = end;
                // an anchor Excel wraps for a newer feature goes with its wrapper and fallback
                int ac = s.lastIndexOf("<mc:AlternateContent", at);
                int acEnd = ac < 0 ? -1 : s.indexOf("</mc:AlternateContent>", ac);
                if (ac >= 0 && acEnd > at) {
                    at = ac;
                    end = acEnd + 22;
                    i = end;
                }
                String a = s.substring(at, end);
                // a shape naming a place in another sheet is stale once any sheet changed
                if (elsewhere && a.indexOf('!') >= 0) {
                    continue;
                }
                if (moves != null) {
                    a = shiftedAnchors(a, moves);
                    if (a == null) {
                        continue;
                    }
                }
                boolean shape = a.indexOf("<xdr:sp>") >= 0 || a.indexOf("<xdr:sp ") >= 0
                        || a.indexOf("<xdr:cxnSp") >= 0;
                if (!shape || a.indexOf("<xdr:pic") >= 0 || a.indexOf("<xdr:graphicFrame") >= 0) {
                    continue;
                }
                // each prefix the anchor uses must be declared on the written root
                String decl = declarations(a, srcRoot, outRoot + ns);
                if (decl == null) {
                    continue;
                }
                String placed = shapeRels(a, rels, sd, src, out, carried, moved, relXml);
                if (placed == null) {
                    continue;
                }
                ns.append(decl);
                add.append(placed);
            }
            if (add.length() == 0) {
                continue;
            }
            String renumbered = renumberedShapes(add.toString(), o);
            add.setLength(0);
            add.append(renumbered);
            int rootEnd = o.indexOf('>', o.indexOf("<xdr:wsDr"));
            if (o.charAt(rootEnd - 1) == '/') {
                continue;
            }
            o = o.substring(0, rootEnd) + ns + o.substring(rootEnd, close) + add + o.substring(close);
            result.put(od, utf8(o));
            if (relXml.length() > 0) {
                byte[] cur = result.get(relsOf(od));
                result.put(relsOf(od), insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur,
                        RELS_END, relXml));
            }
        }
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    private static int nextAnchor(String s, int from) {
        int best = -1;
        String[] names = {"<xdr:twoCellAnchor", "<xdr:oneCellAnchor", "<xdr:absoluteAnchor"};
        for (String n : names) {
            int at = s.indexOf(n, from);
            while (at >= 0 && at + n.length() < s.length() && s.charAt(at + n.length()) != ' '
                    && s.charAt(at + n.length()) != '>') {
                at = s.indexOf(n, at + 1);
            }
            if (at >= 0 && (best < 0 || at < best)) {
                best = at;
            }
        }
        return best;
    }

    // the xmlns declarations of the source root the anchor needs and the written root lacks,
    // "" for none, or null when a prefix it uses is declared nowhere
    private static String declarations(String anchor, String srcRoot, String outRoot) {
        StringBuilder b = new StringBuilder();
        Set<String> seen = new HashSet<String>();
        int n = anchor.length();
        for (int i = 0; i < n; i++) {
            char c = anchor.charAt(i);
            if (c != '<' && c != ' ') {
                continue;
            }
            int j = i + 1;
            if (j < n && anchor.charAt(j) == '/') {
                j++;
            }
            int k = j;
            while (k < n && (Character.isLetterOrDigit(anchor.charAt(k)))) {
                k++;
            }
            if (k == j || k >= n || anchor.charAt(k) != ':') {
                continue;
            }
            String prefix = anchor.substring(j, k);
            if ("xmlns".equals(prefix) || "xml".equals(prefix) || !seen.add(prefix)) {
                continue;
            }
            String key = "xmlns:" + prefix + "=\"";
            if (outRoot.indexOf(key) >= 0 || anchor.indexOf(key) >= 0) {
                continue;
            }
            int at = srcRoot.indexOf(key);
            if (at < 0) {
                return null;
            }
            int end = srcRoot.indexOf('"', at + key.length());
            b.append(' ').append(srcRoot.substring(at, end + 1));
        }
        return b.toString();
    }

    // the anchor with each relationship id it uses renamed onto a relationship added to the
    // written drawing (appended to relXml), the parts those name carried; null when one is
    // missing from the source
    private static String shapeRels(String anchor, Map<String, Map<String, String>> rels,
            String srcDrawing, Map<String, byte[]> src, Map<String, byte[]> out,
            Map<String, byte[]> carried, Map<String, String> moved, StringBuilder relXml) {
        StringBuilder b = new StringBuilder(anchor.length());
        int last = 0;
        int i = anchor.indexOf(" r:");
        while (i >= 0) {
            int q = anchor.indexOf("=\"", i);
            int sp = anchor.indexOf(' ', i + 1);
            if (q < 0 || sp >= 0 && sp < q) {
                i = anchor.indexOf(" r:", i + 3);
                continue;
            }
            int end = anchor.indexOf('"', q + 2);
            if (end < 0) {
                return null;
            }
            String id = anchor.substring(q + 2, end);
            Map<String, String> r = rels.get(id);
            if (r == null || r.get("Target") == null) {
                return null;
            }
            String nid = REF + "S" + id;
            if (relXml.indexOf("Id=\"" + nid + "\"") < 0) {
                String target = r.get("Target");
                boolean external = "External".equals(r.get("TargetMode"));
                // a "#Sheet3!A1" target is a place in the workbook, not a part to carry
                if (!external && !target.startsWith("#")) {
                    String path = ZipParts.resolve(srcDrawing, target);
                    if (!src.containsKey(path)) {
                        return null;
                    }
                    String to = moved.get(path);
                    target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
                }
                relXml.append("<Relationship Id=\"").append(nid).append("\" Type=\"")
                        .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(target))
                        .append('"');
                if (external) {
                    relXml.append(" TargetMode=\"External\"");
                }
                relXml.append("/>");
            }
            b.append(anchor.substring(last, q + 2)).append(nid);
            last = end;
            i = anchor.indexOf(" r:", end);
        }
        b.append(anchor.substring(last));
        return b.toString();
    }

    /// Whether a sheet drawing holds what the model does not: shapes with their text bodies
    /// and outlines, groups, connectors, or a hyperlink on a shape or picture. The writer's
    /// drawing of an unedited sheet then gives way to the source's, which has every picture
    /// and chart the model read from it as well.
    private static boolean unmodelledDrawing(String xml) {
        return xml.indexOf("<xdr:sp>") >= 0 || xml.indexOf("<xdr:sp ") >= 0
                || xml.indexOf("<xdr:grpSp") >= 0 || xml.indexOf("<xdr:cxnSp") >= 0
                || xml.indexOf("hlinkClick") >= 0 || xml.indexOf("hlinkHover") >= 0;
    }

    /// Takes the writer's `drawing` element and its relationship out of a sheet, so the
    /// source's drawing can stand in its place, and the writer's drawing part with it.
    /// Returns the sheet's markup without it, already stored in `result`.
    private static String withoutWriterDrawing(Map<String, byte[]> result, String sheetPart, String o) {
        int at = o.indexOf("<drawing ");
        int end = o.indexOf("/>", at);
        if (end < 0) {
            return o;
        }
        String el = o.substring(at, end + 2);
        int idAt = el.indexOf("r:id=\"");
        String id = idAt < 0 ? null : el.substring(idAt + 6, el.indexOf('"', idAt + 6));
        String rest = o.substring(0, at) + o.substring(end + 2);
        result.put(sheetPart, utf8(rest));
        String relsPart = relsOf(sheetPart);
        byte[] rels = result.get(relsPart);
        if (id != null && rels != null) {
            String r = str(rels);
            int ra = r.indexOf("Id=\"" + id + "\"");
            if (ra >= 0) {
                int open = r.lastIndexOf("<Relationship", ra);
                int close = r.indexOf("/>", ra);
                if (open >= 0 && close > 0) {
                    String target = null;
                    for (Map<String, String> t : tags(rels, "Relationship")) {
                        if (id.equals(t.get("Id")) && t.get("Target") != null
                                && !"External".equals(t.get("TargetMode"))) {
                            target = ZipParts.resolve(sheetPart, t.get("Target"));
                        }
                    }
                    result.put(relsPart, utf8(r.substring(0, open) + r.substring(close + 2)));
                    dropOrphan(result, target);
                }
            }
        }
        return rest;
    }

    /// Removes a part the writer made that nothing references any more, with its
    /// relationships and content type override, and then each part it alone pointed at
    /// (the charts and pictures of a drawing that gave way to the source's).
    private static void dropOrphan(Map<String, byte[]> result, String part) {
        if (part == null || result.get(part) == null || referenced(result, part)) {
            return;
        }
        result.remove(part);
        String relsPart = relsOf(part);
        byte[] rels = result.remove(relsPart);
        String ov = "<Override PartName=\"/" + attr(part) + "\"";
        byte[] ct = result.get(CT);
        if (ct != null) {
            String c = str(ct);
            int at = c.indexOf(ov);
            int end = at < 0 ? -1 : c.indexOf("/>", at);
            if (end > 0) {
                result.put(CT, utf8(c.substring(0, at) + c.substring(end + 2)));
            }
        }
        if (rels != null) {
            for (Map<String, String> t : tags(rels, "Relationship")) {
                if (t.get("Target") != null && !"External".equals(t.get("TargetMode"))) {
                    dropOrphan(result, ZipParts.resolve(part, t.get("Target")));
                }
            }
        }
    }

    // whether any relationships part in the package targets `part`
    private static boolean referenced(Map<String, byte[]> result, String part) {
        for (Map.Entry<String, byte[]> e : result.entrySet()) {
            String k = e.getKey();
            if (!k.endsWith(".rels") || e.getValue() == null) {
                continue;
            }
            String owner = ownerOf(k);
            for (Map<String, String> t : tags(e.getValue(), "Relationship")) {
                if (t.get("Target") != null && !"External".equals(t.get("TargetMode"))
                        && part.equals(ZipParts.resolve(owner, t.get("Target")))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether a VML drawing holds a shape other than a comment box: a form control.
    private static boolean hasControlShape(String vml) {
        int at = vml.indexOf("ObjectType=\"");
        while (at >= 0) {
            if (!vml.startsWith("Note\"", at + 12)) {
                return true;
            }
            at = vml.indexOf("ObjectType=\"", at + 12);
        }
        return false;
    }

    /// The chart parts a drawing names, in the order its frames name them.
    private static List<String> drawingCharts(Map<String, byte[]> parts, String drawing) {
        List<String> found = new ArrayList<String>();
        if (drawing == null) {
            return found;
        }
        Map<String, String> targets = new HashMap<String, String>();
        for (Map<String, String> r : tags(parts.get(relsOf(drawing)), "Relationship")) {
            String t = r.get("Type");
            if (t != null && t.endsWith("/chart") && r.get("Target") != null && r.get("Id") != null
                    && !"External".equals(r.get("TargetMode"))) {
                targets.put(r.get("Id"), ZipParts.resolve(drawing, r.get("Target")));
            }
        }
        for (Map<String, String> c : tags(parts.get(drawing), "chart")) {
            // tags() strips prefixes: this is the frame's r:id
            String id = c.get("id");
            String p = id == null ? null : targets.get(id);
            if (p != null && parts.containsKey(p)) {
                found.add(p);
            }
        }
        return found;
    }

    /// The siblings that follow `w:attachedTemplate` in `w:settings`, in schema order.
    private static final String[] AFTER_TEMPLATE = {"<w:linkStyles", "<w:stylePaneFormatFilter",
        "<w:stylePaneSortMethod", "<w:documentType", "<w:mailMerge", "<w:revisionView",
        "<w:trackRevisions", "<w:doNotTrackMoves", "<w:doNotTrackFormatting",
        "<w:documentProtection", "<w:autoFormatOverride", "<w:styleLockTheme",
        "<w:styleLockQFSet", "<w:defaultTabStop", "<w:autoHyphenation",
        "<w:consecutiveHyphenLimit", "<w:hyphenationZone", "<w:doNotHyphenateCaps",
        "<w:showEnvelope", "<w:summaryLength", "<w:clickAndTypeStyle", "<w:defaultTableStyle",
        "<w:evenAndOddHeaders", "<w:bookFold", "<w:drawingGrid", "<w:displayHorizontalDrawingGrid",
        "<w:displayVerticalDrawingGrid", "<w:doNotUseMarginsForDrawingGridOrigin",
        "<w:doNotShadeFormData", "<w:noPunctuationKerning", "<w:characterSpacingControl",
        "<w:printTwoOnOne", "<w:strictFirstAndLastChars", "<w:noLineBreaks", "<w:savePreviewPicture",
        "<w:doNotValidateAgainstSchema", "<w:saveInvalidXml", "<w:ignoreMixedContent",
        "<w:alwaysShowPlaceholderText", "<w:doNotDemarcateInvalidXml", "<w:saveXmlDataOnly",
        "<w:useXSLTWhenSaving", "<w:saveThroughXslt", "<w:showXMLTags",
        "<w:alwaysMergeEmptyNamespace", "<w:updateFields", "<w:hdrShapeDefaults",
        "<w:footnotePr", "<w:endnotePr", "<w:compat", "<w:docVars", "<w:rsids", "<m:mathPr",
        "<w:attachedSchema", "<w:themeFontLang", "<w:clrSchemeMapping",
        "<w:doNotIncludeSubdocsInStats", "<w:doNotAutoCompressPictures", "<w:forceUpgrade",
        "<w:captions", "<w:readModeInkLockDown", "<w:smartTagType", "<sl:schemaLibrary",
        "<w:shapeDefaults", "<w:doNotEmbedSmartTags", "<w:decimalSymbol", "<w:listSeparator",
        "</w:settings>"};

    /// The source settings' `w:attachedTemplate` (the template the document was made from),
    /// put back with its relationship. The model holds no template, so the writer never writes
    /// one and its absence is never an edit. Only an external target is carried, verbatim with
    /// its target mode: an internal one would name a part this save may not hold. The element
    /// is kept out of the generic settings merge (see [#MERGE]) because its `r:id` is only
    /// valid together with the relationship, which is renamed here so it cannot collide with
    /// the writer's own ids.
    private static void attachedTemplate(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result) {
        String srcSet = related(src, srcMain, "/settings");
        String outSet = related(out, outMain, "/settings");
        if (srcSet == null || outSet == null || result.get(outSet) == null) {
            return;
        }
        String s = str(src.get(srcSet));
        String o = str(result.get(outSet));
        int at = s.indexOf("<w:attachedTemplate");
        if (at < 0 || o.indexOf("<w:attachedTemplate") >= 0) {
            return;
        }
        int end = tagEnd(s, at);
        if (end < 0) {
            return;
        }
        String id = attrValue(s.substring(at, end + 1), "r:id");
        if (id == null) {
            return;
        }
        String target = null;
        String relType = null;
        for (Map<String, String> r : tags(src.get(relsOf(srcSet)), "Relationship")) {
            String type = r.get("Type");
            if (id.equals(r.get("Id")) && type != null && type.endsWith("/attachedTemplate")
                    && "External".equals(r.get("TargetMode"))) {
                target = r.get("Target");
                relType = type;
            }
        }
        if (target == null) {
            return;
        }
        String newId = KEPT_ID + "Template";
        result.put(outSet, utf8(before(o, "<w:attachedTemplate xmlns:r=\""
                + "http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\""
                + newId + "\"/>", AFTER_TEMPLATE)));
        StringBuilder rel = new StringBuilder();
        rel.append("<Relationship Id=\"").append(newId).append("\" Type=\"").append(attr(relType))
                .append("\" Target=\"").append(attr(target))
                .append("\" TargetMode=\"External\"/>");
        byte[] cur = result.get(relsOf(outSet));
        if (cur == null) {
            cur = utf8(RELS_HEAD + RELS_END);
        }
        result.put(relsOf(outSet), insertBefore(cur, RELS_END, rel));
    }

    /// The source document's page background fill (a `v:background` inside `w:background`:
    /// a pattern, a texture or a picture) put back inside the background the writer wrote,
    /// with the pictures it names. The model keeps the background color alone, so the fill is
    /// carried only while that color is unchanged: a different color is an edit, and the
    /// writer's plain background stands.
    private static void pageBackground(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (srcMain == null || outMain == null || src.get(srcMain) == null
                || result.get(outMain) == null) {
            return;
        }
        String s = str(src.get(srcMain));
        String o = str(result.get(outMain));
        int at = s.indexOf("<w:background");
        int oat = o.indexOf("<w:background");
        if (at < 0 || s.indexOf("<v:background", at) < 0) {
            return;
        }
        int sTagEnd = tagEnd(s, at);
        if (oat < 0 && sTagEnd > 0 && attrValue(s.substring(at, sTagEnd + 1), "w:color") == null) {
            // a fill with no color behind it: the model holds no page color, so the writer
            // writes no background, and that is no edit (there was no color to remove). The
            // fill goes into an empty background where the writer would have put one
            int body = o.indexOf("<w:body");
            if (body < 0) {
                return;
            }
            o = o.substring(0, body) + "<w:background/>" + o.substring(body);
            oat = body;
        }
        if (oat < 0) {
            return;
        }
        int close = s.indexOf("</w:background>", at);
        int oend = tagEnd(o, oat);
        int sopen = tagEnd(s, at);
        if (close < 0 || oend < 0 || sopen < 0 || o.charAt(oend - 1) != '/'
                || s.indexOf("<w:body", at) < close) {
            return;
        }
        String color = attrValue(s.substring(at, sopen + 1), "w:color");
        String ocolor = attrValue(o.substring(oat, oend + 1), "w:color");
        if (color == null ? ocolor != null : ocolor == null || !color.equalsIgnoreCase(ocolor)) {
            return;
        }
        String inner = s.substring(sopen + 1, close);
        Map<String, String[]> rel = new HashMap<String, String[]>();
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null) {
                rel.put(r.get("Id"), new String[] {r.get("Type"), r.get("Target"),
                        r.get("TargetMode")});
            }
        }
        StringBuilder ids = new StringBuilder();
        StringBuilder rels = new StringBuilder();
        StringBuilder types = new StringBuilder();
        int n = 0;
        int from = 0;
        while (true) {
            int k = inner.indexOf("r:id=\"", from);
            if (k < 0) {
                break;
            }
            int q = inner.indexOf('"', k + 6);
            if (q < 0) {
                return;
            }
            String[] r = rel.get(inner.substring(k + 6, q));
            if (r == null || r[0] == null) {
                return;
            }
            String newId = KEPT_ID + "Bg" + n++;
            if ("External".equals(r[2])) {
                rels.append("<Relationship Id=\"").append(newId).append("\" Type=\"")
                        .append(attr(r[0])).append("\" Target=\"").append(attr(r[1]))
                        .append("\" TargetMode=\"External\"/>");
            } else {
                String part = ZipParts.resolve(srcMain, r[1]);
                if (src.get(part) == null) {
                    return;
                }
                String placed = moved.get(part);
                if (placed == null) {
                    placed = carryPart(src, out, part, carried, moved);
                    String type = typeOf(part, srcOverrides, srcDefaults);
                    if (type != null) {
                        types.append("<Override PartName=\"/").append(attr(placed))
                                .append("\" ContentType=\"").append(attr(type)).append("\"/>");
                    }
                }
                rels.append("<Relationship Id=\"").append(newId).append("\" Type=\"")
                        .append(attr(r[0])).append("\" Target=\"/").append(attr(placed))
                        .append("\"/>");
            }
            ids.append(inner.substring(from, k + 6)).append(newId);
            from = q;
        }
        ids.append(inner.substring(from));
        String head = o.substring(oat, oend - 1);
        while (head.endsWith(" ")) {
            head = head.substring(0, head.length() - 1);
        }
        // the writer declares no VML namespaces on its root (a carried drawing may declare
        // them for itself further on, which does not reach here); the fill brings its own
        int docAt = o.indexOf("<w:document");
        int docEnd = docAt < 0 ? -1 : tagEnd(o, docAt);
        String root = docEnd < 0 ? "" : o.substring(docAt, docEnd);
        if (root.indexOf("xmlns:v=") < 0) {
            head += " xmlns:v=\"urn:schemas-microsoft-com:vml\"";
        }
        if (root.indexOf("xmlns:o=") < 0 && ids.indexOf("o:") >= 0) {
            head += " xmlns:o=\"urn:schemas-microsoft-com:office:office\"";
        }
        if (root.indexOf("xmlns:r=") < 0) {
            head += " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
        }
        result.put(outMain, utf8(o.substring(0, oat) + head + ">" + ids + "</w:background>"
                + o.substring(oend + 1)));
        if (rels.length() > 0) {
            byte[] cur = result.get(relsOf(outMain));
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relsOf(outMain), insertBefore(cur, RELS_END, rels));
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// The source settings' `w:mailMerge` (the main document type, the data source kind and
    /// its query), put back as written. The model holds no mail merge setup, so the writer
    /// never writes one and its absence is never an edit. One that names a relationship (a
    /// `w:dataSource` or `w:headerSource` with an `r:id`) is left out: its target is a
    /// relationship of the settings part this save does not carry, so the reference would
    /// dangle.
    private static void mailMerge(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result) {
        String srcSet = related(src, srcMain, "/settings");
        String outSet = related(out, outMain, "/settings");
        if (srcSet == null || outSet == null || result.get(outSet) == null) {
            return;
        }
        String s = str(src.get(srcSet));
        String o = str(result.get(outSet));
        int at = s.indexOf("<w:mailMerge");
        if (at < 0 || o.indexOf("<w:mailMerge") >= 0) {
            return;
        }
        int open = tagEnd(s, at);
        if (open < 0) {
            return;
        }
        int end;
        if (s.charAt(open - 1) == '/') {
            end = open + 1;
        } else {
            int close = s.indexOf("</w:mailMerge>", open);
            if (close < 0) {
                return;
            }
            end = close + "</w:mailMerge>".length();
        }
        String element = s.substring(at, end);
        StringBuilder rels = new StringBuilder();
        if (element.indexOf("r:id") >= 0) {
            Map<String, String> parts = new HashMap<String, String>();
            element = mailMergeRelationships(element, src, srcSet, rels, parts);
            if (element == null) {
                return;
            }
            for (Map.Entry<String, String> e : parts.entrySet()) {
                if (result.containsKey(e.getKey())) {
                    return;
                }
            }
            for (Map.Entry<String, String> e : parts.entrySet()) {
                // the recipient data part, under a name of its own so it cannot meet a part
                // the writer made, with the content type it had
                result.put(e.getKey(), src.get(e.getValue()));
                String type = overrideType(src.get(CT), e.getValue());
                byte[] ct = result.get(CT);
                if (ct != null && type != null) {
                    result.put(CT, insertBefore(ct, "</Types>", new StringBuilder("<Override PartName=\"/")
                            .append(attr(e.getKey())).append("\" ContentType=\"").append(attr(type))
                            .append("\"/>")));
                }
            }
        }
        if (rels.length() > 0) {
            byte[] cur = result.get(relsOf(outSet));
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relsOf(outSet), insertBefore(cur, RELS_END, rels));
        }
        int from = 0;
        while (from < AFTER_TEMPLATE.length && !"<w:mailMerge".equals(AFTER_TEMPLATE[from])) {
            from++;
        }
        String[] after = new String[AFTER_TEMPLATE.length - from - 1];
        System.arraycopy(AFTER_TEMPLATE, from + 1, after, 0, after.length);
        result.put(outSet, utf8(before(o, element, after)));
    }

    /// The source settings' enforced `w:documentProtection` when it restricts no editing (no
    /// `w:edit`, or `none`) but something else, such as formatting to the allowed styles. The
    /// model holds only an editing restriction, so it reads such a document as unprotected and
    /// the writer writes no protection: put back, the restriction is exactly the source's. It
    /// is left out when the written settings protect the document themselves (the model's
    /// restriction, which may be an edit) and when the source restricts editing, since then an
    /// unprotected model is a protection the user removed.
    private static void formattingProtection(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result) {
        String srcSet = related(src, srcMain, "/settings");
        String outSet = related(out, outMain, "/settings");
        if (srcSet == null || outSet == null || result.get(outSet) == null) {
            return;
        }
        String s = str(src.get(srcSet));
        String o = str(result.get(outSet));
        int at = s.indexOf("<w:documentProtection");
        if (at < 0 || o.indexOf("<w:documentProtection") >= 0) {
            return;
        }
        int gt = tagEnd(s, at);
        if (gt < 0 || s.charAt(gt - 1) != '/') {
            return;
        }
        Map<String, String> a = new HashMap<String, String>();
        parseTag(s, at + 1, gt, a);
        String on = a.get("w:enforcement");
        String edit = a.get("w:edit");
        if (!("1".equals(on) || "true".equals(on) || "on".equals(on))
                || edit != null && edit.length() > 0 && !"none".equals(edit)) {
            return;
        }
        int from = 0;
        while (from < AFTER_TEMPLATE.length && !"<w:documentProtection".equals(AFTER_TEMPLATE[from])) {
            from++;
        }
        String[] after = new String[AFTER_TEMPLATE.length - from - 1];
        System.arraycopy(AFTER_TEMPLATE, from + 1, after, 0, after.length);
        result.put(outSet, utf8(before(o, s.substring(at, gt + 1), after)));
    }

    /// The mail merge element with every `r:id` renamed onto a carried relationship, whose
    /// markup is appended to `rels`; null when one names anything but an external target (a
    /// part such as the recipient data, which this save does not hold). The relationship
    /// namespace is declared on the element itself, as the writer's settings may not.
    static String mailMergeRelationships(String element, byte[] srcRels, StringBuilder rels) {
        return mailMergeRelationships(element, null, null, srcRels, rels, null);
    }

    /// As [#mailMergeRelationships(String, byte[], StringBuilder)], and the recipient data part
    /// (Word's record of which rows of the source are included) is carried too: it is put in
    /// `parts` as new path to source path, renamed, with an internal relationship to it. The
    /// model never reads or edits the merge, so the part is exactly what the source said.
    static String mailMergeRelationships(String element, Map<String, byte[]> src, String srcSet,
            StringBuilder rels, Map<String, String> parts) {
        return mailMergeRelationships(element, src, srcSet, src.get(relsOf(srcSet)), rels, parts);
    }

    private static String mailMergeRelationships(String element, Map<String, byte[]> src,
            String srcSet, byte[] srcRels, StringBuilder rels, Map<String, String> parts) {
        StringBuilder b = new StringBuilder();
        int from = 0;
        int n = 0;
        while (true) {
            int at = element.indexOf("r:id=\"", from);
            if (at < 0) {
                break;
            }
            int vs = at + 6;
            int ve = element.indexOf('"', vs);
            if (ve < 0) {
                return null;
            }
            String id = element.substring(vs, ve);
            Map<String, String> rel = null;
            for (Map<String, String> r : tags(srcRels, "Relationship")) {
                if (id.equals(r.get("Id")) && "External".equals(r.get("TargetMode"))
                        && r.get("Type") != null && r.get("Target") != null) {
                    rel = r;
                }
            }
            if (rel == null && parts != null) {
                for (Map<String, String> r : tags(srcRels, "Relationship")) {
                    String type = r.get("Type");
                    if (id.equals(r.get("Id")) && !"External".equals(r.get("TargetMode"))
                            && type != null && type.endsWith("/recipientData")
                            && r.get("Target") != null) {
                        String srcPart = ZipParts.resolve(srcSet, r.get("Target"));
                        if (src.containsKey(srcPart)) {
                            int slash = srcSet.lastIndexOf('/');
                            String name = "cn1KeptRecipientData" + n + ".xml";
                            parts.put(srcSet.substring(0, slash + 1) + name, srcPart);
                            String newId = KEPT_ID + "Merge" + n;
                            n++;
                            b.append(element.substring(from, vs)).append(newId);
                            rels.append("<Relationship Id=\"").append(newId).append("\" Type=\"")
                                    .append(attr(type)).append("\" Target=\"").append(name)
                                    .append("\"/>");
                            rel = r;
                        }
                    }
                }
                if (rel != null) {
                    from = ve;
                    continue;
                }
            }
            if (rel == null) {
                return null;
            }
            String newId = KEPT_ID + "Merge" + n;
            n++;
            b.append(element.substring(from, vs)).append(newId);
            rels.append("<Relationship Id=\"").append(newId).append("\" Type=\"")
                    .append(attr(rel.get("Type"))).append("\" Target=\"")
                    .append(attr(rel.get("Target"))).append("\" TargetMode=\"External\"/>");
            from = ve;
        }
        b.append(element.substring(from));
        String r = b.toString();
        return "<w:mailMerge xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships\"" + r.substring("<w:mailMerge".length());
    }

    /// The notes master of the source deck in place of the plain one the writer makes: the
    /// model holds no notes layout, so the source's placeholders, styles and theme stand. The
    /// writer's notes pages keep pointing at the same part.
    private static void notesMaster(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        if (srcMain == null || outMain == null) {
            return;
        }
        String from = related(src, srcMain, "/notesMaster");
        String to = related(out, outMain, "/notesMaster");
        if (from == null || !src.containsKey(from)) {
            return;
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        if (to == null || !out.containsKey(to)) {
            // a deck written without notes has no notes master: the source's goes in as it is
            String pres = str(result.get(outMain));
            int at = pres.indexOf("</p:sldMasterIdLst>");
            if (at < 0 || pres.indexOf("notesMasterIdLst") >= 0 || moved.containsKey(from)) {
                return;
            }
            String placed = carryPart(src, out, from, carried, moved);
            at += "</p:sldMasterIdLst>".length();
            result.put(outMain, utf8(pres.substring(0, at) + "<p:notesMasterIdLst><p:notesMasterId"
                    + " r:id=\"rIdCn1Nm1\"/></p:notesMasterIdLst>" + pres.substring(at)));
            String presRels = relsOf(outMain);
            result.put(presRels, insertBefore(result.get(presRels), RELS_END, "<Relationship"
                    + " Id=\"rIdCn1Nm1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                    + "relationships/notesMaster\" Target=\"/" + attr(placed) + "\"/>"));
            overrides(result, moved, before, srcOverrides, srcDefaults);
            return;
        }
        StringBuilder b = new StringBuilder(RELS_HEAD);
        for (Map<String, String> r : tags(src.get(relsOf(from)), "Relationship")) {
            String target = r.get("Target");
            if (target == null) {
                continue;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            if (!external) {
                String child = ZipParts.resolve(from, target);
                if (!src.containsKey(child)) {
                    continue;
                }
                String placed = moved.get(child);
                target = "/" + (placed != null ? placed : carryPart(src, out, child, carried, moved));
            }
            b.append("<Relationship Id=\"").append(attr(r.get("Id"))).append("\" Type=\"")
                    .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(target)).append('"');
            if (external) {
                b.append(" TargetMode=\"External\"");
            }
            b.append("/>");
        }
        result.put(to, src.get(from));
        result.put(relsOf(to), utf8(b.append(RELS_END).toString()));
        overrides(result, moved, before, srcOverrides, srcDefaults);
    }

    /// Content type overrides for the parts carried since `before` was taken.
    private static void overrides(Map<String, byte[]> result, Map<String, String> moved,
            Set<String> before, Map<String, String> srcOverrides, Map<String, String> srcDefaults) {
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// Whether an OpenDocument package is a presentation, by its mimetype entry.
    private static boolean isText(Map<String, byte[]> parts) {
        byte[] m = parts.get("mimetype");
        return m != null && str(m).startsWith("application/vnd.oasis.opendocument.text");
    }

    /// Carries every source picture that markup of `result` (its content and styles parts)
    /// names and `result` lacks, with its manifest entry: a background picture the merge or a
    /// kept style put back would otherwise point at nothing. A name `result` already holds is
    /// the writer's and stays as it is; a name the source lacks is left dangling as it was.
    private static void odfPictures(Map<String, byte[]> src, Map<String, byte[]> result) {
        Map<String, String> types = new HashMap<String, String>();
        for (Map<String, String> f : tags(src.get(MANIFEST), "file-entry")) {
            String path = f.get("full-path");
            if (path != null) {
                types.put(path, f.get("media-type"));
            }
        }
        StringBuilder entries = new StringBuilder();
        String[] parts = {"content.xml", "styles.xml"};
        String marker = "xlink:href=\"";
        for (String part : parts) {
            byte[] b = result.get(part);
            if (b == null) {
                continue;
            }
            String x = str(b);
            for (int i = x.indexOf(marker); i >= 0; i = x.indexOf(marker, i + 1)) {
                int q = i + marker.length();
                int end = x.indexOf('"', q);
                if (end < 0) {
                    break;
                }
                String h = x.substring(q, end);
                if (h.startsWith("./")) {
                    h = h.substring(2);
                }
                if (h.startsWith("Pictures/") && !result.containsKey(h) && src.containsKey(h)) {
                    result.put(h, src.get(h));
                    String type = types.get(h);
                    entries.append("<manifest:file-entry manifest:full-path=\"").append(attr(h))
                            .append("\" manifest:media-type=\"").append(attr(type == null ? "" : type))
                            .append("\"/>");
                }
            }
        }
        if (entries.length() > 0 && result.containsKey(MANIFEST)) {
            result.put(MANIFEST, insertBefore(result.get(MANIFEST), "</manifest:manifest>", entries));
        }
    }

    private static boolean isPresentation(Map<String, byte[]> parts) {
        byte[] m = parts.get("mimetype");
        return m != null && str(m).startsWith("application/vnd.oasis.opendocument.presentation");
    }

    /// `out` with the page background style (`style:family="drawing-page"`) each source master
    /// page named put back on the written master page of the same name, when that page has
    /// none: the writer models the page layout, never its drawing-page fill.
    private static String drawingPages(String src, String out) {
        String r = out;
        String open = "<style:master-page ";
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int gt = tagEnd(src, i);
            if (gt < 0) {
                break;
            }
            String tag = src.substring(i, gt + 1);
            String name = attrValue(tag, "style:name");
            String dp = attrValue(tag, "draw:style-name");
            if (name == null || dp == null || dp.indexOf('"') >= 0) {
                continue;
            }
            String style = familyStyle(src, dp, "drawing-page");
            int at = r.indexOf(open + "style:name=\"" + name + "\"");
            int close = r.indexOf("</office:automatic-styles>");
            if (style == null || at < 0 || close < 0 || close > at
                    || familyStyle(r, dp, "drawing-page") != null
                    || style.indexOf("xlink:href") >= 0) {
                continue;
            }
            int end = tagEnd(r, at);
            if (end < 0 || attrValue(r.substring(at, end + 1), "draw:style-name") != null) {
                continue;
            }
            int insert = r.charAt(end - 1) == '/' ? end - 1 : end;
            r = r.substring(0, close) + style + r.substring(close, insert) + " draw:style-name=\""
                    + dp + "\"" + r.substring(insert);
        }
        return r;
    }

    /// `out` with the placeholder frames (`draw:frame` with a `presentation:class`: the title,
    /// outline, date, footer and page number boxes) of each source master page put back on the
    /// written master page of the same name, where that page has no frame of the class, and with
    /// the children of the source page's notes master put into the written one when it is empty.
    /// The reader takes only the boxes' positions from those frames and nothing else of them, so
    /// nothing can have edited what comes back. Decoration shapes are never carried: the reader
    /// puts those on every slide, where the writer writes them, and a second copy on the master
    /// would draw twice. An element naming a style the written part does not define stays out.
    public static String masterFurniture(String src, String out) {
        String r = out;
        String open = "<style:master-page ";
        int ms = src.indexOf("<office:master-styles");
        if (ms < 0) {
            return r;
        }
        for (int i = src.indexOf(open, ms); i >= 0; i = src.indexOf(open, i + 1)) {
            int[] span = elementSpan(src, i);
            int gt = tagEnd(src, i);
            if (span == null || gt < 0) {
                break;
            }
            i = span[1] - 1;
            if (src.charAt(gt - 1) == '/') {
                continue;
            }
            String name = attrValue(src.substring(span[0], gt + 1), "style:name");
            int at = name == null ? -1 : r.indexOf(open + "style:name=\"" + name + "\"");
            int wgt = at < 0 ? -1 : tagEnd(r, at);
            int[] wspan = at < 0 ? null : elementSpan(r, at);
            if (wspan == null || wgt < 0 || r.charAt(wgt - 1) == '/') {
                continue;
            }
            String written = r.substring(wspan[0], wspan[1]);
            StringBuilder frames = new StringBuilder();
            String notes = null;
            int k = gt + 1;
            while (k < span[1]) {
                int lt = src.indexOf('<', k);
                if (lt < 0 || lt >= span[1] || src.startsWith("</", lt)) {
                    break;
                }
                int[] c = elementSpan(src, lt);
                if (c == null) {
                    break;
                }
                k = c[1];
                String child = src.substring(c[0], c[1]);
                String tag = child.substring(0, tagEnd(child, 0) + 1);
                if (child.startsWith("<draw:frame ")) {
                    String cls = attrValue(tag, "presentation:class");
                    if (cls != null && written.indexOf("presentation:class=\"" + cls + "\"") < 0
                            && stylesDefined(child, r)) {
                        frames.append(child);
                    }
                } else if (child.startsWith("<presentation:notes") && tag.charAt(tag.length() - 2) != '/'
                        && stylesDefined(child, r)) {
                    notes = child.substring(tag.length(), child.length() - "</presentation:notes>".length());
                }
            }
            String grown = written;
            if (notes != null) {
                int n = grown.indexOf("<presentation:notes");
                int ngt = n < 0 ? -1 : tagEnd(grown, n);
                if (ngt > 0 && grown.charAt(ngt - 1) == '/') {
                    grown = grown.substring(0, ngt - 1) + ">" + notes + "</presentation:notes>"
                            + grown.substring(ngt + 1);
                }
            }
            if (frames.length() > 0) {
                int n = grown.indexOf("<presentation:notes");
                int ins = n >= 0 ? n : grown.lastIndexOf("</style:master-page>");
                grown = grown.substring(0, ins) + frames + grown.substring(ins);
            }
            if (!grown.equals(written)) {
                r = r.substring(0, wspan[0]) + grown + r.substring(wspan[1]);
            }
        }
        return r;
    }

    // true when every style an element names is defined in `xml`
    private static boolean stylesDefined(String element, String xml) {
        String[] refs = {"draw:style-name", "presentation:style-name", "draw:text-style-name",
            "text:style-name"};
        for (String ref : refs) {
            for (String v : attrValues(element, ref)) {
                if (xml.indexOf(" style:name=\"" + v + "\"") < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /// `out` with the theme (`loext:theme`, its named colors) each source master page of a
    /// presentation carried put back as the first child of the written master page of the same
    /// name, when that page has none and the written part declares the prefix. A presentation's
    /// model holds no OpenDocument theme, so nothing can have edited it.
    public static String masterThemes(String src, String out) {
        String r = out;
        String open = "<style:master-page ";
        if (r.indexOf("xmlns:loext=") < 0) {
            return r;
        }
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int gt = tagEnd(src, i);
            if (gt < 0) {
                break;
            }
            if (src.charAt(gt - 1) == '/' || !src.startsWith("<loext:theme ", gt + 1)) {
                continue;
            }
            int end = src.indexOf("</loext:theme>", gt);
            int close = src.indexOf("</style:master-page>", gt);
            if (end < 0 || close < 0 || end > close) {
                continue;
            }
            String theme = src.substring(gt + 1, end + "</loext:theme>".length());
            String name = attrValue(src.substring(i, gt + 1), "style:name");
            if (name == null || name.indexOf('"') >= 0) {
                continue;
            }
            int at = r.indexOf(open + "style:name=\"" + name + "\"");
            if (at < 0) {
                continue;
            }
            int wgt = tagEnd(r, at);
            if (wgt < 0 || r.startsWith("<loext:theme", wgt + 1)) {
                continue;
            }
            if (r.charAt(wgt - 1) == '/') {
                r = r.substring(0, wgt - 1) + ">" + theme + "</style:master-page>"
                        + r.substring(wgt + 1);
            } else {
                r = r.substring(0, wgt + 1) + theme + r.substring(wgt + 1);
            }
        }
        return r;
    }

    /// `out` with every master page of a text document's source that the writer did not write
    /// put back, whole: the model keeps the master pages its sections start, so a page style no
    /// paragraph used yet (a "First Page" or a front-matter style with its own footer and page
    /// number) would be dropped with its header and footer. The automatic styles such a page
    /// names (its page layout, the paragraph and text styles of its header and footer) come with
    /// it; one whose name the written part already gives a different style is renamed. Nothing in
    /// the written body names a page that is put back, so it changes no page that is shown.
    private static String textMasterPages(String src, String out) {
        int srcAuto = src.indexOf("<office:automatic-styles");
        int srcAutoEnd = src.indexOf("</office:automatic-styles>");
        int close = out.indexOf("</office:master-styles>");
        int autoClose = out.indexOf("</office:automatic-styles>");
        if (close < 0 || autoClose < 0 || autoClose > close) {
            return out;
        }
        StringBuilder pages = new StringBuilder();
        StringBuilder styles = new StringBuilder();
        Set<String> added = new HashSet<String>();
        String open = "<style:master-page ";
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int[] span = elementSpan(src, i);
            if (span == null) {
                break;
            }
            String page = src.substring(span[0], span[1]);
            String name = attrValue(page, "style:name");
            if (name == null || out.indexOf(open + "style:name=\"" + name + "\"") >= 0) {
                i = span[1] - 1;
                continue;
            }
            String[] refs = {"style:page-layout-name", "text:style-name", "draw:style-name",
                "style:data-style-name"};
            for (String ref : refs) {
                for (String v : attrValues(page, ref)) {
                    String def = srcAuto < 0 || srcAutoEnd < 0 ? null
                            : namedElement(src, srcAuto, srcAutoEnd, v);
                    String have = namedElement(out, 0, autoClose, v);
                    if (def == null || def.equals(have) || added.contains(v)) {
                        continue;
                    }
                    if (have != null) {
                        String fresh = v + "_m";
                        for (int k = 2; out.indexOf("style:name=\"" + fresh + "\"") >= 0
                                || added.contains(fresh); k++) {
                            fresh = v + "_m" + k;
                        }
                        String mark = ref + "=\"" + v + "\"";
                        page = rename(page, mark, ref + "=\"" + fresh + "\"");
                        def = rename(def, "style:name=\"" + v + "\"", "style:name=\"" + fresh + "\"");
                        added.add(fresh);
                    } else {
                        added.add(v);
                    }
                    styles.append(def);
                }
            }
            pages.append(page);
            i = span[1] - 1;
        }
        if (pages.length() == 0) {
            return out;
        }
        return out.substring(0, autoClose) + styles + out.substring(autoClose, close) + pages
                + out.substring(close);
    }

    /// `out` with the hidden headers and footers of each source master page put back on the
    /// written master page of the same name: a `style:header-first` (or any other header or
    /// footer, in either namespace) with `style:display="false"` shows nothing, so the model
    /// never reads it, but it still holds what LibreOffice shows once the page style turns it on
    /// (a first-page header with a "DRAFT" watermark shape). It goes back exactly as it was
    /// read, with the automatic styles it names, and only where the written page has no element
    /// of that name: a header the model wrote is the edited one and is never doubled or replaced.
    private static String textHiddenFurniture(String src, String out) {
        int srcAuto = src.indexOf("<office:automatic-styles");
        int srcAutoEnd = src.indexOf("</office:automatic-styles>");
        int ms = src.indexOf("<office:master-styles");
        if (ms < 0 || srcAuto < 0 || srcAutoEnd < 0 || src.indexOf("style:display=\"false\"", ms) < 0) {
            return out;
        }
        String r = out;
        StringBuilder styles = new StringBuilder();
        Set<String> added = new HashSet<String>();
        String open = "<style:master-page ";
        for (int i = src.indexOf(open, ms); i >= 0; i = src.indexOf(open, i + 1)) {
            int[] span = elementSpan(src, i);
            if (span == null) {
                break;
            }
            String page = src.substring(span[0], span[1]);
            i = span[1] - 1;
            String name = attrValue(page.substring(0, tagEnd(page, 0) + 1), "style:name");
            int at = name == null ? -1 : r.indexOf(open + "style:name=\"" + name + "\"");
            if (at < 0) {
                continue;
            }
            int[] wspan = elementSpan(r, at);
            if (wspan == null || r.charAt(tagEnd(r, at) - 1) == '/') {
                continue;
            }
            String written = r.substring(wspan[0], wspan[1]);
            String grown = written;
            for (int k = page.indexOf('<', 1); k >= 0; k = page.indexOf('<', k + 1)) {
                String q = furnitureName(page, k);
                if (q == null) {
                    continue;
                }
                int[] fs = elementSpan(page, k);
                if (fs == null) {
                    break;
                }
                String el = page.substring(fs[0], fs[1]);
                k = fs[1] - 1;
                String tag = el.substring(0, tagEnd(el, 0) + 1);
                if (!"false".equals(attrValue(tag, "style:display")) || grown.indexOf("<" + q) >= 0
                        || (q.startsWith("loext:") && r.indexOf("xmlns:loext=") < 0)) {
                    continue;
                }
                String[] refs = {"text:style-name", "draw:style-name", "draw:text-style-name",
                    "style:data-style-name", "text:cond-style-name"};
                for (String ref : refs) {
                    for (String v : attrValues(el, ref)) {
                        String def = namedElement(src, srcAuto, srcAutoEnd, v);
                        int autoClose = r.indexOf("</office:automatic-styles>");
                        String have = autoClose < 0 ? null : namedElement(r, 0, autoClose, v);
                        if (def == null || def.equals(have) || added.contains(v)) {
                            continue;
                        }
                        if (have != null) {
                            String fresh = v + "_h";
                            for (int n = 2; r.indexOf("style:name=\"" + fresh + "\"") >= 0
                                    || added.contains(fresh); n++) {
                                fresh = v + "_h" + n;
                            }
                            el = rename(el, ref + "=\"" + v + "\"", ref + "=\"" + fresh + "\"");
                            def = rename(def, "style:name=\"" + v + "\"", "style:name=\"" + fresh + "\"");
                            added.add(fresh);
                        } else {
                            added.add(v);
                        }
                        styles.append(def);
                    }
                }
                grown = insertFurniture(grown, q, el);
            }
            if (!grown.equals(written)) {
                r = r.substring(0, wspan[0]) + grown + r.substring(wspan[1]);
            }
        }
        int autoClose = r.indexOf("</office:automatic-styles>");
        if (styles.length() == 0 || autoClose < 0) {
            return r;
        }
        return r.substring(0, autoClose) + styles + r.substring(autoClose);
    }

    /// The qualified name of a header or footer element starting at `lt` of a master page, or
    /// null for anything else.
    private static String furnitureName(String page, int lt) {
        String[] names = {"header", "header-left", "header-first", "footer", "footer-left",
            "footer-first"};
        String[] prefixes = {"style:", "loext:"};
        for (String p : prefixes) {
            for (String n : names) {
                String q = p + n;
                int end = lt + 1 + q.length();
                if (page.startsWith(q, lt + 1) && end < page.length()
                        && (page.charAt(end) == ' ' || page.charAt(end) == '>' || page.charAt(end) == '/')) {
                    return q;
                }
            }
        }
        return null;
    }

    /// `page`, a written master page, with `el` (a header or footer named `q`) inserted where
    /// the schema orders it: header, header-left, header-first, footer, footer-left,
    /// footer-first, then anything else.
    private static String insertFurniture(String page, String q, String el) {
        String local = q.substring(q.indexOf(':') + 1);
        String[] order = {"header", "header-left", "header-first", "footer", "footer-left",
            "footer-first"};
        int rank = 0;
        while (!order[rank].equals(local)) {
            rank++;
        }
        int gt = tagEnd(page, 0);
        int at = page.lastIndexOf("</style:master-page>");
        for (int k = page.indexOf('<', gt + 1); k >= 0 && k < at; k = page.indexOf('<', k + 1)) {
            if (page.charAt(k + 1) == '/') {
                continue;
            }
            String other = furnitureName(page, k);
            int ok = -1;
            for (int o = 0; other != null && o < order.length; o++) {
                if (order[o].equals(other.substring(other.indexOf(':') + 1))) {
                    ok = o;
                }
            }
            if (ok < 0 || ok > rank) {
                at = k;
                break;
            }
            int[] sp = elementSpan(page, k);
            if (sp == null) {
                break;
            }
            k = sp[1] - 1;
        }
        return page.substring(0, at) + el + page.substring(at);
    }

    /// `s` with every `from` replaced by `to`.
    private static String rename(String s, String from, String to) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        int last = 0;
        for (int k = s.indexOf(from); k >= 0; k = s.indexOf(from, last)) {
            b.append(s, last, k).append(to);
            last = k + from.length();
        }
        return b.append(s, last, s.length()).toString();
    }

    /// The whole element in `[from, to)` of `xml` whose `style:name` is `name`, or null.
    private static String namedElement(String xml, int from, int to, String name) {
        String mark = " style:name=\"" + name + "\"";
        int lt = -1;
        for (int k = xml.indexOf(mark, from); lt < 0 && k >= 0 && k < to; k = xml.indexOf(mark, k + 1)) {
            int open = xml.lastIndexOf('<', k);
            if (open >= from && xml.indexOf('>', open) >= k) {
                lt = open;
            }
        }
        int[] span = lt < 0 ? null : elementSpan(xml, lt);
        return span == null || span[1] > to ? null : xml.substring(span[0], span[1]);
    }

    /// The data styles (number, currency, percentage, date, time, boolean and text formats) of
    /// a text document's common styles that the written styles part lacks, put back as they
    /// were: a format no field uses yet is still one the next field can pick. One whose name the
    /// written part already has is left as written. `out` unchanged when it binds no `number`
    /// prefix or has no common styles to add them to.
    static String textDataStyles(String src, String out) {
        return textDataStyles(src, out, "office:styles");
    }

    /// [#textDataStyles(String, String)] for the data styles of the parent element `container`
    /// (`office:styles` of the styles part, `office:automatic-styles` of the content part).
    static String textDataStyles(String src, String out, String container) {
        int from = src.indexOf("<" + container);
        int to = from < 0 ? -1 : src.indexOf("</" + container + ">", from);
        int close = out.indexOf("</" + container + ">");
        if (to < 0 || close < 0 || out.indexOf("xmlns:number=") < 0) {
            return out;
        }
        String[] kinds = {"<number:number-style ", "<number:currency-style ",
            "<number:percentage-style ", "<number:date-style ", "<number:time-style ",
            "<number:boolean-style ", "<number:text-style "};
        StringBuilder add = new StringBuilder();
        for (String open : kinds) {
            for (int i = src.indexOf(open, from); i >= 0 && i < to; i = src.indexOf(open, i + 1)) {
                int[] span = elementSpan(src, i);
                if (span == null || span[1] > to) {
                    break;
                }
                String def = src.substring(span[0], span[1]);
                String name = attrValue(def, "style:name");
                if (name != null && out.indexOf("style:name=\"" + name + "\"") < 0
                        && add.indexOf("style:name=\"" + name + "\"") < 0) {
                    add.append(def);
                }
                i = span[1] - 1;
            }
        }
        if (add.length() == 0) {
            return out;
        }
        return out.substring(0, close) + add + out.substring(close);
    }

    /// The `[start, end)` of the element whose start tag opens at `lt`, or null. The element's
    /// own name is not nested inside it (true of the style and master page elements).
    private static int[] elementSpan(String xml, int lt) {
        int gt = tagEnd(xml, lt);
        if (gt < 0) {
            return null;
        }
        if (xml.charAt(gt - 1) == '/') {
            return new int[] {lt, gt + 1};
        }
        int sp = lt + 1;
        while (sp < gt && xml.charAt(sp) != ' ' && xml.charAt(sp) != '>' && xml.charAt(sp) != '/') {
            sp++;
        }
        String end = "</" + xml.substring(lt + 1, sp) + ">";
        int e = xml.indexOf(end, gt);
        return e < 0 ? null : new int[] {lt, e + end.length()};
    }

    /// The `style:style` of `family` named `name` in `xml`, whole, or null.
    private static String familyStyle(String xml, String name, String family) {
        String mark = "<style:style style:name=\"" + name + "\" style:family=\"" + family + "\"";
        int at = xml.indexOf(mark);
        if (at < 0) {
            return null;
        }
        int gt = tagEnd(xml, at);
        if (gt < 0) {
            return null;
        }
        if (xml.charAt(gt - 1) == '/') {
            return xml.substring(at, gt + 1);
        }
        int end = xml.indexOf("</style:style>", gt);
        return end < 0 ? null : xml.substring(at, end + "</style:style>".length());
    }

    /// Parts whose source children the writer does not represent are put back into what it
    /// wrote, as `{content type suffix, known local names, descend paths}`; known names are the
    /// writer's own (an absence may be an edit) or would be stale (save stamps, references to
    /// regenerated parts). See [RawXml#merge(String, String, String[], String[])].
    private static final String[][][] MERGE = {
        {{"core-properties+xml"}, {"title", "modified", "revision", "lastModifiedBy",
                "lastPrinted"}, {}},
        {{"wordprocessingml.settings+xml"}, {"trackRevisions", "documentProtection",
                "evenAndOddHeaders", "defaultTabStop", "autoHyphenation", "characterSpacingControl",
                "compat", "rsids", "attachedTemplate", "mailMerge",
                // (w:mailMerge is put back by #mailMerge, which knows when it is safe)
                // (w:view is put back: the writer never writes the view the file opens in)
                "documentType", "writeProtection", "zoom", "proofState"}, {}},
        // a style keeps only its name, font, size, color, bold, italic and underline (see
        // StyleDef), so every other property of it was never edited: only what the writer
        // derives from the model, and what names another style or a list, stays out. A style
        // the writer left out is one the model never held, so it comes back whole
        {{"wordprocessingml.styles+xml"}, {"rStyle", "rFonts", "b", "i", "u", "color", "sz",
                "vertAlign", "pStyle", "keepNext", "numPr", "outlineLvl", "latentStyles", "name", "basedOn", "next", "link", "qFormat", "pPr", "rPr",
                "tblPr", "tblStylePr", "tblBorders", "tblW", "tblLook", "tcPr", "tcBorders",
                "tcMar", "tcW", "vAlign", "trPr", "trHeight", "tblHeader"},
                {"w:docDefaults/w:rPrDefault/w:rPr", "w:docDefaults/w:pPrDefault/w:pPr", "*w:style",
                    "*w:style/w:pPr", "*w:style/w:rPr", "*w:style/w:tblPr"}},
        {{"wordprocessingml.document.main+xml"}, {"cols", "docGrid", "pgSz", "pgMar",
                "pgNumType", "lnNumType", "vAlign", "titlePg", "bidi", "rtlGutter", "type", "pgBorders",
                "headerReference", "footerReference", "sectPrChange"},
                {"w:body/w:sectPr$"}},
        // ODF: the style and meta parts; content.xml declarations at the head of the text
        // (a named list style is put back: the model keeps only the formats the text uses)
        {{"styles.xml"}, {"style", "page-layout", "master-page",
                "page-layout-properties", "text-properties", "paragraph-properties",
                "table-properties",
                "font-face", "number-style", "date-style", "time-style", "currency-style",
                "percentage-style", "boolean-style", "text-style", "header", "footer",
                "header-first", "footer-first", "header-left", "footer-left"},
                {"office:styles", "office:automatic-styles", "*office:automatic-styles/style:page-layout",
                    "*office:automatic-styles/style:page-layout/style:page-layout-properties",
                    "*office:automatic-styles/style:page-layout/style:header-style",
                    "*office:automatic-styles/style:page-layout/style:footer-style",
                    "office:styles/*style:default-style"}},
        // ODT styles.xml: as the row above, and the children of each common style and of its
        // paragraph properties the writer did not write (tab stops, a background picture,
        // graphic properties) come back, and so does a style the writer left out (the model
        // keeps only the styles the text uses; the rest are the document's style catalogue),
        // and the paragraph properties of a style the writer wrote none for (a style's model
        // holds only its font, so nothing an edit removed lives there).
        // A text document only: a spreadsheet cell style's conditions must not return once
        // the user removed them
        {{"text-styles.xml"}, {"page-layout", "master-page",
                "page-layout-properties", "text-properties",
                "table-properties",
                "font-face", "number-style", "date-style", "time-style", "currency-style",
                "percentage-style", "boolean-style", "text-style", "header", "footer",
                "header-first", "footer-first", "header-left", "footer-left"},
                {"office:styles", "office:automatic-styles", "*office:automatic-styles/style:page-layout",
                    "*office:automatic-styles/style:page-layout/style:page-layout-properties",
                    "*office:automatic-styles/style:page-layout/style:header-style",
                    "*office:automatic-styles/style:page-layout/style:footer-style",
                    "office:styles/*style:default-style", "office:styles/*style:style",
                    // the writer's default style now states widow control in paragraph
                    // properties of its own, so the source's children there (a background
                    // picture, tab stops), which the model never edits, come back by name
                    "office:styles/*style:default-style/style:paragraph-properties",
                    "office:styles/*style:style/style:paragraph-properties"}},
        // ODP styles.xml: as above, and the master pages and the handout master, which the
        // presentation model never holds, come back with whatever else the master styles keep
        // The model holds no named style of a deck: the writer emits a fixed catalogue, so a
        // source style it did not write (and a list style nested in graphic properties, the
        // children of a style it did) was never edited and comes back
        {{"presentation-styles.xml"}, {"page-layout",
                "page-layout-properties", "text-properties",
                "table-properties",
                "font-face", "number-style", "date-style", "time-style", "currency-style",
                "percentage-style", "boolean-style", "text-style", "header", "footer",
                "header-first", "footer-first", "header-left", "footer-left"},
                {"office:styles", "office:automatic-styles", "office:master-styles",
                    "office:styles/*style:default-style", "office:styles/*style:style",
                    "office:styles/*style:default-style/style:paragraph-properties",
                    "office:styles/*style:style/style:graphic-properties",
                    "office:styles/*style:style/style:paragraph-properties"}},
        // ODP content.xml: the deck's slide-show settings, which the model does not hold
        {{"presentation-content.xml"}, {"page", "font-face", "style", "list-style",
                "automatic-styles", "body"}, {"office:body/office:presentation"}},
        {{"meta.xml"}, {"title", "editing-cycles", "editing-duration", "document-statistic",
                "generator", "date", "user-defined"}, {"office:meta"}},
        {{"content.xml"}, {"p", "h", "list", "table", "section", "table-of-content", "frame",
                "soft-page-break", "bookmark", "illustration-index", "alphabetical-index",
                "bibliography", "user-index", "object-index", "table-index", "page",
                "table:table", "tracked-changes", "font-face", "style", "list-style", "shapes",
                "custom-shape", "rect", "line", "ellipse", "g", "connector", "image",
                "named-expressions", "database-ranges", "data-pilot-tables", "calculation-settings",
                "content-validations", "label-ranges", "presentation", "settings"},
                {"office:body/office:text", "office:body/office:spreadsheet"}},
    };

    /// The second merge pass, for the parts of [#ORDERED]: a worksheet is paired with the
    /// source sheet of the same name and merged only then, so a sheet added in place of a
    /// deleted one takes nothing of it.
    private static void mergeOrdered(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved,
            Map<String, String> srcOverrides, Map<String, String> srcDefaults,
            Map<String, String> outOv, Map<String, String> outDef, List<String> slideSources) {
        Map<String, String> pairs = pairs(src, out, srcMain, outMain, slideSources);
        Set<String> before = new HashSet<String>(moved.keySet());
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String type = typeOf(e.getKey(), outOv, outDef);
            String from = pairs.get(e.getKey());
            if (type == null || ordered(type) == null
                    || (from == null && (type.endsWith(".worksheet+xml")
                            || type.endsWith(".slide+xml")))) {
                continue;
            }
            if (from == null) {
                from = e.getKey();
            }
            if (src.get(from) != null && (type.equals(typeOf(from, srcOverrides, srcDefaults))
                    || sameMainKind(from, e.getKey(), srcMain, outMain, type,
                    typeOf(from, srcOverrides, srcDefaults)))) {
                byte[] merged = mergeOrderedPart(type, src, out, from, e.getKey(), result,
                        carried, moved, srcMain, outMain);
                if (merged != null) {
                    result.put(e.getKey(), merged);
                }
            }
        }
        customShows(src, srcMain, outMain, result, pairs);
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    private static String[][] ordered(String type) {
        for (String[][] c : ORDERED) {
            for (String t : c[0]) {
                if (type.endsWith("." + t)) {
                    return c;
                }
            }
        }
        return null;
    }

    /// Stands for a slide master id the source left out, until one is numbered.
    private static final String MISSING_ID = "cn1-missing-id";

    /// A presentation keeps its source slide masters, with their layouts and themes: the writer
    /// makes one blank master of its own, and folds what a slide shows of its layout into the
    /// slide, between `cn1-inherited` comments, after a `cn1-layout` comment naming the layout.
    /// A slide whose layout is among the carried ones refers to it again and those copies go;
    /// any other keeps the writer's layout and its copies. The comments go either way.
    private static void deck(Map<String, byte[]> src, Map<String, byte[]> out, String srcMain,
            String outMain, Map<String, byte[]> result, Map<String, byte[]> carried,
            Map<String, String> moved, Map<String, String> srcOverrides,
            Map<String, String> srcDefaults, Map<String, String> outOv, Map<String, String> outDef) {
        String mainType = outMain == null ? null : typeOf(outMain, outOv, outDef);
        if (srcMain == null || mainType == null || mainType.indexOf("presentationml") < 0
                || !mainType.endsWith(".main+xml")) {
            return;
        }
        // the show settings and the view state have no model; the writer's are defaults, so
        // the source's stand when they refer to no other part
        String[] kept = {"/presProps", "/viewProps", "/tableStyles"};
        for (String k : kept) {
            String from = related(src, srcMain, k);
            String to = related(out, outMain, k);
            if (from != null && to != null && src.get(relsOf(from)) == null
                    && str(src.get(from)).indexOf("r:id=") < 0) {
                result.put(to, src.get(from));
            }
        }
        Set<String> before = new HashSet<String>(moved.keySet());
        Map<String, String> layouts = new HashMap<String, String>();
        StringBuilder masterRels = new StringBuilder();
        StringBuilder masterIds = new StringBuilder();
        long max = 2147483647L;
        String srcPres = str(src.get(srcMain));
        Map<String, String> masterIdOf = new HashMap<String, String>();
        for (Map<String, String> id : rawTags(srcPres, "<p:sldMasterId ")) {
            max = Math.max(max, number(id.get("id")));
            masterIdOf.put(id.get("r:id"), id.get("id"));
        }
        int n = 1;
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            String type = r.get("Type");
            if (type == null || !type.endsWith("/slideMaster") || r.get("Target") == null) {
                continue;
            }
            String path = ZipParts.resolve(srcMain, r.get("Target"));
            String rid = r.get("Id");
            if (!src.containsKey(path) || rid == null || srcPres.indexOf("\"" + rid + "\"") < 0) {
                continue;
            }
            String placed = moved.get(path);
            if (placed == null) {
                placed = carryPart(src, out, path, carried, moved);
            }
            for (Map<String, String> id : rawTags(str(src.get(path)), "<p:sldLayoutId ")) {
                max = Math.max(max, number(id.get("id")));
            }
            // the id is optional in a source (a Mac PowerPoint save leaves it out); one is
            // numbered past every id of the source once they are all known
            String masterId = masterIdOf.get(rid);
            if (masterId == null) {
                masterId = MISSING_ID;
            }
            masterRels.append("<Relationship Id=\"rIdCn1M").append(n).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"/").append(attr(placed)).append("\"/>");
            masterIds.append("<p:sldMasterId id=\"").append(masterId).append("\" r:id=\"rIdCn1M")
                    .append(n++).append("\"/>");
            for (Map<String, String> lr : tags(src.get(relsOf(path)), "Relationship")) {
                String lt = lr.get("Type");
                if (lt != null && lt.endsWith("/slideLayout") && lr.get("Target") != null) {
                    String lp = ZipParts.resolve(path, lr.get("Target"));
                    String name = cSldName(src.get(lp));
                    if (name != null && moved.get(lp) != null) {
                        String key = encode(unescape(name));
                        // a name two layouts share says nothing
                        layouts.put(key, layouts.containsKey(key) ? "" : moved.get(lp));
                    }
                }
            }
        }
        String pres = str(result.get(outMain));
        if (masterIds.length() == 0 || pres.indexOf("</p:sldMasterIdLst>") < 0
                || pres.indexOf("<p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>") < 0) {
            for (Map.Entry<String, byte[]> e : out.entrySet()) {
                if (e.getKey().endsWith(".xml") && e.getKey().indexOf("slides/") >= 0) {
                    result.put(e.getKey(), utf8(layoutSlide(str(result.get(e.getKey())), false)));
                }
            }
            return;
        }
        // the writer's own master and layout, renumbered past every id of the source; a
        // source master that had no id takes the next ones
        String ids = masterIds.toString();
        long next = max + 3;
        for (int at = ids.indexOf(MISSING_ID); at >= 0; at = ids.indexOf(MISSING_ID)) {
            ids = ids.substring(0, at) + (next++) + ids.substring(at + MISSING_ID.length());
        }
        String ownMaster = ZipParts.resolve(outMain, "slideMasters/slideMaster1.xml");
        pres = replaceOnce(pres, "<p:sldMasterId id=\"2147483648\"", "<p:sldMasterId id=\""
                + (max + 1) + "\"");
        pres = replaceOnce(pres, "</p:sldMasterIdLst>", ids + "</p:sldMasterIdLst>");
        result.put(outMain, utf8(pres));
        if (result.get(ownMaster) != null) {
            result.put(ownMaster, utf8(replaceOnce(str(result.get(ownMaster)),
                    "<p:sldLayoutId id=\"2147483649\"", "<p:sldLayoutId id=\"" + (max + 2) + "\"")));
        }
        String presRels = relsOf(outMain);
        result.put(presRels, insertBefore(result.get(presRels), RELS_END, masterRels));
        editedTheme(src, out, srcMain, ownMaster, carried, moved);
        // the layout of the source slide at the same place, which settles a shared name
        List<String> srcSlides = slideOrder(src, srcMain);
        List<String> outSlides = slideOrder(out, outMain);
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String slide = e.getKey();
            if (!slide.endsWith(".xml") || slide.indexOf("slides/") < 0) {
                continue;
            }
            String s = str(result.get(slide));
            int at = s.indexOf("<!--cn1-layout ");
            String key = at < 0 ? null
                    : s.substring(at + 15, Math.max(at + 15, s.indexOf("-->", at)));
            String layout = key == null ? null : layouts.get(key);
            int place = outSlides.indexOf(slide);
            if (key != null && place >= 0 && place < srcSlides.size()) {
                String same = sourceLayout(src, srcSlides.get(place));
                if (same != null && moved.get(same) != null) {
                    String name = cSldName(src.get(same));
                    if (name != null && key.equals(encode(unescape(name)))) {
                        layout = moved.get(same);
                    }
                }
            }
            if (layout != null && layout.length() == 0) {
                layout = null;
            }
            byte[] rels = result.get(relsOf(slide));
            if (layout != null && rels != null) {
                String r = str(rels);
                // the writer's layout the slide refers to: its blank one, or one of the deck's
                // own that the slide was read with
                int t = r.indexOf("slideLayouts/slideLayout");
                int end = t < 0 ? -1 : r.indexOf(".xml\"", t);
                int q = t < 0 ? -1 : r.lastIndexOf('"', t);
                if (q >= 0 && end > t) {
                    result.put(relsOf(slide), utf8(r.substring(0, q + 1) + "/" + attr(layout)
                            + r.substring(end + 4)));
                    result.put(slide, utf8(layoutSlide(s, true)));
                    continue;
                }
            }
            result.put(slide, utf8(layoutSlide(s, false)));
        }
        StringBuilder types = new StringBuilder();
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null && !before.contains(e.getKey())) {
                types.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        if (types.length() > 0) {
            result.put(CT, insertBefore(result.get(CT), "</Types>", types));
        }
    }

    /// The part `owner` relates to by a relationship type ending in `type`, or null.
    private static String related(Map<String, byte[]> parts, String owner, String type) {
        for (Map<String, String> r : tags(parts.get(relsOf(owner)), "Relationship")) {
            String t = r.get("Type");
            if (t != null && t.endsWith(type) && r.get("Target") != null
                    && !"External".equals(r.get("TargetMode"))) {
                String p = ZipParts.resolve(owner, r.get("Target"));
                return parts.containsKey(p) ? p : null;
            }
        }
        return null;
    }

    /// Puts the writer's theme in place of the carried source theme the deck was read with,
    /// when the two differ. The writer writes that part back byte for byte unless the theme
    /// was edited, so a difference is an edit, and it must win over the source's copy. A theme
    /// with relationships of its own is never given to the writer as it was, so nothing tells
    /// an edit of it; its copy stays.
    private static void editedTheme(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String ownMaster, Map<String, byte[]> carried,
            Map<String, String> moved) {
        String theme = related(src, srcMain, "/theme");
        if (theme == null) {
            List<String> slides = slideOrder(src, srcMain);
            String layout = slides.isEmpty() ? null : related(src, slides.get(0), "/slideLayout");
            String master = layout == null ? null : related(src, layout, "/slideMaster");
            theme = master == null ? null : related(src, master, "/theme");
        }
        String own = related(out, ownMaster, "/theme");
        if (theme == null || own == null || src.containsKey(relsOf(theme))) {
            return;
        }
        byte[] made = out.get(own);
        String was = str(src.get(theme));
        if (made == null || was.indexOf("clrScheme") < 0 || was.indexOf("fontScheme") < 0
                || java.util.Arrays.equals(made, src.get(theme))) {
            return;
        }
        String copy = moved.get(theme);
        if (copy != null && carried.containsKey(copy)) {
            carried.put(copy, made);
        }
    }

    /// The name of the first common slide data of a slide, layout or master part, or null.
    private static String cSldName(byte[] part) {
        List<Map<String, String>> c = tags(part, "cSld");
        return c.isEmpty() ? null : c.get(0).get("name");
    }

    /// The slide parts of a presentation in show order.
    private static List<String> slideOrder(Map<String, byte[]> parts, String main) {
        Map<String, String> ids = new HashMap<String, String>();
        for (Map<String, String> r : tags(parts.get(relsOf(main)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null) {
                ids.put(r.get("Id"), ZipParts.resolve(main, r.get("Target")));
            }
        }
        List<String> r = new ArrayList<String>();
        for (Map<String, String> t : rawTags(str(parts.get(main)), "<p:sldId ")) {
            String path = ids.get(t.get("r:id"));
            if (path != null) {
                r.add(path);
            }
        }
        return r;
    }

    private static String sourceLayout(Map<String, byte[]> src, String slide) {
        for (Map<String, String> r : tags(src.get(relsOf(slide)), "Relationship")) {
            String t = r.get("Type");
            if (t != null && t.endsWith("/slideLayout") && r.get("Target") != null) {
                return ZipParts.resolve(slide, r.get("Target"));
            }
        }
        return null;
    }

    /// A written slide without the comments the writer marked it with, and without the
    /// elements it took from its layout when `drop`.
    private static String layoutSlide(String s, boolean drop) {
        int at = s.indexOf("<!--cn1-layout ");
        if (at >= 0) {
            int end = s.indexOf("-->", at);
            s = end < 0 ? s : s.substring(0, at) + s.substring(end + 3);
        }
        int open = s.indexOf("<!--cn1-inherited-->");
        while (open >= 0) {
            int close = s.indexOf("<!--/cn1-inherited-->", open);
            if (close < 0) {
                break;
            }
            s = drop ? s.substring(0, open) + s.substring(close + 21)
                    : s.substring(0, open) + s.substring(open + 20, close) + s.substring(close + 21);
            open = s.indexOf("<!--cn1-inherited-->", open);
        }
        return s;
    }

    /// The attributes, prefixes kept, of every start tag in `xml` that begins with `open`.
    private static List<Map<String, String>> rawTags(String xml, String open) {
        List<Map<String, String>> r = new ArrayList<Map<String, String>>();
        int at = xml.indexOf(open);
        while (at >= 0) {
            int end = tagEnd(xml, at);
            if (end < 0) {
                break;
            }
            Map<String, String> a = new HashMap<String, String>();
            parseTag(xml, at + 1, end, a);
            r.add(a);
            at = xml.indexOf(open, end);
        }
        return r;
    }

    private static long number(String s) {
        if (s == null) {
            return 0;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /// A name the way the presentation writer spells it inside a comment.
    private static String encode(String s) {
        StringBuilder b = new StringBuilder(s.length() * 2);
        String hex = "0123456789abcdef";
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                b.append(c);
            } else {
                b.append('%').append(hex.charAt((c >> 12) & 15)).append(hex.charAt((c >> 8) & 15))
                        .append(hex.charAt((c >> 4) & 15)).append(hex.charAt(c & 15));
            }
        }
        return b.toString();
    }

    /// Parts whose children follow one schema order, merged with
    /// [RawXml#mergeOrdered(String, String, String[], String[])] as
    /// `{content type suffixes, known local names, schema order}`. A child put back that refers
    /// to a relationship takes the part it refers to along.
    private static final String[][][] ORDERED = {
        {{"spreadsheetml.worksheet+xml"}, {"sheetPr", "dimension", "sheetViews", "sheetFormatPr",
                "cols", "sheetData", "sheetProtection", "mergeCells",
                "conditionalFormatting", "dataValidations", "hyperlinks", "drawing",
                "legacyDrawing"},
            {"sheetPr", "dimension", "sheetViews", "sheetFormatPr", "cols", "sheetData",
                "sheetCalcPr", "sheetProtection", "protectedRanges", "scenarios", "autoFilter",
                "sortState", "dataConsolidate", "customSheetViews", "mergeCells", "phoneticPr",
                "conditionalFormatting", "dataValidations", "hyperlinks", "printOptions",
                "pageMargins", "pageSetup", "headerFooter", "rowBreaks", "colBreaks",
                "customProperties", "cellWatches", "ignoredErrors", "smartTags", "drawing",
                "legacyDrawing", "legacyDrawingHF", "drawingHF", "picture", "oleObjects",
                "controls", "webPublishItems", "tableParts", "extLst"}},
        // cellStyles names records of cellStyleXfs, which the writer rewrites
        {{"spreadsheetml.styles+xml"}, {"numFmts", "fonts", "fills", "borders", "cellStyleXfs",
                "cellXfs", "cellStyles"},
            {"numFmts", "fonts", "fills", "borders", "cellStyleXfs", "cellXfs", "cellStyles",
                "dxfs", "tableStyles", "colors", "extLst"}},
        {{"spreadsheetml.sheet.main+xml", "spreadsheetml.template.main+xml",
                "sheet.macroEnabled.main+xml"}, {"fileVersion", "workbookPr", "bookViews",
                "sheets", "definedNames", "calcPr", "externalReferences", "pivotCaches"},
            {"fileVersion", "fileSharing", "workbookPr", "AlternateContent", "revisionPtr",
                "absPath", "workbookProtection", "bookViews", "sheets", "functionGroups",
                "externalReferences", "definedNames", "calcPr", "oleSize", "customWorkbookViews",
                "pivotCaches", "smartTagPr", "smartTagTypes", "webPublishing", "fileRecoveryPr",
                "webPublishObjects", "extLst"}},
        // custom shows list slides by the source's relationship ids
        {{"presentationml.presentation.main+xml", "presentationml.slideshow.main+xml",
                "presentationml.template.main+xml", "presentation.macroEnabled.main+xml"},
            {"sldMasterIdLst", "notesMasterIdLst", "sldIdLst", "sldSz", "notesSz", "custShowLst"},
            {"sldMasterIdLst", "notesMasterIdLst", "handoutMasterIdLst", "sldIdLst", "sldSz",
                "notesSz", "smartTags", "embeddedFontLst", "custShowLst", "photoAlbum",
                "custDataLst", "kinsoku", "defaultTextStyle", "modifyVerifier", "extLst"}},
        // a transition the writer models may sit in an mc:AlternateContent of the source
        {{"presentationml.slide+xml"}, {"cSld", "clrMapOvr", "transition", "timing",
                "AlternateContent"},
            {"cSld", "clrMapOvr", "AlternateContent", "transition", "timing", "extLst"}},
    };

    /// What relationship ids of the source are prefixed with while a part is merged.
    private static final String REF = "Cn1R";

    private static byte[] mergeOrderedPart(String type, Map<String, byte[]> src,
            Map<String, byte[]> out, String srcPath, String outPath, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved, String srcMain,
            String outMain) {
        String[][] m = ordered(type);
        if (m == null) {
            return null;
        }
        String o = str(result.get(outPath));
        String[] known = m[1];
        String s = str(src.get(srcPath));
        if (type.endsWith(".styles+xml") && o.indexOf("<dxf>") >= 0) {
            // the writer numbered the differential formats itself, so table styles pointing
            // into the source's list would point at the wrong ones
            int ts = s.indexOf("tableStyles");
            int end = ts < 0 ? -1 : s.indexOf("tableStyles>", ts + 12);
            if (ts >= 0 && (end < 0 ? s.indexOf("dxfId", ts) >= 0
                    : s.substring(ts, end).indexOf("dxfId") >= 0)) {
                known = append(known, "tableStyles");
            }
        }
        if (type.indexOf("spreadsheetml") >= 0 && type.endsWith("main+xml")) {
            o = printNames(s, o, sheetOrder(src, srcMain), sheetOrder(out, outMain));
        }
        if (type.indexOf("presentationml") >= 0 && type.endsWith("main+xml")) {
            s = sections(s, o);
        }
        Map<String, Map<String, String>> rels = new HashMap<String, Map<String, String>>();
        for (Map<String, String> r : tags(src.get(relsOf(srcPath)), "Relationship")) {
            if (r.get("Id") != null) {
                rels.put(r.get("Id"), r);
            }
        }
        if (type.endsWith(".worksheet+xml")) {
            // the sheet properties the writer has no model for (fit to page, a code name);
            // the tab colour and outline settings are its own, so an edit may have cleared them
            o = viewState(s, o);
            s = sheetExtensions(s, o);
            String[] lists = ownSparklines(s, o);
            s = lists[0];
            o = lists[1];
            boolean cellsMoved = extMoves(o) != null;
            o = withoutExtMark(o);
            String fit = RawXml.element(s, "pageSetUpPr");
            int close = o.indexOf("</sheetPr>");
            if (close >= 0 && fit != null && o.indexOf("<pageSetUpPr") < 0) {
                o = o.substring(0, close) + fit + o.substring(close);
            } else if (o.indexOf("<sheetPr") < 0) {
                s = cut(cut(s, "tabColor"), "outlinePr");
                known = without(known, "sheetPr");
            }
            // charts and shapes the writer does not model; pictures alone are its own, and
            // putting them back would undo deleting them
            // and not once rows or columns moved: the source's anchors name the old cells
            if (o.indexOf("<drawing ") < 0 && !cellsMoved) {
                for (Map<String, String> r : rels.values()) {
                    String t = r.get("Type");
                    byte[] d = t != null && t.endsWith("/drawing") && r.get("Target") != null
                            ? src.get(ZipParts.resolve(srcPath, r.get("Target"))) : null;
                    String ds = d == null ? "" : str(d);
                    // an empty drawing holds nothing an edit could have deleted
                    boolean empty = ds.indexOf("wsDr") >= 0 && nextAnchor(ds, 0) < 0;
                    if (empty || ds.indexOf("graphicFrame") >= 0 || ds.indexOf("<xdr:sp>") >= 0
                            || ds.indexOf("<xdr:sp ") >= 0) {
                        known = without(known, "drawing");
                    }
                }
            }
        }
        if (type.endsWith(".slide+xml")) {
            danglingRefs(src, out, srcPath, outPath, o, rels, result, carried, moved);
            o = shapeExtensions(s, o);
        }
        String merged = RawXml.mergeOrdered(refs(s, rels.keySet()), o, known, m[2]);
        if (merged.equals(o)) {
            return o.equals(str(out.get(outPath))) ? null : utf8(o);
        }
        // the relationships the children put back use, under ids of their own
        StringBuilder extra = new StringBuilder();
        Set<String> used = new HashSet<String>();
        int i = merged.indexOf("=\"" + REF);
        while (i >= 0) {
            int end = merged.indexOf('"', i + 2);
            if (end < 0) {
                break;
            }
            String id = merged.substring(i + 2 + REF.length(), end);
            Map<String, String> r = rels.get(id);
            if (r != null && used.add(id)) {
                String target = r.get("Target");
                boolean external = "External".equals(r.get("TargetMode"));
                if (!external && target != null) {
                    String path = ZipParts.resolve(srcPath, target);
                    if (src.containsKey(path)) {
                        String to = moved.get(path);
                        target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
                    }
                }
                extra.append("<Relationship Id=\"").append(REF).append(attr(id))
                        .append("\" Type=\"").append(attr(r.get("Type"))).append("\" Target=\"")
                        .append(attr(target == null ? "" : target)).append('"');
                if (external) {
                    extra.append(" TargetMode=\"External\"");
                }
                extra.append("/>");
            }
            i = merged.indexOf("=\"" + REF, end);
        }
        if (extra.length() > 0) {
            String rp = relsOf(outPath);
            byte[] cur = result.get(rp);
            result.put(rp, insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur, RELS_END,
                    extra));
        }
        return utf8(merged);
    }

    private static final String X14_CF = "{78C0D931-6437-407d-A8EE-F0AAD7539E65}";
    private static final String X14_DV = "{CCE6A557-97BC-4b89-ADB6-D9C93CAAB3DF}";
    private static final String X14_SPARKLINES = "{05C60535-1F16-4fd2-B633-F4F36F0B64E0}";

    /// `out` without the `cn1-ext` mark the spreadsheet writer leaves before `</worksheet>`.
    static String withoutExtMark(String out) {
        int at = out.indexOf("<!--cn1-ext ");
        while (at >= 0) {
            int end = out.indexOf("-->", at + 4);
            if (end < 0) {
                return out;
            }
            out = out.substring(0, at) + out.substring(end + 3);
            at = out.indexOf("<!--cn1-ext ", at);
        }
        return out;
    }

    /// The moves the writer's `cn1-ext moved` mark in `out` lists, each {1 for rows or 0 for
    /// columns, at, delta} in order; null when the sheet's cells did not move.
    static int[][] extMoves(String out) {
        int at = out.indexOf("<!--cn1-ext moved");
        if (at < 0) {
            return null;
        }
        int end = out.indexOf("-->", at);
        if (end < 0) {
            return null;
        }
        List<int[]> list = new ArrayList<int[]>();
        int i = at + 17;
        while (i < end) {
            while (i < end && out.charAt(i) == ' ') {
                i++;
            }
            int j = i;
            while (j < end && out.charAt(j) != ' ') {
                j++;
            }
            String t = out.substring(i, j);
            int colon = t.indexOf(':');
            if (t.length() > 0 && t.charAt(0) == 'n') {
                i = j;
                continue;
            }
            if (colon > 1 && (t.charAt(0) == 'r' || t.charAt(0) == 'c')) {
                try {
                    int where = Integer.parseInt(t.substring(1, colon));
                    int delta = Integer.parseInt(t.substring(colon + 1));
                    list.add(new int[] {t.charAt(0) == 'r' ? 1 : 0, where, delta});
                } catch (NumberFormatException e) {
                    // a mark this writer did not make: nothing to follow, so nothing is moved
                    return new int[][] {{1, 0, Integer.MIN_VALUE}};
                }
            }
            i = j;
        }
        // a mark naming no move cannot be followed: everything addressed goes
        return list.isEmpty() ? new int[][] {{1, 0, Integer.MIN_VALUE}} : list.toArray(new int[list.size()][]);
    }

    // the sheet name the moved mark of out carries, null for none
    private static String extName(String out) {
        int at = out.indexOf("<!--cn1-ext moved");
        int end = at < 0 ? -1 : out.indexOf("-->", at);
        int n = end < 0 ? -1 : out.indexOf(" n", at);
        if (n < 0 || n > end) {
            return null;
        }
        int e = n + 2;
        while (e < end && out.charAt(e) != ' ') {
            e++;
        }
        if ((e - n) % 2 != 0) {
            return null;
        }
        byte[] b = new byte[(e - n - 2) / 2];
        for (int k = 0; k < b.length; k++) {
            int hi = Character.digit(out.charAt(n + 2 + 2 * k), 16);
            int lo = Character.digit(out.charAt(n + 3 + 2 * k), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            b[k] = (byte) (hi * 16 + lo);
        }
        return str(b);
    }

    // whether the moved mark of out carries the token
    private static boolean extToken(String out, String token) {
        int at = out.indexOf("<!--cn1-ext moved");
        int end = at < 0 ? -1 : out.indexOf("-->", at);
        return end > 0 && out.substring(at, end).indexOf(" " + token) >= 0
                && (out.charAt(out.indexOf(" " + token, at) + token.length() + 1) == ' '
                || out.indexOf(" " + token, at) + token.length() + 1 == end);
    }

    private static boolean unknownMove(int[][] moves) {
        for (int[] m : moves) {
            if (m[2] == Integer.MIN_VALUE) {
                return true;
            }
        }
        return false;
    }

    // the index of a row or column after the moves; -1 when a move removed it
    private static int shiftedIndex(int v, int[][] moves, boolean rows) {
        for (int[] m : moves) {
            if ((m[0] == 1) != rows) {
                continue;
            }
            if (m[2] == Integer.MIN_VALUE) {
                return -1;
            }
            if (m[2] > 0) {
                if (v >= m[1]) {
                    v += m[2];
                }
            } else if (v >= m[1] - m[2]) {
                v += m[2];
            } else if (v >= m[1]) {
                return -1;
            }
        }
        return v;
    }

    // whether some move inserted strictly inside first..last (exclusive of first), which
    // stretches a range anchored at both ends
    private static boolean insertedInside(int first, int last, int[][] moves, boolean rows) {
        for (int[] m : moves) {
            if ((m[0] == 1) == rows && m[2] > 0 && m[1] > first && m[1] <= last) {
                return true;
            }
            if ((m[0] == 1) == rows) {
                first = shiftedIndex(first, new int[][] {m}, rows);
                last = shiftedIndex(last, new int[][] {m}, rows);
                if (first < 0 || last < 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// `xml` with the cell of every `xdr:from` and `xdr:to` moved with the rows and columns,
    /// or null when a move removed one of those cells, or stretched a shape that does not
    /// resize with its cells: that is not a linear move, and the shape is dropped.
    static String shiftedAnchors(String xml, int[][] moves) {
        if (unknownMove(moves)) {
            return null;
        }
        if (xml.indexOf("editAs=\"oneCell\"") >= 0 || xml.indexOf("editAs=\"absolute\"") >= 0) {
            int[] f = anchorCell(xml, "<xdr:from>");
            int[] t = anchorCell(xml, "<xdr:to>");
            if (f != null && t != null && (insertedInside(f[0], t[0], moves, false)
                    || insertedInside(f[1], t[1], moves, true))) {
                return null;
            }
        }
        StringBuilder b = new StringBuilder(xml.length());
        int last = 0;
        String[] tags = {"<xdr:col>", "<xdr:row>"};
        while (true) {
            int best = -1;
            int which = 0;
            for (int k = 0; k < 2; k++) {
                int at = xml.indexOf(tags[k], last);
                if (at >= 0 && (best < 0 || at < best)) {
                    best = at;
                    which = k;
                }
            }
            if (best < 0) {
                break;
            }
            int vs = best + tags[which].length();
            int ve = xml.indexOf('<', vs);
            if (ve < 0) {
                return null;
            }
            int v;
            try {
                v = Integer.parseInt(xml.substring(vs, ve).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            int n = shiftedIndex(v, moves, which == 1);
            if (n < 0) {
                return null;
            }
            b.append(xml.substring(last, vs)).append(n);
            last = ve;
        }
        b.append(xml.substring(last));
        return b.toString();
    }

    // {col, row} of the first anchor cell after the tag, null for none
    private static int[] anchorCell(String xml, String tag) {
        int at = xml.indexOf(tag);
        if (at < 0) {
            return null;
        }
        int c = xml.indexOf("<xdr:col>", at);
        int r = xml.indexOf("<xdr:row>", at);
        if (c < 0 || r < 0) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(xml.substring(c + 9, xml.indexOf('<', c + 9)).trim()),
                Integer.parseInt(xml.substring(r + 9, xml.indexOf('<', r + 9)).trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /// The shapes `add` carried into the written drawing `written`, with every `xdr:cNvPr` id
    /// renumbered past the ids already in `written` so no two shapes of the drawing share
    /// one, and each connector's `a:stCxn`/`a:endCxn` following the shape it named; a
    /// connection to a shape that is not among them is removed rather than left pointing at
    /// whatever now has that id.
    static String renumberedShapes(String add, String written) {
        int next = maxDrawingShapeId(written) + 1;
        Map<String, String> ids = new HashMap<String, String>();
        StringBuilder b = new StringBuilder(add.length());
        int last = 0;
        String key = "<xdr:cNvPr id=\"";
        int at = add.indexOf(key);
        while (at >= 0) {
            int vs = at + key.length();
            int ve = add.indexOf('"', vs);
            if (ve < 0) {
                break;
            }
            String old = add.substring(vs, ve);
            String nid = ids.get(old);
            // a shape and its fallback in an AlternateContent are one shape, with one id
            boolean fallback = nid != null && add.lastIndexOf("<mc:Fallback", at) > add.lastIndexOf("<mc:Choice", at)
                    && add.lastIndexOf("<mc:AlternateContent", at) < add.lastIndexOf("<mc:Choice", at);
            if (nid == null || !fallback) {
                nid = String.valueOf(next++);
                if (!ids.containsKey(old)) {
                    ids.put(old, nid);
                }
            }
            b.append(add.substring(last, vs)).append(nid);
            last = ve;
            at = add.indexOf(key, ve);
        }
        b.append(add.substring(last));
        String r = b.toString();
        String[] links = {"<a:stCxn ", "<a:endCxn "};
        for (String l : links) {
            StringBuilder c = new StringBuilder(r.length());
            last = 0;
            at = r.indexOf(l);
            while (at >= 0) {
                int gt = r.indexOf("/>", at);
                if (gt < 0) {
                    break;
                }
                String id = attrValue(r.substring(at, gt + 2), "id");
                String nid = id == null ? null : ids.get(id);
                c.append(r.substring(last, at));
                if (nid != null) {
                    String el = r.substring(at, gt + 2);
                    int q = el.indexOf(" id=\"") + 5;
                    c.append(el.substring(0, q)).append(nid).append(el.substring(el.indexOf('"', q)));
                }
                last = gt + 2;
                at = r.indexOf(l, last);
            }
            c.append(r.substring(last));
            r = c.toString();
        }
        return r;
    }

    private static int maxDrawingShapeId(String xml) {
        int max = 1;
        String key = "<xdr:cNvPr id=\"";
        int at = xml.indexOf(key);
        while (at >= 0) {
            int vs = at + key.length();
            int ve = xml.indexOf('"', vs);
            if (ve < 0) {
                break;
            }
            try {
                max = Math.max(max, Integer.parseInt(xml.substring(vs, ve)));
            } catch (NumberFormatException e) {
                // not a number: takes no id from the others
            }
            at = xml.indexOf(key, ve);
        }
        return max;
    }

    /// The source worksheet `src` with the parts of its extension list taken out that would
    /// be stale beside the written sheet `out`: the x14 validations when the main ones were
    /// changed, the x14 conditional formats a source rule linked to by `x14:id` that no
    /// written rule still links to, and, by the writer's `cn1-ext` mark, all of the x14 rules
    /// and sparklines once the sheet's rows or columns moved, or those naming another sheet
    /// once that one's did: they name cells by address.
    static String sheetExtensions(String src, String out) {
        int[][] moves = extMoves(out);
        boolean moved = moves != null;
        boolean dvMoved = moved && extToken(out, "dv");
        boolean elsewhere = out.indexOf("<!--cn1-ext elsewhere-->") >= 0;
        int listEnd = src.lastIndexOf("</extLst>");
        if (listEnd < 0) {
            return src;
        }
        // the sheet's own list is the last child; a cfRule's nested lists close before it
        int list = src.lastIndexOf("<extLst>", listEnd);
        while (list > 0 && src.substring(list, listEnd).indexOf("</extLst>") >= 0) {
            list = src.lastIndexOf("<extLst>", list - 1);
        }
        if (list < 0) {
            return src;
        }
        String before = src.substring(0, list);
        StringBuilder kept = new StringBuilder();
        int i = list + 8;
        while (true) {
            int start = nextExt(src, i, listEnd);
            if (start < 0) {
                break;
            }
            int end = extEnd(src, start);
            if (end < 0 || end > listEnd) {
                return src;
            }
            String ext = src.substring(start, end);
            String uri = attrValue(ext.substring(0, ext.indexOf('>') + 1), "uri");
            boolean addressed = X14_SPARKLINES.equalsIgnoreCase(uri)
                    || X14_DV.equalsIgnoreCase(uri) || X14_CF.equalsIgnoreCase(uri);
            if (addressed && elsewhere && ext.indexOf('!') >= 0) {
                ext = null;
            } else if (addressed && moved) {
                // the rules and validations follow their cells; x14 validations only while
                // the main ones changed by nothing but the moves
                ext = X14_DV.equalsIgnoreCase(uri) && !dvMoved ? null
                        : shiftedRefs(ext, moves, extName(out));
                if (ext != null && X14_CF.equalsIgnoreCase(uri)) {
                    ext = linkedRules(ext, before, out);
                }
            } else if (X14_DV.equalsIgnoreCase(uri)) {
                String sd = RawXml.element(before, "dataValidations");
                String od = RawXml.element(out, "dataValidations");
                if (sd != null && !sd.equals(od)) {
                    ext = null;
                }
            } else if (X14_CF.equalsIgnoreCase(uri)) {
                ext = linkedRules(ext, before, out);
            }
            if (ext != null) {
                kept.append(ext);
            }
            i = end;
        }
        String body = kept.length() == 0 ? "" : "<extLst>" + kept + "</extLst>";
        return before + body + src.substring(listEnd + 9);
    }

    /// The source worksheet `src` and the written one `out` once the sparklines are the
    /// writer's: it models them whole, so the source's group is dropped whatever the writer
    /// wrote (a sparkline deleted in the editor stays deleted), and when the writer has an
    /// extension list of its own the source's other extensions move into it, as a worksheet
    /// has one list.
    static String[] ownSparklines(String src, String out) {
        int[] sl = sheetList(src);
        if (sl == null) {
            return new String[] {src, out};
        }
        StringBuilder kept = new StringBuilder();
        int i = sl[0] + 8;
        while (true) {
            int start = nextExt(src, i, sl[1]);
            if (start < 0) {
                break;
            }
            int end = extEnd(src, start);
            if (end < 0 || end > sl[1]) {
                return new String[] {src, out};
            }
            String ext = src.substring(start, end);
            String uri = attrValue(ext.substring(0, ext.indexOf('>') + 1), "uri");
            if (!X14_SPARKLINES.equalsIgnoreCase(uri)) {
                kept.append(ext);
            }
            i = end;
        }
        int[] ol = sheetList(out);
        String before = src.substring(0, sl[0]);
        String after = src.substring(sl[1] + 9);
        if (ol == null) {
            return new String[] {before + (kept.length() == 0 ? "" : "<extLst>" + kept + "</extLst>") + after, out};
        }
        return new String[] {before + after, out.substring(0, ol[1]) + kept + out.substring(ol[1])};
    }

    // where a worksheet's own extension list starts and where its closing tag is; null when
    // it has none. A cfRule's nested lists close before it.
    private static int[] sheetList(String xml) {
        int listEnd = xml.lastIndexOf("</extLst>");
        if (listEnd < 0) {
            return null;
        }
        int list = xml.lastIndexOf("<extLst>", listEnd);
        while (list > 0 && xml.substring(list, listEnd).indexOf("</extLst>") >= 0) {
            list = xml.lastIndexOf("<extLst>", list - 1);
        }
        return list < 0 ? null : new int[] {list, listEnd};
    }

    /// `ext` with every `xm:sqref` and every `xm:f` that is a plain list of cells on this
    /// sheet moved with the rows and columns; null when an address cannot follow linearly (a
    /// move removed an end of it, a formula is more than cells, or names a sheet).
    static String shiftedRefs(String ext, int[][] moves, String self) {
        if (unknownMove(moves)) {
            return null;
        }
        String[][] tags = {{"<xm:sqref>", "</xm:sqref>"}, {"<xm:f>", "</xm:f>"}};
        String r = ext;
        for (String[] t : tags) {
            StringBuilder b = new StringBuilder(r.length());
            int last = 0;
            int at = r.indexOf(t[0]);
            while (at >= 0) {
                int vs = at + t[0].length();
                int ve = r.indexOf(t[1], vs);
                if (ve < 0) {
                    return null;
                }
                String list = shiftedRefList(r.substring(vs, ve), moves, self);
                if (list == null) {
                    return null;
                }
                b.append(r.substring(last, vs)).append(list);
                last = ve;
                at = r.indexOf(t[0], ve);
            }
            b.append(r.substring(last));
            r = b.toString();
        }
        return r;
    }

    // a space separated list of A1 or A1:B2 references, moved; null when not one
    private static String shiftedRefList(String list, int[][] moves, String self) {
        StringBuilder b = new StringBuilder(list.length() + 4);
        int i = 0;
        int n = list.length();
        while (i < n) {
            int j = list.indexOf(' ', i);
            if (j < 0) {
                j = n;
            }
            if (j > i) {
                String ref = list.substring(i, j);
                // a reference into another sheet stays; one into this sheet by name moves
                int bang = ref.lastIndexOf('!');
                String prefix = "";
                if (bang >= 0) {
                    prefix = ref.substring(0, bang + 1);
                    String sheet = ref.substring(0, bang);
                    if (sheet.length() > 1 && sheet.charAt(0) == '\'' && sheet.charAt(sheet.length() - 1) == '\'') {
                        sheet = unquoted(sheet.substring(1, sheet.length() - 1));
                    }
                    if (self == null || !self.equals(sheet)) {
                        if (sheet.indexOf('(') >= 0 || sheet.indexOf(',') >= 0) {
                            return null;
                        }
                        if (b.length() > 0) {
                            b.append(' ');
                        }
                        b.append(ref);
                        i = j + 1;
                        continue;
                    }
                    ref = ref.substring(bang + 1);
                }
                int colon = ref.indexOf(':');
                String a = shiftedCell(colon < 0 ? ref : ref.substring(0, colon), moves);
                String c = colon < 0 ? "" : shiftedCell(ref.substring(colon + 1), moves);
                if (a == null || c == null) {
                    return null;
                }
                if (b.length() > 0) {
                    b.append(' ');
                }
                b.append(prefix).append(a);
                if (colon >= 0) {
                    b.append(':').append(c);
                }
            }
            i = j + 1;
        }
        return b.toString();
    }

    private static String unquoted(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            b.append(c);
            if (c == '\'' && k + 1 < s.length() && s.charAt(k + 1) == '\'') {
                k++;
            }
        }
        return b.toString();
    }

    // one A1 cell ($ allowed), moved; null when not a cell or removed
    private static String shiftedCell(String cell, int[][] moves) {
        int n = cell.length();
        int i = 0;
        boolean colAbs = i < n && cell.charAt(i) == '$';
        if (colAbs) {
            i++;
        }
        int cs = i;
        int col = 0;
        while (i < n && cell.charAt(i) >= 'A' && cell.charAt(i) <= 'Z') {
            col = col * 26 + cell.charAt(i) - 'A' + 1;
            i++;
        }
        if (i == cs || i - cs > 3) {
            return null;
        }
        boolean rowAbs = i < n && cell.charAt(i) == '$';
        if (rowAbs) {
            i++;
        }
        int rs = i;
        int row = 0;
        while (i < n && cell.charAt(i) >= '0' && cell.charAt(i) <= '9' && i - rs < 8) {
            row = row * 10 + cell.charAt(i) - '0';
            i++;
        }
        if (i == rs || i != n || row < 1) {
            return null;
        }
        int c = shiftedIndex(col - 1, moves, false);
        int r = shiftedIndex(row - 1, moves, true);
        if (c < 0 || r < 0) {
            return null;
        }
        StringBuilder b = new StringBuilder(n + 2);
        if (colAbs) {
            b.append('$');
        }
        StringBuilder letters = new StringBuilder(3);
        int v = c + 1;
        while (v > 0) {
            letters.insert(0, (char) ('A' + (v - 1) % 26));
            v = (v - 1) / 26;
        }
        b.append(letters);
        if (rowAbs) {
            b.append('$');
        }
        return b.append(r + 1).toString();
    }

    private static int nextExt(String s, int from, int limit) {
        int a = s.indexOf("<ext ", from);
        int b = s.indexOf("<ext>", from);
        int at = a < 0 ? b : b < 0 ? a : Math.min(a, b);
        return at < 0 || at >= limit ? -1 : at;
    }

    // the end of the ext element opening at start, past its closing tag
    private static int extEnd(String s, int start) {
        int depth = 0;
        int i = start;
        while (true) {
            int open = nextExt(s, i, s.length());
            int close = s.indexOf("</ext>", i);
            if (close < 0) {
                return -1;
            }
            if (open >= 0 && open < close) {
                int gt = s.indexOf('>', open);
                if (gt < 0) {
                    return -1;
                }
                i = gt + 1;
                if (s.charAt(gt - 1) == '/') {
                    if (depth == 0) {
                        return i;
                    }
                    continue;
                }
                depth++;
            } else {
                depth--;
                i = close + 6;
                if (depth <= 0) {
                    return i;
                }
            }
        }
    }

    // the x14 conditional formats ext with the rules dropped that a source rule linked to
    // by x14:id while no written rule still does; null when none is left
    private static String linkedRules(String ext, String src, String out) {
        StringBuilder b = new StringBuilder(ext.length());
        int last = 0;
        int count = 0;
        int i = ext.indexOf("<x14:cfRule");
        while (i >= 0) {
            int gt = ext.indexOf('>', i);
            if (gt < 0) {
                return null;
            }
            int end;
            if (ext.charAt(gt - 1) == '/') {
                end = gt + 1;
            } else {
                end = ext.indexOf("</x14:cfRule>", gt);
                if (end < 0) {
                    return null;
                }
                end += 13;
            }
            String id = attrValue(ext.substring(i, gt + 1), "id");
            String ref = id == null ? null : "<x14:id>" + id + "</x14:id>";
            b.append(ext.substring(last, i));
            if (ref == null || out.indexOf(ref) >= 0 || src.indexOf(ref) < 0) {
                b.append(ext.substring(i, end));
                count++;
            }
            last = end;
            i = ext.indexOf("<x14:cfRule", end);
        }
        b.append(ext.substring(last));
        if (count == 0) {
            return null;
        }
        // a conditionalFormatting left with no rule is dropped whole
        String r = b.toString();
        StringBuilder c = new StringBuilder(r.length());
        int at = 0;
        int f = r.indexOf("<x14:conditionalFormatting>");
        if (f < 0) {
            f = r.indexOf("<x14:conditionalFormatting ");
        }
        while (f >= 0) {
            int fe = r.indexOf("</x14:conditionalFormatting>", f);
            if (fe < 0) {
                break;
            }
            fe += 28;
            c.append(r.substring(at, f));
            if (r.substring(f, fe).indexOf("<x14:cfRule") >= 0) {
                c.append(r.substring(f, fe));
            }
            at = fe;
            int n1 = r.indexOf("<x14:conditionalFormatting>", fe);
            int n2 = r.indexOf("<x14:conditionalFormatting ", fe);
            f = n1 < 0 ? n2 : n2 < 0 ? n1 : Math.min(n1, n2);
        }
        c.append(r.substring(at));
        return c.toString();
    }

    /// The extension lists of a shape's `p:cNvPr` (its `a16:creationId`) and `p:nvPr` (a
    /// table's `p14:modId`), which the model never holds, put back on the written shape with
    /// the same id and name when it has none. They identify the shape to PowerPoint's
    /// co-authoring and are never edited, so the source's values are the real ones. A list
    /// whose prefixes are declared outside it stays behind, since it would not parse alone.
    static String shapeExtensions(String src, String out) {
        StringBuilder b = new StringBuilder(out.length() + 256);
        int pos = 0;
        int at = out.indexOf("<p:cNvPr ");
        while (at >= 0) {
            int end = out.indexOf('>', at);
            if (end < 0) {
                break;
            }
            String tag = out.substring(at, end + 1);
            String id = attrValue(tag, "id");
            String name = attrValue(tag, "name");
            String key = id == null || name == null ? null
                    : "<p:cNvPr id=\"" + id + "\" name=\"" + name + "\"";
            int from = key == null ? -1 : src.indexOf(key);
            if (from >= 0 && src.indexOf(key, from + 1) < 0) {
                int sNv = src.indexOf("<p:nvPr", from);
                int sClose = src.indexOf("</p:cNvPr>", from);
                boolean empty = src.charAt(src.indexOf('>', from) - 1) == '/';
                String ext = !empty && sClose >= 0 && (sNv < 0 || sClose < sNv)
                        ? lastList(src.substring(from, sClose), "<a:extLst>", "</a:extLst>") : null;
                String nvExt = null;
                if (sNv >= 0) {
                    int nvEnd = src.indexOf("</p:nvPr>", sNv);
                    int next = src.indexOf("<p:cNvPr ", from + 1);
                    if (nvEnd >= 0 && (next < 0 || nvEnd < next)) {
                        nvExt = lastList(src.substring(sNv, nvEnd), "<p:extLst>", "</p:extLst>");
                    }
                }
                b.append(out, pos, at);
                pos = at;
                if (ext != null && tag.endsWith("/>")) {
                    b.append(tag, 0, tag.length() - 2).append('>').append(ext).append("</p:cNvPr>");
                    pos = end + 1;
                } else if (ext != null && out.indexOf("</p:cNvPr>", end) >= 0
                        && out.substring(end, out.indexOf("</p:cNvPr>", end)).indexOf("extLst") < 0) {
                    int c = out.indexOf("</p:cNvPr>", end);
                    b.append(out, at, c).append(ext);
                    pos = c;
                }
                int wNv = out.indexOf("<p:nvPr", pos);
                int nextW = out.indexOf("<p:cNvPr ", end + 1);
                if (nvExt != null && wNv >= 0 && (nextW < 0 || wNv < nextW)) {
                    b.append(out, pos, wNv);
                    if (out.startsWith("<p:nvPr/>", wNv)) {
                        b.append("<p:nvPr>").append(nvExt).append("</p:nvPr>");
                        pos = wNv + 9;
                    } else {
                        int c = out.indexOf("</p:nvPr>", wNv);
                        if (c >= 0 && out.substring(wNv, c).indexOf("extLst") < 0) {
                            b.append(out, wNv, c).append(nvExt);
                            pos = c;
                        } else {
                            pos = wNv;
                        }
                    }
                }
            }
            at = out.indexOf("<p:cNvPr ", Math.max(end, pos));
        }
        return b.append(out.substring(pos)).toString();
    }

    /// The `open`..`close` list ending `xml`'s direct content, or null when there is none or it
    /// uses a prefix it does not declare itself.
    private static String lastList(String xml, String open, String close) {
        int a = xml.lastIndexOf(open);
        int e = xml.lastIndexOf(close);
        if (a < 0 || e < a) {
            return null;
        }
        String list = xml.substring(a, e + close.length());
        if (list.indexOf(" r:") >= 0) {
            return null;
        }
        int i = list.indexOf('<');
        while (i >= 0) {
            int colon = list.indexOf(':', i);
            int stop = list.indexOf(' ', i);
            int gt = list.indexOf('>', i);
            if (stop < 0 || gt >= 0 && gt < stop) {
                stop = gt;
            }
            if (colon > i + 1 && stop > colon && list.charAt(i + 1) != '/') {
                String prefix = list.substring(i + 1, colon);
                if (!"a".equals(prefix) && !"p".equals(prefix) && !"r".equals(prefix)
                        && list.indexOf("xmlns:" + prefix + "=") < 0) {
                    return null;
                }
            }
            i = list.indexOf('<', i + 1);
        }
        return list;
    }

    /// Relationships a written slide names but does not declare, taken from the source slide
    /// it was read from under the same ids. Markup the writer keeps as read (a transition with
    /// its sound, inside an mc:AlternateContent) names the source's relationships, and saving
    /// it without them leaves a reference to nothing, which PowerPoint refuses to open.
    private static void danglingRefs(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcPath, String outPath, String o, Map<String, Map<String, String>> rels,
            Map<String, byte[]> result, Map<String, byte[]> carried, Map<String, String> moved) {
        String rp = relsOf(outPath);
        Set<String> have = new HashSet<String>();
        for (Map<String, String> r : tags(result.get(rp), "Relationship")) {
            if (r.get("Id") != null) {
                have.add(r.get("Id"));
            }
        }
        StringBuilder extra = new StringBuilder();
        int i = o.indexOf(" r:");
        while (i >= 0) {
            int eq = o.indexOf('=', i);
            if (eq < 0 || eq + 1 >= o.length()) {
                break;
            }
            char q = o.charAt(eq + 1);
            int end = q == '"' || q == '\'' ? o.indexOf(q, eq + 2) : -1;
            if (end < 0) {
                break;
            }
            int sp = o.indexOf(' ', i + 1);
            Map<String, String> r = sp >= 0 && sp < eq ? null : rels.get(o.substring(eq + 2, end));
            if (r != null && have.add(r.get("Id"))) {
                String target = r.get("Target");
                boolean external = "External".equals(r.get("TargetMode"));
                if (!external && target != null) {
                    String path = ZipParts.resolve(srcPath, target);
                    if (src.containsKey(path)) {
                        String to = moved.get(path);
                        target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
                    }
                }
                extra.append("<Relationship Id=\"").append(attr(r.get("Id"))).append("\" Type=\"")
                        .append(attr(r.get("Type"))).append("\" Target=\"")
                        .append(attr(target == null ? "" : target)).append('"');
                if (external) {
                    extra.append(" TargetMode=\"External\"");
                }
                extra.append("/>");
            }
            i = o.indexOf(" r:", end);
        }
        if (extra.length() > 0) {
            byte[] cur = result.get(rp);
            result.put(rp, insertBefore(cur == null ? utf8(RELS_HEAD + RELS_END) : cur, RELS_END,
                    extra));
        }
    }

    /// The zoom and the selected cell of the source's first sheet view, given to the written
    /// one when it states neither.
    private static String viewState(String src, String out) {
        int sv = src.indexOf("<sheetView ");
        int ov = out.indexOf("<sheetView");
        if (sv < 0 || ov < 0) {
            return out;
        }
        Map<String, String> a = new HashMap<String, String>();
        parseTag(src, sv + 1, tagEnd(src, sv), a);
        int oe = tagEnd(out, ov);
        if (oe < 0) {
            return out;
        }
        String head = out.substring(ov, oe);
        StringBuilder extra = new StringBuilder();
        String[] keep = {"zoomScale", "zoomScaleNormal", "zoomScalePageLayoutView", "view"};
        for (String k : keep) {
            if (a.get(k) != null && head.indexOf(" " + k + "=") < 0) {
                extra.append(' ').append(k).append("=\"").append(attr(unescape(a.get(k))))
                        .append('"');
            }
        }
        int at = out.charAt(oe - 1) == '/' ? oe - 1 : oe;
        String r = out.substring(0, at) + extra + out.substring(at);
        String sel = RawXml.element(src.substring(sv), "selection");
        int close = r.indexOf("</sheetView>");
        if (sel != null && close >= 0 && r.indexOf("<selection") < 0
                && sel.indexOf("pane=") < 0) {
            r = r.substring(0, close) + sel + r.substring(close);
        }
        return r;
    }

    /// The source presentation with the slide ids of its sections changed to the written
    /// ones, slide for slide; without its sections when the two have not as many slides.
    private static String sections(String src, String out) {
        int at = src.indexOf("sectionLst");
        if (at < 0) {
            return src;
        }
        List<String> from = new ArrayList<String>();
        for (Map<String, String> t : rawTags(src, "<p:sldId ")) {
            from.add(t.get("id"));
        }
        List<String> to = new ArrayList<String>();
        for (Map<String, String> t : rawTags(out, "<p:sldId ")) {
            to.add(t.get("id"));
        }
        int ext = src.lastIndexOf("<p:ext ", at);
        int end = src.indexOf("</p:ext>", at);
        if (ext < 0 || end < 0) {
            return src;
        }
        end += "</p:ext>".length();
        if (from.size() != to.size()) {
            return src.substring(0, ext) + src.substring(end);
        }
        String id = ":sldId id=\"";
        StringBuilder b = new StringBuilder(src.substring(0, ext));
        String part = src.substring(ext, end);
        int pos = 0;
        int i = part.indexOf(id);
        while (i >= 0) {
            int v = i + id.length();
            int q = part.indexOf('"', v);
            if (q < 0) {
                break;
            }
            int k = from.indexOf(part.substring(v, q));
            b.append(part, pos, v).append(k < 0 ? part.substring(v, q) : to.get(k));
            pos = q;
            i = part.indexOf(id, q);
        }
        return b.append(part.substring(pos)).append(src.substring(end)).toString();
    }

    private static String[] without(String[] a, String s) {
        List<String> r = new ArrayList<String>();
        for (String e : a) {
            if (!e.equals(s)) {
                r.add(e);
            }
        }
        return r.toArray(new String[r.size()]);
    }

    /// `xml` without its first element of the unprefixed name `local`.
    private static String cut(String xml, String local) {
        int[] sp = RawXml.span(xml, local, 0);
        return sp == null ? xml : xml.substring(0, sp[0]) + xml.substring(sp[1]);
    }

    private static String[] append(String[] a, String s) {
        String[] r = new String[a.length + 1];
        System.arraycopy(a, 0, r, 0, a.length);
        r[a.length] = s;
        return r;
    }

    /// `xml` with every `r:` attribute whose value is one of `ids` prefixed with [#REF], so the
    /// relationships of a child put back can be told from the writer's.
    private static String refs(String xml, Set<String> ids) {
        StringBuilder b = new StringBuilder(xml.length() + 64);
        int pos = 0;
        int i = xml.indexOf(" r:");
        while (i >= 0) {
            int eq = xml.indexOf('=', i);
            if (eq < 0 || eq + 1 >= xml.length()) {
                break;
            }
            char q = xml.charAt(eq + 1);
            int end = q == '"' || q == '\'' ? xml.indexOf(q, eq + 2) : -1;
            if (end < 0) {
                break;
            }
            int sp = xml.indexOf(' ', i + 1);
            if ((sp < 0 || sp > eq) && ids.contains(xml.substring(eq + 2, end))) {
                b.append(xml, pos, eq + 2).append(REF);
                pos = eq + 2;
            }
            i = xml.indexOf(" r:", end);
        }
        return b.append(xml.substring(pos)).toString();
    }

    /// The print areas, print titles and filter ranges (defined names Excel reserves) of the
    /// source that the written workbook lacks, put into its defined names. Each belongs to a
    /// sheet by position, so it moves with its sheet, and goes when its sheet has gone; a name
    /// the writer wrote itself is left alone.
    private static String printNames(String src, String out, List<String> srcSheets,
            List<String> outSheets) {
        StringBuilder add = new StringBuilder();
        int i = src.indexOf("<definedName ");
        while (i >= 0) {
            int end = src.indexOf("</definedName>", i);
            if (end < 0) {
                break;
            }
            end += "</definedName>".length();
            String d = src.substring(i, end);
            int gt = d.indexOf('>');
            Map<String, String> a = new HashMap<String, String>();
            parseTag(d, 1, gt, a);
            String name = a.get("name");
            String scope = a.get("localSheetId");
            i = src.indexOf("<definedName ", end);
            if (name == null || !name.startsWith("_xlnm.") || scope == null
                    || out.indexOf("name=\"" + name + "\"") >= 0) {
                continue;
            }
            int at = -1;
            try {
                int n = Integer.parseInt(scope);
                at = n >= 0 && n < srcSheets.size() ? outSheets.indexOf(srcSheets.get(n)) : -1;
            } catch (NumberFormatException e) {
                at = -1;
            }
            if (at >= 0) {
                add.append(replaceOnce(d, "localSheetId=\"" + scope + "\"",
                        "localSheetId=\"" + at + "\""));
            }
        }
        if (add.length() == 0) {
            return out;
        }
        int at = out.indexOf("</definedNames>");
        if (at >= 0) {
            return out.substring(0, at) + add + out.substring(at);
        }
        at = out.indexOf("<calcPr");
        if (at < 0) {
            at = out.lastIndexOf("</");
        }
        return at < 0 ? out : out.substring(0, at) + "<definedNames>" + add + "</definedNames>"
                + out.substring(at);
    }

    private static List<String> sheetOrder(Map<String, byte[]> parts, String main) {
        List<String> r = new ArrayList<String>();
        for (Map<String, String> t : tags(parts.get(main), "sheet")) {
            r.add(t.get("name") == null ? "" : unescape(t.get("name")));
        }
        return r;
    }

    /// Written parts paired with the source parts they were made from where the two may be
    /// named differently: worksheets, by sheet name.
    private static Map<String, String> pairs(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, List<String> slideSources) {
        Map<String, String> r = new HashMap<String, String>();
        if (srcMain == null || outMain == null) {
            return r;
        }
        Map<String, String> s = sheets(src, srcMain);
        for (Map.Entry<String, String> e : sheets(out, outMain).entrySet()) {
            String from = s.get(e.getKey());
            if (from != null) {
                r.put(e.getValue(), from);
            }
        }
        // slides by the part each was read from, as keptFrames pairs them, so a reorder never
        // grafts one slide's markup onto another; by place only when the caller cannot say,
        // and then while the deck has as many as it had
        List<String> ss = slideOrder(src, srcMain);
        List<String> os = slideOrder(out, outMain);
        if (slideSources != null) {
            Set<String> used = new HashSet<String>();
            for (int i = 0; i < os.size() && i < slideSources.size(); i++) {
                String sp = slideSources.get(i);
                if (sp != null && ss.contains(sp) && used.add(sp)) {
                    r.put(os.get(i), sp);
                }
            }
        } else if (!ss.isEmpty() && ss.size() == os.size()) {
            for (int i = 0; i < os.size(); i++) {
                r.put(os.get(i), ss.get(i));
            }
        }
        return r;
    }

    private static Map<String, String> sheets(Map<String, byte[]> parts, String main) {
        Map<String, String> ids = new HashMap<String, String>();
        for (Map<String, String> r : tags(parts.get(relsOf(main)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null) {
                ids.put(r.get("Id"), ZipParts.resolve(main, r.get("Target")));
            }
        }
        Map<String, String> r = new HashMap<String, String>();
        for (Map<String, String> t : tags(parts.get(main), "sheet")) {
            String path = ids.get(t.get("id"));
            if (t.get("name") != null && path != null) {
                r.put(unescape(t.get("name")), path);
            }
        }
        return r;
    }

    private static byte[] mergePart(String type, byte[] src, byte[] out) {
        return mergePart(type, src, out, SEPARATOR_IDS);
    }

    /// The ids the writer always gives its two separator notes, as `child:id`.
    private static final Set<String> SEPARATOR_IDS = new HashSet<String>();

    static {
        SEPARATOR_IDS.add("w:footnote:-1");
        SEPARATOR_IDS.add("w:footnote:0");
        SEPARATOR_IDS.add("w:endnote:-1");
        SEPARATOR_IDS.add("w:endnote:0");
    }

    /// The ids of the written separator and notice notes (every note with a `w:type` other
    /// than normal), as `child:id`: what the settings' note properties may name.
    private static Set<String> typedNoteIds(Map<String, byte[]> out, String outMain) {
        Set<String> ids = new HashSet<String>(SEPARATOR_IDS);
        String[][] kinds = {{"footnotes", "w:footnote"}, {"endnotes", "w:endnote"}};
        for (String[] k : kinds) {
            String op = related(out, outMain, k[0]);
            byte[] data = op == null ? null : out.get(op);
            if (data == null) {
                continue;
            }
            String xml = str(data);
            String open = '<' + k[1] + ' ';
            for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
                int gt = xml.indexOf('>', i);
                if (gt < 0) {
                    break;
                }
                String tag = xml.substring(i, gt + 1);
                String type = attrValue(tag, "w:type");
                String id = attrValue(tag, "w:id");
                if (type != null && !"normal".equals(type) && id != null) {
                    ids.add(k[1] + ':' + id);
                }
            }
        }
        return ids;
    }

    /// Puts the source's continuation notice note (what Word prints where a note continues on
    /// the next page) into the written notes part, which has no place for it in the model and
    /// so never holds one. It goes after the continuation separator under an id past every id
    /// the part uses, and only when the note is wordprocessing markup alone. The model never
    /// edits it, so the source's copy is current.
    private static void continuationNotice(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, String rel, Map<String, byte[]> result) {
        String sp = related(src, srcMain, rel);
        String op = related(out, outMain, rel);
        if (sp == null || op == null || src.get(sp) == null || out.get(op) == null) {
            return;
        }
        String o = str(out.get(op));
        String r = continuationNotice(str(src.get(sp)), o);
        if (!r.equals(o)) {
            byte[] b = utf8(r);
            out.put(op, b);
            result.put(op, b);
        }
    }

    /// Puts the source's unreferenced notes into the written notes part. The model holds a note
    /// only where a reference reads it, so a note nothing names would silently go; it is
    /// still the source's content, so it is kept, under an id past every id the part uses. No edit can
    /// reach it -- nothing in the document names it -- so the source's copy stays current.
    private static void orphanNotes(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, String rel, String element, Map<String, byte[]> result) {
        String sp = related(src, srcMain, rel);
        String op = related(out, outMain, rel);
        if (sp == null || op == null || src.get(sp) == null || out.get(op) == null
                || src.get(srcMain) == null) {
            return;
        }
        String o = str(out.get(op));
        String r = orphanNotes(str(src.get(sp)), o, str(src.get(srcMain)), element);
        if (!r.equals(o)) {
            byte[] b = utf8(r);
            out.put(op, b);
            result.put(op, b);
        }
    }

    /// `out`, a written notes part, with every normal note of `src` that no reference in
    /// `main` names appended under unused ids, or `out` itself when there is none.
    ///
    /// #### Parameters
    ///
    /// - `src`: the source notes part
    ///
    /// - `out`: the written notes part
    ///
    /// - `main`: the source main document part
    ///
    /// - `element`: `footnote` or `endnote`
    ///
    /// #### Returns
    ///
    /// the notes part
    public static String orphanNotes(String src, String out, String main, String element) {
        Set<String> used = new HashSet<String>();
        String ref = "<w:" + element + "Reference ";
        for (int i = main.indexOf(ref); i >= 0; i = main.indexOf(ref, i + 1)) {
            int gt = main.indexOf('>', i);
            String id = gt < 0 ? null : attrValue(main.substring(i, gt + 1), "w:id");
            if (id != null) {
                used.add(id);
            }
        }
        String open = "<w:" + element + ' ';
        String close = "</w:" + element + '>';
        List<String> orphans = new ArrayList<String>();
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int gt = src.indexOf('>', i);
            if (gt < 0) {
                break;
            }
            String tag = src.substring(i, gt + 1);
            int end = tag.endsWith("/>") ? gt + 1 : src.indexOf(close, gt);
            if (end < 0) {
                break;
            }
            end = tag.endsWith("/>") ? end : end + close.length();
            String type = attrValue(tag, "w:type");
            String id = attrValue(tag, "w:id");
            if (id == null || used.contains(id) || type != null && !"normal".equals(type)) {
                continue;
            }
            String note = withoutAttr(withoutAttr(src.substring(i, end), "w14:paraId"), "w14:textId");
            if (wordMarkupOnly(note)) {
                orphans.add(note);
            }
        }
        int last = out.lastIndexOf("</w:" + element + "s>");
        if (orphans.isEmpty() || last < 0) {
            return out;
        }
        int max = 0;
        for (int i = out.indexOf(" w:id=\""); i >= 0; i = out.indexOf(" w:id=\"", i + 1)) {
            int end = out.indexOf('"', i + 7);
            if (end < 0) {
                break;
            }
            try {
                max = Math.max(max, Integer.parseInt(out.substring(i + 7, end)));
            } catch (NumberFormatException ex) {
                return out;
            }
        }
        StringBuilder b = new StringBuilder(out.substring(0, last));
        for (String note : orphans) {
            int gt = note.indexOf('>');
            String head = note.substring(0, gt);
            String had = attrValue(note, "w:id");
            int at = head.indexOf("w:id=\"" + had + "\"");
            if (at < 0) {
                continue;
            }
            max++;
            b.append(head.substring(0, at)).append("w:id=\"").append(max).append('"')
                    .append(head.substring(at + 7 + had.length())).append(note.substring(gt));
        }
        return b.append(out.substring(last)).toString();
    }

    /// `out`, a written notes part, with the continuation notice note of `src` put after its
    /// continuation separator under an unused id, or `out` itself when there is nothing to add.
    ///
    /// #### Parameters
    ///
    /// - `src`: the source notes part
    ///
    /// - `out`: the written notes part
    ///
    /// #### Returns
    ///
    /// the notes part
    public static String continuationNotice(String src, String out) {
        String mark = "w:type=\"continuationNotice\"";
        int[] s = noteAt(src, mark);
        int[] cs = noteAt(out, "w:type=\"continuationSeparator\"");
        if (s == null || cs == null || noteAt(out, mark) != null) {
            return out;
        }
        // paragraph ids are unique per part, so the copy goes without them
        String note = withoutAttr(withoutAttr(src.substring(s[0], s[1]), "w14:paraId"),
                "w14:textId");
        String had = attrValue(note, "w:id");
        if (had == null || !wordMarkupOnly(note)) {
            return out;
        }
        int max = 0;
        for (int i = out.indexOf(" w:id=\""); i >= 0; i = out.indexOf(" w:id=\"", i + 1)) {
            int end = out.indexOf('"', i + 7);
            if (end < 0) {
                break;
            }
            try {
                max = Math.max(max, Integer.parseInt(out.substring(i + 7, end)));
            } catch (NumberFormatException ex) {
                return out;
            }
        }
        int gt = note.indexOf('>');
        String head = note.substring(0, gt);
        int at = head.indexOf("w:id=\"" + had + "\"");
        if (at < 0) {
            return out;
        }
        note = head.substring(0, at) + "w:id=\"" + (max + 1) + "\""
                + head.substring(at + 7 + had.length()) + note.substring(gt);
        return out.substring(0, cs[1]) + note + out.substring(cs[1]);
    }

    /// `xml` without any ` name="..."` attribute.
    private static String withoutAttr(String xml, String name) {
        String key = ' ' + name + "=\"";
        StringBuilder b = new StringBuilder(xml.length());
        int from = 0;
        for (int i = xml.indexOf(key); i >= 0; i = xml.indexOf(key, from)) {
            int end = xml.indexOf('"', i + key.length());
            if (end < 0) {
                break;
            }
            b.append(xml.substring(from, i));
            from = end + 1;
        }
        return b.append(xml.substring(from)).toString();
    }

    /// Whether every element and attribute of `xml` is in the `w:` prefix (or is unprefixed
    /// `xml:space`), so it means the same in any wordprocessing part.
    private static boolean wordMarkupOnly(String xml) {
        for (int i = xml.indexOf('<'); i >= 0; i = xml.indexOf('<', i + 1)) {
            int n = i + 1;
            if (n < xml.length() && xml.charAt(n) == '/') {
                n++;
            }
            if (!xml.startsWith("w:", n)) {
                return false;
            }
            int gt = xml.indexOf('>', n);
            if (gt < 0) {
                return false;
            }
            String tag = xml.substring(n, gt);
            for (int a = tag.indexOf(' '); a >= 0; a = tag.indexOf(' ', a + 1)) {
                int q = a + 1;
                while (q < tag.length() && tag.charAt(q) == ' ') {
                    q++;
                }
                if (q < tag.length() && tag.charAt(q) != '/' && !tag.startsWith("w:", q)
                        && !tag.startsWith("xml:space", q)) {
                    return false;
                }
                int eq = tag.indexOf('"', q);
                int eq2 = eq < 0 ? -1 : tag.indexOf('"', eq + 1);
                if (eq2 < 0) {
                    break;
                }
                a = eq2;
            }
        }
        return true;
    }

    private static byte[] mergePart(String type, byte[] src, byte[] out, Set<String> typedNotes) {
        if (type.endsWith("wordprocessingml.footnotes+xml")
                || type.endsWith("wordprocessingml.endnotes+xml")) {
            String o = str(out);
            String r = separatorNotes(str(src), o, "separator");
            r = separatorNotes(str(src), r, "continuationSeparator");
            if (!r.equals(o)) {
                r = RawXml.declareFrom(str(src), r);
            }
            return r.equals(o) ? null : utf8(r);
        }
        for (String[][] m : MERGE) {
            if (type.equals(m[0][0]) || type.endsWith("." + m[0][0])) {
                String o = str(out);
                String from = str(src);
                o = openRoot(o);
                String skipNs = null;
                if (type.endsWith("core-properties+xml") && defaultCore(from)) {
                    o = coreAsDefault(o);
                    skipNs = CORE_NS;
                }
                if (!samePrefixes(from, o, skipNs)) {
                    // the merge matches elements by qualified name; a source that binds
                    // a namespace to another prefix (or as the default) would have its
                    // body put back beside the writer's copy of it
                    return null;
                }
                if (type.endsWith("wordprocessingml.settings+xml")) {
                    from = separatorsOnly(separatorsOnly(from, "w:footnotePr", "w:footnote",
                            typedNotes), "w:endnotePr", "w:endnote", typedNotes);
                }
                if (type.endsWith("wordprocessingml.styles+xml")) {
                    o = styleContainers(from, o);
                } else if (type.endsWith("wordprocessingml.settings+xml")) {
                    o = offHyphenation(from, sourceCompat(from, o));
                }
                String r = RawXml.merge(from, o, m[1], m[2]);
                r = replaceAll(replaceAll(r, "<w:pPr></w:pPr>", ""), "<w:rPr></w:rPr>", "");
                return r.equals(str(out)) ? null : utf8(r);
            }
        }
        return null;
    }

    /// Whether every namespace the root of `src` declares is bound to the same prefix in
    /// the root of `out`, where `out` binds it at all.
    private static boolean samePrefixes(String src, String out) {
        return samePrefixes(src, out, null);
    }

    /// [#samePrefixes(String, String)], not counting the namespace `skipNs` (null for none).
    private static boolean samePrefixes(String src, String out, String skipNs) {
        Map<String, String> s = rootNamespaces(src);
        Map<String, String> o = rootNamespaces(out);
        for (Map.Entry<String, String> e : s.entrySet()) {
            if (e.getValue().equals(skipNs)) {
                continue;
            }
            for (Map.Entry<String, String> f : o.entrySet()) {
                if (e.getValue().equals(f.getValue()) && !e.getKey().equals(f.getKey())) {
                    return false;
                }
            }
        }
        return true;
    }

    /// The package core-properties namespace.
    private static final String CORE_NS =
            "http://schemas.openxmlformats.org/package/2006/metadata/core-properties";

    /// Whether a core-properties part writes its root unprefixed, in the default namespace
    /// (Word 2007 and several generators do), so its children are `revision`, never
    /// `cp:revision`.
    private static boolean defaultCore(String xml) {
        int at = xml.indexOf("coreProperties");
        return at > 0 && xml.charAt(at - 1) == '<'
                && CORE_NS.equals(rootNamespaces(xml).get("xmlns"));
    }

    /// The writer's core-properties part with its `cp:` names in the default namespace, so a
    /// source written that way merges by qualified name. Without it the prefix check refused
    /// the whole merge and the creation date and author were lost.
    private static String coreAsDefault(String out) {
        return replaceAll(replaceAll(replaceAll(out, "xmlns:cp=", "xmlns="), "<cp:", "<"),
                "</cp:", "</");
    }

    /// `xml` with an empty root written as an open and a close tag, so children can be put
    /// back into it (a spreadsheet writer's style part has none of its own).
    private static String openRoot(String xml) {
        int lt = xml.indexOf('<');
        while (lt >= 0 && lt + 1 < xml.length()
                && (xml.charAt(lt + 1) == '?' || xml.charAt(lt + 1) == '!')) {
            lt = xml.indexOf('<', lt + 1);
        }
        int end = lt < 0 ? -1 : tagEnd(xml, lt);
        if (end < 1 || xml.charAt(end - 1) != '/' || xml.substring(end + 1).trim().length() > 0) {
            return xml;
        }
        int n = lt + 1;
        while (n < end && !space(xml.charAt(n)) && xml.charAt(n) != '/') {
            n++;
        }
        return xml.substring(0, end - 1) + "></" + xml.substring(lt + 1, n) + ">";
    }

    /// The `xmlns` declarations of the first element of `xml`, by attribute name.
    private static Map<String, String> rootNamespaces(String xml) {
        Map<String, String> ns = new HashMap<String, String>();
        int lt = xml.indexOf('<');
        while (lt >= 0 && lt + 1 < xml.length()
                && (xml.charAt(lt + 1) == '?' || xml.charAt(lt + 1) == '!')) {
            lt = xml.indexOf('<', lt + 1);
        }
        int end = lt < 0 ? -1 : tagEnd(xml, lt);
        if (end < 0) {
            return ns;
        }
        Map<String, String> attrs = new HashMap<String, String>();
        parseTag(xml, lt + 1, end, attrs);
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            if ("xmlns".equals(a.getKey()) || a.getKey().startsWith("xmlns:")) {
                ns.put(a.getKey(), a.getValue());
            }
        }
        return ns;
    }

    /// The source's compatibility options in place of the writer's: they say how the document
    /// was laid out, which the model never edits.
    private static String sourceCompat(String src, String out) {
        String was = RawXml.element(src, "w:compat");
        return was == null || RawXml.element(out, "w:compat") == null ? out
                : RawXml.replace(out, "w:compat", allCompat(src, was));
    }

    /// `out` with the source's `w:autoHyphenation` when it turned hyphenation off and the
    /// writer, whose model agrees (it writes the element only for on), wrote none. An "on" in
    /// the source is never put back: the writer's absence then means it was switched off.
    static String offHyphenation(String src, String out) {
        String was = RawXml.element(src, "w:autoHyphenation");
        if (was == null || out.indexOf("<w:autoHyphenation") >= 0) {
            return out;
        }
        String val = attrValue(was, "w:val");
        if (!"false".equals(val) && !"0".equals(val) && !"off".equals(val)) {
            return out;
        }
        int at = out.indexOf("<w:characterSpacingControl");
        return at < 0 ? out : out.substring(0, at) + "<w:autoHyphenation w:val=\"" + val + "\"/>"
                + out.substring(at);
    }

    /// `first`, the source's first `w:compat`, holding the children of every `w:compat` of the
    /// source: some writers split the options over two (the legacy flags in one, the
    /// compatibility mode in the next), and a part may hold only one.
    static String allCompat(String src, String first) {
        StringBuilder body = new StringBuilder();
        int n = 0;
        int i = src.indexOf("<w:compat");
        while (i >= 0) {
            int gt = src.indexOf('>', i);
            if (gt < 0) {
                break;
            }
            char c = src.charAt(i + "<w:compat".length());
            if (c != '>' && c != ' ' && c != '/') {
                // w:compatSetting
                i = src.indexOf("<w:compat", i + 1);
                continue;
            }
            n++;
            if (src.charAt(gt - 1) == '/') {
                i = src.indexOf("<w:compat", gt);
                continue;
            }
            int end = src.indexOf("</w:compat>", gt);
            if (end < 0) {
                break;
            }
            body.append(src, gt + 1, end);
            i = src.indexOf("<w:compat", end);
        }
        if (n < 2) {
            return first;
        }
        return "<w:compat>" + body + "</w:compat>";
    }

    /// Each style the writer wrote without paragraph or run properties that the source style
    /// has gets an empty container, so the merge that follows can put back what it held.
    private static String styleContainers(String src, String out) {
        StringBuilder r = new StringBuilder(out.length() + 256);
        int pos = 0;
        String open = "<w:style ";
        for (int i = out.indexOf(open); i >= 0; i = out.indexOf(open, i + 1)) {
            int end = out.indexOf("</w:style>", i);
            int gt = out.indexOf('>', i);
            if (end < 0 || gt < 0 || gt > end) {
                continue;
            }
            String id = attrValue(out.substring(i, gt + 1), "w:styleId");
            String was = id == null ? null : sourceStyle(src, id);
            if (was == null) {
                continue;
            }
            String body = out.substring(gt + 1, end);
            if (was.indexOf("<w:pPr>") >= 0 && body.indexOf("<w:pPr>") < 0) {
                body = before(body, "<w:pPr></w:pPr>", new String[] {"<w:rPr>", "<w:tblPr>",
                    "<w:trPr>", "<w:tcPr>", "<w:tblStylePr"});
            }
            if (was.indexOf("<w:rPr>") >= 0 && body.indexOf("<w:rPr>") < 0) {
                body = before(body, "<w:rPr></w:rPr>", new String[] {"<w:tblPr>", "<w:trPr>",
                    "<w:tcPr>", "<w:tblStylePr"});
            }
            r.append(out, pos, gt + 1).append(body);
            pos = end;
            i = end;
        }
        return r.append(out.substring(pos)).toString();
    }

    private static String sourceStyle(String src, String id) {
        String mark = "w:styleId=\"" + id + "\"";
        int at = src.indexOf(mark);
        if (at < 0) {
            return null;
        }
        int lt = src.lastIndexOf("<w:style ", at);
        int end = src.indexOf("</w:style>", at);
        return lt < 0 || end < 0 ? null : src.substring(lt, end);
    }

    /// `body` with `add` before the first of `after` it holds, or at its end.
    private static String before(String body, String add, String[] after) {
        int at = body.length();
        for (String a : after) {
            int k = body.indexOf(a);
            if (k >= 0 && k < at) {
                at = k;
            }
        }
        return body.substring(0, at) + add + body.substring(at);
    }

    /// The writer's separator note of `kind` replaced by the source's, which the model never
    /// edits, keeping the writer's id so the settings still name it.
    private static String separatorNotes(String src, String out, String kind) {
        String mark = "w:type=\"" + kind + "\"";
        int[] s = noteAt(src, mark);
        int[] o = noteAt(out, mark);
        if (s == null || o == null) {
            return out;
        }
        String note = src.substring(s[0], s[1]);
        String id = attrValue(out.substring(o[0], o[1]), "w:id");
        String had = attrValue(note, "w:id");
        if (id == null || had == null) {
            return out;
        }
        int gt = note.indexOf('>');
        String head = note.substring(0, gt);
        int at = head.indexOf("w:id=\"" + had + "\"");
        if (at < 0) {
            return out;
        }
        note = head.substring(0, at) + "w:id=\"" + id + "\"" + head.substring(at + 7 + had.length())
                + note.substring(gt);
        return out.substring(0, o[0]) + note + out.substring(o[1]);
    }

    /// The bounds of the first `w:footnote` or `w:endnote` whose start tag holds `mark`.
    private static int[] noteAt(String xml, String mark) {
        String[] names = {"w:footnote", "w:endnote"};
        for (String n : names) {
            String open = '<' + n + ' ';
            int i = xml.indexOf(open);
            int gt = i < 0 ? -1 : xml.indexOf('>', i);
            while (gt > 0 && xml.substring(i, gt).indexOf(mark) < 0) {
                i = xml.indexOf(open, gt);
                gt = i < 0 ? -1 : xml.indexOf('>', i);
            }
            if (gt > 0) {
                if (xml.charAt(gt - 1) == '/') {
                    return new int[] {i, gt + 1};
                }
                String close = "</" + n + '>';
                int end = xml.indexOf(close, gt);
                return end < 0 ? null : new int[] {i, end + close.length()};
            }
        }
        return null;
    }

    private static String attrValue(String tag, String name) {
        int gt = tag.indexOf('>');
        String head = gt < 0 ? tag : tag.substring(0, gt);
        int at = head.indexOf(' ' + name + "=\"");
        if (at < 0) {
            return null;
        }
        int from = at + name.length() + 3;
        int end = head.indexOf('"', from);
        return end < 0 ? null : head.substring(from, end);
    }

    /// The source settings with the ids its note properties name moved onto the ids the
    /// writer gave the same separator notes. Word numbers them 0 and 1, the writer -1 and 0,
    /// so without this the source's list names a footnote of the text, and is dropped.
    private static String settingsNoteIds(String settings, Map<String, byte[]> src,
            Map<String, byte[]> out, String srcMain, String outMain) {
        String r = noteIds(settings, "w:footnotePr", "w:footnote", src, out, srcMain, outMain,
                "footnotes");
        return noteIds(r, "w:endnotePr", "w:endnote", src, out, srcMain, outMain, "endnotes");
    }

    private static String noteIds(String settings, String qname, String child,
            Map<String, byte[]> src, Map<String, byte[]> out, String srcMain, String outMain,
            String rel) {
        String e = RawXml.element(settings, qname);
        String sp = related(src, srcMain, rel);
        String op = related(out, outMain, rel);
        if (e == null || sp == null || op == null) {
            return settings;
        }
        String sn = str(src.get(sp));
        String on = str(out.get(op));
        String open = '<' + child + ' ';
        StringBuilder b = new StringBuilder();
        int last = 0;
        for (int i = e.indexOf(open); i >= 0; i = e.indexOf(open, i + 1)) {
            int gt = e.indexOf('>', i);
            if (gt < 0) {
                return settings;
            }
            String had = attrValue(e.substring(i, gt + 1), "w:id");
            if (had == null) {
                continue;
            }
            String kind = noteType(sn, child, had);
            int[] o = kind == null ? null : noteAt(on, "w:type=\"" + kind + "\"");
            String id = o == null ? null : attrValue(on.substring(o[0], o[1]), "w:id");
            int at = e.indexOf("w:id=\"" + had + "\"", i);
            if (id == null || at < 0 || at > gt) {
                return settings;
            }
            b.append(e.substring(last, at)).append("w:id=\"").append(id).append('"');
            last = at + 7 + had.length();
        }
        if (last == 0) {
            return settings;
        }
        b.append(e.substring(last));
        int at = settings.indexOf(e);
        return settings.substring(0, at) + b + settings.substring(at + e.length());
    }

    /// The written notes part with each note's number-mark run (`w:footnoteRef` or
    /// `w:endnoteRef`) put back as the source note had it. The model has no inline for the
    /// mark, so the writer leaves it out and the note shows no number. Notes are paired by
    /// the order the two documents reference them, and only when both reference as many,
    /// since a note added or removed by an edit would pair every later one wrongly.
    static String noteMarks(String srcNotes, String outNotes, String srcDoc, String outDoc,
            String kind) {
        List<String> si = refIds(srcDoc, kind);
        List<String> oi = refIds(outDoc, kind);
        if (si.isEmpty() || oi.isEmpty()) {
            return outNotes;
        }
        String ref = "<w:" + kind + "Ref/>";
        Map<String, int[]> sb = noteBounds(srcNotes, kind);
        Map<String, int[]> ob = noteBounds(outNotes, kind);
        if (si.size() != oi.size()) {
            // an edit added or removed a note: order no longer pairs them, so pair a written
            // note only with the source note of its own id, and only while both say the same
            List<String> ps = new ArrayList<String>();
            List<String> po = new ArrayList<String>();
            for (String id : oi) {
                int[] s = sb.get(id);
                int[] o = ob.get(id);
                if (s != null && o != null && si.contains(id) && !po.contains(id)
                        && noteText(srcNotes.substring(s[0], s[1]))
                        .equals(noteText(outNotes.substring(o[0], o[1])))) {
                    ps.add(id);
                    po.add(id);
                }
            }
            si = ps;
            oi = po;
        }
        // insertion points in the written part, by position, so the copy is one pass
        Map<Integer, String> adds = new HashMap<Integer, String>();
        for (int k = 0; k < si.size(); k++) {
            int[] s = sb.get(si.get(k));
            int[] o = ob.get(oi.get(k));
            if (s == null || o == null) {
                continue;
            }
            String r = outNotes;
            String note = srcNotes.substring(s[0], s[1]);
            String wrote = r.substring(o[0], o[1]);
            int m = note.indexOf(ref);
            int pEnd = note.indexOf("</w:p>");
            if (m < 0 || pEnd < m || wrote.indexOf(ref) >= 0) {
                continue;
            }
            int rs = Math.max(note.lastIndexOf("<w:r>", m), note.lastIndexOf("<w:r ", m));
            int re = note.indexOf("</w:r>", m);
            if (rs < 0 || re < 0) {
                continue;
            }
            String run = note.substring(rs, re + 6);
            int p = wrote.indexOf("<w:p>");
            int p2 = wrote.indexOf("<w:p ");
            if (p < 0 || (p2 >= 0 && p2 < p)) {
                p = p2;
            }
            int gt = p < 0 ? -1 : wrote.indexOf('>', p);
            if (gt < 0 || wrote.charAt(gt - 1) == '/') {
                continue;
            }
            int at = gt + 1;
            if (wrote.startsWith("<w:pPr", at)) {
                int pp = wrote.indexOf("</w:pPr>", at);
                if (pp < 0) {
                    continue;
                }
                at = pp + 8;
            }
            adds.put(Integer.valueOf(o[0] + at), run);
        }
        if (adds.isEmpty()) {
            return outNotes;
        }
        List<Integer> at = new ArrayList<Integer>(new TreeSet<Integer>(adds.keySet()));
        StringBuilder b = new StringBuilder(outNotes.length() + adds.size() * 64);
        int last = 0;
        for (Integer i : at) {
            b.append(outNotes.substring(last, i.intValue())).append(adds.get(i));
            last = i.intValue();
        }
        b.append(outNotes.substring(last));
        return b.toString();
    }

    /// The text of the `w:t` elements of a note, which tells whether two notes say the same.
    private static String noteText(String note) {
        StringBuilder b = new StringBuilder();
        for (int i = note.indexOf("<w:t"); i >= 0; i = note.indexOf("<w:t", i + 1)) {
            int gt = note.indexOf('>', i);
            if (gt < 0) {
                break;
            }
            char c = note.charAt(i + 4);
            if ((c != '>' && c != ' ') || note.charAt(gt - 1) == '/') {
                continue;
            }
            int end = note.indexOf("</w:t>", gt);
            if (end < 0) {
                break;
            }
            b.append(note.substring(gt + 1, end));
            i = end;
        }
        return b.toString();
    }

    /// The bounds of every `w:footnote` (or endnote) of `xml` by id, in one pass.
    private static Map<String, int[]> noteBounds(String xml, String kind) {
        Map<String, int[]> m = new HashMap<String, int[]>();
        String open = "<w:" + kind + ' ';
        String close = "</w:" + kind + '>';
        for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
            int gt = xml.indexOf('>', i);
            if (gt < 0) {
                break;
            }
            int end = xml.charAt(gt - 1) == '/' ? gt + 1 : xml.indexOf(close, gt);
            if (end < 0) {
                break;
            }
            if (xml.charAt(gt - 1) != '/') {
                end += close.length();
            }
            String id = attrValue(xml.substring(i, gt + 1), "w:id");
            if (id != null && !m.containsKey(id)) {
                m.put(id, new int[] {i, end});
            }
            i = end - 1;
        }
        return m;
    }

    /// The ids of the `w:footnoteReference` (or endnote) elements of `doc`, in order.
    private static List<String> refIds(String doc, String kind) {
        List<String> ids = new ArrayList<String>();
        String open = "<w:" + kind + "Reference ";
        for (int i = doc.indexOf(open); i >= 0; i = doc.indexOf(open, i + 1)) {
            int gt = doc.indexOf('>', i);
            if (gt < 0) {
                break;
            }
            String id = attrValue(doc.substring(i, gt + 1), "w:id");
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    /// The `w:type` of the note `child` with id `id` in `notes`, or null.
    private static String noteType(String notes, String child, String id) {
        String open = '<' + child + ' ';
        for (int i = notes.indexOf(open); i >= 0; i = notes.indexOf(open, i + 1)) {
            int gt = notes.indexOf('>', i);
            if (gt < 0) {
                return null;
            }
            String tag = notes.substring(i, gt + 1);
            if (id.equals(attrValue(tag, "w:id"))) {
                return attrValue(tag, "w:type");
            }
        }
        return null;
    }

    /// The settings' note properties name the separator notes by id; the writer's are -1
    /// and 0, so properties naming any other id are left out rather than pointing at a
    /// footnote of the text.
    private static String separatorsOnly(String settings, String qname, String child,
            Set<String> typedNotes) {
        String e = RawXml.element(settings, qname);
        if (e == null) {
            return settings;
        }
        String open = '<' + child + ' ';
        for (int i = e.indexOf(open); i >= 0; i = e.indexOf(open, i + 1)) {
            int gt = e.indexOf('>', i);
            int id = e.indexOf("w:id=\"", i);
            if (gt < 0 || id < 0 || id > gt) {
                continue;
            }
            int end = e.indexOf('"', id + 6);
            String v = end < 0 ? "" : e.substring(id + 6, end);
            if (!typedNotes.contains(child + ':' + v)) {
                return RawXml.replace(settings, qname, "");
            }
        }
        return settings;
    }

    private static void carryFrom(Map<String, byte[]> src, Map<String, byte[]> out, String owner,
            String srcRels, byte[] outRels, Map<String, byte[]> carried, Map<String, String> moved,
            StringBuilder extra, int[] ids) {
        byte[] rels = src.get(srcRels);
        if (rels == null) {
            return;
        }
        Set<String> outTypes = new HashSet<String>();
        for (Map<String, String> r : tags(outRels, "Relationship")) {
            outTypes.add(r.get("Type"));
        }
        for (Map<String, String> r : tags(rels, "Relationship")) {
            String type = r.get("Type");
            String target = r.get("Target");
            if (type == null || target == null || "External".equals(r.get("TargetMode"))) {
                continue;
            }
            String kind = tail(type);
            boolean appProps = "extendedProperties".equals(kind) || "extended-properties".equals(kind);
            if (!appProps && !in(kind, CARRY) && !in(kind, PRESENTATION_CARRY)
                    && !rootWrapped(owner, type)) {
                continue;
            }
            if (appProps) {
                // a Strict package names it in its own namespace; the copy is transitional
                type = EP_REL;
            }
            String path = ZipParts.resolve(owner, target);
            if (!src.containsKey(path) || moved.containsKey(path)) {
                continue;
            }
            // the writer makes one of these itself; only custom XML data comes in many, and the
            // bibliography among it is the writer's own
            if (outTypes.contains(type)
                    && (!"customXml".equals(kind) || str(src.get(path)).indexOf("/bibliography") >= 0)) {
                continue;
            }
            String placed = carryPart(src, out, path, carried, moved);
            if (appProps) {
                carried.put(placed, appProperties(src.get(path)));
            }
            extra.append("<Relationship Id=\"rIdCn1P").append(ids[0]++).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"/").append(attr(placed)).append("\"/>");
        }
    }

    private static final String EP_REL =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties";

    /// The relationship type prefix of Dell Data Protection's encryption wrapper.
    private static final String DDP_RELS = "http://schemas.dell.com/ddp/2016/relationships/";

    /// Whether `type`, off the package root (`owner` empty), names the document an encryption
    /// agent wrapped into the package, or that agent's metadata about it: the encrypted original
    /// (`xenFile`) is the user's real document, opaque to the model, so dropping it would lose
    /// it, and neither depends on anything the writer regenerates. The agent's seal (`hmacFile`)
    /// stays out on purpose, see [#rootSeal(Map, String)].
    private static boolean rootWrapped(String owner, String type) {
        return owner.length() == 0 && type.startsWith(DDP_RELS)
                && (type.endsWith("/xenFile") || type.endsWith("/metadataFile"));
    }

    /// Whether `part` is the target of a package-root relationship to an encryption agent's
    /// seal: a hash of the package content as it was read, which any save rewrites, so the
    /// carry leaves it out (a copy would be stale, claiming the saved content was tampered
    /// with) and its absence is no loss.
    private static boolean rootSeal(Map<String, byte[]> src, String part) {
        for (Map<String, String> r : tags(src.get(ROOT_RELS), "Relationship")) {
            String type = r.get("Type");
            String target = r.get("Target");
            if (type != null && target != null && type.startsWith(DDP_RELS)
                    && type.endsWith("/hmacFile") && part.equals(ZipParts.resolve("", target))) {
                return true;
            }
        }
        return false;
    }

    /// The application properties (`docProps/app.xml`) still true of a document the writer
    /// saved: what names its setting rather than its content. The statistics (pages, words,
    /// characters, lines, editing time), the titles of its parts and the saving application
    /// describe the file as it was, so they are left out rather than written stale; the next
    /// application to save recomputes them.
    static final String[] APP_PROPERTIES_KEPT = {"Template", "Manager", "Company", "HyperlinkBase"};

    /// `source`, an application properties part in either the transitional or the Strict
    /// namespace, reduced to [#APP_PROPERTIES_KEPT] in the transitional namespace.
    static byte[] appProperties(byte[] source) {
        String x = source == null ? "" : str(source);
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Properties xmlns=\"" + EP + "\" xmlns:vt=\"" + VT + "\">");
        for (String name : APP_PROPERTIES_KEPT) {
            String v = simpleElement(x, name);
            if (v != null && v.length() > 0) {
                b.append('<').append(name).append('>').append(v).append("</").append(name).append('>');
            }
        }
        return utf8(b.append("</Properties>").toString());
    }

    /// The raw (still escaped) text of the first element called `name`, with or without a
    /// prefix, holding text alone; null when there is none.
    private static String simpleElement(String x, String name) {
        int from = 0;
        while (true) {
            int lt = x.indexOf('<', from);
            if (lt < 0) {
                return null;
            }
            int gt = x.indexOf('>', lt);
            if (gt < 0) {
                return null;
            }
            String tag = x.substring(lt + 1, gt);
            int colon = tag.indexOf(':');
            String local = colon >= 0 ? tag.substring(colon + 1) : tag;
            if (local.equals(name)) {
                int end = x.indexOf("</" + tag + '>', gt);
                if (end < 0) {
                    return null;
                }
                String v = x.substring(gt + 1, end);
                return v.indexOf('<') >= 0 ? null : v;
            }
            from = gt;
        }
    }

    /// Carries, verbatim, every header and footer part the source document relates to but
    /// no section names (an unused even or first-page variant): the model never reads such a
    /// part, so without this it would vanish on save. The part goes in with its own
    /// relationships under a fresh id that nothing references, exactly as unused as it was.
    private static void orphanHeaderFooters(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved) {
        byte[] rels = src.get(relsOf(srcMain));
        if (rels == null || !srcMain.endsWith("document.xml")) {
            return;
        }
        String body = str(src.get(srcMain));
        StringBuilder extra = new StringBuilder();
        int n = 1;
        for (Map<String, String> r : tags(rels, "Relationship")) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null
                    || "External".equals(r.get("TargetMode"))) {
                continue;
            }
            String kind = tail(type);
            if (!"header".equals(kind) && !"footer".equals(kind)) {
                continue;
            }
            if (body.indexOf("\"" + id + "\"") >= 0) {
                continue;
            }
            String path = ZipParts.resolve(srcMain, target);
            if (!src.containsKey(path) || moved.containsKey(path)) {
                continue;
            }
            String placed = carryPart(src, out, path, carried, moved);
            extra.append("<Relationship Id=\"rIdCn1Hf").append(n++).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"/").append(attr(placed))
                    .append("\"/>");
        }
        // a header or footer part no relationship reaches at all still goes back, related
        // from the main part and as unused as before
        String dir = srcMain.substring(0, srcMain.lastIndexOf('/') + 1);
        Map<String, String> ov = new HashMap<String, String>();
        Map<String, String> def = new HashMap<String, String>();
        contentTypes(src.get(CT), ov, def);
        for (String path : new ArrayList<String>(src.keySet())) {
            String type = typeOf(path, ov, def);
            if (moved.containsKey(path) || type == null || !path.startsWith(dir)
                    || path.indexOf('/', dir.length()) >= 0) {
                continue;
            }
            String kind = type.endsWith("wordprocessingml.header+xml") ? "header"
                    : type.endsWith("wordprocessingml.footer+xml") ? "footer" : null;
            boolean typed = kind != null;
            if (kind == null && type.endsWith("/xml")) {
                // a part whose content type was never declared: it goes back as it came,
                // reached by nothing, since a relationship would demand the header type
                String head = str(src.get(path));
                head = head.substring(0, Math.min(head.length(), 400));
                kind = head.indexOf("<w:hdr ") >= 0 ? "header"
                        : head.indexOf("<w:ftr ") >= 0 ? "footer" : null;
            }
            if (kind == null || reached(src, path)) {
                continue;
            }
            String placed = carryPart(src, out, path, carried, moved);
            if (!typed) {
                continue;
            }
            extra.append("<Relationship Id=\"rIdCn1Hf").append(n++).append("\" Type=\"")
                    .append("http://schemas.openxmlformats.org/officeDocument/2006/relationships/")
                    .append(kind).append("\" Target=\"/").append(attr(placed)).append("\"/>");
        }
        if (extra.length() > 0) {
            String relPart = relsOf(outMain);
            byte[] cur = result.get(relPart);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relPart, insertBefore(cur, RELS_END, extra));
        }
    }

    /// Whether any relationship part of the source targets the given part.
    private static boolean reached(Map<String, byte[]> src, String path) {
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String k = e.getKey();
            if (!k.endsWith(".rels")) {
                continue;
            }
            int slash = k.lastIndexOf("_rels/");
            if (slash < 0) {
                continue;
            }
            String owner = k.substring(0, slash) + k.substring(slash + 6, k.length() - 5);
            for (Map<String, String> r : tags(e.getValue(), "Relationship")) {
                String t = r.get("Target");
                if (t != null && !"External".equals(r.get("TargetMode"))
                        && path.equals(ZipParts.resolve(owner, t))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The prefix a Word writer gives a relationship id it kept from the source in markup it
    /// wrote back as read; the rest of the id is the source's own.
    private static final String KEPT_ID = "rIdCn1K";

    /// Adds to the written main part's relationships every source relationship its kept
    /// markup names (an id prefixed with [#KEPT_ID]), copying the part each one targets.
    private static void keptRelationships(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved) {
        String body = str(out.get(outMain));
        if (body.indexOf(KEPT_ID) < 0) {
            return;
        }
        Set<String> wanted = new LinkedHashSet<String>();
        for (int i = body.indexOf("\"" + KEPT_ID); i >= 0; i = body.indexOf("\"" + KEPT_ID, i + 1)) {
            int end = body.indexOf('"', i + 1);
            if (end > 0) {
                wanted.add(body.substring(i + 1 + KEPT_ID.length(), end));
            }
        }
        byte[] rels = src.get(relsOf(srcMain));
        if (rels == null) {
            return;
        }
        StringBuilder extra = new StringBuilder();
        Set<String> drawings = new HashSet<String>();
        for (Map<String, String> r : tags(rels, "Relationship")) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null || !wanted.contains(id)) {
                continue;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            if (!external) {
                String path = ZipParts.resolve(srcMain, target);
                if (!src.containsKey(path)) {
                    continue;
                }
                String to = moved.get(path);
                target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
                if (type.endsWith("/diagramData") && to == null) {
                    keptDiagramDrawing(src, out, srcMain, rels, path, target.substring(1), carried,
                            moved, drawings, extra);
                }
            }
            extra.append("<Relationship Id=\"").append(attr(KEPT_ID + id)).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"").append(attr(target)).append('"');
            if (external) {
                extra.append(" TargetMode=\"External\"");
            }
            extra.append("/>");
        }
        if (extra.length() > 0) {
            String relPart = relsOf(outMain);
            byte[] cur = result.get(relPart);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relPart, insertBefore(cur, RELS_END, extra));
        }
    }

    /// Carries the drawing of a kept SmartArt diagram whose data part `dataPath` was just copied
    /// to `placed`: the data part names its drawing by a relationship of the main part
    /// (`dataModelExt relId`) that the kept markup never names. The copy is pointed at a kept
    /// id for it, and that relationship joins `extra` once (`drawings` records it).
    private static void keptDiagramDrawing(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, byte[] rels, String dataPath, String placed, Map<String, byte[]> carried,
            Map<String, String> moved, Set<String> drawings, StringBuilder extra) {
        String dm = str(src.get(dataPath));
        int ext = dm.indexOf("dataModelExt");
        String drawingId = ext < 0 ? null : attrAfter(dm.substring(ext), "relId=\"");
        if (drawingId == null || drawingId.length() == 0) {
            return;
        }
        Map<String, String> r = null;
        for (Map<String, String> c : tags(rels, "Relationship")) {
            if (drawingId.equals(c.get("Id")) && c.get("Target") != null && c.get("Type") != null
                    && !"External".equals(c.get("TargetMode"))) {
                r = c;
                break;
            }
        }
        if (r == null) {
            return;
        }
        String path = ZipParts.resolve(srcMain, r.get("Target"));
        if (!src.containsKey(path)) {
            return;
        }
        carried.put(placed, utf8(dm.substring(0, ext) + replaceFirstAttr(dm.substring(ext),
                "relId=\"" + drawingId + "\"", "relId=\"" + KEPT_ID + "Dsp" + drawingId + "\"")));
        if (!drawings.add(drawingId)) {
            return;
        }
        String to = moved.get(path);
        String dest = to != null ? to : carryPart(src, out, path, carried, moved);
        extra.append("<Relationship Id=\"").append(attr(KEPT_ID + "Dsp" + drawingId))
                .append("\" Type=\"").append(attr(r.get("Type"))).append("\" Target=\"/")
                .append(attr(dest)).append("\"/>");
    }

    /// [#keptRelationships] for the other parts the writer wrote (headers and footers): there a
    /// kept id reads `KEPT_ID` + the source part's file name + `-` + the source id, the source
    /// part sitting beside the main part, and each relationship it names is copied from that
    /// part's relationships into the written part's own.
    private static void keptPartRelationships(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, Map<String, byte[]> result,
            Map<String, byte[]> carried, Map<String, String> moved) {
        String dir = srcMain.substring(0, srcMain.lastIndexOf('/') + 1);
        String mark = "\"" + KEPT_ID;
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String part = e.getKey();
            if (part.equals(outMain) || !part.endsWith(".xml")) {
                continue;
            }
            String body = str(e.getValue());
            if (body.indexOf(mark) < 0) {
                continue;
            }
            Map<String, Set<String>> wanted = new LinkedHashMap<String, Set<String>>();
            for (int i = body.indexOf(mark); i >= 0; i = body.indexOf(mark, i + 1)) {
                int end = body.indexOf('"', i + 1);
                int sep = body.indexOf(".xml-", i);
                if (end < 0 || sep < 0 || sep > end) {
                    continue;
                }
                String name = body.substring(i + mark.length(), sep + 4);
                Set<String> ids = wanted.get(name);
                if (ids == null) {
                    ids = new LinkedHashSet<String>();
                    wanted.put(name, ids);
                }
                ids.add(body.substring(sep + 5, end));
            }
            StringBuilder extra = new StringBuilder();
            for (Map.Entry<String, Set<String>> w : wanted.entrySet()) {
                keptPartRelationships(src, out, dir + w.getKey(), w.getKey(), w.getValue(),
                        carried, moved, extra);
            }
            if (extra.length() > 0) {
                String relPart = relsOf(part);
                byte[] cur = result.get(relPart);
                if (cur == null) {
                    cur = out.get(relPart);
                }
                if (cur == null) {
                    cur = utf8(RELS_HEAD + RELS_END);
                }
                result.put(relPart, insertBefore(cur, RELS_END, extra));
            }
        }
    }

    /// Appends to `extra` the relationships of source part `owner` whose ids are in `ids`,
    /// each renamed `KEPT_ID` + `name` + `-` + id, carrying the parts they target.
    private static void keptPartRelationships(Map<String, byte[]> src, Map<String, byte[]> out,
            String owner, String name, Set<String> ids, Map<String, byte[]> carried,
            Map<String, String> moved, StringBuilder extra) {
        byte[] rels = src.get(relsOf(owner));
        if (rels == null) {
            return;
        }
        for (Map<String, String> r : tags(rels, "Relationship")) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null || !ids.contains(id)) {
                continue;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            if (!external) {
                String path = ZipParts.resolve(owner, target);
                if (!src.containsKey(path)) {
                    continue;
                }
                String to = moved.get(path);
                target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
            }
            extra.append("<Relationship Id=\"").append(attr(KEPT_ID + name + "-" + id))
                    .append("\" Type=\"").append(attr(type)).append("\" Target=\"")
                    .append(attr(target)).append('"');
            if (external) {
                extra.append(" TargetMode=\"External\"");
            }
            extra.append("/>");
        }
    }

    /// The graphic data kinds the presentation model reads; every other graphic frame on a
    /// slide -- SmartArt, an embedded object, an ActiveX control -- is left out of the model.
    private static final String[] READ_FRAMES = {"/drawingml/2006/table\"", "/drawingml/2006/chart\""};

    /// `out` with each source slide's graphic frames the presentation model left out
    /// written back into the slide at the same place in the deck, verbatim. Such a frame was
    /// never in the model, so no edit can have touched it. Its relationship ids get the
    /// [#KEPT_ID] prefix and are recorded in `kept` as {written slide, source slide, source id}
    /// for [#keptFrameRelationships], which copies the parts they name (a diagram's data,
    /// layout, colors and style, an object's payload and preview). A diagram's data names its
    /// drawing by a relationship of the slide, not of its own; that one is recorded too, and in
    /// `dataParts` as {data part, source id} for [#keptDiagramDrawings]. Slides are paired by
    /// the source part each was read from (`sources`, one per written slide), so a reordered
    /// slide keeps its frames and a new one gets none; with no `sources`, by place, and only
    /// while the slide count is unchanged.
    private static Map<String, byte[]> keptFrames(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String outMain, List<String> sources, List<String[]> kept,
            List<String[]> dataParts) {
        if (srcMain == null || outMain == null) {
            return out;
        }
        List<String> srcSlides = slideOrder(src, srcMain);
        List<String> outSlides = slideOrder(out, outMain);
        List<String> pairs = sources;
        if (pairs == null) {
            pairs = srcSlides.size() == outSlides.size() ? srcSlides : new ArrayList<String>();
        }
        Set<String> used = new HashSet<String>();
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>(out);
        for (int i = 0; i < outSlides.size() && i < pairs.size(); i++) {
            String sp = pairs.get(i);
            String op = outSlides.get(i);
            // a source slide pairs with one written slide at most: a duplicate is a new slide
            if (sp == null || !srcSlides.contains(sp) || !used.add(sp)) {
                continue;
            }
            String o = str(out.get(op));
            String s = str(src.get(sp));
            if (o.indexOf(KEPT_ID) >= 0 || o.indexOf("</p:spTree>") < 0) {
                continue;
            }
            List<int[]> kids = slideTreeChildren(s);
            String slide = o;
            int nextId = maxShapeId(o) + 1;
            Set<String> taken = shapeIds(o);
            for (int k = 0; k < kids.size(); k++) {
                String frame = s.substring(kids.get(k)[0], kids.get(k)[1]);
                if (!keptFrame(frame) || modelReadsFrame(frame, sp, src, o, k)) {
                    continue;
                }
                List<String> ids = new ArrayList<String>();
                frame = keptIds(frame, sp, src, ids, dataParts);
                String was = attrValue(firstTag(frame, "cNvPr"), "id");
                // the source id stays while it is free, so timing that targets the frame holds
                if (was != null && !taken.add(was)) {
                    while (!taken.add(String.valueOf(nextId))) {
                        nextId++;
                    }
                    frame = replaceOnce(frame, "cNvPr id=\"" + was + "\"", "cNvPr id=\""
                            + (nextId++) + "\"");
                }
                String anchor = k == 0 ? null : attrValue(firstTag(s.substring(kids.get(k - 1)[0],
                        kids.get(k - 1)[1]), "cNvPr"), "name");
                for (String id : ids) {
                    kept.add(new String[] {op, sp, id});
                }
                slide = insertAfterNamed(slide, anchor, frame);
            }
            slide = sourceTiming(slide, s, sp, src, op, kept, dataParts);
            if (!slide.equals(o)) {
                result.put(op, utf8(withNamespaces(slide, s)));
            }
        }
        for (String op : outSlides) {
            String o = str(result.get(op));
            if (o.indexOf(TIMING_MARK) >= 0) {
                result.put(op, utf8(replaceOnce(o, TIMING_MARK, "")));
            }
        }
        return result;
    }

    /// The `p:cNvPr` ids on a slide.
    private static Set<String> shapeIds(String slide) {
        Set<String> ids = new HashSet<String>();
        for (Map<String, String> t : rawTags(slide, "<p:cNvPr ")) {
            if (t.get("id") != null) {
                ids.add(t.get("id"));
            }
        }
        return ids;
    }

    /// The comment the presentation writer puts where a slide's timing goes when its builds
    /// are unedited since the read.
    private static final String TIMING_MARK = "<!--cn1-timing-read-->";

    /// `written` with the source slide's `p:timing` (part `sp` of `src`) in place of its own,
    /// its relationships recorded in `kept` for the written slide `op`, when the writer
    /// marked the builds unedited and every shape the source timing targets is still on the
    /// written slide under the same id; otherwise `written` as it is, minus the mark. The
    /// source timing holds what the builds do not (sounds, motion paths, triggers, the
    /// effects the model reads as a fade).
    private static String sourceTiming(String written, String source, String sp,
            Map<String, byte[]> src, String op, List<String[]> kept, List<String[]> dataParts) {
        int mark = written.indexOf(TIMING_MARK);
        if (mark < 0) {
            return written;
        }
        String rest = written.substring(mark + TIMING_MARK.length());
        String head = written.substring(0, mark);
        int ts = source.indexOf("<p:timing");
        int te = source.indexOf("</p:timing>");
        if (ts < 0 || te < ts || source.indexOf("<p:timing", ts + 1) >= 0) {
            return head + rest;
        }
        String timing = source.substring(ts, te + 11);
        Set<String> ids = shapeIds(written);
        String[] targets = {"<p:spTgt ", "<p:bldP ", "<p:bldDgm ", "<p:bldOleChart ",
            "<p:bldGraphic "};
        for (String tag : targets) {
            for (Map<String, String> t : rawTags(timing, tag)) {
                if (!ids.contains(t.get("spid"))) {
                    return head + rest;
                }
            }
        }
        if (rest.startsWith("<p:timing")) {
            int end = rest.indexOf("</p:timing>");
            if (end < 0) {
                return head + rest;
            }
            rest = rest.substring(end + 11);
        }
        // a sound the timing plays is a relationship of the slide: copied like a kept frame's
        List<String> rels = new ArrayList<String>();
        timing = keptIds(timing, sp, src, rels, dataParts);
        for (String id : rels) {
            kept.add(new String[] {op, sp, id});
        }
        return head + timing + rest;
    }

    /// Whether the presentation model reads the graphic frame `frame` of the source slide
    /// `slide` after all, so the model's own element (carried as read while unedited) stands
    /// for it: an embedded object with a preview picture or none at all, and a SmartArt
    /// diagram whose data names a drawing the slide relates to. Such a frame is never written
    /// back a second time. The written slide is `written`; `place` is the frame's place in
    /// the source shape tree.
    private static boolean modelReadsFrame(String frame, String slide, Map<String, byte[]> src,
            String written, int place) {
        if (frame.indexOf("legacyDrawing") >= 0
                && written.indexOf("<!--cn1-src " + place + " ") >= 0) {
            // read as an element without a picture (a legacy VML frame) whose source markup
            // the written slide marks for this place
            return true;
        }
        if (frame.indexOf("oleObj") >= 0) {
            // one with no preview at all is read as an element without a picture, which the
            // written slide marks for the source markup to be put back in its place
            return frame.indexOf("<p:pic") < 0 && frame.indexOf(":pic>") < 0
                    && written.indexOf("<!--cn1-src " + place + " ") >= 0
                    || frame.indexOf("<p:pic") >= 0 && frame.indexOf("r:embed=\"") >= 0;
        }
        int rel = frame.indexOf("relIds");
        if (rel < 0) {
            return false;
        }
        List<Map<String, String>> rels = tags(src.get(relsOf(slide)), "Relationship");
        Map<String, String> dm = relById(rels, attrAfter(frame.substring(rel), ":dm=\""));
        byte[] data = dm == null || dm.get("Target") == null ? null
                : src.get(ZipParts.resolve(slide, dm.get("Target")));
        String xml = data == null ? null : str(data);
        int ext = xml == null ? -1 : xml.indexOf("dataModelExt");
        Map<String, String> drawing = ext < 0 ? null
                : relById(rels, attrAfter(xml.substring(ext), "relId=\""));
        if (drawing != null && drawing.get("Target") != null
                && !"External".equals(drawing.get("TargetMode"))
                && hasShape(src.get(ZipParts.resolve(slide, drawing.get("Target"))))) {
            return true;
        }
        // a placeholder frame without a drawing is read as an element without a picture,
        // which the written slide marks for the source markup to be put back in its place;
        // the reader makes such an element of no other diagram frame, so nothing else marks
        return written.indexOf("<!--cn1-src " + place + " ") >= 0;
    }

    // whether a diagram drawing part holds a shape, which the reader then reads
    private static boolean hasShape(byte[] drawing) {
        return drawing != null && str(drawing).indexOf("spPr") >= 0;
    }

    /// Whether a top-level slide element is a graphic frame the model does not read.
    private static boolean keptFrame(String xml) {
        if (!xml.startsWith("<p:graphicFrame") || xml.indexOf("cNvPr") < 0) {
            return false;
        }
        int at = xml.indexOf("<a:graphicData");
        int end = at < 0 ? -1 : tagEnd(xml, at);
        if (end < 0) {
            return false;
        }
        String tag = xml.substring(at, end);
        for (String r : READ_FRAMES) {
            if (tag.indexOf(r) >= 0) {
                return false;
            }
        }
        return true;
    }

    /// `frame` with each `r:` attribute's relationship id given the [#KEPT_ID] prefix; the
    /// source ids are added to `ids`, with the drawing of a diagram, which is also added to
    /// `dataParts`.
    private static String keptIds(String frame, String slide, Map<String, byte[]> src,
            List<String> ids, List<String[]> dataParts) {
        Map<String, String> targets = new HashMap<String, String>();
        for (Map<String, String> r : tags(src.get(relsOf(slide)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null
                    && !"External".equals(r.get("TargetMode"))) {
                targets.put(r.get("Id"), ZipParts.resolve(slide, r.get("Target")));
            }
        }
        StringBuilder b = new StringBuilder();
        int from = 0;
        for (int i = frame.indexOf(" r:"); i >= 0; i = frame.indexOf(" r:", i + 1)) {
            int eq = frame.indexOf("=\"", i);
            int gap = frame.indexOf(' ', i + 1);
            if (eq < 0 || gap >= 0 && gap < eq) {
                continue;
            }
            int end = frame.indexOf('"', eq + 2);
            if (end < 0) {
                break;
            }
            String id = frame.substring(eq + 2, end);
            b.append(frame, from, eq + 2).append(attr(KEPT_ID + id));
            ids.add(id);
            from = end;
            String data = frame.startsWith(" r:dm=", i) ? targets.get(id) : null;
            if (data != null) {
                String drawing = attrValue(firstTag(str(src.get(data)), "dataModelExt"), "relId");
                if (drawing != null && targets.get(drawing) != null) {
                    ids.add(drawing);
                    dataParts.add(new String[] {data, drawing});
                }
            }
        }
        return b.append(frame.substring(from)).toString();
    }

    /// Points each carried diagram data part recorded by [#keptFrames] at its drawing's kept
    /// relationship id.
    private static void keptDiagramDrawings(List<String[]> dataParts, Map<String, byte[]> carried,
            Map<String, String> moved) {
        for (String[] d : dataParts) {
            String placed = moved.get(d[0]);
            byte[] data = placed == null ? null : carried.get(placed);
            if (data != null) {
                carried.put(placed, utf8(replaceOnce(str(data), "relId=\"" + d[1] + "\"",
                        "relId=\"" + attr(KEPT_ID + d[1]) + "\"")));
            }
        }
    }

    /// Adds to each written slide the source relationships [#keptFrames] recorded for it, under
    /// their kept ids, copying the parts they target.
    private static void keptFrameRelationships(Map<String, byte[]> src, Map<String, byte[]> out,
            List<String[]> kept, Map<String, byte[]> result, Map<String, byte[]> carried,
            Map<String, String> moved) {
        Map<String, StringBuilder> extra = new LinkedHashMap<String, StringBuilder>();
        Set<String> done = new HashSet<String>();
        for (String[] k : kept) {
            if (!done.add(k[0] + '\n' + k[2])) {
                continue;
            }
            Map<String, String> r = null;
            for (Map<String, String> t : tags(src.get(relsOf(k[1])), "Relationship")) {
                if (r == null && k[2].equals(t.get("Id"))) {
                    r = t;
                }
            }
            String target = r == null || r.get("Type") == null ? null : r.get("Target");
            if (target == null) {
                continue;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            if (!external) {
                String path = ZipParts.resolve(k[1], target);
                if (!src.containsKey(path)) {
                    continue;
                }
                String to = moved.get(path);
                target = "/" + (to != null ? to : carryPart(src, out, path, carried, moved));
            }
            StringBuilder b = extra.get(k[0]);
            if (b == null) {
                b = new StringBuilder();
                extra.put(k[0], b);
            }
            b.append("<Relationship Id=\"").append(attr(KEPT_ID + k[2])).append("\" Type=\"")
                    .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(target))
                    .append('"');
            if (external) {
                b.append(" TargetMode=\"External\"");
            }
            b.append("/>");
        }
        for (Map.Entry<String, StringBuilder> e : extra.entrySet()) {
            String relPart = relsOf(e.getKey());
            byte[] cur = result.get(relPart);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relPart, insertBefore(cur, RELS_END, e.getValue()));
        }
    }

    /// The start and end of each element directly inside the first `p:spTree` of `xml`.
    private static List<int[]> slideTreeChildren(String xml) {
        List<int[]> r = new ArrayList<int[]>();
        int at = xml.indexOf("<p:spTree");
        int i = at < 0 ? -1 : tagEnd(xml, at);
        if (i < 0 || xml.charAt(i - 1) == '/') {
            return r;
        }
        i++;
        int depth = 0;
        int start = -1;
        while (i < xml.length()) {
            int lt = xml.indexOf('<', i);
            if (lt < 0 || lt + 1 >= xml.length()) {
                break;
            }
            String skip = xml.startsWith("<!--", lt) ? "-->"
                    : xml.startsWith("<![CDATA[", lt) ? "]]>" : null;
            if (skip != null) {
                int e = xml.indexOf(skip, lt);
                if (e < 0) {
                    break;
                }
                i = e + 3;
                continue;
            }
            int gt = tagEnd(xml, lt);
            if (gt < 0) {
                break;
            }
            char c = xml.charAt(lt + 1);
            if (c == '/') {
                if (depth == 0) {
                    return r;
                }
                depth--;
                if (depth == 0) {
                    r.add(new int[] {start, gt + 1});
                }
            } else if (c != '?' && c != '!') {
                if (xml.charAt(gt - 1) != '/') {
                    if (depth == 0) {
                        start = lt;
                    }
                    depth++;
                } else if (depth == 0) {
                    r.add(new int[] {lt, gt + 1});
                }
            }
            i = gt + 1;
        }
        return r;
    }

    /// The first start tag of `xml` whose local name is `local`, or an empty string.
    private static String firstTag(String xml, String local) {
        for (int i = xml.indexOf(local); i > 0; i = xml.indexOf(local, i + 1)) {
            char before = xml.charAt(i - 1);
            int after = i + local.length();
            if ((before == '<' || before == ':') && after < xml.length()
                    && (space(xml.charAt(after)) || xml.charAt(after) == '/'
                    || xml.charAt(after) == '>')) {
                int lt = xml.lastIndexOf('<', i);
                int gt = lt < 0 ? -1 : tagEnd(xml, lt);
                if (gt > i) {
                    return xml.substring(lt, gt + 1);
                }
            }
        }
        return "";
    }

    /// The largest `cNvPr` id in a written slide.
    private static int maxShapeId(String xml) {
        int max = 1;
        for (int i = xml.indexOf("cNvPr id=\""); i >= 0; i = xml.indexOf("cNvPr id=\"", i + 1)) {
            int end = xml.indexOf('"', i + 10);
            long n = end < 0 ? 0 : number(xml.substring(i + 10, end));
            if (n > max && n < 1000000) {
                max = (int) n;
            }
        }
        return max;
    }

    /// `slide` with `add` placed after the top-level element whose `cNvPr` is named `anchor`
    /// when exactly one is, else at the end of the shape tree.
    private static String insertAfterNamed(String slide, String anchor, String add) {
        if (anchor != null && anchor.length() > 0) {
            String key = "name=\"" + anchor + "\"";
            int at = slide.indexOf(key);
            if (at >= 0 && slide.indexOf(key, at + 1) < 0) {
                for (int[] k : slideTreeChildren(slide)) {
                    if (k[0] < at && at < k[1]) {
                        return slide.substring(0, k[1]) + add + slide.substring(k[1]);
                    }
                }
            }
        }
        int close = slide.lastIndexOf("</p:spTree>");
        return slide.substring(0, close) + add + slide.substring(close);
    }

    /// `slide` declaring on its root every namespace the source slide's root declares.
    private static String withNamespaces(String slide, String source) {
        Map<String, String> have = rootNamespaces(slide);
        StringBuilder add = new StringBuilder();
        for (Map.Entry<String, String> e : rootNamespaces(source).entrySet()) {
            if (!have.containsKey(e.getKey())) {
                add.append(' ').append(e.getKey()).append("=\"").append(attr(e.getValue()))
                        .append('"');
            }
        }
        int at = slide.indexOf("<p:sld");
        int end = at < 0 ? -1 : tagEnd(slide, at);
        if (add.length() == 0 || end < 0) {
            return slide;
        }
        return slide.substring(0, end) + add + slide.substring(end);
    }

    /// Workbook parts reached only through the workbook's relationships that the spreadsheet
    /// model does not hold: the XML maps tables bind their columns to.
    private static final String[] WORKBOOK_CARRY = {"xmlMaps"};

    /// Copies each source workbook part of a kind in [#WORKBOOK_CARRY] the written workbook
    /// does not have, with its relationships, and relates it to the written workbook.
    private static void workbookParts(Map<String, byte[]> src, String srcMain, String outMain,
            Map<String, byte[]> out, Map<String, byte[]> result, Map<String, byte[]> carried,
            Map<String, String> moved) {
        String relPart = relsOf(outMain);
        Set<String> have = new HashSet<String>();
        for (Map<String, String> r : tags(result.get(relPart), "Relationship")) {
            have.add(r.get("Type"));
        }
        StringBuilder rels = new StringBuilder();
        int n = 0;
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            String type = r.get("Type");
            String target = r.get("Target");
            if (type == null || target == null || "External".equals(r.get("TargetMode"))
                    || !in(tail(type), WORKBOOK_CARRY) || have.contains(type)) {
                continue;
            }
            String path = ZipParts.resolve(srcMain, target);
            if (!src.containsKey(path) || moved.containsKey(path)) {
                continue;
            }
            String placed = carryPart(src, out, path, carried, moved);
            n++;
            rels.append("<Relationship Id=\"rIdCn1W").append(n).append("\" Type=\"").append(attr(type))
                    .append("\" Target=\"/").append(attr(placed)).append("\"/>");
        }
        if (n > 0) {
            byte[] cur = result.get(relPart);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(relPart, insertBefore(cur, RELS_END, rels));
        }
    }

    /// The elements a workbook may hold after `externalReferences`, in schema order.
    private static final String[] AFTER_EXTERNAL = {"<definedNames", "<calcPr", "<oleSize",
        "<customWorkbookViews", "<pivotCaches", "<smartTagPr", "<smartTagTypes", "<webPublishing",
        "<fileRecoveryPr", "<webPublishObjects", "<extLst", "</workbook>"};

    /// The source workbook's links to other workbooks, which the spreadsheet model does not
    /// hold: each external link part is copied as written, with its relationships, and the
    /// written workbook names them in the source's order, so a formula's `[n]` still means
    /// the workbook it meant. Nothing happens when the written workbook has links of its own.
    private static void externalLinks(Map<String, byte[]> src, String srcMain, String outMain,
            Map<String, byte[]> out, Map<String, byte[]> result, Map<String, byte[]> carried,
            Map<String, String> moved) {
        List<Map<String, String>> refs = tags(src.get(srcMain), "externalReference");
        String book = str(result.get(outMain));
        if (refs.isEmpty() || book.indexOf("externalReference") >= 0) {
            return;
        }
        Map<String, String> targets = new HashMap<String, String>();
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null && r.get("Type") != null
                    && r.get("Type").endsWith("/externalLink") && !"External".equals(r.get("TargetMode"))) {
                targets.put(r.get("Id"), ZipParts.resolve(srcMain, r.get("Target")));
            }
        }
        StringBuilder rels = new StringBuilder();
        StringBuilder el = new StringBuilder("<externalReferences xmlns:r=\"")
                .append("http://schemas.openxmlformats.org/officeDocument/2006/relationships\">");
        int n = 0;
        for (Map<String, String> r : refs) {
            String path = targets.get(r.get("id"));
            if (path == null || !src.containsKey(path)) {
                // a link that cannot be carried would renumber every one after it
                return;
            }
            String placed = moved.get(path);
            if (placed == null) {
                placed = carryPart(src, out, path, carried, moved);
            }
            n++;
            rels.append("<Relationship Id=\"rIdCn1X").append(n).append("\" Type=\"")
                    .append("http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLink")
                    .append("\" Target=\"/").append(attr(placed)).append("\"/>");
            el.append("<externalReference r:id=\"rIdCn1X").append(n).append("\"/>");
        }
        el.append("</externalReferences>");
        int at = -1;
        for (int i = 0; i < AFTER_EXTERNAL.length && at < 0; i++) {
            at = book.indexOf(AFTER_EXTERNAL[i]);
        }
        if (at < 0) {
            return;
        }
        result.put(outMain, utf8(book.substring(0, at) + el + book.substring(at)));
        String relPart = relsOf(outMain);
        byte[] cur = result.get(relPart);
        if (cur == null) {
            cur = utf8(RELS_HEAD + RELS_END);
        }
        result.put(relPart, insertBefore(cur, RELS_END, rels));
    }

    /// Copies a part and, depth first, everything its relationships reach, renaming any that
    /// would collide with what the writer wrote.
    private static String carryPart(Map<String, byte[]> src, Map<String, byte[]> out, String path,
            Map<String, byte[]> carried, Map<String, String> moved) {
        String placed = path;
        for (int n = 1; out.containsKey(placed) || carried.containsKey(placed)
                || out.containsKey(relsOf(placed)); n++) {
            int dot = path.lastIndexOf('.');
            int slash = path.lastIndexOf('/');
            placed = dot > slash ? path.substring(0, dot) + "cn1p" + n + path.substring(dot)
                    : path + "cn1p" + n;
        }
        moved.put(path, placed);
        carried.put(placed, src.get(path));
        byte[] rels = src.get(relsOf(path));
        if (rels != null) {
            StringBuilder b = new StringBuilder(RELS_HEAD);
            String part = null;
            for (Map<String, String> r : tags(rels, "Relationship")) {
                String target = r.get("Target");
                if (target == null) {
                    continue;
                }
                boolean external = "External".equals(r.get("TargetMode"));
                // "#Sheet3!A1" is a place inside the document (a picture's link), not a part
                if (!external && !target.startsWith("#")) {
                    String child = ZipParts.resolve(path, target);
                    if (!src.containsKey(child)) {
                        // a target the source itself lacks (a master naming layouts that were
                        // stripped): the copy would point at nothing, or, renamed, at a part
                        // of the writer's that happens to have that name; the elements naming
                        // it go with it
                        if (part == null) {
                            part = str(src.get(path));
                        }
                        part = withoutRef(part, r.get("Id"));
                        continue;
                    }
                    String to = moved.get(child);
                    target = "/" + (to != null ? to : carryPart(src, out, child, carried, moved));
                }
                b.append("<Relationship Id=\"").append(attr(r.get("Id"))).append("\" Type=\"")
                        .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(target))
                        .append('"');
                if (external) {
                    b.append(" TargetMode=\"External\"");
                }
                b.append("/>");
            }
            carried.put(relsOf(placed), utf8(b.append(RELS_END).toString()));
            if (part != null) {
                carried.put(placed, utf8(part));
            }
        }
        return placed;
    }

    /// `xml` without the empty elements (a `p:sldLayoutId`) whose `r:` attribute names `id`.
    private static String withoutRef(String xml, String id) {
        if (id == null) {
            return xml;
        }
        String want = "=\"" + id + "\"";
        int at = xml.indexOf(want);
        while (at >= 0) {
            int open = xml.lastIndexOf('<', at);
            int close = xml.indexOf('>', at);
            int name = xml.lastIndexOf(" r:", at);
            if (open >= 0 && close > 0 && name > open && xml.charAt(close - 1) == '/'
                    && (xml.indexOf(" ", name + 1) < 0 || xml.indexOf(" ", name + 1) >= at)) {
                xml = xml.substring(0, open) + xml.substring(close + 1);
                at = xml.indexOf(want, open);
            } else {
                at = xml.indexOf(want, at + 1);
            }
        }
        return xml;
    }

    /// Every part an internal relationship of `src` names, folded by [#foldPart(String)].
    /// The parts (folded, see [#foldPart]) a chain of internal relationships leads to from
    /// the package's own relationships: those an application opening it can reach. A
    /// relationship of a kind content must name (see [#named]) counts only while it is named.
    static Set<String> reachable(Map<String, byte[]> src) {
        Map<String, String> relsByPart = new HashMap<String, String>();
        for (String name : src.keySet()) {
            int mark = name.lastIndexOf("_rels/");
            if (name.endsWith(".rels") && mark >= 0) {
                relsByPart.put(foldPart(name.substring(0, mark)
                        + name.substring(mark + "_rels/".length(), name.length() - ".rels".length())),
                        name);
            }
        }
        Set<String> seen = new HashSet<String>();
        List<String> todo = new ArrayList<String>();
        todo.add("");
        while (!todo.isEmpty()) {
            String part = todo.remove(todo.size() - 1);
            String rels = relsByPart.get(foldPart(part));
            if (rels == null) {
                continue;
            }
            for (Map<String, String> t : tags(src.get(rels), "Relationship")) {
                String target = t.get("Target");
                if (target != null && !"External".equals(t.get("TargetMode"))
                        && !target.startsWith("#") && named(src, part, t)) {
                    String child = ZipParts.resolve(part, target);
                    if (seen.add(foldPart(child))) {
                        todo.add(child);
                    }
                }
            }
        }
        return seen;
    }

    /// Content types (matched by substring) of parts Word drops when nothing reaches them.
    /// A chart is one for every OOXML application: PowerPoint, Excel and Word reach a chart only
    /// through the relationship a graphic frame names, so one no chain reaches (a leftover of a
    /// deleted slide) is drawn nowhere and left out of their saves.
    private static final String[] STRAY_DROPPED = {"wordprocessingml.fontTable", "customXml",
        "activeX", "diagramDrawing", "drawingml.chart+xml"};

    private static boolean strayDropped(String type) {
        if (type != null) {
            for (String k : STRAY_DROPPED) {
                if (type.indexOf(k) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Relationship kinds a part's content reaches only by naming the relationship's id: a
    /// control, an embedded object, a chunk, a diagram. The part is read only through that name.
    private static final String[] NAMED_KINDS = {"control", "activeXControlBinary", "oleObject",
        "aFChunk", "diagramData", "diagramDrawing"};

    /// Whether relationship `r` of `part` leads anywhere: always, unless its kind is one of
    /// [#NAMED_KINDS] and nothing names its id (a diagram drawing is named by its data part).
    private static boolean named(Map<String, byte[]> src, String part, Map<String, String> r) {
        String type = r.get("Type");
        String id = r.get("Id");
        if (type == null || id == null || !in(tail(type), NAMED_KINDS)) {
            return true;
        }
        String want = "\"" + id + "\"";
        byte[] owner = src.get(part);
        if (owner != null && str(owner).indexOf(want) >= 0) {
            return true;
        }
        if ("diagramDrawing".equals(tail(type))) {
            for (Map.Entry<String, byte[]> e : src.entrySet()) {
                if (e.getKey().endsWith(".xml") && e.getKey().indexOf("diagrams/data") >= 0
                        && str(e.getValue()).indexOf("relId=" + want) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    static Set<String> targeted(Map<String, byte[]> src) {
        Set<String> r = new HashSet<String>();
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String rels = e.getKey();
            int mark = rels.lastIndexOf("_rels/");
            if (!rels.endsWith(".rels") || mark < 0) {
                continue;
            }
            String part = rels.substring(0, mark)
                    + rels.substring(mark + "_rels/".length(), rels.length() - ".rels".length());
            for (Map<String, String> t : tags(e.getValue(), "Relationship")) {
                String target = t.get("Target");
                if (target != null && !"External".equals(t.get("TargetMode"))) {
                    r.add(foldPart(ZipParts.resolve(part, target)));
                }
            }
        }
        return r;
    }

    /// A part name folded to ASCII lower case with `%20` read as a space, the two ways a
    /// relationship target is allowed to spell a part differently from its zip entry.
    static String foldPart(String name) {
        StringBuilder b = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '%' && name.startsWith("%20", i)) {
                b.append(' ');
                i += 2;
            } else {
                b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
            }
        }
        return b.toString();
    }

    private static void ooxmlLosses(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> labels) {
        Map<String, String> so = new HashMap<String, String>();
        Map<String, String> sd = new HashMap<String, String>();
        contentTypes(src.get(CT), so, sd);
        Map<String, String> oo = new HashMap<String, String>();
        Map<String, String> od = new HashMap<String, String>();
        contentTypes(out.get(CT), oo, od);
        Map<String, Set<String>> srcElements = new HashMap<String, Set<String>>();
        Map<String, Set<String>> outElements = new HashMap<String, Set<String>>();
        Set<String> outTypes = new HashSet<String>();
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String t = typeOf(e.getKey(), oo, od);
            if (t != null) {
                outTypes.add(t);
                if (xml(t)) {
                    elements(e.getValue(), outElements, t);
                }
            }
        }
        StringBuilder outShared = new StringBuilder();
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String t = typeOf(e.getKey(), oo, od);
            if (t != null && t.endsWith(".sharedStrings+xml")) {
                outShared.append(str(e.getValue()));
            }
        }
        Set<String> targeted = targeted(src);
        Set<String> reachable = reachable(src);
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String name = e.getKey();
            if (name.startsWith("_xmlsignatures/")) {
                labels.add("the digital signature");
                continue;
            }
            if (!name.endsWith(".rels") && !CT.equals(name) && !so.containsKey(name)
                    && !targeted.contains(foldPart(name))) {
                // no relationship leads to it and no override types it, so no application
                // reads it: Word and LibreOffice open such a package and leave the stray part
                // out of what they save
                continue;
            }
            if (!name.endsWith(".rels") && !reachable.contains(foldPart(name))
                    && (name.startsWith("customXml/") || strayDropped(typeOf(name, so, sd)))) {
                // a font table, custom XML item, control or diagram drawing no chain of named
                // relationships from the package reaches: Word reads each only through that
                // chain, so it shows nothing of it and leaves it out of what it saves, whatever
                // an override calls it
                continue;
            }
            if (rootSeal(src, name)) {
                continue;
            }
            String t = typeOf(name, so, sd);
            if (t != null && t.endsWith(".theme+xml") && !targeted.contains(foldPart(name))) {
                // a theme typed by an override that no relationship leads to: a theme
                // applies only through its document's relationship, so Word draws such a
                // file with its built-in theme, which is the theme the writer writes
                continue;
            }
            if (t == null || t.startsWith("image/") || t.startsWith("video/")
                    || t.startsWith("audio/") || name.endsWith(".rels")) {
                continue;
            }
            if (!outTypes.contains(t)) {
                if (t.indexOf("wordprocessingml.comments") >= 0 && !anchorsComments(src)) {
                    // no story of the document references or ranges a comment, so Word and
                    // LibreOffice show none of them: the comments part, and the ids and
                    // threading parts beside it, hold nothing a reader can see
                    continue;
                }
                if (!out.containsKey(name) && !derived(t)) {
                    labels.add(partLabel(t));
                }
            } else if (xml(t) && !derived(t)) {
                // a derived part (Word 2010's styles copy) loses nothing when it is dropped,
                // even while a glossary keeps a part of the same type to compare it with
                if (t.endsWith(".sharedStrings+xml") && !citesSharedStrings(src, so, sd)) {
                    // no cell of any sheet names a shared string, so no reader shows one:
                    // Excel and LibreOffice rebuild the table from the cells when they save
                    continue;
                }
                byte[] data = withoutEmptyRuns(e.getValue());
                if (t.indexOf("wordprocessingml") >= 0) {
                    data = withoutInertMarks(data);
                }
                if (t.endsWith(".worksheet+xml")) {
                    data = withoutBareCells(data);
                }
                if (t.endsWith(".styles+xml") && t.indexOf("spreadsheetml") >= 0) {
                    data = utf8(withoutUncitedStyles(str(data), citedStyles(src, so, sd)));
                }
                if (t.endsWith(".worksheet+xml") && outShared.length() > 0) {
                    data = withoutSharedInlineStrings(data, outShared.toString());
                }
                if (t.endsWith(".drawingml.chart+xml")) {
                    data = withoutDanglingExternalData(src, name, data);
                }
                elements(data, srcElements, t);
            }
        }
        widowControlThroughStyles(src, out, srcElements, outElements);
        elementLosses(srcElements, outElements, labels);
        String main = mainPart(src);
        if (main != null && main.equals(mainPart(out))) {
            valueLosses(src.get(main), out.get(main), VALUE_CHECKED, labels);
        }
    }

    /// Elements a writer spells out with defaults of its own, so their presence after a save
    /// says nothing: [#valueLosses(byte[], byte[], String[], Set)] compares their values.
    private static final String[] VALUE_CHECKED = {"effectExtent", "graphicFrameLocks", "w:type",
        "pgNumType", "tblLook"};

    /// Labels every element of `names` (a local name, or a qualified one when it has a colon)
    /// that the source carries with attribute values the written part never repeats: one
    /// written with defaults in place of the source's values is a loss, not a match.
    private static void valueLosses(byte[] source, byte[] written, String[] names,
            Set<String> labels) {
        if (source == null || written == null) {
            return;
        }
        Map<String, int[]> have = valueCounts(written, names);
        Map<String, int[]> want = valueCounts(source, names);
        if (have == null || want == null) {
            return;
        }
        for (Map.Entry<String, int[]> e : want.entrySet()) {
            int[] h = have.get(e.getKey());
            if (h == null || h[0] < e.getValue()[0]) {
                String k = e.getKey();
                int sp = k.indexOf(' ');
                labels.add("changed values (" + (sp < 0 ? k : k.substring(0, sp)) + ")");
            }
        }
    }

    /// True when a cell of some worksheet of the package is typed as a shared string, so the
    /// shared string table holds something a reader shows.
    static boolean citesSharedStrings(Map<String, byte[]> src, Map<String, String> so,
            Map<String, String> sd) {
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String t = typeOf(e.getKey(), so, sd);
            if (t != null && t.endsWith(".worksheet+xml")) {
                String s = str(e.getValue());
                if (s.indexOf(" t=\"s\"") >= 0 || s.indexOf(" t='s'") >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The cell formats (indexes into `cellXfs`) that a cell, row or column of some worksheet
    /// names, with the default format 0 that every unstyled cell takes.
    static Set<Integer> citedStyles(Map<String, byte[]> src, Map<String, String> so,
            Map<String, String> sd) {
        Set<Integer> cited = new HashSet<Integer>();
        cited.add(Integer.valueOf(0));
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String t = typeOf(e.getKey(), so, sd);
            if (t != null && t.endsWith(".worksheet+xml")) {
                String s = str(e.getValue());
                numbersAfter(s, " s=\"", cited);
                numbersAfter(s, " style=\"", cited);
            }
        }
        return cited;
    }

    private static void numbersAfter(String s, String key, Set<Integer> into) {
        for (int i = s.indexOf(key); i >= 0; i = s.indexOf(key, i + 1)) {
            int v = digits(s, i + key.length());
            if (v >= 0) {
                into.add(Integer.valueOf(v));
            }
        }
    }

    private static int digits(String s, int from) {
        int v = -1;
        for (int i = from; i < s.length() && i < from + 9; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return c == '"' ? v : -1;
            }
            v = (v < 0 ? 0 : v * 10) + (c - '0');
        }
        return -1;
    }

    /// A spreadsheet style sheet as a reader sees it: the cell formats no cell names, and the
    /// fills and borders only such formats name, are dropped -- Excel and LibreOffice show
    /// nothing of them and LibreOffice leaves them out of what it saves -- and so is an
    /// alignment that states only the defaults.
    static String withoutUncitedStyles(String xml, Set<Integer> cited) {
        int[] xfs = listSpan(xml, "cellXfs");
        if (xfs == null) {
            return xml;
        }
        xml = xml.substring(0, xfs[0]) + keepEntries(xml.substring(xfs[0], xfs[1]), "xf", cited)
                + xml.substring(xfs[1]);
        Set<Integer> fills = new HashSet<Integer>();
        Set<Integer> borders = new HashSet<Integer>();
        fills.add(Integer.valueOf(0));
        fills.add(Integer.valueOf(1));
        borders.add(Integer.valueOf(0));
        String[] lists = {"cellXfs", "cellStyleXfs"};
        for (String name : lists) {
            int[] span = listSpan(xml, name);
            if (span != null) {
                String list = xml.substring(span[0], span[1]);
                numbersAfter(list, " fillId=\"", fills);
                numbersAfter(list, " borderId=\"", borders);
            }
        }
        int[] f = listSpan(xml, "fills");
        if (f != null) {
            xml = xml.substring(0, f[0]) + keepEntries(xml.substring(f[0], f[1]), "fill", fills)
                    + xml.substring(f[1]);
        }
        int[] b = listSpan(xml, "borders");
        if (b != null) {
            xml = xml.substring(0, b[0]) + keepEntries(xml.substring(b[0], b[1]), "border", borders)
                    + xml.substring(b[1]);
        }
        return withoutDefaultAlignments(xml);
    }

    // the inside of <name ...>...</name>: {start, end}, or null when the list is absent or empty
    private static int[] listSpan(String xml, String name) {
        int at = xml.indexOf("<" + name + ">");
        if (at < 0) {
            at = xml.indexOf("<" + name + " ");
        }
        if (at < 0) {
            return null;
        }
        int gt = xml.indexOf('>', at);
        int end = xml.indexOf("</" + name + ">", at);
        if (gt < 0 || end < 0 || xml.charAt(gt - 1) == '/') {
            return null;
        }
        return new int[]{gt + 1, end};
    }

    // the entries <item> of a list whose position is in keep
    private static String keepEntries(String list, String item, Set<Integer> keep) {
        StringBuilder b = new StringBuilder(list.length());
        int index = 0;
        int i = 0;
        while (i < list.length()) {
            int at = list.indexOf("<" + item, i);
            while (at >= 0 && at + item.length() + 1 < list.length()) {
                char c = list.charAt(at + item.length() + 1);
                if (c == ' ' || c == '>' || c == '/' || c == '\t' || c == '\n' || c == '\r') {
                    break;
                }
                at = list.indexOf("<" + item, at + 1);
            }
            if (at < 0) {
                b.append(list, i, list.length());
                break;
            }
            int gt = list.indexOf('>', at);
            if (gt < 0) {
                b.append(list, i, list.length());
                break;
            }
            int end;
            if (list.charAt(gt - 1) == '/') {
                end = gt + 1;
            } else {
                int close = list.indexOf("</" + item + ">", gt);
                if (close < 0) {
                    b.append(list, i, list.length());
                    break;
                }
                end = close + item.length() + 3;
            }
            b.append(list, i, at);
            if (keep.contains(Integer.valueOf(index))) {
                b.append(list, at, end);
            }
            index++;
            i = end;
        }
        return b.toString();
    }

    private static final String[] DEFAULT_ALIGNMENT = {"horizontal=\"general\"", "vertical=\"bottom\"",
        "textRotation=\"0\"", "wrapText=\"0\"", "wrapText=\"false\"", "indent=\"0\"",
        "shrinkToFit=\"0\"", "shrinkToFit=\"false\"", "readingOrder=\"0\"", "relativeIndent=\"0\"",
        "justifyLastLine=\"0\"", "justifyLastLine=\"false\""};

    private static String withoutDefaultAlignments(String xml) {
        StringBuilder b = new StringBuilder(xml.length());
        int from = 0;
        for (int at = xml.indexOf("<alignment"); at >= 0; at = xml.indexOf("<alignment", at + 1)) {
            int gt = xml.indexOf('>', at);
            if (gt < 0 || xml.charAt(gt - 1) != '/') {
                continue;
            }
            String attrs = xml.substring(at + 10, gt - 1);
            for (String d : DEFAULT_ALIGNMENT) {
                attrs = cutAll(attrs, d);
            }
            if (attrs.trim().length() == 0) {
                b.append(xml, from, at);
                from = gt + 1;
            }
        }
        return b.append(xml, from, xml.length()).toString();
    }

    private static String cutAll(String s, String part) {
        int i = s.indexOf(part);
        while (i >= 0) {
            s = s.substring(0, i) + s.substring(i + part.length());
            i = s.indexOf(part);
        }
        return s;
    }

    private static Map<String, int[]> valueCounts(byte[] data, String[] names) {
        Map<String, int[]> counts = new HashMap<String, int[]>();
        try {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(data));
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e != XmlScanner.START) {
                    continue;
                }
                String hit = null;
                for (String n : names) {
                    if (n.indexOf(':') >= 0 ? n.equals(x.qname) : n.equals(x.name)) {
                        hit = x.name;
                        break;
                    }
                }
                if (hit == null) {
                    continue;
                }
                TreeSet<String> attrs = new TreeSet<String>();
                for (int i = 0; i < x.attrCount(); i++) {
                    String a = x.attrName(i);
                    if (a.startsWith("xmlns")) {
                        continue;
                    }
                    attrs.add(a.substring(a.indexOf(':') + 1) + "=" + x.attrValue(i));
                }
                String key = hit + " " + attrs;
                int[] c = counts.get(key);
                if (c == null) {
                    counts.put(key, new int[] {1});
                } else {
                    c[0]++;
                }
            }
        } catch (IOException ex) {
            return null;
        }
        return counts;
    }

    /// Whether any XML part of a Word package other than the comment parts themselves places a
    /// comment: a reference, or the start of a commented range.
    static boolean anchorsComments(Map<String, byte[]> src) {
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String n = e.getKey();
            if (!n.endsWith(".xml") || n.indexOf("omments") >= 0) {
                continue;
            }
            String s = str(e.getValue());
            if (s.indexOf("commentReference") >= 0 || s.indexOf("commentRangeStart") >= 0) {
                return true;
            }
        }
        return false;
    }

    private static String partLabel(String type) {
        String[][] known = {{"vbaProject", "macros"}, {"pivot", "pivot tables"},
            {"spreadsheetml.table+", "tables"}, {"slicer", "slicers"}, {"timeline", "timelines"},
            {"drawingml.chart", "charts"}, {"omments", "comments"},
            {"externalLink", "links to other workbooks"}, {"oleObject", "embedded objects"},
            {"package", "embedded objects"}, {"vmlDrawing", "legacy drawings"},
            {"queryTable", "data queries"}, {"connections", "data connections"},
            {"customXml", "custom XML data"}, {"font", "embedded fonts"},
            {"glossary", "building blocks"}, {"core-properties", "document properties"},
            {"signature", "the digital signature"},
            {"tags", "slide tags"}};
        for (String[] k : known) {
            if (type.indexOf(k[0]) >= 0) {
                return k[1];
            }
        }
        String t = type;
        int dot = t.lastIndexOf('.');
        if (dot >= 0) {
            t = t.substring(dot + 1);
        }
        int plus = t.indexOf('+');
        if (plus > 0) {
            t = t.substring(0, plus);
        }
        return t + " data";
    }

    // ------------------------------------------------------------------ ODF

    /// Whether a source entry may be carried: pictures are the writer's, a thumbnail would show
    /// the old content and the manifest is rewritten.
    private static boolean odfKeeps(String name) {
        return !name.startsWith("Thumbnails/") && !name.startsWith("Pictures/")
                && !name.startsWith("META-INF/") && !"mimetype".equals(name);
    }

    private static byte[] odf(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> uneditedSheets, List<String> slideSources, Set<Integer> uneditedSlides)
            throws IOException {
        Set<String> outDirs = new HashSet<String>();
        for (String name : out.keySet()) {
            int slash = name.indexOf('/');
            if (slash > 0) {
                outDirs.add(name.substring(0, slash));
            }
        }
        Map<String, byte[]> carried = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String name = e.getKey();
            int slash = name.indexOf('/');
            if (odfKeeps(name) && !out.containsKey(name)
                    && (slash < 0 || !outDirs.contains(name.substring(0, slash)))) {
                carried.put(name, e.getValue());
            }
        }
        StringBuilder entries = new StringBuilder();
        for (Map<String, String> f : tags(src.get(MANIFEST), "file-entry")) {
            String path = f.get("full-path");
            if (path != null && (carried.containsKey(path) || directoryOf(path, carried))) {
                String type = f.get("media-type");
                entries.append("<manifest:file-entry manifest:full-path=\"").append(attr(path))
                        .append("\" manifest:media-type=\"").append(attr(type == null ? "" : type))
                        .append("\"/>");
            }
        }
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>(out);
        if (entries.length() > 0) {
            result.put(MANIFEST, insertBefore(out.get(MANIFEST), "</manifest:manifest>", entries));
        }
        String[] merged = {"content.xml", "styles.xml", "meta.xml"};
        for (String name : merged) {
            if (src.containsKey(name) && out.containsKey(name)) {
                // a deck's masters are its own row: the text documents' styles row stays as it is
                String type = "styles.xml".equals(name) && isPresentation(src) ? "presentation-styles.xml"
                        : name;
                type = "styles.xml".equals(type) && isText(src) ? "text-styles.xml" : type;
                type = "content.xml".equals(name) && isPresentation(src) ? "presentation-content.xml"
                        : type;
                byte[] m = mergePart(type, src.get(name), out.get(name));
                if (m != null) {
                    result.put(name, m);
                }
            }
        }
        if (uneditedSheets != null && !uneditedSheets.isEmpty() && src.containsKey("content.xml")
                && result.containsKey("content.xml")) {
            String was = str(result.get("content.xml"));
            String tables = odsSheets(str(src.get("content.xml")), was, uneditedSheets,
                    result.containsKey("styles.xml") ? str(result.get("styles.xml")) : null);
            if (!tables.equals(was)) {
                result.put("content.xml", utf8(tables));
            }
        }
        if (isPresentation(src) && slideSources != null && uneditedSlides != null && !uneditedSlides.isEmpty()
                && src.containsKey("content.xml") && result.containsKey("content.xml")) {
            String was = str(result.get("content.xml"));
            String pages = odpPages(str(src.get("content.xml")), was, slideSources, uneditedSlides,
                    result.containsKey("styles.xml") ? str(result.get("styles.xml")) : "");
            if (!pages.equals(was)) {
                result.put("content.xml", utf8(pages));
            }
        }
        if (isPresentation(src) && src.containsKey("content.xml") && result.containsKey("content.xml")) {
            String was = str(result.get("content.xml"));
            String notes = odpNotes(str(src.get("content.xml")), was);
            if (!notes.equals(was)) {
                result.put("content.xml", utf8(notes));
            }
        }
        if (isPresentation(src) && src.containsKey("content.xml") && result.containsKey("content.xml")) {
            String was = str(result.get("content.xml"));
            String anim = odpAnimations(str(src.get("content.xml")), was);
            anim = odpSettings(str(src.get("content.xml")), anim);
            if (!anim.equals(was)) {
                result.put("content.xml", utf8(anim));
            }
        }
        if (src.containsKey("content.xml") && result.containsKey("content.xml")
                && str(src.get("content.xml")).indexOf("<office:spreadsheet") >= 0) {
            odsSettings(src, result);
        }
        if (isText(src) && src.containsKey("content.xml") && result.containsKey("content.xml")) {
            // the content part's own unused formats, as the common ones below
            String was = str(result.get("content.xml"));
            String ds = textDataStyles(str(src.get("content.xml")), was, "office:automatic-styles");
            ds = textChangeRegions(str(src.get("content.xml")), ds);
            if (!ds.equals(was)) {
                result.put("content.xml", utf8(ds));
            }
        }
        if (src.containsKey("styles.xml") && result.containsKey("styles.xml")) {
            String was = str(result.get("styles.xml"));
            String dp = drawingPages(str(src.get("styles.xml")), was);
            if (isPresentation(src)) {
                dp = masterThemes(str(src.get("styles.xml")), dp);
                dp = masterFurniture(str(src.get("styles.xml")), dp);
            }
            if (!dp.equals(was)) {
                result.put("styles.xml", utf8(dp));
            }
            if (isPresentation(src)) {
                // the carried master pages' date and time fields name the formats of the
                // styles part's automatic styles, which the model never holds
                String ds = textDataStyles(str(src.get("styles.xml")), dp, "office:automatic-styles");
                if (!ds.equals(dp)) {
                    result.put("styles.xml", utf8(ds));
                }
            }
            if (isText(src)) {
                String mp = textHiddenFurniture(str(src.get("styles.xml")),
                        textMasterPages(str(src.get("styles.xml")),
                        defaultParagraphAttributes(str(src.get("styles.xml")), dp)));
                String ds = headerFieldDecls(str(src.get("styles.xml")),
                        textDataStyles(str(src.get("styles.xml")), mp));
                if (!ds.equals(dp)) {
                    result.put("styles.xml", utf8(ds));
                }
            }
        }
        result.putAll(carried);
        namedEntries(src, result);
        odfPictures(src, result);
        return zip(result);
    }

    /// Puts into `result` each source entry, with its manifest entry, that a directory the
    /// writer filled left out although the final markup still names it. Such a directory holds
    /// only what the writer wrote, except an entry the carried markup links to: a media frame
    /// put back verbatim names its fallback picture beside the model the writer wrote, and
    /// without it the frame showed nothing.
    private static void namedEntries(Map<String, byte[]> src, Map<String, byte[]> result) {
        StringBuilder entries = new StringBuilder();
        Map<String, String> types = new HashMap<String, String>();
        for (Map<String, String> f : tags(src.get(MANIFEST), "file-entry")) {
            if (f.get("full-path") != null) {
                types.put(f.get("full-path"), f.get("media-type"));
            }
        }
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String name = e.getKey();
            if (odfKeeps(name) && name.indexOf('/') > 0 && !result.containsKey(name)
                    && namedByWritten(name, result)) {
                result.put(name, e.getValue());
                String type = types.get(name);
                entries.append("<manifest:file-entry manifest:full-path=\"").append(attr(name))
                        .append("\" manifest:media-type=\"").append(attr(type == null ? "" : type))
                        .append("\"/>");
            }
        }
        if (entries.length() > 0 && result.containsKey(MANIFEST)) {
            result.put(MANIFEST, insertBefore(result.get(MANIFEST), "</manifest:manifest>", entries));
        }
    }

    private static boolean namedByWritten(String name, Map<String, byte[]> out) {
        String[] parts = {"content.xml", "styles.xml"};
        for (String p : parts) {
            byte[] b = out.get(p);
            if (b != null) {
                String x = str(b);
                if (x.indexOf("href=\"" + name + "\"") >= 0
                        || x.indexOf("href=\"./" + name + "\"") >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether `name` is an embedded object, or the replacement picture of one, that neither
    /// the content nor the styles of the source name: a leftover of an object deleted before the
    /// file was saved, which nothing shows, so leaving it out loses nothing.
    private static boolean unreferencedObject(String name, Map<String, byte[]> src) {
        if (!name.startsWith("Object")) {
            return false;
        }
        int slash = name.indexOf('/');
        String target = name.startsWith("ObjectReplacements/") || slash < 0 ? name
                : name.substring(0, slash);
        String[] parts = {"content.xml", "styles.xml"};
        for (String p : parts) {
            byte[] b = src.get(p);
            if (b != null) {
                String x = str(b);
                if (x.indexOf("\"./" + target + "\"") >= 0 || x.indexOf("\"" + target + "\"") >= 0
                        || x.indexOf("\"./" + target + "/") >= 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /// The `text:changed-region` elements of `xml`, whole, by their `text:id`.
    private static Map<String, String> changeRegions(String xml) {
        Map<String, String> r = new LinkedHashMap<String, String>();
        String open = "<text:changed-region";
        for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
            int[] span = elementSpan(xml, i);
            if (span == null) {
                break;
            }
            String el = xml.substring(span[0], span[1]);
            String id = attrValue(el, "text:id");
            if (id != null) {
                r.put(id, el);
            }
            i = span[1] - 1;
        }
        return r;
    }

    /// `out`, a text document's written content, with the change regions of `src` that a mark
    /// of `out` names and the change log of `out` lacks. A mark outside any paragraph is
    /// carried by the merge while the log the writer builds holds only the changes the model
    /// read, so the mark named nothing and the change was gone.
    static String textChangeRegions(String src, String out) {
        if (out.indexOf("change-id=\"") < 0 || src.indexOf("<text:changed-region") < 0) {
            return out;
        }
        Map<String, String> have = changeRegions(out);
        Map<String, String> from = changeRegions(src);
        StringBuilder add = new StringBuilder();
        Set<String> done = new HashSet<String>();
        for (String id : attrValues(out, "text:change-id")) {
            String el = from.get(id);
            if (el != null && !have.containsKey(id) && done.add(id)) {
                add.append(el);
            }
        }
        if (add.length() == 0) {
            return out;
        }
        int log = out.indexOf("<text:tracked-changes");
        if (log >= 0) {
            int gt = tagEnd(out, log);
            if (gt < 0) {
                return out;
            }
            if (out.charAt(gt - 1) == '/') {
                return out.substring(0, gt - 1) + ">" + add + "</text:tracked-changes>"
                        + out.substring(gt + 1);
            }
            int close = out.indexOf("</text:tracked-changes>", gt);
            return close < 0 ? out : out.substring(0, close) + add + out.substring(close);
        }
        int body = out.indexOf("<office:text");
        int gt = body < 0 ? -1 : tagEnd(out, body);
        if (gt < 0 || out.charAt(gt - 1) == '/') {
            return out;
        }
        int at = gt + 1;
        if (out.startsWith("<office:forms", at)) {
            int[] f = elementSpan(out, at);
            if (f == null) {
                return out;
            }
            at = f[1];
        }
        String head = "<text:tracked-changes>";
        int s = src.indexOf("<text:tracked-changes");
        int sg = s < 0 ? -1 : tagEnd(src, s);
        if (sg > 0 && src.charAt(sg - 1) != '/') {
            head = src.substring(s, sg + 1);
        }
        return out.substring(0, at) + head + add + "</text:tracked-changes>" + out.substring(at);
    }

    /// `out`, a text document's written styles, with the user field declarations a header or
    /// footer of a source master page holds, put back into the same header or footer of the
    /// written master page of that name when it has none: the fields in it show the declared
    /// values, which the model does not hold.
    static String headerFieldDecls(String src, String out) {
        String open = "<text:user-field-decls";
        String r = out;
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int[] span = elementSpan(src, i);
            int mp = src.lastIndexOf("<style:master-page ", i);
            if (span == null || mp < 0) {
                break;
            }
            String name = attrValue(src.substring(mp, Math.min(src.length(), mp + 2000)), "style:name");
            int h = src.lastIndexOf("<style:", i);
            while (h > mp && !furnitureTag(src, h)) {
                h = src.lastIndexOf("<style:", h - 1);
            }
            if (name == null || h <= mp) {
                continue;
            }
            int sp = h + 1;
            while (sp < src.length() && src.charAt(sp) != ' ' && src.charAt(sp) != '>'
                    && src.charAt(sp) != '/') {
                sp++;
            }
            String tag = src.substring(h, sp);
            int omp = -1;
            String mark = " style:name=\"" + name + "\"";
            for (int k = r.indexOf("<style:master-page "); k >= 0 && omp < 0;
                    k = r.indexOf("<style:master-page ", k + 1)) {
                int kg = tagEnd(r, k);
                if (kg > 0 && r.substring(k, kg).indexOf(mark) >= 0) {
                    omp = k;
                }
            }
            int ompEnd = omp < 0 ? -1 : r.indexOf("</style:master-page>", omp);
            int oh = omp < 0 ? -1 : r.indexOf(tag, omp);
            while (oh >= 0 && oh < ompEnd && r.charAt(oh + tag.length()) != ' '
                    && r.charAt(oh + tag.length()) != '>') {
                oh = r.indexOf(tag, oh + 1);
            }
            if (oh < 0 || oh > ompEnd) {
                continue;
            }
            int ohGt = tagEnd(r, oh);
            int[] ohSpan = elementSpan(r, oh);
            if (ohGt < 0 || ohSpan == null || r.charAt(ohGt - 1) == '/'
                    || r.substring(oh, ohSpan[1]).indexOf(open) >= 0) {
                continue;
            }
            r = r.substring(0, ohGt + 1) + src.substring(span[0], span[1]) + r.substring(ohGt + 1);
            i = span[1] - 1;
        }
        return r;
    }

    /// Whether the tag at `lt` opens a header or footer of a master page.
    private static boolean furnitureTag(String xml, int lt) {
        return xml.startsWith("<style:header", lt) || xml.startsWith("<style:footer", lt);
    }

    /// The `[start, end)` of each `draw:page` of `xml`, in order.
    private static List<int[]> pageSpans(String xml) {
        List<int[]> spans = new ArrayList<int[]>();
        String open = "<draw:page ";
        String close = "</draw:page>";
        for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
            int gt = tagEnd(xml, i);
            if (gt < 0) {
                break;
            }
            if (xml.charAt(gt - 1) == '/') {
                spans.add(new int[] {i, gt + 1});
                continue;
            }
            int end = xml.indexOf(close, gt);
            if (end < 0) {
                break;
            }
            spans.add(new int[] {i, end + close.length()});
            i = end;
        }
        return spans;
    }

    /// The values of every `attr="..."` in `xml`.
    private static List<String> attrValues(String xml, String attr) {
        List<String> values = new ArrayList<String>();
        String mark = " " + attr + "=\"";
        for (int k = xml.indexOf(mark); k >= 0; k = xml.indexOf(mark, k + 1)) {
            int q = xml.indexOf('"', k + mark.length());
            if (q < 0) {
                break;
            }
            values.add(xml.substring(k + mark.length(), q));
        }
        return values;
    }

    /// The relationships of a slide that stay the written slide's own when its source part is
    /// put back verbatim: the layout (the source's own, carried byte for byte), the notes and the
    /// comments, which are written from the model and point back at the slide.
    private static final String[] WRITTEN_SLIDE_RELS = {"/slideLayout", "/notesSlide",
        "/comments", "/comment"};

    /// Puts back, in the PowerPoint package `carried`, the source part of each written slide
    /// that is unedited since it was read, with relationships remapped onto the package being
    /// saved: pictures by identical bytes, other parts copied under fresh names with what they
    /// relate to, a link to another slide onto that slide's written part. A slide is left as
    /// written when anything it relates to cannot be placed, its layout is not the source's
    /// own, or the slide count does not match the slides named.
    static byte[] pptxUneditedSlides(Map<String, byte[]> src, byte[] carried, List<String> sources,
            Set<Integer> unedited) throws IOException {
        if (sources == null || unedited == null || unedited.isEmpty() || !zipped(carried)) {
            return carried;
        }
        Map<String, byte[]> out = parts(carried);
        String main = mainPart(out);
        if (main == null || !out.containsKey(CT) || !src.containsKey(CT)) {
            return carried;
        }
        List<String> outSlides = slideOrder(out, main);
        if (outSlides.size() != sources.size()) {
            return carried;
        }
        Map<String, String> slideOf = new HashMap<String, String>();
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i) != null) {
                slideOf.put(sources.get(i), outSlides.get(i));
            }
        }
        Map<String, String> srcOv = new HashMap<String, String>();
        Map<String, String> srcDef = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOv, srcDef);
        Map<String, String> outOv = new HashMap<String, String>();
        Map<String, String> outDef = new HashMap<String, String>();
        contentTypes(out.get(CT), outOv, outDef);
        Map<Integer, List<String>> bySize = new HashMap<Integer, List<String>>();
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            if (!e.getKey().endsWith(".rels") && !CT.equals(e.getKey())) {
                Integer k = Integer.valueOf(e.getValue().length);
                List<String> l = bySize.get(k);
                if (l == null) {
                    l = new ArrayList<String>();
                    bySize.put(k, l);
                }
                l.add(e.getKey());
            }
        }
        Map<String, String> copied = new HashMap<String, String>();
        StringBuilder types = new StringBuilder();
        List<String> orphans = new ArrayList<String>();
        boolean changed = false;
        for (int i = 0; i < sources.size(); i++) {
            String from = sources.get(i);
            String to = outSlides.get(i);
            if (!unedited.contains(Integer.valueOf(i)) || from == null || !src.containsKey(from)
                    || !out.containsKey(to)) {
                continue;
            }
            Map<String, byte[]> add = new HashMap<String, byte[]>();
            Map<String, String> addCopied = new HashMap<String, String>(copied);
            StringBuilder addTypes = new StringBuilder();
            List<Map<String, String>> written = tags(out.get(relsOf(to)), "Relationship");
            String rels = sourceSlideRels(src, out, from, to, written, slideOf, bySize, add,
                    addCopied, addTypes, srcOv, srcDef, outOv, outDef);
            if (rels == null) {
                continue;
            }
            for (Map<String, String> w : written) {
                if (w.get("Target") != null && !"External".equals(w.get("TargetMode"))
                        && (w.get("Type") == null || writtenKind(w.get("Type")) == null)) {
                    orphans.add(ZipParts.resolve(to, w.get("Target")));
                }
            }
            out.putAll(add);
            copied = addCopied;
            types.append(addTypes);
            out.put(to, src.get(from));
            out.put(relsOf(to), utf8(rels));
            changed = true;
            // the notes are part of what the slide's fingerprint covers, so they are unedited
            // too: the source notes page goes back over the written one the same way
            String notesFrom = related(src, from, "/notesSlide");
            String notesTo = writtenTarget(written, "/notesSlide", to);
            String notesMaster = related(out, main, "/notesMaster");
            boolean fresh = notesTo == null && notesFrom != null && notesMaster != null
                    && typeOf(notesFrom, srcOv, srcDef) != null;
            if (fresh) {
                // notes the model kept nothing of (an empty page) still go back with the slide
                notesTo = notesFrom;
                for (int n = 1; out.containsKey(notesTo); n++) {
                    notesTo = notesFrom.substring(0, notesFrom.length() - 4) + "Cn1"
                            + (n == 1 ? "" : String.valueOf(n)) + ".xml";
                }
            }
            if (notesFrom != null && notesTo != null && src.containsKey(notesFrom)
                    && (fresh || out.containsKey(notesTo))) {
                add = new HashMap<String, byte[]>();
                addCopied = new HashMap<String, String>(copied);
                addTypes = new StringBuilder();
                List<Map<String, String>> writtenNotes;
                if (fresh) {
                    writtenNotes = new ArrayList<Map<String, String>>();
                    Map<String, String> m = new HashMap<String, String>();
                    m.put("Type", "/notesMaster");
                    m.put("Target", "/" + notesMaster);
                    writtenNotes.add(m);
                } else {
                    writtenNotes = tags(out.get(relsOf(notesTo)), "Relationship");
                }
                String notesRels = sourceNotesRels(src, out, notesFrom, notesTo, to, writtenNotes,
                        bySize, add, addCopied, addTypes, srcOv, srcDef, outOv, outDef);
                if (notesRels != null) {
                    for (Map<String, String> w : writtenNotes) {
                        String t = w.get("Type");
                        if (w.get("Target") != null && !"External".equals(w.get("TargetMode"))
                                && t != null && !t.endsWith("/notesMaster")
                                && !t.endsWith("/slide")) {
                            orphans.add(ZipParts.resolve(notesTo, w.get("Target")));
                        }
                    }
                    out.putAll(add);
                    copied = addCopied;
                    types.append(addTypes);
                    out.put(notesTo, src.get(notesFrom));
                    out.put(relsOf(notesTo), utf8(notesRels));
                    if (fresh) {
                        String type = typeOf(notesFrom, srcOv, srcDef);
                        types.append("<Override PartName=\"/").append(attr(notesTo))
                                .append("\" ContentType=\"").append(attr(type))
                                .append("\"/>");
                        out.put(relsOf(to), insertBefore(out.get(relsOf(to)), RELS_END,
                                "<Relationship Id=\"rIdCn1N\" Type=\"http://schemas.openxmlformats"
                                + ".org/officeDocument/2006/relationships/notesSlide\" Target=\"/"
                                + attr(notesTo) + "\"/>"));
                    }
                }
            }
        }
        if (!changed) {
            return carried;
        }
        if (types.length() > 0) {
            out.put(CT, insertBefore(out.get(CT), "</Types>", types));
        }
        dropOrphans(out, orphans);
        return zip(out);
    }

    /// Puts back the source notes page of each slide whose written notes page carries the
    /// writer's notes-read mark (notes unedited since the read, on a slide that may itself be
    /// edited), with the relationships it names placed as [#pptxUneditedSlides] places them.
    /// The notes page keeps everything the model drops: the slide number field, the slide
    /// image placeholder, its own text properties. A page whose relationships cannot be placed
    /// stays as written; the mark goes either way.
    static byte[] pptxSourceNotes(Map<String, byte[]> src, byte[] carried, List<String> sources)
            throws IOException {
        if (sources == null || !zipped(carried)) {
            return carried;
        }
        Map<String, byte[]> out = parts(carried);
        String main = mainPart(out);
        if (main == null || !out.containsKey(CT) || !src.containsKey(CT)) {
            return carried;
        }
        List<String> outSlides = slideOrder(out, main);
        if (outSlides.size() != sources.size()) {
            return carried;
        }
        Map<String, String> srcOv = new HashMap<String, String>();
        Map<String, String> srcDef = new HashMap<String, String>();
        Map<String, String> outOv = new HashMap<String, String>();
        Map<String, String> outDef = new HashMap<String, String>();
        Map<Integer, List<String>> bySize = null;
        Map<String, String> copied = new HashMap<String, String>();
        StringBuilder types = new StringBuilder();
        List<String> orphans = new ArrayList<String>();
        boolean changed = false;
        for (int i = 0; i < sources.size(); i++) {
            String from = sources.get(i);
            String to = outSlides.get(i);
            String notesTo = related(out, to, "/notesSlide");
            if (from == null || notesTo == null || !src.containsKey(from)
                    || str(out.get(notesTo)).indexOf(NOTES_MARK) < 0) {
                continue;
            }
            String notesFrom = related(src, from, "/notesSlide");
            if (notesFrom == null) {
                continue;
            }
            if (bySize == null) {
                contentTypes(src.get(CT), srcOv, srcDef);
                contentTypes(out.get(CT), outOv, outDef);
                bySize = partsBySize(out);
            }
            Map<String, byte[]> add = new HashMap<String, byte[]>();
            Map<String, String> addCopied = new HashMap<String, String>(copied);
            StringBuilder addTypes = new StringBuilder();
            List<Map<String, String>> writtenNotes = tags(out.get(relsOf(notesTo)),
                    "Relationship");
            String notesRels = sourceNotesRels(src, out, notesFrom, notesTo, to, writtenNotes,
                    bySize, add, addCopied, addTypes, srcOv, srcDef, outOv, outDef);
            if (notesRels == null) {
                continue;
            }
            for (Map<String, String> w : writtenNotes) {
                String t = w.get("Type");
                if (w.get("Target") != null && !"External".equals(w.get("TargetMode"))
                        && t != null && !t.endsWith("/notesMaster") && !t.endsWith("/slide")) {
                    orphans.add(ZipParts.resolve(notesTo, w.get("Target")));
                }
            }
            out.putAll(add);
            copied = addCopied;
            types.append(addTypes);
            out.put(notesTo, src.get(notesFrom));
            out.put(relsOf(notesTo), utf8(notesRels));
            changed = true;
        }
        if (!changed) {
            return carried;
        }
        if (types.length() > 0) {
            out.put(CT, insertBefore(out.get(CT), "</Types>", types));
        }
        dropOrphans(out, orphans);
        return zip(out);
    }

    // what the writer puts in a notes page whose notes are unedited since the read
    private static final String NOTES_MARK = "<!--cn1-src notes-read-->";

    /// Puts back, in each written slide of the PowerPoint package `carried`, the source markup
    /// of the elements the writer marked as unedited (`cn1-src` comments around the model
    /// markup), with the relationships that markup names added to the written slide's own,
    /// placed as [#pptxUneditedSlides] places them. An element stays as written when its
    /// markup cannot be found, one of its references cannot be placed, or it stands on a
    /// placeholder while the slide's layout is not the source slide's own. The marks go
    /// either way.
    static byte[] pptxSourceElements(Map<String, byte[]> src, byte[] carried, List<String> sources)
            throws IOException {
        if (sources == null || !zipped(carried)) {
            return carried;
        }
        Map<String, byte[]> out = parts(carried);
        String main = mainPart(out);
        if (main == null || !out.containsKey(CT) || !src.containsKey(CT)) {
            return carried;
        }
        List<String> outSlides = slideOrder(out, main);
        if (outSlides.size() != sources.size()) {
            return carried;
        }
        Map<String, String> srcOv = new HashMap<String, String>();
        Map<String, String> srcDef = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOv, srcDef);
        Map<String, String> outOv = new HashMap<String, String>();
        Map<String, String> outDef = new HashMap<String, String>();
        contentTypes(out.get(CT), outOv, outDef);
        Map<Integer, List<String>> bySize = null;
        Map<String, String> copied = new HashMap<String, String>();
        StringBuilder types = new StringBuilder();
        boolean changed = false;
        for (int i = 0; i < sources.size(); i++) {
            String to = outSlides.get(i);
            byte[] data = out.get(to);
            if (data == null) {
                continue;
            }
            String s = str(data);
            if (s.indexOf("<!--cn1-src ") < 0 && !hasLegacy(src, sources.get(i))) {
                continue;
            }
            if (bySize == null) {
                bySize = partsBySize(out);
            }
            String from = sources.get(i);
            String srcXml = from == null || src.get(from) == null ? null : str(src.get(from));
            List<int[]> kids = srcXml == null ? null : slideTreeChildren(srcXml);
            List<Map<String, String>> srcRels = from == null ? null
                    : tags(src.get(relsOf(from)), "Relationship");
            boolean sameLayout = from != null && sameLayout(src, out, from, to);
            StringBuilder rels = new StringBuilder();
            StringBuilder b = new StringBuilder(s.length());
            int last = 0;
            int at = s.indexOf("<!--cn1-src ");
            while (at >= 0) {
                int head = s.indexOf("-->", at);
                int close = head < 0 ? -1 : s.indexOf("<!--/cn1-src-->", head);
                if (close < 0) {
                    break;
                }
                b.append(s.substring(last, at));
                String model = s.substring(head + 3, close);
                String put = kids == null ? null : sourceElement(src, out, from, srcXml, kids,
                        s.substring(at + 12, head), srcRels, sameLayout, bySize, copied, types,
                        rels, srcOv, srcDef, outOv, outDef);
                b.append(put != null ? withShapeIdOf(put, model) : model);
                changed = true;
                last = close + 15;
                at = s.indexOf("<!--cn1-src ", last);
            }
            b.append(s.substring(last));
            String fin = slideLegacy(src, out, from, to, srcXml, b.toString(), srcRels, bySize,
                    copied, types, rels, srcOv, srcDef, outOv, outDef);
            out.put(to, utf8(fin));
            if (rels.length() > 0) {
                changed = true;
                out.put(relsOf(to), insertBefore(out.get(relsOf(to)), RELS_END, rels));
            }
        }
        if (!changed) {
            return carried;
        }
        if (types.length() > 0) {
            out.put(CT, insertBefore(out.get(CT), "</Types>", types));
        }
        return zip(out);
    }

    /// `pkg` with every `cn1-src` mark the writer left in a part removed, the model markup
    /// between them kept: whatever [#pptxSourceElements] did not replace (a slide it could not
    /// pair, a package it gave up on) must not reach the saved file as comments.
    static byte[] withoutSourceMarks(byte[] pkg) throws IOException {
        if (!zipped(pkg)) {
            return pkg;
        }
        Map<String, byte[]> out = parts(pkg);
        boolean changed = false;
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            if (!e.getKey().endsWith(".xml")) {
                continue;
            }
            String s = str(e.getValue());
            if (s.indexOf("<!--cn1-ext ") >= 0) {
                s = withoutExtMark(s);
                if (s.indexOf("<!--cn1-src ") < 0 && s.indexOf("<!--/cn1-src-->") < 0) {
                    out.put(e.getKey(), utf8(s));
                    changed = true;
                    continue;
                }
            }
            if (s.indexOf("<!--cn1-src ") < 0 && s.indexOf("<!--/cn1-src-->") < 0) {
                continue;
            }
            StringBuilder b = new StringBuilder(s.length());
            int last = 0;
            while (true) {
                int open = s.indexOf("<!--cn1-src ", last);
                int close = s.indexOf("<!--/cn1-src-->", last);
                int at = open < 0 ? close : close < 0 ? open : Math.min(open, close);
                if (at < 0) {
                    break;
                }
                int end = s.indexOf("-->", at + 4);
                if (end < 0) {
                    break;
                }
                b.append(s.substring(last, at));
                last = end + 3;
            }
            b.append(s.substring(last));
            e.setValue(utf8(b.toString()));
            changed = true;
        }
        return changed ? zip(out) : pkg;
    }

    private static Map<Integer, List<String>> partsBySize(Map<String, byte[]> out) {
        Map<Integer, List<String>> bySize = new HashMap<Integer, List<String>>();
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            if (!e.getKey().endsWith(".rels") && !CT.equals(e.getKey())) {
                Integer k = Integer.valueOf(e.getValue().length);
                List<String> l = bySize.get(k);
                if (l == null) {
                    l = new ArrayList<String>();
                    bySize.put(k, l);
                }
                l.add(e.getKey());
            }
        }
        return bySize;
    }

    /// Whether the written slide `to` stands on the very layout the source slide `from` did.
    private static boolean sameLayout(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String to) {
        String a = related(src, from, "/slideLayout");
        String b = related(out, to, "/slideLayout");
        return a != null && b != null && src.get(a) != null
                && java.util.Arrays.equals(src.get(a), out.get(b));
    }

    /// The source markup of the element marked `mark` (place and local name), its
    /// relationship ids renamed to new ones appended to `rels`, or null when it cannot go back.
    private static String sourceElement(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String srcXml, List<int[]> kids, String mark,
            List<Map<String, String>> srcRels, boolean sameLayout,
            Map<Integer, List<String>> bySize, Map<String, String> copied, StringBuilder types,
            StringBuilder rels, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        int sp = mark.indexOf(' ');
        if (sp <= 0) {
            return null;
        }
        int place;
        try {
            place = Integer.parseInt(mark.substring(0, sp));
        } catch (NumberFormatException e) {
            return null;
        }
        if (place < 0 || place >= kids.size()) {
            return null;
        }
        int[] k = kids.get(place);
        String el = srcXml.substring(k[0], k[1]);
        String name = mark.substring(sp + 1);
        int nameEnd = 1;
        while (nameEnd < el.length() && el.charAt(nameEnd) > ' ' && el.charAt(nameEnd) != '>'
                && el.charAt(nameEnd) != '/') {
            nameEnd++;
        }
        String qn = el.substring(1, nameEnd);
        if (!qn.equals(name) && !qn.endsWith(":" + name)) {
            return null;
        }
        if (!sameLayout && (el.indexOf(":ph ") >= 0 || el.indexOf(":ph/") >= 0
                || el.indexOf("<ph ") >= 0 || el.indexOf("<ph/") >= 0)) {
            return null;
        }
        Map<String, byte[]> add = new HashMap<String, byte[]>();
        Map<String, String> addCopied = new HashMap<String, String>(copied);
        StringBuilder addTypes = new StringBuilder();
        StringBuilder addRels = new StringBuilder();
        String put = el;
        if (srcRels != null) {
            for (Map<String, String> r : srcRels) {
                String id = r.get("Id");
                String type = r.get("Type");
                String target = r.get("Target");
                if (id == null || type == null || target == null
                        || el.indexOf("=\"" + id + "\"") < 0) {
                    continue;
                }
                boolean external = "External".equals(r.get("TargetMode"));
                String dest;
                if (external) {
                    dest = target;
                } else if (type.endsWith("/slide") || type.endsWith("/slideLayout")
                        || type.endsWith("/notesSlide")) {
                    return null;
                } else {
                    dest = placePart(src, out, ZipParts.resolve(from, target), bySize, add,
                            addCopied, addTypes, srcOv, srcDef, outOv, outDef, 0);
                    if (dest == null) {
                        return null;
                    }
                    dest = "/" + dest;
                }
                String fresh = "rIdCn1E" + (rels.length() + addRels.length()) + "x" + id;
                addRels.append("<Relationship Id=\"").append(attr(fresh)).append("\" Type=\"")
                        .append(attr(type)).append("\" Target=\"").append(attr(dest))
                        .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
                put = replaceAll(put, "=\"" + id + "\"", "=\"" + fresh + "\"");
            }
        }
        if (srcRels != null && put.indexOf("relIds") >= 0
                && !diagramDrawing(src, out, from, el, srcRels, bySize, add, addCopied, addTypes,
                        addRels, rels.length(), srcOv, srcDef, outOv, outDef)) {
            return null;
        }
        // the element's prefixes, declared on the source slide's root
        put = RawXml.declareFrom(srcXml, put);
        out.putAll(add);
        copied.putAll(addCopied);
        types.append(addTypes);
        rels.append(addRels);
        return put;
    }

    /// Carries the drawing of the SmartArt frame `el` (source markup of the slide `from`)
    /// along with its data part: the data part names the drawing by a relationship of the
    /// slide (`dataModelExt relId`), which the frame itself never names. The drawing gets a
    /// fresh relationship in `addRels` and the copied data part in `add` names that one.
    /// False when the data part was not copied fresh, so its reference cannot be rewritten,
    /// or the drawing cannot be placed; true when there is nothing to carry.
    private static boolean diagramDrawing(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String el, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, byte[]> add,
            Map<String, String> addCopied, StringBuilder addTypes, StringBuilder addRels,
            int relsBefore, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        // every data part the markup names: a choice of markups names one per branch
        for (int at = el.indexOf(":dm=\""); at >= 0; at = el.indexOf(":dm=\"", at + 5)) {
            if (!diagramDrawingOf(src, out, from, attrAfter(el.substring(at), ":dm=\""), srcRels,
                    bySize, add, addCopied, addTypes, addRels, relsBefore, srcOv, srcDef, outOv,
                    outDef)) {
                return false;
            }
        }
        return true;
    }

    private static boolean diagramDrawingOf(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String dmId, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, byte[]> add,
            Map<String, String> addCopied, StringBuilder addTypes, StringBuilder addRels,
            int relsBefore, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        Map<String, String> dmRel = relById(srcRels, dmId);
        if (dmRel == null || dmRel.get("Target") == null) {
            return true;
        }
        String dmPath = ZipParts.resolve(from, dmRel.get("Target"));
        byte[] dmData = src.get(dmPath);
        String dmXml = dmData == null ? null : str(dmData);
        int ext = dmXml == null ? -1 : dmXml.indexOf("dataModelExt");
        String drawingId = ext < 0 ? null : attrAfter(dmXml.substring(ext), "relId=\"");
        Map<String, String> drawingRel = relById(srcRels, drawingId);
        if (drawingRel == null || drawingRel.get("Target") == null
                || drawingRel.get("Type") == null || "External".equals(drawingRel.get("TargetMode"))
                || src.get(ZipParts.resolve(from, drawingRel.get("Target"))) == null) {
            // no drawing to carry: a data part naming a drawing the package lacks keeps the
            // diagram, which an application lays out again from its data
            return true;
        }
        String dmDest = addCopied.get(dmPath);
        if (dmDest == null || add.get(dmDest) == null) {
            return false;
        }
        String dest = placePart(src, out, ZipParts.resolve(from, drawingRel.get("Target")), bySize,
                add, addCopied, addTypes, srcOv, srcDef, outOv, outDef, 0);
        if (dest == null) {
            return false;
        }
        String fresh = "rIdCn1E" + (relsBefore + addRels.length()) + "x" + drawingId;
        addRels.append("<Relationship Id=\"").append(attr(fresh)).append("\" Type=\"")
                .append(attr(drawingRel.get("Type"))).append("\" Target=\"/").append(attr(dest))
                .append("\"/>");
        String at = dmXml.substring(0, ext);
        String rest = dmXml.substring(ext);
        add.put(dmDest, utf8(at + replaceFirstAttr(rest, "relId=\"" + drawingId + "\"",
                "relId=\"" + fresh + "\"")));
        return true;
    }

    /// The value of the attribute whose name and opening quote `head` is, first in `xml`.
    private static String attrAfter(String xml, String head) {
        int at = xml.indexOf(head);
        int end = at < 0 ? -1 : xml.indexOf('"', at + head.length());
        return end < 0 ? null : xml.substring(at + head.length(), end);
    }

    private static Map<String, String> relById(List<Map<String, String>> rels, String id) {
        if (id == null) {
            return null;
        }
        for (Map<String, String> r : rels) {
            if (id.equals(r.get("Id"))) {
                return r;
            }
        }
        return null;
    }

    private static String replaceFirstAttr(String s, String was, String now) {
        int at = s.indexOf(was);
        return at < 0 ? s : s.substring(0, at) + now + s.substring(at + was.length());
    }

    /// `el` with the id of its first `cNvPr` set to the one `model` has, so ids stay unique.
    private static String withShapeIdOf(String el, String model) {
        String id = firstShapeId(model);
        int nv = el.indexOf("cNvPr ");
        int end = nv < 0 ? -1 : el.indexOf('>', nv);
        int at = nv < 0 ? -1 : el.indexOf(" id=\"", nv);
        if (id == null || end < 0 || at < 0 || at > end) {
            return el;
        }
        int close = el.indexOf('"', at + 5);
        return el.substring(0, at + 5) + id + el.substring(close);
    }

    private static String firstShapeId(String xml) {
        int nv = xml.indexOf("cNvPr ");
        int end = nv < 0 ? -1 : xml.indexOf('>', nv);
        int at = nv < 0 ? -1 : xml.indexOf(" id=\"", nv);
        if (end < 0 || at < 0 || at > end) {
            return null;
        }
        int close = xml.indexOf('"', at + 5);
        return close < 0 ? null : xml.substring(at + 5, close);
    }

    /// The relationships part for the source slide `from` put back as the written slide `to`,
    /// or null when one of its relationships cannot be placed in `out`.
    private static String sourceSlideRels(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String to, List<Map<String, String>> written, Map<String, String> slideOf,
            Map<Integer, List<String>> bySize, Map<String, byte[]> add, Map<String, String> copied,
            StringBuilder types, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        StringBuilder rels = new StringBuilder(RELS_HEAD);
        Set<String> kinds = new HashSet<String>();
        for (Map<String, String> r : tags(src.get(relsOf(from)), "Relationship")) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null) {
                return null;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            String kind = writtenKind(type);
            String dest;
            if (external) {
                dest = target;
            } else if (kind != null) {
                dest = writtenTarget(written, kind, to);
                if (dest == null) {
                    // a layout is required; notes or comments the model dropped go with it
                    if ("/slideLayout".equals(kind)) {
                        return null;
                    }
                    continue;
                }
                // the very layout the source slide stood on, carried as it was; a layout of
                // the same name the writer made would put other placeholders under the slide
                if ("/slideLayout".equals(kind) && !java.util.Arrays.equals(out.get(dest),
                        src.get(ZipParts.resolve(from, target)))) {
                    return null;
                }
                kinds.add(kind);
                dest = "/" + dest;
            } else if (type.endsWith("/slide")) {
                dest = slideOf.get(ZipParts.resolve(from, target));
                if (dest == null) {
                    return null;
                }
                dest = "/" + dest;
            } else {
                dest = placePart(src, out, ZipParts.resolve(from, target), bySize, add, copied,
                        types, srcOv, srcDef, outOv, outDef, 0);
                if (dest == null) {
                    return null;
                }
                dest = "/" + dest;
            }
            rels.append("<Relationship Id=\"").append(attr(id)).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"").append(attr(dest))
                    .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
        }
        // a slide must stand on a layout; one whose source named none stays the writer's
        if (!kinds.contains("/slideLayout")) {
            return null;
        }
        // the written notes and comments the source slide had none of still belong to it
        int k = 1;
        for (Map<String, String> w : written) {
            String kind = w.get("Type") == null ? null : writtenKind(w.get("Type"));
            if (kind != null && !kinds.contains(kind) && !"/slideLayout".equals(kind)
                    && w.get("Target") != null) {
                rels.append("<Relationship Id=\"rIdCn1W").append(k++).append("\" Type=\"")
                        .append(attr(w.get("Type"))).append("\" Target=\"/")
                        .append(attr(ZipParts.resolve(to, w.get("Target")))).append("\"/>");
            }
        }
        return rels.append(RELS_END).toString();
    }

    /// The relationships part for the source notes page `from` put back as the written notes
    /// page `to` of the written slide `slide`, or null when its notes master is not the
    /// source's own or one of its relationships cannot be placed in `out`.
    private static String sourceNotesRels(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String to, String slide, List<Map<String, String>> written,
            Map<Integer, List<String>> bySize, Map<String, byte[]> add, Map<String, String> copied,
            StringBuilder types, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        StringBuilder rels = new StringBuilder(RELS_HEAD);
        for (Map<String, String> r : tags(src.get(relsOf(from)), "Relationship")) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null) {
                return null;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            String dest;
            if (external) {
                dest = target;
            } else if (type.endsWith("/notesMaster")) {
                dest = writtenTarget(written, "/notesMaster", to);
                if (dest == null || !java.util.Arrays.equals(out.get(dest),
                        src.get(ZipParts.resolve(from, target)))) {
                    return null;
                }
                dest = "/" + dest;
            } else if (type.endsWith("/slide")) {
                dest = "/" + slide;
            } else {
                dest = placePart(src, out, ZipParts.resolve(from, target), bySize, add, copied,
                        types, srcOv, srcDef, outOv, outDef, 0);
                if (dest == null) {
                    return null;
                }
                dest = "/" + dest;
            }
            rels.append("<Relationship Id=\"").append(attr(id)).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"").append(attr(dest))
                    .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
        }
        return rels.append(RELS_END).toString();
    }

    /// Which of [#WRITTEN_SLIDE_RELS] a relationship type is, or null.
    private static String writtenKind(String type) {
        for (String k : WRITTEN_SLIDE_RELS) {
            if (type.endsWith(k)) {
                return k;
            }
        }
        return null;
    }

    /// The part the written slide `to` relates to by `kind`, or null.
    private static String writtenTarget(List<Map<String, String>> written, String kind, String to) {
        for (Map<String, String> w : written) {
            String t = w.get("Type");
            if (t != null && t.endsWith(kind) && w.get("Target") != null
                    && !"External".equals(w.get("TargetMode"))) {
                return ZipParts.resolve(to, w.get("Target"));
            }
        }
        return null;
    }

    /// Where the source part `path` stands in `out`: a part of identical bytes, type and no
    /// relationships of its own, or a copy under a fresh name, with the parts it relates to
    /// placed the same way. Null when it, or anything it relates to, cannot be placed.
    private static String placePart(Map<String, byte[]> src, Map<String, byte[]> out, String path,
            Map<Integer, List<String>> bySize, Map<String, byte[]> add, Map<String, String> copied,
            StringBuilder types, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef, int depth) {
        byte[] data = src.get(path);
        String type = typeOf(path, srcOv, srcDef);
        if (data == null || type == null || depth > 4) {
            return null;
        }
        if (copied.containsKey(path)) {
            return copied.get(path);
        }
        byte[] rels = src.get(relsOf(path));
        if (rels == null) {
            List<String> same = bySize.get(Integer.valueOf(data.length));
            if (same != null) {
                for (String o : same) {
                    if (out.get(relsOf(o)) == null && type.equals(typeOf(o, outOv, outDef))
                            && java.util.Arrays.equals(out.get(o), data)) {
                        return o;
                    }
                }
            }
        }
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        String stem = dot > slash ? path.substring(0, dot) : path;
        String ext = dot > slash ? path.substring(dot) : "";
        // its own name while that is free, so a reader sees the part it saved
        String fresh = path;
        for (int n = 1; out.containsKey(fresh) || add.containsKey(fresh); n++) {
            fresh = stem + "Cn1" + (n == 1 ? "" : String.valueOf(n)) + ext;
        }
        copied.put(path, fresh);
        add.put(fresh, data);
        if (!type.equals(typeOf(fresh, outOv, outDef))) {
            types.append("<Override PartName=\"/").append(attr(fresh)).append("\" ContentType=\"")
                    .append(attr(type)).append("\"/>");
        }
        if (rels != null) {
            StringBuilder b = new StringBuilder(RELS_HEAD);
            for (Map<String, String> r : tags(rels, "Relationship")) {
                String t = r.get("Target");
                if (r.get("Id") == null || r.get("Type") == null || t == null) {
                    return null;
                }
                boolean external = "External".equals(r.get("TargetMode"));
                String dest = t;
                if (!external) {
                    dest = placePart(src, out, ZipParts.resolve(path, t), bySize, add, copied,
                            types, srcOv, srcDef, outOv, outDef, depth + 1);
                    if (dest == null) {
                        return null;
                    }
                    dest = "/" + dest;
                }
                b.append("<Relationship Id=\"").append(attr(r.get("Id"))).append("\" Type=\"")
                        .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(dest))
                        .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
            }
            add.put(relsOf(fresh), utf8(b.append(RELS_END).toString()));
        }
        return fresh;
    }

    /// Removes each of `candidates` that no relationship in `out` names any more, with its
    /// own relationships, its content type override and, the same way, what only it named.
    private static void dropOrphans(Map<String, byte[]> out, List<String> candidates) {
        List<String> pending = candidates;
        while (!pending.isEmpty()) {
            Set<String> named = new HashSet<String>();
            for (Map.Entry<String, byte[]> e : out.entrySet()) {
                if (e.getKey().endsWith(".rels")) {
                    String owner = ROOT_RELS.equals(e.getKey()) ? "" : ownerOf(e.getKey());
                    for (Map<String, String> r : tags(e.getValue(), "Relationship")) {
                        if (r.get("Target") != null && !"External".equals(r.get("TargetMode"))) {
                            named.add(ZipParts.resolve(owner, r.get("Target")));
                        }
                    }
                }
            }
            List<String> next = new ArrayList<String>();
            for (String c : pending) {
                if (named.contains(c) || !out.containsKey(c)) {
                    continue;
                }
                out.remove(c);
                for (Map<String, String> r : tags(out.remove(relsOf(c)), "Relationship")) {
                    if (r.get("Target") != null && !"External".equals(r.get("TargetMode"))) {
                        next.add(ZipParts.resolve(c, r.get("Target")));
                    }
                }
                String ct = str(out.get(CT));
                int at = ct.indexOf("PartName=\"/" + attr(c) + "\"");
                int lt = at < 0 ? -1 : ct.lastIndexOf('<', at);
                int gt = at < 0 ? -1 : ct.indexOf('>', at);
                if (lt >= 0 && gt > lt) {
                    out.put(CT, utf8(ct.substring(0, lt) + ct.substring(gt + 1)));
                }
            }
            pending = next;
        }
    }

    /// The part a relationships part belongs to: `ppt/slides/_rels/slide1.xml.rels` is
    /// `ppt/slides/slide1.xml`.
    private static String ownerOf(String rels) {
        int r = rels.lastIndexOf("_rels/");
        return rels.substring(0, r) + rels.substring(r + 6, rels.length() - 5);
    }

    /// `out` with the page of each written slide in `unedited` replaced by the source page it
    /// was read from (`page:N` in `sources`, the Nth page of `src`), verbatim, its automatic
    /// styles renamed as [#odsSheets(String, String, Set)] does. A page stays the writer's
    /// when its master page, its layout or a common style it names is not in `common`, when
    /// a link on it names a page the saved deck no longer has, or when an identifier on it
    /// is one the writer gave something else.
    static String odpPages(String src, String out, List<String> sources, Set<Integer> unedited,
            String common) {
        List<int[]> from = pageSpans(src);
        List<int[]> to = pageSpans(out);
        if (to.size() != sources.size()) {
            return out;
        }
        Set<String> names = new HashSet<String>();
        for (int[] t : to) {
            String name = attrValue(out.substring(t[0], tagEnd(out, t[0]) + 1), "draw:name");
            if (name != null) {
                names.add(name);
            }
        }
        StringBuilder r = new StringBuilder(out.length() + 4096);
        StringBuilder styles = new StringBuilder();
        Set<String> copied = new HashSet<String>();
        int at = 0;
        for (int i = 0; i < to.size(); i++) {
            String id = sources.get(i);
            if (!unedited.contains(Integer.valueOf(i)) || id == null || !id.startsWith("page:")) {
                continue;
            }
            int n = (int) number(id.substring(5)) - 1;
            if (n < 0 || n >= from.size()) {
                continue;
            }
            int[] t = to.get(i);
            String page = src.substring(from.get(n)[0], from.get(n)[1]);
            if (!odpPageFits(page, out, t, names, common)) {
                continue;
            }
            StringBuilder own = new StringBuilder();
            Set<String> mine = new HashSet<String>(copied);
            String renamed = renameStyles(src, page, own, mine);
            if (!commonResolves(own, common) || !commonResolves(renamed, common)) {
                continue;
            }
            copied.addAll(mine);
            styles.append(own);
            r.append(out, at, t[0]).append(renamed);
            at = t[1];
        }
        if (at == 0) {
            return out;
        }
        r.append(out, at, out.length());
        String result = r.toString();
        int close = result.indexOf("</office:automatic-styles>");
        if (close < 0) {
            return out;
        }
        return result.substring(0, close) + styles + result.substring(close);
    }

    /// Whether the source `page` can stand in place of the written page at `span` of `out`.
    private static boolean odpPageFits(String page, String out, int[] span, Set<String> names,
            String common) {
        String head = page.substring(0, tagEnd(page, 0) + 1);
        String[] refs = {"draw:master-page-name", "presentation:presentation-page-layout-name"};
        for (String a : refs) {
            String v = attrValue(head, a);
            if (v != null && v.length() > 0 && common.indexOf(" style:name=\"" + v + "\"") < 0) {
                return false;
            }
        }
        for (String link : attrValues(page, "xlink:href")) {
            if (link.length() > 1 && link.charAt(0) == '#' && !names.contains(link.substring(1))) {
                return false;
            }
        }
        String[] ids = {"xml:id", "draw:id", "draw:control"};
        for (String a : ids) {
            for (String v : attrValues(page, a)) {
                String mark = a + "=\"" + v + "\"";
                int k = out.indexOf(mark);
                // a form control names its definition in the page's own forms, which come along
                if (k >= 0 && (k < span[0] || k >= span[1]) && !"draw:control".equals(a)) {
                    return false;
                }
                if ("draw:control".equals(a) && page.indexOf("form:id=\"" + v + "\"") < 0
                        && page.indexOf("xml:id=\"" + v + "\"") < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /// The attributes of a timing tree that name an element of the page by its id.
    private static final String[] ANIM_TARGETS = {"smil:targetElement", "presentation:master-element",
        "anim:sub-item-target"};

    /// The effect nodes of a timing tree: one per click, with-previous or after-previous build.
    private static final String[] ANIM_EFFECTS = {"presentation:node-type=\"on-click\"",
        "presentation:node-type=\"with-previous\"", "presentation:node-type=\"after-previous\""};

    /// `out` with the timing tree (`anim:par` of node type `timing-root`) of each source page
    /// put in place of the one the writer gave the written page of the same `draw:name`, so
    /// the motion paths, attribute animations, transition filters and sounds the model reads
    /// only as simple builds survive a save. A page keeps the writer's tree when an element
    /// the source tree targets is not on the written page under the same id (a shape was
    /// deleted or could not be kept), when the writer's tree targets an element the source
    /// tree does not, or when the two trees hold a different number of effects: the builds
    /// were edited, and the model's are the current ones.
    /// `out` with the source's slide show settings (`presentation:settings`: pointer, pen,
    /// looping, pause) put back when the writer wrote none. Only a self-closed element naming
    /// no slide is carried: a start page or a custom show names slides an edit may have
    /// renamed or deleted, so those settings are left to the model.
    static String odpSettings(String src, String out) {
        if (out.indexOf("<presentation:settings") >= 0) {
            return out;
        }
        int at = src.indexOf("<presentation:settings");
        int close = out.lastIndexOf("</office:presentation>");
        if (at < 0 || close < 0) {
            return out;
        }
        int gt = tagEnd(src, at);
        if (gt < 0 || src.charAt(gt - 1) != '/') {
            return out;
        }
        String tag = src.substring(at, gt + 1);
        if (tag.indexOf("presentation:start-page") >= 0 || tag.indexOf("presentation:show=") >= 0) {
            return out;
        }
        return out.substring(0, close) + tag + out.substring(close);
    }

    static String odpAnimations(String src, String out) {
        Map<String, String> trees = new HashMap<String, String>();
        Map<String, String> heads = new HashMap<String, String>();
        for (int[] sp : pageSpans(src)) {
            String page = src.substring(sp[0], sp[1]);
            String head = page.substring(0, tagEnd(page, 0) + 1);
            String name = attrValue(head, "draw:name");
            int[] t = timingRoot(page);
            if (name != null && t != null && !trees.containsKey(name)) {
                trees.put(name, page.substring(t[0], t[1]));
                heads.put(name, head);
            }
        }
        if (trees.isEmpty()) {
            return out;
        }
        StringBuilder r = new StringBuilder(out.length() + 4096);
        int at = 0;
        for (int[] sp : pageSpans(out)) {
            String page = out.substring(sp[0], sp[1]);
            int headEnd = tagEnd(page, 0) + 1;
            String head = page.substring(0, headEnd);
            String name = attrValue(head, "draw:name");
            String tree = name == null ? null : trees.get(name);
            if (tree == null) {
                continue;
            }
            Set<String> ids = new HashSet<String>(attrValues(page, "draw:id"));
            ids.addAll(attrValues(page, "xml:id"));
            int[] own = timingRoot(page);
            String mine = own == null ? "" : page.substring(own[0], own[1]);
            Set<String> wanted = new HashSet<String>();
            Set<String> written = new HashSet<String>();
            for (String a : ANIM_TARGETS) {
                wanted.addAll(attrValues(tree, a));
                written.addAll(attrValues(mine, a));
            }
            if (!ids.containsAll(wanted) || !wanted.containsAll(written)
                    || effects(tree) != effects(mine)) {
                continue;
            }
            // a begin or end condition may name the page itself (`id1.begin`)
            String newHead = head;
            String srcHead = heads.get(name);
            String[] pageIds = {"xml:id", "draw:id"};
            for (String a : pageIds) {
                String v = attrValue(srcHead, a);
                if (newHead != null && v != null && attrValue(head, a) == null
                        && tree.indexOf("\"" + v + ".") >= 0) {
                    if (out.indexOf(a + "=\"" + v + "\"") >= 0) {
                        newHead = null;
                    } else {
                        newHead = newHead.substring(0, newHead.length() - 1) + " " + a + "=\"" + v
                                + "\">";
                    }
                }
            }
            if (newHead == null) {
                continue;
            }
            r.append(out, at, sp[0]).append(newHead);
            if (own != null) {
                r.append(page, headEnd, own[0]).append(tree).append(page, own[1], page.length());
            } else {
                int close = page.lastIndexOf("</draw:page>");
                r.append(page, headEnd, close).append(tree).append(page, close, page.length());
            }
            at = sp[1];
        }
        if (at == 0) {
            return out;
        }
        return r.append(out, at, out.length()).toString();
    }

    /// The number of effect nodes in a timing tree.
    private static int effects(String tree) {
        int n = 0;
        for (String e : ANIM_EFFECTS) {
            for (int k = tree.indexOf(e); k >= 0; k = tree.indexOf(e, k + 1)) {
                n++;
            }
        }
        return n;
    }

    /// The span of the page's timing tree, its `anim:par` of node type `timing-root` with the
    /// `anim:par` elements nested in it, or null.
    static int[] timingRoot(String page) {
        int k = page.indexOf("presentation:node-type=\"timing-root\"");
        if (k < 0) {
            return null;
        }
        int start = page.lastIndexOf("<anim:par", k);
        if (start < 0 || tagEnd(page, start) < k) {
            return null;
        }
        int depth = 0;
        int i = start;
        while (i < page.length()) {
            int open = page.indexOf("<anim:par", i);
            int close = page.indexOf("</anim:par>", i);
            if (close < 0) {
                return null;
            }
            if (open >= 0 && open < close) {
                int gt = tagEnd(page, open);
                if (gt < 0) {
                    return null;
                }
                char c = page.charAt(open + 9);
                boolean par = c == ' ' || c == '>' || c == '/';
                if (par && page.charAt(gt - 1) != '/') {
                    depth++;
                } else if (par && depth == 0) {
                    return new int[] {start, gt + 1};
                }
                i = gt + 1;
            } else {
                depth--;
                i = close + "</anim:par>".length();
                if (depth == 0) {
                    return new int[] {start, i};
                }
            }
        }
        return null;
    }

    /// Style reference attributes a notes page carries, renamed together with the automatic
    /// styles they name when [#odpNotes(String, String)] puts the page back.
    private static final String[] NOTES_STYLE_ATTRS = {"draw:style-name", "presentation:style-name",
        "draw:text-style-name", "text:style-name"};

    /// `out` with the notes page of each source slide put back on the written slide of the same
    /// `draw:name`, when the writer wrote that slide none and the source notes hold no text: an
    /// empty notes page (its thumbnail and placeholder geometry) is one the model never held,
    /// while notes with text the writer dropped were deleted. The content automatic styles the
    /// page names come along under a `cn1n` prefix, so they meet none of the writer's.
    static String odpNotes(String src, String out) {
        Map<String, String> notes = new HashMap<String, String>();
        String open = "<draw:page ";
        for (int i = src.indexOf(open); i >= 0; i = src.indexOf(open, i + 1)) {
            int gt = tagEnd(src, i);
            int end = src.indexOf("</draw:page>", i);
            if (gt < 0 || end < 0) {
                break;
            }
            String name = attrValue(src.substring(i, gt + 1), "draw:name");
            int n = src.indexOf("<presentation:notes", gt);
            if (name != null && n >= 0 && n < end) {
                int ngt = tagEnd(src, n);
                if (ngt > 0 && ngt < end && src.charAt(ngt - 1) == '/') {
                    // a self-closed notes page: no text, only its page style (header, footer
                    // and date switches)
                    notes.put(name, src.substring(n, ngt + 1));
                    continue;
                }
                int ne = src.indexOf("</presentation:notes>", n);
                if (ne >= 0 && ne < end && plainText(src, n, ne).length() == 0) {
                    notes.put(name, src.substring(n, ne + "</presentation:notes>".length()));
                }
            }
        }
        if (notes.isEmpty()) {
            return out;
        }
        StringBuilder r = new StringBuilder(out.length() + 1024);
        StringBuilder styles = new StringBuilder();
        Set<String> copied = new HashSet<String>();
        int from = 0;
        for (int i = out.indexOf(open); i >= 0; i = out.indexOf(open, i + 1)) {
            int gt = tagEnd(out, i);
            int end = out.indexOf("</draw:page>", i);
            if (gt < 0 || end < 0) {
                break;
            }
            String block = notes.get(attrValue(out.substring(i, gt + 1), "draw:name"));
            int has = out.indexOf("<presentation:notes", gt);
            if (block == null || (has >= 0 && has < end)) {
                continue;
            }
            for (String a : NOTES_STYLE_ATTRS) {
                String mark = a + "=\"";
                for (int k = block.indexOf(mark); k >= 0; k = block.indexOf(mark, k + 1)) {
                    int q = block.indexOf('"', k + mark.length());
                    if (q < 0) {
                        break;
                    }
                    String style = block.substring(k + mark.length(), q);
                    String def = automaticStyle(src, style);
                    if (def == null) {
                        continue;
                    }
                    if (copied.add(style)) {
                        styles.append(replaceAll(def, "style:name=\"" + style + "\"",
                                "style:name=\"cn1n" + style + "\""));
                    }
                    block = block.substring(0, k + mark.length()) + "cn1n" + block.substring(k + mark.length());
                }
            }
            r.append(out, from, end).append(block);
            from = end;
        }
        r.append(out, from, out.length());
        String result = r.toString();
        int close = result.indexOf("</office:automatic-styles>");
        if (styles.length() > 0 && close >= 0) {
            result = result.substring(0, close) + styles + result.substring(close);
        }
        return result;
    }

    /// `out` with each `table:table` named in `unedited` replaced by the source table of that
    /// name, verbatim: a sheet the user never touched keeps its charts, shapes, covered cells,
    /// rich text and every style property the model does not hold. The content automatic
    /// styles the table names (and those they name in turn: data styles, parents, maps) come
    /// along under a `cn1s` prefix, so none meets a style of the writer's own numbering.
    /// The parts of a spreadsheet the model does not hold, put back into `result`: the data
    /// styles (number, currency, boolean and the other formats, conditional sections and all)
    /// of the content's automatic styles and of the common styles that the written parts lack
    /// by name, and the iterative calculation settings. A format the written cells do not name
    /// is only a definition, so nothing an edit changed can come back through one.
    private static void odsSettings(Map<String, byte[]> src, Map<String, byte[]> result) {
        String was = str(result.get("content.xml"));
        String c = odsIteration(str(src.get("content.xml")),
                textDataStyles(str(src.get("content.xml")), was, "office:automatic-styles"));
        if (!c.equals(was)) {
            result.put("content.xml", utf8(c));
        }
        if (src.containsKey("styles.xml") && result.containsKey("styles.xml")) {
            String sw = str(result.get("styles.xml"));
            String st = textDataStyles(str(src.get("styles.xml")), sw);
            if (!st.equals(sw)) {
                result.put("styles.xml", utf8(st));
            }
        }
    }

    /// `out` with the source's `table:iteration` (iterative calculation: its status, steps and
    /// largest change) in its calculation settings, which the model never holds; `out` as it
    /// is when it already states one, or the source states none.
    static String odsIteration(String src, String out) {
        int cs = src.indexOf("<table:calculation-settings");
        int end = cs < 0 ? -1 : src.indexOf("</table:calculation-settings>", cs);
        int it = end < 0 ? -1 : src.indexOf("<table:iteration", cs);
        int[] span = it < 0 || it > end ? null : elementSpan(src, it);
        if (span == null || out.indexOf("<table:iteration") >= 0) {
            return out;
        }
        String iteration = src.substring(span[0], span[1]);
        int o = out.indexOf("<table:calculation-settings");
        int gt = o < 0 ? -1 : tagEnd(out, o);
        if (gt < 0) {
            return out;
        }
        if (out.charAt(gt - 1) == '/') {
            return out.substring(0, gt - 1) + ">" + iteration + "</table:calculation-settings>"
                    + out.substring(gt + 1);
        }
        int close = out.indexOf("</table:calculation-settings>", gt);
        return close < 0 ? out : out.substring(0, close) + iteration + out.substring(close);
    }

    static String odsSheets(String src, String out, Set<String> unedited) {
        return odsSheets(src, out, unedited, null);
    }

    /// [#odsSheets(String, String, Set)], leaving a table the model's when a style it brings
    /// names a common style, data style or master page that `common` (the styles part being
    /// saved; null to skip the check) does not define: the source's page and cell look would
    /// otherwise fall back to defaults, which is worse than the model's own copy.
    static String odsSheets(String src, String out, Set<String> unedited, String common) {
        String tables = odsTables(src, out, unedited, common);
        return odsDatabaseRanges(src, odsLinkedTables(src, tables, common), unedited);
    }

    /// `out` with the source's cached copies of external links' sheets (the top-level tables
    /// holding a `table:table-source`, with their `table:table-properties`) after its last
    /// table, styles renamed as [#odsTables] does. The model holds no such sheet, and formulas
    /// name them by their table name: without the copy a reference to another file has no
    /// value until the link is refreshed. A copy is the other file's results, which no edit
    /// of this workbook changes, so it travels whatever was edited; one whose name the writer
    /// already used, or whose styles `common` cannot resolve, stays out.
    static String odsLinkedTables(String src, String out, String common) {
        int o = out.indexOf("<office:spreadsheet");
        if (o < 0 || out.indexOf("</office:spreadsheet>") < 0) {
            return out;
        }
        Set<String> have = new HashSet<String>(tableNames(out, false));
        StringBuilder add = new StringBuilder();
        StringBuilder styles = new StringBuilder();
        Set<String> copied = new HashSet<String>();
        String mark = "style:name=\"cn1s";
        for (int i = out.indexOf(mark); i >= 0; i = out.indexOf(mark, i + 1)) {
            int q = out.indexOf('"', i + mark.length());
            if (q > 0) {
                copied.add(out.substring(i + mark.length(), q));
            }
        }
        for (int i = nextTable(src, 0); i >= 0; i = nextTable(src, i + 1)) {
            int gt = tagEnd(src, i);
            int end = tableEnd(src, i);
            if (gt < 0 || end < 0) {
                break;
            }
            int link = src.indexOf("<table:table-source", gt);
            int inner = nextTable(src, gt);
            String name = attrValue(src.substring(i, gt + 1), "table:name");
            if (link >= 0 && link < end && (inner < 0 || inner > link) && name != null
                    && !have.contains(name)) {
                StringBuilder own = new StringBuilder();
                Set<String> mine = new HashSet<String>(copied);
                String table = renameStyles(src, src.substring(i, end), own, mine);
                if (commonResolves(own, common) && commonResolves(table, common)) {
                    copied.addAll(mine);
                    styles.append(own);
                    add.append(table);
                    have.add(name);
                }
            }
            i = end - 1;
        }
        if (add.length() == 0) {
            return out;
        }
        int at = afterTables(out, o);
        String r = out.substring(0, at) + add + out.substring(at);
        if (styles.length() > 0) {
            int close = r.indexOf("</office:automatic-styles>");
            if (close < 0) {
                return out;
            }
            r = r.substring(0, close) + styles + r.substring(close);
        }
        return r;
    }

    /// `out` with each of the source's database ranges whose range addresses name only
    /// sheets that are unedited (by the name they are saved under), when the writer wrote no
    /// database ranges of its own. The model holds none: a range on an edited sheet may no
    /// longer frame its rows, and one on a sheet deleted or renamed names a sheet that is not
    /// there (the name is the only link the saved file keeps to the source's sheet), so both
    /// are dropped rather than written stale.
    static String odsDatabaseRanges(String src, String out, Set<String> unedited) {
        String open = "<table:database-ranges";
        String close = "</table:database-ranges>";
        int s = src.indexOf(open);
        int se = s < 0 ? -1 : src.indexOf(close, s);
        int o = out.indexOf("<office:spreadsheet");
        int oe = out.indexOf("</office:spreadsheet>");
        if (se < 0 || o < 0 || oe < 0 || out.indexOf(open) >= 0) {
            return out;
        }
        StringBuilder keep = new StringBuilder();
        String one = "<table:database-range";
        for (int i = src.indexOf(one, s); i >= 0 && i < se; i = src.indexOf(one, i + 1)) {
            char c = src.charAt(i + one.length());
            if (c != ' ' && c != '>' && c != '/') {
                continue;
            }
            int[] span = elementSpan(src, i);
            if (span == null || span[1] > se) {
                break;
            }
            String range = src.substring(span[0], span[1]);
            if (rangeSheetsIn(range, unedited)) {
                keep.append(range);
            }
            i = span[1] - 1;
        }
        if (keep.length() == 0) {
            return out;
        }
        // after the workbook's names, which follow the last table, and before the pivot
        // tables, consolidations and DDE links ODF puts after them
        int at = afterTables(out, o);
        String nOpen = "<table:named-expressions";
        int n = out.indexOf(nOpen, at);
        if (n >= 0 && n < oe && out.substring(at, n).trim().length() == 0) {
            int[] names = elementSpan(out, n);
            if (names != null) {
                at = names[1];
            }
        }
        if (at > oe) {
            return out;
        }
        return out.substring(0, at) + "<table:database-ranges>" + keep + close + out.substring(at);
    }

    /// Whether every sheet the `...range-address` attributes of `xml` name is in `sheets`,
    /// and at least one is named.
    private static boolean rangeSheetsIn(String xml, Set<String> sheets) {
        String mark = "range-address=\"";
        boolean any = false;
        for (int i = xml.indexOf(mark); i >= 0; i = xml.indexOf(mark, i + 1)) {
            int v = i + mark.length();
            int q = xml.indexOf('"', v);
            if (q < 0) {
                return false;
            }
            String value = unescape(xml.substring(v, q));
            int k = 0;
            int len = value.length();
            while (k < len) {
                char c = value.charAt(k);
                if (c == ' ' || c == ':' || c == '$') {
                    k++;
                    continue;
                }
                String sheet = null;
                if (c == '\'') {
                    StringBuilder b = new StringBuilder();
                    int j = k + 1;
                    while (j < len) {
                        if (value.charAt(j) == '\'') {
                            if (j + 1 < len && value.charAt(j + 1) == '\'') {
                                b.append('\'');
                                j += 2;
                                continue;
                            }
                            break;
                        }
                        b.append(value.charAt(j));
                        j++;
                    }
                    sheet = b.toString();
                    k = j + 1;
                } else {
                    int j = k;
                    while (j < len && value.charAt(j) != ' ' && value.charAt(j) != ':') {
                        j++;
                    }
                    int dot = value.lastIndexOf('.', j - 1);
                    if (dot > k) {
                        sheet = value.substring(k, dot);
                    }
                }
                // the cell part after the sheet
                while (k < len && value.charAt(k) != ' ' && value.charAt(k) != ':') {
                    k++;
                }
                if (sheet == null || !sheets.contains(sheet)) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    private static String odsTables(String src, String out, Set<String> unedited, String common) {
        String whole = odsBody(src, out, unedited, common);
        if (whole != null) {
            return whole;
        }
        StringBuilder r = new StringBuilder(out.length() + 4096);
        StringBuilder styles = new StringBuilder();
        Set<String> copied = new HashSet<String>();
        int from = 0;
        for (int i = nextTable(out, 0); i >= 0; i = nextTable(out, i + 1)) {
            int gt = tagEnd(out, i);
            int end = tableEnd(out, i);
            if (gt < 0 || end < 0) {
                break;
            }
            String name = attrValue(out.substring(i, gt + 1), "table:name");
            if (name == null || !unedited.contains(name)) {
                i = end - 1;
                continue;
            }
            int s = -1;
            for (int k = nextTable(src, 0); k >= 0; k = nextTable(src, k + 1)) {
                int kg = tagEnd(src, k);
                if (kg < 0) {
                    break;
                }
                if (name.equals(attrValue(src.substring(k, kg + 1), "table:name"))) {
                    s = k;
                    break;
                }
                int ke = tableEnd(src, k);
                if (ke < 0) {
                    break;
                }
                k = ke - 1;
            }
            int se = s < 0 ? -1 : tableEnd(src, s);
            // a validation is named by the spreadsheet, beside the tables, and the writer
            // numbers its own: such a table keeps the model's copy unless every sheet goes back
            if (se < 0 || src.substring(s, se).indexOf("table:content-validation-name=") >= 0) {
                i = end - 1;
                continue;
            }
            StringBuilder own = new StringBuilder();
            Set<String> mine = new HashSet<String>(copied);
            String table = renameStyles(src, src.substring(s, se), own, mine);
            if (!commonResolves(own, common) || !commonResolves(table, common)) {
                i = end - 1;
                continue;
            }
            copied.addAll(mine);
            styles.append(own);
            r.append(out, from, i).append(table);
            from = end;
            i = end - 1;
        }
        if (from == 0) {
            return out;
        }
        r.append(out, from, out.length());
        String result = r.toString();
        int close = result.indexOf("</office:automatic-styles>");
        if (close < 0) {
            return out;
        }
        return result.substring(0, close) + styles + result.substring(close);
    }

    /// `out` with its whole `office:spreadsheet` replaced by the source one, styles renamed as
    /// [#odsSheets(String, String, Set)] does, when every sheet of both is unedited and they
    /// have the same names in the same order: the named ranges, database ranges, pivot tables,
    /// validations and calculation settings beside the tables then still describe them. Null
    /// otherwise.
    private static String odsBody(String src, String out, Set<String> unedited, String common) {
        List<String> a = tableNames(src, false);
        List<String> w = tableNames(out, false);
        if (!a.equals(w)) {
            a = tableNames(src, true);
        }
        if (a.isEmpty() || !a.equals(w) || !unedited.containsAll(a)) {
            return null;
        }
        String open = "<office:spreadsheet";
        String close = "</office:spreadsheet>";
        int s = src.indexOf(open);
        int se = src.indexOf(close);
        int o = out.indexOf(open);
        int oe = out.indexOf(close);
        int ac = out.indexOf("</office:automatic-styles>");
        if (s < 0 || se < 0 || o < 0 || oe < 0 || ac < 0 || ac > o) {
            return null;
        }
        String source = src.substring(s, se + close.length());
        // the names are the workbook's, editable with every sheet untouched: the source's
        // stay only while the writer wrote the same set of them
        String nOpen = "<table:named-expressions";
        String nClose = "</table:named-expressions>";
        // a sheet's own names sit inside its table and are the model's to say: the writer's
        // take the place of the source's, so a name the application changed is never stale
        source = withLocalNames(source, localNameBlocks(out.substring(o, oe)));
        if (source == null) {
            return null;
        }
        // the workbook's follow the last table
        int ns = source.indexOf(nOpen, afterTables(source, 0));
        int nse = ns < 0 ? -1 : source.indexOf(nClose, ns);
        int ws = out.indexOf(nOpen, afterTables(out, o));
        int wse = ws < 0 ? -1 : out.indexOf(nClose, ws);
        String srcNames = ns < 0 || nse < 0 ? "" : source.substring(ns, nse + nClose.length());
        String outNames = ws < 0 || wse < 0 || wse > oe ? "" : out.substring(ws, wse + nClose.length());
        // and with the same definitions: a name redefined to cells of the same value leaves
        // every sheet unedited, and the source's definition would then be stale
        if (!nameSet(srcNames).equals(nameSet(outNames)) || !nameDefs(srcNames).equals(nameDefs(outNames))) {
            if (ns >= 0 && nse >= 0) {
                source = source.substring(0, ns) + outNames + source.substring(nse + nClose.length());
            } else {
                int last = source.lastIndexOf("</table:table>");
                if (last < 0) {
                    return null;
                }
                last += "</table:table>".length();
                source = source.substring(0, last) + outNames + source.substring(last);
            }
        }
        StringBuilder styles = new StringBuilder();
        Set<String> copied = new HashSet<String>();
        String body = renameStyles(src, source, styles, copied);
        // and the automatic styles nothing names: the body is the source's, so its catalogue is
        int as = src.indexOf("<office:automatic-styles");
        int ae = src.indexOf("</office:automatic-styles>");
        String mark = " style:name=\"";
        for (int i = as < 0 ? -1 : src.indexOf(mark, as); i >= 0 && i < ae; i = src.indexOf(mark, i + 1)) {
            int q = src.indexOf('"', i + mark.length());
            if (q < 0) {
                break;
            }
            String name = src.substring(i + mark.length(), q);
            if (!copied.contains(name)) {
                renameStyles(src, "<x style-name=\"" + name + "\"/>", styles, copied);
            }
        }
        if (!commonResolves(styles, common) || !commonResolves(body, common)) {
            return null;
        }
        return out.substring(0, ac) + styles + out.substring(ac, o) + body
                + out.substring(oe + close.length());
    }

    /// Style references a carried table or its automatic styles make to the styles part.
    private static final String[] COMMON_REFS = {"style:parent-style-name=\"", "style:data-style-name=\"",
        "style:master-page-name=\"", "style:list-style-name=\"", "style:percentage-data-style-name=\"",
        "table:default-cell-style-name=\""};

    /// Whether every reference in `xml` to a style not carried with it (no `cn1s` prefix) is
    /// one `common` defines; true when `common` is null.
    private static boolean commonResolves(CharSequence xml, String common) {
        if (common == null) {
            return true;
        }
        String x = xml.toString();
        for (String mark : COMMON_REFS) {
            for (int k = x.indexOf(mark); k >= 0; k = x.indexOf(mark, k + 1)) {
                int v = k + mark.length();
                int q = x.indexOf('"', v);
                if (q < 0) {
                    return false;
                }
                String name = x.substring(v, q);
                if (name.length() > 0 && !name.startsWith("cn1s") && common.indexOf(" style:name=\"" + name + "\"") < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /// Each named range and expression of `xml` as its name and definition.
    private static Set<String> nameDefs(String xml) {
        Set<String> defs = new HashSet<String>();
        String[] opens = {"<table:named-range ", "<table:named-expression "};
        for (String open : opens) {
            for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
                int gt = tagEnd(xml, i);
                if (gt < 0) {
                    break;
                }
                String tag = xml.substring(i, gt + 1);
                defs.add(attrValue(tag, "table:name") + '\n' + attrValue(tag, "table:cell-range-address") + '\n'
                        + attrValue(tag, "table:expression") + '\n' + attrValue(tag, "table:base-cell-address"));
            }
        }
        return defs;
    }

    /// Where the top-level tables of `xml` end, at or after `from`: the workbook's
    /// names follow them.
    private static int afterTables(String xml, int from) {
        int last = xml.lastIndexOf("</table:table>");
        return last < from ? from : last + "</table:table>".length();
    }

    /// The `table:named-expressions` block each top-level table of `xml` holds inside
    /// itself, by table name.
    private static Map<String, String> localNameBlocks(String xml) {
        Map<String, String> out = new HashMap<String, String>();
        String nOpen = "<table:named-expressions";
        String nClose = "</table:named-expressions>";
        for (int i = nextTable(xml, 0); i >= 0; i = nextTable(xml, i + 1)) {
            int gt = tagEnd(xml, i);
            int end = tableEnd(xml, i);
            if (gt < 0 || end < 0) {
                break;
            }
            int n = xml.indexOf(nOpen, gt);
            int ne = n < 0 ? -1 : xml.indexOf(nClose, n);
            int nt = nextTable(xml, gt);
            if (n >= 0 && ne >= 0 && ne < end && (nt < 0 || nt > ne)) {
                out.put(attrValue(xml.substring(i, gt + 1), "table:name"), xml.substring(n, ne + nClose.length()));
            }
            i = end - 1;
        }
        return out;
    }

    /// `xml` with each top-level table's own names replaced by `blocks` (none where a table
    /// has no entry), or null when a table cannot be found the end of.
    private static String withLocalNames(String xml, Map<String, String> blocks) {
        String nOpen = "<table:named-expressions";
        String nClose = "</table:named-expressions>";
        String tClose = "</table:table>";
        StringBuilder b = new StringBuilder();
        int pos = 0;
        for (int i = nextTable(xml, 0); i >= 0; i = nextTable(xml, i + 1)) {
            int gt = tagEnd(xml, i);
            int end = tableEnd(xml, i);
            if (gt < 0 || end < 0) {
                return null;
            }
            String block = blocks.get(attrValue(xml.substring(i, gt + 1), "table:name"));
            String table = xml.substring(i, end);
            int close = table.lastIndexOf(tClose);
            int n = table.indexOf(nOpen);
            int ne = n < 0 ? -1 : table.indexOf(nClose, n);
            int inner = nextTable(table, 1);
            if (n >= 0 && ne >= 0 && (inner < 0 || inner > ne)) {
                table = table.substring(0, n) + (block == null ? "" : block) + table.substring(ne + nClose.length());
            } else if (block != null && close >= 0) {
                table = table.substring(0, close) + block + table.substring(close);
            }
            b.append(xml, pos, i).append(table);
            pos = end;
            i = end - 1;
        }
        return b.append(xml.substring(pos)).toString();
    }

    /// The `table:name` values in `xml`.
    private static Set<String> nameSet(String xml) {
        Set<String> names = new HashSet<String>();
        String mark = " table:name=\"";
        for (int i = xml.indexOf(mark); i >= 0; i = xml.indexOf(mark, i + 1)) {
            int q = xml.indexOf('"', i + mark.length());
            if (q < 0) {
                break;
            }
            names.add(xml.substring(i + mark.length(), q));
        }
        return names;
    }

    /// The names of the top-level tables of `xml`, in order, without the cached copies of
    /// external links' sheets when `skipLinked` is set.
    private static List<String> tableNames(String xml, boolean skipLinked) {
        List<String> names = new ArrayList<String>();
        for (int i = nextTable(xml, 0); i >= 0; i = nextTable(xml, i + 1)) {
            int gt = tagEnd(xml, i);
            int end = tableEnd(xml, i);
            if (gt < 0 || end < 0) {
                break;
            }
            // the cached copy of an external link's sheet is no sheet of the model's
            int link = xml.indexOf("<table:table-source", gt);
            if (!skipLinked || link < 0 || link > end) {
                names.add(attrValue(xml.substring(i, gt + 1), "table:name"));
            }
            i = end - 1;
        }
        return names;
    }

    /// The start of the next `table:table` element of `xml` at or after `from`, or -1.
    private static int nextTable(String xml, int from) {
        String open = "<table:table";
        for (int i = xml.indexOf(open, from); i >= 0; i = xml.indexOf(open, i + 1)) {
            int c = i + open.length();
            if (c < xml.length() && (xml.charAt(c) == ' ' || xml.charAt(c) == '>')) {
                return i;
            }
        }
        return -1;
    }

    /// The index just past the close of the `table:table` opening at `at`, or -1.
    private static int tableEnd(String xml, int at) {
        int gt = tagEnd(xml, at);
        if (gt < 0) {
            return -1;
        }
        if (xml.charAt(gt - 1) == '/') {
            return gt + 1;
        }
        String close = "</table:table>";
        int depth = 1;
        int i = gt + 1;
        while (depth > 0) {
            int c = xml.indexOf(close, i);
            if (c < 0) {
                return -1;
            }
            int o = nextTable(xml, i);
            if (o >= 0 && o < c) {
                int og = tagEnd(xml, o);
                if (og < 0) {
                    return -1;
                }
                if (xml.charAt(og - 1) != '/') {
                    depth++;
                }
                i = og + 1;
            } else {
                depth--;
                i = c + close.length();
            }
        }
        return i;
    }

    /// `fragment` with every `...style-name` attribute that names an automatic style of `src`
    /// prefixed `cn1s`, each such style (renamed the same way, recursively) appended to
    /// `styles` once.
    private static String renameStyles(String src, String fragment, StringBuilder styles,
            Set<String> copied) {
        String mark = "style-name=\"";
        StringBuilder b = new StringBuilder(fragment.length() + 256);
        int from = 0;
        for (int k = fragment.indexOf(mark); k >= 0; k = fragment.indexOf(mark, k + 1)) {
            int v = k + mark.length();
            int q = fragment.indexOf('"', v);
            int lt = fragment.lastIndexOf('<', k);
            if (q < 0) {
                break;
            }
            if (lt < 0 || fragment.lastIndexOf('>', k) > lt) {
                continue;
            }
            String style = fragment.substring(v, q);
            String def = automaticElement(src, style);
            if (def == null) {
                continue;
            }
            if (copied.add(style)) {
                String own = "style:name=\"" + style + "\"";
                int at = def.indexOf(own);
                String renamed = def.substring(0, at) + "style:name=\"cn1s" + style + "\""
                        + def.substring(at + own.length());
                styles.append(renameStyles(src, renamed, styles, copied));
            }
            b.append(fragment, from, v).append("cn1s");
            from = v;
        }
        return b.append(fragment, from, fragment.length()).toString();
    }

    /// The element of the automatic styles of `xml` whose `style:name` is `name`, whole, or
    /// null: a style, a list style or a data style.
    private static String automaticElement(String xml, String name) {
        int a = xml.indexOf("<office:automatic-styles");
        int e = xml.indexOf("</office:automatic-styles>");
        if (a < 0 || e < 0) {
            return null;
        }
        String mark = " style:name=\"" + name + "\"";
        int lt = -1;
        for (int at = xml.indexOf(mark, a); lt < 0 && at >= 0 && at < e; at = xml.indexOf(mark, at + 1)) {
            int c = xml.lastIndexOf('<', at);
            if (c >= a && xml.lastIndexOf('>', at) < c) {
                lt = c;
            }
        }
        if (lt < 0) {
            return null;
        }
        int sp = lt + 1;
        while (sp < e && xml.charAt(sp) > ' ') {
            sp++;
        }
        String qname = xml.substring(lt + 1, sp);
        int gt = tagEnd(xml, lt);
        if (gt < 0 || gt > e) {
            return null;
        }
        if (xml.charAt(gt - 1) == '/') {
            return xml.substring(lt, gt + 1);
        }
        int end = xml.indexOf("</" + qname + ">", gt);
        return end < 0 || end > e ? null : xml.substring(lt, end + qname.length() + 3);
    }

    /// The text of `xml` between `from` and `to` with every tag left out, trimmed.
    private static String plainText(String xml, int from, int to) {
        StringBuilder b = new StringBuilder();
        boolean inTag = false;
        for (int i = from; i < to; i++) {
            char c = xml.charAt(i);
            if (c == '<') {
                inTag = true;
            } else if (c == '>') {
                inTag = false;
            } else if (!inTag && c > ' ') {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// The `style:style` named `name` in the automatic styles of `xml`, whole, or null.
    private static String automaticStyle(String xml, String name) {
        int a = xml.indexOf("<office:automatic-styles");
        int e = xml.indexOf("</office:automatic-styles>");
        if (a < 0 || e < 0) {
            return null;
        }
        String mark = "<style:style style:name=\"" + name + "\"";
        int at = xml.indexOf(mark, a);
        if (at < 0 || at > e) {
            return null;
        }
        int gt = tagEnd(xml, at);
        if (gt < 0) {
            return null;
        }
        if (xml.charAt(gt - 1) == '/') {
            return xml.substring(at, gt + 1);
        }
        int end = xml.indexOf("</style:style>", gt);
        return end < 0 || end > e ? null : xml.substring(at, end + "</style:style>".length());
    }

    private static boolean directoryOf(String path, Map<String, byte[]> carried) {
        if (!path.endsWith("/") || path.length() < 2) {
            return false;
        }
        for (String c : carried.keySet()) {
            if (c.startsWith(path)) {
                return true;
            }
        }
        return false;
    }

    /// True when a part missing from the output under its own name was written under
    /// another one, byte for byte: a glTF model's `Models/Fallbacks` poster comes back as a
    /// `Pictures/` part the frame then names, which is the same picture, not a lost object.
    /// Only a match under `Pictures/` counts: two objects often share an identical
    /// `styles.xml`, and one dropped must still be reported though its twin was kept.
    private static boolean carriedUnderAnotherName(byte[] part, Map<String, byte[]> out) {
        if (part == null || part.length == 0) {
            return false;
        }
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            byte[] o = e.getValue();
            if (e.getKey().startsWith("Pictures/") && o != null && o.length == part.length
                    && sameBytes(o, part)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameBytes(byte[] a, byte[] b) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    private static void odfLosses(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> labels) {
        Set<String> objects = new HashSet<String>();
        for (Map.Entry<String, byte[]> part : src.entrySet()) {
            String name = part.getKey();
            if (name.startsWith("META-INF/") && name.indexOf("signatures") >= 0) {
                labels.add("the digital signature");
            } else if (odfKeeps(name) && !out.containsKey(name)
                    && !carriedUnderAnotherName(part.getValue(), out)
                    && !unreferencedObject(name, src)) {
                int slash = name.indexOf('/');
                objects.add(slash > 0 ? name.substring(0, slash) : name);
            }
        }
        if (!objects.isEmpty()) {
            labels.add(objects.size() == 1 ? "an embedded object" : "embedded objects");
        }
        Map<String, Set<String>> se = new HashMap<String, Set<String>>();
        Map<String, Set<String>> oe = new HashMap<String, Set<String>>();
        String[] names = {"content.xml", "styles.xml"};
        for (String p : names) {
            if (src.containsKey(p) && out.containsKey(p)) {
                elements("content.xml".equals(p) ? withoutUnanchoredChanges(src.get(p))
                        : src.get(p), se, p, true);
                elements(out.get(p), oe, p, false);
            }
        }
        for (Set<String> s : se.values()) {
            for (Iterator<String> it = s.iterator(); it.hasNext();) {
                if (foreignToOdf(it.next())) {
                    // ODF 1.2 part 1, 3.17: a consumer ignores a foreign element and reads
                    // only its text, which the reader does; the markup itself means nothing
                    it.remove();
                }
            }
        }
        elementLosses(se, oe, labels);
    }

    /// `data`, a `content.xml`, without the `text:changed-region` elements no mark in the
    /// text outside the change log names, for the loss check only. Such a region marks no
    /// place in the document (tdf152710's deletion names itself only from inside its own
    /// deleted paragraph), so LibreOffice shows nothing for it and a save that leaves it
    /// out loses nothing a reader could see or accept. A region named anywhere in the text
    /// is kept and checked as before.
    static byte[] withoutUnanchoredChanges(byte[] data) {
        String s = str(data);
        int log = s.indexOf("<text:tracked-changes");
        if (log < 0) {
            return data;
        }
        int logEnd = s.indexOf("</text:tracked-changes>", log);
        if (logEnd < 0) {
            return data;
        }
        logEnd += "</text:tracked-changes>".length();
        String text = s.substring(0, log) + s.substring(logEnd);
        StringBuilder b = new StringBuilder();
        int copied = 0;
        String open = "<text:changed-region";
        String close = "</text:changed-region>";
        for (int at = s.indexOf(open, log); at >= 0 && at < logEnd; at = s.indexOf(open, at + 1)) {
            int gt = s.indexOf('>', at);
            int end = s.indexOf(close, at);
            int idAt = s.indexOf(" text:id=\"", at);
            if (gt < 0 || end < 0 || idAt < 0 || idAt > gt) {
                continue;
            }
            int q = s.indexOf('"', idAt + 10);
            String id = s.substring(idAt + 10, Math.max(idAt + 10, q));
            if (id.length() == 0 || text.indexOf("change-id=\"" + id + "\"") >= 0) {
                continue;
            }
            end += close.length();
            b.append(s, copied, at);
            copied = end;
            at = end - 1;
        }
        if (copied == 0) {
            return data;
        }
        b.append(s.substring(copied));
        return utf8(b.toString());
    }

    /// Whether the qualified `{uri}local` name is in no namespace an office application
    /// defines: not ODF's, OpenOffice's, LibreOffice's, nor a W3C or Dublin Core one ODF uses.
    private static boolean foreignToOdf(String q) {
        String uri = q.substring(1, q.indexOf('}'));
        return uri.indexOf("opendocument") < 0 && uri.indexOf("openoffice") < 0
                && uri.indexOf("documentfoundation") < 0 && uri.indexOf("w3.org") < 0
                && uri.indexOf("purl.org") < 0 && uri.indexOf("openformula") < 0
                && uri.indexOf("oasis") < 0;
    }

    // ------------------------------------------------------------------ elements

    private static void elementLosses(Map<String, Set<String>> src, Map<String, Set<String>> out,
            Set<String> labels) {
        Set<String> names = new LinkedHashSet<String>();
        for (Map.Entry<String, Set<String>> e : src.entrySet()) {
            Set<String> have = out.get(e.getKey());
            for (String q : e.getValue()) {
                if (have == null || !have.contains(q)) {
                    names.add(q);
                }
            }
        }
        Set<String> other = new TreeSet<String>();
        for (String q : names) {
            String local = q.substring(q.indexOf('}') + 1);
            boolean named = false;
            for (String[] w : WATCH) {
                if (w[0].equals(local)) {
                    labels.add(w[1]);
                    named = true;
                }
            }
            if (!named && !equivalent(q)) {
                other.add(local);
            }
        }
        if (!other.isEmpty()) {
            StringBuilder b = new StringBuilder("unsupported markup (");
            int k = 0;
            for (String local : other) {
                if (k == MAX_NAMED) {
                    b.append(", ...");
                    break;
                }
                b.append(k == 0 ? "" : ", ").append(local);
                k++;
            }
            labels.add(b.append(')').toString());
        }
    }

    /// Whether a source element the written file lacks is only spelled differently there, so
    /// its absence loses nothing. See [#EQUIVALENT].
    private static boolean equivalent(String q) {
        int close = q.indexOf('}');
        String uri = q.substring(1, close);
        String local = q.substring(close + 1);
        for (String[] e : EQUIVALENT) {
            if ((e[0].length() == 0 || e[0].equals(uri)) && ("*".equals(e[1]) || e[1].equals(local))) {
                return true;
            }
        }
        return false;
    }

    /// A worksheet without the inline strings (`<is><t>text</t></is>`, cell type `inlineStr`)
    /// whose text the written file keeps as a shared string, for the loss check only. A writer
    /// that stores every string in the shared string table writes the same text a different
    /// way: the source's `is` and `t` are then missing from the sheet, though not one character
    /// is lost. An inline string with runs (`r`), or whose text the shared strings lack, is
    /// kept and checked as before.
    /// A worksheet without its bare cells, for the loss check only: a self-closed `c` with
    /// nothing but its reference holds no value, style or type, so a writer that leaves it
    /// out loses nothing, and the row it stood in is then judged as the empty row it is.
    /// `data`, the chart part `name`, without its `c:externalData` when the workbook that
    /// element names is not in the package: the link leads nowhere, so Word and LibreOffice
    /// can neither open nor edit the chart's data through it, and a save that leaves the
    /// element out loses nothing the source could still do.
    private static byte[] withoutDanglingExternalData(Map<String, byte[]> src, String name,
            byte[] data) {
        String s = str(data);
        int at = s.indexOf("<c:externalData");
        if (at < 0) {
            return data;
        }
        int gt = s.indexOf('>', at);
        if (gt < 0) {
            return data;
        }
        int rid = s.indexOf("r:id=\"", at);
        if (rid < 0 || rid > gt) {
            return data;
        }
        String id = s.substring(rid + 6, Math.max(rid + 6, s.indexOf('"', rid + 6)));
        for (Map<String, String> r : tags(src.get(relsOf(name)), "Relationship")) {
            if (id.equals(r.get("Id"))) {
                String target = r.get("Target");
                if (target == null || "External".equals(r.get("TargetMode"))
                        || src.containsKey(ZipParts.resolve(name, target))) {
                    return data;
                }
            }
        }
        int end = s.charAt(gt - 1) == '/' ? gt + 1 : s.indexOf("</c:externalData>", gt);
        if (end < 0) {
            return data;
        }
        if (s.charAt(gt - 1) != '/') {
            end += "</c:externalData>".length();
        }
        return utf8(s.substring(0, at) + s.substring(end));
    }

    private static byte[] withoutBareCells(byte[] data) {
        String s = str(data);
        StringBuilder b = null;
        int copied = 0;
        for (int at = s.indexOf("<c r=\""); at >= 0; at = s.indexOf("<c r=\"", at + 1)) {
            int q = s.indexOf('"', at + 6);
            if (q > 0 && q + 2 < s.length() && s.charAt(q + 1) == '/' && s.charAt(q + 2) == '>') {
                if (b == null) {
                    b = new StringBuilder(s.length());
                }
                b.append(s, copied, at);
                copied = q + 3;
            }
        }
        if (b == null) {
            return data;
        }
        b.append(s, copied, s.length());
        return utf8(b.toString());
    }

    /// `xml` with every element that holds nothing written self-closed, `<b val="0"></b>`
    /// as `<b val="0"/>`, as a writer that keeps the markup through a parser writes it.
    private static String selfClosed(String xml) {
        StringBuilder b = new StringBuilder(xml.length());
        int from = 0;
        for (int at = xml.indexOf("></"); at >= 0; at = xml.indexOf("></", at + 1)) {
            int lt = xml.lastIndexOf('<', at);
            int end = xml.indexOf('>', at + 3);
            if (lt < from || end < 0 || xml.charAt(lt + 1) == '/') {
                continue;
            }
            int n = lt + 1;
            while (n < at && xml.charAt(n) > ' ') {
                n++;
            }
            if (xml.substring(lt + 1, n).equals(xml.substring(at + 3, end))) {
                b.append(xml, from, at).append("/>");
                from = end + 1;
                at = end;
            }
        }
        return b.append(xml, from, xml.length()).toString();
    }

    private static String lineBreaksAsReferences(String text) {
        StringBuilder b = new StringBuilder(text.length() + 8);
        // as the writer writes it: a raw CR LF is one line feed, an escape's hex upper case
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '_' && com.codename1.impl.xml.XmlOut.isEscape(text, i)) {
                b.append("_x");
                for (int k = i + 2; k < i + 6; k++) {
                    char h = text.charAt(k);
                    b.append(h >= 'a' && h <= 'f' ? (char) (h - 32) : h);
                }
                b.append('_');
                i += 6;
            } else if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                b.append("&#10;");
                i++;
            } else if (c == '&' && text.startsWith("&#x", i) && text.indexOf(';', i) > i + 3) {
                // a character written as a reference, the writer writes as itself
                int semi = text.indexOf(';', i);
                int cp = 0;
                boolean hex = semi - i <= 9;
                for (int k = i + 3; k < semi && hex; k++) {
                    int d = Character.digit(text.charAt(k), 16);
                    hex = d >= 0;
                    cp = cp * 16 + d;
                }
                if (hex && cp >= 0x20 && cp != 0x26 && cp != 0x3c && cp != 0x3e) {
                    if (cp >= 0x10000) {
                        b.append((char) (0xd800 + ((cp - 0x10000) >> 10)));
                        b.append((char) (0xdc00 + ((cp - 0x10000) & 0x3ff)));
                    } else {
                        b.append((char) cp);
                    }
                    i = semi;
                } else {
                    b.append(c);
                }
            } else if (c == '\n') {
                b.append("&#10;");
            } else if (c == '\r') {
                b.append("&#13;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static byte[] withoutSharedInlineStrings(byte[] data, String shared) {
        String s = str(data);
        int decl = s.startsWith("<?xml") ? s.indexOf("?>") : -1;
        if (decl > 0 && s.substring(0, decl).indexOf("ISO-8859-1") >= 0) {
            // a part declared Latin-1 (a generator's, never Excel's) is read as it says
            try {
                s = new String(data, "ISO-8859-1");
            } catch (java.io.UnsupportedEncodingException e) {
                return data;
            }
        }
        String p = s.indexOf("<is>") >= 0 ? "" : s.indexOf("<x:is>") >= 0 ? "x:" : null;
        if (p == null) {
            return data;
        }
        String open = "<" + p + "is>";
        String close = "</" + p + "is>";
        StringBuilder b = new StringBuilder(s.length());
        int copied = 0;
        int at = s.indexOf(open);
        while (at >= 0) {
            int end = s.indexOf(close, at);
            if (end < 0) {
                break;
            }
            String inner = s.substring(at + open.length(), end);
            // a rich one is the same when the table holds its runs as they were
            boolean same = p.length() == 0 && (shared.indexOf("<si>" + inner + "</si>") >= 0
                    || shared.indexOf("<si>" + selfClosed(inner) + "</si>") >= 0);
            if (!same && inner.indexOf("rPr") < 0) {
                // runs that format nothing are one text, as the writer writes it
                String text = plainText(inner, p);
                if (text != null) {
                    // a line break the source wrote raw, the writer writes as a reference
                    same = shared.indexOf(">" + text + "</t>") >= 0
                            || shared.indexOf(">" + lineBreaksAsReferences(text) + "</t>") >= 0;
                }
            }
            if (same) {
                b.append(s, copied, at);
                copied = end + close.length();
            }
            at = s.indexOf(open, end);
        }
        if (copied == 0) {
            return data;
        }
        b.append(s, copied, s.length());
        return utf8(b.toString());
    }

    /// The text of every `t` in an inline string's markup, in order, or null when there is
    /// none or one is self-closed.
    private static String plainText(String inner, String prefix) {
        String open = "<" + prefix + "t";
        String close = "</" + prefix + "t>";
        StringBuilder b = new StringBuilder();
        boolean any = false;
        for (int at = inner.indexOf(open); at >= 0; at = inner.indexOf(open, at + 1)) {
            int n = at + open.length();
            if (n >= inner.length() || (inner.charAt(n) != '>' && inner.charAt(n) != ' ')) {
                continue;
            }
            int gt = inner.indexOf('>', n);
            if (gt < 0 || inner.charAt(gt - 1) == '/') {
                return null;
            }
            int end = inner.indexOf(close, gt);
            if (end < 0) {
                return null;
            }
            if (inner.startsWith("<![CDATA[", gt + 1) && inner.startsWith("]]>", end - 3)) {
                // character data, which the writer escapes instead
                for (int k = gt + 10; k < end - 3; k++) {
                    char c = inner.charAt(k);
                    if (c == '&') {
                        b.append("&amp;");
                    } else if (c == '<') {
                        b.append("&lt;");
                    } else if (c == '>') {
                        b.append("&gt;");
                    } else {
                        b.append(c);
                    }
                }
            } else {
                b.append(inner, gt + 1, end);
            }
            any = true;
            at = end;
        }
        return any ? b.toString() : null;
    }

    /// Adds `{namespace}local` for every element of an XML part to the set kept under `key`.
    /// A source part without its content-free runs, for the loss check only: a run (`w:r`, or
    /// `r` under any prefix) whose only child is its run properties, or that has none, as
    /// LibreOffice writes `<w:r><w:rPr/></w:r>` into an empty paragraph. Such a run draws
    /// nothing: no text, tab, break, field character, drawing or reference, and run properties
    /// apply to a run's own content alone (an empty paragraph's height comes from the paragraph
    /// mark's properties in `w:pPr`, which are not a run). Dropping it on save loses nothing a
    /// reader can see or a program can read, so naming its `r` and `rPr` would report a loss
    /// that is not one. The same holds for a run whose only content is a text element holding no
    /// text (`<w:r><w:t></w:t></w:r>`). A run with any other child is left in place and checked as before.
    private static byte[] withoutEmptyRuns(byte[] data) {
        String s = str(data);
        StringBuilder b = null;
        int copied = 0;
        int i = 0;
        while (true) {
            int lt = s.indexOf('<', i);
            if (lt < 0) {
                break;
            }
            i = lt + 1;
            int end = emptyRunEnd(s, lt);
            if (end > 0) {
                if (b == null) {
                    b = new StringBuilder(s.length());
                }
                b.append(s, copied, lt);
                copied = end;
                i = end;
            }
        }
        if (b == null) {
            return data;
        }
        b.append(s, copied, s.length());
        return utf8(b.toString());
    }

    /// A WordprocessingML part without the marks that mark nothing, for the loss check only:
    /// a `w:bookmarkEnd` whose id no `w:bookmarkStart` of the part opens (an end with no
    /// start bounds no range, and Word drops it on save), and a `w:vMerge w:val="restart"`
    /// when no cell of the part continues a merge (a restart that nothing below joins merges
    /// no cells, so the cell draws as it would without it). Naming either would report a
    /// loss nothing a reader sees or a program reads stands behind.
    private static byte[] withoutInertMarks(byte[] data) {
        String s = str(data);
        boolean ends = s.indexOf(":bookmarkEnd ") >= 0;
        boolean restart = s.indexOf(":vMerge w:val=\"restart\"") >= 0 && !continuesMerge(s);
        if (!ends && !restart) {
            return data;
        }
        StringBuilder b = new StringBuilder(s.length());
        int copied = 0;
        int i = s.indexOf('<');
        while (i >= 0) {
            int gt = tagEnd(s, i);
            if (gt < 0) {
                break;
            }
            boolean drop = false;
            if (gt > 0 && s.charAt(gt - 1) == '/') {
                String tag = s.substring(i, gt + 1);
                if (ends && tag.startsWith("<w:bookmarkEnd ")) {
                    String id = attrValue(tag, "w:id");
                    drop = id != null && !opensBookmark(s, id);
                } else if (restart && tag.startsWith("<w:vMerge ")) {
                    drop = "restart".equals(attrValue(tag, "w:val"));
                }
            }
            if (drop) {
                b.append(s, copied, i);
                copied = gt + 1;
            }
            i = s.indexOf('<', gt);
        }
        if (copied == 0) {
            return data;
        }
        b.append(s, copied, s.length());
        return utf8(b.toString());
    }

    /// Whether some `w:vMerge` of `s` continues a merge: bare, or with `w:val="continue"`.
    private static boolean continuesMerge(String s) {
        int at = s.indexOf("<w:vMerge");
        while (at >= 0) {
            int gt = tagEnd(s, at);
            if (gt < 0) {
                return true;
            }
            String v = attrValue(s.substring(at, gt + 1), "w:val");
            if (v == null || "continue".equals(v)) {
                return true;
            }
            at = s.indexOf("<w:vMerge", gt);
        }
        return false;
    }

    /// Whether any `w:bookmarkStart` of `s` carries the id `id`, whatever its attribute order.
    private static boolean opensBookmark(String s, String id) {
        int at = s.indexOf("<w:bookmarkStart ");
        while (at >= 0) {
            int gt = tagEnd(s, at);
            if (gt < 0) {
                return true;
            }
            if (id.equals(attrValue(s.substring(at, gt + 1), "w:id"))) {
                return true;
            }
            at = s.indexOf("<w:bookmarkStart ", gt);
        }
        return false;
    }

    /// The offset just past a content-free run starting at `lt`, or -1 when none starts there.
    private static int emptyRunEnd(String s, int lt) {
        int nameEnd = lt + 1;
        while (nameEnd < s.length() && s.charAt(nameEnd) != '>' && s.charAt(nameEnd) != '/'
                && s.charAt(nameEnd) > ' ') {
            nameEnd++;
        }
        String name = s.substring(lt + 1, nameEnd);
        int colon = name.indexOf(':');
        if (!"r".equals(name.substring(colon + 1))) {
            return -1;
        }
        int gt = tagEnd(s, lt);
        if (gt < 0) {
            return -1;
        }
        if (s.charAt(gt - 1) == '/') {
            return gt + 1;
        }
        String prefix = colon < 0 ? "" : name.substring(0, colon + 1);
        int at = skipSpace(s, gt + 1);
        String props = "<" + prefix + "rPr";
        if (s.startsWith(props, at) && at + props.length() < s.length()) {
            char c = s.charAt(at + props.length());
            if (c != '>' && c != '/' && c > ' ') {
                return -1;
            }
            int pgt = tagEnd(s, at);
            if (pgt < 0) {
                return -1;
            }
            if (s.charAt(pgt - 1) == '/') {
                at = pgt + 1;
            } else {
                String close = "</" + prefix + "rPr>";
                int pc = s.indexOf(close, pgt);
                if (pc < 0) {
                    return -1;
                }
                at = pc + close.length();
            }
            at = skipSpace(s, at);
        }
        // a text element with no text, `<w:t></w:t>` or `<w:t/>`, draws nothing either
        String text = "<" + prefix + "t";
        if (s.startsWith(text, at) && at + text.length() < s.length()) {
            char c = s.charAt(at + text.length());
            int tgt = c == '>' || c == '/' || c <= ' ' ? tagEnd(s, at) : -1;
            if (tgt > 0 && s.charAt(tgt - 1) == '/') {
                at = skipSpace(s, tgt + 1);
            } else if (tgt > 0 && s.startsWith("</" + prefix + "t>", tgt + 1)) {
                at = skipSpace(s, tgt + 1 + prefix.length() + 4);
            }
        }
        String closeRun = "</" + prefix + "r>";
        return s.startsWith(closeRun, at) ? at + closeRun.length() : -1;
    }

    private static int skipSpace(String s, int at) {
        while (at < s.length() && s.charAt(at) <= ' ') {
            at++;
        }
        return at;
    }

    /// Whether `name` is a bookmark LibreOffice wrote for a comment range rather than for the
    /// person: a `text:bookmark`, `-start` or `-end` named `__Annotation__...`. LibreOffice
    /// writes a comment range that way only where `office:annotation-end` cannot go (inside
    /// deleted text in the change log, tdf115815) and reads such a name back as the comment's
    /// range, never as a bookmark, so the reader keeps the comment and nothing a person
    /// could see or navigate to is lost when the marker is not written back.
    static boolean annotationBookmark(String name, Map<String, String> attrs) {
        if (!"text:bookmark".equals(name) && !"text:bookmark-start".equals(name)
                && !"text:bookmark-end".equals(name)) {
            return false;
        }
        String n = attrs.get("text:name");
        return n != null && n.startsWith("__Annotation__");
    }

    private static void elements(byte[] data, Map<String, Set<String>> into, String key) {
        elements(data, into, key, false);
    }

    /// Collects the qualified element names of `data` into `into` under `key`. With
    /// `unreferencedSkipped`, an automatic `style:style` whose name nothing else in the file
    /// mentions is left out with everything inside it: an automatic style is private to its
    /// file, so one no element of the source refers to formats nothing, and an application
    /// that does not write it back loses nothing (LibreOffice leaves unused automatic graphic
    /// styles behind after a frame is deleted). A name mentioned anywhere else, in any
    /// attribute, counts as used, so the skip never hides a style that might be in use.
    private static void elements(byte[] data, Map<String, Set<String>> into, String key,
            boolean unreferencedSkipped) {
        int autoStart = -1;
        int autoEnd = -1;
        int skipDepth = -1;
        Set<String> set = into.get(key);
        if (set == null) {
            set = new HashSet<String>();
            into.put(key, set);
        }
        String s = str(data);
        if (unreferencedSkipped) {
            autoStart = s.indexOf("<office:automatic-styles");
            autoEnd = s.indexOf("</office:automatic-styles>");
        }
        Map<String, int[]> tokens = autoStart >= 0 ? attributeTokens(s) : null;
        List<Map<String, String>> scopes = new ArrayList<Map<String, String>>();
        // inside a cell style that inherits no indent, see [#plainCellParagraph]
        boolean plainCell = false;
        int i = 0;
        int n = s.length();
        while (true) {
            int lt = s.indexOf('<', i);
            if (lt < 0 || lt + 1 >= n) {
                return;
            }
            char c = s.charAt(lt + 1);
            if (c == '?' || c == '!') {
                int end;
                if (s.startsWith("<!--", lt)) {
                    end = s.indexOf("-->", lt);
                } else if (s.startsWith("<![CDATA[", lt)) {
                    end = s.indexOf("]]>", lt);
                } else {
                    end = s.indexOf('>', lt);
                }
                if (end < 0) {
                    return;
                }
                i = end + 1;
                continue;
            }
            int gt = tagEnd(s, lt);
            if (gt < 0) {
                return;
            }
            i = gt + 1;
            if (c == '/') {
                if (s.startsWith("</style:style>", lt) || s.startsWith("</style:default-style>", lt)) {
                    plainCell = false;
                }
                if (!scopes.isEmpty()) {
                    scopes.remove(scopes.size() - 1);
                }
                if (scopes.size() <= skipDepth) {
                    skipDepth = -1;
                }
                continue;
            }
            Map<String, String> attrs = new HashMap<String, String>();
            String name = parseTag(s, lt + 1, gt, attrs);
            if (skipDepth < 0 && lt > autoStart && autoStart >= 0 && lt < autoEnd
                    && "style:style".equals(name) && attrs.get("style:name") != null
                    && tokens != null && unmentioned(tokens, attrs.get("style:name"))) {
                if (s.charAt(gt - 1) != '/') {
                    skipDepth = scopes.size();
                    scopes.add(new HashMap<String, String>());
                }
                continue;
            }
            if (skipDepth < 0 && unreferencedSkipped && annotationBookmark(name, attrs)
                    && s.charAt(gt - 1) == '/') {
                continue;
            }
            if (skipDepth < 0 && negativeExtent(name, attrs)) {
                // a shape of negative size (fdo84043's master decoration, 16 km wide and
                // -3700 km tall) is invalid ODF that draws nothing, so with everything inside
                // it, it is no content a writer must keep
                if (s.charAt(gt - 1) != '/') {
                    skipDepth = scopes.size();
                    scopes.add(new HashMap<String, String>());
                }
                continue;
            }
            if (skipDepth >= 0) {
                if (s.charAt(gt - 1) != '/') {
                    scopes.add(new HashMap<String, String>());
                }
                continue;
            }
            Map<String, String> ns = new HashMap<String, String>();
            for (Map.Entry<String, String> a : attrs.entrySet()) {
                if ("xmlns".equals(a.getKey())) {
                    ns.put("", a.getValue());
                } else if (a.getKey().startsWith("xmlns:")) {
                    ns.put(a.getKey().substring(6), a.getValue());
                }
            }
            int colon = name.indexOf(':');
            String prefix = colon < 0 ? "" : name.substring(0, colon);
            String uri = ns.get(prefix);
            for (int k = scopes.size() - 1; uri == null && k >= 0; k--) {
                uri = scopes.get(k).get(prefix);
            }
            boolean closed = s.charAt(gt - 1) == '/';
            if (("style:style".equals(name) || "style:default-style".equals(name)) && !closed) {
                String parent = attrs.get("style:parent-style-name");
                plainCell = "table-cell".equals(attrs.get("style:family"))
                        && (parent == null || "Default".equals(parent)
                        || parent.startsWith("Excel_20_Built-in_20_"));
            }
            if (!(plainCell && plainCellParagraph(name, attrs))
                    && !inert(name, attrs, closed || s.startsWith("</" + name + ">", gt + 1))
                    && !drawingNoOp(name, attrs, closed)
                    && !onlyInertRowHeight(name, s, gt)
                    && !legacyNumberingChange(name)
                    && !fieldCodePosition(name, s, gt)
                    && !emptyLineParagraph(s, name, attrs, closed, gt)
                    && !(emptyProperties(name, attrs)
                    && (closed || s.startsWith("</" + name + ">", gt + 1)))) {
                set.add("{" + (uri == null ? prefix : transitional(uri)) + "}"
                        + name.substring(colon + 1));
            }
            if (s.charAt(gt - 1) != '/') {
                scopes.add(ns);
            }
        }
    }

    /// Whether the tag ending at `gt` is a self-closed, unstyled `text:p` that closes a line or
    /// connector: LibreOffice gives every line an empty paragraph for text nobody typed, and a
    /// writer that leaves it out loses no character and no format (tdf129898's ink strokes).
    private static boolean emptyLineParagraph(String s, String name, Map<String, String> attrs,
            boolean closed, int gt) {
        if (!closed || !"text:p".equals(name) || !attrs.isEmpty()) {
            return false;
        }
        int k = gt + 1;
        while (k < s.length() && s.charAt(k) <= ' ') {
            k++;
        }
        return s.startsWith("</draw:line>", k) || s.startsWith("</draw:connector>", k);
    }

    private static boolean negativeExtent(String name, Map<String, String> attrs) {
        if (!"draw:custom-shape".equals(name)) {
            return false;
        }
        String w = attrs.get("svg:width");
        String h = attrs.get("svg:height");
        return (w != null && w.startsWith("-")) || (h != null && h.startsWith("-"));
    }

    private static boolean unmentioned(Map<String, int[]> tokens, String name) {
        int[] c = tokens.get(name);
        return c == null || c[0] <= 1;
    }

    /// How often each whole attribute value, and each space separated token of one, occurs in
    /// `s`, so a style's own definition counts once and every mention of it again. One pass, so
    /// the check stays linear in the size of the file.
    private static Map<String, int[]> attributeTokens(String s) {
        Map<String, int[]> out = new HashMap<String, int[]>();
        int i = s.indexOf("=\"");
        while (i >= 0) {
            int end = s.indexOf('"', i + 2);
            if (end < 0) {
                break;
            }
            int t = i + 2;
            for (int k = t; k <= end; k++) {
                if (k == end || s.charAt(k) == ' ') {
                    if (k > t) {
                        String tok = s.substring(t, k);
                        int[] c = out.get(tok);
                        if (c == null) {
                            out.put(tok, new int[] {1});
                        } else {
                            c[0]++;
                        }
                    }
                    t = k + 1;
                }
            }
            i = s.indexOf("=\"", end + 1);
        }
        return out;
    }

    /// Properties whose every value is the one an application assumes without them, as
    /// `{element, attribute, value...}`; an empty value list means any value is settled by
    /// another attribute of the same element (a row height the application recomputes because
    /// the row is set to its optimal height).
    private static final String[][] INERT = {
        {"style:table-properties", "table:display", "true"},
        {"style:table-properties", "style:rel-width", "100%"},
        {"style:table-properties", "style:writing-mode", "lr-tb", "page"},
        {"style:table-row-properties", "fo:break-before", "auto"},
        {"style:table-row-properties", "style:use-optimal-row-height", "true"},
        {"style:table-row-properties", "style:row-height"},
        {"style:table-column-properties", "fo:break-before", "auto"},
        // a row at least 0 high is a row of its content's height, as one with no trHeight
        {"w:trHeight", "w:val", "0"},
        {"w:trHeight", "w:hRule", "atLeast", "auto"},
        // a cell, or a page, aligned to its top is aligned as one that says nothing
        {"w:vAlign", "w:val", "top"},
        // a double strikethrough switched off strikes nothing
        {"w:dstrike", "w:val", "0", "false", "off"},
    };

    /// Whether an element holds nothing but values of [#INERT], so that leaving it out loses
    /// nothing: a row optimal in height, a visible sheet written left to right.
    /// Whether `name` is a WordprocessingML property container with no attribute, which empty
    /// sets nothing: `<w:trPr></w:trPr>` formats a row exactly as no `w:trPr` does.
    /// Whether a DrawingML element says nothing: an empty `a:srcRect` crops nothing and an empty
    /// `a:lum` changes neither brightness nor contrast (each also with every value 0), so a
    /// written file without one loses nothing. PowerPoint writes both on most pictures.
    private static boolean drawingNoOp(String name, Map<String, String> attrs, boolean closed) {
        if (!closed || !("a:srcRect".equals(name) || "a:lum".equals(name))) {
            return false;
        }
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            if (!a.getKey().startsWith("xmlns") && !"0".equals(a.getValue())) {
                return false;
            }
        }
        return true;
    }

    /// Whether `name` is a `w:trPr` holding nothing but a row height of 0 at least (see
    /// [#INERT]): the row properties then format the row as none do, and a writer that leaves
    /// them out loses nothing.
    private static boolean onlyInertRowHeight(String name, String s, int gt) {
        if (!"w:trPr".equals(name) || s.charAt(gt - 1) == '/') {
            return false;
        }
        int end = s.indexOf("</w:trPr>", gt);
        if (end < 0) {
            return false;
        }
        int i = gt + 1;
        boolean height = false;
        while (i < end) {
            char c = s.charAt(i);
            if (c <= ' ') {
                i++;
                continue;
            }
            if (height || !s.startsWith("<w:trHeight ", i)) {
                return false;
            }
            int e = tagEnd(s, i);
            if (e < 0 || e > end || s.charAt(e - 1) != '/') {
                return false;
            }
            Map<String, String> a = new HashMap<String, String>();
            parseTag(s, i + 1, e, a);
            if (!inert("w:trHeight", a, true)) {
                return false;
            }
            height = true;
            i = e + 1;
        }
        return true;
    }

    /// Whether `name` is `w:numberingChange`, the revision record of an automatic number that
    /// Word 97 wrote inside a field mark (its author, date and the number it showed before).
    /// It is not part of strict WordprocessingML, Word since 2007 neither writes nor shows
    /// it, and it records history only: the number itself is the field's, which is kept.
    private static boolean legacyNumberingChange(String name) {
        return "w:numberingChange".equals(name);
    }

    /// Whether `name` is the `w:position` of a run that holds a field code (`w:instrText`) and
    /// no text. A field code is never displayed, only its result is, so how far its characters
    /// are raised formats nothing a reader sees; the writer writes the code's run without it.
    private static boolean fieldCodePosition(String name, String s, int gt) {
        if (!"w:position".equals(name)) {
            return false;
        }
        int end = s.indexOf("</w:r>", gt);
        if (end < 0) {
            return false;
        }
        int code = s.indexOf("<w:instrText", gt);
        int text = s.indexOf("<w:t>", gt);
        int text2 = s.indexOf("<w:t ", gt);
        return code >= 0 && code < end && (text < 0 || text > end) && (text2 < 0 || text2 > end);
    }

    private static boolean emptyProperties(String name, Map<String, String> attrs) {
        if (name.startsWith("style:") && name.endsWith("-properties")) {
            // an ODF properties element whose every attribute is empty states nothing: an
            // empty fo:background-color is no color at all (odfdom's copyPasteOOXMLTest
            // output writes exactly that on a cell style), so a writer that drops it loses
            // no format. One real value keeps it counted.
            for (Map.Entry<String, String> a : attrs.entrySet()) {
                if (!a.getKey().startsWith("xmlns") && a.getValue().length() > 0) {
                    return false;
                }
            }
            return true;
        }
        if (!"w:trPr".equals(name) && !"w:rPr".equals(name) && !"w:pPr".equals(name)
                && !"w:tcPr".equals(name) && !"w:tblPrEx".equals(name)
                && !"w:t".equals(name)) {
            return false;
        }
        for (String k : attrs.keySet()) {
            // an empty w:t (a custom footnote mark left blank) holds no character, whatever
            // its space handling says
            if (!k.startsWith("xmlns") && !("w:t".equals(name) && "xml:space".equals(k))) {
                return false;
            }
        }
        return true;
    }

    /// Whether `name` is the paragraph properties of a cell style that inherits only the
    /// default (or one of Excel's built-in cell styles as LibreOffice converts them, none of
    /// which indents) and states nothing but what a cell assumes without them: no left
    /// margin, the page's writing mode, automatic justification. LibreOffice writes exactly
    /// that on every cell style it converts from Excel, and a cell written without it reads
    /// the same. A cell style with another parent is not covered: there a zero margin
    /// overrides the parent's.
    static boolean plainCellParagraph(String name, Map<String, String> attrs) {
        if (!"style:paragraph-properties".equals(name)) {
            return false;
        }
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            String k = a.getKey();
            String v = a.getValue();
            boolean ok = k.startsWith("xmlns")
                    || "fo:margin-left".equals(k) && zeroLength(v)
                    || "style:writing-mode".equals(k) && "page".equals(v)
                    || "css3t:text-justify".equals(k) && "auto".equals(v);
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /// Whether `v` is a length of zero in any unit (`0cm`, `0in`, `0pt`, `0`).
    private static boolean zeroLength(String v) {
        if (v == null || v.length() == 0) {
            return false;
        }
        int i = 0;
        boolean digit = false;
        while (i < v.length() && (v.charAt(i) == '0' || v.charAt(i) == '.')) {
            digit |= v.charAt(i) == '0';
            i++;
        }
        if (!digit) {
            return false;
        }
        for (int k = i; k < v.length(); k++) {
            char ch = v.charAt(k);
            if (ch < 'a' || ch > 'z') {
                return false;
            }
        }
        return true;
    }

    private static boolean inert(String name, Map<String, String> attrs, boolean empty) {
        if (empty && ("table:named-expressions".equals(name) || "office:forms".equals(name))) {
            // an empty list of names, or of forms whose attributes only steer the editor
            return true;
        }
        if (empty && "style:columns".equals(name) && "1".equals(attrs.get("fo:column-count"))) {
            // one column with no column children is the page as it is without the element
            // (tdf118702's page layout); its gap separates nothing
            return true;
        }
        String local = name.substring(name.indexOf(':') + 1);
        if (empty && "definedNames".equals(local)) {
            // an empty list of names is not even valid SpreadsheetML (one name at least), and
            // names nothing; the writer leaves it out
            return true;
        }
        if (empty && ("row".equals(name) || "x:row".equals(name) || "c".equals(name)
                || "x:c".equals(name))) {
            // a row with no cells stating only its number, the cell span Excel caches for
            // loading and the descent it measured, holds nothing a writer must keep; a cell
            // with no style, type or value is no cell at all (see [#withoutBareCells])
            boolean bare = true;
            for (String k : attrs.keySet()) {
                if (!k.startsWith("xmlns") && !"r".equals(k)
                        && !("row".equals(local) && ("spans".equals(k) || k.endsWith(":dyDescent")))) {
                    bare = false;
                }
            }
            if (bare) {
                return true;
            }
        }
        if (empty && "w:tblCol".equals(name) && attrs.isEmpty()) {
            // no schema has a w:tblCol (the grid's columns are w:gridCol); one with no width
            // states nothing Word reads, and the writer derives the grid from the cells
            return true;
        }
        if (empty && "loext:graphic-properties".equals(name) && attrs.size() == 1
                && "none".equals(attrs.get("draw:fill"))) {
            // LibreOffice's paragraph area fill, switched off: a paragraph has no fill unless
            // one is stated, so this states the default
            return true;
        }
        if (empty && ("w:tcBorders".equals(name) || "w:tblBorders".equals(name))) {
            // a border list with no sides states no border
            return true;
        }
        if (empty && ("w:trackRevisions".equals(name) || "w:position".equals(name))) {
            // revision tracking switched off, or a run raised by nothing: both the default
            String v = attrs.get("w:val");
            if ("false".equals(v) || "0".equals(v) || "off".equals(v)) {
                return true;
            }
        }
        if ("w:lnNumType".equals(name) && "0".equals(attrs.get("w:countBy"))) {
            // numbering every 0th line numbers none: Word shows line numbers only for a
            // positive countBy, so the element switches nothing on
            return true;
        }
        if ("w:documentProtection".equals(name)) {
            // protection Word does not enforce restricts nothing: the editing it names is only
            // what the protect pane would offer
            String on = attrs.get("w:enforcement");
            return !"1".equals(on) && !"true".equals(on) && !"on".equals(on);
        }
        if (empty && ("w:vanish".equals(name) || "w:specVanish".equals(name)
                || "w:webHidden".equals(name))) {
            // a hiding toggle switched off is the default: the text it names shows either way
            String v = attrs.get("w:val");
            if ("false".equals(v) || "0".equals(v) || "off".equals(v)) {
                return true;
            }
        }
        if (empty && "text:span".equals(name)) {
            // a span with no content formats no character, whatever style it names
            return true;
        }
        if (empty && "style:text-properties".equals(name)) {
            // LibreOffice stamps the revision save ids of the editing session that touched a
            // paragraph (officeooo:rsid, officeooo:paragraph-rsid) into its automatic style.
            // They format nothing and only let LibreOffice's compare group edits by session,
            // so text properties holding nothing else lose nothing when they are not written.
            boolean onlyRsid = true;
            for (String k : attrs.keySet()) {
                if (!k.startsWith("xmlns") && !"officeooo:rsid".equals(k)
                        && !"officeooo:paragraph-rsid".equals(k)) {
                    onlyRsid = false;
                }
            }
            if (onlyRsid) {
                return true;
            }
        }
        boolean known = false;
        for (String[] r : INERT) {
            known |= r[0].equals(name);
        }
        if (!known) {
            return false;
        }
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            String k = a.getKey();
            if (k.startsWith("xmlns")) {
                continue;
            }
            boolean ok = false;
            for (String[] r : INERT) {
                if (r[0].equals(name) && r[1].equals(k)) {
                    if (r.length == 2) {
                        // settled by the optimal height
                        ok = "true".equals(attrs.get("style:use-optimal-row-height"));
                    }
                    for (int i = 2; i < r.length; i++) {
                        ok |= r[i].equals(a.getValue());
                    }
                }
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ small XML helpers

    private static int tagEnd(String s, int from) {
        char quote = 0;
        for (int i = from + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    /// `out` with each attribute of the source's default paragraph style's paragraph
    /// properties that the writer's copy lacks (a tab stop distance, a writing mode, line
    /// breaking rules): the model never edits the default style, and the writer states only
    /// widow control there.
    static String defaultParagraphAttributes(String src, String out) {
        String open = "<style:default-style style:family=\"paragraph\">";
        String pp = "<style:paragraph-properties";
        int s = src.indexOf(open);
        int o = out.indexOf(open);
        if (s < 0 || o < 0) {
            return out;
        }
        int sp = src.indexOf(pp, s);
        int op = out.indexOf(pp, o);
        int sEnd = src.indexOf("</style:default-style>", s);
        int oEnd = out.indexOf("</style:default-style>", o);
        if (sp < 0 || op < 0 || sEnd < sp || oEnd < op) {
            return out;
        }
        int sGt = tagEnd(src, sp);
        int oGt = tagEnd(out, op);
        if (sGt < 0 || oGt < 0) {
            return out;
        }
        Map<String, String> have = new HashMap<String, String>();
        parseTag(out, op + 1, oGt, have);
        StringBuilder extra = new StringBuilder();
        int i = sp + pp.length();
        while (i < sGt) {
            while (i < sGt && space(src.charAt(i))) {
                i++;
            }
            int eq = src.indexOf('=', i);
            if (eq < 0 || eq >= sGt) {
                break;
            }
            String key = src.substring(i, eq).trim();
            int q = eq + 1;
            if (q >= sGt || src.charAt(q) != '"' && src.charAt(q) != '\'') {
                break;
            }
            int close = src.indexOf(src.charAt(q), q + 1);
            if (close < 0 || close > sGt) {
                break;
            }
            if (!have.containsKey(key) && !key.startsWith("xmlns")) {
                extra.append(' ').append(src.substring(i, close + 1));
            } else if (("fo:widows".equals(key) || "fo:orphans".equals(key))
                    && sameWidowSense(have.get(key), src.substring(q + 1, close))) {
                // the writer states only on (2) or off (0); a source count that means the
                // same thing ("3" lines) is the real value and comes back, while one that
                // disagrees is the model's own and the writer's stays
                String mine = key + "=\"" + have.get(key) + "\"";
                int m = out.indexOf(mine, op);
                if (m > 0 && m < oGt) {
                    String v = src.substring(q + 1, close);
                    out = out.substring(0, m) + key + "=\"" + v + "\"" + out.substring(m + mine.length());
                    oGt += v.length() - have.get(key).length();
                }
            }
            i = close + 1;
        }
        if (extra.length() == 0) {
            return out;
        }
        int at = op + pp.length();
        return out.substring(0, at) + extra + out.substring(at);
    }

    /// True when two `fo:widows`/`fo:orphans` values both turn widow control off, or both
    /// turn it on.
    private static boolean sameWidowSense(String a, String b) {
        if (a == null || b == null || b.indexOf('"') >= 0 || b.indexOf('<') >= 0
                || b.indexOf('&') >= 0) {
            return false;
        }
        return "0".equals(a.trim()) == "0".equals(b.trim());
    }

    /// Reads the name and attributes of the tag between `start` (after the `<`) and `end`.
    private static String parseTag(String s, int start, int end, Map<String, String> attrs) {
        int i = start;
        while (i < end && !space(s.charAt(i)) && s.charAt(i) != '/') {
            i++;
        }
        String name = s.substring(start, i);
        while (i < end) {
            while (i < end && (space(s.charAt(i)) || s.charAt(i) == '/')) {
                i++;
            }
            int eq = s.indexOf('=', i);
            if (eq < 0 || eq >= end) {
                break;
            }
            String key = s.substring(i, eq).trim();
            int q = eq + 1;
            while (q < end && space(s.charAt(q))) {
                q++;
            }
            if (q >= end) {
                break;
            }
            char quote = s.charAt(q);
            int close = s.indexOf(quote, q + 1);
            if (close < 0 || close > end) {
                break;
            }
            attrs.put(key, unescape(s.substring(q + 1, close)));
            i = close + 1;
        }
        return name;
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    /// The attributes, prefixes stripped, of every element whose local name is `local`.
    private static List<Map<String, String>> tags(byte[] data, String local) {
        List<Map<String, String>> list = new ArrayList<Map<String, String>>();
        if (data == null) {
            return list;
        }
        String s = str(data);
        int i = 0;
        while (true) {
            int lt = s.indexOf('<', i);
            if (lt < 0) {
                return list;
            }
            int gt = tagEnd(s, lt);
            if (gt < 0) {
                return list;
            }
            i = gt + 1;
            Map<String, String> raw = new HashMap<String, String>();
            String name = parseTag(s, lt + 1, gt, raw);
            if (local.equals(name.substring(name.indexOf(':') + 1))) {
                Map<String, String> a = new HashMap<String, String>();
                for (Map.Entry<String, String> e : raw.entrySet()) {
                    String k = e.getKey();
                    a.put(k.substring(k.indexOf(':') + 1), e.getValue());
                }
                list.add(a);
            }
        }
    }

    private static void contentTypes(byte[] ct, Map<String, String> overrides,
            Map<String, String> defaults) {
        for (Map<String, String> o : tags(ct, "Override")) {
            String part = o.get("PartName");
            if (part != null && o.get("ContentType") != null) {
                overrides.put(part.startsWith("/") ? part.substring(1) : part, o.get("ContentType"));
            }
        }
        for (Map<String, String> d : tags(ct, "Default")) {
            String ext = d.get("Extension");
            if (ext != null && d.get("ContentType") != null) {
                defaults.put(asciiLower(ext), d.get("ContentType"));
            }
        }
    }

    private static String typeOf(String part, Map<String, String> overrides,
            Map<String, String> defaults) {
        if (CT.equals(part)) {
            // the content types stream is not a part and has no type, even when a Default
            // types every .xml file (as the main document): its Types and Default elements
            // would otherwise count as document markup a save lost
            return null;
        }
        String t = overrides.get(part);
        if (t != null) {
            return t;
        }
        int dot = part.lastIndexOf('.');
        return dot < 0 ? null : defaults.get(asciiLower(part.substring(dot + 1)));
    }

    private static boolean xml(String type) {
        return type.endsWith("xml");
    }

    /// A paragraph's `w:widowControl` the writer left out because the written styles already
    /// switch it on (Word's own Normal does) is resolved through those styles, not lost. Narrow
    /// on purpose: only the "on" form counts, only for the main document's type, and only when
    /// the written styles part states it on and never off.
    private static void widowControlThroughStyles(Map<String, byte[]> src, Map<String, byte[]> out,
            Map<String, Set<String>> srcElements, Map<String, Set<String>> outElements) {
        String q = "{" + W + "}widowControl";
        String main = mainPart(src);
        byte[] styles = out.get("word/styles.xml");
        if (main == null || styles == null || !src.containsKey(main)) {
            return;
        }
        String s = str(styles);
        if (s.indexOf("<w:widowControl/>") < 0 || s.indexOf("<w:widowControl w:val=") >= 0) {
            return;
        }
        String doc = str(src.get(main));
        if (doc.indexOf("<w:widowControl w:val=\"0\"") >= 0
                || doc.indexOf("<w:widowControl w:val=\"false\"") >= 0
                || doc.indexOf("<w:widowControl w:val=\"off\"") >= 0) {
            return;
        }
        for (Map.Entry<String, Set<String>> e : srcElements.entrySet()) {
            if (e.getKey().indexOf("document.main") < 0 || !e.getValue().contains(q)) {
                continue;
            }
            Set<String> have = outElements.get(e.getKey());
            if (have != null) {
                have.add(q);
            }
        }
    }

    private static String mainPart(Map<String, byte[]> parts) {
        for (Map<String, String> r : tags(parts.get(ROOT_RELS), "Relationship")) {
            String type = r.get("Type");
            if (type != null && type.endsWith("/officeDocument") && r.get("Target") != null) {
                return ZipParts.resolve("", r.get("Target"));
            }
        }
        // a package whose root relationships are damaged still opens in the readers, which
        // fall back to the main part's usual name; carry against that same part
        for (String usual : USUAL_MAIN_PARTS) {
            if (parts.get(usual) != null) {
                return usual;
            }
        }
        return null;
    }

    /// The main part's name in a package written by any common producer, for a package
    /// whose root relationships do not name it.
    private static final String[] USUAL_MAIN_PARTS = {"xl/workbook.xml", "word/document.xml",
        "ppt/presentation.xml"};

    private static String relsOf(String part) {
        int slash = part.lastIndexOf('/');
        return part.substring(0, slash + 1) + "_rels/" + part.substring(slash + 1) + ".rels";
    }

    private static String tail(String type) {
        return type.substring(type.lastIndexOf('/') + 1);
    }

    private static boolean derived(String type) {
        for (String d : DERIVED) {
            if (type.endsWith(d)) {
                return true;
            }
        }
        return false;
    }

    private static boolean in(String s, String[] list) {
        for (String l : list) {
            if (l.equals(s)) {
                return true;
            }
        }
        return false;
    }

    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        String r = replaceAll(s, "&quot;", "\"");
        r = replaceAll(r, "&apos;", "'");
        r = replaceAll(r, "&lt;", "<");
        r = replaceAll(r, "&gt;", ">");
        return replaceAll(r, "&amp;", "&");
    }

    private static String attr(String s) {
        String r = replaceAll(s == null ? "" : s, "&", "&amp;");
        r = replaceAll(r, "\"", "&quot;");
        return replaceAll(r, "<", "&lt;");
    }

    private static String replaceAll(String s, String from, String to) {
        int at = s.indexOf(from);
        if (at < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (at >= 0) {
            b.append(s.substring(i, at)).append(to);
            i = at + from.length();
            at = s.indexOf(from, i);
        }
        return b.append(s.substring(i)).toString();
    }

    private static String replaceOnce(String s, String from, String to) {
        int at = s.indexOf(from);
        return at < 0 ? s : s.substring(0, at) + to + s.substring(at + from.length());
    }

    /// The content type `[Content_Types].xml` overrides for `part`, or null.
    private static String overrideType(byte[] types, String part) {
        if (types == null) {
            return null;
        }
        for (Map<String, String> t : tags(types, "Override")) {
            if (("/" + part).equals(t.get("PartName"))) {
                return t.get("ContentType");
            }
        }
        return null;
    }

    private static byte[] insertBefore(byte[] data, String close, CharSequence extra) {
        String s = str(data);
        int at = s.lastIndexOf(close);
        if (at < 0) {
            return data;
        }
        return utf8(s.substring(0, at) + extra + s.substring(at));
    }

    private static String str(byte[] data) {
        if (data == null) {
            return "";
        }
        try {
            return new String(data, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is required"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is required"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
    }

    // ------------------------------------------------------------------ zip

    /// Whether the bytes start like a ZIP package; text formats and encrypted files do not.
    private static boolean zipped(byte[] data) {
        return data != null && data.length > 4 && data[0] == 'P' && data[1] == 'K';
    }

    private static Map<String, byte[]> parts(byte[] data) throws IOException {
        return ZipParts.read(new ByteArrayInputStream(data), "office package");
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        byte[] mime = parts.get("mimetype");
        if (mime != null) {
            // ODF wants it first and stored, so its type can be read at a fixed offset
            ZipEntry first = new ZipEntry("mimetype");
            first.setMethod(ZipArchiveOutputStream.STORED);
            first.setSize(mime.length);
            first.setCompressedSize(mime.length);
            CRC32 crc = new CRC32();
            crc.update(mime, 0, mime.length);
            first.setCrc(crc.getValue());
            zip.putNextEntry(first);
            zip.write(mime, 0, mime.length);
            zip.closeEntry();
        }
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            if (!"mimetype".equals(e.getKey())) {
                byte[] d = e.getValue();
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(d, 0, d.length);
                zip.closeEntry();
            }
        }
        zip.finish();
        return bytes.toByteArray();
    }

    /// Whether `from` and `to` are the main parts of the two packages and of the same kind
    /// apart from the variant: the writer saves a plain main content type, and the source of a
    /// macro-enabled document or a template kept its own (it is put back), so the two types
    /// differ only by that variant and the source part still merges into the written one.
    static boolean sameMainKind(String from, String to, String srcMain, String outMain,
            String outType, String srcType) {
        if (srcType == null || outType == null || !from.equals(srcMain) || !to.equals(outMain)) {
            return false;
        }
        String[][] a = ordered(srcType);
        String[][] b = ordered(outType);
        return a != null && b != null && a[0][0].equals(b[0][0]);
    }

    /// The transitional namespace of a Strict OOXML one, so the loss check compares the
    /// elements of a Strict source with the transitional ones the writer saved them as; any
    /// other namespace is returned as it is.
    static String transitional(String uri) {
        String strict = "http://purl.oclc.org/ooxml/";
        if (!uri.startsWith(strict)) {
            return uri;
        }
        String rest = uri.substring(strict.length());
        if ("officeDocument/extendedProperties".equals(rest)) {
            return "http://schemas.openxmlformats.org/officeDocument/2006/extended-properties";
        }
        if ("officeDocument/customProperties".equals(rest)) {
            return "http://schemas.openxmlformats.org/officeDocument/2006/custom-properties";
        }
        int slash = rest.indexOf('/');
        if (slash < 0) {
            return uri;
        }
        return "http://schemas.openxmlformats.org/" + rest.substring(0, slash) + "/2006"
                + rest.substring(slash);
    }


    /// Puts back the source deck's custom shows, which the presentation model does not hold,
    /// with each slide they list pointed at the relationship the written presentation part
    /// has for the slide read from it. A slide deleted since is left out of the shows; a show
    /// keeps its place and name even when none of its slides are left.
    static void customShows(Map<String, byte[]> src, String srcMain, String outMain,
            Map<String, byte[]> result, Map<String, String> pairs) {
        if (srcMain == null || outMain == null || src.get(srcMain) == null
                || result.get(outMain) == null) {
            return;
        }
        String s = str(src.get(srcMain));
        String o = str(result.get(outMain));
        int k = s.indexOf(":custShowLst");
        if (k < 0 || o.indexOf("custShowLst") >= 0 || !samePrefixes(s, o)) {
            return;
        }
        int lt = s.lastIndexOf('<', k);
        String qname = s.substring(lt + 1, k + 12);
        int end = s.indexOf("</" + qname + ">", k);
        if (lt < 0 || end < 0 || qname.indexOf(':') < 0) {
            return;
        }
        String block = s.substring(lt, end + qname.length() + 3);
        String pfx = qname.substring(0, qname.indexOf(':'));
        Map<String, String> srcIds = new HashMap<String, String>();
        for (Map<String, String> r : tags(src.get(relsOf(srcMain)), "Relationship")) {
            if (r.get("Id") != null && r.get("Target") != null) {
                srcIds.put(r.get("Id"), ZipParts.resolve(srcMain, r.get("Target")));
            }
        }
        Map<String, String> outIds = new HashMap<String, String>();
        for (Map<String, String> r : tags(result.get(relsOf(outMain)), "Relationship")) {
            String t = r.get("Type");
            if (r.get("Id") != null && r.get("Target") != null && t != null
                    && t.endsWith("/slide")) {
                outIds.put(ZipParts.resolve(outMain, r.get("Target")), r.get("Id"));
            }
        }
        Map<String, String> placed = new HashMap<String, String>();
        for (Map.Entry<String, String> e : pairs.entrySet()) {
            placed.put(e.getValue(), e.getKey());
        }
        StringBuilder b = new StringBuilder();
        String open = "<" + pfx + ":sld ";
        int i = 0;
        while (true) {
            int at = block.indexOf(open, i);
            if (at < 0) {
                b.append(block.substring(i));
                break;
            }
            int gt = block.indexOf('>', at);
            if (gt < 0) {
                return;
            }
            b.append(block.substring(i, at));
            String tag = block.substring(at, gt + 1);
            int idAt = tag.indexOf(":id=\"");
            int idEnd = idAt < 0 ? -1 : tag.indexOf('"', idAt + 5);
            String id = idEnd < 0 ? null : tag.substring(idAt + 5, idEnd);
            String from = id == null ? null : srcIds.get(id);
            String to = from == null ? null : placed.get(from);
            String rid = to == null ? null : outIds.get(to);
            if (rid != null && tag.endsWith("/>")) {
                b.append(tag.substring(0, idAt + 5)).append(attr(rid))
                        .append(tag.substring(idEnd));
            }
            i = gt + 1;
        }
        String q = "<" + pfx + ":";
        String[] after = {q + "photoAlbum", q + "custDataLst", q + "kinsoku",
            q + "defaultTextStyle", q + "modifyVerifier", q + "extLst",
            "</" + pfx + ":presentation>"};
        result.put(outMain, utf8(before(o, b.toString(), after)));
    }


    /// `slide`, the written markup of an edited slide read from `from`, with the source
    /// slide's ActiveX controls (`p:controls`) and its legacy (VML) drawing put back, which
    /// the presentation model holds neither of and so never edits. The controls come back
    /// when the written slide has none, with the parts they name; the VML drawing comes back
    /// when the written slide has none and something on it names a VML shape (`spid`), as a
    /// kept embedded object or a control does. Nothing comes back when a part cannot be
    /// placed, so a slide never names a part it lacks.
    static String slideLegacy(Map<String, byte[]> src, Map<String, byte[]> out, String from,
            String to, String srcXml, String slide, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, String> copied, StringBuilder types,
            StringBuilder rels, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        if (from == null || srcXml == null || srcRels == null) {
            return slide;
        }
        String result = slide;
        int k = srcXml.indexOf(":controls>");
        int lt = k < 0 ? -1 : srcXml.lastIndexOf('<', k);
        if (lt >= 0 && srcXml.charAt(lt + 1) != '/' && result.indexOf(":controls>") < 0) {
            String qname = srcXml.substring(lt + 1, k + 9);
            int end = srcXml.indexOf("</" + qname + ">", k);
            String pfx = qname.substring(0, qname.indexOf(':'));
            int close = result.indexOf("</" + pfx + ":cSld>");
            if (end > 0 && close > 0) {
                String block = srcXml.substring(lt, end + qname.length() + 3);
                String put = legacyRefs(src, out, from, block, srcRels, bySize, copied, types,
                        rels, srcOv, srcDef, outOv, outDef, "/control", "/image");
                if (put != null) {
                    put = RawXml.declareFrom(srcXml, put);
                    int tree = result.lastIndexOf("</" + pfx + ":spTree>", close);
                    int ext = tree < 0 ? -1 : result.indexOf("<" + pfx + ":extLst", tree);
                    int at = ext >= 0 && ext < close ? ext : close;
                    result = result.substring(0, at) + put + result.substring(at);
                }
            }
        }
        result = slideCustomData(src, out, from, srcXml, result, srcRels, bySize, copied, types,
                rels, srcOv, srcDef, outOv, outDef);
        slideThemeOverride(src, out, from, to, srcRels, bySize, copied, types, rels, srcOv,
                srcDef, outOv, outDef);
        if (result.indexOf("spid=\"") < 0) {
            return result;
        }
        String have = str(out.get(relsOf(to))) + rels;
        if (have.indexOf("/vmlDrawing\"") >= 0 || have.indexOf("/legacyDrawing\"") >= 0) {
            return result;
        }
        for (Map<String, String> r : srcRels) {
            String type = r.get("Type");
            // PowerPoint names the drawing with its own relationship type, older writers
            // with the VML one
            if (type != null && (type.endsWith("/vmlDrawing") || type.endsWith("/legacyDrawing"))
                    && r.get("Id") != null
                    && r.get("Target") != null && !"External".equals(r.get("TargetMode"))) {
                legacyRefs(src, out, from, "=\"" + r.get("Id") + "\"", srcRels, bySize, copied,
                        types, rels, srcOv, srcDef, outOv, outDef,
                        type.substring(type.lastIndexOf('/')), null);
                break;
            }
        }
        return result;
    }

    /// Puts back the source slide's theme override (an implicit relationship no markup
    /// names), with its part, when the written slide has none. The model resolves colors
    /// against the deck theme, so an edited slide's scheme colors still follow the override
    /// the way they did in the source.
    private static void slideThemeOverride(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String to, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, String> copied, StringBuilder types,
            StringBuilder rels, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        String have = str(out.get(relsOf(to))) + rels;
        if (have.indexOf("/themeOverride\"") >= 0) {
            return;
        }
        for (Map<String, String> r : srcRels) {
            String type = r.get("Type");
            if (type != null && type.endsWith("/themeOverride") && r.get("Id") != null
                    && r.get("Target") != null && !"External".equals(r.get("TargetMode"))) {
                legacyRefs(src, out, from, "=\"" + r.get("Id") + "\"", srcRels, bySize, copied,
                        types, rels, srcOv, srcDef, outOv, outDef, "/themeOverride", null);
                return;
            }
        }
    }

    // where the slide-level p:custDataLst of `xml` starts (after its shape tree), or -1
    private static int slideCustomDataAt(String xml) {
        int tree = xml.lastIndexOf(":spTree>");
        int k = tree < 0 ? -1 : xml.indexOf(":custDataLst>", tree);
        int lt = k < 0 ? -1 : xml.lastIndexOf('<', k);
        int sld = xml.indexOf(":cSld>", tree < 0 ? 0 : tree);
        return lt < 0 || xml.charAt(lt + 1) == '/' || sld >= 0 && sld < k ? -1 : lt;
    }

    /// `slide` with the source slide's own custom data (`p:custDataLst` after the shape tree:
    /// tags and customer data, which the presentation model never holds and so never edits)
    /// put back with the parts it names, when the written slide has none. Nothing comes back
    /// when a part cannot be placed, so a slide never names a part it lacks.
    private static String slideCustomData(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String srcXml, String slide, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, String> copied, StringBuilder types,
            StringBuilder rels, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef) {
        int lt = slideCustomDataAt(srcXml);
        if (lt < 0 || slideCustomDataAt(slide) >= 0) {
            return slide;
        }
        int k = srcXml.indexOf(":custDataLst>", lt);
        String qname = srcXml.substring(lt + 1, k + 12);
        if (qname.indexOf(':') < 0 || srcXml.charAt(k + 12) != '>') {
            return slide;
        }
        int end = srcXml.indexOf("</" + qname + ">", k);
        String pfx = qname.substring(0, qname.indexOf(':'));
        int close = slide.indexOf("</" + pfx + ":cSld>");
        int tree = close < 0 ? -1 : slide.lastIndexOf("</" + pfx + ":spTree>", close);
        if (end < 0 || tree < 0) {
            return slide;
        }
        String block = srcXml.substring(lt, end + qname.length() + 3);
        String put = legacyRefs(src, out, from, block, srcRels, bySize, copied, types, rels,
                srcOv, srcDef, outOv, outDef, "/tags", "/customerData");
        if (put == null) {
            return slide;
        }
        put = RawXml.declareFrom(srcXml, put);
        int at = tree + pfx.length() + 10;
        return slide.substring(0, at) + put + slide.substring(at);
    }

    /// `xml` with every relationship id of the source slide `from` it names, of a type
    /// ending in `kind` or `other`, placed in `out` and renamed to a fresh id added to
    /// `rels`; null, adding nothing, when it names another kind or a part cannot be placed.
    private static String legacyRefs(Map<String, byte[]> src, Map<String, byte[]> out,
            String from, String xml, List<Map<String, String>> srcRels,
            Map<Integer, List<String>> bySize, Map<String, String> copied, StringBuilder types,
            StringBuilder rels, Map<String, String> srcOv, Map<String, String> srcDef,
            Map<String, String> outOv, Map<String, String> outDef, String kind, String other) {
        Map<String, byte[]> add = new HashMap<String, byte[]>();
        Map<String, String> addCopied = new HashMap<String, String>(copied);
        StringBuilder addTypes = new StringBuilder();
        StringBuilder addRels = new StringBuilder();
        String put = xml;
        for (Map<String, String> r : srcRels) {
            String id = r.get("Id");
            String type = r.get("Type");
            String target = r.get("Target");
            if (id == null || type == null || target == null
                    || xml.indexOf("=\"" + id + "\"") < 0) {
                continue;
            }
            if (!type.endsWith(kind) && (other == null || !type.endsWith(other))) {
                return null;
            }
            boolean external = "External".equals(r.get("TargetMode"));
            String dest = target;
            if (!external) {
                dest = placePart(src, out, ZipParts.resolve(from, target), bySize, add,
                        addCopied, addTypes, srcOv, srcDef, outOv, outDef, 0);
                if (dest == null) {
                    return null;
                }
                dest = "/" + dest;
            }
            String fresh = "rIdCn1L" + (rels.length() + addRels.length()) + "x" + id;
            addRels.append("<Relationship Id=\"").append(attr(fresh)).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"").append(attr(dest))
                    .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
            put = replaceAll(put, "=\"" + id + "\"", "=\"" + fresh + "\"");
        }
        out.putAll(add);
        copied.putAll(addCopied);
        types.append(addTypes);
        rels.append(addRels);
        return put;
    }


    /// Whether the source slide `from` has ActiveX controls or a legacy (VML) drawing, which
    /// [#slideLegacy] puts back on a written slide even when nothing else on it is unedited.
    static boolean hasLegacy(Map<String, byte[]> src, String from) {
        if (from == null || src.get(from) == null) {
            return false;
        }
        String xml = str(src.get(from));
        if (xml.indexOf(":controls>") >= 0 || slideCustomDataAt(xml) >= 0) {
            return true;
        }
        byte[] rels = src.get(relsOf(from));
        return rels != null && (str(rels).indexOf("/vmlDrawing\"") >= 0
                || str(rels).indexOf("/themeOverride\"") >= 0);
    }


    /// Puts back the source notes page of each written slide the writer gave none, when that
    /// page holds no notes text: the model read its notes as empty and they still are, so the
    /// page carries only what the model never holds (the slide image, a slide number field,
    /// its layout). A page with notes text never comes back this way, since the notes being
    /// empty now means they were deleted. The written deck must have the source's notes
    /// master, so the page stands on the master it was made on.
    static byte[] pptxEmptyNotes(Map<String, byte[]> src, byte[] carried, List<String> sources)
            throws IOException {
        if (sources == null || !zipped(carried)) {
            return carried;
        }
        Map<String, byte[]> out = parts(carried);
        String main = mainPart(out);
        if (main == null || !out.containsKey(CT) || !src.containsKey(CT)) {
            return carried;
        }
        List<String> outSlides = slideOrder(out, main);
        String master = related(out, main, "/notesMaster");
        if (outSlides.size() != sources.size() || master == null) {
            return carried;
        }
        List<Map<String, String>> written = new ArrayList<Map<String, String>>();
        Map<String, String> m = new HashMap<String, String>();
        m.put("Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster");
        m.put("Target", "/" + master);
        written.add(m);
        Map<String, String> srcOv = new HashMap<String, String>();
        Map<String, String> srcDef = new HashMap<String, String>();
        Map<String, String> outOv = new HashMap<String, String>();
        Map<String, String> outDef = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOv, srcDef);
        contentTypes(out.get(CT), outOv, outDef);
        Map<Integer, List<String>> bySize = null;
        Map<String, String> copied = new HashMap<String, String>();
        StringBuilder types = new StringBuilder();
        boolean changed = false;
        for (int i = 0; i < sources.size(); i++) {
            String from = sources.get(i);
            String to = outSlides.get(i);
            if (from == null || !src.containsKey(from) || related(out, to, "/notesSlide") != null) {
                continue;
            }
            String notesFrom = related(src, from, "/notesSlide");
            if (notesFrom == null || src.get(notesFrom) == null
                    || notesBodyHasText(str(src.get(notesFrom)))) {
                continue;
            }
            if (bySize == null) {
                bySize = partsBySize(out);
            }
            String notesTo = "ppt/notesSlides/notesSlide" + (i + 1) + ".xml";
            for (int n = 1; out.containsKey(notesTo); n++) {
                notesTo = "ppt/notesSlides/notesSlide" + (i + 1) + "Cn1" + n + ".xml";
            }
            Map<String, byte[]> add = new HashMap<String, byte[]>();
            Map<String, String> addCopied = new HashMap<String, String>(copied);
            StringBuilder addTypes = new StringBuilder();
            String notesRels = sourceNotesRels(src, out, notesFrom, notesTo, to, written,
                    bySize, add, addCopied, addTypes, srcOv, srcDef, outOv, outDef);
            if (notesRels == null) {
                continue;
            }
            out.putAll(add);
            copied = addCopied;
            types.append(addTypes).append("<Override PartName=\"/").append(attr(notesTo))
                    .append("\" ContentType=\"application/vnd.openxmlformats-officedocument")
                    .append(".presentationml.notesSlide+xml\"/>");
            out.put(notesTo, src.get(notesFrom));
            out.put(relsOf(notesTo), utf8(notesRels));
            out.put(relsOf(to), insertBefore(out.get(relsOf(to)), RELS_END,
                    "<Relationship Id=\"rIdCn1Notes\" Type=\"http://schemas.openxmlformats.org"
                    + "/officeDocument/2006/relationships/notesSlide\" Target=\"/"
                    + attr(notesTo) + "\"/>"));
            changed = true;
        }
        if (!changed) {
            return carried;
        }
        out.put(CT, insertBefore(out.get(CT), "</Types>", types));
        return zip(out);
    }

    /// Puts back the comments of each written slide the writer gave none: the presentation
    /// model holds no comments, so the source slide's comment part (classic or modern) goes
    /// back verbatim and related from the written slide. Comments are a reviewer's notes on
    /// the slide, not its content, so they stay true when the slide is edited. A comment part
    /// with relationships of its own stays out, and so does every one when the authors part
    /// they name by id did not reach the written package byte for byte.
    static byte[] pptxSlideComments(Map<String, byte[]> src, byte[] carried, List<String> sources)
            throws IOException {
        if (sources == null || !zipped(carried)) {
            return carried;
        }
        Map<String, byte[]> out = parts(carried);
        String main = mainPart(out);
        String srcMain = mainPart(src);
        if (main == null || srcMain == null || !out.containsKey(CT) || !src.containsKey(CT)) {
            return carried;
        }
        List<String> outSlides = slideOrder(out, main);
        if (outSlides.size() != sources.size()) {
            return carried;
        }
        boolean classic = authorsCarried(src, out, srcMain, "/commentAuthors");
        boolean modern = authorsCarried(src, out, srcMain, "/authors");
        Map<String, String> srcOv = new HashMap<String, String>();
        Map<String, String> srcDef = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOv, srcDef);
        StringBuilder types = new StringBuilder();
        boolean changed = false;
        // paired by source part, never by place: a slide made since (a duplicate drops its
        // source) gets none, and a source named twice gives its comments to the first only,
        // so a reviewer's note is never doubled onto a slide it was not written on
        Set<String> given = new HashSet<String>();
        for (int i = 0; i < sources.size(); i++) {
            String from = sources.get(i);
            String to = outSlides.get(i);
            if (from == null || !given.add(from) || !src.containsKey(from)
                    || related(out, to, "/comments") != null) {
                continue;
            }
            StringBuilder rels = new StringBuilder();
            int k = 1;
            for (Map<String, String> r : tags(src.get(relsOf(from)), "Relationship")) {
                String type = r.get("Type");
                String target = r.get("Target");
                if (type == null || target == null || !type.endsWith("/comments")
                        || "External".equals(r.get("TargetMode"))) {
                    continue;
                }
                boolean isModern = type.indexOf("schemas.microsoft.com") >= 0;
                String part = ZipParts.resolve(from, target);
                String ct = typeOf(part, srcOv, srcDef);
                if (!(isModern ? modern : classic) || !src.containsKey(part) || ct == null
                        || src.containsKey(relsOf(part))) {
                    continue;
                }
                int slash = part.lastIndexOf('/');
                int dot = part.lastIndexOf('.');
                String base = part.substring(0, dot > slash ? dot : part.length());
                String ext = dot > slash ? part.substring(dot) : "";
                String dest = part;
                for (int n = 1; out.containsKey(dest); n++) {
                    dest = base + "Cn1" + n + ext;
                }
                out.put(dest, src.get(part));
                types.append("<Override PartName=\"/").append(attr(dest)).append("\" ContentType=\"")
                        .append(attr(ct)).append("\"/>");
                rels.append("<Relationship Id=\"rIdCn1Cm").append(k++).append("\" Type=\"")
                        .append(attr(type)).append("\" Target=\"/").append(attr(dest))
                        .append("\"/>");
            }
            if (rels.length() > 0) {
                byte[] own = out.get(relsOf(to));
                out.put(relsOf(to), own == null ? utf8(RELS_HEAD + rels + RELS_END)
                        : insertBefore(own, RELS_END, rels));
                changed = true;
            }
        }
        if (!changed) {
            return carried;
        }
        out.put(CT, insertBefore(out.get(CT), "</Types>", types));
        return zip(out);
    }

    /// Whether the comment authors part the source presentation relates to by `type` is in
    /// the written package with the same bytes, so ids naming its authors still name them.
    private static boolean authorsCarried(Map<String, byte[]> src, Map<String, byte[]> out,
            String srcMain, String type) {
        String p = related(src, srcMain, type);
        if (p == null) {
            return false;
        }
        byte[] want = src.get(p);
        for (byte[] v : out.values()) {
            if (java.util.Arrays.equals(v, want)) {
                return true;
            }
        }
        return false;
    }

    /// Whether the body placeholder of a notes page holds any text, or the page is not
    /// spelled in a way this can tell (then it is taken to hold some).
    private static boolean notesBodyHasText(String notes) {
        if (notes.indexOf("<p:sp>") < 0 && notes.indexOf("<p:sp ") < 0) {
            return notes.indexOf("type=\"body\"") >= 0;
        }
        int at = notes.indexOf("type=\"body\"");
        while (at >= 0) {
            int end = notes.indexOf("</p:sp>", at);
            if (end < 0) {
                return true;
            }
            String body = notes.substring(at, end);
            if (body.indexOf("<a:t>") >= 0 || body.indexOf("<a:t ") >= 0) {
                return true;
            }
            at = notes.indexOf("type=\"body\"", end);
        }
        return false;
    }

}
