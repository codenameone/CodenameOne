/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.admin;

import com.codename1.appkit.Net;
import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PresetDto;
import com.codenameone.examples.plaza.feed.Network;
import com.codenameone.examples.plaza.feed.PostView;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Layouts;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// The network designer: an admin composes the network from a schema, sees
/// a live preview of the draft, and publishes it.
///
/// The settings are edited as a [NetworkDraft], a working copy, and nothing
/// reaches the server until Publish. The server checks them again and says what
/// is wrong in a sentence, which is shown above the button. A published version
/// is also what the app holds from then on, and every other app is told by a
/// live frame to read it again.
public final class NetworkForm {
    private interface Setter {
        void set(String value);
    }

    private interface IntSetter {
        void set(int value);
    }

    private interface BoolSetter {
        void set(boolean value);
    }

    private static final String[] RELATIONSHIPS = {"FOLLOW", "FRIEND", "OPEN"};
    private static final String[] RELATIONSHIP_NAMES = {"Follow", "Friends", "Open"};
    private static final String[] VISIBILITIES = {"PUBLIC", "FOLLOWERS", "FRIENDS"};
    private static final String[] VISIBILITY_NAMES = {"Public", "Followers", "Friends"};
    private static final String[] STYLES = {"SINGLE", "SET", "VOTE"};
    private static final String[] STYLE_NAMES = {"Single like", "A set", "Up and down"};
    private static final String[] COMMENTS = {"OFF", "FLAT", "THREADED"};
    private static final String[] COMMENT_NAMES = {"Off", "Flat", "Threaded"};
    private static final String[] LAYOUTS = {"LIST", "CARDS", "GRID", "MASONRY"};
    private static final String[] LAYOUT_NAMES = {"List", "Cards", "Grid", "Masonry"};
    private static final String[] ORDERINGS = {"LATEST", "TOP", "HOT"};
    private static final String[] ORDERING_NAMES = {"Latest", "Top", "Hot"};

    private final Panes panes;
    private final boolean wide = Layouts.wide();
    private final Container editor = Ui.page();
    private final Container previewHolder = new Container(new BorderLayout());
    private final SpanLabel error = Ui.text("", "WlError");
    private final Label published = new Label("", "WlMuted");
    private NetworkDraft draft;
    private List<PresetDto> presets = new ArrayList<PresetDto>();

    private NetworkForm(Panes panes) {
        this.panes = panes;
        error.setName("error");
        published.setName("published");
        published.setShouldLocalize(false);
        Container content = new Container(new BorderLayout());
        content.add(BorderLayout.CENTER, editor);
        if (wide) {
            Container side = new Container(new BorderLayout()) {
                @Override
                protected Dimension calcPreferredSize() {
                    Dimension size = super.calcPreferredSize();
                    size.setWidth(NetworkPreview.sideWidth());
                    return size;
                }
            };
            side.setUIID("WlPage");
            side.setScrollableY(true);
            side.add(BorderLayout.NORTH, Ui.label("Preview", "WlLabel"));
            side.add(BorderLayout.CENTER, previewHolder);
            content.add(BorderLayout.EAST, side);
        }
        panes.page("Network", "Network", content);
        Network.load(() -> {
            if (Network.get() == null) {
                editor.add(Ui.empty(FontImage.MATERIAL_CLOUD_OFF, "The network could not be read", null));
                panes.refresh();
                return;
            }
            draft = NetworkDraft.from(Network.get());
            Api.networkAdmin().presets(Net.to(found -> {
                presets = found;
                rebuild();
            }, (status, message) -> {
                Ui.fail(status, message);
                rebuild();
            }));
        });
    }

    /// @param previous where the back arrow of the designer leads
    static void show(Form previous) {
        new NetworkForm(Panes.phone(previous));
    }

    static void show(Panes panes) {
        new NetworkForm(panes);
    }

