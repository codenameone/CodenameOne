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
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.junit.UITestBase;
import com.codename1.maps.LatLng;
import com.codename1.maps.MarkerClusterer;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PlacesAndClusteringTest extends UITestBase {

    @Test
    void clustersMergeWhenZoomedOutAndSplitWhenZoomedIn() {
        List<LatLng> pts = new ArrayList<LatLng>();
        pts.add(new LatLng(32.0800, 34.7800));
        pts.add(new LatLng(32.0810, 34.7810));
        pts.add(new LatLng(32.0820, 34.7790));
        pts.add(new LatLng(48.8566, 2.3522));
        List<MarkerClusterer.Cluster> far = MarkerClusterer.cluster(pts, 5, 60);
        assertEquals(2, far.size());
        assertEquals(3, far.get(0).getSize());
        assertEquals(32.081, far.get(0).getPosition().getLatitude(), 1e-9);
        assertEquals(1, far.get(1).getSize());
        assertEquals(Integer.valueOf(3), far.get(1).getIndices().get(0));

        List<MarkerClusterer.Cluster> near = MarkerClusterer.cluster(pts, 19, 60);
        assertEquals(4, near.size());
    }

    @Test
    void clusterAtZoomZeroIsOneCellPerGrid() {
        List<LatLng> pts = new ArrayList<LatLng>();
        pts.add(new LatLng(10, 10));
        pts.add(new LatLng(-10, -10));
        assertEquals(1, MarkerClusterer.cluster(pts, 0, 256).size());
        assertEquals(2, MarkerClusterer.cluster(pts, 0, 64).size());
    }

    @Test
    void parsesGoogleAutocompleteAndDetails() {
        String json = "{\"suggestions\":[{\"placePrediction\":{\"placeId\":\"ChIJ1\",\"text\":{\"text\":\"Golden Gate Bridge, SF\"},"
                + "\"structuredFormat\":{\"mainText\":{\"text\":\"Golden Gate Bridge\"},\"secondaryText\":{\"text\":\"San Francisco, CA\"}}}},"
                + "{\"queryPrediction\":{\"text\":{\"text\":\"golden gate park\"}}}]}";
        List<PlacePrediction> p = GooglePlacesProvider.parsePredictions(CloudHttp.parseJson(StringUtil.getBytes(json)));
        assertEquals(1, p.size());
        assertEquals("ChIJ1", p.get(0).getPlaceId());
        assertEquals("Golden Gate Bridge", p.get(0).getMainText());
        assertEquals("San Francisco, CA", p.get(0).getSecondaryText());

        String det = "{\"id\":\"ChIJ1\",\"displayName\":{\"text\":\"Golden Gate Bridge\",\"languageCode\":\"en\"},"
                + "\"formattedAddress\":\"Golden Gate Bridge, San Francisco, CA, USA\","
                + "\"location\":{\"latitude\":37.8199,\"longitude\":-122.4783}}";
        PlaceDetails d = GooglePlacesProvider.parseDetails(CloudHttp.parseJson(StringUtil.getBytes(det)));
        assertEquals("Golden Gate Bridge", d.getName());
        assertEquals(37.8199, d.getLocation().getLatitude(), 1e-9);
        assertEquals(-122.4783, d.getLocation().getLongitude(), 1e-9);
    }

    @Test
    void googleRequestsCarrySessionTokenAndKey() {
        final List<Object[]> reqs = new ArrayList<Object[]>();
        GooglePlacesProvider g = new GooglePlacesProvider("KEY");
        g.setTransport(new CloudHttpTransport() {
            public void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler) {
                reqs.add(new Object[]{url, headers, body == null ? null : StringUtil.newString(body)});
                handler.onResponse(200, StringUtil.getBytes(reqs.size() == 1 ? "{\"suggestions\":[]}"
                        : "{\"id\":\"X\",\"displayName\":{\"text\":\"N\"}}"), new HashMap<String, String>());
            }
        });
        g.autocomplete("gold", "S1", new LatLng(1, 2));
        Map<String, String> h = (Map<String, String>) reqs.get(0)[1];
        assertEquals("KEY", h.get("X-Goog-Api-Key"));
        String body = (String) reqs.get(0)[2];
        assertTrue(body.contains("\"sessionToken\":\"S1\""), body);
        assertTrue(body.contains("locationBias"), body);
        final PlaceDetails[] got = new PlaceDetails[1];
        g.getDetails("X", "S1").ready(new SuccessCallback<PlaceDetails>() {
            public void onSucess(PlaceDetails v) {
                got[0] = v;
            }
        });
        assertEquals("https://places.googleapis.com/v1/places/X?sessionToken=S1", reqs.get(1)[0]);
        assertEquals("id,displayName,formattedAddress,location",
                ((Map<String, String>) reqs.get(1)[1]).get("X-Goog-FieldMask"));
        assertEquals("N", got[0].getName());
    }

    @Test
    void parsesPhotonFeatures() {
        String json = "{\"features\":[{\"geometry\":{\"coordinates\":[13.38,52.51],\"type\":\"Point\"},"
                + "\"properties\":{\"osm_id\":1,\"osm_type\":\"N\",\"name\":\"Brandenburger Tor\",\"city\":\"Berlin\",\"country\":\"Germany\"}}]}";
        List<PlaceDetails> l = PhotonPlacesProvider.parseFeatures(CloudHttp.parseJson(StringUtil.getBytes(json)));
        assertEquals(1, l.size());
        assertEquals("Brandenburger Tor", l.get(0).getName());
        assertEquals("Berlin, Germany", l.get(0).getAddress());
        assertEquals(52.51, l.get(0).getLocation().getLatitude(), 1e-9);
        assertEquals("N1", l.get(0).getPlaceId());
    }
}
