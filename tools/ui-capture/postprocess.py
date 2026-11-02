"""阶段三真实窗口截图后处理（验收工具，不属于产品代码）。

把 UiSnapshotTool 抓到的"整屏物理像素 + 那一刻的窗口几何快照"变成可以直接看的交付物：

1. 按状态文件里记录的窗口矩形裁剪，得到"只有这个窗口"的图；
2. 按 ui.scale 把物理像素换回 CSS 像素，使图与设计参考图处在同一个口径
   （参考图是 96 DPI 的 1 像素 = 1 CSS 像素）；
3. 生成与参考图的并排对照，以及若干重点区域的放大对照。

坐标系说明：抓屏发生在 1:1 物理像素下（2560×1600），而被测程序的窗口几何是
1.5 倍缩放下的逻辑坐标，因此物理矩形 = 逻辑矩形 × ui.scale。

用法：
    python tools/ui-capture/postprocess.py <截图目录>
"""

from __future__ import annotations

import pathlib
import sys

from PIL import Image

CAPTURE_DIR = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "docs/screenshots/phase3-final")
# 验收工具只处理项目内的截图目录：拒绝把命令行参数解析到仓库外，
# 避免被当作任意路径读取/写入的入口（Mimosa path-traversal advisory）。
_PROJECT_ROOT = pathlib.Path(__file__).resolve().parents[2]
CAPTURE_DIR = CAPTURE_DIR.resolve()
try:
    CAPTURE_DIR.relative_to(_PROJECT_ROOT)
except ValueError:
    raise SystemExit("截图目录必须位于项目目录内：" + str(_PROJECT_ROOT))
WINDOW_DIR = CAPTURE_DIR / "window"
COMPARE_DIR = CAPTURE_DIR / "compare"


def read_state(path: pathlib.Path) -> dict[str, str]:
    state: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.startswith("#"):
            key, value = line.split("=", 1)
            state[key] = value
    return state


def crop_window(image: Image.Image, state: dict[str, str], prefix: str) -> Image.Image:
    """按状态文件里的窗口矩形裁剪（logical × ui.scale = physical）。"""
    scale = float(state.get("ui.scale", "1"))
    left = int(round(float(state[f"{prefix}.x"]) * scale))
    top = int(round(float(state[f"{prefix}.y"]) * scale))
    width = int(round(float(state[f"{prefix}.width"]) * scale))
    height = int(round(float(state[f"{prefix}.height"]) * scale))
    left = max(0, min(left, image.width - 1))
    top = max(0, min(top, image.height - 1))
    right = min(image.width, left + width)
    bottom = min(image.height, top + height)
    return image.crop((left, top, right, bottom))


def to_css(image: Image.Image, target: tuple[int, int]) -> Image.Image:
    """物理像素 → CSS 像素：与参考图同一口径，尺寸可逐像素对照。"""
    return image.resize(target, Image.LANCZOS)


def find_scale_reference(path: pathlib.Path) -> Image.Image:
    return Image.open(path).convert("RGB")


def stack_vertical(top: Image.Image, bottom: Image.Image, gap: int = 0) -> Image.Image:
    canvas = Image.new("RGB", (max(top.width, bottom.width), top.height + gap + bottom.height),
                       (255, 255, 255))
    canvas.paste(top, (0, 0))
    canvas.paste(bottom, (0, top.height + gap))
    return canvas


def side_by_side(left: Image.Image, right: Image.Image, gap: int = 16) -> Image.Image:
    canvas = Image.new("RGB", (left.width + gap + right.width, max(left.height, right.height)),
                       (255, 255, 255))
    canvas.paste(left, (0, 0))
    canvas.paste(right, (left.width + gap, 0))
    return canvas


def main() -> None:
    WINDOW_DIR.mkdir(parents=True, exist_ok=True)
    COMPARE_DIR.mkdir(parents=True, exist_ok=True)

    steps = [
        ("00-member-choice", "focused", "登录-1-成员选择"),
        ("01-pin-dialog", "focused", "登录-2-PIN对话框"),
        ("01b-pin-typed", "focused", "登录-3-输错PIN后输入框有6位"),
        ("02-invalid-pin", "focused", "登录-4-凭据错误提示"),
        ("02b-retry-typed", "focused", "登录-5-重新输入正确PIN"),
        ("03-dashboard", "main", "首页"),
    ]

    produced: dict[str, pathlib.Path] = {}
    for png in sorted(CAPTURE_DIR.glob("*.png")):
        state_file = png.with_suffix(".properties")
        if not state_file.exists():
            continue
        state = read_state(state_file)
        name = png.stem
        for code, prefix, label in steps:
            if name.startswith(code + "-") and f"{prefix}.x" in state:
                ledger = name[len(code) + 1:]
                css = to_css(crop_window(Image.open(png).convert("RGB"), state, prefix),
                             (round(float(state[f"{prefix}.width"])),
                              round(float(state[f"{prefix}.height"]))))
                target = WINDOW_DIR / f"{label}-{ledger}.png"
                css.save(target)
                produced[f"{code}|{ledger}"] = target
                print(f"{name} -> {target.name} {css.size}")
                break

    # 参考图是固定的验收基准，不随命令行传入的截图目录变化。
    reference = find_scale_reference(
            _PROJECT_ROOT / "docs" / "screenshots" / "phase3-final" / "reference"
            / "reference-desktop-1586x992.png")
    for code, ledger in [("03-dashboard", "empty-1586x992"), ("03-dashboard", "rich-1586x992")]:
        ours = produced.get(f"{code}|{ledger}")
        if ours is None:
            continue
        mine = Image.open(ours).convert("RGB")
        if mine.size != reference.size:
            mine = mine.resize(reference.size, Image.LANCZOS)
        stack_vertical(reference, mine).save(COMPARE_DIR / f"上下对照-参考图在上-{ledger}.png")
        half = 1000
        side_by_side(reference.resize((half, round(half * reference.height / reference.width))),
                     mine.resize((half, round(half * mine.height / mine.width)))).save(
            COMPARE_DIR / f"并排对照-左参考右实现-{ledger}.png")
        print(f"对照图已生成：{ledger}")

    # 区域框按参考图（1586×992，含标题栏）的坐标给出，两张图裁同一块后上下拼接
    bands = {
        "顶部插画与页头": (0, 36, 1586, 230),
        "侧边栏": (0, 36, 250, 992),
        "月份大卡片": (240, 180, 1586, 345),
        "提醒卡与指标卡": (240, 345, 1586, 645),
        "图表区": (240, 645, 1586, 992),
    }
    empty = produced.get("03-dashboard|empty-1586x992")
    if empty is not None:
        mine = Image.open(empty).convert("RGB").resize(reference.size, Image.LANCZOS)
        for label, box in bands.items():
            top = reference.crop(box)
            bottom = mine.crop(box)
            # 窄而矮的区域放大两倍才看得清；细长的侧边栏放大后会变成一张巨图，保持原尺寸
            scale = 2 if top.width < 700 and top.height < 420 else 1
            pair = stack_vertical(top, bottom, gap=10)
            if scale > 1:
                pair = pair.resize((pair.width * scale, pair.height * scale), Image.LANCZOS)
            pair.save(COMPARE_DIR / f"区域放大-{label}.png")
            print(f"区域对照：{label} {pair.size}")


if __name__ == "__main__":
    main()
