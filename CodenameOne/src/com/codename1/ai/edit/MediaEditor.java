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

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtListener;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtRenderer;
import com.codename1.art.ArtView;
import com.codename1.art.RasterNode;
import com.codename1.io.Log;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A ready-made photo and video editor over an `EditSession`: the canvas, undo and redo,
/// panels for adjustments, filters (with previews), crop and rotation, text and AI tools,
/// a prompt bar that hands requests to an `EditAgent`, and a scrubber for documents with
/// video clips.
///
/// ```java
/// Image photo = Image.createImage(480, 320, 0xff3366cc);
/// EditSession session = EditSession.forImage(photo);
/// MediaEditor editor = new MediaEditor(session);
/// editor.setAgent(EditAgent.create(LlmClient.system()));
/// Form form = new Form("Edit", new BorderLayout());
/// form.add(BorderLayout.CENTER, editor);
/// form.show();
/// ```
///
/// Every control goes through the session's operations, so what a person does and what the
/// agent does land in the same undo history. Styles: `MediaEditor`, `MediaEditorBar`,
/// `MediaEditorTool`, `MediaEditorToolSelected`, `MediaEditorPanel`, `MediaEditorLabel` and
/// `MediaEditorPrompt`.
public class MediaEditor extends Container implements ArtListener {
    /// The panels, in the order of the tab bar.
    private static final String[] PANELS = {"Adjust", "Filters", "Crop", "Text", "AI"};
    private static final char[] PANEL_ICONS = {FontImage.MATERIAL_TUNE, FontImage.MATERIAL_FILTER,
        FontImage.MATERIAL_CROP, FontImage.MATERIAL_TEXT_FIELDS, FontImage.MATERIAL_AUTO_AWESOME};

    private final EditSession session;
    private final ArtView view;
    // The panel never takes more than a third of the screen, so the canvas stays the subject.
    private final Container panel = new Container(new BorderLayout()) {
        @Override
        protected Dimension calcPreferredSize() {
            Dimension d = super.calcPreferredSize();
            d.setHeight(Math.min(d.getHeight(), Display.getInstance().getDisplayHeight() / 3));
            return d;
        }
    };
    private final Container tabs = new Container(new GridLayout(1, PANELS.length));
    private final Container south = new Container(BoxLayout.y());
    private final TextField prompt = new TextField("", "Describe an edit", 20, TextField.ANY);
    private final Container promptRow = new Container(new BorderLayout());
    private final Slider scrubber = new Slider();
    private final Button undoButton = new Button("", "MediaEditorTool");
    private final Button redoButton = new Button("", "MediaEditorTool");
    private final Map<String, Slider> adjustSliders = new LinkedHashMap<String, Slider>();
    private EditAgent agent;
    private int current = -1;
    private boolean busy;

