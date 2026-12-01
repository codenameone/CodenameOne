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
package com.codename1.maps;

import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.MathUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Groups nearby markers into one cluster marker labeled with the count,
/// and regroups them when the zoom level changes.
///
/// Clustering is grid based in world pixels: at each integer zoom level the
/// world is cut into square cells of `gridSize` pixels, and the markers in a
/// cell form one cluster at their average position. Panning does not change
/// the clusters, so only a zoom change regroups. Tapping a cluster zooms in
/// two levels on it. Above `maxZoom` every marker shows on its own.
///
/// ```java
/// MapView map = new MapView();
/// MarkerClusterer clusterer = new MarkerClusterer(map);
/// for (int i = 0; i < 100; i++) {
///     clusterer.addMarker(new MarkerOptions(new LatLng(32 + i * 0.01, 34.8 + i * 0.01)).title("Stop " + i));
/// }
/// clusterer.cluster();
/// ```
public class MarkerClusterer implements CameraChangeListener {
    private final MapSurface map;
    private final List<MarkerOptions> items = new ArrayList<MarkerOptions>();
    private final List<Marker> shown = new ArrayList<Marker>();
    private int gridSize = 60;
    private int maxZoom = 18;
    private int minClusterSize = 2;
    private int lastZoom = Integer.MIN_VALUE;
    private boolean dirty = true;

    /// A group of markers.
    public static final class Cluster {
        private final List<Integer> indices = new ArrayList<Integer>();
        private double latSum;
        private double lngSum;

        void add(int index, LatLng p) {
            indices.add(Integer.valueOf(index));
            latSum += p.getLatitude();
            lngSum += p.getLongitude();
        }

        /// The average position of the markers.
        ///
        /// #### Returns
        ///
        /// the center
        public LatLng getPosition() {
            int n = indices.size();
            return new LatLng(latSum / n, lngSum / n);
        }

        /// The number of markers.
        ///
        /// #### Returns
        ///
        /// the count
        public int getSize() {
            return indices.size();
        }

        /// The indices of the markers in the input list.
        ///
        /// #### Returns
        ///
        /// the indices
        public List<Integer> getIndices() {
            return indices;
        }
    }

    /// Creates a clusterer and listens for camera changes of the map.
    ///
    /// #### Parameters
    ///
    /// - `map`: a `MapView` or another `MapSurface`
    public MarkerClusterer(MapSurface map) {
        this.map = map;
        map.addCameraChangeListener(this);
    }

    /// Sets the cell size in screen pixels. The default is 60.
    ///
    /// #### Parameters
    ///
    /// - `gridSize`: the cell size
    public void setGridSize(int gridSize) {
        this.gridSize = Math.max(1, gridSize);
        dirty = true;
    }

    /// Sets the zoom level above which markers are never clustered. The default is 18.
    ///
    /// #### Parameters
    ///
    /// - `maxZoom`: the zoom level
    public void setMaxZoom(int maxZoom) {
        this.maxZoom = maxZoom;
        dirty = true;
    }

    /// Sets the smallest group shown as a cluster. The default is 2.
    ///
    /// #### Parameters
    ///
    /// - `minClusterSize`: the minimum count
    public void setMinClusterSize(int minClusterSize) {
        this.minClusterSize = Math.max(2, minClusterSize);
        dirty = true;
    }

    /// Adds a marker. Call `cluster()` after adding a batch.
    ///
    /// #### Parameters
    ///
    /// - `options`: the marker
    public void addMarker(MarkerOptions options) {
        items.add(options);
        dirty = true;
    }

    /// Removes a marker added with `addMarker`.
    ///
    /// #### Parameters
    ///
    /// - `options`: the marker
    public void removeMarker(MarkerOptions options) {
        items.remove(options);
        dirty = true;
    }

    /// Removes every marker from the clusterer and the map.
    public void clear() {
        items.clear();
        removeShown();
        dirty = true;
    }

