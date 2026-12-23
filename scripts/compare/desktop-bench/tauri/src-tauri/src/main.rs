#[tauri::command]
fn mark(name: String) {
    let ms = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis();
    println!("BENCH {}_epoch_ms={}", name, ms);
}
fn main() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![mark])
        .run(tauri::generate_context!())
        .expect("run");
}
