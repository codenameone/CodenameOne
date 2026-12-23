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

import android.content.Intent;
import android.content.res.Configuration;
import android.util.Log;
import com.codename1.payment.Product;
import com.codename1.payment.Receipt;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;
import ru.rustore.sdk.core.tasks.OnFailureListener;
import ru.rustore.sdk.core.tasks.OnSuccessListener;
import ru.rustore.sdk.pay.RuStorePayClient;
import ru.rustore.sdk.pay.model.AcknowledgementState;
import ru.rustore.sdk.pay.model.PreferredPurchaseType;
import ru.rustore.sdk.pay.model.ProductId;
import ru.rustore.sdk.pay.model.ProductPurchase;
import ru.rustore.sdk.pay.model.ProductPurchaseParams;
import ru.rustore.sdk.pay.model.ProductPurchaseResult;
import ru.rustore.sdk.pay.model.ProductPurchaseStatus;
import ru.rustore.sdk.pay.model.ProductType;
import ru.rustore.sdk.pay.model.Purchase;
import ru.rustore.sdk.pay.model.SdkTheme;
import ru.rustore.sdk.pay.model.SubscriptionPurchase;
import ru.rustore.sdk.pay.model.SubscriptionPurchaseStatus;

/// In-app purchase over the RuStore Pay SDK, for an application whose
/// `android.billing.stores` names `rustore` and that RuStore installed.
///
/// Compiled only inside such a build; [StoreBilling] decides at run time whether
/// it runs. The console application id is the `android.rustore.consoleAppId`
/// build hint, which the builder writes into the manifest's
/// `console_app_id_value` metadata the SDK reads.
///
/// Purchases are one-step: RuStore confirms a consumable itself, so only a
/// durable or a subscription still waiting for acknowledgement is settled here.
/// A payment finished in a bank application returns through the activity's
/// new intent, which [#onNewIntent] hands to the SDK.
///
/// The receipt's order data is `{"purchaseId", "productId", "invoiceId"}`; the
/// server verifies the purchase id with RuStore's payments API.
public class RuStoreBillingSupport extends StoreBillingBase {

    private RuStorePayClient client;

    public RuStoreBillingSupport(CodenameOneActivity activity) {
        super(activity);
    }

    @Override
    protected String storeCode() {
        return Receipt.STORE_CODE_RUSTORE;
    }

    @Override
    public void initBilling() {
        if (!activity.isBillingEnabled() || client != null) {
            return;
        }
        client = RuStorePayClient.Companion.getInstance();
        Intent launch = activity.getIntent();
        if (launch != null) {
            onNewIntent(launch);
        }
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (client == null || intent == null) {
            return;
        }
        try {
            client.getIntentInteractor().proceedIntent(intent, theme());
        } catch (RuntimeException e) {
            Log.w(TAG, "RuStore could not read the intent: " + e);
        }
    }

    private SdkTheme theme() {
        int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? SdkTheme.DARK : SdkTheme.LIGHT;
    }

