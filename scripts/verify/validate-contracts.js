const fs = require('node:fs')
const assert = require('node:assert/strict')
const api = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'))
assert.equal(api.openapi, '3.1.0')
function reference(ref) {
  assert.ok(ref.startsWith('#/'), 'Only local contract references are supported')
  let value = api
  for (const segment of ref.slice(2).split('/')) value = value && value[segment.replace(/~1/g, '/').replace(/~0/g, '~')]
  assert.ok(value, 'Unresolved reference: ' + ref)
  return value
}
function scan(value) {
  if (!value || typeof value !== 'object') return
  if (value.$ref) reference(value.$ref)
  Object.values(value).forEach(scan)
}
scan(api)
const ids = new Set()
for (const [path, item] of Object.entries(api.paths)) {
  for (const [method, operation] of Object.entries(item)) {
    if (!['get', 'post', 'put', 'patch', 'delete'].includes(method)) continue
    assert.ok(operation.operationId)
    assert.ok(!ids.has(operation.operationId), 'Duplicate operationId')
    ids.add(operation.operationId)
    const parameters = [...(item.parameters || []), ...(operation.parameters || [])].map(p => p.$ref ? reference(p.$ref) : p)
    const segments = [...path.matchAll(/\{([^}]+)\}/g)].map(m => m[1])
    for (const name of segments) assert.ok(parameters.some(p => p.in === 'path' && p.name === name && p.required === true), 'Missing required path parameter: ' + path)
    for (const p of parameters.filter(p => p.in === 'path')) assert.ok(segments.includes(p.name), 'Unused path parameter')
    assert.ok(Object.keys(operation.responses).some(status => /^2\d\d$/.test(status)), 'Missing success response')
  }
}
console.log(`契约静态检查通过：${ids.size} 个接口，引用与路径参数一致。`)
