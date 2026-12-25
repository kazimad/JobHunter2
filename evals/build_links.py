#!/usr/bin/env python3
"""Find the links, the titles and the companies of the 30 labelled vacancies.

Reads the database of ~/job-hunter (read-only) and writes to evals/private/ (git-ignored):
  links.json  {"01": "https://..."}
  names.json  {"01": {"title": "...", "company": "..."}}, the right answers: the old project got them from the sites
"""
import json
import sqlite3
from pathlib import Path

PRIVATE = Path(__file__).resolve().parent / "private"
DB = Path.home() / "job-hunter" / "data" / "jobs.sqlite"

links, names = {}, {}
with sqlite3.connect(f"file:{DB}?mode=ro", uri=True) as db:
    for job in json.loads((PRIVATE / "sample.json").read_text()):
        row = db.execute("select url, title, company from jobs where key = ?", (job["key"],)).fetchone()
        if row:
            links[job["id"]] = row[0]
            names[job["id"]] = {"title": row[1], "company": row[2]}
for name, data in (("links", links), ("names", names)):
    (PRIVATE / f"{name}.json").write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")
print(f"{len(links)} vacancies: {PRIVATE / 'links.json'}, {PRIVATE / 'names.json'}")
