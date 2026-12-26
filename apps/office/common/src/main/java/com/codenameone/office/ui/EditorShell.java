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
package com.codenameone.office.ui;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.model.PartKind;
import java.util.List;

/// The frame around an editor: a top bar with the file's kind, title and save state, the
/// people editing, the assistant and Share; a row of tools; and a status bar.
public final class EditorShell {
    /// The host of a part edited from inside another document: the kind tile and Done
    /// both run `done`, and there is no title to rename, nothing to share.
    ///
    /// #### Parameters
    ///
    /// - `done`: keeps the changes and goes back
    ///
    /// #### Returns
    ///
    /// the host
    public static Host embedded(Runnable done) {
        return new EmbeddedHost(done);
    }

    private static final class EmbeddedHost implements Host {
        private final Runnable done;

        EmbeddedHost(Runnable done) {
            this.done = done;
        }

        @Override
        public void home() {
            done.run();
        }

        @Override
        public void rename(String title) {
            // the title is not editable here
        }

        @Override
        public void assistant() {
            // not offered here
        }

        @Override
        public void share() {
            // not offered here
        }

        @Override
        public void voice() {
            // not offered here
        }
    }

    /// What the shell's own controls do.
    public interface Host {
        /// Back to the file list.
        void home();

        /// The title was edited.
        ///
        /// #### Parameters
        ///
        /// - `title`: the new title
        void rename(String title);

        /// Moves the file into another folder under the same name, as the rename popover's
        /// Where pop-up does.
        ///
        /// #### Parameters
        ///
        /// - `folder`: the `file://` folder
        ///
        /// #### Returns
        ///
        /// null when it moved, else why not
        default String move(String folder) {
            return "This file cannot be moved.";
        }

        /// Opens the assistant.
        void assistant();

        /// Shares the file for live editing.
        void share();

        /// Listens for one spoken command.
        void voice();

        /// The open document's id on the server, which the label badge reads
        /// and sets; null for a document that is not on a server.
        default String serverId() {
            return null;
        }

        /// Whether the signed-in user owns the open server document, which decides
        /// (with being an administrator) whether the label picker is offered.
        default boolean ownsServerDocument() {
            return false;
        }
    }

    private final Container liveSlot = new Container(BoxLayout.xCenter());
    // the commands the person chose for the bar (right-click it to choose), see TopBarCommands
    private final Container quickSlot = new Container(BoxLayout.xCenter());
    private Container topBar;
    private final Label saveStatus = new Label("", "SaveStatus");
    private final Label statusLeft = new Label("", "StatusText");
    private final Button title;
    private final Host host;
    private Form form;
    private Container status;
    private String location;
    // the folder a file on the device is in, for the Where pop-up; null when it has none
    private String folder;
    // the name as last set: what the popover opens with even if the title's text is empty
    private String fileName;

