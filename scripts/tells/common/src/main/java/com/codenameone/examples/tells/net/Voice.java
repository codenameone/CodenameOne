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
package com.codenameone.examples.tells.net;

import com.codename1.io.Log;
import com.codename1.webrtc.IceCandidate;
import com.codename1.webrtc.LocalMedia;
import com.codename1.webrtc.MediaTrack;
import com.codename1.webrtc.PeerConnection;
import com.codename1.webrtc.PeerConnectionConfig;
import com.codename1.webrtc.SessionDescription;
import com.codename1.webrtc.WebRtc;
import java.util.ArrayList;
import java.util.List;

/// Voice at an online table: one WebRTC connection to every other person
/// there, audio only, the way friends talk across a real table.
///
/// The server relays the handshake over the table socket and reads none of
/// it; the sound flows between the phones. Peers are named by **seat**, both
/// ways, so no account name reaches another phone. Of any two people, the
/// one in the lower seat makes the offer: everyone says hello to every seat
/// once the microphone is open, and a hello from a higher seat is answered
/// with an offer, one from a lower seat with a hello back. Bots never answer.
///
/// Where the platform has no WebRTC (the simulator, a browser build) or the
/// microphone is refused, the table plays on in silence.
public final class Voice {
    /// Sends one handshake message to the person at a server seat.
    public interface Out {
        void signal(int seat, String kind, String data);
    }

    private static final int SEATS = 6;

    private final Out out;
    private final PeerConnection[] peers = new PeerConnection[SEATS];
    private final boolean[] remoteSet = new boolean[SEATS];
    private final List<List<IceCandidate>> early = new ArrayList<List<IceCandidate>>();
    private LocalMedia media;
    private int me = -1;
    private boolean muted;
    private boolean closed;

    public Voice(Out out) {
        this.out = out;
        for (int i = 0; i < SEATS; i++) {
            early.add(new ArrayList<IceCandidate>());
        }
    }

    /// Whether this platform can talk at all.
    public static boolean available() {
        return WebRtc.isSupported();
    }

    /// Opens the microphone and says hello from server seat `seat`.
    public void start(int seat) {
        if (me >= 0 || closed || !available()) {
            return;
        }
        me = seat;
        WebRtc.openUserMedia(true, false, true).ready(opened -> {
            if (closed) {
                opened.release();
                return;
            }
            media = opened;
            applyMute();
            WebRtc.setSpeakerphone(true);
            for (int s = 0; s < SEATS; s++) {
                if (s != me) {
                    out.signal(s, "hello", "");
                }
            }
        }).except(refused -> Log.p("Voice: no microphone, " + refused));
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        applyMute();
    }

    private void applyMute() {
        if (media != null && media.getAudio() != null) {
            media.getAudio().setEnabled(!muted);
        }
    }

    /// A handshake message from the person at server seat `from`.
    public void signal(final int from, String kind, String data) {
        if (closed || media == null || from < 0 || from >= SEATS || from == me) {
            return;
        }
        if ("hello".equals(kind)) {
            if (me < from) {
                final PeerConnection pc = connect(from);
                pc.createOffer().ready(offer -> pc.setLocalDescription(offer)
                        .ready(done -> out.signal(from, "offer", offer.getSdp())).except(Voice::failed))
                        .except(Voice::failed);
            } else if (peers[from] == null) {
                out.signal(from, "hello", "");
            }
        } else if ("offer".equals(kind) && from < me) {
            final PeerConnection pc = connect(from);
            pc.setRemoteDescription(new SessionDescription(SessionDescription.OFFER, data)).ready(set -> {
                remoteSet(from);
                pc.createAnswer().ready(answer -> pc.setLocalDescription(answer)
                        .ready(done -> out.signal(from, "answer", answer.getSdp())).except(Voice::failed))
                        .except(Voice::failed);
            }).except(Voice::failed);
        } else if ("answer".equals(kind) && peers[from] != null) {
            peers[from].setRemoteDescription(new SessionDescription(SessionDescription.ANSWER, data))
                    .ready(set -> remoteSet(from)).except(Voice::failed);
        } else if ("ice".equals(kind) && peers[from] != null) {
            IceCandidate c = candidate(data);
            if (c != null) {
                if (remoteSet[from]) {
                    peers[from].addIceCandidate(c);
                } else {
                    early.get(from).add(c);
                }
            }
        } else if ("bye".equals(kind)) {
            drop(from);
        }
    }

    private PeerConnection connect(final int seat) {
        drop(seat);
        PeerConnection pc = WebRtc.createPeerConnection(new PeerConnectionConfig(), new PeerConnection.Listener() {
            @Override
            public void iceCandidate(PeerConnection connection, IceCandidate c) {
                out.signal(seat, "ice", (c.getSdpMid() == null ? "" : c.getSdpMid()) + "\t"
                        + c.getSdpMLineIndex() + "\t" + c.getCandidate());
            }

            @Override
            public void stateChanged(PeerConnection connection, String state) {
                if (PeerConnection.FAILED.equals(state)) {
                    drop(seat);
                }
            }

            @Override
            public void remoteTrack(PeerConnection connection, MediaTrack track) {
                // Audio plays by itself once it arrives; there is nothing to show.
            }
        });
        if (media.getAudio() != null) {
            pc.addTrack(media.getAudio());
        }
        peers[seat] = pc;
        return pc;
    }

    private void remoteSet(int seat) {
        remoteSet[seat] = true;
        for (IceCandidate c : early.get(seat)) {
            peers[seat].addIceCandidate(c);
        }
        early.get(seat).clear();
    }

    private void drop(int seat) {
        if (peers[seat] != null) {
            peers[seat].close();
            peers[seat] = null;
        }
        remoteSet[seat] = false;
        early.get(seat).clear();
    }

    /// Hangs up on everyone and closes the microphone.
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (int s = 0; s < SEATS; s++) {
            if (peers[s] != null) {
                out.signal(s, "bye", "");
            }
            drop(s);
        }
        if (media != null) {
            media.release();
            media = null;
        }
    }

    private static void failed(Throwable why) {
        Log.e(why);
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
}
