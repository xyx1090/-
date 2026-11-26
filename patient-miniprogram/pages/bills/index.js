const api = require('../../shared/api');
const bills = require('../../shared/bills');
const messages = require('../../shared/call-messages');
const {viewError} = require('../../shared/display');

const tabs = [
  {id: 'ALL', label: '全部'}, {id: 'PENDING', label: '待支付'}, {id: 'PAID', label: '已缴费'}
];

Page({
  data: {tabs, tab: 'ALL', rows: [], signedIn: false, filtered: false, focusId: '',
    loading: false, more: false, busy: '', error: ''},
  onShow() {
    const selection = getApp().billSelection;
    getApp().billSelection = null;
    this.appointmentId = selection?.appointmentId;
    this.setData({filtered: !!this.appointmentId, focusId: selection?.id || '',
      tab: selection?.status || (this.data.filtered ? 'ALL' : this.data.tab)});
    this.unsubscribe?.();
    this.billNotice = null;
    this.unsubscribe = messages.subscribe(inbox => {
      const latest = inbox.items.find(item => item.type==='BILL' &&
        (!this.appointmentId || item.appointmentId===this.appointmentId))?.id || '';
      const changed = this.billNotice!==null && latest!==this.billNotice;
      this.billNotice = latest;
      if (changed && !this.data.busy) this.load(0);
    });
    messages.refresh().catch(() => {});
    return this.load(0);
  },
  onHide() {
    this.run = (this.run || 0) + 1;
    this.unsubscribe?.();
    this.unsubscribe = null;
  },
  onUnload() { this.onHide(); },
  async onPullDownRefresh() {
    try { await this.load(0); } finally { wx.stopPullDownRefresh(); }
  },
  login() { wx.switchTab({url: '/pages/profile/index'}); },
  showAll() {
    this.appointmentId = null;
    this.setData({filtered: false, focusId: '', tab: 'ALL'});
    return this.load(0);
  },
  choose(event) {
    this.setData({tab: event.currentTarget.dataset.tab});
    return this.load(0);
  },
  reload() { return this.load(0); },
  next() { if (!this.data.loading && this.data.more) return this.load(this.page + 1); },
  async load(page) {
    const identity = api.current();
    const run = this.run = (this.run || 0) + 1;
    const size = 20;
    this.setData({signedIn: !!identity, loading: !!identity, error: '',
      ...(page===0 ? {rows: [], more: false} : {})});
    if (!identity) return;
    try {
      const result = await bills.list({page, size, appointmentId: this.appointmentId,
        status: this.data.tab === 'ALL' ? undefined : this.data.tab});
      if (run !== this.run || identity !== api.current()) return;
      this.page = page;
      const rows = result.items.filter(item => !page || !this.data.rows.some(row => row.id===item.id)).map(bills.toBill);
      this.setData({rows: page ? this.data.rows.concat(rows) : rows, more: (page+1)*size < result.total});
    } catch (error) {
      if (run === this.run) this.setData({error: viewError(error), signedIn: !!api.current()});
    } finally {
      if (run === this.run) this.setData({loading: false});
    }
  },
  async pay(event) {
    if (this.data.busy) return;
    const bill = this.data.rows.find(row => row.id===event.currentTarget.dataset.id);
    if (!bill?.payable) return;
    const identity = api.current();
    this.setData({busy: bill.id, error: ''});
    try {
      await bills.pay(bill);
      if (identity !== api.current()) return;
      this.setData({tab: 'PAID', focusId: bill.id});
      await this.load(0);
      wx.showToast({title: '缴费成功'});
    } catch (error) {
      if (error.status===404 || error.status===409 && !api.pending()) await this.load(0);
      this.setData({error: viewError(error), signedIn: !!api.current()});
    } finally { this.setData({busy: ''}); }
  },
  async reimburse(event) {
    if (this.data.busy) return;
    const bill = this.data.rows.find(row => row.id===event.currentTarget.dataset.id);
    if (!bill?.reimbursable) return;
    const identity = api.current();
    this.setData({busy: bill.id, error: ''});
    try {
      const receipt = await bills.issue(bill);
      if (identity !== api.current()) return;
      wx.navigateTo({url: '/pages/reimbursement/index', success: result => {
        if (identity === api.current()) result.eventChannel.emit('receipt', receipt);
      }});
    } catch (error) { this.setData({error: viewError(error)}); }
    finally { this.setData({busy: ''}); }
  },
  details(event) {
    wx.navigateTo({url: '/pages/detail/index?kind=invoice&id=' + event.currentTarget.dataset.id});
  }
});
