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
"""``Catalog``: the skills, certifications, territories, job kinds and
statuses, the asset types the demo sites carry and their checklists."""
import math

SKILLS = ["ELECTRICAL", "HVAC", "PLUMBING", "FIRE", "ELEVATOR", "GAS", "SOLAR", "CONTROLS"]
CERTIFICATIONS = ["GAS_SAFE", "HIGH_VOLTAGE", "WORK_AT_HEIGHT", "CONFINED_SPACE", "REFRIGERANT", "FIRE_INSPECTOR"]
TERRITORIES = ["CENTRAL", "NORTH", "EAST", "SOUTH", "WEST"]
REPAIR = "REPAIR"
INSPECTION = "INSPECTION"
MAINTENANCE = "MAINTENANCE"
INSTALL = "INSTALL"
KINDS = [REPAIR, INSPECTION, MAINTENANCE, INSTALL]
UNASSIGNED = "UNASSIGNED"
SCHEDULED = "SCHEDULED"
EN_ROUTE = "EN_ROUTE"
ON_SITE = "ON_SITE"
COMPLETED = "COMPLETED"
CANCELLED = "CANCELLED"
AWAITING_PARTS = "AWAITING_PARTS"
BLOCKED = "BLOCKED"
PASS = "PASS"
FAIL = "FAIL"
NA = "NA"
PENDING = "PENDING"
APPROVED = "APPROVED"
DECLINED = "DECLINED"

ASSETS = [
    ["Rooftop HVAC unit", "HVAC",
     "Filters clean and seated|Condenser coil free of debris|Refrigerant pressures in range"
     "|Belt tension and wear|Condensate drain clear|Supply air temperature split 15-22 F"],
    ["Commercial boiler", "GAS",
     "Flue and venting intact|Burner flame stable and blue|Low-water cutoff trips"
     "|Relief valve tested|No combustion leaks (CO reading)|Pressure and temperature in range"],
    ["Fire alarm panel", "FIRE",
     "Panel shows normal, no troubles|Batteries load-tested|Pull stations activate"
     "|Smoke detectors respond to test gas|Notification devices audible and visible"
     "|Monitoring company received signal"],
    ["Sprinkler system", "FIRE",
     "Control valves open and supervised|Gauges within normal pressure|Inspector's test flow"
     "|No corrosion or leaks on visible pipe|Spare heads and wrench present"],
    ["Passenger elevator", "ELEVATOR",
     "Door reopening device works|Leveling within 1/4 in.|Emergency phone connects"
     "|Machine room clean, no oil leaks|Brake and governor inspected"],
    ["Electrical switchgear", "ELECTRICAL",
     "Thermal scan, no hot spots|Breakers exercised|Enclosure clean and dry"
     "|Torque on lugs checked|Arc-flash labels current"],
    ["Solar inverter", "SOLAR",
     "Inverter online, no fault codes|DC string voltages balanced|Ventilation clear"
     "|AC disconnect operates|Production matches irradiance"],
    ["Building controls", "CONTROLS",
     "Controller online|Schedules match occupancy|Sensors read within tolerance"
     "|Alarms routed to on-call|Firmware current"],
    ["Backflow preventer", "PLUMBING",
     "Test cocks operable|Check valve 1 holds|Check valve 2 holds|Relief valve opens"
     "|Test report filed with water utility"],
]

_GENERAL = ["Site safety briefing and PPE", "Before photos taken"]

DEPOT_LAT = 45.5231
DEPOT_LNG = -122.6765


def mask(names):
    out = 0
    for name in split(names):
        for i in range(len(SKILLS)):
            if SKILLS[i].lower() == name.lower():
                out |= 1 << i
    return out


def certification_for(asset_type):
    if asset_type is None:
        return ""
    if "boiler" in asset_type:
        return "GAS_SAFE"
    if "switchgear" in asset_type:
        return "HIGH_VOLTAGE"
    if "elevator" in asset_type or "Solar" in asset_type:
        return "WORK_AT_HEIGHT"
    if "Fire alarm" in asset_type:
        return "FIRE_INSPECTOR"
    if "HVAC" in asset_type:
        return "REFRIGERANT"
    return ""


def known(table, wanted):
    out = []
    for w in wanted:
        for t in table:
            if t == w and w not in out:
                out.append(w)
    return out


def label(code):
    out = []
    for i in range(len(code)):
        c = code[i]
        if c == "_":
            out.append(" ")
        elif i == 0:
            out.append(c)
        else:
            out.append(chr(ord(c) + 32) if "A" <= c <= "Z" else c)
    return "".join(out)


def cert_mask(names):
    return _mask_of(CERTIFICATIONS, names)


def territory_mask(names):
    return _mask_of(TERRITORIES, names)


def _mask_of(table, names):
    out = 0
    for name in split(names):
        at = name.find("=")
        code = name if at < 0 else name[:at]
        for i in range(len(table)):
            if table[i] == code:
                out |= 1 << i
    return out


def territory_of(lat, lng):
    dy = (lat - DEPOT_LAT) * 111.0
    # Java's Math.toRadians multiplies by this constant.
    dx = (lng - DEPOT_LNG) * 111.0 * math.cos(DEPOT_LAT * 0.017453292519943295)
    if dx * dx + dy * dy < 16.0:
        return "CENTRAL"
    if abs(dy) >= abs(dx):
        return "NORTH" if dy > 0 else "SOUTH"
    return "EAST" if dx > 0 else "WEST"


def certifications(csv):
    """[code, date] of every known certification in ``CODE=yyyy-mm-dd,...``."""
    out = []
    for item in split(csv):
        at = item.find("=")
        code = item if at < 0 else item[:at]
        date = "" if at < 0 else item[at + 1:]
        if code in CERTIFICATIONS:
            out.append([code, date])
    return out


def names(m):
    return [SKILLS[i] for i in range(len(SKILLS)) if m & (1 << i)]


def split(csv):
    if csv is None:
        return []
    return [item.strip() for item in csv.split(",") if item.strip()]


def join(skills):
    if skills is None:
        return ""
    return ",".join(names(mask(",".join(skills))))


def skill_for(asset_type):
    for asset in ASSETS:
        if asset[0] == asset_type:
            return asset[1]
    return "ELECTRICAL"


def checklist(kind, asset_type):
    out = list(_GENERAL)
    if kind == REPAIR or kind == INSTALL:
        out.append("Fault found and repaired" if kind == REPAIR else "Installed to manufacturer spec")
        out.append("System tested in operation")
        out.append("Customer walked through the work")
        return out
    for asset in ASSETS:
        if asset[0] == asset_type:
            out.extend(line for line in asset[2].split("|") if line)
    return out


def is_kind(kind):
    return kind in KINDS


def is_open(status):
    return status != COMPLETED and status != CANCELLED


def is_held(status):
    return status == AWAITING_PARTS or status == BLOCKED


def is_plannable(status):
    return is_open(status) and not is_held(status)


def is_under_way(status):
    return status == EN_ROUTE or status == ON_SITE
