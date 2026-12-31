"""Publish only the byte-exact, previously tested public GitHub release files.
Run 'check-assets DIR' offline before staging a release; POST is Actions-only.
Never retry a failed/ambiguous POST. Reconcile the persisted attempt marker first.
"""
import argparse, datetime as dt, hashlib, io, json, os, re, secrets, subprocess, sys, tomllib, zipfile
from pathlib import Path
from urllib import parse, request, error

ROOT=Path(__file__).resolve().parents[2]
CFG=ROOT/".github"/"cf-release.json"
M=json.loads(CFG.read_text("utf8"))
API="https://www.curseforge.com/api/v1/mods"
AUTH="https://minecraft.curseforge.com"
class Stop(Exception): pass
def need(ok,msg):
    if not ok: raise Stop(msg)
def sha(b): return hashlib.sha256(b).hexdigest()
def get(url, *, headers=None, data=None, asset=False, limit=18_000_000):
    class NoRedirect(request.HTTPRedirectHandler):
        def redirect_request(self,*_): return None
    req=request.Request(url,headers={"User-Agent":"minecraft-release-verification/1","Accept":"application/json",**(headers or {})},data=data)
    try:
        opener=request.build_opener() if asset else request.build_opener(NoRedirect())
        with opener.open(req,timeout=75) as r:
            if asset:
                u=parse.urlsplit(r.geturl());need(u.scheme=="https" and u.hostname in ("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com"),"Unexpected asset host")
            b=r.read(limit+1);need(len(b)<=limit,"Response too large");return b
    except error.HTTPError as exc: raise Stop(f"HTTP {exc.code} from {parse.urlsplit(url).hostname}") from None
def json_get(url,**kw): return json.loads(get(url,**kw))
def gh(path):
    return json_get("https://api.github.com/repos/"+M["repo"]+path,headers={"Authorization":"Bearer "+os.environ["GH_READ_TOKEN"],"X-GitHub-Api-Version":"2022-11-28"})
def relations(a):
    def rel(slug,id,t): return dict(slug=slug,projectID=id,type=t+"Dependency")
    r=[]
    if a["loader"]=="fabric": r.append(rel("fabric-api",306612,"required"))
    if M["id"]=="bubble_anyway":
        if a["loader"]=="neoforge": r.append(rel("kubejs",238086,"optional"))
        if (a["loader"],a["mc"]) in {("forge","1.20.1"),("neoforge","1.21.1")}: r.append(rel("sightplane-ui-library",1911170,"optional"))
    return r
