# Python twin of platformer-view (scripts/developer-guide/guide_languages.rb).


def snippet(view, hills, clouds):
    # tag::platformer-view[]
    view.addBackground(clouds, 0.2, 0)    # far: moves at a fifth of the camera
    view.addBackground(hills, 0.5, 40)    # nearer: half speed
    view.getCamera().setDeadZone(48, 32)
    view.getCamera().setLookAhead(0.2)
    view.setDepth(True)                    # the same world, drawn in 2.5D
    view.setDepthLook(40.0, 0.25, 1.5)
    # end::platformer-view[]
