#!/usr/bin/env python3
"""Build Matinée's film catalog from the Letterboxd watchlist snapshot.

For every film in lists.json, look up title + year on JustWatch US (public GraphQL API, no account or key)
and keep: poster/backdrop paths, synopsis, runtime, genres, scores, and offers for the household's services.
Only titles and years are sent. Then each film's public Letterboxd page (its boxd.it link, no account) gives the
average rating, primary language, countries and director. Results are cached in tools/.cache so re-runs only
fetch new films.

Usage: python3 build_catalog.py <lists.json> <out catalog.json> [--refresh]   (--refresh re-checks availability for every film)
"""
import json, sys, time, re, difflib, unicodedata, urllib.request, pathlib

API = "https://apis.justwatch.com/graphql"
QUERY = """query($country:Country!,$language:Language!,$first:Int!,$filter:TitleFilter){
 popularTitles(country:$country,first:$first,filter:$filter){ edges{ node{ id objectType
  content(country:$country,language:$language){ title originalReleaseYear shortDescription runtime
   genres{shortName} posterUrl backdrops{backdropUrl} externalIds{imdbId tmdbId} scoring{imdbScore tmdbScore} }
  offers(country:$country,platform:WEB){ monetizationType presentationType standardWebURL deeplinkURL(platform:ANDROID_TV)
   retailPrice(language:$language) package{clearName technicalName} } } } } }"""

GENRES = {"act": "Action", "ani": "Animation", "cmy": "Comedy", "crm": "Crime", "doc": "Documentary", "drm": "Drama",
          "fml": "Family", "fnt": "Fantasy", "hst": "History", "hrr": "Horror", "msc": "Music", "trl": "Thriller",
          "rma": "Romance", "scf": "Sci-Fi", "spt": "Sport", "war": "War", "wsn": "Western", "eur": "European",
          "rly": "Reality"}
def service_for(tech):
    """JustWatch package technicalName -> household service. Prefixes catch the "with ads" and kids variants.
    Keep in step with Availability.serviceFor in the app."""
    if tech.startswith("netflix"): return "Netflix"
    if tech == "max" or tech.startswith("hbomax"): return "HBO Max"
    if tech.startswith("amazonprime") or tech == "amazon": return "Prime Video"
    if tech == "youtubetv": return "YouTube TV"
    if tech in ("youtubefree", "youtube"): return "YouTube"
    return None


# Letterboxd export rows with a missing year
# Known alternate release titles (normalised), so the stricter similarity check still accepts them
ALIASES = {"the count of monte cristo": ("le comte de monte cristo",)}
YEAR_FIX = {"Return of the Living Dead": 1985}
RANK = {"FLATRATE": 0, "FREE": 1, "ADS": 1, "RENT": 2, "BUY": 3}
QUALITY = {"_4K": 0, "UHD": 0, "HD": 1, "SD": 2}


def norm(s):
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", " ", s.replace("&", "and")).strip()


def search(title, year):
    """Try the exact title, then common variants (subtitle dropped, title + year, alias before ':')."""
    variants = [title, f"{title} {year}" if year else None, title.split(":")[0].strip() if ":" in title else None,
                re.sub(r"\s*\(.*?\)", "", title) if "(" in title else None]
    for q in [v for v in dict.fromkeys(variants) if v]:
        hit = _search(q, title, year)
        if hit:
            return hit
        time.sleep(0.35)
    return None


