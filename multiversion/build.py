"""Generate and build Bubble targets with their native wrappers. No release/upload operations."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
JAVA = Path('src/main/java')
ACCESSOR = Path('com/bubbleanyway/client/mixin/AdvancementToastAccessor.java')
JDKS = {'1.19.2': 17, '1.20.1': 17, '1.21.1': 21, '26.1.2': 25}


def props(path):
    return dict(line.strip().split('=', 1) for line in path.read_text('utf8').splitlines()
                if '=' in line and not line.strip().startswith(('#', '!')))


def matrix():
    nodes = {}
    for folder in sorted(ROOT.iterdir()):
        loader = folder.name.partition('-')[0]
        if not (folder/'gradle.properties').is_file() or loader not in ('forge','neoforge','fabric'):
            continue
        p = props(folder/'gradle.properties')
        mc = p['minecraft_version']
        wrapper = props(folder/'gradle/wrapper/gradle-wrapper.properties')['distributionUrl']
        nodes[folder.name] = {'minecraft': mc, 'loader': loader, 'modVersion': p['mod_version'],
            'buildLoaderVersion': p[{'fabric':'loader_version','forge':'forge_version','neoforge':'neo_version'}[loader]],
            'jdk': JDKS[mc], 'gradle': re.search(r'gradle-([0-9.]+)-', wrapper).group(1),
            'mappings': p.get('yarn_mappings', p.get('parchment_mappings_version',p.get('mapping_channel','official'))),
            'capabilities': {'businessNotices': (folder/JAVA/'com/bubbleanyway/api/client/BusinessNotices.java').is_file(),
                'sightplaneConfigEditor': any((folder/JAVA).rglob('NativeBubbleConfigEditor.java'))},
            **({'fabricApi': p['fabric_version']} if loader == 'fabric' else {})}
    return nodes


def gradle(path, java, tasks, offline):
    if not java or not (Path(java)/'bin'/('java.exe' if os.name=='nt' else 'java')).is_file():
        raise ValueError('Set JAVA17_HOME / JAVA21_HOME / JAVA25_HOME as required for the selected nodes')
    wrapper = path/('gradlew.bat' if os.name=='nt' else 'gradlew')
    env = {**os.environ,'JAVA_HOME':str(java),'PATH':str(Path(java)/'bin')+os.pathsep+os.environ.get('PATH','')}
    cmd = [*([] if os.name=='nt' else ['sh']),str(wrapper),*tasks,'--console=plain','--max-workers=2',
           '--no-daemon',*(['--offline'] if offline else [])]
    print('>', *cmd,flush=True)
    subprocess.run(cmd,cwd=path,env=env,check=True)


def sources(root):
    return {p.relative_to(root) for p in root.rglob('*.java')}


def verify_export(target):
    src = HERE/JAVA; dest = HERE/'versions'/target/'build/bubble-export'; local = ROOT/target/JAVA
    pure = sources(src) - {ACCESSOR}; fabric = target.startswith('fabric-')
    expected = pure | ({ACCESSOR} if fabric else set())
    if not pure or sources(dest)!=expected:
        raise ValueError(f'{target}: missing or extra generated sources: {sources(dest)^expected}')
    if pure & sources(local):
        raise ValueError(f'{target}: target shadows the shared source: {pure & sources(local)}')
    # These classes must never diverge silently. Platform-dependent files need a specific test.
    for rel in pure:
        if (src/rel).read_text('utf8')!=(dest/rel).read_text('utf8'):
            raise ValueError(f'{target}: generated common source differs: {rel}')
    if fabric:
        # Only this tiny accessor uses preprocessing; both wrapper-only adapters remain
        # guarded against drift. Do not treat this stripper as a general-purpose Java parser.
        if code_lines((dest/ACCESSOR).read_text('utf8')) != code_lines((local/ACCESSOR).read_text('utf8')):
            raise ValueError(f'{target}: generated advancement adapter differs from the native wrapper')
    return len(expected)


def code_lines(text):
    return [s.strip() for s in re.sub(r'/\*.*?\*/|//[^\n]*','',text,flags=re.S).splitlines() if s.strip()]


def digest(data):
    return hashlib.sha256(data).hexdigest()


def compare(candidate, baseline, loader):
    if candidate.resolve()==baseline.resolve(): raise ValueError('Baseline cannot be its own candidate')
    def entries(path):
        with zipfile.ZipFile(path) as z:
            names=[e.filename for e in z.infolist() if not e.is_dir()]
            if len(names)!=len(set(names)): raise ValueError(f'Duplicate JAR entry in {path}')
            return {name:z.read(name) for name in names}
    c,b = entries(candidate),entries(baseline)
    altered = sorted(k for k in c.keys() & b.keys() if c[k]!=b[k])
    metadata_only=[]
    mf='META-INF/MANIFEST.MF'
    if loader=='forge' and mf in altered:
        # Forge's unmodified production Gradle manifest embeds the build wall-clock time.
        timestamp=rb'(?m)^Implementation-Timestamp: [0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:]{8}[+-][0-9]{4}\r?$'
        if all(len(re.findall(timestamp,blob[mf]))==1 for blob in (b,c)) and re.sub(timestamp,b'',c[mf])==re.sub(timestamp,b'',b[mf]):
            altered.remove(mf); metadata_only.append('Implementation-Timestamp')
    extra=sorted(c.keys()-b);missing=sorted(b.keys()-c)
    return {'candidateSHA256':digest(candidate.read_bytes()),'baselineSHA256':digest(baseline.read_bytes()),
            'entries':len(c),'classCount':sum(k.endswith('.class') for k in c),
            'added':extra,'removed':missing,'changed':altered,'knownManifestFieldsChanged':metadata_only,
            'contentParity':not(extra or missing or altered)}


def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('nodes',nargs='*')
    for j in (17,21,25): p.add_argument(f'--java{j}',default=os.getenv(f'JAVA{j}_HOME'))
    p.add_argument('--offline',action='store_true');p.add_argument('--matrix',action='store_true')
    p.add_argument('--generate-only',action='store_true')
    p.add_argument('--baseline-root',type=Path,help='Untouched baseline checkout with previously built <target>/build/libs/*.jar')
    args=p.parse_args(); nodes=matrix()
    if args.matrix:
        print(json.dumps({'schema':1,'modId':'bubble_anyway','status':'declared-build-targets','nodes':nodes},indent=2));return
    selected = args.nodes or list(nodes)
    if len(set(selected))!=len(selected) or any(n not in nodes for n in selected):p.error('Select unique nodes from --matrix')
    gradle(HERE,args.java25,[f':{n}:exportBubbleSources' for n in selected],args.offline)
    qa=HERE/'build/qa';qa.mkdir(parents=True,exist_ok=True)
    for n in selected:
        count=verify_export(n);print(f'{n}: {count} canonical sources verified',flush=True)
        if args.generate_only:continue
        info=nodes[n];gradle(ROOT/n,getattr(args,f"java{info['jdk']}"),[f'-PbubbleStonecutterNode={n}','build'],args.offline)
        if args.baseline_root:
            rel=Path(n)/'build/libs'/f"bubble_anyway-{info['modVersion']}.jar"
            result=compare(ROOT/rel,args.baseline_root/rel,info['loader'])
            (qa/f'{n}-parity.json').write_text(json.dumps(result,indent=2),'utf8')
            if not result['contentParity']:raise ValueError(f'{n}: binary mismatch: {result}')
            print(f"{n}: {result['classCount']} identical classes; {result['entries']} entries",flush=True)

if __name__=='__main__':main()
