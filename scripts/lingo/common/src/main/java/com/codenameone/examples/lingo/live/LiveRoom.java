/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.live;

import com.codename1.io.Log;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.webrtc.IceCandidate;
import com.codename1.webrtc.LocalMedia;
import com.codename1.webrtc.MediaTrack;
import com.codename1.webrtc.PeerConnection;
import com.codename1.webrtc.PeerConnectionConfig;
import com.codename1.webrtc.SessionDescription;
import com.codename1.webrtc.VideoView;
import com.codename1.webrtc.WebRtc;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A live class on video.
///
/// The host is the hub: every learner holds one peer connection, to the
/// host, and the host holds one to each learner. That is the shape of a
/// small class -- everyone sees the teacher, the teacher sees everyone --
/// and it keeps a phone from opening a connection per classmate. A class of
/// more than a handful wants an SFU instead; the signaling stays the same.
///
/// The signaling goes over the app's live channel, which the server relays
/// only between people seated in the session while it is live:
///
/// - a learner entering sends `hello` to the room;
/// - the host answers a `hello` with an `offer` to that learner alone;
/// - `answer` and `ice` go back and forth; `bye` closes one connection.
///
/// Early ICE candidates are kept until the remote description is set,
/// since a candidate cannot be added before it.
public final class LiveRoom {
    private static LiveRoom current;

    private final LiveSessionDto session;
    private final boolean host;
    private final Form previous;
    private final Map<String, Peer> peers = new LinkedHashMap<String, Peer>();
    private LocalMedia media;
    private Form form;
    private Container stage;
    private Container self;
    private boolean muted;
    private boolean cameraOff;

    private static final class Peer {
        final String username;
        final String name;
        PeerConnection connection;
        MediaTrack video;
        boolean remoteSet;
        final List<IceCandidate> early = new ArrayList<IceCandidate>();

        Peer(String username, String name) {
            this.username = username;
            this.name = name;
        }
    }

    private LiveRoom(LiveSessionDto session, Form previous) {
        this.session = session;
        this.previous = previous;
        this.host = session.mine();
    }

    public static void enter(LiveSessionDto session, Form previous) {
        if (current != null) {
            current.leave(false);
        }
        current = new LiveRoom(session, previous);
        com.codenameone.examples.lingo.Telemetry.liveJoined(current.host);
        current.build();
    }

    private void build() {
        form = new Form("", new BorderLayout());
        form.setName("LiveRoom");
        form.setUIID("LnRoom");
        form.getContentPane().setUIID("LnRoom");
        form.getToolbar().hideToolbar();
        Ui.watch(form);
        Container bar = new Container(new BorderLayout());
        bar.setUIID("LnRoomBar");
        bar.setSafeArea(true);
        Container words = new Container(BoxLayout.y());
        words.add(BoxLayout.encloseX(new Label(Lang.tr("LIVE"), "LnLiveBadge")));
        words.add(new Label(session.title(), "LnRoomTitle"));
        bar.add(BorderLayout.CENTER, words);
        form.add(BorderLayout.NORTH, bar);
        stage = new Container(new BorderLayout());
        stage.setUIID("LnRoom");
        stage.setName("stage");
        self = new Container(new BorderLayout());
        self.setUIID("LnSelfView");
        self.setPreferredSize(new com.codename1.ui.geom.Dimension(CN.convertToPixels(24),
                CN.convertToPixels(32)));
        Container layers = new Container(new LayeredLayout());
        layers.add(stage);
        layers.add(FlowLayout.encloseRightBottom(self));
        form.add(BorderLayout.CENTER, layers);
        form.add(BorderLayout.SOUTH, controls());
        form.setBackCommand(com.codename1.ui.Command.create("", null, e -> leave(true)));
        waiting(host ? Lang.tr("You're live. Learners appear here as they join.")
                : Lang.tr("Connecting to {0}...", session.hostName()));
        form.show();
        if (!WebRtc.isSupported()) {
            waiting(Lang.tr("Live video needs the phone app. The class is on: open Lingo on "
                    + "iOS or Android to take part."));
            return;
        }
        LiveChannel.listen(this, new LiveChannel.Adapter() {
            @Override
            public void sessionChanged(String id, String state) {
                if (id.equals(session.id()) && "ended".equals(state)) {
                    Ui.say(Lang.tr("The class has ended"));
                    leave(true);
                }
            }

            @Override
            public void signal(String room, String from, String fromName, boolean fromHost,
                    String kind, String data) {
                if (room.equals(session.id())) {
                    signalled(from, fromName, fromHost, kind, data);
                }
            }
        });
        WebRtc.openUserMedia(true, true, true).ready(opened -> {
            if (current != this) {
                opened.release();
                return;
            }
            media = opened;
            if (media.getVideo() != null) {
                self.removeAll();
                self.add(BorderLayout.CENTER, new VideoView(media.getVideo(), true));
                form.revalidate();
            }
            if (!host) {
                LiveChannel.signal(session.id(), "", "hello", "");
            }
        }).except(failure -> {
            Ui.say(Lang.tr("Lingo needs the camera and microphone for live classes"));
            leave(true);
        });
    }

