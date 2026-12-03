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
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.brickyard.domain.LeaderboardEntry;

import com.codename1.orm.repository.PageRequest;

import java.util.List;

/// Storage for [LeaderboardEntry].
@Repository(entity = LeaderboardEntry.class, key = String.class)
public interface LeaderboardEntryRepository extends CrudRepository<LeaderboardEntry, String> {
    List<LeaderboardEntry> findByExperienceId(String experienceId);

    @Query("select l from LeaderboardEntry l where l.experienceId = :e and l.stat = :s and l.dayStart >= :from")
    List<LeaderboardEntry> since(@Param("e") String experienceId, @Param("s") String stat, @Param("from") long from);

    /// The distinct stats an experience has entries for, sorted.
    @Query("select distinct l.stat from LeaderboardEntry l where l.experienceId = :e order by l.stat asc")
    List<String> statNames(@Param("e") String experienceId);

    /// Per-player totals since `from` as `{userId, sum}`, highest first and
    /// ties by user id: the database sums and cuts, so a board costs its
    /// page and not every entry the stat ever had.
    @Query("select l.userId, sum(l.statValue) from LeaderboardEntry l where l.experienceId = :e and l.stat = :s "
            + "and l.dayStart >= :from group by l.userId order by sum(l.statValue) desc, l.userId asc")
    List<Object[]> totals(@Param("e") String experienceId, @Param("s") String stat, @Param("from") long from,
            PageRequest page);

    /// As [#totals], limited to `me` and the users `me` has as friends. The
    /// friend set is a subquery rather than a bound `in` list: a list grows
    /// with the friend count and hits the database's bind-parameter cap,
    /// while chunking it would rank and limit per chunk, not over the set.
    @Query("select l.userId, sum(l.statValue) from LeaderboardEntry l where l.experienceId = :e and l.stat = :s "
            + "and l.dayStart >= :from and (l.userId = :me or l.userId in "
            + "(select f.friend from Friend f where f.username = :me)) group by l.userId "
            + "order by sum(l.statValue) desc, l.userId asc")
    List<Object[]> totalsOfFriends(@Param("e") String experienceId, @Param("s") String stat, @Param("from") long from,
            @Param("me") String me, PageRequest page);

    @Query("select l from LeaderboardEntry l where l.experienceId = :e and l.stat = :s and l.userId = :u and l.dayStart = :d")
    List<LeaderboardEntry> day(@Param("e") String experienceId, @Param("s") String stat, @Param("u") String userId, @Param("d") long day);
}
