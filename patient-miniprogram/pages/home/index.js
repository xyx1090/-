const api = require('../../shared/api');
const bills = require('../../shared/bills');
const {appointment, viewError} = require('../../shared/display');

Page({
  data: {signedIn: false, clinicCount: 0, upcoming: null, error: ''},
  onShow() { return this.refresh(); },
  async onPullDownRefresh() {
    try { await this.refresh(); } finally { wx.stopPullDownRefresh(); }
  },
  async refresh() {
    const run = this.latest = (this.latest || 0) + 1;
    const identity = api.current();
    this.setData({signedIn: !!identity, upcoming: null, error: ''});
    try {
      const [clinics, next] = await Promise.all([
        api.request('/clinics?size=1', {guest: true}),
        identity ? api.request('/appointments?' + api.query({
          scope: 'SELF', status: 'BOOKED', from: new Date().toISOString(), size: 1
        })) : null
      ]);
      if (run !== this.latest || identity !== api.current()) return;
      this.setData({clinicCount: clinics.total, upcoming: next?.items.length ? appointment(next.items[0]) : null});
    } catch (error) {
      if (run === this.latest) this.setData({signedIn: !!api.current(), error: viewError(error)});
    }
  },
  book() { wx.navigateTo({url: '/pages/booking/index'}); },
  bills() { bills.open(); },
  records(event) {
    getApp().recordTab = event.currentTarget.dataset.kind;
    wx.switchTab({url: '/pages/records/index'});
  },
  details() {
    wx.navigateTo({url: '/pages/detail/index?kind=appointment&id=' + this.data.upcoming.id});
  }
});
