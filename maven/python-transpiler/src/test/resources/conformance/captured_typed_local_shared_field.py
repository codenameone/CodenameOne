class Step:
    def __init__(self, url):
        self.url = url
        self.status = 0


class Seat:
    def __init__(self):
        self.status = "empty"


def run(url):
    step = Step(url)

    def after():
        if step.status == 0:
            return "unreached " + step.url
        return "status " + str(step.status)
    first = after()
    step.status = 200
    return first + ", " + after()


print(run("/login"))
print(Seat().status)