    private void rebuild() {
        editor.removeAll();
        Ui.section(editor, "Start from a preset");
        for (int iter = 0; iter < presets.size(); iter++) {
            final PresetDto preset = presets.get(iter);
            editor.add(Ui.tap(Ui.row(FontImage.MATERIAL_DASHBOARD, preset.name(),
                    preset.description(), null), "preset-" + preset.id(), e -> confirm(preset)));
        }
        identity();
        relationships();
        postTypes();
        interactions();
        feed();
        moderation();
        editor.add(error);
        published.setText(Lang.tr("Current version {0}", String.valueOf(draft.version)));
        editor.add(published);
        if (!wide) {
            editor.add(Ui.secondary("Preview", "preview", e -> panes.over("Preview", "Preview",
                    previewPage())));
        }
        editor.add(Ui.primary("Publish", "publish", e -> publish()));
        editor.add(Ui.secondary("Discard changes", "discard", e -> discard()));
        preview();
        panes.refresh();
    }

    private Container previewPage() {
        Container page = Ui.page();
        page.add(NetworkPreview.build(draft.toDto(), PostView.width()));
        return page;
    }

    /// Draws the preview again from the draft.
    private void preview() {
        if (!wide) {
            return;
        }
        previewHolder.removeAll();
        previewHolder.add(BorderLayout.CENTER, NetworkPreview.build(draft.toDto(),
                NetworkPreview.sideWidth() - CN.convertToPixels(6f)));
        previewHolder.revalidate();
    }

    private void confirm(final PresetDto preset) {
        Container page = Ui.page();
        page.add(Ui.text(Lang.tr("Replace the draft with {0}? What you changed is lost.",
                preset.name()), "WlText"));
        page.add(Ui.primary("Replace", "confirm", e -> {
            NetworkDraft fresh = NetworkDraft.from(preset.network());
            fresh.version = draft.version;
            fresh.preset = preset.id();
            draft = fresh;
            panes.back();
            rebuild();
        }));
        page.add(Ui.secondary("Cancel", "cancel", e -> panes.back()));
        panes.over("Start from a preset", "Confirm", page);
    }

    private void discard() {
        if (Network.get() != null) {
            draft = NetworkDraft.from(Network.get());
            error.setText("");
            rebuild();
        }
    }

    private void publish() {
        error.setText("");
        Api.networkAdmin().publish(draft.toDto(), Net.to(saved -> {
            Network.set(saved);
            draft = NetworkDraft.from(saved);
            published.setText(Lang.tr("Published version {0}", String.valueOf(saved.version())));
            panes.refresh();
        }, (status, message) -> {
            error.setText(Lang.tr(message));
            panes.refresh();
        }));
    }

    private void changed() {
        preview();
    }

    // The sections.

    private void identity() {
        Ui.section(editor, "Identity");
        text("Name", "net-name", draft.name, v -> draft.name = v);
        text("Tagline", "net-tagline", draft.tagline, v -> draft.tagline = v);
        color("Primary colour", "net-primary", draft.primaryColor, v -> draft.primaryColor = v);
        color("Accent colour", "net-accent", draft.accentColor, v -> draft.accentColor = v);
        number("Corner radius", "net-radius", draft.cornerRadius, v -> draft.cornerRadius = v);
    }

    private void relationships() {
        Ui.section(editor, "Relationships");
        editor.add(Ui.label("How people connect", "WlLabel"));
        editor.add(Ui.choice("relationship", RELATIONSHIP_NAMES, RELATIONSHIPS, draft.relationship,
                v -> chose(() -> draft.relationship = v)));
        toggle("Groups", "People can gather in groups", "net-groups", draft.groups,
                v -> chose(() -> draft.groups = v));
        if (draft.groups) {
            text("What a group is called", "net-groupNoun", draft.groupNoun, v -> draft.groupNoun = v);
        }
        editor.add(Ui.label("A new post is seen by", "WlLabel"));
        editor.add(Ui.choice("visibility", VISIBILITY_NAMES, VISIBILITIES, draft.defaultVisibility,
                v -> chose(() -> draft.defaultVisibility = v)));
        toggle("Choice of visibility", "The author picks who sees a post", "net-visibilityChoice",
                draft.visibilityChoice, v -> draft.visibilityChoice = v);
        number("Celebrity threshold (followers)", "net-celebrity", draft.celebrityThreshold,
                v -> draft.celebrityThreshold = v);
    }

