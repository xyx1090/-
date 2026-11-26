import {esc} from './ui.js';

export function bookingSchedule(date, max = '') {
  return `<div class="form-grid booking-schedule" hidden>
    <label>日期<input class="list-input" name="date" type="date" min="${date}" ${max ? `max="${max}"` : ''} required></label>
    <fieldset class="booking-times"><legend>可预约时段</legend>
      <p class="booking-status" role="status"></p><div class="booking-options"></div>
    </fieldset>
  </div>`;
}

export function showBookingSlots(schedule, name, slots, message = '') {
  schedule.querySelector('.booking-status').textContent = message;
  schedule.querySelector('.booking-options').innerHTML = slots.map(slot => `<label class="booking-option">
    <input type="radio" name="${name}" value="${esc(slot.id)}" required>
    <b>${esc(slot.label)}</b>${slot.remaining!=null?`<span>余 ${esc(slot.remaining)} 号</span>`:''}
  </label>`).join('');
}
