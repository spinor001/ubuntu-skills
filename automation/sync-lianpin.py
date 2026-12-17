"""Private backup and separate sanitized public export."""
import base64
import hashlib
import json
import os
from pathlib import Path
import stat
import subprocess
import sys

REPO = "spinor001/ubuntu-skills"
FILES = ("frequency.tsv", "imported.tsv", "memory.tsv")
QUERY = """query {
  repository(owner:"spinor001",name:"ubuntu-skills") {
    databaseId nameWithOwner visibility
    ref(qualifiedName:"refs/heads/main") {target {
      oid ... on Commit {tree {entries {name object {
        ... on Tree {entries {name oid}}
      }}}}
    }}
  }
}"""
COMMIT = """mutation($input: CreateCommitOnBranchInput!) {
  createCommitOnBranch(input:$input) {commit {oid}}
}"""


def api(query, **variables):
    result = subprocess.run(
        ["gh", "api", "--hostname", "github.com", "graphql", "--input", "-"],
        input=json.dumps(dict(query=query, variables=variables)), text=True,
        capture_output=True, timeout=60)
    if result.returncode:
        sys.exit("GitHub request failed. Check connectivity and gh auth status.")
    response = json.loads(result.stdout)
    if response.get("errors"):
        sys.exit("GitHub rejected the request.")
    return response["data"]


def remote(public=False):
    query = QUERY.replace('name:"ubuntu-skills"', 'name:"lianpin"') if public else QUERY
    repo = api(query)["repository"]
    target = ((1500084139, "spinor001/lianpin", "PUBLIC") if public else
              (1498651537, REPO, "PRIVATE"))
    if not repo or (repo["databaseId"], repo["nameWithOwner"], repo["visibility"]) != target:
        sys.exit("Stopped: repository identity or visibility mismatch.")
    head = repo["ref"]["target"]
    for entry in head["tree"]["entries"]:
        if entry["name"] == "lianpin-records":
            return head["oid"], {item["name"]: item["oid"] for item in entry["object"]["entries"]}
    return head["oid"], {}


def read_records():
    root = Path(os.getenv("XDG_DATA_HOME") or Path.home() / ".local/share") / "lianpin"
    records = {}
    for name in FILES:
        path = root / name
        try:
            fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        except FileNotFoundError:
            continue
        with os.fdopen(fd, "rb") as stream:
            info = os.fstat(fd)
            if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid():
                sys.exit("Unsafe source file.")
            data = stream.read()
        if not data:
            continue
        records[name] = data
    if not records:
        sys.exit("No local records found.")
    return records


def upload(files, public=False):
    target = "spinor001/lianpin" if public else REPO
    additions, hashes = [], {}
    head, existing = remote(public)
    if public and set(files) != {"summary.json"}:
        sys.exit("Unexpected public file list.")
    if public:
        payload = json.loads(files.get("summary.json", b"{}"))
        if (set(payload) != {"frequency", "memory", "imported"} or
                any(set(row) != {"entries", "total"} or
                    any(type(value) is not int or value < 0 for value in row.values())
                    for row in payload.values())):
            sys.exit("Invalid public summary.")
        files = {"summary.json": (json.dumps(payload, indent=2) + "\n").encode()}
    if public and set(existing) - {"summary.json"}:
        sys.exit("Unexpected public file list.")
    for name, data in files.items():
        oid = hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest()
        hashes[name] = oid
        if existing.get(name) != oid:
            additions.append(dict(path="lianpin-records/" + name,
                                  contents=base64.b64encode(data).decode("ascii")))
    if not hashes:
        sys.exit("No local records found.")
    if not additions:
        print(target, "Already synced.")
        return
    if remote(public)[0] != head:
        sys.exit("Remote changed. Retry later.")
    api(COMMIT, input=dict(branch=dict(repositoryNameWithOwner=target, branchName="main"),
                           expectedHeadOid=head, message=dict(headline="更新联拼匿名统计" if public else "同步联拼个人输入统计"),
                           fileChanges=dict(additions=additions)))
    if not hashes.items() <= remote(public)[1].items():
        sys.exit("Backup verification failed.")
    print(target, "Verified updated files:", len(additions))


# Build a numeric summary. Never copy input strings, spellings or word pairs.
def summarize(records):
    result = {}
    for name in ("frequency.tsv", "imported.tsv", "memory.tsv"):
        rows = records.get(name, b"").splitlines()
        count = 0
        for row in rows:
            fields = row.split(b"\t")
            if len(fields) != 3 or not fields[-1].isdigit() or len(fields[-1]) > 7:
                raise ValueError("Invalid local record format")
            count += int(fields[-1])
        result[name[:-4]] = {"entries": len(rows), "total": count}
    return (json.dumps(result, indent=2) + "\n").encode()


def main():
    records = read_records()
    upload(records)
    if set(records) == set(FILES):
        upload({"summary.json": summarize(records)}, public=True)


if __name__ == "__main__":
    main()
