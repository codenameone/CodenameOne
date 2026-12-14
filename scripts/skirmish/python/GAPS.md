# Gaps found porting Skirmish to Python

## None is not accepted for an array parameter

A Java constructor or method with an array parameter rejects `None`, although
the same call accepts `None` for any other reference parameter (the generated
overload check is `JavaBridge.isNone(arg) || arg instanceof T`; for arrays it
is `arrOk(arg)`, which has no `isNone` branch).

Repro, from `skirmish/battle/driver.py` (`MissionDriver`):

```python
from java.com.codenameone.examples.skirmish.rules.forge import MissionRun
MissionRun(pack, "hold-the-ford", 1, None)
```

`MissionRun(ContentPack pack, String missionId, long seed, String[] ownDeck)`
treats a null `ownDeck` as "the mission fixes the deck".

```
TypeError: MissionRun.__init__() got (ContentPack, str, int, NoneType); it takes
MissionRun(ContentPack, String, long, String[])
```

Expected: `None` is a null array, as it is a null `String`. Every Forge mission
that sets its own deck (the official campaign's) cannot start until this is
fixed; the port does not pass an empty list instead, because an empty deck is
not "no deck".
