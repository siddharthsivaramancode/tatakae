"""Original art for Tatakae. blender -b --factory-startup -P scenes.py -- <paths|wall|figure> <out.png> [scale] [samples]"""
import bpy, math, random, sys
from mathutils import Vector, noise

name, out, *rest = sys.argv[sys.argv.index("--") + 1:]
scale = int(rest[0]) if rest else 50
samples = int(rest[1]) if len(rest) > 1 else 48
random.seed(7)
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

def mat(n, color=(0, 0, 0), rough=.9, emit=None, power=0):
    m = bpy.data.materials.new(n); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1); b.inputs["Roughness"].default_value = rough
    if emit: b.inputs["Emission Color"].default_value = (*emit, 1); b.inputs["Emission Strength"].default_value = power
    return m

def mesh(n, verts, faces, m, smooth=True):
    d = bpy.data.meshes.new(n); d.from_pydata(verts, [], faces)
    if smooth: d.polygons.foreach_set("use_smooth", [True] * len(d.polygons))
    o = bpy.data.objects.new(n, d); o.data.materials.append(m); scene.collection.objects.link(o); return o

def light(kind, loc, power, color, size=1, target=None):
    d = bpy.data.lights.new(kind, kind); d.energy = power; d.color = color
    if kind == "AREA": d.size = size
    o = bpy.data.objects.new(kind, d); o.location = loc; scene.collection.objects.link(o)
    if target: o.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
    return o

def camera(loc, target, lens):
    c = bpy.data.cameras.new("cam"); c.lens = lens; o = bpy.data.objects.new("cam", c); o.location = loc
    o.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
    scene.collection.objects.link(o); scene.camera = o

def sky(low, high, stars=0.0, power=1):
    w = bpy.data.worlds.new("w"); scene.world = w; w.use_nodes = True
    t = w.node_tree; N, L = t.nodes, t.links; bg = N["Background"]
    co = N.new("ShaderNodeTexCoord"); sep = N.new("ShaderNodeSeparateXYZ"); ramp = N.new("ShaderNodeValToRGB")
    L.new(co.outputs["Generated"], sep.inputs[0]); L.new(sep.outputs["Z"], ramp.inputs[0])
    ramp.color_ramp.elements[0].position = 0; ramp.color_ramp.elements[0].color = (*low, 1)
    ramp.color_ramp.elements[1].position = .55; ramp.color_ramp.elements[1].color = (*high, 1)
    last = ramp.outputs[0]
    if stars:
        v = N.new("ShaderNodeTexVoronoi"); v.inputs["Scale"].default_value = 190
        r = N.new("ShaderNodeMapRange"); r.inputs["From Min"].default_value = .07; r.inputs["From Max"].default_value = .0
        r.inputs["To Max"].default_value = stars
        add = N.new("ShaderNodeMixRGB"); add.blend_type = "ADD"; add.inputs[0].default_value = 1
        L.new(co.outputs["Generated"], v.inputs["Vector"]); L.new(v.outputs["Distance"], r.inputs[0])
        L.new(last, add.inputs[1]); L.new(r.outputs[0], add.inputs[2]); last = add.outputs[0]
    L.new(last, bg.inputs[0]); bg.inputs[1].default_value = power

def dune(x, y, height, freq):
    z = noise.noise((x * freq, y * freq * 1.7, 0)) * height + noise.noise((x * freq * 4, y * freq * 6, 3)) * height * .12
    return z + math.sin(y * 9 + noise.noise((x * .4, y * .4, 9)) * 9) * .008

def ground(m, size, n, height, freq, y0=0):
    vs = []
    for j in range(n):
        for i in range(n):
            x, y = (i / (n - 1) - .5) * size, j / (n - 1) * size + y0
            vs.append((x, y, dune(x, y, height, freq)))
    fs = [(j * n + i, j * n + i + 1, (j + 1) * n + i + 1, (j + 1) * n + i) for j in range(n - 1) for i in range(n - 1)]
    return mesh("ground", vs, fs, m)

