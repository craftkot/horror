#!/usr/bin/env python3
"""Read upstream class metadata without loading or executing any upstream class."""
import hashlib, json, pathlib, re, struct, tempfile, urllib.request, urllib.parse, zipfile

UA = "TheUnwritten-reference-audit/1.0"
def fetch_json(url):
    with urllib.request.urlopen(urllib.request.Request(url,headers={"User-Agent":UA}),timeout=60) as r:
        return json.load(r)
def download(version, target):
    f = next((f for f in version["files"] if f["primary"]),version["files"][0])
    url = f["url"]
    if urllib.parse.urlparse(url).hostname != "cdn.modrinth.com":
        raise RuntimeError("Unexpected upstream CDN")
    digest=hashlib.sha512()
    with urllib.request.urlopen(urllib.request.Request(url,headers={"User-Agent":UA}),timeout=120) as r,target.open("wb") as w:
        while chunk:=r.read(1024*1024):
            digest.update(chunk); w.write(chunk)
    if digest.hexdigest()!=f["hashes"]["sha512"]:
        raise RuntimeError("Upstream checksum mismatch")
    print("Verified",version["id"],f["filename"],flush=True)

def references(data):
    # Parse the JVM constant pool only. Method identifiers are factual metadata,
    # not source or decompiled implementation; no original text/assets are emitted.
    if data[:4]!=b"\xca\xfe\xba\xbe": raise ValueError("Invalid class")
    pos=8
    def u1():
        nonlocal pos
        v=data[pos];pos+=1;return v
    def u2():
        nonlocal pos
        v=struct.unpack_from(">H",data,pos)[0];pos+=2;return v
    count=u2();cp=[None]*count;i=1
    while i<count:
        tag=u1()
        if tag==1:
            n=u2();cp[i]=(tag,data[pos:pos+n].decode("utf-8","replace"));pos+=n
        elif tag in (3,4):pos+=4
        elif tag in (5,6):pos+=8;i+=1
        elif tag in (7,8,16,19,20):cp[i]=(tag,u2())
        elif tag in (9,10,11,12,17,18):cp[i]=(tag,u2(),u2())
        elif tag==15:pos+=3
        else:raise ValueError(f"Unknown constant tag {tag}")
        i+=1
    refs=set()
    for e in cp:
        if e and e[0] in (9,10,11):
            owner=cp[cp[e[1]][1]][1]
            name=cp[cp[e[2]][1]][1]
            if owner.startswith(("net/minecraft/","net/neoforged/","net/minecraftforge/")) or "procedure" in owner.lower() or "event" in owner.lower():
                refs.add(owner.rsplit("/",1)[-1]+"."+name)
    return sorted(refs)

def inspect(label,jar):
    with zipfile.ZipFile(jar) as z:
        names=sorted(n for n in z.namelist() if n.endswith(".class") and not "$" in n)
        if label=="god":
            chosen=[n for n in names if "/procedures/" in n.lower() or "/entity/" in n.lower()]
        else:
            chosen=[n for n in names if re.search(r"/(events?|anomalies|entities|entity)/",n,re.I)]
        if not chosen:raise RuntimeError("No matching classes in "+label)
        print(f"\n{label}: {len(chosen)} relevant top-level class files",flush=True)
        result={}
        for name in chosen:
            refs=references(z.read(name))
            result[name]=refs
            if label=="god" or re.search(r"/events?/",name,re.I):
                print(name,":",", ".join(refs),flush=True)
        return result

def main():
    out=pathlib.Path("reference-inventory")
    out.mkdir(exist_ok=True)
    tbs=fetch_json("https://api.modrinth.com/v2/version/s3f4vrvX")
    query=urllib.parse.urlencode({"game_versions":json.dumps(["1.20.1"]),"loaders":json.dumps(["forge"])})
    god_versions=fetch_json("https://api.modrinth.com/v2/project/XgPGTppa/version?"+query)
    god=next(v for v in god_versions if v["version_number"]=="1.2.1")
    with tempfile.TemporaryDirectory() as tmp:
        for label,version in (("god",god),("tbs",tbs)):
            jar=pathlib.Path(tmp)/(label+".jar")
            download(version,jar)
            report=inspect(label,jar)
            (out/(label+".json")).write_text(json.dumps({"version":version["id"],"classes":report},indent=2),encoding="utf-8")
            jar.unlink()
if __name__=="__main__":main()
