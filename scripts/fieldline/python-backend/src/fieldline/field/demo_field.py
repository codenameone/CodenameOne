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
"""``DemoField``: the demo crew, sites and two weeks of calls, from fixed
seeds, then the first plan; and the manual passages the assistant cites."""
from datetime import timedelta

from sqlalchemy import func, select

from fieldline import clock
from fieldline.ai import manuals
from fieldline.domain import Job, ManualChunk, ScheduleRun, Site, Technician
from fieldline.field import catalog, crew, jobs, planner, timekeeping
from fieldline.field.horizon import local
from fieldline.field.java_random import JavaRandom

CREW = [
        ["Dana Okafor", "HVAC,ELECTRICAL,CONTROLS", 45.5122, -122.6587, "Hosford-Abernethy", 7, 16],
        ["Sam Whitaker", "FIRE,ELECTRICAL", 45.5590, -122.6450, "Concordia", 8, 17],
        ["Priya Raman", "ELEVATOR,ELECTRICAL", 45.4810, -122.6260, "Woodstock", 8, 17],
        ["Luis Ortega", "PLUMBING,GAS", 45.5400, -122.7010, "Northwest", 7, 15],
        ["Jordan Kim", "HVAC,GAS", 45.4870, -122.8040, "Beaverton", 8, 17],
        ["Aisha Bello", "SOLAR,ELECTRICAL", 45.5230, -122.5560, "Montavilla", 9, 18],
        ["Tom Lindqvist", "FIRE,PLUMBING", 45.4210, -122.6650, "Milwaukie", 7, 16],
        ["Mei Chen", "CONTROLS,HVAC", 45.5450, -122.8900, "Hillsboro", 8, 17],
        ["Rafael Duarte", "ELECTRICAL,SOLAR", 45.6000, -122.6800, "St. Johns", 8, 17],
        ["Nora Fitzgerald", "ELEVATOR,CONTROLS", 45.5050, -122.4300, "Gresham", 8, 17],
        ["Kwame Mensah", "GAS,HVAC,PLUMBING", 45.4450, -122.7800, "Tigard", 7, 16],
        ["Elena Petrova", "FIRE,ELEVATOR", 45.6310, -122.6710, "Vancouver", 8, 17],
]