    /// Builds the frame on a form whose center is the editor.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form, in a border layout
    /// - `kind`: the file's kind
    /// - `fileTitle`: its title
    /// - `editor`: the editor
    /// - `tools`: the tools, left to right
    /// - `host`: what the controls do
    public EditorShell(Form form, PartKind kind, String fileTitle, Component editor, List<Component> tools,
            final Host host) {
        form.getContentPane().setUIID("ContentPane");
        Button tile = new Button("", tileUiid(kind));
        tile.setName("topbar.home");
        tile.setMaterialIcon(kind.getIcon(), 4.2f);
        tile.setTooltip(kind.getAppName() + ": all files");
        tile.setAccessibilityText("All files");
        tile.addActionListener(e -> host.home());
        // The name is the window's title, as Keynote and Pages draw it: one line in the middle of
        // the bar, and a click on it opens the rename popover. It was an editable field once, and
        // a double click (the way a Mac user selects a word) wiped it.
        fileName = fileTitle;
        title = new Button(fileTitle, "DocTitle");
        title.setName("docTitle");
        title.setFocusable(false);
        // a name longer than the bar's room ends in "...": on a phone it was cut mid-letter
        title.setEndsWith3Points(true);
        title.setTooltip("Rename");
        title.setAccessibilityText("Rename " + fileTitle);
        title.addActionListener(e -> {
            PointerEvent pe = CN.getCurrentPointerEvent();
            if (pe.isSecondaryButton()) {
                // a right click is the context menu's, below; its release is not a rename
                return;
            }
            if (pe.isMetaDown()) {
                // Command-click: the folders the file is in, as a Mac document title lists them
                TitlePathMenu.show(title);
                return;
            }
            startRename();
        });
        // a right click (or a long press) on the name lists the same folders, and is the
        // name's own: the bar's Customize Toolbar menu stays with the rest of the bar
        title.addContextMenuListener(e -> {
            if (title.isEnabled() && TitlePathMenu.show(title)) {
                e.consume();
            }
        });
        // The form routes a right click to a context menu only inside its panes, and in the
        // title-bar mode the name is in the toolbar, outside them: the right click reached
        // nothing. So the form's own press is watched for one on the name.
        form.addPointerPressedListener(e -> {
            if (title.isEnabled() && title.getComponentForm() == form //NOPMD CompareObjectsWithEquals - the shown editor
                    && CN.getCurrentPointerEvent().isSecondaryButton()
                    && title.containsOrOwns(e.getX(), e.getY())) {
                TitlePathMenu.show(title);
            }
        });
        this.host = host;
        final boolean narrow = HomeScreen.isNarrow();
        Container titleBlock = BoxLayout.encloseXCenter(title, saveStatus);
        if (narrow) {
            // a phone's bar has room for the name and its icons only: "Saved to On this
            // device" was cut mid-word under the mic. The status keeps its text for
            // getSaveStatus, and a phone saves on its own, as Pages on an iPhone does
            saveStatus.setHidden(true);
            saveStatus.setVisible(false);
        }
        // a phone reaches all files through the side menu, so the title gets the tile's room
        Container west = narrow ? titleBlock : BoxLayout.encloseXCenter(tile);
        Container east;
        if (host instanceof EmbeddedHost) {
            // a part opened from inside a document: one way out, which keeps the changes
            title.setEnabled(false);
            tile.setTooltip("Back to the document");
            tile.setAccessibilityText("Back to the document");
            if (narrow) {
                Button done = Shell.button("Done", FontImage.MATERIAL_CHECK, "ShareButton", e -> host.home());
                east = BoxLayout.encloseXCenter(done);
            } else {
                // a desktop window leaves by File > Done, Escape or the kind tile, as a
                // Keynote window has no Done button of its own
                east = BoxLayout.encloseXCenter(new AppearanceToggle());
            }
        } else {
            Button ai = Shell.button("", FontImage.MATERIAL_AUTO_AWESOME, "BarIcon", e -> host.assistant());
            // an icon alone says nothing to a screen reader
            ai.setAccessibilityText("Assistant");
            ai.setName("topbar.assistant");
            ai.setTooltip("Assistant");
            Button share = narrow
                    ? Shell.tool(FontImage.MATERIAL_LOCK_OPEN, "Share", e -> host.share())
                    : Shell.button("Share", FontImage.MATERIAL_LOCK_OPEN, "ShareButton", e -> host.share());
            share.setName("topbar.share");
            if (narrow) {
                // a phone is held, not typed on: the mic runs one spoken command
                Button mic = Shell.button("", FontImage.MATERIAL_MIC, "BarIcon", e -> host.voice());
                mic.setAccessibilityText("Voice command");
                mic.setTooltip("Voice command");
                east = BoxLayout.encloseXCenter(quickSlot, liveSlot, mic, ai, share);
            } else {
                east = BoxLayout.encloseXCenter(quickSlot, liveSlot, new AppearanceToggle(), ai, share);
            }
        }
        Container top = new Container(new BorderLayout(), narrow ? "TopBarNarrow" : "TopBar");
        top.add(narrow ? BorderLayout.CENTER : BorderLayout.WEST, west);
        top.add(BorderLayout.EAST, east);
        topBar = top;
        if (!narrow) {
            // centred on the window while that leaves it clear of both sides, then slid into
            // the room between them, and only then cut short
            top.setLayout(new TitleLayout());
            top.add(BorderLayout.CENTER, titleBlock);
            Container brand = Branding.header();
            if (brand != null) {
                west.add(brand);
            }
        }

        // every editor but the drawing one (which carries its own tool bar) has a command bar
        Component bar = tools.size() == 1 ? tools.get(0) : new Container();
        Component center = editor;
        if (bar instanceof com.codenameone.office.commands.CommandBar) {
            Container withPanel = new Container(new BorderLayout());
            withPanel.add(BorderLayout.CENTER, editor);
            withPanel.add(BorderLayout.EAST, ((com.codenameone.office.commands.CommandBar) bar).getPanel());
            center = withPanel;
        }
        // The document has the first focus, never a toolbar button the keyboard can
        // now reach: the caret and the selection live in it.
        Component first = editor instanceof Container
                ? ((Container) editor).findFirstFocusable() : editor;
        if (first != null && first.isFocusable()) {
            form.setFocused(first);
        }

        Container status = new Container(new BorderLayout(), "StatusBar");
        status.add(BorderLayout.WEST, statusLeft);
        Label hint = new Label(kindHint(kind), "StatusText");
        String serverId = host.serverId();
        if (serverId != null && com.codenameone.office.server.OfficeServer.isSignedIn()) {
            // the sensitivity label of a server document; the server decides who may
            // change it (owner or administrator) and refuses everyone else
            status.add(BorderLayout.CENTER, statusBadge(com.codenameone.office.server.PrivacyUi.badge(serverId,
                    host.ownsServerDocument())));
        }
        // the zoom, at the right of the status bar as Pages puts it under the page; it zooms the
        // content and nothing else
        ZoomControl zoom = ZoomControl.find(editor);
        Component zoomButton = zoom == null ? null : zoom.button();
        if (!narrow) {
            status.add(BorderLayout.EAST, zoomButton == null ? hint
                    : BoxLayout.encloseX(hint, zoomButton));
        } else if (zoomButton != null) {
            status.add(BorderLayout.EAST, zoomButton);
        }

        // A Mac window in the custom title-bar mode has no title of its own: the toolbar is the
        // title bar, beside the traffic lights, and the file's name goes there once, as Keynote
        // and Pages draw it
        boolean titleBar = form.getToolbar() != null && form.getToolbar().isWindowTitleBar();
        if ((narrow || titleBar || !AppMenus.hasNativeMenuBar()) && form.getToolbar() != null) {
            // one bar wherever the form's bar shows (a phone, a tablet, a browser): the menu
            // button, then the file's name and actions, instead of the form's title repeating
            // the name above them
            // the header stretches across, not centred
            form.getToolbar().setTitleCentered(false);
            form.getToolbar().setTitleComponent(top);
            form.add(BorderLayout.NORTH, bar);
        } else if (host instanceof EmbeddedHost && !narrow) {
            // The window's own title bar names the part; a second row naming it again, with
            // nothing to rename and nothing to share, was the same name twice
            form.setTitle(fileTitle);
            form.add(BorderLayout.NORTH, bar);
        } else {
            form.add(BorderLayout.NORTH, BoxLayout.encloseY(top, bar));
        }
        form.add(BorderLayout.CENTER, center);
        form.add(BorderLayout.SOUTH, status);
        this.form = form;
        this.status = status;
    }

