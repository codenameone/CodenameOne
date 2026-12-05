/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.maps.places;

/// One autocomplete suggestion: an ID to fetch details with and the text to show.
public final class PlacePrediction {
    private final String placeId;
    private final String mainText;
    private final String secondaryText;

    /// Creates a prediction.
    ///
    /// #### Parameters
    ///
    /// - `placeId`: the provider's place ID
    ///
    /// - `mainText`: the name, `Golden Gate Bridge`
    ///
    /// - `secondaryText`: the context, `San Francisco, CA, USA`; may be null
    public PlacePrediction(String placeId, String mainText, String secondaryText) {
        this.placeId = placeId;
        this.mainText = mainText;
        this.secondaryText = secondaryText;
    }

    /// The provider's place ID.
    ///
    /// #### Returns
    ///
    /// the ID
    public String getPlaceId() {
        return placeId;
    }

    /// The name of the place.
    ///
    /// #### Returns
    ///
    /// the main text
    public String getMainText() {
        return mainText;
    }

    /// The context of the place, such as the city and country.
    ///
    /// #### Returns
    ///
    /// the secondary text, may be null
    public String getSecondaryText() {
        return secondaryText;
    }

    @Override
    public String toString() {
        return secondaryText == null ? mainText : mainText + ", " + secondaryText;
    }
}
