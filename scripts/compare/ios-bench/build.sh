#!/usr/bin/env bash
# Builds the apps into build/: Release for the simulator (arm64, run by bench.py) and Release for the device,
# unsigned and stripped (sizes). Needs Xcode, xcodegen, flutter, node, cocoapods, JDK 17, and a Codename One
# 8.0-SNAPSHOT in the repo named by REPO (default: this checkout's maven/.m2-repo; never ~/.m2).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); B=$HERE/build; mkdir -p "$B"; cd "$B"
REPO=${REPO:-$HERE/../../../maven/.m2-repo}
export JAVA_HOME=${JAVA17_HOME:-$HOME/Library/Java/JavaVirtualMachines/jbr-17.0.7/Contents/Home}
SIGN="CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO"
SIM="$SIGN ARCHS=arm64 ONLY_ACTIVE_ARCH=YES"
# Stripped device builds, as `archive` ships them; the device slice has one architecture.
DEV="$SIGN DEPLOYMENT_POSTPROCESSING=YES STRIP_INSTALLED_PRODUCT=YES STRIP_STYLE=all"
# --- Codename One: archetype project, Xcode project generated locally (no build server), then xcodebuild
if [ ! -d cn1work ]; then
  mkdir cn1work; (cd cn1work && mvn -B -q -Dmaven.repo.local="$REPO" archetype:generate \
    -DarchetypeArtifactId=cn1app-archetype -DarchetypeGroupId=com.codenameone -DarchetypeVersion=8.0-SNAPSHOT \
    -DartifactId=cn1 -DgroupId=com.example.bench -Dversion=1.0-SNAPSHOT -DmainName=Bench -DjavaVersion=17 -DinteractiveMode=false)
fi
C=cn1work/cn1; cp "$HERE/cn1/Bench.java" $C/common/src/main/java/com/example/bench/Bench.java
mkdir -p $C/common/src/main/resources; cp "$HERE/shared/records.json" $C/common/src/main/resources/
(cd $C && MAVEN_OPTS=-Xmx4g mvn -B -q -Dmaven.repo.local="$REPO" package -DskipTests -DskipComplianceCheck=true \
  -Dcodename1.arg.nativeTheme=custom -Dcodename1.arg.ios.themeMode=custom \
  -Dcodename1.platform=ios -Dcodename1.buildTarget=ios-source)
X=$B/$C/common/target/cn1-common-1.0-SNAPSHOT-ios-source
# the generated Info.plist has no ATS entry; the bench's host calls go to 127.0.0.1 (as the RN template's do)
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity dict" -c "Add :NSAppTransportSecurity:NSAllowsLocalNetworking bool true" $X/Bench-src/Bench-Info.plist
for sdk in iphonesimulator iphoneos; do
  F=$SIM; [ $sdk = iphoneos ] && F=$DEV
  (cd $X && xcodebuild -project Bench.xcodeproj -target Bench -configuration Release -sdk $sdk $F CONFIGURATION_BUILD_DIR=$B/cn1-$sdk build > $B/cn1-$sdk.log 2>&1)
done
# --- SwiftUI
(cd "$HERE/swiftui" && xcodegen generate -q)
for sdk in iphonesimulator iphoneos; do
  F=$SIM; [ $sdk = iphoneos ] && F=$DEV
  (cd "$HERE/swiftui" && xcodebuild -project SwiftBench.xcodeproj -target SwiftBench -configuration Release -sdk $sdk $F CONFIGURATION_BUILD_DIR=$B/swift-$sdk build > $B/swift-$sdk.log 2>&1)
done
# --- React Native (new architecture, Hermes: the template defaults). Device only for sizes + simulator for runs.
[ -d RNBench ] || npx --yes @react-native-community/cli@latest init RNBench --skip-git-init --package-name com.bench.rn --skip-install
cp "$HERE/rn/App.tsx" RNBench/App.tsx; cp "$HERE/shared/records.json" RNBench/; rm -rf RNBench/__tests__
[ -d RNBench/node_modules ] || (cd RNBench && npm install)
(cd RNBench/ios && pod install)
for sdk in iphonesimulator iphoneos; do
  F=$SIM; [ $sdk = iphoneos ] && F=$DEV
  (cd RNBench/ios && xcodebuild -workspace RNBench.xcworkspace -scheme RNBench -configuration Release -sdk $sdk -derivedDataPath $B/rn-dd-$sdk $F build > $B/rn-$sdk.log 2>&1)
done
# --- Flutter: device release only. `flutter build ios --simulator --release` is refused by the tool (Dart cannot
# AOT-compile for the simulator), so Flutter has a size and no run metrics. 3.35's template targets iOS 13, which
# Xcode 27 no longer supports, hence the 15.0 bump.
[ -d flutter_app ] || flutter create --org com.bench --project-name flbench -t app --platforms ios flutter_app
cp "$HERE/flutter/main.dart" flutter_app/lib/main.dart; mkdir -p flutter_app/assets; cp "$HERE/shared/records.json" flutter_app/assets/
grep -q records.json flutter_app/pubspec.yaml || python3 - <<'PY'
p='flutter_app/pubspec.yaml'; s=open(p).read(); open(p,'w').write(s.replace("\nflutter:\n","\nflutter:\n  assets:\n    - assets/records.json\n",1))
PY
rm -rf flutter_app/test
sed -i '' 's/IPHONEOS_DEPLOYMENT_TARGET = 13.0/IPHONEOS_DEPLOYMENT_TARGET = 15.0/' flutter_app/ios/Runner.xcodeproj/project.pbxproj
sed -i '' 's#<string>13.0</string>#<string>15.0</string>#' flutter_app/ios/Flutter/AppFrameworkInfo.plist
(cd flutter_app && flutter build ios --release --no-codesign)