    /// Shows a banner above the status bar, in the layout rather than over the document, so
    /// it covers nothing; null takes it away.
    ///
    /// #### Parameters
    ///
    /// - `banner`: the banner, or null
    public void setBanner(Component banner) {
        Container holder = status.getParent();
        if (holder != null) {
            status.remove();
            if (holder != form.getContentPane()) { //NOPMD CompareObjectsWithEquals - the banner's box, not the pane
                holder.remove();
            }
        }
        if (banner == null) {
            form.add(BorderLayout.SOUTH, status);
        } else {
            form.add(BorderLayout.SOUTH, BoxLayout.encloseY(banner, status));
        }
        form.revalidate();
    }

    private static String tileUiid(PartKind kind) {
        switch (kind) {
            case SHEET:
                return "KindTileSheet";
            case DECK:
                return "KindTileDeck";
            case DRAWING:
                return "KindTileDrawing";
            default:
                return "KindTile";
        }
    }

    private static String kindHint(PartKind kind) {
        switch (kind) {
            case SHEET:
                return "Type = to start a formula";
            case DECK:
                return "Double-click text to edit it";
            case DRAWING:
                return "Pick a tool above to draw";
            default:
                // a standing tip, true with or without a selection: "Select text to format
                // it" read as an instruction still to follow while text was selected
                return "The tools above format the selected text";
        }
    }

    /// Where the people editing and the connection state go.
    ///
    /// #### Returns
    ///
    /// the slot
    public Container getLiveSlot() {
        return liveSlot;
    }

    /// Where the commands the person chose for the bar go.
    ///
    /// #### Returns
    ///
    /// the slot
    public Container getQuickSlot() {
        return quickSlot;
    }

    /// Runs `r` on a right click (or a long press) on the top bar, as a Mac title bar
    /// offers Customize Toolbar.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `r`: what to run
    public void onBarContextMenu(Form form, final Runnable r) {
        form.addLongPressListener(e -> {
            if (topBar != null && topBar.isVisible() && topBar.getParent() != null
                    && topBar.containsOrOwns(e.getX(), e.getY())
                    // the name has its own menu, the folders the file is in
                    && !title.containsOrOwns(e.getX(), e.getY())) {
                e.consume();
                r.run();
            }
        });
    }

