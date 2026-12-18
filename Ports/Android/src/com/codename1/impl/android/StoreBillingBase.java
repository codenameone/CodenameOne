/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.impl.android;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;
import com.codename1.payment.Product;
import com.codename1.payment.PurchaseCallback;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What every store's [IBillingSupport] shares, apart from the store's SDK:
/// the product cache, the owned set, the once-only delivery of a receipt to
/// the application and the blocking product query the [IBillingSupport]
/// contract asks for.
///
/// The SDK-specific subclasses (`HuaweiBillingSupport`, `SamsungBillingSupport`,
/// `OneStoreBillingSupport`, `RuStoreBillingSupport`) live in `Ports/Android/optional/billing` and are
/// compiled only inside an application build that names their store in
/// `android.billing.stores`; this class has no SDK in it, so the port compiles
/// and analyses it like any other.
///
/// Delivery is at least once and settlement is last: a receipt reaches the
/// application (`Purchase.postReceipt`, then `PurchaseCallback.itemPurchased`)
/// before the store is told it was consumed or acknowledged, so a process that
/// dies in between gets the receipt again instead of losing the purchase; the
/// ids already delivered are remembered so a replay is settled without being
/// reported twice.
public abstract class StoreBillingBase implements IBillingSupport {

    static final String TAG = "Codename One";
    private static final String KEY_DELIVERED = "delivered";
    private static final String KEY_CANCELED = "canceled";

    /// How long a product listing waits for the store. A device without the
    /// store's client may never answer, and the caller is blocked until then.
    static final long PRODUCT_TIMEOUT_MILLIS = 20000;

    protected final CodenameOneActivity activity;
    protected final Object lock = new Object();

    // Guarded by lock: the SDKs answer on their own threads, the application
    // asks from the EDT.
    private final Map<String, Product> products = new HashMap<String, Product>();
    private final Set<String> owned = new HashSet<String>();
    private final Set<String> consumables = new HashSet<String>();
    private final Set<String> subscribed = new HashSet<String>();
    private final Set<String> durables = new HashSet<String>();
    private int productQueriesInFlight;

    protected StoreBillingBase(CodenameOneActivity activity) {
        this.activity = activity;
    }

    /// The store code receipts carry (`Receipt.STORE_CODE_*`).
    protected abstract String storeCode();

    /// Ask the store about `skus`; answer with [#productsArrived] and then
    /// [#productQueryDone], from any thread. Called with no lock held.
    protected abstract void queryProducts(List<String> skus);

    /// Tell the store a delivered receipt may be settled (consumed for a
    /// consumable, acknowledged otherwise).
    protected abstract void settle(String sku, String transactionId, Object storePurchase, boolean consumable);

    @Override
    public boolean wasPurchased(String item) {
        synchronized (lock) {
            return owned.contains(item);
        }
    }

    @Override
    public void subscribe(String item) {
        // The app said what this item is, so a store that sends the product type
        // with the purchase gets it right before any product query has run.
        synchronized (lock) {
            subscribed.add(item);
        }
        purchase(item);
    }

    /// Whether the app bought `item` through [#subscribe] in this session.
    protected boolean subscribedTo(String item) {
        synchronized (lock) {
            return subscribed.contains(item);
        }
    }

    @Override
    public boolean isConsumable(String item) {
        synchronized (lock) {
            if (consumables.contains(item)) {
                return true;
            }
            if (durables.contains(item)) {
                return false;
            }
        }
        // Unknown to the store's listing: the naming rule the Play support applies.
        return !item.endsWith("nonconsume");
    }

    @Override
    public void onDestroy() {
    }

    /// The activity received a new intent; a store whose payment can finish in
    /// another application (a bank) reads its answer here.
    public void onNewIntent(Intent intent) {
    }

    /// Record the store's word on whether `sku` is consumed on purchase.
    protected void productKind(String sku, boolean consumable) {
        synchronized (lock) {
            if (consumable) {
                consumables.add(sku);
                durables.remove(sku);
            } else {
                durables.add(sku);
                consumables.remove(sku);
            }
        }
    }

