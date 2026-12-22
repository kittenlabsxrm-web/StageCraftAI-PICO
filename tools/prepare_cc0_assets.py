#!/usr/bin/env python3
"""
Download CC0 Poly Haven 1k glTF models & textures, normalize each model to exact
meter footprints with bottom-center origin at (0, 0, 0), compress embedded textures
to crisp 512-1024px JPEGs/PNGs, and pack each into a single self-contained glTF 2.0 .glb
under app/src/main/assets/models/.

Uses only Python stdlib + numpy + Pillow (no trimesh or Blender required).
"""

import io
import json
import math
import os
import struct
import sys
import urllib.request
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import numpy as np
from PIL import Image

PROJECT_ROOT = Path(r"C:\SpaceProgram\projects\StageCraftAI")
RAW_DIR = PROJECT_ROOT / "tools" / "_raw_cc0"
OUT_MODELS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "models"
OUT_TEX_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "textures"

UA = "StageCraftAI-AssetPipeline/1.0 (+https://kittenlabs.dev)"

# (output_filename, candidate_polyhaven_ids, target_max_w, target_max_d, target_max_h, yaw_deg)
# (output_filename, candidate_polyhaven_ids, target_max_w, target_max_d, target_max_h, yaw_deg, fit_mode)
# fit_mode: "uniform" preserves exact aspect ratio; "box" fits each axis smoothly to target dims.
MODEL_SPECS = [
    ("hero_coffee_cart.glb", ["CoffeeCart_01"], 1.54, 0.80, 1.32, 0, "uniform"),
    ("fixture_display_counter.glb", ["WoodenTable_03", "small_wooden_table_01", "modern_wooden_cabinet"], 1.16, 0.54, 0.80, 0, "uniform"),
    ("fixture_tall_plinth.glb", ["steel_frame_shelves_02", "wooden_display_shelves_01"], 0.56, 0.52, 1.32, 0, "uniform"),
    ("fixture_bench.glb", ["dining_chair_02", "painted_wooden_chair_01", "painted_wooden_bench"], 0.44, 0.52, 0.82, 0, "uniform"),
    ("fixture_plant.glb", ["potted_plant_02", "potted_plant_04"], 0.38, 0.38, 0.56, 0, "uniform"),
]

FLOOR_TEXTURE_CANDIDATES = ["wood_floor", "oak_veneer_01", "brown_planks_03", "american_walnut_veneer"]


def http_get_bytes(url: str, timeout: int = 60) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def http_get_json(url: str, timeout: int = 30) -> dict:
    return json.loads(http_get_bytes(url, timeout=timeout).decode("utf-8"))


def download_cached(url: str, dest: Path) -> Path:
    if dest.exists() and dest.stat().st_size > 0:
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    print(f"  GET {url} -> {dest.name}")
    data = http_get_bytes(url, timeout=90)
    dest.write_bytes(data)
    return dest


def mat4_identity() -> np.ndarray:
    return np.eye(4, dtype=np.float64)


def mat4_from_node(node: dict) -> np.ndarray:
    if "matrix" in node:
        return np.array(node["matrix"], dtype=np.float64).reshape((4, 4), order="F")
    m = mat4_identity()
    t = node.get("translation", [0.0, 0.0, 0.0])
    r = node.get("rotation", [0.0, 0.0, 0.0, 1.0])  # x, y, z, w
    s = node.get("scale", [1.0, 1.0, 1.0])

    x, y, z, w = r
    rot = np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0.0],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0.0],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0.0],
        [0.0, 0.0, 0.0, 1.0],
    ], dtype=np.float64)
    sc = np.diag([s[0], s[1], s[2], 1.0])
    tr = mat4_identity()
    tr[0, 3], tr[1, 3], tr[2, 3] = t[0], t[1], t[2]
    return tr @ rot @ sc


