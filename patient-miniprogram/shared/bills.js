const api = require('./api');
const {when, yuan} = require('./display');

const path = '/me/patient/bills';
const status = {
  PENDING: ['待支付', 'orange'], PAID: ['已缴费', 'green'],
  PARTIALLY_REFUNDED: ['部分退款', 'gray'], REFUNDED: ['已退款', 'gray'],
  CANCELLED: ['已撤销', 'gray'], NO_PAYMENT_DUE: ['无需支付', 'gray']
};
const toBill = row => ({...row, label: status[row.status][0], tone: status[row.status][1],
  total: yuan(row.totalAmount), received: yuan(row.receivedAmount), refunded: yuan(row.refundedAmount),
  time: when(row.paidAt || row.createdAt), hasRefund: Number(row.refundedAmount)>0});

const list = (query = {}) => api.request(path + '?' + api.query(query));
const pay = async bill => toBill(await api.write(path + '/' + bill.id + '/pay', 'POST',
  {expectedVersion: bill.version}, 'patient-bill:pay:' + bill.id));
const issue = bill => api.request(path + '/' + bill.id + '/reimbursement?' + api.query({kind: bill.kind}), {method: 'PUT'});

function open(selection = null) {
  getApp().billSelection = selection;
  wx.switchTab({url: '/pages/bills/index'});
}

module.exports = {list, toBill, pay, issue, open};
