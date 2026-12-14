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
"""``Presets``: the four networks the admin console starts from."""
MICROBLOG = "microblog"
FRIENDS = "friends"
PINBOARD = "pinboard"
FORUM = "forum"

REASONS = ["spam", "harassment", "hate", "violence", "nudity", "misinformation", "other"]


def _type(id_, name, icon, title, text, text_max, images, video, link, tags, require_media, staff_only):
    return {"id": id_, "name": name, "icon": icon, "title": title, "text": text, "textMax": text_max,
            "images": images, "video": video, "link": link, "tags": tags, "requireMedia": require_media,
            "staffOnly": staff_only}


def _network(name, tagline, preset, relationship, groups, group_noun, post_types, reaction_style, reactions,
             comments, comment_depth, reposts, saves, layout, ordering, top_window_hours, hot_half_life_hours,
             default_visibility, visibility_choice, celebrity_threshold, auto_hide_reports, posts_per_hour,
             primary_color, accent_color, corner_radius):
    return {"version": 0, "name": name, "tagline": tagline, "preset": preset, "relationship": relationship,
            "groups": groups, "groupNoun": group_noun, "postTypes": post_types, "reactionStyle": reaction_style,
            "reactions": reactions, "comments": comments, "commentDepth": comment_depth, "reposts": reposts,
            "saves": saves, "layout": layout, "ordering": ordering, "topWindowHours": top_window_hours,
            "hotHalfLifeHours": hot_half_life_hours, "defaultVisibility": default_visibility,
            "visibilityChoice": visibility_choice, "celebrityThreshold": celebrity_threshold,
            "reportReasons": list(REASONS), "autoHideReports": auto_hide_reports, "bannedWords": [],
            "approveNewAccounts": False, "postsPerHour": posts_per_hour, "primaryColor": primary_color,
            "accentColor": accent_color, "cornerRadius": corner_radius}


def _announcement():
    return _type("announcement", "Announcement", "campaign", True, True, 2000, 1, False, True, False, False, True)


def all_():
    return [
        {"id": MICROBLOG, "name": "Microblog",
         "description": "Short public posts, one-way following, likes and reposts.", "network": microblog()},
        {"id": FRIENDS, "name": "Friends",
         "description": "Mutual friendships, posts for friends, a set of reactions and threads.",
         "network": friends()},
        {"id": PINBOARD, "name": "Pin board",
         "description": "Pictures on boards, laid out as a masonry wall, ordered by what is hot.",
         "network": pinboard()},
        {"id": FORUM, "name": "Forum",
         "description": "Titled threads in spaces, voted up and down, with deep replies.", "network": forum()},
    ]


def named(id_):
    for preset in all_():
        if preset["id"] == id_:
            return preset["network"]
    return None


def initial():
    return microblog()


def microblog():
    return _network("Plaza", "What is happening now", MICROBLOG, "FOLLOW", False, "group",
                    [_type("post", "Post", "edit", False, True, 280, 4, True, True, True, False, False),
                     _announcement()],
                    "SINGLE", ["like"], "FLAT", 1, True, True, "LIST", "LATEST", 24, 12, "PUBLIC", False, 1000,
                    3, 30, "#1d6fe0", "#e0461d", 12)


def friends():
    return _network("Plaza", "Keep up with your friends", FRIENDS, "FRIEND", True, "group",
                    [_type("status", "Update", "chat", False, True, 5000, 10, True, True, False, False, False),
                     _announcement()],
                    "SET", ["like", "love", "haha", "wow", "sad"], "THREADED", 2, True, True, "CARDS", "LATEST",
                    24, 12, "FRIENDS", True, 5000, 3, 20, "#3b5bdb", "#f03e3e", 14)


def pinboard():
    return _network("Plaza", "Ideas worth keeping", PINBOARD, "FOLLOW", True, "board",
                    [_type("pin", "Pin", "push_pin", True, True, 500, 1, False, True, True, True, False)],
                    "SINGLE", ["like"], "FLAT", 1, False, True, "MASONRY", "HOT", 72, 24, "PUBLIC", False, 2000,
                    3, 60, "#c92a2a", "#212529", 16)


def forum():
    return _network("Plaza", "Ask, answer, discuss", FORUM, "OPEN", True, "space",
                    [_type("thread", "Thread", "forum", True, True, 20000, 4, False, True, True, False, False),
                     _announcement()],
                    "VOTE", ["up", "down"], "THREADED", 6, False, True, "LIST", "HOT", 24, 12, "PUBLIC", False,
                    1000000, 3, 20, "#2b8a3e", "#e67700", 8)
