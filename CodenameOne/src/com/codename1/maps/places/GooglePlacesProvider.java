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
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Place search over the Google Places API (New) REST endpoints:
/// `places:autocomplete` and place details.
///
/// Requests in one search share a session token, so Google bills the
/// autocomplete requests and the details request as one session. The key
/// needs the Places API (New) enabled; restrict it to your apps in the
/// Google Cloud console.
public class GooglePlacesProvider implements PlacesProvider {
    private final String apiKey;
    private CloudHttpTransport transport = new ConnectionRequestHttpTransport();
    private String languageCode;
    private double biasRadius = 50000;

    /// Creates the provider.
    ///
    /// #### Parameters
    ///
    /// - `apiKey`: a Google API key with the Places API (New) enabled
    public GooglePlacesProvider(String apiKey) {
        this.apiKey = apiKey;
    }

    /// Replaces the HTTP transport, for tests or a custom stack.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(CloudHttpTransport transport) {
        this.transport = transport;
    }

    /// Sets the language of results, `en` or `fr` for example.
    ///
    /// #### Parameters
    ///
    /// - `languageCode`: a BCP-47 code, or null for the default
    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    /// Sets the radius of the location bias in meters. The default is 50 km.
    ///
    /// #### Parameters
    ///
    /// - `meters`: the radius
    public void setBiasRadius(double meters) {
        this.biasRadius = meters;
    }

    private Map<String, String> headers(String fieldMask) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("X-Goog-Api-Key", apiKey);
        h.put("Content-Type", "application/json; charset=utf-8");
        if (fieldMask != null) {
            h.put("X-Goog-FieldMask", fieldMask);
        }
        return h;
    }

    Map<String, Object> autocompleteBody(String input, String sessionToken, LatLng bias) {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("input", input);
        if (sessionToken != null) {
            body.put("sessionToken", sessionToken);
        }
        if (languageCode != null) {
            body.put("languageCode", languageCode);
        }
        if (bias != null) {
            Map<String, Object> center = new HashMap<String, Object>();
            center.put("latitude", Double.valueOf(bias.getLatitude()));
            center.put("longitude", Double.valueOf(bias.getLongitude()));
            Map<String, Object> circle = new HashMap<String, Object>();
            circle.put("center", center);
            circle.put("radius", Double.valueOf(biasRadius));
            Map<String, Object> lb = new HashMap<String, Object>();
            lb.put("circle", circle);
            body.put("locationBias", lb);
        }
        return body;
    }

    @Override
    public AsyncResource<List<PlacePrediction>> autocomplete(String input, String sessionToken, LatLng bias) {
        final AsyncResource<List<PlacePrediction>> out = new AsyncResource<List<PlacePrediction>>();
        transport.send("POST", "https://places.googleapis.com/v1/places:autocomplete", headers(null),
                CloudHttp.toJson(autocompleteBody(input, sessionToken, bias)), new PredictionsHandler(out));
        return out;
    }

    @Override
    public AsyncResource<PlaceDetails> getDetails(String placeId, String sessionToken) {
        final AsyncResource<PlaceDetails> out = new AsyncResource<PlaceDetails>();
        String url = "https://places.googleapis.com/v1/places/" + Util.encodeUriComponent(placeId);
        char sep = '?';
        if (sessionToken != null) {
            url += sep + "sessionToken=" + Util.encodeUriComponent(sessionToken);
            sep = '&';
        }
        if (languageCode != null) {
            url += sep + "languageCode=" + Util.encodeUriComponent(languageCode);
        }
        transport.send("GET", url, headers("id,displayName,formattedAddress,location"), null,
                new DetailsHandler(out));
        return out;
    }

    private static final class PredictionsHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<List<PlacePrediction>> out;

        PredictionsHandler(AsyncResource<List<PlacePrediction>> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> h) {
            if (!CloudHttp.failed(out, status, body)) {
                out.complete(parsePredictions(CloudHttp.parseJson(body)));
            }
        }
    }

    private static final class DetailsHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<PlaceDetails> out;

        DetailsHandler(AsyncResource<PlaceDetails> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> h) {
            if (CloudHttp.failed(out, status, body)) {
                return;
            }
            PlaceDetails d = parseDetails(CloudHttp.parseJson(body));
            if (d == null) {
                out.error(new CloudHttpException(status, body == null ? "" : StringUtil.newString(body)));
            } else {
                out.complete(d);
            }
        }
    }

    /// Reads the predictions of a `places:autocomplete` response.
    ///
    /// #### Parameters
    ///
    /// - `json`: the parsed response
    ///
    /// #### Returns
    ///
    /// the place predictions; query predictions are skipped
    public static List<PlacePrediction> parsePredictions(Map<String, Object> json) {
        List<PlacePrediction> out = new ArrayList<PlacePrediction>();
        Object s = json.get("suggestions");
        if (!(s instanceof List)) {
            return out;
        }
        List l = (List) s;
        for (int i = 0; i < l.size(); i++) {
            Object o = l.get(i);
            if (!(o instanceof Map)) {
                continue;
            }
            Map<String, Object> p = JsonValues.getMap((Map) o, "placePrediction");
            if (p == null) {
                continue;
            }
            String id = JsonValues.getString(p, "placeId");
            Map<String, Object> fmt = JsonValues.getMap(p, "structuredFormat");
            String main = JsonValues.getString(JsonValues.getMap(fmt, "mainText"), "text");
            String secondary = JsonValues.getString(JsonValues.getMap(fmt, "secondaryText"), "text");
            if (main == null) {
                main = JsonValues.getString(JsonValues.getMap(p, "text"), "text");
            }
            if (id != null && main != null) {
                out.add(new PlacePrediction(id, main, secondary));
            }
        }
        return out;
    }

    /// Reads a place details response.
    ///
    /// #### Parameters
    ///
    /// - `json`: the parsed response
    ///
    /// #### Returns
    ///
    /// the details, or null when the response has no ID
    public static PlaceDetails parseDetails(Map<String, Object> json) {
        String id = JsonValues.getString(json, "id");
        if (id == null) {
            return null;
        }
        String name = JsonValues.getString(JsonValues.getMap(json, "displayName"), "text");
        Map<String, Object> loc = JsonValues.getMap(json, "location");
        LatLng ll = loc == null ? null
                : new LatLng(JsonValues.getDouble(loc, "latitude", 0), JsonValues.getDouble(loc, "longitude", 0));
        return new PlaceDetails(id, name, JsonValues.getString(json, "formattedAddress"), ll);
    }
}
