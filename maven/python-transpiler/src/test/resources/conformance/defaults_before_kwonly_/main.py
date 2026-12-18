# A connection made through a defaulted class parameter that comes before a
# keyword-only one, joined with another module's connection: the defaults
# fill the positional parameters they belong to, so the cursor it opens is
# a live class and its methods are in the build.
import sys

from eng import Engine

print(Engine(len(sys.argv) < 100).rows())
