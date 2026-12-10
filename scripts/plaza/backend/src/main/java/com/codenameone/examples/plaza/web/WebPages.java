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
package com.codenameone.examples.plaza.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Controller;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.mvc.Htmx;
import com.codename1.backend.mvc.Model;
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.FeedPageDto;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.NameCountDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.ViewerStateDto;
import com.codenameone.examples.plaza.feed.Access;
import com.codenameone.examples.plaza.feed.Feeds;
import com.codenameone.examples.plaza.feed.Posts;
import com.codenameone.examples.plaza.feed.Viewer;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.social.Social;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The web version of Plaza: the same feeds, posts and people as the app, as
/// HTML pages under `/web`, rendered from compiled templates.
///
/// Every action is an ordinary form that posts and redirects, so the site works
/// without JavaScript. With htmx, the same form answers with the fragment it
/// changed: the actions of one post, a comment, a profile's follow button, or the
/// next page of a feed.
@Controller
public class WebPages {
    private final Network network;
    private final Feeds feeds;
    private final Posts posts;
    private final Social social;

    public WebPages(Network network, Feeds feeds, Posts posts, Social social) {
        this.network = network;
        this.feeds = feeds;
        this.posts = posts;
        this.social = social;
    }

    // ---- feeds ----

    @GetMapping("/web")
    public String latest(@RequestParam(value = "before", required = false) String before,
            Model model, HttpServer.Request request) throws Exception {
        Page page = page("Latest");
        page.tab = "latest";
        page.heading = page.brand;
        page.subheading = network.current().tagline();
        FeedPageDto ids = feeds.latest(before);
        page.moreUrl = ids.next() == null ? "" : "/web?before=" + encode(ids.next());
        return feed(page, ids.ids(), model, request);
    }

    @GetMapping("/web/hot")
    public String hot(@RequestParam(value = "page", required = false) String number,
            Model model, HttpServer.Request request) throws Exception {
        Page page = page("Hot");
        page.tab = "hot";
        page.heading = page.brand;
        page.subheading = network.current().tagline();
        int at = number(number);
        FeedPageDto ids = feeds.ranked(at);
        page.moreUrl = ids.ids().isEmpty() ? "" : "/web/hot?page=" + (at + 1);
        return feed(page, ids.ids(), model, request);
    }

    @GetMapping("/web/t/{tag}")
    public String tag(@PathVariable("tag") String tag,
            @RequestParam(value = "before", required = false) String before,
            Model model, HttpServer.Request request) throws Exception {
        Page page = page("#" + tag);
        page.heading = "#" + tag;
        page.subheading = "Public posts tagged " + tag;
        FeedPageDto ids = feeds.tag(tag, before);
        page.moreUrl = ids.next() == null ? ""
                : "/web/t/" + encode(tag) + "?before=" + encode(ids.next());
        return feed(page, ids.ids(), model, request);
    }

    @GetMapping("/web/g/{id}")
    public String group(@PathVariable("id") String id,
            @RequestParam(value = "before", required = false) String before,
            Model model, HttpServer.Request request) throws Exception {
        GroupDto group = groupOf(id);
        if (group == null) {
            return null;
        }
        Page page = page(group.name());
        page.heading = group.name();
        page.subheading = group.description() + " \u00b7 " + group.members() + " members";
        FeedPageDto ids = feeds.group(id, before);
        page.moreUrl = ids.next() == null ? ""
                : "/web/g/" + encode(id) + "?before=" + encode(ids.next());
        return feed(page, ids.ids(), model, request);
    }

    @GetMapping("/web/u/{username}")
    public String profile(@PathVariable("username") String username,
            @RequestParam(value = "before", required = false) String before,
            Model model, HttpServer.Request request) throws Exception {
        ProfileCardDto card = social.person(Viewer.name(), Viewer.staff(), username);
        if (card == null) {
            return null;
        }
        Page page = page(card.displayName());
        model.addAttribute("profile", profileView(card, page));
        FeedPageDto ids = feeds.user(username, before);
        page.moreUrl = ids.next() == null ? ""
                : "/web/u/" + encode(username) + "?before=" + encode(ids.next());
        List<PostCard> cards = cards(ids.ids());
        model.addAttribute("page", page);
        model.addAttribute("posts", cards);
        if (before != null && Htmx.isRequest(request)) {
            return "feed :: chunk";
        }
        return "profile";
    }

