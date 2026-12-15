# Python twin of monetization-java-005 (scripts/developer-guide/guide_languages.rb).
import threading

from java.com.codename1.io import Storage


# tag::monetization-java-005[]
NUM_WORLDS_KEY = "NUM_WORLDS.dat"

# One lock stands in for the synchronized blocks on the key string: the
# read and the read-modify-write must not interleave with each other.
_num_worlds_lock = threading.Lock()


def get_num_worlds():
    with _num_worlds_lock:
        s = Storage.getInstance()
        if s.exists(NUM_WORLDS_KEY):
            return int(s.readObject(NUM_WORLDS_KEY))
        return 0


def add_world():
    with _num_worlds_lock:
        s = Storage.getInstance()
        count = 0
        if s.exists(NUM_WORLDS_KEY):
            count = int(s.readObject(NUM_WORLDS_KEY))
        count += 1
        s.writeObject(NUM_WORLDS_KEY, count)
# end::monetization-java-005[]
