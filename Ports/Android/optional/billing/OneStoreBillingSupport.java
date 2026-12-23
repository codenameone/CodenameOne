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

import com.codename1.payment.Product;
import com.codename1.payment.Receipt;
import com.gaa.sdk.iap.AcknowledgeListener;
import com.gaa.sdk.iap.AcknowledgeParams;
import com.gaa.sdk.iap.ConsumeListener;
import com.gaa.sdk.iap.ConsumeParams;
import com.gaa.sdk.iap.IapResult;
import com.gaa.sdk.iap.IapResultListener;
import com.gaa.sdk.iap.ProductDetail;
import com.gaa.sdk.iap.ProductDetailsListener;
import com.gaa.sdk.iap.ProductDetailsParams;
import com.gaa.sdk.iap.PurchaseClient;
import com.gaa.sdk.iap.PurchaseClientStateListener;
import com.gaa.sdk.iap.PurchaseData;
import com.gaa.sdk.iap.PurchaseFlowParams;
import com.gaa.sdk.iap.PurchasesUpdatedListener;
import com.gaa.sdk.iap.QueryPurchasesListener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// In-app purchase over the ONE store IAP SDK v21, for an application whose
/// `android.billing.stores` names `onestore` and that ONE store installed.
///
/// Compiled only inside such a build (the module excludes it, since it has no
/// SDK jar); [StoreBilling] decides at run time whether it runs.
///
/// ONE store's client is shaped like Play Billing: a connection, purchases
/// delivered to one listener, consume or acknowledge within three days (or ONE
/// store refunds). The public key the client checks purchase signatures with is
/// the `android.onestore.publicKey` build hint, which the builder writes into
/// `CN1_ONESTORE_KEY` below.
public class OneStoreBillingSupport extends StoreBillingBase {

    /// Replaced by the builder with the `android.onestore.publicKey` build hint.
    static final String CN1_ONESTORE_KEY = "CN1_ONESTORE_PUBLIC_KEY";

    private PurchaseClient client;
    private boolean ready;
    private boolean connecting;
    /// What waits on the connection in flight: pairs of {then, orElse}.
    private final List<Runnable[]> waiting = new ArrayList<Runnable[]>();

    public OneStoreBillingSupport(CodenameOneActivity activity) {
        super(activity);
    }

    @Override
    protected String storeCode() {
        return Receipt.STORE_CODE_ONESTORE;
    }

    @Override
    public void initBilling() {
        if (!activity.isBillingEnabled() || client != null) {
            return;
        }
        client = PurchaseClient.newBuilder(activity).setBase64PublicKey(CN1_ONESTORE_KEY)
                .setListener(new PurchasesUpdatedListener() {
                    @Override
                    public void onPurchasesUpdated(IapResult result, List<PurchaseData> purchases) {
                        if (result.isSuccess() && purchases != null) {
                            for (PurchaseData p : purchases) {
                                deliver(p, true, null);
                            }
                        } else if (purchases != null && !purchases.isEmpty()) {
                            failed(purchases.get(0).getProductId(), result.getMessage());
                        } else {
                            failed(null, describe(result));
                        }
                    }
                }).build();
        connect(null, null);
    }

    /// `orElse` runs when the store could not be reached, so a purchase waiting
    /// on the connection hears that it failed.
    ///
    /// One connection is in flight at a time. What asks while it is joins the
    /// same answer; a second `startConnection` is not something the SDK promises
    /// to answer.
    private void connect(final Runnable then, final Runnable orElse) {
        synchronized (lock) {
            if (then != null || orElse != null) {
                waiting.add(new Runnable[] {then, orElse});
            }
            if (connecting) {
                return;
            }
            connecting = true;
        }
        client.startConnection(new PurchaseClientStateListener() {
            @Override
            public void onSetupFinished(IapResult result) {
                synchronized (lock) {
                    ready = result.isSuccess();
                }
                List<Runnable[]> waiters = takeWaiting();
                if (result.getResponseCode() == PurchaseClient.ResponseCode.RESULT_NEED_UPDATE) {
                    // The ONE store client on the device is too old; it offers the update itself.
                    client.launchUpdateOrInstallFlow(activity, new IapResultListener() {
                        @Override
                        public void onResponse(IapResult r) {
                        }
                    });
                }
                finish(waiters, result.isSuccess());
            }

            @Override
            public void onServiceDisconnected() {
                synchronized (lock) {
                    ready = false;
                }
                // Lost before it was set up: whoever waited hears that it failed.
                finish(takeWaiting(), false);
            }
        });
    }

