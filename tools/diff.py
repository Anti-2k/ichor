"""Compares two folders of shot-<n>.png pairwise (Vulkan vs OpenGL): mean absolute difference per channel and the
share of pixels off by more than 24. Writes diff-<n>.png (the difference, 4x brighter) into the first folder.

    python tools/diff.py build/compare/compare/lich-1.8.9-vk build/compare/compare/lich-1.8.9-gl

Needs Pillow.
"""
import sys
from pathlib import Path

from PIL import Image, ImageChops


def main(a_dir: Path, b_dir: Path) -> None:
    shots = sorted(a_dir.glob("shot-*.png"), key=lambda p: int(p.stem.split("-")[1]))
    if not shots:
        print(f"no screenshots in {a_dir}")
        return
    for shot in shots:
        other = b_dir / shot.name
        if not other.exists():
            print(f"{shot.name}: missing in {b_dir}")
            continue
        a = Image.open(shot).convert("RGB")
        b = Image.open(other).convert("RGB")
        if a.size != b.size:
            print(f"{shot.name}: sizes differ, {a.size} vs {b.size}")
            continue
        d = ImageChops.difference(a, b)
        pixels = list(d.getdata())
        off = sum(1 for p in pixels if max(p) > 24)
        mean = sum(sum(p) for p in pixels) / (3 * len(pixels))
        print(f"{a_dir.name} vs {b_dir.name} {shot.stem}: mean abs diff {mean:.2f}, "
              f"pixels off by >24: {off} ({100 * off / len(pixels):.1f}%)")
        d.point(lambda v: min(255, v * 4)).save(a_dir / shot.name.replace("shot", "diff"))


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
