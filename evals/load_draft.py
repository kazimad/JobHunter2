#!/usr/bin/env python3
"""Put draft answers into the labelling form.

Reads evals/private/draft-*.json, writes evals/private/labels.json. Never changes a vacancy that already has a label.
BLIND vacancies stay empty: the owner labels them from scratch, and the difference shows how much the draft can be trusted.
"""
import json
import random
import sys
from pathlib import Path

from label import LABELS, PRIVATE, check, load_labels, load_vacancies, schema

BLIND = 5
SEED = 20261223


def main():
    drafts = {}
    for path in sorted(PRIVATE.glob("draft-*.json")):
        drafts.update(json.loads(path.read_text(encoding="utf-8")))
    vacancies = load_vacancies()
    field_ids = {f["id"] for f in schema["fields"]}
    problems = [f"{i}: no draft" for i in vacancies if i not in drafts]
    for i, draft in drafts.items():
        error = check(draft, vacancies[i])
        missing = field_ids - set(draft["fields"])
        if error or missing:
            problems.append(f"{i}: {error or 'missing ' + ', '.join(sorted(missing))}")
    if problems:
        sys.exit("\n".join(problems))

    # The owner really applied to these vacancies. A rejection by the old rules is not the owner's opinion.
    sample = {v["id"]: v for v in json.loads((PRIVATE / "sample.json").read_text(encoding="utf-8"))}
    blind = set(random.Random(SEED).sample(sorted(vacancies), BLIND))
    labels = load_labels()
    added = 0
    for i in sorted(vacancies):
        if i in labels:
            continue
        verdict = "fit" if sample[i]["old_status"] == "applied" else None
        if i in blind:
            labels[i] = {"fields": {}, "verdict": None, "note": "", "blind": True}
        else:
            labels[i] = {"fields": drafts[i]["fields"], "verdict": verdict, "note": "", "draft": True, "checked": False,
                         "doubt": drafts[i].get("doubt", "")}
        added += 1
    LABELS.write_text(json.dumps(dict(sorted(labels.items())), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"added {added}, blind: {', '.join(sorted(blind))}")


if __name__ == "__main__":
    main()
