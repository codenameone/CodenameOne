use actix_web::{http::StatusCode, test, App};
use serde_json::Value;

macro_rules! app {
    () => {
        test::init_service(App::new().configure(hellobench::config)).await
    };
}

#[actix_web::test]
async fn hello_is_ok() {
    let app = app!();
    let r = test::call_service(&app, test::TestRequest::get().uri("/hello").to_request()).await;
    assert_eq!(r.status(), StatusCode::OK);
}

#[actix_web::test]
async fn hello_is_json() {
    let app = app!();
    let r = test::call_service(&app, test::TestRequest::get().uri("/hello").to_request()).await;
    assert_eq!(r.headers().get("content-type").unwrap(), "application/json");
}

#[actix_web::test]
async fn hello_message() {
    let app = app!();
    let v: Value = test::call_and_read_body_json(&app, test::TestRequest::get().uri("/hello").to_request()).await;
    assert_eq!(v["message"], "Hello, v1");
}

#[actix_web::test]
async fn alloc_count() {
    let app = app!();
    let v: Value = test::call_and_read_body_json(&app, test::TestRequest::get().uri("/alloc").to_request()).await;
    assert_eq!(v["n"], 10000);
}

#[actix_web::test]
async fn unknown_is_404() {
    let app = app!();
    let r = test::call_service(&app, test::TestRequest::get().uri("/nowhere").to_request()).await;
    assert_eq!(r.status(), StatusCode::NOT_FOUND);
}
