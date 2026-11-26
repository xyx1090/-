// Real page JS handlers in isolated VMs. setData completion is not native rendering or phone timing.
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm'), assert = require('node:assert/strict')
async function main() {
  let input = ''; for await (const data of process.stdin) input += data
  const { base, sessions } = JSON.parse(input)
  if (!/^http:\/\/127\.0\.0\.1:\d+\/api\/v1$/.test(base) || sessions.length !== 20) throw Error('Explicit local test target and twenty sessions required')
  const apiTimes = [], pageTimes = [], quarterTimes = [], counts = {}, errors = []
  const root = path.resolve(__dirname, '../../miniprogram')
  await Promise.all(sessions.map(async account => {
    const cache = new Map(); let definition
    const request = async (method, route, data) => {
      const start = performance.now()
      const response = await fetch(base + route, { method, headers: { Authorization: 'Bearer ' + account.token, 'Content-Type': 'application/json', 'Idempotency-Key': crypto.randomUUID() }, body: data === undefined ? undefined : JSON.stringify(data), signal: AbortSignal.timeout(15000) })
      const body = await response.json(); apiTimes.push(performance.now() - start)
      if (!response.ok) throw Error('HTTP ' + response.status + ' ' + method + ' ' + route.split('?')[0])
      return body
    }
    const api = { read: route => request('GET', route), publicRead: route => request('GET', route), mutate: options => request(options.method, options.path, options.data) }
    const context = vm.createContext({ Date, console: { log() {} }, getApp: () => ({ api, session: { current: () => account, onClear: () => () => {} } }), Page: data => { definition = data }, wx: { showToast() {} } })
    function load(filename) {
      filename = path.resolve(filename); if (!filename.startsWith(root + path.sep)) throw Error('Module outside client')
      if (!path.extname(filename)) filename += '.js'
      if (cache.has(filename)) return cache.get(filename).exports
      const module = { exports: {} }; cache.set(filename, module)
      vm.runInContext('(function(require,module,exports){' + fs.readFileSync(filename, 'utf8') + '\n})', context, { filename })(name => load(path.resolve(path.dirname(filename), name)), module, module.exports)
      return module.exports
    }
    function page(relative, query = {}) {
      load(path.join(root, relative)); const instance = { ...definition, data: structuredClone(definition.data), setData(values) {
        for (const [key, value] of Object.entries(values)) { const parts = key.replace(/\[(\d+)\]/g, '.$1').split('.'); let target = this.data; for (const part of parts.slice(0, -1)) target = target[part] ||= {}; target[parts.at(-1)] = value }
      } }; instance.onLoad(query); return instance
    }
    const patient = account.role === 'PATIENT', doctor = account.role === 'DOCTOR'
    const profile = patient ? page('pages/profile/index.js') : null
    const view = patient || doctor ? page('pages/appointments/index.js', doctor ? { scope: 'STAFF' } : {}) : page('packages/reporting/pages/quarter/index.js')
    if (!patient && !doctor) view.setData({ year: '2026', quarterIndex: 0 })
    for (let step = 0; step < 10; step++) {
      const start = performance.now()
      try {
        if (patient && step === 0) { await profile.onShow(); assert.equal(profile.data.error, '') }
        else if (patient && step === 1) { await profile.save(); assert.equal(profile.data.saved, true); assert.equal(profile.data.error, '') }
        else { await view.onShow(); assert.equal(view.data.error, ''); if (doctor || patient) assert.ok(Array.isArray(view.data.rows)); else assert.ok(view.data.report) }
        const ms = performance.now() - start; pageTimes.push(ms); if (!patient && !doctor) quarterTimes.push(ms)
        const kind = patient && step === 1 ? 'profileSubmit' : patient && step === 0 ? 'profileRead' : patient ? 'selfAppointments' : doctor ? 'assignedAppointments' : 'quarterSummary'; counts[kind] = (counts[kind] || 0) + 1
      } catch (e) { errors.push({ role: account.role, step, message: e.message.slice(0, 160) }) }
    }
    // Revoke temporary load tokens once no further requests need them.
    await fetch(base + '/auth/session', { method: 'DELETE', headers: { Authorization: 'Bearer ' + account.token } })
  }))
  const p95 = values => [...values].sort((a, b) => a - b)[Math.ceil(values.length * .95) - 1]
  const result = { measuredAt: new Date().toISOString(), environment: 'local-test', users: 20, logicalOperations: pageTimes.length, httpRequests: apiTimes.length, counts, failures: errors, apiP95Ms: p95(apiTimes), pageHandlerP95Ms: p95(pageTimes), quarterHandlerMaxMs: Math.max(...quarterTimes), actualPhoneRendering: 'UNVERIFIED', actualCloud2GB: 'UNVERIFIED' }
  process.stdout.write(JSON.stringify(result)); if (errors.length || pageTimes.length !== 200 || result.apiP95Ms > 3000 || result.pageHandlerP95Ms > 3000 || result.quarterHandlerMaxMs > 5000) process.exitCode = 1
}
main().catch(() => { process.stderr.write('Local load execution failed; no session data printed.'); process.exitCode = 1 })
