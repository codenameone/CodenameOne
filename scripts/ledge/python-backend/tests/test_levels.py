# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``LevelAiTest`` and ``LevelsTest``, ported. The rules are Java and are
tested in full by the Java server's suite; these hold the facade to them."""
import threading

import api
from ledge import levels
from ledge.ai import level_ai

SEEDS = (1, 2, 77, 123456789)


def test_the_route_answers_players_only(client):
    who = api.player("designer")
    level = api.ok(api.post(client, "/api/levels/generate", who, {"prompt": "a short meadow", "seed": 3}))
    assert levels.check(level["sketch"], level_ai.SOLVER_BUDGET)
    assert api.post(client, "/api/levels/generate", None, {"prompt": "a short meadow", "seed": 3}).status_code == 401
    assert api.post(client, "/api/levels/generate", who,
                    {"prompt": "spikes and " * 40, "seed": 3}).status_code == 400


def test_every_answer_can_be_finished():
    for i, ask in enumerate(("", "a long cave full of spikes", "SKY WITH JUMPS", "enemies in a factory")):
        level = level_ai.generate(ask, i)
        assert level["source"] == "pieces"
        assert levels.check(level["sketch"], level_ai.SOLVER_BUDGET), ask


def test_the_words_pick_the_world():
    assert '"cavern"' in level_ai.generate("a dark crystal cave", 1)["sketch"]
    assert '"forge"' in level_ai.generate("A LAVA FORGE", 1)["sketch"]


def test_a_model_reply_loses_its_fence():
    assert level_ai.sketch_of('Here you go:\n```\n{"a":1}\n---\n...\n```') == '{"a":1}\n---\n...\n'


def test_every_demo_finishes_on_every_seed():
    for i in range(len(levels.IDS)):
        for seed in SEEDS:
            assert levels.replay(i, seed, levels.demo(i)).complete, "%s on seed %d" % (levels.IDS[i], seed)


def test_others_are_served_while_the_model_draws(app, client, monkeypatch):
    who = api.player("patient")
    others = []

    def ask(words):
        other = threading.Thread(target=lambda: others.append(api.get(app.test_client(), "/api/me", who).status_code))
        other.start()
        other.join(10)
        return None

    monkeypatch.setattr(level_ai, "base", lambda: "http://localhost")
    monkeypatch.setattr(level_ai, "ask", ask)
    api.ok(api.post(client, "/api/levels/generate", who, {"prompt": "a short meadow", "seed": 3}))
    assert others == [200]
