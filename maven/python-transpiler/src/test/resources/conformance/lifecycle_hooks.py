# The entry class reaches the main module's lifecycle functions by name,
# after the module ran: stop() and destroy() here, and none for pause. A hook
# that raises is reported on stderr, never thrown into the entry class.
flushed = []


def stop():
    flushed.append("stop")
    print("stop ran, flushed", flushed)


def destroy():
    print("destroy ran")
    raise ValueError("a failing hook is reported, not thrown")


print("main ran")
