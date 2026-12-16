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
import com.samsung.android.sdk.iap.lib.constants.HelperDefine;
import com.samsung.android.sdk.iap.lib.helper.IapHelper;
import com.samsung.android.sdk.iap.lib.listener.OnAcknowledgePurchasesListener;
import com.samsung.android.sdk.iap.lib.listener.OnConsumePurchasedItemsListener;
import com.samsung.android.sdk.iap.lib.listener.OnGetOwnedListListener;
import com.samsung.android.sdk.iap.lib.listener.OnGetProductsDetailsListener;
import com.samsung.android.sdk.iap.lib.listener.OnPaymentListener;
import com.samsung.android.sdk.iap.lib.vo.AcknowledgeVo;
import com.samsung.android.sdk.iap.lib.vo.ConsumeVo;
import com.samsung.android.sdk.iap.lib.vo.ErrorVo;
import com.samsung.android.sdk.iap.lib.vo.OwnedProductVo;
import com.samsung.android.sdk.iap.lib.vo.ProductVo;
import com.samsung.android.sdk.iap.lib.vo.PurchaseVo;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/// In-app purchase over Samsung IAP 6, for an application whose
/// `android.billing.stores` names `samsung` and that Galaxy Store installed.
///
/// Compiled only inside such a build; [StoreBilling] decides at run time whether
/// it runs. The operation mode is the `android.samsung.iapMode` build hint
/// (`production`, `test`, `testFailure`), written into `CN1_SAMSUNG_MODE` by
/// the builder; a build that leaves it alone charges real money.
///
/// The receipt's order data is `{"purchaseId", "itemId", "paymentId"}`; the
/// server verifies the purchase id with Samsung's receipt API.
public class SamsungBillingSupport extends StoreBillingBase {

    /// Replaced by the builder with the `android.samsung.iapMode` build hint.
    static final String CN1_SAMSUNG_MODE = "production";

    private IapHelper helper;

    public SamsungBillingSupport(CodenameOneActivity activity) {
        super(activity);
    }

    @Override
    protected String storeCode() {
        return Receipt.STORE_CODE_SAMSUNG;
    }

    @Override
    public void initBilling() {
        if (!activity.isBillingEnabled() || helper != null) {
            return;
        }
        helper = IapHelper.getInstance(activity);
        if ("test".equals(CN1_SAMSUNG_MODE)) {
            helper.setOperationMode(HelperDefine.OperationMode.OPERATION_MODE_TEST);
        } else if ("testFailure".equals(CN1_SAMSUNG_MODE)) {
            helper.setOperationMode(HelperDefine.OperationMode.OPERATION_MODE_TEST_FAILURE);
        } else {
            helper.setOperationMode(HelperDefine.OperationMode.OPERATION_MODE_PRODUCTION);
        }
    }

    @Override
    public void consumeAndAcknowlegePurchases() {
        if (helper == null) {
            return;
        }
        final java.util.Set<String> before = ownedSnapshot();
        helper.getOwnedList(HelperDefine.PRODUCT_TYPE_ALL, new OnGetOwnedListListener() {
            @Override
            public void onGetOwnedProducts(ErrorVo error, ArrayList<OwnedProductVo> list) {
                if (error == null || error.getErrorCode() != HelperDefine.IAP_ERROR_NONE || list == null) {
                    return;
                }
                // PRODUCT_TYPE_ALL is the whole owned list: what it no longer names
                // (refunded, expired) stops answering wasPurchased.
                java.util.Set<String> skus = new java.util.HashSet<String>();
                for (OwnedProductVo p : list) {
                    skus.add(p.getItemId());
                }
                ownedOnly(skus, before);
                for (OwnedProductVo p : list) {
                    boolean sub = HelperDefine.PRODUCT_TYPE_SUBSCRIPTION.equals(p.getType());
                    boolean consumable = !sub && Boolean.TRUE.equals(p.getIsConsumable());
                    productKind(p.getItemId(), consumable);
                    delivered(p.getItemId(), p.getPurchaseId(), time(p.getPurchaseDate()),
                            orderData(p.getPurchaseId(), p.getItemId(), p.getPaymentId()), p.getPurchaseId(),
                            consumable, false, false);
                }
            }
        });
    }

