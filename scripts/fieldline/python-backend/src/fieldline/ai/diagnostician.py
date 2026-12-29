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
"""``Diagnostician``: what is wrong in a job photo, and the draft service
report. The model answers when one is configured; otherwise, or when it
fails or declines, rules over the technician's note and the equipment do."""
import json
import sys

from fieldline import db
from fieldline.ai import claude_client, manuals
from fieldline.ai import words as w

DEMO = "demo"
SYSTEM = ("You are a senior field-service engineer helping a "
          "technician on site. You look at one photo of commercial building equipment "
          "(HVAC, boilers, fire protection, elevators, electrical, solar, controls, "
          "plumbing) and say what is visibly wrong. Be specific to what the photo shows; "
          "if it does not show a fault, say so and give LOW severity. Use the job "
          "context and the manual excerpts, and cite a manual by title in "
          "recommendedAction when you rely on it. Parts are what a technician would "
          "order, with part numbers only when a manual excerpt gives them. confidence "
          "is 0-100 and honest: a blurry or ambiguous photo is under 50. safetyNote "
          "names any hazard to the technician or occupants (gas, refrigerant, arc "
          "flash, fall, life-safety impairment) or is empty. Never tell anyone to "
          "bypass a safety device.")


def _parse(response):
    try:
        out = json.loads(claude_client.text(response))
    except ValueError as bad:
        raise IOError("The model's answer is not JSON: %s" % bad)
    if not isinstance(out, dict):
        raise IOError("The model's answer is not a JSON object")
    return out


def diagnose(s, job, data, mime, note):
    claude = claude_client.client()
    if claude.is_live():
        try:
            return _ask(s, claude, job, data, mime, note)
        except IOError as failed:
            print("Diagnosis fell back to the rules: %s" % failed, file=sys.stderr)
            return rule(job, note, "demo (model unavailable)")
    return rule(job, note, DEMO)


def _ask(s, claude, job, data, mime, note):
    text = job.describe()
    if note is not None and len(note.strip()) > 0:
        text += "The technician says about this photo: " + note.strip() + "\n"
    text += excerpts(s, job.asset_type + " " + job.description + " " + ("" if note is None else note), job.asset_type)
    content = [{"type": "image", "source": {"type": "base64",
                                            "media_type": "image/png" if mime == "image/png" else "image/jpeg",
                                            "data": data}},
               {"type": "text", "text": text}]
    asked = request(SYSTEM, content, diagnosis_schema(), "high")
    response = db.while_away(s, lambda: claude.message(asked))
    if claude_client.stop_reason(response) == "refusal":
        return rule(job, note, "demo (model declined)")
    out = _parse(response)
    # DiagnosisDto
    return {"issue": _str(out, "issue"), "severity": _str(out, "severity"), "likelyCause": _str(out, "likelyCause"),
            "recommendedAction": _str(out, "recommendedAction"), "parts": _list(out, "parts"),
            "confidence": max(0, min(100, _num(out, "confidence"))), "safetyNote": _str(out, "safetyNote"),
            "source": claude.model_name()}


def diagnosis_schema():
    return _object({"issue": {"type": "string", "description": "What is wrong, in one line"},
                    "severity": {"type": "string", "enum": ["LOW", "MEDIUM", "HIGH", "CRITICAL"]},
                    "likelyCause": {"type": "string"}, "recommendedAction": {"type": "string"},
                    "parts": {"type": "array", "items": {"type": "string"}}, "confidence": {"type": "integer"},
                    "safetyNote": {"type": "string"}})


def report(s, job):
    claude = claude_client.client()
    if claude.is_live():
        try:
            return _draft(s, claude, job)
        except IOError as failed:
            print("Report fell back to the template: %s" % failed, file=sys.stderr)
    return template(job)


def _draft(s, claude, job):
    system = ("You write the service report a customer signs at the end of a visit. "
              "Plain, factual, past tense, no marketing. Use only what the record says; "
              "never invent a reading or a repair. findings are one line each, failures "
              "first. followUps are actions the customer or the next visit must take, "
              "empty when there are none.")
    content = [{"type": "text", "text": job.describe()}]
    schema = _object({"summary": {"type": "string"}, "findings": {"type": "array", "items": {"type": "string"}},
                      "followUps": {"type": "array", "items": {"type": "string"}}})
    asked = request(system, content, schema, "medium")
    response = db.while_away(s, lambda: claude.message(asked))
    if claude_client.stop_reason(response) == "refusal":
        return template(job)
    out = _parse(response)
    return _report(job.job_id, _str(out, "summary"), _list(out, "findings"), _list(out, "followUps"),
                   claude.model_name())


def _report(job_id, summary, findings, follow_ups, source):
    # ReportDto
    return {"jobId": job_id, "summary": summary, "findings": findings, "followUps": follow_ups, "source": source}


def template(job):
    findings = []
    follow = []
    passed = 0
    answered = 0
    for c in job.checklist:
        if not c["result"]:
            continue
        answered += 1
        if c["result"] == "PASS":
            passed += 1
        elif c["result"] == "FAIL":
            findings.insert(0, "Failed: " + c["label"] + ("" if not c["note"] else " - " + c["note"]))
            follow.append("Correct: " + c["label"])
    for d in job.diagnoses:
        findings.append("Observed: " + d["issue"] + " (" + d["severity"] + ")")
        if d["severity"] != "LOW":
            follow.append(d["recommendedAction"])
    if not findings:
        findings.append("All checked items passed")
    summary = sentence_case(job.kind) + " of the " + job.asset_type \
        + (" (" + job.asset_model + ")" if len(job.asset_model) > 0 else "") + " at " + job.site + " by " \
        + job.technician + ". %d of %d checks passed." % (passed, answered) \
        + (" " + job.notes if len(job.notes) > 0 else "")
    return _report(job.job_id, summary, findings, follow, DEMO)


