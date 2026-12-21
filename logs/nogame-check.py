#!/usr/bin/env python3
"""Checks the mod's code where the game's own classes are not at hand (cloud workspace). It is not a compile: Gradle on the PC is.
javac runs over everything with only gson on the class path. Errors that come from the missing game classes are the same as in the
base commit; what is left is ours: wrong names, arguments, types, missing imports. Also lists game names no older code uses.
usage: python3 logs/nogame-check.py [--base <commit that compiled>] [--gson <jar>] [--javac <path>] [--root <checkout>] [file filter ...]"""
import argparse, collections, os, re, subprocess, sys, tempfile, glob
a = argparse.ArgumentParser(); a.add_argument('--base', default='35a75bb5a7381a70ba4233239d9be7765e88b6c8ae7cd101669992e18733e96e'); a.add_argument('--gson', default='/opt/maven/lib/gson-2.13.1.jar')
a.add_argument('--javac', default='/usr/lib/jvm/java-25-openjdk-amd64/bin/javac'); a.add_argument('--stubs', default='/tmp/stub/src', help='own signatures of the most used game classes, if there are any'); a.add_argument('--root', default=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))); a.add_argument('filter', nargs='*'); o = a.parse_args()
DIRS = ['src/main/java', 'src/mc-26.4/java', 'src/mc-26.3-on/java', 'src/gametest/java', 'src/gametest-26.4/java']; GAME = r'(?:net\.minecraft|com\.mojang|net\.fabricmc|org\.spongepowered|org\.joml|it\.unimi|io\.netty|org\.lwjgl|org\.slf4j)'
def files(root): return sorted(f for d in DIRS for f in glob.glob(f'{root}/java-mod/{d}/**/*.java', recursive=True))
def run(root):
    out = tempfile.mkdtemp(); env = {k: v for k, v in os.environ.items() if k != 'JAVA_TOOL_OPTIONS'}
    p = subprocess.run([o.javac, '-proc:none', '-XDshould-stop.ifError=FLOW', '-XDrawDiagnostics', '-Xmaxerrs', '1000000', '-Xmaxwarns', '1', '--release', '25', '-cp', o.gson, '-d', out, '-J-Xmx2g'] + files(root) + (glob.glob(o.stubs + '/**/*.java', recursive=True) if o.stubs else []), capture_output=True, text=True, env=env, cwd=root)
    r = []; 
    for l in (p.stdout + p.stderr).splitlines():
        m = re.match(r'(\S+\.java):(\d+):(\d+): (compiler\.err\.[a-z.]+)(?:: ?)?(.*)', l)
        if m: r.append((m[1], int(m[2]), int(m[3]), m[4][13:], m[5]))
    subprocess.run(['rm', '-r', out]); return r
def texts(root): return {f: open(f, encoding='utf-8').read() for f in files(root)}
def byname(t):
    d = collections.defaultdict(list)
    for f, s in t.items(): d[os.path.basename(f)].append((f, s.split('\n')))
    return d
cache = f'/tmp/chk/base-{o.base[:10]}'
if not os.path.isdir(cache):
    os.makedirs(cache); subprocess.run(f'git -C "{o.root}" archive {o.base} java-mod | tar x -C {cache}', shell=True, check=True)
bt, nt = texts(cache), texts(o.root); be, ne = run(cache), run(o.root); bn, nn = byname(bt), byname(nt)
def line(names, e):
    for f, ls in names[e[0]]:
        if e[1] <= len(ls): return re.sub(r'\s+', '', ls[e[1] - 1])
    return ''
