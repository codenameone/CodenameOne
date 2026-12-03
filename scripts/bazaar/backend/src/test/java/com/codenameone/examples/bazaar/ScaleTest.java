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
package com.codenameone.examples.bazaar;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.bazaar.account.Accounts;
import com.codenameone.examples.bazaar.cart.Carts;
import com.codenameone.examples.bazaar.catalog.Catalog;
import com.codenameone.examples.bazaar.checkout.Checkouts;
import com.codenameone.examples.bazaar.inventory.Inventory;
import com.codenameone.examples.bazaar.pricing.DemoPricing;
import com.codenameone.examples.bazaar.store.Stores;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A product page and the sitemap read only what they show: ten times the
/// products of a store leaves the statements of "bought together", "top
/// rated" and the visibility check where they were, and the sitemap reads
/// none of the products it does not list.
@BackendTest
class ScaleTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Stores stores;
    @Autowired
    private DemoPricing pricing;
    @Autowired
    private Inventory inventory;
    @Autowired
    private Carts carts;
    @Autowired
    private Checkouts checkouts;
    @Autowired
    private Catalog catalog;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void productPageDoesNotGrowWithTheStoresOtherProducts() throws Exception {
        final Shop s = new Shop("sc-page", 300, accounts, stores, pricing, db, inventory, carts,
                checkouts, mvc);
        final String store = text("SELECT handle FROM store WHERE id = ?", s.storeId);
        final String handle = text("SELECT handle FROM product WHERE id = ?", s.productId);
        seed(s, "a", 200, "ACTIVE");
        long[] together = Scale.measure(() -> catalog.together(s.productId, 4));
        long[] top = Scale.measure(() -> assertEquals(4, catalog.topRated(store, 4, null).size()));
        long[] page = Scale.measure(() -> catalog.publicProductByHandle(store, handle));
        assertTrue(together[0] > 0 && top[0] > 0 && page[0] > 0, "the probe saw no statements");
        seed(s, "b", 2000, "ACTIVE");
        assertEquals(2201L, count("store_id = '" + s.storeId + "' AND status = 'ACTIVE'"));
        long[] together2 = Scale.measure(() -> catalog.together(s.productId, 4));
        assertEquals(together[0], together2[0]);
        assertTrue(together2[1] <= together[1], together2[1] + " rows, was " + together[1]);
        // Top rated ranks every listed product by two numbers, so its rows
        // follow the catalog; what it resolves into cards does not.
        assertEquals(top[0], Scale.measure(() -> assertEquals(4, catalog.topRated(store, 4, null).size()))[0]);
        long[] page2 = Scale.measure(() -> catalog.publicProductByHandle(store, handle));
        assertEquals(page[0], page2[0]);
        assertTrue(page2[1] <= page[1], page2[1] + " rows, was " + page[1]);
    }

    @Test
    void sitemapReadsNoneOfTheProductsItDoesNotList() throws Exception {
        final Shop s = new Shop("sc-map", 300, accounts, stores, pricing, db, inventory, carts,
                checkouts, mvc);
        seed(s, "c", 200, "ARCHIVED");
        final int listed = catalog.listedProducts(s.storeId).size();
        assertTrue(listed > 0, "the sitemap lists nothing");
        long[] first = Scale.measure(() -> assertEquals(listed, catalog.listedProducts(s.storeId).size()));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed(s, "d", 2000, "ARCHIVED");
        seed(s, "e", 2000, "DRAFT");
        assertEquals(4200L, count("store_id = '" + s.storeId + "' AND status <> 'ACTIVE'"));
        long[] second = Scale.measure(() -> assertEquals(listed, catalog.listedProducts(s.storeId).size()));
        assertEquals(first[0], second[0]);
        assertTrue(second[1] <= first[1], second[1] + " rows, was " + first[1]);
    }

    private String text(String sql, String arg) throws Exception {
        return String.valueOf(((Map) db.query(sql, new Object[] {arg}).get(0)).get("handle"));
    }

    private long count(String where) throws Exception {
        List rs = db.query("SELECT COUNT(*) AS n FROM product WHERE " + where, new Object[0]);
        return ((Number) ((Map) rs.get(0)).get("n")).longValue();
    }

    /// `count` copies of the shop's product, in `status`.
    private void seed(Shop s, String tag, int count, String status) throws Exception {
        Scale.copies(db, "Product", "id = '" + s.productId + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "handle", "'sc" + tag + "-' || seq.i",
                "status", "'" + status + "'");
    }
}
