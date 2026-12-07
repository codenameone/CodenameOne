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
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.plaza.domain.Reaction;
import java.util.List;

/// Who reacted to what.
@Repository(entity = Reaction.class, key = String.class)
public interface ReactionRepository extends CrudRepository<Reaction, String> {
    List<Reaction> findByPostIdAndUsername(String postId, String username);
    /// A member's reactions to a page of posts.
    List<Reaction> findByUsernameAndPostIdIn(String username, List<String> postIds);
    List<Reaction> findTop100ByPostIdOrderByCreatedAtDesc(String postId);
    List<Reaction> findByUsername(String username);
    int deleteByPostId(String postId);
    int deleteByUsername(String username);

    /// When each one made since `since` was made, for the dashboard's charts.
    @Query("select x.createdAt from Reaction x where x.createdAt >= :since")
    List<Instant> createdSince(@Param("since") Instant since);
}