SITES = [
        ["Pearl Tower", "Riverside Properties", "1120 NW Couch St", 45.5240, -122.6830, 0, "Carrier 48HC", "+15035550101"],
        ["Lloyd Center Annex", "Lloyd Holdings", "950 NE Multnomah St", 45.5310, -122.6550, 4, "Otis Gen2", "+15035550102"],
        ["Eastbank Clinic", "Cascade Health", "2400 SE Hawthorne Blvd", 45.5120, -122.6420, 2, "Notifier NFS2-3030", "+15035550103"],
        ["Willamette Labs", "Willamette Labs", "3100 SW Macadam Ave", 45.4980, -122.6720, 5, "Square D QED-2", "+15035550104"],
        ["Alberta Commons", "Alberta Co-op", "1500 NE Alberta St", 45.5590, -122.6490, 1, "Lochinvar Knight XL", "+15035550105"],
        ["Sellwood School", "Portland Schools", "8300 SE 15th Ave", 45.4650, -122.6500, 3, "Viking VK102", "+15035550106"],
        ["Beaverton Data Hall", "Northwest Compute", "14500 SW Jenkins Rd", 45.4920, -122.8200, 5, "Eaton Magnum DS", "+15035550107"],
        ["Hillsboro Fab 3", "Tualatin Semis", "2200 NE Brookwood Pkwy", 45.5400, -122.9100, 7, "Siemens Desigo", "+15035550108"],
        ["Gresham Station", "Gresham Retail", "700 NW Civic Dr", 45.5050, -122.4380, 0, "Trane Voyager", "+15035550109"],
        ["St. Johns Library", "Multnomah Libraries", "7510 N Charleston Ave", 45.5900, -122.7520, 8, "Watts 909", "+15035550110"],
        ["Tigard Medical", "Cascade Health", "9600 SW Hall Blvd", 45.4310, -122.7720, 2, "Simplex 4100ES", "+15035550111"],
        ["Clackamas Plaza", "Sunnyside Retail", "12000 SE 82nd Ave", 45.4330, -122.5750, 6, "SMA Sunny Tripower", "+15035550112"],
        ["Vancouver Waterfront", "Columbia Partners", "650 W Columbia Way", 45.6200, -122.6720, 4, "KONE MonoSpace", "+13605550113"],
        ["Kenton Brewery", "Kenton Brewing", "8100 N Denver Ave", 45.5810, -122.6860, 1, "Cleaver-Brooks CBEX", "+15035550114"],
        ["Montavilla Offices", "Glisan Group", "7800 SE Stark St", 45.5190, -122.5850, 7, "Johnson Metasys", "+15035550115"],
        ["Milwaukie Depot", "Metro Transit", "2400 SE Main St", 45.4440, -122.6380, 3, "Tyco TY-FRB", "+15035550116"],
        ["Lake Oswego Center", "Oswego Realty", "300 B Ave", 45.4200, -122.6700, 0, "Lennox Energence", "+15035550117"],
        ["Swan Island Works", "Swan Logistics", "5500 N Channel Ave", 45.5650, -122.7110, 5, "ABB SafeGear", "+15035550118"],
        ["Hollywood Theater", "Hollywood Arts", "4122 NE Sandy Blvd", 45.5350, -122.6200, 2, "Edwards EST4", "+15035550119"],
        ["Orenco Apartments", "Orenco Living", "1300 NE Orenco Station", 45.5320, -122.9040, 6, "Enphase IQ8", "+15035550120"],
        ["Foster Market", "Foster Foods", "6000 SE Foster Rd", 45.4890, -122.5960, 8, "Febco 860", "+15035550121"],
        ["South Waterfront Tower", "Riverside Properties", "3550 SW Bond Ave", 45.4970, -122.6700, 4, "Schindler 5500", "+15035550122"],
        ["Airport Way Hangar", "PDX Aviation", "7000 NE Airport Way", 45.5880, -122.5930, 1, "Weil-McLain 88", "+15035550123"],
        ["Tualatin Commons", "Tualatin City", "18880 SW Martinazzi Ave", 45.3830, -122.7630, 7, "Honeywell WEBs", "+15035550124"],
]

CALLS = [
        [["No cooling on 4th floor", "Tenants report warm air from the vents since this morning.", "REPAIR", "120"],
            ["Quarterly HVAC service", "Filters, belts and coil cleaning.", "MAINTENANCE", "90"]],
        [["Boiler lockout", "Boiler locked out overnight; building is cold.", "REPAIR", "150"],
            ["Annual boiler inspection", "Combustion analysis and safety controls.", "INSPECTION", "120"]],
        [["Panel in trouble", "Panel beeping with a ground fault trouble.", "REPAIR", "90"],
            ["Annual fire alarm test", "Full device test with monitoring company.", "INSPECTION", "180"]],
        [["Sprinkler leak at riser", "Water pooling under the riser room valve.", "REPAIR", "120"],
            ["Quarterly sprinkler inspection", "Valves, gauges and inspector's test.", "INSPECTION", "90"]],
        [["Elevator stuck between floors", "Car stopped between 2 and 3, no passengers.", "REPAIR", "120"],
            ["Monthly elevator maintenance", "Doors, leveling and machine room.", "MAINTENANCE", "90"]],
        [["Breaker tripping", "Main feeder breaker tripped twice this week.", "REPAIR", "120"],
            ["Thermal scan of switchgear", "Annual infrared survey.", "INSPECTION", "90"]],
        [["Inverter fault E-31", "Inverter offline since the weekend, shows a fault code.", "REPAIR", "90"],
            ["Solar array checkup", "Strings, inverter and production review.", "MAINTENANCE", "60"]],
        [["Controls offline", "Building automation lost contact with three controllers.", "REPAIR", "90"],
            ["Controls schedule tune-up", "Align schedules with the new occupancy.", "MAINTENANCE", "60"]],
        [["Backflow annual test", "Utility-required annual test.", "INSPECTION", "60"],
            ["Backflow relief valve dripping", "Relief port discharging continuously.", "REPAIR", "60"]],
]

