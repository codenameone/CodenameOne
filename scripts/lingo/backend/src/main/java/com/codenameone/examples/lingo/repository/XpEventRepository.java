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
package com.codenameone.examples.lingo.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.lingo.domain.XpEvent;
import java.util.List;

@Repository(entity = XpEvent.class, key = String.class)
public interface XpEventRepository extends CrudRepository<XpEvent, String> {
    List<XpEvent> findByDayGreaterThanEqual(int day);
    List<XpEvent> findByUsernameAndDayGreaterThanEqual(String username, int day);
    int deleteByUsername(String username);

    /// Weekly totals as `{username, xp}`, highest first and ties by name: the
    /// database sums and cuts, so a board costs its page, not the week's events.
    @Query("select e.username, sum(e.xp) from XpEvent e where e.day >= :d group by e.username "
            + "order by sum(e.xp) desc, e.username asc")
    List<Object[]> totalsSince(@Param("d") int day, PageRequest page);

    /// One learner's total since `day`.
    @Query("select coalesce(sum(e.xp), 0) from XpEvent e where e.username = :u and e.day >= :d")
    Long totalOf(@Param("u") String username, @Param("d") int day);

    /// How many learners rank ahead of a total of `xp` held by `username`.
    @Query("select count(distinct e.username) from XpEvent e where e.day >= :d and e.username in "
            + "(select x.username from XpEvent x where x.day >= :d group by x.username "
            + "having sum(x.xp) > :xp or (sum(x.xp) = :xp and x.username < :u))")
    Long countAhead(@Param("d") int day, @Param("xp") long xp, @Param("u") String username);
}