    private void postTypes() {
        Ui.section(editor, "Post types");
        for (int iter = 0; iter < draft.postTypes.size(); iter++) {
            editor.add(typeEditor(iter));
        }
        editor.add(Ui.secondary("Add a post type", "type-add", e -> {
            NetworkDraft.TypeDraft type = new NetworkDraft.TypeDraft();
            type.id = "type" + (draft.postTypes.size() + 1);
            type.name = "New type";
            draft.postTypes.add(type);
            rebuild();
        }));
    }

    private Container typeEditor(final int index) {
        final NetworkDraft.TypeDraft type = draft.postTypes.get(index);
        final String prefix = "type-" + index + "-";
        Container card = Ui.card();
        Container bar = new Container(new BorderLayout());
        bar.add(BorderLayout.CENTER, Ui.plain(type.name, "WlRowTitle"));
        Container moves = new Container(new FlowLayout());
        moves.add(Ui.flat(FontImage.MATERIAL_ARROW_UPWARD, prefix + "up", e -> move(index, -1)));
        moves.add(Ui.flat(FontImage.MATERIAL_ARROW_DOWNWARD, prefix + "down", e -> move(index, 1)));
        moves.add(Ui.flat(FontImage.MATERIAL_DELETE, prefix + "remove", e -> {
            if (draft.postTypes.size() > 1) {
                draft.postTypes.remove(index);
                rebuild();
            }
        }));
        bar.add(BorderLayout.EAST, moves);
        card.add(bar);
        text(card, "Id", prefix + "id", type.id, v -> type.id = v);
        text(card, "Name", prefix + "name", type.name, v -> type.name = v);
        text(card, "Icon name", prefix + "icon", type.icon, v -> type.icon = v);
        toggle(card, "Title", null, prefix + "title", type.title, v -> type.title = v);
        toggle(card, "Text", null, prefix + "text", type.text, v -> type.text = v);
        toggle(card, "Link", null, prefix + "link", type.link, v -> type.link = v);
        toggle(card, "Tags", null, prefix + "tags", type.tags, v -> type.tags = v);
        toggle(card, "Video", null, prefix + "video", type.video, v -> type.video = v);
        toggle(card, "Needs a picture or video", null, prefix + "requireMedia", type.requireMedia,
                v -> type.requireMedia = v);
        toggle(card, "Staff only", "Only moderators and admins post it", prefix + "staffOnly",
                type.staffOnly, v -> type.staffOnly = v);
        number(card, "Longest text", prefix + "textMax", type.textMax, v -> type.textMax = v);
        number(card, "Pictures", prefix + "images", type.images, v -> type.images = v);
        return card;
    }

    private void move(int index, int by) {
        int to = index + by;
        if (to < 0 || to >= draft.postTypes.size()) {
            return;
        }
        NetworkDraft.TypeDraft type = draft.postTypes.remove(index);
        draft.postTypes.add(to, type);
        rebuild();
    }

    private void interactions() {
        Ui.section(editor, "Interactions");
        editor.add(Ui.label("Reactions", "WlLabel"));
        editor.add(Ui.choice("reactionStyle", STYLE_NAMES, STYLES, draft.reactionStyle,
                v -> chose(() -> draft.reactionStyle = v)));
        if ("SET".equals(draft.reactionStyle)) {
            text("Reactions, separated by commas", "net-reactions", draft.reactions,
                    v -> draft.reactions = v);
        } else if ("VOTE".equals(draft.reactionStyle)) {
            editor.add(Ui.text("Members vote up or down; the votes add to a score.", "WlMuted"));
        } else {
            editor.add(Ui.text("Members like a post.", "WlMuted"));
        }
        editor.add(Ui.label("Comments", "WlLabel"));
        editor.add(Ui.choice("comments", COMMENT_NAMES, COMMENTS, draft.comments,
                v -> chose(() -> draft.comments = v)));
        if ("THREADED".equals(draft.comments)) {
            number("Levels of replies", "net-depth", draft.commentDepth, v -> draft.commentDepth = v);
        }
        toggle("Reposts", "Members share a post to their followers", "net-reposts", draft.reposts,
                v -> chose(() -> draft.reposts = v));
        toggle("Saves", "Members keep posts to read later", "net-saves", draft.saves,
                v -> chose(() -> draft.saves = v));
    }