    private String feed(Page page, List<String> ids, Model model, HttpServer.Request request)
            throws Exception {
        model.addAttribute("page", page);
        model.addAttribute("posts", cards(ids));
        // A "load more" asks for the next cards alone; a link to the same
        // address (no JavaScript, or opened in a new tab) gets the whole page.
        boolean next = request.getTarget().indexOf("before=") > 0
                || request.getTarget().indexOf("page=") > 0;
        return next && Htmx.isRequest(request) ? "feed :: chunk" : "feed";
    }

    // ---- one post ----

    @GetMapping("/web/p/{id}")
    public String post(@PathVariable("id") String id, Model model) throws Exception {
        List<String> one = new ArrayList<String>();
        one.add(id);
        List<PostCard> found = cards(one);
        if (found.isEmpty()) {
            return null;
        }
        PostCard card = found.get(0);
        Page page = page(card.title.length() > 0 ? card.title : card.authorName);
        page.description = clip(card.text, 160);
        page.back = card.url;
        model.addAttribute("page", page);
        model.addAttribute("post", card);
        List<CommentView> thread = comments(id);
        page.heading = heading(thread);
        model.addAttribute("comments", thread);
        return "post";
    }

    // ---- actions ----

    @PostMapping("/web/p/{id}/react")
    public String react(@PathVariable("id") String id, @RequestParam("kind") String kind,
            @RequestParam(value = "on", required = false) String on, Model model,
            HttpServer.Request request) throws Exception {
        String me = Viewer.name();
        if (me.length() == 0) {
            return signInFirst(request, "/web/p/" + id);
        }
        posts.react(me, id, new ReactDto(kind, !"0".equals(on)));
        return acted(id, model, request);
    }

    @PostMapping("/web/p/{id}/repost")
    public String repost(@PathVariable("id") String id, Model model, HttpServer.Request request)
            throws Exception {
        String me = Viewer.name();
        if (me.length() == 0) {
            return signInFirst(request, "/web/p/" + id);
        }
        List<PostDto> original = feeds.posts(id);
        if (original.isEmpty() || !network.current().reposts()) {
            return null;
        }
        posts.publish(me, new NewPostDto(original.get(0).type(), "", "", "",
                new ArrayList<String>(), new ArrayList<String>(), "",
                network.current().defaultVisibility(), id));
        return acted(id, model, request);
    }

    @PostMapping("/web/p/{id}/comment")
    public String comment(@PathVariable("id") String id, @RequestParam("text") String text,
            @RequestParam(value = "parent", required = false) String parent, Model model,
            HttpServer.Request request) throws Exception {
        String me = Viewer.name();
        if (me.length() == 0) {
            return signInFirst(request, "/web/p/" + id);
        }
        if (text.trim().length() > 0) {
            posts.comment(me, id, new NewCommentDto(parent == null ? "" : parent, text.trim()));
        }
        if (!Htmx.isRequest(request)) {
            return "redirect:/web/p/" + encode(id) + "#comments";
        }
        Page page = page("");
        page.back = "/web/p/" + encode(id);
        List<CommentView> thread = comments(id);
        page.heading = heading(thread);
        model.addAttribute("page", page);
        model.addAttribute("comments", thread);
        return "post :: thread";
    }

    @PostMapping("/web/u/{username}/follow")
    public String follow(@PathVariable("username") String username,
            @RequestParam(value = "on", required = false) String on, Model model,
            HttpServer.Request request) throws Exception {
        String me = Viewer.name();
        if (me.length() == 0) {
            return signInFirst(request, "/web/u/" + username);
        }
        ProfileCardDto card = "0".equals(on) ? social.unfollow(me, username)
                : social.follow(me, username);
        if (!Htmx.isRequest(request)) {
            return "redirect:/web/u/" + encode(username);
        }
        Page page = page("");
        model.addAttribute("page", page);
        model.addAttribute("profile", profileView(card, page));
        return "profile :: follow";
    }

