#!/bin/bash
# update-version.sh
# Created by Steve Hannah.  March 24, 2021
#
# Synopsis:
# ---------
#
# Updates the version of this project and commits the version changes in Git.  If the version
# is a release version (i.e. not ending in '-SNAPSHOT', then it will also add a git tag).
#
# Typically you would run this before and after running the deploy-to-sonatype.sh script.  Before
# to set the release version, and after to change to a new SNAPSHOT version.
#
#
# Usage:
#  bash update-version.sh VERSION
#
# Arguments:
#  VERSION    The version number to update to.
#
# Examples:
#  bash update-version.sh 8.0.1
#     Updates to version 8.0.1
#
#  bash update-version.sh 8.0.2-SNAPSHOT
#     Updates to version 8.0.2-SNAPSHOT
#
# Typical Workflow is:
# bash update-version.sh 8.0.1 && bash deploy-to-sonatype.sh && bash update-version.sh 8.0.2-SNAPSHOT
set -e
if [ -z $1 ]; then
  echo "Usage bash update-version.sh VERSION"
  echo "  Where VERSION is the version number to update to."
  echo "  E.g. bash update-version.sh 7.0.15-SNAPSHOT"
  exit 1
fi
version=$1
oldVersion=$(bash print-version.sh)
if [ $version == $oldVersion ]; then
  echo "Version is same as old version. Not updating version"
  exit 0
fi
echo "Version: $version"
mvn versions:set -DnewVersion=$version
mvn versions:commit

# dart-runtime and flutter-runtime are listed only in the JDK-17 flutter-modules
# profile, so on the release job's JDK 8 they are not reactor projects. versions:set
# still rewrites them: it reads every profile's <modules>, active or not (verified:
# a JDK 8 run of the line above sets both POMs' parent and own version). Checked
# rather than assumed, because a runtime left on the old version would stage
# snapshot coordinates the release's R2 checks then cannot find.
for f in ./dart-runtime/pom.xml ./flutter-runtime/pom.xml; do
  if [ -f "$f" ] && grep -q "<version>$oldVersion</version>" "$f"; then
    echo "update-version.sh: $f still names $oldVersion after versions:set" >&2
    exit 1
  fi
done

# Archetype metadata and IT fixtures: mvn versions:set does not reach inside
# the archetype-resources templates or the IT archetype.properties files, so
# bump the embedded version references by hand. Mirrors what the historical
# cn1-maven-archetypes/update-version.sh did before the archetypes were
# inlined into this repo.
for a in cn1app-archetype cn1lib-archetype; do
  f=./$a/src/main/resources/META-INF/maven/archetype-metadata.xml
  [ -f "$f" ] && perl -pi -e "s/<defaultValue>$oldVersion<\/defaultValue>/<defaultValue>$version<\/defaultValue>/g" "$f"
  # cn1app-archetype ships basic + netbeans ITs; cn1lib-archetype only ships
  # basic. Skip missing fixtures rather than tripping perl with -i.
  for proj in basic netbeans; do
    f=./$a/src/test/resources/projects/$proj/archetype.properties
    if [ -f "$f" ]; then
      perl -pi -e "s/^cn1Version=$oldVersion\$/cn1Version=$version/g" "$f"
      perl -pi -e "s/^cn1PluginVersion=$oldVersion\$/cn1PluginVersion=$version/g" "$f"
    fi
  done
done

# Game Builder editor (scripts/gamebuilder) lives outside the maven/ reactor
# with its own coordinates, so the mvn versions:set above does not reach it.
# Rewrite its module version and the cn1.version/cn1.plugin.version it builds
# against (kept in lock-step with the reactor) so the published
# com.codenameone:codenameone-gamebuilder matches the plugin version that the
# cn1:gamebuilder goal resolves from Maven Central. Done with perl rather than
# versions:set because at release time the old SNAPSHOT plugin it references is
# not yet resolvable in a clean .m2, which would make versions:set fail.
for f in ../scripts/gamebuilder/pom.xml \
         ../scripts/gamebuilder/common/pom.xml \
         ../scripts/gamebuilder/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
