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

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.util.Log;
import com.codename1.payment.Product;
import com.codename1.payment.Receipt;
import com.huawei.hmf.tasks.OnFailureListener;
import com.huawei.hmf.tasks.OnSuccessListener;
import com.huawei.hms.iap.Iap;
import com.huawei.hms.iap.IapApiException;
import com.huawei.hms.iap.IapClient;
import com.huawei.hms.iap.entity.ConsumeOwnedPurchaseReq;
import com.huawei.hms.iap.entity.ConsumeOwnedPurchaseResult;
import com.huawei.hms.iap.entity.InAppPurchaseData;
import com.huawei.hms.iap.entity.OrderStatusCode;
import com.huawei.hms.iap.entity.OwnedPurchasesReq;
import com.huawei.hms.iap.entity.OwnedPurchasesResult;
import com.huawei.hms.iap.entity.ProductInfo;
import com.huawei.hms.iap.entity.ProductInfoReq;
import com.huawei.hms.iap.entity.ProductInfoResult;
import com.huawei.hms.iap.entity.PurchaseIntentReq;
import com.huawei.hms.iap.entity.PurchaseIntentResult;
import com.huawei.hms.iap.entity.PurchaseResultInfo;
import com.huawei.hms.support.api.client.Status;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

/// In-app purchase over HMS In-App Purchases, for an application whose
/// `android.billing.stores` names `huawei` and that AppGallery installed.
///
/// Compiled only inside such a build; [StoreBilling] decides at run time whether
/// it runs, so a copy of the same APK installed from Play never constructs it and
/// never touches HMS.
///
/// Deliberately never calls `isEnvReady`: on a device without HMS Core that call
/// offers to install it, which is the behaviour Play's Device and Network Abuse
/// policy objects to. A purchase on such a device fails with a message instead.
///
/// The receipt's order data is `{"purchaseToken", "productId", "inAppPurchaseData",
/// "signature", "priceType"}`; the server verifies the token with Huawei's Order
/// service.
public class HuaweiBillingSupport extends StoreBillingBase {

    /// The request code of the purchase sheet's result.
    private static final int REQUEST_PURCHASE = 0x4857;

    private IapClient client;
    private final Set<String> subscriptions = new HashSet<String>();

    public HuaweiBillingSupport(CodenameOneActivity activity) {
        super(activity);
    }

    @Override
    protected String storeCode() {
        return Receipt.STORE_CODE_HUAWEI;
    }

    @Override
    public void initBilling() {
        if (!activity.isBillingEnabled() || client != null) {
            return;
        }
        client = Iap.getIapClient((Activity) activity);
    }

    @Override
    public void consumeAndAcknowlegePurchases() {
        if (client == null) {
            return;
        }
        owned(IapClient.PriceType.IN_APP_CONSUMABLE, null, new ArrayList<String>(), new ArrayList<String>());
        owned(IapClient.PriceType.IN_APP_NONCONSUMABLE, null, new ArrayList<String>(), new ArrayList<String>());
        owned(IapClient.PriceType.IN_APP_SUBSCRIPTION, null, new ArrayList<String>(), new ArrayList<String>());
    }

    /// `valid` gathers the products found validly owned on this query's pages
    /// so far, so a canceled or refunded older record on a later page does not
    /// end ownership an earlier page established. A product the complete answer
    /// no longer lists is not revoked: ownership ends only on a record the store
    /// returns saying so (canceled, refunded, or a subscription no longer
    /// valid), because absence from one listing is not a cancellation event and
    /// a query answered from a stale cache would otherwise strip real purchases.
    /// Every page is gathered before anything is delivered, so a record on a
    /// later page that keeps a product owned is known before an earlier page's
    /// ended record of it is judged. A page that fails delivers what came before.
    private void owned(final int priceType, String continuation, final List<String> allData,
            final List<String> allSigs) {
        OwnedPurchasesReq req = new OwnedPurchasesReq();
        req.setPriceType(priceType);
        if (continuation != null) {
            req.setContinuationToken(continuation);
        }
        client.obtainOwnedPurchases(req).addOnSuccessListener(new OnSuccessListener<OwnedPurchasesResult>() {
            @Override
            public void onSuccess(OwnedPurchasesResult result) {
                List<String> data = result == null ? null : result.getInAppPurchaseDataList();
                List<String> sigs = result == null ? null : result.getInAppSignature();
                if (data != null) {
                    for (int i = 0; i < data.size(); i++) {
                        allData.add(data.get(i));
                        allSigs.add(sigs != null && i < sigs.size() ? sigs.get(i) : null);
                    }
                }
                String next = result == null ? null : result.getContinuationToken();
                if (next != null && next.length() > 0) {
                    owned(priceType, next, allData, allSigs);
                } else {
                    deliverOwned(priceType, allData, allSigs);
                }
            }
        }).addOnFailureListener(new OnFailureListener() {
            @Override
            public void onFailure(Exception e) {
                // No HMS Core, no signed-in Huawei ID: nothing is owned that we can see.
                Log.w(TAG, "Huawei owned purchases query failed: " + e);
                deliverOwned(priceType, allData, allSigs);
            }
        });
    }

