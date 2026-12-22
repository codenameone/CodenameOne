use actix_web::{error::ErrorBadRequest, get, post, web, App, HttpServer, Responder};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};

#[derive(Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
struct Address { street: String, city: String, region: String, postal_code: String, country: String }

#[derive(Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
struct OrderLine { sku: String, description: String, quantity: i32, unit_price: f64 }

#[derive(Deserialize)]
struct NewOrder { customer: String, email: String, address: Address, lines: Vec<OrderLine> }

#[derive(Serialize, Clone)]
struct Order { id: u64, customer: String, email: String, address: Address, lines: Vec<OrderLine>, total: f64 }

#[derive(Deserialize)]
struct ListParams { limit: Option<usize> }

struct Store { orders: BTreeMap<u64, Order>, ids: AtomicU64 }

fn total(lines: &[OrderLine]) -> f64 {
    lines.iter().map(|l| l.quantity as f64 * l.unit_price).sum()
}

#[post("/orders")]
async fn place(store: web::Data<Store>, body: web::Json<NewOrder>) -> actix_web::Result<impl Responder> {
    let n = body.into_inner();
    for l in &n.lines {
        if l.sku.is_empty() || l.quantity < 1 {
            return Err(ErrorBadRequest("sku must not be empty and quantity must be at least 1"));
        }
    }
    let total = total(&n.lines);
    let id = store.ids.fetch_add(1, Ordering::Relaxed) + 1;
    Ok(web::Json(Order { id, customer: n.customer, email: n.email, address: n.address, lines: n.lines, total }))
}

#[get("/orders/{id}")]
async fn find(store: web::Data<Store>, id: web::Path<u64>) -> Option<web::Json<Order>> {
    store.orders.get(&id.into_inner()).cloned().map(web::Json)
}

#[get("/orders")]
async fn list(store: web::Data<Store>, p: web::Query<ListParams>) -> web::Json<Vec<Order>> {
    web::Json(store.orders.values().take(p.limit.unwrap_or(20)).cloned().collect())
}

// Reference endpoint only (compare with the earlier /hello numbers); not part of the orders application.
#[get("/hello")]
async fn hello() -> web::Json<std::collections::HashMap<&'static str, &'static str>> {
    web::Json([("message", "Hello, v1")].into_iter().collect())
}

#[cfg(feature = "count-alloc")]
mod counting;
#[cfg(feature = "count-alloc")]
#[global_allocator]
static A: counting::Counting = counting::Counting;
#[cfg(feature = "count-alloc")]
#[get("/__allocs")]
async fn allocs() -> String {
    use std::sync::atomic::Ordering::Relaxed;
    format!("{} {}", counting::COUNT.load(Relaxed), counting::BYTES.load(Relaxed))
}

fn build_store() -> Store {
    let mut orders = BTreeMap::new();
    for i in 1..=1000u64 {
        let lines: Vec<OrderLine> = (0..20u64).map(|j| OrderLine {
            sku: format!("SKU-WIDGET-{}", i * 20 + j),
            description: format!("Widget number {} of order {}", j, i),
            quantity: 1 + (j % 5) as i32,
            unit_price: 9.5 + j as f64,
        }).collect();
        let t = total(&lines);
        orders.insert(i, Order {
            id: i, customer: format!("Customer {}", i), email: format!("customer{}@example.com", i),
            address: Address { street: "1 Main Street".into(), city: "Springfield".into(), region: "IL".into(), postal_code: "62701".into(), country: "US".into() },
            lines, total: t,
        });
    }
    Store { orders, ids: AtomicU64::new(1000) }
}

#[actix_web::main]
async fn main() -> std::io::Result<()> {
    let store = web::Data::new(build_store());
    HttpServer::new(move || {
        let app = App::new().app_data(store.clone()).service(place).service(find).service(list).service(hello);
        #[cfg(feature = "count-alloc")]
        let app = app.service(allocs);
        app
    })
    .bind(("127.0.0.1", 18091))?
    .run()
    .await
}
