// Local backends for the runner. Used by the cloud runner or on its own:
//   node runner/backends/local.mjs doctor
//   node runner/backends/local.mjs run --edition java --backend client --fixture fixtures/tiny.nbt --candidate mouse25 --seed 1
// A blocked backend exits 3 and says why. It never falls back to a weaker backend.
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, readFileSync, writeFileSync, renameSync, statfsSync, readdirSync, unlinkSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { freemem, totalmem, setPriority, constants } from 'node:os';
import { join, resolve, dirname, basename } from 'node:path';
import { fileURLToPath } from 'node:url';
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const TOOLS = process.env.BP_TOOLS ?? join(ROOT, 'tools'), JDK = join(TOOLS, 'jdk/jdk-25.0.5.1+2'), GRADLE = join(TOOLS, 'gradle/gradle-9.9.4/lib');
/** At most N game clients at once over all worktrees (N is the number in slots/max). A slot of a process that is gone is free again. */
function slot() {
  const dir = process.env.BP_SLOTS; if (!dir) return () => {};
  // First come, first served: a ticket per waiting run; tickets of ended runs, or of runs that have a slot, do not count.
  const mine = join(dir, 'wait-' + Date.now() + '-' + process.pid); writeFileSync(mine, ''); process.on('exit', () => { try { unlinkSync(mine); } catch {} });
  const alive = p => { try { process.kill(p, 0); return true; } catch (e) { return e.code !== 'ESRCH'; } };
  const first = () => { const has = [1, 2, 3, 4, 5, 6].map(i => { try { return +readFileSync(join(dir, 'slot' + i), 'utf8'); } catch { return 0; } });
    for (const t of readdirSync(dir).filter(f => f.startsWith('wait-')).sort()) { const p = +t.split('-')[2]; if (p === process.pid) return true; if (!alive(p)) { try { unlinkSync(join(dir, t)); } catch {} continue; } if (!has.includes(p)) return false; } return true; };
  for (let told = false; ; told = true) {
    const max = !first() ? 0 : +readFileSync(join(dir, 'max'), 'utf8');
    for (let i = 1; i <= max; i++) { if (i > 2 && freemem() < 1.7 * 2 ** 30) break; const f = join(dir, 'slot' + i); try { const p = +readFileSync(f, 'utf8'); try { process.kill(p, 0); } catch (e) { if (e.code === 'ESRCH') unlinkSync(f); } } catch {} try { writeFileSync(f, String(process.pid), { flag: 'wx' }); return () => { try { unlinkSync(f); } catch {} }; } catch {} }
    if (!told) console.error('waiting for a free client slot'); Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 3000);
  }
}
const sha = (f, a = 'sha256') => createHash(a).update(readFileSync(f)).digest('hex');
const atomic = (f, o) => { writeFileSync(f + '.tmp', JSON.stringify(o, null, 1)); renameSync(f + '.tmp', f); };

/** Content of everything the build reads: the same stamp means the same classes, so Gradle need not run again. */
function stamp(dir, mc) { const h = createHash('sha256'); h.update(mc); const walk = d => { for (const e of readdirSync(d, { withFileTypes: true }).sort((a, b) => a.name < b.name ? -1 : 1)) { if (['build', 'run', 'bin', '.gradle'].includes(e.name)) continue; const p = join(d, e.name); if (e.isDirectory()) walk(p); else { h.update(p); h.update(readFileSync(p)); } } }; walk(dir); return h.digest('hex'); }

