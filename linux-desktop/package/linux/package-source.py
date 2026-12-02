#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Archive a committed revision and its exact recursive gitlinks; no local output."""
import argparse
import gzip
import hashlib
from pathlib import Path
import subprocess
import tarfile
import tempfile


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args])


def archive_tree(repo, revision, prefix, output, temporary):
    part = temporary / "part.tar"
    subprocess.run(["git", "-C", str(repo), "archive", "--format=tar",
                    f"--prefix={prefix}/", "-o", str(part), revision], check=True)
    with tarfile.open(part) as source:
        for member in source:
            stream = source.extractfile(member) if member.isfile() else None
            try:
                output.addfile(member, stream)
            finally:
                if stream is not None:
                    stream.close()
    for record in git(repo, "ls-tree", "-rz", revision).split(b"\0"):
        if not record:
            continue
        metadata, path = record.split(b"\t", 1)
        mode, kind, sha = metadata.decode().split()
        if mode == "160000":
            child = path.decode()
            archive_tree(repo / child, sha, f"{prefix}/{child}", output, temporary)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--revision", default="HEAD")
    args = parser.parse_args()
    repo = Path(__file__).resolve().parents[3]
    revision = git(repo, "rev-parse", f"{args.revision}^{{commit}}").decode().strip()
    archive = args.output.resolve()
    if not archive.name.endswith(".tar.gz"):
        parser.error("output must end in .tar.gz")
    checksum = archive.with_name(archive.name + ".sha256")
    if archive.exists() or checksum.exists():
        parser.error("preserve previous archives/checksums; choose a new output name")
    archive.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="delos-source-") as work:
        staged = Path(work) / "source.tar.gz"
        with staged.open("wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as compressed:
            with tarfile.open(fileobj=compressed, mode="w|") as output:
                archive_tree(repo, revision, archive.name[:-7], output, Path(work))
        # Exclusive destination creation protects rollback artifacts even on a race.
        with staged.open("rb") as source, archive.open("xb") as destination:
            import shutil
            shutil.copyfileobj(source, destination)
    with archive.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    with checksum.open("x") as destination:
        destination.write(f"{digest}  {archive.name}\n")
    print(f"Archived commit {revision} and all recursive submodule sources: {archive}")


if __name__ == "__main__":
    main()
