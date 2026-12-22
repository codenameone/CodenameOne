// Game benchmark, Bevy (Rust, wgpu) arm: same world, algorithm and metrics as the others.
// Vec2 is Copy in Rust, so the per-entity "vector per step" is a stack value, not garbage.
use bevy::prelude::*;
use bevy::window::PresentMode;
use std::time::{Instant, SystemTime, UNIX_EPOCH};

const W: f32 = 1280.0;
const H: f32 = 800.0;
const S: f32 = 4.0;
const CELL: f32 = 8.0;
const GW: usize = 160;
const GH: usize = 100;
const DT: f32 = 1.0 / 60.0;
const BUDGET_NS: u128 = 16_700_000;

#[derive(Component)]
struct Idx(usize);

#[derive(Resource)]
struct Sim {
    n: usize, dur: f64, xs: Vec<f32>, ys: Vec<f32>, vx: Vec<f32>, vy: Vec<f32>,
    cnt: Vec<i32>, cur: Vec<i32>, order: Vec<i32>, cell_of: Vec<i32>,
    fh: Vec<u32>, sh: Vec<u32>, f_max: u128, s_max: u128, f_over: u64, s_over: u64,
    frames: u64, last: Option<Instant>, t0: Option<Instant>, pairs: u64,
}

fn hist_pct(h: &[u32], total: u64, p: f64) -> f64 {
    let want = (total as f64 * p).ceil() as u64;
    let mut acc = 0u64;
    for (i, c) in h.iter().enumerate() { acc += *c as u64; if acc >= want { return i as f64 / 100.0; } }
    1000.0
}

fn setup(mut commands: Commands, sim: Res<Sim>) {
    commands.spawn(Camera2dBundle::default());
    for i in 0..sim.n {
        commands.spawn((Idx(i), SpriteBundle {
            sprite: Sprite { color: Color::WHITE, custom_size: Some(Vec2::new(S, S)), ..default() },
            transform: Transform::from_xyz(sim.xs[i] - W / 2.0, H / 2.0 - sim.ys[i], 0.0),
            ..default()
        }));
    }
}

