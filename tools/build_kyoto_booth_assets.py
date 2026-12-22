#!/usr/bin/env python3
"""
Generate cohesive Kyoto Hinoki architectural scale-model PBR assets for StageCraft AI,
matching the approved Nano Banana target aesthetic:
  - floor_oak.jpg      (1024x1024 blonde pale hinoki / white oak plank texture)
  - wall_plaster.jpg   (1024x512 warm cream lime-plaster micro-texture)
  - shadow_soft.png    (256x256 RGBA Gaussian rounded-rect ambient contact shadow)
  - hero_coffee_cart.glb        (1.50 x 1.18 x 0.72m pale-hinoki fluted espresso bar + props)
  - fixture_display_counter.glb (1.14 x 0.92 x 0.54m pastry/retail counter + glass cloches)
  - fixture_tall_plinth.glb     (0.56 x 1.44 x 0.48m slim 4-tier open shelf + ceramics)
  - fixture_bench.glb           (0.46 x 0.46 x 0.42m slatted pale-oak bench + linen cushion)
  - fixture_plant.glb           (0.36 x 0.82 x 0.36m cream ceramic pot + branching olive tree)

Uses only Python stdlib + numpy + Pillow. Outputs glTF 2.0 binary (.glb) with
bottom-center origin at (0, 0, 0) and front facing +Z.
"""

import io
import json
import math
import struct
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import numpy as np
from PIL import Image, ImageFilter

PROJECT_ROOT = Path(r"C:\SpaceProgram\projects\StageCraftAI")
RAW_TEX_DIR = PROJECT_ROOT / "tools" / "_raw_cc0" / "textures"
OUT_MODELS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "models"
OUT_TEX_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "textures"


# ---------------------------------------------------------------------------
# Procedural Texture Generators
# ---------------------------------------------------------------------------

