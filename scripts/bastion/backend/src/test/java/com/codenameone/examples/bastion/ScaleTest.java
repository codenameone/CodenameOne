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
package com.codenameone.examples.bastion;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.bastion.api.BookDto;
import com.codenameone.examples.bastion.api.NewOrderDto;
import com.codenameone.examples.bastion.domain.LedgerAccount;
import com.codenameone.examples.bastion.exchange.Exchange;
import com.codenameone.examples.bastion.exchange.ExchangeEndpoint;
import com.codenameone.examples.bastion.ledger.AccountKinds;
import com.codenameone.examples.bastion.ledger.Ledger;
import com.codenameone.examples.bastion.ledger.Leg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A book read costs the depth it shows, not every resting order: ten times
/// the open orders leaves its statements and rows where they were.
@BackendTest
class ScaleTest {
    private static final String MARKET = "TS-USD";
    private static final long PRICE = 6000000L;
    private static final long QTY = 100000L;

    @Autowired
    private Exchange exchange;
    @Autowired
    private ExchangeEndpoint endpoint;
    @Autowired
    private Ledger ledger;
    @Autowired
    private DataSource db;

    private String owner;
    private String order;

    @AfterEach
    void dropSeeds() throws Exception {
        // Cancelling releases the real order's hold through the ledger, so the
        // books still balance once the order row and its market are gone. The
        // customer's account and deposit stay: they are a funded, balanced
        // customer, and deleting one leg of a journal entry would unbalance it.
        try {
            if (order != null) {
                exchange.cancel(owner, order);
            }
        } finally {
            order = null;
            owner = null;
            Scale.cleanup(db);
        }
    }

    @Test
    void bookDoesNotGrowWithOpenOrders() throws Exception {
        // A market of this test's own, copied from a configured one, so no
        // other test's book sees the seeded orders.
        Scale.copies(db, "Market", "id = 'T1-USD'", 1, "id", "'" + MARKET + "'");
        owner = "scale-" + TestKeys.random().substring(0, 12) + "@bastion.example";
        LedgerAccount usd = ledger.open(owner, "USD", AccountKinds.CHECKING, "c");
        LedgerAccount cash = ledger.system("USD", AccountKinds.SYS_CASH);
        ledger.post(TestKeys.random(), "DEPOSIT", owner, "", Arrays.asList(
                new Leg(cash.getId(), -100000L), new Leg(usd.getId(), 100000L)));
        order = exchange.place(owner, TestKeys.random(), new NewOrderDto(MARKET, Exchange.BUY, Exchange.LIMIT,
                PRICE, QTY, 0L)).id();
        Scale.forget(db, "TradeOrder", "id = '" + order + "'");
        seed(owner, "a", 200);
        long[] first = Scale.measure(() -> assertEquals(20, endpoint.book(MARKET).bids().size()));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed(owner, "b", 2000);
        long[] again = Scale.measure(() -> {
            BookDto book = endpoint.book(MARKET);
            assertEquals(20, book.bids().size());
            assertEquals(PRICE, book.bids().get(0).price());
        });
        assertEquals(first[0], again[0]);
        assertTrue(again[1] <= first[1], again[1] + " rows, was " + first[1]);
    }

    /// `count` resting bids below the real one, one price level each.
    private void seed(String owner, String tag, int count) throws Exception {
        Scale.copies(db, "TradeOrder", "owner = '" + owner + "' AND market = '" + MARKET + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "clientKey", "'sc" + tag + "' || seq.i",
                "price", "src.price - " + ("a".equals(tag) ? "" : "1000 - ") + "seq.i");
    }
}
