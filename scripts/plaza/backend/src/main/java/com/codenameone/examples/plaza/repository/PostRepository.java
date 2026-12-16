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
package com.codenameone.examples.plaza.repository;

import com.codename1.orm.repository.CrudRepository;
import java.time.Instant;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.plaza.domain.Post;
import java.util.List;

/// Posts. Ids are time ordered hex, so "IdLessThan ... OrderByIdDesc" pages newest first; pass "g" as the first cursor (it sorts after every hex id).
@Repository(entity = Post.class, key = String.class)
public interface PostRepository extends CrudRepository<Post, String> {
    List<Post> findByIdIn(List<String> ids);
    /// A profile page, newest first.
    List<Post> findTop50ByAuthorAndStateAndIdLessThanOrderByIdDesc(String author, String state, String before);
    /// A profile page for a viewer who may see only public posts.
    List<Post> findTop50ByAuthorAndVisibilityAndStateAndIdLessThanOrderByIdDesc(String author, String visibility, String state, String before);
    /// A group feed.
    List<Post> findTop50ByGroupIdAndStateAndIdLessThanOrderByIdDesc(String groupId, String state, String before);
    /// The global feed.
    List<Post> findTop50ByVisibilityAndStateAndIdLessThanOrderByIdDesc(String visibility, String state, String before);
    /// Posts in one state, for moderation.
    List<Post> findTop50ByStateAndIdLessThanOrderByIdDesc(String state, String before);
    /// Everything an author wrote, for account cleanup.
    List<Post> findByAuthor(String author);
    /// The reposts of a post.
    List<Post> findByRepostOf(String repostOf);
    long countByAuthorAndState(String author, String state);
    int deleteByAuthor(String author);
    /// Counter updates are atomic in the database.
    @Modifying
    @Query("update Post p set p.reactions = p.reactions + :delta where p.id = :id")
    int addReactions(@Param("id") String id, @Param("delta") int delta);
    @Modifying
    @Query("update Post p set p.comments = p.comments + :delta where p.id = :id")
    int addComments(@Param("id") String id, @Param("delta") int delta);
    @Modifying
    @Query("update Post p set p.reposts = p.reposts + :delta where p.id = :id")
    int addReposts(@Param("id") String id, @Param("delta") int delta);
    @Modifying
    @Query("update Post p set p.reports = p.reports + :delta where p.id = :id")
    int addReports(@Param("id") String id, @Param("delta") int delta);
    @Modifying
    @Query("update Post p set p.score = p.score + :delta where p.id = :id")
    int addScore(@Param("id") String id, @Param("delta") int delta);
    /// Hands the posts of a closed account to another author name.
    @Modifying
    @Query("update Post p set p.author = :to where p.author = :from")
    int reassign(@Param("from") String from, @Param("to") String to);

    /// Every post of a visibility, tombstones included, so a page of ids never
    /// changes when a post is taken down.
    List<Post> findTop50ByVisibilityAndIdLessThanOrderByIdDesc(String visibility, String before);

    /// An author's posts of every state.
    List<Post> findTop50ByAuthorAndIdLessThanOrderByIdDesc(String author, String before);

    /// An author's posts of the given visibilities, of every state.
    List<Post> findTop50ByAuthorAndVisibilityInAndIdLessThanOrderByIdDesc(String author,
            List<String> visibilities, String before);

    /// A group's posts of every state.
    List<Post> findTop50ByGroupIdAndIdLessThanOrderByIdDesc(String groupId, String before);

    /// How many posts an author made after the post with this id.
    long countByAuthorAndIdGreaterThan(String author, String after);

    /// When each one made since `since` was made, for the dashboard's charts.
    @Query("select x.createdAt from Post x where x.createdAt >= :since")
    List<Instant> createdSince(@Param("since") Instant since);
}