def generate_hinoki_floor_and_grain() -> bytes:
    """Create bright pale Japanese hinoki / white-oak floor_oak.jpg and return compact grain JPEG bytes."""
    OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
    src = RAW_TEX_DIR / "wood_floor_diff_1k.jpg"
    if src.exists():
        im = Image.open(src).convert("RGB").resize((1024, 1024), Image.Resampling.LANCZOS)
        arr = np.asarray(im, dtype=np.float32) / 255.0
        # Lift luminance and shift toward warm pale blonde hinoki (#DEC6A6 - #C8A981)
        lum = 0.299 * arr[:, :, 0] + 0.587 * arr[:, :, 1] + 0.114 * arr[:, :, 2]
        lum_norm = np.clip((lum - lum.min()) / max(1e-4, lum.max() - lum.min()), 0.0, 1.0)
        # Rich warm sunlit honey white-oak contrast (matching left-window daylight warmth)
        t = 0.40 + lum_norm * 0.60
        out_r = np.clip(t * 224.0 + 4.0, 0, 255)
        out_g = np.clip(t * 182.0 + 2.0, 0, 255)
        out_b = np.clip(t * 130.0, 0, 255)
        floor_arr = np.stack([out_r, out_g, out_b], axis=2).astype(np.uint8)
    else:
        rng = np.random.default_rng(7)
        h, w = 1024, 1024
        y, x = np.mgrid[0:h, 0:w].astype(np.float32)
        plank_h = 128
        plank_id = (y // plank_h).astype(np.int32)
        plank_tone = rng.uniform(0.92, 1.04, size=h // plank_h + 1)[plank_id]
        grain = (
            np.sin(y * 0.45 + np.sin(x * 0.015 + plank_id * 1.7) * 3.0) * 0.03
            + np.sin(y * 1.3 + x * 0.008) * 0.015
        )
        seam = ((y % plank_h) < 2.0).astype(np.float32) * 0.12
        shade = np.clip(plank_tone + grain - seam, 0.72, 1.08)
        floor_arr = np.stack([
            np.clip(shade * 224.0, 0, 255),
            np.clip(shade * 195.0, 0, 255),
            np.clip(shade * 158.0, 0, 255),
        ], axis=2).astype(np.uint8)

    floor_img = Image.fromarray(floor_arr, mode="RGB")
    floor_path = OUT_TEX_DIR / "floor_oak.jpg"
    floor_img.save(floor_path, format="JPEG", quality=92, optimize=True)
    print(f"  OK {floor_path.name} ({floor_path.stat().st_size // 1024} KB)")

    # Generate fine seamless blonde hinoki furniture wood grain texture (512x512)
    rng = np.random.default_rng(19)
    h, w = 512, 512
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    wave = np.sin(xx * 0.03 + np.sin(yy * 0.04) * 1.6) * 0.025
    fine = np.sin(yy * 0.65 + wave * 8.0) * 0.020
    noise = rng.normal(0.0, 0.010, (h, w)).astype(np.float32)
    tone = np.clip(0.95 + wave + fine + noise, 0.84, 1.05)
    grain_arr = np.stack([
        np.clip(tone * 226.0, 0, 255),
        np.clip(tone * 190.0, 0, 255),
        np.clip(tone * 144.0, 0, 255),
    ], axis=2).astype(np.uint8)
    buf = io.BytesIO()
    Image.fromarray(grain_arr, mode="RGB").save(buf, format="JPEG", quality=88, optimize=True)
    return buf.getvalue()


def generate_warm_plaster():
    """Soft warm cream lime-plaster wall texture (#F2ECE0 with organic trowel micro-variation)."""
    OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(42)
    h, w = 512, 1024
    base = np.full((h, w, 3), [243.0, 236.0, 224.0], dtype=np.float32)
    c1 = rng.normal(0.0, 1.0, (h // 32, w // 32)).astype(np.float32)
    c1_img = Image.fromarray(np.clip((c1 * 0.14 + 0.5) * 255, 0, 255).astype(np.uint8)).resize(
        (w, h), Image.Resampling.BICUBIC
    )
    c2 = rng.normal(0.0, 1.0, (h // 6, w // 6)).astype(np.float32)
    c2_img = Image.fromarray(np.clip((c2 * 0.10 + 0.5) * 255, 0, 255).astype(np.uint8)).resize(
        (w, h), Image.Resampling.BILINEAR
    )
    n1 = (np.asarray(c1_img, dtype=np.float32) / 255.0 - 0.5) * 14.0
    n2 = (np.asarray(c2_img, dtype=np.float32) / 255.0 - 0.5) * 5.0
    plaster = base + (n1 + n2)[:, :, None]
    # Bake subtle wall-to-floor ambient occlusion gradient along bottom 16%
    grad = np.ones((h,), dtype=np.float32)
    ao_rows = int(h * 0.16)
    grad[h - ao_rows:] = np.linspace(1.0, 0.84, ao_rows, dtype=np.float32)
    plaster *= grad[:, None, None]
    out_arr = np.clip(plaster, 0, 255).astype(np.uint8)
    out_path = OUT_TEX_DIR / "wall_plaster.jpg"
    Image.fromarray(out_arr, mode="RGB").save(out_path, format="JPEG", quality=92, optimize=True)
    print(f"  OK {out_path.name} ({out_path.stat().st_size // 1024} KB)")


def generate_soft_shadow_png():
    """256x256 RGBA Gaussian-blurred rounded-rectangle AO contact shadow with guaranteed zero-alpha border."""
    OUT_TEX_DIR.mkdir(parents=True, exist_ok=True)
    size = 256
    pad = 44
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    cx, cy = size * 0.5, size * 0.5
    hx, hy = cx - pad, cy - pad
    r = 32.0
    qx = np.maximum(np.abs(xx - cx) - (hx - r), 0.0)
    qy = np.maximum(np.abs(yy - cy) - (hy - r), 0.0)
    sdf = np.sqrt(qx * qx + qy * qy) - r
    inner = np.clip(1.0 - np.maximum(sdf, 0.0) / 14.0, 0.0, 1.0)
    mask = Image.fromarray((inner * 255.0).astype(np.uint8), mode="L")
    mask = mask.filter(ImageFilter.GaussianBlur(radius=22))
    alpha = (np.asarray(mask, dtype=np.float32) * 0.50).clip(0, 255)
    # Explicitly fade outer 16px border to exact 0 so box sides never show a seam
    edge_dist = np.minimum(np.minimum(xx, size - 1 - xx), np.minimum(yy, size - 1 - yy))
    border_fade = np.clip((edge_dist - 4.0) / 16.0, 0.0, 1.0)
    alpha = (alpha * border_fade).astype(np.uint8)
    rgba = np.zeros((size, size, 4), dtype=np.uint8)
    rgba[:, :, 0] = 16
    rgba[:, :, 1] = 11
    rgba[:, :, 2] = 7
    rgba[:, :, 3] = alpha
    out_path = OUT_TEX_DIR / "shadow_soft.png"
    Image.fromarray(rgba, mode="RGBA").save(out_path, format="PNG", optimize=True)
    print(f"  OK {out_path.name} ({out_path.stat().st_size // 1024} KB)")


def enhance_signage_contrast():
    """Idempotently darken KISSA CRAFT lettering to crisp espresso charcoal while keeping cream plaster clean."""
    sign_path = OUT_TEX_DIR / "booth_signage.jpg"
    backup_path = RAW_TEX_DIR / "booth_signage_orig.jpg"
    if not sign_path.exists():
        print("  SKIP booth_signage.jpg (not found)")
        return
    if not backup_path.exists():
        backup_path.parent.mkdir(parents=True, exist_ok=True)
        backup_path.write_bytes(sign_path.read_bytes())
    im = Image.open(backup_path).convert("RGB")
    arr = np.asarray(im, dtype=np.float32)
    lum = 0.299 * arr[:, :, 0] + 0.587 * arr[:, :, 1] + 0.114 * arr[:, :, 2]
    # Darken ink pixels (lum < 210) sharply to espresso charcoal (#2A2521) without touching cream plaster background
    ink_strength = np.clip((212.0 - lum) / 55.0, 0.0, 1.0)
    ink_rgb = np.array([42.0, 37.0, 33.0], dtype=np.float32)
    bg_rgb = np.array([237.0, 229.0, 215.0], dtype=np.float32)
    # Blend original slightly darker cream where background, crisp dark charcoal where text/emblem
    blended = arr * (1.0 - ink_strength[:, :, None]) + ink_rgb * ink_strength[:, :, None]
    # Thicken ultra-fine serif strokes slightly with MinFilter(3) so lettering stays bold after 3D mipmapping
    blended_img = Image.fromarray(np.clip(blended, 0, 255).astype(np.uint8), mode="RGB")
    thickened = blended_img.filter(ImageFilter.MinFilter(3))
    out_arr = np.asarray(thickened, dtype=np.float32)
    # Restore clean cream plaster background pixels without touching thickened dark ink
    bg_mask = np.clip((lum - 215.0) / 30.0, 0.0, 1.0)[:, :, None] * 0.25
    out_arr = np.clip(out_arr * (1.0 - bg_mask) + bg_rgb * bg_mask, 0, 255).astype(np.uint8)
    out_img = Image.fromarray(out_arr, mode="RGB")
    out_img.save(sign_path, format="JPEG", quality=94, optimize=True)
    print(f"  OK {sign_path.name} contrast enhanced ({sign_path.stat().st_size // 1024} KB)")


# ---------------------------------------------------------------------------
# Minimal glTF 2.0 Binary (.glb) Geometry Builder
# ---------------------------------------------------------------------------

class MeshBucket:
    def __init__(self):
        self.pos: List[Tuple[float, float, float]] = []
        self.nor: List[Tuple[float, float, float]] = []
        self.uv: List[Tuple[float, float]] = []
        self.idx: List[int] = []

    def add_quad(self, p0, p1, p2, p3, n, u0=(0, 0), u1=(1, 0), u2=(1, 1), u3=(0, 1)):
        base = len(self.pos)
        self.pos.extend([p0, p1, p2, p3])
        self.nor.extend([n, n, n, n])
        self.uv.extend([u0, u1, u2, u3])
        self.idx.extend([base, base + 1, base + 2, base, base + 2, base + 3])

    def add_tri(self, p0, p1, p2, n=None, u0=(0, 0), u1=(1, 0), u2=(0.5, 1)):
        if n is None:
            a = np.array(p1, dtype=np.float64) - np.array(p0, dtype=np.float64)
            b = np.array(p2, dtype=np.float64) - np.array(p0, dtype=np.float64)
            c = np.cross(a, b)
            ln = np.linalg.norm(c)
            n = tuple((c / ln).tolist()) if ln > 1e-8 else (0.0, 1.0, 0.0)
        base = len(self.pos)
        self.pos.extend([p0, p1, p2])
        self.nor.extend([n, n, n])
        self.uv.extend([u0, u1, u2])
        self.idx.extend([base, base + 1, base + 2])


class GlbModelBuilder:
    def __init__(self, materials: List[dict], textures_jpeg: Optional[List[bytes]] = None):
        self.materials = materials
        self.textures_jpeg = textures_jpeg or []
        self.buckets: Dict[int, MeshBucket] = {}

    def _bucket(self, mat_idx: int) -> MeshBucket:
        if mat_idx not in self.buckets:
            self.buckets[mat_idx] = MeshBucket()
        return self.buckets[mat_idx]

    def add_box(self, mat: int, cx: float, cy: float, cz: float, sx: float, sy: float, sz: float, uv_scale: float = 1.0):
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        x0, x1 = cx - hx, cx + hx
        y0, y1 = cy - hy, cy + hy
        z0, z1 = cz - hz, cz + hz
        b = self._bucket(mat)
        ux, uy, uz = sx * uv_scale, sy * uv_scale, sz * uv_scale
        # +Z front
        b.add_quad((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1), (0, 0, 1), (0, 0), (ux, 0), (ux, uy), (0, uy))
        # -Z back
        b.add_quad((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (0, 0, -1), (0, 0), (ux, 0), (ux, uy), (0, uy))
        # +X right
        b.add_quad((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (1, 0, 0), (0, 0), (uz, 0), (uz, uy), (0, uy))
        # -X left
        b.add_quad((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0), (-1, 0, 0), (0, 0), (uz, 0), (uz, uy), (0, uy))
        # +Y top
        b.add_quad((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0), (0, 1, 0), (0, 0), (ux, 0), (ux, uz), (0, uz))
        # -Y bottom
        b.add_quad((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1), (0, -1, 0), (0, 0), (ux, 0), (ux, uz), (0, uz))

    def add_cylinder(
        self,
        mat: int,
        cx: float,
        y0: float,
        cz: float,
        r_bot: float,
        r_top: float,
        height: float,
        segs: int = 16,
        cap_top: bool = True,
        cap_bot: bool = True,
    ):
        b = self._bucket(mat)
        y1 = y0 + height
        for i in range(segs):
            a0 = 2.0 * math.pi * i / segs
            a1 = 2.0 * math.pi * (i + 1) / segs
            c0, s0 = math.cos(a0), math.sin(a0)
            c1, s1 = math.cos(a1), math.sin(a1)
            p0 = (cx + r_bot * c0, y0, cz + r_bot * s0)
            p1 = (cx + r_bot * c1, y0, cz + r_bot * s1)
            p2 = (cx + r_top * c1, y1, cz + r_top * s1)
            p3 = (cx + r_top * c0, y1, cz + r_top * s0)
            # Outward radial normal with slight slope
            nx = math.cos((a0 + a1) * 0.5)
            nz = math.sin((a0 + a1) * 0.5)
            ny = (r_bot - r_top) / max(1e-4, height)
            ln = math.sqrt(nx * nx + ny * ny + nz * nz)
            n = (nx / ln, ny / ln, nz / ln)
            # CCW outward winding in right-handed Y-up: p0 -> p3 -> p2 -> p1
            b.add_quad(p0, p3, p2, p1, n, (i / segs, 0), (i / segs, 1), ((i + 1) / segs, 1), ((i + 1) / segs, 0))
            if cap_top and r_top > 1e-4:
                b.add_tri((cx, y1, cz), p2, p3, (0, 1, 0))
            if cap_bot and r_bot > 1e-4:
                b.add_tri((cx, y0, cz), p0, p1, (0, -1, 0))

    def add_dome(
        self,
        mat: int,
        cx: float,
        y0: float,
        cz: float,
        radius: float,
        height: float,
        segs: int = 18,
        rings: int = 7,
    ):
        """Hemispherical/cloche dome resting at y0 rising to y0 + height."""
        b = self._bucket(mat)
        for r_i in range(rings):
            t0 = (math.pi * 0.5) * r_i / rings
            t1 = (math.pi * 0.5) * (r_i + 1) / rings
            cr0, sr0 = math.cos(t0), math.sin(t0)
            cr1, sr1 = math.cos(t1), math.sin(t1)
            for s_i in range(segs):
                a0 = 2.0 * math.pi * s_i / segs
                a1 = 2.0 * math.pi * (s_i + 1) / segs
                ca0, sa0 = math.cos(a0), math.sin(a0)
                ca1, sa1 = math.cos(a1), math.sin(a1)
                p0 = (cx + radius * cr0 * ca0, y0 + height * sr0, cz + radius * cr0 * sa0)
                p1 = (cx + radius * cr0 * ca1, y0 + height * sr0, cz + radius * cr0 * sa1)
                p2 = (cx + radius * cr1 * ca1, y0 + height * sr1, cz + radius * cr1 * sa1)
                p3 = (cx + radius * cr1 * ca0, y0 + height * sr1, cz + radius * cr1 * sa0)
                am = (a0 + a1) * 0.5
                tm = (t0 + t1) * 0.5
                n = (math.cos(tm) * math.cos(am), math.sin(tm), math.cos(tm) * math.sin(am))
                b.add_quad(p0, p3, p2, p1, n)

    def add_branch_segment(self, mat: int, p0: Tuple[float, float, float], p1: Tuple[float, float, float], r0: float, r1: float, segs: int = 7):
        """Oriented tapered cylinder connecting 3D points p0 -> p1."""
        v0 = np.array(p0, dtype=np.float64)
        v1 = np.array(p1, dtype=np.float64)
        axis = v1 - v0
        length = float(np.linalg.norm(axis))
        if length < 1e-4:
            return
        up = axis / length
        ref = np.array([0.0, 0.0, 1.0]) if abs(up[2]) < 0.9 else np.array([1.0, 0.0, 0.0])
        u = np.cross(ref, up)
        u /= np.linalg.norm(u)
        w = np.cross(up, u)
        b = self._bucket(mat)
        for i in range(segs):
            a0 = 2.0 * math.pi * i / segs
            a1 = 2.0 * math.pi * (i + 1) / segs
            d0 = u * math.cos(a0) + w * math.sin(a0)
            d1 = u * math.cos(a1) + w * math.sin(a1)
            q0 = tuple((v0 + d0 * r0).tolist())
            q1 = tuple((v0 + d1 * r0).tolist())
            q2 = tuple((v1 + d1 * r1).tolist())
            q3 = tuple((v1 + d0 * r1).tolist())
            nm = (d0 + d1) * 0.5
            nm /= np.linalg.norm(nm)
            b.add_quad(q0, q3, q2, q1, tuple(nm.tolist()))

    def add_leaf_diamond(self, mat: int, center: Tuple[float, float, float], direction: np.ndarray, length: float, width: float, tilt: float):
        """Double-sided crisp elongated olive leaf diamond."""
        c = np.array(center, dtype=np.float64)
        d = direction / max(1e-6, np.linalg.norm(direction))
        ref = np.array([0.0, 1.0, 0.0]) if abs(d[1]) < 0.9 else np.array([1.0, 0.0, 0.0])
        side = np.cross(d, ref)
        side /= max(1e-6, np.linalg.norm(side))
        up = np.cross(side, d)
        # Rotate side slightly around axis d for natural variation
        ct, st = math.cos(tilt), math.sin(tilt)
        s_rot = side * ct + up * st
        n_rot = np.cross(d, s_rot)
        n_rot /= max(1e-6, np.linalg.norm(n_rot))

        tip = c + d * length
        base = c
        left = c + d * (length * 0.42) - s_rot * (width * 0.5)
        right = c + d * (length * 0.42) + s_rot * (width * 0.5)
        b = self._bucket(mat)
        b.add_quad(
            tuple(base.tolist()),
            tuple(right.tolist()),
            tuple(tip.tolist()),
            tuple(left.tolist()),
            tuple(n_rot.tolist()),
        )

    def build_glb(self, out_path: Path) -> dict:
        bin_buf = bytearray()
        buffer_views = []
        accessors = []
        images = []
        textures = []

        def align4():
            while len(bin_buf) % 4 != 0:
                bin_buf.append(0)

        def push_bytes(data: bytes, target: Optional[int] = None) -> int:
            align4()
            offset = len(bin_buf)
            bin_buf.extend(data)
            bv = {"buffer": 0, "byteOffset": offset, "byteLength": len(data)}
            if target is not None:
                bv["target"] = target
            buffer_views.append(bv)
            return len(buffer_views) - 1

        # Embed any textures first
        for tex_bytes in self.textures_jpeg:
            bv_idx = push_bytes(tex_bytes)
            images.append({"bufferView": bv_idx, "mimeType": "image/jpeg"})
            textures.append({"source": len(images) - 1, "sampler": 0})

        primitives = []
        all_min = np.array([1e9, 1e9, 1e9], dtype=np.float64)
        all_max = np.array([-1e9, -1e9, -1e9], dtype=np.float64)

        for mat_idx in sorted(self.buckets.keys()):
            b = self.buckets[mat_idx]
            if not b.idx:
                continue
            pos_arr = np.array(b.pos, dtype=np.float32)
            nor_arr = np.array(b.nor, dtype=np.float32)
            uv_arr = np.array(b.uv, dtype=np.float32)
            idx_arr = np.array(b.idx, dtype=np.uint32)

            pmin = pos_arr.min(axis=0).astype(np.float64)
            pmax = pos_arr.max(axis=0).astype(np.float64)
            all_min = np.minimum(all_min, pmin)
            all_max = np.maximum(all_max, pmax)

            bv_pos = push_bytes(pos_arr.tobytes(), 34962)
            bv_nor = push_bytes(nor_arr.tobytes(), 34962)
            bv_uv = push_bytes(uv_arr.tobytes(), 34962)
            bv_idx = push_bytes(idx_arr.tobytes(), 34963)

            acc_pos = len(accessors)
            accessors.append({
                "bufferView": bv_pos,
                "componentType": 5126,
                "count": len(pos_arr),
                "type": "VEC3",
                "min": [round(float(v), 5) for v in pmin],
                "max": [round(float(v), 5) for v in pmax],
            })
            acc_nor = len(accessors)
            accessors.append({
                "bufferView": bv_nor,
                "componentType": 5126,
                "count": len(nor_arr),
                "type": "VEC3",
            })
            acc_uv = len(accessors)
            accessors.append({
                "bufferView": bv_uv,
                "componentType": 5126,
                "count": len(uv_arr),
                "type": "VEC2",
            })
            acc_idx = len(accessors)
            accessors.append({
                "bufferView": bv_idx,
                "componentType": 5125,
                "count": len(idx_arr),
                "type": "SCALAR",
            })

            primitives.append({
                "attributes": {
                    "POSITION": acc_pos,
                    "NORMAL": acc_nor,
                    "TEXCOORD_0": acc_uv,
                },
                "indices": acc_idx,
                "material": mat_idx,
            })

        cx = float((all_min[0] + all_max[0]) * 0.5)
        min_y = float(all_min[1])
        cz = float((all_min[2] + all_max[2]) * 0.5)
        size = (all_max - all_min).round(4).tolist()

        gltf = {
            "asset": {"version": "2.0", "generator": "StageCraftAI Kyoto Hinoki Builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [
                {"name": "NormalizedRoot", "translation": [round(-cx, 5), round(-min_y, 5), round(-cz, 5)], "mesh": 0}
            ],
            "meshes": [{"name": out_path.stem, "primitives": primitives}],
            "materials": self.materials,
            "accessors": accessors,
            "bufferViews": buffer_views,
            "buffers": [{"byteLength": len(bin_buf)}],
        }
        if textures:
            gltf["samplers"] = [{"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497}]
            gltf["images"] = images
            gltf["textures"] = textures

        json_raw = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
        while len(json_raw) % 4 != 0:
            json_raw += b" "
        while len(bin_buf) % 4 != 0:
            bin_buf.append(0)

        total_len = 12 + 8 + len(json_raw) + 8 + len(bin_buf)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        with out_path.open("wb") as f:
            f.write(struct.pack("<III", 0x46546C67, 2, total_len))
            f.write(struct.pack("<II", len(json_raw), 0x4E4F534A))
            f.write(json_raw)
            f.write(struct.pack("<II", len(bin_buf), 0x004E4942))
            f.write(bin_buf)

        return {
            "file": out_path.name,
            "bytes": out_path.stat().st_size,
            "normalized_size_m": size,
            "primitives": len(primitives),
        }


# ---------------------------------------------------------------------------
# Shared Kyoto Hinoki Material Palette (Index Map)
# ---------------------------------------------------------------------------

MAT_HINOKI = 0       # Pale blonde hinoki textured wood
MAT_OAK_ACCENT = 1   # Slightly warmer honey-oak for flutes/shelves
MAT_DARK_OAK = 2     # Recessed toe-kick / coffee stems / soil trim
MAT_CREAM_STONE = 3  # Matte cream marble/limestone countertop
MAT_BRASS = 4        # Soft brushed champagne brass
MAT_CHARCOAL = 5     # Matte espresso machine / kettle charcoal metal
MAT_STEEL = 6        # Brushed steel drip tray / portafilters
MAT_PORCELAIN = 7    # Warm white ceramic cups / vases / pot
MAT_LINEN = 8        # Warm off-white linen cushion / coffee bag
MAT_KRAFT = 9        # Kraft coffee bag / pastry golden-tan
MAT_LED_WARM = 10    # Warm indirect emissive LED strip
MAT_GLASS = 11       # Translucent pastry cloche glass dome
MAT_OLIVE_1 = 12     # Soft muted sage-olive leaf shade 1
MAT_OLIVE_2 = 13     # Medium muted olive leaf shade 2
MAT_OLIVE_3 = 14     # Deep muted olive leaf shade 3
MAT_SOIL = 15        # Dark espresso potting soil


def make_materials() -> List[dict]:
    return [
        # 0 MAT_HINOKI (uses texture 0)
        {
            "name": "HinokiWood",
            "pbrMetallicRoughness": {
                "baseColorTexture": {"index": 0},
                "baseColorFactor": [1.0, 0.99, 0.96, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.62,
            },
        },
        # 1 MAT_OAK_ACCENT (uses texture 0 tinted warmer honey-oak for depth on flutes/shelves)
        {
            "name": "WarmOakAccent",
            "pbrMetallicRoughness": {
                "baseColorTexture": {"index": 0},
                "baseColorFactor": [0.84, 0.72, 0.56, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.58,
            },
        },
        # 2 MAT_DARK_OAK
        {
            "name": "DarkOakTrim",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.34, 0.25, 0.18, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.72,
            },
        },
        # 3 MAT_CREAM_STONE
        {
            "name": "CreamStoneTop",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.95, 0.92, 0.87, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.42,
            },
        },
        # 4 MAT_BRASS
        {
            "name": "ChampagneBrass",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.84, 0.72, 0.48, 1.0],
                "metallicFactor": 0.78,
                "roughnessFactor": 0.30,
            },
        },
        # 5 MAT_CHARCOAL
        {
            "name": "EspressoCharcoal",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.16, 0.16, 0.18, 1.0],
                "metallicFactor": 0.38,
                "roughnessFactor": 0.36,
            },
        },
        # 6 MAT_STEEL
        {
            "name": "BrushedSteel",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.78, 0.79, 0.80, 1.0],
                "metallicFactor": 0.85,
                "roughnessFactor": 0.28,
            },
        },
        # 7 MAT_PORCELAIN
        {
            "name": "CreamPorcelain",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.94, 0.91, 0.86, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.32,
            },
        },
        # 8 MAT_LINEN
        {
            "name": "WarmLinen",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.90, 0.86, 0.79, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.88,
            },
        },
        # 9 MAT_KRAFT
        {
            "name": "KraftPastry",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.72, 0.55, 0.36, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.72,
            },
        },
        # 10 MAT_LED_WARM
        {
            "name": "WarmLedCove",
            "emissiveFactor": [1.0, 0.90, 0.68],
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 0.94, 0.78, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.2,
            },
        },
        # 11 MAT_GLASS
        {
            "name": "ClocheGlass",
            "alphaMode": "BLEND",
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.92, 0.96, 0.98, 0.28],
                "metallicFactor": 0.05,
                "roughnessFactor": 0.08,
            },
        },
        # 12..14 Olive tree leaves (3 harmonious muted sage-olive tones)
        {
            "name": "OliveLeafLight",
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.46, 0.52, 0.36, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.76,
            },
        },
        {
            "name": "OliveLeafMid",
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.35, 0.42, 0.28, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.78,
            },
        },
        {
            "name": "OliveLeafDark",
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.26, 0.33, 0.21, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.80,
            },
        },
        # 15 MAT_SOIL
        {
            "name": "DarkSoil",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.20, 0.16, 0.13, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.95,
            },
        },
    ]