    private List<Runnable[]> takeWaiting() {
        synchronized (lock) {
            connecting = false;
            List<Runnable[]> out = new ArrayList<Runnable[]>(waiting);
            waiting.clear();
            return out;
        }
    }

    private static void finish(List<Runnable[]> waiters, boolean connected) {
        for (Runnable[] w : waiters) {
            Runnable r = connected ? w[0] : w[1];
            if (r != null) {
                r.run();
            }
        }
    }

    private void whenReady(Runnable r) {
        whenReady(r, null);
    }

    private void whenReady(Runnable r, Runnable orElse) {
        boolean now;
        synchronized (lock) {
            now = ready;
        }
        if (client == null) {
            return;
        }
        if (now) {
            r.run();
        } else {
            connect(r, orElse);
        }
    }

    @Override
    public void consumeAndAcknowlegePurchases() {
        whenReady(new Runnable() {
            @Override
            public void run() {
                // One answer per product type. What the store no longer lists is
                // forgotten only when all three answered, so an expired subscription
                // stops reading as owned and a failed query forgets nothing.
                final Set<String> before = ownedSnapshot();
                final Set<String> listed = new HashSet<String>();
                final int[] left = {PURCHASE_TYPES.length};
                final boolean[] failed = {false};
                for (String type : PURCHASE_TYPES) {
                    query(type, before, listed, left, failed);
                }
            }
        });
    }

    /// `SUBS` is the subscription type; `AUTO` is the monthly product that came
    /// before it, which the store still lists and bills.
    private static final String[] PURCHASE_TYPES = {PurchaseClient.ProductType.INAPP,
        PurchaseClient.ProductType.SUBS, PurchaseClient.ProductType.AUTO};

    private void query(final String type, final Set<String> before, final Set<String> listed, final int[] left,
            final boolean[] failed) {
        client.queryPurchasesAsync(type, new QueryPurchasesListener() {
            @Override
            public void onPurchasesResponse(IapResult result, List<PurchaseData> purchases) {
                boolean ok = result.isSuccess() && purchases != null;
                if (ok) {
                    for (PurchaseData p : purchases) {
                        deliver(p, false, PurchaseClient.ProductType.INAPP.equals(type) ? null : type);
                    }
                }
                boolean all;
                synchronized (lock) {
                    if (ok) {
                        for (PurchaseData p : purchases) {
                            if (p != null && p.getPurchaseState() == 0) {
                                listed.add(p.getProductId());
                            }
                        }
                    } else {
                        failed[0] = true;
                    }
                    all = --left[0] == 0 && !failed[0];
                }
                if (all) {
                    // Only what was owned before the queries went out is forgotten. A
                    // product in that set that the store no longer lists and that is
                    // bought again while they run would be forgotten until the next
                    // query; the store refuses to sell what is owned, so that takes an
                    // expiry and a new purchase inside one refresh.
                    ownedOnly(listed, before);
                }
            }
        });
    }

    @Override
    public void purchase(final String item) {
        if (client == null) {
            failed(item, "In-app purchase is not available");
            return;
        }
        whenReady(new Runnable() {
            @Override
            public void run() {
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        PurchaseFlowParams params = PurchaseFlowParams.newBuilder().setProductId(item)
                                .setProductType(typeOf(item)).build();
                        IapResult r = client.launchPurchaseFlow(activity, params);
                        if (r != null && r.isFailure()) {
                            failed(item, describe(r));
                        }
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                failed(item, "ONE store is not available");
            }
        });
    }

    private boolean isSubscription(String item) {
        synchronized (lock) {
            if (subscriptions.containsKey(item)) {
                return true;
            }
        }
        return subscribedTo(item);
    }

    /// The type the store sells `item` as: what its listing or a purchase said,
    /// else `SUBS` for one bought through `subscribe()`, else a one-time product.
    private String typeOf(String item) {
        synchronized (lock) {
            String t = subscriptions.get(item);
            if (t != null) {
                return t;
            }
        }
        return subscribedTo(item) ? PurchaseClient.ProductType.SUBS : PurchaseClient.ProductType.INAPP;
    }

