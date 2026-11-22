"""Build the compact, offline city index from Tor Metrics, GeoNames and DB-IP Lite."""
import argparse
import datetime as dt
import gzip
import ipaddress
import json
import shutil
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path
import maxminddb

ROOT = Path(__file__).resolve().parents[1]
FIELDS = "fingerprint,country,flags,exit_addresses,exit_policy_summary"
ONIONOO = "https://onionoo.torproject.org/details?running=true&flag=Exit&fields=" + FIELDS

def download(url, path, refresh=False):
    if refresh or not path.exists():
        with urllib.request.urlopen(url, timeout=90) as resp, path.with_suffix(".part").open("wb") as out:
            shutil.copyfileobj(resp, out)
        path.with_suffix(".part").replace(path)
    return path

def accepts_https(rule):
    for action in ("accept", "reject"):
        if action in rule:
            ports = [list(map(int, item.split("-"))) for item in rule[action]]
            contains = any(r[0] <= 443 <= r[-1] for r in ports)
            return contains if action == "accept" else not contains
    return False

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=ROOT / "build/geo")
    args = parser.parse_args()
    cache = args.cache
    cache.mkdir(parents=True, exist_ok=True)
    month = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m")
    db = cache / ("dbip-city-" + month + ".mmdb")
    compressed = download(f"https://download.db-ip.com/free/dbip-city-lite-{month}.mmdb.gz", db.with_suffix(".mmdb.gz"))
    if not db.exists():
        with gzip.open(compressed) as src, db.open("wb") as dst:
            shutil.copyfileobj(src, dst)
    places = download("https://download.geonames.org/export/dump/cities1000.zip", cache / "cities1000.zip")
    doc = json.loads(download(ONIONOO, cache / "tor-exits.json", True).read_bytes())
    groups = defaultdict(list)
    with maxminddb.open_database(str(db)) as geo:
        for r in doc["relays"]:
            if "BadExit" in r["flags"] or not accepts_https(r.get("exit_policy_summary", {})):
                continue
            ids = set()
            ips = []
            for addr in r.get("exit_addresses", []):
                if not ipaddress.ip_address(addr).is_global:
                    continue
                row = geo.get(addr) or {}
                country = row.get("country", {}).get("iso_code")
                city = row.get("city", {}).get("names", {}).get("en")
                loc = row.get("location", {})
                if not city or not country or "latitude" not in loc or "longitude" not in loc:
                    ids.clear()
                    break
                ids.add((country, city, round(loc["latitude"], 2), round(loc["longitude"], 2)))
                ips.append(addr)
            if len(ids) == 1:
                groups[ids.pop()].append([r["fingerprint"], ips])
    cities = []
    communes = {}
    french_rows = []
    with zipfile.ZipFile(places) as z, z.open("cities1000.txt") as rows:
        for line in rows:
            c = line.decode("utf-8").rstrip("\r\n").split("\t")
            if c[7] in {"PPLX", "PPLH", "PPLQ", "PPLW"}:
                continue
            cities.append([c[8], c[1], c[2], round(float(c[4]), 4), round(float(c[5]), 4)])
            if c[8] == "FR" and c[13]:
                french_rows.append((len(cities)-1, c[13]))
                population = int(c[14] or 0)
                if c[13] not in communes or population > communes[c[13]][0]:
                    communes[c[13]] = population, c[1], c[2]
    # GeoNames also lists arrondissements and villages within the same French commune.
    for offset, code in french_rows:
        cities[offset][1:3] = communes[code][1:]
    data = {"published": doc["relays_published"], "places": cities,
            "groups": [[*key, sorted(nodes)] for key, nodes in sorted(groups.items())]}
    if not groups or not cities:
        raise RuntimeError("Empty geolocation sources")
    dest = ROOT / "rust/core/data/catalog.json.gz"
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(gzip.compress(json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode(), mtime=0))
    print(f"{len(cities)} places, {len(groups)} exit groups, {sum(map(len,groups.values()))} relays; {data['published']} UTC")
if __name__ == "__main__":
    main()
