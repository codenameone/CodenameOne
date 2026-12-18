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
"""``Posts``: publishing, removing, reacting, answering, reporting and
uploading."""
import base64
import binascii
import hashlib

from sqlalchemy import func, select, update

from plaza import clock, ids, web
from plaza.account import accounts, moderation
from plaza.domain import (ContentReport, Follow, GroupMember, InboxEntry, Media, Post, PostComment, PostTag,
                          Reaction, SavedPost, SocialGroup)
from plaza.feed import access, cdn_purger, counters, post_text, views
from plaza.live import live_hub
from plaza.network import network
from plaza.social import notices
from plaza.web import Status

MAX_IMAGE = 8 * 1024 * 1024
MAX_VIDEO = 25 * 1024 * 1024


def _member(s, username):
    me = accounts.describe(s, username)
    if not me["member"] or me["suspended"]:
        raise Status(403, "Your account cannot do that")
    return me


def _clean(value):
    return "" if value is None else value.strip()


def _visible(s, id_, reader):
    post = s.get(Post, id_)
    if post is None or not reader.can_see(post):
        raise Status(404, "No such post")
    return post


def _http(link):
    low = link[:8].lower()
    return low.startswith("http://") or low.startswith("https://")


def _hour_ago():
    return "%012x" % (clock.wall() - 3600000)


def publish(s, author, wanted):
    cfg = network.current(s)
    me = _member(s, author)
    staff = me["moderator"] or me["admin"]
    if wanted is None:
        raise Status(400, "No post")
    kind = network.type_of(cfg, _clean(web.string(wanted, "type")))
    if kind is None:
        raise Status(422, "Unknown post type")
    if kind["staffOnly"] and not staff:
        raise Status(403, "Only staff may post that type")
    title = _clean(web.string(wanted, "title"))
    text = _clean(web.string(wanted, "text"))
    link = _clean(web.string(wanted, "link"))
    if len(title) > 0 and not kind["title"]:
        raise Status(422, "This type has no title")
    if len(text) > 0 and not kind["text"]:
        raise Status(422, "This type has no text")
    if len(link) > 0 and not kind["link"]:
        raise Status(422, "This type has no link")
    if len(title) > 200:
        raise Status(422, "The title is longer than 200 characters")
    if len(text) > kind["textMax"]:
        raise Status(422, "The text is longer than " + str(kind["textMax"]))
    if len(link) > 500 or (len(link) > 0 and not _http(link)):
        raise Status(422, "The link must be an http or https address")
    tag_list = []
    for asked in web.strings(wanted, "tags") or []:
        t = post_text.tag(asked)
        if len(t) == 0:
            raise Status(422, "A tag has only letters, digits and _")
        if t not in tag_list:
            tag_list.append(t)
    if len(tag_list) > 10:
        raise Status(422, "At most 10 tags")
    if tag_list and not kind["tags"]:
        raise Status(422, "This type has no tags")
    media_ids = _check_media(s, kind, web.strings(wanted, "media"))
    repost_of = _clean(web.string(wanted, "repostOf"))
    reader = access.reader(s, author, staff)
    original = None
    if len(repost_of) > 0:
        if not cfg["reposts"]:
            raise Status(403, "Reposts are off")
        original = s.get(Post, repost_of)
        if (original is None or original.visibility != access.PUBLIC or original.state != access.LIVE
                or not reader.can_see(original)):
            raise Status(422, "That post cannot be reposted")
    elif kind["requireMedia"] and not media_ids:
        raise Status(422, "This type needs a picture or a video")
    if len(repost_of) == 0 and len(title) == 0 and len(text) == 0 and len(link) == 0 and not media_ids:
        raise Status(422, "Nothing to post")
    if post_text.has_word(title, cfg["bannedWords"]) or post_text.has_word(text, cfg["bannedWords"]):
        raise Status(422, "The post uses a word this network does not allow")
    group = _clean(web.string(wanted, "group"))
    if len(group) > 0:
        if not cfg["groups"] or s.get(SocialGroup, group) is None:
            raise Status(422, "No such " + cfg["groupNoun"])
        if s.get(GroupMember, group + ":" + author) is None:
            raise Status(403, "Join the " + cfg["groupNoun"] + " first")
    if cfg["postsPerHour"] > 0:
        recent = s.scalar(select(func.count()).select_from(Post).where(Post.author == author,
                                                                     Post.id > _hour_ago()))
        if recent >= cfg["postsPerHour"]:
            raise Status(429, "Too many posts this hour")
    visibility = _visibility(cfg, _clean(web.string(wanted, "visibility")))
    post = Post(id=ids.next_id(), author=author, type=kind["id"], group_id=group, created_at=clock.wall(),
                title=title, body=text, link=link, tags=post_text.join(tag_list), media=post_text.join(media_ids),
                repost_of=repost_of, visibility=visibility, state=access.LIVE, reactions=0, score=0, comments=0,
                reposts=0, reports=0)
    s.add(post)
    s.flush()
    for t in tag_list:
        s.add(PostTag(id=t + ":" + post.id, tag=t, post_id=post.id, visibility=visibility))
    s.flush()
    if original is not None:
        counters.reposted(original.id, 1)
        notices.add(s, original.author, "repost", author, original.id, "")
    _fan_out(s, cfg, post)
    return views.posts(s, [post])[0]