def compute_scene_aabb(gltf: dict, raw_buffers: List[bytes]) -> Tuple[np.ndarray, np.ndarray]:
    accessors = gltf.get("accessors", [])
    buffer_views = gltf.get("bufferViews", [])
    meshes = gltf.get("meshes", [])
    nodes = gltf.get("nodes", [])
    scenes = gltf.get("scenes", [])
    scene_idx = gltf.get("scene", 0)
    root_nodes = scenes[scene_idx].get("nodes", []) if scenes else list(range(len(nodes)))

    mins = []
    maxs = []

    def read_accessor_positions(acc_idx: int) -> Optional[np.ndarray]:
        acc = accessors[acc_idx]
        if acc.get("type") != "VEC3" or acc.get("componentType") != 5126:
            return None
        bv_idx = acc.get("bufferView")
        if bv_idx is None:
            return None
        bv = buffer_views[bv_idx]
        buf = raw_buffers[bv["buffer"]]
        offset = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
        count = acc["count"]
        stride = bv.get("byteStride", 12)
        if stride == 12:
            arr = np.frombuffer(buf, dtype=np.float32, count=count * 3, offset=offset).reshape((count, 3))
        else:
            out = np.empty((count, 3), dtype=np.float32)
            for i in range(count):
                out[i] = struct.unpack_from("<fff", buf, offset + i * stride)
            arr = out
        return arr.astype(np.float64)

    def walk(node_idx: int, parent_m: np.ndarray):
        node = nodes[node_idx]
        world_m = parent_m @ mat4_from_node(node)
        if "mesh" in node:
            mesh = meshes[node["mesh"]]
            for prim in mesh.get("primitives", []):
                pos_acc = prim.get("attributes", {}).get("POSITION")
                if pos_acc is None:
                    continue
                pts = read_accessor_positions(pos_acc)
                if pts is None or len(pts) == 0:
                    continue
                # Transform the 8 local AABB corners for speed
                lmin = pts.min(axis=0)
                lmax = pts.max(axis=0)
                corners = np.array([
                    [lmin[0], lmin[1], lmin[2], 1.0],
                    [lmin[0], lmin[1], lmax[2], 1.0],
                    [lmin[0], lmax[1], lmin[2], 1.0],
                    [lmin[0], lmax[1], lmax[2], 1.0],
                    [lmax[0], lmin[1], lmin[2], 1.0],
                    [lmax[0], lmin[1], lmax[2], 1.0],
                    [lmax[0], lmax[1], lmin[2], 1.0],
                    [lmax[0], lmax[1], lmax[2], 1.0],
                ], dtype=np.float64)
                wc = (world_m @ corners.T).T[:, :3]
                mins.append(wc.min(axis=0))
                maxs.append(wc.max(axis=0))
        for ch in node.get("children", []):
            walk(ch, world_m)

    for rn in root_nodes:
        walk(rn, mat4_identity())

    if not mins:
        return np.zeros(3), np.ones(3)
    return np.min(np.vstack(mins), axis=0), np.max(np.vstack(maxs), axis=0)


def pad4(data: bytes, fill: bytes = b"\x00") -> bytes:
    rem = len(data) % 4
    if rem == 0:
        return data
    return data + fill * (4 - rem)


def reencode_image(img_bytes: bytes, orig_mime: str, max_dim: int = 1024) -> Tuple[bytes, str]:
    try:
        im = Image.open(io.BytesIO(img_bytes))
        has_alpha = im.mode in ("RGBA", "LA") or ("transparency" in im.info)
        w, h = im.size
        if max(w, h) > max_dim:
            scale = max_dim / float(max(w, h))
            im = im.resize((max(1, int(w * scale)), max(1, int(h * scale))), Image.Resampling.LANCZOS)
        out = io.BytesIO()
        if has_alpha:
            im.convert("RGBA").save(out, format="PNG", optimize=True)
            return out.getvalue(), "image/png"
        # Preserve PNG if it is a small normal/ORM map? JPEG q=88 is tiny & clean for diffuse/ARM/normal at 1k
        im.convert("RGB").save(out, format="JPEG", quality=88, optimize=True)
        return out.getvalue(), "image/jpeg"
    except Exception:
        return img_bytes, orig_mime