    /// Shows whether the file is saved.
    ///
    /// #### Parameters
    ///
    /// - `text`: the state
    public void setSaveStatus(String text) {
        // after the name, as a Mac window title reads: "Plans \u2014 Edited"
        String shown = text.length() == 0 ? "" : "\u2014 " + text;
        if (!shown.equals(saveStatus.getText())) {
            saveStatus.setText(shown);
            // the bar, not the title block: a block's own pass keeps the width the bar gave it,
            // which held no room for the status, so "Edited" was set and laid out at no size
            Container bar = topBar != null ? topBar : saveStatus.getParent();
            bar.revalidateLater();
        }
    }

    /// Shows the content's status: pages and words, the slide, the cell.
    ///
    /// #### Parameters
    ///
    /// - `text`: the status
    public void setStatus(String text) {
        if (!text.equals(statusLeft.getText())) {
            statusLeft.setText(text);
            statusLeft.getParent().revalidateLater();
        }
    }

    /// The title as edited.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        String t = title.getText() == null ? "" : title.getText().trim();
        return t.length() > 0 || fileName == null ? t : fileName.trim();
    }

    /// Says which folder a file on the device is in, which makes the rename popover's Where
    /// a pop-up that moves it.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the `file://` folder, or null when the file cannot be moved
    public void setFolder(String folder) {
        this.folder = folder;
    }

    /// Marks the file as another suite's in the title bar, beside its name: "Google Docs"
    /// for a Google Docs file edited here and saved back into Google.
    ///
    /// #### Parameters
    ///
    /// - `suite`: the product's name, or null for none
    public void setBadge(String suite) {
        if (badge != null) {
            badge.remove();
            badge = null;
        }
        if (suite != null) {
            badge = new Label(suite, "CloudBadge");
            badge.setName("docBadge");
            Container block = saveStatus.getParent();
            if (block != null) {
                block.addComponent(block.getComponentIndex(saveStatus), badge);
                block.revalidateLater();
            }
        }
    }

    private Label badge;

    /// Says where the file is, for the rename popover's Where row.
    ///
    /// #### Parameters
    ///
    /// - `where`: the folder or storage, or null when it has no place yet
    public void setLocation(String where) {
        location = where;
    }

    /// Opens the rename popover under the name, as File > Rename does.
    public void startRename() {
        if (!title.isEnabled() || title.getComponentForm() == null) {
            return;
        }
        RenamePopover.show(title, getTitle(), location, folder, name -> rename(name),
                folder == null ? null : f -> host.move(f));
    }

    /// Renames the file, as the rename popover's Done does.
    ///
    /// #### Parameters
    ///
    /// - `name`: the new name
    public void rename(String name) {
        setTitle(name);
        host.rename(name);
    }

    /// The sensitivity label's place in the status bar: as wide as its word, after the status
    /// at the left. Put in the bar's centre slot directly, "Internal" stretched across it.
    ///
    /// #### Parameters
    ///
    /// - `badge`: the label's button
    ///
    /// #### Returns
    ///
    /// what the status bar holds
    static Container statusBadge(Component badge) {
        return FlowLayout.encloseIn(badge);
    }

    /// Shows a new name in the title area.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    public void setTitle(String name) {
        fileName = name;
        title.setText(name);
        title.setAccessibilityText("Rename " + name);
        if (title.getParent() != null) {
            title.getParent().revalidateLater();
        }
    }

    /// The top bar's layout: the title centred on the window as Pages centres it, unless that
    /// puts it under the buttons of the wider side. Centred absolutely it ran under the
    /// appearance buttons and was cut off there while the left side still had room.
    static final class TitleLayout extends BorderLayout {
        TitleLayout() {
            setCenterBehavior(CENTER_BEHAVIOR_CENTER_ABSOLUTE);
        }

        @Override
        public void layoutContainer(Container parent) {
            super.layoutContainer(parent);
            Component title = getCenter();
            if (title == null) {
                return;
            }
            Component w = getWest();
            Component e = getEast();
            int left = parent.getStyle().getPaddingLeftNoRTL()
                    + (w == null ? 0 : w.getX() + w.getWidth() + w.getStyle().getMarginRightNoRTL()
                    - parent.getStyle().getPaddingLeftNoRTL());
            int right = e == null ? parent.getLayoutWidth() - parent.getStyle().getPaddingRightNoRTL()
                    : e.getX() - e.getStyle().getMarginLeftNoRTL();
            int room = Math.max(0, right - left);
            int want = Math.min(title.getPreferredW(), room);
            int x = (parent.getLayoutWidth() - want) / 2;
            x = Math.max(left, Math.min(x, right - want));
            title.setX(x);
            title.setWidth(want);
        }
    }
}
