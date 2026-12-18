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

"""``Verticals``: the kinds of business Slate serves and the words each uses."""
SALON = "SALON"
TUTOR = "TUTOR"
TRAINER = "TRAINER"
CONSULTANT = "CONSULTANT"
CLINIC = "CLINIC"
ALL = [SALON, TUTOR, TRAINER, CONSULTANT, CLINIC]

# vertical, provider, providers, client, service, resource, accent
WORDS = [
    [SALON, "Stylist", "Stylists", "Client", "Treatment", "Chair", "#c2185b"],
    [TUTOR, "Tutor", "Tutors", "Student", "Lesson", "Room", "#3949ab"],
    [TRAINER, "Trainer", "Trainers", "Client", "Session", "Studio", "#00897b"],
    [CONSULTANT, "Consultant", "Consultants", "Client", "Meeting", "Meeting room", "#455a64"],
    [CLINIC, "Practitioner", "Practitioners", "Patient", "Appointment", "Treatment room", "#1e88e5"],
]


def words(vertical):
    for w in WORDS:
        if w[0] == vertical:
            return w
    return WORDS[3]


def known(vertical):
    return vertical in ALL
