// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::backend-grpc-generate[]
mvn cn1:generate-grpc -Dcn1.grpc.proto=src/main/proto/greeter.proto \
    -Dcn1.grpc.basePackage=com.example.greeter -Dcn1.grpc.target=backend
// end::backend-grpc-generate[]
