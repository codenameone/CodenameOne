# Quantum Office server, on the JVM.
#
# Build the server first, from apps/office:
#
#     backend/server.sh build --jvm --web  (the image serves the web app at /)
#
# then, from apps/office/backend:
#
#     docker build -t cn1-office .
#     docker run -p 8080:8080 -v office-data:/data \
#         -e CN1_SECURITY_AUTHORIZATIONSERVER_ISSUER=https://office.example.com \
#         -e CN1_SECURITY_AUTHORIZATIONSERVER_JWK_KEYS=... \
#         -e OFFICE_ADMIN_EMAIL=... -e OFFICE_ADMIN_PASSWORD=... cn1-office
#
# The database defaults to SQLite in the /data volume; set DATABASE_URL to a
# postgres:// or mysql:// address to use one of those instead. See
# application.properties for every setting.
FROM eclipse-temurin:17-jre

WORKDIR /srv/office
COPY target/classes/ classes/
COPY target/server-lib/ server-lib/
COPY application.properties ./
COPY target/webapp/ webapp/
COPY target/site/ site/

ENV DATABASE_URL=/data/office.db \
    CN1_WEBAPP_ROOT=webapp \
    CN1_STATIC_ROOT=site \
    PORT=8080
VOLUME /data
EXPOSE 8080

CMD ["sh", "-c", "exec java -cp classes:server-lib/* \"$(tr -d '\\r\\n' < classes/META-INF/cn1-backend-main)\""]