    /// Stops listening to the map and removes the markers this clusterer added.
    public void dispose() {
        map.removeCameraChangeListener(this);
        removeShown();
    }

    private void removeShown() {
        for (int i = 0; i < shown.size(); i++) {
            map.removeMarker(shown.get(i));
        }
        shown.clear();
    }

    @Override
    public void cameraChanged(MapSurface surface, CameraPosition position) {
        int z = (int) Math.floor(map.getZoom());
        if (z != lastZoom || dirty) {
            cluster();
        }
    }

    /// Regroups the markers for the current zoom level and updates the map.
    public void cluster() {
        int z = (int) Math.floor(map.getZoom());
        lastZoom = z;
        dirty = false;
        removeShown();
        if (z > maxZoom) {
            for (int i = 0; i < items.size(); i++) {
                shown.add(map.addMarker(items.get(i)));
            }
            return;
        }
        List<LatLng> points = new ArrayList<LatLng>();
        for (int i = 0; i < items.size(); i++) {
            points.add(items.get(i).getPosition());
        }
        List<Cluster> clusters = cluster(points, z, gridSize);
        for (int i = 0; i < clusters.size(); i++) {
            Cluster c = clusters.get(i);
            if (c.getSize() < minClusterSize) {
                for (int j = 0; j < c.getSize(); j++) {
                    shown.add(map.addMarker(items.get(c.getIndices().get(j).intValue())));
                }
            } else {
                String n = String.valueOf(c.getSize());
                MarkerOptions o = new MarkerOptions(c.getPosition()).label(n).title(n)
                        .onClick(new ZoomIn(map, c.getPosition(), z + 2));
                shown.add(map.addMarker(o));
            }
        }
    }

    /// Groups points by grid cell at a zoom level. Pure math; it touches no map.
    ///
    /// #### Parameters
    ///
    /// - `points`: the positions
    ///
    /// - `zoom`: the integer zoom level
    ///
    /// - `gridSize`: the cell size in pixels
    ///
    /// #### Returns
    ///
    /// the clusters, in order of first appearance; singletons included
    public static List<Cluster> cluster(List<LatLng> points, int zoom, int gridSize) {
        double worldSize = 256.0 * (1L << Math.max(0, Math.min(zoom, 30)));
        Map<Long, Cluster> cells = new HashMap<Long, Cluster>();
        List<Cluster> out = new ArrayList<Cluster>();
        for (int i = 0; i < points.size(); i++) {
            LatLng p = points.get(i);
            double[] px = worldPixel(p, worldSize);
            long cx = (long) Math.floor(px[0] / gridSize);
            long cy = (long) Math.floor(px[1] / gridSize);
            Long key = Long.valueOf(cx * 0x100000000L + cy);
            Cluster c = cells.get(key);
            if (c == null) {
                c = new Cluster();
                cells.put(key, c);
                out.add(c);
            }
            c.add(i, p);
        }
        return out;
    }

    /// Projects a position to Web Mercator world pixels.
    ///
    /// #### Parameters
    ///
    /// - `p`: the position
    ///
    /// - `worldSize`: the world width in pixels at the zoom level
    ///
    /// #### Returns
    ///
    /// `{x, y}`, both from 0 to `worldSize`
    static double[] worldPixel(LatLng p, double worldSize) {
        double x = (p.getLongitude() + 180.0) / 360.0 * worldSize;
        double s = Math.sin(Math.toRadians(p.getLatitude()));
        s = Math.min(Math.max(s, -0.9999), 0.9999);
        double y = (0.5 - MathUtil.log((1 + s) / (1 - s)) / (4 * Math.PI)) * worldSize;
        return new double[]{x, y};
    }

    private static final class ZoomIn implements ActionListener {
        private final MapSurface map;
        private final LatLng target;
        private final int zoom;

        ZoomIn(MapSurface map, LatLng target, int zoom) {
            this.map = map;
            this.target = target;
            this.zoom = zoom;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            map.moveCamera(target, Math.min(zoom, map.getMaxZoom()));
        }
    }
}
