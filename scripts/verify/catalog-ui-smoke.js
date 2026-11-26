// Executes real page handlers against the packaged loopback API. No visual/device claim.
const assert = require('node:assert/strict')
const path = require('node:path')
const { createSession } = require('../../miniprogram/services/session')
const { createClient } = require('../../miniprogram/services/request')
const base = process.argv[2]
if (!/^http:\/\/127\.0\.0\.1:[0-9]+\/api\/v1$/.test(base)) throw new Error('Only the local demo API is allowed')
const storage = new Map()
global.wx = {
  getStorageSync: key => storage.get(key), setStorageSync: (key, value) => storage.set(key, value),
  showToast() {}, reLaunch() {},
  request(options) {
    fetch(options.url, { method: options.method, headers: options.header,
      body: options.data === undefined ? undefined : JSON.stringify(options.data), signal: AbortSignal.timeout(options.timeout) })
      .then(async response => {
        const body = await response.text()
        options.success({ statusCode: response.status, data: body ? JSON.parse(body) : null })
      }).catch(() => options.fail())
  }
}
const session = createSession(wx), api = createClient(wx, session, base)
global.getApp = () => ({ session, api })
const pages = []
async function page(name, area = 'packages/management/pages', query = {}) {
  let definition
  global.Page = value => { definition = value }
  const filename = path.resolve(__dirname, '../../miniprogram', area, name, 'index.js')
  delete require.cache[require.resolve(filename)]
  require(filename)
  const instance = { ...definition, data: structuredClone(definition.data), setData(values) {
    for (const [key, value] of Object.entries(values)) {
      const parts = key.replace(/\[(\d+)\]/g, '.$1').split('.'); let target = this.data
      for (const part of parts.slice(0, -1)) target = target[part]
      target[parts.at(-1)] = value
    }
  } }
  pages.push(instance); instance.onLoad(query); await instance.onShow()
  assert.equal(instance.data.error, '', name + ' load'); if (Object.prototype.hasOwnProperty.call(instance.data, 'authorized')) assert.equal(instance.data.authorized, true)
  return instance
}
const edit = (instance, id) => instance.edit({ currentTarget: { dataset: { id } } })
async function save(instance) {
  await instance.save(); assert.equal(instance.data.error, ''); assert.equal(instance.data.saving, false)
}
async function main() {
  await api.demoLogin('chain-admin')
  const clinics = await page('clinics'); assert.ok(clinics.data.rows.length >= 2)
  const clinic = clinics.data.rows[0]; edit(clinics, clinic.id); await save(clinics)
  assert.equal(clinics.data.rows.find(r => r.id === clinic.id).version, clinic.version + 1)
  const staff = await page('staff'); assert.ok(staff.data.rows.length >= 4); assert.ok(staff.data.grants.length >= 7)
  const doctor = staff.data.rows[0]; edit(staff, doctor.id); await save(staff)
  assert.equal(staff.data.rows.find(r => r.id === doctor.id).version, doctor.version + 1)
  await api.logout(); assert.equal(staff.data.rows.length, 0); assert.equal(clinics.data.rows.length, 0)
  await api.demoLogin('manager-1')
  const services = await page('services'); assert.ok(services.data.rows.length >= 1)
  const service = services.data.rows[0]; edit(services, service.id); await save(services)
  const updated = services.data.rows.find(r => r.id === service.id)
  assert.equal(updated.referencePrice, service.referencePrice); assert.equal(updated.version, service.version + 1)
  const slots = await page('slots')
  const date = new Date(Date.now() + 30 * 86400000).toISOString().slice(0, 10)
  slots.setData({ filterDate: date, form: { startDate: date, endDate: date, startTime: '09:00', endTime: '09:30' } })
  await slots.reload(); await save(slots)
  const slot = slots.data.rows.find(r => r.status === 'OPEN' && r.startLabel.endsWith('09:00'))
  assert.ok(slot); edit(slots, slot.id); slots.setData({ statusIndex: 2 }); await save(slots)
  assert.equal(slots.data.rows.find(r => r.id === slot.id).status, 'RETIRED')
  assert.equal(session.pending().length, 0)
  // Advance beyond this doctor's prior virtual arrangements, including earlier calendar days' runs.
  let lastArrangement = Date.now() + 60 * 86400000
  for (let current = 0; ; current++) {
    const existing = await catalogPage(slots, current)
    for (const row of existing.items) if (row.doctorId === slot.doctorId && row.status !== 'RETIRED') lastArrangement = Math.max(lastArrangement, Date.parse(row.endAt))
    if (!existing.items.length || (current + 1) * 20 >= existing.total) break
  }
  const bookedDay = new Date(lastArrangement + 86400000).toISOString().slice(0, 10)
  slots.cancelEdit(); slots.setData({ filterDate: bookedDay, form: { startDate: bookedDay, endDate: bookedDay, startTime: '10:00', endTime: '10:30' } })
  await slots.reload(); await save(slots)
  const bookingSlot = slots.data.rows.find(row => row.status === 'OPEN' && row.startLabel.endsWith('10:00'))
  assert.ok(bookingSlot)
  await api.logout(); assert.equal(slots.data.rows.length, 0); assert.equal(services.data.rows.length, 0)
  console.log('PASS: four management page handlers -> real API -> PostgreSQL; updates, slot creation/retirement, logout clearing')
  await api.demoLogin('patient-1')
  const profile = await page('profile', 'pages')
  profile.setData({ form: { name: '课程虚构患者', mobile: '13900000001', selfNote: '仅用于本机演示', expectedVersion: profile.data.form.expectedVersion } })
  await save(profile); assert.equal(profile.data.saved, true)
  const booking = await page('booking', 'pages')
  booking.setData({ date: bookedDay, clinicIndex: booking.data.clinics.findIndex(row => row.id === bookingSlot.clinicId) }); await booking.reload()
  assert.ok(booking.data.rows.some(row => row.id === bookingSlot.id)); booking.setData({ selectedSlotId: bookingSlot.id })
  let destination; wx.redirectTo = value => { destination = value.url }
  await booking.book(); assert.equal(booking.data.error, ''); assert.ok(destination)
  const id = destination.split('id=')[1]
  const mine = await page('appointments', 'pages')
  while (!mine.data.rows.some(row => row.id === id) && (mine.data.page + 1) * 20 < mine.data.total) await mine.next()
  assert.ok(mine.data.rows.some(row => row.id === id))
  const detail = await page('appointment-detail', 'pages', { id }); assert.equal(detail.data.appointment.id, id); assert.equal(detail.data.patient.name, '课程虚构患者')
  assert.equal(detail.data.events[0].type, 'CREATED'); assert.equal(session.pending().length, 0)
  await api.logout(); assert.equal(detail.data.patient, null); assert.equal(profile.data.form.mobile, '')
  await api.demoLogin('doctor-1')
  const assigned = await page('appointments', 'pages', { scope: 'STAFF' })
  while (!assigned.data.rows.some(row => row.id === id) && (assigned.data.page + 1) * 20 < assigned.data.total) await assigned.next()
  assert.ok(assigned.data.rows.some(row => row.id === id))
  await api.logout()
  console.log('PASS: profile -> available slot selection -> booking -> self list/detail -> assigned doctor list; logout clears patient data')
  await require('./followup-ui-smoke')({ api, page, id, bookingSlot })
}
function catalogPage(slots, current) {
  return slots.catalog.slots(slots.data.clinicId, new Date().toISOString(), new Date(Date.now() + 3650 * 86400000).toISOString(), current)
}
main().catch(error => { console.error('FAIL:', error.message); process.exitCode = 1 })
  .finally(async () => { for (const instance of pages) instance.onUnload(); if (session.current()) await api.logout().catch(() => {}) })
