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
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.plaza.domain.Follow;
import java.util.List;

/// Who follows whom.
@Repository(entity = Follow.class, key = String.class)
public interface FollowRepository extends CrudRepository<Follow, String> {
    /// Every follower of an account, for fan-out.
    List<Follow> findByFolloweeAndState(String followee, String state);
    /// Everyone an account follows.
    List<Follow> findByFollowerAndState(String follower, String state);
    List<Follow> findTop200ByFolloweeAndStateOrderByCreatedAtDesc(String followee, String state);
    List<Follow> findTop200ByFollowerAndStateOrderByCreatedAtDesc(String follower, String state);
    /// Which of these accounts the follower follows.
    List<Follow> findByFollowerAndFolloweeIn(String follower, List<String> followees);
    long countByFolloweeAndState(String followee, String state);
    long countByFollowerAndState(String follower, String state);
    int deleteByFollower(String follower);
    int deleteByFollowee(String followee);
}
