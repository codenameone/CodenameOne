use actix_web::{get, web, HttpResponse, Responder};
use serde_json::json;

pub struct Item {
    pub id: i32,
    pub name: String,
}

#[get("/hello")]
pub async fn hello() -> impl Responder {
    HttpResponse::Ok().json(json!({"message": "Hello, v1"}))
}

/// Builds 10000 small objects and strings per request, then answers a checksum.
#[get("/alloc")]
pub async fn alloc() -> impl Responder {
    let mut items: Vec<Item> = Vec::new();
    for i in 0..10000 {
        items.push(Item { id: i, name: format!("item-{}", i) });
    }
    let mut sum: i64 = 0;
    for it in &items {
        sum += it.name.len() as i64 + it.id as i64;
    }
    HttpResponse::Ok().json(json!({"n": items.len(), "checksum": sum}))
}

pub fn config(cfg: &mut web::ServiceConfig) {
    cfg.service(hello).service(alloc);
}
