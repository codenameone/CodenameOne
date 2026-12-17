# Python twin of game-development-java-010.
from java.com.codename1.gaming import GameView, Model
from java.com.codename1.gpu import Material, Primitives


# tag::game-development-java-010[]
class CrateScene(GameView):
    def onSetup(self, device):
        cubeMesh = Primitives.cube(device, 1.0)
        gold = Material(Material.Type.PHONG).setColor(0xffffcc33).setShininess(32)
        self.crate = Model(cubeMesh, gold).setPosition(0, 0.5, 0)
        self.addModel(self.crate)

        self.getLight().setDirection(-1, -1, -0.5)   # shade the lit material

    def update(self, dt):
        self.crate.setRotation(0, self.crate.getRotationY() + 60 * dt, 0)  # spin
# end::game-development-java-010[]
