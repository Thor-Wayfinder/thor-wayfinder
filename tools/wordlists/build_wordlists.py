#!/usr/bin/env python3
"""Builds the swipe typing word lists of Wayfinder Keyboard (1.5-beta4 batch 7,
G1) from files already on disk. Wayfinder's own script.

It NEVER downloads anything. The inputs are the FrequencyWords 2018 lists (commit 525f9b5, downloaded by hand) and the
LDNOOBW lists (commit 5faf2ba); each file is checked against the sha256 pinned below before it is read. Run it by hand
when the data changes, then commit the outputs:

  python -I tools/wordlists/build_wordlists.py \\
      --fw <folder with en_50k.txt ... and MANIFEST.tsv> --ldnoobw <folder with lst_en ...> \\
      --slurs <the slur list, kept outside the repository> --out app/src/main/assets/ime [--date 2026-12-04]

  python -I tools/wordlists/build_wordlists.py --review --fw ... --ldnoobw ... --slurs ... --out app/src/main/assets/ime
      prints, for a human review per language: the words each list lost as slurs, Wayfinder's own lists (tiers.b64.json
      and the slur list) in plain text, and every word of each built list near them (a word one letter away from a slur,
      sharing its first five letters or a stem, holding one inside, a word kept as ordinary, an LDNOOBW word), with its
      rank and flag

Slurs (decided 2026-12-04): REMOVED from every list, not flagged. The slur list (--slurs: JSON, base64 words) is kept
outside the repository on purpose, so the public source tree does not carry it; the build stops if it is missing. Every
list loses its own language's slurs and stems, and those of every other language too (English slurs fill every
language's subtitles; the n-word's spellings), except words that are ordinary in that language (its not_slur, and its
unflag list here: es negro = black, no fag = subject).

Outputs (UTF-8, LF, gzip with a fixed time stamp so the same input gives the same bytes), one per language:
  wl_<lang>.txt.gz   a few "#" lines (the format line "#wl 1 <lang> <entries>", then the credit), then one word per
                     line, the most used first: the line order is the rank (no counts are shipped). A word may end with
                     TAB and "o" = offensive (Block offensive words on: never offered; off: offered only when the path
                     matches it best, never as another word or a correction). No slur is in the file.
  SOURCES.txt        its "## wl" section: sources, filters, sizes and input checksums (the other sections are kept).

Languages: the plain layouts that glide (KbLayout.glides): en, fr (fr_CA and fr_FR), es, pt_br, de, it, sv and fi (the
Svenska / Suomi layout), no (the nb layout: the "no" list is Bokmål), da, pl, tr, ru, el. Not uk (about 43 % of the
FrequencyWords uk list is Russian: held), not ar / he (no glide), not ja / zh / ko (composed).

The words keep their own licence: the lists are adapted from FrequencyWords (CC BY-SA 4.0) and stay CC BY-SA 4.0; the
flags come partly from LDNOOBW (CC BY 4.0). They are never compiled into code (assets/ime/WORDLISTS_NOTICE.txt).
"""
import argparse
import base64
import gzip
import hashlib
import io
import json
import os
import re
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
FW_COMMIT = "525f9b560de45753a5ea01069454e72e9aa541c6"
LD_COMMIT = "5faf2ba42d7b1c0977169ec3611df25a3c08eb13"

