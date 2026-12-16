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
import com.codenameone.examples.plaza.domain.InboxEntry;
import java.util.List;

/// The home feed of each member, filled when someone they follow posts.
@Repository(entity = InboxEntry.class, key = String.class)
public interface InboxEntryRepository extends CrudRepository<InboxEntry, String> {
    /// A home feed page, newest first.
    List<InboxEntry> findTop50ByUsernameAndPostIdLessThanOrderByPostIdDesc(String username, String before);
    long countByUsername(String username);
    int deleteByUsername(String username);
    int deleteByAuthor(String author);
    /// Unfollow: drop that author from one feed.
    int deleteByUsernameAndAuthor(String username, String author);
    int deleteByPostId(String postId);
}