gbParent=../scripts/gamebuilder/pom.xml
if [ -f "$gbParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$gbParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$gbParent"
fi

# Signing/Certificate Wizard editor (scripts/certificatewizard) is the same
# shape as the Game Builder above: an out-of-reactor Codename One desktop app
# with its own coordinates that the release workflow deploys to Central. If its
# module version is not bumped to the release version it stays 8.0-SNAPSHOT, so
# `mvn deploy` targets the Central *snapshots* repo and fails with 403 Forbidden
# (the release job has no snapshot-publish rights). Rewrite its module version
# plus the cn1.version/cn1.plugin.version it builds against, matching the
# gamebuilder handling.
for f in ../scripts/certificatewizard/pom.xml \
         ../scripts/certificatewizard/common/pom.xml \
         ../scripts/certificatewizard/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
cwParent=../scripts/certificatewizard/pom.xml
if [ -f "$cwParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$cwParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$cwParent"
fi

# Settings editor (scripts/settings) has the same out-of-reactor shape and is
# deployed by the release workflow after the main Maven reactor.
for f in ../scripts/settings/pom.xml \
         ../scripts/settings/common/pom.xml \
         ../scripts/settings/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
settingsParent=../scripts/settings/pom.xml
if [ -f "$settingsParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$settingsParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$settingsParent"
fi

# Codename One Instant (scripts/cn1-device-runtime) pins the framework it runs
# pushed programs on, and shows that version in the app: a desktop on another
# version is warned before its program starts. The app keeps its own version.
instantParent=../scripts/cn1-device-runtime/pom.xml
if [ -f "$instantParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$instantParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$instantParent"
fi

# GUI Builder editor is a standalone Maven-first desktop app distributed alongside
# the plugin, matching Settings and Game Builder.
for f in ../scripts/guibuilder/pom.xml \
         ../scripts/guibuilder/common/pom.xml \
         ../scripts/guibuilder/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
guiBuilderParent=../scripts/guibuilder/pom.xml
if [ -f "$guiBuilderParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$guiBuilderParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$guiBuilderParent"
fi

# Code Visualizer: cn1:visualize resolves it at the plugin's own version, and release.yml
# publishes it under the release tag, so its poms must carry the release version too.
for f in ../scripts/code-visualizer/pom.xml \
         ../scripts/code-visualizer/common/pom.xml \
         ../scripts/code-visualizer/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
codeVisualizerParent=../scripts/code-visualizer/pom.xml
if [ -f "$codeVisualizerParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$codeVisualizerParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$codeVisualizerParent"
fi

# DB Studio: cn1:dbstudio resolves it at the plugin's own version, and release.yml
# publishes it under the release tag. Left out here, it built as a SNAPSHOT on a release
# tag, central-publishing deferred it instead of staging it, and the R2 step
# found an empty staging tree.
for f in ../scripts/db-studio/pom.xml \
         ../scripts/db-studio/common/pom.xml \
         ../scripts/db-studio/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
dbStudioParent=../scripts/db-studio/pom.xml
if [ -f "$dbStudioParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$dbStudioParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$dbStudioParent"
fi

# App Advisor: the same, for cn1:advisor.
for f in ../scripts/app-advisor/pom.xml \
         ../scripts/app-advisor/common/pom.xml \
         ../scripts/app-advisor/javase/pom.xml; do
  [ -f "$f" ] && perl -pi -e "s{<version>\Q$oldVersion\E</version>}{<version>$version</version>}g" "$f"
done
appAdvisorParent=../scripts/app-advisor/pom.xml
if [ -f "$appAdvisorParent" ]; then
  perl -pi -e "s{<cn1\.version>\Q$oldVersion\E</cn1\.version>}{<cn1.version>$version</cn1.version>}g" "$appAdvisorParent"
  perl -pi -e "s{<cn1\.plugin\.version>\Q$oldVersion\E</cn1\.plugin\.version>}{<cn1.plugin.version>$version</cn1.plugin.version>}g" "$appAdvisorParent"
fi

echo "Committing version change in git"
git add -u .
# Note: the -u is to prevent adding files that aren't added to git yet.  Only changed
# files.  This is to help avoid accidents.
git add -u ../scripts/gamebuilder
git add -u ../scripts/certificatewizard
git add -u ../scripts/settings
git add -u ../scripts/guibuilder
git add -u ../scripts/code-visualizer
git add -u ../scripts/db-studio
git add -u ../scripts/app-advisor
git commit -m "Updated version to $version"
if [[ "$version" == *-SNAPSHOT ]]; then
  echo "This is a snapshot version so not adding a tag"
else
  echo "Adding git tag for 'v${version}'"
  git tag -a "v${version}" -m "Version ${version}"
fi
