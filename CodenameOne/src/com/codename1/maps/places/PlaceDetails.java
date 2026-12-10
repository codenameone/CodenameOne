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

import com.codename1.maps.LatLng;

/// The resolved details of a place: its name, address and location.
public final class PlaceDetails {
    private final String placeId;
    private final String name;
    private final String address;
    private final LatLng location;

    /// Creates the details.
    ///
    /// #### Parameters
    ///
    /// - `placeId`: the provider's place ID
    ///
    /// - `name`: the display name
    ///
    /// - `address`: the formatted address, may be null
    ///
    /// - `location`: the position, may be null
    public PlaceDetails(String placeId, String name, String address, LatLng location) {
        this.placeId = placeId;
        this.name = name;
        this.address = address;
        this.location = location;
    }

    /// The provider's place ID.
    ///
    /// #### Returns
    ///
    /// the ID
    public String getPlaceId() {
        return placeId;
    }

    /// The display name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The formatted address.
    ///
    /// #### Returns
    ///
    /// the address, may be null
    public String getAddress() {
        return address;
    }

    /// The position of the place.
    ///
    /// #### Returns
    ///
    /// the location, may be null
    public LatLng getLocation() {
        return location;
    }
}
