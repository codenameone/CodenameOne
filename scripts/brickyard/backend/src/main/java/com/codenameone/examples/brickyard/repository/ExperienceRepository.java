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
package com.codenameone.examples.brickyard.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.brickyard.domain.Experience;

import java.util.List;

/// Storage for [Experience].
@Repository(entity = Experience.class, key = String.class)
public interface ExperienceRepository extends CrudRepository<Experience, String> {
    @Query("select e from Experience e where e.publishedVersion > :none order by e.visits desc, e.id asc")
    List<Experience> published(@Param("none") int none);

    /// What [#published] then filtered in Java -- access and ratings --
    /// asked of the database, with a cap, so browsing costs one page of
    /// rows and not the whole catalog.
    @Query("select e from Experience e where e.publishedVersion > 0 and e.accessLevel = :a "
            + "and e.ageRating in :r order by e.visits desc, e.id asc")
    List<Experience> browse(@Param("a") String access, @Param("r") List<String> ratings, PageRequest page);

    /// As [#browse], in one genre.
    @Query("select e from Experience e where e.publishedVersion > 0 and e.accessLevel = :a "
            + "and e.ageRating in :r and e.genre = :g order by e.visits desc, e.id asc")
    List<Experience> browseGenre(@Param("a") String access, @Param("r") List<String> ratings,
            @Param("g") String genre, PageRequest page);

    /// Newest first: what a creator just made is what they look for.
    @Query("select e from Experience e where e.owner = :owner order by e.createdAt desc, e.id asc")
    List<Experience> findByOwner(@Param("owner") String owner);
}