def pack_normalized_glb(
    gltf_path: Path,
    file_map: Dict[str, Path],
    target_w: float,
    target_d: float,
    target_h: float,
    yaw_deg: float,
    out_glb: Path,
    fit_mode: str = "uniform",
) -> dict:
    gltf = json.loads(gltf_path.read_text(encoding="utf-8"))

    # Load all external buffers into a single combined BIN blob
    raw_buffers = []
    bin_chunks = bytearray()
    old_buf_offsets = []

    for buf in gltf.get("buffers", []):
        uri = buf.get("uri", "")
        if not uri:
            raise ValueError(f"Unsupported empty buffer URI in {gltf_path}")
        local_p = file_map.get(uri) or (gltf_path.parent / uri)
        data = local_p.read_bytes()
        raw_buffers.append(data)
        while len(bin_chunks) % 4 != 0:
            bin_chunks.append(0)
        old_buf_offsets.append(len(bin_chunks))
        bin_chunks.extend(data)

    # Update bufferViews to point to single merged buffer 0
    for bv in gltf.get("bufferViews", []):
        old_idx = bv["buffer"]
        bv["buffer"] = 0
        bv["byteOffset"] = bv.get("byteOffset", 0) + old_buf_offsets[old_idx]

    # Compute exact scene AABB before normalization
    aabb_min, aabb_max = compute_scene_aabb(gltf, raw_buffers)
    size = np.maximum(aabb_max - aabb_min, 1e-4)
    sx = target_w / float(size[0])
    sy = target_h / float(size[1])
    sz = target_d / float(size[2])
    if fit_mode == "box":
        scale_vec = [round(sx, 6), round(sy, 6), round(sz, 6)]
        norm_size = [round(target_w, 4), round(target_h, 4), round(target_d, 4)]
    else:
        uni_scale = min(sx, sy, sz)
        scale_vec = [round(uni_scale, 6), round(uni_scale, 6), round(uni_scale, 6)]
        norm_size = (size * uni_scale).round(4).tolist()

    cx = float((aabb_min[0] + aabb_max[0]) * 0.5)
    min_y = float(aabb_min[1])
    cz = float((aabb_min[2] + aabb_max[2]) * 0.5)

    # Embed external images into BIN buffer as bufferViews
    images = gltf.get("images", [])
    bvs = gltf.setdefault("bufferViews", [])
    for img in images:
        if "uri" not in img:
            continue
        uri = img["uri"]
        local_p = file_map.get(uri) or (gltf_path.parent / uri)
        raw_img = local_p.read_bytes()
        ext = local_p.suffix.lower()
        orig_mime = "image/png" if ext == ".png" else "image/jpeg"
        enc_bytes, mime = reencode_image(raw_img, orig_mime, max_dim=1024)
        while len(bin_chunks) % 4 != 0:
            bin_chunks.append(0)
        offset = len(bin_chunks)
        bin_chunks.extend(enc_bytes)
        bv_idx = len(bvs)
        bvs.append({
            "buffer": 0,
            "byteOffset": offset,
            "byteLength": len(enc_bytes),
        })
        del img["uri"]
        img["bufferView"] = bv_idx
        img["mimeType"] = mime

    # Replace buffers list with single embedded GLB buffer
    gltf["buffers"] = [{"byteLength": len(bin_chunks)}]

    # Wrap root scene nodes in a normalization root node:
    # Child local offset puts bottom-center at (0, 0, 0), parent applies uniform scale + yaw.
    scenes = gltf.get("scenes", [])
    scene_idx = gltf.get("scene", 0)
    nodes = gltf.setdefault("nodes", [])
    if scenes:
        orig_roots = list(scenes[scene_idx].get("nodes", []))
        offset_node_idx = len(nodes)
        nodes.append({
            "name": "NormalizeOffset",
            "translation": [-cx, -min_y, -cz],
            "children": orig_roots,
        })
        rad = math.radians(yaw_deg)
        qy = math.sin(rad * 0.5)
        qw = math.cos(rad * 0.5)
        root_node_idx = len(nodes)
        root_node = {
            "name": "NormalizedRoot",
            "scale": scale_vec,
            "children": [offset_node_idx],
        }
        if yaw_deg != 0:
            root_node["rotation"] = [0.0, qy, 0.0, qw]
        nodes.append(root_node)
        scenes[scene_idx]["nodes"] = [root_node_idx]

    # Write GLB v2
    json_bytes = pad4(json.dumps(gltf, separators=(",", ":")).encode("utf-8"), b" ")
    bin_bytes = pad4(bytes(bin_chunks), b"\x00")
    total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_bytes)

    out_glb.parent.mkdir(parents=True, exist_ok=True)
    with out_glb.open("wb") as f:
        f.write(struct.pack("<III", 0x46546C67, 2, total_len))
        f.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        f.write(json_bytes)
        f.write(struct.pack("<II", len(bin_bytes), 0x004E4942))
        f.write(bin_bytes)

    return {
        "file": out_glb.name,
        "bytes": out_glb.stat().st_size,
        "orig_size_m": size.round(4).tolist(),
        "scale": scale_vec,
        "fit_mode": fit_mode,
        "normalized_size_m": norm_size,
    }


def fetch_polyhaven_model(asset_id: str) -> Tuple[Path, Dict[str, Path], str]:
    files_meta = http_get_json(f"https://api.polyhaven.com/files/{asset_id}")
    gltf_entry = files_meta.get("gltf", {}).get("1k", {}).get("gltf")
    if not gltf_entry:
        raise RuntimeError(f"Asset {asset_id} has no 1k gltf entry")
    asset_dir = RAW_DIR / asset_id
    gltf_url = gltf_entry["url"]
    gltf_path = download_cached(gltf_url, asset_dir / Path(gltf_url).name)
    file_map: Dict[str, Path] = {}
    for rel_key, inc in gltf_entry.get("include", {}).items():
        local_dest = asset_dir / rel_key
        download_cached(inc["url"], local_dest)
        file_map[rel_key] = local_dest
    return gltf_path, file_map, gltf_url