    /// Subscription products and which of the two subscription types each is.
    private final java.util.Map<String, String> subscriptions = new java.util.HashMap<String, String>();

    @Override
    protected void queryProducts(final List<String> skus) {
        if (client == null) {
            productQueryDone();
            return;
        }
        whenReady(new Runnable() {
            @Override
            public void run() {
                ProductDetailsParams params = ProductDetailsParams.newBuilder().setProductIdList(skus)
                        .setProductType(PurchaseClient.ProductType.ALL).build();
                client.queryProductDetailsAsync(params, new ProductDetailsListener() {
                    @Override
                    public void onProductDetailsResponse(IapResult result, List<ProductDetail> details) {
                        if (result.isSuccess() && details != null) {
                            List<Product> out = new ArrayList<Product>();
                            for (ProductDetail d : details) {
                                boolean sub = PurchaseClient.ProductType.AUTO.equals(d.getType())
                                        || PurchaseClient.ProductType.SUBS.equals(d.getType());
                                if (sub) {
                                    synchronized (lock) {
                                        subscriptions.put(d.getProductId(), d.getType());
                                    }
                                    productKind(d.getProductId(), false);
                                }
                                out.add(product(d.getProductId(), d.getTitle(), d.getTitle(), d.getPrice()));
                            }
                            productsArrived(out);
                        }
                        productQueryDone();
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                productQueryDone();
            }
        });
    }

    /// `subscriptionType` is the type of the query that found the purchase when
    /// that was a subscription query, else null: such a purchase is a
    /// subscription whatever the product listing says, and never consumed.
    private void deliver(PurchaseData p, boolean fresh, String subscriptionType) {
        boolean auto = subscriptionType != null;
        // purchaseState 0 is purchased; anything else is not paid for (yet).
        if (p == null || p.getPurchaseState() != 0) {
            return;
        }
        if (auto) {
            synchronized (lock) {
                subscriptions.put(p.getProductId(), subscriptionType);
            }
        }
        boolean sub = auto || isSubscription(p.getProductId());
        if (sub) {
            // Recorded so isConsumable answers false for it, rather than
            // falling back to the product name.
            productKind(p.getProductId(), false);
        }
        boolean consumable = !sub && isConsumable(p.getProductId());
        delivered(p.getProductId(), transactionId(p), p.getPurchaseTime(), p.getOriginalJson(), p, consumable,
                fresh, !consumable && p.isAcknowledged());
    }

    /// The purchase id, or the purchase token where the store sends no id: the
    /// token is unique per purchase, and an empty id shared by every purchase
    /// would make the second one read as already delivered.
    private static String transactionId(PurchaseData p) {
        String id = p.getPurchaseId();
        return id == null || id.length() == 0 ? p.getPurchaseToken() : id;
    }

    @Override
    protected void settle(String sku, String transactionId, Object storePurchase, boolean consumable) {
        final PurchaseData p = (PurchaseData) storePurchase;
        if (consumable) {
            client.consumeAsync(ConsumeParams.newBuilder().setPurchaseData(p).build(), new ConsumeListener() {
                @Override
                public void onConsumeResponse(IapResult result, PurchaseData data) {
                }
            });
        } else {
            client.acknowledgeAsync(AcknowledgeParams.newBuilder().setPurchaseData(p).build(),
                    new AcknowledgeListener() {
                        @Override
                        public void onAcknowledgeResponse(IapResult result, PurchaseData data) {
                        }
                    });
        }
    }

    private static String describe(IapResult r) {
        if (r == null) {
            return "ONE store did not answer";
        }
        if (r.getResponseCode() == PurchaseClient.ResponseCode.RESULT_USER_CANCELED) {
            return "Purchase canceled";
        }
        if (r.getResponseCode() == PurchaseClient.ResponseCode.RESULT_NEED_LOGIN) {
            return "Sign in to ONE store and try again";
        }
        String m = r.getMessage();
        return m == null || m.length() == 0 ? "ONE store error " + r.getResponseCode() : m;
    }

    @Override
    public void onDestroy() {
        if (client != null) {
            client.endConnection();
        }
    }
}