MANUAL = [
        [0, "Rooftop unit: no cooling", "Check thermostat call for cooling (Y1 to C, 24 VAC). If the compressor contactor is pulled in but the compressor is silent, check the run capacitor (replace if more than 6% below rating) and the compressor overload. A frozen evaporator coil means low airflow or low charge: replace filters, confirm blower RPM, then check superheat. Fault code 3 flashes on the control board: high-pressure lockout, usually a dirty condenser coil or failed condenser fan motor."],
        [0, "Rooftop unit: resetting a tripped unit", "Before resetting a tripped rooftop unit, read the fault code on the control board: resetting clears it. To reset, set the thermostat to off, open the unit disconnect for five minutes, close it and call for cooling again. A high-pressure lockout that trips again within an hour is not a reset problem: clean the condenser coil and check the condenser fan motor. Never jumper a pressure switch to keep a unit running."],
        [0, "Rooftop unit: belt and blower service", "Belt deflection should be 1/64 in. per inch of span. Glazed or cracked belts are replaced in matched sets. Align sheaves with a straightedge; misalignment shows as wear on one belt edge. Lubricate blower bearings only where fittings are present."],
        [0, "Rooftop unit: refrigerant pressures", "R-410A at 95 F outdoor: suction 125-135 psig, discharge 340-380 psig. Superheat target on a fixed orifice comes from the chart on the access panel; on a TXV system subcooling should be 8-12 F. Oil spots on fittings indicate a leak; confirm with an electronic detector before adding charge."],
        [1, "Boiler lockout and ignition faults", "Lockout after three trials for ignition: inspect the flame sensor (clean with fine emery cloth, minimum 0.8 microamp signal), check the igniter for cracks, and confirm gas pressure at the valve (inlet 7 in. WC natural gas). Error E-07 is flame loss during run, often from a dirty sensor or flue recirculation. Never bypass the low-water cutoff."],
        [1, "Boiler combustion analysis", "Target CO2 8.5-9.5% on natural gas and CO under 100 ppm air-free. Rising CO with falling CO2 points to a dirty burner or blocked air intake. Record stack temperature; a rise of more than 50 F from the last service suggests scaling on the heat exchanger."],
        [2, "Fire alarm panel: ground fault trouble", "A ground fault trouble means a field wire is touching earth. Disconnect circuits one at a time at the panel until the trouble clears, then meter the circuit to ground (should read open). Common causes are water in an outdoor device box or a pinched cable at a junction box. Notify the monitoring company before disabling any circuit."],
        [2, "Fire alarm panel: battery load test", "Standby batteries are replaced every 4 years or when terminal voltage drops below 85% under load. Test with the AC disconnected for at least 5 minutes. A panel showing 'BATTERY LOW' with good batteries usually has a failed charger fuse."],
        [3, "Sprinkler riser leaks and valves", "Drips at the main drain usually mean the drain valve is not fully seated; cycle it fully open and closed. Leaks at a grooved coupling require draining the system and replacing the gasket. Every control valve must be open and supervised; a valve found closed is an impairment and the fire department and owner must be told."],
        [4, "Elevator: car stopped between floors", "Confirm no passengers are trapped first. A car stopped between floors with the door zone lost usually means a door lock circuit opened during travel; inspect hoistway door interlocks for misalignment. Fault 0405 on Otis Gen2 is a brake monitoring fault. Never move the car on inspection with a hoistway door open."],
        [4, "Elevator: leveling and door protection", "Leveling accuracy must be within 1/4 in. under load. Re-leveling continuously suggests worn rope or a failing encoder. The door reopening device must reverse the doors without contact; test the full height of the light curtain."],
        [5, "Switchgear: nuisance tripping and thermal scans", "A breaker tripping repeatedly under normal load: check for a loose or overheated lug (a 10 C rise over a matching phase is a deficiency, 40 C is critical), measure phase currents, and look for harmonic heating on the neutral. Thermal scans must be done under at least 40% load. Arc-flash PPE per the label is required to open energized gear."],
        [6, "Solar inverter fault codes", "E-31 is a ground fault / insulation resistance fault: measure insulation resistance of each DC string to ground (minimum 1 megohm). Wet connectors are the usual cause in spring. E-12 is grid overvoltage, often a utility issue; record the voltage. Strings that differ by more than 5% in voltage point to a failed module or bypass diode."],
        [7, "Building controls: controllers offline", "Controllers dropping off the BACnet MS/TP trunk: check end-of-line termination at both ends only, verify shield grounded at one point, and look for duplicate MAC addresses after a replacement. Baud rate must match on every device. Offline controllers keep their last schedule, so a space may be heated or cooled after hours."],
        [8, "Backflow preventer testing", "Reduced pressure assembly: check valve 1 must hold at least 5.0 psid, relief valve must open at no less than 2.0 psid, check valve 2 must hold 1.0 psid. A continuously discharging relief valve means check valve 1 is fouled; flush or rebuild with the manufacturer's kit. Tests are reported to the water utility within 10 days."],
]


