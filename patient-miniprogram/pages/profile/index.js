const api = require('../../shared/api');
const callMessages = require('../../shared/call-messages');
const bills = require('../../shared/bills');
const {viewError} = require('../../shared/display');

Page({
  data: {signedIn: false, mode: 'wechat', profile: null, pending: false, resume: false, editing: false, error: '',
    loading: false, busy: false, mobileLocked: false, unreadCalls: 0},
  onShow() {
    this.onHide();
    this.unsubscribeCalls = callMessages.subscribe(inbox => this.setData({unreadCalls: inbox.unread}));
    return this.reload();
  },
  onHide() { this.unsubscribeCalls?.(); this.unsubscribeCalls = null; },
  onUnload() { this.onHide(); },
  async reload() {
    const identity = api.current();
    callMessages.refresh().catch(() => {});
    this.setData({signedIn: !!identity, profile: null, pending: !!api.pending(), loading: !!identity,
      mobileLocked: !!identity?.passwordAccount,
      resume: !!getApp().resumeBooking, editing: false, error: ''});
    if (!identity) return;
    try {
      const profile = await api.request('/me/patient');
      if (api.current() === identity) this.setData({profile});
    } catch (error) {
      if (error.status === 404) this.setData({editing: true});
      else this.setData({signedIn: !!api.current(), error: viewError(error)});
    } finally { this.setData({loading: false}); }
  },
  switchMode(event) { this.setData({mode: event.currentTarget.dataset.mode, error: ''}); },
  async wechat() {
    if (this.data.busy) return;
    this.setData({busy: true, error: ''});
    try {
      const code = await new Promise((resolve, reject) => {
        wx.login({success: result => result.code ? resolve(result.code) : reject(new Error('未取得微信登录凭证。')),
          fail: () => reject(new Error('微信登录失败，请重试。'))});
      });
      await api.signIn('wechat/login', {code});
      await this.reload();
    } catch (error) { this.setData({error: error.message}); }
    finally { this.setData({busy: false}); }
  },
  async password(event) {
    if (this.data.busy) return;
    const values = event.detail.value;
    const registering = this.data.mode === 'register';
    const username = values.username.trim();
    if (!/^[A-Za-z0-9_.-]{4,32}$/.test(username) || !values.password)
      return this.setData({error: '请填写有效账号和密码。'});
    if (registering && (!values.name.trim() || !/^1[0-9]{10}$/.test(values.mobile) || values.password.length < 12))
      return this.setData({error: '请填写姓名、11 位手机号和至少 12 位密码。'});
    this.setData({busy: true, error: ''});
    try {
      const credentials = {username, password: values.password};
      await api.signIn(registering ? 'patient/register' : 'patient/login',
        registering ? {...credentials, name: values.name.trim(), mobile: values.mobile} : credentials);
      await this.reload();
    } catch (error) { this.setData({error: error.message}); }
    finally { this.setData({busy: false}); }
  },
  edit() { this.setData({editing: true, error: ''}); },
  async save(event) {
    if (this.data.busy) return;
    const values = event.detail.value;
    const name = values.name.trim();
    const mobile = this.data.mobileLocked ? this.data.profile?.mobile : values.mobile;
    if (!name || !/^1[0-9]{10}$/.test(mobile)) return this.setData({error: '请填写姓名和 11 位手机号。'});
    this.setData({busy: true, error: ''});
    try {
      const profile = await api.write('/me/patient', 'PUT', {
        name, mobile, selfNote: values.selfNote.trim(), expectedVersion: this.data.profile?.version || 0
      }, 'patient:save');
      this.setData({profile, editing: false});
      wx.showToast({title: '资料已保存'});
    } catch (error) { this.setData({signedIn: !!api.current(), pending: !!api.pending(), error: viewError(error)}); }
    finally { this.setData({busy: false}); }
  },
  async check() {
    if (this.data.busy) return;
    this.setData({busy: true, error: ''});
    try {
      const result = await api.checkPending();
      await this.reload();
      wx.showToast({icon: 'none', title: result === 'COMMITTED' ? '操作已成功，可查看记录' :
        this.data.pending ? '暂未查到结果，请稍后再试' : '未查询到成功记录，可重新办理'});
    } catch (error) { this.setData({error: viewError(error)}); }
    finally { this.setData({busy: false}); }
  },
  continueBooking() {
    const draft = getApp().resumeBooking;
    wx.navigateTo({url: '/pages/booking/index' + (draft.originalId ? '?originalId=' + draft.originalId : '')});
  },
  records(event) {
    getApp().recordTab = event.currentTarget.dataset.kind;
    wx.switchTab({url: '/pages/records/index'});
  },
  messages() { wx.navigateTo({url: '/pages/messages/index'}); },
  receipts() { bills.open({status: 'PAID'}); },
  async logout() {
    if (this.data.busy) return;
    this.setData({busy: true});
    try { await api.signOut(); }
    catch { wx.showToast({icon: 'none', title: '已退出本机登录'}); }
    finally {
      getApp().resumeBooking = '';
      this.setData({mode: 'wechat', busy: false});
      await this.reload();
    }
  }
});
