const assert = require('node:assert/strict')
const { createCatalog } = require('../../miniprogram/services/catalog')
const { beijingTime } = require('../../miniprogram/utils/time')
module.exports = async function followup({ api, page, id, bookingSlot }) {
  await api.demoLogin('manager-1')
  const catalog = createCatalog(api), clinic = bookingSlot.clinicId
  const now = Date.now(), end = now + 86400000
  const reserved = await api.read('/clinics/' + clinic + '/slots?includeClosed=true&size=100&from=' + encodeURIComponent(new Date(now).toISOString()) + '&to=' + encodeURIComponent(new Date(end).toISOString()))
  let start = now + 2 * 3600000
  for (const row of reserved.items.filter(row => row.doctorId === bookingSlot.doctorId && row.status !== 'RETIRED')) start = Math.max(start, Date.parse(row.endAt) + 60000)
  assert.ok(start + 1800000 < end, 'demo day must have room for a new virtual slot')
  const target = await catalog.saveSlot(clinic, null, { doctorId: bookingSlot.doctorId, startAt: new Date(start).toISOString(), endAt: new Date(start + 1800000).toISOString() })
  await api.logout(); await api.demoLogin('patient-1')
  const original = await page('appointment-detail', 'pages', { id }); await original.confirm()
  assert.equal(original.data.appointment.confirmationStatus, 'CONFIRMED')
  const move = await page('reschedule', 'pages', { id })
  move.setData({ date: beijingTime(target.startAt).slice(0, 10), clinicIndex: move.data.clinics.findIndex(row => row.id === clinic), reason: '课程虚构改约' })
  await move.reload(); assert.ok(move.data.rows.some(row => row.id === target.id)); move.setData({ selectedSlotId: target.id })
  let destination; wx.redirectTo = result => { destination = result.url }
  await move.book(); assert.equal(move.data.error, ''); assert.ok(destination)
  const replacementId = destination.split('id=')[1]
  const changed = await api.read('/appointments/' + id); assert.equal(changed.status, 'RESCHEDULED')
  await api.logout(); await api.demoLogin('manager-1')
  const queue = await page('contact-queue'); assert.ok(queue.data.rows.some(row => row.appointment.id === replacementId))
  const attendance = await page('attendance', 'packages/management/pages', { id: replacementId })
  attendance.setData({ outcomeIndex: 0, note: '虚构未接通记录' }); await attendance.contact()
  assert.equal(attendance.data.error, ''); await queue.reload(); assert.ok(queue.data.rows.some(row => row.appointment.id === replacementId))
  attendance.setData({ outcomeIndex: 2, explicitAnswer: true, note: '虚构明确答复' }); await attendance.contact()
  assert.equal(attendance.data.error, ''); await queue.reload(); assert.ok(!queue.data.rows.some(row => row.appointment.id === replacementId))
  await attendance.checkIn(); assert.equal(attendance.data.appointment.status, 'CHECKED_IN')
  attendance.setData({ reason: '虚构误签到更正' }); await attendance.correct(); assert.equal(attendance.data.appointment.status, 'BOOKED')
  await api.logout(); await api.demoLogin('patient-1')
  const detail = await page('appointment-detail', 'pages', { id: replacementId })
  wx.showModal = options => options.success({ confirm: true, content: '课程虚构取消' })
  detail.cancel()
  const deadline = Date.now() + 10000
  while (detail.data.saving && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 20))
  assert.equal(detail.data.error, ''); assert.equal(detail.data.appointment.status, 'PATIENT_CANCELLED')
  const serviceId = detail.data.appointment.serviceId
  await api.logout()
  console.log('PASS: self confirmation/reschedule -> contact queue -> unreachable/explicit answer -> check-in/correction -> self cancellation')
  await require('./clinical-ui-smoke')({ api, page, slot: target, serviceId })
}
