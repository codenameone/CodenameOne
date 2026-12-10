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
import com.codenameone.examples.reel.domain.Invoice;
import java.time.Instant;
import java.util.List;

/// The invoice rows.
@Repository(entity = Invoice.class, key = String.class)
public interface InvoiceRepository extends CrudRepository<Invoice, String> {
    List<Invoice> findByUsernameOrderByCreatedAtDesc(String username);

    List<Invoice> findByCreatedAtGreaterThan(Instant since);

    int deleteByUsername(String username);

    List<Invoice> findByTitleIdAndCreatedAtGreaterThan(String titleId, Instant since);

    /// The total of a title's invoices in a status created after `since`;
    /// null when there are none.
    @Query("select sum(i.amountCents) from Invoice i where i.titleId = :t and i.createdAt > :since "
            + "and i.status = :status")
    Long totalSince(@Param("t") String titleId, @Param("since") Instant since, @Param("status") String status);
}
