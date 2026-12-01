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

package com.codename1.designimport;

import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.ImportNote;
import com.codename1.art.Matrix;
import java.util.ArrayList;
import java.util.List;

/// Runs the import: scope, detect, structure, classify, layout, responsive, style, emit.
///
/// Every run starts from the session's choices and recomputes everything else, so it is
/// deterministic: the same design and the same choices always give the same code.
public final class Pipeline {
    /// The stages in order, as the app and the MCP tools name them.
    public static final java.util.List<String> STAGES = java.util.Collections.unmodifiableList(java.util.Arrays.asList("scope", "detect", "structure", "classify", "layout", "responsive",
        "style", "emit"));

    private Pipeline() {
    }

    /// Runs every stage.
    /// A screen that comes back as one picture is a flattened PSD or a screenshot: the form
    /// would be an image of a UI, which is no UI at all. Say so rather than score it well.
    static void flattened(ImportSession s, DNode root) {
        List<DNode> leaves = new ArrayList<DNode>();
        leaves(root, leaves);
        int pictures = 0;
        double pictureArea = 0;
        for (int i = 0; i < leaves.size(); i++) {
            DNode n = leaves.get(i);
            if (n.rasterize) {
                pictures++;
                pictureArea += n.w * n.h;
            }
        }
        if (!leaves.isEmpty() && pictures * 2 >= leaves.size() && pictureArea >= root.w * root.h * 0.6) {
            s.issue("classify", Issue.Severity.WARNING, root, "flattened",
                    "The design is mostly pictures (" + pictures + " of " + leaves.size()
                    + " layers): it was probably flattened, so the form shows an image of a UI.",
                    "Export the design with its layers (shapes and live text), or import it from the source file.");
        }
    }

    private static void leaves(DNode n, List<DNode> out) {
        if (n.children.isEmpty() || n.rasterize) {
            out.add(n);
            return;
        }
        for (int i = 0; i < n.children.size(); i++) {
            leaves(n.children.get(i), out);
        }
    }

    /// Raises the elements a person marked as converted wrong, with their note.
    static void flagged(ImportSession s, DNode root) {
        for (java.util.Map.Entry<String, ImportSession.Override> e : s.overrides.entrySet()) {
            String note = e.getValue().flag;
            DNode n = note == null ? null : root.find(e.getKey());
            if (n != null) {
                s.issue("review", Issue.Severity.TODO, n, "flagged",
                        "\"" + (n.name == null ? n.id : n.name) + "\" is marked as converted wrong"
                        + (note.length() == 0 ? "." : ": " + note),
                        "Pick what it is (its kind, or a picture of it), or leave it out; clear the mark when it looks right.");
            }
        }
    }

    public static void run(ImportSession s) {
        run(s, "emit");
    }

    /// Runs the stages up to and including `last`.
    public static void run(ImportSession s, String last) {
        s.clearResults();
        int upTo = indexOf(last);
        List<ImportNote> notes = s.getDocument().getNotes();
        for (int i = 0; i < notes.size(); i++) {
            ImportNote n = notes.get(i);
            s.issue("scope", Issue.Severity.WARNING, null, "reader-note:" + i,
                    "The file reader skipped something at " + n.getWhere() + ": " + n.getMessage(), null);
        }
        ScopeStage.autoScope(s);
        s.log("scope: " + s.variants.size() + " variant(s)");
        for (int i = 0; i < s.variants.size(); i++) {
            ImportSession.Variant v = s.variants.get(i);
            ArtNode art = ScopeStage.resolve(s.getDocument(), v.scopeId);
            if (art == null) {
                s.issue("scope", Issue.Severity.WARNING, null, "scope-missing:" + v.scopeId,
                        "No layer with the id or path \"" + v.scopeId + "\"; imported the whole document.",
                        "List the frames with designimport_frames and pick one.");
                art = s.getDocument().getRoot();
            }
            art = ScopeStage.skipSkin(s, art);
            Matrix toDoc = s.getDocument().toDocument(art);
            if (toDoc == null) {
                toDoc = Matrix.IDENTITY;
            }
            if (i == 0) {
                double[] box = art instanceof GroupNode ? ScopeStage.localBox((GroupNode) art) : art.getLocalBounds();
                ScopeStage.Frame f = new ScopeStage.Frame();
                f.w = box == null ? s.getDocument().getWidth() : box[2] * Math.abs(toDoc.getA());
                f.h = box == null ? s.getDocument().getHeight() : box[3] * Math.abs(toDoc.getD());
                ScopeStage.classify(f);
                s.effectiveScale = s.designScale > 0 ? s.designScale : f.scale;
                s.log("scope: " + Text.num(f.w) + "x" + Text.num(f.h) + " design px at "
                        + Text.num(s.effectiveScale) + " px/dp");
            }
            TreeBuilder tb = new TreeBuilder(s);
            v.root = tb.build(art, toDoc);
            v.originX = tb.originX();
            v.originY = tb.originY();
            v.width = v.root.w;
            v.height = v.root.h;
            s.log("detect: " + v.root.count() + " nodes in \"" + v.root.name + "\"");
        }
        if (upTo < 2) {
            return;
        }
        for (int i = 0; i < s.variants.size(); i++) {
            new StructureStage(s).run(s.variants.get(i).root);
        }
        if (upTo < 3) {
            return;
        }
        for (int i = 0; i < s.variants.size(); i++) {
            new ClassifyStage(s).run(s.variants.get(i).root);
            flattened(s, s.variants.get(i).root);
            flagged(s, s.variants.get(i).root);
        }
        if (upTo < 4) {
            return;
        }
        for (int i = 0; i < s.variants.size(); i++) {
            new LayoutStage(s).run(s.variants.get(i).root);
            LayoutStage.markOverlays(s, s.variants.get(i).root);
        }
        if (upTo < 5) {
            return;
        }
        new ResponsiveStage(s).run();
        if (upTo < 6) {
            return;
        }
        String cls = s.effectiveClassName();
        String stem = cls.endsWith("Form") ? cls.substring(0, cls.length() - 4) : cls;
        StyleStage style = new StyleStage(s);
        for (int i = 0; i < s.variants.size(); i++) {
            style.run(s.variants.get(i).root, stem);
        }
        Assets assets = new Assets(s);
        for (int i = 0; i < s.variants.size(); i++) {
            assets.run(s.variants.get(i), stem);
        }
        GeneratedCode code = new GeneratedCode();
        code.packageName = s.packageName;
        code.className = cls;
        code.css = style.css();
        code.images.putAll(assets.images);
        s.code = code;
        s.log("style: " + style.rules().size() + " UIIDs, " + assets.images.size() + " images");
        if (upTo < 7) {
            return;
        }
        JavaEmitter java = new JavaEmitter(s);
        code.baseSource = java.base(cls);
        code.userSource = java.user(cls);
        code.fields.putAll(java.fieldTypes());
        code.testSource = new TestEmitter(s).emit(cls, java.fieldTypes());
        s.log("emit: " + cls + " with " + code.fields.size() + " components");
    }

    static int indexOf(String stage) {
        for (int i = 0; i < STAGES.size(); i++) {
            if (STAGES.get(i).equals(stage)) {
                return i;
            }
        }
        return STAGES.size() - 1;
    }
}