def _search(query, title, year):
    body = {"query": QUERY, "variables": {"country": "US", "language": "en", "first": 8,
                                          "filter": {"searchQuery": query, "objectTypes": ["MOVIE"]}}}
    req = urllib.request.Request(API, json.dumps(body).encode(), {"Content-Type": "application/json",
                                                                   "User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=20) as r:
        edges = json.load(r)["data"]["popularTitles"]["edges"]
    best = None
    for e in edges:
        c = e["node"]["content"]
        same = norm(c["title"]) == norm(title) or norm(c["title"]).startswith(norm(title.split(":")[0]))
        dy = abs((c["originalReleaseYear"] or 0) - year) if year else (0 if same else 99)  # year 0 = unknown
        close = difflib.SequenceMatcher(None, norm(c["title"]), norm(title)).ratio()
        if not same and close < 0.85 and norm(c["title"]) not in ALIASES.get(norm(title), ()):  # a different film that merely shares words/year: better no art than wrong art
            continue
        score = (0 if same else 1, dy, -close)
        if dy <= 1 and (best is None or score < best[0]):
            best = (score, e["node"])
    return best[1] if best else None


def condense(node):
    c = node["content"]
    offers = {}
    elsewhere = set()
    for o in node["offers"]:
        tech = o["package"]["technicalName"]
        kind = o["monetizationType"]
        svc = service_for(tech)
        if svc is None:
            if kind == "FLATRATE":
                elsewhere.add(o["package"]["clearName"])
            continue
        key = (RANK.get(kind, 9), QUALITY.get(o["presentationType"], 3))
        prev = offers.get(svc)
        if prev is None or key < prev["_k"]:
            offers[svc] = {"_k": key, "service": svc, "type": kind.lower(), "quality": o["presentationType"],
                           "price": o["retailPrice"], "deeplink": o["deeplinkURL"], "url": o["standardWebURL"]}
    out = sorted(offers.values(), key=lambda o: o["_k"])
    for o in out:
        del o["_k"]
    return {"jw": node["id"], "title": c["title"], "summary": c["shortDescription"] or "",
            "runtime": c["runtime"] or 0, "genres": [GENRES.get(g["shortName"], g["shortName"]) for g in c["genres"]],
            "poster": c["posterUrl"], "backdrops": [b["backdropUrl"] for b in c["backdrops"][:4]],
            "imdb": (c["scoring"] or {}).get("imdbScore"), "imdbId": (c["externalIds"] or {}).get("imdbId"),
            "tmdbId": (c["externalIds"] or {}).get("tmdbId"), "offers": out, "elsewhere": sorted(elsewhere)[:6]}


UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"


def letterboxd(url):
    """Public film page → {rating, ratings, language, countries, directors}."""
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "text/html"})
    html = urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "replace")
    def block(heading):
        m = re.search(r"<h3><span>" + heading + r"</span></h3>\s*<div class=\"text-sluglist\">(.*?)</div>", html, re.S)
        return [re.sub(r"\s+", " ", t).strip() for t in re.findall(r'class="text-slug">([^<]+)<', m.group(1))] if m else []
    rating = re.search(r'"ratingValue":([0-9.]+)', html)
    count = re.search(r'"ratingCount":([0-9]+)', html)
    directors = []
    for d in re.findall(r'href="/director/[^"]+"[^>]*class="contributor[^"]*">([^<]+)<', html):
        if d not in directors:
            directors.append(d)
    return {"lbRating": float(rating.group(1)) if rating else None, "lbCount": int(count.group(1)) if count else 0,
            "language": (block("Primary Language") or block("Language") or [None])[0],
            "countries": block("Countries") or block("Country"), "directors": directors[:2]}


def main(src, dst):
    films = json.load(open(src))
    cache_dir = pathlib.Path(__file__).parent / ".cache"
    cache_dir.mkdir(exist_ok=True)
    cache_file = cache_dir / "justwatch.json"
    cache = json.load(open(cache_file)) if cache_file.exists() else {}
    lb_file = cache_dir / "letterboxd.json"
    lb = json.load(open(lb_file)) if lb_file.exists() else {}
    catalog, misses = [], []
    for i, f in enumerate(films):
        f = dict(f, year=YEAR_FIX.get(f["title"], f["year"]))
        key = f"{f['title']}|{f['year']}"
        if cache.get(key) is None or (REFRESH and key not in refreshed):
            refreshed.add(key)
            for attempt in range(3):
                try:
                    node = search(f["title"], f["year"])
                    cache[key] = condense(node) if node else None
                    break
                except Exception as e:  # network hiccup: back off and retry
                    print(f"  retry {key}: {e}", file=sys.stderr)
                    time.sleep(2 + attempt * 3)
            time.sleep(0.35)
            if i % 25 == 0:
                json.dump(cache, open(cache_file, "w"))
                print(f"{i}/{len(films)}", file=sys.stderr)
        meta = cache.get(key)
        row = {"lb": f["id"], "title": f["title"], "year": f["year"], "lists": f["lists"]}
        if meta:
            row.update({k: v for k, v in meta.items() if k != "title"})
            # YouTube TV is a household subscription but JustWatch gives no app link: offer it, opening the app.
            if "YouTube TV" in row["elsewhere"] and not any(o["service"] == "YouTube TV" for o in row["offers"]):
                row["offers"] = row["offers"] + [{"service": "YouTube TV", "type": "flatrate", "quality": None,
                                                  "price": None, "deeplink": None, "url": None}]
                row["offers"].sort(key=lambda o: RANK.get(o["type"].upper(), 9))
            household = ("netflix", "hbo max", "prime video", "amazon", "youtube")
            row["elsewhere"] = [e for e in row["elsewhere"] if not any(h in e.lower() for h in household)]
        else:
            misses.append(key)
        if f["id"] not in lb:
            for attempt in range(3):
                try:
                    lb[f["id"]] = letterboxd(f["id"]); break
                except Exception as e:
                    print(f"  letterboxd retry {f['title']}: {e}", file=sys.stderr)
                    time.sleep(3 + attempt * 5)
            time.sleep(1.0)  # be polite: one page a second
            if i % 25 == 0:
                json.dump(lb, open(lb_file, "w"))
        row.update(lb.get(f["id"]) or {})
        catalog.append(row)
    json.dump(cache, open(cache_file, "w"))
    json.dump(lb, open(lb_file, "w"))
    json.dump(catalog, open(dst, "w"), ensure_ascii=False, separators=(",", ":"))
    have = sum(1 for r in catalog if r.get("poster"))
    print(f"{len(catalog)} films, {have} with posters, {len(misses)} unmatched", file=sys.stderr)
    for m in misses:
        print("  unmatched:", m, file=sys.stderr)


REFRESH = "--refresh" in sys.argv
refreshed = set()

if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    main(args[0], args[1])