def what(e): return re.sub(r'@\d+', '@', e[4])
old = collections.Counter((e[0], e[3], what(e)) for e in be); oldnames = {e[4].split(',')[1].strip() for e in be if e[3].startswith('cant.resolve') and ',' in e[4]} | {e[4].strip() for e in be if e[3] == 'doesnt.exist'}
imports = set(re.findall(r'import (?:static )?(' + GAME + r'[\w.]*)', '\n'.join(bt.values()))); known = {i.split('.')[-1] for i in imports}; pk = {i.rsplit('.', 1)[0] for i in imports}
bad = []; seenimp = set()
for e in ne:
    if o.filter and not any(x in e[0] for x in o.filter): continue
    k, d = e[3], e[4]; parts = [x.strip() for x in d.split(',')]
    if nn[e[0]] == []: continue # in a stub
    if (e[0], k, what(e)) in old and not (k.startswith('cant.resolve') and parts[0] == 'kindname.class' and parts[1] in known): continue
    if k == 'doesnt.exist':
        if re.match(GAME, d.strip()): continue
    if k == 'method.does.not.override.superclass' : bad.append((e, 'check: overrides a game method?')); continue
    if k.startswith('cant.resolve'):
        pm = re.search(r'kindname\.package, ([\w.]+)', d)
        if pm and re.search(re.escape(pm[1] + '.' + parts[1]) + r'\b', '\n'.join(bt.values())): continue
        kind, name = parts[0], parts[1]; src = '\n'.join(s for f, ls in nn[e[0]] for s in ls)
        if kind in ('kindname.class', 'kindname.variable') and name in (known | oldnames):
            if re.search(r'import (static )?[\w.]+\.' + re.escape(name) + r';', src): continue
            wild = [w for w in re.findall(r'import (?:static )?(' + GAME + r'[\w.]*)\.\*;', src)]
            if any(f'{w}.{name}' in imports or re.search(re.escape(w) + r'\.' + name + r'\b', '\n'.join(bt.values())) for w in wild): continue
            if wild: 
                if any(re.search(r'import (?:static )?' + re.escape(w) + r'\.\*;', s) and re.search(r'\b' + name + r'\b', s) for w in wild for s in bt.values()): continue
            if (e[0], name) not in seenimp: seenimp.add((e[0], name)); bad.append((e, 'no import for this game name in this file?'))
            continue
        if re.search(r'import (static )?' + GAME + r'[\w.]*\.' + re.escape(name) + r';', src): continue
    if k in ('prob.found.req', 'cant.apply.symbol', 'cant.apply.symbols') and 'compiler.misc.diamond' in d and 'java.lang.Object' in d: continue
    bad.append((e, ''))
for e, n in bad: print(f'{e[0]}:{e[1]}:{e[2]} {e[3]}: {e[4][:300]} {("[" + n + "]") if n else ""}\n    {line(nn, e)[:200]}')
TOKEN = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'|//[^\n]*|/\*[\s\S]*?\*/')
strip = lambda s: TOKEN.sub(' ', s)
clean = {f: strip(s) for f, s in nt.items()}; before = '\n'.join(strip(s) for s in bt.values())
bm = set(re.findall(r'(?:\.|::)\s*([A-Za-z_]\w*)', before)); new = collections.defaultdict(set)
for f, s in clean.items():
    if '/blueprint/mod/core/' in f or '/blueprint/mod/api/' in f or o.filter and not any(x in f for x in o.filter): continue
    for m in set(re.findall(r'(?:\.|::)\s*([A-Za-z_]\w*)', s)) - bm: new[m].add(os.path.basename(f))
alldecl = set(re.findall(r'[\w>\]]\s+([a-zA-Z_]\w*)\s*(?=\(|=|;|,|\)|\{)', '\n'.join(clean.values())))
game = {m: v for m, v in new.items() if m not in alldecl}
print(f'\n{len(bad)} findings. Member names no older code uses and this code does not declare (Java library or game; check the game ones on the PC):')
for m in sorted(game): print('  ' + m + ': ' + ', '.join(sorted(game[m])))
names = lambda t: set(re.findall(r'(' + GAME + r'(?:\.[a-z_]\w*)*(?:\.[A-Z]\w*))', t))
nimports = sorted(names('\n'.join(clean.values())) - names(before))
print('Game classes named for the first time: ' + (', '.join(nimports) or 'none')); sys.exit(1 if bad else 0)