    @Override
    public Product[] getProducts(String[] skus, boolean fromCacheOnly) {
        if (!fromCacheOnly) {
            final List<String> missing = new ArrayList<String>();
            synchronized (lock) {
                for (String s : skus) {
                    if (!products.containsKey(s)) {
                        missing.add(s);
                    }
                }
                if (!missing.isEmpty()) {
                    productQueriesInFlight++;
                }
            }
            if (!missing.isEmpty()) {
                try {
                    queryProducts(missing);
                } catch (RuntimeException e) {
                    Log.e(TAG, storeCode() + " product query failed", e);
                    productQueryDone();
                }
                awaitProducts();
            }
        }
        List<Product> out = new ArrayList<Product>();
        synchronized (lock) {
            for (String s : skus) {
                Product p = products.get(s);
                if (p != null) {
                    out.add(p);
                }
            }
        }
        return out.toArray(new Product[out.size()]);
    }

    /// Cache products the store described.
    protected void productsArrived(List<Product> list) {
        synchronized (lock) {
            for (Product p : list) {
                products.put(p.getSku(), p);
            }
        }
    }

    /// The store finished answering one [#queryProducts] call, with or without
    /// products.
    protected void productQueryDone() {
        synchronized (lock) {
            if (productQueriesInFlight > 0) {
                productQueriesInFlight--;
            }
            lock.notifyAll();
        }
    }

