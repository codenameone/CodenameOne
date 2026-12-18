# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""The HTML of the web pages: the Java server's Thymeleaf templates
(``layout``, ``card``, ``feed``, ``post``, ``profile`` and ``signin``) as
functions that build the same markup. Every value that came from a person
goes through ``esc``."""
from plaza.pages import assets


def esc(value):
    """Thymeleaf's escaping of text and attribute values."""
    return (str(value).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace('"', "&quot;").replace("'", "&#39;"))


class Page:
    """The model every template reads (``Page.java``)."""

    def __init__(self):
        self.title = ""
        self.brand = ""
        self.tagline = ""
        self.description = ""
        self.user = ""
        self.signed_in = False
        self.profile_url = ""
        self.layout = "list"
        self.reactions = "single"
        self.saves = False
        self.reposts = False
        self.comments = False
        self.heading = ""
        self.subheading = ""
        self.tab = ""
        self.more_url = ""
        self.back = "/web"
        self.problem = ""
        self.csrf = ""


def _bool(value):
    return "true" if value else "false"


def head(page):
    return ('<head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1">\n'
            "<title>" + esc(page.title) + "</title>\n"
            '<meta name="description" content="' + esc(page.description) + '">\n'
            '<meta name="color-scheme" content="light dark">\n'
            '<link rel="stylesheet" href="/web/theme.css">\n'
            "<style>" + assets.STYLE + "</style>\n"
            '<script src="/static/htmx-2.0.11.min.js" defer></script></head>\n')


def header(page):
    out = ('<header class="bar"><a class="skip" href="#main">Skip to content</a><div class="bar-in">'
           '<a class="brand" href="/web"><i></i><span>' + esc(page.brand) + "</span></a>\n"
           '<nav class="tabs" aria-label="Feeds"><a href="/web" class="' + _on(page.tab == "latest")
           + '">Latest</a><a href="/web/hot" class="' + _on(page.tab == "hot") + '">Hot</a></nav>\n'
           '<div class="who">')
    if page.signed_in:
        out += ('<a class="btn ghost" href="' + esc(page.profile_url) + '">Profile</a>'
                '<form method="post" action="/web/signout"><button class="btn ghost" type="submit">Sign out'
                "</button></form>")
    else:
        out += '<a class="btn" href="/web/signin">Sign in</a>'
    return out + "</div></div></header>\n"


def _on(flag):
    return "on" if flag else ""


def footer(page):
    return '<footer class="foot"><span>' + esc(page.brand) + "</span> &middot; <span>" + esc(page.tagline) \
        + "</span></footer>"


def document(page, main):
    return ('<!doctype html>\n<html lang="en">' + head(page) + "<body>" + header(page) + main + "\n"
            + footer(page) + "</body></html>")


def _csrf(page):
    if not page.csrf:
        return ""
    return '<input type="hidden" name="_csrf" value="' + esc(page.csrf) + '"/>'


def _reaction_forms(page, post):
    out = ""
    if page.signed_in:
        for r in post.reactions:
            url = esc(post.act_url + "/react")
            out += ('<form method="post" action="' + url + '" hx-post="' + url
                    + '" hx-target="closest .acts" hx-swap="outerHTML">' + _csrf(page)
                    + '<input type="hidden" name="kind" value="' + esc(r.kind)
                    + '"><input type="hidden" name="on" value="' + esc(r.next)
                    + '"><button type="submit" class="act' + (" on" if r.on else "") + '" aria-pressed="'
                    + _bool(r.on) + '" aria-label="' + esc(r.label) + '"><span class="g">' + esc(r.glyph)
                    + "</span>" + ("" if page.reactions == "vote" else "<span>" + str(r.count) + "</span>")
                    + "</button></form>")
    else:
        for r in post.reactions:
            out += ('<a class="act" href="/web/signin" aria-label="' + esc(r.label) + '"><span class="g">'
                    + esc(r.glyph) + "</span>"
                    + ("" if page.reactions == "vote" else "<span>" + str(r.count) + "</span>") + "</a>")
    return out


