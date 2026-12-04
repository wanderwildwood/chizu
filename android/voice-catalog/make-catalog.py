#!/usr/bin/env python3
"""Makes app/src/main/assets/voices.json, the voices Atlas offers for spoken directions.

A voice is listed only when (1) the Piper project's model card names a license that lets anyone
pass the recordings on (public domain, CC0, CC BY, CC BY-SA, Apache-2.0, Unlicense), (2) it was
not trained on top of a voice without one (Lessac is research-only; Ryan is non-commercial;
Amy, Danny and the other Mycroft voices have no stated license), (3) sherpa-onnx publishes a
package of it with a checksum, and (4) Atlas has the words for spoken directions in its language.
Every listed voice names its license on the phone. Run it again to refresh the list; it needs the
network (Hugging Face and the GitHub API) and writes nothing else.
"""
import json, os, re, sys, unicodedata, urllib.parse, urllib.request

HF = "https://huggingface.co/rhasspy/piper-voices/resolve/main/"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/assets/voices.json")
OK = re.compile(r"^(CC0|CC0 1\.0 Universal|public domain|CC[- ]BY[- ]4\.0|CC BY 4\.0.*|Creative Commons Attribution 4\.0.*"
                r"|https?://creativecommons\.org/licenses/by/[34]\.0/?|Apache 2\.0|https://www\.apache\.org/licenses/LICENSE-2\.0\.txt"
                r"|Attribution-ShareAlike 4\.0 International|CC-BY-SA[- ]4\.0 International|https?://creativecommons\.org/licenses/by-sa/4\.0/?"
                r"|CC BY-SA 3\.0 ES|http://unlicense\.org)$", re.I)
BAD_BASE = re.compile(r"lessac|ryan|\bamy\b|danny|mimic|mycroft", re.I)
GOOD_BASE = re.compile(r"rdh base|hifi_tts_92|Kristin|bryce|thorsten|reginute1|talesyntese|irina|Ganji|Amir", re.I)
# Piper's language code -> the language Atlas speaks directions in (libs/platform/languages.hpp).
ATLAS = {"ca_ES", "cs_CZ", "da_DK", "de_DE", "en_GB", "en_US", "es_ES", "es_MX", "eu_ES", "fa_IR", "fi_FI", "fr_FR",
         "hu_HU", "it_IT", "lv_LV", "lt_LT", "nl_BE", "nl_NL", "no_NO", "pl_PL", "pt_BR", "pt_PT", "ro_RO", "ru_RU",
         "sk_SK", "sv_SE", "uk_UA", "vi_VN", "zh_CN", "tr_TR", "el_GR", "sr_RS", "ar_JO", "hi_IN", "sw_CD"}
TAG = {"no_NO": "nb-NO"}
# Names that are a recording set's, not a person's, shown as people know them.
NAMES = {"libritts": "LibriTTS", "ljspeech": "LJ Speech", "vctk": "VCTK", "nst": "NST", "upc_ona": "Ona",
         "upc_pau": "Pau", "upmc": "UPMC", "siwis": "SIWIS", "vais1000": "VAIS-1000", "ukrainian_tts": "Ukrainian TTS",
         "thorsten_emotional": "Thorsten (emotional)", "northern_english_male": "Northern English (male)",
         "carlfm": "Carl", "davefx": "Dave", "darkman": "Darkman", "talesyntese": "Talesyntese"}

def get(url):
    return urllib.request.urlopen(url, timeout=60).read()

def plain(s):
    return unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode()

def main():
    voices = json.loads(get(HF + "voices.json"))
    rel = json.loads(get("https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/tags/tts-models"))
    assets, page = {}, 1
    while True:
        batch = json.loads(get(f"https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/{rel['id']}/assets?per_page=100&page={page}"))
        if not batch: break
        for a in batch: assets[a["name"]] = a
        page += 1
    out = []
    for key in sorted(voices):
        d = voices[key]
        code = d["language"]["code"]
        if code not in ATLAS: continue
        card_path = next((f for f in d["files"] if f.endswith("MODEL_CARD")), None)
        if not card_path: continue
        card = get(HF + urllib.parse.quote(card_path)).decode()
        lics = [x.strip() for x in re.findall(r"License:\s*(.+)", card) if x.strip()]
        if not lics or not all(OK.match(x) for x in lics): continue
        m = re.search(r"## Training(.*?)(\n## |\Z)", card, re.S)
        training = m.group(1) if m else ""
        if BAD_BASE.search(training): continue
        ft = re.search(r"fine-?tuned from (.{0,80})", training, re.I)
        if ft and not GOOD_BASE.search(ft.group(1)): continue
        pkg = assets.get(f"vits-piper-{plain(key)}.tar.bz2")
        if not pkg or not (pkg.get("digest") or "").startswith("sha256:"): continue
        onnx = next(f for f in d["files"] if f.endswith(".onnx"))
        sample = HF + urllib.parse.quote(onnx.rsplit("/", 1)[0] + "/samples/speaker_0.mp3")
        try:
            urllib.request.urlopen(urllib.request.Request(sample, method="HEAD"), timeout=30)
        except Exception:
            sample = ""
        out.append({
            "id": pkg["name"][:-len(".tar.bz2")],
            "lang": TAG.get(code, code.replace("_", "-")),
            "speaker": NAMES.get(d["name"], d["name"].replace("_", " ").title()),
            "quality": d["quality"].replace("_", " "),
            "url": pkg["browser_download_url"],
            "sha256": pkg["digest"][len("sha256:"):],
            "bytes": pkg["size"],
            "sample": sample,
            "license": "; ".join(lics),
        })
        print(f"{out[-1]['lang']:6} {key}", file=sys.stderr)
    with open(OUT, "w") as f:
        json.dump(out, f, ensure_ascii=False, indent=0)
        f.write("\n")
    print(f"{len(out)} voices -> {OUT}", file=sys.stderr)

main()
