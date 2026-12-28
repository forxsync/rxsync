"""Иконка rxsync: полный значок 512 + adaptive-слои + legacy mipmap'ы.

Запуск из корня проекта: python3 branding/gen_rxsync.py
"""
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

S = 4
N = 512 * S
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf"
TEXT = "Rxsync"
RED = (0x9E, 0x14, 0x14, 255)
OUT = os.path.dirname(os.path.abspath(__file__))
ADAPT = os.path.join(OUT, "rxsync")


def vgrad(size, top, bottom):
    g = Image.new("RGBA", (size, size))
    d = ImageDraw.Draw(g)
    for y in range(size):
        t = y / (size - 1)
        d.line([(0, y), (size, y)], fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,))
    return g


def fit_font(draw, text, max_w, start):
    fs = start
    while fs > 10:
        font = ImageFont.truetype(FONT, fs)
        bb = draw.textbbox((0, 0), text, font=font)
        if bb[2] - bb[0] <= max_w:
            return font, bb
        fs -= 4
    return font, bb


def draw_text_layers(canvas, x, y, font, mask=None, scale_shadow=1.0):
    """Тени + текст. mask — если задан, тени клипаются по нему."""
    def clip(img):
        if mask is None:
            return img
        a = img.split()[3]
        a = Image.composite(a, Image.new("L", img.size, 0), mask)
        img.putalpha(a)
        return img

    for blur, alpha, dy in ((190 * S, 150, 22 * S), (110 * S, 140, 16 * S), (56 * S, 130, 11 * S),
                            (26 * S, 120, 7 * S), (11 * S, 130, 4 * S)):
        img = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
        ImageDraw.Draw(img).text((x, y + dy * scale_shadow), TEXT, font=font, fill=(20, 20, 22, alpha))
        canvas = Image.alpha_composite(canvas, clip(img.filter(ImageFilter.GaussianBlur(blur * scale_shadow))))

    sh2 = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    d2 = ImageDraw.Draw(sh2)
    for dx, dy in ((4, 6), (2, 4), (5, 8), (3, 5), (6, 9)):
        d2.text((x + dx * S * scale_shadow, y + dy * S * scale_shadow), TEXT, font=font,
                fill=(0x15, 0x15, 0x17, 60))
    canvas = Image.alpha_composite(canvas, clip(sh2.filter(ImageFilter.GaussianBlur(3 * S * scale_shadow))))
    return canvas


def make_full_icon():
    inset = 6 * S
    radius = 92 * S
    grad = vgrad(N, (0xFB, 0xFC, 0xFD), (0xDC, 0xDF, 0xE6))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).rounded_rectangle([inset, inset, N - inset - 1, N - inset - 1], radius=radius, fill=255)
    body = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    body.paste(grad, (0, 0), mask)
    noise = Image.effect_noise((N, N), 6).convert("L").point(lambda v: 128 + (v - 128) // 8)
    nz = Image.merge("RGBA", (noise, noise, noise, Image.new("L", (N, N), 22)))
    body = Image.alpha_composite(body, Image.composite(nz, Image.new("RGBA", (N, N), (0, 0, 0, 0)), mask))

    canvas = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    canvas = Image.alpha_composite(canvas, body)

    probe = ImageDraw.Draw(canvas)
    font, bb = fit_font(probe, TEXT, N - 2 * 32 * S, 170 * S)
    w, h = bb[2] - bb[0], bb[3] - bb[1]
    x = (N - w) / 2 - bb[0]
    y = (N - h) / 2 - bb[1]

    canvas = draw_text_layers(canvas, x, y, font, mask=mask)
    d = ImageDraw.Draw(canvas)
    d.text((x, y), TEXT, font=font, fill=RED)
    d.rounded_rectangle([inset, inset, N - inset - 1, N - inset - 1], radius=radius,
                        outline=(0x15, 0x15, 0x17, 255), width=6 * S)

    out = canvas.resize((512, 512), Image.LANCZOS)
    out.save(os.path.join(OUT, "ic_rxsync.png"))
    print("full icon: font", font.size // S, "box", w // S, h // S)
    return out


def make_round(full):
    s = full.size[0]
    m = Image.new("L", (s, s), 0)
    ImageDraw.Draw(m).ellipse([0, 0, s - 1, s - 1], fill=255)
    r = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    r.paste(full, (0, 0), m)
    return r


def make_adaptive(px):
    """Слои 108dp: фон (градиент) + передний план (текст в безопасной зоне)."""
    n = px * S
    bg = vgrad(n, (0xFB, 0xFC, 0xFD), (0xDC, 0xDF, 0xE6))
    noise = Image.effect_noise((n, n), 6).convert("L").point(lambda v: 128 + (v - 128) // 8)
    nz = Image.merge("RGBA", (noise, noise, noise, Image.new("L", (n, n), 22)))
    bg = Image.alpha_composite(bg, nz)

    fg = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    probe = ImageDraw.Draw(fg)
    safe = int(px * 0.58 * S)  # ширина текста с запасом внутри круга 66dp
    font, bb = fit_font(probe, TEXT, safe, px * S // 3)
    w, h = bb[2] - bb[0], bb[3] - bb[1]
    x = (n - w) / 2 - bb[0]
    y = (n - h) / 2 - bb[1]
    fg = draw_text_layers(fg, x, y, font)
    ImageDraw.Draw(fg).text((x, y), TEXT, font=font, fill=RED)
    return bg.resize((px, px), Image.LANCZOS), fg.resize((px, px), Image.LANCZOS)


def make_monochrome(px):
    """Монохромный слой для тематических значков Android 13+: белый текст без теней.
    Система сама красит слой в цвет темы, поэтому здесь важна только форма (альфа)."""
    n = px * S
    fg = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    probe = ImageDraw.Draw(fg)
    safe = int(px * 0.58 * S)
    font, bb = fit_font(probe, TEXT, safe, px * S // 3)
    w, h = bb[2] - bb[0], bb[3] - bb[1]
    x = (n - w) / 2 - bb[0]
    y = (n - h) / 2 - bb[1]
    ImageDraw.Draw(fg).text((x, y), TEXT, font=font, fill=(255, 255, 255, 255))
    return fg.resize((px, px), Image.LANCZOS)


def main():
    full = make_full_icon()
    os.makedirs(ADAPT, exist_ok=True)
    densities = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
    for name, k in densities.items():
        d = os.path.join(ADAPT, "mipmap-" + name)
        os.makedirs(d, exist_ok=True)
        legacy = int(48 * k)
        full.resize((legacy, legacy), Image.LANCZOS).save(os.path.join(d, "ic_launcher.png"))
        make_round(full).resize((legacy, legacy), Image.LANCZOS).save(os.path.join(d, "ic_launcher_round.png"))
        bg, fg = make_adaptive(int(108 * k))
        bg.save(os.path.join(d, "ic_launcher_background.png"))
        fg.save(os.path.join(d, "ic_launcher_foreground.png"))
        make_monochrome(int(108 * k)).save(os.path.join(d, "ic_launcher_monochrome.png"))
    print("mipmaps:", sorted(os.listdir(ADAPT)))


if __name__ == "__main__":
    main()
