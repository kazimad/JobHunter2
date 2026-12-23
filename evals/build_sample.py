#!/usr/bin/env python3
"""Pick 30 varied vacancies for manual labelling.

Reads the database of ~/job-hunter (read-only) and writes to evals/private/ (git-ignored):
  vacancies/NN.txt  text to label, the same text the model will get
  sample.json       where each vacancy came from; the labelling form does not show it

The regular expressions below only make the sample varied. They are not labels.
"""
import argparse
import json
import random
import re
import sqlite3
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent
PRIVATE = ROOT / "private"
DB = Path.home() / "job-hunter" / "data" / "jobs.sqlite"

SIZE = 30
SEED = 20261223
MAX_PER_SOURCE = 5
MIN_LEN, MAX_LEN = 800, 7500

DEV_TITLE = re.compile(r"engineer|developer|programist|software|devops|android", re.I)
MOBILE_TITLE = re.compile(r"android|kotlin|mobile|\bkmp\b", re.I)
SKIP_TITLE = re.compile(r"\b(?:intern(?:ship)?|trainee|student|junior|staż\w*|praktyk\w*|manager|qa|tester|prompt)\b", re.I)

SIGNALS = {
    "b2b": r"\bb2b\b|contractor|freelanc",
    "employment": r"umow\w+ o prac|\buop\b|employment contract|contract of employment|permanent (?:contract|employment)",
    "office": r"hybrid|hybryd|in[- ]office|on-?site|days? (?:a|per) week in|biur[aoz]",
    "rate": r"\d[\d ,.]{1,8}\s*(?:-|–|to|do)?\s*[\d ,.]*\s*(?:PLN|EUR|USD|zł|€|GBP|£)|[$€£]\s?\d",
    "polish": r"\bpolish\b|język\w* polsk|polskiego|\bpl (?:[abc][12]|native)\b",
    "region": r"must be (?:based|located)|authori[sz]ed to work|based in|residen(?:t|ce|cy)|(?:us|usa|eu|uk|poland) only|anywhere|worldwide",
    "part_time": r"\bpart[- ]time\b|\b[123]\d\s*(?:hours|hrs|h|godz\w*)\s*(?:/|per|a|w|na)?\s*(?:week|tydz\w*|tygodni\w*)",
    "hours": r"\b[1-4]\d\s*(?:hours|hrs|h|godz\w*)\s*(?:/|per|a|w|na)?\s*(?:week|tydz\w*|tygodni\w*)",
    "exclusivity": r"outside employment|moonlight\w*|wyłącznoś\w*|zakaz\w* konkurencji|exclusive (?:engagement|employment|cooperation)",
}
SIGNALS = {name: re.compile(rx, re.I) for name, rx in SIGNALS.items()}

RARE = {"part_time", "hours", "exclusivity"}

# How many of the 30 vacancies must have each property (at least).
QUOTAS = {
    "lang:pl": 10, "lang:en": 18,
    "old:kept": 12, "old:rejected": 14,
    "b2b": 10, "employment": 6, "office": 8, "rate": 10, "polish": 8, "region": 8,
    "part_time": 5, "hours": 4, "exclusivity": 1, "sparse": 5, "mobile": 24,
}


def language(text):
    """'en', 'pl' or '' for anything else."""
    if len(re.findall("[а-яіїєґ]", text, re.I)) > 100:
        return ""
    counts = {
        "en": len(re.findall(r"\b(?:the|and|with|for|you|our)\b", text, re.I)),
        "pl": len(re.findall(r"\b(?:w|oraz|się|dla|na|jest|pracy|doświadczenie)\b", text, re.I)),
        "": len(re.findall(r"\b(?:de|para|com|uma|los|und|mit|les|des)\b", text, re.I)),
    }
    return max(counts, key=counts.get)


def page_text(job):
    """Listing fields plus description: roughly what a person copies from the vacancy page."""
    languages = ", ".join(
        " ".join(str(x) for x in (l.get("code"), l.get("level"), "(nice to have)" if l.get("type") == "NICE" else "") if x)
        for l in job.get("languages") or [])
    header = [("Title", job.get("title")), ("Company", job.get("company")), ("Location", job.get("location")),
              ("Salary", job.get("salary")), ("Languages", languages), ("Skills", ", ".join(job.get("skills") or []))]
    # Only these boards publish the work mode as a separate field on the page.
    if job.get("source") in ("justjoin", "nofluffjobs", "solidjobs"):
        header.insert(3, ("Work mode", job.get("workplace")))
    description = re.sub(r"\n{3,}", "\n\n", (job.get("description") or "").strip())
    return "\n".join(f"{k}: {v}" for k, v in header if v) + "\n\n" + description + "\n"


