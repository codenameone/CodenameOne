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
package com.codenameone.examples.plaza.feed;

import com.codename1.appkit.Net;
import com.codename1.components.Avatar;
import com.codename1.components.ScaleImageLabel;
import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.URLImage;
import com.codename1.ui.util.UITimer;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.ReportDto;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.net.Session;
import com.codenameone.examples.plaza.ui.Burst;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Layouts;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// One post, drawn from the parts its type has: who said it and when, a title,
/// the text with its tags and mentions, a link, pictures or a video, and a bar
/// of reactions, answers, reposts and saves as the network's settings allow.
public final class PostView extends Container {
    /// How much of a post is shown.
    public enum Mode { ROW, CARD, DETAIL }

    /// What the post's owner screen does when the post goes away.
    public interface Host {
        void removed(String id);
    }

    private static final int EXCERPT = 280;
    private static final int TILE_EXCERPT = 90;

    private final PostDto post;
    private final Mode mode;
    private final Host host;
    private final Container bar = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
    private final NetworkDto settings;

    /// @param width the width, in pixels, a picture may have
    public PostView(PostDto post, Mode mode, int width, Host host) {
        this(post, mode, width, host, null);
    }

    /// The same, drawn from `settings` and not from the ones the app holds: the
    /// network designer's preview of a draft.
    public PostView(PostDto post, Mode mode, int width, Host host, NetworkDto settings) {
        super(BoxLayout.y());
        this.post = post;
        this.mode = mode;
        this.host = host;
        this.settings = settings;
        // A narrow card is a tile on a pin board wall: the picture leads and
        // the words are a short caption under it, in a smaller face. At full
        // size they broke a word a line beside a column of padding.
        tile = mode == Mode.CARD && width <= CN.convertToPixels(40f);
        setUIID(tile ? "PzTile" : mode == Mode.CARD ? "PzPostCard" : "PzPost");
        NetworkDto shape = settings();
        if (mode == Mode.CARD && shape != null && shape.cornerRadius() > 0) {
            // The network's corner radius, in sixths of a millimetre.
            getAllStyles().setBorder(RoundRectBorder.create().cornerRadius(shape.cornerRadius() / 6f)
                    .strokeColor(0xcfd4dc).strokeOpacity(140).stroke(0.2f, true));
        }
        setName("post-" + post.id());
        add(header());
        if (tile) {
            media(width);
        }
        if (post.title() != null && post.title().length() > 0) {
            add(Ui.text(post.title(), "PzPostTitle"));
        }
        if (post.text() != null && post.text().length() > 0) {
            String shown = post.text();
            int excerpt = tile ? TILE_EXCERPT : EXCERPT;
            if (mode != Mode.DETAIL && shown.length() > excerpt) {
                shown = shown.substring(0, excerpt) + "...";
            }
            SpanLabel text = Ui.text(shown, tile ? "PzTileText" : "PzPostText");
            text.setShouldLocalize(false);
            if (mode == Mode.DETAIL) {
                add(text);
            } else {
                // The words open the conversation, as the picture does: beside
                // the feed when there is a second pane, otherwise a screen.
                Container words = new Container(new BorderLayout());
                words.add(BorderLayout.CENTER, text);
                add(Ui.tap(words, "open-" + post.id(), e -> Links.post(post)));
            }
        }
        if (!tile) {
            // On a tile each tag chip took a line of its own.
            add(entities());
        }
        if (post.link() != null && post.link().length() > 0) {
            add(link(post.link()));
        }
        if (post.repostOf() != null && post.repostOf().length() > 0) {
            Label repost = Ui.label("Reposted", "PzMuted");
            Ui.icon(repost, FontImage.MATERIAL_REPEAT, 3f);
            add(repost);
        }
        if (!tile) {
            media(width);
        }
        add(bar);
        bar.setUIID("PzPostBar");
        bar();
        if (mode == Mode.CARD && width > CN.convertToPixels(40f) || mode == Mode.ROW) {
            add(talk);
            talk();
        }
    }

    private void media(int width) {
        if (post.media() == null) {
            return;
        }
        int limit = mode == Mode.DETAIL ? post.media().size() : Math.min(1, post.media().size());
        for (int iter = 0; iter < limit; iter++) {
            final Component[] picture = new Component[1];
            picture[0] = media(post.media().get(iter), width, mode == Mode.CARD ? 125 : 90, post.id(),
                    taps(mode == Mode.DETAIL ? null : () -> Links.post(post), picture));
            add(picture[0]);
        }
    }

