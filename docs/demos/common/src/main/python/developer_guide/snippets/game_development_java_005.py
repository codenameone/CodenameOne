# Python twin of game-development-java-005.
from java.com.codename1.gaming import GameView


# tag::game-development-java-005[]
class MemoryGame(GameView):
    def __init__(self):
        super().__init__()
        self.cards = []

    def flipUp(self, card):
        # ... start the flip animation ...
        pass

    def update(self, dt):
        # ... advance flip animations, count down the mismatch timer ...
        if self.getInput().wasPointerPressed():
            px = self.getInput().getPointerX()
            py = self.getInput().getPointerY()
            for card in self.cards:
                b = card.sprite.getBounds()
                if b.contains(px, py):
                    self.flipUp(card)
                    break
# end::game-development-java-005[]
