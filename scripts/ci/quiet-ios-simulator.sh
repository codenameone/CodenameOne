#!/usr/bin/env bash
set -euo pipefail

# Keeps the system services below from starting in a simulator that is shut down.
#
# Usage: scripts/ci/quiet-ios-simulator.sh <udid>
#
# The first boot of an iOS 27 device starts some 280 processes (widgets,
# wallpapers, Siri, Health, Mail, News, indexing) that use 480 seconds of CPU in
# its first 90 seconds. A runner has three cores. With the simulator still busy
# with that, the kernel took the whole CPU for half an hour at a time: an app
# install took 28 minutes instead of 40 seconds, or the suite stalled mid-test.
# With these off the same boot uses 160 seconds of CPU in 150 processes and is
# quiet 16 seconds after it is up.
#
# launchd_sim reads this file at boot. `launchctl disable` in a booted simulator
# writes it too, but by then the first boot has started them all, and
# `simctl boot --disabledJob` has no effect on the iOS 27.0 runtime.
#
# Measure an addition: with some services off (nanoregistryd, mediaanalysisd and
# a dozen others, tried together) `simctl bootstatus` never returned.
# Run the whole screenshot suite as well: with eligibilityd, familycircled and
# financed off, PKPaymentAuthorizationController's canMakePayments never returned.
udid="${1:?usage: quiet-ios-simulator.sh <udid>}"
file="/private/var/tmp/com.apple.CoreSimulator.SimDevice.$udid/disabled.plist"
mkdir -p "$(dirname "$file")"
python3 -I -c '
import os, plistlib, sys
path, jobs = sys.argv[1], sys.stdin.read().split()
off = {}
if os.path.exists(path):
    with open(path, "rb") as f:
        off = plistlib.load(f)
off.update((job, True) for job in jobs)
with open(path, "wb") as f:
    plistlib.dump(off, f)
print("[quiet-sim] %d services off in %s" % (len(jobs), path), file=sys.stderr)
' "$file" <<'JOBS'
com.apple.AegirPoster
com.apple.PosterBoard
com.apple.SafariBookmarksSyncAgent
com.apple.ScreenTimeAgent
com.apple.SeymourMetricsService
com.apple.activityawardsd
com.apple.activitysharingd
com.apple.amsengagementd
com.apple.assistantd
com.apple.biomed
com.apple.bookassetd
com.apple.chronod
com.apple.contextstored
com.apple.coreduetd
com.apple.donotdisturbd
com.apple.duetexpertd
com.apple.email.maild
com.apple.fitcored
com.apple.fitnesscoachingd
com.apple.followupd
com.apple.gamed
com.apple.generativeexperiencesd
com.apple.healthappd
com.apple.healthd
com.apple.homed
com.apple.icloudmailagent
com.apple.imagent
com.apple.intelligencecontextd
com.apple.intelligenceflowd
com.apple.intelligenceplatformd
com.apple.itunescloudd
com.apple.modelcatalogd
com.apple.nanoprefsyncd
com.apple.nanotimekitcompaniond
com.apple.navd
com.apple.newsd
com.apple.parsecd
com.apple.peopled
com.apple.photoanalysisd
com.apple.podcasts.podcastsd
com.apple.proactived
com.apple.rapportd
com.apple.remindd
com.apple.replayd
com.apple.routined
com.apple.searchd
com.apple.sharingd
com.apple.siriactionsd
com.apple.siriinferenced
com.apple.siriknowledged
com.apple.spotlightknowledged
com.apple.spotlightknowledged.updater
com.apple.suggestd
com.apple.symptomsd
com.apple.tipsd
com.apple.triald
com.apple.voicebankingd
com.apple.weatherd
com.apple.webbookmarksd
JOBS
