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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.cloud.JsonUrlRemoteConfigProvider;
import com.codename1.cloud.RemoteConfig;
import com.codename1.maps.LatLng;
import com.codename1.maps.MarkerClusterer;
import com.codename1.qrcode.BarcodeImage;
import com.codename1.ui.InputMask;
import com.codename1.util.Linkify;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The pure logic behind the new cloud, map and data APIs, on the device's own
/// VM: `RemoteConfig` against a fake transport (no network), the
/// `MarkerClusterer` grid math, barcode encoding determinism for every 2D
/// format, `Linkify` and `InputMask`.
public class CloudAndDataApiTest extends BaseTest {

    /// Answers every request with one canned JSON body, synchronously.
    private static final class CannedTransport implements CloudHttpTransport {
        private final String body;
        int requests;

        CannedTransport(String body) {
            this.body = body;
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] requestBody,
                CloudHttpTransport.Handler handler) {
            requests++;
            handler.onResponse(200, StringUtil.getBytes(body), new HashMap<String, String>());
        }
    }

    @Override
    public boolean runTest() {
        try {
            remoteConfig();
            clustering();
            barcodes();
            linkifyAndMask();
        } catch (Throwable t) {
            fail("cloud and data API failed: " + t);
            return false;
        }
        done();
        return true;
    }

    private void remoteConfig() {
        CannedTransport t = new CannedTransport("{\"flag\":true,\"max\":20,\"ratio\":0.5}");
        JsonUrlRemoteConfigProvider p = new JsonUrlRemoteConfigProvider("https://example.com/cfg.json");
        p.setTransport(t);
        RemoteConfig c = new RemoteConfig(p);
        c.reset();
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("flag", Boolean.FALSE);
        d.put("name", "def");
        c.setDefaults(d);
        assertBool(!c.getBoolean("flag"), "default before fetch");
        assertEqual(RemoteConfig.SOURCE_DEFAULT, c.getSource("flag"), "default source");
        assertBool(c.fetch().get().booleanValue(), "fetch succeeded");
        assertBool(!c.getBoolean("flag"), "fetched values are inactive until activate()");
        assertBool(c.activate(), "activate");
        assertBool(c.getBoolean("flag"), "remote flag");
        assertEqual(20L, c.getLong("max"), "remote long");
        assertEqual(0.5, c.getDouble("ratio"), 0.0001, "remote double");
        assertEqual("def", c.getString("name"), "default survives activation");
        assertEqual(RemoteConfig.SOURCE_REMOTE, c.getSource("flag"), "remote source");
        assertEqual(RemoteConfig.SOURCE_STATIC, c.getSource("nope"), "static source");
        assertEqual(1, t.requests, "one request");
        c.reset();
    }

    private void clustering() {
        List<LatLng> pts = new ArrayList<LatLng>();
        pts.add(new LatLng(32.0800, 34.7800));
        pts.add(new LatLng(32.0810, 34.7810));
        pts.add(new LatLng(32.0820, 34.7790));
        pts.add(new LatLng(48.8566, 2.3522));
        List<MarkerClusterer.Cluster> far = MarkerClusterer.cluster(pts, 5, 60);
        assertEqual(2, far.size(), "two clusters zoomed out");
        assertEqual(3, far.get(0).getSize(), "three nearby markers merge");
        assertEqual(32.081, far.get(0).getPosition().getLatitude(), 1e-9, "cluster center");
        assertEqual(4, MarkerClusterer.cluster(pts, 19, 60).size(), "all split zoomed in");
    }

    private void barcodes() {
        int[] formats = {BarcodeImage.QR_CODE, BarcodeImage.PDF417, BarcodeImage.AZTEC,
            BarcodeImage.DATA_MATRIX, BarcodeImage.CODE_128};
        for (int i = 0; i < formats.length; i++) {
            boolean[][] a = BarcodeImage.encode(formats[i], "CN1-4242");
            boolean[][] b = BarcodeImage.encode(formats[i], "CN1-4242");
            assertBool(a.length > 0 && a[0].length > 0, "format " + formats[i] + " encodes");
            assertEqual(a.length, b.length, "format " + formats[i] + " rows stable");
            for (int r = 0; r < a.length; r++) {
                for (int col = 0; col < a[r].length; col++) {
                    if (a[r][col] != b[r][col]) {
                        fail("format " + formats[i] + " differs at " + r + "," + col);
                        return;
                    }
                }
            }
        }
    }

    private void linkifyAndMask() {
        List<Linkify.Link> links = Linkify.find("Mail help@example.com or visit https://www.codenameone.com");
        assertEqual(2, links.size(), "email and URL found");
        assertEqual(0, Linkify.find("no links here").size(), "plain text has none");

        InputMask mask = new InputMask("(999) 999-9999");
        assertEqual("(555) 123-4567", mask.apply("5551234567"), "mask applied");
        assertEqual("5551234567", mask.unmask("(555) 123-4567"), "mask removed");
        assertBool(mask.isComplete("(555) 123-4567"), "complete");
        assertBool(!mask.isComplete("(555) 12"), "incomplete");
    }
}
