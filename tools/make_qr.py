"""Make the Empire app QR codes. Usage: python make_qr.py [base_url] [out_dir] [logo] [emblem] [poppins_font_dir]"""
import sys, cv2, numpy as np
from PIL import Image, ImageDraw, ImageFont
BASE = sys.argv[1] if len(sys.argv) > 1 else 'https://www.empireinvestmentsintl.com'
OUT = sys.argv[2] if len(sys.argv) > 2 else '.'
LOGO = sys.argv[3] if len(sys.argv) > 3 else '/home/claude/work/empire/frontend/public/images/empire-logo.png'
EMBLEM = sys.argv[4] if len(sys.argv) > 4 else '/home/claude/work/empire/frontend/public/images/empire-emblem.png'
NAVY = (14, 30, 72); GOLD = (184, 146, 58)
FONTS = sys.argv[5] if len(sys.argv) > 5 else '/usr/share/fonts/truetype/google-fonts'
FB = FONTS + '/Poppins-Bold.ttf'
FR = FONTS + '/Poppins-Regular.ttf'

def qr(url, px, emblem=True):
    p = cv2.QRCodeEncoder.Params(); p.correction_level = cv2.QRCodeEncoder_CORRECT_LEVEL_H
    m = cv2.QRCodeEncoder.create(p).encode(url)          # 0 = dark, 255 = light
    n = m.shape[0]; quiet = 4; cell = px // (n + 2 * quiet)
    img = Image.new('RGB', ((n + 2 * quiet) * cell,) * 2, 'white'); d = ImageDraw.Draw(img)
    for y in range(n):
        for x in range(n):
            if m[y, x] == 0:
                d.rectangle([(x + quiet) * cell, (y + quiet) * cell, (x + quiet + 1) * cell - 1, (y + quiet + 1) * cell - 1], fill=NAVY)
    if emblem:   # small emblem in the centre (high error correction keeps it readable)
        s = int(img.width * 0.22); pad = int(s * 0.12)
        c = (img.width - s) // 2
        d.rounded_rectangle([c - pad, c - pad, c + s + pad, c + s + pad], radius=pad, fill='white')
        e = Image.open(EMBLEM).convert('RGBA').resize((s, s), Image.LANCZOS)
        img.paste(e, (c, c), e)
    return img

def check(img, url):
    a = cv2.cvtColor(np.array(img), cv2.COLOR_RGB2GRAY)
    got = cv2.QRCodeDetector().detectAndDecode(a)[0]
    assert got == url, f'QR check failed: {got!r}'

def centred(d, W, y, text, font, fill):
    w = d.textlength(text, font=font); d.text(((W - w) / 2, y), text, font=font, fill=fill)

url = BASE.rstrip('/') + '/get-app'
# 1) web image for the Get the app page
web = qr(url, 640); check(web, url); web.save(f'{OUT}/qr-get-app.png', optimize=True)

# 2) print card, 4 x 6 in at 300 dpi
W, H = 1200, 1800
card = Image.new('RGB', (W, H), 'white'); d = ImageDraw.Draw(card)
logo = Image.open(LOGO).convert('RGBA'); logo.thumbnail((560, 520), Image.LANCZOS)
card.paste(logo, ((W - logo.width) // 2, 70), logo)
y = 70 + logo.height + 40
centred(d, W, y, 'Get the Empire app', ImageFont.truetype(FB, 76), NAVY); y += 110
centred(d, W, y, 'Scan with your phone camera', ImageFont.truetype(FR, 40), (90, 102, 120)); y += 80
q = qr(url, 780); check(q, url); card.paste(q, ((W - q.width) // 2, y)); y += q.width + 30
centred(d, W, y, url.replace('https://', ''), ImageFont.truetype(FB, 38), NAVY); y += 70
centred(d, W, y, 'Customers · Staff · Technicians · Suppliers · Marketers', ImageFont.truetype(FR, 32), GOLD)
d.rectangle([0, H - 26, W, H], fill=GOLD)
card.save(f'{OUT}/Empire_App_QR_Card_4x6.png', dpi=(300, 300), optimize=True)

# 3) equipment sticker, 3 x 3 in at 300 dpi (on the inverter / battery)
S = 900
st = Image.new('RGB', (S, S), 'white'); d = ImageDraw.Draw(st)
d.rectangle([0, 0, S, 150], fill=NAVY)
centred(d, S, 26, 'EMPIRE INTERNATIONAL LIMITED', ImageFont.truetype(FB, 44), (255, 255, 255))
centred(d, S, 86, 'Own Your Power', ImageFont.truetype(FR, 34), (201, 168, 76))
q = qr(url, 560); check(q, url); st.paste(q, ((S - q.width) // 2, 165))
centred(d, S, 165 + q.width + 6, 'Scan for support, payments & warranty', ImageFont.truetype(FB, 34), NAVY)
centred(d, S, 165 + q.width + 56, 'Call or chat 09066059936', ImageFont.truetype(FR, 32), (90, 102, 120))
st.save(f'{OUT}/Empire_App_QR_Sticker_3x3.png', dpi=(300, 300), optimize=True)
print('ok', url)
