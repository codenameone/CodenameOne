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
package com.codenameone.examples.plaza.social;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.plaza.Ids;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.api.CountDto;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NotificationDto;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.domain.Follow;
import com.codenameone.examples.plaza.domain.GroupMember;
import com.codenameone.examples.plaza.domain.InboxEntry;
import com.codenameone.examples.plaza.domain.Notification;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.Preference;
import com.codenameone.examples.plaza.domain.Profile;
import com.codenameone.examples.plaza.domain.SocialGroup;
import com.codenameone.examples.plaza.feed.Access;
import com.codenameone.examples.plaza.feed.Text;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.repository.FollowRepository;
import com.codenameone.examples.plaza.repository.GroupMemberRepository;
import com.codenameone.examples.plaza.repository.InboxEntryRepository;
import com.codenameone.examples.plaza.repository.NotificationRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.PreferenceRepository;
import com.codenameone.examples.plaza.repository.ProfileRepository;
import com.codenameone.examples.plaza.repository.SocialGroupRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Who follows whom, the groups people join, and the notices they are sent.
///
/// What a follow means depends on the network's `relationship`: in `FOLLOW` it
/// is one-way and instant, unless the followed account is private, when it is
/// a request. In `FRIEND` it is always a request, and accepting it makes the
/// two of them friends (two accepted rows). In `OPEN` nobody follows anybody --
/// every post is public -- so a follow is refused with 409 rather than
/// accepted and ignored.
@Component
public class Social {
    static final String PENDING = "PENDING";
    private static final String LAST = "g";
    private static final int BACKFILL = 20;
    private static final int MAX_LIST = 200;
    private static final int MAX_SEARCH = 20;

    private final FollowRepository follows;
    private final ProfileRepository profiles;
    private final PreferenceRepository preferences;
    private final PostRepository posts;
    private final InboxEntryRepository inbox;
    private final GroupMemberRepository members;
    private final SocialGroupRepository groups;
    private final NotificationRepository notifications;
    private final Network network;
    private final Notices notices;
    private final Accounts accounts;
    private final Access access;

    public Social(FollowRepository follows, ProfileRepository profiles,
            PreferenceRepository preferences, PostRepository posts, InboxEntryRepository inbox,
            GroupMemberRepository members, SocialGroupRepository groups,
            NotificationRepository notifications, Network network, Notices notices,
            Accounts accounts, Access access) {
        this.follows = follows;
        this.profiles = profiles;
        this.preferences = preferences;
        this.posts = posts;
        this.inbox = inbox;
        this.members = members;
        this.groups = groups;
        this.notifications = notifications;
        this.network = network;
        this.notices = notices;
        this.accounts = accounts;
        this.access = access;
    }

    // ---- people ----

    /// The card of `username` as `viewer` (empty for a visitor) sees it.
    @Transactional(readOnly = true)
    public ProfileCardDto person(String viewer, boolean staff, String username)
            throws IOException {
        Profile profile = profiles.findById(username == null ? "" : username);
        if (profile == null || !staff && suspended(username)) {
            throw new ResponseStatusException(404, "No such person");
        }
        return card(profile, viewer);
    }