# ---------------------------------------------------------------------------
# 5 Bespoke Kyoto Specialty Coffee Fixtures
# ---------------------------------------------------------------------------

def build_hero_espresso_bar(grain_jpg: bytes) -> dict:
    m = GlbModelBuilder(make_materials(), [grain_jpg])
    w, d, h = 1.48, 0.70, 0.82

    # Recessed dark-oak toe-kick
    m.add_box(MAT_DARK_OAK, 0, 0.04, 0, w - 0.10, 0.08, d - 0.10)
    # Warm LED indirect floor-wash strip tucked under front overhang
    m.add_box(MAT_LED_WARM, 0, 0.075, d * 0.5 - 0.04, w - 0.14, 0.018, 0.020)

    # Main pale-hinoki counter cabinet
    m.add_box(MAT_HINOKI, 0, 0.08 + (h - 0.13) * 0.5, 0, w - 0.04, h - 0.13, d - 0.04, uv_scale=0.9)

    # Subtle vertical hinoki flute ribs across the front face (26 delicate slats)
    n_flutes = 26
    span = w - 0.12
    for i in range(n_flutes):
        fx = -span * 0.5 + span * (i / (n_flutes - 1))
        m.add_box(MAT_OAK_ACCENT, fx, 0.08 + (h - 0.13) * 0.5, d * 0.5 - 0.014, 0.028, h - 0.15, 0.018)

    # Chamfered thick pale-hinoki / cream-stone countertop + slim brass inlay trim
    m.add_box(MAT_BRASS, 0, h - 0.052, 0, w + 0.005, 0.012, d + 0.005)
    m.add_box(MAT_HINOKI, 0, h - 0.022, 0, w + 0.02, 0.044, d + 0.02, uv_scale=0.8)
    m.add_box(MAT_CREAM_STONE, 0, h + 0.004, 0.02, w - 0.06, 0.014, d - 0.08)

    top_y = h + 0.011

    # Dual-group specialty espresso machine (center-left)
    ex, ez = 0.02, -0.02
    # Base & side panels
    m.add_box(MAT_CHARCOAL, ex, top_y + 0.16, ez, 0.54, 0.30, 0.38)
    m.add_box(MAT_OAK_ACCENT, ex - 0.275, top_y + 0.155, ez, 0.022, 0.26, 0.34)
    m.add_box(MAT_OAK_ACCENT, ex + 0.275, top_y + 0.155, ez, 0.022, 0.26, 0.34)
    # Brushed steel front fascia & drip tray
    m.add_box(MAT_STEEL, ex, top_y + 0.025, ez + 0.20, 0.50, 0.05, 0.12)
    m.add_box(MAT_STEEL, ex, top_y + 0.22, ez + 0.195, 0.48, 0.12, 0.02)
    # Two group heads & wooden-handled portafilters
    for gx in (-0.12, 0.12):
        m.add_cylinder(MAT_STEEL, ex + gx, top_y + 0.14, ez + 0.22, 0.036, 0.038, 0.065, segs=12)
        m.add_branch_segment(MAT_DARK_OAK, (ex + gx, top_y + 0.155, ez + 0.24), (ex + gx, top_y + 0.145, ez + 0.34), 0.012, 0.015, segs=8)
        # Espresso cup on drip tray
        m.add_cylinder(MAT_PORCELAIN, ex + gx, top_y + 0.05, ez + 0.22, 0.020, 0.024, 0.044, segs=12)
    # Top cup rail & 4 neatly stacked porcelain cups
    m.add_box(MAT_BRASS, ex, top_y + 0.335, ez + 0.15, 0.50, 0.008, 0.008)
    m.add_box(MAT_BRASS, ex - 0.25, top_y + 0.335, ez, 0.008, 0.008, 0.30)
    m.add_box(MAT_BRASS, ex + 0.25, top_y + 0.335, ez, 0.008, 0.008, 0.30)
    for ci, cx_off in enumerate((-0.17, -0.06, 0.05, 0.16)):
        m.add_cylinder(MAT_PORCELAIN, ex + cx_off, top_y + 0.31, ez - 0.03 + (ci % 2) * 0.06, 0.026, 0.032, 0.052, segs=12)

    # Coffee grinder on the left
    grx, grz = -0.45, -0.02
    m.add_box(MAT_CHARCOAL, grx, top_y + 0.11, grz, 0.14, 0.22, 0.20)
    m.add_cylinder(MAT_STEEL, grx, top_y + 0.22, grz, 0.048, 0.052, 0.03, segs=14)
    m.add_cylinder(MAT_DARK_OAK, grx, top_y + 0.25, grz, 0.052, 0.068, 0.11, segs=14)
    m.add_cylinder(MAT_CHARCOAL, grx, top_y + 0.36, grz, 0.070, 0.070, 0.015, segs=14)

    # Pour-over station on the right (slim oak tray, carafe, dripper, gooseneck kettle)
    m.add_box(MAT_OAK_ACCENT, 0.48, top_y + 0.008, 0.04, 0.36, 0.016, 0.28)
    m.add_cylinder(MAT_CHARCOAL, 0.56, top_y + 0.016, -0.01, 0.052, 0.040, 0.13, segs=14)
    m.add_branch_segment(MAT_CHARCOAL, (0.52, top_y + 0.04, 0.02), (0.45, top_y + 0.13, 0.05), 0.008, 0.006, segs=7)
    m.add_cylinder(MAT_PORCELAIN, 0.41, top_y + 0.016, 0.07, 0.038, 0.030, 0.09, segs=14)
    m.add_cylinder(MAT_PORCELAIN, 0.41, top_y + 0.106, 0.07, 0.018, 0.048, 0.055, segs=14)
    # 2 tasting cups
    m.add_cylinder(MAT_PORCELAIN, 0.37, top_y + 0.016, -0.04, 0.022, 0.026, 0.048, segs=12)
    m.add_cylinder(MAT_PORCELAIN, 0.45, top_y + 0.016, -0.05, 0.022, 0.026, 0.048, segs=12)

    return m.build_glb(OUT_MODELS_DIR / "hero_coffee_cart.glb")