    private void deliverOwned(int priceType, List<String> data, List<String> sigs) {
        Set<String> valid = validProducts(data, priceType);
        for (int i = 0; i < data.size(); i++) {
            deliver(data.get(i), sigs.get(i), priceType, false, valid);
        }
    }

    @Override
    public void purchase(final String item) {
        if (client == null) {
            failed(item, "In-app purchase is not available");
            return;
        }
        final int priceType = priceTypeOf(item);
        PurchaseIntentReq req = new PurchaseIntentReq();
        req.setProductId(item);
        req.setPriceType(priceType);
        client.createPurchaseIntent(req).addOnSuccessListener(new OnSuccessListener<PurchaseIntentResult>() {
            @Override
            public void onSuccess(PurchaseIntentResult result) {
                Status status = result == null ? null : result.getStatus();
                if (status == null || !status.hasResolution()) {
                    failed(item, "Huawei did not open the purchase sheet");
                    return;
                }
                launch(item, priceType, status);
            }
        }).addOnFailureListener(new OnFailureListener() {
            @Override
            public void onFailure(Exception e) {
                if (e instanceof IapApiException
                        && ((IapApiException) e).getStatusCode() == OrderStatusCode.ORDER_PRODUCT_OWNED) {
                    // Owned but not yet consumed: settle it, then the user can buy again.
                    consumeAndAcknowlegePurchases();
                    failed(item, "This item is already owned");
                    return;
                }
                failed(item, describe(e));
            }
        });
    }

