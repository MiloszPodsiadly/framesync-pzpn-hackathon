#!/usr/bin/env python3
"""Compare the executable payload and configuration of two local competition images."""

import argparse
import hashlib
import io
import json
import subprocess
import tarfile
from pathlib import PurePosixPath
from zipfile import ZipFile


def image_snapshot(image):
    info = json.loads(subprocess.check_output(["docker", "image", "inspect", image]))[0]
    fields = ("Entrypoint", "Cmd", "User", "WorkingDir", "Env")
    configuration = {field: info["Config"].get(field) for field in fields}
    checksums = {}
    with subprocess.Popen([
        "docker", "run", "--rm", "--network", "none", "--read-only", "--entrypoint",
        "/bin/tar", image, "-cf", "-", "-C", "/opt/framesync", ".",
    ], stdout=subprocess.PIPE) as process:
        with tarfile.open(fileobj=process.stdout, mode="r|*") as archive:
            for entry in archive:
                path = PurePosixPath(entry.name)
                if entry.isdir():
                    continue
                if entry.issym() and path.parts[0] == "native":
                    checksums[str(path)] = entry.linkname
                    continue
                if not entry.isfile() or not (
                    str(path) == "LICENSE" or (len(path.parts) == 2 and path.parts[0] == "lib" and path.suffix == ".jar")
                    or path.parts[0] == "native"
                ):
                    raise ValueError(f"Unexpected runtime path {path} in {image}")
                with archive.extractfile(entry) as stream:
                    contents = stream.read()
                if path.suffix == ".jar":
                    with ZipFile(io.BytesIO(contents)) as jar:
                        contents = json.dumps([
                            (item.filename, hashlib.sha256(jar.read(item)).hexdigest())
                            for item in sorted(jar.infolist(), key=lambda item: item.filename)
                            if not item.is_dir()
                        ]).encode("utf-8")
                checksums[str(path)] = hashlib.sha256(contents).hexdigest()
        if process.wait():
            raise RuntimeError(f"Runtime files could not be read from {image}")
    return {"id": info["Id"], "config": configuration, "files": checksums}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline")
    parser.add_argument("candidate")
    args = parser.parse_args()
    baseline = image_snapshot(args.baseline)
    candidate = image_snapshot(args.candidate)
    differences = [
        path for path in sorted(baseline["files"].keys() | candidate["files"].keys())
        if baseline["files"].get(path) != candidate["files"].get(path)
    ]
    config_equal = baseline["config"] == candidate["config"]
    print(json.dumps({
        "baseline_id": baseline["id"], "candidate_id": candidate["id"],
        "config_equal": config_equal, "different_files": differences,
        "native_jni_sha256": candidate["files"].get("native/libjniortools.so"),
        "runtime_files": sorted(candidate["files"]),
    }, indent=2))
    return int(not config_equal or bool(differences))


if __name__ == "__main__":
    raise SystemExit(main())
