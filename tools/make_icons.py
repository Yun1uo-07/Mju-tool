"""把用户提供的新校徽生成为 Android 各密度图标与前景图。

用法：
    python tools/make_icons.py <源图路径>
"""
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

# 传统图标尺寸（mipmap）
DENSITIES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

# 自适应图标前景：108dp 画布，内容需缩到中间 72dp 安全区
FOREGROUND_SIZE = 432  # xxxhdpi 108dp


def load_square(src: Path) -> Image.Image:
    img = Image.open(src).convert("RGBA")
    w, h = img.size
    side = min(w, h)
    left = (w - side) // 2
    top = (h - side) // 2
    img = img.crop((left, top, left + side, top + side))
    return img


def make_round(img: Image.Image, size: int) -> Image.Image:
    """生成圆形图标（带透明背景）。"""
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    small = img.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size * 4, size * 4), 0)
    from PIL import ImageDraw

    ImageDraw.Draw(mask).ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)
    out.paste(small, (0, 0), mask)
    return out


def main() -> None:
    if len(sys.argv) < 2:
        raise SystemExit("请提供源图路径")
    src = Path(sys.argv[1])
    if not src.exists():
        raise SystemExit(f"源图不存在: {src}")

    square = load_square(src)

    # 1) 传统 mipmap 图标（方形 + 圆形）
    for folder, size in DENSITIES.items():
        d = RES / folder
        d.mkdir(parents=True, exist_ok=True)
        sq = square.resize((size, size), Image.LANCZOS)
        sq.save(d / "ic_launcher.png", "PNG")
        make_round(square, size).save(d / "ic_launcher_round.png", "PNG")
        print(f"{folder}: {size}x{size}")

    # 2) 自适应图标前景（内容缩到 66% 居中，留出安全边距）
    fg = Image.new("RGBA", (FOREGROUND_SIZE, FOREGROUND_SIZE), (0, 0, 0, 0))
    inner = int(FOREGROUND_SIZE * 0.66)
    scaled = square.resize((inner, inner), Image.LANCZOS)
    offset = (FOREGROUND_SIZE - inner) // 2
    fg.paste(scaled, (offset, offset), scaled)
    (RES / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    fg.save(RES / "drawable-nodpi" / "ic_launcher_foreground.png", "PNG")
    print(f"foreground: {FOREGROUND_SIZE}x{FOREGROUND_SIZE}")

    # 3) 应用内使用的 logo（Profile 页）
    logo = square.resize((512, 512), Image.LANCZOS)
    (RES / "drawable").mkdir(parents=True, exist_ok=True)
    logo.save(RES / "drawable" / "mju_logo.png", "PNG")
    print("mju_logo.png: 512x512")

    print("完成")


if __name__ == "__main__":
    main()
