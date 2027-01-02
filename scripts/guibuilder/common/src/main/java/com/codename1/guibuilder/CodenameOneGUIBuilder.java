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

package com.codename1.guibuilder;

import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.components.ToastBar;
import com.codename1.guibuilder.model.GuiDocument;
import com.codename1.guibuilder.project.ProjectBinding;
import com.codename1.guibuilder.project.ProjectIO;
import com.codename1.guibuilder.ui.ComponentPreviewFactory;
import com.codename1.guibuilder.ui.DragGuideOverlay;
import com.codename1.guibuilder.ui.GuidedLayoutSupport;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.mcp.MCP;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Font;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.Tabs;
import com.codename1.ui.TextField;
import com.codename1.ui.TextArea;
import com.codename1.ui.Toolbar;
import com.codename1.ui.TooltipManager;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.FocusListener;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.accessibility.AccessibilityGrouping;
import com.codename1.ui.accessibility.AccessibilityLiveRegion;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.css.CSSThemeCompiler;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.MutableResource;
import com.codename1.ui.util.Resources;
import com.codename1.xml.Element;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.codename1.annotations.buildhints.*;

@Build(nativeTheme = ThemeMode.MODERN)
@DesktopBuild(height = 900, interactiveScrollbars = Toggle.ON, themeMode = "native", titleBar = DesktopTitleBar.NATIVE, width = 1440)
public class CodenameOneGUIBuilder extends Lifecycle {
    private static CodenameOneGUIBuilder active;
    private ProjectBinding binding;
    private List<String> guiFiles = new ArrayList<>();
    private GuiDocument document;
    private Form workspace;
    private Container formsPanel;
    private Container hierarchyPanel;
    private Container canvasHost;
    private Container canvasOverlayHost;
    private Container inspectorHost;
    private Label status;
    private String paletteFilter = "";
    private Map<Element, String> javaNames = new LinkedHashMap<>();
    private String clipboardXml;
    private boolean darkMode;
    private String canvasMode = "phonePortrait";
    private Element dropGuideTarget;
    private Hashtable projectTheme;
    /// The look and feel of the design canvas. The preview hierarchy owns it so the project theme
    /// and the builder's own chrome can coexist; they cannot share the global UIManager.
    private UIManager previewUIManager = UIManager.createInstance();
    /// The device surface the canvas UIManager is attached to, so a new one can replace it.
    private Container deviceSurface;
    private int themeApplyCount;
    private Hashtable builderTheme;
    /** The root attributes the generated source applies to the Form rather than its content pane. */
    private static final Set<String> ROOT_SURFACE_ATTRIBUTES =
            new LinkedHashSet<>(Arrays.asList("enabled", "visible", "rtl"));

    /** The canvas layer carrying the Form or Dialog UIID, or null for a Container root. */
    private Container formSurfacePreview;

    private Component previewRoot;
    private Component formToolbarPreview;
    private Label formTitlePreview;
    private DragGuideOverlay dragGuideOverlay;
    private Container selectionActions;
    private final LinkedHashSet<Element> selectedElements = new LinkedHashSet<>();
    private Component boxDropSpacer;
    private Element boxDropTargetElement;
    private Container boxDropParent;
    private int boxDropIndex = -1;
    private int inspectorTabIndex;
    private boolean refreshPending;
    private TextField inlineEditor;
    private Component inlineEditorSource;
    private Container inlineEditorParent;
    private Element inlineEditorTarget;
    private String inlineEditorAttribute;
    private boolean finishingInlineEditor;
    private DropPlan activeDropPlan;
    private CodeEditor activeCodeEditor;
    /** Reopens whichever editor was on screen after the canvas is rebuilt; null when none is. */
    private Runnable activeEditorReopen;
    private boolean reopeningEditor;
    /**
     * Live mirror of the open editor's text, and the text it last agreed with on disk. A canvas
     * rebuild destroys the editor component, so without a mirror the reopen re-read the file and
     * every unsaved keystroke vanished the moment the user dropped, deleted or undid anything.
     * The pair also answers whether the buffer is dirty, which is what Close has to know.
     */
    private String editorBuffer;
    private String editorBufferOnDisk;
    /** Which pane the shared buffer belongs to: "source", "model", "css" or null when none is open. */
    private String editorBufferKind;
    private String lastObservedCss;
    private com.codename1.ui.util.UITimer cssLiveTimer;
    private int cssEditRevision;
    private Element designerDraggedElement;
    private GuiDocument designerDragDocument;
    private String designerPaletteType;
    private Component designerDragSource;
    private Runnable designerSuppressAction;
    private int designerPressX;
    private int designerPressY;
    private int designerGrabOffsetX;
    private int designerGrabOffsetY;
    private boolean designerDragArmed;
    private boolean designerDragActive;
    private Element guidedResizeElement;
    private Component guidedResizeSource;
    private int guidedResizeEdges;
    private int guidedResizePressX;
    private int guidedResizePressY;
    private int guidedResizeStartX;
    private int guidedResizeStartY;
    private int guidedResizeStartW;
    private int guidedResizeStartH;
    private boolean guidedResizeArmed;
    private boolean guidedResizeActive;
    private Component designerCursorComponent;
    private ResizePlan activeResizePlan;
    private GuiBuilderMcpController mcpController;
    private String lastDragJournalSignature;

    @Override
    public void init(Object context) {
        // cn1-rule: JoinsAfterTelling - nothing that starting the parent does asks for the active builder
        super.init(context);
        active = this;
        Resources global = Resources.getGlobalResources();
        String[] themeNames = global == null ? new String[0] : global.getThemeResourceNames();
        builderTheme = themeNames.length == 0 ? new Hashtable() : global.getTheme(themeNames[0]);
        Display.getInstance().setProperty("GUIBuilderDesignMode", "true");
        Display.getInstance().setDragStartPercentage(1);
        binding = ProjectIO.loadBinding();
        String requestedDarkMode = System.getProperty("guibuilder.darkMode");
        darkMode = requestedDarkMode == null
                ? Preferences.get("guibuilder.darkMode", Boolean.TRUE.equals(Display.getInstance().isDarkMode()))
                : Boolean.parseBoolean(requestedDarkMode);
        Display.getInstance().setDarkMode(Boolean.valueOf(darkMode));
        Log.bindCrashProtection(false);
    }

    @Override
    public void runApp() {
        Toolbar.setGlobalToolbar(true);
        TooltipManager.enableTooltips();
        if (binding == null) {
            showUnboundState();
            return;
        }
        guiFiles = ProjectIO.findGuiFiles(binding.guiDir());
        String requestedCanvasMode = System.getProperty("guibuilder.canvasMode");
        if (requestedCanvasMode != null && requestedCanvasMode.length() > 0) canvasMode = requestedCanvasMode;
        workspace = new Form("Codename One GUI Builder", new BorderLayout()) {
            @Override
            public void pointerHover(int[] x, int[] y) {
                if (x != null && y != null && x.length > 0 && y.length > 0) {
                    updateDesignerHoverCursor(x[0], y[0]);
                }
                super.pointerHover(x, y);
            }
        };
        workspace.setName("GUIBuilderWorkspace");
        workspace.setEnableCursors(true);
        workspace.getSemantics().setIdentifier("guibuilder.workspace")
                .setPaneTitle("Codename One GUI Builder").setGrouping(AccessibilityGrouping.GROUP);
        workspace.getToolbar().setTitleCentered(false);
        installToolbar(workspace.getToolbar());
        workspace.add(BorderLayout.CENTER, buildWorkspace());
        status = new Label("Ready", "BuilderStatus");
        status.getSemantics().setIdentifier("guibuilder.status").setLabel("GUI Builder status")
                .setLiveRegion(AccessibilityLiveRegion.POLITE);
        workspace.add(BorderLayout.SOUTH, status);
        workspace.show();
        installDragGuideOverlay();
        if (!guiFiles.isEmpty()) {
            String initial = resolveInitialForm();
            openForm(initial == null ? guiFiles.get(0) : initial);
            String initialSelection = System.getProperty("guibuilder.initialSelection");
            if (initialSelection != null && initialSelection.length() > 0) {
                String[] names = initialSelection.split(",");
                for (int i = 0; i < names.length; i++) {
                    Element element = findElementNamed(document, names[i].trim());
                    if (element != null) selectElement(element, i > 0, "startup");
                }
            }
            if ("css".equals(System.getProperty("guibuilder.openEditor"))) {
                Display.getInstance().callSerially(this::openCss);
            } else if ("java".equals(System.getProperty("guibuilder.openEditor"))) {
                Display.getInstance().callSerially(this::openCompanionSource);
            }
        } else {
            showEmptyProject();
        }
        installWorkspacePointerRouting();
        configureMcp();
    }

    private void configureMcp() {
        mcpController = new GuiBuilderMcpController(this);
        mcpController.register();
        recordAction("mcp_ready", "socketSupported", Boolean.valueOf(MCP.isSocketSupported()));
        String requestedPort = System.getProperty("guibuilder.mcp.port");
        if (requestedPort == null || requestedPort.trim().length() == 0 || MCP.isRunning()) return;
        try {
            int port = Integer.parseInt(requestedPort.trim());
            if (port < 1 || port > 65535) throw new NumberFormatException("port out of range");
            MCP.startSocketServer(port);
            recordAction("mcp_starting", "port", Integer.valueOf(port));
            setStatus("MCP starting on 127.0.0.1:" + port);
            final int checkedPort = port;
            new com.codename1.ui.util.UITimer(() -> {
                if (MCP.isRunning()) {
                    recordAction("mcp_started", "port", Integer.valueOf(checkedPort));
                    setStatus("Ready • MCP listening on 127.0.0.1:" + checkedPort);
                } else {
                    recordAction("mcp_error", "message", "Unable to bind 127.0.0.1:" + checkedPort);
                    setStatus("MCP unavailable • port " + checkedPort + " is already in use");
                }
            }).schedule(700, false, workspace);
        } catch (Throwable ex) {
            Log.e(ex);
            recordAction("mcp_error", "message", ex.getMessage());
            setStatus("MCP unavailable • " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
        }
    }

    /** Form initialization may transfer pointer listeners to an owning form. Install the
     * designer's capture routing only after show(), when this is definitively the active form. */
    private void installWorkspacePointerRouting() {
        workspace.addPointerPressedListener(e -> handleDesignerPointerPressed(e.getX(), e.getY(), additiveSelection(e)));
        workspace.addPointerDraggedListener(e -> {
            if (guidedResizeArmed) updateGuidedResize(e.getX(), e.getY());
            else updateDesignerDrag(e.getX(), e.getY());
        });
        workspace.addPointerReleasedListener(e -> {
            if (guidedResizeArmed) finishGuidedResize(e.getX(), e.getY());
            else finishDesignerDrag(e.getX(), e.getY());
        });
    }

    void handleDesignerPointerPressed(int x, int y) {
        handleDesignerPointerPressed(x, y, false);
    }

    void handleDesignerPointerPressed(int x, int y, boolean additive) {
        if (selectionActions != null && selectionActions.isVisible()
                && x >= selectionActions.getAbsoluteX() && x <= selectionActions.getAbsoluteX() + selectionActions.getWidth()
                && y >= selectionActions.getAbsoluteY() && y <= selectionActions.getAbsoluteY() + selectionActions.getHeight()) return;
        TextField editor = inlineEditor;
        if (editor != null && (x < editor.getAbsoluteX() || x > editor.getAbsoluteX() + editor.getWidth()
                || y < editor.getAbsoluteY() || y > editor.getAbsoluteY() + editor.getHeight())) {
            finishInlineEditor();
        }
        Element hit = null;
        if (inlineEditor == null && canvasHost != null
                && x >= canvasHost.getAbsoluteX() && x <= canvasHost.getAbsoluteX() + canvasHost.getWidth()
                && y >= canvasHost.getAbsoluteY() && y <= canvasHost.getAbsoluteY() + canvasHost.getHeight()) {
            hit = elementAt(canvasHost, x, y);
        }
        boolean duplicateComponentPress = designerDragArmed && hit == designerDraggedElement
                && Math.abs(x - designerPressX) + Math.abs(y - designerPressY) <= 2;
        boolean duplicateResizePress = guidedResizeArmed && hit == guidedResizeElement
                && Math.abs(x - guidedResizePressX) + Math.abs(y - guidedResizePressY) <= 2;
        if (duplicateComponentPress || duplicateResizePress) return;
        if (designerDragArmed || guidedResizeArmed) cancelDesignerDrag();
        if (hit != null && document != null && hit != document.root()
                && (additive || !selectedElements.contains(hit)
                        || (selectedElements.size() > 1 && hit != document.selected()))) {
            selectElement(hit, additive, "canvas");
        }
        // Resize hit-testing must use the component under this press, never the previously
        // selected component. Otherwise an ordinary click on an overlapping neighbor is stolen.
        if (!additive && hit != null && document != null && selectedElements.contains(hit)
                && beginGuidedResize(x, y)) return;
        if (hit != null && document != null && hit != document.root() && selectedElements.contains(hit)) {
            armDesignerDrag(hit, null, componentForElement(canvasHost, hit), x, y, null);
        }
    }

    private static boolean additiveSelection(ActionEvent event) {
        PointerEvent pointer = event == null ? null : event.getPointerEvent();
        return pointer != null && (pointer.isShiftDown() || pointer.isControlDown() || pointer.isMetaDown());
    }

    private void showUnboundState() {
        Form form = new Form("Codename One GUI Builder", new BorderLayout());
        Container empty = new Container(BoxLayout.y());
        empty.setUIID("BuilderWelcome");
        empty.add(new Label("GUI Builder", "BuilderWelcomeTitle"));
        empty.add(new SpanLabel("Open the builder from a Codename One project: mvn cn1:guibuilder in a Maven project, or ./gradlew guibuilder in a Gradle project.", "BuilderWelcomeCopy"));
        form.add(BorderLayout.CENTER, BorderLayout.centerAbsolute(empty));
        form.show();
    }

    private Component buildWorkspace() {
        formsPanel = new Container(BoxLayout.y());
        formsPanel.setUIID("BuilderSidebar");
        formsPanel.setScrollableY(true);
        formsPanel.getSemantics().setIdentifier("guibuilder.forms").setLabel("Project forms")
                .setRole(AccessibilityRole.LIST).setGrouping(AccessibilityGrouping.GROUP);
        hierarchyPanel = new Container(BoxLayout.y());
        hierarchyPanel.setUIID("BuilderSidebar");
        hierarchyPanel.setScrollableY(true);
        hierarchyPanel.getSemantics().setIdentifier("guibuilder.hierarchy").setLabel("Component hierarchy")
                .setRole(AccessibilityRole.TREE).setGrouping(AccessibilityGrouping.GROUP);
        canvasHost = new Container(new BorderLayout());
        canvasHost.setUIID("BuilderCanvasArea");
        canvasHost.getSemantics().setIdentifier("guibuilder.canvas").setLabel("Design canvas")
                .setGrouping(AccessibilityGrouping.GROUP);
        canvasOverlayHost = new Container(new LayeredLayout());
        canvasOverlayHost.setUIID("BuilderCanvasArea");
        canvasOverlayHost.add(canvasHost);
        ((LayeredLayout) canvasOverlayHost.getLayout()).setInsets(canvasHost, "0 0 0 0");
        inspectorHost = new Container(new BorderLayout());
        inspectorHost.setUIID("BuilderInspector");
        inspectorHost.getSemantics().setIdentifier("guibuilder.inspector").setLabel("Inspector")
                .setGrouping(AccessibilityGrouping.GROUP);

        Container left = new Container(new BorderLayout());
        left.setUIID("BuilderSidebar");
        left.add(BorderLayout.NORTH, sectionTitle("PROJECT FORMS"));
        Container leftBody = new Container(new GridLayout(2, 1));
        leftBody.setUIID("BuilderSidebar");
        Tabs projectTabs = new Tabs();
        projectTabs.getSemantics().setIdentifier("guibuilder.projectTabs").setLabel("Project navigation");
        projectTabs.setSwipeActivated(false);
        projectTabs.addTab("Forms", formsPanel);
        projectTabs.addTab("Hierarchy", hierarchyPanel);
        leftBody.add(projectTabs);
        leftBody.add(buildPalette());
        left.add(BorderLayout.CENTER, leftBody);
        refreshForms();

        Container center = new Container(new BorderLayout());
        center.setUIID("BuilderCanvasArea");
        center.setScrollableX(true);
        center.add(BorderLayout.NORTH, buildCanvasToolbar());
        center.add(BorderLayout.CENTER, canvasOverlayHost);

        Container right = new Container(new BorderLayout());
        right.setUIID("BuilderInspector");
        right.add(BorderLayout.NORTH, sectionTitle("INSPECTOR"));
        right.add(BorderLayout.CENTER, inspectorHost);

        SplitPane centerAndInspector = new SplitPane(splitSettings("45%", "72%", "90%"), center, right);
        SplitPane workspaceSplit = new SplitPane(splitSettings("10%", "20%", "40%"), left, centerAndInspector);
        return workspaceSplit;
    }

    private void installDragGuideOverlay() {
        dragGuideOverlay = new DragGuideOverlay();
        canvasOverlayHost.add(dragGuideOverlay);
        ((LayeredLayout) canvasOverlayHost.getLayout()).setInsets(dragGuideOverlay, "0 0 0 0");
        selectionActions = buildSelectionActions();
        selectionActions.setVisible(false);
        canvasOverlayHost.add(selectionActions);
        ((LayeredLayout) canvasOverlayHost.getLayout()).setInsets(selectionActions, "0 auto auto 0");
        canvasOverlayHost.revalidate();
    }

    private Container buildSelectionActions() {
        Container palette = new Container(new GridLayout(1, 9));
        palette.setUIID("BuilderSelectionActions");
        palette.getSemantics().setIdentifier("guibuilder.selectionActions")
                .setLabel("Selected component layout actions").setGrouping(AccessibilityGrouping.GROUP);
        palette.add(selectionAction(FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT,
                "Align left edges to the filled-handle reference component", "alignLeft"));
        palette.add(selectionAction(FontImage.MATERIAL_ALIGN_HORIZONTAL_CENTER,
                "Align horizontal centers to the filled-handle reference component", "alignHCenter"));
        palette.add(selectionAction(FontImage.MATERIAL_ALIGN_HORIZONTAL_RIGHT,
                "Align right edges to the filled-handle reference component", "alignRight"));
        palette.add(selectionAction(FontImage.MATERIAL_ALIGN_VERTICAL_TOP,
                "Align top edges to the filled-handle reference component", "alignTop"));
        palette.add(selectionAction(FontImage.MATERIAL_TEXT_FIELDS,
                "Align text baselines to the filled-handle reference component", "alignBaseline"));
        palette.add(selectionAction(FontImage.MATERIAL_ALIGN_VERTICAL_BOTTOM,
                "Align bottom edges to the filled-handle reference component", "alignBottom"));
        palette.add(selectionAction(FontImage.MATERIAL_WIDTH_FULL,
                "Make every selected component as wide as the filled-handle reference component", "matchWidth"));
        palette.add(selectionAction(FontImage.MATERIAL_HEIGHT,
                "Make every selected component as tall as the filled-handle reference component", "matchHeight"));
        palette.add(selectionAction(FontImage.MATERIAL_LINK_OFF,
                "Disconnect selected components from alignment and size relationships", "disconnect"));
        return palette;
    }

    private Button selectionAction(char icon, String tooltip, String action) {
        Button button = new Button("");
        button.setUIID("BuilderSelectionAction");
        button.setTooltip(tooltip);
        button.setCursor(Component.HAND_CURSOR);
        button.setAlignment(Component.CENTER);
        button.getAllStyles().setAlignment(Component.CENTER);
        button.setMaterialIcon(icon, 3.2f);
        button.getSemantics().setIdentifier("guibuilder.selectionAction." + action).setLabel(tooltip);
        button.addActionListener(e -> applySelectionAction(action));
        return button;
    }

    private void installToolbar(Toolbar toolbar) {
        toolbar.addMaterialCommandToLeftBar("Save", FontImage.MATERIAL_SAVE, e -> save());
        toolbar.addMaterialCommandToLeftBar("Undo", FontImage.MATERIAL_UNDO, e -> undo());
        toolbar.addMaterialCommandToLeftBar("Redo", FontImage.MATERIAL_REDO, e -> redo());
        toolbar.addMaterialCommandToLeftBar("Refresh", FontImage.MATERIAL_REFRESH, e -> refreshProject());
        toolbar.addMaterialCommandToRightBar("CSS", FontImage.MATERIAL_COLOR_LENS, e -> openCss());
        toolbar.addMaterialCommandToRightBar("Code", FontImage.MATERIAL_CODE, e -> openCompanionSource());
    }

    private Component buildCanvasToolbar() {
        Container bar = new Container(new FlowLayout(Component.CENTER));
        bar.setUIID("BuilderCanvasToolbar");
        bar.add(iconButton(FontImage.MATERIAL_STAY_CURRENT_PORTRAIT, "Phone portrait", () -> setCanvasMode("phonePortrait")));
        bar.add(iconButton(FontImage.MATERIAL_STAY_CURRENT_LANDSCAPE, "Phone landscape", () -> setCanvasMode("phoneLandscape")));
        bar.add(iconButton(FontImage.MATERIAL_TABLET, "Tablet portrait", () -> setCanvasMode("tabletPortrait")));
        bar.add(iconButton(FontImage.MATERIAL_DESKTOP_MAC, "Desktop — full canvas", () -> setCanvasMode("desktop")));
        return bar;
    }

    private Component buildPalette() {
        Container palette = new Container(new BorderLayout());
        palette.setUIID("BuilderPalette");
        palette.getSemantics().setIdentifier("guibuilder.palette").setLabel("Component palette")
                .setRole(AccessibilityRole.LIST).setGrouping(AccessibilityGrouping.GROUP);
        TextField search = new TextField("", "Search components");
        search.setUIID("BuilderSearch");
        search.getSemantics().setIdentifier("guibuilder.palette.search").setLabel("Search components")
                .setRole(AccessibilityRole.SEARCH_FIELD);
        search.addDataChangedListener((type, index) -> {
            paletteFilter = search.getText().toLowerCase();
            rebuildPalette(palette);
        });
        // The heading, and the search field in it, are built once and never rebuilt: only the
        // items below are. Rebuilding the heading on each keystroke re-added the search field to a
        // new container while the discarded one still held it, which threw "Component is already
        // contained in Container" on the first character typed -- and tearing the field down while
        // it is being edited also orphans the browser's native text input on the JavaScript port.
        Container heading = new Container(BoxLayout.y());
        heading.add(sectionTitle("COMPONENTS"));
        heading.add(search);
        palette.add(BorderLayout.NORTH, heading);
        Container items = new Container(new GridLayout(5, 2));
        items.setScrollableY(true);
        palette.add(BorderLayout.CENTER, items);
        palette.putClientProperty("items", items);
        rebuildPalette(palette);
        return palette;
    }

    private void rebuildPalette(Container palette) {
        Container items = (Container) palette.getClientProperty("items");
        items.removeAll();
        String[] types = {"Button", "Label", "SpanLabel", "TextField", "TextArea", "CheckBox", "RadioButton", "Slider", "Container", "Tabs"};
        char[] icons = {FontImage.MATERIAL_SMART_BUTTON, FontImage.MATERIAL_TEXT_FIELDS, FontImage.MATERIAL_SUBJECT,
                FontImage.MATERIAL_EDIT, FontImage.MATERIAL_NOTES, FontImage.MATERIAL_CHECK_BOX,
                FontImage.MATERIAL_RADIO_BUTTON_CHECKED, FontImage.MATERIAL_TUNE, FontImage.MATERIAL_VIEW_AGENDA,
                FontImage.MATERIAL_TAB};
        for (int i = 0; i < types.length; i++) {
            String type = types[i];
            if (paletteFilter.length() > 0 && !type.toLowerCase().contains(paletteFilter)) continue;
            Button item = new Button(type, material(icons[i], "BuilderPaletteIcon"));
            item.setUIID("BuilderPaletteItem");
            item.getSemantics().setIdentifier("guibuilder.palette." + type.toLowerCase())
                    .setLabel("Add " + type).setHint("Activate to add, or drag onto the design canvas");
            final boolean[] suppressAction = new boolean[1];
            item.addActionListener(e -> {
                if (suppressAction[0]) {
                    suppressAction[0] = false;
                    return;
                }
                addComponent(type);
            });
            item.addPointerPressedListener(e -> armDesignerDrag(null, type, item, e.getX(), e.getY(),
                    () -> suppressAction[0] = true));
            items.add(item);
        }
        palette.revalidate();
    }

    private void refreshForms() {
        formsPanel.removeAll();
        Button open = null;
        for (String path : guiFiles) {
            String relative = relativeFormName(path);
            String simple = relative.substring(relative.lastIndexOf('.') + 1);
            Button form = new Button(simple, material(FontImage.MATERIAL_INSERT_DRIVE_FILE, "BuilderFormIcon"));
            form.setTooltip(relative);
            form.getSemantics().setIdentifier("guibuilder.form." + relative).setLabel(simple)
                    .setDescription(relative).setRole(AccessibilityRole.LIST_ITEM)
                    .setSelected(Boolean.valueOf(document != null && path.equals(document.path())));
            form.setUIID(document != null && path.equals(document.path()) ? "BuilderFormItemSelected" : "BuilderFormItem");
            form.addActionListener(e -> switchForm(path));
            formsPanel.add(form);
            if (document != null && path.equals(document.path())) open = form;
        }
        formsPanel.revalidate();
        // The open form's row has to be in view: a project with more forms than the list shows
        // opened with its selection cut in half at the fold, or out of sight below it.
        final Button reveal = open;
        if (reveal != null) com.codename1.ui.CN.callSerially(() -> formsPanel.scrollComponentToVisible(reveal));
    }

    private void switchForm(String path) {
        cancelDesignerDrag();
        // Opening another form tears the editor pane down, and its buffer is the only copy of an
        // unsaved edit. The document itself can be perfectly clean while the source, CSS or model
        // pane is not, so this has to be asked separately.
        if (editorBufferIsDirty()
                && !com.codename1.ui.Dialog.show("Unsaved changes",
                        "The open editor has changes you have not saved. Opening another form"
                        + " discards them.", "Discard", "Keep editing")) {
            setStatus("Kept your unsaved editor changes");
            return;
        }
        if (document != null && document.isModified()) {
            if (com.codename1.ui.Dialog.show("Unsaved changes", "Save changes before switching forms?", "Save", "Discard")) {
                // Staying on a form whose save failed is the only way to keep the work: opening the
                // next form replaces the document and the edits are gone.
                if (!save()) {
                    setStatus("Still editing " + relativeFormName(document.path()) + "; the save failed");
                    return;
                }
            }
        }
        openForm(path);
    }

    /**
     * @return true when the form was parsed and is now the document being edited. Callers that
     *     report success to a client have to know: a malformed file left the previous form on
     *     screen while the caller announced the new one.
     */
    private boolean openForm(String path) {
        try {
            cancelDesignerDrag();
            document = GuiDocument.parse(path, ProjectIO.read(path));
            activeEditorReopen = null;
            // The buffer describes the form that was open, so it cannot survive into this one.
            // keptBuffer() matches on kind alone, so opening the same pane on the new form used to
            // hand back the old form's text -- saving the model then wrote it over the new form's
            // model, and saving source replaced the new form's user region with the old one.
            editorBuffer = null;
            editorBufferOnDisk = null;
            editorBufferKind = null;
            // A deferred model rewrite belongs to the form that asked for it.
            regenerateModelFor = null;
            selectedElements.clear();
            recordAction("form_opened", "form", relativeFormName(path));
            loadProjectTheme();
            refreshForms();
            refreshEditor();
            setStatus("Editing " + relativeFormName(path));
            return true;
        } catch (Exception ex) {
            ToastBar.showErrorMessage("Unable to open GUI file: " + ex.getMessage());
            return false;
        }
    }

    private void refreshEditor() {
        if (document == null) return;
        canvasRebuilds++;
        TooltipManager.hideTooltip();
        normalizeSelection();
        cancelDesignerDrag();
        activeCodeEditor = null;
        activeEditorSave = null;
        finishInlineEditor();
        canvasHost.removeAll();
        boolean desktop = "desktop".equals(canvasMode);
        Container stage = new Container(desktop ? new BorderLayout() : new FlowLayout(Component.CENTER));
        stage.setUIID("BuilderStage");
        final int surfaceWidth = desktop ? -1 : "phoneLandscape".equals(canvasMode) ? 1200
                : "tabletPortrait".equals(canvasMode) ? 960 : 720;
        final int surfaceHeight = desktop ? -1 : "phoneLandscape".equals(canvasMode) ? 720
                : "tabletPortrait".equals(canvasMode) ? 1280 : 1200;
        Container device = new Container(new BorderLayout()) {
            @Override protected Dimension calcPreferredSize() {
                Dimension natural = super.calcPreferredSize();
                if (surfaceWidth > 0) natural.setWidth(surfaceWidth);
                if (surfaceHeight > 0) natural.setHeight(surfaceHeight);
                return natural;
            }
        };
        device.setUIID(desktop ? "BuilderDesktopSurface" : "BuilderDevice");
        String rootType = value(document.root(), "type", "Form");
        // The layer the Form UIID styles, holding the title area and the content pane exactly as a
        // Form does at runtime -- so Form CSS covers the toolbar too, and ContentPane CSS reaches
        // the container the children are actually added to. Null for a Container root: it
        // generates a class extending Container, with no toolbar and no Form layer at runtime, and
        // drawing one anyway cost design height and offered an editable title that writes root
        // text the generated source ignores.
        Container formSurface = null;
        formSurfacePreview = null;
        if (isFormLike(rootType)) {
            formSurface = new Container(new BorderLayout());
            formSurface.setUIID(value(document.root(), "uiid", rootType));
            formSurface.setUIManager(previewUIManager);
            formToolbarPreview = buildFormToolbarPreview();
            ComponentPreviewFactory.applyRootSurfaceAttributes(formSurface, document.root());
            formSurface.add(BorderLayout.NORTH, formToolbarPreview);
            formSurfacePreview = formSurface;
        } else {
            // Cleared together, or a stale title label from a previously opened Form root would
            // still be updated by attribute edits that no longer have anything on screen.
            formToolbarPreview = null;
            formTitlePreview = null;
        }
        Component preview = ComponentPreviewFactory.create(document.root(), document.selected(), new ComponentPreviewFactory.SelectionHandler() {
            @Override public void selected(Element element) {
                selectElement(element, false, "preview");
            }
            @Override public void selected(Element element, boolean additive) {
                selectElement(element, additive, "preview");
            }
            @Override public void dragPressed(Element element, Component source, int x, int y) {
                if (!selectedElements.contains(element)) return;
                if (selectedElements.size() <= 1 && !beginGuidedResize(x, y)) {
                    armDesignerDrag(element, null, source, x, y, null);
                } else if (selectedElements.size() > 1) {
                    armDesignerDrag(element, null, source, x, y, null);
                }
            }
            @Override public boolean isDragActive() { return designerDragActive; }
            @Override public void dragMoved(int x, int y) {
                if (guidedResizeArmed) updateGuidedResize(x, y); else updateDesignerDrag(x, y);
            }
            @Override public void dragReleased(int x, int y) {
                if (guidedResizeArmed) finishGuidedResize(x, y); else finishDesignerDrag(x, y);
            }
            @Override public void editContent(Element element) {
                selectElement(element, false, "inline-edit");
                editSelectedContent();
            }
        });
        previewRoot = preview;
        // The whole device surface resolves its look and feel from the canvas UIManager, so the
        // project CSS styles the preview and the builder's own theme never leaks into it.
        deviceSurface = device;
        device.setUIManager(previewUIManager);
        if (preview instanceof Container) ((Container) preview).setUIManager(previewUIManager);
        refreshProjectThemeOnPreview();
        if (formSurface != null) {
            formSurface.add(BorderLayout.CENTER, preview);
            device.add(BorderLayout.CENTER, formSurface);
        } else {
            device.add(BorderLayout.CENTER, preview);
        }
        if (desktop) stage.add(BorderLayout.CENTER, device); else stage.add(device);
        canvasHost.add(BorderLayout.CENTER, stage);
        refreshInspector();
        refreshHierarchy();
        canvasHost.revalidate();
        Display.getInstance().callSerially(this::refreshGuidedSelectionOverlay);
        // Rebuilding the canvas replaces everything inside it, including the split pane an open
        // editor lives in -- so any drop, delete or undo silently closed the editor mid-edit.
        // Put it back. The guard stops the reopen from recursing through this method.
        Runnable reopen = activeEditorReopen;
        if (reopen != null && !reopeningEditor) {
            reopeningEditor = true;
            try {
                reopen.run();
            } finally {
                reopeningEditor = false;
            }
        }
    }

    /**
     * Starts mirroring an editor's text so a canvas rebuild can put the buffer back and Close can
     * tell whether there is anything to lose.
     *
     * @param editor the editor being shown
     * @param content the text it was opened with
     */
    private void trackEditorBuffer(final CodeEditor editor, String content, String kind, boolean fromDisk) {
        editorBuffer = content;
        editorBufferKind = kind;
        // The baseline moves only when the content actually came from the file. Setting it from a
        // buffer carried forward by keptBuffer() recorded unsaved text as the saved text, so
        // clicking Code or Model a second time made Close and form switching treat the pane as
        // clean and throw the edits away without asking.
        if (fromDisk) editorBufferOnDisk = content;
        editor.addChangeListener(e -> editor.getText(text -> editorBuffer = text));
    }

    /**
     * The text to open a pane with: the live buffer when this pane is the one already on screen,
     * otherwise null so the caller reads the file.
     *
     * <p>Re-invoking the action for the pane you are already editing must not cost you the edit.
     * The canvas-rebuild reopen goes through the same path, which is why {@code reopeningEditor}
     * counts as well.
     *
     * @param kind the pane being opened: "source", "model" or "css"
     * @return the buffer to reuse, or null to load from disk
     */
    private String keptBuffer(String kind) {
        if (editorBuffer == null) return null;
        if (reopeningEditor) return editorBuffer;
        return kind != null && kind.equals(editorBufferKind) ? editorBuffer : null;
    }

    /** True when the open editor holds text that is not on disk. */
    private boolean editorBufferIsDirty() {
        return editorBuffer != null && !editorBuffer.equals(editorBufferOnDisk);
    }

    /**
     * Asks before an action replaces the open editor's unsaved text. The buffer is shared by the
     * source, model and CSS panes, so opening any of them over a dirty one discards it just as
     * surely as Close does.
     *
     * @param what a short description of what is about to happen, for the prompt
     * @return true when the caller may proceed
     */
    private boolean confirmDiscardEditorBuffer(String what, String opening) {
        // Reopening the pane already on screen is not a discard, but only because the caller keeps
        // the buffer instead of re-reading the file -- see keptBuffer(). Skipping the prompt here
        // without that would silently drop unsaved text when the user clicks Code, Model or CSS
        // while that same pane is already open and dirty.
        if (reopeningEditor || !editorBufferIsDirty()) return true;
        if (opening != null && opening.equals(editorBufferKind)) return true;
        if (com.codename1.ui.Dialog.show("Unsaved changes",
                "The open editor has changes you have not saved. " + what + " discards them.",
                "Discard", "Keep editing")) {
            discardLivePreviewStyling();
            return true;
        }
        setStatus("Kept your unsaved editor changes");
        return false;
    }

    /**
     * Puts the canvas back on the stylesheet that is actually on disk after unsaved CSS is thrown
     * away. applyProjectCss() installs the edited theme as it is typed, so discarding the buffer
     * without this left the preview showing styling the user had just rejected, and every layout
     * decision after that was made against a canvas the project could not reproduce.
     */
    private void discardLivePreviewStyling() {
        if (!"css".equals(editorBufferKind)) return;
        loadProjectTheme();
        refreshProjectThemeOnPreview();
        lastObservedCss = null;
    }

    /**
     * Where the character before the caret begins, counting a surrogate pair as one character.
     *
     * <p>Taking {@code caret - 1} split an emoji and left an unpaired surrogate behind, which turns
     * into a replacement character the moment the text is stored.
     *
     * @param text the text being edited
     * @param caret the offset to step back from
     * @return the offset the preceding code point starts at
     */
    static int previousCodePointStart(String text, int caret) {
        if (caret <= 0) return 0;
        int at = caret > text.length() ? text.length() : caret;
        // By hand rather than offsetByCodePoints: that method is outside the Codename One bytecode
        // subset, and this class is compiled against it.
        if (at >= 2 && Character.isLowSurrogate(text.charAt(at - 1))
                && Character.isHighSurrogate(text.charAt(at - 2))) {
            return at - 2;
        }
        return at - 1;
    }

    /**
     * Backspace inside whatever Codename One text surface has the keyboard.
     *
     * <p>Lives here rather than in the desktop stub so it can be tested: the stub keeps only the
     * AWT branch, which has to stay on the Swing thread.
     *
     * @return false when nothing editable is focused, so the caller may treat the key as a command
     */
    static boolean backspaceFocusedText() {
        Form form = Display.getInstance().getCurrent();
        Component focused = form == null ? null : form.getFocused();
        if (focused instanceof com.codename1.ui.editor.EditorView) {
            // deleteBackward, not deleteSurroundingText: the latter is the IME oriented API and
            // ignores the selection, and would split a surrogate pair after an emoji.
            ((com.codename1.ui.editor.EditorView) focused).deleteBackward();
            return true;
        }
        if (focused instanceof TextArea) {
            TextArea area = (TextArea) focused;
            String text = area.getText();
            if (text == null || text.length() == 0) return true;
            int caret = area.getCursorPosition();
            // A caret the component does not track lands at the end, which is where typing was
            // going anyway.
            if (caret < 0 || caret > text.length()) caret = text.length();
            if (caret == 0) return true;
            int start = previousCodePointStart(text, caret);
            area.setText(text.substring(0, start) + text.substring(caret));
            // setText leaves the old offset behind, so the caret ended up one character to the
            // right of the deletion and the next keystroke landed in the wrong place.
            if (area instanceof TextField) ((TextField) area).setCursorPosition(start);
            return true;
        }
        return false;
    }

    /** The open pane's own Save, or null when no editor is open. */
    private Runnable activeEditorSave;

    /**
     * Runs the focused editor pane's own Save.
     *
     * @return false when no pane has the keyboard, so the caller saves the form instead
     */
    static boolean saveFocusedActiveEditor() {
        if (active == null || active.activeEditorSave == null) return false;
        Form form = Display.getInstance().getCurrent();
        if (form == null || !(form.getFocused() instanceof com.codename1.ui.editor.EditorView)) return false;
        active.activeEditorSave.run();
        return true;
    }

    /** Rebuilds the open editor pane from what is now on disk. */
    private void reopenActiveEditor() {
        Runnable reopen = activeEditorReopen;
        if (reopen == null || reopeningEditor) return;
        reopeningEditor = true;
        try {
            reopen.run();
        } finally {
            reopeningEditor = false;
        }
    }

    /**
     * Closes an open editor pane for good, rather than letting the next refresh restore it. The
     * buffer is the only copy of an unsaved edit -- reopening reads the file -- so closing without
     * asking discarded the user's work outright.
     */
    private void closeEditorPane() {
        if (editorBufferIsDirty()) {
            if (!com.codename1.ui.Dialog.show("Unsaved changes",
                    "Closing this editor discards the changes you have not saved.",
                    "Discard", "Keep editing")) {
                return;
            }
            discardLivePreviewStyling();
        }
        activeEditorReopen = null;
        activeEditorSave = null;
        editorBuffer = null;
        editorBufferOnDisk = null;
        editorBufferKind = null;
        refreshEditor();
    }

    /**
     * The title the canvas shows, which is the one the generated form will have.
     *
     * <p>The canvas said "Untitled Form" while {@code super(className, layout)} puts the class name
     * on the running screen, so the design surface and the application disagreed about the one
     * piece of text the user is looking straight at.
     *
     * @return the title to display
     */
    private String previewFormTitle() {
        String title = document.root().getAttribute("title");
        if (title != null && title.length() > 0) return title;
        String className = expectedCompanionClassName();
        return className.length() == 0 ? "Untitled Form" : className;
    }

    private Component buildFormToolbarPreview() {
        Container bar = new Container(new BorderLayout());
        bar.setUIID("BuilderFormToolbar");
        formTitlePreview = new Label(previewFormTitle(), "Title");
        formTitlePreview.getSemantics().setIdentifier("guibuilder.preview.formTitle")
                .setLabel("Form title").setHint("Double click to edit the form title");
        formTitlePreview.addLongPressListener(e -> { document.select(document.root()); editSelectedContent(); });
        formTitlePreview.addPointerReleasedListener(e -> {
            long now = System.currentTimeMillis();
            Object previous = formTitlePreview.getClientProperty("gui.lastClick");
            formTitlePreview.putClientProperty("gui.lastClick", Long.valueOf(now));
            if (previous instanceof Long && now - ((Long) previous).longValue() < 450) {
                document.select(document.root());
                editSelectedContent();
            }
        });
        bar.add(BorderLayout.CENTER, formTitlePreview);
        Container left = new Container(BoxLayout.x());
        Container right = new Container(BoxLayout.x());
        for (Element command : document.commands()) {
            Button button = new Button(value(command, "name", "Command"));
            button.setUIID("TitleCommand");
            // The command editor offers overflow and side placements and the generated source
            // honours them. Falling through to the right bar here showed a toolbar the running
            // application would never produce, so placement could not be checked before saving.
            String placement = value(command, "placement", "right");
            if ("side".equals(placement)) {
                // A side command reaches the user through the side menu and an overflow command
                // through the overflow menu; neither sits on the bar as its own button. Showing
                // where it actually lives beats showing it in the wrong corner.
                button.setText("[side] " + button.getText());
            } else if ("overflow".equals(placement)) {
                button.setText("[overflow] " + button.getText());
            }
            if ("left".equals(placement) || "side".equals(placement)) left.add(button); else right.add(button);
        }
        if (left.getComponentCount() > 0) bar.add(BorderLayout.WEST, left);
        if (right.getComponentCount() > 0) bar.add(BorderLayout.EAST, right);
        return bar;
    }

    private void refreshHierarchy() {
        hierarchyPanel.removeAll();
        if (document != null) addHierarchyRow(document.root(), 0);
        hierarchyPanel.revalidate();
    }

    private void addHierarchyRow(Element element, int depth) {
        String type = element.getAttribute("type");
        String name = element.getAttribute("name");
        Button row = new Button((name == null ? type : name) + "  ·  " + type,
                material(GuiDocument.acceptsChildren(element) ? FontImage.MATERIAL_FOLDER_OPEN : FontImage.MATERIAL_DRAG_HANDLE,
                        "BuilderFormIcon"));
        row.setUIID(selectedElements.contains(element) ? "BuilderHierarchySelected" : "BuilderHierarchyItem");
        row.getSemantics().setIdentifier("guibuilder.hierarchy." + value(element, "name", type))
                .setLabel((name == null ? type : name) + ", " + type)
                .setRole(AccessibilityRole.TREE_ITEM)
                .setSelected(Boolean.valueOf(selectedElements.contains(element)));
        row.getAllStyles().setPaddingLeft(depth * 3 + 1);
        final boolean[] suppressAction = new boolean[1];
        row.addActionListener(e -> {
            if (suppressAction[0]) {
                suppressAction[0] = false;
                return;
            }
            selectElement(element, false, "hierarchy");
            refreshEditor();
        });
        if (element != document.root()) {
            row.addPointerPressedListener(e -> armHierarchyDrag(element,
                    componentForElement(canvasHost, element), e.getX(), e.getY(), () -> suppressAction[0] = true));
        }
        row.putClientProperty("gui.element", element);
        hierarchyPanel.add(row);
        for (int i = 0; i < element.getNumChildren(); i++) {
            Object child = element.getChildAt(i);
            if (child instanceof Element && "component".equals(((Element) child).getTagName())) {
                addHierarchyRow(((Element) child), depth + 1);
            }
        }
    }

    private boolean dragThresholdReached(int startX, int startY, int x, int y) {
        return Math.abs(x - startX) + Math.abs(y - startY) >= 6;
    }

    private void armDesignerDrag(Element element, String paletteType, Component source, int x, int y,
            Runnable suppressAction) {
        if (document == null || (element != null && !document.containsElement(element))) {
            cancelDesignerDrag();
            return;
        }
        designerDraggedElement = element;
        designerDragDocument = document;
        designerPaletteType = paletteType;
        designerDragSource = source;
        designerSuppressAction = suppressAction;
        designerPressX = x;
        designerPressY = y;
        designerGrabOffsetX = element == null || source == null ? 0 : Math.max(0, x - source.getAbsoluteX());
        designerGrabOffsetY = element == null || source == null ? 0 : Math.max(0, y - source.getAbsoluteY());
        designerDragArmed = true;
        designerDragActive = false;
        lastDragJournalSignature = null;
        recordAction("drag_armed", "component", element == null ? null : value(element, "name", "component"),
                "paletteType", paletteType, "x", Integer.valueOf(x), "y", Integer.valueOf(y));
    }

    private void armHierarchyDrag(Element element, Component preview, int x, int y, Runnable suppressAction) {
        armDesignerDrag(element, null, preview, x, y, suppressAction);
        // The press occurs in the tree row, not inside the preview component.  Using the tree's
        // coordinates as a grab offset can place the guide hundreds of pixels away.
        designerGrabOffsetX = 0;
        designerGrabOffsetY = 0;
    }

    private boolean beginGuidedResize(int x, int y) {
        ResizeHit hit = resizeHitAt(x, y);
        if (hit == null) return false;
        Element element = hit.element;
        Component source = hit.component;
        int edges = hit.edges;
        if (element != document.selected()) {
            document.select(element);
            refreshGuidedSelectionOverlay();
        }
        cancelDesignerDrag();
        guidedResizeElement = element;
        guidedResizeSource = source;
        guidedResizeEdges = edges;
        guidedResizePressX = x;
        guidedResizePressY = y;
        guidedResizeStartX = source.getAbsoluteX();
        guidedResizeStartY = source.getAbsoluteY();
        guidedResizeStartW = source.getWidth();
        guidedResizeStartH = source.getHeight();
        guidedResizeArmed = true;
        guidedResizeActive = false;
        return true;
    }

    private ResizeHit resizeHitAt(int x, int y) {
        if (document == null || canvasHost == null || selectedElements.isEmpty()) return null;
        int slop = Math.max(10, Display.getInstance().convertToPixels(1.6f));
        Element primary = document.selected();
        ResizeHit primaryHit = resizeHit(primary, x, y, slop);
        if (primaryHit != null) return primaryHit;
        for (Element element : selectedElements) {
            if (element == primary) continue;
            ResizeHit hit = resizeHit(element, x, y, slop);
            if (hit != null) return hit;
        }
        return null;
    }

    private ResizeHit resizeHit(Element element, int x, int y, int slop) {
        if (element == null || element == document.root() || !selectedElements.contains(element)
                || !"LayeredLayout".equals(document.parentLayout(element))) return null;
        Component source = componentForElement(canvasHost, element);
        if (source == null || source.getWidth() < 1 || source.getHeight() < 1) return null;
        int leftDistance = Math.abs(x - source.getAbsoluteX());
        int rightDistance = Math.abs(x - source.getAbsoluteX() - source.getWidth());
        int topDistance = Math.abs(y - source.getAbsoluteY());
        int bottomDistance = Math.abs(y - source.getAbsoluteY() - source.getHeight());
        boolean withinX = x >= source.getAbsoluteX() - slop && x <= source.getAbsoluteX() + source.getWidth() + slop;
        boolean withinY = y >= source.getAbsoluteY() - slop && y <= source.getAbsoluteY() + source.getHeight() + slop;
        int edges = 0;
        if (withinY && leftDistance <= slop && leftDistance + 1 < rightDistance) edges |= 1;
        else if (withinY && rightDistance <= slop && rightDistance + 1 < leftDistance) edges |= 2;
        if (withinX && topDistance <= slop && topDistance + 1 < bottomDistance) edges |= 4;
        else if (withinX && bottomDistance <= slop && bottomDistance + 1 < topDistance) edges |= 8;
        return edges == 0 ? null : new ResizeHit(element, source, edges);
    }

    private void updateDesignerHoverCursor(int x, int y) {
        if (workspace == null) return;
        Component hovered = workspace.getComponentAt(x, y);
        int cursor = designerResizeCursorAt(x, y);
        if (designerCursorComponent != null && designerCursorComponent != hovered) {
            designerCursorComponent.setCursor(Component.DEFAULT_CURSOR);
        }
        if (hovered != null) hovered.setCursor(cursor);
        designerCursorComponent = cursor == Component.DEFAULT_CURSOR ? null : hovered;
    }

    int designerResizeCursorAt(int x, int y) {
        ResizeHit hit = resizeHitAt(x, y);
        return hit == null ? Component.DEFAULT_CURSOR : resizeCursor(hit.edges);
    }

    private int resizeCursor(int edges) {
        if ((edges & 4) != 0 && (edges & 1) != 0) return Component.NW_RESIZE_CURSOR;
        if ((edges & 4) != 0 && (edges & 2) != 0) return Component.NE_RESIZE_CURSOR;
        if ((edges & 8) != 0 && (edges & 1) != 0) return Component.SW_RESIZE_CURSOR;
        if ((edges & 8) != 0 && (edges & 2) != 0) return Component.SE_RESIZE_CURSOR;
        if ((edges & 1) != 0) return Component.W_RESIZE_CURSOR;
        if ((edges & 2) != 0) return Component.E_RESIZE_CURSOR;
        if ((edges & 4) != 0) return Component.N_RESIZE_CURSOR;
        if ((edges & 8) != 0) return Component.S_RESIZE_CURSOR;
        return Component.DEFAULT_CURSOR;
    }

    private void updateGuidedResize(int x, int y) {
        if (!guidedResizeArmed) return;
        if (!guidedResizeActive && !dragThresholdReached(guidedResizePressX, guidedResizePressY, x, y)) return;
        guidedResizeActive = true;
        activeResizePlan = planGuidedResize(x, y);
        if (activeResizePlan != null && dragGuideOverlay != null) {
            dragGuideOverlay.showResize((Container) guidedResizeSource.getParent(), guidedResizeSource,
                    activeResizePlan.x, activeResizePlan.y, activeResizePlan.width, activeResizePlan.height,
                    activeResizePlan.description);
            showGuidedResizeSimulation(guidedResizeElement, (Container) guidedResizeSource.getParent(),
                    guidedResizeSource, activeResizePlan, guidedResizeEdges);
            setStatus(activeResizePlan.description);
        }
    }

    private ResizePlan planGuidedResize(int pointerX, int pointerY) {
        if (guidedResizeSource == null || guidedResizeSource.getParent() == null) return null;
        Container parent = guidedResizeSource.getParent();
        int dx = pointerX - guidedResizePressX;
        int dy = pointerY - guidedResizePressY;
        int left = guidedResizeStartX;
        int right = guidedResizeStartX + guidedResizeStartW;
        int top = guidedResizeStartY;
        int bottom = guidedResizeStartY + guidedResizeStartH;
        if ((guidedResizeEdges & 1) != 0) left += dx;
        if ((guidedResizeEdges & 2) != 0) right += dx;
        if ((guidedResizeEdges & 4) != 0) top += dy;
        if ((guidedResizeEdges & 8) != 0) bottom += dy;
        int minWidth = Math.max(16, Display.getInstance().convertToPixels(2));
        int minHeight = Math.max(16, Display.getInstance().convertToPixels(2));
        if (right - left < minWidth) {
            if ((guidedResizeEdges & 1) != 0) left = right - minWidth; else right = left + minWidth;
        }
        if (bottom - top < minHeight) {
            if ((guidedResizeEdges & 4) != 0) top = bottom - minHeight; else bottom = top + minHeight;
        }
        ResizePlan plan = new ResizePlan(left, top, right - left, bottom - top);
        int threshold = Math.max(8, Display.getInstance().convertToPixels(1.5f));
        int bestHorizontal = threshold + 1;
        int bestVertical = threshold + 1;
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component sibling = parent.getComponentAt(i);
            if (sibling == guidedResizeSource || sibling.getClientProperty("gui.element") == null) continue;
            Element siblingElement = (Element) sibling.getClientProperty("gui.element");
            if ((guidedResizeEdges & 2) != 0) {
                int distance = Math.abs((plan.x + plan.width) - (plan.x + sibling.getWidth()));
                if (distance < bestHorizontal) {
                    plan.width = sibling.getWidth(); plan.matchWidth = siblingElement; bestHorizontal = distance;
                    plan.horizontalDescription = "same width as " + value(siblingElement, "name", "component");
                }
            } else if ((guidedResizeEdges & 1) != 0) {
                int candidate = plan.x + plan.width - sibling.getWidth();
                int distance = Math.abs(plan.x - candidate);
                if (distance < bestHorizontal) {
                    plan.x = candidate; plan.width = sibling.getWidth(); plan.matchWidth = siblingElement; bestHorizontal = distance;
                    plan.horizontalDescription = "same width as " + value(siblingElement, "name", "component");
                }
            }
            if ((guidedResizeEdges & 8) != 0) {
                int distance = Math.abs((plan.y + plan.height) - (plan.y + sibling.getHeight()));
                if (distance < bestVertical) {
                    plan.height = sibling.getHeight(); plan.matchHeight = siblingElement; bestVertical = distance;
                    plan.verticalDescription = "same height as " + value(siblingElement, "name", "component");
                }
            } else if ((guidedResizeEdges & 4) != 0) {
                int candidate = plan.y + plan.height - sibling.getHeight();
                int distance = Math.abs(plan.y - candidate);
                if (distance < bestVertical) {
                    plan.y = candidate; plan.height = sibling.getHeight(); plan.matchHeight = siblingElement; bestVertical = distance;
                    plan.verticalDescription = "same height as " + value(siblingElement, "name", "component");
                }
            }
        }
        int parentLeft = contentX(parent);
        int parentTop = contentY(parent);
        int parentRight = parentLeft + contentWidth(parent);
        int parentBottom = parentTop + contentHeight(parent);
        if ((guidedResizeEdges & 1) != 0 && Math.abs(plan.x - parentLeft) <= threshold) {
            plan.width += plan.x - parentLeft; plan.x = parentLeft; plan.matchWidth = null; plan.horizontalDescription = "dock left";
        }
        if ((guidedResizeEdges & 2) != 0 && Math.abs(plan.x + plan.width - parentRight) <= threshold) {
            plan.width = parentRight - plan.x; plan.matchWidth = null; plan.horizontalDescription = "dock right";
        }
        if ((guidedResizeEdges & 4) != 0 && Math.abs(plan.y - parentTop) <= threshold) {
            plan.height += plan.y - parentTop; plan.y = parentTop; plan.matchHeight = null; plan.verticalDescription = "dock top";
        }
        if ((guidedResizeEdges & 8) != 0 && Math.abs(plan.y + plan.height - parentBottom) <= threshold) {
            plan.height = parentBottom - plan.y; plan.matchHeight = null; plan.verticalDescription = "dock bottom";
        }
        plan.description = plan.horizontalDescription == null ? plan.verticalDescription
                : plan.verticalDescription == null ? plan.horizontalDescription
                : plan.horizontalDescription + " • " + plan.verticalDescription;
        if (plan.description == null) plan.description = plan.width + " × " + plan.height;
        return plan;
    }

    private void finishGuidedResize(int x, int y) {
        if (!guidedResizeArmed) return;
        boolean active = guidedResizeActive;
        ResizePlan plan = active ? planGuidedResize(x, y) : null;
        Element element = guidedResizeElement;
        Component source = guidedResizeSource;
        int edges = guidedResizeEdges;
        guidedResizeArmed = guidedResizeActive = false;
        guidedResizeElement = null;
        guidedResizeSource = null;
        activeResizePlan = null;
        if (!active || plan == null || element == null || !document.containsElement(element)
                || source == null || source.getParent() == null) {
            refreshGuidedSelectionOverlay();
            return;
        }
        Container parent = source.getParent();
        commitGuidedSelectionResize(element, parent, plan, edges);
        refreshEditor();
        setStatus(selectedElements.size() > 1
                ? "Resized " + selectedElements.size() + " components using reference "
                        + value(element, "name", "component") + " at " + plan.width + " × " + plan.height
                : "Resized " + value(element, "name", "component") + " to " + plan.width + " × " + plan.height);
    }

    void commitGuidedResize(Element element, Container parent, ResizePlan plan, int edges) {
        Component preview = componentForElement(canvasHost, element);
        commitGuidedResize(document, element, parent, preview, plan, edges);
    }

    void commitGuidedSelectionResize(Element element, Container parent, ResizePlan plan, int edges) {
        boolean group = selectedElements.size() > 1 && selectedElements.contains(element)
                && selectedElementsShareGuidedParent();
        ResizePlan referencePlan = group ? fixedReferenceResizePlan(plan, edges) : plan;
        document.beginTransaction();
        try {
            commitGuidedResize(document, element, parent, componentForElement(canvasHost, element), referencePlan, edges);
            if (group) {
                for (Element selected : new ArrayList<Element>(selectedElements)) {
                    if (selected == element) continue;
                    Component preview = componentForElement(canvasHost, selected);
                    if ((edges & 3) != 0) {
                        applyLayeredRelationship(document, selected, element, "matchWidth", preview);
                    }
                    if ((edges & 12) != 0) {
                        applyLayeredRelationship(document, selected, element, "matchHeight", preview);
                    }
                }
            }
            document.select(element);
        } finally {
            document.endTransaction();
        }
    }

    private ResizePlan fixedReferenceResizePlan(ResizePlan plan, int edges) {
        ResizePlan fixed = new ResizePlan(plan.x, plan.y, plan.width, plan.height);
        fixed.horizontalDescription = plan.horizontalDescription;
        fixed.verticalDescription = plan.verticalDescription;
        fixed.description = plan.description;
        fixed.matchWidth = (edges & 3) == 0 ? plan.matchWidth : null;
        fixed.matchHeight = (edges & 12) == 0 ? plan.matchHeight : null;
        return fixed;
    }

    private void commitGuidedResize(GuiDocument targetDocument, Element element, Container parent,
            Component preview, ResizePlan plan, int edges) {
        targetDocument.select(element);
        int marginLeft = preview == null ? 0 : preview.getStyle().getMarginLeftNoRTL();
        int marginTop = preview == null ? 0 : preview.getStyle().getMarginTop();
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] refs = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        targetDocument.beginTransaction();
        try {
            if ((edges & 3) != 0) {
                String explicitMatch = value(element, "guidedMatchWidth", "");
                boolean keepExplicitMatch = GuidedLayoutSupport.MATCH.equals(GuidedLayoutSupport.horizontalPolicy(element))
                        && plan.matchWidth != null && explicitMatch.equals(value(plan.matchWidth, "name", ""));
                if (keepExplicitMatch) {
                    applyMatchedWidth(plan.matchWidth, insets, refs, positions, plan.x, plan.width);
                    targetDocument.setAttribute("guidedMatchWidth", explicitMatch);
                    targetDocument.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.MATCH);
                } else {
                    insets[3] = Math.max(0, plan.x - contentX(parent) - marginLeft) + "px";
                    insets[1] = "auto"; refs[3] = refs[1] = "-"; positions[3] = positions[1] = "0";
                    targetDocument.setAttribute("guidedPreferredWidth", String.valueOf(plan.width));
                    targetDocument.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.FIXED);
                    targetDocument.setAttribute("guidedMatchWidth", null);
                }
                targetDocument.setAttribute("guidedHorizontalAnchor", null);
            }
            if ((edges & 12) != 0) {
                String explicitMatch = value(element, "guidedMatchHeight", "");
                boolean keepExplicitMatch = GuidedLayoutSupport.MATCH.equals(GuidedLayoutSupport.verticalPolicy(element))
                        && plan.matchHeight != null && explicitMatch.equals(value(plan.matchHeight, "name", ""));
                if (keepExplicitMatch) {
                    applyMatchedHeight(plan.matchHeight, insets, refs, positions, plan.y, plan.height);
                    targetDocument.setAttribute("guidedMatchHeight", explicitMatch);
                    targetDocument.setAttribute("guidedVerticalSize", GuidedLayoutSupport.MATCH);
                } else {
                    insets[0] = Math.max(0, plan.y - contentY(parent) - marginTop) + "px";
                    insets[2] = "auto"; refs[0] = refs[2] = "-"; positions[0] = positions[2] = "0";
                    targetDocument.setAttribute("guidedPreferredHeight", String.valueOf(plan.height));
                    targetDocument.setAttribute("guidedVerticalSize", GuidedLayoutSupport.FIXED);
                    targetDocument.setAttribute("guidedMatchHeight", null);
                }
                targetDocument.setAttribute("guidedVerticalAnchor", null);
            }
            targetDocument.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
            targetDocument.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(refs[0], refs[1], refs[2], refs[3]));
            targetDocument.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(positions[0], positions[1], positions[2], positions[3]));
        } finally {
            targetDocument.endTransaction();
        }
    }

    private void updateDesignerDrag(int x, int y) {
        if (!designerDragArmed) return;
        if (!designerDragActive && dragThresholdReached(designerPressX, designerPressY, x, y)) {
            designerDragActive = true;
            recordAction("drag_started", "component", designerDraggedElement == null ? null
                    : value(designerDraggedElement, "name", "component"), "paletteType", designerPaletteType);
            if (designerSuppressAction != null) designerSuppressAction.run();
            finishInlineEditor();
            hideDropGuide();
        }
        if (designerDragActive) {
            autoScrollDuringDrag(x, y);
            showDropGuide(designerDraggedElement, activePreviewElementAt(x, y), designerDragSource, x, y);
        }
    }

    private void finishDesignerDrag(int x, int y) {
        if (!designerDragArmed) {
            if (activeDropPlan != null || boxDropSpacer != null) hideDropGuide();
            return;
        }
        Element element = designerDraggedElement;
        GuiDocument dragDocument = designerDragDocument;
        String paletteType = designerPaletteType;
        boolean activeDrag = designerDragActive;
        Component dragSource = designerDragSource;
        DropPlan releasePlan = activeDrag && element != null && dragDocument == document
                ? planDrop(element, designerDropTargetAt(element, x, y), dragSource, x, y) : null;
        designerDraggedElement = null;
        designerDragDocument = null;
        designerPaletteType = null;
        designerDragSource = null;
        designerSuppressAction = null;
        designerDragArmed = false;
        designerDragActive = false;
        if (!activeDrag) {
            recordAction("drag_cancelled", "reason", "released_before_threshold");
            hideDropGuide();
            return;
        }
        recordAction("drag_released", "component", element == null ? null : value(element, "name", "component"),
                "x", Integer.valueOf(x), "y", Integer.valueOf(y));
        if (dragDocument != document || (element != null && !document.containsElement(element))) {
            hideDropGuide();
            setStatus("Drop cancelled because the active form changed");
            return;
        }
        if (paletteType != null) addComponentAt(paletteType, x, y);
        else if (element != null) handleComponentDrop(element, releasePlan, x, y);
    }

    private void handleComponentDrop(Element dragged, DropPlan releasePlan, int x, int y) {
        try {
            if (!document.containsElement(dragged)) {
                setStatus("Drop cancelled — component is not part of the active form");
                return;
            }
            DropPlan plan = releasePlan;
            if (plan == null || !plan.valid) {
                recordAction("drop_rejected", "component", value(dragged, "name", "component"),
                        "reason", plan == null ? "outside_form" : plan.message);
                setStatus(plan == null ? "Drop outside the form — no changes made" : plan.message);
                return;
            }
            boolean grouped = selectedElements.size() > 1 && selectedElements.contains(dragged)
                    && applyGroupedGuidedDrop(dragged, plan);
            if (grouped || applyDropPlan(dragged, plan, x, y)) {
                recordAction("drop_committed", "component", value(dragged, "name", "component"),
                        "groupCount", Integer.valueOf(grouped ? selectedElements.size() : 1),
                        "layout", plan.layout, "constraint", plan.constraint, "target",
                        value(plan.target, "name", value(plan.target, "type", "component")),
                        "snap", plan.snapDescription,
                        "horizontalKind", plan.horizontalSnap == null ? null : plan.horizontalSnap.kind,
                        "horizontalReference", snapReferenceName(plan.horizontalSnap),
                        "verticalKind", plan.verticalSnap == null ? null : plan.verticalSnap.kind,
                        "verticalReference", snapReferenceName(plan.verticalSnap));
                setStatus(grouped ? "Moved " + selectedElements.size() + " components as a group"
                        : "Moved " + value(dragged, "name", value(dragged, "type", "component"))
                                + (plan.constraint == null ? "" : " to " + plan.constraint));
                scheduleDesignerRefresh();
            }
        } catch (Throwable ex) {
            Log.e(ex);
            recordAction("drop_error", "component", value(dragged, "name", "component"), "message", ex.getMessage());
            setStatus("Drop failed safely — " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
            ToastBar.showErrorMessage("Unable to complete drop; the form was left editable");
        } finally {
            hideDropGuide();
            Component preview = componentForElement(canvasHost, dragged);
            if (preview != null) preview.setVisible(true);
            if (workspace != null) workspace.revalidate();
        }
    }

    boolean applyGroupedGuidedDrop(Element dragged, DropPlan plan) {
        if (document == null || plan == null || !plan.valid || !"LayeredLayout".equals(plan.layout)
                || !selectedElementsShareGuidedParent()) return false;
        GroupMoveGeometry geometry = groupedMoveGeometry(dragged, plan);
        if (geometry == null) return false;
        Element primary = document.selected();
        Set<String> selectedNames = new LinkedHashSet<>();
        for (Element element : selectedElements) selectedNames.add(value(element, "name", ""));
        document.beginTransaction();
        try {
            // Components outside the group must not be pulled along by a selected anchor. Rebase
            // them at their current rectangle before moving the group, while retaining every
            // relationship whose two endpoints are both selected.
            for (Element selected : selectedElements) {
                String selectedName = value(selected, "name", "");
                for (Element candidate : document.components()) {
                    String candidateName = value(candidate, "name", "");
                    if (selectedNames.contains(candidateName)) continue;
                    if (incomingReferenceNames(document, candidateName).contains(selectedName)) {
                        freezeDependencyAtCurrentBounds(document, candidateName, selectedName);
                    }
                }
            }
            for (Map.Entry<Element, Component> entry : geometry.previews.entrySet()) {
                Component preview = entry.getValue();
                translateGuidedGroupElement(entry.getKey(), geometry.parent, preview,
                        geometry.dx, geometry.dy, selectedNames);
            }
            document.select(primary);
        } finally {
            document.endTransaction();
        }
        return true;
    }

    private GroupMoveGeometry groupedMoveGeometry(Element dragged, DropPlan plan) {
        if (document == null || canvasHost == null || dragged == null || plan == null
                || !plan.valid || !"LayeredLayout".equals(plan.layout)
                || !selectedElements.contains(dragged) || !selectedElementsShareGuidedParent()) return null;
        Element parentElement = document.parentOf(dragged);
        if (parentElement != plan.parent) return null;
        Component parentPreview = componentForElement(canvasHost, parentElement);
        Component draggedPreview = componentForElement(canvasHost, dragged);
        if (!(parentPreview instanceof Container) || draggedPreview == null) return null;
        Map<Element, Component> previews = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (Element element : selectedElements) {
            if (document.parentOf(element) != parentElement) return null;
            Component preview = componentForElement(canvasHost, element);
            if (preview == null) return null;
            previews.put(element, preview);
            minX = Math.min(minX, preview.getAbsoluteX());
            minY = Math.min(minY, preview.getAbsoluteY());
            maxX = Math.max(maxX, preview.getAbsoluteX() + preview.getWidth());
            maxY = Math.max(maxY, preview.getAbsoluteY() + preview.getHeight());
        }
        int dx = plan.snapX - draggedPreview.getAbsoluteX();
        int dy = plan.snapY - draggedPreview.getAbsoluteY();
        int contentLeft = contentX(((Container) parentPreview));
        int contentTop = contentY(((Container) parentPreview));
        int contentRight = contentLeft + contentWidth(((Container) parentPreview));
        int contentBottom = contentTop + contentHeight(((Container) parentPreview));
        dx = Math.max(contentLeft - minX, Math.min(dx, contentRight - maxX));
        dy = Math.max(contentTop - minY, Math.min(dy, contentBottom - maxY));
        return new GroupMoveGeometry(((Container) parentPreview), previews, dx, dy);
    }

    GuidedSimulation simulateGroupedGuidedDrop(Element dragged, DropPlan plan) {
        GroupMoveGeometry geometry = groupedMoveGeometry(dragged, plan);
        if (geometry == null || geometry.previews.size() < 2) return null;
        List<DragGuideOverlay.GlassItem> items = new ArrayList<>();
        Set<String> changed = new LinkedHashSet<>();
        String activeName = value(dragged, "name", "component");
        for (Map.Entry<Element, Component> entry : geometry.previews.entrySet()) {
            Component preview = entry.getValue();
            String name = value(entry.getKey(), "name", value(entry.getKey(), "type", "component"));
            changed.add(name);
            items.add(new DragGuideOverlay.GlassItem(name,
                    preview.getAbsoluteX(), preview.getAbsoluteY(), preview.getWidth(), preview.getHeight(),
                    preview.getAbsoluteX() + geometry.dx, preview.getAbsoluteY() + geometry.dy,
                    preview.getWidth(), preview.getHeight(), name.equals(activeName)));
        }
        return new GuidedSimulation(document, items, new ArrayList<>(),
                "Preview: move " + items.size() + " components as a group", changed);
    }

    private void translateGuidedGroupElement(Element element, Container parent, Component component,
            int dx, int dy, Set<String> selectedNames) {
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] refs = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        boolean leftInternal = selectedNames.contains(refs[3]);
        boolean rightInternal = selectedNames.contains(refs[1]);
        boolean topInternal = selectedNames.contains(refs[0]);
        boolean bottomInternal = selectedNames.contains(refs[2]);
        document.select(element);

        if (!leftInternal && !rightInternal) {
            insets[3] = Math.max(0, component.getAbsoluteX() + dx - contentX(parent)
                    - component.getStyle().getMarginLeftNoRTL()) + "px";
            insets[1] = "auto";
            refs[3] = refs[1] = "-";
            positions[3] = positions[1] = "0";
            document.setAttribute("guidedHorizontalAnchor", null);
        } else {
            if (!leftInternal) { insets[3] = "auto"; refs[3] = "-"; positions[3] = "0"; }
            if (!rightInternal) { insets[1] = "auto"; refs[1] = "-"; positions[1] = "0"; }
        }
        if (!topInternal && !bottomInternal) {
            insets[0] = Math.max(0, component.getAbsoluteY() + dy - contentY(parent)
                    - component.getStyle().getMarginTop()) + "px";
            insets[2] = "auto";
            refs[0] = refs[2] = "-";
            positions[0] = positions[2] = "0";
            document.setAttribute("guidedVerticalAnchor", null);
        } else {
            if (!topInternal) { insets[0] = "auto"; refs[0] = "-"; positions[0] = "0"; }
            if (!bottomInternal) { insets[2] = "auto"; refs[2] = "-"; positions[2] = "0"; }
        }

        // Fill needs opposing constraints. If a group move removes one external edge, preserve
        // the rendered dimension instead of allowing the component to resize unexpectedly.
        if (GuidedLayoutSupport.FILL.equals(GuidedLayoutSupport.horizontalPolicy(element))
                && !(leftInternal && rightInternal)) {
            document.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.FIXED);
            document.setAttribute("guidedPreferredWidth", String.valueOf(Math.max(1, component.getWidth())));
        }
        if (GuidedLayoutSupport.FILL.equals(GuidedLayoutSupport.verticalPolicy(element))
                && !(topInternal && bottomInternal)) {
            document.setAttribute("guidedVerticalSize", GuidedLayoutSupport.FIXED);
            document.setAttribute("guidedPreferredHeight", String.valueOf(Math.max(1, component.getHeight())));
        }
        document.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
        document.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(refs[0], refs[1], refs[2], refs[3]));
        document.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(
                positions[0], positions[1], positions[2], positions[3]));
    }

    private void addComponentAt(String type, int x, int y) {
        Element previous = document.selected();
        Element added = null;
        // The whole speculative insert runs inside one transaction so a rejected drop can be
        // abandoned outright. Undoing it with compensating edits left both the addition and its
        // deletion in the history -- the next Undo brought back a component the user had been told
        // was discarded -- and marked an untouched document modified.
        document.beginTransaction();
        boolean committed = false;
        try {
            // The provisional parent comes from the pointer, not the selection. Adding under the
            // selected component first meant a drop onto a container with plenty of room was
            // refused because some unrelated selected BorderLayout happened to be full.
            Element target = activePreviewElementAt(x, y);
            Element provisional = target == null ? null
                    : GuiDocument.acceptsChildren(target) ? target : document.parentOf(target);
            if (provisional != null) document.select(provisional);
            added = document.addComponent(type);
            if (added == null) {
                ToastBar.showErrorMessage("That container is a BorderLayout and all five regions are taken");
                setStatus("Nothing added: the drop target is a full BorderLayout");
                return;
            }
            Component palettePreview = ComponentPreviewFactory.create(added, null, new ComponentPreviewFactory.SelectionHandler() {
                @Override public void selected(Element element) { }
                @Override public void dragPressed(Element element, Component source, int px, int py) { }
                @Override public boolean isDragActive() { return false; }
                @Override public void editContent(Element element) { }
            });
            DropPlan plan = planDrop(added, target, palettePreview, x, y);
            if (plan == null || !plan.valid) {
                setStatus(plan == null ? "Drop inside the form to add " + type : plan.message);
                return;
            }
            if (!applyDropPlan(added, plan, x, y)) {
                // applyDropPlan refuses when it cannot place the component or relocate an
                // occupant; without this the candidate stayed attached to the selection.
                setStatus("Could not place " + type + " there");
                return;
            }
            committed = true;
            setStatus("Added " + type + (plan.constraint == null ? "" : " to " + plan.constraint));
            scheduleDesignerRefresh();
        } catch (Throwable ex) {
            Log.e(ex);
            setStatus("Drop failed safely - " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
        } finally {
            if (committed) {
                document.endTransaction();
            } else {
                document.abortTransaction();
                document.select(previous);
            }
            hideDropGuide();
            if (workspace != null) workspace.revalidate();
        }
    }


    private boolean dropAfter(Element target, String layout, int x, int y) {
        if (target == null || GuiDocument.acceptsChildren(target)) return false;
        Component preview = componentForElement(canvasHost, target);
        if (preview == null) return false;
        Element parent = document.parentOf(target);
        return "FlowLayout".equals(layout) || "GridLayout".equals(layout)
                ? x >= preview.getAbsoluteX() + preview.getWidth() / 2
                : "X".equals(value(parent, "boxLayoutAxis", "Y"))
                ? x >= preview.getAbsoluteX() + preview.getWidth() / 2
                : y >= preview.getAbsoluteY() + preview.getHeight() / 2;
    }

    private void showDropGuide(Element dragged, Element target, Component source, int x, int y) {
        target = normalizeDesignerDropTarget(dragged, target);
        dropGuideTarget = target;
        DropPlan plan = planDrop(dragged, target, source, x, y);
        if (plan == null) {
            hideDropGuide();
            return;
        }
        activeDropPlan = plan;
        String journalSignature = value(dragged, "name", designerPaletteType == null ? "component" : designerPaletteType)
                + "|" + value(plan.target, "name", value(plan.target, "type", "component"))
                + "|" + plan.layout + "|" + plan.constraint + "|" + plan.valid + "|" + plan.snapDescription;
        if (!journalSignature.equals(lastDragJournalSignature)) {
            lastDragJournalSignature = journalSignature;
            recordAction("drag_preview", "component", value(dragged, "name", designerPaletteType),
                    "target", value(plan.target, "name", value(plan.target, "type", "component")),
                    "layout", plan.layout, "constraint", plan.constraint, "valid", Boolean.valueOf(plan.valid),
                    "description", plan.snapDescription,
                    "horizontalKind", plan.horizontalSnap == null ? null : plan.horizontalSnap.kind,
                    "horizontalReference", snapReferenceName(plan.horizontalSnap),
                    "verticalKind", plan.verticalSnap == null ? null : plan.verticalSnap.kind,
                    "verticalReference", snapReferenceName(plan.verticalSnap));
        }
        Component parentPreview = componentForElement(canvasHost, plan.parent);
        Element guideElement = plan.occupied == null ? target : plan.occupied;
        Component targetPreview = componentForElement(canvasHost, guideElement);
        if (dragGuideOverlay != null && parentPreview != null) {
            dragGuideOverlay.showGuide(plan.layout, value(plan.parent, "boxLayoutAxis", "Y"), plan.constraint,
                    plan.valid, parentPreview, targetPreview, source, x, y,
                    plan.snapX, plan.snapY, plan.snapW, plan.snapH, plan.snapDescription);
            if (dragged != null && plan.valid && "LayeredLayout".equals(plan.layout)) {
                GuidedSimulation grouped = simulateGroupedGuidedDrop(dragged, plan);
                if (grouped != null) showSimulation(grouped);
                else showGuidedDropSimulation(dragged, plan, (Container) parentPreview, source);
            } else {
                dragGuideOverlay.clearSimulation();
            }
        }
        if ("BoxLayout".equals(plan.layout) && plan.valid && parentPreview instanceof Container) {
            showBoxDropSpacer(((Container) parentPreview), targetPreview, plan.after,
                    "X".equals(value(plan.parent, "boxLayoutAxis", "Y")));
        } else {
            clearBoxDropSpacer();
        }
        setStatus(plan.message);
    }

    private void hideDropGuide() {
        dropGuideTarget = null;
        activeDropPlan = null;
        if (dragGuideOverlay != null) dragGuideOverlay.hideGuide();
        clearBoxDropSpacer();
    }

    private void scheduleDesignerRefresh() {
        if (refreshPending) return;
        refreshPending = true;
        Display.getInstance().callSerially(() -> {
            refreshPending = false;
            refreshEditor();
        });
    }

    private void showBoxDropSpacer(Container parent, Component target, boolean after, boolean horizontal) {
        int index = target != null && target.getParent() == parent ? parent.getComponentIndex(target) : parent.getComponentCount();
        if (after && index < parent.getComponentCount()) index++;
        if (boxDropParent == parent && boxDropIndex == index && boxDropSpacer != null) return;
        if (boxDropParent == parent && boxDropSpacer != null && boxDropSpacer.getParent() == parent) {
            boxDropIndex = Math.max(0, Math.min(index, parent.getComponentCount() - 1));
            parent.removeComponent(boxDropSpacer);
            parent.addComponent(Math.min(boxDropIndex, parent.getComponentCount()), boxDropSpacer);
            parent.revalidate();
            return;
        }
        clearBoxDropSpacer();
        final int spacerWidth = horizontal ? Math.max(12, Display.getInstance().convertToPixels(2)) : 1;
        final int spacerHeight = horizontal ? 1 : Math.max(12, Display.getInstance().convertToPixels(2));
        Label spacer = new Label(" ", "BuilderDropSpacer") {
            @Override protected Dimension calcPreferredSize() {
                return new Dimension(spacerWidth, spacerHeight);
            }
        };
        spacer.setShowEvenIfBlank(true);
        boxDropSpacer = spacer;
        boxDropTargetElement = target == null ? null : (Element) target.getClientProperty("gui.element");
        spacer.putClientProperty("gui.dropTargetElement", boxDropTargetElement);
        boxDropParent = parent;
        boxDropIndex = Math.max(0, Math.min(index, parent.getComponentCount()));
        parent.addComponent(boxDropIndex, spacer);
        // revalidate, never animateLayout: a layout animation captures the preview tree and
        // re-applies that captured state when it finishes. The drop commits and rebuilds the
        // canvas well inside the animation's window, so the animation then restored the
        // pre-drop preview over the new one -- the model moved, the canvas did not, and the
        // spacer stayed behind. Nested containers made it worse because each level animated.
        parent.revalidate();
    }

    private void clearBoxDropSpacer() {
        if (boxDropSpacer != null && boxDropSpacer.getParent() != null) {
            Container parent = boxDropSpacer.getParent();
            parent.removeComponent(boxDropSpacer);
            parent.revalidate();
        }
        boxDropSpacer = null;
        boxDropTargetElement = null;
        boxDropParent = null;
        boxDropIndex = -1;
    }

    DropPlan planDrop(Element dragged, Element target, Component source, int x, int y) {
        if (document == null || target == null || target == dragged
                || !document.containsElement(target)
                || (dragged != null && !document.containsElement(dragged))) return null;
        Element parent = GuiDocument.acceptsChildren(target) ? target : document.parentOf(target);
        if (parent == null || parent == dragged) return null;
        String layout = value(parent, "layout", "BoxLayout");
        DropPlan plan = new DropPlan();
        plan.document = document;
        plan.target = target;
        plan.parent = parent;
        plan.layout = layout;
        plan.snapX = x - (dragged == null ? 0 : designerGrabOffsetX);
        plan.snapY = y - (dragged == null ? 0 : designerGrabOffsetY);
        plan.after = dropAfter(target, layout, x, y);
        plan.valid = true;
        plan.message = "Drop into " + value(parent, "name", value(parent, "type", "container"));
        placementAdapter(layout).plan(plan, dragged, target, source, x, y);
        return plan;
    }

    private PlacementAdapter placementAdapter(String layout) {
        if ("BorderLayout".equals(layout)) return new BorderPlacementAdapter();
        if ("LayeredLayout".equals(layout)) return new LayeredPlacementAdapter();
        if ("TableLayout".equals(layout)) return new TablePlacementAdapter();
        if ("GridLayout".equals(layout)) return new GridPlacementAdapter();
        if ("FlowLayout".equals(layout)) return new FlowPlacementAdapter();
        return new BoxPlacementAdapter();
    }

    String placementAdapterName(String layout) { return placementAdapter(layout).getClass().getSimpleName(); }

    private interface PlacementAdapter {
        void plan(DropPlan plan, Element dragged, Element target, Component source, int x, int y);
    }

    private final class BorderPlacementAdapter implements PlacementAdapter {
        public void plan(DropPlan plan, Element dragged, Element target, Component source, int x, int y) {
            Component parentPreview = componentForElement(canvasHost, plan.parent);
            plan.constraint = borderRegionAt(plan.parent, dragged, parentPreview, source, x, y);
            plan.occupied = GuiDocument.childAtBorderConstraint(plan.parent, plan.constraint, dragged);
            if (plan.occupied != null && (dragged == null || source == null)) {
                plan.valid = false;
                plan.message = plan.constraint + " is occupied by "
                        + value(plan.occupied, "name", value(plan.occupied, "type", "component"));
            } else if (plan.occupied != null) {
                plan.message = "Swap " + value(dragged, "name", "component") + " with "
                        + value(plan.occupied, "name", "component") + " in " + plan.constraint;
            } else plan.message = "Drop into the " + plan.constraint + " region";
        }
    }

    private final class LayeredPlacementAdapter implements PlacementAdapter {
        public void plan(DropPlan plan, Element dragged, Element target, Component source, int x, int y) {
            resolveLayeredSnap(plan, source, plan.snapX, plan.snapY);
            plan.message = plan.snapDescription == null ? "Place freely in LayeredLayout" : "Snap: " + plan.snapDescription;
        }
    }

    private class BoxPlacementAdapter implements PlacementAdapter {
        public void plan(DropPlan plan, Element dragged, Element target, Component source, int x, int y) {
            plan.message = "Insert " + (plan.after ? "after " : "before ") + value(target, "name", "component");
        }
    }

    private final class FlowPlacementAdapter extends BoxPlacementAdapter { }
    private final class GridPlacementAdapter extends BoxPlacementAdapter { }

    /**
     * A table drop is a placement into one addressed cell, not an insertion into a sequence. It
     * therefore behaves like BorderLayout rather than BoxLayout: the pointer picks the cell, and a
     * cell that is already taken swaps rather than pushing everything along.
     */
    private final class TablePlacementAdapter implements PlacementAdapter {
        public void plan(DropPlan plan, Element dragged, Element target, Component source, int x, int y) {
            Component parentPreview = componentForElement(canvasHost, plan.parent);
            plan.tableCell = tableCellAt(plan.parent, parentPreview, x, y);
            plan.occupied = childAtTableCell(plan.parent, plan.tableCell[0], plan.tableCell[1], dragged);
            String cell = "row " + plan.tableCell[0] + ", column " + plan.tableCell[1];
            if (plan.occupied == null) {
                plan.message = "Place in " + cell;
            } else if (dragged == null) {
                plan.valid = false;
                plan.message = cell + " is occupied by "
                        + value(plan.occupied, "name", value(plan.occupied, "type", "component"));
            } else {
                plan.message = "Swap with " + value(plan.occupied, "name", "component") + " in " + cell;
            }
        }
    }

    private String borderRegionAt(Element parent, Element dragged, Component parentPreview,
            Component source, int x, int y) {
        if (parentPreview == null || parentPreview.getWidth() < 1 || parentPreview.getHeight() < 1
                || x < parentPreview.getAbsoluteX() || x > parentPreview.getAbsoluteX() + parentPreview.getWidth()
                || y < parentPreview.getAbsoluteY() || y > parentPreview.getAbsoluteY() + parentPreview.getHeight()) {
            return firstAvailableBorderConstraint(parent, dragged);
        }
        int px = parentPreview.getAbsoluteX();
        int py = parentPreview.getAbsoluteY();
        int pw = parentPreview.getWidth();
        int ph = parentPreview.getHeight();
        int sourceW = source == null || source.getWidth() < 1 ? Math.max(48, pw / 5) : source.getWidth();
        int sourceH = source == null || source.getHeight() < 1 ? Math.max(32, ph / 8) : source.getHeight();

        // CENTER normally covers every pixel left over by BorderLayout.  If component hit-testing
        // runs first, that makes empty EAST/WEST (and often NORTH/SOUTH) impossible to reach.
        // Resolve intentional edge bands first, then use the component under the pointer for the
        // central area.  The bands scale with the dragged component but remain generous enough to
        // use with a mouse.
        String edgeRegion = borderEdgeRegion(px, py, pw, ph, sourceW, sourceH, x, y);
        if (edgeRegion != null) return edgeRegion;

        for (int i = 0; i < parent.getNumChildren(); i++) {
            Object childValue = parent.getChildAt(i);
            if (!(childValue instanceof Element) || ((Element) childValue) == dragged || !"component".equals(((Element) childValue).getTagName())) continue;
            Component childPreview = componentForElement(canvasHost, ((Element) childValue));
            if (childPreview != null && x >= childPreview.getAbsoluteX() && x <= childPreview.getAbsoluteX() + childPreview.getWidth()
                    && y >= childPreview.getAbsoluteY() && y <= childPreview.getAbsoluteY() + childPreview.getHeight()) {
                return GuiDocument.effectiveBorderConstraint(parent, ((Element) childValue));
            }
        }
        return "Center";
    }

    static String borderEdgeRegion(int px, int py, int pw, int ph, int sourceW, int sourceH, int x, int y) {
        int horizontalBand = Math.min(Math.max(Math.max(64, sourceW), pw * 30 / 100), Math.max(1, pw * 40 / 100));
        int verticalBand = Math.min(Math.max(Math.max(44, sourceH), ph * 22 / 100), Math.max(1, ph * 35 / 100));
        int north = y - py;
        int south = py + ph - y;
        int west = x - px;
        int east = px + pw - x;
        String region = null;
        double score = Double.MAX_VALUE;
        if (north >= 0 && north <= verticalBand) { region = "North"; score = (double) north / verticalBand; }
        if (south >= 0 && south <= verticalBand && (double) south / verticalBand < score) {
            region = "South"; score = (double) south / verticalBand;
        }
        if (west >= 0 && west <= horizontalBand && (double) west / horizontalBand < score) {
            region = "West"; score = (double) west / horizontalBand;
        }
        if (east >= 0 && east <= horizontalBand && (double) east / horizontalBand < score) region = "East";
        return region;
    }

    private void resolveLayeredSnap(DropPlan plan, Component source, int x, int y) {
        Component parentComponent = componentForElement(canvasHost, plan.parent);
        if (!(parentComponent instanceof Container)) return;
        int contentW = contentWidth(((Container) parentComponent));
        int contentH = contentHeight(((Container) parentComponent));
        int width = source == null ? Math.max(80, contentW / 6)
                : source.getWidth() > 0 ? source.getWidth() : Math.max(1, source.getPreferredW());
        int height = source == null ? Math.max(36, contentH / 12)
                : source.getHeight() > 0 ? source.getHeight() : Math.max(1, source.getPreferredH());
        int desiredX = Math.max(contentX(((Container) parentComponent)), Math.min(x, contentX(((Container) parentComponent)) + contentW - width));
        int desiredY = Math.max(contentY(((Container) parentComponent)), Math.min(y, contentY(((Container) parentComponent)) + contentH - height));
        SnapResult horizontal = snapAxis(((Container) parentComponent), source, desiredX, width, true);
        SnapResult vertical = snapAxis(((Container) parentComponent), source, desiredY, height, false);
        plan.snapX = horizontal.position;
        plan.snapY = vertical.position;
        plan.snapW = width;
        plan.snapH = height;
        plan.horizontalSnap = horizontal;
        plan.verticalSnap = vertical;
        if (horizontal.description != null && vertical.description != null) {
            plan.snapDescription = horizontal.description + " • " + vertical.description;
        } else {
            plan.snapDescription = horizontal.description == null ? vertical.description : horizontal.description;
        }
    }

    private SnapResult snapAxis(Container parent, Component source, int desired, int size, boolean horizontal) {
        List<SnapCandidate> candidates = new ArrayList<>();
        int start = horizontal ? contentX(parent) : contentY(parent);
        int length = horizontal ? contentWidth(parent) : contentHeight(parent);
        candidates.add(new SnapCandidate(start, horizontal ? "dock left" : "dock top", null, "parentStart"));
        candidates.add(new SnapCandidate(start + length - size, horizontal ? "dock right" : "dock bottom", null, "parentEnd"));
        candidates.add(new SnapCandidate(start + (length - size) / 2,
                horizontal ? "center horizontally" : "center vertically", null, "parentCenter"));
        int gap = Math.max(6, Display.getInstance().convertToPixels(1));
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component sibling = parent.getComponentAt(i);
            if (sibling == source || sibling == boxDropSpacer || sibling.getClientProperty("gui.element") == null) continue;
            Element siblingElement = (Element) sibling.getClientProperty("gui.element");
            int siblingStart = horizontal ? sibling.getAbsoluteX() : sibling.getAbsoluteY();
            int siblingSize = horizontal ? sibling.getWidth() : sibling.getHeight();
            String name = sibling.getName() == null ? "component" : sibling.getName().replace("preview.", "");
            candidates.add(new SnapCandidate(siblingStart, "align start with " + name, siblingElement, "alignStart"));
            candidates.add(new SnapCandidate(siblingStart + siblingSize - size, "align end with " + name, siblingElement, "alignEnd"));
            candidates.add(new SnapCandidate(siblingStart + (siblingSize - size) / 2,
                    "align center with " + name, siblingElement, "alignCenter"));
            candidates.add(new SnapCandidate(siblingStart + siblingSize + gap, "space after " + name, siblingElement, "after"));
            candidates.add(new SnapCandidate(siblingStart - size - gap, "space before " + name, siblingElement, "before"));
            if (!horizontal) {
                int sourceBaseline = source == null ? -1 : source.getBaseline(
                        source.getWidth() > 0 ? source.getWidth() : source.getPreferredW(),
                        source.getHeight() > 0 ? source.getHeight() : source.getPreferredH());
                int siblingBaseline = sibling.getBaseline(sibling.getWidth(), sibling.getHeight());
                if (sourceBaseline >= 0 && siblingBaseline >= 0) {
                    candidates.add(new SnapCandidate(sibling.getAbsoluteY() + siblingBaseline - sourceBaseline,
                            "align baseline with " + name, siblingElement, "baseline"));
                }
            }
        }
        int threshold = Math.max(8, Display.getInstance().convertToPixels(1.5f));
        int best = desired;
        int bestDistance = threshold + 1;
        SnapCandidate selected = null;
        for (int i = 0; i < candidates.size(); i++) {
            SnapCandidate candidate = candidates.get(i);
            int distance = Math.abs(candidate.position - desired);
            if (distance < bestDistance) {
                best = candidate.position;
                bestDistance = distance;
                selected = candidate;
            }
        }
        best = Math.max(start, Math.min(best, start + length - size));
        if (bestDistance > threshold) selected = null;
        return new SnapResult(best, selected == null ? null : selected.description,
                selected == null ? null : selected.reference, selected == null ? null : selected.kind);
    }

    private String firstAvailableBorderConstraint(Element parent, Element excluding) {
        String[] constraints = {"Center", "North", "South", "West", "East"};
        for (String candidate : constraints) {
            if (GuiDocument.childAtBorderConstraint(parent, candidate, excluding) == null) return candidate;
        }
        return excluding != null && document.parentOf(excluding) == parent
                ? GuiDocument.effectiveBorderConstraint(parent, excluding) : "Center";
    }

    boolean applyDropPlan(Element dragged, DropPlan plan, int x, int y) {
        if (document == null || plan == null || plan.document != document
                || !document.containsElement(dragged)
                || !document.containsElement(plan.parent)
                || !document.containsElement(plan.target)
                || (plan.occupied != null && !document.containsElement(plan.occupied))) return false;
        document.beginTransaction();
        try {
            return applyDropPlanImpl(dragged, plan, x, y);
        } finally {
            document.endTransaction();
        }
    }

    private boolean applyDropPlanImpl(Element dragged, DropPlan plan, int x, int y) {
        Element oldParent = document.parentOf(dragged);
        if ("TableLayout".equals(plan.layout) && plan.tableCell != null) {
            return applyTableDrop(dragged, plan, oldParent);
        }
        int oldIndex = document.componentIndex(oldParent, dragged);
        String oldLayout = oldParent == null ? "" : value(oldParent, "layout", "BoxLayout");
        String oldLayeredInsets = dragged.getAttribute("layeredInsets");
        String oldConstraint = oldParent == null || !"BorderLayout".equals(value(oldParent, "layout", "BoxLayout"))
                ? null : GuiDocument.effectiveBorderConstraint(oldParent, dragged);
        // The cell the dragged component is about to leave, so a displaced sibling can take it.
        String vacatedRow = dragged.getAttribute("tableRow");
        String vacatedColumn = dragged.getAttribute("tableColumn");
        if (plan.occupied != null && oldParent == plan.parent) {
            document.select(plan.occupied);
            document.setAttribute("layoutConstraint", oldConstraint);
            document.select(dragged);
            document.setAttribute("layoutConstraint", plan.constraint);
            return true;
        }
        if (plan.occupied != null) {
            int destinationIndex = document.componentIndex(plan.parent, plan.occupied);
            document.select(plan.occupied);
            if (!document.moveSelectedToParent(oldParent, oldIndex)) return false;
            if ("BorderLayout".equals(oldLayout)) {
                document.setAttribute("layoutConstraint", oldConstraint);
                document.setAttribute("layeredInsets", null);
            } else if ("LayeredLayout".equals(oldLayout)) {
                document.setAttribute("layoutConstraint", null);
                document.setAttribute("layeredInsets", oldLayeredInsets);
            } else if ("TableLayout".equals(oldLayout)) {
                // Without a cell the displaced component falls back to one derived from sibling
                // order, which collides with an existing child whenever the table's XML order and
                // its explicit coordinates disagree -- two components in one cell, in the preview
                // and in the generated source. It takes the cell the dragged component vacated.
                document.setAttribute("layoutConstraint", null);
                document.setAttribute("layeredInsets", null);
                if (vacatedRow != null && vacatedColumn != null) {
                    document.setAttribute("tableRow", vacatedRow);
                    document.setAttribute("tableColumn", vacatedColumn);
                } else {
                    int[] free = firstFreeTableCell(oldParent, dragged, plan.occupied);
                    document.setAttribute("tableRow", String.valueOf(free[0]));
                    document.setAttribute("tableColumn", String.valueOf(free[1]));
                }
            } else {
                document.setAttribute("layoutConstraint", null);
                document.setAttribute("layeredInsets", null);
            }
            document.select(dragged);
            if (!document.moveSelectedToParent(plan.parent, destinationIndex)) return false;
        }
        document.select(dragged);
        // A positional change inside a LayeredLayout must not also change stacking/XML order.
        // Apart from being surprising, that made commit differ from the glass simulation and
        // could cause a referenced sibling chain to be laid out in a different pass. Moving to a
        // different parent still needs a structural move; reordering within the same guided
        // parent belongs to the explicit tree/z-order commands.
        boolean sameGuidedParent = "LayeredLayout".equals(plan.layout) && oldParent == plan.parent;
        boolean moved = plan.occupied != null || sameGuidedParent || document.moveSelectedTo(plan.target, plan.after);
        if (!moved && document.parentOf(dragged) != plan.parent) return false;
        // Guided references only resolve among a parent's own children, so a sibling left pointing
        // at a component that moved to another container resolves to null on the next refresh and
        // jumps or resizes. Drop those relationships as part of the same move.
        if (oldParent != null && oldParent != plan.parent) {
            document.detachReferencesWithin(oldParent, dragged);
        }
        document.select(dragged);
        if ("BorderLayout".equals(plan.layout)) {
            document.setAttribute("layoutConstraint", plan.constraint);
            document.setAttribute("layeredInsets", null);
        } else if ("LayeredLayout".equals(plan.layout)) {
            document.setAttribute("layoutConstraint", null);
            Component parentPreview = componentForElement(canvasHost, plan.parent);
            if (parentPreview != null && parentPreview.getWidth() > 0 && parentPreview.getHeight() > 0) {
                Component source = componentForElement(canvasHost, dragged);
                int width = plan.snapW > 0 ? plan.snapW
                        : source == null || source.getWidth() < 1 ? Math.max(1, parentPreview.getWidth() / 5) : source.getWidth();
                int height = plan.snapH > 0 ? plan.snapH
                        : source == null || source.getHeight() < 1 ? Math.max(1, parentPreview.getHeight() / 10) : source.getHeight();
                if (plan.horizontalSnap != null || plan.verticalSnap != null) {
                    prepareGuidedCycleBreak(document, dragged, plan);
                    persistGuidedConstraints(document, dragged, plan, (Container) parentPreview, source, width, height);
                    return true;
                }
                int contentW = contentWidth(parentPreview);
                int contentH = contentHeight(parentPreview);
                int marginLeft = source == null ? 0 : source.getStyle().getMarginLeftNoRTL();
                int marginRight = source == null ? 0 : source.getStyle().getMarginRightNoRTL();
                int marginTop = source == null ? 0 : source.getStyle().getMarginTop();
                int marginBottom = source == null ? 0 : source.getStyle().getMarginBottom();
                int leftPx = Math.max(0, plan.snapX - contentX(parentPreview) - marginLeft);
                int topPx = Math.max(0, plan.snapY - contentY(parentPreview) - marginTop);
                int rightPx = Math.max(0, contentW - leftPx - width - marginLeft - marginRight);
                int bottomPx = Math.max(0, contentH - topPx - height - marginTop - marginBottom);
                document.setAttribute("layeredInsets", topPx + "px " + rightPx + "px "
                        + bottomPx + "px " + leftPx + "px");
            }
        } else if ("TableLayout".equals(plan.layout)) {
            document.setAttribute("layoutConstraint", null);
            document.setAttribute("layeredInsets", null);
            normalizeTableCells(plan.parent);
            document.select(dragged);
        } else {
            document.setAttribute("layoutConstraint", null);
            document.setAttribute("layeredInsets", null);
        }
        return true;
    }

    /**
     * Commits a table drop as an explicit cell assignment. Only the dragged component and, when the
     * aimed cell was taken, its previous occupant change cells; every other child keeps the cell it
     * had. XML order is left alone as well, because in a table it carries no layout meaning and
     * reordering it would churn the generated source for no visible reason.
     */
    private boolean applyTableDrop(Element dragged, DropPlan plan, Element oldParent) {
        int row = plan.tableCell[0];
        int column = plan.tableCell[1];
        Integer vacatedRow = parseInteger(dragged.getAttribute("tableRow"));
        Integer vacatedColumn = parseInteger(dragged.getAttribute("tableColumn"));
        // Validate BEFORE touching the document. endTransaction() commits whatever happened rather
        // than rolling back, and a false return does not refresh the canvas, so a check placed
        // after the reparent or the occupant's reassignment would leave a visibly rejected drop
        // recorded in the saved form. Anything added here that can refuse the drop belongs above
        // the first setAttribute, not below it.
        if (!draggedSpanFits(plan.parent, dragged, plan.occupied, row, column)) {
            setStatus("That cell cannot hold this component's span");
            return false;
        }
        // The occupant's destination is decided here, before anything moves, for the same reason:
        // the search can come back empty, and refusing the drop after moveSelectedToParent() has
        // reparented the dragged component leaves that reparent committed by endTransaction().
        int[] destination = null;
        if (plan.occupied != null) {
            boolean canSwap = oldParent == plan.parent && vacatedRow != null && vacatedColumn != null
                    && spanFitsAt(plan.parent, plan.occupied, dragged, vacatedRow.intValue(), vacatedColumn.intValue());
            destination = canSwap ? new int[]{vacatedRow.intValue(), vacatedColumn.intValue()}
                    : firstFreeRectangle(plan.parent, plan.occupied, dragged, row, column,
                            Math.max(1, integer(dragged.getAttribute("tableVerticalSpan"), 1)),
                            Math.max(1, integer(dragged.getAttribute("tableHorizontalSpan"), 1)));
            if (destination == null) {
                setStatus("No free cell in this table can hold " + value(plan.occupied, "name", "that component"));
                return false;
            }
        }
        if (oldParent != plan.parent) {
            document.select(dragged);
            if (!document.moveSelectedToParent(plan.parent, componentChildren(plan.parent).size())) return false;
            // The same cleanup the general drop path does, for the same reason: a guided reference
            // only resolves among its parent's own children, so a sibling still pointing at a
            // component that has moved into this table resolves to null on the next refresh and
            // jumps or resizes. Dropping into a table is not a reason to skip it.
            if (oldParent != null) document.detachReferencesWithin(oldParent, dragged);
        }
        if (plan.occupied != null) {
            document.select(plan.occupied);
            document.setAttribute("tableRow", String.valueOf(destination[0]));
            document.setAttribute("tableColumn", String.valueOf(destination[1]));
        }
        document.select(dragged);
        document.setAttribute("layoutConstraint", null);
        document.setAttribute("layeredInsets", null);
        document.setAttribute("tableRow", String.valueOf(row));
        document.setAttribute("tableColumn", String.valueOf(column));
        normalizeTableCells(plan.parent);
        document.select(dragged);
        return true;
    }

    /**
     * Whether the dragged component's span rectangle fits the table at the given anchor and is
     * clear of the siblings that remain there.
     *
     * @param parent the table
     * @param dragged the component being placed
     * @param displaced a component already being moved out of the way, or null
     * @param row the anchor row
     * @param column the anchor column
     * @return true when the whole rectangle is inside the table and unoccupied
     */
    private boolean draggedSpanFits(Element parent, Element dragged, Element displaced, int row, int column) {
        int rowSpan = Math.max(1, integer(dragged.getAttribute("tableVerticalSpan"), 1));
        int columnSpan = Math.max(1, integer(dragged.getAttribute("tableHorizontalSpan"), 1));
        if (rowSpan == 1 && columnSpan == 1) return true;
        return rectangleFree(parent, dragged, displaced, row, column, rowSpan, columnSpan);
    }

    /**
     * Whether a child could occupy the given rectangle: inside the declared table and clear of
     * every other child's rectangle.
     *
     * @param parent the table
     * @param child the child being placed
     * @param displaced a child already being moved elsewhere, or null
     * @param row the anchor row
     * @param column the anchor column
     * @param rowSpan rows covered
     * @param columnSpan columns covered
     * @return true when the rectangle is free
     */
    private boolean rectangleFree(Element parent, Element child, Element displaced,
            int row, int column, int rowSpan, int columnSpan) {
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        if (column + columnSpan > columns) return false;
        // Rows as well as columns: normalizeTableCells() grows the table from anchor cells only, so
        // a rectangle hanging off the bottom row is never repaired and reaches TableLayout intact.
        int rows = Math.max(1, integer(value(parent, "tableLayoutRows", "2"), 2));
        if (row + rowSpan > rows) return false;
        for (Element sibling : componentChildren(parent)) {
            if (sibling == child || sibling == displaced) continue;
            Integer childRow = parseInteger(sibling.getAttribute("tableRow"));
            Integer childColumn = parseInteger(sibling.getAttribute("tableColumn"));
            if (childRow == null || childColumn == null) continue;
            int childRowSpan = Math.max(1, integer(sibling.getAttribute("tableVerticalSpan"), 1));
            int childColumnSpan = Math.max(1, integer(sibling.getAttribute("tableHorizontalSpan"), 1));
            boolean rowsOverlap = row < childRow.intValue() + childRowSpan && childRow.intValue() < row + rowSpan;
            boolean columnsOverlap = column < childColumn.intValue() + childColumnSpan
                    && childColumn.intValue() < column + columnSpan;
            if (rowsOverlap && columnsOverlap) return false;
        }
        return true;
    }

    /**
     * Whether a child's own span rectangle fits at the given anchor.
     *
     * @param parent the table
     * @param child the child being placed
     * @param ignored a child to disregard, typically the one swapping with it
     * @param row the anchor row
     * @param column the anchor column
     * @return true when the rectangle is inside the table and free
     */
    private boolean spanFitsAt(Element parent, Element child, Element ignored, int row, int column) {
        return rectangleFree(parent, child, ignored, row, column,
                Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1)),
                Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1)));
    }

    /**
     * The first anchor, in row-major order, where a child's whole span rectangle fits.
     *
     * @param parent the table
     * @param child the child needing a home
     * @param ignored a child to disregard while testing
     * @return the anchor, or null when the table has no room for that rectangle
     */
    private int[] firstFreeRectangle(Element parent, Element child, Element ignored,
            int blockedRow, int blockedColumn, int blockedRowSpan, int blockedColumnSpan) {
        int rows = Math.max(1, integer(value(parent, "tableLayoutRows", "2"), 2));
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        int rowSpan = Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1));
        int columnSpan = Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1));
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                // The cell the dragged component is taking is not a destination for the occupant,
                // and rectangleFree() cannot see that: it skips the child it is placing, so the
                // occupant's current cell reads as free and would be handed straight back --
                // leaving both components on one anchor for normalizeTableCells() to shuffle.
                if (rectanglesIntersect(row, column, rowSpan, columnSpan,
                        blockedRow, blockedColumn, blockedRowSpan, blockedColumnSpan)) continue;
                if (spanFitsAt(parent, child, ignored, row, column)) return new int[]{row, column};
            }
        }
        return null;
    }

    /**
     * @return true when two cell rectangles share any cell
     */
    private static boolean rectanglesIntersect(int rowA, int columnA, int rowSpanA, int columnSpanA,
            int rowB, int columnB, int rowSpanB, int columnSpanB) {
        return rowA < rowB + rowSpanB && rowB < rowA + rowSpanA
                && columnA < columnB + columnSpanB && columnB < columnA + columnSpanA;
    }

    /** The first cell in row-major order that no sibling claims, growing past the last row if needed. */
    private int[] firstFreeTableCell(Element parent, Element... ignored) {
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        Set<String> taken = new LinkedHashSet<>();
        for (Element child : componentChildren(parent)) {
            boolean skip = false;
            for (Element candidate : ignored) skip = skip || child == candidate;
            if (skip) continue;
            Integer row = parseInteger(child.getAttribute("tableRow"));
            Integer column = parseInteger(child.getAttribute("tableColumn"));
            if (row == null || column == null) continue;
            // Every cell the sibling covers, not just the one it starts in: a displaced child
            // placed inside somebody else's span reflows or overlaps on the next rebuild.
            int rowSpan = Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1));
            int columnSpan = Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1));
            for (int r = row.intValue(); r < row.intValue() + rowSpan; r++) {
                for (int c = column.intValue(); c < column.intValue() + columnSpan; c++) {
                    taken.add(r + ":" + c);
                }
            }
        }
        for (int cursor = 0; ; cursor++) {
            int row = cursor / columns;
            int column = cursor % columns;
            if (!taken.contains(row + ":" + column)) return new int[]{row, column};
        }
    }

    private void persistGuidedConstraints(GuiDocument targetDocument, Element element, DropPlan plan, Container parent,
            Component source, int width, int height) {
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] references = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        String horizontalPolicy = GuidedLayoutSupport.horizontalPolicy(element);
        String verticalPolicy = GuidedLayoutSupport.verticalPolicy(element);
        String matchWidthName = value(element, "guidedMatchWidth", "");
        String matchHeightName = value(element, "guidedMatchHeight", "");
        Set<String> retainedReferences = new LinkedHashSet<>();
        if (plan.horizontalSnap != null && plan.horizontalSnap.reference != null) {
            retainedReferences.add(value(plan.horizontalSnap.reference, "name", ""));
        }
        if (plan.verticalSnap != null && plan.verticalSnap.reference != null) {
            retainedReferences.add(value(plan.verticalSnap.reference, "name", ""));
        }
        int tearDistance = Math.max(6, Display.getInstance().convertToPixels(1));
        boolean pulledAway = source == null || Math.abs(plan.snapX - source.getAbsoluteX())
                + Math.abs(plan.snapY - source.getAbsoluteY()) > tearDistance;
        int marginLeft = source == null ? 0 : source.getStyle().getMarginLeftNoRTL();
        int marginRight = source == null ? 0 : source.getStyle().getMarginRightNoRTL();
        int marginTop = source == null ? 0 : source.getStyle().getMarginTop();
        int marginBottom = source == null ? 0 : source.getStyle().getMarginBottom();
        int left = plan.snapX - contentX(parent) - marginLeft;
        int top = plan.snapY - contentY(parent) - marginTop;
        int right = contentWidth(parent) - left - width - marginLeft - marginRight;
        int bottom = contentHeight(parent) - top - height - marginTop - marginBottom;

        clearHorizontalReferences(references, positions);
        clearVerticalReferences(references, positions);
        targetDocument.select(element);
        targetDocument.setAttribute("guidedHorizontalAnchor", null);
        targetDocument.setAttribute("guidedVerticalAnchor", null);

        applyHorizontalPosition(targetDocument, plan.horizontalSnap, insets, references, positions, left, right, width, source);
        applyVerticalPosition(targetDocument, plan.verticalSnap, insets, references, positions, top, bottom, height, source);

        if (GuidedLayoutSupport.FILL.equals(horizontalPolicy) && pulledAway && retainedReferences.isEmpty()) {
            horizontalPolicy = GuidedLayoutSupport.FIXED;
            targetDocument.setAttribute("guidedMatchWidth", null);
        } else if (GuidedLayoutSupport.FILL.equals(horizontalPolicy)) {
            insets[3] = Math.max(0, left) + "px";
            insets[1] = Math.max(0, right) + "px";
            references[3] = references[1] = "-";
        } else if (GuidedLayoutSupport.MATCH.equals(horizontalPolicy)) {
            Element match = namedSibling(plan.parent, matchWidthName);
            if (pulledAway && !retainedReferences.contains(matchWidthName)) {
                horizontalPolicy = GuidedLayoutSupport.FIXED;
                targetDocument.setAttribute("guidedMatchWidth", null);
            } else if (match != null) {
                applyMatchedWidth(match, insets, references, positions, plan.snapX, width);
            } else {
                horizontalPolicy = GuidedLayoutSupport.FIXED;
                targetDocument.setAttribute("guidedMatchWidth", null);
            }
        }
        if (GuidedLayoutSupport.FIXED.equals(horizontalPolicy)) {
            stabilizeFixedHorizontalSpan(plan.horizontalSnap, insets, references, positions, width, source);
            targetDocument.setAttribute("guidedPreferredWidth", String.valueOf(Math.max(1, width)));
        } else if (GuidedLayoutSupport.PREFERRED.equals(horizontalPolicy)) {
            targetDocument.setAttribute("guidedPreferredWidth", null);
        }

        if ("baseline".equals(plan.verticalSnap == null ? null : plan.verticalSnap.kind)) {
            verticalPolicy = GuidedLayoutSupport.PREFERRED;
            targetDocument.setAttribute("guidedPreferredHeight", null);
        } else if (GuidedLayoutSupport.FILL.equals(verticalPolicy) && pulledAway && retainedReferences.isEmpty()) {
            verticalPolicy = GuidedLayoutSupport.FIXED;
            targetDocument.setAttribute("guidedMatchHeight", null);
        } else if (GuidedLayoutSupport.FILL.equals(verticalPolicy)) {
            insets[0] = Math.max(0, top) + "px";
            insets[2] = Math.max(0, bottom) + "px";
            references[0] = references[2] = "-";
        } else if (GuidedLayoutSupport.MATCH.equals(verticalPolicy)) {
            Element match = namedSibling(plan.parent, matchHeightName);
            if (pulledAway && !retainedReferences.contains(matchHeightName)) {
                verticalPolicy = GuidedLayoutSupport.FIXED;
                targetDocument.setAttribute("guidedMatchHeight", null);
            } else if (match != null) {
                applyMatchedHeight(match, insets, references, positions, plan.snapY, height);
            } else {
                verticalPolicy = GuidedLayoutSupport.FIXED;
                targetDocument.setAttribute("guidedMatchHeight", null);
            }
        }
        if (GuidedLayoutSupport.FIXED.equals(verticalPolicy)) {
            stabilizeFixedVerticalSpan(plan.verticalSnap, insets, references, positions, height, source);
            targetDocument.setAttribute("guidedPreferredHeight", String.valueOf(Math.max(1, height)));
        } else if (GuidedLayoutSupport.PREFERRED.equals(verticalPolicy)) {
            targetDocument.setAttribute("guidedPreferredHeight", null);
        }

        targetDocument.setAttribute("guidedHorizontalSize", horizontalPolicy);
        targetDocument.setAttribute("guidedVerticalSize", verticalPolicy);
        targetDocument.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
        targetDocument.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(
                references[0], references[1], references[2], references[3]));
        targetDocument.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(
                positions[0], positions[1], positions[2], positions[3]));
    }

    /**
     * An auto opposite inset normally supplies preferred size. Near a parent edge LayeredLayout
     * clamps that auto inset to zero and silently shrinks the component. Pair both sides with the
     * same reference anchor instead: the relationship remains responsive, while the distance
     * between the two constraints is the component's complete outer width.
     */
    private void stabilizeFixedHorizontalSpan(SnapResult snap, String[] insets, String[] refs,
            String[] positions, int width, Component source) {
        if (snap == null || snap.reference == null) return;
        String ref = value(snap.reference, "name", "-");
        int outer = Math.max(1, width + (source == null ? 0
                : source.getStyle().getMarginLeftNoRTL() + source.getStyle().getMarginRightNoRTL()));
        int gap = standardGap();
        if ("alignStart".equals(snap.kind)) {
            refs[1] = ref; positions[1] = "1"; insets[1] = (-outer) + "px";
        } else if ("alignEnd".equals(snap.kind)) {
            refs[1] = ref; positions[1] = "0"; insets[1] = "0px";
        } else if ("after".equals(snap.kind)) {
            refs[1] = ref; positions[1] = "0"; insets[1] = (-(outer + gap)) + "px";
        } else if ("before".equals(snap.kind)) {
            refs[3] = ref; positions[3] = "0"; insets[3] = (-(outer + gap)) + "px";
        }
    }

    private void stabilizeFixedVerticalSpan(SnapResult snap, String[] insets, String[] refs,
            String[] positions, int height, Component source) {
        if (snap == null || snap.reference == null || "baseline".equals(snap.kind)) return;
        String ref = value(snap.reference, "name", "-");
        int outer = Math.max(1, height + (source == null ? 0
                : source.getStyle().getMarginTop() + source.getStyle().getMarginBottom()));
        int gap = standardGap();
        if ("alignStart".equals(snap.kind)) {
            refs[2] = ref; positions[2] = "1"; insets[2] = (-outer) + "px";
        } else if ("alignEnd".equals(snap.kind)) {
            refs[2] = ref; positions[2] = "0"; insets[2] = "0px";
        } else if ("after".equals(snap.kind)) {
            refs[2] = ref; positions[2] = "0"; insets[2] = (-(outer + gap)) + "px";
        } else if ("before".equals(snap.kind)) {
            refs[0] = ref; positions[0] = "0"; insets[0] = (-(outer + gap)) + "px";
        }
    }

    private void applyHorizontalPosition(GuiDocument targetDocument, SnapResult snap, String[] insets, String[] refs,
            String[] positions, int left, int right, int width, Component source) {
        String kind = snap == null ? null : snap.kind;
        String ref = snap == null || snap.reference == null ? "-" : value(snap.reference, "name", "-");
        insets[1] = "auto";
        if ("parentEnd".equals(kind)) {
            insets[3] = "auto"; insets[1] = "0px";
        } else if ("parentCenter".equals(kind)) {
            insets[3] = "50%"; targetDocument.setAttribute("guidedHorizontalAnchor", "0.5");
        } else if ("alignStart".equals(kind)) {
            insets[3] = "0px"; refs[3] = ref; positions[3] = "0";
        } else if ("alignEnd".equals(kind)) {
            // A right inset referenced to a component can clip preferred width to the reference
            // box. Express equal right edges as a left edge measured backwards from the
            // reference's right edge so a position-only drag cannot resize the component.
            int outerWidth = Math.max(1, width + (source == null ? 0
                    : source.getStyle().getMarginLeftNoRTL() + source.getStyle().getMarginRightNoRTL()));
            insets[3] = (-outerWidth) + "px"; insets[1] = "auto";
            refs[3] = ref; positions[3] = "1";
        } else if ("alignCenter".equals(kind)) {
            insets[3] = "0%"; refs[3] = ref; positions[3] = "0.5";
            targetDocument.setAttribute("guidedHorizontalAnchor", "0.5");
        } else if ("after".equals(kind)) {
            insets[3] = standardGap() + "px"; refs[3] = ref; positions[3] = "1";
        } else if ("before".equals(kind)) {
            insets[3] = "auto"; insets[1] = standardGap() + "px"; refs[1] = ref; positions[1] = "1";
        } else {
            insets[3] = Math.max(0, left) + "px";
        }
    }

    private void applyVerticalPosition(GuiDocument targetDocument, SnapResult snap, String[] insets, String[] refs,
            String[] positions, int top, int bottom, int height, Component source) {
        String kind = snap == null ? null : snap.kind;
        String ref = snap == null || snap.reference == null ? "-" : value(snap.reference, "name", "-");
        insets[2] = "auto";
        if ("parentEnd".equals(kind)) {
            insets[0] = "auto"; insets[2] = "0px";
        } else if ("parentCenter".equals(kind)) {
            insets[0] = "50%"; targetDocument.setAttribute("guidedVerticalAnchor", "0.5");
        } else if ("alignStart".equals(kind)) {
            insets[0] = "0px"; refs[0] = ref; positions[0] = "0";
        } else if ("alignEnd".equals(kind)) {
            int outerHeight = Math.max(1, height + (source == null ? 0
                    : source.getStyle().getMarginTop() + source.getStyle().getMarginBottom()));
            insets[0] = (-outerHeight) + "px"; insets[2] = "auto";
            refs[0] = ref; positions[0] = "1";
        } else if ("alignCenter".equals(kind)) {
            insets[0] = "0%"; refs[0] = ref; positions[0] = "0.5";
            targetDocument.setAttribute("guidedVerticalAnchor", "0.5");
        } else if ("after".equals(kind)) {
            insets[0] = standardGap() + "px"; refs[0] = ref; positions[0] = "1";
        } else if ("before".equals(kind)) {
            insets[0] = "auto"; insets[2] = standardGap() + "px"; refs[2] = ref; positions[2] = "1";
        } else if ("baseline".equals(kind)) {
            insets[0] = "baseline"; insets[2] = "auto"; refs[0] = ref; positions[0] = "0";
        } else {
            insets[0] = Math.max(0, top) + "px";
        }
    }

    private void applyMatchedWidth(Element match, String[] insets, String[] refs, String[] positions,
            int absoluteX, int width) {
        applyMatchedWidth(match, componentForElement(canvasHost, match), insets, refs, positions, absoluteX, width);
    }

    private void applyMatchedWidth(Element match, Component target, String[] insets, String[] refs,
            String[] positions, int absoluteX, int width) {
        if (target == null) return;
        int delta = absoluteX - target.getAbsoluteX();
        String name = value(match, "name", "-");
        insets[3] = delta + "px";
        insets[1] = (-delta) + "px";
        refs[3] = refs[1] = name;
        positions[3] = positions[1] = "0";
    }

    private void applyMatchedHeight(Element match, String[] insets, String[] refs, String[] positions,
            int absoluteY, int height) {
        applyMatchedHeight(match, componentForElement(canvasHost, match), insets, refs, positions, absoluteY, height);
    }

    private void applyMatchedHeight(Element match, Component target, String[] insets, String[] refs,
            String[] positions, int absoluteY, int height) {
        if (target == null) return;
        int delta = absoluteY - target.getAbsoluteY();
        String name = value(match, "name", "-");
        insets[0] = delta + "px";
        insets[2] = (-delta) + "px";
        refs[0] = refs[2] = name;
        positions[0] = positions[2] = "0";
    }

    private Element namedSibling(Element parent, String name) {
        if (parent == null || name == null || name.length() == 0) return null;
        for (Element child : componentChildren(parent)) if (name.equals(child.getAttribute("name"))) return child;
        return null;
    }

    /** A component cannot be anchored to one of its own transitive dependents. Before installing
     * such a relationship, rebase the first dependent in each path onto the parent at its current
     * pixels. This preserves the downstream UI exactly and makes the requested target a stable
     * anchor instead of relying on LayeredLayout's circular-reference fallback. */
    private void prepareGuidedCycleBreak(GuiDocument targetDocument, Element targetDragged, DropPlan plan) {
        String draggedName = value(targetDragged, "name", "");
        if (draggedName.length() == 0) return;
        Set<String> requestedReferences = new LinkedHashSet<>();
        if (plan.horizontalSnap != null && plan.horizontalSnap.reference != null) {
            requestedReferences.add(value(plan.horizontalSnap.reference, "name", ""));
        }
        if (plan.verticalSnap != null && plan.verticalSnap.reference != null) {
            requestedReferences.add(value(plan.verticalSnap.reference, "name", ""));
        }
        Set<String> rebase = new LinkedHashSet<>();
        for (String requested : requestedReferences) {
            if (requested.length() == 0 || !dependencyReachable(document, draggedName, requested)) continue;
            for (Element candidate : document.components()) {
                String candidateName = value(candidate, "name", "");
                if (!incomingReferenceNames(document, candidateName).contains(draggedName)) continue;
                if (requested.equals(candidateName) || dependencyReachable(document, candidateName, requested)) {
                    rebase.add(candidateName);
                }
            }
        }
        for (String dependentName : rebase) {
            freezeDependencyAtCurrentBounds(targetDocument, dependentName, draggedName);
        }
    }

    private boolean dependencyReachable(GuiDocument sourceDocument, String from, String to) {
        if (from.equals(to)) return true;
        List<String> pending = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        pending.add(from);
        while (!pending.isEmpty()) {
            String current = pending.remove(0);
            if (!visited.add(current)) continue;
            for (Element candidate : sourceDocument.components()) {
                String name = value(candidate, "name", "");
                if (name.length() == 0 || !incomingReferenceNames(sourceDocument, name).contains(current)) continue;
                if (to.equals(name)) return true;
                pending.add(name);
            }
        }
        return false;
    }

    private void freezeDependencyAtCurrentBounds(GuiDocument targetDocument, String dependentName,
            String removedReference) {
        Element original = findElementNamed(document, dependentName);
        Element target = findElementNamed(targetDocument, dependentName);
        Component preview = original == null ? null : componentForElement(canvasHost, original);
        if (target == null || preview == null || preview.getParent() == null) return;
        Container parent = preview.getParent();
        String[] insets = GuidedLayoutSupport.insetValues(target);
        String[] refs = GuidedLayoutSupport.referenceNames(target);
        String[] positions = GuidedLayoutSupport.referencePositions(target);
        boolean horizontal = removedReference.equals(refs[1]) || removedReference.equals(refs[3])
                || removedReference.equals(value(target, "guidedMatchWidth", ""));
        boolean vertical = removedReference.equals(refs[0]) || removedReference.equals(refs[2])
                || removedReference.equals(value(target, "guidedMatchHeight", ""));
        targetDocument.select(target);
        if (horizontal) {
            insets[3] = Math.max(0, preview.getAbsoluteX() - contentX(parent)
                    - preview.getStyle().getMarginLeftNoRTL()) + "px";
            insets[1] = "auto";
            clearHorizontalReferences(refs, positions);
            targetDocument.setAttribute("guidedHorizontalAnchor", null);
            targetDocument.setAttribute("guidedMatchWidth", null);
            // Detaching an axis must freeze the complete rendered rectangle. A component
            // can currently render larger than its nominal preferred size because of theme
            // metrics, margins, or its old relationship. Falling back to preferred size here
            // resized it and pulled every downstream dependent along with it.
            targetDocument.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.FIXED);
            targetDocument.setAttribute("guidedPreferredWidth", String.valueOf(Math.max(1, preview.getWidth())));
        }
        if (vertical) {
            insets[0] = Math.max(0, preview.getAbsoluteY() - contentY(parent)
                    - preview.getStyle().getMarginTop()) + "px";
            insets[2] = "auto";
            clearVerticalReferences(refs, positions);
            targetDocument.setAttribute("guidedVerticalAnchor", null);
            targetDocument.setAttribute("guidedMatchHeight", null);
            targetDocument.setAttribute("guidedVerticalSize", GuidedLayoutSupport.FIXED);
            targetDocument.setAttribute("guidedPreferredHeight", String.valueOf(Math.max(1, preview.getHeight())));
        }
        targetDocument.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(
                insets[0], insets[1], insets[2], insets[3]));
        targetDocument.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(
                refs[0], refs[1], refs[2], refs[3]));
        targetDocument.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(
                positions[0], positions[1], positions[2], positions[3]));
    }

    private void showGuidedDropSimulation(Element dragged, DropPlan plan, Container parent, Component source) {
        GuidedSimulation simulation = simulateGuidedDrop(dragged, plan, parent, source);
        showSimulation(simulation);
    }

    private void showGuidedResizeSimulation(Element element, Container parent, Component source,
            ResizePlan plan, int edges) {
        GuidedSimulation simulation = simulateGuidedResize(element, parent, source, plan, edges);
        showSimulation(simulation);
    }

    private void showSimulation(GuidedSimulation simulation) {
        if (dragGuideOverlay == null) return;
        if (simulation == null) dragGuideOverlay.clearSimulation();
        else dragGuideOverlay.showSimulation(simulation.items, simulation.links, simulation.summary);
    }

    /** Runs a proposed guided drop against an isolated XML clone. The active document and undo
     * history remain untouched until pointer release. */
    GuidedSimulation simulateGuidedDrop(Element dragged, DropPlan plan, Container parent, Component source) {
        if (document == null || previewRoot == null || dragged == null || plan == null || !plan.valid
                || !"LayeredLayout".equals(plan.layout)) return null;
        GuiDocument simulated = GuiDocument.parse(document.path(), document.toXml());
        Element simulatedDragged = equivalentElement(simulated, dragged);
        Element simulatedParent = equivalentElement(simulated, plan.parent);
        if (simulatedDragged == null || simulatedParent == null) return null;
        if (simulated.parentOf(simulatedDragged) != simulatedParent) {
            Element simulatedTarget = equivalentElement(simulated, plan.target);
            simulated.select(simulatedDragged);
            if (simulatedTarget == null || !simulated.moveSelectedTo(simulatedTarget, plan.after)) return null;
        }
        int width = plan.snapW > 0 ? plan.snapW : source == null || source.getWidth() < 1
                ? Math.max(1, parent.getWidth() / 5) : source.getWidth();
        int height = plan.snapH > 0 ? plan.snapH : source == null || source.getHeight() < 1
                ? Math.max(1, parent.getHeight() / 10) : source.getHeight();
        prepareGuidedCycleBreak(simulated, simulatedDragged, plan);
        persistGuidedConstraints(simulated, simulatedDragged, plan, parent, source, width, height);
        return buildGuidedSimulation(simulated, value(dragged, "name", "component"));
    }

    /** Runs a proposed resize against an isolated XML clone, including all existing match and
     * positional references so its full cascade can be painted before commit. */
    GuidedSimulation simulateGuidedResize(Element element, Container parent, Component source,
            ResizePlan plan, int edges) {
        if (document == null || previewRoot == null || element == null || plan == null) return null;
        GuiDocument simulated = GuiDocument.parse(document.path(), document.toXml());
        Element simulatedElement = equivalentElement(simulated, element);
        if (simulatedElement == null) return null;
        boolean group = selectedElements.size() > 1 && selectedElements.contains(element)
                && selectedElementsShareGuidedParent();
        commitGuidedResize(simulated, simulatedElement, parent, source,
                group ? fixedReferenceResizePlan(plan, edges) : plan, edges);
        if (group) {
            for (Element selected : selectedElements) {
                if (selected == element) continue;
                Element simulatedSelected = equivalentElement(simulated, selected);
                Component preview = componentForElement(canvasHost, selected);
                if (simulatedSelected == null || preview == null) continue;
                if ((edges & 3) != 0) {
                    applyLayeredRelationship(simulated, simulatedSelected, simulatedElement, "matchWidth", preview);
                }
                if ((edges & 12) != 0) {
                    applyLayeredRelationship(simulated, simulatedSelected, simulatedElement, "matchHeight", preview);
                }
            }
            simulated.select(simulatedElement);
        }
        return buildGuidedSimulation(simulated, value(element, "name", "component"));
    }

    private GuidedSimulation buildGuidedSimulation(GuiDocument simulated, String activeName) {
        Component originalRoot = previewRoot;
        if (!(originalRoot instanceof Container) || originalRoot.getWidth() < 1 || originalRoot.getHeight() < 1) return null;
        Map<String, PreviewRect> before = previewBounds(document, (Container) originalRoot);
        Component rendered;
        try {
            if (projectTheme != null) UIManager.getInstance().setThemeProps(projectTheme);
            rendered = ComponentPreviewFactory.create(simulated.root(), null, simulationSelectionHandler());
            if (projectTheme != null) rendered.refreshTheme();
        } finally {
            if (builderTheme != null) UIManager.getInstance().setThemeProps(builderTheme);
        }
        ComponentPreviewFactory.stabilizeDesignStyles(rendered);
        rendered.setX(originalRoot.getAbsoluteX());
        rendered.setY(originalRoot.getAbsoluteY());
        rendered.setWidth(originalRoot.getWidth());
        rendered.setHeight(originalRoot.getHeight());
        layoutSimulation((Container) rendered);
        Map<String, PreviewRect> after = previewBounds(simulated, (Container) rendered);
        Set<String> changed = new LinkedHashSet<>();
        List<DragGuideOverlay.GlassItem> items = new ArrayList<>();
        for (Map.Entry<String, PreviewRect> entry : after.entrySet()) {
            String name = entry.getKey();
            PreviewRect oldRect = before.get(name);
            PreviewRect newRect = entry.getValue();
            if (oldRect == null) continue;
            boolean activeItem = name.equals(activeName);
            if (!activeItem && !oldRect.differs(newRect)) continue;
            if (oldRect.differs(newRect)) changed.add(name);
            items.add(new DragGuideOverlay.GlassItem(name,
                    oldRect.x, oldRect.y, oldRect.width, oldRect.height,
                    newRect.x, newRect.y, newRect.width, newRect.height, activeItem));
        }
        List<DragGuideOverlay.DependencyLink> links = dependencyLinks(simulated, after, changed, activeName);
        Map<String, String[]> originalPairs = dependencyPairs(document);
        Map<String, String[]> simulatedPairs = dependencyPairs(simulated);
        List<String> rebased = new ArrayList<>();
        Set<String> detachedFromActive = new LinkedHashSet<>();
        for (Map.Entry<String, String[]> entry : originalPairs.entrySet()) {
            if (simulatedPairs.containsKey(entry.getKey())) continue;
            String reference = entry.getValue()[0];
            String dependent = entry.getValue()[1];
            PreviewRect referenceBefore = before.get(reference);
            PreviewRect dependentAfter = after.get(dependent);
            if (referenceBefore != null && dependentAfter != null) {
                links.add(new DragGuideOverlay.DependencyLink(reference, dependent,
                        referenceBefore.x + referenceBefore.width / 2,
                        referenceBefore.y + referenceBefore.height / 2,
                        dependentAfter.x + dependentAfter.width / 2,
                        dependentAfter.y + dependentAfter.height / 2, true));
            }
            if (activeName.equals(dependent)) detachedFromActive.add(reference);
            else rebased.add(dependent + " from " + reference);
        }
        List<String> affected = new ArrayList<>();
        for (String name : changed) if (!name.equals(activeName)) affected.add(name);
        String summary = "Preview: " + activeName;
        if (changed.contains(activeName)) summary += " changes";
        if (!affected.isEmpty()) summary += " • also affects " + joinNames(affected);
        else summary += " • no dependent components change";
        if (!detachedFromActive.isEmpty()) summary += " • detaches from " + joinNames(new ArrayList<>(detachedFromActive));
        if (!rebased.isEmpty()) summary += " • keeps in place " + joinNames(rebased);
        return new GuidedSimulation(simulated, items, links, summary, changed);
    }

    private Map<String, String[]> dependencyPairs(GuiDocument targetDocument) {
        Map<String, String[]> result = new LinkedHashMap<>();
        for (Element dependent : targetDocument.components()) {
            String dependentName = value(dependent, "name", "");
            if (dependentName.length() == 0) continue;
            for (String reference : incomingReferenceNames(targetDocument, dependentName)) {
                String key = reference + "\n" + dependentName;
                result.put(key, new String[]{reference, dependentName});
            }
        }
        return result;
    }

    private Set<String> incomingReferenceNames(GuiDocument targetDocument, String componentName) {
        Set<String> result = new LinkedHashSet<>();
        Element element = findElementNamed(targetDocument, componentName);
        if (element == null) return result;
        for (String reference : GuidedLayoutSupport.referenceNames(element)) {
            if (reference != null && reference.length() > 0 && !"-".equals(reference)) result.add(reference);
        }
        String matchWidth = value(element, "guidedMatchWidth", "");
        String matchHeight = value(element, "guidedMatchHeight", "");
        if (matchWidth.length() > 0) result.add(matchWidth);
        if (matchHeight.length() > 0) result.add(matchHeight);
        return result;
    }

    private String joinNames(List<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            if (out.length() > 0) out.append(", ");
            out.append(name);
        }
        return out.toString();
    }

    private List<DragGuideOverlay.DependencyLink> dependencyLinks(GuiDocument simulated,
            Map<String, PreviewRect> bounds, Set<String> changed, String activeName) {
        List<DragGuideOverlay.DependencyLink> result = new ArrayList<>();
        Set<String> unique = new LinkedHashSet<>();
        for (Element dependent : simulated.components()) {
            String dependentName = value(dependent, "name", "");
            if (dependentName.length() == 0) continue;
            Set<String> references = new LinkedHashSet<>();
            for (String reference : GuidedLayoutSupport.referenceNames(dependent)) {
                if (reference != null && reference.length() > 0 && !"-".equals(reference)) references.add(reference);
            }
            String matchWidth = value(dependent, "guidedMatchWidth", "");
            String matchHeight = value(dependent, "guidedMatchHeight", "");
            if (matchWidth.length() > 0) references.add(matchWidth);
            if (matchHeight.length() > 0) references.add(matchHeight);
            for (String reference : references) {
                if (!changed.contains(dependentName) && !changed.contains(reference)
                        && !activeName.equals(dependentName) && !activeName.equals(reference)) continue;
                PreviewRect from = bounds.get(reference);
                PreviewRect to = bounds.get(dependentName);
                String key = reference + "\n" + dependentName;
                if (from == null || to == null || !unique.add(key)) continue;
                result.add(new DragGuideOverlay.DependencyLink(reference, dependentName,
                        from.x + from.width / 2, from.y + from.height / 2,
                        to.x + to.width / 2, to.y + to.height / 2));
            }
        }
        return result;
    }

    private Map<String, PreviewRect> previewBounds(GuiDocument targetDocument, Container root) {
        Map<String, PreviewRect> result = new LinkedHashMap<>();
        for (Element element : targetDocument.components()) {
            if (element == targetDocument.root()) continue;
            String name = value(element, "name", "");
            Component component = componentForElement(root, element);
            if (name.length() == 0 || component == null) continue;
            result.put(name, new PreviewRect(component.getAbsoluteX(), component.getAbsoluteY(),
                    component.getWidth(), component.getHeight()));
        }
        return result;
    }

    private void layoutSimulation(Container container) {
        container.layoutContainer();
        for (int i = 0; i < container.getComponentCount(); i++) {
            Component child = container.getComponentAt(i);
            if (child instanceof Container) layoutSimulation(((Container) child));
        }
    }

    private ComponentPreviewFactory.SelectionHandler simulationSelectionHandler() {
        return new ComponentPreviewFactory.SelectionHandler() {
            @Override public void selected(Element element) { }
            @Override public void dragPressed(Element element, Component source, int x, int y) { }
            @Override public boolean isDragActive() { return false; }
            @Override public void editContent(Element element) { }
        };
    }

    private Element equivalentElement(GuiDocument targetDocument, Element original) {
        if (original == null) return null;
        if (document != null && original == document.root()) return targetDocument.root();
        String name = value(original, "name", "");
        if (name.length() == 0) return null;
        return findElementNamed(targetDocument, name);
    }

    private Element findElementNamed(GuiDocument targetDocument, String name) {
        if (targetDocument == null || name == null || name.length() == 0) return null;
        for (Element candidate : targetDocument.components()) {
            if (name.equals(candidate.getAttribute("name"))) return candidate;
        }
        return null;
    }

    private void clearHorizontalReferences(String[] refs, String[] positions) {
        refs[1] = refs[3] = "-"; positions[1] = positions[3] = "0";
    }

    private void clearVerticalReferences(String[] refs, String[] positions) {
        refs[0] = refs[2] = "-"; positions[0] = positions[2] = "0";
    }

    private int standardGap() { return Math.max(6, Display.getInstance().convertToPixels(1)); }

    /**
     * Gives every child of a table a cell, without ever moving a child that already has one.
     *
     * <p>Reassigning cells from sibling order is what an implicit, code-first TableLayout does, and
     * it is wrong for a designer: dropping one component then renumbers every other cell, so the
     * whole table jumps to a layout nobody asked for. Cells are the user's placement decision, so
     * only components that have no cell yet, or whose cell collides with an earlier sibling, are
     * assigned one, and they take the first free cell in row-major order.
     */
    private void normalizeTableCells(Element parent) {
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        List<Element> children = componentChildren(parent);
        Set<String> taken = new LinkedHashSet<>();
        List<Element> unplaced = new ArrayList<>();
        for (Element child : children) {
            Integer row = parseInteger(child.getAttribute("tableRow"));
            Integer column = parseInteger(child.getAttribute("tableColumn"));
            int rowSpan = Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1));
            int columnSpan = Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1));
            // Every cell the placed child covers, not just its anchor: an unplaced sibling was
            // otherwise handed a cell inside somebody else's span and the rebuild reflowed both.
            if (row == null || column == null || row.intValue() < 0 || column.intValue() < 0
                    || column.intValue() + columnSpan > columns
                    || overlapsTaken(taken, row.intValue(), column.intValue(), rowSpan, columnSpan)) {
                unplaced.add(child);
                continue;
            }
            reserveCells(taken, row.intValue(), column.intValue(), rowSpan, columnSpan);
        }
        int cursor = 0;
        for (Element child : unplaced) {
            int rowSpan = Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1));
            int columnSpan = Math.min(columns,
                    Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1)));
            int row;
            int column;
            while (true) {
                row = cursor / columns;
                column = cursor % columns;
                if (column + columnSpan <= columns
                        && !overlapsTaken(taken, row, column, rowSpan, columnSpan)) break;
                cursor++;
            }
            reserveCells(taken, row, column, rowSpan, columnSpan);
            document.select(child);
            document.setAttribute("tableRow", String.valueOf(row));
            document.setAttribute("tableColumn", String.valueOf(column));
            if (columnSpan != Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1))) {
                document.setAttribute("tableHorizontalSpan", String.valueOf(columnSpan));
            }
        }
        growTableToFit(parent, taken);
    }

    /** @return true when any cell of the rectangle is already reserved */
    private static boolean overlapsTaken(Set<String> taken, int row, int column, int rowSpan, int columnSpan) {
        for (int r = row; r < row + rowSpan; r++) {
            for (int c = column; c < column + columnSpan; c++) {
                if (taken.contains(r + ":" + c)) return true;
            }
        }
        return false;
    }

    /** Reserves every cell of a rectangle, so a span blocks its whole area rather than one cell. */
    private static void reserveCells(Set<String> taken, int row, int column, int rowSpan, int columnSpan) {
        for (int r = row; r < row + rowSpan; r++) {
            for (int c = column; c < column + columnSpan; c++) {
                taken.add(r + ":" + c);
            }
        }
    }

    /** Widens the declared row count so no assigned cell falls outside the table and disappears. */
    private void growTableToFit(Element parent, Set<String> occupiedCells) {
        int requiredRows = 1;
        for (String cell : occupiedCells) {
            Integer row = parseInteger(cell.substring(0, cell.indexOf(':')));
            if (row != null) requiredRows = Math.max(requiredRows, row.intValue() + 1);
        }
        if (integer(value(parent, "tableLayoutRows", "2"), 2) < requiredRows) {
            document.select(parent);
            document.setAttribute("tableLayoutRows", String.valueOf(requiredRows));
        }
    }

    /**
     * The child occupying a cell, counting the rectangle a span covers rather than only the cell a
     * child starts in. Testing the anchor alone treated a covered cell as empty, so a drop there
     * was assigned a cell the span already owned and the rebuild overlapped or failed.
     *
     * @param parent the table
     * @param row the row being dropped on
     * @param column the column being dropped on
     * @param ignored a child to skip, typically the one being dragged
     * @return the child covering that cell, or null when it is genuinely free
     */
    private Element childAtTableCell(Element parent, int row, int column, Element ignored) {
        for (Element child : componentChildren(parent)) {
            if (child == ignored) continue;
            Integer childRow = parseInteger(child.getAttribute("tableRow"));
            Integer childColumn = parseInteger(child.getAttribute("tableColumn"));
            if (childRow == null || childColumn == null) continue;
            int rowSpan = Math.max(1, integer(child.getAttribute("tableVerticalSpan"), 1));
            int columnSpan = Math.max(1, integer(child.getAttribute("tableHorizontalSpan"), 1));
            if (row >= childRow.intValue() && row < childRow.intValue() + rowSpan
                    && column >= childColumn.intValue() && column < childColumn.intValue() + columnSpan) {
                return child;
            }
        }
        return null;
    }

    /**
     * The cell under the pointer, derived from the parent preview's own geometry rather than from
     * sibling order, so a drop lands where it was aimed.
     */
    int[] tableCellAt(Element parent, Component parentPreview, int x, int y) {
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        int rows = Math.max(1, integer(value(parent, "tableLayoutRows", "2"), 2));
        if (parentPreview == null || parentPreview.getWidth() < 1 || parentPreview.getHeight() < 1) {
            return new int[]{0, 0};
        }
        int width = Math.max(1, contentWidth(parentPreview));
        int height = Math.max(1, contentHeight(parentPreview));
        int column = ((x - contentX(parentPreview)) * columns) / width;
        int row = ((y - contentY(parentPreview)) * rows) / height;
        return new int[]{Math.max(0, Math.min(rows - 1, row)), Math.max(0, Math.min(columns - 1, column))};
    }

    private List<Element> componentChildren(Element parent) {
        List<Element> children = new ArrayList<>();
        if (parent == null) return children;
        for (int i = 0; i < parent.getNumChildren(); i++) {
            Object child = parent.getChildAt(i);
            if (child instanceof Element && "component".equals(((Element) child).getTagName())) children.add(((Element) child));
        }
        return children;
    }

    static final class DropPlan {
        GuiDocument document;
        Element target;
        Element parent;
        Element occupied;
        String layout;
        String constraint;
        String message;
        boolean after;
        boolean valid;
        int snapX;
        int snapY;
        int snapW;
        int snapH;
        String snapDescription;
        SnapResult horizontalSnap;
        SnapResult verticalSnap;
        /** {row, column} for a TableLayout drop; null for every other layout. */
        int[] tableCell;
    }

    static final class GuidedSimulation {
        final GuiDocument document;
        final List<DragGuideOverlay.GlassItem> items;
        final List<DragGuideOverlay.DependencyLink> links;
        final String summary;
        final Set<String> changedNames;

        GuidedSimulation(GuiDocument document, List<DragGuideOverlay.GlassItem> items,
                List<DragGuideOverlay.DependencyLink> links, String summary, Set<String> changedNames) {
            this.document = document;
            this.items = items;
            this.links = links;
            this.summary = summary;
            this.changedNames = changedNames;
        }
    }

    private static final class GroupMoveGeometry {
        final Container parent;
        final Map<Element, Component> previews;
        final int dx;
        final int dy;

        GroupMoveGeometry(Container parent, Map<Element, Component> previews, int dx, int dy) {
            this.parent = parent;
            this.previews = previews;
            this.dx = dx;
            this.dy = dy;
        }
    }

    private static final class PreviewRect {
        final int x, y, width, height;
        PreviewRect(int x, int y, int width, int height) {
            this.x = x; this.y = y; this.width = width; this.height = height;
        }
        boolean differs(PreviewRect other) {
            return other == null || Math.abs(x - other.x) > 1 || Math.abs(y - other.y) > 1
                    || Math.abs(width - other.width) > 1 || Math.abs(height - other.height) > 1;
        }
    }

    private static final class ResizeHit {
        final Element element;
        final Component component;
        final int edges;

        ResizeHit(Element element, Component component, int edges) {
            this.element = element;
            this.component = component;
            this.edges = edges;
        }
    }

    static final class ResizePlan {
        int x;
        int y;
        int width;
        int height;
        Element matchWidth;
        Element matchHeight;
        String horizontalDescription;
        String verticalDescription;
        String description;
        ResizePlan(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    static final class SnapResult {
        final int position;
        final String description;
        final Element reference;
        final String kind;
        SnapResult(int position, String description, Element reference, String kind) {
            this.position = position;
            this.description = description;
            this.reference = reference;
            this.kind = kind;
        }
    }

    private static final class SnapCandidate {
        final int position;
        final String description;
        final Element reference;
        final String kind;
        SnapCandidate(int position, String description, Element reference, String kind) {
            this.position = position;
            this.description = description;
            this.reference = reference;
            this.kind = kind;
        }
    }

    private static int contentX(Component component) {
        return component.getAbsoluteX() + component.getStyle().getPaddingLeftNoRTL();
    }

    private static int contentY(Component component) {
        return component.getAbsoluteY() + component.getStyle().getPaddingTop();
    }

    private static int contentWidth(Component component) {
        return Math.max(1, component.getWidth() - component.getStyle().getPaddingLeftNoRTL()
                - component.getStyle().getPaddingRightNoRTL());
    }

    private static int contentHeight(Component component) {
        return Math.max(1, component.getHeight() - component.getStyle().getPaddingTop()
                - component.getStyle().getPaddingBottom());
    }

    private Component componentForElement(Container root, Element element) {
        if (element == null) return null;
        for (int i = 0; i < root.getComponentCount(); i++) {
            Component component = root.getComponentAt(i);
            if (component.getClientProperty("gui.element") == element) return component;
            if (component instanceof Container) {
                Component nested = componentForElement(((Container) component), element);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    Element elementAt(Container root, int x, int y) {
        for (int i = root.getComponentCount() - 1; i >= 0; i--) {
            Component component = root.getComponentAt(i);
            int ax = component.getAbsoluteX();
            int ay = component.getAbsoluteY();
            if (x < ax || x > ax + component.getWidth() || y < ay || y > ay + component.getHeight()) continue;
            if (component instanceof Container) {
                Element nested = elementAt(((Container) component), x, y);
                if (nested != null) return nested;
            }
            Object element = component.getClientProperty("gui.element");
            if (element instanceof Element) return ((Element) element);
            Object dropTarget = component.getClientProperty("gui.dropTargetElement");
            if (dropTarget instanceof Element) return ((Element) dropTarget);
        }
        return null;
    }

    private Element activePreviewElementAt(int x, int y) {
        if (document == null || canvasHost == null) return null;
        Element hit = elementAt(canvasHost, x, y);
        return document.containsElement(hit) ? hit : null;
    }

    private Element designerDropTargetAt(Element dragged, int x, int y) {
        return normalizeDesignerDropTarget(dragged, activePreviewElementAt(x, y));
    }

    Element normalizeDesignerDropTarget(Element dragged, Element target) {
        if (dragged == null || target == null) return target;
        if (target == dragged || containsElementIdentity(dragged, target)) return document.parentOf(dragged);
        return target;
    }

    private boolean containsElementIdentity(Element ancestor, Element candidate) {
        if (ancestor == null || candidate == null) return false;
        for (int i = 0; i < ancestor.getNumChildren(); i++) {
            Object child = ancestor.getChildAt(i);
            if (child == candidate) return true;
            if (child instanceof Element && containsElementIdentity(((Element) child), candidate)) return true;
        }
        return false;
    }

    boolean isActiveDocumentElement(Element element) {
        return document != null && document.containsElement(element);
    }

    List<Element> selectedElementsSnapshot() {
        return new ArrayList<>(selectedElements);
    }

    Container canvasHostForTest() { return canvasHost; }

    /** The canvas layer carrying the Form UIID, or null when the root is a Container. */
    Container formSurfaceForTest() { return formSurfacePreview; }

    CodeEditor activeEditorForTest() { return activeCodeEditor; }

    /** Recompiles theme.css from disk and pushes it at the preview, as a live CSS edit does. */
    boolean reloadProjectCssForTest() {
        try {
            return applyProjectCss(ProjectIO.read(binding.cssFile()), new CodeEditor("css", ""));
        } catch (IOException ex) {
            return false;
        }
    }

    GuiDocument documentForTest() { return document; }

    private void cancelDesignerDrag() {
        designerDraggedElement = null;
        designerDragDocument = null;
        designerPaletteType = null;
        designerDragSource = null;
        designerSuppressAction = null;
        designerDragArmed = false;
        designerDragActive = false;
        guidedResizeElement = null;
        guidedResizeSource = null;
        guidedResizeArmed = false;
        guidedResizeActive = false;
        activeResizePlan = null;
        hideDropGuide();
    }

    private void refreshGuidedSelectionOverlay() {
        if (dragGuideOverlay == null || document == null || canvasHost == null) return;
        normalizeSelection();
        List<Component> components = new ArrayList<>();
        for (Element element : selectedElements) {
            Component component = componentForElement(canvasHost, element);
            if (component != null && "LayeredLayout".equals(document.parentLayout(element))) components.add(component);
        }
        Component primary = document.selected() == null ? null : componentForElement(canvasHost, document.selected());
        if (!components.isEmpty()) {
            dragGuideOverlay.showSelections(components, primary);
        } else {
            dragGuideOverlay.clearSelection();
        }
        refreshSelectionActions(components);
    }

    private void normalizeSelection() {
        if (document == null) {
            selectedElements.clear();
            return;
        }
        rebindSelectionToDocument();
        selectedElements.removeIf(element -> !document.containsElement(element));
        Element primary = document.selected();
        if (selectedElements.isEmpty() && primary != null && primary != document.root()) selectedElements.add(primary);
        if (!selectedElements.isEmpty() && !selectedElements.contains(primary)) {
            document.select(selectedElements.iterator().next());
        }
    }

    /**
     * Re-resolves the selection against the live tree by component name.
     *
     * <p>Undo and redo restore by reparsing, so every Element identity changes even though the
     * form is unchanged. Everything the editor holds -- the multi-selection here, and the drag
     * state cleared alongside it -- then refers to a tree the document has thrown away. Dropping
     * those entries would silently deselect after every undo; names are unique in a document, so
     * they survive the reparse and are the right key to re-resolve against.
     */
    private void rebindSelectionToDocument() {
        if (selectedElements.isEmpty()) return;
        List<Element> rebound = new ArrayList<>();
        for (Element element : selectedElements) {
            if (document.containsElement(element)) {
                rebound.add(element);
                continue;
            }
            String name = element.getAttribute("name");
            Element live = name == null ? null : findElementNamed(document, name);
            if (live != null) rebound.add(live);
        }
        if (rebound.equals(new ArrayList<>(selectedElements))) return;
        selectedElements.clear();
        selectedElements.addAll(rebound);
    }

    private void selectElement(Element element, boolean additive, String source) {
        if (document == null || element == null || !document.containsElement(element)) return;
        if (element == document.root()) {
            selectedElements.clear();
            document.select(element);
        } else if (additive) {
            if (selectedElements.contains(element)) {
                boolean removedReference = element == document.selected();
                selectedElements.remove(element);
                if (selectedElements.isEmpty()) document.select(document.root());
                else if (removedReference) document.select(selectedElements.iterator().next());
            } else {
                Element reference = selectedElements.contains(document.selected()) ? document.selected() : null;
                selectedElements.add(element);
                // Modifier-click grows the group without silently changing the component that
                // alignment and size actions use as their reference.
                document.select(reference == null ? element : reference);
            }
        } else if (selectedElements.size() > 1 && selectedElements.contains(element)) {
            // Keep the group intact when a selected member becomes the drag handle. Modifier
            // clicks still toggle membership; clicking an unselected component starts a new group.
            document.select(element);
        } else {
            selectedElements.clear();
            selectedElements.add(element);
            document.select(element);
        }
        recordAction("selection_changed", "component", value(element, "name", value(element, "type", "component")),
                "source", source, "additive", Boolean.valueOf(additive), "count", Integer.valueOf(selectedElements.size()));
        if (inspectorHost != null) refreshInspector();
        if (hierarchyPanel != null) refreshHierarchy();
        refreshGuidedSelectionOverlay();
        setStatus(selectedElements.size() > 1 ? selectedElements.size() + " components selected • reference: "
                + value(document.selected(), "name", "component")
                + " • click a selected component to change the reference"
                : selectedElements.isEmpty() ? "Selection cleared"
                : "Selected " + value(document.selected(), "name", value(document.selected(), "type", "component")) + " • drag to reposition");
    }

    private void refreshSelectionActions(List<Component> selectedComponents) {
        if (selectionActions == null || canvasOverlayHost == null) return;
        boolean show = selectedComponents != null && selectedComponents.size() > 1
                && selectedElementsShareGuidedParent();
        selectionActions.setVisible(show);
        if (!show) return;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (Component component : selectedComponents) {
            minX = Math.min(minX, component.getAbsoluteX());
            minY = Math.min(minY, component.getAbsoluteY());
            maxX = Math.max(maxX, component.getAbsoluteX() + component.getWidth());
        }
        int paletteWidth = Math.max(1, selectionActions.getPreferredW());
        int paletteHeight = Math.max(1, selectionActions.getPreferredH());
        int hostX = canvasOverlayHost.getAbsoluteX();
        int hostY = canvasOverlayHost.getAbsoluteY();
        int beside = maxX - hostX + 8;
        boolean fitsBeside = beside + paletteWidth <= canvasOverlayHost.getWidth() - 4;
        int left = fitsBeside ? beside : Math.max(4, Math.min(canvasOverlayHost.getWidth() - paletteWidth - 4,
                (minX + maxX - paletteWidth) / 2 - hostX));
        int top = fitsBeside ? Math.max(4, minY - hostY)
                : Math.max(4, minY - hostY - paletteHeight - 8);
        ((LayeredLayout) canvasOverlayHost.getLayout()).setInsets(selectionActions,
                top + "px auto auto " + left + "px");
        selectionActions.revalidate();
    }

    private boolean selectedElementsShareGuidedParent() {
        Element parent = null;
        for (Element element : selectedElements) {
            Element candidate = document.parentOf(element);
            if (candidate == null || !"LayeredLayout".equals(value(candidate, "layout", "BoxLayout"))) return false;
            if (parent == null) parent = candidate;
            else if (parent != candidate) return false;
        }
        return parent != null;
    }

    void autoScrollDuringDrag(int x, int y) {
        if (canvasHost == null) return;
        Component hit = deepestComponentAt(canvasHost, x, y);
        Container scrollable = hit instanceof Container ? (Container) hit : hit == null ? null : hit.getParent();
        while (scrollable != null && scrollable != canvasHost
                && !scrollable.isScrollableX() && !scrollable.isScrollableY()) scrollable = scrollable.getParent();
        if (scrollable == null || scrollable == canvasHost) return;
        int edge = Math.max(24, Display.getInstance().convertToPixels(3));
        int stepX = Math.max(18, scrollable.getWidth() / 12);
        int stepY = Math.max(18, scrollable.getHeight() / 12);
        if (scrollable.isScrollableX()) {
            if (x < scrollable.getAbsoluteX() + edge) {
                scrollable.scrollRectToVisible(Math.max(0, scrollable.getScrollX() - stepX),
                        scrollable.getScrollY(), 1, 1, null);
            } else if (x > scrollable.getAbsoluteX() + scrollable.getWidth() - edge) {
                scrollable.scrollRectToVisible(scrollable.getScrollX() + scrollable.getWidth() + stepX,
                        scrollable.getScrollY(), 1, 1, null);
            }
        }
        if (scrollable.isScrollableY()) {
            if (y < scrollable.getAbsoluteY() + edge) {
                scrollable.scrollRectToVisible(scrollable.getScrollX(),
                        Math.max(0, scrollable.getScrollY() - stepY), 1, 1, null);
            } else if (y > scrollable.getAbsoluteY() + scrollable.getHeight() - edge) {
                scrollable.scrollRectToVisible(scrollable.getScrollX(),
                        scrollable.getScrollY() + scrollable.getHeight() + stepY, 1, 1, null);
            }
        }
    }

    private Component deepestComponentAt(Container root, int x, int y) {
        for (int i = root.getComponentCount() - 1; i >= 0; i--) {
            Component component = root.getComponentAt(i);
            if (x < component.getAbsoluteX() || x > component.getAbsoluteX() + component.getWidth()
                    || y < component.getAbsoluteY() || y > component.getAbsoluteY() + component.getHeight()) continue;
            if (component instanceof Container) {
                Component nested = deepestComponentAt(((Container) component), x, y);
                if (nested != null) return nested;
            }
            return component;
        }
        return null;
    }

    private void refreshInspector() {
        inspectorHost.removeAll();
        Element selected = document.selected();
        Tabs tabs = new Tabs();
        tabs.setSwipeActivated(false);
        tabs.setUIID("BuilderInspectorTabs");
        tabs.addTab("Properties", propertiesTab(selected));
        tabs.addTab("Layout", layoutTab(selected));
        tabs.addTab("Events", eventsTab(selected));
        tabs.setSelectedIndex(Math.max(0, Math.min(2, inspectorTabIndex)), false);
        tabs.addSelectionListener((oldIndex, newIndex) -> inspectorTabIndex = newIndex);
        inspectorHost.add(BorderLayout.CENTER, tabs);
        inspectorHost.revalidate();
    }

    private Component propertiesTab(Element element) {
        Container fields = inspectorFields();
        String type = document.attribute("type", "Component");
        fields.add(new Label(type, "BuilderInspectorComponent"));
        fields.add(nameField());
        if (isFormLike(type)) {
            fields.add(propertyField("Title", "title"));
            fields.add(bindingStrategyPicker());
        }
        else if (hasText(type)) fields.add(propertyField("Text", "text"));
        if ("TextField".equals(type) || "TextArea".equals(type)) fields.add(propertyField("Hint", "hint"));
        fields.add(propertyField("UIID (CSS selector)", "uiid", document.effectiveUiid(element)));
        fields.add(booleanProperty("Enabled", "enabled", true));
        fields.add(booleanProperty("Visible", "visible", true));
        fields.add(booleanProperty("Right-to-left", "rtl", false));
        // Only offer what the preview and the generated source actually apply. Gap and ticker are
        // Label-family setters and alignment is not a SpanLabel one, so showing them everywhere let
        // the user change a value, dirty the document and save it while nothing moved.
        if (isLabelType(type) || "SpanLabel".equals(type)) {
            fields.add(propertyField("Icon/text gap", "gap", "2"));
        }
        if (isLabelType(type) || "TextField".equals(type) || "TextArea".equals(type)) {
            fields.add(pickerProperty("Alignment", "alignment", new String[]{"left", "center", "right"}, "left"));
        }
        if (isLabelType(type)) {
            fields.add(booleanProperty("Ticker when clipped", "tickerEnabled", false));
        }
        if ("Button".equals(type)) fields.add(booleanProperty("Toggle button", "toggle", false));
        if ("CheckBox".equals(type) || "RadioButton".equals(type)) fields.add(booleanProperty("Selected", "selected", false));
        if ("TextField".equals(type) || "TextArea".equals(type)) {
            // Validated, like the table sizes: an unrestricted field stored "garbage", the preview
            // fell back to its previous value and appendIntSetter() emitted nothing, so the canvas
            // showed 20 while the saved form used the runtime default and Save reported success.
            // The constructor's own values, read off the component on the canvas. A TextField has
            // 20 columns and a maximum of 124, a TextArea derives its columns from its text, and
            // none of them is what was shown here -- so the inspector described settings the saved
            // form would not have.
            fields.add(numericPropertyField("Columns", "columns", runtimeDefault(element, "columns", "20"), 1, 999));
            fields.add(numericPropertyField("Maximum length", "maxSize",
                    runtimeDefault(element, "maxSize", "124"), 0, 99999));
            fields.add(booleanProperty("Editable", "editable", true));
            fields.add(booleanProperty("Grow by content", "growByContent", true));
            fields.add(pickerProperty("Input constraint", "constraint",
                    new String[]{"ANY", "EMAILADDR", "PASSWORD", "NUMERIC", "URL"}, "ANY"));
        }
        if ("TextArea".equals(type)) {
            fields.add(numericPropertyField("Rows", "rows", runtimeDefault(element, "rows", "1"), 1, 999));
        }
        if ("Slider".equals(type)) {
            fields.add(numericPropertyField("Minimum", "minValue", "0", -99999, 99999));
            fields.add(numericPropertyField("Maximum", "maxValue", "100", -99999, 99999));
            fields.add(numericPropertyField("Progress", "progress",
                    runtimeDefault(element, "progress", "0"), -99999, 99999));
            fields.add(booleanProperty("Editable", "editable", false));
            fields.add(booleanProperty("Infinite progress", "infinite", false));
        }
        if ("Tabs".equals(type)) {
            // Bounded by the tabs that exist: the preview clamps an out-of-range value to the last
            // tab while appendGeneratedTabState() refuses to emit one at all, so the saved form
            // opened on the first tab and did not match the canvas.
            int tabCount = Math.max(1, GuiDocument.componentsIn(element).size());
            fields.add(numericPropertyField("Selected tab index", "selectedIndex", "0", 0, tabCount - 1));
            fields.add(pickerProperty("Tab placement", "tabPlacement",
                    new String[]{"top", "bottom", "left", "right"}, "top"));
        }
        if (GuiDocument.acceptsChildren(element)) {
            fields.add(booleanProperty("Scroll horizontally", "scrollableX", false));
            // The same default the preview uses, from the model rather than repeated here: the
            // checkbox read off for a Form whose content pane scrolls, so saving without touching
            // it looked like it would disable scrolling and did not.
            fields.add(booleanProperty("Scroll vertically", "scrollableY",
                    GuiDocument.defaultScrollableY(type)));
        }
        if (hasText(type) || isFormLike(type)) {
            Button inline = new Button("Edit content in place", material(FontImage.MATERIAL_EDIT, "BuilderInlineIcon"));
            inline.setUIID("BuilderSecondaryAction");
            inline.addActionListener(e -> editSelectedContent());
            fields.add(inline);
        }
        if (isFormLike(type)) {
            fields.add(fieldLabel("Toolbar commands"));
            fields.add(toolbarCommandsEditor());
        }
        Button css = new Button("Edit theme.css", material(FontImage.MATERIAL_COLOR_LENS, "BuilderInlineIcon"));
        css.setUIID("BuilderSecondaryAction");
        css.addActionListener(e -> openCss());
        fields.add(css);
        Button delete = new Button("Delete component", material(FontImage.MATERIAL_DELETE, "BuilderDangerIcon"));
        delete.setUIID("BuilderDangerAction");
        delete.setEnabled(element != document.root());
        delete.addActionListener(e -> { if (document.deleteSelected()) refreshEditor(); });
        fields.add(delete);
        return fields;
    }

    private Component bindingStrategyPicker() {
        Container field = new Container(BoxLayout.y());
        field.add(fieldLabel("Data binding"));
        String strategy = value(document.root(), "bindingStrategy", "properties");
        String selected = "bindable".equals(strategy) ? "@Bindable POJO"
                : "none".equals(strategy) ? "None" : "PropertyBusinessObject";
        Picker picker = stringPicker(new String[]{"None", "PropertyBusinessObject", "@Bindable POJO"}, selected);
        picker.addActionListener(e -> {
            String choice = picker.getSelectedString();
            String previous = value(document.root(), "bindingStrategy", "properties");
            String chosen = "None".equals(choice) ? "none"
                    : "@Bindable POJO".equals(choice) ? "bindable" : "properties";
            if (chosen.equals(previous)) return;
            document.select(document.root());
            document.setAttribute("bindingStrategy", chosen);
            syncBindingModel(chosen);
            setStatus("Binding strategy: " + choice + " • Java preview regenerated on open");
        });
        field.add(picker);
        return field;
    }

    /**
     * Keeps the binding model in step with a changed strategy.
     *
     * <p>The generated companion binds through {@code UiBinding} for a PropertyBusinessObject and
     * through {@code Binders.bind()} for a {@code @Bindable} POJO. A model left over from the other
     * strategy still compiles under the generic binder but throws {@code IllegalStateException} at
     * construction because no binder was generated for it, and in the opposite direction it fails
     * to compile. The model is the developer's own file, so it is regenerated only on request
     * rather than silently overwritten.
     *
     * @param strategy the strategy just selected
     */
    private void syncBindingModel(String strategy) {
        if (binding == null || binding.sourceDir() == null || document == null) return;
        String sourcePath = companionSourcePath();
        String modelPath = sourcePath.substring(0, sourcePath.length() - 5) + "Model.java";
        if ("none".equals(strategy)) {
            // Supersedes any pending rewrite: leaving it armed meant Save regenerated the model
            // under strategy "none" and replaced the developer's file with an empty disabled class,
            // while the status line said only that it was no longer referenced.
            regenerateModelFor = null;
            if (ProjectIO.exists(modelPath)) {
                setStatus("Binding disabled; " + modelPath.substring(modelPath.lastIndexOf('/') + 1)
                        + " is no longer referenced and can be deleted");
            }
            return;
        }
        if (!ProjectIO.exists(modelPath)) {
            // Deferred like a rewrite rather than written now: a model created at picker time is
            // generated from unsaved state, is left behind if the strategy change is abandoned, and
            // is skipped by Save afterwards because the file exists -- so any component added or
            // renamed in between never reaches it.
            regenerateModelFor = document;
            setStatus("The binding model will be created when you save");
            return;
        }
        if (cannotAskTheUser()) {
            // Keeping the model is the answer that loses nothing; the divergence check asks again
            // on the next interactive save.
            regenerateModelFor = null;
            setStatus("Kept the existing model; regenerate it from the toolbar if it no longer binds");
            return;
        }
        if (!com.codename1.ui.Dialog.show("Regenerate the binding model?",
                "The existing model was generated for the previous strategy and will not bind"
                + " correctly. Regenerate it when you save? Your own changes to that file are"
                + " replaced.", "Regenerate on save", "Keep mine")) {
            regenerateModelFor = null;
            setStatus("Kept the existing model; it may not bind under the new strategy");
            return;
        }
        // Deferred to Save, so the model and the companion change together. Writing it here left
        // the on-disk pair mismatched until the form happened to be saved -- and permanently so if
        // the picker change was undone or the form closed without saving.
        regenerateModelFor = document;
        setStatus("The binding model will be regenerated when you save");
    }

    /**
     * Rewrites the model alongside the companion, when this document's strategy change asked for
     * it.
     *
     * @param sourcePath the companion source path
     * @return false only when the rewrite was requested and could not be written; the caller must
     *     fail the save then, or the companion would describe a strategy the model on disk does not
     */
    private boolean regenerateModelIfRequested(String sourcePath) {
        if (regenerateModelFor != document) return true; //NOPMD CompareObjectsWithEquals
        regenerateModelFor = null;
        String modelPath = sourcePath.substring(0, sourcePath.length() - 5) + "Model.java";
        try {
            String regenerated = generatedModelSource();
            ProjectIO.write(modelPath, regenerated);
            // An open model pane still shows the previous strategy and its clean baseline still
            // refers to the old text, so the next Save there would write the stale model back over
            // what was just generated. Reopen it on the new content.
            // Only the model pane. This used to match any open editor, so changing strategy with
            // the companion source open replaced its buffer with the model and reopened it as the
            // source pane -- saving from there would have written the model over the form's Java.
            if ("model".equals(editorBufferKind) && activeEditorReopen != null) {
                editorBuffer = regenerated;
                editorBufferOnDisk = regenerated;
                reopenActiveEditor();
            }
            setStatus("Regenerated the binding model for the new strategy");
            return true;
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Model regeneration failed: " + ex.getMessage());
            // Put the request back: the strategy is still unreconciled, so the next save retries.
            regenerateModelFor = document;
            return false;
        }
    }

    /**
     * The document whose strategy change agreed to rewrite its model, or null when none has.
     *
     * <p>Held as the document rather than a boolean: switching forms and discarding used to leave a
     * bare flag set, and the next save of any other form consumed it and overwrote that form's
     * model with generated content.
     */
    private GuiDocument regenerateModelFor;

    private Component toolbarCommandsEditor() {
        Container commands = new Container(BoxLayout.y());
        for (Element command : document.commands()) {
            Container row = new Container(BoxLayout.y());
            row.setUIID("BuilderCommandCard");
            TextField name = new TextField(value(command, "name", "Command"));
            name.setHint("Command label");
            name.addDataChangedListener((t, i) -> document.setCommandAttribute(command, "name", name.getText()));
            Picker placement = stringPicker(new String[]{"left", "right", "overflow", "side"}, value(command, "placement", "right"));
            placement.addActionListener(e -> {
                document.setCommandAttribute(command, "placement", placement.getSelectedString());
                refreshEditor();
            });
            TextField event = new TextField(value(command, "actionEvent", "onCommand"));
            event.setHint("Event handler");
            event.addDataChangedListener((t, i) -> document.setCommandAttribute(command, "actionEvent", event.getText()));
            Button remove = new Button("Remove command");
            remove.setUIID("BuilderDangerAction");
            remove.addActionListener(e -> { document.removeCommand(command); refreshEditor(); });
            row.add(name).add(placement).add(event).add(remove);
            commands.add(row);
        }
        Button add = new Button("Add toolbar command", material(FontImage.MATERIAL_ADD, "BuilderInlineIcon"));
        add.setUIID("BuilderSecondaryAction");
        add.addActionListener(e -> { document.addCommand(); refreshEditor(); });
        commands.add(add);
        return commands;
    }

    private Component layoutTab(Element element) {
        Container fields = inspectorFields();
        if (element != document.root()) {
            Container order = new Container(new GridLayout(1, 2));
            Button earlier = new Button("Move earlier", material(FontImage.MATERIAL_ARROW_UPWARD, "BuilderInlineIcon"));
            Button later = new Button("Move later", material(FontImage.MATERIAL_ARROW_DOWNWARD, "BuilderInlineIcon"));
            earlier.setUIID("BuilderSecondaryAction");
            later.setUIID("BuilderSecondaryAction");
            earlier.addActionListener(e -> moveSelectedInParent(-1));
            later.addActionListener(e -> moveSelectedInParent(1));
            order.add(earlier).add(later);
            fields.add(fieldLabel("Order in parent"));
            fields.add(order);
        }
        // Tabs and Accordion build their own composite layout in both the preview and the
        // generated source, so the stored layout is never applied; offering the picker only let the
        // user dirty and save the document with no effect anywhere.
        String childType = value(element, "type", "Container");
        if (GuiDocument.acceptsChildren(element)
                && !"Tabs".equals(childType) && !"Accordion".equals(childType)) {
            Picker layout = stringPicker(new String[]{"BoxLayout", "BorderLayout", "FlowLayout", "GridLayout", "TableLayout", "LayeredLayout"}, document.attribute("layout", "BoxLayout"));
            layout.addActionListener(e -> changeLayout(element, layout));
            fields.add(fieldLabel("Container layout"));
            fields.add(layout);
            if ("BoxLayout".equals(document.attribute("layout", "BoxLayout"))) {
                Picker axis = stringPicker(new String[]{"Y", "X"}, document.attribute("boxLayoutAxis", "Y"));
                axis.addActionListener(e -> update("boxLayoutAxis", axis.getSelectedString()));
                fields.add(fieldLabel("Axis"));
                fields.add(axis);
            } else if ("GridLayout".equals(document.attribute("layout", "BoxLayout"))) {
                fields.add(numericPropertyField("Grid rows", "gridLayoutRows", "1", 1, 100));
                fields.add(numericPropertyField("Grid columns", "gridLayoutColumns", "2", 1, 100));
            } else if ("TableLayout".equals(document.attribute("layout", "BoxLayout"))) {
                // Shrinking below an existing child's cell leaves coordinates the rebuild still
                // hands to TableLayout: an out-of-range row grows the table only once and a column
                // not at all, so addLayoutComponent() indexes past tablePositions and the form
                // stops rendering. The floor is whatever is already occupied.
                fields.add(numericPropertyField("Table rows", "tableLayoutRows", "2",
                        Math.max(1, occupiedTableExtent(element, "tableRow", "tableVerticalSpan")), 100));
                fields.add(numericPropertyField("Table columns", "tableLayoutColumns", "2",
                        Math.max(1, occupiedTableExtent(element, "tableColumn", "tableHorizontalSpan")), 100));
            }
        }
        Picker constraint = stringPicker(new String[]{"", "North", "South", "East", "West", "Center"}, document.attribute("layoutConstraint", ""));
        // The occupant is moved out of the way, the way a drop into an occupied region does.
        // Storing the request alone let effectiveBorderConstraint() quietly relocate this child
        // instead, so the picker read Center while the canvas and the generated source both kept
        // it in North.
        constraint.addActionListener(e -> chooseBorderConstraint(element, constraint.getSelectedString()));
        fields.add(fieldLabel("Parent constraint"));
        fields.add(constraint);
        if ("LayeredLayout".equals(document.parentLayout(element))) {
            Element referenceElement = guidedReferenceElement(element);
            fields.add(fieldLabel("Alignment reference"));
            Picker reference = stringPicker(guidedReferenceNames(element), referenceElement == null
                    ? "Nearest component" : value(referenceElement, "name", "Nearest component"));
            reference.addActionListener(e -> {
                String selected = reference.getSelectedString();
                document.setAttribute("guidedReferenceTarget", "Nearest component".equals(selected) ? null : selected);
            });
            fields.add(reference);

            fields.add(fieldLabel("Horizontal size policy"));
            Picker horizontalPolicy = stringPicker(new String[]{"Preferred", "Fixed", "Fill parent", "Match reference"},
                    policyLabel(GuidedLayoutSupport.horizontalPolicy(element)));
            horizontalPolicy.addActionListener(e -> applyGuidedSizePolicy(true, policyValue(horizontalPolicy.getSelectedString())));
            fields.add(horizontalPolicy);
            fields.add(fieldLabel("Vertical size policy"));
            Picker verticalPolicy = stringPicker(new String[]{"Preferred", "Fixed", "Fill parent", "Match reference"},
                    policyLabel(GuidedLayoutSupport.verticalPolicy(element)));
            verticalPolicy.addActionListener(e -> applyGuidedSizePolicy(false, policyValue(verticalPolicy.getSelectedString())));
            fields.add(verticalPolicy);

            fields.add(fieldLabel("Align to reference"));
            Container align = new Container(new GridLayout(2, 3));
            align.add(layeredAction("Left", "alignLeft"));
            align.add(layeredAction("H center", "alignHCenter"));
            align.add(layeredAction("Right", "alignRight"));
            align.add(layeredAction("Top", "alignTop"));
            align.add(layeredAction("Baseline", "alignBaseline"));
            align.add(layeredAction("Bottom", "alignBottom"));
            fields.add(align);
            Container actions = new Container(new GridLayout(2, 2));
            actions.add(layeredAction("Same width", "matchWidth"));
            actions.add(layeredAction("Same height", "matchHeight"));
            actions.add(layeredAction("Fill width", "fillWidth"));
            actions.add(layeredAction("Fill height", "fillHeight"));
            fields.add(actions);
            fields.add(propertyField("Advanced insets (top right bottom left)", "layeredInsets", "auto auto auto auto"));
        } else if ("TableLayout".equals(document.parentLayout(element))) {
            // Capped at the cells left from the anchor, and additionally checked against the
            // siblings: a coordinate inside the table can still name a cell another child holds,
            // and TableLayout.addLayoutComponent() throws on the duplicate instead of laying it
            // out, which leaves the form unrenderable.
            final Element tableParent = document.parentOf(element);
            final Element cell = element;
            fields.add(numericPropertyField("Table row", "tableRow", "0", 0,
                    Math.max(0, tableRowLimit(tableParent)),
                    row -> rectangleFree(tableParent, cell, null, row,
                            integer(cell.getAttribute("tableColumn"), 0),
                            Math.max(1, integer(cell.getAttribute("tableVerticalSpan"), 1)),
                            Math.max(1, integer(cell.getAttribute("tableHorizontalSpan"), 1)))));
            fields.add(numericPropertyField("Table column", "tableColumn", "0", 0,
                    Math.max(0, tableColumnLimit(tableParent)),
                    column -> rectangleFree(tableParent, cell, null,
                            integer(cell.getAttribute("tableRow"), 0), column,
                            Math.max(1, integer(cell.getAttribute("tableVerticalSpan"), 1)),
                            Math.max(1, integer(cell.getAttribute("tableHorizontalSpan"), 1)))));
            fields.add(numericPropertyField("Horizontal span", "tableHorizontalSpan", "1", 1,
                    Math.max(1, spanRoom(tableParent, element, "tableColumn", "tableLayoutColumns")),
                    span -> rectangleFree(tableParent, cell, null,
                            integer(cell.getAttribute("tableRow"), 0),
                            integer(cell.getAttribute("tableColumn"), 0),
                            Math.max(1, integer(cell.getAttribute("tableVerticalSpan"), 1)), span)));
            fields.add(numericPropertyField("Vertical span", "tableVerticalSpan", "1", 1,
                    Math.max(1, spanRoom(tableParent, element, "tableRow", "tableLayoutRows")),
                    span -> rectangleFree(tableParent, cell, null,
                            integer(cell.getAttribute("tableRow"), 0),
                            integer(cell.getAttribute("tableColumn"), 0),
                            span, Math.max(1, integer(cell.getAttribute("tableHorizontalSpan"), 1)))));
            fields.add(numericPropertyField("Column width %", "tableWidth", "-1", -1, 100));
            fields.add(numericPropertyField("Row height %", "tableHeight", "-1", -1, 100));
        }
        fields.add(new SpanLabel("Guided Layout is the default free-form designer. Drag edges or corners to resize. Blue guides align edges and centers; the baseline guide keeps text aligned. Size policies remain responsive when the form changes size.", "BuilderHelp"));
        return fields;
    }

    private Button layeredAction(String label, String action) {
        Button button = new Button(label);
        button.setUIID("BuilderSecondaryAction");
        button.addActionListener(e -> applyLayeredAction(action));
        return button;
    }

    void applySelectionAction(String action) {
        normalizeSelection();
        if (selectedElements.isEmpty() || !selectedElementsShareGuidedParent()) {
            setStatus("Layout actions require components in the same Guided Layout container");
            return;
        }
        Element anchor = document.selected();
        if (anchor == null || !selectedElements.contains(anchor)) return;
        if (!"disconnect".equals(action) && selectedElements.size() < 2) return;
        document.beginTransaction();
        try {
            if ("disconnect".equals(action)) {
                for (Element element : new ArrayList<Element>(selectedElements)) disconnectGuidedElement(element);
            } else {
                for (Element element : new ArrayList<Element>(selectedElements)) {
                    if (element != anchor) applyLayeredRelationship(element, anchor, action);
                }
            }
            document.select(anchor);
        } finally {
            document.endTransaction();
        }
        recordAction("multi_selection_action", "action", action, "count", Integer.valueOf(selectedElements.size()),
                "anchor", value(anchor, "name", "component"));
        setStatus("disconnect".equals(action) ? "Disconnected " + selectedElements.size() + " components from layout relationships"
                : labelForLayeredAction(action) + " using reference " + value(anchor, "name", "component")
                        + " across " + selectedElements.size() + " components");
        if (workspace != null) refreshEditor();
    }

    private void applyLayeredRelationship(Element element, Element referenceElement, String action) {
        Component component = componentForElement(canvasHost, element);
        applyLayeredRelationship(document, element, referenceElement, action, component);
    }

    private void applyLayeredRelationship(GuiDocument targetDocument, Element element,
            Element referenceElement, String action, Component component) {
        if (component == null || referenceElement == null) return;
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] refs = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        String referenceName = value(referenceElement, "name", "-");
        targetDocument.select(element);
        if ("alignLeft".equals(action)) {
            insets[3] = "0px"; insets[1] = "auto"; refs[3] = referenceName; refs[1] = "-"; positions[3] = "0";
            targetDocument.setAttribute("guidedHorizontalAnchor", null);
        } else if ("alignHCenter".equals(action)) {
            insets[3] = "0%"; insets[1] = "auto"; refs[3] = referenceName; refs[1] = "-"; positions[3] = "0.5";
            targetDocument.setAttribute("guidedHorizontalAnchor", "0.5");
        } else if ("alignRight".equals(action)) {
            insets[3] = "auto"; insets[1] = "0px"; refs[3] = "-"; refs[1] = referenceName; positions[1] = "0";
            targetDocument.setAttribute("guidedHorizontalAnchor", null);
        } else if ("alignTop".equals(action)) {
            insets[0] = "0px"; insets[2] = "auto"; refs[0] = referenceName; refs[2] = "-"; positions[0] = "0";
            targetDocument.setAttribute("guidedVerticalAnchor", null);
        } else if ("alignBaseline".equals(action)) {
            insets[0] = "baseline"; insets[2] = "auto"; refs[0] = referenceName; refs[2] = "-"; positions[0] = "0";
            targetDocument.setAttribute("guidedVerticalSize", GuidedLayoutSupport.PREFERRED);
            targetDocument.setAttribute("guidedPreferredHeight", null);
        } else if ("alignBottom".equals(action)) {
            insets[0] = "auto"; insets[2] = "0px"; refs[0] = "-"; refs[2] = referenceName; positions[2] = "0";
            targetDocument.setAttribute("guidedVerticalAnchor", null);
        } else if ("matchWidth".equals(action)) {
            applyMatchedWidth(referenceElement, relationshipReferencePreview(targetDocument, referenceElement),
                    insets, refs, positions, component.getAbsoluteX(), component.getWidth());
            targetDocument.setAttribute("guidedMatchWidth", referenceName);
            targetDocument.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.MATCH);
        } else if ("matchHeight".equals(action)) {
            applyMatchedHeight(referenceElement, relationshipReferencePreview(targetDocument, referenceElement),
                    insets, refs, positions, component.getAbsoluteY(), component.getHeight());
            targetDocument.setAttribute("guidedMatchHeight", referenceName);
            targetDocument.setAttribute("guidedVerticalSize", GuidedLayoutSupport.MATCH);
        }
        targetDocument.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
        targetDocument.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(refs[0], refs[1], refs[2], refs[3]));
        targetDocument.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(
                positions[0], positions[1], positions[2], positions[3]));
    }

    private Component relationshipReferencePreview(GuiDocument targetDocument, Element referenceElement) {
        Element liveReference = targetDocument == document ? referenceElement
                : findElementNamed(document, value(referenceElement, "name", ""));
        return componentForElement(canvasHost, liveReference);
    }

    private void disconnectGuidedElement(Element element) {
        Component component = componentForElement(canvasHost, element);
        Element parentElement = document.parentOf(element);
        Component parentComponent = componentForElement(canvasHost, parentElement);
        if (component == null || !(parentComponent instanceof Container)) return;
        freezeGuidedElement(element, ((Container) parentComponent), component, component.getAbsoluteX(), component.getAbsoluteY());
    }

    private void freezeGuidedElement(Element element, Container parent, Component component, int absoluteX, int absoluteY) {
        int left = Math.max(0, absoluteX - contentX(parent) - component.getStyle().getMarginLeftNoRTL());
        int top = Math.max(0, absoluteY - contentY(parent) - component.getStyle().getMarginTop());
        document.select(element);
        document.setAttribute("layeredInsets", top + "px auto auto " + left + "px");
        document.setAttribute("guidedReferences", "- - - -");
        document.setAttribute("guidedReferencePositions", "0 0 0 0");
        document.setAttribute("guidedHorizontalAnchor", null);
        document.setAttribute("guidedVerticalAnchor", null);
        document.setAttribute("guidedMatchWidth", null);
        document.setAttribute("guidedMatchHeight", null);
        document.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.FIXED);
        document.setAttribute("guidedVerticalSize", GuidedLayoutSupport.FIXED);
        document.setAttribute("guidedPreferredWidth", String.valueOf(Math.max(1, component.getWidth())));
        document.setAttribute("guidedPreferredHeight", String.valueOf(Math.max(1, component.getHeight())));
    }

    private void moveSelectedInParent(int delta) {
        if (reorderSelectedInParent(delta)) refreshEditor();
    }

    boolean reorderSelectedInParent(int delta) {
        Element selected = document.selected();
        Element parent = document.parentOf(selected);
        boolean moved = false;
        document.beginTransaction();
        try {
            // In a table the neighbour must be identified before the move, because "the component
            // one step earlier" is the one whose cell the user wants; afterwards it is the
            // selection itself that sits at that index.
            Element neighbour = parent != null && "TableLayout".equals(value(parent, "layout", "BoxLayout"))
                    ? siblingBy(parent, selected, delta) : null;
            if (!document.moveSelectedBy(delta)) return false;
            moved = true;
            if (parent != null && "TableLayout".equals(value(parent, "layout", "BoxLayout"))) {
                // Swap the two cells rather than renumbering the table from sibling order: the
                // user asked these two components to trade places, not the rest to shuffle.
                if (neighbour != null && !swapTableCells(selected, neighbour)) {
                    // The XML order has already moved, so a refused swap has to take that with it
                    // rather than leave the child reordered but still in its old cell.
                    document.abortTransaction();
                    document.select(selected);
                    return false;
                }
                normalizeTableCells(parent);
                document.select(selected);
            }
        } finally {
            document.endTransaction();
        }
        return moved;
    }

    private Element siblingBy(Element parent, Element element, int delta) {
        List<Element> children = componentChildren(parent);
        int index = children.indexOf(element) + delta;
        return index < 0 || index >= children.size() ? null : children.get(index);
    }

    /**
     * Swaps two children's cells, refusing when either span would not fit where the other sits.
     *
     * <p>Reordering bypassed the span checks the drag path does, and normalizeTableCells accepts an
     * in-range anchor without looking at the rectangle, so moving a two-column child to the last
     * column truncated it at runtime with nothing reporting the problem.
     *
     * @param first one child
     * @param second the child to exchange cells with
     * @return true when the swap happened
     */
    private boolean swapTableCells(Element first, Element second) {
        Element parent = document.parentOf(first);
        Integer firstRow = parseInteger(first.getAttribute("tableRow"));
        Integer firstColumn = parseInteger(first.getAttribute("tableColumn"));
        Integer secondRow = parseInteger(second.getAttribute("tableRow"));
        Integer secondColumn = parseInteger(second.getAttribute("tableColumn"));
        if (parent == null || firstRow == null || firstColumn == null
                || secondRow == null || secondColumn == null) {
            return false;
        }
        if (!spanFitsAt(parent, first, second, secondRow.intValue(), secondColumn.intValue())
                || !spanFitsAt(parent, second, first, firstRow.intValue(), firstColumn.intValue())) {
            setStatus("Those cells cannot hold each other's spans");
            return false;
        }
        document.select(first);
        document.setAttribute("tableRow", String.valueOf(secondRow));
        document.setAttribute("tableColumn", String.valueOf(secondColumn));
        document.select(second);
        document.setAttribute("tableRow", String.valueOf(firstRow));
        document.setAttribute("tableColumn", String.valueOf(firstColumn));
        return true;
    }

    private void applyLayeredAction(String action) {
        Element element = document.selected();
        Element parentElement = document.parentOf(element);
        Component component = componentForElement(canvasHost, element);
        Component parentComponent = componentForElement(canvasHost, parentElement);
        if (component == null || !(parentComponent instanceof Container)) return;
        int leftPx = component.getAbsoluteX() - ((Container) parentComponent).getAbsoluteX();
        int topPx = component.getAbsoluteY() - ((Container) parentComponent).getAbsoluteY();
        int width = component.getWidth();
        int height = component.getHeight();
        Component reference = guidedReferenceComponent(element, ((Container) parentComponent), component);
        Element referenceElement = reference == null ? null : (Element) reference.getClientProperty("gui.element");
        if ((action.startsWith("align") || action.startsWith("match")) && referenceElement == null) {
            setStatus("Add another component before creating an alignment relationship");
            return;
        }
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] refs = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        String referenceName = referenceElement == null ? "-" : value(referenceElement, "name", "-");
        document.beginTransaction();
        try {
            if ("alignLeft".equals(action)) {
                insets[3] = "0px"; insets[1] = "auto"; refs[3] = referenceName; refs[1] = "-"; positions[3] = "0";
                document.setAttribute("guidedHorizontalAnchor", null);
            } else if ("alignHCenter".equals(action)) {
                insets[3] = "0%"; insets[1] = "auto"; refs[3] = referenceName; refs[1] = "-"; positions[3] = "0.5";
                document.setAttribute("guidedHorizontalAnchor", "0.5");
            } else if ("alignRight".equals(action)) {
                insets[3] = "auto"; insets[1] = "0px"; refs[3] = "-"; refs[1] = referenceName; positions[1] = "0";
                document.setAttribute("guidedHorizontalAnchor", null);
            } else if ("alignTop".equals(action)) {
                insets[0] = "0px"; insets[2] = "auto"; refs[0] = referenceName; refs[2] = "-"; positions[0] = "0";
                document.setAttribute("guidedVerticalAnchor", null);
            } else if ("alignBaseline".equals(action)) {
                insets[0] = "baseline"; insets[2] = "auto"; refs[0] = referenceName; refs[2] = "-"; positions[0] = "0";
                document.setAttribute("guidedVerticalSize", GuidedLayoutSupport.PREFERRED);
                document.setAttribute("guidedPreferredHeight", null);
            } else if ("alignBottom".equals(action)) {
                insets[0] = "auto"; insets[2] = "0px"; refs[0] = "-"; refs[2] = referenceName; positions[2] = "0";
                document.setAttribute("guidedVerticalAnchor", null);
            } else if ("matchWidth".equals(action)) {
                applyMatchedWidth(referenceElement, insets, refs, positions, component.getAbsoluteX(), component.getWidth());
                document.setAttribute("guidedMatchWidth", referenceName);
                document.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.MATCH);
            } else if ("matchHeight".equals(action)) {
                applyMatchedHeight(referenceElement, insets, refs, positions, component.getAbsoluteY(), component.getHeight());
                document.setAttribute("guidedMatchHeight", referenceName);
                document.setAttribute("guidedVerticalSize", GuidedLayoutSupport.MATCH);
            } else if ("fillWidth".equals(action)) {
                insets[3] = Math.max(0, component.getAbsoluteX() - contentX(((Container) parentComponent))) + "px";
                insets[1] = Math.max(0, contentX(((Container) parentComponent)) + contentWidth(((Container) parentComponent)) - component.getAbsoluteX() - component.getWidth()) + "px";
                refs[3] = refs[1] = "-";
                document.setAttribute("guidedHorizontalSize", GuidedLayoutSupport.FILL);
            } else if ("fillHeight".equals(action)) {
                insets[0] = Math.max(0, component.getAbsoluteY() - contentY(((Container) parentComponent))) + "px";
                insets[2] = Math.max(0, contentY(((Container) parentComponent)) + contentHeight(((Container) parentComponent)) - component.getAbsoluteY() - component.getHeight()) + "px";
                refs[0] = refs[2] = "-";
                document.setAttribute("guidedVerticalSize", GuidedLayoutSupport.FILL);
            }
            document.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
            document.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(refs[0], refs[1], refs[2], refs[3]));
            document.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(positions[0], positions[1], positions[2], positions[3]));
        } finally {
            document.endTransaction();
        }
        setStatus(labelForLayeredAction(action) + (reference == null ? "" : " using " + reference.getName().replace("preview.", "")));
        refreshEditor();
    }

    private void applyGuidedSizePolicy(boolean horizontal, String policy) {
        Element element = document.selected();
        Element parentElement = document.parentOf(element);
        Component component = componentForElement(canvasHost, element);
        Component parentComponent = componentForElement(canvasHost, parentElement);
        if (component == null || !(parentComponent instanceof Container)) return;
        Component reference = guidedReferenceComponent(element, ((Container) parentComponent), component);
        Element referenceElement = reference == null ? null : (Element) reference.getClientProperty("gui.element");
        if (GuidedLayoutSupport.MATCH.equals(policy) && referenceElement == null) {
            setStatus("Match size needs another component as its reference");
            return;
        }
        String[] insets = GuidedLayoutSupport.insetValues(element);
        String[] refs = GuidedLayoutSupport.referenceNames(element);
        String[] positions = GuidedLayoutSupport.referencePositions(element);
        document.beginTransaction();
        try {
            if (horizontal) {
                if (GuidedLayoutSupport.PREFERRED.equals(policy) || GuidedLayoutSupport.FIXED.equals(policy)) {
                    insets[3] = Math.max(0, component.getAbsoluteX() - contentX(((Container) parentComponent))) + "px";
                    insets[1] = "auto"; refs[3] = refs[1] = "-";
                    document.setAttribute("guidedPreferredWidth", GuidedLayoutSupport.FIXED.equals(policy)
                            ? String.valueOf(component.getWidth()) : null);
                } else if (GuidedLayoutSupport.FILL.equals(policy)) {
                    insets[3] = Math.max(0, component.getAbsoluteX() - contentX(((Container) parentComponent))) + "px";
                    insets[1] = Math.max(0, contentX(((Container) parentComponent)) + contentWidth(((Container) parentComponent)) - component.getAbsoluteX() - component.getWidth()) + "px";
                    refs[3] = refs[1] = "-";
                } else {
                    applyMatchedWidth(referenceElement, insets, refs, positions, component.getAbsoluteX(), component.getWidth());
                    document.setAttribute("guidedMatchWidth", value(referenceElement, "name", ""));
                }
                document.setAttribute("guidedHorizontalSize", policy);
            } else {
                if (GuidedLayoutSupport.PREFERRED.equals(policy) || GuidedLayoutSupport.FIXED.equals(policy)) {
                    insets[0] = Math.max(0, component.getAbsoluteY() - contentY(((Container) parentComponent))) + "px";
                    insets[2] = "auto"; refs[0] = refs[2] = "-";
                    document.setAttribute("guidedPreferredHeight", GuidedLayoutSupport.FIXED.equals(policy)
                            ? String.valueOf(component.getHeight()) : null);
                } else if (GuidedLayoutSupport.FILL.equals(policy)) {
                    insets[0] = Math.max(0, component.getAbsoluteY() - contentY(((Container) parentComponent))) + "px";
                    insets[2] = Math.max(0, contentY(((Container) parentComponent)) + contentHeight(((Container) parentComponent)) - component.getAbsoluteY() - component.getHeight()) + "px";
                    refs[0] = refs[2] = "-";
                } else {
                    applyMatchedHeight(referenceElement, insets, refs, positions, component.getAbsoluteY(), component.getHeight());
                    document.setAttribute("guidedMatchHeight", value(referenceElement, "name", ""));
                }
                document.setAttribute("guidedVerticalSize", policy);
            }
            document.setAttribute("layeredInsets", GuidedLayoutSupport.joinInsets(insets[0], insets[1], insets[2], insets[3]));
            document.setAttribute("guidedReferences", GuidedLayoutSupport.joinReferences(refs[0], refs[1], refs[2], refs[3]));
            document.setAttribute("guidedReferencePositions", GuidedLayoutSupport.joinPositions(positions[0], positions[1], positions[2], positions[3]));
        } finally {
            document.endTransaction();
        }
        refreshEditor();
        setStatus((horizontal ? "Horizontal" : "Vertical") + " size policy: " + policyLabel(policy));
    }

    private String[] guidedReferenceNames(Element element) {
        Element parent = document.parentOf(element);
        List<String> names = new ArrayList<>();
        names.add("Nearest component");
        for (Element child : componentChildren(parent)) if (child != element) names.add(value(child, "name", value(child, "type", "component")));
        return names.toArray(new String[names.size()]);
    }

    private Element guidedReferenceElement(Element element) {
        Element parent = document.parentOf(element);
        return namedSibling(parent, value(element, "guidedReferenceTarget", ""));
    }

    private Component guidedReferenceComponent(Element element, Container parent, Component component) {
        Element explicit = guidedReferenceElement(element);
        Component result = explicit == null ? null : componentForElement(canvasHost, explicit);
        return result == null ? nearestSibling(parent, component) : result;
    }

    private String policyLabel(String policy) {
        if (GuidedLayoutSupport.FIXED.equals(policy)) return "Fixed";
        if (GuidedLayoutSupport.FILL.equals(policy)) return "Fill parent";
        if (GuidedLayoutSupport.MATCH.equals(policy)) return "Match reference";
        return "Preferred";
    }

    private String policyValue(String label) {
        if ("Fixed".equals(label)) return GuidedLayoutSupport.FIXED;
        if ("Fill parent".equals(label)) return GuidedLayoutSupport.FILL;
        if ("Match reference".equals(label)) return GuidedLayoutSupport.MATCH;
        return GuidedLayoutSupport.PREFERRED;
    }

    private Component nearestSibling(Container parent, Component source) {
        Component nearest = null;
        long best = Long.MAX_VALUE;
        int cx = source.getAbsoluteX() + source.getWidth() / 2;
        int cy = source.getAbsoluteY() + source.getHeight() / 2;
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component candidate = parent.getComponentAt(i);
            if (candidate == source || candidate.getClientProperty("gui.element") == null) continue;
            long dx = candidate.getAbsoluteX() + candidate.getWidth() / 2 - cx;
            long dy = candidate.getAbsoluteY() + candidate.getHeight() / 2 - cy;
            long distance = dx * dx + dy * dy;
            if (distance < best) { best = distance; nearest = candidate; }
        }
        return nearest;
    }

    private String percent(int pixels, int total) {
        return Math.max(0, Math.min(100, Math.round(pixels * 100f / Math.max(1, total)))) + "%";
    }

    private String labelForLayeredAction(String action) {
        if ("alignLeft".equals(action)) return "Aligned left edges";
        if ("alignHCenter".equals(action)) return "Aligned horizontal centers";
        if ("alignRight".equals(action)) return "Aligned right edges";
        if ("alignTop".equals(action)) return "Aligned top edges";
        if ("alignBaseline".equals(action)) return "Aligned text baselines";
        if ("alignBottom".equals(action)) return "Aligned bottom edges";
        if ("fillWidth".equals(action)) return "Filled available width";
        if ("fillHeight".equals(action)) return "Filled available height";
        if ("matchWidth".equals(action)) return "Matched nearest width";
        return "Matched nearest height";
    }

    private Component eventsTab(Element element) {
        Container fields = inspectorFields();
        String type = value(element, "type", "Container");
        if (!firesActionEvents(type)) {
            // The generator registers a listener only for types that expose addActionListener, so
            // accepting a handler here produced a stub the form compiles with and never calls.
            fields.add(new SpanLabel("A " + type + " does not fire action events. Add a handler to a"
                    + " button, check box, radio button, text field, text area or slider.", "BuilderHelp"));
            return fields;
        }
        fields.add(propertyField("Action handler", "actionEvent"));
        fields.add(new SpanLabel("Create or edit the selected handler here. The embedded Java editor keeps generated UI code separate and adds a handler stub only when it is missing.", "BuilderHelp"));
        Button code = new Button("Edit event handler", material(FontImage.MATERIAL_CODE, "BuilderInlineIcon"));
        code.setUIID("BuilderPrimaryAction");
        code.addActionListener(e -> openEventHandler());
        fields.add(code);
        return fields;
    }

    private Container inspectorFields() {
        Container fields = new Container(BoxLayout.y());
        fields.setUIID("BuilderInspectorFields");
        fields.setScrollableY(true);
        return fields;
    }

    private Component propertyField(String label, String attribute) {
        return propertyField(label, attribute, document.attribute(attribute, ""));
    }

    /**
     * The component name is the identity that Guided Layout relationships and generated Java
     * fields are built from. It is committed on Enter or focus loss rather than on every
     * keystroke, is forced to stay unique, and repoints every relationship that referenced the
     * previous name in one undo step.
     */
    private Component nameField() {
        Element target = document.selected();
        TextField field = new TextField(value(target, "name", ""));
        field.setUIID("BuilderField");
        field.getSemantics().setIdentifier("guibuilder.property.name").setLabel("Name");
        Runnable commit = () -> {
            if (document == null || !document.containsElement(target)) return;
            String previous = value(target, "name", "");
            String requested = field.getText() == null ? "" : field.getText().trim();
            if (requested.equals(previous)) return;
            if (requested.length() == 0) {
                field.setText(previous);
                setStatus("A component name cannot be empty");
                return;
            }
            document.select(target);
            String applied = document.renameSelected(requested);
            recordAction("property_changed", "component", previous, "property", "name", "value", applied);
            if (applied != null && !applied.equals(requested)) {
                field.setText(applied);
                setStatus("Renamed to " + applied + " because " + requested + " is already used");
            } else {
                setStatus("Renamed " + previous + " to " + applied + " • relationships updated");
            }
            scheduleDesignerRefresh();
        };
        field.addActionListener(e -> commit.run());
        field.addFocusListener(new FocusListener() {
            @Override public void focusGained(Component component) { }
            @Override public void focusLost(Component component) { commit.run(); }
        });
        return BoxLayout.encloseY(fieldLabel("Name"), field);
    }

    private Component propertyField(String label, String attribute, String fallback) {
        Element target = document.selected();
        TextField field = new TextField(document.attribute(attribute, fallback));
        field.setUIID("BuilderField");
        field.getSemantics().setIdentifier("guibuilder.property." + attribute).setLabel(label);
        field.addDataChangedListener((type, index) -> update(target, attribute, field.getText()));
        return BoxLayout.encloseY(fieldLabel(label), field);
    }

    /**
     * Switches a container's layout, refusing a BorderLayout that cannot hold the children already
     * there. Core BorderLayout removes whatever occupies the region it is handed, so the sixth and
     * later children would drop out of the preview and the generated container while remaining in
     * the .gui.
     *
     * @param element the container being changed
     * @param layout the picker holding the requested layout
     */
    private void changeLayout(Element element, Picker layout) {
        String requested = String.valueOf(layout.getSelectedString());
        int children = GuiDocument.componentsIn(element).size();
        if ("BorderLayout".equals(requested) && children > BORDER_LAYOUT_REGION_COUNT) {
            layout.setSelectedString(document.attribute("layout", "BoxLayout"));
            ToastBar.showErrorMessage("A BorderLayout holds five components; this container has " + children);
            setStatus("Layout unchanged: BorderLayout cannot hold " + children + " components");
            return;
        }
        update("layout", requested);
    }

    /** North, South, East, West and Center. */
    private static final int BORDER_LAYOUT_REGION_COUNT = 5;

    /**
     * How far a child may span from its anchor before leaving the table.
     *
     * @param parent the table
     * @param child the child being edited
     * @param cellAttribute {@code tableRow} or {@code tableColumn}
     * @param sizeAttribute the matching declared-size attribute
     * @return the largest span that still fits
     */
    private int spanRoom(Element parent, Element child, String cellAttribute, String sizeAttribute) {
        if (parent == null) return 1;
        int declared = Math.max(1, integer(parent.getAttribute(sizeAttribute), 2));
        Integer anchor = parseInteger(child.getAttribute(cellAttribute));
        return declared - (anchor == null ? 0 : anchor.intValue());
    }

    /**
     * The number of rows or columns a table's existing children already require.
     *
     * @param parent the table
     * @param cellAttribute {@code tableRow} or {@code tableColumn}
     * @param spanAttribute the matching span attribute
     * @return the smallest declared size that still contains every child
     */
    private int occupiedTableExtent(Element parent, String cellAttribute, String spanAttribute) {
        int extent = 0;
        for (Element child : componentChildren(parent)) {
            Integer cell = parseInteger(child.getAttribute(cellAttribute));
            if (cell == null) continue;
            int span = Math.max(1, integer(child.getAttribute(spanAttribute), 1));
            extent = Math.max(extent, cell.intValue() + span);
        }
        return extent;
    }

    /**
     * What a component actually has for an attribute the document does not set.
     *
     * <p>Read off the preview, which is the same object the generated source builds, so a value
     * the constructor derives -- a TextArea's columns come from its text -- is right rather than
     * merely plausible. The literal is only for the moment before the canvas exists.
     *
     * @param element the selected element
     * @param attribute the attribute being offered
     * @param fallback the value to show when there is no preview yet
     * @return the effective value as text
     */
    private String runtimeDefault(Element element, String attribute, String fallback) {
        if (element.getAttribute(attribute) != null) return fallback;
        Component preview = canvasHost == null ? null : componentForElement(canvasHost, element);
        if (preview instanceof TextArea) {
            TextArea text = (TextArea) preview;
            if ("columns".equals(attribute)) return String.valueOf(text.getColumns());
            if ("rows".equals(attribute)) return String.valueOf(text.getRows());
            if ("maxSize".equals(attribute)) return String.valueOf(text.getMaxSize());
        }
        if (preview instanceof com.codename1.ui.Slider && "progress".equals(attribute)) {
            return String.valueOf(((com.codename1.ui.Slider) preview).getProgress());
        }
        return fallback;
    }

    /**
     * Applies a chosen BorderLayout region, swapping with whoever already holds it.
     *
     * @param element the selected child
     * @param requested the region the picker offered
     */
    private void chooseBorderConstraint(Element element, String requested) {
        Element parent = document.parentOf(element);
        if (parent == null || requested == null || requested.length() == 0) {
            update("layoutConstraint", requested);
            return;
        }
        Element occupant = null;
        for (Element sibling : componentChildren(parent)) {
            if (sibling == element) continue; //NOPMD CompareObjectsWithEquals
            if (requested.equals(GuiDocument.effectiveBorderConstraint(parent, sibling))) {
                occupant = sibling;
                break;
            }
        }
        String vacated = GuiDocument.effectiveBorderConstraint(parent, element);
        document.beginTransaction();
        try {
            update("layoutConstraint", requested);
            if (occupant != null) {
                document.select(occupant);
                document.setAttribute("layoutConstraint", vacated);
            }
        } finally {
            document.endTransaction();
        }
        document.select(element);
        scheduleDesignerRefresh();
    }

    /** Rejects an in-range table coordinate or span that would collide with a sibling. */
    private interface TablePlacementCheck {
        boolean accepts(int value);
    }

    /**
     * The highest row a child of this table may occupy. TableLayout grows by a single row when it
     * is handed an out-of-range constraint and then indexes a positions array that is still too
     * small, so the refresh threw and left a value the document could not render.
     *
     * @param parent the table the child belongs to
     * @return the greatest valid row index
     */
    private int tableRowLimit(Element parent) {
        if (parent == null) return 99;
        return Math.max(0, integer(parent.getAttribute("tableLayoutRows"), 2) - 1);
    }

    /**
     * The highest column a child of this table may occupy, for the same reason as
     * {@link #tableRowLimit(Element)}.
     *
     * @param parent the table the child belongs to
     * @return the greatest valid column index
     */
    private int tableColumnLimit(Element parent) {
        if (parent == null) return 99;
        return Math.max(0, integer(parent.getAttribute("tableLayoutColumns"), 2) - 1);
    }

    private Component numericPropertyField(String label, String attribute, String fallback, int minimum, int maximum) {
        return numericPropertyField(label, attribute, fallback, minimum, maximum, null);
    }

    /**
     * @param label the field label
     * @param attribute the attribute it edits
     * @param fallback the value shown when the attribute is absent
     * @param minimum smallest accepted value
     * @param maximum largest accepted value
     * @param placement rejects a value that is in range but would collide with a sibling, or null
     *     when only the range matters. Range alone was not enough for table cells and spans: a
     *     coordinate inside the declared table can still name a cell another child already holds,
     *     and TableLayout.addLayoutComponent() throws on the duplicate rather than laying it out.
     * @return the field
     */
    private Component numericPropertyField(String label, String attribute, String fallback,
            int minimum, int maximum, TablePlacementCheck placement) {
        Element target = document.selected();
        TextField field = new TextField(document.attribute(attribute, fallback));
        field.setUIID("BuilderField");
        field.getSemantics().setIdentifier("guibuilder.property." + attribute).setLabel(label);
        Runnable validate = () -> {
            Integer parsed = parseInteger(field.getText());
            boolean valid = parsed != null && parsed >= minimum && parsed <= maximum;
            field.setUIID(valid ? "BuilderField" : "BuilderFieldError");
            field.repaint();
        };
        Runnable commit = () -> {
            Integer parsed = parseInteger(field.getText());
            if (parsed != null && parsed >= minimum && parsed <= maximum
                    && placement != null && !placement.accepts(parsed.intValue())) {
                field.setText(document.attribute(attribute, fallback));
                field.setUIID("BuilderField");
                setStatus(label + " " + parsed + " overlaps another component in this table");
                return;
            }
            if (parsed == null || parsed < minimum || parsed > maximum) {
                field.setText(document.attribute(attribute, fallback));
                field.setUIID("BuilderField");
                setStatus(label + " must be a number from " + minimum + " to " + maximum);
                return;
            }
            String normalized = String.valueOf(parsed);
            if (!normalized.equals(document.attribute(attribute, fallback))) update(target, attribute, normalized);
        };
        field.addDataChangedListener((type, index) -> validate.run());
        field.addActionListener(e -> commit.run());
        field.addFocusListener(new com.codename1.ui.events.FocusListener() {
            public void focusGained(Component component) { }
            public void focusLost(Component component) { commit.run(); }
        });
        return BoxLayout.encloseY(fieldLabel(label), field);
    }

    static Integer parseInteger(String value) {
        try {
            if (value == null || value.length() == 0) return null;
            int start = value.charAt(0) == '-' ? 1 : 0;
            if (start == value.length()) return null;
            for (int i = start; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch < '0' || ch > '9') return null;
            }
            return Integer.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Component booleanProperty(String label, String attribute, boolean fallback) {
        Element target = document.selected();
        CheckBox field = new CheckBox(label);
        field.setUIID("BuilderCheck");
        field.getSemantics().setIdentifier("guibuilder.property." + attribute).setLabel(label);
        field.setSelected("true".equals(document.attribute(attribute, String.valueOf(fallback))));
        field.addActionListener(e -> update(target, attribute, String.valueOf(field.isSelected())));
        return field;
    }

    private Component pickerProperty(String label, String attribute, String[] values, String fallback) {
        Element target = document.selected();
        Picker picker = stringPicker(values, document.attribute(attribute, fallback));
        picker.getSemantics().setIdentifier("guibuilder.property." + attribute).setLabel(label);
        picker.addActionListener(e -> update(target, attribute, picker.getSelectedString()));
        return BoxLayout.encloseY(fieldLabel(label), picker);
    }

    private Label fieldLabel(String text) { return new Label(text, "BuilderFieldLabel"); }

    private Picker stringPicker(String[] values, String selected) {
        Picker picker = new Picker();
        picker.setType(Display.PICKER_TYPE_STRINGS);
        picker.setStrings(values);
        picker.setSelectedString(selected);
        picker.setUIID("BuilderPicker");
        return picker;
    }

    /** Applies an inspector edit to the selected element, as the inspector fields do. */
    void updateForTest(String attribute, String value) { update(attribute, value); }

    private void update(String attribute, String value) {
        update(document.selected(), attribute, value);
    }

    private void update(Element element, String attribute, String value) {
        document.select(element);
        document.setAttribute(attribute, value);
        recordAction("property_changed", "component", value(element, "name", value(element, "type", "component")),
                "property", attribute, "value", value);
        if ("layout".equals(attribute) || "boxLayoutAxis".equals(attribute)
                || "gridLayoutRows".equals(attribute) || "gridLayoutColumns".equals(attribute)
                || "tableLayoutRows".equals(attribute) || "tableLayoutColumns".equals(attribute)
                || "tableRow".equals(attribute) || "tableColumn".equals(attribute)
                || "tableHorizontalSpan".equals(attribute) || "tableVerticalSpan".equals(attribute)
                || "tableWidth".equals(attribute) || "tableHeight".equals(attribute)
                || "layoutConstraint".equals(attribute)) {
            refreshEditor();
        } else {
            updatePreviewAttribute(element, attribute, value);
        }
        setStatus("Modified • " + relativeFormName(document.path()));
    }

    private void updatePreviewAttribute(Element element, String attribute, String value) {
        if (element == document.root() && "title".equals(attribute) && formTitlePreview != null) {
            formTitlePreview.setText(value == null || value.length() == 0 ? previewFormTitle() : value);
            formTitlePreview.getParent().revalidate();
            return;
        }
        // A Form or Dialog root is two layers on the canvas, and its UIID belongs to the outer one
        // -- that is where the rebuild puts it, and setUIID() on the generated class styles the
        // Form rather than its content pane. componentForElement() finds the pane, so a typed UIID
        // styled the wrong layer until something rebuilt the canvas and moved it.
        // The root's own component properties belong to the Form layer, which is what the
        // generated source applies them to -- setVisible(false) hides the whole screen at runtime
        // while the canvas left the surface and its toolbar on show.
        if (element == document.root() && formSurfacePreview != null && ROOT_SURFACE_ATTRIBUTES.contains(attribute)) {
            ComponentPreviewFactory.applyRootSurfaceAttributes(formSurfacePreview, element);
            formSurfacePreview.revalidate();
            formSurfacePreview.repaint();
            return;
        }
        if (element == document.root() && "uiid".equals(attribute) && formSurfacePreview != null) {
            if (value == null || value.length() == 0) {
                scheduleDesignerRefresh();
                return;
            }
            formSurfacePreview.setUIID(value);
            refreshSinglePreviewTheme(formSurfacePreview);
            formSurfacePreview.revalidate();
            formSurfacePreview.repaint();
            return;
        }
        Component component = componentForElement(canvasHost, element);
        if (component == null) return;
        if ("text".equals(attribute)) {
            if (component instanceof SpanLabel) ((SpanLabel) component).setText(value);
            else if (component instanceof Label) ((Label) component).setText(value);
            else if (component instanceof TextArea) ((TextArea) component).setText(value);
        } else if ("hint".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setHint(value);
        } else if ("enabled".equals(attribute)) {
            component.setEnabled(!"false".equals(value));
        } else if ("visible".equals(attribute)) {
            component.setVisible(!"false".equals(value));
        } else if ("rtl".equals(attribute)) {
            component.setRTL("true".equals(value));
        } else if ("name".equals(attribute)) {
            component.setName("preview." + value);
        } else if ("gap".equals(attribute) && component instanceof Label) {
            ((Label) component).setGap(integer(value, ((Label) component).getGap()));
        } else if ("gap".equals(attribute) && component instanceof SpanLabel) {
            // SpanLabel is a Container, not a Label, so the branch above never saw it and the
            // canvas kept the old spacing while the saved source carried the new one. The initial
            // preview already handles SpanLabel; this is the live path catching up.
            ((SpanLabel) component).setGap(integer(value, ((SpanLabel) component).getGap()));
        } else if ("alignment".equals(attribute)) {
            int alignment = "center".equals(value) ? Component.CENTER : "right".equals(value) ? Component.RIGHT : Component.LEFT;
            if (component instanceof Label) ((Label) component).setAlignment(alignment);
            else if (component instanceof TextArea) ((TextArea) component).setAlignment(alignment);
        } else if ("tickerEnabled".equals(attribute) && component instanceof Label) {
            ((Label) component).setTickerEnabled("true".equals(value));
        } else if ("toggle".equals(attribute) && component instanceof Button) {
            ((Button) component).setToggle("true".equals(value));
        } else if ("selected".equals(attribute) && component instanceof CheckBox) {
            ((CheckBox) component).setSelected("true".equals(value));
            ((CheckBox) component).setIcon(FontImage.createMaterial(((CheckBox) component).isSelected()
                    ? FontImage.MATERIAL_CHECK_BOX : FontImage.MATERIAL_CHECK_BOX_OUTLINE_BLANK,
                    ((CheckBox) component).getUnselectedStyle()));
        } else if ("selected".equals(attribute) && component instanceof RadioButton) {
            // RadioButton is a separate Button subclass, so the CheckBox branch never matched and
            // the marker stayed as it was until an unrelated rebuild. The icon is redrawn with it,
            // because the preview draws the marker itself rather than relying on the platform.
            ((RadioButton) component).setSelected("true".equals(value));
            ((RadioButton) component).setIcon(FontImage.createMaterial(((RadioButton) component).isSelected()
                    ? FontImage.MATERIAL_RADIO_BUTTON_CHECKED : FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED,
                    ((RadioButton) component).getUnselectedStyle()));
        } else if ("columns".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setColumns(integer(value, ((TextArea) component).getColumns()));
        } else if ("rows".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setRows(integer(value, ((TextArea) component).getRows()));
        } else if ("maxSize".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setMaxSize(integer(value, ((TextArea) component).getMaxSize()));
        } else if ("editable".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setEditable(!"false".equals(value));
        } else if ("growByContent".equals(attribute) && component instanceof TextArea) {
            ((TextArea) component).setGrowByContent(!"false".equals(value));
        } else if ("scrollableX".equals(attribute) && component instanceof Container) {
            ((Container) component).setScrollableX("true".equals(value));
        } else if ("scrollableY".equals(attribute) && component instanceof Container) {
            ((Container) component).setScrollableY("true".equals(value));
        } else if ("minValue".equals(attribute) && component instanceof com.codename1.ui.Slider) {
            ((com.codename1.ui.Slider) component).setMinValue(integer(value, ((com.codename1.ui.Slider) component).getMinValue()));
        } else if ("maxValue".equals(attribute) && component instanceof com.codename1.ui.Slider) {
            ((com.codename1.ui.Slider) component).setMaxValue(integer(value, ((com.codename1.ui.Slider) component).getMaxValue()));
        } else if ("progress".equals(attribute) && component instanceof com.codename1.ui.Slider) {
            ((com.codename1.ui.Slider) component).setProgress(integer(value, ((com.codename1.ui.Slider) component).getProgress()));
        } else if ("editable".equals(attribute) && component instanceof com.codename1.ui.Slider) {
            ((com.codename1.ui.Slider) component).setEditable("true".equals(value));
        } else if ("infinite".equals(attribute) && component instanceof com.codename1.ui.Slider) {
            ((com.codename1.ui.Slider) component).setInfinite("true".equals(value));
        } else if ("selectedIndex".equals(attribute) && component instanceof Tabs && ((Tabs) component).getTabCount() > 0) {
            ((Tabs) component).setSelectedIndex(Math.max(0, Math.min(((Tabs) component).getTabCount() - 1, integer(value, 0))), false);
        } else if ("tabPlacement".equals(attribute) && component instanceof Tabs) {
            ((Tabs) component).setTabPlacement("bottom".equals(value) ? Component.BOTTOM : "left".equals(value) ? Component.LEFT
                    : "right".equals(value) ? Component.RIGHT : Component.TOP);
        } else if ("layeredInsets".equals(attribute) && component.getParent() != null
                && component.getParent().getLayout() instanceof LayeredLayout) {
            // Swallowing the parse failure left the canvas on the previous constraint while the
            // document kept the text, and the same text went into the generated source, where
            // LayeredLayout.setInsets() threw while the form was being constructed. The value is
            // taken back out of the document instead.
            try {
                ((LayeredLayout) component.getParent().getLayout()).setInsets(component, value);
            } catch (RuntimeException invalid) {
                setStatus("That inset is not something LayeredLayout can read: " + value);
                document.select(element);
                document.setAttribute(attribute, null);
                scheduleDesignerRefresh();
                return;
            }
        } else if ("uiid".equals(attribute)) {
            if (value == null || value.length() == 0) {
                // Clearing it has to give back the component's own constructor default, which is
                // what the generated source will use; setting the XML type here reintroduced the
                // SpanLabel-previews-as-SpanLabel-runs-as-Container mismatch. Only a rebuild can
                // restore a default UIID, so the canvas is refreshed.
                scheduleDesignerRefresh();
                return;
            }
            component.setUIID(value);
            refreshSinglePreviewTheme(component);
        }
        if (component.getParent() != null) component.getParent().revalidate();
        component.repaint();
    }

    private void refreshSinglePreviewTheme(Component component) {
        try {
            if (projectTheme != null) {
                UIManager.getInstance().setThemeProps(projectTheme);
                component.refreshTheme();
            }
        } finally {
            if (builderTheme != null) UIManager.getInstance().setThemeProps(builderTheme);
        }
        ComponentPreviewFactory.stabilizeDesignStyles(component);
    }

    private int integer(String value, int fallback) {
        try { return Integer.parseInt(value == null || value.length() == 0 ? String.valueOf(fallback) : value); }
        catch (NumberFormatException ex) { return fallback; }
    }

    private void addComponent(String type) {
        if (document == null) return;
        if (document.addComponent(type) == null) {
            // Core BorderLayout evicts whatever holds the region it is handed, so a sixth child
            // would remove one of the five already placed rather than joining them.
            ToastBar.showErrorMessage("That container is a BorderLayout and all five regions are taken");
            setStatus("Nothing added: the selected BorderLayout is full");
            return;
        }
        refreshEditor();
        setStatus("Added " + type);
    }

    private void editSelectedContent() {
        if (document == null) return;
        finishInlineEditor();
        Element target = document.selected();
        String type = value(target, "type", "Component");
        String attribute = isFormLike(type) ? "title" : "text";
        Component source = target == document.root() ? formTitlePreview : componentForElement(canvasHost, target);
        if (source == null || workspace == null) return;
        Container parent = source.getParent();
        if (parent == null) return;
        final int editorWidth = Math.max(1, source.getWidth());
        final int editorHeight = Math.max(1, source.getHeight());
        TextField editor = new TextField(value(target, attribute, "")) {
            @Override protected Dimension calcPreferredSize() {
                Dimension natural = super.calcPreferredSize();
                natural.setWidth(Math.max(editorWidth, natural.getWidth()));
                natural.setHeight(Math.max(editorHeight, natural.getHeight()));
                return natural;
            }
        };
        editor.setUIID("BuilderInlineEditor");
        editor.setSingleLineTextArea(true);
        editor.addDataChangedListener((changeType, index) -> {
            document.select(target);
            document.setAttribute(attribute, editor.getText());
            updatePreviewAttribute(target, attribute, editor.getText());
            setStatus("Editing " + attribute + " in place • Enter or click away to finish");
        });
        editor.setDoneListener(e -> finishInlineEditor());
        editor.addFocusListener(new FocusListener() {
            @Override public void focusGained(Component cmp) { }
            @Override public void focusLost(Component cmp) {
                Display.getInstance().callSerially(() -> finishInlineEditor());
            }
        });
        inlineEditor = editor;
        inlineEditorSource = source;
        inlineEditorParent = parent;
        inlineEditorTarget = target;
        inlineEditorAttribute = attribute;
        parent.replace(source, editor, null);
        parent.revalidate();
        Display.getInstance().callSerially(() -> {
            if (inlineEditor == editor) {
                editor.requestFocus();
                editor.startEditingAsync();
            }
        });
    }

    private void finishInlineEditor() {
        if (inlineEditor == null || finishingInlineEditor) return;
        finishingInlineEditor = true;
        TextField editor = inlineEditor;
        inlineEditor = null;
        Component source = inlineEditorSource;
        Container parent = inlineEditorParent;
        Element target = inlineEditorTarget;
        String attribute = inlineEditorAttribute;
        inlineEditorSource = null;
        inlineEditorParent = null;
        inlineEditorTarget = null;
        inlineEditorAttribute = null;
        Runnable complete = () -> completeInlineEditor(editor, source, parent, target, attribute);
        if (editor.isEditing()) editor.stopEditing(() -> Display.getInstance().callSerially(complete));
        else complete.run();
    }

    private void completeInlineEditor(TextField editor, Component source, Container parent,
            Element target, String attribute) {
        if (parent != null && source != null && editor.getParent() == parent) {
            parent.replace(editor, source, null);
        } else if (editor.getParent() != null) {
            Container actualParent = editor.getParent();
            actualParent.removeComponent(editor);
        }
        commitInlineValue(target, attribute, editor.getText());
        if (parent != null) parent.revalidate();
        finishingInlineEditor = false;
        if (document != null && inspectorHost != null) refreshInspector();
    }

    void commitInlineValue(Element target, String attribute, String value) {
        if (document == null || target == null || attribute == null) return;
        // stopEditing() completes asynchronously, so the document can have been replaced by a form
        // switch or a refresh in the meantime. document.select() leaves the selection alone for an
        // element it does not contain, and the value would then be written into whatever the new
        // form happens to have selected.
        if (!document.containsElement(target)) return;
        // The data-change listener has already written every keystroke, so by the time the editor
        // closes this value is usually the one the model holds. Writing it again snapshotted an
        // edit with nothing in it, and the next Undo restored the same text and looked broken --
        // worse when Undo is what closed the editor, since the asynchronous completion then landed
        // after the revert and put the text back.
        String current = target.getAttribute(attribute);
        String settled = value == null ? "" : value;
        if (settled.equals(current == null ? "" : current)) return;
        document.select(target);
        document.setAttribute(attribute, value);
        updatePreviewAttribute(target, attribute, value);
    }

    private void copy() {
        if (document != null) clipboardXml = document.copySelectedXml();
    }

    private void undo() {
        // Undo can take the binding strategy back to what it was, and the rewrite was authorised
        // for the change being undone; leaving it armed regenerated the developer's model on the
        // next save for an edit that no longer exists. Compared across the undo, not before it.
        String strategyBefore = document == null ? null : value(document.root(), "bindingStrategy", "properties");
        boolean cancelled = false;
        finishInlineEditor();
        if (document != null && document.undo()) {
            if (strategyBefore != null
                    && !strategyBefore.equals(value(document.root(), "bindingStrategy", "properties"))) {
                regenerateModelFor = null;
                cancelled = true;
            }
            refreshEditor();
            recordAction("undo", "form", relativeFormName(document.path()));
            setStatus(cancelled ? "Undo - the pending binding model rewrite was cancelled with it" : "Undo");
        }
    }

    private void redo() {
        // Symmetric with undo: redoing a strategy change puts the document back on the strategy
        // whose model rewrite undo had cancelled, so the question has to be asked again or Save
        // would generate the companion for one strategy beside a model built for the other.
        String strategyBefore = document == null ? null : value(document.root(), "bindingStrategy", "properties");
        finishInlineEditor();
        if (document != null && document.redo()) {
            String strategyAfter = value(document.root(), "bindingStrategy", "properties");
            if (strategyBefore != null && !strategyBefore.equals(strategyAfter)) {
                syncBindingModel(strategyAfter);
            }
            refreshEditor();
            recordAction("redo", "form", relativeFormName(document.path()));
            setStatus("Redo");
        }
    }

    private void cut() {
        if (document == null || document.selected() == document.root()) return;
        copy();
        document.deleteSelected();
        refreshEditor();
    }

    private void paste() {
        if (document == null) return;
        if (document.pasteXml(clipboardXml) != null) {
            refreshEditor();
            return;
        }
        if (clipboardXml != null && clipboardXml.length() > 0) {
            ToastBar.showErrorMessage("That container is a BorderLayout and all five regions are taken");
            setStatus("Nothing pasted: the selected BorderLayout is full");
        }
    }

    private void deleteSelection() {
        if (document != null && document.deleteSelected()) refreshEditor();
    }

    private void toggleDarkMode() {
        darkMode = !darkMode;
        Preferences.set("guibuilder.darkMode", darkMode);
        Display.getInstance().setDarkMode(Boolean.valueOf(darkMode));
        UIManager.getInstance().setThemeProps(builderTheme);
        workspace.refreshTheme();
        refreshEditor();
    }

    /**
     * @return true when the form reached disk. Callers that are about to replace the in-memory
     *     document have to know: a read only file or a full disk otherwise discarded the edits the
     *     user had just asked to keep.
     */
    private boolean save() {
        if (document == null) return true;
        String sourcePath = companionSourcePath();
        String modelPath = sourcePath.substring(0, sourcePath.length() - 5) + "Model.java";
        // Everything is prepared and every existing file read before any of them is written.
        // Ordering alone did not make this safe: the model could land and the .gui or the companion
        // then fail, leaving the project describing two different strategies. On any failure the
        // files already written here are put back to what they held, so a failed save changes
        // nothing on disk.
        List<String[]> undo = new ArrayList<>();
        try {
            String xml = document.toXml();
            String existingCompanion = ProjectIO.exists(sourcePath) ? ProjectIO.read(sourcePath) : null;
            String companion = companionSourceFor(existingCompanion);
            if (companionSaveBlocked()) return false;
            boolean rewriteModel = regenerateModelFor == document; //NOPMD CompareObjectsWithEquals
            if (!rewriteModel && modelHasDivergedFromTheForm(modelPath)) {
                // Asked, not assumed. saveModelSource() keeps that file exactly as typed, so it
                // may hold fields, validation annotations and methods this generator knows nothing
                // about, and replacing it wholesale to add one property would throw those away.
                rewriteModel = confirmModelRegeneration();
            }
            String model = rewriteModel ? generatedModelSource() : null;
            if (!rewriteModel && !"none".equals(value(document.root(), "bindingStrategy", "properties"))
                    && !ProjectIO.exists(modelPath)) {
                // The generated companion refers to <Form>Model whenever a strategy is set, and
                // cn1:create-gui-form does not write bindingStrategy, so a scaffolded form needs
                // its model creating on an ordinary save or the project will not compile.
                model = generatedModelSource();
            }
            if (model != null) writeTracked(undo, modelPath, model);
            writeTracked(undo, document.path(), xml);
            writeTracked(undo, sourcePath, companion);
            regenerateModelFor = null;
            // An open Model pane still shows what it loaded. Leaving it there meant its Save wrote
            // the previous strategy's model back over the one just generated, with the companion
            // already on the new strategy. A dirty pane is left alone -- its unsaved text is the
            // user's, and the discard prompt exists for that.
            if (model != null && "model".equals(editorBufferKind) && !editorBufferIsDirty()
                    && activeEditorReopen != null) {
                editorBuffer = model;
                editorBufferOnDisk = model;
                reopenActiveEditor();
            }
            document.markSaved();
            recordAction("saved", "form", relativeFormName(document.path()));
            setStatus("Saved " + relativeFormName(document.path()) + " and its companion source");
            ToastBar.showMessage("GUI form saved", FontImage.MATERIAL_CHECK);
            return true;
        } catch (IOException ex) {
            restore(undo);
            ToastBar.showErrorMessage("Save failed, nothing was changed: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Writes a file, remembering what it held so the save can be undone.
     *
     * @param undo the log of files written so far, newest last
     * @param path the file to write
     * @param content the new content
     * @throws IOException when the write fails, before the log is appended to
     */
    private void writeTracked(List<String[]> undo, String path, String content) throws IOException {
        String before = ProjectIO.exists(path) ? ProjectIO.read(path) : null;
        ProjectIO.write(path, content);
        undo.add(new String[]{path, before});
    }

    /**
     * Puts back everything a failed save had already written, newest first.
     *
     * <p>A file whose recorded previous content is null did not exist when {@code writeTracked}
     * looked at it a moment earlier, so this save created it and deleting it is the restoration --
     * leaving it behind contradicted the "nothing was changed" report and left a model generated
     * from state the user then discarded.
     *
     * @param undo the log built by writeTracked
     */
    private void restore(List<String[]> undo) {
        for (int i = undo.size() - 1; i >= 0; i--) {
            String[] entry = undo.get(i);
            try {
                if (entry[1] == null) {
                    ProjectIO.delete(entry[0]);
                } else {
                    ProjectIO.write(entry[0], entry[1]);
                }
            } catch (IOException ex) {
                Log.e(ex);
                ToastBar.showErrorMessage("Could not restore " + entry[0] + " after the failed save");
            }
        }
    }

    private void refreshProject() {
        if (!confirmDiscardEditorBuffer("Reloading the project", null)) return;
        guiFiles = ProjectIO.findGuiFiles(binding.guiDir());
        refreshForms();
        if (document == null) return;
        // Re-reading the form from disk throws away everything edited since the last save. Refresh
        // is about picking up files added outside the editor, so it must not cost the user work.
        if (document.isModified()
                && !com.codename1.ui.Dialog.show("Unsaved changes",
                        "Reloading " + relativeFormName(document.path())
                        + " from disk discards the changes you have not saved.", "Reload", "Keep editing")) {
            setStatus("Project refreshed; kept your unsaved changes");
            return;
        }
        openForm(document.path());
    }

    private void showEmptyProject() {
        canvasHost.removeAll();
        canvasHost.add(BorderLayout.CENTER, new SpanLabel("No GUI Builder files were found under src/main/guibuilder. Create one with mvn cn1:create-gui-form -DclassName=com.example.MyForm.", "BuilderEmptyProject"));
        canvasHost.revalidate();
    }

    private void setCanvasMode(String mode) {
        canvasMode = mode;
        refreshEditor();
        setStatus("Preview: " + mode.replace("phone", "phone ").replace("tablet", "tablet "));
    }

    private void openCss() {
        if (binding == null || binding.cssFile() == null) return;
        if (!confirmDiscardEditorBuffer("Opening the stylesheet", "css")) return;
        try {
            // Same reason as the source and model panes: leaving the reopen callback in place makes
            // refreshEditor() restore this pane and the split built below then nests inside it.
            activeEditorReopen = null;
            refreshEditor();
            String css = ProjectIO.read(binding.cssFile());
            String keptCss = keptBuffer("css");
            if (keptCss != null) css = keptCss;
            CodeEditor editor = new CodeEditor("css", css);
            activeCodeEditor = editor;
            lastObservedCss = css;
            // The CSS editor already observes its own text to recompile live, so it mirrors the
            // buffer from that path instead of registering a second change listener here.
            editorBuffer = css;
            editorBufferKind = "css";
            // Same rule as trackEditorBuffer: a buffer carried forward is not the saved text.
            if (keptCss == null) editorBufferOnDisk = css;
            editor.setTheme(darkMode ? "dark" : "light");
            editor.setEditable(true);
            editor.setShowLineNumbers(true);
            Component stage = canvasHost.getComponentAt(0);
            // Name the file being edited. "theme.css" alone left it ambiguous which stylesheet the
            // canvas was actually showing when the two did not appear to agree.
            Container editorPane = editorPane(pathInProject(binding.cssFile()), editor,
                    () -> editor.getText(value -> saveCss(value, editor)), this::closeEditorPane);
            activeEditorReopen = this::openCss;
            editor.addChangeListener(event -> {
                // Mirrored immediately, compiled on a debounce. Updating the buffer only inside the
                // 120ms callback meant closing the pane within that window left editorBuffer equal
                // to the file, so Close saw a clean editor, asked nothing, and the scheduled
                // callback then bailed out because activeCodeEditor had already changed.
                editor.getText(text -> editorBuffer = text);
                scheduleLiveCss(editor);
            });
            if (cssLiveTimer != null) cssLiveTimer.cancel();
            cssLiveTimer = com.codename1.ui.util.UITimer.timer(250, true, workspace, () -> {
                if (activeCodeEditor != editor || editor.getComponentForm() != workspace) {
                    if (cssLiveTimer != null) cssLiveTimer.cancel();
                    return;
                }
                editor.getText(value -> {
                    if (value != null && !value.equals(lastObservedCss)) {
                        scheduleLiveCss(editor);
                    }
                });
            });
            canvasHost.removeComponent(stage);
            SplitPane split = new SplitPane(splitSettings("20%", "50%", "80%"), editorPane, stage);
            canvasHost.removeAll();
            canvasHost.add(BorderLayout.CENTER, split);
            canvasHost.revalidate();
            // Focus only once the editor is in the form: requestFocus does nothing before that.
            editor.onReady(editor::focusEditor);
            setStatus("Editing CSS • changes compile into the live preview");
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Unable to read theme.css: " + ex.getMessage());
        }
    }

    private void scheduleLiveCss(CodeEditor editor) {
        final int revision = ++cssEditRevision;
        com.codename1.ui.util.UITimer.timer(120, false, workspace, () -> {
            if (revision != cssEditRevision || activeCodeEditor != editor) return;
            editor.getText(value -> {
                if (value == null) return;
                editorBuffer = value;
                if (value.equals(lastObservedCss)) return;
                lastObservedCss = value;
                applyProjectCss(value, editor);
            });
        });
    }

    /// A project file's path from the project directory, which is how the project names it
    /// (`src/main/css/theme.css`). The absolute path was shown before, and the pane's header
    /// cut it off inside the directories above the project, before any part that told two
    /// stylesheets apart. A file outside the project keeps its whole path.
    private String pathInProject(String file) {
        String root = binding == null ? null : binding.projectDir();
        if (file == null || root == null || root.length() == 0 || !file.startsWith(root)) return file;
        int at = root.length();
        char last = root.charAt(at - 1);
        if (last != '/' && last != '\\') {
            // "/work/app" is not a parent of "/work/app2/theme.css".
            if (at >= file.length() || (file.charAt(at) != '/' && file.charAt(at) != '\\')) return file;
            at++;
        }
        return at < file.length() ? file.substring(at) : file;
    }

    private void openCompanionSource() {
        openSourceEditor(null);
    }

    private void openBindingModel() {
        if (document == null || binding == null || binding.sourceDir() == null) return;
        if (!confirmDiscardEditorBuffer("Opening the binding model", "model")) return;
        String formPath = companionSourcePath();
        String modelPath = formPath.substring(0, formPath.length() - 5) + "Model.java";
        try {
            // Rebuild the canvas first: opening an editor over an already open one would nest
            // split panes and push the design surface out of reach. The reopen callback is dropped
            // for the duration, or refreshEditor() puts the current pane back and this method then
            // wraps that split pane in another one -- clicking Code twice halved the canvas.
            activeEditorReopen = null;
            refreshEditor();
            String source = ProjectIO.exists(modelPath) ? ProjectIO.read(modelPath) : generatedModelSource();
            String keptModel = keptBuffer("model");
            if (keptModel != null) source = keptModel;
            CodeEditor editor = new CodeEditor("java", source);
            activeCodeEditor = editor;
            trackEditorBuffer(editor, source, "model", keptModel == null);
            editor.setTheme(darkMode ? "dark" : "light");
            editor.setEditable(true);
            editor.onReady(editor::focusEditor);
            Component stage = canvasHost.getComponentCount() == 0 ? new Label() : canvasHost.getComponentAt(0);
            Container editorPane = editorPane("Binding model: " + relativeFormName(document.path()) + "Model",
                    editor, () -> editor.getText(value -> saveModelSource(modelPath, value)), this::closeEditorPane);
            activeEditorReopen = this::openBindingModel;
            canvasHost.removeComponent(stage);
            canvasHost.removeAll();
            canvasHost.add(BorderLayout.CENTER,
                    new SplitPane(splitSettings("20%", "58%", "85%"), editorPane, stage));
            canvasHost.revalidate();
            setStatus("Editing generated PropertyBusinessObject binding model");
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Unable to open binding model: " + ex.getMessage());
        }
    }

    private void openEventHandler() {
        String handler = document == null ? "" : document.attribute("actionEvent", "").trim();
        if (handler.length() == 0) {
            ToastBar.showErrorMessage("Enter an action handler name first");
            return;
        }
        openSourceEditor(handler);
    }

    private void openSourceEditor(String handler) {
        if (document == null || binding == null || binding.sourceDir() == null) return;
        if (!confirmDiscardEditorBuffer("Opening the companion source", "source")) return;
        String sourcePath = companionSourcePath();
        try {
            // Rebuild the canvas first: opening an editor over an already open one would nest
            // split panes and push the design surface out of reach. The reopen callback is dropped
            // for the duration, or refreshEditor() puts the current pane back and this method then
            // wraps that split pane in another one -- clicking Code twice halved the canvas.
            activeEditorReopen = null;
            refreshEditor();
            String generated = defaultCompanionSource();
            String source = ProjectIO.exists(sourcePath) ? mergeGeneratedSource(ProjectIO.read(sourcePath), generated) : generated;
            // A rebuild must not cost the user their unsaved text; the mirror is what they were
            // actually looking at, the file is merely what was last written.
            String keptSource = keptBuffer("source");
            if (keptSource != null) source = keptSource;
            for (String generatedHandler : generatedHandlers()) source = ensureHandler(source, generatedHandler);
            // Normalized, because the stub and the listener are both generated from the normalized
            // name. Passing the raw Events value here appended a second, invalid declaration for
            // anything that is not already an identifier, so "on-click" opened source that could
            // not compile and could then be saved in that state.
            if (handler != null) source = ensureHandler(source, handlerIdentifier(handler));
            CodeEditor editor = new CodeEditor("java", source);
            activeCodeEditor = editor;
            trackEditorBuffer(editor, source, "source", keptSource == null);
            editor.setTheme(darkMode ? "dark" : "light");
            editor.setEditable(true);
            // No protected regions here. Marking the generated blocks read-only meant the caret
            // landing anywhere in them -- which is most of the file, and where it lands after a
            // click -- refused every keystroke, so the editor read as completely dead. It bought
            // nothing either: saveSourceAndModel keeps only the user region and regenerates the
            // rest from the model, so edits to generated code are discarded on save regardless.
            int userMarker = markerLine(source, "// <gui-builder-user-code>", 0);
            final int editableOffset = userMarker < 0 ? 0
                    : userMarker + "// <gui-builder-user-code>".length() + 1;
            Component stage = canvasHost.getComponentCount() == 0 ? new Label() : canvasHost.getComponentAt(0);
            final String reopenHandler = handler;
            Container editorPane = editorPane(handler == null ? "Companion Java source • edit inside USER CODE markers" : "Handler: " + handler, editor,
                    () -> editor.getText(value -> saveSourceAndModel(sourcePath, value)), this::closeEditorPane);
            activeEditorReopen = () -> openSourceEditor(reopenHandler);
            canvasHost.removeComponent(stage);
            SplitPane split = new SplitPane(splitSettings("20%", "58%", "85%"), editorPane, stage);
            canvasHost.removeAll();
            canvasHost.add(BorderLayout.CENTER, split);
            canvasHost.revalidate();
            // Only now: requestFocus does nothing for a component that is not yet in the form.
            editor.onReady(() -> {
                editor.setCursorPosition(editableOffset);
                editor.focusEditor();
            });
            setStatus("Editing " + relativeFormName(document.path()) + " Java behavior"
                    + " - only the USER CODE region is kept on save");
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Unable to open source: " + ex.getMessage());
        }
    }

    private Container editorPane(String title, CodeEditor editor, Runnable saveAction, Runnable closeAction) {
        // Remembered so the Save shortcut can reach it. Cmd+S ran the form save while a pane was
        // focused, which does not write the pane at all -- for CSS it does not touch the
        // stylesheet -- so the standard keystroke reported a successful save and left the edit in
        // the buffer, where the next Close or form switch offered to discard it.
        activeEditorSave = saveAction;
        Container pane = new Container(new BorderLayout());
        pane.setUIID("BuilderEditorPane");
        Container actions = new Container(new BorderLayout());
        actions.setUIID("BuilderEditorToolbar");
        actions.add(BorderLayout.CENTER, new Label(title, "BuilderEditorTitle"));
        Button close = new Button("Close");
        close.setUIID("BuilderSecondaryAction");
        close.addActionListener(e -> closeAction.run());
        Button save = new Button("Save");
        save.setUIID("BuilderPrimaryAction");
        save.addActionListener(e -> saveAction.run());
        actions.add(BorderLayout.WEST, close);
        actions.add(BorderLayout.EAST, save);
        pane.add(BorderLayout.NORTH, actions);
        pane.add(BorderLayout.CENTER, editor);
        return pane;
    }

    private void saveCss(String css, CodeEditor editor) {
        if (!applyProjectCss(css, editor)) return;
        try {
            ProjectIO.write(binding.cssFile(), css);
            editorBufferOnDisk = css;
            setStatus("Saved theme.css • preview updated");
        } catch (IOException ex) {
            ToastBar.showErrorMessage("CSS save failed: " + ex.getMessage());
        }
    }

    private boolean applyProjectCss(String css, CodeEditor editor) {
        try {
            MutableResource resources = new ProjectImageResource(binding == null ? null : binding.cssFile());
            new CSSThemeCompiler().compile(css, resources, "ProjectTheme");
            projectTheme = resources.getTheme("ProjectTheme");
            normalizeCompiledTheme(projectTheme);
            // Declarations this compiler does not implement are reported rather than passed over.
            // The canvas runs the Codename One CSS compiler that ships in core, while the project
            // is built by the Maven one, which understands more -- font-style and font-weight among
            // them. Silently dropping those and announcing success let the canvas differ from the
            // built application with nothing to say so.
            List<CodeDiagnostic> ignored = unsupportedDeclarations(css);
            editor.setDiagnostics(ignored);
            refreshProjectThemeOnPreview();
            setStatus(ignored.isEmpty() ? "CSS compiled • live preview updated"
                    : "CSS compiled • " + ignored.size()
                            + " declaration(s) the canvas cannot show are marked in the editor");
            return true;
        } catch (RuntimeException ex) {
            List<CodeDiagnostic> diagnostics = new ArrayList<>();
            diagnostics.add(new CodeDiagnostic(1, 1, ex.getMessage() == null ? "CSS compile error" : ex.getMessage()));
            editor.setDiagnostics(diagnostics);
            setStatus("CSS error • fix the highlighted problem before saving");
            return false;
        }
    }

    /**
     * The declarations the canvas compiler drops.
     *
     * <p>Measured rather than listed: each property the stylesheet uses is compiled on its own
     * against a baseline rule, and one that adds nothing to the theme is one the preview cannot
     * show. A hand-kept list of supported properties would go stale the first time the compiler
     * learned another one, and it would go stale silently.
     *
     * @param css the stylesheet
     * @return a diagnostic per declaration that will not reach the canvas
     */
    private List<CodeDiagnostic> unsupportedDeclarations(String css) {
        List<CodeDiagnostic> out = new ArrayList<>();
        Set<String> baseline = compiledKeys("");
        if (baseline == null) return out;
        Map<String, Boolean> judged = new LinkedHashMap<>();
        String masked = stripComments(css);
        int line = 1;
        for (int at = 0; at < masked.length(); at++) {
            char c = masked.charAt(at);
            if (c == '\n') {
                line++;
                continue;
            }
            if (c != ':') continue;
            int nameEnd = at;
            while (nameEnd > 0 && Character.isWhitespace(masked.charAt(nameEnd - 1))) nameEnd--;
            int nameStart = nameEnd;
            while (nameStart > 0 && isCssNameChar(masked.charAt(nameStart - 1))) nameStart--;
            int valueEnd = masked.indexOf(';', at);
            int blockEnd = masked.indexOf('}', at);
            if (valueEnd < 0 || blockEnd >= 0 && blockEnd < valueEnd) valueEnd = blockEnd;
            if (nameStart >= nameEnd || valueEnd < 0) continue;
            String property = css.substring(nameStart, nameEnd).trim();
            String value = css.substring(at + 1, valueEnd).trim();
            if (property.length() == 0 || value.length() == 0 || property.startsWith("@")) continue;
            // A #Constants entry is a theme constant, not a style property a probe rule could show.
            if (isInConstantsBlock(masked, at)) continue;
            // Keyed by the value too: whether a declaration applies can depend on it, as a
            // cn1-image-id naming a project image that exists or not does.
            String judgedKey = property + ":" + value;
            Boolean supported = judged.get(judgedKey);
            if (supported == null) {
                Set<String> withProperty = compiledKeys(property + ": " + value + ";");
                supported = Boolean.valueOf(withProperty == null || !withProperty.equals(baseline));
                judged.put(judgedKey, supported);
            }
            if (!supported.booleanValue()) {
                out.add(new CodeDiagnostic(line, nameStart - lineStartBefore(masked, nameStart) + 1,
                        property + " is not applied by the canvas compiler; the built application"
                        + " will still honour it"));
            }
        }
        return out;
    }

    /**
     * True when {@code at} sits inside a {@code #Constants} or {@code @constants} block. Braces
     * inside a quoted value are text, so the scan tracks quotes and escapes.
     */
    private static boolean isInConstantsBlock(String masked, int at) {
        List<String> open = new ArrayList<>();
        int selectorStart = 0;
        char quote = 0;
        for (int i = 0; i < at && i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{') {
                open.add(masked.substring(selectorStart, i).trim());
                selectorStart = i + 1;
            } else if (c == '}') {
                if (!open.isEmpty()) open.remove(open.size() - 1);
                selectorStart = i + 1;
            } else if (c == ';') {
                selectorStart = i + 1;
            }
        }
        if (open.isEmpty()) return false;
        String selector = open.get(open.size() - 1);
        if ("@constants".equalsIgnoreCase(selector)) return true;
        // `#Constants, Other { ... }` exports its constants too, but also styles `Other`, whose
        // declarations still need the probe: only a list of nothing but #Constants is skipped.
        int start = 0;
        for (int i = 0; i <= selector.length(); i++) {
            if (i == selector.length() || selector.charAt(i) == ',') {
                if (!"#Constants".equalsIgnoreCase(selector.substring(start, i).trim())) return false;
                start = i + 1;
            }
        }
        return true;
    }

    /** True for the characters a CSS property name is made of. */
    private static boolean isCssNameChar(char c) {
        return c == '-' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9';
    }

    /** The offset the line containing {@code at} starts on. */
    private static int lineStartBefore(String text, int at) {
        // cn1-rule: LineStartEveryTime - a line is looked up once for every rule that is changed
        return text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
    }

    /**
     * The theme keys a single probe rule produces, or null when it cannot be compiled.
     *
     * @param declaration the declaration to add to the probe rule
     * @return the keys, or null
     */
    private Set<String> compiledKeys(String declaration) {
        try {
            // Project-aware, as the real compile is: a cn1-image-id naming an image under
            // res/Theme/<id>/ applies there, so the probe must find it too.
            MutableResource probe = new ProjectImageResource(binding == null ? null : binding.cssFile());
            new CSSThemeCompiler().compile("CanvasCssProbe { color: #010203; " + declaration + " }",
                    probe, "Probe");
            Set<String> keys = new LinkedHashSet<>();
            Hashtable theme = probe.getTheme("Probe");
            if (theme == null) return null;
            // Key and value: the baseline rule sets a colour of its own, so comparing key names
            // alone made "color" look like a property that changes nothing.
            for (Object key : theme.keySet()) {
                keys.add(String.valueOf(key) + "=" + String.valueOf(theme.get(key)));
            }
            return keys;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private void refreshProjectThemeOnPreview() {
        if (projectTheme == null) {
            setStatus("Project CSS is not loaded - the canvas is showing the builder's theme");
            return;
        }
        // Install the project theme into the canvas's own UIManager and leave the global one alone.
        // Swapping the global theme, refreshing, then swapping the builder's theme back meant the
        // preview only held the project styling for the instant of that call: every later
        // re-resolution -- a repaint, a revalidate, any refreshTheme cascade -- resolved against
        // the builder chrome again, so CSS edits appeared to do nothing.
        // A brand new manager each time rather than reinstalling props into the existing one.
        // Installing into a live manager left components resolving styles it had already cached,
        // so the canvas kept the previous look and the stylesheet appeared to have no effect.
        themeApplyCount++;
        previewUIManager = UIManager.createInstance();
        previewUIManager.setThemeProps(projectTheme);
        if (deviceSurface != null) deviceSurface.setUIManager(previewUIManager);
        // The Form layer resolves the Form/Dialog UIID out of the same manager. A CSS edit builds a
        // brand new UIManager, so leaving this one behind kept the form background and padding on
        // the stylesheet the canvas was opened with.
        if (formSurfacePreview != null) {
            formSurfacePreview.setUIManager(previewUIManager);
            // setUIID drops this component's cached styles so the next resolution comes from the
            // new manager. refreshTheme() would do that too and then cascade over the canvas and
            // the toolbar, re-resolving what the calls below deliberately settle afterwards.
            formSurfacePreview.setUIID(formSurfacePreview.getUIID());
        }
        if (previewRoot instanceof Container) {
            ((Container) previewRoot).setUIManager(previewUIManager);
        }
        if (previewRoot != null) {
            previewRoot.refreshTheme(false);
            ComponentPreviewFactory.stabilizeDesignStyles(previewRoot);
        }
        if (formToolbarPreview != null) {
            formToolbarPreview.refreshTheme(false);
            ComponentPreviewFactory.stabilizeDesignStyles(formToolbarPreview);
        }
        if (canvasHost != null) {
            canvasHost.revalidate();
            canvasHost.repaint();
        }
        // Repaint the form as well. A component only repaints itself when it is already painting
        // its own region, and the canvas sits inside a split pane whose parent decides the frame,
        // so restyling without asking the form for a new frame left the old pixels on screen.
        Form current = Display.getInstance().getCurrent();
        if (current != null) current.repaint();
    }

    private void loadProjectTheme() {
        if (binding == null || binding.cssFile() == null) return;
        try {
            MutableResource resources = new ProjectImageResource(binding.cssFile());
            new CSSThemeCompiler().compile(ProjectIO.read(binding.cssFile()), resources, "ProjectTheme");
            projectTheme = resources.getTheme("ProjectTheme");
            normalizeCompiledTheme(projectTheme);
        } catch (Exception ex) {
            projectTheme = null;
            setStatus("Project CSS has errors: " + ex.getMessage());
        }
    }

    /**
     * The canvas compiles into an empty resource, so an image constant such as
     * {@code #Constants{mediaPlayImage:play.png}} found nothing and the stylesheet was rejected,
     * although the project build resolves it. This looks an image up where the build-time
     * compiler does: {@code res/<theme>/<name>/<density>.png} beside the stylesheet. Images added to the project's own resource file in the designer are not
     * visible here.
     */
    static final class ProjectImageResource extends MutableResource {
        private final String cssDir;

        ProjectImageResource(String cssFile) {
            String path = cssFile == null ? null : cssFile.replace('\\', '/');
            int slash = path == null ? -1 : path.lastIndexOf('/');
            cssDir = slash < 0 ? null : path.substring(0, slash);
        }

        @Override
        public com.codename1.ui.Image getImage(String id) {
            com.codename1.ui.Image image = super.getImage(id);
            if (image != null || cssDir == null || id == null) return image;
            // No file of that name beside the stylesheet: the build-time compiler only reads the
            // multi-image folder, so the canvas must not accept what the build would reject. It
            // looks in the res folder beside the stylesheet, then the one a level up (a Maven
            // project's src/main/res, an Ant project's own res).
            // The theme.res the build writes is deliberately not consulted. The CSS CLI loads it
            // only for an incremental rebuild (its selector cache present and no asset newer);
            // a clean build -- CI, `mvn clean`, a fresh checkout -- starts without it, so an
            // image found only there is one the next clean build rejects. Matching that build
            // means rejecting it here too; the image belongs in a res/<Theme>/ folder.
            com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
            int slash = cssDir.lastIndexOf('/');
            String[] roots = slash < 0 ? new String[]{cssDir + "/res"}
                    : new String[]{cssDir + "/res", cssDir.substring(0, slash) + "/res"};
            try {
                for (int r = 0; r < roots.length && image == null; r++) {
                    String res = ProjectIO.fsUrl(roots[r]);
                    if (!fs.isDirectory(res)) continue;
                    // res/Theme first, as CSSTheme.getResourceImage() does, then the others.
                    java.util.List<String> themes = new java.util.ArrayList<String>();
                    themes.add("Theme");
                    for (String listed : fs.listFiles(res)) {
                        if (!"Theme".equals(stripSlash(listed))) themes.add(listed);
                    }
                    for (String theme : themes) {
                        String folder = res + "/" + stripSlash(theme) + "/" + id;
                        if (!fs.isDirectory(folder)) continue;
                        image = bestVariant(folder, fs.listFiles(folder));
                        if (image != null) break;
                    }
                }
            } catch (IOException ignored) {
                // An unreadable folder is an image that is not there.
            }
            if (image != null) setImage(id, image);
            return image;
        }

        /**
         * Classifies every PNG of a multi-image folder the way the build-time compiler does --
         * a density by its exact lower-case name, any other name (HIGH.PNG included, which the
         * build's case-sensitive switch reads as medium) as medium -- and loads the one the
         * display density gets. A named medium file wins over another medium-classified one.
         */
        private static boolean isDirectory(String path) {
            return com.codename1.io.FileSystemStorage.getInstance().isDirectory(path);
        }

        private static com.codename1.ui.Image bestVariant(String folder, String[] files) {
            // The build stores each variant's bytes with EncodedImage.create(), which does not
            // decode them, so a corrupt variant fails nothing there. The canvas only has to
            // show one: a selected variant that does not decode falls through to the next.
            for (String density : densityOrder(com.codename1.ui.Display.getInstance().getDeviceDensity())) {
                String match = null;
                for (String listed : files) {
                    String file = stripSlash(listed);
                    if (!file.regionMatches(true, file.length() - 4, ".png", 0, 4)
                            || isDirectory(folder + "/" + file)) continue;
                    // Several files classified medium (medium.png and any unrecognised name):
                    // EditableResources.MultiImage.getBest() replaces its pick on every equal
                    // DPI, so the build keeps the LAST one in its File.listFiles() order, and
                    // the canvas keeps the last in its own listing.
                    if (density.equals(file) && !"medium.png".equals(density)) {
                        match = file;
                        break;
                    }
                    if ("medium.png".equals(density) && (density.equals(file) || !isDensityName(file))) {
                        match = file;
                    }
                }
                if (match != null) {
                    com.codename1.ui.Image image = load(folder + "/" + match);
                    if (decodes(image)) return image;
                }
            }
            return null;
        }

        private static boolean isDensityName(String file) {
            for (String name : DENSITY_FILES) {
                if (name.equals(file)) return true;
            }
            return false;
        }

        private static final int[] DENSITIES = {
            com.codename1.ui.Display.DENSITY_VERY_LOW, com.codename1.ui.Display.DENSITY_LOW,
            com.codename1.ui.Display.DENSITY_MEDIUM, com.codename1.ui.Display.DENSITY_HIGH,
            com.codename1.ui.Display.DENSITY_VERY_HIGH, com.codename1.ui.Display.DENSITY_HD,
            com.codename1.ui.Display.DENSITY_560, com.codename1.ui.Display.DENSITY_2HD,
            com.codename1.ui.Display.DENSITY_4K};
        private static final String[] DENSITY_FILES = {
            "verylow.png", "low.png", "medium.png", "high.png", "veryhigh.png", "hd.png", "560.png", "2hd.png", "4k.png"};

        /**
         * The variant files of a multi-image, best first for a display of {@code density}: the
         * project build stores every variant and the device picks its own, so the canvas shows
         * the one the running density would get. That is the rule of
         * {@code EditableResources.MultiImage.getBest()}: the largest variant not above the
         * density. When every variant is denser, getBest() takes whichever file
         * {@code File.listFiles()} happened to return first, an order the file system does not
         * define; that is not reproducible, so the canvas takes the nearest larger one.
         */
        static String[] densityOrder(int density) {
            int at = 0;
            while (at < DENSITIES.length - 1 && DENSITIES[at] < density) at++;
            java.util.List<String> out = new java.util.ArrayList<String>();
            if (DENSITIES[at] > density && at > 0) at--;
            for (int i = at; i >= 0; i--) out.add(DENSITY_FILES[i]);
            for (int i = at + 1; i < DENSITIES.length; i++) out.add(DENSITY_FILES[i]);
            return out.toArray(new String[out.size()]);
        }

        private static String stripSlash(String name) {
            return name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        }

        /** An image can decode lazily; reading its pixels is what proves the bytes are a PNG. */
        private static boolean decodes(com.codename1.ui.Image image) {
            if (image == null) return false;
            try {
                return image.getWidth() > 0 && image.getRGB() != null;
            } catch (RuntimeException ex) {
                return false;
            }
        }

        private static com.codename1.ui.Image load(String path) {
            com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
            String url = ProjectIO.fsUrl(path);
            if (!fs.exists(url) || fs.isDirectory(url)) return null;
            java.io.InputStream in = null;
            try {
                in = fs.openInputStream(url);
                return com.codename1.ui.Image.createImage(in);
            } catch (IOException ex) {
                return null;
            } catch (RuntimeException ex) {
                // A PNG the decoder cannot read.
                return null;
            } finally {
                com.codename1.io.Util.cleanup(in);
            }
        }
    }

    /** Why the companion cannot be regenerated, or null when it can. */
    private String companionRefusal;

    /**
     * True when the companion cannot be regenerated, so a save must fail rather than write the
     * .gui against Java that will never match it.
     *
     * @return true when the caller must abort
     */
    private boolean companionSaveBlocked() {
        if (companionRefusal == null) return false;
        ToastBar.showErrorMessage("Save failed: " + companionRefusal);
        setStatus(companionRefusal);
        return true;
    }

    /**
     * Builds the companion source without writing it, so a caller staging several files can decide
     * to write none of them.
     *
     * @param userSource the text to carry the user-code region from, or null to use the generated
     *     source as-is
     * @return the source to write
     */
    private String companionSourceFor(String userSource) {
        // Cleared on the way in so the answer always describes the file being written now.
        companionRefusal = null;
        String generated = defaultCompanionSource();
        String merged = userSource == null ? generated : mergeGeneratedSource(userSource, generated);
        // buildUI() emits addActionListener(this::handler) for every configured event, so a handler
        // added since the file was last written needs its stub adding here too. Without it,
        // assigning an event and pressing Save left the companion referring to a method that did
        // not exist until the source editor happened to be opened, which is the only other place
        // ensureHandler() ran.
        for (String handler : generatedHandlers()) merged = ensureHandler(merged, handler);
        return merged;
    }

    /**
     * Writes the companion Java source for the current document, regenerating everything outside
     * the user-code markers from the .gui model and keeping only what the developer wrote between
     * them.
     *
     * <p>The editor deliberately leaves the generated regions editable, because marking them read
     * only refused every keystroke wherever the caret happened to land. That makes regenerating
     * here the thing that keeps the promise the editor makes: edits to imports, buildUI or the
     * class braces cannot survive to diverge from the document or stop the file compiling.
     *
     * @param path the companion source path
     * @param userSource the text to carry the user-code region from -- the editor buffer when the
     *     code pane is saving, the file on disk when the designer is saving
     * @return true when the file reached disk
     */
    private boolean writeCompanionSource(String path, String userSource) {
        try {
            ProjectIO.write(path, companionSourceFor(userSource));
            return true;
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Source save failed: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Writes the binding model exactly as typed.
     *
     * <p>It must not go through {@link #saveSource(String, String)}: that regenerates the companion
     * from the .gui document and appends a stub for every configured event handler, which in a
     * model file means methods referring to an ActionEvent it does not import. An ordinary model
     * edit then left the project uncompilable.
     *
     * @param path the model source path
     * @param source the editor buffer to write
     */
    private void saveModelSource(String path, String source) {
        try {
            ProjectIO.write(path, source);
            editorBufferOnDisk = source;
            setStatus("Saved the binding model");
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Model save failed: " + ex.getMessage());
        }
    }

    private boolean saveSource(String path, String source) {
        if (writeCompanionSource(path, source)) {
            // The file now matches what was written, not the raw buffer: the generated regions were
            // regenerated on the way out, so Close must compare against that.
            String written = ProjectIO.exists(path) ? readQuietly(path) : null;
            editorBuffer = written == null ? editorBuffer : written;
            editorBufferOnDisk = editorBuffer;
            setStatus("Saved companion Java source");
            return true;
        }
        return false;
    }

    /**
     * Asks whether a model that no longer matches the form may be regenerated.
     *
     * <p>Package visible so a test can answer it without a dialog.
     *
     * @return true when the caller may replace it
     */
    boolean confirmModelRegeneration() {
        if (modelRegenerationDeclined == document) return false; //NOPMD CompareObjectsWithEquals
        if (cannotAskTheUser()) return false;
        if (com.codename1.ui.Dialog.show("Regenerate the binding model?",
                "This form has bindable components the model does not know about, so they will not"
                + " bind. Regenerate it? Your own changes to that file are replaced.",
                "Regenerate", "Keep mine")) {
            return true;
        }
        // Remembered for this form, or every save would ask again about a model the user has
        // already decided to keep.
        modelRegenerationDeclined = document;
        setStatus("Kept your model; the components it does not name will not bind");
        return false;
    }

    /** The document whose model the user chose to keep as it is. */
    private GuiDocument modelRegenerationDeclined;

    /**
     * Whether the model on disk still describes the form's bindable components.
     *
     * <p>Regeneration was armed only by a strategy change, so adding, renaming or deleting a
     * bindable control left the existing model naming the old ones. UiBinding binds by exact name
     * and the annotation binder writes the names into the model, so those controls silently
     * stopped binding -- nothing failed, they just did nothing.
     *
     * <p>Only the set of names is compared. The model is generated from them, so a difference is
     * this generator's business; anything else in the file is the developer's and is not a reason
     * to overwrite it.
     *
     * @param modelPath the model file for this form
     * @return true when the model must be rewritten
     */
    private boolean modelHasDivergedFromTheForm(String modelPath) {
        if (document == null || "none".equals(value(document.root(), "bindingStrategy", "properties"))) return false;
        if (!ProjectIO.exists(modelPath)) return false;
        String existing = readQuietly(modelPath);
        if (existing == null) return false;
        // The bound names, not any identifier: both strategies write the name as a string literal
        // -- new Property<>("email", ...) and @Bind(name = "email", ...) -- while a plain
        // identifier search matched a setter parameter and called a stale model current.
        Set<String> bound = boundNames(existing);
        for (Element element : document.components()) {
            if (element == document.root() || !isBindable(value(element, "type", ""))) continue; //NOPMD CompareObjectsWithEquals
            if (!bound.contains(value(element, "name", javaName(element)))) return true;
        }
        return false;
    }

    /**
     * The names a model actually binds: the two declaration forms this generator writes.
     *
     * <p>Every string literal was too broad -- an error message or a validation value in a
     * customised model that happened to equal a component's name made an unbound control look
     * bound, which is the same class of false positive as matching a setter parameter.
     *
     * @param source the model source
     * @return the bound names
     */
    private static Set<String> boundNames(String source) {
        Set<String> out = new LinkedHashSet<>();
        collectBoundNames(source, "new Property<", out, false);
        collectBoundNames(source, "@Bind(", out, true);
        return out;
    }

    /**
     * Adds the name each occurrence of a binding declaration carries.
     *
     * @param source the model source
     * @param marker the text introducing the declaration
     * @param out where to put the names
     * @param afterNameAttribute true when the literal follows a {@code name =} attribute
     */
    private static void collectBoundNames(String source, String marker, Set<String> out,
            boolean afterNameAttribute) {
        int at = source.indexOf(marker);
        while (at >= 0) {
            int from = at + marker.length();
            if (afterNameAttribute) {
                int name = source.indexOf("name", from);
                int close = source.indexOf(')', from);
                if (name < 0 || close >= 0 && name > close) {
                    at = source.indexOf(marker, from);
                    continue;
                }
                from = name;
            }
            int quote = source.indexOf('"', from);
            int end = quote < 0 ? -1 : source.indexOf('"', quote + 1);
            // The literal has to be part of this declaration, not the next statement's.
            int statementEnd = source.indexOf(';', from);
            if (quote >= 0 && end > quote && (statementEnd < 0 || quote < statementEnd)) {
                out.add(source.substring(quote + 1, end));
            }
            at = source.indexOf(marker, from);
        }
    }

    /**
     * True for the component types the binding model carries a property for.
     *
     * @param type the {@code type} attribute
     * @return true when the component binds
     */
    private static boolean isBindable(String type) {
        return "TextField".equals(type) || "TextArea".equals(type)
                || "CheckBox".equals(type) || "RadioButton".equals(type);
    }

    /** Reads a file for a comparison that must not fail the operation it belongs to. */
    private static String readQuietly(String path) {
        try {
            return ProjectIO.read(path);
        } catch (Exception unreadable) {
            return null;
        }
    }

    private void saveSourceAndModel(String path, String source) {
        // Staged like the form save: this pane writes a companion that refers to <Form>Model and
        // then creates that model, so a failure between the two left source committed against a
        // type that does not exist. Nothing is kept unless both land.
        List<String[]> undo = new ArrayList<>();
        String modelPath = path.substring(0, path.length() - 5) + "Model.java";
        // A strategy change the user agreed to regenerate for is pending on the document, not on
        // whichever pane happens to save it. Honouring it only in the toolbar save committed this
        // companion against the previous strategy's model, and the project stayed uncompilable
        // until something else saved the form.
        boolean rewriteModel = regenerateModelFor == document; //NOPMD CompareObjectsWithEquals
        // The same reconciliation the toolbar save does. Checking only a pending rewrite or a
        // missing file meant saving from the Code pane wrote the .gui and the companion while
        // leaving a model that does not name the new control, so it stayed unbound until some
        // later toolbar save happened to notice.
        if (!rewriteModel && modelHasDivergedFromTheForm(modelPath)) {
            rewriteModel = confirmModelRegeneration();
        }
        boolean needsModel = !rewriteModel
                && !"none".equals(value(document.root(), "bindingStrategy", "properties"))
                && !ProjectIO.exists(modelPath);
        try {
            final String companion = companionSourceFor(source);
            if (companionSaveBlocked()) {
                setStatus("Save refused; nothing was written");
                return;
            }
            writeTracked(undo, path, companion);
            // The companion is generated from the in-memory document, so the .gui goes with it.
            // Writing only the Java left the two disagreeing whenever the designer had unsaved
            // structural changes: discarding them afterwards kept a companion describing a
            // component tree the form no longer had.
            boolean documentWasModified = document.isModified();
            if (documentWasModified) writeTracked(undo, document.path(), document.toXml());
            if (rewriteModel || needsModel) {
                writeTracked(undo, modelPath, generatedModelSource());
                setStatus(rewriteModel ? "Saved form source and regenerated its binding model"
                        : "Saved form source and created its binding model");
            } else {
                setStatus(documentWasModified ? "Saved form source and the form"
                        : "Saved form source • existing model left unchanged");
            }
            // Cleared only once the model it asked for is on disk, so a failed write leaves the
            // request standing for the next save rather than dropping it silently.
            regenerateModelFor = null;
            // Only once every write has landed. Marking the buffer clean after the companion but
            // before the model meant a failed model write rolled the companion back while Close,
            // form switching and exit all believed there was nothing left unsaved.
            //
            // The baseline is what reached the file, not what the buffer held. Editing outside the
            // markers is allowed and companionSourceFor() regenerates those regions on the way
            // out, so recording the buffer meant the pane reported a clean save while showing text
            // that was never written -- and closed without a word about it. The editor is put back
            // on the saved text, which is also the only honest thing to show.
            editorBuffer = companion;
            editorBufferOnDisk = companion;
            if (documentWasModified) document.markSaved();
            if (activeEditorReopen != null && "source".equals(editorBufferKind)) reopenActiveEditor();
        } catch (IOException ex) {
            restore(undo);
            ToastBar.showErrorMessage("Save failed, nothing was changed: " + ex.getMessage());
            setStatus("Save failed; the companion source is as it was");
        }
    }

    private static final int MODEL_NOT_NEEDED = 0;
    private static final int MODEL_CREATED = 1;
    private static final int MODEL_FAILED = 2;

    /**
     * Writes the binding model the generated companion refers to, when the form uses a binding
     * strategy and the model is not already there.
     *
     * <p>Returns three states rather than a boolean: "already present" and "could not be written"
     * are both "no model was created", but only the second must stop a save from reporting success
     * while the companion references a class that does not exist.
     *
     * @param sourcePath the companion source path
     * @return one of MODEL_NOT_NEEDED, MODEL_CREATED or MODEL_FAILED
     */
    private int ensureBindingModel(String sourcePath) {
        if ("none".equals(value(document.root(), "bindingStrategy", "properties"))) return MODEL_NOT_NEEDED;
        String modelPath = sourcePath.substring(0, sourcePath.length() - 5) + "Model.java";
        if (ProjectIO.exists(modelPath)) return MODEL_NOT_NEEDED;
        try {
            ProjectIO.write(modelPath, generatedModelSource());
            return MODEL_CREATED;
        } catch (IOException ex) {
            ToastBar.showErrorMessage("Model save failed: " + ex.getMessage());
            return MODEL_FAILED;
        }
    }

    private void normalizeCompiledTheme(Hashtable theme) {
        if (theme == null) return;
        // The project's stylesheet almost always says includeNativeBool: true (the archetype's
        // does). Installing such a theme makes UIManager call Display.installNativeTheme(), which
        // writes the native theme into the GLOBAL UIManager -- the builder's own chrome -- even
        // when the theme is going into the canvas's private UIManager. Every inspector field,
        // tile and toolbar then lost the builder's styling (issue #6501). The canvas renders the
        // project's own rules; the native layer is the app's platform look, not something the
        // builder process can stand in for, so the constant is dropped here.
        theme.remove("@includeNativeBool");
        List<Object> keys = new ArrayList<>();
        for (Object key : theme.keySet()) keys.add(key);
        for (Object keyObject : keys) {
            String key = String.valueOf(keyObject);
            Object raw = theme.get(keyObject);
            if (key.endsWith("." + Style.FONT) && raw instanceof String) {
                String font = (String) raw;
                if (font.length() > 1 && font.charAt(0) == '"' && font.charAt(font.length() - 1) == '"') {
                    font = font.substring(1, font.length() - 1);
                }
                try {
                    int style = font.indexOf("Bold") >= 0 ? Font.STYLE_BOLD : Font.STYLE_PLAIN;
                    if (font.indexOf("Italic") >= 0) style |= Font.STYLE_ITALIC;
                    theme.put(keyObject, Font.createTrueTypeFont(font, font).derive(Font.getDefaultFont().getHeight(), style));
                } catch (RuntimeException ex) {
                    theme.put(keyObject, Font.getDefaultFont());
                }
                continue;
            }
            boolean padding = key.endsWith("." + Style.PADDING);
            boolean margin = key.endsWith("." + Style.MARGIN);
            if ((!padding && !margin) || !(raw instanceof String)) continue;
            String unitKey = key.substring(0, key.length() - (padding ? Style.PADDING : Style.MARGIN).length())
                    + (padding ? Style.PADDING_UNIT : Style.MARGIN_UNIT);
            // CSSThemeCompiler already stores plain numbers with their units beside them, per
            // state; re-deriving the units from the now suffix-free text would reset them to px.
            if (theme.get(unitKey) instanceof byte[]) continue;
            String[] values = ((String) raw).split(",");
            if (values.length != 4) continue;
            byte[] units = new byte[4];
            StringBuilder normalized = new StringBuilder();
            for (int i = 0; i < values.length; i++) {
                String item = values[i].trim();
                byte unit = Style.UNIT_TYPE_PIXELS;
                if (item.endsWith("mm")) { unit = Style.UNIT_TYPE_DIPS; item = item.substring(0, item.length() - 2); }
                else if (item.endsWith("px")) item = item.substring(0, item.length() - 2);
                else if (item.endsWith("%")) { unit = Style.UNIT_TYPE_SCREEN_PERCENTAGE; item = item.substring(0, item.length() - 1); }
                units[i] = unit;
                if (i > 0) normalized.append(',');
                normalized.append(item.length() == 0 ? "0" : item);
            }
            theme.put(keyObject, normalized.toString());
            theme.put(unitKey, units);
        }
    }

    private String companionSourcePath() {
        String relative = document.path().substring(ProjectIO.fsUrl(binding.guiDir()).length());
        if (relative.startsWith("/")) relative = relative.substring(1);
        return binding.sourceDir() + "/" + relative.substring(0, relative.length() - 4) + ".java";
    }

    private String defaultCompanionSource() {
        assignJavaNames();
        String form = relativeFormName(document.path());
        int dot = form.lastIndexOf('.');
        String packageName = dot < 0 ? "" : form.substring(0, dot);
        String className = dot < 0 ? form : form.substring(dot + 1);
        String modelName = className + "Model";
        String strategy = value(document.root(), "bindingStrategy", "properties");
        boolean bindingEnabled = !"none".equals(strategy);
        boolean annotationBinding = "bindable".equals(strategy);
        StringBuilder out = new StringBuilder();
        out.append("// <gui-builder-generated>\n");
        if (packageName.length() > 0) out.append("package ").append(packageName).append(";\n\n");
        out.append("import com.codename1.components.Accordion;\n")
                .append("import com.codename1.components.SpanLabel;\n")
                .append("import com.codename1.ui.*;\n")
                .append("import com.codename1.ui.events.ActionEvent;\n")
                .append("import com.codename1.ui.geom.Dimension;\n")
                .append("import com.codename1.ui.layouts.*;\n")
                .append("import com.codename1.ui.table.TableLayout;\n");
        if (bindingEnabled) out.append(annotationBinding
                ? "import com.codename1.binding.Binding;\nimport com.codename1.binding.Binders;\n"
                : "import com.codename1.properties.UiBinding;\n");
        // A .gui whose root is a Container is a reusable piece of UI, not a screen, and a Dialog is
        // neither. Generating "extends Form" for all three produced a class the project could not
        // use as the type it was designed as. Dialog takes the same (title, layout) constructor Form
        // does; Container takes the layout alone.
        String rootType = value(document.root(), "type", "Form");
        boolean containerRoot = "Container".equals(rootType);
        String superClass = containerRoot ? "Container" : "Dialog".equals(rootType) ? "Dialog" : "Form";
        String superCall = containerRoot
                ? "super(" + layoutSource(document.root()) + ");\n"
                : "super(\"" + javaEscape(value(document.root(), "title", className)) + "\", "
                        + layoutSource(document.root()) + ");\n";
        out.append("\n// Generated live from ").append(relativeFormName(document.path())).append(".gui.\n")
                .append("public class ").append(className).append(" extends ").append(superClass).append(" {\n");
        if (bindingEnabled) {
            out.append("    private final ").append(modelName).append(" model;\n")
                    .append(annotationBinding ? "    private Binding binding;\n" : "    private UiBinding.Binding binding;\n");
        }
        for (Element element : document.components()) {
            if (element != document.root()) out.append("    private ").append(javaType(element)).append(" ")
                    .append(javaName(element)).append(";\n");
        }
        if (bindingEnabled) {
            out.append("\n    public ").append(className).append("() { this(new ").append(modelName).append("()); }\n\n")
                    .append("    public ").append(className).append("(").append(modelName).append(" model) {\n")
                    .append("        ").append(superCall)
                    .append("        this.model = model;\n        buildUI();\n")
                    .append(annotationBinding ? "        binding = Binders.bind(model, this);\n    }\n\n"
                            : "        binding = new UiBinding().bind(model, this);\n    }\n\n");
        } else {
            out.append("\n    public ").append(className).append("() {\n")
                    .append("        ").append(superCall).append("        buildUI();\n    }\n\n");
        }
        out.append("    private void buildUI() {\n");
        // The root's own inspector properties belong here. Emitting only the descendants meant a
        // reusable Container root could have its UIID, RTL, visibility or scrolling set in the
        // designer and shown in the preview while the runtime instance kept the defaults.
        if (document.root().getAttribute("uiid") != null) {
            out.append("        setUIID(\"").append(javaEscape(document.root().getAttribute("uiid"))).append("\");\n");
        }
        // Descendants are named in appendGeneratedChildren(); the root was named nowhere, so
        // getName() came back null on the saved screen and an edit to the root's name in the
        // inspector had no runtime effect at all.
        if (document.root().getAttribute("name") != null) {
            out.append("        setName(\"").append(javaEscape(document.root().getAttribute("name"))).append("\");\n");
        }
        appendGeneratedProperties(out, document.root(), "this", rootType, "        ");
        appendGeneratedChildren(out, document.root(), "this", "        ");
        if (!document.commands().isEmpty()) {
            // getToolbar() is null unless the application called Toolbar.setGlobalToolbar(true),
            // so a generated form carrying commands threw a NullPointerException in buildUI() in
            // any project that had not opted in. One is created when it is missing.
            out.append("        Toolbar toolbar = getToolbar();\n")
                    .append("        if (toolbar == null) {\n")
                    .append("            toolbar = new Toolbar();\n")
                    .append("            setToolbar(toolbar);\n")
                    .append("        }\n");
        }
        for (Element command : document.commands()) {
            String placement = value(command, "placement", "right");
            String method = "left".equals(placement) ? "addCommandToLeftBar" : "overflow".equals(placement)
                    ? "addCommandToOverflowMenu" : "side".equals(placement) ? "addCommandToSideMenu" : "addCommandToRightBar";
            // A cleared Event field left handlerIdentifier() with nothing to name and the emitted
            // "this::null" did not compile. An unhandled command is a legitimate thing to want, so
            // it is added without a listener rather than refused.
            String commandHandler = handlerIdentifier(value(command, "actionEvent", ""));
            out.append("        toolbar.").append(method).append("(\"")
                    .append(javaEscape(value(command, "name", "Command"))).append("\", null, ")
                    .append(commandHandler == null ? "e -> { }" : "this::" + commandHandler).append(");\n");
        }
        out.append("    }\n\n");
        if (bindingEnabled) out.append("    public ").append(modelName).append(" getModel() { return model; }\n\n");
        out.append("// </gui-builder-generated>\n")
                .append("// <gui-builder-user-code>\n");
        for (String handler : generatedHandlers()) {
            out.append(handlerStub(handler));
        }
        return out.append("// </gui-builder-user-code>\n")
                .append("// <gui-builder-generated>\n}\n// </gui-builder-generated>\n").toString();
    }

    private void appendGeneratedChildren(StringBuilder out, Element parent, String parentName, String indent) {
        for (int i = 0; i < parent.getNumChildren(); i++) {
            Object value = parent.getChildAt(i);
            if (!(value instanceof Element) || !"component".equals(((Element) value).getTagName())) continue;
            String name = javaName(((Element) value));
            String type = value(((Element) value), "type", "Container");
            out.append(indent).append(name).append(" = ").append(componentSource(((Element) value))).append(";\n")
                    .append(indent).append(name).append(".setName(\"").append(javaEscape(value(((Element) value), "name", name))).append("\");\n");
            if (((Element) value).getAttribute("uiid") != null) out.append(indent).append(name).append(".setUIID(\"")
                    .append(javaEscape(((Element) value).getAttribute("uiid"))).append("\");\n");
            appendHint(out, ((Element) value), name, type, indent);
            appendGeneratedProperties(out, ((Element) value), name, type, indent);
            String handler = actionHandlerName(((Element) value));
            if (handler != null && handler.length() > 0 && firesActionEvents(type)) {
                out.append(indent).append(name).append(".addActionListener(this::").append(handlerIdentifier(handler)).append(");\n");
            }
            if ("Tabs".equals(value(parent, "type", ""))) {
                out.append(indent).append(parentName).append(".addTab(\"").append(javaEscape(value(((Element) value), "name", "Tab")))
                        .append("\", ").append(name).append(");\n");
            } else if ("Accordion".equals(value(parent, "type", ""))) {
                out.append(indent).append(parentName).append(".addContent(\"")
                        .append(javaEscape(value(((Element) value), "name", "Section"))).append("\", ").append(name).append(");\n");
            } else if ("BorderLayout".equals(value(parent, "layout", "BoxLayout"))) {
                out.append(indent).append(parentName).append(".add(BorderLayout.")
                        .append(GuiDocument.effectiveBorderConstraint(parent, ((Element) value)).toUpperCase()).append(", ").append(name).append(");\n");
            } else if ("TableLayout".equals(value(parent, "layout", "BoxLayout"))) {
                out.append(indent).append(parentName).append(".add(((TableLayout) ").append(parentName)
                        .append(".getLayout()).createConstraint(")
                        .append(GuiDocument.effectiveTableRow(parent, ((Element) value)))
                        .append(", ").append(GuiDocument.effectiveTableColumn(parent, ((Element) value))).append(")")
                        .append(".horizontalSpan(").append(value(((Element) value), "tableHorizontalSpan", "1")).append(")")
                        .append(".verticalSpan(").append(value(((Element) value), "tableVerticalSpan", "1")).append(")")
                        // The preview honours these percentages, so a form designed against them
                        // collapses to preferred-size columns at runtime when they are dropped here.
                        .append(percentageConstraint(((Element) value), "tableWidth", "widthPercentage"))
                        .append(percentageConstraint(((Element) value), "tableHeight", "heightPercentage"))
                        .append(", ").append(name).append(");\n");
            } else out.append(indent).append(parentName).append(".add(").append(name).append(");\n");
            if (GuiDocument.acceptsChildren(((Element) value))) appendGeneratedChildren(out, ((Element) value), name, indent);
            appendGeneratedTabState(out, ((Element) value), name, type, indent);
        }
        if ("LayeredLayout".equals(value(parent, "layout", "BoxLayout"))) {
            for (Element child : componentChildren(parent)) {
                String name = javaName(child);
                String[] refs = GuidedLayoutSupport.referenceNames(child);
                out.append(indent).append("((LayeredLayout) ").append(parentName).append(".getLayout())")
                        .append(".setInsets(").append(name).append(", \"")
                        .append(javaEscape(value(child, "layeredInsets", "auto auto auto auto"))).append("\")")
                        .append(".setReferenceComponents(").append(name);
                for (int side = 0; side < 4; side++) {
                    Element reference = namedSibling(parent, refs[side]);
                    out.append(", ").append(reference == null ? "null" : javaName(reference));
                }
                out.append(")")
                        .append(".setReferencePositions(").append(name).append(", \"")
                        .append(javaEscape(value(child, "guidedReferencePositions", "0 0 0 0"))).append("\")")
                        .append(".setPercentInsetAnchorHorizontal(").append(name).append(", ")
                        .append(value(child, "guidedHorizontalAnchor", "0")).append("f)")
                        .append(".setPercentInsetAnchorVertical(").append(name).append(", ")
                        .append(value(child, "guidedVerticalAnchor", "0")).append("f);\n");
            }
        }
    }

    /**
     * Emits the inspector properties that the preview applies through
     * {@code ComponentPreviewFactory.applyAttributes}. Without these the designer showed a component
     * as configured while the generated form fell back to every default, so the running app did not
     * match the design. Only attributes the document actually carries are emitted, and only for the
     * types that really own the setter, so the generated source stays readable and always compiles.
     */
    private void appendGeneratedProperties(StringBuilder out, Element element, String name, String type,
            String indent) {
        appendBooleanSetter(out, element, name, indent, "enabled", "setEnabled");
        appendBooleanSetter(out, element, name, indent, "visible", "setVisible");
        appendBooleanSetter(out, element, name, indent, "rtl", "setRTL");
        if (isLabelType(type) || "SpanLabel".equals(type)) {
            appendIntSetter(out, element, name, indent, "gap", "setGap");
        }
        if (isLabelType(type) || "TextArea".equals(type) || "TextField".equals(type)) {
            String alignment = element.getAttribute("alignment");
            if (alignment != null) out.append(indent).append(name).append(".setAlignment(Component.")
                    .append(alignmentConstant(alignment)).append(");\n");
        }
        if (isLabelType(type)) {
            appendBooleanSetter(out, element, name, indent, "tickerEnabled", "setTickerEnabled");
        }
        if ("Button".equals(type)) appendBooleanSetter(out, element, name, indent, "toggle", "setToggle");
        if ("CheckBox".equals(type) || "RadioButton".equals(type)) {
            appendBooleanSetter(out, element, name, indent, "selected", "setSelected");
        }
        if ("TextField".equals(type) || "TextArea".equals(type)) {
            appendIntSetter(out, element, name, indent, "columns", "setColumns");
            appendIntSetter(out, element, name, indent, "maxSize", "setMaxSize");
            appendBooleanSetter(out, element, name, indent, "editable", "setEditable");
            appendBooleanSetter(out, element, name, indent, "growByContent", "setGrowByContent");
            String constraint = element.getAttribute("constraint");
            if (constraint != null) out.append(indent).append(name).append(".setConstraint(TextArea.")
                    .append(constraintConstant(constraint)).append(");\n");
        }
        if ("TextArea".equals(type)) appendIntSetter(out, element, name, indent, "rows", "setRows");
        if ("Slider".equals(type)) {
            appendIntSetter(out, element, name, indent, "minValue", "setMinValue");
            appendIntSetter(out, element, name, indent, "maxValue", "setMaxValue");
            appendIntSetter(out, element, name, indent, "progress", "setProgress");
            appendBooleanSetter(out, element, name, indent, "editable", "setEditable");
            appendBooleanSetter(out, element, name, indent, "infinite", "setInfinite");
        }
        if (GuiDocument.acceptsChildren(element)) {
            appendBooleanSetter(out, element, name, indent, "scrollableX", "setScrollableX");
            appendBooleanSetter(out, element, name, indent, "scrollableY", "setScrollableY");
        }
    }

    /**
     * Tab placement and selection are emitted after the tabs themselves, because selecting an index
     * on an empty Tabs throws.
     */
    private void appendGeneratedTabState(StringBuilder out, Element element, String name, String type,
            String indent) {
        if (!"Tabs".equals(type)) return;
        String placement = element.getAttribute("tabPlacement");
        if (placement != null) out.append(indent).append(name).append(".setTabPlacement(Component.")
                .append(tabPlacementConstant(placement)).append(");\n");
        Integer selected = parseInteger(element.getAttribute("selectedIndex"));
        int tabs = componentChildren(element).size();
        if (selected != null && selected.intValue() >= 0 && selected.intValue() < tabs) {
            out.append(indent).append(name).append(".setSelectedIndex(").append(selected.intValue()).append(", false);\n");
        }
    }

    private void appendBooleanSetter(StringBuilder out, Element element, String name, String indent,
            String attribute, String setter) {
        String raw = element.getAttribute(attribute);
        if (raw == null) return;
        out.append(indent).append(name).append('.').append(setter).append('(')
                .append("true".equals(raw) ? "true" : "false").append(");\n");
    }

    private void appendIntSetter(StringBuilder out, Element element, String name, String indent,
            String attribute, String setter) {
        Integer parsed = parseInteger(element.getAttribute(attribute));
        if (parsed == null) return;
        out.append(indent).append(name).append('.').append(setter).append('(').append(parsed.intValue()).append(");\n");
    }

    private String percentageConstraint(Element element, String attribute, String method) {
        Integer parsed = parseInteger(element.getAttribute(attribute));
        return parsed == null || parsed.intValue() < 0 ? "" : "." + method + "(" + parsed.intValue() + ")";
    }

    private boolean isLabelType(String type) {
        return "Label".equals(type) || "Button".equals(type) || "CheckBox".equals(type)
                || "RadioButton".equals(type);
    }

    private static String alignmentConstant(String value) {
        if ("center".equalsIgnoreCase(value)) return "CENTER";
        if ("right".equalsIgnoreCase(value)) return "RIGHT";
        return "LEFT";
    }

    private static String tabPlacementConstant(String value) {
        if ("bottom".equalsIgnoreCase(value)) return "BOTTOM";
        if ("left".equalsIgnoreCase(value)) return "LEFT";
        if ("right".equalsIgnoreCase(value)) return "RIGHT";
        return "TOP";
    }

    private static String constraintConstant(String value) {
        if ("EMAILADDR".equals(value) || "PASSWORD".equals(value) || "NUMERIC".equals(value)
                || "URL".equals(value)) {
            return value;
        }
        return "ANY";
    }

    private String handlerStub(String handler) {
        return "    protected void " + handler + "(ActionEvent event) {\n"
                + "        // Add behavior here.\n    }\n\n";
    }

    private String generatedModelSource() {
        assignJavaNames();
        String form = relativeFormName(document.path());
        int dot = form.lastIndexOf('.');
        String packageName = dot < 0 ? "" : form.substring(0, dot);
        String className = (dot < 0 ? form : form.substring(dot + 1)) + "Model";
        String strategy = value(document.root(), "bindingStrategy", "properties");
        List<Element> bindable = new ArrayList<>();
        for (Element element : document.components()) {
            if (isBindable(value(element, "type", ""))) bindable.add(element);
        }
        StringBuilder out = new StringBuilder();
        if (packageName.length() > 0) out.append("package ").append(packageName).append(";\n\n");
        if ("none".equals(strategy)) {
            return out.append("// Data binding is disabled for this form.\n")
                    .append("public class ").append(className).append(" {\n}\n").toString();
        }
        if ("bindable".equals(strategy)) {
            out.append("import com.codename1.annotations.Bind;\n")
                    .append("import com.codename1.annotations.Bindable;\n")
                    .append("import com.codename1.binding.BindAttr;\n\n")
                    .append("@Bindable\npublic class ").append(className).append(" {\n");
            for (Element element : bindable) {
                String type = value(element, "type", "");
                boolean selected = "CheckBox".equals(type) || "RadioButton".equals(type);
                String name = javaName(element);
                String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
                out.append("    @Bind(name = \"").append(javaEscape(value(element, "name", name)))
                        .append("\", attr = BindAttr.").append(selected ? "SELECTED" : "TEXT").append(")\n")
                        .append("    private ").append(selected ? "boolean" : "String").append(" ").append(name).append(" = ")
                        .append(selected ? String.valueOf("true".equals(value(element, "selected", "false")))
                                : "\"" + javaEscape(value(element, "text", "")) + "\"").append(";\n\n")
                        .append("    public ").append(selected ? "boolean is" : "String get").append(cap).append("() { return ")
                        .append(name).append("; }\n")
                        .append("    public void set").append(cap).append("(").append(selected ? "boolean" : "String")
                        .append(" value) { this.").append(name).append(" = value; }\n\n");
            }
            return out.append("}\n").toString();
        }
        out.append("import com.codename1.properties.*;\n\npublic class ").append(className)
                .append(" implements PropertyBusinessObject {\n");
        for (Element element : bindable) {
            String type = value(element, "type", "");
            boolean selected = "CheckBox".equals(type) || "RadioButton".equals(type);
            out.append("    public final Property<").append(selected ? "Boolean" : "String").append(", ").append(className).append("> ")
                    .append(javaName(element)).append(" = new Property<>(\"").append(javaEscape(value(element, "name", javaName(element))))
                    .append("\", ").append(selected ? String.valueOf("true".equals(value(element, "selected", "false")))
                            : "\"" + javaEscape(value(element, "text", "")) + "\"").append(");\n");
        }
        out.append("    private final PropertyIndex index = new PropertyIndex(this, \"").append(className).append("\"");
        for (Element element : bindable) out.append(", ").append(javaName(element));
        return out.append(");\n    @Override public PropertyIndex getPropertyIndex() { return index; }\n}\n").toString();
    }

    /**
     * Assigns each distinct handler value its own Java identifier.
     *
     * <p>Two values that normalize to the same identifier -- {@code save-item} and
     * {@code save_item} -- collapsed onto one method, and because the stub list deduplicated the
     * normalized name the two controls silently shared a handler. The mapping is built once per
     * document so the listener, the stub and the editor all name the same method.
     */
    private void assignHandlerIdentifiers() {
        handlerIdentifiers = new LinkedHashMap<>();
        Set<String> used = new LinkedHashSet<>();
        for (Element element : document.components()) {
            claimHandlerIdentifier(used, actionHandlerName(element));
        }
        for (Element command : document.commands()) {
            claimHandlerIdentifier(used, value(command, "actionEvent", "onCommand"));
        }
    }

    private void claimHandlerIdentifier(Set<String> used, String raw) {
        if (raw == null || raw.length() == 0 || handlerIdentifiers.containsKey(raw)) return;
        String base = javaIdentifier(raw);
        String candidate = base;
        int suffix = 2;
        while (!used.add(candidate)) {
            candidate = base + suffix;
            suffix++;
        }
        handlerIdentifiers.put(raw, candidate);
    }

    /**
     * The Java method name for a handler value, disambiguated against every other handler in the
     * document.
     *
     * @param raw the configured handler value
     * @return the method name to emit
     */
    private String handlerIdentifier(String raw) {
        if (raw == null || raw.length() == 0) return null;
        String assigned = handlerIdentifiers == null ? null : handlerIdentifiers.get(raw);
        return assigned == null ? javaIdentifier(raw) : assigned;
    }

    /** Raw handler value to the unique Java identifier emitted for it. */
    private Map<String, String> handlerIdentifiers = new LinkedHashMap<>();

    /**
     * The handler method an element's {@code actionEvent} refers to.
     *
     * <p>Older .gui files record the attribute as the boolean {@code true} and the companion
     * declares {@code on<Name>ActionEvent}. Taking the literal value as a method name generated
     * {@code this::true_} against an empty {@code true_} stub, so the migrated form kept the
     * developer's handler and never called it.
     *
     * @param element the component
     * @return the handler name, or null when none is configured
     */
    private String actionHandlerName(Element element) {
        String handler = element.getAttribute("actionEvent");
        if (handler == null || handler.length() == 0 || "false".equals(handler)) return null;
        if ("true".equals(handler)) {
            return "on" + value(element, "name", value(element, "type", "Component")) + "ActionEvent";
        }
        return handler;
    }

    /**
     * True for the component types that expose {@code addActionListener}. The Events tab offers a
     * handler for all of them and a stub is generated either way, so leaving text inputs and
     * sliders out here produced a form that compiled while the handler was never invoked.
     *
     * @param type the {@code type} attribute of the element
     * @return true when a listener can be registered on this type
     */
    private static boolean firesActionEvents(String type) {
        return "Button".equals(type) || "CheckBox".equals(type) || "RadioButton".equals(type)
                || "TextField".equals(type) || "TextArea".equals(type) || "Slider".equals(type);
    }

    /**
     * True for the root types that carry a title and a toolbar. {@code cn1:create-gui-form
     * -DguiType=Dialog} is explicitly supported and the generator already keeps Dialog as the
     * superclass, so a Form-only test left those forms unable to edit the very attributes the
     * generated source consumes.
     *
     * @param type the {@code type} attribute of the element
     * @return true when the element behaves like a form
     */
    private static boolean isFormLike(String type) {
        return "Form".equals(type) || "Dialog".equals(type);
    }

    private String javaType(Element element) {
        String type = value(element, "type", "Container");
        return isFormLike(type) ? "Container" : type;
    }

    /**
     * Appends the hint for a text component. The inspector offers Hint for TextArea and applies it
     * live, so omitting it from the generated source made it vanish on the next canvas rebuild and
     * never reach the compiled form.
     *
     * @param out the source being built
     * @param element the component element
     * @param name the generated field name
     * @param type the component type
     * @param indent the current indent
     */
    private void appendHint(StringBuilder out, Element element, String name, String type, String indent) {
        if (!"TextArea".equals(type)) return;
        String hint = element.getAttribute("hint");
        if (hint == null || hint.length() == 0) return;
        out.append(indent).append(name).append(".setHint(\"").append(javaEscape(hint)).append("\");\n");
    }

    private String componentSource(Element element) {
        String type = value(element, "type", "Container");
        // The same fallback the canvas uses, so a .gui that omits text does not preview as
        // "Button" and run blank. An attribute the user deliberately emptied still generates
        // empty, because value() treats a present-but-empty attribute as a value.
        String defaultText = GuiDocument.defaultTextFor(type);
        String text = "\"" + javaEscape(value(element, "text", defaultText == null ? "" : defaultText)) + "\"";
        String source;
        if ("Container".equals(type)) source = "new Container(" + layoutSource(element) + ")";
        else if ("Tabs".equals(type)) source = "new Tabs()";
        // Accordion is a child-accepting type the document model already supports, and it lives in
        // com.codename1.components with no String constructor, so the generic "new Type(text)"
        // fallback produced source that does not compile.
        else if ("Accordion".equals(type)) source = "new Accordion()";
        else if ("Slider".equals(type)) source = "new Slider()";
        else if ("TextField".equals(type)) {
            String defaultHint = GuiDocument.defaultHintFor(type);
            source = "new TextField(" + text + ", \""
                    + javaEscape(value(element, "hint", defaultHint == null ? "" : defaultHint)) + "\")";
        }
        else if ("TextArea".equals(type)) source = "new TextArea(" + text + ")";
        else source = "new " + type + "(" + text + ")";
        String fixedWidth = element.getAttribute("guidedPreferredWidth");
        String fixedHeight = element.getAttribute("guidedPreferredHeight");
        if (fixedWidth == null && fixedHeight == null) return source;
        return source + " { @Override protected Dimension calcPreferredSize() { "
                + "Dimension size = super.calcPreferredSize(); "
                + (fixedWidth == null ? "" : "size.setWidth(" + fixedWidth + "); ")
                + (fixedHeight == null ? "" : "size.setHeight(" + fixedHeight + "); ")
                + "return size; } }";
    }

    private String layoutSource(Element element) {
        String layout = value(element, "layout", "BoxLayout");
        if ("BorderLayout".equals(layout)) return "new BorderLayout()";
        if ("FlowLayout".equals(layout)) return "new FlowLayout()";
        if ("GridLayout".equals(layout)) return "new GridLayout(" + value(element, "gridLayoutRows", "1") + ", " + value(element, "gridLayoutColumns", "2") + ")";
        if ("TableLayout".equals(layout)) return "new TableLayout(" + value(element, "tableLayoutRows", "2") + ", " + value(element, "tableLayoutColumns", "2") + ")";
        if ("LayeredLayout".equals(layout)) return "new LayeredLayout()";
        return "X".equals(value(element, "boxLayoutAxis", "Y")) ? "BoxLayout.x()" : "BoxLayout.y()";
    }

    private List<String> generatedHandlers() {
        List<String> handlers = new ArrayList<>();
        for (Element element : document.components()) {
            String handler = handlerIdentifier(actionHandlerName(element));
            if (handler != null && !handlers.contains(handler)) handlers.add(handler);
        }
        for (Element command : document.commands()) {
            String handler = handlerIdentifier(value(command, "actionEvent", "onCommand"));
            if (handler != null && !handlers.contains(handler)) handlers.add(handler);
        }
        return handlers;
    }

    /**
     * The Java name of a component, unique across the document. A .gui may legitimately name two
     * components "foo-bar" and "foo_bar", or name one "class"; both produce companion source that
     * does not compile unless the names are disambiguated here.
     */
    private String javaName(Element element) {
        String assigned = javaNames.get(element);
        return assigned != null ? assigned : javaIdentifier(value(element, "name", value(element, "type", "component")));
    }

    /** Recomputed for every generation because a rename changes every name after it. */
    private void assignJavaNames() {
        javaNames = new LinkedHashMap<>();
        assignHandlerIdentifiers();
        Set<String> used = new LinkedHashSet<>();
        // the names the generated class itself declares
        used.add("model");
        used.add("binding");
        used.add("buildUI");
        // The PropertyBusinessObject model declares its own PropertyIndex called index, so a
        // bindable control named "index" produced a model with two fields of that name.
        used.add("index");
        // Accessor names are claimed alongside field names. The @Bindable model derives getX/setX
        // by capitalising the first letter, so "email" and "Email" are distinct fields that produce
        // one pair of accessors and a model that will not compile.
        Set<String> accessors = new LinkedHashSet<>();
        // The accessors every class already inherits. A bindable component named "Class" produced
        // "public String getClass()", which cannot override the final Object.getClass() and left
        // the generated model uncompilable -- the check only looked at accessors this generator
        // had already emitted, so nothing was there to collide with.
        accessors.add(accessorSuffix("class"));
        accessors.add(accessorSuffix("hashCode"));
        accessors.add(accessorSuffix("toString"));
        for (Element element : document.components()) {
            if (element == document.root()) continue;
            String base = javaIdentifier(value(element, "name", value(element, "type", "component")));
            String candidate = base;
            int suffix = 2;
            while (!used.add(candidate) || !accessors.add(accessorSuffix(candidate))) {
                used.remove(candidate);
                candidate = base + suffix;
                suffix++;
            }
            javaNames.put(element, candidate);
        }
    }

    private String javaIdentifier(String value) {
        String cleaned = value == null ? "component" : value.replaceAll("[^A-Za-z0-9_$]", "_");
        if (cleaned.length() == 0) return "component";
        char first = cleaned.charAt(0);
        boolean validStart = first == '_' || first == '$' || first >= 'A' && first <= 'Z' || first >= 'a' && first <= 'z';
        String identifier = validStart ? cleaned : "_" + cleaned;
        // A component may legitimately be called "class" or "new"; the field or method generated
        // from it may not.
        return isJavaReserved(identifier) ? identifier + "_" : identifier;
    }

    private static final String JAVA_RESERVED = "|abstract|assert|boolean|break|byte|case|catch|"
            + "char|class|const|continue|default|do|double|else|enum|extends|false|final|finally|"
            + "float|for|goto|if|implements|import|instanceof|int|interface|long|native|new|null|"
            + "package|private|protected|public|return|short|static|strictfp|super|switch|"
            + "synchronized|this|throw|throws|transient|true|try|void|volatile|while|_|var|record|"
            + "sealed|permits|yield|";

    /**
     * The capitalised stem the generated accessors use, so two field names that differ only in the
     * case of their first letter can be told apart before they collide as getX/setX.
     *
     * @param name the field name
     * @return the accessor stem
     */
    private static String accessorSuffix(String name) {
        return name.length() == 0 ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static boolean isJavaReserved(String identifier) {
        return JAVA_RESERVED.indexOf("|" + identifier + "|") >= 0;
    }
    /**
     * A Java string literal body for an attribute value.
     *
     * <p>A carriage return is escaped rather than dropped. The document keeps one -- a TextArea
     * imported with {@code &#13;} has it -- and the preview shows it, so deleting it here quietly
     * joined the surrounding text in the running application and nowhere else. Tab too, which had
     * the same exposure without being reported.
     *
     * @param value the attribute value
     * @return the text to put between the quotes
     */
    private String javaEscape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private String ensureHandler(String source, String handler) {
        if (declaresActionHandler(source, handler)) return source;
        // markerLine(), not indexOf: the same text inside a string literal or comment would
        // otherwise take the stub with it and leave the companion malformed. This is the sibling
        // of the search fixed in mergeGeneratedSource and should have been changed with it.
        int close = markerLine(source, "// </gui-builder-user-code>", 0);
        if (close < 0) close = source.lastIndexOf('}');
        String method = "\n    private void " + handler + "(ActionEvent event) {\n"
                + "        // Add event behavior here.\n"
                + "    }\n";
        return close < 0 ? source + method : source.substring(0, close) + method + source.substring(close);
    }

    /**
     * True when the source already declares {@code handler(ActionEvent)}.
     *
     * <p>Matching on {@code handler + "("} alone was wrong twice over: a handler named
     * {@code buildUI} found the generated zero-argument {@code buildUI()} and skipped the overload
     * the listener needs, and any comment or call containing the same text did the same. Only a
     * declaration taking an ActionEvent counts.
     *
     * @param source the companion source
     * @param handler the handler method name
     * @return true when the stub is already there
     */
    private boolean declaresActionHandler(String source, String handler) {
        // Comments masked first: a commented-out handler or a line of prose naming it used to
        // count as a declaration and suppress the stub the generated listener needs.
        String code = stripComments(source);
        // And the form's own class body, at member level. An unscoped scan let a trailing helper's
        // Helper.onClick(ActionEvent) satisfy the check, so ensureHandler() left the stub out while
        // buildUI() still emitted this::onClick and the companion did not compile.
        int classAt = declarationNamed(code, expectedCompanionClassName());
        int bodyStart = classAt < 0 ? -1 : code.indexOf('{', classAt);
        int bodyEnd = bodyStart < 0 ? code.length() : matchingBrace(code, bodyStart);
        if (bodyEnd < 0) bodyEnd = code.length();
        // A fragment of members has no class braces of its own, so its members sit at depth zero.
        int memberDepth = bodyStart < 0 ? 0 : 1;
        int at = 0;
        while (true) {
            at = code.indexOf(handler, at);
            if (at < 0) return false;
            if (at < bodyStart || at > bodyEnd || braceDepth(code, bodyStart < 0 ? 0 : bodyStart, at) != memberDepth) {
                at += handler.length();
                continue;
            }
            int after = at + handler.length();
            // Whole word, and not receiver qualified: "helper.onClick(new ActionEvent(this))" is a
            // call, and accepting it suppressed the stub the generated this::onClick listener needs.
            char previous = at == 0 ? ' ' : code.charAt(at - 1);
            boolean boundedLeft = !isIdentifierChar(previous) && previous != '.';
            int open = skipSpaces(code, after);
            if (boundedLeft && open < code.length() && code.charAt(open) == '(') {
                int close = matchingParenthesis(code, open);
                if (close > open && isSingleActionEventParameter(code.substring(open + 1, close), source)) {
                    // A body follows a declaration; a call is followed by a semicolon or an
                    // operator. Legal formatting puts space before the parenthesis and before the
                    // brace, so "void onClick (ActionEvent event)\n{" is the same declaration, and
                    // a throws clause sits between the two -- requiring the brace immediately
                    // after the parameters reported "void onClick(ActionEvent event) throws
                    // RuntimeException" missing and Save appended a duplicate signature.
                    int body = skipThrowsClause(code, skipSpaces(code, close + 1));
                    if (body < code.length() && code.charAt(body) == '{') return true;
                }
            }
            at = after;
        }
    }

    /**
     * How many unclosed braces stand between two offsets.
     *
     * @param code the comment and literal masked source
     * @param from where to start counting
     * @param to the offset to reach
     * @return the nesting depth at {@code to}
     */
    private static int braceDepth(String code, int from, int to) {
        int depth = 0;
        // cn1-rule: BracketsByHand - stripComments took comments and texts out of the code before
        for (int i = Math.max(0, from); i < to && i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
        }
        return depth;
    }

    /**
     * Removes parameter annotations, including any argument list they carry.
     *
     * @param parameters the text between the method parentheses
     * @return the same text without annotations
     */
    private static String stripAnnotations(String parameters) {
        StringBuilder out = new StringBuilder(parameters.length());
        int at = 0;
        while (at < parameters.length()) {
            char c = parameters.charAt(at);
            if (c != '@') {
                out.append(c);
                at++;
                continue;
            }
            at++;
            // Dots as well as identifier characters: a qualified @com.example.Foo(a = 1, b = 2)
            // stopped at the first dot, so its argument list was never recognised and the comma
            // inside it read as a second parameter -- the declaration was missed and Save appended
            // a duplicate signature.
            while (at < parameters.length()
                    && (isIdentifierChar(parameters.charAt(at)) || parameters.charAt(at) == '.')) {
                at++;
            }
            int open = skipSpaces(parameters, at);
            if (open < parameters.length() && parameters.charAt(open) == '(') {
                int close = matchingParenthesis(parameters, open);
                at = close < 0 ? parameters.length() : close + 1;
            }
        }
        return out.toString();
    }

    /**
     * The parenthesis closing the one at {@code open}, counting nesting.
     *
     * <p>A parameter annotation carrying arguments -- {@code void onClick(@Foo("x") ActionEvent e)}
     * -- puts a closing parenthesis inside the list, and taking the first one read the parameters
     * as the annotation's argument, missed the declaration and let Save append a duplicate.
     *
     * @param text the text to scan
     * @param open the index of the opening parenthesis
     * @return the index of its match, or -1
     */
    private static int matchingParenthesis(String text, int open) {
        int depth = 0;
        // cn1-rule: BracketsByHand - stripComments took comments and texts out of the code before
        for (int at = open; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return at;
            }
        }
        return -1;
    }

    /**
     * True when a parameter list is exactly one ActionEvent.
     *
     * <p>Parsed rather than searched for the substring: a legal overload such as
     * {@code void onClick(String value, ActionEvent event)} contains the text but cannot be used as
     * an ActionListener, and accepting it suppressed the one-argument stub that
     * {@code this::onClick} needs.
     *
     * @param parameters the text between the parentheses
     * @return true when the method can serve as the handler
     */
    private boolean isSingleActionEventParameter(String parameters, String source) {
        return isSingleParameterOfType(parameters, "ActionEvent",
                "com.codename1.ui.events.ActionEvent", source);
    }

    /**
     * True when a parameter list is exactly one parameter of the named type.
     *
     * @param parameters the text between the parentheses
     * @param typeName the simple type name to match
     * @return true when that is the whole parameter list
     */
    private boolean isSingleParameterOfType(String parameters, String typeName, String qualified,
            String source) {
        // Annotations are removed first: their arguments can contain both parentheses and commas,
        // so @Foo("a,b") ActionEvent e would otherwise read as two parameters.
        String only = stripAnnotations(parameters).trim();
        if (only.length() == 0 || only.indexOf(',') >= 0) return false;
        // "com.codename1.ui.events.ActionEvent event", "final ActionEvent e", "ActionEvent<T> e"
        int space = only.lastIndexOf(' ');
        if (space < 0) return false;
        String type = only.substring(0, space).trim();
        int generic = type.indexOf('<');
        if (generic > 0) type = type.substring(0, generic).trim();
        int lastSpace = type.lastIndexOf(' ');
        if (lastSpace >= 0) type = type.substring(lastSpace + 1);
        // A qualified name is compared whole: com.acme.ActionEvent is not ours, and treating it as
        // ours suppressed the handler stub the generated this::handler needs. An unqualified one
        // is resolved against this file's imports, the same way the superclass is.
        if (type.indexOf('.') >= 0) return qualified.equals(type);
        if (!typeName.equals(type)) return false;
        // Only a source with a header can contradict the simple name. declaresActionHandler() is
        // also given bare method text -- the carried members, with no package or imports of their
        // own -- and there is nothing to resolve against there, so the name is taken at face value
        // rather than rejected for want of an import that was never in scope.
        boolean hasHeader = source != null
                && (source.indexOf("import ") >= 0 || source.indexOf("package ") >= 0);
        return !hasHeader || resolvesTo(source, typeName, qualified);
    }

    /**
     * Steps over a {@code throws} clause so the caller sees the body brace behind it.
     *
     * @param code the source with comments and literals already masked
     * @param from the index just past the parameter list
     * @return the index of the first character after the clause, or {@code from} when there is none
     */
    private static int skipThrowsClause(String code, int from) {
        if (!code.startsWith("throws", from)) return from;
        int at = from + "throws".length();
        // "throwsSomething" is an identifier, not a clause.
        if (at < code.length() && isIdentifierChar(code.charAt(at))) return from;
        while (at < code.length()) {
            char c = code.charAt(at);
            if (c == '{' || c == ';') return at;
            // A Java 8 type-use annotation is legal here: throws @Unchecked RuntimeException.
            if (c == '@') {
                int end = annotationEnd(code, at);
                if (end < 0) return from;
                at = end;
                continue;
            }
            // Names, qualifiers and separators only. Anything else means this was never a throws
            // clause, so the caller should judge the text it already had rather than this guess.
            if (!isIdentifierChar(c) && c != '.' && c != ',' && !Character.isWhitespace(c)) return from;
            at++;
        }
        return from;
    }

    /**
     * @param text the text to scan
     * @param from the index to start at
     * @return the index of the first character at or after from that is not whitespace
     */
    private static int skipSpaces(String text, int from) {
        int at = from;
        // Line terminators too. The comment at the call site claimed Allman bracing was handled
        // while this skipped only spaces and tabs, so "void onClick(ActionEvent event)\n{" was
        // missed and Save appended a second method with the same signature.
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
        return at;
    }

    private String mergeGeneratedSource(String existing, String generated) {
        // Each attempt answers for itself. Leaving this to companionSourceFor() meant a refusal
        // recorded by one merge was still standing for the next, so a file that regenerates
        // perfectly well was refused because a previous one could not be.
        companionRefusal = null;
        String startMarker = "// <gui-builder-user-code>";
        String endMarker = "// </gui-builder-user-code>";
        int oldStart = markerLine(existing, startMarker, 0);
        int oldEnd = markerLine(existing, endMarker, oldStart < 0 ? 0 : oldStart);
        if (oldStart < 0 || oldEnd < oldStart) {
            if (existing.indexOf("// Generated live from ") >= 0) {
                // One of ours with its markers damaged. The source pane deliberately leaves the
                // generated regions editable, so a stray keystroke on a marker line is easy, and
                // reading that as "the user region is empty" replaced the whole file with the
                // template -- every method the developer had written, gone on the next save.
                companionRefusal = "Cannot regenerate " + className(existing)
                        + ": its user-code markers are missing or out of order - restore"
                        + " // <gui-builder-user-code> and // </gui-builder-user-code>";
                setStatus(companionRefusal);
                return existing;
            }
            String migrated = migrateLegacySource(existing, generated);
            return migrated != null ? migrated : existing;
        }
        int newStart = markerLine(generated, startMarker, 0);
        int newEnd = markerLine(generated, endMarker, newStart < 0 ? 0 : newStart);
        if (newStart < 0 || newEnd < newStart) return generated;
        String userCode = existing.substring(oldStart + startMarker.length(), oldEnd);
        // Imports too. Migration adds them once, but every later save takes this branch, and
        // keeping only the marker body dropped them again on the second ordinary Save while the
        // methods that need them stayed.
        String withImports = carriedImports(existing, generated);
        // And whatever the file declares after the class. Migration puts a top level helper back
        // once, but this branch runs on every later save and rebuilds from the template, so the
        // helper survived exactly one save and was deleted by the next.
        String trailing = trailingAfterGeneratedClass(existing);
        // The annotations as well. Migration puts them on once, but this branch runs on every
        // later save and rebuilds the declaration from the template, so a registration marker
        // survived migration and vanished on the next save.
        withImports = carryClassAnnotations(existing, withImports);
        // And the interfaces. This is the fourth thing migration adds outside the marker regions
        // that this branch had to be taught to reapply, after the imports, the trailing
        // declarations and the annotations -- so this time I went through what migration does and
        // there is nothing left: everything else it adds lands inside the user region, which is
        // carried verbatim.
        withImports = carryImplements(withImports, headerClause(legacyClassHeader(existing), "implements"));
        int keepStart = markerLine(withImports, startMarker, 0);
        int keepEnd = markerLine(withImports, endMarker, keepStart < 0 ? 0 : keepStart);
        if (keepStart < 0 || keepEnd < keepStart) {
            return generated.substring(0, newStart + startMarker.length()) + userCode
                    + generated.substring(newEnd) + trailing;
        }
        return withImports.substring(0, keepStart + startMarker.length()) + userCode
                + withImports.substring(keepEnd) + trailing;
    }

    /**
     * Whatever one of our own companions declares after its final generated marker.
     *
     * @param existing the companion on disk
     * @return the declarations, ready to append, or an empty string
     */
    private static String trailingAfterGeneratedClass(String existing) {
        String marker = "// </gui-builder-generated>";
        int at = -1;
        int next = markerLine(existing, marker, 0);
        while (next >= 0) {
            at = next;
            next = markerLine(existing, marker, next + marker.length());
        }
        if (at < 0) return "";
        String trailing = existing.substring(at + marker.length()).trim();
        return trailing.length() == 0 ? "" : "\n" + trailing + "\n";
    }

    /**
     * Rewrites {@code gui_name} references to the field names this generator emits.
     *
     * @param carried the developer code being moved into the user region
     * @return the same code referring to the current field names
     */
    private String renameLegacyFieldReferences(String carried) {
        Map<String, String> byAlias = new LinkedHashMap<>();
        for (Element element : document.components()) {
            if (element == document.root()) continue; //NOPMD CompareObjectsWithEquals
            // The alias in the carried code is gui_ plus the component's own name, which is what
            // the old builder declared. Deriving it from javaName() searched for the name this
            // generator settled on instead: controls called "email" and "Email" make the second
            // field Email2, so migration looked for gui_Email2 while the developer's code says
            // gui_Email, and the companion was left referring to a field the class does not have.
            String alias = "gui_" + javaIdentifier(value(element, "name", value(element, "type", "component")));
            // Two controls sharing a name shared one alias in the old source as well, so there is
            // nothing to tell them apart; the first wins rather than the last.
            if (!byAlias.containsKey(alias)) byAlias.put(alias, javaName(element));
        }
        if (byAlias.isEmpty()) return carried;
        // Identifier tokens only, and only outside literals and comments. A textual replacement
        // also rewrote @Named("gui_submit") and analytics keys that merely look like an alias, so
        // migrating a field reference silently changed behaviour that had nothing to do with the
        // generated field. stripComments() blanks literals and comments while preserving every
        // offset, which makes it exactly the mask this needs: a character it blanked is content.
        String mask = stripComments(carried);
        StringBuilder out = new StringBuilder(carried.length());
        int at = 0;
        while (at < carried.length()) {
            char masked = mask.charAt(at);
            if (!isIdentifierChar(masked) || at > 0 && isIdentifierChar(mask.charAt(at - 1))) {
                out.append(carried.charAt(at));
                at++;
                continue;
            }
            int end = at;
            while (end < mask.length() && isIdentifierChar(mask.charAt(end))) end++;
            String token = carried.substring(at, end);
            String replacement = byAlias.get(token);
            out.append(replacement == null ? token : replacement);
            at = end;
        }
        return out.toString();
    }

    /**
     * True when an annotation sits in front of a constructor.
     *
     * @param code the comment masked source
     * @param constructorAt the index of the constructor's name
     * @return true when the declaration carries an annotation
     */
    private static boolean constructorIsAnnotated(String code, int constructorAt) {
        char[] masked = blankAnnotations(code, constructorAt);
        int at = constructorAt;
        // Back over the modifiers. If blanking an annotation is what cleared the text behind them,
        // the declaration was annotated.
        while (at > 0) {
            char c = masked[at - 1];
            if (!Character.isWhitespace(c) && !isIdentifierChar(c)) break;
            at--;
        }
        return !code.substring(at, constructorAt).equals(new String(masked, at, constructorAt - at));
    }

    /**
     * The name of a single-parameter list, or null when there is not exactly one.
     *
     * @param parameters the text between the parentheses
     * @return the parameter's name
     */
    private static String soleParameterName(String parameters) {
        String only = stripAnnotations(parameters).trim();
        if (only.length() == 0 || only.indexOf(',') >= 0) return null;
        int space = only.lastIndexOf(' ');
        return space < 0 ? null : only.substring(space + 1).trim();
    }

    /**
     * True when a constructor body does more than the old scaffold's did.
     *
     * <p>The scaffold only chained and called its initializer, and both are reproduced by the
     * generated constructor or the delegate. Anything else is the developer's, and nothing puts it
     * back, so the caller refuses rather than deleting it with the constructor.
     *
     * @param body the constructor's text, from its parameter list to its closing brace
     * @return true when a statement would be lost by removing the constructor
     */
    private static boolean hasCustomConstructorBody(String body, String parameterName) {
        int open = body.indexOf('{');
        if (open < 0) return false;
        String statements = stripComments(body.substring(open + 1));
        int at = 0;
        int start = 0;
        int depth = 0;
        // cn1-rule: BracketsByHand - a statement with a text in it is the developer's, wherever it is cut
        while (at < statements.length()) {
            char c = statements.charAt(at);
            if (c == '(' || c == '{') depth++;
            else if (c == ')' || c == '}') depth--;
            if (c == ';' && depth <= 0) {
                if (isCustomStatement(statements.substring(start, at), parameterName)) return true;
                start = at + 1;
            }
            at++;
        }
        return isCustomStatement(statements.substring(Math.min(start, statements.length())), parameterName);
    }

    /** True for a statement the scaffold would not have written. */
    private static boolean isCustomStatement(String statement, String parameterName) {
        String only = statement.trim();
        if (only.length() == 0 || "}".equals(only)) return false;
        while (only.endsWith("}")) only = only.substring(0, only.length() - 1).trim();
        if (only.length() == 0) return false;
        // A super call with arguments is the developer's: the scaffold never wrote one, and
        // removing the constructor replaced their super("Runtime title", new BorderLayout()) with
        // whatever the .gui says, quietly changing what the screen does. The argument-less form is
        // what the compiler would have inserted anyway.
        if (only.startsWith("super(")) return !"super()".equals(withoutSpaces(only));
        // Same reasoning for the chain: the scaffold wrote this(Resources.getGlobalResources()),
        // and anything else -- this(createTenantResources()) -- is a choice the developer made
        // that the generated constructor knows nothing about and would silently drop.
        if (only.startsWith("this(")) {
            String call = withoutSpaces(only);
            return !"this()".equals(call)
                    && !"this(Resources.getGlobalResources())".equals(call)
                    && !"this(com.codename1.ui.util.Resources.getGlobalResources())".equals(call);
        }
        // The exact call, not a prefix: initGuiBuilderComponentsExtra() is the developer's helper
        // and would have gone with the constructor.
        int paren = only.indexOf('(');
        if (paren < 0 || !"initGuiBuilderComponents".equals(only.substring(0, paren).trim())) return true;
        // And only the arguments the scaffold passed. initGuiBuilderComponents(
        // registerAndGetResources()) runs the developer's helper for its side effects, and
        // removing the constructor runs nothing at all.
        int close = only.lastIndexOf(')');
        if (close < paren) return true;
        String arguments = withoutSpaces(only.substring(paren + 1, close));
        // An identifier is only the scaffold's if it is this constructor's own Resources
        // parameter. The names were hard-coded, so a no-argument constructor calling
        // initGuiBuilderComponents(res) against a field named res read as scaffolding and the
        // developer's resource selection went with the constructor.
        return arguments.length() != 0
                && !"Resources.getGlobalResources()".equals(arguments)
                && !"com.codename1.ui.util.Resources.getGlobalResources()".equals(arguments)
                && !arguments.equals(parameterName);
    }

    /** The statement with its whitespace removed, for comparing against a canonical form. */
    private static String withoutSpaces(String statement) {
        StringBuilder out = new StringBuilder(statement.length());
        for (int i = 0; i < statement.length(); i++) {
            char c = statement.charAt(i);
            if (!Character.isWhitespace(c)) out.append(c);
        }
        return out.toString();
    }

    /**
     * The {@code throws} clause between a parameter list and a body, ready to append.
     *
     * @param code the comment masked source
     * @param parametersEnd the index of the closing parenthesis
     * @return the clause with a leading space, or an empty string
     */
    private static String constructorThrowsClause(String code, int parametersEnd) {
        int from = skipSpaces(code, parametersEnd + 1);
        int end = skipThrowsClause(code, from);
        if (end == from) return "";
        String clause = code.substring(from, end).trim();
        return clause.length() == 0 ? "" : " " + clause;
    }

    /**
     * A delegating {@code (Resources)} constructor when the legacy file declared one, so callers
     * outside the companion keep compiling after migration.
     *
     * @param existing the legacy source
     * @return the constructor to carry over, or an empty string
     */
    private String legacyResourcesConstructor(String existing) {
        String className = className(existing);
        if (className.length() == 0) return "";
        String code = stripComments(existing);
        int at = constructorAt(code, className, 0);
        while (at >= 0) {
            int open = code.indexOf('(', at);
            // Balanced, like removeConstructors(): the first ')' is the annotation's in
            // "@Named(\"theme\") Resources resources", so this stopped recognising the overload
            // while the removal path -- which counts nesting -- still took it away. No delegate
            // was added and every caller of the old constructor stopped compiling.
            int close = matchingParenthesis(code, open);
            // The same test removeConstructors() uses, so the delegate is added exactly when the
            // constructor it stands in for was taken away.
            if (close > open && isSingleParameterOfType(code.substring(open + 1, close), "Resources",
                    "com.codename1.ui.util.Resources", existing)) {
                // The delegate declares a plain parameter, so an annotation on the original one is
                // not something it can reproduce either.
                if (code.substring(open + 1, close).indexOf('@') >= 0) {
                    companionRefusal = "Cannot migrate " + className + ": its Resources constructor"
                            + " has an annotated parameter, and the delegate that replaces it"
                            + " cannot carry that - the file was left untouched";
                    setStatus(companionRefusal);
                    return "";
                }
                // The scaffold's own constructors live inside the DON'T EDIT block and are dropped
                // with it, so this delegate is their only replacement -- and it cannot carry an
                // annotation the original had, which would leave DI blind to a class that still
                // compiles.
                if (constructorIsAnnotated(code, at)) {
                    companionRefusal = "Cannot migrate " + className + ": its Resources constructor"
                            + " is annotated, and the delegate that replaces it cannot carry that"
                            + " - the file was left untouched";
                    setStatus(companionRefusal);
                    return "";
                }
                // With the clause the original declared. A caller with a dedicated
                // catch (IOException) stopped compiling against a delegate that dropped it, which
                // is the same broken-callers problem the delegate exists to prevent.
                String throwsClause = constructorThrowsClause(code, close);
                return "\n    /** Kept so callers of the pre-migration constructor still compile. */\n"
                        + "    public " + className + "(com.codename1.ui.util.Resources resourceObjectInstance)"
                        + throwsClause + " {\n"
                        + "        this();\n    }\n";
            }
            at = constructorAt(code, className, at + className.length());
        }
        return "";
    }

    /**
     * Finds a marker that stands alone on its line.
     *
     * <p>A plain indexOf matched the same text inside a string literal or a comment in the user
     * region, and the save then kept only what preceded it and dropped the rest of the developer's
     * code. A structural marker occupies its own line, so anything with other code before it on
     * that line is content rather than a marker.
     *
     * @param source the source to search
     * @param marker the marker text
     * @param from where to start
     * @return the index of the marker, or -1
     */
    private static int markerLine(String source, String marker, int from) {
        int at = from;
        while (true) {
            at = source.indexOf(marker, at);
            if (at < 0) return -1;
            // cn1-rule: LineStartEveryTime - a line is looked up once for every marker, and a file has a few
            int lineStart = source.lastIndexOf('\n', at) + 1;
            int lineEnd = source.indexOf('\n', at);
            if (lineEnd < 0) lineEnd = source.length();
            // Both sides: checking only what precedes the marker accepted
            // "// </gui-builder-user-code> mentioned for documentation" as structural, and the
            // save then dropped everything between that comment and the real marker.
            if (source.substring(lineStart, at).trim().length() == 0
                    && source.substring(at + marker.length(), lineEnd).trim().length() == 0) {
                return at;
            }
            at += marker.length();
        }
    }

    static final String LEGACY_GENERATED_START = "//-- DON'T EDIT BELOW THIS LINE!!!";
    static final String LEGACY_GENERATED_END = "//-- DON'T EDIT ABOVE THIS LINE!!!";

    /**
     * Rewrites a companion source scaffolded by an older {@code cn1:create-gui-form} into this
     * editor's format. Those files carry {@code //-- DON'T EDIT} markers and an empty
     * {@code initGuiBuilderComponents}, which this editor does not write to, so without this a form
     * designed in a project created by the old scaffolder saved its .gui and produced an empty
     * screen at runtime. Anything the developer added to the class is carried into the user-code
     * region; the old constructors and the old generated block are dropped because the new
     * generated region replaces both.
     *
     * @return the migrated source, or null when this is not a legacy scaffolded file
     */
    String migrateLegacySource(String existing, String generated) {
        // Self-contained, like mergeGeneratedSource(): this is reachable on its own, and a refusal
        // left over from the previous file must not decide this one.
        companionRefusal = null;
        // markerLine, not indexOf: the same rule the new-format merger uses. Either marker quoted
        // in a string or mentioned in a comment above the scaffold was picked instead of the real
        // one, and legacyUserMembers() then cut from that offset to the real end marker -- taking
        // the developer's members with it.
        int legacyStart = markerLine(existing, LEGACY_GENERATED_START, 0);
        int legacyEnd = markerLine(existing, LEGACY_GENERATED_END, legacyStart < 0 ? 0 : legacyStart);
        if (legacyStart < 0 || legacyEnd < legacyStart) return null;
        // Migration rebuilds the header from the .gui, so a companion customised to extend a
        // project base class would have lost it on the first save, along with whatever that base
        // class did at runtime and any inherited API the carried methods call. A base class this
        // generator cannot reproduce -- it emits super(title, layout), which a base class does not
        // inherit -- is refused instead: returning null leaves the file exactly as it is, which is
        // recoverable, where silently rewriting the declaration is not.
        String header = legacyClassHeader(existing);
        // Type parameters come before extends, so the superclass check passes while the generated
        // class is not generic -- carried members that mention T then do not compile.
        // The declaration is rebuilt as a concrete public class, so a carried abstract method
        // would have nothing to sit in. Refused with the type-parameter and superclass cases.
        if (isAbstractLegacyClass(existing)) {
            companionRefusal = "Cannot migrate " + className(existing)
                    + ": it is abstract, and this generator produces a concrete class"
                    + " - the file was left untouched";
            setStatus(companionRefusal);
            return null;
        }
        if (header.startsWith("<")) {
            companionRefusal = "Cannot migrate " + className(existing)
                    + ": it declares type parameters, which this generator does not produce"
                    + " - the file was left untouched";
            setStatus(companionRefusal);
            return null;
        }
        String base = headerClause(header, "extends");
        String expected = expectedSuperClass();
        // Qualified names are compared whole: "extends com.acme.Form" has the simple name the
        // generator wants and is a different class, and the rebuilt declaration would resolve Form
        // out of com.codename1.ui.* instead -- the base class and everything the carried members
        // inherit from it gone without a word.
        boolean qualified = base.indexOf('.') >= 0;
        String comparable = qualified ? base.trim() : simpleTypeName(base);
        boolean isCodenameOneType = qualified
                ? ("com.codename1.ui." + expected).equals(comparable)
                : expected.equals(comparable) && resolvesToCodenameOne(existing, comparable);
        if (base.length() > 0 && !isCodenameOneType) {
            // Recorded, not just announced. mergeGeneratedSource() reads null as "keep the existing
            // companion", which is right for a hand-written file and wrong here: the save went on
            // to write the .gui, mark the document clean and report success while the Java the
            // application actually runs never changed, so the edits looked saved and were not.
            companionRefusal = "Cannot migrate " + className(existing) + ": it extends " + base
                    + " rather than " + expected + " - the file was left untouched";
            setStatus(companionRefusal);
            return null;
        }
        String carried = legacyUserMembers(existing, legacyStart, legacyEnd);
        // removeConstructors() refuses here rather than deleting a customised constructor, and the
        // refusal has to stop the migration the same way an unknown base class does.
        if (companionRefusal != null) return null;
        // Legacy generated companions named their fields gui_<name>; the new generator uses
        // <name>. Developer methods carried out of the old file legally referenced the old names,
        // so rewriting them here is what keeps the migrated companion compiling.
        carried = renameLegacyFieldReferences(carried);
        // The old scaffold exposed a public <Form>(Resources) constructor and application code
        // outside this file may still call it. The new source has no such overload, so a
        // delegating one is carried into the user region, where later saves preserve it.
        carried = carried + legacyResourcesConstructor(existing);
        if (companionRefusal != null) return null;
        // Bounding the carried region at the form's brace stopped a helper class being pulled
        // inside it, and then dropped it entirely -- silently deleting a top level declaration and
        // its callers' only definition. It is put back after the regenerated class, where it was.
        String trailing = legacyTrailingDeclarations(existing);
        String marker = "// <gui-builder-user-code>";
        // The interfaces come across even when the body does not: dropping "implements Observer"
        // silently changed what the class is to every caller and left the carried methods
        // implementing nothing.
        String withHeader = carryClassAnnotations(existing,
                carryImplements(generated, headerClause(header, "implements")));
        if (carried.length() == 0) return carriedImports(existing, withHeader) + trailing;
        String merged = carriedImports(existing, dropStubsAlreadyWritten(withHeader, carried));
        int insert = merged.indexOf(marker);
        if (insert < 0) return merged + trailing;
        insert += marker.length();
        return merged.substring(0, insert) + "\n" + carried + "\n" + merged.substring(insert) + trailing;
    }

    /**
     * True when the legacy class carries the abstract modifier.
     *
     * @param existing the legacy companion source
     * @return true when the declaration is abstract
     */
    private boolean isAbstractLegacyClass(String existing) {
        String[] modifiers = modifiersBeforeClass(existing).split("\\s+");
        for (int i = 0; i < modifiers.length; i++) {
            if ("abstract".equals(modifiers[i])) return true;
        }
        return false;
    }

    /**
     * The modifiers between the previous member and the class keyword.
     *
     * <p>Annotations are blanked first, so a legal {@code public abstract @Registered class Foo}
     * does not hide the modifiers behind it -- a backward scan stops dead at the {@code @}.
     *
     * @param existing the legacy companion source
     * @return the modifier text, which may be empty
     */
    private String modifiersBeforeClass(String existing) {
        String code = stripComments(existing);
        int declaration = classDeclaration(existing);
        if (declaration <= 0) return "";
        char[] masked = blankAnnotations(code, declaration);
        int at = declaration;
        while (at > 0) {
            char c = masked[at - 1];
            if (!Character.isWhitespace(c) && !isIdentifierChar(c)) break;
            at--;
        }
        return new String(masked, at, declaration - at).trim();
    }

    /**
     * A copy of the source with every annotation before {@code limit} replaced by spaces.
     *
     * @param code the comment masked source
     * @param limit the offset to stop at
     * @return the masked characters, the same length as the source
     */
    private static char[] blankAnnotations(String code, int limit) {
        char[] masked = code.toCharArray();
        int at = code.indexOf('@');
        while (at >= 0 && at < limit) {
            int end = annotationEnd(code, at);
            if (end < 0 || end > limit) break;
            for (int i = at; i < end; i++) masked[i] = ' ';
            at = code.indexOf('@', end);
        }
        return masked;
    }

    /** The superclass this generator emits for the open document's root type. */
    private String expectedSuperClass() {
        String rootType = value(document.root(), "type", "Form");
        return "Container".equals(rootType) ? "Container" : "Dialog".equals(rootType) ? "Dialog" : "Form";
    }

    /**
     * Whether an unqualified superclass name resolves to the Codename One class of that name.
     *
     * <p>An explicit import decides it. Failing that a {@code com.codename1.ui.*} import does,
     * unless another wildcard could supply the name too -- that is genuinely ambiguous from one
     * file and is treated as custom. No import at all means a class in the same package, which is
     * also not ours. Comparing the simple name alone accepted {@code import com.acme.Form}, and
     * the regenerated constructor then called {@code super(title, layout)} on a base class that
     * had only supported the implicit {@code super()}.
     *
     * @param existing the legacy companion source
     * @param simpleName the superclass name as written
     * @return true when the name resolves to com.codename1.ui
     */
    private boolean resolvesToCodenameOne(String existing, String simpleName) {
        return resolvesTo(existing, simpleName, "com.codename1.ui." + simpleName);
    }

    /**
     * Whether an unqualified name resolves to a particular type from this file.
     *
     * @param existing the source the name appears in
     * @param simpleName the name as written
     * @param qualified the fully qualified type it must mean
     * @return true when the name resolves to that type
     */
    private boolean resolvesTo(String existing, String simpleName, String qualified) {
        String expectedPackage = qualified.substring(0, qualified.lastIndexOf('.') + 1);
        String header = stripComments(existing).substring(0, Math.max(0, classDeclaration(existing)));
        boolean codenameOneWildcard = false;
        boolean otherWildcard = false;
        for (String line : header.split("\n")) {
            String statement = line.trim();
            if (!statement.startsWith("import ")) continue;
            int semicolon = statement.indexOf(';');
            if (semicolon < 0) continue;
            String imported = statement.substring("import ".length(), semicolon).trim();
            if (imported.startsWith("static ")) continue;
            if (imported.endsWith("." + simpleName)) {
                return qualified.equals(imported);
            }
            if (imported.endsWith(".*")) {
                if ((expectedPackage + "*").equals(imported)) codenameOneWildcard = true;
                else otherWildcard = true;
            }
        }
        // A type in the same package beats an on-demand import, so a com.acme.Form next to this
        // file wins over com.codename1.ui.* -- and the project has that file to look at.
        if (codenameOneWildcard && !otherWildcard && !samePackageDeclares(existing, simpleName)) return true;
        return false;
    }

    /**
     * Whether the companion's own package holds a source file of that name.
     *
     * @param existing the legacy companion source
     * @param simpleName the type being resolved
     * @return true when a same-package class would shadow an on-demand import
     */
    private boolean samePackageDeclares(String existing, String simpleName) {
        if (binding == null || binding.sourceDir() == null) return false;
        String code = stripComments(existing);
        int at = code.indexOf("package ");
        int semicolon = at < 0 ? -1 : code.indexOf(';', at);
        if (at < 0 || semicolon < 0) return false;
        String packageName = code.substring(at + "package ".length(), semicolon).trim();
        String directory = packageName.length() == 0 ? "" : "/" + packageName.replace('.', '/');
        return ProjectIO.exists(binding.sourceDir() + directory + "/" + simpleName + ".java");
    }

    /**
     * The declaration between a legacy class's name and its body brace, such as
     * {@code extends BaseForm implements Observer}.
     *
     * @param existing the legacy companion source
     * @return the header text, or an empty string when there is none
     */
    private String legacyClassHeader(String existing) {
        String code = stripComments(existing);
        int at = classDeclaration(existing);
        if (at < 0 || at == 0 && !existing.startsWith("class ")) return "";
        int start = skipSpaces(code, at + "class".length());
        while (start < code.length() && isIdentifierChar(code.charAt(start))) start++;
        int brace = code.indexOf('{', start);
        return brace < 0 ? "" : code.substring(start, brace).trim();
    }

    /**
     * The types listed after {@code extends} or {@code implements} in a class header.
     *
     * @param header the text between the class name and the body brace
     * @param keyword {@code extends} or {@code implements}
     * @return the types, still comma separated, or an empty string
     */
    private static String headerClause(String header, String keyword) {
        int at = header.indexOf(keyword);
        // A whole word: "implementsFoo" is a type name, and "extends" cannot follow one either.
        while (at >= 0
                && (at > 0 && isIdentifierChar(header.charAt(at - 1))
                        || at + keyword.length() < header.length()
                                && isIdentifierChar(header.charAt(at + keyword.length())))) {
            at = header.indexOf(keyword, at + keyword.length());
        }
        if (at < 0) return "";
        String rest = header.substring(at + keyword.length());
        int next = "extends".equals(keyword) ? rest.indexOf("implements") : -1;
        return (next < 0 ? rest : rest.substring(0, next)).trim();
    }

    /**
     * The name a type is referred to by, without its package or type arguments.
     *
     * @param type the declared type
     * @return the simple name
     */
    private static String simpleTypeName(String type) {
        String out = type.trim();
        int generic = out.indexOf('<');
        if (generic >= 0) out = out.substring(0, generic).trim();
        int dot = out.lastIndexOf('.');
        return dot < 0 ? out : out.substring(dot + 1);
    }

    /**
     * Carries a legacy class's own annotations onto the regenerated declaration.
     *
     * <p>The header is rebuilt from the .gui, so a registration or injection annotation on the old
     * class disappeared on the first save -- the members all survived while the thing that made the
     * class visible to a framework did not, which is the kind of change nobody looks for in a diff
     * of generated code.
     *
     * @param existing the legacy companion source
     * @param generated the source whose declaration is being built
     * @return the source with those annotations declared
     */
    private String carryClassAnnotations(String existing, String generated) {
        String code = stripComments(existing);
        int declaration = classDeclaration(existing);
        if (declaration < 0) return generated;
        // Annotation spans are blanked before the boundary is looked for. An argument list can
        // contain braces of its own -- @SuppressWarnings({"a", "b"}) -- and reading those as the
        // end of a member stopped the walk at the first annotation carrying an array.
        char[] masked = blankAnnotations(code, declaration);
        List<int[]> spans = new ArrayList<>();
        int at = code.indexOf('@');
        while (at >= 0 && at < declaration) {
            int end = annotationEnd(code, at);
            if (end < 0 || end > declaration) break;
            spans.add(new int[]{at, end});
            at = code.indexOf('@', end);
        }
        if (spans.isEmpty()) return generated;
        // Back over the modifiers to whatever ends the previous member. Only the annotations after
        // that point belong to this class.
        int boundary = declaration;
        while (boundary > 0) {
            char c = masked[boundary - 1];
            if (!Character.isWhitespace(c) && !isIdentifierChar(c)) break;
            boundary--;
        }
        StringBuilder carried = new StringBuilder();
        for (int i = 0; i < spans.size(); i++) {
            int[] span = spans.get(i);
            if (span[0] < boundary) continue;
            String annotation = existing.substring(span[0], span[1]).trim();
            if (generated.indexOf(annotation) < 0) carried.append(annotation).append('\n');
        }
        if (carried.length() == 0) return generated;
        int classAt = generated.indexOf("\npublic class ");
        return classAt < 0 ? generated
                : generated.substring(0, classAt + 1) + carried + generated.substring(classAt + 1);
    }

    /**
     * The index just past an annotation, including any argument list.
     *
     * @param code the comment masked source
     * @param at the index of the {@code @}
     * @return the index after it, or -1
     */
    private static int annotationEnd(String code, int at) {
        int end = at + 1;
        while (end < code.length() && (isIdentifierChar(code.charAt(end)) || code.charAt(end) == '.')) end++;
        if (end == at + 1) return -1;
        int open = skipSpaces(code, end);
        if (open < code.length() && code.charAt(open) == '(') {
            int close = matchingParenthesis(code, open);
            return close < 0 ? -1 : close + 1;
        }
        return end;
    }

    /**
     * Puts a legacy class's interfaces back on the regenerated declaration.
     *
     * @param generated the freshly generated source
     * @param interfaces the comma separated list, or an empty string
     * @return the source with the interfaces declared
     */
    private static String carryImplements(String generated, String interfaces) {
        if (interfaces.length() == 0) return generated;
        int at = generated.indexOf("\npublic class ");
        if (at < 0) return generated;
        int brace = generated.indexOf('{', at);
        if (brace < 0) return generated;
        return generated.substring(0, brace) + "implements " + interfaces + " " + generated.substring(brace);
    }

    /**
     * Whatever the legacy file declares after the form: a package-private helper class, usually.
     *
     * @param existing the legacy companion source
     * @return the declarations, ready to append, or an empty string
     */
    private String legacyTrailingDeclarations(String existing) {
        String masked = stripComments(existing);
        int declaration = classDeclaration(existing);
        StringBuilder out = new StringBuilder();
        // Before the form as well as after it. Now that the form is located by name rather than by
        // being first, a helper can legally precede it, and dropping that one would be the same
        // bug on the other side. Order among top level declarations does not matter, so both go
        // after the regenerated class.
        int leading = legacyDeclarationStart(existing, masked, declaration);
        int afterHeader = endOfLegacyHeader(masked, leading);
        if (leading > afterHeader) {
            String before = existing.substring(afterHeader, leading).trim();
            if (before.length() > 0) out.append('\n').append(before).append('\n');
        }
        int bodyStart = masked.indexOf('{', declaration);
        int bodyEnd = matchingBrace(masked, bodyStart);
        if (bodyEnd >= 0 && bodyEnd + 1 < existing.length()) {
            String after = existing.substring(bodyEnd + 1).trim();
            if (after.length() > 0) out.append('\n').append(after).append('\n');
        }
        return out.toString();
    }

    /**
     * Where the form's own declaration begins, annotations and modifiers included.
     *
     * @param existing the legacy companion source
     * @param masked the comment masked copy
     * @param declaration the index of the class keyword
     * @return the offset the declaration starts at
     */
    private int legacyDeclarationStart(String existing, String masked, int declaration) {
        if (declaration <= 0) return 0;
        char[] blanked = blankAnnotations(masked, declaration);
        int at = declaration;
        while (at > 0) {
            char c = blanked[at - 1];
            if (!Character.isWhitespace(c) && !isIdentifierChar(c)) break;
            at--;
        }
        // Back over the annotation run in front of the modifiers, which belongs to the form too.
        while (at > 0) {
            int previous = masked.lastIndexOf('@', at - 1);
            if (previous < 0) break;
            int end = annotationEnd(masked, previous);
            if (end < 0 || end > at || masked.substring(end, at).trim().length() != 0) break;
            at = previous;
        }
        return at;
    }

    /**
     * The offset just past the package statement and imports.
     *
     * @param masked the comment masked source
     * @param limit where to stop looking
     * @return the offset after the last header statement
     */
    private static int endOfLegacyHeader(String masked, int limit) {
        int at = 0;
        int semicolon = masked.indexOf(';');
        while (semicolon >= 0 && semicolon < limit) {
            String statement = masked.substring(at, semicolon).trim();
            if (!statement.startsWith("package ") && !statement.startsWith("import ")) break;
            at = semicolon + 1;
            semicolon = masked.indexOf(';', at);
        }
        return at;
    }

    /**
     * Adds the legacy file's own imports to the generated header. Migration carries the class body
     * across but the header is regenerated, so a user method that depended on a custom import
     * compiled before the migration and not after it -- an existing project would stop building on
     * the first save in this editor.
     *
     * @param existing the legacy companion source
     * @param generated the freshly generated source to add the imports to
     * @return the generated source with any imports it was missing
     */
    private String carriedImports(String existing, String generated) {
        int classAt = classDeclaration(existing);
        // The comment masked header, and the statement is cut at its semicolon: an
        // "import com.example.Widget; // used by callbacks" did not end with a semicolon, so the
        // import was dropped while the members that needed it were carried across.
        String header = stripComments(classAt < 0 ? existing : existing.substring(0, classAt));
        StringBuilder missing = new StringBuilder();
        for (String line : header.split("\n")) {
            String statement = line.trim();
            if (!statement.startsWith("import ")) continue;
            int semicolon = statement.indexOf(';');
            if (semicolon < 0) continue;
            statement = statement.substring(0, semicolon + 1);
            if (generated.indexOf(statement) >= 0) continue;
            missing.append(statement).append('\n');
        }
        if (missing.length() == 0) return generated;
        int anchor = generated.lastIndexOf("\nimport ");
        if (anchor < 0) return generated;
        int endOfImports = generated.indexOf('\n', anchor + 1);
        if (endOfImports < 0) return generated;
        return generated.substring(0, endOfImports + 1) + missing + generated.substring(endOfImports + 1);
    }

    /**
     * Removes the empty handler stubs for events the migrated code already implements. The old
     * scaffold kept the developer's handlers outside its generated block, so carrying them over
     * without this produced a class declaring the same method twice.
     */
    private String dropStubsAlreadyWritten(String generated, String carried) {
        String out = generated;
        for (String handler : generatedHandlers()) {
            // declaresActionHandler(), not a substring search: the carried code may format the
            // declaration as "void onClick (ActionEvent event)" or merely mention the name in a
            // comment, and both were being read wrongly here while ensureHandler() got it right.
            if (!declaresActionHandler(carried, handler)) continue;
            out = out.replace(handlerStub(handler), "");
        }
        return out;
    }

    private String legacyUserMembers(String existing, int legacyStart, int legacyEnd) {
        // The brace matching the form's own declaration, not the last one in the file: a helper
        // class declared after the form owns that one, and carrying to it dragged the form's
        // closing brace and most of the helper into the regenerated class.
        String masked = stripComments(existing);
        int bodyStart = masked.indexOf('{', classDeclaration(existing));
        int bodyEnd = matchingBrace(masked, bodyStart);
        if (bodyEnd < 0) bodyEnd = existing.lastIndexOf('}');
        if (bodyStart < 0 || bodyEnd <= bodyStart) return "";
        String body = existing.substring(bodyStart + 1, bodyEnd);
        int offset = bodyStart + 1;
        if (legacyStart > offset && legacyEnd > legacyStart) {
            int endOfLine = existing.indexOf('\n', legacyEnd);
            int cut = (endOfLine < 0 ? existing.length() : endOfLine + 1) - offset;
            body = body.substring(0, legacyStart - offset) + body.substring(Math.min(cut, body.length()));
        }
        return removeConstructors(body, className(existing), existing).trim();
    }

    /** The class name the open document's companion carries. */
    private String expectedCompanionClassName() {
        if (document == null || document.path() == null) return "";
        String form = relativeFormName(document.path());
        int dot = form.lastIndexOf('.');
        return dot < 0 ? form : form.substring(dot + 1);
    }

    /**
     * The {@code class} keyword of the declaration with the given name.
     *
     * @param code the comment masked source
     * @param name the class name to find
     * @return the index of the keyword, or -1
     */
    private static int declarationNamed(String code, String name) {
        int at = code.indexOf("class");
        while (at >= 0) {
            char before = at == 0 ? ' ' : code.charAt(at - 1);
            int after = at + "class".length();
            if (!isIdentifierChar(before) && before != '.'
                    && after < code.length() && Character.isWhitespace(code.charAt(after))) {
                int start = skipSpaces(code, after);
                int end = start;
                while (end < code.length() && isIdentifierChar(code.charAt(end))) end++;
                if (name.equals(code.substring(start, end))) return at;
            }
            at = code.indexOf("class", after);
        }
        return -1;
    }

    /**
     * Index of the companion's own {@code class} keyword.
     *
     * <p>Comments are masked first: a licence header or Javadoc routinely contains prose such as
     * "this class is", and taking that as the declaration made migration derive the wrong class
     * name and leave the old constructors beside the regenerated ones. The declaration is then
     * chosen by name, so a helper class declared before the form does not win.
     *
     * @param source the companion source
     * @return the index of the declaration, or 0 when none was found
     */
    private int classDeclaration(String source) {
        String code = stripComments(source);
        // The companion's own class. A legal package-private helper declared before the form used
        // to win, and its body was then treated as the form's user region while the real form was
        // appended after a freshly generated class of the same name.
        String wanted = expectedCompanionClassName();
        int match = wanted.length() == 0 ? -1 : declarationNamed(code, wanted);
        if (match >= 0) return match;
        int at = code.indexOf("class");
        while (at >= 0) {
            char before = at == 0 ? ' ' : code.charAt(at - 1);
            int after = at + "class".length();
            // A keyword, not the tail of an identifier and not a class literal: @Register(Login
            // Form.class ) put a "class " in front of the real declaration, and the empty name
            // that came back left the legacy constructors in place beside the generated one.
            if (!isIdentifierChar(before) && before != '.'
                    && after < code.length() && Character.isWhitespace(code.charAt(after))) {
                return at;
            }
            at = code.indexOf("class", after);
        }
        return 0;
    }

    /**
     * Blanks comment bodies while preserving every offset, so an index found in the result points
     * at the same character in the original.
     *
     * <p>String, text block and character literals are blanked too, and crucially are recognised
     * before their contents are read as syntax. A comment delimiter is ordinary text inside a
     * literal: {@code String glob = "/*";} used to open a block comment that ran to the next
     * {@code *}{@code /} or to the end of the file, masking the declarations after it -- so
     * declaresActionHandler() reported an existing handler missing and Save appended a second
     * method with the same signature, leaving a companion that will not compile. Blanking the
     * bodies as well is what the callers want in any case: every one of them is looking for a
     * declaration, and a method name quoted in a string is not one.
     *
     * @param source the source to mask
     * @return the source with comment and literal content replaced by spaces
     */
    static String stripComments(String source) {
        char[] out = source.toCharArray();
        int i = 0;
        while (i < out.length) {
            char c = out[i];
            if (c == '/' && i + 1 < out.length && out[i + 1] == '/') {
                while (i < out.length && out[i] != '\n') {
                    out[i] = ' ';
                    i++;
                }
            } else if (c == '/' && i + 1 < out.length && out[i + 1] == '*') {
                out[i] = ' ';
                out[i + 1] = ' ';
                i += 2;
                while (i < out.length) {
                    boolean end = out[i] == '*' && i + 1 < out.length && out[i + 1] == '/';
                    if (out[i] != '\n') out[i] = ' ';
                    if (end) {
                        out[i + 1] = ' ';
                        i += 2;
                        break;
                    }
                    i++;
                }
            } else if (c == '"' && i + 2 < out.length && out[i + 1] == '"' && out[i + 2] == '"') {
                // A text block spans lines, so it cannot end at the newline an ordinary string does.
                i += 3;
                while (i < out.length) {
                    if (out[i] == '\\' && i + 1 < out.length) {
                        out[i] = ' ';
                        if (out[i + 1] != '\n') out[i + 1] = ' ';
                        i += 2;
                        continue;
                    }
                    if (out[i] == '"' && i + 2 < out.length && out[i + 1] == '"' && out[i + 2] == '"') {
                        i += 3;
                        break;
                    }
                    if (out[i] != '\n') out[i] = ' ';
                    i++;
                }
            } else if (c == '"' || c == '\'') {
                // Stops at the newline as well as the closing quote: an unterminated literal is not
                // legal Java, and running past it would mask the rest of the file over a typo.
                char quote = c;
                i++;
                while (i < out.length && out[i] != quote && out[i] != '\n') {
                    if (out[i] == '\\' && i + 1 < out.length && out[i + 1] != '\n') {
                        out[i] = ' ';
                        out[i + 1] = ' ';
                        i += 2;
                        continue;
                    }
                    out[i] = ' ';
                    i++;
                }
                if (i < out.length && out[i] == quote) i++;
            } else {
                i++;
            }
        }
        return new String(out);
    }

    private String className(String source) {
        int index = classDeclaration(source);
        if (index == 0 && !source.startsWith("class ")) return "";
        // Whitespace, not one space: "class\n    LoginForm" is legal and a formatter can produce it.
        int start = skipSpaces(source, index + "class".length());
        int end = start;
        while (end < source.length() && isIdentifierChar(source.charAt(end))) end++;
        return source.substring(start, end);
    }

    private static boolean isIdentifierChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '$';
    }

    /**
     * Finds a constructor declaration, allowing space before the parenthesis and ignoring comments.
     *
     * @param source the text to search
     * @param className the class whose constructor is wanted
     * @param from where to start
     * @return the index of the name, or -1 when there is no further match
     */
    private int constructorAt(String source, String className, int from) {
        String code = stripComments(source);
        int at = from;
        while (true) {
            at = code.indexOf(className, at);
            if (at < 0) return -1;
            int after = at + className.length();
            int open = skipSpaces(code, after);
            char before = at == 0 ? ' ' : code.charAt(at - 1);
            // Whole word, and nothing but modifiers in front of it: "void LoginForm(Resources r)"
            // is a legal method, and taking it for a constructor let removeConstructors() delete
            // it -- its callers stopped compiling for a migration they had nothing to do with.
            if (!isIdentifierChar(before) && before != '.'
                    && (after >= code.length() || !isIdentifierChar(code.charAt(after)))
                    && open < code.length() && code.charAt(open) == '('
                    && !hasReturnType(code, at)) {
                return at;
            }
            at = after;
        }
    }

    /** The modifiers that may legally precede a constructor name. */
    private static final String CONSTRUCTOR_MODIFIERS = "|public|protected|private|final|strictfp|";

    /**
     * The angle bracket that opens the one at {@code closeAt}, counting nesting.
     *
     * @param code the comment masked source
     * @param closeAt the index of the closing bracket
     * @return the index of the opening bracket, or -1
     */
    private static int openingAngle(String code, int closeAt) {
        int depth = 0;
        // cn1-rule: BracketsByHand - stripComments took comments and texts out of the code before
        for (int i = closeAt; i >= 0; i--) {
            char c = code.charAt(i);
            if (c == '>') depth++;
            else if (c == '<') {
                depth--;
                if (depth == 0) return i;
            } else if (c == ';' || c == '{' || c == '}') {
                return -1;
            }
        }
        return -1;
    }

    /**
     * True when a type precedes the name, which makes it a method rather than a constructor.
     *
     * @param code the comment masked source
     * @param nameAt the index of the matched name
     * @return true when the declaration has a return type
     */
    private static boolean hasReturnType(String rawCode, int nameAt) {
        // Annotations are blanked first: "@Inject LoginForm(Resources r)" has no access modifier,
        // so Inject was read as the return type and neither constructor path recognised the
        // declaration -- it was carried into the generated class still calling the initializer
        // that is gone.
        String code = new String(blankAnnotations(rawCode, nameAt));
        int end = nameAt;
        while (end > 0 && Character.isWhitespace(code.charAt(end - 1))) end--;
        if (end == 0) return false;
        // Generics and arrays end a return type without being identifier characters -- except that
        // "<T>" in front of the name is a constructor's own type parameter, which is legal and was
        // read as a return type, so neither constructor path recognised the declaration.
        char last = code.charAt(end - 1);
        if (last == ']') return true;
        if (last == '>') {
            int open = openingAngle(code, end - 1);
            if (open < 0) return true;
            int before = open;
            while (before > 0 && Character.isWhitespace(code.charAt(before - 1))) before--;
            // List<String> has a name in front of the angle; a bare <T> does not.
            return before > 0 && isIdentifierChar(code.charAt(before - 1));
        }
        int start = end;
        while (start > 0 && isIdentifierChar(code.charAt(start - 1))) start--;
        if (start == end) return false;
        String token = code.substring(start, end);
        return CONSTRUCTOR_MODIFIERS.indexOf("|" + token + "|") < 0;
    }

    /**
     * Drops every constructor of the scaffolded class. The generated region declares its own, and
     * the scaffolded ones call an {@code initGuiBuilderComponents} that no longer exists.
     */
    private String removeConstructors(String body, String className, String source) {
        if (className.length() == 0) return body;
        String out = body;
        int from = 0;
        while (true) {
            // Every index is found in the masked copy and applied to the original. stripComments()
            // preserves offsets, so the two line up -- and a "// }" in a legacy constructor no
            // longer reads as the end of it, which used to cut the constructor in half and leave
            // its remaining statements loose in the class body.
            String code = stripComments(out);
            // Whitespace before the parenthesis is legal and formatters produce it, so an exact
            // "name(" search left a reformatted "MyForm (Resources res)" in place beside the
            // regenerated constructors, still calling the initGuiBuilderComponents that is gone.
            int index = constructorAt(code, className, from);
            if (index < 0) return out;
            char before = index == 0 ? ' ' : code.charAt(index - 1);
            int open = code.indexOf("(", index);
            int parametersEnd = matchingParenthesis(code, open);
            int close = matchingBrace(code, code.indexOf(")", index));
            boolean instantiation = index >= 4 && "new ".equals(code.substring(index - 4, index));
            if (isIdentifierChar(before) || before == '.' || instantiation || close < 0 || parametersEnd < 0) {
                from = index + className.length();
                continue;
            }
            // Only the scaffold's own constructors go. Removing every one of them deleted overloads
            // the developer wrote -- LoginForm(String title) { this(); setTitle(title); } -- on the
            // first save, silently, and broke their callers. What has to go is what the generated
            // class will declare or has replaced: the no-arg constructor, the (Resources) one that
            // legacyResourcesConstructor() re-adds as a delegate, and anything still calling the
            // initGuiBuilderComponents that no longer exists.
            String parameters = code.substring(open + 1, parametersEnd);
            // Exactly one Resources parameter -- the scaffold's own overload, and the one
            // legacyResourcesConstructor() re-adds. Any parameter list merely containing the word
            // took LoginForm(Resources resources, String title) with it and put back a delegate
            // with a different signature, so the developer's constructor and its body were gone.
            boolean scaffolded = parameters.trim().length() == 0
                    || isSingleParameterOfType(parameters, "Resources",
                            "com.codename1.ui.util.Resources", source);
            // The signature alone is not enough. A developer who added setup to the scaffolded
            // constructor -- this(resources); setTitle(loadTitle()); -- loses it, because the
            // generated replacement and the delegate know nothing about those statements.
            // An annotation on the declaration line goes with the constructor, and the generated
            // replacement -- or the delegate -- carries nothing, so a DI framework stops seeing it
            // while the class still compiles. Nothing generated can hold it, so this refuses.
            if (scaffolded && constructorIsAnnotated(code, index)) {
                companionRefusal = "Cannot migrate " + className + ": its "
                        + (parameters.trim().length() == 0 ? "no-argument" : parameters.trim())
                        + " constructor is annotated, and the generated replacement cannot carry"
                        + " that - the file was left untouched";
                setStatus(companionRefusal);
                return body;
            }
            if (scaffolded && hasCustomConstructorBody(code.substring(parametersEnd, close),
                    soleParameterName(parameters))) {
                companionRefusal = "Cannot migrate " + className + ": its "
                        + (parameters.trim().length() == 0 ? "no-argument" : parameters.trim())
                        + " constructor does more than the scaffold did, and nothing generated"
                        + " replaces that - the file was left untouched";
                setStatus(companionRefusal);
                return body;
            }
            // A signature the generated class does not provide, whose body calls the initializer
            // that no longer exists, cannot be deleted and cannot be kept: nothing replaces it, and
            // the call it makes is gone. Recorded so migration refuses, which leaves the file
            // intact -- deleting it took the developer's own logic with the signature.
            if (!scaffolded && code.substring(parametersEnd, close).indexOf("initGuiBuilderComponents") >= 0) {
                companionRefusal = "Cannot migrate " + className + ": its "
                        + parameters.trim() + " constructor calls initGuiBuilderComponents, which this"
                        + " generator does not produce - the file was left untouched";
                setStatus(companionRefusal);
                return body;
            }
            if (!scaffolded) {
                from = close + 1;
                continue;
            }
            int lineStart = code.lastIndexOf("\n", index);
            int cut = lineStart < 0 ? 0 : lineStart;
            out = out.substring(0, cut) + out.substring(close + 1);
            from = cut;
        }
    }

    /**
     * Finds the closing brace of the block that starts after {@code afterIndex}, ignoring braces
     * inside string and character literals so a constructor that builds text is not truncated.
     */
    private int matchingBrace(String source, int afterIndex) {
        if (afterIndex < 0) return -1;
        int depth = 0;
        boolean started = false;
        char quote = 0;
        for (int i = afterIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') { quote = c; continue; }
            if (c == '{') { depth++; started = true; }
            else if (c == '}') {
                depth--;
                if (started && depth == 0) return i;
                if (depth < 0) return -1;
            } else if (c == ';' && !started) {
                return -1;
            }
        }
        return -1;
    }

    private String resolveInitialForm() {
        String requested = binding.initialForm();
        if (requested == null || requested.length() == 0) return null;
        for (String file : guiFiles) {
            if (file.endsWith(requested.replace('.', '/') + ".gui") || file.endsWith(requested + ".gui")) return file;
        }
        return null;
    }

    private String relativeFormName(String path) {
        String base = binding == null || binding.guiDir() == null ? "" : ProjectIO.fsUrl(binding.guiDir());
        String relative = path.startsWith(base) ? path.substring(base.length()) : path;
        if (relative.startsWith("/")) relative = relative.substring(1);
        return relative.endsWith(".gui") ? relative.substring(0, relative.length() - 4).replace('/', '.') : relative;
    }

    private Button iconButton(char icon, String tooltip, Runnable action) {
        Button button = new Button(material(icon, "BuilderCanvasIcon"));
        button.setUIID("BuilderCanvasButton");
        button.setName(tooltip);
        button.setAccessibilityText(tooltip);
        button.getSemantics().setIdentifier("guibuilder.canvasMode." + semanticKey(tooltip)).setLabel(tooltip);
        button.addActionListener(e -> action.run());
        return button;
    }

    private Label sectionTitle(String title) {
        Label label = new Label(title, "BuilderSectionTitle");
        label.getSemantics().setRole(AccessibilityRole.HEADING).setHeadingLevel(2).setLabel(title);
        return label;
    }
    private boolean hasText(String type) {
        return "Label".equals(type) || "SpanLabel".equals(type) || "Button".equals(type)
                || "CheckBox".equals(type) || "RadioButton".equals(type)
                || "TextField".equals(type) || "TextArea".equals(type);
    }
    /**
     * The fallback applies to an attribute that is absent, not to one the user deliberately
     * emptied: clearing a label's text must leave it empty rather than bringing the sample text
     * back. Structural attributes are removed rather than blanked, so they are unaffected.
     */
    private static String value(Element element, String attribute, String fallback) {
        String result = element == null ? null : element.getAttribute(attribute);
        return result == null ? fallback : result;
    }
    /// Settings for the builder's own split panes. Naming the divider UIID hands the divider to
    /// the theme (a hairline in the platform's separator colour); with none, SplitPane draws a
    /// bevel of its own in fixed colours that reads as two black rules on a desktop theme.
    private static SplitPane.Settings splitSettings(String min, String preferred, String max) {
        return new SplitPane.Settings(SplitPane.HORIZONTAL_SPLIT, min, preferred, max)
                .dividerUIID("SplitPaneDivider")
                .buttonUIIDs("SplitPaneDragHandle")
                .dragHandleUIID("SplitPaneDragHandle");
    }

    private FontImage material(char icon, String uiid) { return FontImage.createMaterial(icon, UIManager.getInstance().getComponentStyle(uiid)); }
    private void setStatus(String message) {
        String previous = status == null ? null : status.getText();
        if (status != null) status.setText(message);
        if (previous == null || !previous.equals(message)) recordAction("status", "message", message);
    }

    private static String snapReferenceName(SnapResult snap) {
        return snap == null || snap.reference == null ? null
                : value(snap.reference, "name", value(snap.reference, "type", "component"));
    }

    private void recordAction(String kind, Object... values) {
        if (mcpController == null) return;
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        for (int i = 0; values != null && i + 1 < values.length; i += 2) {
            if (values[i] != null && values[i + 1] != null) details.put(String.valueOf(values[i]), values[i + 1]);
        }
        if (document != null) {
            details.put("form", relativeFormName(document.path()));
            Element selected = document.selected();
            if (selected != null) details.put("selected", value(selected, "name", value(selected, "type", "component")));
        }
        mcpController.record(kind, details);
    }

    Map<String, Object> mcpState(long latestSequence) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("latestSequence", Long.valueOf(latestSequence));
        out.put("canvasMode", canvasMode);
        out.put("darkMode", Boolean.valueOf(darkMode));
        out.put("status", status == null ? null : status.getText());
        // Work the form's modified flag cannot see: text in an open Code, Model or CSS pane is in an
        // editor buffer, and a half-typed inline edit or a drag is not in the document at all. A
        // client deciding whether it may close or switch away has to know about both.
        out.put("editorDirty", Boolean.valueOf(editorBufferIsDirty()));
        out.put("developerBusy", Boolean.valueOf(mcpDeveloperBusy() != null));
        List<Object> forms = new ArrayList<Object>();
        for (String path : guiFiles) forms.add(relativeFormName(path));
        out.put("forms", forms);
        if (canvasHost != null) out.put("canvasBounds", componentBounds(canvasHost));
        out.put("previewUIManager", String.valueOf(System.identityHashCode(previewUIManager)));
        out.put("globalUIManager", String.valueOf(System.identityHashCode(UIManager.getInstance())));
        out.put("projectThemeLoaded", Boolean.valueOf(projectTheme != null));
        out.put("themeApplyCount", Integer.valueOf(themeApplyCount));
        // What each manager resolves for a plain Label, so the stylesheet on disk, the compiled
        // theme and what the canvas resolves can be compared from outside the process.
        out.put("previewLabelFg", String.format("%06x",
                Integer.valueOf(previewUIManager.getComponentStyle("Label").getFgColor())));
        out.put("globalLabelFg", String.format("%06x",
                Integer.valueOf(UIManager.getInstance().getComponentStyle("Label").getFgColor())));
        if (projectTheme != null) {
            out.put("projectThemeLabelFg", String.valueOf(projectTheme.get("Label.fgColor")));
            out.put("projectThemeKeys", Integer.valueOf(projectTheme.size()));
        }
        if (binding != null) out.put("cssFile", binding.cssFile());
        if (document == null) return out;
        normalizeSelection();
        out.put("activeForm", relativeFormName(document.path()));
        out.put("path", document.path());
        out.put("modified", Boolean.valueOf(document.isModified()));
        out.put("canUndo", Boolean.valueOf(document.canUndo()));
        out.put("canRedo", Boolean.valueOf(document.canRedo()));
        Element selected = document.selected();
        out.put("selected", selected == null ? null : value(selected, "name", value(selected, "type", "component")));
        List<Object> selection = new ArrayList<Object>();
        for (Element element : selectedElements) selection.add(value(element, "name", value(element, "type", "component")));
        out.put("selectedComponents", selection);
        int[] selectionPaintBounds = dragGuideOverlay == null ? null : dragGuideOverlay.selectionPaintBounds();
        if (selectionPaintBounds != null) out.put("selectionPaintBounds", rect(selectionPaintBounds[0],
                selectionPaintBounds[1], selectionPaintBounds[2], selectionPaintBounds[3]));
        if (dragGuideOverlay != null) {
            List<Object> selectionBounds = new ArrayList<Object>();
            for (int[] bounds : dragGuideOverlay.selectionPaintBoundsList()) {
                selectionBounds.add(rect(bounds[0], bounds[1], bounds[2], bounds[3]));
            }
            out.put("selectionPaintBoundsList", selectionBounds);
        }
        List<Object> components = new ArrayList<Object>();
        for (Element element : document.components()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            String name = value(element, "name", value(element, "type", "component"));
            item.put("name", name);
            item.put("type", value(element, "type", "Component"));
            Element parent = document.parentOf(element);
            item.put("parent", parent == null ? null : value(parent, "name", value(parent, "type", "component")));
            if (GuiDocument.acceptsChildren(element)) item.put("layout", value(element, "layout", "BoxLayout"));
            Map<String, Object> attributes = new LinkedHashMap<String, Object>();
            Hashtable raw = element.getAttributes();
            if (raw != null) {
                Enumeration keys = raw.keys();
                while (keys.hasMoreElements()) {
                    Object key = keys.nextElement();
                    attributes.put(String.valueOf(key), raw.get(key));
                }
            }
            item.put("attributes", attributes);
            Component preview = componentForElement(canvasHost, element);
            if (preview != null) {
                // The resolved style, not the stylesheet's text. This is what the canvas is actually
                // drawing with, so it is the only way to tell from outside whether a CSS edit
                // reached the preview or stopped somewhere on the way.
                Map<String, Object> style = new LinkedHashMap<String, Object>();
                style.put("uiid", preview.getUIID());
                style.put("fgColor", String.format("%06x", Integer.valueOf(preview.getUnselectedStyle().getFgColor())));
                style.put("bgColor", String.format("%06x", Integer.valueOf(preview.getUnselectedStyle().getBgColor())));
                style.put("bgTransparency", Integer.valueOf(preview.getUnselectedStyle().getBgTransparency() & 0xff));
                style.put("uiManager", String.valueOf(System.identityHashCode(preview.getUIManager())));
                item.put("style", style);
                item.put("bounds", componentBounds(preview));
                item.put("visible", Boolean.valueOf(preview.isVisible() && preview.getWidth() > 0 && preview.getHeight() > 0));
                item.put("accessibilityIdentifier", preview.getSemantics().getIdentifier());
            }
            components.add(item);
        }
        out.put("components", components);
        if (activeDropPlan != null) {
            Map<String, Object> guide = new LinkedHashMap<String, Object>();
            guide.put("layout", activeDropPlan.layout);
            guide.put("valid", Boolean.valueOf(activeDropPlan.valid));
            guide.put("constraint", activeDropPlan.constraint);
            guide.put("target", value(activeDropPlan.target, "name", value(activeDropPlan.target, "type", "component")));
            guide.put("message", activeDropPlan.message);
            guide.put("snapDescription", activeDropPlan.snapDescription);
            guide.put("snapBounds", rect(activeDropPlan.snapX, activeDropPlan.snapY,
                    activeDropPlan.snapW, activeDropPlan.snapH));
            out.put("dropGuide", guide);
        }
        return out;
    }

    /**
     * True while a command is running on behalf of a client that cannot answer a dialog.
     *
     * <p>MCP executes synchronously on the EDT, so a modal opened underneath it waits for a human
     * who is not there and the call never returns. Every confirmation checks this and takes the
     * branch that keeps the user's work instead of asking. Adding these one site at a time is what
     * let redo reach syncBindingModel()'s prompt after save and refresh had already been guarded.
     *
     * @return true when the question has to answer itself
     */
    private boolean cannotAskTheUser() {
        return unattended;
    }

    /** Set while an MCP command runs. */
    private boolean unattended;

    /** A command run on behalf of a client that cannot answer a dialog. */
    interface UnattendedCommand {
        /**
         * Runs the command.
         *
         * @return its report, or null when it succeeded silently
         */
        String run();
    }

    /**
     * Runs an MCP command with the confirmations suppressed.
     *
     * @param work the command
     * @return whatever the command reports
     */
    private String unattended(UnattendedCommand work) {
        boolean previous = unattended;
        unattended = true;
        try {
            return work.run();
        } catch (RuntimeException failure) {
            return "The command failed: " + (failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage());
        } finally {
            unattended = previous;
        }
    }

    boolean mcpSelectComponent(String componentName) {
        return mcpSelectComponent(componentName, false);
    }

    boolean mcpSelectComponent(String componentName, boolean additive) {
        if (document == null || componentName == null) return false;
        Element element = findElementNamed(document, componentName);
        if (element == null) return false;
        selectElement(element, additive, "mcp");
        setStatus("Selected " + componentName + " through MCP");
        return true;
    }

    String mcpOpenForm(String formName) {
        return unattended(() -> mcpOpenFormImpl(formName));
    }

    private String mcpOpenFormImpl(String formName) {
        if (formName == null || formName.length() == 0) return "form is required";
        if (document != null && document.isModified()) return "Active form has unsaved changes";
        // Not routed through switchForm(), so the prompt added there does not apply here; MCP
        // cannot ask, so it refuses rather than dropping the buffer.
        if (editorBufferIsDirty()) return "The open editor has unsaved changes";
        for (String path : guiFiles) {
            String relative = relativeFormName(path);
            String simple = relative.substring(relative.lastIndexOf('.') + 1);
            if (formName.equals(relative) || formName.equals(simple) || formName.equals(path)) {
                if (!openForm(path)) return "Could not open " + relative;
                recordAction("form_opened", "form", relative, "source", "mcp");
                return null;
            }
        }
        return "No form named " + formName;
    }

    String mcpDragComponent(String componentName, String targetName, String placement,
            Integer requestedX, Integer requestedY) {
        return unattended(() -> mcpDragComponentImpl(componentName, targetName, placement,
                requestedX, requestedY));
    }

    private String mcpDragComponentImpl(String componentName, String targetName, String placement,
            Integer requestedX, Integer requestedY) {
        if (document == null || canvasHost == null) return "No active GUI document";
        Element element = findElementNamed(document, componentName);
        if (element == null || element == document.root()) return "No draggable component named " + componentName;
        Component source = componentForElement(canvasHost, element);
        if (source == null || source.getWidth() < 1 || source.getHeight() < 1) return componentName + " is not visible";
        if ((requestedX == null) != (requestedY == null)) return "x and y must be supplied together";
        int startX = source.getAbsoluteX() + source.getWidth() / 2;
        int startY = source.getAbsoluteY() + source.getHeight() / 2;
        int releaseX;
        int releaseY;
        if (requestedX != null) {
            releaseX = requestedX.intValue();
            releaseY = requestedY.intValue();
        } else {
            Element target = targetName == null || targetName.length() == 0
                    ? document.root() : findElementNamed(document, targetName);
            if (target == null) return "No target component named " + targetName;
            Component targetPreview = componentForElement(canvasHost, target);
            if (targetPreview == null) return "Target " + targetName + " is not visible";
            String where = placement == null || placement.length() == 0 ? "center" : placement;
            int gap = standardGap();
            // Aim the POINTER, not the dragged component's top-left corner. A drop is resolved from
            // the pointer position, so deriving the release point from the component's own box sent
            // the pointer outside the target whenever the component was larger than it -- dropping
            // a full width button "into" a narrow column landed it in the next column instead.
            int centreX = targetPreview.getAbsoluteX() + targetPreview.getWidth() / 2;
            int centreY = targetPreview.getAbsoluteY() + targetPreview.getHeight() / 2;
            releaseX = centreX;
            releaseY = centreY;
            if ("above".equals(where)) releaseY = targetPreview.getAbsoluteY() - gap;
            else if ("below".equals(where)) releaseY = targetPreview.getAbsoluteY() + targetPreview.getHeight() + gap;
            else if ("leftOf".equals(where)) releaseX = targetPreview.getAbsoluteX() - gap;
            else if ("rightOf".equals(where)) releaseX = targetPreview.getAbsoluteX() + targetPreview.getWidth() + gap;
            else if ("before".equals(where) || "after".equals(where)) {
                // Stay inside the target: before/after is an insertion next to it in its own
                // parent, and dropAfter() decides the side from which half of it the pointer is in.
                Element parent = document.parentOf(target);
                boolean horizontal = parent != null && ("X".equals(value(parent, "boxLayoutAxis", "Y"))
                        || "FlowLayout".equals(value(parent, "layout", "BoxLayout"))
                        || "GridLayout".equals(value(parent, "layout", "BoxLayout")));
                if (horizontal) {
                    releaseX = "after".equals(where) ? targetPreview.getAbsoluteX() + targetPreview.getWidth() - 1
                            : targetPreview.getAbsoluteX() + 1;
                } else {
                    releaseY = "after".equals(where) ? targetPreview.getAbsoluteY() + targetPreview.getHeight() - 1
                            : targetPreview.getAbsoluteY() + 1;
                }
            } else if (!"center".equals(where)) {
                return "Unknown placement " + where;
            }
        }
        String before = document.toXml();
        handleDesignerPointerPressed(startX, startY);
        updateDesignerDrag(releaseX, releaseY);
        finishDesignerDrag(releaseX, releaseY);
        if (before.equals(document.toXml())) return "Drag completed without changing the document: "
                + (status == null ? "no valid drop" : status.getText());
        recordAction("mcp_drag_completed", "component", componentName,
                "x", Integer.valueOf(releaseX), "y", Integer.valueOf(releaseY));
        return null;
    }

    String mcpCommand(String command) {
        return unattended(() -> mcpCommandImpl(command));
    }

    private String mcpCommandImpl(String command) {
        if (command == null) return "command is required";
        // A client that is told the save succeeded will happily go on to close the editor.
        // save() writes the document, the companion and the model, and never the text in an open
        // Code, Model or CSS pane -- for CSS it does not touch the stylesheet at all. Reporting
        // success with a dirty buffer invited the client to close the builder while the only copy
        // of that text was in memory. Refresh is refused for the same buffer: the interactive path
        // asks before discarding it, and a modal on the EDT would leave the MCP call waiting for a
        // human who is not there. Same answer mcpOpenForm() gives, for the same reason -- MCP
        // cannot ask, so it refuses.
        if ("save".equals(command)) {
            // A divergent model would put a modal in front of a client that cannot answer it.
            if (document != null && modelRegenerationDeclined != document //NOPMD CompareObjectsWithEquals
                    && modelHasDivergedFromTheForm(companionSourcePath().substring(0,
                            companionSourcePath().length() - 5) + "Model.java")) {
                return "The binding model does not know about every component; save from the"
                        + " toolbar so the regeneration can be confirmed";
            }
            if (editorBufferIsDirty()) {
                return "The open editor has unsaved changes; save or close that pane first";
            }
            if (!save()) return "Save failed; the form is still only in the editor";
        }
        else if ("undo".equals(command)) undo();
        else if ("redo".equals(command)) redo();
        else if ("refresh".equals(command)) {
            if (editorBufferIsDirty()) {
                return "The open editor has unsaved changes; save or close that pane first";
            }
            refreshProject();
        }
        else if ("toggleDarkMode".equals(command)) toggleDarkMode();
        else if ("phonePortrait".equals(command) || "phoneLandscape".equals(command)
                || "tabletPortrait".equals(command) || "desktop".equals(command)) setCanvasMode(command);
        else return "Unknown command " + command;
        recordAction("mcp_command", "command", command);
        return null;
    }

    // ------------------------------------------------------------------------------------------
    // MCP editing operations.
    //
    // Everything a client can change goes through mcpEdit(): one operation is one document
    // transaction, so it is exactly one undo step for the person at the keyboard, and a failure
    // part way through is abandoned outright rather than leaving half an edit behind. Validation is
    // the inspector's own -- the same ranges, the same BorderLayout and table-cell rules, the same
    // rename that repoints relationships -- because a client that can store what the inspector
    // refuses produces forms the canvas and the generator disagree about.
    // ------------------------------------------------------------------------------------------

    /** The largest .gui fragment guibuilder_insert_xml accepts. */
    private static final int MCP_MAX_XML = 256 * 1024;

    /** One editing operation. Returns an error, or null after filling the details it reports. */
    private interface McpEditOperation {
        String apply(Map<String, Object> details);
    }

    /**
     * Runs a named editing operation for an MCP client.
     *
     * @param operation the operation name (the tool name without its {@code guibuilder_} prefix)
     * @param args the parsed tool arguments
     * @return the operation's details, with {@code error} set when it was refused
     */
    Map<String, Object> mcpEdit(String operation, Map<String, Object> args) {
        final Map<String, Object> a = args == null ? new LinkedHashMap<String, Object>() : args;
        if ("component_types".equals(operation)) return com.codename1.guibuilder.model.ComponentCatalog.describe();
        if ("get_form_xml".equals(operation)) return mcpFormXml(a);
        if ("toolbar_commands".equals(operation) && (a.get("action") == null || "list".equals(a.get("action")))) {
            // Read only, so it never goes near the transaction: listing must not touch the person's
            // edit, the canvas or the status line.
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            if (document == null) details.put("error", "No active GUI document; open a form first");
            else if (!isFormLike(mcpType(document.root()))) details.put("error", "Only a Form or Dialog has toolbar commands");
            else details.put("commands", mcpCommandList());
            return details;
        }
        if ("create_form".equals(operation)) {
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            String error = unattended(() -> mcpCreateFormImpl(a, details));
            if (error != null) details.put("error", error);
            return details;
        }
        McpEditOperation edit;
        if ("add_component".equals(operation)) edit = details -> mcpAddComponent(a, details);
        else if ("insert_xml".equals(operation)) edit = details -> mcpInsertXml(a, details);
        else if ("set_properties".equals(operation)) edit = details -> mcpSetProperties(a, details);
        else if ("rename_component".equals(operation)) edit = details -> mcpRename(a, details);
        else if ("delete_components".equals(operation)) edit = details -> mcpDelete(a, details);
        else if ("set_layout".equals(operation)) edit = details -> mcpSetLayout(a, details);
        else if ("set_constraint".equals(operation)) edit = details -> mcpSetConstraint(a, details);
        else if ("set_event_handler".equals(operation)) edit = details -> mcpSetEventHandler(a, details);
        else if ("toolbar_commands".equals(operation)) edit = details -> mcpToolbarCommands(a, details);
        else if ("set_binding".equals(operation)) edit = details -> mcpSetBinding(a, details);
        else {
            Map<String, Object> unknown = new LinkedHashMap<String, Object>();
            unknown.put("error", "Unknown GUI Builder operation " + operation);
            return unknown;
        }
        return mcpTransaction(operation, edit);
    }

    /** Counts canvas rebuilds, so an abandoned edit knows whether the canvas showed part of it. */
    private int canvasRebuilds;

    private Map<String, Object> mcpTransaction(String operation, McpEditOperation edit) {
        final Map<String, Object> details = new LinkedHashMap<String, Object>();
        final Element[] focus = new Element[1];
        final String[] before = new String[1];
        final boolean[] committedEdit = new boolean[1];
        final boolean[] rolledBack = new boolean[1];
        final Element[] selectedBefore = new Element[1];
        final boolean[] modifiedBefore = new boolean[1];
        final String[] statusBefore = new String[1];
        final int rebuildsBefore = canvasRebuilds;
        String error = unattended(() -> {
            if (document == null) return "No active GUI document; open a form first";
            if (canvasHost == null) return "The design canvas is not ready";
            String busy = mcpDeveloperBusy();
            if (busy != null) return busy;
            before[0] = document.toXml();
            statusBefore[0] = status == null ? null : status.getText();
            selectedBefore[0] = document.selected();
            modifiedBefore[0] = document.isModified();
            document.beginTransaction();
            boolean committed = false;
            try {
                String refused = edit.apply(details);
                if (refused != null) return refused;
                committed = true;
                committedEdit[0] = true;
                focus[0] = document.selected();
                return null;
            } finally {
                if (committed) {
                    document.endTransaction();
                } else if (before[0].equals(document.toXml())) {
                    // Refused before anything changed. Closing the transaction records nothing for an
                    // unchanged document, and unlike abortTransaction() it does not re-parse the XML,
                    // which would replace every element object while the canvas, the selection and
                    // the inspector still hold the old ones.
                    document.endTransaction();
                } else {
                    document.abortTransaction();
                    rolledBack[0] = true;
                }
            }
        });
        // An abandoned edit restores the document by re-parsing it, which can serialize attributes in
        // another order; only a committed edit can have changed anything.
        boolean changed = committedEdit[0] && document != null && !before[0].equals(document.toXml());
        if (document != null && before[0] != null && !changed && !rolledBack[0]) {
            // Nothing changed -- refused up front, or committed with the values already there. The
            // tools select their target as they go, and every attribute write marks the document
            // modified; put both back, or the inspector acts on a component the canvas does not show
            // as selected and an untouched form asks to be saved.
            document.select(selectedBefore[0]);
            document.restoreModified(modifiedBefore[0]);
        }
        // Rebuilt only when the form changed, or when a step that measured the canvas rebuilt it for
        // an edit that was then abandoned; otherwise the canvas, selection and status are left alone.
        // A rollback re-parses the document into new element objects, so the canvas has to be rebuilt
        // after one even though the form is back as it was: otherwise the canvas, the selection and
        // the inspector keep editing elements that are no longer in the document.
        if (rolledBack[0]) document.restoreModified(modifiedBefore[0]);
        String rebuildFailure = null;
        if (changed || rolledBack[0] || canvasRebuilds != rebuildsBefore) {
            rebuildFailure = unattended(() -> {
                if (document == null) return null;
                if (changed && focus[0] != null && document.containsElement(focus[0])) {
                    selectedElements.clear();
                    if (focus[0] != document.root()) selectedElements.add(focus[0]);
                    document.select(focus[0]);
                }
                refreshEditor();
                return null;
            });
        }
        if (rebuildFailure != null && changed && error == null) {
            // The edit reached the document but the canvas cannot show it, and the generated source
            // would fail the same way. Take it back out rather than report it as done.
            final String failure = rebuildFailure;
            unattended(() -> {
                // Not undo(): that would leave the change on the redo stack, and Redo would bring back
                // a change the canvas has already shown it cannot draw.
                if (document.revertLastChange()) refreshEditor();
                return null;
            });
            error = "The canvas could not show that change, so it was undone: " + failure;
        }
        if (error != null) {
            details.clear();
            details.put("error", error);
            recordAction("mcp_edit_refused", "operation", operation, "error", error);
        } else if (changed) {
            recordAction("mcp_edit", "operation", operation);
            // An edit that reported something of its own on the status line (the binding model it will
            // write, say) keeps it; the generic line would hide the one thing the developer needs.
            String now = status == null ? null : status.getText();
            if (now == null || now.equals(statusBefore[0])) {
                setStatus("Modified through MCP • " + relativeFormName(document.path()));
            }
        }
        return details;
    }

    /**
     * Why an agent's change has to wait, or null when it need not.
     *
     * <p>The person at the keyboard comes first. Committing their half-typed text or cancelling their
     * drag to make room for an agent's edit takes the canvas out from under them -- and half-typed
     * inline text is not in the document yet, so no unsaved-changes check can see it.
     */
    private String mcpDeveloperBusy() {
        if (inlineEditor != null || designerDragArmed || designerDragActive
                || guidedResizeArmed || guidedResizeActive) {
            return "The developer is editing or dragging in the GUI Builder; try again when they finish";
        }
        // A modal question (Save before switching? Regenerate the model?) runs a nested event loop,
        // so an MCP call would land while the developer's save or switch is half done -- and save()
        // marks whatever the document then holds as saved, though it wrote the earlier XML.
        Form current = Display.getInstance().getCurrent();
        if (current instanceof com.codename1.ui.Dialog) {
            return "The GUI Builder is waiting for the developer to answer a dialog; try again when they have";
        }
        // Rebuilding the canvas rebuilds the inspector and any open Code, Model or CSS pane: a field
        // the developer is typing in commits on the focus loss, and the pane loses its caret.
        Component focused = current == null ? null : current.getFocused();
        if (focused instanceof TextArea && inspectorHost != null && isInside(focused, inspectorHost)) {
            return "The developer is typing in the inspector; try again when they finish";
        }
        if (activeCodeEditor != null) {
            return "A Code, Model or CSS pane is open in the GUI Builder; ask the developer to close it first";
        }
        return null;
    }

    private static boolean isInside(Component component, Container ancestor) {
        for (Container parent = component.getParent(); parent != null; parent = parent.getParent()) {
            if (parent == ancestor) return true; //NOPMD CompareObjectsWithEquals
        }
        return false;
    }

    private Element mcpElement(Object name) {
        if (!(name instanceof String) || ((String) name).length() == 0) return null;
        return findElementNamed(document, (String) name);
    }

    private static String mcpString(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) return null;
        if (value instanceof String) return (String) value;
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (number == Math.floor(number) && Math.abs(number) < 1e15) return String.valueOf((long) number);
            return String.valueOf(number);
        }
        return String.valueOf(value);
    }

    /** An integer argument, or null when absent. Throws for a value that is not a whole number. */
    private static Integer mcpInteger(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) return null;
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (number != Math.floor(number)) throw new IllegalArgumentException(key + " must be a whole number");
            // A cast saturates rather than failing, and a saturated span made the range checks overflow.
            if (number > Integer.MAX_VALUE || number < Integer.MIN_VALUE) {
                throw new IllegalArgumentException(key + " is out of range");
            }
            return Integer.valueOf((int) number);
        }
        Integer parsed = parseInteger(String.valueOf(value).trim());
        if (parsed == null) throw new IllegalArgumentException(key + " must be a whole number");
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mcpObject(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Map) return (Map<String, Object>) value;
        if (value == null) return null;
        throw new IllegalArgumentException(key + " must be an object");
    }

    private String mcpName(Element element) {
        return value(element, "name", value(element, "type", "component"));
    }

    private String mcpType(Element element) {
        return value(element, "type", "Container");
    }

    // --- add, insert, delete, rename ---------------------------------------------------------

    private String mcpAddComponent(Map<String, Object> args, Map<String, Object> details) {
        String type = mcpString(args, "type");
        if (!com.codename1.guibuilder.model.ComponentCatalog.isPaletteType(type)) {
            return "type must be one of " + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.PALETTE_TYPES);
        }
        Element parent = args.get("parent") == null ? document.root() : mcpElement(args.get("parent"));
        if (parent == null) return "No component named " + args.get("parent");
        if (!GuiDocument.acceptsChildren(parent)) {
            return mcpName(parent) + " is a " + mcpType(parent) + " and cannot hold components";
        }
        if (GuiDocument.borderLayoutIsFull(parent)) {
            return mcpName(parent) + " is a BorderLayout and all five regions are taken";
        }
        document.select(parent);
        Element added = document.addComponent(type);
        if (added == null) return "Nothing was added to " + mcpName(parent);
        mcpPinBorderRegion(parent, added);
        Integer index = mcpInteger(args, "index");
        if (index != null) {
            String moved = mcpMoveToIndex(added, parent, index.intValue());
            if (moved != null) return moved;
        }
        String requestedName = mcpString(args, "name");
        if (requestedName != null) {
            document.select(added);
            String applied = document.renameSelected(requestedName);
            if (applied == null || applied.length() == 0) return "Invalid component name " + requestedName;
        }
        Map<String, Object> layout = mcpObject(args, "layout");
        if (layout != null) {
            String refused = mcpApplyLayout(added, layout);
            if (refused != null) return refused;
        }
        Map<String, Object> properties = mcpObject(args, "properties");
        if (properties != null) {
            String refused = mcpApplyProperties(added, properties);
            if (refused != null) return refused;
        }
        Map<String, Object> constraint = mcpObject(args, "constraint");
        if (constraint != null) {
            String refused = mcpApplyConstraint(added, constraint);
            if (refused != null) return refused;
        }
        document.select(added);
        details.put("component", mcpName(added));
        details.put("parent", mcpName(document.parentOf(added)));
        return null;
    }

    private String mcpInsertXml(Map<String, Object> args, Map<String, Object> details) {
        String xml = mcpString(args, "xml");
        if (xml == null || xml.trim().length() == 0) return "xml is required";
        if (xml.length() > MCP_MAX_XML) return "xml is larger than " + MCP_MAX_XML + " characters";
        Element parsed;
        try {
            parsed = new com.codename1.xml.XMLParser().parse(new com.codename1.util.regex.StringReader(xml));
        } catch (RuntimeException ex) {
            return "xml could not be parsed: " + ex.getMessage();
        }
        if (parsed == null || !"component".equals(parsed.getTagName())) {
            return "xml must be a single <component> element";
        }
        String invalid = mcpValidateFragment(parsed);
        if (invalid != null) return invalid;
        Element parent = args.get("parent") == null ? document.root() : mcpElement(args.get("parent"));
        if (parent == null) return "No component named " + args.get("parent");
        if (!GuiDocument.acceptsChildren(parent)) {
            return mcpName(parent) + " is a " + mcpType(parent) + " and cannot hold components";
        }
        if (GuiDocument.borderLayoutIsFull(parent)) {
            return mcpName(parent) + " is a BorderLayout and all five regions are taken";
        }
        if ("BorderLayout".equals(value(parent, "layout", "BoxLayout"))) {
            // Checked against the fragment's own constraint, before it lands: once it is in the
            // document, effectiveBorderConstraint() moves a duplicate to the first free region, so
            // asking the siblings afterwards can never find the clash.
            String requested = parsed.getAttribute("layoutConstraint");
            String region = GuiDocument.normalizeBorderConstraint(requested);
            if (requested != null && requested.trim().length() > 0 && region == null) {
                return "layoutConstraint must be one of "
                        + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.BORDER_REGIONS);
            }
            if (region != null && GuiDocument.childAtBorderConstraint(parent, region, null) != null) {
                return "The " + region + " region of " + mcpName(parent) + " is already taken by "
                        + mcpName(GuiDocument.childAtBorderConstraint(parent, region, null))
                        + "; give the fragment a free layoutConstraint";
            }
        }
        document.select(parent);
        // The fragment as validated and normalized, not the text as sent.
        Element inserted = document.pasteXml(new com.codename1.xml.XMLWriter(true).toXML(parsed));
        if (inserted == null) return "The fragment could not be inserted into " + mcpName(parent);
        Integer index = mcpInteger(args, "index");
        if (index != null) {
            String moved = mcpMoveToIndex(inserted, parent, index.intValue());
            if (moved != null) return moved;
        }
        if ("TableLayout".equals(value(parent, "layout", "BoxLayout"))) normalizeTableCells(parent);
        for (Element nested : allComponentsIn(inserted)) {
            if ("TableLayout".equals(nested.getAttribute("layout"))) normalizeTableCells(nested);
        }
        mcpPinBorderRegion(parent, inserted);
        document.select(inserted);
        List<Object> names = new ArrayList<Object>();
        for (Element element : allComponentsIn(inserted)) names.add(mcpName(element));
        details.put("component", mcpName(inserted));
        details.put("components", names);
        return null;
    }

    /**
     * Gives a new BorderLayout child the region it landed in as an explicit constraint, so a later
     * reorder or insertion cannot reassign it.
     */
    private void mcpPinBorderRegion(Element parent, Element child) {
        if (!"BorderLayout".equals(value(parent, "layout", "BoxLayout"))) return;
        document.setAttribute(child, "layoutConstraint", GuiDocument.effectiveBorderConstraint(parent, child));
    }

    private List<Object> mcpCommandList() {
        List<Object> out = new ArrayList<Object>();
        List<Element> current = document.commands();
        for (int i = 0; i < current.size(); i++) {
            Element command = current.get(i);
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("index", Integer.valueOf(i));
            item.put("label", value(command, "name", "Command"));
            item.put("placement", value(command, "placement", "right"));
            item.put("handler", value(command, "actionEvent", null));
            out.add(item);
        }
        return out;
    }

    private List<Element> allComponentsIn(Element element) {
        List<Element> out = new ArrayList<Element>();
        out.add(element);
        for (Element child : componentChildren(element)) out.addAll(allComponentsIn(child));
        return out;
    }

    /** Rejects what the canvas or the generator cannot represent before it reaches the document. */
    private String mcpValidateFragment(Element element) {
        String type = element.getAttribute("type");
        if (!com.codename1.guibuilder.model.ComponentCatalog.isKnownChildType(type)) {
            return "Unsupported component type " + type + "; use one of "
                    + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.PALETTE_TYPES);
        }
        String label = value(element, "name", type);
        String layout = element.getAttribute("layout");
        if (layout != null && !Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.LAYOUTS).contains(layout)) {
            return "Unsupported layout " + layout + " on " + label;
        }
        // Every attribute the canvas or the generator reads is held to what the matching tool would
        // accept, and stored in the form they expect: both compare booleans and choices exactly and
        // emit several numbers into the generated source as they stand.
        String attributeError = mcpNormalizeFragmentAttributes(element, type, label);
        if (attributeError != null) return attributeError;
        String handler = element.getAttribute("actionEvent");
        if (handler != null && handler.trim().length() > 0 && !"true".equals(handler.trim())
                && !mcpJavaIdentifier(handler.trim())) {
            return label + ": actionEvent must be a Java method name";
        }
        String axis = element.getAttribute("boxLayoutAxis");
        if (axis != null && !"X".equalsIgnoreCase(axis.trim()) && !"Y".equalsIgnoreCase(axis.trim())) {
            return label + ": boxLayoutAxis must be X or Y";
        }
        if (axis != null) mcpPutAttribute(element, "boxLayoutAxis", axis.trim().toUpperCase());
        String[] sizes = {"gridLayoutRows", "gridLayoutColumns", "tableLayoutRows", "tableLayoutColumns"};
        for (String size : sizes) {
            String raw = element.getAttribute(size);
            if (raw == null) continue;
            Integer parsed = parseInteger(raw.trim());
            if (parsed == null || parsed.intValue() < 1 || parsed.intValue() > 100) {
                return label + ": " + size + " must be from 1 to 100";
            }
        }
        if ("TableLayout".equals(layout)) {
            String cells = mcpValidateFragmentTable(element);
            if (cells != null) return cells;
        }
        if (layout != null && !GuiDocument.acceptsChildren(element)) {
            return type + " cannot have a layout";
        }
        if ("BorderLayout".equals(layout) && GuiDocument.componentsIn(element).size() > BORDER_LAYOUT_REGION_COUNT) {
            return "A BorderLayout holds five components; " + value(element, "name", type) + " has more";
        }
        for (int i = 0; i < element.getNumChildren(); i++) {
            Object child = element.getChildAt(i);
            if (!(child instanceof Element)) continue;
            Element nested = (Element) child;
            if (!"component".equals(nested.getTagName())) {
                return "Only <component> elements may appear in a fragment, found <" + nested.getTagName() + ">";
            }
            if (!GuiDocument.acceptsChildren(element)) return type + " cannot hold components";
            String refused = mcpValidateFragment(nested);
            if (refused != null) return refused;
        }
        return null;
    }

    /**
     * Checks the cells a fragment's own TableLayout container gives its children. TableLayout throws
     * on two children in one cell ("already occupied") or a span past the edge ("Illegal span"), on
     * the canvas and in the generated app alike, so neither may reach the document.
     */
    private String mcpValidateFragmentTable(Element table) {
        int rows = Math.max(1, integer(table.getAttribute("tableLayoutRows"), 2));
        int columns = Math.max(1, integer(table.getAttribute("tableLayoutColumns"), 2));
        String label = value(table, "name", "TableLayout container");
        java.util.Set<String> taken = new LinkedHashSet<String>();
        for (Element child : GuiDocument.componentsIn(table)) {
            String childLabel = value(child, "name", value(child, "type", "component"));
            String rawRow = child.getAttribute("tableRow");
            String rawColumn = child.getAttribute("tableColumn");
            Integer rowSpan = parseOptionalCount(child.getAttribute("tableVerticalSpan"));
            Integer columnSpan = parseOptionalCount(child.getAttribute("tableHorizontalSpan"));
            if (rowSpan == null || columnSpan == null) return childLabel + ": table spans must be whole numbers from 1";
            if (rawRow == null && rawColumn == null) {
                // No cell: one is assigned after the insert, but its span still has to fit the table.
                if (rowSpan.intValue() > rows || columnSpan.intValue() > columns) {
                    return childLabel + ": its span does not fit " + label + " (" + rows + " x " + columns + ")";
                }
                continue;
            }
            Integer row = rawRow == null ? null : parseInteger(rawRow.trim());
            Integer column = rawColumn == null ? null : parseInteger(rawColumn.trim());
            if (row == null || column == null) return childLabel + ": give both tableRow and tableColumn, as whole numbers";
            int r = row.intValue();
            int c = column.intValue();
            if (r < 0 || r >= rows || c < 0 || c >= columns) {
                return childLabel + ": cell " + r + "," + c + " is outside " + label + " (" + rows + " x " + columns + ")";
            }
            if (rowSpan.intValue() > rows - r || columnSpan.intValue() > columns - c) {
                return childLabel + ": its span runs past the edge of " + label;
            }
            for (int i = r; i < r + rowSpan.intValue(); i++) {
                for (int j = c; j < c + columnSpan.intValue(); j++) {
                    if (!taken.add(i + ":" + j)) return childLabel + ": cell " + i + "," + j + " of " + label + " is already used";
                }
            }
        }
        return null;
    }

    /** Replaces an attribute under its canonical (lower-case) key, dropping any camel-case copy. */
    private static void mcpPutAttribute(Element element, String name, String value) {
        element.removeAttribute(name);
        element.removeAttribute(name.toLowerCase());
        if (value != null) element.setAttribute(name.toLowerCase(), value);
    }

    private String mcpNormalizeFragmentAttributes(Element element, String type, String label) {
        java.util.Hashtable attributes = element.getAttributes();
        if (attributes != null) {
            for (Object key : new ArrayList<Object>(attributes.keySet())) {
                com.codename1.guibuilder.model.ComponentCatalog.Property property =
                        com.codename1.guibuilder.model.ComponentCatalog.property(type, String.valueOf(key));
                if (property == null) continue;
                try {
                    mcpPutAttribute(element, property.name(), mcpNormalizeProperty(element, property, attributes.get(key)));
                } catch (IllegalArgumentException refused) {
                    return label + ": " + refused.getMessage();
                }
            }
        }
        // Cells and spans: whole numbers in range, wherever they appear -- a later set_layout can turn
        // any container into a table, and the generator emits spans into the source as written.
        String[][] ranges = {{"tableRow", "0", "99"}, {"tableColumn", "0", "99"}, {"tableVerticalSpan", "1", "100"},
            {"tableHorizontalSpan", "1", "100"}, {"tableWidth", "-1", "100"}, {"tableHeight", "-1", "100"},
            {"guidedPreferredWidth", "0", "100000"}, {"guidedPreferredHeight", "0", "100000"},
            {"selectedIndex", "0", "100000"}};
        for (String[] range : ranges) {
            String raw = element.getAttribute(range[0]);
            if (raw == null) continue;
            Integer parsed = parseInteger(raw.trim());
            int minimum = Integer.parseInt(range[1]);
            int maximum = Integer.parseInt(range[2]);
            if (parsed == null || parsed.intValue() < minimum || parsed.intValue() > maximum) {
                return label + ": " + range[0] + " must be a whole number from " + minimum + " to " + maximum;
            }
            mcpPutAttribute(element, range[0], String.valueOf(parsed));
        }
        // The guided-layout attributes LayeredLayout and the generated setters parse.
        String insets = element.getAttribute("layeredInsets");
        if (insets != null) {
            String refused = mcpValidInsets(insets);
            if (refused != null) return label + ": " + refused;
        }
        String[] anchors = {"guidedHorizontalAnchor", "guidedVerticalAnchor"};
        for (String anchor : anchors) {
            String raw = element.getAttribute(anchor);
            if (raw == null) continue;
            Float parsed = mcpFiniteFloat(raw);
            if (parsed == null || parsed.floatValue() < 0 || parsed.floatValue() > 1) {
                return label + ": " + anchor + " must be a number from 0 to 1";
            }
            mcpPutAttribute(element, anchor, String.valueOf(parsed.floatValue()));
        }
        String positions = element.getAttribute("guidedReferencePositions");
        if (positions != null) {
            String[] parts = positions.trim().split(" ");
            int count = 0;
            for (String part : parts) {
                if (part.length() == 0) continue;
                if (mcpFiniteFloat(part) == null) return label + ": guidedReferencePositions must be four numbers";
                count++;
            }
            if (count != 4) return label + ": guidedReferencePositions must be four numbers";
        }
        String references = element.getAttribute("guidedReferences");
        if (references != null && references.split("\\|", -1).length != 4) {
            return label + ": guidedReferences must be four names or - separated by |";
        }
        String[] sizes = {"guidedHorizontalSize", "guidedVerticalSize"};
        for (String size : sizes) {
            String raw = element.getAttribute(size);
            if (raw == null) continue;
            if (!GuidedLayoutSupport.PREFERRED.equals(raw) && !GuidedLayoutSupport.FIXED.equals(raw)
                    && !GuidedLayoutSupport.FILL.equals(raw) && !GuidedLayoutSupport.MATCH.equals(raw)) {
                return label + ": " + size + " must be preferred, fixed, fill or match";
            }
        }
        return null;
    }

    private static Float mcpFiniteFloat(String raw) {
        try {
            float value = Float.parseFloat(raw.trim());
            return Float.isNaN(value) || Float.isInfinite(value) ? null : Float.valueOf(value);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    /** A span attribute: 1 when absent, null when it is not a whole number of at least 1. */
    private static Integer parseOptionalCount(String raw) {
        if (raw == null || raw.trim().length() == 0) return Integer.valueOf(1);
        Integer parsed = parseInteger(raw.trim());
        return parsed == null || parsed.intValue() < 1 ? null : parsed;
    }

    private String mcpMoveToIndex(Element element, Element parent, int index) {
        if (index < 0) return "index must be zero or more";
        if ("TableLayout".equals(value(parent, "layout", "BoxLayout"))) {
            return "Order in a TableLayout is its cells; set row and column with guibuilder_set_constraint instead of index";
        }
        if ("BorderLayout".equals(value(parent, "layout", "BoxLayout"))) {
            // Reordering a BorderLayout's children reassigns the regions of any without one of
            // their own, silently moving a component the caller never named.
            return "Order in a BorderLayout is its regions; set region with guibuilder_set_constraint instead of index";
        }
        int count = componentChildren(parent).size();
        document.select(element);
        if (!document.moveSelectedToParent(parent, Math.min(index, count - 1))) {
            return "Could not move " + mcpName(element) + " to index " + index;
        }
        return null;
    }

    private String mcpDelete(Map<String, Object> args, Map<String, Object> details) {
        Object raw = args.get("components");
        if (!(raw instanceof List) || ((List<?>) raw).isEmpty()) return "components must be a non-empty list of names";
        List<Element> targets = new ArrayList<Element>();
        for (Object name : (List<?>) raw) {
            Element element = mcpElement(name);
            if (element == null) return "No component named " + name;
            if (element == document.root()) return "The form itself cannot be deleted";
            targets.add(element);
        }
        List<Object> deleted = new ArrayList<Object>();
        for (Element element : targets) {
            // A component inside one deleted earlier in the list went with it.
            if (!document.containsElement(element)) continue;
            deleted.add(mcpName(element));
            document.select(element);
            if (!document.deleteSelected()) return "Could not delete " + mcpName(element);
        }
        details.put("deleted", deleted);
        return null;
    }

    private String mcpRename(Map<String, Object> args, Map<String, Object> details) {
        Element element = mcpElement(args.get("component"));
        if (element == null) return "No component named " + args.get("component");
        String requested = mcpString(args, "name");
        if (requested == null || requested.trim().length() == 0) return "name is required";
        String previous = mcpName(element);
        document.select(element);
        String applied = document.renameSelected(requested);
        if (applied == null || applied.length() == 0) return "Invalid component name " + requested;
        details.put("previous", previous);
        details.put("component", applied);
        if (!applied.equals(requested.trim())) {
            details.put("note", "Renamed to " + applied + " because " + requested + " is already used or not allowed");
        }
        return null;
    }

    // --- properties ----------------------------------------------------------------------------

    private String mcpSetProperties(Map<String, Object> args, Map<String, Object> details) {
        Element element = mcpElement(args.get("component"));
        if (element == null) return "No component named " + args.get("component");
        Map<String, Object> properties = mcpObject(args, "properties");
        if (properties == null || properties.isEmpty()) return "properties must be a non-empty object";
        String refused = mcpApplyProperties(element, properties);
        if (refused != null) return refused;
        document.select(element);
        details.put("component", mcpName(element));
        return null;
    }

    private String mcpApplyProperties(Element element, Map<String, Object> properties) {
        String type = mcpType(element);
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            String key = entry.getKey();
            com.codename1.guibuilder.model.ComponentCatalog.Property property =
                    com.codename1.guibuilder.model.ComponentCatalog.property(type, key);
            if (property == null) return mcpUnknownProperty(type, key);
            String normalized;
            try {
                normalized = mcpNormalizeProperty(element, property, entry.getValue());
            } catch (IllegalArgumentException refused) {
                return refused.getMessage();
            }
            document.setAttribute(element, property.name(), normalized);
        }
        return null;
    }

    /**
     * The stored form of one property value, checked as the inspector checks it.
     *
     * @param element the component the value is for
     * @param property the catalog entry
     * @param raw the value as given, or null to reset it
     * @return the value to store, or null to remove the attribute
     * @throws IllegalArgumentException naming what is wrong with the value
     */
    private String mcpNormalizeProperty(Element element, com.codename1.guibuilder.model.ComponentCatalog.Property property,
            Object raw) {
        if (raw == null) return null;
        String kind = property.kind();
        if (com.codename1.guibuilder.model.ComponentCatalog.KIND_BOOLEAN.equals(kind)) {
            String text = String.valueOf(raw).trim();
            if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                throw new IllegalArgumentException(property.name() + " must be true or false");
            }
            return String.valueOf("true".equalsIgnoreCase(text));
        }
        if (com.codename1.guibuilder.model.ComponentCatalog.KIND_INTEGER.equals(kind)) {
            Map<String, Object> holder = new LinkedHashMap<String, Object>();
            holder.put(property.name(), raw);
            int parsed = mcpInteger(holder, property.name()).intValue();
            int maximum = property.maximum();
            if ("selectedIndex".equals(property.name())) {
                maximum = Math.max(0, GuiDocument.componentsIn(element).size() - 1);
            }
            if (parsed < property.minimum() || parsed > maximum) {
                throw new IllegalArgumentException(property.name() + " must be from " + property.minimum() + " to " + maximum);
            }
            return String.valueOf(parsed);
        }
        if (com.codename1.guibuilder.model.ComponentCatalog.KIND_CHOICE.equals(kind)) {
            String text = String.valueOf(raw).trim();
            for (String choice : property.choices()) if (choice.equalsIgnoreCase(text)) return choice;
            throw new IllegalArgumentException(property.name() + " must be one of " + Arrays.asList(property.choices()));
        }
        String text = raw instanceof String ? (String) raw : mcpString(java.util.Collections.singletonMap("v", raw), "v");
        if (!"uiid".equals(property.name())) return text;
        text = text.trim();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-')) {
                throw new IllegalArgumentException("uiid must be a CSS selector name (letters, digits, - and _)");
            }
        }
        return text.length() == 0 ? null : text;
    }

    private String mcpUnknownProperty(String type, String key) {
        String lower = key == null ? "" : key.toLowerCase();
        if ("name".equals(lower)) return "Rename with guibuilder_rename_component";
        if ("layout".equals(lower) || lower.startsWith("boxlayout") || lower.startsWith("gridlayout")
                || lower.startsWith("tablelayout")) {
            return key + " is set with guibuilder_set_layout";
        }
        if ("layoutconstraint".equals(lower) || lower.startsWith("table") || lower.startsWith("layered")
                || lower.startsWith("guided")) {
            return key + " is set with guibuilder_set_constraint";
        }
        if ("actionevent".equals(lower)) return "Event handlers are set with guibuilder_set_event_handler";
        if ("bindingstrategy".equals(lower)) return "The binding strategy is set with guibuilder_set_binding";
        List<String> names = new ArrayList<String>();
        for (com.codename1.guibuilder.model.ComponentCatalog.Property property
                : com.codename1.guibuilder.model.ComponentCatalog.propertiesFor(type)) names.add(property.name());
        return "A " + type + " has no property " + key + "; it accepts " + names;
    }

    // --- layout and constraints ----------------------------------------------------------------

    private String mcpSetLayout(Map<String, Object> args, Map<String, Object> details) {
        Element element = mcpElement(args.get("container"));
        if (element == null) return "No component named " + args.get("container");
        String refused = mcpApplyLayout(element, args);
        if (refused != null) return refused;
        document.select(element);
        details.put("component", mcpName(element));
        details.put("layout", value(element, "layout", "BoxLayout"));
        return null;
    }

    private String mcpApplyLayout(Element element, Map<String, Object> args) {
        String type = mcpType(element);
        if (!com.codename1.guibuilder.model.ComponentCatalog.hasSelectableLayout(type)) {
            return "A " + type + " lays out its own children; its layout cannot be changed";
        }
        String layout = mcpString(args, "layout");
        if (layout == null) layout = value(element, "layout", "BoxLayout");
        if (!Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.LAYOUTS).contains(layout)) {
            return "layout must be one of " + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.LAYOUTS);
        }
        int children = GuiDocument.componentsIn(element).size();
        if ("BorderLayout".equals(layout) && children > BORDER_LAYOUT_REGION_COUNT) {
            return "A BorderLayout holds five components; " + mcpName(element) + " has " + children;
        }
        String axis = mcpString(args, "axis");
        Integer rows = mcpInteger(args, "rows");
        Integer columns = mcpInteger(args, "columns");
        if (axis != null && !"BoxLayout".equals(layout)) return "axis applies to BoxLayout only";
        if ((rows != null || columns != null) && !"GridLayout".equals(layout) && !"TableLayout".equals(layout)) {
            return "rows and columns apply to GridLayout and TableLayout only";
        }
        document.setAttribute(element, "layout", layout);
        if (axis != null) {
            if (!"X".equalsIgnoreCase(axis) && !"Y".equalsIgnoreCase(axis)) return "axis must be X or Y";
            document.setAttribute(element, "boxLayoutAxis", axis.toUpperCase());
        }
        if ("GridLayout".equals(layout)) {
            if (rows != null && (rows.intValue() < 1 || rows.intValue() > 100)) return "rows must be from 1 to 100";
            if (columns != null && (columns.intValue() < 1 || columns.intValue() > 100)) return "columns must be from 1 to 100";
            if (rows != null) document.setAttribute(element, "gridLayoutRows", String.valueOf(rows));
            if (columns != null) document.setAttribute(element, "gridLayoutColumns", String.valueOf(columns));
        }
        if ("TableLayout".equals(layout)) {
            if (columns != null) {
                int floor = Math.max(1, occupiedTableExtent(element, "tableColumn", "tableHorizontalSpan"));
                if (columns.intValue() < floor || columns.intValue() > 100) {
                    return "columns must be from " + floor + " to 100 (the children already occupy " + floor + ")";
                }
                document.setAttribute(element, "tableLayoutColumns", String.valueOf(columns));
            }
            normalizeTableCells(element);
            if (rows != null) {
                int floor = Math.max(1, occupiedTableExtent(element, "tableRow", "tableVerticalSpan"));
                if (rows.intValue() < floor || rows.intValue() > 100) {
                    return "rows must be from " + floor + " to 100 (the children already occupy " + floor + ")";
                }
                document.setAttribute(element, "tableLayoutRows", String.valueOf(rows));
            }
        }
        return null;
    }

    private String mcpSetConstraint(Map<String, Object> args, Map<String, Object> details) {
        Element element = mcpElement(args.get("component"));
        if (element == null) return "No component named " + args.get("component");
        String refused = mcpApplyConstraint(element, args);
        if (refused != null) return refused;
        document.select(element);
        details.put("component", mcpName(element));
        return null;
    }

    private String mcpApplyConstraint(Element element, Map<String, Object> args) {
        if (element == document.root()) return "The form itself has no parent constraint";
        Element parent = document.parentOf(element);
        String layout = value(parent, "layout", "BoxLayout");
        Integer index = mcpInteger(args, "index");
        if (index != null) {
            String moved = mcpMoveToIndex(element, parent, index.intValue());
            if (moved != null) return moved;
        }
        boolean border = args.containsKey("region");
        boolean table = args.containsKey("row") || args.containsKey("column") || args.containsKey("rowSpan")
                || args.containsKey("columnSpan") || args.containsKey("columnWidth") || args.containsKey("rowHeight");
        boolean guided = args.containsKey("reference") || args.containsKey("insets")
                || args.containsKey("horizontalSize") || args.containsKey("verticalSize") || args.containsKey("align");
        if (border && !"BorderLayout".equals(layout)) return "region applies to children of a BorderLayout; "
                + mcpName(parent) + " is a " + layout;
        if (table && !"TableLayout".equals(layout)) return "row, column and spans apply to children of a TableLayout; "
                + mcpName(parent) + " is a " + layout;
        if (guided && !"LayeredLayout".equals(layout)) return "reference, insets, sizes and align apply to children of a"
                + " LayeredLayout; " + mcpName(parent) + " is a " + layout;
        if (border) {
            String refused = mcpApplyBorderRegion(element, parent, mcpString(args, "region"));
            if (refused != null) return refused;
        }
        if (table) {
            String refused = mcpApplyTableCell(element, parent, args);
            if (refused != null) return refused;
        }
        if (guided) {
            String refused = mcpApplyGuided(element, parent, args);
            if (refused != null) return refused;
        }
        return null;
    }

    private String mcpApplyBorderRegion(Element element, Element parent, String requested) {
        String region = null;
        for (String candidate : com.codename1.guibuilder.model.ComponentCatalog.BORDER_REGIONS) {
            if (candidate.equalsIgnoreCase(requested)) region = candidate;
        }
        if (region == null) return "region must be one of "
                + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.BORDER_REGIONS);
        // Siblings without a constraint of their own take a region from their order, so changing this
        // child's region would silently move them. Write down where each one is now first.
        // A duplicate explicit region is moved the same way, so it is pinned too. Every region is read
        // before any is written, because each write can change what the later siblings resolve to.
        List<Element> siblings = componentChildren(parent);
        List<String> regions = new ArrayList<String>();
        for (Element sibling : siblings) regions.add(GuiDocument.effectiveBorderConstraint(parent, sibling));
        for (int i = 0; i < siblings.size(); i++) {
            Element sibling = siblings.get(i);
            if (!regions.get(i).equals(GuiDocument.normalizeBorderConstraint(sibling.getAttribute("layoutConstraint")))) {
                document.setAttribute(sibling, "layoutConstraint", regions.get(i));
            }
        }
        // The occupant trades places, as the inspector's picker and a drop do.
        Element occupant = null;
        for (Element sibling : componentChildren(parent)) {
            if (sibling == element) continue; //NOPMD CompareObjectsWithEquals
            if (region.equals(GuiDocument.effectiveBorderConstraint(parent, sibling))) {
                occupant = sibling;
                break;
            }
        }
        String vacated = GuiDocument.effectiveBorderConstraint(parent, element);
        document.setAttribute(element, "layoutConstraint", region);
        if (occupant != null) document.setAttribute(occupant, "layoutConstraint", vacated);
        return null;
    }

    private String mcpApplyTableCell(Element element, Element parent, Map<String, Object> args) {
        Integer row = mcpInteger(args, "row");
        Integer column = mcpInteger(args, "column");
        Integer rowSpan = mcpInteger(args, "rowSpan");
        Integer columnSpan = mcpInteger(args, "columnSpan");
        Integer columnWidth = mcpInteger(args, "columnWidth");
        Integer rowHeight = mcpInteger(args, "rowHeight");
        int r = row != null ? row.intValue() : integer(element.getAttribute("tableRow"), 0);
        int c = column != null ? column.intValue() : integer(element.getAttribute("tableColumn"), 0);
        int rs = rowSpan != null ? rowSpan.intValue() : Math.max(1, integer(element.getAttribute("tableVerticalSpan"), 1));
        int cs = columnSpan != null ? columnSpan.intValue() : Math.max(1, integer(element.getAttribute("tableHorizontalSpan"), 1));
        int rows = Math.max(1, integer(value(parent, "tableLayoutRows", "2"), 2));
        int columns = Math.max(1, integer(value(parent, "tableLayoutColumns", "2"), 2));
        if (r < 0 || r >= rows) return "row must be from 0 to " + (rows - 1) + "; grow the table with guibuilder_set_layout";
        if (c < 0 || c >= columns) return "column must be from 0 to " + (columns - 1)
                + "; grow the table with guibuilder_set_layout";
        // Written against the room left rather than as r + rs, which overflows for a huge span.
        if (rs < 1 || rs > rows - r) return "rowSpan must be from 1 to " + (rows - r);
        if (cs < 1 || cs > columns - c) return "columnSpan must be from 1 to " + (columns - c);
        if (!rectangleFree(parent, element, null, r, c, rs, cs)) {
            return "That cell range overlaps another component in " + mcpName(parent);
        }
        if (columnWidth != null && (columnWidth.intValue() < -1 || columnWidth.intValue() > 100)) {
            return "columnWidth must be a percentage from 0 to 100, or -1 for automatic";
        }
        if (rowHeight != null && (rowHeight.intValue() < -1 || rowHeight.intValue() > 100)) {
            return "rowHeight must be a percentage from 0 to 100, or -1 for automatic";
        }
        document.setAttribute(element, "tableRow", String.valueOf(r));
        document.setAttribute(element, "tableColumn", String.valueOf(c));
        document.setAttribute(element, "tableVerticalSpan", rs == 1 ? null : String.valueOf(rs));
        document.setAttribute(element, "tableHorizontalSpan", cs == 1 ? null : String.valueOf(cs));
        if (columnWidth != null) document.setAttribute(element, "tableWidth", String.valueOf(columnWidth));
        if (rowHeight != null) document.setAttribute(element, "tableHeight", String.valueOf(rowHeight));
        return null;
    }

    private String mcpApplyGuided(Element element, Element parent, Map<String, Object> args) {
        if (args.containsKey("reference")) {
            Object reference = args.get("reference");
            if (reference == null || "".equals(reference)) {
                document.setAttribute(element, "guidedReferenceTarget", null);
            } else {
                Element target = namedSibling(parent, String.valueOf(reference));
                if (target == null || target == element) { //NOPMD CompareObjectsWithEquals
                    return "reference must name another child of " + mcpName(parent);
                }
                document.setAttribute(element, "guidedReferenceTarget", mcpName(target));
            }
        }
        String insets = mcpString(args, "insets");
        if (insets != null) {
            String refused = mcpValidInsets(insets);
            if (refused != null) return refused;
            document.setAttribute(element, "layeredInsets", insets.trim());
        }
        String horizontal = mcpString(args, "horizontalSize");
        String vertical = mcpString(args, "verticalSize");
        Object align = args.get("align");
        List<String> actions = new ArrayList<String>();
        if (align instanceof String) actions.add((String) align);
        else if (align instanceof List) for (Object action : (List<?>) align) actions.add(String.valueOf(action));
        else if (align != null) return "align must be an action name or a list of them";
        List<String> known = Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.GUIDED_ALIGN_ACTIONS);
        for (String action : actions) if (!known.contains(action)) return "align actions are " + known;
        String[] policies = {GuidedLayoutSupport.PREFERRED, GuidedLayoutSupport.FIXED, GuidedLayoutSupport.FILL,
            GuidedLayoutSupport.MATCH};
        if (horizontal != null && !Arrays.asList(policies).contains(horizontal)) {
            return "horizontalSize must be one of " + Arrays.asList(policies);
        }
        if (vertical != null && !Arrays.asList(policies).contains(vertical)) {
            return "verticalSize must be one of " + Arrays.asList(policies);
        }
        if (horizontal == null && vertical == null && actions.isEmpty()) return null;
        // Size policies and alignment are measured from what the canvas shows, so it has to show the
        // document as it now is before they run.
        boolean needsReference = GuidedLayoutSupport.MATCH.equals(horizontal) || GuidedLayoutSupport.MATCH.equals(vertical);
        for (String action : actions) if (action.startsWith("align") || action.startsWith("match")) needsReference = true;
        if (needsReference && componentChildren(parent).size() < 2) {
            return "Aligning or matching needs another component in " + mcpName(parent) + " as the reference";
        }
        document.select(element);
        refreshEditor();
        Component self = componentForElement(canvasHost, element);
        Component parentPreview = componentForElement(canvasHost, parent);
        if (self == null || !(parentPreview instanceof Container)) {
            return mcpName(element) + " is not visible on the canvas, so it cannot be measured";
        }
        // The helpers below return quietly when they find no reference on the canvas -- an invisible
        // sibling, say -- so it is checked here, or the call would report success having done nothing.
        if (needsReference && guidedReferenceComponent(element, (Container) parentPreview, self) == null) {
            return "No reference component is visible next to " + mcpName(element)
                    + "; set reference to a visible sibling, or make one visible";
        }
        if (horizontal != null) {
            document.select(element);
            applyGuidedSizePolicy(true, horizontal);
        }
        if (vertical != null) {
            document.select(element);
            applyGuidedSizePolicy(false, vertical);
        }
        for (String action : actions) {
            document.select(element);
            applyLayeredAction(action);
        }
        return null;
    }

    /**
     * Insets as LayeredLayout reads them, which is what the canvas and the generated setInsets() call
     * do. Checked by handing them to a LayeredLayout, as the inspector's own field does: it is
     * stricter than a pattern -- px must be whole, baseline only goes on top, infinity is refused.
     */
    private static String mcpLayoutInsetsError(String insets) {
        try {
            Container probe = new Container(new LayeredLayout());
            Label child = new Label();
            probe.add(child);
            ((LayeredLayout) probe.getLayout()).setInsets(child, insets);
            return null;
        } catch (RuntimeException invalid) {
            return "insets \"" + insets + "\" are not something LayeredLayout can read"
                    + (invalid.getMessage() == null ? "" : ": " + invalid.getMessage());
        }
    }

    private static String mcpValidInsets(String insets) {
        String[] parts = insets.trim().split(" ");
        List<String> tokens = new ArrayList<String>();
        for (String part : parts) if (part.length() > 0) tokens.add(part);
        if (tokens.size() != 4) return "insets must be four values: top right bottom left (e.g. \"12px auto auto 0px\")";
        for (String token : tokens) {
            if ("auto".equals(token) || "baseline".equals(token)) continue;
            if (token.indexOf("Infinity") >= 0 || token.indexOf("NaN") >= 0) return "inset " + token + " is not a number";
            String number = token;
            if (number.endsWith("px") || number.endsWith("mm")) number = number.substring(0, number.length() - 2);
            else if (number.endsWith("%")) number = number.substring(0, number.length() - 1);
            else return "inset " + token + " must be auto, baseline, or a number with px, mm or %";
            try {
                Double.parseDouble(number);
            } catch (NumberFormatException ex) {
                return "inset " + token + " is not a number";
            }
        }
        return mcpLayoutInsetsError(insets.trim());
    }

    // --- events, toolbar, binding ------------------------------------------------------------

    private String mcpSetEventHandler(Map<String, Object> args, Map<String, Object> details) {
        Element element = mcpElement(args.get("component"));
        if (element == null) return "No component named " + args.get("component");
        String type = mcpType(element);
        if (!com.codename1.guibuilder.model.ComponentCatalog.firesActionEvents(type)) {
            return "A " + type + " does not fire action events; attach a handler to a Button, CheckBox,"
                    + " RadioButton, TextField, TextArea or Slider";
        }
        String handler = mcpString(args, "handler");
        if (handler == null || handler.trim().length() == 0) {
            document.setAttribute(element, "actionEvent", null);
            details.put("component", mcpName(element));
            details.put("handler", null);
            return null;
        }
        handler = handler.trim();
        if (!mcpJavaIdentifier(handler)) return "handler must be a Java method name, e.g. onSignIn";
        document.setAttribute(element, "actionEvent", handler);
        document.select(element);
        details.put("component", mcpName(element));
        details.put("handler", handler);
        details.put("signature", "protected void " + handler + "(ActionEvent event)");
        if (binding != null && binding.sourceDir() != null) {
            String source = companionSourcePath();
            details.put("source", source);
            boolean exists = false;
            try {
                exists = ProjectIO.exists(source) && ProjectIO.read(source).indexOf(" " + handler + "(ActionEvent") >= 0;
            } catch (IOException ignored) {
                exists = false;
            }
            details.put("methodExists", Boolean.valueOf(exists));
            details.put("note", exists ? "The method already exists in the companion source"
                    : "Saving the form adds an empty " + handler + " method to the user code region of the"
                    + " companion source; write its body there");
        }
        return null;
    }

    private static boolean mcpJavaIdentifier(String name) {
        if (name.length() == 0) return false;
        String keywords = " abstract assert boolean break byte case catch char class const continue default do double"
                + " else enum extends final finally float for goto if implements import instanceof int interface long"
                + " native new package private protected public return short static strictfp super switch synchronized"
                + " this throw throws transient try void volatile while true false null _ ";
        if (keywords.indexOf(" " + name + " ") >= 0 || isJavaReserved(name)) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '$';
            if (!letter && (i == 0 || c < '0' || c > '9')) return false;
        }
        return true;
    }

    private String mcpToolbarCommands(Map<String, Object> args, Map<String, Object> details) {
        if (!isFormLike(mcpType(document.root()))) return "Only a Form or Dialog has toolbar commands";
        String action = mcpString(args, "action");
        if (action == null) action = "list";
        List<Element> commands = document.commands();
        Integer index = mcpInteger(args, "index");
        if ("add".equals(action)) {
            Element command = document.addCommand();
            String refused = mcpApplyCommand(command, args);
            if (refused != null) return refused;
            details.put("index", Integer.valueOf(document.commands().size() - 1));
        } else if ("update".equals(action) || "remove".equals(action)) {
            if (index == null || index.intValue() < 0 || index.intValue() >= commands.size()) {
                return "index must be from 0 to " + (commands.size() - 1);
            }
            Element command = commands.get(index.intValue());
            if ("remove".equals(action)) {
                if (!document.removeCommand(command)) return "Could not remove command " + index;
            } else {
                String refused = mcpApplyCommand(command, args);
                if (refused != null) return refused;
            }
        } else {
            return "action must be list, add, update or remove";
        }
        details.put("commands", mcpCommandList());
        return null;
    }

    private String mcpApplyCommand(Element command, Map<String, Object> args) {
        String label = mcpString(args, "label");
        if (label != null) document.setCommandAttribute(command, "name", label);
        String placement = mcpString(args, "placement");
        if (placement != null) {
            if (!Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.COMMAND_PLACEMENTS).contains(placement)) {
                return "placement must be one of " + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.COMMAND_PLACEMENTS);
            }
            document.setCommandAttribute(command, "placement", placement);
        }
        String handler = mcpString(args, "handler");
        if (handler != null) {
            if (!mcpJavaIdentifier(handler.trim())) return "handler must be a Java method name, e.g. onShare";
            document.setCommandAttribute(command, "actionEvent", handler.trim());
        }
        return null;
    }

    private String mcpSetBinding(Map<String, Object> args, Map<String, Object> details) {
        if (!isFormLike(mcpType(document.root()))) return "Only a Form or Dialog has a binding strategy";
        String strategy = mcpString(args, "strategy");
        if (!"none".equals(strategy) && !"properties".equals(strategy) && !"bindable".equals(strategy)) {
            return "strategy must be none, properties or bindable";
        }
        String previous = value(document.root(), "bindingStrategy", "properties");
        details.put("strategy", strategy);
        if (strategy.equals(previous)) return null;
        document.setAttribute(document.root(), "bindingStrategy", strategy);
        String before = status == null ? null : status.getText();
        syncBindingModel(strategy);
        // Only what syncBindingModel() itself reported: it says nothing in some cases (no model on
        // disk for "none", no source directory), and the status line then still holds whatever came
        // before -- a selection, say -- which is no answer to this call.
        String after = status == null ? null : status.getText();
        if (after != null && !after.equals(before)) details.put("note", after);
        return null;
    }

    // --- read-only and form creation -------------------------------------------------------------

    private Map<String, Object> mcpFormXml(Map<String, Object> args) {
        final Map<String, Object> out = new LinkedHashMap<String, Object>();
        final Object name = args.get("component");
        if (document == null) {
            out.put("error", "No active GUI document; open a form first");
            return out;
        }
        if (name == null) {
            out.put("form", relativeFormName(document.path()));
            out.put("modified", Boolean.valueOf(document.isModified()));
            out.put("xml", document.toXml());
            return out;
        }
        Element element = mcpElement(name);
        if (element == null) {
            out.put("error", "No component named " + name);
            return out;
        }
        out.put("component", mcpName(element));
        out.put("xml", new com.codename1.xml.XMLWriter(true).toXML(element));
        return out;
    }

    private String mcpCreateFormImpl(Map<String, Object> args, Map<String, Object> details) {
        if (binding == null || binding.guiDir() == null || binding.sourceDir() == null) {
            return "No project is open";
        }
        String busy = mcpDeveloperBusy();
        if (busy != null) return busy;
        if (document != null && document.isModified()) return "The active form has unsaved changes; save it first";
        if (editorBufferIsDirty()) return "The open editor has unsaved changes; save or close that pane first";
        String className = mcpString(args, "className");
        String classError = mcpFormClassError(className);
        if (classError != null) return classError;
        String type = mcpString(args, "type");
        if (type == null) type = "Form";
        if (!Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.ROOT_TYPES).contains(type)) {
            return "type must be one of " + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.ROOT_TYPES);
        }
        String layout = mcpString(args, "layout");
        if (layout == null) layout = "BoxLayout";
        if (!Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.LAYOUTS).contains(layout)) {
            return "layout must be one of " + Arrays.asList(com.codename1.guibuilder.model.ComponentCatalog.LAYOUTS);
        }
        String relative = className.replace('.', '/');
        String guiPath = ProjectIO.fsUrl(binding.guiDir()) + "/" + relative + ".gui";
        String sourcePath = binding.sourceDir() + "/" + relative + ".java";
        if (ProjectIO.exists(guiPath)) return "A form already exists at " + guiPath;
        if (ProjectIO.exists(sourcePath)) return "A Java source already exists at " + sourcePath
                + "; choose another class name so it is not overwritten";
        String simple = className.substring(className.lastIndexOf('.') + 1);
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<component type=\"")
                .append(type).append("\" name=\"").append(simple).append('"');
        if (isFormLike(type)) xml.append(" title=\"").append(simple).append('"');
        xml.append(" layout=\"").append(layout).append('"');
        if ("BoxLayout".equals(layout)) xml.append(" boxLayoutAxis=\"Y\"");
        // No binding model unless asked for: a new form should compile on its own. Every root type,
        // a Container included: the generator reads the strategy from any root, and set_binding only
        // offers a way back for a Form or Dialog.
        xml.append(" bindingStrategy=\"none\"");
        xml.append(">\n</component>\n");
        try {
            ProjectIO.write(guiPath, xml.toString());
        } catch (IOException ex) {
            return "Could not write " + guiPath + ": " + ex.getMessage();
        }
        guiFiles = ProjectIO.findGuiFiles(binding.guiDir());
        String opened = null;
        for (String path : guiFiles) if (relativeFormName(path).equals(className)) opened = path;
        if (opened == null || !openForm(opened)) return "Created " + guiPath + " but could not open it";
        refreshForms();
        // Writes the companion class, so the new form compiles and can be shown at once.
        if (!save()) return "Created " + guiPath + " but could not write its companion source";
        recordAction("form_created", "form", className, "source", "mcp");
        details.put("form", className);
        details.put("gui", guiPath);
        details.put("source", companionSourcePath());
        details.put("usage", "new " + simple + "()" + (isFormLike(type) ? ".show()" : ""));
        return null;
    }

    /**
     * Every simple name the generated companion and model sources import: com.codename1.ui.*,
     * com.codename1.ui.layouts.*, com.codename1.properties.* and the single-type imports. A form
     * class with one of these names shadows the import for everything in its package -- a form
     * named Form extends itself, and one named Label turns every generated Label field into it.
     * McpEditingToolsTest checks this list against the core jar.
     */
    static final String GENERATED_IMPORT_NAMES =
            "|AbstractDialog|AbstractEditorComponent|AccessibilityColorVisionDeficiency|Accordion|ActionEvent|"
            + "AnimationManager|AutoCompleteTextComponent|AutoCompleteTextField|AutofillHint|Bind|BindAttr|Bindable|"
            + "Binders|Binding|BlockingDisallowedException|BooleanProperty|BorderLayout|BoxLayout|"
            + "BrowserComponent|BrowserWindow|Button|ButtonGroup|ByteProperty|CN|CN1Constants|CSSColor|"
            + "Calendar|CharProperty|CheckBox|ClipboardContent|ClipboardDataProvider|CodeCompletion|"
            + "CodeCompletionProvider|CodeDiagnostic|CodeEditor|CodeHoverProvider|CodeLineHighlight|CodeSelection|"
            + "CodeSignatureHelpProvider|CollectionProperty|ComboBox|Command|"
            + "CommonProgressAnimations|Component|ComponentEdit|ComponentGroup|ComponentImage|ComponentSelector|"
            + "ConicGradient|Container|ContextMenu|CoordinateLayout|Desktop|DevicePosture|Dialog|Dimension|"
            + "Display|DoubleProperty|DynamicImage|EditField|Editable|EncodedImage|FloatProperty|FlowLayout|FoldAvoidingLayout|FoldLayout|FoldState|"
            + "Font|FontImage|Form|GeneratedSVGImage|Gradient|Graphics|GridBagConstraints|GridBagLayout|"
            + "GridLayout|GroupLayout|Haptics|IconHolder|Image|ImageFactory|InfiniteContainer|InputComponent|InputMask|Insets|"
            + "InstantUI|IntProperty|InterFormContainer|Label|LayeredLayout|Layout|LayoutStyle|LinearGradient|MasonryLayout|"
            + "LinearGradientPaint|List|ListProperty|LongProperty|MapAdapter|MapProperty|MenuBar|Monitor|"
            + "MultipleGradientPaint|NativeDragAndDrop|NativeDragOperation|NativeDropEvent|NavigationCommand|"
            + "NumericProperty|Paint|Painter|PeerComponent|PickerComponent|PreferencesObject|Property|"
            + "PropertyBase|PropertyBusinessObject|PropertyChangeListener|PropertyIndex|RGBImage|"
            + "RadialGradient|RadioButton|ReleasableComponent|RichTextArea|RichTextClipboardData|"
            + "RichTextComponent|RichTextFormat|SQLMap|ScrollSurface|SelectableIconHolder|SetProperty|Sheet|SideMenuBar|"
            + "Slider|SpanLabel|Stroke|SwipeableContainer|SystemBars|TableLayout|Tabs|TextArea|TextComponent|"
            + "TextComponentPassword|TextField|TextHolder|TextInputClient|TextInputConfig|TextInputGeometry|"
            + "TextInputState|TextModeLayout|TextSelection|Toolbar|TooltipManager|TopLevelContainer|Transform|"
            + "UIFragment|URLImage|UiBinding|VirtualInputDevice|Window|";

    private static String mcpFormClassError(String className) {
        if (className == null || className.length() == 0) return "className is required, e.g. com.example.myapp.LoginForm";
        String[] parts = className.split("\\.");
        if (parts.length < 2 || className.endsWith(".")) return "className needs a package, e.g. com.example.myapp.LoginForm";
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.length() == 0) return "className has an empty package segment";
            boolean last = i == parts.length - 1;
            char first = part.charAt(0);
            if (last ? first < 'A' || first > 'Z' : first < 'a' || first > 'z') {
                return last ? "The class name must start with an upper-case letter"
                        : "Package segment " + part + " must start with a lower-case letter";
            }
            for (int j = 1; j < part.length(); j++) {
                char c = part.charAt(j);
                if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9')) {
                    return "className may use only letters and digits in each segment";
                }
            }
            if (!mcpJavaIdentifier(part)) return part + " is a Java keyword";
        }
        String simple = parts[parts.length - 1];
        if (GENERATED_IMPORT_NAMES.indexOf("|" + simple + "|") >= 0) {
            return simple + " is the name of a Codename One class the generated source imports; choose another,"
                    + " e.g. " + simple + "Form";
        }
        return null;
    }

    private static List<Object> componentBounds(Component component) {
        return rect(component.getAbsoluteX(), component.getAbsoluteY(), component.getWidth(), component.getHeight());
    }

    private static List<Object> rect(int x, int y, int width, int height) {
        List<Object> bounds = new ArrayList<Object>();
        bounds.add(Integer.valueOf(x));
        bounds.add(Integer.valueOf(y));
        bounds.add(Integer.valueOf(width));
        bounds.add(Integer.valueOf(height));
        return bounds;
    }

    private static String semanticKey(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; value != null && i < value.length(); i++) {
            char ch = Character.toLowerCase(value.charAt(i));
            if (ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9') out.append(ch);
            else if (out.length() > 0 && out.charAt(out.length() - 1) != '.') out.append('.');
        }
        while (out.length() > 0 && out.charAt(out.length() - 1) == '.') out.deleteCharAt(out.length() - 1);
        return out.toString();
    }

    public static void saveActiveDocument() { if (active != null) active.save(); }
    public static void refreshActiveProject() { if (active != null) active.refreshProject(); }
    public static void openActiveCss() { if (active != null) active.openCss(); }
    public static void openActiveSource() { if (active != null) active.openCompanionSource(); }
    public static void openActiveModel() { if (active != null) active.openBindingModel(); }
    static void openActiveCssForTest() { if (active != null) active.openCss(); }
    static CodeEditor activeCodeEditorForTest() { return active == null ? null : active.activeCodeEditor; }
    static int activePreviewForegroundForTest(String componentName) {
        if (active == null || active.document == null || !(active.previewRoot instanceof Container)) return -1;
        for (Element element : active.document.components()) {
            if ((componentName == null && "Button".equals(element.getAttribute("type")))
                    || (componentName != null && componentName.equals(element.getAttribute("name")))) {
                Component component = active.componentForElement((Container) active.previewRoot, element);
                return component == null ? -1 : component.getStyle().getFgColor();
            }
        }
        return -1;
    }
    static int[] activePreviewBoundsForTest(String componentName) {
        if (active == null || active.document == null || !(active.previewRoot instanceof Container)) return null;
        for (Element element : active.document.components()) {
            if (componentName.equals(element.getAttribute("name"))) {
                Component component = active.componentForElement((Container) active.previewRoot, element);
                return component == null ? null : new int[]{component.getAbsoluteX(), component.getAbsoluteY(),
                        component.getWidth(), component.getHeight()};
            }
        }
        return null;
    }
    static String activeDocumentAttributeForTest(String componentName, String attribute) {
        if (active == null || active.document == null) return null;
        for (Element element : active.document.components()) {
            if (componentName.equals(element.getAttribute("name"))) return element.getAttribute(attribute);
        }
        return null;
    }
    static int activePreviewBaselineForTest(String componentName) {
        int[] bounds = activePreviewBoundsForTest(componentName);
        if (bounds == null || active == null) return -1;
        for (Element element : active.document.components()) {
            if (componentName.equals(element.getAttribute("name"))) {
                Component component = active.componentForElement((Container) active.previewRoot, element);
                int baseline = component == null ? -1 : component.getBaseline(component.getWidth(), component.getHeight());
                return baseline < 0 ? -1 : component.getAbsoluteY() + baseline;
            }
        }
        return -1;
    }
    static String activeDesignerStateForTest() {
        return active == null ? "inactive" : "armed=" + active.designerDragArmed
                + ", active=" + active.designerDragActive
                + ", resizeArmed=" + active.guidedResizeArmed
                + ", resizeActive=" + active.guidedResizeActive
                + ", press=" + active.designerPressX + "," + active.designerPressY
                + ", status=" + (active.status == null ? "" : active.status.getText());
    }
    static String activeSelectedNameForTest() {
        return active == null || active.document == null || active.document.selected() == null ? null
                : active.document.selected().getAttribute("name");
    }
    static String activeCanvasModeForTest() { return active == null ? null : active.canvasMode; }
    static int[] activeNamedUiBoundsForTest(String componentName) {
        if (active == null || active.workspace == null) return null;
        Component component = active.findNamedUiComponent(active.workspace, componentName);
        return component == null ? null : new int[]{component.getAbsoluteX(), component.getAbsoluteY(),
                component.getWidth(), component.getHeight()};
    }
    private Component findNamedUiComponent(Component component, String componentName) {
        if (componentName.equals(component.getName())) return component;
        if (component instanceof Container) {
            for (int i = 0; i < ((Container) component).getComponentCount(); i++) {
                Component found = findNamedUiComponent(((Container) component).getComponentAt(i), componentName);
                if (found != null) return found;
            }
        }
        return null;
    }
    static void activeDesktopPointerDragged(int x, int y) {
        if (active == null || !active.designerDragArmed && !active.guidedResizeArmed) return;
        if (active.guidedResizeArmed) active.updateGuidedResize(x, y); else active.updateDesignerDrag(x, y);
    }
    static void activeDesktopPointerReleased(int x, int y) {
        if (active == null || !active.designerDragArmed && !active.guidedResizeArmed) return;
        if (active.guidedResizeArmed) active.finishGuidedResize(x, y); else active.finishDesignerDrag(x, y);
    }
    public static void cutActiveSelection() { if (active != null) active.cut(); }
    public static void copyActiveSelection() { if (active != null) active.copy(); }
    public static void pasteActiveSelection() { if (active != null) active.paste(); }
    public static void deleteActiveSelection() { if (active != null) active.deleteSelection(); }
    public static void undoActiveEdit() { if (active != null) active.undo(); }

    /**
     * Asks about unsaved work on behalf of the desktop shell, which exits the JVM outright and so
     * gets no later chance to save.
     *
     * @return true when it is safe to close
     */
    public static boolean confirmActiveExit() {
        if (active == null) return true;
        return active.confirmExit();
    }

    private boolean confirmExit() {
        boolean editorDirty = editorBufferIsDirty();
        boolean documentDirty = document != null && document.isModified();
        if (!editorDirty && !documentDirty) return true;
        String what = documentDirty && editorDirty ? "The form and the open editor have"
                : documentDirty ? "The form has" : "The open editor has";
        if (com.codename1.ui.Dialog.show("Unsaved changes",
                what + " changes you have not saved. Save before closing?", "Save", "Discard")) {
            if (documentDirty && !save()) {
                setStatus("Not closing: the save failed");
                return false;
            }
            if (editorDirty) {
                // The editor buffer is only reachable through its own Save action, so closing with
                // it unsaved would discard it however this exit was reached.
                setStatus("Save the open editor before closing");
                return false;
            }
        }
        return true;
    }
    public static void redoActiveEdit() { if (active != null) active.redo(); }
    public static void toggleActiveDarkMode() { if (active != null) active.toggleDarkMode(); }
    public static boolean isActiveDarkMode() { return active != null && active.darkMode; }
    public static String[] activeFormNames() {
        if (active == null) return new String[0];
        String[] names = new String[active.guiFiles.size()];
        for (int i = 0; i < names.length; i++) names[i] = active.relativeFormName(active.guiFiles.get(i));
        return names;
    }
    public static void openActiveForm(int index) {
        if (active != null && index >= 0 && index < active.guiFiles.size()) active.switchForm(active.guiFiles.get(index));
    }
}
