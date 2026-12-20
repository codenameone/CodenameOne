#!/bin/bash
# runs inside localhost/cn1-headless with the scratch dir at /S and the sources at /G
export JAVA_HOME=/S/graal PATH=/S/graal/bin:$PATH
M="mvn -B -q -Dmaven.repo.local=/S/m2 -DskipTests"
for a in "$@"; do
  mkdir -p /S/apps/$a; cp -r /G/${a%%-*} /S/src-$a; cd /S/src-$a
  case $a in
    spring-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/spring-jvm/app.jar\n' > /S/apps/$a/run ;;
    spring-native) $M -Pnative native:compile && cp target/app /S/apps/$a/app && printf '#!/bin/sh\nexec /arms/spring-native/app -Xmx96m\n' > /S/apps/$a/run ;;
    quarkus-jvm) $M package && cp -r target/quarkus-app/. /S/apps/$a/ && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/quarkus-jvm/quarkus-run.jar\n' > /S/apps/$a/run ;;
    quarkus-native) $M package -Dnative && cp target/*-runner /S/apps/$a/app && printf '#!/bin/sh\nexec /arms/quarkus-native/app -Xmx96m\n' > /S/apps/$a/run ;;
    micronaut-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/micronaut-jvm/app.jar\n' > /S/apps/$a/run ;;
    micronaut-native) $M package -Dpackaging=native-image && cp target/orders-micronaut /S/apps/$a/app && printf '#!/bin/sh\nexec /arms/micronaut-native/app -Xmx96m\n' > /S/apps/$a/run ;;
    helidon-jvm) $M package && cp -r target/app.jar target/libs /S/apps/$a/ && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/helidon-jvm/app.jar\n' > /S/apps/$a/run ;;
    helidon-native) $M package -Pnative-image && cp target/app /S/apps/$a/app && printf '#!/bin/sh\nexec /arms/helidon-native/app -Xmx96m\n' > /S/apps/$a/run ;;
    javalin-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/javalin-jvm/app.jar\n' > /S/apps/$a/run ;;
    vertx-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/vertx-jvm/app.jar\n' > /S/apps/$a/run ;;
    ktor-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/ktor-jvm/app.jar\n' > /S/apps/$a/run ;;
    jakarta-jvm) $M package liberty:create liberty:install-feature liberty:deploy liberty:package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/jakarta-jvm/app.jar\n' > /S/apps/$a/run ;;
    dropwizard-jvm) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -jar /arms/dropwizard-jvm/app.jar\n' > /S/apps/$a/run ;;
    # The same jars with the JIT stopped at its first tier (C1), which cuts the compiler's memory (orders-jvm-c1-*.json).
    ktor-jvm-c1) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -XX:TieredStopAtLevel=1 -jar /arms/ktor-jvm-c1/app.jar\n' > /S/apps/$a/run ;;
    dropwizard-jvm-c1) $M package && cp target/app.jar /S/apps/$a/app.jar && printf '#!/bin/sh\nexec /opt/jdk/bin/java -Xmx96m -XX:TieredStopAtLevel=1 -jar /arms/dropwizard-jvm-c1/app.jar\n' > /S/apps/$a/run ;;
  esac
  chmod +x /S/apps/$a/run; echo "BUILT $a rc=$?"
done
