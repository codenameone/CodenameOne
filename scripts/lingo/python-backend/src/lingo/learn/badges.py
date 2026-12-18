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
"""``Badges``: the achievements, what each counts and how far it is."""

LESSONS = "lessons"
STREAK = "streak"
XP = "xp"
SPOKEN = "spoken"
PERFECT = "perfect"
CERTIFICATES = "certificates"
LANGUAGES = "languages"
TIPS = "tips"


class Badge:
    def __init__(self, id, title, description, icon, xp, metric, goal):
        self.id = id
        self.title = title
        self.description = description
        self.icon = icon
        self.xp = xp
        self.metric = metric
        self.goal = goal

    def dto(self, value, unlocked_at):
        # AchievementDto(id, title, description, icon, xp, unlocked, unlockedAt, progress, goal)
        return {"id": self.id, "title": self.title, "description": self.description, "icon": self.icon,
                "xp": self.xp, "unlocked": unlocked_at > 0, "unlockedAt": unlocked_at,
                "progress": min(value, self.goal), "goal": self.goal}


class Counts:
    def __init__(self, stats, certificates, languages, tips):
        self.stats = stats
        self.certificates = certificates
        self.languages = languages
        self.tips = tips

    def value(self, metric):
        st = self.stats
        if metric == LESSONS:
            return st.lessons_done or 0
        if metric == STREAK:
            return max(st.streak or 0, st.best_streak or 0)
        if metric == XP:
            return st.xp or 0
        if metric == SPOKEN:
            return st.spoken or 0
        if metric == PERFECT:
            return st.perfect or 0
        if metric == CERTIFICATES:
            return self.certificates
        if metric == LANGUAGES:
            return self.languages
        return self.tips if metric == TIPS else 0


ALL = [
    Badge("first-words", "First words", "Finish your first lesson", "record_voice_over", 10, LESSONS, 1),
    Badge("on-fire", "On fire", "Practise three days in a row", "local_fire_department", 20, STREAK, 3),
    Badge("perfect-pitch", "Perfect pitch", "Score 100 on a lesson", "graphic_eq", 25, PERFECT, 1),
    Badge("chatterbox", "Chatterbox", "Say 50 phrases out loud", "forum", 30, SPOKEN, 50),
    Badge("scholar", "Scholar", "Finish ten lessons", "menu_book", 40, LESSONS, 10),
    Badge("week-strong", "Seven days strong", "Keep a seven-day streak", "bolt", 50, STREAK, 7),
    Badge("rising-star", "Rising star", "Earn 500 experience", "star", 50, XP, 500),
    Badge("graduate", "Graduate", "Earn a certificate", "workspace_premium", 100, CERTIFICATES, 1),
    Badge("polyglot", "Polyglot", "Study two languages", "translate", 60, LANGUAGES, 2),
    Badge("patron", "Patron", "Support a creator with a tip", "volunteer_activism", 20, TIPS, 1),
]


def earned(counts, held):
    return [b for b in ALL if b.id not in held and counts.value(b.metric) >= b.goal]