def tree(base, height, m):
    """Light that branches like roots turned to the sky."""
    c = bpy.data.curves.new("tree", "CURVE"); c.dimensions = "3D"; c.bevel_depth = 1; c.bevel_resolution = 1
    def branch(p, d, length, r, depth):
        steps = 9; pts = [(p, r)]
        for k in range(steps):
            d = (d + Vector((random.gauss(0, .13), random.gauss(0, .08), random.gauss(.03, .07)))).normalized()
            p = p + d * length / steps; pts.append((p, r * (1 - .55 * (k + 1) / steps)))
            if depth < 5 and k > 2 and random.random() < .30:
                side = Vector((random.choice((-1, 1)) * random.uniform(.5, 1.15), random.uniform(-.4, .4), random.uniform(.15, .8)))
                branch(p, (d * .6 + side).normalized(), length * random.uniform(.45, .72), r * .40, depth + 1)
        s = c.splines.new("POLY"); s.points.add(len(pts) - 1)
        for sp, (q, rr) in zip(s.points, pts): sp.co = (*q, 1); sp.radius = rr
        if depth < 5:
            for sgn in (-1, 1):
                branch(p, (d + Vector((sgn * random.uniform(.3, .8), random.uniform(-.3, .3), .1))).normalized(), length * .66, r * .40, depth + 1)
    for k in range(3): branch(Vector(base) + Vector(((k - 1) * .18, 0, -.5)), Vector(((k - 1) * .16, 0, 1)), height, .13, 1)
    o = bpy.data.objects.new("tree", c); o.data.materials.append(m); scene.collection.objects.link(o)

def cloaked(loc, s, m, face=False):
    """Standing figure in a long hooded cloak, seen from behind unless [face]."""
    seg, rings = 96, 60
    prof = [(0, .31), (.3, .285), (.7, .25), (1.0, .235), (1.18, .24), (1.29, .225), (1.37, .185), (1.43, .15), (1.50, .125)]
    def rad(z):
        for (a, ra), (b, rb) in zip(prof, prof[1:]):
            if a <= z <= b:
                t = (z - a) / (b - a); t = t * t * (3 - 2 * t); return ra + (rb - ra) * t
        return prof[-1][1]
    vs, fs = [], []
    for j in range(rings + 1):
        z = 1.5 * j / rings; r = rad(z); fold = .16 * max(0, 1 - z / 1.3) ** .8
        for i in range(seg):
            a = 2 * math.pi * i / seg
            k = 1 + fold * (.6 * math.sin(a * 9 + z * 1.2) + .4 * math.sin(a * 5 - z * 2 + 1))
            wind = .10 * (1 - z / 1.5) ** 2
            vs.append((math.cos(a) * r * k * 1.12 + wind, math.sin(a) * r * k * .72, z))
    fs = [(j * seg + i, j * seg + (i + 1) % seg, (j + 1) * seg + (i + 1) % seg, (j + 1) * seg + i) for j in range(rings) for i in range(seg)]
    body = mesh("cloak", vs, fs, m)
    # Hood: wide at the cowl so it drapes onto the shoulders, with a soft peak leaning back.
    vs, fs, nu = [], [], 72
    for j in range(nu + 1):
        t = math.pi * j / nu
        for i in range(seg):
            a = 2 * math.pi * i / seg
            x, y, z = math.sin(t) * math.cos(a), math.sin(t) * math.sin(a), math.cos(t)
            flare = 1 + .42 * max(0, -z + .15) ** 1.6
            fold = 1 + .022 * math.sin(z * 11 + abs(x) * 6) * max(0, .5 - z)
            px, py, pz = x * .142 * flare * fold, y * .165 * flare * fold, 1.575 + z * .17 + max(0, z) ** 4 * .02
            if face:  # front faces -y: hollow out the opening
                e = math.hypot(x / .70, (z - .02) / .74)
                if y < 0 and e < 1: py += .20 * (1 - e ** 5)
            vs.append((px, py, pz))
    fs = [(j * seg + i, j * seg + (i + 1) % seg, (j + 1) * seg + (i + 1) % seg, (j + 1) * seg + i) for j in range(nu) for i in range(seg)]
    head = mesh("hood", vs, fs, m)
    if face:
        for sx in (-1, 1):
            bpy.ops.mesh.primitive_uv_sphere_add(radius=1, location=(sx * .038, -.055, 1.585)); e = bpy.context.object
            e.scale = (.0165, .004, .0048); e.rotation_euler = (0, sx * -.30, 0); e.data.materials.append(mat("eye", emit=(.10, .95, .48), power=7))
    for o in (body, head): o.location = loc; o.scale = (s, s, s)

cloth = mat("cloth", (.012, .022, .017), .85)
gold, bone = (1, .62, .22), (1, .86, .62)

if name == "paths":
    size = (1080, 1440)
    sky((.030, .024, .022), (.0022, .0030, .0042), stars=.5)
    ground(mat("sand", (.16, .13, .11), .95), 90, 420, 1.5, .10, y0=-6)
    tree((0, 34, 0), 13, mat("light", emit=bone, power=3.2))
    light("POINT", (0, 33, 5), 9000, gold); light("AREA", (0, 30, 14), 2500, gold, 14, (0, 8, 0))
    cloaked((0, 6.5, dune(0, 6.5, 1.5, .10) - .03), 1.0, cloth)
    camera((0, -3.2, 1.55), (0, 30, 8.6), 25)