fn step_system(mut sim: ResMut<Sim>, mut q: Query<(&Idx, &mut Transform)>, mut exit: EventWriter<AppExit>) {
    let now = Instant::now();
    match sim.last {
        None => {
            sim.t0 = Some(now);
            let ms = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_millis();
            println!("first_frame_epoch_ms={}", ms);
        }
        Some(l) => {
            let d = now.duration_since(l).as_nanos();
            sim.frames += 1;
            let b = ((d / 10_000) as usize).min(100000); sim.fh[b] += 1;
            if d > sim.f_max { sim.f_max = d; }
            if d > BUDGET_NS { sim.f_over += 1; }
        }
    }
    sim.last = Some(now);
    let s = &mut *sim;
    let n = s.n;
    for i in 0..n {
        let mut np = Vec2::new(s.xs[i] + s.vx[i] * DT, s.ys[i] + s.vy[i] * DT);
        if np.x < 0.0 { np.x = -np.x; s.vx[i] = -s.vx[i]; } else if np.x > W { np.x = 2.0 * W - np.x; s.vx[i] = -s.vx[i]; }
        if np.y < 0.0 { np.y = -np.y; s.vy[i] = -s.vy[i]; } else if np.y > H { np.y = 2.0 * H - np.y; s.vy[i] = -s.vy[i]; }
        s.xs[i] = np.x; s.ys[i] = np.y;
    }
    s.cnt.iter_mut().for_each(|c| *c = 0);
    for i in 0..n {
        let cx = ((s.xs[i] / CELL) as i32).clamp(0, GW as i32 - 1);
        let cy = ((s.ys[i] / CELL) as i32).clamp(0, GH as i32 - 1);
        let c = cy * GW as i32 + cx; s.cell_of[i] = c; s.cnt[c as usize + 1] += 1;
    }
    for c in 0..GW * GH { s.cnt[c + 1] += s.cnt[c]; }
    for c in 0..GW * GH { s.cur[c] = s.cnt[c]; }
    for i in 0..n { let c = s.cell_of[i] as usize; let p = s.cur[c] as usize; s.order[p] = i as i32; s.cur[c] += 1; }
    let mut p = 0u64;
    for i in 0..n {
        let c = s.cell_of[i] as usize; let cx = (c % GW) as i32; let cy = (c / GW) as i32;
        for k in 0..5i32 {
            let nx = cx + if k == 0 { 0 } else if k == 1 { 1 } else { k - 3 };
            let ny = cy + if k < 2 { 0 } else { 1 };
            if nx < 0 || nx >= GW as i32 || ny >= GH as i32 { continue; }
            let nc = (ny * GW as i32 + nx) as usize;
            for qq in s.cnt[nc]..s.cnt[nc + 1] {
                let j = s.order[qq as usize] as usize;
                if k == 0 && j <= i { continue; }
                let dx = s.xs[i] - s.xs[j]; let dy = s.ys[i] - s.ys[j];
                if dx < S && dx > -S && dy < S && dy > -S { p += 1; }
            }
        }
    }
    s.pairs = p;
    let sd = Instant::now().duration_since(now).as_nanos();
    let b = ((sd / 10_000) as usize).min(100000); s.sh[b] += 1;
    if sd > s.s_max { s.s_max = sd; }
    if sd > BUDGET_NS { s.s_over += 1; }
    for (idx, mut t) in q.iter_mut() { t.translation.x = s.xs[idx.0] - W / 2.0; t.translation.y = H / 2.0 - s.ys[idx.0]; }
    let el = now.duration_since(s.t0.unwrap()).as_secs_f64();
    if el > s.dur {
        println!("RESULT {{\"n\":{},\"frames\":{},\"secs\":{},\"f_p50\":{},\"f_p99\":{},\"f_max\":{},\"f_over\":{},\"s_p50\":{},\"s_p99\":{},\"s_max\":{},\"s_over\":{},\"pairs\":{}}}",
            n, s.frames, el, hist_pct(&s.fh, s.frames, 0.5), hist_pct(&s.fh, s.frames, 0.99), s.f_max as f64 / 1e6, s.f_over,
            hist_pct(&s.sh, s.frames + 1, 0.5), hist_pct(&s.sh, s.frames + 1, 0.99), s.s_max as f64 / 1e6, s.s_over, s.pairs);
        std::process::exit(0);
    }
    let _ = &mut exit;
}

fn main() {
    let n: usize = std::env::var("BENCH_N").ok().and_then(|v| v.parse().ok()).unwrap_or(1000);
    let dur: f64 = std::env::var("BENCH_DUR").ok().and_then(|v| v.parse().ok()).unwrap_or(60.0);
    let (mut xs, mut ys, mut vx, mut vy) = (vec![0f32; n], vec![0f32; n], vec![0f32; n], vec![0f32; n]);
    let mut seed: i64 = 12345;
    let mut r = || { seed = (seed * 1103515245 + 12345) & 0x7fffffff; ((seed >> 8) & 0xffff) as f32 / 65536.0 };
    for i in 0..n { xs[i] = r() * W; ys[i] = r() * H; vx[i] = (r() - 0.5) * 240.0; vy[i] = (r() - 0.5) * 240.0; }
    let sim = Sim { n, dur, xs, ys, vx, vy, cnt: vec![0; GW * GH + 1], cur: vec![0; GW * GH], order: vec![0; n], cell_of: vec![0; n],
        fh: vec![0; 100001], sh: vec![0; 100001], f_max: 0, s_max: 0, f_over: 0, s_over: 0, frames: 0, last: None, t0: None, pairs: 0 };
    App::new()
        .add_plugins(DefaultPlugins.set(WindowPlugin {
            primary_window: Some(Window { resolution: (W, H).into(), present_mode: PresentMode::AutoNoVsync, ..default() }),
            ..default()
        }).disable::<bevy::log::LogPlugin>())
        .insert_resource(sim)
        .add_systems(Startup, setup)
        .add_systems(Update, step_system)
        .run();
}
