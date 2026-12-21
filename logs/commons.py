import json, sys, urllib.request, urllib.parse
UA={'User-Agent':'firetv-setup/0.1 (personal wallpaper research)'}
def api(params):
    params.update(format='json')
    with urllib.request.urlopen(urllib.request.Request('https://commons.wikimedia.org/w/api.php?'+urllib.parse.urlencode(params),headers=UA),timeout=60) as r: return json.load(r)
def search(q, n=8):
    d=api(dict(action='query',list='search',srnamespace=6,srsearch=q,srlimit=n))
    if 'query' not in d: print('ERR', json.dumps(d)[:300]); return
    print(f"{d['query']['searchinfo']['totalhits']:>6}  {q}")
    for x in d['query']['search'][:n]: print('        ', x['title'][5:95])
if __name__=='__main__':
    for q in sys.argv[1:]: search(q)