    /// `me` follows `target`, or asks to.
    @Transactional
    public ProfileCardDto follow(String me, String target) throws IOException {
        NetworkDto cfg = network.current();
        if ("OPEN".equals(cfg.relationship())) {
            throw new ResponseStatusException(409, "This network has no following");
        }
        if (me.equals(target)) {
            throw new ResponseStatusException(400, "You cannot follow yourself");
        }
        Profile profile = profiles.findById(target);
        if (profile == null || suspended(target)) {
            throw new ResponseStatusException(404, "No such person");
        }
        Follow mine = follows.findById(Follow.key(me, target));
        if (mine != null) {
            return card(profile, me);
        }
        Follow theirs = follows.findById(Follow.key(target, me));
        boolean friend = "FRIEND".equals(cfg.relationship());
        if (friend && theirs != null && PENDING.equals(theirs.getState())) {
            // They had already asked: both asked, so it is settled.
            accept(me, target);
            return card(profile, me);
        }
        boolean open = !friend && !privateAccount(target);
        Follow row = new Follow();
        row.setId(Follow.key(me, target));
        row.setFollower(me);
        row.setFollowee(target);
        row.setState(open ? Access.ACCEPTED : PENDING);
        row.setCreatedAt(Instant.now());
        follows.insert(row);
        if (open) {
            backfill(cfg, me, target);
            notices.add(target, "follow", me, "", "started following you");
        } else {
            notices.add(target, "request", me, "", "asked to follow you");
        }
        return card(profile, me);
    }

    /// `me` stops following `target`, or withdraws the request. In `FRIEND`
    /// the friendship ends for both.
    @Transactional
    public ProfileCardDto unfollow(String me, String target) throws IOException {
        NetworkDto cfg = network.current();
        Profile profile = profiles.findById(target);
        if (profile == null) {
            throw new ResponseStatusException(404, "No such person");
        }
        if (follows.findById(Follow.key(me, target)) != null) {
            follows.deleteById(Follow.key(me, target));
        }
        inbox.deleteByUsernameAndAuthor(me, target);
        if ("FRIEND".equals(cfg.relationship())) {
            if (follows.findById(Follow.key(target, me)) != null) {
                follows.deleteById(Follow.key(target, me));
            }
            inbox.deleteByUsernameAndAuthor(target, me);
        }
        return card(profile, me);
    }

    /// `me` accepts the request `requester` made.
    @Transactional
    public ProfileCardDto accept(String me, String requester) throws IOException {
        NetworkDto cfg = network.current();
        Follow asked = follows.findById(Follow.key(requester, me));
        Profile profile = profiles.findById(requester);
        if (asked == null || !PENDING.equals(asked.getState()) || profile == null) {
            throw new ResponseStatusException(404, "No such request");
        }
        asked.setState(Access.ACCEPTED);
        follows.save(asked);
        if ("FRIEND".equals(cfg.relationship())) {
            Follow back = follows.findById(Follow.key(me, requester));
            if (back == null) {
                back = new Follow();
                back.setId(Follow.key(me, requester));
                back.setFollower(me);
                back.setFollowee(requester);
                back.setState(Access.ACCEPTED);
                back.setCreatedAt(Instant.now());
                follows.insert(back);
            } else if (!Access.ACCEPTED.equals(back.getState())) {
                back.setState(Access.ACCEPTED);
                follows.save(back);
            }
        }
        // After both rows are in: friends-only posts need the pair.
        backfill(cfg, requester, me);
        if ("FRIEND".equals(cfg.relationship())) {
            backfill(cfg, me, requester);
        }
        notices.add(requester, "follow", me, "", "accepted your request");
        return card(profile, me);
    }

    /// `me` turns the request `requester` made down. They are not told.
    @Transactional
    public ProfileCardDto decline(String me, String requester) throws IOException {
        Follow asked = follows.findById(Follow.key(requester, me));
        Profile profile = profiles.findById(requester);
        if (asked == null || !PENDING.equals(asked.getState()) || profile == null) {
            throw new ResponseStatusException(404, "No such request");
        }
        follows.deleteById(asked.getId());
        return card(profile, me);
    }

    /// The requests waiting for `me`, newest first.
    @Transactional(readOnly = true)
    public List<ProfileCardDto> requests(String me) throws IOException {
        List<Follow> rows = follows.findByFolloweeAndState(me, PENDING);
        Collections.sort(rows, new Comparator<Follow>() {
            @Override
            public int compare(Follow a, Follow b) {
                return b.getCreatedAt().compareTo(a.getCreatedAt());
            }
        });
        List<String> names = new ArrayList<String>();
        for (int iter = 0; iter < rows.size() && iter < MAX_LIST; iter++) {
            names.add(rows.get(iter).getFollower());
        }
        return cards(names, me);
    }