    private String acted(String id, Model model, HttpServer.Request request) throws Exception {
        if (!Htmx.isRequest(request)) {
            String back = request.getHeader("Referer");
            // Only ever back to a page of this site, never wherever a header says.
            String path = localPath(back);
            return "redirect:" + (path.startsWith("/web") ? path : "/web/p/" + encode(id));
        }
        List<String> one = new ArrayList<String>();
        one.add(id);
        List<PostCard> found = cards(one);
        if (found.isEmpty()) {
            return null;
        }
        model.addAttribute("page", page(""));
        model.addAttribute("post", found.get(0));
        return "card :: acts";
    }

    private String signInFirst(HttpServer.Request request, String back) {
        return "redirect:" + WebSecurity.SIGN_IN + "?back=" + encode(back);
    }

    // ---- signing in ----

    @GetMapping("/web/signin")
    public String signIn(@RequestParam(value = "error", required = false) String error,
            Model model) throws Exception {
        Page page = page("Sign in");
        if (error != null) {
            page.problem = "That email and password do not match an account.";
        }
        model.addAttribute("page", page);
        return "signin";
    }

    // ---- building the views ----

    private Page page(String title) throws Exception {
        NetworkDto cfg = network.current();
        Page page = new Page();
        page.brand = cfg.name();
        page.tagline = cfg.tagline() == null ? "" : cfg.tagline();
        page.title = title.length() == 0 ? cfg.name() : title + " \u00b7 " + cfg.name();
        page.description = page.tagline;
        page.user = Viewer.name();
        page.signedIn = page.user.length() > 0;
        page.profileUrl = page.signedIn ? "/web/u/" + encode(page.user) : "";
        page.layout = layout(cfg.layout());
        page.reactions = style(cfg.reactionStyle());
        page.saves = cfg.saves();
        page.reposts = cfg.reposts();
        page.comments = !"OFF".equals(cfg.comments());
        return page;
    }

    static String layout(String layout) {
        if ("CARDS".equals(layout)) {
            return "cards";
        }
        if ("GRID".equals(layout)) {
            return "grid";
        }
        if ("MASONRY".equals(layout)) {
            return "masonry";
        }
        return "list";
    }

    static String style(String style) {
        if ("SET".equals(style)) {
            return "set";
        }
        if ("VOTE".equals(style)) {
            return "vote";
        }
        return "single";
    }

    private List<PostCard> cards(List<String> ids) throws Exception {
        List<PostCard> out = new ArrayList<PostCard>();
        if (ids.isEmpty()) {
            return out;
        }
        String joined = join(ids);
        List<PostDto> bodies = feeds.posts(joined);
        Map<String, CountsDto> counts = new HashMap<String, CountsDto>();
        List<CountsDto> numbers = feeds.counts(joined);
        for (int iter = 0; iter < numbers.size(); iter++) {
            counts.put(numbers.get(iter).id(), numbers.get(iter));
        }
        String me = Viewer.name();
        ViewerStateDto mine = me.length() == 0 ? null : feeds.mine(me, joined);
        // A repost shows the post it shares, credited to who shared it.
        Map<String, PostDto> originals = new HashMap<String, PostDto>();
        List<String> wanted = new ArrayList<String>();
        for (int iter = 0; iter < bodies.size(); iter++) {
            String of = bodies.get(iter).repostOf();
            if (of != null && of.length() > 0) {
                wanted.add(of);
            }
        }
        if (!wanted.isEmpty()) {
            List<PostDto> shared = feeds.posts(join(wanted));
            for (int iter = 0; iter < shared.size(); iter++) {
                originals.put(shared.get(iter).id(), shared.get(iter));
            }
        }
        NetworkDto cfg = network.current();
        long now = System.currentTimeMillis();
        for (int iter = 0; iter < bodies.size(); iter++) {
            PostDto p = bodies.get(iter);
            if (!Access.LIVE.equals(p.state())) {
                continue;
            }
            PostDto shown = p;
            String by = "";
            if (p.repostOf() != null && p.repostOf().length() > 0) {
                shown = originals.get(p.repostOf());
                if (shown == null) {
                    continue;
                }
                by = p.authorName();
            }
            out.add(card(shown, by, counts.get(shown.id()), mine, cfg, now));
        }
        return out;
    }