def build_display_counter(grain_jpg: bytes) -> dict:
    m = GlbModelBuilder(make_materials(), [grain_jpg])
    w, d, h = 1.14, 0.52, 0.72

    # Recessed toe-kick + warm under-glow
    m.add_box(MAT_DARK_OAK, 0, 0.035, 0, w - 0.10, 0.07, d - 0.10)
    m.add_box(MAT_LED_WARM, 0, 0.068, d * 0.5 - 0.035, w - 0.14, 0.016, 0.018)

    # Pale-hinoki solid rear panel, sides, and middle open shelf
    m.add_box(MAT_HINOKI, 0, 0.07 + (h - 0.11) * 0.5, -d * 0.5 + 0.03, w - 0.02, h - 0.11, 0.06, uv_scale=0.9)
    m.add_box(MAT_HINOKI, -w * 0.5 + 0.03, 0.07 + (h - 0.11) * 0.5, 0, 0.05, h - 0.11, d - 0.02, uv_scale=0.9)
    m.add_box(MAT_HINOKI, w * 0.5 - 0.03, 0.07 + (h - 0.11) * 0.5, 0, 0.05, h - 0.11, d - 0.02, uv_scale=0.9)
    m.add_box(MAT_HINOKI, 0, 0.07 + (h - 0.11) * 0.5, 0, 0.035, h - 0.11, d - 0.04, uv_scale=0.9)
    m.add_box(MAT_HINOKI, 0, 0.09, 0, w - 0.04, 0.04, d - 0.03, uv_scale=0.9)
    m.add_box(MAT_OAK_ACCENT, 0, 0.39, 0.01, w - 0.06, 0.032, d - 0.05, uv_scale=0.9)
    # Warm LED under middle shelf
    m.add_box(MAT_LED_WARM, 0, 0.368, d * 0.5 - 0.06, w - 0.14, 0.010, 0.014)

    # Lower cubby stock: neat ceramic canisters & kraft coffee bags
    for bx in (-0.36, -0.22, 0.18, 0.32, 0.44):
        m.add_box(MAT_KRAFT, bx, 0.495, 0.04, 0.085, 0.16, 0.065)
    for cx_off in (-0.38, -0.24, -0.10, 0.22, 0.38):
        m.add_cylinder(MAT_PORCELAIN, cx_off, 0.11, 0.04, 0.045, 0.045, 0.13, segs=12)

    # Countertop slab with subtle brass inlay
    m.add_box(MAT_BRASS, 0, h - 0.044, 0, w + 0.004, 0.010, d + 0.004)
    m.add_box(MAT_HINOKI, 0, h - 0.019, 0, w + 0.02, 0.038, d + 0.02, uv_scale=0.8)

    top_y = h

    # 2 translucent glass pastry cloche domes on pale-oak stands with golden pastries inside
    for dx in (-0.30, 0.02):
        m.add_cylinder(MAT_OAK_ACCENT, dx, top_y, 0.02, 0.125, 0.125, 0.018, segs=18)
        # Golden pastry mound inside
        m.add_cylinder(MAT_KRAFT, dx - 0.03, top_y + 0.018, 0.02, 0.048, 0.038, 0.042, segs=12)
        m.add_cylinder(MAT_KRAFT, dx + 0.04, top_y + 0.018, 0.04, 0.036, 0.028, 0.036, segs=12)
        # Translucent glass dome + tiny brass finial knob
        m.add_dome(MAT_GLASS, dx, top_y + 0.018, 0.02, 0.118, 0.145, segs=18, rings=6)
        m.add_cylinder(MAT_BRASS, dx, top_y + 0.163, 0.02, 0.012, 0.014, 0.022, segs=10)

    # Slim brass display tray with 3 minimalist linen/kraft coffee bags on right
    m.add_box(MAT_BRASS, 0.36, top_y + 0.006, 0.02, 0.30, 0.012, 0.28)
    m.add_box(MAT_LINEN, 0.29, top_y + 0.095, -0.02, 0.075, 0.165, 0.060)
    m.add_box(MAT_KRAFT, 0.37, top_y + 0.090, 0.03, 0.075, 0.155, 0.060)
    m.add_box(MAT_LINEN, 0.45, top_y + 0.082, -0.01, 0.072, 0.140, 0.058)

    return m.build_glb(OUT_MODELS_DIR / "fixture_display_counter.glb")