    /// A narrow card on a pin board wall; see the constructor.
    private final boolean tile;

    private final Container talk = new Container(BoxLayout.y());
    private int talked = -1;

    /// The conversation under a post in a feed: the latest answers, a link to
    /// all of them, and a line to write one. The answers come from the same
    /// shared, cached response as the post's own page, so a busy feed still
    /// costs the server nothing per reader.
    void talk() {
        NetworkDto network = settings();
        if (network == null || "OFF".equals(network.comments()) || this.settings != null) {
            talk.setHidden(true);
            return;
        }
        CountsDto counts = PostCache.counts(post.id());
        final int count = counts == null ? 0 : counts.comments();
        if (count == talked) {
            return;
        }
        talked = count;
        talk.removeAll();
        talk.setUIID("PzTalk");
        if (count > 0) {
            final Container lines = new Container(BoxLayout.y());
            talk.add(lines);
            Api.feed().comments(post.id(), Net.to(found -> {
                lines.removeAll();
                List<com.codenameone.examples.plaza.api.CommentDto> live =
                        new ArrayList<com.codenameone.examples.plaza.api.CommentDto>();
                for (com.codenameone.examples.plaza.api.CommentDto c : found) {
                    if ("live".equals(c.state())) {
                        live.add(c);
                    }
                }
                for (int iter = Math.max(0, live.size() - 2); iter < live.size(); iter++) {
                    lines.add(snippet(live.get(iter)));
                }
                if (getComponentForm() != null) {
                    getComponentForm().revalidateWithAnimationSafety();
                }
            }, (status, message) -> { }));
            if (count > 2) {
                Button all = Ui.link(Lang.tr("View all {0} answers", String.valueOf(count)), "answers-" + post.id(),
                        e -> Links.post(post));
                all.setUIID("PzTalkMore");
                talk.add(all);
            }
        }
        UserDto me = Session.user();
        if (me != null) {
            Avatar mine = new Avatar(me.displayName() == null ? me.username() : me.displayName(), null);
            mine.setSize(6f);
            Button write = new Button(Lang.tr("Add an answer..."), "PzTalkField");
            write.setName("answer-" + post.id());
            write.addActionListener(e -> PostForm.show(CN.getCurrentForm(), post, true));
            Container row = new Container(new BorderLayout());
            row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(mine));
            row.add(BorderLayout.CENTER, write);
            talk.add(row);
        }
    }

    /// One answer in a feed: the name in bold, then the words, on one or two lines.
    private Component snippet(final com.codenameone.examples.plaza.api.CommentDto c) {
        String text = c.text() == null ? "" : c.text();
        if (text.length() > 120) {
            text = text.substring(0, 120) + "...";
        }
        Container row = new Container(new BorderLayout());
        row.setUIID("PzSnippet");
        Button who = new Button(c.authorName() == null ? "" : c.authorName(), "PzSnippetName");
        who.setShouldLocalize(false);
        who.addActionListener(e -> Links.person(c.author()));
        row.add(BorderLayout.WEST, who);
        SpanLabel words = Ui.text(text, "PzSnippetText");
        words.setShouldLocalize(false);
        // The words open the whole conversation; the name opens the person.
        Container open = new Container(new BorderLayout());
        open.add(BorderLayout.CENTER, words);
        row.add(BorderLayout.CENTER, Ui.tap(open, "thread-" + c.id(), e -> Links.post(post)));
        return row;
    }

    public PostDto post() {
        return post;
    }

    /// Names who reposted this post into the feed, above it; nothing for null.
    public PostView repostedBy(String name) {
        if (name != null) {
            Label line = new Label(Lang.tr("{0} reposted", name), "PzReposted");
            line.setShouldLocalize(false);
            Ui.icon(line, FontImage.MATERIAL_REPEAT, 3f);
            addComponent(0, line);
        }
        return this;
    }

    private NetworkDto settings() {
        return settings != null ? settings : Network.get();
    }

    /// Draws the bar again from the counts held now.
    public void bar() {
        bar.removeAll();
        final NetworkDto network = settings();
        if (network == null) {
            return;
        }
        String style = network.reactionStyle();
        final String id = post.id();
        if ("VOTE".equals(style)) {
            bar.add(action(FontImage.MATERIAL_ARROW_UPWARD, null, "up", PostCache.reacted(id, "up"),
                    () -> react("up")));
            CountsDto counts = PostCache.counts(id);
            Label score = new Label(String.valueOf(counts == null ? 0 : counts.score()), "PzPostScore");
            score.setShouldLocalize(false);
            score.setName("score-" + id);
            bar.add(score);
            bar.add(action(FontImage.MATERIAL_ARROW_DOWNWARD, null, "down",
                    PostCache.reacted(id, "down"), () -> react("down")));
        } else if ("SET".equals(style) && network.reactions() != null && !network.reactions().isEmpty()) {
            String mine = PostCache.reaction(id);
            Button main = action(mine == null ? FontImage.MATERIAL_THUMB_UP_OFF_ALT : icon(mine),
                    String.valueOf(PostCache.count(id, null)), "react", mine != null, () -> {
                        String now = PostCache.reaction(id);
                        react(now == null ? network.reactions().get(0) : now);
                    });
            main.addLongPressListener(e -> picker());
            bar.add(main);
            bar.add(action(FontImage.MATERIAL_ADD_REACTION, null, "more", false, this::picker));
        } else {
            String kind = network.reactions() == null || network.reactions().isEmpty() ? "like"
                    : network.reactions().get(0);
            boolean on = PostCache.reacted(id, kind);
            bar.add(action(on ? FontImage.MATERIAL_FAVORITE : FontImage.MATERIAL_FAVORITE_BORDER,
                    String.valueOf(PostCache.count(id, null)), "react", on, () -> react(kind)));
        }
        // A tile keeps the reaction and the save, a wall's own two acts; the
        // conversation is a tap away on the post, and a third button wrapped
        // the bar onto a second line in a column this narrow.
        if (!"OFF".equals(network.comments()) && !tile) {
            CountsDto counts = PostCache.counts(id);
            bar.add(action(FontImage.MATERIAL_CHAT_BUBBLE_OUTLINE,
                    String.valueOf(counts == null ? 0 : counts.comments()), "comments", false, () -> {
                        if (mode != Mode.DETAIL) {
                            Links.post(post);
                        }
                    }));
        }
        if (network.reposts() && !tile && (post.repostOf() == null || post.repostOf().length() == 0)) {
            CountsDto counts = PostCache.counts(id);
            bar.add(action(FontImage.MATERIAL_REPEAT, String.valueOf(counts == null ? 0 : counts.reposts()),
                    "repost", false, this::repost));
        }
        if (network.saves()) {
            boolean saved = PostCache.saved(id);
            bar.add(action(saved ? FontImage.MATERIAL_BOOKMARK : FontImage.MATERIAL_BOOKMARK_BORDER, null,
                    "save", saved, () -> react("save")));
        }
        bar.revalidate();
        // A recount rebuilds the buttons of a bar whose size does not change,
        // and the form's pass then skips it: lay the new buttons out here, or
        // they keep a size of nothing and the bar goes blank.
        bar.layoutContainer();
        bar.repaint();
        if (talked >= 0) {
            talk();
        }
    }

    /// The material icon of a reaction by name; unknown names get a thumb.
    static char icon(String kind) {
        if ("love".equals(kind) || "heart".equals(kind)) {
            return FontImage.MATERIAL_FAVORITE;
        } else if ("haha".equals(kind) || "laugh".equals(kind)) {
            return FontImage.MATERIAL_SENTIMENT_VERY_SATISFIED;
        } else if ("wow".equals(kind)) {
            return FontImage.MATERIAL_STAR;
        } else if ("sad".equals(kind)) {
            return FontImage.MATERIAL_SENTIMENT_DISSATISFIED;
        } else if ("angry".equals(kind)) {
            return FontImage.MATERIAL_MOOD_BAD;
        } else if ("fire".equals(kind)) {
            return FontImage.MATERIAL_WHATSHOT;
        }
        return FontImage.MATERIAL_THUMB_UP;
    }

    private Button action(char icon, String count, String name, boolean on, final Runnable run) {
        Button button = new Button(count == null ? "" : count, on ? "PzPostActionOn" : "PzPostAction");
        button.setShouldLocalize(false);
        button.setName(name + "-" + post.id());
        if (on) {
            button.getAllStyles().setFgColor(Network.color(settings().accentColor(), Network.accent()));
        }
        // After the colour: the icon is drawn in the style's colour when made.
        Ui.icon(button, icon, 3.6f);
        button.addActionListener(e -> run.run());
        return button;
    }

    private void picker() {
        final NetworkDto network = Network.get();
        List<String> labels = new ArrayList<String>();
        for (String kind : network.reactions()) {
            labels.add(reactionName(kind));
        }
        Pick.show("React", labels, index -> react(network.reactions().get(index)));
    }

    /// What a reaction is called: its line in the bundle, or its own name.
    static String reactionName(String kind) {
        String key = "reaction." + kind;
        String found = Lang.tr(key);
        if (!key.equals(found)) {
            return found;
        }
        return kind.length() == 0 ? kind : capital(kind);
    }

    private static String capital(String word) {
        char first = word.charAt(0);
        return (first >= 'a' && first <= 'z' ? String.valueOf((char) (first - 32)) : word.substring(0, 1))
                + word.substring(1);
    }

    private void react(final String kind) {
        final String id = post.id();
        final boolean save = "save".equals(kind);
        final boolean on = save ? !PostCache.saved(id) : !PostCache.reacted(id, kind);
        if (on) {
            reward(kind);
        }
        PostCache.optimistic(id, kind, on);
        bar();
        Api.post().react(id, new ReactDto(kind, on), Net.to(counts -> {
            PostCache.answered(id);
            PostCache.put(counts);
            bar();
        }, (status, message) -> {
            PostCache.answered(id);
            PostCache.optimistic(id, kind, !on);
            PostCache.answered(id);
            bar();
            Ui.fail(status, message);
        }));
    }

    /// The reward for turning something on: the button it came from bursts
    /// in the network's colour, and the phone gives a tick.
    private void reward(String kind) {
        String id = post.id();
        Component from;
        char glyph;
        int colour = Network.color(settings().accentColor(), Network.accent());
        if ("save".equals(kind)) {
            from = find(bar, "save-" + id);
            glyph = FontImage.MATERIAL_BOOKMARK;
            colour = Network.color(settings().primaryColor(), Network.primary());
        } else if ("up".equals(kind) || "down".equals(kind)) {
            from = find(bar, kind + "-" + id);
            glyph = "up".equals(kind) ? FontImage.MATERIAL_ARROW_UPWARD : FontImage.MATERIAL_ARROW_DOWNWARD;
        } else {
            from = find(bar, "react-" + id);
            glyph = "like".equals(kind) ? FontImage.MATERIAL_FAVORITE : icon(kind);
        }
        Burst.from(from, glyph, colour);
        CN.vibrate(12);
        com.codenameone.examples.plaza.ui.Xp.earn(com.codenameone.examples.plaza.ui.Xp.LIKE_GIVEN);
    }

    /// Someone else just did `kind` to this post: its button bursts, so the
    /// reader sees which card it was without a word, and the counts move.
    public void cheer(String kind) {
        String id = post.id();
        Component from;
        char glyph;
        int colour;
        if ("repost".equals(kind)) {
            from = find(bar, "repost-" + id);
            glyph = FontImage.MATERIAL_REPEAT;
            colour = 0x16a34a;
        } else if ("reply".equals(kind) || "mention".equals(kind)) {
            from = find(bar, "comments-" + id);
            glyph = FontImage.MATERIAL_CHAT_BUBBLE;
            colour = 0x2563eb;
        } else {
            from = find(bar, "react-" + id);
            glyph = FontImage.MATERIAL_FAVORITE;
            colour = 0xe11d48;
        }
        if (from != null && from.getComponentForm() != null && from.getAbsoluteY() > 0
                && from.getAbsoluteY() < CN.getDisplayHeight()) {
            Burst.from(from, glyph, colour);
        }
    }

    /// A double tap on a picture: the big heart, and the like it stands for.
    void doubleTapped(Component picture) {
        NetworkDto network = settings();
        if (network == null) {
            return;
        }
        String kind = "VOTE".equals(network.reactionStyle()) ? "up"
                : network.reactions() == null || network.reactions().isEmpty() ? "like"
                : network.reactions().get(0);
        char glyph = "up".equals(kind) ? FontImage.MATERIAL_ARROW_UPWARD
                : "like".equals(kind) ? FontImage.MATERIAL_FAVORITE : icon(kind);
        Burst.over(picture, glyph, 0xffffff);
        if (!PostCache.reacted(post.id(), kind)) {
            react(kind);
        }
    }

    private long lastTap;
    private UITimer pending;

    /// One tap opens the post (when `single` is given), two like it. The single
    /// tap waits out the double-tap window, which is the price of having both.
    private Runnable taps(final Runnable single, final Component[] picture) {
        return () -> {
            long now = System.currentTimeMillis();
            if (now - lastTap < DOUBLE_TAP) {
                lastTap = 0;
                if (pending != null) {
                    pending.cancel();
                    pending = null;
                }
                doubleTapped(picture[0]);
                return;
            }
            lastTap = now;
            if (single != null && getComponentForm() != null) {
                pending = UITimer.timer(DOUBLE_TAP, false, getComponentForm(), () -> {
                    pending = null;
                    single.run();
                });
            }
        };
    }

    private static final int DOUBLE_TAP = 280;

    private static Component find(Container in, String name) {
        for (int iter = 0; iter < in.getComponentCount(); iter++) {
            Component c = in.getComponentAt(iter);
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return in;
    }

    private void repost() {
        NewPostDto again = new NewPostDto(post.type(), "", "", "", new ArrayList<String>(),
                new ArrayList<String>(), post.group(), Network.get().defaultVisibility(), post.id());
        Burst.from(find(bar, "repost-" + post.id()), FontImage.MATERIAL_REPEAT, 0x16a34a);
        CN.vibrate(12);
        com.codenameone.examples.plaza.ui.Xp.earn(com.codenameone.examples.plaza.ui.Xp.REPOST_GIVEN);
        Api.post().publish(again, Net.to(made -> {
            PostCache.put(made);
            Ui.say("Reposted");
        }, Ui::fail));
    }

    private Container header() {
        Container who = new Container(new BorderLayout());
        who.add(BorderLayout.WEST, avatar());
        Container lines = new Container(BoxLayout.y());
        Label name = new Label(post.authorName() == null ? "" : post.authorName(), "PzRowTitle");
        name.setShouldLocalize(false);
        lines.add(name);
        Label when = new Label(ago(post.createdAt()), "PzMuted");
        when.setShouldLocalize(false);
        lines.add(when);
        if (tile) {
            // The full-size face left a tile's name one letter wide.
            name.setUIID("PzTileName");
            when.setUIID("PzTileMeta");
        }
        who.add(BorderLayout.CENTER, lines);
        Ui.tap(who, "author-" + post.id(), e -> Links.person(post.author()));
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, who);
        if (!tile) {
            // A tile gives the button's width to the name; what it offers is
            // on the post, a tap away.
            Button more = Ui.flat(FontImage.MATERIAL_MORE_HORIZ, "more-" + post.id(), e -> overflow());
            head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(more));
        }
        return head;
    }

    /// The author's picture when there is one, else their initials on a
    /// colour of their own -- the same colour everywhere, which is how a feed
    /// of initials still tells people apart at a glance.
    private Component avatar() {
        String address = post.authorAvatar();
        Avatar avatar = new Avatar(post.authorName() == null ? "" : post.authorName(), null);
        avatar.setSize(tile ? 6f : 9f);
        avatar.getAllStyles().setMargin(0, 0, 0, CN.convertToPixels(1.6f));
        avatar.setName("avatar-" + post.id());
        if (address != null && address.length() > 0) {
            int side = Math.max(1, CN.convertToPixels(tile ? 6f : 9f));
            Image holder = Image.createImage(side, side, 0xffe6e9ee);
            StringBuilder file = new StringBuilder("plaza-avatar-");
            for (int iter = 0; iter < address.length(); iter++) {
                char c = address.charAt(iter);
                file.append(word(c) ? c : '_');
            }
            Image picture = cachedPicture(file.toString(),
                    address.startsWith("/") ? Session.serverUrl() + address : address,
                    EncodedImage.createFromImage(holder, false));
            avatar.setImage(picture);
        }
        return avatar;
    }

    /// A picture from the server, kept where the platform keeps such things.
    /// In a browser that is the browser's own cache: Storage there is local
    /// storage, a few megabytes in all, and a feed of photos filled it within
    /// a minute (QuotaExceededError on every later write). Elsewhere it is the
    /// caches directory, or Storage where there is none.
    private static Image cachedPicture(String name, String address, EncodedImage placeholder) {
        Image picture = URLImage.createCachedImage(name, address, placeholder, URLImage.FLAG_RESIZE_SCALE_TO_FILL);
        if (picture instanceof URLImage) {
            ((URLImage) picture).fetch();
        }
        return picture;
    }

    private void overflow() {
        UserDto me = Session.user();
        final boolean own = me != null && me.username().equals(post.author());
        boolean staff = me != null && (me.moderator() || me.admin());
        List<String> labels = new ArrayList<String>();
        final boolean canReport = !own;
        final boolean canDelete = own || staff;
        if (canReport) {
            labels.add("Report");
        }
        if (canDelete) {
            labels.add("Delete");
        }
        Pick.show("Post", labels, index -> {
            if (canReport && index == 0) {
                report();
            } else {
                delete();
            }
        });
    }

    private void report() {
        final List<String> reasons = Network.get().reportReasons();
        if (reasons == null || reasons.isEmpty()) {
            return;
        }
        Pick.show("Why are you reporting this?", reasons, index -> Api.post().report(
                new ReportDto("post", post.id(), reasons.get(index)),
                Net.to(count -> Ui.say("Thank you. A moderator will look at it."), Ui::fail)));
    }

    private void delete() {
        if (!Dialog.show(Lang.tr("Delete post"), Lang.tr("This cannot be undone."), Lang.tr("Delete"),
                Lang.tr("Cancel"))) {
            return;
        }
        Api.post().remove(post.id(), Net.to(gone -> {
            PostCache.forget(post.id());
            if (host != null) {
                host.removed(post.id());
            }
        }, Ui::fail));
    }

    /// The tags and mentions of the post as buttons that lead to them.
    private Component entities() {
        Container row = new Container(new FlowLayout());
        List<String> seen = new ArrayList<String>();
        if (post.tags() != null) {
            for (String tag : post.tags()) {
                addEntity(row, seen, "#", tag);
            }
        }
        String text = post.text() == null ? "" : post.text();
        for (int at = 0; at < text.length() && seen.size() < 8; at++) {
            if (text.charAt(at) == '@' && (at == 0 || text.charAt(at - 1) == ' ' || text.charAt(at - 1) == '\n')) {
                int end = at + 1;
                while (end < text.length() && word(text.charAt(end))) {
                    end++;
                }
                if (end > at + 1) {
                    addEntity(row, seen, "@", text.substring(at + 1, end));
                }
            }
        }
        row.setHidden(seen.isEmpty());
        return row;
    }

    private static boolean word(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    private void addEntity(Container row, List<String> seen, final String mark, final String name) {
        if (seen.contains(mark + name)) {
            return;
        }
        seen.add(mark + name);
        Button chip = new Button(mark + name, "PzTag");
        chip.setShouldLocalize(false);
        chip.setName("tag-" + mark + name);
        chip.getAllStyles().setFgColor(Network.color(settings().primaryColor(), Network.primary()));
        chip.addActionListener(e -> {
            if ("#".equals(mark)) {
                Links.tag(name);
            } else {
                Links.person(name);
            }
        });
        row.add(chip);
    }

    private static Component link(final String url) {
        String host = url;
        int slashes = host.indexOf("//");
        if (slashes >= 0) {
            host = host.substring(slashes + 2);
        }
        int slash = host.indexOf('/');
        if (slash > 0) {
            host = host.substring(0, slash);
        }
        Button button = new Button(host, "PzPostLink");
        button.setShouldLocalize(false);
        Ui.icon(button, FontImage.MATERIAL_LINK, 3.4f);
        button.addActionListener(e -> {
            // Only the web: a post may not make the phone open anything else.
            if (url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8)) {
                CN.execute(url);
            }
        });
        return button;
    }

    /// The width a picture may have on this screen, in pixels.
    public static int width() {
        return Math.min(CN.getDisplayWidth(), Layouts.column()) - CN.convertToPixels(8f);
    }

    /// The address of a media file: the server's, when it is given as a path.
    public static String url(MediaDto media) {
        String url = media.url() == null ? "" : media.url();
        return url.startsWith("/") ? Session.serverUrl() + url : url;
    }

    /// A picture, sized before it arrives so that nothing jumps; or the button
    /// that plays a video.
    ///
    /// @param maxPct the tallest it may be, as a percent of `width`
    public static Component media(final MediaDto media, int width, int maxPct, String owner, final Runnable tap) {
        int height = media.width() > 0 && media.height() > 0 ? width * media.height() / media.width()
                : width * 3 / 4;
        height = Math.max(width / 4, Math.min(height, width * maxPct / 100));
        if ("video".equals(media.kind())) {
            Button play = new Button("Play video", "PzPlay");
            Ui.icon(play, FontImage.MATERIAL_PLAY_CIRCLE_FILLED, 6f);
            play.setName("play-" + media.id());
            play.addActionListener(e -> CN.execute(url(media)));
            return play;
        }
        Image holder = Image.createImage(Math.max(1, width), Math.max(1, height), 0xffe6e9ee);
        EncodedImage placeholder = EncodedImage.createFromImage(holder, false);
        StringBuilder file = new StringBuilder("plaza-");
        String id = media.id() == null ? "" : media.id();
        for (int iter = 0; iter < id.length(); iter++) {
            char c = id.charAt(iter);
            file.append(word(c) ? c : '_');
        }
        file.append('-').append(width);
        // The width given is an estimate of the column; the picture fills the
        // one it gets, so no strip of placeholder shows beside it.
        // A background is never animated, which is what starts the download
        // of a picture that is an icon and repaints it when it lands; this
        // label asks for it directly and watches it while on screen.
        final Image picture = cachedPicture(file.toString(), url(media), placeholder);
        final int boxW = Math.max(1, width);
        final int boxH = Math.max(1, height);
        ScaleImageLabel scaled = new ScaleImageLabel(picture) {
            // The box is fixed when the post is drawn: the picture that lands
            // fills it, so nothing below it moves while the reader scrolls.
            @Override
            protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                Style s = getStyle();
                return new com.codename1.ui.geom.Dimension(boxW + s.getHorizontalPadding(),
                        boxH + s.getVerticalPadding());
            }

            @Override
            protected void initComponent() {
                super.initComponent();
                if (getComponentForm() != null) {
                    getComponentForm().registerAnimated(this);
                }
            }

            @Override
            protected void deinitialize() {
                if (getComponentForm() != null) {
                    getComponentForm().deregisterAnimated(this);
                }
                super.deinitialize();
            }

            @Override
            public boolean animate() {
                if (picture.animate()) {
                    // A scaled copy of the placeholder may already be cached
                    // for this size; a new image built from the bytes that
                    // arrived replaces it.
                    if (picture instanceof EncodedImage) {
                        byte[] data = ((EncodedImage) picture).getImageData();
                        if (data != null && data.length > 0) {
                            setIcon(EncodedImage.create(data));
                        }
                    } else {
                        setIcon(picture);
                    }
                    if (getComponentForm() != null) {
                        getComponentForm().deregisterAnimated(this);
                    }
                    repaint();
                    return true;
                }
                return super.animate();
            }
        };
        scaled.setUIID("PzMedia");
        scaled.setName("media-" + owner);
        scaled.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL);
        if (tap == null) {
            return scaled;
        }
        Button button = new Button("", "Container");
        button.setName("open-" + owner);
        button.addActionListener(e -> tap.run());
        Container tappable = LayeredLayout.encloseIn(scaled, button);
        tappable.setLeadComponent(button);
        return tappable;
    }

    /// A post's age: now, minutes, hours, days, and then the day.
    public static String ago(long millis) {
        long age = (System.currentTimeMillis() - millis) / 1000;
        if (age < 60) {
            return Lang.tr("now");
        } else if (age < 3600) {
            return Lang.tr("{0}m", String.valueOf(age / 60));
        } else if (age < 86400) {
            return Lang.tr("{0}h", String.valueOf(age / 3600));
        } else if (age < 7 * 86400) {
            return Lang.tr("{0}d", String.valueOf(age / 86400));
        }
        return Ui.day(millis);
    }
}
