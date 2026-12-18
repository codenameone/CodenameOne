# Python twin of game-builder-java-002.
from java.com.codename1.gaming.level import GameElement, GameSceneView
from java.com.codename1.ui import Display


def snippet():
    # tag::game-builder-java-002[]
    class SlimeScene(GameSceneView):
        def onUpdate(self, dt):
            # The generated companion switches the built-in arcade behaviour on, and
            # that already patrols enemies and collects pickups. A scene doing the
            # work itself calls setArcadeBehavior(false) in its constructor -- with
            # both running, the built-in patrol and the step below cancel out and
            # the slime stalls.
            in_ = self.getInput()
            scene = self.getScene()
            # The editor names a stamped object after the asset's display name, so
            # the generated companion has a field like duke1 rather than "player".
            # Look the sprite up by asset id instead of assuming a field name.
            player = self.findByAsset("player")
            # Backwards, because collecting a coin removes it from the scene and a
            # forward loop would step over the next sprite.
            for i in range(scene.size() - 1, -1, -1):
                s = scene.get(i)
                # Tile sprites carry a Layer in their user data, not a GameElement, so
                # a plain cast fails on the first frame of any scene with painted
                # tiles. elementOf() answers null for those. It also matters that this
                # is not a cast: ParparVM does not check them, so on iOS a bad cast
                # reads the wrong object's fields instead of throwing.
                el = self.elementOf(s)
                if el is None:
                    continue
                aid = el.getAssetId()
                if aid == "player":
                    if in_.isGameKeyDown(Display.GAME_RIGHT):
                        s.setX(s.getX() + 200 * dt)
                    # jump height, lives, gravity... all read from el.getInt(...)/getDouble(...)
                elif aid == "slime":
                    # speed is pixels per second, so scale it by the frame delta --
                    # otherwise the patrol runs at whatever rate the device renders at
                    s.setX(s.getX() + el.getDouble("speed", 60) * dt)
                elif aid == "coin":
                    if s.intersects(player):
                        self.addScore(el.getInt("value", 10))
                        scene.remove(s)   # consume it, or it scores again every frame

    # end::game-builder-java-002[]
    return SlimeScene
