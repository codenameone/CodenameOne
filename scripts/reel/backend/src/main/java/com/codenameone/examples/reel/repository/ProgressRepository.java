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
package com.codenameone.examples.reel.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.reel.domain.Progress;

import java.util.List;

/// The progress rows.
@Repository(entity = Progress.class, key = String.class)
public interface ProgressRepository extends CrudRepository<Progress, String> {
    int deleteByUsername(String username);

    List<Progress> findTop50ByProfileIdOrderByUpdatedAtDesc(String profileId);

    List<Progress> findByProfileIdAndTitleId(String profileId, String titleId);

    List<Progress> findByTitleId(String titleId);

    long countByTitleId(String titleId);

    long countByTitleIdAndCompletedTrue(String titleId);

    /// Rows of a title watched to at least `k` percent (k > 0): completed, or
    /// `position * 100 / duration >= k` with Java's truncating division,
    /// which for a positive duration is exactly `position * 100 >= k * duration`.
    /// Written without division so no database's division semantics matter.
    @Query("select count(p) from Progress p where p.titleId = :t and (p.completed = true or "
            + "(p.durationSeconds > 0 and p.positionSeconds * 100 >= :k * p.durationSeconds))")
    Long reachedAtLeast(@Param("t") String titleId, @Param("k") int percent);

    /// Rows of a title whose truncated percentage is at least 0: completed, no
    /// duration (counted as 0%), or `position * 100 > -duration`.
    @Query("select count(p) from Progress p where p.titleId = :t and (p.completed = true or "
            + "p.durationSeconds <= 0 or p.positionSeconds * 100 > 0 - p.durationSeconds)")
    Long reachedStart(@Param("t") String titleId);

    /// Distinct profiles with progress on a title, a page at a time. The
    /// recommender wants a bounded sample of viewers, not every episode row.
    @Query("select distinct p.profileId from Progress p where p.titleId = :t order by p.profileId asc")
    List<String> viewers(@Param("t") String titleId, PageRequest page);

    List<Progress> findByProfileIdAndVideoId(String profileId, String videoId);

    int deleteByProfileIdAndTitleId(String profileId, String titleId);

    List<Progress> findByUsernameAndTitleId(String username, String titleId);
}
