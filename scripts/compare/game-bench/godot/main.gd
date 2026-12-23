extends Node2D
# Game benchmark, Godot 4 (GDScript) arm: same world, algorithm and metrics as the others.
const W := 1280
const H := 800
const S := 4.0
const CELL := 8.0
const GW := 160
const GH := 100
const DT := 1.0 / 60.0
const BUDGET := 16700
class Vec extends RefCounted:
	var x: float
	var y: float
	func _init(a: float, b: float):
		x = a
		y = b
var n := 1000
var dur := 60
var xs := PackedFloat32Array()
var ys := PackedFloat32Array()
var vx := PackedFloat32Array()
var vy := PackedFloat32Array()
var cnt := PackedInt32Array()
var cur := PackedInt32Array()
var order := PackedInt32Array()
var cell_of := PackedInt32Array()
var fh := PackedInt32Array()
var sh := PackedInt32Array()
var f_max := 0
var s_max := 0
var f_over := 0
var s_over := 0
var frames := 0
var last := 0
var t0 := 0
var pairs := 0
var started := false

func _ready():
	if OS.has_environment("BENCH_N"): n = int(OS.get_environment("BENCH_N"))
	if OS.has_environment("BENCH_DUR"): dur = int(OS.get_environment("BENCH_DUR"))
	xs.resize(n); ys.resize(n); vx.resize(n); vy.resize(n); order.resize(n); cell_of.resize(n)
	cnt.resize(GW * GH + 1); cur.resize(GW * GH); fh.resize(100001); sh.resize(100001)
	var seed := 12345
	for i in n:
		seed = (seed * 1103515245 + 12345) & 0x7fffffff
		xs[i] = float((seed >> 8) & 0xffff) / 65536.0 * W
		seed = (seed * 1103515245 + 12345) & 0x7fffffff
		ys[i] = float((seed >> 8) & 0xffff) / 65536.0 * H
		seed = (seed * 1103515245 + 12345) & 0x7fffffff
		vx[i] = (float((seed >> 8) & 0xffff) / 65536.0 - 0.5) * 240.0
		seed = (seed * 1103515245 + 12345) & 0x7fffffff
		vy[i] = (float((seed >> 8) & 0xffff) / 65536.0 - 0.5) * 240.0

func _process(_delta):
	var now := Time.get_ticks_usec()
	if not started:
		started = true; t0 = now; last = now
		print("first_frame_epoch_ms=", int(Time.get_unix_time_from_system() * 1000.0))
	else:
		var d := now - last
		last = now; frames += 1
		fh[mini(d / 10, 100000)] += 1
		if d > f_max: f_max = d
		if d > BUDGET: f_over += 1
	step()
	var sd := Time.get_ticks_usec() - now
	sh[mini(sd / 10, 100000)] += 1
	if sd > s_max: s_max = sd
	if sd > BUDGET: s_over += 1
	queue_redraw()
	if now - t0 > dur * 1000000:
		print("RESULT ", JSON.stringify({"n": n, "frames": frames, "secs": (now - t0) / 1e6,
			"f_p50": pct(fh, frames, 0.5), "f_p99": pct(fh, frames, 0.99), "f_max": f_max / 1000.0, "f_over": f_over,
			"s_p50": pct(sh, frames + 1, 0.5), "s_p99": pct(sh, frames + 1, 0.99), "s_max": s_max / 1000.0,
			"s_over": s_over, "pairs": pairs}))
		get_tree().quit()

func pct(h: PackedInt32Array, total: int, p: float) -> float:
	var want := int(ceil(total * p))
	var acc := 0
	for i in h.size():
		acc += h[i]
		if acc >= want: return i / 100.0
	return 1000.0

func step():
	for i in n:
		var np := Vec.new(xs[i] + vx[i] * DT, ys[i] + vy[i] * DT)
		if np.x < 0: np.x = -np.x; vx[i] = -vx[i]
		elif np.x > W: np.x = 2 * W - np.x; vx[i] = -vx[i]
		if np.y < 0: np.y = -np.y; vy[i] = -vy[i]
		elif np.y > H: np.y = 2 * H - np.y; vy[i] = -vy[i]
		xs[i] = np.x; ys[i] = np.y
	cnt.fill(0)
	for i in n:
		var cx := clampi(int(xs[i] / CELL), 0, GW - 1)
		var cy := clampi(int(ys[i] / CELL), 0, GH - 1)
		var c := cy * GW + cx
		cell_of[i] = c
		cnt[c + 1] += 1
	for c in GW * GH:
		cnt[c + 1] += cnt[c]
	for c in GW * GH:
		cur[c] = cnt[c]
	for i in n:
		var c := cell_of[i]
		order[cur[c]] = i
		cur[c] += 1
	var p := 0
	for i in n:
		var c := cell_of[i]
		var cx := c % GW
		var cy := c / GW
		for k in 5:
			var nx := cx + (0 if k == 0 else (1 if k == 1 else k - 3))
			var ny := cy + (0 if k < 2 else 1)
			if nx < 0 or nx >= GW or ny >= GH: continue
			var nc := ny * GW + nx
			for q in range(cnt[nc], cnt[nc + 1]):
				var j := order[q]
				if k == 0 and j <= i: continue
				var dx := xs[i] - xs[j]
				var dy := ys[i] - ys[j]
				if dx < S and dx > -S and dy < S and dy > -S: p += 1
	pairs = p

func _draw():
	for i in n:
		draw_rect(Rect2(xs[i], ys[i], S, S), Color.WHITE)