    private Container controls() {
        Container row = new Container(new FlowLayout(Component.CENTER));
        row.setUIID("LnRoomBar");
        row.setSafeArea(true);
        final Button mute = new Button("", "LnRoomButton");
        mute.setName("mute");
        FontImage.setMaterialIcon(mute, FontImage.MATERIAL_MIC, 5);
        mute.addActionListener(e -> {
            muted = !muted;
            if (media != null && media.getAudio() != null) {
                media.getAudio().setEnabled(!muted);
            }
            FontImage.setMaterialIcon(mute, muted ? FontImage.MATERIAL_MIC_OFF
                    : FontImage.MATERIAL_MIC, 5);
        });
        final Button camera = new Button("", "LnRoomButton");
        camera.setName("camera");
        FontImage.setMaterialIcon(camera, FontImage.MATERIAL_VIDEOCAM, 5);
        camera.addActionListener(e -> {
            cameraOff = !cameraOff;
            if (media != null && media.getVideo() != null) {
                media.getVideo().setEnabled(!cameraOff);
            }
            FontImage.setMaterialIcon(camera, cameraOff ? FontImage.MATERIAL_VIDEOCAM_OFF
                    : FontImage.MATERIAL_VIDEOCAM, 5);
        });
        Button flip = new Button("", "LnRoomButton");
        flip.setName("flip");
        FontImage.setMaterialIcon(flip, FontImage.MATERIAL_CAMERASWITCH, 5);
        flip.addActionListener(e -> {
            if (media != null && media.getVideo() != null) {
                media.getVideo().switchCamera();
            }
        });
        Button end = new Button("", "LnRoomHangUp");
        end.setName("leave-room");
        FontImage.setMaterialIcon(end, FontImage.MATERIAL_CALL_END, 5);
        end.addActionListener(e -> leave(true));
        row.add(mute).add(camera).add(flip).add(end);
        return row;
    }

    private void waiting(String text) {
        stage.removeAll();
        // In the top part of the stage: the self view sits at its bottom.
        Container box = new Container(BoxLayout.y());
        box.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        box.getAllStyles().setPaddingTop(28);
        box.add(BorderLayout.centerAbsolute(Ui.avatar(host ? Session.user().displayName()
                : session.hostName())));
        box.add(Ui.text(text, "LnRoomText"));
        stage.add(BorderLayout.NORTH, box);
        form.revalidate();
    }

    // ---------------------------------------------------------- signaling

    private void signalled(String from, String fromName, boolean fromHost, String kind,
            String data) {
        if ("hello".equals(kind) && host) {
            Peer peer = replace(from, fromName);
            peer.connection.createOffer().ready(offer -> peer.connection.setLocalDescription(offer)
                    .ready(done -> LiveChannel.signal(session.id(), from, "offer",
                            offer.getSdp())).except(this::failed)).except(this::failed);
        } else if ("offer".equals(kind) && !host && fromHost) {
            final Peer peer = replace(from, fromName);
            peer.connection.setRemoteDescription(new SessionDescription(SessionDescription.OFFER,
                    data)).ready(set -> {
                        remoteSet(peer);
                        peer.connection.createAnswer().ready(answer ->
                                peer.connection.setLocalDescription(answer).ready(done ->
                                        LiveChannel.signal(session.id(), from, "answer",
                                                answer.getSdp())).except(this::failed))
                                .except(this::failed);
                    }).except(this::failed);
        } else if ("answer".equals(kind)) {
            final Peer peer = peers.get(from);
            if (peer != null) {
                peer.connection.setRemoteDescription(new SessionDescription(
                        SessionDescription.ANSWER, data)).ready(set -> remoteSet(peer))
                        .except(this::failed);
            }
        } else if ("ice".equals(kind)) {
            Peer peer = peers.get(from);
            IceCandidate candidate = candidate(data);
            if (peer != null && candidate != null) {
                if (peer.remoteSet) {
                    peer.connection.addIceCandidate(candidate);
                } else {
                    peer.early.add(candidate);
                }
            }
        } else if ("bye".equals(kind)) {
            drop(from);
        }
    }

