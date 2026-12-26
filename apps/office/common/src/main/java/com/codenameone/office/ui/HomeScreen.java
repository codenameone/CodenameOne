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
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import java.util.ArrayList;
import java.util.List;

/// The home screen: places on the left, new files and recent files on the right.
public final class HomeScreen {
    /// What the home screen asks of the application.
    public interface Host {
        /// Starts a new file.
        ///
        /// #### Parameters
        ///
        /// - `kind`: what to make
        void create(PartKind kind);

        /// Opens a listed file.
        ///
        /// #### Parameters
        ///
        /// - `entry`: the file
        void open(FileEntry entry);

        /// Switches to another place.
        ///
        /// #### Parameters
        ///
        /// - `key`: `local`, `server`, `google` or `microsoft`
        void useStorage(String key);

        /// Opens or imports a file from the device: an Office file, or a Word, Excel,
        /// PowerPoint, OpenDocument, Keynote, text or graphics file.
        void openFile();

        /// Searches the text of the files on this device, privately.
        ///
        /// #### Parameters
        ///
        /// - `query`: what was typed
        default void searchContents(String query) {
        }

        /// Deletes a listed file. On an Office server that moves it to the trash.
        ///
        /// #### Parameters
        ///
        /// - `entry`: the file
        default void delete(FileEntry entry) {
        }

        /// Whether the place being shown keeps a trash [#showTrash()] can open.
        ///
        /// #### Returns
        ///
        /// true for an Office server
        default boolean hasTrash() {
            return false;
        }

        /// Shows the trash of the place being shown.
        default void showTrash() {
        }

        /// Lists the place being shown again, after listing it failed.
        default void retry() {
        }

        /// Who this device is signed in to its server as: shown at the top of the places, so
        /// a person can always tell whether their files sync and others see them work.
        ///
        /// #### Returns
        ///
        /// the account, or `null` when not signed in
        default String signedInAs() {
            return null;
        }

        /// The account row was chosen: signed out it signs in or opens an account, signed in
        /// it shows the account and the way to sign out.
        default void account() {
        }
    }

    /// One place in the sidebar.
    public static final class Place {
        final String key;
        final String label;
        final char icon;
        // listed under Locations, the accounts in other services, rather than under Places
        boolean location;

        /// A place.
        ///
        /// #### Parameters
        ///
        /// - `key`: what `Host.useStorage` receives
        ///
        /// - `label`: the name shown
        ///
        /// - `icon`: a material icon
        public Place(String key, String label, char icon) {
            this.key = key;
            this.label = label;
            this.icon = icon;
        }

        /// Lists the place under Locations, with the accounts in other services.
        ///
        /// #### Returns
        ///
        /// this place
        public Place location() {
            location = true;
            return this;
        }

        /// What `Host.useStorage` receives for this place.
        ///
        /// #### Returns
        ///
        /// the key
        public String getKey() {
            return key;
        }
    }

    private HomeScreen() {
    }

