#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
"""Bakes the Cliffside glTF characters into 2D sprite sheets.

The 2.5D Cliffside draws its knight and skeletons as skinned glTF models.
Its flat twin -- the 2D half of the Workshop's "2D and 2.5D" page -- needs
the same characters as sprites, so this renders every clip from the side
with an orthographic camera in Blender and packs the frames into the sheet
formats GameArt reads:

- `cs_hero.png` + `cs_hero.json`: an Aseprite-style sheet with one tag per
  state (idle, walk, run, jump, fall, hurt, dead).
- `cs_enemy_<kind>.png`: one row of square walk frames, looped.

    python3 tools/bake-model-sheets.py            # needs blender on PATH

Run under Blender (`blender -b -P bake-model-sheets.py -- ...`) it renders
the frames; run with python3 it drives Blender and then packs the result.
"""
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "common", "src", "main", "resources")
SIZE = 128
# tag, glTF clip, frames, per-frame ms, direction
HERO = [("idle", "Idle", 6, 140, "forward"),
        ("walk", "Walking_A", 8, 90, "forward"),
        ("run", "Running_A", 8, 70, "forward"),
        ("jump", "Jump_Start", 3, 80, "forward"),
        ("fall", "Jump_Idle", 2, 160, "forward"),
        ("hurt", "Hit_A", 3, 90, "forward"),
        ("dead", "Death_A", 6, 110, "forward")]
ENEMIES = {"warrior": "skeleton_warrior", "minion": "skeleton_minion"}
ENEMY_CLIP = ("Walking_A", 8)


def render(model, clips, out):
    """Inside Blender: renders each (name, clip, frames) to out/name_i.png."""
    import bpy
    import mathutils
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=model)
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.resolution_x = SIZE * 2
    scene.render.resolution_y = SIZE * 2
    scene.render.film_transparent = True
    scene.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("w")
    if not world.use_nodes:
        world.use_nodes = True
    world.node_tree.nodes["Background"].inputs[0].default_value = (0.55, 0.58, 0.65, 1)
    world.node_tree.nodes["Background"].inputs[1].default_value = 0.9
    scene.world = world
    arm = next(o for o in scene.objects if o.type == "ARMATURE")
    root = arm
    while root.parent is not None:
        root = root.parent
    # glTF faces +Z, which Blender imports as -Y: turn the model to face +X.
    root.rotation_mode = "XYZ"
    root.rotation_euler[2] += 1.5708
    bpy.context.view_layer.update()
    pts = []
    for o in scene.objects:
        if o.type == "MESH":
            pts += [o.matrix_world @ mathutils.Vector(c) for c in o.bound_box]
    zmin = min(p.z for p in pts)
    zmax = max(p.z for p in pts)
    height = zmax - zmin
    cam_data = bpy.data.cameras.new("cam")
    cam_data.type = "ORTHO"
    cam_data.ortho_scale = height / 0.78
    cam = bpy.data.objects.new("cam", cam_data)
    scene.collection.objects.link(cam)
    # Feet a little above the frame's bottom edge, the character centred.
    cam.location = (0, -20, zmin + cam_data.ortho_scale / 2 - cam_data.ortho_scale * 0.04)
    cam.rotation_euler = (1.5708, 0, 0)
    scene.camera = cam
    for i, (energy, rot) in enumerate([(3.2, (0.9, 0.2, 0.6)), (1.2, (1.2, 0, -2.2))]):
        ld = bpy.data.lights.new("sun%d" % i, "SUN")
        ld.energy = energy
        lo = bpy.data.objects.new("sun%d" % i, ld)
        lo.rotation_euler = rot
        scene.collection.objects.link(lo)
    if arm.animation_data is None:
        arm.animation_data_create()
    for name, clip, frames in clips:
        act = bpy.data.actions.get(clip)
        if act is None:
            act = next(a for a in bpy.data.actions if a.name.endswith(clip) or a.name.startswith(clip))
        arm.animation_data.action = act
        if hasattr(arm.animation_data, "action_slot") and len(act.slots):
            arm.animation_data.action_slot = act.slots[0]
        a, b = act.frame_range
        loop = name not in ("jump", "hurt", "dead")
        for i in range(frames):
            t = a + (b - a) * (i / frames if loop else i / max(1, frames - 1))
            scene.frame_set(int(t), subframe=t - int(t))
            scene.render.filepath = os.path.join(out, "%s_%d.png" % (name, i))
            bpy.ops.render.render(write_still=True)


