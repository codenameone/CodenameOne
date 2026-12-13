# Python twin of platformer-brain (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import Actor, AIBrain, Fx


def snippet(world):
    # tag::platformer-brain[]
    slime = Actor("slime", Fx.of(64), Fx.of(16), Fx.of(12), Fx.of(10))
    brain = AIBrain()
    patrol = brain.addState("patrol", AIBrain.Patrol())
    chase = brain.addState("chase", AIBrain.Chase(True))
    patrol.addTransition(AIBrain.TargetWithin(Fx.of(96), True), chase)
    chase.addTransition(AIBrain.Not(AIBrain.TargetWithin(Fx.of(160), False)), patrol)
    slime.setBrain(brain)
    world.addActor(slime)
    # end::platformer-brain[]
