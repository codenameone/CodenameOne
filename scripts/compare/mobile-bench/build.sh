#!/usr/bin/env bash
# Builds the four release APKs into build/apks/ (arm64 only where the toolchain lets one choose).
# Needs: JDK 17 (JBR17 in tools/env.sh), Android SDK (ANDROID_HOME), flutter, node/npm, mvn, gradle.
# Codename One comes from the cn1app-archetype at this checkout's version and the LOCAL Android
# build (android-source target + gradlew assembleRelease), as scripts/flutter-bench/app/build_apps.sh does.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
B=$HERE/build; mkdir -p "$B/apks"; cd "$B"
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Library/Android/sdk}
export JAVA_HOME=${JAVA17_HOME:-$HOME/Library/Java/JavaVirtualMachines/jbr-17.0.7/Contents/Home}
REPO=$ROOT/maven/.m2-repo   # never ~/.m2
# --- Flutter: ListView.builder, release default (R8 on), arm64 only
[ -d flutter_app ] || flutter create --org com.bench --project-name flbench -t app --platforms android flutter_app
cp "$HERE/flutter/main.dart" flutter_app/lib/main.dart; mkdir -p flutter_app/assets; cp "$HERE/shared/records.json" flutter_app/assets/
grep -q records.json flutter_app/pubspec.yaml || python3 - <<'PY'
p='flutter_app/pubspec.yaml'; s=open(p).read(); open(p,'w').write(s.replace("\nflutter:\n","\nflutter:\n  assets:\n    - assets/records.json\n",1))
PY
rm -rf flutter_app/test
(cd flutter_app && flutter build apk --release --target-platform android-arm64) && cp flutter_app/build/app/outputs/flutter-apk/app-release.apk apks/flutter.apk
# --- React Native: new architecture + Hermes (template defaults, minify at the template's default = off), arm64 only
[ -d RNBench ] || npx --yes @react-native-community/cli@latest init RNBench --skip-git-init --package-name com.bench.rn
cp "$HERE/rn/App.tsx" RNBench/App.tsx; cp "$HERE/shared/records.json" RNBench/; rm -rf RNBench/__tests__
(cd RNBench/android && ./gradlew assembleRelease -PreactNativeArchitectures=arm64-v8a) && cp RNBench/android/app/build/outputs/apk/release/app-release.apk apks/rn.apk
# --- Jetpack Compose: LazyColumn, R8 + resource shrinking on, debug-signed release
rm -rf compose; cp -r "$HERE/compose" compose; cp -r RNBench/android/gradle RNBench/android/gradlew compose/   # a Gradle >= 8.9 wrapper
echo "android.useAndroidX=true" > compose/gradle.properties
(cd compose && ./gradlew assembleRelease) && cp compose/app/build/outputs/apk/release/app-release.apk apks/compose.apk
# --- Codename One: archetype project, local Android build, release APK (R8 is on in the generated Gradle project)
rm -rf cn1work; mkdir cn1work; (cd cn1work && mvn -B -q -Dmaven.repo.local="$REPO" archetype:generate \
  -DarchetypeArtifactId=cn1app-archetype -DarchetypeGroupId=com.codenameone -DarchetypeVersion=8.0-SNAPSHOT \
  -DartifactId=cn1 -DgroupId=com.example.bench -Dversion=1.0-SNAPSHOT -DmainName=Bench -DjavaVersion=17 -DinteractiveMode=false)
C=cn1work/cn1; cp "$HERE/cn1/Bench.java" $C/common/src/main/java/com/example/bench/Bench.java
mkdir -p $C/common/src/main/resources; cp "$HERE/shared/records.json" $C/common/src/main/resources/
(cd $C && MAVEN_OPTS=-Xmx4g mvn -B -q -Dmaven.repo.local="$REPO" package -DskipTests -DskipComplianceCheck=true \
  -Dcodename1.platform=android -Dcodename1.buildTarget=android-source)
G=$C/common/target/cn1-common-1.0-SNAPSHOT-android-source; (cd $G && ./gradlew assembleRelease)
cp $G/app/build/outputs/apk/release/app-release.apk apks/cn1.apk
ls -l apks