def blender(model, clips, out):
    spec = json.dumps([model, clips, out])
    subprocess.check_call(["blender", "-b", "-P", os.path.abspath(__file__), "--", spec],
                          stdout=subprocess.DEVNULL)


def frames_of(paths, fit=None):
    """Loads one model's renders, cropped to one square shared by all of them
    (feet on the bottom edge, so the sprite does not bob) and scaled to SIZE.
    `fit` limits the square to the first `fit` renders: a death clip lies
    down, and fitting it would shrink every standing frame."""
    from PIL import Image
    ims = [Image.open(p).convert("RGBA") for p in paths]
    boxes = [im.getchannel("A").getbbox() for im in ims[:fit]]
    boxes = [b for b in boxes if b]
    l = min(b[0] for b in boxes)
    t = min(b[1] for b in boxes)
    r = max(b[2] for b in boxes)
    bot = max(b[3] for b in boxes)
    side = int(max(r - l, bot - t) * 1.06)
    cx = (l + r) // 2
    box = (cx - side // 2, bot + side // 40 - side, cx - side // 2 + side, bot + side // 40)
    return [im.crop(box).resize((SIZE, SIZE), Image.LANCZOS) for im in ims]


def main():
    from PIL import Image
    tmp = tempfile.mkdtemp(prefix="bake-sheets-")
    hero_dir = os.path.join(tmp, "hero")
    blender(os.path.join(RES, "model_knight.glb"), [[t, c, n] for t, c, n, _, _ in HERO], hero_dir)
    count = sum(n for _, _, n, _, _ in HERO)
    sheet = Image.new("RGBA", (SIZE * count, SIZE))
    frames, tags, x = [], [], 0
    shots = frames_of([os.path.join(hero_dir, "%s_%d.png" % (t, i)) for t, _, n, _, _ in HERO for i in range(n)],
                      fit=sum(n for t, _, n, _, _ in HERO if t != "dead"))
    for tag, _, n, ms, direction in HERO:
        tags.append({"name": tag, "from": x, "to": x + n - 1, "direction": direction})
        for i in range(n):
            sheet.paste(shots[x], (x * SIZE, 0))
            rect = {"x": x * SIZE, "y": 0, "w": SIZE, "h": SIZE}
            frames.append({"filename": "%s%d" % (tag, i), "frame": rect, "rotated": False,
                           "trimmed": False, "spriteSourceSize": dict(rect, x=0),
                           "sourceSize": {"w": SIZE, "h": SIZE}, "duration": ms})
            x += 1
    sheet.save(os.path.join(RES, "cs_hero.png"), optimize=True)
    meta = {"app": "https://www.aseprite.org/", "image": "cs_hero.png",
            "size": {"w": SIZE * count, "h": SIZE}, "frameTags": tags}
    with open(os.path.join(RES, "cs_hero.json"), "w") as f:
        json.dump({"frames": frames, "meta": meta}, f, indent=1)
        f.write("\n")
    clip, n = ENEMY_CLIP
    for kind, model in ENEMIES.items():
        d = os.path.join(tmp, kind)
        blender(os.path.join(RES, "model_%s.glb" % model), [["walk", clip, n]], d)
        row = Image.new("RGBA", (SIZE * n, SIZE))
        for i, im in enumerate(frames_of([os.path.join(d, "walk_%d.png" % i) for i in range(n)])):
            row.paste(im, (i * SIZE, 0))
        row.save(os.path.join(RES, "cs_enemy_%s.png" % kind), optimize=True)
    print("baked cs_hero and %d enemies" % len(ENEMIES))


if __name__ == "__main__":
    if "--" in sys.argv:
        m, c, o = json.loads(sys.argv[sys.argv.index("--") + 1])
        render(m, c, o)
    else:
        main()
