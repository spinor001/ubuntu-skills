"""One-way daily backup. Only the three aggregate files may leave the machine."""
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


def remote():
    repo = api(QUERY)["repository"]
    if not repo or (repo["databaseId"], repo["nameWithOwner"], repo["visibility"]) != (
            1498651537, REPO, "PRIVATE"):
        sys.exit("Stopped: private backup repository identity or visibility mismatch.")
    head = repo["ref"]["target"]
    for entry in head["tree"]["entries"]:
        if entry["name"] == "lianpin-records":
            return head["oid"], {item["name"]: item["oid"] for item in entry["object"]["entries"]}
    return head["oid"], {}


def main():
    root = Path(os.getenv("XDG_DATA_HOME") or Path.home() / ".local/share") / "lianpin"
    additions, hashes = [], {}
    head, existing = remote()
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
        oid = hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest()
        hashes[name] = oid
        if existing.get(name) != oid:
            additions.append(dict(path="lianpin-records/" + name,
                                  contents=base64.b64encode(data).decode("ascii")))
    if not hashes:
        sys.exit("No local records found.")
    if not additions:
        print("Already synced.")
        return
    if remote()[0] != head:
        sys.exit("Remote changed. Retry later.")
    api(COMMIT, input=dict(branch=dict(repositoryNameWithOwner=REPO, branchName="main"),
                           expectedHeadOid=head, message=dict(headline="同步联拼个人输入统计"),
                           fileChanges=dict(additions=additions)))
    if not hashes.items() <= remote()[1].items():
        sys.exit("Backup verification failed.")
    print("Verified updated files:", len(additions))


if __name__ == "__main__":
    main()