    private void launch(final String item, final int priceType, final Status status) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                activity.setIntentResultListener(new IntentResultListener() {
                    @Override
                    public void onActivityResult(int requestCode, int resultCode, Intent data) {
                        if (requestCode != REQUEST_PURCHASE) {
                            return;
                        }
                        activity.restoreIntentResultListener();
                        purchased(item, priceType, data);
                    }
                });
                try {
                    status.startResolutionForResult(activity, REQUEST_PURCHASE);
                } catch (IntentSender.SendIntentException e) {
                    activity.restoreIntentResultListener();
                    failed(item, describe(e));
                }
            }
        });
    }

    private void purchased(String item, int priceType, Intent data) {
        if (data == null) {
            failed(item, "Purchase canceled");
            return;
        }
        PurchaseResultInfo info = client.parsePurchaseResultInfoFromIntent(data);
        switch (info.getReturnCode()) {
            case OrderStatusCode.ORDER_STATE_SUCCESS:
                deliver(info.getInAppPurchaseData(), info.getInAppDataSignature(), priceType, true, null);
                break;
            case OrderStatusCode.ORDER_STATE_CANCEL:
                failed(item, "Purchase canceled");
                break;
            case OrderStatusCode.ORDER_PRODUCT_OWNED:
                consumeAndAcknowlegePurchases();
                failed(item, "This item is already owned");
                break;
            default:
                String m = info.getErrMsg();
                failed(item, m == null || m.length() == 0 ? "Huawei error " + info.getReturnCode() : m);
        }
    }

    /// The products one page of owned purchases holds a valid purchase of. A
    /// canceled or refunded older transaction of such a product does not end
    /// the ownership the newer one gives.
    private static Set<String> validProducts(List<String> data, int priceType) {
        Set<String> out = new HashSet<String>();
        for (String json : data) {
            if (json == null) {
                continue;
            }
            try {
                InAppPurchaseData p = new InAppPurchaseData(json);
                if (p.getPurchaseState() == InAppPurchaseData.PurchaseState.PURCHASED
                        && (priceType != IapClient.PriceType.IN_APP_SUBSCRIPTION || p.isSubValid())) {
                    out.add(p.getProductId());
                }
            } catch (JSONException e) {
                // Reported where the entry is delivered.
            }
        }
        return out;
    }

    /// `valid` is what [#validProducts] found in the answer `json` came from,
    /// or null for a purchase that arrived alone.
    private void deliver(String json, String signature, int priceType, boolean fresh, Set<String> valid) {
        if (json == null) {
            return;
        }
        InAppPurchaseData p;
        try {
            p = new InAppPurchaseData(json);
        } catch (JSONException e) {
            Log.e(TAG, "Unreadable Huawei purchase data", e);
            return;
        }
        // 0 is purchased; 1 canceled, 2 refunded.
        if (p.getPurchaseState() != InAppPurchaseData.PurchaseState.PURCHASED) {
            if (p.getPurchaseState() == InAppPurchaseData.PurchaseState.REFUNDED
                    || p.getPurchaseState() == InAppPurchaseData.PurchaseState.CANCELED) {
                revoked(p.getProductId(), p.getOrderID(), priceType == IapClient.PriceType.IN_APP_SUBSCRIPTION,
                        valid != null && valid.contains(p.getProductId()));
            }
            return;
        }
        boolean subscription = priceType == IapClient.PriceType.IN_APP_SUBSCRIPTION;
        if (subscription) {
            synchronized (lock) {
                subscriptions.add(p.getProductId());
            }
            if (!p.isSubValid()) {
                revoked(p.getProductId(), p.getOrderID(), true, valid != null && valid.contains(p.getProductId()));
                return;
            }
        }
        boolean consumable = priceType == IapClient.PriceType.IN_APP_CONSUMABLE;
        productKind(p.getProductId(), consumable);
        // Huawei has no acknowledgement for durables and subscriptions; only a
        // consumable is settled (consumed).
        delivered(p.getProductId(), p.getOrderID(), p.getPurchaseTime(),
                orderData(p, json, signature, priceType), p, consumable, fresh, !consumable);
    }

    static String orderData(InAppPurchaseData p, String json, String signature, int priceType) {
        try {
            JSONObject o = new JSONObject();
            o.put("purchaseToken", p.getPurchaseToken());
            o.put("productId", p.getProductId());
            o.put("priceType", priceType);
            o.put("inAppPurchaseData", json);
            o.put("signature", signature == null ? "" : signature);
            return o.toString();
        } catch (JSONException e) {
            return "";
        }
    }

    @Override
    protected void settle(String sku, String transactionId, Object storePurchase, boolean consumable) {
        if (!consumable) {
            return;
        }
        ConsumeOwnedPurchaseReq req = new ConsumeOwnedPurchaseReq();
        req.setPurchaseToken(((InAppPurchaseData) storePurchase).getPurchaseToken());
        client.consumeOwnedPurchase(req).addOnFailureListener(new OnFailureListener() {
            @Override
            public void onFailure(Exception e) {
                Log.w(TAG, "Huawei consume failed for " + transactionId + ": " + e);
            }
        }).addOnSuccessListener(new OnSuccessListener<ConsumeOwnedPurchaseResult>() {
            @Override
            public void onSuccess(ConsumeOwnedPurchaseResult r) {
            }
        });
    }

    private int priceTypeOf(String item) {
        synchronized (lock) {
            if (subscriptions.contains(item)) {
                return IapClient.PriceType.IN_APP_SUBSCRIPTION;
            }
        }
        if (subscribedTo(item)) {
            return IapClient.PriceType.IN_APP_SUBSCRIPTION;
        }
        return isConsumable(item) ? IapClient.PriceType.IN_APP_CONSUMABLE : IapClient.PriceType.IN_APP_NONCONSUMABLE;
    }

    /// One [#queryProducts] answer is three Huawei queries, one per price type;
    /// the last to answer reports done.
    @Override
    protected void queryProducts(final List<String> skus) {
        if (client == null) {
            productQueryDone();
            return;
        }
        final int[] left = {3};
        final int[] types = {IapClient.PriceType.IN_APP_CONSUMABLE, IapClient.PriceType.IN_APP_NONCONSUMABLE,
            IapClient.PriceType.IN_APP_SUBSCRIPTION};
        for (final int type : types) {
            ProductInfoReq req = new ProductInfoReq();
            req.setPriceType(type);
            req.setProductIds(skus);
            client.obtainProductInfo(req).addOnSuccessListener(new OnSuccessListener<ProductInfoResult>() {
                @Override
                public void onSuccess(ProductInfoResult r) {
                    List<ProductInfo> list = r == null ? null : r.getProductInfoList();
                    if (list != null) {
                        List<Product> out = new ArrayList<Product>();
                        for (ProductInfo i : list) {
                            if (type == IapClient.PriceType.IN_APP_SUBSCRIPTION) {
                                synchronized (lock) {
                                    subscriptions.add(i.getProductId());
                                }
                                productKind(i.getProductId(), false);
                            } else {
                                productKind(i.getProductId(), type == IapClient.PriceType.IN_APP_CONSUMABLE);
                            }
                            out.add(product(i.getProductId(), i.getProductName(), i.getProductDesc(), i.getPrice()));
                        }
                        productsArrived(out);
                    }
                    one();
                }

                private void one() {
                    boolean last;
                    synchronized (lock) {
                        last = --left[0] == 0;
                    }
                    if (last) {
                        productQueryDone();
                    }
                }
            }).addOnFailureListener(new OnFailureListener() {
                @Override
                public void onFailure(Exception e) {
                    boolean last;
                    synchronized (lock) {
                        last = --left[0] == 0;
                    }
                    if (last) {
                        productQueryDone();
                    }
                }
            });
        }
    }

    private static String describe(Exception e) {
        if (e instanceof IapApiException) {
            int code = ((IapApiException) e).getStatusCode();
            if (code == OrderStatusCode.ORDER_HWID_NOT_LOGIN) {
                return "Sign in with your HUAWEI ID and try again";
            }
            if (code == OrderStatusCode.ORDER_STATE_IAP_NOT_ACTIVATED) {
                return "In-app purchase is not enabled for this app in AppGallery Connect";
            }
            return "Huawei error " + code;
        }
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }
}
