// Snippets of the Lingo chapter of the developer guide. Edit them here, not inline.

// tag::lingo-sh-server[]
cd scripts/lingo
CN1_PROFILE=dev backend/server.sh run
// end::lingo-sh-server[]

// tag::lingo-sh-simulator[]
cd scripts/lingo
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
// end::lingo-sh-simulator[]

// tag::lingo-sh-production[]
export CN1_PROFILE=prod
export DATABASE_URL=postgres://lingo:secret@db.example.com:5432/lingo
export LINGO_PUBLIC_URL=https://learn.example.com
export LINGO_ADMIN_EMAIL=you@example.com
export LINGO_ADMIN_PASSWORD=change-me
export LINGO_CERTIFICATES_KEY=base64-pkcs8-key
export LINGO_CERTIFICATES_CHAIN=base64-signer-cert,base64-issuer-cert
export LINGO_AI_KEY=sk-ant-your-key
export LINGO_PUSH_APP=your-push-app-id
export LINGO_PUSH_KEY=your-push-server-key
backend/server.sh run --native
// end::lingo-sh-production[]

// tag::lingo-sh-tests[]
cd scripts/lingo
./run-e2e.sh
./run-web-e2e.sh
./check-template.sh
// end::lingo-sh-tests[]
