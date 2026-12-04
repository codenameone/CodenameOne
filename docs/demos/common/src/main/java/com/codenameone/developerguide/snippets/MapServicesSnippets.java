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
package com.codenameone.developerguide.snippets;

import com.codename1.io.Log;
import com.codename1.maps.LatLng;
import com.codename1.maps.MapView;
import com.codename1.maps.MarkerClusterer;
import com.codename1.maps.MarkerOptions;
import com.codename1.maps.places.GooglePlacesProvider;
import com.codename1.maps.places.PlaceDetails;
import com.codename1.maps.places.PlacesAutocomplete;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// Snippets for the marker clustering and place search sections of the Maps chapter.
public class MapServicesSnippets {

    public void clustering() {
        // tag::marker-clusterer[]
        List<LatLng> stops = new ArrayList<LatLng>();
        stops.add(new LatLng(37.7749, -122.4194));
        stops.add(new LatLng(37.7790, -122.4170));
        MapView map = new MapView();
        MarkerClusterer clusterer = new MarkerClusterer(map);
        clusterer.setGridSize(80);
        for (LatLng stop : stops) {
            clusterer.addMarker(new MarkerOptions(stop).title("Stop"));
        }
        clusterer.cluster();
        // end::marker-clusterer[]
    }

    public void placeSearch() {
        // tag::places-autocomplete[]
        final MapView map = new MapView();
        Form form = new Form("Where to?", new BorderLayout());
        PlacesAutocomplete search = new PlacesAutocomplete(new GooglePlacesProvider("YOUR_API_KEY"));
        search.setLocationBias(map.getCenter());
        search.addSelectionListener(new SuccessCallback<PlaceDetails>() {
            public void onSucess(PlaceDetails place) {
                Log.p("Picked " + place.getName());
                map.moveCamera(place.getLocation(), 15);
            }
        });
        form.add(BorderLayout.NORTH, search);
        form.add(BorderLayout.CENTER, map);
        form.show();
        // end::places-autocomplete[]
    }
}