# sha256 of the inputs (FrequencyWords: as MANIFEST.tsv of the 2026-12-04 download records them, each one matching the git
# blob of commit 525f9b5; LDNOOBW: SHA256SUMS.txt of the download at commit 5faf2ba).
FW_SHA = {
    "en": "5351ff405b1126ef555791dd4d9798a48e3e9a501a9fc481a9da957752cfb458",
    "fr": "f81f7c570b6433764da99aa30f4dfb08d81c5926301377b709af23a13b1f9596",
    "es": "dcff3ad4316192f4dc4ff7d26e637c6ff314ef1ca0f3f720c5649018a71056c0",
    "pt_br": "a61d6f2ede97c5daad5fb3907b72a228f0aff12668be6d24da590d20804fa611",
    "de": "d9e50546fd7e8b6fe6542a2b33c51d1331092b2a3916ec09f80d97856068705b",
    "it": "bb96cdcb56d28342c1e909db6b2525448b7767136b7e86a2ccc649a1be66fc19",
    "sv": "566d0614a54f3c243bca4097c9bb824d46275abff31582157e73c166b7089500",
    "fi": "8bc1d43dd54ea0c4432b1f6ae497759a332e984224819cf8a4f2337681c803b4",
    "no": "d5808d8ec04603b765c09c06a03f0273ccf36bb35a3902287e56b7e7d872ca92",
    "da": "6a83e4deb5e38d873b1ccfb4be4fb25903878c07c8522af708027ac8b540c6b1",
    "pl": "50bf8d30d1ed4f5cedceb3e40e74d793ec6bec0f16d9f3dd0a2c9e313402e10f",
    "tr": "480192844e7fdfe9591bbf0b9cfbb96ed5751cfbba7024fd45d8cb7508e07d5c",
    "ru": "6095f507cc167488ec66ada5a85ac50433503a08ad24a07c6eabdf54352c4e7f",
    "el": "7ec8f6de52c38f36a04add5d1613b116aed576e10c5e3b40d0001e8572de978c",
}
LD_SHA = {
    "en": "af851ecef1d5f212caba17339b12ac39cc2fef7d78c74876f67237644fcee8bd",
    "fr": "79763a705e08256b393952852bb63aa903f4485e0ef02f70735f5e50efff213c",
    "fr-CA-u-sd-caqc": "4a0ef5d55921c91df26676b214d3ac648deef11cfbc4587159ee9aab4085b09a",
    "es": "073334261cc2e7c08339faefd2f19f9623e8240a0ac18fe2a26c368b897496ce",
    "pt": "05ef524b0bb7f83f87257f6ec4dabf70e16b8bb6930f769fb93deaf608ff196d",
    "de": "ebe44d7772897390e27f7bec412fdcdf0efc294e4db157f8487c4cd8d4fabd55",
    "it": "d413f41018d58aa79d2c4809d0161f29ffd5652c4dc34c5b7b9ade680ee5599a",
    "sv": "77f3f99a89bd3b2bde6a654741bacfcb3acca3f5c804af4d8d3fea11e09ea562",
    "fi": "3e0b35b2533ba22fb526d882bea250ddfad907ee7548aacbe15db17e21034c62",
    "no": "e55b46bcec1ea288256924523a997d8d99e124c9aa3e61cbbbfaeca294f745b4",
    "da": "ddb46ab67e955d1a5f49c89c18497d23c3d8d6d2522f3740a5d7583f90e434c6",
    "pl": "98cf824e3692255645c5a72d5913f26fd4f20930f725683b4c96bb312ca5d9b3",
    "tr": "6c7ae03baee0f3fdc22eed169030567669005dad9a1923e0b571c4bd4f2f2ab5",
    "ru": "2598adabd2b761733d72a68d8ee4fcc1d2c38f2f85b6ff489985c6ce1d93bf75",
}

LANGS = ["en", "fr", "es", "pt_br", "de", "it", "sv", "fi", "no", "da", "pl", "tr", "ru", "el"]
NAMES = {"en": "English", "fr": "French", "es": "Spanish", "pt_br": "Portuguese (Brazil)", "de": "German",
         "it": "Italian", "sv": "Swedish", "fi": "Finnish", "no": "Norwegian (Bokmål)", "da": "Danish", "pl": "Polish",
         "tr": "Turkish", "ru": "Russian", "el": "Greek"}
# the keyboard layouts (KeyboardLayouts.kt ids) each list is glided on: a word must be typable on every one
LAYOUTS_OF = {"en": ["en_US"], "fr": ["fr_CA", "fr_FR"], "es": ["es"], "pt_br": ["pt_BR"], "de": ["de"], "it": ["it"],
              "sv": ["sv"], "fi": ["sv"], "no": ["nb"], "da": ["da"], "pl": ["pl"], "tr": ["tr"], "ru": ["ru"],
              "el": ["el"]}
LD_OF = {"en": ["en"], "fr": ["fr", "fr-CA-u-sd-caqc"], "es": ["es"], "pt_br": ["pt"], "de": ["de"], "it": ["it"],
         "sv": ["sv"], "fi": ["fi"], "no": ["no"], "da": ["da"], "pl": ["pl"], "tr": ["tr"], "ru": ["ru"], "el": []}

LATIN = "abcdefghijklmnopqrstuvwxyz"
# each language's own letters (a word with any other letter is a loan, a typo or mojibake: dropped)
ALPHA = {
    "en": LATIN, "fr": LATIN + "àâæçéèêëîïôœùûüÿ", "es": LATIN + "áéíóúüñ", "pt_br": LATIN + "áâãàçéêíóôõúü",
    "de": LATIN + "äöüß", "it": LATIN + "àèéìíîòóùú", "sv": LATIN + "åäöé", "fi": LATIN + "åäöšž",
    "no": LATIN + "æøåéèêóòâô", "da": LATIN + "æøåé", "pl": LATIN + "ąćęłńóśźż",
    "tr": "abcçdefgğhıijklmnoöprsştuüvyzqwxâîû",
    "ru": "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
    "el": "αβγδεζηθικλμνξοπρστυφχψωςάέήίόύώϊϋΐΰ",
}
# one-letter words that are words (the others are pieces the tokenizer cut off)
ONE_LETTER = {"en": "ai", "fr": "aày", "es": "ayoeu", "pt_br": "aoeéà", "de": "", "it": "aeèio", "sv": "iåö", "fi": "",
              "no": "iå", "da": "iåø", "pl": "aiouwz", "tr": "o", "ru": "авикосуя", "el": "οηα"}