    /// The files most recently changed first. The server lists documents in the order they
    /// were made, so Recent put the file just made below the fold.
    ///
    /// #### Parameters
    ///
    /// - `files`: the files, or null
    ///
    /// #### Returns
    ///
    /// a sorted copy, or null
    static List<FileEntry> newestFirst(List<FileEntry> files) {
        if (files == null) {
            return null;
        }
        List<FileEntry> out = new ArrayList<FileEntry>(files);
        // stable: files changed at the same moment keep the order they were listed in
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.getModified(), a.getModified()));
        return out;
    }

    /// Fills a form with the home screen.
    ///
    /// #### Parameters
    ///
    /// - `f`: a form with a border layout
    ///
    /// - `host`: the application
    ///
    /// - `places`: the places to offer, in order
    ///
    /// - `current`: the key of the place being shown
    ///
    /// - `placeName`: its name
    ///
    /// - `files`: its files in any order, or null when they could not be listed; they are
    ///   shown most recently changed first
    ///
    /// - `error`: why they could not be listed, or null
    public static void build(Form f, final Host host, List<Place> places, String current, String placeName,
            List<FileEntry> files, String error) {
        f.setUIID("Form");
        f.getContentPane().setUIID("ContentPane");
        files = newestFirst(files);
        boolean narrow = isNarrow();
        // In a side menu the places are followed by the application menu, Settings among its
        // entries: a Settings row of their own showed Settings twice in the one list
        Container side = sidebar(host, places, current, !(narrow && AppMenus.inSideMenu()));
        if (narrow) {
            // a phone has no room beside the files: the places are the side menu, behind the
            // toolbar's menu button, the way a phone app keeps its navigation
            side.setUIID("SidebarInMenu");
            f.getToolbar().addComponentToSideMenu(side);
            if (com.codenameone.office.OfficeVersion.BETA) {
                // the title is the only place a phone names the app, so the badge rides on it
                Container title = new Container(new FlowLayout(Component.CENTER, Component.CENTER, true));
                title.add(Shell.label(f.getTitle() == null ? "Quantum Office" : f.getTitle(), "Title"));
                title.add(betaBadge());
                f.getToolbar().setTitleComponent(title);
            }
        } else {
            f.add(BorderLayout.WEST, side);
        }

        Container main = new Container(BoxLayout.y(), "HomeMain");
        main.setScrollableY(true);
        if (narrow) {
            // a phone scrolls by touch and shows no bar, and has no width to spare on a
            // desktop gutter
            main.setScrollVisible(false);
            main.setUIID("HomeMainNarrow");
        }
        final TextField search = new TextField("", "Search files", 30, TextField.ANY);
        search.setUIID("SearchInput");
        // typing filters the names below; Enter searches inside the files, on the device
        search.setDoneListener(e -> {
            if (search.getText().trim().length() > 0) {
                host.searchContents(search.getText());
            }
        });
        Label glass = new Label("", "SearchIcon");
        glass.setMaterialIcon(FontImage.MATERIAL_SEARCH, 3.6f);
        Container pill = new Container(new BorderLayout(), "SearchField");
        pill.add(BorderLayout.WEST, glass);
        pill.add(BorderLayout.CENTER, search);
        if (!narrow) {
            pill.setPreferredW(Shell.mm(110));
        }
        Container top = new Container(new BorderLayout(), "HomeTop");
        if (narrow) {
            top.add(BorderLayout.CENTER, pill);
        } else {
            // the search takes the room the quick Light / Dark / Automatic switch leaves at the
            // right; a fixed-width search on the west side ran under the switch
            top.add(BorderLayout.CENTER, pill);
            top.add(BorderLayout.EAST, new AppearanceToggle());
        }
        if (!narrow && f.getToolbar() != null
                && (!AppMenus.hasNativeMenuBar() || f.getToolbar().isWindowTitleBar())) {
            // where the form's bar shows (a browser, a tablet) the search is that bar, beside
            // its menu button, instead of a bar that only repeats the sidebar's name
            top.setUIID("HomeTopBar");
            // the header stretches across, not centred
            f.getToolbar().setTitleCentered(false);
            f.getToolbar().setTitleComponent(top);
        } else {
            main.add(top);
        }

        main.add(Shell.label(placeName, "PageHeading"));
        main.add(wrapping("Start something new, or pick up where you left off.", "PageSubheading"));

        main.add(Shell.label("Start new", "SectionHeading"));
        Container templates = new Container(narrow
                ? new com.codename1.ui.layouts.GridLayout((PartKind.values().length + 1) / 2, 2)
                : new com.codename1.ui.layouts.GridLayout(1, PartKind.values().length));
        if (!narrow && templateColumns(side) < PartKind.values().length) {
            // a portrait tablet: four cards across would clip "Presentation"; two rows of two
            templates.setLayout(new com.codename1.ui.layouts.GridLayout((PartKind.values().length + 1) / 2, 2));
        }
        for (final PartKind k : PartKind.values()) {
            templates.add(templateCard(k, () -> host.create(k)));
        }
        main.add(templates);

        main.add(Shell.label("Recent", "SectionHeading"));
        if (host.hasTrash()) {
            Button trash = Shell.button("Trash", FontImage.MATERIAL_DELETE, "SectionAction", ev -> host.showTrash());
            trash.setName("trash");
            main.add(FlowLayout.encloseIn(trash));
        }
        final Container recent = new Container(new FlowLayout());
        final List<Component> cards = new ArrayList<Component>();
        final List<String> titles = new ArrayList<String>();
        if (files == null || files.isEmpty()) {
            // a message, not a card: as wide as the template row above it
            recent.setLayout(BoxLayout.y());
        }
        if (files == null) {
            // the explanation says what to check; the button is the next step
            Button again = Shell.button("Try again", FontImage.MATERIAL_REFRESH, "SectionAction",
                    ev -> host.retry());
            again.setName("retryList");
            recent.add(empty("Cannot list files", error == null ? "" : error, FlowLayout.encloseCenter(again)));
        } else if (files.isEmpty()) {
            Button open = Shell.button("Open a file", FontImage.MATERIAL_FOLDER_OPEN, "SectionAction",
                    ev -> host.openFile());
            recent.add(empty("No files here yet",
                    "Start one above, or open a Word, Excel, PowerPoint or OpenDocument file you have.",
                    FlowLayout.encloseCenter(open)));
        } else {
            long now = System.currentTimeMillis();
            for (final FileEntry fe : files) {
                boolean ambiguous = false;
                for (FileEntry other : files) {
                    if (other == fe) { // NOPMD CompareObjectsWithEquals - the same entry, not an equal one
                        continue;
                    }
                    if (other.getTitle() != null && other.getTitle().equalsIgnoreCase(fe.getTitle())) {
                        ambiguous = true;
                        break;
                    }
                }
                Button delete = new Button("", "CardMeta");
                delete.setMaterialIcon(FontImage.MATERIAL_DELETE, 3.4f);
                delete.setName("delete-" + fe.getId());
                delete.setAccessibilityText("Delete " + fe.getTitle());
                delete.addActionListener(ev -> host.delete(fe));
                Component card = withDelete(fileCard(fe, now, ambiguous, () -> host.open(fe)), delete);
                cards.add(card);
                titles.add(fe.getTitle() == null ? "" : fe.getTitle());
                recent.add(card);
            }
        }
        main.add(recent);
        search.addDataChangedListener((type, index) -> {
            String q = search.getText().trim();
            for (int i = 0; i < cards.size(); i++) {
                boolean show = q.length() == 0 || containsIgnoreCase(titles.get(i), q);
                cards.get(i).setHidden(!show);
                cards.get(i).setVisible(show);
            }
            recent.revalidate();
        });
        f.add(BorderLayout.CENTER, main);
    }

    // text that wraps at a narrow width instead of being cut off at the card's edge
    private static Component wrapping(String text, String uiid) {
        com.codename1.components.SpanLabel l = new com.codename1.components.SpanLabel(text);
        l.setUIID("Container");
        l.setTextUIID(uiid);
        return l;
    }

    /// The "Beta" mark shown beside the app's name while OfficeVersion.BETA is set.
    static Label betaBadge() {
        Label beta = new Label("Beta", "BetaBadge");
        beta.setName("BetaBadge");
        beta.setTooltip("Quantum Office is in public beta: tell us what breaks from Help > Contact Us");
        return beta;
    }

    /// Whether the screen is phone width: too narrow for a sidebar beside the content.
    ///
    /// #### Returns
    ///
    /// true below 120 millimetres
    public static boolean isNarrow() {
        return com.codename1.ui.CN.getDisplayWidth() < Shell.mm(120);
    }

    // equalsIgnoreCase at each offset: locale independent, unlike toLowerCase
    static boolean containsIgnoreCase(String text, String part) {
        int n = part.length();
        for (int i = 0; i + n <= text.length(); i++) {
            if (text.regionMatches(true, i, part, 0, n)) {
                return true;
            }
        }
        return false;
    }

    private static Container sidebar(final Host host, List<Place> places, String current, boolean settingsRow) {
        Container side = new Container(new BorderLayout(), "Sidebar");
        Container topPart = new Container(BoxLayout.y());
        Label mark = new Label("", "BrandMark");
        mark.setMaterialIcon(FontImage.MATERIAL_AUTO_AWESOME_MOSAIC, 3.6f);
        // a row of its own: laid out at the tile's own square size (a box row stretched it to
        // the label's height) and spaced from the button by the row's margin. The name is
        // centred on the tile by the row: without vAlignByRow a flow layout centres its block
        // of rows in the container and leaves each one top aligned in its row, so the name
        // sat level with the tile's top edge
        Container brand = new Container(new FlowLayout(Component.LEFT, Component.CENTER, true), "BrandRow");
        brand.add(mark);
        brand.add(Shell.label("Quantum Office", "Brand"));
        if (com.codenameone.office.OfficeVersion.BETA) {
            brand.add(betaBadge());
        }
        topPart.add(brand);
        topPart.add(accountRow(host));
        Button openFile = Shell.button("Open a file", FontImage.MATERIAL_FOLDER_OPEN, "NewButton",
                e -> host.openFile());
        openFile.setTooltip("Open or import a Word, Excel, PowerPoint or other file");
        topPart.add(openFile);
        topPart.add(Shell.label("Places", "NavHeading"));
        boolean locations = false;
        for (final Place p : places) {
            if (p.location && !locations) {
                // Google Drive, OneDrive and Add Account: where a person looks for their files
                // in another service
                locations = true;
                topPart.add(Shell.label("Locations", "NavHeading"));
            }
            String uiid = p.key.equals(current) ? "NavItemSelected" : "NavItem";
            Button b = Shell.button(p.label, p.icon, uiid, e -> host.useStorage(p.key));
            b.setName("place." + p.key);
            topPart.add(b);
        }
        // the places scroll: a phone on its side is shorter than the list, and at the top of a
        // border layout the last places were laid out with no height at all
        topPart.setScrollableY(true);
        topPart.setScrollVisible(false);
        side.add(BorderLayout.CENTER, topPart);

        // Light, Dark and Automatic live in Settings, Appearance, as Pages and Keynote leave the
        // look to the system's setting rather than a switch in the window; this row reaches
        // Settings where there is no application menu (a phone, a tablet, a browser)
        if (settingsRow) {
            Button settings = Shell.button("Settings", FontImage.MATERIAL_SETTINGS, "NavItem",
                    e -> OfficePreferences.show(com.codename1.ui.Display.getInstance().getCurrent()));
            settings.setName("home.settings");
            side.add(BorderLayout.SOUTH, settings);
        }
        side.setPreferredW(Shell.mm(44));
        return side;
    }

    // Who you are, always in view. Working on this device needs no account; keeping files in
    // sync and editing together does, so signed out the row says how to get one, and signed in
    // it names the account the server knows this device by.
    static Button accountRow(final Host host) {
        String who = host.signedInAs();
        // short, in a sidebar 44mm wide: "Sign in or create account" was clipped mid-word on
        // an iPad, and so is a long address, which ends in an ellipsis instead. The full
        // sentence is in the tooltip and what a screen reader hears
        Button b = Shell.button(who == null ? "Sign in" : who,
                FontImage.MATERIAL_ACCOUNT_CIRCLE, "NavItem", e -> host.account());
        b.setEndsWith3Points(true);
        b.setName("home.account");
        String says = who == null
                ? "Sign in or create an account to sync your files and edit with others"
                : "Signed in as " + who + ". Account and sign out";
        b.setAccessibilityText(says);
        b.setTooltip(says);
        return b;
    }

    private static Component templateCard(PartKind k, final Runnable action) {
        // an empty, visible lead: the whole card is the button, and screen readers and
        // automation find it under the card's name
        Button lead = new KeyButton("", "Container");
        lead.setUIID("Container");
        lead.setAccessibilityText("New " + k.getLabel());
        lead.addActionListener(e -> action.run());
        Container card = new Container(BoxLayout.y(), "TemplateCard");
        card.add(new KindArt(k, 30, 19));
        card.add(Shell.label(k.getAppName(), "CardTitle"));
        card.add(wrapping(hint(k), "CardMeta"));
        card.add(lead);
        card.setLeadComponent(lead);
        return card;
    }

    // how many template cards fit across beside the sidebar, each as wide as its longest title
    private static int templateColumns(Container side) {
        com.codename1.ui.Font f = com.codename1.ui.plaf.UIManager.getInstance()
                .getComponentStyle("CardTitle").getFont();
        int widest = 0;
        for (PartKind k : PartKind.values()) {
            widest = Math.max(widest, f.stringWidth(k.getAppName()));
        }
        // card padding and border, the gap between cards and the page's own margins
        int card = widest + Shell.mm(12);
        int room = com.codename1.ui.CN.getDisplayWidth() - side.getPreferredW() - Shell.mm(20);
        return Math.max(1, room / card);
    }

    private static String hint(PartKind k) {
        switch (k) {
            case SHEET:
                return "Numbers and charts";
            case DECK:
                return "Slides to present";
            case DRAWING:
                return "Shapes, diagrams";
            default:
                return "Reports and notes";
        }
    }

    /// A file card with its delete button laid over the card's bottom right corner,
    /// inside the card's outline. A sibling over the card rather than a child of it: the
    /// card's lead component takes every press inside the card, so a child button would
    /// open the file instead of deleting it.
    ///
    /// #### Parameters
    ///
    /// - `fileCard`: the card
    ///
    /// - `delete`: the delete button
    ///
    /// #### Returns
    ///
    /// the two, layered
    static Container withDelete(Component fileCard, Component delete) {
        LayeredLayout layers = new LayeredLayout();
        Container c = new Container(layers);
        c.add(fileCard);
        c.add(delete);
        // The card UIID carries the gap between cards as a margin (FileCard: 0 3mm 3mm 0).
        // Inside a LayeredLayout that margin sits between the card and the layer bounds, so an
        // icon pinned to the layer's bottom right landed in the gap, below the card. The gap
        // moves to the wrapper and the card fills it, so the corner is the card's own.
        com.codename1.ui.plaf.Style cs = fileCard.getUnselectedStyle();
        c.getAllStyles().setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
        c.getAllStyles().setMargin(cs.getMarginTop(), cs.getMarginBottom(),
                cs.getMarginLeftNoRTL(), cs.getMarginRightNoRTL());
        fileCard.getAllStyles().setMargin(0, 0, 0, 0);
        // pinned to the bottom right at its own size, so it covers nothing else of the card
        layers.setInsets(delete, "auto 0 0 auto");
        // and the name and meta stop short of it, ending in "..." rather than under the icon
        if (fileCard instanceof Container) {
            Component info = infoOf((Container) fileCard);
            if (info != null) {
                com.codename1.ui.plaf.Style is = info.getAllStyles();
                is.setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
                is.setPaddingRight(info.getStyle().getPaddingRightNoRTL() + delete.getPreferredW());
            }
        }
        return c;
    }

    private static Component infoOf(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if ("FileCardInfo".equals(k.getUIID())) {
                return k;
            }
        }
        return null;
    }

    /// The name a card shows. Two files of one name (a `.key` and a `.pptx` saved side by
    /// side) would read as two identical cards, so then the name carries its extension, as
    /// Finder and Keynote's file list show it.
    ///
    /// #### Parameters
    ///
    /// - `fe`: the file
    ///
    /// - `ambiguous`: whether another listed file has the same name
    ///
    /// #### Returns
    ///
    /// the name to show
    static String cardTitle(FileEntry fe, boolean ambiguous) {
        String t = fe.getTitle() == null ? "" : fe.getTitle();
        String ext = fe.getFormat();
        return ambiguous && ext != null && ext.length() > 0 ? t + "." + ext : t;
    }

    /// The line under a card's name: when it was really edited, or else when it was opened
    /// here -- opening is never an edit -- and, for two files of one name, the folder that
    /// holds it.
    ///
    /// #### Parameters
    ///
    /// - `fe`: the file
    ///
    /// - `now`: the current time
    ///
    /// - `ambiguous`: whether another listed file has the same name
    ///
    /// #### Returns
    ///
    /// the line
    static String cardMeta(FileEntry fe, long now, boolean ambiguous) {
        String when = fe.getModified() > 0 || fe.getOpened() <= 0 ? Shell.ago("Edited", fe.getModified(), now)
                : Shell.ago("Opened", fe.getOpened(), now);
        String where = fe.getLocation();
        if (fe.isFolderNamed() && where != null) {
            // a Drive listing is a flat list of the whole Drive, so every card names its
            // folder, first: a card is narrow, and the kind is in its icon and tooltip
            return join("In " + where, when);
        }
        if (fe.getNativeSuite() != null) {
            when = join(suiteKind(fe), when);
        }
        return ambiguous && where != null ? join(when, "in " + where) : when;
    }

    // a card's parts, without a separator next to one that is empty (an unknown time)
    private static String join(String a, String b) {
        if (a.length() == 0) {
            return b.length() == 0 ? "" : Character.toUpperCase(b.charAt(0)) + b.substring(1);
        }
        return b.length() == 0 ? a : a + " - " + b;
    }

    // "Google Docs", "Google Sheets" or "Google Slides": the kind as the service names it
    static String suiteKind(FileEntry fe) {
        String f = fe.getFormat();
        if ("Google".equals(fe.getNativeSuite()) && f != null) {
            if ("docx".equalsIgnoreCase(f)) {
                return "Google Docs";
            }
            if ("xlsx".equalsIgnoreCase(f)) {
                return "Google Sheets";
            }
            if ("pptx".equalsIgnoreCase(f)) {
                return "Google Slides";
            }
        }
        return fe.getNativeSuite() + " file";
    }

    private static Component fileCard(FileEntry fe, long now, boolean ambiguous, final Runnable action) {
        Button lead = new KeyButton("", "Container");
        lead.setUIID("Container");
        lead.setName("file-" + fe.getId());
        String shown = cardTitle(fe, ambiguous);
        lead.setAccessibilityText(shown);
        if (fe.getLocation() != null) {
            // the full place on hover, as Finder shows it
            lead.setTooltip(fe.isFolderNamed() ? fe.getLocation() : fe.getId());
        }
        lead.addActionListener(e -> action.run());
        Container card = new Container(BoxLayout.y(), "FileCard");
        // a file whose kind this device has not learned yet says nothing rather than "document"
        PartKind kind = fe.getKind();
        Component picture = null;
        if (fe.getThumbnail() != null) {
            try {
                EncodedImage img = EncodedImage.create(fe.getThumbnail());
                int w = Shell.mm(40);
                int h = Shell.mm(25);
                Label l = new Label(img.fill(w, h), "Container");
                picture = l;
            } catch (RuntimeException badImage) {
                picture = null;
            }
        }
        if (picture == null) {
            picture = new KindArt(kind, 40, 25);
        }
        card.add(picture);
        Container info = new Container(new BorderLayout(), "FileCardInfo");
        Label icon = new Label("", "CardMeta");
        icon.setMaterialIcon(kind == null ? FontImage.MATERIAL_INSERT_DRIVE_FILE : kind.getIcon(), 3.4f);
        icon.getAllStyles().setFgColor(KindArt.colorOf(kind));
        Container text = BoxLayout.encloseY(Shell.label(shown, "CardTitle"),
                Shell.label(cardMeta(fe, now, ambiguous), "CardMeta"));
        info.add(BorderLayout.WEST, icon);
        info.add(BorderLayout.CENTER, text);
        card.add(info);
        card.add(lead);
        card.setLeadComponent(lead);
        card.setPreferredW(Shell.mm(40) + 2);
        return card;
    }

    private static Container empty(String title, String body, Component action) {
        // never wider than the page: measured wider, the text reads as one line and the
        // lines it really wraps to push the action out of the box
        int width = Math.min(Shell.mm(150), com.codename1.ui.CN.getDisplayWidth() - Shell.mm(70));
        Container c = new Container(BoxLayout.y(), "EmptyState");
        c.add(Shell.label(title, "EmptyTitle"));
        // wraps: a tablet's empty state is narrower than the sentence
        com.codename1.components.SpanLabel b = new com.codename1.components.SpanLabel(body);
        b.setUIID("Container");
        b.setTextUIID("CardMeta");
        b.setTextBlockAlign(Component.CENTER);
        b.getTextAllStyles().setAlignment(Component.CENTER);
        // measured at the box's own width, so its height is the lines it really shows
        b.setPreferredW(width - c.getStyle().getHorizontalPadding());
        c.add(b);
        if (action != null) {
            c.add(action);
        }
        // the width is fixed, the height is not: setPreferredW would freeze the height measured
        // now, and on the web the font arrives later -- the sentence re-wrapped to more lines and
        // the box, still its old height, left the Open a file button one pixel
        Container wrap = new FixedWidth(width);
        wrap.add(c);
        return wrap;
    }

    /// A box as wide as it is told, and as tall as what it holds at the time it is laid out.
    private static final class FixedWidth extends Container {
        private final int width;

        FixedWidth(int width) {
            super(new LayeredLayout());
            this.width = width;
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(width, super.calcPreferredSize().getHeight());
        }
    }
}
