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

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.domain.Follow;
import com.codenameone.examples.plaza.domain.GroupMember;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.Preference;
import com.codenameone.examples.plaza.repository.FollowRepository;
import com.codenameone.examples.plaza.repository.GroupMemberRepository;
import com.codenameone.examples.plaza.repository.PreferenceRepository;

import java.util.HashMap;
import java.util.Map;

/// Who may see which post. A [Reader] is made per request and remembers what it
/// has looked up, so a page of fifty posts by five authors asks five questions.
@Component
public class Access {
    public static final String ACCEPTED = "ACCEPTED";
    public static final String PUBLIC = "PUBLIC";
    public static final String FOLLOWERS = "FOLLOWERS";
    public static final String FRIENDS = "FRIENDS";
    public static final String LIVE = "live";
    public static final String DELETED = "deleted";
    public static final String HIDDEN = "hidden";

    private final FollowRepository follows;
    private final GroupMemberRepository members;
    private final PreferenceRepository preferences;

    public Access(FollowRepository follows, GroupMemberRepository members,
            PreferenceRepository preferences) {
        this.follows = follows;
        this.members = members;
        this.preferences = preferences;
    }

    /// The reader for this request: `name` is empty for a visitor.
    public Reader reader(String name, boolean staff) {
        return new Reader(name == null ? "" : name, staff);
    }

    /// The reader for the current caller.
    public Reader reader() {
        return reader(Viewer.name(), Viewer.staff());
    }

    /// One request's reader.
    public final class Reader {
        private final String name;
        private final boolean staff;
        private final Map<String, Boolean> following = new HashMap<String, Boolean>();
        private final Map<String, Boolean> followedBy = new HashMap<String, Boolean>();
        private final Map<String, Boolean> privates = new HashMap<String, Boolean>();
        private final Map<String, Boolean> joined = new HashMap<String, Boolean>();

        Reader(String name, boolean staff) {
            this.name = name;
            this.staff = staff;
        }

        public String name() {
            return name;
        }

        public boolean staff() {
            return staff;
        }

        public boolean signedIn() {
            return name.length() > 0;
        }

        /// Whether the reader follows `author` and was accepted.
        public boolean follows(String author) {
            Boolean known = following.get(author);
            if (known == null) {
                Follow row = signedIn() ? follows.findById(Follow.key(name, author)) : null;
                known = Boolean.valueOf(row != null && ACCEPTED.equals(row.getState()));
                following.put(author, known);
            }
            return known.booleanValue();
        }

        /// Whether `author` follows the reader back, accepted.
        public boolean followedBy(String author) {
            Boolean known = followedBy.get(author);
            if (known == null) {
                Follow row = signedIn() ? follows.findById(Follow.key(author, name)) : null;
                known = Boolean.valueOf(row != null && ACCEPTED.equals(row.getState()));
                followedBy.put(author, known);
            }
            return known.booleanValue();
        }

        /// Whether the two follow each other.
        public boolean friendOf(String author) {
            return follows(author) && followedBy(author);
        }

        public boolean privateAccount(String author) {
            Boolean known = privates.get(author);
            if (known == null) {
                Preference row = preferences.findById(author);
                known = Boolean.valueOf(row != null && row.isPrivateAccount());
                privates.put(author, known);
            }
            return known.booleanValue();
        }

        public boolean inGroup(String groupId) {
            Boolean known = joined.get(groupId);
            if (known == null) {
                known = Boolean.valueOf(signedIn()
                        && members.findById(GroupMember.key(groupId, name)) != null);
                joined.put(groupId, known);
            }
            return known.booleanValue();
        }

        /// The visibilities of an author's posts this reader may see.
        public java.util.List<String> visibilitiesOf(String author) {
            java.util.List<String> out = new java.util.ArrayList<String>();
            if (privateAccount(author) && !follows(author)) {
                return out;
            }
            out.add(PUBLIC);
            if (follows(author)) {
                out.add(FOLLOWERS);
                if (followedBy(author)) {
                    out.add(FRIENDS);
                }
            }
            return out;
        }

        /// Whether the post (or its tombstone) may be shown to this reader.
        // tag::plaza-can-see[]
        public boolean canSee(Post post) {
            String author = post.getAuthor();
            if (staff || signedIn() && name.equals(author)) {
                return true;
            }
            if (privateAccount(author) && !follows(author)) {
                return false;
            }
            String visibility = post.getVisibility();
            if (FOLLOWERS.equals(visibility)) {
                return follows(author);
            }
            if (FRIENDS.equals(visibility)) {
                return friendOf(author);
            }
            return post.getGroupId().length() == 0 || PUBLIC.equals(visibility) || inGroup(post.getGroupId());
        }
        // end::plaza-can-see[]
    }
}
