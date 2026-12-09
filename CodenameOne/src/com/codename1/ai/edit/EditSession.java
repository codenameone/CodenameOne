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
package com.codename1.ai.edit;

import com.codename1.ai.ImageGenerator;
import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.art.ArtDocument;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.RasterNode;
import com.codename1.art.TextNode;
import com.codename1.art.effects.Effect;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A photo, design or video being edited, and the operations that can edit it.
///
/// The document is an `ArtDocument` held by an `ArtModel`, so every edit is undoable and an
/// `ArtView` or `ArtEditor` shows it live. Video clips are `RasterNode`s carrying timing
/// (`VideoClips`), exported by `VideoExporter`.
///
/// ```java
/// Image photo = Image.createImage(480, 320, 0xff3366cc);
/// EditSession session = EditSession.forImage(photo);
/// session.runScript("adjust brightness=0.1\nfilter name=warm");
/// EditAgent.create(LlmClient.system()).edit(session, "make it look like film");
/// ```
///
/// The operations are those of `EditOperations.standard()`; add your own with
/// `addOperation` and both the agent and scripts can use them.
public final class EditSession {
    private final ArtModel model;
    private final List<EditOperation> operations = new ArrayList<EditOperation>();
    private ImageGenerator imageGenerator;

    /// Edits the document of `model`.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document with its undo history
    public EditSession(ArtModel model) {
        if (model == null) {
            throw new IllegalArgumentException("model is required");
        }
        this.model = model;
        operations.addAll(EditOperations.standard());
    }

