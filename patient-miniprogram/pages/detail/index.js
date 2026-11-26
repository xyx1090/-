const api = require('../../shared/api');
const bills = require('../../shared/bills');
const {appointment, statuses, when, yuan, viewError} = require('../../shared/display');

const titles = {appointment: '预约详情', encounter: '就诊详情', invoice: '账单详情'};
const paths = {appointment: '/appointments', encounter: '/encounters', invoice: '/invoices'};
const receiptMethods = {CASH: '现金', BANK_TRANSFER: '银行转账', OTHER_OFFLINE: '其他线下收款'};
const validPayments = records => (records || []).filter(row => row.valid)
  .map(row => ({id: row.id, price: yuan(row.amount), time: when(row.occurredAt), method: receiptMethods[row.method]}));
const reasons = [
  {code: 'SCHEDULE_CONFLICT', label: '时间冲突'}, {code: 'ILLNESS', label: '身体原因'},
  {code: 'TRANSPORT', label: '交通原因'}, {code: 'COST', label: '费用原因'}, {code: 'OTHER', label: '其他原因'}
];

Page({
  data: {kind: '', title: '', item: null, error: '', busy: false, loading: false, cancelling: false,
    registration: null, feeError: '', paying: false,
    reasons, reasonIndex: 0, notes: ''},
  onLoad({kind, id}) {
    if (!Object.prototype.hasOwnProperty.call(paths, kind) || !/^[a-f0-9-]{36}$/i.test(id || '')) {
      this.setData({error: '无法打开该记录。'});
      return;
    }
    this.id = id;
    this.setData({kind, title: titles[kind]});
    wx.setNavigationBarTitle({title: titles[kind]});
  },
  onShow() { if (this.id) return this.reload(); },
  async onPullDownRefresh() {
    try { if (this.id) await this.reload(); } finally { wx.stopPullDownRefresh(); }
  },
  async reload() {
    const identity = api.current();
    const {kind} = this.data;
    this.setData({error: '', loading: true, item: null});
    try {
      const row = await api.request(paths[kind] + '/' + this.id);
      if (identity !== api.current()) return;
      let item;
      if (kind === 'appointment') {
        item = {...appointment(row), replacementTime: when(row.rescheduledTo?.startAt)};
      } else {
        const [clinics, published] = await Promise.all([
          api.list('/clinics').catch(() => []),
          kind === 'encounter' ? api.request('/encounters/' + this.id + '/plan/published').catch(error => {
            if (error.status === 404) return null;
            throw error;
          }) : null
        ]);
        const clinicName = clinics.find(clinic => clinic.id === row.clinicId)?.name || '就诊门店';
        item = kind === 'encounter' ? {
          ...row, clinicName, time: when(row.startedAt), label: statuses[row.status] || row.status,
          summary: row.result?.result?.clinicalSummary,
          plan: published ? {
            ...published.content, publishedTime: when(published.publishedAt),
            items: published.content.items.map((item, index) => ({...item, rowKey: index, teethText: item.teeth.join('、'),
              sessions: item.sessions.map((part, partIndex) => ({...part, rowKey: partIndex, price: yuan(part.fee)}))}))
          } : null,
          treatments: row.treatments.map(({id, currentRevision: record}) => ({id, title: record.serviceNameSnapshot,
            teeth: record.toothPositions.join('、'), quantity: record.quantity, note: record.resultNote}))
        } : {
          ...row, clinicName, time: when(row.confirmedAt), label: statuses[row.settlementStatus] || row.settlementStatus,
          total: yuan(row.totalAmount), received: yuan(row.receivedAmount), refunded: yuan(row.refundedAmount),
          receipts: validPayments(row.receipts), refunds: validPayments(row.refunds),
          items: row.items.map(record => ({...record, price: yuan(record.amount)}))
        };
      }
      if (identity === api.current()) {
        this.setData({item});
        if (kind==='appointment') await this.loadFee();
      }
    } catch (error) { this.setData({error: viewError(error)}); }
    finally { this.setData({loading: false}); }
  },
  async loadFee() {
    const identity = api.current();
    this.setData({feeError: ''});
    try {
      const result = await bills.list({appointmentId: this.id, kind: 'REGISTRATION', size: 1});
      if (identity === api.current()) this.setData({registration: result.items.length ? bills.toBill(result.items[0]) : null});
    } catch (error) {
      if (identity === api.current()) this.setData({registration: null, feeError: viewError(error)});
    }
  },
  async payFee() {
    if (this.data.paying || !this.data.registration?.payable) return;
    const identity = api.current();
    this.setData({paying: true, feeError: ''});
    try {
      const registration = await bills.pay(this.data.registration);
      if (identity !== api.current()) return;
      this.setData({registration});
      wx.showToast({title: '缴费成功'});
    } catch (error) {
      if (error.status===404 || error.status===409 && !api.pending()) await this.loadFee();
      this.setData({feeError: viewError(error)});
    } finally { this.setData({paying: false}); }
  },
  showBills() { bills.open({appointmentId: this.id, id: this.data.registration?.id}); },
  move() { wx.navigateTo({url: '/pages/booking/index?originalId=' + this.id}); },
  rebook() {
    const item = this.data.item;
    if (this.data.kind === 'appointment')
      getApp().resumeBooking = {clinicId: item.clinicId, serviceId: item.serviceId, doctorId: item.doctorId};
    wx.navigateTo({url: '/pages/booking/index'});
  },
  openReplacement() {
    wx.redirectTo({url: '/pages/detail/index?kind=appointment&id=' + this.data.item.rescheduledTo.appointmentId});
  },
  toggleCancel() { this.setData({cancelling: !this.data.cancelling, notes: '', reasonIndex: 0}); },
  onReason(event) { this.setData({reasonIndex: Number(event.detail.value)}); },
  onNotes(event) { this.setData({notes: event.detail.value}); },
  confirm() { return this.update('confirm'); },
  cancel() { return this.update('cancel'); },
  async update(action) {
    if (this.data.busy || this.data.loading) return;
    const {item, reasonIndex, notes} = this.data;
    if (!item || (action === 'confirm' ? !item.canConfirm : !item.canChange)) return;
    const reason = reasons[reasonIndex];
    const extra = action === 'confirm'
      ? {source: 'PATIENT_SELF'}
      : {type: 'PATIENT', reasonCode: reason.code, reason: notes.trim() || reason.label};
    const scope = action === 'confirm' ? 'appointment:confirm:PATIENT_SELF:' : 'appointment:cancel:PATIENT:';
    this.setData({busy: true, error: ''});
    try {
      const row = await api.write('/appointments/' + this.id + '/' + action, 'POST', {
        ...extra, expectedVersion: item.version, occurredAt: new Date().toISOString()
      }, scope + this.id);
      this.setData({item: appointment(row), cancelling: false});
      if (action==='cancel') await this.loadFee();
      wx.showToast({title: action === 'confirm' ? '已确认到诊' : '预约已取消'});
    } catch (error) {
      if (error.code === 'VERSION_CONFLICT') await this.reload();
      this.setData({error: api.pending() ? '操作结果待确认，请在「我的」查询处理结果。' : viewError(error)});
    } finally { this.setData({busy: false}); }
  },
  profile() { wx.switchTab({url: '/pages/profile/index'}); }
});