def _visibility(cfg, asked):
    if cfg["relationship"] == "OPEN":
        return access.PUBLIC
    chosen = cfg["defaultVisibility"]
    if cfg["visibilityChoice"] and len(asked) > 0:
        if asked not in (access.PUBLIC, access.FOLLOWERS, access.FRIENDS):
            raise Status(422, "Unknown visibility")
        chosen = asked
    if chosen == access.FRIENDS and cfg["relationship"] != "FRIEND":
        chosen = access.FOLLOWERS
    return chosen


def _check_media(s, kind, asked):
    found_ids = []
    for raw in asked or []:
        id_ = _clean(raw)
        if len(id_) > 0 and id_ not in found_ids:
            found_ids.append(id_)
    if not found_ids:
        return found_ids
    found = list(s.scalars(select(Media).where(Media.id.in_(found_ids))))
    images = 0
    videos = 0
    for m in found:
        if m.kind == "video":
            videos += 1
        else:
            images += 1
    if len(found) != len(found_ids):
        raise Status(422, "Unknown media")
    if images > kind["images"] or videos > (1 if kind["video"] else 0):
        raise Status(422, "Too much media for this type")
    return found_ids


def _fan_out(s, cfg, post):
    to = [post.author]
    if len(post.group_id) > 0:
        for m in s.scalars(select(GroupMember).where(GroupMember.group_id == post.group_id)):
            if m.username not in to:
                to.append(m.username)
    else:
        count = s.scalar(select(func.count()).select_from(Follow)
                         .where(Follow.followee == post.author, Follow.state == access.ACCEPTED))
        if count <= cfg["celebrityThreshold"]:
            friends_only = post.visibility == access.FRIENDS
            for f in s.scalars(select(Follow).where(Follow.followee == post.author, Follow.state == access.ACCEPTED)):
                if not friends_only or s.get(Follow, post.author + ":" + f.follower) is not None:
                    if f.follower not in to:
                        to.append(f.follower)
    if len(post.repost_of) > 0:
        original = s.get(Post, post.repost_of)
        if original is not None and original.author != post.author and original.author in to:
            to.remove(original.author)
    for name in to:
        s.add(InboxEntry(id=name + ":" + post.id, username=name, post_id=post.id, author=post.author,
                         created_at=post.created_at))
    s.flush()


def remove(s, username, id_, staff):
    post = s.get(Post, id_)
    if post is None:
        raise Status(404, "No such post")
    if not staff and username != post.author:
        raise Status(403, "Not your post")
    if post.state == access.LIVE:
        _set_state(s, post, access.DELETED)
    return views.posts(s, [post])[0]


def hide(s, id_):
    post = s.get(Post, id_)
    if post is None or post.state != access.LIVE:
        return False
    _set_state(s, post, access.HIDDEN)
    return True


def restore(s, id_):
    post = s.get(Post, id_)
    if post is None or post.state != access.HIDDEN:
        return False
    _set_state(s, post, access.LIVE)
    return True