def rule(job, note, source):
    n = w.fold(note)
    asset = job.asset_type
    fails = job.failures()
    failing = "" if not fails else " The failed check \"" + fails[0]["label"] + "\" agrees."
    if w.any_of(n, "leak", "leaking", "drip", "water", "puddle"):
        return _d("Active leak at the visible joint", "HIGH", "Failed gasket or loosened "
                  "fitting; corrosion staining suggests it has been weeping for weeks." + failing,
                  "Isolate, depressurize and replace the gasket; check torque on adjacent "
                  "fittings before restoring.", ["Gasket kit for " + _model(job), "Thread sealant"], 71,
                  "Treat as slip hazard; isolate electrical below the leak.", source)
    if w.any_of(n, "burn", "burnt", "scorch", "smoke", "melted", "hot"):
        return _d("Heat damage on a conductor termination", "CRITICAL", "Loose lug or "
                  "undersized conductor running hot." + failing, "De-energize under lockout, "
                  "replace the damaged lug and conductor end, torque to spec, re-scan under load.",
                  ["Mechanical lug, matching rating", "Conductor end and heat shrink"], 78,
                  "Arc-flash risk: work de-energized only, in rated PPE.", source)
    if w.any_of(n, "rust", "corrosion", "corroded"):
        return _d("Surface corrosion", "MEDIUM", "Moisture exposure; coating has failed."
                  + failing, "Wire-brush, treat and recoat; check for wall loss with a gauge "
                  "before deciding to replace.", ["Rust converter", "Enamel coating"], 66, "", source)
    if "HVAC" in asset:
        return _d("Condenser coil fouled with debris", "MEDIUM", "Cottonwood and dust "
                  "loading reduces airflow, raising head pressure." + failing, "Power off, "
                  "clean coil from inside out with low-pressure water; verify head pressure "
                  "and supply-air split after restart.", ["Coil cleaner (non-acid)", "Replacement filters MERV 13"],
                  64, "Lock out the disconnect before opening the unit; fan can start remotely.", source)
    if "boiler" in asset:
        return _d("Yellow, lifting burner flame", "HIGH", "Incomplete combustion: "
                  "dirty burner ports or a blocked air intake." + failing, "Shut down, clean "
                  "burner and intake, re-run combustion analysis; CO must be under 100 ppm "
                  "air-free before return to service.", ["Burner gasket", "Flame sensor"], 69,
                  "Possible carbon monoxide: ventilate and monitor CO while working.", source)
    if "Fire" in asset or "Sprinkler" in asset:
        return _d("Trouble condition on the panel", "HIGH", "A supervisory or battery "
                  "trouble; batteries over four years old commonly fail load test." + failing,
                  "Load-test and replace batteries, clear the trouble, confirm the monitoring "
                  "station received restore.", ["12V 7Ah SLA batteries (pair)"], 62,
                  "Life-safety impairment: notify the monitoring company and building manager "
                  "before any work; start a fire watch if the system is out of service.", source)
    if "elevator" in asset:
        return _d("Oil residue under the machine", "MEDIUM", "Seal weeping on the "
                  "gearbox or hydraulic line." + failing, "Clean, mark and re-inspect at the "
                  "next visit; replace the seal if the residue returns.", ["Gearbox seal"],
                  58, "Keep the car out of service while working in the machine room.", source)
    if "Solar" in asset:
        return _d("Inverter fault, strings offline", "MEDIUM", "Ground fault or an "
                  "isolation error after rain." + failing, "Read the fault code, test string "
                  "insulation resistance, reset once the fault clears.", ["MC4 connector pair"],
                  60, "DC strings stay live in daylight; treat every conductor as energized.", source)
    return _d("No visible fault in this photo", "LOW", "The equipment looks in normal "
              "condition." + failing, "Continue the checklist; photograph anything that fails.", [], 55, "", source)


def sentence_case(word):
    folded = w.fold(word)
    return "" if len(folded) == 0 else word[0] + folded[1:]


def _model(job):
    return job.asset_model if len(job.asset_model) > 0 else job.asset_type


def _d(issue, severity, cause, action, parts, confidence, safety, source):
    # DiagnosisDto
    return {"issue": issue, "severity": severity, "likelyCause": cause, "recommendedAction": action,
            "parts": parts, "confidence": confidence, "safetyNote": safety, "source": source}


def excerpts(s, query, asset_type):
    hits = manuals.search(s, query, asset_type, 3)
    if not hits:
        return ""
    out = "Manual excerpts:\n"
    for h in hits:
        out += "[" + h.chunk.title + "] " + h.chunk.body + "\n"
    return out


def request(system, content, schema, effort):
    return {"max_tokens": 16000, "system": system, "thinking": {"type": "adaptive"},
            "output_config": {"effort": effort, "format": {"type": "json_schema", "schema": schema}},
            "messages": [{"role": "user", "content": content}]}


def _object(props):
    return {"type": "object", "properties": props, "required": list(props.keys()), "additionalProperties": False}


def _str(m, key):
    v = m.get(key)
    if v is None:
        return ""
    if isinstance(v, bool):
        return "true" if v else "false"
    return v if isinstance(v, str) else json.dumps(v)


def _num(m, key):
    v = m.get(key)
    return int(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else 0


def _list(m, key):
    v = m.get(key)
    if not isinstance(v, list):
        return []
    return [o if isinstance(o, str) else json.dumps(o) for o in v if o is not None]