def schema():
    repos={"QLNPLUS/Bubble-anyway":("bubble_anyway",1687035),"QLNPLUS/smart_clean":("smartclean",1825747)}
    need(repos.get(M["repo"])==(M["id"],M["project"]),"Incorrect publishing destination")
    need(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+",M["version"]) and re.fullmatch(r"[a-f0-9]{40}",M["source"]),"Bad version/pin")
    targets=set(); names=set()
    for a in M["assets"]:
        need(a["loader"] in {"fabric","forge","neoforge"} and a["java"] in {17,21,25} and re.fullmatch(r"[0-9.]+",a["mc"]),"Bad target")
        key=(a["loader"],a["mc"]);need(key not in targets,"Repeated target");targets.add(key)
        expected=(f"bubble-anyway-{key[0]}-{key[1]}" if M["id"]=="bubble_anyway" else f"smartclean-{key[1]}-{key[0]}")+"-"+M["version"]+".jar"
        need(a["name"]==expected and a["name"] not in names and re.fullmatch(r"[a-f0-9]{64}",a["sha256"]),"Bad frozen asset");names.add(a["name"])
        need(a["relations"]==relations(a),"Dependency mismatch")
        need([x["name"] for x in a["tags"]]==[a["mc"],{"forge":"Forge","neoforge":"NeoForge","fabric":"Fabric"}[a["loader"]],f"Java {a['java']}","Client","Server"],"Bad tags")
    need(len(targets)>0,"Nothing to publish")
def verify(a,b):
    need(len(b)==a["bytes"] and sha(b)==a["sha256"],a["name"]+": SHA/size mismatch")
    with zipfile.ZipFile(io.BytesIO(b)) as z:
        need(z.testzip() is None and len(z.namelist())==len(set(z.namelist())),"Invalid product JAR")
        if a["loader"]=="fabric":
            m=json.loads(z.read("fabric.mod.json"));did=m["id"];v=m["version"];d=m["depends"]
            need("fabricloader" in d and "fabric-api" in d and a["mc"] in str(d["minecraft"]),"Wrong Fabric target")
        else:
            k="META-INF/"+("neoforge.mods.toml" if a["loader"]=="neoforge" else "mods.toml")
            t=tomllib.loads(z.read(k).decode("utf8"));need(len(t["mods"])==1,"Unexpected mod set");did=t["mods"][0]["modId"];v=t["mods"][0]["version"]
            if v=="${file.jarVersion}":
                s=z.read("META-INF/MANIFEST.MF").decode().replace("\r\n ","");match=re.search(r"(?m)^Implementation-Version: ([^\r\n]+)",s);need(match,"Missing version");v=match[1]
            d={i["modId"]:i["versionRange"] for i in t["dependencies"][did]}
            need(a["loader"] in d and a["mc"] in str(d["minecraft"]),"Wrong Forge target")
        need((did,v)==(M["id"],M["version"]),"Wrong embedded ID/version")
def env_guard():
    need(os.environ.get("GITHUB_REPOSITORY")==M["repo"] and os.environ.get("GITHUB_ACTOR_ID")=="92414532" and os.environ.get("GITHUB_EVENT_NAME")=="workflow_dispatch" and os.environ.get("GITHUB_REF")=="refs/heads/main" and os.environ.get("GITHUB_RUN_ATTEMPT")=="1","Must be the owner's original manual main-branch run")
    need(os.environ.get("RELEASE_VERSION")==M["version"],"Unexpected release/version")
def artifacts():
    q=parse.urlencode({"name":marker(),"per_page":100})
    result=gh("/actions/artifacts?"+q);arr=result["artifacts"]
    need(len(arr)==result["total_count"] and all(r["name"]==marker() for r in arr),"Unknown attempt ledger");return arr
def marker(): return "cf-attempt-"+str(M["project"])+"-"+M["version"]
def check_public():
    for size in [40,25,50]:
        seen=set();n=None
        for page in range(200):
            q=parse.urlencode(dict(pageIndex=page,pageSize=size,sort="dateCreated",sortDescending="true"))
            d=json_get(f"{API}/{M['project']}/files?{q}");rows=d["data"];p=d["pagination"]
            if n is None:n=p["totalCount"]
            if p["index"]!=page or p["pageSize"]!=size or n!=p["totalCount"] or len(rows)!=min(size,n-len(seen)):break
            old=len(seen)
            for x in rows:
                need(x["projectId"]==M["project"] and type(x["id"]) is int,"Unrecognized CF public row")
                seen.add(x["id"])
                for field in ("fileName","displayName"):
                    name=x[field].removesuffix(".jar").casefold()
                    need(not re.search(r"(?<![\w.])"+re.escape(M["version"])+r"(?![\w.])",name),"Release already exists on CurseForge; reconcile")
            if len(seen)!=old+len(rows):break
            if len(seen)==n and n>0:return
    raise Stop("Incomplete paginated duplicate audit")
def assets():
    tag="v"+M["version"]; git=lambda *a:subprocess.check_output(["git",*a],cwd=ROOT,text=True).strip()
    ref=gh("/git/ref/tags/"+tag)["object"];release=gh("/releases/tags/"+tag)
    need(ref["type"]=="commit" and ref["sha"]==git("rev-parse","refs/tags/"+tag) and not release["draft"] and not release["prerelease"],"Expected a normal pinned release")
    git("merge-base","--is-ancestor",M["source"],ref["sha"]);git("merge-base","--is-ancestor",ref["sha"],os.environ["GITHUB_SHA"])
    changed=git("diff","--name-only",M["source"],ref["sha"]).splitlines()
    need(all(x.startswith(".github/") or x.startswith("docs/") for x in changed),"Product changed after byte freeze")
    rem={x["name"]:x for x in release["assets"]};need(set(rem)=={a["name"] for a in M["assets"]},"Unexpected public assets")
    out={}
    for a in M["assets"]:
        n=a["name"];u="https://github.com/"+M["repo"]+"/releases/download/"+tag+"/"+n;x=rem[n]
        need(x["state"]=="uploaded" and x["digest"]=="sha256:"+a["sha256"] and x["size"]==a["bytes"] and x["browser_download_url"]==u,"Uncertified asset")
        b=get(u,asset=True,limit=a["bytes"]);verify(a,b);out[n]=b
    return out
def append(info):
    with (Path(os.environ["RUNNER_TEMP"])/"cf-receipts.jsonl").open("a",encoding="utf8") as f:
        f.write(json.dumps(info)+"\n");f.flush();os.fsync(f.fileno())
def preflight(mode):
    env_guard();check_public();assets()
    need(not artifacts(),"Earlier submission attempt exists. Inspect receipts; never retry blindly.")
    if mode=="preflight":
        with open(os.environ["GITHUB_OUTPUT"],"a") as f: print("marker="+marker(),file=f)
def registry():
    t=os.environ.get("CF_UPLOAD_TOKEN","");need(t and "\n" not in t and "\r" not in t,"Missing configured CurseForge secret")
    rows=json_get(AUTH+"/api/game/versions",headers={"X-Api-Token":t})
    for a in M["assets"]:
        for x in a["tags"]:
            need([(r["name"],r["gameVersionTypeID"]) for r in rows if r["id"]==x["id"]]==[(x["name"],x["typeId"])],"Game version registry mismatch")
    return t
def submit():
    env_guard()
    ledger=artifacts();need(len(ledger)==1 and str(ledger[0]["id"])==os.environ["ATTEMPT_ID"] and str(ledger[0]["workflow_run"]["id"])==os.environ["GITHUB_RUN_ID"] and not ledger[0]["expired"],"Missing exclusive run marker")
    data=assets();check_public();token=registry()
    for a in M["assets"]:
        meta={"displayName":a["name"][:-4],"releaseType":"release","changelogType":"markdown","changelog":a["changelog"],"gameVersions":[x["id"] for x in a["tags"]]}
        if a["relations"]:meta["relations"]={"projects":a["relations"]}
        rec={"state":"attempted","utc":dt.datetime.now(dt.timezone.utc).isoformat(),"projectId":M["project"],"name":a["name"],"sha256":a["sha256"],"source":M["source"],"metadata":meta}
        boundary="mc-release-"+secrets.token_hex(20)
        body=(f'--{boundary}\r\nContent-Disposition: form-data; name="metadata"\r\nContent-Type: application/json\r\n\r\n'.encode()+json.dumps(meta,ensure_ascii=False).encode()+f'\r\n--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{a["name"]}"\r\nContent-Type: application/java-archive\r\n\r\n'.encode()+data[a["name"]]+f"\r\n--{boundary}--\r\n".encode())
        append(rec)
        try:
            result=json_get(f"{AUTH}/api/projects/{M['project']}/upload-file",headers={"X-Api-Token":token,"Content-Type":"multipart/form-data; boundary="+boundary},data=body,limit=65536)
            need(type(result.get("id")) is int and result["id"]>0,"No accepted file ID")
        except Exception:
            append({**rec,"state":"not-confirmed"});raise
        append({**rec,"state":"accepted","id":result["id"]});print(a["name"],"accepted id",result["id"],flush=True)
def main():
    p=argparse.ArgumentParser();p.add_argument("mode",choices=("check-assets","check-public","preflight","arm","validate-token","submit"));p.add_argument("path",nargs="?");a=p.parse_args();schema()
    if a.mode=="check-assets":
        for row in M["assets"]:verify(row,(Path(a.path)/row["name"]).read_bytes())
        print(f"{len(M['assets'])} frozen artifacts verified")
    elif a.mode=="check-public":check_public();print("No public duplicates")
    elif a.mode=="submit":submit()
    elif a.mode=="validate-token":
        env_guard();registry();print("Token present; game version registry verified")
    else:preflight(a.mode)
if __name__=="__main__":main()
