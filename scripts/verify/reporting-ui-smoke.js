const assert = require('node:assert/strict')
module.exports = async function reportingSmoke({ api, page }) {
  await api.demoLogin('manager-1')
  const quarter = await page('quarter', 'packages/reporting/pages')
  assert.equal(quarter.data.report.metricVersion, 'v1'); assert.equal(quarter.data.report.clinics.length, 1)
  await quarter.export(); assert.equal(quarter.data.error, ''); assert.ok(quarter.data.exported)
  assert.equal(quarter.data.report.generatedAt, quarter.data.exported.report.generatedAt)
  let clipboard = ''; wx.setClipboardData = options => { clipboard = options.data }; quarter.copy()
  assert.equal(JSON.parse(clipboard).exportId, quarter.data.exported.exportId)
  let fileData = '', sharedPath = ''; wx.env = { USER_DATA_PATH: '/synthetic-miniapp' }
  wx.getFileSystemManager = () => ({ writeFile(options) { fileData = options.data; options.success() } })
  wx.shareFileMessage = options => { sharedPath = options.filePath }; quarter.save(); quarter.share()
  assert.equal(JSON.parse(fileData).contentHash, quarter.data.exported.contentHash); assert.ok(sharedPath.endsWith('.json'))
  const scope = quarter.data.exported.report.scope
  const details = await page('details', 'packages/reporting/pages', { clinicIds: scope.clinicIds.join(','), year: String(scope.year), quarter: String(scope.quarter), kind: 'APPOINTMENT' })
  assert.equal(details.data.metricVersion, 'v1'); assert.equal(details.data.total, quarter.data.report.summary.appointmentCount)
  await details.kind({ detail: { value: '1' } }); assert.equal(details.data.error, '')
  for (const row of quarter.data.exported.details) for (const key of ['patientId', 'name', 'mobile', 'clinicalSummary', 'resultNote', 'selfNote']) assert.ok(!Object.prototype.hasOwnProperty.call(row, key))
  await api.logout(); assert.equal(quarter.data.report, null); assert.equal(quarter.data.exported, null); assert.equal(details.data.rows.length, 0)
  await api.demoLogin('chain-admin')
  const combined = await page('quarter', 'packages/reporting/pages'); assert.ok(combined.data.report.clinics.length >= 2)
  await api.logout()
  console.log('PASS: manager scope -> quarterly summary/details -> same-snapshot export -> copy/save/share handlers -> admin cross-clinic summary -> logout clears views')
}
