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
package com.codenameone.examples.fieldline.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.fieldline.domain.Technician;

import java.util.List;

/// Technicians. `active` ones are the ones the scheduler plans for.
@Repository(entity = Technician.class, key = String.class)
public interface TechnicianRepository extends CrudRepository<Technician, String> {
    Technician findByUsername(String username);

    @Query("select t from Technician t where t.active = true order by t.name asc, t.id asc")
    List<Technician> active();

    /// What a technician sets of their own row. What the session held of it is from
    /// before, so it goes.
    @Modifying(clearAutomatically = true)
    @Query("update Technician t set t.maxDriveMinutes = :drive, t.maxMinutesPerWeek = :most where t.id = :id")
    int setLimits(@Param("id") String id, @Param("drive") int drive, @Param("most") int most);
}