def build_tall_shelf(grain_jpg: bytes) -> dict:
    m = GlbModelBuilder(make_materials(), [grain_jpg])
    w, d, h = 0.54, 0.42, 1.42

    # 4 slim corner posts (pale-hinoki framed with subtle brass foot caps)
    post = 0.030
    for sx in (-1, 1):
        for sz in (-1, 1):
            px = sx * (w * 0.5 - post * 0.5)
            pz = sz * (d * 0.5 - post * 0.5)
            m.add_box(MAT_BRASS, px, 0.03, pz, post + 0.004, 0.06, post + 0.004)
            m.add_box(MAT_HINOKI, px, h * 0.5 + 0.03, pz, post, h - 0.06, post)

    # Low closed base cabinet drawer
    m.add_box(MAT_HINOKI, 0, 0.20, 0, w - 0.03, 0.28, d - 0.03, uv_scale=1.0)
    m.add_box(MAT_BRASS, 0, 0.24, d * 0.5 - 0.01, 0.10, 0.012, 0.016)

    # 3 airy open upper shelves + top cap
    shelf_ys = [0.68, 1.02, 1.38]
    for sy in shelf_ys:
        m.add_box(MAT_HINOKI, 0, sy, 0, w - 0.02, 0.026, d - 0.02, uv_scale=1.0)

    # Neatly curated ceramics, mugs & coffee tins on each open shelf
    # Shelf 1 (y = 0.693)
    m.add_cylinder(MAT_PORCELAIN, -0.13, 0.693, 0.02, 0.055, 0.042, 0.16, segs=14)
    m.add_box(MAT_KRAFT, 0.03, 0.693 + 0.085, 0.01, 0.085, 0.17, 0.068)
    m.add_box(MAT_LINEN, 0.14, 0.693 + 0.075, 0.02, 0.080, 0.15, 0.065)

    # Shelf 2 (y = 1.033)
    for mx in (-0.14, -0.05, 0.04):
        m.add_cylinder(MAT_PORCELAIN, mx, 1.033, 0.03, 0.028, 0.032, 0.072, segs=12)
    m.add_cylinder(MAT_DARK_OAK, 0.15, 1.033, 0.0, 0.044, 0.044, 0.13, segs=12)

    # Top shelf (y = 1.393)
    m.add_cylinder(MAT_PORCELAIN, -0.10, 1.393, 0.0, 0.048, 0.034, 0.15, segs=14)
    m.add_box(MAT_LINEN, 0.08, 1.393 + 0.065, 0.01, 0.12, 0.13, 0.08)

    return m.build_glb(OUT_MODELS_DIR / "fixture_tall_plinth.glb")


