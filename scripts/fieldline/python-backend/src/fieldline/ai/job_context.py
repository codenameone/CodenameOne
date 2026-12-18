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
"""``JobContext``: what the assistant and the diagnostician know about one
job -- the job, its site and equipment, the checklist, earlier findings."""


class JobContext:
    def __init__(self):
        self.job_id = ""
        self.title = ""
        self.kind = ""
        self.site = ""
        self.customer = ""
        self.asset_type = ""
        self.asset_model = ""
        self.description = ""
        self.notes = ""
        self.technician = ""
        self.checklist = []
        self.diagnoses = []
        self.photo_notes = []

    def describe(self):
        out = ["Job ", self.job_id, ": ", self.title, " (", self.kind, ")\n",
               "Site: ", self.site, ", customer ", self.customer, "\n", "Equipment: ", self.asset_type]
        if len(self.asset_model) > 0:
            out.append(", model " + self.asset_model)
        out.append("\n")
        if len(self.description) > 0:
            out.append("Reported: " + self.description + "\n")
        if self.checklist:
            out.append("Checklist so far:\n")
            for c in self.checklist:
                r = c["result"] if c["result"] else "not yet checked"
                out.append("- " + c["label"] + ": " + r)
                if c["note"]:
                    out.append(" (" + c["note"] + ")")
                out.append("\n")
        for d in self.diagnoses:
            out.append("Earlier photo finding: " + d["issue"] + ", " + d["severity"] + "\n")
        if len(self.notes) > 0:
            out.append("Technician's notes: " + self.notes + "\n")
        return "".join(out)

    def failures(self):
        return [c for c in self.checklist if c["result"] == "FAIL"]
