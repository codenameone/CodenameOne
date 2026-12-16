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
package com.codenameone.examples.tells.shop;

import com.codenameone.examples.tells.api.ShopItemDto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// What the shop sells. Fixed in code rather than in a table: prices are part
/// of a release, and a catalogue the console could edit is a feature this
/// sample does not need.
public final class Catalog {
    public static final String CARD_BACK = "CARD_BACK";
    public static final String REBUYS = "REBUYS";
    public static final String COINS = "COINS";

    /// The card back every player owns from the start.
    public static final String FREE_CARD_BACK = "back-red";
    /// The consumable: two rebuy tokens, each a fresh stack when you bust.
    public static final String REBUYS_ITEM = "rebuys-2";
    public static final int REBUYS_PER_PACK = 2;

    private static final List<ShopItemDto> ITEMS;

    static {
        List<ShopItemDto> items = new ArrayList<ShopItemDto>();
        items.add(new ShopItemDto(FREE_CARD_BACK, "House Red", CARD_BACK, 0, null, "#b3202a"));
        items.add(new ShopItemDto("back-midnight", "Midnight Blue", CARD_BACK, 150, null, "#1b2a4a"));
        items.add(new ShopItemDto("back-doily", "Grandma's Doily", CARD_BACK, 250, null, "#f2e8d5"));
        items.add(new ShopItemDto("back-leopard", "Leopard Lounge", CARD_BACK, 400, null, "#c8913a"));
        items.add(new ShopItemDto("back-neon", "Neon Strip", CARD_BACK, 600, null, "#ff2bd6"));
        items.add(new ShopItemDto("back-gold", "Solid Gold", CARD_BACK, 1200, null, "#d4af37"));
        items.add(new ShopItemDto(REBUYS_ITEM, "Two Rebuy Tokens", REBUYS, 40, null, null));
        items.add(new ShopItemDto("coins-small", "Pocket Change", COINS, 0, "tells.coins.small", null));
        items.add(new ShopItemDto("coins-large", "Briefcase of Coins", COINS, 0, "tells.coins.large", null));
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
        if ("tells.coins.small".equals(item.sku())) {
            return 500;
        }
        if ("tells.coins.large".equals(item.sku())) {
            return 3000;
        }
        return 0;
    }
}
