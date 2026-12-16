//! Rust port of com.bench.CommonWorkloads (vm/benchmarks/common). Same algorithms and the same
//! Java semantics: 32-bit wrapping int, 64-bit wrapping long, `>>>` as an unsigned shift, Java
//! String.hashCode. Every workload must return the checksum the Java original returns; the
//! runner (run.sh) refuses to print ratios when any differs.
//!
//! Output matches com.bench.Bench: `BENCH <name> rep <n> ns=<ns> checksum=<long>`.
//! Usage: bench [reps=5] [onlyName]. Three warmup runs per workload, like Bench.java.
//! Safe Rust only; no SIMD intrinsics.

use std::collections::HashMap;
use std::fmt::Write;
use std::hint::black_box;
use std::time::Instant;

const WARMUP: usize = 3;

struct Node {
    v: i32,
    next: Option<Box<Node>>,
}

struct Vec2 {
    x: i64,
    y: i64,
}
impl Vec2 {
    fn new(x: i64, y: i64) -> Vec2 {
        Vec2 { x, y }
    }
    fn get_x(&self) -> i64 {
        self.x
    }
    fn get_y(&self) -> i64 {
        self.y
    }
}

/// The Java statics (seqArr, randArr, sortArr, sbRing), allocated once outside the timed region.
struct Workloads {
    seq_arr: Vec<i32>,
    rand_arr: Vec<i32>,
    sort_arr: Vec<i32>,
    sb_ring: Vec<String>,
}

fn int_arithmetic() -> i64 {
    let mut a: i32 = 0x12345678;
    let mut b: i32 = 0x9E3779B9u32 as i32;
    let mut checksum: i64 = 0;
    for _ in 0..40_000_000 {
        a = a.wrapping_mul(1103515245).wrapping_add(12345) ^ (((b as u32) >> 3) as i32);
        b = b.wrapping_add(a).wrapping_mul(5).wrapping_sub(a.wrapping_shl(7));
        checksum = checksum.wrapping_add(((a ^ b) & 0xFFFF) as i64);
    }
    checksum.wrapping_add(a as i64).wrapping_add(b as i64)
}

fn long_arithmetic() -> i64 {
    let mut a: i64 = 0x0123456789ABCDEF;
    let mut b: i64 = -0x123456789;
    let mut checksum: i64 = 0;
    for _ in 0..30_000_000 {
        a = a.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407)
            ^ (((b as u64) >> 7) as i64);
        b = (b ^ a.wrapping_shl(13)).wrapping_add(((a as u64) >> 11) as i64);
        checksum = checksum.wrapping_add(a.wrapping_add(b) & 0xFF);
    }
    checksum.wrapping_add(a).wrapping_add(b)
}

fn math_transcendental() -> i64 {
    let mut acc: f64 = 1.0;
    let mut x: f64 = 0.5;
    for i in 0..8_000_000i32 {
        x = x + 0.000001 * ((i & 1023) as f64);
        acc += x.sqrt() + x.sin() * x.cos() - (acc % 1000.0 + 1.0).sqrt();
        if acc > 1e12 || acc < -1e12 {
            acc %= 1000.0;
        }
    }
    acc.to_bits() as i64
}

fn array_sequential(w: &mut Workloads) -> i64 {
    let arr = &mut w.seq_arr;
    let mut checksum: i64 = 0;
    let mut seed: i32 = 0x9E3779B9u32 as i32;
    for slot in arr.iter_mut() {
        seed = seed.wrapping_mul(1103515245).wrapping_add(12345);
        *slot = seed;
    }
    for pass in 0..4i64 {
        let mut s: i64 = 0;
        for i in 0..arr.len() {
            s = s.wrapping_add(arr[i] as i64);
        }
        checksum ^= s.wrapping_add(pass);
    }
    checksum
}

fn array_random(w: &mut Workloads) -> i64 {
    let arr = &mut w.rand_arr;
    let n = arr.len() as i32;
    for i in 0..arr.len() {
        let p = (i as i64).wrapping_mul(2654435761);
        arr[i] = if ((p as u64) >> 8) > 0 { p as i32 } else { i as i32 };
    }
    let mut checksum: i64 = 0;
    let mut idx: i32 = 12345;
    for _ in 0..20_000_000 {
        let v = arr[((idx & 0x7fffffff) % n) as usize];
        checksum = checksum.wrapping_add(v as i64);
        idx = v ^ idx.wrapping_mul(31).wrapping_add(7);
    }
    checksum
}

fn object_allocation() -> i64 {
    let mut checksum: i64 = 0;
    let mut head: Option<Box<Node>> = None;
    for i in 0..8_000_000i32 {
        head = Some(Box::new(Node { v: i, next: head.take() }));
        if (i & 511) == 0 {
            let mut p = head.as_deref();
            let mut steps = 0;
            while let Some(n) = p {
                if steps >= 48 {
                    break;
                }
                checksum = checksum.wrapping_add(n.v as i64);
                p = n.next.as_deref();
                steps += 1;
            }
            // drop the chain iteratively (the default recursive Drop is not what Java does)
            let mut cur = head.take();
            while let Some(mut n) = cur {
                cur = n.next.take();
            }
        }
    }
    checksum
}

