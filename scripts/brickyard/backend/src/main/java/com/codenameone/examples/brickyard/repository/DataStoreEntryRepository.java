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
import com.codename1.orm.repository.PageRequest;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.brickyard.domain.DataStoreEntry;

import java.util.List;

/// Storage for [DataStoreEntry].
@Repository(entity = DataStoreEntry.class, key = String.class)
public interface DataStoreEntryRepository extends CrudRepository<DataStoreEntry, String> {
    @Query("select d from DataStoreEntry d where d.experienceId = :e and d.storeName = :s and d.scope = :c and d.entryKey = :k")
    List<DataStoreEntry> find(@Param("e") String experienceId, @Param("s") String store, @Param("c") String scope, @Param("k") String key);

    @Query("select d from DataStoreEntry d where d.experienceId = :e and d.storeName = :s and d.scope = :c order by d.entryKey asc")
    List<DataStoreEntry> list(@Param("e") String experienceId, @Param("s") String store, @Param("c") String scope,
            PageRequest page);

    /// The keyset continuation of [#list]: keys strictly after the cursor.
    @Query("select d from DataStoreEntry d where d.experienceId = :e and d.storeName = :s and d.scope = :c and d.entryKey > :a order by d.entryKey asc")
    List<DataStoreEntry> listAfter(@Param("e") String experienceId, @Param("s") String store, @Param("c") String scope,
            @Param("a") String after, PageRequest page);
}