export function status() {
  const eula = join(ROOT, 'java-server/eula.txt'), jar = join(ROOT, 'downloads/minecraft-server-26.4.1.jar');
  const bds = existsSync(join(ROOT, 'downloads')) && readdirSync(join(ROOT, 'downloads')).find(f => /^bedrock-server-.*\.zip$/.test(f));
  return {
    'java/client': existsSync(JDK) && existsSync(GRADLE) ? { ready: true, kind: 'real renderer and input handlers, dev account, singleplayer; not the signed-in launcher' } : { ready: false, why: 'toolchain missing' },
    'java/server': !existsSync(jar) ? { ready: false, why: 'server jar missing' } : existsSync(eula) && /^\s*eula\s*=\s*true\s*$/m.test(readFileSync(eula, 'utf8')) ? { ready: false, why: 'EULA accepted by owner, but this backend is not written yet' } : { ready: false, why: 'BLOCKERS.md #1: owner has not accepted the Minecraft EULA' },
    'bedrock/server': { ready: false, why: bds ? 'zip present, but this backend is not written yet' : 'BLOCKERS.md #2: owner must download the server and accept its terms' },
    'bedrock/client': { ready: false, why: 'BLOCKERS.md #4: computer control not set up on the PC' },
  };
}
function doctor() {
  const d = statfsSync(ROOT), gb = n => +(n / 2 ** 30).toFixed(1);
  const pins = [['downloads/minecraft-server-26.4.1.jar', 'sha1', '20079a472e74225dc17f924ae69eb7710b372f58'], ['downloads/temurin-jdk-25.0.5.1_2.zip', 'sha256', '849d380ab0a64d9098e7d3a2de28beb73841c3b255c8284f019ccd8748c5eb5b']];
  const hashes = Object.fromEntries(pins.map(([f, a, w]) => [f, existsSync(join(ROOT, f)) ? (sha(join(ROOT, f), a) === w ? 'ok' : 'BAD HASH') : 'missing']));
  console.log(JSON.stringify({ node: process.version, freeRamGB: gb(freemem()), totalRamGB: gb(totalmem()), freeDiskGB: gb(d.bavail * d.bsize), hashes, backends: status() }, null, 1));
  return Object.values(hashes).every(v => v === 'ok') ? 0 : 1;
}
function run(a) {
  try { setPriority(constants.priority.PRIORITY_BELOW_NORMAL); } catch {} // the test game takes this over: the owner comes first
  const free = slot(); process.on('exit', free); const key = `${a.edition}/${a.backend}`, st = status()[key];
  if (!st) { console.error(`unknown target ${key}`); return 2; }
  if (!st.ready) { console.error(`BLOCKED ${key}: ${st.why}`); return 3; }
  const fixture = resolve(a.fixture ?? ''); if (!a.fixture || !existsSync(fixture)) { console.error('fixture not found'); return 2; }
  const m = /^mouse(\d+)$/.exec(a.candidate ?? 'mouse25'); if (!m) { console.error('candidate must be mouse<degrees per tick>'); return 2; }
  const project = a.project ?? 'java-mod'; if (!['java-mod', 'java-harness'].includes(project)) { console.error('project must be java-mod or java-harness'); return 2; }
  // Another game version than the default: --mc 26.3 or BP_MC=26.3 (java-mod/versions).
  const mc = a.mc ?? process.env.BP_MC ?? ''; if (mc && !existsSync(join(ROOT, project, 'versions', mc + '.properties'))) { console.error('unknown game version ' + mc); return 2; }
  const id = `java-client-${a.test ?? 'build'}-${basename(fixture).replace(/\W+/g, '_')}-${m[0]}-s${a.seed ?? 1}-${new Date().toISOString().replace(/\D/g, '').slice(0, 14)}`, dir = join(ROOT, 'runs', id);
  mkdirSync(dir, { recursive: true });
  const meta = { id, edition: 'java', backend: 'client', backendKind: st.kind, fixture, fixtureSha256: sha(fixture), candidate: m[0], seed: +(a.seed ?? 1), seedUsed: false, worldSeed: process.env.BP_WORLD_SEED ?? null, project, minecraft: mc || 'default', actualMinecraft: null, test: a.test ?? 'build', part: a.part ?? null, ticksPerSecond: +(a.rate ?? 20), speed: +(a.speed ?? process.env.BP_SPEED ?? 1), fault: a.fault ?? null, started: new Date().toISOString(), status: 'running' };
  atomic(join(dir, 'run.json'), meta);
  const env = { ...process.env, ...(mc ? { ORG_GRADLE_PROJECT_mc: mc } : {}), BP_MC: mc, JAVA_HOME: JDK, GRADLE_USER_HOME: join(TOOLS, 'gradle-home'), BP_RUN_DIR: dir, BP_FIXTURE: fixture, BP_TURN: m[1], BP_FAULT: a.fault ?? '', BP_FIXTURES: join(ROOT, 'fixtures'), BP_FILE: basename(fixture), BP_TEST: a.test ?? 'build', BP_RATE: a.rate ?? '20', BP_SPEED: a.speed ?? process.env.BP_SPEED ?? '1', BP_TURNED: a.turned ?? '', BP_PRE: a.pre ?? '0', BP_PROFILE: a.profile ?? (a.fast === '0' ? 'calm' : 'fast'), BP_FILM: a.film ?? 'off', BP_PART: a.part ?? '', BP_MINUTES: a.minutes ?? '14' };
  const opt = { cwd: join(ROOT, project), encoding: 'utf8', timeout: +(a.minutes ?? 14) * 60000 + 60000, maxBuffer: 1 << 28, env }, gradle = (...t) => spawnSync(join(JDK, 'bin/java.exe'), ['-jar', join(GRADLE, 'gradle-gradle-cli-main-9.9.4.jar'), '--console=plain', '--offline', ...t], opt);
  // Gradle compiles, writes down the start command and closes; then the game runs alone. Gradle beside every game cost 0.9 GB.
  // Sounds, languages and fonts of a game version that are not on this PC: borrow another version's list instead of downloading. Textures and models are in the game's own jar.
  const lists = join(TOOLS, 'gradle-home/caches/fabric-loom/assets/indexes'), have = existsSync(lists) ? readdirSync(lists).map(x => x.replace(/\.json$/, '')) : [], lend = mc && !have.some(x => x.startsWith(mc + '-')) ? have.at(-1) : null;
  if (lend) { meta.soundsFrom = lend; atomic(join(dir, 'run.json'), meta); }
  let r;
  if (process.env.BP_GRADLE === '1') r = gradle('runClientGameTest');
  else {
    const file = join(ROOT, project, 'build/client-command.json'), stampFile = join(ROOT, project, 'build/client-command.stamp'), now = stamp(join(ROOT, project), mc);
    let same = false; try { same = existsSync(file) && readFileSync(stampFile, 'utf8') === now && JSON.parse(readFileSync(file, 'utf8')).classpath.every(p => existsSync(p)); } catch {}
    if (!same) for (const x of [file, stampFile]) if (existsSync(x)) unlinkSync(x);
    const g = same ? { status: 0, stdout: 'build reused: not one source byte changed\n' } : gradle('--no-daemon', ...(lend ? ['-x', 'downloadAssets'] : []), 'clientCommand'); if (!same && g.status === 0 && existsSync(file) && stamp(join(ROOT, project), mc) === now) writeFileSync(stampFile, now);
    if (g.status !== 0 || !existsSync(file)) r = { ...g, status: g.status || 1 };
    else {
      if (lend) { const l = join(ROOT, project, '.gradle/loom-cache/launch.cfg'); writeFileSync(l, readFileSync(l, 'utf8').replace(/(--assetIndex\s+)\S+/, '$1' + lend)); }
      const c = JSON.parse(readFileSync(file, 'utf8')), cwd = join(ROOT, project, 'build/run/clientGameTest'), q = x => '"' + x.replace(/\\/g, '\\\\') + '"', args = join(ROOT, project, 'build/client-classpath.txt'); mkdirSync(cwd, { recursive: true });
      writeFileSync(args, '-classpath\n' + q(c.classpath.join(';')) + '\n');
      r = spawnSync(join(JDK, 'bin/java.exe'), ['-Xmx' + (process.env.BP_HEAP ?? '1300M'), ...c.jvm.filter(x => !x.startsWith('@')), '@' + args, c.main, ...c.args], { ...opt, cwd, env: { ...env, ...c.env } }); r.stdout = (g.stdout ?? '') + (r.stdout ?? '');
    }
  }
  const clientLog = (r.stdout ?? '') + (r.stderr ?? ''), actualMinecraft = /Loading Minecraft ([0-9.]+) with Fabric Loader/.exec(clientLog)?.[1] ?? null;
  writeFileSync(join(dir, 'client.log'), clientLog);
  const shots = join(ROOT, project, 'build/run/clientGameTest/screenshots'); if (existsSync(shots)) cpSync(shots, join(dir, 'screenshots'), { recursive: true });
  const res = existsSync(join(dir, 'result.json')) ? JSON.parse(readFileSync(join(dir, 'result.json'), 'utf8')) : null;
  Object.assign(meta, { actualMinecraft, status: res ? (res.passed && r.status === 0 ? 'passed' : 'failed') : 'no-result', exit: r.status, finished: new Date().toISOString(), result: res });
  atomic(join(dir, 'run.json'), meta); console.log(JSON.stringify(meta, null, 1));
  return meta.status === 'passed' ? 0 : 1;
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const [cmd, ...rest] = process.argv.slice(2), a = {};
  for (let i = 0; i < rest.length; i += 2) a[rest[i].replace(/^--/, '')] = rest[i + 1];
  process.exit(cmd === 'doctor' ? doctor() : cmd === 'run' ? run(a) : (console.error('doctor | run'), 2));
}