DEMAND = [40, 46, 54, 44, 28]


def seed(s, sign_ins):
    """The crew, the sites and the week, then the first plan. ``sign_ins``
    are the accounts the first crew members are, in ``CREW`` order."""
    # An earlier start may have been stopped after any of these steps.
    if s.scalar(select(func.count()).select_from(Site)) == 0:
        build(s, sign_ins)
        s.commit()
    plans = s.scalar(select(func.count()).select_from(ScheduleRun))
    if plans > 1:
        return
    if plans == 0:
        planner.optimize(s, "system")
    # Two jobs late in the week are held at intake, so the intake board has
    # something in each column: one waits for a part, one for access.
    _hold(s, "t110", catalog.AWAITING_PARTS)
    _hold(s, "t112", catalog.BLOCKED)


def _hold(s, tech_id, status):
    if s.scalar(select(func.count()).select_from(Job).where(Job.previous_tech_id == tech_id)) > 0:
        # Held at an earlier start, and perhaps released since.
        return
    h = planner.horizon()
    last = None
    for job in planner.jobs_in_span(s, h.origin(), h.end()):
        if job.tech_id == tech_id and job.status == catalog.SCHEDULED \
                and (last is None or job.planned_start > last.planned_start):
            last = job
    if last is not None:
        jobs.intake(s, last.id, status)


def build(s, sign_ins):
    random = JavaRandom(20261114)
    tech_ids = []
    pay = timekeeping.seed_rates(s)
    for i, row in enumerate(CREW):
        tid = "t%d" % (101 + i)
        tech_ids.append(tid)
        home = catalog.territory_of(row[2], row[3])
        t = Technician(id=tid, username=sign_ins[i] if i < len(sign_ins) else "", name=row[0],
                       initials=crew.initials(row[0]), color=crew.PALETTE[i % len(crew.PALETTE)], skills=row[1],
                       home_lat=row[2], home_lng=row[3], home_label=row[4], lat=row[2], lng=row[3], seen_at=0,
                       max_drive_minutes=150 if i % 3 == 0 else 200, regular_minutes_per_week=40 * 60,
                       max_minutes_per_week=45 * 60 if i % 4 == 0 else 50 * 60, active=1,
                       certifications=certificates(row[1], i),
                       # Home quarter plus the core: a soft preference the
                       # planner breaks only when nobody local can take it.
                       territories=home if home == "CENTRAL" else "CENTRAL," + home,
                       max_jobs_per_day=6 if i % 4 == 1 else 8,
                       max_minutes_per_day=9 * 60 if i % 3 == 0 else 10 * 60,
                       rate_id=pay[0 if i % 5 == 3 else 2 if i % 4 == 0 else 1])
        s.add(t)
        s.flush()
        first = row[5]
        last = row[6]
        timekeeping.seed_history(s, t, first, last, i)
        for day in range(1, 6):
            crew.add_window(s, tid, day, first * 60, last * 60)
        if i == 4:
            crew.add_window(s, tid, 6, 9 * 60, 13 * 60)
    made = []
    for i, row in enumerate(SITES):
        site = Site(id="s%d" % (201 + i), name=row[0], customer=row[1], address=row[2] + ", Portland", lat=row[3],
                    lng=row[4], asset_type=catalog.ASSETS[row[5]][0], asset_model=row[6], contact_phone=row[7])
        s.add(site)
        made.append(site)
    s.flush()
    # Two weeks, so the staffing forecast has a second week to show; the
    # board plans the first. Working days only.
    h = planner.horizon(2 * planner.HORIZON_DAYS)
    workdays = [d for d in range(h.days()) if h.weekday(d) <= 5]
    n = len(workdays)
    now = clock.wall()
    count = 0
    for w in range(n):
        day = workdays[w]
        # Demand is uneven on purpose: midweek runs past what the crew can
        # do and Friday leaves people idle, which is what staffing is for.
        calls = DEMAND[min(len(DEMAND), h.weekday(day)) - 1]
        if day >= planner.HORIZON_DAYS:
            calls = calls // 2
        for _ in range(calls):
            site = made[random.next_int(len(made))]
            asset = _asset_row(site.asset_type)
            call = CALLS[asset][random.next_int(2)]
            urgent = call[2] == "REPAIR" and random.next_int(3) == 0
            shape = 0 if urgent else random.next_int(4)
            start_minute = 12 * 60 if shape == 2 else 8 * 60
            end_minute = 12 * 60 if shape == 1 else 17 * 60
            end_day = workdays[min(n - 1, w + 2)] if shape == 3 else day
            frm = h.millis(h.at(day, start_minute))
            to = h.millis(h.at(end_day, end_minute))
            minutes = int(call[3])
            if to - max(frm, now) < minutes * 60000:
                # Today, and the window already closed: tomorrow's call.
                continue
            count += 1
            jobs.new_job(s, "j%d" % (1000 + count), call[0], call[2], 5 if urgent else 1 + random.next_int(3),
                         site, call[1], minutes, catalog.ASSETS[asset][1], frm, to)
    _link_and_exclude(s, tech_ids, count)
    off = workdays[1] if n > 1 else 0
    asked = workdays[3] if n > 3 else off
    crew.add_time_off(s, tech_ids[6], h.day_start(off), h.day_start(off + 1), "Medical appointment",
                      catalog.APPROVED)
    crew.add_time_off(s, tech_ids[3], h.day_start(asked), h.day_start(asked + 1), "Family event", catalog.PENDING)
    s.flush()