def load_pool():
    db = sqlite3.connect(f"file:{DB}?mode=ro&immutable=1", uri=True)
    pool, seen = [], set()
    for key, source, status, reason, data in db.execute("select key, source, status, reason, data from jobs order by key"):
        job = json.loads(data)
        title, body = job.get("title") or "", job.get("description") or ""
        # 'discovery' stores a summary of the page, not its text
        if source == "discovery" or not MIN_LEN <= len(body) <= MAX_LEN:
            continue
        if not DEV_TITLE.search(title) or SKIP_TITLE.search(title):
            continue
        if re.search(r"\bios\b", title, re.I) and not re.search("android|kotlin", title, re.I):
            continue
        text = page_text(job)
        lang = language(body)
        tags = {name for name, rx in SIGNALS.items() if rx.search(text)}
        mobile = bool(MOBILE_TITLE.search(title))
        # Vacancies outside mobile are taken only for the rare fields
        if not lang or not (mobile or tags & RARE):
            continue
        company = re.sub(r"[\W_]", "", (job.get("company") or "").lower())[:8]  # "Acmesoft" = "ACMESOFT S.A."
        # A long title repeated on another board is the same vacancy, even if the company name differs
        long_title = re.sub(r"\W", "", title.lower())
        long_title = long_title if len(long_title) > 30 else ""
        if long_title in seen or company in seen and not tags & RARE:
            continue
        seen.update({company, long_title} - {""})
        tags.add(f"lang:{lang}")
        tags.add("old:rejected" if status == "rejected" else "old:kept")
        if mobile:
            tags.add("mobile")
        if len(tags & {"b2b", "employment", "rate", "polish", "part_time", "hours"}) <= 1:
            tags.add("sparse")
        pool.append({"key": key, "source": source, "company": company, "old_status": status, "old_reason": reason,
                     "tags": sorted(tags), "text": text})
    return pool


def penalty(sample):
    tags = Counter(t for v in sample for t in v["tags"])
    sources = Counter(v["source"] for v in sample)
    companies = Counter(v["company"] for v in sample)
    return (sum(max(0, need - tags[t]) for t, need in QUOTAS.items())
            + sum(max(0, n - MAX_PER_SOURCE) for n in sources.values())
            + 5 * sum(n - 1 for n in companies.values()))


def pick(pool, rng):
    """Random sample, then random swaps until every quota is met."""
    best = rng.sample(pool, SIZE)
    score = penalty(best)
    for _ in range(60000):
        if score == 0:
            break
        candidate = rng.choice(pool)
        if candidate in best:
            continue
        trial = list(best)
        trial[rng.randrange(SIZE)] = candidate
        trial_score = penalty(trial)
        if trial_score <= score:
            best, score = trial, trial_score
    rng.shuffle(best)
    return best, score


def main():
    args = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    args.add_argument("--force", action="store_true", help="replace the existing sample")
    force = args.parse_args().force
    if (PRIVATE / "labels.json").exists():
        sys.exit("evals/private/labels.json exists: a new sample would not match these labels. Move the file away first.")
    if (PRIVATE / "sample.json").exists() and not force:
        sys.exit("The sample exists. Use --force to replace it.")

    pool = load_pool()
    sample, score = pick(pool, random.Random(SEED))
    folder = PRIVATE / "vacancies"
    folder.mkdir(parents=True, exist_ok=True)
    for old in folder.glob("[0-9][0-9].txt"):
        old.unlink()
    meta = []
    for number, vacancy in enumerate(sample, 1):
        vacancy_id = f"{number:02d}"
        (folder / f"{vacancy_id}.txt").write_text(vacancy.pop("text"), encoding="utf-8")
        meta.append({"id": vacancy_id, **vacancy})
    (PRIVATE / "sample.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    tags = Counter(t for v in meta for t in v["tags"])
    print(f"pool: {len(pool)}, picked: {len(meta)}, unmet quotas: {score}")
    for tag, need in QUOTAS.items():
        print(f"  {tag:14} {tags[tag]:3} (need {need})")
    print("  sources:", dict(Counter(v["source"] for v in meta).most_common()))


if __name__ == "__main__":
    main()
