"""Writes the Infinity Clinic logo in every format the apps need, from one geometry.

Run from anywhere: python brand/build_logo.py  (needs Pillow and Google Chrome for the PNGs).
"""
import os, subprocess, tempfile
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TMP = tempfile.mkdtemp()
CHROME = r'C:\Program Files\Google\Chrome\Application\chrome.exe'

TEAL, MINT, WHITE = '#0F6E6A', '#7FD3CC', '#FFFFFF'
STROKE = 3.4
# Mark geometry in a 48x48 box: two loops of an infinity sign meeting at a medical cross.
LEFT = 'M20,20.5C16,16.5 8,17.5 8,24C8,30.5 16,31.5 20,27.5'
RIGHT = 'M28,20.5C32,16.5 40,17.5 40,24C40,30.5 32,31.5 28,27.5'
CROSS = 'M24,18.5V29.5M18.5,24H29.5'
SQUIRCLE = 'M12,0H36A12,12 0 0 1 48,12V36A12,12 0 0 1 36,48H12A12,12 0 0 1 0,36V12A12,12 0 0 1 12,0Z'

def write(rel, text):
    p = os.path.join(ROOT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, 'w', encoding='utf-8', newline='\n') as f:
        f.write(text)

def mark_svg(bg='squircle'):
    shape = {
        'squircle': f'<path d="{SQUIRCLE}" fill="{TEAL}"/>',
        'square': f'<rect width="48" height="48" fill="{TEAL}"/>',
        'circle': f'<circle cx="24" cy="24" r="24" fill="{TEAL}"/>',
    }[bg]
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48" role="img" aria-label="Infinity Clinic">
  {shape}
  <g fill="none" stroke-width="{STROKE}" stroke-linecap="round">
    <path d="{LEFT}" stroke="{WHITE}"/>
    <path d="{RIGHT}" stroke="{WHITE}"/>
    <path d="{CROSS}" stroke="{MINT}"/>
  </g>
</svg>
'''

def vector_paths(indent):
    pad = ' ' * indent
    out = []
    for d, color in ((LEFT, WHITE), (RIGHT, WHITE), (CROSS, MINT)):
        out.append(f'{pad}<path android:pathData="{d}" android:strokeColor="{color}" android:strokeWidth="{STROKE}"\n'
                   f'{pad}    android:strokeLineCap="round" android:fillColor="#00000000"/>')
    return '\n'.join(out)

# 1. Master SVG and web favicon
write('brand/logo.svg', mark_svg())
write(r'app\webApp\src\webMain\resources\favicon.svg', mark_svg())

# 2. Compose vector, used in the app header and as the desktop window icon
write(r'app\shared\src\commonMain\composeResources\drawable\ic_logo.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Infinity Clinic logo. Source: brand/logo.svg (regenerate both together). -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp" android:height="48dp" android:viewportWidth="48" android:viewportHeight="48">
    <path android:pathData="{SQUIRCLE}" android:fillColor="{TEAL}"/>
{vector_paths(4)}
</vector>
''')

# 3. Android adaptive icon: solid teal background, mark centred inside the 66dp safe zone of 108dp.
write(r'app\androidApp\src\main\res\drawable\ic_launcher_background.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z" android:fillColor="{TEAL}"/>
</vector>
''')
scale = 1.55  # mark is ~35 units wide -> ~55dp, inside the safe zone
write(r'app\androidApp\src\main\res\drawable-v24\ic_launcher_foreground.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:translateX="{54 - 24 * scale:.2f}" android:translateY="{54 - 24 * scale:.2f}"
        android:scaleX="{scale}" android:scaleY="{scale}">
{vector_paths(8)}
    </group>
</vector>
''')

# 4. Raster icons: render big with Chrome, downscale with Lanczos.
def render(svg, name, size=1024):
    html = os.path.join(TMP, name + '.html')
    png = os.path.join(TMP, name + '.png')
    with open(html, 'w', encoding='utf-8') as f:
        f.write('<!DOCTYPE html><html><body style="margin:0;background:transparent">'
                + svg.replace('<svg ', f'<svg width="{size}" height="{size}" ', 1) + '</body></html>')
    subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars',
                    '--default-background-color=00000000', f'--window-size={size},{size}',
                    f'--screenshot={png}', 'file:///' + html.replace('\\', '/')],
                   check=True, capture_output=True)
    return Image.open(png).convert('RGBA').crop((0, 0, size, size))

squircle = render(mark_svg('squircle'), 'squircle')
circle = render(mark_svg('circle'), 'circle')
square = render(mark_svg('square'), 'square')

for folder, px in {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}.items():
    d = os.path.join(ROOT, r'app\androidApp\src\main\res', f'mipmap-{folder}')
    # Legacy launchers (API < 26) draw the PNG as is: keep a small margin like system icons.
    for img, fname in ((squircle, 'ic_launcher.png'), (circle, 'ic_launcher_round.png')):
        inner = round(px * 0.92)
        canvas = Image.new('RGBA', (px, px), (0, 0, 0, 0))
        canvas.alpha_composite(img.resize((inner, inner), Image.LANCZOS), ((px - inner) // 2, (px - inner) // 2))
        canvas.save(os.path.join(d, fname))

# iOS: opaque full-bleed square, the system applies its own mask.
square.convert('RGB').save(os.path.join(ROOT, r'app\iosApp\iosApp\Assets.xcassets\AppIcon.appiconset\app-icon-1024.png'))

# Desktop installers (F2 T6): Windows .ico, macOS .icns, Linux .png, read by app/desktopApp/build.gradle.kts.
out = os.path.join(ROOT, 'brand', 'out')
os.makedirs(out, exist_ok=True)
squircle.resize((512, 512), Image.LANCZOS).save(os.path.join(out, 'icon.png'))
squircle.save(os.path.join(out, 'icon.ico'), sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
squircle.save(os.path.join(out, 'icon.icns'))
print('ok')