    @Override
    public void consumeAndAcknowlegePurchases() {
        if (client == null) {
            return;
        }
        client.getPurchaseInteractor().getPurchases(null, null, null)
                .addOnSuccessListener(new OnSuccessListener<List<Purchase>>() {
                    @Override
                    public void onSuccess(List<Purchase> list) {
                        if (list == null) {
                            return;
                        }
                        Set<String> valid = validProducts(list);
                        // Ownership ends only on a refund record the listing returns. A
                        // purchase the listing simply omits stays owned for this process:
                        // absence is not a refund, and reconciling against it would strip
                        // a purchase completed while the query was in flight.
                        for (Purchase p : list) {
                            // An id is forgotten only once a listing returns it, so a
                            // listing answered from before the payment leaves it waiting.
                            deliver(p, p.getPurchaseId() != null
                                    && freshPurchaseIds.remove(p.getPurchaseId().getValue()), valid);
                        }
                    }
                }).addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Throwable t) {
                        Log.w(TAG, "RuStore purchases query failed: " + t);
                    }
                });
    }

    /// The products the store's answer holds a valid purchase of. A refunded
    /// or ended older transaction of such a product does not end the ownership
    /// the newer one gives.
    private static Set<String> validProducts(List<Purchase> list) {
        Set<String> out = new HashSet<String>();
        for (Purchase p : list) {
            if (p instanceof ProductPurchase) {
                ProductPurchaseStatus s = ((ProductPurchase) p).getStatus();
                // CONFIRMED only: a PAID replacement is not delivered until its
                // confirmation succeeds, so it must not keep a refunded purchase
                // owned either. If it confirms, its delivery grants it again.
                if (s == ProductPurchaseStatus.CONFIRMED) {
                    out.add(((ProductPurchase) p).getProductId().getValue());
                }
            } else if (p instanceof SubscriptionPurchase
                    && ((SubscriptionPurchase) p).getStatus() == SubscriptionPurchaseStatus.ACTIVE) {
                out.add(((SubscriptionPurchase) p).getProductId().getValue());
            }
        }
        return out;
    }

    /// `valid` is what [#validProducts] found in the answer `p` came from, or
    /// null for a purchase that arrived alone.
    /// The purchases whose own read failed after payment; the listing that
    /// returns each reports it as a new purchase. Callbacks arrive on the main
    /// thread.
    private final Set<String> freshPurchaseIds = new HashSet<String>();

    private void deliver(Purchase p, boolean fresh, Set<String> valid) {
        String id = p.getPurchaseId() == null ? null : p.getPurchaseId().getValue();
        Date when = p.getPurchaseTime();
        long time = when == null ? 0 : when.getTime();
        String invoice = p.getInvoiceId() == null ? "" : String.valueOf(p.getInvoiceId().getValue());
        if (p instanceof ProductPurchase) {
            ProductPurchase pp = (ProductPurchase) p;
            String sku = pp.getProductId().getValue();
            ProductPurchaseStatus s = pp.getStatus();
            boolean consumable = pp.getProductType() == ProductType.CONSUMABLE_PRODUCT;
            productKind(sku, consumable);
            if (s == ProductPurchaseStatus.REFUNDED || s == ProductPurchaseStatus.REVERSED) {
                revoked(sku, id, false, valid != null && valid.contains(sku));
                return;
            }
            if (s != ProductPurchaseStatus.CONFIRMED && s != ProductPurchaseStatus.PAID) {
                return;
            }
            final String data = orderData(id, sku, invoice);
            if (s == ProductPurchaseStatus.PAID) {
                // A two-step purchase: the money is held, not taken. The application
                // hears of it only once the store confirms; a failed confirmation
                // leaves it PAID, and the next query tries again.
                confirmThenDeliver(pp, sku, id, time, data, consumable, fresh);
                return;
            }
            boolean settled = consumable || pp.getAcknowledgementState() != AcknowledgementState.PENDING;
            delivered(sku, id, time, data, pp, consumable, fresh, settled);
        } else if (p instanceof SubscriptionPurchase) {
            SubscriptionPurchase sp = (SubscriptionPurchase) p;
            String sku = sp.getProductId().getValue();
            SubscriptionPurchaseStatus s = sp.getStatus();
            productKind(sku, false);
            // PAUSED is RuStore's hold after a failed renewal: the user has no access
            // while it lasts, so it is neither delivered nor, being recoverable, revoked.
            if (s == SubscriptionPurchaseStatus.ACTIVE) {
                delivered(sku, id, time, orderData(id, sku, invoice), sp, false, fresh,
                        sp.getAcknowledgementState() != AcknowledgementState.PENDING);
            } else if (s == SubscriptionPurchaseStatus.PAUSED) {
                // No transaction id: owned no longer, and no cancellation reported.
                revoked(sku, null, true, valid != null && valid.contains(sku));
            } else if (s == SubscriptionPurchaseStatus.EXPIRED || s == SubscriptionPurchaseStatus.TERMINATED
                    || s == SubscriptionPurchaseStatus.CLOSED) {
                revoked(sku, id, true, valid != null && valid.contains(sku));
            }
        }
    }

    @Override
    public void purchase(final String item) {
        if (client == null) {
            failed(item, "In-app purchase is not available");
            return;
        }
        ProductPurchaseParams params = new ProductPurchaseParams(new ProductId(item), null, null, null, null, null);
        client.getPurchaseInteractor().purchase(params, PreferredPurchaseType.ONE_STEP, theme(), null)
                .addOnSuccessListener(new OnSuccessListener<ProductPurchaseResult>() {
                    @Override
                    public void onSuccess(final ProductPurchaseResult r) {
                        // The result names the purchase; its full state (status,
                        // acknowledgement, time) comes from the store.
                        if (r == null || r.getPurchaseId() == null) {
                            failed(item, "RuStore did not report the purchase");
                            return;
                        }
                        client.getPurchaseInteractor().getPurchase(r.getPurchaseId())
                                .addOnSuccessListener(new OnSuccessListener<Purchase>() {
                                    @Override
                                    public void onSuccess(Purchase p) {
                                        deliver(p, true, null);
                                    }
                                }).addOnFailureListener(new OnFailureListener() {
                                    @Override
                                    public void onFailure(Throwable t) {
                                        // The listing below delivers this one purchase as fresh,
                                        // not as a restore: it was paid for just now.
                                        freshPurchaseIds.add(r.getPurchaseId().getValue());
                                        // Paid but unread: the next resume's query delivers it. A
                                        // one-step consumable is the exception, since the store
                                        // confirms it with the payment and lists it no more; the
                                        // purchase id is the only reference to it and lives in this
                                        // callback alone. Nothing here stores it: the store's own
                                        // record, which the server reads through the payments API,
                                        // is what a customer's claim is settled against.
                                        consumeAndAcknowlegePurchases();
                                    }
                                });
                    }
                }).addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Throwable t) {
                        String n = t.getClass().getSimpleName();
                        failed(item, n.indexOf("Cancel") >= 0 ? "Purchase canceled" : describe(t));
                    }
                });
    }

    @Override
    protected void queryProducts(List<String> skus) {
        if (client == null) {
            productQueryDone();
            return;
        }
        List<ProductId> ids = new ArrayList<ProductId>();
        for (String s : skus) {
            ids.add(new ProductId(s));
        }
        client.getProductInteractor().getProducts(ids)
                .addOnSuccessListener(new OnSuccessListener<List<ru.rustore.sdk.pay.model.Product>>() {
                    @Override
                    public void onSuccess(List<ru.rustore.sdk.pay.model.Product> list) {
                        if (list != null) {
                            List<Product> out = new ArrayList<Product>();
                            for (ru.rustore.sdk.pay.model.Product p : list) {
                                String sku = p.getProductId().getValue();
                                productKind(sku, p.getType() == ProductType.CONSUMABLE_PRODUCT);
                                out.add(product(sku, p.getTitle() == null ? sku : p.getTitle().getValue(),
                                        p.getDescription() == null ? null : p.getDescription().getValue(),
                                        p.getAmountLabel() == null ? null : p.getAmountLabel().getValue()));
                            }
                            productsArrived(out);
                        }
                        productQueryDone();
                    }
                }).addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Throwable t) {
                        productQueryDone();
                    }
                });
    }

    private void confirmThenDeliver(final ProductPurchase pp, final String sku, final String id, final long time,
            final String data, final boolean consumable, final boolean fresh) {
        if (activity.getApp() == null) {
            // Confirming cannot be undone and a confirmed consumable is not listed
            // again, so it waits for an application to deliver to: the purchase
            // stays PAID and the next query finds it.
            return;
        }
        // The receipt is posted after the store confirms, never before: a receipt
        // for money that is only held would grant what a failed confirmation then
        // returns to the customer. The cost is the window between the store
        // committing and this listener running; a process that stops inside it
        // leaves a confirmed consumable the purchase list no longer names, and the
        // store's own record of the purchase id is what recovers it.
        client.getPurchaseInteractor().confirmTwoStepPurchase(pp.getPurchaseId(), null)
                .addOnSuccessListener(new OnSuccessListener<kotlin.Unit>() {
                    @Override
                    public void onSuccess(kotlin.Unit u) {
                        // Confirmed is consumed for a consumable; anything else is
                        // still to be acknowledged, which settle() does.
                        delivered(sku, id, time, data, pp, consumable, fresh, consumable);
                    }
                }).addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Throwable t) {
                        Log.w(TAG, "RuStore could not confirm " + id + ": " + t);
                        // The money is held, not taken, and the next query tries again;
                        // a purchase the user is waiting on has to hear that it did not finish.
                        if (fresh) {
                            failed(sku, "The purchase could not be confirmed");
                        }
                    }
                });
    }

    @Override
    protected void settle(String sku, final String transactionId, Object storePurchase, boolean consumable) {
        Purchase p = (Purchase) storePurchase;
        client.getPurchaseInteractor().updateAcknowledgementState(p.getPurchaseId(),
                AcknowledgementState.ACKNOWLEDGED, null).addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Throwable t) {
                        Log.w(TAG, "RuStore acknowledgement failed for " + transactionId + ": " + t);
                    }
                });
    }

    static String orderData(String purchaseId, String productId, String invoiceId) {
        try {
            JSONObject o = new JSONObject();
            o.put("purchaseId", purchaseId);
            o.put("productId", productId);
            o.put("invoiceId", invoiceId);
            return o.toString();
        } catch (JSONException e) {
            return "";
        }
    }

    private static String describe(Throwable t) {
        String m = t.getMessage();
        return m == null || m.length() == 0 ? "RuStore error (" + t.getClass().getSimpleName() + ")" : m;
    }
}
