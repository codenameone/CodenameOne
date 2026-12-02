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

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpException;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.cloud.ConnectionRequestHttpTransport;
import com.codename1.io.Util;
import com.codename1.mapping.JsonValues;
import com.codename1.maps.LatLng;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Place search over Photon, the OpenStreetMap search-as-you-type service.
/// It needs no key. The public server at `photon.komoot.io` is for light
/// use; point `setBaseUrl` at your own instance for production traffic.
///
/// Photon returns coordinates with each suggestion, so `getDetails` answers
/// from the last results and makes no request.
public class PhotonPlacesProvider implements PlacesProvider {
    private String baseUrl = "https://photon.komoot.io";
    private CloudHttpTransport transport = new ConnectionRequestHttpTransport();
    private final Map<String, PlaceDetails> recent = new HashMap<String, PlaceDetails>();
    private int limit = 6;

    /// Sets the server, `https://photon.komoot.io` by default.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: the server URL
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /// Sets the number of suggestions, 6 by default.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the count
    public void setLimit(int limit) {
        this.limit = limit;
    }

    /// Replaces the HTTP transport, for tests or a custom stack.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(CloudHttpTransport transport) {
        this.transport = transport;
    }

    @Override
    public AsyncResource<List<PlacePrediction>> autocomplete(String input, String sessionToken, LatLng bias) {
        final AsyncResource<List<PlacePrediction>> out = new AsyncResource<List<PlacePrediction>>();
        String url = baseUrl + "/api/?q=" + Util.encodeUriComponent(input) + "&limit=" + limit;
        if (bias != null) {
            url += "&lat=" + bias.getLatitude() + "&lon=" + bias.getLongitude();
        }
        transport.send("GET", url, null, null, new CloudHttpTransport.Handler() {
            @Override
            public void onResponse(int status, byte[] body, Map<String, String> h) {
                if (CloudHttp.failed(out, status, body)) {
                    return;
                }
                List<PlaceDetails> details = parseFeatures(CloudHttp.parseJson(body));
                List<PlacePrediction> preds = new ArrayList<PlacePrediction>();
                recent.clear();
                for (int i = 0; i < details.size(); i++) {
                    PlaceDetails d = details.get(i);
                    recent.put(d.getPlaceId(), d);
                    preds.add(new PlacePrediction(d.getPlaceId(), d.getName(), d.getAddress()));
                }
                out.complete(preds);
            }
        });
        return out;
    }

    @Override
    public AsyncResource<PlaceDetails> getDetails(String placeId, String sessionToken) {
        AsyncResource<PlaceDetails> out = new AsyncResource<PlaceDetails>();
        PlaceDetails d = recent.get(placeId);
        if (d == null) {
            out.error(new CloudHttpException(404, "Unknown place " + placeId));
        } else {
            out.complete(d);
        }
        return out;
    }

    /// Reads the features of a Photon GeoJSON response.
    ///
    /// #### Parameters
    ///
    /// - `json`: the parsed response
    ///
    /// #### Returns
    ///
    /// one entry per feature with a point geometry
    public static List<PlaceDetails> parseFeatures(Map<String, Object> json) {
        List<PlaceDetails> out = new ArrayList<PlaceDetails>();
        Object f = json.get("features");
        if (!(f instanceof List)) {
            return out;
        }
        List l = (List) f;
        for (int i = 0; i < l.size(); i++) {
            if (!(l.get(i) instanceof Map)) {
                continue;
            }
            Map feature = (Map) l.get(i);
            Map<String, Object> props = JsonValues.getMap(feature, "properties");
            Object coords = JsonValues.getMap(feature, "geometry") == null ? null
                    : JsonValues.getMap(feature, "geometry").get("coordinates");
            if (props == null || !(coords instanceof List) || ((List) coords).size() < 2) {
                continue;
            }
            Object lon = ((List) coords).get(0);
            Object lat = ((List) coords).get(1);
            if (!(lon instanceof Number) || !(lat instanceof Number)) {
                continue;
            }
            String name = JsonValues.getString(props, "name");
            StringBuilder addr = new StringBuilder();
            String[] keys = {"street", "city", "state", "country"};
            for (int k = 0; k < keys.length; k++) {
                String v = JsonValues.getString(props, keys[k]);
                if (v != null && !v.equals(name)) {
                    if (addr.length() > 0) {
                        addr.append(", ");
                    }
                    addr.append(v);
                }
            }
            if (name == null) {
                name = addr.toString();
            }
            String id = JsonValues.getString(props, "osm_type") + JsonValues.getString(props, "osm_id");
            out.add(new PlaceDetails(id, name, addr.length() == 0 ? null : addr.toString(),
                    new LatLng(((Number) lat).doubleValue(), ((Number) lon).doubleValue())));
        }
        return out;
    }
}