    private void feed() {
        Ui.section(editor, "Feed");
        editor.add(Ui.label("Layout", "WlLabel"));
        editor.add(Ui.choice("layout", LAYOUT_NAMES, LAYOUTS, draft.layout,
                v -> chose(() -> draft.layout = v), 2));
        editor.add(Ui.label("Ordering", "WlLabel"));
        editor.add(Ui.choice("ordering", ORDERING_NAMES, ORDERINGS, draft.ordering,
                v -> chose(() -> draft.ordering = v)));
        if ("TOP".equals(draft.ordering)) {
            number("Top window (hours)", "net-topWindow", draft.topWindowHours,
                    v -> draft.topWindowHours = v);
        } else if ("HOT".equals(draft.ordering)) {
            number("Hot half-life (hours)", "net-hotHalfLife", draft.hotHalfLifeHours,
                    v -> draft.hotHalfLifeHours = v);
        }
    }

    private void moderation() {
        Ui.section(editor, "Moderation");
        text("Report reasons, separated by commas", "net-reasons", draft.reportReasons,
                v -> draft.reportReasons = v);
        number("Reports that hide a post (0 never)", "net-autoHide", draft.autoHideReports,
                v -> draft.autoHideReports = v);
        text("Banned words, separated by commas", "net-banned", draft.bannedWords,
                v -> draft.bannedWords = v);
        toggle("Approve new accounts", "A moderator lets each new member in", "net-approve",
                draft.approveNewAccounts, v -> draft.approveNewAccounts = v);
        number("Posts per hour", "net-perHour", draft.postsPerHour, v -> draft.postsPerHour = v);
    }

    // The fields, each bound to the draft.

    /// A choice or a switch that decides which fields follow: the editor is
    /// drawn again.
    private void chose(Runnable set) {
        set.run();
        CN.callSerially(this::rebuild);
    }

    private void text(String caption, String name, String value, Setter setter) {
        text(editor, caption, name, value, setter);
    }

    private void text(Container to, String caption, String name, String value, Setter setter) {
        to.add(Ui.label(caption, "WlLabel"));
        to.add(field(name, value, TextArea.ANY, setter));
    }

    private TextField field(String name, String value, int constraint, final Setter setter) {
        final TextField field = new TextField(value == null ? "" : value, "", 24, constraint);
        field.setUIID("WlField");
        field.getHintLabel().setUIID("WlFieldHint");
        field.setName(name);
        field.addDataChangedListener((type, index) -> {
            setter.set(field.getText());
            changed();
        });
        return field;
    }

    private void number(String caption, String name, int value, IntSetter setter) {
        number(editor, caption, name, value, setter);
    }

    private void number(Container to, String caption, String name, int value, final IntSetter setter) {
        to.add(Ui.label(caption, "WlLabel"));
        to.add(field(name, String.valueOf(value), TextArea.NUMERIC, text -> setter.set(parse(text))));
    }

    /// A whole number from what was typed; 0 when it is not one.
    private static int parse(String text) {
        int out = 0;
        for (int iter = 0; iter < text.length() && iter < 9; iter++) {
            char c = text.charAt(iter);
            if (c < '0' || c > '9') {
                return 0;
            }
            out = out * 10 + (c - '0');
        }
        return out;
    }

    private void color(String caption, String name, String value, final Setter setter) {
        editor.add(Ui.label(caption, "WlLabel"));
        final Label swatch = new Label("      ", "WlLabel");
        swatch.setShouldLocalize(false);
        swatch.getAllStyles().setBgTransparency(255);
        swatch.getAllStyles().setBgColor(Network.color(value, 0xcccccc));
        Container line = new Container(new BorderLayout());
        line.add(BorderLayout.CENTER, field(name, value, TextArea.ANY, text -> {
            setter.set(text);
            swatch.getAllStyles().setBgColor(Network.color(text, 0xcccccc));
            swatch.repaint();
        }));
        line.add(BorderLayout.EAST, swatch);
        editor.add(line);
    }

    private void toggle(String title, String detail, String name, boolean value, BoolSetter setter) {
        toggle(editor, title, detail, name, value, setter);
    }

    private void toggle(Container to, String title, String detail, String name, boolean value,
            final BoolSetter setter) {
        to.add(Ui.row((char) 0, title, detail, Ui.toggle(name, value, on -> {
            setter.set(on);
            changed();
        })));
    }
}
