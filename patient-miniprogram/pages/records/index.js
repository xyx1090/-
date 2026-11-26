const api = require('../../shared/api');
const {appointment, statuses, when, yuan, viewError} = require('../../shared/display');

const tabs = [
  {id: 'appointment', label: '我的预约', path: '/appointments', empty: '暂无预约'},
  {id: 'encounter', label: '就诊记录', path: '/encounters', empty: '暂无已发布的就诊记录'},
  {id: 'invoice', label: '我的票据', path: '/invoices', empty: '暂无就诊票据'}
];

Page({
  data: {tabs, kind: 'appointment', rows: [], signedIn: false, more: false, loading: false, error: '', empty: ''},
  onShow() {
    const kind = getApp().recordTab || this.data.kind;
    getApp().recordTab = '';
    this.setData({kind});
    return this.load(0);
  },
  async onPullDownRefresh() {
    try { await this.load(0); } finally { wx.stopPullDownRefresh(); }
  },
  choose(event) {
    this.setData({kind: event.currentTarget.dataset.kind});
    return this.load(0);
  },
  login() { wx.switchTab({url: '/pages/profile/index'}); },
  retry() { return this.load(0); },
  next() { if (!this.data.loading && this.data.more) return this.load(this.page + 1); },
  async load(page) {
    const identity = api.current();
    const tab = tabs.find(row => row.id === this.data.kind);
    const run = this.latest = (this.latest || 0) + 1;
    const size = 20;
    this.setData({signedIn: !!identity, loading: !!identity, error: '', empty: tab.empty,
      ...(page === 0 ? {rows: [], more: false} : {})});
    if (!identity) return;
    try {
      const [result, clinics] = await Promise.all([
        api.request(tab.path + '?' + api.query({scope: 'SELF', page, size})),
        tab.id === 'appointment' ? [] : api.list('/clinics').catch(() => [])
      ]);
      if (run !== this.latest || identity !== api.current()) return;
      const rows = result.items.map(row => {
        if (tab.id === 'appointment') return {...appointment(row), title: row.serviceNameSnapshot, subtitle: row.clinicName + ' · ' + row.doctorName};
        const subtitle = clinics.find(clinic => clinic.id === row.clinicId)?.name || '就诊门店';
        return tab.id === 'encounter'
          ? {id: row.id, title: '口腔就诊', subtitle, label: statuses[row.status] || row.status, time: when(row.startedAt)}
          : {id: row.id, title: yuan(row.totalAmount), subtitle, label: statuses[row.settlementStatus] || row.settlementStatus, time: when(row.confirmedAt)};
      });
      this.page = page;
      this.setData({rows: page ? this.data.rows.concat(rows) : rows, more: (page + 1) * size < result.total});
    } catch (error) {
      if (run === this.latest) this.setData({signedIn: !!api.current(), error: viewError(error)});
    } finally { if (run === this.latest) this.setData({loading: false}); }
  },
  open(event) {
    wx.navigateTo({url: '/pages/detail/index?kind=' + this.data.kind + '&id=' + event.currentTarget.dataset.id});
  }
});
