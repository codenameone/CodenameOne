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
package com.codename1.cloud.firebase;

/// A latitude and longitude pair, stored by Firestore as a `geoPointValue`.
public final class GeoPoint {
    private final double latitude;
    private final double longitude;

    /// Creates a point.
    ///
    /// #### Parameters
    ///
    /// - `latitude`: latitude in degrees, -90 to 90
    ///
    /// - `longitude`: longitude in degrees, -180 to 180
    public GeoPoint(double latitude, double longitude) {
        this.latitude = latitude;
        this.longitude = longitude;
    }

    /// #### Returns
    ///
    /// the latitude in degrees
    public double getLatitude() {
        return latitude;
    }

    /// #### Returns
    ///
    /// the longitude in degrees
    public double getLongitude() {
        return longitude;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof GeoPoint)) {
            return false;
        }
        GeoPoint g = (GeoPoint) o;
        return Double.doubleToLongBits(latitude) == Double.doubleToLongBits(g.latitude)
                && Double.doubleToLongBits(longitude) == Double.doubleToLongBits(g.longitude);
    }

    @Override
    public int hashCode() {
        long b = Double.doubleToLongBits(latitude) * 31 + Double.doubleToLongBits(longitude);
        return (int) (b ^ (b >>> 32));
    }

    @Override
    public String toString() {
        return "GeoPoint(" + latitude + ", " + longitude + ")";
    }
}
