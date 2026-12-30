import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'
import { fingerprints, readVersions, root } from './metadata.mjs'
import { bumpVersions, verifyEvolution } from './version-policy.mjs'
import { backendHash, verifiedFrozenClient } from './frozen-client.mjs'

const versions = readVersions()
const args = process.argv.slice(2)
const frozen = args.indexOf('--frozen-client')
const force = args.find(value => value.startsWith('--force='))?.slice(8)
function releaseInputs() {
  if (frozen < 0) {
    if (!fs.existsSync(path.join(root, 'frontend/package-lock.json')) || !fs.existsSync(path.join(root, 'native/androidApp/build.gradle.kts')))
      throw Error('Missing Vue or Capacitor inputs. For a server-only checkout use --frozen-client <export directory>.')
    return fingerprints(versions)
  }
  const input = args[frozen + 1]
  if (!input || input.startsWith('--') || args.lastIndexOf('--frozen-client') !== frozen)
    throw Error('Expected --frozen-client <export directory>')
  if (args.some(arg => arg.startsWith('--force=') && arg !== '--force=backend')) throw Error('Cannot bump a frozen client')
  const {client} = verifiedFrozenClient(path.resolve(input), versions)
  return {backend: backendHash(versions), frontend: client.metadata.sourceHash, android: client.metadata.nativeRuntime}
}
const current = releaseInputs()
const changed = Object.keys(current).filter(part => current[part] !== versions.fingerprints[part])
if (process.argv.includes('--bump')) {
  if (force && !['frontend', 'backend', 'android'].includes(force)) throw new Error('Unknown component')
  const result = bumpVersions(versions, current, force)
  fs.writeFileSync(path.join(root, 'release/versions.json'), JSON.stringify(result.versions, null, 2) + '\n')
  console.log(result.changed.length ? `Versions recorded: ${result.changed.join(', ')}` : 'Versions already match source inputs.')
} else {
  if (changed.length) throw new Error(`Changed release inputs: ${changed.join(', ')}. Run node scripts/release/versions.mjs --bump${frozen < 0 ? '' : ' --frozen-client <export directory>'} before committing.`)
  let previous
  try { previous = execFileSync('git', ['show', 'HEAD^:release/versions.json'], { cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }) } catch { /* first versioned release */ }
  if (previous) verifyEvolution(versions, JSON.parse(previous))
  console.log('Component versions match release inputs.')
}
