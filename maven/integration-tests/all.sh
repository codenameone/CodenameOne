#!/bin/bash
SCRIPTPATH="$( cd "$(dirname "$0")" ; pwd -P )"
set -e
source $SCRIPTPATH/inc/env.sh
bash android-native-interface-test.sh
bash migrate-googlemapsdemo-test.sh
bash migrate-coderad-lib.sh
bash cssfonts.sh
bash native-interfaces.sh
bash initializr-roundtrip-test.sh
bash cn1app-archetype-test.sh
bash build-hint-annotations-test.sh
bash cn1app-desktop-build-test.sh
bash cn1app-staged-jar-test.sh
bash cn1app-minimal-layout-test.sh
bash bare-bones-kotlin-test.sh
bash  migrate-kitchensink-test.sh
bash googlemaps-demo.sh
bash gradle-app-test.sh
bash gradle-maven-parity-test.sh
bash gradle-cn1lib-test.sh
bash gradle-migrate-test.sh
bash gradle-initializr-test.sh
bash gradle-tools-test.sh
bash ui-diff-test.sh
bash gradle-ui-diff-test.sh
