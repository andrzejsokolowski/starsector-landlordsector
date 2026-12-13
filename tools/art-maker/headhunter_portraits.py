"""Headhunter portraits (2.11.0): the Gemini prompts, and turning the pictures into the mod's 128x128 portraits.

  python headhunter_portraits.py prompts           prints the prompts as JSON (id, prompt), in making order
  python headhunter_portraits.py build <inbox>     <inbox>/<id>.(png|jpg) -> graphics/landlordsector/portraits/headhunters/<id>.png
                                                   (128x128, the game's portrait size), the masters into
                                                   art-source/portraits/headhunters, and data/config/settings.json
                                                   ("lls_headhunter_portraits", read by Finders.portrait)
  python headhunter_portraits.py sheet <inbox> <out.png>   all of them at 128 px next to vanilla portraits

How they were made (From Zero 0.8.2's method for its foremen, which the author pointed to): one Gemini chat (the
Automatic model) with six vanilla portraits from starsector-core/graphics/portraits blown up to 384 px attached to
the first message, so the drawn look of the game's own portraits shows; FIRST + the first person, then NEXT + each
other person in the same chat, so they share one style. Looks come from each headhunter's faction, world and perk.
Never name skin color or ethnicity.
"""
import json
import os
import shutil
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
OUT = os.path.join(ROOT, 'graphics', 'landlordsector', 'portraits', 'headhunters')
MASTERS = os.path.join(ROOT, 'art-source', 'portraits', 'headhunters')
SETTINGS = os.path.join(ROOT, 'data', 'config', 'settings.json')
VANILLA = 'D:/Games/StarSector0985/starsector-core/graphics/portraits'

FIRST = ("Create an image. A character portrait for the space game Starsector, drawn in EXACTLY the style of the "
         "attached official Starsector portraits: a hand-drawn comic-book illustration with bold dark ink outlines, flat "
         "color shapes with visible brush strokes, chunky shading in a few tones, warm saturated colors with red and "
         "orange in the shadows, a cool blue rim light from one side, little fine detail, a pure black background. Head "
         "and shoulders of ONE person, three-quarter view, filling a square picture the way the attached portraits do. "
         "NOT a photo, NOT photorealistic, NOT a 3D render, NOT a soft airbrushed painting. No text, no letters, no "
         "frame, no border. THE PERSON: ")
NEXT = ("Create an image. Another Starsector portrait in exactly the same hand-drawn comic-book style as the attached "
        "official portraits and your last picture: bold ink outlines, flat color shapes, chunky shading, cool rim light, "
        "pure black background, head and shoulders, three-quarter view, square. NOT a photo, NOT a 3D render. No text, "
        "no frame. THE PERSON: ")

PEOPLE = [
    ("hh_chicomoztoc", "Otto Brask, a stocky man in his fifties who places factory workers, a heavy grey moustache, "
                       "close-cropped grey hair, a tired but steady look, an olive-drab Hegemony work jacket with a "
                       "factory district patch over a grey vac suit collar ring."),
    ("hh_volturn", "Mira Cassel, a sturdy woman in her forties who finds homes for lobster farmers, wind-burned cheeks, "
                   "dark hair tied back under a knit cap, a dark red rain slicker over a thick fisherman's sweater."),
    ("hh_sindria", "Ilyan Dross, a thin man in his sixties who vets loyal tenants for the Sindrian Diktat, bald with a "
                   "neat white goatee, cold pale eyes, a black and dark red civil-service uniform with a high collar and "
                   "a small gold sun pin."),
    ("hh_kantas_den", "Rook Massey, a wiry pirate fixer in his thirties, a shaved head with a tattooed scalp, a crooked "
                      "broken nose, a cocky smirk, a scavenged armored vac suit patched with mismatched plates."),
    ("hh_new_auroria", "Elin Sato, a young woman in her twenties who places technicians, a short neat bob with bangs, "
                       "bright friendly eyes, a white and pastel teal technician's jumpsuit with a padded utility collar, "
                       "a small headset over one ear."),
    ("hh_eochu_bres", "Ilse Varga, an elegant corporate recruiter in her forties, dark auburn hair in a smooth elegant "
                      "updo, sharp cheekbones, a cool confident look, a tailored black Tri-Tachyon suit with a high "
                      "collar and a glowing cyan collar pin."),
    ("hh_mairaath", "Dora Kade, a warm but tired woman in her fifties who houses refugees, curly greying hair, kind eyes "
                    "with dark circles, a worn orange relief-worker vac suit with patches and a faded scarf."),
    ("hh_port_tse", "Varro Quill, a big broad man in his forties who houses dock crews, a thick red beard, a friendly "
                    "grin, a yellow and grey dockworker's vac suit with reflective stripes, ear protectors hanging around "
                    "his neck."),
    ("hh_kazeron", "Augusta Pell, a poised woman in her sixties who places wealthy merchants, silver hair in a tight "
                   "elegant bun, small pearl earrings, a demanding look, a high-collared dark blue Persean League "
                   "merchant's coat with gold trim."),
    ("hh_gilead", "Amaryllis Venn, a gentle woman in her thirties of the Luddic Church, long light-brown hair in a "
                  "simple braid, a calm kind face, a plain cream and brown church robe with the hood down, a small "
                  "wooden pendant on a cord."),
    ("hh_jangala", "Tomas Reyes, a sunny man in his thirties who places settler families, curly dark hair, a short "
                   "beard, a warm smile, a rugged green settler's field jacket with rolled sleeves over a vac suit collar "
                   "ring."),
    ("hh_phase_lab", "Corin Vasquez, a slim researcher in his forties, messy dark hair, rectangular glasses, a "
                     "thoughtful look, a white lab coat over a dark turtleneck, a faint violet glow from a badge on his "
                     "collar."),
    ("hh_sephira", "Selwyn Arkady, a disciplined man in his fifties, short silver hair, a clean-shaven square jaw, a "
                   "calm stern look, a white and gold officer's flight suit with a high collar and a gold ring at the "
                   "neck."),
    ("hh_imperium", "Livia Castellan, a regal noblewoman in her forties, dark hair in an ornate braided crown, a proud "
                    "gaze, a deep purple and gold imperial noble's coat with a laurel brooch."),
    ("hh_tahlan", "Brennan Holt, a grizzled old soldier in his sixties, grey buzz cut, a long scar down one cheek and a "
                  "missing ear, a battered dark grey military vac suit with red shoulder markings."),
    ("hh_diable", "Noemie Ravel, an athletic former test pilot in her thirties, short spiky black hair, a confident half "
                  "smile, a black and red pilot's flight suit with an open neck ring, a pilot's headset around her neck."),
]


