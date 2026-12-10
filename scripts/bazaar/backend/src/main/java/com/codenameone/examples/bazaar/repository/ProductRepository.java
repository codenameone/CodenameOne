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

package com.codenameone.examples.bazaar.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.bazaar.domain.Product;
import java.util.List;

/// Reads and writes [Product] rows.
@Repository(entity = Product.class, key = String.class)
public interface ProductRepository extends CrudRepository<Product, String> {
    List<Product> findByStoreIdOrderByTitleAsc(String storeId);

    List<Product> findByStoreIdAndStatusOrderByTitleAsc(String storeId, String status);

    /// As above with id breaking title ties, so the catalog's whole-store
    /// snapshot and its subset/SQL reads order equal titles the same way.
    List<Product> findByStoreIdOrderByTitleAscIdAsc(String storeId);

    List<Product> findByStoreIdAndStatusOrderByTitleAscIdAsc(String storeId, String status);

    Product findByStoreIdAndHandle(String storeId, String handle);

    List<Product> findByIdIn(List<String> ids);

    /// Moves a product's rating sums by these amounts.
    @Modifying(clearAutomatically = true)
    @Query("update Product p set p.ratingTotal = p.ratingTotal + :total, "
            + "p.ratingCount = p.ratingCount + :count where p.id = :id")
    int addRating(@Param("id") String id, @Param("total") long total, @Param("count") long count);
}
