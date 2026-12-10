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
package com.codenameone.examples.skirmish.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.skirmish.domain.Profile;
import java.time.Instant;
import java.util.List;

@Repository(entity = Profile.class, key = String.class)
public interface ProfileRepository extends CrudRepository<Profile, String> {
    /// Locks the row for the rest of the transaction; answers 0 when there is none.
    @Modifying
    @Query("update Profile p set p.createdAt = p.createdAt where p.username = :username")
    int hold(@Param("username") String username);

    @Query("select p from Profile p where p.banned = false order by p.trophies desc, p.username asc")
    List<Profile> leaders(PageRequest page);

    @Query("select p from Profile p where p.username like :q or p.displayName like :q "
            + "order by p.lastSeen desc, p.username asc")
    List<Profile> search(@Param("q") String like, PageRequest page);

    long countByFlaggedTrue();

    /// Every player, a page at a time in username order: pass the last
    /// username of the previous page ("" for the first). Keyset paging, so a
    /// sweep over the whole table holds one page and never rescans skipped rows.
    @Query("select p from Profile p where p.username > :after order by p.username asc")
    List<Profile> after(@Param("after") String after, PageRequest page);

    /// Which of these usernames are players (the rest are bots or gone).
    @Query("select p.username from Profile p where p.username in :names")
    List<String> existing(@Param("names") List<String> names);

    @Query("select count(p) from Profile p where p.banned = true or p.suspendedUntil > :now")
    Long suspended(@Param("now") Instant now);

    /// The players a broadcast reaches, a page at a time. Banned players are
    /// never sent anything; `seenBefore` and `joinedAfter` narrow it to the
    /// lapsed and the new (pass `Instant.ofEpochMilli(Long.MAX_VALUE)` and
    /// `Instant.ofEpochMilli(Long.MIN_VALUE)` to leave them out).
    @Query("select p from Profile p where p.banned = false and p.lastSeen < :seen and p.createdAt > :joined "
            + "order by p.username asc")
    List<Profile> audience(@Param("seen") Instant seenBefore, @Param("joined") Instant joinedAfter, PageRequest page);

    @Query("select count(p) from Profile p where p.banned = false and p.lastSeen < :seen and p.createdAt > :joined")
    Long audienceSize(@Param("seen") Instant seenBefore, @Param("joined") Instant joinedAfter);

    /// Suspended, not banned, and due to be lifted by `now`.
    @Query("select p from Profile p where p.banned = false and p.suspendedUntil > :epoch and p.suspendedUntil <= :now")
    List<Profile> expiredSuspensions(@Param("epoch") Instant epoch, @Param("now") Instant now);
}
