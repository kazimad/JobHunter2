#!/usr/bin/env python3
"""Find the links of the 30 labelled vacancies.

Reads the database of ~/job-hunter (read-only) and writes evals/private/links.json (git-ignored): {"01": "https://..."}.
"""
import json
import sqlite3
from pathlib import Path

PRIVATE = Path(__file__).resolve().parent / "private"
DB = Path.home() / "job-hunter" / "data" / "jobs.sqlite"

sample = json.loads((PRIVATE / "sample.json").read_text())
with sqlite3.connect(f"file:{DB}?mode=ro", uri=True) as db:
    urls = {job["id"]: db.execute("select url from jobs where key = ?", (job["key"],)).fetchone() for job in sample}
links = {number: row[0] for number, row in urls.items() if row and row[0]}
(PRIVATE / "links.json").write_text(json.dumps(links, indent=2) + "\n")
print(f"{len(links)} of {len(sample)} links: {PRIVATE / 'links.json'}")