    /// The accounts following `username`. A private account's lists are empty
    /// to anyone who does not follow it: the list does not say it has one.
    @Transactional(readOnly = true)
    public List<ProfileCardDto> followers(String viewer, boolean staff, String username)
            throws IOException {
        if (!mayList(viewer, staff, username)) {
            return new ArrayList<ProfileCardDto>();
        }
        List<Follow> rows = follows.findTop200ByFolloweeAndStateOrderByCreatedAtDesc(username,
                Access.ACCEPTED);
        List<String> names = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            names.add(rows.get(iter).getFollower());
        }
        return cards(names, viewer);
    }

    /// The accounts `username` follows; private the same way.
    @Transactional(readOnly = true)
    public List<ProfileCardDto> following(String viewer, boolean staff, String username)
            throws IOException {
        if (!mayList(viewer, staff, username)) {
            return new ArrayList<ProfileCardDto>();
        }
        List<Follow> rows = follows.findTop200ByFollowerAndStateOrderByCreatedAtDesc(username,
                Access.ACCEPTED);
        List<String> names = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            names.add(rows.get(iter).getFollowee());
        }
        return cards(names, viewer);
    }

    /// Accounts whose user name or display name starts with `q`, A-Z folded by
    /// hand, at most 20, never a suspended one. Two index range scans
    /// (`profile.search_name`, `profile.username`) and a limit, so it costs
    /// the same on a network of millions as on a sample's.
    @Transactional(readOnly = true)
    public List<ProfileCardDto> search(String viewer, String q) throws IOException {
        String needle = wildcardFree(Text.fold(q == null ? "" : q.trim()));
        List<ProfileCardDto> out = new ArrayList<ProfileCardDto>();
        if (needle.length() == 0) {
            return out;
        }
        List<Profile> found = profiles.search(needle + "%", new PageRequest(0, 40));
        for (int iter = 0; iter < found.size() && out.size() < MAX_SEARCH; iter++) {
            Profile profile = found.get(iter);
            if (!suspended(profile.getUsername())) {
                out.add(card(profile, viewer));
            }
        }
        return out;
    }

    /// `q` without the characters a LIKE pattern gives a meaning.
    private static String wildcardFree(String q) {
        StringBuilder out = new StringBuilder(q.length());
        for (int iter = 0; iter < q.length(); iter++) {
            char c = q.charAt(iter);
            if (c != '%' && c != '_' && c != '!' && c != '[') {
                out.append(c);
            }
        }
        return out.toString();
    }

    private boolean mayList(String viewer, boolean staff, String username) throws IOException {
        if (profiles.findById(username == null ? "" : username) == null) {
            throw new ResponseStatusException(404, "No such person");
        }
        if (staff || viewer.equals(username) || !privateAccount(username)) {
            return true;
        }
        Follow row = viewer.length() == 0 ? null : follows.findById(Follow.key(viewer, username));
        return row != null && Access.ACCEPTED.equals(row.getState());
    }

    private boolean suspended(String username) throws IOException {
        return !accounts.exists(username) || accounts.describe(username).suspended();
    }

    private boolean privateAccount(String username) {
        Preference row = preferences.findById(username);
        return row != null && row.isPrivateAccount();
    }

    private List<ProfileCardDto> cards(List<String> names, String viewer) throws IOException {
        List<ProfileCardDto> out = new ArrayList<ProfileCardDto>();
        if (names.isEmpty()) {
            return out;
        }
        List<Profile> rows = profiles.findByUsernameIn(names);
        Map<String, Profile> byName = new HashMap<String, Profile>();
        for (int iter = 0; iter < rows.size(); iter++) {
            byName.put(rows.get(iter).getUsername(), rows.get(iter));
        }
        for (int iter = 0; iter < names.size(); iter++) {
            Profile profile = byName.get(names.get(iter));
            if (profile != null) {
                out.add(card(profile, viewer));
            }
        }
        return out;
    }

    private ProfileCardDto card(Profile p, String viewer) {
        String name = p.getUsername();
        String relation = "NONE";
        if (viewer.equals(name)) {
            relation = "SELF";
        } else if (viewer.length() > 0) {
            Follow mine = follows.findById(Follow.key(viewer, name));
            Follow theirs = follows.findById(Follow.key(name, viewer));
            boolean mineOk = mine != null && Access.ACCEPTED.equals(mine.getState());
            boolean theirsOk = theirs != null && Access.ACCEPTED.equals(theirs.getState());
            if (mineOk && theirsOk) {
                relation = "FRIENDS";
            } else if (mineOk) {
                relation = "FOLLOWING";
            } else if (mine != null) {
                relation = "REQUESTED";
            } else if (theirs != null && PENDING.equals(theirs.getState())) {
                relation = "INCOMING";
            }
        }
        return new ProfileCardDto(name, p.getDisplayName(), p.getBio(), p.getAvatar(),
                p.getWebsite(), (int) posts.countByAuthorAndState(name, Access.LIVE),
                (int) follows.countByFolloweeAndState(name, Access.ACCEPTED),
                (int) follows.countByFollowerAndState(name, Access.ACCEPTED), relation,
                privateAccount(name));
    }

    /// Puts the followee's latest visible posts in the follower's home feed,
    /// unless the followee is a celebrity: theirs are merged when it is read.
    private void backfill(NetworkDto cfg, String follower, String followee) throws IOException {
        if (follows.countByFolloweeAndState(followee, Access.ACCEPTED)
                > cfg.celebrityThreshold()) {
            return;
        }
        Access.Reader reader = access.reader(follower, false);
        List<Post> rows = posts.findTop50ByAuthorAndStateAndIdLessThanOrderByIdDesc(followee,
                Access.LIVE, LAST);
        int added = 0;
        for (int iter = 0; iter < rows.size() && added < BACKFILL; iter++) {
            Post post = rows.get(iter);
            if (post.getGroupId().length() > 0 || !reader.canSee(post)) {
                continue;
            }
            added++;
            String key = InboxEntry.key(follower, post.getId());
            if (inbox.findById(key) == null) {
                InboxEntry entry = new InboxEntry();
                entry.setId(key);
                entry.setUsername(follower);
                entry.setPostId(post.getId());
                entry.setAuthor(followee);
                entry.setCreatedAt(post.getCreatedAt());
                inbox.insert(entry);
            }
        }
    }

    // ---- groups ----

    private void groupsOn() throws IOException {
        if (!network.current().groups()) {
            throw new ResponseStatusException(404, "This network has no groups");
        }
    }

    /// The newest groups, with whether `viewer` is in each.
    @Transactional(readOnly = true)
    public List<GroupDto> groups(String viewer) throws IOException {
        groupsOn();
        List<SocialGroup> rows = groups.findTop50ByIdLessThanOrderByIdDesc(LAST);
        List<GroupDto> out = new ArrayList<GroupDto>();
        for (int iter = 0; iter < rows.size(); iter++) {
            out.add(group(rows.get(iter), viewer));
        }
        return out;
    }

    @Transactional
    public GroupDto createGroup(String me, String name, String description) throws IOException {
        groupsOn();
        return makeGroup(me, name, description);
    }

    /// Makes a group whatever the network says about groups: the demo data
    /// has some ready for the day an administrator turns them on.
    @Transactional
    public GroupDto makeGroup(String me, String name, String description) throws IOException {
        String title = name == null ? "" : name.trim();
        String about = description == null ? "" : description.trim();
        if (title.length() < 2 || title.length() > 100) {
            throw new ResponseStatusException(422, "A name of 2 to 100 characters");
        }
        if (about.length() > 500) {
            throw new ResponseStatusException(422, "A description of at most 500 characters");
        }
        // Unique among the newest fifty: enough to stop the same group being
        // made twice in a row, without a lookup by name.
        List<SocialGroup> recent = groups.findTop50ByIdLessThanOrderByIdDesc(LAST);
        for (int iter = 0; iter < recent.size(); iter++) {
            if (recent.get(iter).getName().equalsIgnoreCase(title)) {
                throw new ResponseStatusException(409, "A group with that name exists");
            }
        }
        SocialGroup row = new SocialGroup();
        row.setId(Ids.next());
        row.setName(title);
        row.setDescription(about);
        row.setCreatedBy(me);
        row.setCreatedAt(Instant.now());
        row.setMembers(0);
        groups.insert(row);
        enter(row.getId(), me);
        return group(row, me);
    }

    @Transactional
    public GroupDto join(String me, String id) throws IOException {
        groupsOn();
        SocialGroup row = known(id);
        enter(row.getId(), me);
        return group(row, me);
    }

    @Transactional
    public GroupDto leave(String me, String id) throws IOException {
        groupsOn();
        SocialGroup row = known(id);
        String key = GroupMember.key(row.getId(), me);
        if (members.findById(key) != null) {
            members.deleteById(key);
            groups.addMembers(row.getId(), -1);
        }
        return group(row, me);
    }

    /// Puts `username` in a group; false when they already were.
    @Transactional
    public boolean enter(String groupId, String username) throws IOException {
        String key = GroupMember.key(groupId, username);
        if (members.findById(key) != null) {
            return false;
        }
        GroupMember row = new GroupMember();
        row.setId(key);
        row.setGroupId(groupId);
        row.setUsername(username);
        row.setCreatedAt(Instant.now());
        members.insert(row);
        groups.addMembers(groupId, 1);
        return true;
    }

    private SocialGroup known(String id) {
        SocialGroup row = groups.findById(id == null ? "" : id);
        if (row == null) {
            throw new ResponseStatusException(404, "No such group");
        }
        return row;
    }

    private GroupDto group(SocialGroup row, String viewer) {
        boolean joined = viewer.length() > 0
                && members.findById(GroupMember.key(row.getId(), viewer)) != null;
        return new GroupDto(row.getId(), row.getName(), row.getDescription(),
                (int) members.countByGroupId(row.getId()), joined);
    }

    // ---- notifications ----

    /// The newest fifty notices of `me`.
    @Transactional(readOnly = true)
    public List<NotificationDto> notifications(String me) throws IOException {
        List<Notification> rows = notifications.findTop50ByUsernameAndIdLessThanOrderByIdDesc(me,
                LAST);
        List<String> actors = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            String actor = rows.get(iter).getActor();
            if (actor.length() > 0 && !actors.contains(actor)) {
                actors.add(actor);
            }
        }
        Map<String, String> names = new HashMap<String, String>();
        if (!actors.isEmpty()) {
            List<Object[]> shown = profiles.displayNames(actors);
            for (int iter = 0; iter < shown.size(); iter++) {
                names.put(String.valueOf(shown.get(iter)[0]), String.valueOf(shown.get(iter)[1]));
            }
        }
        List<NotificationDto> out = new ArrayList<NotificationDto>();
        for (int iter = 0; iter < rows.size(); iter++) {
            Notification n = rows.get(iter);
            String shown = names.get(n.getActor());
            out.add(new NotificationDto(n.getId(), n.getKind(), n.getActor(),
                    shown == null ? n.getActor() : shown, n.getPostId(), n.getBody(),
                    n.getCreatedAt().toEpochMilli(), n.isSeen()));
        }
        return out;
    }

    /// Marks every notice of `me` seen.
    @Transactional
    public CountDto markRead(String me) throws IOException {
        notifications.markAll(me, false, true);
        return new CountDto(0);
    }
}
