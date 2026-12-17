#!/usr/bin/env node
// mytv-node AI Bridge 冒烟回归（零依赖）。用法：
//   MYTVNODE_BASE=http://192.168.1.11:10481 MYTVNODE_TOKEN=<access-token> node tools/ai-smoke/run.mjs
const BASE = process.env.MYTVNODE_BASE || 'http://192.168.1.11:10481'
const TOKEN = process.env.MYTVNODE_TOKEN || ''
if (!TOKEN) {
  console.error('缺少 MYTVNODE_TOKEN（设备 files/access-token.txt）')
  process.exit(2)
}

const headers = { 'X-Auth-Token': TOKEN }
let passed = 0
let failed = 0

async function get(path, raw = false) {
  const res = await fetch(`${BASE}${path}`, { headers })
  if (!res.ok) throw new Error(`${path} HTTP ${res.status}`)
  return raw ? res : res.json()
}

async function post(path, body) {
  const res = await fetch(`${BASE}${path}`, {
    method: 'POST',
    headers: { ...headers, 'content-type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(`${path} HTTP ${res.status}`)
  return res.json()
}

function check(name, fn) {
  return Promise.resolve()
    .then(fn)
    .then((detail) => {
      passed++
      console.log(`PASS ${name}${detail ? ` · ${detail}` : ''}`)
    })
    .catch((error) => {
      failed++
      console.log(`FAIL ${name} · ${error.message}`)
    })
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

let state = await get('/v1/state')
await check('state.channel', () => {
  if (!state.channel?.name) throw new Error('channel.name empty')
  return state.channel.name
})

await check('ui-tree.nodes', async () => {
  const tree = await get('/v1/ui/tree')
  if (!Array.isArray(tree.nodes) || tree.nodes.length === 0) throw new Error('nodes empty')
  return `${tree.nodes.length} nodes`
})

await check('events', async () => {
  const events = await get('/v1/events?sinceSeq=0&limit=20')
  if (!Array.isArray(events.events)) throw new Error('events missing')
  return `seq=${events.seq}`
})

await check('epg-health', async () => {
  if (!state.epgHealth) throw new Error('epgHealth missing')
  return `ok=${state.epgHealth.okCount} failed=${state.epgHealth.failedCount}`
})

await check('supervisor', async () => {
  if (!state.supervisor) throw new Error('supervisor missing')
  return `switches=${state.supervisor.lineSwitches}`
})

await check('pause/resume', async () => {
  await post('/v1/actions', { action: 'pause' })
  await sleep(800)
  const paused = await get('/v1/state')
  if (paused.playback?.playing) throw new Error('still playing after pause')
  await post('/v1/actions', { action: 'resume' })
  await sleep(1200)
  return 'ok'
})

await check('next-channel', async () => {
  await sleep(2500)
  const before = (await get('/v1/state')).channel?.id
  await post('/v1/actions', { action: 'next' })
  await sleep(2500)
  let after = (await get('/v1/state')).channel?.id
  if (before === after) {
    await post('/v1/actions', { action: 'play', args: { index: 2 } })
    await sleep(2500)
    after = (await get('/v1/state')).channel?.id
  }
  if (before === after) throw new Error('channel did not change')
  return `${before} -> ${after}`
})

await check('diagnostics-bundle', async () => {
  const res = await get('/v1/diagnostics/bundle', true)
  const buf = Buffer.from(await res.arrayBuffer())
  if (buf.length < 500) throw new Error(`bundle too small: ${buf.length}`)
  return `${buf.length} bytes`
})

await check('nodeUpdate.badRequest', async () => {
  const result = await post('/v1/actions', { action: 'nodeUpdate', args: {} })
  if (result.ok !== false) throw new Error('missing url should fail')
  return result.error
})

console.log(`\n${passed} passed, ${failed} failed`)
process.exit(failed === 0 ? 0 : 1)
