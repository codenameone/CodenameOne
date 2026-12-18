# Python twin of platformer-solver (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import Solver
from java.com.codename1.ui import Display


def snippet(level):
    # tag::platformer-solver[]
    solver = Solver(level, 42, 7)
    solver.setMaxTicks(60 * 120)
    run = solver.solve(2000000)
    if run is None:
        closest = solver.getClosest()
        Display.getInstance().setProperty("closest", closest[0] + "," + closest[1])
    # end::platformer-solver[]