def build_bench(grain_jpg: bytes) -> dict:
    m = GlbModelBuilder(make_materials(), [grain_jpg])
    w, d, h = 0.48, 0.40, 0.43

    # Tapered minimalist pale-hinoki legs
    for sx in (-1, 1):
        for sz in (-1, 1):
            m.add_box(MAT_OAK_ACCENT, sx * (w * 0.5 - 0.05), (h - 0.07) * 0.5, sz * (d * 0.5 - 0.05), 0.038, h - 0.07, 0.038)
        m.add_box(MAT_OAK_ACCENT, sx * (w * 0.5 - 0.05), 0.12, 0, 0.026, 0.026, d - 0.12)
    m.add_box(MAT_OAK_ACCENT, 0, 0.12, 0, w - 0.10, 0.026, 0.026)

    # Solid pale-hinoki seat frame
    m.add_box(MAT_HINOKI, 0, h - 0.055, 0, w, 0.042, d, uv_scale=1.0)
    # Soft off-white linen cushion pad
    m.add_box(MAT_LINEN, 0, h - 0.012, 0, w - 0.03, 0.046, d - 0.03)

    return m.build_glb(OUT_MODELS_DIR / "fixture_bench.glb")


def build_olive_tree(grain_jpg: bytes) -> dict:
    m = GlbModelBuilder(make_materials(), [grain_jpg])
    rng = np.random.default_rng(123)

    # Sleek matte cream ceramic pot (compact footprint to leave generous space beside bench)
    m.add_cylinder(MAT_PORCELAIN, 0, 0.0, 0, 0.095, 0.118, 0.22, segs=20)
    m.add_cylinder(MAT_PORCELAIN, 0, 0.22, 0, 0.118, 0.106, 0.045, segs=20)
    m.add_cylinder(MAT_SOIL, 0, 0.250, 0, 0.098, 0.098, 0.014, segs=18)

    # Slender branching olive trunk
    trunk_pts = [
        (0.0, 0.29, 0.0),
        (0.012, 0.41, -0.008),
        (-0.006, 0.53, 0.010),
        (0.004, 0.62, 0.002),
    ]
    for i in range(len(trunk_pts) - 1):
        r0 = 0.018 - i * 0.003
        r1 = 0.015 - i * 0.003
        m.add_branch_segment(MAT_DARK_OAK, trunk_pts[i], trunk_pts[i + 1], r0, r1, segs=8)

    branch_tips = []
    sub_branches = [
        ((0.005, 0.46, 0.002), (0.11, 0.62, 0.06)),
        ((0.005, 0.48, 0.002), (-0.11, 0.64, 0.05)),
        ((-0.004, 0.52, 0.008), (0.07, 0.71, -0.09)),
        ((-0.004, 0.54, 0.006), (-0.09, 0.69, -0.08)),
        ((0.004, 0.58, 0.002), (0.02, 0.77, 0.04)),
        ((0.004, 0.60, 0.002), (-0.03, 0.75, -0.02)),
        ((0.004, 0.56, 0.002), (0.13, 0.68, -0.02)),
        ((0.004, 0.56, 0.002), (-0.12, 0.72, 0.01)),
    ]
    for p0, p1 in sub_branches:
        m.add_branch_segment(MAT_DARK_OAK, p0, p1, 0.009, 0.004, segs=6)
        branch_tips.append(p1)
        # Tiny twig fork
        mid = tuple(((np.array(p0) + np.array(p1)) * 0.55).tolist())
        fork_tip = (
            p1[0] * 0.6 + float(rng.uniform(-0.07, 0.07)),
            p1[1] + float(rng.uniform(0.02, 0.08)),
            p1[2] * 0.6 + float(rng.uniform(-0.07, 0.07)),
        )
        m.add_branch_segment(MAT_DARK_OAK, mid, fork_tip, 0.005, 0.003, segs=5)
        branch_tips.append(fork_tip)

    # Airy layered clusters of sage-olive leaf diamonds around every branch tip
    olive_mats = [MAT_OLIVE_1, MAT_OLIVE_2, MAT_OLIVE_3]
    for tip in branch_tips:
        tc = np.array(tip, dtype=np.float64)
        for _ in range(15):
            offset = rng.normal(0.0, [0.042, 0.030, 0.042])
            origin = tc + offset
            direction = np.array([
                float(rng.uniform(-1.0, 1.0)),
                float(rng.uniform(-0.25, 0.90)),
                float(rng.uniform(-1.0, 1.0)),
            ])
            leaf_len = float(rng.uniform(0.048, 0.076))
            leaf_w = float(rng.uniform(0.020, 0.032))
            tilt = float(rng.uniform(-0.9, 0.9))
            mat = olive_mats[int(rng.integers(0, 3))]
            m.add_leaf_diamond(mat, tuple(origin.tolist()), direction, leaf_len, leaf_w, tilt)

    return m.build_glb(OUT_MODELS_DIR / "fixture_plant.glb")


