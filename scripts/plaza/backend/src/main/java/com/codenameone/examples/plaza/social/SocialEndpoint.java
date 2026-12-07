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
import com.codenameone.examples.plaza.api.CountDto;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NewGroupDto;
import com.codenameone.examples.plaza.api.NotificationDto;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.api.SocialApiServer;
import java.util.List;

/// Placeholder until the social half is written.
@Component
public class SocialEndpoint implements SocialApiServer {
    @Override
    public ProfileCardDto person(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public ProfileCardDto follow(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public ProfileCardDto unfollow(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public ProfileCardDto accept(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public ProfileCardDto decline(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<ProfileCardDto> requests() throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<ProfileCardDto> followers(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<ProfileCardDto> following(String username) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<ProfileCardDto> search(String q) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<GroupDto> groups() throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public GroupDto createGroup(NewGroupDto body) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public GroupDto join(String id) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public GroupDto leave(String id) throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public List<NotificationDto> notifications() throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }

    @Override
    public CountDto markRead() throws Exception {
        throw new ResponseStatusException(501, "not yet");
    }
}
