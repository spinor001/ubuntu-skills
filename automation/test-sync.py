"""Offline checks using artificial records only."""
import json
from pathlib import Path
import runpy

sync = runpy.run_path(str(Path(__file__).with_name("sync-lianpin.py")))
fake = {k: b"example\tprivateword\t3\n" for k in sync["FILES"]}
summary = sync["summarize"](fake)
assert json.loads(summary) == {k[:-4]: {"entries": 1, "total": 3} for k in fake}
assert b"privateword" not in summary and b"example" not in summary
env = sync["upload"].__globals__
env["api"] = lambda *a, **kw: {"repository": None}
for mode in (True, False):
    try:
        sync["remote"](mode)
    except SystemExit:
        continue
    raise AssertionError("Repository verification failed")
env["remote"] = lambda public: ("abc", {})
try:
    sync["upload"](fake, public=True)
except SystemExit:
    pass
else:
    raise AssertionError("Unexpected public path allowed")
for invalid in (b'{"secret":"privateword"}', summary.replace(b'3', b'"privateword"')):
    try:
        sync["upload"]({"summary.json": invalid}, public=True)
    except SystemExit:
        continue
    raise AssertionError("Unsafe public payload accepted")
print("Offline checks passed")