fn value_escape() -> i64 {
    let mut sum: i64 = 0;
    for i in 0..8_000_000i32 {
        let v = Vec2::new(i as i64, (i as i64) * 2);
        sum = (sum.wrapping_add(v.get_x()).wrapping_add(v.get_y())) & 0x3fffffff;
    }
    sum
}

fn hash_map_churn() -> i64 {
    let mut map: HashMap<i32, i32> = HashMap::new();
    let mut checksum: i64 = 0;
    let window = 50000;
    for i in 0..3_000_000i32 {
        let key = i & 0x3FFFF;
        let prev = map.get(&key).copied();
        map.insert(key, match prev {
            None => i,
            Some(p) => p.wrapping_add(i),
        });
        if let Some(p) = prev {
            checksum = checksum.wrapping_add(p as i64);
        }
        if map.len() > window {
            map.clear();
        }
    }
    checksum.wrapping_add(map.len() as i64)
}

/// Java String.hashCode for an ASCII string (UTF-16 units equal the bytes).
fn java_hash(s: &str) -> i32 {
    let mut h: i32 = 0;
    for &c in s.as_bytes() {
        h = h.wrapping_mul(31).wrapping_add(c as i32);
    }
    h
}

fn string_building(w: &mut Workloads) -> i64 {
    let mut checksum: i64 = 0;
    for i in 0..400_000i32 {
        let mut sb = String::new();
        sb.push_str("item-");
        let _ = write!(sb, "{}", i);
        sb.push('-');
        let _ = write!(sb, "{}", i.wrapping_mul(31) ^ 0x55AA);
        sb.push(':');
        sb.push_str(if (i & 1) == 0 { "even" } else { "odd" });
        w.sb_ring[(i & 255) as usize] = sb;
        if (i & 255) == 255 {
            for s in &w.sb_ring {
                checksum = checksum.wrapping_add(java_hash(s) as i64 + s.len() as i64);
            }
        }
    }
    checksum
}

fn fib(n: i32) -> i64 {
    if n < 2 {
        return n as i64;
    }
    fib(n - 1) + fib(n - 2)
}

fn recursion() -> i64 {
    let mut checksum: i64 = 0;
    for i in 0..3i32 {
        checksum += fib(black_box(35 + (i & 1)));
    }
    checksum
}

fn quicksort(a: &mut [i32], mut lo: i32, mut hi: i32) {
    while lo < hi {
        let pivot = a[((lo as u32 + hi as u32) >> 1) as usize];
        let mut i = lo;
        let mut j = hi;
        while i <= j {
            while a[i as usize] < pivot {
                i += 1;
            }
            while a[j as usize] > pivot {
                j -= 1;
            }
            if i <= j {
                a.swap(i as usize, j as usize);
                i += 1;
                j -= 1;
            }
        }
        if j - lo < hi - i {
            quicksort(a, lo, j);
            lo = i;
        } else {
            quicksort(a, i, hi);
            hi = j;
        }
    }
}

fn quicksort_bench(w: &mut Workloads) -> i64 {
    let a = &mut w.sort_arr;
    let n = a.len() as i32;
    let mut seed: i32 = 0xCAFEBABEu32 as i32;
    for slot in a.iter_mut() {
        seed = seed.wrapping_mul(1103515245).wrapping_add(12345);
        *slot = seed;
    }
    quicksort(a, 0, n - 1);
    let mut checksum: i64 = 0;
    let mut i = 0;
    while i < n {
        checksum = checksum.wrapping_add((a[i as usize] as i64).wrapping_mul((i + 1) as i64));
        i += 997;
    }
    for i in 1..n as usize {
        if a[i - 1] > a[i] {
            checksum ^= 0xDEADBEEF;
        }
    }
    checksum
}

fn run_bench(name: &str, reps: usize, only: &Option<String>, f: &mut dyn FnMut() -> i64) {
    if let Some(o) = only {
        if o != name {
            return;
        }
    }
    for _ in 0..WARMUP {
        black_box(f());
    }
    for rep in 0..reps {
        let t = Instant::now();
        let checksum = black_box(f());
        let ns = t.elapsed().as_nanos();
        println!("BENCH {} rep {} ns={} checksum={}", name, rep, ns, checksum);
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let reps: usize = args.get(1).map(|s| s.parse().expect("reps")).unwrap_or(5);
    let only = args.get(2).cloned();
    let mut w = Workloads {
        seq_arr: vec![0; 8_000_000],
        rand_arr: vec![0; 4_000_000],
        sort_arr: vec![0; 1_500_000],
        sb_ring: vec![String::new(); 256],
    };
    run_bench("intArithmetic", reps, &only, &mut || int_arithmetic());
    run_bench("longArithmetic", reps, &only, &mut || long_arithmetic());
    run_bench("mathTranscendental", reps, &only, &mut || math_transcendental());
    run_bench("arraySequential", reps, &only, &mut || array_sequential(&mut w));
    run_bench("arrayRandom", reps, &only, &mut || array_random(&mut w));
    run_bench("objectAllocation", reps, &only, &mut || object_allocation());
    run_bench("valueEscape", reps, &only, &mut || value_escape());
    run_bench("hashMapChurn", reps, &only, &mut || hash_map_churn());
    run_bench("stringBuilding", reps, &only, &mut || string_building(&mut w));
    run_bench("recursion", reps, &only, &mut || recursion());
    run_bench("quicksort", reps, &only, &mut || quicksort_bench(&mut w));
}