def acts(page, post):
    out = '<div class="acts ' + esc(page.reactions) + '" id="acts-' + esc(post.id) + '">\n'
    out += _reaction_forms(page, post)
    if page.reactions == "vote":
        out += '<span class="score">' + str(post.score) + "</span>"
    if page.comments:
        out += ('<a class="act" href="' + esc(post.url + "#comments") + '"><span class="g">&#128172;</span><span>'
                + str(post.comments) + "</span></a>")
    out += '\n<span class="spacer"></span>\n'
    if page.signed_in:
        if page.reposts:
            url = esc(post.act_url + "/repost")
            out += ('<form method="post" action="' + url + '" hx-post="' + url
                    + '" hx-target="closest .acts" hx-swap="outerHTML">' + _csrf(page)
                    + '<button type="submit" class="act" aria-label="Repost"><span class="g">&#8635;</span><span>'
                    + str(post.reposts) + "</span></button></form>\n")
        if page.saves:
            url = esc(post.act_url + "/react")
            out += ('<form method="post" action="' + url + '" hx-post="' + url
                    + '" hx-target="closest .acts" hx-swap="outerHTML">' + _csrf(page)
                    + '<input type="hidden" name="kind" value="save"><input type="hidden" name="on" value="'
                    + esc(post.save_next) + '"><button type="submit" class="act' + (" on" if post.saved else "")
                    + '" aria-pressed="' + _bool(post.saved) + '" aria-label="Save"><span class="g">'
                    + ("Saved" if post.saved else "Save") + "</span></button></form>")
    return out + "\n</div>"


def card_inner(page, post):
    out = ""
    if len(post.reposted_by) > 0:
        out += '<p class="shared">' + esc("Shared by " + post.reposted_by) + "</p>\n"
    out += '<div class="head"><a href="' + esc(post.author_url) + '">'
    if len(post.avatar) > 0:
        out += '<img class="av" src="' + esc(post.avatar) + '" alt="">'
    else:
        out += '<span class="av">' + esc(post.initial) + "</span>"
    out += ('</a><div><a class="name" href="' + esc(post.author_url) + '">' + esc(post.author_name)
            + '</a><div class="meta"><a href="' + esc(post.url) + '">' + esc(post.when) + "</a>")
    if len(post.group_name) > 0:
        out += ' &middot; <a href="' + esc(post.group_url) + '">' + esc(post.group_name) + "</a>"
    out += "</div></div></div>\n"
    if len(post.title) > 0:
        out += '<h2><a href="' + esc(post.url) + '">' + esc(post.title) + "</a></h2>\n"
    if len(post.text) > 0:
        out += '<p class="text">' + esc(post.text) + "</p>\n"
    if len(post.link) > 0:
        out += ('<a class="ext" href="' + esc(post.link) + '" rel="noopener nofollow ugc">' + esc(post.link)
                + "</a>\n")
    if post.media:
        out += '<div class="pics">'
        for m in post.media:
            if m.video:
                out += '<video src="' + esc(m.url) + '" controls preload="metadata"></video>'
            else:
                out += '<img src="' + esc(m.url) + '" loading="lazy" alt="">'
        out += "</div>\n"
    if post.tags:
        out += '<div class="tags">'
        for t in post.tags:
            out += '<a href="' + esc(t.url) + '">' + esc(t.label) + "</a>"
        out += "</div>\n"
    return out + acts(page, post)


def card(page, post):
    return '<article class="card">' + card_inner(page, post) + "</article>"


def _more(page):
    if len(page.more_url) == 0:
        return ""
    return ('<a class="more" href="' + esc(page.more_url) + '" hx-get="' + esc(page.more_url)
            + '" hx-trigger="revealed" hx-swap="outerHTML">More posts</a>')


def chunk(page, posts):
    return "".join(card(page, p) for p in posts) + _more(page)


def feed(page, posts):
    main = ('<main id="main" class="wrap"><section class="hero"><h1>' + esc(page.heading) + "</h1>")
    if len(page.subheading) > 0:
        main += "<p>" + esc(page.subheading) + "</p>"
    main += "</section>\n" + '<div class="feed ' + esc(page.layout) + '">' + chunk(page, posts) + "</div>\n"
    if not posts:
        main += '<p class="empty">Nothing here yet.</p>'
    return document(page, main + "</main>")