    private PostCard card(PostDto p, String repostedBy, CountsDto n, ViewerStateDto mine,
            NetworkDto cfg, long now) throws Exception {
        PostCard c = new PostCard();
        c.id = p.id();
        c.url = "/web/p/" + encode(p.id());
        c.actUrl = c.url;
        c.author = p.author();
        c.authorName = blank(p.authorName()) ? p.author() : p.authorName();
        c.authorUrl = "/web/u/" + encode(p.author());
        c.avatar = media(p.authorAvatar());
        c.initial = initial(c.authorName);
        c.when = ago(now - p.createdAt());
        c.title = nz(p.title());
        c.text = nz(p.text());
        c.link = safeLink(p.link());
        c.repostedBy = repostedBy;
        if (!blank(p.group())) {
            GroupDto g = groupOf(p.group());
            if (g != null) {
                c.groupName = g.name();
                c.groupUrl = "/web/g/" + encode(g.id());
            }
        }
        if (p.tags() != null) {
            for (int iter = 0; iter < p.tags().size(); iter++) {
                String t = p.tags().get(iter);
                c.tags.add(new LinkView("#" + t, "/web/t/" + encode(t)));
            }
        }
        if (p.media() != null) {
            for (int iter = 0; iter < p.media().size(); iter++) {
                MediaDto m = p.media().get(iter);
                MediaView v = new MediaView();
                v.url = blank(m.url()) ? "/api/media/" + encode(m.id()) : m.url();
                v.video = m.kind() != null && m.kind().startsWith("video");
                if (m.width() > 0 && m.height() > 0) {
                    v.ratio = m.width() + " / " + m.height();
                }
                c.media.add(v);
            }
        }
        if (n != null) {
            c.score = n.score();
            c.comments = n.comments();
            c.reposts = n.reposts();
        }
        List<String> kinds = cfg.reactions();
        for (int iter = 0; kinds != null && iter < kinds.size(); iter++) {
            String kind = kinds.get(iter);
            ReactionView r = new ReactionView();
            r.kind = kind;
            r.glyph = glyph(kind);
            r.label = kind;
            r.count = count(n, kind);
            r.on = mine != null && mine.reactions() != null
                    && mine.reactions().contains(p.id() + ":" + kind);
            r.next = r.on ? "0" : "1";
            c.reactions.add(r);
        }
        c.saved = mine != null && mine.saved() != null && mine.saved().contains(p.id());
        c.saveNext = c.saved ? "0" : "1";
        return c;
    }

    private List<CommentView> comments(String id) throws Exception {
        List<CommentDto> rows = feeds.comments(id);
        List<CommentView> out = new ArrayList<CommentView>();
        long now = System.currentTimeMillis();
        for (int iter = 0; iter < rows.size(); iter++) {
            CommentDto c = rows.get(iter);
            CommentView v = new CommentView();
            v.id = c.id();
            v.author = c.author();
            v.authorName = blank(c.authorName()) ? c.author() : c.authorName();
            v.authorUrl = "/web/u/" + encode(c.author());
            v.initial = initial(v.authorName);
            v.removed = !Access.LIVE.equals(c.state());
            v.text = v.removed ? "This comment was removed." : nz(c.text());
            v.when = ago(now - c.createdAt());
            v.depth = "d" + Math.max(0, Math.min(4, c.depth()));
            out.add(v);
        }
        return out;
    }

    private ProfileView profileView(ProfileCardDto card, Page page) {
        ProfileView v = new ProfileView();
        v.username = card.username();
        v.displayName = blank(card.displayName()) ? card.username() : card.displayName();
        v.bio = nz(card.bio());
        v.avatar = media(card.avatar());
        v.initial = initial(v.displayName);
        v.website = safeLink(card.website());
        v.posts = card.posts();
        v.followers = card.followers();
        v.following = card.following();
        String rel = nz(card.relation());
        v.canFollow = page.signedIn && !"SELF".equals(rel);
        v.followed = "FOLLOWING".equals(rel) || "FRIENDS".equals(rel);
        v.requested = "REQUESTED".equals(rel);
        v.next = v.followed || v.requested ? "0" : "1";
        v.followUrl = "/web/u/" + encode(card.username()) + "/follow";
        return v;
    }