_CERTS = [["GAS", "GAS_SAFE"], ["ELECTRICAL", "HIGH_VOLTAGE"], ["ELEVATOR", "WORK_AT_HEIGHT"],
          ["SOLAR", "WORK_AT_HEIGHT"], ["FIRE", "FIRE_INSPECTOR"], ["HVAC", "REFRIGERANT"]]


def certificates(skills, index):
    """A trade's certificates, valid for a year; one technician's gas
    certificate lapses in three days."""
    today = local(clock.wall()).date()
    year = _plus_years(today, 1).isoformat()
    soon = (today + timedelta(days=3)).isoformat()
    out = ""
    for m in _CERTS:
        if ("," + m[0] + ",") in ("," + skills + ",") and (m[1] + "=") not in out:
            if len(out) > 0:
                out += ","
            out += m[1] + "=" + (soon if index == 3 and m[1] == "GAS_SAFE" else year)
    return out


def _plus_years(day, years):
    try:
        return day.replace(year=day.year + years)
    except ValueError:
        # LocalDate.plusYears: February 29 becomes February 28.
        return day.replace(year=day.year + years, day=28)


def _link_and_exclude(s, tech_ids, count):
    """A survey that has to come before an install, and a customer who
    asked not to have one technician on site again."""
    if count < 12:
        return
    survey = s.get(Job, "j1003")
    install = s.get(Job, "j1009")
    if survey is not None and install is not None:
        survey.title = "Site survey: " + survey.title
        install.after_job_id = survey.id
    picky = s.get(Job, "j1005")
    if picky is not None:
        picky.excluded_techs = tech_ids[0]
    s.flush()


def _asset_row(asset_type):
    for i, row in enumerate(catalog.ASSETS):
        if row[0] == asset_type:
            return i
    return 0


def manual_rows(s):
    """Adds the manual passages that are not there yet."""
    if s.scalar(select(func.count()).select_from(ManualChunk)) >= len(MANUAL):
        return
    for i, row in enumerate(MANUAL):
        manuals.add(s, "m%d" % (301 + i), catalog.ASSETS[row[0]][0], row[1], row[2])
