const cnDate = (time = Date.now()) => new Date(new Date(time).getTime() + 8 * 3600000).toISOString();
const day = (time = Date.now()) => cnDate(time).slice(0, 10);
const clock = time => cnDate(time).slice(11, 16);
const when = time => time ? day(time) + ' ' + clock(time) : '';
const plusDays = (date, days) => new Date(Date.parse(date + 'T00:00:00Z') + days * 86400000).toISOString().slice(0, 10);
const bounds = date => ({from: date + 'T00:00:00+08:00', to: plusDays(date, 1) + 'T00:00:00+08:00'});
const yuan = amount => amount == null ? '—' : '¥' + Number(amount).toFixed(2);
const queueNumber = number => String(number).padStart(3,'0');
const statuses = {
  BOOKED: '待就诊', CHECKED_IN: '已到诊', IN_TREATMENT: '就诊中', COMPLETED: '已完成',
  NO_SHOW: '未到诊', PATIENT_CANCELLED: '已取消', CLINIC_CANCELLED: '门店取消', RESCHEDULED: '已改约',
  IN_PROGRESS: '接诊中', PENDING: '待支付', PAID: '已支付', PARTIALLY_REFUNDED: '部分退款', REFUNDED: '已退款',
  VOIDED: '已作废', CONFIRMED: '已确认', SUPERSEDED: '已更正', NO_PAYMENT_DUE: '无需支付'
};
function appointment(row) {
  const canChange = row.status === 'BOOKED' && Date.parse(row.startAt) > Date.now();
  const confirmed = row.confirmationStatus === 'CONFIRMED';
  return {
    ...row, time: when(row.startAt), endTime: clock(row.endAt), price: yuan(row.referencePriceSnapshot),
    label: row.status === 'BOOKED' && !confirmed ? '待确认' : statuses[row.status] || row.status,
    tone: ['BOOKED', 'CHECKED_IN', 'COMPLETED'].includes(row.status) ? 'green' : 'gray',
    canChange, canConfirm: canChange && !confirmed
  };
}
const viewError = error => error.status === 401 ? '登录已过期，请重新登录。' : error.message;
module.exports = {day, clock, when, plusDays, bounds, yuan, queueNumber, statuses, appointment, viewError};