    private GroupDto groupOf(String id) throws Exception {
        // A post made in a group outlives the network turning groups off; it
        // is then shown without its group rather than failing the whole page.
        if (!network.current().groups()) {
            return null;
        }
        List<GroupDto> all = social.groups(Viewer.name());
        for (int iter = 0; iter < all.size(); iter++) {
            if (all.get(iter).id().equals(id)) {
                return all.get(iter);
            }
        }
        return null;
    }

    private static String heading(List<CommentView> thread) {
        return thread.size() == 1 ? "1 comment" : thread.size() + " comments";
    }

    private static int count(CountsDto n, String kind) {
        if (n == null || n.reactions() == null) {
            return 0;
        }
        for (int iter = 0; iter < n.reactions().size(); iter++) {
            NameCountDto one = n.reactions().get(iter);
            if (kind.equals(one.name())) {
                return one.count();
            }
        }
        return 0;
    }

    static String glyph(String kind) {
        switch (kind) {
            case "like":
            case "love":
                return "\u2665";
            case "up":
                return "\u25b2";
            case "down":
                return "\u25bc";
            case "laugh":
            case "haha":
                return "\u263a";
            case "wow":
                return "!";
            case "sad":
                return "\u2639";
            case "clap":
                return "\u2726";
            default:
                return kind.length() == 0 ? "?" : kind.substring(0, 1);
        }
    }

    static String ago(long millis) {
        long s = Math.max(0, millis / 1000);
        if (s < 60) {
            return "now";
        }
        if (s < 3600) {
            return (s / 60) + "m";
        }
        if (s < 86400) {
            return (s / 3600) + "h";
        }
        if (s < 86400L * 30) {
            return (s / 86400) + "d";
        }
        return (s / (86400L * 365) > 0 ? (s / (86400L * 365)) + "y" : (s / (86400L * 30)) + "mo");
    }

    private static String media(String avatar) {
        if (blank(avatar)) {
            return "";
        }
        if (avatar.startsWith("/") || avatar.startsWith("https://") || avatar.startsWith("http://")) {
            return avatar;
        }
        return "/api/media/" + encode(avatar);
    }

    private static String safeLink(String link) {
        if (link == null) {
            return "";
        }
        return link.startsWith("https://") || link.startsWith("http://") ? link : "";
    }

    private static String initial(String name) {
        return blank(name) ? "?" : name.substring(0, 1).toUpperCase();
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "\u2026";
    }

    private static int number(String text) {
        if (text == null) {
            return 0;
        }
        int out = 0;
        for (int iter = 0; iter < text.length() && iter < 6; iter++) {
            int d = Character.digit(text.charAt(iter), 10);
            if (d < 0) {
                return 0;
            }
            out = out * 10 + d;
        }
        return out;
    }

    static String localPath(String url) {
        if (url == null) {
            return "";
        }
        int scheme = url.indexOf("://");
        String rest = scheme < 0 ? url : url.substring(scheme + 3);
        int slash = scheme < 0 ? 0 : rest.indexOf('/');
        if (slash < 0) {
            return "";
        }
        String path = rest.substring(slash);
        // Not "//elsewhere", which a browser reads as another host.
        return path.startsWith("/") && !path.startsWith("//") && path.indexOf('\\') < 0 ? path : "";
    }

    private static String join(List<String> ids) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; iter < ids.size(); iter++) {
            if (iter > 0) {
                out.append(',');
            }
            out.append(ids.get(iter));
        }
        return out.toString();
    }

    private static boolean blank(String s) {
        return s == null || s.length() == 0;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /// Percent-encodes everything but the unreserved ASCII characters.
    static String encode(String s) {
        StringBuilder out = new StringBuilder();
        byte[] bytes;
        try {
            bytes = s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
        String hex = "0123456789ABCDEF";
        for (int iter = 0; iter < bytes.length; iter++) {
            int b = bytes[iter] & 0xff;
            boolean plain = b >= 'a' && b <= 'z' || b >= 'A' && b <= 'Z' || b >= '0' && b <= '9'
                    || b == '-' || b == '_' || b == '.' || b == '~';
            if (plain) {
                out.append((char) b);
            } else {
                out.append('%').append(hex.charAt(b >> 4)).append(hex.charAt(b & 15));
            }
        }
        return out.toString();
    }
}
