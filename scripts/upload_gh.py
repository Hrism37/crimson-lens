#!/usr/bin/env python3
"""Upload the local project tree to GitHub using the Git Data API via `gh api`."""
import base64
import json
import os
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = os.environ.get("GH_REPO", "Hrism37/crimson-lens")
BRANCH = os.environ.get("GH_BRANCH", "main")
EXCLUDE_DIRS = {".git", "build", ".gradle", ".idea", "dist", "captures"}


def gh(args, input_obj=None):
    cmd = ["gh", "api"] + args
    data = json.dumps(input_obj).encode() if input_obj is not None else None
    p = subprocess.run(cmd, input=data, capture_output=True)
    if p.returncode != 0:
        raise RuntimeError(f"gh api failed: {' '.join(cmd)}\n{p.stderr.decode(errors='replace')}")
    out = p.stdout.decode(errors="replace").strip()
    return json.loads(out) if out else None


def main():
    base_sha = None
    base_tree = None
    try:
        ref = gh([f"repos/{REPO}/git/ref/heads/{BRANCH}"])
        base_sha = ref["object"]["sha"]
        commit = gh([f"repos/{REPO}/git/commits/{base_sha}"])
        base_tree = commit["tree"]["sha"]
    except RuntimeError:
        print("no existing branch; creating initial tree")

    remote_paths = set()
    if base_tree:
        t = gh([f"repos/{REPO}/git/trees/{base_tree}?recursive=1"])
        remote_paths = {e["path"] for e in t.get("tree", []) if e.get("type") == "blob"}

    entries = []
    local_paths = set()
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
        for fn in filenames:
            if fn == "local.properties" or fn.endswith(".apk") or fn.endswith(".aab"):
                continue
            p = os.path.join(dirpath, fn)
            rel = os.path.relpath(p, ROOT).replace(os.sep, "/")
            local_paths.add(rel)
            with open(p, "rb") as f:
                data = f.read()
            blob = gh([f"repos/{REPO}/git/blobs", "--method", "POST", "--input", "-"],
                      {"content": base64.b64encode(data).decode(), "encoding": "base64"})
            entries.append({
                "path": rel,
                "mode": "100755" if os.access(p, os.X_OK) else "100644",
                "type": "blob",
                "sha": blob["sha"],
            })

    if base_tree:
        for rp in sorted(remote_paths - local_paths):
            entries.append({"path": rp, "mode": "100644", "type": "blob", "sha": None})

    tree_body = {"tree": entries}
    if base_tree:
        tree_body["base_tree"] = base_tree
    tree = gh([f"repos/{REPO}/git/trees", "--method", "POST", "--input", "-"], tree_body)
    msg = sys.argv[1] if len(sys.argv) > 1 else "Update files via gh api"
    new_commit = gh([f"repos/{REPO}/git/commits", "--method", "POST", "--input", "-"],
                    {"message": msg, "tree": tree["sha"], "parents": [base_sha] if base_sha else []})
    if base_sha:
        gh([f"repos/{REPO}/git/refs/heads/{BRANCH}", "--method", "PATCH", "--input", "-"],
           {"sha": new_commit["sha"], "force": True})
    else:
        gh([f"repos/{REPO}/git/refs", "--method", "POST", "--input", "-"],
           {"ref": f"refs/heads/{BRANCH}", "sha": new_commit["sha"]})
    print("pushed", new_commit["sha"], "entries:", len(entries), "deleted:", len(remote_paths - local_paths))


if __name__ == "__main__":
    main()
