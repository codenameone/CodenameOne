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
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.NameCountDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.domain.Media;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.PostComment;
import com.codenameone.examples.plaza.domain.Profile;
import com.codenameone.examples.plaza.domain.ReactionCount;
import com.codenameone.examples.plaza.repository.MediaRepository;
import com.codenameone.examples.plaza.repository.ProfileRepository;
import com.codenameone.examples.plaza.repository.ReactionCountRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Turns rows into the DTOs the app reads. A post that is not live comes back
/// as a tombstone: who and when, and nothing of what it said.
@Component
public class Views {
    private final ProfileRepository profiles;
    private final MediaRepository media;
    private final ReactionCountRepository counts;
    private final Counters pending;

    public Views(ProfileRepository profiles, MediaRepository media,
            ReactionCountRepository counts, Counters pending) {
        this.pending = pending;
        this.profiles = profiles;
        this.media = media;
        this.counts = counts;
    }

    private Map<String, Profile> authors(List<String> names) {
        Map<String, Profile> out = new HashMap<String, Profile>();
        if (names.isEmpty()) {
            return out;
        }
        List<Profile> rows = profiles.findByUsernameIn(new ArrayList<String>(new HashSet<String>(names)));
        for (int iter = 0; iter < rows.size(); iter++) {
            out.put(rows.get(iter).getUsername(), rows.get(iter));
        }
        return out;
    }

    /// The posts as DTOs, in the order given.
    public List<PostDto> posts(List<Post> rows) {
        List<String> names = new ArrayList<String>();
        Set<String> mediaIds = new HashSet<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            names.add(rows.get(iter).getAuthor());
            if (Access.LIVE.equals(rows.get(iter).getState())) {
                mediaIds.addAll(Text.split(rows.get(iter).getMedia()));
            }
        }
        Map<String, Profile> who = authors(names);
        Map<String, Media> files = new HashMap<String, Media>();
        if (!mediaIds.isEmpty()) {
            List<Media> found = media.findByIdIn(new ArrayList<String>(mediaIds));
            for (int iter = 0; iter < found.size(); iter++) {
                files.put(found.get(iter).getId(), found.get(iter));
            }
        }
        List<PostDto> out = new ArrayList<PostDto>();
        for (int iter = 0; iter < rows.size(); iter++) {
            out.add(post(rows.get(iter), who, files));
        }
        return out;
    }

    private PostDto post(Post p, Map<String, Profile> who, Map<String, Media> files) {
        Profile profile = who.get(p.getAuthor());
        boolean live = Access.LIVE.equals(p.getState());
        List<MediaDto> pictures = new ArrayList<MediaDto>();
        List<String> tags = new ArrayList<String>();
        if (live) {
            List<String> ids = Text.split(p.getMedia());
            for (int iter = 0; iter < ids.size(); iter++) {
                Media m = files.get(ids.get(iter));
                if (m != null) {
                    pictures.add(media(m));
                }
            }
            tags = Text.split(p.getTags());
        }
        return new PostDto(p.getId(), p.getType(), p.getAuthor(),
                profile == null ? p.getAuthor() : profile.getDisplayName(),
                profile == null ? "" : profile.getAvatar(), p.getCreatedAt().toEpochMilli(),
                live ? p.getTitle() : "", live ? p.getBody() : "", live ? p.getLink() : "",
                tags, pictures, p.getGroupId(), p.getRepostOf(), p.getVisibility(), p.getState());
    }

    public static MediaDto media(Media m) {
        return new MediaDto(m.getId(), m.getKind(), m.getContentType(), m.getWidth(),
                m.getHeight(), m.getBytes(), "/api/media/" + m.getId());
    }

    /// The answers as DTOs, a deleted one without its text.
    public List<CommentDto> comments(List<PostComment> rows) {
        List<String> names = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            names.add(rows.get(iter).getAuthor());
        }
        Map<String, Profile> who = authors(names);
        List<CommentDto> out = new ArrayList<CommentDto>();
        for (int iter = 0; iter < rows.size(); iter++) {
            PostComment c = rows.get(iter);
            Profile profile = who.get(c.getAuthor());
            boolean live = Access.LIVE.equals(c.getState());
            out.add(new CommentDto(c.getId(), c.getPostId(), c.getParentId(), c.getAuthor(),
                    profile == null ? c.getAuthor() : profile.getDisplayName(),
                    profile == null ? "" : profile.getAvatar(), live ? c.getBody() : "",
                    c.getCreatedAt().toEpochMilli(), c.getDepth(), c.getState()));
        }
        return out;
    }

    /// The changing numbers of these posts.
    public List<CountsDto> counts(List<Post> rows, NetworkDto config) {
        List<String> ids = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            ids.add(rows.get(iter).getId());
        }
        Map<String, Map<String, Integer>> byPost = new HashMap<String, Map<String, Integer>>();
        if (!ids.isEmpty()) {
            List<ReactionCount> found = counts.findByPostIdIn(ids);
            for (int iter = 0; iter < found.size(); iter++) {
                ReactionCount c = found.get(iter);
                Map<String, Integer> kinds = byPost.get(c.getPostId());
                if (kinds == null) {
                    kinds = new HashMap<String, Integer>();
                    byPost.put(c.getPostId(), kinds);
                }
                kinds.put(c.getKind(), Integer.valueOf(c.getTotal()));
            }
        }
        // What a reader sees is what is stored plus what is not written yet.
        Map<String, Counters.Delta> waiting = pending.pendingFor(ids);
        List<CountsDto> out = new ArrayList<CountsDto>();
        for (int iter = 0; iter < rows.size(); iter++) {
            String id = rows.get(iter).getId();
            out.add(counts(rows.get(iter), byPost.get(id), waiting.get(id), config));
        }
        return out;
    }

    /// The numbers of one post, `kinds` being its `ReactionCount`s by kind and
    /// `waiting` (null for none) the change not yet written.
    public static CountsDto counts(Post p, Map<String, Integer> stored, Counters.Delta waiting,
            NetworkDto config) {
        Map<String, Integer> kinds = stored;
        if (waiting != null && !waiting.kinds().isEmpty()) {
            kinds = new HashMap<String, Integer>();
            if (stored != null) {
                kinds.putAll(stored);
            }
            for (Map.Entry<String, Integer> e : waiting.kinds().entrySet()) {
                Integer now = kinds.get(e.getKey());
                kinds.put(e.getKey(), Integer.valueOf(
                        (now == null ? 0 : now.intValue()) + e.getValue().intValue()));
            }
        }
        List<NameCountDto> named = new ArrayList<NameCountDto>();
        for (int iter = 0; kinds != null && iter < config.reactions().size(); iter++) {
            Integer total = kinds.get(config.reactions().get(iter));
            if (total != null && total.intValue() > 0) {
                named.add(new NameCountDto(config.reactions().get(iter), total.intValue()));
            }
        }
        return new CountsDto(p.getId(), named,
                p.getScore() + (waiting == null ? 0 : waiting.score()),
                p.getComments() + (waiting == null ? 0 : waiting.comments()),
                p.getReposts() + (waiting == null ? 0 : waiting.reposts()));
    }
}