    /// Edits `doc`.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    public EditSession(ArtDocument doc) {
        this(new ArtModel(doc));
    }

    /// A session over a single photo: a canvas of the image's size holding one image layer.
    ///
    /// #### Parameters
    ///
    /// - `photo`: the photo
    public static EditSession forImage(com.codename1.ui.Image photo) {
        int w = photo.getWidth();
        int h = photo.getHeight();
        ArtDocument doc = new ArtDocument(w, h);
        RasterNode layer = new RasterNode(new com.codename1.art.Raster(0, 0, w, h, photo.getRGB()));
        layer.setName("photo");
        doc.getRoot().add(layer);
        return new EditSession(doc);
    }

    /// Adds a layer on top of the canvas and selects it. Unlike `ArtModel.add` it never goes
    /// into the selected group: operations place layers in document units, which a group's
    /// transform would move and scale.
    ///
    /// #### Parameters
    ///
    /// - `n`: the new layer
    public void addLayer(ArtNode n) {
        model.insert(null, -1, n);
        model.select(n, false);
    }

    /// The model: document, undo and selection.
    public ArtModel getModel() {
        return model;
    }

    /// The document.
    public ArtDocument getDocument() {
        return model.getDocument();
    }

    /// The operations offered to agents and scripts.
    public List<EditOperation> getOperations() {
        return Collections.unmodifiableList(operations);
    }

    /// Adds an operation, replacing one with the same name.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation
    public void addOperation(EditOperation op) {
        removeOperation(op.getName());
        operations.add(op);
    }

    /// Removes an operation, so agents and scripts can no longer use it.
    ///
    /// #### Parameters
    ///
    /// - `name`: its name
    public void removeOperation(String name) {
        for (int i = operations.size() - 1; i >= 0; i--) {
            if (operations.get(i).getName().equals(name)) {
                operations.remove(i);
            }
        }
    }

    /// The operation called `name`, or null.
    ///
    /// #### Parameters
    ///
    /// - `name`: its name
    public EditOperation findOperation(String name) {
        for (EditOperation op : operations) {
            if (op.getName().equals(name)) {
                return op;
            }
        }
        return null;
    }

    /// The generator `generate_image` uses; null removes that operation's ability.
    ///
    /// #### Parameters
    ///
    /// - `generator`: for example `ImageGenerator.onDevice()`
    public void setImageGenerator(ImageGenerator generator) {
        this.imageGenerator = generator;
    }

    /// The generator `generate_image` uses, or null.
    public ImageGenerator getImageGenerator() {
        return imageGenerator;
    }

    /// Runs one operation.
    ///
    /// #### Parameters
    ///
    /// - `name`: the operation
    /// - `args`: its arguments
    ///
    /// #### Returns
    ///
    /// its result; an error when it is unknown or fails
    public AsyncResource<String> execute(String name, EditArguments args) {
        EditOperation op = findOperation(name);
        if (op == null) {
            return failed(new IllegalArgumentException("Unknown operation: " + name));
        }
        try {
            AsyncResource<String> r = op.getHandler().apply(this, args == null ? new EditArguments(null) : args);
            return r == null ? done("ok") : r;
        } catch (Throwable t) {
            return failed(t);
        }
    }

    /// The operations as `Tool`s whose handlers run them, for `MCPServer.addTool` or any code
    /// that calls `Tool.invoke`. A handler may be called from any thread: the operation runs
    /// on the EDT and the caller waits for it.
    ///
    /// ```java
    /// EditSession session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc));
    /// MCPServer server = new MCPServer();
    /// for (Tool t : session.toTools()) {
    ///     server.addTool(t);
    /// }
    /// ```
    public List<Tool> toTools() {
        List<Tool> out = new ArrayList<Tool>();
        for (final EditOperation op : operations) {
            out.add(new Tool(op.getName(), op.getDescription(), op.toJsonSchema(), new ToolHandler() {
                @Override
                public String invoke(String argumentsJson) {
                    final EditArguments args = new EditArguments(EditJson.parseObject(argumentsJson));
                    final AsyncResource<String> r = new AsyncResource<String>();
                    Runnable run = new Runnable() {
                        @Override
                        public void run() {
                            execute(op.getName(), args).ready(new SuccessCallback<String>() {
                                @Override
                                public void onSucess(String v) {
                                    r.complete(v);
                                }
                            }).except(new SuccessCallback<Throwable>() {
                                @Override
                                public void onSucess(Throwable t) {
                                    r.error(t);
                                }
                            });
                        }
                    };
                    if (Display.getInstance().isEdt()) {
                        run.run();
                    } else {
                        Display.getInstance().callSerially(run);
                    }
                    return r.get();
                }
            }));
        }
        return out;
    }

    /// Runs a script as one undoable change. Operations run in order; one that fails is
    /// reported and the rest still run.
    ///
    /// #### Parameters
    ///
    /// - `script`: see `EditScript`
    public AsyncResource<EditResult> runScript(String script) {
        final AsyncResource<EditResult> out = new AsyncResource<EditResult>();
        final List<EditScript.Command> cmds = EditScript.parse(script);
        final List<String> applied = new ArrayList<String>();
        final List<String> errors = new ArrayList<String>();
        model.beginGroup();
        runCommands(cmds, 0, applied, errors, new Runnable() {
            @Override
            public void run() {
                model.endGroup();
                out.complete(new EditResult("", applied, errors));
            }
        });
        return out;
    }

    void runCommands(final List<EditScript.Command> cmds, final int index, final List<String> applied,
                     final List<String> errors, final Runnable done) {
        if (index >= cmds.size()) {
            done.run();
            return;
        }
        final EditScript.Command c = cmds.get(index);
        final String line = EditScript.format(c.getName(), c.getArguments().asMap());
        execute(c.getName(), c.getArguments()).ready(new SuccessCallback<String>() {
            @Override
            public void onSucess(String r) {
                applied.add(line);
                runCommands(cmds, index + 1, applied, errors, done);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                errors.add(line + " -> " + message(t));
                runCommands(cmds, index + 1, applied, errors, done);
            }
        });
    }

    /// The layer with `id`.
    ///
    /// #### Parameters
    ///
    /// - `id`: its id
    ///
    /// #### Returns
    ///
    /// the node; throws when there is none
    public ArtNode requireNode(String id) {
        ArtNode n = id == null ? null : model.findById(id);
        if (n == null) {
            throw new IllegalArgumentException("No layer with id " + id + "; call list_layers");
        }
        return n;
    }

    /// The document as compact text for a model: the canvas size and one line per layer with
    /// its id, kind, bounds, opacity, effects and clip timing.
    public String describe() {
        ArtDocument doc = getDocument();
        StringBuilder b = new StringBuilder();
        b.append("canvas width=").append(num(doc.getWidth())).append(" height=").append(num(doc.getHeight()));
        if (VideoClips.duration(doc) > 0) {
            b.append(" duration_ms=").append(VideoClips.duration(doc));
        }
        b.append('\n');
        describe(doc.getRoot(), 0, b);
        return b.toString();
    }

    private void describe(GroupNode g, int depth, StringBuilder b) {
        List<ArtNode> kids = g.getChildren();
        for (int i = kids.size() - 1; i >= 0; i--) {
            ArtNode n = kids.get(i);
            for (int d = 0; d < depth; d++) {
                b.append("  ");
            }
            b.append("layer id=").append(n.getId()).append(" kind=").append(kind(n));
            if (n.getName() != null && n.getName().length() > 0) {
                b.append(" name=").append(EditJson.quote(n.getName()));
            }
            double[] r = n.getBounds();
            if (r != null) {
                b.append(" x=").append(num(r[0])).append(" y=").append(num(r[1])).append(" width=")
                        .append(num(r[2])).append(" height=").append(num(r[3]));
            }
            if (n.getOpacity() < 1f) {
                b.append(" opacity=").append(num(n.getOpacity()));
            }
            if (VideoClips.isClip(n) ? VideoClips.isHidden(n) : !n.isVisible()) {
                b.append(" hidden");
            }
            if (n instanceof TextNode) {
                b.append(" text=").append(EditJson.quote(((TextNode) n).getText()));
            }
            List<Effect> fx = n.getEffects();
            if (!fx.isEmpty()) {
                b.append(" effects=");
                for (int e = 0; e < fx.size(); e++) {
                    if (e > 0) {
                        b.append(',');
                    }
                    b.append(fx.get(e).getKind());
                }
            }
            if (VideoClips.isClip(n)) {
                b.append(" clip_start_ms=").append(VideoClips.getStart(n)).append(" clip_in_ms=")
                        .append(VideoClips.getIn(n)).append(" clip_out_ms=").append(VideoClips.getOut(n));
            }
            b.append('\n');
            if (n instanceof GroupNode) {
                describe((GroupNode) n, depth + 1, b);
            }
        }
    }

    private static String kind(ArtNode n) {
        if (VideoClips.isClip(n)) {
            return "video";
        }
        if (n instanceof RasterNode) {
            return "image";
        }
        if (n instanceof TextNode) {
            return "text";
        }
        if (n instanceof GroupNode) {
            return "group";
        }
        if (n instanceof com.codename1.art.AdjustmentNode) {
            return "adjustment";
        }
        return "shape";
    }

    static String num(double d) {
        if (d == Math.floor(d) && Math.abs(d) < 1e12) {
            return String.valueOf((long) d);
        }
        return String.valueOf(Math.round(d * 100) / 100.0);
    }

    static String message(Throwable t) {
        return t.getMessage() == null ? t.getClass().getName() : t.getMessage();
    }

    /// A completed result, for operation handlers.
    ///
    /// #### Parameters
    ///
    /// - `value`: the result
    public static AsyncResource<String> done(String value) {
        AsyncResource<String> r = new AsyncResource<String>();
        r.complete(value);
        return r;
    }

    static <T> AsyncResource<T> failed(Throwable t) {
        AsyncResource<T> r = new AsyncResource<T>();
        r.error(t);
        return r;
    }
}
