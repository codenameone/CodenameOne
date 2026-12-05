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
package com.codenameone.examples.ledge.shop;

import com.codenameone.examples.ledge.api.ShopItemDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// What the shop sells. Fixed in code rather than in a table: prices are part
/// of a release, and a catalogue the console could edit is a feature this
/// sample does not need.
public final class Catalog {
    public static final String SCARF = "scarf";
    public static final String COINS = "coins";
    public static final String ADFREE = "adfree";
    /// The scarf every player owns from the start.
    public static final String FREE_SCARF = "scarf-ember";
    /// The store product that turns the ads off, kept in `owned` once bought.
    public static final String ADFREE_ITEM = "adfree";

    private static final List<ShopItemDto> ITEMS;

    static {
        List<ShopItemDto> items = new ArrayList<ShopItemDto>();
        items.add(new ShopItemDto(FREE_SCARF, "Ember", SCARF, 0, null, "#ff7648"));
        items.add(new ShopItemDto("scarf-teal", "Teal", SCARF, 150, null, "#2bb3a3"));
        items.add(new ShopItemDto("scarf-mint", "Mint", SCARF, 250, null, "#8fe3b0"));
        items.add(new ShopItemDto("scarf-violet", "Violet", SCARF, 400, null, "#8a5cf6"));
        items.add(new ShopItemDto("scarf-midnight", "Midnight", SCARF, 600, null, "#22305a"));
        items.add(new ShopItemDto("scarf-gold", "Gold", SCARF, 1200, null, "#f2c14e"));
        items.add(new ShopItemDto("coins-small", "Pouch of Coins", COINS, 0, "ledge.coins.small", null));
        items.add(new ShopItemDto("coins-large", "Chest of Coins", COINS, 0, "ledge.coins.large", null));
        items.add(new ShopItemDto(ADFREE_ITEM, "No Ads", ADFREE, 0, "ledge.adfree", null));
        ITEMS = Collections.unmodifiableList(items);
    }

    private Catalog() {
    }

    public static List<ShopItemDto> items() {
        return ITEMS;
    }

    public static ShopItemDto byId(String id) {
        for (ShopItemDto item : ITEMS) {
            if (item.id().equals(id)) {
                return item;
            }
        }
        return null;
    }

    public static ShopItemDto bySku(String sku) {
        for (ShopItemDto item : ITEMS) {
            if (item.sku() != null && item.sku().equals(sku)) {
                return item;
            }
        }
        return null;
    }

    /// The coins a store pack grants.
    public static int coins(ShopItemDto item) {
        if ("ledge.coins.small".equals(item.sku())) {
            return 500;
        }
        if ("ledge.coins.large".equals(item.sku())) {
            return 3000;
        }
        return 0;
    }
}
