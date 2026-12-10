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
package com.codenameone.examples.papercut.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import java.time.Instant;
import java.util.List;
import com.codenameone.examples.papercut.domain.ScoreRun;

/// Accepted runs.
@Repository(entity = ScoreRun.class, key = String.class)
public interface ScoreRunRepository extends CrudRepository<ScoreRun, String> {
    /// Every standing run of a mode since `since`, best first. A board keeps the
    /// first row it meets per player.
    @Query("select r from ScoreRun r where r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "order by r.score desc, r.createdAt asc, r.id asc")
    List<ScoreRun> board(@Param("mode") String mode, @Param("since") Instant since);

    // A board ranks each eligible player by their best standing run since
    // `since`: highest score, then earliest, then lowest id -- the first row
    // [#board] met per player. These ask the database for exactly those best
    // runs, so a board costs its page and not every run of the mode.
    // A run is a player's best when no standing run of theirs ranks ahead of
    // it; only accounts not banned or suspended are on a board. The predicate
    // is repeated in each query because annotation values are read as text.

    /// The best run of every eligible player, in board order.
    @Query("select r from ScoreRun r where " + "r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "and r.username in (select p.username from Profile p where p.banned = false and p.suspendedUntil <= :now) "
            + "and not exists (select o.id from ScoreRun o where o.username = r.username and o.mode = r.mode "
            + "and o.struck = false and o.createdAt >= :since and (o.score > r.score or (o.score = r.score "
            + "and (o.createdAt < r.createdAt or (o.createdAt = r.createdAt and o.id < r.id)))))" + " order by r.score desc, r.createdAt asc, r.id asc")
    List<ScoreRun> best(@Param("mode") String mode, @Param("since") Instant since, @Param("now") Instant now,
            PageRequest page);

    /// As [#best], among `me` and the players `me` has as friends. The friend
    /// set is a subquery, not a bound `in` list, which would grow with the
    /// friend count and hit the database's bind-parameter cap.
    @Query("select r from ScoreRun r where " + "r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "and r.username in (select p.username from Profile p where p.banned = false and p.suspendedUntil <= :now) "
            + "and not exists (select o.id from ScoreRun o where o.username = r.username and o.mode = r.mode "
            + "and o.struck = false and o.createdAt >= :since and (o.score > r.score or (o.score = r.score "
            + "and (o.createdAt < r.createdAt or (o.createdAt = r.createdAt and o.id < r.id)))))" + " and (r.username = :me or r.username in (select f.friend from Friend f where f.username = :me)) "
            + "order by r.score desc, r.createdAt asc, r.id asc")
    List<ScoreRun> bestAmong(@Param("mode") String mode, @Param("since") Instant since, @Param("now") Instant now,
            @Param("me") String me, PageRequest page);

    /// How many players are on the board.
    @Query("select count(r) from ScoreRun r where " + "r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "and r.username in (select p.username from Profile p where p.banned = false and p.suspendedUntil <= :now) "
            + "and not exists (select o.id from ScoreRun o where o.username = r.username and o.mode = r.mode "
            + "and o.struck = false and o.createdAt >= :since and (o.score > r.score or (o.score = r.score "
            + "and (o.createdAt < r.createdAt or (o.createdAt = r.createdAt and o.id < r.id)))))")
    Long countBest(@Param("mode") String mode, @Param("since") Instant since, @Param("now") Instant now);

    /// How many players' bests rank ahead of a run scoring `score` at `at` with id `id`.
    @Query("select count(r) from ScoreRun r where " + "r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "and r.username in (select p.username from Profile p where p.banned = false and p.suspendedUntil <= :now) "
            + "and not exists (select o.id from ScoreRun o where o.username = r.username and o.mode = r.mode "
            + "and o.struck = false and o.createdAt >= :since and (o.score > r.score or (o.score = r.score "
            + "and (o.createdAt < r.createdAt or (o.createdAt = r.createdAt and o.id < r.id)))))" + " and (r.score > :score or (r.score = :score "
            + "and (r.createdAt < :at or (r.createdAt = :at and r.id < :id))))")
    Long countAhead(@Param("mode") String mode, @Param("since") Instant since, @Param("now") Instant now,
            @Param("score") long score, @Param("at") Instant at, @Param("id") String id);

    /// `username`'s best run on the board, empty when not on it.
    @Query("select r from ScoreRun r where " + "r.mode = :mode and r.struck = false and r.createdAt >= :since "
            + "and r.username in (select p.username from Profile p where p.banned = false and p.suspendedUntil <= :now) "
            + "and not exists (select o.id from ScoreRun o where o.username = r.username and o.mode = r.mode "
            + "and o.struck = false and o.createdAt >= :since and (o.score > r.score or (o.score = r.score "
            + "and (o.createdAt < r.createdAt or (o.createdAt = r.createdAt and o.id < r.id)))))" + " and r.username = :u")
    List<ScoreRun> bestOf(@Param("mode") String mode, @Param("since") Instant since, @Param("now") Instant now,
            @Param("u") String username);

    /// `{count, longest seconds, peak multiplier}` over a player's standing runs.
    @Query("select count(r), coalesce(max(r.seconds), 0), coalesce(max(r.peakMultiplier), 0) from ScoreRun r "
            + "where r.username = :u and r.struck = false")
    Object[] totalsOf(@Param("u") String username);

    /// `{mode, best score, most gates}` per mode over a player's standing runs.
    @Query("select r.mode, max(r.score), max(r.gates) from ScoreRun r where r.username = :u and r.struck = false "
            + "group by r.mode")
    List<Object[]> bestsOf(@Param("u") String username);

    /// How many distinct days a player has a standing run of `mode` on.
    @Query("select count(distinct r.day) from ScoreRun r where r.username = :u and r.mode = :m and r.struck = false")
    Long daysOf(@Param("u") String username, @Param("m") String mode);

    @Query("select r from ScoreRun r where r.username = :u and r.struck = false order by r.createdAt asc, r.id asc")
    List<ScoreRun> of(@Param("u") String username);

    @Query("select count(r) from ScoreRun r where r.createdAt >= :since")
    Long since(@Param("since") Instant since);
}
