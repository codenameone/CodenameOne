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
package com.codenameone.examples.ledge.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.ledge.domain.Attempt;
import java.time.Instant;
import java.util.List;

/// Runs that died short of the exit.
@Repository(entity = Attempt.class, key = String.class)
public interface AttemptRepository extends CrudRepository<Attempt, String> {
    /// A level's latest attempts, newest first.
    @Query("select a from Attempt a where a.level = :level order by a.createdAt desc, a.id desc")
    List<Attempt> recent(@Param("level") String level, PageRequest page);

    /// How many attempts a player left on a level since `since`.
    @Query("select count(a) from Attempt a where a.username = :u and a.level = :level and a.createdAt >= :since")
    Long countSince(@Param("u") String username, @Param("level") String level, @Param("since") Instant since);

    /// Drops attempts older than `before`.
    @Modifying
    @Query("delete from Attempt a where a.createdAt < :before")
    int prune(@Param("before") Instant before);
}