def _set_state(s, post, state):
    was_live = post.state == access.LIVE
    post.state = state
    s.flush()
    if was_live and len(post.repost_of) > 0:
        counters.reposted(post.repost_of, -1)
    elif state == access.LIVE and len(post.repost_of) > 0:
        counters.reposted(post.repost_of, 1)
    keys = ["post-" + post.id]
    if state != access.LIVE:
        for m in post_text.split(post.media):
            if len(m) > 0:
                keys.append("media-" + m)
    cdn_purger.purge(keys)


def react(s, username, id_, wanted):
    cfg = network.current(s)
    _member(s, username)
    if wanted is None or len(_clean(web.string(wanted, "kind"))) == 0:
        raise Status(400, "No reaction")
    post = _visible(s, id_, access.reader(s, username, False))
    if post.state != access.LIVE:
        raise Status(404, "No such post")
    kind = _clean(web.string(wanted, "kind"))
    on = web.boolean(wanted, "on")
    if kind == "save":
        if not cfg["saves"]:
            raise Status(403, "Saving is off")
        key = username + ":" + id_
        has = s.get(SavedPost, key) is not None
        if on and not has:
            s.add(SavedPost(id=key, username=username, post_id=id_, created_at=clock.wall()))
            s.flush()
        elif not on and has:
            s.delete(s.get(SavedPost, key))
            s.flush()
        return _numbers(s, post, cfg)
    if kind not in cfg["reactions"]:
        raise Status(422, "Unknown reaction")
    key = id_ + ":" + username + ":" + kind
    has = s.get(Reaction, key) is not None
    if on and not has:
        if cfg["reactionStyle"] != "SINGLE":
            for r in list(s.scalars(select(Reaction).where(Reaction.post_id == id_, Reaction.username == username))):
                _unreact(s, post, cfg, r)
        s.add(Reaction(id=key, post_id=id_, username=username, kind=kind, created_at=clock.wall()))
        s.flush()
        counters.reacted(post.id, kind, 1, -1 if kind == "down" and cfg["reactionStyle"] == "VOTE" else 1)
        notices.add(s, post.author, "reaction", username, id_, kind)
    elif not on and has:
        _unreact(s, post, cfg, s.get(Reaction, key))
    return _numbers(s, post, cfg)


def _unreact(s, post, cfg, row):
    kind = row.kind
    s.delete(row)
    s.flush()
    counters.reacted(post.id, kind, -1, 1 if kind == "down" and cfg["reactionStyle"] == "VOTE" else -1)


def _numbers(s, post, cfg):
    return views.counts(s, [post], cfg)[0]


def comment(s, username, post_id, wanted):
    cfg = network.current(s)
    _member(s, username)
    if cfg["comments"] == "OFF":
        raise Status(403, "Comments are off")
    post = _visible(s, post_id, access.reader(s, username, False))
    if post.state != access.LIVE:
        raise Status(404, "No such post")
    text = "" if wanted is None else _clean(web.string(wanted, "text"))
    if len(text) == 0 or len(text) > 2000:
        raise Status(422, "An answer is 1 to 2000 characters")
    if post_text.has_word(text, cfg["bannedWords"]):
        raise Status(422, "The answer uses a word this network does not allow")
    raw_parent = web.string(wanted, "parentId")
    parent_id = "" if raw_parent is None else _clean(raw_parent)
    parent = None
    depth = 0
    if cfg["comments"] == "FLAT":
        parent_id = ""
    elif len(parent_id) > 0:
        parent = s.get(PostComment, parent_id)
        if parent is None or post_id != parent.post_id:
            raise Status(422, "No such answer to reply to")
        depth = parent.depth + 1
        if depth > cfg["commentDepth"]:
            raise Status(422, "Answers nest at most " + str(cfg["commentDepth"]))
    row = PostComment(id=ids.next_id(), post_id=post_id, parent_id=parent_id, author=username, body=text,
                      created_at=clock.wall(), depth=depth, state=access.LIVE)
    s.add(row)
    s.flush()
    counters.commented(post_id, 1)
    told = [username, post.author]
    notices.add(s, post.author, "reply", username, post_id, text)
    if parent is not None and parent.author not in told:
        told.append(parent.author)
        notices.add(s, parent.author, "reply", username, post_id, text)
    for name in _mentions(s, text):
        if name not in told:
            told.append(name)
            notices.add(s, name, "mention", username, post_id, text)
    return views.comments(s, [row])[0]