def thread(page, comments):
    out = '<div id="thread"><h2>' + esc(page.heading) + "</h2>\n"
    for c in comments:
        out += ('<div class="c ' + esc(c.depth + (" gone" if c.removed else "")) + '"><a href="'
                + esc(c.author_url) + '"><span class="av">' + esc(c.initial) + '</span></a><div><a class="name" href="'
                + esc(c.author_url) + '"><b>' + esc(c.author_name) + '</b></a> <span class="meta">' + esc(c.when)
                + "</span><p>" + esc(c.text) + "</p></div></div>\n")
    if page.signed_in:
        url = esc(page.back + "/comment")
        out += ('<form class="say" method="post" action="' + url + '" hx-post="' + url
                + '" hx-target="#thread" hx-swap="outerHTML">' + _csrf(page)
                + '<textarea name="text" required maxlength="2000" placeholder="Add a comment" '
                'aria-label="Add a comment"></textarea><button class="btn" type="submit">Send</button></form>')
    else:
        out += '<p><a class="btn ghost" href="/web/signin">Sign in to comment</a></p>'
    return out + "</div>"


def post_page(page, post, comments):
    main = ('<main id="main" class="wrap"><div class="feed cards">' + card(page, post) + "</div>\n")
    if page.comments:
        main += '<section id="comments" class="thread">' + thread(page, comments) + "</section>"
    return document(page, main + "</main>")


def follow(page, profile):
    out = '<div class="follow">'
    if profile.can_follow:
        url = esc(profile.follow_url)
        label = "Following" if profile.followed else ("Requested" if profile.requested else "Follow")
        out += ('<form method="post" action="' + url + '" hx-post="' + url
                + '" hx-target="closest .follow" hx-swap="outerHTML">' + _csrf(page)
                + '<input type="hidden" name="on" value="' + esc(profile.next)
                + '"><button type="submit" class="btn' + (" ghost" if profile.followed or profile.requested else "")
                + '">' + label + "</button></form>")
    return out + "</div>"


def profile_page(page, profile, posts):
    main = '<main id="main" class="wrap"><section class="profile">'
    if len(profile.avatar) > 0:
        main += '<img class="av big" src="' + esc(profile.avatar) + '" alt="">'
    else:
        main += '<span class="av big">' + esc(profile.initial) + "</span>"
    main += "\n<div><h1>" + esc(profile.display_name) + "</h1>"
    if len(profile.bio) > 0:
        main += '<p class="bio">' + esc(profile.bio) + "</p>"
    if len(profile.website) > 0:
        main += ('<a class="ext" href="' + esc(profile.website) + '" rel="noopener nofollow ugc">'
                 + esc(profile.website) + "</a>")
    main += ('\n<div class="nums"><span><b>' + str(profile.posts) + "</b> posts</span><span><b>"
             + str(profile.followers) + "</b> followers</span><span><b>" + str(profile.following)
             + "</b> following</span></div></div>\n" + follow(page, profile) + "</section>\n"
             + '<div class="feed ' + esc(page.layout) + '">' + chunk(page, posts) + "</div>\n")
    if not posts:
        main += '<p class="empty">No posts to show.</p>'
    return document(page, main + "</main>")


def signin_page(page):
    main = ('<main id="main" class="wrap"><form class="auth" method="post" action="/web/signin" '
            'hx-boost="false"><h1>Sign in</h1>')
    if len(page.problem) > 0:
        main += '<p class="err" role="alert">' + esc(page.problem) + "</p>"
    main += ('\n<label for="username">Email</label><input id="username" name="username" type="email" '
             'autocomplete="username" required autofocus>\n'
             '<label for="password">Password</label><input id="password" name="password" type="password" '
             'autocomplete="current-password" required>\n'
             '<button class="btn" type="submit">Sign in</button></form></main>')
    return document(page, main)
