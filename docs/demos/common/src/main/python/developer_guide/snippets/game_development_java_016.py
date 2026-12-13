# Python twin of game-development-java-016 (scripts/developer-guide/guide_languages.rb).


def snippet(world, bodyA, bodyB, ground, body, ax, ay, bx, by, px, py, pivotXpx, pivotYpx, getInput):
    # tag::game-development-java-016[]
    # a hinge the two bodies pivot around (anchor in pixels)
    world.createRevoluteJoint(bodyA, bodyB, pivotXpx, pivotYpx)
    # a fixed-length link, like a rod between two crates
    world.createDistanceJoint(bodyA, bodyB, ax, ay, bx, by, 0.0, 0.0)
    # drag a body toward the finger -- great for "pick up and throw"
    drag = world.createMouseJoint(ground, body, px, py, 1000.0)
    # ... while the finger moves:
    drag.setTarget(getInput().getPointerX(), getInput().getPointerY())
    # ... on release:
    drag.destroy()
    # end::game-development-java-016[]
