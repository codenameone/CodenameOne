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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.api.CountDto;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NewGroupDto;
import com.codenameone.examples.plaza.api.NotificationDto;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.api.SocialApiServer;
import com.codenameone.examples.plaza.feed.Viewer;
import java.util.List;

/// People, groups and notices over HTTP; the rules are [Social]'s.
///
/// A profile, its follower lists and the group list are readable without
/// signing in, as a feed is, and show the relation to whoever asks. Searching
/// people, following, requests, joining and notices need a signed-in member.
@Component
public class SocialEndpoint implements SocialApiServer {
    private final Social social;

    public SocialEndpoint(Social social) {
        this.social = social;
    }

    @Override
    public ProfileCardDto person(String username) throws Exception {
        return social.person(Viewer.name(), Viewer.staff(), username);
    }

    @Override
    public ProfileCardDto follow(String username) throws Exception {
        return social.follow(Caller.name(), username);
    }

    @Override
    public ProfileCardDto unfollow(String username) throws Exception {
        return social.unfollow(Caller.name(), username);
    }

    @Override
    public ProfileCardDto accept(String username) throws Exception {
        return social.accept(Caller.name(), username);
    }

    @Override
    public ProfileCardDto decline(String username) throws Exception {
        return social.decline(Caller.name(), username);
    }

    @Override
    public List<ProfileCardDto> requests() throws Exception {
        return social.requests(Caller.name());
    }

    @Override
    public List<ProfileCardDto> followers(String username) throws Exception {
        return social.followers(Viewer.name(), Viewer.staff(), username);
    }

    @Override
    public List<ProfileCardDto> following(String username) throws Exception {
        return social.following(Viewer.name(), Viewer.staff(), username);
    }

    @Override
    public List<ProfileCardDto> search(String q) throws Exception {
        return social.search(Caller.name(), q);
    }

    @Override
    public List<GroupDto> groups() throws Exception {
        return social.groups(Viewer.name());
    }

    @Override
    public GroupDto createGroup(NewGroupDto body) throws Exception {
        return social.createGroup(Caller.name(), body == null ? null : body.name(),
                body == null ? null : body.description());
    }

    @Override
    public GroupDto join(String id) throws Exception {
        return social.join(Caller.name(), id);
    }

    @Override
    public GroupDto leave(String id) throws Exception {
        return social.leave(Caller.name(), id);
    }

    @Override
    public List<NotificationDto> notifications() throws Exception {
        return social.notifications(Caller.name());
    }

    @Override
    public CountDto markRead() throws Exception {
        return social.markRead(Caller.name());
    }
}