elif name == "wall":
    size = (1080, 1440)
    sky((.62, .085, .04), (.05, .010, .008))
    stone = mat("stone", (.075, .066, .062), .95)
    ground(mat("earth", (.03, .022, .02), 1), 120, 300, 1.2, .08, y0=-6)
    for cx in range(-6, 7):
        for row in range(26):
            w, h = 7.0, 1.6; off = (row % 2) * 3.5
            j = random.uniform(-.10, .10)
            bpy.ops.mesh.primitive_cube_add(size=1, location=(cx * w + off, 46 + j, row * h + .6))
            o = bpy.context.object; o.scale = (w * .992, 5, h * .978); o.data.materials.append(stone)
    bpy.ops.mesh.primitive_cube_add(size=1, location=(0, 48, 20)); o = bpy.context.object; o.scale = (120, 4, 42); o.data.materials.append(stone)
    for cx in (-21, -7, 7, 21):
        bpy.ops.mesh.primitive_cube_add(size=1, location=(cx, 43.4, 20)); o = bpy.context.object; o.scale = (1.8, 2.4, 43); o.data.materials.append(stone)
    light("AREA", (16, 52, 62), 90000, (1, .16, .07), 26, (0, 30, 10)); light("AREA", (-22, 8, 26), 9000, (1, .22, .10), 10, (0, 46, 20))
    light("AREA", (5, 9, 5), 160, (1, .25, .12), 2, (0, 4, 1))
    # Smoke banks between the figure and the stone give the wall its distance.
    for k, (y, z, a) in enumerate(((39, 5, .50), (30, 2.6, .30))):
        bpy.ops.mesh.primitive_plane_add(size=1, location=(0, y, z - 3), rotation=(math.pi / 2, 0, 0)); o = bpy.context.object; o.scale = (160, z * 4 + 6, 1)
        m = bpy.data.materials.new("smoke"); m.use_nodes = True; t = m.node_tree; N, L = t.nodes, t.links; N.clear()
        co, n, g, sp, mu, em, tr, mx, ou = (N.new("ShaderNode" + q) for q in ("TexCoord", "TexNoise", "MapRange", "SeparateXYZ", "Math", "Emission", "BsdfTransparent", "MixShader", "OutputMaterial"))
        n.inputs["Scale"].default_value = 5; n.inputs["Detail"].default_value = 7; mp = N.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = (4, 1, 1); mp.inputs["Location"].default_value = (k * 3, 0, 0)
        L.new(co.outputs["Generated"], mp.inputs[0]); L.new(mp.outputs[0], n.inputs["Vector"]); L.new(co.outputs["Generated"], sp.inputs[0])
        g.inputs["From Min"].default_value = .95; g.inputs["From Max"].default_value = .35; g.inputs["To Max"].default_value = a * 1.7
        L.new(sp.outputs["Y"], g.inputs[0]); mu.operation = "MULTIPLY"; L.new(g.outputs[0], mu.inputs[0]); L.new(n.outputs[0], mu.inputs[1])
        em.inputs[0].default_value = (.55, .075, .035, 1); em.inputs[1].default_value = .55
        L.new(mu.outputs[0], mx.inputs[0]); L.new(tr.outputs[0], mx.inputs[1]); L.new(em.outputs[0], mx.inputs[2]); L.new(mx.outputs[0], ou.inputs[0])
        o.data.materials.append(m)
    cloaked((0, 7.5, dune(0, 7.5, 1.2, .08) - .03), 1.0, cloth)
    camera((0, -3.2, 1.3), (0, 40, 15.5), 24)
else:
    size = (768, 768)
    sky((.006, .007, .008), (.003, .004, .005))
    cloaked((0, 0, 0), 1, mat("cloth2", (.03, .075, .052), .8), face=True)
    light("AREA", (.75, .9, 1.95), 34, gold, .5, (0, 0, 1.5)); light("AREA", (-.85, .8, 1.8), 16, bone, .4, (0, 0, 1.5))
    light("AREA", (-.9, -1.1, 2.7), 9.0, (.45, .7, .6), 1.5, (0, 0, 1.4))
    camera((0, -2.3, 1.56), (0, 0, 1.515), 100)

scene.render.engine = "CYCLES"; scene.cycles.samples = samples; scene.cycles.use_denoising = True
scene.cycles.max_bounces = 4; scene.cycles.transparent_max_bounces = 8
scene.render.resolution_x, scene.render.resolution_y = size; scene.render.resolution_percentage = scale
scene.view_settings.view_transform = "AgX"; scene.render.image_settings.file_format = "PNG"; scene.render.filepath = out
bpy.ops.render.render(write_still=True)