    @Override
    public void purchase(final String item) {
        if (helper == null) {
            failed(item, "In-app purchase is not available");
            return;
        }
        boolean started = helper.startPayment(item, new OnPaymentListener() {
            @Override
            public void onPayment(ErrorVo error, PurchaseVo p) {
                int code = error == null ? -1 : error.getErrorCode();
                if (code == HelperDefine.IAP_ERROR_NONE && p != null) {
                    boolean sub = HelperDefine.PRODUCT_TYPE_SUBSCRIPTION.equals(p.getType());
                    boolean consumable = !sub && Boolean.TRUE.equals(p.getIsConsumable());
                    productKind(item, consumable);
                    delivered(item, p.getPurchaseId(), time(p.getPurchaseDate()),
                            orderData(p.getPurchaseId(), item, p.getPaymentId()), p.getPurchaseId(), consumable,
                            true, false);
                } else if (code == HelperDefine.IAP_PAYMENT_IS_CANCELED) {
                    failed(item, "Purchase canceled");
                } else if (code == HelperDefine.IAP_ERROR_ALREADY_PURCHASED) {
                    consumeAndAcknowlegePurchases();
                    failed(item, "This item is already owned");
                } else {
                    String m = error == null ? null : error.getErrorString();
                    failed(item, m == null || m.length() == 0 ? "Samsung error " + code : m);
                }
            }
        });
        if (!started) {
            failed(item, "Galaxy Store could not start the purchase");
        }
    }

    @Override
    protected void queryProducts(List<String> skus) {
        if (helper == null) {
            productQueryDone();
            return;
        }
        StringBuilder ids = new StringBuilder();
        for (String s : skus) {
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(s);
        }
        helper.getProductsDetails(ids.toString(), new OnGetProductsDetailsListener() {
            @Override
            public void onGetProducts(ErrorVo error, ArrayList<ProductVo> list) {
                if (error != null && error.getErrorCode() == HelperDefine.IAP_ERROR_NONE && list != null) {
                    List<Product> out = new ArrayList<Product>();
                    for (ProductVo v : list) {
                        boolean sub = HelperDefine.PRODUCT_TYPE_SUBSCRIPTION.equals(v.getType());
                        productKind(v.getItemId(), !sub && Boolean.TRUE.equals(v.getIsConsumable()));
                        out.add(product(v.getItemId(), v.getItemName(), v.getItemDesc(), v.getItemPriceString()));
                    }
                    productsArrived(out);
                }
                productQueryDone();
            }
        });
    }

    /// Consumables are consumed; everything else is acknowledged, which Samsung
    /// requires within three days or it refunds the purchase.
    @Override
    protected void settle(final String sku, final String transactionId, Object storePurchase, boolean consumable) {
        if (consumable) {
            helper.consumePurchasedItems(transactionId, new OnConsumePurchasedItemsListener() {
                @Override
                public void onConsumePurchasedItems(ErrorVo error, ArrayList<ConsumeVo> list) {
                }
            });
        } else {
            helper.acknowledgePurchases(transactionId, new OnAcknowledgePurchasesListener() {
                @Override
                public void onAcknowledgePurchases(ErrorVo error, ArrayList<AcknowledgeVo> list) {
                }
            });
        }
    }

    static String orderData(String purchaseId, String itemId, String paymentId) {
        try {
            JSONObject o = new JSONObject();
            o.put("purchaseId", purchaseId);
            o.put("itemId", itemId);
            o.put("paymentId", paymentId == null ? "" : paymentId);
            return o.toString();
        } catch (JSONException e) {
            return "";
        }
    }

    /// Samsung reports dates as `yyyy.MM.dd HH:mm:ss`; 0 when unreadable.
    static long time(String s) {
        if (s == null) {
            return 0;
        }
        try {
            Date d = new SimpleDateFormat("yyyy.MM.dd HH:mm:ss").parse(s);
            return d == null ? 0 : d.getTime();
        } catch (java.text.ParseException e) {
            return 0;
        }
    }
}