def fetch_floor_texture() -> dict:
    for tex_id in FLOOR_TEXTURE_CANDIDATES:
        try:
            meta = http_get_json(f"https://api.polyhaven.com/files/{tex_id}")
            diff = meta.get("Diffuse", {}).get("1k", {})
            entry = diff.get("jpg") or diff.get("png")
            if not entry:
                continue
            raw_path = download_cached(entry["url"], RAW_DIR / "textures" / f"{tex_id}_diff.jpg")
            im = Image.open(raw_path).convert("RGB")
            # Warm oak/walnut grading so floor feels cozy and high-craft under booth lights
            arr = np.asarray(im, dtype=np.float32)
            arr[:, :, 0] = np.clip(arr[:, :, 0] * 1.06 + 8.0, 0, 255)
            arr[:, :, 1] = np.clip(arr[:, :, 1] * 0.99 + 4.0, 0, 255)
            arr[:, :, 2] = np.clip(arr[:, :, 2] * 0.88, 0, 255)
            out_path = OUT_TEX_DIR / "floor_oak.jpg"
            OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
            Image.fromarray(arr.astype(np.uint8)).resize((1024, 1024), Image.Resampling.LANCZOS).save(
                out_path, format="JPEG", quality=90, optimize=True
            )
            return {"source_id": tex_id, "url": entry["url"], "out": str(out_path.name), "bytes": out_path.stat().st_size}
        except Exception as exc:
            print(f"  Floor texture {tex_id} skipped: {exc}")
    raise RuntimeError("No Poly Haven floor texture could be downloaded")


def generate_venetian_plaster():
    """Subtle warm cream Venetian plaster wall grain texture."""
    OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(42)
    h, w = 512, 1024
    # Multi-scale smooth noise
    base = np.full((h, w, 3), [240.0, 232.0, 219.0], dtype=np.float32)
    coarse = rng.normal(0.0, 1.0, (h // 32, w // 32)).astype(np.float32)
    coarse_img = Image.fromarray(np.clip((coarse * 0.15 + 0.5) * 255, 0, 255).astype(np.uint8)).resize(
        (w, h), Image.Resampling.BICUBIC
    )
    fine = rng.normal(0.0, 1.0, (h // 4, w // 4)).astype(np.float32)
    fine_img = Image.fromarray(np.clip((fine * 0.12 + 0.5) * 255, 0, 255).astype(np.uint8)).resize(
        (w, h), Image.Resampling.BILINEAR
    )
    n1 = (np.asarray(coarse_img, dtype=np.float32) / 255.0 - 0.5) * 22.0
    n2 = (np.asarray(fine_img, dtype=np.float32) / 255.0 - 0.5) * 8.0
    delta = (n1 + n2)[:, :, None]
    out_arr = np.clip(base + delta, 0, 255).astype(np.uint8)
    out_path = OUT_TEX_DIR / "wall_plaster.jpg"
    Image.fromarray(out_arr).save(out_path, format="JPEG", quality=90, optimize=True)
    print(f"  Generated {out_path.name} ({out_path.stat().st_size} bytes)")


def main():
    OUT_MODELS_DIR.mkdir(parents=True, exist_ok=True)
    OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
    manifest = {"license": "CC0-1.0 (Poly Haven)", "models": [], "textures": []}

    for out_name, candidates, tw, td, th, yaw, fit_mode in MODEL_SPECS:
        done = False
        for cid in candidates:
            try:
                print(f"[{out_name}] Fetching {cid} ...")
                gltf_path, file_map, src_url = fetch_polyhaven_model(cid)
                info = pack_normalized_glb(gltf_path, file_map, tw, td, th, yaw, OUT_MODELS_DIR / out_name, fit_mode=fit_mode)
                info["source_id"] = cid
                info["source_url"] = src_url
                manifest["models"].append(info)
                print(f"  OK {out_name}: {info['bytes']/1024:.1f} KB, size={info['normalized_size_m']}")
                done = True
                break
            except Exception as exc:
                print(f"  FAIL {cid}: {exc}")
        if not done:
            raise RuntimeError(f"Failed to prepare {out_name} from candidates {candidates}")

    print("[textures] Fetching Poly Haven floor texture ...")
    floor_info = fetch_floor_texture()
    manifest["textures"].append(floor_info)
    print(f"  OK {floor_info['out']} from {floor_info['source_id']}")

    generate_venetian_plaster()

    manifest_path = OUT_MODELS_DIR / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(f"\nDONE! Wrote {manifest_path}")


if __name__ == "__main__":
    main()