def verify_glb_header(path: Path):
    data = path.read_bytes()
    magic, version, total_len = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67, f"{path.name}: bad magic {hex(magic)}"
    assert version == 2, f"{path.name}: bad glTF version {version}"
    assert total_len == len(data), f"{path.name}: length mismatch {total_len} != {len(data)}"
    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A, f"{path.name}: first chunk not JSON"
    parsed = json.loads(data[20:20 + jlen].decode("utf-8"))
    assert parsed["asset"]["version"] == "2.0"
    assert len(parsed["meshes"][0]["primitives"]) > 0


def main():
    print("=== Generating Kyoto Hinoki Architectural Textures ===")
    grain_jpg = generate_hinoki_floor_and_grain()
    generate_warm_plaster()
    generate_soft_shadow_png()
    enhance_signage_contrast()

    print("=== Building 5 Cohesive Kyoto Hinoki PBR .glb Models ===")
    models = [
        build_hero_espresso_bar(grain_jpg),
        build_display_counter(grain_jpg),
        build_tall_shelf(grain_jpg),
        build_bench(grain_jpg),
        build_olive_tree(grain_jpg),
    ]
    for info in models:
        verify_glb_header(OUT_MODELS_DIR / info["file"])
        print(f"  OK {info['file']}: {info['bytes']/1024:.1f} KB, size={info['normalized_size_m']}, prims={info['primitives']}")

    manifest = {
        "style": "Kyoto Hinoki Architectural Scale Model (v5)",
        "license": "Original procedural assets + CC0-1.0 wood floor base (Poly Haven)",
        "models": models,
        "textures": [
            {"out": "floor_oak.jpg", "bytes": (OUT_TEX_DIR / "floor_oak.jpg").stat().st_size},
            {"out": "wall_plaster.jpg", "bytes": (OUT_TEX_DIR / "wall_plaster.jpg").stat().st_size},
            {"out": "shadow_soft.png", "bytes": (OUT_TEX_DIR / "shadow_soft.png").stat().st_size},
        ],
    }
    manifest_path = OUT_MODELS_DIR / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(f"\nDONE! Wrote {manifest_path}")


if __name__ == "__main__":
    main()