def prompts():
    return [{'id': i, 'prompt': (FIRST if n == 0 else NEXT) + text} for n, (i, text) in enumerate(PEOPLE)]


def find(inbox, key):
    for ext in ('.png', '.jpg', '.jpeg', '.webp'):
        p = os.path.join(inbox, key + ext)
        if os.path.exists(p):
            return p
    return None


def square(im):
    w, h = im.size
    s = min(w, h)
    return im.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s))


# Gemini leaves more shoulders than the game's portraits show: a square of 84% of the side, centred, 4% from the
# top, frames the face as the vanilla portraits do.
CROP = 0.84
TOP = 0.04


def framed(im):
    w, h = im.size
    s = int(min(w, h) * CROP)
    x0 = (w - s) // 2
    y0 = min(int(h * TOP), h - s)
    return im.crop((x0, y0, x0 + s, y0 + s))


def build(inbox):
    from PIL import Image
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(MASTERS, exist_ok=True)
    found = {}
    for key, _ in PEOPLE:
        src = find(inbox, key)
        if not src:
            continue
        im = framed(square(Image.open(src).convert('RGB'))).resize((128, 128), Image.LANCZOS)
        im.save(os.path.join(OUT, key + '.png'), optimize=True)
        shutil.copy(src, os.path.join(MASTERS, os.path.basename(src)))
        found[key] = 'graphics/landlordsector/portraits/headhunters/' + key + '.png'
    settings = {}
    if os.path.exists(SETTINGS):
        with open(SETTINGS, encoding='utf8') as f:
            settings = json.load(f)
    settings.setdefault('graphics', {})['lls_headhunter_portraits'] = found
    with open(SETTINGS, 'w', encoding='utf8', newline='\n') as f:
        json.dump(settings, f, indent='\t')
        f.write('\n')
    print(len(found), 'portraits')


def sheet(inbox, out):
    from PIL import Image, ImageDraw
    vanilla = ['portrait_hegemony01.png', 'portrait_league01.png', 'portrait_corporate02.png']
    keys = [k for k, _ in PEOPLE]
    cell, cols = 128, 8
    total = len(keys) + len(vanilla)
    rows = (total + cols - 1) // cols
    img = Image.new('RGB', (cols * cell, rows * (cell + 16)), (0, 0, 0))
    d = ImageDraw.Draw(img)
    for i in range(total):
        x, y = (i % cols) * cell, (i // cols) * (cell + 16)
        if i < len(keys):
            src, label = find(inbox, keys[i]), keys[i][3:]
        else:
            src, label = os.path.join(VANILLA, vanilla[i - len(keys)]), 'vanilla'
        if src and os.path.exists(src):
            img.paste(square(Image.open(src).convert('RGB')).resize((cell, cell), Image.LANCZOS), (x, y))
        d.text((x + 3, y + cell + 2), label, fill=(220, 220, 220))
    img.save(out)


if __name__ == '__main__':
    cmd = sys.argv[1]
    if cmd == 'prompts':
        print(json.dumps(prompts(), ensure_ascii=False))
    elif cmd == 'build':
        build(sys.argv[2])
    elif cmd == 'sheet':
        sheet(sys.argv[2], sys.argv[3])
