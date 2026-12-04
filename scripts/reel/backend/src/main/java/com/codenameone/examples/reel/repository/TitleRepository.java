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
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.reel.domain.Title;

import java.util.List;

/// The title rows.
@Repository(entity = Title.class, key = String.class)
public interface TitleRepository extends CrudRepository<Title, String> {
    List<Title> findByCreatorOrderByCreatedAtDesc(String creator);

    List<Title> findByStatus(String status);

    /// Titles in `status` with at least one `ready` video that is neither a
    /// trailer nor an ad: one query instead of a videos query per title.
    @Query("select t from Title t where t.status = :s and t.id in (select v.titleId from Video v "
            + "where v.status = :ready and (v.role is null or (v.role <> :trailer and v.role <> :ad)))")
    List<Title> playable(@Param("s") String status, @Param("ready") String ready,
            @Param("trailer") String trailer, @Param("ad") String ad);

    long countByStatus(String status);
}
