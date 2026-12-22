import bpy
import math
import pathlib
import shutil
import struct
from mathutils import Vector


ROOT = pathlib.Path(r"C:\ai harness\ar-cardboard")
OUT = ROOT / "app" / "src" / "main" / "assets" / "mountain"
WORK = ROOT / "tools" / "mountain-work" / "resized"
OUT.mkdir(parents=True, exist_ok=True)

# Player start chosen from the 3D cursor in mountain.blend. The start camera
# sits 1.6 m in front of the rock face and looks toward -Y in Blender.
START_X = 0.97
START_Y = 30.97
START_Z = 11.382


def to_app(x, y, z):
    return START_X - x, z - START_Z, y - START_Y


def normal_to_app(x, y, z):
    return -x, z, y


def write_string(f, value):
    data = value.encode("utf-8")
    f.write(struct.pack("<i", len(data)))
    f.write(data)


def material_image(material_name):
    material = bpy.data.materials.get(material_name)
    if material is None or material.node_tree is None:
        return None
    for node in material.node_tree.nodes:
        if node.type == "TEX_IMAGE" and node.image is not None:
            if node.image.name.endswith(".exr"):
                continue
            return node.image
    return None


MATERIALS = [
    ("mountain", "mountain_diffuse.jpg"),
    ("teak", "handle_teak.jpg"),
    ("oak", "handle_oak.jpg"),
]


def collect_object(obj, material_map, out_type, name):
    mesh = obj.data
    mesh.calc_loop_triangles()
    if not mesh.uv_layers:
        raise RuntimeError("No UV layer on " + obj.name)
    uv_layer = mesh.uv_layers.active_render or mesh.uv_layers.active
    uv_data = uv_layer.data
    world = obj.matrix_world
    normal_matrix = world.to_3x3().inverted().transposed()
    try:
        corner_normals = mesh.corner_normals
    except Exception:
        corner_normals = None

    submeshes = {}
    for lt in mesh.loop_triangles:
        polygon = mesh.polygons[lt.polygon_index]
        local_mat = polygon.material_index
        global_mat = material_map.get(local_mat)
        if global_mat is None:
            global_mat = material_map.get(0, 0)
        vertices = submeshes.setdefault(global_mat, [])
        for k in range(3):
            vi = lt.vertices[k]
            li = lt.loops[k]
            co = world @ mesh.vertices[vi].co
            if corner_normals is not None:
                normal = corner_normals[li].vector.copy()
            else:
                normal = mesh.vertices[vi].normal.copy()
            normal = (normal_matrix @ normal).normalized()
            uv = uv_data[li].uv
            ax, ay, az = to_app(co.x, co.y, co.z)
            nx, ny, nz = normal_to_app(normal.x, normal.y, normal.z)
            vertices.extend((ax, ay, az, nx, ny, nz, uv.x, 1.0 - uv.y))
    return name, out_type, submeshes


def handle_center(obj):
    mesh = obj.data
    world = obj.matrix_world
    points = [to_app(*(world @ v.co)) for v in mesh.vertices]
    cx = sum(p[0] for p in points) / len(points)
    cy = sum(p[1] for p in points) / len(points)
    cz = sum(p[2] for p in points) / len(points)
    radius = max(math.sqrt((p[0] - cx) ** 2 + (p[1] - cy) ** 2
                           + (p[2] - cz) ** 2) for p in points)
    return (cx, cy, cz), radius


mountain = bpy.data.objects["Large Mountain Peak Terrain"]
handle_objects = [o for o in bpy.data.objects
                  if o.name.startswith("Wood Pull Handle")]

# Exact duplicates are common in the source scene. Keep one handle per position.
unique_handles = []
seen = set()
for obj in handle_objects:
    center, radius = handle_center(obj)
    key = (round(center[0], 3), round(center[1], 3), round(center[2], 3))
    if key in seen:
        continue
    seen.add(key)
    unique_handles.append((center, radius, obj))
unique_handles.sort(key=lambda item: item[0][1])
print("EXPORT handles", len(unique_handles), "of", len(handle_objects))

mountain_entry = collect_object(mountain, {0: 0}, 0, mountain.name)
handle_entries = []
for index, (center, radius, obj) in enumerate(unique_handles):
    entry = collect_object(obj, {0: 1, 1: 2}, 1, obj.name)
    handle_entries.append((entry, center, radius))

with open(OUT / "scene.bin", "wb") as f:
    f.write(b"MSCN")
    f.write(struct.pack("<i", 1))
    f.write(struct.pack("<i", len(MATERIALS)))
    for name, texture in MATERIALS:
        write_string(f, name)
        write_string(f, texture)
    entries = [mountain_entry] + [e[0] for e in handle_entries]
    f.write(struct.pack("<i", len(entries)))
    for entry_index, (name, kind, submeshes) in enumerate(entries):
        write_string(f, name)
        f.write(struct.pack("<i", kind))
        f.write(struct.pack("<i", len(submeshes)))
        for material_index, values in sorted(submeshes.items()):
            f.write(struct.pack("<i", material_index))
            f.write(struct.pack("<i", len(values) // 8))
            f.write(struct.pack("<%df" % len(values), *values))
        if kind == 1:
            center, radius = handle_entries[entry_index - 1][1], handle_entries[entry_index - 1][2]
            f.write(struct.pack("<4f", center[0], center[1], center[2], radius))
        print("EXPORT mesh", entry_index, name, kind,
              [(m, len(v) // 8) for m, v in sorted(submeshes.items())])

for src_name, dst_name in [
    ("mountain_diffuse.jpg", "mountain_diffuse.jpg"),
    ("handle_teak.jpg", "handle_teak.jpg"),
    ("handle_oak.jpg", "handle_oak.jpg"),
]:
    source = WORK / src_name
    if not source.exists():
        raise RuntimeError("Missing " + str(source))
    shutil.copyfile(source, OUT / dst_name)
    print("EXPORT texture", dst_name, (OUT / dst_name).stat().st_size)

print("EXPORT done", OUT)