MARKUP = {"apos", "quot", "amp", "nbsp", "gt", "lt"}
ACCENT_MERGE_RATIO = 5      # a bare spelling at least this many times rarer than an accented one is merged into it
ACCENT_MERGE_MIN_LEN = 4    # ... when it has at least this many letters (short pairs are real: si / sí, που / πού)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 16), b""):
            h.update(b)
    return h.hexdigest()


def b64words(s):
    return base64.b64decode(s).decode("utf-8").split()


def load_slurs(path):
    """The slur list kept outside the repository: {"all": {...}, "lang": {lang: {"slur", "slur_roots", "not_slur"}}} as
    sets / lists of words. Stops the run, loudly, when it is not given or not there (a list built without it would ship
    every slur)."""
    if not path:
        sys.exit("--slurs is needed: the slur list is kept outside the repository (see the docstring); nothing was built")
    if not os.path.isfile(path):
        sys.exit("--slurs: the slur list is missing: %s; nothing was built" % path)
    raw = json.load(open(path, encoding="utf-8"))
    out = {"all": {}, "lang": {}, "sha256": sha256(path)}
    for key, val in raw.items():
        if key.startswith("_"):
            continue
        scope, kind = key.split(".", 1)
        if kind not in ("slur", "slur_roots", "not_slur"):
            sys.exit("--slurs: unknown key %s" % key)
        words = b64words(val)
        target = out["all"] if scope == "all" else out["lang"].setdefault(scope, {})
        target[kind] = words if kind == "slur_roots" else set(words)
    for lang in out["lang"]:
        if lang not in LANGS:
            sys.exit("--slurs: unknown language %s" % lang)
    if not any(t.get("slur") for t in out["lang"].values()):
        sys.exit("--slurs: no slur in %s; nothing was built" % path)
    return out


def slur_net(slurs, lang):
    """(own words, own stems, every language's words, every language's stems, words kept as ordinary in [lang])."""
    own = slurs["lang"].get(lang, {})
    every, every_roots = set(), list(slurs["all"].get("slur_roots", []))
    for t in slurs["lang"].values():
        every |= t.get("slur", set())
        every_roots += t.get("slur_roots", [])
    keep = set(slurs["all"].get("not_slur", set())) | own.get("not_slur", set())
    return own.get("slur", set()), list(own.get("slur_roots", [])), every, sorted(set(every_roots)), keep


def is_slur(w, net, unflag):
    """A word the list must not carry: its language's own slur or stem always; another language's slur or stem unless
    the word is ordinary in this language (its not_slur or unflag list)."""
    own, own_roots, every, every_roots, keep = net
    if w in own or any(w.startswith(x) for x in own_roots):
        return True
    if w in keep or w in unflag:
        return False
    return w in every or any(w.startswith(x) for x in every_roots)


def nfc(s):
    return unicodedata.normalize("NFC", s)


def lower(w, lang):
    """Lower case; Turkish with its own rule (İ to i, I to ı: Python's default turns İ into i + a combining dot)."""
    w = nfc(w)
    if lang == "tr":
        w = w.replace("İ", "i").replace("I", "ı")
    return nfc(w.lower())


def normalize(w, lang):
    return re.sub("[`ʼ’]", "'", lower(w, lang))


def strip_accents(w):
    return nfc("".join(ch for ch in unicodedata.normalize("NFD", w) if unicodedata.category(ch) != "Mn"))


# ---- the keyboard layouts, read from KeyboardLayouts.kt (the letters a layout can type: its keys, its own long-press
# options and, on a Latin layout, the shared accents) ----

def layout_letters(kt_path):
    src = open(kt_path, encoding="utf-8").read()
    consts = dict(re.findall(r'private const val (\w+) = "([^"]*)"', src))
    shared_block = re.search(r"private val SHARED_ALTERNATES = mapOf\((.*?)\n\)", src, re.S).group(1)
    shared = dict(re.findall(r'"([^"]+)" to "([^"]*)"', shared_block))
    lists_at = src.index("val ALL_LAYOUTS")
    body = src[lists_at:src.index("\n)\n", lists_at)]
    starts = [m.start() for m in re.finditer(r"KbLayout\(", body)]
    out = {}
    for i, s in enumerate(starts):
        block = body[s:starts[i + 1] if i + 1 < len(starts) else len(body)]
        lid = re.match(r'KbLayout\(\s*"([^"]+)"', block).group(1)
        rows_m = re.search(r"rows\((.*?)\)", block, re.S)
        keys = []
        for arg in [a.strip() for a in rows_m.group(1).split(",")]:
            text = arg[1:-1] if arg.startswith('"') else consts[arg]
            keys += text.split()
        alt_m = re.search(r"alternates = mapOf\((.*?)\)", block, re.S)
        own = dict(re.findall(r'"([^"]+)" to "([^"]*)"', alt_m.group(1))) if alt_m else {}
        reach = set()
        for k in keys:
            reach.update(k)
            reach.update(own.get(k, "").replace(" ", ""))
            reach.update(shared.get(k, "").replace(" ", ""))
        # the bottom row's full stop: its hold gives ' and - (shared); fr_FR also has an ' key
        reach.update(shared.get(".", "").replace(" ", ""))
        out[lid] = {ch for ch in reach if ch.isalpha()} | ({"'", "-"} & reach)
    return out


