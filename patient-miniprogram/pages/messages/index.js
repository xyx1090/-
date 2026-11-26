const api = require('../../shared/api');
const bills = require('../../shared/bills');
const callMessages = require('../../shared/call-messages');
const {queueNumber, when, yuan, viewError} = require('../../shared/display');

const toRow = item => ({...item, numberLabel: item.type==='CALL' ? queueNumber(item.number) : '',
  amountText: item.type==='BILL' ? yuan(item.amount) : '', time: when(item.sentAt)});

Page({
  data: {signedIn: false, rows: [], loading: false, more: false, opening: false, error: ''},
  onShow() {
    this.page = 0;
    this.unsubscribe?.();
    this.unsubscribe = callMessages.subscribe(inbox => {
      if (!this.page) this.display(inbox.items, inbox.total);
    });
    return this.refresh();
  },
  onHide() {
    this.unsubscribe?.();
    this.unsubscribe = null;
    this.run = (this.run || 0) + 1;
  },
  onUnload() { this.onHide(); },
  async onPullDownRefresh() {
    try { await this.refresh(); } finally { wx.stopPullDownRefresh(); }
  },
  display(items, total) {
    this.setData({rows: items.map(toRow), more: items.length < total});
  },
  refresh() {
    this.page = 0;
    return this.read(0);
  },
  next() { if (this.data.more && !this.data.loading) return this.read(this.page + 1); },
  async read(page) {
    const identity = api.current();
    const run = this.run = (this.run || 0) + 1;
    this.setData({signedIn: !!identity, loading: !!identity, error: '',
      ...(!identity ? {rows: [], more: false} : {})});
    if (!identity) return;
    try {
      const inbox = page ? await callMessages.load(page) : await callMessages.refresh();
      if (run !== this.run || identity !== api.current()) return;
      const rows = page ? this.data.rows.concat(inbox.items.filter(item => !this.data.rows.some(row => row.id === item.id))) : inbox.items;
      this.page = page;
      this.display(rows,inbox.items.length ? inbox.total : 0);
    } catch (error) {
      if (run === this.run) this.setData({signedIn: !!api.current(), error: viewError(error)});
    } finally {
      if (run === this.run) this.setData({loading: false});
    }
  },
  login() { wx.switchTab({url: '/pages/profile/index'}); },
  async open(event) {
    if (this.data.opening) return;
    const identity = api.current();
    const message = this.data.rows.find(row => row.id === event.currentTarget.dataset.id);
    if (!message) return;
    this.setData({opening: true, error: ''});
    try {
      if (!message.read) await callMessages.markRead(message.id);
      if (identity !== api.current()) return;
      if (message.type==='BILL') bills.open({appointmentId: message.appointmentId, id: message.billId});
      else wx.navigateTo({url: '/pages/detail/index?kind=appointment&id=' + message.appointmentId});
    } catch (error) {
      this.setData({error: viewError(error), signedIn: !!api.current()});
    } finally {
      this.setData({opening: false});
    }
  }
});
