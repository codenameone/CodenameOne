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
package com.codenameone.office.nearby;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.nearby.NearbyException;
import com.codename1.nearby.transport.Endpoint;
import com.codename1.nearby.transport.IncomingConnection;
import com.codename1.nearby.transport.NearbyTransport;
import com.codename1.nearby.transport.Payload;
import com.codename1.nearby.transport.PayloadTransferUpdate;
import com.codename1.nearby.transport.TransportListener;
import com.codename1.nearby.transport.TransportStrategy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/// `NearbyLink` over core's `com.codename1.nearby.transport`: devices advertise and
/// discover Office's service id, and frames travel as byte payloads, or as file payloads
/// when they are past the platform's byte limit. The transport delivers on the EDT, so
/// nothing here needs marshalling.
///
/// A connection request is accepted at the link: a connection carries nothing by itself,
/// and every frame on it is judged by whoever receives it (an offer still asks first).
public final class TransportLink implements NearbyLink, TransportListener {
    /// The service id Office advertises.
    public static final String SERVICE = "com.codenameone.office";

    /// Hears about devices in range.
    public interface Peers {
        /// A device running Office came into range, or connected.
        ///
        /// #### Parameters
        ///
        /// - `peer`: its id
        /// - `name`: the name it advertises
        /// - `connected`: whether frames can now be sent to it
        void peer(String peer, String name, boolean connected);

        /// A device went out of range or disconnected.
        ///
        /// #### Parameters
        ///
        /// - `peer`: its id
        void lost(String peer);

        /// A nearby device asks to connect. Nothing is accepted until the person says so:
        /// call `answer.accept(true)` to connect, `false` to refuse.
        ///
        /// #### Parameters
        ///
        /// - `peer`: the endpoint id
        /// - `name`: the name the device advertises, cleaned for display
        /// - `token`: the authentication token both devices show, or null
        /// - `answer`: receives the person's decision, once
        void requested(String peer, String name, String token, Consumer<Boolean> answer);
    }

    private final String localName;
    private final Peers peers;
    private final Map<String, Endpoint> endpoints = new LinkedHashMap<String, Endpoint>();
    private final List<Receiver> receivers = new ArrayList<Receiver>();

    /// A link that advertises under a name.
    ///
    /// #### Parameters
    ///
    /// - `localName`: the name other devices see
    /// - `peers`: hears about devices in range
    public TransportLink(String localName, Peers peers) {
        this.localName = localName;
        this.peers = peers;
    }

    /// Whether this device has a nearby transport at all.
    ///
    /// #### Returns
    ///
    /// true when it does
    public static boolean isSupported() {
        return NearbyTransport.isSupported();
    }

    /// Starts advertising and discovering.
    public void start() {
        NearbyTransport.addTransportListener(this);
        NearbyTransport.requestPermissions().ready(ok -> {
            if (Boolean.TRUE.equals(ok)) {
                NearbyTransport.startAdvertising(SERVICE, localName, TransportStrategy.CLUSTER);
                NearbyTransport.startDiscovery(SERVICE, TransportStrategy.CLUSTER);
            }
        });
    }

    /// Stops the radio and forgets every device.
    public void stop() {
        NearbyTransport.removeTransportListener(this);
        NearbyTransport.stopAdvertising();
        NearbyTransport.stopDiscovery();
        for (Endpoint e : endpoints.values()) {
            NearbyTransport.disconnect(e);
        }
        endpoints.clear();
    }

    /// Connects to a device found in range.
    ///
    /// #### Parameters
    ///
    /// - `peer`: its id
    public void connect(String peer) {
        Endpoint e = endpoints.get(peer);
        if (e != null) {
            NearbyTransport.requestConnection(e, localName);
        }
    }

    @Override
    public void send(String peer, byte[] data) {
        Endpoint e = endpoints.get(peer);
        if (e == null) {
            return;
        }
        int max = NearbyTransport.getMaxPayloadSize();
        if (max <= 0 || data.length <= max) {
            NearbyTransport.send(e, Payload.fromBytes(data));
            return;
        }
        try {
            FileSystemStorage fs = FileSystemStorage.getInstance();
            String path = fs.getAppHomePath() + "nearby-out-" + System.currentTimeMillis() + ".bin";
            OutputStream out = fs.openOutputStream(path);
            try {
                out.write(data);
            } finally {
                out.close();
            }
            NearbyTransport.send(e, Payload.fromFile(path));
        } catch (IOException ex) {
            Log.e(ex);
        }
    }

    @Override
    public void addReceiver(Receiver r) {
        if (!receivers.contains(r)) {
            receivers.add(r);
        }
    }

    @Override
    public void removeReceiver(Receiver r) {
        receivers.remove(r);
    }

    @Override
    public void endpointFound(Endpoint endpoint) {
        endpoints.put(endpoint.getId(), endpoint);
        peers.peer(endpoint.getId(), NearbyMessage.clean(endpoint.getName()), false);
    }

    @Override
    public void endpointLost(Endpoint endpoint) {
        endpoints.remove(endpoint.getId());
        peers.lost(endpoint.getId());
    }

    @Override
    public void connectionRequested(IncomingConnection request) {
        final IncomingConnection r = request;
        endpoints.put(r.getEndpoint().getId(), r.getEndpoint());
        // a device in range is not a device the person trusts: ask, naming it
        peers.requested(r.getEndpoint().getId(), NearbyMessage.clean(r.getEndpoint().getName()),
                r.getAuthenticationToken(), ok -> {
                    if (Boolean.TRUE.equals(ok)) {
                        r.accept();
                    } else {
                        r.reject();
                    }
                });
    }

    @Override
    public void connected(Endpoint endpoint) {
        endpoints.put(endpoint.getId(), endpoint);
        peers.peer(endpoint.getId(), NearbyMessage.clean(endpoint.getName()), true);
    }

    @Override
    public void connectionFailed(Endpoint endpoint, NearbyException error) {
        Log.p("Nearby connection failed: " + error.getMessage());
    }

    @Override
    public void disconnected(Endpoint endpoint) {
        peers.lost(endpoint.getId());
    }

    @Override
    public void payloadReceived(Endpoint endpoint, Payload payload) {
        byte[] data = payload.getType() == Payload.TYPE_BYTES ? payload.getBytes() : readFile(payload.getPath());
        if (data == null || data.length == 0) {
            return;
        }
        List<Receiver> copy = new ArrayList<Receiver>(receivers);
        for (Receiver r : copy) {
            r.received(endpoint.getId(), data);
        }
    }

    @Override
    public void payloadProgress(Endpoint endpoint, PayloadTransferUpdate update) {
        // progress is not shown; the receiver acts on the whole frame
    }

    // a file payload is read only when it is within the frame limit, then deleted
    private static byte[] readFile(String path) {
        if (path == null) {
            return new byte[0];
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            if (fs.getLength(path) > NearbyMessage.MAX_BODY + 1024L) {
                return new byte[0];
            }
            InputStream in = fs.openInputStream(path);
            try {
                return Util.readInputStream(in);
            } finally {
                in.close();
                fs.delete(path);
            }
        } catch (IOException ex) {
            Log.e(ex);
            return new byte[0];
        }
    }
}