# ---- the filter ----

def elide_prefixes(joins, lang):
    return set(joins.get(lang, {}).get("elide", {}))


def drop_reason(w, lang, letters, elisions, joined=frozenset()):
    if not w:
        return "empty"
    if any(ch.isdigit() for ch in w):
        return "digit"
    if w[0] in "'-" or w.endswith("-"):
        return "edge_punct"
    if "'" in w and w not in joined:
        if lang not in ("fr", "it"):
            return "apostrophe"
        if "-" in w:
            return "apostrophe"
        head = w[:w.index("'") + 1]
        if head not in elisions and w != "aujourd'hui":
            return "apostrophe"
        if w.count("'") > 1:
            return "apostrophe"
    for ch in w:
        if ch in "'-":
            continue
        if ch not in ALPHA[lang]:
            return "not_alphabet"
        if ch not in letters:
            return "not_typable"
    if "-" in w:
        parts = w.split("-")
        if any(not p for p in parts):
            return "edge_punct"
        if any(parts[i + 1].startswith(parts[i]) for i in range(len(parts) - 1)):
            return "stutter"
    if w in MARKUP:
        return "markup"
    if "ĺ" in w or (lang in ("sv", "no", "da", "fi") and "â" in w):
        return "mojibake"
    if len(w) == 1 and w not in ONE_LETTER[lang]:
        return "single_letter"
    return None


