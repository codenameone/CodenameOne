use actix_web::{App, HttpServer};

#[actix_web::main]
async fn main() -> std::io::Result<()> {
    HttpServer::new(|| App::new().configure(hellobench::config))
        .bind(("127.0.0.1", 18091))?
        .run()
        .await
}