def _mentions(s, text):
    out = []
    at = text.find("@")
    while at >= 0:
        end = at + 1
        while end < len(text) and text[end] not in " \t\r\n,;:!?()<>\"'":
            end += 1
        name = text[at + 1:end]
        while name.endswith("."):
            name = name[:-1]
        if len(name) > 0 and name not in out and accounts.exists(s, name):
            out.append(name)
        at = text.find("@", at + 1)
    return out


def remove_comment(s, username, id_, staff):
    row = s.get(PostComment, id_)
    if row is None:
        raise Status(404, "No such answer")
    if not staff and username != row.author:
        raise Status(403, "Not your answer")
    if row.state == access.LIVE:
        row.state = access.DELETED
        s.flush()
        counters.commented(row.post_id, -1)
        answers_changed(row.post_id)
    return views.comments(s, [row])[0]


def answers_changed(post_id):
    cdn_purger.purge(["post-" + post_id])


def report(s, reporter, wanted):
    cfg = network.current(s)
    _member(s, reporter)
    if wanted is None:
        raise Status(400, "No report")
    kind = _clean(web.string(wanted, "targetKind"))
    target_id = _clean(web.string(wanted, "targetId"))
    if kind != "post" and kind != "comment":
        raise Status(422, "Report a post or a comment")
    reason = _clean(web.string(wanted, "reason"))
    if reason not in cfg["reportReasons"]:
        raise Status(422, "Unknown reason")
    post_id = target_id
    if kind == "comment":
        c = s.get(PostComment, target_id)
        if c is None:
            raise Status(404, "No such answer")
        post_id = c.post_id
    post = _visible(s, post_id, access.reader(s, reporter, False))
    for r in s.scalars(select(ContentReport).where(ContentReport.target_kind == kind,
                                                   ContentReport.target_id == target_id)):
        if r.reporter == reporter:
            return {"count": _open_reports(s, kind, target_id)}
    s.add(ContentReport(id=ids.next_id(), target_kind=kind, target_id=target_id, post_id=post_id,
                        reporter=reporter, reason=reason, created_at=clock.wall(), state="OPEN"))
    s.flush()
    s.execute(update(Post).where(Post.id == post_id).values(reports=Post.reports + 1))
    s.expire_all()
    open_ = _open_reports(s, kind, target_id)
    if kind == "post" and cfg["autoHideReports"] > 0 and open_ >= cfg["autoHideReports"] and hide(s, post_id):
        moderation.record(s, post.author, "system", "autohide", "post " + post_id + " after " + str(open_) + " reports")
    live_hub.to_staff({"type": "report", "targetKind": kind, "targetId": target_id})
    return {"count": open_}


def _open_reports(s, kind, target_id):
    return s.scalar(select(func.count()).select_from(ContentReport)
                    .where(ContentReport.target_kind == kind, ContentReport.target_id == target_id,
                           ContentReport.state == "OPEN"))


def upload(s, owner, wanted):
    from plaza.media import blob_store
    _member(s, owner)
    data64 = web.string(wanted, "dataBase64")
    if wanted is None or data64 is None:
        raise Status(400, "No media")
    ctype = _clean(web.string(wanted, "contentType"))
    image = ctype in ("image/jpeg", "image/png", "image/webp", "image/gif")
    video = ctype in ("video/mp4", "video/webm")
    if not image and not video:
        raise Status(415, "Unsupported media type")
    try:
        data = base64.b64decode(data64, validate=True)
    except (binascii.Error, ValueError):
        raise Status(400, "The data is not base64")
    if data is None or len(data) == 0:
        raise Status(400, "No data")
    if len(data) > (MAX_IMAGE if image else MAX_VIDEO):
        raise Status(413, "Too large")
    id_ = hashlib.sha256(data).hexdigest()
    row = s.get(Media, id_)
    if row is None:
        row = Media(id=id_, kind="image" if image else "video", content_type=ctype,
                    width=max(0, web.number(wanted, "width")), height=max(0, web.number(wanted, "height")),
                    bytes=len(data), owner=owner, created_at=clock.wall())
        s.add(row)
        s.flush()
    blob_store.put(id_, data)
    return views.media(row)