    private void awaitProducts() {
        final long deadline = System.currentTimeMillis() + PRODUCT_TIMEOUT_MILLIS;
        Runnable wait = new Runnable() {
            @Override
            public void run() {
                synchronized (lock) {
                    while (productQueriesInFlight > 0) {
                        long left = deadline - System.currentTimeMillis();
                        if (left <= 0) {
                            // The store SDKs offer no cancel, so a late answer to this
                            // query may wake a later caller early. That caller then reads
                            // the products that have arrived, which is all a timeout
                            // promises; holding the count instead would make every later
                            // call wait out a query the store never answers.
                            productQueriesInFlight = 0;
                            return;
                        }
                        try {
                            lock.wait(left);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
            }
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            // The stores answer on this thread, so waiting here would only time out.
            return;
        }
        if (CN.isEdt()) {
            CN.invokeAndBlock(wait);
        } else {
            wait.run();
        }
    }

    /// A purchase the store reports as paid: hand it to the application once,
    /// then settle it.
    ///
    /// #### Parameters
    ///
    /// - `sku`: the product
    /// - `transactionId`: the store's id for this purchase, which de-duplicates it
    /// - `purchaseTime`: when it was paid, in milliseconds
    /// - `orderData`: what the server verifies the receipt with (see `Receipt.getOrderData`)
    /// - `storePurchase`: the SDK's object, passed back to [#settle]
    /// - `consumable`: whether the store consumes it on settlement
    /// - `fresh`: true for a purchase this session made, false for one a query found
    /// - `settled`: true when the store already holds it as consumed or acknowledged
    protected void delivered(final String sku, final String transactionId, final long purchaseTime,
            final String orderData, final Object storePurchase, final boolean consumable, final boolean fresh,
            final boolean settled) {
        synchronized (lock) {
            if (!consumable) {
                owned.add(sku);
            }
        }
        if (transactionId == null) {
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                if (activity.getApp() == null) {
                    // Not up yet: nothing recorded or settled, so the next query brings it again.
                    return;
                }
                // Checked for fresh purchases too: the owned-purchases query and the
                // purchase listener can both deliver one transaction, and a payment
                // callback can fire twice; either would credit a consumable twice.
                if (!wasReported(KEY_DELIVERED, transactionId)) {
                    long when = purchaseTime <= 0 ? System.currentTimeMillis() : purchaseTime;
                    // One a query found is a restore, not a sale: it must not count as a
                    // purchase in analytics. Neither call reports whether the receipt was
                    // stored, here or in the Play and Amazon adapters; receipt storage is
                    // the core's, and a lost one is re-fetched from the store by its id.
                    if (fresh) {
                        com.codename1.payment.Purchase.postReceipt(storeCode(), sku, transactionId, when, orderData);
                    } else {
                        com.codename1.payment.Purchase.postRestoredReceipt(storeCode(), sku, transactionId, when,
                                orderData);
                    }
                    // The marker records that the callback was made, not that the
                    // application finished granting: PurchaseCallback returns nothing to
                    // wait for. It is written only after the receipt is posted, so an
                    // application that grants from receipts loses nothing to a process
                    // that stops between the two; one that grants from itemPurchased
                    // alone has to make that grant durable before it returns, as it does
                    // with the Play and Amazon adapters.
                    markReported(KEY_DELIVERED, transactionId);
                    PurchaseCallback pc = getPurchaseCallback();
                    if (pc != null) {
                        pc.itemPurchased(sku);
                    }
                }
                if (!settled) {
                    try {
                        settle(sku, transactionId, storePurchase, consumable);
                    } catch (RuntimeException ex) {
                        // Not fatal: an unsettled purchase comes back and is recognised by its id.
                        Log.e(TAG, storeCode() + " could not settle " + transactionId, ex);
                    }
                }
            }
        });
    }

    /// A purchase the store no longer lists as owned (refunded, or a
    /// subscription that ended). Reported once per transaction.
    protected void revoked(final String sku, final String transactionId, final boolean subscription) {
        revoked(sku, transactionId, subscription, false);
    }

    /// As [#revoked(String, String, boolean)], for a status that belongs to one
    /// transaction of a product bought more than once. With `stillOwned`, the
    /// same answer of the store holds a valid purchase of the product: it stays
    /// owned, a refund of the older transaction is still reported, and a
    /// subscription that is running again is not reported as canceled.
    protected void revoked(final String sku, final String transactionId, final boolean subscription,
            boolean stillOwned) {
        if (!stillOwned) {
            synchronized (lock) {
                owned.remove(sku);
            }
        }
        if (transactionId == null || (stillOwned && subscription)) {
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                if (activity.getApp() == null || wasReported(KEY_CANCELED, transactionId)) {
                    return;
                }
                markReported(KEY_CANCELED, transactionId);
                PurchaseCallback pc = getPurchaseCallback();
                if (pc == null) {
                    return;
                }
                if (subscription) {
                    pc.subscriptionCanceled(sku);
                } else {
                    pc.itemRefunded(sku);
                }
            }
        });
    }

    /// What is owned now; pass it to [#ownedOnly(Set, Set)] with the answer of a
    /// query sent after this, so a purchase made while it ran is kept.
    protected Set<String> ownedSnapshot() {
        synchronized (lock) {
            return new HashSet<String>(owned);
        }
    }

    /// Forget what a full query no longer lists, so [#wasPurchased] follows the store:
    /// only what was owned before the query and is missing from its answer.
    protected void ownedOnly(Set<String> skus, Set<String> before) {
        synchronized (lock) {
            for (String s : before) {
                if (!skus.contains(s)) {
                    owned.remove(s);
                }
            }
        }
    }

    /// Tell the application a purchase of `sku` failed.
    protected void failed(final String sku, final String message) {
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                PurchaseCallback pc = getPurchaseCallback();
                if (pc != null) {
                    pc.itemPurchaseError(sku, message);
                }
            }
        });
    }

    /// Build a [Product] for the cache.
    protected static Product product(String sku, String title, String description, String price) {
        Product p = new Product();
        p.setSku(sku);
        p.setDisplayName(title);
        p.setDescription(description);
        p.setLocalizedPrice(price);
        return p;
    }

    public PurchaseCallback getPurchaseCallback() {
        Object app = activity.getApp();
        return app instanceof PurchaseCallback ? (PurchaseCallback) app : null;
    }

    private SharedPreferences prefs() {
        return activity.getApplicationContext().getSharedPreferences("cn1_iap_" + storeCode(), Context.MODE_PRIVATE);
    }

    private boolean wasReported(String key, String id) {
        Set<String> ids = prefs().getStringSet(key, null);
        return ids != null && ids.contains(id);
    }

    private void markReported(String key, String id) {
        SharedPreferences p = prefs();
        // The set getStringSet returns must not be modified; store a copy.
        Set<String> ids = new HashSet<String>();
        Set<String> stored = p.getStringSet(key, null);
        // Never trimmed: an id dropped here is a purchase the next restore delivers
        // again (and credits twice if it never settled). One short id per purchase
        // stays small for any real app.
        if (stored != null) {
            ids.addAll(stored);
        }
        ids.add(id);
        p.edit().putStringSet(key, ids).apply();
    }
}
