#!/usr/bin/env bash
# Boot a Linux guest twice with the same fixture and two Kalan profiles.
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
kernel=$(find /boot -maxdepth 1 -name 'vmlinuz-*-generic' | sort -V | tail -1)
test -n "$kernel"
version=${kernel##*/vmlinuz-}
stage=$work/root
mkdir -p "$stage"/{bin,proc,sys,dev,drivers}
cp "$(command -v busybox)" "$stage/bin/"
cat > "$stage/init" <<'INIT'
#!/bin/busybox sh
/bin/busybox --install -s /bin
export PATH=/bin
mount -t proc proc /proc
mount -t sysfs sysfs /sys
mount -t devtmpfs devtmpfs /dev
INIT
mapfile -t modules < <(for name in virtio_pci virtio_net; do
  modprobe -S "$version" --show-depends "$name"
done | awk '$1=="insmod" && !seen[$2]++ {print $2}')
for module in "${modules[@]}"; do
  name=$(basename "$module" | sed -E 's/\.(zst|xz|gz)$//')
  case "$module" in
    *.zst) zstd -dc "$module" > "$stage/drivers/$name";;
    *.xz) xz -dc "$module" > "$stage/drivers/$name";;
    *.gz) gzip -dc "$module" > "$stage/drivers/$name";;
    *) cp "$module" "$stage/drivers/$name";;
  esac
  printf 'insmod /drivers/%s\n' "$name" >> "$stage/init"
done
cat >> "$stage/init" <<'INIT'
for path in /sys/class/net/*; do
  [ "${path##*/}" = lo ] && continue
  mac=$(cat "$path/address")
  uuid=$(cat /sys/class/dmi/id/product_uuid)
  echo "KALAN_GUEST $mac $uuid"
done
poweroff -f
INIT
chmod 755 "$stage/init"
(cd "$stage" && find . -print0 | cpio --null -o -H newc --quiet | gzip -1) > "$work/probe.cpio.gz"
# Ubuntu's kernels in /boot can be root-readable only.
sudo install -m 0644 "$kernel" "$work/kernel"
python3 - "$work" <<'PY'
import json, os, re, subprocess, sys
from pathlib import Path
work = Path(sys.argv[1])
cli = Path("target/release/kalan-vm").resolve()
observations = []
for label in ("A", "B"):
    profile = json.loads(subprocess.check_output([cli, "nouveau"]))
    file = work / f"{label}.json"
    file.write_text(json.dumps(profile))
    args = json.loads(subprocess.check_output([cli, "arguments", file]))
    proc = subprocess.run(["qemu-system-x86_64", *args, "-accel", "tcg", "-m", "512",
                           "-display", "none", "-serial", "stdio", "-monitor", "none", "-no-reboot",
                           "-kernel", work/"kernel", "-initrd", work/"probe.cpio.gz", "-append",
                           "console=ttyS0 quiet rdinit=/init panic=1"],
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120, check=True)
    log = proc.stdout.decode(errors="replace")
    matched = re.findall(r"(?m)^KALAN_GUEST ([0-9a-f:]{17}) ([0-9a-fA-F-]{36})\s*$", log)
    if len(matched) != 1:
        raise RuntimeError(f"Lecture invitée {label} manquante ou ambiguë\n{log[-3500:]}")
    actual = tuple(value.lower() for value in matched[0])
    assert actual == (profile["mac"], profile["uuid"]), (profile, actual)
    observations.append(actual)
    print(f"Invité {label}  MAC {actual[0]}  UUID SMBIOS {actual[1]}", flush=True)
assert all(a != b for a, b in zip(*observations))
if "GITHUB_STEP_SUMMARY" in os.environ:
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
        f.write("Deux démarrages Linux, lecture depuis le système invité.\n\n| Invité | MAC observée | UUID SMBIOS observé |\n|---|---|---|\n")
        for label, (mac, uuid) in zip(("A","B"),observations):
            f.write(f"| {label} | {mac} | {uuid} |\n")
PY