    /// A fresh connection to `username`, closing any older one: a learner
    /// who drops and comes back says hello again.
    private Peer replace(final String username, String name) {
        drop(username);
        final Peer peer = new Peer(username, name);
        peer.connection = WebRtc.createPeerConnection(new PeerConnectionConfig(),
                new PeerConnection.Listener() {
                    @Override
                    public void iceCandidate(PeerConnection connection, IceCandidate c) {
                        LiveChannel.signal(session.id(), username, "ice",
                                (c.getSdpMid() == null ? "" : c.getSdpMid()) + "\t"
                                + c.getSdpMLineIndex() + "\t" + c.getCandidate());
                    }

                    @Override
                    public void stateChanged(PeerConnection connection, String state) {
                        if (PeerConnection.FAILED.equals(state)) {
                            drop(username);
                        }
                    }

                    @Override
                    public void remoteTrack(PeerConnection connection, MediaTrack track) {
                        if (track.isVideo()) {
                            peer.video = track;
                            render();
                        }
                    }
                });
        if (media != null) {
            if (media.getAudio() != null) {
                peer.connection.addTrack(media.getAudio());
            }
            if (media.getVideo() != null) {
                peer.connection.addTrack(media.getVideo());
            }
        }
        peers.put(username, peer);
        return peer;
    }

    private void remoteSet(Peer peer) {
        peer.remoteSet = true;
        for (IceCandidate each : peer.early) {
            peer.connection.addIceCandidate(each);
        }
        peer.early.clear();
    }

    private void drop(String username) {
        Peer peer = peers.remove(username);
        if (peer != null) {
            peer.connection.close();
            render();
        }
    }

    /// The learner sees the host; the host sees everyone, in a grid.
    private void render() {
        List<Peer> showing = new ArrayList<Peer>();
        for (Peer p : peers.values()) {
            if (p.video != null) {
                showing.add(p);
            }
        }
        if (showing.isEmpty()) {
            waiting(host ? Lang.tr("You're live. Learners appear here as they join.")
                    : Lang.tr("Waiting for {0}'s video...", session.hostName()));
            return;
        }
        stage.removeAll();
        int columns = showing.size() == 1 ? 1 : 2;
        Container grid = new Container(new GridLayout((showing.size() + columns - 1) / columns,
                columns));
        for (Peer p : showing) {
            Container tile = new Container(new LayeredLayout());
            tile.add(new VideoView(p.video, false));
            tile.add(FlowLayout.encloseBottom(new Label(p.name, "LnEngine")));
            grid.add(tile);
        }
        stage.add(BorderLayout.CENTER, grid);
        form.revalidate();
    }

    private void failed(Throwable why) {
        Log.e(why);
        Ui.say(Lang.tr("The video connection failed"));
    }

    private static IceCandidate candidate(String data) {
        int a = data.indexOf('\t');
        int b = a < 0 ? -1 : data.indexOf('\t', a + 1);
        if (b < 0) {
            return null;
        }
        String mid = data.substring(0, a);
        int index;
        try {
            index = Integer.parseInt(data.substring(a + 1, b));
        } catch (NumberFormatException bad) {
            return null;
        }
        return new IceCandidate(mid.length() == 0 ? null : mid, index, data.substring(b + 1));
    }

    /// Closes every connection; `back` returns to the screen the room was
    /// opened from.
    private void leave(boolean back) {
        LiveChannel.unlisten(this);
        LiveChannel.signal(session.id(), "", "bye", "");
        for (Peer p : new ArrayList<Peer>(peers.values())) {
            p.connection.close();
        }
        peers.clear();
        if (media != null) {
            media.release();
            media = null;
        }
        if (current == this) {
            current = null;
        }
        if (back && previous != null) {
            previous.showBack();
        }
    }
}
