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
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.plaza.domain.Notification;
import java.util.List;

/// A member's notifications.
@Repository(entity = Notification.class, key = String.class)
public interface NotificationRepository extends CrudRepository<Notification, String> {
    /// Newest first.
    List<Notification> findTop50ByUsernameAndIdLessThanOrderByIdDesc(String username, String before);
    long countByUsernameAndSeen(String username, boolean seen);
    /// Marks every notification of a member seen (was=false, seen=true).
    @Modifying
    @Query("update Notification n set n.seen = :seen where n.username = :username and n.seen = :was")
    int markAll(@Param("username") String username, @Param("was") boolean was, @Param("seen") boolean seen);
    int deleteByUsername(String username);
    int deleteByActor(String actor);
    int deleteByPostId(String postId);
}