def build(lang, fw_dir, ld_dir, joins, tiers, letters, slurs):
    path = os.path.join(fw_dir, lang + "_50k.txt")
    got = sha256(path)
    if got != FW_SHA[lang]:
        sys.exit("checksum mismatch: %s (%s)" % (path, got))
    stats = {"read": 0}
    words = {}                       # word -> [count, first rank]
    for i, line in enumerate(open(path, encoding="utf-8"), 1):
        w, n = line.rstrip("\n").split(" ")
        stats["read"] += 1
        nw = normalize(w, lang)
        if nw in words:
            words[nw][0] += int(n)
            stats["merged_case"] = stats.get("merged_case", 0) + 1
        else:
            words[nw] = [int(n), i]
    if lang == "tr":
        stats["upper_case_entries"] = sum(1 for line in open(path, encoding="utf-8") if line.split(" ")[0] != line.split(" ")[0].lower())
    j = joins.get(lang, {})
    added = 0
    last = set()                     # kept, ranked after every counted word (real words whose count went to a join)
    joined = set()                   # the English contractions made here (their apostrophe is kept)

    def count(w):
        return words.get(w, [0])[0]

    def add(w, n, rank):
        nonlocal added
        if n <= 0:
            return
        if w in words:
            words[w][0] += n
        else:
            words[w] = [n, rank]
            added += 1

    # Italian: a final apostrophe that stands for an accent (piu' is più)
    if j.get("accent"):
        moved = 0
        for w in [w for w in words if w.endswith("'") and len(w) > 2 and w[-2] in "aeiou" and w not in j.get("elide", {})]:
            stem, v = w[:-2], w[-2]
            options = [stem + a for a in {"a": "à", "e": "èé", "i": "ì", "o": "ò", "u": "ù"}[v] if stem + a in words]
            if options:
                best = max(options, key=count)
                add(best, words[w][0], words[w][1])
                del words[w]
                moved += 1
        stats["accent_apostrophe_merged"] = moved
    # English contractions from their two pieces
    if "suffix" in j:
        only = set(j["only_host"])
        keep_host = set(j["keep_host"])
        for suf, hosts in j["suffix"].items():
            left = count(suf)
            share = {}
            for h in hosts:                       # hosts that are only ever a contraction's first piece take theirs whole
                if h in only:
                    share[h] = min(count(h), left)
                    left -= share[h]
            rest = [h for h in hosts if h not in only]
            tot = sum(count(h) for h in rest)
            for h in rest:
                share[h] = min(count(h), left * count(h) // tot) if tot else 0
            for h in hosts:
                cw = h + suf
                joined.add(cw)
                add(cw, share[h], words.get(h, [0, 10 ** 6])[1])
                if h in only:
                    if h in keep_host:
                        last.add(h)
                    else:
                        words.pop(h, None)
                elif h in words:
                    words[h][0] -= share[h]
            words.pop(suf, None)
        for piece, whole in j["whole"].items():
            joined.add(whole)
            add(whole, count(piece), words.get(piece, [0, 10 ** 6])[1])
            words.pop(piece, None)
        merged = 0
        for bare, cw in j["merge"].items():
            if bare in words and cw in words:
                words[cw][0] += words.pop(bare)[0]
                merged += 1
        stats["apostrophe_spellings_merged"] = merged
    # French / Italian elisions joined to the next word
    if "elide" in j:
        for pre, nexts in j["elide"].items():
            nexts = list(dict.fromkeys(nexts))
            tot = sum(count(x) for x in nexts)
            for x in nexts:
                if tot and count(x):
                    add(pre + x, count(pre) * count(x) // tot, words.get(pre, [0, 10 ** 6])[1])
    stats["joined_words_added"] = added
    # the filter
    elisions = elide_prefixes(joins, lang)
    reasons = {}
    kept = {}
    for w, (n, r) in words.items():
        why = drop_reason(w, lang, letters, elisions, joined)
        if why:
            reasons[why] = reasons.get(why, 0) + 1
        else:
            kept[w] = [n, r]
    stats["dropped"] = dict(sorted(reasons.items()))
    # a bare spelling far rarer than an accented one (a missing accent) is merged into it
    groups = {}
    for w in kept:
        groups.setdefault(strip_accents(w), []).append(w)
    accent_merged = 0
    for base, g in groups.items():
        if base in kept and len(g) > 1 and len(base) >= ACCENT_MERGE_MIN_LEN:
            best = max((x for x in g if x != base), key=lambda x: kept[x][0])
            if kept[best][0] >= ACCENT_MERGE_RATIO * kept[base][0]:
                kept[best][0] += kept.pop(base)[0]
                last.discard(base)
                accent_merged += 1
    stats["accent_merged"] = accent_merged
    # flags
    t = tiers["lang"].get(lang, {})
    ld = set()
    for f in LD_OF[lang]:
        p = os.path.join(ld_dir, "lst_" + f)
        got = sha256(p)
        if got != LD_SHA[f]:
            sys.exit("checksum mismatch: %s (%s)" % (p, got))
        for line in open(p, encoding="utf-8"):
            x = lower(line.strip(), lang)
            if x and " " not in x:
                ld.add(x)
    unflag = set(b64words(t.get("unflag", "")))
    extra = set(b64words(t.get("extra", "")))
    roots = b64words(t.get("extra_roots", ""))
    # 2026-12-04: slurs are REMOVED, not flagged. Every list loses its own slurs and stems and those of every other
    # language (English slurs fill every language's subtitles, and the n-word's spellings and inflections show up in
    # other lists too), less the words ordinary in this language (its not_slur, its unflag: es negro = black, no fag =
    # subject).
    net = slur_net(slurs, lang)
    removed = {w: kept[w][0] for w in kept if is_slur(w, net, unflag)}
    for w in removed:
        del kept[w]
        last.discard(w)
    # fix round b4i (review): English swearing fills the subtitles of every language, so every other list takes en's
    # LDNOOBW words ("o") too, less the language's own ordinary words (its unflag list: sv slut = end, de dick = thick,
    # fr retard = late).
    cross_o = set()
    if lang != "en":
        cross_o = en_ldnoobw(ld_dir) - set(b64words(tiers["lang"]["en"].get("unflag", "")))
    flags = {}
    for w in kept:
        if ((w in ld or w in cross_o) and w not in unflag) or w in extra or any(w.startswith(x) for x in roots):
            flags[w] = "o"
    stats["flag_from_ldnoobw"] = sum(1 for w in kept if w in ld and w not in unflag)
    stats["flag_from_en"] = sum(1 for w in kept if w in cross_o and w not in ld and w not in unflag)
    stats["ldnoobw_not_flagged"] = sum(1 for w in kept if w in ld and w in unflag)
    stats["offensive"] = sum(1 for f in flags.values() if f == "o")
    stats["slurs_removed"] = len(removed)
    # rank: the count, then the first line it came from
    order = sorted((w for w in kept if w not in last), key=lambda w: (-kept[w][0], kept[w][1], w))
    order += sorted((w for w in kept if w in last), key=lambda w: (kept[w][1], w))
    stats["kept"] = len(order)
    return order, flags, stats, sorted(removed, key=lambda w: (-removed[w], w))


def en_ldnoobw(ld_dir):
    """The one-word entries of LDNOOBW's English list (checked against its pinned sha256)."""
    p = os.path.join(ld_dir, "lst_en")
    got = sha256(p)
    if got != LD_SHA["en"]:
        sys.exit("checksum mismatch: %s (%s)" % (p, got))
    out = set()
    for line in open(p, encoding="utf-8"):
        x = lower(line.strip(), "en")
        if x and " " not in x:
            out.add(x)
    return out


def file_text(lang, order, flags):
    head = [
        "#wl 1 %s %d" % (lang, len(order)),
        "# Wayfinder swipe typing word list, %s. One word per line, the most used first. After a TAB: o = offensive." % NAMES[lang],
        "# Slurs were removed. Adapted from FrequencyWords by Hermit Dave (content/2018/%s/%s_50k.txt," % (lang, lang),
        "# https://github.com/hermitdave/FrequencyWords, commit %s), licensed" % FW_COMMIT[:7],
        "# CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/); this file is CC BY-SA 4.0 too. Flags partly",
        "# from LDNOOBW (https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words, CC BY 4.0).",
        "# Changes and credits: WORDLISTS_NOTICE.txt and SOURCES.txt next to this file. Provided as is.",
    ]
    body = [w + ("\t" + flags[w] if w in flags else "") for w in order]
    return head + body


def write_gz(path, lines):
    data = "".join(line + "\n" for line in lines).encode("utf-8")
    buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=buf, compresslevel=9, mtime=0) as g:
        g.write(data)
    with open(path, "wb") as f:
        f.write(buf.getvalue())
    return len(data), len(buf.getvalue())


def update_sources(out_dir, lang, section):
    """SOURCES.txt: one "## <lang>" section per language, rewritten by that language's run only (the same as
    tools/ime_data/ime_data.py, which shares the head)."""
    path = os.path.join(out_dir, "SOURCES.txt")
    head = SOURCES_HEAD
    sections = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            text = f.read()
        current = None
        for line in text.split("\n"):
            if line.startswith("## "):
                current = line[3:].strip()
                sections[current] = []
            elif current is not None:
                sections[current].append(line)
        sections = {k: "\n".join(v).strip("\n") for k, v in sections.items()}
    sections[lang] = section.strip("\n")
    body = head + "".join("\n## " + k + "\n\n" + sections[k] + "\n" for k in sorted(sections))
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(body)


# The head of SOURCES.txt (tools/ime_data/ime_data.py writes the same one).
SOURCES_HEAD = ("Wayfinder Keyboard typing data (assets/ime)\n"
                "===========================================\n\n"
                "Made by tools/ime_data/ime_data.py (ja, zh) and tools/wordlists/build_wordlists.py (wl) from files\n"
                "downloaded by hand (each script never downloads). The licences and notices are in\n"
                "assets/THIRD_PARTY_NOTICES.txt; the word lists' own notice is assets/ime/WORDLISTS_NOTICE.txt.\n\n"
                "The data files in assets/ime are not covered by Wayfinder's licence (PolyForm Strict 1.0.0): each keeps\n"
                "its own licence, given below and in the notices, and you may copy, change and share them under it,\n"
                "including the copies inside the app.\n")


REVIEW_HEAD = """SLUR REVIEW for Wayfinder 1.5-beta4 swipe typing. LOCAL ONLY: never commit, push or post this file.
Slurs are REMOVED from the shipped word lists (decided 2026-12-04); offensive words stay, flagged "o" (hidden while
Block offensive words is on). The slur list itself is kept outside the repository.
How to read it:
- "== <lang> removed": the words the build took out of that language's list, most used first.
- "<lang> slur" / "slur_roots": the slur list (every list loses these, and any word starting with a stem).
- "<lang> not_slur" / "unflag": words kept because they are ordinary in that language (check they really are).
- "<lang> extra" / "extra_roots": words flagged "o" beyond the public list (LDNOOBW).
- "== wl_<lang> shipped": the words still shipped NEAR the lists, as word:rank:flag (o = offensive, - = ordinary):
  one letter away from a slur, sharing a slur's first five letters, starting with a stem, holding a slur or stem of
  five letters or more (a compound, accents ignored), kept as ordinary, or an LDNOOBW word. This is where a missed
  slur would show.
What to check per language: a slur still shipped (it must go: add it to the slur list and rebuild); an ordinary word
removed or flagged by mistake.
Generated %s by tools/wordlists/build_wordlists.py --review (slur list sha256 %s).
"""


def one_apart(a, b):
    """[a] and [b] differ by one letter (changed, added or removed)."""
    if a == b or abs(len(a) - len(b)) > 1:
        return False
    if len(a) == len(b):
        return sum(1 for x, y in zip(a, b) if x != y) == 1
    if len(a) > len(b):
        a, b = b, a
    i = 0
    while i < len(a) and a[i] == b[i]:
        i += 1
    return a[i:] == b[i + 1:]


def review(tiers, slurs, removed, out_dir, ld_dir, date):
    """What a native reader needs: the words each list lost, the hand lists in plain text, and what ships near them."""
    sys.stdout.reconfigure(encoding="utf-8")
    print(REVIEW_HEAD % (date, slurs["sha256"]))
    for lang in LANGS:
        print("== %s removed (%d): %s" % (lang, len(removed[lang]), " ".join(removed[lang])))
    print()
    for k in ("slur_roots", "not_slur"):
        if slurs["all"].get(k):
            print("all %s: %s" % (k, " ".join(sorted(slurs["all"][k]))))
    for lang in LANGS:
        own = slurs["lang"].get(lang, {})
        for k in ("slur", "slur_roots", "not_slur"):
            if own.get(k):
                print("%s %s: %s" % (lang, k, " ".join(sorted(own[k]))))
        t = tiers["lang"].get(lang, {})
        for k in ("unflag", "extra", "extra_roots"):
            if k in t:
                print("%s %s: %s" % (lang, k, " ".join(b64words(t[k]))))
    print()
    en = en_ldnoobw(ld_dir)
    every, stems = set(), set(slurs["all"].get("slur_roots", []))
    for t in slurs["lang"].values():
        every |= t.get("slur", set())
        stems |= set(t.get("slur_roots", []))
    heads = {w[:5] for w in every if len(w) >= 6}
    # review fix (2026-12-04): a compound ("old" + a slur, a slur + "pig") holds the slur inside, not at the start; the
    # accents are dropped on both sides (Greek moves the accent in a compound)
    inside = re.compile("|".join(sorted({re.escape(strip_accents(w)) for w in every | stems if len(w) >= 5},
                                        key=len, reverse=True)))
    keep_all = set(slurs["all"].get("not_slur", set()))
    for lang in LANGS:
        p = os.path.join(out_dir, "wl_%s.txt.gz" % lang)
        with gzip.open(p, "rt", encoding="utf-8") as f:
            rows = [line.rstrip("\n").split("\t") for line in f if not line.startswith("#")]
        ld = set()
        for code in LD_OF[lang]:
            for line in open(os.path.join(ld_dir, "lst_" + code), encoding="utf-8"):
                x = lower(line.strip(), lang)
                if x and " " not in x:
                    ld.add(x)
        kept_as = keep_all | slurs["lang"].get(lang, {}).get("not_slur", set()) | set(b64words(tiers["lang"].get(lang, {}).get("unflag", "")))
        by_len = {}
        for s_ in every:
            if len(s_) >= 5:                   # one letter from a shorter slur is mostly noise (it hits common words like cook, cool, moon)
                by_len.setdefault(len(s_), []).append(s_)

        def near(w):
            if w in every or w in en or w in ld or w in kept_as or any(w.startswith(x) for x in stems):
                return True
            if len(w) >= 5 and w[:5] in heads:
                return True
            if inside.search(strip_accents(w)):
                return True
            if len(w) >= 4:
                for n in (len(w) - 1, len(w), len(w) + 1):
                    if any(one_apart(w, s_) for s_ in by_len.get(n, ())):
                        return True
            return False
        hits = ["%s:%d:%s" % (r[0], i + 1, r[1] if len(r) > 1 else "-") for i, r in enumerate(rows) if near(r[0])]
        print("== wl_%s shipped (%d words near the lists)" % (lang, len(hits)))
        print(" ".join(hits))


def main(argv):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fw")
    p.add_argument("--ldnoobw")
    p.add_argument("--out")
    p.add_argument("--layouts", default=os.path.join(HERE, "..", "..", "app", "src", "main", "java", "app", "wayfinder",
                                                     "keyboard", "KeyboardLayouts.kt"))
    p.add_argument("--date", default="2026-12-04")
    p.add_argument("--slurs", help="the slur list (JSON, base64 words), kept outside the repository: required")
    p.add_argument("--review", action="store_true")
    a = p.parse_args(argv)
    tiers = json.load(open(os.path.join(HERE, "tiers.b64.json"), encoding="utf-8"))
    joins = json.load(open(os.path.join(HERE, "joins.json"), encoding="utf-8"))
    slurs = load_slurs(a.slurs)
    if not (a.fw and a.ldnoobw and a.out):
        p.error("--fw, --ldnoobw and --out are needed (with --review too: it rebuilds in memory to list what was removed)")
    # MANIFEST.tsv of the download must agree with the pinned checksums
    man = {}
    for line in open(os.path.join(a.fw, "MANIFEST.tsv"), encoding="utf-8").read().splitlines()[1:]:
        cols = line.split("\t")
        man[cols[0]] = cols[3]
        if FW_COMMIT not in cols[1]:
            sys.exit("MANIFEST.tsv: %s is not from commit %s" % (cols[0], FW_COMMIT))
    for lang, s in FW_SHA.items():
        if man.get(lang + "_50k.txt") != s:
            sys.exit("MANIFEST.tsv disagrees for %s" % lang)
    layouts = layout_letters(a.layouts)
    table = []
    total_plain = total_gz = 0
    stats_all = {}
    removed_all = {}
    for lang in LANGS:
        letters = set.intersection(*[layouts[l] for l in LAYOUTS_OF[lang]])
        order, flags, stats, removed_all[lang] = build(lang, a.fw, a.ldnoobw, joins, tiers, letters, slurs)
        if a.review:
            continue
        plain, gz = write_gz(os.path.join(a.out, "wl_%s.txt.gz" % lang), file_text(lang, order, flags))
        total_plain += plain
        total_gz += gz
        stats_all[lang] = stats
        table.append((lang, len(order), stats["offensive"], stats["slurs_removed"], plain, gz))
        print(lang, json.dumps(stats, ensure_ascii=False), plain, gz)
    if a.review:
        review(tiers, slurs, removed_all, a.out, a.ldnoobw, a.date)
        return
    rows = "\n".join("wl_%s.txt.gz: %s words (%s offensive, %s slurs removed); %s bytes of text, %s gzip'd"
                     % (l, format(n, ","), o, s, format(pl, ","), format(g, ",")) for l, n, o, s, pl, g in table)
    sums = "\n".join("  %s  %s_50k.txt" % (FW_SHA[l], l) for l in LANGS)
    ldsums = "\n".join("  %s  lst_%s" % (LD_SHA[f], f) for f in sorted(LD_SHA))
    section = """
%s
All %d files: %s bytes of text, %s gzip'd (the APK stores them unpacked and deflated, about as small).

Source: FrequencyWords by Hermit Dave (https://github.com/hermitdave/FrequencyWords),
commit %s, files content/2018/<lang>/<lang>_50k.txt
(the "no" list for the Norsk layout; Svenska / Suomi glides with sv and fi), downloaded by hand on %s.
Content licence: CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/), as the FrequencyWords README states. The counts come from the
OpenSubtitles2018 corpus of OPUS (http://www.opensubtitles.org/; P. Lison and J. Tiedemann, 2016, "OpenSubtitles2016:
Extracting Large Parallel Corpora from Movie and TV Subtitles", LREC 2016). These adapted files are licensed under
CC BY-SA 4.0 (see WORDLISTS_NOTICE.txt). Not made: uk (about 43 %% of that list is Russian), ar and he (no swipe).

Flags: LDNOOBW (https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words),
commit %s, CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/):
its one-word entries of the language (fr with fr-CA-u-sd-caqc, pt for pt_br) and, for every other list, of
English (English swearing is common in every language's subtitles) mark a word "o", except a few with an
ordinary everyday sense in that language; plus Wayfinder's own short lists (el, and stems for ru and pl),
in tools/wordlists/tiers.b64.json.
Slurs: removed from every list, not flagged: each language's own slurs and stems, and those of every other
language (English slurs are common in every language's subtitles), except words that are ordinary in that
language (Spanish negro = black). Wayfinder's slur list, started from LDNOOBW and completed by hand, is kept
outside the repository so the source tree does not carry it.

Filters: lower case (Turkish with its own rule: I to ı, İ to i, so İyi and iyi merge), NFC, the apostrophes ` ʼ ’ as ';
dropped: words with a digit, starting with ' or -, ending with -, stutters (w-what), markup (apos, quot, amp, nbsp, gt,
lt), mojibake, one-letter pieces (only the one-letter words of the language are kept), and every word with a letter
outside the language's alphabet or one its layout cannot type (keys, long-press options; for fr both fr_CA and fr_FR):
so the Latin words of the el and ru lists go. Apostrophes are kept only in French and Italian elisions (j', l', c'est,
l'ho) and aujourd'hui, and in the English contractions built here. Duplicates are merged (counts added).
Joined (the tokenizer had split them): English contractions made from their pieces (don + 't: don't; the suffix's
count shared among its words in proportion to their counts; didn, isn and the like dropped, don kept last), o'clock,
ma'am and y'all, and spellings without the apostrophe (dont, im) merged into them; French and Italian elisions joined
to a fixed list of next words (j'ai, c'est, qu'il, l'ho, c'è), each elision's count shared the same way; Italian
piu', perche' and the like merged into più, perché. A spelling without accents at least %d times rarer than an accented
one, %d letters or more, is merged into it (eleve into élève; si and sí both stay). Names are kept.
Line order = rank (count, then the source line); the counts are not shipped.
Changes: lower-cased, filtered, merged and joined as above, slurs removed, re-ranked, offensive words flagged,
shipped as a ranked list without the counts.

Input checksums (sha256, file names as given to the script):
%s
%s
""" % (rows, len(LANGS), format(total_plain, ","), format(total_gz, ","), FW_COMMIT, a.date, LD_COMMIT,
       ACCENT_MERGE_RATIO, ACCENT_MERGE_MIN_LEN, sums, ldsums)
    update_sources(a.out, "wl", section)
    print("total", total_plain, total_gz)


if __name__ == "__main__":
    main(sys.argv[1:])
