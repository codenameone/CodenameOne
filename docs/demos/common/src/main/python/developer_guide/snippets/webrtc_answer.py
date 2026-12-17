# Python twin of webrtc-answer (scripts/developer-guide/guide_languages.rb).


def snippet(pc, media, signalling, offer):
    # tag::webrtc-answer[]
    def on_remote_set(done):
        pc.addTrack(media.getAudio())
        pc.addTrack(media.getVideo())

        def on_answer(answer):
            def on_local_set(sent):
                signalling.send(answer)

            pc.setLocalDescription(answer).ready(on_local_set)

        pc.createAnswer().ready(on_answer)

    pc.setRemoteDescription(offer).ready(on_remote_set)
    # end::webrtc-answer[]