    /// Creates an editor for `session`.
    ///
    /// #### Parameters
    ///
    /// - `session`: what to edit
    public MediaEditor(EditSession session) {
        super(new BorderLayout());
        setUIID("MediaEditor");
        this.session = session;
        view = new ArtView(session.getModel());

        Container top = new Container(new BorderLayout());
        top.setUIID("MediaEditorBar");
        FontImage.setMaterialIcon(undoButton, FontImage.MATERIAL_UNDO);
        FontImage.setMaterialIcon(redoButton, FontImage.MATERIAL_REDO);
        undoButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                // A running request is one undo group; undoing into it would split it.
                if (!getModel().isGroupOpen()) {
                    getModel().undo();
                }
            }
        });
        redoButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (!getModel().isGroupOpen()) {
                    getModel().redo();
                }
            }
        });
        Button fit = new Button("", "MediaEditorTool");
        FontImage.setMaterialIcon(fit, FontImage.MATERIAL_ZOOM_OUT_MAP);
        fit.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                view.fit();
            }
        });
        top.add(BorderLayout.WEST, FlowLayout.encloseIn(undoButton, redoButton));
        top.add(BorderLayout.EAST, fit);

        panel.setUIID("MediaEditorPanel");
        tabs.setUIID("MediaEditorBar");
        for (int i = 0; i < PANELS.length; i++) {
            final int index = i;
            Button b = new Button(PANELS[i], "MediaEditorTool");
            FontImage.setMaterialIcon(b, PANEL_ICONS[i]);
            b.setTextPosition(BOTTOM);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    showPanel(index);
                }
            });
            tabs.add(b);
        }

        prompt.setUIID("MediaEditorPrompt");
        Button send = new Button("", "MediaEditorTool");
        FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND);
        ActionListener submit = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                submitPrompt();
            }
        };
        send.addActionListener(submit);
        prompt.addActionListener(submit);
        promptRow.add(BorderLayout.CENTER, prompt).add(BorderLayout.EAST, send);
        promptRow.setVisible(false);
        promptRow.setHidden(true);

        scrubber.setEditable(true);
        scrubber.setMinValue(0);
        scrubber.setUIID("Slider");
        scrubber.addDataChangedListener(new com.codename1.ui.events.DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                seek(scrubber.getProgress());
            }
        });

        south.add(scrubber).add(panel).add(tabs).add(promptRow);
        add(BorderLayout.NORTH, top);
        add(BorderLayout.CENTER, view);
        add(BorderLayout.SOUTH, south);
        updateTimeline();
        showPanel(0);
        updateUndo();
    }

    /// The session being edited.
    public EditSession getSession() {
        return session;
    }

    /// The canvas.
    public ArtView getView() {
        return view;
    }

    private ArtModel getModel() {
        return session.getModel();
    }

    /// Sets the agent behind the prompt bar; null hides the bar.
    ///
    /// #### Parameters
    ///
    /// - `agent`: for example `EditAgent.create(LlmClient.system())`
    public void setAgent(EditAgent agent) {
        this.agent = agent;
        promptRow.setVisible(agent != null);
        promptRow.setHidden(agent == null);
        revalidateLater();
    }

    /// The agent behind the prompt bar, or null.
    public EditAgent getAgent() {
        return agent;
    }

    /// Hands `text` to the agent, as the prompt bar does.
    ///
    /// #### Parameters
    ///
    /// - `text`: the request
    ///
    /// #### Returns
    ///
    /// the result of the edit
    public AsyncResource<EditResult> runPrompt(String text) {
        if (agent == null) {
            throw new IllegalStateException("No agent is set");
        }
        busy = true;
        updateUndo();
        prompt.setEnabled(false);
        AsyncResource<EditResult> r = agent.edit(session, text);
        r.ready(new SuccessCallback<EditResult>() {
            @Override
            public void onSucess(EditResult res) {
                done();
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                Log.e(t);
                done();
            }
        });
        return r;
    }

    private void done() {
        busy = false;
        updateUndo();
        prompt.setEnabled(true);
        refreshPanel();
    }

    private void submitPrompt() {
        String text = prompt.getText();
        if (busy || text == null || text.trim().length() == 0) {
            return;
        }
        prompt.setText("");
        runPrompt(text.trim());
    }

    /// Runs an operation, as the panels do.
    ///
    /// #### Parameters
    ///
    /// - `name`: the operation
    /// - `args`: its arguments, as name and value pairs
    public AsyncResource<String> run(String name, Object... args) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            m.put(String.valueOf(args[i]), args[i + 1]);
        }
        AsyncResource<String> r = session.execute(name, new EditArguments(m));
        r.except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                Log.p("MediaEditor: " + name + " failed: " + EditSession.message(t));
            }
        });
        return r;
    }

    /// Shows one of the panels: 0 adjust, 1 filters, 2 crop, 3 text, 4 AI.
    ///
    /// #### Parameters
    ///
    /// - `index`: the panel
    public void showPanel(int index) {
        current = index;
        for (int i = 0; i < tabs.getComponentCount(); i++) {
            tabs.getComponentAt(i).setUIID(i == index ? "MediaEditorToolSelected" : "MediaEditorTool");
        }
        refreshPanel();
    }

    private void refreshPanel() {
        panel.removeAll();
        Container c;
        switch (current) {
            case 1:
                c = filtersPanel();
                break;
            case 2:
                c = cropPanel();
                break;
            case 3:
                c = textPanel();
                break;
            case 4:
                c = aiPanel();
                break;
            default:
                c = adjustPanel();
        }
        panel.add(BorderLayout.CENTER, c);
        revalidateLater();
    }

    private Container adjustPanel() {
        Container c = new Container(BoxLayout.y());
        List<Label> labels = new ArrayList<Label>();
        c.setScrollableY(true);
        adjustSliders.clear();
        for (int i = 0; i < EditOperations.ADJUSTMENTS.length; i++) {
            final String key = EditOperations.ADJUSTMENTS[i];
            if ("gamma".equals(key) || "lightness".equals(key)) {
                continue;
            }
            final Slider s = new Slider();
            s.setEditable(true);
            boolean hue = "hue".equals(key);
            s.setMinValue(hue ? -180 : -100);
            s.setMaxValue(hue ? 180 : 100);
            s.setProgress(0);
            s.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    double v = "hue".equals(key) ? s.getProgress() : s.getProgress() / 100.0;
                    if ("exposure".equals(key)) {
                        v *= 2;
                    }
                    run("adjust", key, Double.valueOf(v));
                }
            });
            adjustSliders.put(key, s);
            Label l = new Label(capitalize(key), "MediaEditorLabel");
            labels.add(l);
            c.add(BorderLayout.centerEastWest(s, null, l));
        }
        int w = 0;
        for (Label l : labels) {
            w = Math.max(w, l.getPreferredW());
        }
        for (Label l : labels) {
            l.setPreferredW(w);
        }
        return c;
    }

    private Container filtersPanel() {
        Container c = new Container(BoxLayout.x());
        c.setScrollableX(true);
        int thumb = Display.getInstance().convertToPixels(14);
        for (int i = 0; i < EditOperations.FILTERS.length; i++) {
            final String name = EditOperations.FILTERS[i];
            Button b = new Button(capitalize(name), "MediaEditorTool");
            b.setTextPosition(BOTTOM);
            Image icon = filterPreview(name, thumb);
            if (icon != null) {
                b.setIcon(icon);
            }
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    run("filter", "name", name);
                }
            });
            c.add(b);
        }
        return c;
    }

    /// A small render of the document with a filter applied, or null when it cannot be made.
    ///
    /// #### Parameters
    ///
    /// - `name`: one of `EditOperations.getFilterNames()`
    /// - `size`: the longest side, in pixels
    public Image filterPreview(String name, int size) {
        ArtDocument doc = session.getDocument();
        if (doc.getWidth() <= 0 || doc.getHeight() <= 0) {
            return null;
        }
        EditSession copy = new EditSession(doc.copy());
        copy.execute("filter", new EditArguments(singleton("name", name)));
        double scale = size / Math.max(doc.getWidth(), doc.getHeight());
        return ArtRenderer.toImage(copy.getDocument(), scale);
    }

    private Container cropPanel() {
        Container c = new Container(BoxLayout.x());
        c.setScrollableX(true);
        String[] labels = {"1:1", "4:5", "3:4", "16:9", "9:16"};
        final double[] ratios = {1, 4 / 5.0, 3 / 4.0, 16 / 9.0, 9 / 16.0};
        for (int i = 0; i < labels.length; i++) {
            final double ratio = ratios[i];
            Button b = new Button(labels[i], "MediaEditorTool");
            FontImage.setMaterialIcon(b, FontImage.MATERIAL_CROP);
            b.setTextPosition(BOTTOM);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    cropToRatio(ratio);
                }
            });
            c.add(b);
        }
        c.add(toolButton("Rotate", FontImage.MATERIAL_ROTATE_RIGHT, "rotate_canvas", "degrees", Integer.valueOf(90)));
        c.add(toolButton("Flip", FontImage.MATERIAL_FLIP, "flip", "direction", "horizontal"));
        c.add(toolButton("Flip V", FontImage.MATERIAL_FLIP, "flip", "direction", "vertical"));
        return c;
    }

    /// Crops the canvas to the largest centered rectangle of the given aspect ratio.
    ///
    /// #### Parameters
    ///
    /// - `ratio`: width divided by height
    public void cropToRatio(double ratio) {
        ArtDocument doc = session.getDocument();
        double w = doc.getWidth();
        double h = doc.getHeight();
        double cw = w;
        double ch = w / ratio;
        if (ch > h) {
            ch = h;
            cw = h * ratio;
        }
        run("crop", "x", Double.valueOf((w - cw) / 2), "y", Double.valueOf((h - ch) / 2),
                "width", Double.valueOf(cw), "height", Double.valueOf(ch));
    }

    private Button toolButton(String label, char icon, final String op, final String key, final Object value) {
        Button b = new Button(label, "MediaEditorTool");
        FontImage.setMaterialIcon(b, icon);
        b.setTextPosition(BOTTOM);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                run(op, key, value);
            }
        });
        return b;
    }

    private Container textPanel() {
        final TextField text = new TextField("", "Text", 20, TextField.ANY);
        Button add = new Button("Add", "MediaEditorTool");
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ADD);
        add.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String t = text.getText();
                if (t == null || t.length() == 0) {
                    return;
                }
                ArtDocument doc = session.getDocument();
                double size = Math.max(12, doc.getHeight() / 12);
                run("add_text", "text", t, "x", Double.valueOf(doc.getWidth() * 0.08),
                        "y", Double.valueOf(doc.getHeight() * 0.8 - size), "size", Double.valueOf(size),
                        "color", "#ffffff", "shadow", Boolean.TRUE);
                text.setText("");
            }
        });
        return BorderLayout.centerEastWest(text, add, null);
    }

    private Container aiPanel() {
        Container c = new Container(BoxLayout.x());
        c.setScrollableX(true);
        Button cut = new Button("Remove background", "MediaEditorTool");
        FontImage.setMaterialIcon(cut, FontImage.MATERIAL_CONTENT_CUT);
        cut.setTextPosition(BOTTOM);
        cut.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                ArtNode target = imageLayer();
                if (target != null) {
                    run("remove_background", "id", target.getId());
                }
            }
        });
        c.add(cut);
        String[] looks = {"Auto enhance", "Make it pop", "Film look"};
        final String[] prompts = {"Improve exposure, contrast and color naturally",
            "Make the colors vivid and the image punchy", "Give it a warm, faded analog film look"};
        for (int i = 0; i < looks.length; i++) {
            final String p = prompts[i];
            Button b = new Button(looks[i], "MediaEditorTool");
            FontImage.setMaterialIcon(b, FontImage.MATERIAL_AUTO_AWESOME);
            b.setTextPosition(BOTTOM);
            b.setEnabled(agent != null);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    if (agent != null && !busy) {
                        runPrompt(p);
                    }
                }
            });
            c.add(b);
        }
        return c;
    }

    /// The selected image layer, else the topmost image layer, or null.
    public ArtNode imageLayer() {
        ArtNode sel = getModel().getSelected();
        if (sel instanceof RasterNode) {
            return sel;
        }
        List<ArtNode> kids = session.getDocument().getRoot().getChildren();
        for (int i = kids.size() - 1; i >= 0; i--) {
            if (kids.get(i) instanceof RasterNode) {
                return kids.get(i);
            }
        }
        return null;
    }

    private void updateTimeline() {
        long d = VideoClips.duration(session.getDocument());
        boolean video = d > 0;
        scrubber.setVisible(video);
        scrubber.setHidden(!video);
        if (video) {
            scrubber.setMaxValue((int) Math.min(Integer.MAX_VALUE, d));
        }
    }

    /// Shows the document at a timeline position.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the position
    public void seek(long millis) {
        try {
            VideoExporter.seek(session.getDocument(), millis);
            view.invalidateCache();
            view.repaint();
        } catch (IOException e) {
            Log.e(e);
        }
    }

    private void updateUndo() {
        undoButton.setEnabled(!busy && getModel().canUndo());
        redoButton.setEnabled(!busy && getModel().canRedo());
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        getModel().addArtListener(this);
    }

    @Override
    protected void deinitialize() {
        getModel().removeArtListener(this);
        super.deinitialize();
    }

    @Override
    public void artChanged(ArtModel model, boolean contentChanged) {
        updateUndo();
        if (contentChanged) {
            updateTimeline();
            if (current == 1 && !busy) {
                refreshPanel();
            }
        }
    }

    private static Map<String, Object> singleton(String k, Object v) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put(k, v);
        return m;
    }

    private static String capitalize(String s) {
        return s.length() == 0 ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /// The names of the panels, for tests and custom tab bars.
    public static List<String> getPanelNames() {
        List<String> l = new ArrayList<String>();
        for (String p : PANELS) {
            l.add(p);
        }
        return l;
    }
}
