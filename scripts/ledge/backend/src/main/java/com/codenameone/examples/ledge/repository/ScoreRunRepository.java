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
import java.time.Instant;
import java.util.List;
import com.codenameone.examples.ledge.domain.ScoreRun;

/// Accepted runs.
@Repository(entity = ScoreRun.class, key = String.class)
public interface ScoreRunRepository extends CrudRepository<ScoreRun, String> {
    /// Every standing run of a level since `since`, best first: the daily's
    /// runs or the ordinary ones. A board keeps the first row it meets per
    /// player.
    @Query("select r from ScoreRun r where r.level = :level and r.daily = :daily and r.struck = false "
            + "and r.createdAt >= :since order by r.score desc, r.ticks asc, r.createdAt asc, r.id asc")
    List<ScoreRun> board(@Param("level") String level, @Param("daily") boolean daily,
            @Param("since") Instant since);

    /// One player's standing runs of a level, best first.
    @Query("select r from ScoreRun r where r.username = :u and r.level = :level and r.daily = false "
            + "and r.struck = false order by r.score desc, r.ticks asc, r.createdAt asc, r.id asc")
    List<ScoreRun> bestOf(@Param("u") String username, @Param("level") String level, PageRequest page);

    @Query("select r from ScoreRun r where r.username = :u and r.struck = false order by r.createdAt asc, r.id asc")
    List<ScoreRun> of(@Param("u") String username);

    /// The highest standing scores of any level, for the console.
    @Query("select r from ScoreRun r where r.struck = false order by r.score desc, r.id asc")
    List<ScoreRun> top(PageRequest page);

    /// A level's most recent standing runs, for the death map.
    @Query("select r from ScoreRun r where r.level = :level and r.struck = false "
            + "order by r.createdAt desc, r.id desc")
    List<ScoreRun> recent(@Param("level") String level, PageRequest page);

    /// How many daily runs a player has stored on `day`.
    @Query("select count(r) from ScoreRun r where r.username = :u and r.daily = true and r.day = :day")
    Long dailiesOn(@Param("u") String username, @Param("day") long day);

    /// A player's newest standing runs, newest first.
    @Query("select r from ScoreRun r where r.username = :u and r.struck = false order by r.createdAt desc, r.id desc")
    List<ScoreRun> newestOf(@Param("u") String username, PageRequest page);

    /// How many standing daily runs a player has, counted in the database: a
    /// player's runs grow with every day they play.
    @Query("select count(r) from ScoreRun r where r.username = :u and r.daily = true and r.struck = false")
    Long dailiesOf(@Param("u") String username);

    @Query("select count(r) from ScoreRun r where r.createdAt >= :since")
    Long since(@Param("since") Instant since);
}
