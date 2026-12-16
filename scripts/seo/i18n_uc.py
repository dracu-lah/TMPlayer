#!/usr/bin/env python3
"""Write the use-cases hub translations of one language into its catalog.
Usage: i18n_uc.py <tag> <file with 42 lines in the order of KEYS>"""
import json, subprocess, sys, tempfile
from pathlib import Path
KEYS = ["title","social_title","description","crumb","h1","h1__em1","lede","cases_h","cases_sub",
 "case_wedding_h","case_wedding_p","case_family_h","case_family_p","case_trip_h","case_trip_p",
 "case_class_h","case_class_p","case_workout_h","case_workout_p","case_event_h","case_event_p",
 "case_shared_h","case_shared_p","where_h","where_sub","where_tv_h","where_tv_p","where_cast_h","where_cast_p",
 "where_pc_h","where_pc_p","where_phone_h","where_phone_p","where_web_h","where_web_p","where_offline_h","where_offline_p",
 "own_h","own_p","more","more__a1","card"]
tag, src = sys.argv[1], sys.argv[2]
lines = [x.strip() for x in Path(src).read_text(encoding="utf8").splitlines() if x.strip()]
assert len(lines) == len(KEYS), (len(lines), len(KEYS))
v = dict(zip(KEYS, lines))
assert "{em1}" in v["h1"] and "{a1}" in v["more"], tag
for k in ("title", "social_title"): assert len(v[k]) <= 70, (k, len(v[k]))
assert len(v["description"]) <= 170, len(v["description"])
for bad in ("—", "–"): assert not any(bad in s for s in lines), "dash"
ld = {"use_cases_14a2": v["crumb"], "watch_your_own_telegram_cf6d": v["social_title"], "wedding_family_and_trip_9d2b": v["description"]}
out = Path(tempfile.mkdtemp()) / "x.json"
out.write_text(json.dumps({"guide_use_cases": v, "ld": ld}, ensure_ascii=False), encoding="utf8")
subprocess.check_call([sys.executable, str(Path(__file__).with_name("i18n_merge.py")), tag, str(out)])
